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

package androidx.camera.camera2.impl

import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.DynamicRangeProfiles
import android.os.Build
import android.util.Range
import android.view.Surface
import androidx.annotation.RequiresApi
import androidx.camera.camera2.adapter.RobolectricCameraPipeTestRunner
import androidx.camera.camera2.adapter.SurfaceConfigOptions
import androidx.camera.camera2.adapter.ZslControlNoOpImpl
import androidx.camera.camera2.compat.workaround.NoOpTemplateParamsOverride
import androidx.camera.camera2.compat.workaround.TemplateParamsOverride
import androidx.camera.camera2.config.CameraConfig
import androidx.camera.camera2.interop.setCamera2CaptureRequestConfigurator
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraMetadata as PipeCameraMetadata
import androidx.camera.camera2.pipe.OutputStream
import androidx.camera.camera2.pipe.RequestTemplate
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.testing.FakeCameraInfoAdapterCreator.createCameraQuirks
import androidx.camera.common.CameraId
import androidx.camera.core.CameraXConfig
import androidx.camera.core.DynamicRange
import androidx.camera.core.ImageCapture
import androidx.camera.core.MirrorMode
import androidx.camera.core.impl.Config as CameraXImplConfig
import androidx.camera.core.impl.DeferrableSurface
import androidx.camera.core.impl.ImageFormatConstants
import androidx.camera.core.impl.MutableOptionsBundle
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType
import androidx.camera.core.impl.stabilization.StabilizationMode
import androidx.camera.core.impl.utils.futures.Futures
import androidx.camera.core.internal.utils.SizeUtil
import androidx.camera.testing.impl.fakes.FakeUseCaseConfig
import androidx.camera.testing.impl.fakes.FakeUseCaseConfigFactory
import com.google.common.truth.Truth.assertThat
import com.google.common.util.concurrent.ListenableFuture
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricCameraPipeTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class CameraGraphConfigProviderTest {
    private val cameraMetadata =
        FakeCameraMetadata.fromTemplate(
            template = HighEndDeviceTemplate,
            characteristicsOverrides =
                buildMap {
                    if (Build.VERSION.SDK_INT >= 33) {
                        put(
                            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES,
                            intArrayOf(
                                CameraCharacteristics
                                    .REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE,
                                CameraCharacteristics
                                    .REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT,
                            ),
                        )
                        put(
                            CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES,
                            DynamicRangeProfiles(
                                longArrayOf(
                                    DynamicRangeProfiles.HLG10,
                                    DynamicRangeProfiles.HLG10,
                                    0L,
                                )
                            ),
                        )
                    }
                },
        )

    private val configProvider =
        CameraGraphConfigProvider(
            callbackMap = CameraCallbackMap(),
            requestListener = ComboRequestListener(),
            cameraConfig = CameraConfig(cameraMetadata.camera),
            cameraQuirks = createCameraQuirks(cameraMetadata),
            zslControl = ZslControlNoOpImpl(),
            templateParamsOverride = NoOpTemplateParamsOverride,
            cameraMetadata = cameraMetadata,
        )

    private val createdSurfaces = mutableListOf<DeferrableSurface>()

    @After
    fun tearDown() {
        createdSurfaces.forEach { it.close() }
    }

    @Test
    fun create_normalizesNonTenBitSurfaceFormatsToStandardDynamicRangeProfile() {
        val hlg10Formats =
            listOf(
                ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                ImageFormat.UNKNOWN,
                ImageFormat.YCBCR_P010,
            )
        val sdrFormats =
            listOf(
                ImageFormat.JPEG_R,
                ImageFormat.JPEG,
                ImageFormat.YUV_420_888,
                ImageFormat.RAW_SENSOR,
            )
        val useCaseConfig =
            FakeUseCaseConfig.Builder(
                    FakeUseCaseConfigFactory()
                        .getConfig(
                            CaptureType.IMAGE_CAPTURE,
                            ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                        ),
                    CaptureType.IMAGE_CAPTURE,
                    ImageFormat.JPEG_R,
                )
                .useCaseConfig

        val sessionBuilder =
            SessionConfig.Builder.createFrom(useCaseConfig, SizeUtil.RESOLUTION_1440P_16_9)
        (hlg10Formats + sdrFormats).forEach { format ->
            val surface = createSurface(format)
            sessionBuilder.addSurface(surface, DynamicRange.HLG_10_BIT)
        }

        val graphConfigBundle =
            configProvider.create(
                operatingMode = CameraGraph.OperatingMode.NORMAL,
                sessionConfig = sessionBuilder.build(),
                setOutputType = true,
            )

        val expectedHlg10 =
            if (Build.VERSION.SDK_INT >= 33) OutputStream.DynamicRangeProfile.HLG10 else null
        val expectedStandard =
            if (Build.VERSION.SDK_INT >= 33) OutputStream.DynamicRangeProfile.STANDARD else null
        val actualByFormat =
            graphConfigBundle.graphConfig.streams.map {
                val output = it.outputs.single()
                output.format to output.dynamicRangeProfile
            }
        assertThat(actualByFormat)
            .containsExactly(
                StreamFormat.PRIVATE to expectedHlg10,
                StreamFormat(ImageFormat.UNKNOWN) to expectedHlg10,
                StreamFormat(ImageFormat.YCBCR_P010) to expectedHlg10,
                StreamFormat.JPEG_R to expectedStandard,
                StreamFormat.JPEG to expectedStandard,
                StreamFormat.YUV_420_888 to expectedStandard,
                StreamFormat.RAW_SENSOR to expectedStandard,
            )
    }

    @Test
    fun create_customDynamicRangeProfileOverride_preservedOverFormatNormalization() {
        val surface = createSurface(ImageFormat.JPEG_R)
        val useCaseConfig =
            FakeUseCaseConfig.Builder(
                    FakeUseCaseConfigFactory()
                        .getConfig(
                            CaptureType.IMAGE_CAPTURE,
                            ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                        ),
                    CaptureType.IMAGE_CAPTURE,
                    ImageFormat.JPEG_R,
                )
                .useCaseConfig
        val sessionConfig =
            SessionConfig.Builder.createFrom(useCaseConfig, SizeUtil.RESOLUTION_1440P_16_9)
                .addSurface(surface, DynamicRange.HLG_10_BIT)
                .build()

        val graphConfigBundle =
            configProvider.create(
                operatingMode = CameraGraph.OperatingMode.NORMAL,
                sessionConfig = sessionConfig,
                setOutputType = true,
                surfaceConfigOptionsMap =
                    mapOf(
                        surface to
                            SurfaceConfigOptions(dynamicRangeProfile = DynamicRangeProfiles.HLG10)
                    ),
            )

        val output = graphConfigBundle.graphConfig.streams.single().outputs.single()
        assertThat(output.format).isEqualTo(StreamFormat.JPEG_R)
        assertThat(output.dynamicRangeProfile)
            .isEqualTo(OutputStream.DynamicRangeProfile(DynamicRangeProfiles.HLG10))
    }

    @Test
    @Config(minSdk = 33)
    fun create_physicalCameraStreamUseCase_allSupported_setsUseCasesAndDeduplicatesLookup() {
        val previewUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong()
        val defaultUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong()
        val queries = mutableMapOf<CameraId, Int>()
        val metadata =
            createLogicalMetadata(
                physicalUseCases = mapOf("5" to longArrayOf(defaultUseCase, previewUseCase)),
                onPhysicalQuery = { id -> queries[id] = (queries[id] ?: 0) + 1 },
            )
        val provider = createProvider(metadata)
        val logicalSurface = createSurface(ImageFormat.PRIVATE)
        val logicalIdSurface = createSurface(ImageFormat.PRIVATE)
        val physicalSurface1 = createSurface(ImageFormat.PRIVATE)
        val physicalSurface2 = createSurface(ImageFormat.PRIVATE)
        val sessionConfig =
            SessionConfig.Builder()
                .addSurface(logicalSurface)
                .addSurface(logicalIdSurface, DynamicRange.SDR, "1", MirrorMode.MIRROR_MODE_OFF)
                .addSurface(physicalSurface1, DynamicRange.SDR, "5", MirrorMode.MIRROR_MODE_OFF)
                .addSurface(physicalSurface2, DynamicRange.SDR, "5", MirrorMode.MIRROR_MODE_OFF)
                .build()

        val bundle =
            provider.create(
                operatingMode = CameraGraph.OperatingMode.NORMAL,
                sessionConfig = sessionConfig,
                setOutputType = true,
                surfaceConfigOptionsMap =
                    listOf(logicalSurface, logicalIdSurface, physicalSurface1, physicalSurface2)
                        .associateWith { SurfaceConfigOptions(streamUseCase = previewUseCase) },
            )

        assertThat(bundle.graphConfig.streams.map { it.outputs.single().streamUseCase })
            .containsExactly(
                OutputStream.StreamUseCase(previewUseCase),
                OutputStream.StreamUseCase(previewUseCase),
                OutputStream.StreamUseCase(previewUseCase),
                OutputStream.StreamUseCase(previewUseCase),
            )
        assertThat(queries).containsExactly(CameraId.fromCamera2Id("5"), 1)
    }

    @Test
    @Config(minSdk = 33)
    fun create_physicalCameraStreamUseCase_mixedUnsupported_fallsBackAllToNull() {
        val previewUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong()
        val defaultUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong()
        val provider =
            createProvider(
                createLogicalMetadata(
                    physicalUseCases =
                        mapOf("4" to null, "5" to longArrayOf(defaultUseCase, previewUseCase))
                )
            )
        val logicalSurface = createSurface(ImageFormat.PRIVATE)
        val unsupportedPhysicalSurface = createSurface(ImageFormat.PRIVATE)
        val supportedPhysicalSurface = createSurface(ImageFormat.PRIVATE)
        val sessionConfig =
            SessionConfig.Builder()
                .addSurface(logicalSurface)
                .addSurface(
                    unsupportedPhysicalSurface,
                    DynamicRange.SDR,
                    "4",
                    MirrorMode.MIRROR_MODE_OFF,
                )
                .addSurface(
                    supportedPhysicalSurface,
                    DynamicRange.SDR,
                    "5",
                    MirrorMode.MIRROR_MODE_OFF,
                )
                .build()

        val bundle =
            provider.create(
                operatingMode = CameraGraph.OperatingMode.NORMAL,
                sessionConfig = sessionConfig,
                setOutputType = true,
                surfaceConfigOptionsMap =
                    listOf(logicalSurface, unsupportedPhysicalSurface, supportedPhysicalSurface)
                        .associateWith { SurfaceConfigOptions(streamUseCase = previewUseCase) },
            )

        assertThat(bundle.graphConfig.streams.map { it.outputs.single().streamUseCase })
            .containsExactly(null, null, null)
    }

    @Test
    @Config(minSdk = 33)
    fun create_mixedDefaultAndPreviewStreamUseCase_fallsBackAllToNullWithoutPhysicalQuery() {
        val previewUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong()
        val defaultUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong()
        val queries = mutableListOf<CameraId>()
        val provider =
            createProvider(
                createLogicalMetadata(
                    physicalUseCases = mapOf("5" to longArrayOf(defaultUseCase, previewUseCase)),
                    onPhysicalQuery = { queries.add(it) },
                )
            )
        val defaultSurface = createSurface(ImageFormat.PRIVATE)
        val previewSurface = createSurface(ImageFormat.PRIVATE)
        val sessionConfig =
            SessionConfig.Builder()
                .addSurface(defaultSurface)
                .addSurface(previewSurface, DynamicRange.SDR, "5", MirrorMode.MIRROR_MODE_OFF)
                .build()

        val bundle =
            provider.create(
                operatingMode = CameraGraph.OperatingMode.NORMAL,
                sessionConfig = sessionConfig,
                setOutputType = true,
                surfaceConfigOptionsMap =
                    mapOf(
                        defaultSurface to SurfaceConfigOptions(streamUseCase = defaultUseCase),
                        previewSurface to SurfaceConfigOptions(streamUseCase = previewUseCase),
                    ),
            )

        assertThat(bundle.graphConfig.streams.map { it.outputs.single().streamUseCase })
            .containsExactly(null, null)
        assertThat(queries).isEmpty()
    }

    @Test
    @Config(minSdk = 33)
    fun create_mixedPreviewAndNullStreamUseCase_fallsBackAllToNull() {
        val previewUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong()
        val defaultUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong()
        val provider =
            createProvider(
                createLogicalMetadata(
                    physicalUseCases = mapOf("5" to longArrayOf(defaultUseCase, previewUseCase))
                )
            )
        val previewSurface = createSurface(ImageFormat.PRIVATE)
        val unsetSurface = createSurface(ImageFormat.PRIVATE)
        val sessionConfig =
            SessionConfig.Builder()
                .addSurface(previewSurface, DynamicRange.SDR, "5", MirrorMode.MIRROR_MODE_OFF)
                .addSurface(unsetSurface)
                .build()

        val bundle =
            provider.create(
                operatingMode = CameraGraph.OperatingMode.NORMAL,
                sessionConfig = sessionConfig,
                setOutputType = true,
                surfaceConfigOptionsMap =
                    mapOf(previewSurface to SurfaceConfigOptions(streamUseCase = previewUseCase)),
            )

        assertThat(bundle.graphConfig.streams.map { it.outputs.single().streamUseCase })
            .containsExactly(null, null)
    }

    @Test
    @Config(minSdk = 33)
    fun create_physicalCameraStreamUseCase_emptySupportedArray_fallsBackToNull() {
        val previewUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong()
        val provider =
            createProvider(createLogicalMetadata(physicalUseCases = mapOf("4" to longArrayOf())))
        val surface = createSurface(ImageFormat.PRIVATE)
        val sessionConfig =
            SessionConfig.Builder()
                .addSurface(surface, DynamicRange.SDR, "4", MirrorMode.MIRROR_MODE_OFF)
                .build()

        val bundle =
            provider.create(
                operatingMode = CameraGraph.OperatingMode.NORMAL,
                sessionConfig = sessionConfig,
                setOutputType = true,
                surfaceConfigOptionsMap =
                    mapOf(surface to SurfaceConfigOptions(streamUseCase = previewUseCase)),
            )

        assertThat(bundle.graphConfig.streams.single().outputs.single().streamUseCase).isNull()
    }

    @Test
    @Config(minSdk = 33)
    fun create_physicalCameraStreamUseCase_unknownPhysicalId_fallsBackToNull() {
        val previewUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong()
        val defaultUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong()
        val provider =
            createProvider(
                createLogicalMetadata(
                    physicalUseCases = mapOf("5" to longArrayOf(defaultUseCase, previewUseCase))
                )
            )
        val surface = createSurface(ImageFormat.PRIVATE)
        val sessionConfig =
            SessionConfig.Builder()
                .addSurface(surface, DynamicRange.SDR, "9", MirrorMode.MIRROR_MODE_OFF)
                .build()

        val bundle =
            provider.create(
                operatingMode = CameraGraph.OperatingMode.NORMAL,
                sessionConfig = sessionConfig,
                setOutputType = true,
                surfaceConfigOptionsMap =
                    mapOf(surface to SurfaceConfigOptions(streamUseCase = previewUseCase)),
            )

        assertThat(bundle.graphConfig.streams.single().outputs.single().streamUseCase).isNull()
    }

    @Test
    @Config(minSdk = 33)
    fun create_physicalCameraStreamUseCase_sessionPhysicalCameraId_checksSessionTarget() {
        val previewUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong()
        val provider = createProvider(createLogicalMetadata(physicalUseCases = mapOf("4" to null)))
        val surface = createSurface(ImageFormat.PRIVATE)
        val options =
            MutableOptionsBundle.create().apply {
                insertOption(Camera2ImplConfig.SESSION_PHYSICAL_CAMERA_ID_OPTION, "4")
            }
        val sessionConfig =
            SessionConfig.Builder()
                .addSurface(surface)
                .addImplementationOptions(Camera2ImplConfig(options))
                .build()

        val bundle =
            provider.create(
                operatingMode = CameraGraph.OperatingMode.NORMAL,
                sessionConfig = sessionConfig,
                setOutputType = true,
                surfaceConfigOptionsMap =
                    mapOf(surface to SurfaceConfigOptions(streamUseCase = previewUseCase)),
            )

        assertThat(bundle.graphConfig.streams.single().outputs.single().streamUseCase).isNull()
    }

    @Test
    @Config(minSdk = 33)
    fun create_physicalCameraStreamUseCase_metadataLookupThrows_fallsBackToNull() {
        val previewUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong()
        val defaultUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong()
        val provider =
            createProvider(
                createLogicalMetadata(
                    physicalUseCases = mapOf("4" to longArrayOf(defaultUseCase, previewUseCase)),
                    onPhysicalQuery = { throw IllegalStateException("Redacted metadata") },
                )
            )
        val surface = createSurface(ImageFormat.PRIVATE)
        val sessionConfig =
            SessionConfig.Builder()
                .addSurface(surface, DynamicRange.SDR, "4", MirrorMode.MIRROR_MODE_OFF)
                .build()

        val bundle =
            provider.create(
                operatingMode = CameraGraph.OperatingMode.NORMAL,
                sessionConfig = sessionConfig,
                setOutputType = true,
                surfaceConfigOptionsMap =
                    mapOf(surface to SurfaceConfigOptions(streamUseCase = previewUseCase)),
            )

        assertThat(bundle.graphConfig.streams.single().outputs.single().streamUseCase).isNull()
    }

    @RequiresApi(33)
    private fun createLogicalMetadata(
        physicalUseCases: Map<String, LongArray?>,
        onPhysicalQuery: (CameraId) -> Unit = {},
    ): PipeCameraMetadata {
        val previewUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong()
        val defaultUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong()
        val physicalMap =
            physicalUseCases
                .map { (id, useCases) ->
                    val cameraId = CameraId.fromCamera2Id(id)
                    cameraId to
                        FakeCameraMetadata.fromTemplate(
                            template = HighEndDeviceTemplate,
                            cameraId = cameraId,
                            characteristicsOverrides =
                                mapOf(
                                    CameraCharacteristics.SCALER_AVAILABLE_STREAM_USE_CASES to
                                        useCases
                                ),
                        )
                }
                .toMap()
        val base =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                cameraId = CameraId.fromCamera2Id("1"),
                characteristicsOverrides =
                    mapOf(
                        CameraCharacteristics.SCALER_AVAILABLE_STREAM_USE_CASES to
                            longArrayOf(defaultUseCase, previewUseCase)
                    ),
                physicalMetadata = physicalMap,
            )
        return object : PipeCameraMetadata by base {
            override fun awaitPhysicalMetadata(cameraId: CameraId): PipeCameraMetadata {
                onPhysicalQuery(cameraId)
                return base.awaitPhysicalMetadata(cameraId)
            }
        }
    }

    private fun createProvider(metadata: PipeCameraMetadata): CameraGraphConfigProvider =
        CameraGraphConfigProvider(
            callbackMap = CameraCallbackMap(),
            requestListener = ComboRequestListener(),
            cameraConfig = CameraConfig(metadata.camera),
            cameraQuirks = createCameraQuirks(metadata),
            zslControl = ZslControlNoOpImpl(),
            templateParamsOverride = NoOpTemplateParamsOverride,
            cameraMetadata = metadata,
        )

    @Test
    fun create_noStreamUseCase_doesNotQueryPhysicalMetadata() {
        val physicalId = CameraId.fromCamera2Id("4")
        val baseMetadata =
            FakeCameraMetadata.fromTemplate(
                template = HighEndDeviceTemplate,
                cameraId = CameraId.fromCamera2Id("1"),
                physicalMetadata =
                    mapOf(
                        physicalId to
                            FakeCameraMetadata.fromTemplate(
                                template = HighEndDeviceTemplate,
                                cameraId = physicalId,
                            )
                    ),
            )
        var physicalMetadataQueries = 0
        val trackingMetadata =
            object : PipeCameraMetadata by baseMetadata {
                override fun awaitPhysicalMetadata(cameraId: CameraId): PipeCameraMetadata {
                    physicalMetadataQueries++
                    return baseMetadata.awaitPhysicalMetadata(cameraId)
                }
            }
        val provider =
            CameraGraphConfigProvider(
                callbackMap = CameraCallbackMap(),
                requestListener = ComboRequestListener(),
                cameraConfig = CameraConfig(trackingMetadata.camera),
                cameraQuirks = createCameraQuirks(trackingMetadata),
                zslControl = ZslControlNoOpImpl(),
                templateParamsOverride = NoOpTemplateParamsOverride,
                cameraMetadata = trackingMetadata,
            )
        val surface = createSurface(ImageFormat.PRIVATE)
        val sessionConfig =
            SessionConfig.Builder()
                .addSurface(surface, DynamicRange.SDR, "4", MirrorMode.MIRROR_MODE_OFF)
                .build()

        provider.create(
            operatingMode = CameraGraph.OperatingMode.NORMAL,
            sessionConfig = sessionConfig,
            setOutputType = true,
        )

        assertThat(physicalMetadataQueries).isEqualTo(0)
    }

    @Test
    fun create_camera2InteropOverridesVideoStabilizationAndFpsInSessionParameters() {
        val useCaseFpsRange = Range(30, 30)
        val interopFpsRange = Range(15, 30)
        val interopConfig =
            Camera2ImplConfig.Builder()
                .setCaptureRequestOptionWithPriority(
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                    CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF,
                    CameraXImplConfig.OptionPriority.ALWAYS_OVERRIDE,
                )
                .setCaptureRequestOptionWithPriority(
                    CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                    interopFpsRange,
                    CameraXImplConfig.OptionPriority.ALWAYS_OVERRIDE,
                )
                .build()
        val sessionConfig =
            createImageAnalysisSessionConfig(
                videoStabilization = StabilizationMode.ON,
                expectedFpsRange = useCaseFpsRange,
                implOptions = listOf(interopConfig),
            )

        val graphConfigBundle =
            configProvider.create(
                operatingMode = CameraGraph.OperatingMode.NORMAL,
                sessionConfig = sessionConfig,
                setOutputType = true,
            )

        assertThat(
                graphConfigBundle.graphConfig.sessionParameters[
                        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE]
            )
            .isEqualTo(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
        assertThat(
                graphConfigBundle.graphConfig.sessionParameters[
                        CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE]
            )
            .isEqualTo(interopFpsRange)
        // defaultParameters keeps CameraX UseCase defaults (overridden per-request by
        // Camera2Interop) while sessionParameters carries the Camera2Interop override.
        assertThat(
                graphConfigBundle.graphConfig.defaultParameters[
                        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE]
            )
            .isEqualTo(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)
        assertThat(
                graphConfigBundle.graphConfig.defaultParameters[
                        CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE]
            )
            .isEqualTo(useCaseFpsRange)
    }

    @Test
    fun create_sessionParameterInteropOverridesUseCaseAndCaptureRequestOptions() {
        val useCaseFpsRange = Range(30, 30)
        val captureRequestFpsRange = Range(15, 30)
        val sessionParamFpsRange = Range(24, 24)
        val interopConfig =
            Camera2ImplConfig.Builder()
                .setCaptureRequestOptionWithPriority(
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                    CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION,
                    CameraXImplConfig.OptionPriority.ALWAYS_OVERRIDE,
                )
                .setCaptureRequestOptionWithPriority(
                    CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                    captureRequestFpsRange,
                    CameraXImplConfig.OptionPriority.ALWAYS_OVERRIDE,
                )
                .build()
        val sessionParamOptions =
            MutableOptionsBundle.create().apply {
                insertOption(
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE.createSessionParameterOption(),
                    CameraXImplConfig.OptionPriority.ALWAYS_OVERRIDE,
                    CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF,
                )
                insertOption(
                    CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE.createSessionParameterOption(),
                    CameraXImplConfig.OptionPriority.ALWAYS_OVERRIDE,
                    sessionParamFpsRange,
                )
            }
        val sessionConfig =
            createImageAnalysisSessionConfig(
                videoStabilization = StabilizationMode.ON,
                expectedFpsRange = useCaseFpsRange,
                implOptions = listOf(interopConfig, sessionParamOptions),
            )

        val graphConfigBundle =
            configProvider.create(
                operatingMode = CameraGraph.OperatingMode.NORMAL,
                sessionConfig = sessionConfig,
                setOutputType = true,
            )

        assertThat(
                graphConfigBundle.graphConfig.sessionParameters[
                        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE]
            )
            .isEqualTo(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
        assertThat(
                graphConfigBundle.graphConfig.sessionParameters[
                        CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE]
            )
            .isEqualTo(sessionParamFpsRange)
    }

    @Test
    fun create_setsVideoStabilizationAndFpsInSessionParameters_whenNotOverridden() {
        val useCaseFpsRange = Range(30, 30)
        val sessionConfig =
            createImageAnalysisSessionConfig(
                videoStabilization = StabilizationMode.ON,
                expectedFpsRange = useCaseFpsRange,
            )

        val graphConfigBundle =
            configProvider.create(
                operatingMode = CameraGraph.OperatingMode.NORMAL,
                sessionConfig = sessionConfig,
                setOutputType = true,
            )

        assertThat(
                graphConfigBundle.graphConfig.sessionParameters[
                        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE]
            )
            .isEqualTo(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)
        assertThat(
                graphConfigBundle.graphConfig.sessionParameters[
                        CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE]
            )
            .isEqualTo(useCaseFpsRange)
    }

    @Test
    fun create_alwaysOverrideInteropOverridesPreviewStabilizationAndOffToOn() {
        val previewOff =
            Camera2ImplConfig.Builder()
                .setCaptureRequestOptionWithPriority(
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                    CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF,
                    CameraXImplConfig.OptionPriority.ALWAYS_OVERRIDE,
                )
                .build()
        val previewBundle =
            configProvider.create(
                operatingMode = CameraGraph.OperatingMode.NORMAL,
                sessionConfig =
                    createImageAnalysisSessionConfig(
                        previewStabilization = StabilizationMode.ON,
                        expectedFpsRange = Range(30, 30),
                        implOptions = listOf(previewOff),
                    ),
                setOutputType = true,
            )
        // Partial override: stabilization overridden, UseCase FPS preserved.
        assertThat(
                previewBundle.graphConfig.sessionParameters[
                        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE]
            )
            .isEqualTo(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
        assertThat(
                previewBundle.graphConfig.sessionParameters[
                        CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE]
            )
            .isEqualTo(Range(30, 30))

        val videoOn =
            Camera2ImplConfig.Builder()
                .setCaptureRequestOptionWithPriority(
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                    CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON,
                    CameraXImplConfig.OptionPriority.ALWAYS_OVERRIDE,
                )
                .build()
        val offToOnBundle =
            configProvider.create(
                operatingMode = CameraGraph.OperatingMode.NORMAL,
                sessionConfig =
                    createImageAnalysisSessionConfig(
                        videoStabilization = StabilizationMode.OFF,
                        implOptions = listOf(videoOn),
                    ),
                setOutputType = true,
            )
        assertThat(
                offToOnBundle.graphConfig.sessionParameters[
                        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE]
            )
            .isEqualTo(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)
    }

    @Test
    fun create_sessionParameterOnlyOverridesUseCase_andKeepsDefaultParameters() {
        val sessionParamOptions =
            MutableOptionsBundle.create().apply {
                insertOption(
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE.createSessionParameterOption(),
                    CameraXImplConfig.OptionPriority.ALWAYS_OVERRIDE,
                    CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF,
                )
                insertOption(
                    CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE.createSessionParameterOption(),
                    CameraXImplConfig.OptionPriority.ALWAYS_OVERRIDE,
                    Range(24, 24),
                )
            }
        val bundle =
            configProvider.create(
                operatingMode = CameraGraph.OperatingMode.NORMAL,
                sessionConfig =
                    createImageAnalysisSessionConfig(
                        videoStabilization = StabilizationMode.ON,
                        expectedFpsRange = Range(30, 30),
                        implOptions = listOf(sessionParamOptions),
                    ),
                setOutputType = true,
            )

        assertThat(
                bundle.graphConfig.sessionParameters[
                        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE]
            )
            .isEqualTo(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
        assertThat(bundle.graphConfig.sessionParameters[CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE])
            .isEqualTo(Range(24, 24))
        assertThat(
                bundle.graphConfig.defaultParameters[
                        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE]
            )
            .isEqualTo(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)
        assertThat(bundle.graphConfig.defaultParameters[CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE])
            .isEqualTo(Range(30, 30))
    }

    @Test
    fun create_fourTierPrecedence_templateOverrideBelowUseCaseBelowInterop() {
        val observed = mutableListOf<Map<CaptureRequest.Key<*>, Any>>()
        val provider =
            CameraGraphConfigProvider(
                callbackMap = CameraCallbackMap(),
                requestListener = ComboRequestListener(),
                cameraConfig = CameraConfig(cameraMetadata.camera),
                cameraQuirks = createCameraQuirks(cameraMetadata),
                zslControl = ZslControlNoOpImpl(),
                templateParamsOverride =
                    object : TemplateParamsOverride {
                        override fun getOverrideParams(template: RequestTemplate?) =
                            mapOf(
                                CaptureRequest.CONTROL_CAPTURE_INTENT to
                                    CameraMetadata.CONTROL_CAPTURE_INTENT_PREVIEW,
                                CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE to Range(10, 10),
                                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE to
                                    CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF,
                            )
                    },
                cameraMetadata = cameraMetadata,
                cameraXConfig =
                    CameraXConfig.Builder()
                        .setCamera2CaptureRequestConfigurator { observed.add(it) }
                        .build(),
            )
        val interop =
            Camera2ImplConfig.Builder()
                .setCaptureRequestOptionWithPriority(
                    CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                    Range(15, 30),
                    CameraXImplConfig.OptionPriority.ALWAYS_OVERRIDE,
                )
                .build()
        val bundle =
            provider.create(
                operatingMode = CameraGraph.OperatingMode.NORMAL,
                sessionConfig =
                    createImageAnalysisSessionConfig(
                        videoStabilization = StabilizationMode.ON,
                        expectedFpsRange = Range(30, 30),
                        implOptions = listOf(interop),
                    ),
                setOutputType = true,
            )

        assertThat(bundle.graphConfig.sessionParameters[CaptureRequest.CONTROL_CAPTURE_INTENT])
            .isEqualTo(CameraMetadata.CONTROL_CAPTURE_INTENT_PREVIEW)
        assertThat(
                bundle.graphConfig.sessionParameters[
                        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE]
            )
            .isEqualTo(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)
        assertThat(bundle.graphConfig.sessionParameters[CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE])
            .isEqualTo(Range(15, 30))
        assertThat(observed.single()[CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE])
            .isEqualTo(Range(15, 30))
        assertThat(observed.single()[CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE])
            .isEqualTo(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)
    }

    @Test
    fun create_nullSessionConfig_leavesSessionParametersEmpty() {
        val bundle =
            configProvider.create(
                operatingMode = CameraGraph.OperatingMode.NORMAL,
                sessionConfig = null,
                setOutputType = true,
            )

        assertThat(bundle.graphConfig.sessionParameters).isEmpty()
        assertThat(bundle.graphConfig.defaultParameters)
            .doesNotContainKey(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE)
        assertThat(bundle.graphConfig.defaultParameters)
            .doesNotContainKey(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE)
    }

    private fun createImageAnalysisSessionConfig(
        videoStabilization: Int = StabilizationMode.UNSPECIFIED,
        previewStabilization: Int = StabilizationMode.UNSPECIFIED,
        expectedFpsRange: Range<Int> = StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED,
        implOptions: List<CameraXImplConfig> = emptyList(),
    ): SessionConfig {
        val surface = createSurface(ImageFormat.YUV_420_888)
        val useCaseConfig =
            FakeUseCaseConfig.Builder(
                    FakeUseCaseConfigFactory()
                        .getConfig(
                            CaptureType.IMAGE_ANALYSIS,
                            ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                        ),
                    CaptureType.IMAGE_ANALYSIS,
                    ImageFormat.YUV_420_888,
                )
                .useCaseConfig
        return SessionConfig.Builder.createFrom(useCaseConfig, SizeUtil.RESOLUTION_1440P_16_9)
            .addSurface(surface)
            .apply {
                setVideoStabilization(videoStabilization)
                setPreviewStabilization(previewStabilization)
                if (expectedFpsRange != StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED) {
                    setExpectedFrameRateRange(expectedFpsRange)
                }
                implOptions.forEach { addImplementationOptions(it) }
            }
            .build()
    }

    private fun createSurface(format: Int): DeferrableSurface {
        return object : DeferrableSurface(SizeUtil.RESOLUTION_1440P_16_9, format) {
                override fun provideSurface(): ListenableFuture<Surface?> =
                    Futures.immediateFuture(null)
            }
            .also { createdSurfaces.add(it) }
    }
}
