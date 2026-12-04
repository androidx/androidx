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

import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.MeteringRectangle
import androidx.annotation.AnyThread
import androidx.annotation.GuardedBy
import androidx.camera.camera2.adapter.CameraUseCaseAdapter
import androidx.camera.camera2.adapter.SessionConfigAdapter
import androidx.camera.camera2.adapter.completeFailing
import androidx.camera.camera2.config.UseCaseCameraContext
import androidx.camera.camera2.config.UseCaseCameraScope
import androidx.camera.camera2.interop.configureWithUnchecked
import androidx.camera.camera2.interop.getCamera2CaptureRequestConfigurator
import androidx.camera.camera2.pipe.AeMode
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.FrameInfo
import androidx.camera.camera2.pipe.FrameMetadata
import androidx.camera.camera2.pipe.Lock3ABehavior
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.RequestMetadata
import androidx.camera.camera2.pipe.RequestTemplate
import androidx.camera.camera2.pipe.Result3A
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.common.CameraFrameNumber
import androidx.camera.core.CameraXConfig
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.UseCase
import androidx.camera.core.impl.CaptureConfig
import androidx.camera.core.impl.CaptureConfig.TEMPLATE_TYPE_NONE
import androidx.camera.core.impl.Config
import androidx.camera.core.impl.MutableTagBundle
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED
import androidx.camera.core.impl.TagBundle
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import dagger.Binds
import dagger.Module
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Provider
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal const val DEFAULT_REQUEST_TEMPLATE = CameraDevice.TEMPLATE_PREVIEW

/**
 * Provides methods to update the configuration and parameters of the camera. It also stores the
 * repeating request parameters associated with the configured [UseCaseCamera]. When parameters are
 * updated, it triggers changes in the [UseCaseCameraState].
 *
 * Parameters can be stored and managed according to different configuration types. Each type can be
 * modified or overridden independently without affecting other types.
 *
 * This class should be used as the entry point for submitting requests to the [UseCaseCameraScope]
 * layer. This ensures that thread confinement are properly applied at a single place for the whole
 * [UseCaseCameraScope] and reduces concurrency issues.
 */
@JvmDefaultWithCompatibility
public interface UseCaseCameraRequestControl {
    /** Defines the types or categories of configuration parameters. */
    public enum class Type {
        /** Parameters related to the overall session configuration. */
        SESSION_CONFIG,
        /** General, default parameters. */
        DEFAULT,
        /** Parameters specifically for interoperability with Camera2. */
        CAMERA2_CAMERA_CONTROL,
    }

    // Repeating Request Parameters
    /**
     * Asynchronously sets or updates parameters for the repeating capture request.
     *
     * New values will overwrite any existing parameters with the same key for the given [type]. If
     * no [type] is specified, it defaults to [Type.DEFAULT].
     *
     * @param type The category of parameters being set (default: [Type.DEFAULT]).
     * @param values A map of [CaptureRequest.Key] to their new values.
     * @param optionPriority The priority for resolving conflicts if the same parameter is set
     *   multiple times.
     * @return A [Deferred] object representing the asynchronous operation.
     */
    @AnyThread
    public fun setParametersAsync(
        values: Map<CaptureRequest.Key<*>, Any>,
        type: Type = Type.DEFAULT,
        optionPriority: Config.OptionPriority = defaultOptionPriority,
    ): Deferred<Unit>

    /**
     * Asynchronously sets or updates parameters for the repeating capture request using an existing
     * [CameraGraph.Session] when provided.
     */
    @AnyThread
    public fun setParametersAsync(
        values: Map<CaptureRequest.Key<*>, Any>,
        type: Type = Type.DEFAULT,
        optionPriority: Config.OptionPriority = defaultOptionPriority,
        session: CameraGraph.Session?,
    ): Deferred<Unit> = setParametersAsync(values, type, optionPriority)

    /**
     * Submits parameters for the repeating capture request immediately within the current scope.
     *
     * Unlike [setParametersAsync], this method does not perform thread confinement safety checks.
     * It assumes the caller is already executing within the [UseCaseCameraScope] sequential thread.
     *
     * This method starts the update operation immediately (undispatched) and returns a signal
     * indicating when the camera graph has processed the update.
     *
     * **Warning:** This method **must** be called from the [UseCaseCameraScope] sequential thread.
     * calling it from other threads may lead to concurrency issues or race conditions.
     *
     * @param values A map of [CaptureRequest.Key] to their new values.
     * @param type The category of parameters being set (default: [Type.DEFAULT]).
     * @param optionPriority The priority for resolving conflicts (default:
     *   [defaultOptionPriority]).
     * @return A [Deferred] that completes when the camera state has been successfully updated.
     */
    public fun submitParameters(
        values: Map<CaptureRequest.Key<*>, Any>,
        type: Type = Type.DEFAULT,
        optionPriority: Config.OptionPriority = defaultOptionPriority,
    ): Deferred<Unit>

    /**
     * Submits parameters for the repeating capture request immediately using an existing
     * [CameraGraph.Session] when provided.
     */
    public fun submitParameters(
        values: Map<CaptureRequest.Key<*>, Any>,
        type: Type = Type.DEFAULT,
        optionPriority: Config.OptionPriority = defaultOptionPriority,
        session: CameraGraph.Session?,
    ): Deferred<Unit> = submitParameters(values, type, optionPriority)

    /**
     * Asynchronously removes parameters for the repeating capture request.
     *
     * This method clears the parameters with the specified [CaptureRequest.Key]s if the parameters
     * with the same keys have been set to this control previously.
     *
     * This method doesn't clear the parameters with the specified [CaptureRequest.Key] if the
     * parameters with the same keys are set by other controls.
     *
     * @param keys A list of [CaptureRequest.Key] to be removed.
     * @param type The category of parameters being set (default: [Type.DEFAULT]).
     * @return A [Deferred] object representing the asynchronous operation.
     */
    public fun removeParametersAsync(
        keys: List<CaptureRequest.Key<*>>,
        type: Type = Type.DEFAULT,
    ): Deferred<Unit>

    /**
     * Asynchronously builds a SessionConfig from the running UseCases and updates the repeating
     * request.
     *
     * This performs all work, including the potentially slow SessionConfig creation, within a
     * single sequential task to guarantee ordering.
     *
     * @param isPrimary Whether the camera is the primary camera.
     * @param runningUseCases The collection of active UseCases.
     * @return A [Deferred] representing the asynchronous update operation.
     */
    @AnyThread
    public fun updateRepeatingRequestAsync(
        isPrimary: Boolean,
        runningUseCases: Collection<UseCase>,
    ): Deferred<Unit>

    /**
     * Asynchronously updates the repeating request with Camera2 interop configurations.
     *
     * This replaces any existing configuration for the [Type.CAMERA2_CAMERA_CONTROL] type. The
     * repeating request is then rebuilt by merging all configurations.
     *
     * @param config The new configuration values to apply.
     * @param tags Optional tags to append to the repeating request.
     * @param listeners Optional request completion [Request.Listener]s to attach to the repeating
     *   request. Only [Request.Listener.onComplete] is forwarded, on the sequential executor after
     *   session capture callbacks; see [FilteredRequestCompletionListener] to skip idle frames.
     * @return A [Deferred] representing the asynchronous update operation.
     */
    @AnyThread
    public fun updateCamera2ConfigAsync(
        config: Config,
        tags: Map<String, Any> = emptyMap(),
        listeners: Set<Request.Listener> = emptySet(),
    ): Deferred<Unit>

    // 3A
    /**
     * Asynchronously sets the torch (flashlight) to ON state.
     *
     * @return A [Deferred] representing the asynchronous operation and its result ([Result3A]).
     */
    @AnyThread public fun setTorchOnAsync(): Deferred<Result3A>

    /**
     * Asynchronously sets the torch (flashlight) to ON state using an existing
     * [CameraGraph.Session] when provided.
     */
    @AnyThread
    public fun setTorchOnAsync(session: CameraGraph.Session?): Deferred<Result3A> =
        setTorchOnAsync()

    /**
     * Asynchronously sets the torch (flashlight) state to OFF state.
     *
     * @param aeMode The [AeMode] to set while setting the torch value. See
     *   [androidx.camera.camera2.pipe.CameraControls3A.setTorchOff] for details.
     * @return A [Deferred] representing the asynchronous operation and its result ([Result3A]).
     */
    @AnyThread public fun setTorchOffAsync(aeMode: AeMode): Deferred<Result3A>

    /**
     * Asynchronously sets the torch (flashlight) state to OFF state using an existing
     * [CameraGraph.Session] when provided.
     */
    @AnyThread
    public fun setTorchOffAsync(
        aeMode: AeMode,
        session: CameraGraph.Session?,
    ): Deferred<Result3A> = setTorchOffAsync(aeMode)

    /**
     * Asynchronously starts a 3A (Auto Exposure, Auto Focus, Auto White Balance) operation with the
     * specified regions and locking behaviors.
     *
     * @param aeRegions The auto-exposure regions.
     * @param afRegions The auto-focus regions.
     * @param awbRegions The auto-white balance regions.
     * @param aeLockBehavior The behavior for locking auto-exposure.
     * @param afLockBehavior The behavior for locking auto-focus.
     * @param awbLockBehavior The behavior for locking auto-white balance.
     * @param afTriggerStartAeMode The AE mode to use when triggering AF.
     * @param timeLimitNs The time limit for the 3A operation in nanoseconds. Defaults to
     *   [CameraGraph.Constants3A.DEFAULT_TIME_LIMIT_NS].
     * @param convergedCondition A custom condition for 3A convergence, null by default. Note that,
     *   in CameraPipe, this refers to an additional 3A convergence used for AE/AWB locking which
     *   happens before the actual AF trigger. This is separate from the `lockedCondition` parameter
     *   in [CameraGraph.Session.lock3A] which is used for the 3A convergence condition after the
     *   actual AF triggering. See [androidx.camera.camera2.pipe.graph.Controller3A.lock3A] code
     *   flow for details.
     * @return A [Deferred] representing the asynchronous operation and its result ([Result3A]).
     *   Cancelling the returned [Deferred] cancels the in-flight 3A operation.
     */
    @AnyThread
    public fun startFocusAndMeteringAsync(
        aeRegions: List<MeteringRectangle>? = null,
        afRegions: List<MeteringRectangle>? = null,
        awbRegions: List<MeteringRectangle>? = null,
        aeLockBehavior: Lock3ABehavior? = null,
        afLockBehavior: Lock3ABehavior? = null,
        awbLockBehavior: Lock3ABehavior? = null,
        afTriggerStartAeMode: AeMode? = null,
        timeLimitNs: Long = CameraGraph.Constants3A.DEFAULT_TIME_LIMIT_NS,
        convergedCondition: ((FrameMetadata) -> Boolean)? = null,
    ): Deferred<Result3A>

    /**
     * Asynchronously cancels any ongoing focus and metering operations.
     *
     * @param aeRegions The auto-exposure regions to reset to, or `null` to leave the current AE
     *   regions unchanged (e.g., when AE regions are not supported on this camera).
     * @param afRegions The auto-focus regions to reset to, or `null` to leave the current AF
     *   regions unchanged (e.g., when AF regions are not supported on this camera).
     * @param awbRegions The auto-white balance regions to reset to, or `null` to leave the current
     *   AWB regions unchanged (e.g., when AWB regions are not supported on this camera).
     * @return A [Deferred] representing the asynchronous operation and its result ([Result3A]).
     */
    @AnyThread
    public fun cancelFocusAndMeteringAsync(
        aeRegions: List<MeteringRectangle>?,
        afRegions: List<MeteringRectangle>?,
        awbRegions: List<MeteringRectangle>?,
    ): Deferred<Result3A>

    // Capture
    /**
     * Asynchronously issues a single capture request.
     *
     * @param captureSequence A list of [CaptureConfig] objects defining the capture settings.
     * @param captureMode The capture mode (from [ImageCapture.CaptureMode]).
     * @param flashType The flash type (from [ImageCapture.FlashType]).
     * @param flashMode The flash mode (from [ImageCapture.FlashMode]).
     * @return A list of [Deferred] objects, one for each capture in the sequence.
     */
    @AnyThread
    public fun issueSingleCaptureAsync(
        captureSequence: List<CaptureConfig>,
        @ImageCapture.CaptureMode captureMode: Int,
        @ImageCapture.FlashType flashType: Int,
        @ImageCapture.FlashMode flashMode: Int,
    ): List<Deferred<Void?>>

    /**
     * Updates the 3A regions and applies to the repeating request.
     *
     * A `null` region parameter leaves the corresponding 3A region unchanged (e.g., when that 3A
     * region type is not supported on this camera). Cancelling the returned [Deferred] cancels the
     * in-flight 3A operation.
     *
     * Note that camera-pipe may invalidate the CameraGraph and update the repeating request
     * parameters for this operations.
     *
     * @see [androidx.camera.camera2.pipe.CameraControls3A.update3A]
     */
    @AnyThread
    public fun update3aRegions(
        aeRegions: List<MeteringRectangle>? = null,
        afRegions: List<MeteringRectangle>? = null,
        awbRegions: List<MeteringRectangle>? = null,
    ): Deferred<Result3A>

    /**
     * Waits for any ongoing surface setup to be completed and returns a boolean value to indicate
     * if a successful setup exists.
     *
     * @see UseCaseSurfaceManager.awaitSetupCompletion
     */
    public suspend fun awaitSurfaceSetup(): Boolean

    public fun close()
}

@UseCaseCameraScope
public class UseCaseCameraRequestControlImpl
@Inject
constructor(
    private val capturePipelineProvider: Provider<CapturePipeline>,
    private val state3AControlProvider: Provider<State3AControl>? = null,
    private val useCaseCameraStateProvider: Provider<UseCaseCameraState>,
    private val useCaseCameraContext: UseCaseCameraContext,
    private val useCaseSurfaceManagerProvider: Provider<UseCaseSurfaceManager>,
    private val threads: UseCaseThreads,
    private val cameraXConfig: CameraXConfig? = null,
    private val sessionConfigAdapterProvider: Provider<SessionConfigAdapter>? = null,
) : UseCaseCameraRequestControl {

    init {
        Camera2Logger.debug { "Configured $this" }
    }

    @Volatile private var closed = false

    private val capturePipeline by lazy { capturePipelineProvider.get() }
    private val state3AControl by lazy { state3AControlProvider?.get() }
    private val useCaseSurfaceManager by lazy { useCaseSurfaceManagerProvider.get() }
    private val useCaseCameraState by lazy { useCaseCameraStateProvider.get() }

    private data class InfoBundle(
        val options: Camera2ImplConfig.Builder = Camera2ImplConfig.Builder(),
        val tags: MutableMap<String, Any> = mutableMapOf(),
        val listeners: MutableSet<Request.Listener> = mutableSetOf(),
        var template: RequestTemplate? = null,
    )

    /**
     * Creates a new [InfoBundle] by copying the current one and adding new parameters to its
     * options.
     */
    private fun InfoBundle.withParameters(
        values: Map<CaptureRequest.Key<*>, Any>,
        optionPriority: Config.OptionPriority,
    ): InfoBundle {
        val newOptionsBuilder =
            Camera2ImplConfig.Builder().apply {
                insertAllOptions(this@withParameters.options.mutableConfig)

                addAllCaptureRequestOptionsWithPriority(values, optionPriority)
            }

        return this.copy(
            options = newOptionsBuilder,
            tags = this.tags.toMutableMap(),
            listeners = this.listeners.toMutableSet(),
        )
    }

    /**
     * Creates a new [InfoBundle] by copying the current one and removing specified parameters from
     * its options.
     */
    private fun InfoBundle.withoutParameters(keys: List<CaptureRequest.Key<*>>): InfoBundle {
        val newOptionsBuilder =
            Camera2ImplConfig.Builder().apply {
                insertAllOptions(this@withoutParameters.options.mutableConfig)
                removeCaptureRequestOptions(keys)
            }

        return this.copy(
            options = newOptionsBuilder,
            tags = this.tags.toMutableMap(),
            listeners = this.listeners.toMutableSet(),
        )
    }

    private val infoBundleMap = mutableMapOf<UseCaseCameraRequestControl.Type, InfoBundle>()

    @GuardedBy("infoBundleMap")
    private val sessionCallbackMaps: MutableSet<CameraCallbackMap> =
        Collections.newSetFromMap(WeakHashMap())

    override fun setParametersAsync(
        values: Map<CaptureRequest.Key<*>, Any>,
        type: UseCaseCameraRequestControl.Type,
        optionPriority: Config.OptionPriority,
    ): Deferred<Unit> = setParametersAsync(values, type, optionPriority, session = null)

    override fun setParametersAsync(
        values: Map<CaptureRequest.Key<*>, Any>,
        type: UseCaseCameraRequestControl.Type,
        optionPriority: Config.OptionPriority,
        session: CameraGraph.Session?,
    ): Deferred<Unit> {
        return runIfNotClosed {
            runOnSequential(session) {
                setParametersInternal(type, values, optionPriority, session)
            }
        } ?: canceledResult
    }

    override fun submitParameters(
        values: Map<CaptureRequest.Key<*>, Any>,
        type: UseCaseCameraRequestControl.Type,
        optionPriority: Config.OptionPriority,
    ): Deferred<Unit> = submitParameters(values, type, optionPriority, session = null)

    override fun submitParameters(
        values: Map<CaptureRequest.Key<*>, Any>,
        type: UseCaseCameraRequestControl.Type,
        optionPriority: Config.OptionPriority,
        session: CameraGraph.Session?,
    ): Deferred<Unit> {
        if (closed) {
            return canceledResult
        }
        if (session == null) {
            threads.checkOnSequentialThread()
        }
        return threads.sequentialScope.async(start = CoroutineStart.UNDISPATCHED) {
            setParametersInternal(type, values, optionPriority, session).await()
        }
    }

    private suspend fun setParametersInternal(
        type: UseCaseCameraRequestControl.Type,
        values: Map<CaptureRequest.Key<*>, Any>,
        optionPriority: Config.OptionPriority,
        session: CameraGraph.Session? = null,
    ): Deferred<Unit> {
        Camera2Logger.debug {
            "UseCaseCameraRequestControlImpl#setParametersAsync: [$type] values = $values" +
                ", optionPriority = $optionPriority"
        }
        return updateCameraStateAsync(
            session = session,
            updateBlock = {
                val currentBundle = infoBundleMap.getOrPut(type) { InfoBundle() }
                infoBundleMap[type] = currentBundle.withParameters(values, optionPriority)
            },
        )
    }

    override fun removeParametersAsync(
        keys: List<CaptureRequest.Key<*>>,
        type: UseCaseCameraRequestControl.Type,
    ): Deferred<Unit> =
        runIfNotClosed {
            runOnSequential {
                Camera2Logger.debug {
                    "UseCaseCameraRequestControlImpl#removeParametersAsync: [$type] keys = $keys"
                }
                updateCameraStateAsync {
                    val currentBundle = infoBundleMap.getOrPut(type) { InfoBundle() }
                    infoBundleMap[type] = currentBundle.withoutParameters(keys)
                }
            }
        } ?: canceledResult

    override fun updateRepeatingRequestAsync(
        isPrimary: Boolean,
        runningUseCases: Collection<UseCase>,
    ): Deferred<Unit> =
        runIfNotClosed {
            runOnSequential {
                Camera2Logger.debug { "UseCaseCameraRequestControlImpl: Building SessionConfig..." }

                val sessionInteropConfig = sessionConfigAdapterProvider?.get()?.sessionInteropConfig
                val sessionConfigAdapter =
                    SessionConfigAdapter(runningUseCases, isPrimary, sessionInteropConfig)
                val sessionConfig =
                    sessionConfigAdapter.getValidSessionConfigOrNull()
                        ?: run {
                            Camera2Logger.debug { "Using default SessionConfig" }
                            SessionConfig.ValidatingBuilder()
                                .apply {
                                    add(
                                        SessionConfig.Builder()
                                            .apply { setTemplateType(DEFAULT_REQUEST_TEMPLATE) }
                                            .build()
                                    )
                                    SessionConfigAdapter.applySessionInteropConfig(
                                        this,
                                        sessionInteropConfig,
                                    )
                                }
                                .build()
                        }

                Camera2Logger.debug {
                    "UseCaseCameraRequestControlImpl: SessionConfig built. Updating state..."
                }

                val streams =
                    useCaseCameraContext.getStreamIdsFromSurfaces(
                        sessionConfig.repeatingCaptureConfig.surfaces
                    )
                Camera2Logger.debug { "UseCaseCameraRequestControlImpl: State update processing." }
                updateCameraStateAsync(streams = streams) {
                    infoBundleMap[UseCaseCameraRequestControl.Type.SESSION_CONFIG] =
                        sessionConfig.toInfoBundle(threads.sequentialExecutor).also { bundle ->
                            bundle.listeners.filterIsInstanceTo(sessionCallbackMaps)
                        }
                }
            }
        } ?: canceledResult

    override fun updateCamera2ConfigAsync(
        config: Config,
        tags: Map<String, Any>,
        listeners: Set<Request.Listener>,
    ): Deferred<Unit> =
        runIfNotClosed {
            runOnSequential {
                Camera2Logger.debug { "UseCaseCameraRequestControlImpl#updateCamera2ConfigAsync" }
                val camera2Config = Camera2ImplConfig(config)
                val mergedListeners = mutableSetOf<Request.Listener>()

                camera2Config.getSessionCaptureCallback()?.let { callback ->
                    val wrapped = CameraUseCaseAdapter.CaptureCallbackContainer.create(callback)
                    mergedListeners.add(
                        CameraCallbackMap.createFor(
                            listOf(wrapped),
                            CameraXExecutors.directExecutor(),
                        )
                    )
                }
                camera2Config.getSessionRepeatingCaptureCallback()?.let { callback ->
                    val wrapped = CameraUseCaseAdapter.CaptureCallbackContainer.create(callback)
                    mergedListeners.add(
                        CameraCallbackMap.createFor(
                            listOf(wrapped),
                            CameraXExecutors.directExecutor(),
                        )
                    )
                }
                // Append request completion listeners after session capture callbacks so all
                // repeating capture callbacks run or enqueue before interop future completion.
                if (listeners.isNotEmpty()) {
                    mergedListeners.add(
                        SequentialCompletionListener(
                            listeners.toTypedArray(),
                            threads.sequentialExecutor,
                        )
                    )
                }

                val template =
                    if (config.containsOption(Camera2ImplConfig.TEMPLATE_TYPE_OPTION)) {
                        RequestTemplate(
                            camera2Config.getCaptureRequestTemplate(
                                CaptureConfig.TEMPLATE_TYPE_NONE
                            )
                        )
                    } else {
                        null
                    }

                updateCameraStateAsync {
                    mergedListeners.filterIsInstanceTo(sessionCallbackMaps)
                    infoBundleMap[UseCaseCameraRequestControl.Type.CAMERA2_CAMERA_CONTROL] =
                        InfoBundle(
                            options = config.extractCamera2ImplConfigBuilder(),
                            tags = tags.toMutableMap(),
                            listeners = mergedListeners,
                            template = template,
                        )
                }
            }
        } ?: canceledResult

    override fun setTorchOnAsync(): Deferred<Result3A> = setTorchOnAsync(session = null)

    override fun setTorchOnAsync(session: CameraGraph.Session?): Deferred<Result3A> =
        setTorchAsync(session, "UseCaseCameraRequestControlImpl#setTorchOnAsync") {
            it.setTorchOn()
        }

    override fun setTorchOffAsync(aeMode: AeMode): Deferred<Result3A> =
        setTorchOffAsync(aeMode, session = null)

    override fun setTorchOffAsync(
        aeMode: AeMode,
        session: CameraGraph.Session?,
    ): Deferred<Result3A> =
        setTorchAsync(session, "UseCaseCameraRequestControlImpl#setTorchOffAsync") {
            it.setTorchOff(aeMode = aeMode)
        }

    private fun setTorchAsync(
        session: CameraGraph.Session?,
        logLabel: String,
        action: (CameraGraph.Session) -> Deferred<Result3A>,
    ): Deferred<Result3A> =
        runIfNotClosed {
            runOnSequential(session) {
                Camera2Logger.debug { logLabel }
                val result =
                    if (session != null) {
                        action(session)
                    } else {
                        useGraphSessionOrFailed { action(it) }
                    }
                // Controller3A.update3A leaves Result3AStateListenerImpl unbounded (timeLimitNs =
                // null), so apply a wall-clock timeout in case the HAL stalls or omits FLASH_MODE.
                result.withTimeoutMillis(default3ATimeoutMillis())
            }
        } ?: submitFailedResult

    override fun startFocusAndMeteringAsync(
        aeRegions: List<MeteringRectangle>?,
        afRegions: List<MeteringRectangle>?,
        awbRegions: List<MeteringRectangle>?,
        aeLockBehavior: Lock3ABehavior?,
        afLockBehavior: Lock3ABehavior?,
        awbLockBehavior: Lock3ABehavior?,
        afTriggerStartAeMode: AeMode?,
        timeLimitNs: Long,
        convergedCondition: ((FrameMetadata) -> Boolean)?,
    ): Deferred<Result3A> =
        runIfNotClosed {
            runCancellableOnSequential {
                Camera2Logger.debug { "UseCaseCameraRequestControlImpl#startFocusAndMeteringAsync" }
                // CameraPipe evaluates 3A timeLimitNs reactively via CaptureResult.SENSOR_TIMESTAMP
                // when frames arrive, and Listener3A only cancels tasks on stopRepeating or
                // CameraGraph stop/close. Bound Stage 1 (pre-trigger AE/AWB convergence inside
                // useGraphSessionOrFailed) with withTimeoutOrNull and Stage 2 (the returned
                // post-trigger AF lock Deferred) with a non-blocking wall-clock timer via
                // withTimeoutMillis, so a stalled HAL while the camera stays open cannot deadlock
                // CameraGraph.Session or block sequentialScope.
                val timeoutMillis =
                    TimeUnit.NANOSECONDS.toMillis(timeLimitNs) + CHECK_3A_TIMEOUT_BUFFER_IN_MS
                useGraphSessionOrFailed {
                        useCaseCameraContext.updateActive3aRegions(
                            aeRegions = aeRegions,
                            afRegions = afRegions,
                            awbRegions = awbRegions,
                        )
                        withTimeoutOrNull(timeoutMillis) {
                            it.lock3A(
                                aeRegions = aeRegions,
                                afRegions = afRegions,
                                awbRegions = awbRegions,
                                aeLockBehavior = aeLockBehavior,
                                afLockBehavior = afLockBehavior,
                                awbLockBehavior = awbLockBehavior,
                                afTriggerStartAeMode = afTriggerStartAeMode,
                                convergedTimeLimitNs = timeLimitNs,
                                lockedTimeLimitNs = timeLimitNs,
                                convergedCondition = convergedCondition,
                            )
                        } ?: timeLimitReachedResult
                    }
                    .withTimeoutMillis(timeoutMillis)
            }
        } ?: submitFailedResult

    override fun cancelFocusAndMeteringAsync(
        aeRegions: List<MeteringRectangle>?,
        afRegions: List<MeteringRectangle>?,
        awbRegions: List<MeteringRectangle>?,
    ): Deferred<Result3A> =
        runIfNotClosed {
            runOnSequential {
                Camera2Logger.debug {
                    "UseCaseCameraRequestControlImpl#cancelFocusAndMeteringAsync"
                }

                // Bound unlock3A with a wall-clock timeout in case the HAL stops delivering frames
                // while the CameraGraph remains open, ensuring update3A still runs inside the same
                // session to reset metering regions and the returned Deferred completes.
                val timeoutMillis = default3ATimeoutMillis()
                var unlockResult: Deferred<Result3A>? = null
                val result = useGraphSessionOrFailed { session ->
                    unlockResult =
                        withTimeoutOrNull(timeoutMillis) {
                            session.unlock3A(ae = true, af = true, awb = true)
                        } ?: timeLimitReachedResult
                    if (aeRegions != null || afRegions != null || awbRegions != null) {
                        useCaseCameraContext.updateActive3aRegions(
                            aeRegions = aeRegions,
                            afRegions = afRegions,
                            awbRegions = awbRegions,
                        )
                        session.update3A(
                            aeRegions = aeRegions,
                            afRegions = afRegions,
                            awbRegions = awbRegions,
                        )
                    } else {
                        unlockResult!!
                    }
                }
                val timedResult = result.withTimeoutMillis(timeoutMillis)
                if (unlockResult != null && unlockResult !== result) {
                    try {
                        withTimeoutOrNull(timeoutMillis) { unlockResult!!.await() }
                    } catch (e: CancellationException) {
                        coroutineContext.ensureActive()
                        Camera2Logger.debug(e) {
                            "unlock3A was cancelled during cancelFocusAndMeteringAsync"
                        }
                    }
                }
                timedResult
            }
        } ?: submitFailedResult

    override fun issueSingleCaptureAsync(
        captureSequence: List<CaptureConfig>,
        @ImageCapture.CaptureMode captureMode: Int,
        @ImageCapture.FlashType flashType: Int,
        @ImageCapture.FlashMode flashMode: Int,
    ): List<Deferred<Void?>> =
        runIfNotClosed {
            threads.confineDeferredListSuspend(captureSequence.size) {
                Camera2Logger.debug { "UseCaseCameraRequestControlImpl#issueSingleCaptureAsync" }

                if (closed || useCaseCameraContext.isGraphClosed) {
                    return@confineDeferredListSuspend failedResults(
                        captureSequence.size,
                        "Capture request is cancelled on closed CameraGraph",
                        ImageCapture.ERROR_CAMERA_CLOSED,
                    )
                }

                if (captureSequence.hasInvalidSurface()) {
                    return@confineDeferredListSuspend failedResults(
                        captureSequence.size,
                        "Capture request failed due to invalid surface",
                    )
                }

                // Resolve requestTemplate up front for pre-capture template checks (e.g.
                // CapturePipelineTorchCorrection), while resolving sessionConfigOptions lazily
                // right before still-request submission so pre-capture updates take effect.
                val requestTemplate = synchronized(infoBundleMap) { infoBundleMap.mergeTemplate() }
                Camera2Logger.debug {
                    "UseCaseCameraRequestControl: Submitting still captures to capture pipeline"
                }
                capturePipeline.submitStillCaptures(
                    configs = captureSequence,
                    requestTemplate = requestTemplate,
                    sessionConfigOptions = {
                        synchronized(infoBundleMap) {
                            if (closed || useCaseCameraContext.isGraphClosed) {
                                null
                            } else {
                                infoBundleMap.mergeOptions()
                            }
                        }
                    },
                    captureMode = captureMode,
                    flashType = flashType,
                    flashMode = flashMode,
                )
            }
        }
            ?: failedResults(
                captureSequence.size,
                "Capture request is cancelled on closed CameraGraph",
                ImageCapture.ERROR_CAMERA_CLOSED,
            )

    override fun update3aRegions(
        aeRegions: List<MeteringRectangle>?,
        afRegions: List<MeteringRectangle>?,
        awbRegions: List<MeteringRectangle>?,
    ): Deferred<Result3A> =
        runIfNotClosed {
            runCancellableOnSequential {
                Camera2Logger.debug { "UseCaseCameraRequestControlImpl#update3aRegions" }
                useGraphSessionOrFailed {
                        useCaseCameraContext.updateActive3aRegions(
                            aeRegions = aeRegions,
                            afRegions = afRegions,
                            awbRegions = awbRegions,
                        )
                        it.update3A(
                            aeRegions = aeRegions,
                            afRegions = afRegions,
                            awbRegions = awbRegions,
                        )
                    }
                    .withTimeoutMillis(default3ATimeoutMillis())
            }
        } ?: submitFailedResult

    override suspend fun awaitSurfaceSetup(): Boolean = useCaseSurfaceManager.awaitSetupCompletion()

    override fun close() {
        Camera2Logger.debug { "UseCaseCameraRequestControl: closed" }
        // A closed CameraGraph may still be retained by CameraPipe (e.g. via its last repeating
        // Request), so release all per-session callback maps created for this control to avoid
        // pinning UseCase- or Camera2Interop-owned capture callbacks.
        synchronized(infoBundleMap) {
            closed = true
            sessionCallbackMaps.forEach { it.clear() }
            sessionCallbackMaps.clear()
            infoBundleMap.clear()
        }
        useCaseCameraState.close()
    }

    private fun failedResults(
        count: Int,
        message: String,
        @ImageCapture.ImageCaptureError imageCaptureError: Int = ImageCapture.ERROR_CAPTURE_FAILED,
    ): List<Deferred<Void?>> =
        List(count) {
            CompletableDeferred<Void>().apply {
                completeExceptionally(ImageCaptureException(imageCaptureError, message, null))
            }
        }

    private fun List<CaptureConfig>.hasInvalidSurface(): Boolean {
        forEach { captureConfig ->
            if (captureConfig.surfaces.isEmpty()) {
                return true
            }
            captureConfig.surfaces.forEach {
                if (useCaseCameraContext.surfaceToStreamMap[it] == null) {
                    return true
                }
            }
        }
        return false
    }

    /**
     * The merge order is the same as the [UseCaseCameraRequestControl.Type] declaration order.
     *
     * Option merge: The earlier merged option in [Config.OptionPriority.OPTIONAL] could be
     * overridden by later merged options. Tag merge: If there is the same tagKey but tagValue is
     * different, the later merge would override the earlier one. Listener merge: merge the
     * listeners into a set.
     */
    private fun Map<UseCaseCameraRequestControl.Type, InfoBundle>.merge(): InfoBundle {
        val mergedBundle = InfoBundle(template = RequestTemplate(DEFAULT_REQUEST_TEMPLATE))
        UseCaseCameraRequestControl.Type.entries.forEach { type ->
            val bundleForType = this@merge[type]

            if (bundleForType != null) {
                mergedBundle.options.insertAllOptions(bundleForType.options.mutableConfig)
                mergedBundle.tags.putAll(bundleForType.tags)
                mergedBundle.listeners.addAll(bundleForType.listeners)
                bundleForType.template?.let { mergedBundle.template = it }
            }
        }
        return mergedBundle
    }

    private fun Map<UseCaseCameraRequestControl.Type, InfoBundle>.mergeTemplate(): RequestTemplate =
        UseCaseCameraRequestControl.Type.entries.asReversed().firstNotNullOfOrNull {
            this[it]?.template
        } ?: RequestTemplate(DEFAULT_REQUEST_TEMPLATE)

    private fun Map<UseCaseCameraRequestControl.Type, InfoBundle>.mergeOptions(): Config =
        Camera2ImplConfig.Builder()
            .apply {
                UseCaseCameraRequestControl.Type.entries.forEach { type ->
                    this@mergeOptions[type]?.let { insertAllOptions(it.options.mutableConfig) }
                }
            }
            .build()

    private fun InfoBundle.toTagBundle(): TagBundle =
        MutableTagBundle.create().also { tagBundle ->
            tags.forEach { (tagKey, tagValue) -> tagBundle.putTag(tagKey, tagValue) }
        }

    private suspend inline fun updateCameraStateAsync(
        streams: Set<StreamId>? = null,
        session: CameraGraph.Session? = null,
        crossinline updateBlock: () -> Unit,
    ): Deferred<Unit> =
        runIfNotClosed {
            val parameters: Map<CaptureRequest.Key<*>, Any>
            val stageResult: Pair<Deferred<Unit>, Boolean>
            var templateToSync: Int? = null
            synchronized(infoBundleMap) {
                if (closed) {
                    return canceledResult
                }
                updateBlock()
                val mergedBundle = infoBundleMap.merge()
                parameters = mergedBundle.options.build().toParameters()
                val template =
                    if (mergedBundle.template!!.value != TEMPLATE_TYPE_NONE) {
                        mergedBundle.template!!.value
                    } else {
                        DEFAULT_REQUEST_TEMPLATE
                    }
                capturePipeline.template = template
                if (state3AControl?.template != template) {
                    templateToSync = template
                }
                stageResult =
                    useCaseCameraState.stageUpdate(
                        parameters = parameters,
                        appendParameters = false,
                        internalParameters =
                            mapOf(CAMERAX_TAG_BUNDLE to mergedBundle.toTagBundle()),
                        appendInternalParameters = false,
                        streams = streams,
                        template = RequestTemplate(template),
                        listeners = mergedBundle.listeners,
                        session = session,
                    )
            }

            if (templateToSync != null) {
                state3AControl?.setTemplateAsync(templateToSync)
            }

            cameraXConfig
                ?.getCamera2CaptureRequestConfigurator()
                ?.configureWithUnchecked(parameters.toMap())

            val (result, shouldSubmit) = stageResult
            if (shouldSubmit) {
                useCaseCameraState.submitLatest(session)
            }
            result
        } ?: canceledResult

    private inline fun <R> runIfNotClosed(block: () -> R): R? {
        return if (!closed) block() else null
    }

    private suspend inline fun useGraphSessionOrFailed(
        crossinline block: suspend (CameraGraph.Session) -> Deferred<Result3A>
    ): Deferred<Result3A> =
        try {
            useCaseCameraContext.useGraphSession { block(it) }
        } catch (e: CancellationException) {
            Camera2Logger.debug(e) { "Cannot acquire the CameraGraph.Session" }
            submitFailedResult
        }

    private fun <T> runOnSequential(
        session: CameraGraph.Session? = null,
        block: suspend () -> Deferred<T>,
    ): Deferred<T> {
        val start =
            if (session != null) {
                CoroutineStart.UNDISPATCHED
            } else {
                threads.determineStartStrategy()
            }
        return threads.confineDeferredSuspend(start = start, block = block)
    }

    private fun <T> runCancellableOnSequential(block: suspend () -> Deferred<T>): Deferred<T> =
        threads.confineDeferredSuspendCancellable(
            start = threads.determineStartStrategy(),
            block = block,
        )

    private fun default3ATimeoutMillis(): Long =
        TimeUnit.NANOSECONDS.toMillis(CameraGraph.Constants3A.DEFAULT_TIME_LIMIT_NS) +
            CHECK_3A_TIMEOUT_BUFFER_IN_MS

    private fun Deferred<Result3A>.withTimeoutMillis(timeoutMillis: Long): Deferred<Result3A> {
        if (isCompleted) return this
        val source = this
        val timedDeferred = CompletableDeferred<Result3A>()
        val timeoutJob =
            threads.sequentialScope.launch(start = CoroutineStart.UNDISPATCHED) {
                delay(timeoutMillis)
                // Cancel source on timeout so unbounded update3A listeners do not remain active in
                // Listener3A.
                if (timedDeferred.complete(Result3A(Result3A.Status.TIME_LIMIT_REACHED))) {
                    source.cancel()
                }
            }
        source.invokeOnCompletion { throwable ->
            if (throwable == null) {
                @OptIn(ExperimentalCoroutinesApi::class)
                timedDeferred.complete(source.getCompleted())
            } else {
                timedDeferred.completeFailing(throwable)
            }
            timeoutJob.cancel()
        }
        timeoutJob.invokeOnCompletion { throwable ->
            if (throwable != null) {
                timedDeferred.completeFailing(throwable)
            }
        }
        timedDeferred.invokeOnCompletion { throwable ->
            if (throwable is CancellationException) {
                timeoutJob.cancel(throwable)
                source.cancel(throwable)
            }
        }
        return timedDeferred
    }

    /**
     * Checks if the current thread is the sequential thread. Returns UNDISPATCHED if true (to
     * execute immediately), DEFAULT otherwise.
     */
    internal fun UseCaseThreads.determineStartStrategy(): CoroutineStart =
        if (isOnSequentialThread()) CoroutineStart.UNDISPATCHED else CoroutineStart.DEFAULT

    @Module
    public abstract class Bindings {
        @UseCaseCameraScope
        @Binds
        public abstract fun bindRequestControl(
            requestControl: DeferredUseCaseCameraRequestControl
        ): UseCaseCameraRequestControl
    }

    public companion object {
        private val submitFailedResult =
            CompletableDeferred(Result3A(Result3A.Status.SUBMIT_FAILED))
        private val timeLimitReachedResult =
            CompletableDeferred(Result3A(Result3A.Status.TIME_LIMIT_REACHED))
        private val canceledResult = CompletableDeferred<Unit>().apply { cancel() }

        public fun SessionConfig.extractCamera2ImplConfigBuilder(): Camera2ImplConfig.Builder {
            val updatedConfig = Camera2ImplConfig.Builder()
            if (expectedFrameRateRange != FRAME_RATE_RANGE_UNSPECIFIED) {
                updatedConfig.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                    expectedFrameRateRange,
                )
            }
            updatedConfig.insertAllOptions(implementationOptions)
            return updatedConfig
        }

        public fun SessionConfig.extractTags(): MutableMap<String, Any> =
            repeatingCaptureConfig.tagBundle.toMap().toMutableMap()

        public fun SessionConfig.extractListeners(
            callbackExecutor: Executor
        ): MutableSet<Request.Listener> =
            if (repeatingCameraCaptureCallbacks.isEmpty()) {
                mutableSetOf()
            } else {
                mutableSetOf(
                    CameraCallbackMap.createFor(repeatingCameraCaptureCallbacks, callbackExecutor)
                )
            }

        public fun SessionConfig.extractTemplate(): RequestTemplate = RequestTemplate(templateType)

        private fun SessionConfig.toInfoBundle(callbackExecutor: Executor): InfoBundle {
            return InfoBundle(
                options = extractCamera2ImplConfigBuilder(),
                tags = extractTags(),
                listeners = extractListeners(callbackExecutor),
                template = extractTemplate(),
            )
        }

        private fun Config.extractCamera2ImplConfigBuilder(): Camera2ImplConfig.Builder {
            val updatedConfig = Camera2ImplConfig.Builder()
            updatedConfig.insertAllOptions(this)
            return updatedConfig
        }
    }
}

public fun TagBundle.toMap(): Map<String, Any> =
    mutableMapOf<String, Any>().also {
        listKeys().forEach { tagKey -> it[tagKey] = getTag(tagKey) as Any }
    }

/**
 * A request completion listener passed to [UseCaseCameraRequestControl.updateCamera2ConfigAsync]
 * that can skip frames it does not care about before a task is dispatched for them.
 */
internal interface FilteredRequestCompletionListener : Request.Listener {
    /**
     * Invoked inline on the camera callback thread for every completed repeating frame, so it must
     * be cheap and thread-safe. Returning `false` skips dispatching [onComplete] for the frame.
     */
    fun shouldDispatchOnComplete(requestMetadata: RequestMetadata): Boolean
}

/**
 * Forwards only [Request.Listener.onComplete] to [listeners] on [executor], skipping any
 * [FilteredRequestCompletionListener] that rejects the frame. Other callbacks are ignored so that
 * idle repeating frames do not post tasks to [executor].
 */
private class SequentialCompletionListener(
    private val listeners: Array<Request.Listener>,
    private val executor: Executor,
) : Request.Listener {
    override fun onComplete(
        requestMetadata: RequestMetadata,
        frameNumber: CameraFrameNumber,
        result: FrameInfo,
    ) {
        for (listener in listeners) {
            if (
                listener is FilteredRequestCompletionListener &&
                    !listener.shouldDispatchOnComplete(requestMetadata)
            ) {
                continue
            }
            executor.execute { listener.onComplete(requestMetadata, frameNumber, result) }
        }
    }
}
