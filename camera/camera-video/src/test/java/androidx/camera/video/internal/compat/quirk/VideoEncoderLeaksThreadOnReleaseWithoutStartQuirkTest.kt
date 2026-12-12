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

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class VideoEncoderLeaksThreadOnReleaseWithoutStartQuirkTest {

    @Config(minSdk = 29)
    @Test
    fun load_api29Plus_returnsTrue() {
        assertThat(VideoEncoderLeaksThreadOnReleaseWithoutStartQuirk.load()).isTrue()
    }

    @Config(maxSdk = 28)
    @Test
    fun load_preApi29_returnsFalse() {
        assertThat(VideoEncoderLeaksThreadOnReleaseWithoutStartQuirk.load()).isFalse()
    }

    @Test
    fun isAffectedCodec_codec2Encoders_returnsTrue() {
        assertThat(
                VideoEncoderLeaksThreadOnReleaseWithoutStartQuirk.isAffectedCodec(
                    "c2.qti.avc.encoder"
                )
            )
            .isTrue()
        assertThat(
                VideoEncoderLeaksThreadOnReleaseWithoutStartQuirk.isAffectedCodec(
                    "c2.android.avc.encoder"
                )
            )
            .isTrue()
        assertThat(
                VideoEncoderLeaksThreadOnReleaseWithoutStartQuirk.isAffectedCodec(
                    "fake.avc.encoder"
                )
            )
            .isTrue()
    }

    @Test
    fun isAffectedCodec_omxEncoders_returnsFalse() {
        assertThat(
                VideoEncoderLeaksThreadOnReleaseWithoutStartQuirk.isAffectedCodec(
                    "OMX.MTK.VIDEO.ENCODER.AVC"
                )
            )
            .isFalse()
        assertThat(
                VideoEncoderLeaksThreadOnReleaseWithoutStartQuirk.isAffectedCodec(
                    "OMX.qcom.video.encoder.avc"
                )
            )
            .isFalse()
        assertThat(
                VideoEncoderLeaksThreadOnReleaseWithoutStartQuirk.isAffectedCodec(
                    "omx.exynos.avc.encoder"
                )
            )
            .isFalse()
    }
}
