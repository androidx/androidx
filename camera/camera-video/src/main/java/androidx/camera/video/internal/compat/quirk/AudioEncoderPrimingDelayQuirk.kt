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

import android.annotation.SuppressLint
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat
import androidx.camera.core.impl.Quirk
import androidx.camera.video.internal.workaround.AudioEncoderDelayCompensator

/**
 * QuirkSummary
 * - Bug Id: 589963916
 * - Description: The platform AAC encoder outputs 2048 samples of priming but doesn't shift the
 *   output timestamps or report the delay, so the recorded audio plays about 43 ms late.
 * - Device(s): All devices that use the platform AAC encoder.
 *
 * @see AudioEncoderDelayCompensator
 */
@SuppressLint("CameraXQuirksClassDetector")
public object AudioEncoderPrimingDelayQuirk : Quirk {

    /** The `nDelay` of the FDK AAC-LC encoder with all modules enabled (1600 + 448). */
    public const val FDK_AAC_LC_DELAY_FRAMES: Int = 2048

    private val FDK_AAC_ENCODER_NAMES = setOf("c2.android.aac.encoder", "OMX.google.aac.encoder")

    // FDK encodes AAC Main as AAC-LC.
    private val FDK_AAC_LC_PROFILES =
        setOf(CodecProfileLevel.AACObjectMain, CodecProfileLevel.AACObjectLC)

    @JvmStatic public fun load(): Boolean = true

    /** Returns the priming delay in samples, or 0 if the encoder isn't affected. */
    public fun getPrimingDelayFrames(codecName: String, mimeType: String, profile: Int): Int {
        if (
            mimeType != MediaFormat.MIMETYPE_AUDIO_AAC ||
                codecName !in FDK_AAC_ENCODER_NAMES ||
                profile !in FDK_AAC_LC_PROFILES
        ) {
            return 0
        }
        return FDK_AAC_LC_DELAY_FRAMES
    }
}
