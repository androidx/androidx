/*
 * Copyright 2026 The Android Open Source Project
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

package androidx.camera.video.internal.workaround

import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat
import androidx.camera.video.internal.compat.quirk.AudioEncoderPrimingDelayQuirk
import androidx.camera.video.internal.workaround.AudioEncoderDelayCompensator.Companion.KEY_ENCODER_DELAY
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

private const val PLATFORM_AAC_CODEC_NAME = "c2.android.aac.encoder"
private const val SAMPLE_RATE = 48000
// 2048 samples at 48 kHz.
private const val FDK_DELAY_US = 42666L
private const val FIRST_INPUT_US = 1_000_000_000L

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class AudioEncoderDelayCompensatorTest {

    @Test
    fun quirkNotLoaded_returnsNull() {
        assertThat(createCompensator(quirk = null)).isNull()
    }

    @Test
    fun encoderNotAffected_returnsNull() {
        assertThat(createCompensator(codecName = "c2.vendor.aac.encoder")).isNull()
        assertThat(createCompensator(mimeType = MediaFormat.MIMETYPE_AUDIO_OPUS)).isNull()
        assertThat(createCompensator(profile = CodecProfileLevel.AACObjectHE)).isNull()
    }

    @Test
    fun invalidSampleRate_returnsNull() {
        assertThat(createCompensator(sampleRate = 0)).isNull()
    }

    @Test
    fun outputFollowsInput_shiftsBackByFdkDelay() {
        val compensator = createCompensator()!!
        compensator.recordInputTimestampUs(FIRST_INPUT_US)

        assertThat(compensator.compensateTimestampUs(FIRST_INPUT_US))
            .isEqualTo(FIRST_INPUT_US - FDK_DELAY_US)
        assertThat(compensator.compensateTimestampUs(FIRST_INPUT_US + 21333))
            .isEqualTo(FIRST_INPUT_US + 21333 - FDK_DELAY_US)
    }

    @Test
    fun needsInputTimestamp_falseAfterFirstRecord() {
        val compensator = createCompensator()!!
        assertThat(compensator.needsInputTimestamp()).isTrue()

        compensator.recordInputTimestampUs(FIRST_INPUT_US)

        assertThat(compensator.needsInputTimestamp()).isFalse()
    }

    @Test
    fun recordInputTimestampUs_keepsFirstTimestamp() {
        val compensator = createCompensator()!!
        compensator.recordInputTimestampUs(FIRST_INPUT_US)
        compensator.recordInputTimestampUs(FIRST_INPUT_US + FDK_DELAY_US)

        // Not shifted relative to the first input, so the workaround still applies.
        assertThat(compensator.compensateTimestampUs(FIRST_INPUT_US))
            .isEqualTo(FIRST_INPUT_US - FDK_DELAY_US)
    }

    @Test
    fun noInputTimestamp_shiftsBackByFdkDelay() {
        val compensator = createCompensator()!!

        assertThat(compensator.compensateTimestampUs(FIRST_INPUT_US))
            .isEqualTo(FIRST_INPUT_US - FDK_DELAY_US)
    }

    @Test
    fun encoderShiftedTimestamps_doesNotShiftAgain() {
        val compensator = createCompensator()!!
        compensator.recordInputTimestampUs(FIRST_INPUT_US)

        assertThat(compensator.compensateTimestampUs(FIRST_INPUT_US - FDK_DELAY_US))
            .isEqualTo(FIRST_INPUT_US - FDK_DELAY_US)
        assertThat(compensator.compensateTimestampUs(FIRST_INPUT_US - FDK_DELAY_US + 21333))
            .isEqualTo(FIRST_INPUT_US - FDK_DELAY_US + 21333)
    }

    @Test
    fun encoderShiftedTimestampsByOtherDelay_doesNotShiftAgain() {
        val compensator = createCompensator()!!
        compensator.recordInputTimestampUs(FIRST_INPUT_US)
        // 1600 samples at 48 kHz.
        val shiftedUs = FIRST_INPUT_US - 33333

        assertThat(compensator.compensateTimestampUs(shiftedUs)).isEqualTo(shiftedUs)
    }

    @Test
    fun outputFarFromInput_shiftsBackByFdkDelay() {
        // For example, an encoder that ignores the input timestamps and starts from 0.
        val compensator = createCompensator()!!
        compensator.recordInputTimestampUs(FIRST_INPUT_US)

        assertThat(compensator.compensateTimestampUs(0L)).isEqualTo(-FDK_DELAY_US)
    }

    @Test
    fun encoderReportsDelay_usesReportedDelayAndClearsKey() {
        val compensator = createCompensator()!!
        compensator.recordInputTimestampUs(FIRST_INPUT_US)
        val format = createOutputFormat(encoderDelayFrames = 1600)

        compensator.onOutputFormatChanged(format)

        assertThat(format.getInteger(KEY_ENCODER_DELAY)).isEqualTo(0)
        assertThat(compensator.compensateTimestampUs(FIRST_INPUT_US))
            .isEqualTo(FIRST_INPUT_US - 33333)
    }

    @Test
    fun encoderReportsZeroDelay_doesNotShift() {
        val compensator = createCompensator()!!
        compensator.recordInputTimestampUs(FIRST_INPUT_US)

        compensator.onOutputFormatChanged(createOutputFormat(encoderDelayFrames = 0))

        assertThat(compensator.compensateTimestampUs(FIRST_INPUT_US)).isEqualTo(FIRST_INPUT_US)
    }

    @Test
    fun encoderReportsDelayAndShiftedTimestamps_doesNotShiftAgain() {
        val compensator = createCompensator()!!
        compensator.recordInputTimestampUs(FIRST_INPUT_US)
        val format = createOutputFormat(encoderDelayFrames = 2048)

        compensator.onOutputFormatChanged(format)

        assertThat(format.getInteger(KEY_ENCODER_DELAY)).isEqualTo(0)
        assertThat(compensator.compensateTimestampUs(FIRST_INPUT_US - FDK_DELAY_US))
            .isEqualTo(FIRST_INPUT_US - FDK_DELAY_US)
    }

    @Test
    fun encoderDoesNotReportDelay_keepsFormatUnchanged() {
        val compensator = createCompensator()!!
        val format = createOutputFormat(encoderDelayFrames = null)

        compensator.onOutputFormatChanged(format)

        assertThat(format.containsKey(KEY_ENCODER_DELAY)).isFalse()
        assertThat(compensator.compensateTimestampUs(FIRST_INPUT_US))
            .isEqualTo(FIRST_INPUT_US - FDK_DELAY_US)
    }

    @Test
    fun keyEncoderDelay_matchesFrameworkKey() {
        assertThat(KEY_ENCODER_DELAY).isEqualTo(MediaFormat.KEY_ENCODER_DELAY)
    }

    private fun createCompensator(
        codecName: String = PLATFORM_AAC_CODEC_NAME,
        mimeType: String = MediaFormat.MIMETYPE_AUDIO_AAC,
        profile: Int = CodecProfileLevel.AACObjectLC,
        sampleRate: Int = SAMPLE_RATE,
        quirk: AudioEncoderPrimingDelayQuirk? = AudioEncoderPrimingDelayQuirk,
    ): AudioEncoderDelayCompensator? =
        AudioEncoderDelayCompensator.create(codecName, mimeType, profile, sampleRate, quirk)

    private fun createOutputFormat(encoderDelayFrames: Int?): MediaFormat =
        MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1).apply {
            if (encoderDelayFrames != null) {
                setInteger(KEY_ENCODER_DELAY, encoderDelayFrames)
            }
        }
}
