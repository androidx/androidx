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

package androidx.test.backup

import android.util.Log

/**
 * Saves the code coverage data of the process, if an Android Gradle Plugin test suite collects the
 * coverage of the app. A failure is only logged, since it must not change the result of a test.
 *
 * @param findTracker returns the class through which the process calls the coverage agent. The
 *   agent adds it to the boot class path of the process, and this library has no dependency on it.
 */
// The class isn't part of the platform, so there is no API level to check.
@Suppress("BanUncheckedReflection")
internal fun saveCoverageData(
    findTracker: () -> Class<*> = {
        Class.forName("com.android.tools.coverage.CoverageTracker", false, null)
    }
) {
    try {
        findTracker().getMethod("dumpCoverageData").invoke(null)
    } catch (_: ClassNotFoundException) {
        // The process has no coverage agent.
    } catch (e: Throwable) {
        Log.w("BackupRestoreTestRunner", "Failed to save the code coverage.", e)
    }
}
