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

package androidx.camera.camera2.pipe.testing

import android.graphics.PixelFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.params.MultiResolutionStreamInfo
import android.os.Build
import androidx.camera.camera2.pipe.CameraMetadata
import androidx.camera.camera2.pipe.FrameInfo
import androidx.camera.camera2.pipe.MetadataTransform
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.RequestTemplate
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.common.CameraCharacteristicsWrapper
import androidx.camera.common.CameraFrameNumber
import androidx.camera.common.CameraId
import androidx.camera.common.Metadata
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.robolectric.annotation.Config

@RunWith(JUnit4::class)
class MetadataTest {
    @Test
    fun testMetadataCanRetrieveValues() {
        val metadata = FakeMetadata(mapOf(FakeMetadata.TEST_KEY to 42))

        assertThat(metadata[FakeMetadata.TEST_KEY]).isNotNull()
        assertThat(metadata[FakeMetadata.TEST_KEY_ABSENT]).isNull()

        assertThat(metadata.getOrDefault(FakeMetadata.TEST_KEY, 84)).isEqualTo(42)
        assertThat(metadata.getOrDefault(FakeMetadata.TEST_KEY_ABSENT, 84)).isEqualTo(84)
    }
}

@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.ALL_SDKS])
class CameraMetadataTest {
    @Test
    fun cameraMetadataIsNotEqual() {
        val metadata1 =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                lensFacing = CameraCharacteristics.LENS_FACING_FRONT,
                metadataOverrides = mapOf(FakeMetadata.TEST_KEY to 42),
            )
        val metadata2 =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                lensFacing = CameraCharacteristics.LENS_FACING_FRONT,
                metadataOverrides = mapOf(FakeMetadata.TEST_KEY to 42),
            )

        assertThat(metadata1).isNotEqualTo(metadata2)
    }

    @Test
    fun canRetrieveCameraCharacteristicsOrCameraMetadataViaInterface() {
        val metadata =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                lensFacing = CameraCharacteristics.LENS_FACING_FRONT,
                metadataOverrides = mapOf(FakeMetadata.TEST_KEY to 42),
            )

        assertThat(metadata[FakeMetadata.TEST_KEY]).isNotNull()
        assertThat(metadata[FakeMetadata.TEST_KEY_ABSENT]).isNull()

        assertThat(metadata[CameraCharacteristics.LENS_FACING]).isNotNull()
        assertThat(metadata[CameraCharacteristics.DEPTH_DEPTH_IS_EXCLUSIVE]).isNull()
    }

    @Test
    fun verifyHighEndDeviceTemplate_simulatesAdvancedHardwareWithFlash() {
        val metadata =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                cameraId = CameraId("0"),
            )

        assertThat(metadata[CameraCharacteristics.LENS_FACING])
            .isEqualTo(CameraCharacteristics.LENS_FACING_BACK)
        assertThat(metadata[CameraCharacteristics.FLASH_INFO_AVAILABLE]).isTrue()
        assertThat(metadata[CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL])
            .isEqualTo(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL)
    }

    @Test
    fun verifyHighEndDeviceTemplate_providesDefaultStreamConfigurationMap() {
        val metadata =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                cameraId = CameraId("0"),
            )

        val streamMap = metadata[CameraMetadata.CAMERA_STREAM_CONFIGURATION_MAP]
        assertThat(streamMap).isNotNull()
        assertThat(streamMap!!.getOutputFormats())
            .containsAtLeast(
                StreamFormat.YUV_420_888,
                StreamFormat.JPEG,
                StreamFormat.PRIVATE,
                StreamFormat.RAW_SENSOR,
                StreamFormat.RAW10,
                StreamFormat.RAW12,
                StreamFormat.YCBCR_P010,
                StreamFormat.JPEG_R,
            )
        assertThat(streamMap.isOutputSupportedFor(StreamFormat.YUV_420_888)).isTrue()
        assertThat(streamMap.isOutputSupportedFor(StreamFormat.RAW_SENSOR)).isTrue()
    }

    @Test
    fun verifyHighEndDeviceTemplate_providesFrontStreamConfigurationMap() {
        val frontMetadata =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                cameraId = CameraId("1"),
                lensFacing = CameraCharacteristics.LENS_FACING_FRONT,
            )

        val frontStreamMap = frontMetadata[CameraMetadata.CAMERA_STREAM_CONFIGURATION_MAP]
        assertThat(frontStreamMap).isNotNull()
        assertThat(frontStreamMap!!.getOutputFormats())
            .containsExactly(
                StreamFormat(PixelFormat.RGB_888),
                StreamFormat.RAW_SENSOR,
                StreamFormat.JPEG,
                StreamFormat.PRIVATE,
                StreamFormat.YUV_420_888,
                StreamFormat.RAW10,
                StreamFormat.YCBCR_P010,
                StreamFormat.JPEG_R,
            )
    }

    @Test
    fun verifyHighEndDeviceTemplate_providesMultiResolutionStreamConfigurationMap() {
        val backMetadata =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                cameraId = CameraId("0"),
                lensFacing = CameraCharacteristics.LENS_FACING_BACK,
            )
        val frontMetadata =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                cameraId = CameraId("1"),
                lensFacing = CameraCharacteristics.LENS_FACING_FRONT,
            )

        assertThat(frontMetadata[CameraMetadata.CAMERA_MULTI_RESOLUTION_STREAM_CONFIGURATION_MAP])
            .isNull()

        val multiResolutionStreamMap =
            backMetadata[CameraMetadata.CAMERA_MULTI_RESOLUTION_STREAM_CONFIGURATION_MAP]
        if (Build.VERSION.SDK_INT >= 31) {
            assertThat(multiResolutionStreamMap).isNotNull()
            assertThat(multiResolutionStreamMap!!.getOutputFormats())
                .containsExactly(StreamFormat.RAW_SENSOR, StreamFormat.RAW10)
            assertThat(multiResolutionStreamMap.getInputFormats()).isEmpty()
            assertThat(multiResolutionStreamMap.getOutputInfo(StreamFormat.RAW_SENSOR))
                .containsExactly(
                    MultiResolutionStreamInfo(
                        /* streamWidth= */ 4080,
                        /* streamHeight= */ 3072,
                        /* physicalCameraId= */ "2",
                    ),
                    MultiResolutionStreamInfo(
                        /* streamWidth= */ 4032,
                        /* streamHeight= */ 3024,
                        /* physicalCameraId= */ "3",
                    ),
                    MultiResolutionStreamInfo(
                        /* streamWidth= */ 4032,
                        /* streamHeight= */ 3024,
                        /* physicalCameraId= */ "4",
                    ),
                )
            assertThat(multiResolutionStreamMap.getOutputInfo(StreamFormat.RAW10))
                .containsExactly(
                    MultiResolutionStreamInfo(
                        /* streamWidth= */ 4080,
                        /* streamHeight= */ 3072,
                        /* physicalCameraId= */ "2",
                    ),
                    MultiResolutionStreamInfo(
                        /* streamWidth= */ 8160,
                        /* streamHeight= */ 6144,
                        /* physicalCameraId= */ "2",
                    ),
                    MultiResolutionStreamInfo(
                        /* streamWidth= */ 4032,
                        /* streamHeight= */ 3024,
                        /* physicalCameraId= */ "3",
                    ),
                    MultiResolutionStreamInfo(
                        /* streamWidth= */ 4032,
                        /* streamHeight= */ 3024,
                        /* physicalCameraId= */ "4",
                    ),
                    MultiResolutionStreamInfo(
                        /* streamWidth= */ 8064,
                        /* streamHeight= */ 6048,
                        /* physicalCameraId= */ "6",
                    ),
                    MultiResolutionStreamInfo(
                        /* streamWidth= */ 8064,
                        /* streamHeight= */ 6048,
                        /* physicalCameraId= */ "9",
                    ),
                )
        } else {
            assertThat(multiResolutionStreamMap).isNull()
        }
    }

    @Test
    fun verifyHighEndDeviceTemplate_providesAdvancedControlRanges() {
        val metadata =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                cameraId = CameraId("0"),
            )

        assertThat(metadata[CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE]).isNotNull()
        assertThat(metadata[CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP]).isNotNull()
        if (Build.VERSION.SDK_INT >= 30) {
            assertThat(metadata[CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE]).isNotNull()
        }
        assertThat(metadata[CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM])
            .isGreaterThan(1.0f)
    }

    @Test
    fun verifyHighEndDeviceTemplate_providesPhysicalCameraMetadata() {
        val backMetadata =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                cameraId = CameraId("0"),
                lensFacing = CameraCharacteristics.LENS_FACING_BACK,
            )
        val frontMetadata =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                cameraId = CameraId("1"),
                lensFacing = CameraCharacteristics.LENS_FACING_FRONT,
            )

        assertThat(backMetadata.physicalCameraIds).isNotEmpty()
        assertThat(frontMetadata.physicalCameraIds).isNotEmpty()
        assertThat(backMetadata.physicalCameraIds).containsNoneIn(frontMetadata.physicalCameraIds)
        assertThat(backMetadata.physicalRequestKeys).isNotEmpty()
        assertThat(frontMetadata.physicalRequestKeys).isNotEmpty()

        assertPhysicalCamerasHaveMetadata(backMetadata, CameraCharacteristics.LENS_FACING_BACK)
        assertPhysicalCamerasHaveMetadata(frontMetadata, CameraCharacteristics.LENS_FACING_FRONT)
    }

    @Test
    fun verifyHighEndDeviceTemplate_resolvesLensFacingAndNullCharacteristicsOverrides() {
        val metadata =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                cameraId = CameraId("1"),
                characteristicsOverrides =
                    mapOf(
                        CameraCharacteristics.LENS_FACING to
                            CameraCharacteristics.LENS_FACING_FRONT,
                        CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE to null,
                    ),
            )

        assertThat(metadata[CameraCharacteristics.LENS_FACING])
            .isEqualTo(CameraCharacteristics.LENS_FACING_FRONT)
        assertThat(metadata[CameraCharacteristics.SENSOR_ORIENTATION]).isEqualTo(270)
        assertThat(metadata[CameraCharacteristics.FLASH_INFO_AVAILABLE]).isFalse()
        assertThat(metadata.physicalCameraIds).isNotEmpty()
        assertThat(metadata[CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE]).isNull()
        assertThat(metadata.keys)
            .doesNotContain(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
    }

    @Test
    fun verifyHighEndDeviceTemplate_omitsDefaultPhysicalMetadataWithoutLogicalMultiCameraCapability() {
        val metadata =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                cameraId = CameraId("0"),
                characteristicsOverrides =
                    mapOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES to null),
            )

        assertThat(metadata.physicalCameraIds).isEmpty()
        assertThat(metadata.physicalRequestKeys).isEmpty()
        assertThat(metadata[CameraMetadata.CAMERA_MULTI_RESOLUTION_STREAM_CONFIGURATION_MAP])
            .isNull()
    }

    @Test
    fun verifyEmulatorDeviceTemplate_simulatesLimitedHardwareNoFlash() {
        val metadata =
            FakeCameraMetadata.fromTemplate(
                template = EmulatorDeviceTemplate,
                cameraId = CameraId("0"),
            )

        assertThat(metadata[CameraCharacteristics.LENS_FACING])
            .isEqualTo(CameraCharacteristics.LENS_FACING_BACK)
        assertThat(metadata[CameraCharacteristics.FLASH_INFO_AVAILABLE]).isFalse()
        assertThat(metadata[CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL])
            .isEqualTo(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED)
    }

    @Test
    fun verifyFromTemplateCorrectlyAppliesOverrides() {
        val metadata =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                lensFacing = CameraCharacteristics.LENS_FACING_FRONT,
            )

        assertThat(metadata[CameraCharacteristics.LENS_FACING])
            .isEqualTo(CameraCharacteristics.LENS_FACING_FRONT)
        assertThat(metadata[CameraCharacteristics.FLASH_INFO_AVAILABLE]).isFalse()
    }

    @Test
    fun verifyFromTemplateFrontFacing_defaultsSensorOrientationTo270() {
        val metadata =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                lensFacing = CameraCharacteristics.LENS_FACING_FRONT,
            )

        assertThat(metadata[CameraCharacteristics.LENS_FACING])
            .isEqualTo(CameraCharacteristics.LENS_FACING_FRONT)
        assertThat(metadata[CameraCharacteristics.SENSOR_ORIENTATION]).isEqualTo(270)
    }

    @Test
    fun cameraCharacteristicsWrapperProperties_delegateCorrectly() {
        val defaultWrapper: CameraCharacteristicsWrapper = FakeCameraMetadata()
        assertThat(defaultWrapper.cameraId).isEqualTo(FakeCameraIds.default)
        assertThat(defaultWrapper.keys).isEmpty()
        assertThat(defaultWrapper.captureRequestKeys).isEmpty()
        assertThat(defaultWrapper.captureResultKeys).isEmpty()
        assertThat(defaultWrapper.sessionKeys).isEmpty()
        assertThat(defaultWrapper.sessionCaptureRequestKeys).isEmpty()
        assertThat(defaultWrapper.physicalCameraIds).isEmpty()
        assertThat(defaultWrapper.physicalCaptureRequestKeys).isEmpty()
        assertThat(defaultWrapper.isRestricted).isFalse()
        assertThat(defaultWrapper.restrictedKeys).isEmpty()
        assertThat(defaultWrapper.dynamicKeys).isEmpty()
        assertThat(defaultWrapper.unwrapAs(CameraMetadata::class.java))
            .isSameInstanceAs(defaultWrapper)
        assertThat(defaultWrapper.unwrapAs(CameraCharacteristics::class.java)).isNull()

        val physicalMetadata = FakeCameraMetadata(cameraId = CameraId("2"))
        val metadata =
            FakeCameraMetadata(
                cameraId = CameraId("0"),
                characteristics = mapOf(CameraCharacteristics.SENSOR_ORIENTATION to 90),
                requestKeys = setOf(CaptureRequest.CONTROL_AE_MODE),
                resultKeys = setOf(CaptureResult.CONTROL_AE_STATE),
                sessionCharacteristicsKeys = setOf(CameraCharacteristics.SENSOR_ORIENTATION),
                sessionCaptureRequestKeys = setOf(CaptureRequest.CONTROL_AF_MODE),
                physicalMetadata = mapOf(CameraId("2") to physicalMetadata),
                physicalRequestKeys = setOf(CaptureRequest.FLASH_MODE),
                isRedacted = true,
                restrictedKeys = setOf(CameraCharacteristics.LENS_FACING),
                dynamicKeys = setOf(CameraCharacteristics.SENSOR_ORIENTATION),
            )

        assertThat(metadata.cameraId).isEqualTo(CameraId("0"))
        assertThat(metadata.captureRequestKeys).containsExactly(CaptureRequest.CONTROL_AE_MODE)
        assertThat(metadata.captureResultKeys).containsExactly(CaptureResult.CONTROL_AE_STATE)
        assertThat(metadata.sessionKeys).containsExactly(CameraCharacteristics.SENSOR_ORIENTATION)
        assertThat(metadata.sessionCharacteristicsKeys)
            .containsExactly(CameraCharacteristics.SENSOR_ORIENTATION)
        assertThat(metadata.sessionCaptureRequestKeys)
            .containsExactly(CaptureRequest.CONTROL_AF_MODE)
        assertThat(metadata.physicalCameraIds).containsExactly(CameraId("2"))
        assertThat(metadata.physicalCaptureRequestKeys).containsExactly(CaptureRequest.FLASH_MODE)
        assertThat(metadata.isRestricted).isTrue()
        assertThat(metadata.restrictedKeys).containsExactly(CameraCharacteristics.LENS_FACING)
        assertThat(metadata.dynamicKeys).containsExactly(CameraCharacteristics.SENSOR_ORIENTATION)
        assertThat(metadata.unwrapAs(CameraMetadata::class.java)).isSameInstanceAs(metadata)
        assertThat(metadata.unwrapAs(CameraCharacteristicsWrapper::class.java))
            .isSameInstanceAs(metadata)
        assertThat(metadata.unwrapAs(CameraCharacteristics::class.java)).isNull()
    }

    @Test
    fun verifyHighEndDeviceTemplate_providesBackAndFrontRequestTemplateParameters() {
        val backTemplates =
            FakeCameraMetadata.fromTemplate(
                    template = HighEndDeviceTemplate,
                    cameraId = CameraId("0"),
                )
                .requestTemplateParameters
        val frontTemplates =
            FakeCameraMetadata.fromTemplate(
                    template = HighEndDeviceTemplate,
                    cameraId = CameraId("1"),
                    lensFacing = CameraCharacteristics.LENS_FACING_FRONT,
                )
                .requestTemplateParameters

        val expectedTemplates =
            listOf(
                RequestTemplate(CameraDevice.TEMPLATE_PREVIEW),
                RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                RequestTemplate(CameraDevice.TEMPLATE_RECORD),
                RequestTemplate(CameraDevice.TEMPLATE_VIDEO_SNAPSHOT),
                RequestTemplate(CameraDevice.TEMPLATE_ZERO_SHUTTER_LAG),
                RequestTemplate(CameraDevice.TEMPLATE_MANUAL),
            )
        assertThat(backTemplates.keys).containsExactlyElementsIn(expectedTemplates)
        assertThat(frontTemplates.keys).containsExactlyElementsIn(expectedTemplates)

        val backPreview = backTemplates.getValue(RequestTemplate(CameraDevice.TEMPLATE_PREVIEW))
        val frontPreview = frontTemplates.getValue(RequestTemplate(CameraDevice.TEMPLATE_PREVIEW))
        assertThat(backPreview[CaptureRequest.LENS_FOCAL_LENGTH]).isEqualTo(6.9f)
        assertThat(frontPreview[CaptureRequest.LENS_FOCAL_LENGTH]).isEqualTo(2.713f)
        assertThat(backPreview[CaptureRequest.CONTROL_AF_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        assertThat(
                backTemplates
                    .getValue(RequestTemplate(CameraDevice.TEMPLATE_RECORD))[
                        CaptureRequest.CONTROL_AF_MODE]
            )
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        assertThat(
                frontTemplates
                    .getValue(RequestTemplate(CameraDevice.TEMPLATE_VIDEO_SNAPSHOT))[
                        CaptureRequest.CONTROL_AF_MODE]
            )
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        assertThat(
                backTemplates
                    .getValue(RequestTemplate(CameraDevice.TEMPLATE_MANUAL))[
                        CaptureRequest.CONTROL_MODE]
            )
            .isEqualTo(CaptureRequest.CONTROL_MODE_OFF)
    }

    @Test
    fun verifyHighEndDeviceTemplate_clampsRequestTemplateModesToCharacteristicsOverrides() {
        val autoOnlyAfTemplates =
            FakeCameraMetadata.fromTemplate(
                    characteristicsOverrides =
                        mapOf(
                            CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES to
                                intArrayOf(
                                    CaptureRequest.CONTROL_AF_MODE_OFF,
                                    CaptureRequest.CONTROL_AF_MODE_AUTO,
                                ),
                            CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES to
                                intArrayOf(CaptureRequest.CONTROL_AE_MODE_OFF),
                            CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES to
                                intArrayOf(CaptureRequest.CONTROL_AWB_MODE_OFF),
                        )
                )
                .requestTemplateParameters
        val fixedFocusTemplates =
            FakeCameraMetadata.fromTemplate(
                    characteristicsOverrides =
                        mapOf(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE to 0.0f)
                )
                .requestTemplateParameters

        val autoOnlyPreview =
            autoOnlyAfTemplates.getValue(RequestTemplate(CameraDevice.TEMPLATE_PREVIEW))
        assertThat(autoOnlyPreview[CaptureRequest.CONTROL_AF_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_AUTO)
        assertThat(autoOnlyPreview[CaptureRequest.CONTROL_AE_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AE_MODE_OFF)
        assertThat(autoOnlyPreview[CaptureRequest.CONTROL_AWB_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AWB_MODE_OFF)
        assertThat(
                autoOnlyAfTemplates
                    .getValue(RequestTemplate(CameraDevice.TEMPLATE_MANUAL))[
                        CaptureRequest.CONTROL_AF_MODE]
            )
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_OFF)
        assertThat(
                fixedFocusTemplates
                    .getValue(RequestTemplate(CameraDevice.TEMPLATE_PREVIEW))[
                        CaptureRequest.CONTROL_AF_MODE]
            )
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_OFF)
    }

    private fun assertPhysicalCamerasHaveMetadata(
        metadata: CameraMetadata,
        expectedLensFacing: Int,
    ) {
        for (physicalId in metadata.physicalCameraIds) {
            val physicalCamera = metadata.awaitPhysicalMetadata(physicalId)
            assertThat(physicalCamera[CameraCharacteristics.LENS_FACING])
                .isEqualTo(expectedLensFacing)
            assertThat(physicalCamera[CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE]).isNotNull()
            assertThat(physicalCamera[CameraCharacteristics.LENS_INTRINSIC_CALIBRATION]).isNotNull()
            if (Build.VERSION.SDK_INT >= 30) {
                assertThat(physicalCamera[CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE])
                    .isNotNull()
            }
            val streamMap = physicalCamera[CameraMetadata.CAMERA_STREAM_CONFIGURATION_MAP]
            assertThat(streamMap).isNotNull()
            val outputFormats = streamMap!!.getOutputFormats()
            assertThat(outputFormats).isNotEmpty()
            for (format in outputFormats) {
                val sizes = streamMap.getOutputSizes(format)
                assertThat(sizes).isNotEmpty()
                for (size in sizes) {
                    assertThat(streamMap.getOutputMinFrameDuration(format, size)).isAtLeast(0L)
                    assertThat(streamMap.getOutputStallDuration(format, size)).isAtLeast(0L)
                }
            }
        }
    }
}

@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.NEWEST_SDK])
class RequestMetadataTest {

    @Test
    fun canRetrieveCaptureRequestOrCameraMetadataViaInterface() {
        val requestMetadata =
            FakeRequestMetadata(
                requestParameters = mapOf(CaptureRequest.JPEG_QUALITY to 95),
                request =
                    Request(
                        streams = listOf(),
                        parameters = mapOf(CaptureRequest.JPEG_QUALITY to 20),
                        extras = mapOf(FakeMetadata.TEST_KEY to 42),
                    ),
            )

        assertThat(requestMetadata[CaptureRequest.JPEG_QUALITY]).isEqualTo(95)
        assertThat(requestMetadata[CaptureRequest.COLOR_CORRECTION_MODE]).isNull()
        assertThat(requestMetadata[FakeMetadata.TEST_KEY]).isEqualTo(42)
        assertThat(requestMetadata[FakeMetadata.TEST_KEY_ABSENT]).isNull()

        assertThat(requestMetadata.request[CaptureRequest.JPEG_QUALITY]).isEqualTo(20)
        assertThat(requestMetadata.request[CaptureRequest.COLOR_CORRECTION_MODE]).isNull()
        assertThat(requestMetadata.request[FakeMetadata.TEST_KEY]).isEqualTo(42)
        assertThat(requestMetadata.request[FakeMetadata.TEST_KEY_ABSENT]).isNull()
        assertThat(requestMetadata.physicalParameters).isEmpty()
        assertThat(requestMetadata[CameraId("2"), CaptureRequest.JPEG_QUALITY]).isNull()
        assertThat(requestMetadata[CameraId("2"), FakeMetadata.TEST_KEY]).isNull()
    }

    @Test
    fun canRetrievePhysicalParametersViaInterface() {
        val cam2 = CameraId("2")
        val cam5 = CameraId("5")
        val cam9 = CameraId("9")
        val requestMetadata =
            FakeRequestMetadata(
                physicalParameters =
                    mapOf(
                        cam2 to
                            mapOf<Any, Any?>(
                                CaptureRequest.JPEG_QUALITY to 95.toByte(),
                                CaptureRequest.NOISE_REDUCTION_MODE to null,
                                FakeMetadata.TEST_KEY to 42,
                            ),
                        cam5 to
                            mapOf(
                                CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_HIGH_QUALITY
                            ),
                    )
            )

        assertThat(requestMetadata.physicalParameters.keys).containsExactly(cam2, cam5)
        assertThat(requestMetadata[cam2, CaptureRequest.JPEG_QUALITY]).isEqualTo(95.toByte())
        assertThat(requestMetadata.getOrDefault(cam2, CaptureRequest.JPEG_QUALITY, 10.toByte()))
            .isEqualTo(95.toByte())
        assertThat(requestMetadata[cam2, CaptureRequest.NOISE_REDUCTION_MODE]).isNull()
        assertThat(
                requestMetadata.getOrDefault(
                    cam2,
                    CaptureRequest.NOISE_REDUCTION_MODE,
                    CaptureRequest.NOISE_REDUCTION_MODE_FAST,
                )
            )
            .isEqualTo(CaptureRequest.NOISE_REDUCTION_MODE_FAST)
        assertThat(requestMetadata[cam2, CaptureRequest.EDGE_MODE]).isNull()
        assertThat(
                requestMetadata.getOrDefault(
                    cam2,
                    CaptureRequest.EDGE_MODE,
                    CaptureRequest.EDGE_MODE_OFF,
                )
            )
            .isEqualTo(CaptureRequest.EDGE_MODE_OFF)
        assertThat(requestMetadata[cam2, FakeMetadata.TEST_KEY]).isEqualTo(42)
        assertThat(requestMetadata.getOrDefault(cam2, FakeMetadata.TEST_KEY, 0)).isEqualTo(42)
        assertThat(requestMetadata[cam2, FakeMetadata.TEST_KEY_ABSENT]).isNull()
        assertThat(requestMetadata.getOrDefault(cam2, FakeMetadata.TEST_KEY_ABSENT, 99))
            .isEqualTo(99)

        assertThat(requestMetadata[cam5, CaptureRequest.EDGE_MODE])
            .isEqualTo(CaptureRequest.EDGE_MODE_HIGH_QUALITY)
        assertThat(requestMetadata[cam9, CaptureRequest.EDGE_MODE]).isNull()
        assertThat(
                requestMetadata.getOrDefault(
                    cam9,
                    CaptureRequest.EDGE_MODE,
                    CaptureRequest.EDGE_MODE_OFF,
                )
            )
            .isEqualTo(CaptureRequest.EDGE_MODE_OFF)
        assertThat(requestMetadata[cam9, FakeMetadata.TEST_KEY]).isNull()
        assertThat(requestMetadata.getOrDefault(cam9, FakeMetadata.TEST_KEY, 7)).isEqualTo(7)
    }

    @Test
    fun fromRequest_propagatesPhysicalParameters() {
        val cam5 = CameraId("5")
        val fakeSurfaces = FakeSurfaces()
        val surface = fakeSurfaces.createFakeSurface()
        val streamId = StreamId(1)
        val request =
            Request(
                streams = listOf(streamId),
                parameters = mapOf(CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_OFF),
                physicalParameters =
                    mapOf(
                        cam5 to
                            mapOf(
                                CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_HIGH_QUALITY,
                                FakeMetadata.TEST_KEY to 77,
                            )
                    ),
            )

        val metadata = FakeRequestMetadata.from(request, mapOf(streamId to surface))

        assertThat(metadata.physicalParameters.keys).containsExactly(cam5)
        assertThat(metadata[cam5, CaptureRequest.EDGE_MODE])
            .isEqualTo(CaptureRequest.EDGE_MODE_HIGH_QUALITY)
        assertThat(metadata[cam5, FakeMetadata.TEST_KEY]).isEqualTo(77)

        fakeSurfaces.close()
    }
}

@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.NEWEST_SDK])
class FrameMetadataTest {
    @Test
    fun canRetrieveCaptureResultOrCameraMetadataViaInterface() {
        val metadata =
            FakeFrameMetadata(
                resultMetadata = mapOf(CaptureResult.JPEG_QUALITY to 95),
                extraResultMetadata = mapOf(FakeMetadata.TEST_KEY to 42),
            )

        assertThat(metadata[FakeMetadata.TEST_KEY]).isEqualTo(42)
        assertThat(metadata[FakeMetadata.TEST_KEY_ABSENT]).isNull()

        assertThat(metadata[CaptureResult.JPEG_QUALITY]).isEqualTo(95)
        assertThat(metadata[CaptureResult.COLOR_CORRECTION_MODE]).isNull()

        assertThat(metadata.getOrDefault(CaptureResult.JPEG_QUALITY, 10)).isEqualTo(95)
        assertThat(metadata.getOrDefault(CaptureResult.COLOR_CORRECTION_MODE, -1)).isEqualTo(-1)

        assertThat(metadata.keys).containsExactly(CaptureResult.JPEG_QUALITY)
        assertThat(metadata.metadataKeys).containsExactly(FakeMetadata.TEST_KEY)
    }

    @Test
    fun fakeFrameMetadata_includesExtraMetadataInKeysAndMetadataKeys() {
        val extraMetaKey = Metadata.Key<String>("extra.meta.key")
        val metadata =
            FakeFrameMetadata(
                resultMetadata = mapOf(CaptureResult.JPEG_QUALITY to 95),
                extraResultMetadata = mapOf(FakeMetadata.TEST_KEY to 42),
                extraMetadata =
                    mapOf(
                        CaptureResult.LENS_STATE to CaptureResult.LENS_STATE_STATIONARY,
                        extraMetaKey to "extra_value",
                    ),
            )

        assertThat(metadata[CaptureResult.JPEG_QUALITY]).isEqualTo(95)
        assertThat(metadata[CaptureResult.LENS_STATE])
            .isEqualTo(CaptureResult.LENS_STATE_STATIONARY)
        assertThat(metadata[FakeMetadata.TEST_KEY]).isEqualTo(42)
        assertThat(metadata[extraMetaKey]).isEqualTo("extra_value")

        assertThat(metadata.keys)
            .containsExactly(CaptureResult.JPEG_QUALITY, CaptureResult.LENS_STATE)
        assertThat(metadata.metadataKeys).containsExactly(FakeMetadata.TEST_KEY, extraMetaKey)
    }
}

@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.NEWEST_SDK])
class MetadataTransformTest {
    private val metadata =
        FakeCameraMetadata.fromTemplate(
            template = HighEndDeviceTemplate,
            lensFacing = CameraCharacteristics.LENS_FACING_FRONT,
            metadataOverrides = mapOf(FakeMetadata.TEST_KEY to 42),
        )

    private val requestMetadata =
        FakeRequestMetadata(
            requestParameters = mapOf(CaptureRequest.JPEG_QUALITY to 95),
            request =
                Request(
                    streams = listOf(),
                    parameters = mapOf(CaptureRequest.JPEG_QUALITY to 20),
                    extras = mapOf(FakeMetadata.TEST_KEY to 42),
                ),
        )

    private val fakeFrameInfo = FakeFrameInfo(requestMetadata = requestMetadata)

    @Test
    fun defaultMetadataTransformIsNoOp() {
        val transform = MetadataTransform()
        val overrides =
            transform.transformFn.computeOverridesFor(fakeFrameInfo, CameraId("Fake"), listOf())

        assertThat(overrides).isEmpty()
    }

    @Test
    fun canCreateAndInvokeMetadataTransform() {
        val transform =
            MetadataTransform(
                transformFn =
                    object : MetadataTransform.TransformFn {
                        override fun computeOverridesFor(
                            result: FrameInfo,
                            camera: CameraId,
                            related: List<FrameInfo?>,
                        ): Map<*, Any?> {
                            return mapOf(FakeMetadata.TEST_KEY to result.frameNumber.value)
                        }
                    }
            )
        val overrides =
            transform.transformFn.computeOverridesFor(
                FakeFrameInfo(metadata = FakeFrameMetadata(frameNumber = CameraFrameNumber(128))),
                CameraId("Fake"),
                listOf(),
            )

        assertThat(overrides).hasSize(1)
        assertThat(overrides[FakeMetadata.TEST_KEY]).isEqualTo(128)
    }

    @Test
    fun canUseCameraMetadataForTransforms() {
        val transform =
            MetadataTransform(
                transformFn =
                    object : MetadataTransform.TransformFn {
                        override fun computeOverridesFor(
                            result: FrameInfo,
                            camera: CameraId,
                            related: List<FrameInfo?>,
                        ): Map<*, Any?> {
                            return mapOf(FakeMetadata.TEST_KEY to metadata[FakeMetadata.TEST_KEY])
                        }
                    }
            )
        val overrides =
            transform.transformFn.computeOverridesFor(fakeFrameInfo, CameraId("Fake"), listOf())

        assertThat(overrides).hasSize(1)
        assertThat(overrides[FakeMetadata.TEST_KEY]).isEqualTo(42)
    }
}
