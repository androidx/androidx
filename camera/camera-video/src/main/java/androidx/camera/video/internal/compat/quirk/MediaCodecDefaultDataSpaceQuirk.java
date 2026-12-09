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

package androidx.camera.video.internal.compat.quirk;

import static androidx.camera.video.internal.encoder.VideoEncoderDataSpace.ENCODER_DATA_SPACE_BT709;

import androidx.camera.core.impl.Quirk;
import androidx.camera.video.internal.encoder.VideoEncoderDataSpace;

import org.jspecify.annotations.NonNull;

/**
 * <p>QuirkSummary
 *     Bug Id: b/382186115
 *     Description: MediaCodec requires explicitly setting of data space (color standard, color
 *                  transfer, color range), and should not be allowed to infer the data space. In
 *                  the case where the camera is directly connected to MediaCodec, the camera passes
 *                  the data space information to MediaCodec via buffers, so MediaCodec does not
 *                  need to infer the data space. For the case involving OpenGL, OpenGL does not
 *                  pass through the original data space, so if the data space is not explicitly set
 *                  to MediaCodec, MediaCodec will guess the data space through heuristic ways. As a
 *                  result, for the case record from camera to MediaCodec involving OpenGL, the data
 *                  space is undefined and the value might depend on OEM implementation, for example
 *                  it may be fixed to a certain value or vary depending on the resolution.
 *     Device(s): all devices
 */
public class MediaCodecDefaultDataSpaceQuirk implements Quirk {


    static boolean load() {
        return true;
    }

    /**
     * Returns the suggested {@link VideoEncoderDataSpace} for the current device.
     */
    @NonNull
    public VideoEncoderDataSpace getSuggestedDataSpace() {
        // OpenGL renders RGB in the sRGB colorspace. According to Camera2 doc, "Image processing
        // code can safely treat the output RGB as being in the sRGB colorspace", which uses the
        // BT.709 primaries, and the sRGB and BT.709 transfer functions both approximate gamma 2.2.
        // (https://developer.android.com/reference/android/hardware/camera2/package-summary)
        // So the BT.709 standard and SDR video transfer describe the rendered content, and setting
        // them keeps the encoder from guessing the standard from the resolution.
        // The range of the encoded YUV is a separate choice from the RGB input. Use limited range,
        // which is the only range defined by BT.709 and the default when a video doesn't signal
        // its range. androidx.media3 Transformer also encodes sRGB input as BT.709 limited range.
        return ENCODER_DATA_SPACE_BT709;
    }
}
