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

package androidx.camera.camera2.pipe

import android.hardware.camera2.CaptureRequest
import android.util.Size
import androidx.camera.camera2.pipe.testing.FakeMetadata
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.camera.common.CameraId
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
internal class CameraGraphConfigTest {
    private val logicalCameraId = CameraId("0")
    private val physicalCamera2 = CameraId("2")
    private val physicalCamera5 = CameraId("5")
    private val unknownCamera = CameraId("99")

    private val logicalStream = CameraStream.Config.create(Size(640, 480), StreamFormat.YUV_420_888)
    private val physicalStream5 =
        CameraStream.Config.create(
            size = Size(4032, 3024),
            format = StreamFormat.RAW_SENSOR,
            camera = physicalCamera5,
        )

    @Test
    fun physicalParametersDefaultToEmpty() {
        val config = CameraGraph.Config(camera = logicalCameraId, streams = listOf(logicalStream))

        assertThat(config.defaultPhysicalParameters).isEmpty()
        assertThat(config.requiredPhysicalParameters).isEmpty()
    }

    @Test
    fun validPhysicalParametersAreAccepted() {
        val config =
            CameraGraph.Config(
                camera = logicalCameraId,
                streams = listOf(logicalStream, physicalStream5),
                defaultPhysicalParameters =
                    mapOf(
                        physicalCamera5 to
                            mapOf(
                                CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_HIGH_QUALITY,
                                FakeMetadata.TEST_KEY to 7,
                            )
                    ),
                requiredPhysicalParameters =
                    mapOf(
                        physicalCamera5 to
                            mapOf(
                                CaptureRequest.NOISE_REDUCTION_MODE to
                                    CaptureRequest.NOISE_REDUCTION_MODE_OFF
                            )
                    ),
            )

        assertThat(config.defaultPhysicalParameters).containsKey(physicalCamera5)
        assertThat(config.requiredPhysicalParameters).containsKey(physicalCamera5)
    }

    @Test
    fun defaultPhysicalParameters_rejectsLogicalCameraId() {
        assertThrows<IllegalArgumentException> {
            CameraGraph.Config(
                camera = logicalCameraId,
                streams = listOf(logicalStream, physicalStream5),
                defaultPhysicalParameters =
                    mapOf(logicalCameraId to mapOf(CaptureRequest.EDGE_MODE to 1)),
            )
        }
    }

    @Test
    fun requiredPhysicalParameters_rejectsLogicalCameraId() {
        assertThrows<IllegalArgumentException> {
            CameraGraph.Config(
                camera = logicalCameraId,
                streams = listOf(logicalStream, physicalStream5),
                requiredPhysicalParameters =
                    mapOf(logicalCameraId to mapOf(CaptureRequest.EDGE_MODE to 1)),
            )
        }
    }

    @Test
    fun defaultPhysicalParameters_rejectsUnconfiguredPhysicalCameraId() {
        assertThrows<IllegalArgumentException> {
            CameraGraph.Config(
                camera = logicalCameraId,
                streams = listOf(logicalStream, physicalStream5),
                defaultPhysicalParameters =
                    mapOf(physicalCamera2 to mapOf(CaptureRequest.EDGE_MODE to 1)),
            )
        }
    }

    @Test
    fun requiredPhysicalParameters_rejectsUnconfiguredPhysicalCameraId() {
        assertThrows<IllegalArgumentException> {
            CameraGraph.Config(
                camera = logicalCameraId,
                streams = listOf(logicalStream),
                requiredPhysicalParameters =
                    mapOf(unknownCamera to mapOf(CaptureRequest.EDGE_MODE to 1)),
            )
        }
    }

    @Test
    fun defaultPhysicalParameters_rejectsInvalidKeyType() {
        assertThrows<IllegalArgumentException> {
            CameraGraph.Config(
                camera = logicalCameraId,
                streams = listOf(logicalStream, physicalStream5),
                defaultPhysicalParameters = mapOf(physicalCamera5 to mapOf("not_a_key" to 1)),
            )
        }
    }

    @Test
    fun requiredPhysicalParameters_rejectsInvalidKeyType() {
        assertThrows<IllegalArgumentException> {
            CameraGraph.Config(
                camera = logicalCameraId,
                streams = listOf(logicalStream, physicalStream5),
                requiredPhysicalParameters = mapOf(physicalCamera5 to mapOf(123 to "value")),
            )
        }
    }

    @Test
    fun multiOutputStream_acceptsPhysicalParametersForAllOutputCameras() {
        val multiOutputStream =
            CameraStream.Config.create(
                listOf(
                    OutputStream.Config.create(
                        size = Size(4080, 3072),
                        format = StreamFormat.RAW_SENSOR,
                        camera = physicalCamera2,
                    ),
                    OutputStream.Config.create(
                        size = Size(4032, 3024),
                        format = StreamFormat.RAW_SENSOR,
                        camera = physicalCamera5,
                    ),
                )
            )
        val config =
            CameraGraph.Config(
                camera = logicalCameraId,
                streams = listOf(logicalStream, multiOutputStream),
                defaultPhysicalParameters =
                    mapOf(
                        physicalCamera2 to mapOf(CaptureRequest.EDGE_MODE to 1),
                        physicalCamera5 to mapOf(CaptureRequest.EDGE_MODE to 2),
                    ),
                requiredPhysicalParameters =
                    mapOf(
                        physicalCamera2 to mapOf(CaptureRequest.NOISE_REDUCTION_MODE to 0),
                        physicalCamera5 to mapOf(CaptureRequest.NOISE_REDUCTION_MODE to 1),
                    ),
            )

        assertThat(config.defaultPhysicalParameters.keys)
            .containsExactly(physicalCamera2, physicalCamera5)
        assertThat(config.requiredPhysicalParameters.keys)
            .containsExactly(physicalCamera2, physicalCamera5)
    }

    @Test
    fun emptyInnerMap_validatesPhysicalCameraId() {
        val config =
            CameraGraph.Config(
                camera = logicalCameraId,
                streams = listOf(logicalStream, physicalStream5),
                defaultPhysicalParameters = mapOf(physicalCamera5 to emptyMap<Any, Any?>()),
                requiredPhysicalParameters = mapOf(physicalCamera5 to emptyMap<Any, Any?>()),
            )

        assertThat(config.defaultPhysicalParameters[physicalCamera5]).isEmpty()
        assertThat(config.requiredPhysicalParameters[physicalCamera5]).isEmpty()

        assertThrows<IllegalArgumentException> {
            CameraGraph.Config(
                camera = logicalCameraId,
                streams = listOf(logicalStream, physicalStream5),
                defaultPhysicalParameters = mapOf(logicalCameraId to emptyMap<Any, Any?>()),
            )
        }
        assertThrows<IllegalArgumentException> {
            CameraGraph.Config(
                camera = logicalCameraId,
                streams = listOf(logicalStream, physicalStream5),
                requiredPhysicalParameters = mapOf(unknownCamera to emptyMap<Any, Any?>()),
            )
        }
    }
}
