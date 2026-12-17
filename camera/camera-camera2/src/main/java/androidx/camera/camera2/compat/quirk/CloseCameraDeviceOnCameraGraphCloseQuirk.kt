/*
 * Copyright 2023 The Android Open Source Project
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
import android.util.Range
import androidx.camera.camera2.compat.quirk.Device.isSamsungDevice
import androidx.camera.camera2.compat.quirk.Device.isSonyDevice
import androidx.camera.camera2.compat.quirk.Device.isXiaomiDevice
import androidx.camera.core.impl.Quirk
import java.util.Locale

/**
 * Quirk needed on devices where not closing the camera device can lead to undesirable behaviors,
 * such as switching to a new session without closing the camera device may cause native camera HAL
 * crashes, or the app getting "frozen" while CameraPipe awaits on a 1s cooldown to finally close
 * the camera device.
 *
 * QuirkSummary
 * - Bug Id: 282871038, 369300443, 425588561, 426104225, 369291594, 385881561, 538140458, 582678736,
 *   587302543, 589649866
 * - Description: Instructs CameraPipe to close the camera device before creating a new capture
 *   session to avoid undesirable behaviors
 *
 * TODO(b/270421716): enable CameraXQuirksClassDetector lint check when kotlin is supported.
 */
@SuppressLint("CameraXQuirksClassDetector")
public class CloseCameraDeviceOnCameraGraphCloseQuirk : Quirk {

    public fun shouldCloseCameraDevice(isExtensions: Boolean): Boolean =
        if (
            isXiaomiProblematicDevice ||
                (isSamsungProblematicDevice && !isSamsungUnconditionalDevice)
        ) {
            // Xiaomi 14 / 14 Ultra and non-unconditional Samsung API 31+ devices need the
            // quirk only when Extensions is enabled.
            isExtensions
        } else {
            true
        }

    public companion object {
        @JvmStatic
        public fun isEnabled(): Boolean {
            if (isSamsungUnconditionalDevice) {
                // On Exynos7570, Exynos7870, Snapdragon 845 Galaxy S9, and Snapdragon Galaxy
                // S22-S24 platforms, recreating a capture session without closing the camera
                // device can trigger native HAL crashes or pipeline stalls. Closing the camera
                // device resolves this issue.
                return true
            } else if (
                Build.VERSION.SDK_INT in Build.VERSION_CODES.R..Build.VERSION_CODES.TIRAMISU &&
                    (Device.isOppoDevice() || Device.isOnePlusDevice() || Device.isRealmeDevice())
            ) {
                // On Oppo-family devices from Android 11 to Android 13, a process called
                // OplusHansManager actively "freezes" app processes, which means we cannot delay
                // closing the camera device for any amount of time.
                return true
            } else if (isOppoA5Api28Device) {
                // On OPPO A5 2020 (CPH1931 / OP4B79L1) API 28, same-process preemption can
                // silently disconnect a cached CameraDevice without delivering onDisconnected().
                // Closing on CameraGraph close avoids reusing a dead ActiveCamera within
                // CameraPipe's 1s cooldown when returning to the Activity (b/589649866).
                return true
            } else if (Device.isVivoDevice()) {
                // On Vivo devices, buggy custom modifications were added during CameraDevice.close
                // such that it may trigger NPE if the camera device is closed too late.
                return true
            } else if (isXiaomiProblematicDevice) {
                // When Extensions is enabled, switching modes might cause the black screen issue.
                // Applying this quirk when Extensions is enabled will fix it.
                return true
            } else if (isSamsungProblematicDevice) {
                // When Extensions is enabled, recreating a capture session without closing the
                // camera device can stall image capture (b/426104225, b/582678736).
                return true
            } else if (isSonyProblematicDevice) {
                return true
            }
            return false
        }

        private val isSamsungUnconditionalDevice: Boolean
            get() =
                isSamsungExynos7570Device ||
                    isSamsungExynos7870Device ||
                    isSamsungGalaxyS9SnapdragonDevice ||
                    isSamsungS22ToS24SnapdragonDevice

        private val isSamsungExynos7570Device: Boolean
            get() =
                isSamsungDevice() &&
                    (Build.HARDWARE.contains("7570", ignoreCase = true) ||
                        Build.BOARD.contains("7570", ignoreCase = true))

        private val isSamsungExynos7870Device: Boolean
            get() =
                isSamsungDevice() &&
                    (Build.HARDWARE.contains("7870", ignoreCase = true) ||
                        Build.BOARD.contains("7870", ignoreCase = true))

        private val isSamsungGalaxyS9SnapdragonDevice: Boolean
            get() =
                isSamsungDevice() &&
                    (listOf("starqlte", "star2qlte").any {
                        Build.DEVICE.startsWith(it, ignoreCase = true)
                    } ||
                        listOf(
                                "sm-g960u",
                                "sm-g9600",
                                "sm-g960w",
                                "sm-g965u",
                                "sm-g9650",
                                "sm-g965w",
                            )
                            .any { Build.MODEL.startsWith(it, ignoreCase = true) })

        // Samsung Galaxy S22, S23, and S24 Snapdragon series on Android 16+ (b/538140458).
        private val isSamsungS22ToS24SnapdragonDevice: Boolean
            get() =
                isSamsungDevice() &&
                    Build.VERSION.SDK_INT >= 36 &&
                    Build.HARDWARE.equals("qcom", ignoreCase = true) &&
                    listOf(
                            "sm-s901",
                            "sm-s906",
                            "sm-s908",
                            "sm-s911",
                            "sm-s916",
                            "sm-s918",
                            "sm-s921",
                            "sm-s926",
                            "sm-s928",
                        )
                        .any { Build.MODEL.startsWith(it, ignoreCase = true) }

        // OPPO A5 2020 on API 28 (b/589649866).
        private val isOppoA5Api28Device: Boolean
            get() =
                Device.isOppoDevice() &&
                    Build.VERSION.SDK_INT == Build.VERSION_CODES.P &&
                    ("CPH1931".equals(Build.MODEL, ignoreCase = true) ||
                        "OP4B79L1".equals(Build.DEVICE, ignoreCase = true))

        // Xiaomi 14 Ultra and Xiaomi 14 to apply the quirk when Extensions is enabled.
        private val isXiaomiProblematicDevice: Boolean
            get() =
                isXiaomiDevice() && arrayOf("aurora", "houji").contains(Build.DEVICE.lowercase())

        private val isSonyProblematicDevice: Boolean
            get() =
                isSonyDevice() &&
                    listOf(
                            "XQ-DQ", // Sony Xperia 1 V (XQ-DQ72, XQ-DQ54 etc.), ref: b/445897456
                            "SO", // Sony Xperia 1 V (SO-51D, SOG10), ref: b/445897456
                            "A301SO", // Sony Xperia 1 V, ref: b/445897456
                        )
                        .any { Build.DEVICE.startsWith(it, ignoreCase = true) }

        // Exact lowercase Build.DEVICE -> closed verified SDK range [minSdk, maxSdk] for Samsung
        // devices verified via ExtensionsWithoutCloseQuirkProbeTest across rapid bind/unbind,
        // same-lens mode switch, and lifecycle pause/resume flows (b/587302543). Always use a
        // closed upper bound (never Int.MAX_VALUE) so future OS upgrades default safely to closing
        // the camera device until re-verified. Never exempt isSamsungUnconditionalDevice here.
        internal val SAMSUNG_EXTENSIONS_VERIFIED_CLEAN_DEVICE_API_RANGES: Map<String, Range<Int>> =
            mapOf(
                // Samsung Galaxy A54 5G (Exynos s5e8835; BOKEH, HDR, FACE_RETOUCH on API 36).
                "a54x" to Range(36, 36),
                // Samsung Galaxy Z Flip5 (Snapdragon SM8550; BOKEH, FACE_RETOUCH, AUTO on API 36).
                "b5q" to Range(36, 36),
            )

        private val isSamsungExtensionsVerifiedCleanDevice: Boolean
            get() =
                SAMSUNG_EXTENSIONS_VERIFIED_CLEAN_DEVICE_API_RANGES[
                        Build.DEVICE.lowercase(Locale.ROOT)]
                    ?.contains(Build.VERSION.SDK_INT) == true

        // Samsung API 31+ devices to apply the quirk when Extensions is enabled (b/582678736),
        // unless verified clean on the current SDK level (b/587302543).
        private val isSamsungProblematicDevice: Boolean
            get() =
                isSamsungDevice() &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    !isSamsungExtensionsVerifiedCleanDevice
    }
}
