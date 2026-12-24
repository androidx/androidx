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

package androidx.camera.video

import android.content.Context
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraDevice
import android.media.CamcorderProfile.QUALITY_1080P
import android.media.CamcorderProfile.QUALITY_2160P
import android.media.CamcorderProfile.QUALITY_480P
import android.media.CamcorderProfile.QUALITY_720P
import android.media.CamcorderProfile.QUALITY_HIGH
import android.media.CamcorderProfile.QUALITY_HIGH_SPEED_1080P
import android.media.CamcorderProfile.QUALITY_HIGH_SPEED_2160P
import android.media.CamcorderProfile.QUALITY_HIGH_SPEED_480P
import android.media.CamcorderProfile.QUALITY_HIGH_SPEED_720P
import android.media.CamcorderProfile.QUALITY_HIGH_SPEED_HIGH
import android.media.CamcorderProfile.QUALITY_HIGH_SPEED_LOW
import android.media.CamcorderProfile.QUALITY_LOW
import android.media.CamcorderProfile.QUALITY_QHD
import android.media.EncoderProfiles
import android.media.MediaFormat.MIMETYPE_VIDEO_AV1
import android.media.MediaFormat.MIMETYPE_VIDEO_AVC
import android.media.MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION
import android.media.MediaFormat.MIMETYPE_VIDEO_HEVC
import android.media.MediaFormat.MIMETYPE_VIDEO_VP8
import android.media.MediaRecorder.OutputFormat.WEBM
import android.media.MediaRecorder.VideoEncoder.VP8
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Range
import android.util.Size
import android.view.Surface
import androidx.camera.core.AspectRatio
import androidx.camera.core.AspectRatio.RATIO_16_9
import androidx.camera.core.AspectRatio.RATIO_4_3
import androidx.camera.core.CameraEffect
import androidx.camera.core.CameraEffect.IMAGE_CAPTURE
import androidx.camera.core.CameraEffect.PREVIEW
import androidx.camera.core.CameraEffect.VIDEO_CAPTURE
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector.DEFAULT_BACK_CAMERA
import androidx.camera.core.CameraSelector.DEFAULT_FRONT_CAMERA
import androidx.camera.core.CameraSelector.LENS_FACING_BACK
import androidx.camera.core.CameraSelector.LENS_FACING_FRONT
import androidx.camera.core.CameraXConfig
import androidx.camera.core.DynamicRange
import androidx.camera.core.MirrorMode.MIRROR_MODE_OFF
import androidx.camera.core.MirrorMode.MIRROR_MODE_ON
import androidx.camera.core.MirrorMode.MIRROR_MODE_ON_FRONT_ONLY
import androidx.camera.core.RotationProvider
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.SurfaceRequest.TransformationInfo
import androidx.camera.core.UseCase
import androidx.camera.core.featuregroup.impl.ResolvedFeatureGroup
import androidx.camera.core.impl.CameraControlInternal
import androidx.camera.core.impl.CameraFactory
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.EncoderProfilesProxy
import androidx.camera.core.impl.ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE
import androidx.camera.core.impl.ImageInputConfig
import androidx.camera.core.impl.ImageOutputConfig
import androidx.camera.core.impl.MutableOptionsBundle
import androidx.camera.core.impl.MutableStateObservable
import androidx.camera.core.impl.Observable
import androidx.camera.core.impl.Quirk
import androidx.camera.core.impl.SessionConfig.DEFAULT_SESSION_TYPE
import androidx.camera.core.impl.SessionConfig.SESSION_TYPE_HIGH_SPEED
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.Timebase
import androidx.camera.core.impl.UseCaseConfig
import androidx.camera.core.impl.UseCaseConfig.OPTION_RESOLUTION_TO_MAX_FRAME_RATES
import androidx.camera.core.impl.UseCaseConfig.OPTION_SESSION_TYPE
import androidx.camera.core.impl.utils.CameraOrientationUtil.surfaceRotationToDegrees
import androidx.camera.core.impl.utils.CompareSizesByArea
import androidx.camera.core.impl.utils.TransformUtils.rectToSize
import androidx.camera.core.impl.utils.TransformUtils.rotateSize
import androidx.camera.core.impl.utils.TransformUtils.sizeToRect
import androidx.camera.core.impl.utils.TransformUtils.within360
import androidx.camera.core.impl.utils.executor.CameraXExecutors.directExecutor
import androidx.camera.core.impl.utils.executor.CameraXExecutors.mainThreadExecutor
import androidx.camera.core.internal.CameraUseCaseAdapter
import androidx.camera.core.internal.compat.quirk.AeFpsRangeQuirk
import androidx.camera.core.internal.compat.quirk.SurfaceProcessingQuirk
import androidx.camera.core.processing.DefaultSurfaceProcessor
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.testing.fakes.FakeAppConfig
import androidx.camera.testing.fakes.FakeCamera
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.CameraXUtil
import androidx.camera.testing.impl.EncoderProfilesUtil.PROFILES_1080P
import androidx.camera.testing.impl.EncoderProfilesUtil.PROFILES_2160P
import androidx.camera.testing.impl.EncoderProfilesUtil.PROFILES_480P
import androidx.camera.testing.impl.EncoderProfilesUtil.PROFILES_720P
import androidx.camera.testing.impl.EncoderProfilesUtil.PROFILES_HIGH_SPEED_1080P
import androidx.camera.testing.impl.EncoderProfilesUtil.PROFILES_HIGH_SPEED_2160P
import androidx.camera.testing.impl.EncoderProfilesUtil.PROFILES_HIGH_SPEED_480P
import androidx.camera.testing.impl.EncoderProfilesUtil.PROFILES_HIGH_SPEED_720P
import androidx.camera.testing.impl.EncoderProfilesUtil.PROFILES_QHD
import androidx.camera.testing.impl.EncoderProfilesUtil.RESOLUTION_1080P
import androidx.camera.testing.impl.EncoderProfilesUtil.RESOLUTION_2160P
import androidx.camera.testing.impl.EncoderProfilesUtil.RESOLUTION_480P
import androidx.camera.testing.impl.EncoderProfilesUtil.RESOLUTION_720P
import androidx.camera.testing.impl.EncoderProfilesUtil.RESOLUTION_QHD
import androidx.camera.testing.impl.EncoderProfilesUtil.RESOLUTION_QVGA
import androidx.camera.testing.impl.EncoderProfilesUtil.RESOLUTION_VGA
import androidx.camera.testing.impl.EncoderProfilesUtil.createFakeAudioProfileProxy
import androidx.camera.testing.impl.EncoderProfilesUtil.createFakeEncoderProfilesProxy
import androidx.camera.testing.impl.EncoderProfilesUtil.createFakeHighSpeedEncoderProfilesProxy
import androidx.camera.testing.impl.EncoderProfilesUtil.createFakeVideoProfileProxy
import androidx.camera.testing.impl.FrameRateUtil.FPS_120_120
import androidx.camera.testing.impl.FrameRateUtil.FPS_240_240
import androidx.camera.testing.impl.FrameRateUtil.FPS_30_120
import androidx.camera.testing.impl.FrameRateUtil.FPS_30_240
import androidx.camera.testing.impl.fakes.FakeCameraDeviceSurfaceManager
import androidx.camera.testing.impl.fakes.FakeCameraFactory
import androidx.camera.testing.impl.fakes.FakeEncoderProfilesProvider
import androidx.camera.testing.impl.fakes.FakeSurfaceEffect
import androidx.camera.testing.impl.fakes.FakeSurfaceProcessorInternal
import androidx.camera.testing.impl.fakes.FakeUseCaseConfigFactory
import androidx.camera.testing.impl.fakes.FakeVideoEncoderInfo
import androidx.camera.video.MediaSpec.Companion.OUTPUT_FORMAT_WEBM
import androidx.camera.video.Quality.FHD
import androidx.camera.video.Quality.HD
import androidx.camera.video.Quality.HIGHEST
import androidx.camera.video.Quality.LOWEST
import androidx.camera.video.Quality.QHD
import androidx.camera.video.Quality.QUALITY_SOURCE_HIGH_SPEED
import androidx.camera.video.Quality.QUALITY_SOURCE_REGULAR
import androidx.camera.video.Quality.SD
import androidx.camera.video.Quality.UHD
import androidx.camera.video.StreamInfo.StreamState
import androidx.camera.video.impl.VideoCaptureConfig
import androidx.camera.video.internal.encoder.VideoEncoderInfo
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.util.Collections
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadows.ShadowBuild

private val ANY_SIZE by lazy { Size(640, 480) }
private const val CAMERA_ID_0 = "0"

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class VideoCaptureTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var cameraUseCaseAdapter: CameraUseCaseAdapter
    private lateinit var cameraFactory: CameraFactory
    private lateinit var cameraInfo: FakeCameraInfoInternal
    private lateinit var surfaceManager: FakeCameraDeviceSurfaceManager
    private lateinit var camera: FakeCamera
    private var surfaceRequestsToRelease = mutableListOf<SurfaceRequest>()
    private val surfaceTexturesToRelease = mutableListOf<SurfaceTexture>()
    private val surfacesToRelease = mutableListOf<Surface>()
    private val handlersToRelease = mutableListOf<Handler>()
    private val testImplementationOption: androidx.camera.core.impl.Config.Option<Int> =
        androidx.camera.core.impl.Config.Option.create(
            "test.testOption",
            Int::class.javaPrimitiveType!!,
        )

    @Before
    fun setup() {
        DefaultSurfaceProcessor.Factory.setSupplier { createFakeSurfaceProcessor() }
    }

    @After
    fun tearDown() {
        if (this::cameraUseCaseAdapter.isInitialized) {
            cameraUseCaseAdapter.apply {
                detachUseCases()
                removeUseCases(useCases)
                shadowOf(Looper.getMainLooper()).idle()
            }
        }
        surfaceRequestsToRelease.forEach {
            // If the request is already provided, then this is no-op.
            it.willNotProvideSurface()
        }
        surfacesToRelease.forEach { it.release() }
        surfaceTexturesToRelease.forEach { it.release() }
        CameraXUtil.shutdown().get(10, TimeUnit.SECONDS)
        for (handler in handlersToRelease) {
            handler.looper.quitSafely()
        }
    }

    @Test
    fun verifySupportedEffects() {
        val videoCapture = createVideoCapture(createVideoOutput())
        assertThat(videoCapture.isEffectTargetsSupported(VIDEO_CAPTURE)).isTrue()
        assertThat(videoCapture.isEffectTargetsSupported(PREVIEW or VIDEO_CAPTURE)).isTrue()
        assertThat(videoCapture.isEffectTargetsSupported(PREVIEW or VIDEO_CAPTURE or IMAGE_CAPTURE))
            .isTrue()
        assertThat(videoCapture.isEffectTargetsSupported(PREVIEW)).isFalse()
        assertThat(videoCapture.isEffectTargetsSupported(IMAGE_CAPTURE)).isFalse()
        assertThat(videoCapture.isEffectTargetsSupported(PREVIEW or IMAGE_CAPTURE)).isFalse()
    }

    @Test
    fun setNoCameraTransform_propagatesToCameraEdge() {
        // Arrange.
        setupCamera()
        val videoCapture = createVideoCapture(createVideoOutput())
        videoCapture.effect = createFakeEffect()
        camera.hasTransform = false
        // Act: set no transform and create pipeline.
        videoCapture.bindToCamera(
            camera,
            null,
            null,
            videoCapture.getDefaultConfig(true, FakeUseCaseConfigFactory()),
        )
        videoCapture.updateSuggestedStreamSpec(StreamSpec.builder(Size(640, 480)).build(), null)
        videoCapture.onSessionStart()
        // Assert: camera edge does not have transform.
        assertThat(videoCapture.cameraEdge!!.hasCameraTransform()).isFalse()
        videoCapture.onSessionStop()
        videoCapture.unbindFromCamera(camera)
    }

    @Test
    fun cameraEdgeHasTransformByDefault() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()
        cameraUseCaseAdapter.effects = listOf(createFakeEffect())
        val videoCapture = createVideoCapture(createVideoOutput())
        // Act.
        addAndAttachUseCases(videoCapture)
        // Assert.
        assertThat(videoCapture.cameraEdge!!.hasCameraTransform()).isTrue()
    }

    @Test
    fun setTargetResolution_throwsException() {
        assertThrows(UnsupportedOperationException::class.java) {
            createVideoCapture(targetResolution = ANY_SIZE)
        }
    }

    @Test
    fun canGetVideoOutput() {
        // Arrange.
        val videoOutput = createVideoOutput()

        // Act.
        val videoCapture = createVideoCapture(videoOutput)

        // Assert.
        assertThat(videoCapture.output).isEqualTo(videoOutput)
    }

    @Test
    fun addUseCases_sendCorrectResolution() {
        testSetRotationWillSendCorrectResolution()
    }

    @Test
    fun enableProcessor_sensorRotationIs0AndSetTargetRotation_sendCorrectResolution() {
        testSetRotationWillSendCorrectResolution(sensorRotation = 0, effect = createFakeEffect())
    }

    @Test
    fun enableProcessor_sensorRotationIs90AndSetTargetRotation_sendCorrectResolution() {
        testSetRotationWillSendCorrectResolution(sensorRotation = 90, effect = createFakeEffect())
    }

    @Test
    fun enableProcessor_sensorRotationIs180AndSetTargetRotation_sendCorrectResolution() {
        testSetRotationWillSendCorrectResolution(sensorRotation = 180, effect = createFakeEffect())
    }

    @Test
    fun enableProcessor_sensorRotationIs270AndSetTargetRotation_sendCorrectResolution() {
        testSetRotationWillSendCorrectResolution(sensorRotation = 270, effect = createFakeEffect())
    }

    @Test
    fun invalidateAppSurfaceRequestWithProcessing_cameraNotReset() {
        // Arrange: create videoCapture with processing.
        setupCamera()
        createCameraUseCaseAdapter()
        val videoCapture = createVideoCapture(createVideoOutput())
        cameraUseCaseAdapter.effects = listOf(createFakeEffect())
        addAndAttachUseCases(videoCapture)
        // Act: invalidate.
        videoCapture.surfaceRequest.invalidate()
        shadowOf(Looper.getMainLooper()).idle()
        // Assert: videoCapture is not reset.
        assertThat(camera.useCaseResetHistory).isEmpty()
    }

    @Test
    fun invalidateNodeSurfaceRequest_cameraReset() {
        // Arrange: create videoCapture.
        setupCamera()
        createCameraUseCaseAdapter()
        val processor = createFakeSurfaceProcessor()
        val effect = createFakeEffect(processor)
        val videoCapture = createVideoCapture(createVideoOutput())
        cameraUseCaseAdapter.effects = listOf(effect)
        addAndAttachUseCases(videoCapture)
        // Act: invalidate.
        processor.surfaceRequest!!.invalidate()
        shadowOf(Looper.getMainLooper()).idle()
        // Assert: videoCapture is reset.
        assertThat(camera.useCaseResetHistory).containsExactly(videoCapture)
    }

    @Test
    fun invalidateAppSurfaceRequestWithoutProcessing_cameraReset() {
        // Arrange: create videoCapture without processing.
        setupCamera()
        createCameraUseCaseAdapter()
        val videoCapture = createVideoCapture(createVideoOutput())
        addAndAttachUseCases(videoCapture)
        // Act: invalidate.
        videoCapture.surfaceRequest.invalidate()
        shadowOf(Looper.getMainLooper()).idle()
        // Assert: videoCapture is reset.
        assertThat(camera.useCaseResetHistory).containsExactly(videoCapture)
    }

    @Test
    fun invalidateWhenDetached_appEdgeClosed() {
        // Arrange: create Preview with processing then detach.
        setupCamera()
        createCameraUseCaseAdapter()
        cameraUseCaseAdapter.effects = listOf(createFakeEffect())
        val videoCapture = createVideoCapture(createVideoOutput())
        addAndAttachUseCases(videoCapture)
        val surfaceRequest = videoCapture.surfaceRequest
        detachAndRemoveUseCases(videoCapture)
        // Act: invalidate.
        surfaceRequest.invalidate()
        shadowOf(Looper.getMainLooper()).idle()
        // Assert: camera is not reset.
        assertThat(camera.useCaseResetHistory).isEmpty()
        assertThat(surfaceRequest.deferrableSurface.isClosed).isTrue()
    }

    private fun testSetRotationWillSendCorrectResolution(
        sensorRotation: Int = 0,
        effect: CameraEffect? = null,
    ) {
        setupCamera(sensorRotation = sensorRotation)
        createCameraUseCaseAdapter()
        val quality = HD
        val resolution = CAMERA_0_QUALITY_SIZE[quality]!!

        listOf(Surface.ROTATION_0, Surface.ROTATION_90, Surface.ROTATION_180, Surface.ROTATION_270)
            .forEach { targetRotation ->
                // Arrange.
                setSuggestedStreamSpec(resolution)
                var surfaceRequest: SurfaceRequest? = null
                val videoOutput =
                    createVideoOutput(
                        mediaSpec =
                            createMediaSpec(qualitySelector = QualitySelector.from(quality)),
                        surfaceRequestListener = { request, _ -> surfaceRequest = request },
                    )
                val videoCapture = createVideoCapture(videoOutput)
                videoCapture.targetRotation = targetRotation
                effect?.apply { cameraUseCaseAdapter.effects = listOf(this) }

                // Act.
                addAndAttachUseCases(videoCapture)

                // Assert.
                val expectedResolution =
                    if (effect != null) {
                        rotateSize(resolution, cameraInfo.getSensorRotationDegrees(targetRotation))
                    } else {
                        resolution
                    }
                assertThat(surfaceRequest).isNotNull()
                assertThat(surfaceRequest!!.resolution).isEqualTo(expectedResolution)

                // Clean-up.
                detachAndRemoveUseCases(videoCapture)
            }
    }

    @Test
    fun addUseCases_cameraIsUptime_requestIsUptime() {
        testTimebase(cameraTimebase = Timebase.UPTIME, expectedTimebase = Timebase.UPTIME)
    }

    @Test
    fun addUseCases_cameraIsRealtime_requestIsUptime() {
        testTimebase(cameraTimebase = Timebase.REALTIME, expectedTimebase = Timebase.UPTIME)
    }

    @Test
    fun addUseCasesWithoutCameraTransform_cameraIsRealtime_requestIsRealtime() {
        testTimebase(
            cameraTimebase = Timebase.REALTIME,
            expectedTimebase = Timebase.REALTIME,
            hasTransform = false,
        )
    }

    @Test
    fun addUseCasesWithSurfaceProcessor_cameraIsUptime_requestIsUptime() {
        testTimebase(
            effect = createFakeEffect(),
            cameraTimebase = Timebase.UPTIME,
            expectedTimebase = Timebase.UPTIME,
        )
    }

    @Test
    fun addUseCasesWithSurfaceProcessor_cameraIsRealtime_requestIsRealtime() {
        testTimebase(
            effect = createFakeEffect(),
            cameraTimebase = Timebase.REALTIME,
            expectedTimebase = Timebase.REALTIME,
        )
    }

    private fun testTimebase(
        effect: CameraEffect? = null,
        cameraTimebase: Timebase,
        expectedTimebase: Timebase,
        hasTransform: Boolean = true,
    ) {
        // Arrange.
        setupCamera(timebase = cameraTimebase, hasTransform = hasTransform)
        createCameraUseCaseAdapter()

        var timebase: Timebase? = null
        val videoOutput = createVideoOutput(surfaceRequestListener = { _, tb -> timebase = tb })
        effect?.apply { cameraUseCaseAdapter.effects = listOf(this) }
        val videoCapture = createVideoCapture(videoOutput)

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        assertThat(timebase).isEqualTo(expectedTimebase)
    }

    @Test
    fun addUseCases_withNullMediaSpec_throwException() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()

        val videoOutput = createVideoOutput(mediaSpec = null)
        val videoCapture = createVideoCapture(videoOutput)

        // Assert.
        assertThrows(CameraUseCaseAdapter.CameraException::class.java) {
            // Act.
            addAndAttachUseCases(videoCapture)
        }
    }

    @Test
    fun addUseCases_onValidateConfigFailed_throwException() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()

        val videoOutput =
            createVideoOutput(
                onValidateConfigException = IllegalArgumentException("onValidateConfigFailed")
            )
        val videoCapture = createVideoCapture(videoOutput)

        // Assert.
        assertThrows(CameraUseCaseAdapter.CameraException::class.java) {
            // Act.
            addAndAttachUseCases(videoCapture)
        }
    }

    @Test
    fun addUseCases_dynamicRangeNotSupportedByVideoOutput_throwException() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()
        val videoOutput =
            createVideoOutput(
                videoCapabilities =
                    createVideoCapabilitiesWithDynamicRanges(
                        setOf(DynamicRange.SDR, DynamicRange.HLG_10_BIT)
                    )
            )
        val videoCapture =
            createVideoCapture(videoOutput, dynamicRange = DynamicRange.DOLBY_VISION_10_BIT)

        // Assert.
        val exception =
            assertThrows(CameraUseCaseAdapter.CameraException::class.java) {
                // Act.
                addAndAttachUseCases(videoCapture)
            }
        assertThat(exception.cause).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(exception.cause!!.message).contains("is not supported by the VideoOutput")
    }

    @Test
    fun addUseCases_hdrUnspecifiedNotSupportedByVideoOutput_throwException() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()
        val videoOutput =
            createVideoOutput(
                videoCapabilities =
                    createVideoCapabilitiesWithDynamicRanges(setOf(DynamicRange.SDR))
            )
        val videoCapture =
            createVideoCapture(videoOutput, dynamicRange = DynamicRange.HDR_UNSPECIFIED_10_BIT)

        // Assert.
        val exception =
            assertThrows(CameraUseCaseAdapter.CameraException::class.java) {
                // Act.
                addAndAttachUseCases(videoCapture)
            }
        assertThat(exception.cause).isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun addUseCases_hdrOnlyMimeTypeWithDefaultDynamicRange_throwException() {
        // Arrange: the video MIME type only supports Dolby Vision, and the default dynamic range
        // (SDR) is requested.
        setupCamera()
        createCameraUseCaseAdapter()
        val videoOutput =
            createVideoOutput(
                mediaSpec = createMediaSpec(videoMimeType = MIMETYPE_VIDEO_DOLBY_VISION),
                videoCapabilities =
                    createVideoCapabilitiesWithDynamicRanges(
                        setOf(DynamicRange.DOLBY_VISION_10_BIT)
                    ),
            )
        val videoCapture = createVideoCapture(videoOutput)

        // Assert.
        val exception =
            assertThrows(CameraUseCaseAdapter.CameraException::class.java) {
                // Act.
                addAndAttachUseCases(videoCapture)
            }
        assertThat(exception.cause).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(exception.cause!!.message).contains("is not supported by the VideoOutput")
    }

    @Test
    fun addUseCases_dynamicRangeSupportedByMimeType_doesNotThrow() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()
        val videoOutput =
            createVideoOutput(
                mediaSpec = createMediaSpec(videoMimeType = MIMETYPE_VIDEO_DOLBY_VISION),
                videoCapabilities =
                    createVideoCapabilitiesWithDynamicRanges(
                        setOf(DynamicRange.DOLBY_VISION_10_BIT)
                    ),
            )
        val videoCapture =
            createVideoCapture(videoOutput, dynamicRange = DynamicRange.DOLBY_VISION_10_BIT)

        // Act & Assert: no exception.
        addAndAttachUseCases(videoCapture)
    }

    @Test
    fun addUseCases_resolutionSelectorSet_throwsWhenDynamicRangeNotSupportedByVideoOutput() {
        // Arrange: the requested HDR10 is not supported by the VideoOutput. The quality-based
        // resolution selection is skipped since a ResolutionSelector is set.
        setupCamera()
        createCameraUseCaseAdapter()
        val videoOutput =
            createVideoOutput(
                videoCapabilities =
                    createVideoCapabilitiesWithDynamicRanges(
                        setOf(DynamicRange.SDR, DynamicRange.HLG_10_BIT)
                    )
            )
        val videoCapture =
            createVideoCapture(
                videoOutput,
                dynamicRange = DynamicRange.HDR10_10_BIT,
                resolutionSelector = ResolutionSelector.Builder().build(),
            )

        // Assert.
        val exception =
            assertThrows(CameraUseCaseAdapter.CameraException::class.java) {
                // Act.
                addAndAttachUseCases(videoCapture)
            }
        assertThat(exception.cause).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(exception.cause!!.message).contains("is not supported by the VideoOutput")
    }

    @Test
    fun addUseCases_videoOutputReportsNoDynamicRange_doesNotThrow() {
        // Arrange: e.g. a custom VideoOutput that doesn't provide VideoCapabilities.
        setupCamera()
        createCameraUseCaseAdapter()
        val videoOutput = createVideoOutput(videoCapabilities = VideoCapabilities.EMPTY)
        val videoCapture = createVideoCapture(videoOutput)

        // Act & Assert: no exception.
        addAndAttachUseCases(videoCapture)
    }

    @Test
    fun addUseCases_setsSupportedDynamicRangesOfVideoOutput() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()
        val videoOutput =
            createVideoOutput(
                videoCapabilities =
                    createVideoCapabilitiesWithDynamicRanges(
                        setOf(DynamicRange.SDR, DynamicRange.HLG_10_BIT)
                    )
            )
        val videoCapture =
            createVideoCapture(videoOutput, dynamicRange = DynamicRange.HDR_UNSPECIFIED_10_BIT)

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert: an unspecified dynamic range can only be resolved within the dynamic ranges
        // supported by the VideoOutput.
        assertThat((videoCapture.currentConfig as ImageInputConfig).supportedDynamicRanges)
            .containsExactly(DynamicRange.SDR, DynamicRange.HLG_10_BIT)
    }

    @Test
    fun addUseCases_videoOutputReportsNoDynamicRange_supportedDynamicRangesNotSet() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()
        val videoOutput = createVideoOutput(videoCapabilities = VideoCapabilities.EMPTY)
        val videoCapture = createVideoCapture(videoOutput)

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        assertThat((videoCapture.currentConfig as ImageInputConfig).supportedDynamicRanges).isNull()
    }

    @Test
    fun addUseCases_unsupportedMimeTypeInRecorder_throwException() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()

        // AVC is in the Recorder's static allowlist, so the Builder check passes.
        val videoMime = MIMETYPE_VIDEO_AVC
        val recorder = Recorder.Builder().setVideoMimeType(videoMime).build()
        val videoCapture = VideoCapture.withOutput(recorder)

        // Assert.
        val exception =
            assertThrows(CameraUseCaseAdapter.CameraException::class.java) {
                // Act.
                addAndAttachUseCases(videoCapture)
            }
        assertThat(exception.cause).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(exception.cause!!.message)
            .isEqualTo("The requested video MIME type $videoMime is not supported by this device.")
    }

    @Test
    fun setQualitySelector_sameResolutionAsQualitySelector() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()

        // Camera 0 support 2160P(UHD) and 720P(HD)
        arrayOf(UHD, HD, HIGHEST, LOWEST).forEach { quality ->
            val resolution = CAMERA_0_QUALITY_SIZE[quality]!!
            setSuggestedStreamSpec(resolution)

            val videoOutput =
                createVideoOutput(
                    mediaSpec = createMediaSpec(qualitySelector = QualitySelector.from(quality))
                )
            val videoCapture = createVideoCapture(videoOutput)

            // Act.
            addAndAttachUseCases(videoCapture)

            // Assert.
            assertThat(videoCapture.attachedSurfaceResolution).isEqualTo(resolution)

            // Clean up.
            detachAndRemoveUseCases(videoCapture)
        }
    }

    @Test
    fun setQualitySelector_sameCustomOrderedResolutions() {
        // Arrange.
        setupCamera(profiles = FULL_QUALITY_PROFILES_MAP)
        createCameraUseCaseAdapter()
        setSuggestedStreamSpec(StreamSpec.builder(RESOLUTION_480P).build())

        val videoOutput =
            createVideoOutput(
                mediaSpec =
                    createMediaSpec(
                        qualitySelector =
                            QualitySelector.fromOrderedList(
                                listOf(
                                    UHD, // 2160P
                                    SD, // 480P
                                    HD, // 720P
                                    FHD, // 1080P
                                )
                            )
                    ),
                videoCapabilities = FULL_QUALITY_VIDEO_CAPABILITIES,
                profilesResolver = FULL_QUALITY_PROFILES_RESOLVER,
            )
        val videoCapture = createVideoCapture(videoOutput)

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        assertCustomOrderedResolutions(
            videoCapture,
            RESOLUTION_2160P,
            RESOLUTION_480P,
            RESOLUTION_720P,
            RESOLUTION_1080P,
        )
        assertThat(videoCapture.attachedSurfaceResolution).isEqualTo(RESOLUTION_480P)
    }

    @Test
    fun setAspectRatio_4by3() {
        // Arrange.
        setupCamera(profiles = FULL_QUALITY_PROFILES_MAP)
        createCameraUseCaseAdapter()

        val videoOutput =
            createVideoOutput(
                mediaSpec =
                    createMediaSpec(
                        qualitySelector = QualitySelector.fromOrderedList(listOf(UHD, FHD, HD, SD)),
                        aspectRatio = RATIO_4_3,
                    ),
                videoCapabilities = FULL_QUALITY_VIDEO_CAPABILITIES,
                profilesResolver = FULL_QUALITY_PROFILES_RESOLVER,
            )
        val videoCapture = createVideoCapture(videoOutput)

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        assertCustomOrderedResolutions(
            videoCapture,
            // UHD
            Size(3120, 2340),
            Size(4000, 3000),
            // FHD
            Size(1440, 1080),
            // HD
            Size(960, 720),
            Size(1280, 960),
            // SD
            RESOLUTION_VGA,
        )
    }

    @Test
    fun setAspectRatio_16by9() {
        // Arrange.
        setupCamera(profiles = FULL_QUALITY_PROFILES_MAP)
        createCameraUseCaseAdapter()

        val videoOutput =
            createVideoOutput(
                mediaSpec =
                    createMediaSpec(
                        qualitySelector = QualitySelector.fromOrderedList(listOf(UHD, FHD, HD, SD)),
                        aspectRatio = RATIO_16_9,
                    ),
                videoCapabilities = FULL_QUALITY_VIDEO_CAPABILITIES,
                profilesResolver = FULL_QUALITY_PROFILES_RESOLVER,
            )
        val videoCapture = createVideoCapture(videoOutput)

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        assertCustomOrderedResolutions(
            videoCapture,
            // UHD
            RESOLUTION_2160P,
            // FHD
            RESOLUTION_1080P,
            // HD
            RESOLUTION_720P,
            // SD
            Size(736, 412),
            Size(864, 480),
            Size(640, 360),
        )
    }

    @Test
    fun setAspectRatio_highSpeed4by3() {
        // Arrange.
        setupCamera(profiles = HIGH_SPEED_FULL_QUALITY_PROFILES_MAP)
        createCameraUseCaseAdapter()

        val videoOutput =
            createVideoOutput(
                mediaSpec =
                    createMediaSpec(
                        qualitySelector = QualitySelector.fromOrderedList(listOf(UHD, FHD, HD, SD)),
                        aspectRatio = RATIO_4_3,
                    ),
                videoCapabilities = HIGH_SPEED_FULL_QUALITY_VIDEO_CAPABILITIES,
                profilesResolver = HIGH_SPEED_FULL_QUALITY_PROFILES_RESOLVER,
            )
        val videoCapture = createVideoCapture(videoOutput, sessionType = SESSION_TYPE_HIGH_SPEED)

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        assertCustomOrderedResolutions(
            videoCapture,
            // UHD
            Size(3120, 2340),
            Size(4000, 3000),
            // FHD
            Size(1440, 1080),
            // HD
            Size(960, 720),
            Size(1280, 960),
            // SD
            RESOLUTION_VGA,
        )
    }

    @Test
    fun setAspectRatio_highSpeed16by9() {
        // Arrange.
        setupCamera(profiles = HIGH_SPEED_FULL_QUALITY_PROFILES_MAP)
        createCameraUseCaseAdapter()

        val videoOutput =
            createVideoOutput(
                mediaSpec =
                    createMediaSpec(
                        qualitySelector = QualitySelector.fromOrderedList(listOf(UHD, FHD, HD, SD)),
                        aspectRatio = RATIO_16_9,
                    ),
                videoCapabilities = HIGH_SPEED_FULL_QUALITY_VIDEO_CAPABILITIES,
                profilesResolver = HIGH_SPEED_FULL_QUALITY_PROFILES_RESOLVER,
            )
        val videoCapture = createVideoCapture(videoOutput, sessionType = SESSION_TYPE_HIGH_SPEED)

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        assertCustomOrderedResolutions(
            videoCapture,
            // UHD
            RESOLUTION_2160P,
            // FHD
            RESOLUTION_1080P,
            // HD
            RESOLUTION_720P,
            // SD
            Size(736, 412),
            Size(864, 480),
            Size(640, 360),
        )
    }

    @Test
    fun filterOutEncoderUnsupportedResolutions() {
        // Arrange.
        val profileMap =
            mapOf(
                QUALITY_HIGH to PROFILES_720P,
                QUALITY_720P to PROFILES_720P,
                QUALITY_LOW to PROFILES_720P,
            )
        // Arrange: camera supported resolutions are
        // 1360x1020(4:3), 1280x960(4:3), 1280x720(16:9), 960x720(4:3).
        setupCamera(
            profiles = profileMap,
            supportedResolutions =
                mapOf(
                    INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE to
                        listOf(
                            /*HD:4:3*/ Size(1360, 1020),
                            Size(1280, 960),
                            Size(960, 720),
                            /*HD:16:9*/ Size(1280, 720),
                        )
                ),
        )
        createCameraUseCaseAdapter()

        // Arrange: set 4:3 aspect ratio.
        // 1360x1020, 1280x960, 960x720 should be candidates of custom resolutions.
        val profilesResolver = createFakeEncoderProfilesResolver(profileMap = profileMap)
        val videoCapabilities = createFakeVideoCapabilities(profilesResolver = profilesResolver)
        val videoOutput =
            createVideoOutput(
                mediaSpec =
                    createMediaSpec(
                        qualitySelector = QualitySelector.from(HD),
                        aspectRatio = RATIO_4_3,
                    ),
                videoCapabilities = videoCapabilities,
                profilesResolver = profilesResolver,
            )
        // Arrange: encoder max supported size is 1280x720.
        val videoCapture =
            createVideoCapture(
                videoOutput,
                dynamicRange = DynamicRange.SDR,
                videoEncoderInfoFinder = { _ ->
                    FakeVideoEncoderInfo(
                        supportedWidths = Range.create(2, 1280),
                        supportedHeights = Range.create(2, 720),
                    )
                },
            )

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert: the largest encoder supported size is 1280x720.
        // 960x720, 1280x960, 1360x1020 are candidates of custom resolutions.
        // 1280x960 and 1360x1020 should be filtered out.
        assertCustomOrderedResolutions(videoCapture, Size(960, 720))
    }

    @Test
    fun filterOutEncoderUnsupportedResolutions_dynamicRangeIsNotFullySpecified() {
        // Arrange: create HD SDR VideoProfile.
        val videoProfileHdSdr =
            createFakeVideoProfileProxy(
                RESOLUTION_720P,
                videoMediaType = MIMETYPE_VIDEO_AVC,
                videoBitDepth = EncoderProfilesProxy.VideoProfileProxy.BIT_DEPTH_8,
                videoHdrFormat = EncoderProfiles.VideoProfile.HDR_NONE,
            )
        // Arrange: create HD HLG10 VideoProfile.
        val videoProfileHdHlg10 =
            createFakeVideoProfileProxy(
                RESOLUTION_720P,
                videoMediaType = MIMETYPE_VIDEO_HEVC,
                videoBitDepth = EncoderProfilesProxy.VideoProfileProxy.BIT_DEPTH_10,
                videoHdrFormat = EncoderProfiles.VideoProfile.HDR_HLG,
            )
        // Arrange: create HD HDR10 VideoProfile.
        val videoProfileHdHdr10 =
            createFakeVideoProfileProxy(
                RESOLUTION_720P,
                videoMediaType = MIMETYPE_VIDEO_AV1,
                videoBitDepth = EncoderProfilesProxy.VideoProfileProxy.BIT_DEPTH_10,
                videoHdrFormat = EncoderProfiles.VideoProfile.HDR_HDR10,
            )
        // Arrange: create HD EncoderProfiles.
        val audioProfile = createFakeAudioProfileProxy()
        val durationSeconds = 20
        val outputFormat = WEBM
        val profilesHd =
            EncoderProfilesProxy.ImmutableEncoderProfilesProxy.create(
                durationSeconds,
                outputFormat,
                listOf(audioProfile),
                listOf(videoProfileHdSdr, videoProfileHdHlg10, videoProfileHdHdr10),
            )
        // Arrange: create profile map.
        val profileMap =
            mapOf(QUALITY_HIGH to profilesHd, QUALITY_720P to profilesHd, QUALITY_LOW to profilesHd)
        // Arrange: camera supported resolutions are
        // 1360x1020(4:3), 1280x960(4:3), 1280x720(16:9), 960x720(4:3).
        setupCamera(
            profiles = profileMap,
            supportedResolutions =
                mapOf(
                    INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE to
                        listOf(
                            /*HD:4:3*/ Size(1360, 1020),
                            Size(1280, 960),
                            Size(960, 720),
                            /*HD:16:9*/ Size(1280, 720),
                        )
                ),
        )
        createCameraUseCaseAdapter()

        // Arrange: set 4:3 aspect ratio.
        // 1360x1020, 1280x960, 960x720 should be candidates of custom resolutions.
        val profilesResolver =
            createFakeEncoderProfilesResolver(
                profileMap = profileMap,
                supportedDynamicRanges =
                    setOf(DynamicRange.SDR, DynamicRange.HLG_10_BIT, DynamicRange.HDR10_10_BIT),
            )
        val videoCapabilities = createFakeVideoCapabilities(profilesResolver)
        val videoOutput =
            createVideoOutput(
                mediaSpec =
                    createMediaSpec(
                        qualitySelector = QualitySelector.from(HD),
                        aspectRatio = RATIO_4_3,
                    ),
                videoCapabilities = videoCapabilities,
                profilesResolver = profilesResolver,
            )
        // Arrange: set HDR_UNSPECIFIED_10_BIT and HDR encoder max supported size 1280x960
        val videoCapture =
            createVideoCapture(
                videoOutput,
                dynamicRange = DynamicRange.HDR_UNSPECIFIED_10_BIT,
                videoEncoderInfoFinder = { mimeType ->
                    when (mimeType) {
                        MIMETYPE_VIDEO_AVC -> { // SDR: H263
                            FakeVideoEncoderInfo(
                                supportedWidths = Range.create(2, 1920),
                                supportedHeights = Range.create(2, 1080),
                            )
                        }
                        MIMETYPE_VIDEO_HEVC -> { // HLG10: H264
                            FakeVideoEncoderInfo(
                                supportedWidths = Range.create(2, 1280),
                                supportedHeights = Range.create(2, 720),
                            )
                        }
                        MIMETYPE_VIDEO_AV1 -> { // HDR10: HEVC
                            FakeVideoEncoderInfo(
                                supportedWidths = Range.create(2, 1280),
                                supportedHeights = Range.create(2, 960),
                            )
                        }
                        else -> {
                            throw AssertionError("Unknown mimeType: $mimeType")
                        }
                    }
                },
            )

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert: the largest encoder supported size is 1280x960.
        // 960x720, 1280x960, 1360x1020 are candidates of custom resolutions.
        // 1360x1020 should be filtered out.
        assertCustomOrderedResolutions(videoCapture, Size(960, 720), Size(1280, 960))
    }

    @Test
    fun adjustInvalidResolution() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()
        setSuggestedStreamSpec(StreamSpec.builder(Size(639, 479)).build())

        val videoOutput = createVideoOutput()
        val videoCapture =
            createVideoCapture(
                videoOutput,
                videoEncoderInfoFinder = {
                    createVideoEncoderInfo(widthAlignment = 16, heightAlignment = 16)
                },
            )
        cameraUseCaseAdapter.effects = listOf(createFakeEffect())

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        assertThat(rectToSize(videoCapture.cropRect!!)).isEqualTo(Size(624, 464))
    }

    @Test
    fun setQualitySelector_notSupportedQuality_throwException() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()

        // Camera 0 support 2160P(UHD) and 720P(HD)
        val videoOutput =
            createVideoOutput(
                mediaSpec = createMediaSpec(qualitySelector = QualitySelector.from(FHD))
            )
        val videoCapture = createVideoCapture(videoOutput)

        // Assert.
        assertThrows(CameraUseCaseAdapter.CameraException::class.java) {
            // Act.
            addAndAttachUseCases(videoCapture)
        }
    }

    @Test
    fun noSupportedQuality_supportedResolutionsIsNotSet() {
        // Arrange.
        setupCamera(profiles = emptyMap())
        createCameraUseCaseAdapter()

        val videoOutput =
            createVideoOutput(
                mediaSpec = createMediaSpec(qualitySelector = QualitySelector.from(UHD))
            )
        val videoCapture = createVideoCapture(videoOutput)

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        val supportedResolutionPairs =
            videoCapture.currentConfig.retrieveOption(
                ImageOutputConfig.OPTION_SUPPORTED_RESOLUTIONS,
                null,
            )
        assertThat(supportedResolutionPairs).isNull()
    }

    @Test
    fun removeUseCases_receiveResultOfSurfaceRequest() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()

        var surfaceResult: SurfaceRequest.Result? = null
        val videoOutput = createVideoOutput { surfaceRequest, _ ->
            val surfaceTexture = SurfaceTexture(0).also { surfaceTexturesToRelease.add(it) }
            val surface = Surface(surfaceTexture).also { surfacesToRelease.add(it) }
            surfaceRequest.provideSurface(surface, directExecutor()) { surfaceResult = it }
        }
        val videoCapture = createVideoCapture(videoOutput)

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        // Surface is in use, should not receive any result.
        assertThat(surfaceResult).isNull()

        // Act.
        cameraUseCaseAdapter.removeUseCases(listOf(videoCapture))

        // Assert.
        assertThat(surfaceResult!!.resultCode)
            .isEqualTo(SurfaceRequest.Result.RESULT_SURFACE_USED_SUCCESSFULLY)
    }

    @Test
    fun detachUseCases_receiveResultOfSurfaceRequest() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()

        var surfaceResult: SurfaceRequest.Result? = null
        val videoOutput = createVideoOutput { surfaceRequest, _ ->
            val surfaceTexture = SurfaceTexture(0).also { surfaceTexturesToRelease.add(it) }
            val surface = Surface(surfaceTexture).also { surfacesToRelease.add(it) }
            surfaceRequest.provideSurface(surface, directExecutor()) { surfaceResult = it }
        }
        val videoCapture = createVideoCapture(videoOutput)

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        // Surface is in use, should not receive any result.
        assertThat(surfaceResult).isNull()

        // Act.
        cameraUseCaseAdapter.detachUseCases()

        // Assert.
        assertThat(surfaceResult!!.resultCode)
            .isEqualTo(SurfaceRequest.Result.RESULT_SURFACE_USED_SUCCESSFULLY)
    }

    @Test
    fun hasSurfaceProcessingQuirk_nodeIsNeeded() {
        // Arrange.
        setupCamera(cameraQuirks = listOf(object : SurfaceProcessingQuirk {}))
        createCameraUseCaseAdapter()

        // Act.
        val videoCapture = createVideoCapture()
        addAndAttachUseCases(videoCapture)

        // Assert.
        assertThat(videoCapture.isSurfaceProcessingEnabled()).isTrue()
    }

    @Test
    fun hasSurfaceProcessingQuirkButNoCameraTransform_nodeIsNotNeeded() {
        // Arrange.
        setupCamera(hasTransform = false, cameraQuirks = listOf(object : SurfaceProcessingQuirk {}))
        createCameraUseCaseAdapter()

        // Act.
        val videoCapture = createVideoCapture()
        addAndAttachUseCases(videoCapture)

        // Assert.
        assertThat(videoCapture.isSurfaceProcessingEnabled()).isFalse()
    }

    @Test
    fun surfaceProcessingForceEnabled_nodeIsNeeded() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()

        // Act.
        val videoCapture = createVideoCapture(isSurfaceProcessingForceEnabled = true)
        addAndAttachUseCases(videoCapture)

        // Assert.
        assertThat(videoCapture.isSurfaceProcessingEnabled()).isTrue()
    }

    @Test
    fun hasCameraSurfaceProcessingQuirk_withTrueFlag() {
        // Arrange.
        setupCamera()
        cameraInfo.addCameraQuirk(
            object : SurfaceProcessingQuirk {
                override fun workaroundBySurfaceProcessing(): Boolean {
                    return true
                }
            }
        )
        createCameraUseCaseAdapter()

        // Act.
        val videoCapture = createVideoCapture(createVideoOutput())
        addAndAttachUseCases(videoCapture)

        // Assert.
        assertThat(videoCapture.isSurfaceProcessingEnabled()).isTrue()
    }

    @Test
    fun hasCameraSurfaceProcessingQuirk_withFalseFlag() {
        // Arrange.
        setupCamera()
        cameraInfo.addCameraQuirk(
            object : SurfaceProcessingQuirk {
                override fun workaroundBySurfaceProcessing(): Boolean {
                    return false
                }
            }
        )
        createCameraUseCaseAdapter()

        // Act.
        val videoCapture = createVideoCapture(createVideoOutput())
        addAndAttachUseCases(videoCapture)

        // Assert.
        assertThat(videoCapture.isSurfaceProcessingEnabled()).isFalse()
    }

    @Test
    fun defaultDynamicRangeIsSdr() {
        val videoCapture = createVideoCapture()
        assertThat(videoCapture.dynamicRange).isEqualTo(DynamicRange.SDR)
    }

    @Test
    fun canSetDynamicRange() {
        val videoCapture = createVideoCapture(dynamicRange = DynamicRange.HDR_UNSPECIFIED_10_BIT)
        assertThat(videoCapture.dynamicRange).isEqualTo(DynamicRange.HDR_UNSPECIFIED_10_BIT)
    }

    @Test
    fun defaultMirrorModeIsOff() {
        val videoCapture = createVideoCapture()
        assertThat(videoCapture.mirrorMode).isEqualTo(MIRROR_MODE_OFF)
    }

    @Test
    fun canGetSetMirrorMode() {
        val videoCapture = createVideoCapture(mirrorMode = MIRROR_MODE_ON_FRONT_ONLY)
        assertThat(videoCapture.mirrorMode).isEqualTo(MIRROR_MODE_ON_FRONT_ONLY)
    }

    @Test
    fun setMirrorMode_nodeIsNeeded() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()

        // Act.
        val videoCapture = createVideoCapture(mirrorMode = MIRROR_MODE_ON)
        addAndAttachUseCases(videoCapture)

        // Assert.
        assertThat(videoCapture.isSurfaceProcessingEnabled()).isTrue()
    }

    @Test
    fun setMirrorMode_noCameraTransform_nodeIsNotNeeded() {
        // Arrange.
        setupCamera(hasTransform = false)
        createCameraUseCaseAdapter()

        // Act.
        val videoCapture = createVideoCapture(mirrorMode = MIRROR_MODE_ON)
        addAndAttachUseCases(videoCapture)

        // Assert: the input stream should already be mirrored.
        assertThat(videoCapture.isSurfaceProcessingEnabled()).isFalse()
    }

    @Test
    fun setMirrorMode_mirrorModeIsChanged() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()
        val videoCapture = createVideoCapture(mirrorMode = MIRROR_MODE_OFF)
        addAndAttachUseCases(videoCapture)
        assertThat(videoCapture.mirrorMode).isEqualTo(MIRROR_MODE_OFF)
        assertThat(videoCapture.isSurfaceProcessingEnabled()).isFalse()

        // Act.
        videoCapture.mirrorMode = MIRROR_MODE_ON

        // Assert.
        assertThat(videoCapture.mirrorMode).isEqualTo(MIRROR_MODE_ON)
        assertThat(videoCapture.isSurfaceProcessingEnabled()).isTrue()
    }

    @Test
    fun activeVideoCaptureMirrorModeChange_transitionsSourceStateToConfiguring() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()
        val videoOutput = createVideoOutput()
        val videoCapture = createVideoCapture(videoOutput = videoOutput)
        addAndAttachUseCases(videoCapture)

        // Clear any initial calls during setup
        videoOutput.sourceStateCalls.clear()

        // Act: change mirror mode dynamically
        videoCapture.mirrorMode = MIRROR_MODE_ON

        // Assert: verify that CONFIGURING was passed to onSourceStateChanged on the video output!
        assertThat(videoOutput.sourceStateCalls).contains(VideoOutput.SourceState.CONFIGURING)
    }

    @Test
    fun setTargetRotationInBuilder_rotationIsChanged() {
        // Act.
        val videoCapture = createVideoCapture(targetRotation = Surface.ROTATION_180)

        // Assert.
        assertThat(videoCapture.targetRotation).isEqualTo(Surface.ROTATION_180)
    }

    @Test
    fun setTargetRotation_rotationIsChanged() {
        // Arrange.
        val videoCapture = createVideoCapture()

        // Act.
        videoCapture.targetRotation = Surface.ROTATION_180

        // Assert.
        assertThat(videoCapture.targetRotation).isEqualTo(Surface.ROTATION_180)
    }

    @Test
    fun setTargetRotationWithEffect_rotationChangesOnSurfaceEdge() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()
        val videoCapture = createVideoCapture()
        cameraUseCaseAdapter.effects = listOf(createFakeEffect())
        addAndAttachUseCases(videoCapture)

        // Act: update target rotation
        videoCapture.targetRotation = Surface.ROTATION_0
        shadowOf(Looper.getMainLooper()).idle()
        // Assert that the rotation of the SettableFuture is updated based on ROTATION_0.
        assertThat(videoCapture.cameraEdge!!.rotationDegrees).isEqualTo(0)

        // Act: update target rotation again.
        videoCapture.targetRotation = Surface.ROTATION_180
        shadowOf(Looper.getMainLooper()).idle()
        // Assert: the rotation of the SettableFuture is updated based on ROTATION_90.
        assertThat(videoCapture.cameraEdge!!.rotationDegrees).isEqualTo(180)
    }

    @Test
    fun setTargetRotationWithEffectOnBackground_rotationChangesOnSurfaceEdge() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()
        val videoCapture = createVideoCapture()
        cameraUseCaseAdapter.effects = listOf(createFakeEffect())
        addAndAttachUseCases(videoCapture)
        val backgroundHandler = createBackgroundHandler()

        // Act: update target rotation
        backgroundHandler.post { videoCapture.targetRotation = Surface.ROTATION_0 }
        shadowOf(backgroundHandler.looper).idle()
        shadowOf(Looper.getMainLooper()).idle()
        // Assert that the rotation of the SettableFuture is updated based on ROTATION_0.
        assertThat(videoCapture.cameraEdge!!.rotationDegrees).isEqualTo(0)

        // Act: update target rotation again.
        backgroundHandler.post { videoCapture.targetRotation = Surface.ROTATION_180 }
        shadowOf(backgroundHandler.looper).idle()
        shadowOf(Looper.getMainLooper()).idle()
        // Assert: the rotation of the SettableFuture is updated based on ROTATION_90.
        assertThat(videoCapture.cameraEdge!!.rotationDegrees).isEqualTo(180)
    }

    @Test
    fun addUseCases_transformationInfoUpdated() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()
        val listener = mock(SurfaceRequest.TransformationInfoListener::class.java)
        val videoOutput =
            createVideoOutput(
                surfaceRequestListener = { surfaceRequest, _ ->
                    surfaceRequest.setTransformationInfoListener(directExecutor(), listener)
                }
            )

        val videoCapture = createVideoCapture(videoOutput)

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        verify(listener).onTransformationInfoUpdate(any())
    }

    // Test setTargetRotation with common back and front camera properties and various conditions.
    @Test
    fun setTargetRotation_backCameraInitial0_transformationInfoUpdated() {
        testSetTargetRotation_transformationInfoUpdated(
            lensFacing = LENS_FACING_BACK,
            sensorRotationDegrees = 90,
            initialTargetRotation = Surface.ROTATION_0,
        )
    }

    @Test
    fun setTargetRotation_backCameraInitial0MirrorOn_transformationInfoUpdated() {
        testSetTargetRotation_transformationInfoUpdated(
            lensFacing = LENS_FACING_BACK,
            sensorRotationDegrees = 90,
            initialTargetRotation = Surface.ROTATION_0,
            mirrorMode = MIRROR_MODE_ON,
        )
    }

    @Test
    fun setTargetRotation_backCameraInitial0NoCameraTransform_transformationInfoUpdated() {
        testSetTargetRotation_transformationInfoUpdated(
            lensFacing = LENS_FACING_BACK,
            sensorRotationDegrees = 90,
            hasCameraTransform = false,
            initialTargetRotation = Surface.ROTATION_0,
        )
    }

    @Test
    fun setTargetRotation_backCameraInitial0NoCameraTransformMirrorOn_transformationInfoUpdated() {
        testSetTargetRotation_transformationInfoUpdated(
            lensFacing = LENS_FACING_BACK,
            sensorRotationDegrees = 90,
            hasCameraTransform = false,
            initialTargetRotation = Surface.ROTATION_0,
            mirrorMode = MIRROR_MODE_ON,
        )
    }

    @Test
    fun setTargetRotation_backCameraInitial90_transformationInfoUpdated() {
        testSetTargetRotation_transformationInfoUpdated(
            lensFacing = LENS_FACING_BACK,
            sensorRotationDegrees = 90,
            initialTargetRotation = Surface.ROTATION_90,
        )
    }

    @Test
    fun setTargetRotation_frontCameraInitial0_transformationInfoUpdated() {
        testSetTargetRotation_transformationInfoUpdated(
            lensFacing = LENS_FACING_FRONT,
            sensorRotationDegrees = 270,
            initialTargetRotation = Surface.ROTATION_0,
        )
    }

    @Test
    fun setTargetRotation_frontCameraInitial0MirrorOn_transformationInfoUpdated() {
        testSetTargetRotation_transformationInfoUpdated(
            lensFacing = LENS_FACING_FRONT,
            sensorRotationDegrees = 270,
            initialTargetRotation = Surface.ROTATION_0,
            mirrorMode = MIRROR_MODE_ON,
        )
    }

    @Test
    fun setTargetRotation_frontCameraInitial90_transformationInfoUpdated() {
        testSetTargetRotation_transformationInfoUpdated(
            lensFacing = LENS_FACING_FRONT,
            sensorRotationDegrees = 270,
            initialTargetRotation = Surface.ROTATION_90,
        )
    }

    @Test
    fun setTargetRotation_withEffectBackCameraInitial0_transformationInfoUpdated() {
        testSetTargetRotation_transformationInfoUpdated(
            lensFacing = LENS_FACING_BACK,
            sensorRotationDegrees = 90,
            effect = createFakeEffect(),
            initialTargetRotation = Surface.ROTATION_0,
        )
    }

    @Test
    fun setTargetRotation_withEffectBackCameraInitial90_transformationInfoUpdated() {
        testSetTargetRotation_transformationInfoUpdated(
            lensFacing = LENS_FACING_BACK,
            sensorRotationDegrees = 90,
            effect = createFakeEffect(),
            initialTargetRotation = Surface.ROTATION_90,
        )
    }

    @Test
    fun setTargetRotation_withEffectFrontCameraInitial0_transformationInfoUpdated() {
        testSetTargetRotation_transformationInfoUpdated(
            lensFacing = LENS_FACING_FRONT,
            sensorRotationDegrees = 270,
            effect = createFakeEffect(),
            initialTargetRotation = Surface.ROTATION_90,
        )
    }

    @Test
    fun setTargetRotation_withEffectFrontCameraInitial90_transformationInfoUpdated() {
        testSetTargetRotation_transformationInfoUpdated(
            lensFacing = LENS_FACING_FRONT,
            sensorRotationDegrees = 270,
            effect = createFakeEffect(),
            initialTargetRotation = Surface.ROTATION_90,
        )
    }

    @Test
    fun suggestedStreamSpecFrameRate_isPropagatedToSurfaceRequest() {
        // [24, 24] is what will be chosen by the stream spec. By setting the target to another
        // value, this ensures the SurfaceRequest is getting what comes from the stream spec rather
        // than just from the target.
        testSurfaceRequestContainsExpected(
            targetFrameRate = FRAME_RATE_RANGE_FIXED_30,
            expectedFrameRate = FRAME_RATE_RANGE_FIXED_24,
        )
    }

    @Test
    fun unspecifiedStreamSpecFrameRate_sendsDefaultFrameRateToSurfaceRequest() {
        // Currently we assume a fixed [30, 30] for VideoCapture since that is typically the fixed
        // frame rate that most devices will choose for a video template. In the future we may
        // try to query the device for this default frame rate.
        testSurfaceRequestContainsExpected(expectedFrameRate = FRAME_RATE_RANGE_FIXED_30)
    }

    @Test
    fun suggestedStreamSpecDynamicRange_isPropagatedToSurfaceRequest() {
        // This ensures the dynamic range set on the VideoCapture.Builder is not just directly
        // propagated to the SurfaceRequest. It should come from the StreamSpec.
        testSurfaceRequestContainsExpected(
            requestedDynamicRange = DynamicRange.HDR_UNSPECIFIED_10_BIT,
            expectedDynamicRange = DynamicRange.HLG_10_BIT,
            videoCapabilities =
                createVideoCapabilitiesWithDynamicRanges(
                    setOf(DynamicRange.SDR, DynamicRange.HLG_10_BIT)
                ),
        )
    }

    @Test
    fun suggestedStreamSpecHlgSmpte209450_isPropagatedToSurfaceRequest() {
        testSurfaceRequestContainsExpected(
            requestedDynamicRange = DynamicRange.HLG_10_BIT_SMPTE_2094_50,
            expectedDynamicRange = DynamicRange.HLG_10_BIT_SMPTE_2094_50,
            videoCapabilities =
                createVideoCapabilitiesWithDynamicRanges(
                    setOf(DynamicRange.SDR, DynamicRange.HLG_10_BIT_SMPTE_2094_50)
                ),
        )
    }

    @Test
    fun suggestedStreamSpecSessionType_isPropagatedToSurfaceRequest() {
        testSurfaceRequestContainsExpected(
            sessionType = SESSION_TYPE_HIGH_SPEED,
            expectedSessionType = SESSION_TYPE_HIGH_SPEED,
        )
    }

    private fun testSetTargetRotation_transformationInfoUpdated(
        lensFacing: Int = LENS_FACING_BACK,
        sensorRotationDegrees: Int = 0,
        hasCameraTransform: Boolean = true,
        effect: CameraEffect? = null,
        initialTargetRotation: Int = Surface.ROTATION_0,
        mirrorMode: Int? = null,
    ) {
        // Arrange.
        setupCamera(
            lensFacing = lensFacing,
            sensorRotation = sensorRotationDegrees,
            hasTransform = hasCameraTransform,
        )
        createCameraUseCaseAdapter(lensFacing = lensFacing)
        var transformationInfo: TransformationInfo? = null
        val videoOutput =
            createVideoOutput(
                surfaceRequestListener = { surfaceRequest, _ ->
                    surfaceRequest.setTransformationInfoListener(directExecutor()) {
                        transformationInfo = it
                    }
                }
            )
        val videoCapture =
            createVideoCapture(
                videoOutput,
                targetRotation = initialTargetRotation,
                mirrorMode = mirrorMode,
            )
        val requireMirroring = videoCapture.isMirroringRequired(camera)

        // Act.
        effect?.apply { cameraUseCaseAdapter.effects = listOf(this) }
        addAndAttachUseCases(videoCapture)
        shadowOf(Looper.getMainLooper()).idle()

        // Assert.
        val videoContentDegrees: Int
        val metadataDegrees: Int
        cameraInfo.getRelativeRotation(initialTargetRotation, requireMirroring).let {
            if (videoCapture.isSurfaceProcessingEnabled()) {
                // If effect is enabled, the rotation is applied on video content but not metadata.
                videoContentDegrees = it
                metadataDegrees = 0
            } else {
                videoContentDegrees = 0
                metadataDegrees = it
            }
        }
        assertThat(transformationInfo!!.rotationDegrees).isEqualTo(metadataDegrees)

        // Act: Test all 4 rotation degrees.
        for (targetRotation in
            listOf(
                Surface.ROTATION_0,
                Surface.ROTATION_90,
                Surface.ROTATION_180,
                Surface.ROTATION_270,
            )) {
            videoCapture.targetRotation = targetRotation
            shadowOf(Looper.getMainLooper()).idle()

            // Assert.
            val requiredDegrees = cameraInfo.getRelativeRotation(targetRotation, requireMirroring)
            val expectedDegrees =
                if (videoCapture.isSurfaceProcessingEnabled()) {
                    // If effect is enabled, the rotation should eliminate the video content
                    // rotation.
                    within360(requiredDegrees - videoContentDegrees)
                } else {
                    requiredDegrees
                }
            val message =
                "lensFacing = $lensFacing" +
                    ", sensorRotationDegrees = $sensorRotationDegrees" +
                    ", initialTargetRotation = $initialTargetRotation" +
                    ", targetRotation = ${surfaceRotationToDegrees(targetRotation)}" +
                    ", effect = ${effect != null}" +
                    ", requireMirroring = $requireMirroring" +
                    ", videoContentDegrees = $videoContentDegrees" +
                    ", metadataDegrees = $metadataDegrees" +
                    ", requiredDegrees = $requiredDegrees" +
                    ", expectedDegrees = $expectedDegrees" +
                    ", transformationInfo.rotationDegrees = " +
                    transformationInfo!!.rotationDegrees
            assertWithMessage(message)
                .that(transformationInfo!!.rotationDegrees)
                .isEqualTo(expectedDegrees)
        }
    }

    @Test
    fun bindAndUnbind_surfacesPropagated() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()
        val processor = createFakeSurfaceProcessor(autoCloseSurfaceOutput = false)
        var appSurfaceReadyToRelease = false
        val videoOutput =
            createVideoOutput(
                surfaceRequestListener = { surfaceRequest, _ ->
                    val surfaceTexture = SurfaceTexture(0).also { surfaceTexturesToRelease.add(it) }
                    val surface = Surface(surfaceTexture).also { surfacesToRelease.add(it) }
                    surfaceRequest.provideSurface(surface, mainThreadExecutor()) {
                        appSurfaceReadyToRelease = true
                    }
                }
            )

        val effect = createFakeEffect(processor)
        cameraUseCaseAdapter.effects = listOf(effect)
        val videoCapture = createVideoCapture(videoOutput)

        // Act: bind and provide Surface.
        addAndAttachUseCases(videoCapture)

        // Assert: surfaceOutput received.
        assertThat(processor.surfaceOutputs).hasSize(1)
        assertThat(processor.isReleased).isFalse()
        assertThat(processor.isOutputSurfaceRequestedToClose[VIDEO_CAPTURE]).isNull()
        assertThat(processor.isInputSurfaceReleased).isFalse()
        assertThat(appSurfaceReadyToRelease).isFalse()
        // processor surface is provided to camera.
        assertThat(videoCapture.sessionConfig.surfaces[0].surface.get())
            .isEqualTo(processor.inputSurface)

        // Act: unbind.
        detachAndRemoveUseCases(videoCapture)

        // Assert: processor and processor surface is released.
        assertThat(processor.isReleased).isTrue()
        assertThat(processor.isOutputSurfaceRequestedToClose[VIDEO_CAPTURE]).isTrue()
        assertThat(processor.isInputSurfaceReleased).isTrue()
        assertThat(appSurfaceReadyToRelease).isFalse()

        // Act: close SurfaceOutput
        processor.surfaceOutputs[VIDEO_CAPTURE]!!.close()
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(appSurfaceReadyToRelease).isTrue()
    }

    @Test
    fun adjustCropRect_noAdjustment() {
        testAdjustCropRectToValidSize(
            videoEncoderInfo = createVideoEncoderInfo(widthAlignment = 8, heightAlignment = 8),
            cropRect = Rect(8, 8, 808, 608),
            expectedCropRect = Rect(8, 8, 808, 608),
        )
    }

    @Test
    fun adjustCropRect_toSmallerSize() {
        testAdjustCropRectToValidSize(
            videoEncoderInfo = createVideoEncoderInfo(widthAlignment = 8, heightAlignment = 8),
            cropRect = Rect(8, 8, 811, 608), // 803x600 -> 800x600
            expectedCropRect = Rect(9, 8, 809, 608),
        )
    }

    @Test
    fun adjustCropRect_toLargerSize() {
        testAdjustCropRectToValidSize(
            videoEncoderInfo = createVideoEncoderInfo(widthAlignment = 8, heightAlignment = 8),
            cropRect = Rect(8, 8, 805, 608), // 797x600 -> 800x600
            expectedCropRect = Rect(6, 8, 806, 608),
        )
    }

    @Test
    fun adjustCropRect_toLargerSize_fromTopLeft() {
        testAdjustCropRectToValidSize(
            videoEncoderInfo = createVideoEncoderInfo(widthAlignment = 8, heightAlignment = 8),
            cropRect = Rect(0, 0, 797, 600), // 797x600 -> 800x600
            expectedCropRect = Rect(0, 0, 800, 600),
        )
    }

    @Test
    fun adjustCropRect_toLargerSize_fromBottomRight() {
        testAdjustCropRectToValidSize(
            // Quality.HD maps to 1280x720 (4:3)
            videoEncoderInfo = createVideoEncoderInfo(widthAlignment = 8, heightAlignment = 8),
            cropRect = Rect(1280 - 797, 720 - 600, 1280, 720), // 797x600 -> 800x600
            expectedCropRect = Rect(1280 - 800, 720 - 600, 1280, 720),
        )
    }

    @Test
    fun adjustCropRect_clampBySupportedWidthsHeights() {
        testAdjustCropRectToValidSize(
            videoEncoderInfo =
                createVideoEncoderInfo(
                    widthAlignment = 8,
                    heightAlignment = 8,
                    // 1280x720 is a valid size
                    supportedWidths = Range(80, 1600),
                    supportedHeights = Range(100, 1600),
                ),
            cropRect = Rect(8, 8, 48, 48), // 40x40
            expectedCropRect = Rect(0, 0, 80, 100),
        )
    }

    @Test
    fun adjustCropRect_heightIsLongerThanWidth_notAllowSwapWidthHeight() {
        testAdjustCropRectToValidSize(
            resolution = Size(720, 1280),
            videoEncoderInfo =
                createVideoEncoderInfo(
                    canSwapWidthHeight = false,
                    widthAlignment = 8,
                    heightAlignment = 8,
                    supportedWidths = Range(8, 1280),
                    supportedHeights = Range(8, 720),
                ),
            cropRect = Rect(0, 0, 720, 1280),
            expectedCropRect = Rect(0, 280, 720, 1000), // 720x720
        )
    }

    @Test
    fun adjustCropRect_heightIsLongerThanWidth_swapWidthHeightConstraints() {
        testAdjustCropRectToValidSize(
            resolution = Size(720, 1280),
            videoEncoderInfo =
                createVideoEncoderInfo(
                    canSwapWidthHeight = true,
                    widthAlignment = 8,
                    heightAlignment = 8,
                    supportedWidths = Range(8, 1280),
                    supportedHeights = Range(8, 720),
                ),
            cropRect = Rect(0, 0, 720, 1280),
            expectedCropRect = Rect(0, 0, 720, 1280), // 720x1280
        )
    }

    @Test
    fun adjustCropRect_toSmallestDimensionChange() {
        testAdjustCropRectToValidSize(
            videoEncoderInfo = createVideoEncoderInfo(widthAlignment = 8, heightAlignment = 8),
            cropRect = Rect(8, 8, 811, 607), // 803x599 -> 800x600
            expectedCropRect = Rect(9, 7, 809, 607),
        )
    }

    @Test
    @Config(sdk = [Config.TARGET_SDK])
    fun adjustCropRect_skipsClampedSizeExceedingResolution() {
        // The only width supported for height 1080 is 1920, which exceeds the 1912 resolution.
        val videoEncoderInfo =
            object :
                FakeVideoEncoderInfo(
                    widthAlignment = 16,
                    heightAlignment = 16,
                    supportedWidths = Range.create(16, 1920),
                    supportedHeights = Range.create(16, 1080),
                ) {
                override fun getSupportedWidthsFor(height: Int): Range<Int> =
                    if (height == 1080) Range.create(1920, 1920) else Range.create(16, 1920)

                override fun getSupportedHeightsFor(width: Int): Range<Int> =
                    if (width == 1920) Range.create(16, 1080) else Range.create(16, 1072)
            }

        testAdjustCropRectToValidSize(
            resolution = Size(1912, 1080),
            videoEncoderInfo = videoEncoderInfo,
            cropRect = Rect(0, 0, 1912, 1080),
            expectedCropRect = Rect(4, 4, 1908, 1076), // 1904x1072
        )
    }

    @Test
    fun adjustCropRectAndRotation_withInProgressTransformationInfo() {
        // Arrange.
        val targetCropRect = Rect(0, 0, 1024, 768)
        val targetRotationDegrees = 90
        val sourceCropRect = Rect(0, 0, 1920, 1080)
        val sourceRotationDegrees = 270
        var surfaceRequest: SurfaceRequest? = null
        val videoOutput =
            createVideoOutput(surfaceRequestListener = { request, _ -> surfaceRequest = request })
        val videoCapture = createVideoCapture(videoOutput = videoOutput)
        setupCamera(sensorRotation = sourceRotationDegrees)
        createCameraUseCaseAdapter()
        videoOutput.updateStreamInfo(
            createStreamInfo(
                transformationInfo =
                    createTransformationInfo(
                        cropRect = targetCropRect,
                        rotationDegrees = targetRotationDegrees,
                    )
            )
        )
        videoCapture.setViewPortCropRect(sourceCropRect)

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        val request = requireNotNull(surfaceRequest)
        val cameraEdge = requireNotNull(videoCapture.cameraEdge)
        assertThat(request.resolution).isEqualTo(rectToSize(targetCropRect))
        assertThat(cameraEdge.streamSpec.resolution)
            .isEqualTo(videoCapture.attachedSurfaceResolution)
        assertThat(videoCapture.cropRect).isEqualTo(Rect(240, 0, 1680, 1080))
        assertThat(videoCapture.rotationDegrees)
            .isEqualTo(sourceRotationDegrees - targetRotationDegrees)
        assertThat(videoCapture.node).isNotNull()
    }

    @Test
    fun adjustCropRect_withInProgressTransformation_preservesCenterOffset() {
        assertInProgressTransformationCropRect(
            resolution = Size(1280, 720),
            sourceCropRect = Rect(280, 0, 1000, 720),
            inProgressCropRect = Rect(0, 0, 720, 720),
            inProgressRotationDegrees = 0,
            sensorRotationDegrees = 90,
            expectedCropRect = Rect(280, 0, 1000, 720),
        )
    }

    @Test
    fun adjustCropRect_withInProgressTransformation_preservesStartOffset() {
        assertInProgressTransformationCropRect(
            resolution = Size(1280, 720),
            sourceCropRect = Rect(0, 0, 720, 720),
            inProgressCropRect = Rect(0, 0, 720, 720),
            inProgressRotationDegrees = 0,
            sensorRotationDegrees = 90,
            expectedCropRect = Rect(0, 0, 720, 720),
        )
    }

    @Test
    fun adjustCropRect_withInProgressTransformation_preservesEndOffset() {
        assertInProgressTransformationCropRect(
            resolution = Size(1280, 720),
            sourceCropRect = Rect(560, 0, 1280, 720),
            inProgressCropRect = Rect(0, 0, 720, 720),
            inProgressRotationDegrees = 0,
            sensorRotationDegrees = 90,
            expectedCropRect = Rect(560, 0, 1280, 720),
        )
    }

    @Test
    fun adjustCropRect_withInProgressTransformation_downscalePreservesNonZeroOrigin() {
        assertInProgressTransformationCropRect(
            resolution = Size(1920, 1080),
            sourceCropRect = Rect(420, 0, 1500, 1080),
            inProgressCropRect = Rect(0, 0, 720, 720),
            inProgressRotationDegrees = 0,
            sensorRotationDegrees = 90,
            expectedCropRect = Rect(420, 0, 1500, 1080),
        )
    }

    @Test
    fun adjustCropRect_withInProgressTransformation_upscalePreservesNonZeroOrigin() {
        assertInProgressTransformationCropRect(
            resolution = Size(1280, 720),
            sourceCropRect = Rect(280, 0, 1000, 720),
            inProgressCropRect = Rect(0, 0, 1080, 1080),
            inProgressRotationDegrees = 0,
            sensorRotationDegrees = 90,
            expectedCropRect = Rect(280, 0, 1000, 720),
        )
    }

    @Test
    fun adjustCropRect_withInProgressTransformation_widerTargetAspectRatioStaysInBounds() {
        assertInProgressTransformationCropRect(
            resolution = Size(1440, 1080),
            sourceCropRect = Rect(0, 0, 1440, 1080),
            inProgressCropRect = Rect(0, 0, 720, 1280),
            inProgressRotationDegrees = 0,
            sensorRotationDegrees = 90,
            expectedCropRect = Rect(0, 135, 1440, 945),
        )
    }

    @Test
    fun adjustCropRect_withInProgressTransformation_widerTargetThanViewPort_keepsInputResolution() {
        assertInProgressTransformationCropRect(
            resolution = Size(1920, 1080),
            sourceCropRect = Rect(420, 0, 1500, 1080),
            inProgressCropRect = Rect(0, 0, 1920, 1080),
            inProgressRotationDegrees = 0,
            sensorRotationDegrees = 0,
            expectedCropRect = Rect(420, 236, 1500, 844),
        )
    }

    @Test
    fun adjustCropRect_withInProgressTransformation_widerTargetPreservesStartOffset() {
        assertInProgressTransformationCropRect(
            resolution = Size(1920, 1080),
            sourceCropRect = Rect(0, 0, 1080, 1080),
            inProgressCropRect = Rect(0, 0, 1920, 1080),
            inProgressRotationDegrees = 0,
            sensorRotationDegrees = 0,
            expectedCropRect = Rect(0, 236, 1080, 844),
        )
    }

    @Test
    fun adjustCropRect_withInProgressTransformation_narrowerTargetWithNonZeroOriginAndRotation() {
        assertInProgressTransformationCropRect(
            resolution = Size(1920, 1080),
            sourceCropRect = Rect(200, 100, 1800, 1000),
            inProgressCropRect = Rect(0, 0, 900, 900),
            inProgressRotationDegrees = 90,
            sensorRotationDegrees = 180,
            expectedCropRect = Rect(550, 100, 1450, 1000),
        )
    }

    @Test
    fun adjustCropRect_withInProgressTransformation_skipsSizeCannotEncodeVideoQuirk() {
        ShadowBuild.setBrand("motorola")
        ShadowBuild.setModel("moto c")
        assertInProgressTransformationCropRect(
            resolution = Size(1280, 720),
            sourceCropRect = Rect(0, 0, 1280, 720),
            inProgressCropRect = Rect(0, 0, 360, 640),
            inProgressRotationDegrees = 0,
            sensorRotationDegrees = 90,
            videoEncoderInfoFinder =
                VideoEncoderInfo.Finder {
                    createVideoEncoderInfo(widthAlignment = 16, heightAlignment = 16)
                },
            expectedCropRect = Rect(0, 0, 1280, 720),
        )
    }

    private fun assertInProgressTransformationCropRect(
        resolution: Size,
        sourceCropRect: Rect,
        inProgressCropRect: Rect,
        inProgressRotationDegrees: Int,
        sensorRotationDegrees: Int,
        expectedCropRect: Rect,
        videoEncoderInfoFinder: VideoEncoderInfo.Finder? = null,
    ) {
        // Arrange.
        var surfaceRequest: SurfaceRequest? = null
        val videoOutput =
            createVideoOutput(surfaceRequestListener = { request, _ -> surfaceRequest = request })
        val videoCapture =
            createVideoCapture(
                videoOutput = videoOutput,
                videoEncoderInfoFinder = videoEncoderInfoFinder,
            )
        setupCamera(sensorRotation = sensorRotationDegrees)
        createCameraUseCaseAdapter()
        setSuggestedStreamSpec(resolution = resolution)
        videoOutput.updateStreamInfo(
            createStreamInfo(
                transformationInfo =
                    createTransformationInfo(
                        cropRect = inProgressCropRect,
                        rotationDegrees = inProgressRotationDegrees,
                    )
            )
        )
        videoCapture.setViewPortCropRect(sourceCropRect)

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        val request = requireNotNull(surfaceRequest)
        val cameraEdge = requireNotNull(videoCapture.cameraEdge)
        val actualCropRect = requireNotNull(videoCapture.cropRect)
        assertThat(request.resolution).isEqualTo(rectToSize(inProgressCropRect))
        assertThat(cameraEdge.streamSpec.resolution).isEqualTo(resolution)
        assertThat(cameraEdge.cropRect).isEqualTo(expectedCropRect)
        assertThat(videoCapture.node).isNotNull()
        assertThat(actualCropRect).isEqualTo(expectedCropRect)
        assertThat(sourceCropRect.contains(actualCropRect)).isTrue()
        assertThat(actualCropRect.left).isAtLeast(0)
        assertThat(actualCropRect.top).isAtLeast(0)
        assertThat(actualCropRect.right).isAtMost(resolution.width)
        assertThat(actualCropRect.bottom).isAtMost(resolution.height)
    }

    @Test
    fun noAdjustCropRectAndRotation_withInProgressTransformationInfo_whenCameraHasNoTransform() {
        // Arrange.
        val inProgressCropRect = Rect(0, 0, 1024, 768)
        val inProgressRotationDegrees = 90
        var surfaceRequest: SurfaceRequest? = null
        val videoOutput =
            createVideoOutput(surfaceRequestListener = { request, _ -> surfaceRequest = request })
        val videoCapture = createVideoCapture(videoOutput = videoOutput)
        setupCamera(sensorRotation = 0, hasTransform = false)
        createCameraUseCaseAdapter()
        videoOutput.updateStreamInfo(
            createStreamInfo(
                transformationInfo =
                    createTransformationInfo(
                        cropRect = inProgressCropRect,
                        rotationDegrees = inProgressRotationDegrees,
                    )
            )
        )

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        assertThat(surfaceRequest).isNotNull()
        assertThat(videoCapture.cropRect).isNotEqualTo(inProgressCropRect)
        assertThat(videoCapture.node).isNull()
    }

    private fun testAdjustCropRectToValidSize(
        resolution: Size = RESOLUTION_720P,
        videoEncoderInfo: VideoEncoderInfo = createVideoEncoderInfo(),
        cropRect: Rect? = null,
        expectedCropRect: Rect? = null,
    ) {
        testSurfaceRequestContainsExpected(
            resolution = resolution,
            videoEncoderInfo = videoEncoderInfo,
            cropRect = cropRect,
            expectedCropRect = expectedCropRect,
        )
    }

    @Test
    fun sessionConfigMatchesStreamSpec() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()
        val videoCapture = createVideoCapture(createVideoOutput())
        setSuggestedStreamSpec(
            resolution = ANY_SIZE,
            sessionType = SESSION_TYPE_HIGH_SPEED,
            expectedFrameRate = FRAME_RATE_RANGE_FIXED_30,
        )

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        val sessionConfig = videoCapture.sessionConfig
        assertThat(sessionConfig.sessionType).isEqualTo(SESSION_TYPE_HIGH_SPEED)
        assertThat(sessionConfig.expectedFrameRateRange).isEqualTo(FRAME_RATE_RANGE_FIXED_30)
    }

    @Test
    fun noTargetFrameRate_highSpeedSession_sessionHasNoDefaultFrameRate() {
        setupCamera()
        createCameraUseCaseAdapter()
        val videoCapture =
            createVideoCapture(createVideoOutput(), templateType = CameraDevice.TEMPLATE_RECORD)
        setSuggestedStreamSpec(resolution = ANY_SIZE, sessionType = SESSION_TYPE_HIGH_SPEED)

        addAndAttachUseCases(videoCapture)

        assertThat(videoCapture.sessionConfig.expectedFrameRateRange)
            .isEqualTo(StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED)
    }

    @Test
    fun noTargetFrameRate_recordTemplate_sessionAndEncoderUseDefaultFrameRate() {
        val (videoCapture, surfaceRequest) =
            bindWithUnspecifiedFrameRate(templateType = CameraDevice.TEMPLATE_RECORD)

        assertThat(videoCapture.sessionConfig.expectedFrameRateRange)
            .isEqualTo(FRAME_RATE_RANGE_FIXED_30)
        assertThat(surfaceRequest.expectedFrameRate).isEqualTo(FRAME_RATE_RANGE_FIXED_30)
    }

    @Test
    fun noTargetFrameRate_previewTemplate_sessionAndEncoderUseVariableDefaultFrameRate() {
        // e.g. PreviewUnderExposureQuirk devices record with TEMPLATE_PREVIEW to avoid
        // under-exposure, so the frame rate can still drop in low light.
        val (videoCapture, surfaceRequest) =
            bindWithUnspecifiedFrameRate(
                templateType = CameraDevice.TEMPLATE_PREVIEW,
                supportedFrameRateRanges =
                    setOf(Range(15, 30), Range(7, 30), FRAME_RATE_RANGE_FIXED_30, Range(5, 60)),
            )

        assertThat(videoCapture.sessionConfig.expectedFrameRateRange).isEqualTo(Range(7, 30))
        assertThat(surfaceRequest.expectedFrameRate).isEqualTo(Range(7, 30))
    }

    @Test
    fun noTargetFrameRate_aeFpsRangeQuirk_sessionUsesQuirkRange() {
        // On LEGACY devices every stream of the session must get the quirk range, otherwise
        // merging the session configs fails (b/419830275).
        val quirkRange = Range(5, 30)
        val aeFpsRangeQuirk =
            object : AeFpsRangeQuirk {
                override fun getTargetAeFpsRange(): Range<Int> = quirkRange
            }

        val (videoCapture, surfaceRequest) =
            bindWithUnspecifiedFrameRate(
                templateType = CameraDevice.TEMPLATE_RECORD,
                cameraQuirks = listOf(aeFpsRangeQuirk),
            )

        assertThat(videoCapture.sessionConfig.expectedFrameRateRange).isEqualTo(quirkRange)
        assertThat(surfaceRequest.expectedFrameRate).isEqualTo(FRAME_RATE_RANGE_FIXED_30)
    }

    @Test
    fun streamSpecFrameRate_recordTemplate_overridesDefaultFrameRate() {
        setupCamera()
        createCameraUseCaseAdapter()
        setSuggestedStreamSpec(resolution = ANY_SIZE, expectedFrameRate = FRAME_RATE_RANGE_FIXED_24)
        val videoCapture =
            createVideoCapture(createVideoOutput(), templateType = CameraDevice.TEMPLATE_RECORD)

        addAndAttachUseCases(videoCapture)

        assertThat(videoCapture.sessionConfig.expectedFrameRateRange)
            .isEqualTo(FRAME_RATE_RANGE_FIXED_24)
    }

    @Test
    fun noTargetFrameRate_defaultUnsupported_sessionAndEncoderUseClosestSupportedFrameRate() {
        val (videoCapture, surfaceRequest) =
            bindWithUnspecifiedFrameRate(
                templateType = CameraDevice.TEMPLATE_RECORD,
                supportedFrameRateRanges = setOf(FRAME_RATE_RANGE_FIXED_24, Range(60, 60)),
            )

        assertThat(videoCapture.sessionConfig.expectedFrameRateRange)
            .isEqualTo(FRAME_RATE_RANGE_FIXED_24)
        assertThat(surfaceRequest.expectedFrameRate).isEqualTo(FRAME_RATE_RANGE_FIXED_24)
    }

    private fun bindWithUnspecifiedFrameRate(
        templateType: Int,
        cameraQuirks: List<Quirk>? = null,
        supportedFrameRateRanges: Set<Range<Int>>? = null,
    ): Pair<VideoCapture<VideoOutput>, SurfaceRequest> {
        setupCamera(
            cameraQuirks = cameraQuirks,
            supportedFrameRateRanges = supportedFrameRateRanges,
        )
        createCameraUseCaseAdapter()
        setSuggestedStreamSpec(resolution = ANY_SIZE)
        var surfaceRequest: SurfaceRequest? = null
        val videoOutput =
            createVideoOutput(surfaceRequestListener = { request, _ -> surfaceRequest = request })
        val videoCapture = createVideoCapture(videoOutput, templateType = templateType)

        addAndAttachUseCases(videoCapture)

        return videoCapture to requireNotNull(surfaceRequest)
    }

    @Test
    fun sessionConfigColorSpace_matchesStreamSpecColorSpace() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()
        val videoCapture = createVideoCapture(createVideoOutput())
        setSuggestedStreamSpec(
            StreamSpec.builder(ANY_SIZE)
                .setColorSpace(androidx.camera.core.ColorSpace.BT2020_HLG)
                .build()
        )

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        assertThat(videoCapture.sessionConfig.colorSpace)
            .isEqualTo(androidx.camera.core.ColorSpace.BT2020_HLG)
    }

    @Test
    fun sessionConfigHasStreamSpecImplementationOptions_whenUpdateStreamSpecImplOptions() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()
        cameraUseCaseAdapter.effects = listOf(createFakeEffect())
        val videoCapture = createVideoCapture(createVideoOutput())
        // Act.
        addAndAttachUseCases(videoCapture)
        val newImplementationOptionValue = 6
        val streamSpecOptions = MutableOptionsBundle.create()
        streamSpecOptions.insertOption(testImplementationOption, newImplementationOptionValue)
        videoCapture.updateSuggestedStreamSpecImplementationOptions(streamSpecOptions)
        addAndAttachUseCases(videoCapture)
        // Assert.
        assertThat(
                videoCapture.sessionConfig.implementationOptions.retrieveOption(
                    testImplementationOption
                )
            )
            .isEqualTo(newImplementationOptionValue)
    }

    @Test
    fun canSetVideoStabilization() {
        val videoCapture =
            VideoCapture.Builder(createVideoOutput()).setVideoStabilizationEnabled(true).build()
        assertThat(videoCapture.isVideoStabilizationEnabled).isTrue()
    }

    @Test
    fun verifyResolutionInfo_bindAndUnbind_returnNullOrNot() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()
        setSuggestedStreamSpec(resolution = ANY_SIZE)
        val videoCapture = createVideoCapture()

        // Assert: is not bound yet, return null.
        assertThat(videoCapture.resolutionInfo).isNull()

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert: is bound, return non-null.
        assertThat(videoCapture.resolutionInfo).isNotNull()

        // Act.
        detachAndRemoveUseCases(videoCapture)

        // Assert: is unbound, return null.
        assertThat(videoCapture.resolutionInfo).isNull()
    }

    @Test
    fun verifyResolutionInfo_contentMatch() {
        val resolution = Size(1920, 1080)
        val sensorRotationDegrees = 90
        testResolutionInfoContainsExpected(
            resolution = resolution,
            sensorRotationDegrees = sensorRotationDegrees,
            expectedResolution = resolution,
            expectedCropRect = sizeToRect(resolution),
            expectedRotationDegrees = sensorRotationDegrees,
        )
    }

    @Test
    fun verifyResolutionInfo_setTargetRotationOnBackCamera_rotationMatched() {
        val resolution = Size(1920, 1080)
        testResolutionInfoContainsExpected(
            resolution = resolution,
            sensorRotationDegrees = 0,
            lensFacing = LENS_FACING_BACK,
            targetRotation = Surface.ROTATION_90,
            expectedResolution = resolution,
            expectedCropRect = sizeToRect(resolution),
            expectedRotationDegrees = 270,
        )
    }

    @Test
    fun verifyResolutionInfo_setTargetRotationOnFrontCamera_rotationMatched() {
        val resolution = Size(1920, 1080)
        testResolutionInfoContainsExpected(
            resolution = resolution,
            sensorRotationDegrees = 0,
            lensFacing = LENS_FACING_FRONT,
            targetRotation = Surface.ROTATION_90,
            expectedResolution = resolution,
            expectedCropRect = sizeToRect(resolution),
            expectedRotationDegrees = 90,
        )
    }

    @Test
    fun verifyResolutionInfo_hasViewPortCropRect_cropRectMatched() {
        val resolution = Size(1920, 1080)
        val sensorRotationDegrees = 90
        val cropRect = Rect(20, 30, 1900, 1050) // 1880x1020
        testResolutionInfoContainsExpected(
            resolution = resolution,
            sensorRotationDegrees = sensorRotationDegrees,
            cropRect = cropRect,
            expectedResolution = resolution,
            expectedCropRect = cropRect,
            expectedRotationDegrees = sensorRotationDegrees,
        )
    }

    @Test
    fun verifyResolutionInfo_hasViewPortCropRectAndEncoderAlignment_cropRectAligned() {
        val resolution = Size(1920, 1080)
        val sensorRotationDegrees = 90
        val cropRect = Rect(20, 30, 1900, 1050) // 1880x1020
        testResolutionInfoContainsExpected(
            resolution = resolution,
            sensorRotationDegrees = sensorRotationDegrees,
            cropRect = cropRect,
            videoEncoderInfoFinder = {
                createVideoEncoderInfo(widthAlignment = 16, heightAlignment = 16)
            },
            expectedResolution = resolution,
            expectedCropRect = Rect(24, 28, 1896, 1052), // 1872x1024
            expectedRotationDegrees = sensorRotationDegrees,
        )
    }

    @Test
    fun verifyResolutionInfo_simulateStreamSharing_contentMatched() {
        val resolution = Size(123, 456) // An arbitrary resolution from StreamSharing.
        testResolutionInfoContainsExpected(
            resolution = resolution,
            sensorRotationDegrees = 0, // Sensor rotation has been applied in StreamSharing.
            hasCameraTransform = false, // StreamSharing indicator.
            expectedResolution = resolution,
            expectedCropRect = sizeToRect(resolution),
            expectedRotationDegrees = 0,
        )
    }

    @Test
    fun verifyResolutionInfo_simulateStreamSharing_setTargetRotationAndMirroringOnBackCamera() {
        val resolution = Size(123, 456) // An arbitrary resolution from StreamSharing.
        testResolutionInfoContainsExpected(
            resolution = resolution,
            sensorRotationDegrees = 0, // Rotation has been applied in StreamSharing.
            lensFacing = LENS_FACING_BACK,
            hasCameraTransform = false, // StreamSharing indicator.
            targetRotation = Surface.ROTATION_90,
            mirrorMode = MIRROR_MODE_ON,
            expectedResolution = resolution,
            expectedCropRect = sizeToRect(resolution),
            expectedRotationDegrees = 90,
        )
    }

    @Test
    fun verifyResolutionInfo_simulateStreamSharing_setTargetRotationAndMirroringOnFrontCamera() {
        val resolution = Size(123, 456) // An arbitrary resolution from StreamSharing.
        testResolutionInfoContainsExpected(
            resolution = resolution,
            sensorRotationDegrees = 0, // Rotation has been applied in StreamSharing.
            lensFacing = LENS_FACING_FRONT,
            hasCameraTransform = false, // StreamSharing indicator.
            videoOutput = createVideoOutput(),
            targetRotation = Surface.ROTATION_90,
            mirrorMode = MIRROR_MODE_ON,
            expectedResolution = resolution,
            expectedCropRect = sizeToRect(resolution),
            expectedRotationDegrees = 270,
        )
    }

    @Test
    fun verifyResolutionInfo_simulatePersistentRecording_rotationCompensated() {
        // Simulate flipping camera from back to front.
        val resolution = Size(1920, 1080)
        val cropRect = sizeToRect(resolution)
        testResolutionInfoContainsExpected(
            resolution = resolution,
            sensorRotationDegrees = 270,
            lensFacing = LENS_FACING_FRONT,
            videoOutput =
                createVideoOutput(
                    streamInfo =
                        StreamInfo.of(
                            StreamInfo.STREAM_ID_ANY,
                            StreamState.ACTIVE,
                            createTransformationInfo(cropRect = cropRect, rotationDegrees = 90),
                        )
                ),
            expectedResolution = resolution,
            expectedCropRect = sizeToRect(resolution),
            expectedRotationDegrees = 180,
        )
    }

    @Test
    fun verifyResolutionInfo_simulatePersistentRecording_frontMirroring_rotationCompensated() {
        // Simulate flipping camera from back to front and set mirroring on front.
        val resolution = Size(1920, 1080)
        val cropRect = sizeToRect(resolution)
        testResolutionInfoContainsExpected(
            resolution = resolution,
            sensorRotationDegrees = 270,
            lensFacing = LENS_FACING_FRONT,
            videoOutput =
                createVideoOutput(
                    streamInfo =
                        createStreamInfo(
                            transformationInfo =
                                createTransformationInfo(
                                    cropRect = cropRect,
                                    rotationDegrees = 90,
                                    mirroring = false,
                                )
                        )
                ),
            mirrorMode = MIRROR_MODE_ON,
            expectedResolution = resolution,
            expectedCropRect = sizeToRect(resolution),
            expectedRotationDegrees = 0,
        )
    }

    @Test
    fun verifySelectedQuality_matchConfiguredResolution() {
        testSelectedQualityIsExpected(
            streamSpecConfiguredResolution = RESOLUTION_720P,
            qualitySelector = QualitySelector.fromOrderedList(listOf(FHD, HD, SD)),
            expectedQuality = HD,
        )
    }

    @Test
    fun verifySelectedQuality_setHighestQuality_returnSpecificQuality() {
        testSelectedQualityIsExpected(
            streamSpecConfiguredResolution = RESOLUTION_1080P,
            qualitySelector = QualitySelector.from(HIGHEST),
            expectedQuality = FHD,
        )
    }

    @Test
    fun verifySelectedQuality_setLowestQuality_returnSpecificQuality() {
        testSelectedQualityIsExpected(
            streamSpecConfiguredResolution = RESOLUTION_480P,
            qualitySelector = QualitySelector.from(LOWEST),
            expectedQuality = SD,
        )
    }

    @Test
    fun verifySelectedQuality_configuredResolutionNotMatch_returnNearestQuality() {
        testSelectedQualityIsExpected(
            streamSpecConfiguredResolution = Size(1920, 1000),
            qualitySelector = QualitySelector.fromOrderedList(listOf(FHD, HD, SD)),
            expectedQuality = FHD,
        )
    }

    @Test
    fun customOrderedResolutionsIsSetAndQualitySelectorIsNotSet_notOverwrite() {
        // Arrange.
        val anySize1 = Size(640, 360)
        val anySize2 = Size(500, 500)
        val customOrderedResolutions = listOf(anySize1, anySize2)
        setupCamera()
        createCameraUseCaseAdapter()
        val videoCapture =
            createVideoCapture(
                videoOutput = createVideoOutput(),
                customOrderedResolutions = customOrderedResolutions,
            )

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert: custom ordered resolutions is not overwritten.
        assertCustomOrderedResolutions(videoCapture, anySize1, anySize2)
    }

    @Test
    fun customOrderedResolutionsAndQualitySelectorAreSet_throwException() {
        // Arrange.
        val customOrderedResolutions = listOf(RESOLUTION_VGA, RESOLUTION_QHD)
        setupCamera()
        createCameraUseCaseAdapter()
        val videoCapture =
            createVideoCapture(
                videoOutput =
                    createVideoOutput(
                        mediaSpec = createMediaSpec(qualitySelector = QualitySelector.from(FHD))
                    ),
                customOrderedResolutions = customOrderedResolutions,
            )

        // Act.
        assertThrows(CameraUseCaseAdapter.CameraException::class.java) {
            addAndAttachUseCases(videoCapture)
        }
    }

    @Test
    fun regularSession_doesNotSetCustomMaxFrameRate() {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()
        val videoCapture = createVideoCapture()

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        val resolutionToMaxFrameRates =
            videoCapture.currentConfig.retrieveOption(OPTION_RESOLUTION_TO_MAX_FRAME_RATES, null)
        assertThat(resolutionToMaxFrameRates).isNull()
    }

    @Test
    fun highSpeedSession_setsCustomMaxFrameRate() {
        // Arrange.
        val profile1080p =
            createFakeHighSpeedEncoderProfilesProxy(
                videoResolution = RESOLUTION_1080P,
                videoFrameRate = 120,
            )
        val profile720p =
            createFakeHighSpeedEncoderProfilesProxy(
                videoResolution = RESOLUTION_720P,
                videoFrameRate = 240,
            )
        val profiles =
            mapOf(
                QUALITY_HIGH_SPEED_HIGH to profile1080p,
                QUALITY_HIGH_SPEED_1080P to profile1080p,
                QUALITY_HIGH_SPEED_720P to profile720p,
                QUALITY_HIGH_SPEED_LOW to profile720p,
            )
        val profilesResolver =
            createFakeEncoderProfilesResolver(
                profileMap = profiles,
                qualitySource = QUALITY_SOURCE_HIGH_SPEED,
            )
        val videoCapabilities = createFakeVideoCapabilities(profilesResolver)
        setupCamera(profiles = profiles)
        createCameraUseCaseAdapter()
        val videoOutput =
            createVideoOutput(
                videoCapabilities = videoCapabilities,
                profilesResolver = profilesResolver,
            )
        val videoCapture = createVideoCapture(videoOutput, sessionType = SESSION_TYPE_HIGH_SPEED)

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        val sizeToMaxFpsMap =
            videoCapture.currentConfig.retrieveOption(OPTION_RESOLUTION_TO_MAX_FRAME_RATES)
        assertThat(sizeToMaxFpsMap).isNotNull()
        assertThat(sizeToMaxFpsMap!![RESOLUTION_2160P]).isNull()
        assertThat(sizeToMaxFpsMap[RESOLUTION_1080P]).isEqualTo(120)
        assertThat(sizeToMaxFpsMap[RESOLUTION_720P]).isEqualTo(240)
        assertThat(sizeToMaxFpsMap[RESOLUTION_480P]).isNull()
    }

    @Test
    fun setTargetRotationByRotationProvider_rotationIsUpdated() {
        // Arrange.
        val videoCapture = createVideoCapture()
        val rotationProvider = RotationProvider(context, true)
        videoCapture.setRotationProvider(rotationProvider)
        setupCamera()
        createCameraUseCaseAdapter()
        addAndAttachUseCases(videoCapture)

        // Act.
        rotationProvider.updateOrientationForTesting(180)
        shadowOf(Looper.getMainLooper()).idle()

        // Assert.
        assertThat(videoCapture.targetRotation).isEqualTo(Surface.ROTATION_180)
    }

    @Test
    fun webmOutput_withNonZeroRotation_enablesSurfaceProcessing() {
        // Arrange: Configure WebM support and Camera
        val profileMap =
            mapOf(
                QUALITY_720P to
                    createFakeEncoderProfilesProxy(
                        videoProfiles =
                            listOf(
                                createFakeVideoProfileProxy(
                                    videoResolution = RESOLUTION_720P,
                                    videoCodec = VP8,
                                    videoMediaType = MIMETYPE_VIDEO_VP8,
                                )
                            ),
                        recommendedFileFormat = WEBM,
                    )
            )
        // Camera sensor rotation is 0
        setupCamera(profiles = profileMap, sensorRotation = 0)
        createCameraUseCaseAdapter()

        val profilesResolver = createFakeEncoderProfilesResolver(profileMap)
        val videoCapabilities = createFakeVideoCapabilities(profilesResolver)

        // Arrange: Create VideoOutput specifically requesting WebM
        val webmVideoOutput =
            createVideoOutput(
                mediaSpec = createMediaSpec(outputFormat = OUTPUT_FORMAT_WEBM),
                profilesResolver = profilesResolver,
                videoCapabilities = videoCapabilities,
            )

        // Create one VideoCapture with 0 rotation (no processing needed)
        // and one with 90 degrees (processing needed for WebM)
        val videoCaptureNoRotation =
            createVideoCapture(videoOutput = webmVideoOutput, targetRotation = Surface.ROTATION_0)
        val videoCaptureWithRotation =
            createVideoCapture(videoOutput = webmVideoOutput, targetRotation = Surface.ROTATION_90)

        // Act: Attach use cases to trigger internal pipeline resolution
        addAndAttachUseCases(videoCaptureNoRotation)
        addAndAttachUseCases(videoCaptureWithRotation)

        // Assert: 0-degree rotation should not trigger processing
        assertThat(videoCaptureNoRotation.isSurfaceProcessingEnabled()).isFalse()

        // Assert: Non-zero rotation in WebM must trigger surface processing (the Node)
        // because WebM does not support orientation metadata.
        assertThat(videoCaptureWithRotation.isSurfaceProcessingEnabled()).isTrue()
    }

    private fun testSelectedQualityIsExpected(
        streamSpecConfiguredResolution: Size,
        streamSpecResolution: Size = streamSpecConfiguredResolution,
        qualitySelector: QualitySelector,
        profiles: Map<Int, EncoderProfilesProxy> = FULL_QUALITY_PROFILES_MAP,
        videoCapabilities: VideoCapabilities = FULL_QUALITY_VIDEO_CAPABILITIES,
        profilesResolver: EncoderProfilesResolver = FULL_QUALITY_PROFILES_RESOLVER,
        expectedQuality: Quality?,
    ) {
        // Arrange.
        setupCamera(profiles = profiles)
        createCameraUseCaseAdapter()
        setSuggestedStreamSpec(
            resolution = streamSpecResolution,
            originalConfiguredResolution = streamSpecConfiguredResolution,
        )
        val videoOutput =
            createVideoOutput(
                videoCapabilities = videoCapabilities,
                profilesResolver = profilesResolver,
                mediaSpec = createMediaSpec(qualitySelector = qualitySelector),
            )
        val videoCapture = createVideoCapture(videoOutput = videoOutput)

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        assertThat(videoCapture.selectedQuality).isEqualTo(expectedQuality)
    }

    private fun testResolutionInfoContainsExpected(
        resolution: Size,
        sensorRotationDegrees: Int,
        lensFacing: Int = LENS_FACING_BACK,
        hasCameraTransform: Boolean = true,
        videoOutput: VideoOutput? = null,
        targetRotation: Int? = null,
        cropRect: Rect? = null,
        mirrorMode: Int? = null,
        videoEncoderInfoFinder: VideoEncoderInfo.Finder? = null,
        expectedResolution: Size,
        expectedRotationDegrees: Int,
        expectedCropRect: Rect,
    ) {
        // Arrange.
        setupCamera(
            sensorRotation = sensorRotationDegrees,
            lensFacing = lensFacing,
            hasTransform = hasCameraTransform,
        )
        createCameraUseCaseAdapter(lensFacing = lensFacing)
        setSuggestedStreamSpec(resolution = resolution)
        val videoCapture: VideoCapture<VideoOutput> =
            createVideoCapture(
                videoOutput = videoOutput,
                targetRotation = targetRotation,
                mirrorMode = mirrorMode,
                videoEncoderInfoFinder = videoEncoderInfoFinder,
            )
        cropRect?.let { videoCapture.setViewPortCropRect(it) }

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        val resolutionInfo = videoCapture.resolutionInfo!!
        assertThat(resolutionInfo.resolution).isEqualTo(expectedResolution)
        assertThat(resolutionInfo.cropRect).isEqualTo(expectedCropRect)
        assertThat(resolutionInfo.rotationDegrees).isEqualTo(expectedRotationDegrees)
    }

    private fun testSurfaceRequestContainsExpected(
        resolution: Size = RESOLUTION_720P,
        videoEncoderInfo: VideoEncoderInfo = createVideoEncoderInfo(),
        cropRect: Rect? = null,
        expectedCropRect: Rect? = null,
        sessionType: Int? = null,
        expectedSessionType: Int? = null,
        targetFrameRate: Range<Int>? = null,
        expectedFrameRate: Range<Int> = SurfaceRequest.FRAME_RATE_RANGE_UNSPECIFIED,
        requestedDynamicRange: DynamicRange? = null,
        expectedDynamicRange: DynamicRange? = null,
        videoCapabilities: VideoCapabilities = CAMERA_0_VIDEO_CAPABILITIES,
    ) {
        // Arrange.
        setupCamera()
        createCameraUseCaseAdapter()
        setSuggestedStreamSpec(
            resolution = resolution,
            sessionType = sessionType,
            expectedFrameRate = expectedFrameRate,
            dynamicRange = expectedDynamicRange,
        )
        var surfaceRequest: SurfaceRequest? = null
        val videoOutput =
            createVideoOutput(
                videoCapabilities = videoCapabilities,
                surfaceRequestListener = { request, _ -> surfaceRequest = request },
            )
        val videoCapture =
            createVideoCapture(
                videoOutput,
                videoEncoderInfoFinder = { videoEncoderInfo },
                targetFrameRate = targetFrameRate,
                dynamicRange = requestedDynamicRange,
            )

        cropRect?.let {
            cameraUseCaseAdapter.effects = listOf(createFakeEffect())
            videoCapture.setViewPortCropRect(it)
        }

        // Act.
        addAndAttachUseCases(videoCapture)

        // Assert.
        assertThat(surfaceRequest).isNotNull()
        expectedCropRect?.let {
            assertThat(surfaceRequest!!.resolution).isEqualTo(rectToSize(it))
            assertThat(videoCapture.cropRect).isEqualTo(it)
        }

        expectedSessionType?.let {
            assertThat(surfaceRequest!!.sessionType).isEqualTo(expectedSessionType)
        }

        if (expectedFrameRate != StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED) {
            assertThat(surfaceRequest!!.expectedFrameRate).isEqualTo(expectedFrameRate)
        }

        expectedDynamicRange?.let {
            assertThat(surfaceRequest!!.dynamicRange).isEqualTo(expectedDynamicRange)
        }
    }

    @Test
    fun customVideoOutput_withDefaultMediaSpec_bindsSuccessfully() {
        setupCamera()
        createCameraUseCaseAdapter()
        var requestedSurfaceRequest: SurfaceRequest? = null
        val videoOutput = createCustomVideoOutput { surfaceRequest ->
            requestedSurfaceRequest = surfaceRequest
        }

        val videoCapture = createVideoCapture(videoOutput = videoOutput)

        addAndAttachUseCases(videoCapture)

        assertThat(requestedSurfaceRequest).isNotNull()
    }

    @Test
    fun customVideoOutput_rotationDegreesNotZero_doesNotRequireSurfaceProcessing() {
        setupCamera(sensorRotation = 90)
        createCameraUseCaseAdapter()
        var requestedSurfaceRequest: SurfaceRequest? = null
        val videoOutput = createCustomVideoOutput { surfaceRequest ->
            requestedSurfaceRequest = surfaceRequest
        }

        val videoCapture = createVideoCapture(videoOutput = videoOutput)

        addAndAttachUseCases(videoCapture)

        assertThat(requestedSurfaceRequest).isNotNull()
        assertThat(videoCapture.isSurfaceProcessingEnabled()).isFalse()
    }

    @Test
    fun customVideoOutput_setResolutionSelector_selectsExpectedResolution() {
        setupCamera()
        createCameraUseCaseAdapter()
        var requestedSurfaceRequest: SurfaceRequest? = null
        val videoOutput = createCustomVideoOutput { surfaceRequest ->
            requestedSurfaceRequest = surfaceRequest
        }
        val resolutionSelector =
            ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        RESOLUTION_1080P,
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                    )
                )
                .build()

        val videoCapture =
            createVideoCapture(videoOutput = videoOutput, resolutionSelector = resolutionSelector)

        setSuggestedStreamSpec(RESOLUTION_1080P)
        addAndAttachUseCases(videoCapture)

        assertThat(requestedSurfaceRequest).isNotNull()
        assertThat(requestedSurfaceRequest!!.resolution).isEqualTo(RESOLUTION_1080P)
    }

    @Test
    fun customQualitySelector_andResolutionSelector_throwsException() {
        setupCamera()
        createCameraUseCaseAdapter()
        val mediaSpec = createMediaSpec(qualitySelector = QualitySelector.from(HD))
        val videoOutput = createVideoOutput(mediaSpec = mediaSpec)
        val resolutionSelector =
            ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        RESOLUTION_1080P,
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                    )
                )
                .build()

        val videoCapture =
            createVideoCapture(videoOutput = videoOutput, resolutionSelector = resolutionSelector)

        val exception =
            assertThrows(CameraUseCaseAdapter.CameraException::class.java) {
                addAndAttachUseCases(videoCapture)
            }
        assertThat(exception.cause).isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun customQualitySelector_andCustomOrderedResolutions_throwsException() {
        setupCamera()
        createCameraUseCaseAdapter()
        val mediaSpec = createMediaSpec(qualitySelector = QualitySelector.from(HD))
        val videoOutput = createVideoOutput(mediaSpec = mediaSpec)
        val videoCapture =
            createVideoCapture(
                videoOutput = videoOutput,
                customOrderedResolutions = listOf(RESOLUTION_1080P),
            )

        val exception =
            assertThrows(CameraUseCaseAdapter.CameraException::class.java) {
                addAndAttachUseCases(videoCapture)
            }
        assertThat(exception.cause).isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun featureGroupQualitySelector_andResolutionSelector_throwsException() {
        setupCamera()
        createCameraUseCaseAdapter()
        val resolutionSelector =
            ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        RESOLUTION_1080P,
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                    )
                )
                .build()

        val videoCapture = createVideoCapture(resolutionSelector = resolutionSelector)
        val featureGroup = ResolvedFeatureGroup(setOf(GroupableFeatures.UHD_RECORDING))

        val exception =
            assertThrows(CameraUseCaseAdapter.CameraException::class.java) {
                addAndAttachUseCases(videoCapture, featureGroup = featureGroup)
            }
        assertThat(exception.cause).isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun featureGroupQualitySelector_andCustomOrderedResolutions_throwsException() {
        setupCamera()
        createCameraUseCaseAdapter()
        val videoCapture = createVideoCapture(customOrderedResolutions = listOf(RESOLUTION_1080P))
        val featureGroup = ResolvedFeatureGroup(setOf(GroupableFeatures.UHD_RECORDING))

        val exception =
            assertThrows(CameraUseCaseAdapter.CameraException::class.java) {
                addAndAttachUseCases(videoCapture, featureGroup = featureGroup)
            }
        assertThat(exception.cause).isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun allowLowerResolutionFallback_trueForFlexibleQualitySelectors() {
        setupCamera()
        createCameraUseCaseAdapter()
        val flexibleSelectors =
            listOf(
                DEFAULT_QUALITY_SELECTOR,
                QualitySelector.from(Quality.HIGHEST),
                QualitySelector.from(Quality.LOWEST),
                QualitySelector.from(
                    Quality.HD,
                    FallbackStrategy.lowerQualityOrHigherThan(Quality.HD),
                ),
                QualitySelector.from(Quality.HD, FallbackStrategy.lowerQualityThan(Quality.HD)),
                QualitySelector.from(
                    Quality.HD,
                    FallbackStrategy.higherQualityOrLowerThan(Quality.HD),
                ),
            )
        for (selector in flexibleSelectors) {
            val videoOutput =
                createVideoOutput(
                    mediaSpec =
                        MediaSpec.builder()
                            .configureVideo { it.setQualitySelector(selector) }
                            .build()
                )
            val videoCapture = createVideoCapture(videoOutput)
            addAndAttachUseCases(videoCapture)
            assertThat(
                    videoCapture.currentConfig.retrieveOption(
                        UseCaseConfig.OPTION_ALLOW_LOWER_RESOLUTION_FALLBACK,
                        false,
                    )
                )
                .isTrue()
            detachAndRemoveUseCases(videoCapture)
        }
    }

    @Test
    fun allowLowerResolutionFallback_falseForStrictSelectorsAndRecordingQualityFeature() {
        setupCamera(profiles = FULL_QUALITY_PROFILES_MAP)
        createCameraUseCaseAdapter()
        val strictSelectors =
            listOf(
                QualitySelector.from(Quality.HD),
                QualitySelector.from(Quality.FHD),
                QualitySelector.fromOrderedList(listOf(Quality.FHD, Quality.HD)),
                QualitySelector.from(Quality.HD, FallbackStrategy.higherQualityThan(Quality.HD)),
            )
        for (selector in strictSelectors) {
            val videoOutput =
                createVideoOutput(
                    mediaSpec =
                        MediaSpec.builder()
                            .configureVideo { it.setQualitySelector(selector) }
                            .build(),
                    videoCapabilities = FULL_QUALITY_VIDEO_CAPABILITIES,
                    profilesResolver = FULL_QUALITY_PROFILES_RESOLVER,
                )
            val videoCapture = createVideoCapture(videoOutput)
            addAndAttachUseCases(videoCapture)
            assertThat(
                    videoCapture.currentConfig.retrieveOption(
                        UseCaseConfig.OPTION_ALLOW_LOWER_RESOLUTION_FALLBACK,
                        false,
                    )
                )
                .isFalse()
            detachAndRemoveUseCases(videoCapture)
        }

        // RecordingQualityFeature must keep OPTION_ALLOW_LOWER_RESOLUTION_FALLBACK = false even
        // when the underlying VideoOutput uses DEFAULT_QUALITY_SELECTOR.
        val defaultVideoCapture =
            createVideoCapture(
                createVideoOutput(
                    videoCapabilities = FULL_QUALITY_VIDEO_CAPABILITIES,
                    profilesResolver = FULL_QUALITY_PROFILES_RESOLVER,
                )
            )
        addAndAttachUseCases(
            defaultVideoCapture,
            featureGroup = ResolvedFeatureGroup(setOf(GroupableFeatures.HD_RECORDING)),
        )
        assertThat(
                defaultVideoCapture.currentConfig.retrieveOption(
                    UseCaseConfig.OPTION_ALLOW_LOWER_RESOLUTION_FALLBACK,
                    false,
                )
            )
            .isFalse()
        detachAndRemoveUseCases(defaultVideoCapture)
    }

    @Test
    fun allowLowerResolutionFallback_trueForExplicitSdWhenSdMissingForAspectRatio() {
        // Model a sm-j260mu-like camera where SD (640x480) is 4:3-only and HD (1280x720) is 16:9.
        val sdHdProfiles =
            mapOf(
                QUALITY_HIGH to PROFILES_720P,
                QUALITY_720P to PROFILES_720P,
                QUALITY_480P to PROFILES_480P,
                QUALITY_LOW to PROFILES_480P,
            )
        val sdHdResolver = createFakeEncoderProfilesResolver(sdHdProfiles)
        val sdHdCapabilities = createFakeVideoCapabilities(sdHdResolver)
        setupCamera(
            profiles = sdHdProfiles,
            supportedResolutions =
                mapOf(
                    INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE to listOf(RESOLUTION_720P, RESOLUTION_VGA)
                ),
        )
        createCameraUseCaseAdapter()
        val videoOutput =
            createVideoOutput(
                mediaSpec =
                    MediaSpec.builder()
                        .configureVideo {
                            it.setQualitySelector(
                                QualitySelector.fromOrderedList(listOf(Quality.HD, Quality.SD))
                            )
                            it.setAspectRatio(AspectRatio.RATIO_16_9)
                        }
                        .build(),
                videoCapabilities = sdHdCapabilities,
                profilesResolver = sdHdResolver,
            )
        val videoCapture = createVideoCapture(videoOutput)
        addAndAttachUseCases(videoCapture)

        assertThat(
                videoCapture.currentConfig.retrieveOption(
                    UseCaseConfig.OPTION_ALLOW_LOWER_RESOLUTION_FALLBACK,
                    false,
                )
            )
            .isTrue()
        detachAndRemoveUseCases(videoCapture)
    }

    @Test
    fun updateVideoUsage_whenRecordingStartedPausedResumedStopped() {
        setupCamera()
        createCameraUseCaseAdapter()
        val videoOutput = createVideoOutput()
        val videoCapture = createVideoCapture(videoOutput)
        addAndAttachUseCases(videoCapture)
        val cameraControl = cameraUseCaseAdapter.cameraControl as CameraControlInternal

        // Act 1 - isRecording is true after start.
        videoOutput.updateIsSourceStreamRequired(true)
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(cameraControl.isInVideoUsage).isTrue()

        // Act 2 - isRecording is false after pause.
        videoOutput.updateIsSourceStreamRequired(false)
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(cameraControl.isInVideoUsage).isFalse()

        // Act 3 - isRecording is true after resume.
        videoOutput.updateIsSourceStreamRequired(true)
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(cameraControl.isInVideoUsage).isTrue()

        // Act 4 - isRecording is false after stop.
        videoOutput.updateIsSourceStreamRequired(false)
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(cameraControl.isInVideoUsage).isFalse()
    }

    @Test
    fun updateVideoUsage_whenUnboundBeforeCompletingAndStartNewAfterRebind() {
        setupCamera()
        createCameraUseCaseAdapter()
        val videoOutput = createVideoOutput()
        val videoCapture = createVideoCapture(videoOutput)
        addAndAttachUseCases(videoCapture)
        val cameraControl = cameraUseCaseAdapter.cameraControl as CameraControlInternal

        videoOutput.updateIsSourceStreamRequired(true)
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(cameraControl.isInVideoUsage).isTrue()

        // Act 1 - unbind before recording completes and check if isRecording is false.
        detachAndRemoveUseCases(videoCapture)
        assertThat(cameraControl.isInVideoUsage).isFalse()

        // Act 2 - rebind and start new recording, check if isRecording is true now.
        videoOutput.updateIsSourceStreamRequired(false)
        addAndAttachUseCases(videoCapture)
        videoOutput.updateIsSourceStreamRequired(true)
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(cameraControl.isInVideoUsage).isTrue()
    }

    @Test
    fun updateVideoUsage_whenLifecycleStoppedBeforeCompletingRecording() {
        setupCamera()
        createCameraUseCaseAdapter()
        val videoOutput = createVideoOutput()
        val videoCapture = createVideoCapture(videoOutput)
        addAndAttachUseCases(videoCapture)
        val cameraControl = cameraUseCaseAdapter.cameraControl as CameraControlInternal

        videoOutput.updateIsSourceStreamRequired(true)
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(cameraControl.isInVideoUsage).isTrue()

        // Act - lifecycle stopped (detachUseCases).
        cameraUseCaseAdapter.detachUseCases()
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(cameraControl.isInVideoUsage).isFalse()
    }

    @Test
    fun sessionConfigOutputConfig_propagatesPhysicalCameraId_forActiveAndInactiveStream() {
        setupCamera()
        createCameraUseCaseAdapter()
        val physicalCameraId = "2"
        val videoOutput =
            createVideoOutput(streamInfo = createStreamInfo(streamState = StreamState.ACTIVE))
        val videoCapture =
            createVideoCapture(videoOutput = videoOutput).apply {
                setPhysicalCameraId(physicalCameraId)
            }

        addAndAttachUseCases(videoCapture)

        assertThat(videoCapture.sessionConfig.outputConfigs.single().physicalCameraId)
            .isEqualTo(physicalCameraId)

        videoOutput.updateStreamInfo(createStreamInfo(streamState = StreamState.INACTIVE))
        shadowOf(Looper.getMainLooper()).idle()

        assertThat(videoCapture.sessionConfig.outputConfigs.single().physicalCameraId)
            .isEqualTo(physicalCameraId)
    }

    private fun assertCustomOrderedResolutions(
        videoCapture: VideoCapture<out VideoOutput>,
        vararg expectedResolutions: Size,
    ) {
        val resolutions = videoCapture.customOrderedResolutions
        assertThat(resolutions).containsExactlyElementsIn(expectedResolutions).inOrder()
    }

    private fun createTransformationInfo(
        cropRect: Rect,
        rotationDegrees: Int = 0,
        targetRotation: Int = Surface.ROTATION_0,
        hasCameraTransform: Boolean = true,
        sensorToBufferTransform: Matrix = Matrix(),
        mirroring: Boolean = false,
    ): TransformationInfo =
        TransformationInfo.of(
            cropRect,
            rotationDegrees,
            targetRotation,
            hasCameraTransform,
            sensorToBufferTransform,
            mirroring,
        )

    private fun createStreamInfo(
        streamId: Int = StreamInfo.STREAM_ID_ANY,
        streamState: StreamState = StreamState.ACTIVE,
        transformationInfo: TransformationInfo? = null,
    ) = StreamInfo.of(streamId, streamState, transformationInfo)

    private fun createVideoEncoderInfo(
        canSwapWidthHeight: Boolean = true,
        widthAlignment: Int = 1,
        heightAlignment: Int = 1,
        supportedWidths: Range<Int> = Range.create(1, Integer.MAX_VALUE),
        supportedHeights: Range<Int> = Range.create(1, Integer.MAX_VALUE),
    ): VideoEncoderInfo {
        return FakeVideoEncoderInfo(
            canSwapWidthHeight = canSwapWidthHeight,
            widthAlignment = widthAlignment,
            heightAlignment = heightAlignment,
            supportedWidths = supportedWidths,
            supportedHeights = supportedHeights,
        )
    }

    /** Creates [VideoCapabilities] that report [dynamicRanges] and delegate the rest. */
    private fun createVideoCapabilitiesWithDynamicRanges(
        dynamicRanges: Set<DynamicRange>,
        delegate: VideoCapabilities = CAMERA_0_VIDEO_CAPABILITIES,
    ): VideoCapabilities =
        object : VideoCapabilities by delegate {
            override fun getSupportedDynamicRanges(): Set<DynamicRange> = dynamicRanges
        }

    private fun createVideoOutput(
        streamInfo: StreamInfo = createStreamInfo(),
        mediaSpec: MediaSpec? = createMediaSpec(),
        videoCapabilities: VideoCapabilities = CAMERA_0_VIDEO_CAPABILITIES,
        profilesResolver: EncoderProfilesResolver = CAMERA_0_PROFILES_RESOLVER,
        onValidateConfigException: IllegalArgumentException? = null,
        surfaceRequestListener: (SurfaceRequest, Timebase) -> Unit = { surfaceRequest, _ ->
            surfaceRequest.willNotProvideSurface()
        },
    ): TestVideoOutput =
        TestVideoOutput(
            streamInfo,
            mediaSpec,
            videoCapabilities,
            profilesResolver,
            onValidateConfigException,
        ) { surfaceRequest, timebase ->
            surfaceRequestsToRelease.add(surfaceRequest)
            surfaceRequestListener.invoke(surfaceRequest, timebase)
        }

    /**
     * Creates a [VideoOutput] that only implements the public API, like an app's custom output.
     *
     * It reports a fake video encoder info since Robolectric doesn't have real codecs.
     */
    private fun createCustomVideoOutput(onSurfaceRequested: (SurfaceRequest) -> Unit): VideoOutput =
        object : VideoOutput {
            override fun onSurfaceRequested(request: SurfaceRequest) {
                surfaceRequestsToRelease.add(request)
                onSurfaceRequested(request)
                request.willNotProvideSurface()
            }

            override fun getVideoEncoderInfoFinder(): VideoEncoderInfo.Finder =
                VideoEncoderInfo.Finder { _ ->
                    createVideoEncoderInfo()
                }
        }

    private fun createMediaSpec(
        outputFormat: Int? = null,
        qualitySelector: QualitySelector = DEFAULT_QUALITY_SELECTOR,
        @AspectRatio.Ratio aspectRatio: Int? = null,
        videoMimeType: String? = null,
    ): MediaSpec {
        return MediaSpec.builder()
            .apply { outputFormat?.let { setOutputFormat(it) } }
            .configureVideo { config ->
                config.setQualitySelector(qualitySelector)
                aspectRatio?.let { config.setAspectRatio(it) }
                videoMimeType?.let { config.setMimeType(it) }
            }
            .build()
    }

    private class TestVideoOutput(
        streamInfo: StreamInfo,
        mediaSpec: MediaSpec?,
        val videoCapabilities: VideoCapabilities = CAMERA_0_VIDEO_CAPABILITIES,
        val profilesResolver: EncoderProfilesResolver,
        val onVerifyConfigException: IllegalArgumentException? = null,
        val surfaceRequestCallback: (SurfaceRequest, Timebase) -> Unit,
    ) : VideoOutput {
        val sourceStateCalls = mutableListOf<VideoOutput.SourceState>()

        override fun onSourceStateChanged(sourceState: VideoOutput.SourceState) {
            sourceStateCalls.add(sourceState)
        }

        private val streamInfoObservable: MutableStateObservable<StreamInfo> =
            MutableStateObservable.withInitialState(streamInfo)

        private val mediaSpecObservable: MutableStateObservable<MediaSpec> =
            MutableStateObservable.withInitialState(mediaSpec)

        private val isSourceStreamRequiredObservable: MutableStateObservable<Boolean> =
            MutableStateObservable.withInitialState(false)

        override fun onValidateConfig() {
            onVerifyConfigException?.let { throw it }
        }

        override fun onSurfaceRequested(surfaceRequest: SurfaceRequest) {
            surfaceRequestCallback.invoke(surfaceRequest, Timebase.UPTIME)
        }

        override fun onSurfaceRequested(
            surfaceRequest: SurfaceRequest,
            timebase: Timebase,
            hasGlProcessing: Boolean,
        ) {
            surfaceRequestCallback.invoke(surfaceRequest, timebase)
        }

        override fun getStreamInfo(): Observable<StreamInfo> = streamInfoObservable

        override fun getMediaSpec(): Observable<MediaSpec> = mediaSpecObservable

        override fun isSourceStreamRequired(): Observable<Boolean> =
            isSourceStreamRequiredObservable

        fun updateIsSourceStreamRequired(isRequired: Boolean) {
            isSourceStreamRequiredObservable.setState(isRequired)
        }

        /** The video encoder info finder, or `null` to use the default one. */
        var customVideoEncoderInfoFinder: VideoEncoderInfo.Finder? = null

        override fun getVideoEncoderInfoFinder(): VideoEncoderInfo.Finder =
            customVideoEncoderInfoFinder ?: super.getVideoEncoderInfoFinder()

        override fun getMediaCapabilities(
            cameraInfo: CameraInfo,
            sessionType: Int,
        ): VideoCapabilities {
            return videoCapabilities
        }

        override fun getEncoderProfilesResolver(
            cameraInfo: CameraInfo,
            sessionType: Int,
        ): EncoderProfilesResolver = profilesResolver

        fun updateStreamInfo(streamInfo: StreamInfo) {
            streamInfoObservable.setState(streamInfo)
        }

        override fun isQualitySelectorDefault(): Boolean {
            val currentSelector = mediaSpec.fetchData().get()?.videoSpec?.qualitySelector
            // For tests, both null and the default are considered as default quality
            // selector.
            return currentSelector == null || currentSelector == DEFAULT_QUALITY_SELECTOR
        }
    }

    private fun addAndAttachUseCases(
        vararg useCases: UseCase,
        featureGroup: ResolvedFeatureGroup? = null,
    ) {
        cameraUseCaseAdapter.addUseCases(useCases.asList(), featureGroup)
        cameraUseCaseAdapter.attachUseCases()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun detachAndRemoveUseCases(vararg useCases: UseCase) {
        cameraUseCaseAdapter.detachUseCases()
        cameraUseCaseAdapter.removeUseCases(useCases.asList())
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun createCameraUseCaseAdapter(lensFacing: Int = LENS_FACING_BACK) {
        val cameraSelector =
            if (lensFacing == LENS_FACING_FRONT) DEFAULT_FRONT_CAMERA else DEFAULT_BACK_CAMERA
        cameraUseCaseAdapter = CameraUtil.createCameraUseCaseAdapter(context, cameraSelector)
    }

    private fun createVideoCapture(
        videoOutput: VideoOutput? = null,
        targetRotation: Int? = null,
        mirrorMode: Int? = null,
        targetResolution: Size? = null,
        sessionType: Int? = null,
        targetFrameRate: Range<Int>? = null,
        dynamicRange: DynamicRange? = null,
        videoEncoderInfoFinder: VideoEncoderInfo.Finder? = null,
        customOrderedResolutions: List<Size>? = null,
        resolutionSelector: ResolutionSelector? = null,
        isSurfaceProcessingForceEnabled: Boolean = false,
        templateType: Int? = null,
    ): VideoCapture<VideoOutput> {
        val output = videoOutput ?: createVideoOutput()
        // The video encoder info is provided by the video output, which owns the encoder.
        if (output is TestVideoOutput) {
            output.customVideoEncoderInfoFinder =
                videoEncoderInfoFinder ?: VideoEncoderInfo.Finder { _ -> createVideoEncoderInfo() }
        } else {
            check(videoEncoderInfoFinder == null) {
                "A video encoder info finder can only be set to a TestVideoOutput"
            }
        }
        return VideoCapture.Builder(output)
            .setSessionOptionUnpacker { _, _, builder ->
                templateType?.let { builder.setTemplateType(it) }
            }
            .apply {
                targetRotation?.let { setTargetRotation(it) }
                mirrorMode?.let { setMirrorMode(it) }
                targetResolution?.let { setTargetResolution(it) }
                sessionType?.let { mutableConfig.insertOption(OPTION_SESSION_TYPE, it) }
                targetFrameRate?.let { setTargetFrameRate(it) }
                dynamicRange?.let { setDynamicRange(it) }
                customOrderedResolutions?.let { setCustomOrderedResolutions(it) }
                resolutionSelector?.let { setResolutionSelector(resolutionSelector) }
                if (isSurfaceProcessingForceEnabled) {
                    setSurfaceProcessingForceEnabled()
                }
            }
            .build()
    }

    private fun createFakeEffect(
        processor: FakeSurfaceProcessorInternal = createFakeSurfaceProcessor()
    ) = FakeSurfaceEffect(VIDEO_CAPTURE, processor)

    private fun createFakeSurfaceProcessor(
        executor: Executor = mainThreadExecutor(),
        autoCloseSurfaceOutput: Boolean = true,
    ) = FakeSurfaceProcessorInternal(executor, autoCloseSurfaceOutput)

    private fun createBackgroundHandler(): Handler {
        val handler =
            Handler(
                HandlerThread("VideoCaptureTest").run {
                    start()
                    looper
                }
            )
        handlersToRelease.add(handler)
        return handler
    }

    private fun setSuggestedStreamSpec(
        resolution: Size,
        originalConfiguredResolution: Size? = null,
        sessionType: Int? = DEFAULT_SESSION_TYPE,
        expectedFrameRate: Range<Int> = StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED,
        dynamicRange: DynamicRange? = null,
    ) {
        setSuggestedStreamSpec(
            StreamSpec.builder(resolution)
                .apply {
                    sessionType?.let { setSessionType(sessionType) }
                    setExpectedFrameRateRange(expectedFrameRate)
                    dynamicRange?.let { setDynamicRange(dynamicRange) }
                    originalConfiguredResolution?.let {
                        setOriginalConfiguredResolution(originalConfiguredResolution)
                    }
                }
                .build()
        )
    }

    private fun setSuggestedStreamSpec(streamSpec: StreamSpec) {
        surfaceManager.setSuggestedStreamSpec(
            CAMERA_ID_0,
            VideoCaptureConfig::class.java,
            streamSpec,
        )
    }

    private fun setupCamera(
        cameraId: String = CAMERA_ID_0,
        lensFacing: Int = LENS_FACING_BACK,
        sensorRotation: Int = 0,
        hasTransform: Boolean = true,
        supportedResolutions: Map<Int, List<Size>> = SUPPORTED_RESOLUTION_MAP,
        isHighSpeedSupported: Boolean = true,
        supportedHighSpeedResolutions: Map<Range<Int>, List<Size>> =
            HIGH_SPEED_SUPPORTED_RESOLUTION_MAP,
        profiles: Map<Int, EncoderProfilesProxy> = CAMERA_0_PROFILES,
        timebase: Timebase = Timebase.UPTIME,
        cameraQuirks: List<Quirk>? = null,
        supportedFrameRateRanges: Set<Range<Int>>? = null,
    ) {
        cameraInfo =
            FakeCameraInfoInternal(cameraId, sensorRotation, lensFacing).apply {
                supportedResolutions.forEach { (format, resolutions) ->
                    setSupportedResolutions(format, resolutions)
                }
                this.isHighSpeedSupported = isHighSpeedSupported
                supportedHighSpeedResolutions.forEach {
                    setSupportedHighSpeedResolutions(it.key, it.value)
                }
                encoderProfilesProvider =
                    FakeEncoderProfilesProvider.Builder().addAll(profiles).build()
                setTimebase(timebase)
                cameraQuirks?.forEach { quirk -> addCameraQuirk(quirk) }
                supportedFrameRateRanges?.let { setSupportedFrameRateRanges(it) }
            }
        camera = FakeCamera(cameraId, null, cameraInfo)
        camera.hasTransform = hasTransform

        cameraFactory = FakeCameraFactory().apply { insertDefaultBackCamera(cameraId) { camera } }

        initCameraX()
    }

    private fun initCameraX() {
        surfaceManager = FakeCameraDeviceSurfaceManager()

        val cameraXConfig =
            CameraXConfig.Builder.fromConfig(FakeAppConfig.create())
                .setCameraFactoryProvider { _, _, _, _, _, _ -> cameraFactory }
                .setDeviceSurfaceManagerProvider { _, _, _, _ -> surfaceManager }
                .build()
        CameraXUtil.initialize(context, cameraXConfig).get()
    }

    private fun CameraInfoInternal.getRelativeRotation(
        targetRotation: Int,
        requireMirroring: Boolean,
    ) =
        getSensorRotationDegrees(targetRotation).let {
            if (requireMirroring) {
                within360(-it)
            } else it
        }

    private fun VideoCapture<*>.isSurfaceProcessingEnabled() = node != null

    private val VideoCapture<*>.customOrderedResolutions: List<Size>
        get() = (currentConfig as ImageOutputConfig).customOrderedResolutions

    companion object {
        private val CAMERA_0_QUALITY_SIZE: Map<Quality, Size> =
            mapOf(
                SD to RESOLUTION_480P,
                HD to RESOLUTION_720P,
                FHD to RESOLUTION_1080P,
                QHD to RESOLUTION_QHD,
                UHD to RESOLUTION_2160P,
                LOWEST to RESOLUTION_480P,
                HIGHEST to RESOLUTION_2160P,
            )

        private val FRAME_RATE_RANGE_FIXED_24 = Range(24, 24)
        private val FRAME_RATE_RANGE_FIXED_30 = Range(30, 30)

        private val SUPPORTED_RESOLUTION_MAP =
            mapOf(
                INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE to
                    listOf(
                            // 4:3
                            // UHD
                            Size(4000, 3000),
                            Size(3120, 2340),
                            // FHD
                            Size(1440, 1080),
                            // HD
                            Size(960, 720),
                            Size(1280, 960),
                            // SD
                            RESOLUTION_VGA,

                            // 16:9
                            // UHD
                            RESOLUTION_2160P,
                            // FHD
                            RESOLUTION_1080P,
                            // HD
                            RESOLUTION_720P,
                            // SD
                            Size(864, 480),
                            Size(736, 412),
                            Size(640, 360),

                            // Other rations
                            RESOLUTION_480P,
                            RESOLUTION_QHD,
                            RESOLUTION_QVGA,
                        )
                        .apply {
                            // Sort from large to small as default.
                            Collections.sort(this, CompareSizesByArea(true))
                        }
            )

        private val HIGH_SPEED_SUPPORTED_RESOLUTION_MAP = run {
            val resolutions = SUPPORTED_RESOLUTION_MAP[INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE]!!
            mapOf(
                FPS_30_120 to resolutions,
                FPS_120_120 to resolutions,
                FPS_30_240 to resolutions,
                FPS_240_240 to resolutions,
            )
        }

        private val FULL_QUALITY_PROFILES_MAP =
            mapOf(
                QUALITY_HIGH to PROFILES_2160P,
                QUALITY_2160P to PROFILES_2160P,
                QUALITY_QHD to PROFILES_QHD,
                QUALITY_1080P to PROFILES_1080P,
                QUALITY_720P to PROFILES_720P,
                QUALITY_480P to PROFILES_480P,
                QUALITY_LOW to PROFILES_480P,
            )

        private val HIGH_SPEED_FULL_QUALITY_PROFILES_MAP: Map<Int, EncoderProfilesProxy>
            get() =
                mapOf(
                    QUALITY_HIGH_SPEED_HIGH to PROFILES_HIGH_SPEED_2160P,
                    QUALITY_HIGH_SPEED_2160P to PROFILES_HIGH_SPEED_2160P,
                    QUALITY_HIGH_SPEED_1080P to PROFILES_HIGH_SPEED_1080P,
                    QUALITY_HIGH_SPEED_720P to PROFILES_HIGH_SPEED_720P,
                    QUALITY_HIGH_SPEED_480P to PROFILES_HIGH_SPEED_480P,
                    QUALITY_HIGH_SPEED_LOW to PROFILES_HIGH_SPEED_480P,
                )

        private val CAMERA_0_PROFILES =
            mapOf(
                QUALITY_HIGH to PROFILES_2160P,
                QUALITY_2160P to PROFILES_2160P,
                QUALITY_720P to PROFILES_720P,
                QUALITY_LOW to PROFILES_720P,
            )

        private val FULL_QUALITY_PROFILES_RESOLVER =
            createFakeEncoderProfilesResolver(FULL_QUALITY_PROFILES_MAP)

        private val HIGH_SPEED_FULL_QUALITY_PROFILES_RESOLVER =
            createFakeEncoderProfilesResolver(
                HIGH_SPEED_FULL_QUALITY_PROFILES_MAP,
                QUALITY_SOURCE_HIGH_SPEED,
            )

        private val CAMERA_0_PROFILES_RESOLVER =
            createFakeEncoderProfilesResolver(CAMERA_0_PROFILES)

        private val FULL_QUALITY_VIDEO_CAPABILITIES =
            createFakeVideoCapabilities(FULL_QUALITY_PROFILES_RESOLVER)

        private val HIGH_SPEED_FULL_QUALITY_VIDEO_CAPABILITIES =
            createFakeVideoCapabilities(HIGH_SPEED_FULL_QUALITY_PROFILES_RESOLVER)

        private val CAMERA_0_VIDEO_CAPABILITIES =
            createFakeVideoCapabilities(CAMERA_0_PROFILES_RESOLVER)

        private val DEFAULT_QUALITY_SELECTOR =
            QualitySelector.fromOrderedList(
                listOf(FHD, HD, SD),
                FallbackStrategy.higherQualityOrLowerThan(FHD),
            )

        /** Create a fake VideoCapabilities. */
        private fun createFakeVideoCapabilities(
            profilesResolver: EncoderProfilesResolver = FULL_QUALITY_PROFILES_RESOLVER,
            isStabilizationSupported: Boolean = false,
        ): VideoCapabilities {
            return object : VideoCapabilities {

                override fun getSupportedDynamicRanges(): Set<DynamicRange> {
                    return profilesResolver.supportedDynamicRanges
                }

                override fun getSupportedQualities(dynamicRange: DynamicRange): List<Quality> {
                    return profilesResolver.getSupportedQualities(dynamicRange)
                }

                override fun isQualitySupported(
                    quality: Quality,
                    dynamicRange: DynamicRange,
                ): Boolean {
                    return profilesResolver.isQualitySupported(quality, dynamicRange)
                }

                override fun isStabilizationSupported(): Boolean {
                    return isStabilizationSupported
                }

                override fun getResolution(quality: Quality, dynamicRange: DynamicRange): Size? {
                    return profilesResolver.getResolution(quality, dynamicRange)
                }
            }
        }

        private fun createFakeEncoderProfilesResolver(
            profileMap: Map<Int, EncoderProfilesProxy>,
            qualitySource: Int = QUALITY_SOURCE_REGULAR,
            supportedDynamicRanges: Set<DynamicRange> = setOf(DynamicRange.SDR),
        ): EncoderProfilesResolver {
            return EncoderProfilesResolver(
                FakeEncoderProfilesProvider.Builder().addAll(profileMap).build(),
                qualitySource,
                supportedDynamicRanges,
            )
        }
    }
}
