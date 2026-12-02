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
 * Returns why Android or Google Play services skipped the restore of [packageName], as the entries
 * of [logcat] report it, or null if they report no fatal skip of the app.
 *
 * Android skips an app when the backup is from a newer version without `android:restoreAnyVersion`,
 * when its signing certificate does not match, when package metadata (`@pm@`) is missing, or when a
 * full-restore manifest targets an app with `android:allowBackup="false"`. Google Play services
 * also skips an app whose backup is empty, that does not allow backups, or that it finds not
 * eligible for restore, such as a Google app. In each case `bmgr` still reports `restoreFinished:
 * 0`, so only logcat tells why the app was skipped.
 *
 * Android skips and eligibility rejections always fail. When [authDataRestored] is true, Google
 * Play services skips for an empty app backup or `android:allowBackup="false"` are tolerated
 * because authentication data (such as a restore credential) was restored into Block Store.
 */
internal fun restoreSkipReason(
    logcat: String,
    packageName: String,
    authDataRestored: Boolean = false,
): String? {
    val escapedPackage = Regex.escape(packageName)

    val downgrade =
        Regex(
                """Package $escapedPackage: Source version (\d+) > installed version (\d+)(?!\s+but restoreAnyVersion)(?:\s|$)""",
                RegexOption.MULTILINE,
            )
            .find(logcat)
    if (downgrade != null) {
        val sourceVersion = downgrade.groupValues[1]
        val installedVersion = downgrade.groupValues[2]
        return "Android skipped the restore of $packageName because the backup is from a newer " +
            "version (source version $sourceVersion > installed version $installedVersion). " +
            "Set android:restoreAnyVersion=\"true\" in the app manifest, or restore onto the " +
            "same or a newer version"
    }

    if (
        Regex("""Signature mismatch restoring $escapedPackage(?:\s|$)""", RegexOption.MULTILINE)
            .containsMatchIn(logcat) ||
            Regex(
                    """Restore manifest signatures do not match installed application for $escapedPackage(?:\s|$)""",
                    RegexOption.MULTILINE,
                )
                .containsMatchIn(logcat)
    ) {
        return "Android skipped the restore of $packageName because the signing certificate of " +
            "the installed app doesn't match the backup"
    }

    if (
        Regex(
                """Missing signature on backed-up package $escapedPackage(?:\s|$)""",
                RegexOption.MULTILINE,
            )
            .containsMatchIn(logcat)
    ) {
        return "Android skipped the restore of $packageName because the backup manifest is " +
            "missing a signing certificate"
    }

    if (
        Regex("""No metadata for $escapedPackage(?:\s|$)""", RegexOption.MULTILINE)
            .containsMatchIn(logcat) ||
            "No restore metadata available; halting" in logcat ||
            "PM agent has no metadata, so not restoring" in logcat ||
            "Required package metadata but got " in logcat
    ) {
        return "Android skipped the restore of $packageName because package metadata (@pm@) is " +
            "missing from the backup"
    }

    if (
        Regex(
                """Restore manifest from $escapedPackage but allowBackup=false(?:\s|$)""",
                RegexOption.MULTILINE,
            )
            .containsMatchIn(logcat)
    ) {
        return "Android skipped the restore of $packageName because it doesn't allow backups " +
            "(android:allowBackup=\"false\")"
    }

    val eligibility =
        Regex("""Package $escapedPackage is not eligible for D2D restore: (\w+)""")
            .find(logcat)
            ?.groupValues
            ?.get(1)
    return when {
        eligibility == INELIGIBLE_FIRST_PARTY ->
            "Google Play services skipped the app as not eligible for restore ($eligibility), " +
                "since it doesn't restore apps whose application ID starts with \"com.google.\" " +
                "or \"com.android.\". Test this app with BackupTransportMode.LOCAL, or give it " +
                "another application ID"
        eligibility != null ->
            "Google Play services skipped the app as not eligible for restore ($eligibility)"
        "Skipping restore of package: $packageName, as the corresponding backup file is empty" in
            logcat ->
            if (authDataRestored) null
            else "Google Play services skipped the app, because its backup is empty"
        "Skipping restore of package: $packageName as allow_backup is set to false" in logcat ->
            if (authDataRestored) null
            else
                "Google Play services skipped the app, because it doesn't allow backups " +
                    "(android:allowBackup=\"false\")"
        else -> null
    }
}

/**
 * Returns whether the entries of [logcat] report that Google Play services restored the
 * authentication data of [packageName], such as a restore credential: it logs the package, and then
 * that it wrote all of the data to Block Store.
 */
internal fun restoredAuthData(logcat: String, packageName: String): Boolean {
    val restoredPackage =
        Regex(
                """Restore Credential Key present for package: ${Regex.escape(packageName)}(?:\s|$)""",
                RegexOption.MULTILINE,
            )
            .findAll(logcat)
            .lastOrNull() ?: return false
    return AUTH_DATA_WRITTEN.find(logcat, restoredPackage.range.last + 1) != null
}

/**
 * Returns the Google Play services restore credential diagnostic lines from [logcat] for
 * [packageName], trimmed and in order.
 */
internal fun restoreCredentialLogLines(logcat: String, packageName: String): List<String> {
    val escapedPackage = Regex.escape(packageName)
    val packageSpecific =
        Regex(
            """(?:Restore Credential Key present for package|Can't backup RestoreCreds for non-debuggable package|Oldest signature is null for package): $escapedPackage(?:\s|$)"""
        )
    return logcat
        .lineSequence()
        .map { it.trim() }
        .filter { line ->
            packageSpecific.containsMatchIn(line) ||
                RESTORE_CREDENTIAL_STATUS_LINE.containsMatchIn(line)
        }
        .toList()
}

/**
 * Returns whether [lines] contain a Google Play services restore credential failure (or incomplete
 * Block Store write), as opposed to benign absence lines logged when an archive carries no
 * credential.
 */
internal fun hasRestoreCredentialFailureLine(lines: List<String>): Boolean = lines.any { line ->
    RESTORE_CREDENTIAL_FAILURE_LINE.containsMatchIn(line) ||
        WRITTEN_TO_BLOCKSTORE.find(line)?.let { match ->
            match.groupValues[1] != match.groupValues[2]
        } == true
}

/** The eligibility with which Google Play services skips the restore of a Google app. */
private const val INELIGIBLE_FIRST_PARTY = "INELIGIBLE_FIRST_PARTY"

/** What Google Play services logs when it has written all of the authentication data. */
private val AUTH_DATA_WRITTEN = Regex("""Written ([1-9]\d*) out of \1 bytes to Blockstore\.""")

/** Block Store write summary line, capturing bytes written and expected total bytes. */
private val WRITTEN_TO_BLOCKSTORE = Regex("""Written (\d+) out of (\d+) bytes to Blockstore\.""")

/** Google Play services log lines reporting a restore credential error. */
private val RESTORE_CREDENTIAL_FAILURE_LINE =
    Regex(
        """Failed to (?:read restore credential key from file|set restore credential key in Blockstore)\.|Can't backup RestoreCreds for non-debuggable package:|Oldest signature is null for package:"""
    )

/** Package-independent Google Play services restore credential status lines during restore. */
private val RESTORE_CREDENTIAL_STATUS_LINE =
    Regex(
        """Auth backup file does not exist\.|Restore Credential Key not present in Auth backup file\.|Written \d+ out of \d+ bytes to Blockstore\.|Failed to (?:read restore credential key from file|set restore credential key in Blockstore)\."""
    )
