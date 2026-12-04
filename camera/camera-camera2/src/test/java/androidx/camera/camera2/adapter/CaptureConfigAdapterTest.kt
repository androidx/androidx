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

package androidx.camera.camera2.adapter

import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.MeteringRectangle
import android.os.Build
import android.util.Size
import androidx.camera.camera2.compat.quirk.ImageCaptureFailedForVideoSnapshotQuirk
import androidx.camera.camera2.compat.workaround.NoOpTemplateParamsOverride
import androidx.camera.camera2.compat.workaround.TemplateParamsOverride
import androidx.camera.camera2.compat.workaround.TemplateParamsQuirkOverride
import androidx.camera.camera2.config.UseCaseCameraContext
import androidx.camera.camera2.impl.CAMERAX_TAG_BUNDLE
import androidx.camera.camera2.impl.Camera2ImplConfig
import androidx.camera.camera2.impl.UseCaseCameraRequestControlImpl
import androidx.camera.camera2.impl.UseCaseCameraState
import androidx.camera.camera2.impl.UseCaseThreads
import androidx.camera.camera2.impl.createCaptureRequestOption
import androidx.camera.camera2.pipe.CameraGraph.Constants3A.METERING_REGIONS_DEFAULT
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.OutputStream
import androidx.camera.camera2.pipe.RequestTemplate
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.FakeFrameInfo
import androidx.camera.camera2.pipe.testing.FakeRequestMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.testing.FakeCameraGraph
import androidx.camera.camera2.testing.FakeCameraProperties
import androidx.camera.camera2.testing.FakeCapturePipeline
import androidx.camera.camera2.testing.FakeSurface
import androidx.camera.camera2.testing.FakeUseCaseSurfaceManager
import androidx.camera.common.CameraFrameNumber
import androidx.camera.core.ImageProxy
import androidx.camera.core.impl.CameraCaptureCallback
import androidx.camera.core.impl.CaptureConfig
import androidx.camera.core.impl.DeferrableSurface
import androidx.camera.core.impl.Quirks
import androidx.camera.core.impl.TagBundle
import androidx.camera.core.internal.CameraCaptureResultImageInfo
import androidx.camera.testing.impl.fakes.FakeImageInfo
import androidx.camera.testing.impl.fakes.FakeImageProxy
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.Executors
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricCameraPipeTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class CaptureConfigAdapterTest {
    private val fakeUseCaseThreads by lazy {
        val executor = Executors.newSingleThreadExecutor()
        val dispatcher = executor.asCoroutineDispatcher()
        val cameraScope = CoroutineScope(Job() + dispatcher)

        UseCaseThreads(cameraScope, executor, dispatcher)
    }
    private val fakeCameraProperties = FakeCameraProperties()
    private val surface = FakeSurface()
    private val configAdapter = createConfigAdapter()

    @After
    fun tearDown() {
        surface.close()
    }

    @Test
    fun shouldFail_whenCaptureConfigHasNoSurfaces() {
        // Arrange
        val captureConfig = CaptureConfig.defaultEmptyCaptureConfig()
        val sessionConfigOptions = Camera2ImplConfig.Builder().build()

        // Act/Assert
        assertThrows<IllegalStateException> {
            configAdapter.mapToRequest(
                captureConfig,
                RequestTemplate(CameraDevice.TEMPLATE_PREVIEW),
                sessionConfigOptions,
            )
        }
    }

    @Test
    fun shouldFail_whenCaptureConfigSurfaceNotRecognized() {
        // Arrange
        val fakeSurface = FakeSurface()
        val captureConfig = CaptureConfig.Builder().apply { addSurface(fakeSurface) }.build()
        val sessionConfigOptions = Camera2ImplConfig.Builder().build()

        // Act/Assert
        assertThrows<IllegalStateException> {
            configAdapter.mapToRequest(
                captureConfig,
                RequestTemplate(CameraDevice.TEMPLATE_PREVIEW),
                sessionConfigOptions,
            )
        }

        // Clean up
        fakeSurface.close()
    }

    @Test
    fun shouldReturnRequestThatIncludesCaptureCallbacks() {
        // Arrange
        val callbackAborted = CompletableDeferred<Int>()
        val captureCallback =
            object : CameraCaptureCallback() {
                override fun onCaptureCancelled(captureConfigId: Int) {
                    callbackAborted.complete(captureConfigId)
                }
            }
        val expectedCaptureConfigId = 101
        val captureConfig =
            CaptureConfig.Builder()
                .apply {
                    addSurface(surface)
                    addCameraCaptureCallback(captureCallback)
                    setId(expectedCaptureConfigId)
                }
                .build()
        val sessionConfigOptions = Camera2ImplConfig.Builder().build()

        // Act
        val request =
            configAdapter.mapToRequest(
                captureConfig,
                RequestTemplate(CameraDevice.TEMPLATE_PREVIEW),
                sessionConfigOptions,
            )
        request.listeners.forEach { listener -> listener.onAborted(request) }

        // Assert
        runBlocking {
            assertThat(withTimeoutOrNull(timeMillis = 5000) { callbackAborted.await() })
                .isEqualTo(expectedCaptureConfigId)
        }
    }

    @Test
    fun shouldReturnRequestThatIncludesCaptureOptions() {
        // Arrange
        val captureConfig =
            CaptureConfig.Builder()
                .apply {
                    addSurface(surface)
                    addImplementationOption(CaptureConfig.OPTION_ROTATION, 90)
                    addImplementationOption(CaptureConfig.OPTION_JPEG_QUALITY, 100)
                }
                .build()
        val sessionConfigOptions =
            Camera2ImplConfig.Builder()
                .apply {
                    setCaptureRequestOption(
                        CaptureRequest.FLASH_MODE,
                        CaptureRequest.FLASH_MODE_OFF,
                    )
                }
                .build()

        // Act
        val request =
            configAdapter.mapToRequest(
                captureConfig,
                RequestTemplate(CameraDevice.TEMPLATE_PREVIEW),
                sessionConfigOptions,
            )

        // Assert
        val rotation = request.parameters[CaptureRequest.JPEG_ORIENTATION]
        assertThat(rotation).isEqualTo(90)
        val quality = request.parameters[CaptureRequest.JPEG_QUALITY]
        assertThat(quality).isEqualTo(100)
        val flashMode = request.parameters[CaptureRequest.FLASH_MODE]
        assertThat(flashMode).isEqualTo(CaptureRequest.FLASH_MODE_OFF)
    }

    @Test
    fun shouldSetTagBundleToTheRequest() {
        // Arrange
        val tagKey = "testTagKey"
        val tagValue = "testTagValue"
        val captureConfig =
            CaptureConfig.Builder()
                .apply {
                    addSurface(surface)
                    addTag(tagKey, tagValue)
                }
                .build()
        val sessionConfigOptions = Camera2ImplConfig.Builder().build()

        // Act
        val request =
            configAdapter.mapToRequest(
                captureConfig,
                RequestTemplate(CameraDevice.TEMPLATE_PREVIEW),
                sessionConfigOptions,
            )

        // Assert
        assertThat(request.extras).containsKey(CAMERAX_TAG_BUNDLE)
        val tagBundle = request.extras[CAMERAX_TAG_BUNDLE] as TagBundle
        assertThat(tagBundle.getTag(tagKey)).isEqualTo(tagValue)
    }

    @Test
    fun captureOptionsMergeConflict_singleCaptureOptionShouldKeep() {
        // Arrange
        val captureConfig =
            CaptureConfig.Builder()
                .apply {
                    addSurface(surface)
                    addImplementationOption(CaptureConfig.OPTION_ROTATION, 90)
                }
                .build()

        // Create a session config that includes an option that conflicts with the capture config.
        val sessionConfigOptions =
            Camera2ImplConfig.Builder()
                .apply { setCaptureRequestOption(CaptureRequest.JPEG_ORIENTATION, 100) }
                .build()

        // Act
        val request =
            configAdapter.mapToRequest(
                captureConfig,
                RequestTemplate(CameraDevice.TEMPLATE_PREVIEW),
                sessionConfigOptions,
            )

        // Assert, the options of the single capture should have higher priority.
        val rotation = request.parameters[CaptureRequest.JPEG_ORIENTATION]
        assertThat(rotation).isEqualTo(90)
    }

    @Test
    fun submitStillCaptureRequests_withTemplate_templateSent(): Unit = runBlocking {
        // Arrange.
        val imageCaptureConfig =
            CaptureConfig.Builder().let {
                it.addSurface(surface)
                it.templateType = CameraDevice.TEMPLATE_MANUAL
                it.build()
            }
        val request =
            configAdapter.mapToRequest(
                imageCaptureConfig,
                RequestTemplate(CameraDevice.TEMPLATE_PREVIEW),
                Camera2ImplConfig.Builder().build(),
            )

        // Assert.
        val template = request.template
        assertThat(template).isEqualTo(RequestTemplate(CameraDevice.TEMPLATE_MANUAL))
    }

    @Test
    fun submitStillCaptureRequests_withNoTemplate_templateStillCaptureSent(): Unit = runBlocking {
        // Arrange.
        val imageCaptureConfig = CaptureConfig.Builder().apply { addSurface(surface) }.build()

        // Act.
        val request =
            configAdapter.mapToRequest(
                imageCaptureConfig,
                RequestTemplate(CameraDevice.TEMPLATE_PREVIEW),
                Camera2ImplConfig.Builder().build(),
            )

        // Assert.
        val template = request.template
        assertThat(template).isEqualTo(RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE))
    }

    @Test
    fun submitStillCaptureRequests_withTemplateRecord_templateVideoSnapshotSent(): Unit =
        runBlocking {
            // Arrange.
            val imageCaptureConfig =
                CaptureConfig.Builder()
                    .apply {
                        templateType = CameraDevice.TEMPLATE_STILL_CAPTURE
                        addSurface(surface)
                    }
                    .build()

            // Act.
            val request =
                configAdapter.mapToRequest(
                    imageCaptureConfig,
                    // With session template in TEMPLATE_RECORD
                    RequestTemplate(CameraDevice.TEMPLATE_RECORD),
                    Camera2ImplConfig.Builder().build(),
                )

            // Assert.
            val template = request.template
            assertThat(template).isEqualTo(RequestTemplate(CameraDevice.TEMPLATE_VIDEO_SNAPSHOT))
        }

    @Test
    fun submitStillCaptureRequests_withTemplateRecord_captureIntentIsOverride(): Unit =
        runBlocking {
            // Arrange.
            val configAdapter =
                createConfigAdapter(
                    templateParamsOverride =
                        TemplateParamsQuirkOverride(
                            Quirks(listOf(ImageCaptureFailedForVideoSnapshotQuirk()))
                        )
                )
            val imageCaptureConfig =
                CaptureConfig.Builder()
                    .apply {
                        templateType = CameraDevice.TEMPLATE_STILL_CAPTURE
                        addSurface(surface)
                    }
                    .build()

            // Act.
            val request =
                configAdapter.mapToRequest(
                    imageCaptureConfig,
                    // With session template in TEMPLATE_RECORD
                    RequestTemplate(CameraDevice.TEMPLATE_RECORD),
                    Camera2ImplConfig.Builder().build(),
                )

            // Assert.
            val template = request.template
            assertThat(template).isEqualTo(RequestTemplate(CameraDevice.TEMPLATE_VIDEO_SNAPSHOT))
            assertThat(request.parameters[CaptureRequest.CONTROL_CAPTURE_INTENT])
                .isEqualTo(CaptureRequest.CONTROL_CAPTURE_INTENT_STILL_CAPTURE)
        }

    @Test
    fun mapToRequest_zslWithMissingCameraCaptureResult_closesDequeuedImageProxy() {
        val fakeImageInfo = FakeImageInfo()
        val fakeImageProxy = FakeImageProxy(fakeImageInfo)
        val fakeZslControl =
            object : ZslControl by ZslControlNoOpImpl() {
                override fun dequeueImageFromBuffer(): ImageProxy? = fakeImageProxy
            }
        val adapter = createConfigAdapter(zslControl = fakeZslControl)
        val captureConfig =
            CaptureConfig.Builder()
                .apply {
                    addSurface(surface)
                    templateType = CameraDevice.TEMPLATE_ZERO_SHUTTER_LAG
                }
                .build()

        val request =
            adapter.mapToRequest(
                captureConfig,
                RequestTemplate(CameraDevice.TEMPLATE_PREVIEW),
                Camera2ImplConfig.Builder().build(),
            )

        assertThat(request.inputRequest).isNull()
        assertThat(fakeImageProxy.isClosed).isTrue()
    }

    @Test
    fun mapToRequest_zslOnRequestSequenceAborted_closesDequeuedImageProxy() {
        val cameraCaptureResult =
            CaptureResultAdapter(FakeRequestMetadata(), CameraFrameNumber(1L), FakeFrameInfo())
        val fakeImageProxy =
            FakeImageProxy(CameraCaptureResultImageInfo(cameraCaptureResult)).apply {
                image = mock()
            }
        val fakeZslControl =
            object : ZslControl by ZslControlNoOpImpl() {
                override fun dequeueImageFromBuffer(): ImageProxy? = fakeImageProxy
            }
        val adapter = createConfigAdapter(zslControl = fakeZslControl)
        val captureConfig =
            CaptureConfig.Builder()
                .apply {
                    addSurface(surface)
                    templateType = CameraDevice.TEMPLATE_ZERO_SHUTTER_LAG
                }
                .build()

        val request =
            adapter.mapToRequest(
                captureConfig,
                RequestTemplate(CameraDevice.TEMPLATE_PREVIEW),
                Camera2ImplConfig.Builder().build(),
            )

        assertThat(request.inputRequest).isNotNull()
        assertThat(fakeImageProxy.isClosed).isFalse()

        val requestMetadata = FakeRequestMetadata()
        request.listeners.forEach { it.onRequestSequenceAborted(requestMetadata) }

        assertThat(fakeImageProxy.isClosed).isTrue()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.S)
    fun shouldSetSensorPixelModeMaximumResolution_whenStreamConfigUsesIt() {
        // Arrange
        val streamConfig =
            CameraStream.Config.create(
                size = Size(8000, 6000),
                format = StreamFormat.UNKNOWN,
                sensorPixelModes = listOf(OutputStream.SensorPixelMode.MAXIMUM_RESOLUTION),
            )
        val adapter = createConfigAdapter(streamConfigMap = mapOf(streamConfig to surface))
        val captureConfig = CaptureConfig.Builder().apply { addSurface(surface) }.build()
        val sessionConfigOptions = Camera2ImplConfig.Builder().build()

        // Act
        val request =
            adapter.mapToRequest(
                captureConfig,
                RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions,
            )

        // Assert
        assertThat(request.parameters[CaptureRequest.SENSOR_PIXEL_MODE])
            .isEqualTo(CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.S)
    fun shouldNotOverwriteSensorPixelMode_whenAlreadyConfigured() {
        // Arrange
        val streamConfig =
            CameraStream.Config.create(
                size = Size(8000, 6000),
                format = StreamFormat.UNKNOWN,
                sensorPixelModes = listOf(OutputStream.SensorPixelMode.MAXIMUM_RESOLUTION),
            )
        val adapter = createConfigAdapter(streamConfigMap = mapOf(streamConfig to surface))
        val captureConfig =
            CaptureConfig.Builder()
                .apply {
                    addSurface(surface)
                    addImplementationOption(
                        CaptureRequest.SENSOR_PIXEL_MODE.createCaptureRequestOption(),
                        CameraMetadata.SENSOR_PIXEL_MODE_DEFAULT,
                    )
                }
                .build()
        val sessionConfigOptions = Camera2ImplConfig.Builder().build()

        // Act
        val request =
            adapter.mapToRequest(
                captureConfig,
                RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions,
            )

        // Assert
        assertThat(request.parameters[CaptureRequest.SENSOR_PIXEL_MODE])
            .isEqualTo(CameraMetadata.SENSOR_PIXEL_MODE_DEFAULT)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.S)
    fun shouldSetSensorPixelModeMaximumResolution_evenWhenSessionConfigSetsDefault() {
        // Arrange: repeating sessionConfigOptions has SENSOR_PIXEL_MODE = DEFAULT, while the
        // still capture targets a maximum-resolution-only surface without overriding the mode.
        val streamConfig =
            CameraStream.Config.create(
                size = Size(8000, 6000),
                format = StreamFormat.UNKNOWN,
                sensorPixelModes = listOf(OutputStream.SensorPixelMode.MAXIMUM_RESOLUTION),
            )
        val adapter = createConfigAdapter(streamConfigMap = mapOf(streamConfig to surface))
        val captureConfig = CaptureConfig.Builder().apply { addSurface(surface) }.build()
        val sessionConfigOptions =
            Camera2ImplConfig.Builder()
                .setCaptureRequestOption(
                    CaptureRequest.SENSOR_PIXEL_MODE,
                    CameraMetadata.SENSOR_PIXEL_MODE_DEFAULT,
                )
                .build()

        // Act
        val request =
            adapter.mapToRequest(
                captureConfig,
                RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions,
            )

        // Assert
        assertThat(request.parameters[CaptureRequest.SENSOR_PIXEL_MODE])
            .isEqualTo(CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.S)
    fun shouldThrow_whenCaptureRequestMixesMaxResOnlyAndDefaultSurfaces() {
        val defaultSurface = FakeSurface()
        try {
            val maxResStream =
                CameraStream.Config.create(
                    size = Size(8000, 6000),
                    format = StreamFormat.UNKNOWN,
                    sensorPixelModes = listOf(OutputStream.SensorPixelMode.MAXIMUM_RESOLUTION),
                )
            val defaultStream =
                CameraStream.Config.create(
                    size = Size(1920, 1080),
                    format = StreamFormat.UNKNOWN,
                    sensorPixelModes = listOf(OutputStream.SensorPixelMode.DEFAULT),
                )
            val adapter =
                createConfigAdapter(
                    streamConfigMap =
                        mapOf(maxResStream to surface, defaultStream to defaultSurface),
                    surfaceToStreamMap =
                        mapOf(surface to StreamId(0), defaultSurface to StreamId(1)),
                )
            val captureConfig =
                CaptureConfig.Builder()
                    .apply {
                        addSurface(surface)
                        addSurface(defaultSurface)
                    }
                    .build()

            assertThrows<IllegalStateException> {
                adapter.mapToRequest(
                    captureConfig,
                    RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                    Camera2ImplConfig.Builder().build(),
                )
            }
        } finally {
            defaultSurface.close()
        }
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.S)
    fun shouldNotForceMaxResOrThrow_whenSurfaceIsDualMode() {
        val defaultSurface = FakeSurface()
        try {
            val dualModeStream =
                CameraStream.Config.create(
                    size = Size(4000, 3000),
                    format = StreamFormat.UNKNOWN,
                    sensorPixelModes =
                        listOf(
                            OutputStream.SensorPixelMode.DEFAULT,
                            OutputStream.SensorPixelMode.MAXIMUM_RESOLUTION,
                        ),
                )
            val defaultStream =
                CameraStream.Config.create(
                    size = Size(1920, 1080),
                    format = StreamFormat.UNKNOWN,
                    sensorPixelModes = listOf(OutputStream.SensorPixelMode.DEFAULT),
                )
            val adapter =
                createConfigAdapter(
                    streamConfigMap =
                        mapOf(dualModeStream to surface, defaultStream to defaultSurface),
                    surfaceToStreamMap =
                        mapOf(surface to StreamId(0), defaultSurface to StreamId(1)),
                )
            val captureConfig =
                CaptureConfig.Builder()
                    .apply {
                        addSurface(surface)
                        addSurface(defaultSurface)
                    }
                    .build()

            val request =
                adapter.mapToRequest(
                    captureConfig,
                    RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                    Camera2ImplConfig.Builder().build(),
                )

            assertThat(request.parameters[CaptureRequest.SENSOR_PIXEL_MODE]).isNull()
        } finally {
            defaultSurface.close()
        }
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.S)
    fun shouldRescaleCropAndMeteringRegions_whenSettingSensorPixelModeMaximumResolution() {
        val propertiesWithMaxResArray =
            FakeCameraProperties(
                FakeCameraMetadata.fromTemplate(
                    template = HighEndDeviceTemplate,
                    characteristicsOverrides =
                        mapOf(
                            CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE to
                                Rect(0, 0, 4000, 3000),
                            CameraCharacteristics
                                .SENSOR_INFO_ACTIVE_ARRAY_SIZE_MAXIMUM_RESOLUTION to
                                Rect(0, 0, 8000, 6000),
                        ),
                )
            )
        val streamConfig =
            CameraStream.Config.create(
                size = Size(8000, 6000),
                format = StreamFormat.UNKNOWN,
                sensorPixelModes = listOf(OutputStream.SensorPixelMode.MAXIMUM_RESOLUTION),
            )
        val adapter =
            createConfigAdapter(
                cameraProperties = propertiesWithMaxResArray,
                streamConfigMap = mapOf(streamConfig to surface),
            )
        val captureConfig = CaptureConfig.Builder().apply { addSurface(surface) }.build()
        val sessionConfigOptions =
            Camera2ImplConfig.Builder()
                .setCaptureRequestOption(
                    CaptureRequest.SCALER_CROP_REGION,
                    Rect(1000, 750, 3000, 2250),
                )
                .setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_REGIONS,
                    arrayOf(MeteringRectangle(Rect(400, 300, 800, 600), 500)),
                )
                .setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_REGIONS,
                    arrayOf(MeteringRectangle(Rect(100, 200, 500, 400), 1000)),
                )
                .setCaptureRequestOption(
                    CaptureRequest.CONTROL_AWB_REGIONS,
                    arrayOf(MeteringRectangle(Rect(0, 0, 0, 0), 0)),
                )
                .build()

        val request =
            adapter.mapToRequest(
                captureConfig,
                RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                sessionConfigOptions,
            )

        assertThat(request.parameters[CaptureRequest.SENSOR_PIXEL_MODE])
            .isEqualTo(CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
        assertThat(request.parameters[CaptureRequest.SCALER_CROP_REGION])
            .isEqualTo(Rect(2000, 1500, 6000, 4500))
        val aeRegions = request.parameters.meteringRegions(CaptureRequest.CONTROL_AE_REGIONS)
        assertThat(aeRegions).hasSize(1)
        assertThat(aeRegions[0].rect).isEqualTo(Rect(800, 600, 1600, 1200))
        assertThat(aeRegions[0].meteringWeight).isEqualTo(500)
        val afRegions = request.parameters.meteringRegions(CaptureRequest.CONTROL_AF_REGIONS)
        assertThat(afRegions).hasSize(1)
        assertThat(afRegions[0].rect).isEqualTo(Rect(200, 400, 1000, 800))
        assertThat(afRegions[0].meteringWeight).isEqualTo(1000)
        val awbRegions = request.parameters.meteringRegions(CaptureRequest.CONTROL_AWB_REGIONS)
        assertThat(awbRegions).hasSize(1)
        assertThat(awbRegions[0].rect).isEqualTo(Rect(0, 0, 0, 0))
        assertThat(awbRegions[0].meteringWeight).isEqualTo(0)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.S)
    fun shouldRescaleActive3aRegionsFromRequestControl_whenSettingMaxResPixelMode() = runBlocking {
        val propertiesWithMaxResArray =
            FakeCameraProperties(
                FakeCameraMetadata.fromTemplate(
                    template = HighEndDeviceTemplate,
                    characteristicsOverrides =
                        mapOf(
                            CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE to
                                Rect(0, 0, 4000, 3000),
                            CameraCharacteristics
                                .SENSOR_INFO_ACTIVE_ARRAY_SIZE_MAXIMUM_RESOLUTION to
                                Rect(0, 0, 8000, 6000),
                        ),
                )
            )
        val streamConfig =
            CameraStream.Config.create(
                size = Size(8000, 6000),
                format = StreamFormat.UNKNOWN,
                sensorPixelModes = listOf(OutputStream.SensorPixelMode.MAXIMUM_RESOLUTION),
            )
        val cameraStateAdapter = CameraStateAdapter(CameraSessionLifecycleAdapter())
        val context =
            UseCaseCameraContext(
                cameraGraphProvider = { FakeCameraGraph() },
                cameraStateAdapter = cameraStateAdapter,
                graphStateToCameraStateAdapter = GraphStateToCameraStateAdapter(cameraStateAdapter),
                streamConfigMapProvider = { mapOf(streamConfig to surface) },
                defaultSurfaceToStreamMap = mapOf(surface to StreamId(0)),
            )
        val requestControl =
            UseCaseCameraRequestControlImpl(
                capturePipelineProvider = { FakeCapturePipeline() },
                useCaseCameraStateProvider = {
                    UseCaseCameraState(
                        useCaseCameraContext = context,
                        templateParamsOverride = NoOpTemplateParamsOverride,
                    )
                },
                useCaseCameraContext = context,
                useCaseSurfaceManagerProvider = {
                    FakeUseCaseSurfaceManager(threads = fakeUseCaseThreads)
                },
                threads = fakeUseCaseThreads,
            )
        val adapter =
            CaptureConfigAdapter(
                useCaseCameraContext = context,
                cameraProperties = propertiesWithMaxResArray,
                zslControl = ZslControlNoOpImpl(),
                threads = fakeUseCaseThreads,
                templateParamsOverride = NoOpTemplateParamsOverride,
            )

        // Drive real tap-to-focus regions through startFocusAndMeteringAsync (lock3A path), NOT
        // through sessionConfigOptions.
        requestControl
            .startFocusAndMeteringAsync(
                aeRegions = listOf(MeteringRectangle(Rect(400, 300, 800, 600), 500)),
                afRegions = listOf(MeteringRectangle(Rect(100, 200, 500, 400), 1000)),
                awbRegions = listOf(MeteringRectangle(Rect(500, 500, 1000, 1000), 750)),
            )
            .await()

        val captureConfig = CaptureConfig.Builder().apply { addSurface(surface) }.build()
        val request =
            adapter.mapToRequest(
                captureConfig,
                RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                Camera2ImplConfig.Builder().build(),
            )

        assertThat(request.parameters[CaptureRequest.SENSOR_PIXEL_MODE])
            .isEqualTo(CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
        val aeRegions = request.parameters.meteringRegions(CaptureRequest.CONTROL_AE_REGIONS)
        assertThat(aeRegions).hasSize(1)
        assertThat(aeRegions[0].rect).isEqualTo(Rect(800, 600, 1600, 1200))
        assertThat(aeRegions[0].meteringWeight).isEqualTo(500)
        val afRegions = request.parameters.meteringRegions(CaptureRequest.CONTROL_AF_REGIONS)
        assertThat(afRegions).hasSize(1)
        assertThat(afRegions[0].rect).isEqualTo(Rect(200, 400, 1000, 800))
        assertThat(afRegions[0].meteringWeight).isEqualTo(1000)
        val awbRegions = request.parameters.meteringRegions(CaptureRequest.CONTROL_AWB_REGIONS)
        assertThat(awbRegions).hasSize(1)
        assertThat(awbRegions[0].rect).isEqualTo(Rect(1000, 1000, 2000, 2000))
        assertThat(awbRegions[0].meteringWeight).isEqualTo(750)

        // Reset via cancelFocusAndMeteringAsync and confirm regions reset cleanly.
        requestControl
            .cancelFocusAndMeteringAsync(
                aeRegions = METERING_REGIONS_DEFAULT.toList(),
                afRegions = METERING_REGIONS_DEFAULT.toList(),
                awbRegions = METERING_REGIONS_DEFAULT.toList(),
            )
            .await()
        val resetRequest =
            adapter.mapToRequest(
                captureConfig,
                RequestTemplate(CameraDevice.TEMPLATE_STILL_CAPTURE),
                Camera2ImplConfig.Builder().build(),
            )
        val resetAeRegions =
            resetRequest.parameters.meteringRegions(CaptureRequest.CONTROL_AE_REGIONS)
        assertThat(resetAeRegions).hasSize(1)
        assertThat(resetAeRegions[0].rect).isEqualTo(Rect(0, 0, 0, 0))
        assertThat(resetAeRegions[0].meteringWeight).isEqualTo(0)
    }

    private fun Map<CaptureRequest.Key<*>, Any?>.meteringRegions(
        key: CaptureRequest.Key<Array<MeteringRectangle>>
    ): List<MeteringRectangle> = (this[key] as Array<*>).map { it as MeteringRectangle }

    private fun createConfigAdapter(
        templateParamsOverride: TemplateParamsOverride = NoOpTemplateParamsOverride,
        zslControl: ZslControl = ZslControlNoOpImpl(),
        cameraProperties: FakeCameraProperties = fakeCameraProperties,
        streamConfigMap: Map<CameraStream.Config, DeferrableSurface> = emptyMap(),
        surfaceToStreamMap: Map<DeferrableSurface, StreamId> = mapOf(surface to StreamId(0)),
    ): CaptureConfigAdapter {
        val cameraStateAdapter = CameraStateAdapter(CameraSessionLifecycleAdapter())
        return CaptureConfigAdapter(
            useCaseCameraContext =
                UseCaseCameraContext(
                    cameraGraphProvider = { FakeCameraGraph() },
                    cameraStateAdapter = cameraStateAdapter,
                    graphStateToCameraStateAdapter =
                        GraphStateToCameraStateAdapter(cameraStateAdapter),
                    streamConfigMapProvider = { streamConfigMap },
                    defaultSurfaceToStreamMap = surfaceToStreamMap,
                ),
            cameraProperties = cameraProperties,
            zslControl = zslControl,
            threads = fakeUseCaseThreads,
            templateParamsOverride = templateParamsOverride,
        )
    }
}
