/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.camera.camera2.pipe.core

import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureRequest.CONTROL_AF_REGIONS
import android.hardware.camera2.params.MeteringRectangle
import android.util.Size
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.testing.CameraPipeSimulator
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.FakeMetadata
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.camera.common.CameraId
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.ALL_SDKS])
class DebugTest {
    @Test
    fun formatParameterMap_empty() {
        val parameters: Map<CaptureRequest.Key<*>, Any> = emptyMap()
        val formatted = Debug.formatParameterMap(parameters)
        val expected = "{}"

        assertThat(formatted).isEqualTo(expected)
    }

    @Test
    fun formatParameterMap_single_MeteringRectangle() {
        val parameters: Map<CaptureRequest.Key<*>, Any> =
            mapOf(
                CONTROL_AF_REGIONS to
                    MeteringRectangle(5, 20, 100, 100, MeteringRectangle.METERING_WEIGHT_MAX)
            )
        val formatted = Debug.formatParameterMap(parameters)
        val expected = "{android.control.afRegions=(x:5, y:20, w:100, h:100, wt:1000)}"

        assertThat(formatted).isEqualTo(expected)
    }

    @Test
    fun formatParameterMap_array_of_MeteringRectangles() {
        val parameters: Map<CaptureRequest.Key<*>, Any> =
            mapOf(
                CONTROL_AF_REGIONS to
                    arrayOf(
                        MeteringRectangle(1, 2, 100, 100, MeteringRectangle.METERING_WEIGHT_MAX),
                        MeteringRectangle(3, 4, 100, 100, MeteringRectangle.METERING_WEIGHT_MAX),
                    )
            )
        val formatted = Debug.formatParameterMap(parameters)
        val expected =
            "{android.control.afRegions=[(x:1, y:2, w:100, h:100, wt:1000), (x:3, y:4, w:100, h:100, wt:1000)]}"

        assertThat(formatted).isEqualTo(expected)
    }

    @Test
    fun formatParameterMap_empty_array() {
        val parameters: Map<CaptureRequest.Key<*>, Any> =
            mapOf(CONTROL_AF_REGIONS to arrayOf<Any>())
        val formatted = Debug.formatParameterMap(parameters)
        val expected = "{android.control.afRegions=[]}"

        assertThat(formatted).isEqualTo(expected)
    }

    @Test
    fun formatPhysicalParameterMap_empty() {
        val parameters: Map<CameraId, Map<*, Any?>> = emptyMap()
        assertThat(Debug.formatPhysicalParameterMap(parameters)).isEqualTo("{}")
    }

    @Test
    fun formatPhysicalParameterMap_sortsByCameraIdAndKey() {
        val cam5 = CameraId("5")
        val cam2 = CameraId("2")
        val parameters: Map<CameraId, Map<*, Any?>> =
            mapOf(
                cam5 to mapOf(CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_HIGH_QUALITY),
                cam2 to
                    mapOf(
                        CaptureRequest.JPEG_QUALITY to 90.toByte(),
                        FakeMetadata.TEST_KEY to 42,
                    ),
            )

        val formatted = Debug.formatPhysicalParameterMap(parameters)
        assertThat(formatted)
            .isEqualTo(
                "{CameraId-2={android.jpeg.quality=90, test.key: Integer=42}, " +
                    "CameraId-5={android.edge.mode=2}}"
            )
    }

    @Test
    fun formatPhysicalParameterMap_respectsLimit() {
        val cam5 = CameraId("5")
        val cam2 = CameraId("2")
        val parameters: Map<CameraId, Map<*, Any?>> =
            mapOf(
                cam5 to mapOf(CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_HIGH_QUALITY),
                cam2 to
                    mapOf(
                        CaptureRequest.JPEG_QUALITY to 90.toByte(),
                        FakeMetadata.TEST_KEY to 42,
                    ),
            )

        val formatted = Debug.formatPhysicalParameterMap(parameters, limit = 1)
        assertThat(formatted).isEqualTo("{CameraId-2={android.jpeg.quality=90, ...}, ...}")
    }

    @Test
    fun formatCameraGraphProperties_includesPhysicalParameters() {
        val logicalCameraId = CameraId("0")
        val cam2 = CameraId("2")
        val cam5 = CameraId("5")
        val metadata = FakeCameraMetadata(cameraId = logicalCameraId)
        val simulator =
            CameraPipeSimulator.create(
                TestScope(),
                ApplicationProvider.getApplicationContext(),
                listOf(metadata),
            )
        val graphConfig =
            CameraGraph.Config(
                camera = logicalCameraId,
                streams =
                    listOf(
                        CameraStream.Config.create(
                            size = Size(640, 480),
                            format = StreamFormat.YUV_420_888,
                        ),
                        CameraStream.Config.create(
                            size = Size(640, 480),
                            format = StreamFormat.RAW_SENSOR,
                            camera = cam2,
                        ),
                        CameraStream.Config.create(
                            size = Size(640, 480),
                            format = StreamFormat.RAW_SENSOR,
                            camera = cam5,
                        ),
                    ),
                defaultPhysicalParameters =
                    mapOf(
                        cam5 to
                            mapOf(
                                CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_HIGH_QUALITY
                            ),
                        cam2 to mapOf(CaptureRequest.JPEG_QUALITY to 95.toByte()),
                    ),
                requiredPhysicalParameters =
                    mapOf(
                        cam5 to
                            mapOf(
                                CaptureRequest.NOISE_REDUCTION_MODE to
                                    CaptureRequest.NOISE_REDUCTION_MODE_OFF
                            )
                    ),
            )
        val cameraGraph = simulator.createCameraGraph(graphConfig)

        val formatted = Debug.formatCameraGraphProperties(metadata, graphConfig, cameraGraph)

        assertThat(formatted).contains("Default Physical Parameters\n")
        assertThat(formatted).contains("Required Physical Parameters\n")
        assertThat(formatted).contains("  CameraId-2\n")
        assertThat(formatted).contains("  CameraId-5\n")
        assertThat(formatted).contains("android.edge.mode")
        assertThat(formatted).contains("android.jpeg.quality")
        assertThat(formatted).contains("android.noiseReduction.mode")
        // CameraId-2 must appear before CameraId-5 under Default Physical Parameters.
        val defaultSection =
            formatted
                .substringAfter("Default Physical Parameters")
                .substringBefore("Required Parameters")
        assertThat(defaultSection.indexOf("CameraId-2"))
            .isLessThan(defaultSection.indexOf("CameraId-5"))

        cameraGraph.close()
        simulator.close()
    }
}
