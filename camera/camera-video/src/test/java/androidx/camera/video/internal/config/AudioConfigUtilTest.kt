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

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodecInfo.CodecProfileLevel.AACObjectLC
import android.media.MediaFormat.MIMETYPE_AUDIO_AAC
import android.media.MediaFormat.MIMETYPE_AUDIO_AMR_NB
import android.media.MediaFormat.MIMETYPE_AUDIO_AMR_WB
import android.media.MediaFormat.MIMETYPE_AUDIO_OPUS
import android.media.MediaFormat.MIMETYPE_AUDIO_VORBIS
import android.media.MediaRecorder
import android.util.Rational
import androidx.camera.testing.impl.EncoderProfilesUtil.createFakeAudioProfileProxy
import androidx.camera.video.AudioSpec
import androidx.camera.video.AudioSpec.Companion.CHANNEL_COUNT_MONO
import androidx.camera.video.AudioSpec.Companion.SOURCE_FORMAT_PCM_16BIT
import androidx.camera.video.MediaConstants.MIME_TYPE_UNSPECIFIED
import androidx.camera.video.internal.audio.AudioSource
import androidx.camera.video.internal.encoder.EncoderConfig.CODEC_PROFILE_NONE
import androidx.camera.video.internal.encoder.FakeAudioEncoderInfo
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(
    sdk = [Config.ALL_SDKS],
    shadows =
        [
            AudioConfigUtilTest.ShadowAudioFormatBuilder::class,
            AudioConfigUtilTest.ShadowAudioRecord::class,
        ],
)
class AudioConfigUtilTest {

    @Before
    fun setUp() {
        ShadowAudioFormatBuilder.reset()
        ShadowAudioRecord.reset()
    }

    @After
    fun tearDown() {
        ShadowAudioFormatBuilder.reset()
        ShadowAudioRecord.reset()
    }

    @Test
    fun resolveAudioSettings_unsupportedSampleRate_fallsBack() {
        // Arrange
        val audioSpec = AudioSpec.builder().setSampleRate(44100).build()

        // Only support 48000
        ShadowAudioRecord.setSupportedSettings(listOf(ShadowAudioRecord.Setting(48000, 1)))

        // Act
        val settings = AudioConfigUtil.resolveAudioSettings(audioSpec)

        // Assert
        assertThat(settings.captureSampleRate).isEqualTo(48000)
    }

    @Test
    fun resolveAudioSettings_privacySensitiveNotSet_isTrue() {
        val settings = AudioConfigUtil.resolveAudioSettings(AudioSpec.builder().build())

        assertThat(settings.privacySensitive).isTrue()
    }

    @Test
    fun resolveAudioSettings_defaultAudioSource_keepsPlatformPrivacySensitive() {
        val settings =
            AudioConfigUtil.resolveAudioSettings(
                AudioSpec.builder()
                    .setSource(AudioSpec.SOURCE_DEFAULT)
                    .setPrivacySensitive(true)
                    .build()
            )

        // The platform doesn't allow setting it explicitly for AudioSource.DEFAULT.
        assertThat(settings.privacySensitive).isNull()
    }

    @Test
    fun resolveAudioSettings_defaultAudioSourceWithUnspecifiedOrFalse_keepsPlatformDefault() {
        for (privacySensitive in listOf(AudioSpec.PRIVACY_SENSITIVE_UNSPECIFIED, false)) {
            val settings =
                AudioConfigUtil.resolveAudioSettings(
                    AudioSpec.builder()
                        .setSource(AudioSpec.SOURCE_DEFAULT)
                        .setPrivacySensitive(privacySensitive)
                        .build()
                )

            assertWithMessage("privacySensitive $privacySensitive")
                .that(settings.privacySensitive)
                .isNull()
        }
    }

    @Test
    fun resolveAudioSettings_micAudioSourceWithUnspecified_isPrivacySensitive() {
        // Unlike the platform default for MIC, CameraX defaults to privacy sensitive.
        val settings =
            AudioConfigUtil.resolveAudioSettings(
                AudioSpec.builder().setSource(AudioSpec.SOURCE_MIC).build()
            )

        assertThat(settings.privacySensitive).isTrue()
    }

    @Test
    fun resolveAudioSettings_allowedAudioSources_setPrivacySensitive() {
        for (source in
            listOf(
                AudioSpec.SOURCE_MIC,
                AudioSpec.SOURCE_CAMCORDER,
                AudioSpec.SOURCE_VOICE_RECOGNITION,
                AudioSpec.SOURCE_VOICE_COMMUNICATION,
                AudioSpec.SOURCE_UNPROCESSED,
                AudioSpec.SOURCE_VOICE_PERFORMANCE,
            )) {
            val settings =
                AudioConfigUtil.resolveAudioSettings(
                    AudioSpec.builder().setSource(source).setPrivacySensitive(false).build()
                )

            assertWithMessage("source $source").that(settings.privacySensitive).isFalse()
        }
    }

    @Test
    fun resolveAudioSettings_privacySensitive_isPropagated() {
        val privacySensitiveSettings =
            AudioConfigUtil.resolveAudioSettings(
                AudioSpec.builder().setPrivacySensitive(true).build()
            )
        val notPrivacySensitiveSettings =
            AudioConfigUtil.resolveAudioSettings(
                AudioSpec.builder().setPrivacySensitive(false).build()
            )

        assertThat(privacySensitiveSettings.privacySensitive).isTrue()
        assertThat(notPrivacySensitiveSettings.privacySensitive).isFalse()
    }

    @Test
    fun resolveAudioSettings_unsupportedChannelCount_fallsBack() {
        // Arrange
        val audioSpec = AudioSpec.builder().setChannelCount(2).build()

        // Only support Mono
        ShadowAudioRecord.setSupportedSettings(listOf(ShadowAudioRecord.Setting(48000, 1)))

        // Act
        val settings = AudioConfigUtil.resolveAudioSettings(audioSpec)

        // Assert
        assertThat(settings.channelCount).isEqualTo(1)
    }

    @Test
    fun resolveAudioSettings_unsupportedSampleRateAndChannelCount_fallsBack() {
        // Arrange
        // Initial request: Stereo, 44100Hz
        val audioSpec = AudioSpec.builder().setChannelCount(2).setSampleRate(44100).build()

        // ONLY support:
        // 1. Mono (1 channel) with 48000Hz
        // 2. Mono (1 channel) with 44100Hz
        // (Stereo is not supported at all)
        ShadowAudioRecord.setSupportedSettings(
            listOf(ShadowAudioRecord.Setting(48000, 1), ShadowAudioRecord.Setting(44100, 1))
        )

        // Act
        val settings = AudioConfigUtil.resolveAudioSettings(audioSpec)

        // Assert:
        // 1. First it tries Stereo + 44100Hz -> Fails
        // 2. Then it tries Stereo + COMMON_SAMPLE_RATES -> All fail
        // 3. Then it falls back to Mono (default) + 44100Hz -> Succeeds
        assertThat(settings.channelCount).isEqualTo(1)
        assertThat(settings.captureSampleRate).isEqualTo(44100)
    }

    @Test
    fun resolveAudioSettings_sampleRateUnsupportedByEncoder_fallsBackToEncoderSupportedRate() {
        // Arrange: AudioRecord supports everything, encoder (e.g. Opus) only supports 48000/24000.
        val audioSpec = AudioSpec.builder().setSampleRate(44100).build()
        val audioEncoderInfo = FakeAudioEncoderInfo(supportedSampleRates = setOf(48000, 24000))

        // Act
        val settings =
            AudioConfigUtil.resolveAudioSettings(
                audioSpec,
                audioMime = MIMETYPE_AUDIO_OPUS,
                audioEncoderInfo = audioEncoderInfo,
            )

        // Assert: 44100 is rejected by the encoder, nearest encoder-supported rate is chosen.
        assertThat(settings.captureSampleRate).isEqualTo(48000)
        assertThat(settings.encodeSampleRate).isEqualTo(48000)
    }

    @Test
    fun resolveAudioSettings_sampleRateSupportedByEncoder_isKept() {
        val audioSpec = AudioSpec.builder().setSampleRate(44100).build()
        val audioEncoderInfo = FakeAudioEncoderInfo(supportedSampleRates = setOf(44100, 48000))

        val settings =
            AudioConfigUtil.resolveAudioSettings(audioSpec, audioEncoderInfo = audioEncoderInfo)

        assertThat(settings.captureSampleRate).isEqualTo(44100)
    }

    @Test
    fun resolveAudioSettings_encoderAndSourceIntersection_isPreferredOverChannelCount() {
        // Arrange: Stereo is only supported by AudioRecord at 44100, which the encoder rejects.
        // Mono is supported by AudioRecord at 48000, which the encoder accepts.
        val audioSpec = AudioSpec.builder().setChannelCount(2).setSampleRate(44100).build()
        ShadowAudioRecord.setSupportedSettings(
            listOf(ShadowAudioRecord.Setting(44100, 2), ShadowAudioRecord.Setting(48000, 1))
        )
        val audioEncoderInfo = FakeAudioEncoderInfo(supportedSampleRates = setOf(48000))

        // Act
        val settings =
            AudioConfigUtil.resolveAudioSettings(audioSpec, audioEncoderInfo = audioEncoderInfo)

        // Assert: an encoder-compatible combination wins over the preferred channel count.
        assertThat(settings.channelCount).isEqualTo(1)
        assertThat(settings.captureSampleRate).isEqualTo(48000)
    }

    @Test
    fun resolveAudioSettings_noRateSupportedByEncoder_fallsBackToSourceOnlyResolution() {
        val audioSpec = AudioSpec.builder().setSampleRate(44100).build()
        val audioEncoderInfo = FakeAudioEncoderInfo(supportedSampleRates = emptySet())

        val settings =
            AudioConfigUtil.resolveAudioSettings(audioSpec, audioEncoderInfo = audioEncoderInfo)

        // Assert: preserves the previous behavior (source-only validation).
        assertThat(settings.captureSampleRate).isEqualTo(44100)
    }

    @Test
    fun resolveSampleRates_withRatio_encoderCheckAppliesToEncodeRate() {
        // Capture-to-encode ratio 2: target encode 24000 -> capture 48000 -> encode 24000.
        // Encoder rejects 24000 but accepts 22050, so capture 44100 -> encode 22050 is chosen.
        val result =
            AudioConfigUtil.resolveSampleRates(
                targetEncodeSampleRate = 24000,
                channelCount = CHANNEL_COUNT_MONO,
                sourceFormat = SOURCE_FORMAT_PCM_16BIT,
                captureToEncodeRatio = Rational(2, 1),
                isEncodeSampleRateSupported = { it == 22050 },
            )

        assertThat(result).isNotNull()
        assertThat(result!!.captureRate).isEqualTo(44100)
        assertThat(result.encodeRate).isEqualTo(22050)
    }

    @Test
    fun resolveSampleRates_noRatio() {
        val targetEncodeSampleRate = 24000
        val captureToEncodeRatio: Rational? = null

        val result =
            AudioConfigUtil.resolveSampleRates(
                targetEncodeSampleRate,
                CHANNEL_COUNT_MONO,
                SOURCE_FORMAT_PCM_16BIT,
                captureToEncodeRatio,
            )

        assertThat(result).isNotNull()
        assertThat(result!!.captureRate).isEqualTo(24000)
        assertThat(result.encodeRate).isEqualTo(24000)
    }

    @Test
    fun resolveSampleRates_withRatio() {
        val targetEncodeSampleRate = 24000
        val captureToEncodeRatio = Rational(2, 1)

        val result =
            AudioConfigUtil.resolveSampleRates(
                targetEncodeSampleRate,
                CHANNEL_COUNT_MONO,
                SOURCE_FORMAT_PCM_16BIT,
                captureToEncodeRatio,
            )

        assertThat(result).isNotNull()
        assertThat(result!!.captureRate).isEqualTo(48000)
        assertThat(result.encodeRate).isEqualTo(24000)
    }

    @Test
    fun resolveSampleRates_withRatioExceeding192kHz_fallsBackTo192kHz() {
        ShadowAudioFormatBuilder.allowSampleRatesAbove192kHz = true

        val result =
            AudioConfigUtil.resolveSampleRates(
                targetEncodeSampleRate = 48000,
                channelCount = CHANNEL_COUNT_MONO,
                sourceFormat = SOURCE_FORMAT_PCM_16BIT,
                captureToEncodeRatio = Rational(240, 30),
            )

        assertThat(result).isEqualTo(CaptureEncodeRates(captureRate = 192000, encodeRate = 24000))
    }

    @Test
    fun resolveCompatibleAudioProfile_matchesSpecificMimeAndProfile_returnsProfile() {
        // Arrange: Prepare profiles including one matching AAC
        val audioMime = MIMETYPE_AUDIO_AAC
        val matchingProfile =
            createFakeAudioProfileProxy(audioMediaType = audioMime, profile = AACObjectLC)
        val profiles =
            listOf(
                createFakeAudioProfileProxy(audioMediaType = MIMETYPE_AUDIO_VORBIS),
                matchingProfile,
            )

        // Act
        val result = AudioConfigUtil.resolveCompatibleAudioProfile(audioMime, profiles)

        // Assert
        assertThat(result).isEqualTo(matchingProfile)
    }

    @Test
    fun resolveCompatibleAudioProfile_matchesMimeButMismatchesProfile_returnsNull() {
        // Arrange: Create a profile that has the right MIME but the WRONG profile integer
        val audioMime = MIMETYPE_AUDIO_AAC
        val mismatchingProfile =
            createFakeAudioProfileProxy(audioMediaType = audioMime, profile = CODEC_PROFILE_NONE)
        val profiles = listOf(mismatchingProfile)

        // Act
        val result = AudioConfigUtil.resolveCompatibleAudioProfile(audioMime, profiles)

        // Assert: Even though MIME matches, the profile check should fail it
        assertThat(result).isNull()
    }

    @Test
    fun resolveCompatibleAudioProfile_noMatchReturnsNull() {
        // Arrange: Request a MIME type not present in the list
        val audioMime = MIMETYPE_AUDIO_VORBIS
        val profiles =
            listOf(
                createFakeAudioProfileProxy(
                    audioMediaType = MIMETYPE_AUDIO_AAC,
                    profile = AACObjectLC,
                )
            )

        // Act
        val result = AudioConfigUtil.resolveCompatibleAudioProfile(audioMime, profiles)

        // Assert
        assertThat(result).isNull()
    }

    @Test
    fun resolveCompatibleAudioProfile_unspecifiedMimeReturnsFirstProfile() {
        // Arrange: Provide a list of profiles
        val audioMime = MIME_TYPE_UNSPECIFIED
        val profiles =
            listOf(
                createFakeAudioProfileProxy(audioMediaType = MIMETYPE_AUDIO_VORBIS),
                createFakeAudioProfileProxy(
                    audioMediaType = MIMETYPE_AUDIO_AAC,
                    profile = AACObjectLC,
                ),
            )

        // Act
        val result = AudioConfigUtil.resolveCompatibleAudioProfile(audioMime, profiles)

        // Assert: It should return the first available profile
        assertThat(result).isEqualTo(profiles.first())
    }

    @Test
    fun resolveAudioSettings_opusMimeWithoutProfile_resolvesTo48k() {
        val audioSpec = AudioSpec.builder().setMimeType(MIMETYPE_AUDIO_OPUS).build()
        val settings = AudioConfigUtil.resolveAudioSettings(audioSpec)
        assertThat(settings.captureSampleRate).isEqualTo(48000)
        assertThat(settings.encodeSampleRate).isEqualTo(48000)
    }

    @Test
    fun resolveAudioSettings_opusMimeParameterWithoutProfile_resolvesTo48k() {
        val audioSpec = AudioSpec.builder().build()
        val settings =
            AudioConfigUtil.resolveAudioSettings(audioSpec, audioMime = MIMETYPE_AUDIO_OPUS)
        assertThat(settings.captureSampleRate).isEqualTo(48000)
        assertThat(settings.encodeSampleRate).isEqualTo(48000)
    }

    @Test
    fun resolveAudioSettings_defaultAudioSpecWithProfile_producesValidSourceEnum() {
        val audioProfile = createFakeAudioProfileProxy(profile = AACObjectLC)
        val audioSpec = AudioSpec.builder().build()
        val resolvedAudioSourceEnum =
            AudioConfigUtil.resolveAudioSettings(audioSpec, audioProfile).audioSource

        assertThat(resolvedAudioSourceEnum)
            .isAnyOf(MediaRecorder.AudioSource.CAMCORDER, MediaRecorder.AudioSource.MIC)
    }

    @Test
    fun resolveAudioSettings_defaultAudioSpecWithoutProfile_producesValidSourceEnum() {
        val audioSpec = AudioSpec.builder().build()
        val resolvedAudioSourceEnum = AudioConfigUtil.resolveAudioSettings(audioSpec).audioSource

        assertThat(resolvedAudioSourceEnum)
            .isAnyOf(MediaRecorder.AudioSource.CAMCORDER, MediaRecorder.AudioSource.MIC)
    }

    @Test
    fun resolveAudioSettings_defaultAudioSpecWithProfile_producesValidSourceFormat() {
        val audioProfile = createFakeAudioProfileProxy(profile = AACObjectLC)
        val audioSpec = AudioSpec.builder().build()
        val resolvedAudioSourceFormat =
            AudioConfigUtil.resolveAudioSettings(audioSpec, audioProfile).audioFormat

        assertThat(resolvedAudioSourceFormat).isNotEqualTo(AudioFormat.ENCODING_INVALID)
    }

    @Test
    fun resolveAudioSettings_defaultAudioSpecWithoutProfile_producesValidSourceFormat() {
        val audioSpec = AudioSpec.builder().build()
        val resolvedAudioSourceFormat = AudioConfigUtil.resolveAudioSettings(audioSpec).audioFormat

        assertThat(resolvedAudioSourceFormat).isNotEqualTo(AudioFormat.ENCODING_INVALID)
    }

    @Test
    fun resolveAudioSettings_amrNbMimeWithoutProfile_resolvesTo8k() {
        val audioSpec = AudioSpec.builder().setMimeType(MIMETYPE_AUDIO_AMR_NB).build()
        val settings = AudioConfigUtil.resolveAudioSettings(audioSpec)
        assertThat(settings.captureSampleRate).isEqualTo(8000)
        assertThat(settings.encodeSampleRate).isEqualTo(8000)
    }

    @Test
    fun resolveAudioSettings_amrWbMimeWithoutProfile_resolvesTo16k() {
        val audioSpec = AudioSpec.builder().setMimeType(MIMETYPE_AUDIO_AMR_WB).build()
        val settings = AudioConfigUtil.resolveAudioSettings(audioSpec)
        assertThat(settings.captureSampleRate).isEqualTo(16000)
        assertThat(settings.encodeSampleRate).isEqualTo(16000)
    }

    @Test
    fun resolveAudioSettings_unsupportedSettingsWithCodec_fallsBackToCodecDefaultSampleRate() {
        val audioSpec = AudioSpec.builder().build()
        // Simulate device where AudioRecord fails all queries
        ShadowAudioRecord.setSupportedSettings(emptyList())

        val settings =
            AudioConfigUtil.resolveAudioSettings(audioSpec, audioMime = MIMETYPE_AUDIO_AMR_NB)
        assertThat(settings.captureSampleRate).isEqualTo(8000)
        assertThat(settings.encodeSampleRate).isEqualTo(8000)
    }

    @Test
    fun resolveAudioSettings_unsupportedSettingsWithProfile_fallsBackToDefaultSampleRate() {
        val audioSpec = AudioSpec.builder().build()
        // Audio profile with 48000 Hz sample rate
        val audioProfile =
            createFakeAudioProfileProxy(
                bitrate = 156000,
                sampleRate = 48000,
                channelCount = 2,
                profile = AACObjectLC,
            )
        // Simulate device where AudioRecord fails all queries
        ShadowAudioRecord.setSupportedSettings(emptyList())

        val settings =
            AudioConfigUtil.resolveAudioSettings(audioSpec, compatibleAudioProfile = audioProfile)
        // Should fall back to default sample rate (44100 for AAC), NOT the profile's 48000
        assertThat(settings.captureSampleRate).isEqualTo(AudioConfigUtil.AUDIO_SAMPLE_RATE_DEFAULT)
        assertThat(settings.encodeSampleRate).isEqualTo(AudioConfigUtil.AUDIO_SAMPLE_RATE_DEFAULT)
        assertThat(settings.channelCount).isEqualTo(AudioConfigUtil.AUDIO_CHANNEL_COUNT_DEFAULT)
    }

    @Test
    fun resolveAudioSettings_sampleRateCanOverrideEncoderProfiles_ifSupported() {
        val audioProfile =
            createFakeAudioProfileProxy(
                bitrate = 156000,
                sampleRate = 48000,
                channelCount = 2,
                profile = AACObjectLC,
            )
        // Both 44100 and 48000 are supported
        ShadowAudioRecord.setSupportedSettings(
            listOf(
                ShadowAudioRecord.Setting(44100, 2),
                ShadowAudioRecord.Setting(48000, 2),
            )
        )
        val overrideSampleRate = 44100
        val audioSpec = AudioSpec.builder().setSampleRate(overrideSampleRate).build()

        val resolvedAudioSettings = AudioConfigUtil.resolveAudioSettings(audioSpec, audioProfile)

        assertThat(resolvedAudioSettings.encodeSampleRate).isNotEqualTo(audioProfile.sampleRate)
        assertThat(resolvedAudioSettings.encodeSampleRate).isEqualTo(overrideSampleRate)
    }

    @Test
    fun resolveAudioSettings_nonDefaultAudioSpec_resolvesToSupportedSettings() {
        val audioProfile =
            createFakeAudioProfileProxy(
                bitrate = 156000,
                sampleRate = 48000,
                channelCount = 2,
                profile = AACObjectLC,
            )
        ShadowAudioRecord.setSupportedSettings(
            listOf(
                ShadowAudioRecord.Setting(44100, 1),
                ShadowAudioRecord.Setting(44100, 2),
                ShadowAudioRecord.Setting(48000, 1),
                ShadowAudioRecord.Setting(48000, 2),
            )
        )

        val audioSpecs =
            listOf(
                AudioSpec.builder().setSampleRate(1000).build(),
                AudioSpec.builder().setSampleRate(10000).build(),
                AudioSpec.builder().setSampleRate(44100).build(),
                AudioSpec.builder().setSampleRate(48000).build(),
                AudioSpec.builder().setSampleRate(100000).build(),
                AudioSpec.builder().setChannelCount(1).build(),
                AudioSpec.builder().setChannelCount(2).build(),
                AudioSpec.builder().setSampleRate(1000).setChannelCount(1).build(),
                AudioSpec.builder().setSampleRate(10000).setChannelCount(2).build(),
                AudioSpec.builder().setSampleRate(44100).setChannelCount(1).build(),
                AudioSpec.builder().setSampleRate(44100).setChannelCount(2).build(),
                AudioSpec.builder().setSampleRate(48000).setChannelCount(1).build(),
                AudioSpec.builder().setSampleRate(48000).setChannelCount(2).build(),
                AudioSpec.builder().setSampleRate(100000).setChannelCount(2).build(),
            )

        audioSpecs.forEach { spec ->
            val settings = AudioConfigUtil.resolveAudioSettings(spec, audioProfile)
            assertWithMessage(
                    "Combination failed: spec[sampleRate=${spec.sampleRate}, " +
                        "channelCount=${spec.channelCount}], " +
                        "resolved[captureSampleRate=${settings.captureSampleRate}, " +
                        "channelCount=${settings.channelCount}, " +
                        "audioFormat=${settings.audioFormat}]"
                )
                .that(
                    AudioSource.isSettingsSupported(
                        settings.captureSampleRate,
                        settings.channelCount,
                        settings.audioFormat,
                    )
                )
                .isTrue()
        }
    }

    @Implements(AudioRecord::class)
    class ShadowAudioRecord {
        data class Setting(val sampleRate: Int, val channelCount: Int)

        companion object {
            // null means "support everything" (default state)
            private var supportedConfigs: Set<Setting>? = null

            fun setSupportedSettings(configs: Collection<Setting>?) {
                supportedConfigs = configs?.toSet()
            }

            fun reset() {
                supportedConfigs = null
            }

            @Suppress("unused")
            @Implementation
            @JvmStatic
            fun getMinBufferSize(sampleRateInHz: Int, channelConfig: Int, audioFormat: Int): Int {
                val configs = supportedConfigs ?: return 1024

                val channelCount =
                    when (channelConfig) {
                        AudioFormat.CHANNEL_IN_MONO -> 1
                        AudioFormat.CHANNEL_IN_STEREO -> 2
                        else -> 0
                    }

                return if (configs.contains(Setting(sampleRateInHz, channelCount))) {
                    1024
                } else {
                    // AudioRecord returns ERROR_BAD_VALUE (-2) for unsupported settings
                    -1
                }
            }
        }
    }

    @Implements(AudioFormat.Builder::class)
    class ShadowAudioFormatBuilder {
        @RealObject private lateinit var realBuilder: AudioFormat.Builder

        companion object {
            var allowSampleRatesAbove192kHz = false

            fun reset() {
                allowSampleRatesAbove192kHz = false
            }
        }

        @Suppress("unused")
        @Implementation
        fun setSampleRate(sampleRate: Int): AudioFormat.Builder {
            if (allowSampleRatesAbove192kHz && sampleRate > 192000) {
                // Simulate OEM ROMs (e.g., Hi-Res playback) that accept sample rates > 192 kHz in
                // AudioFormat.Builder even though AudioRecord.Builder.build() rejects them.
                Shadow.directlyOn<AudioFormat.Builder, AudioFormat.Builder>(
                    realBuilder,
                    AudioFormat.Builder::class.java,
                    "setSampleRate",
                    ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType, 192000),
                )
                ReflectionHelpers.setField(realBuilder, "mSampleRate", sampleRate)
                return realBuilder
            }
            return Shadow.directlyOn(
                realBuilder,
                AudioFormat.Builder::class.java,
                "setSampleRate",
                ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType, sampleRate),
            )
        }
    }
}
