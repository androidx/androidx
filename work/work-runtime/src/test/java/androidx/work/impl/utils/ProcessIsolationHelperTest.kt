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

package androidx.work.impl.utils

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.os.Process
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.work.Logger
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowApplication
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [24, Config.TARGET_SDK])
class ProcessIsolationHelperTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        ProcessIsolationHelper.resetCachedDatabaseNameForTesting()
        ShadowLog.clear()
    }

    @After
    fun tearDown() {
        ProcessIsolationHelper.resetCachedDatabaseNameForTesting()
        ShadowLog.clear()
    }

    private fun contextWithPackageName(
        packageName: String,
        appInfoProcessName: String? = packageName,
    ): Context =
        object : ContextWrapper(context) {
            override fun getPackageName(): String = packageName

            override fun getApplicationInfo(): ApplicationInfo =
                ApplicationInfo(super.getApplicationInfo()).apply {
                    this.packageName = packageName
                    this.processName = appInfoProcessName
                }

            override fun getApplicationContext(): Context = this
        }

    @Test
    fun computeSuffix_colonPrefixedProcessWithPackage_extractsSuffix() {
        assertThat(
                ProcessIsolationHelper.computeSuffix("com.example.app", "com.example.app:remote")
            )
            .isEqualTo("remote")
        assertThat(
                ProcessIsolationHelper.computeDatabaseName(
                    "com.example.app",
                    "com.example.app:remote",
                )
            )
            .isEqualTo("androidx.work_remote.workdb")
    }

    @Test
    fun computeSuffix_shorthandColonPrefixedProcess_matchesFullColonProcessName() {
        assertThat(ProcessIsolationHelper.computeSuffix("com.example.app", ":remote"))
            .isEqualTo(
                ProcessIsolationHelper.computeSuffix("com.example.app", "com.example.app:remote")
            )
        assertThat(ProcessIsolationHelper.computeDatabaseName("com.example.app", ":remote"))
            .isEqualTo("androidx.work_remote.workdb")
        // Verify that lossy shorthand colon processes hash the normalized full process name
        // identically to the explicit `packageName:suffix` form.
        assertThat(ProcessIsolationHelper.computeSuffix("com.example.app", ":worker.1"))
            .isEqualTo(
                ProcessIsolationHelper.computeSuffix("com.example.app", "com.example.app:worker.1")
            )
    }

    @Test
    fun computeDatabaseName_matchesGoldenOnDiskFilenames() {
        // Pins the persistent on-disk database filename format (including JLS `String.hashCode()`
        // hex suffix and `-` hash delimiter) so future refactors cannot silently orphan existing
        // databases.
        assertThat(ProcessIsolationHelper.computeDatabaseName("com.example.app", ":remote"))
            .isEqualTo("androidx.work_remote.workdb")
        assertThat(ProcessIsolationHelper.computeDatabaseName("com.example.app", "com.example.app"))
            .isEqualTo("androidx.work_com_example_app-2adaaeb0.workdb")
        assertThat(
                ProcessIsolationHelper.computeDatabaseName(
                    "com.example.app",
                    "com.example.app.remote",
                )
            )
            .isEqualTo("androidx.work_com_example_app_remote-8cde0944.workdb")
        assertThat(ProcessIsolationHelper.computeDatabaseName("com.example.app", ":worker.1"))
            .isEqualTo("androidx.work_worker_1-e1636f4b.workdb")
        assertThat(
                ProcessIsolationHelper.computeDatabaseName(
                    "com.example.app",
                    "com.custom.bg.engine",
                )
            )
            .isEqualTo("androidx.work_com_custom_bg_engine-2a25a69b.workdb")
    }

    @Test
    fun computeDatabaseName_distinctProcessesAndContrivedHashLookalikes_doNotCollide() {
        val pkg = "com.example.app"

        // 1. Private colon process vs. dot-prefixed global process with same suffix
        val privateRemote =
            ProcessIsolationHelper.computeDatabaseName(pkg, "com.example.app:remote")
        val dotGlobalRemote =
            ProcessIsolationHelper.computeDatabaseName(pkg, "com.example.app.remote")
        val customGlobalEngine =
            ProcessIsolationHelper.computeDatabaseName(pkg, "com.custom.bg.engine")
        assertThat(setOf(privateRemote, dotGlobalRemote, customGlobalEngine)).hasSize(3)

        // 2. Main process vs. secondary processes with package-like names
        val mainProcessDb = ProcessIsolationHelper.computeDatabaseName(pkg, "com.example.app")
        val privateUnderscorePkgDb =
            ProcessIsolationHelper.computeDatabaseName(pkg, ":com_example_app")
        val privateDottedPkgDb = ProcessIsolationHelper.computeDatabaseName(pkg, ":com.example.app")
        val globalDottedPkgDb =
            ProcessIsolationHelper.computeDatabaseName(pkg, "com.example.app.com_example_app")
        assertThat(
                setOf(
                    mainProcessDb,
                    privateUnderscorePkgDb,
                    privateDottedPkgDb,
                    globalDottedPkgDb,
                )
            )
            .hasSize(4)

        // 3. Punctuation replacement / leading-trailing underscore variations
        val workerUnderscore = ProcessIsolationHelper.computeDatabaseName(pkg, ":worker_1")
        val workerDot = ProcessIsolationHelper.computeDatabaseName(pkg, ":worker.1")
        val workerDash = ProcessIsolationHelper.computeDatabaseName(pkg, ":worker-1")
        val workerTrimmed = ProcessIsolationHelper.computeDatabaseName(pkg, ":_worker_1_")
        assertThat(workerUnderscore).isEqualTo("androidx.work_worker_1.workdb")
        assertThat(setOf(workerUnderscore, workerDot, workerDash, workerTrimmed)).hasSize(4)

        // 4. Lossless `[A-Za-z0-9_]+` namespace vs. `-<8hex>` hashed/degenerate namespace:
        // Contrived private names embedding another process's `<base>_<hash>` or `p_<hash>` never
        // collide because `-` is outside the lossless alphabet.
        val contrivedWorkerWithUnderscoreHash =
            ProcessIsolationHelper.computeDatabaseName(pkg, ":worker_1_e1636f4b")
        val contrivedWorkerWithDashHash =
            ProcessIsolationHelper.computeDatabaseName(pkg, ":worker_1-e1636f4b")
        val contrivedMainWithUnderscoreHash =
            ProcessIsolationHelper.computeDatabaseName(pkg, ":com_example_app_2adaaeb0")
        val contrivedDegenerateLookalike =
            ProcessIsolationHelper.computeDatabaseName(pkg, ":p_cb9fa4b5")
        val degenerateUnderscores = ProcessIsolationHelper.computeDatabaseName(pkg, ":___")
        assertThat(setOf(workerDot, contrivedWorkerWithUnderscoreHash, contrivedWorkerWithDashHash))
            .hasSize(3)
        assertThat(contrivedMainWithUnderscoreHash).isNotEqualTo(mainProcessDb)
        assertThat(degenerateUnderscores).isEqualTo("androidx.work_p-cb9fa4b5.workdb")
        assertThat(contrivedDegenerateLookalike).isNotEqualTo(degenerateUnderscores)
    }

    @Test
    fun computeSuffix_blankProcessNames_throwIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            ProcessIsolationHelper.computeSuffix("com.example.app", "")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProcessIsolationHelper.computeSuffix("com.example.app", "   ")
        }
    }

    @Test
    fun computeSuffix_degenerateProcessNames_resolveSymmetricallyToPrefixedHash() {
        val pkg = "com.example.app"
        val pkgContext = contextWithPackageName(pkg)

        // Explicit and active resolution behave identically on degenerate non-blank inputs so
        // cross-process enumeration/cleanup/migration never crashes on a name the owning process
        // resolved cleanly.
        val explicitNonAscii = ProcessIsolationHelper.computeSuffix(pkg, "com.example.app:日本")
        val activeNonAscii =
            ProcessIsolationHelper.resolveActiveProcessSuffix(pkgContext) { "com.example.app:日本" }
        val explicitUnderscores = ProcessIsolationHelper.computeSuffix(pkg, "com.example.app:___")
        val explicitDots = ProcessIsolationHelper.computeSuffix(pkg, "...")
        val explicitColonOnly = ProcessIsolationHelper.computeSuffix(pkg, ":")

        assertThat(explicitNonAscii).isEqualTo(activeNonAscii)
        assertThat(explicitNonAscii).matches("p-[0-9a-f]{8}")
        assertThat(explicitUnderscores).isEqualTo("p-cb9fa4b5")
        assertThat(explicitDots).matches("p-[0-9a-f]{8}")
        assertThat(explicitColonOnly).matches("p-[0-9a-f]{8}")
        assertThat(
                setOf(
                    explicitNonAscii,
                    explicitUnderscores,
                    explicitDots,
                    explicitColonOnly,
                    ProcessIsolationHelper.computeSuffix(pkg, "com.example.app:p"),
                    ProcessIsolationHelper.computeSuffix(pkg, "com.example.app:default"),
                )
            )
            .hasSize(6)
    }

    @Test
    fun computeSuffix_longProcessName_isBoundedAndDisambiguated() {
        val pkg = "com.example.app"
        val longPrefix = "a".repeat(250)
        val suffix1 = ProcessIsolationHelper.computeSuffix(pkg, "com.example.app:${longPrefix}_1")
        val suffix2 = ProcessIsolationHelper.computeSuffix(pkg, "com.example.app:${longPrefix}_2")

        assertThat(suffix1.length).isEqualTo(ProcessIsolationHelper.MAX_PROCESS_SUFFIX_LENGTH)
        assertThat(suffix2.length).isEqualTo(ProcessIsolationHelper.MAX_PROCESS_SUFFIX_LENGTH)
        assertThat(suffix1).isNotEqualTo(suffix2)

        // Verify that an underscore at the truncation boundary (index 118) is trimmed before `-`
        // (`118 + 9 = 127` chars).
        val boundaryUnderscoreSuffix =
            ProcessIsolationHelper.computeSuffix(
                pkg,
                "com.example.app:${"a".repeat(118)}_${"b".repeat(50)}",
            )
        assertThat(boundaryUnderscoreSuffix.length)
            .isEqualTo(ProcessIsolationHelper.MAX_PROCESS_SUFFIX_LENGTH - 1)
        assertThat(boundaryUnderscoreSuffix).doesNotContain("_-")

        val dbName =
            ProcessIsolationHelper.computeDatabaseName(pkg, "com.example.app:${longPrefix}_1")
        // Ensure full filename including `-journal` sidecar fits well within 255-byte NAME_MAX.
        assertThat("$dbName-journal".length).isLessThan(255)
    }

    @Test
    fun resolveActiveProcessSuffix_exercisesFallbackChainAndLogsWarning() {
        val logTag = Logger.tagWithPrefix("ProcessIsolationHlpr")
        val pkgContext =
            contextWithPackageName(
                packageName = "com.example.app",
                appInfoProcessName = "com.example.app:from_app_info",
            )

        // 1. Active process name provider returns a non-blank name (no warning logged)
        ShadowLog.clear()
        assertThat(
                ProcessIsolationHelper.resolveActiveProcessSuffix(pkgContext) {
                    "com.example.app:from_active"
                }
            )
            .isEqualTo("from_active")
        assertThat(ShadowLog.getLogsForTag(logTag).filter { it.type == Log.WARN }).isEmpty()

        // 2. Active process name provider returns null -> logs warning and falls back to
        // applicationInfo.processName
        ShadowLog.clear()
        assertThat(ProcessIsolationHelper.resolveActiveProcessSuffix(pkgContext) { null })
            .isEqualTo("from_app_info")
        assertThat(ShadowLog.getLogsForTag(logTag).any { it.type == Log.WARN }).isTrue()

        // 2b. Active process name provider returns a blank name -> treated like null
        ShadowLog.clear()
        assertThat(ProcessIsolationHelper.resolveActiveProcessSuffix(pkgContext) { "   " })
            .isEqualTo("from_app_info")
        assertThat(ShadowLog.getLogsForTag(logTag).any { it.type == Log.WARN }).isTrue()

        // 3. Both active process name and applicationInfo.processName are null/blank -> falls back
        // to packageName
        val noAppInfoProcessContext =
            contextWithPackageName(packageName = "com.example.app", appInfoProcessName = null)
        assertThat(
                ProcessIsolationHelper.resolveActiveProcessSuffix(noAppInfoProcessContext) { null }
            )
            .isEqualTo(ProcessIsolationHelper.computeSuffix("com.example.app", "com.example.app"))

        val blankAppInfoProcessContext =
            contextWithPackageName(packageName = "com.example.app", appInfoProcessName = "   ")
        assertThat(
                ProcessIsolationHelper.resolveActiveProcessSuffix(blankAppInfoProcessContext) {
                    null
                }
            )
            .isEqualTo(ProcessIsolationHelper.computeSuffix("com.example.app", "com.example.app"))

        // 3c. A Context whose getApplicationInfo() returns null falls back cleanly to packageName
        val nullAppInfoContext =
            object : ContextWrapper(context) {
                override fun getPackageName(): String = "com.example.app"

                override fun getApplicationInfo(): ApplicationInfo? = null
            }
        assertThat(ProcessIsolationHelper.resolveActiveProcessSuffix(nullAppInfoContext) { null })
            .isEqualTo(ProcessIsolationHelper.computeSuffix("com.example.app", "com.example.app"))

        // 4. All sources are empty/blank/null -> falls back to `p-00000000`, disjoint from
        // ":default" and ":p"
        val emptyContext = contextWithPackageName(packageName = "   ", appInfoProcessName = null)
        val emptyFallbackSuffix =
            ProcessIsolationHelper.resolveActiveProcessSuffix(emptyContext) { null }
        assertThat(emptyFallbackSuffix).isEqualTo("p-00000000")
        assertThat(emptyFallbackSuffix)
            .isNotEqualTo(ProcessIsolationHelper.computeSuffix("com.example.app", ":default"))

        // 5. Empty/blank packageName with a shorthand colon-prefixed process name resolves cleanly
        assertThat(ProcessIsolationHelper.computeSuffix("   ", ":remote")).isEqualTo("remote")
        assertThat(ProcessIsolationHelper.computeSuffix("   ", ":worker.1"))
            .isEqualTo(ProcessIsolationHelper.computeSuffix("", ":worker.1"))
    }

    @Test
    fun getDatabaseNameForProcess_cachesResolvedDatabaseNameIncludingFallback() {
        val originalProcessName = getProcessName(context)
        try {
            // 1. Active process name is resolved and cached as the final database filename.
            ShadowApplication.setProcessName("${context.packageName}:first")
            assertThat(ProcessIsolationHelper.getDatabaseNameForProcess(context))
                .isEqualTo("androidx.work_first.workdb")

            // 2. Subsequent calls return the cached database name even if the underlying process
            // name changes in tests.
            ShadowApplication.setProcessName("${context.packageName}:second")
            assertThat(ProcessIsolationHelper.getDatabaseNameForProcess(context))
                .isEqualTo("androidx.work_first.workdb")

            // 3. Resetting the cache allows resolving an updated process name.
            ProcessIsolationHelper.resetCachedDatabaseNameForTesting()
            assertThat(ProcessIsolationHelper.getDatabaseNameForProcess(context))
                .isEqualTo("androidx.work_second.workdb")

            // 4. Fallback resolution is also pinned so a process never switches database names
            // mid-lifetime if an early lookup returned blank/null.
            ProcessIsolationHelper.resetCachedDatabaseNameForTesting()
            ShadowApplication.setProcessName("   ")
            val expectedFallback =
                ProcessIsolationHelper.computeDatabaseName(context.packageName, context.packageName)
            assertThat(ProcessIsolationHelper.getDatabaseNameForProcess(context))
                .isEqualTo(expectedFallback)
            ShadowApplication.setProcessName("${context.packageName}:late_resolved")
            assertThat(ProcessIsolationHelper.getDatabaseNameForProcess(context))
                .isEqualTo(expectedFallback)
        } finally {
            if (originalProcessName != null) {
                ShadowApplication.setProcessName(originalProcessName)
            }
            ProcessIsolationHelper.resetCachedDatabaseNameForTesting()
        }
    }

    @Test
    @Config(sdk = [24])
    fun getDatabaseNameForProcess_preApi28ActivityManagerFallback_cachesResolvedDatabaseName() {
        val originalProcessName = getProcessName(context)
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        try {
            ShadowApplication.setProcessName(null)
            shadowOf(activityManager)
                .setProcesses(
                    listOf(
                        RunningAppProcessInfo(
                            "${context.packageName}:am_fallback",
                            Process.myPid(),
                            arrayOf(context.packageName),
                        )
                    )
                )

            assertThat(ProcessIsolationHelper.getDatabaseNameForProcess(context))
                .isEqualTo("androidx.work_am_fallback.workdb")
            shadowOf(activityManager).setProcesses(emptyList())
            assertThat(ProcessIsolationHelper.getDatabaseNameForProcess(context))
                .isEqualTo("androidx.work_am_fallback.workdb")
        } finally {
            shadowOf(activityManager).setProcesses(emptyList())
            if (originalProcessName != null) {
                ShadowApplication.setProcessName(originalProcessName)
            }
            ProcessIsolationHelper.resetCachedDatabaseNameForTesting()
        }
    }
}
