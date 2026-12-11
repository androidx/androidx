/*
 * Copyright 2022 The Android Open Source Project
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
@file:Suppress("DEPRECATION")

package androidx.camera.camera2.adapter

import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_OFF
import android.hardware.camera2.CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_ON
import android.hardware.camera2.CameraExtensionCharacteristics
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_OFF
import android.os.Build
import android.util.Range
import android.util.Size
import android.util.SizeF
import androidx.annotation.OptIn
import androidx.camera.camera2.adapter.CameraInfoAdapter.Companion.unwrapAs
import androidx.camera.camera2.impl.Camera2ImplConfig
import androidx.camera.camera2.impl.DisplayInfoManager
import androidx.camera.camera2.impl.ZoomControl
import androidx.camera.camera2.internal.DOLBY_VISION_10B_UNCONSTRAINED
import androidx.camera.camera2.internal.HLG10_UNCONSTRAINED
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.camera2.pipe.CameraBackendId
import androidx.camera.camera2.pipe.CameraMetadata
import androidx.camera.camera2.pipe.testing.FakeCameraDevices
import androidx.camera.camera2.pipe.testing.FakeCameraExtensionMetadata
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.testing.FakeCameraInfoAdapterCreator
import androidx.camera.camera2.testing.FakeCameraInfoAdapterCreator.createCameraInfoAdapter
import androidx.camera.camera2.testing.FakeCameraProperties
import androidx.camera.camera2.testing.FakeUseCaseCameraRequestControl
import androidx.camera.camera2.testing.FakeZoomCompat
import androidx.camera.camera2.testing.TestShadowWindowManager
import androidx.camera.common.CameraId
import androidx.camera.core.CameraInfo
import androidx.camera.core.DynamicRange
import androidx.camera.core.DynamicRange.DOLBY_VISION_10_BIT
import androidx.camera.core.DynamicRange.DOLBY_VISION_8_BIT
import androidx.camera.core.DynamicRange.HDR10_10_BIT
import androidx.camera.core.DynamicRange.HDR10_PLUS_10_BIT
import androidx.camera.core.DynamicRange.HLG_10_BIT
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.ZoomState
import androidx.camera.core.impl.AdapterCameraInfo
import androidx.camera.core.impl.CameraExtensionMode
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.CameraMode
import androidx.camera.core.impl.ImageFormatConstants
import androidx.camera.core.impl.ResolvedStreamInfo
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType
import androidx.camera.core.internal.CalculatedUseCaseInfo
import androidx.camera.core.internal.StreamSpecQueryResult
import androidx.camera.testing.impl.fakes.FakeCameraConfig
import androidx.camera.testing.impl.fakes.FakeUseCaseConfig
import androidx.camera.testing.impl.fakes.FakeUseCaseConfigFactory
import androidx.testutils.MainDispatcherRule
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.google.common.util.concurrent.MoreExecutors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadows.ShadowDisplayManager
import org.robolectric.shadows.StreamConfigurationMapBuilder

@RunWith(RobolectricCameraPipeTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class CameraInfoAdapterTest {
    private val zoomControl = ZoomControl(FakeZoomCompat())
    private val cameraInfoAdapter = createCameraInfoAdapter(zoomControl = zoomControl)

    @get:Rule
    val dispatcherRule = MainDispatcherRule(MoreExecutors.directExecutor().asCoroutineDispatcher())

    @After
    fun tearDown() {
        DisplayInfoManager.releaseInstance()
    }

    private val defaultCameraId = "0"
    private val defaultCameraProperties = FakeCameraProperties()

    private val telephotoCameraId = "2"

    // Only SENSOR_INFO_PHYSICAL_SIZE has been made less wider and everything else kept the same
    private val telephotoCameraProperties =
        createCameraProperties(
            mapOf(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE to SizeF(1f, 1f))
        )

    private val ultraWideCameraId = "2"

    // Only SENSOR_INFO_PHYSICAL_SIZE has been made wider and everything else kept the same
    private val ultraWideCameraProperties =
        createCameraProperties(
            mapOf(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE to SizeF(100f, 100f))
        )

    @Test
    fun getSupportedResolutions() {
        // Act.
        val resolutions: List<Size> =
            cameraInfoAdapter.getSupportedResolutions(
                ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE
            )

        // Assert.
        assertThat(resolutions).containsExactly(Size(1920, 1080), Size(1280, 720), Size(640, 480))
    }

    @Test
    fun getSupportedFpsRanges() {
        // Act.
        val ranges: Set<Range<Int>> = cameraInfoAdapter.supportedFrameRateRanges

        // Assert.
        assertThat(ranges)
            .containsExactlyElementsIn(
                defaultCameraProperties.metadata[
                        CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES]!!
            )
    }

    @Test
    fun canReturnIsFocusMeteringSupported() {
        val factory = SurfaceOrientedMeteringPointFactory(1.0f, 1.0f)
        val action = FocusMeteringAction.Builder(factory.createPoint(0.5f, 0.5f)).build()

        assertWithMessage("isFocusMeteringSupported() method did not return successfully")
            .that(cameraInfoAdapter.isFocusMeteringSupported(action))
            .isAnyOf(true, false)
    }

    @Test
    fun canReturnDefaultZoomState() {
        // make new ZoomControl to test first-time initialization scenario
        val zoomControl = ZoomControl(FakeZoomCompat())
        val cameraInfoAdapter = createCameraInfoAdapter(zoomControl = zoomControl)

        assertWithMessage("zoomState did not return default zoom ratio successfully")
            .that(cameraInfoAdapter.zoomState.value)
            .isEqualTo(zoomControl.defaultZoomState)
    }

    @Test
    fun canObserveZoomStateUpdate(): Unit = runBlocking {
        var currentZoomState: ZoomState = ZoomValue(-1.0f, -1.0f, -1.0f)
        cameraInfoAdapter.zoomState.observeForever { currentZoomState = it }

        // if useCaseCamera is null, zoom setting operation will be cancelled
        zoomControl.requestControl = FakeUseCaseCameraRequestControl()

        val expectedZoomState = ZoomValue(3.0f, 1.0f, 10.0f)
        zoomControl.applyZoomState(expectedZoomState)[3, TimeUnit.SECONDS]

        assertWithMessage("zoomState did not return the correct zoom state successfully")
            .that(currentZoomState)
            .isEqualTo(expectedZoomState)
    }

    @Test
    fun canObserveZoomStateReset(): Unit = runBlocking {
        var currentZoomState: ZoomState = ZoomValue(-1.0f, -1.0f, -1.0f)
        cameraInfoAdapter.zoomState.observeForever { currentZoomState = it }

        // if useCaseCamera is null, zoom setting operation will be cancelled
        zoomControl.requestControl = FakeUseCaseCameraRequestControl()

        zoomControl.reset()

        // minZoom and maxZoom will be set as 0 due to FakeZoomCompat using those values
        assertWithMessage("zoomState did not return default zoom state successfully")
            .that(currentZoomState)
            .isEqualTo(zoomControl.defaultZoomState)
    }

    @Test
    fun cameraInfo_getImplementationType_legacy() {
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraProperties =
                    createCameraProperties(
                        mapOf(
                            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL to
                                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY
                        )
                    )
            )
        assertThat(cameraInfo.implementationType)
            .isEqualTo(CameraInfo.IMPLEMENTATION_TYPE_CAMERA2_LEGACY)
    }

    @Test
    fun cameraInfo_getImplementationType_noneLegacy() {
        val cameraInfo: CameraInfoInternal = createCameraInfoAdapter()
        assertThat(cameraInfo.implementationType).isEqualTo(CameraInfo.IMPLEMENTATION_TYPE_CAMERA2)
    }

    @Test
    fun cameraInfo_isPreviewStabilizationSupported() {
        val cameraInfo: CameraInfoInternal = createCameraInfoAdapter()

        assertThat(cameraInfo.isPreviewStabilizationSupported).apply {
            if (Build.VERSION.SDK_INT >= 33) {
                isTrue()
            } else {
                isFalse()
            }
        }
    }

    @Test
    fun cameraInfo_isPreviewStabilizationNotSupported() {
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraProperties =
                    createCameraProperties(
                        mapOf(
                            CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES to
                                intArrayOf(
                                    CONTROL_VIDEO_STABILIZATION_MODE_OFF,
                                    CONTROL_VIDEO_STABILIZATION_MODE_ON,
                                )
                        )
                    )
            )

        assertThat(cameraInfo.isPreviewStabilizationSupported).isFalse()
    }

    @Test
    fun cameraInfo_isVideoStabilizationSupported() {
        val cameraInfo: CameraInfoInternal = createCameraInfoAdapter()

        assertThat(cameraInfo.isVideoStabilizationSupported).isTrue()
    }

    @Test
    fun cameraInfo_isVideoStabilizationNotSupported() {
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraProperties =
                    createCameraProperties(
                        mapOf(
                            CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES to
                                intArrayOf(CONTROL_VIDEO_STABILIZATION_MODE_OFF)
                        )
                    )
            )

        assertThat(cameraInfo.isVideoStabilizationSupported).isFalse()
    }

    // Analog to Camera2CameraInfoImplTest#apiVersionMet_canReturnSupportedHdrDynamicRanges()
    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun cameraInfo_hdrDynamicRangeSupported() {
        val cameraInfo: CameraInfo =
            createCameraInfoAdapter(
                cameraProperties =
                    createCameraProperties(
                        mapOf(
                            CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES to
                                HLG10_UNCONSTRAINED
                        )
                    )
            )

        assertThat(
                cameraInfo.querySupportedDynamicRanges(
                    setOf(
                        HLG_10_BIT,
                        HDR10_10_BIT,
                        HDR10_PLUS_10_BIT,
                        DOLBY_VISION_10_BIT,
                        DOLBY_VISION_8_BIT,
                    )
                )
            )
            .containsExactly(HLG_10_BIT)

        assertThat(
                cameraInfo.querySupportedDynamicRanges(setOf(DynamicRange.HDR_UNSPECIFIED_10_BIT))
            )
            .containsExactly(HLG_10_BIT)
    }

    @Test
    fun cameraInfo_getSupportedColorSpaces_returnsSrgbBaselineWithoutProfiles() {
        val cameraInfo: CameraInfo = createCameraInfoAdapter()

        assertThat(cameraInfo.getSupportedColorSpaces(DynamicRange.SDR))
            .containsExactly(androidx.camera.core.ColorSpace.SRGB)
        assertThat(cameraInfo.getSupportedColorSpaces(HLG_10_BIT)).isEmpty()
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun cameraInfo_getSupportedColorSpaces_hlg10SupportedWithoutColorSpaceProfiles_returnsEmpty() {
        val cameraInfo: CameraInfo =
            createCameraInfoAdapter(
                cameraProperties =
                    createCameraProperties(
                        mapOf(
                            CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES to
                                HLG10_UNCONSTRAINED
                        )
                    )
            )

        assertThat(cameraInfo.querySupportedDynamicRanges(setOf(HLG_10_BIT)))
            .containsExactly(HLG_10_BIT)
        assertThat(cameraInfo.getSupportedColorSpaces(HLG_10_BIT)).isEmpty()
        assertThat(cameraInfo.getSupportedColorSpaces(DynamicRange.SDR))
            .containsExactly(androidx.camera.core.ColorSpace.SRGB)
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun cameraInfo_tenBitHdrDynamicRangeSupported_whenAlsoQuerying8Bit() {
        val cameraInfo: CameraInfo =
            createCameraInfoAdapter(
                cameraProperties =
                    createCameraProperties(
                        mapOf(
                            CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES to
                                DOLBY_VISION_10B_UNCONSTRAINED
                        )
                    )
            )

        assertThat(
                cameraInfo.querySupportedDynamicRanges(
                    setOf(DOLBY_VISION_10_BIT, DOLBY_VISION_8_BIT)
                )
            )
            .containsExactly(DOLBY_VISION_10_BIT)
    }

    // Analog to Camera2CameraInfoImplTest#apiVersionMet_canReturnSupportedDynamicRanges()
    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun cameraInfo_returnsAllSupportedDynamicRanges_whenQueryingWithUnspecified() {
        val cameraInfo: CameraInfo =
            createCameraInfoAdapter(
                cameraProperties =
                    createCameraProperties(
                        mapOf(
                            CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES to
                                HLG10_UNCONSTRAINED
                        )
                    )
            )

        assertThat(cameraInfo.querySupportedDynamicRanges(setOf(DynamicRange.UNSPECIFIED)))
            .containsExactly(DynamicRange.SDR, HLG_10_BIT)
    }

    // Analog to
    // Camera2CameraInfoImplTest#apiVersionMet_canReturnSupportedDynamicRanges_fromFullySpecified()
    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun cameraInfo_hdrAndSdrDynamicRangesSupported_whenQueryingWithFullySpecified() {
        val cameraInfo: CameraInfo =
            createCameraInfoAdapter(
                cameraProperties =
                    createCameraProperties(
                        mapOf(
                            CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES to
                                HLG10_UNCONSTRAINED
                        )
                    )
            )

        assertThat(cameraInfo.querySupportedDynamicRanges(setOf(DynamicRange.SDR, HLG_10_BIT)))
            .containsExactly(DynamicRange.SDR, HLG_10_BIT)
    }

    // b/570642640: Devices may list 10-bit dynamic range profiles without advertising the
    // DYNAMIC_RANGE_TEN_BIT capability. Such devices can't configure 10-bit outputs.
    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun cameraInfo_onlySdrSupported_whenProfilesListedWithoutTenBitCapability() {
        val cameraInfo: CameraInfo =
            createCameraInfoAdapter(
                cameraProperties =
                    createCameraProperties(
                        mapOf(
                            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES to null,
                            CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES to
                                HLG10_UNCONSTRAINED,
                        )
                    )
            )

        assertThat(cameraInfo.querySupportedDynamicRanges(setOf(DynamicRange.UNSPECIFIED)))
            .containsExactly(DynamicRange.SDR)
        assertThat(
                cameraInfo.querySupportedDynamicRanges(
                    setOf(HLG_10_BIT, DynamicRange.HDR_UNSPECIFIED_10_BIT)
                )
            )
            .isEmpty()
    }

    // Analog to Camera2CameraInfoImplTest#apiVersionNotMet_canReturnSupportedDynamicRanges()
    @Test
    fun cameraInfo_queryUnspecifiedDynamicRangeSupported() {
        val cameraInfo: CameraInfo = createCameraInfoAdapter()

        assertThat(cameraInfo.querySupportedDynamicRanges(setOf(DynamicRange.UNSPECIFIED)))
            .containsExactly(DynamicRange.SDR)
    }

    // Analog to Camera2CameraInfoImplTest#apiVersionNotMet_queryHdrDynamicRangeNotSupported()
    @Test
    fun cameraInfo_queryForHdrWhenUnsupported_returnsEmptySet() {
        val cameraInfo: CameraInfo = createCameraInfoAdapter()

        assertThat(
                cameraInfo.querySupportedDynamicRanges(setOf(DynamicRange.HDR_UNSPECIFIED_10_BIT))
            )
            .isEmpty()
    }

    // Analog to Camera2CameraInfoImplTest#querySdrDynamicRange_alwaysSupported()
    @Test
    fun cameraInfo_querySdrSupported() {
        val cameraInfo: CameraInfo = createCameraInfoAdapter()

        assertThat(cameraInfo.querySupportedDynamicRanges(setOf(DynamicRange.SDR)))
            .containsExactly(DynamicRange.SDR)
    }

    // Analog to Camera2CameraInfoImplTest#queryDynamicRangeWithEmptySet_throwsException()
    @Test
    fun cameraInfo_queryWithEmptySet_throwsException() {
        val cameraInfo: CameraInfo = createCameraInfoAdapter()

        assertThrows(IllegalArgumentException::class.java) {
            cameraInfo.querySupportedDynamicRanges(emptySet())
        }
    }

    @Test
    fun cameraInfo_queryLogicalMultiCameraSupported() {
        val cameraInfo: CameraInfo = createCameraInfoAdapter()

        assertThat(cameraInfo.isLogicalMultiCameraSupported).isTrue()
    }

    @OptIn(ExperimentalCamera2Interop::class)
    @Test
    fun cameraInfo_getPhysicalCameraInfos() {
        val cameraInfo: CameraInfo = createCameraInfoAdapter()
        val physicalCameraIds =
            checkNotNull(cameraInfo.unwrapAs(CameraMetadata::class.java)).physicalCameraIds

        assertThat(cameraInfo.physicalCameraInfos).isNotNull()
        assertThat(cameraInfo.physicalCameraInfos.size).isEqualTo(physicalCameraIds.size)
        for (info in cameraInfo.physicalCameraInfos) {
            assertThat(physicalCameraIds)
                .contains(CameraId(Camera2CameraInfo.from(info).getCameraId()))
        }
    }

    @Test
    fun intrinsicZoomRatioIsLessThan1_whenSensorHorizontalLengthWiderThanDefault() {
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraId = CameraId(ultraWideCameraId),
                cameraProperties = ultraWideCameraProperties,
                cameraDevices =
                    FakeCameraDevices(
                        defaultCameraBackendId = CameraBackendId(defaultCameraId),
                        concurrentCameraBackendIds = emptySet(),
                        cameraMetadataMap =
                            mapOf(
                                CameraBackendId(defaultCameraId) to
                                    listOf(defaultCameraProperties.metadata),
                                CameraBackendId(ultraWideCameraId) to
                                    listOf(ultraWideCameraProperties.metadata),
                            ),
                    ),
            )

        assertThat(cameraInfo.intrinsicZoomRatio).isLessThan(1)
    }

    @Test
    fun intrinsicZoomRatioIsGreaterThan1_whenSensorHorizontalLengthSmallerThanDefault() {
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraId = CameraId(telephotoCameraId),
                cameraProperties = telephotoCameraProperties,
                cameraDevices =
                    FakeCameraDevices(
                        defaultCameraBackendId = CameraBackendId(defaultCameraId),
                        concurrentCameraBackendIds = emptySet(),
                        cameraMetadataMap =
                            mapOf(
                                CameraBackendId(defaultCameraId) to
                                    listOf(defaultCameraProperties.metadata),
                                CameraBackendId(telephotoCameraId) to
                                    listOf(telephotoCameraProperties.metadata),
                            ),
                    ),
            )

        assertThat(cameraInfo.intrinsicZoomRatio).isGreaterThan(1)
    }

    @Test
    fun intrinsicZoomRatioIsUnknown_whenNoLensFacingInfo() {
        val cameraProperties =
            createCameraProperties(mapOf(CameraCharacteristics.LENS_FACING to null))
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraId = CameraId(defaultCameraId),
                cameraProperties = cameraProperties,
                cameraDevices =
                    FakeCameraDevices(
                        defaultCameraBackendId = CameraBackendId(defaultCameraId),
                        concurrentCameraBackendIds = emptySet(),
                        cameraMetadataMap =
                            mapOf(
                                CameraBackendId(defaultCameraId) to
                                    listOf(cameraProperties.metadata)
                            ),
                    ),
            )

        assertThat(cameraInfo.intrinsicZoomRatio).isEqualTo(CameraInfo.INTRINSIC_ZOOM_RATIO_UNKNOWN)
    }

    @Test
    fun intrinsicZoomRatioIsUnknown_whenNoLensFocalLengthInfo() {
        val cameraProperties =
            createCameraProperties(
                mapOf(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS to null)
            )
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraId = CameraId(defaultCameraId),
                cameraProperties = cameraProperties,
                cameraDevices =
                    FakeCameraDevices(
                        defaultCameraBackendId = CameraBackendId(defaultCameraId),
                        concurrentCameraBackendIds = emptySet(),
                        cameraMetadataMap =
                            mapOf(
                                CameraBackendId(defaultCameraId) to
                                    listOf(cameraProperties.metadata)
                            ),
                    ),
            )

        assertThat(cameraInfo.intrinsicZoomRatio).isEqualTo(CameraInfo.INTRINSIC_ZOOM_RATIO_UNKNOWN)
    }

    @Test
    fun intrinsicZoomRatioIsUnknown_whenNoSensorOrientationInfo() {
        val cameraProperties =
            createCameraProperties(mapOf(CameraCharacteristics.SENSOR_ORIENTATION to null))
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraId = CameraId(defaultCameraId),
                cameraProperties = cameraProperties,
                cameraDevices =
                    FakeCameraDevices(
                        defaultCameraBackendId = CameraBackendId(defaultCameraId),
                        concurrentCameraBackendIds = emptySet(),
                        cameraMetadataMap =
                            mapOf(
                                CameraBackendId(defaultCameraId) to
                                    listOf(cameraProperties.metadata)
                            ),
                    ),
            )

        assertThat(cameraInfo.intrinsicZoomRatio).isEqualTo(CameraInfo.INTRINSIC_ZOOM_RATIO_UNKNOWN)
    }

    @Test
    fun intrinsicZoomRatioIsUnknown_whenNoSensorPixelArraySizeInfo() {
        val cameraProperties =
            createCameraProperties(
                mapOf(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE to null)
            )
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraId = CameraId(defaultCameraId),
                cameraProperties = cameraProperties,
                cameraDevices =
                    FakeCameraDevices(
                        defaultCameraBackendId = CameraBackendId(defaultCameraId),
                        concurrentCameraBackendIds = emptySet(),
                        cameraMetadataMap =
                            mapOf(
                                CameraBackendId(defaultCameraId) to
                                    listOf(cameraProperties.metadata)
                            ),
                    ),
            )

        assertThat(cameraInfo.intrinsicZoomRatio).isEqualTo(CameraInfo.INTRINSIC_ZOOM_RATIO_UNKNOWN)
    }

    @Test
    fun intrinsicZoomRatioIsUnknown_whenNoSensorActiveArraySizeInfo() {
        val cameraProperties =
            createCameraProperties(
                mapOf(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE to null)
            )
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraId = CameraId(defaultCameraId),
                cameraProperties = cameraProperties,
                cameraDevices =
                    FakeCameraDevices(
                        defaultCameraBackendId = CameraBackendId(defaultCameraId),
                        concurrentCameraBackendIds = emptySet(),
                        cameraMetadataMap =
                            mapOf(
                                CameraBackendId(defaultCameraId) to
                                    listOf(cameraProperties.metadata)
                            ),
                    ),
            )

        assertThat(cameraInfo.intrinsicZoomRatio).isEqualTo(CameraInfo.INTRINSIC_ZOOM_RATIO_UNKNOWN)
    }

    @Test
    fun intrinsicZoomRatioIsUnknown_whenNoSensorPhysicalSizeInfo() {
        val cameraProperties =
            createCameraProperties(mapOf(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE to null))
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraId = CameraId(defaultCameraId),
                cameraProperties = cameraProperties,
                cameraDevices =
                    FakeCameraDevices(
                        defaultCameraBackendId = CameraBackendId(defaultCameraId),
                        concurrentCameraBackendIds = emptySet(),
                        cameraMetadataMap =
                            mapOf(
                                CameraBackendId(defaultCameraId) to
                                    listOf(cameraProperties.metadata)
                            ),
                    ),
            )

        assertThat(cameraInfo.intrinsicZoomRatio).isEqualTo(CameraInfo.INTRINSIC_ZOOM_RATIO_UNKNOWN)
    }

    @Test
    @Config(minSdk = 33)
    fun getSupportedExtensions_returnsCorrectValue() {
        val camera2Extensions =
            setOf(
                CameraExtensionCharacteristics.EXTENSION_AUTOMATIC,
                CameraExtensionCharacteristics.EXTENSION_BOKEH,
                CameraExtensionCharacteristics.EXTENSION_HDR,
                // CameraExtensionCharacteristics.EXTENSION_EYES_FREE_VIDEOGRAPHY (5) must be
                // ignored so it does not alias CameraExtensionMode.AUTO (5).
                5,
            )
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraProperties =
                    FakeCameraProperties(
                        FakeCameraMetadata.fromTemplate(
                            template = HighEndDeviceTemplate,
                            extensionMetadata =
                                camera2Extensions.associateWith {
                                    FakeCameraExtensionMetadata(
                                        camera = CameraId("0"),
                                        cameraExtension = it,
                                    )
                                },
                        )
                    )
            )

        assertThat(cameraInfo.supportedExtensions)
            .containsExactly(
                CameraExtensionMode.AUTO,
                CameraExtensionMode.BOKEH,
                CameraExtensionMode.HDR,
            )
    }

    @Test
    @Config(minSdk = 31, maxSdk = 32)
    fun extensions_preApi33_returnsUnsupported() {
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraProperties =
                    FakeCameraProperties(
                        FakeCameraMetadata.fromTemplate(
                            template = HighEndDeviceTemplate,
                            extensionMetadata =
                                mapOf(
                                    CameraExtensionCharacteristics.EXTENSION_BOKEH to
                                        FakeCameraExtensionMetadata(
                                            camera = CameraId("0"),
                                            cameraExtension =
                                                CameraExtensionCharacteristics.EXTENSION_BOKEH,
                                        )
                                ),
                        )
                    )
            )

        assertThat(cameraInfo.supportedExtensions).isEmpty()
        assertThat(cameraInfo.isExtensionSupported(CameraExtensionMode.BOKEH)).isFalse()
        assertThat(cameraInfo.getCameraExtensionCapabilities(CameraExtensionMode.BOKEH)).isNull()
    }

    @Test
    @Config(minSdk = 33)
    fun isExtensionSupported_noneMode_returnsFalseAndNullCapabilities() {
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraProperties =
                    FakeCameraProperties(
                        FakeCameraMetadata.fromTemplate(
                            template = HighEndDeviceTemplate,
                            extensionMetadata =
                                mapOf(
                                    CameraExtensionCharacteristics.EXTENSION_AUTOMATIC to
                                        FakeCameraExtensionMetadata(
                                            camera = CameraId("0"),
                                            cameraExtension =
                                                CameraExtensionCharacteristics.EXTENSION_AUTOMATIC,
                                        )
                                ),
                        )
                    )
            )

        assertThat(cameraInfo.isExtensionSupported(CameraExtensionMode.NONE)).isFalse()
        assertThat(cameraInfo.getCameraExtensionCapabilities(CameraExtensionMode.NONE)).isNull()
        assertThat(cameraInfo.isExtensionSupported(CameraExtensionMode.AUTO)).isTrue()
    }

    @Test
    @Config(minSdk = 33)
    fun isExtensionSupported_returnsCorrectValue() {
        val extensions = setOf(100)
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraProperties =
                    FakeCameraProperties(
                        FakeCameraMetadata.fromTemplate(
                            template = HighEndDeviceTemplate,
                            extensionMetadata =
                                extensions.associateWith {
                                    FakeCameraExtensionMetadata(
                                        camera = CameraId("0"),
                                        cameraExtension = it,
                                    )
                                },
                        )
                    )
            )

        assertThat(cameraInfo.isExtensionSupported(100)).isTrue()
        assertThat(cameraInfo.isExtensionSupported(101)).isFalse()
    }

    @Test
    @Config(minSdk = 33)
    fun isExtensionSupported_returnsTrueForHiddenMode() {
        val extensionMode = 100
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraProperties =
                    FakeCameraProperties(
                        object : CameraMetadata by FakeCameraMetadata() {
                            override val supportedExtensions: Set<Int>
                                get() = emptySet()

                            override fun isExtensionSupported(extension: Int): Boolean =
                                extension == extensionMode
                        }
                    )
            )

        assertThat(cameraInfo.isExtensionSupported(extensionMode)).isTrue()
        assertThat(cameraInfo.supportedExtensions).doesNotContain(extensionMode)
    }

    @Test
    @Config(minSdk = 33)
    fun getCameraExtensionCapabilities_returnsCorrectValue() {
        val extensions = setOf(CameraExtensionCharacteristics.EXTENSION_BOKEH)
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraProperties =
                    FakeCameraProperties(
                        FakeCameraMetadata.fromTemplate(
                            template = HighEndDeviceTemplate,
                            extensionMetadata =
                                extensions.associateWith {
                                    FakeCameraExtensionMetadata(
                                        camera = CameraId("0"),
                                        cameraExtension = it,
                                    )
                                },
                        )
                    )
            )

        assertThat(cameraInfo.getCameraExtensionCapabilities(CameraExtensionMode.BOKEH)).isNotNull()
        assertThat(cameraInfo.getCameraExtensionCapabilities(CameraExtensionMode.HDR)).isNull()
    }

    @Test
    fun canUnwrapAdapterCameraInfoAsCameraMetadata() {
        val fakeCameraConfig = FakeCameraConfig()
        val adapterCameraInfo = AdapterCameraInfo(cameraInfoAdapter, fakeCameraConfig)

        val cameraMetadata = adapterCameraInfo.unwrapAs(CameraMetadata::class.java)
        assertThat(cameraMetadata).isNotNull()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    fun returnLowLightBoostSupported_whenAeModeOnLowLightBoostBrightnessPriorityAvailable() {
        val cameraInfo: CameraInfo = createCameraInfoAdapter()

        assertThat(cameraInfo.isLowLightBoostSupported).isTrue()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    fun returnLowLightBoostSupported_whenAeModeOnLowLightBoostBrightnessPriorityUnavailable() {
        val cameraInfo: CameraInfo =
            createCameraInfoAdapter(
                cameraProperties =
                    createCameraProperties(
                        mapOf(
                            CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES to
                                intArrayOf(CONTROL_AE_MODE_OFF)
                        )
                    )
            )

        assertThat(cameraInfo.isLowLightBoostSupported).isFalse()
    }

    @Test
    fun resolveRepeatingStream_validatesAgainstAlreadyResolvedStreamSpecs() {
        val factory = FakeUseCaseConfigFactory()
        val previewConfig =
            FakeUseCaseConfig.Builder(
                    factory.getConfig(
                        CaptureType.PREVIEW,
                        ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    ),
                    CaptureType.PREVIEW,
                    ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                )
                .useCaseConfig
        val imageCaptureConfig =
            FakeUseCaseConfig.Builder(
                    factory.getConfig(
                        CaptureType.IMAGE_CAPTURE,
                        ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    ),
                    CaptureType.IMAGE_CAPTURE,
                    android.graphics.ImageFormat.JPEG,
                )
                .useCaseConfig
        val videoConfig =
            FakeUseCaseConfig.Builder(
                    factory.getConfig(
                        CaptureType.VIDEO_CAPTURE,
                        ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    ),
                    CaptureType.VIDEO_CAPTURE,
                    ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                )
                .useCaseConfig
        val unionInfo =
            CalculatedUseCaseInfo(
                emptyList(),
                emptyList(),
                emptyList(),
                emptyList(),
                emptyList(),
                null,
                null,
                emptyMap(),
                StreamSpecQueryResult(),
                null,
            )

        // 1. Preview (PRIV) + ImageCapture (JPEG): adding MeteringRepeating (PRIV <= 640x480) is
        // supported (PRIV + PRIV + JPEG).
        val supportedRepeating =
            cameraInfoAdapter.resolveRepeatingStream(
                unionInfo,
                listOf(
                    ResolvedStreamInfo(previewConfig, StreamSpec.builder(Size(1920, 1080)).build()),
                    ResolvedStreamInfo(
                        imageCaptureConfig,
                        StreamSpec.builder(Size(1920, 1080)).build(),
                    ),
                ),
            )
        assertThat(supportedRepeating).isNotNull()
        assertThat(supportedRepeating!!.useCaseConfig.captureType)
            .isEqualTo(CaptureType.METERING_REPEATING)
        assertThat(supportedRepeating.streamSpec.resolution).isEqualTo(Size(640, 480))

        // 2. Preview (PRIV) + VideoCapture (PRIV) + ImageCapture (JPEG): adding a 3rd PRIV stream
        // for MeteringRepeating is NOT supported in the surface combination table.
        val unsupportedRepeating =
            cameraInfoAdapter.resolveRepeatingStream(
                unionInfo,
                listOf(
                    ResolvedStreamInfo(previewConfig, StreamSpec.builder(Size(1920, 1080)).build()),
                    ResolvedStreamInfo(videoConfig, StreamSpec.builder(Size(1920, 1080)).build()),
                    ResolvedStreamInfo(
                        imageCaptureConfig,
                        StreamSpec.builder(Size(1920, 1080)).build(),
                    ),
                ),
            )
        assertThat(unsupportedRepeating).isNull()
    }

    @Test
    @Config(shadows = [TestShadowWindowManager::class])
    fun resolveRepeatingStream_selectsFpsCompatibleSizeStatelessly() {
        ShadowDisplayManager.changeDisplay(android.view.Display.DEFAULT_DISPLAY, "w1920dp-h1080dp")
        DisplayInfoManager.releaseInstance()
        val mockMap =
            FakeCameraInfoAdapterCreator.createMockStreamConfigurationMap(
                mapOf(
                    Size(1920, 1080) to 16_666_666L,
                    Size(1280, 720) to 16_666_666L,
                    Size(640, 480) to 33_333_332L,
                )
            )
        val cameraInfoAdapter =
            createCameraInfoAdapter(
                cameraProperties =
                    createCameraProperties(
                        mapOf(
                            CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP to mockMap,
                            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES to
                                intArrayOf(
                                    android.hardware.camera2.CameraMetadata
                                        .REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR
                                ),
                        )
                    )
            )
        val factory = FakeUseCaseConfigFactory()
        val videoConfig =
            FakeUseCaseConfig.Builder(
                    factory.getConfig(
                        CaptureType.VIDEO_CAPTURE,
                        ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                    ),
                    CaptureType.VIDEO_CAPTURE,
                    ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                )
                .useCaseConfig
        val unionInfo =
            CalculatedUseCaseInfo(
                emptyList(),
                emptyList(),
                emptyList(),
                emptyList(),
                emptyList(),
                null,
                null,
                emptyMap(),
                StreamSpecQueryResult(),
                null,
            )

        // 1. 60 FPS resolves MeteringRepeating to 1280x720 (640x480 max FPS is 30).
        val repeating60Fps =
            cameraInfoAdapter.resolveRepeatingStream(
                unionInfo,
                listOf(
                    ResolvedStreamInfo(
                        videoConfig,
                        StreamSpec.builder(Size(1920, 1080))
                            .setExpectedFrameRateRange(Range(60, 60))
                            .build(),
                    )
                ),
            )
        assertThat(repeating60Fps).isNotNull()
        assertThat(requireNotNull(repeating60Fps).streamSpec.resolution).isEqualTo(Size(1280, 720))

        // 2. Subsequent UNSPECIFIED query on the same CameraInfoAdapter returns 640x480 cleanly.
        val repeatingUnspecified =
            cameraInfoAdapter.resolveRepeatingStream(
                unionInfo,
                listOf(
                    ResolvedStreamInfo(videoConfig, StreamSpec.builder(Size(1920, 1080)).build())
                ),
            )
        assertThat(repeatingUnspecified).isNotNull()
        assertThat(requireNotNull(repeatingUnspecified).streamSpec.resolution)
            .isEqualTo(Size(640, 480))
    }

    @Config(minSdk = Build.VERSION_CODES.S)
    @Test
    fun returnUltraHighResolutionSensorSupported_whenCapabilityAndMaxResMapAvailable() {
        val maxResMap =
            StreamConfigurationMapBuilder.newBuilder()
                // 0x21 is HAL_PIXEL_FORMAT_BLOB, which maps to ImageFormat.JPEG in
                // StreamConfigurationMap.
                .apply { addOutputSize(/* format= */ 0x21, Size(8000, 6000)) }
                .build()
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraProperties =
                    createCameraProperties(
                        mapOf(
                            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES to
                                intArrayOf(
                                    CameraCharacteristics
                                        .REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR
                                ),
                            CameraCharacteristics
                                .SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION to maxResMap,
                        )
                    )
            )

        assertThat(cameraInfo.isUltraHighResolutionSensorSupported).isTrue()
    }

    @Config(minSdk = Build.VERSION_CODES.S)
    @Test
    fun returnUltraHighResolutionSensorUnsupported_whenMaximumResolutionMapMissing() {
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraProperties =
                    createCameraProperties(
                        mapOf(
                            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES to
                                intArrayOf(
                                    CameraCharacteristics
                                        .REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR
                                ),
                            CameraCharacteristics
                                .SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION to null,
                        )
                    )
            )

        assertThat(cameraInfo.isUltraHighResolutionSensorSupported).isFalse()
        assertThat(cameraInfo.getSupportedUltraHighResolutions(ImageFormat.JPEG)).isEmpty()
    }

    @Test
    fun returnUltraHighResolutionSensorUnsupported_whenCapabilityUnavailable() {
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraProperties =
                    createCameraProperties(
                        mapOf(
                            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES to
                                intArrayOf(
                                    CameraCharacteristics
                                        .REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE
                                )
                        )
                    )
            )

        assertThat(cameraInfo.isUltraHighResolutionSensorSupported).isFalse()
    }

    @Config(minSdk = Build.VERSION_CODES.S)
    @Test
    fun returnSupportedUltraHighResolutions_whenMaximumResolutionMapAvailable() {
        val ultraHighSize = Size(8000, 6000)
        val defaultSize = Size(4000, 3000)
        val defaultMap =
            StreamConfigurationMapBuilder.newBuilder()
                .apply { addOutputSize(/* format= */ 0x21, defaultSize) }
                .build()
        val maxResMap =
            StreamConfigurationMapBuilder.newBuilder()
                // 0x21 is HAL_PIXEL_FORMAT_BLOB, which maps to ImageFormat.JPEG in
                // StreamConfigurationMap.
                .apply {
                    addOutputSize(/* format= */ 0x21, ultraHighSize)
                    addOutputSize(/* format= */ 0x21, defaultSize)
                }
                .build()
        val characteristicsOverrides =
            mapOf(
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES to
                    intArrayOf(
                        CameraCharacteristics
                            .REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR
                    ),
                CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP to defaultMap,
                CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION to
                    maxResMap,
            )
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraProperties = createCameraProperties(characteristicsOverrides),
                streamConfigurationMap = defaultMap,
            )

        assertThat(cameraInfo.isUltraHighResolutionSensorSupported).isTrue()
        // Returns all sizes reported by SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION,
        // including sizes that also appear in the default map.
        val supportedUltraHighSizes = cameraInfo.getSupportedUltraHighResolutions(ImageFormat.JPEG)
        assertThat(supportedUltraHighSizes).containsExactly(ultraHighSize, defaultSize)
        assertThrows<UnsupportedOperationException> {
            (supportedUltraHighSizes as MutableList<Size>).add(Size(100, 100))
        }
    }

    @Config(minSdk = Build.VERSION_CODES.S)
    @Test
    fun returnSupportedUltraHighResolutions_preservesRawSizesLargerThanDefaultPixelArray() {
        val ultraHighRawSize = Size(8000, 6000)
        val maxResMap =
            StreamConfigurationMapBuilder.newBuilder()
                // 0x20 is HAL_PIXEL_FORMAT_RAW16, which maps to ImageFormat.RAW_SENSOR.
                .apply { addOutputSize(/* format= */ 0x20, ultraHighRawSize) }
                .build()
        val cameraInfo: CameraInfoInternal =
            createCameraInfoAdapter(
                cameraProperties =
                    createCameraProperties(
                        mapOf(
                            CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE to Size(4000, 3000),
                            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES to
                                intArrayOf(
                                    CameraCharacteristics
                                        .REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR,
                                    CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW,
                                ),
                            CameraCharacteristics
                                .SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION to maxResMap,
                        )
                    )
            )

        assertThat(cameraInfo.getSupportedUltraHighResolutions(ImageFormat.RAW_SENSOR))
            .containsExactly(ultraHighRawSize)
    }

    @Config(minSdk = Build.VERSION_CODES.S)
    @Test
    fun resolveRepeatingStream_withUltraHighResolutionImageCapture_returnsMeteringRepeating() {
        val ultraHighSize = Size(8000, 6000)
        val defaultMap =
            StreamConfigurationMapBuilder.newBuilder()
                .apply {
                    addOutputSize(Size(1920, 1080))
                    addOutputSize(Size(640, 480))
                    addOutputSize(/* format= */ 0x21, Size(4000, 3000))
                }
                .build()
        val maxResMap =
            StreamConfigurationMapBuilder.newBuilder()
                .apply { addOutputSize(/* format= */ 0x21, ultraHighSize) }
                .build()
        val uhrCameraInfoAdapter =
            createCameraInfoAdapter(
                cameraProperties =
                    createCameraProperties(
                        mapOf(
                            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES to
                                intArrayOf(
                                    CameraCharacteristics
                                        .REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR
                                ),
                            CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP to defaultMap,
                            CameraCharacteristics
                                .SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION to maxResMap,
                        )
                    )
            )
        val imageCaptureConfig =
            FakeUseCaseConfig.Builder(CaptureType.IMAGE_CAPTURE, ImageFormat.JPEG).useCaseConfig
        val unionInfo =
            CalculatedUseCaseInfo(
                emptyList(),
                emptyList(),
                emptyList(),
                emptyList(),
                emptyList(),
                null,
                null,
                emptyMap(),
                StreamSpecQueryResult(),
                null,
                CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA,
            )
        val maxResOptions =
            Camera2ImplConfig.Builder()
                .addSensorPixelModeUsed(
                    android.hardware.camera2.CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION
                )
                .build()

        val resolvedRepeating =
            uhrCameraInfoAdapter.resolveRepeatingStream(
                unionInfo,
                listOf(
                    ResolvedStreamInfo(
                        imageCaptureConfig,
                        StreamSpec.builder(ultraHighSize)
                            .setImplementationOptions(maxResOptions)
                            .build(),
                    )
                ),
            )

        assertThat(resolvedRepeating).isNotNull()
        assertThat(resolvedRepeating!!.useCaseConfig.captureType)
            .isEqualTo(CaptureType.METERING_REPEATING)
    }

    @Config(maxSdk = Build.VERSION_CODES.R)
    @Test
    fun returnSupportedUltraHighResolutions_preS_returnsEmpty() {
        val cameraInfo: CameraInfoInternal = createCameraInfoAdapter()
        assertThat(cameraInfo.isUltraHighResolutionSensorSupported).isFalse()
        assertThat(cameraInfo.getSupportedUltraHighResolutions(ImageFormat.JPEG)).isEmpty()
    }

    private fun createCameraProperties(
        characteristicsOverrides: Map<CameraCharacteristics.Key<*>, Any?>
    ) =
        FakeCameraProperties(
            FakeCameraMetadata.fromTemplate(characteristicsOverrides = characteristicsOverrides)
        )
}
