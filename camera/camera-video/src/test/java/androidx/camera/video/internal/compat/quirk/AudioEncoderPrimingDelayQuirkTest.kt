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

package androidx.camera.video.internal.compat.quirk

import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class AudioEncoderPrimingDelayQuirkTest {

    @Test
    fun load_returnsTrue() {
        assertThat(AudioEncoderPrimingDelayQuirk.load()).isTrue()
    }

    @Test
    fun platformAacLcEncoder_returnsFdkDelay() {
        assertThat(getPrimingDelayFrames()).isEqualTo(2048)
    }

    @Test
    fun legacyPlatformAacEncoderName_returnsFdkDelay() {
        assertThat(getPrimingDelayFrames(codecName = "OMX.google.aac.encoder")).isEqualTo(2048)
    }

    @Test
    fun aacMainProfile_returnsFdkDelay() {
        // The FDK encoder encodes AAC Main as AAC-LC.
        assertThat(getPrimingDelayFrames(profile = CodecProfileLevel.AACObjectMain)).isEqualTo(2048)
    }

    @Test
    fun otherEncoder_returnsZero() {
        assertThat(getPrimingDelayFrames(codecName = "c2.vendor.aac.encoder")).isEqualTo(0)
    }

    @Test
    fun aacProfileWithOtherDelay_returnsZero() {
        assertThat(getPrimingDelayFrames(profile = CodecProfileLevel.AACObjectHE)).isEqualTo(0)
        assertThat(getPrimingDelayFrames(profile = CodecProfileLevel.AACObjectELD)).isEqualTo(0)
    }

    @Test
    fun nonAacMimeType_returnsZero() {
        assertThat(getPrimingDelayFrames(mimeType = MediaFormat.MIMETYPE_AUDIO_OPUS)).isEqualTo(0)
    }

    private fun getPrimingDelayFrames(
        codecName: String = "c2.android.aac.encoder",
        mimeType: String = MediaFormat.MIMETYPE_AUDIO_AAC,
        profile: Int = CodecProfileLevel.AACObjectLC,
    ): Int = AudioEncoderPrimingDelayQuirk.getPrimingDelayFrames(codecName, mimeType, profile)
}
