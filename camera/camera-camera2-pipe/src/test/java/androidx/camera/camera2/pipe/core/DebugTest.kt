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
import android.os.Build
import android.os.Trace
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
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowTrace

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.ALL_SDKS])
class DebugTest {
    @Before
    fun setUp() {
        ShadowTrace.reset()
    }

    @After
    fun tearDown() {
        ShadowTrace.reset()
    }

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

    @Test
    @Config(minSdk = Build.VERSION_CODES.Q)
    fun isTraceEnabled_reflectsSystemTraceStateOnApi29Plus() {
        ShadowTrace.setEnabled(false)
        assertThat(Debug.isTraceEnabled()).isFalse()

        ShadowTrace.setEnabled(true)
        assertThat(Debug.isTraceEnabled()).isTrue()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.Q)
    fun trace_lazyLabel_skipsLabelEvaluationAndTraceWhenDisabled() {
        ShadowTrace.setEnabled(false)
        var labelEvaluated = false

        val result =
            Debug.trace({
                labelEvaluated = true
                "lazy-disabled"
            }) {
                42
            }

        assertThat(result).isEqualTo(42)
        assertThat(labelEvaluated).isFalse()
        assertThat(ShadowTrace.getCurrentSections()).isEmpty()
        assertThat(ShadowTrace.getPreviousSections()).isEmpty()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.Q)
    fun trace_stringLabel_skipsTraceWhenDisabled() {
        ShadowTrace.setEnabled(false)

        val result = Debug.trace("literal-disabled") { "ok" }

        assertThat(result).isEqualTo("ok")
        assertThat(ShadowTrace.getCurrentSections()).isEmpty()
        assertThat(ShadowTrace.getPreviousSections()).isEmpty()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.Q)
    fun trace_lazyLabel_rethrowsWithoutTracingWhenDisabled() {
        ShadowTrace.setEnabled(false)
        var labelEvaluated = false

        assertThrows<IllegalStateException> {
            Debug.trace({
                labelEvaluated = true
                "lazy-throw-disabled"
            }) {
                throw IllegalStateException()
            }
        }

        assertThat(labelEvaluated).isFalse()
        assertThat(ShadowTrace.getCurrentSections()).isEmpty()
        assertThat(ShadowTrace.getPreviousSections()).isEmpty()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.Q)
    fun trace_lazyLabel_recordsSectionWhenEnabled() {
        ShadowTrace.setEnabled(true)
        var labelEvaluationCount = 0

        val result =
            Debug.trace({
                labelEvaluationCount++
                "lazy-enabled"
            }) {
                assertThat(ShadowTrace.getCurrentSections()).containsExactly("lazy-enabled")
                7
            }

        assertThat(result).isEqualTo(7)
        assertThat(labelEvaluationCount).isEqualTo(1)
        assertThat(ShadowTrace.getCurrentSections()).isEmpty()
        assertThat(ShadowTrace.getPreviousSections()).containsExactly("lazy-enabled")
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.Q)
    fun trace_stringLabel_recordsSectionWhenEnabled() {
        ShadowTrace.setEnabled(true)

        val result =
            Debug.trace("literal-enabled") {
                assertThat(ShadowTrace.getCurrentSections()).containsExactly("literal-enabled")
                "done"
            }

        assertThat(result).isEqualTo("done")
        assertThat(ShadowTrace.getCurrentSections()).isEmpty()
        assertThat(ShadowTrace.getPreviousSections()).containsExactly("literal-enabled")
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.Q)
    fun trace_endsSectionWhenBlockThrows() {
        ShadowTrace.setEnabled(true)

        assertThrows<IllegalStateException> {
            Debug.trace({ "throwing-section" }) { throw IllegalStateException() }
        }

        assertThat(ShadowTrace.getCurrentSections()).isEmpty()
        assertThat(ShadowTrace.getPreviousSections()).containsExactly("throwing-section")
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.Q)
    fun trace_endsSectionWhenTracingDisabledMidBlock() {
        ShadowTrace.setEnabled(true)

        Debug.trace({ "toggled-off" }) { ShadowTrace.setEnabled(false) }

        assertThat(ShadowTrace.getCurrentSections()).isEmpty()
        assertThat(ShadowTrace.getPreviousSections()).containsExactly("toggled-off")
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.Q)
    fun trace_doesNotEndEnclosingSectionWhenTracingEnabledMidBlock() {
        Trace.beginSection("enclosing")
        try {
            ShadowTrace.setEnabled(false)
            var labelEvaluated = false

            Debug.trace({
                labelEvaluated = true
                "toggled-on"
            }) {
                ShadowTrace.setEnabled(true)
            }

            assertThat(labelEvaluated).isFalse()
            assertThat(ShadowTrace.getCurrentSections()).containsExactly("enclosing")
            assertThat(ShadowTrace.getPreviousSections()).isEmpty()
        } finally {
            Trace.endSection()
        }

        assertThat(ShadowTrace.getCurrentSections()).isEmpty()
        assertThat(ShadowTrace.getPreviousSections()).containsExactly("enclosing")
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.Q)
    fun instrument_skipsTraceWhenDisabled() {
        ShadowTrace.setEnabled(false)

        val result = Debug.instrument({ "instrument-disabled" }) { 99 }

        assertThat(result).isEqualTo(99)
        assertThat(ShadowTrace.getCurrentSections()).isEmpty()
        assertThat(ShadowTrace.getPreviousSections()).isEmpty()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.Q)
    fun instrument_recordsSectionAndEvaluatesLabelOnceWhenEnabled() {
        ShadowTrace.setEnabled(true)
        var labelEvaluationCount = 0

        val result =
            Debug.instrument({
                labelEvaluationCount++
                "instrument-enabled"
            }) {
                assertThat(ShadowTrace.getCurrentSections()).containsExactly("instrument-enabled")
                123
            }

        assertThat(result).isEqualTo(123)
        assertThat(labelEvaluationCount).isEqualTo(1)
        assertThat(ShadowTrace.getCurrentSections()).isEmpty()
        assertThat(ShadowTrace.getPreviousSections()).containsExactly("instrument-enabled")
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.Q)
    fun instrument_endsSectionWhenBlockThrows() {
        ShadowTrace.setEnabled(true)

        assertThrows<IllegalStateException> {
            Debug.instrument({ "instrument-throw" }) { throw IllegalStateException() }
        }

        assertThat(ShadowTrace.getCurrentSections()).isEmpty()
        assertThat(ShadowTrace.getPreviousSections()).containsExactly("instrument-throw")
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.Q)
    fun instrument_endsSectionWhenTracingDisabledMidBlock() {
        ShadowTrace.setEnabled(true)

        Debug.instrument({ "instrument-toggled-off" }) { ShadowTrace.setEnabled(false) }

        assertThat(ShadowTrace.getCurrentSections()).isEmpty()
        assertThat(ShadowTrace.getPreviousSections()).containsExactly("instrument-toggled-off")
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.Q)
    fun instrument_doesNotEndEnclosingSectionWhenTracingEnabledMidBlock() {
        Trace.beginSection("enclosing")
        try {
            ShadowTrace.setEnabled(false)

            Debug.instrument({ "instrument-toggled-on" }) { ShadowTrace.setEnabled(true) }

            assertThat(ShadowTrace.getCurrentSections()).containsExactly("enclosing")
            assertThat(ShadowTrace.getPreviousSections()).isEmpty()
        } finally {
            Trace.endSection()
        }

        assertThat(ShadowTrace.getCurrentSections()).isEmpty()
        assertThat(ShadowTrace.getPreviousSections()).containsExactly("enclosing")
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.Q)
    fun lazyOrEmptySet_skipsLabelEvaluationWhenTracingDisabled() {
        ShadowTrace.setEnabled(false)
        var labelEvaluated = false

        val lazyValue =
            lazyOrEmptySet({
                labelEvaluated = true
                "lazy-set"
            }) {
                setOf("a")
            }

        assertThat(lazyValue.value).containsExactly("a")
        assertThat(labelEvaluated).isFalse()
        assertThat(ShadowTrace.getCurrentSections()).isEmpty()
        assertThat(ShadowTrace.getPreviousSections()).isEmpty()
    }

    @Test
    @Config(maxSdk = Build.VERSION_CODES.P)
    fun isTraceEnabled_returnsTrueOnPreApi29WithoutError() {
        ShadowTrace.setEnabled(false)

        assertThat(Debug.isTraceEnabled()).isTrue()
    }

    @Test
    @Config(maxSdk = Build.VERSION_CODES.P)
    fun trace_recordsSectionsOnPreApi29WithoutError() {
        ShadowTrace.setEnabled(false)

        val result = Debug.trace({ "pre-q-lazy" }) { Debug.trace("pre-q-literal") { 42 } }

        assertThat(result).isEqualTo(42)
        assertThat(ShadowTrace.getCurrentSections()).isEmpty()
        assertThat(ShadowTrace.getPreviousSections())
            .containsExactly("pre-q-literal", "pre-q-lazy")
            .inOrder()
    }

    @Test
    @Config(maxSdk = Build.VERSION_CODES.P)
    fun instrument_recordsSectionOnPreApi29WithoutError() {
        ShadowTrace.setEnabled(false)

        val result = Debug.instrument({ "pre-q-instrument" }) { 7 }

        assertThat(result).isEqualTo(7)
        assertThat(ShadowTrace.getCurrentSections()).isEmpty()
        assertThat(ShadowTrace.getPreviousSections()).containsExactly("pre-q-instrument")
    }
}
