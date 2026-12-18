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

package androidx.camera.video.internal.config

import android.media.EncoderProfiles.VideoProfile.HDR_DOLBY_VISION
import android.media.EncoderProfiles.VideoProfile.HDR_HDR10
import android.media.EncoderProfiles.VideoProfile.HDR_HDR10PLUS
import android.media.EncoderProfiles.VideoProfile.HDR_HLG
import android.media.MediaCodecInfo
import android.media.MediaFormat.MIMETYPE_VIDEO_APV
import android.media.MediaFormat.MIMETYPE_VIDEO_AV1
import android.media.MediaFormat.MIMETYPE_VIDEO_AVC
import android.media.MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION
import android.media.MediaFormat.MIMETYPE_VIDEO_HEVC
import android.media.MediaFormat.MIMETYPE_VIDEO_VP8
import android.media.MediaFormat.MIMETYPE_VIDEO_VP9
import android.media.MediaRecorder.VideoEncoder.DOLBY_VISION
import android.media.MediaRecorder.VideoEncoder.HEVC
import android.media.MediaRecorder.VideoEncoder.VP9
import android.util.Range
import android.util.Size
import androidx.camera.core.DynamicRange
import androidx.camera.core.DynamicRange.DOLBY_VISION_10_BIT
import androidx.camera.core.DynamicRange.DOLBY_VISION_8_BIT
import androidx.camera.core.DynamicRange.HDR10_10_BIT
import androidx.camera.core.DynamicRange.HDR10_10_BIT_SMPTE_2094_50
import androidx.camera.core.DynamicRange.HDR10_PLUS_10_BIT
import androidx.camera.core.DynamicRange.HLG_10_BIT
import androidx.camera.core.DynamicRange.HLG_10_BIT_SMPTE_2094_50
import androidx.camera.core.DynamicRange.SDR
import androidx.camera.core.DynamicRange.SDR_SMPTE_2094_50
import androidx.camera.core.SurfaceRequest.FRAME_RATE_RANGE_UNSPECIFIED
import androidx.camera.core.impl.EncoderProfilesProxy.VideoProfileProxy
import androidx.camera.core.impl.EncoderProfilesProxy.VideoProfileProxy.BIT_DEPTH_10
import androidx.camera.core.impl.EncoderProfilesProxy.VideoProfileProxy.BIT_DEPTH_8
import androidx.camera.core.impl.Timebase
import androidx.camera.testing.impl.EncoderProfilesUtil
import androidx.camera.testing.impl.fakes.FakeVideoEncoderInfo
import androidx.camera.video.MediaConstants.MIME_TYPE_UNSPECIFIED
import androidx.camera.video.VideoSpec
import androidx.camera.video.internal.VideoValidatedEncoderProfilesProxy
import androidx.camera.video.internal.config.VideoConfigUtil.VIDEO_FRAME_RATE_FIXED_DEFAULT
import androidx.camera.video.internal.encoder.VideoEncoderConfig
import androidx.camera.video.internal.encoder.VideoEncoderDataSpace
import androidx.camera.video.internal.encoder.VideoEncoderDataSpace.ENCODER_DATA_SPACE_BT2020_HLG
import androidx.camera.video.internal.encoder.VideoEncoderDataSpace.ENCODER_DATA_SPACE_BT709
import androidx.camera.video.internal.encoder.VideoEncoderDataSpace.ENCODER_DATA_SPACE_UNSPECIFIED
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadows.ShadowBuild

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class VideoConfigUtilTest {

    @After
    fun tearDown() {
        ShadowBuild.reset()
    }

    @Test
    fun resolveFrameRates_expectedCaptureFrameRateUnspecified_videoSpecUnspecified() {
        val videoSpec = VideoSpec.builder().build()
        val expectedCaptureFrameRateRange = FRAME_RATE_RANGE_UNSPECIFIED

        val result = VideoConfigUtil.resolveFrameRates(videoSpec, expectedCaptureFrameRateRange)

        assertThat(result.captureRate).isEqualTo(VIDEO_FRAME_RATE_FIXED_DEFAULT)
        assertThat(result.encodeRate).isEqualTo(VIDEO_FRAME_RATE_FIXED_DEFAULT)
    }

    @Test
    fun resolveFrameRates_expectedCaptureFrameRateSpecified_videoSpecUnspecified() {
        val videoSpec = VideoSpec.builder().build()
        val expectedCaptureFrameRateRange = Range(24, 60)

        val result = VideoConfigUtil.resolveFrameRates(videoSpec, expectedCaptureFrameRateRange)

        assertThat(result.captureRate).isEqualTo(60)
        assertThat(result.encodeRate).isEqualTo(60)
    }

    @Test
    fun resolveFrameRates_expectedCaptureFrameRateUnspecified_videoSpecSpecified() {
        val videoSpec = VideoSpec.builder().setEncodeFrameRate(30).build()
        val expectedCaptureFrameRateRange = FRAME_RATE_RANGE_UNSPECIFIED

        val result = VideoConfigUtil.resolveFrameRates(videoSpec, expectedCaptureFrameRateRange)

        assertThat(result.captureRate).isEqualTo(VIDEO_FRAME_RATE_FIXED_DEFAULT)
        assertThat(result.encodeRate).isEqualTo(30)
    }

    @Test
    fun resolveFrameRates_expectedCaptureFrameRateSpecified_videoSpecSpecified() {
        val videoSpec = VideoSpec.builder().setEncodeFrameRate(30).build()
        val expectedCaptureFrameRateRange = Range(24, 60)

        val result = VideoConfigUtil.resolveFrameRates(videoSpec, expectedCaptureFrameRateRange)

        assertThat(result.captureRate).isEqualTo(60)
        assertThat(result.encodeRate).isEqualTo(30)
    }

    @Test
    fun getDynamicRangeDefaultMime_returnsCorrectMime() {
        // SDR
        assertThat(VideoConfigUtil.getDynamicRangeDefaultMime(SDR)).isEqualTo(MIMETYPE_VIDEO_AVC)
        assertThat(VideoConfigUtil.getDynamicRangeDefaultMime(SDR_SMPTE_2094_50))
            .isEqualTo(MIMETYPE_VIDEO_AVC)

        // HLG
        assertThat(VideoConfigUtil.getDynamicRangeDefaultMime(HLG_10_BIT))
            .isEqualTo(MIMETYPE_VIDEO_HEVC)
        assertThat(VideoConfigUtil.getDynamicRangeDefaultMime(HLG_10_BIT_SMPTE_2094_50))
            .isEqualTo(MIMETYPE_VIDEO_HEVC)

        // HDR10 & HDR10+
        assertThat(VideoConfigUtil.getDynamicRangeDefaultMime(HDR10_10_BIT))
            .isEqualTo(MIMETYPE_VIDEO_HEVC)
        assertThat(VideoConfigUtil.getDynamicRangeDefaultMime(HDR10_10_BIT_SMPTE_2094_50))
            .isEqualTo(MIMETYPE_VIDEO_HEVC)
        assertThat(VideoConfigUtil.getDynamicRangeDefaultMime(HDR10_PLUS_10_BIT))
            .isEqualTo(MIMETYPE_VIDEO_HEVC)

        // Dolby Vision
        assertThat(VideoConfigUtil.getDynamicRangeDefaultMime(DOLBY_VISION_10_BIT))
            .isEqualTo(MIMETYPE_VIDEO_DOLBY_VISION)
        assertThat(VideoConfigUtil.getDynamicRangeDefaultMime(DOLBY_VISION_8_BIT))
            .isEqualTo(MIMETYPE_VIDEO_DOLBY_VISION)
    }

    @Test
    fun resolveCompatibleVideoProfile_unspecifiedMime_returnsFirstMatchingDynamicRange() {
        // Arrange: UNSPECIFIED MIME should ignore the media type and find the first compatible
        // profile
        val videoMime = MIME_TYPE_UNSPECIFIED
        val dynamicRange = HLG_10_BIT
        val profiles =
            listOf(
                VIDEO_PROFILE_DEFAULT, // SDR, 8-bit (Incompatible)
                VIDEO_PROFILE_VP9_HLG10, // HLG, 10-bit (Compatible)
                VIDEO_PROFILE_HEVC_HLG10, // HLG, 10-bit (Compatible)
            )

        // Act
        val result =
            VideoConfigUtil.resolveCompatibleVideoProfile(videoMime, dynamicRange, profiles)

        // Assert: Should return the first compatible one (VP9)
        assertThat(result).isEqualTo(VIDEO_PROFILE_VP9_HLG10)
    }

    @Test
    fun resolveCompatibleVideoProfile_specificMime_matchesBothMimeAndDynamicRange() {
        // Arrange
        val expectedProfileMap =
            mapOf(
                SDR to VIDEO_PROFILE_DEFAULT,
                HLG_10_BIT to VIDEO_PROFILE_HEVC_HLG10,
                HDR10_10_BIT to VIDEO_PROFILE_HEVC_HDR10,
                HDR10_PLUS_10_BIT to VIDEO_PROFILE_HEVC_HDR10_PLUS,
                DOLBY_VISION_10_BIT to VIDEO_PROFILE_DOLBY_VISION_10_BIT,
                DOLBY_VISION_8_BIT to VIDEO_PROFILE_DOLBY_VISION_8_BIT,
            )
        val encoderProfiles = createFakeEncoderProfiles(expectedProfileMap.values.toList())

        for ((dynamicRange, expectedVideoProfile) in expectedProfileMap) {

            // Act
            val result =
                VideoConfigUtil.resolveCompatibleVideoProfile(
                    expectedVideoProfile.mediaType,
                    dynamicRange,
                    encoderProfiles.videoProfiles,
                )

            // Assert
            assertThat(result).isEqualTo(expectedVideoProfile)
        }
    }

    @Test
    fun resolveCompatibleVideoProfile_mismatchingDynamicRange_returnsNull() {
        // Arrange: Requesting HLG 10-bit but only SDR or Dolby 8-bit are available
        val videoMime = MIME_TYPE_UNSPECIFIED
        val dynamicRange = HLG_10_BIT
        val profiles =
            listOf(
                VIDEO_PROFILE_DEFAULT, // SDR
                VIDEO_PROFILE_DOLBY_VISION_8_BIT, // Incompatible HDR
            )

        // Act
        val result =
            VideoConfigUtil.resolveCompatibleVideoProfile(videoMime, dynamicRange, profiles)

        // Assert
        assertThat(result).isNull()
    }

    @Test
    fun resolveCompatibleVideoProfile_mismatchingMime_returnsNull() {
        // Arrange: Requesting VP9 but only DOLBY_VISION is available
        val videoMime = MIMETYPE_VIDEO_VP9
        val dynamicRange = DOLBY_VISION_10_BIT
        val profiles = listOf(VIDEO_PROFILE_DOLBY_VISION_10_BIT)

        // Act
        val result =
            VideoConfigUtil.resolveCompatibleVideoProfile(videoMime, dynamicRange, profiles)

        // Assert
        assertThat(result).isNull()
    }

    @Test
    fun resolveCompatibleVideoProfile_mismatchingDynamicRangeBitDepth_returnsNull() {
        // Arrange: Requesting DOLBY_VISION 10-bit but only 8-bit is available
        val videoMime = MIMETYPE_VIDEO_DOLBY_VISION
        val dynamicRange = DOLBY_VISION_10_BIT
        val profiles = listOf(VIDEO_PROFILE_DOLBY_VISION_8_BIT)

        // Act
        val result =
            VideoConfigUtil.resolveCompatibleVideoProfile(videoMime, dynamicRange, profiles)

        // Assert
        assertThat(result).isNull()
    }

    @Test
    fun getSupportedDynamicRanges_sdrOnlyEncoders_neverIncludes10BitHdr() {
        listOf(MIMETYPE_VIDEO_AVC, MIMETYPE_VIDEO_VP8).forEach { mime ->
            val softwareEncoderInfo =
                FakeVideoEncoderInfo(isHardwareAccelerated = false, mime = mime)
            val hardwareEncoderInfo =
                FakeVideoEncoderInfo(isHardwareAccelerated = true, mime = mime)

            val softwareRanges =
                VideoConfigUtil.getSupportedDynamicRanges(mime, softwareEncoderInfo)
            val hardwareRanges =
                VideoConfigUtil.getSupportedDynamicRanges(mime, hardwareEncoderInfo)

            assertThat(softwareRanges).contains(SDR)
            assertThat(hardwareRanges).contains(SDR)
            assertThat(softwareRanges.none { it.bitDepth == DynamicRange.BIT_DEPTH_10_BIT })
                .isTrue()
            assertThat(hardwareRanges.none { it.bitDepth == DynamicRange.BIT_DEPTH_10_BIT })
                .isTrue()
        }
    }

    @Test
    fun getSupportedDynamicRanges_hevcHardware_returnsAllSupportedRanges() {
        val hardwareEncoderInfo =
            FakeVideoEncoderInfo(isHardwareAccelerated = true, mime = MIMETYPE_VIDEO_HEVC)
        val expectedRanges = VideoConfigUtil.getDynamicRangesForMime(MIMETYPE_VIDEO_HEVC)

        val result =
            VideoConfigUtil.getSupportedDynamicRanges(MIMETYPE_VIDEO_HEVC, hardwareEncoderInfo)

        assertThat(result).isEqualTo(expectedRanges)
        assertThat(result).contains(HLG_10_BIT)
        assertThat(result).contains(HDR10_10_BIT)
        assertThat(result).contains(HDR10_PLUS_10_BIT)
    }

    @Test
    fun getSupportedDynamicRanges_hevcSoftware_filtersOut10BitRanges() {
        // All software 10-bit HDR encoders lack hardware acceleration per CDD §5.12 [C-6-2]
        val softwareEncoderInfo =
            FakeVideoEncoderInfo(isHardwareAccelerated = false, mime = MIMETYPE_VIDEO_HEVC)

        val result =
            VideoConfigUtil.getSupportedDynamicRanges(MIMETYPE_VIDEO_HEVC, softwareEncoderInfo)

        // 8-bit dynamic ranges remain supported on software encoders
        assertThat(result).contains(SDR)
        // 10-bit dynamic ranges are strictly filtered out
        assertThat(result.none { it.bitDepth == DynamicRange.BIT_DEPTH_10_BIT }).isTrue()
    }

    @Test
    fun getSupportedDynamicRanges_vp9Hardware_returnsHdr10() {
        val hardwareEncoderInfo =
            FakeVideoEncoderInfo(isHardwareAccelerated = true, mime = MIMETYPE_VIDEO_VP9)
        val expectedRanges = VideoConfigUtil.getDynamicRangesForMime(MIMETYPE_VIDEO_VP9)

        val result =
            VideoConfigUtil.getSupportedDynamicRanges(MIMETYPE_VIDEO_VP9, hardwareEncoderInfo)

        assertThat(result).isEqualTo(expectedRanges)
        assertThat(result).contains(HDR10_10_BIT)
    }

    @Test
    fun getSupportedDynamicRanges_vp9Software_filtersOutHdr10() {
        val softwareEncoderInfo =
            FakeVideoEncoderInfo(isHardwareAccelerated = false, mime = MIMETYPE_VIDEO_VP9)

        val result =
            VideoConfigUtil.getSupportedDynamicRanges(MIMETYPE_VIDEO_VP9, softwareEncoderInfo)

        assertThat(result).contains(SDR)
        assertThat(result.none { it.bitDepth == DynamicRange.BIT_DEPTH_10_BIT }).isTrue()
    }

    @Test
    @Config(minSdk = 34)
    fun getSupportedDynamicRanges_av1Hardware_includes10BitHdr() {
        val hardwareEncoderInfo =
            FakeVideoEncoderInfo(isHardwareAccelerated = true, mime = MIMETYPE_VIDEO_AV1)

        val result =
            VideoConfigUtil.getSupportedDynamicRanges(MIMETYPE_VIDEO_AV1, hardwareEncoderInfo)

        assertThat(result).contains(HLG_10_BIT)
        assertThat(result).contains(SDR)
    }

    @Test
    @Config(minSdk = 34)
    fun getSupportedDynamicRanges_av1Software_filtersOut10BitHdr() {
        val softwareEncoderInfo =
            FakeVideoEncoderInfo(isHardwareAccelerated = false, mime = MIMETYPE_VIDEO_AV1)

        val result =
            VideoConfigUtil.getSupportedDynamicRanges(MIMETYPE_VIDEO_AV1, softwareEncoderInfo)

        assertThat(result).contains(SDR)
        assertThat(result.none { it.bitDepth == DynamicRange.BIT_DEPTH_10_BIT }).isTrue()
    }

    @Test
    @Config(minSdk = 36)
    fun getSupportedDynamicRanges_apvSoftware_returnsEmpty() {
        val softwareEncoderInfo =
            FakeVideoEncoderInfo(isHardwareAccelerated = false, mime = MIMETYPE_VIDEO_APV)

        // APV has no 8-bit SDR profile, and software encoder filters out 10-bit HDR
        assertThat(
                VideoConfigUtil.getSupportedDynamicRanges(MIMETYPE_VIDEO_APV, softwareEncoderInfo)
            )
            .isEmpty()
    }

    @Test
    @Config(minSdk = 36)
    fun getSupportedDynamicRanges_apvHardware_includes10BitHdr() {
        val hardwareEncoderInfo =
            FakeVideoEncoderInfo(isHardwareAccelerated = true, mime = MIMETYPE_VIDEO_APV)

        assertThat(
                VideoConfigUtil.getSupportedDynamicRanges(MIMETYPE_VIDEO_APV, hardwareEncoderInfo)
            )
            .contains(HDR10_PLUS_10_BIT)
    }

    @Test
    fun isVideoProfileDynamicRangeSupported_softwareEncoder_rejects10BitHdr() {
        val softwareEncoderInfo =
            FakeVideoEncoderInfo(isHardwareAccelerated = false, mime = MIMETYPE_VIDEO_HEVC)

        assertThat(
                VideoConfigUtil.isVideoProfileDynamicRangeSupported(
                    VIDEO_PROFILE_HEVC_HLG10,
                    softwareEncoderInfo,
                )
            )
            .isFalse()
    }

    @Test
    fun isVideoProfileDynamicRangeSupported_hardwareEncoder_accepts10BitHdr() {
        val hardwareEncoderInfo =
            FakeVideoEncoderInfo(isHardwareAccelerated = true, mime = MIMETYPE_VIDEO_HEVC)

        assertThat(
                VideoConfigUtil.isVideoProfileDynamicRangeSupported(
                    VIDEO_PROFILE_HEVC_HLG10,
                    hardwareEncoderInfo,
                )
            )
            .isTrue()
    }

    @Test
    fun isVideoProfileDynamicRangeSupported_softwareEncoder_accepts8BitSdr() {
        val softwareEncoderInfo =
            FakeVideoEncoderInfo(isHardwareAccelerated = false, mime = MIMETYPE_VIDEO_AVC)

        assertThat(
                VideoConfigUtil.isVideoProfileDynamicRangeSupported(
                    VIDEO_PROFILE_DEFAULT,
                    softwareEncoderInfo,
                )
            )
            .isTrue()
    }

    @Test
    fun isVideoProfileDynamicRangeSupported_unrecognizedHdrFormat_throwsException() {
        val hardwareEncoderInfo =
            FakeVideoEncoderInfo(isHardwareAccelerated = true, mime = MIMETYPE_VIDEO_HEVC)
        val invalidProfile =
            EncoderProfilesUtil.createFakeVideoProfileProxy(
                DEFAULT_VIDEO_RESOLUTION,
                videoCodec = HEVC,
                videoMediaType = MIMETYPE_VIDEO_HEVC,
                videoHdrFormat = -1,
                videoBitDepth = BIT_DEPTH_10,
            )

        assertThrows(IllegalArgumentException::class.java) {
            VideoConfigUtil.isVideoProfileDynamicRangeSupported(invalidProfile, hardwareEncoderInfo)
        }
    }

    @Test
    fun getDefaultVideoBitrate_avc720p30fps8Bit_returnsBaseBitrate() {
        assertThat(
                VideoConfigUtil.getDefaultVideoBitrate(MIMETYPE_VIDEO_AVC, Size(1280, 720), 30, 8)
            )
            .isEqualTo(4_000_000)
    }

    @Test
    fun getDefaultVideoBitrate_dolbyVision_returnsHevcBaseBitrate() {
        assertThat(
                VideoConfigUtil.getDefaultVideoBitrate(
                    MIMETYPE_VIDEO_DOLBY_VISION,
                    Size(1280, 720),
                    30,
                    8,
                )
            )
            .isEqualTo(4_000_000)
    }

    @Test
    fun getDefaultVideoBitrate_av1_returnsAv1BaseBitrate() {
        assertThat(
                VideoConfigUtil.getDefaultVideoBitrate(MIMETYPE_VIDEO_AV1, Size(1280, 720), 30, 8)
            )
            .isEqualTo(8_000_000)
    }

    @Test
    fun getDefaultVideoBitrate_isScaledBySizeFrameRateAndBitDepth() {
        // 1080p: (1920 / 1280) * (1080 / 720) = 2.25
        assertThat(
                VideoConfigUtil.getDefaultVideoBitrate(MIMETYPE_VIDEO_HEVC, Size(1920, 1080), 30, 8)
            )
            .isEqualTo(9_000_000)
        // 60fps: 60 / 30 = 2
        assertThat(
                VideoConfigUtil.getDefaultVideoBitrate(MIMETYPE_VIDEO_HEVC, Size(1280, 720), 60, 8)
            )
            .isEqualTo(8_000_000)
        // 10-bit: 10 / 8 = 1.25
        assertThat(
                VideoConfigUtil.getDefaultVideoBitrate(MIMETYPE_VIDEO_HEVC, Size(1280, 720), 30, 10)
            )
            .isEqualTo(5_000_000)
    }

    @Test
    fun resolveReferenceVideoProfile_returnsFirstEligibleProfile() {
        val profiles =
            listOf(
                VIDEO_PROFILE_DOLBY_VISION_10_BIT,
                VIDEO_PROFILE_HEVC_HLG10,
                VIDEO_PROFILE_DEFAULT,
            )

        assertThat(VideoConfigUtil.resolveReferenceVideoProfile(MIMETYPE_VIDEO_AV1, profiles))
            .isEqualTo(VIDEO_PROFILE_HEVC_HLG10)
    }

    @Test
    fun resolveReferenceVideoProfile_unknownTargetMime_returnsNull() {
        val profiles = listOf(VIDEO_PROFILE_DEFAULT)

        assertThat(VideoConfigUtil.resolveReferenceVideoProfile(MIMETYPE_VIDEO_APV, profiles))
            .isNull()
    }

    @Test
    fun resolveReferenceVideoProfile_ignoresProfilesWithUnknownMime() {
        val profiles = listOf(VIDEO_PROFILE_DOLBY_VISION_10_BIT)

        assertThat(VideoConfigUtil.resolveReferenceVideoProfile(MIMETYPE_VIDEO_HEVC, profiles))
            .isNull()
    }

    @Test
    fun getReferenceVideoBitrate_invalidReferenceProfile_returnsNull() {
        val invalidProfiles =
            listOf(
                EncoderProfilesUtil.createFakeVideoProfileProxy(Size(1920, 1080), bitrate = 0),
                EncoderProfilesUtil.createFakeVideoProfileProxy(Size(1920, 1080), frameRate = 0),
                EncoderProfilesUtil.createFakeVideoProfileProxy(Size(0, 1080)),
                EncoderProfilesUtil.createFakeVideoProfileProxy(Size(1920, 0)),
            )

        for (profile in invalidProfiles) {
            assertThat(
                    VideoConfigUtil.getReferenceVideoBitrate(
                        MIMETYPE_VIDEO_HEVC,
                        profile,
                        Size(1920, 1080),
                        30,
                        8,
                    )
                )
                .isNull()
        }
    }

    @Test
    fun getReferenceVideoBitrate_hevcFromAvc_isScaledByCodecRatio() {
        val avcProfile =
            EncoderProfilesUtil.createFakeVideoProfileProxy(Size(1920, 1080), bitrate = 10_000_000)

        assertThat(
                VideoConfigUtil.getReferenceVideoBitrate(
                    MIMETYPE_VIDEO_HEVC,
                    avcProfile,
                    Size(1920, 1080),
                    30,
                    8,
                )
            )
            .isEqualTo(7_000_000)
    }

    @Test
    fun getReferenceVideoBitrate_isScaledByCodecSizeFrameRateAndBitDepth() {
        val avcProfile =
            EncoderProfilesUtil.createFakeVideoProfileProxy(Size(3840, 2160), bitrate = 40_000_000)

        // 40M * HEVC ratio(0.7 / 1.0) * size(0.5 * 0.5) * frame rate(60 / 30) * bit depth(10 / 8)
        assertThat(
                VideoConfigUtil.getReferenceVideoBitrate(
                    MIMETYPE_VIDEO_HEVC,
                    avcProfile,
                    Size(1920, 1080),
                    60,
                    10,
                )
            )
            .isEqualTo(17_500_000)
    }

    @Test
    fun getReferenceVideoBitrate_avcFromHevc_isScaledUp() {
        val hevcProfile =
            EncoderProfilesUtil.createFakeVideoProfileProxy(
                Size(1920, 1080),
                videoCodec = HEVC,
                videoMediaType = MIMETYPE_VIDEO_HEVC,
                bitrate = 7_000_000,
            )

        assertThat(
                VideoConfigUtil.getReferenceVideoBitrate(
                    MIMETYPE_VIDEO_AVC,
                    hevcProfile,
                    Size(1920, 1080),
                    30,
                    8,
                )
            )
            .isEqualTo(10_000_000)
    }

    @Test
    fun getReferenceVideoBitrate_unknownMime_returnsNull() {
        assertThat(
                VideoConfigUtil.getReferenceVideoBitrate(
                    MIMETYPE_VIDEO_APV,
                    VIDEO_PROFILE_DEFAULT,
                    Size(1920, 1080),
                    30,
                    10,
                )
            )
            .isNull()
        assertThat(
                VideoConfigUtil.getReferenceVideoBitrate(
                    MIMETYPE_VIDEO_HEVC,
                    VIDEO_PROFILE_DOLBY_VISION_10_BIT,
                    Size(1920, 1080),
                    30,
                    10,
                )
            )
            .isNull()
    }

    companion object {
        fun createFakeEncoderProfiles(videoProfileProxies: List<VideoProfileProxy>) =
            VideoValidatedEncoderProfilesProxy.create(
                EncoderProfilesUtil.DEFAULT_DURATION,
                EncoderProfilesUtil.DEFAULT_OUTPUT_FORMAT,
                emptyList(),
                videoProfileProxies,
            )

        private val DEFAULT_VIDEO_RESOLUTION = Size(1920, 1080)

        val VIDEO_PROFILE_DEFAULT =
            EncoderProfilesUtil.createFakeVideoProfileProxy(DEFAULT_VIDEO_RESOLUTION)

        val VIDEO_PROFILE_HEVC_HLG10 =
            EncoderProfilesUtil.createFakeVideoProfileProxy(
                DEFAULT_VIDEO_RESOLUTION,
                videoCodec = HEVC,
                videoMediaType = MIMETYPE_VIDEO_HEVC,
                videoHdrFormat = HDR_HLG,
                videoBitDepth = BIT_DEPTH_10,
            )

        val VIDEO_PROFILE_HEVC_HDR10 =
            EncoderProfilesUtil.createFakeVideoProfileProxy(
                DEFAULT_VIDEO_RESOLUTION,
                videoCodec = HEVC,
                videoMediaType = MIMETYPE_VIDEO_HEVC,
                videoHdrFormat = HDR_HDR10,
                videoBitDepth = BIT_DEPTH_10,
            )

        val VIDEO_PROFILE_HEVC_HDR10_PLUS =
            EncoderProfilesUtil.createFakeVideoProfileProxy(
                DEFAULT_VIDEO_RESOLUTION,
                videoCodec = HEVC,
                videoMediaType = MIMETYPE_VIDEO_HEVC,
                videoHdrFormat = HDR_HDR10PLUS,
                videoBitDepth = BIT_DEPTH_10,
            )

        val VIDEO_PROFILE_DOLBY_VISION_10_BIT =
            EncoderProfilesUtil.createFakeVideoProfileProxy(
                DEFAULT_VIDEO_RESOLUTION,
                videoCodec = DOLBY_VISION,
                videoMediaType = MIMETYPE_VIDEO_DOLBY_VISION,
                videoHdrFormat = HDR_DOLBY_VISION,
                videoBitDepth = BIT_DEPTH_10,
            )

        val VIDEO_PROFILE_DOLBY_VISION_8_BIT =
            EncoderProfilesUtil.createFakeVideoProfileProxy(
                DEFAULT_VIDEO_RESOLUTION,
                videoCodec = DOLBY_VISION,
                videoMediaType = MIMETYPE_VIDEO_DOLBY_VISION,
                videoHdrFormat = HDR_DOLBY_VISION,
                videoBitDepth = BIT_DEPTH_8,
            )

        val VIDEO_PROFILE_VP9_HLG10 =
            EncoderProfilesUtil.createFakeVideoProfileProxy(
                DEFAULT_VIDEO_RESOLUTION,
                videoCodec = VP9,
                videoMediaType = MIMETYPE_VIDEO_VP9,
                videoHdrFormat = HDR_HLG,
                videoBitDepth = BIT_DEPTH_10,
            )
    }

    @Test
    fun workaroundDataSpace_withGlProcessing_usesBt709LimitedRange() {
        val config = createSdrVideoEncoderConfig(ENCODER_DATA_SPACE_UNSPECIFIED)

        val result = VideoConfigUtil.workaroundDataSpaceIfRequired(config, true)

        assertThat(result.dataSpace).isEqualTo(ENCODER_DATA_SPACE_BT709)
    }

    @Test
    fun workaroundDataSpace_withoutGlProcessing_keepsUnspecified() {
        val config = createSdrVideoEncoderConfig(ENCODER_DATA_SPACE_UNSPECIFIED)

        val result = VideoConfigUtil.workaroundDataSpaceIfRequired(config, false)

        assertThat(result.dataSpace).isEqualTo(ENCODER_DATA_SPACE_UNSPECIFIED)
    }

    @Test
    fun workaroundDataSpace_withSpecifiedDataSpace_keepsIt() {
        val config = createSdrVideoEncoderConfig(ENCODER_DATA_SPACE_BT2020_HLG)

        val result = VideoConfigUtil.workaroundDataSpaceIfRequired(config, true)

        assertThat(result.dataSpace).isEqualTo(ENCODER_DATA_SPACE_BT2020_HLG)
    }

    @Test
    fun workaroundDataSpace_withoutGlProcessing_uhdOnAffectedDevices_usesBt709() {
        val affectedDevices =
            listOf(
                Triple("motorola", "motorola", "motorola edge 30"),
                Triple("xiaomi", "Xiaomi", "Redmi Note 8"),
                Triple("Redmi", "Xiaomi", "Redmi Note 8"),
                Triple("Redmi", "Xiaomi", "M2101K7AG"),
                Triple("POCO", "Xiaomi", "M2102J20SG"),
            )
        for ((brand, manufacturer, model) in affectedDevices) {
            ShadowBuild.reset()
            ShadowBuild.setBrand(brand)
            ShadowBuild.setManufacturer(manufacturer)
            ShadowBuild.setModel(model)

            val landscapeResult =
                VideoConfigUtil.workaroundDataSpaceIfRequired(
                    createSdrVideoEncoderConfig(
                        dataSpace = ENCODER_DATA_SPACE_UNSPECIFIED,
                        resolution = Size(3840, 2160),
                    ),
                    false,
                )
            assertThat(landscapeResult.dataSpace).isEqualTo(ENCODER_DATA_SPACE_BT709)

            val portraitResult =
                VideoConfigUtil.workaroundDataSpaceIfRequired(
                    createSdrVideoEncoderConfig(
                        dataSpace = ENCODER_DATA_SPACE_UNSPECIFIED,
                        resolution = Size(2160, 3840),
                    ),
                    false,
                )
            assertThat(portraitResult.dataSpace).isEqualTo(ENCODER_DATA_SPACE_BT709)
        }
    }

    @Test
    fun workaroundDataSpace_withoutGlProcessing_nonUhdOnAffectedDevice_keepsUnspecified() {
        ShadowBuild.setBrand("motorola")
        ShadowBuild.setManufacturer("motorola")
        ShadowBuild.setModel("motorola edge 30")

        for (resolution in listOf(Size(1920, 1080), Size(1280, 720), Size(720, 480))) {
            val config =
                createSdrVideoEncoderConfig(
                    dataSpace = ENCODER_DATA_SPACE_UNSPECIFIED,
                    resolution = resolution,
                )
            val result = VideoConfigUtil.workaroundDataSpaceIfRequired(config, false)

            assertThat(result.dataSpace).isEqualTo(ENCODER_DATA_SPACE_UNSPECIFIED)
        }
    }

    @Test
    fun workaroundDataSpace_withoutGlProcessing_uhdOnNonAffectedDevice_keepsUnspecified() {
        ShadowBuild.setBrand("google")
        ShadowBuild.setManufacturer("Google")
        ShadowBuild.setModel("Pixel 9")

        val config =
            createSdrVideoEncoderConfig(
                dataSpace = ENCODER_DATA_SPACE_UNSPECIFIED,
                resolution = Size(3840, 2160),
            )
        val result = VideoConfigUtil.workaroundDataSpaceIfRequired(config, false)

        assertThat(result.dataSpace).isEqualTo(ENCODER_DATA_SPACE_UNSPECIFIED)
    }

    @Test
    fun workaroundDataSpace_withoutGlProcessing_uhdWithSpecifiedDataSpace_keepsIt() {
        ShadowBuild.setBrand("motorola")
        ShadowBuild.setManufacturer("motorola")
        ShadowBuild.setModel("motorola edge 30")

        val config =
            createSdrVideoEncoderConfig(
                dataSpace = ENCODER_DATA_SPACE_BT2020_HLG,
                resolution = Size(3840, 2160),
            )
        val result = VideoConfigUtil.workaroundDataSpaceIfRequired(config, false)

        assertThat(result.dataSpace).isEqualTo(ENCODER_DATA_SPACE_BT2020_HLG)
    }

    private fun createSdrVideoEncoderConfig(
        dataSpace: VideoEncoderDataSpace,
        resolution: Size = Size(1920, 1080),
    ) =
        VideoEncoderConfig.builder()
            .setMimeType(MIMETYPE_VIDEO_AVC)
            .setInputTimebase(Timebase.UPTIME)
            .setResolution(resolution)
            .setColorFormat(MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            .setBitrate(10 * 1024 * 1024)
            .setCaptureFrameRate(30)
            .setEncodeFrameRate(30)
            .setIFrameInterval(1)
            .setDataSpace(dataSpace)
            .build()
}
