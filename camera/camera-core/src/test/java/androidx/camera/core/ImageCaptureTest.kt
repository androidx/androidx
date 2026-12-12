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

package androidx.camera.core

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper.getMainLooper
import android.util.Pair
import android.util.Rational
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraEffect.IMAGE_CAPTURE
import androidx.camera.core.CameraEffect.PREVIEW
import androidx.camera.core.CameraEffect.VIDEO_CAPTURE
import androidx.camera.core.ImageCapture.OUTPUT_FORMAT_JPEG
import androidx.camera.core.ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR
import androidx.camera.core.ImageCapture.OUTPUT_FORMAT_RAW
import androidx.camera.core.ImageCapture.OUTPUT_FORMAT_RAW_JPEG
import androidx.camera.core.MirrorMode.MIRROR_MODE_ON_FRONT_ONLY
import androidx.camera.core.MirrorMode.MIRROR_MODE_UNSPECIFIED
import androidx.camera.core.featuregroup.GroupableFeature.Companion.IMAGE_ULTRA_HDR
import androidx.camera.core.impl.AdapterCameraInfo
import androidx.camera.core.impl.CameraConfig
import androidx.camera.core.impl.CameraExtensionMode
import androidx.camera.core.impl.CameraFactory
import androidx.camera.core.impl.CaptureConfig
import androidx.camera.core.impl.Identifier
import androidx.camera.core.impl.ImageCaptureConfig
import androidx.camera.core.impl.ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE
import androidx.camera.core.impl.ImageOutputConfig.OPTION_SUPPORTED_RESOLUTIONS
import androidx.camera.core.impl.MutableOptionsBundle
import androidx.camera.core.impl.OptionsBundle
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.SessionConfig.SESSION_TYPE_HIGH_SPEED
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.TagBundle
import androidx.camera.core.impl.UseCaseConfig
import androidx.camera.core.impl.UseCaseConfigFactory
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.core.impl.utils.executor.CameraXExecutors.mainThreadExecutor
import androidx.camera.core.internal.CameraUseCaseAdapter
import androidx.camera.core.internal.ScreenFlashWrapper
import androidx.camera.core.internal.StreamSpecsCalculatorImpl
import androidx.camera.core.internal.utils.SizeUtil
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.testing.fakes.FakeAppConfig
import androidx.camera.testing.fakes.FakeCamera
import androidx.camera.testing.fakes.FakeCameraControl
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import androidx.camera.testing.imagecapture.CaptureResult
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.CameraXUtil
import androidx.camera.testing.impl.fakes.FakeCameraConfig
import androidx.camera.testing.impl.fakes.FakeCameraCoordinator
import androidx.camera.testing.impl.fakes.FakeCameraDeviceSurfaceManager
import androidx.camera.testing.impl.fakes.FakeCameraExtensionCapabilities
import androidx.camera.testing.impl.fakes.FakeCameraFactory
import androidx.camera.testing.impl.fakes.FakeImageReaderProxy
import androidx.camera.testing.impl.fakes.FakeUseCaseConfigFactory
import androidx.camera.testing.impl.mocks.MockScreenFlash
import androidx.camera.testing.impl.mocks.MockScreenFlashListener
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.Collections
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowLooper

/** Unit tests for [ImageCapture]. */
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class ImageCaptureTest {
    private val resolution = Size(640, 480)

    private lateinit var callbackHandler: Handler
    private lateinit var callbackThread: HandlerThread
    private lateinit var executor: Executor
    private lateinit var camera: FakeCamera
    private lateinit var cameraFront: FakeCamera
    private var fakeImageReaderProxy: FakeImageReaderProxy? = null
    private var capturedImage: ImageProxy? = null
    private var captureError: Exception? = null
    private lateinit var cameraUseCaseAdapter: CameraUseCaseAdapter
    private val onImageCapturedCallback =
        object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                capturedImage = image
            }

            override fun onError(exception: ImageCaptureException) {
                captureError = exception
            }
        }
    private val onImageSavedCallback = mock(ImageCapture.OnImageSavedCallback::class.java)

    private val testImplementationOption: androidx.camera.core.impl.Config.Option<Int> =
        androidx.camera.core.impl.Config.Option.create(
            "test.testOption",
            Int::class.javaPrimitiveType!!,
        )
    private val testImplementationOptionValue = 5

    @Before
    @Throws(ExecutionException::class, InterruptedException::class)
    fun setUp() {
        val cameraInfo = FakeCameraInfoInternal().apply { isPrivateReprocessingSupported = true }

        camera = FakeCamera("0", null, cameraInfo)
        cameraFront =
            FakeCamera("1", null, FakeCameraInfoInternal("1", CameraSelector.LENS_FACING_FRONT))

        val cameraFactoryProvider = CameraFactory.Provider { _, _, _, _, _, _ ->
            val cameraFactory = FakeCameraFactory()
            cameraFactory.insertDefaultBackCamera(camera.cameraInfoInternal.cameraId) { camera }
            cameraFactory.insertDefaultFrontCamera(cameraFront.cameraInfoInternal.cameraId) {
                cameraFront
            }
            cameraFactory
        }
        val cameraXConfig =
            CameraXConfig.Builder.fromConfig(FakeAppConfig.create())
                .setCameraFactoryProvider(cameraFactoryProvider)
                .build()
        val context = ApplicationProvider.getApplicationContext<Context>()
        CameraXUtil.initialize(context, cameraXConfig).get()
        callbackThread = HandlerThread("Callback")
        callbackThread.start()
        // Explicitly pause callback thread since we will control execution manually in tests
        shadowOf(callbackThread.looper).pause()
        callbackHandler = Handler(callbackThread.looper)
        executor = CameraXExecutors.newHandlerExecutor(callbackHandler)

        capturedImage = null
        captureError = null
    }

    @After
    @Throws(ExecutionException::class, InterruptedException::class)
    fun tearDown() {
        capturedImage?.close()
        if (::cameraUseCaseAdapter.isInitialized) {
            cameraUseCaseAdapter.removeAllUseCases()
        }
        CameraXUtil.shutdown().get(10, TimeUnit.SECONDS)
        fakeImageReaderProxy = null

        // Drain tasks before quitting the callback thread to avoid RejectedExecutionException
        flushAll()

        callbackThread.quitSafely()
        callbackThread.join()
    }

    @Test
    fun virtualCamera_canRecreatePipeline() {
        // Arrange
        camera.hasTransform = false
        val imageCapture = bindImageCapture(bufferFormat = ImageFormat.JPEG)
        // Act: pipeline can be recreated without crashing.
        imageCapture.updateSuggestedStreamSpec(StreamSpec.builder(resolution).build(), null)
    }

    @Test
    fun virtualCamera_imagePipelineExpectsNoMetadata() {
        // Arrange.
        camera.hasTransform = false

        // Act.
        val imageCapture = bindImageCapture(bufferFormat = ImageFormat.JPEG)

        // Assert.
        assertThat(imageCapture.imagePipeline!!.expectsMetadata()).isFalse()
    }

    @Test
    fun verifySupportedEffects() {
        val imageCapture = ImageCapture.Builder().build()
        assertThat(imageCapture.isEffectTargetsSupported(IMAGE_CAPTURE)).isTrue()
        assertThat(imageCapture.isEffectTargetsSupported(PREVIEW or IMAGE_CAPTURE)).isTrue()
        assertThat(imageCapture.isEffectTargetsSupported(PREVIEW or VIDEO_CAPTURE or IMAGE_CAPTURE))
            .isTrue()
        assertThat(imageCapture.isEffectTargetsSupported(PREVIEW)).isFalse()
        assertThat(imageCapture.isEffectTargetsSupported(VIDEO_CAPTURE)).isFalse()
        assertThat(imageCapture.isEffectTargetsSupported(PREVIEW or VIDEO_CAPTURE)).isFalse()
    }

    @Test
    fun defaultMirrorModeIsOff() {
        val imageCapture = ImageCapture.Builder().build()
        assertThat(imageCapture.mirrorModeInternal).isEqualTo(MIRROR_MODE_UNSPECIFIED)
    }

    @Test(expected = UnsupportedOperationException::class)
    fun setMirrorMode_throwException() {
        ImageCapture.Builder().setMirrorMode(MIRROR_MODE_ON_FRONT_ONLY)
    }

    @Test
    fun metadataNotSet_createsNewMetadataInstance() {
        val options = ImageCapture.OutputFileOptions.Builder(File("fake_path")).build()
        options.metadata.isReversedHorizontal = true

        val anotherOption = ImageCapture.OutputFileOptions.Builder(File("fake_path")).build()

        assertThat(anotherOption.metadata.isReversedHorizontal).isFalse()
    }

    @Test
    fun reverseHorizontalIsSet_flagReturnsTrue() {
        val metadata = ImageCapture.Metadata()
        assertThat(metadata.isReversedHorizontalSet).isFalse()

        metadata.isReversedHorizontal = false
        assertThat(metadata.isReversedHorizontalSet).isTrue()
    }

    @Test
    fun takePictureToImageWithoutBinding_receiveOnError() {
        // Arrange.
        val imageCapture = createImageCapture()
        val onImageCapturedCallback = mock(ImageCapture.OnImageCapturedCallback::class.java)

        // Act.
        imageCapture.takePicture(executor, onImageCapturedCallback)
        shadowOf(getMainLooper()).idle()
        flushHandler(callbackHandler)

        // Assert.
        verify(onImageCapturedCallback).onError(any())
    }

    @Test
    fun takePictureToFileWithoutBinding_receiveOnError() {
        // Arrange.
        val imageCapture = createImageCapture()
        val options = ImageCapture.OutputFileOptions.Builder(File("fake_path")).build()

        // Act.
        imageCapture.takePicture(options, executor, onImageSavedCallback)
        shadowOf(getMainLooper()).idle()
        flushHandler(callbackHandler)

        // Assert.
        verify(onImageSavedCallback).onError(any())
    }

    @Test
    fun onError_surfaceIsRecreated() {
        // Arrange: create ImageCapture and get the Surface
        val imageCapture = bindImageCapture(bufferFormat = ImageFormat.JPEG)
        val oldSurface = imageCapture.sessionConfig.surfaces.single().surface.get()
        assertTakePictureManagerHasTheSameSurface(imageCapture)

        // Act: invoke onError callback.
        imageCapture.sessionConfig.errorListener!!.onError(
            imageCapture.sessionConfig,
            SessionConfig.SessionError.SESSION_ERROR_SURFACE_NEEDS_RESET,
        )

        // Assert: the surface has been recreated.
        val newSurface = imageCapture.sessionConfig.surfaces.single().surface.get()
        assertThat(newSurface).isNotEqualTo(oldSurface)
        assertTakePictureManagerHasTheSameSurface(imageCapture)
    }

    private fun assertTakePictureManagerHasTheSameSurface(imageCapture: ImageCapture) {
        val takePictureManagerSurface =
            imageCapture.takePictureManager.imagePipeline
                .createSessionConfigBuilder(resolution)
                .build()
                .surfaces
                .single()
                .surface
                .get()
        val useCaseSurface = imageCapture.sessionConfig.surfaces.single().surface.get()
        assertThat(takePictureManagerSurface).isEqualTo(useCaseSurface)
    }

    @Test
    fun detachWithoutAttach_doesNotCrash() {
        ImageCapture.Builder().build().onUnbind()
    }

    @Test
    fun captureImageWithViewPort_isSet() {
        // Arrange
        val imageCapture =
            bindImageCapture(
                ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                ViewPort.Builder(Rational(1, 1), Surface.ROTATION_0).build(),
                imageReaderProxyProvider = getFakeImageReaderProxyProvider(),
            )

        // Act
        imageCapture.takePicture(mainThreadExecutor(), onImageCapturedCallback)
        // Send fake image.
        fakeImageReaderProxy?.triggerImageAvailable(TagBundle.create(Pair("TagBundleKey", 0)), 0)
        shadowOf(getMainLooper()).idle()

        // Assert.
        // The expected value is based on fitting the 1:1 view port into a rect with the size of
        // the ImageReader.
        val expectedPadding = (fakeImageReaderProxy!!.width - fakeImageReaderProxy!!.height) / 2
        assertThat(capturedImage!!.cropRect)
            .isEqualTo(
                Rect(
                    expectedPadding,
                    0,
                    fakeImageReaderProxy!!.width - expectedPadding,
                    fakeImageReaderProxy!!.height,
                )
            )
    }

    @Test
    fun capturedImageValidAfterRemoved() {
        // Arrange
        val imageCapture =
            bindImageCapture(
                ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                ViewPort.Builder(Rational(1, 1), Surface.ROTATION_0).build(),
            )

        // Act
        imageCapture.takePicture(executor, onImageCapturedCallback)
        // Send fake image.
        fakeImageReaderProxy?.triggerImageAvailable(TagBundle.create(Pair("TagBundleKey", 0)), 0)
        flushHandler(callbackHandler)
        cameraUseCaseAdapter.removeUseCases(
            Collections.singleton(imageCapture) as Collection<UseCase>
        )

        // Assert.
        // The captured image should still be valid even if the ImageCapture has been unbound. It
        // is the consumer of the ImageProxy who determines when the ImageProxy will be closed.
        capturedImage?.format
    }

    @Test
    fun capturedImageSize_isEqualToSurfaceSize() {
        // Act/arrange.
        val imageCapture =
            bindImageCapture(
                ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                imageReaderProxyProvider = getFakeImageReaderProxyProvider(),
            )

        // Act
        imageCapture.takePicture(mainThreadExecutor(), onImageCapturedCallback)
        // Send fake image.
        fakeImageReaderProxy?.triggerImageAvailable(TagBundle.create(Pair("TagBundleKey", 0)), 0)
        shadowOf(getMainLooper()).idle()

        // Assert.
        assertThat(capturedImage!!.width).isEqualTo(fakeImageReaderProxy?.width)
        assertThat(capturedImage!!.height).isEqualTo(fakeImageReaderProxy?.height)
    }

    @Test
    fun sessionConfigSurfaceFormat_isInputFormat() {
        // Act/arrange.
        val imageCapture =
            bindImageCapture(
                bufferFormat = ImageFormat.YUV_420_888,
                imageReaderProxyProvider = { width, height, _, queueDepth, usage ->
                    // Create a JPEG ImageReader that is of different format from buffer/input
                    // format.
                    fakeImageReaderProxy =
                        FakeImageReaderProxy.newInstance(
                            width,
                            height,
                            ImageFormat.JPEG,
                            queueDepth,
                            usage,
                        )
                    fakeImageReaderProxy!!
                },
            )

        // Verify.
        assertThat(imageCapture.sessionConfig.surfaces[0].prescribedStreamFormat)
            .isEqualTo(ImageFormat.YUV_420_888)
    }

    @Test
    fun canGetSupportedOutputFormats_fromOriginalCameraInfo() {
        val cameraInfo =
            FakeCameraInfoInternal().apply {
                setAvailableCapabilities(
                    setOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
                )
            }
        cameraInfo.setSupportedResolutions(ImageFormat.JPEG, listOf())
        cameraInfo.setSupportedResolutions(ImageFormat.RAW_SENSOR, listOf())

        // Verify.
        val capabilities = ImageCapture.getImageCaptureCapabilities(cameraInfo)
        assertThat(capabilities.supportedOutputFormats)
            .containsExactlyElementsIn(
                listOf(OUTPUT_FORMAT_JPEG, OUTPUT_FORMAT_RAW, OUTPUT_FORMAT_RAW_JPEG)
            )
    }

    @Test
    fun canGetSupportedOutputFormats_fromAdapterCameraInfo_notOverwriteOutputFormats() {
        val cameraInfo =
            FakeCameraInfoInternal().apply {
                setAvailableCapabilities(
                    setOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
                )
            }
        cameraInfo.setSupportedResolutions(ImageFormat.JPEG, listOf())
        cameraInfo.setSupportedResolutions(ImageFormat.RAW_SENSOR, listOf())

        val adapterCameraInfo =
            AdapterCameraInfo(cameraInfo, createCameraConfigWithSupportedOutputFormats(null))

        // Verify.
        val capabilities = ImageCapture.getImageCaptureCapabilities(adapterCameraInfo)
        assertThat(capabilities.supportedOutputFormats)
            .containsExactlyElementsIn(
                listOf(OUTPUT_FORMAT_JPEG, OUTPUT_FORMAT_RAW, OUTPUT_FORMAT_RAW_JPEG)
            )
    }

    @Test
    fun canGetSupportedOutputFormats_fromAdapterCameraInfo_overwriteRawNotSupported() {
        val cameraInfo =
            FakeCameraInfoInternal().apply {
                setAvailableCapabilities(
                    setOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
                )
            }
        cameraInfo.setSupportedResolutions(ImageFormat.JPEG, listOf())
        cameraInfo.setSupportedResolutions(ImageFormat.RAW_SENSOR, listOf())

        val adapterCameraInfo =
            AdapterCameraInfo(
                cameraInfo,
                createCameraConfigWithSupportedOutputFormats(listOf(ImageFormat.JPEG)),
            )

        // Verify.
        val capabilities = ImageCapture.getImageCaptureCapabilities(adapterCameraInfo)
        assertThat(capabilities.supportedOutputFormats)
            .containsExactlyElementsIn(listOf(OUTPUT_FORMAT_JPEG))
    }

    @Config(minSdk = 34)
    @Test
    fun canGetSupportedOutputFormats_fromOriginalCameraInfo_whenCameraSupportsUltraHdr() {
        val cameraInfo = FakeCameraInfoInternal()
        cameraInfo.setSupportedResolutions(ImageFormat.JPEG, listOf())
        cameraInfo.setSupportedResolutions(ImageFormat.JPEG_R, listOf())

        // Verify.
        val capabilities = ImageCapture.getImageCaptureCapabilities(cameraInfo)
        assertThat(capabilities.supportedOutputFormats)
            .containsExactlyElementsIn(listOf(OUTPUT_FORMAT_JPEG, OUTPUT_FORMAT_JPEG_ULTRA_HDR))
    }

    @Config(minSdk = 34)
    @Test
    fun canGetSupportedOutputFormats_fromRestrictedInfo_withJpegUltraHdrSupported() {
        val cameraInfo = FakeCameraInfoInternal()
        cameraInfo.setSupportedResolutions(ImageFormat.JPEG, listOf())
        cameraInfo.setSupportedResolutions(ImageFormat.JPEG_R, listOf())

        val adapterCameraInfo =
            AdapterCameraInfo(
                cameraInfo,
                createCameraConfigWithSupportedOutputFormats(
                    listOf(ImageFormat.JPEG, ImageFormat.JPEG_R)
                ),
            )

        // Verify.
        val capabilities = ImageCapture.getImageCaptureCapabilities(adapterCameraInfo)
        assertThat(capabilities.supportedOutputFormats)
            .containsExactlyElementsIn(listOf(OUTPUT_FORMAT_JPEG, OUTPUT_FORMAT_JPEG_ULTRA_HDR))
    }

    @Config(minSdk = 34)
    @Test
    fun canGetSupportedOutputFormats_fromRestrictedInfo_overwriteJpegUltraHdrNotSupported() {
        val cameraInfo = FakeCameraInfoInternal()
        cameraInfo.setSupportedResolutions(ImageFormat.JPEG, listOf())
        cameraInfo.setSupportedResolutions(ImageFormat.JPEG_R, listOf())

        val adapterCameraInfo =
            AdapterCameraInfo(
                cameraInfo,
                createCameraConfigWithSupportedOutputFormats(listOf(ImageFormat.JPEG)),
            )

        // Verify.
        val capabilities = ImageCapture.getImageCaptureCapabilities(adapterCameraInfo)
        assertThat(capabilities.supportedOutputFormats)
            .containsExactlyElementsIn(listOf(OUTPUT_FORMAT_JPEG))
    }

    @Test
    fun canGetUltraHighResolutionSensorSupported_fromCameraInfo() {
        val supportedCameraInfo =
            FakeCameraInfoInternal().apply { isUltraHighResolutionSensorSupported = true }
        val unsupportedCameraInfo =
            FakeCameraInfoInternal().apply { isUltraHighResolutionSensorSupported = false }

        assertThat(
                ImageCapture.getImageCaptureCapabilities(supportedCameraInfo)
                    .isUltraHighResolutionSensorSupported
            )
            .isTrue()
        assertThat(
                ImageCapture.getImageCaptureCapabilities(unsupportedCameraInfo)
                    .isUltraHighResolutionSensorSupported
            )
            .isFalse()
    }

    @Test
    fun canGetUltraHighResolutionSensorSupported_fromAdapterCameraInfoWithExtensionMode_returnsFalse() {
        val cameraInfo =
            FakeCameraInfoInternal().apply { isUltraHighResolutionSensorSupported = true }
        val adapterCameraInfo =
            AdapterCameraInfo(
                cameraInfo,
                FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH),
            )

        assertThat(
                ImageCapture.getImageCaptureCapabilities(adapterCameraInfo)
                    .isUltraHighResolutionSensorSupported
            )
            .isFalse()
    }

    private fun createCameraConfigWithSupportedOutputFormats(
        outputFormats: List<Int>?
    ): CameraConfig {
        return object : CameraConfig {
            private val useCaseConfigFactory = UseCaseConfigFactory { captureType, _ ->
                if (captureType == UseCaseConfigFactory.CaptureType.IMAGE_CAPTURE) {
                    MutableOptionsBundle.create().apply {
                        outputFormats?.let {
                            insertOption(
                                OPTION_SUPPORTED_RESOLUTIONS,
                                mutableListOf<Pair<Int, Array<Size>>?>().apply {
                                    outputFormats.forEach { outputFormat ->
                                        add(Pair.create(outputFormat, arrayOf()))
                                    }
                                },
                            )
                        }
                    }
                } else {
                    null
                }
            }
            private val identifier = Identifier.create(Any())

            override fun getUseCaseConfigFactory(): UseCaseConfigFactory {
                return useCaseConfigFactory
            }

            override fun getCompatibilityId(): Identifier {
                return identifier
            }

            override fun getConfig(): androidx.camera.core.impl.Config {
                return OptionsBundle.emptyBundle()
            }
        }
    }

    @Test
    fun outputFormat_isDefaultAsJpeg_whenNotSet() {
        val imageCapture = ImageCapture.Builder().build()

        // Verify.
        assertThat(imageCapture.outputFormat).isEqualTo(OUTPUT_FORMAT_JPEG)
    }

    @Test
    fun canSetOutputFormatAsJpeg() {
        val imageCapture = ImageCapture.Builder().setOutputFormat(OUTPUT_FORMAT_JPEG).build()

        // Verify.
        assertThat(imageCapture.outputFormat).isEqualTo(OUTPUT_FORMAT_JPEG)
    }

    @Config(minSdk = 34)
    @Test
    fun canSetOutputFormatAsUltraHdr() {
        val imageCapture =
            ImageCapture.Builder().setOutputFormat(OUTPUT_FORMAT_JPEG_ULTRA_HDR).build()

        // Verify.
        assertThat(imageCapture.outputFormat).isEqualTo(OUTPUT_FORMAT_JPEG_ULTRA_HDR)
    }

    @Config(minSdk = 34)
    @Test
    fun sessionConfigSurfaceFormat_isJpegR_whenOutputFormatIsSetAsUltraHdr() {
        // Arrange.
        val imageCapture =
            ImageCapture.Builder().setOutputFormat(OUTPUT_FORMAT_JPEG_ULTRA_HDR).build()

        // Act.
        val fakeManager = FakeCameraDeviceSurfaceManager()
        fakeManager.setValidSurfaceCombos(
            setOf(listOf(INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE, ImageFormat.JPEG_R))
        )
        val fakeCameraInfo =
            FakeCameraInfoInternal(
                    StreamSpecsCalculatorImpl(FakeUseCaseConfigFactory(), fakeManager)
                )
                .apply {
                    setSupportedResolutions(ImageFormat.PRIVATE, listOf())
                    setSupportedResolutions(ImageFormat.JPEG, listOf())
                    setSupportedResolutions(ImageFormat.JPEG_R, listOf())
                }
        val useCaseConfigFactory = FakeUseCaseConfigFactory()
        val adapter =
            CameraUseCaseAdapter(
                FakeCamera(FakeCameraControl(), fakeCameraInfo),
                FakeCameraCoordinator(),
                StreamSpecsCalculatorImpl(useCaseConfigFactory, fakeManager),
                useCaseConfigFactory,
            )
        adapter.addUseCases(listOf(imageCapture))

        // Verify.
        assertThat(imageCapture.sessionConfig.surfaces[0].prescribedStreamFormat)
            .isEqualTo(ImageFormat.JPEG_R)
    }

    @Config(maxSdk = 22)
    @Test
    fun bindImageCaptureWithZslUnsupportedSdkVersion_notAddZslConfig() {
        bindImageCapture(
            ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG,
            ViewPort.Builder(Rational(1, 1), Surface.ROTATION_0).build(),
        )

        assertThat(camera.cameraControlInternal).isInstanceOf(FakeCameraControl::class.java)
        val cameraControl = camera.cameraControlInternal as FakeCameraControl
        assertThat(cameraControl.isZslConfigAdded).isFalse()
    }

    @Test
    fun bindImageCaptureInRegularCaptureModeWithZslSupportedSdkVersion_notAddZslConfig() {
        bindImageCapture(
            ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
            ViewPort.Builder(Rational(1, 1), Surface.ROTATION_0).build(),
        )

        assertThat(camera.cameraControlInternal).isInstanceOf(FakeCameraControl::class.java)
        val cameraControl = camera.cameraControlInternal as FakeCameraControl
        assertThat(cameraControl.isZslConfigAdded).isFalse()
    }

    @Test
    fun bindImageCaptureInZslCaptureModeWithZslSupportedSdkVersion_addZslConfig() {
        bindImageCapture(
            ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG,
            ViewPort.Builder(Rational(1, 1), Surface.ROTATION_0).build(),
        )

        assertThat(camera.cameraControlInternal).isInstanceOf(FakeCameraControl::class.java)
        val cameraControl = camera.cameraControlInternal as FakeCameraControl
        assertThat(cameraControl.isZslConfigAdded).isTrue()
    }

    @Test
    fun sessionConfigMatchesStreamSpec() {
        val imageCapture =
            ImageCapture.Builder()
                .setSessionOptionUnpacker { _, _, _ -> }
                .setCaptureOptionUnpacker { _, _ -> }
                .build()
        val streamSpec =
            StreamSpec.builder(Size(640, 480)).setSessionType(SESSION_TYPE_HIGH_SPEED).build()

        imageCapture.bindToCamera(FakeCamera(), null, null, null)
        imageCapture.updateSuggestedStreamSpec(streamSpec, null)

        val sessionConfig = imageCapture.sessionConfig
        assertThat(sessionConfig.sessionType).isEqualTo(SESSION_TYPE_HIGH_SPEED)
    }

    @Test
    fun sessionConfigHasStreamSpecImplementationOptions_whenUpdateStreamSpecImplOptions() {
        val imageCapture = bindImageCapture(bufferFormat = ImageFormat.JPEG)
        val newImplementationOptionValue = 6
        val streamSpecOptions = MutableOptionsBundle.create()
        streamSpecOptions.insertOption(testImplementationOption, newImplementationOptionValue)
        imageCapture.updateSuggestedStreamSpecImplementationOptions(streamSpecOptions)
        assertThat(
                imageCapture.sessionConfig.implementationOptions.retrieveOption(
                    testImplementationOption
                )
            )
            .isEqualTo(newImplementationOptionValue)
    }

    @Suppress("DEPRECATION") // test for legacy resolution API
    @Test
    fun throwException_whenSetBothTargetResolutionAndAspectRatio() {
        assertThrows(IllegalArgumentException::class.java) {
            ImageCapture.Builder()
                .setTargetResolution(SizeUtil.RESOLUTION_VGA)
                .setTargetAspectRatio(AspectRatio.RATIO_4_3)
                .build()
        }
    }

    @Suppress("DEPRECATION") // test for legacy resolution API
    @Test
    fun throwException_whenSetTargetResolutionWithResolutionSelector() {
        assertThrows(IllegalArgumentException::class.java) {
            ImageCapture.Builder()
                .setTargetResolution(SizeUtil.RESOLUTION_VGA)
                .setResolutionSelector(ResolutionSelector.Builder().build())
                .build()
        }
    }

    @Suppress("DEPRECATION") // test for legacy resolution API
    @Test
    fun throwException_whenSetTargetAspectRatioWithResolutionSelector() {
        assertThrows(IllegalArgumentException::class.java) {
            ImageCapture.Builder()
                .setTargetAspectRatio(AspectRatio.RATIO_4_3)
                .setResolutionSelector(ResolutionSelector.Builder().build())
                .build()
        }
    }

    @Test
    fun throwExceptionWhileBuilding_whenFlashModeScreenSetWithoutScreenFlashInstanceSet() {
        assertThrows(IllegalArgumentException::class.java) {
            ImageCapture.Builder().setFlashMode(ImageCapture.FLASH_MODE_SCREEN).build()
        }
    }

    @Test
    fun constructor_initializesFlashModeFromConfig() {
        val imageCapture = ImageCapture.Builder().setFlashMode(ImageCapture.FLASH_MODE_AUTO).build()
        assertThat(imageCapture.flashMode).isEqualTo(ImageCapture.FLASH_MODE_AUTO)
    }

    @Test
    fun throwException_whenFlashModeScreenSetWithoutScreenFlashInstanceSet() {
        val imageCapture = ImageCapture.Builder().build()

        assertThrows(IllegalArgumentException::class.java) {
            imageCapture.flashMode = ImageCapture.FLASH_MODE_SCREEN
        }
    }

    @Test
    fun throwException_whenTakePictureWithFlashModeScreenButNoScreenFlashInstance() {
        val imageCapture = ImageCapture.Builder().build()
        imageCapture.screenFlash = MockScreenFlash()
        imageCapture.flashMode = ImageCapture.FLASH_MODE_SCREEN
        imageCapture.screenFlash = null

        assertThrows(IllegalArgumentException::class.java) {
            imageCapture.takePicture(executor, onImageCapturedCallback)
        }
    }

    @Test
    fun throwException_whenFlashModeScreenSetToBackCamera() {
        val imageCapture = bindImageCapture(cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA)
        imageCapture.screenFlash = MockScreenFlash()

        assertThrows(IllegalArgumentException::class.java) {
            imageCapture.flashMode = ImageCapture.FLASH_MODE_SCREEN
        }
    }

    @Test
    fun canSetFlashModeScreen_whenFrontCameraAndScreenFlashSet() {
        val imageCapture = bindImageCapture(cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA)

        imageCapture.screenFlash = MockScreenFlash()
        imageCapture.flashMode = ImageCapture.FLASH_MODE_SCREEN
    }

    @Test
    fun throwException_whenSwitchToBackCameraAfterFlashModeScreenSetToFrontCamera() {
        val imageCapture = bindImageCapture(cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA)
        imageCapture.screenFlash = MockScreenFlash()
        imageCapture.flashMode = ImageCapture.FLASH_MODE_SCREEN

        assertThrows(CameraUseCaseAdapter.CameraException::class.java) {
            val cameraUseCaseAdapter =
                CameraUtil.createCameraUseCaseAdapter(
                    ApplicationProvider.getApplicationContext(),
                    CameraSelector.DEFAULT_BACK_CAMERA,
                )
            cameraUseCaseAdapter.addUseCases(Collections.singleton<UseCase>(imageCapture))
        }
    }

    @Test
    fun screenFlashSetToCameraControl_whenSetInImageCapture() {
        val imageCapture = bindImageCapture(cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA)
        imageCapture.screenFlash = MockScreenFlash()

        assertThat((cameraFront.cameraControl as FakeCameraControl).screenFlash).isNotNull()
    }

    @Test
    fun screenFlashClearedFromCameraControl_whenImageCaptureUnbound() {
        val imageCapture = bindImageCapture(cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA)
        imageCapture.screenFlash = MockScreenFlash()

        cameraUseCaseAdapter.removeUseCases(listOf(imageCapture))

        assertThat((cameraFront.cameraControl as FakeCameraControl).screenFlash).isNull()
    }

    @Test
    fun screenFlashSetToCameraControl_whenUnboundAndBoundAgain() {
        val imageCapture = bindImageCapture(cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA)
        imageCapture.screenFlash = MockScreenFlash()

        cameraUseCaseAdapter.removeUseCases(listOf(imageCapture))
        cameraUseCaseAdapter.addUseCases(listOf(imageCapture))

        assertThat((cameraFront.cameraControl as FakeCameraControl).screenFlash).isNotNull()
    }

    @Test
    fun canCaptureScreenFlashImage() {
        val imageCapture =
            bindImageCapture(
                cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA,
                imageReaderProxyProvider = getFakeImageReaderProxyProvider(),
            )

        imageCapture.screenFlash = MockScreenFlash()
        imageCapture.flashMode = ImageCapture.FLASH_MODE_SCREEN

        // TODO: check why mainThreadExecutor() is needed here, instead of just any executor
        imageCapture.takePicture(mainThreadExecutor(), onImageCapturedCallback)

        provideFakeImageData()
        assertThat(capturedImage).isNotNull()
    }

    @Test
    fun screenFlashSetToImageCapture_cameraControlGetsWrapperScreenFlash() {
        val imageCapture =
            bindImageCapture(
                cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA,
                imageReaderProxyProvider = getFakeImageReaderProxyProvider(),
            )

        imageCapture.screenFlash = MockScreenFlash()

        val fakeCameraControl = cameraFront.cameraControl as FakeCameraControl

        assertThat(fakeCameraControl.screenFlash).isInstanceOf(ScreenFlashWrapper::class.java)
    }

    @Test
    fun cameraControlWrapperScreenFlash_hasImageCaptureScreenFlashInternally() {
        val imageCapture =
            bindImageCapture(
                cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA,
                imageReaderProxyProvider = getFakeImageReaderProxyProvider(),
            )

        imageCapture.screenFlash = MockScreenFlash()

        val fakeCameraControl = cameraFront.cameraControl as FakeCameraControl
        val screenFlashWrapper = fakeCameraControl.screenFlash as ScreenFlashWrapper

        assertThat(screenFlashWrapper.getBaseScreenFlash()).isEqualTo(imageCapture.screenFlash)
    }

    @Test
    fun imageCaptureUnbound_screenFlashClearNotInvoked_whenApplyWasNotInvokedBefore() {
        val imageCapture =
            bindImageCapture(
                cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA,
                imageReaderProxyProvider = getFakeImageReaderProxyProvider(),
            )
        imageCapture.screenFlash = MockScreenFlash()

        cameraUseCaseAdapter.removeUseCases(listOf(imageCapture))

        assertThat((imageCapture.screenFlash as MockScreenFlash).screenFlashEvents).isEmpty()
    }

    @Test
    fun imageCaptureUnbound_screenFlashClearInvoked_whenApplyWasInvokedBefore() {
        val imageCapture =
            bindImageCapture(
                cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA,
                imageReaderProxyProvider = getFakeImageReaderProxyProvider(),
            )
        imageCapture.screenFlash = MockScreenFlash()

        (cameraFront.cameraControl as FakeCameraControl)
            .screenFlash
            ?.apply(0L, MockScreenFlashListener())
        imageCapture.unbindFromCamera(cameraFront)

        assertThat((imageCapture.screenFlash as MockScreenFlash).screenFlashEvents)
            .contains(MockScreenFlash.CLEAR)
    }

    @Test
    fun imageCaptureUnbound_noScreenFlashEventIsDuplicate_whenApplyAndClearWasInvokedBefore() {
        val imageCapture =
            bindImageCapture(
                cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA,
                imageReaderProxyProvider = getFakeImageReaderProxyProvider(),
            )
        imageCapture.screenFlash = MockScreenFlash()

        (cameraFront.cameraControl as FakeCameraControl)
            .screenFlash
            ?.apply(0L, MockScreenFlashListener())
        (cameraFront.cameraControl as FakeCameraControl).screenFlash?.clear()
        imageCapture.unbindFromCamera(cameraFront)

        assertThat((imageCapture.screenFlash as MockScreenFlash).screenFlashEvents)
            .containsNoDuplicates()
    }

    @Test
    fun cameraControlScreenFlashListenerCompleted_whenImageCaptureListenerIsCompleted() {
        val listener = MockScreenFlashListener()
        val imageCapture =
            bindImageCapture(
                cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA,
                imageReaderProxyProvider = getFakeImageReaderProxyProvider(),
            )
        imageCapture.screenFlash = MockScreenFlash().apply { setApplyCompletedInstantly(false) }

        (cameraFront.cameraControl as FakeCameraControl).screenFlash?.apply(0L, listener)
        (imageCapture.screenFlash as MockScreenFlash).lastApplyListener?.onCompleted()

        listener.awaitComplete(3000)
        assertThat(listener.getCompleteCount()).isEqualTo(1)
    }

    @Test
    fun imageCaptureUnboundWithoutCompletion_cameraControlScreenFlashListenerCompleted() {
        val listener = MockScreenFlashListener()
        val imageCapture =
            bindImageCapture(
                cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA,
                imageReaderProxyProvider = getFakeImageReaderProxyProvider(),
            )
        imageCapture.screenFlash = MockScreenFlash().apply { setApplyCompletedInstantly(false) }

        (cameraFront.cameraControl as FakeCameraControl).screenFlash?.apply(0L, listener)
        imageCapture.unbindFromCamera(cameraFront)

        listener.awaitComplete(3000)
        assertThat(listener.getCompleteCount()).isEqualTo(1)
    }

    @Test
    fun imageCaptureUnboundAndListenerCompleted_cameraControlListenerCompletedOnlyOnce() {
        val listener = MockScreenFlashListener()
        val imageCapture =
            bindImageCapture(
                cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA,
                imageReaderProxyProvider = getFakeImageReaderProxyProvider(),
            )
        imageCapture.screenFlash = MockScreenFlash().apply { setApplyCompletedInstantly(false) }

        (cameraFront.cameraControl as FakeCameraControl).screenFlash?.apply(0L, listener)
        imageCapture.unbindFromCamera(cameraFront)
        (imageCapture.screenFlash as MockScreenFlash).lastApplyListener?.onCompleted()

        listener.awaitComplete(3000)
        assertThat(listener.getCompleteCount()).isEqualTo(1)
    }

    @Test
    fun canSetPostviewEnabled() {
        val imageCapture = ImageCapture.Builder().setPostviewEnabled(true).build()

        assertThat((imageCapture.currentConfig as ImageCaptureConfig).isPostviewEnabled).isTrue()
    }

    @Test
    fun canSetPostviewResolutionSelector() {
        val resolutionSelector = ResolutionSelector.Builder().build()
        val imageCapture =
            ImageCapture.Builder().setPostviewResolutionSelector(resolutionSelector).build()

        assertThat((imageCapture.currentConfig as ImageCaptureConfig).postviewResolutionSelector)
            .isSameInstanceAs(resolutionSelector)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun useMaximumSize_whenNotSettingPostviewResolutioSelector() {
        val cameraInfo = camera.cameraInfoInternal as FakeCameraInfoInternal
        cameraInfo.setCameraExtensionCapabilities(
            CameraExtensionMode.BOKEH,
            FakeCameraExtensionCapabilities(
                isPostviewSupported = true,
                postviewSizes =
                    mapOf(
                        FakeCameraExtensionCapabilities.CaptureConfig(
                            FakeCameraDeviceSurfaceManager.MAX_OUTPUT_SIZE,
                            ImageFormat.JPEG,
                        ) to setOf(Size(1920, 1080), Size(640, 480))
                    ),
            ),
        )
        val imageCapture = ImageCapture.Builder().setPostviewEnabled(true).build()

        cameraUseCaseAdapter =
            CameraUtil.createCameraUseCaseAdapter(
                ApplicationProvider.getApplicationContext(),
                CameraSelector.DEFAULT_BACK_CAMERA,
                FakeCameraConfig(
                    extensionMode = CameraExtensionMode.BOKEH,
                    postviewSupported = true,
                ),
            )
        cameraUseCaseAdapter.addUseCases(listOf(imageCapture))
        assertThat(imageCapture.imagePipeline!!.postviewSettings!!.resolution)
            .isEqualTo(Size(1920, 1080))
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun postviewResolutioSelectorCanWork() {
        val cameraInfo = camera.cameraInfoInternal as FakeCameraInfoInternal
        cameraInfo.setCameraExtensionCapabilities(
            CameraExtensionMode.BOKEH,
            FakeCameraExtensionCapabilities(
                isPostviewSupported = true,
                postviewSizes =
                    mapOf(
                        FakeCameraExtensionCapabilities.CaptureConfig(
                            FakeCameraDeviceSurfaceManager.MAX_OUTPUT_SIZE,
                            ImageFormat.JPEG,
                        ) to setOf(Size(4000, 3000), Size(1920, 1080))
                    ),
            ),
        )
        val resolutionSelector =
            ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                .build()

        val imageCapture =
            ImageCapture.Builder()
                .setPostviewEnabled(true)
                .setPostviewResolutionSelector(resolutionSelector)
                .build()

        cameraUseCaseAdapter =
            CameraUtil.createCameraUseCaseAdapter(
                ApplicationProvider.getApplicationContext(),
                CameraSelector.DEFAULT_BACK_CAMERA,
                FakeCameraConfig(
                    extensionMode = CameraExtensionMode.BOKEH,
                    postviewSupported = true,
                ),
            )

        cameraUseCaseAdapter.addUseCases(listOf(imageCapture))
        assertThat(imageCapture.imagePipeline!!.postviewSettings!!.resolution)
            .isEqualTo(Size(1920, 1080))
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun throwException_whenPostviewResolutionSelectorCannotSelectSize() {
        val cameraInfo = camera.cameraInfoInternal as FakeCameraInfoInternal
        cameraInfo.setCameraExtensionCapabilities(
            CameraExtensionMode.BOKEH,
            FakeCameraExtensionCapabilities(
                isPostviewSupported = true,
                postviewSizes =
                    mapOf(
                        FakeCameraExtensionCapabilities.CaptureConfig(
                            FakeCameraDeviceSurfaceManager.MAX_OUTPUT_SIZE,
                            ImageFormat.JPEG,
                        ) to setOf(Size(1920, 1080))
                    ),
            ),
        )
        val resolutionSelector =
            ResolutionSelector.Builder().setResolutionFilter({ _, _ -> emptyList() }).build()
        val imageCapture =
            ImageCapture.Builder()
                .setPostviewEnabled(true)
                .setPostviewResolutionSelector(resolutionSelector)
                .build()

        cameraUseCaseAdapter =
            CameraUtil.createCameraUseCaseAdapter(
                ApplicationProvider.getApplicationContext(),
                CameraSelector.DEFAULT_BACK_CAMERA,
                FakeCameraConfig(
                    extensionMode = CameraExtensionMode.BOKEH,
                    postviewSupported = true,
                ),
            )

        // the CameraException will be converted to IllegalArgumentException in camera-lifecycle.
        assertThrows(CameraUseCaseAdapter.CameraException::class.java) {
            cameraUseCaseAdapter.addUseCases(listOf(imageCapture))
        }
    }

    @Test
    fun dynamicRange_isSetToSdrByDefault_whenImageCaptureBoundWithDefaultConfig() {
        val imageCapture = ImageCapture.Builder().build()

        imageCapture.bindToCamera(
            FakeCamera(),
            null,
            null,
            imageCapture.getDefaultConfig(true, FakeUseCaseConfigFactory()),
        )

        assertThat(imageCapture.currentConfig.dynamicRange).isEqualTo(DynamicRange.SDR)
    }

    @Test
    fun dynamicRange_isSetToUnspecified_whenUltraHdrFeatureIsSetButImageCaptureNotBoundYet() {
        val imageCapture = ImageCapture.Builder().build()

        imageCapture.featureGroup = setOf(IMAGE_ULTRA_HDR)

        assertThat(imageCapture.currentConfig.dynamicRange).isEqualTo(DynamicRange.UNSPECIFIED)
    }

    @Test
    fun dynamicRange_isSetToUnspecified_whenUltraHdrFeatureIsSetAndImageCaptureBoundWithDefaults() {
        val imageCapture = ImageCapture.Builder().build()

        imageCapture.featureGroup = setOf(IMAGE_ULTRA_HDR)

        imageCapture.bindToCamera(
            FakeCamera(),
            null,
            null,
            imageCapture.getDefaultConfig(true, FakeUseCaseConfigFactory()),
        )

        assertThat(imageCapture.currentConfig.dynamicRange).isEqualTo(DynamicRange.UNSPECIFIED)
    }

    @Test
    fun setTargetRotationByRotationProvider_rotationIsUpdated() {
        // Arrange.
        val imageCapture = ImageCapture.Builder().build()
        val rotationProvider = RotationProvider(ApplicationProvider.getApplicationContext(), true)
        imageCapture.setRotationProvider(rotationProvider)

        cameraUseCaseAdapter =
            CameraUtil.createCameraUseCaseAdapter(
                ApplicationProvider.getApplicationContext(),
                CameraSelector.DEFAULT_BACK_CAMERA,
            )

        cameraUseCaseAdapter.addUseCases(listOf(imageCapture))

        // Act.
        rotationProvider.updateOrientationForTesting(180)
        shadowOf(getMainLooper()).idle()

        // Assert.
        assertThat(imageCapture.targetRotation).isEqualTo(Surface.ROTATION_180)
    }

    @Test
    fun takePictureInMemoryWithRawJpeg_doesNotThrowException() {
        // Arrange.
        val imageCapture = bindImageCaptureWithRawJpegSupport()

        // Act & Assert.
        // Should not throw IllegalArgumentException for in-memory RAW_JPEG capture
        imageCapture.takePicture(executor, onImageCapturedCallback)
    }

    @Test
    fun takePictureToFileWithRawJpegButOnlyOneOption_throwException() {
        // Arrange.
        val imageCapture = bindImageCaptureWithRawJpegSupport()
        val options = ImageCapture.OutputFileOptions.Builder(File("fake_path")).build()

        // Act & Assert.
        assertThrows(IllegalArgumentException::class.java) {
            imageCapture.takePicture(options, executor, onImageSavedCallback)
        }
    }

    @Test
    fun takePictureToFileWithJpegButTwoOptions_throwException() {
        // Arrange.
        // Default format is JPEG
        val imageCapture = bindImageCapture()
        val options1 = ImageCapture.OutputFileOptions.Builder(File("fake_path1")).build()
        val options2 = ImageCapture.OutputFileOptions.Builder(File("fake_path2")).build()

        // Act & Assert.
        assertThrows(IllegalArgumentException::class.java) {
            imageCapture.takePicture(options1, options2, executor, onImageSavedCallback)
        }
    }

    private fun bindImageCaptureWithRawJpegSupport(): ImageCapture {
        val imageCapture = ImageCapture.Builder().setOutputFormat(OUTPUT_FORMAT_RAW_JPEG).build()

        val fakeManager = FakeCameraDeviceSurfaceManager()
        fakeManager.setValidSurfaceCombos(
            setOf(
                listOf(
                    INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                    ImageFormat.JPEG,
                    ImageFormat.RAW_SENSOR,
                )
            )
        )
        val fakeCameraInfo =
            FakeCameraInfoInternal(
                    StreamSpecsCalculatorImpl(FakeUseCaseConfigFactory(), fakeManager)
                )
                .apply {
                    setSupportedResolutions(ImageFormat.PRIVATE, listOf())
                    setSupportedResolutions(ImageFormat.JPEG, listOf())
                    setSupportedResolutions(ImageFormat.RAW_SENSOR, listOf())
                    setAvailableCapabilities(
                        setOf(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
                    )
                }
        val useCaseConfigFactory = FakeUseCaseConfigFactory()
        cameraUseCaseAdapter =
            CameraUseCaseAdapter(
                FakeCamera(FakeCameraControl(), fakeCameraInfo),
                FakeCameraCoordinator(),
                StreamSpecsCalculatorImpl(useCaseConfigFactory, fakeManager),
                useCaseConfigFactory,
            )
        cameraUseCaseAdapter.addUseCases(listOf(imageCapture))
        return imageCapture
    }

    private fun bindImageCapture(
        captureMode: Int = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
        viewPort: ViewPort? = null,
        // Set non jpg format so it doesn't trigger the exif code path.
        bufferFormat: Int = ImageFormat.YUV_420_888,
        imageReaderProxyProvider: ImageReaderProxyProvider? = null,
        extensionMode: Int = CameraExtensionMode.NONE,
        cameraSelector: CameraSelector = CameraSelector.DEFAULT_BACK_CAMERA,
    ): ImageCapture {
        // Arrange.
        val imageCapture = createImageCapture(captureMode, bufferFormat, imageReaderProxyProvider)

        val cameraConfig = FakeCameraConfig(extensionMode = extensionMode)
        cameraUseCaseAdapter =
            CameraUtil.createCameraUseCaseAdapter(
                ApplicationProvider.getApplicationContext(),
                cameraSelector,
                cameraConfig,
            )

        cameraUseCaseAdapter.setViewPort(viewPort)
        cameraUseCaseAdapter.addUseCases(Collections.singleton<UseCase>(imageCapture))
        return imageCapture
    }

    @Test
    fun setFlashMode_sameValueDoesNotCallControl() {
        // Arrange
        val fakeCameraControl = FakeCameraControl()
        val fakeCameraInfo = FakeCameraInfoInternal()
        val fakeManager = FakeCameraDeviceSurfaceManager()
        val useCaseConfigFactory = FakeUseCaseConfigFactory()

        val fakeCamera = FakeCamera(fakeCameraControl, fakeCameraInfo)
        cameraUseCaseAdapter =
            CameraUseCaseAdapter(
                fakeCamera,
                FakeCameraCoordinator(),
                StreamSpecsCalculatorImpl(useCaseConfigFactory, fakeManager),
                useCaseConfigFactory,
            )

        // Default flash mode in createImageCapture is ImageCapture.FLASH_MODE_OFF
        val imageCapture = createImageCapture()

        // Act: bind use case
        cameraUseCaseAdapter.addUseCases(listOf(imageCapture))

        // Assert: initial set of flash mode (should be called exactly once during bind)
        assertThat(fakeCameraControl.setFlashModeCallCount).isEqualTo(1)

        // Act: set same flash mode again
        imageCapture.setFlashMode(ImageCapture.FLASH_MODE_OFF)

        // Assert: should still be called exactly once (no redundant calls)
        assertThat(fakeCameraControl.setFlashModeCallCount).isEqualTo(1)

        // Act: set a different flash mode
        imageCapture.setFlashMode(ImageCapture.FLASH_MODE_ON)

        // Assert: should be called again (total count 2)
        assertThat(fakeCameraControl.setFlashModeCallCount).isEqualTo(2)
    }

    @Test
    fun ultraHighResolutionSensorEnabled_defaultsFalseAndCanBeEnabled() {
        assertThat(ImageCapture.Builder().build().isUltraHighResolutionSensorEnabled).isFalse()
        assertThat(
                ImageCapture.Builder()
                    .setUltraHighResolutionSensorEnabled(true)
                    .build()
                    .isUltraHighResolutionSensorEnabled
            )
            .isTrue()
    }

    @androidx.annotation.OptIn(ExperimentalZeroShutterLag::class)
    @Test
    fun bindImageCapture_withUltraHighResolutionAndZsl_disablesZslAndSkipsAddZslConfig() {
        val fakeCameraControl = FakeCameraControl()
        val ultraHighSize = Size(8000, 6000)
        val fakeCameraInfo =
            FakeCameraInfoInternal().apply {
                isUltraHighResolutionSensorSupported = true
                setSupportedUltraHighResolutions(ImageFormat.JPEG, listOf(ultraHighSize))
            }
        val fakeManager =
            FakeCameraDeviceSurfaceManager().apply {
                setSuggestedStreamSpec(
                    fakeCameraInfo.cameraId,
                    ImageCaptureConfig::class.java,
                    StreamSpec.builder(ultraHighSize).build(),
                )
            }
        val useCaseConfigFactory = FakeUseCaseConfigFactory()
        cameraUseCaseAdapter =
            CameraUseCaseAdapter(
                FakeCamera(fakeCameraControl, fakeCameraInfo),
                FakeCameraCoordinator(),
                StreamSpecsCalculatorImpl(useCaseConfigFactory, fakeManager),
                useCaseConfigFactory,
            )

        val imageCapture =
            ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG)
                .setUltraHighResolutionSensorEnabled(true)
                .setIoExecutor(mainThreadExecutor())
                .setCaptureOptionUnpacker { _: UseCaseConfig<*>?, _: CaptureConfig.Builder? -> }
                .setSessionOptionUnpacker { _: Size, _: UseCaseConfig<*>?, _: SessionConfig.Builder?
                    ->
                }
                .build()

        cameraUseCaseAdapter.addUseCases(listOf(imageCapture))

        assertThat(imageCapture.isUltraHighResolutionSensorEnabled).isTrue()
        assertThat(imageCapture.currentConfig.isZslDisabled(false)).isTrue()
        assertThat(fakeCameraControl.isZslConfigAdded).isFalse()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun postview_withNativeExtensionMode_usesCameraExtensionCapabilities() {
        val cameraInfo = camera.cameraInfoInternal as FakeCameraInfoInternal
        cameraInfo.setCameraExtensionCapabilities(
            CameraExtensionMode.BOKEH,
            FakeCameraExtensionCapabilities(
                isPostviewSupported = true,
                postviewSizes =
                    mapOf(
                        FakeCameraExtensionCapabilities.CaptureConfig(
                            FakeCameraDeviceSurfaceManager.MAX_OUTPUT_SIZE,
                            ImageFormat.JPEG,
                        ) to setOf(Size(1920, 1080), Size(640, 480))
                    ),
            ),
        )
        val imageCapture = ImageCapture.Builder().setPostviewEnabled(true).build()
        cameraUseCaseAdapter =
            CameraUtil.createCameraUseCaseAdapter(
                ApplicationProvider.getApplicationContext(),
                CameraSelector.DEFAULT_BACK_CAMERA,
                FakeCameraConfig(
                    extensionMode = CameraExtensionMode.BOKEH,
                    postviewSupported = true,
                ),
            )

        cameraUseCaseAdapter.addUseCases(listOf(imageCapture))

        assertThat(imageCapture.imagePipeline!!.postviewSettings!!.resolution)
            .isEqualTo(Size(1920, 1080))
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun postview_withNativeExtensionMode_postviewNotSupported_returnsNull() {
        val cameraInfo = camera.cameraInfoInternal as FakeCameraInfoInternal
        cameraInfo.setCameraExtensionCapabilities(
            CameraExtensionMode.BOKEH,
            FakeCameraExtensionCapabilities(
                isPostviewSupported = true,
                postviewSizes =
                    mapOf(
                        FakeCameraExtensionCapabilities.CaptureConfig(
                            FakeCameraDeviceSurfaceManager.MAX_OUTPUT_SIZE,
                            ImageFormat.JPEG,
                        ) to setOf(Size(1920, 1080))
                    ),
            ),
        )
        val rejectingSelector =
            ResolutionSelector.Builder().setResolutionFilter { _, _ -> emptyList() }.build()
        val imageCapture =
            ImageCapture.Builder()
                .setPostviewEnabled(true)
                .setPostviewResolutionSelector(rejectingSelector)
                .build()
        cameraUseCaseAdapter =
            CameraUtil.createCameraUseCaseAdapter(
                ApplicationProvider.getApplicationContext(),
                CameraSelector.DEFAULT_BACK_CAMERA,
                FakeCameraConfig(
                    extensionMode = CameraExtensionMode.BOKEH,
                    postviewSupported = false,
                ),
            )

        cameraUseCaseAdapter.addUseCases(listOf(imageCapture))

        assertThat(imageCapture.imagePipeline!!.postviewSettings).isNull()
    }

    @Test
    fun getRealtimeCaptureLatencyEstimate_withNativeExtensionMode_delegatesToCameraControl() {
        val fakeControl = camera.cameraControlInternal as FakeCameraControl
        fakeControl.realtimeCaptureLatency = Pair(150L, 300L)

        val imageCapture = ImageCapture.Builder().build()
        cameraUseCaseAdapter =
            CameraUtil.createCameraUseCaseAdapter(
                ApplicationProvider.getApplicationContext(),
                CameraSelector.DEFAULT_BACK_CAMERA,
                FakeCameraConfig(extensionMode = CameraExtensionMode.NIGHT),
            )
        cameraUseCaseAdapter.addUseCases(listOf(imageCapture))

        val estimate = imageCapture.realtimeCaptureLatencyEstimate
        assertThat(estimate.captureLatencyMillis).isEqualTo(150L)
        assertThat(estimate.processingLatencyMillis).isEqualTo(300L)
    }

    @Test
    fun getRealtimeCaptureLatencyEstimate_withNativeExtensionModeAndNullControlLatency_returnsUndefined() {
        val fakeControl = camera.cameraControlInternal as FakeCameraControl
        fakeControl.realtimeCaptureLatency = null

        val imageCapture = ImageCapture.Builder().build()
        cameraUseCaseAdapter =
            CameraUtil.createCameraUseCaseAdapter(
                ApplicationProvider.getApplicationContext(),
                CameraSelector.DEFAULT_BACK_CAMERA,
                FakeCameraConfig(extensionMode = CameraExtensionMode.NIGHT),
            )
        cameraUseCaseAdapter.addUseCases(listOf(imageCapture))

        assertThat(imageCapture.realtimeCaptureLatencyEstimate)
            .isEqualTo(ImageCaptureLatencyEstimate.UNDEFINED_IMAGE_CAPTURE_LATENCY)
    }

    @Test
    fun bindImageCapture_withNativeExtensionMode_rejectsNonJpegBufferFormat() {
        val imageCapture = createImageCapture(bufferFormat = ImageFormat.YUV_420_888)
        cameraUseCaseAdapter =
            CameraUtil.createCameraUseCaseAdapter(
                ApplicationProvider.getApplicationContext(),
                CameraSelector.DEFAULT_BACK_CAMERA,
                FakeCameraConfig(extensionMode = CameraExtensionMode.HDR),
            )

        assertThrows(CameraUseCaseAdapter.CameraException::class.java) {
            cameraUseCaseAdapter.addUseCases(listOf(imageCapture))
        }
    }

    @Test
    fun bindImageCapture_withNativeExtensionMode_imagePipelineExpectsNoMetadata() {
        val imageCapture = createImageCapture(bufferFormat = ImageFormat.JPEG)
        cameraUseCaseAdapter =
            CameraUtil.createCameraUseCaseAdapter(
                ApplicationProvider.getApplicationContext(),
                CameraSelector.DEFAULT_BACK_CAMERA,
                FakeCameraConfig(extensionMode = CameraExtensionMode.NIGHT),
            )

        cameraUseCaseAdapter.addUseCases(listOf(imageCapture))

        assertThat(requireNotNull(imageCapture.imagePipeline).expectsMetadata()).isFalse()
        // Non-virtual extension cameras must keep the isVirtualCamera pipeline-recreation guard.
        assertThrows(IllegalStateException::class.java) {
            imageCapture.updateSuggestedStreamSpec(StreamSpec.builder(resolution).build(), null)
        }
    }

    @Test
    fun onSessionStop_withInFlightExtensionCapture_recreatesPipelineAndIsolatesLateBuffer() {
        val createdReaders = mutableListOf<FakeImageReaderProxy>()
        val imageCapture =
            createImageCapture(
                bufferFormat = ImageFormat.JPEG,
                imageReaderProxyProvider = { width, height, imageFormat, queueDepth, usage ->
                    FakeImageReaderProxy.newInstance(width, height, imageFormat, queueDepth, usage)
                        .also { createdReaders.add(it) }
                },
            )
        cameraUseCaseAdapter =
            CameraUtil.createCameraUseCaseAdapter(
                ApplicationProvider.getApplicationContext(),
                CameraSelector.DEFAULT_BACK_CAMERA,
                FakeCameraConfig(extensionMode = CameraExtensionMode.NIGHT),
            )
        cameraUseCaseAdapter.addUseCases(listOf(imageCapture))
        val oldPipeline = requireNotNull(imageCapture.imagePipeline)
        val oldDeferrableSurface = imageCapture.sessionConfig.surfaces.single()
        val oldSurface = oldDeferrableSurface.surface.get()
        assertThat(createdReaders).hasSize(1)
        val oldReader = createdReaders[0]
        // Simulate Camera2 holding the old surface open while the prior session drains.
        oldDeferrableSurface.incrementUseCount()
        try {
            var firstError: ImageCaptureException? = null
            imageCapture.takePicture(
                mainThreadExecutor(),
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onError(exception: ImageCaptureException) {
                        firstError = exception
                    }
                },
            )
            flushAll()
            assertThat(imageCapture.takePictureManager.hasCapturingRequest()).isTrue()

            // Act: interrupt the in-flight extension capture via session stop.
            imageCapture.onSessionStop()
            flushAll()

            // Assert: aborted request fails, pipeline/surface recreated, old reader
            // deferred-closed.
            assertThat(firstError?.imageCaptureError).isEqualTo(ImageCapture.ERROR_CAMERA_CLOSED)
            assertThat(imageCapture.imagePipeline).isNotSameInstanceAs(oldPipeline)
            val newSurface = imageCapture.sessionConfig.surfaces.single().surface.get()
            assertThat(newSurface).isNotEqualTo(oldSurface)
            assertTakePictureManagerHasTheSameSurface(imageCapture)
            assertThat(createdReaders).hasSize(2)
            assertThat(oldReader.isClosed).isFalse()

            // Start a second capture after resume and deliver a late buffer while oldReader is
            // still open with its listener attached.
            var secondCapturedImage: ImageProxy? = null
            var secondError: ImageCaptureException? = null
            imageCapture.takePicture(
                mainThreadExecutor(),
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        secondCapturedImage = image
                    }

                    override fun onError(exception: ImageCaptureException) {
                        secondError = exception
                    }
                },
            )
            flushAll()
            assertThat(imageCapture.takePictureManager.hasCapturingRequest()).isTrue()

            oldReader.triggerImageAvailable(TagBundle.emptyBundle(), 100L)
            flushAll()

            // Late buffer from the aborted session must be discarded without affecting capture #2.
            assertThat(secondCapturedImage).isNull()
            assertThat(secondError).isNull()
            assertThat(imageCapture.takePictureManager.hasCapturingRequest()).isTrue()
        } finally {
            oldDeferrableSurface.decrementUseCount()
            flushAll()
        }
        // Once Camera2 releases the old surface, the old reader closes cleanly.
        assertThat(oldReader.isClosed).isTrue()
    }

    @Test
    fun onSessionStop_withoutInFlightExtensionCapture_keepsPipeline() {
        val imageCapture = createImageCapture(bufferFormat = ImageFormat.JPEG)
        cameraUseCaseAdapter =
            CameraUtil.createCameraUseCaseAdapter(
                ApplicationProvider.getApplicationContext(),
                CameraSelector.DEFAULT_BACK_CAMERA,
                FakeCameraConfig(extensionMode = CameraExtensionMode.NIGHT),
            )
        cameraUseCaseAdapter.addUseCases(listOf(imageCapture))
        val oldPipeline = requireNotNull(imageCapture.imagePipeline)
        val oldSurface = imageCapture.sessionConfig.surfaces.single().surface.get()

        imageCapture.onSessionStop()
        flushAll()

        assertThat(imageCapture.imagePipeline).isSameInstanceAs(oldPipeline)
        assertThat(imageCapture.sessionConfig.surfaces.single().surface.get()).isEqualTo(oldSurface)
    }

    @Test
    fun onSessionStop_withInFlightNonExtensionCapture_keepsPipeline() {
        val imageCapture =
            bindImageCapture(
                ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                imageReaderProxyProvider = getFakeImageReaderProxyProvider(),
            )
        val oldPipeline = requireNotNull(imageCapture.imagePipeline)
        val oldSurface = imageCapture.sessionConfig.surfaces.single().surface.get()
        imageCapture.takePicture(mainThreadExecutor(), onImageCapturedCallback)
        flushAll()
        assertThat(imageCapture.takePictureManager.hasCapturingRequest()).isTrue()

        imageCapture.onSessionStop()
        flushAll()

        assertThat(imageCapture.imagePipeline).isSameInstanceAs(oldPipeline)
        assertThat(imageCapture.sessionConfig.surfaces.single().surface.get()).isEqualTo(oldSurface)
    }

    @Test
    fun onSessionStop_whenAnotherAdapterEnablesExtension_keepsNonExtensionPipeline() {
        val nonExtImageCapture = createImageCapture(bufferFormat = ImageFormat.JPEG)
        cameraUseCaseAdapter =
            CameraUtil.createCameraUseCaseAdapter(
                ApplicationProvider.getApplicationContext(),
                CameraSelector.DEFAULT_BACK_CAMERA,
            )
        cameraUseCaseAdapter.addUseCases(listOf(nonExtImageCapture))
        val oldPipeline = requireNotNull(nonExtImageCapture.imagePipeline)
        assertThat(oldPipeline.expectsMetadata()).isTrue()
        nonExtImageCapture.takePicture(mainThreadExecutor(), onImageCapturedCallback)
        flushAll()
        assertThat(nonExtImageCapture.takePictureManager.hasCapturingRequest()).isTrue()

        // Simulate a second LifecycleOwner binding an extension session on the same camera,
        // which overwrites shared CameraInternal.extendedConfig before the first adapter stops.
        val extensionAdapter =
            CameraUtil.createCameraUseCaseAdapter(
                ApplicationProvider.getApplicationContext(),
                CameraSelector.DEFAULT_BACK_CAMERA,
                FakeCameraConfig(extensionMode = CameraExtensionMode.NIGHT),
            )
        try {
            extensionAdapter.addUseCases(
                listOf(createImageCapture(bufferFormat = ImageFormat.JPEG))
            )
            nonExtImageCapture.onSessionStop()
            flushAll()

            assertThat(nonExtImageCapture.imagePipeline).isSameInstanceAs(oldPipeline)
            assertThat(requireNotNull(nonExtImageCapture.imagePipeline).expectsMetadata()).isTrue()
        } finally {
            extensionAdapter.removeAllUseCases()
            flushAll()
        }
    }

    @Test
    fun onSessionStop_whenAnotherAdapterDisablesExtension_stillRecreatesExtensionPipeline() {
        val extImageCapture = createImageCapture(bufferFormat = ImageFormat.JPEG)
        cameraUseCaseAdapter =
            CameraUtil.createCameraUseCaseAdapter(
                ApplicationProvider.getApplicationContext(),
                CameraSelector.DEFAULT_BACK_CAMERA,
                FakeCameraConfig(extensionMode = CameraExtensionMode.NIGHT),
            )
        cameraUseCaseAdapter.addUseCases(listOf(extImageCapture))
        val oldPipeline = requireNotNull(extImageCapture.imagePipeline)
        assertThat(oldPipeline.expectsMetadata()).isFalse()
        extImageCapture.takePicture(mainThreadExecutor(), onImageCapturedCallback)
        flushAll()
        assertThat(extImageCapture.takePictureManager.hasCapturingRequest()).isTrue()

        // Simulate a second LifecycleOwner binding a non-extension session on the same camera,
        // overwriting shared CameraInternal.extendedConfig before the extension adapter stops.
        val nonExtensionAdapter =
            CameraUtil.createCameraUseCaseAdapter(
                ApplicationProvider.getApplicationContext(),
                CameraSelector.DEFAULT_BACK_CAMERA,
            )
        try {
            nonExtensionAdapter.addUseCases(
                listOf(createImageCapture(bufferFormat = ImageFormat.JPEG))
            )
            extImageCapture.onSessionStop()
            flushAll()

            assertThat(extImageCapture.imagePipeline).isNotSameInstanceAs(oldPipeline)
            assertThat(requireNotNull(extImageCapture.imagePipeline).expectsMetadata()).isFalse()
        } finally {
            nonExtensionAdapter.removeAllUseCases()
            flushAll()
        }
    }

    @Test
    fun onSessionStop_reentrantTakePictureInSynchronousOnError_targetsRecreatedPipeline() {
        val createdReaders = mutableListOf<FakeImageReaderProxy>()
        val imageCapture =
            createImageCapture(
                bufferFormat = ImageFormat.JPEG,
                imageReaderProxyProvider = { width, height, imageFormat, queueDepth, usage ->
                    FakeImageReaderProxy.newInstance(width, height, imageFormat, queueDepth, usage)
                        .also { createdReaders.add(it) }
                },
            )
        cameraUseCaseAdapter =
            CameraUtil.createCameraUseCaseAdapter(
                ApplicationProvider.getApplicationContext(),
                CameraSelector.DEFAULT_BACK_CAMERA,
                FakeCameraConfig(extensionMode = CameraExtensionMode.NIGHT),
            )
        cameraUseCaseAdapter.addUseCases(listOf(imageCapture))
        val oldPipeline = requireNotNull(imageCapture.imagePipeline)

        var firstError: ImageCaptureException? = null
        var secondError: ImageCaptureException? = null
        imageCapture.takePicture(
            CameraXExecutors.directExecutor(),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onError(exception: ImageCaptureException) {
                    firstError = exception
                    // Synchronously retry inside onError during onSessionStop().
                    imageCapture.takePicture(
                        mainThreadExecutor(),
                        object : ImageCapture.OnImageCapturedCallback() {
                            override fun onError(exception: ImageCaptureException) {
                                secondError = exception
                            }
                        },
                    )
                }
            },
        )
        flushAll()
        assertThat(imageCapture.takePictureManager.hasCapturingRequest()).isTrue()

        imageCapture.onSessionStop()
        flushAll()

        assertThat(firstError?.imageCaptureError).isEqualTo(ImageCapture.ERROR_CAMERA_CLOSED)
        assertThat(imageCapture.imagePipeline).isNotSameInstanceAs(oldPipeline)
        assertThat(createdReaders).hasSize(2)
        assertThat(imageCapture.takePictureManager.hasCapturingRequest()).isTrue()

        // Failing the re-entrant request via camera control must reach the recreated pipeline and
        // clear mCapturingRequest rather than wedging TakePictureManager.
        (camera.cameraControlInternal as FakeCameraControl).completeAllCaptureRequests(
            CaptureResult.cancelledResult()
        )
        flushAll()

        assertThat(secondError?.imageCaptureError).isEqualTo(ImageCapture.ERROR_CAMERA_CLOSED)
        assertThat(imageCapture.takePictureManager.hasCapturingRequest()).isFalse()
    }

    private fun createImageCapture(
        captureMode: Int = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
        // Set non jpg format by default so it doesn't trigger the exif code path.
        bufferFormat: Int = ImageFormat.YUV_420_888,
        imageReaderProxyProvider: ImageReaderProxyProvider? = null,
    ): ImageCapture {
        val builder =
            ImageCapture.Builder()
                .setTargetRotation(Surface.ROTATION_0)
                .setCaptureMode(captureMode)
                .setFlashMode(ImageCapture.FLASH_MODE_OFF)
                .setIoExecutor(mainThreadExecutor())
                .setCaptureOptionUnpacker { _: UseCaseConfig<*>?, _: CaptureConfig.Builder? -> }
                .setSessionOptionUnpacker { _: Size, _: UseCaseConfig<*>?, _: SessionConfig.Builder?
                    ->
                }

        builder.setBufferFormat(bufferFormat)
        if (imageReaderProxyProvider != null) {
            builder.setImageReaderProxyProvider(imageReaderProxyProvider)
        }
        return builder.build()
    }

    private fun getFakeImageReaderProxyProvider(): ImageReaderProxyProvider {
        return ImageReaderProxyProvider { width, height, imageFormat, queueDepth, usage ->
            fakeImageReaderProxy =
                FakeImageReaderProxy.newInstance(width, height, imageFormat, queueDepth, usage)
            fakeImageReaderProxy!!
        }
    }

    private fun flushHandler(handler: Handler?) {
        (Shadow.extract<Any>(handler!!.looper) as ShadowLooper).idle()
    }

    private fun provideFakeImageData() {
        // Send fake image.
        fakeImageReaderProxy?.triggerImageAvailable(TagBundle.create(Pair("TagBundleKey", 0)), 0)
        flushAll()
    }

    private fun flushAll() {
        flushHandler(callbackHandler)
        shadowOf(getMainLooper()).idle()
    }
}
