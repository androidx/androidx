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
import android.hardware.camera2.CaptureRequest
import android.util.Size
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.testing.FakeMetadata.Companion.TEST_KEY
import androidx.camera.common.CameraId
import androidx.test.core.app.ApplicationProvider
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class FakeCaptureSequenceProcessorTest {
    private val logicalCamera = CameraId("0")
    private val physicalCamera5 = CameraId("5")
    private val physicalCamera6 = CameraId("6")
    private val unconfiguredCamera = CameraId("9")
    private val fakeSurfaces = FakeSurfaces()
    private val sequenceListener = FakeCaptureSequenceListener()

    @After
    fun tearDown() {
        fakeSurfaces.close()
    }

    @Test
    fun build_merges4LayerPhysicalParametersAndRespects3AGuard() {
        val streamId = StreamId(1)
        val processor =
            FakeCaptureSequenceProcessor(logicalCamera).also {
                it.surfaceMap = mapOf(streamId to fakeSurfaces.createFakeSurface())
            }
        val request =
            Request(
                streams = listOf(streamId),
                physicalParameters =
                    mapOf(
                        physicalCamera5 to
                            mapOf(
                                CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION to 3,
                                CaptureRequest.CONTROL_AF_MODE to
                                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                            )
                    ),
            )

        val sequence =
            processor.build(
                isRepeating = false,
                requests = listOf(request),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters =
                    mapOf(
                        physicalCamera5 to
                            mapOf(
                                CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION to 1,
                                CaptureRequest.NOISE_REDUCTION_MODE to 1,
                                TEST_KEY to 10,
                            )
                    ),
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters =
                    mapOf(
                        physicalCamera5 to
                            mapOf(
                                CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION to 2,
                                CaptureRequest.NOISE_REDUCTION_MODE to 2,
                            )
                    ),
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters =
                    mapOf(
                        physicalCamera5 to
                            mapOf(
                                CaptureRequest.NOISE_REDUCTION_MODE to 3,
                                // 3A key already set in request.physicalParameters -> must NOT
                                // overwrite.
                                CaptureRequest.CONTROL_AF_MODE to
                                    CaptureRequest.CONTROL_AF_MODE_OFF,
                                // 3A key NOT set in lower layers -> MUST apply.
                                CaptureRequest.CONTROL_AE_LOCK to true,
                            )
                    ),
                sequenceListener = sequenceListener,
                listeners = emptyList(),
            )

        assertThat(sequence).isNotNull()
        val metadata = sequence!!.requestMetadata[request]!!
        assertThat(metadata[physicalCamera5, CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION])
            .isEqualTo(3)
        assertThat(metadata[physicalCamera5, CaptureRequest.NOISE_REDUCTION_MODE]).isEqualTo(3)
        assertThat(metadata[physicalCamera5, TEST_KEY]).isEqualTo(10)
        assertThat(metadata[physicalCamera5, CaptureRequest.CONTROL_AF_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        assertThat(metadata[physicalCamera5, CaptureRequest.CONTROL_AE_LOCK]).isTrue()
    }

    @Test
    fun build_withoutStreamGraph_rejectsLogicalCameraId() {
        val streamId = StreamId(1)
        val processor =
            FakeCaptureSequenceProcessor(logicalCamera).also {
                it.surfaceMap = mapOf(streamId to fakeSurfaces.createFakeSurface())
            }
        val request = Request(streams = listOf(streamId))

        assertThrows<IllegalArgumentException> {
            processor.build(
                isRepeating = false,
                requests = listOf(request),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters =
                    mapOf(logicalCamera to mapOf(CaptureRequest.CONTROL_MODE to 1)),
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters = emptyMap(),
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters = emptyMap(),
                sequenceListener = sequenceListener,
                listeners = emptyList(),
            )
        }

        val badRequest =
            Request(
                streams = listOf(streamId),
                physicalParameters =
                    mapOf(logicalCamera to mapOf(CaptureRequest.CONTROL_MODE to 1)),
            )
        assertThrows<IllegalArgumentException> {
            processor.build(
                isRepeating = false,
                requests = listOf(badRequest),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters = emptyMap(),
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters = emptyMap(),
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters = emptyMap(),
                sequenceListener = sequenceListener,
                listeners = emptyList(),
            )
        }
    }

    @Test
    fun build_withStreamGraph_filtersGraphParamsAndRejectsUntargetedRequestParams() {
        val testScope = TestScope()
        val context = ApplicationProvider.getApplicationContext() as Context
        val metadata = FakeCameraMetadata.fromTemplate(HighEndDeviceTemplate, logicalCamera)
        val logicalStreamConfig =
            CameraStream.Config.create(Size(640, 480), StreamFormat.YUV_420_888)
        val cam5StreamConfig =
            CameraStream.Config.create(
                Size(640, 480),
                StreamFormat.RAW_SENSOR,
                camera = physicalCamera5,
            )
        val cam6StreamConfig =
            CameraStream.Config.create(
                Size(640, 480),
                StreamFormat.RAW_SENSOR,
                camera = physicalCamera6,
            )
        val graphConfig =
            CameraGraph.Config(
                camera = logicalCamera,
                streams = listOf(logicalStreamConfig, cam5StreamConfig, cam6StreamConfig),
            )
        val simulator = CameraGraphSimulator.create(testScope, context, metadata, graphConfig)
        try {
            val logicalStreamId = simulator.streams[logicalStreamConfig]!!.id
            val cam5StreamId = simulator.streams[cam5StreamConfig]!!.id
            val cam6StreamId = simulator.streams[cam6StreamConfig]!!.id

            val processor =
                FakeCaptureSequenceProcessor(logicalCamera).also {
                    it.streamGraph = simulator.streams
                    it.surfaceMap =
                        mapOf(
                            logicalStreamId to fakeSurfaces.createFakeSurface(),
                            cam5StreamId to fakeSurfaces.createFakeSurface(),
                            cam6StreamId to fakeSurfaces.createFakeSurface(),
                        )
                }

            // Graph-level physical params for cam6 are skipped when request only targets logical +
            // cam5.
            val request = Request(streams = listOf(logicalStreamId, cam5StreamId))
            val sequence =
                processor.build(
                    isRepeating = true,
                    requests = listOf(request),
                    defaultParameters = emptyMap<Any, Any?>(),
                    defaultPhysicalParameters =
                        mapOf(
                            physicalCamera5 to
                                mapOf(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION to 1),
                            physicalCamera6 to
                                mapOf(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION to 2),
                        ),
                    graphParameters = emptyMap<Any, Any?>(),
                    graphPhysicalParameters =
                        mapOf(physicalCamera6 to mapOf(CaptureRequest.CONTROL_MODE to 1)),
                    requiredParameters = emptyMap<Any, Any?>(),
                    requiredPhysicalParameters =
                        mapOf(physicalCamera6 to mapOf(CaptureRequest.NOISE_REDUCTION_MODE to 2)),
                    sequenceListener = sequenceListener,
                    listeners = emptyList(),
                )

            assertThat(sequence).isNotNull()
            val reqMeta = sequence!!.requestMetadata[request]!!
            assertThat(reqMeta.physicalParameters)
                .containsExactly(
                    physicalCamera5,
                    mapOf(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION to 1),
                )

            // Explicit request.physicalParameters for untargeted cam6 must throw.
            val untargetedRequest =
                Request(
                    streams = listOf(logicalStreamId, cam5StreamId),
                    physicalParameters =
                        mapOf(
                            physicalCamera6 to
                                mapOf(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION to 1)
                        ),
                )
            assertThrows<IllegalArgumentException> {
                processor.build(
                    isRepeating = false,
                    requests = listOf(untargetedRequest),
                    defaultParameters = emptyMap<Any, Any?>(),
                    defaultPhysicalParameters = emptyMap(),
                    graphParameters = emptyMap<Any, Any?>(),
                    graphPhysicalParameters = emptyMap(),
                    requiredParameters = emptyMap<Any, Any?>(),
                    requiredPhysicalParameters = emptyMap(),
                    sequenceListener = sequenceListener,
                    listeners = emptyList(),
                )
            }

            // Unconfigured physical camera in graph-level or request-level params must throw.
            assertThrows<IllegalArgumentException> {
                processor.build(
                    isRepeating = false,
                    requests = listOf(request),
                    defaultParameters = emptyMap<Any, Any?>(),
                    defaultPhysicalParameters = emptyMap(),
                    graphParameters = emptyMap<Any, Any?>(),
                    graphPhysicalParameters =
                        mapOf(unconfiguredCamera to mapOf(CaptureRequest.CONTROL_MODE to 1)),
                    requiredParameters = emptyMap<Any, Any?>(),
                    requiredPhysicalParameters = emptyMap(),
                    sequenceListener = sequenceListener,
                    listeners = emptyList(),
                )
            }
        } finally {
            simulator.close()
        }
    }
}
