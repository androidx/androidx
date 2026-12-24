/*
 * Copyright 2021 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package androidx.camera.camera2.impl

import android.hardware.camera2.CaptureRequest
import android.os.Build
import androidx.annotation.VisibleForTesting
import androidx.camera.camera2.adapter.propagateTo
import androidx.camera.camera2.compat.Api35Compat
import androidx.camera.camera2.compat.workaround.isFlashAvailable
import androidx.camera.camera2.config.CameraScope
import androidx.camera.camera2.pipe.AeMode
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraMetadata.Companion.defaultTorchStrengthLevel
import androidx.camera.camera2.pipe.CameraMetadata.Companion.maxTorchStrengthLevel
import androidx.camera.camera2.pipe.CameraMetadata.Companion.supportsTorchStrength
import androidx.camera.camera2.pipe.Result3A
import androidx.camera.core.CameraControl
import androidx.camera.core.impl.CameraControlInternal
import androidx.camera.core.impl.utils.Threads
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import dagger.Binds
import dagger.Module
import dagger.multibindings.IntoSet
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Implementation of Torch control exposed by [CameraControlInternal]. */
@CameraScope
public class TorchControl
@Inject
constructor(
    cameraProperties: CameraProperties,
    private val state3AControl: State3AControl,
    private val threads: UseCaseThreads,
) : UseCaseCameraControl {

    private var _requestControl: UseCaseCameraRequestControl? = null
    override var requestControl: UseCaseCameraRequestControl?
        get() = _requestControl
        set(value) {
            _requestControl = value

            if (torchMode != null) {
                setTorchAsync(
                    torch =
                        when (torchStateLiveData.value) {
                            androidx.camera.core.TorchState.ON -> true
                            else -> false
                        },
                    cancelPreviousTask = false,
                )
            }
        }

    override fun reset() {
        stopRunningTaskInternal()
        if (torchMode != null) {
            updateTorchState(TorchMode.OFF)
            setTorchAsync(false)
            torchMode = null
        }
    }

    private val hasFlashUnit: Boolean = cameraProperties.isFlashAvailable()

    @VisibleForTesting internal var torchMode: TorchMode? = null
    private val _torchState = MutableLiveData(androidx.camera.core.TorchState.OFF)
    public val torchStateLiveData: LiveData<Int>
        get() = _torchState

    private val isTorchStrengthSupported: Boolean = cameraProperties.metadata.supportsTorchStrength

    private val defaultTorchStrength: Int = cameraProperties.metadata.defaultTorchStrengthLevel

    private val maxTorchStrength: Int = cameraProperties.metadata.maxTorchStrengthLevel

    private val _torchStrength = MutableLiveData(defaultTorchStrength)

    public val torchStrengthLiveData: LiveData<Int>
        get() = _torchStrength

    private var _updateTorchStateSignal: CompletableDeferred<Unit>? = null

    private var _updateTorchStrengthSignal: CompletableDeferred<Unit>? = null

    /**
     * Turn the torch on or off.
     *
     * @param torch Whether the torch should be on or off.
     * @param cancelPreviousTask Whether to cancel the previous task if it's running.
     * @param ignoreFlashUnitAvailability Whether to ignore the flash unit availability. When true,
     *   torch mode setting will be attempted even if a physical flash unit is not available.
     */
    public fun setTorchAsync(
        torch: Boolean,
        cancelPreviousTask: Boolean = true,
        ignoreFlashUnitAvailability: Boolean = false,
    ): Deferred<Unit> {
        val torchMode = if (torch) TorchMode.ON else TorchMode.OFF
        return setTorchAsync(torchMode, cancelPreviousTask, ignoreFlashUnitAvailability)
    }

    internal fun setTorchAsync(
        mode: TorchMode,
        cancelPreviousTask: Boolean = true,
        ignoreFlashUnitAvailability: Boolean = false,
        session: CameraGraph.Session? = null,
    ): Deferred<Unit> {
        Camera2Logger.debug { "TorchControl#setTorchAsync: torch mode = $mode" }

        val signal = CompletableDeferred<Unit>()

        if (!ignoreFlashUnitAvailability && !hasFlashUnit) {
            return signal.createFailureResult(IllegalStateException("No flash unit"))
        }

        requestControl?.let { requestControl ->
            updateTorchState(mode)

            if (cancelPreviousTask) {
                stopTorchStateTask()
            } else {
                // Propagate the result to the previous updateSignal
                _updateTorchStateSignal?.let { previousUpdateSignal ->
                    signal.propagateTo(previousUpdateSignal)
                }
            }

            _updateTorchStateSignal = signal

            val isTorchOn = isFlashUnitOn(mode)
            if (isTorchOn) {
                if (mode == TorchMode.ON) {
                    // Only set the torch strength if torch is explicitly turned on as torch
                    // purpose.
                    torchStrengthLiveData.value?.let {
                        updateTorchStrengthLevelAsync(it, session = session)
                    }
                } else {
                    // Use the default torch strength if torch is turned on as flash purpose.
                    updateTorchStrengthLevelAsync(defaultTorchStrength, session = session)
                }
            }

            // Update CONTROL_AE_MODE and FLASH_MODE atomically in State3AControl's repeating
            // request parameters so repeating and still capture requests never observe a split
            // (AE, FLASH) state across CameraPipe GraphLoop commands. Keep the Controller3A
            // setTorch* call to sync GraphState3A and await Result3A confirmation frames.
            val state3aDeferred = state3AControl.setTorchOnAsync(isTorchOn, session = session)
            val aeMode: AeMode =
                AeMode.fromIntOrNull(state3AControl.getFinalSupportedAeMode())
                    ?: run {
                        Camera2Logger.warn {
                            "TorchControl#setTorchAsync: Failed to convert ae mode of value" +
                                " ${state3AControl.getFinalSupportedAeMode()} with" +
                                " AeMode.fromIntOrNull, fallback to AeMode.ON"
                        }
                        AeMode.ON
                    }

            val torch3aDeferred =
                if (isTorchOn) {
                    requestControl.setTorchOnAsync(session)
                } else {
                    requestControl.setTorchOffAsync(aeMode, session)
                }
            val waitJob =
                threads.scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    // Wait for Controller3A first (already time-bounded by
                    // UseCaseCameraRequestControlImpl in production). If it did not already time
                    // out on a stalled HAL, also wait for State3AControl's repeating-request update
                    // under a bounded wall-clock cap so a stalled HAL cannot hang enableTorch() or
                    // post-capture teardown holding a CameraGraph.Session.
                    torch3aDeferred.join()
                    @OptIn(ExperimentalCoroutinesApi::class)
                    val torchTimedOut =
                        !torch3aDeferred.isCancelled &&
                            torch3aDeferred.getCompleted().status ==
                                Result3A.Status.TIME_LIMIT_REACHED
                    if (!torchTimedOut) {
                        withTimeoutOrNull(
                            TimeUnit.NANOSECONDS.toMillis(
                                CameraGraph.Constants3A.DEFAULT_TIME_LIMIT_NS
                            ) + CHECK_3A_TIMEOUT_BUFFER_IN_MS
                        ) {
                            state3aDeferred.join()
                        }
                    }
                    signal.complete(Unit)
                }
            waitJob.invokeOnCompletion { cause ->
                if (cause != null) {
                    signal.completeExceptionally(
                        CameraControl.OperationCanceledException("Camera is not active.", cause)
                    )
                }
            }
            signal.invokeOnCompletion { waitJob.cancel() }
        }
            ?: run {
                signal.createFailureResult(
                    CameraControl.OperationCanceledException("Camera is not active.")
                )
            }

        return signal
    }

    public fun setTorchStrengthLevelAsync(level: Int): Deferred<Unit> {
        if (!isTorchStrengthSupported) {
            return CompletableDeferred<Unit>().apply {
                createFailureResult(
                    UnsupportedOperationException(
                        "Configuring torch strength is not supported on the device."
                    )
                )
            }
        }

        if (level !in 1..maxTorchStrength) {
            return CompletableDeferred<Unit>().apply {
                createFailureResult(
                    IllegalArgumentException("The given torch strength level is invalid.")
                )
            }
        }

        _torchStrength.setLiveDataValue(level)

        return if (torchStateLiveData.value == androidx.camera.core.TorchState.ON) {
            updateTorchStrengthLevelAsync(level)
        } else CompletableDeferred(Unit)
    }

    private fun updateTorchStrengthLevelAsync(
        level: Int,
        session: CameraGraph.Session? = null,
    ): Deferred<Unit> {
        val signal = CompletableDeferred<Unit>()
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM &&
                isTorchStrengthSupported
        ) {
            if (_updateTorchStrengthSignal != null) {
                stopTorchStrengthTask()
            }

            _updateTorchStrengthSignal = signal
            signal.invokeOnCompletion { _updateTorchStrengthSignal = null }

            val parameters: MutableMap<CaptureRequest.Key<*>, Any> = mutableMapOf()
            Api35Compat.setFlashStrengthLevel(parameters, level)
            val setParametersDeferred =
                requestControl?.setParametersAsync(values = parameters, session = session)
            setParametersDeferred?.invokeOnCompletion { signal.complete(Unit) }
                ?: run {
                    signal.createFailureResult(
                        CameraControl.OperationCanceledException("Camera is not active.")
                    )
                }
        } else {
            signal.createFailureResult(
                UnsupportedOperationException(
                    "Configuring torch strength is not supported on the device."
                )
            )
        }

        return signal
    }

    private fun stopRunningTaskInternal() {
        stopTorchStateTask()
        stopTorchStrengthTask()
    }

    private fun stopTorchStateTask() {
        _updateTorchStateSignal?.createFailureResult(
            CameraControl.OperationCanceledException("There is a new enableTorch being set")
        )
        _updateTorchStateSignal = null
    }

    private fun stopTorchStrengthTask() {
        _updateTorchStrengthSignal?.createFailureResult(
            CameraControl.OperationCanceledException("There is a new torch strength being set")
        )
        _updateTorchStrengthSignal = null
    }

    private fun CompletableDeferred<Unit>.createFailureResult(exception: Exception) = apply {
        completeExceptionally(exception)
    }

    private fun updateTorchState(mode: TorchMode) {
        torchMode = mode
        when (mode) {
            TorchMode.ON -> androidx.camera.core.TorchState.ON
            else -> androidx.camera.core.TorchState.OFF
        }.let { torchState -> _torchState.setLiveDataValue(torchState) }
    }

    private fun MutableLiveData<Int>.setLiveDataValue(value: Int) {
        if (Threads.isMainThread()) {
            this.value = value
        } else {
            this.postValue(value)
        }
    }

    private fun isFlashUnitOn(torchState: TorchMode): Boolean {
        return torchState != TorchMode.OFF
    }

    @Module
    public abstract class Bindings {
        @Binds
        @IntoSet
        public abstract fun provideControls(torchControl: TorchControl): UseCaseCameraControl
    }

    @JvmInline
    internal value class TorchMode private constructor(val value: Int) {
        companion object {
            /** The torch is off. */
            val OFF: TorchMode = TorchMode(0)
            /** The torch is turned on explicitly. */
            val ON: TorchMode = TorchMode(1)
            /**
             * The torch is used as flash.
             *
             * The flash unit is turned on by the capture pipeline for flash purpose, while in this
             * case the torch feature should usually be considered off.
             */
            val USED_AS_FLASH: TorchMode = TorchMode(2)
        }
    }
}
