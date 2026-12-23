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

package androidx.camera.core.internal.compat.workaround

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.impl.SessionConfig.SESSION_TYPE_HIGH_SPEED
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.utils.UseCaseUtil.isVideoCapture
import androidx.camera.core.internal.compat.quirk.DeviceQuirks
import androidx.camera.core.internal.compat.quirk.VideoEncoderSurfaceWithYuvStreamFailureQuirk

/**
 * Workaround to avoid VideoCapture outputting to the encoder surface together with an ImageAnalysis
 * YUV stream.
 *
 * Surface processing is force enabled for the VideoCapture when it's bound with an ImageAnalysis
 * but without a Preview, so that the camera outputs to a SurfaceTexture instead of the encoder
 * surface. It's not applied when a Preview is also bound: since the guaranteed SDR stream
 * combinations have no (PRIV, PRIV, YUV) entry, binding fails without StreamSharing and is retried
 * with Preview and VideoCapture combined by StreamSharing, which outputs to a SurfaceTexture. This
 * has been verified on the affected devices.
 *
 * @see VideoEncoderSurfaceWithYuvStreamFailureQuirk
 */
public object VideoEncoderSurfaceWithYuvStreamWorkaround {

    /**
     * Returns whether surface processing should be force enabled for [useCase].
     *
     * Returns `true` when [useCase] is a VideoCapture and [streamSpecs] contains an ImageAnalysis
     * but no Preview. [streamSpecs] should contain the use cases bound to the camera. When
     * VideoCapture is a child of a StreamSharing, the camera outputs to the StreamSharing's
     * SurfaceTexture, so it's not affected.
     */
    @JvmStatic
    public fun shouldForceEnableSurfaceProcessing(
        useCase: UseCase,
        streamSpecs: Map<UseCase, StreamSpec>,
    ): Boolean {
        if (!isQuirkEnabled() || !useCase.isVideoCapture()) return false
        val videoStreamSpec = streamSpecs[useCase] ?: return false
        // Surface processing isn't supported by high speed sessions.
        if (videoStreamSpec.sessionType == SESSION_TYPE_HIGH_SPEED) return false

        return streamSpecs.keys.any { it is ImageAnalysis } &&
            streamSpecs.keys.none { it is Preview }
    }

    private fun isQuirkEnabled(): Boolean =
        DeviceQuirks.get(VideoEncoderSurfaceWithYuvStreamFailureQuirk::class.java) != null
}
