/*
 * Copyright 2026 The Android Open Source Project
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
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CaptureRequest
import android.util.Pair
import androidx.camera.camera2.adapter.CameraSessionLifecycleAdapter
import androidx.camera.camera2.adapter.CameraStateAdapter
import androidx.camera.camera2.adapter.GraphStateToCameraStateAdapter
import androidx.camera.camera2.adapter.RobolectricCameraPipeTestRunner
import androidx.camera.camera2.adapter.SessionConfigAdapter
import androidx.camera.camera2.config.CameraConfig
import androidx.camera.camera2.config.UseCaseCameraContext
import androidx.camera.camera2.pipe.CameraBackendId
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.GraphState
import androidx.camera.camera2.pipe.OutputId
import androidx.camera.camera2.pipe.StreamGraph
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.testing.FakeCameraDevices
import androidx.camera.camera2.testing.FakeCameraGraph
import androidx.camera.camera2.testing.FakeSurface
import androidx.camera.camera2.testing.FakeUseCaseCameraRequestControl
import androidx.camera.common.CameraId
import androidx.camera.core.impl.CameraExtensionMode
import androidx.camera.core.impl.SessionConfig
import androidx.camera.testing.impl.fakes.FakeUseCase
import com.google.common.truth.Truth.assertThat
import com.google.common.util.concurrent.MoreExecutors
import java.util.concurrent.Executor
import javax.inject.Provider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.mockito.kotlin.any
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricCameraPipeTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class UseCaseCameraRealtimeLatencyTest {

    private val previewSurface = FakeSurface()
    private val captureSurface = FakeSurface()

    private fun createFakeCameraDevices(): FakeCameraDevices {
        val backendId = CameraBackendId("fake-backend")
        return FakeCameraDevices(
            defaultCameraBackendId = backendId,
            concurrentCameraBackendIds = emptySet(),
            cameraMetadataMap = mapOf(backendId to emptyList()),
        )
    }

    @After
    fun tearDown() {
        previewSurface.close()
        captureSurface.close()
    }

    private fun createUseCaseCamera(
        requestControl: FakeUseCaseCameraRequestControl = FakeUseCaseCameraRequestControl(),
        extensionMode: Int = CameraExtensionMode.BOKEH,
        latencyException: Throwable? = null,
        outputLatencyCalls: MutableList<StreamId> = mutableListOf(),
    ): Pair<UseCaseCameraImpl, FakeUseCaseCameraRequestControl> {
        val stillStreamId = StreamId(1)
        val delegateStreamGraph = mock(StreamGraph::class.java)
        val fakeStreamGraph =
            object : StreamGraph by delegateStreamGraph {
                override fun getOutputLatency(
                    streamId: StreamId,
                    outputId: OutputId?,
                ): StreamGraph.OutputLatency? {
                    outputLatencyCalls.add(streamId)
                    latencyException?.let { throw it }
                    return if (streamId == stillStreamId) {
                        StreamGraph.OutputLatency(
                            estimatedCaptureLatencyNs = 150_000_000L,
                            estimatedProcessingLatencyNs = 420_000_000L,
                        )
                    } else {
                        null
                    }
                }
            }

        val delegateGraph = FakeCameraGraph()
        val fakeCameraGraph =
            object : CameraGraph by delegateGraph {
                override val graphState: StateFlow<GraphState> =
                    MutableStateFlow(GraphState.GraphStateStopped)
                override val streams: StreamGraph = fakeStreamGraph

                override fun start() {}

                override fun stop() {}
            }

        val useCase =
            FakeUseCase().apply {
                updateSessionConfigForTesting(
                    SessionConfig.Builder()
                        .apply {
                            setTemplateType(CameraDevice.TEMPLATE_PREVIEW)
                            addSurface(previewSurface)
                            addNonRepeatingSurface(captureSurface)
                        }
                        .build()
                )
            }
        val sessionConfigAdapter = SessionConfigAdapter(listOf(useCase))
        val cameraStateAdapter = CameraStateAdapter(CameraSessionLifecycleAdapter())
        val context =
            UseCaseCameraContext(
                cameraGraphProvider = { fakeCameraGraph },
                cameraStateAdapter = cameraStateAdapter,
                graphStateToCameraStateAdapter = GraphStateToCameraStateAdapter(cameraStateAdapter),
                streamConfigMapProvider = { emptyMap() },
                defaultSurfaceToStreamMap =
                    mapOf(previewSurface to StreamId(0), captureSurface to stillStreamId),
                extensionMode = extensionMode,
            )
        val surfaceManager = mock(UseCaseSurfaceManager::class.java)
        `when`(surfaceManager.setupAsync(any(), any(), any(), any(), any(), any()))
            .thenReturn(CompletableDeferred(true))
        `when`(surfaceManager.stopAsync()).thenReturn(CompletableDeferred(Unit))

        val executor = MoreExecutors.directExecutor()
        val dispatcher = executor.asCoroutineDispatcher()
        val threads = UseCaseThreads(CoroutineScope(Job() + dispatcher), executor, dispatcher)

        val useCaseCamera =
            UseCaseCameraImpl(
                useCaseCameraContext = context,
                threads = threads,
                requestControl = requestControl,
                useCaseSurfaceManagerProvider = Provider { surfaceManager },
                sessionConfigAdapterProvider = Provider { sessionConfigAdapter },
                capturePipelineProvider = Provider { mock(CapturePipeline::class.java) },
                cameraDevices = createFakeCameraDevices(),
                cameraConfig = CameraConfig(CameraId("0")),
            )
        return Pair.create(useCaseCamera, requestControl)
    }

    @Test
    @Config(minSdk = 34)
    fun getRealtimeStillCaptureLatency_extensionApi34Plus_returnsLatencyOnlyWhileActive() {
        val useCaseCamera = createUseCaseCamera().first

        assertThat(useCaseCamera.getRealtimeStillCaptureLatency()).isNull()

        useCaseCamera.start()
        assertThat(useCaseCamera.getRealtimeStillCaptureLatency())
            .isEqualTo(Pair.create(150L, 420L))

        useCaseCamera.close()
        assertThat(useCaseCamera.getRealtimeStillCaptureLatency()).isNull()
    }

    @Test
    @Config(minSdk = 34)
    fun getRealtimeStillCaptureLatency_closeClearsSynchronouslyBeforeConfinedTeardownRuns() {
        val pendingTasks = ArrayDeque<Runnable>()
        val queuedExecutor = Executor { pendingTasks.addLast(it) }
        val queuedDispatcher = queuedExecutor.asCoroutineDispatcher()
        val threads =
            UseCaseThreads(
                CoroutineScope(Job() + queuedDispatcher),
                queuedExecutor,
                queuedDispatcher,
            )
        val stillStreamId = StreamId(1)
        val delegateStreamGraph = mock(StreamGraph::class.java)
        val fakeStreamGraph =
            object : StreamGraph by delegateStreamGraph {
                override fun getOutputLatency(
                    streamId: StreamId,
                    outputId: OutputId?,
                ): StreamGraph.OutputLatency? =
                    StreamGraph.OutputLatency(150_000_000L, 420_000_000L)
            }
        val delegateGraph = FakeCameraGraph()
        val fakeCameraGraph =
            object : CameraGraph by delegateGraph {
                override val graphState: StateFlow<GraphState> =
                    MutableStateFlow(GraphState.GraphStateStopped)
                override val streams: StreamGraph = fakeStreamGraph

                override fun start() {}

                override fun stop() {}
            }
        val useCase =
            FakeUseCase().apply {
                updateSessionConfigForTesting(
                    SessionConfig.Builder()
                        .apply {
                            setTemplateType(CameraDevice.TEMPLATE_PREVIEW)
                            addSurface(previewSurface)
                            addNonRepeatingSurface(captureSurface)
                        }
                        .build()
                )
            }
        val cameraStateAdapter = CameraStateAdapter(CameraSessionLifecycleAdapter())
        val context =
            UseCaseCameraContext(
                cameraGraphProvider = { fakeCameraGraph },
                cameraStateAdapter = cameraStateAdapter,
                graphStateToCameraStateAdapter = GraphStateToCameraStateAdapter(cameraStateAdapter),
                streamConfigMapProvider = { emptyMap() },
                defaultSurfaceToStreamMap =
                    mapOf(previewSurface to StreamId(0), captureSurface to stillStreamId),
                extensionMode = CameraExtensionMode.BOKEH,
            )
        val surfaceManager = mock(UseCaseSurfaceManager::class.java)
        `when`(surfaceManager.setupAsync(any(), any(), any(), any(), any(), any()))
            .thenReturn(CompletableDeferred(true))
        `when`(surfaceManager.stopAsync()).thenReturn(CompletableDeferred(Unit))

        val useCaseCamera =
            UseCaseCameraImpl(
                useCaseCameraContext = context,
                threads = threads,
                requestControl = FakeUseCaseCameraRequestControl(),
                useCaseSurfaceManagerProvider = Provider { surfaceManager },
                sessionConfigAdapterProvider = Provider { SessionConfigAdapter(listOf(useCase)) },
                capturePipelineProvider = Provider { mock(CapturePipeline::class.java) },
                cameraDevices = createFakeCameraDevices(),
                cameraConfig = CameraConfig(CameraId("0")),
            )

        useCaseCamera.start()
        while (pendingTasks.isNotEmpty()) {
            pendingTasks.removeFirst().run()
        }
        assertThat(useCaseCamera.getRealtimeStillCaptureLatency())
            .isEqualTo(Pair.create(150L, 420L))

        // Close without draining pendingTasks: latency must be cleared synchronously.
        useCaseCamera.close()
        assertThat(useCaseCamera.getRealtimeStillCaptureLatency()).isNull()
        while (pendingTasks.isNotEmpty()) {
            pendingTasks.removeFirst().run()
        }
    }

    @Test
    @Config(minSdk = 34)
    fun getRealtimeStillCaptureLatency_normalSession_returnsNullWithoutQueryingStreams() {
        val outputLatencyCalls = mutableListOf<StreamId>()
        val useCaseCamera =
            createUseCaseCamera(
                    extensionMode = CameraExtensionMode.NONE,
                    outputLatencyCalls = outputLatencyCalls,
                )
                .first

        useCaseCamera.start()

        assertThat(useCaseCamera.getRealtimeStillCaptureLatency()).isNull()
        assertThat(outputLatencyCalls).isEmpty()
    }

    @Test
    @Config(maxSdk = 33)
    fun getRealtimeStillCaptureLatency_preApi34_returnsNullWithoutQueryingStreams() {
        val outputLatencyCalls = mutableListOf<StreamId>()
        val useCaseCamera = createUseCaseCamera(outputLatencyCalls = outputLatencyCalls).first

        useCaseCamera.start()

        assertThat(useCaseCamera.getRealtimeStillCaptureLatency()).isNull()
        assertThat(outputLatencyCalls).isEmpty()
    }

    @Test
    @Config(minSdk = 34)
    fun getRealtimeStillCaptureLatency_whenThrowsCameraAccessOrIllegalState_returnsNull() {
        val accessExceptionCamera =
            createUseCaseCamera(
                    latencyException =
                        CameraAccessException(CameraAccessException.CAMERA_DISCONNECTED)
                )
                .first
        accessExceptionCamera.start()
        assertThat(accessExceptionCamera.getRealtimeStillCaptureLatency()).isNull()

        val illegalStateCamera =
            createUseCaseCamera(latencyException = IllegalStateException("closed")).first
        illegalStateCamera.start()
        assertThat(illegalStateCamera.getRealtimeStillCaptureLatency()).isNull()
    }

    @Test
    @Config(minSdk = 34)
    fun setExtensionStrength_api34Plus_clampsRangeAndUpdatesUntilClosed() {
        val pair = createUseCaseCamera()
        val useCaseCamera = pair.first
        val requestControl = pair.second

        useCaseCamera.start()
        useCaseCamera.setExtensionStrength(42)
        useCaseCamera.setExtensionStrength(-5)
        useCaseCamera.setExtensionStrength(150)

        assertThat(requestControl.addParameterCalls)
            .containsExactly(
                mapOf<CaptureRequest.Key<*>, Any>(CaptureRequest.EXTENSION_STRENGTH to 42),
                mapOf<CaptureRequest.Key<*>, Any>(CaptureRequest.EXTENSION_STRENGTH to 0),
                mapOf<CaptureRequest.Key<*>, Any>(CaptureRequest.EXTENSION_STRENGTH to 100),
            )
            .inOrder()

        useCaseCamera.close()
        useCaseCamera.setExtensionStrength(80)
        assertThat(requestControl.addParameterCalls).hasSize(3)
    }

    @Test
    @Config(minSdk = 34)
    fun setExtensionStrength_normalSession_isNoOp() {
        val pair = createUseCaseCamera(extensionMode = CameraExtensionMode.NONE)
        val useCaseCamera = pair.first
        val requestControl = pair.second

        useCaseCamera.start()
        useCaseCamera.setExtensionStrength(42)

        assertThat(requestControl.addParameterCalls).isEmpty()
    }

    @Test
    @Config(maxSdk = 33)
    fun setExtensionStrength_preApi34_isNoOp() {
        val pair = createUseCaseCamera()
        val useCaseCamera = pair.first
        val requestControl = pair.second

        useCaseCamera.start()
        useCaseCamera.setExtensionStrength(42)

        assertThat(requestControl.addParameterCalls).isEmpty()
    }
}
