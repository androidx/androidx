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

package androidx.camera.core.internal.compat.quirk

import android.annotation.SuppressLint
import android.os.Build
import androidx.camera.core.impl.Quirk

/**
 * QuirkSummary
 * - Bug Id: b/403450605
 * - Description: Quirk denotes that the repeating request fails when an HDR VideoCapture outputs to
 *   the encoder surface together with a repeating stream of a different aspect ratio, e.g. a 16:9
 *   HDR VideoCapture with a 4:3 Preview. It also happens when VideoCapture is bound without a
 *   Preview, since a 4:3 PRIV stream is bound implicitly for metering repeating. As a result of the
 *   repeating request failure, both preview and video capture fail. The issue doesn't happen when
 *   the camera outputs to a SurfaceTexture instead of the encoder surface, or when the streams have
 *   the same aspect ratio, so the metering repeating stream in camera2 uses the aspect ratio of the
 *   video. The quirk is applied on all Samsung devices so that new models don't need to be added
 *   one by one, and the workaround is only applied when the issue can happen.
 * - Device(s): Samsung devices. Verified on Galaxy S25, S26, Z Fold7, Z TriFold and Z Fold8 series.
 *
 * @see androidx.camera.core.internal.compat.workaround.HdrVideoAspectRatioWorkaround
 */
@SuppressLint("CameraXQuirksClassDetector")
public object HdrRepeatingRequestFailureQuirk : Quirk {

    @JvmStatic
    public fun load(): Boolean =
        "samsung".equals(Build.BRAND, ignoreCase = true) ||
            "samsung".equals(Build.MANUFACTURER, ignoreCase = true)
}
