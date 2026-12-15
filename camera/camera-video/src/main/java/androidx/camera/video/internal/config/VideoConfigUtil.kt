/*
 * Copyright 2025 The Android Open Source Project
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

import android.media.MediaCodecInfo.CodecProfileLevel.APVProfile422_10
import android.media.MediaCodecInfo.CodecProfileLevel.APVProfile422_10HDR10
import android.media.MediaCodecInfo.CodecProfileLevel.APVProfile422_10HDR10Plus
import android.media.MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10
import android.media.MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10
import android.media.MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10Plus
import android.media.MediaCodecInfo.CodecProfileLevel.AV1ProfileMain8
import android.media.MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvavSe
import android.media.MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheSt
import android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain
import android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10
import android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10
import android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus
import android.media.MediaCodecInfo.CodecProfileLevel.VP9Profile0
import android.media.MediaCodecInfo.CodecProfileLevel.VP9Profile1
import android.media.MediaCodecInfo.CodecProfileLevel.VP9Profile2
import android.media.MediaCodecInfo.CodecProfileLevel.VP9Profile2HDR
import android.media.MediaCodecInfo.CodecProfileLevel.VP9Profile2HDR10Plus
import android.media.MediaCodecInfo.CodecProfileLevel.VP9Profile3
import android.media.MediaCodecInfo.CodecProfileLevel.VP9Profile3HDR
import android.media.MediaCodecInfo.CodecProfileLevel.VP9Profile3HDR10Plus
import android.media.MediaFormat
import android.util.Range
import android.util.Rational
import android.util.Size
import androidx.camera.core.DynamicRange
import androidx.camera.core.Logger
import androidx.camera.core.SurfaceRequest.FRAME_RATE_RANGE_UNSPECIFIED
import androidx.camera.core.impl.EncoderProfilesProxy.VideoProfileProxy
import androidx.camera.core.impl.Timebase
import androidx.camera.core.internal.utils.SizeUtil.RESOLUTION_720P
import androidx.camera.video.MediaConstants.MIME_TYPE_UNSPECIFIED
import androidx.camera.video.MediaSpec.Companion.OUTPUT_FORMAT_WEBM
import androidx.camera.video.MediaSpec.OutputFormat
import androidx.camera.video.VideoSpec
import androidx.camera.video.internal.compat.quirk.CameraHalNotSetDataSpaceQuirk
import androidx.camera.video.internal.compat.quirk.DeviceQuirks
import androidx.camera.video.internal.compat.quirk.MediaCodecDefaultDataSpaceQuirk
import androidx.camera.video.internal.encoder.VideoEncoderConfig
import androidx.camera.video.internal.encoder.VideoEncoderDataSpace
import androidx.camera.video.internal.encoder.VideoEncoderDataSpace.ENCODER_DATA_SPACE_BT2020_HLG
import androidx.camera.video.internal.encoder.VideoEncoderDataSpace.ENCODER_DATA_SPACE_BT2020_PQ
import androidx.camera.video.internal.encoder.VideoEncoderDataSpace.ENCODER_DATA_SPACE_BT709
import androidx.camera.video.internal.encoder.VideoEncoderDataSpace.ENCODER_DATA_SPACE_UNSPECIFIED
import androidx.camera.video.internal.encoder.VideoEncoderInfo
import androidx.camera.video.internal.utils.DynamicRangeUtil
import kotlin.math.roundToInt

/** A collection of utilities used for resolving and debugging video configurations. */
public object VideoConfigUtil {
    private const val TAG = "VideoConfigUtil"
    private val MIME_TO_DATA_SPACE_MAP: MutableMap<String, Map<Int, VideoEncoderDataSpace>>
    public const val VIDEO_FRAME_RATE_FIXED_DEFAULT: Int = 30
    private const val VIDEO_ENCODER_MIME_MPEG4_DEFAULT = MediaFormat.MIMETYPE_VIDEO_AVC
    private const val VIDEO_ENCODER_MIME_WEBM_DEFAULT = MediaFormat.MIMETYPE_VIDEO_VP8

    init {
        // --------------------------------------------------------------------------------------//
        // Mime and profile level to encoder data space map                                     //
        // --------------------------------------------------------------------------------------//
        val profHevcMap =
            mapOf<Int, VideoEncoderDataSpace>(
                // We treat SDR (main profile) as unspecified. Allow the encoder to use default data
                // space.
                HEVCProfileMain to ENCODER_DATA_SPACE_UNSPECIFIED,
                HEVCProfileMain10 to ENCODER_DATA_SPACE_BT2020_HLG,
                HEVCProfileMain10HDR10 to ENCODER_DATA_SPACE_BT2020_PQ,
                HEVCProfileMain10HDR10Plus to ENCODER_DATA_SPACE_BT2020_PQ,
            )
        val profAv1Map =
            mapOf<Int, VideoEncoderDataSpace>(
                // We treat SDR (main 8 profile) as unspecified. Allow the encoder to use default
                // data space.
                AV1ProfileMain8 to ENCODER_DATA_SPACE_UNSPECIFIED,
                AV1ProfileMain10 to ENCODER_DATA_SPACE_BT2020_HLG,
                AV1ProfileMain10HDR10 to ENCODER_DATA_SPACE_BT2020_PQ,
                AV1ProfileMain10HDR10Plus to ENCODER_DATA_SPACE_BT2020_PQ,
            )
        val profVp9Map =
            mapOf<Int, VideoEncoderDataSpace>(
                // We treat SDR (profile 0) as unspecified. Allow the encoder to use default data
                // space.
                VP9Profile0 to ENCODER_DATA_SPACE_UNSPECIFIED,
                VP9Profile2 to ENCODER_DATA_SPACE_BT2020_HLG,
                VP9Profile2HDR to ENCODER_DATA_SPACE_BT2020_PQ,
                VP9Profile2HDR10Plus to ENCODER_DATA_SPACE_BT2020_PQ,
                // Vp9 4:2:2 profiles
                VP9Profile1 to ENCODER_DATA_SPACE_UNSPECIFIED,
                VP9Profile3 to ENCODER_DATA_SPACE_BT2020_HLG,
                VP9Profile3HDR to ENCODER_DATA_SPACE_BT2020_PQ,
                VP9Profile3HDR10Plus to ENCODER_DATA_SPACE_BT2020_PQ,
            )
        val profDvMap =
            mapOf<Int, VideoEncoderDataSpace>(
                // For Dolby Vision profile 8, we only support 8.4 (10-bit HEVC HLG)
                DolbyVisionProfileDvheSt to ENCODER_DATA_SPACE_BT2020_HLG,
                // For Dolby Vision profile 9, we only support 9.2 (8-bit AVC SDR BT.709)
                DolbyVisionProfileDvavSe to ENCODER_DATA_SPACE_BT709,
            )
        val profApvMap =
            mapOf<Int, VideoEncoderDataSpace>(
                APVProfile422_10 to ENCODER_DATA_SPACE_BT2020_HLG,
                APVProfile422_10HDR10 to ENCODER_DATA_SPACE_BT2020_PQ,
                APVProfile422_10HDR10Plus to ENCODER_DATA_SPACE_BT2020_PQ,
            )
        // Combine all mime type maps
        MIME_TO_DATA_SPACE_MAP =
            mutableMapOf(
                MediaFormat.MIMETYPE_VIDEO_HEVC to profHevcMap,
                MediaFormat.MIMETYPE_VIDEO_AV1 to profAv1Map,
                MediaFormat.MIMETYPE_VIDEO_VP9 to profVp9Map,
                MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION to profDvMap,
                MediaFormat.MIMETYPE_VIDEO_APV to profApvMap,
            )
        // --------------------------------------------------------------------------------------//
    }

    /**
     * Resolves a compatible [VideoProfileProxy] from a list based on the provided MIME type and
     * [DynamicRange].
     *
     * This method attempts to find the first profile in the provided list that matches the
     * requested [videoMime] and the constraints (HDR format and bit depth) of the [dynamicRange].
     * If the [videoMime] is set to [MIME_TYPE_UNSPECIFIED], it will return the first profile that
     * satisfies the [dynamicRange] requirements.
     *
     * @param videoMime The desired video MIME type.
     * @param dynamicRange The fully specified [DynamicRange] required for the profile.
     * @param videoProfiles A list of available [VideoProfileProxy]s.
     * @return The first matching [VideoProfileProxy], or `null` if no compatible profile is found.
     */
    public fun resolveCompatibleVideoProfile(
        videoMime: String,
        dynamicRange: DynamicRange,
        videoProfiles: List<VideoProfileProxy>,
    ): VideoProfileProxy? {
        val hdrFormats = DynamicRangeUtil.dynamicRangeToVideoProfileHdrFormats(dynamicRange)
        val bitDepths = DynamicRangeUtil.dynamicRangeToVideoProfileBitDepth(dynamicRange)

        return videoProfiles.firstOrNull {
            // is HDR compatible
            hdrFormats.contains(it.hdrFormat) &&
                bitDepths.contains(it.bitDepth) &&
                // is MIME type compatible
                (videoMime == MIME_TYPE_UNSPECIFIED || it.mediaType == videoMime)
        }
    }

    /**
     * Resolves a [VideoProfileProxy] that can be used as a bitrate reference for [videoMime] when
     * no profile matches [videoMime] directly.
     *
     * Device [VideoProfileProxy]s of the same quality, even for a different codec, are usually a
     * better bitrate anchor than the generic CDD baseline used by [getDefaultVideoBitrate]. The
     * first profile, in [videoProfiles] order, whose MIME type has a known relative coding
     * efficiency (see [getReferenceVideoBitrate]) is returned.
     *
     * [videoProfiles] are expected to already be filtered to the recording's dynamic range, e.g. by
     * `DynamicRangeMatchedEncoderProfilesProvider`. A bit depth mismatch is still handled by
     * [getReferenceVideoBitrate].
     *
     * @param videoMime The requested video MIME type.
     * @param videoProfiles The available [VideoProfileProxy]s of the same quality.
     * @return A reference [VideoProfileProxy], or `null` if [videoMime] has no known relative
     *   coding efficiency or no eligible profile exists.
     */
    @JvmStatic
    public fun resolveReferenceVideoProfile(
        videoMime: String,
        videoProfiles: List<VideoProfileProxy>,
    ): VideoProfileProxy? {
        if (videoMime !in RELATIVE_BITRATE_TO_AVC) return null
        return videoProfiles.firstOrNull { it.mediaType in RELATIVE_BITRATE_TO_AVC }
    }

    /**
     * Returns a video bitrate for [mimeType] derived from a [referenceProfile] of a possibly
     * different codec and dynamic range.
     *
     * The reference bitrate is first converted to [mimeType] by the relative coding efficiency of
     * the two codecs, then scaled to the given size, frame rate and bit depth. See [scaleBitrate].
     *
     * @param mimeType The video mime type.
     * @param referenceProfile The reference video profile, e.g. from
     *   [resolveReferenceVideoProfile].
     * @param size The video size.
     * @param frameRate The video frame rate.
     * @param bitDepth The video bit depth, e.g. 8 or 10.
     * @return The derived video bitrate, or `null` if either codec has no known relative coding
     *   efficiency or [referenceProfile] has an invalid bitrate, frame rate or size.
     */
    @JvmStatic
    public fun getReferenceVideoBitrate(
        mimeType: String,
        referenceProfile: VideoProfileProxy,
        size: Size,
        frameRate: Int,
        bitDepth: Int,
    ): Int? {
        val targetRatio = RELATIVE_BITRATE_TO_AVC[mimeType] ?: return null
        val referenceRatio = RELATIVE_BITRATE_TO_AVC[referenceProfile.mediaType] ?: return null
        if (
            referenceProfile.bitrate <= 0 ||
                referenceProfile.frameRate <= 0 ||
                referenceProfile.width <= 0 ||
                referenceProfile.height <= 0
        ) {
            Logger.w(TAG, "Ignoring invalid reference video profile: $referenceProfile")
            return null
        }
        val codecConvertedBitrate =
            (referenceProfile.bitrate * targetRatio / referenceRatio).roundToInt()
        if (Logger.isDebugEnabled(TAG)) {
            Logger.d(
                TAG,
                "Reference bitrate(${referenceProfile.bitrate}bps, " +
                    "${referenceProfile.mediaType}) * Codec Ratio($targetRatio / " +
                    "$referenceRatio) = ${codecConvertedBitrate}bps for $mimeType",
            )
        }
        return scaleBitrate(
            baseBitrate = codecConvertedBitrate,
            actualBitDepth = bitDepth,
            baseBitDepth = referenceProfile.bitDepth,
            actualFrameRate = frameRate,
            baseFrameRate = referenceProfile.frameRate,
            actualWidth = size.width,
            baseWidth = referenceProfile.width,
            actualHeight = size.height,
            baseHeight = referenceProfile.height,
        )
    }

    /**
     * Maps a given [OutputFormat] to its default video MIME type.
     *
     * @param outputFormat The video recording output format.
     * @return The default video MIME type string associated with the output format.
     */
    public fun outputFormatToVideoMime(@OutputFormat outputFormat: Int): String {
        return when (outputFormat) {
            OUTPUT_FORMAT_WEBM -> VIDEO_ENCODER_MIME_WEBM_DEFAULT
            else -> VIDEO_ENCODER_MIME_MPEG4_DEFAULT
        }
    }

    /**
     * Returns a default mime for the given dynamic range.
     *
     * If the dynamic range is not supported, `null` will be returned.
     */
    public fun getDynamicRangeDefaultMime(dynamicRange: DynamicRange): String? {
        return when (dynamicRange.encoding) {
            DynamicRange.ENCODING_DOLBY_VISION ->
                // Dolby vision only supports dolby vision encoders
                MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION
            DynamicRange.ENCODING_HLG,
            DynamicRange.ENCODING_HLG_SMPTE_2094_50,
            DynamicRange.ENCODING_HDR10,
            DynamicRange.ENCODING_HDR10_SMPTE_2094_50,
            DynamicRange.ENCODING_HDR10_PLUS ->
                // For now most hdr formats default to h265 (HEVC), though VP9 or AV1 may also be
                // supported.
                MediaFormat.MIMETYPE_VIDEO_HEVC
            DynamicRange.ENCODING_SDR,
            DynamicRange.ENCODING_SDR_SMPTE_2094_50 ->
                // For SDR, default to h264 (AVC)
                MediaFormat.MIMETYPE_VIDEO_AVC
            else -> null
        }
    }

    /**
     * Returns a set of supported [DynamicRange]s for the given video MIME type.
     *
     * @param mime The video MIME type to query.
     * @return A [Set] of [DynamicRange] compatible with the video MIME type.
     */
    public fun getDynamicRangesForMime(mime: String): Set<DynamicRange> {
        return DynamicRangeFormatComboRegistry.getDynamicRangesForVideoMime(mime)
    }

    /**
     * Resolves the set of supported [DynamicRange]s for the given video MIME type and
     * [VideoEncoderInfo].
     *
     * 8-bit dynamic ranges (SDR) are supported across all hardware and software encoders.
     *
     * ### Enforcing Hardware Acceleration for 10-Bit HDR
     * Android CDD §5.12 [C-6-2] mandates that devices supporting HDR capture via Camera2 APIs MUST
     * provide at least one hardware-accelerated video encoder supporting that HDR technology.
     * Android Camera CTS (`RecordingTest.java`, b/323028059) explicitly skips
     * non-hardware-accelerated codecs (`!mediaCodec.getCodecInfo().isHardwareAccelerated()`) when
     * testing 10-bit camera surface recording across all device models and HDR formats.
     *
     * Software encoders (e.g. `c2.android.av1.encoder`) lack the throughput to sustain real-time
     * 10-bit camera surface feeds (`COLOR_FormatSurface`), leading to frame drops or crashes
     * (b/559568631). Therefore, 10-bit HDR recording requires a hardware-accelerated encoder.
     *
     * @param mime The video MIME type to query.
     * @param videoEncoderInfo The video encoder info to query.
     * @return A [Set] of [DynamicRange]s supported for the given MIME type by the video encoder.
     * @see getDynamicRangesForMime
     */
    public fun getSupportedDynamicRanges(
        mime: String,
        videoEncoderInfo: VideoEncoderInfo,
    ): Set<DynamicRange> =
        getDynamicRangesForMime(mime).filterTo(mutableSetOf()) { dynamicRange ->
            dynamicRange.bitDepth == DynamicRange.BIT_DEPTH_8_BIT ||
                videoEncoderInfo.isHardwareAccelerated
        }

    /**
     * Checks if [videoEncoderInfo] supports the dynamic range of [profile].
     *
     * See [getSupportedDynamicRanges] for the hardware-acceleration requirement on 10-bit HDR
     * (b/567407353).
     *
     * @param profile the video profile to check
     * @param videoEncoderInfo the video encoder info for the profile's media type
     * @return `true` if supported, `false` otherwise
     */
    @JvmStatic
    public fun isVideoProfileDynamicRangeSupported(
        profile: VideoProfileProxy,
        videoEncoderInfo: VideoEncoderInfo,
    ): Boolean {
        val dynamicRange = DynamicRangeUtil.videoProfileToDynamicRange(profile)
        return dynamicRange in getSupportedDynamicRanges(profile.mediaType, videoEncoderInfo)
    }

    /**
     * Resolves video related information into a [VideoEncoderConfig].
     *
     * @param videoMimeInfo the video mime info.
     * @param videoSpec the video spec.
     * @param inputTimebase the timebase of the input frame.
     * @param surfaceSize the surface size.
     * @param expectedFrameRateRange the expected frame rate range.
     * @param isHighSpeedCapture whether the frames come from a dedicated high-speed capture
     *   pipeline, see [VideoEncoderConfig.isHighSpeedCapture].
     * @return a VideoEncoderConfig.
     */
    @JvmStatic
    public fun resolveVideoEncoderConfig(
        videoMimeInfo: VideoMimeInfo,
        inputTimebase: Timebase,
        videoSpec: VideoSpec,
        surfaceSize: Size,
        dynamicRange: DynamicRange,
        expectedFrameRateRange: Range<Int>,
        isHighSpeedCapture: Boolean,
    ): VideoEncoderConfig {
        val configSupplier =
            if (videoMimeInfo.compatibleVideoProfile != null) {
                VideoEncoderConfigVideoProfileResolver(
                    mimeType = videoMimeInfo.mimeType,
                    inputTimebase = inputTimebase,
                    videoSpec = videoSpec,
                    surfaceSize = surfaceSize,
                    videoProfile = videoMimeInfo.compatibleVideoProfile,
                    dynamicRange = dynamicRange,
                    expectedFrameRateRange = expectedFrameRateRange,
                    isHighSpeedCapture = isHighSpeedCapture,
                )
            } else {
                VideoEncoderConfigDefaultResolver(
                    mimeType = videoMimeInfo.mimeType,
                    inputTimebase = inputTimebase,
                    videoSpec = videoSpec,
                    surfaceSize = surfaceSize,
                    dynamicRange = dynamicRange,
                    expectedFrameRateRange = expectedFrameRateRange,
                    isHighSpeedCapture = isHighSpeedCapture,
                    referenceVideoProfile = videoMimeInfo.referenceVideoProfile,
                )
            }
        return configSupplier.get()
    }

    /**
     * Workarounds data space of [VideoEncoderConfig] if required.
     *
     * @param config the video encoder config.
     * @param hasGlProcessing whether OpenGL processing is involved.
     * @return VideoEncoderConfig.
     */
    @JvmStatic
    public fun workaroundDataSpaceIfRequired(
        config: VideoEncoderConfig,
        hasGlProcessing: Boolean,
    ): VideoEncoderConfig {
        // Not to modify data space if it is already specified.
        if (config.dataSpace != ENCODER_DATA_SPACE_UNSPECIFIED) {
            return config
        }

        // Apply workaround if required.
        if (hasGlProcessing) {
            val quirk = DeviceQuirks.get(MediaCodecDefaultDataSpaceQuirk::class.java)
            if (quirk != null) {
                return config.toBuilder().setDataSpace(quirk.suggestedDataSpace).build()
            }
        } else {
            val quirk = DeviceQuirks.get(CameraHalNotSetDataSpaceQuirk::class.java)
            if (quirk != null) {
                val dataSpace = quirk.getSuggestedDataSpace(config.resolution)
                if (dataSpace != ENCODER_DATA_SPACE_UNSPECIFIED) {
                    return config.toBuilder().setDataSpace(dataSpace).build()
                }
            }
        }
        return config
    }

    /**
     * Scales the bitrate based on the input conditions.
     *
     * @param baseBitrate the bitrate to be scaled.
     * @param actualBitDepth the actual bit depth.
     * @param baseBitDepth the base bit depth.
     * @param actualFrameRate the actual frame rate.
     * @param baseFrameRate the base frame rate.
     * @param actualWidth the actual video width.
     * @param baseWidth the base video width.
     * @param actualHeight the actual video height.
     * @param baseHeight the base video height.
     * @return the scaled bit rate.
     */
    @JvmStatic
    public fun scaleBitrate(
        baseBitrate: Int,
        actualBitDepth: Int,
        baseBitDepth: Int,
        actualFrameRate: Int,
        baseFrameRate: Int,
        actualWidth: Int,
        baseWidth: Int,
        actualHeight: Int,
        baseHeight: Int,
    ): Int {
        //  Scale bit depth to match new bit depth
        val bitDepthRatio = Rational(actualBitDepth, baseBitDepth)
        // Scale bitrate to match current frame rate
        val frameRateRatio = Rational(actualFrameRate, baseFrameRate)
        // Scale bitrate depending on number of actual pixels relative to profile's
        // number of pixels.
        // TODO(b/191678894): This should come from the eventual crop rectangle rather
        //  than the full surface size.
        val widthRatio = Rational(actualWidth, baseWidth)
        val heightRatio = Rational(actualHeight, baseHeight)
        val resolvedBitrate =
            (baseBitrate *
                    bitDepthRatio.toDouble() *
                    frameRateRatio.toDouble() *
                    widthRatio.toDouble() *
                    heightRatio.toDouble())
                .toInt()
        var debugString = ""
        if (Logger.isDebugEnabled(TAG)) {
            debugString =
                "Base Bitrate(${baseBitrate}bps) * " +
                    "Bit Depth Ratio ($actualBitDepth / $baseBitDepth) * " +
                    "Frame Rate Ratio($actualFrameRate / $baseFrameRate) * " +
                    "Width Ratio($actualWidth / $baseWidth) * " +
                    "Height Ratio($actualHeight / $baseHeight) = " +
                    "$resolvedBitrate"
        }
        Logger.d(TAG, debugString)
        return resolvedBitrate
    }

    // Base video bitrate configurations for [getDefaultVideoBitrate], derived from Android CDD
    // §5.2.
    //
    // The base configs are anchored at 720p (1280x720 @ 30fps, 8-bit):
    // - AVC (§5.2.2), VP8 (§5.2.3), VP9 (§5.2.4), HEVC (§5.2.5): 4 Mbps. Using 4 Mbps prevents
    //   overloading software encoder rate-control buffers on entry-level devices (e.g., libvpx
    //   assertion failure in b/559568631).
    // - AV1 (§5.2.6): 8 Mbps.
    // - H.263 / MPEG-4: Although CDD §5.2 does not define a table for these legacy formats,
    //   anchoring them at 4 Mbps for 720p scales down cleanly to ~1.5 Mbps at SD (720x480) and ~110
    //   Kbps at QCIF (176x144 @ 15fps), which satisfies CDD §5.2.1 H.263 Baseline Profile Level 45
    //   (max 128 Kbps).
    private const val DEFAULT_VIDEO_BASE_BITRATE = 4_000_000
    private const val DEFAULT_VIDEO_BASE_BITRATE_AV1 = 8_000_000
    private const val DEFAULT_VIDEO_BASE_FRAME_RATE = 30
    private const val DEFAULT_VIDEO_BASE_BIT_DEPTH = 8
    private val DEFAULT_VIDEO_BASE_SIZE = RESOLUTION_720P

    // Heuristic estimate of the bitrate each codec needs, relative to AVC, for comparable visual
    // quality with real-time hardware encoders (b/589976053). Used by [getReferenceVideoBitrate]
    // to convert a device-tuned bitrate of one codec into another. The values are not measured;
    // they assume smaller savings than offline encoder benchmarks typically report, which favors
    // quality when converting to a more efficient codec. The derived bitrate is never lower than
    // [getDefaultVideoBitrate] (see VideoEncoderConfigDefaultResolver).
    //
    // These are efficiency ratios, unlike the CDD-based base bitrates above, which are minimum
    // encoder capability requirements (hence AV1's higher CDD base despite its better efficiency).
    //
    // Codecs whose bitrate cannot be meaningfully derived from another codec are omitted, e.g.
    // APV (a high-bitrate intra-only mezzanine codec) and Dolby Vision (which can be AVC or HEVC
    // based), and fall back to [getDefaultVideoBitrate].
    private val RELATIVE_BITRATE_TO_AVC: Map<String, Double> =
        mapOf(
            MediaFormat.MIMETYPE_VIDEO_H263 to 1.5,
            MediaFormat.MIMETYPE_VIDEO_MPEG4 to 1.5,
            MediaFormat.MIMETYPE_VIDEO_AVC to 1.0,
            MediaFormat.MIMETYPE_VIDEO_VP8 to 1.0,
            MediaFormat.MIMETYPE_VIDEO_HEVC to 0.7,
            MediaFormat.MIMETYPE_VIDEO_VP9 to 0.7,
            MediaFormat.MIMETYPE_VIDEO_AV1 to 0.6,
        )

    /**
     * Returns a default video bitrate for when no other bitrate information is available.
     *
     * The bitrate is scaled from a base bitrate of the mime type, anchored at 720p @ 30fps and
     * 8-bit, to the given size, frame rate and bit depth. See [scaleBitrate].
     *
     * @param mimeType the video mime type.
     * @param size the video size.
     * @param frameRate the video frame rate.
     * @param bitDepth the video bit depth, e.g. 8 or 10.
     * @return the default video bitrate.
     */
    @JvmStatic
    public fun getDefaultVideoBitrate(
        mimeType: String,
        size: Size,
        frameRate: Int,
        bitDepth: Int,
    ): Int {
        val baseBitrate =
            when (mimeType) {
                MediaFormat.MIMETYPE_VIDEO_AV1 -> DEFAULT_VIDEO_BASE_BITRATE_AV1
                MediaFormat.MIMETYPE_VIDEO_AVC,
                MediaFormat.MIMETYPE_VIDEO_HEVC,
                // Dolby Vision profile 8 is HEVC based.
                MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION,
                MediaFormat.MIMETYPE_VIDEO_VP8,
                MediaFormat.MIMETYPE_VIDEO_VP9,
                MediaFormat.MIMETYPE_VIDEO_H263,
                MediaFormat.MIMETYPE_VIDEO_MPEG4 -> DEFAULT_VIDEO_BASE_BITRATE
                else -> DEFAULT_VIDEO_BASE_BITRATE
            }
        return scaleBitrate(
            baseBitrate = baseBitrate,
            actualBitDepth = bitDepth,
            baseBitDepth = DEFAULT_VIDEO_BASE_BIT_DEPTH,
            actualFrameRate = frameRate,
            baseFrameRate = DEFAULT_VIDEO_BASE_FRAME_RATE,
            actualWidth = size.width,
            baseWidth = DEFAULT_VIDEO_BASE_SIZE.width,
            actualHeight = size.height,
            baseHeight = DEFAULT_VIDEO_BASE_SIZE.height,
        )
    }

    /**
     * Returns the encoder data space for the given mime and profile.
     *
     * @return The data space for the given mime type and profile, or
     *   [VideoEncoderDataSpace.ENCODER_DATA_SPACE_UNSPECIFIED] if the profile represents SDR or is
     *   unsupported.
     */
    public fun mimeAndProfileToEncoderDataSpace(
        mimeType: String,
        codecProfileLevel: Int,
    ): VideoEncoderDataSpace {
        val profileToDataSpaceMap = MIME_TO_DATA_SPACE_MAP[mimeType]
        if (profileToDataSpaceMap != null) {
            val dataSpace = profileToDataSpaceMap[codecProfileLevel]
            if (dataSpace != null) {
                return dataSpace
            }
        }
        Logger.w(
            TAG,
            "Unsupported mime type $mimeType or profile level $codecProfileLevel. Data space is " +
                "unspecified.",
        )
        return ENCODER_DATA_SPACE_UNSPECIFIED
    }

    internal fun resolveFrameRates(
        videoSpec: VideoSpec,
        expectedCaptureFrameRateRange: Range<Int>,
    ): CaptureEncodeRates {
        val captureFrameRate: Int =
            if (expectedCaptureFrameRateRange == FRAME_RATE_RANGE_UNSPECIFIED) {
                VIDEO_FRAME_RATE_FIXED_DEFAULT
            } else {
                expectedCaptureFrameRateRange.upper
            }
        val encodeFrameRate: Int =
            if (videoSpec.encodeFrameRate != VideoSpec.ENCODE_FRAME_RATE_UNSPECIFIED) {
                videoSpec.encodeFrameRate
            } else {
                captureFrameRate
            }
        Logger.d(
            TAG,
            "Resolved capture/encode frame rate ${captureFrameRate}fps/${encodeFrameRate}fps, " +
                "[Expected operating range: " +
                if (expectedCaptureFrameRateRange == FRAME_RATE_RANGE_UNSPECIFIED) {
                    "<UNSPECIFIED>"
                } else {
                    "$expectedCaptureFrameRateRange"
                } +
                "]",
        )
        return CaptureEncodeRates(captureFrameRate, encodeFrameRate)
    }
}
