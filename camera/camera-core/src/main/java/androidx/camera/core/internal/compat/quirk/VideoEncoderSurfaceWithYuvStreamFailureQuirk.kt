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
import java.util.Locale

/**
 * QuirkSummary
 * - Bug Id: 599941345
 * - Description: Quirk denotes that video recording fails when VideoCapture outputs to the encoder
 *   surface together with an ImageAnalysis YUV stream, e.g. binding ImageAnalysis and VideoCapture
 *   without a Preview. On the Qualcomm devices, the camera provider crashes in
 *   ChiFeature2Base::CreateSession when configuring the streams. On the Exynos device, the HAL
 *   fails to register the encoder surface buffers, so no frame is output to the encoder. The issue
 *   doesn't happen when the camera outputs to a SurfaceTexture instead of the encoder surface.
 * - Device(s): Redmi Note 12 4G (tapas), Samsung Galaxy A05s (SM-A057), Samsung Galaxy J7 Neo
 *   (j7velte).
 *
 * @see androidx.camera.core.internal.compat.workaround.VideoEncoderSurfaceWithYuvStreamWorkaround
 */
@SuppressLint("CameraXQuirksClassDetector")
public object VideoEncoderSurfaceWithYuvStreamFailureQuirk : Quirk {

    @JvmStatic public fun load(): Boolean = isRedmiNote12 || isSamsungA05s || isSamsungJ7Neo

    // Redmi Note 12 4G non-NFC SKUs (e.g. 23028RA60L) use the "tapas" device name.
    private val isRedmiNote12: Boolean
        get() = (isDeviceFrom("xiaomi") || isDeviceFrom("redmi")) && isDevice("tapas")

    // The "a05s" device name is also used by the Galaxy F14 series with a different chipset, so
    // the model name is checked as well.
    private val isSamsungA05s: Boolean
        get() =
            isDeviceFrom("samsung") &&
                isDevice("a05s") &&
                Build.MODEL.uppercase(Locale.US).contains("SM-A057")

    private val isSamsungJ7Neo: Boolean
        get() = isDeviceFrom("samsung") && isDevice("j7velte")

    private fun isDevice(device: String): Boolean = device.equals(Build.DEVICE, ignoreCase = true)

    private fun isDeviceFrom(vendor: String): Boolean =
        vendor.equals(Build.BRAND, ignoreCase = true) ||
            vendor.equals(Build.MANUFACTURER, ignoreCase = true)
}
