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
package androidx.camera.video.internal.config

import android.media.MediaCodecInfo
import android.media.MediaFormat.MIMETYPE_AUDIO_AAC
import android.media.MediaFormat.MIMETYPE_AUDIO_AMR_NB
import android.media.MediaFormat.MIMETYPE_AUDIO_AMR_WB
import android.media.MediaFormat.MIMETYPE_AUDIO_OPUS
import android.media.MediaFormat.MIMETYPE_AUDIO_VORBIS
import android.util.Rational
import androidx.camera.core.Logger
import androidx.camera.core.impl.EncoderProfilesProxy.AudioProfileProxy
import androidx.camera.core.impl.Timebase
import androidx.camera.video.AudioSpec
import androidx.camera.video.MediaConstants.MIME_TYPE_UNSPECIFIED
import androidx.camera.video.MediaSpec.Companion.OUTPUT_FORMAT_WEBM
import androidx.camera.video.MediaSpec.OutputFormat
import androidx.camera.video.internal.audio.AudioSettings
import androidx.camera.video.internal.audio.AudioSource
import androidx.camera.video.internal.encoder.AudioEncoderConfig
import androidx.camera.video.internal.encoder.AudioEncoderInfo
import androidx.camera.video.internal.encoder.EncoderConfig
import kotlin.math.abs
import kotlin.math.sign

/** A collection of utilities used for resolving and debugging audio configurations. */
public object AudioConfigUtil {
    private const val TAG = "AudioConfigUtil"

    // Default to 44100 Hz for AAC/general audio as mandated by Android CDD §5.4.
    public const val AUDIO_SAMPLE_RATE_DEFAULT: Int = 44100

    // Opus strictly requires 8k, 12k, 16k, 24k, or 48k Hz (RFC 6716, RFC 7845, Android CDD §5.1.1).
    // 48000 Hz is the standard fullband Opus sample rate.
    public const val AUDIO_SAMPLE_RATE_OPUS_DEFAULT: Int = 48000

    // AMR-NB strictly requires 8000 Hz (3GPP TS 26.071, Android CDD §5.1.1).
    public const val AUDIO_SAMPLE_RATE_AMR_NB_DEFAULT: Int = 8000

    // AMR-WB strictly requires 16000 Hz (3GPP TS 26.171, Android CDD §5.1.1).
    public const val AUDIO_SAMPLE_RATE_AMR_WB_DEFAULT: Int = 16000
    // Default to mono since that should be supported on the most devices.
    public const val AUDIO_CHANNEL_COUNT_DEFAULT: Int = AudioSpec.CHANNEL_COUNT_MONO

    // Defaults to PCM_16BIT as it's guaranteed supported on devices.
    public const val AUDIO_SOURCE_FORMAT_DEFAULT: Int = AudioSpec.SOURCE_FORMAT_PCM_16BIT

    // Defaults to Camcorder as this should be the source closest to the camera
    public const val AUDIO_SOURCE_DEFAULT: Int = AudioSpec.SOURCE_CAMCORDER
    /** Whether the audio capture is privacy sensitive if unspecified. */
    public const val PRIVACY_SENSITIVE_DEFAULT: Boolean = true

    private const val AAC_DEFAULT_PROFILE = MediaCodecInfo.CodecProfileLevel.AACObjectLC

    private const val AUDIO_ENCODER_MIME_MPEG4_DEFAULT = MIMETYPE_AUDIO_AAC

    private const val AUDIO_ENCODER_MIME_WEBM_DEFAULT = MIMETYPE_AUDIO_VORBIS

    /**
     * Resolves a compatible [AudioProfileProxy] from a list based on the provided MIME type.
     *
     * This method attempts to find the first profile in the provided list that matches the
     * requested [audioMime] and its corresponding codec profile. If the [audioMime] is set to
     * [MIME_TYPE_UNSPECIFIED], it will return the first available profile in the list.
     *
     * @param audioMime The desired audio MIME type.
     * @param audioProfiles A list of available [AudioProfileProxy]s.
     * @return The first matching [AudioProfileProxy], or `null` if no compatible profile is found.
     */
    public fun resolveCompatibleAudioProfile(
        audioMime: String,
        audioProfiles: List<AudioProfileProxy>,
    ): AudioProfileProxy? {
        val audioCodecProfile = audioMimeToAudioProfile(audioMime)
        return audioProfiles.firstOrNull {
            audioMime == MIME_TYPE_UNSPECIFIED ||
                (it.mediaType == audioMime && it.profile == audioCodecProfile)
        }
    }

    /**
     * Maps a given [OutputFormat] to its default audio MIME type.
     *
     * @param outputFormat The video recording output format.
     * @return The default audio MIME type string associated with the output format.
     */
    public fun outputFormatToAudioMime(@OutputFormat outputFormat: Int): String {
        return when (outputFormat) {
            OUTPUT_FORMAT_WEBM -> AUDIO_ENCODER_MIME_WEBM_DEFAULT
            else -> AUDIO_ENCODER_MIME_MPEG4_DEFAULT
        }
    }

    /**
     * Maps an audio MIME type to its corresponding standard [MediaCodecInfo.CodecProfileLevel].
     *
     * @param audioMime The audio MIME type.
     * @return The codec profile.
     */
    public fun audioMimeToAudioProfile(audioMime: String): Int =
        when (audioMime) {
            MIMETYPE_AUDIO_AAC -> AAC_DEFAULT_PROFILE
            else -> EncoderConfig.CODEC_PROFILE_NONE
        }

    /**
     * Resolves the audio source settings into an [AudioSettings].
     *
     * @param audioSpec the audio spec.
     * @param compatibleAudioProfile the compatible audio profile.
     * @param captureToEncodeRatio the capture to encode sample rate ratio.
     * @param audioMime the audio MIME type.
     * @param audioEncoderInfo the optional info of the audio encoder that will be used. When
     *   provided, settings supported by both the audio source and the encoder are preferred.
     * @return an AudioSettings.
     */
    @JvmStatic
    @JvmOverloads
    public fun resolveAudioSettings(
        audioSpec: AudioSpec,
        compatibleAudioProfile: AudioProfileProxy? = null,
        captureToEncodeRatio: Rational? = null,
        audioMime: String? = null,
        audioEncoderInfo: AudioEncoderInfo? = null,
    ): AudioSettings {
        val resolvedMime = audioMime ?: audioSpec.mimeType
        val defaultSampleRate =
            when (resolvedMime) {
                MIMETYPE_AUDIO_OPUS -> AUDIO_SAMPLE_RATE_OPUS_DEFAULT
                MIMETYPE_AUDIO_AMR_NB -> AUDIO_SAMPLE_RATE_AMR_NB_DEFAULT
                MIMETYPE_AUDIO_AMR_WB -> AUDIO_SAMPLE_RATE_AMR_WB_DEFAULT
                else -> AUDIO_SAMPLE_RATE_DEFAULT
            }
        return if (compatibleAudioProfile != null) {
                resolveAudioSettings(
                    audioSpec = audioSpec,
                    baseChannelCount = compatibleAudioProfile.channels,
                    baseSampleRate = compatibleAudioProfile.sampleRate,
                    channelCountFallbacks =
                        listOf(compatibleAudioProfile.channels, AUDIO_CHANNEL_COUNT_DEFAULT),
                    defaultSampleRate = defaultSampleRate,
                    captureToEncodeRatio = captureToEncodeRatio,
                    audioEncoderInfo = audioEncoderInfo,
                )
            } else {
                resolveAudioSettings(
                    audioSpec = audioSpec,
                    baseChannelCount = AUDIO_CHANNEL_COUNT_DEFAULT,
                    baseSampleRate = defaultSampleRate,
                    channelCountFallbacks = listOf(AUDIO_CHANNEL_COUNT_DEFAULT),
                    defaultSampleRate = defaultSampleRate,
                    captureToEncodeRatio = captureToEncodeRatio,
                    audioEncoderInfo = audioEncoderInfo,
                )
            }
            .also {
                Logger.d(
                    TAG,
                    "Resolved AUDIO settings: $it " +
                        "[audioSpec: $audioSpec, " +
                        "compatibleAudioProfile: $compatibleAudioProfile, " +
                        "captureToEncodeRatio: $captureToEncodeRatio, " +
                        "audioMime: $audioMime, " +
                        "audioEncoderInfo: ${audioEncoderInfo?.getName()}]",
                )
            }
    }

    /**
     * Resolves the audio source settings with a priority order.
     *
     * ##### Direct Resolution
     * * Audio Source: Resolved directly from [audioSpec] or defaults to [AUDIO_SOURCE_DEFAULT].
     * * Source Format: Resolved directly from [audioSpec] or defaults to
     *   [AUDIO_SOURCE_FORMAT_DEFAULT].
     *
     * ##### Priority-Based Resolution
     * For hardware compatibility, Channel Count and Sample Rate are resolved using a prioritized
     * fallback mechanism:
     * 1. **Channel Count (Priority 1)**: Determined by [audioSpec]. If unspecified, uses
     *    [baseChannelCount]. If a valid sample rate cannot be found for this count, the resolver
     *    iterates through [channelCountFallbacks].
     * 2. **Sample Rate (Priority 2)**: Determined by [audioSpec] or [baseSampleRate]. The final
     *    rate is validated against the [AudioSource] and the already-resolved channel count to
     *    ensure a supported combination.
     *
     * If [audioEncoderInfo] is provided, the above resolution is first performed while also
     * requiring the resulting encode sample rate to be supported by the encoder. Only if no such
     * combination exists does it fall back to validating against the [AudioSource] alone.
     *
     * @param audioSpec The user-provided audio requirements.
     * @param baseChannelCount The initial channel count to use if unspecified in [audioSpec].
     * @param baseSampleRate The initial sample rate to use if unspecified in [audioSpec].
     * @param channelCountFallbacks A list of fallback channel counts to attempt if the primary
     *   combination is unsupported by the hardware.
     * @param defaultSampleRate The fallback sample rate to use if no supported rate can be found.
     * @param captureToEncodeRatio The ratio used to calculate capture vs. encode sample rates.
     * @param audioEncoderInfo The optional info of the audio encoder that will be used.
     * @return A fully resolved [AudioSettings] object.
     */
    private fun resolveAudioSettings(
        audioSpec: AudioSpec,
        baseChannelCount: Int,
        baseSampleRate: Int,
        channelCountFallbacks: List<Int>,
        defaultSampleRate: Int,
        captureToEncodeRatio: Rational?,
        audioEncoderInfo: AudioEncoderInfo?,
    ): AudioSettings {
        // Resolve audio source
        val resolvedAudioSource = resolveAudioSource(audioSpec)

        // Resolve source format
        val resolvedSourceFormat = resolveAudioSourceFormat(audioSpec)

        // Resolve channel count and sample rate
        val targetChannelCount =
            if (audioSpec.channelCount != AudioSpec.CHANNEL_COUNT_UNSPECIFIED) {
                audioSpec.channelCount
            } else {
                baseChannelCount
            }

        val targetSampleRate =
            if (audioSpec.sampleRate != AudioSpec.SAMPLE_RATE_UNSPECIFIED) {
                audioSpec.sampleRate
            } else {
                baseSampleRate
            }

        // List of channel counts to try
        val channelCountsToTry = mutableListOf<Int>()
        channelCountsToTry.add(targetChannelCount)
        for (fallback in channelCountFallbacks) {
            if (!channelCountsToTry.contains(fallback)) {
                channelCountsToTry.add(fallback)
            }
        }

        // Prefer combinations whose encode sample rate is also supported by the encoder, since an
        // unsupported one makes the encoder fail to configure. Fall back to the audio source-only
        // check to preserve the previous behavior when the encoder can't satisfy any combination.
        val encoderCompatibleResult = audioEncoderInfo?.let { encoderInfo ->
            resolveChannelCountAndSampleRates(
                    channelCounts = channelCountsToTry,
                    targetEncodeSampleRate = targetSampleRate,
                    sourceFormat = resolvedSourceFormat,
                    captureToEncodeRatio = captureToEncodeRatio,
                    isEncodeSampleRateSupported = encoderInfo::isSampleRateSupported,
                )
                .also {
                    if (it == null) {
                        Logger.w(
                            TAG,
                            "No sample rate supported by both the audio source and the " +
                                "audio encoder ${encoderInfo.getName()}. Falling back to " +
                                "sample rates supported by the audio source only.",
                        )
                    }
                }
        }
        val (resolvedChannelCount, resolvedSampleRates) =
            encoderCompatibleResult
                ?: resolveChannelCountAndSampleRates(
                    channelCounts = channelCountsToTry,
                    targetEncodeSampleRate = targetSampleRate,
                    sourceFormat = resolvedSourceFormat,
                    captureToEncodeRatio = captureToEncodeRatio,
                )
                ?: run {
                    // No supported sample rate found. The default sample rate should work on most
                    // devices. May consider throw an exception or have other way to notify users
                    // that the specified sample rate can not be satisfied.
                    Logger.w(
                        TAG,
                        "No sample rate found or supported by audio source. Falling" +
                            " back to default channel count $AUDIO_CHANNEL_COUNT_DEFAULT and" +
                            " sample rate of $defaultSampleRate Hz",
                    )
                    AUDIO_CHANNEL_COUNT_DEFAULT to
                        CaptureEncodeRates(
                            defaultSampleRate,
                            toEncodeRate(defaultSampleRate, captureToEncodeRatio),
                        )
                }

        return AudioSettings.builder()
            .setAudioSource(resolvedAudioSource)
            .setAudioFormat(resolvedSourceFormat)
            .setChannelCount(resolvedChannelCount)
            .setCaptureSampleRate(resolvedSampleRates.captureRate)
            .setEncodeSampleRate(resolvedSampleRates.encodeRate)
            .setPrivacySensitive(resolveAudioRecordPrivacySensitive(audioSpec, resolvedAudioSource))
            .build()
    }

    /**
     * Resolves video related information into a [AudioEncoderConfig].
     *
     * @param audioMimeInfo the audio mime info.
     * @param inputTimebase the timebase of the input frame.
     * @param audioSettings the audio settings.
     * @param audioSpec the audio spec.
     * @return a AudioEncoderConfig.
     */
    @JvmStatic
    public fun resolveAudioEncoderConfig(
        audioMimeInfo: AudioMimeInfo,
        inputTimebase: Timebase,
        audioSettings: AudioSettings,
        audioSpec: AudioSpec,
    ): AudioEncoderConfig {
        val configSupplier =
            if (audioMimeInfo.compatibleAudioProfile != null) {
                AudioEncoderConfigAudioProfileResolver(
                    mimeType = audioMimeInfo.mimeType,
                    audioProfile = audioMimeInfo.profile,
                    inputTimebase = inputTimebase,
                    audioSpec = audioSpec,
                    audioSettings = audioSettings,
                    audioProfileProxy = audioMimeInfo.compatibleAudioProfile,
                )
            } else {
                AudioEncoderConfigDefaultResolver(
                    mimeType = audioMimeInfo.mimeType,
                    audioProfile = audioMimeInfo.profile,
                    inputTimeBase = inputTimebase,
                    audioSpec = audioSpec,
                    audioSettings = audioSettings,
                )
            }
        return configSupplier.get()
    }

    /**
     * The audio sources for which the platform allows setting whether the audio capture is privacy
     * sensitive. Other audio sources keep the platform default.
     *
     * @see android.media.AudioRecord.Builder.setPrivacySensitive
     */
    private val PRIVACY_SENSITIVE_CONFIGURABLE_SOURCES =
        setOf(
            AudioSpec.SOURCE_MIC,
            AudioSpec.SOURCE_CAMCORDER,
            AudioSpec.SOURCE_VOICE_RECOGNITION,
            AudioSpec.SOURCE_VOICE_COMMUNICATION,
            AudioSpec.SOURCE_UNPROCESSED,
            AudioSpec.SOURCE_VOICE_PERFORMANCE,
        )

    /**
     * Resolves whether the audio capture is privacy sensitive. It is [PRIVACY_SENSITIVE_DEFAULT] if
     * unspecified in [audioSpec].
     */
    @JvmStatic
    public fun resolvePrivacySensitive(audioSpec: AudioSpec): Boolean =
        audioSpec.privacySensitive ?: PRIVACY_SENSITIVE_DEFAULT

    /**
     * Resolves whether the audio capture is privacy sensitive for the [android.media.AudioRecord],
     * or `null` to keep the platform default for an audio source that isn't in
     * [PRIVACY_SENSITIVE_CONFIGURABLE_SOURCES], such as [AudioSpec.SOURCE_DEFAULT].
     *
     * @see android.media.AudioRecord.Builder.setPrivacySensitive
     */
    private fun resolveAudioRecordPrivacySensitive(
        audioSpec: AudioSpec,
        audioSource: Int,
    ): Boolean? =
        if (audioSource in PRIVACY_SENSITIVE_CONFIGURABLE_SOURCES) {
            resolvePrivacySensitive(audioSpec)
        } else {
            null
        }

    public fun resolveAudioSource(audioSpec: AudioSpec): Int {
        var resolvedAudioSource = audioSpec.source
        if (resolvedAudioSource == AudioSpec.SOURCE_UNSPECIFIED) {
            resolvedAudioSource = AUDIO_SOURCE_DEFAULT
            Logger.d(TAG, "Using default AUDIO source: $resolvedAudioSource")
        } else {
            Logger.d(TAG, "Using provided AUDIO source: $resolvedAudioSource")
        }
        return resolvedAudioSource
    }

    public fun resolveAudioSourceFormat(audioSpec: AudioSpec): Int {
        var resolvedAudioSourceFormat = audioSpec.sourceFormat
        if (resolvedAudioSourceFormat == AudioSpec.SOURCE_FORMAT_UNSPECIFIED) {
            // TODO: This should come from a priority list and may need to be combined with
            //  AudioSource.isSettingsSupported.
            resolvedAudioSourceFormat = AUDIO_SOURCE_FORMAT_DEFAULT
            Logger.d(TAG, "Using default AUDIO source format: $resolvedAudioSourceFormat")
        } else {
            Logger.d(TAG, "Using provided AUDIO source format: $resolvedAudioSourceFormat")
        }
        return resolvedAudioSourceFormat
    }

    /**
     * Selects [initialTargetSampleRate] if supported, otherwise the nearest supported sample rate
     * from [AudioSettings.COMMON_SAMPLE_RATES].
     *
     * A sample rate is supported if it is supported by the [AudioSource] with the given
     * [channelCount] and [sourceFormat], and [isSampleRateAcceptable] returns `true` for it.
     *
     * @return the selected sample rate, or `null` if no supported sample rate is found.
     */
    public fun selectSampleRateOrNearestSupported(
        channelCount: Int,
        sourceFormat: Int,
        initialTargetSampleRate: Int,
        isSampleRateAcceptable: (Int) -> Boolean = { true },
    ): Int? {
        var selectedSampleRate = initialTargetSampleRate
        // Sample rates sorted by proximity to initial target.
        var sortedCommonSampleRates: List<Int>? = null
        var i = 0
        do {
            val isSupportedBySource =
                AudioSource.isSettingsSupported(selectedSampleRate, channelCount, sourceFormat)
            if (isSupportedBySource && isSampleRateAcceptable(selectedSampleRate)) {
                return selectedSampleRate
            } else if (!isSupportedBySource) {
                Logger.d(
                    TAG,
                    "Sample rate $selectedSampleRate Hz is not supported by " +
                        "audio source with channel count $channelCount and source " +
                        "format $sourceFormat",
                )
            } else {
                Logger.d(
                    TAG,
                    "Sample rate $selectedSampleRate Hz is supported by audio source but " +
                        "rejected by the encoder check",
                )
            }

            // If the initial target isn't supported, sort the array of published common sample
            // rates by closeness to target  and step through until we've found one that is
            // supported.
            if (sortedCommonSampleRates == null) {
                Logger.d(
                    TAG,
                    "Trying common sample rates in proximity order to target " +
                        "$initialTargetSampleRate Hz",
                )
                sortedCommonSampleRates = ArrayList(AudioSettings.COMMON_SAMPLE_RATES)
                // If the relative difference is zero, i.e., the target is halfway
                // between the two, always prefer the larger sample rate for quality.
                sortedCommonSampleRates.sortWith { x: Int, y: Int ->
                    val relativeDifference =
                        abs(x - initialTargetSampleRate) - abs(y - initialTargetSampleRate)
                    // If the relative difference is zero, i.e., the target is halfway
                    // between the two, always prefer the larger sample rate for quality.
                    if (relativeDifference == 0) {
                        (x - y).sign
                    } else {
                        relativeDifference.sign
                    }
                }
            }
            if (i < sortedCommonSampleRates.size) {
                selectedSampleRate = sortedCommonSampleRates[i++]
            } else {
                break
            }
        } while (true)

        return null
    }

    public fun scaleBitrate(
        baseBitrate: Int,
        actualChannelCount: Int,
        baseChannelCount: Int,
        actualSampleRate: Int,
        baseSampleRate: Int,
    ): Int {
        // Scale bitrate based on source number of channels relative to base channel count.
        val channelCountRatio = Rational(actualChannelCount, baseChannelCount)
        // Scale bitrate based on source sample rate relative to profile sample rate.
        val sampleRateRatio = Rational(actualSampleRate, baseSampleRate)
        val resolvedBitrate =
            (baseBitrate * channelCountRatio.toDouble() * sampleRateRatio.toDouble()).toInt()
        var debugString = ""
        if (Logger.isDebugEnabled(TAG)) {
            debugString =
                "Base Bitrate(${baseBitrate}bps) * Channel Count Ratio($actualChannelCount / " +
                    "$baseChannelCount) * Sample Rate Ratio($actualSampleRate / $baseSampleRate) " +
                    "= $resolvedBitrate"
        }
        Logger.d(TAG, debugString)
        return resolvedBitrate
    }

    /**
     * Returns the first channel count in [channelCounts] that has a supported sample rate, paired
     * with the resolved capture and encode sample rates, or `null` if none is found.
     */
    private fun resolveChannelCountAndSampleRates(
        channelCounts: List<Int>,
        targetEncodeSampleRate: Int,
        sourceFormat: Int,
        captureToEncodeRatio: Rational?,
        isEncodeSampleRateSupported: (Int) -> Boolean = { true },
    ): Pair<Int, CaptureEncodeRates>? = channelCounts.firstNotNullOfOrNull { channelCount ->
        resolveSampleRates(
                targetEncodeSampleRate = targetEncodeSampleRate,
                channelCount = channelCount,
                sourceFormat = sourceFormat,
                captureToEncodeRatio = captureToEncodeRatio,
                isEncodeSampleRateSupported = isEncodeSampleRateSupported,
            )
            ?.let { channelCount to it }
    }

    internal fun resolveSampleRates(
        targetEncodeSampleRate: Int,
        channelCount: Int,
        sourceFormat: Int,
        captureToEncodeRatio: Rational?,
        isEncodeSampleRateSupported: (Int) -> Boolean = { true },
    ): CaptureEncodeRates? {
        // The encoder check applies to the encode rate derived from each candidate capture rate.
        val isCaptureSampleRateAcceptable = { captureRate: Int ->
            isEncodeSampleRateSupported(toEncodeRate(captureRate, captureToEncodeRatio))
        }
        val resolvedCaptureSampleRate: Int
        val resolvedEncodeSampleRate: Int
        if (captureToEncodeRatio == null) {
            resolvedCaptureSampleRate =
                selectSampleRateOrNearestSupported(
                    channelCount,
                    sourceFormat,
                    targetEncodeSampleRate,
                    isCaptureSampleRateAcceptable,
                ) ?: return null
            resolvedEncodeSampleRate = resolvedCaptureSampleRate
        } else {
            val scaledInitialTargetEncodeSampleRate =
                toCaptureRate(
                    encodeRate = targetEncodeSampleRate,
                    captureToEncodeRatio = captureToEncodeRatio,
                )
            resolvedCaptureSampleRate =
                selectSampleRateOrNearestSupported(
                    channelCount,
                    sourceFormat,
                    scaledInitialTargetEncodeSampleRate,
                    isCaptureSampleRateAcceptable,
                ) ?: return null
            resolvedEncodeSampleRate =
                toEncodeRate(
                    captureRate = resolvedCaptureSampleRate,
                    captureToEncodeRatio = captureToEncodeRatio,
                )
        }
        Logger.d(
            TAG,
            "Resolved capture/encode sample rate ${resolvedCaptureSampleRate}Hz/" +
                "${resolvedEncodeSampleRate}Hz, [target sample rate: $targetEncodeSampleRate, " +
                "channel count: $channelCount, source format: $sourceFormat, " +
                "capture to encode sample rate ratio: $captureToEncodeRatio]",
        )
        return CaptureEncodeRates(resolvedCaptureSampleRate, resolvedEncodeSampleRate)
    }
}
