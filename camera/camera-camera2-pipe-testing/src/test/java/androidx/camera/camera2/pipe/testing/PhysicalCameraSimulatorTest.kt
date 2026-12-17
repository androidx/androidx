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

package androidx.camera.camera2.pipe.testing

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.util.Size
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.FrameGraph
import androidx.camera.camera2.pipe.ImageSourceConfig
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.media.ImageReaderWrapper
import androidx.camera.camera2.pipe.testing.FakeMetadata.Companion.TEST_KEY
import androidx.camera.common.CameraId
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.SdkSuppress
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class PhysicalCameraSimulatorTest {
    private val testScope = TestScope()
    private val context = ApplicationProvider.getApplicationContext() as Context

    private val logicalCamera = CameraId("0")
    private val physicalCamera5 = CameraId("5")
    private val physicalCamera6 = CameraId("6")
    private val unconfiguredCamera = CameraId("9")

    private val logicalCameraMetadata =
        FakeCameraMetadata.fromTemplate(
            template = HighEndDeviceTemplate,
            cameraId = logicalCamera,
            lensFacing = CameraCharacteristics.LENS_FACING_BACK,
            physicalMetadata =
                mapOf(
                    physicalCamera5 to FakeCameraMetadata(cameraId = physicalCamera5),
                    physicalCamera6 to FakeCameraMetadata(cameraId = physicalCamera6),
                ),
        )

    private val logicalYuvConfig =
        CameraStream.Config.create(Size(1280, 720), StreamFormat.YUV_420_888)
    private val cam5RawConfig =
        CameraStream.Config.create(Size(4032, 3024), StreamFormat.RAW_SENSOR, physicalCamera5)
    private val cam6RawConfig =
        CameraStream.Config.create(Size(4032, 3024), StreamFormat.RAW_SENSOR, physicalCamera6)

    private val logicalYuvImageSourceConfig =
        CameraStream.Config.create(
            Size(1280, 720),
            StreamFormat.YUV_420_888,
            imageSourceConfig = ImageSourceConfig(capacity = 4),
        )
    private val cam5RawImageSourceConfig =
        CameraStream.Config.create(
            Size(4032, 3024),
            StreamFormat.RAW_SENSOR,
            camera = physicalCamera5,
            imageSourceConfig = ImageSourceConfig(capacity = 4),
        )

    private fun createCameraGraphSimulator(
        streams: List<CameraStream.Config> = listOf(logicalYuvConfig, cam5RawConfig),
        defaultParameters: Map<*, Any?> = emptyMap<Any, Any?>(),
        defaultPhysicalParameters: Map<CameraId, Map<*, Any?>> = emptyMap(),
        requiredPhysicalParameters: Map<CameraId, Map<*, Any?>> = emptyMap(),
    ): CameraGraphSimulator =
        CameraGraphSimulator.create(
            testScope,
            context,
            logicalCameraMetadata,
            CameraGraph.Config(
                camera = logicalCamera,
                streams = streams,
                defaultParameters = defaultParameters,
                defaultPhysicalParameters = defaultPhysicalParameters,
                requiredPhysicalParameters = requiredPhysicalParameters,
            ),
        )

    private fun CameraGraphSimulator.startAndInitialize() {
        start()
        initializeSurfaces()
        simulateCameraStarted()
    }

    @Test
    fun cameraGraphSimulator_physicalMetadata_usesPhysicalCameraIdAndTimestamp() =
        testScope.runTest {
            createCameraGraphSimulator().use { simulator ->
                val logicalStream = requireNotNull(simulator.streams[logicalYuvConfig])
                val cam5Stream = requireNotNull(simulator.streams[cam5RawConfig])
                val listener = FakeRequestListener()
                val request =
                    Request(
                        streams = listOf(logicalStream.id, cam5Stream.id),
                        listeners = listOf(listener),
                    )
                simulator.acquireSession().use { it.submit(request) }
                simulator.startAndInitialize()

                val frame = simulator.simulateNextFrame()
                val explicitPhysical =
                    mapOf<CameraId, Map<CaptureResult.Key<*>, Any?>>(
                        physicalCamera5 to mapOf(CaptureResult.LENS_APERTURE to 1.8f)
                    )
                frame.simulateTotalCaptureResult(physicalResultMetadata = explicitPhysical)
                frame.simulateComplete(physicalResultMetadata = explicitPhysical)

                val totalCam5 =
                    requireNotNull(
                        listener.onTotalCaptureResultFlow.first().frameInfo[physicalCamera5]
                    )
                assertThat(totalCam5.camera).isEqualTo(physicalCamera5)
                assertThat(totalCam5.camera).isNotEqualTo(logicalCamera)
                assertThat(totalCam5[CaptureResult.LENS_APERTURE]).isEqualTo(1.8f)
                assertThat(totalCam5[CaptureResult.SENSOR_TIMESTAMP])
                    .isEqualTo(frame.timestampNanos)

                val completeCam5 =
                    requireNotNull(listener.onCompleteFlow.first().frameInfo[physicalCamera5])
                assertThat(completeCam5.camera).isEqualTo(physicalCamera5)
                assertThat(completeCam5[CaptureResult.LENS_APERTURE]).isEqualTo(1.8f)
                assertThat(completeCam5[CaptureResult.SENSOR_TIMESTAMP])
                    .isEqualTo(frame.timestampNanos)
            }
        }

    @Test
    fun cameraGraphSimulator_autoMapsPhysicalParamsAndAppliesExplicitOverrides() =
        testScope.runTest {
            createCameraGraphSimulator(
                    streams = listOf(logicalYuvConfig, cam5RawConfig, cam6RawConfig)
                )
                .use { simulator ->
                    val logicalStream = requireNotNull(simulator.streams[logicalYuvConfig])
                    val cam5Stream = requireNotNull(simulator.streams[cam5RawConfig])
                    val cam6Stream = requireNotNull(simulator.streams[cam6RawConfig])
                    val listener = FakeRequestListener()
                    val request =
                        Request(
                            streams = listOf(logicalStream.id, cam5Stream.id, cam6Stream.id),
                            physicalParameters =
                                mapOf(
                                    physicalCamera5 to
                                        mapOf(
                                            CaptureRequest.EDGE_MODE to
                                                CaptureRequest.EDGE_MODE_HIGH_QUALITY,
                                            CaptureRequest.NOISE_REDUCTION_MODE to
                                                CaptureRequest.NOISE_REDUCTION_MODE_FAST,
                                            CaptureRequest.LENS_APERTURE to 1.8f,
                                            TEST_KEY to 99,
                                        ),
                                    // Metadata.Key-only physical params must not create empty
                                    // CaptureResult metadata for cam6 unless explicitly supplied.
                                    physicalCamera6 to mapOf(TEST_KEY to 42),
                                ),
                            listeners = listOf(listener),
                        )
                    simulator.acquireSession().use { it.submit(request) }
                    simulator.startAndInitialize()

                    val frame = simulator.simulateNextFrame()
                    frame.simulateTotalCaptureResult()
                    val customCam5Timestamp = 999_000L
                    frame.simulateComplete(
                        physicalResultMetadata =
                            mapOf(
                                physicalCamera5 to
                                    mapOf(
                                        CaptureResult.LENS_APERTURE to 2.8f,
                                        CaptureResult.NOISE_REDUCTION_MODE to null,
                                        CaptureResult.LENS_FOCAL_LENGTH to 6.5f,
                                        CaptureResult.SENSOR_TIMESTAMP to customCam5Timestamp,
                                    ),
                                physicalCamera6 to mapOf(CaptureResult.LENS_APERTURE to 2.4f),
                            )
                    )

                    val totalInfo = listener.onTotalCaptureResultFlow.first().frameInfo
                    val totalCam5 = requireNotNull(totalInfo[physicalCamera5])
                    assertThat(totalCam5.camera).isEqualTo(physicalCamera5)
                    assertThat(totalCam5[CaptureResult.SENSOR_TIMESTAMP])
                        .isEqualTo(frame.timestampNanos)
                    assertThat(totalCam5[CaptureResult.EDGE_MODE])
                        .isEqualTo(CaptureResult.EDGE_MODE_HIGH_QUALITY)
                    assertThat(totalCam5[CaptureResult.NOISE_REDUCTION_MODE])
                        .isEqualTo(CaptureResult.NOISE_REDUCTION_MODE_FAST)
                    assertThat(totalCam5[CaptureResult.LENS_APERTURE]).isEqualTo(1.8f)
                    assertThat(totalInfo[physicalCamera6]).isNull()
                    assertThat(totalInfo.requestMetadata[physicalCamera5, TEST_KEY]).isEqualTo(99)
                    assertThat(totalInfo.requestMetadata[physicalCamera6, TEST_KEY]).isEqualTo(42)

                    val completeInfo = listener.onCompleteFlow.first().frameInfo
                    val completeCam5 = requireNotNull(completeInfo[physicalCamera5])
                    assertThat(completeCam5.camera).isEqualTo(physicalCamera5)
                    assertThat(completeCam5[CaptureResult.SENSOR_TIMESTAMP])
                        .isEqualTo(customCam5Timestamp)
                    assertThat(completeCam5[CaptureResult.EDGE_MODE])
                        .isEqualTo(CaptureResult.EDGE_MODE_HIGH_QUALITY)
                    assertThat(completeCam5[CaptureResult.NOISE_REDUCTION_MODE]).isNull()
                    assertThat(completeCam5[CaptureResult.LENS_APERTURE]).isEqualTo(2.8f)
                    assertThat(completeCam5[CaptureResult.LENS_FOCAL_LENGTH]).isEqualTo(6.5f)

                    val completeCam6 = requireNotNull(completeInfo[physicalCamera6])
                    assertThat(completeCam6.camera).isEqualTo(physicalCamera6)
                    assertThat(completeCam6[CaptureResult.SENSOR_TIMESTAMP])
                        .isEqualTo(frame.timestampNanos)
                    assertThat(completeCam6[CaptureResult.LENS_APERTURE]).isEqualTo(2.4f)
                }
        }

    @Test
    fun cameraGraphSimulator_simulateAndCompleteNextFrame_propagatesPhysicalResultOverrides() =
        testScope.runTest {
            createCameraGraphSimulator().use { simulator ->
                val logicalStream = requireNotNull(simulator.streams[logicalYuvConfig])
                val cam5Stream = requireNotNull(simulator.streams[cam5RawConfig])
                val logicalReader = simulator.fakeImageReaders.create(logicalStream, capacity = 4)
                val cam5Reader = simulator.fakeImageReaders.create(cam5Stream, capacity = 4)
                val closeListener = ImageReaderWrapper.OnImageListener { _, _, img -> img.close() }
                logicalReader.onImageListener = closeListener
                cam5Reader.onImageListener = closeListener
                try {
                    val listener = FakeRequestListener()
                    simulator.setSurface(logicalStream.id, logicalReader.surface)
                    simulator.setSurface(cam5Stream.id, cam5Reader.surface)
                    simulator.start()
                    simulator.simulateCameraStarted()

                    val request =
                        Request(
                            streams = listOf(logicalStream.id, cam5Stream.id),
                            physicalParameters =
                                mapOf(
                                    physicalCamera5 to
                                        mapOf(
                                            CaptureRequest.EDGE_MODE to
                                                CaptureRequest.EDGE_MODE_HIGH_QUALITY,
                                            CaptureRequest.LENS_APERTURE to 1.8f,
                                        )
                                ),
                            listeners = listOf(listener),
                        )
                    simulator.acquireSession().use { it.submit(request) }

                    val completedFrame =
                        simulator.simulateAndCompleteNextFrame(
                            physicalResultMetadata =
                                mapOf(
                                    physicalCamera5 to
                                        mapOf(
                                            CaptureResult.LENS_APERTURE to 4.0f,
                                            CaptureResult.LENS_FOCAL_LENGTH to 7.2f,
                                        )
                                )
                        )
                    advanceUntilIdle()

                    val totalCam5 =
                        requireNotNull(
                            listener.onTotalCaptureResultFlow.first().frameInfo[physicalCamera5]
                        )
                    assertThat(totalCam5.camera).isEqualTo(physicalCamera5)
                    assertThat(totalCam5[CaptureResult.SENSOR_TIMESTAMP])
                        .isEqualTo(completedFrame.timestampNanos)
                    assertThat(totalCam5[CaptureResult.EDGE_MODE])
                        .isEqualTo(CaptureResult.EDGE_MODE_HIGH_QUALITY)
                    assertThat(totalCam5[CaptureResult.LENS_APERTURE]).isEqualTo(4.0f)
                    assertThat(totalCam5[CaptureResult.LENS_FOCAL_LENGTH]).isEqualTo(7.2f)

                    val completeCam5 =
                        requireNotNull(listener.onCompleteFlow.first().frameInfo[physicalCamera5])
                    assertThat(completeCam5.camera).isEqualTo(physicalCamera5)
                    assertThat(completeCam5[CaptureResult.EDGE_MODE])
                        .isEqualTo(CaptureResult.EDGE_MODE_HIGH_QUALITY)
                    assertThat(completeCam5[CaptureResult.LENS_APERTURE]).isEqualTo(4.0f)
                    assertThat(completeCam5[CaptureResult.LENS_FOCAL_LENGTH]).isEqualTo(7.2f)

                    logicalReader.checkImagesClosed()
                    cam5Reader.checkImagesClosed()
                } finally {
                    logicalReader.close()
                    cam5Reader.close()
                }
            }
        }

    @SdkSuppress(minSdkVersion = 31)
    @Test
    fun cameraGraphSimulator_ccqbMultiCamera_configGraphAndRequestPrecedence() = testScope.runTest {
        createCameraGraphSimulator(
                defaultParameters =
                    mapOf(
                        CaptureRequest.SENSOR_PIXEL_MODE to CaptureRequest.SENSOR_PIXEL_MODE_DEFAULT
                    ),
                defaultPhysicalParameters =
                    mapOf(
                        physicalCamera5 to
                            mapOf(
                                CaptureRequest.SENSOR_PIXEL_MODE to
                                    CaptureRequest.SENSOR_PIXEL_MODE_DEFAULT,
                                CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_OFF,
                                CaptureRequest.NOISE_REDUCTION_MODE to
                                    CaptureRequest.NOISE_REDUCTION_MODE_OFF,
                            )
                    ),
                requiredPhysicalParameters =
                    mapOf(
                        physicalCamera5 to
                            mapOf(
                                CaptureRequest.NOISE_REDUCTION_MODE to
                                    CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY
                            )
                    ),
            )
            .use { simulator ->
                val logicalStream = requireNotNull(simulator.streams[logicalYuvConfig])
                val cam5Stream = requireNotNull(simulator.streams[cam5RawConfig])
                simulator.startAndInitialize()

                // Dynamic graph.parameters overrides defaultPhysicalParameters.
                simulator.parameters[physicalCamera5, CaptureRequest.EDGE_MODE] =
                    CaptureRequest.EDGE_MODE_FAST

                val ccqbListener = FakeRequestListener()
                val ccqbRequest =
                    Request(
                        streams = listOf(logicalStream.id, cam5Stream.id),
                        physicalParameters =
                            mapOf(
                                physicalCamera5 to
                                    mapOf(
                                        CaptureRequest.SENSOR_PIXEL_MODE to
                                            CaptureRequest.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION
                                    )
                            ),
                        listeners = listOf(ccqbListener),
                    )
                val logicalOnlyListener = FakeRequestListener()
                val logicalOnlyRequest =
                    Request(
                        streams = listOf(logicalStream.id),
                        listeners = listOf(logicalOnlyListener),
                    )

                simulator.acquireSession().use { session ->
                    session.submit(ccqbRequest)
                    session.submit(logicalOnlyRequest)
                }
                advanceUntilIdle()

                val ccqbFrame = simulator.simulateNextFrame()
                ccqbFrame.simulateTotalCaptureResult()
                ccqbFrame.simulateComplete()

                val ccqbInfo = ccqbListener.onCompleteFlow.first().frameInfo
                assertThat(ccqbInfo.requestMetadata[CaptureRequest.SENSOR_PIXEL_MODE])
                    .isEqualTo(CaptureRequest.SENSOR_PIXEL_MODE_DEFAULT)
                assertThat(
                        ccqbInfo.requestMetadata[physicalCamera5, CaptureRequest.SENSOR_PIXEL_MODE]
                    )
                    .isEqualTo(CaptureRequest.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
                assertThat(ccqbInfo.metadata[CaptureResult.SENSOR_PIXEL_MODE])
                    .isEqualTo(CaptureResult.SENSOR_PIXEL_MODE_DEFAULT)
                val ccqbCam5 = requireNotNull(ccqbInfo[physicalCamera5])
                assertThat(ccqbCam5.camera).isEqualTo(physicalCamera5)
                assertThat(ccqbCam5[CaptureResult.SENSOR_PIXEL_MODE])
                    .isEqualTo(CaptureResult.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
                assertThat(ccqbCam5[CaptureResult.EDGE_MODE])
                    .isEqualTo(CaptureResult.EDGE_MODE_FAST)
                assertThat(ccqbCam5[CaptureResult.NOISE_REDUCTION_MODE])
                    .isEqualTo(CaptureResult.NOISE_REDUCTION_MODE_HIGH_QUALITY)

                // Logical-only request skips graph/default/required physical params cleanly.
                val logicalOnlyFrame = simulator.simulateNextFrame()
                logicalOnlyFrame.simulateTotalCaptureResult()
                logicalOnlyFrame.simulateComplete()

                val logicalOnlyInfo = logicalOnlyListener.onCompleteFlow.first().frameInfo
                assertThat(logicalOnlyInfo.requestMetadata.physicalParameters).isEmpty()
                assertThat(logicalOnlyInfo.requestMetadata[CaptureRequest.SENSOR_PIXEL_MODE])
                    .isEqualTo(CaptureRequest.SENSOR_PIXEL_MODE_DEFAULT)
                assertThat(logicalOnlyInfo.metadata[CaptureResult.SENSOR_PIXEL_MODE])
                    .isEqualTo(CaptureResult.SENSOR_PIXEL_MODE_DEFAULT)
                assertThat(logicalOnlyInfo[physicalCamera5]).isNull()
            }
    }

    @SdkSuppress(minSdkVersion = 31)
    @Test
    fun frameGraphSimulator_ccqbMultiCamera_attachDetachAndOneShotCapture() = testScope.runTest {
        val cameraPipeSimulator =
            CameraPipeSimulator.create(testScope, context, listOf(logicalCameraMetadata))
        val graphConfig =
            CameraGraph.Config(
                camera = logicalCamera,
                streams = listOf(logicalYuvImageSourceConfig, cam5RawImageSourceConfig),
                defaultPhysicalParameters =
                    mapOf(
                        physicalCamera5 to
                            mapOf(CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_FAST)
                    ),
            )
        val frameGraph = cameraPipeSimulator.createFrameGraph(FrameGraph.Config(graphConfig))

        try {
            val logicalStream = requireNotNull(frameGraph.streams[logicalYuvImageSourceConfig])
            val cam5Stream = requireNotNull(frameGraph.streams[cam5RawImageSourceConfig])
            frameGraph.start()
            frameGraph.initializeSurfaces()
            frameGraph.simulateCameraStarted()
            frameGraph.parameters[physicalCamera5, CaptureRequest.SHADING_MODE] =
                CaptureRequest.SHADING_MODE_HIGH_QUALITY

            frameGraph
                .captureWith(
                    streamIds = setOf(logicalStream.id),
                    parameters =
                        mapOf(
                            CaptureRequest.SENSOR_PIXEL_MODE to
                                CaptureRequest.SENSOR_PIXEL_MODE_DEFAULT
                        ),
                    capacity = 4,
                )
                .use { previewBuffer ->
                    frameGraph
                        .captureWith(
                            streamIds = setOf(cam5Stream.id),
                            physicalParameters =
                                mapOf(
                                    physicalCamera5 to
                                        mapOf(
                                            CaptureRequest.SENSOR_PIXEL_MODE to
                                                CaptureRequest.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION
                                        )
                                ),
                            capacity = 4,
                        )
                        .use { rawBuffer ->
                            advanceUntilIdle()

                            val firstFrame =
                                frameGraph.simulateAndCompleteNextFrame(
                                    physicalResultMetadata =
                                        mapOf(
                                            physicalCamera5 to
                                                mapOf(CaptureResult.LENS_APERTURE to 1.8f)
                                        )
                                )
                            advanceUntilIdle()

                            assertThat(previewBuffer.size.value).isEqualTo(1)
                            assertThat(rawBuffer.size.value).isEqualTo(1)

                            requireNotNull(previewBuffer.removeFirst()).use { previewFrame ->
                                requireNotNull(previewFrame.awaitImage(logicalStream.id)).use {
                                    image ->
                                    assertThat(image.timestamp).isEqualTo(firstFrame.timestampNanos)
                                }
                                val info = requireNotNull(previewFrame.awaitFrameInfo())
                                assertThat(info.requestMetadata[CaptureRequest.SENSOR_PIXEL_MODE])
                                    .isEqualTo(CaptureRequest.SENSOR_PIXEL_MODE_DEFAULT)
                                assertThat(
                                        info.requestMetadata[
                                                physicalCamera5, CaptureRequest.SENSOR_PIXEL_MODE]
                                    )
                                    .isEqualTo(CaptureRequest.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
                                assertThat(info.metadata[CaptureResult.SENSOR_PIXEL_MODE])
                                    .isEqualTo(CaptureResult.SENSOR_PIXEL_MODE_DEFAULT)
                                val cam5 = requireNotNull(info[physicalCamera5])
                                assertThat(cam5.camera).isEqualTo(physicalCamera5)
                                assertThat(cam5[CaptureResult.SENSOR_PIXEL_MODE])
                                    .isEqualTo(CaptureResult.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
                                assertThat(cam5[CaptureResult.EDGE_MODE])
                                    .isEqualTo(CaptureResult.EDGE_MODE_FAST)
                                assertThat(cam5[CaptureResult.SHADING_MODE])
                                    .isEqualTo(CaptureResult.SHADING_MODE_HIGH_QUALITY)
                                assertThat(cam5[CaptureResult.LENS_APERTURE]).isEqualTo(1.8f)
                                assertThat(cam5[CaptureResult.SENSOR_TIMESTAMP])
                                    .isEqualTo(firstFrame.timestampNanos)
                            }

                            requireNotNull(rawBuffer.removeFirst()).use { rawFrame ->
                                requireNotNull(rawFrame.awaitImage(cam5Stream.id)).use { image ->
                                    assertThat(image.timestamp).isEqualTo(firstFrame.timestampNanos)
                                }
                                val cam5 =
                                    requireNotNull(
                                        requireNotNull(rawFrame.awaitFrameInfo())[physicalCamera5]
                                    )
                                assertThat(cam5.camera).isEqualTo(physicalCamera5)
                                assertThat(cam5[CaptureResult.SENSOR_PIXEL_MODE])
                                    .isEqualTo(CaptureResult.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
                            }
                            // Detaching the physical RAW buffer drops cam5 params while preview
                            // keeps streaming.
                        }
                    advanceUntilIdle()

                    val secondFrame = frameGraph.simulateAndCompleteNextFrame()
                    advanceUntilIdle()

                    assertThat(previewBuffer.size.value).isEqualTo(1)
                    requireNotNull(previewBuffer.removeFirst()).use { previewOnlyFrame ->
                        requireNotNull(previewOnlyFrame.awaitImage(logicalStream.id)).use { image ->
                            assertThat(image.timestamp).isEqualTo(secondFrame.timestampNanos)
                        }
                        val info = requireNotNull(previewOnlyFrame.awaitFrameInfo())
                        assertThat(info.requestMetadata.physicalParameters).isEmpty()
                        assertThat(info.requestMetadata[CaptureRequest.SENSOR_PIXEL_MODE])
                            .isEqualTo(CaptureRequest.SENSOR_PIXEL_MODE_DEFAULT)
                        assertThat(info.metadata[CaptureResult.SENSOR_PIXEL_MODE])
                            .isEqualTo(CaptureResult.SENSOR_PIXEL_MODE_DEFAULT)
                        assertThat(info[physicalCamera5]).isNull()
                    }
                }
            advanceUntilIdle()

            // One-shot FrameGraph capture with explicit physical parameters.
            val frameCapture = frameGraph.useSession { session ->
                session.capture(
                    Request(
                        streams = listOf(logicalStream.id, cam5Stream.id),
                        parameters =
                            mapOf(
                                CaptureRequest.SENSOR_PIXEL_MODE to
                                    CaptureRequest.SENSOR_PIXEL_MODE_DEFAULT
                            ),
                        physicalParameters =
                            mapOf(
                                physicalCamera5 to
                                    mapOf(
                                        CaptureRequest.SENSOR_PIXEL_MODE to
                                            CaptureRequest.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION
                                    )
                            ),
                    )
                )
            }
            advanceUntilIdle()

            frameCapture.use { capture ->
                frameGraph.simulateAndCompleteNextFrame()
                advanceUntilIdle()

                requireNotNull(capture.awaitFrame()).use { oneShotFrame ->
                    requireNotNull(oneShotFrame.awaitImage(logicalStream.id)).close()
                    requireNotNull(oneShotFrame.awaitImage(cam5Stream.id)).close()
                    val info = requireNotNull(oneShotFrame.awaitFrameInfo())
                    assertThat(info.metadata[CaptureResult.SENSOR_PIXEL_MODE])
                        .isEqualTo(CaptureResult.SENSOR_PIXEL_MODE_DEFAULT)
                    val cam5 = requireNotNull(info[physicalCamera5])
                    assertThat(cam5.camera).isEqualTo(physicalCamera5)
                    assertThat(cam5[CaptureResult.SENSOR_PIXEL_MODE])
                        .isEqualTo(CaptureResult.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
                }
            }
        } finally {
            frameGraph.close()
            cameraPipeSimulator.close()
        }

        cameraPipeSimulator.checkCameraGraphsClosed()
        cameraPipeSimulator.checkImagesClosed()
        cameraPipeSimulator.checkImageReadersClosed()
    }

    @Test
    fun simulators_invalidOrUnconfiguredPhysicalCameraId_throwsIllegalArgumentException() =
        testScope.runTest {
            assertThrows<IllegalArgumentException> {
                CameraGraph.Config(
                    camera = logicalCamera,
                    streams = listOf(logicalYuvConfig, cam5RawConfig),
                    defaultPhysicalParameters =
                        mapOf(
                            unconfiguredCamera to
                                mapOf(CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_FAST)
                        ),
                )
            }
            assertThrows<IllegalArgumentException> {
                CameraGraph.Config(
                    camera = logicalCamera,
                    streams = listOf(logicalYuvConfig, cam5RawConfig),
                    requiredPhysicalParameters =
                        mapOf(
                            logicalCamera to
                                mapOf(CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_FAST)
                        ),
                )
            }

            val cameraPipeSimulator =
                CameraPipeSimulator.create(testScope, context, listOf(logicalCameraMetadata))
            val frameGraph =
                cameraPipeSimulator.createFrameGraph(
                    FrameGraph.Config(
                        CameraGraph.Config(
                            camera = logicalCamera,
                            streams = listOf(logicalYuvImageSourceConfig, cam5RawImageSourceConfig),
                        )
                    )
                )
            try {
                val logicalStream = requireNotNull(frameGraph.streams[logicalYuvImageSourceConfig])
                assertThrows<IllegalArgumentException> {
                    frameGraph.parameters[unconfiguredCamera, CaptureRequest.EDGE_MODE] =
                        CaptureRequest.EDGE_MODE_FAST
                }
                assertThrows<IllegalArgumentException> {
                    frameGraph.parameters[logicalCamera, CaptureRequest.EDGE_MODE] =
                        CaptureRequest.EDGE_MODE_FAST
                }
                assertThrows<IllegalArgumentException> {
                    frameGraph.captureWith(
                        streamIds = setOf(logicalStream.id),
                        physicalParameters =
                            mapOf(
                                unconfiguredCamera to
                                    mapOf(CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_FAST)
                            ),
                    )
                }
                assertThrows<IllegalArgumentException> {
                    frameGraph.captureWith(
                        streamIds = setOf(logicalStream.id),
                        physicalParameters =
                            mapOf(
                                logicalCamera to
                                    mapOf(CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_FAST)
                            ),
                    )
                }
            } finally {
                frameGraph.close()
                cameraPipeSimulator.close()
            }

            cameraPipeSimulator.checkCameraGraphsClosed()
            cameraPipeSimulator.checkImagesClosed()
            cameraPipeSimulator.checkImageReadersClosed()
        }
}
