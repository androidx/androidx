/*
 * Copyright 2023 The Android Open Source Project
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

package androidx.camera.core.streamsharing

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraDevice.TEMPLATE_PREVIEW
import android.hardware.camera2.CameraDevice.TEMPLATE_RECORD
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper.getMainLooper
import android.util.Range
import android.util.Size
import android.view.Surface
import androidx.camera.camera2.adapter.CameraUseCaseAdapter
import androidx.camera.camera2.impl.Camera2ImplConfig
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.CameraEffect
import androidx.camera.core.CameraEffect.IMAGE_CAPTURE
import androidx.camera.core.CameraEffect.OUTPUT_OPTION_ONE_FOR_EACH_TARGET
import androidx.camera.core.CameraEffect.PREVIEW
import androidx.camera.core.CameraEffect.TRANSFORMATION_ARBITRARY
import androidx.camera.core.CameraEffect.TRANSFORMATION_CAMERA_AND_SURFACE_ROTATION
import androidx.camera.core.CameraEffect.TRANSFORMATION_PASSTHROUGH
import androidx.camera.core.CameraEffect.VIDEO_CAPTURE
import androidx.camera.core.CameraSelector.LENS_FACING_FRONT
import androidx.camera.core.CompositionSettings
import androidx.camera.core.DynamicRange
import androidx.camera.core.DynamicRange.HLG_10_BIT
import androidx.camera.core.DynamicRange.SDR
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
import androidx.camera.core.ImageProxy
import androidx.camera.core.MirrorMode
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.UseCase
import androidx.camera.core.impl.CameraCaptureCallback
import androidx.camera.core.impl.CameraCaptureResult
import androidx.camera.core.impl.CaptureConfig
import androidx.camera.core.impl.ConstantObservable
import androidx.camera.core.impl.DeferrableSurface
import androidx.camera.core.impl.ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE
import androidx.camera.core.impl.ImageInputConfig
import androidx.camera.core.impl.ImageInputConfig.OPTION_INPUT_SUPPORTED_DYNAMIC_RANGES
import androidx.camera.core.impl.ImageOutputConfig
import androidx.camera.core.impl.MutableOptionsBundle
import androidx.camera.core.impl.Observable
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.SessionConfig.SESSION_TYPE_HIGH_SPEED
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.UseCaseConfig
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType
import androidx.camera.core.impl.stabilization.StabilizationMode
import androidx.camera.core.impl.utils.executor.CameraXExecutors.directExecutor
import androidx.camera.core.impl.utils.executor.CameraXExecutors.mainThreadExecutor
import androidx.camera.core.impl.utils.futures.Futures
import androidx.camera.core.internal.TargetConfig.OPTION_TARGET_CLASS
import androidx.camera.core.internal.TargetConfig.OPTION_TARGET_NAME
import androidx.camera.core.processing.DefaultSurfaceProcessor
import androidx.camera.core.processing.SurfaceProcessorWithExecutor
import androidx.camera.core.processing.concurrent.DualSurfaceProcessor
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionFilter
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.testing.fakes.FakeCamera
import androidx.camera.testing.fakes.FakeCameraCaptureResult
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import androidx.camera.testing.impl.fakes.FakeSurfaceEffect
import androidx.camera.testing.impl.fakes.FakeSurfaceProcessorInternal
import androidx.camera.testing.impl.fakes.FakeUseCase
import androidx.camera.testing.impl.fakes.FakeUseCaseConfig
import androidx.camera.testing.impl.fakes.FakeUseCaseConfigFactory
import androidx.camera.testing.impl.fakes.FakeVideoEncoderInfo
import androidx.camera.video.MediaSpec
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoOutput
import androidx.camera.video.internal.encoder.VideoEncoderInfo
import androidx.core.util.Predicate
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

/** Unit tests for [StreamSharing]. */
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class StreamSharingTest {

    companion object {
        private const val SENSOR_ROTATION = 270
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val child1 =
        FakeUseCase(FakeUseCaseConfig.Builder().setSurfaceOccupancyPriority(1).useCaseConfig)
    private val child2 =
        FakeUseCase(FakeUseCaseConfig.Builder().setSurfaceOccupancyPriority(2).useCaseConfig)
    private val useCaseConfigFactory = FakeUseCaseConfigFactory()
    private val camera = FakeCamera()
    private val secondaryCamera = FakeCamera()
    private val frontCamera =
        FakeCamera(null, FakeCameraInfoInternal(SENSOR_ROTATION, LENS_FACING_FRONT))
    private lateinit var streamSharing: StreamSharing
    private val size = Size(800, 600)
    private val cropRect = Rect(150, 100, 750, 500)
    private lateinit var defaultConfig: UseCaseConfig<*>
    private lateinit var effectProcessor: FakeSurfaceProcessorInternal
    private lateinit var sharingProcessor: FakeSurfaceProcessorInternal
    private lateinit var effect: CameraEffect
    private val testImplementationOption: androidx.camera.core.impl.Config.Option<Int> =
        androidx.camera.core.impl.Config.Option.create(
            "test.testOption",
            Int::class.javaPrimitiveType!!,
        )
    private val testImplementationOptionValue = 5

    @Before
    fun setUp() {
        sharingProcessor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        DefaultSurfaceProcessor.Factory.setSupplier { sharingProcessor }
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(child1, child2),
                emptyList(),
                useCaseConfigFactory,
            )
        defaultConfig = streamSharing.getDefaultConfig(true, useCaseConfigFactory)!!
        effectProcessor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        effect = FakeSurfaceEffect(PREVIEW or VIDEO_CAPTURE, effectProcessor)
    }

    @After
    fun tearDown() {
        if (streamSharing.isInSession) {
            streamSharing.onSessionStop()
        }
        if (streamSharing.camera != null) {
            streamSharing.unbindFromCamera(streamSharing.camera!!)
        }
        if (streamSharing.secondaryCamera != null) {
            streamSharing.unbindFromCamera(streamSharing.secondaryCamera!!)
        }
        effectProcessor.release()
        sharingProcessor.cleanUp()
        effectProcessor.cleanUp()
        shadowOf(getMainLooper()).idle()
    }

    @Test
    fun childOnlyEffect_childGetsItsEffectResolutionValidator() {
        val preview = Preview.Builder().build()
        val videoCapture = VideoCapture.Builder(Recorder.Builder().build()).build()
        val videoValidator = Predicate<Size> { true }
        val videoEffect =
            object : FakeSurfaceEffect(VIDEO_CAPTURE, effectProcessor) {
                override fun getResolutionValidator() = videoValidator
            }

        streamSharing = createStreamSharing(setOf(preview, videoCapture), listOf(videoEffect))

        assertThat(
                streamSharing.virtualCameraAdapter.hasSameChildrenEffectResolutionValidators(
                    mapOf(videoCapture to videoValidator)
                )
            )
            .isTrue()
    }

    @Test
    fun sharingEffect_childrenWithoutOwnEffectInheritItsResolutionValidator() {
        val preview = Preview.Builder().build()
        val videoCapture = VideoCapture.Builder(Recorder.Builder().build()).build()
        val sharingValidator = Predicate<Size> { true }
        val sharingEffect =
            object : FakeSurfaceEffect(PREVIEW or VIDEO_CAPTURE, effectProcessor) {
                override fun getResolutionValidator() = sharingValidator
            }

        streamSharing = createStreamSharing(setOf(preview, videoCapture), listOf(sharingEffect))

        assertThat(
                streamSharing.virtualCameraAdapter.hasSameChildrenEffectResolutionValidators(
                    mapOf(preview to sharingValidator, videoCapture to sharingValidator)
                )
            )
            .isTrue()
    }

    @Test
    fun childEffectWithoutValidator_childDoesNotInheritSharingValidator() {
        val preview = Preview.Builder().build()
        val videoCapture = VideoCapture.Builder(Recorder.Builder().build()).build()
        val sharingValidator = Predicate<Size> { true }
        val sharingEffect =
            object : FakeSurfaceEffect(PREVIEW or VIDEO_CAPTURE, effectProcessor) {
                override fun getResolutionValidator() = sharingValidator
            }
        val videoEffectWithoutValidator = FakeSurfaceEffect(VIDEO_CAPTURE, effectProcessor)

        streamSharing =
            createStreamSharing(
                setOf(preview, videoCapture),
                listOf(sharingEffect, videoEffectWithoutValidator),
            )

        assertThat(
                streamSharing.virtualCameraAdapter.hasSameChildrenEffectResolutionValidators(
                    mapOf(preview to sharingValidator)
                )
            )
            .isTrue()
    }

    @Test
    fun previewOnlyEffectWithVideoCaptureChild_onlyPreviewGetsResolutionValidator() {
        val preview = Preview.Builder().build()
        val videoCapture = VideoCapture.Builder(Recorder.Builder().build()).build()
        val previewValidator = Predicate<Size> { true }
        val previewEffect =
            object : FakeSurfaceEffect(PREVIEW, effectProcessor) {
                override fun getResolutionValidator() = previewValidator
            }

        streamSharing = createStreamSharing(setOf(preview, videoCapture), listOf(previewEffect))

        assertThat(
                streamSharing.virtualCameraAdapter.hasSameChildrenEffectResolutionValidators(
                    mapOf(preview to previewValidator)
                )
            )
            .isTrue()
        assertThat(
                streamSharing.virtualCameraAdapter.hasSameChildrenEffectResolutionValidators(
                    mapOf(preview to previewValidator, videoCapture to previewValidator)
                )
            )
            .isFalse()
    }

    @Test
    fun previewOnlyEffectWithMultiplePreviews_allPreviewsInheritResolutionValidator() {
        val preview1 = Preview.Builder().build()
        val preview2 = Preview.Builder().build()
        val previewValidator = Predicate<Size> { true }
        val previewEffect =
            object : FakeSurfaceEffect(PREVIEW, effectProcessor) {
                override fun getResolutionValidator() = previewValidator
            }

        streamSharing = createStreamSharing(setOf(preview1, preview2), listOf(previewEffect))

        assertThat(streamSharing.isEffectTargetsSupported(PREVIEW)).isTrue()
        assertThat(
                streamSharing.virtualCameraAdapter.hasSameChildrenEffectResolutionValidators(
                    mapOf(preview1 to previewValidator, preview2 to previewValidator)
                )
            )
            .isTrue()
    }

    private fun createStreamSharing(
        children: Set<UseCase>,
        effects: List<CameraEffect>,
    ): StreamSharing =
        StreamSharing(
            camera,
            secondaryCamera,
            CompositionSettings.DEFAULT,
            CompositionSettings.DEFAULT,
            children,
            effects,
            useCaseConfigFactory,
        )

    @Test
    fun effectHandleSharing_effectUsedAsSharingNode() {
        // Arrange: create an effect that handles sharing.
        effect =
            FakeSurfaceEffect(
                PREVIEW or VIDEO_CAPTURE,
                CameraEffect.TRANSFORMATION_CAMERA_AND_SURFACE_ROTATION,
                CameraEffect.OUTPUT_OPTION_ONE_FOR_EACH_TARGET,
                effectProcessor,
            )
        val preview = Preview.Builder().build()
        val videoCapture = VideoCapture.Builder(Recorder.Builder().build()).build()
        streamSharing =
            StreamSharing(
                frontCamera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview, videoCapture),
                emptyList(),
                useCaseConfigFactory,
            )
        streamSharing.setViewPortCropRect(cropRect)
        streamSharing.effect = effect

        // Act: Bind effect and get sharing input edge.
        streamSharing.bindToCamera(frontCamera, null, null, defaultConfig)
        streamSharing.onSuggestedStreamSpecUpdated(StreamSpec.builder(size).build(), null)

        // Assert: the sharing node is built with the effect's processor
        val sharingProcessor =
            (streamSharing.sharingNode!!.surfaceProcessor as SurfaceProcessorWithExecutor).processor
        assertThat(sharingProcessor).isEqualTo(effectProcessor)
        assertThat(streamSharing.sharingInputEdge).isEqualTo(streamSharing.cameraEdge)
        assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[preview]!!.targets)
            .isEqualTo(PREVIEW)
        assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[videoCapture]!!.targets)
            .isEqualTo(VIDEO_CAPTURE)
    }

    @Test
    fun effectHandleRotationAndMirroring_remainingTransformationIsEmpty() {
        // Arrange: create an effect that handles rotation.
        effect =
            FakeSurfaceEffect(
                PREVIEW or VIDEO_CAPTURE,
                CameraEffect.TRANSFORMATION_CAMERA_AND_SURFACE_ROTATION,
                effectProcessor,
            )
        streamSharing =
            StreamSharing(
                frontCamera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(child1),
                emptyList(),
                useCaseConfigFactory,
            )
        streamSharing.setViewPortCropRect(cropRect)
        streamSharing.effect = effect
        // Act: Bind effect and get sharing input edge.
        streamSharing.bindToCamera(frontCamera, null, null, defaultConfig)
        streamSharing.onSuggestedStreamSpecUpdated(StreamSpec.builder(size).build(), null)
        // Assert: no remaining rotation because it's handled by the effect.
        assertThat(streamSharing.sharingInputEdge!!.rotationDegrees).isEqualTo(0)
        assertThat(streamSharing.sharingInputEdge!!.cropRect).isEqualTo(Rect(100, 50, 500, 650))
        assertThat(streamSharing.sharingInputEdge!!.isMirroring).isEqualTo(false)
    }

    @Test
    fun effectDoNotHandleRotationAndMirroring_remainingTransformationIsNotEmpty() {
        // Arrange: create an effect that does not handle rotation.
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(child1),
                emptyList(),
                useCaseConfigFactory,
            )
        streamSharing.setViewPortCropRect(cropRect)
        streamSharing.effect = effect
        // Act: bind effect.
        streamSharing.bindToCamera(frontCamera, null, null, defaultConfig)
        streamSharing.onSuggestedStreamSpecUpdated(StreamSpec.builder(size).build(), null)
        // Assert: the remaining rotation still exists because the effect doesn't handle it. It will
        // be handled by downstream pipeline.
        assertThat(streamSharing.sharingInputEdge!!.rotationDegrees).isEqualTo(SENSOR_ROTATION)
        assertThat(streamSharing.sharingInputEdge!!.cropRect).isEqualTo(Rect(0, 0, 600, 400))
        assertThat(streamSharing.sharingInputEdge!!.isMirroring).isEqualTo(true)
    }

    @Test
    fun effectWithTransformationPassthrough_surfaceProcessorIsNotApplied() {
        // Arrange: create an effect with passthrough transformation.
        effect =
            FakeSurfaceEffect(
                PREVIEW or VIDEO_CAPTURE,
                CameraEffect.TRANSFORMATION_PASSTHROUGH,
                effectProcessor,
            )
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(child1),
                emptyList(),
                useCaseConfigFactory,
            )
        streamSharing.effect = effect
        // Act: bind effect.
        streamSharing.bindToCamera(frontCamera, null, null, defaultConfig)
        streamSharing.onSuggestedStreamSpecUpdated(StreamSpec.builder(size).build(), null)
        // Assert: surface processor is not applied, the sharing input edge is the camera edge.
        assertThat(streamSharing.sharingInputEdge).isEqualTo(streamSharing.cameraEdge)
        assertThat(child1.hasUpstreamEffect).isFalse()
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    fun invokeParentSessionCaptureCallbacks_receivedByChildren() {
        // Arrange.
        val streamUseCaseIntDef = 3L
        val sessionConfig = extendChildAndReturnParentSessionConfig {
            it.setStreamUseCase(streamUseCaseIntDef)
        }

        // Assert: the repeating callback has size 2 (VirtualCamera callback and the child callback)
        assertThat(
                sessionConfig.implementationOptions.retrieveOption(
                    Camera2ImplConfig.STREAM_USE_CASE_OPTION
                )
            )
            .isEqualTo(streamUseCaseIntDef)
    }

    @Test
    fun configureChildWithSessionCaptureCallback_verifyParentSessionCaptureCallbacksCounts() {
        // Arrange.
        val childSessionCaptureCallback = FakeSessionCaptureCallback()
        val sessionConfig = extendChildAndReturnParentSessionConfig {
            it.setSessionCaptureCallback(childSessionCaptureCallback)
        }

        // Assert: the repeating callback has size 2 (VirtualCamera callback and the child callback)
        assertThat(sessionConfig.repeatingCameraCaptureCallbacks).hasSize(2)
        // Assert: the single callback has size of 1 (the child callback)
        assertThat(sessionConfig.singleCameraCaptureCallbacks).hasSize(1)
    }

    @Test
    fun invokeParentSessionStateCallbacks_receivedByChildren() {
        // Arrange.
        val childSessionStateCallback = FakeSessionStateCallback()
        val sessionConfig = extendChildAndReturnParentSessionConfig {
            it.setSessionStateCallback(childSessionStateCallback)
        }

        // Act: invoke the parent camera's callbacks.
        val parentCallback = sessionConfig.sessionStateCallbacks.single()
        parentCallback.onActive(mock(CameraCaptureSession::class.java))
        parentCallback.onClosed(mock(CameraCaptureSession::class.java))
        parentCallback.onConfigureFailed(mock(CameraCaptureSession::class.java))
        parentCallback.onConfigured(mock(CameraCaptureSession::class.java))
        parentCallback.onReady(mock(CameraCaptureSession::class.java))

        // Assert: the child receives the callbacks.
        assertThat(childSessionStateCallback.onActiveCalled).isTrue()
        assertThat(childSessionStateCallback.onClosedCalled).isTrue()
        assertThat(childSessionStateCallback.onConfigureFailedCalled).isTrue()
        assertThat(childSessionStateCallback.onConfiguredCalled).isTrue()
        assertThat(childSessionStateCallback.onReadyCalled).isTrue()
    }

    @Test
    fun invokeParentCameraStateCallbacks_receivedByChildren() {
        // Arrange: create child with DeviceStateCallback
        val childCameraStateCallback = FakeCameraStateCallback()
        val sessionConfig = extendChildAndReturnParentSessionConfig {
            it.setDeviceStateCallback(childCameraStateCallback)
        }

        // Act: invoke the parent camera's callbacks.
        val parentCallback = sessionConfig.deviceStateCallbacks.single()
        parentCallback.onOpened(mock(CameraDevice::class.java))
        parentCallback.onError(mock(CameraDevice::class.java), 0)
        parentCallback.onDisconnected(mock(CameraDevice::class.java))

        // Assert: the child receives the callbacks.
        assertThat(childCameraStateCallback.onOpenedCalled).isTrue()
        assertThat(childCameraStateCallback.onDisconnectedCalled).isTrue()
        assertThat(childCameraStateCallback.onErrorCalled).isTrue()
    }

    @Test
    fun childTakingPicture_getJpegQuality() {
        // Arrange: set up StreamSharing with min latency ImageCapture as child
        val imageCapture =
            ImageCapture.Builder().setCaptureMode(CAPTURE_MODE_MINIMIZE_LATENCY).build()
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(child1, imageCapture),
                emptyList(),
                useCaseConfigFactory,
            )
        streamSharing.bindToCamera(camera, null, null, defaultConfig)
        streamSharing.onSessionStart()
        streamSharing.onSuggestedStreamSpecUpdated(StreamSpec.builder(size).build(), null)
        imageCapture.targetRotation = Surface.ROTATION_90

        // Act: the child takes a picture.
        imageCapture.takePicture(
            directExecutor(),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {}
            },
        )
        shadowOf(getMainLooper()).idle()

        // Assert: the jpeg quality of min latency capture is 95.
        assertThat(sharingProcessor.jpegQuality).isEqualTo(95)
        assertThat(sharingProcessor.rotationDegrees).isEqualTo(270)
    }

    @Test
    fun getParentSurfacePriority_isHighestChildrenPriority() {
        assertThat(
                streamSharing
                    .mergeConfigs(
                        camera.cameraInfoInternal, /*extendedConfig*/
                        null, /*cameraDefaultConfig*/
                        null,
                    )
                    .surfaceOccupancyPriority
            )
            .isEqualTo(2)
    }

    @Test
    fun getParentDynamicRange_isIntersectionOfChildrenDynamicRanges() {
        val unspecifiedChild =
            FakeUseCase(
                FakeUseCaseConfig.Builder()
                    .setSurfaceOccupancyPriority(1)
                    .setDynamicRange(DynamicRange.UNSPECIFIED)
                    .useCaseConfig
            )
        val hdrChild =
            FakeUseCase(
                FakeUseCaseConfig.Builder()
                    .setSurfaceOccupancyPriority(2)
                    .setDynamicRange(HLG_10_BIT)
                    .useCaseConfig
            )
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(unspecifiedChild, hdrChild),
                emptyList(),
                useCaseConfigFactory,
            )
        assertThat(
                streamSharing
                    .mergeConfigs(
                        camera.cameraInfoInternal, /*extendedConfig*/
                        null, /*cameraDefaultConfig*/
                        null,
                    )
                    .dynamicRange
            )
            .isEqualTo(HLG_10_BIT)
    }

    @Test
    fun getParentSupportedDynamicRanges_isSupportedDynamicRangesOfChildSettingIt() {
        // Arrange: e.g. a VideoCapture child sets its supported dynamic ranges while a Preview
        // child doesn't.
        val childWithSupportedDynamicRanges =
            FakeUseCase(
                FakeUseCaseConfig.Builder()
                    .setSurfaceOccupancyPriority(1)
                    .apply {
                        mutableConfig.insertOption(
                            OPTION_INPUT_SUPPORTED_DYNAMIC_RANGES,
                            setOf(SDR, HLG_10_BIT),
                        )
                    }
                    .useCaseConfig
            )
        val childWithoutSupportedDynamicRanges =
            FakeUseCase(FakeUseCaseConfig.Builder().setSurfaceOccupancyPriority(2).useCaseConfig)
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(childWithSupportedDynamicRanges, childWithoutSupportedDynamicRanges),
                emptyList(),
                useCaseConfigFactory,
            )

        // Act.
        val config = streamSharing.mergeConfigs(camera.cameraInfoInternal, null, null)

        // Assert.
        assertThat((config as ImageInputConfig).supportedDynamicRanges)
            .containsExactly(SDR, HLG_10_BIT)
    }

    @Test
    fun getParentSupportedDynamicRanges_isNull_whenNoChildSetsIt() {
        // Arrange.
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(child1, child2),
                emptyList(),
                useCaseConfigFactory,
            )

        // Act.
        val config = streamSharing.mergeConfigs(camera.cameraInfoInternal, null, null)

        // Assert.
        assertThat((config as ImageInputConfig).supportedDynamicRanges).isNull()
    }

    @Test(expected = IllegalArgumentException::class)
    fun getParentDynamicRange_exception_whenChildrenDynamicRangesConflict() {
        val sdrChild =
            FakeUseCase(
                FakeUseCaseConfig.Builder()
                    .setSurfaceOccupancyPriority(1)
                    .setDynamicRange(SDR)
                    .useCaseConfig
            )
        val hdrChild =
            FakeUseCase(
                FakeUseCaseConfig.Builder()
                    .setSurfaceOccupancyPriority(2)
                    .setDynamicRange(HLG_10_BIT)
                    .useCaseConfig
            )
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(sdrChild, hdrChild),
                emptyList(),
                useCaseConfigFactory,
            )
        streamSharing.mergeConfigs(
            camera.cameraInfoInternal, /*extendedConfig*/
            null, /*cameraDefaultConfig*/
            null,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun getParentDynamicRange_exception_whenHdrUnspecifiedAndSdrSmpte209450Conflict() {
        val sdrSmpteChild =
            FakeUseCase(
                FakeUseCaseConfig.Builder()
                    .setSurfaceOccupancyPriority(1)
                    .setDynamicRange(DynamicRange.SDR_SMPTE_2094_50)
                    .useCaseConfig
            )
        val hdrChild =
            FakeUseCase(
                FakeUseCaseConfig.Builder()
                    .setSurfaceOccupancyPriority(2)
                    .setDynamicRange(DynamicRange.HDR_UNSPECIFIED_10_BIT)
                    .useCaseConfig
            )
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(sdrSmpteChild, hdrChild),
                emptyList(),
                useCaseConfigFactory,
            )
        streamSharing.mergeConfigs(
            camera.cameraInfoInternal, /*extendedConfig*/
            null, /*cameraDefaultConfig*/
            null,
        )
    }

    @Test
    fun getParentDynamicRange_resolvesHdrUnspecifiedWithHlg10BitSmpte209450() {
        val unspecifiedChild =
            FakeUseCase(
                FakeUseCaseConfig.Builder()
                    .setSurfaceOccupancyPriority(1)
                    .setDynamicRange(DynamicRange.HDR_UNSPECIFIED_10_BIT)
                    .useCaseConfig
            )
        val hdrChild =
            FakeUseCase(
                FakeUseCaseConfig.Builder()
                    .setSurfaceOccupancyPriority(2)
                    .setDynamicRange(DynamicRange.HLG_10_BIT_SMPTE_2094_50)
                    .useCaseConfig
            )
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(unspecifiedChild, hdrChild),
                emptyList(),
                useCaseConfigFactory,
            )
        assertThat(
                streamSharing
                    .mergeConfigs(
                        camera.cameraInfoInternal, /*extendedConfig*/
                        null, /*cameraDefaultConfig*/
                        null,
                    )
                    .dynamicRange
            )
            .isEqualTo(DynamicRange.HLG_10_BIT_SMPTE_2094_50)
    }

    @Test
    fun verifySupportedEffects() {
        assertThat(streamSharing.isEffectTargetsSupported(PREVIEW or VIDEO_CAPTURE)).isTrue()
        assertThat(streamSharing.isEffectTargetsSupported(PREVIEW or IMAGE_CAPTURE)).isTrue()
        assertThat(
                streamSharing.isEffectTargetsSupported(PREVIEW or VIDEO_CAPTURE or IMAGE_CAPTURE)
            )
            .isTrue()
        assertThat(streamSharing.isEffectTargetsSupported(IMAGE_CAPTURE)).isFalse()
        assertThat(streamSharing.isEffectTargetsSupported(PREVIEW)).isTrue()
        assertThat(streamSharing.isEffectTargetsSupported(VIDEO_CAPTURE)).isFalse()
    }

    @Test
    fun verifySupportedEffects_withPreviewAndVideoCaptureChildren() {
        val preview = Preview.Builder().build()
        val videoCapture = VideoCapture.Builder(Recorder.Builder().build()).build()
        streamSharing = createStreamSharing(setOf(preview, videoCapture), emptyList())

        assertThat(streamSharing.isEffectTargetsSupported(PREVIEW)).isFalse()
        assertThat(streamSharing.isEffectTargetsSupported(VIDEO_CAPTURE)).isFalse()
        assertThat(streamSharing.isEffectTargetsSupported(IMAGE_CAPTURE)).isFalse()
        assertThat(streamSharing.isEffectTargetsSupported(PREVIEW or VIDEO_CAPTURE)).isTrue()
        assertThat(
                streamSharing.isEffectTargetsSupported(PREVIEW or VIDEO_CAPTURE or IMAGE_CAPTURE)
            )
            .isTrue()
    }

    @Test
    fun verifySupportedEffects_withMultiplePreviewChildren() {
        val preview1 = Preview.Builder().build()
        val preview2 = Preview.Builder().build()
        streamSharing = createStreamSharing(setOf(preview1, preview2), emptyList())

        assertThat(streamSharing.isEffectTargetsSupported(PREVIEW)).isTrue()
        assertThat(streamSharing.isEffectTargetsSupported(VIDEO_CAPTURE)).isFalse()
        assertThat(streamSharing.isEffectTargetsSupported(IMAGE_CAPTURE)).isFalse()
        assertThat(streamSharing.isEffectTargetsSupported(PREVIEW or VIDEO_CAPTURE)).isTrue()
        assertThat(
                streamSharing.isEffectTargetsSupported(PREVIEW or VIDEO_CAPTURE or IMAGE_CAPTURE)
            )
            .isTrue()
    }

    @Test
    fun verifySupportedEffects_withImageCaptureChild() {
        val preview = Preview.Builder().build()
        val videoCapture = VideoCapture.Builder(Recorder.Builder().build()).build()
        val imageCapture = ImageCapture.Builder().build()

        val testCases =
            listOf(
                Pair(setOf(preview, videoCapture, imageCapture), false),
                Pair(setOf(preview, imageCapture), true),
            )
        for ((children, supportsPreviewAndImage) in testCases) {
            streamSharing = createStreamSharing(children, emptyList())

            assertThat(streamSharing.isEffectTargetsSupported(PREVIEW)).isFalse()
            assertThat(streamSharing.isEffectTargetsSupported(VIDEO_CAPTURE)).isFalse()
            assertThat(streamSharing.isEffectTargetsSupported(IMAGE_CAPTURE)).isFalse()
            assertThat(streamSharing.isEffectTargetsSupported(PREVIEW or VIDEO_CAPTURE)).isFalse()
            assertThat(streamSharing.isEffectTargetsSupported(PREVIEW or IMAGE_CAPTURE))
                .isEqualTo(supportsPreviewAndImage)
            assertThat(
                    streamSharing.isEffectTargetsSupported(
                        PREVIEW or VIDEO_CAPTURE or IMAGE_CAPTURE
                    )
                )
                .isTrue()
        }
    }

    @Test
    fun previewAndImageEffect_oneForEachTarget_setsPreviewAndImageEdges() {
        // Arrange: create a PREVIEW | IMAGE_CAPTURE effect that outputs directly to each target.
        val previewImageEffect =
            object :
                CameraEffect(
                    PREVIEW or IMAGE_CAPTURE,
                    OUTPUT_OPTION_ONE_FOR_EACH_TARGET,
                    TRANSFORMATION_ARBITRARY,
                    mainThreadExecutor(),
                    effectProcessor,
                    {},
                ) {}
        val preview = Preview.Builder().build()
        preview.setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
        val imageCapture = ImageCapture.Builder().build()
        streamSharing =
            createSingleCameraStreamSharing(
                frontCamera,
                setOf(preview, imageCapture),
                listOf(previewImageEffect),
            )
        streamSharing.setViewPortCropRect(cropRect)

        // Act: create pipeline and start session so both Preview and ImageCapture outputs attach.
        bindAndStartSession(frontCamera)

        // Assert: effect handles sharing and receives both PREVIEW and JPEG IMAGE_CAPTURE outputs.
        val sharingProcessor =
            (streamSharing.sharingNode!!.surfaceProcessor as SurfaceProcessorWithExecutor).processor
        assertThat(sharingProcessor).isEqualTo(effectProcessor)
        assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[preview]!!.targets)
            .isEqualTo(PREVIEW)
        assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[imageCapture]!!.targets)
            .isEqualTo(IMAGE_CAPTURE)
        assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[imageCapture]!!.format)
            .isEqualTo(ImageFormat.JPEG)
        assertThat(effectProcessor.surfaceRequest).isNotNull()
        assertThat(effectProcessor.surfaceOutputs.keys).containsExactly(PREVIEW, IMAGE_CAPTURE)
        assertThat(effectProcessor.surfaceOutputs[IMAGE_CAPTURE]!!.format)
            .isEqualTo(ImageFormat.JPEG)
    }

    @Test
    fun previewAndImageEffect_oneForAllTargets_createsEffectAndCopyNodesAndSnapshots() {
        // Arrange: create a public default ONE_FOR_ALL_TARGETS PREVIEW | IMAGE_CAPTURE effect.
        val previewImageEffect = FakeSurfaceEffect(PREVIEW or IMAGE_CAPTURE, effectProcessor)
        val preview = Preview.Builder().build()
        preview.setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
        val imageCapture =
            ImageCapture.Builder().setCaptureMode(CAPTURE_MODE_MINIMIZE_LATENCY).build()
        streamSharing =
            createSingleCameraStreamSharing(
                frontCamera,
                setOf(preview, imageCapture),
                listOf(previewImageEffect),
            )
        streamSharing.setViewPortCropRect(cropRect)

        // Act: bind, start session, and take a picture.
        bindAndStartSession(frontCamera)
        imageCapture.targetRotation = Surface.ROTATION_90
        imageCapture.takePicture(
            directExecutor(),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    image.close()
                }
            },
        )
        shadowOf(getMainLooper()).idle()

        // Assert: effect node transforms input before DefaultSurfaceProcessor copies/snapshots.
        assertThat(effectProcessor.surfaceRequest).isNotNull()
        assertThat(effectProcessor.surfaceOutputs.keys).containsExactly(PREVIEW or IMAGE_CAPTURE)
        assertThat(sharingProcessor.surfaceRequest).isNotNull()
        assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[preview]!!.targets)
            .isEqualTo(PREVIEW)
        assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[imageCapture]!!.targets)
            .isEqualTo(IMAGE_CAPTURE)
        assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[imageCapture]!!.format)
            .isEqualTo(ImageFormat.JPEG)
        assertThat(sharingProcessor.jpegQuality).isEqualTo(95)
        assertThat(sharingProcessor.rotationDegrees).isEqualTo(90)
    }

    @Test
    fun hasEffect_createEffectNode() {
        // Arrange: set an effect on StreamSharing.
        streamSharing.bindToCamera(frontCamera, null, null, defaultConfig)
        streamSharing.effect = effect
        // Act: create pipeline
        streamSharing.onSuggestedStreamSpecUpdated(StreamSpec.builder(size).build(), null)
        shadowOf(getMainLooper()).idle()
        // Assert: processors received input and output Surfaces.
        assertThat(effectProcessor.surfaceRequest).isNotNull()
        assertThat(effectProcessor.surfaceOutputs).isNotEmpty()
        assertThat(sharingProcessor.surfaceRequest).isNotNull()
        // Assert: effect implementation receives correct transformation.
        var transformationInfo: SurfaceRequest.TransformationInfo? = null
        effectProcessor.surfaceRequest!!.setTransformationInfoListener(mainThreadExecutor()) {
            transformationInfo = it
        }
        shadowOf(getMainLooper()).idle()
        assertThat(transformationInfo).isNotNull()
        assertThat(transformationInfo!!.rotationDegrees).isEqualTo(SENSOR_ROTATION)
        assertThat(transformationInfo.isMirroring).isTrue()
        // Act: unbind StreamSharing.
        streamSharing.unbindFromCamera(frontCamera)
        shadowOf(getMainLooper()).idle()
        // Assert: the processors received signals to release the Surfaces.
        assertThat(effectProcessor.isInputSurfaceReleased).isTrue()
        assertThat(effectProcessor.isOutputSurfaceRequestedToClose.values.single()).isTrue()
        assertThat(sharingProcessor.isInputSurfaceReleased).isTrue()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun feedMetadataToParent_propagatesToChildren() {
        // Arrange: set tag bundle in children SessionConfig.
        val key = "key"
        val value = "value"
        val result1 = child1.setTagBundleOnSessionConfigAsync(key, value)
        val result2 = child2.setTagBundleOnSessionConfigAsync(key, value)
        streamSharing.bindToCamera(camera, null, null, defaultConfig)
        streamSharing.onSuggestedStreamSpecUpdated(StreamSpec.builder(size).build(), null)

        // Act: feed metadata to the parent.
        streamSharing.sessionConfig.repeatingCameraCaptureCallbacks
            .single()
            .onCaptureCompleted(CaptureConfig.DEFAULT_ID, FakeCameraCaptureResult())

        // Assert: children receives the metadata with the tag bundle overridden.
        assertThat(result1.getCompleted().tagBundle.getTag(key)).isEqualTo(value)
        assertThat(result2.getCompleted().tagBundle.getTag(key)).isEqualTo(value)
    }

    @Test
    fun sessionConfigMatchesStreamSpec() {
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(child1),
                emptyList(),
                useCaseConfigFactory,
            )
        streamSharing.bindToCamera(camera, null, null, defaultConfig)

        // Act: update stream specification.
        streamSharing.onSuggestedStreamSpecUpdated(
            StreamSpec.builder(size)
                .setSessionType(SESSION_TYPE_HIGH_SPEED)
                .setExpectedFrameRateRange(Range.create(30, 60))
                .build(),
            null,
        )

        // Assert: the session config gets the correct values from stream specification.
        val sessionConfig = streamSharing.sessionConfig
        assertThat(sessionConfig.sessionType).isEqualTo(SESSION_TYPE_HIGH_SPEED)
        assertThat(sessionConfig.expectedFrameRateRange).isEqualTo(Range.create(30, 60))
    }

    @Test
    fun sessionConfigHasStreamSpecImplementationOptions_whenCreatePipeline() {
        // Arrange: set up StreamSharing with ImageCapture as child
        val imageCapture = ImageCapture.Builder().build()
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(child1, imageCapture),
                emptyList(),
                useCaseConfigFactory,
            )
        streamSharing.bindToCamera(camera, null, null, defaultConfig)

        // Act: update stream specification.
        val streamSpecOptions = MutableOptionsBundle.create()
        streamSpecOptions.insertOption(testImplementationOption, testImplementationOptionValue)
        streamSharing.onSuggestedStreamSpecUpdated(
            StreamSpec.builder(size).setImplementationOptions(streamSpecOptions).build(),
            null,
        )

        // Assert: the session config gets the correct implementation options from stream
        // specification.
        assertThat(
                streamSharing.sessionConfig.implementationOptions.retrieveOption(
                    testImplementationOption
                )
            )
            .isEqualTo(testImplementationOptionValue)
    }

    @Test
    fun sessionConfigHasStreamSpecImplementationOptions_whenUpdateStreamSpecImplOptions() {
        // Arrange: set up StreamSharing with ImageCapture as child with initial stream
        // specification implementation options.
        val imageCapture = ImageCapture.Builder().build()
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(child1, imageCapture),
                emptyList(),
                useCaseConfigFactory,
            )
        streamSharing.bindToCamera(camera, null, null, defaultConfig)
        var streamSpecOptions = MutableOptionsBundle.create()
        streamSpecOptions.insertOption(testImplementationOption, testImplementationOptionValue)
        streamSharing.updateSuggestedStreamSpec(
            StreamSpec.builder(size).setImplementationOptions(streamSpecOptions).build(),
            null,
        )

        // Act: update stream specification implementation options.
        val newImplementationOptionValue = 6
        streamSpecOptions = MutableOptionsBundle.create()
        streamSpecOptions.insertOption(testImplementationOption, newImplementationOptionValue)
        streamSharing.updateSuggestedStreamSpecImplementationOptions(streamSpecOptions)

        // Assert: the session config gets the correct implementation options from stream
        // specification.
        assertThat(
                streamSharing.sessionConfig.implementationOptions.retrieveOption(
                    testImplementationOption
                )
            )
            .isEqualTo(newImplementationOptionValue)
    }

    @Test
    fun sessionConfigIsSdr_whenUpdateStreamSpecWithDefaultDynamicRangeSettings() {
        // Arrange.
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(child1),
                emptyList(),
                useCaseConfigFactory,
            )
        streamSharing.bindToCamera(camera, null, null, defaultConfig)

        // Act: update stream specification.
        streamSharing.onSuggestedStreamSpecUpdated(StreamSpec.builder(size).build(), null)

        // Assert: the session config gets the correct dynamic range.
        val outputConfigs = streamSharing.sessionConfig.outputConfigs
        assertThat(outputConfigs).hasSize(1)
        assertThat(outputConfigs[0].dynamicRange).isEqualTo(SDR)
    }

    @Test
    fun sessionConfigIsHdr_whenUpdateStreamSpecWithHdr() {
        // Arrange.
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(child1),
                emptyList(),
                useCaseConfigFactory,
            )
        streamSharing.bindToCamera(camera, null, null, defaultConfig)

        // Act: update stream specification.
        streamSharing.onSuggestedStreamSpecUpdated(
            StreamSpec.builder(size).setDynamicRange(HLG_10_BIT).build(),
            null,
        )

        // Assert: the session config gets the correct dynamic range.
        val outputConfigs = streamSharing.sessionConfig.outputConfigs
        assertThat(outputConfigs).hasSize(1)
        assertThat(outputConfigs[0].dynamicRange).isEqualTo(HLG_10_BIT)
    }

    @Suppress("DEPRECATION")
    private fun extendChildAndReturnParentSessionConfig(
        extender: (Camera2Interop.Extender<Preview>) -> Unit
    ): SessionConfig {
        val previewBuilder = Preview.Builder().apply { extender(Camera2Interop.Extender(this)) }
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(previewBuilder.build()),
                emptyList(),
                CameraUseCaseAdapter(context),
            )
        streamSharing.bindToCamera(camera, null, null, defaultConfig)
        streamSharing.onSuggestedStreamSpecUpdated(StreamSpec.builder(size).build(), null)
        return streamSharing.sessionConfig
    }

    private fun FakeUseCase.setTagBundleOnSessionConfigAsync(
        key: String,
        value: String,
    ): Deferred<CameraCaptureResult> {
        val deferredResult = CompletableDeferred<CameraCaptureResult>()
        this.setSessionConfigSupplier {
            val builder = SessionConfig.Builder()
            builder.addTag(key, value)
            builder.addRepeatingCameraCaptureCallback(
                object : CameraCaptureCallback() {
                    override fun onCaptureCompleted(
                        captureConfig: Int,
                        cameraCaptureResult: CameraCaptureResult,
                    ) {
                        deferredResult.complete(cameraCaptureResult)
                    }
                }
            )
            builder.build()
        }
        return deferredResult
    }

    private fun FakeUseCase.setSurfaceOnSessionConfig(surface: Surface) {
        this.setSessionConfigSupplier {
            SessionConfig.Builder()
                .addSurface(
                    object : DeferrableSurface(size, ImageFormat.PRIVATE) {
                        override fun provideSurface(): ListenableFuture<Surface> {
                            return Futures.immediateFuture(surface)
                        }
                    }
                )
                .build()
        }
    }

    @Test
    fun updateStreamSpec_propagatesToChildren() {
        // Arrange: bind StreamSharing to the camera.
        streamSharing.bindToCamera(camera, null, null, defaultConfig)

        // Act: update suggested specs.
        streamSharing.onSuggestedStreamSpecUpdated(
            StreamSpec.builder(size)
                .setSessionType(SESSION_TYPE_HIGH_SPEED)
                .setExpectedFrameRateRange(Range(30, 60))
                .build(),
            null,
        )

        // Assert: StreamSharing pipeline created.
        val node = streamSharing.sharingNode!!
        val cameraEdge = streamSharing.cameraEdge!!
        assertThat(streamSharing.cameraEdge).isNotNull()
        assertThat(streamSharing.sharingNode).isNotNull()
        assertThat(streamSharing.sessionConfig.repeatingCameraCaptureCallbacks).isNotEmpty()
        // Assert: specs propagated to children.
        assertThat(child1.attachedStreamSpec).isNotNull()
        assertThat(child1.attachedStreamSpec!!.sessionType).isEqualTo(SESSION_TYPE_HIGH_SPEED)
        assertThat(child1.attachedStreamSpec!!.expectedFrameRateRange).isEqualTo(Range(30, 60))
        assertThat(child2.attachedStreamSpec).isNotNull()
        assertThat(child2.attachedStreamSpec!!.sessionType).isEqualTo(SESSION_TYPE_HIGH_SPEED)
        assertThat(child2.attachedStreamSpec!!.expectedFrameRateRange).isEqualTo(Range(30, 60))

        // Act: unbind StreamSharing.
        streamSharing.unbindFromCamera(camera)

        // Assert: pipeline is cleared.
        assertThat(streamSharing.cameraEdge).isNull()
        assertThat(streamSharing.sharingNode).isNull()
        assertThat((node.surfaceProcessor as FakeSurfaceProcessorInternal).isReleased).isTrue()
        assertThat(cameraEdge.isClosed).isTrue()
        assertThat(child1.attachedStreamSpec).isNull()
        assertThat(child2.attachedStreamSpec).isNull()
    }

    @Test
    fun onError_restartsPipeline() {
        // Arrange: bind stream sharing and update specs.
        streamSharing.bindToCamera(camera, null, null, defaultConfig)
        streamSharing.onSuggestedStreamSpecUpdated(StreamSpec.builder(size).build(), null)
        val cameraEdge = streamSharing.cameraEdge
        val node = streamSharing.sharingNode
        // Arrange: given children new Surfaces.
        val surfaceTexture1 = SurfaceTexture(0)
        val surface1 = Surface(surfaceTexture1)
        child1.notifyActiveForTesting()
        child1.setSurfaceOnSessionConfig(surface1)
        val surfaceTexture2 = SurfaceTexture(0)
        val surface2 = Surface(surfaceTexture2)
        child2.notifyActiveForTesting()
        child2.setSurfaceOnSessionConfig(surface2)

        // Act: send error to StreamSharing
        val sessionConfig = streamSharing.sessionConfig
        sessionConfig.errorListener!!.onError(
            sessionConfig,
            SessionConfig.SessionError.SESSION_ERROR_SURFACE_NEEDS_RESET,
        )
        shadowOf(getMainLooper()).idle()

        // Assert: StreamSharing and children pipeline are recreated.
        assertThat(streamSharing.cameraEdge).isNotSameInstanceAs(cameraEdge)
        assertThat(streamSharing.sharingNode).isNotSameInstanceAs(node)
        assertThat(child1.pipelineCreationCount).isEqualTo(2)
        assertThat(child2.pipelineCreationCount).isEqualTo(2)
        shadowOf(getMainLooper()).idle()
        // Assert: child Surface are propagated to StreamSharing.
        val child1Surface =
            streamSharing.virtualCameraAdapter.mChildrenEdges[child1]!!
                .deferrableSurfaceForTesting
                .surface
        assertThat(child1Surface.isDone).isTrue()
        assertThat(child1Surface.get()).isEqualTo(surface1)
        val child2Surface =
            streamSharing.virtualCameraAdapter.mChildrenEdges[child2]!!
                .deferrableSurfaceForTesting
                .surface
        assertThat(child2Surface.isDone).isTrue()
        assertThat(child2Surface.get()).isEqualTo(surface2)

        // Cleanup.
        surfaceTexture1.release()
        surface1.release()
        surfaceTexture2.release()
        surface2.release()
    }

    @Test
    fun bindChildToCamera_virtualCameraHasNoTransform() {
        // Act.
        streamSharing.bindToCamera(camera, null, null, null)
        // Assert.
        assertThat(child1.camera!!.hasTransform).isFalse()
        assertThat(child2.camera!!.hasTransform).isFalse()
    }

    @Test
    fun bindChildToCamera_virtualCameraHasNoRotationDegrees() {
        // Act.
        streamSharing.bindToCamera(frontCamera, null, null, null)
        // Assert.
        assertThat(child1.camera!!.cameraInfoInternal.getSensorRotationDegrees(Surface.ROTATION_0))
            .isEqualTo(0)
        assertThat(child2.camera!!.cameraInfoInternal.getSensorRotationDegrees(Surface.ROTATION_0))
            .isEqualTo(0)
    }

    @Test
    fun bindAndUnbindParent_propagatesToChildren() {
        // Assert: children not bound to camera by default.
        assertThat(child1.camera).isNull()
        assertThat(child2.camera).isNull()
        // Act: bind to camera.
        streamSharing.bindToCamera(camera, null, null, null)
        // Assert: children bound to the virtual camera.
        assertThat(child1.camera).isInstanceOf(VirtualCamera::class.java)
        assertThat(child1.mergedConfigRetrieved).isTrue()
        assertThat(child2.camera).isInstanceOf(VirtualCamera::class.java)
        assertThat(child2.mergedConfigRetrieved).isTrue()
        // Act: unbind.
        streamSharing.unbindFromCamera(camera)
        // Assert: children not bound.
        assertThat(child1.camera).isNull()
        assertThat(child2.camera).isNull()
    }

    @Test
    fun attachAndDetachParent_propagatesToChildren() {
        // Assert: children not attached by default.
        assertThat(child1.stateAttachedCount).isEqualTo(0)
        assertThat(child2.stateAttachedCount).isEqualTo(0)
        // Act: attach.
        streamSharing.onSessionStart()
        // Assert: children attached.
        assertThat(child1.stateAttachedCount).isEqualTo(1)
        assertThat(child2.stateAttachedCount).isEqualTo(1)
        // Act: detach.
        streamSharing.onSessionStop()
        // Assert: children not attached.
        assertThat(child1.stateAttachedCount).isEqualTo(0)
        assertThat(child2.stateAttachedCount).isEqualTo(0)
    }

    @Test
    fun getDefaultConfig_usesVideoCaptureType() {
        val config = streamSharing.getDefaultConfig(true, useCaseConfigFactory)!!

        assertThat(useCaseConfigFactory.lastRequestedCaptureType)
            .isEqualTo(CaptureType.STREAM_SHARING)
        assertThat(config.retrieveOption(OPTION_TARGET_CLASS, null))
            .isEqualTo(StreamSharing::class.java)
        assertThat(config.retrieveOption(OPTION_TARGET_NAME, null))
            .startsWith("androidx.camera.core.streamsharing.StreamSharing-")
    }

    @Test
    fun getDefaultConfig_getCaptureTypes() {
        val config: StreamSharingConfig =
            (streamSharing.getDefaultConfig(true, useCaseConfigFactory) as StreamSharingConfig?)!!
        assertThat(config.captureTypes.size).isEqualTo(2)
        assertThat(config.captureTypes[0]).isEqualTo(CaptureType.PREVIEW)
        assertThat(config.captureTypes[1]).isEqualTo(CaptureType.PREVIEW)
    }

    @Test
    fun getParentPreviewStabilizationMode_isPreviewChildMode() {
        val preview = Preview.Builder().setPreviewStabilizationEnabled(true).build()
        val videoCapture =
            VideoCapture.Builder(Recorder.Builder().build())
                .setVideoStabilizationEnabled(false)
                .build()

        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview, videoCapture),
                emptyList(),
                useCaseConfigFactory,
            )
        assertThat(
                streamSharing
                    .mergeConfigs(
                        camera.cameraInfoInternal, /*extendedConfig*/
                        null, /*cameraDefaultConfig*/
                        null,
                    )
                    .previewStabilizationMode
            )
            .isEqualTo(StabilizationMode.ON)
    }

    @Test
    fun getParentVideoStabilizationMode_isVideoCaptureChildMode() {
        val preview = Preview.Builder().setPreviewStabilizationEnabled(false).build()
        val videoCapture =
            VideoCapture.Builder(Recorder.Builder().build())
                .setVideoStabilizationEnabled(true)
                .build()

        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview, videoCapture),
                emptyList(),
                useCaseConfigFactory,
            )
        assertThat(
                streamSharing
                    .mergeConfigs(
                        camera.cameraInfoInternal, /*extendedConfig*/
                        null, /*cameraDefaultConfig*/
                        null,
                    )
                    .videoStabilizationMode
            )
            .isEqualTo(StabilizationMode.ON)
    }

    @Test
    fun propagateChildrenTemplate_noVideoCapture() {
        // Arrange.
        val preview = Preview.Builder().build()
        val imageCapture = ImageCapture.Builder().build()
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview, imageCapture),
                emptyList(),
                useCaseConfigFactory,
            )
        streamSharing.bindToCamera(camera, null, null, defaultConfig)

        // Act: update stream specification.
        streamSharing.onSuggestedStreamSpecUpdated(StreamSpec.builder(size).build(), null)

        // Assert:
        assertThat(streamSharing.sessionConfig.templateType).isEqualTo(TEMPLATE_PREVIEW)
    }

    @Test
    fun propagateChildrenTemplate_hasVideoCapture() {
        // Arrange.
        val preview = Preview.Builder().build()
        val imageCapture = ImageCapture.Builder().build()
        val videoCapture = VideoCapture.withOutput(Recorder.Builder().build())
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview, imageCapture, videoCapture),
                emptyList(),
                useCaseConfigFactory,
            )
        streamSharing.bindToCamera(camera, null, null, defaultConfig)

        // Act: update stream specification.
        streamSharing.onSuggestedStreamSpecUpdated(StreamSpec.builder(size).build(), null)

        // Assert:
        assertThat(streamSharing.sessionConfig.templateType).isEqualTo(TEMPLATE_RECORD)
    }

    @Test
    fun noTargetFrameRate_hasVideoCapture_usesDefaultVideoFrameRate() {
        // Arrange.
        val preview = Preview.Builder().build()
        val videoCapture = VideoCapture.withOutput(Recorder.Builder().build())
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview, videoCapture),
                emptyList(),
                useCaseConfigFactory,
            )
        streamSharing.bindToCamera(camera, null, null, defaultConfig)

        // Act.
        streamSharing.onSuggestedStreamSpecUpdated(StreamSpec.builder(size).build(), null)

        // Assert: the shared stream requests the frame rate the video encoder is configured for.
        assertThat(streamSharing.sessionConfig.expectedFrameRateRange).isEqualTo(Range(30, 30))
    }

    @Test
    fun noTargetFrameRate_dualCamera_secondarySessionUsesSecondaryCameraRanges() {
        // Arrange: the secondary camera doesn't support the preferred [30, 30].
        val secondaryCameraWithoutFixed30 =
            FakeCamera(
                null,
                FakeCameraInfoInternal().apply {
                    setSupportedFrameRateRanges(setOf(Range(24, 24), Range(60, 60)))
                },
            )
        val dualProcessor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        try {
            withFakeDualProcessor(dualProcessor) {
                val preview = Preview.Builder().build()
                val videoCapture = VideoCapture.withOutput(Recorder.Builder().build())
                streamSharing =
                    StreamSharing(
                        camera,
                        secondaryCameraWithoutFixed30,
                        CompositionSettings.DEFAULT,
                        CompositionSettings.DEFAULT,
                        setOf(preview, videoCapture),
                        emptyList(),
                        useCaseConfigFactory,
                    )
                streamSharing.bindToCamera(
                    camera,
                    secondaryCameraWithoutFixed30,
                    null,
                    defaultConfig,
                )

                // Act.
                streamSharing.updateSuggestedStreamSpec(
                    StreamSpec.builder(size).build(),
                    StreamSpec.builder(size).build(),
                )

                // Assert: each session resolves the default against its own camera.
                assertThat(streamSharing.sessionConfig.expectedFrameRateRange)
                    .isEqualTo(Range(30, 30))
                assertThat(streamSharing.secondarySessionConfig.expectedFrameRateRange)
                    .isEqualTo(Range(24, 24))
            }
        } finally {
            if (streamSharing.camera != null) {
                streamSharing.unbindFromCamera(camera)
            }
            if (streamSharing.secondaryCamera != null) {
                streamSharing.unbindFromCamera(secondaryCameraWithoutFixed30)
            }
            dualProcessor.cleanUp()
        }
    }

    @Test
    fun noTargetFrameRate_noVideoCapture_frameRateUnspecified() {
        // Arrange.
        val preview = Preview.Builder().build()
        val imageCapture = ImageCapture.Builder().build()
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview, imageCapture),
                emptyList(),
                useCaseConfigFactory,
            )
        streamSharing.bindToCamera(camera, null, null, defaultConfig)

        // Act.
        streamSharing.onSuggestedStreamSpecUpdated(StreamSpec.builder(size).build(), null)

        // Assert.
        assertThat(streamSharing.sessionConfig.expectedFrameRateRange)
            .isEqualTo(StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED)
    }

    @Test
    fun getParentTargetFrameRate_whenBothChildrenTargetFrameRateNotSpecified() =
        getParentTargetFrameRate_fromChildrenTargetFrameRates(
            null,
            null,
            StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED,
        )

    @Test
    fun getParentTargetFrameRate_whenFirstChildTargetFrameRateNotSpecified() =
        getParentTargetFrameRate_fromChildrenTargetFrameRates(
            null,
            Range.create(15, 30),
            Range.create(15, 30),
        )

    @Test
    fun getParentTargetFrameRate_whenSecondChildTargetFrameRateNotSpecified() =
        getParentTargetFrameRate_fromChildrenTargetFrameRates(
            Range.create(15, 30),
            null,
            Range.create(15, 30),
        )

    @Test
    fun getParentTargetFrameRate_isIntersectionOfChildrenTargetFrameRates() =
        getParentTargetFrameRate_fromChildrenTargetFrameRates(
            Range.create(15, 30),
            Range.create(25, 40),
            Range.create(25, 30),
        )

    @Test
    fun getParentTargetFrameRate_isExtendedRangeOfChildrenTargetFrameRates() =
        getParentTargetFrameRate_fromChildrenTargetFrameRates(
            Range.create(15, 30),
            Range.create(60, 60),
            Range.create(15, 60),
        )

    private fun getParentTargetFrameRate_fromChildrenTargetFrameRates(
        targetFrameRate1: Range<Int>?,
        targetFrameRate2: Range<Int>?,
        expectedFrameRate: Range<Int>,
    ) {
        val child1 =
            FakeUseCase(
                FakeUseCaseConfig.Builder()
                    .setSurfaceOccupancyPriority(1)
                    .apply { targetFrameRate1?.let { setTargetFrameRate(it) } }
                    .useCaseConfig
            )
        val child2 =
            FakeUseCase(
                FakeUseCaseConfig.Builder()
                    .setSurfaceOccupancyPriority(2)
                    .apply { targetFrameRate2?.let { setTargetFrameRate(it) } }
                    .useCaseConfig
            )
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(child1, child2),
                emptyList(),
                useCaseConfigFactory,
            )
        assertThat(
                streamSharing
                    .mergeConfigs(
                        camera.cameraInfoInternal, /*extendedConfig*/
                        null, /*cameraDefaultConfig*/
                        null,
                    )
                    .targetFrameRate
            )
            .isEqualTo(expectedFrameRate)
    }

    @Test
    fun childConfigChanged_triggersPipelineReset() {
        // Arrange: Set up StreamSharing with a FakeUseCase child
        val initialConfig =
            FakeUseCaseConfig.Builder().setMirrorMode(MirrorMode.MIRROR_MODE_OFF).useCaseConfig
        val fakeUseCase = FakeUseCase(initialConfig)

        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(fakeUseCase),
                emptyList(),
                useCaseConfigFactory,
            )

        // Bind and activate
        streamSharing.bindToCamera(camera, null, null, defaultConfig)
        streamSharing.updateSuggestedStreamSpec(StreamSpec.builder(size).build(), null)
        fakeUseCase.notifyActiveForTesting()
        shadowOf(getMainLooper()).idle()

        val cameraEdge1 = streamSharing.cameraEdge
        assertThat(cameraEdge1).isNotNull()
        assertThat(streamSharing.virtualCameraAdapter.mChildrenActiveState[fakeUseCase]).isTrue()

        // Act: Change the child's configuration (mirror mode)
        fakeUseCase.mirrorMode = MirrorMode.MIRROR_MODE_ON
        fakeUseCase.notifyUpdatedForTesting()
        shadowOf(getMainLooper()).idle()

        // Assert: The pipeline should have been reset, meaning a new cameraEdge is created
        val cameraEdge2 = streamSharing.cameraEdge
        assertThat(cameraEdge2).isNotNull()
        assertThat(cameraEdge2).isNotEqualTo(cameraEdge1)
        assertThat(cameraEdge1!!.isClosed).isTrue()
    }

    @Config(minSdk = 33)
    @Test
    fun setMirrorModeOnPreview_updateConfigAndOutput() {
        // Arrange
        val preview = Preview.Builder().setMirrorMode(MirrorMode.MIRROR_MODE_OFF).build()
        preview.setSurfaceProvider(mainThreadExecutor()) { request ->
            val surfaceTexture = SurfaceTexture(0)
            val surface = Surface(surfaceTexture)
            request.provideSurface(surface, directExecutor()) {
                surface.release()
                surfaceTexture.release()
            }
        }
        streamSharing =
            StreamSharing(
                camera,
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview),
                emptyList(),
                useCaseConfigFactory,
            )
        streamSharing.bindToCamera(
            camera,
            null,
            null,
            streamSharing.getDefaultConfig(true, useCaseConfigFactory),
        )
        streamSharing.onBind()
        streamSharing.updateSuggestedStreamSpec(StreamSpec.builder(Size(1920, 1080)).build(), null)
        streamSharing.onSessionStart()
        shadowOf(getMainLooper()).idle()

        val initialEdge = streamSharing.virtualCameraAdapter.mChildrenEdges[preview]!!
        assertThat(initialEdge.isMirroring).isFalse()
        val initialSurface = VirtualCameraAdapter.getChildSurface(preview)
        assertThat(initialSurface).isNotNull()
        val initialCameraEdge = streamSharing.cameraEdge
        val initialSurfaceOutput = sharingProcessor.surfaceOutputs[PREVIEW]
        assertThat(initialSurfaceOutput).isNotNull()
        assertThat(isSurfaceOutputMirrored(initialSurfaceOutput!!)).isFalse()

        // Make child active so it doesn't early-out in onUseCaseReset
        streamSharing.virtualCameraAdapter.onUseCaseActive(preview)

        // Act: update child mirror mode and trigger reset
        preview.setMirrorMode(MirrorMode.MIRROR_MODE_ON)
        shadowOf(getMainLooper()).idle()

        // Assert: pipeline is reset, meaning cameraEdge (and child edge) is new
        val newCameraEdge = streamSharing.cameraEdge
        assertThat(newCameraEdge).isNotSameInstanceAs(initialCameraEdge)

        val newEdge = streamSharing.virtualCameraAdapter.mChildrenEdges[preview]!!
        assertThat(newEdge).isNotSameInstanceAs(initialEdge)
        assertThat(newEdge.isMirroring).isTrue()

        val newSurface = VirtualCameraAdapter.getChildSurface(preview)
        assertThat(newSurface).isNotSameInstanceAs(initialSurface)

        // And the actual SurfaceOutput has mirroring enabled.
        val newSurfaceOutput = sharingProcessor.surfaceOutputs[PREVIEW]!!
        assertThat(newSurfaceOutput).isNotSameInstanceAs(initialSurfaceOutput)
        assertThat(isSurfaceOutputMirrored(newSurfaceOutput)).isTrue()
    }

    private fun isSurfaceOutputMirrored(
        surfaceOutput: androidx.camera.core.SurfaceOutput
    ): Boolean {
        val glMatrix = FloatArray(16)
        val identity = FloatArray(16).apply { android.opengl.Matrix.setIdentityM(this, 0) }
        surfaceOutput.updateTransformMatrix(glMatrix, identity)
        val det = glMatrix[0] * glMatrix[5] - glMatrix[4] * glMatrix[1]
        return det < 0
    }

    // Simulate b/531986316
    @Test
    fun updateRotationWithActiveChildVideoCapture_doesNotCrash() {
        // Arrange
        val preview = Preview.Builder().build()
        val videoOutput =
            object : VideoOutput {
                override fun onSurfaceRequested(request: SurfaceRequest) {
                    request.willNotProvideSurface()
                }

                override fun getMediaSpec(): Observable<MediaSpec> {
                    return ConstantObservable.withValue(MediaSpec.builder().build())
                }

                override fun getVideoEncoderInfoFinder(): VideoEncoderInfo.Finder =
                    VideoEncoderInfo.Finder {
                        FakeVideoEncoderInfo()
                    }
            }
        val videoCapture =
            VideoCapture.Builder(videoOutput).setTargetRotation(Surface.ROTATION_0).build()
        streamSharing =
            StreamSharing(
                camera,
                secondaryCamera,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview, videoCapture),
                emptyList(),
                useCaseConfigFactory,
            )
        streamSharing.bindToCamera(camera, null, null, defaultConfig)

        // Initial resolution
        streamSharing.onSuggestedStreamSpecUpdated(StreamSpec.builder(size).build(), null)

        // Start session (calls onSessionStart on children, making them active)
        streamSharing.onSessionStart()
        shadowOf(getMainLooper()).idle()

        val adapter = streamSharing.virtualCameraAdapter
        val videoCaptureEdgeBefore = adapter.mChildrenEdges[videoCapture]!!
        assertThat(videoCaptureEdgeBefore.hasProvider()).isTrue()

        // Act: update videoCapture rotation and trigger session error listener
        videoCapture.targetRotation = Surface.ROTATION_90

        val sessionConfig = streamSharing.sessionConfig
        sessionConfig.errorListener!!.onError(
            sessionConfig,
            SessionConfig.SessionError.SESSION_ERROR_SURFACE_NEEDS_RESET,
        )
        shadowOf(getMainLooper()).idle()

        val videoCaptureEdgeAfter = adapter.mChildrenEdges[videoCapture]!!
        assertThat(videoCaptureEdgeAfter.hasProvider()).isTrue()

        // Verify old edge is correctly released/cleaned up
        assertThat(videoCaptureEdgeBefore).isNotEqualTo(videoCaptureEdgeAfter)
        assertThat(videoCaptureEdgeBefore.isClosed).isTrue()
    }

    @Test
    fun propagateChildrenConfigsToSessionConfig_propagatesChildrenDefaultTemplateOverSessionPreviewTemplate() {
        val resolution = Size(640, 480)
        val preview = Preview.Builder().build()
        val videoOutput: VideoOutput =
            object : VideoOutput {
                override fun onSurfaceRequested(request: SurfaceRequest) {
                    request.willNotProvideSurface()
                }

                override fun getMediaSpec(): Observable<MediaSpec> {
                    return ConstantObservable.withValue(MediaSpec.builder().build())
                }

                override fun getVideoEncoderInfoFinder(): VideoEncoderInfo.Finder =
                    VideoEncoderInfo.Finder {
                        FakeVideoEncoderInfo()
                    }
            }
        val videoCapture =
            VideoCapture.Builder(videoOutput).setTargetRotation(Surface.ROTATION_0).build()
        streamSharing =
            StreamSharing(
                camera,
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview, videoCapture),
                emptyList(),
                useCaseConfigFactory,
            )
        val templateOption =
            androidx.camera.core.impl.Config.Option.create<Int>(
                "camera2.captureRequest.templateType",
                Int::class.javaObjectType,
            )
        val cameraConfigWithPreviewTemplate =
            MutableOptionsBundle.from(streamSharing.getDefaultConfig(true, useCaseConfigFactory)!!)
                .apply {
                    insertOption(templateOption, CameraDevice.TEMPLATE_PREVIEW)
                    insertOption(
                        UseCaseConfig.OPTION_SESSION_CONFIG_UNPACKER,
                        androidx.camera.core.impl.SessionConfig.OptionUnpacker { _, _, b ->
                            b.setTemplateType(CameraDevice.TEMPLATE_PREVIEW)
                        },
                    )
                }
        streamSharing.bindToCamera(
            camera,
            null,
            null,
            streamSharing.getUseCaseConfigBuilder(cameraConfigWithPreviewTemplate).useCaseConfig,
        )
        streamSharing.updateSuggestedStreamSpec(StreamSpec.builder(resolution).build(), null)
        assertThat(streamSharing.sessionConfig.templateType).isEqualTo(CameraDevice.TEMPLATE_RECORD)
    }

    @Test
    fun setTargetRotationOnPreviewWithEffect_sendsRemainingRotationWithoutRecreating() =
        setTargetRotationOnPreview_sendsRemainingRotationWithoutRecreating(
            camera,
            withEffect = true,
        )

    @Test
    fun setTargetRotationOnPreviewWithoutEffect_sendsRemainingRotationWithoutRecreating() =
        setTargetRotationOnPreview_sendsRemainingRotationWithoutRecreating(
            camera,
            withEffect = false,
        )

    @Test
    fun setTargetRotationOnFrontPreviewWithEffect_sendsRemainingRotationWithoutRecreating() =
        setTargetRotationOnPreview_sendsRemainingRotationWithoutRecreating(
            frontCamera,
            withEffect = true,
        )

    @Test
    fun setTargetRotationOnFrontPreviewWithoutEffect_sendsRemainingRotationWithoutRecreating() =
        setTargetRotationOnPreview_sendsRemainingRotationWithoutRecreating(
            frontCamera,
            withEffect = false,
        )

    @Test
    fun setTargetRotationOnPreviewOnBackground_sendsRemainingRotationWithoutRecreating() =
        setTargetRotationOnPreview_sendsRemainingRotationWithoutRecreating(
            camera,
            withEffect = true,
            onBackgroundThread = true,
        )

    private fun setTargetRotationOnPreview_sendsRemainingRotationWithoutRecreating(
        parentCamera: FakeCamera,
        withEffect: Boolean,
        onBackgroundThread: Boolean = false,
    ) {
        // Arrange: an active Preview shares the stream with a VideoCapture.
        var transformationInfo: SurfaceRequest.TransformationInfo? = null
        val preview = Preview.Builder().setTargetRotation(Surface.ROTATION_0).build()
        preview.setSurfaceProvider(mainThreadExecutor()) { request ->
            request.setTransformationInfoListener(directExecutor()) { transformationInfo = it }
            provideTestSurface(request)
        }
        val videoCapture = createVideoCapture()
        streamSharing =
            createSingleCameraStreamSharing(
                parentCamera,
                setOf(preview, videoCapture),
                if (withEffect) listOf(effect) else emptyList(),
            )
        bindAndStartSession(parentCamera)
        val initialInfo = requireNotNull(transformationInfo)
        assertThat(initialInfo.rotationDegrees).isEqualTo(0)
        assertThat(initialInfo.targetRotation)
            .isEqualTo(
                if (withEffect) ImageOutputConfig.ROTATION_NOT_SPECIFIED else Surface.ROTATION_0
            )
        val adapter = streamSharing.virtualCameraAdapter
        val cameraEdgeBefore = streamSharing.cameraEdge
        val previewEdge = requireNotNull(adapter.mChildrenEdges[preview])
        val previewSurfaceBefore = VirtualCameraAdapter.getChildSurface(preview)
        val effectSurfaceRequestBefore = effectProcessor.surfaceRequest
        if (withEffect) {
            assertThat(effectSurfaceRequestBefore).isNotNull()
        } else {
            assertThat(effectSurfaceRequestBefore).isNull()
        }
        var isPreviewEdgeInvalidated = false
        previewEdge.addOnInvalidatedListener { isPreviewEdgeInvalidated = true }

        // Act.
        if (onBackgroundThread) {
            val handlerThread = HandlerThread("StreamSharingTest").apply { start() }
            try {
                val handler = Handler(handlerThread.looper)
                handler.post { preview.targetRotation = Surface.ROTATION_90 }
                shadowOf(handlerThread.looper).idle()
            } finally {
                handlerThread.quitSafely()
                handlerThread.join()
            }
        } else {
            preview.targetRotation = Surface.ROTATION_90
        }
        shadowOf(getMainLooper()).idle()

        // Assert: the pipeline and the Preview's Surface connection are kept.
        assertThat(streamSharing.cameraEdge).isSameInstanceAs(cameraEdgeBefore)
        assertThat(adapter.mChildrenEdges[preview]).isSameInstanceAs(previewEdge)
        assertThat(isPreviewEdgeInvalidated).isFalse()
        assertThat(VirtualCameraAdapter.getChildSurface(preview))
            .isSameInstanceAs(previewSurfaceBefore)
        assertThat(effectProcessor.surfaceRequest).isSameInstanceAs(effectSurfaceRequestBefore)
        // Assert: the consumer gets the remaining rotation, i.e. the display rotation change from
        // ROTATION_0 to ROTATION_90, regardless of the lens facing and the mirroring applied by
        // the sharing node. E.g. for the front camera (sensor 270), the VirtualCamera reports
        // 0 - 270 = 90, which is flipped to 270 because the shared stream is mirrored.
        val updatedInfo = requireNotNull(transformationInfo)
        assertThat(updatedInfo.targetRotation)
            .isEqualTo(
                if (withEffect) ImageOutputConfig.ROTATION_NOT_SPECIFIED else Surface.ROTATION_90
            )
        assertThat(updatedInfo.rotationDegrees).isEqualTo(270)
        assertThat(updatedInfo.hasCameraTransform()).isFalse()
        assertThat(updatedInfo.isMirroring).isFalse()
    }

    @Test
    fun setTargetRotationOnPreviewWithSubGroupEffect_clearsTargetRotation() {
        var transformationInfo: SurfaceRequest.TransformationInfo? = null
        val preview = Preview.Builder().setTargetRotation(Surface.ROTATION_0).build()
        preview.setSurfaceProvider(mainThreadExecutor()) { request ->
            request.setTransformationInfoListener(directExecutor()) { transformationInfo = it }
            provideTestSurface(request)
        }
        val imageCapture = ImageCapture.Builder().build()
        val videoCapture = createVideoCapture(::provideTestSurface)
        val previewImageEffect =
            object :
                CameraEffect(
                    PREVIEW or IMAGE_CAPTURE,
                    OUTPUT_OPTION_ONE_FOR_EACH_TARGET,
                    TRANSFORMATION_ARBITRARY,
                    mainThreadExecutor(),
                    effectProcessor,
                    {},
                ) {}
        streamSharing =
            StreamSharing(
                camera,
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview, imageCapture, videoCapture),
                listOf(previewImageEffect),
                useCaseConfigFactory,
            )
        bindAndStartSession(camera)

        assertThat(streamSharing.subSharingEffect).isEqualTo(previewImageEffect)
        assertThat(preview.hasUpstreamEffect).isTrue()
        assertThat(imageCapture.hasUpstreamEffect).isTrue()
        assertThat(videoCapture.hasUpstreamEffect).isFalse()
        assertThat(requireNotNull(transformationInfo).targetRotation)
            .isEqualTo(ImageOutputConfig.ROTATION_NOT_SPECIFIED)

        preview.targetRotation = Surface.ROTATION_90
        shadowOf(getMainLooper()).idle()

        val updatedInfo = requireNotNull(transformationInfo)
        assertThat(updatedInfo.targetRotation).isEqualTo(ImageOutputConfig.ROTATION_NOT_SPECIFIED)
        assertThat(updatedInfo.rotationDegrees).isEqualTo(270)
    }

    @Test
    fun clearEffectOnStreamSharing_restoresPreviewTargetRotation() {
        var transformationInfo: SurfaceRequest.TransformationInfo? = null
        val preview = Preview.Builder().setTargetRotation(Surface.ROTATION_90).build()
        preview.setSurfaceProvider(mainThreadExecutor()) { request ->
            request.setTransformationInfoListener(directExecutor()) { transformationInfo = it }
            provideTestSurface(request)
        }
        val videoCapture = createVideoCapture()
        streamSharing =
            createSingleCameraStreamSharing(camera, setOf(preview, videoCapture), listOf(effect))
        bindAndStartSession(camera)
        assertThat(preview.hasUpstreamEffect).isTrue()
        assertThat(requireNotNull(transformationInfo).targetRotation)
            .isEqualTo(ImageOutputConfig.ROTATION_NOT_SPECIFIED)

        streamSharing.effect = null
        streamSharing.updateSuggestedStreamSpec(StreamSpec.builder(size).build(), null)
        shadowOf(getMainLooper()).idle()

        assertThat(preview.hasUpstreamEffect).isFalse()
        assertThat(requireNotNull(transformationInfo).targetRotation).isEqualTo(Surface.ROTATION_90)
    }

    @Test
    fun unbindStreamSharing_resetsPreviewHasUpstreamEffectAndAllowsStandaloneReuse() {
        var transformationInfo: SurfaceRequest.TransformationInfo? = null
        val preview = Preview.Builder().setTargetRotation(Surface.ROTATION_90).build()
        preview.setSurfaceProvider(mainThreadExecutor()) { request ->
            request.setTransformationInfoListener(directExecutor()) { transformationInfo = it }
            provideTestSurface(request)
        }
        val videoCapture = createVideoCapture()
        streamSharing =
            createSingleCameraStreamSharing(camera, setOf(preview, videoCapture), listOf(effect))
        bindAndStartSession(camera)
        assertThat(preview.hasUpstreamEffect).isTrue()
        assertThat(requireNotNull(transformationInfo).targetRotation)
            .isEqualTo(ImageOutputConfig.ROTATION_NOT_SPECIFIED)

        streamSharing.onSessionStop()
        streamSharing.unbindFromCamera(camera)
        assertThat(preview.hasUpstreamEffect).isFalse()

        preview.bindToCamera(
            camera,
            null,
            null,
            preview.getDefaultConfig(true, useCaseConfigFactory),
        )
        preview.updateSuggestedStreamSpec(StreamSpec.builder(size).build(), null)
        preview.onSessionStart()
        shadowOf(getMainLooper()).idle()
        try {
            assertThat(requireNotNull(transformationInfo).targetRotation)
                .isEqualTo(Surface.ROTATION_90)
        } finally {
            preview.onSessionStop()
            preview.unbindFromCamera(camera)
        }
    }

    @Test
    fun setTargetRotationOnVideoCaptureWithEffect_keepsPipeline() {
        // Arrange.
        val preview = Preview.Builder().setTargetRotation(Surface.ROTATION_0).build()
        preview.setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
        val videoCapture = createVideoCapture()
        streamSharing =
            createSingleCameraStreamSharing(camera, setOf(preview, videoCapture), listOf(effect))
        bindAndStartSession(camera)
        assertThat(effectProcessor.surfaceRequest).isNotNull()
        val cameraEdgeBefore = streamSharing.cameraEdge
        val videoEdgeBefore =
            requireNotNull(streamSharing.virtualCameraAdapter.mChildrenEdges[videoCapture])

        // Act: VideoCapture rotates, and then it is updated, e.g. when a recording starts.
        videoCapture.targetRotation = Surface.ROTATION_90
        streamSharing.virtualCameraAdapter.onUseCaseUpdated(videoCapture)
        shadowOf(getMainLooper()).idle()

        // Assert: VideoCapture applies its rotation via metadata, so the pipeline is kept.
        assertThat(streamSharing.cameraEdge).isSameInstanceAs(cameraEdgeBefore)
        assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[videoCapture])
            .isSameInstanceAs(videoEdgeBefore)
    }

    @Test
    fun invalidatePreviewSurfaceRequestWithEffect_previewReconnects() =
        invalidatePreviewSurfaceRequest_previewReconnects(withEffect = true)

    @Test
    fun invalidatePreviewSurfaceRequestWithoutEffect_previewReconnects() =
        invalidatePreviewSurfaceRequest_previewReconnects(withEffect = false)

    private fun invalidatePreviewSurfaceRequest_previewReconnects(withEffect: Boolean) {
        // Arrange: an active Preview shares the stream with a VideoCapture.
        val surfaceRequests = mutableListOf<SurfaceRequest>()
        val preview = Preview.Builder().build()
        preview.setSurfaceProvider(mainThreadExecutor()) { request ->
            surfaceRequests.add(request)
            provideTestSurface(request)
        }
        streamSharing =
            createSingleCameraStreamSharing(
                camera,
                setOf(preview, createVideoCapture()),
                if (withEffect) listOf(effect) else emptyList(),
            )
        bindAndStartSession(camera)
        assertThat(effectProcessor.surfaceRequest != null).isEqualTo(withEffect)
        assertThat(surfaceRequests).hasSize(1)

        // Act: the SurfaceProvider invalidates the SurfaceRequest, e.g. when its Surface is
        // destroyed, while the previous Surface is still in use by the sharing node.
        surfaceRequests[0].invalidate()
        shadowOf(getMainLooper()).idle()

        // Assert: the Preview requests a new Surface, which is connected to the sharing node.
        assertThat(surfaceRequests).hasSize(2)
        val previewEdge = requireNotNull(streamSharing.virtualCameraAdapter.mChildrenEdges[preview])
        assertThat(previewEdge.hasProvider()).isTrue()
        assertThat(VirtualCameraAdapter.getChildSurface(preview))
            .isSameInstanceAs(surfaceRequests[1].deferrableSurface)
    }

    @Test
    fun setSameTargetRotationOnPreview_doesNotUpdateTransformationInfo() {
        // Arrange.
        var transformationInfoCount = 0
        val preview = Preview.Builder().setTargetRotation(Surface.ROTATION_0).build()
        preview.setSurfaceProvider(mainThreadExecutor()) { request ->
            request.setTransformationInfoListener(directExecutor()) { transformationInfoCount++ }
            provideTestSurface(request)
        }
        streamSharing =
            createSingleCameraStreamSharing(
                camera,
                setOf(preview, createVideoCapture()),
                listOf(effect),
            )
        bindAndStartSession(camera)
        assertThat(effectProcessor.surfaceRequest).isNotNull()
        val cameraEdgeBefore = streamSharing.cameraEdge
        val countBefore = transformationInfoCount

        // Act.
        preview.targetRotation = Surface.ROTATION_0
        shadowOf(getMainLooper()).idle()

        // Assert.
        assertThat(streamSharing.cameraEdge).isSameInstanceAs(cameraEdgeBefore)
        assertThat(transformationInfoCount).isEqualTo(countBefore)
    }

    @Test
    fun previewOnlyEffectWithVideoCaptureChild_effectRunsOnlyOnPreview() {
        // Arrange: a Preview child and an active VideoCapture child share a single StreamSharing
        // parent while a PREVIEW-only effect is resolved using CameraUseCaseAdapter rules.
        val previewEffect = FakeSurfaceEffect(PREVIEW, effectProcessor)
        val preview = Preview.Builder().build()
        preview.setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
        val videoCapture = createVideoCapture(::provideTestSurface)
        val children = setOf(preview, videoCapture)
        streamSharing =
            StreamSharing(
                camera,
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                children,
                listOf(previewEffect),
                useCaseConfigFactory,
            )
        val resolvedEffects =
            androidx.camera.core.internal.CameraUseCaseAdapter.resolveEffects(
                listOf(previewEffect),
                listOf(streamSharing),
                children,
            )
        streamSharing.effect = resolvedEffects[streamSharing]
        preview.effect = resolvedEffects[preview]
        videoCapture.effect = resolvedEffects[videoCapture]

        // Act.
        bindAndStartSession(camera)

        // Assert: StreamSharing declines the PREVIEW-only effect and copies frames to both
        // children, while effectProcessor runs only on Preview and never gets VIDEO_CAPTURE output.
        assertThat(streamSharing.effect).isNull()
        assertThat(streamSharing.subSharingEffect).isNull()
        assertThat(preview.effect).isEqualTo(previewEffect)
        assertThat(videoCapture.effect).isNull()
        assertThat(sharingProcessor.surfaceRequest).isNotNull()
        assertThat(sharingProcessor.surfaceOutputs.keys).containsExactly(PREVIEW, VIDEO_CAPTURE)
        assertThat(effectProcessor.surfaceRequest).isNotNull()
        assertThat(effectProcessor.surfaceOutputs.keys).containsExactly(PREVIEW)
        assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[preview]?.hasProvider())
            .isTrue()
        assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[videoCapture]?.hasProvider())
            .isTrue()
    }

    @Test
    fun subSharingEffect_oneForEachTarget_runsOnMatchedChildrenOnly() {
        val previewEffect =
            object :
                CameraEffect(
                    PREVIEW,
                    OUTPUT_OPTION_ONE_FOR_EACH_TARGET,
                    TRANSFORMATION_ARBITRARY,
                    mainThreadExecutor(),
                    effectProcessor,
                    {},
                ) {}
        val preview1 =
            Preview.Builder().build().apply {
                setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
            }
        val preview2 =
            Preview.Builder().build().apply {
                setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
            }
        val videoCapture = createVideoCapture(::provideTestSurface)
        streamSharing =
            StreamSharing(
                camera,
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview1, preview2, videoCapture),
                listOf(previewEffect),
                useCaseConfigFactory,
            )

        bindAndStartSession(camera)

        // Stage 1 copies VIDEO_CAPTURE + sub-group input; Stage 2 runs effectProcessor for both
        // Previews.
        assertThat(streamSharing.effect).isNull()
        assertThat(streamSharing.subSharingEffect).isEqualTo(previewEffect)
        assertThat(streamSharing.subSharingEffectNode).isNull()
        assertThat(
                (streamSharing.subSharingNode!!.surfaceProcessor as SurfaceProcessorWithExecutor)
                    .processor
            )
            .isEqualTo(effectProcessor)
        assertThat(sharingProcessor.surfaceRequest).isNotNull()
        assertThat(sharingProcessor.surfaceOutputs.keys).containsExactly(VIDEO_CAPTURE, PREVIEW)
        assertThat(effectProcessor.surfaceRequest).isNotNull()
        assertThat(effectProcessor.surfaceOutputs.keys).containsExactly(PREVIEW)
        assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[preview1]?.hasProvider())
            .isTrue()
        assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[preview2]?.hasProvider())
            .isTrue()
        assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[videoCapture]?.hasProvider())
            .isTrue()
    }

    @Test
    fun subSharingEffect_oneForAllTargets_createsSubEffectAndCopyNodes() {
        val stage1Processor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        val stage2Processor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        val copyProcessors = ArrayDeque(listOf(stage1Processor, stage2Processor))
        DefaultSurfaceProcessor.Factory.setSupplier { copyProcessors.removeFirst() }
        try {
            val previewEffect = FakeSurfaceEffect(PREVIEW, effectProcessor)
            val preview1 =
                Preview.Builder().build().apply {
                    setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
                }
            val preview2 =
                Preview.Builder().build().apply {
                    setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
                }
            val videoCapture = createVideoCapture(::provideTestSurface)
            streamSharing =
                StreamSharing(
                    camera,
                    null,
                    CompositionSettings.DEFAULT,
                    CompositionSettings.DEFAULT,
                    setOf(preview1, preview2, videoCapture),
                    listOf(previewEffect),
                    useCaseConfigFactory,
                )

            bindAndStartSession(camera)

            assertThat(copyProcessors).isEmpty()
            assertThat(stage1Processor.surfaceRequest).isNotNull()
            assertThat(stage1Processor.surfaceOutputs.keys).containsExactly(VIDEO_CAPTURE, PREVIEW)
            assertThat(effectProcessor.surfaceRequest).isNotNull()
            assertThat(effectProcessor.surfaceOutputs.keys).containsExactly(PREVIEW)
            assertThat(stage2Processor.surfaceRequest).isNotNull()
            assertThat(stage2Processor.surfaceOutputs.keys).containsExactly(PREVIEW)
            assertThat(streamSharing.subSharingEffectNode).isNotNull()
            assertThat(streamSharing.subSharingEffectEdge).isNotNull()
        } finally {
            DefaultSurfaceProcessor.Factory.setSupplier { sharingProcessor }
            stage1Processor.cleanUp()
            stage2Processor.cleanUp()
        }
    }

    @Test
    fun subSharingEffect_transformationCameraAndSurfaceRotation_frontCamera_doesNotDoubleMirror() {
        val stage1Processor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        val stage2Processor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        val copyProcessors = ArrayDeque(listOf(stage1Processor, stage2Processor))
        DefaultSurfaceProcessor.Factory.setSupplier { copyProcessors.removeFirst() }
        try {
            val previewEffect =
                object :
                    CameraEffect(
                        PREVIEW,
                        TRANSFORMATION_CAMERA_AND_SURFACE_ROTATION,
                        mainThreadExecutor(),
                        effectProcessor,
                        {},
                    ) {}
            val preview1 =
                Preview.Builder().build().apply {
                    setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
                }
            val preview2 =
                Preview.Builder().build().apply {
                    setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
                }
            val videoCapture = createVideoCapture(::provideTestSurface)
            streamSharing =
                StreamSharing(
                    frontCamera,
                    null,
                    CompositionSettings.DEFAULT,
                    CompositionSettings.DEFAULT,
                    setOf(preview1, preview2, videoCapture),
                    listOf(previewEffect),
                    useCaseConfigFactory,
                )
            streamSharing.setViewPortCropRect(cropRect)

            bindAndStartSession(frontCamera)

            // mSubSharingInputEdge already lost camera transform in Stage 1, so Stage 2 applies
            // rotation without requesting front-camera mirroring at mSubSharingEffectNode.
            assertThat(streamSharing.subSharingInputEdge!!.hasCameraTransform()).isFalse()
            assertThat(streamSharing.subSharingEffectEdge!!.rotationDegrees).isEqualTo(0)
            assertThat(streamSharing.subSharingEffectEdge!!.cropRect)
                .isEqualTo(Rect(100, 50, 500, 650))
            assertThat(streamSharing.subSharingEffectEdge!!.isMirroring)
                .isEqualTo(streamSharing.subSharingInputEdge!!.isMirroring)
            assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[preview1]?.hasProvider())
                .isTrue()
            assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[preview2]?.hasProvider())
                .isTrue()
        } finally {
            DefaultSurfaceProcessor.Factory.setSupplier { sharingProcessor }
            stage1Processor.cleanUp()
            stage2Processor.cleanUp()
        }
    }

    @Test
    fun subSharingEffect_transformationPassthrough_skipsSubEffectNode() {
        val stage1Processor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        val stage2Processor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        val copyProcessors = ArrayDeque(listOf(stage1Processor, stage2Processor))
        DefaultSurfaceProcessor.Factory.setSupplier { copyProcessors.removeFirst() }
        try {
            val passthroughEffect =
                FakeSurfaceEffect(
                    PREVIEW,
                    TRANSFORMATION_PASSTHROUGH,
                    effectProcessor,
                )
            val preview1 =
                Preview.Builder().build().apply {
                    setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
                }
            val preview2 =
                Preview.Builder().build().apply {
                    setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
                }
            val videoCapture = createVideoCapture(::provideTestSurface)
            streamSharing =
                StreamSharing(
                    camera,
                    null,
                    CompositionSettings.DEFAULT,
                    CompositionSettings.DEFAULT,
                    setOf(preview1, preview2, videoCapture),
                    listOf(passthroughEffect),
                    useCaseConfigFactory,
                )

            bindAndStartSession(camera)

            assertThat(streamSharing.subSharingEffectNode).isNull()
            assertThat(streamSharing.subSharingEffectEdge).isNull()
            assertThat(streamSharing.subSharingInputEdge).isNotNull()
            assertThat(effectProcessor.surfaceRequest).isNull()
            assertThat(stage2Processor.surfaceRequest).isNotNull()
            assertThat(preview1.hasUpstreamEffect).isFalse()
            assertThat(preview2.hasUpstreamEffect).isFalse()
            assertThat(videoCapture.hasUpstreamEffect).isFalse()
        } finally {
            DefaultSurfaceProcessor.Factory.setSupplier { sharingProcessor }
            stage1Processor.cleanUp()
            stage2Processor.cleanUp()
        }
    }

    @Test
    fun subSharingEffect_frontAndBackCameraWithViewPort_preservesTransformAndCropRect() {
        for (testCamera in listOf(camera, frontCamera)) {
            val localSharingProcessor = FakeSurfaceProcessorInternal(mainThreadExecutor())
            val localEffectProcessor = FakeSurfaceProcessorInternal(mainThreadExecutor())
            DefaultSurfaceProcessor.Factory.setSupplier { localSharingProcessor }
            try {
                val previewEffect =
                    object :
                        CameraEffect(
                            PREVIEW,
                            OUTPUT_OPTION_ONE_FOR_EACH_TARGET,
                            TRANSFORMATION_ARBITRARY,
                            mainThreadExecutor(),
                            localEffectProcessor,
                            {},
                        ) {}
                val preview1 =
                    Preview.Builder().build().apply {
                        setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
                    }
                val preview2 =
                    Preview.Builder().build().apply {
                        setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
                    }
                val videoCapture = createVideoCapture(::provideTestSurface)
                streamSharing =
                    StreamSharing(
                        testCamera,
                        null,
                        CompositionSettings.DEFAULT,
                        CompositionSettings.DEFAULT,
                        setOf(preview1, preview2, videoCapture),
                        listOf(previewEffect),
                        useCaseConfigFactory,
                    )
                streamSharing.setViewPortCropRect(cropRect)

                bindAndStartSession(testCamera)

                val expectedChildCropRect =
                    if (testCamera == frontCamera) {
                        Rect(0, 0, cropRect.height(), cropRect.width())
                    } else {
                        Rect(0, 0, cropRect.width(), cropRect.height())
                    }
                assertThat(streamSharing.subSharingInputEdge!!.cropRect).isEqualTo(cropRect)
                assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[preview1]!!.cropRect)
                    .isEqualTo(expectedChildCropRect)
                assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[preview2]!!.cropRect)
                    .isEqualTo(expectedChildCropRect)
                assertThat(
                        streamSharing.virtualCameraAdapter.mChildrenEdges[videoCapture]!!.cropRect
                    )
                    .isEqualTo(expectedChildCropRect)
                assertThat(
                        streamSharing.virtualCameraAdapter.mChildrenEdges[preview1]?.hasProvider()
                    )
                    .isTrue()
                assertThat(
                        streamSharing.virtualCameraAdapter.mChildrenEdges[preview2]?.hasProvider()
                    )
                    .isTrue()
                assertThat(
                        streamSharing.virtualCameraAdapter.mChildrenEdges[videoCapture]
                            ?.hasProvider()
                    )
                    .isTrue()

                streamSharing.onSessionStop()
                streamSharing.unbindFromCamera(testCamera)
            } finally {
                DefaultSurfaceProcessor.Factory.setSupplier { sharingProcessor }
                localSharingProcessor.cleanUp()
                localEffectProcessor.cleanUp()
            }
        }
    }

    @Test
    fun subSharingEffect_dynamicRotationUpdate_propagatesAcrossStages() {
        val previewEffect =
            object :
                CameraEffect(
                    PREVIEW,
                    OUTPUT_OPTION_ONE_FOR_EACH_TARGET,
                    TRANSFORMATION_ARBITRARY,
                    mainThreadExecutor(),
                    effectProcessor,
                    {},
                ) {}
        val preview1 =
            Preview.Builder().build().apply {
                setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
            }
        val preview2 =
            Preview.Builder().build().apply {
                setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
            }
        val videoCapture = createVideoCapture(::provideTestSurface)
        streamSharing =
            StreamSharing(
                frontCamera,
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview1, preview2, videoCapture),
                listOf(previewEffect),
                useCaseConfigFactory,
            )

        bindAndStartSession(frontCamera)
        val initialRotation =
            streamSharing.virtualCameraAdapter.mChildrenEdges[preview1]!!.rotationDegrees
        assertThat(initialRotation).isEqualTo(0)

        streamSharing.cameraEdge!!.updateTransformation(90, Surface.ROTATION_90)
        shadowOf(getMainLooper()).idle()

        val updatedRotation =
            streamSharing.virtualCameraAdapter.mChildrenEdges[preview1]!!.rotationDegrees
        assertThat(updatedRotation).isEqualTo(180)
        assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[preview2]!!.rotationDegrees)
            .isEqualTo(updatedRotation)
    }

    @Test
    fun subSharingEffect_sessionConfigError_rebuildsBothStagesAndReconnectsChildren() {
        val previewEffect =
            object :
                CameraEffect(
                    PREVIEW,
                    OUTPUT_OPTION_ONE_FOR_EACH_TARGET,
                    TRANSFORMATION_ARBITRARY,
                    mainThreadExecutor(),
                    effectProcessor,
                    {},
                ) {}
        val preview1 =
            Preview.Builder().build().apply {
                setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
            }
        val preview2 =
            Preview.Builder().build().apply {
                setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
            }
        val videoCapture = createVideoCapture(::provideTestSurface)
        streamSharing =
            StreamSharing(
                camera,
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview1, preview2, videoCapture),
                listOf(previewEffect),
                useCaseConfigFactory,
            )

        bindAndStartSession(camera)
        val initialSubInputEdge = streamSharing.subSharingInputEdge
        val initialSubNode = streamSharing.subSharingNode

        streamSharing.sessionConfig.errorListener!!.onError(
            streamSharing.sessionConfig,
            SessionConfig.SessionError.SESSION_ERROR_SURFACE_NEEDS_RESET,
        )
        shadowOf(getMainLooper()).idle()

        assertThat(streamSharing.subSharingInputEdge).isNotSameInstanceAs(initialSubInputEdge)
        assertThat(streamSharing.subSharingNode).isNotSameInstanceAs(initialSubNode)
        assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[preview1]?.hasProvider())
            .isTrue()
        assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[preview2]?.hasProvider())
            .isTrue()
        assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[videoCapture]?.hasProvider())
            .isTrue()
    }

    @Test
    fun subSharingEffect_resolutionValidatorExceedsCameraEdge_downscalesToLargestMatchingSize() {
        val uhdCameraInfo =
            FakeCameraInfoInternal().apply {
                setSupportedResolutions(
                    INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                    listOf(Size(3840, 2160), Size(2560, 1440), Size(1920, 1080)),
                )
            }
        val uhdCamera = FakeCamera(null, uhdCameraInfo)
        val previewEffect =
            object :
                CameraEffect(
                    PREVIEW,
                    OUTPUT_OPTION_ONE_FOR_EACH_TARGET,
                    TRANSFORMATION_ARBITRARY,
                    mainThreadExecutor(),
                    effectProcessor,
                    {},
                ) {
                override fun getResolutionValidator() =
                    Predicate<Size> { s ->
                        s.width <= 2560 &&
                            s.height <= 1920 &&
                            s.width.toLong() * s.height <= 4915200L
                    }
            }
        val preview1 =
            Preview.Builder().build().apply {
                setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
            }
        val preview2 =
            Preview.Builder().build().apply {
                setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
            }
        val videoCapture = createVideoCapture(::provideTestSurface)
        streamSharing =
            StreamSharing(
                uhdCamera,
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview1, preview2, videoCapture),
                listOf(previewEffect),
                useCaseConfigFactory,
            )
        streamSharing.setViewPortCropRect(Rect(480, 0, 3360, 2160))

        streamSharing.bindToCamera(uhdCamera, null, null, defaultConfig)
        streamSharing.updateSuggestedStreamSpec(
            StreamSpec.builder(Size(3840, 2160)).build(),
            null,
        )
        streamSharing.onSessionStart()
        shadowOf(getMainLooper()).idle()

        assertThat(sharingProcessor.surfaceRequest!!.resolution).isEqualTo(Size(3840, 2160))
        assertThat(effectProcessor.surfaceRequest!!.resolution).isEqualTo(Size(2560, 1440))
        assertThat(streamSharing.subSharingInputEdge!!.cropRect).isEqualTo(Rect(320, 0, 2240, 1440))
    }

    @Test
    fun subSharingEffect_resolutionValidatorWithinCameraEdge_keepsOriginalSize() {
        val previewEffect =
            object :
                CameraEffect(
                    PREVIEW,
                    OUTPUT_OPTION_ONE_FOR_EACH_TARGET,
                    TRANSFORMATION_ARBITRARY,
                    mainThreadExecutor(),
                    effectProcessor,
                    {},
                ) {
                override fun getResolutionValidator() =
                    Predicate<Size> { s ->
                        s.width <= 1920 && s.height <= 1080
                    }
            }
        val preview1 =
            Preview.Builder().build().apply {
                setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
            }
        val preview2 =
            Preview.Builder().build().apply {
                setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
            }
        val videoCapture = createVideoCapture(::provideTestSurface)
        streamSharing =
            StreamSharing(
                camera,
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview1, preview2, videoCapture),
                listOf(previewEffect),
                useCaseConfigFactory,
            )

        bindAndStartSession(camera)

        assertThat(effectProcessor.surfaceRequest!!.resolution).isEqualTo(size)
    }

    @Test
    fun subSharingEffect_resolutionValidatorNoMatchingSupportedSize_fallsBackToInputSize() {
        val noSmallSizeInfo =
            FakeCameraInfoInternal().apply {
                setSupportedResolutions(
                    INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                    listOf(Size(3840, 2160)),
                )
            }
        val noSmallSizeCamera = FakeCamera(null, noSmallSizeInfo)
        val previewEffect =
            object :
                CameraEffect(
                    PREVIEW,
                    OUTPUT_OPTION_ONE_FOR_EACH_TARGET,
                    TRANSFORMATION_ARBITRARY,
                    mainThreadExecutor(),
                    effectProcessor,
                    {},
                ) {
                override fun getResolutionValidator() = Predicate<Size> { s -> s.width <= 1280 }
            }
        val preview1 =
            Preview.Builder().build().apply {
                setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
            }
        val preview2 =
            Preview.Builder().build().apply {
                setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
            }
        val videoCapture = createVideoCapture(::provideTestSurface)
        streamSharing =
            StreamSharing(
                noSmallSizeCamera,
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview1, preview2, videoCapture),
                listOf(previewEffect),
                useCaseConfigFactory,
            )

        streamSharing.bindToCamera(noSmallSizeCamera, null, null, defaultConfig)
        streamSharing.updateSuggestedStreamSpec(
            StreamSpec.builder(Size(3840, 2160)).build(),
            null,
        )
        streamSharing.onSessionStart()
        shadowOf(getMainLooper()).idle()

        assertThat(effectProcessor.surfaceRequest!!.resolution).isEqualTo(Size(3840, 2160))
    }

    @Test
    fun subSharingEffect_resolutionValidatorWithExplicitChildPreference_keepsInputResolution() {
        val uhdCameraInfo =
            FakeCameraInfoInternal().apply {
                setSupportedResolutions(
                    INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                    listOf(Size(3840, 2160), Size(2560, 1440), Size(1920, 1080)),
                )
            }
        val uhdCamera = FakeCamera(null, uhdCameraInfo)
        val previewEffect =
            object :
                CameraEffect(
                    PREVIEW,
                    OUTPUT_OPTION_ONE_FOR_EACH_TARGET,
                    TRANSFORMATION_ARBITRARY,
                    mainThreadExecutor(),
                    effectProcessor,
                    {},
                ) {
                override fun getResolutionValidator() =
                    Predicate<Size> { s ->
                        s.width <= 2560 &&
                            s.height <= 1920 &&
                            s.width.toLong() * s.height <= 4915200L
                    }
            }
        val filterSelector =
            ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                .setResolutionFilter(ResolutionFilter { _, _ -> listOf(Size(3840, 2160)) })
                .build()
        val strictStrategySelector =
            ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(
                    ResolutionStrategy(Size(3840, 2160), ResolutionStrategy.FALLBACK_RULE_NONE)
                )
                .build()

        for (selector in listOf(filterSelector, strictStrategySelector)) {
            val localEffectProcessor = FakeSurfaceProcessorInternal(mainThreadExecutor())
            val localCopyProcessor = FakeSurfaceProcessorInternal(mainThreadExecutor())
            DefaultSurfaceProcessor.Factory.setSupplier { localCopyProcessor }
            try {
                val localEffect =
                    object :
                        CameraEffect(
                            PREVIEW,
                            OUTPUT_OPTION_ONE_FOR_EACH_TARGET,
                            TRANSFORMATION_ARBITRARY,
                            mainThreadExecutor(),
                            localEffectProcessor,
                            {},
                        ) {
                        override fun getResolutionValidator() = previewEffect.resolutionValidator
                    }
                val preview1 =
                    Preview.Builder().setResolutionSelector(selector).build().apply {
                        setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
                    }
                val preview2 =
                    Preview.Builder().build().apply {
                        setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
                    }
                val videoCapture = createVideoCapture(::provideTestSurface)
                streamSharing =
                    StreamSharing(
                        uhdCamera,
                        null,
                        CompositionSettings.DEFAULT,
                        CompositionSettings.DEFAULT,
                        setOf(preview1, preview2, videoCapture),
                        listOf(localEffect),
                        useCaseConfigFactory,
                    )

                streamSharing.bindToCamera(uhdCamera, null, null, defaultConfig)
                streamSharing.updateSuggestedStreamSpec(
                    StreamSpec.builder(Size(3840, 2160)).build(),
                    null,
                )
                streamSharing.onSessionStart()
                shadowOf(getMainLooper()).idle()

                assertThat(localEffectProcessor.surfaceRequest!!.resolution)
                    .isEqualTo(Size(3840, 2160))
                assertThat(streamSharing.subSharingInputEdge!!.streamSpec.resolution)
                    .isEqualTo(Size(3840, 2160))

                streamSharing.onSessionStop()
                streamSharing.unbindFromCamera(uhdCamera)
            } finally {
                DefaultSurfaceProcessor.Factory.setSupplier { sharingProcessor }
                localCopyProcessor.cleanUp()
                localEffectProcessor.cleanUp()
            }
        }
    }

    @Test
    fun subSharingEffect_previewOnlyWithImageCapture_snapshotRoutesToStage1() {
        val previewEffect =
            object :
                CameraEffect(
                    PREVIEW,
                    OUTPUT_OPTION_ONE_FOR_EACH_TARGET,
                    TRANSFORMATION_ARBITRARY,
                    mainThreadExecutor(),
                    effectProcessor,
                    {},
                ) {}
        val preview1 =
            Preview.Builder().build().apply {
                setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
            }
        val preview2 =
            Preview.Builder().build().apply {
                setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
            }
        val imageCapture =
            ImageCapture.Builder().setCaptureMode(CAPTURE_MODE_MINIMIZE_LATENCY).build()
        val videoCapture = createVideoCapture(::provideTestSurface)
        streamSharing =
            StreamSharing(
                camera,
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview1, preview2, imageCapture, videoCapture),
                listOf(previewEffect),
                useCaseConfigFactory,
            )

        bindAndStartSession(camera)
        imageCapture.targetRotation = Surface.ROTATION_0
        imageCapture.takePicture(
            directExecutor(),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    image.close()
                }
            },
        )
        shadowOf(getMainLooper()).idle()

        assertThat(sharingProcessor.jpegQuality).isEqualTo(95)
        assertThat(effectProcessor.jpegQuality).isEqualTo(0)
    }

    @Test
    fun subSharingEffect_dualCamera_oneForEachAndOneForAll_runsOnMatchedChildrenOnly() {
        for (outputOption in
            listOf(
                OUTPUT_OPTION_ONE_FOR_EACH_TARGET,
                CameraEffect.OUTPUT_OPTION_ONE_FOR_ALL_TARGETS,
            )) {
            val dualProcessor = FakeSurfaceProcessorInternal(mainThreadExecutor())
            val localCopyProcessor = FakeSurfaceProcessorInternal(mainThreadExecutor())
            val localEffectProcessor = FakeSurfaceProcessorInternal(mainThreadExecutor())
            DefaultSurfaceProcessor.Factory.setSupplier { localCopyProcessor }
            try {
                withFakeDualProcessor(dualProcessor) {
                    val previewEffect =
                        object :
                            CameraEffect(
                                PREVIEW,
                                outputOption,
                                TRANSFORMATION_ARBITRARY,
                                mainThreadExecutor(),
                                localEffectProcessor,
                                {},
                            ) {}
                    val preview1 =
                        Preview.Builder().build().apply {
                            setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
                        }
                    val preview2 =
                        Preview.Builder().build().apply {
                            setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
                        }
                    val videoCapture = createVideoCapture(::provideTestSurface)
                    streamSharing =
                        StreamSharing(
                            camera,
                            secondaryCamera,
                            CompositionSettings.DEFAULT,
                            CompositionSettings.DEFAULT,
                            setOf(preview1, preview2, videoCapture),
                            listOf(previewEffect),
                            useCaseConfigFactory,
                        )

                    streamSharing.bindToCamera(camera, secondaryCamera, null, defaultConfig)
                    streamSharing.updateSuggestedStreamSpec(
                        StreamSpec.builder(size).build(),
                        StreamSpec.builder(size).build(),
                    )
                    streamSharing.onSessionStart()
                    shadowOf(getMainLooper()).idle()

                    assertThat(dualProcessor.surfaceRequest).isNotNull()
                    assertThat(dualProcessor.surfaceOutputs.keys)
                        .containsExactly(VIDEO_CAPTURE, PREVIEW)
                    assertThat(localEffectProcessor.surfaceRequest).isNotNull()
                    assertThat(localEffectProcessor.surfaceOutputs.keys).containsExactly(PREVIEW)
                    assertThat(preview1.hasUpstreamEffect).isTrue()
                    assertThat(preview2.hasUpstreamEffect).isTrue()
                    assertThat(videoCapture.hasUpstreamEffect).isFalse()
                    if (outputOption == CameraEffect.OUTPUT_OPTION_ONE_FOR_ALL_TARGETS) {
                        assertThat(localCopyProcessor.surfaceRequest).isNotNull()
                        assertThat(localCopyProcessor.surfaceOutputs.keys).containsExactly(PREVIEW)
                    } else {
                        assertThat(localCopyProcessor.surfaceRequest).isNull()
                    }
                }
            } finally {
                if (streamSharing.isInSession) {
                    streamSharing.onSessionStop()
                }
                if (streamSharing.camera != null) {
                    streamSharing.unbindFromCamera(camera)
                }
                if (streamSharing.secondaryCamera != null) {
                    streamSharing.unbindFromCamera(secondaryCamera)
                }
                DefaultSurfaceProcessor.Factory.setSupplier { sharingProcessor }
                dualProcessor.cleanUp()
                localCopyProcessor.cleanUp()
                localEffectProcessor.cleanUp()
            }
        }
    }

    @Test
    fun dualCameraTopLevelEffect_cameraAndSurfaceRotation_frontCameraDoesNotDoubleMirror() {
        val dualProcessor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        val localCopyProcessor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        DefaultSurfaceProcessor.Factory.setSupplier { localCopyProcessor }
        try {
            withFakeDualProcessor(dualProcessor) {
                val topEffect =
                    object :
                        CameraEffect(
                            PREVIEW or VIDEO_CAPTURE,
                            TRANSFORMATION_CAMERA_AND_SURFACE_ROTATION,
                            mainThreadExecutor(),
                            effectProcessor,
                            {},
                        ) {}
                val preview =
                    Preview.Builder().build().apply {
                        setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
                    }
                val videoCapture = createVideoCapture(::provideTestSurface)
                streamSharing =
                    StreamSharing(
                            frontCamera,
                            secondaryCamera,
                            CompositionSettings.DEFAULT,
                            CompositionSettings.DEFAULT,
                            setOf(preview, videoCapture),
                            listOf(topEffect),
                            useCaseConfigFactory,
                        )
                        .apply { effect = topEffect }

                streamSharing.bindToCamera(frontCamera, secondaryCamera, null, defaultConfig)
                streamSharing.updateSuggestedStreamSpec(
                    StreamSpec.builder(size).build(),
                    StreamSpec.builder(size).build(),
                )
                streamSharing.onSessionStart()
                shadowOf(getMainLooper()).idle()

                // Stage 1 dual composition already mirrors for Preview and strips camera transform
                // (hasCameraTransform = false), so mDualProcessedEdge.isMirroring is false and the
                // top-level effect node must not apply front-camera mirroring again.
                assertThat(effectProcessor.surfaceRequest).isNotNull()
                assertThat(localCopyProcessor.surfaceRequest).isNotNull()
                assertThat(preview.hasUpstreamEffect).isTrue()
                assertThat(videoCapture.hasUpstreamEffect).isTrue()
                assertThat(streamSharing.virtualCameraAdapter.mChildrenEdges[preview]!!.isMirroring)
                    .isFalse()
            }
        } finally {
            if (streamSharing.isInSession) {
                streamSharing.onSessionStop()
            }
            if (streamSharing.camera != null) {
                streamSharing.unbindFromCamera(frontCamera)
            }
            if (streamSharing.secondaryCamera != null) {
                streamSharing.unbindFromCamera(secondaryCamera)
            }
            DefaultSurfaceProcessor.Factory.setSupplier { sharingProcessor }
            dualProcessor.cleanUp()
            localCopyProcessor.cleanUp()
        }
    }

    @Test
    fun dualCameraWithoutEffect_keepsPreviewTargetRotation() {
        val dualProcessor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        try {
            withFakeDualProcessor(dualProcessor) {
                var transformationInfo: SurfaceRequest.TransformationInfo? = null
                val preview =
                    Preview.Builder().setTargetRotation(Surface.ROTATION_90).build().apply {
                        setSurfaceProvider(mainThreadExecutor()) { request ->
                            request.setTransformationInfoListener(directExecutor()) {
                                transformationInfo = it
                            }
                            provideTestSurface(request)
                        }
                    }
                val videoCapture = createVideoCapture(::provideTestSurface)
                streamSharing =
                    StreamSharing(
                        camera,
                        secondaryCamera,
                        CompositionSettings.DEFAULT,
                        CompositionSettings.DEFAULT,
                        setOf(preview, videoCapture),
                        emptyList(),
                        useCaseConfigFactory,
                    )

                streamSharing.bindToCamera(camera, secondaryCamera, null, defaultConfig)
                streamSharing.updateSuggestedStreamSpec(
                    StreamSpec.builder(size).build(),
                    StreamSpec.builder(size).build(),
                )
                streamSharing.onSessionStart()
                shadowOf(getMainLooper()).idle()

                assertThat(preview.hasUpstreamEffect).isFalse()
                assertThat(videoCapture.hasUpstreamEffect).isFalse()
                assertThat(requireNotNull(transformationInfo).targetRotation)
                    .isEqualTo(Surface.ROTATION_90)
            }
        } finally {
            if (streamSharing.isInSession) {
                streamSharing.onSessionStop()
            }
            if (streamSharing.camera != null) {
                streamSharing.unbindFromCamera(camera)
            }
            if (streamSharing.secondaryCamera != null) {
                streamSharing.unbindFromCamera(secondaryCamera)
            }
            dualProcessor.cleanUp()
        }
    }

    private inline fun withFakeDualProcessor(
        dualProcessor: FakeSurfaceProcessorInternal,
        block: () -> Unit,
    ) {
        val supplierField =
            DualSurfaceProcessor.Factory::class.java.getDeclaredField("sSupplier").apply {
                isAccessible = true
            }
        val originalDualSupplier = supplierField.get(null)
        DualSurfaceProcessor.Factory.setSupplier { _, _, _ -> dualProcessor }
        try {
            block()
        } finally {
            supplierField.set(null, originalDualSupplier)
        }
    }

    @Test
    fun subSharingEffect_clearPipelineReleasesSubNodesAndEdges() {
        val stage1Processor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        val stage2Processor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        val copyProcessors = ArrayDeque(listOf(stage1Processor, stage2Processor))
        DefaultSurfaceProcessor.Factory.setSupplier { copyProcessors.removeFirst() }
        try {
            val previewEffect = FakeSurfaceEffect(PREVIEW, effectProcessor)
            val preview1 =
                Preview.Builder().build().apply {
                    setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
                }
            val preview2 =
                Preview.Builder().build().apply {
                    setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
                }
            val videoCapture = createVideoCapture(::provideTestSurface)
            streamSharing =
                StreamSharing(
                    camera,
                    null,
                    CompositionSettings.DEFAULT,
                    CompositionSettings.DEFAULT,
                    setOf(preview1, preview2, videoCapture),
                    listOf(previewEffect),
                    useCaseConfigFactory,
                )

            bindAndStartSession(camera)
            assertThat(streamSharing.subSharingNode).isNotNull()
            assertThat(streamSharing.subSharingEffectNode).isNotNull()
            assertThat(streamSharing.subSharingInputEdge).isNotNull()
            assertThat(streamSharing.subSharingEffectEdge).isNotNull()

            streamSharing.onSessionStop()
            streamSharing.unbindFromCamera(camera)
            shadowOf(getMainLooper()).idle()

            assertThat(streamSharing.subSharingNode).isNull()
            assertThat(streamSharing.subSharingEffectNode).isNull()
            assertThat(streamSharing.subSharingInputEdge).isNull()
            assertThat(streamSharing.subSharingEffectEdge).isNull()
        } finally {
            DefaultSurfaceProcessor.Factory.setSupplier { sharingProcessor }
            stage1Processor.cleanUp()
            stage2Processor.cleanUp()
        }
    }

    @Test
    fun subSharingEffect_validatorAppliedToMatchedChildrenOnly() {
        val preview1 = Preview.Builder().build()
        val preview2 = Preview.Builder().build()
        val videoCapture = VideoCapture.Builder(Recorder.Builder().build()).build()
        val previewValidator = Predicate<Size> { true }
        val previewEffect =
            object : FakeSurfaceEffect(PREVIEW, effectProcessor) {
                override fun getResolutionValidator() = previewValidator
            }

        streamSharing =
            StreamSharing(
                camera,
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview1, preview2, videoCapture),
                listOf(previewEffect),
                useCaseConfigFactory,
            )

        assertThat(
                streamSharing.virtualCameraAdapter.hasSameChildrenEffectResolutionValidators(
                    mapOf(preview1 to previewValidator, preview2 to previewValidator)
                )
            )
            .isTrue()
    }

    @Test(expected = IllegalStateException::class)
    fun constructor_duplicateSubSharingEffects_throwsException() {
        val preview1 = Preview.Builder().build()
        val preview2 = Preview.Builder().build()
        val videoCapture = VideoCapture.Builder(Recorder.Builder().build()).build()
        val previewEffect1 = FakeSurfaceEffect(PREVIEW, effectProcessor)
        val previewEffect2 = FakeSurfaceEffect(PREVIEW, effectProcessor)

        StreamSharing(
            camera,
            null,
            CompositionSettings.DEFAULT,
            CompositionSettings.DEFAULT,
            setOf(preview1, preview2, videoCapture),
            listOf(previewEffect1, previewEffect2),
            useCaseConfigFactory,
        )
    }

    @Test
    fun previewAndImageEffectWithVideo_oneForEachTarget_processesPreviewAndSnapshot() {
        for (testCamera in listOf(camera, frontCamera)) {
            val localSharingProcessor = FakeSurfaceProcessorInternal(mainThreadExecutor())
            val localEffectProcessor = FakeSurfaceProcessorInternal(mainThreadExecutor())
            DefaultSurfaceProcessor.Factory.setSupplier { localSharingProcessor }
            try {
                val previewImageEffect =
                    object :
                        CameraEffect(
                            PREVIEW or IMAGE_CAPTURE,
                            OUTPUT_OPTION_ONE_FOR_EACH_TARGET,
                            TRANSFORMATION_ARBITRARY,
                            mainThreadExecutor(),
                            localEffectProcessor,
                            {},
                        ) {
                        override fun createSurfaceProcessorInternal() = localEffectProcessor
                    }
                val preview =
                    Preview.Builder().build().apply {
                        setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
                    }
                val imageCapture =
                    ImageCapture.Builder().setCaptureMode(CAPTURE_MODE_MINIMIZE_LATENCY).build()
                val videoCapture = createVideoCapture(::provideTestSurface)
                streamSharing =
                    StreamSharing(
                        testCamera,
                        null,
                        CompositionSettings.DEFAULT,
                        CompositionSettings.DEFAULT,
                        setOf(preview, imageCapture, videoCapture),
                        listOf(previewImageEffect),
                        useCaseConfigFactory,
                    )
                streamSharing.setViewPortCropRect(cropRect)

                bindAndStartSession(testCamera)
                imageCapture.targetRotation = Surface.ROTATION_90
                imageCapture.takePicture(
                    directExecutor(),
                    object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            image.close()
                        }
                    },
                )
                shadowOf(getMainLooper()).idle()

                // Stage 1 outputs VIDEO_CAPTURE + PREVIEW|IMAGE_CAPTURE sub-input; Stage 2 outputs
                // PREVIEW + JPEG IMAGE_CAPTURE and handles the snapshot (not Stage 1).
                assertThat(streamSharing.effect).isNull()
                assertThat(streamSharing.subSharingEffect).isEqualTo(previewImageEffect)
                assertThat(localSharingProcessor.surfaceOutputs.keys)
                    .containsExactly(VIDEO_CAPTURE, PREVIEW or IMAGE_CAPTURE)
                assertThat(localEffectProcessor.surfaceOutputs.keys)
                    .containsExactly(PREVIEW, IMAGE_CAPTURE)
                assertThat(localEffectProcessor.surfaceOutputs[IMAGE_CAPTURE]!!.format)
                    .isEqualTo(ImageFormat.JPEG)
                assertThat(localEffectProcessor.jpegQuality).isEqualTo(95)
                val expectedSnapshotRotation = if (testCamera == frontCamera) 90 else 270
                assertThat(localEffectProcessor.rotationDegrees).isEqualTo(expectedSnapshotRotation)
                assertThat(localSharingProcessor.jpegQuality).isEqualTo(0)

                streamSharing.onSessionStop()
                streamSharing.unbindFromCamera(testCamera)
            } finally {
                DefaultSurfaceProcessor.Factory.setSupplier { sharingProcessor }
                localSharingProcessor.cleanUp()
                localEffectProcessor.cleanUp()
            }
        }
    }

    @Test
    fun previewAndImageEffectWithVideo_oneForAllTargets_processesPreviewAndSnapshot() {
        val stage1Processor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        val stage2Processor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        val copyProcessors = ArrayDeque(listOf(stage1Processor, stage2Processor))
        DefaultSurfaceProcessor.Factory.setSupplier { copyProcessors.removeFirst() }
        try {
            val previewImageEffect = FakeSurfaceEffect(PREVIEW or IMAGE_CAPTURE, effectProcessor)
            val preview =
                Preview.Builder().build().apply {
                    setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
                }
            val imageCapture =
                ImageCapture.Builder().setCaptureMode(CAPTURE_MODE_MINIMIZE_LATENCY).build()
            val videoCapture = createVideoCapture(::provideTestSurface)
            streamSharing =
                StreamSharing(
                    frontCamera,
                    null,
                    CompositionSettings.DEFAULT,
                    CompositionSettings.DEFAULT,
                    setOf(preview, imageCapture, videoCapture),
                    listOf(previewImageEffect),
                    useCaseConfigFactory,
                )
            streamSharing.setViewPortCropRect(cropRect)

            bindAndStartSession(frontCamera)
            imageCapture.targetRotation = Surface.ROTATION_90
            imageCapture.takePicture(
                directExecutor(),
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        image.close()
                    }
                },
            )
            shadowOf(getMainLooper()).idle()

            assertThat(copyProcessors).isEmpty()
            assertThat(stage1Processor.surfaceOutputs.keys)
                .containsExactly(VIDEO_CAPTURE, PREVIEW or IMAGE_CAPTURE)
            assertThat(effectProcessor.surfaceRequest).isNotNull()
            assertThat(effectProcessor.surfaceOutputs.keys)
                .containsExactly(PREVIEW or IMAGE_CAPTURE)
            assertThat(stage2Processor.surfaceOutputs.keys).containsExactly(PREVIEW, IMAGE_CAPTURE)
            assertThat(stage2Processor.surfaceOutputs[IMAGE_CAPTURE]!!.format)
                .isEqualTo(ImageFormat.JPEG)
            assertThat(stage2Processor.jpegQuality).isEqualTo(95)
            assertThat(stage2Processor.rotationDegrees).isEqualTo(90)
            assertThat(stage1Processor.jpegQuality).isEqualTo(0)
        } finally {
            DefaultSurfaceProcessor.Factory.setSupplier { sharingProcessor }
            stage1Processor.cleanUp()
            stage2Processor.cleanUp()
        }
    }

    @Test
    fun previewAndImageEffectWithVideoChild_transformationCameraAndSurfaceRotation_frontCamera() {
        val stage1Processor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        val stage2Processor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        val copyProcessors = ArrayDeque(listOf(stage1Processor, stage2Processor))
        DefaultSurfaceProcessor.Factory.setSupplier { copyProcessors.removeFirst() }
        try {
            val previewImageEffect =
                object :
                    CameraEffect(
                        PREVIEW or IMAGE_CAPTURE,
                        TRANSFORMATION_CAMERA_AND_SURFACE_ROTATION,
                        mainThreadExecutor(),
                        effectProcessor,
                        {},
                    ) {}
            val preview =
                Preview.Builder().build().apply {
                    setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
                }
            val imageCapture =
                ImageCapture.Builder().setCaptureMode(CAPTURE_MODE_MINIMIZE_LATENCY).build()
            val videoCapture = createVideoCapture(::provideTestSurface)
            streamSharing =
                StreamSharing(
                    frontCamera,
                    null,
                    CompositionSettings.DEFAULT,
                    CompositionSettings.DEFAULT,
                    setOf(preview, imageCapture, videoCapture),
                    listOf(previewImageEffect),
                    useCaseConfigFactory,
                )
            streamSharing.setViewPortCropRect(cropRect)

            bindAndStartSession(frontCamera)
            imageCapture.targetRotation = Surface.ROTATION_0
            imageCapture.takePicture(
                directExecutor(),
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        image.close()
                    }
                },
            )
            shadowOf(getMainLooper()).idle()

            assertThat(streamSharing.subSharingInputEdge!!.hasCameraTransform()).isFalse()
            assertThat(streamSharing.subSharingEffectEdge!!.rotationDegrees).isEqualTo(0)
            assertThat(streamSharing.subSharingEffectEdge!!.isMirroring)
                .isEqualTo(streamSharing.subSharingInputEdge!!.isMirroring)
            assertThat(stage2Processor.jpegQuality).isEqualTo(95)
            assertThat(stage1Processor.jpegQuality).isEqualTo(0)
        } finally {
            DefaultSurfaceProcessor.Factory.setSupplier { sharingProcessor }
            stage1Processor.cleanUp()
            stage2Processor.cleanUp()
        }
    }

    @Test
    fun previewAndImageEffectWithVideoChild_resolutionValidatorDownscalesSubGroupInput() {
        val uhdCameraInfo =
            FakeCameraInfoInternal().apply {
                setSupportedResolutions(
                    INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                    listOf(Size(3840, 2160), Size(2560, 1440), Size(1920, 1080)),
                )
            }
        val uhdCamera = FakeCamera(null, uhdCameraInfo)
        val previewImageEffect =
            object :
                CameraEffect(
                    PREVIEW or IMAGE_CAPTURE,
                    OUTPUT_OPTION_ONE_FOR_EACH_TARGET,
                    TRANSFORMATION_ARBITRARY,
                    mainThreadExecutor(),
                    effectProcessor,
                    {},
                ) {
                override fun getResolutionValidator() =
                    Predicate<Size> { s ->
                        s.width <= 2560 &&
                            s.height <= 1920 &&
                            s.width.toLong() * s.height <= 4915200L
                    }

                override fun createSurfaceProcessorInternal() = effectProcessor
            }
        val preview =
            Preview.Builder().build().apply {
                setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
            }
        val imageCapture =
            ImageCapture.Builder().setCaptureMode(CAPTURE_MODE_MINIMIZE_LATENCY).build()
        val videoCapture = createVideoCapture(::provideTestSurface)
        streamSharing =
            StreamSharing(
                uhdCamera,
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                setOf(preview, imageCapture, videoCapture),
                listOf(previewImageEffect),
                useCaseConfigFactory,
            )
        streamSharing.setViewPortCropRect(Rect(480, 0, 3360, 2160))

        streamSharing.bindToCamera(uhdCamera, null, null, defaultConfig)
        streamSharing.updateSuggestedStreamSpec(
            StreamSpec.builder(Size(3840, 2160)).build(),
            null,
        )
        streamSharing.onSessionStart()
        imageCapture.targetRotation = Surface.ROTATION_0
        imageCapture.takePicture(
            directExecutor(),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    image.close()
                }
            },
        )
        shadowOf(getMainLooper()).idle()

        assertThat(sharingProcessor.surfaceRequest!!.resolution).isEqualTo(Size(3840, 2160))
        assertThat(streamSharing.subSharingInputEdge!!.cropRect).isEqualTo(Rect(320, 0, 2240, 1440))
        assertThat(effectProcessor.surfaceRequest!!.resolution).isEqualTo(Size(2560, 1440))
        assertThat(effectProcessor.jpegQuality).isEqualTo(95)
        assertThat(sharingProcessor.jpegQuality).isEqualTo(0)
    }

    @Test
    fun previewAndImageEffectWithVideoChild_dualCamera_processesPreviewAndImageSnapshotOnly() {
        val dualProcessor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        try {
            withFakeDualProcessor(dualProcessor) {
                val previewImageEffect =
                    object :
                        CameraEffect(
                            PREVIEW or IMAGE_CAPTURE,
                            OUTPUT_OPTION_ONE_FOR_EACH_TARGET,
                            TRANSFORMATION_ARBITRARY,
                            mainThreadExecutor(),
                            effectProcessor,
                            {},
                        ) {
                        override fun createSurfaceProcessorInternal() = effectProcessor
                    }
                val preview =
                    Preview.Builder().build().apply {
                        setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
                    }
                val imageCapture =
                    ImageCapture.Builder().setCaptureMode(CAPTURE_MODE_MINIMIZE_LATENCY).build()
                val videoCapture = createVideoCapture(::provideTestSurface)
                streamSharing =
                    StreamSharing(
                        camera,
                        secondaryCamera,
                        CompositionSettings.DEFAULT,
                        CompositionSettings.DEFAULT,
                        setOf(preview, imageCapture, videoCapture),
                        listOf(previewImageEffect),
                        useCaseConfigFactory,
                    )

                streamSharing.bindToCamera(camera, secondaryCamera, null, defaultConfig)
                streamSharing.updateSuggestedStreamSpec(
                    StreamSpec.builder(size).build(),
                    StreamSpec.builder(size).build(),
                )
                streamSharing.onSessionStart()
                imageCapture.targetRotation = Surface.ROTATION_0
                imageCapture.takePicture(
                    directExecutor(),
                    object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            image.close()
                        }
                    },
                )
                shadowOf(getMainLooper()).idle()

                assertThat(dualProcessor.surfaceOutputs.keys)
                    .containsExactly(VIDEO_CAPTURE, PREVIEW)
                assertThat(effectProcessor.surfaceOutputs.keys)
                    .containsExactly(PREVIEW, IMAGE_CAPTURE)
                assertThat(effectProcessor.surfaceOutputs[IMAGE_CAPTURE]!!.format)
                    .isEqualTo(ImageFormat.JPEG)
                assertThat(effectProcessor.jpegQuality).isEqualTo(95)
                assertThat(dualProcessor.jpegQuality).isEqualTo(0)
            }
        } finally {
            if (streamSharing.isInSession) {
                streamSharing.onSessionStop()
            }
            if (streamSharing.camera != null) {
                streamSharing.unbindFromCamera(camera)
            }
            if (streamSharing.secondaryCamera != null) {
                streamSharing.unbindFromCamera(secondaryCamera)
            }
            dualProcessor.cleanUp()
        }
    }

    @Test
    fun previewAndImageEffect_dualCamera_oneForAllTargets_reportsPreviewAndImageTargets() {
        val dualProcessor = FakeSurfaceProcessorInternal(mainThreadExecutor())
        try {
            withFakeDualProcessor(dualProcessor) {
                val previewImageEffect =
                    FakeSurfaceEffect(PREVIEW or IMAGE_CAPTURE, effectProcessor)
                val preview =
                    Preview.Builder().build().apply {
                        setSurfaceProvider(mainThreadExecutor(), ::provideTestSurface)
                    }
                val imageCapture =
                    ImageCapture.Builder().setCaptureMode(CAPTURE_MODE_MINIMIZE_LATENCY).build()
                streamSharing =
                    StreamSharing(
                            camera,
                            secondaryCamera,
                            CompositionSettings.DEFAULT,
                            CompositionSettings.DEFAULT,
                            setOf(preview, imageCapture),
                            listOf(previewImageEffect),
                            useCaseConfigFactory,
                        )
                        .apply { this.effect = previewImageEffect }

                streamSharing.bindToCamera(camera, secondaryCamera, null, defaultConfig)
                streamSharing.updateSuggestedStreamSpec(
                    StreamSpec.builder(size).build(),
                    StreamSpec.builder(size).build(),
                )
                streamSharing.onSessionStart()
                imageCapture.targetRotation = Surface.ROTATION_0
                imageCapture.takePicture(
                    directExecutor(),
                    object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            image.close()
                        }
                    },
                )
                shadowOf(getMainLooper()).idle()

                assertThat(dualProcessor.surfaceOutputs.keys).containsExactly(PREVIEW)
                assertThat(effectProcessor.surfaceOutputs.keys)
                    .containsExactly(PREVIEW or IMAGE_CAPTURE)
                assertThat(sharingProcessor.surfaceOutputs.keys)
                    .containsExactly(PREVIEW, IMAGE_CAPTURE)
                assertThat(sharingProcessor.jpegQuality).isEqualTo(95)
            }
        } finally {
            if (streamSharing.isInSession) {
                streamSharing.onSessionStop()
            }
            if (streamSharing.camera != null) {
                streamSharing.unbindFromCamera(camera)
            }
            if (streamSharing.secondaryCamera != null) {
                streamSharing.unbindFromCamera(secondaryCamera)
            }
            dualProcessor.cleanUp()
        }
    }

    private fun createSingleCameraStreamSharing(
        parentCamera: FakeCamera,
        children: Set<UseCase>,
        effects: List<CameraEffect>,
    ): StreamSharing =
        StreamSharing(
                parentCamera,
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                children,
                effects,
                useCaseConfigFactory,
            )
            .apply { this.effect = effects.singleOrNull() }

    private fun bindAndStartSession(parentCamera: FakeCamera) {
        streamSharing.bindToCamera(parentCamera, null, null, defaultConfig)
        streamSharing.updateSuggestedStreamSpec(StreamSpec.builder(size).build(), null)
        streamSharing.onSessionStart()
        shadowOf(getMainLooper()).idle()
        for (child in streamSharing.children) {
            assertThat(streamSharing.virtualCameraAdapter.mChildrenActiveState[child]).isTrue()
        }
    }

    private fun createVideoCapture(
        onSurfaceRequested: (SurfaceRequest) -> Unit = { it.willNotProvideSurface() }
    ): VideoCapture<VideoOutput> {
        val videoOutput: VideoOutput =
            object : VideoOutput {
                override fun onSurfaceRequested(request: SurfaceRequest) {
                    onSurfaceRequested(request)
                }

                override fun getMediaSpec(): Observable<MediaSpec> {
                    return ConstantObservable.withValue(MediaSpec.builder().build())
                }

                override fun getVideoEncoderInfoFinder(): VideoEncoderInfo.Finder =
                    VideoEncoderInfo.Finder {
                        FakeVideoEncoderInfo()
                    }
            }
        return VideoCapture.Builder(videoOutput).setTargetRotation(Surface.ROTATION_0).build()
    }

    private fun provideTestSurface(request: SurfaceRequest) {
        val surfaceTexture = SurfaceTexture(0)
        val surface = Surface(surfaceTexture)
        request.provideSurface(surface, directExecutor()) {
            surface.release()
            surfaceTexture.release()
        }
    }
}
