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

package androidx.camera.core.internal

import android.graphics.ImageFormat.JPEG
import android.graphics.ImageFormat.JPEG_R
import android.graphics.ImageFormat.RAW_SENSOR
import android.graphics.Matrix
import android.graphics.Rect
import android.os.Build
import android.os.Looper.getMainLooper
import android.util.Range
import android.util.Rational
import android.util.Size
import android.view.Surface
import androidx.annotation.RequiresApi
import androidx.camera.camera2.impl.Camera2ImplConfig
import androidx.camera.camera2.internal.StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraControl
import androidx.camera.core.CameraEffect
import androidx.camera.core.CameraEffect.IMAGE_CAPTURE
import androidx.camera.core.CameraEffect.PREVIEW
import androidx.camera.core.CameraEffect.VIDEO_CAPTURE
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.CompositionSettings
import androidx.camera.core.DynamicRange
import androidx.camera.core.DynamicRange.HDR_UNSPECIFIED_10_BIT
import androidx.camera.core.DynamicRange.HLG_10_BIT
import androidx.camera.core.DynamicRange.SDR
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.FocusMeteringAction.FLAG_AE
import androidx.camera.core.FocusMeteringAction.FLAG_AF
import androidx.camera.core.FocusMeteringAction.FLAG_AWB
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.TorchState
import androidx.camera.core.UseCase
import androidx.camera.core.ViewPort
import androidx.camera.core.concurrent.CameraCoordinator
import androidx.camera.core.featuregroup.GroupableFeature.Companion.FPS_60
import androidx.camera.core.featuregroup.GroupableFeature.Companion.HDR_HLG10
import androidx.camera.core.featuregroup.GroupableFeature.Companion.IMAGE_ULTRA_HDR
import androidx.camera.core.featuregroup.GroupableFeature.Companion.PREVIEW_STABILIZATION
import androidx.camera.core.featuregroup.impl.ResolvedFeatureGroup
import androidx.camera.core.impl.AdapterCameraControl
import androidx.camera.core.impl.AdapterCameraInfo
import androidx.camera.core.impl.AdapterCameraInternal
import androidx.camera.core.impl.AttachedSurfaceInfo
import androidx.camera.core.impl.CameraConfig
import androidx.camera.core.impl.CameraConfigs
import androidx.camera.core.impl.CameraDeviceSurfaceManager
import androidx.camera.core.impl.CameraExtensionMode
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.CameraInternal
import androidx.camera.core.impl.CameraMode
import androidx.camera.core.impl.Config
import androidx.camera.core.impl.ForwardingCameraInfo
import androidx.camera.core.impl.Identifier
import androidx.camera.core.impl.ImageCaptureConfig
import androidx.camera.core.impl.ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE
import androidx.camera.core.impl.ImageOutputConfig
import androidx.camera.core.impl.MutableOptionsBundle
import androidx.camera.core.impl.OptionsBundle
import androidx.camera.core.impl.PreviewConfig
import androidx.camera.core.impl.SessionConfig.SESSION_TYPE_HIGH_SPEED
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.StreamUseCase
import androidx.camera.core.impl.SurfaceConfig
import androidx.camera.core.impl.SurfaceStreamSpecQueryResult
import androidx.camera.core.impl.UseCaseConfig
import androidx.camera.core.impl.UseCaseConfig.OPTION_IS_STRICT_FRAME_RATE_REQUIRED
import androidx.camera.core.impl.UseCaseConfig.OPTION_SESSION_TYPE
import androidx.camera.core.impl.UseCaseConfig.OPTION_TARGET_FRAME_RATE
import androidx.camera.core.impl.UseCaseConfigFactory
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType
import androidx.camera.core.impl.stabilization.VideoStabilization
import androidx.camera.core.impl.utils.executor.CameraXExecutors.mainThreadExecutor
import androidx.camera.core.internal.CameraUseCaseAdapter.CameraException
import androidx.camera.core.internal.TargetConfig.OPTION_TARGET_NAME
import androidx.camera.core.internal.utils.SizeUtil.RESOLUTION_1080P
import androidx.camera.core.processing.DefaultSurfaceProcessor
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.streamsharing.StreamSharing
import androidx.camera.testing.fakes.FakeCamera
import androidx.camera.testing.fakes.FakeCameraControl
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import androidx.camera.testing.impl.FrameRateUtil.FPS_120_120
import androidx.camera.testing.impl.fakes.FakeCameraConfig
import androidx.camera.testing.impl.fakes.FakeCameraCoordinator
import androidx.camera.testing.impl.fakes.FakeCameraDeviceSurfaceManager
import androidx.camera.testing.impl.fakes.FakeCameraExtensionCapabilities
import androidx.camera.testing.impl.fakes.FakeSurfaceEffect
import androidx.camera.testing.impl.fakes.FakeSurfaceProcessorInternal
import androidx.camera.testing.impl.fakes.FakeUseCase
import androidx.camera.testing.impl.fakes.FakeUseCaseConfig
import androidx.camera.testing.impl.fakes.FakeUseCaseConfigFactory
import androidx.camera.testing.impl.fakes.GrayscaleImageEffect
import androidx.concurrent.futures.await
import androidx.test.filters.SdkSuppress
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.isNull
import org.mockito.Mockito.spy
import org.mockito.Mockito.verify
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadows.ShadowBuild
import org.robolectric.util.ReflectionHelpers

private const val CAMERA_ID = "0"
private const val SECONDARY_CAMERA_ID = "1"
private val FRAME_RATE_30 = Range(30, 30)

/** Unit tests for [CameraUseCaseAdapter]. */
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@org.robolectric.annotation.Config(
    sdk = [org.robolectric.annotation.Config.ALL_SDKS],
    instrumentedPackages = ["androidx.camera.core"],
)
class CameraUseCaseAdapterTest {
    private lateinit var effects: List<CameraEffect>
    private lateinit var executor: ExecutorService
    private lateinit var fakeCameraDeviceSurfaceManager: FakeCameraDeviceSurfaceManager
    private lateinit var fakeCamera: FakeCamera
    private lateinit var fakeSecondaryCamera: FakeCamera
    private lateinit var useCaseConfigFactory: UseCaseConfigFactory
    private lateinit var previewEffect: FakeSurfaceEffect
    private lateinit var videoEffect: FakeSurfaceEffect
    private lateinit var sharedEffect: FakeSurfaceEffect
    private lateinit var cameraCoordinator: CameraCoordinator
    private lateinit var surfaceProcessorInternal: FakeSurfaceProcessorInternal
    private lateinit var fakeCameraControl: FakeCameraControl
    private lateinit var fakeCameraInfo: FakeCameraInfoInternal
    private lateinit var adapter: CameraUseCaseAdapter
    private lateinit var streamSpecsCalculator: StreamSpecsCalculator
    private val imageEffect = GrayscaleImageEffect()
    private val preview = Preview.Builder().build()
    private val video = createFakeVideoCaptureUseCase()
    private val image = ImageCapture.Builder().build()
    private val analysis = ImageAnalysis.Builder().build()
    private val adaptersToDetach = mutableListOf<CameraUseCaseAdapter>()

    @Before
    fun setUp() {
        fakeCameraDeviceSurfaceManager = FakeCameraDeviceSurfaceManager()
        fakeCameraControl = FakeCameraControl()
        useCaseConfigFactory = FakeUseCaseConfigFactory()
        streamSpecsCalculator =
            StreamSpecsCalculatorImpl(useCaseConfigFactory, fakeCameraDeviceSurfaceManager)
        fakeCameraInfo = FakeCameraInfoInternal(streamSpecsCalculator)
        fakeCamera = FakeCamera(CAMERA_ID, fakeCameraControl, fakeCameraInfo)
        val fakeCameraInfo2 = FakeCameraInfoInternal(SECONDARY_CAMERA_ID, streamSpecsCalculator)
        fakeSecondaryCamera = FakeCamera(SECONDARY_CAMERA_ID, fakeCameraControl, fakeCameraInfo2)
        cameraCoordinator = FakeCameraCoordinator()
        executor = Executors.newSingleThreadExecutor()
        surfaceProcessorInternal = FakeSurfaceProcessorInternal(mainThreadExecutor())
        previewEffect = FakeSurfaceEffect(PREVIEW, surfaceProcessorInternal)
        videoEffect = FakeSurfaceEffect(VIDEO_CAPTURE, surfaceProcessorInternal)
        sharedEffect = FakeSurfaceEffect(PREVIEW or VIDEO_CAPTURE, surfaceProcessorInternal)
        effects = listOf(previewEffect, imageEffect, videoEffect)
        adapter = createCameraUseCaseAdapter(fakeCamera)
        DefaultSurfaceProcessor.Factory.setSupplier { surfaceProcessorInternal }
    }

    @After
    fun tearDown() {
        surfaceProcessorInternal.cleanUp()
        executor.shutdown()
        for (adapter in adaptersToDetach) {
            adapter.removeAllUseCases()
        }

        // Process any pending looper updates to prevent leaks
        shadowOf(getMainLooper()).idle()
    }

    @Test
    fun attachTwoPreviews_streamSharingEnabled() {
        // Arrange: bind 2 previews with an ImageCapture. StreamSharing wraps the two previews.
        val preview2 = Preview.Builder().build()
        adapter.addUseCases(setOf(preview, preview2, image))
        // Assert: StreamSharing is used for the two Previews.
        adapter.cameraUseCases.hasExactTypes(StreamSharing::class.java, ImageCapture::class.java)
    }

    @Test
    fun attachTwoPreviewsWithOverlayEffect_streamSharingEnabled() {
        // Arrange: assign an effect with PREVIEW target and OUTPUT_OPTION_ONE_FOR_ALL_TARGETS (like
        // OverlayEffect).
        adapter.effects = listOf(previewEffect)

        // Act: bind 2 previews.
        val preview2 = Preview.Builder().build()
        adapter.addUseCases(setOf(preview, preview2))

        // Assert: StreamSharing is created to share the effect across both Previews.
        val streamSharing = adapter.getStreamSharing()
        assertThat(streamSharing.children).containsExactly(preview, preview2)
        assertThat(streamSharing.effect).isEqualTo(previewEffect)
        assertThat(preview.effect).isNull()
        assertThat(preview2.effect).isNull()
    }

    @Test
    fun previewEffectWithPreviewAndVideoSharing_effectNotAppliedToVideo() {
        // Arrange: an effect that only targets Preview.
        adapter.effects = listOf(previewEffect)

        // Act: bind use cases that can only be supported with StreamSharing for Preview and
        // VideoCapture.
        adapter.addUseCases(setOf(preview, video, image))

        // Assert: the effect is applied to the Preview child, not to the stream that is also
        // shared with VideoCapture.
        val streamSharing = adapter.getStreamSharing()
        assertThat(streamSharing.children).containsExactly(preview, video)
        assertThat(streamSharing.effect).isNull()
        assertThat(preview.effect).isEqualTo(previewEffect)
        assertThat(video.effect).isNull()
    }

    @Test
    fun previewAndVideoEffectsWithSharing_eachChildGetsOwnEffect() {
        // Arrange: different effects for Preview and VideoCapture.
        adapter.effects = listOf(previewEffect, videoEffect)

        // Act: bind use cases that can only be supported with StreamSharing for Preview and
        // VideoCapture.
        adapter.addUseCases(setOf(preview, video, image))

        // Assert: each child gets only its own effect.
        val streamSharing = adapter.getStreamSharing()
        assertThat(streamSharing.children).containsExactly(preview, video)
        assertThat(streamSharing.effect).isNull()
        assertThat(preview.effect).isEqualTo(previewEffect)
        assertThat(video.effect).isEqualTo(videoEffect)
    }

    @Test
    fun previewEffectWithVideoCaptureOnlyUnderExtensions_effectNotAppliedToVideo() {
        // Arrange: enable Extensions (which forces StreamSharing even for VideoCapture alone) and
        // configure an effect targeting only Preview.
        val adapter =
            createCameraUseCaseAdapter(
                fakeCamera,
                createCoexistingRequiredRuleCameraConfig(),
            )
        adapter.effects = listOf(previewEffect)

        // Act: bind only VideoCapture.
        adapter.addUseCases(setOf(video))

        // Assert: the Preview-only effect is not applied to StreamSharing or VideoCapture.
        val streamSharing = adapter.getStreamSharing()
        assertThat(streamSharing.children).containsExactly(video)
        assertThat(streamSharing.effect).isNull()
        assertThat(video.effect).isNull()
    }

    @Test
    fun previewEffectWithMultiplePreviewsAndVideoSharing_effectNotAppliedToVideo() {
        // Arrange: 2 Previews + VideoCapture under forced sharing with a Preview-only effect.
        val preview2 = Preview.Builder().build()
        adapter.effects = listOf(previewEffect)

        // Act: bind use cases that force StreamSharing across Preview1, Preview2, and VideoCapture.
        adapter.addUseCases(setOf(preview, preview2, video, image))

        // Assert: StreamSharing accepts previewEffect via sub-group sharing so Preview children
        // share the effect while VideoCapture stays unaffected.
        val streamSharing = adapter.getStreamSharing()
        assertThat(streamSharing.children).containsExactly(preview, preview2, video)
        assertThat(streamSharing.effect).isNull()
        assertThat(streamSharing.subSharingEffect).isEqualTo(previewEffect)
        assertThat(preview.effect).isNull()
        assertThat(preview2.effect).isNull()
        assertThat(video.effect).isNull()
    }

    @Test
    fun previewEffectWithMultiplePreviewsAndVideoSharing_withVideoEffect_videoGetsOwnEffect() {
        val preview2 = Preview.Builder().build()
        adapter.effects = listOf(previewEffect, videoEffect)

        adapter.addUseCases(setOf(preview, preview2, video, image))

        val streamSharing = adapter.getStreamSharing()
        assertThat(streamSharing.children).containsExactly(preview, preview2, video)
        assertThat(streamSharing.effect).isNull()
        assertThat(streamSharing.subSharingEffect).isEqualTo(previewEffect)
        assertThat(preview.effect).isNull()
        assertThat(preview2.effect).isNull()
        assertThat(video.effect).isEqualTo(videoEffect)
    }

    @Test
    fun previewEffectWithMultiplePreviewsAndVideoSharing_underExtensions_usesSubSharing() {
        val preview2 = Preview.Builder().build()
        val adapter =
            createCameraUseCaseAdapter(
                fakeCamera,
                createCoexistingRequiredRuleCameraConfig(),
            )
        adapter.effects = listOf(previewEffect)

        adapter.addUseCases(setOf(preview, preview2, video))

        val streamSharing = adapter.getStreamSharing()
        assertThat(streamSharing.children).containsExactly(preview, preview2, video)
        assertThat(streamSharing.effect).isNull()
        assertThat(streamSharing.subSharingEffect).isEqualTo(previewEffect)
        assertThat(preview.effect).isNull()
        assertThat(preview2.effect).isNull()
        assertThat(video.effect).isNull()
    }

    @Test
    fun attachOneVideoCapture_streamSharingNotEnabled() {
        adapter.addUseCases(setOf(video, image))
        // Assert: StreamSharing is not bound.
        adapter.cameraUseCases.hasExactTypes(FakeUseCase::class.java, ImageCapture::class.java)
    }

    // 10-bit HDR is only supported on API 33+.
    @org.robolectric.annotation.Config(minSdk = 33)
    @Test
    fun attachHlg10VideoCaptureWithStabilization_onSamsungSm8550_streamSharingForceEnabled() {
        // Arrange: a Samsung Snapdragon 8 Gen 2 device, affected by
        // AbnormalStreamWhenHlg10WithStabilizationQuirk.
        setSamsungSm8550Device()
        val adapter = createCameraUseCaseAdapter(fakeCamera)
        val preview = Preview.Builder().setPreviewStabilizationEnabled(true).build()
        val video = createFakeVideoCaptureUseCase(HLG_10_BIT)

        // Act.
        adapter.addUseCases(setOf(preview, video))

        // Assert: StreamSharing is force enabled so the camera doesn't output HLG10 directly to
        // the encoder surface.
        adapter.cameraUseCases.hasExactTypes(StreamSharing::class.java)
        assertThat(adapter.getStreamSharing().children).containsExactly(preview, video)
    }

    // 10-bit HDR is only supported on API 33+.
    @org.robolectric.annotation.Config(minSdk = 33)
    @Test
    fun attachHlg10VideoCaptureWithoutStabilization_onSamsungSm8550_streamSharingNotEnabled() {
        // Arrange.
        setSamsungSm8550Device()
        val adapter = createCameraUseCaseAdapter(fakeCamera)
        val video = createFakeVideoCaptureUseCase(HLG_10_BIT)

        // Act.
        adapter.addUseCases(setOf(preview, video))

        // Assert: StreamSharing isn't needed without stabilization.
        adapter.cameraUseCases.hasExactTypes(Preview::class.java, FakeUseCase::class.java)
    }

    // 10-bit HDR is only supported on API 33+.
    @org.robolectric.annotation.Config(minSdk = 33)
    @Test
    fun attachHdrVideoCaptureWithDefaultPreview_onSamsung_previewPrefers16x9() {
        // Arrange: a Samsung device, affected by HdrRepeatingRequestFailureQuirk.
        setSamsungDevice()
        val preview = Preview.Builder().build()

        // Act.
        adapter.addUseCases(setOf(preview, createFakeVideoCaptureUseCase(HLG_10_BIT)))

        // Assert.
        assertThat(preview.getPreferredAspectRatio()).isEqualTo(AspectRatio.RATIO_16_9)
    }

    // 10-bit HDR is only supported on API 33+.
    @org.robolectric.annotation.Config(minSdk = 33)
    @Test
    fun attachHdrVideoCaptureWithAppResolutionSelector_onSamsung_previewKeepsAppSetting() {
        // Arrange.
        setSamsungDevice()
        val preview =
            Preview.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setAspectRatioStrategy(
                            AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
                        )
                        .build()
                )
                .build()

        // Act.
        adapter.addUseCases(setOf(preview, createFakeVideoCaptureUseCase(HLG_10_BIT)))

        // Assert.
        assertThat(preview.getPreferredAspectRatio()).isEqualTo(AspectRatio.RATIO_4_3)
    }

    // 10-bit HDR is only supported on API 33+.
    @org.robolectric.annotation.Config(minSdk = 33)
    @Test
    fun attachHdrVideoCaptureWithLegacyTargetAspectRatio_onSamsung_previewKeepsAppSetting() {
        // Arrange.
        setSamsungDevice()
        @Suppress("DEPRECATION")
        val preview = Preview.Builder().setTargetAspectRatio(AspectRatio.RATIO_4_3).build()

        // Act.
        adapter.addUseCases(setOf(preview, createFakeVideoCaptureUseCase(HLG_10_BIT)))

        // Assert: the default resolution selector is removed for the legacy setting.
        assertThat(
                preview.currentConfig.containsOption(ImageOutputConfig.OPTION_RESOLUTION_SELECTOR)
            )
            .isFalse()
    }

    @Test
    fun attachSdrVideoCaptureWithDefaultPreview_onSamsung_previewPrefers4x3() {
        // Arrange.
        setSamsungDevice()
        val preview = Preview.Builder().build()

        // Act.
        adapter.addUseCases(setOf(preview, createFakeVideoCaptureUseCase(SDR)))

        // Assert.
        assertThat(preview.getPreferredAspectRatio()).isEqualTo(AspectRatio.RATIO_4_3)
    }

    // 10-bit HDR is only supported on API 33+.
    @org.robolectric.annotation.Config(minSdk = 33)
    @Test
    fun attachHdrVideoCaptureWith4x3Preview_onSamsung_surfaceProcessingForceEnabled() {
        // Arrange.
        setSamsungDevice()
        val video = createFakeVideoCaptureUseCase(HLG_10_BIT)
        setPreviewAndVideoStreamSpecs(previewResolution = Size(1440, 1080))

        // Act.
        adapter.addUseCases(setOf(Preview.Builder().build(), video))

        // Assert.
        assertThat(video.isSurfaceProcessingForceEnabled()).isTrue()
    }

    // 10-bit HDR is only supported on API 33+.
    @org.robolectric.annotation.Config(minSdk = 33)
    @Test
    fun attachHdrVideoCaptureWith16x9Preview_onSamsung_surfaceProcessingNotForceEnabled() {
        // Arrange.
        setSamsungDevice()
        val video = createFakeVideoCaptureUseCase(HLG_10_BIT)
        setPreviewAndVideoStreamSpecs(previewResolution = Size(1920, 1080))

        // Act.
        adapter.addUseCases(setOf(Preview.Builder().build(), video))

        // Assert.
        assertThat(video.isSurfaceProcessingForceEnabled()).isFalse()
    }

    // 10-bit HDR is only supported on API 33+.
    @org.robolectric.annotation.Config(minSdk = 33)
    @Test
    fun attachHdrVideoCaptureWithoutPreview_onSamsung_surfaceProcessingNotForceEnabled() {
        // Arrange.
        setSamsungDevice()
        val video = createFakeVideoCaptureUseCase(HLG_10_BIT)
        setPreviewAndVideoStreamSpecs(previewResolution = Size(1920, 1080))

        // Act.
        adapter.addUseCases(setOf(video))

        // Assert: the metering repeating stream uses the aspect ratio of the video instead.
        assertThat(video.isSurfaceProcessingForceEnabled()).isFalse()
    }

    // 10-bit HDR is only supported on API 33+.
    @org.robolectric.annotation.Config(minSdk = 33)
    @Test
    fun attachHdrVideoCaptureWith4x3Preview_onOtherDevice_surfaceProcessingNotForceEnabled() {
        // Arrange.
        val video = createFakeVideoCaptureUseCase(HLG_10_BIT)
        setPreviewAndVideoStreamSpecs(previewResolution = Size(1440, 1080))

        // Act.
        adapter.addUseCases(setOf(Preview.Builder().build(), video))

        // Assert.
        assertThat(video.isSurfaceProcessingForceEnabled()).isFalse()
    }

    @Test
    fun attachVideoCaptureWithImageAnalysis_onAffectedDevice_surfaceProcessingForceEnabled() {
        // Arrange: a device affected by VideoEncoderSurfaceWithYuvStreamFailureQuirk.
        setRedmiNote12Device()
        val video = createFakeVideoCaptureUseCase(SDR)

        // Act.
        adapter.addUseCases(setOf(ImageAnalysis.Builder().build(), video))

        // Assert.
        assertThat(video.isSurfaceProcessingForceEnabled()).isTrue()
    }

    @Test
    fun attachVideoCaptureWithoutImageAnalysis_onAffectedDevice_surfaceProcessingNotForceEnabled() {
        // Arrange.
        setRedmiNote12Device()
        val video = createFakeVideoCaptureUseCase(SDR)

        // Act.
        adapter.addUseCases(setOf(Preview.Builder().build(), video))

        // Assert.
        assertThat(video.isSurfaceProcessingForceEnabled()).isFalse()
    }

    @Test
    fun attachVideoCaptureWithImageAnalysis_onOtherDevice_surfaceProcessingNotForceEnabled() {
        // Arrange.
        val video = createFakeVideoCaptureUseCase(SDR)

        // Act.
        adapter.addUseCases(setOf(ImageAnalysis.Builder().build(), video))

        // Assert.
        assertThat(video.isSurfaceProcessingForceEnabled()).isFalse()
    }

    @Test(expected = CameraException::class)
    fun attachTwoVideoCaptures_streamSharingNotEnabled() {
        // Arrange: bind 2 videos with an ImageCapture. Request fails without enabling StreamSharing
        // because StreamSharing only allows one use case per type.
        val video2 = createFakeVideoCaptureUseCase()
        adapter.addUseCases(setOf(video, video2, image))
    }

    @Test
    fun attachAndDetachUseCases_cameraUseCasesAttachedAndDetached() {
        // Arrange: bind UseCases that requires sharing.
        adapter.addUseCases(setOf(preview, video, image))
        val streamSharing = adapter.getStreamSharing()
        // Act: attach use cases.
        adapter.attachUseCases()
        // Assert: StreamSharing and image are attached.
        assertThat(fakeCamera.attachedUseCases).containsExactly(image, streamSharing)
        // Act: detach.
        adapter.detachUseCases()
        // Assert: use cases are detached.
        assertThat(fakeCamera.attachedUseCases).isEmpty()
    }

    @Test
    fun addUseCases_cameraConfigIsConfigured() {
        // Arrange: Prepare two sets of CameraConfig and CameraUseCaseAdapter.
        val cameraConfig = FakeCameraConfig()
        val adapter = createCameraUseCaseAdapter(fakeCamera, cameraConfig)

        // Act: Add use cases.
        adapter.addUseCases(setOf(preview, video, image))

        // Assert:  CameraConfig is configured to the underlying CameraInternal.
        assertThat(fakeCamera.extendedConfig).isSameInstanceAs(cameraConfig)
    }

    @Test
    fun addUseCases_notUpdateExistingUseCasesIfOptionNotChanged() {
        // Arrange.
        adapter.addUseCases(setOf(preview))
        adapter.attachUseCases()

        // Act.
        adapter.addUseCases(setOf(video))

        // Assert.
        assertThat(fakeCamera.useCaseUpdateHistory).doesNotContain(preview)
    }

    @Test
    fun addUseCases_updateExistingUseCasesWhenOptionChanged() {
        // Arrange.
        adapter.addUseCases(setOf(preview))
        adapter.attachUseCases()

        // Intentionally modify the implementation options for preview so that an update of use case
        // will be triggered.
        val optionsBundle = MutableOptionsBundle.create()
        optionsBundle.insertOption(OPTION_TARGET_NAME, "fakeName")
        fakeCameraDeviceSurfaceManager.setSuggestedStreamSpec(
            CAMERA_ID,
            PreviewConfig::class.java,
            StreamSpec.builder(Size(1920, 1080))
                .setImplementationOptions(Camera2ImplConfig(optionsBundle))
                .build(),
        )

        // Act.
        adapter.addUseCases(setOf(video))

        // Assert.
        assertThat(fakeCamera.useCaseUpdateHistory).containsExactly(preview)
    }

    @Test
    fun addUseCases_unchangedOptionsWithExtraSessionConfigOptions_doesNotUpdateExistingUseCase() {
        // Arrange: preview has an extra SessionConfig option not in attachedStreamSpec, and its
        // StreamSpec carries StreamUseCase.PREVIEW.
        val extraSessionOption: Config.Option<Int> =
            Config.Option.create("test.extraSessionOption", Int::class.javaObjectType)
        val defaultSessionConfig =
            androidx.camera.core.impl.SessionConfig.Builder()
                .addImplementationOptions(
                    MutableOptionsBundle.create().apply { insertOption(extraSessionOption, 42) }
                )
                .build()
        val previewWithExtraSessionOption =
            Preview.Builder()
                .apply {
                    mutableConfig.insertOption(
                        UseCaseConfig.OPTION_DEFAULT_SESSION_CONFIG,
                        defaultSessionConfig,
                    )
                }
                .build()
        setSuggestedStreamSpecWithImplementationOptions(
            PreviewConfig::class.java,
            streamUseCase = StreamUseCase.PREVIEW.value,
        )
        adapter.addUseCases(setOf(previewWithExtraSessionOption))
        adapter.attachUseCases()
        assertThat(
                previewWithExtraSessionOption.sessionConfig.implementationOptions.containsOption(
                    extraSessionOption
                )
            )
            .isTrue()
        assertThat(
                requireNotNull(
                        previewWithExtraSessionOption.attachedStreamSpec?.implementationOptions
                    )
                    .containsOption(extraSessionOption)
            )
            .isFalse()

        // Act: adding another UseCase with unchanged StreamSpec options on preview.
        adapter.addUseCases(setOf(analysis))

        // Assert: no spurious onUseCaseUpdated() because attachedStreamSpec options did not change.
        assertThat(fakeCamera.useCaseUpdateHistory).isEmpty()
    }

    @Test
    fun addUseCasesEnteringStreamSharing_updatesExistingUseCaseWhenOptionsChange() {
        // Arrange: preview and image capture are attached.
        setSuggestedStreamSpecWithImplementationOptions(
            ImageCaptureConfig::class.java,
            targetName = "initialName",
        )
        adapter.addUseCases(setOf(preview, image))
        adapter.attachUseCases()
        assertThat(image.sessionConfig.implementationOptions.retrieveOption(OPTION_TARGET_NAME))
            .isEqualTo("initialName")
        val imageFrameRateRange = image.sessionConfig.expectedFrameRateRange

        // Act: adding VideoCapture detaches Preview and attaches StreamSharing instead, while the
        // suggested StreamSpec options for kept ImageCapture change.
        setSuggestedStreamSpecWithImplementationOptions(
            ImageCaptureConfig::class.java,
            targetName = "updatedName",
        )
        adapter.addUseCases(setOf(video))

        // Assert: the kept image capture is updated with the new options.
        assertThat(adapter.cameraUseCases).contains(adapter.getStreamSharing())
        assertThat(fakeCamera.useCaseUpdateHistory).containsExactly(image)
        assertThat(image.sessionConfig.implementationOptions.retrieveOption(OPTION_TARGET_NAME))
            .isEqualTo("updatedName")
        assertThat(image.sessionConfig.expectedFrameRateRange).isEqualTo(imageFrameRateRange)
        assertThat(
                requireNotNull(image.attachedStreamSpec?.implementationOptions)
                    .retrieveOption(OPTION_TARGET_NAME)
            )
            .isEqualTo("updatedName")
    }

    @Test
    fun removeUseCasesExitingStreamSharing_updatesStreamUseCaseOnExistingUseCase() {
        // Arrange: StreamSharing is active and image capture has no stream use case populated.
        setSuggestedStreamSpecWithImplementationOptions(
            ImageCaptureConfig::class.java,
            streamUseCase = null,
        )
        adapter.addUseCases(setOf(preview, video, image))
        adapter.attachUseCases()
        assertThat(adapter.cameraUseCases).contains(adapter.getStreamSharing())
        assertThat(
                requireNotNull(image.attachedStreamSpec?.implementationOptions)
                    .containsOption(STREAM_USE_CASE_STREAM_SPEC_OPTION)
            )
            .isFalse()
        val imageFrameRateRange = image.sessionConfig.expectedFrameRateRange

        // Act: removing VideoCapture detaches StreamSharing and attaches Preview, while the
        // combined session qualifies for stream use cases again.
        setSuggestedStreamSpecWithImplementationOptions(
            ImageCaptureConfig::class.java,
            streamUseCase = StreamUseCase.STILL_CAPTURE.value,
        )
        adapter.removeUseCases(setOf(video))

        // Assert: the kept image capture is updated with STILL_CAPTURE.
        assertThat(adapter.cameraUseCases).containsExactly(preview, image)
        assertThat(fakeCamera.useCaseUpdateHistory).containsExactly(image)
        assertStreamUseCaseOption(image, StreamUseCase.STILL_CAPTURE.value, imageFrameRateRange)
    }

    @Test
    fun removeUseCases_notUpdateExistingUseCases() {
        // Arrange: return a changed StreamSpec for preview during pure removal so the test isolates
        // CameraUseCaseAdapter's detach-only guard rather than StreamSpecsCalculator's empty-add
        // fast path.
        val overridingCalculator =
            object : StreamSpecsCalculator by streamSpecsCalculator {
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
                    effectResolutionValidators: Map<UseCase, androidx.core.util.Predicate<Size>>,
                    colorSpace: androidx.camera.core.ColorSpace,
                ): StreamSpecQueryResult {
                    val result =
                        streamSpecsCalculator.calculateSuggestedStreamSpecs(
                            cameraMode,
                            cameraInfoInternal,
                            newUseCases,
                            attachedUseCases,
                            cameraConfig,
                            sessionType,
                            targetFrameRate,
                            isFeatureComboInvocation,
                            findSupportedFrameRateRanges,
                            effectResolutionValidators,
                            colorSpace,
                        )
                    if (newUseCases.isEmpty() && preview in attachedUseCases) {
                        val updatedSpecs = result.streamSpecs.toMutableMap()
                        updatedSpecs[preview] =
                            createStreamSpecWithImplementationOptions(
                                streamUseCase = StreamUseCase.PREVIEW.value
                            )
                        return StreamSpecQueryResult(updatedSpecs, result.supportedFrameRateRanges)
                    }
                    return result
                }
            }
        val adapterWithOverride =
            CameraUseCaseAdapter(
                fakeCamera,
                cameraCoordinator,
                overridingCalculator,
                useCaseConfigFactory,
            )
        adaptersToDetach.add(adapterWithOverride)
        setSuggestedStreamSpecWithImplementationOptions(
            PreviewConfig::class.java,
            streamUseCase = StreamUseCase.PREVIEW_VIDEO_STILL.value,
        )
        adapterWithOverride.addUseCases(setOf(preview, analysis))
        adapterWithOverride.attachUseCases()

        // Act: only removing use cases (no new camera use cases attached).
        adapterWithOverride.removeUseCases(setOf(analysis))

        // Assert: the existing use case is not updated to avoid flickering.
        assertThat(fakeCamera.useCaseUpdateHistory).doesNotContain(preview)
        assertStreamUseCaseOption(preview, StreamUseCase.PREVIEW_VIDEO_STILL.value)
    }

    private fun setSuggestedStreamSpecWithImplementationOptions(
        configClass: Class<out UseCaseConfig<*>>,
        streamUseCase: Long? = null,
        targetName: String = "fakeName",
    ) {
        fakeCameraDeviceSurfaceManager.setSuggestedStreamSpec(
            CAMERA_ID,
            configClass,
            createStreamSpecWithImplementationOptions(streamUseCase, targetName),
        )
    }

    private fun createStreamSpecWithImplementationOptions(
        streamUseCase: Long? = null,
        targetName: String = "fakeName",
    ): StreamSpec {
        val optionsBundle = MutableOptionsBundle.create()
        optionsBundle.insertOption(OPTION_TARGET_NAME, targetName)
        streamUseCase?.let { optionsBundle.insertOption(STREAM_USE_CASE_STREAM_SPEC_OPTION, it) }
        return StreamSpec.builder(Size(1920, 1080))
            .setExpectedFrameRateRange(FRAME_RATE_30)
            .setImplementationOptions(Camera2ImplConfig(optionsBundle))
            .build()
    }

    private fun assertStreamUseCaseOption(
        useCase: UseCase,
        expectedStreamUseCase: Long,
        expectedFrameRateRange: Range<Int> = FRAME_RATE_30,
    ) {
        val sessionConfigOptions = useCase.sessionConfig.implementationOptions
        assertThat(sessionConfigOptions.retrieveOption(STREAM_USE_CASE_STREAM_SPEC_OPTION))
            .isEqualTo(expectedStreamUseCase)
        assertThat(sessionConfigOptions.retrieveOption(OPTION_TARGET_NAME)).isEqualTo("fakeName")
        assertThat(useCase.sessionConfig.expectedFrameRateRange).isEqualTo(expectedFrameRateRange)
        val attachedStreamSpecOptions =
            requireNotNull(useCase.attachedStreamSpec?.implementationOptions)
        assertThat(attachedStreamSpecOptions.retrieveOption(STREAM_USE_CASE_STREAM_SPEC_OPTION))
            .isEqualTo(expectedStreamUseCase)
    }

    @Test
    fun addUseCases_withoutResolvedFeatureGroup_useCaseFeatureGroupIsNull() {
        // Arrange & Act.
        adapter.addUseCases(listOf(preview))

        // Assert: Features not set to Preview.
        assertThat(preview.featureGroup).isNull()
    }

    @Test
    fun addUseCases_withEmptyFeatures_nonNullEmptyFeaturesSet() {
        // Arrange & Act.
        adapter.addUseCases(listOf(preview), ResolvedFeatureGroup(features = emptySet()))

        // Assert: Features set to Preview as empty.
        assertThat(preview.featureGroup).isEmpty()
    }

    @org.robolectric.annotation.Config(minSdk = 34) // UltraHDR is supported from API 34 and onwards
    @Test
    fun addUseCases_withSupportedResolvedFeatureCombo_featuresSetToAllUseCasesIncludingOlderOnes() {
        // Arrange.
        val features = setOf(HDR_HLG10, FPS_60, IMAGE_ULTRA_HDR)
        addUltraHdrSupport()
        adapter.addUseCases(listOf(preview))

        // Act.
        adapter.addUseCases(listOf(image), ResolvedFeatureGroup(features = features))

        // Assert: Features set to both Preview and ImageCapture, not only Preview.
        assertThat(preview.featureGroup).containsExactlyElementsIn(features)
        assertThat(image.featureGroup).containsExactlyElementsIn(features)
    }

    @Test
    fun addUseCases_useCasesAddedWithoutFeaturesFirstAndThenWithUnsupportedFeature_noFeaturesSet() {
        // Arrange.
        val features = setOf(HDR_HLG10, FPS_60, IMAGE_ULTRA_HDR)
        adapter.addUseCases(listOf(preview))

        // Act: Exception expected as UltraHDR is not supported in the used fakes by default.
        assertThrows<CameraException> {
            adapter.addUseCases(listOf(image), ResolvedFeatureGroup(features = features))
        }

        // Assert: Features set to both Preview and ImageCapture, not only Preview.
        assertThat(preview.featureGroup).isNull()
        assertThat(image.featureGroup).isNull()
    }

    @Test
    fun useCasesAddedWithSupportedFeaturesAndThenWithUnsupportedFeature_previousFeaturesStillSet() {
        // Arrange.
        val supportedFeatures = setOf(HDR_HLG10, FPS_60, PREVIEW_STABILIZATION)
        val unsupportedFeatures = setOf(HDR_HLG10, FPS_60, IMAGE_ULTRA_HDR)

        // Add Preview use case with supported features first
        adapter.addUseCases(listOf(preview), ResolvedFeatureGroup(features = supportedFeatures))

        // Act: Add ImageCapture use cases with some unsupported features.

        // Exception expected as UltraHDR is not supported in the used fakes by default.
        assertThrows<CameraException> {
            adapter.addUseCases(listOf(image), ResolvedFeatureGroup(features = unsupportedFeatures))
        }

        // Assert: Binding didn't succeed, so previous features still set to Preview while
        // ImageCapture still has no feature.
        assertThat(preview.featureGroup).containsExactlyElementsIn(supportedFeatures)
        assertThat(image.featureGroup).isNull()
    }

    @Test
    fun addUseCases_withoutFeaturesAfterAddingWithFeatures_allUseCasesHaveNullFeatureCombo() {
        // Arrange.
        val features = setOf(HDR_HLG10, FPS_60, PREVIEW_STABILIZATION)
        adapter.addUseCases(listOf(preview), ResolvedFeatureGroup(features = features))

        // Act.
        adapter.addUseCases(listOf(image))

        // Assert: Features set to both Preview and ImageCapture, not only Preview.
        assertThat(preview.featureGroup).isNull()
        assertThat(image.featureGroup).isNull()
    }

    @Test
    fun simulateAddUseCases_notApplyChanges() {
        // Act.
        val supportedFeatures = setOf(HDR_HLG10, FPS_60, PREVIEW_STABILIZATION)
        adapter.simulateAddUseCases(
            setOf(preview),
            ResolvedFeatureGroup(features = supportedFeatures),
            /*findSupportedFrameRateRanges=*/ false,
        )

        // Assert.
        assertThat(fakeCamera.attachedUseCases).isEmpty()
        assertThat(preview.featureGroup).isNull()
    }

    @Test
    fun removeUseCases_addedBeforeWithFeatureGroup_featuresRemovedFromOnlyRemovedUseCases() {
        // Arrange.
        val features = setOf(HDR_HLG10, FPS_60, PREVIEW_STABILIZATION)
        adapter.addUseCases(listOf(preview))
        adapter.addUseCases(listOf(image), ResolvedFeatureGroup(features = features))

        // Act.
        adapter.removeUseCases(listOf(image))

        // Assert: Features set to Preview as it's still attached, VideoCapture no longer has them.
        assertThat(preview.featureGroup).containsExactlyElementsIn(features)
        assertThat(video.featureGroup).isNull()
    }

    @Test
    fun attachUseCases_cameraConfigIsConfigured() {
        // Arrange: Prepare two sets of CameraConfig and CameraUseCaseAdapter.
        val cameraConfig1 = FakeCameraConfig()
        val adapter1 = createCameraUseCaseAdapter(fakeCamera, cameraConfig1)
        val cameraConfig2 = FakeCameraConfig()
        val adapter2 = createCameraUseCaseAdapter(fakeCamera, cameraConfig2)
        val preview2 = Preview.Builder().build()
        val video2 = createFakeVideoCaptureUseCase()
        val image2 = ImageCapture.Builder().build()

        // Act:  bind adapter1 and attach to camera, bind adapter 2 and attach to camera, and then
        // switch back to adapter1 to attach to camera (without unbinding).
        adapter1.detachUseCases()
        adapter1.addUseCases(setOf(preview, video, image))
        adapter1.attachUseCases()

        adapter1.detachUseCases()
        adapter2.detachUseCases()
        adapter2.addUseCases(setOf(preview2, video2, image2))
        adapter2.attachUseCases()

        adapter2.detachUseCases()
        adapter1.attachUseCases()

        // Assert: CameraConfig1 is configured because adapter1 is active (attached to camera)
        assertThat(fakeCamera.extendedConfig).isSameInstanceAs(cameraConfig1)
    }

    @SdkSuppress(minSdkVersion = 33) // 10-bit HDR only supported on API 33+
    @Test
    fun canUseHdrWithoutExtensions() {
        // Act: add UseCase that uses HDR.
        val hdrUseCase = FakeUseCaseConfig.Builder().setDynamicRange(HDR_UNSPECIFIED_10_BIT).build()
        adapter.addUseCases(setOf(hdrUseCase))
        // Assert: UseCase is added.
        adapter.cameraUseCases.hasExactTypes(FakeUseCase::class.java)
    }

    @SdkSuppress(minSdkVersion = 33) // 10-bit HDR only supported on API 33+
    @Test
    fun useHDRWithExtensions_throwsException() {
        // Arrange: enable extensions.
        val adapter =
            createCameraUseCaseAdapter(
                fakeCamera,
                createCoexistingRequiredRuleCameraConfig(),
            )
        // Act: add UseCase that uses HDR.
        val hdrUseCase = FakeUseCaseConfig.Builder().setDynamicRange(HDR_UNSPECIFIED_10_BIT).build()
        assertThrows<CameraException> { adapter.addUseCases(setOf(hdrUseCase)) }
    }

    @Test
    fun useUltraHdrWithExtensions_throwsException() {
        // Arrange:
        val fakeManager = FakeCameraDeviceSurfaceManager()
        fakeManager.setValidSurfaceCombos(
            setOf(listOf(INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE, JPEG, RAW_SENSOR))
        )
        val fakeCameraInfo =
            FakeCameraInfoInternal().apply {
                setSupportedResolutions(INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE, listOf())
                setSupportedResolutions(JPEG, listOf())
            }
        val fakeCamera = FakeCamera(FakeCameraControl(), fakeCameraInfo)
        val adapter =
            CameraUseCaseAdapter(
                fakeCamera,
                null,
                AdapterCameraInfo(fakeCamera.cameraInfoInternal, CameraConfigs.defaultConfig()),
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                FakeCameraCoordinator(),
                StreamSpecsCalculatorImpl(useCaseConfigFactory, fakeManager),
                useCaseConfigFactory,
            )

        // Act: add ImageCapture that sets Ultra HDR.
        val imageCapture =
            ImageCapture.Builder().setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW).build()
        assertThrows<CameraException> { adapter.addUseCases(setOf(imageCapture)) }
    }

    @Test
    fun useRawWithExtensions_throwsException() {
        // Arrange: enable extensions.
        val extensionsConfig = createCoexistingRequiredRuleCameraConfig()
        val cameraId = "fakeCameraId"
        val fakeManager = FakeCameraDeviceSurfaceManager()
        fakeManager.setValidSurfaceCombos(
            setOf(listOf(INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE, RAW_SENSOR))
        )
        val fakeCamera = FakeCamera(cameraId)
        val adapter =
            CameraUseCaseAdapter(
                fakeCamera,
                null,
                AdapterCameraInfo(fakeCamera.cameraInfoInternal, extensionsConfig),
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                FakeCameraCoordinator(),
                StreamSpecsCalculatorImpl(useCaseConfigFactory, null),
                useCaseConfigFactory,
            )

        // Act: add ImageCapture that sets Ultra HDR.
        val imageCapture =
            ImageCapture.Builder().setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW).build()
        assertThrows<CameraException> { adapter.addUseCases(setOf(imageCapture)) }
    }

    @SdkSuppress(minSdkVersion = 34) // Ultra HDR only supported on API 34+
    @Test
    fun useUltraHdrWithCameraEffect_throwsException() {
        // Arrange: add an image effect.
        val cameraId = "fakeCameraId"
        val fakeManager = FakeCameraDeviceSurfaceManager()
        fakeManager.setValidSurfaceCombos(
            setOf(listOf(INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE, JPEG_R))
        )
        val useCaseConfigFactory = FakeUseCaseConfigFactory()
        val adapter =
            CameraUseCaseAdapter(
                FakeCamera(cameraId),
                FakeCameraCoordinator(),
                StreamSpecsCalculatorImpl(useCaseConfigFactory, fakeManager),
                useCaseConfigFactory,
            )
        adapter.effects = listOf(imageEffect)

        // Act: add ImageCapture that sets Ultra HDR.
        val imageCapture =
            ImageCapture.Builder()
                .setOutputFormat(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR)
                .build()
        assertThrows<CameraException> { adapter.addUseCases(setOf(imageCapture)) }
    }

    @Test
    fun useRawWithCameraEffect_throwsException() {
        // Arrange: add an image effect.
        val cameraId = "fakeCameraId"
        val fakeManager = FakeCameraDeviceSurfaceManager()
        fakeManager.setValidSurfaceCombos(
            setOf(listOf(INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE, RAW_SENSOR))
        )
        val useCaseConfigFactory = FakeUseCaseConfigFactory()
        val adapter =
            CameraUseCaseAdapter(
                FakeCamera(cameraId),
                FakeCameraCoordinator(),
                StreamSpecsCalculatorImpl(useCaseConfigFactory, fakeManager),
                useCaseConfigFactory,
            )
        adapter.effects = listOf(imageEffect)

        // Act: add ImageCapture that sets Ultra HDR.
        val imageCapture =
            ImageCapture.Builder().setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW).build()
        assertThrows<CameraException> { adapter.addUseCases(setOf(imageCapture)) }
    }

    @Test
    fun addStreamSharing_throwsException() {
        val streamSharing =
            StreamSharing(
                fakeCamera,
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview, video),
                emptyList(),
                useCaseConfigFactory,
            )
        // Act: add use cases that can only be supported with StreamSharing
        assertThrows<CameraException> { adapter.addUseCases(setOf(streamSharing, video, image)) }
    }

    @Test
    fun invalidUseCaseCombo_streamSharingOn() {
        // Act: add use cases that can only be supported with StreamSharing
        adapter.addUseCases(setOf(preview, video, image))
        // Assert: StreamSharing is connected to camera.
        adapter.cameraUseCases.hasExactTypes(StreamSharing::class.java, ImageCapture::class.java)
        // Assert: StreamSharing children are bound
        assertThat(preview.camera).isNotNull()
        assertThat(video.camera).isNotNull()
    }

    @Test
    fun validUseCaseCombo_streamSharingOff() {
        // Act: add use cases that do not need StreamSharing
        adapter.addUseCases(setOf(preview, video))
        // Assert: the app UseCase are connected to camera.
        adapter.cameraUseCases.hasExactTypes(Preview::class.java, FakeUseCase::class.java)
    }

    @Test
    fun isUseCasesCombinationSupported_returnTrueWhenSupported() {
        // Assert
        assertThat(adapter.isUseCasesCombinationSupported(preview, image)).isTrue()
    }

    @Test
    fun isUseCasesCombinationSupported_returnFalseWhenNotSupported() {
        // Arrange
        val video2 = createFakeVideoCaptureUseCase()
        // Assert: double video capture use cases should not be supported even with stream sharing.
        assertThat(adapter.isUseCasesCombinationSupported(preview, video, video2, image)).isFalse()
    }

    @Test
    fun isUseCasesCombinationSupportedByFramework_returnTrueWhenSupported() {
        // Assert
        assertThat(adapter.isUseCasesCombinationSupportedByFramework(preview, image)).isTrue()
    }

    @Test
    fun isUseCasesCombinationSupportedByFramework_returnFalseWhenNotSupported() {
        // Assert
        assertThat(adapter.isUseCasesCombinationSupportedByFramework(preview, video, image))
            .isFalse()
    }

    @Test
    fun isUseCasesCombinationSupported_withStreamSharing() {
        // preview, video, image should not be supported if stream sharing is not enabled.
        assertThat(
                adapter.isUseCasesCombinationSupported(
                    /*withStreamSharing=*/ false,
                    preview,
                    video,
                    image,
                )
            )
            .isFalse()

        // preview, video, image should be supported if stream sharing is enabled.
        assertThat(
                adapter.isUseCasesCombinationSupported(
                    /*withStreamSharing=*/ true,
                    preview,
                    video,
                    image,
                )
            )
            .isTrue()
    }

    @Test
    fun isUseCasesCombinationSupported_withUseCaseFailingConfigMerge_shouldReturnFalse() {
        val useCaseFailedOnMergeConfig =
            FakeUseCase().apply { setMergedConfigException(IllegalArgumentException()) }

        assertThat(
                adapter.isUseCasesCombinationSupported(
                    /*withStreamSharing=*/ false,
                    preview,
                    useCaseFailedOnMergeConfig,
                )
            )
            .isFalse()

        assertThat(
                adapter.isUseCasesCombinationSupported(
                    /*withStreamSharing=*/ true,
                    preview,
                    useCaseFailedOnMergeConfig,
                )
            )
            .isFalse()
    }

    @Test(expected = CameraException::class)
    fun invalidUseCaseComboCantBeFixedByStreamSharing_throwsException() {
        // Arrange: create a camera that only support one JPEG stream.
        fakeCameraDeviceSurfaceManager.setValidSurfaceCombos(setOf(listOf(JPEG)))
        // Act: add PRIVATE and JPEG streams.
        adapter.addUseCases(setOf(preview, image))
    }

    @Test
    fun addChildThatRequiresStreamSharing_streamSharingOn() {
        // Act: add UseCase that do not need StreamSharing
        adapter.addUseCases(setOf(video, image))
        // Assert.
        adapter.cameraUseCases.hasExactTypes(FakeUseCase::class.java, ImageCapture::class.java)
        // Act: add a new UseCase that needs StreamSharing
        adapter.addUseCases(setOf(preview))
        // Assert: StreamSharing is created.
        adapter.cameraUseCases.hasExactTypes(StreamSharing::class.java, ImageCapture::class.java)
        // Assert: StreamSharing children are bound
        assertThat(preview.camera).isNotNull()
        assertThat(video.camera).isNotNull()
        assertThat(image.camera).isNotNull()
    }

    @Test
    fun removeChildThatRequiresStreamSharing_streamSharingOff() {
        // Act: add UseCases that need StreamSharing.
        adapter.addUseCases(setOf(preview, video, image))
        // Assert: StreamSharing exists and bound.
        adapter.cameraUseCases.hasExactTypes(StreamSharing::class.java, ImageCapture::class.java)
        val streamSharing = adapter.getStreamSharing()
        assertThat(streamSharing.camera).isNotNull()
        // Act: remove UseCase so that StreamSharing is no longer needed
        adapter.removeUseCases(setOf(video))
        // Assert: StreamSharing removed and unbound.
        adapter.cameraUseCases.hasExactTypes(Preview::class.java, ImageCapture::class.java)
        assertThat(streamSharing.camera).isNull()
    }

    @Test
    fun extensionEnabledAndVideoCaptureExisted_streamSharingOn() {
        // Arrange: enable extensions.
        val adapter =
            createCameraUseCaseAdapter(
                fakeCamera,
                createCoexistingRequiredRuleCameraConfig(),
            )
        // Act: add UseCases that require StreamSharing.
        adapter.addUseCases(setOf(preview, video, image))
        // Assert: StreamSharing exists and bound.
        adapter.cameraUseCases.hasExactTypes(StreamSharing::class.java, ImageCapture::class.java)
        val streamSharing = adapter.getStreamSharing()
        assertThat(streamSharing.camera).isNotNull()
    }

    @Test
    fun extensionEnabledAndOnlyVideoCaptureAttached_streamSharingOn() {
        // Arrange: enable extensions.
        val adapter =
            createCameraUseCaseAdapter(
                fakeCamera,
                createCoexistingRequiredRuleCameraConfig(),
            )
        // Act: add UseCases that require StreamSharing.
        adapter.addUseCases(setOf(video))
        // Assert: StreamSharing exists and bound.
        adapter.cameraUseCases.hasExactTypes(
            StreamSharing::class.java,
            ImageCapture::class.java, // Placeholder
        )
        val streamSharing = adapter.getStreamSharing()
        assertThat(streamSharing.camera).isNotNull()
    }

    @Test
    fun addAdditionalUseCase_streamSharingReused() {
        // Act: add UseCases that require StreamSharing
        adapter.addUseCases(setOf(preview, video, image))
        // Assert: StreamSharing is used.
        val streamSharing = adapter.getStreamSharing()
        adapter.cameraUseCases.hasExactTypes(StreamSharing::class.java, ImageCapture::class.java)
        // Act: add another UseCase
        adapter.addUseCases(setOf(analysis))
        // Assert: the same StreamSharing instance is kept.
        assertThat(adapter.getStreamSharing()).isSameInstanceAs(streamSharing)
        adapter.cameraUseCases.hasExactTypes(
            StreamSharing::class.java,
            ImageCapture::class.java,
            ImageAnalysis::class.java,
        )
    }

    private fun CameraUseCaseAdapter.getStreamSharing(): StreamSharing {
        return this.cameraUseCases.filterIsInstance<StreamSharing>().single()
    }

    private fun Collection<UseCase>.hasExactTypes(vararg classTypes: Any) {
        assertThat(classTypes.size).isEqualTo(size)
        classTypes.forEach { assertThat(filterIsInstance(it as Class<*>)).hasSize(1) }
    }

    @Test
    fun detachUseCases() {
        val fakeUseCase = FakeUseCase()
        adapter.addUseCases(listOf(fakeUseCase))
        adapter.removeUseCases(listOf(fakeUseCase))
        assertThat(fakeUseCase.camera).isNull()
    }

    @Test
    fun attachUseCases_restoreInteropConfig() {
        // Set an config to CameraControl.
        val option = Config.Option.create<Int>("OPTION_ID_1", Int::class.java)
        val value = 1
        val originalConfig = MutableOptionsBundle.create()
        originalConfig.insertOption(option, value)
        fakeCamera.cameraControlInternal.addInteropConfig(originalConfig)
        val cameraUseCaseAdapter1 = createCameraUseCaseAdapter(fakeCamera)
        val cameraUseCaseAdapter2 = createCameraUseCaseAdapter(fakeCamera)

        // This caches the original config and clears it from CameraControl internally.
        cameraUseCaseAdapter1.detachUseCases()

        // Set a different config.
        val newConfig = MutableOptionsBundle.create()
        newConfig.insertOption(Config.Option.create("OPTION_ID_2", Int::class.java), 2)
        fakeCamera.cameraControlInternal.addInteropConfig(newConfig)

        // This caches the second config and clears it from CameraControl internally.
        cameraUseCaseAdapter2.detachUseCases()

        // This restores the cached config to CameraControl.
        cameraUseCaseAdapter1.attachUseCases()
        val finalConfig: Config = fakeCamera.cameraControlInternal.interopConfig
        // Check the final config in CameraControl has the same value as the original config.
        assertThat(finalConfig.listOptions().containsAll(originalConfig.listOptions())).isTrue()
        assertThat(finalConfig.retrieveOption(option)).isEqualTo(value)
        // Check the final config doesn't contain the options set before it's attached again.
        assertThat(finalConfig.listOptions().containsAll(newConfig.listOptions())).isFalse()
    }

    @Test
    fun detachUseCases_clearInteropConfig() {
        // Set an config to CameraControl.
        val config: Config = MutableOptionsBundle.create()
        fakeCamera.cameraControlInternal.addInteropConfig(config)

        // This caches the original config and clears it from CameraControl internally.
        adapter.detachUseCases()

        // Check the config in CameraControl is empty.
        assertThat(fakeCamera.cameraControlInternal.interopConfig.listOptions()).isEmpty()
    }

    @Test
    fun closeCameraUseCaseAdapter() {
        val fakeUseCase = FakeUseCase()
        adapter.addUseCases(listOf(fakeUseCase))
        adapter.detachUseCases()
        assertThat((fakeUseCase.camera as AdapterCameraInternal).implementation)
            .isEqualTo(fakeCamera)
        assertThat(fakeCamera.attachedUseCases).isEmpty()
    }

    @Test
    fun cameraIdEquals() {
        val otherCameraId = createCameraUseCaseAdapter(fakeCamera).adapterIdentifier
        assertThat(adapter.adapterIdentifier).isEqualTo(otherCameraId)
    }

    @Test
    fun cameraEquivalent() {
        val cameraUseCaseAdapter = createCameraUseCaseAdapter(fakeCamera)
        val otherCameraUseCaseAdapter = createCameraUseCaseAdapter(fakeCamera)
        assertThat(cameraUseCaseAdapter.isEquivalent(otherCameraUseCaseAdapter)).isTrue()
    }

    @Test
    fun useCase_onAttach() {
        val fakeUseCase = spy(FakeUseCase())
        adapter.addUseCases(listOf(fakeUseCase))
        verify(fakeUseCase)
            .bindToCamera(
                any(AdapterCameraInternal::class.java),
                isNull(),
                isNull(),
                any(FakeUseCaseConfig::class.java),
            )
        assertThat((fakeUseCase.camera as AdapterCameraInternal).implementation)
            .isSameInstanceAs(fakeCamera)
    }

    @Test
    fun useCase_onDetach() {
        val fakeUseCase = spy(FakeUseCase())
        adapter.addUseCases(listOf(fakeUseCase))
        val adapterCameraInternal = fakeUseCase.camera as AdapterCameraInternal
        assertThat(adapterCameraInternal.implementation).isSameInstanceAs(fakeCamera)
        adapter.removeUseCases(listOf(fakeUseCase))
        verify(fakeUseCase).unbindFromCamera(adapterCameraInternal)
    }

    @Test
    fun addExistingUseCase_viewPortUpdated() {
        val aspectRatio1 = Rational(1, 1)
        val aspectRatio2 = Rational(2, 1)

        // Arrange: set up adapter with aspect ratio 1.
        adapter.viewPort = ViewPort.Builder(aspectRatio1, Surface.ROTATION_0).build()
        val fakeUseCase = spy(FakeUseCase())
        adapter.addUseCases(listOf(fakeUseCase))
        // Use case gets aspect ratio 1
        assertThat(fakeUseCase.viewPortCropRect).isNotNull()
        assertThat(
                Rational(
                    fakeUseCase.viewPortCropRect!!.width(),
                    fakeUseCase.viewPortCropRect!!.height(),
                )
            )
            .isEqualTo(aspectRatio1)

        // Act: set aspect ratio 2 and attach the same use case.
        adapter.viewPort = ViewPort.Builder(aspectRatio2, Surface.ROTATION_0).build()
        adapter.addUseCases(listOf(fakeUseCase))

        // Assert: the viewport has aspect ratio 2.
        assertThat(fakeUseCase.viewPortCropRect).isNotNull()
        assertThat(
                Rational(
                    fakeUseCase.viewPortCropRect!!.width(),
                    fakeUseCase.viewPortCropRect!!.height(),
                )
            )
            .isEqualTo(aspectRatio2)
    }

    @Test
    fun addExistingUseCase_setSensorToBufferMatrix() {
        val aspectRatio = Rational(1, 1)

        // Arrange: set up adapter with aspect ratio 1.
        // The sensor size is 4032x3024 defined in FakeCameraDeviceSurfaceManager
        fakeCameraDeviceSurfaceManager.setSuggestedStreamSpec(
            CAMERA_ID,
            FakeUseCaseConfig::class.java,
            StreamSpec.builder(Size(4032, 3022)).build(),
        )
        /*         Sensor to Buffer                 Crop on Buffer
         *        0               4032
         *      0 |-----------------|            0    505  3527  4032
         *      1 |-----------------|          0 |-----------------|
         *        |   Crop Inside   |            |     |Crop|      |
         *   3023 |-----------------|       3022 |-----------------|
         *   3024 |-----------------|
         */
        adapter.viewPort = ViewPort.Builder(aspectRatio, Surface.ROTATION_0).build()
        val fakeUseCase = FakeUseCase()
        adapter.addUseCases(listOf(fakeUseCase))
        assertThat(fakeUseCase.viewPortCropRect).isEqualTo(Rect(505, 0, 3527, 3022))
        assertThat(fakeUseCase.sensorToBufferTransformMatrix)
            .isEqualTo(
                Matrix().apply {
                    // From 4032x3024 to 4032x3022 with Crop Inside, no scale and Y shift 1.
                    setValues(
                        floatArrayOf(
                            /*scaleX=*/ 1f,
                            0f,
                            /*translateX=*/ 0f,
                            0f,
                            /*scaleY=*/ 1f,
                            /*translateY=*/ -1f,
                            0f,
                            0f,
                            1f,
                        )
                    )
                }
            )
    }

    @Test
    fun noExtraUseCase_whenBindEmptyUseCaseList() {
        val cameraUseCaseAdapter =
            createCameraUseCaseAdapter(fakeCamera, createCoexistingRequiredRuleCameraConfig())
        cameraUseCaseAdapter.addUseCases(emptyList())
        val useCases = cameraUseCaseAdapter.useCases
        assertThat(useCases.size).isEqualTo(0)
    }

    @Test
    fun addExtraImageCapture_whenOnlyBindPreview() {
        val cameraUseCaseAdapter =
            createCameraUseCaseAdapter(fakeCamera, createCoexistingRequiredRuleCameraConfig())
        val preview = Preview.Builder().build()

        // Adds a Preview only
        cameraUseCaseAdapter.addUseCases(listOf(preview))

        // Checks whether an extra ImageCapture is added.
        assertThat(containsImageCapture(cameraUseCaseAdapter.cameraUseCases)).isTrue()
    }

    @Test
    fun removeExtraImageCapture_afterBindImageCapture() {
        val cameraUseCaseAdapter =
            createCameraUseCaseAdapter(fakeCamera, createCoexistingRequiredRuleCameraConfig())
        val preview = Preview.Builder().build()

        // Adds a Preview only
        cameraUseCaseAdapter.addUseCases(listOf(preview))

        // Checks whether an extra ImageCapture is added.
        assertThat(containsImageCapture(cameraUseCaseAdapter.cameraUseCases)).isTrue()
        val imageCapture = ImageCapture.Builder().build()

        // Adds an ImageCapture
        cameraUseCaseAdapter.addUseCases(listOf(imageCapture))

        // Checks the preview and the added imageCapture contained in the CameraUseCaseAdapter
        assertThat(cameraUseCaseAdapter.useCases).containsExactly(preview, imageCapture)
    }

    @Test
    fun addExtraImageCapture_whenUnbindImageCapture() {
        val cameraUseCaseAdapter =
            createCameraUseCaseAdapter(fakeCamera, createCoexistingRequiredRuleCameraConfig())
        val useCases = mutableListOf<UseCase>()
        val preview = Preview.Builder().build()
        val imageCapture = ImageCapture.Builder().build()
        useCases.add(preview)
        useCases.add(imageCapture)

        // Adds both Preview and ImageCapture
        cameraUseCaseAdapter.addUseCases(useCases)

        // Checks whether exactly two use cases contained in the CameraUseCaseAdapter
        assertThat(cameraUseCaseAdapter.useCases.size).isEqualTo(2)

        // Removes the ImageCapture
        cameraUseCaseAdapter.removeUseCases(listOf(imageCapture))

        // Checks whether an extra ImageCapture is added.
        assertThat(containsImageCapture(cameraUseCaseAdapter.cameraUseCases)).isTrue()
    }

    @Test
    fun addExtraPreview_whenOnlyBindImageCapture() {
        val cameraUseCaseAdapter =
            createCameraUseCaseAdapter(fakeCamera, createCoexistingRequiredRuleCameraConfig())
        val imageCapture = ImageCapture.Builder().build()

        // Adds an ImageCapture only
        cameraUseCaseAdapter.addUseCases(listOf(imageCapture))

        // Checks whether an extra Preview is added.
        assertThat(containsPreview(cameraUseCaseAdapter.cameraUseCases)).isTrue()
    }

    @Test
    fun removeExtraPreview_afterBindPreview() {
        val cameraUseCaseAdapter =
            createCameraUseCaseAdapter(fakeCamera, createCoexistingRequiredRuleCameraConfig())
        val imageCapture = ImageCapture.Builder().build()

        // Adds a ImageCapture only
        cameraUseCaseAdapter.addUseCases(listOf(imageCapture))

        // Checks whether an extra Preview is added.
        assertThat(containsPreview(cameraUseCaseAdapter.cameraUseCases)).isTrue()
        val preview = Preview.Builder().build()

        // Adds an Preview
        cameraUseCaseAdapter.addUseCases(listOf(preview))
        // Checks the imageCapture and the added preview contained in the CameraUseCaseAdapter
        assertThat(cameraUseCaseAdapter.useCases).containsExactly(imageCapture, preview)
    }

    @Test
    fun addExtraPreview_whenUnbindPreview() {
        val cameraUseCaseAdapter =
            createCameraUseCaseAdapter(fakeCamera, createCoexistingRequiredRuleCameraConfig())
        val useCases = mutableListOf<UseCase>()
        val preview = Preview.Builder().build()
        val imageCapture = ImageCapture.Builder().build()
        useCases.add(preview)
        useCases.add(imageCapture)

        // Adds both Preview and ImageCapture
        cameraUseCaseAdapter.addUseCases(useCases)

        // Checks whether exactly two use cases contained in the CameraUseCaseAdapter
        assertThat(cameraUseCaseAdapter.useCases.size).isEqualTo(2)

        // Removes the Preview
        cameraUseCaseAdapter.removeUseCases(listOf(preview))

        // Checks whether an extra Preview is added.
        assertThat(containsPreview(cameraUseCaseAdapter.cameraUseCases)).isTrue()
    }

    @Test
    fun noExtraUseCase_whenUnbindBothPreviewAndImageCapture() {
        val cameraUseCaseAdapter =
            createCameraUseCaseAdapter(fakeCamera, createCoexistingRequiredRuleCameraConfig())
        val useCases = mutableListOf<UseCase>()
        val preview = Preview.Builder().build()
        val imageCapture = ImageCapture.Builder().build()
        useCases.add(preview)
        useCases.add(imageCapture)

        // Adds both Preview and ImageCapture
        cameraUseCaseAdapter.addUseCases(useCases)

        // Checks whether exactly two use cases contained in the CameraUseCaseAdapter
        assertThat(cameraUseCaseAdapter.useCases.size).isEqualTo(2)

        // Removes all use cases
        cameraUseCaseAdapter.removeUseCases(useCases)

        // Checks whether any extra use cases is added
        assertThat(cameraUseCaseAdapter.useCases.size).isEqualTo(0)
    }

    @Test
    fun noExtraImageCapture_whenOnlyBindPreviewWithoutRule() {
        val preview = Preview.Builder().build()

        // Adds a Preview only
        adapter.addUseCases(listOf(preview))

        // Checks that no extra use case is added.
        assertThat(adapter.useCases.size).isEqualTo(1)
    }

    @Test
    fun noExtraPreview_whenOnlyBindImageCaptureWithoutRule() {
        val imageCapture = ImageCapture.Builder().build()

        // Adds an ImageCapture only
        adapter.addUseCases(listOf(imageCapture))

        // Checks that no extra use case is added.
        assertThat(adapter.useCases.size).isEqualTo(1)
    }

    @Test(expected = IllegalStateException::class)
    fun updateEffectsWithDuplicateTargets_throwsException() {
        CameraUseCaseAdapter.updateEffects(
            listOf(previewEffect, previewEffect),
            listOf(preview),
            emptyList(),
        )
    }

    @Test
    fun hasSharedEffect_enableStreamSharing() {
        // Arrange: add a shared effect and an image effect
        adapter.effects = listOf(sharedEffect, imageEffect)

        // Act: add use cases.
        adapter.addUseCases(listOf(preview, video, image, analysis))

        // Assert: StreamSharing wraps preview and video with the shared effect.
        val streamSharing = adapter.getStreamSharing()
        assertThat(streamSharing.children).containsExactly(preview, video)
        assertThat(streamSharing.effect).isEqualTo(sharedEffect)
        assertThat(preview.effect).isNull()
        assertThat(video.effect).isNull()
        assertThat(analysis.effect).isNull()
        assertThat(image.effect).isEqualTo(imageEffect)
    }

    @Test
    fun hasSharedEffectButOnlyOneChild_theEffectIsEnabledOnTheChild() {
        // Arrange: add a shared effect.
        adapter.effects = listOf(sharedEffect)

        // Act: add use cases.
        adapter.addUseCases(listOf(preview))

        // Assert: no StreamSharing and preview gets the shared effect.
        assertThat(adapter.cameraUseCases.filterIsInstance<StreamSharing>()).isEmpty()
        assertThat(preview.effect).isEqualTo(sharedEffect)
    }

    @Test
    fun hasPreviewImageEffect_enableStreamSharingForPreviewAndImageOnly() {
        // Arrange: add PREVIEW | IMAGE_CAPTURE effect and VIDEO_CAPTURE effect.
        val previewImageEffect =
            FakeSurfaceEffect(PREVIEW or IMAGE_CAPTURE, surfaceProcessorInternal)
        adapter.effects = listOf(previewImageEffect, videoEffect)

        // Act: bind preview, image, video (surface manager allows [StreamSharing, VideoCapture]).
        adapter.addUseCases(listOf(preview, image, video))

        // Assert: StreamSharing wraps only preview and image; video stays separate with
        // videoEffect.
        val streamSharing = adapter.getStreamSharing()
        assertThat(streamSharing.children).containsExactly(preview, image)
        assertThat(streamSharing.effect).isEqualTo(previewImageEffect)
        assertThat(preview.effect).isNull()
        assertThat(image.effect).isNull()
        assertThat(video.effect).isEqualTo(videoEffect)
        adapter.cameraUseCases.hasExactTypes(StreamSharing::class.java, FakeUseCase::class.java)
    }

    @Test
    fun hasPreviewImageEffectWithoutVideoEffect_videoHasNoEffect() {
        // Arrange: add only PREVIEW | IMAGE_CAPTURE effect.
        val previewImageEffect =
            FakeSurfaceEffect(PREVIEW or IMAGE_CAPTURE, surfaceProcessorInternal)
        adapter.effects = listOf(previewImageEffect)

        // Act: bind preview, image, video.
        adapter.addUseCases(listOf(preview, image, video))

        // Assert: StreamSharing wraps only preview and image; video keeps no effect.
        val streamSharing = adapter.getStreamSharing()
        assertThat(streamSharing.children).containsExactly(preview, image)
        assertThat(streamSharing.effect).isEqualTo(previewImageEffect)
        assertThat(video.effect).isNull()
    }

    @Test
    fun hasPreviewImageEffect_boundPreviewAndImage_streamSharingEnabled() {
        // Arrange: bind preview and image with PREVIEW | IMAGE_CAPTURE effect.
        val previewImageEffect =
            FakeSurfaceEffect(PREVIEW or IMAGE_CAPTURE, surfaceProcessorInternal)
        adapter.effects = listOf(previewImageEffect)

        // Act.
        adapter.addUseCases(listOf(preview, image))

        // Assert: StreamSharing wraps preview and image with the effect.
        val streamSharing = adapter.getStreamSharing()
        adapter.cameraUseCases.hasExactTypes(StreamSharing::class.java)
        assertThat(streamSharing.children).containsExactly(preview, image)
        assertThat(streamSharing.effect).isEqualTo(previewImageEffect)
        assertThat(preview.effect).isNull()
        assertThat(image.effect).isNull()
    }

    @Test
    fun hasPreviewImageEffect_boundOnlyPreview_effectAppliedToPreview() {
        val previewImageEffect =
            FakeSurfaceEffect(PREVIEW or IMAGE_CAPTURE, surfaceProcessorInternal)
        adapter.effects = listOf(previewImageEffect)

        // Act.
        adapter.addUseCases(listOf(preview))

        // Assert: no StreamSharing and Preview gets the effect.
        assertThat(adapter.cameraUseCases.filterIsInstance<StreamSharing>()).isEmpty()
        assertThat(preview.effect).isEqualTo(previewImageEffect)
    }

    @Test
    fun hasPreviewImageEffect_boundOnlyImageCapture_noStreamSharing() {
        val previewImageEffect =
            FakeSurfaceEffect(PREVIEW or IMAGE_CAPTURE, surfaceProcessorInternal)
        adapter.effects = listOf(previewImageEffect)

        // Act: bind ImageCapture alone (ImagePipeline skips SurfaceProcessor-only effects).
        adapter.addUseCases(listOf(image))

        // Assert: no StreamSharing and ImageCapture receives the effect reference without crashing.
        assertThat(adapter.cameraUseCases.filterIsInstance<StreamSharing>()).isEmpty()
        assertThat(image.effect).isEqualTo(previewImageEffect)
    }

    @Test
    fun hasPreviewImageEffect_twoPreviewsAndImage_streamSharingEnabled() {
        val preview2 = Preview.Builder().build()
        val previewImageEffect =
            FakeSurfaceEffect(PREVIEW or IMAGE_CAPTURE, surfaceProcessorInternal)
        adapter.effects = listOf(previewImageEffect)

        // Act.
        adapter.addUseCases(listOf(preview, preview2, image))

        // Assert: single StreamSharing wraps both Previews and ImageCapture.
        val streamSharing = adapter.getStreamSharing()
        adapter.cameraUseCases.hasExactTypes(StreamSharing::class.java)
        assertThat(streamSharing.children).containsExactly(preview, preview2, image)
        assertThat(streamSharing.effect).isEqualTo(previewImageEffect)
    }

    @Test
    fun hasPreviewImageEffect_withImageAnalysis_analysisStaysSeparate() {
        val previewImageEffect =
            FakeSurfaceEffect(PREVIEW or IMAGE_CAPTURE, surfaceProcessorInternal)
        adapter.effects = listOf(previewImageEffect)

        // Act.
        adapter.addUseCases(listOf(preview, image, analysis))

        // Assert: StreamSharing wraps preview and image; ImageAnalysis stays outside without
        // effect.
        val streamSharing = adapter.getStreamSharing()
        adapter.cameraUseCases.hasExactTypes(StreamSharing::class.java, ImageAnalysis::class.java)
        assertThat(streamSharing.children).containsExactly(preview, image)
        assertThat(streamSharing.effect).isEqualTo(previewImageEffect)
        assertThat(analysis.effect).isNull()
    }

    @Test
    fun hasPreviewImageEffect_forcedStreamSharing_effectNotAppliedToVideo() {
        val previewImageEffect =
            FakeSurfaceEffect(PREVIEW or IMAGE_CAPTURE, surfaceProcessorInternal)
        adapter.effects = listOf(previewImageEffect)

        // Act: binding all 4 use cases on default LEGACY surface manager forces StreamSharing
        // across Preview, ImageCapture, and VideoCapture.
        adapter.addUseCases(listOf(preview, image, video, analysis))

        // Assert: StreamSharing applies PREVIEW | IMAGE_CAPTURE to {preview, image} via sub-group
        // sharing so VideoCapture stays unaffected while still enabling processed snapshots.
        val streamSharing = adapter.getStreamSharing()
        adapter.cameraUseCases.hasExactTypes(StreamSharing::class.java, ImageAnalysis::class.java)
        assertThat(streamSharing.children).containsExactly(preview, image, video)
        assertThat(streamSharing.effect).isNull()
        assertThat(streamSharing.subSharingEffect).isEqualTo(previewImageEffect)
        assertThat(preview.effect).isNull()
        assertThat(image.effect).isNull()
        assertThat(video.effect).isNull()
        assertThat(analysis.effect).isNull()
    }

    @Test
    fun hasPreviewImageEffectAndVideoEffect_forcedStreamSharing_eachChildGetsOwnEffect() {
        val previewImageEffect =
            FakeSurfaceEffect(PREVIEW or IMAGE_CAPTURE, surfaceProcessorInternal)
        adapter.effects = listOf(previewImageEffect, videoEffect)

        // Act: binding all 4 use cases forces StreamSharing across Preview, ImageCapture, and
        // Video.
        adapter.addUseCases(listOf(preview, image, video, analysis))

        // Assert: StreamSharing runs PREVIEW | IMAGE_CAPTURE as sub-group sharing and VideoCapture
        // keeps its own VIDEO_CAPTURE effect.
        val streamSharing = adapter.getStreamSharing()
        adapter.cameraUseCases.hasExactTypes(StreamSharing::class.java, ImageAnalysis::class.java)
        assertThat(streamSharing.children).containsExactly(preview, image, video)
        assertThat(streamSharing.effect).isNull()
        assertThat(streamSharing.subSharingEffect).isEqualTo(previewImageEffect)
        assertThat(preview.effect).isNull()
        assertThat(image.effect).isNull()
        assertThat(video.effect).isEqualTo(videoEffect)
        assertThat(analysis.effect).isNull()
    }

    @Test
    fun hasPreviewImageEffect_forcedSharing_twoPreviews_usesSubSharingForAll() {
        val preview2 = Preview.Builder().build()
        val previewImageEffect =
            FakeSurfaceEffect(PREVIEW or IMAGE_CAPTURE, surfaceProcessorInternal)
        adapter.effects = listOf(previewImageEffect)

        adapter.addUseCases(listOf(preview, preview2, image, video, analysis))

        val streamSharing = adapter.getStreamSharing()
        assertThat(streamSharing.children).containsExactly(preview, preview2, image, video)
        assertThat(streamSharing.effect).isNull()
        assertThat(streamSharing.subSharingEffect).isEqualTo(previewImageEffect)
        assertThat(preview.effect).isNull()
        assertThat(preview2.effect).isNull()
        assertThat(image.effect).isNull()
        assertThat(video.effect).isNull()
        assertThat(analysis.effect).isNull()
    }

    @Test
    fun hasPreviewImageEffect_forcedStreamSharing_validatorAppliedToPreviewAndImageOnly() {
        val validator = androidx.core.util.Predicate<Size> { true }
        val previewImageEffectWithValidator =
            object : FakeSurfaceEffect(PREVIEW or IMAGE_CAPTURE, surfaceProcessorInternal) {
                override fun getResolutionValidator() = validator
            }
        adapter.effects = listOf(previewImageEffectWithValidator)

        adapter.addUseCases(listOf(preview, image, video, analysis))

        val streamSharing = adapter.getStreamSharing()
        assertThat(streamSharing.subSharingEffect).isEqualTo(previewImageEffectWithValidator)
        assertThat(streamSharing.hasSameChildrenEffectResolutionValidators(emptyList())).isFalse()
        assertThat(
                streamSharing.hasSameChildrenEffectResolutionValidators(
                    listOf(previewImageEffectWithValidator)
                )
            )
            .isTrue()
        assertThat(video.effect).isNull()
    }

    @Test
    fun hasPreviewImageEffect_underExtensionsWithVideo_usesSubSharing() {
        val previewImageEffect =
            FakeSurfaceEffect(PREVIEW or IMAGE_CAPTURE, surfaceProcessorInternal)
        val extensionAdapter =
            createCameraUseCaseAdapter(
                fakeCamera,
                createCoexistingRequiredRuleCameraConfig(),
            )
        extensionAdapter.effects = listOf(previewImageEffect)

        extensionAdapter.addUseCases(listOf(preview, image, video))

        val streamSharing = extensionAdapter.getStreamSharing()
        assertThat(streamSharing.children).containsExactly(preview, image, video)
        assertThat(streamSharing.effect).isNull()
        assertThat(streamSharing.subSharingEffect).isEqualTo(previewImageEffect)
        assertThat(preview.effect).isNull()
        assertThat(image.effect).isNull()
        assertThat(video.effect).isNull()
        assertThat(extensionAdapter.cameraUseCases.filterIsInstance<ImageCapture>().single().effect)
            .isNull()
    }

    @Test
    fun hasPreviewImageEffect_forcedSharing_imageAndVideoOnly_imageNotShared() {
        val previewImageEffect =
            FakeSurfaceEffect(PREVIEW or IMAGE_CAPTURE, surfaceProcessorInternal)
        val extensionAdapter =
            createCameraUseCaseAdapter(
                fakeCamera,
                createCoexistingRequiredRuleCameraConfig(),
            )
        extensionAdapter.effects = listOf(previewImageEffect)

        extensionAdapter.addUseCases(listOf(image, video))

        val streamSharing = extensionAdapter.getStreamSharing()
        assertThat(streamSharing.children).containsExactly(video)
        assertThat(streamSharing.effect).isNull()
        assertThat(streamSharing.subSharingEffect).isNull()
        assertThat(extensionAdapter.cameraUseCases).containsExactly(streamSharing, image)
        assertThat(video.effect).isNull()

        val retryManager = FakeCameraDeviceSurfaceManager()
        retryManager.setValidSurfaceCombos(setOf(listOf(INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE)))
        val retryAdapter =
            CameraUseCaseAdapter(
                    fakeCamera,
                    FakeCameraCoordinator(),
                    StreamSpecsCalculatorImpl(useCaseConfigFactory, retryManager),
                    useCaseConfigFactory,
                )
                .apply { adaptersToDetach.add(this) }
        retryAdapter.effects = listOf(previewImageEffect)
        assertThrows<CameraException> { retryAdapter.addUseCases(listOf(image, video)) }
    }

    @Test
    fun hasPreviewImageEffect_combinationRetryWithVideo_usesSubSharing() {
        val previewImageEffect =
            FakeSurfaceEffect(PREVIEW or IMAGE_CAPTURE, surfaceProcessorInternal)
        val retryManager = FakeCameraDeviceSurfaceManager()
        retryManager.setValidSurfaceCombos(setOf(listOf(INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE)))
        val retryAdapter =
            CameraUseCaseAdapter(
                    fakeCamera,
                    FakeCameraCoordinator(),
                    StreamSpecsCalculatorImpl(useCaseConfigFactory, retryManager),
                    useCaseConfigFactory,
                )
                .apply { adaptersToDetach.add(this) }
        retryAdapter.effects = listOf(previewImageEffect)

        retryAdapter.addUseCases(listOf(preview, image, video))

        val streamSharing = retryAdapter.getStreamSharing()
        assertThat(streamSharing.children).containsExactly(preview, image, video)
        assertThat(streamSharing.effect).isNull()
        assertThat(streamSharing.subSharingEffect).isEqualTo(previewImageEffect)
        assertThat(preview.effect).isNull()
        assertThat(image.effect).isNull()
        assertThat(video.effect).isNull()
    }

    @Test
    fun hasPreviewImageEffect_ultraHighResolutionImageCapture_throws() {
        val fakeCameraInfo =
            FakeCameraInfoInternal().apply { isUltraHighResolutionSensorSupported = true }
        val uhrAdapter = createCameraUseCaseAdapter(FakeCamera(null, fakeCameraInfo))
        val previewImageEffect =
            FakeSurfaceEffect(PREVIEW or IMAGE_CAPTURE, surfaceProcessorInternal)
        uhrAdapter.effects = listOf(previewImageEffect)
        val uhrImageCapture =
            ImageCapture.Builder().setUltraHighResolutionSensorEnabled(true).build()

        assertThrows<CameraException> { uhrAdapter.addUseCases(listOf(preview, uhrImageCapture)) }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("StreamSharing")
            }
    }

    @SdkSuppress(minSdkVersion = 34)
    @Test
    fun hasPreviewImageEffect_ultraHdrImageCapture_throws() {
        val fakeManager = FakeCameraDeviceSurfaceManager()
        fakeManager.setValidSurfaceCombos(
            setOf(listOf(INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE, JPEG_R))
        )
        val uhrHdrAdapter =
            CameraUseCaseAdapter(
                    FakeCamera("fakeCameraId"),
                    FakeCameraCoordinator(),
                    StreamSpecsCalculatorImpl(useCaseConfigFactory, fakeManager),
                    useCaseConfigFactory,
                )
                .apply { adaptersToDetach.add(this) }
        val previewImageEffect =
            FakeSurfaceEffect(PREVIEW or IMAGE_CAPTURE, surfaceProcessorInternal)
        uhrHdrAdapter.effects = listOf(previewImageEffect)
        val ultraHdrImage =
            ImageCapture.Builder()
                .setOutputFormat(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR)
                .build()

        assertThrows<CameraException> { uhrHdrAdapter.addUseCases(listOf(preview, ultraHdrImage)) }
            .hasCauseThat()
            .hasMessageThat()
            .contains("Ultra HDR")
    }

    @Test
    @org.robolectric.annotation.Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun hasPreviewImageEffect_displayP3ColorSpace_checksEffectSupport() {
        val colorAdapter = createCameraUseCaseAdapter(fakeCamera)
        val customEffect = FakeSurfaceEffect(PREVIEW or IMAGE_CAPTURE, surfaceProcessorInternal)
        val p3CapableEffect =
            object :
                CameraEffect(
                    PREVIEW or IMAGE_CAPTURE,
                    mainThreadExecutor(),
                    surfaceProcessorInternal,
                    {},
                ) {
                override fun isColorSpaceSupported(
                    colorSpace: androidx.camera.core.ColorSpace
                ): Boolean =
                    colorSpace == androidx.camera.core.ColorSpace.UNSPECIFIED ||
                        colorSpace == androidx.camera.core.ColorSpace.SRGB ||
                        colorSpace == androidx.camera.core.ColorSpace.DISPLAY_P3
            }

        colorAdapter.effects = listOf(customEffect)
        colorAdapter.colorSpace = androidx.camera.core.ColorSpace.DISPLAY_P3
        assertThrows<CameraException> { colorAdapter.addUseCases(listOf(preview, image)) }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("does not support color space")
            }

        colorAdapter.effects = listOf(p3CapableEffect)
        colorAdapter.addUseCases(listOf(preview, image))
        val streamSharing = colorAdapter.getStreamSharing()
        assertThat(streamSharing.effect).isEqualTo(p3CapableEffect)
        assertThat(requireNotNull(streamSharing.attachedStreamSpec).colorSpace)
            .isEqualTo(androidx.camera.core.ColorSpace.DISPLAY_P3)
        colorAdapter.removeUseCases(listOf(preview, image))
    }

    @Test
    fun updateEffects_effectsAddedAndRemoved() {
        // Arrange.
        val useCases = listOf(preview, video, image)

        // Act: update use cases with effects.
        CameraUseCaseAdapter.updateEffects(effects, useCases, emptyList())
        // Assert: UseCase have effects
        assertThat(preview.effect).isEqualTo(previewEffect)
        assertThat(image.effect).isEqualTo(imageEffect)
        assertThat(video.effect).isEqualTo(videoEffect)

        // Act: update again with no effects.
        CameraUseCaseAdapter.updateEffects(listOf(), useCases, emptyList())
        // Assert: use cases no longer has effects.
        assertThat(preview.effect).isNull()
        assertThat(image.effect).isNull()
        assertThat(video.effect).isNull()
    }

    @Test
    fun addUseCases_whenCalculationFails_doesNotMutateEffectsOnAddedUseCases() {
        // Arrange: bind preview with previewEffect first, then restrict valid surface combos so
        // adding image fails calculation.
        adapter.effects = listOf(previewEffect, imageEffect)
        adapter.addUseCases(listOf(preview))
        assertThat(preview.effect).isEqualTo(previewEffect)
        fakeCameraDeviceSurfaceManager.setValidSurfaceCombos(
            setOf(listOf(INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE))
        )

        // Act: attempt to add image, which fails surface combination validation.
        assertThrows<CameraException> { adapter.addUseCases(listOf(image)) }

        // Assert: preview retains its effect, and image (which failed to bind) was not mutated.
        assertThat(preview.effect).isEqualTo(previewEffect)
        assertThat(image.effect).isNull()
    }

    @Test
    fun simulateAddUseCases_doesNotMutateEffectsOnSimulatedOrBoundUseCases() {
        // Arrange: bind preview to adapter with previewEffect.
        adapter.effects = listOf(previewEffect)
        adapter.addUseCases(listOf(preview))
        assertThat(preview.effect).isEqualTo(previewEffect)

        // Act 1: simulate adding image on adapter (which has imageEffect configured).
        adapter.effects = listOf(previewEffect, imageEffect)
        adapter.simulateAddUseCases(
            setOf(image),
            /*featureGroup=*/ null,
            /*findSupportedFrameRateRanges=*/ false,
        )

        // Assert 1: simulated UseCase does not have its effect mutated.
        assertThat(image.effect).isNull()
        assertThat(preview.effect).isEqualTo(previewEffect)

        // Act 2: simulate adding already-bound preview on a fresh temporary adapter (like
        // UseCaseAdditionSimulator) that has no effects configured.
        val simulatorAdapter = createCameraUseCaseAdapter(fakeCamera)
        simulatorAdapter.simulateAddUseCases(
            setOf(preview),
            /*featureGroup=*/ null,
            /*findSupportedFrameRateRanges=*/ false,
        )

        // Assert 2: preview's effect from its active binding is not cleared by the simulation.
        assertThat(preview.effect).isEqualTo(previewEffect)
    }

    @Test
    fun addAdditionalUseCase_whenEffectsChange_streamSharingRecreated() {
        // Arrange: bind preview, video, and image so StreamSharing is created without effects.
        adapter.addUseCases(setOf(preview, video, image))
        val initialStreamSharing = adapter.getStreamSharing()
        assertThat(initialStreamSharing.hasSameChildrenEffectResolutionValidators(emptyList()))
            .isTrue()

        // Act: configure a child-only effect with a resolution validator on video and add analysis.
        val validator = androidx.core.util.Predicate<Size> { true }
        val videoEffectWithValidator =
            object : FakeSurfaceEffect(VIDEO_CAPTURE, surfaceProcessorInternal) {
                override fun getResolutionValidator() = validator
            }
        adapter.effects = listOf(videoEffectWithValidator)
        adapter.addUseCases(setOf(analysis))

        // Assert: StreamSharing is recreated with the updated child effect resolution validator.
        val updatedStreamSharing = adapter.getStreamSharing()
        assertThat(updatedStreamSharing).isNotSameInstanceAs(initialStreamSharing)
        assertThat(
                updatedStreamSharing.hasSameChildrenEffectResolutionValidators(
                    listOf(videoEffectWithValidator)
                )
            )
            .isTrue()
        assertThat(video.effect).isEqualTo(videoEffectWithValidator)
    }

    @Test
    fun previewEffectWithValidatorAndPreviewVideoSharing_streamSharingRecreatedWhenAdded() {
        // Arrange: bind preview, video, and image so StreamSharing is created without effects.
        adapter.addUseCases(setOf(preview, video, image))
        val initialStreamSharing = adapter.getStreamSharing()
        assertThat(initialStreamSharing.hasSameChildrenEffectResolutionValidators(emptyList()))
            .isTrue()

        // Act: configure a Preview-only effect with a resolution validator and add analysis.
        val previewValidator = androidx.core.util.Predicate<Size> { true }
        val previewEffectWithValidator =
            object : FakeSurfaceEffect(PREVIEW, surfaceProcessorInternal) {
                override fun getResolutionValidator() = previewValidator
            }
        adapter.effects = listOf(previewEffectWithValidator)
        adapter.addUseCases(setOf(analysis))

        // Assert: StreamSharing is recreated with the updated validator applied only to Preview.
        val updatedStreamSharing = adapter.getStreamSharing()
        assertThat(updatedStreamSharing).isNotSameInstanceAs(initialStreamSharing)
        assertThat(updatedStreamSharing.hasSameChildrenEffectResolutionValidators(emptyList()))
            .isFalse()
        assertThat(
                updatedStreamSharing.hasSameChildrenEffectResolutionValidators(
                    listOf(previewEffectWithValidator)
                )
            )
            .isTrue()
        assertThat(updatedStreamSharing.effect).isNull()
        assertThat(preview.effect).isEqualTo(previewEffectWithValidator)
        assertThat(video.effect).isNull()
    }

    @Test
    fun subSharingEffectChangedWithoutValidator_streamSharingRecreated() {
        val preview2 = Preview.Builder().build()
        adapter.addUseCases(setOf(preview, preview2, video, image))
        val initialStreamSharing = adapter.getStreamSharing()
        assertThat(initialStreamSharing.subSharingEffect).isNull()

        adapter.effects = listOf(previewEffect)
        adapter.addUseCases(setOf(analysis))
        val addedStreamSharing = adapter.getStreamSharing()
        assertThat(addedStreamSharing).isNotSameInstanceAs(initialStreamSharing)
        assertThat(addedStreamSharing.subSharingEffect).isEqualTo(previewEffect)
        assertThat(preview.effect).isNull()
        assertThat(preview2.effect).isNull()

        val otherPreviewEffect = FakeSurfaceEffect(PREVIEW, surfaceProcessorInternal)
        adapter.effects = listOf(otherPreviewEffect)
        adapter.removeUseCases(setOf(analysis))
        val swappedStreamSharing = adapter.getStreamSharing()
        assertThat(swappedStreamSharing).isNotSameInstanceAs(addedStreamSharing)
        assertThat(swappedStreamSharing.subSharingEffect).isEqualTo(otherPreviewEffect)

        adapter.effects = emptyList()
        adapter.addUseCases(setOf(analysis))
        val removedStreamSharing = adapter.getStreamSharing()
        assertThat(removedStreamSharing).isNotSameInstanceAs(swappedStreamSharing)
        assertThat(removedStreamSharing.subSharingEffect).isNull()
    }

    @Test
    fun subSharingEffectWithValidator_validatorAppliedToMatchedChildrenOnly() {
        val preview2 = Preview.Builder().build()
        val previewValidator = androidx.core.util.Predicate<Size> { true }
        val previewEffectWithValidator =
            object : FakeSurfaceEffect(PREVIEW, surfaceProcessorInternal) {
                override fun getResolutionValidator() = previewValidator
            }
        adapter.effects = listOf(previewEffectWithValidator)

        adapter.addUseCases(setOf(preview, preview2, video, image))

        val streamSharing = adapter.getStreamSharing()
        assertThat(streamSharing.subSharingEffect).isEqualTo(previewEffectWithValidator)
        assertThat(streamSharing.hasSameChildrenEffectResolutionValidators(emptyList())).isFalse()
        assertThat(
                streamSharing.hasSameChildrenEffectResolutionValidators(
                    listOf(previewEffectWithValidator)
                )
            )
            .isTrue()
        assertThat(video.effect).isNull()
    }

    @Test
    fun hasImageEffect_underExtensionsPreviewVideo_placeholderDoesNotGetEffect() {
        val extensionAdapter =
            createCameraUseCaseAdapter(
                fakeCamera,
                createCoexistingRequiredRuleCameraConfig(),
            )
        extensionAdapter.effects = listOf(imageEffect)

        extensionAdapter.addUseCases(listOf(preview, video))

        val streamSharing = extensionAdapter.getStreamSharing()
        assertThat(streamSharing.children).containsExactly(preview, video)
        assertThat(extensionAdapter.cameraUseCases.filterIsInstance<ImageCapture>().single().effect)
            .isNull()
        assertThat(preview.effect).isNull()
        assertThat(video.effect).isNull()
    }

    @Test
    fun hasPreviewEffect_underExtensionsImageOnly_placeholderDoesNotStealEffect() {
        val extensionAdapter =
            createCameraUseCaseAdapter(
                fakeCamera,
                createCoexistingRequiredRuleCameraConfig(),
            )
        extensionAdapter.effects = listOf(previewEffect)

        extensionAdapter.addUseCases(listOf(image))

        assertThat(extensionAdapter.cameraUseCases.filterIsInstance<Preview>().single().effect)
            .isNull()
        assertThat(image.effect).isNull()
    }

    @Test
    fun resolveEffects_streamSharingSubEffect_excludedFromChildrenWhileUnmatchedChildGetsOtherEffect() {
        val preview2 = Preview.Builder().build()
        adapter.effects = listOf(previewEffect, videoEffect)
        adapter.addUseCases(setOf(preview, preview2, video, image))
        val streamSharing = adapter.getStreamSharing()
        assertThat(streamSharing.subSharingEffect).isEqualTo(previewEffect)

        val resolvedEffects =
            CameraUseCaseAdapter.resolveEffects(
                listOf(previewEffect, videoEffect),
                listOf(streamSharing),
                setOf(preview, preview2, video, image),
            )

        assertThat(resolvedEffects).containsExactly(video, videoEffect)
    }

    @Test
    fun resolveEffects_cameraUseCasesMatchedFirst_appOnlyUseCasesGetUnusedEffects() {
        // Act: preview (camera use case) and video (app-only use case) both support sharedEffect.
        val resolvedEffects =
            CameraUseCaseAdapter.resolveEffects(
                listOf(sharedEffect, imageEffect),
                listOf(preview, image),
                listOf(preview, video, image),
            )

        // Assert: the camera use case takes sharedEffect, so video gets nothing. UseCases are not
        // mutated.
        assertThat(resolvedEffects).containsExactly(preview, sharedEffect, image, imageEffect)
        assertThat(preview.effect).isNull()
        assertThat(image.effect).isNull()
        assertThat(video.effect).isNull()
    }

    @Test
    fun resolveEffects_appOnlyUseCaseGetsEffectNotUsedByCameraUseCases() {
        val resolvedEffects =
            CameraUseCaseAdapter.resolveEffects(
                listOf(previewEffect, videoEffect),
                listOf(preview),
                listOf(preview, video),
            )

        assertThat(resolvedEffects).containsExactly(preview, previewEffect, video, videoEffect)
    }

    @Test
    fun resolveEffects_noEffects_returnsEmptyMap() {
        assertThat(CameraUseCaseAdapter.resolveEffects(emptyList(), listOf(preview), emptyList()))
            .isEmpty()
    }

    @Test(expected = IllegalStateException::class)
    fun resolveEffectsWithDuplicateTargets_throwsException() {
        CameraUseCaseAdapter.resolveEffects(
            listOf(previewEffect, sharedEffect),
            listOf(preview),
            emptyList(),
        )
    }

    @Test
    fun removeUseCases_releasesEffectOfRemovedUseCase() {
        // Arrange.
        adapter.effects = listOf(previewEffect, imageEffect)
        adapter.addUseCases(listOf(preview, image))
        assertThat(image.effect).isEqualTo(imageEffect)

        // Act.
        adapter.removeUseCases(listOf(image))

        // Assert: the removed use case no longer references its effect.
        assertThat(image.effect).isNull()
        assertThat(preview.effect).isEqualTo(previewEffect)
    }

    @RequiresApi(23)
    private fun createAdapterWithSupportedCameraOperations(
        @AdapterCameraInfo.CameraOperation supportedOps: Set<Int>
    ): CameraUseCaseAdapter {
        fakeCameraInfo.setCameraExtensionCapabilities(
            CameraExtensionMode.BOKEH,
            FakeCameraExtensionCapabilities(supportedCameraOperations = supportedOps),
        )
        val cameraConfig: CameraConfig = FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH)
        return createCameraUseCaseAdapter(fakeCamera, cameraConfig)
    }

    @Test
    fun cameraControlFailed_whenNoCameraOperationsSupported(): Unit = runBlocking {
        // 1. Arrange
        val cameraUseCaseAdapter =
            createAdapterWithSupportedCameraOperations(supportedOps = emptySet())

        // 2. Act && Assert
        assertThrows<IllegalStateException> {
            cameraUseCaseAdapter.cameraControl.setZoomRatio(1.0f).await()
        }
        assertThrows<IllegalStateException> {
            cameraUseCaseAdapter.cameraControl.setLinearZoom(1.0f).await()
        }
        assertThrows<IllegalStateException> {
            cameraUseCaseAdapter.cameraControl.enableTorch(true).await()
        }
        assertThrows<IllegalStateException> {
            cameraUseCaseAdapter.cameraControl
                .startFocusAndMetering(getFocusMeteringAction())
                .await()
        }
        assertThrows<IllegalStateException> {
            cameraUseCaseAdapter.cameraControl.setExposureCompensationIndex(0).await()
        }
    }

    private fun getFocusMeteringAction(
        meteringMode: Int = FLAG_AF or FLAG_AE or FLAG_AWB
    ): FocusMeteringAction {
        val pointFactory = SurfaceOrientedMeteringPointFactory(1f, 1f)
        return FocusMeteringAction.Builder(pointFactory.createPoint(0.5f, 0.5f), meteringMode)
            .build()
    }

    @Test
    fun zoomEnabled_whenZoomOperationsSupported(): Unit = runBlocking {
        // 1. Arrange
        val cameraUseCaseAdapter =
            createAdapterWithSupportedCameraOperations(
                supportedOps = setOf(AdapterCameraInfo.CAMERA_OPERATION_ZOOM)
            )

        // 2. Act && Assert
        cameraUseCaseAdapter.cameraControl.setZoomRatio(2.0f).await()
        assertThat(fakeCameraControl.zoomRatio).isEqualTo(2.0f)
        cameraUseCaseAdapter.cameraControl.setLinearZoom(1.0f).await()
        assertThat(fakeCameraControl.linearZoom).isEqualTo(1.0f)
    }

    @Test
    fun torchEnabled_whenTorchOperationSupported(): Unit = runBlocking {
        // 1. Arrange
        val cameraUseCaseAdapter =
            createAdapterWithSupportedCameraOperations(
                supportedOps = setOf(AdapterCameraInfo.CAMERA_OPERATION_TORCH)
            )

        // 2. Act
        cameraUseCaseAdapter.cameraControl.enableTorch(true).await()

        // 3. Assert
        assertThat(fakeCameraControl.torchEnabled).isEqualTo(true)
    }

    @Test
    fun focusMetering_afEnabled_whenAfOperationSupported(): Unit = runBlocking {
        // 1. Arrange
        val cameraUseCaseAdapter =
            createAdapterWithSupportedCameraOperations(
                supportedOps =
                    setOf(
                        AdapterCameraInfo.CAMERA_OPERATION_AUTO_FOCUS,
                        AdapterCameraInfo.CAMERA_OPERATION_AF_REGION,
                    )
            )

        // 2. Act
        cameraUseCaseAdapter.cameraControl.startFocusAndMetering(getFocusMeteringAction()).await()

        // 3. Assert
        // Only AF point remains, AE/AWB points removed.
        assertThat(fakeCameraControl.lastSubmittedFocusMeteringAction?.meteringPointsAf?.size)
            .isEqualTo(1)
        assertThat(fakeCameraControl.lastSubmittedFocusMeteringAction?.meteringPointsAe).isEmpty()
        assertThat(fakeCameraControl.lastSubmittedFocusMeteringAction?.meteringPointsAwb).isEmpty()
    }

    @Test
    fun focusMetering_aeEnabled_whenAeOperationsSupported(): Unit = runBlocking {
        // 1. Arrange
        val cameraUseCaseAdapter =
            createAdapterWithSupportedCameraOperations(
                supportedOps = setOf(AdapterCameraInfo.CAMERA_OPERATION_AE_REGION)
            )

        // 2. Act
        cameraUseCaseAdapter.cameraControl.startFocusAndMetering(getFocusMeteringAction()).await()

        // 3. Assert
        // Only AE point remains, AF/AWB points removed.
        assertThat(fakeCameraControl.lastSubmittedFocusMeteringAction?.meteringPointsAe?.size)
            .isEqualTo(1)
        assertThat(fakeCameraControl.lastSubmittedFocusMeteringAction?.meteringPointsAf).isEmpty()
        assertThat(fakeCameraControl.lastSubmittedFocusMeteringAction?.meteringPointsAwb).isEmpty()
    }

    @Test
    fun focusMetering_awbEnabled_whenAwbOperationsSupported(): Unit = runBlocking {
        // 1. Arrange
        val cameraUseCaseAdapter =
            createAdapterWithSupportedCameraOperations(
                supportedOps = setOf(AdapterCameraInfo.CAMERA_OPERATION_AWB_REGION)
            )

        // 2. Act
        cameraUseCaseAdapter.cameraControl.startFocusAndMetering(getFocusMeteringAction()).await()

        // 3. Assert
        // Only AWB point remains, AF/AE points removed.
        assertThat(fakeCameraControl.lastSubmittedFocusMeteringAction?.meteringPointsAwb?.size)
            .isEqualTo(1)
        assertThat(fakeCameraControl.lastSubmittedFocusMeteringAction?.meteringPointsAf).isEmpty()
        assertThat(fakeCameraControl.lastSubmittedFocusMeteringAction?.meteringPointsAe).isEmpty()
    }

    @Test
    fun focusMetering_disabled_whenNoneIsSupported(): Unit = runBlocking {
        // 1. Arrange
        val cameraUseCaseAdapter =
            createAdapterWithSupportedCameraOperations(
                supportedOps = setOf(AdapterCameraInfo.CAMERA_OPERATION_AE_REGION)
            )

        // 2. Act && Assert
        assertThrows<IllegalStateException> {
            cameraUseCaseAdapter.cameraControl
                .startFocusAndMetering(getFocusMeteringAction(FLAG_AF or FLAG_AWB))
                .await()
        }
        assertThat(fakeCameraControl.lastSubmittedFocusMeteringAction).isNull()
    }

    @Test
    fun exposureEnabled_whenExposureOperationSupported(): Unit = runBlocking {
        // 1. Arrange
        val cameraUseCaseAdapter =
            createAdapterWithSupportedCameraOperations(
                supportedOps = setOf(AdapterCameraInfo.CAMERA_OPERATION_EXPOSURE_COMPENSATION)
            )

        // 2. Act
        cameraUseCaseAdapter.cameraControl.setExposureCompensationIndex(0).await()

        // 3. Assert
        assertThat(fakeCameraControl.exposureCompensationIndex).isEqualTo(0)
    }

    @Test
    fun cameraInfo_returnsDisabledState_AllOpsDisabled(): Unit = runBlocking {
        // 1. Arrange
        val cameraUseCaseAdapter =
            createAdapterWithSupportedCameraOperations(supportedOps = emptySet())

        // 2. Act && Assert
        // Zoom is disabled
        val zoomState = cameraUseCaseAdapter.cameraInfo.zoomState.value!!
        assertThat(zoomState.minZoomRatio).isEqualTo(1f)
        assertThat(zoomState.maxZoomRatio).isEqualTo(1f)
        assertThat(zoomState.zoomRatio).isEqualTo(1f)
        assertThat(zoomState.linearZoom).isEqualTo(0f)

        // Flash is disabled
        assertThat(cameraUseCaseAdapter.cameraInfo.hasFlashUnit()).isFalse()

        // Torch is disabled.
        assertThat(cameraUseCaseAdapter.cameraInfo.torchState.value).isEqualTo(TorchState.OFF)

        // FocusMetering is disabled.
        assertThat(
                cameraUseCaseAdapter.cameraInfo.isFocusMeteringSupported(getFocusMeteringAction())
            )
            .isFalse()

        // ExposureCompensation is disabled.
        assertThat(cameraUseCaseAdapter.cameraInfo.exposureState.isExposureCompensationSupported)
            .isFalse()
        assertThat(cameraUseCaseAdapter.cameraInfo.exposureState.exposureCompensationRange)
            .isEqualTo(Range(0, 0))
        assertThat(cameraUseCaseAdapter.cameraInfo.exposureState.exposureCompensationStep)
            .isEqualTo(Rational.ZERO)
        assertThat(cameraUseCaseAdapter.cameraInfo.exposureState.exposureCompensationIndex)
            .isEqualTo(0)
    }

    @Test
    fun cameraInfo_zoomEnabled(): Unit = runBlocking {
        // 1. Arrange
        val cameraUseCaseAdapter =
            createAdapterWithSupportedCameraOperations(
                supportedOps = setOf(AdapterCameraInfo.CAMERA_OPERATION_ZOOM)
            )
        fakeCameraInfo.setZoom(10f, 0.6f, 10f, 1f)

        // 2. Act
        val zoomState = cameraUseCaseAdapter.cameraInfo.zoomState.value!!

        // 3. Assert
        val fakeZoomState = fakeCameraInfo.zoomState.value!!
        assertThat(zoomState.zoomRatio).isEqualTo(fakeZoomState.zoomRatio)
        assertThat(zoomState.minZoomRatio).isEqualTo(fakeZoomState.minZoomRatio)
        assertThat(zoomState.maxZoomRatio).isEqualTo(fakeZoomState.maxZoomRatio)
        assertThat(zoomState.linearZoom).isEqualTo(fakeZoomState.linearZoom)
    }

    @Test
    fun cameraInfo_torchEnabled(): Unit = runBlocking {
        // 1. Arrange
        val cameraUseCaseAdapter =
            createAdapterWithSupportedCameraOperations(
                supportedOps = setOf(AdapterCameraInfo.CAMERA_OPERATION_TORCH)
            )
        fakeCameraInfo.setTorch(TorchState.ON)

        // 2. Act && Assert
        assertThat(cameraUseCaseAdapter.cameraInfo.torchState.value)
            .isEqualTo(fakeCameraInfo.torchState.value)
    }

    @Test
    fun cameraInfo_afEnabled(): Unit = runBlocking {
        // 1. Arrange
        val cameraUseCaseAdapter =
            createAdapterWithSupportedCameraOperations(
                supportedOps =
                    setOf(
                        AdapterCameraInfo.CAMERA_OPERATION_AUTO_FOCUS,
                        AdapterCameraInfo.CAMERA_OPERATION_AF_REGION,
                    )
            )
        fakeCameraInfo.setIsFocusMeteringSupported(true)

        // 2. Act && Assert
        assertThat(
                cameraUseCaseAdapter.cameraInfo.isFocusMeteringSupported(getFocusMeteringAction())
            )
            .isTrue()
    }

    @Test
    fun cameraInfo_exposureExposureEnabled(): Unit = runBlocking {
        // 1. Arrange
        val cameraUseCaseAdapter =
            createAdapterWithSupportedCameraOperations(
                supportedOps = setOf(AdapterCameraInfo.CAMERA_OPERATION_EXPOSURE_COMPENSATION)
            )
        fakeCameraInfo.setExposureState(2, Range.create(0, 10), Rational(1, 1), true)

        // 2. Act && Assert
        assertThat(cameraUseCaseAdapter.cameraInfo.exposureState.exposureCompensationIndex)
            .isEqualTo(fakeCameraInfo.exposureState.exposureCompensationIndex)
        assertThat(cameraUseCaseAdapter.cameraInfo.exposureState.exposureCompensationRange)
            .isEqualTo(fakeCameraInfo.exposureState.exposureCompensationRange)
        assertThat(cameraUseCaseAdapter.cameraInfo.exposureState.exposureCompensationStep)
            .isEqualTo(fakeCameraInfo.exposureState.exposureCompensationStep)
        assertThat(cameraUseCaseAdapter.cameraInfo.exposureState.isExposureCompensationSupported)
            .isEqualTo(fakeCameraInfo.exposureState.isExposureCompensationSupported)
    }

    @Test
    fun cameraInfo_flashEnabled(): Unit = runBlocking {
        // 1. Arrange
        val cameraUseCaseAdapter =
            createAdapterWithSupportedCameraOperations(
                supportedOps = setOf(AdapterCameraInfo.CAMERA_OPERATION_FLASH)
            )

        // 2. Act && Assert
        assertThat(cameraUseCaseAdapter.cameraInfo.hasFlashUnit())
            .isEqualTo(fakeCameraInfo.hasFlashUnit())
    }

    @Test
    fun cameraInfo_postviewSupported(): Unit = runBlocking {
        // 1. Arrange
        val cameraUseCaseAdapter =
            createCameraUseCaseAdapter(fakeCamera, FakeCameraConfig(postviewSupported = true))
        val cameraInfoInternal = cameraUseCaseAdapter.cameraInfo as CameraInfoInternal
        // 2. Act && Assert
        assertThat(cameraInfoInternal.isPostviewSupported).isTrue()
    }

    @Test
    fun cameraInfo_captureProcessProgressSupported(): Unit = runBlocking {
        // 1. Arrange
        val cameraUseCaseAdapter =
            createCameraUseCaseAdapter(
                fakeCamera,
                FakeCameraConfig(captureProcessProgressSupported = true),
            )
        val cameraInfoInternal = cameraUseCaseAdapter.cameraInfo as CameraInfoInternal

        // 2. Act && Assert
        assertThat(cameraInfoInternal.isCaptureProcessProgressSupported).isTrue()
    }

    @Test
    fun returnsCorrectExtensionModeFromAdapterCameraControl() {
        val cameraUseCaseAdapter =
            createCameraUseCaseAdapter(
                fakeCamera,
                FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH),
            )

        val cameraControl = cameraUseCaseAdapter.cameraControl
        assertThat(cameraControl).isInstanceOf(AdapterCameraControl::class.java)
        assertThat((cameraControl as AdapterCameraControl).extensionMode)
            .isEqualTo(CameraExtensionMode.BOKEH)
    }

    @Test
    fun generateCameraId_isDualCameraRecording() {
        val cameraUseCaseAdapter1 = createCameraUseCaseAdapter(fakeCamera)
        val cameraUseCaseAdapter2 =
            createCameraUseCaseAdapter(fakeCamera, secondaryCamera = fakeSecondaryCamera)
        assertThat(cameraUseCaseAdapter1.adapterIdentifier)
            .isNotEqualTo(cameraUseCaseAdapter2.adapterIdentifier)
    }

    @Test
    fun generateCameraId_isNotDualCameraRecording() {
        val cameraUseCaseAdapter1 = createCameraUseCaseAdapter(fakeCamera)
        val cameraUseCaseAdapter2 = createCameraUseCaseAdapter(fakeCamera, secondaryCamera = null)
        assertThat(cameraUseCaseAdapter1.adapterIdentifier)
            .isEqualTo(cameraUseCaseAdapter2.adapterIdentifier)
    }

    @Test
    fun generateCameraId_sameWithIdenticalCameraConfig() {
        val cameraConfig = FakeCameraConfig()
        val cameraUseCaseAdapter1 = createCameraUseCaseAdapter(fakeCamera, cameraConfig)
        val cameraUseCaseAdapter2 = createCameraUseCaseAdapter(fakeCamera, cameraConfig)
        assertThat(cameraUseCaseAdapter1.adapterIdentifier)
            .isEqualTo(cameraUseCaseAdapter2.adapterIdentifier)
    }

    @Test
    fun generateCameraId_differsWithDifferentCameraConfig() {
        val cameraConfig = FakeCameraConfig()
        val cameraConfig2 = FakeCameraConfig()
        val cameraUseCaseAdapter1 = createCameraUseCaseAdapter(fakeCamera, cameraConfig)
        val cameraUseCaseAdapter2 = createCameraUseCaseAdapter(fakeCamera, cameraConfig2)
        assertThat(cameraUseCaseAdapter1.adapterIdentifier)
            .isNotEqualTo(cameraUseCaseAdapter2.adapterIdentifier)
    }

    @Test
    fun generateCameraId_differsWhenOneHasConfigAndOtherDoesNot() {
        val cameraConfig = FakeCameraConfig()
        val cameraUseCaseAdapter1 = createCameraUseCaseAdapter(fakeCamera, cameraConfig)
        val cameraUseCaseAdapter2 = createCameraUseCaseAdapter(fakeCamera)
        assertThat(cameraUseCaseAdapter1.adapterIdentifier)
            .isNotEqualTo(cameraUseCaseAdapter2.adapterIdentifier)
    }

    @Test
    fun setSessionTypeAndFrameRate_updatesUseCaseConfig() {
        // Arrange: create use cases.
        val fakeUseCase1 = FakeUseCase()
        val fakeUseCase2 = FakeUseCase()
        fakeCameraInfo.setSupportedHighSpeedResolutions(FPS_120_120, listOf(RESOLUTION_1080P))

        // Act: set session config, target frame rate and add use cases.
        val sessionType = SESSION_TYPE_HIGH_SPEED
        val frameRate = FPS_120_120
        adapter.sessionType = sessionType
        adapter.frameRate = frameRate
        adapter.addUseCases(listOf(fakeUseCase1, fakeUseCase2))

        // Assert: use case configs are updated.
        assertThat(fakeUseCase1.currentConfig.retrieveOption(OPTION_SESSION_TYPE))
            .isEqualTo(sessionType)
        assertThat(fakeUseCase1.currentConfig.retrieveOption(OPTION_TARGET_FRAME_RATE))
            .isEqualTo(frameRate)
        assertThat(fakeUseCase1.currentConfig.retrieveOption(OPTION_IS_STRICT_FRAME_RATE_REQUIRED))
            .isTrue()
        assertThat(fakeUseCase2.currentConfig.retrieveOption(OPTION_SESSION_TYPE))
            .isEqualTo(sessionType)
        assertThat(fakeUseCase2.currentConfig.retrieveOption(OPTION_TARGET_FRAME_RATE))
            .isEqualTo(frameRate)
        assertThat(fakeUseCase2.currentConfig.retrieveOption(OPTION_IS_STRICT_FRAME_RATE_REQUIRED))
            .isTrue()
    }

    @Test
    fun setFrameRate_withUseCaseTargetFrameRateSet_overrideUseCaseTargetFrameRate() {
        // Arrange.
        val fakeUseCase = FakeUseCaseConfig.Builder().setTargetFrameRate(Range(30, 30)).build()
        adapter.frameRate = Range(60, 60)

        // Act.
        adapter.addUseCases(setOf(fakeUseCase))

        // Assert.
        assertThat(fakeUseCase.currentConfig.targetFrameRate).isEqualTo(Range(60, 60))
        assertThat(fakeUseCase.currentConfig.isStrictFrameRateRequired).isTrue()
    }

    private fun addUltraHdrSupport() {
        fakeCameraInfo.setSupportedResolutions(JPEG_R, listOf(Size(1920, 1080)))
        fakeCameraDeviceSurfaceManager.addValidSurfaceCombo(
            listOf(INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE, JPEG_R)
        )
    }

    private fun createFakeVideoCaptureUseCase(dynamicRange: DynamicRange? = null): FakeUseCase {
        return FakeUseCaseConfig.Builder()
            .setCaptureType(CaptureType.VIDEO_CAPTURE)
            .setSurfaceOccupancyPriority(0)
            .apply { dynamicRange?.let { setDynamicRange(it) } }
            .build()
            .apply { this.supportedEffectTargets = setOf(VIDEO_CAPTURE) }
    }

    private fun setRedmiNote12Device() {
        ShadowBuild.setBrand("Redmi")
        ShadowBuild.setManufacturer("Xiaomi")
        ShadowBuild.setDevice("tapas")
    }

    private fun setSamsungDevice() {
        ShadowBuild.setBrand("samsung")
        ShadowBuild.setManufacturer("samsung")
    }

    private fun setPreviewAndVideoStreamSpecs(previewResolution: Size) {
        fakeCameraDeviceSurfaceManager.setSuggestedStreamSpec(
            CAMERA_ID,
            PreviewConfig::class.java,
            StreamSpec.builder(previewResolution).build(),
        )
        fakeCameraDeviceSurfaceManager.setSuggestedStreamSpec(
            CAMERA_ID,
            FakeUseCaseConfig::class.java,
            StreamSpec.builder(Size(1920, 1080)).setDynamicRange(HLG_10_BIT).build(),
        )
    }

    private fun UseCase.isSurfaceProcessingForceEnabled(): Boolean =
        currentConfig.retrieveOption(UseCaseConfig.OPTION_FORCE_ENABLE_SURFACE_PROCESSING, false)
            ?: false

    private fun Preview.getPreferredAspectRatio(): Int =
        requireNotNull(currentConfig.retrieveOption(ImageOutputConfig.OPTION_RESOLUTION_SELECTOR))
            .aspectRatioStrategy
            .preferredAspectRatio

    private fun setSamsungSm8550Device() {
        ShadowBuild.setBrand("samsung")
        ShadowBuild.setManufacturer("samsung")
        ShadowBuild.setSystemOnChipModel("SM8550")
    }

    private fun createCoexistingRequiredRuleCameraConfig(
        extensionMode: Int = CameraExtensionMode.BOKEH
    ): CameraConfig {
        return object : CameraConfig {
            private val useCaseConfigFactory = UseCaseConfigFactory { _, _ -> null }
            private val identifier = Identifier.create(Any())

            override fun getUseCaseConfigFactory(): UseCaseConfigFactory {
                return useCaseConfigFactory
            }

            override fun getCompatibilityId(): Identifier {
                return identifier
            }

            override fun getConfig(): Config {
                return OptionsBundle.emptyBundle()
            }

            override fun getUseCaseCombinationRequiredRule(): Int {
                return CameraConfig.REQUIRED_RULE_COEXISTING_PREVIEW_AND_IMAGE_CAPTURE
            }

            override fun getExtensionMode(): Int {
                return extensionMode
            }
        }
    }

    private fun containsPreview(useCases: Collection<UseCase>): Boolean {
        for (useCase in useCases) {
            if (useCase is Preview) {
                return true
            }
        }
        return false
    }

    private fun containsImageCapture(useCases: Collection<UseCase>): Boolean {
        for (useCase in useCases) {
            if (useCase is ImageCapture) {
                return true
            }
        }
        return false
    }

    /**
     * Creates a [CameraUseCaseAdapter] with the given parameters and adds it to the list of
     * adapters to detach.
     */
    private fun createCameraUseCaseAdapter(
        camera: CameraInternal,
        cameraConfig: CameraConfig = CameraConfigs.defaultConfig(),
        secondaryCamera: CameraInternal? = null,
    ): CameraUseCaseAdapter {
        val adapter =
            CameraUseCaseAdapter(
                camera,
                secondaryCamera,
                AdapterCameraInfo(camera.cameraInfoInternal, cameraConfig),
                if (secondaryCamera == null) null
                else AdapterCameraInfo(secondaryCamera.cameraInfoInternal, cameraConfig),
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                cameraCoordinator,
                streamSpecsCalculator,
                useCaseConfigFactory,
            )
        adaptersToDetach.add(adapter)
        return adapter
    }

    @Test
    fun sessionInteropConfig_forwardedToCameraInternalAndNotMergedIntoUseCaseConfigs() {
        // Arrange
        val captureCallback =
            object : android.hardware.camera2.CameraCaptureSession.CaptureCallback() {}
        val sessionStateCallback =
            object : android.hardware.camera2.CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: android.hardware.camera2.CameraCaptureSession) {}

                override fun onConfigureFailed(
                    session: android.hardware.camera2.CameraCaptureSession
                ) {}
            }
        val deviceStateCallback =
            object : android.hardware.camera2.CameraDevice.StateCallback() {
                override fun onOpened(camera: android.hardware.camera2.CameraDevice) {}

                override fun onDisconnected(camera: android.hardware.camera2.CameraDevice) {}

                override fun onError(camera: android.hardware.camera2.CameraDevice, error: Int) {}
            }

        val interopConfig =
            androidx.camera.core.impl.MutableOptionsBundle.create().apply {
                insertOption(Camera2ImplConfig.SESSION_CAPTURE_CALLBACK_OPTION, captureCallback)
                insertOption(Camera2ImplConfig.SESSION_STATE_CALLBACK_OPTION, sessionStateCallback)
                insertOption(Camera2ImplConfig.DEVICE_STATE_CALLBACK_OPTION, deviceStateCallback)
            }

        // Act: attach SessionConfig with interopConfig to adapter
        val sessionConfig =
            androidx.camera.core.SessionConfig.Builder(preview, analysis, image)
                .setInterop { builder ->
                    for (option in interopConfig.listOptions()) {
                        @Suppress("UNCHECKED_CAST") val opt = option as Config.Option<Any>
                        builder.interopMutableConfig.insertOption(
                            opt,
                            interopConfig.getOptionPriority(opt),
                            interopConfig.retrieveOption(opt),
                        )
                    }
                }
                .build()
        adapter.setSessionInteropConfig(sessionConfig.interopConfig)
        adapter.setBoundSessionConfig(sessionConfig)
        adapter.addUseCases(sessionConfig.useCases)

        // Assert: sessionInteropConfig is forwarded to CameraInternal and not merged into any
        // UseCase's currentConfig.
        assertThat(fakeCamera.sessionInteropConfig).isEqualTo(sessionConfig.interopConfig)
        for (useCase in listOf(preview, analysis, image)) {
            assertThat(
                    useCase.currentConfig.containsOption(
                        Camera2ImplConfig.SESSION_CAPTURE_CALLBACK_OPTION
                    )
                )
                .isFalse()
            assertThat(
                    useCase.currentConfig.containsOption(
                        Camera2ImplConfig.SESSION_STATE_CALLBACK_OPTION
                    )
                )
                .isFalse()
            assertThat(
                    useCase.currentConfig.containsOption(
                        Camera2ImplConfig.DEVICE_STATE_CALLBACK_OPTION
                    )
                )
                .isFalse()
        }

        // Detaching (ON_STOP) clears CameraInternal's sessionInteropConfig, and re-attaching
        // (ON_START) restores it.
        adapter.detachUseCases()
        assertThat(fakeCamera.sessionInteropConfig).isNull()
        adapter.attachUseCases()
        assertThat(fakeCamera.sessionInteropConfig).isEqualTo(sessionConfig.interopConfig)

        // Removing all UseCases clears sessionInteropConfig on CameraInternal.
        adapter.removeUseCases(sessionConfig.useCases)
        assertThat(fakeCamera.sessionInteropConfig).isNull()
    }

    @Test
    fun addUseCases_withPhysicalCameraId_propagatesToPreviewImageAnalysisImageCapture() {
        val physicalCameraId = "2"
        val adapter = createCameraUseCaseAdapter(fakeCamera)
        preview.setSurfaceProvider { it.willNotProvideSurface() }
        preview.setPhysicalCameraId(physicalCameraId)
        analysis.setPhysicalCameraId(physicalCameraId)
        image.setPhysicalCameraId(physicalCameraId)

        adapter.addUseCases(listOf(preview, analysis, image))

        assertThat(preview.physicalCameraId).isEqualTo(physicalCameraId)
        assertThat(analysis.physicalCameraId).isEqualTo(physicalCameraId)
        assertThat(image.physicalCameraId).isEqualTo(physicalCameraId)
        assertThat(preview.sessionConfig.outputConfigs.single().physicalCameraId)
            .isEqualTo(physicalCameraId)
        assertThat(analysis.sessionConfig.outputConfigs.single().physicalCameraId)
            .isEqualTo(physicalCameraId)
        assertThat(image.sessionConfig.outputConfigs.single().physicalCameraId)
            .isEqualTo(physicalCameraId)
    }

    @Test
    fun addUseCases_withStreamSharingAndPhysicalCameraId_propagatesToStreamSharingOutputConfig() {
        val physicalCameraId = "2"
        val adapter = createCameraUseCaseAdapter(fakeCamera)
        preview.setPhysicalCameraId(physicalCameraId)
        video.setPhysicalCameraId(physicalCameraId)
        image.setPhysicalCameraId(physicalCameraId)

        adapter.addUseCases(setOf(preview, video, image))

        val streamSharing = adapter.cameraUseCases.filterIsInstance<StreamSharing>().single()
        assertThat(streamSharing.physicalCameraId).isEqualTo(physicalCameraId)
        assertThat(streamSharing.sessionConfig.outputConfigs.single().physicalCameraId)
            .isEqualTo(physicalCameraId)
        assertThat(preview.physicalCameraId).isEqualTo(physicalCameraId)
        assertThat(video.physicalCameraId).isEqualTo(physicalCameraId)
    }

    @Test
    fun addUseCases_withStreamSharingMismatchedOrClearedPhysicalCameraId_preserves() {
        val physicalCameraId = "2"
        val adapter = createCameraUseCaseAdapter(fakeCamera)
        preview.setPhysicalCameraId(physicalCameraId)
        video.setPhysicalCameraId("3")
        image.setPhysicalCameraId(physicalCameraId)

        // Act 1: mismatched physicalCameraIds across children -> StreamSharing physicalCameraId is
        // null
        adapter.addUseCases(setOf(preview, video, image))

        val streamSharingWithMismatch =
            adapter.cameraUseCases.filterIsInstance<StreamSharing>().single()
        assertThat(streamSharingWithMismatch.physicalCameraId).isNull()
        assertThat(streamSharingWithMismatch.sessionConfig.outputConfigs.single().physicalCameraId)
            .isNull()

        // Act 2: align all children to physicalCameraId "2" -> StreamSharing gets "2"
        adapter.removeUseCases(setOf(preview, video, image))
        preview.setPhysicalCameraId(physicalCameraId)
        video.setPhysicalCameraId(physicalCameraId)
        image.setPhysicalCameraId(physicalCameraId)
        adapter.addUseCases(setOf(preview, video, image))

        val streamSharingWithMatch =
            adapter.cameraUseCases.filterIsInstance<StreamSharing>().single()
        assertThat(streamSharingWithMatch.physicalCameraId).isEqualTo(physicalCameraId)
        assertThat(streamSharingWithMatch.sessionConfig.outputConfigs.single().physicalCameraId)
            .isEqualTo(physicalCameraId)

        // Act 3: remove and re-add without physicalCameraId -> StreamSharing physicalCameraId is
        // null
        adapter.removeUseCases(setOf(preview, video, image))
        adapter.addUseCases(setOf(preview, video, image))

        val streamSharingAfterClear =
            adapter.cameraUseCases.filterIsInstance<StreamSharing>().single()
        assertThat(streamSharingAfterClear.physicalCameraId).isEqualTo(physicalCameraId)
        assertThat(streamSharingAfterClear.sessionConfig.outputConfigs.single().physicalCameraId)
            .isEqualTo(physicalCameraId)
    }

    @Test
    fun removeUseCases_preservesUseCasePhysicalCameraId() {
        val physicalCameraId = "2"
        val adapter = createCameraUseCaseAdapter(fakeCamera)
        preview.setPhysicalCameraId(physicalCameraId)
        image.setPhysicalCameraId(physicalCameraId)
        adapter.addUseCases(listOf(preview, image))
        assertThat(preview.physicalCameraId).isEqualTo(physicalCameraId)
        assertThat(image.physicalCameraId).isEqualTo(physicalCameraId)

        adapter.removeUseCases(listOf(preview))

        assertThat(preview.physicalCameraId).isEqualTo(physicalCameraId)
        assertThat(image.physicalCameraId).isEqualTo(physicalCameraId)
    }

    @Test
    fun setEnabledUseCasesAsync_validatesPreconditionsAndRetainsAcrossDetachAndAttach(): Unit =
        runBlocking {
            val fakeUseCase1 = FakeUseCase()
            val fakeUseCase2 = FakeUseCase()
            val unboundUseCase = FakeUseCase()

            // 1. Fails with IllegalStateException when no SessionConfig is bound.
            assertThrows<IllegalStateException> {
                adapter.cameraControl.setEnabledUseCasesAsync(listOf(fakeUseCase1)).await()
            }

            // 2. Bind a SessionConfig with initialEnabledUseCases = [fakeUseCase1].
            val config =
                androidx.camera.core.SessionConfig.Builder(fakeUseCase1, fakeUseCase2)
                    .setInitialEnabledUseCases(fakeUseCase1)
                    .build()
            adapter.setBoundSessionConfig(config)
            adapter.addUseCases(config.useCases)
            assertThat(fakeCamera.enabledUseCases).containsExactly(fakeUseCase1)

            // 3. Rejects empty list and UseCases not in the bound SessionConfig.
            assertThrows<IllegalArgumentException> {
                adapter.cameraControl.setEnabledUseCasesAsync(emptyList()).await()
            }
            assertThrows<IllegalArgumentException> {
                adapter.cameraControl
                    .setEnabledUseCasesAsync(listOf(fakeUseCase1, unboundUseCase))
                    .await()
            }

            // 4. Switching at runtime updates the camera's enabled UseCases.
            adapter.cameraControl
                .setEnabledUseCasesAsync(listOf(fakeUseCase1, fakeUseCase2))
                .await()
            assertThat(fakeCamera.enabledUseCases).containsExactly(fakeUseCase1, fakeUseCase2)

            // 5. Detaching (ON_STOP) rejects setEnabledUseCasesAsync with
            // OperationCanceledException without mutating the retained enabled set, and
            // re-attaching (ON_START) restores it.
            adapter.detachUseCases()
            assertThat(fakeCamera.enabledUseCases).isNull()
            assertThrows<CameraControl.OperationCanceledException> {
                adapter.cameraControl.setEnabledUseCasesAsync(listOf(fakeUseCase1)).await()
            }
            adapter.attachUseCases()
            assertThat(fakeCamera.enabledUseCases).containsExactly(fakeUseCase1, fakeUseCase2)

            // 6. Rebinding the same SessionConfig resets enabledUseCases to initialEnabledUseCases.
            adapter.removeUseCases(config.useCases)
            adapter.setBoundSessionConfig(config)
            adapter.addUseCases(config.useCases)
            assertThat(fakeCamera.enabledUseCases).containsExactly(fakeUseCase1)

            // 7. Removing all UseCases clears the bound SessionConfig so subsequent calls fail with
            // IllegalStateException.
            adapter.removeUseCases(config.useCases)
            assertThrows<IllegalStateException> {
                adapter.cameraControl.setEnabledUseCasesAsync(listOf(fakeUseCase1)).await()
            }
        }

    @Test
    fun setEnabledUseCasesAsync_withStreamSharing_mapsChildrenToStreamSharingParent(): Unit =
        runBlocking {
            val video = createFakeVideoCaptureUseCase()
            val config =
                androidx.camera.core.SessionConfig.Builder(preview, video, image)
                    .setInitialEnabledUseCases(preview, image)
                    .build()
            // Restrict surface combinations so Preview + Video + ImageCapture triggers
            // StreamSharing(Preview, Video) + ImageCapture.
            fakeCameraDeviceSurfaceManager.setValidSurfaceCombos(
                setOf(
                    listOf(INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE, JPEG),
                    listOf(
                        INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                        INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                    ),
                )
            )

            adapter.setBoundSessionConfig(config)
            adapter.addUseCases(config.useCases)

            val streamSharing = adapter.cameraUseCases.filterIsInstance<StreamSharing>().single()
            assertThat(fakeCamera.enabledUseCases).containsExactly(streamSharing, image)

            // Switching to [preview, video] maps both children to streamSharing and disables image.
            adapter.cameraControl.setEnabledUseCasesAsync(listOf(preview, video)).await()
            assertThat(fakeCamera.enabledUseCases).containsExactly(streamSharing)
        }

    @Test
    fun submitStillCaptureRequests_rejectsDisabledImageCaptureAndAllowsWhenEnabled(): Unit =
        runBlocking {
            val config =
                androidx.camera.core.SessionConfig.Builder(preview, image)
                    .setInitialEnabledUseCases(preview)
                    .build()
            adapter.setBoundSessionConfig(config)
            adapter.addUseCases(config.useCases)

            val imageCaptureSurface = image.sessionConfig.surfaces.single()
            val captureConfig =
                androidx.camera.core.impl.CaptureConfig.Builder()
                    .apply { addSurface(imageCaptureSurface) }
                    .build()
            val controlInternal =
                adapter.cameraControl as androidx.camera.core.impl.CameraControlInternal

            // 1. Initially only preview is enabled, so still capture targeting image's surface
            // fails with ImageCaptureException(ERROR_INVALID_CAMERA).
            assertThrows<ImageCaptureException> {
                controlInternal
                    .submitStillCaptureRequests(
                        listOf(captureConfig),
                        ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                        ImageCapture.FLASH_TYPE_ONE_SHOT_FLASH,
                    )
                    .await()
            }
            assertThat(adapter.areCaptureRequestsEnabled(listOf(captureConfig))).isFalse()

            // 2. Enabling image allows still capture requests to reach the underlying camera.
            adapter.cameraControl.setEnabledUseCasesAsync(listOf(preview, image)).await()
            assertThat(adapter.areCaptureRequestsEnabled(listOf(captureConfig))).isTrue()

            // 3. Disabling image again rejects still capture requests.
            adapter.cameraControl.setEnabledUseCasesAsync(listOf(preview)).await()
            assertThat(adapter.areCaptureRequestsEnabled(listOf(captureConfig))).isFalse()
        }

    @Test
    fun dynamicUseCaseSwitching_withFeatureGroup_isRejected(): Unit = runBlocking {
        // 1. Setting a SessionConfig with setInitialEnabledUseCases and requiredFeatureGroup or
        // preferredFeatureGroup throws IllegalArgumentException.
        val requiredFeatureConfig =
            androidx.camera.core.SessionConfig.Builder(preview, image)
                .setRequiredFeatureGroup(HDR_HLG10)
                .setInitialEnabledUseCases(preview)
                .build()
        assertThrows<IllegalArgumentException> {
            adapter.setBoundSessionConfig(requiredFeatureConfig)
        }

        val preferredFeatureConfig =
            androidx.camera.core.SessionConfig.Builder(preview, image)
                .setPreferredFeatureGroup(FPS_60)
                .setInitialEnabledUseCases(preview)
                .build()
        assertThrows<IllegalArgumentException> {
            adapter.setBoundSessionConfig(preferredFeatureConfig)
        }

        // 2. Binding a SessionConfig with preferredFeatureGroup (without setInitialEnabledUseCases)
        // succeeds, and calling setEnabledUseCasesAsync at runtime fails with
        // IllegalStateException.
        val nonFastSwitchFeatureConfig =
            androidx.camera.core.SessionConfig.Builder(preview, image)
                .setPreferredFeatureGroup(FPS_60)
                .build()
        adapter.setBoundSessionConfig(nonFastSwitchFeatureConfig)
        adapter.addUseCases(nonFastSwitchFeatureConfig.useCases)

        assertThrows<IllegalStateException> {
            adapter.cameraControl.setEnabledUseCasesAsync(listOf(preview)).await()
        }
    }

    @Test
    fun dynamicUseCaseSwitching_withZeroShutterLag_isRejected(): Unit = runBlocking {
        val zslImageCapture =
            ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG)
                .build()
        val zslFastSwitchConfig =
            androidx.camera.core.SessionConfig.Builder(preview, zslImageCapture)
                .setInitialEnabledUseCases(preview)
                .build()
        assertThrows<IllegalArgumentException> {
            adapter.setBoundSessionConfig(zslFastSwitchConfig)
        }

        val nonFastSwitchZslConfig =
            androidx.camera.core.SessionConfig.Builder(preview, zslImageCapture).build()
        adapter.setBoundSessionConfig(nonFastSwitchZslConfig)
        adapter.addUseCases(nonFastSwitchZslConfig.useCases)

        assertThrows<IllegalStateException> {
            adapter.cameraControl.setEnabledUseCasesAsync(listOf(preview)).await()
        }
    }

    @Test
    fun setEnabledUseCasesAsync_withoutInitialEnabledUseCasesAndWithSessionInterop_succeeds():
        Unit = runBlocking {
        val adapter = createCameraUseCaseAdapter(fakeCamera)
        val customRequestOption =
            Config.Option.create<String>(
                "camera2.captureRequest.option.testKey",
                String::class.java,
            )
        val sessionConfigWithInterop =
            androidx.camera.core.SessionConfig.Builder(preview, image)
                .setInterop { builder ->
                    builder.interopMutableConfig.insertOption(customRequestOption, "value")
                }
                .build()

        adapter.setSessionInteropConfig(sessionConfigWithInterop.interopConfig)
        adapter.setBoundSessionConfig(sessionConfigWithInterop)
        adapter.addUseCases(sessionConfigWithInterop.useCases)
        adapter.attachUseCases()

        adapter.cameraControl.setEnabledUseCasesAsync(listOf(preview)).await()
        assertThat(fakeCamera.enabledUseCases).containsExactly(preview)
        assertThat(fakeCamera.sessionInteropConfig)
            .isEqualTo(sessionConfigWithInterop.interopConfig)
    }

    @Test
    fun setBoundSessionConfig_withCamera2InteropNonRegularSessionType_throws() {
        val adapter = createCameraUseCaseAdapter(fakeCamera)
        val sessionTypeOption =
            Config.Option.create<Int>(
                "camera2.cameraCaptureSession.sessionType",
                Int::class.javaObjectType,
            )
        val nonRegularInteropConfig =
            androidx.camera.core.SessionConfig.Builder(preview, image)
                .setInterop { builder ->
                    builder.interopMutableConfig.insertOption(sessionTypeOption, 1)
                }
                .setInitialEnabledUseCases(preview)
                .build()

        assertThrows<IllegalArgumentException> {
            adapter.setBoundSessionConfig(nonRegularInteropConfig)
        }
    }

    @Test
    fun setBoundSessionConfig_withInitialEnabledUseCases_onDisabledDevice_throws() {
        val initialBrand = Build.BRAND
        val initialModel = Build.MODEL
        try {
            ReflectionHelpers.setStaticField(Build::class.java, "BRAND", "motorola")
            ReflectionHelpers.setStaticField(Build::class.java, "MODEL", "moto c")

            val adapter = createCameraUseCaseAdapter(fakeCamera)
            val config =
                androidx.camera.core.SessionConfig.Builder(preview, image)
                    .setInitialEnabledUseCases(preview)
                    .build()

            assertThrows<IllegalArgumentException> {
                    adapter.setBoundSessionConfig(config)
                }
                .hasMessageThat()
                .contains("Dynamic UseCase switching is disabled")
        } finally {
            ReflectionHelpers.setStaticField(Build::class.java, "BRAND", initialBrand)
            ReflectionHelpers.setStaticField(Build::class.java, "MODEL", initialModel)
        }
    }

    @Test
    @org.robolectric.annotation.Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun addUseCases_withDisplayP3_propagatesColorSpaceToStreamSpecAndResetsOnEmpty() {
        val adapter = createCameraUseCaseAdapter(fakeCamera)
        adapter.colorSpace = androidx.camera.core.ColorSpace.DISPLAY_P3

        adapter.addUseCases(listOf(preview, image))

        assertThat(requireNotNull(preview.attachedStreamSpec).colorSpace)
            .isEqualTo(androidx.camera.core.ColorSpace.DISPLAY_P3)
        assertThat(requireNotNull(image.attachedStreamSpec).colorSpace)
            .isEqualTo(androidx.camera.core.ColorSpace.DISPLAY_P3)

        adapter.removeUseCases(listOf(preview, image))
        assertThat(adapter.colorSpace).isEqualTo(androidx.camera.core.ColorSpace.UNSPECIFIED)
    }

    @Test
    @org.robolectric.annotation.Config(maxSdk = Build.VERSION_CODES.TIRAMISU)
    fun addUseCases_belowApi34_allowsSrgbAndRejectsDisplayP3() {
        val adapter = createCameraUseCaseAdapter(fakeCamera)

        adapter.colorSpace = androidx.camera.core.ColorSpace.SRGB
        adapter.addUseCases(listOf(preview))
        adapter.removeUseCases(listOf(preview))

        adapter.colorSpace = androidx.camera.core.ColorSpace.DISPLAY_P3
        assertThrows<CameraUseCaseAdapter.CameraException> { adapter.addUseCases(listOf(preview)) }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("API 34")
            }
    }

    @Test
    @org.robolectric.annotation.Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun addUseCases_withVideoCapture_rejectsDisplayP3AndValidatesSrgbAndBt2020() {
        val adapter = createCameraUseCaseAdapter(fakeCamera)

        // Direct VideoCapture rejected for DISPLAY_P3
        adapter.colorSpace = androidx.camera.core.ColorSpace.DISPLAY_P3
        assertThrows<CameraUseCaseAdapter.CameraException> {
                adapter.addUseCases(listOf(preview, video))
            }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("VideoCapture")
            }

        // StreamSharing-wrapped VideoCapture (4 use cases forcing StreamSharing) also rejected
        adapter.colorSpace = androidx.camera.core.ColorSpace.DISPLAY_P3
        assertThrows<CameraUseCaseAdapter.CameraException> {
                adapter.addUseCases(listOf(preview, image, analysis, video))
            }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("VideoCapture")
            }

        // SRGB with SDR VideoCapture is allowed
        adapter.colorSpace = androidx.camera.core.ColorSpace.SRGB
        adapter.addUseCases(listOf(preview, video))
        assertThat(requireNotNull(video.attachedStreamSpec).colorSpace)
            .isEqualTo(androidx.camera.core.ColorSpace.SRGB)
        adapter.removeUseCases(listOf(preview, video))

        // BT2020_HLG with SDR VideoCapture is rejected by ColorSpaceResolver
        val sdrVideo =
            FakeUseCaseConfig.Builder(CaptureType.VIDEO_CAPTURE)
                .setDynamicRange(DynamicRange.SDR)
                .build()
        adapter.colorSpace = androidx.camera.core.ColorSpace.BT2020_HLG
        assertThrows<CameraUseCaseAdapter.CameraException> {
                adapter.addUseCases(listOf(preview, sdrVideo))
            }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("incompatible with dynamic range")
            }

        // BT2020_HLG with HLG_10_BIT VideoCapture is allowed
        val hlgVideo =
            FakeUseCaseConfig.Builder(CaptureType.VIDEO_CAPTURE)
                .setDynamicRange(DynamicRange.HLG_10_BIT)
                .build()
        adapter.colorSpace = androidx.camera.core.ColorSpace.BT2020_HLG
        adapter.addUseCases(listOf(preview, hlgVideo))
        assertThat(requireNotNull(hlgVideo.attachedStreamSpec).colorSpace)
            .isEqualTo(androidx.camera.core.ColorSpace.BT2020_HLG)
        adapter.removeUseCases(listOf(preview, hlgVideo))
    }

    @Test
    @org.robolectric.annotation.Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun addUseCases_withEffect_checksIsColorSpaceSupportedNotTargetBitmask() {
        val adapter = createCameraUseCaseAdapter(fakeCamera)
        val customEffect =
            FakeSurfaceEffect(
                CameraEffect.PREVIEW or CameraEffect.VIDEO_CAPTURE or CameraEffect.IMAGE_CAPTURE,
                surfaceProcessorInternal,
            )
        val p3CapableEffect =
            object :
                CameraEffect(
                    PREVIEW or VIDEO_CAPTURE or IMAGE_CAPTURE,
                    mainThreadExecutor(),
                    surfaceProcessorInternal,
                    {},
                ) {
                override fun isColorSpaceSupported(
                    colorSpace: androidx.camera.core.ColorSpace
                ): Boolean =
                    colorSpace == androidx.camera.core.ColorSpace.UNSPECIFIED ||
                        colorSpace == androidx.camera.core.ColorSpace.SRGB ||
                        colorSpace == androidx.camera.core.ColorSpace.DISPLAY_P3
            }

        // Custom effect rejects DISPLAY_P3
        adapter.effects = listOf(customEffect)
        adapter.colorSpace = androidx.camera.core.ColorSpace.DISPLAY_P3
        assertThrows<CameraUseCaseAdapter.CameraException> {
                adapter.addUseCases(listOf(preview, image))
            }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("does not support color space")
            }

        // First-party P3-capable effect with PREVIEW | VIDEO_CAPTURE | IMAGE_CAPTURE targets
        // succeeds when VideoCapture is NOT bound
        adapter.effects = listOf(p3CapableEffect)
        adapter.addUseCases(listOf(preview, image))
        assertThat(requireNotNull(preview.attachedStreamSpec).colorSpace)
            .isEqualTo(androidx.camera.core.ColorSpace.DISPLAY_P3)
        adapter.removeUseCases(listOf(preview, image))
    }

    @Test
    @org.robolectric.annotation.Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun addUseCases_withExtensions_rejectsDisplayP3AndAllowsSrgb() {
        val extensionConfig = FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH)
        val adapter = createCameraUseCaseAdapter(fakeCamera, extensionConfig)

        adapter.colorSpace = androidx.camera.core.ColorSpace.DISPLAY_P3
        assertThrows<CameraUseCaseAdapter.CameraException> {
                adapter.addUseCases(listOf(preview, image))
            }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("Extensions")
            }

        adapter.colorSpace = androidx.camera.core.ColorSpace.SRGB
        adapter.addUseCases(listOf(preview, image))
        adapter.removeUseCases(listOf(preview, image))
    }

    @Test
    @org.robolectric.annotation.Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun addUseCases_withHighSpeedSession_rejectsDisplayP3AndAllowsSrgb() {
        val adapter = createCameraUseCaseAdapter(fakeCamera)
        adapter.sessionType = androidx.camera.core.impl.SessionConfig.SESSION_TYPE_HIGH_SPEED

        adapter.colorSpace = androidx.camera.core.ColorSpace.DISPLAY_P3
        assertThrows<CameraUseCaseAdapter.CameraException> { adapter.addUseCases(listOf(preview)) }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("High-speed")
            }

        adapter.colorSpace = androidx.camera.core.ColorSpace.SRGB
        adapter.addUseCases(listOf(preview))
        adapter.removeUseCases(listOf(preview))
    }

    @Test
    @org.robolectric.annotation.Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun addUseCases_withUnknownColorSpaceOrdinal_throwsCameraException() {
        val adapter = createCameraUseCaseAdapter(fakeCamera)
        adapter.colorSpace = androidx.camera.core.ColorSpace.fromNamedOrdinal(999)

        assertThrows<CameraUseCaseAdapter.CameraException> { adapter.addUseCases(listOf(preview)) }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("Unsupported color space")
            }
    }

    @Test
    @org.robolectric.annotation.Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun addUseCases_camera2InteropSessionColorSpace_isPassedThroughWithoutValidation() {
        val adapter = createCameraUseCaseAdapter(fakeCamera)
        val interopColorSpaceOption =
            Config.Option.create<Int>(
                "camera2.cameraCaptureSession.colorSpace",
                Int::class.javaPrimitiveType!!,
            )
        val interopBundle =
            MutableOptionsBundle.create().apply {
                insertOption(
                    interopColorSpaceOption,
                    android.graphics.ColorSpace.Named.DISPLAY_P3.ordinal,
                )
            }
        adapter.setSessionInteropConfig(interopBundle)

        // VideoCapture is rejected for an explicit SessionConfig color space, but an interop
        // color space keeps its pre-existing behavior and binds without CameraX validation.
        adapter.addUseCases(listOf(preview, video))

        // CameraX doesn't own the interop color space, so it doesn't report it on StreamSpecs.
        assertThat(requireNotNull(preview.attachedStreamSpec).colorSpace)
            .isEqualTo(androidx.camera.core.ColorSpace.UNSPECIFIED)
        adapter.removeUseCases(listOf(preview, video))
    }

    @Test
    fun simulateAddUseCases_doesNotMutateCameraExtendedConfig() {
        val extensionsConfig = createCoexistingRequiredRuleCameraConfig()

        // Case 1: Active camera has Extensions config; default-config simulation must not clobber
        // it.
        fakeCamera.setExtendedConfig(extensionsConfig)
        val defaultAdapter = createCameraUseCaseAdapter(fakeCamera)
        defaultAdapter.simulateAddUseCases(
            listOf(preview),
            /* featureGroup= */ null,
            /* findSupportedFrameRateRanges= */ false,
        )
        assertThat(fakeCamera.extendedConfig).isSameInstanceAs(extensionsConfig)

        // Case 2: Active camera has default config; extensions-config simulation must not clobber
        // it.
        fakeCamera.setExtendedConfig(CameraConfigs.defaultConfig())
        val extensionsAdapter = createCameraUseCaseAdapter(fakeCamera, extensionsConfig)
        extensionsAdapter.simulateAddUseCases(
            listOf(preview),
            /* featureGroup= */ null,
            /* findSupportedFrameRateRanges= */ false,
        )
        assertThat(fakeCamera.extendedConfig).isSameInstanceAs(CameraConfigs.defaultConfig())
    }

    @SdkSuppress(minSdkVersion = 33) // 10-bit HDR only supported on API 33+
    @Test
    fun simulateAddUseCases_withExtensions_rejectsNonSdrConfig() {
        val extensionsAdapter =
            createCameraUseCaseAdapter(
                fakeCamera,
                createCoexistingRequiredRuleCameraConfig(),
            )
        val hdrUseCase = FakeUseCaseConfig.Builder().setDynamicRange(HDR_UNSPECIFIED_10_BIT).build()

        assertThrows<CameraException> {
            extensionsAdapter.simulateAddUseCases(
                listOf(hdrUseCase),
                /* featureGroup= */ null,
                /* findSupportedFrameRateRanges= */ false,
            )
        }
    }

    @Test
    fun simulateAddUseCases_withExtensions_rejectsRawImageCapture() {
        val extensionsAdapter =
            createCameraUseCaseAdapter(
                fakeCamera,
                createCoexistingRequiredRuleCameraConfig(),
            )
        val rawImageCapture =
            ImageCapture.Builder().setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW).build()

        assertThrows<CameraException> {
            extensionsAdapter.simulateAddUseCases(
                listOf(rawImageCapture),
                /* featureGroup= */ null,
                /* findSupportedFrameRateRanges= */ false,
            )
        }
    }

    @Test
    fun simulateAddUseCases_withExtensions_calculatesCoexistingPlaceholder() {
        val extensionsAdapter =
            createCameraUseCaseAdapter(
                fakeCamera,
                createCoexistingRequiredRuleCameraConfig(),
            )

        val previewOnlyInfo =
            extensionsAdapter.simulateAddUseCases(
                listOf(preview),
                /* featureGroup= */ null,
                /* findSupportedFrameRateRanges= */ false,
            )
        assertThat(previewOnlyInfo.placeholderForExtensions).isInstanceOf(ImageCapture::class.java)
        assertThat(containsPreview(previewOnlyInfo.cameraUseCases)).isTrue()
        assertThat(containsImageCapture(previewOnlyInfo.cameraUseCases)).isTrue()

        val imageOnlyInfo =
            extensionsAdapter.simulateAddUseCases(
                listOf(image),
                /* featureGroup= */ null,
                /* findSupportedFrameRateRanges= */ false,
            )
        assertThat(imageOnlyInfo.placeholderForExtensions).isInstanceOf(Preview::class.java)
        assertThat(containsPreview(imageOnlyInfo.cameraUseCases)).isTrue()
        assertThat(containsImageCapture(imageOnlyInfo.cameraUseCases)).isTrue()
    }

    @Test
    fun simulateAddUseCases_withExtensions_respectsExtendedUseCaseConfigFactory() {
        val identifier = Identifier.create("extensions_analysis_restricted")
        val restrictedFactory = UseCaseConfigFactory { captureType, _ ->
            if (captureType == CaptureType.IMAGE_ANALYSIS) {
                throw IllegalArgumentException("ImageAnalysis is not supported with Extensions.")
            }
            null
        }
        val restrictedExtensionsConfig =
            object : CameraConfig {
                override fun getUseCaseConfigFactory(): UseCaseConfigFactory = restrictedFactory

                override fun getCompatibilityId(): Identifier = identifier

                override fun getConfig(): Config = OptionsBundle.emptyBundle()

                override fun getExtensionMode(): Int = CameraExtensionMode.BOKEH
            }
        val extensionsAdapter = createCameraUseCaseAdapter(fakeCamera, restrictedExtensionsConfig)

        assertThrows<CameraException> {
                extensionsAdapter.simulateAddUseCases(
                    listOf(analysis),
                    /* featureGroup= */ null,
                    /* findSupportedFrameRateRanges= */ false,
                )
            }
            .hasCauseThat()
            .hasMessageThat()
            .contains("ImageAnalysis is not supported with Extensions.")
    }

    @Test
    fun simulateAddUseCases_withCoexistingExtensionsAndImageOnly_succeedsOffMainThreadWithoutSettingSurfaceProvider() {
        val extensionsAdapter =
            createCameraUseCaseAdapter(
                fakeCamera,
                createCoexistingRequiredRuleCameraConfig(),
            )
        val backgroundExecutor = Executors.newSingleThreadExecutor()
        try {
            val imageOnlyInfo =
                backgroundExecutor
                    .submit<CalculatedUseCaseInfo> {
                        extensionsAdapter.simulateAddUseCases(
                            listOf(image),
                            /* featureGroup= */ null,
                            /* findSupportedFrameRateRanges= */ false,
                        )
                    }
                    .get(5, TimeUnit.SECONDS)

            val placeholder = imageOnlyInfo.placeholderForExtensions as Preview
            assertThat(placeholder.surfaceProvider).isNull()
        } finally {
            backgroundExecutor.shutdownNow()
        }
    }

    @Test
    fun addAndRemoveUseCases_withCoexistingExtensions_setsPlaceholderPreviewSurfaceProvider() {
        val adapter1 =
            createCameraUseCaseAdapter(
                fakeCamera,
                createCoexistingRequiredRuleCameraConfig(),
            )
        val image1 = ImageCapture.Builder().build()
        adapter1.addUseCases(listOf(image1))
        val placeholderAfterAdd = adapter1.cameraUseCases.filterIsInstance<Preview>().single()
        assertThat(placeholderAfterAdd.surfaceProvider).isNotNull()
        adapter1.removeUseCases(listOf(image1))

        val adapter2 =
            createCameraUseCaseAdapter(
                fakeCamera,
                createCoexistingRequiredRuleCameraConfig(),
            )
        val preview2 = Preview.Builder().build()
        val image2 = ImageCapture.Builder().build()
        adapter2.addUseCases(listOf(preview2, image2))
        adapter2.removeUseCases(listOf(preview2))
        val placeholderAfterRemove = adapter2.cameraUseCases.filterIsInstance<Preview>().single()
        assertThat(placeholderAfterRemove).isNotSameInstanceAs(preview2)
        assertThat(placeholderAfterRemove.surfaceProvider).isNotNull()
        adapter2.removeUseCases(listOf(image2))
    }

    @Test
    fun addUseCases_ultraHighResolutionEnabled_onSupportedSensor_selectsMaxResSize() {
        val defaultSize = Size(4000, 3000)
        val ultraHighSize = Size(8000, 6000)
        val observedModes = mutableListOf<Int>()
        val surfaceManager =
            object : CameraDeviceSurfaceManager by FakeCameraDeviceSurfaceManager() {
                override fun getSuggestedStreamSpecs(
                    cameraMode: Int,
                    cameraId: String,
                    existingSurfaces: List<AttachedSurfaceInfo>,
                    newUseCaseConfigsSupportedSizeMap: Map<UseCaseConfig<*>, List<Size>>,
                    videoStabilization: VideoStabilization,
                    hasVideoCapture: Boolean,
                    isFeatureComboInvocation: Boolean,
                    findSupportedFrameRateRanges: Boolean,
                ): SurfaceStreamSpecQueryResult {
                    observedModes.add(cameraMode)
                    val specs = newUseCaseConfigsSupportedSizeMap.mapValues { (_, sizes) ->
                        StreamSpec.builder(sizes.first()).build()
                    }
                    return SurfaceStreamSpecQueryResult(specs, emptyMap())
                }
            }
        val calculator = StreamSpecsCalculatorImpl(useCaseConfigFactory, surfaceManager)
        val uhrCameraInfo =
            FakeCameraInfoInternal(CAMERA_ID, calculator).apply {
                isUltraHighResolutionSensorSupported = true
                setSupportedResolutions(JPEG, listOf(defaultSize))
                setSupportedUltraHighResolutions(JPEG, listOf(ultraHighSize))
            }
        val uhrCamera = FakeCamera(CAMERA_ID, fakeCameraControl, uhrCameraInfo)
        val adapter =
            CameraUseCaseAdapter(
                uhrCamera,
                null,
                AdapterCameraInfo(uhrCameraInfo, CameraConfigs.defaultConfig()),
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                cameraCoordinator,
                calculator,
                useCaseConfigFactory,
            )
        adaptersToDetach.add(adapter)
        val imageCapture = ImageCapture.Builder().setUltraHighResolutionSensorEnabled(true).build()

        adapter.addUseCases(listOf(imageCapture))

        assertThat(observedModes).containsExactly(CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA)
        assertThat(imageCapture.attachedSurfaceResolution).isEqualTo(ultraHighSize)
    }

    @Test
    fun addUseCases_ultraHighResolutionOnUnsupportedSensor_throws() {
        val fakeCameraInfo =
            FakeCameraInfoInternal().apply { isUltraHighResolutionSensorSupported = false }
        val adapter = createCameraUseCaseAdapter(FakeCamera(null, fakeCameraInfo))
        val imageCapture = ImageCapture.Builder().setUltraHighResolutionSensorEnabled(true).build()

        assertThrows<CameraException> { adapter.addUseCases(listOf(imageCapture)) }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("not supported on this camera")
            }
    }

    @Test
    fun addUseCases_ultraHighResolutionInConcurrentMode_throws() {
        val fakeCameraInfo =
            FakeCameraInfoInternal().apply { isUltraHighResolutionSensorSupported = true }
        cameraCoordinator.cameraOperatingMode = CameraCoordinator.CAMERA_OPERATING_MODE_CONCURRENT
        val adapter = createCameraUseCaseAdapter(FakeCamera(null, fakeCameraInfo))
        val imageCapture = ImageCapture.Builder().setUltraHighResolutionSensorEnabled(true).build()

        assertThrows<CameraException> { adapter.addUseCases(listOf(imageCapture)) }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("concurrent camera mode")
            }
    }

    @Test
    fun addUseCases_ultraHighResolutionInDualCameraMode_throws() {
        val fakeCameraInfo =
            FakeCameraInfoInternal().apply { isUltraHighResolutionSensorSupported = true }
        val primary = FakeCamera(CAMERA_ID, fakeCameraControl, fakeCameraInfo)
        val secondary = FakeCamera(SECONDARY_CAMERA_ID, fakeCameraControl, fakeCameraInfo)
        val adapter = createCameraUseCaseAdapter(primary, secondaryCamera = secondary)
        val imageCapture = ImageCapture.Builder().setUltraHighResolutionSensorEnabled(true).build()

        assertThrows<CameraException> { adapter.addUseCases(listOf(imageCapture)) }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("dual camera mode")
            }
    }

    @Test
    fun addUseCases_ultraHighResolutionWithHighSpeedSession_throws() {
        val fakeCameraInfo =
            FakeCameraInfoInternal().apply { isUltraHighResolutionSensorSupported = true }
        val adapter =
            createCameraUseCaseAdapter(FakeCamera(null, fakeCameraInfo)).apply {
                setSessionType(SESSION_TYPE_HIGH_SPEED)
            }
        val imageCapture = ImageCapture.Builder().setUltraHighResolutionSensorEnabled(true).build()

        assertThrows<CameraException> { adapter.addUseCases(listOf(imageCapture)) }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("high-speed sessions")
            }
    }

    @Test
    fun addUseCases_ultraHighResolutionWithExtensions_throws() {
        val fakeCameraInfo =
            FakeCameraInfoInternal().apply { isUltraHighResolutionSensorSupported = true }
        val cameraConfig = FakeCameraConfig(extensionMode = CameraExtensionMode.BOKEH)
        val adapter = createCameraUseCaseAdapter(FakeCamera(null, fakeCameraInfo), cameraConfig)
        val imageCapture = ImageCapture.Builder().setUltraHighResolutionSensorEnabled(true).build()

        assertThrows<CameraException> { adapter.addUseCases(listOf(imageCapture)) }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("Camera Extensions")
            }
    }

    @Test
    fun addUseCases_ultraHighResolutionWithFeatureGroup_throws() {
        val fakeCameraInfo =
            FakeCameraInfoInternal().apply { isUltraHighResolutionSensorSupported = true }
        val adapter = createCameraUseCaseAdapter(FakeCamera(null, fakeCameraInfo))
        val imageCapture = ImageCapture.Builder().setUltraHighResolutionSensorEnabled(true).build()

        assertThrows<CameraException> {
                adapter.addUseCases(
                    listOf(preview, imageCapture),
                    ResolvedFeatureGroup(setOf(FPS_60)),
                )
            }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("feature groups")
            }
    }

    @Test
    fun addUseCases_ultraHighResolutionWithUltraHdr_throws() {
        val fakeCameraInfo =
            FakeCameraInfoInternal().apply {
                isUltraHighResolutionSensorSupported = true
                setSupportedResolutions(JPEG_R, listOf(Size(1920, 1080)))
                setSupportedUltraHighResolutions(JPEG_R, listOf(Size(8000, 6000)))
            }
        val adapter = createCameraUseCaseAdapter(FakeCamera(null, fakeCameraInfo))
        val imageCapture =
            ImageCapture.Builder()
                .setOutputFormat(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR)
                .setUltraHighResolutionSensorEnabled(true)
                .build()

        assertThrows<CameraException> { adapter.addUseCases(listOf(imageCapture)) }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("Ultra HDR image capture")
            }
    }

    @Test
    fun addUseCases_ultraHighResolutionWithRawJpeg_throws() {
        val fakeCameraInfo =
            FakeCameraInfoInternal().apply {
                isUltraHighResolutionSensorSupported = true
                setSupportedResolutions(RAW_SENSOR, listOf(Size(4000, 3000)))
                setSupportedResolutions(JPEG, listOf(Size(4000, 3000)))
                setSupportedUltraHighResolutions(RAW_SENSOR, listOf(Size(8000, 6000)))
                setSupportedUltraHighResolutions(JPEG, listOf(Size(8000, 6000)))
            }
        val adapter = createCameraUseCaseAdapter(FakeCamera(null, fakeCameraInfo))
        val imageCapture =
            ImageCapture.Builder()
                .setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW_JPEG)
                .setUltraHighResolutionSensorEnabled(true)
                .build()

        assertThrows<CameraException> { adapter.addUseCases(listOf(imageCapture)) }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("simultaneous RAW and JPEG")
            }
    }

    @Test
    fun addUseCases_ultraHighResolutionWithPreviewStabilization_throws() {
        val fakeCameraInfo =
            FakeCameraInfoInternal().apply { isUltraHighResolutionSensorSupported = true }
        val adapter = createCameraUseCaseAdapter(FakeCamera(null, fakeCameraInfo))
        val stabilizedPreview = Preview.Builder().setPreviewStabilizationEnabled(true).build()
        val imageCapture = ImageCapture.Builder().setUltraHighResolutionSensorEnabled(true).build()

        assertThrows<CameraException> {
                adapter.addUseCases(listOf(stabilizedPreview, imageCapture))
            }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("preview stabilization")
            }
    }

    @Test
    fun addUseCases_ultraHighResolutionWith10BitDynamicRange_throws() {
        val fakeCameraInfo =
            FakeCameraInfoInternal().apply { isUltraHighResolutionSensorSupported = true }
        val adapter = createCameraUseCaseAdapter(FakeCamera(null, fakeCameraInfo))
        val preview10Bit = Preview.Builder().setDynamicRange(HDR_UNSPECIFIED_10_BIT).build()
        val imageCapture = ImageCapture.Builder().setUltraHighResolutionSensorEnabled(true).build()

        assertThrows<CameraException> { adapter.addUseCases(listOf(preview10Bit, imageCapture)) }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("standard dynamic range")
            }
    }

    @Test
    fun addUseCases_ultraHighResolutionWithStreamSharingWrappingImageCapture_throws() {
        val fakeCameraInfo =
            FakeCameraInfoInternal().apply { isUltraHighResolutionSensorSupported = true }
        val adapter = createCameraUseCaseAdapter(FakeCamera(null, fakeCameraInfo))
        val sharingEffect =
            FakeSurfaceEffect(
                PREVIEW or VIDEO_CAPTURE or IMAGE_CAPTURE,
                FakeSurfaceProcessorInternal(mainThreadExecutor()),
            )
        adapter.setEffects(listOf(sharingEffect))
        val imageCapture = ImageCapture.Builder().setUltraHighResolutionSensorEnabled(true).build()

        assertThrows<CameraException> { adapter.addUseCases(listOf(preview, imageCapture)) }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("StreamSharing")
            }
    }

    @Test
    fun addUseCases_ultraHighResolutionFailsInUhrMode_throwsWithoutFallbackToDefault() {
        val defaultSize = Size(4000, 3000)
        val ultraHighSize = Size(8000, 6000)
        val observedModes = mutableListOf<Int>()

        val surfaceManager =
            object : CameraDeviceSurfaceManager by FakeCameraDeviceSurfaceManager() {
                override fun getSuggestedStreamSpecs(
                    cameraMode: Int,
                    cameraId: String,
                    existingSurfaces: List<AttachedSurfaceInfo>,
                    newUseCaseConfigsSupportedSizeMap: Map<UseCaseConfig<*>, List<Size>>,
                    videoStabilization: VideoStabilization,
                    hasVideoCapture: Boolean,
                    isFeatureComboInvocation: Boolean,
                    findSupportedFrameRateRanges: Boolean,
                ): SurfaceStreamSpecQueryResult {
                    observedModes.add(cameraMode)
                    if (cameraMode == CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA) {
                        throw IllegalArgumentException("UHR combination not supported")
                    }
                    val specs = newUseCaseConfigsSupportedSizeMap.mapValues { (_, sizes) ->
                        StreamSpec.builder(sizes.first()).build()
                    }
                    return SurfaceStreamSpecQueryResult(specs, emptyMap())
                }
            }
        val calculator = StreamSpecsCalculatorImpl(useCaseConfigFactory, surfaceManager)
        val uhrCameraInfo =
            FakeCameraInfoInternal(CAMERA_ID, calculator).apply {
                isUltraHighResolutionSensorSupported = true
                setSupportedResolutions(JPEG, listOf(defaultSize))
                setSupportedUltraHighResolutions(JPEG, listOf(ultraHighSize))
            }
        val uhrCamera = FakeCamera(CAMERA_ID, fakeCameraControl, uhrCameraInfo)
        val adapter =
            CameraUseCaseAdapter(
                uhrCamera,
                null,
                AdapterCameraInfo(uhrCameraInfo, CameraConfigs.defaultConfig()),
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                cameraCoordinator,
                calculator,
                useCaseConfigFactory,
            )
        adaptersToDetach.add(adapter)
        val imageCapture = ImageCapture.Builder().setUltraHighResolutionSensorEnabled(true).build()

        assertThrows<CameraException> { adapter.addUseCases(listOf(imageCapture)) }
            .hasCauseThat()
            .apply {
                isInstanceOf(IllegalArgumentException::class.java)
                hasMessageThat().contains("UHR combination not supported")
            }
        assertThat(observedModes.toSet()).containsExactly(CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA)
    }

    @Test
    fun addUseCases_partialRebindAddingPreviewToUhrImageCapture_preservesUhrSurfaceClassification() {
        // Shared size exists in both default and max-res maps; partial re-bind must still forward
        // isUltraHighResolution = true when transforming the attached ImageCapture surface.
        val sharedSize = Size(4000, 3000)
        val previewSize = Size(1920, 1080)
        val observedTransformFlags = mutableListOf<Pair<Int, Boolean>>()
        val delegateManager = FakeCameraDeviceSurfaceManager()
        val surfaceManager =
            object : CameraDeviceSurfaceManager by delegateManager {
                override fun transformSurfaceConfig(
                    cameraMode: Int,
                    cameraId: String,
                    imageFormat: Int,
                    size: Size,
                    streamUseCase: StreamUseCase,
                    isUltraHighResolution: Boolean,
                ): SurfaceConfig {
                    observedTransformFlags.add(imageFormat to isUltraHighResolution)
                    return if (isUltraHighResolution) {
                        SurfaceConfig.create(
                            SurfaceConfig.getConfigType(imageFormat),
                            SurfaceConfig.ConfigSize.ULTRA_MAXIMUM,
                            streamUseCase,
                        )
                    } else {
                        delegateManager.transformSurfaceConfig(
                            cameraMode,
                            cameraId,
                            imageFormat,
                            size,
                            streamUseCase,
                        )
                    }
                }

                override fun getSuggestedStreamSpecs(
                    cameraMode: Int,
                    cameraId: String,
                    existingSurfaces: List<AttachedSurfaceInfo>,
                    newUseCaseConfigsSupportedSizeMap: Map<UseCaseConfig<*>, List<Size>>,
                    videoStabilization: VideoStabilization,
                    hasVideoCapture: Boolean,
                    isFeatureComboInvocation: Boolean,
                    findSupportedFrameRateRanges: Boolean,
                ): SurfaceStreamSpecQueryResult {
                    val newSpecs = newUseCaseConfigsSupportedSizeMap.mapValues { (_, sizes) ->
                        StreamSpec.builder(sizes.first()).build()
                    }
                    val existingSpecs = existingSurfaces.associateWith {
                        StreamSpec.builder(it.size).build()
                    }
                    return SurfaceStreamSpecQueryResult(newSpecs, existingSpecs)
                }
            }
        val calculator = StreamSpecsCalculatorImpl(useCaseConfigFactory, surfaceManager)
        val uhrCameraInfo =
            FakeCameraInfoInternal(CAMERA_ID, calculator).apply {
                isUltraHighResolutionSensorSupported = true
                setSupportedResolutions(JPEG, listOf(sharedSize))
                setSupportedUltraHighResolutions(JPEG, listOf(sharedSize))
                setSupportedResolutions(INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE, listOf(previewSize))
            }
        val uhrCamera = FakeCamera(CAMERA_ID, fakeCameraControl, uhrCameraInfo)
        val adapter =
            CameraUseCaseAdapter(
                uhrCamera,
                null,
                AdapterCameraInfo(uhrCameraInfo, CameraConfigs.defaultConfig()),
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                cameraCoordinator,
                calculator,
                useCaseConfigFactory,
            )
        adaptersToDetach.add(adapter)
        val imageCapture = ImageCapture.Builder().setUltraHighResolutionSensorEnabled(true).build()

        adapter.addUseCases(listOf(imageCapture))
        assertThat(imageCapture.attachedSurfaceResolution).isEqualTo(sharedSize)

        adapter.addUseCases(listOf(preview))
        assertThat(observedTransformFlags).containsExactly(JPEG to true)
        assertThat(adapter.useCases).containsExactly(imageCapture, preview)

        // Unbinding UHR ImageCapture cleanly leaves Preview attached in DEFAULT mode.
        adapter.removeUseCases(listOf(imageCapture))
        assertThat(adapter.useCases).containsExactly(preview)
    }

    @Test
    fun isUseCasesCombinationSupported_ultraHighResolutionFails_doesNotFallbackToDefaultMode() {
        val observedModes = mutableListOf<Int>()
        val delegateCameraInfo =
            FakeCameraInfoInternal(CAMERA_ID, streamSpecsCalculator).apply {
                isUltraHighResolutionSensorSupported = true
            }
        val uhrCameraInfo =
            object : CameraInfoInternal by delegateCameraInfo {
                override fun isUltraHighResolutionSensorSupported(): Boolean = true

                override fun isUseCaseCombinationSupported(
                    useCases: List<UseCase>,
                    cameraMode: Int,
                    isFeatureComboInvocation: Boolean,
                    cameraConfig: CameraConfig,
                ): Boolean {
                    observedModes.add(cameraMode)
                    return cameraMode == CameraMode.DEFAULT
                }
            }
        val uhrCamera = FakeCamera(CAMERA_ID, fakeCameraControl, uhrCameraInfo)
        val adapter = createCameraUseCaseAdapter(uhrCamera)
        val imageCapture = ImageCapture.Builder().setUltraHighResolutionSensorEnabled(true).build()

        assertThat(adapter.isUseCasesCombinationSupported(false, imageCapture)).isFalse()
        assertThat(observedModes).containsExactly(CameraMode.ULTRA_HIGH_RESOLUTION_CAMERA)
    }

    @Test
    fun isUseCasesCombinationSupported_ultraHighResolutionWithIncompatibleFeature_returnsFalse() {
        var queriedCameraInfo = false
        val delegateCameraInfo =
            FakeCameraInfoInternal(CAMERA_ID, streamSpecsCalculator).apply {
                isUltraHighResolutionSensorSupported = true
            }
        val spyCameraInfo =
            object : CameraInfoInternal by delegateCameraInfo {
                override fun isUltraHighResolutionSensorSupported(): Boolean = true

                override fun isUseCaseCombinationSupported(
                    useCases: List<UseCase>,
                    cameraMode: Int,
                    isFeatureComboInvocation: Boolean,
                    cameraConfig: CameraConfig,
                ): Boolean {
                    queriedCameraInfo = true
                    return true
                }
            }
        val adapter =
            createCameraUseCaseAdapter(FakeCamera(CAMERA_ID, fakeCameraControl, spyCameraInfo))
        val preview10Bit = Preview.Builder().setDynamicRange(HDR_UNSPECIFIED_10_BIT).build()
        val imageCapture = ImageCapture.Builder().setUltraHighResolutionSensorEnabled(true).build()

        assertThat(adapter.isUseCasesCombinationSupported(false, preview10Bit, imageCapture))
            .isFalse()
        assertThat(queriedCameraInfo).isFalse()
    }

    @Test
    fun addUseCases_ultraHighResolutionEnabled_withPhysicalCameraAdapter_throws() {
        val physicalCameraId = "2"
        val physicalCameraInfo =
            object : ForwardingCameraInfo(FakeCameraInfoInternal(CAMERA_ID)) {
                override fun getCameraSelector(): CameraSelector =
                    CameraSelector.Builder.fromSelector(super.getCameraSelector())
                        .setPhysicalCameraId(physicalCameraId)
                        .build()
            }
        val logicalBase =
            FakeCameraInfoInternal(CAMERA_ID, streamSpecsCalculator).apply {
                isUltraHighResolutionSensorSupported = true
                setSupportedUltraHighResolutions(JPEG, listOf(Size(8000, 6000)))
            }
        val logicalCameraInfo =
            object : ForwardingCameraInfo(logicalBase) {
                override fun getPhysicalCameraInfos(): Set<CameraInfo> = setOf(physicalCameraInfo)
            }
        val camera = FakeCamera(CAMERA_ID, fakeCameraControl, logicalCameraInfo)
        val adapter =
            CameraUseCaseAdapter(
                camera,
                /* secondaryCamera= */ null,
                AdapterCameraInfo(
                    logicalCameraInfo,
                    physicalCameraId,
                    CameraConfigs.defaultConfig(),
                ),
                /* secondaryAdapterCameraInfo= */ null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                cameraCoordinator,
                streamSpecsCalculator,
                useCaseConfigFactory,
            )
        val imageCapture = ImageCapture.Builder().setUltraHighResolutionSensorEnabled(true).build()

        assertThrows(CameraException::class.java) { adapter.addUseCases(listOf(imageCapture)) }
    }

    @Test
    fun addUseCases_ultraHighResolutionEnabled_withPhysicalCameraIdOnImageCapture_throws() {
        val cameraInfo =
            FakeCameraInfoInternal(CAMERA_ID, streamSpecsCalculator).apply {
                isUltraHighResolutionSensorSupported = true
                setSupportedUltraHighResolutions(JPEG, listOf(Size(8000, 6000)))
            }
        val adapter =
            createCameraUseCaseAdapter(FakeCamera(CAMERA_ID, fakeCameraControl, cameraInfo))
        val imageCapture =
            ImageCapture.Builder().setUltraHighResolutionSensorEnabled(true).build().apply {
                setPhysicalCameraId("2")
            }

        assertThrows(CameraException::class.java) { adapter.addUseCases(listOf(imageCapture)) }
    }

    @Test
    @org.robolectric.annotation.Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun addUseCases_withNativeExtensionMode_rejectsDisplayP3AndGatesControlOperations(): Unit =
        runBlocking {
            val fakeCameraInfo =
                FakeCameraInfoInternal().apply {
                    supportedDynamicRanges = setOf(SDR, HLG_10_BIT)
                    setSupportedColorSpaces(
                        SDR,
                        setOf(
                            androidx.camera.core.ColorSpace.SRGB,
                            androidx.camera.core.ColorSpace.DISPLAY_P3,
                        ),
                    )
                    setCameraExtensionCapabilities(
                        CameraExtensionMode.HDR,
                        FakeCameraExtensionCapabilities(
                            supportedCameraOperations =
                                setOf(AdapterCameraInfo.CAMERA_OPERATION_ZOOM)
                        ),
                    )
                }
            val nativeCamera = FakeCamera("0", FakeCameraControl(), fakeCameraInfo)
            val adapter =
                createCameraUseCaseAdapter(
                    nativeCamera,
                    FakeCameraConfig(extensionMode = CameraExtensionMode.HDR),
                )

            // hasExtension() recognizes native extensionMode and rejects Display P3.
            adapter.colorSpace = androidx.camera.core.ColorSpace.DISPLAY_P3
            assertThrows<CameraUseCaseAdapter.CameraException> {
                    adapter.addUseCases(listOf(preview, image))
                }
                .hasCauseThat()
                .apply {
                    isInstanceOf(IllegalArgumentException::class.java)
                    hasMessageThat().contains("Extensions")
                }

            adapter.colorSpace = androidx.camera.core.ColorSpace.SRGB
            adapter.addUseCases(listOf(preview, image))

            // AdapterCameraInternal wires AdapterCameraControl with native extension capabilities.
            assertThrows<IllegalStateException> {
                adapter.cameraControl.enableTorch(true).await()
            }
            adapter.cameraControl.setZoomRatio(1.0f).await()

            adapter.removeUseCases(listOf(preview, image))
        }
}
