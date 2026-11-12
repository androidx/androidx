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

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.work.Logger

private val TAG = Logger.tagWithPrefix("ProcessIsolationHlpr")

/**
 * Resolves per-process [androidx.work.impl.WorkDatabase] file names and process suffixes when
 * multiprocess isolation (`Configuration.isProcessIsolationEnabled`) is enabled.
 *
 * The resolved database filename is derived solely from the active OS process name and ignores
 * `Configuration.defaultProcessName`, so every process (including the main package process or any
 * configured default process) opens its own process-specific database file.
 *
 * Known limitations / follow-ups (b/571493699) — this helper only changes the database filename:
 * - No data is migrated yet between the legacy `androidx.work.workdb` and per-process databases
 *   (b/571495222, b/571495122), so the main/default process opens a fresh per-process database and
 *   loses access to existing enqueued work upon enabling isolation.
 * - Legacy OS `JobScheduler` jobs and `AlarmManager` alarms from `androidx.work.workdb` remain
 *   registered in the UID until migration/cleanup lands (b/571495222).
 * - Per-process database files are not yet reclaimed when isolation is later disabled or a process
 *   is renamed (b/571495122).
 * - OS callbacks (`SystemJobService`, `SystemAlarmService`, `RescheduleReceiver`, and constraint
 *   proxies) run in their manifest-declared process (typically the main process) rather than the
 *   process that enqueued the work, so work scheduled from a secondary process misses its
 *   `WorkSpec` in the callback host's database until per-process manifest component discovery and
 *   scheduler routing (b/571493619, b/571493659) and cross-process reschedule routing (b/571494593,
 *   b/571493955) land.
 * - `JobScheduler` job IDs and `PendingIntent` request codes allocated by
 *   `androidx.work.impl.utils.IdGenerator` are persisted per database but scoped per UID by the OS
 *   (and with an empty `defaultProcessName`, `ForceStopRunnable` runs in every process and
 *   reconciles UID-scoped `JobScheduler` jobs against that process's own database), so job IDs must
 *   be partitioned across processes (b/571493815) and job reconciliation scoped by component
 *   (b/571494981) before isolation becomes reachable by apps.
 * - Deferred per-process `WorkManagerImpl` initialization (b/571494642) and isolation-aware
 *   `GreedyScheduler` (b/571494569), `ForceStopRunnable` (b/571495145), and
 *   `UnfinishedWorkListener` (b/571493955) are handled separately outside this filename-only helper
 *   and must all be in place before exposing the flag.
 * - If active process name resolution fails (returns `null` or blank), `resolveActiveProcessSuffix`
 *   currently logs a warning and pins the fallback `applicationInfo.processName` / `packageName`
 *   database name, which would cause a secondary process to share the main/default process's
 *   database; fail initialization via `initializationExceptionHandler` instead of falling back
 *   before exposing the flag (b/571494642).
 */
internal object ProcessIsolationHelper {
    private val UNSAFE_FILENAME_CHARS = Regex("[^a-zA-Z0-9_]")
    // Delimiter outside `[a-zA-Z0-9_]` so hashed/degenerate suffixes (`<base>-<8hex>`, `p-<8hex>`)
    // are strictly disjoint from lossless private process suffixes (`[a-zA-Z0-9_]+`).
    private const val HASH_DELIMITER = '-'
    // Base used when a process name sanitizes to an empty identifier; `HASH_DELIMITER` + 8-hex hash
    // is always appended (`p-<8hex>`), so distinct degenerate inputs never collide with each other
    // or with any lossless private process name (such as `:p`, `:default`, or `:p_<hex>`).
    private const val DEGENERATE_PROCESS_SUFFIX_BASE = "p"
    // Bounds `androidx.work_<processSuffix>.workdb-journal` (29 bytes overhead) well below the
    // 255-byte Linux/Android filesystem filename limit (NAME_MAX).
    @VisibleForTesting internal const val MAX_PROCESS_SUFFIX_LENGTH = 128
    private const val HASH_SUFFIX_LENGTH = 9 // '-' + 8 hex characters

    @Volatile private var cachedActiveDatabaseName: String? = null

    /**
     * Returns the isolated [androidx.work.impl.WorkDatabase] file name
     * (`androidx.work_<processSuffix>.workdb`) for the active OS process, caching and pinning the
     * resolved filename for the lifetime of the process.
     *
     * The returned filename ignores `Configuration.defaultProcessName` and maps every process
     * (including the main package process or any configured default process) to a process-specific
     * database filename.
     */
    @JvmSynthetic
    internal fun getDatabaseNameForProcess(context: Context): String {
        cachedActiveDatabaseName?.let {
            return it
        }
        // On API < 28, if ActivityThread reflection fails, getRunningAppProcesses() performs a
        // one-time Binder IPC under this lock on the caller thread (typically main during
        // WorkManagerInitializer); deferred off-main initialization is tracked in b/571494642.
        return synchronized(this) {
            cachedActiveDatabaseName
                ?: formatDatabaseName(resolveActiveProcessSuffix(context)).also {
                    cachedActiveDatabaseName = it
                }
        }
    }

    /**
     * Returns the isolated [androidx.work.impl.WorkDatabase] file name
     * (`androidx.work_<processSuffix>.workdb`) for [processName] in [packageName].
     *
     * @throws IllegalArgumentException if [processName] is blank.
     */
    @JvmSynthetic
    internal fun computeDatabaseName(packageName: String, processName: String): String =
        formatDatabaseName(computeSuffix(packageName, processName))

    /**
     * Sanitizes [processName] within [packageName] into a filesystem-safe `<processSuffix>`
     * identifier with best-effort 32-bit hash disambiguation:
     * - Shorthand leading colons (`":remote"`) are normalized to `"$packageName:remote"` so
     *   `":remote"` and `"com.example.app:remote"` resolve identically (`"remote"`).
     * - Colon-separated private processes with lossless alphanumeric/underscore names (e.g.,
     *   `"com.example.app:remote"`) resolve directly to their suffix (`"remote"`). Case is
     *   preserved verbatim (so `:Remote` and `:remote` produce distinct filenames), assuming
     *   Android's case-sensitive app-private storage.
     * - Non-private processes (including the main package process `"com.example.app"`, dot-prefixed
     *   global processes `"com.example.app.background"`, and custom global processes
     *   `"com.custom.bg.engine"`), as well as process names that undergo lossy character
     *   replacement, trimming, or length truncation, append `"-<8hex>"` (32-bit `String.hashCode()`
     *   of the normalized process name). Hashed suffixes are strictly disjoint from lossless
     *   `[a-zA-Z0-9_]+` suffixes, while disambiguation among lossy or truncated (>128-character)
     *   names sharing the same 119-character base is best-effort rather than cryptographic.
     * - Process names whose suffix contains no valid identifier characters resolve to `"p-<8hex>"`.
     *
     * @throws IllegalArgumentException if [processName] is blank.
     */
    @JvmSynthetic
    internal fun computeSuffix(packageName: String, processName: String): String {
        require(processName.isNotBlank()) { "Process name must not be blank." }
        val cleanPackageName = packageName.takeIf { it.isNotBlank() }.orEmpty()
        val normalizedProcessName =
            if (processName.startsWith(":") && cleanPackageName.isNotEmpty()) {
                "$cleanPackageName$processName"
            } else {
                processName
            }
        val privateProcessPrefix = "$cleanPackageName:"
        val isPrivateColonProcess = normalizedProcessName.startsWith(privateProcessPrefix)
        val rawSuffix = normalizedProcessName.removePrefix(privateProcessPrefix)
        val sanitized = rawSuffix.replace(UNSAFE_FILENAME_CHARS, "_").trim('_')
        if (sanitized.isEmpty()) {
            return "${DEGENERATE_PROCESS_SUFFIX_BASE}${HASH_DELIMITER}${hashSuffix(normalizedProcessName)}"
        }
        val needsDisambiguation =
            !isPrivateColonProcess ||
                sanitized != rawSuffix ||
                sanitized.length > MAX_PROCESS_SUFFIX_LENGTH
        if (!needsDisambiguation) {
            return sanitized
        }
        val maxBaseLength = MAX_PROCESS_SUFFIX_LENGTH - HASH_SUFFIX_LENGTH
        val base = sanitized.take(maxBaseLength).trimEnd('_')
        return "${base}${HASH_DELIMITER}${hashSuffix(normalizedProcessName)}"
    }

    @VisibleForTesting
    @JvmSynthetic
    internal fun resolveActiveProcessSuffix(
        context: Context,
        activeProcessNameProvider: (Context) -> String? = ::getProcessName,
    ): String {
        val packageName = context.packageName?.takeIf { it.isNotBlank() }.orEmpty()
        val activeProcessName = activeProcessNameProvider(context)?.takeIf { it.isNotBlank() }
        if (activeProcessName != null) {
            return computeSuffix(packageName, activeProcessName)
        }
        val fallbackProcessName =
            context.applicationInfo?.processName?.takeIf { it.isNotBlank() } ?: packageName
        Logger.get()
            .warning(
                TAG,
                "Failed to resolve active process name; falling back to '$fallbackProcessName' " +
                    "for isolated WorkDatabase naming, which may share the default process " +
                    "database if called from a secondary process.",
            )
        if (fallbackProcessName.isEmpty()) {
            return "${DEGENERATE_PROCESS_SUFFIX_BASE}${HASH_DELIMITER}${hashSuffix("")}"
        }
        return computeSuffix(packageName, fallbackProcessName)
    }

    @VisibleForTesting
    @JvmSynthetic
    internal fun resetCachedDatabaseNameForTesting() {
        cachedActiveDatabaseName = null
    }

    private fun formatDatabaseName(processSuffix: String): String =
        "androidx.work_$processSuffix.workdb"

    // String.hashCode() is JLS-specified and stable across ART versions and app updates.
    private fun hashSuffix(normalizedProcessName: String): String =
        normalizedProcessName.hashCode().toUInt().toString(16).padStart(8, '0')
}
