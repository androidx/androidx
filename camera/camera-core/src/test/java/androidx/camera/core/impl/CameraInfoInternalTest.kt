/*
 * Copyright 2021 The Android Open Source Project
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
package androidx.camera.core.impl

import android.graphics.ImageFormat.JPEG
import android.graphics.ImageFormat.RAW_SENSOR
import android.graphics.ImageFormat.YUV_420_888
import android.os.Build
import android.util.Log
import android.util.Range
import android.util.Size
import androidx.camera.core.CameraFilter
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraUseCaseAdapterProvider
import androidx.camera.core.CameraUseCaseAdapterProviderImpl
import androidx.camera.core.ColorSpace
import androidx.camera.core.CompositionSettings
import androidx.camera.core.DynamicRange
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.SessionConfig
import androidx.camera.core.UseCase
import androidx.camera.core.featuregroup.impl.ResolvedFeatureGroup
import androidx.camera.core.impl.ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE
import androidx.camera.core.impl.SessionConfig.SESSION_TYPE_HIGH_SPEED
import androidx.camera.core.impl.StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType
import androidx.camera.core.internal.CameraUseCaseAdapter
import androidx.camera.core.internal.StreamSpecQueryResult
import androidx.camera.core.internal.StreamSpecsCalculator
import androidx.camera.core.internal.StreamSpecsCalculatorImpl
import androidx.camera.testing.fakes.FakeCamera
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import androidx.camera.testing.impl.EncoderProfilesUtil.RESOLUTION_1080P
import androidx.camera.testing.impl.EncoderProfilesUtil.RESOLUTION_720P
import androidx.camera.testing.impl.FakeStreamSpecsCalculator
import androidx.camera.testing.impl.FrameRateUtil.FPS_120_120
import androidx.camera.testing.impl.FrameRateUtil.FPS_240_240
import androidx.camera.testing.impl.FrameRateUtil.FPS_30_120
import androidx.camera.testing.impl.FrameRateUtil.FPS_30_240
import androidx.camera.testing.impl.fakes.FakeCameraConfig
import androidx.camera.testing.impl.fakes.FakeCameraCoordinator
import androidx.camera.testing.impl.fakes.FakeCameraDeviceSurfaceManager
import androidx.camera.testing.impl.fakes.FakeCameraFactory
import androidx.camera.testing.impl.fakes.FakeUseCase
import androidx.camera.testing.impl.fakes.FakeUseCaseConfigFactory
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadows.ShadowLog

private const val CAMERA_ID = "2"

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
internal class CameraInfoInternalTest {

    @Test
    fun selector_findsMatchingCamera() {
        val cameraInfo = FakeCameraInfoInternal(CAMERA_ID)
        val cameras = createCamerasWithIds(arrayOf(1, CAMERA_ID.toInt(), 3, 4))
        val filteredCameras = cameraInfo.cameraSelector.filter(LinkedHashSet(cameras))

        assertThat(filteredCameras).hasSize(1)
        assertThat(filteredCameras.first().cameraInfoInternal.cameraId).isEqualTo(CAMERA_ID)
    }

    @Test(expected = IllegalStateException::class)
    fun selector_doesNotFindMatchingCamera() {
        val cameraInfo = FakeCameraInfoInternal(CAMERA_ID)
        val cameras = createCamerasWithIds(arrayOf(1, 3, 4))
        cameraInfo.cameraSelector.filter(LinkedHashSet(cameras))
    }

    @Test
    fun getSupportedFrameRateRanges_regularSession_returnAllFrameRateRanges() {
        val cameraInfo =
            FakeCameraInfoInternal().apply {
                setCameraUseCaseAdapterProvider(createFakeCameraUseCaseAdapterProvider())
            }
        val supportedFrameRateRanges =
            cameraInfo.getSupportedFrameRateRanges(
                SessionConfig(emptyList(), requireNonEmptyUseCases = false)
            )
        assertThat(supportedFrameRateRanges)
            .containsExactlyElementsIn(cameraInfo.supportedFrameRateRanges)
    }

    @Test
    fun getSupportedFrameRateRanges_highSpeedSession_filterFixedFrameRateRanges() {
        val cameraInfo =
            FakeCameraInfoInternal().apply {
                setCameraUseCaseAdapterProvider(createFakeCameraUseCaseAdapterProvider())
                setSupportedHighSpeedResolutions(FPS_30_120, listOf(RESOLUTION_720P))
                setSupportedHighSpeedResolutions(FPS_120_120, listOf(RESOLUTION_720P))
                setSupportedHighSpeedResolutions(FPS_30_240, listOf(RESOLUTION_720P))
                setSupportedHighSpeedResolutions(FPS_240_240, listOf(RESOLUTION_720P))
            }
        val supportedFrameRateRanges =
            cameraInfo.getSupportedFrameRateRanges(
                SessionConfig(
                    emptyList(),
                    sessionType = SESSION_TYPE_HIGH_SPEED,
                    requireNonEmptyUseCases = false,
                )
            )
        assertThat(supportedFrameRateRanges).containsExactly(FPS_120_120, FPS_240_240)
    }

    @Test
    fun getSupportedFrameRateRanges_highSpeedSession_respectsStreamSpecSupportedFrameRateRanges() {
        val streamSpecsCalculator =
            object : StreamSpecsCalculator {
                override fun calculateSuggestedStreamSpecs(
                    cameraMode: Int,
                    cameraInfoInternal: CameraInfoInternal,
                    newUseCases: List<UseCase>,
                    attachedUseCases: List<UseCase>,
                    cameraConfig: CameraConfig,
                    sessionType: Int,
                    targetFrameRate: Range<Int>,
                    isFeatureComboInvocation: Boolean,
                    findSupportedFrameRateRanges: Boolean,
                ): StreamSpecQueryResult {
                    return StreamSpecQueryResult(
                        supportedFrameRateRanges = setOf(FPS_30_240, FPS_240_240)
                    )
                }
            }
        val cameraInfo =
            FakeCameraInfoInternal().apply {
                setCameraUseCaseAdapterProvider(
                    createFakeCameraUseCaseAdapterProvider(streamSpecsCalculator)
                )
                setSupportedHighSpeedResolutions(FPS_30_120, listOf(RESOLUTION_720P))
                setSupportedHighSpeedResolutions(FPS_120_120, listOf(RESOLUTION_720P))
                setSupportedHighSpeedResolutions(
                    FPS_30_240,
                    listOf(RESOLUTION_720P, RESOLUTION_1080P),
                )
                setSupportedHighSpeedResolutions(
                    FPS_240_240,
                    listOf(RESOLUTION_720P, RESOLUTION_1080P),
                )
            }
        val supportedFrameRateRanges =
            cameraInfo.getSupportedFrameRateRanges(
                SessionConfig(
                    emptyList(),
                    sessionType = SESSION_TYPE_HIGH_SPEED,
                    requireNonEmptyUseCases = false,
                )
            )
        assertThat(supportedFrameRateRanges).containsExactly(FPS_240_240)
    }

    @Test
    fun getSupportedFrameRateRanges_ignoresSessionConfigFrameRateRange() {
        val capturedTargetFrameRates = mutableListOf<Range<Int>>()
        val streamSpecsCalculator =
            object : StreamSpecsCalculator {
                override fun calculateSuggestedStreamSpecs(
                    cameraMode: Int,
                    cameraInfoInternal: CameraInfoInternal,
                    newUseCases: List<UseCase>,
                    attachedUseCases: List<UseCase>,
                    cameraConfig: CameraConfig,
                    sessionType: Int,
                    targetFrameRate: Range<Int>,
                    isFeatureComboInvocation: Boolean,
                    findSupportedFrameRateRanges: Boolean,
                ): StreamSpecQueryResult {
                    capturedTargetFrameRates.add(targetFrameRate)
                    return StreamSpecQueryResult()
                }
            }
        val cameraInfo =
            FakeCameraInfoInternal().apply {
                setCameraUseCaseAdapterProvider(
                    createFakeCameraUseCaseAdapterProvider(streamSpecsCalculator)
                )
            }

        cameraInfo.getSupportedFrameRateRanges(
            SessionConfig(listOf(FakeUseCase()), frameRateRange = FPS_240_240)
        )

        assertThat(capturedTargetFrameRates).containsExactly(FRAME_RATE_RANGE_UNSPECIFIED)
    }

    @SdkSuppress(minSdkVersion = 33)
    @Test
    fun isSessionConfigSupported_withExtensionAdapterCameraInfo_rejectsHdrPreview() {
        val env = createSimulationEnvironment()
        val hdrPreview = Preview.Builder().setDynamicRange(DynamicRange.HLG_10_BIT).build()
        val hdrSessionConfig = SessionConfig(listOf(hdrPreview))
        val extensionCameraInfo =
            AdapterCameraInfo(
                env.cameraInfo,
                FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH),
            )

        assertThat(env.cameraInfo.isSessionConfigSupported(hdrSessionConfig)).isTrue()
        assertThat(extensionCameraInfo.isSessionConfigSupported(hdrSessionConfig)).isFalse()
    }

    @Test
    fun isSessionConfigSupported_withExtensionAdapterCameraInfo_rejectsRawImageCapture() {
        val env = createSimulationEnvironment()
        val rawImageCapture =
            ImageCapture.Builder().setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW).build()
        val rawSessionConfig = SessionConfig(listOf(rawImageCapture))
        val extensionCameraInfo =
            AdapterCameraInfo(
                env.cameraInfo,
                FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH),
            )

        assertThat(env.cameraInfo.isSessionConfigSupported(rawSessionConfig)).isTrue()
        assertThat(extensionCameraInfo.isSessionConfigSupported(rawSessionConfig)).isFalse()
    }

    @Test
    fun isSessionConfigSupported_withExtensionAdapterCameraInfo_rejectsUnsupportedImageAnalysis() {
        val env = createSimulationEnvironment()
        val analysisSessionConfig = SessionConfig(listOf(ImageAnalysis.Builder().build()))
        val extensionConfig = createAnalysisRejectingExtensionConfig(Identifier.create("ext_no_ia"))
        val extensionCameraInfo = AdapterCameraInfo(env.cameraInfo, extensionConfig)

        assertThat(env.cameraInfo.isSessionConfigSupported(analysisSessionConfig)).isTrue()
        assertThat(extensionCameraInfo.isSessionConfigSupported(analysisSessionConfig)).isFalse()
    }

    @Test
    fun isSessionConfigSupported_withExtensionAdapterCameraInfo_allowsSdrPreviewAndImageCapture() {
        val env = createSimulationEnvironment()
        val sessionConfig =
            SessionConfig(listOf(Preview.Builder().build(), ImageCapture.Builder().build()))
        val extensionCameraInfo =
            AdapterCameraInfo(
                env.cameraInfo,
                FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH),
            )

        assertThat(extensionCameraInfo.isSessionConfigSupported(sessionConfig)).isTrue()
    }

    @SdkSuppress(minSdkVersion = 33)
    @Test
    fun isSessionConfigSupported_baseCameraInfoWithExtensionCameraFilter_rejectsHdrPreview() {
        val env = createSimulationEnvironment()
        val filterId = Identifier.create("ext_filter")
        val extConfig =
            FakeCameraConfig(compatibilityId = filterId, extensionMode = CameraExtensionMode.BOKEH)
        val extFilter = createConfigProviderFilter(filterId) { extConfig }

        val hdrSessionConfig =
            SessionConfig(
                listOf(Preview.Builder().setDynamicRange(DynamicRange.HLG_10_BIT).build()),
                cameraFilter = extFilter,
            )
        val sdrSessionConfig =
            SessionConfig(listOf(Preview.Builder().build()), cameraFilter = extFilter)

        assertThat(env.cameraInfo.isSessionConfigSupported(hdrSessionConfig)).isFalse()
        assertThat(env.cameraInfo.isSessionConfigSupported(sdrSessionConfig)).isTrue()
    }

    @Test
    fun isSessionConfigSupported_conflictingExtensionAdapterAndFilter_returnsFalse() {
        val env = createSimulationEnvironment()
        val filterIdA = Identifier.create("ext_mode_a")
        val filterIdB = Identifier.create("ext_mode_b")
        val extConfigA =
            FakeCameraConfig(
                compatibilityId = filterIdA,
                extensionMode = CameraExtensionMode.BOKEH,
            )
        val extConfigB =
            FakeCameraConfig(
                compatibilityId = filterIdB,
                extensionMode = CameraExtensionMode.HDR,
            )
        val extCameraInfoA = AdapterCameraInfo(env.cameraInfo, extConfigA)

        val matchingConfig =
            SessionConfig(
                listOf(Preview.Builder().build()),
                cameraFilter = createConfigProviderFilter(filterIdA) { extConfigA },
            )
        val conflictingConfig =
            SessionConfig(
                listOf(Preview.Builder().build()),
                cameraFilter = createConfigProviderFilter(filterIdB) { extConfigB },
            )

        assertThat(extCameraInfoA.isSessionConfigSupported(matchingConfig)).isTrue()
        assertThat(extCameraInfoA.isSessionConfigSupported(conflictingConfig)).isFalse()
    }

    @Test
    fun isSessionConfigSupported_whenFilterConfigProviderThrowsNpe_returnsFalse() {
        val env = createSimulationEnvironment()
        val filterId = Identifier.create("throwing_ext_filter")
        val sessionConfig =
            SessionConfig(
                listOf(Preview.Builder().build()),
                cameraFilter =
                    createConfigProviderFilter(filterId) {
                        throw NullPointerException("Simulated capability fetch failure")
                    },
            )

        assertThat(env.cameraInfo.isSessionConfigSupported(sessionConfig)).isFalse()
    }

    @Test
    fun isSessionConfigSupported_doesNotMutateLiveCameraExtendedConfig() {
        val env = createSimulationEnvironment()
        val liveExtConfig = FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH)
        env.camera.setExtendedConfig(liveExtConfig)

        val sessionConfig = SessionConfig(listOf(Preview.Builder().build()))
        assertThat(env.cameraInfo.isSessionConfigSupported(sessionConfig)).isTrue()
        assertThat(env.camera.extendedConfig).isSameInstanceAs(liveExtConfig)

        val secondExtConfig = FakeCameraConfig(extensionMode = CameraExtensionMode.NIGHT)
        val secondExtCameraInfo = AdapterCameraInfo(env.cameraInfo, secondExtConfig)
        env.camera.setExtendedConfig(CameraConfigs.defaultConfig())
        assertThat(secondExtCameraInfo.isSessionConfigSupported(sessionConfig)).isTrue()
        assertThat(env.camera.extendedConfig).isSameInstanceAs(CameraConfigs.defaultConfig())
    }

    @Test
    fun getSupportedFrameRateRanges_withRejectingCameraFilter_returnsEmpty() {
        val cameraInfo =
            FakeCameraInfoInternal().apply {
                setCameraUseCaseAdapterProvider(createFakeCameraUseCaseAdapterProvider())
            }
        val sessionConfig =
            SessionConfig(listOf(FakeUseCase()), cameraFilter = createRejectingFilter())

        assertThat(cameraInfo.getSupportedFrameRateRanges(sessionConfig)).isEmpty()
    }

    @Test
    fun isResolvedFeatureGroupSupported_withRejectingCameraFilter_returnsFalse() {
        val cameraInfo =
            FakeCameraInfoInternal().apply {
                setCameraUseCaseAdapterProvider(createFakeCameraUseCaseAdapterProvider())
            }
        val sessionConfig =
            SessionConfig(listOf(FakeUseCase()), cameraFilter = createRejectingFilter())

        assertThat(
                cameraInfo.isResolvedFeatureGroupSupported(
                    ResolvedFeatureGroup(emptySet()),
                    sessionConfig,
                )
            )
            .isFalse()
    }

    @Test
    fun isResolvedFeatureGroupSupported_withExtensionAdapterCameraInfo_usesCameraConfig() {
        val env = createSimulationEnvironment()
        val analysisSessionConfig = SessionConfig(listOf(ImageAnalysis.Builder().build()))
        val extensionConfig = createAnalysisRejectingExtensionConfig(Identifier.create("ext_no_ia"))
        val extensionCameraInfo = AdapterCameraInfo(env.cameraInfo, extensionConfig)
        val emptyFeatureGroup = ResolvedFeatureGroup(emptySet())

        assertThat(
                env.cameraInfo.isResolvedFeatureGroupSupported(
                    emptyFeatureGroup,
                    analysisSessionConfig,
                )
            )
            .isTrue()
        assertThat(
                extensionCameraInfo.isResolvedFeatureGroupSupported(
                    emptyFeatureGroup,
                    analysisSessionConfig,
                )
            )
            .isFalse()
    }

    @Test
    fun isSessionConfigSupported_extensionNeedingPlaceholderPreview_offMainThread_succeeds() {
        val env = createSimulationEnvironment()
        val extCameraInfo = AdapterCameraInfo(env.cameraInfo, createCoexistingRuleExtensionConfig())
        val imageOnly = SessionConfig(listOf(ImageCapture.Builder().build()))
        val previewOnly = SessionConfig(listOf(Preview.Builder().build()))
        val executor = Executors.newSingleThreadExecutor()
        try {
            assertThat(
                    executor
                        .submit<Boolean> { extCameraInfo.isSessionConfigSupported(imageOnly) }
                        .get(5, TimeUnit.SECONDS)
                )
                .isTrue()
            assertThat(
                    executor
                        .submit<Set<Range<Int>>> {
                            extCameraInfo.getSupportedFrameRateRanges(imageOnly)
                        }
                        .get(5, TimeUnit.SECONDS)
                )
                .isNotEmpty()
            assertThat(
                    executor
                        .submit<Boolean> {
                            extCameraInfo.isResolvedFeatureGroupSupported(
                                ResolvedFeatureGroup(emptySet()),
                                imageOnly,
                            )
                        }
                        .get(5, TimeUnit.SECONDS)
                )
                .isTrue()
            assertThat(
                    executor
                        .submit<Boolean> { extCameraInfo.isSessionConfigSupported(previewOnly) }
                        .get(5, TimeUnit.SECONDS)
                )
                .isTrue()
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun isSessionConfigSupported_extensionFilterNeedingPlaceholderPreview_offMainThread_succeeds() {
        val env = createSimulationEnvironment()
        val filterId = Identifier.create("ext_coexisting_filter")
        val extConfig = createCoexistingRuleExtensionConfig(compatibilityId = filterId)
        val imageOnly =
            SessionConfig(
                listOf(ImageCapture.Builder().build()),
                cameraFilter = createConfigProviderFilter(filterId) { extConfig },
            )
        val executor = Executors.newSingleThreadExecutor()
        try {
            assertThat(
                    executor
                        .submit<Boolean> { env.cameraInfo.isSessionConfigSupported(imageOnly) }
                        .get(5, TimeUnit.SECONDS)
                )
                .isTrue()
            assertThat(
                    executor
                        .submit<Set<Range<Int>>> {
                            env.cameraInfo.getSupportedFrameRateRanges(imageOnly)
                        }
                        .get(5, TimeUnit.SECONDS)
                )
                .isNotEmpty()
        } finally {
            executor.shutdownNow()
        }
    }

    @Config(minSdk = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun getSupportedFrameRateRanges_withExtensionAdapterCameraInfo_rejectsHdrPreview() {
        val env = createSimulationEnvironment()
        val hdrPreview = Preview.Builder().setDynamicRange(DynamicRange.HLG_10_BIT).build()
        val hdrSessionConfig = SessionConfig(listOf(hdrPreview))
        val extensionCameraInfo =
            AdapterCameraInfo(
                env.cameraInfo,
                FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH),
            )

        assertThat(env.cameraInfo.getSupportedFrameRateRanges(hdrSessionConfig)).isNotEmpty()
        assertThat(extensionCameraInfo.getSupportedFrameRateRanges(hdrSessionConfig)).isEmpty()
    }

    @Test
    fun getSupportedFrameRateRanges_withExtensionCameraFilter_rejectsUnsupportedImageAnalysis() {
        val env = createSimulationEnvironment()
        val filterId = Identifier.create("ext_no_ia_fps")
        val extConfig = createAnalysisRejectingExtensionConfig(filterId)

        val analysisWithoutFilter = SessionConfig(listOf(ImageAnalysis.Builder().build()))
        val analysisWithFilter =
            SessionConfig(
                listOf(ImageAnalysis.Builder().build()),
                cameraFilter = createConfigProviderFilter(filterId) { extConfig },
            )

        assertThat(env.cameraInfo.getSupportedFrameRateRanges(analysisWithoutFilter)).isNotEmpty()
        assertThat(env.cameraInfo.getSupportedFrameRateRanges(analysisWithFilter)).isEmpty()
    }

    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Test
    fun isSessionConfigSupported_withExtensionAdapterCameraInfo_rejectsDisplayP3AndAllowsSrgb() {
        val env = createSimulationEnvironment()
        val extensionCameraInfo =
            AdapterCameraInfo(
                env.cameraInfo,
                FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH),
            )
        val displayP3Session =
            SessionConfig(listOf(Preview.Builder().build()), colorSpace = ColorSpace.DISPLAY_P3)
        val srgbSession =
            SessionConfig(listOf(Preview.Builder().build()), colorSpace = ColorSpace.SRGB)

        assertThat(env.cameraInfo.isSessionConfigSupported(displayP3Session)).isTrue()
        assertThat(extensionCameraInfo.isSessionConfigSupported(displayP3Session)).isFalse()
        assertThat(extensionCameraInfo.isSessionConfigSupported(srgbSession)).isTrue()
    }

    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Test
    fun isSessionConfigSupported_baseCameraInfoWithExtensionCameraFilter_rejectsDisplayP3AndAllowsSrgb() {
        val env = createSimulationEnvironment()
        val filterId = Identifier.create("ext_colorspace_filter")
        val extConfig =
            FakeCameraConfig(
                compatibilityId = filterId,
                extensionMode = CameraExtensionMode.BOKEH,
            )
        val extFilter = createConfigProviderFilter(filterId) { extConfig }

        val displayP3WithFilter =
            SessionConfig(
                listOf(Preview.Builder().build()),
                colorSpace = ColorSpace.DISPLAY_P3,
                cameraFilter = extFilter,
            )
        val srgbWithFilter =
            SessionConfig(
                listOf(Preview.Builder().build()),
                colorSpace = ColorSpace.SRGB,
                cameraFilter = extFilter,
            )

        assertThat(env.cameraInfo.isSessionConfigSupported(displayP3WithFilter)).isFalse()
        assertThat(env.cameraInfo.isSessionConfigSupported(srgbWithFilter)).isTrue()
    }

    @Test
    fun isSessionConfigSupported_uhrWithExtensionCameraInfo_returnsFalse() {
        val env = createSimulationEnvironment()
        env.cameraInfo.isUltraHighResolutionSensorSupported = true
        env.cameraInfo.setSupportedUltraHighResolutions(JPEG, listOf(Size(8000, 6000)))
        val uhrImageCapture =
            ImageCapture.Builder().setUltraHighResolutionSensorEnabled(true).build()
        val sessionConfig = SessionConfig(listOf(uhrImageCapture))

        val plainAdapterCameraInfo = AdapterCameraInfo(env.cameraInfo, FakeCameraConfig())
        val extensionAdapterCameraInfo =
            AdapterCameraInfo(
                env.cameraInfo,
                FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH),
            )

        assertThat(plainAdapterCameraInfo.isSessionConfigSupported(sessionConfig)).isTrue()
        assertThat(extensionAdapterCameraInfo.isSessionConfigSupported(sessionConfig)).isFalse()
        assertThat(extensionAdapterCameraInfo.getSupportedFrameRateRanges(sessionConfig)).isEmpty()
    }

    @Test
    fun isSessionConfigSupported_uhrWithExtendedCameraConfigFilter_returnsFalse() {
        val env = createSimulationEnvironment()
        env.cameraInfo.isUltraHighResolutionSensorSupported = true
        env.cameraInfo.setSupportedUltraHighResolutions(JPEG, listOf(Size(8000, 6000)))
        val uhrImageCapture =
            ImageCapture.Builder().setUltraHighResolutionSensorEnabled(true).build()
        val filterId = Identifier.create("test-extension-config")
        val extConfig =
            FakeCameraConfig(compatibilityId = filterId, extensionMode = CameraExtensionMode.BOKEH)
        val extensionFilter = createConfigProviderFilter(filterId) { extConfig }
        val plainFilter = CameraFilter { cameraInfos -> cameraInfos }

        val uhrWithExtensionFilter =
            SessionConfig(listOf(uhrImageCapture), cameraFilter = extensionFilter)
        val uhrWithPlainFilter = SessionConfig(listOf(uhrImageCapture), cameraFilter = plainFilter)

        assertThat(env.cameraInfo.isSessionConfigSupported(uhrWithExtensionFilter)).isFalse()
        assertThat(env.cameraInfo.getSupportedFrameRateRanges(uhrWithExtensionFilter)).isEmpty()
        assertThat(env.cameraInfo.isSessionConfigSupported(uhrWithPlainFilter)).isTrue()
    }

    @Test
    fun resolveRepeatingStream_usesCameraModeFromCalculatedUseCaseInfo() {
        var observedCameraMode: Int? = null
        val cameraInfo =
            object : CameraInfoInternal by FakeCameraInfoInternal(CAMERA_ID) {
                override fun isUseCaseCombinationSupported(
                    useCases: List<UseCase>,
                    cameraMode: Int,
                    isFeatureComboInvocation: Boolean,
                    cameraConfig: CameraConfig,
                ): Boolean {
                    observedCameraMode = cameraMode
                    return true
                }

                override fun resolveRepeatingStream(
                    unionInfo: androidx.camera.core.internal.CalculatedUseCaseInfo,
                    streams: List<ResolvedStreamInfo>,
                ): ResolvedStreamInfo? =
                    super<CameraInfoInternal>.resolveRepeatingStream(unionInfo, streams)
            }
        val imageCapture = ImageCapture.Builder().setUltraHighResolutionSensorEnabled(true).build()
        val unionInfo =
            androidx.camera.core.internal.CalculatedUseCaseInfo(
                appUseCases = listOf(imageCapture),
                cameraUseCases = listOf(imageCapture),
                cameraUseCasesToAttach = listOf(imageCapture),
                cameraUseCasesToKeep = emptyList(),
                cameraUseCasesToDetach = emptyList(),
                streamSharing = null,
                placeholderForExtensions = null,
                useCaseConfigs = emptyMap(),
                primaryStreamSpecResult = StreamSpecQueryResult(),
                secondaryStreamSpecResult = null,
                cameraMode = CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA,
            )

        assertThat(cameraInfo.resolveRepeatingStream(unionInfo, emptyList())).isNotNull()
        assertThat(observedCameraMode).isEqualTo(CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA)
    }

    @Test
    fun isSessionConfigSupported_whenUnsupported_doesNotLogThrowable() {
        val env = createSimulationEnvironment()
        val analysisSessionConfig = SessionConfig(listOf(ImageAnalysis.Builder().build()))
        val extensionConfig = createAnalysisRejectingExtensionConfig(Identifier.create("ext_no_ia"))
        val extensionCameraInfo = AdapterCameraInfo(env.cameraInfo, extensionConfig)

        ShadowLog.clear()
        ShadowLog.setLoggable("CameraInfoInternal", Log.DEBUG)

        assertThat(extensionCameraInfo.isSessionConfigSupported(analysisSessionConfig)).isFalse()

        val logs = ShadowLog.getLogsForTag("CameraInfoInternal")
        assertThat(logs).isNotEmpty()
        assertThat(
                logs.any {
                    it.type == Log.DEBUG &&
                        it.msg.contains("CameraInfoInternal.isSessionConfigSupported failed") &&
                        it.msg.contains("ImageAnalysis is not supported with Extensions.")
                }
            )
            .isTrue()
        assertThat(logs.all { it.throwable == null }).isTrue()
    }

    @Test
    fun isResolvedFeatureGroupSupported_whenUnsupported_doesNotLogThrowable() {
        val env = createSimulationEnvironment()
        val analysisSessionConfig = SessionConfig(listOf(ImageAnalysis.Builder().build()))
        val extensionConfig = createAnalysisRejectingExtensionConfig(Identifier.create("ext_no_ia"))
        val extensionCameraInfo = AdapterCameraInfo(env.cameraInfo, extensionConfig)

        ShadowLog.clear()
        ShadowLog.setLoggable("CameraInfoInternal", Log.DEBUG)

        assertThat(
                extensionCameraInfo.isResolvedFeatureGroupSupported(
                    ResolvedFeatureGroup(emptySet()),
                    analysisSessionConfig,
                )
            )
            .isFalse()

        val logs = ShadowLog.getLogsForTag("CameraInfoInternal")
        assertThat(logs).isNotEmpty()
        assertThat(
                logs.any {
                    it.type == Log.DEBUG &&
                        it.msg.contains(
                            "CameraInfoInternal.isResolvedFeatureGroupSupported failed"
                        ) &&
                        it.msg.contains("ImageAnalysis is not supported with Extensions.")
                }
            )
            .isTrue()
        assertThat(logs.all { it.throwable == null }).isTrue()
    }

    private class SimulationEnvironment(
        val camera: FakeCamera,
        val cameraInfo: FakeCameraInfoInternal,
    )

    private fun createSimulationEnvironment(): SimulationEnvironment {
        val sizes = listOf(Size(1920, 1080), Size(640, 480))
        val useCaseConfigFactory = FakeUseCaseConfigFactory()
        val surfaceManager =
            FakeCameraDeviceSurfaceManager().apply {
                addValidSurfaceCombo(listOf(RAW_SENSOR))
                addValidSurfaceCombo(listOf(INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE, RAW_SENSOR))
            }
        val streamSpecsCalculator = StreamSpecsCalculatorImpl(useCaseConfigFactory, surfaceManager)
        val cameraInfo =
            FakeCameraInfoInternal("0", streamSpecsCalculator).apply {
                setSupportedResolutions(INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE, sizes)
                setSupportedResolutions(JPEG, sizes)
                setSupportedResolutions(YUV_420_888, sizes)
                setSupportedResolutions(RAW_SENSOR, sizes)
                setSupportedDynamicRanges(setOf(DynamicRange.SDR, DynamicRange.HLG_10_BIT))
            }
        val camera = FakeCamera("0", /* cameraControl= */ null, cameraInfo)
        val cameraFactory = FakeCameraFactory().apply { insertDefaultBackCamera("0") { camera } }
        val cameraRepository = CameraRepository().apply { init(cameraFactory) }
        val provider =
            CameraUseCaseAdapterProviderImpl(
                cameraRepository,
                FakeCameraCoordinator(),
                useCaseConfigFactory,
                streamSpecsCalculator,
            )
        cameraInfo.setCameraUseCaseAdapterProvider(provider)
        return SimulationEnvironment(camera, cameraInfo)
    }

    private fun createConfigProviderFilter(
        identifier: Identifier,
        configProvider: (CameraInfo) -> CameraConfig?,
    ): CameraConfigProviderFilter =
        object : CameraConfigProviderFilter {
            override fun getIdentifier(): Identifier = identifier

            override fun filter(cameraInfos: List<CameraInfo>): List<CameraInfo> =
                ArrayList(cameraInfos)

            override fun getCameraConfig(cameraInfo: CameraInfo): CameraConfig? =
                configProvider(cameraInfo)
        }

    private fun createAnalysisRejectingExtensionConfig(identifier: Identifier): CameraConfig {
        val factory = UseCaseConfigFactory { captureType, _ ->
            if (captureType == CaptureType.IMAGE_ANALYSIS) {
                throw IllegalArgumentException("ImageAnalysis is not supported with Extensions.")
            }
            null
        }
        return object : CameraConfig {
            override fun getUseCaseConfigFactory(): UseCaseConfigFactory = factory

            override fun getCompatibilityId(): Identifier = identifier

            override fun getConfig(): androidx.camera.core.impl.Config = OptionsBundle.emptyBundle()

            override fun getExtensionMode(): Int = CameraExtensionMode.BOKEH
        }
    }

    private fun createCoexistingRuleExtensionConfig(
        extensionMode: Int = CameraExtensionMode.BOKEH,
        compatibilityId: Identifier = Identifier.create("ext_coexisting"),
    ): CameraConfig {
        val factory = UseCaseConfigFactory { _, _ -> null }
        return object : CameraConfig {
            override fun getUseCaseConfigFactory(): UseCaseConfigFactory = factory

            override fun getCompatibilityId(): Identifier = compatibilityId

            override fun getConfig(): androidx.camera.core.impl.Config = OptionsBundle.emptyBundle()

            override fun getUseCaseCombinationRequiredRule(): Int =
                CameraConfig.REQUIRED_RULE_COEXISTING_PREVIEW_AND_IMAGE_CAPTURE

            override fun getExtensionMode(): Int = extensionMode
        }
    }

    private fun createRejectingFilter(): CameraFilter {
        return object : CameraFilter {
            override fun filter(cameraInfos: List<CameraInfo>): List<CameraInfo> = emptyList()
        }
    }

    private fun createCamerasWithIds(ids: Array<Int>): List<CameraInternal> {
        return ids.map { FakeCamera(it.toString()) }
    }

    private fun createFakeCameraUseCaseAdapterProvider(
        streamSpecsCalculator: StreamSpecsCalculator = FakeStreamSpecsCalculator(),
        cameraInfo: FakeCameraInfoInternal = FakeCameraInfoInternal(),
    ): CameraUseCaseAdapterProvider {
        val cameraUseCaseAdapter =
            CameraUseCaseAdapter(
                FakeCamera(cameraInfo.cameraId, null, cameraInfo),
                FakeCameraCoordinator(),
                streamSpecsCalculator,
                FakeUseCaseConfigFactory(),
            )
        return object : CameraUseCaseAdapterProvider {
            @Throws(IllegalArgumentException::class)
            override fun provide(cameraId: String): CameraUseCaseAdapter {
                return cameraUseCaseAdapter
            }

            override fun provide(
                camera: CameraInternal,
                secondaryCamera: CameraInternal?,
                adapterCameraInfo: AdapterCameraInfo,
                secondaryAdapterCameraInfo: AdapterCameraInfo?,
                compositionSettings: CompositionSettings,
                secondaryCompositionSettings: CompositionSettings,
            ): CameraUseCaseAdapter {
                return cameraUseCaseAdapter
            }
        }
    }
}
