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
 * - Bug Id: 599941345, 599580398
 * - Description: Quirk denotes that video recording fails when VideoCapture outputs to the encoder
 *   surface together with an ImageAnalysis YUV stream, e.g. binding ImageAnalysis and VideoCapture
 *   without a Preview. On the Qualcomm devices, the camera provider crashes in
 *   ChiFeature2Base::CreateSession when configuring the streams (Redmi Note 12 4G, Redmi Note 13
 *   4G, Galaxy A05s) or CamX configure_streams() fails with max_buffers=0 / codec timeout (Honor
 *   90). On the Exynos 7870 devices (Galaxy J7 Neo, Galaxy J7 Prime, Galaxy J6), the HAL fails to
 *   allocate or deliver encoder surface buffers, so no frame is output to the encoder. The issue
 *   doesn't happen when the camera outputs to a SurfaceTexture instead of the encoder surface.
 * - Device(s): Honor 90 (REA-NX9), Redmi Note 12 4G (tapas), Redmi Note 13 4G (sapphire), Samsung
 *   Galaxy A05s (SM-A057), Samsung Galaxy J6 (j6lte), Samsung Galaxy J7 Neo (j7velte), Samsung
 *   Galaxy J7 Prime (on7xelte).
 *
 * @see androidx.camera.core.internal.compat.workaround.VideoEncoderSurfaceWithYuvStreamWorkaround
 */
@SuppressLint("CameraXQuirksClassDetector")
public object VideoEncoderSurfaceWithYuvStreamFailureQuirk : Quirk {

    @JvmStatic
    public fun load(): Boolean =
        isHonor90 ||
            isRedmiNote12 ||
            isRedmiNote13 ||
            isSamsungA05s ||
            isSamsungJ6 ||
            isSamsungJ7Neo ||
            isSamsungJ7Prime

    // Match Build.MODEL ("REA-NX9") rather than Build.DEVICE ("HNREA") so untested sibling SKUs
    // (e.g. REA-AN00) are not included prematurely (consistent with ZslDisablerQuirk).
    private val isHonor90: Boolean
        get() = isDeviceFrom("honor") && "REA-NX9".equals(Build.MODEL, ignoreCase = true)

    // Redmi Note 12 4G non-NFC SKUs (e.g. 23028RA60L) use the "tapas" device name.
    private val isRedmiNote12: Boolean
        get() = (isDeviceFrom("xiaomi") || isDeviceFrom("redmi")) && isDevice("tapas")

    // Redmi Note 13 4G non-NFC SKUs (e.g. 23129RA5FL) use the "sapphire" device name.
    private val isRedmiNote13: Boolean
        get() = (isDeviceFrom("xiaomi") || isDeviceFrom("redmi")) && isDevice("sapphire")

    // The "a05s" device name is also used by the Galaxy F14 series with a different chipset, so
    // the model name is checked as well.
    private val isSamsungA05s: Boolean
        get() =
            isDeviceFrom("samsung") &&
                isDevice("a05s") &&
                Build.MODEL.uppercase(Locale.US).contains("SM-A057")

    private val isSamsungJ6: Boolean
        get() = isDeviceFrom("samsung") && isDevice("j6lte")

    private val isSamsungJ7Neo: Boolean
        get() = isDeviceFrom("samsung") && isDevice("j7velte")

    private val isSamsungJ7Prime: Boolean
        get() = isDeviceFrom("samsung") && isDevice("on7xelte")

    private fun isDevice(device: String): Boolean = device.equals(Build.DEVICE, ignoreCase = true)

    private fun isDeviceFrom(vendor: String): Boolean =
        vendor.equals(Build.BRAND, ignoreCase = true) ||
            vendor.equals(Build.MANUFACTURER, ignoreCase = true)
}
