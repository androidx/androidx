/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.camera.camera2.pipe.compat

import android.os.Build
import android.util.Size
import androidx.camera.camera2.pipe.CameraController
import androidx.camera.camera2.pipe.CameraController.ControllerState
import androidx.camera.camera2.pipe.CameraError
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraGraphId
import androidx.camera.camera2.pipe.CameraPipe
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.CameraSurfaceManager
import androidx.camera.camera2.pipe.MemoryEstimator
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.StrictMode
import androidx.camera.camera2.pipe.SurfaceTracker
import androidx.camera.camera2.pipe.core.TimeSource
import androidx.camera.camera2.pipe.core.TimestampNs
import androidx.camera.camera2.pipe.graph.GraphListener
import androidx.camera.camera2.pipe.graph.StreamGraphImpl
import androidx.camera.camera2.pipe.internal.CameraStatusMonitor
import androidx.camera.camera2.pipe.testing.FakeCamera2DeviceManager
import androidx.camera.camera2.pipe.testing.FakeCamera2MetadataProvider
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.FakeCameraStatusMonitor
import androidx.camera.camera2.pipe.testing.FakeImageReaders
import androidx.camera.camera2.pipe.testing.FakeImageSources
import androidx.camera.camera2.pipe.testing.FakeSurfaces
import androidx.camera.camera2.pipe.testing.FakeThreads
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.camera.common.CameraId
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.ALL_SDKS])
class Camera2CameraControllerTest {
    private val cameraId = CameraId.fromCamera2Id("0")
    private val testScheduler = TestCoroutineScheduler()
    private val testScope = TestScope(testScheduler)
    private val testBackgroundScope = TestScope(testScheduler)
    private val fakeThreads = FakeThreads.fromTestScope(testBackgroundScope)
    private val streamConfig1 =
        CameraStream.Config.create(size = Size(1280, 720), format = StreamFormat.YUV_420_888)
    private val streamId1 = StreamId(1)
    private val fakeGraphConfig =
        CameraGraph.Config(
            cameraId,
            listOf(streamConfig1),
            // Closing the capture session requires setting up and faking the session configuration
            // pipeline end-to-end, which is largely out-of-scope for this test. For now, set it to
            // false for the default behavior.
            flags = CameraGraph.Flags(closeCaptureSessionOnDisconnect = false),
        )
    private val fakeGraphListener: GraphListener = mock()
    private val fakeSurfaceTracker: SurfaceTracker = mock()

    // TODO(b/372258646): Implement a proper fake implementation to simulate status changes.
    private val fakeCameraStatusMonitor = FakeCameraStatusMonitor(cameraId)

    private val fakeCaptureSessionFactory: CaptureSessionFactory = mock()
    private val fakeCaptureSequenceProcessorFactory: Camera2CaptureSequenceProcessorFactory = mock()
    private val fakeCamera2DeviceManager = FakeCamera2DeviceManager()
    private val fakeCameraSurfaceManager = CameraSurfaceManager()
    private val fakeCameraMetadata =
        FakeCameraMetadata.fromTemplate(template = HighEndDeviceTemplate, cameraId = cameraId)
    private val fakeCamera2Quirks =
        Camera2Quirks(
            FakeCamera2MetadataProvider(mapOf(cameraId to fakeCameraMetadata)),
            StrictMode(false),
        )
    private val fakeCamera2SystemState =
        Camera2SystemState(CameraPipe.CameraInteropConfig(), fakeThreads)
    private val fakeTimeSource: TimeSource = mock()
    private val fakeGraphId = CameraGraphId.nextId()
    private val fakeShutdownListener: Camera2CameraController.ShutdownListener = mock()
    private val fakeConcurrentSessionSequencers = ConcurrentSessionSequencers()

    private val fakeSurfaces = FakeSurfaces()
    private val fakeSurface = fakeSurfaces.createFakeSurface(Size(1280, 720))
    private val fakeImageReaders = FakeImageReaders(fakeSurfaces)

    private fun createCamera2CameraController(): Camera2CameraController {
        lateinit var cameraController: CameraController
        val streamGraph =
            StreamGraphImpl(
                fakeCameraMetadata,
                fakeGraphConfig,
                FakeImageSources(fakeImageReaders),
                { cameraController },
                MemoryEstimator.create(),
            )
        cameraController =
            Camera2CameraController(
                cameraGraphId = fakeGraphId,
                graphConfig = fakeGraphConfig,
                scope = testBackgroundScope,
                threads = fakeThreads,
                strictMode = StrictMode(true),
                timeSource = fakeTimeSource,
                camera2Quirks = fakeCamera2Quirks,
                camera2DeviceManager = fakeCamera2DeviceManager,
                camera2SystemState = fakeCamera2SystemState,
                cameraStatusMonitor = fakeCameraStatusMonitor,
                concurrentSessionSequencers = fakeConcurrentSessionSequencers,
                streamGraph = streamGraph,
                cameraSurfaceManager = fakeCameraSurfaceManager,
                surfaceTracker = fakeSurfaceTracker,
                captureSessionFactory = fakeCaptureSessionFactory,
                captureSequenceProcessorFactory = fakeCaptureSequenceProcessorFactory,
                graphListener = fakeGraphListener,
                shutdownListener = fakeShutdownListener,
            )
        return cameraController
    }

    @After
    fun tearDown() {
        fakeSurfaces.close()
    }

    @Test
    fun testShouldRestartOnCameraAvailable() = testScope.runTest {
        val cameraAvailable = CameraStatusMonitor.CameraStatus.CameraAvailable(cameraId)
        val cameraUnavailable = CameraStatusMonitor.CameraStatus.CameraUnavailable(cameraId)

        assertThat(
                Camera2CameraController.shouldRestart(
                    ControllerState.DISCONNECTED,
                    CameraError.ERROR_CAMERA_IN_USE,
                    cameraAvailable,
                    null,
                    TimestampNs(0L),
                )
            )
            .isTrue()

        assertThat(
                Camera2CameraController.shouldRestart(
                    ControllerState.ERROR,
                    CameraError.ERROR_CAMERA_DEVICE,
                    cameraAvailable,
                    null,
                    TimestampNs(0L),
                )
            )
            .isTrue()

        // Do not restart if we had a graph configuration error, which is unrecoverable.
        assertThat(
                Camera2CameraController.shouldRestart(
                    ControllerState.ERROR,
                    CameraError.ERROR_GRAPH_CONFIG,
                    cameraAvailable,
                    null,
                    TimestampNs(0L),
                )
            )
            .isFalse()

        // Do not restart if the camera is unavailable.
        assertThat(
                Camera2CameraController.shouldRestart(
                    ControllerState.ERROR,
                    CameraError.ERROR_CAMERA_DEVICE,
                    cameraUnavailable,
                    null,
                    TimestampNs(0L),
                )
            )
            .isFalse()
    }

    @Test
    fun testShouldRestartOnCameraPrioritiesChanged() = testScope.runTest {
        val cameraAvailable = CameraStatusMonitor.CameraStatus.CameraAvailable(cameraId)
        val cameraUnavailable = CameraStatusMonitor.CameraStatus.CameraUnavailable(cameraId)

        assertThat(
                Camera2CameraController.shouldRestart(
                    ControllerState.DISCONNECTED,
                    CameraError.ERROR_CAMERA_LIMIT_EXCEEDED,
                    cameraAvailable,
                    lastCameraPrioritiesChangedTs = TimestampNs(100L),
                    currentTs = TimestampNs(200L),
                )
            )
            .isTrue()

        // We should restart regardless of whether the camera is available.
        assertThat(
                Camera2CameraController.shouldRestart(
                    ControllerState.DISCONNECTED,
                    CameraError.ERROR_CAMERA_LIMIT_EXCEEDED,
                    cameraUnavailable,
                    lastCameraPrioritiesChangedTs = TimestampNs(100L),
                    currentTs = TimestampNs(200L),
                )
            )
            .isTrue()

        // Do not restart if the last priorities changed signal isn't recent.
        if (Build.VERSION.SDK_INT !in (Build.VERSION_CODES.Q..Build.VERSION_CODES.S_V2)) {
            assertThat(
                    Camera2CameraController.shouldRestart(
                        ControllerState.DISCONNECTED,
                        CameraError.ERROR_CAMERA_DISCONNECTED,
                        cameraUnavailable,
                        lastCameraPrioritiesChangedTs = TimestampNs(100L),
                        currentTs = TimestampNs(500_000_000L), // 500ms
                    )
                )
                .isFalse()
        }

        // Do not restart if we had a camera error and the camera is unavailable.
        assertThat(
                Camera2CameraController.shouldRestart(
                    ControllerState.ERROR,
                    CameraError.ERROR_CAMERA_DISABLED,
                    cameraUnavailable,
                    lastCameraPrioritiesChangedTs = TimestampNs(100L),
                    currentTs = TimestampNs(200L),
                )
            )
            .isFalse()
    }

    @Test
    fun testShouldRestartOnCameraClosed() = testScope.runTest {
        val cameraAvailable = CameraStatusMonitor.CameraStatus.CameraAvailable(cameraId)
        val cameraUnavailable = CameraStatusMonitor.CameraStatus.CameraUnavailable(cameraId)

        assertThat(
                Camera2CameraController.shouldRestart(
                    ControllerState.DISCONNECTED,
                    CameraError.ERROR_CAMERA_DISCONNECTED,
                    cameraAvailable,
                    null,
                    TimestampNs(0L),
                )
            )
            .isTrue()

        if (Build.VERSION.SDK_INT !in (Build.VERSION_CODES.Q..Build.VERSION_CODES.S_V2)) {
            assertThat(
                    Camera2CameraController.shouldRestart(
                        ControllerState.DISCONNECTED,
                        CameraError.ERROR_CAMERA_DISCONNECTED,
                        cameraUnavailable,
                        null,
                        TimestampNs(0L),
                    )
                )
                .isFalse()
        }

        assertThat(
                Camera2CameraController.shouldRestart(
                    ControllerState.DISCONNECTED,
                    CameraError.ERROR_CAMERA_LIMIT_EXCEEDED,
                    cameraUnavailable,
                    lastCameraPrioritiesChangedTs = TimestampNs(100L),
                    currentTs = TimestampNs(200L),
                )
            )
            .isTrue()

        assertThat(
                Camera2CameraController.shouldRestart(
                    ControllerState.ERROR,
                    CameraError.ERROR_CAMERA_OPENER,
                    cameraAvailable,
                    null,
                    TimestampNs(0L),
                )
            )
            .isTrue()

        assertThat(
                Camera2CameraController.shouldRestart(
                    ControllerState.ERROR,
                    CameraError.ERROR_GRAPH_CONFIG,
                    cameraAvailable,
                    null,
                    TimestampNs(0L),
                )
            )
            .isFalse()
    }

    @Test
    fun testShouldRestartMultiResumeQuirk() = testScope.runTest {
        val cameraUnavailable = CameraStatusMonitor.CameraStatus.CameraUnavailable(cameraId)

        if (Build.VERSION.SDK_INT in (Build.VERSION_CODES.Q..Build.VERSION_CODES.S_V2)) {
            assertThat(
                    Camera2CameraController.shouldRestart(
                        ControllerState.DISCONNECTED,
                        CameraError.ERROR_CAMERA_IN_USE,
                        cameraUnavailable,
                        null,
                        TimestampNs(0L),
                    )
                )
                .isTrue()
        } else {
            assertThat(
                    Camera2CameraController.shouldRestart(
                        ControllerState.DISCONNECTED,
                        CameraError.ERROR_CAMERA_IN_USE,
                        cameraUnavailable,
                        null,
                        TimestampNs(0L),
                    )
                )
                .isFalse()
        }
    }

    @Test
    fun testCanCreateCamera2CameraController() = testScope.runTest {
        val cameraController = createCamera2CameraController()
        testScheduler.advanceUntilIdle()
        cameraController.close()
    }

    @Test
    fun testControllerStartCreatesCaptureSession() = testScope.runTest {
        val cameraController = createCamera2CameraController()
        cameraController.updateSurfaceMap(mapOf(streamId1 to fakeSurface))
        cameraController.start()
        fakeCamera2DeviceManager.simulateCameraOpen(cameraId)
        testScheduler.advanceUntilIdle()
        verify(fakeCaptureSessionFactory, times(1)).create(any(), any(), any())
        cameraController.close()
    }

    @Test
    fun testControllerStateDoesNotChangeAfterClosed() = testScope.runTest {
        val cameraController = createCamera2CameraController()
        cameraController.updateSurfaceMap(mapOf(streamId1 to fakeSurface))
        cameraController.start()
        testScheduler.advanceUntilIdle()

        cameraController.close()
        testScheduler.advanceUntilIdle()
        assertThat(cameraController.controllerState).isEqualTo(ControllerState.CLOSED)

        fakeCamera2DeviceManager.simulateCameraError(cameraId, CameraError.ERROR_CAMERA_DEVICE)
        testScheduler.advanceUntilIdle()
        assertThat(cameraController.controllerState).isEqualTo(ControllerState.CLOSED)

        fakeCamera2DeviceManager.simulateCameraError(cameraId, CameraError.ERROR_CAMERA_IN_USE)
        testScheduler.advanceUntilIdle()
        assertThat(cameraController.controllerState).isEqualTo(ControllerState.CLOSED)
    }

    @Test
    fun testControllerStateErrorWhenNonrecoverableCameraError() = testScope.runTest {
        val cameraController = createCamera2CameraController()
        cameraController.updateSurfaceMap(mapOf(streamId1 to fakeSurface))
        cameraController.start()
        fakeCamera2DeviceManager.simulateCameraOpen(cameraId)
        testScheduler.advanceUntilIdle()

        fakeCameraStatusMonitor.simulateCameraUnavailable()
        fakeCamera2DeviceManager.simulateCameraError(cameraId, CameraError.ERROR_CAMERA_DEVICE)
        testScheduler.advanceUntilIdle()

        assertThat(cameraController.controllerState).isEqualTo(ControllerState.ERROR)

        cameraController.close()
    }

    @Test
    fun testControllerStateDisconnectedWhenRecoverableCameraError() =
        testScope.runTest(20.seconds) {
            val cameraController = createCamera2CameraController()
            cameraController.updateSurfaceMap(mapOf(streamId1 to fakeSurface))
            cameraController.start()
            fakeCamera2DeviceManager.simulateCameraOpen(cameraId)
            testScheduler.advanceUntilIdle()

            fakeCameraStatusMonitor.simulateCameraUnavailable()
            fakeCamera2DeviceManager.simulateCameraError(cameraId, CameraError.ERROR_CAMERA_IN_USE)
            testScheduler.advanceUntilIdle()

            if (Build.VERSION.SDK_INT in (Build.VERSION_CODES.Q..Build.VERSION_CODES.S_V2)) {
                // Between Android Q and S_V2, we have a quirk that institutes an immediate restart,
                // since we're unable to get reliable onCameraAccessPrioritiesChanged signals.
                assertThat(cameraController.controllerState).isEqualTo(ControllerState.STARTED)
            } else {
                assertThat(cameraController.controllerState).isEqualTo(ControllerState.DISCONNECTED)
            }

            cameraController.close()
        }

    @Test
    fun testControllerRestartsWhenCameraAvailableAfterCameraError() =
        testScope.runTest(20.seconds) {
            val cameraController = createCamera2CameraController()
            cameraController.updateSurfaceMap(mapOf(streamId1 to fakeSurface))
            cameraController.start()
            fakeCamera2DeviceManager.simulateCameraOpen(cameraId)
            testScheduler.advanceUntilIdle()

            fakeCameraStatusMonitor.simulateCameraUnavailable()
            fakeCamera2DeviceManager.simulateCameraError(cameraId, CameraError.ERROR_CAMERA_SERVICE)
            testScheduler.advanceUntilIdle()

            fakeCameraStatusMonitor.simulateCameraAvailable()
            testScheduler.advanceUntilIdle()
            assertThat(cameraController.controllerState).isEqualTo(ControllerState.STARTED)
            verify(fakeCaptureSessionFactory, times(1)).create(any(), any(), any())

            cameraController.close()
        }

    @Test
    fun testControllerRestartsWhenCameraAvailableAfterCameraDisconnected() =
        testScope.runTest(20.seconds) {
            val cameraController = createCamera2CameraController()
            cameraController.updateSurfaceMap(mapOf(streamId1 to fakeSurface))
            cameraController.start()
            fakeCamera2DeviceManager.simulateCameraOpen(cameraId)
            testScheduler.advanceUntilIdle()

            fakeCameraStatusMonitor.simulateCameraUnavailable()
            fakeCamera2DeviceManager.simulateCameraError(cameraId, CameraError.ERROR_CAMERA_IN_USE)
            testScheduler.advanceUntilIdle()

            fakeCameraStatusMonitor.simulateCameraAvailable()
            testScheduler.advanceUntilIdle()
            assertThat(cameraController.controllerState).isEqualTo(ControllerState.STARTED)
            verify(fakeCaptureSessionFactory, times(1)).create(any(), any(), any())

            cameraController.close()
        }

    @Test
    fun testControllerDoesNotRestartWhenCameraAvailableAfterGraphConfigError() =
        testScope.runTest(20.seconds) {
            val cameraController = createCamera2CameraController()
            cameraController.updateSurfaceMap(mapOf(streamId1 to fakeSurface))
            cameraController.start()
            fakeCamera2DeviceManager.simulateCameraOpen(cameraId)
            testScheduler.advanceUntilIdle()

            fakeCameraStatusMonitor.simulateCameraUnavailable()
            fakeCamera2DeviceManager.simulateCameraError(cameraId, CameraError.ERROR_GRAPH_CONFIG)
            testScheduler.advanceUntilIdle()

            fakeCameraStatusMonitor.simulateCameraAvailable()
            testScheduler.advanceUntilIdle()
            assertThat(cameraController.controllerState).isEqualTo(ControllerState.ERROR)

            cameraController.close()
        }

    @Test
    fun testControllerDoesNotRestartWhenCameraPrioritiesChangedAfterCameraError() =
        testScope.runTest(20.seconds) {
            val cameraController = createCamera2CameraController()
            cameraController.updateSurfaceMap(mapOf(streamId1 to fakeSurface))
            cameraController.start()
            fakeCamera2DeviceManager.simulateCameraOpen(cameraId)
            testScheduler.advanceUntilIdle()

            fakeCameraStatusMonitor.simulateCameraUnavailable()
            fakeCamera2DeviceManager.simulateCameraError(cameraId, CameraError.ERROR_CAMERA_DEVICE)
            testScheduler.advanceUntilIdle()

            fakeCameraStatusMonitor.simulateCameraPrioritiesChanged()
            testScheduler.advanceUntilIdle()
            assertThat(cameraController.controllerState).isEqualTo(ControllerState.ERROR)

            cameraController.close()
        }

    @Test
    fun testControllerRestartsWhenCameraPrioritiesChangedAfterCameraDisconnected() =
        testScope.runTest(20.seconds) {
            val cameraController = createCamera2CameraController()
            cameraController.updateSurfaceMap(mapOf(streamId1 to fakeSurface))
            cameraController.start()
            fakeCamera2DeviceManager.simulateCameraOpen(cameraId)
            testScheduler.advanceUntilIdle()

            fakeCameraStatusMonitor.simulateCameraUnavailable()
            fakeCamera2DeviceManager.simulateCameraError(cameraId, CameraError.ERROR_CAMERA_IN_USE)
            testScheduler.advanceUntilIdle()

            fakeCameraStatusMonitor.simulateCameraPrioritiesChanged()
            fakeCameraStatusMonitor.simulateCameraAvailable()
            testScheduler.advanceUntilIdle()
            assertThat(cameraController.controllerState).isEqualTo(ControllerState.STARTED)
            verify(fakeCaptureSessionFactory, times(1)).create(any(), any(), any())

            cameraController.close()
        }

    @Test
    fun testControllerStopThenCloseDoesNotCrash() =
        testScope.runTest(20.seconds) {
            val cameraController = createCamera2CameraController()
            cameraController.updateSurfaceMap(mapOf(streamId1 to fakeSurface))
            cameraController.start()
            fakeCamera2DeviceManager.simulateCameraOpen(cameraId)
            testScheduler.advanceUntilIdle()

            cameraController.stop()
            testScheduler.advanceUntilIdle()

            cameraController.close()
            testScheduler.advanceUntilIdle()

            assertThat(cameraController.controllerState).isEqualTo(ControllerState.CLOSED)
        }

    @Test
    fun testControllerMultipleStopsDoNotCrash() =
        testScope.runTest(20.seconds) {
            val cameraController = createCamera2CameraController()
            cameraController.updateSurfaceMap(mapOf(streamId1 to fakeSurface))
            cameraController.start()
            fakeCamera2DeviceManager.simulateCameraOpen(cameraId)
            testScheduler.advanceUntilIdle()

            cameraController.stop()
            testScheduler.advanceUntilIdle()

            cameraController.stop()
            testScheduler.advanceUntilIdle()

            cameraController.close()
        }

    @Test
    fun testControllerCanStartAfterCameraClosed() =
        testScope.runTest(20.seconds) {
            val cameraController = createCamera2CameraController()
            cameraController.updateSurfaceMap(mapOf(streamId1 to fakeSurface))
            cameraController.start()
            val firstCamera = checkNotNull(fakeCamera2DeviceManager.getFakeVirtualCamera(cameraId))
            fakeCamera2DeviceManager.simulateCameraOpen(cameraId)
            testScheduler.advanceUntilIdle()
            verify(fakeCaptureSessionFactory, times(1)).create(any(), any(), any())

            fakeCamera2DeviceManager.simulateCameraClose(cameraId)
            testScheduler.advanceUntilIdle()
            assertThat(cameraController.controllerState).isEqualTo(ControllerState.STOPPED)
            assertThat(firstCamera.isDisconnected).isTrue()

            cameraController.start()
            fakeCamera2DeviceManager.simulateCameraOpen(cameraId)
            testScheduler.advanceUntilIdle()
            assertThat(cameraController.controllerState).isEqualTo(ControllerState.STARTED)
            verify(fakeCaptureSessionFactory, times(2)).create(any(), any(), any())

            cameraController.close()
        }

    @Test
    fun testControllerCanStartAfterCameraError() =
        testScope.runTest(20.seconds) {
            val cameraController = createCamera2CameraController()
            cameraController.updateSurfaceMap(mapOf(streamId1 to fakeSurface))
            cameraController.start()
            val firstCamera = checkNotNull(fakeCamera2DeviceManager.getFakeVirtualCamera(cameraId))
            fakeCamera2DeviceManager.simulateCameraOpen(cameraId)
            testScheduler.advanceUntilIdle()
            verify(fakeCaptureSessionFactory, times(1)).create(any(), any(), any())

            fakeCameraStatusMonitor.simulateCameraUnavailable()
            fakeCamera2DeviceManager.simulateCameraError(cameraId, CameraError.ERROR_CAMERA_DEVICE)
            testScheduler.advanceUntilIdle()
            assertThat(cameraController.controllerState).isEqualTo(ControllerState.ERROR)
            assertThat(firstCamera.isDisconnected).isTrue()

            cameraController.start()
            fakeCamera2DeviceManager.simulateCameraOpen(cameraId)
            testScheduler.advanceUntilIdle()
            assertThat(cameraController.controllerState).isEqualTo(ControllerState.STARTED)
            verify(fakeCaptureSessionFactory, times(2)).create(any(), any(), any())

            cameraController.close()
        }

    @Test
    fun testControllerCanStartAfterCameraDisconnected() =
        testScope.runTest(20.seconds) {
            val cameraController = createCamera2CameraController()
            cameraController.updateSurfaceMap(mapOf(streamId1 to fakeSurface))
            cameraController.start()
            val firstCamera = checkNotNull(fakeCamera2DeviceManager.getFakeVirtualCamera(cameraId))
            fakeCamera2DeviceManager.simulateCameraOpen(cameraId)
            testScheduler.advanceUntilIdle()
            verify(fakeCaptureSessionFactory, times(1)).create(any(), any(), any())

            fakeCameraStatusMonitor.simulateCameraUnavailable()
            fakeCamera2DeviceManager.simulateCameraError(cameraId, CameraError.ERROR_CAMERA_IN_USE)
            testScheduler.advanceUntilIdle()
            assertThat(firstCamera.isDisconnected).isTrue()

            if (Build.VERSION.SDK_INT !in (Build.VERSION_CODES.Q..Build.VERSION_CODES.S_V2)) {
                assertThat(cameraController.controllerState).isEqualTo(ControllerState.DISCONNECTED)
                cameraController.start()
            }
            fakeCamera2DeviceManager.simulateCameraOpen(cameraId)
            testScheduler.advanceUntilIdle()
            assertThat(cameraController.controllerState).isEqualTo(ControllerState.STARTED)
            verify(fakeCaptureSessionFactory, times(2)).create(any(), any(), any())

            cameraController.close()
        }

    @Test
    fun testControllerIgnoresLateStateClosedAfterStop() =
        testScope.runTest(20.seconds) {
            val cameraController = createCamera2CameraController()
            cameraController.updateSurfaceMap(mapOf(streamId1 to fakeSurface))
            cameraController.start()
            fakeCamera2DeviceManager.simulateCameraOpen(cameraId)
            testScheduler.advanceUntilIdle()

            fakeCameraStatusMonitor.simulateCameraAvailable()
            cameraController.stop()
            testScheduler.advanceUntilIdle()
            assertThat(cameraController.controllerState).isEqualTo(ControllerState.STOPPING)

            fakeCamera2DeviceManager.simulateCameraError(cameraId, CameraError.ERROR_CAMERA_IN_USE)
            testScheduler.advanceUntilIdle()
            assertThat(cameraController.controllerState).isEqualTo(ControllerState.STOPPING)
            verify(fakeCaptureSessionFactory, times(1)).create(any(), any(), any())

            cameraController.close()
        }
}
