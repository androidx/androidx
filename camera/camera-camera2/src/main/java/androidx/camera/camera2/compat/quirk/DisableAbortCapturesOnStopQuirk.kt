/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.camera.camera2.compat.quirk

import android.annotation.SuppressLint
import android.os.Build
import androidx.camera.core.impl.Quirk

/**
 * Quirk needed on devices where faulty implementations of abortCaptures can lead to undesirable
 * behaviors such as camera HAL crashing.
 *
 * QuirkSummary
 * - Bug Id: 356792947, 431912245, 583056763, 590283340, 585468723, 596208713, 598399693, 599548171
 * - Description: Instructs CameraPipe to not abort captures when stopping.
 * - Device(s): Tecno devices, Samsung Galaxy Note 10+ (d2q), Samsung Galaxy A53 5G (a53x / SM-A536
 *   / SC-53C / SCG15), Samsung Galaxy A54 5G (a54x / SM-A546 / SC-53D / SCG21), Poco X3 Pro
 *   (M2102J20SG), Xiaomi 14T Pro / Redmi K70 Ultra (rothko), Xiaomi 17 Pro Max (popsicle), Realme
 *   C53 (RMX3762), Motorola Moto E13 (moto e13 / sabahl)
 *
 * TODO(b/270421716): enable CameraXQuirksClassDetector lint check when kotlin is supported.
 */
@SuppressLint("CameraXQuirksClassDetector")
public class DisableAbortCapturesOnStopQuirk : Quirk {
    public companion object {
        @JvmStatic
        public fun isEnabled(): Boolean {
            return Device.isTecnoDevice() ||
                isSamsungNote10PlusDevice ||
                isSamsungGalaxyA53Device ||
                isSamsungGalaxyA54Device ||
                isPocoX3ProDevice ||
                isXiaomi14TProDevice ||
                isXiaomi17ProMaxDevice ||
                isRealmeC53Device ||
                isMotorolaMotoE13Device
        }

        private val isSamsungNote10PlusDevice: Boolean
            get() = Device.isSamsungDevice() && "d2q".equals(Build.DEVICE, ignoreCase = true)

        private val isSamsungGalaxyA53Device: Boolean
            get() =
                Device.isSamsungDevice() &&
                    ("a53x".equals(Build.DEVICE, ignoreCase = true) ||
                        Build.MODEL.startsWith("SM-A536", ignoreCase = true) ||
                        isDeviceOrModel("SC-53C") ||
                        isDeviceOrModel("SCG15"))

        private val isSamsungGalaxyA54Device: Boolean
            get() =
                Device.isSamsungDevice() &&
                    ("a54x".equals(Build.DEVICE, ignoreCase = true) ||
                        Build.MODEL.startsWith("SM-A546", ignoreCase = true) ||
                        isDeviceOrModel("SC-53D") ||
                        isDeviceOrModel("SCG21"))

        private val isPocoX3ProDevice: Boolean
            get() = Device.isPocoDevice() && "M2102J20SG".equals(Build.MODEL, ignoreCase = true)

        private val isXiaomi14TProDevice: Boolean
            get() = Device.isXiaomiDevice() && "rothko".equals(Build.DEVICE, ignoreCase = true)

        private val isXiaomi17ProMaxDevice: Boolean
            get() = Device.isXiaomiDevice() && "popsicle".equals(Build.DEVICE, ignoreCase = true)

        private val isRealmeC53Device: Boolean
            get() = Device.isRealmeDevice() && "RMX3762".equals(Build.MODEL, ignoreCase = true)

        private val isMotorolaMotoE13Device: Boolean
            get() =
                Device.isMotorolaDevice() &&
                    ("moto e13".equals(Build.MODEL, ignoreCase = true) ||
                        "sabahl".equals(Build.DEVICE, ignoreCase = true))

        private fun isDeviceOrModel(value: String): Boolean =
            value.equals(Build.DEVICE, ignoreCase = true) ||
                value.equals(Build.MODEL, ignoreCase = true)
    }
}
