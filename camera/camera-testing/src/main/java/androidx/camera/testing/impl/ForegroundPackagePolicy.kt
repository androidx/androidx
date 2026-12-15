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

package androidx.camera.testing.impl

import android.util.Log

/** Shared lab-environment and package-safety policy for foreground test utilities. */
internal object ForegroundPackagePolicy {
    private const val MH_TAG = "MH"
    private val SAFE_PACKAGE_NAME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$")

    val SYSTEM_ALLOWED_FOREGROUND_PACKAGES: Set<String> =
        setOf(
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
        )

    val NEVER_FORCE_STOP_PACKAGES: Set<String> =
        setOf("com.google.android.gms", "com.google.android.gsf", "com.android.vending")

    fun isLabEnvironment(): Boolean = Log.isLoggable(MH_TAG, Log.DEBUG)

    fun isSafePackageName(packageName: String): Boolean =
        SAFE_PACKAGE_NAME_REGEX.matches(packageName)
}
