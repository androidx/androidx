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

import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.os.Build
import androidx.camera.camera2.pipe.testing.FakeMetadata.Companion.TEST_KEY
import androidx.camera.common.CameraId
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.ALL_SDKS])
class RequestToResultMetadataMapperTest {
    private val physicalCamera5 = CameraId("5")
    private val physicalCamera6 = CameraId("6")
    private val physicalCamera7 = CameraId("7")

    @Test
    fun mapRequestToResult_emptyKeys_returnsEmptyMap() {
        val requestMetadata = FakeRequestMetadata()

        assertThat(RequestToResultMetadataMapper.mapRequestToResult(requestMetadata)).isEmpty()
    }

    @Config(minSdk = Build.VERSION_CODES.Q)
    @Test
    fun mapRequestToResult_mapsSupportedKeysAndOmitsNullValues() {
        val unmappedKey = CaptureRequest.Key("vendor.test.unmapped", Int::class.java)
        val requestMetadata =
            FakeRequestMetadata(
                requestParameters =
                    mapOf(
                        CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_HIGH_QUALITY,
                        CaptureRequest.LENS_APERTURE to null,
                        unmappedKey to 42,
                    )
            )

        val mapped = RequestToResultMetadataMapper.mapRequestToResult(requestMetadata)

        assertThat(mapped)
            .containsExactly(
                CaptureResult.EDGE_MODE,
                CaptureResult.EDGE_MODE_HIGH_QUALITY,
            )
    }

    @Test
    fun mapPhysicalRequestToResult_emptyPhysicalParameters_returnsEmptyMap() {
        val requestMetadata = FakeRequestMetadata()

        assertThat(RequestToResultMetadataMapper.mapPhysicalRequestToResult(requestMetadata))
            .isEmpty()
    }

    @Test
    fun mapPhysicalRequestToResult_mapsMultipleCamerasAndIgnoresMetadataKeys() {
        val requestMetadata =
            FakeRequestMetadata(
                physicalParameters =
                    mapOf(
                        physicalCamera5 to
                            mapOf(
                                CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_HIGH_QUALITY,
                                CaptureRequest.LENS_APERTURE to 1.8f,
                                TEST_KEY to 10,
                            ),
                        physicalCamera6 to
                            mapOf(
                                CaptureRequest.NOISE_REDUCTION_MODE to
                                    CaptureRequest.NOISE_REDUCTION_MODE_FAST,
                                TEST_KEY to 20,
                            ),
                    )
            )

        val mapped = RequestToResultMetadataMapper.mapPhysicalRequestToResult(requestMetadata)

        assertThat(mapped.keys).containsExactly(physicalCamera5, physicalCamera6)
        assertThat(mapped[physicalCamera5])
            .containsExactly(
                CaptureResult.EDGE_MODE,
                CaptureResult.EDGE_MODE_HIGH_QUALITY,
                CaptureResult.LENS_APERTURE,
                1.8f,
            )
        assertThat(mapped[physicalCamera6])
            .containsExactly(
                CaptureResult.NOISE_REDUCTION_MODE,
                CaptureResult.NOISE_REDUCTION_MODE_FAST,
            )
    }

    @Test
    fun mapPhysicalRequestToResult_preservesExplicitNullValues() {
        val requestMetadata =
            FakeRequestMetadata(
                physicalParameters =
                    mapOf(
                        physicalCamera5 to
                            mapOf(
                                CaptureRequest.EDGE_MODE to null,
                                CaptureRequest.JPEG_QUALITY to 95.toByte(),
                            ),
                        physicalCamera6 to mapOf(CaptureRequest.LENS_FOCAL_LENGTH to null),
                    )
            )

        val mapped = RequestToResultMetadataMapper.mapPhysicalRequestToResult(requestMetadata)

        assertThat(mapped.keys).containsExactly(physicalCamera5, physicalCamera6)
        assertThat(mapped[physicalCamera5])
            .containsExactly(
                CaptureResult.EDGE_MODE,
                null,
                CaptureResult.JPEG_QUALITY,
                95.toByte(),
            )
        assertThat(mapped[physicalCamera6]).containsExactly(CaptureResult.LENS_FOCAL_LENGTH, null)
    }

    @Config(minSdk = Build.VERSION_CODES.Q)
    @Test
    fun mapPhysicalRequestToResult_omitsCamerasWithNoMappedResultKeys() {
        val unmappedKey = CaptureRequest.Key("vendor.test.unmapped", Int::class.java)
        val requestMetadata =
            FakeRequestMetadata(
                physicalParameters =
                    mapOf(
                        physicalCamera5 to mapOf(TEST_KEY to 1),
                        physicalCamera6 to emptyMap(),
                        physicalCamera7 to mapOf(unmappedKey to 7),
                    )
            )

        val mapped = RequestToResultMetadataMapper.mapPhysicalRequestToResult(requestMetadata)

        assertThat(mapped).isEmpty()
    }

    @Config(minSdk = Build.VERSION_CODES.S)
    @Test
    fun mapPhysicalRequestToResult_mapsSensorPixelMode() {
        val requestMetadata =
            FakeRequestMetadata(
                requestParameters =
                    mapOf(
                        CaptureRequest.SENSOR_PIXEL_MODE to CaptureRequest.SENSOR_PIXEL_MODE_DEFAULT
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

        val logicalMapped = RequestToResultMetadataMapper.mapRequestToResult(requestMetadata)
        val physicalMapped =
            RequestToResultMetadataMapper.mapPhysicalRequestToResult(requestMetadata)

        assertThat(logicalMapped)
            .containsExactly(
                CaptureResult.SENSOR_PIXEL_MODE,
                CaptureResult.SENSOR_PIXEL_MODE_DEFAULT,
            )
        assertThat(physicalMapped)
            .containsExactly(
                physicalCamera5,
                mapOf(
                    CaptureResult.SENSOR_PIXEL_MODE to
                        CaptureResult.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION
                ),
            )
    }
}
