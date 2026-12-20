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

package androidx.camera.camera2.internal

import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.view.Surface
import androidx.camera.camera2.adapter.SupportedSurfaceCombination
import androidx.camera.camera2.impl.Camera2ImplConfig
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.common.CameraId
import androidx.camera.core.CompositionSettings
import androidx.camera.core.DynamicRange
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCapture.CaptureMode
import androidx.camera.core.UseCase
import androidx.camera.core.impl.AttachedSurfaceInfo
import androidx.camera.core.impl.CameraMode
import androidx.camera.core.impl.DeferrableSurface
import androidx.camera.core.impl.FrameRates.FRAME_RATE_UNLIMITED
import androidx.camera.core.impl.ImageCaptureConfig
import androidx.camera.core.impl.MutableOptionsBundle
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.SessionConfig.SESSION_TYPE_REGULAR
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED
import androidx.camera.core.impl.StreamUseCase
import androidx.camera.core.impl.SurfaceConfig
import androidx.camera.core.impl.UseCaseConfig
import androidx.camera.core.impl.UseCaseConfigFactory
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType
import androidx.camera.core.internal.utils.SizeUtil
import androidx.camera.core.streamsharing.StreamSharing
import androidx.camera.testing.fakes.FakeCamera
import androidx.camera.testing.impl.fakes.FakeUseCase
import androidx.camera.testing.impl.fakes.FakeUseCaseConfig
import androidx.camera.testing.impl.fakes.FakeUseCaseConfigFactory
import androidx.concurrent.futures.ResolvableFuture
import com.google.common.truth.Truth.assertThat
import com.google.common.util.concurrent.ListenableFuture
import junit.framework.TestCase
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@Config(minSdk = 33)
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
class StreamUseCaseUtilTest {
    private val streamUseCaseOption: androidx.camera.core.impl.Config.Option<Long> =
        androidx.camera.core.impl.Config.Option.create(
            "camera2.cameraCaptureSession.streamUseCase",
            Long::class.javaPrimitiveType!!,
        )

    private var mMockSurface1: DeferrableSurface =
        object : DeferrableSurface() {
            private val mSurfaceFuture: ListenableFuture<Surface> = ResolvableFuture.create()

            override fun provideSurface(): ListenableFuture<Surface> {
                // Return a never complete future.
                return mSurfaceFuture
            }
        }
    private var mMockSurface2: DeferrableSurface =
        object : DeferrableSurface() {
            private val mSurfaceFuture: ListenableFuture<Surface> = ResolvableFuture.create()

            override fun provideSurface(): ListenableFuture<Surface> {
                // Return a never complete future.
                return mSurfaceFuture
            }
        }
    private var mMockSurface3: DeferrableSurface =
        object : DeferrableSurface() {
            private val mSurfaceFuture: ListenableFuture<Surface> = ResolvableFuture.create()

            override fun provideSurface(): ListenableFuture<Surface> {
                // Return a never complete future.
                return mSurfaceFuture
            }
        }

    @After
    fun tearDown() {
        mMockSurface1.close()
        mMockSurface2.close()
        mMockSurface3.close()
    }

    @Test
    fun populateSurfaceToStreamUseCaseMapping_singlePreview() {
        val streamUseCaseMap: MutableMap<DeferrableSurface, Long> = mutableMapOf()
        val optionsBundle = MutableOptionsBundle.create()
        optionsBundle.insertOption(
            StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION,
            CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong(),
        )
        val sessionConfig =
            SessionConfig.Builder()
                .addSurface(mMockSurface1)
                .addImplementationOptions(Camera2ImplConfig(optionsBundle))
                .build()
        val useCaseConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.PREVIEW,
                imageFormat = ImageFormat.PRIVATE,
            )
        val sessionConfigs = mutableListOf(sessionConfig)
        val useCaseConfigs = mutableListOf(useCaseConfig)
        StreamUseCaseUtil.populateSurfaceToStreamUseCaseMapping(
            sessionConfigs,
            useCaseConfigs,
            streamUseCaseMap,
        )
        TestCase.assertTrue(
            streamUseCaseMap[mMockSurface1] ==
                CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong()
        )
    }

    @Test
    fun populateSurfaceToStreamUseCaseMapping_imageCaptureAndMeteringRepeat() {
        val streamUseCaseMap: MutableMap<DeferrableSurface, Long> = mutableMapOf()
        val optionsBundle = MutableOptionsBundle.create()
        optionsBundle.insertOption(
            StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION,
            CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_STILL_CAPTURE.toLong(),
        )
        val imageCaptureSessionConfig =
            SessionConfig.Builder()
                .addSurface(mMockSurface1)
                .addImplementationOptions(Camera2ImplConfig(optionsBundle))
                .build()
        val meteringRepeatingSessionConfig =
            SessionConfig.Builder().addSurface(mMockSurface2).build()
        val imageCaptureConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.IMAGE_CAPTURE,
                imageFormat = ImageFormat.YUV_420_888,
            )
        val meteringRepeatingConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.METERING_REPEATING,
                imageFormat = ImageFormat.PRIVATE,
            )
        val sessionConfigs =
            mutableListOf(imageCaptureSessionConfig, meteringRepeatingSessionConfig)
        val useCaseConfigs = mutableListOf(imageCaptureConfig, meteringRepeatingConfig)
        StreamUseCaseUtil.populateSurfaceToStreamUseCaseMapping(
            sessionConfigs,
            useCaseConfigs,
            streamUseCaseMap,
        )
        TestCase.assertTrue(
            streamUseCaseMap[mMockSurface1] ==
                CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_STILL_CAPTURE.toLong()
        )
        TestCase.assertTrue(
            streamUseCaseMap[mMockSurface2] ==
                CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong()
        )
    }

    @Test
    fun populateSurfaceToStreamUseCaseMapping_previewAndNoSurfaceVideoCapture() {
        val streamUseCaseMap: MutableMap<DeferrableSurface, Long> = mutableMapOf()
        val previewOptionsBundle = MutableOptionsBundle.create()
        previewOptionsBundle.insertOption(
            StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION,
            CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong(),
        )
        val previewSessionConfig =
            SessionConfig.Builder()
                .addSurface(mMockSurface1)
                .addImplementationOptions(Camera2ImplConfig(previewOptionsBundle))
                .build()
        val videoCaptureOptionsBundle = MutableOptionsBundle.create()
        videoCaptureOptionsBundle.insertOption(
            StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION,
            CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_RECORD.toLong(),
        )
        // VideoCapture doesn't contain a surface
        val videoCaptureSessionConfig =
            SessionConfig.Builder()
                .addImplementationOptions(Camera2ImplConfig(videoCaptureOptionsBundle))
                .build()
        val previewConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.PREVIEW,
                imageFormat = ImageFormat.PRIVATE,
            )
        val videoCaptureConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.VIDEO_CAPTURE,
                imageFormat = ImageFormat.PRIVATE,
            )
        val sessionConfigs = mutableListOf(previewSessionConfig, videoCaptureSessionConfig)
        val useCaseConfigs = mutableListOf(previewConfig, videoCaptureConfig)
        StreamUseCaseUtil.populateSurfaceToStreamUseCaseMapping(
            sessionConfigs,
            useCaseConfigs,
            streamUseCaseMap,
        )
        assertThat(streamUseCaseMap.size).isEqualTo(1)
        assertThat(streamUseCaseMap[mMockSurface1])
            .isEqualTo(CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong())
    }

    @Test
    fun populateSurfaceToStreamUseCaseMapping_previewAndImageCaptureAndMeteringRepeating_fallsBackToDefault() {
        val streamUseCaseMap: MutableMap<DeferrableSurface, Long> = mutableMapOf()
        val previewOptionsBundle =
            MutableOptionsBundle.create().apply {
                insertOption(
                    StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION,
                    CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong(),
                )
            }
        val imageCaptureOptionsBundle =
            MutableOptionsBundle.create().apply {
                insertOption(
                    StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION,
                    CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_STILL_CAPTURE.toLong(),
                )
            }
        val previewSessionConfig =
            SessionConfig.Builder()
                .addSurface(mMockSurface1)
                .addImplementationOptions(Camera2ImplConfig(previewOptionsBundle))
                .build()
        val imageCaptureSessionConfig =
            SessionConfig.Builder()
                .addSurface(mMockSurface2)
                .addImplementationOptions(Camera2ImplConfig(imageCaptureOptionsBundle))
                .build()
        val meteringRepeatingSessionConfig =
            SessionConfig.Builder().addSurface(mMockSurface3).build()
        val previewConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.PREVIEW,
                imageFormat = ImageFormat.PRIVATE,
            )
        val imageCaptureConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.IMAGE_CAPTURE,
                imageFormat = ImageFormat.JPEG,
            )
        val meteringRepeatingConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.METERING_REPEATING,
                imageFormat = ImageFormat.PRIVATE,
            )
        StreamUseCaseUtil.populateSurfaceToStreamUseCaseMapping(
            listOf(previewSessionConfig, imageCaptureSessionConfig, meteringRepeatingSessionConfig),
            listOf(previewConfig, imageCaptureConfig, meteringRepeatingConfig),
            streamUseCaseMap,
            allowEmptySurfaceStreamUseCase = true,
        )
        assertThat(streamUseCaseMap).isEmpty()
    }

    @Test
    fun populateSurfaceToStreamUseCaseMapping_previewVideoStillAndMeteringRepeating_fallsBackToDefault() {
        val streamUseCaseMap: MutableMap<DeferrableSurface, Long> = mutableMapOf()
        val streamSharingOptionsBundle =
            MutableOptionsBundle.create().apply {
                insertOption(
                    StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION,
                    CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW_VIDEO_STILL.toLong(),
                )
            }
        val streamSharingSessionConfig =
            SessionConfig.Builder()
                .addSurface(mMockSurface1)
                .addImplementationOptions(Camera2ImplConfig(streamSharingOptionsBundle))
                .build()
        val meteringRepeatingSessionConfig =
            SessionConfig.Builder().addSurface(mMockSurface2).build()
        val streamSharingConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.STREAM_SHARING,
                imageFormat = ImageFormat.PRIVATE,
            )
        val meteringRepeatingConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.METERING_REPEATING,
                imageFormat = ImageFormat.PRIVATE,
            )
        StreamUseCaseUtil.populateSurfaceToStreamUseCaseMapping(
            listOf(streamSharingSessionConfig, meteringRepeatingSessionConfig),
            listOf(streamSharingConfig, meteringRepeatingConfig),
            streamUseCaseMap,
            allowEmptySurfaceStreamUseCase = true,
        )
        assertThat(streamUseCaseMap).isEmpty()
    }

    @Test
    fun populateSurfaceToStreamUseCaseMapping_videoRecordAndImageCaptureAndMeteringRepeating_populatesStreamUseCases() {
        val streamUseCaseMap: MutableMap<DeferrableSurface, Long> = mutableMapOf()
        val videoRecordOptionsBundle =
            MutableOptionsBundle.create().apply {
                insertOption(
                    StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION,
                    CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_RECORD.toLong(),
                )
            }
        val imageCaptureOptionsBundle =
            MutableOptionsBundle.create().apply {
                insertOption(
                    StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION,
                    CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_STILL_CAPTURE.toLong(),
                )
            }
        val videoRecordSessionConfig =
            SessionConfig.Builder()
                .addSurface(mMockSurface1)
                .addImplementationOptions(Camera2ImplConfig(videoRecordOptionsBundle))
                .build()
        val imageCaptureSessionConfig =
            SessionConfig.Builder()
                .addSurface(mMockSurface2)
                .addImplementationOptions(Camera2ImplConfig(imageCaptureOptionsBundle))
                .build()
        val meteringRepeatingSessionConfig =
            SessionConfig.Builder().addSurface(mMockSurface3).build()
        val videoRecordConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.STREAM_SHARING,
                imageFormat = ImageFormat.PRIVATE,
            )
        val imageCaptureConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.IMAGE_CAPTURE,
                imageFormat = ImageFormat.JPEG,
            )
        val meteringRepeatingConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.METERING_REPEATING,
                imageFormat = ImageFormat.PRIVATE,
            )
        StreamUseCaseUtil.populateSurfaceToStreamUseCaseMapping(
            listOf(
                videoRecordSessionConfig,
                imageCaptureSessionConfig,
                meteringRepeatingSessionConfig,
            ),
            listOf(videoRecordConfig, imageCaptureConfig, meteringRepeatingConfig),
            streamUseCaseMap,
        )
        assertThat(streamUseCaseMap)
            .containsExactly(
                mMockSurface1,
                CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_RECORD.toLong(),
                mMockSurface2,
                CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_STILL_CAPTURE.toLong(),
                mMockSurface3,
                CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong(),
            )
    }

    @Test
    fun populateSurfaceToStreamUseCaseMapping_noSurfacePreviewAndImageCaptureAndMeteringRepeating_populatesStreamUseCases() {
        val streamUseCaseMap: MutableMap<DeferrableSurface, Long> = mutableMapOf()
        val previewOptionsBundle =
            MutableOptionsBundle.create().apply {
                insertOption(
                    StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION,
                    CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong(),
                )
            }
        val imageCaptureOptionsBundle =
            MutableOptionsBundle.create().apply {
                insertOption(
                    StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION,
                    CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_STILL_CAPTURE.toLong(),
                )
            }
        // Preview has no surface (e.g. no SurfaceProvider set).
        val previewSessionConfig =
            SessionConfig.Builder()
                .addImplementationOptions(Camera2ImplConfig(previewOptionsBundle))
                .build()
        val imageCaptureSessionConfig =
            SessionConfig.Builder()
                .addSurface(mMockSurface1)
                .addImplementationOptions(Camera2ImplConfig(imageCaptureOptionsBundle))
                .build()
        val meteringRepeatingSessionConfig =
            SessionConfig.Builder().addSurface(mMockSurface2).build()
        val previewConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.PREVIEW,
                imageFormat = ImageFormat.PRIVATE,
            )
        val imageCaptureConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.IMAGE_CAPTURE,
                imageFormat = ImageFormat.JPEG,
            )
        val meteringRepeatingConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.METERING_REPEATING,
                imageFormat = ImageFormat.PRIVATE,
            )
        // Without allowEmptySurfaceStreamUseCase (default non-fast-switch behavior), a zero-surface
        // SessionConfig in first position carrying STREAM_USE_CASE_STREAM_SPEC_OPTION aborts and
        // leaves the map empty.
        StreamUseCaseUtil.populateSurfaceToStreamUseCaseMapping(
            listOf(previewSessionConfig, imageCaptureSessionConfig, meteringRepeatingSessionConfig),
            listOf(previewConfig, imageCaptureConfig, meteringRepeatingConfig),
            streamUseCaseMap,
        )
        assertThat(streamUseCaseMap).isEmpty()

        // Without allowEmptySurfaceStreamUseCase, when a single-surface SessionConfig precedes a
        // zero-surface Preview (e.g. bindToLifecycle(imageCapture, preview) before
        // setSurfaceProvider), baseline behavior populates the active surfaces.
        StreamUseCaseUtil.populateSurfaceToStreamUseCaseMapping(
            listOf(imageCaptureSessionConfig, previewSessionConfig, meteringRepeatingSessionConfig),
            listOf(imageCaptureConfig, previewConfig, meteringRepeatingConfig),
            streamUseCaseMap,
        )
        assertThat(streamUseCaseMap)
            .containsExactly(
                mMockSurface1,
                CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_STILL_CAPTURE.toLong(),
                mMockSurface2,
                CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong(),
            )
        streamUseCaseMap.clear()

        // With allowEmptySurfaceStreamUseCase = true (dynamic UseCase switching), stream use cases
        // are populated for the active surfaces regardless of ordering.
        StreamUseCaseUtil.populateSurfaceToStreamUseCaseMapping(
            listOf(previewSessionConfig, imageCaptureSessionConfig, meteringRepeatingSessionConfig),
            listOf(previewConfig, imageCaptureConfig, meteringRepeatingConfig),
            streamUseCaseMap,
            allowEmptySurfaceStreamUseCase = true,
        )
        assertThat(streamUseCaseMap)
            .containsExactly(
                mMockSurface1,
                CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_STILL_CAPTURE.toLong(),
                mMockSurface2,
                CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong(),
            )
    }

    @Test
    fun getStreamSpecImplementationOptions() {
        val result: Camera2ImplConfig =
            StreamUseCaseUtil.getStreamSpecImplementationOptions(
                getFakeUseCaseConfigWithOptions(
                    camera2InteropOverride = true,
                    isZslDisabled = false,
                    isZslCaptureMode = false,
                    captureType = CaptureType.PREVIEW,
                    imageFormat = ImageFormat.PRIVATE,
                )
            )
        TestCase.assertTrue(
            result.retrieveOption(streamUseCaseOption) == TEST_STREAM_USE_CASE_OPTION_VALUE
        )
        result.retrieveOption(UseCaseConfig.OPTION_ZSL_DISABLED)?.let { TestCase.assertFalse(it) }
        TestCase.assertTrue(
            (result.retrieveOption(ImageCaptureConfig.OPTION_IMAGE_CAPTURE_MODE) ==
                TEST_OPTION_IMAGE_CAPTURE_MODE_VALUE)
        )
        TestCase.assertTrue(
            (result.retrieveOption(UseCaseConfig.OPTION_INPUT_FORMAT) == ImageFormat.PRIVATE)
        )
    }

    @Test
    fun isStreamUseCaseSupported_streamUseCaseNotAvailable() {
        TestCase.assertFalse(StreamUseCaseUtil.isStreamUseCaseSupported(getCameraMetadata(true)))
    }

    @Test
    fun shouldUseStreamUseCase_cameraModeNotSupported() {
        TestCase.assertFalse(
            StreamUseCaseUtil.shouldUseStreamUseCase(
                SupportedSurfaceCombination.FeatureSettings(
                    CameraMode.CONCURRENT_CAMERA,
                    DynamicRange.BIT_DEPTH_8_BIT,
                )
            )
        )
    }

    @Test
    fun shouldUseStreamUseCase_bitDepthNotSupported() {
        TestCase.assertFalse(
            StreamUseCaseUtil.shouldUseStreamUseCase(
                SupportedSurfaceCombination.FeatureSettings(
                    CameraMode.DEFAULT,
                    DynamicRange.BIT_DEPTH_10_BIT,
                )
            )
        )
    }

    @Test
    fun shouldUseStreamUseCase_highSpeedNotSupported() {
        TestCase.assertFalse(
            StreamUseCaseUtil.shouldUseStreamUseCase(
                SupportedSurfaceCombination.FeatureSettings(
                    CameraMode.DEFAULT,
                    DynamicRange.BIT_DEPTH_8_BIT,
                    isHighSpeedOn = true,
                )
            )
        )
    }

    @Test
    fun containsZslUseCase_isZslUseCase() {
        val useCaseConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = true,
                captureType = CaptureType.IMAGE_CAPTURE,
                imageFormat = ImageFormat.JPEG,
            )
        val useCaseConfigList = mutableListOf(useCaseConfig)
        TestCase.assertTrue(StreamUseCaseUtil.containsZslUseCase(listOf(), useCaseConfigList))
    }

    @Test
    fun containsZslUseCase_isZslUseCase_ZslDisabled() {
        val useCaseConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = true,
                isZslCaptureMode = true,
                captureType = CaptureType.IMAGE_CAPTURE,
                imageFormat = ImageFormat.JPEG,
            )
        val useCaseConfigList = mutableListOf(useCaseConfig)
        TestCase.assertFalse(StreamUseCaseUtil.containsZslUseCase(listOf(), useCaseConfigList))
    }

    @Test
    fun containsZslUseCase_isZslSurface() {
        val attachedSurfaces =
            mutableListOf(
                getFakeAttachedSurfaceInfo(
                    camera2InteropOverride = true,
                    isZslDisabled = false,
                    isZslCaptureMode = true,
                    captureType = CaptureType.IMAGE_CAPTURE,
                    imageFormat = ImageFormat.JPEG,
                )
            )
        TestCase.assertTrue(StreamUseCaseUtil.containsZslUseCase(attachedSurfaces, listOf()))
    }

    @Test
    fun containsZslUseCase_isZslSurface_ZslDisabled() {
        val attachedSurfaces =
            mutableListOf(
                getFakeAttachedSurfaceInfo(
                    camera2InteropOverride = true,
                    isZslDisabled = true,
                    isZslCaptureMode = true,
                    captureType = CaptureType.IMAGE_CAPTURE,
                    imageFormat = ImageFormat.JPEG,
                )
            )
        TestCase.assertFalse(StreamUseCaseUtil.containsZslUseCase(attachedSurfaces, listOf()))
    }

    @Test
    fun populateStreamUseCaseStreamSpecOption_camera2InteropOverride_singleNewUseCase() {
        val suggestedStreamSpecMap: MutableMap<UseCaseConfig<*>, StreamSpec> = mutableMapOf()
        val useCaseConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.PREVIEW,
                imageFormat = ImageFormat.PRIVATE,
            )
        suggestedStreamSpecMap[useCaseConfig] =
            getFakeStreamSpecFromFakeUseCaseConfig(useCaseConfig)
        StreamUseCaseUtil.populateStreamUseCaseStreamSpecOptionWithInteropOverride(
            getCameraMetadata(false),
            ArrayList(),
            suggestedStreamSpecMap,
            mutableMapOf(),
        )
        TestCase.assertTrue(
            suggestedStreamSpecMap[useCaseConfig]!!
                .implementationOptions!!
                .retrieveOption(StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION) ==
                TEST_STREAM_USE_CASE_OPTION_VALUE
        )
    }

    @Test
    fun populateStreamUseCaseStreamSpecOption_camera2InteropOverride_singleSurface() {
        val attachedSurfaces: MutableList<AttachedSurfaceInfo> =
            mutableListOf(
                getFakeAttachedSurfaceInfo(
                    camera2InteropOverride = true,
                    isZslDisabled = false,
                    isZslCaptureMode = false,
                    captureType = CaptureType.PREVIEW,
                    imageFormat = ImageFormat.PRIVATE,
                )
            )
        val attachedSurfaceStreamSpecMap: MutableMap<AttachedSurfaceInfo, StreamSpec> = HashMap()
        StreamUseCaseUtil.populateStreamUseCaseStreamSpecOptionWithInteropOverride(
            getCameraMetadata(false),
            attachedSurfaces,
            mutableMapOf(),
            attachedSurfaceStreamSpecMap,
        )
        TestCase.assertTrue(
            attachedSurfaceStreamSpecMap[attachedSurfaces[0]]!!
                .implementationOptions!!
                .retrieveOption(StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION) ==
                TEST_STREAM_USE_CASE_OPTION_VALUE
        )
    }

    @Test
    fun populateStreamUseCaseStreamSpecOption_camera2InteropOverride_useCaseAndSurface() {
        val suggestedStreamSpecMap: MutableMap<UseCaseConfig<*>, StreamSpec> = mutableMapOf()
        val useCaseConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.PREVIEW,
                imageFormat = ImageFormat.PRIVATE,
            )
        suggestedStreamSpecMap[useCaseConfig] =
            getFakeStreamSpecFromFakeUseCaseConfig(useCaseConfig)
        val attachedSurfaces: MutableList<AttachedSurfaceInfo> =
            mutableListOf(
                getFakeAttachedSurfaceInfo(
                    camera2InteropOverride = true,
                    isZslDisabled = false,
                    isZslCaptureMode = false,
                    captureType = CaptureType.PREVIEW,
                    imageFormat = ImageFormat.PRIVATE,
                )
            )
        val attachedSurfaceStreamSpecMap: MutableMap<AttachedSurfaceInfo, StreamSpec> =
            mutableMapOf()
        StreamUseCaseUtil.populateStreamUseCaseStreamSpecOptionWithInteropOverride(
            getCameraMetadata(false),
            attachedSurfaces,
            suggestedStreamSpecMap,
            attachedSurfaceStreamSpecMap,
        )
        TestCase.assertTrue(
            suggestedStreamSpecMap[useCaseConfig]!!
                .implementationOptions!!
                .retrieveOption(StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION) ==
                TEST_STREAM_USE_CASE_OPTION_VALUE
        )
        TestCase.assertTrue(
            attachedSurfaceStreamSpecMap[attachedSurfaces[0]]!!
                .implementationOptions!!
                .retrieveOption(StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION) ==
                TEST_STREAM_USE_CASE_OPTION_VALUE
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun populateStreamUseCaseStreamSpecOption_camera2InteropOverride_missingOverride() {
        val suggestedStreamSpecMap: MutableMap<UseCaseConfig<*>, StreamSpec> = mutableMapOf()
        val useCaseConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = false,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.PREVIEW,
                imageFormat = ImageFormat.PRIVATE,
            )
        suggestedStreamSpecMap[useCaseConfig] =
            getFakeStreamSpecFromFakeUseCaseConfig(useCaseConfig)
        val attachedSurfaces: MutableList<AttachedSurfaceInfo> =
            mutableListOf(
                getFakeAttachedSurfaceInfo(
                    camera2InteropOverride = true,
                    isZslDisabled = false,
                    isZslCaptureMode = false,
                    captureType = CaptureType.PREVIEW,
                    imageFormat = ImageFormat.PRIVATE,
                )
            )
        val attachedSurfaceStreamSpecMap: MutableMap<AttachedSurfaceInfo, StreamSpec> = HashMap()
        StreamUseCaseUtil.populateStreamUseCaseStreamSpecOptionWithInteropOverride(
            getCameraMetadata(false),
            attachedSurfaces,
            suggestedStreamSpecMap,
            attachedSurfaceStreamSpecMap,
        )
    }

    @Test
    fun populateStreamUseCaseStreamSpecOption_camera2InteropOverride_explicitDefaultAllUseCases() {
        val defaultUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong()
        val useCaseConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.PREVIEW,
                imageFormat = ImageFormat.PRIVATE,
                streamUseCaseOverrideValue = defaultUseCase,
            )
        val suggestedStreamSpecMap: MutableMap<UseCaseConfig<*>, StreamSpec> =
            mutableMapOf(useCaseConfig to getFakeStreamSpecFromFakeUseCaseConfig(useCaseConfig))
        val attachedSurface =
            getFakeAttachedSurfaceInfo(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.IMAGE_CAPTURE,
                imageFormat = ImageFormat.JPEG,
                streamUseCaseOverrideValue = defaultUseCase,
            )
        val attachedSurfaceStreamSpecMap: MutableMap<AttachedSurfaceInfo, StreamSpec> =
            mutableMapOf()

        val populated =
            StreamUseCaseUtil.populateStreamUseCaseStreamSpecOptionWithInteropOverride(
                getCameraMetadata(false),
                listOf(attachedSurface),
                suggestedStreamSpecMap,
                attachedSurfaceStreamSpecMap,
            )

        assertThat(populated).isTrue()
        assertThat(
                suggestedStreamSpecMap[useCaseConfig]!!
                    .implementationOptions!!
                    .retrieveOption(StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION)
            )
            .isEqualTo(defaultUseCase)
        assertThat(
                attachedSurfaceStreamSpecMap[attachedSurface]!!
                    .implementationOptions!!
                    .retrieveOption(StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION)
            )
            .isEqualTo(defaultUseCase)
    }

    @Test
    fun populateStreamUseCaseStreamSpecOption_camera2InteropOverride_explicitDefaultAndUnset() {
        val defaultUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong()
        val defaultConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.PREVIEW,
                imageFormat = ImageFormat.PRIVATE,
                streamUseCaseOverrideValue = defaultUseCase,
            )
        val unsetConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = false,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.IMAGE_CAPTURE,
                imageFormat = ImageFormat.JPEG,
            )
        val suggestedStreamSpecMap: MutableMap<UseCaseConfig<*>, StreamSpec> =
            mutableMapOf(
                defaultConfig to getFakeStreamSpecFromFakeUseCaseConfig(defaultConfig),
                unsetConfig to getFakeStreamSpecFromFakeUseCaseConfig(unsetConfig),
            )

        val populated =
            StreamUseCaseUtil.populateStreamUseCaseStreamSpecOptionWithInteropOverride(
                getCameraMetadata(false),
                emptyList(),
                suggestedStreamSpecMap,
                mutableMapOf(),
            )

        assertThat(populated).isFalse()
        assertThat(
                suggestedStreamSpecMap[defaultConfig]!!
                    .implementationOptions!!
                    .containsOption(StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION)
            )
            .isFalse()
    }

    @Test(expected = IllegalArgumentException::class)
    fun populateStreamUseCaseStreamSpecOption_camera2InteropOverride_explicitDefaultAndNonDefault() {
        val defaultConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.PREVIEW,
                imageFormat = ImageFormat.PRIVATE,
                streamUseCaseOverrideValue =
                    CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong(),
            )
        val nonDefaultConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.IMAGE_CAPTURE,
                imageFormat = ImageFormat.JPEG,
            )
        val suggestedStreamSpecMap: MutableMap<UseCaseConfig<*>, StreamSpec> =
            mutableMapOf(
                defaultConfig to getFakeStreamSpecFromFakeUseCaseConfig(defaultConfig),
                nonDefaultConfig to getFakeStreamSpecFromFakeUseCaseConfig(nonDefaultConfig),
            )

        StreamUseCaseUtil.populateStreamUseCaseStreamSpecOptionWithInteropOverride(
            getCameraMetadata(false),
            emptyList(),
            suggestedStreamSpecMap,
            mutableMapOf(),
        )
    }

    @Test
    fun populateSurfaceToStreamUseCaseMapping_allExplicitDefaultWithMeteringRepeating_isEmpty() {
        val streamUseCaseMap: MutableMap<DeferrableSurface, Long> = mutableMapOf()
        val optionsBundle = MutableOptionsBundle.create()
        optionsBundle.insertOption(
            StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION,
            CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong(),
        )
        val sessionConfig1 =
            SessionConfig.Builder()
                .addSurface(mMockSurface1)
                .addImplementationOptions(Camera2ImplConfig(optionsBundle))
                .build()
        val sessionConfig2 = SessionConfig.Builder().addSurface(mMockSurface2).build()
        val useCaseConfig1 =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.PREVIEW,
                imageFormat = ImageFormat.PRIVATE,
                streamUseCaseOverrideValue =
                    CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong(),
            )
        val useCaseConfig2 =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = false,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.METERING_REPEATING,
                imageFormat = ImageFormat.PRIVATE,
            )

        StreamUseCaseUtil.populateSurfaceToStreamUseCaseMapping(
            listOf(sessionConfig1, sessionConfig2),
            listOf(useCaseConfig1, useCaseConfig2),
            streamUseCaseMap,
        )

        assertThat(streamUseCaseMap).isEmpty()
    }

    @Test
    fun populateStreamUseCaseStreamSpecOption_multipleAttached_defaultAndUnset_returnsFalse() {
        val defaultUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong()
        val attachedDefault =
            getFakeAttachedSurfaceInfo(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.PREVIEW,
                imageFormat = ImageFormat.PRIVATE,
                streamUseCaseOverrideValue = defaultUseCase,
            )
        val attachedUnset =
            getFakeAttachedSurfaceInfo(
                camera2InteropOverride = false,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.IMAGE_CAPTURE,
                imageFormat = ImageFormat.JPEG,
            )
        val attachedStreamSpecMap = mutableMapOf<AttachedSurfaceInfo, StreamSpec>()

        val populated =
            StreamUseCaseUtil.populateStreamUseCaseStreamSpecOptionWithInteropOverride(
                getCameraMetadata(false),
                listOf(attachedDefault, attachedUnset),
                mutableMapOf(),
                attachedStreamSpecMap,
            )

        assertThat(populated).isFalse()
        assertThat(attachedStreamSpecMap).isEmpty()
    }

    @Test(expected = IllegalArgumentException::class)
    fun populateStreamUseCaseStreamSpecOption_multipleAttached_defaultAndNonDefault_throws() {
        val defaultUseCase = CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong()
        val attachedDefault =
            getFakeAttachedSurfaceInfo(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.PREVIEW,
                imageFormat = ImageFormat.PRIVATE,
                streamUseCaseOverrideValue = defaultUseCase,
            )
        val attachedNonDefault =
            getFakeAttachedSurfaceInfo(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.IMAGE_CAPTURE,
                imageFormat = ImageFormat.JPEG,
            )

        StreamUseCaseUtil.populateStreamUseCaseStreamSpecOptionWithInteropOverride(
            getCameraMetadata(false),
            listOf(attachedDefault, attachedNonDefault),
            mutableMapOf(),
            mutableMapOf(),
        )
    }

    @Test
    fun populateSurfaceToStreamUseCaseMapping_zeroSurfaceExplicitDefault_doesNotAbort() {
        val streamUseCaseMap: MutableMap<DeferrableSurface, Long> = mutableMapOf()
        val defaultOptions =
            MutableOptionsBundle.create().apply {
                insertOption(
                    StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION,
                    CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong(),
                )
            }
        val previewOptions =
            MutableOptionsBundle.create().apply {
                insertOption(
                    StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION,
                    CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong(),
                )
            }
        val emptyDefaultConfig =
            SessionConfig.Builder()
                .addImplementationOptions(Camera2ImplConfig(defaultOptions))
                .build()
        val previewConfig =
            SessionConfig.Builder()
                .addSurface(mMockSurface1)
                .addImplementationOptions(Camera2ImplConfig(previewOptions))
                .build()
        val useCaseConfig1 =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.IMAGE_CAPTURE,
                imageFormat = ImageFormat.JPEG,
                streamUseCaseOverrideValue =
                    CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong(),
            )
        val useCaseConfig2 =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.PREVIEW,
                imageFormat = ImageFormat.PRIVATE,
            )

        StreamUseCaseUtil.populateSurfaceToStreamUseCaseMapping(
            listOf(emptyDefaultConfig, previewConfig),
            listOf(useCaseConfig1, useCaseConfig2),
            streamUseCaseMap,
        )

        assertThat(streamUseCaseMap)
            .containsExactly(
                mMockSurface1,
                CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong(),
            )
    }

    @Test
    fun populateSurfaceToStreamUseCaseMapping_mixedExplicitDefaultAndPreviewWithMetering_isEmpty() {
        val streamUseCaseMap: MutableMap<DeferrableSurface, Long> = mutableMapOf()
        val defaultOptions =
            MutableOptionsBundle.create().apply {
                insertOption(
                    StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION,
                    CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong(),
                )
            }
        val previewOptions =
            MutableOptionsBundle.create().apply {
                insertOption(
                    StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION,
                    CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong(),
                )
            }
        val defaultConfig =
            SessionConfig.Builder()
                .addSurface(mMockSurface1)
                .addImplementationOptions(Camera2ImplConfig(defaultOptions))
                .build()
        val previewConfig =
            SessionConfig.Builder()
                .addSurface(mMockSurface2)
                .addImplementationOptions(Camera2ImplConfig(previewOptions))
                .build()
        val meteringConfig = SessionConfig.Builder().addSurface(mMockSurface3).build()
        val defaultUseCaseConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = true,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.IMAGE_CAPTURE,
                imageFormat = ImageFormat.JPEG,
                streamUseCaseOverrideValue =
                    CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_DEFAULT.toLong(),
            )
        val previewUseCaseConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = false,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.PREVIEW,
                imageFormat = ImageFormat.PRIVATE,
            )
        val meteringUseCaseConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = false,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.METERING_REPEATING,
                imageFormat = ImageFormat.PRIVATE,
            )

        StreamUseCaseUtil.populateSurfaceToStreamUseCaseMapping(
            listOf(defaultConfig, previewConfig, meteringConfig),
            listOf(defaultUseCaseConfig, previewUseCaseConfig, meteringUseCaseConfig),
            streamUseCaseMap,
        )

        assertThat(streamUseCaseMap).isEmpty()
    }

    @Test
    fun populateSurfaceToStreamUseCaseMapping_mixedUnsetNonMeteringAndPreview_isEmpty() {
        val streamUseCaseMap: MutableMap<DeferrableSurface, Long> = mutableMapOf()
        val previewOptions =
            MutableOptionsBundle.create().apply {
                insertOption(
                    StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION,
                    CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong(),
                )
            }
        val previewConfig =
            SessionConfig.Builder()
                .addSurface(mMockSurface1)
                .addImplementationOptions(Camera2ImplConfig(previewOptions))
                .build()
        val unsetConfig = SessionConfig.Builder().addSurface(mMockSurface2).build()
        val previewUseCaseConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = false,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.PREVIEW,
                imageFormat = ImageFormat.PRIVATE,
            )
        val unsetUseCaseConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = false,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.IMAGE_CAPTURE,
                imageFormat = ImageFormat.JPEG,
            )

        StreamUseCaseUtil.populateSurfaceToStreamUseCaseMapping(
            listOf(previewConfig, unsetConfig),
            listOf(previewUseCaseConfig, unsetUseCaseConfig),
            streamUseCaseMap,
        )

        assertThat(streamUseCaseMap).isEmpty()
    }

    @Test
    fun areStreamUseCasesAvailableForSurfaceConfigs_success() {
        val surfaceConfigList: MutableList<SurfaceConfig> =
            mutableListOf(
                SurfaceConfig.create(
                    SurfaceConfig.ConfigType.PRIV,
                    SurfaceConfig.ConfigSize.PREVIEW,
                    StreamUseCase.PREVIEW,
                )
            )
        TestCase.assertTrue(
            StreamUseCaseUtil.areStreamUseCasesAvailableForSurfaceConfigs(
                getCameraMetadata(false),
                surfaceConfigList,
            )
        )
    }

    @Test
    fun areStreamUseCasesAvailableForSurfaceConfigs_fail() {
        val surfaceConfigList: MutableList<SurfaceConfig> =
            mutableListOf(
                SurfaceConfig.create(
                    SurfaceConfig.ConfigType.PRIV,
                    SurfaceConfig.ConfigSize.PREVIEW,
                    StreamUseCase.PREVIEW,
                )
            )
        TestCase.assertFalse(
            StreamUseCaseUtil.areStreamUseCasesAvailableForSurfaceConfigs(
                getCameraMetadata(true),
                surfaceConfigList,
            )
        )
    }

    @Test
    fun areCaptureTypesEligible_success() {
        val surfaceConfigsWithStreamUseCase: MutableList<SurfaceConfig> =
            mutableListOf(
                SurfaceConfig.create(
                    SurfaceConfig.ConfigType.PRIV,
                    SurfaceConfig.ConfigSize.PREVIEW,
                    StreamUseCase.PREVIEW,
                ),
                SurfaceConfig.create(
                    SurfaceConfig.ConfigType.PRIV,
                    SurfaceConfig.ConfigSize.RECORD,
                    StreamUseCase.VIDEO_RECORD,
                ),
            )
        val surfaceConfigAttachedSurfaceInfoMap: MutableMap<Int, AttachedSurfaceInfo> = HashMap()
        surfaceConfigAttachedSurfaceInfoMap[0] =
            getFakeAttachedSurfaceInfo(
                camera2InteropOverride = false,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.PREVIEW,
                imageFormat = ImageFormat.PRIVATE,
            )
        val surfaceConfigUseCaseConfigMap: MutableMap<Int, UseCaseConfig<*>> = HashMap()
        surfaceConfigUseCaseConfigMap[1] =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = false,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.VIDEO_CAPTURE,
                imageFormat = ImageFormat.PRIVATE,
            )
        TestCase.assertTrue(
            StreamUseCaseUtil.areCaptureTypesEligible(
                surfaceConfigAttachedSurfaceInfoMap,
                surfaceConfigUseCaseConfigMap,
                surfaceConfigsWithStreamUseCase,
            )
        )
    }

    @Test
    fun areCaptureTypesEligible_fail() {
        val surfaceConfigsWithStreamUseCase: MutableList<SurfaceConfig> =
            mutableListOf(
                SurfaceConfig.create(
                    SurfaceConfig.ConfigType.PRIV,
                    SurfaceConfig.ConfigSize.PREVIEW,
                    StreamUseCase.PREVIEW,
                ),
                SurfaceConfig.create(
                    SurfaceConfig.ConfigType.PRIV,
                    SurfaceConfig.ConfigSize.RECORD,
                    StreamUseCase.VIDEO_RECORD,
                ),
            )
        val surfaceConfigAttachedSurfaceInfoMap: MutableMap<Int, AttachedSurfaceInfo> = HashMap()
        surfaceConfigAttachedSurfaceInfoMap[0] =
            getFakeAttachedSurfaceInfo(
                camera2InteropOverride = false,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.PREVIEW,
                imageFormat = ImageFormat.PRIVATE,
            )
        val surfaceConfigUseCaseConfigMap: MutableMap<Int, UseCaseConfig<*>> = HashMap()
        surfaceConfigUseCaseConfigMap[1] =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = false,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.PREVIEW,
                imageFormat = ImageFormat.PRIVATE,
            )
        TestCase.assertFalse(
            StreamUseCaseUtil.areCaptureTypesEligible(
                surfaceConfigAttachedSurfaceInfoMap,
                surfaceConfigUseCaseConfigMap,
                surfaceConfigsWithStreamUseCase,
            )
        )
    }

    @Test(expected = AssertionError::class)
    fun areCaptureTypesEligible_mappingError() {
        val surfaceConfigsWithStreamUseCase: MutableList<SurfaceConfig> =
            mutableListOf(
                SurfaceConfig.create(
                    SurfaceConfig.ConfigType.PRIV,
                    SurfaceConfig.ConfigSize.PREVIEW,
                    StreamUseCase.PREVIEW,
                ),
                SurfaceConfig.create(
                    SurfaceConfig.ConfigType.PRIV,
                    SurfaceConfig.ConfigSize.RECORD,
                    StreamUseCase.VIDEO_RECORD,
                ),
            )
        val surfaceConfigAttachedSurfaceInfoMap: Map<Int, AttachedSurfaceInfo> = HashMap()
        val surfaceConfigUseCaseConfigMap: MutableMap<Int, UseCaseConfig<*>> = HashMap()
        surfaceConfigUseCaseConfigMap[1] =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = false,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.VIDEO_CAPTURE,
                imageFormat = ImageFormat.PRIVATE,
            )
        StreamUseCaseUtil.areCaptureTypesEligible(
            surfaceConfigAttachedSurfaceInfoMap,
            surfaceConfigUseCaseConfigMap,
            surfaceConfigsWithStreamUseCase,
        )
    }

    @Test
    fun areCaptureTypesEligible_streamSharing_previewVideoStill_success() {
        val surfaceConfigsWithStreamUseCase: MutableList<SurfaceConfig> =
            mutableListOf(
                SurfaceConfig.create(
                    SurfaceConfig.ConfigType.PRIV,
                    SurfaceConfig.ConfigSize.PREVIEW,
                    StreamUseCase.PREVIEW_VIDEO_STILL,
                )
            )
        val useCaseConfigFactory: UseCaseConfigFactory = FakeUseCaseConfigFactory()
        val children: MutableSet<UseCase> =
            mutableSetOf(
                FakeUseCase(FakeUseCaseConfig.Builder().useCaseConfig, CaptureType.PREVIEW),
                FakeUseCase(FakeUseCaseConfig.Builder().useCaseConfig, CaptureType.IMAGE_CAPTURE),
                FakeUseCase(FakeUseCaseConfig.Builder().useCaseConfig, CaptureType.VIDEO_CAPTURE),
            )
        val streamSharing =
            StreamSharing(
                FakeCamera(),
                null,
                CompositionSettings.DEFAULT,
                CompositionSettings.DEFAULT,
                children,
                emptyList(),
                useCaseConfigFactory,
            )
        val surfaceConfigAttachedSurfaceInfoMap: Map<Int, AttachedSurfaceInfo> = mutableMapOf()
        val surfaceConfigUseCaseConfigMap: MutableMap<Int, UseCaseConfig<*>> = mutableMapOf()
        surfaceConfigUseCaseConfigMap[0] =
            streamSharing.getDefaultConfig(true, useCaseConfigFactory)!!
        TestCase.assertTrue(
            StreamUseCaseUtil.areCaptureTypesEligible(
                surfaceConfigAttachedSurfaceInfoMap,
                surfaceConfigUseCaseConfigMap,
                surfaceConfigsWithStreamUseCase,
            )
        )
    }

    @Test
    fun areCaptureTypesEligible_streamSharing_videoRecord_success() {
        val surfaceConfigsWithStreamUseCase: MutableList<SurfaceConfig> =
            mutableListOf(
                SurfaceConfig.create(
                    SurfaceConfig.ConfigType.PRIV,
                    SurfaceConfig.ConfigSize.PREVIEW,
                    StreamUseCase.VIDEO_RECORD,
                )
            )
        val surfaceConfigAttachedSurfaceInfoMap: MutableMap<Int, AttachedSurfaceInfo> =
            mutableMapOf()
        val surfaceConfigUseCaseConfigMap: Map<Int, UseCaseConfig<*>> = mutableMapOf()
        val captureTypes: MutableList<CaptureType> = ArrayList()
        captureTypes.add(CaptureType.PREVIEW)
        captureTypes.add(CaptureType.VIDEO_CAPTURE)
        surfaceConfigAttachedSurfaceInfoMap[0] =
            AttachedSurfaceInfo.create(
                SurfaceConfig.create(
                    SurfaceConfig.ConfigType.PRIV,
                    SurfaceConfig.ConfigSize.PREVIEW,
                ),
                ImageFormat.PRIVATE,
                SizeUtil.RESOLUTION_720P,
                DynamicRange.SDR,
                captureTypes,
                /*implementationOptions=*/ null,
                SESSION_TYPE_REGULAR,
                FRAME_RATE_RANGE_UNSPECIFIED,
                /*isStrictFrameRateRequired=*/ false,
                FRAME_RATE_UNLIMITED,
            )
        TestCase.assertTrue(
            StreamUseCaseUtil.areCaptureTypesEligible(
                surfaceConfigAttachedSurfaceInfoMap,
                surfaceConfigUseCaseConfigMap,
                surfaceConfigsWithStreamUseCase,
            )
        )
    }

    @Test
    fun areCaptureTypesEligible_streamSharing_fail() {
        val surfaceConfigsWithStreamUseCase: MutableList<SurfaceConfig> =
            mutableListOf(
                SurfaceConfig.create(
                    SurfaceConfig.ConfigType.PRIV,
                    SurfaceConfig.ConfigSize.PREVIEW,
                    StreamUseCase.VIDEO_RECORD,
                )
            )
        val surfaceConfigAttachedSurfaceInfoMap: MutableMap<Int, AttachedSurfaceInfo> =
            mutableMapOf()
        val surfaceConfigUseCaseConfigMap: Map<Int, UseCaseConfig<*>> = mutableMapOf()
        val captureTypes: MutableList<CaptureType> =
            mutableListOf(CaptureType.PREVIEW, CaptureType.IMAGE_CAPTURE, CaptureType.VIDEO_CAPTURE)
        surfaceConfigAttachedSurfaceInfoMap[0] =
            AttachedSurfaceInfo.create(
                SurfaceConfig.create(
                    SurfaceConfig.ConfigType.PRIV,
                    SurfaceConfig.ConfigSize.PREVIEW,
                ),
                ImageFormat.PRIVATE,
                SizeUtil.RESOLUTION_720P,
                DynamicRange.SDR,
                captureTypes,
                /*implementationOptions=*/ null,
                SESSION_TYPE_REGULAR,
                FRAME_RATE_RANGE_UNSPECIFIED,
                /*isStrictFrameRateRequired=*/ false,
                FRAME_RATE_UNLIMITED,
            )
        TestCase.assertFalse(
            StreamUseCaseUtil.areCaptureTypesEligible(
                surfaceConfigAttachedSurfaceInfoMap,
                surfaceConfigUseCaseConfigMap,
                surfaceConfigsWithStreamUseCase,
            )
        )
    }

    @Test
    fun populateStreamUseCaseStreamSpecOptionWithSupportedSurfaceConfigs_success() {
        val surfaceConfigsWithStreamUseCase: MutableList<SurfaceConfig> =
            mutableListOf(
                SurfaceConfig.create(
                    SurfaceConfig.ConfigType.PRIV,
                    SurfaceConfig.ConfigSize.PREVIEW,
                    StreamUseCase.PREVIEW,
                ),
                SurfaceConfig.create(
                    SurfaceConfig.ConfigType.PRIV,
                    SurfaceConfig.ConfigSize.RECORD,
                    StreamUseCase.VIDEO_RECORD,
                ),
            )
        val surfaceConfigAttachedSurfaceInfoMap: MutableMap<Int, AttachedSurfaceInfo> =
            mutableMapOf()
        val attachedSurfaceInfo =
            getFakeAttachedSurfaceInfo(
                camera2InteropOverride = false,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.PREVIEW,
                imageFormat = ImageFormat.PRIVATE,
            )
        surfaceConfigAttachedSurfaceInfoMap[0] = attachedSurfaceInfo
        val surfaceConfigUseCaseConfigMap: MutableMap<Int, UseCaseConfig<*>> = mutableMapOf()
        val useCaseConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = false,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.VIDEO_CAPTURE,
                imageFormat = ImageFormat.PRIVATE,
            )
        surfaceConfigUseCaseConfigMap[1] = useCaseConfig
        val attachedSurfaceStreamSpecMap: MutableMap<AttachedSurfaceInfo, StreamSpec> =
            mutableMapOf()
        val suggestedStreamSpecMap: MutableMap<UseCaseConfig<*>, StreamSpec> = mutableMapOf()
        suggestedStreamSpecMap[useCaseConfig] =
            getFakeStreamSpecFromFakeUseCaseConfig(useCaseConfig)
        StreamUseCaseUtil.populateStreamUseCaseStreamSpecOptionWithSupportedSurfaceConfigs(
            suggestedStreamSpecMap,
            attachedSurfaceStreamSpecMap,
            surfaceConfigAttachedSurfaceInfoMap,
            surfaceConfigUseCaseConfigMap,
            surfaceConfigsWithStreamUseCase,
        )
        TestCase.assertTrue(
            (attachedSurfaceStreamSpecMap[attachedSurfaceInfo]!!
                .implementationOptions!!
                .retrieveOption(StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION) ==
                CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong())
        )
        TestCase.assertTrue(
            (suggestedStreamSpecMap[useCaseConfig]!!
                .implementationOptions!!
                .retrieveOption(StreamUseCaseUtil.STREAM_USE_CASE_STREAM_SPEC_OPTION) ==
                CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_RECORD.toLong())
        )
    }

    @Test(expected = AssertionError::class)
    fun populateStreamUseCaseStreamSpecOptionWithSupportedSurfaceConfigs_mappingError() {
        val surfaceConfigsWithStreamUseCase: MutableList<SurfaceConfig> =
            mutableListOf(
                SurfaceConfig.create(
                    SurfaceConfig.ConfigType.PRIV,
                    SurfaceConfig.ConfigSize.PREVIEW,
                    StreamUseCase.PREVIEW,
                ),
                SurfaceConfig.create(
                    SurfaceConfig.ConfigType.PRIV,
                    SurfaceConfig.ConfigSize.RECORD,
                    StreamUseCase.VIDEO_RECORD,
                ),
            )
        val surfaceConfigAttachedSurfaceInfoMap: Map<Int, AttachedSurfaceInfo> = HashMap()
        val surfaceConfigUseCaseConfigMap: MutableMap<Int, UseCaseConfig<*>> = HashMap()
        val useCaseConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride = false,
                isZslDisabled = false,
                isZslCaptureMode = false,
                captureType = CaptureType.VIDEO_CAPTURE,
                imageFormat = ImageFormat.PRIVATE,
            )
        surfaceConfigUseCaseConfigMap[1] = useCaseConfig
        val attachedSurfaceStreamSpecMap: MutableMap<AttachedSurfaceInfo, StreamSpec> = HashMap()
        val suggestedStreamSpecMap: MutableMap<UseCaseConfig<*>, StreamSpec> = HashMap()
        suggestedStreamSpecMap[useCaseConfig] =
            getFakeStreamSpecFromFakeUseCaseConfig(useCaseConfig)
        StreamUseCaseUtil.populateStreamUseCaseStreamSpecOptionWithSupportedSurfaceConfigs(
            suggestedStreamSpecMap,
            attachedSurfaceStreamSpecMap,
            surfaceConfigAttachedSurfaceInfoMap,
            surfaceConfigUseCaseConfigMap,
            surfaceConfigsWithStreamUseCase,
        )
    }

    private fun getFakeUseCaseConfigWithOptions(
        camera2InteropOverride: Boolean,
        isZslDisabled: Boolean,
        isZslCaptureMode: Boolean,
        captureType: CaptureType,
        imageFormat: Int,
        streamUseCaseOverrideValue: Long = TEST_STREAM_USE_CASE_OPTION_VALUE,
    ): UseCaseConfig<*> {
        val fakeUseCaseConfigBuilder = FakeUseCaseConfig.Builder(captureType)
        val fakeConfig = fakeUseCaseConfigBuilder.mutableConfig
        if (camera2InteropOverride) {
            fakeConfig.insertOption(streamUseCaseOption, streamUseCaseOverrideValue)
        }
        fakeConfig.insertOption(UseCaseConfig.OPTION_ZSL_DISABLED, isZslDisabled)
        fakeConfig.insertOption(
            ImageCaptureConfig.OPTION_IMAGE_CAPTURE_MODE,
            if (isZslCaptureMode) ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG
            else TEST_OPTION_IMAGE_CAPTURE_MODE_VALUE,
        )
        fakeConfig.insertOption(ImageCaptureConfig.OPTION_INPUT_FORMAT, imageFormat)
        return fakeUseCaseConfigBuilder.useCaseConfig
    }

    private fun getFakeAttachedSurfaceInfo(
        camera2InteropOverride: Boolean,
        isZslDisabled: Boolean,
        isZslCaptureMode: Boolean,
        captureType: CaptureType,
        imageFormat: Int,
        streamUseCaseOverrideValue: Long = TEST_STREAM_USE_CASE_OPTION_VALUE,
    ): AttachedSurfaceInfo {
        val useCaseConfig =
            getFakeUseCaseConfigWithOptions(
                camera2InteropOverride,
                isZslDisabled,
                isZslCaptureMode,
                captureType,
                imageFormat,
                streamUseCaseOverrideValue,
            )
        val captureTypes: MutableList<CaptureType> = ArrayList()
        captureTypes.add(useCaseConfig.captureType)
        return AttachedSurfaceInfo.create(
            SurfaceConfig.create(SurfaceConfig.ConfigType.PRIV, SurfaceConfig.ConfigSize.PREVIEW),
            useCaseConfig.inputFormat,
            SizeUtil.RESOLUTION_720P,
            DynamicRange.SDR,
            captureTypes,
            StreamUseCaseUtil.getStreamSpecImplementationOptions(useCaseConfig),
            SESSION_TYPE_REGULAR,
            FRAME_RATE_RANGE_UNSPECIFIED,
            /*isStrictFrameRateRequired=*/ false,
            FRAME_RATE_UNLIMITED,
        )
    }

    private fun getFakeStreamSpecFromFakeUseCaseConfig(
        fakeUseCaseConfig: UseCaseConfig<*>
    ): StreamSpec {
        return StreamSpec.builder(SizeUtil.RESOLUTION_720P)
            .setDynamicRange(DynamicRange.UNSPECIFIED)
            .setImplementationOptions(
                StreamUseCaseUtil.getStreamSpecImplementationOptions(fakeUseCaseConfig)
            )
            .build()
    }

    private fun getCameraMetadata(
        noAvailableStreamUseCase: Boolean
    ): androidx.camera.camera2.pipe.CameraMetadata {
        return FakeCameraMetadata.fromTemplate(
            template = HighEndDeviceTemplate,
            cameraId = CameraId.fromCamera2Id(CAMERA_ID_0),
            characteristicsOverrides =
                if (noAvailableStreamUseCase) {
                    mapOf(CameraCharacteristics.SCALER_AVAILABLE_STREAM_USE_CASES to null)
                } else {
                    emptyMap()
                },
        )
    }

    companion object {
        private const val CAMERA_ID_0 = "0"
        private const val TEST_STREAM_USE_CASE_OPTION_VALUE =
            CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW.toLong()

        @CaptureMode
        private val TEST_OPTION_IMAGE_CAPTURE_MODE_VALUE =
            ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
    }
}
