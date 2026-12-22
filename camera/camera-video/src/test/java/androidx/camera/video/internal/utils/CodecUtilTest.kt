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

package androidx.camera.video.internal.utils

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
import android.media.MediaFormat.MIMETYPE_AUDIO_AAC
import android.media.MediaFormat.MIMETYPE_AUDIO_OPUS
import android.media.MediaFormat.MIMETYPE_VIDEO_AV1
import android.media.MediaFormat.MIMETYPE_VIDEO_AVC
import android.media.MediaFormat.MIMETYPE_VIDEO_HEVC
import android.media.MediaFormat.createAudioFormat
import android.media.MediaFormat.createVideoFormat
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.camera.video.internal.encoder.InvalidConfigException
import com.google.common.truth.Truth.assertThat
import kotlin.test.Test
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowBuild
import org.robolectric.shadows.ShadowMediaCodec
import org.robolectric.shadows.ShadowMediaCodecList
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class CodecUtilTest {

    @Before
    fun setUp() {
        resetCodecState()
    }

    @After
    fun tearDown() {
        resetCodecState()
    }

    private fun resetCodecState() {
        CodecUtil.reset()
        ShadowMediaCodecList.reset()
        FailingShadowMediaCodec.failures.clear()
    }

    @Config(minSdk = 29)
    @Test
    fun getVideoEncoderMimeTypes_returnsOnlyVideoEncoders() {
        // Arrange.
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_AVC, isEncoder = true)
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_HEVC, isEncoder = false)
        addAudioCodecInfo(mimeType = MIMETYPE_AUDIO_AAC, isEncoder = true)
        addAudioCodecInfo(mimeType = MIMETYPE_AUDIO_OPUS, isEncoder = false)

        // Act.
        val videoTypes = CodecUtil.getVideoEncoderMimeTypes()

        // Assert.
        assertThat(videoTypes).containsExactly(MIMETYPE_VIDEO_AVC)
    }

    @Config(minSdk = 29)
    @Test
    fun getVideoEncoderMimeTypes_quirkDevice_excludesUnsupportedMimeTypes() {
        // Arrange.
        ShadowBuild.setBrand("google")
        ShadowBuild.setDevice("redfin")
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_AVC, name = "FakeAvcEncoder")
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_AV1, name = "FakeAv1Encoder")

        // Act.
        val videoTypes = CodecUtil.getVideoEncoderMimeTypes()

        // Assert.
        assertThat(videoTypes).containsExactly(MIMETYPE_VIDEO_AVC)
    }

    @Config(minSdk = 29)
    @Test
    fun getVideoEncoderMimeTypes_nonQuirkDevice_keepsAllMimeTypes() {
        // Arrange.
        ShadowBuild.setBrand("google")
        ShadowBuild.setDevice("panther")
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_AVC, name = "FakeAvcEncoder")
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_AV1, name = "FakeAv1Encoder")

        // Act.
        val videoTypes = CodecUtil.getVideoEncoderMimeTypes()

        // Assert.
        assertThat(videoTypes).containsExactly(MIMETYPE_VIDEO_AVC, MIMETYPE_VIDEO_AV1)
    }

    @Config(minSdk = 29)
    @Test
    fun findCodecAndGetCodecInfo_returnsFirstEncoderInCodecListOrder() {
        // Arrange.
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_AVC, name = "FirstAvcEncoder")
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_AVC, name = "SecondAvcEncoder")

        // Act.
        val codecInfo = CodecUtil.findCodecAndGetCodecInfo(MIMETYPE_VIDEO_AVC)

        // Assert.
        assertThat(codecInfo.name).isEqualTo("FirstAvcEncoder")
    }

    @Config(minSdk = 29)
    @Test
    fun findCodecAndGetCodecInfo_skipsDecodersAndOtherTypes() {
        // Arrange.
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_AVC, name = "AvcDecoder", isEncoder = false)
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_HEVC, name = "HevcEncoder")
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_AVC, name = "AvcEncoder")

        // Act.
        val codecInfo = CodecUtil.findCodecAndGetCodecInfo(MIMETYPE_VIDEO_AVC)

        // Assert.
        assertThat(codecInfo.name).isEqualTo("AvcEncoder")
    }

    @Config(minSdk = 29)
    @Test
    fun findCodecAndGetCodecInfo_matchesMimeTypeIgnoringCase() {
        // Arrange.
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_AVC, name = "AvcEncoder")

        // Act.
        val codecInfo = CodecUtil.findCodecAndGetCodecInfo(MIMETYPE_VIDEO_AVC.uppercase())

        // Assert.
        assertThat(codecInfo.name).isEqualTo("AvcEncoder")
    }

    @Config(minSdk = 29)
    @Test
    fun findCodecAndGetCodecInfo_usesPreloadedEncoderList() {
        // Arrange.
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_AVC, name = "AvcEncoder")
        CodecUtil.preloadEncoderInfos()
        // Codecs added after the preload are not seen, which shows the lookup uses the cache.
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_HEVC, name = "HevcEncoder")

        // Act & Assert.
        assertThat(CodecUtil.findCodecAndGetCodecInfo(MIMETYPE_VIDEO_AVC).name)
            .isEqualTo("AvcEncoder")
        assertThrows(InvalidConfigException::class.java) {
            CodecUtil.findCodecAndGetCodecInfo(MIMETYPE_VIDEO_HEVC)
        }
    }

    @Config(minSdk = 29)
    @Test
    fun createEncoder_createsEncoderReportedByFindCodecAndGetCodecInfo() {
        // Arrange.
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_AVC, name = "FirstAvcEncoder")
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_AVC, name = "SecondAvcEncoder")

        // Act.
        val codec = CodecUtil.createEncoder(MIMETYPE_VIDEO_AVC)

        // Assert.
        try {
            assertThat(codec.name)
                .isEqualTo(CodecUtil.findCodecAndGetCodecInfo(MIMETYPE_VIDEO_AVC).name)
            assertThat(codec.name).isEqualTo("FirstAvcEncoder")
        } finally {
            codec.release()
        }
    }

    @Config(minSdk = 29, shadows = [FailingShadowMediaCodec::class])
    @Test
    fun createEncoder_firstCandidateFails_createsNextCandidate() {
        // Arrange.
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_AVC, name = "FirstAvcEncoder")
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_AVC, name = "SecondAvcEncoder")
        FailingShadowMediaCodec.failures["FirstAvcEncoder"] =
            IllegalArgumentException("FirstAvcEncoder failed")

        // Act.
        val codec = CodecUtil.createEncoder(MIMETYPE_VIDEO_AVC)

        // Assert.
        try {
            assertThat(codec.name).isEqualTo("SecondAvcEncoder")
        } finally {
            codec.release()
        }
    }

    @Config(minSdk = 29, shadows = [FailingShadowMediaCodec::class])
    @Test
    fun createEncoder_allCandidatesFail_throwsWithLastError() {
        // Arrange.
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_AVC, name = "FirstAvcEncoder")
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_AVC, name = "SecondAvcEncoder")
        FailingShadowMediaCodec.failures["FirstAvcEncoder"] =
            IllegalArgumentException("FirstAvcEncoder failed")
        val lastError = IllegalArgumentException("SecondAvcEncoder failed")
        FailingShadowMediaCodec.failures["SecondAvcEncoder"] = lastError

        // Act.
        val exception =
            assertThrows(InvalidConfigException::class.java) {
                CodecUtil.createEncoder(MIMETYPE_VIDEO_AVC)
            }

        // Assert.
        assertThat(exception).hasCauseThat().isSameInstanceAs(lastError)
    }

    @Config(minSdk = 29)
    @Test
    fun findCodecAndGetCodecInfo_skipsAliases() {
        // Arrange: an alias listed before the encoder it points to.
        addVideoCodecInfo(
            mimeType = MIMETYPE_VIDEO_AVC,
            name = "AliasAvcEncoder",
            canonicalName = "CanonicalAvcEncoder",
        )
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_AVC, name = "CanonicalAvcEncoder")

        // Act.
        val codecInfo = CodecUtil.findCodecAndGetCodecInfo(MIMETYPE_VIDEO_AVC)

        // Assert.
        assertThat(codecInfo.name).isEqualTo("CanonicalAvcEncoder")
    }

    @Config(minSdk = 29)
    @Test
    fun createEncoder_noEncoder_throwsInvalidConfigException() {
        // Arrange.
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_HEVC, name = "HevcEncoder")

        // Act & Assert.
        assertThrows(InvalidConfigException::class.java) {
            CodecUtil.createEncoder(MIMETYPE_VIDEO_AVC)
        }
    }

    @Config(minSdk = 29)
    @Test
    fun findCodecAndGetCodecInfo_noEncoder_throwsInvalidConfigException() {
        // Arrange.
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_HEVC, name = "HevcEncoder")

        // Act & Assert.
        assertThrows(InvalidConfigException::class.java) {
            CodecUtil.findCodecAndGetCodecInfo(MIMETYPE_VIDEO_AVC)
        }
    }

    @Config(minSdk = 29)
    @Test
    fun preloadEncoderInfos_cachesEncoderMimeTypes() {
        // Arrange.
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_AVC, name = "FakeAvcEncoder")
        addAudioCodecInfo(mimeType = MIMETYPE_AUDIO_AAC, name = "FakeAacEncoder")

        // Act.
        CodecUtil.preloadEncoderInfos()
        // Codecs added after the preload are not seen, which shows the preload filled the cache.
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_HEVC, name = "FakeHevcEncoder")
        addAudioCodecInfo(mimeType = MIMETYPE_AUDIO_OPUS, name = "FakeOpusEncoder")

        // Assert.
        assertThat(CodecUtil.getVideoEncoderMimeTypes()).containsExactly(MIMETYPE_VIDEO_AVC)
        assertThat(CodecUtil.getAudioEncoderMimeTypes()).containsExactly(MIMETYPE_AUDIO_AAC)
    }

    @Config(minSdk = 29)
    @Test
    fun getHardwareVideoEncoderMimeTypes_excludesSoftwareOnlyMimeTypes() {
        // Arrange.
        addVideoCodecInfo(
            mimeType = MIMETYPE_VIDEO_AVC,
            name = "c2.vendor.avc.encoder",
            isHardwareAccelerated = true,
        )
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_HEVC, name = "c2.android.hevc.encoder")

        // Act.
        val videoTypes = CodecUtil.getHardwareVideoEncoderMimeTypes()

        // Assert.
        assertThat(videoTypes).containsExactly(MIMETYPE_VIDEO_AVC)
    }

    @Config(minSdk = 29)
    @Test
    fun getHardwareVideoEncoderMimeTypes_includesMimeTypeWithBothSoftwareAndHardwareEncoders() {
        // Arrange.
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_HEVC, name = "c2.android.hevc.encoder")
        addVideoCodecInfo(
            mimeType = MIMETYPE_VIDEO_HEVC,
            name = "c2.vendor.hevc.encoder",
            isHardwareAccelerated = true,
        )

        // Act.
        val videoTypes = CodecUtil.getHardwareVideoEncoderMimeTypes()

        // Assert.
        assertThat(videoTypes).containsExactly(MIMETYPE_VIDEO_HEVC)
    }

    @Config(minSdk = 29)
    @Test
    fun getHardwareVideoEncoderMimeTypes_quirkDevice_excludesUnsupportedMimeTypes() {
        // Arrange.
        ShadowBuild.setBrand("google")
        ShadowBuild.setDevice("redfin")
        addVideoCodecInfo(
            mimeType = MIMETYPE_VIDEO_AVC,
            name = "FakeAvcEncoder",
            isHardwareAccelerated = true,
        )
        addVideoCodecInfo(
            mimeType = MIMETYPE_VIDEO_AV1,
            name = "FakeAv1Encoder",
            isHardwareAccelerated = true,
        )

        // Act.
        val videoTypes = CodecUtil.getHardwareVideoEncoderMimeTypes()

        // Assert.
        assertThat(videoTypes).containsExactly(MIMETYPE_VIDEO_AVC)
    }

    @Config(minSdk = 29)
    @Test
    fun getAudioEncoderMimeTypes_returnsOnlyAudioEncoders() {
        // Arrange.
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_AVC, isEncoder = true)
        addVideoCodecInfo(mimeType = MIMETYPE_VIDEO_HEVC, isEncoder = false)
        addAudioCodecInfo(mimeType = MIMETYPE_AUDIO_AAC, isEncoder = true)
        addAudioCodecInfo(mimeType = MIMETYPE_AUDIO_OPUS, isEncoder = false)

        // Act.
        val videoTypes = CodecUtil.getAudioEncoderMimeTypes()

        // Assert.
        assertThat(videoTypes).containsExactly(MIMETYPE_AUDIO_AAC)
    }

    @Config(minSdk = 29)
    @Test
    fun getVideoEncoderMimeTypes_shouldBeLowerCase() {
        // Arrange.
        addVideoCodecInfo(mimeType = "video/AVC", isEncoder = true)

        // Act.
        val videoTypes = CodecUtil.getVideoEncoderMimeTypes()

        // Assert.
        assertThat(videoTypes).containsExactly(MIMETYPE_VIDEO_AVC.lowercase())
    }

    @Config(minSdk = 29)
    @Test
    fun getAudioEncoderMimeTypes_shouldBeLowerCase() {
        // Arrange.
        addAudioCodecInfo(mimeType = "audio/MP4A-LATM", isEncoder = true)

        // Act.
        val audioTypes = CodecUtil.getAudioEncoderMimeTypes()

        // Assert.
        assertThat(audioTypes).containsExactly(MIMETYPE_AUDIO_AAC.lowercase())
    }

    @Config(minSdk = 29)
    @Test
    fun isHardwareAccelerated_api29Plus_delegatesToMediaCodecInfo() {
        val hwCodec = createCodecInfo(name = "c2.hw.encoder", isHardwareAccelerated = true)
        val swCodec = createCodecInfo(name = "c2.hw.encoder", isHardwareAccelerated = false)

        assertThat(CodecUtil.isHardwareAccelerated(hwCodec, MIMETYPE_VIDEO_AVC)).isTrue()
        assertThat(CodecUtil.isHardwareAccelerated(swCodec, MIMETYPE_VIDEO_AVC)).isFalse()
    }

    @Config(maxSdk = 28)
    @Test
    fun isHardwareAccelerated_preApi29_audioIsAlwaysFalse() {
        val codec = createCodecInfo(name = "OMX.qcom.audio.encoder")

        assertThat(CodecUtil.isHardwareAccelerated(codec, MIMETYPE_AUDIO_AAC)).isFalse()
        assertThat(CodecUtil.isHardwareAccelerated(codec, "Audio/AAC")).isFalse()
        assertThat(CodecUtil.isHardwareAccelerated(codec, "AUDIO/MP4A-LATM")).isFalse()
    }

    @Config(maxSdk = 28)
    @Test
    fun isHardwareAccelerated_preApi29_arcCodecReturnsTrue() {
        val codec = createCodecInfo(name = "arc.video.encoder")

        assertThat(CodecUtil.isHardwareAccelerated(codec, MIMETYPE_VIDEO_AVC)).isTrue()
    }

    @Config(maxSdk = 28)
    @Test
    fun isHardwareAccelerated_preApi29_softwareCodecsReturnFalse() {
        val softwareNames =
            listOf(
                "OMX.google.h264.encoder",
                "OMX.ffmpeg.video.encoder",
                "OMX.SEC.avc.sw.dec",
                "OMX.sec.avc.sw.codec",
                "omx.qcom.video.decoder.hevcswvdec",
                "c2.android.av1.encoder",
                "c2.google.av1.encoder",
                "other.software.encoder",
            )
        for (name in softwareNames) {
            val codec = createCodecInfo(name = name)
            assertThat(CodecUtil.isHardwareAccelerated(codec, MIMETYPE_VIDEO_AVC)).isFalse()
        }
    }

    @Config(maxSdk = 28)
    @Test
    fun isHardwareAccelerated_preApi29_hardwareCodecsReturnTrue() {
        val hardwareNames =
            listOf(
                "OMX.qcom.video.encoder.avc",
                "c2.qti.avc.encoder",
                "OMX.Exynos.avc.encoder",
            )
        for (name in hardwareNames) {
            val codec = createCodecInfo(name = name)
            assertThat(CodecUtil.isHardwareAccelerated(codec, MIMETYPE_VIDEO_AVC)).isTrue()
        }
    }

    @Test
    fun isCodec2_c2Prefix_returnsTrue() {
        val c2Names =
            listOf("c2.android.avc.encoder", "c2.qti.avc.encoder", "C2.vendor.hevc.encoder")
        for (name in c2Names) {
            val codec = createCodecInfo(name = name)
            assertThat(CodecUtil.isCodec2(codec)).isTrue()
        }
    }

    @Test
    fun isCodec2_nonC2Prefix_returnsFalse() {
        val nonC2Names =
            listOf(
                "OMX.qcom.video.encoder.avc",
                "OMX.google.h264.encoder",
                "omx.c2.encoder",
                "c2",
                "fake.avc.encoder",
            )
        for (name in nonC2Names) {
            val codec = createCodecInfo(name = name)
            assertThat(CodecUtil.isCodec2(codec)).isFalse()
        }
    }

    @Config(minSdk = 29)
    @Test
    fun isCodec2_api29Alias_usesCanonicalName() {
        // MediaCodecInfoBuilder always sets canonicalName = name, so override mCanonicalName
        // directly to test alias resolution.
        val omxAliasToC2 = createCodecInfo(name = "OMX.google.h264.encoder")
        ReflectionHelpers.setField(omxAliasToC2, "mCanonicalName", "c2.android.avc.encoder")
        assertThat(omxAliasToC2.name).isEqualTo("OMX.google.h264.encoder")
        assertThat(omxAliasToC2.canonicalName).isEqualTo("c2.android.avc.encoder")
        assertThat(CodecUtil.isCodec2(omxAliasToC2)).isTrue()

        val c2AliasToOmx = createCodecInfo(name = "c2.alias.avc.encoder")
        ReflectionHelpers.setField(c2AliasToOmx, "mCanonicalName", "OMX.qcom.video.encoder.avc")
        assertThat(c2AliasToOmx.name).isEqualTo("c2.alias.avc.encoder")
        assertThat(c2AliasToOmx.canonicalName).isEqualTo("OMX.qcom.video.encoder.avc")
        assertThat(CodecUtil.isCodec2(c2AliasToOmx)).isFalse()
    }

    private fun createCodecInfo(
        name: String,
        isEncoder: Boolean = true,
        isHardwareAccelerated: Boolean = false,
        isSoftwareOnly: Boolean = false,
    ): MediaCodecInfo {
        val builder = MediaCodecInfoBuilder.newBuilder().setName(name).setIsEncoder(isEncoder)
        if (Build.VERSION.SDK_INT >= 29) {
            builder.setIsHardwareAccelerated(isHardwareAccelerated)
            builder.setIsSoftwareOnly(isSoftwareOnly)
        }
        return builder.build()
    }

    @RequiresApi(29) // ShadowMediaCodecList#addCodec requires API 29
    private fun addVideoCodecInfo(
        mimeType: String = MIMETYPE_VIDEO_AVC,
        name: String = "FakeVideoEncoder",
        isEncoder: Boolean = true,
        width: Int = 1920,
        height: Int = 1080,
        colorFormats: IntArray = intArrayOf(COLOR_FormatSurface),
        isHardwareAccelerated: Boolean = false,
        canonicalName: String? = null,
    ) {
        val format = createVideoFormat(mimeType, width, height)

        val caps =
            MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder()
                .setMediaFormat(format)
                .setIsEncoder(isEncoder)
                .setColorFormats(colorFormats)
                .build()

        val codecInfo =
            MediaCodecInfoBuilder.newBuilder()
                .setName(name)
                .setIsEncoder(isEncoder)
                .setIsHardwareAccelerated(isHardwareAccelerated)
                .setCapabilities(caps)
                .build()
        // MediaCodecInfoBuilder sets the canonical name to the name. A different canonical name
        // makes the codec an alias.
        canonicalName?.let { ReflectionHelpers.setField(codecInfo, "mCanonicalName", it) }

        ShadowMediaCodecList.addCodec(codecInfo)
    }

    @RequiresApi(29) // ShadowMediaCodecList#addCodec requires API 29
    private fun addAudioCodecInfo(
        mimeType: String = MIMETYPE_AUDIO_AAC,
        name: String = "FakeAudioEncoder",
        isEncoder: Boolean = true,
        sampleRate: Int = 44100,
        channelCount: Int = 1,
    ) {
        val format = createAudioFormat(mimeType, sampleRate, channelCount)

        val caps =
            MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder()
                .setMediaFormat(format)
                .setIsEncoder(isEncoder)
                .build()

        val codecInfo =
            MediaCodecInfoBuilder.newBuilder()
                .setName(name)
                .setIsEncoder(isEncoder)
                .setCapabilities(caps)
                .build()

        ShadowMediaCodecList.addCodec(codecInfo)
    }

    /** A [ShadowMediaCodec] that fails to create the codecs in [failures]. */
    @Implements(MediaCodec::class)
    class FailingShadowMediaCodec : ShadowMediaCodec() {
        @Implementation
        override fun __constructor__(name: String, nameIsType: Boolean, encoder: Boolean) {
            failures[name]?.let { throw it }
            super.__constructor__(name, nameIsType, encoder)
        }

        companion object {
            /** The error to throw when creating a codec, by codec name. */
            val failures = mutableMapOf<String, RuntimeException>()
        }
    }
}
