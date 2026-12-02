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

import android.media.MediaFormat
import androidx.camera.core.Logger
import androidx.camera.video.internal.compat.quirk.AudioEncoderPrimingDelayQuirk
import java.util.concurrent.atomic.AtomicLong

/**
 * Shifts the audio encoder output timestamps back by the priming delay.
 *
 * See [AudioEncoderPrimingDelayQuirk]. To avoid compensating twice after a platform fix, it uses
 * the delay in [KEY_ENCODER_DELAY] if the encoder reports it, and skips the shift if the encoder
 * already shifted the timestamps.
 */
public class AudioEncoderDelayCompensator
private constructor(private val encodeSampleRate: Int, private var codecDelayUs: Long) {
    private val firstInputTimeUs = AtomicLong(NO_TIMESTAMP)
    private var hasCheckedFirstOutput = false

    /** Returns whether the first input timestamp is still needed. */
    public fun needsInputTimestamp(): Boolean = firstInputTimeUs.get() == NO_TIMESTAMP

    /** Records the first input timestamp. Call it before the buffer is queued to the codec. */
    public fun recordInputTimestampUs(presentationTimeUs: Long) {
        if (presentationTimeUs >= 0) {
            firstInputTimeUs.compareAndSet(NO_TIMESTAMP, presentationTimeUs)
        }
    }

    /** Uses the reported delay, and clears it so that the muxer doesn't compensate it again. */
    public fun onOutputFormatChanged(outputFormat: MediaFormat) {
        if (!outputFormat.containsKey(KEY_ENCODER_DELAY)) {
            return
        }
        val sampleRate =
            if (outputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                encodeSampleRate
            }
        codecDelayUs = framesToUs(outputFormat.getInteger(KEY_ENCODER_DELAY), sampleRate)
        outputFormat.setInteger(KEY_ENCODER_DELAY, 0)
        Logger.d(TAG, "Encoder reports codecDelayUs = $codecDelayUs")
    }

    /** Returns the output timestamp shifted back by the codec delay. */
    public fun compensateTimestampUs(presentationTimeUs: Long): Long {
        if (codecDelayUs <= 0) {
            return presentationTimeUs
        }
        if (!hasCheckedFirstOutput) {
            hasCheckedFirstOutput = true
            val firstInputUs = firstInputTimeUs.get()
            if (
                firstInputUs != NO_TIMESTAMP &&
                    isShiftedByEncoder(firstInputUs, presentationTimeUs, codecDelayUs)
            ) {
                Logger.d(TAG, "The encoder already shifted the timestamps.")
                codecDelayUs = 0
                return presentationTimeUs
            }
        }
        return presentationTimeUs - codecDelayUs
    }

    public companion object {
        private const val TAG = "AudioEncoderDelayComp"
        private const val NO_TIMESTAMP = -1L

        /** [MediaFormat.KEY_ENCODER_DELAY], which is API 30. */
        public const val KEY_ENCODER_DELAY: String = "encoder-delay"

        /** Returns a compensator, or `null` if the quirk doesn't apply to the encoder. */
        @JvmStatic
        public fun create(
            codecName: String,
            mimeType: String,
            profile: Int,
            encodeSampleRate: Int,
            quirk: AudioEncoderPrimingDelayQuirk?,
        ): AudioEncoderDelayCompensator? {
            if (quirk == null) {
                return null
            }
            val delayUs =
                framesToUs(
                    quirk.getPrimingDelayFrames(codecName, mimeType, profile),
                    encodeSampleRate,
                )
            if (delayUs <= 0) {
                return null
            }
            Logger.d(TAG, "Compensate $codecName with codecDelayUs = $delayUs")
            return AudioEncoderDelayCompensator(encodeSampleRate, delayUs)
        }

        // The upper bound excludes encoders that don't follow the input timestamps.
        internal fun isShiftedByEncoder(
            firstInputTimeUs: Long,
            firstOutputTimeUs: Long,
            expectedDelayUs: Long,
        ): Boolean {
            val shiftUs = firstInputTimeUs - firstOutputTimeUs
            return shiftUs >= expectedDelayUs / 2 && shiftUs <= expectedDelayUs * 2
        }

        private fun framesToUs(frames: Int, sampleRate: Int): Long {
            if (frames <= 0 || sampleRate <= 0) {
                return 0L
            }
            return frames * 1_000_000L / sampleRate
        }
    }
}
