/*
 * Copyright (C) 2026 The Android Open Source Project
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

package androidx.test.backup.host

/**
 * Controls how [BackupRestoreController.runBackupRestoreFlow] resets the app before restoring.
 *
 * This class is non-exhaustive so future reset modes can be added in a binary-compatible manner.
 * Use an explicit `else` branch in `when` expressions on this type.
 */
public class AppResetMode private constructor(private val name: String) {

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AppResetMode) return false
        return name == other.name
    }

    override fun hashCode(): Int = name.hashCode()

    override fun toString(): String = name

    public companion object {
        /**
         * Clears application sandbox data via [BackupRestoreController.clearAppData].
         *
         * This also removes the restore credentials of the application. On API level 34 and lower,
         * Google Play services keeps them instead if the application was restored a few seconds
         * earlier, for example by the previous test. [REINSTALL] always removes them.
         */
        @JvmField public val CLEAR_DATA: AppResetMode = AppResetMode("CLEAR_DATA")

        /**
         * Uninstalls and reinstalls the target application via
         * [BackupRestoreController.reinstallApp].
         *
         * This always removes the restore credentials of the application. It installs with
         * [BackupRestoreController.DEFAULT_INSTALL_OPTIONS], from the APK files that the test
         * runner provides, such as an Android Gradle Plugin backup test suite.
         *
         * Can't be used with [BackupTransportMode.LOCAL], because Android can restore a local
         * backup as soon as the app is installed again.
         */
        @JvmField public val REINSTALL: AppResetMode = AppResetMode("REINSTALL")
    }
}
