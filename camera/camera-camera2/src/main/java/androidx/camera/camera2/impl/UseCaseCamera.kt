/*
 * Copyright 2020 The Android Open Source Project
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

import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.util.Pair
import androidx.annotation.IntRange
import androidx.camera.camera2.adapter.SessionConfigAdapter
import androidx.camera.camera2.config.CameraConfig
import androidx.camera.camera2.config.UseCaseCameraContext
import androidx.camera.camera2.config.UseCaseCameraScope
import androidx.camera.camera2.pipe.CameraDevices
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.core.ImageCapture
import androidx.camera.core.UseCase
import androidx.camera.core.imagecapture.CameraCapturePipeline
import androidx.camera.core.impl.Config
import dagger.Binds
import dagger.Module
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job

internal val useCaseCameraIds = atomic(0)
internal val defaultOptionPriority = Config.OptionPriority.OPTIONAL

@JvmDefaultWithCompatibility
public interface UseCaseCamera {
    // RequestControl of the UseCaseCamera
    public val requestControl: UseCaseCameraRequestControl

    public fun start()

    public suspend fun getCameraCapturePipeline(
        @ImageCapture.CaptureMode captureMode: Int,
        @ImageCapture.FlashMode flashMode: Int,
        @ImageCapture.FlashType flashType: Int,
    ): CameraCapturePipeline

    public fun setActiveResumeMode(enabled: Boolean) {}

    public fun updateRepeatingRequestAsync(
        isPrimary: Boolean,
        runningUseCases: Collection<UseCase>,
    ): Job

    /**
     * Returns the estimated realtime still capture and processing latency pair in milliseconds, or
     * `null` if unavailable or closed.
     */
    public fun getRealtimeStillCaptureLatency(): Pair<Long, Long>? = null

    /** Sets the active extension strength in range `[0, 100]`. */
    public fun setExtensionStrength(@IntRange(from = 0, to = 100) strength: Int) {}

    // Lifecycle
    /**
     * Closes this [UseCaseCamera]. When [disconnectCameraDevice] is true, the underlying camera
     * device is disconnected right after the graph closes instead of being kept open for reuse
     * (used on full unbind or close for virtual devices).
     */
    public fun close(disconnectCameraDevice: Boolean = false): Job
}

/** API for interacting with a [CameraGraph] that has been configured with a set of [UseCase]'s */
@UseCaseCameraScope
@Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
// Java version required for Dagger
public class UseCaseCameraImpl
@Inject
constructor(
    private val useCaseCameraContext: UseCaseCameraContext,
    private val threads: UseCaseThreads,
    override val requestControl: UseCaseCameraRequestControl,
    private val useCaseSurfaceManagerProvider: Provider<UseCaseSurfaceManager>,
    private val sessionConfigAdapterProvider: Provider<SessionConfigAdapter>,
    private val capturePipelineProvider: Provider<CapturePipeline>,
    private val cameraDevices: CameraDevices,
    private val cameraConfig: CameraConfig,
) : UseCaseCamera {
    private class RealtimeLatencyTarget(
        val stillCaptureStreamId: StreamId,
        val cameraGraph: CameraGraph,
    )

    private val debugId = useCaseCameraIds.incrementAndGet()
    private val closed = atomic(false)
    private val isExtensionRealtimeSupported: Boolean
        get() =
            useCaseCameraContext.isExtensionSession &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    @Volatile private var realtimeLatencyTarget: RealtimeLatencyTarget? = null

    init {
        Camera2Logger.debug { "Configured $this" }
    }

    private val useCaseSurfaceManager by lazy { useCaseSurfaceManagerProvider.get() }
    private val sessionConfigAdapter by lazy { sessionConfigAdapterProvider.get() }
    private val capturePipeline by lazy { capturePipelineProvider.get() }

    override fun start() {
        threads.confineLaunch {
            if (closed.value) {
                Camera2Logger.debug {
                    "UseCaseCamera is closed before starting the CameraGraph, skipping setup."
                }
                return@confineLaunch
            }
            val graph = useCaseCameraContext.graph

            // Configure state listeners now that graph is ready
            useCaseCameraContext.configureCameraStateListener()

            // Start the CameraGraph first before setting up Surfaces.
            graph.start()

            val surfaces = useCaseCameraContext.surfaceToStreamMap

            // Calculate stream ID for extension realtime latency
            val stillCaptureStreamId =
                if (isExtensionRealtimeSupported) {
                    findStillCaptureStreamId()
                } else {
                    null
                }

            Camera2Logger.debug { "Setting up Surfaces with UseCaseSurfaceManager" }
            if (sessionConfigAdapter.isSessionConfigValid()) {
                useCaseSurfaceManager
                    .setupAsync(
                        graph,
                        sessionConfigAdapter,
                        surfaces,
                        onTimeout = useCaseCameraContext::onSurfaceSetupTimeout,
                        onTimeoutRecovered = useCaseCameraContext::onSurfaceSetupTimeoutRecovered,
                    )
                    .invokeOnCompletion { throwable ->
                        // Only show logs for error cases, ignore CancellationException since
                        // the task could be cancelled by UseCaseSurfaceManager#stopAsync().
                        if (throwable != null && throwable !is CancellationException) {
                            Camera2Logger.error(throwable) { "Surface setup error!" }
                        }
                    }
            } else {
                Camera2Logger.error {
                    "Unable to create capture session due to conflicting configurations"
                }
            }

            // Update native realtime latency target
            if (!closed.value && stillCaptureStreamId != null) {
                realtimeLatencyTarget = RealtimeLatencyTarget(stillCaptureStreamId, graph)
                if (closed.value) {
                    realtimeLatencyTarget = null
                }
            }
        }
    }

    private fun findStillCaptureStreamId(): StreamId? {
        val sessionConfig = sessionConfigAdapter.getValidSessionConfigOrNull() ?: return null
        val repeatingSurfaces = sessionConfig.repeatingCaptureConfig.surfaces

        // Find the first surface that is not part of the repeating set
        val stillCaptureSurface =
            sessionConfig.surfaces.firstOrNull { it !in repeatingSurfaces } ?: return null

        // Convert the surface back to a StreamId
        return useCaseCameraContext
            .getStreamIdsFromSurfaces(listOf(stillCaptureSurface))
            .firstOrNull()
    }

    override fun getRealtimeStillCaptureLatency(): Pair<Long, Long>? {
        if (closed.value || !isExtensionRealtimeSupported) {
            return null
        }
        val target = realtimeLatencyTarget ?: return null
        val outputLatency =
            try {
                target.cameraGraph.streams.getOutputLatency(target.stillCaptureStreamId)
            } catch (e: CameraAccessException) {
                Camera2Logger.warn(e) { "Failed to retrieve realtime capture latency." }
                return null
            } catch (e: IllegalStateException) {
                Camera2Logger.warn(e) { "Failed to retrieve realtime capture latency." }
                return null
            } ?: return null
        val captureLatencyMs =
            TimeUnit.NANOSECONDS.toMillis(outputLatency.estimatedCaptureLatencyNs)
        val processingLatencyMs =
            TimeUnit.NANOSECONDS.toMillis(outputLatency.estimatedProcessingLatencyNs)
        return Pair.create(captureLatencyMs, processingLatencyMs)
    }

    override fun setExtensionStrength(@IntRange(from = 0, to = 100) strength: Int) {
        if (closed.value || !isExtensionRealtimeSupported) {
            return
        }
        if (Build.VERSION.SDK_INT >= 34) {
            val clampedStrength = strength.coerceIn(0, 100)
            requestControl.setParametersAsync(
                values = mutableMapOf(CaptureRequest.EXTENSION_STRENGTH to clampedStrength)
            )
        }
    }

    override fun close(disconnectCameraDevice: Boolean): Job {
        return if (closed.compareAndSet(expect = false, update = true)) {
            realtimeLatencyTarget = null
            useCaseCameraContext.onClose()
            requestControl.close()
            threads.confineLaunch {
                Camera2Logger.debug { "Closing $this" }
                useCaseCameraContext.closeGraph()
                if (disconnectCameraDevice) {
                    // Disconnect after closeGraph() so the controller is already CLOSING before
                    // RequestCloseById, and before the first suspension point so sequentialScope
                    // FIFO keeps it ahead of any rebind's RequestOpen.
                    cameraDevices.disconnect(cameraConfig.cameraId)
                }
                useCaseSurfaceManager.stopAsync().await()
            }
        } else {
            CompletableDeferred(Unit)
        }
    }

    override fun setActiveResumeMode(enabled: Boolean) {
        threads.confineLaunch {
            if (closed.value) {
                Camera2Logger.debug {
                    "UseCaseCamera is closed before setActiveResumeMode, skipping setup."
                }
                return@confineLaunch
            }
            useCaseCameraContext.graph.isForeground = enabled
        }
    }

    override fun updateRepeatingRequestAsync(
        isPrimary: Boolean,
        runningUseCases: Collection<UseCase>,
    ): Job {
        return requestControl.updateRepeatingRequestAsync(isPrimary, runningUseCases)
    }

    override fun toString(): String = "UseCaseCamera-$debugId"

    override suspend fun getCameraCapturePipeline(
        @ImageCapture.CaptureMode captureMode: Int,
        @ImageCapture.FlashMode flashMode: Int,
        @ImageCapture.FlashType flashType: Int,
    ): CameraCapturePipeline =
        capturePipeline.getCameraCapturePipeline(captureMode, flashMode, flashType)

    @Module
    public abstract class Bindings {
        @UseCaseCameraScope
        @Binds
        public abstract fun provideUseCaseCamera(useCaseCamera: UseCaseCameraImpl): UseCaseCamera
    }
}
