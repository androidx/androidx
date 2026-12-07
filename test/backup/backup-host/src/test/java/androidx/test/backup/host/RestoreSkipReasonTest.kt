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

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class RestoreSkipReasonTest {

    @Test
    fun reportsAGoogleAppAndHowToTestIt() {
        val logcat = logcat(notEligible(PACKAGE, "INELIGIBLE_FIRST_PARTY"))

        assertEquals(
            "Google Play services skipped the app as not eligible for restore " +
                "(INELIGIBLE_FIRST_PARTY), since it doesn't restore apps whose application ID " +
                "starts with \"com.google.\" or \"com.android.\". Test this app with " +
                "BackupTransportMode.LOCAL, or give it another application ID",
            restoreSkipReason(logcat, PACKAGE),
        )
    }

    @Test
    fun reportsAnyOtherEligibilityByItsName() {
        val logcat = logcat(notEligible(PACKAGE, "INELIGIBLE_DENYLISTED"))

        assertEquals(
            "Google Play services skipped the app as not eligible for restore " +
                "(INELIGIBLE_DENYLISTED)",
            restoreSkipReason(logcat, PACKAGE),
        )
    }

    @Test
    fun reportsAnEmptyBackup() {
        val logcat = logcat(emptyBackup(PACKAGE))

        assertEquals(
            "Google Play services skipped the app, because its backup is empty",
            restoreSkipReason(logcat, PACKAGE),
        )
    }

    @Test
    fun reportsAnAppThatDoesNotAllowBackups() {
        val logcat =
            logcat(
                "[CacheRestoreHelper] Skipping restore of package: $PACKAGE as allow_backup is " +
                    "set to false."
            )

        assertEquals(
            "Google Play services skipped the app, because it doesn't allow backups " +
                "(android:allowBackup=\"false\")",
            restoreSkipReason(logcat, PACKAGE),
        )
    }

    /**
     * A package whose name starts with the one of the app, or matches it as a regex, is another.
     */
    @Test
    fun ignoresTheSkipOfAnotherApp() {
        val logcat =
            logcat(
                notEligible("$PACKAGE.other", "INELIGIBLE_FIRST_PARTY"),
                notEligible("com.examplexapp", "INELIGIBLE_FIRST_PARTY"),
                emptyBackup("$PACKAGE.other"),
            )

        assertNull(restoreSkipReason(logcat, PACKAGE))
    }

    @Test
    fun returnsNullForTheLogOfARestoredApp() {
        val logcat =
            logcat(
                "[EligibilityFilter] Package eligibility filter is enabled for D2D restore.",
                "restoreFinished packageName=$PACKAGE",
            )

        assertNull(restoreSkipReason(logcat, PACKAGE))
    }

    @Test
    fun allowsEmptyBackupAndAllowBackupFalseWhenAuthDataWasRestored() {
        val emptyLog = logcat(emptyBackup(PACKAGE))
        val allowBackupFalseLog =
            logcat(
                "[CacheRestoreHelper] Skipping restore of package: $PACKAGE as allow_backup is " +
                    "set to false."
            )

        assertNull(restoreSkipReason(emptyLog, PACKAGE, authDataRestored = true))
        assertNull(restoreSkipReason(allowBackupFalseLog, PACKAGE, authDataRestored = true))
    }

    @Test
    fun stillReportsIneligibleAppEvenWhenAuthDataWasRestored() {
        val logcat = logcat(notEligible(PACKAGE, "INELIGIBLE_FIRST_PARTY"))

        assertEquals(
            "Google Play services skipped the app as not eligible for restore " +
                "(INELIGIBLE_FIRST_PARTY), since it doesn't restore apps whose application ID " +
                "starts with \"com.google.\" or \"com.android.\". Test this app with " +
                "BackupTransportMode.LOCAL, or give it another application ID",
            restoreSkipReason(logcat, PACKAGE, authDataRestored = true),
        )
    }

    @Test
    fun restoredAuthDataNeedsAFullBlockstoreWriteAfterTheKeyOfThePackage() {
        val key = "[TestingFlowsUtils] Restore Credential Key present for package: $PACKAGE"
        val fullWrite = "[TestingFlowsUtils] Written 202 out of 202 bytes to Blockstore."

        assertTrue(restoredAuthData(logcat(key, fullWrite), PACKAGE))
        assertFalse(restoredAuthData(logcat(key), PACKAGE))
        assertFalse(restoredAuthData(logcat(fullWrite, key), PACKAGE))
        assertFalse(
            restoredAuthData(
                logcat(key, "[TestingFlowsUtils] Written 0 out of 202 bytes to Blockstore."),
                PACKAGE,
            )
        )
        assertFalse(
            restoredAuthData(
                logcat(key, "[TestingFlowsUtils] Written 4 out of 202 bytes to Blockstore."),
                PACKAGE,
            )
        )
        assertFalse(restoredAuthData(logcat("$key.other", fullWrite), PACKAGE))
    }

    @Test
    fun reportsAndroidVersionDowngradeSkipWithActionableHint() {
        val logcat = androidLogcat("Package $PACKAGE: Source version 14 > installed version 13")

        assertEquals(
            "Android skipped the restore of $PACKAGE because the backup is from a newer version " +
                "(source version 14 > installed version 13). Set android:restoreAnyVersion=\"true\" " +
                "in the app manifest, or restore onto the same or a newer version",
            restoreSkipReason(logcat, PACKAGE),
        )
        // Android skips must never be swallowed even when a restore credential was written.
        assertEquals(
            "Android skipped the restore of $PACKAGE because the backup is from a newer version " +
                "(source version 14 > installed version 13). Set android:restoreAnyVersion=\"true\" " +
                "in the app manifest, or restore onto the same or a newer version",
            restoreSkipReason(logcat, PACKAGE, authDataRestored = true),
        )
    }

    @Test
    fun allowsVersionDowngradeWhenRestoreAnyVersionIsEnabled() {
        val logcat =
            androidLogcat(
                "Package $PACKAGE: Source version 14 > installed version 13 but restoreAnyVersion"
            )

        assertNull(restoreSkipReason(logcat, PACKAGE))
    }

    @Test
    fun reportsAndroidSignatureMismatchAndMissingSignature() {
        val kvMismatch = androidLogcat("Signature mismatch restoring $PACKAGE")
        val fullMismatch =
            androidLogcat(
                "Restore manifest signatures do not match installed application for $PACKAGE"
            )
        val missingSignature = androidLogcat("Missing signature on backed-up package $PACKAGE")

        for (log in listOf(kvMismatch, fullMismatch)) {
            assertEquals(
                "Android skipped the restore of $PACKAGE because the signing certificate of the " +
                    "installed app doesn't match the backup",
                restoreSkipReason(log, PACKAGE),
            )
            assertEquals(
                "Android skipped the restore of $PACKAGE because the signing certificate of the " +
                    "installed app doesn't match the backup",
                restoreSkipReason(log, PACKAGE, authDataRestored = true),
            )
        }
        assertEquals(
            "Android skipped the restore of $PACKAGE because the backup manifest is missing a " +
                "signing certificate",
            restoreSkipReason(missingSignature, PACKAGE, authDataRestored = true),
        )
    }

    @Test
    fun reportsMissingPackageMetadataAcrossAllAndroidMessages() {
        val expected =
            "Android skipped the restore of $PACKAGE because package metadata (@pm@) is missing " +
                "from the backup"
        for (line in
            listOf(
                "No metadata for $PACKAGE",
                "No restore metadata available; halting",
                "PM agent has no metadata, so not restoring",
                "Required package metadata but got $PACKAGE",
            )) {
            assertEquals(
                expected,
                restoreSkipReason(androidLogcat(line), PACKAGE, authDataRestored = true),
                line,
            )
        }
    }

    @Test
    fun reportsFullRestoreAllowBackupFalseEvenWhenAuthDataWasRestored() {
        val logcat = androidLogcat("Restore manifest from $PACKAGE but allowBackup=false")

        assertEquals(
            "Android skipped the restore of $PACKAGE because it doesn't allow backups " +
                "(android:allowBackup=\"false\")",
            restoreSkipReason(logcat, PACKAGE, authDataRestored = true),
        )
    }

    @Test
    fun ignoresAndroidSkipOfAnotherApp() {
        val logcat =
            androidLogcat(
                "Package $PACKAGE.other: Source version 14 > installed version 13",
                "Signature mismatch restoring $PACKAGE.other",
                "Restore manifest signatures do not match installed application for $PACKAGE.other",
                "Missing signature on backed-up package $PACKAGE.other",
                "No metadata for $PACKAGE.other",
                "Restore manifest from $PACKAGE.other but allowBackup=false",
            )

        assertNull(restoreSkipReason(logcat, PACKAGE))
    }

    @Test
    fun extractsPlayServicesRestoreCredentialLogLinesForPackageOnly() {
        val logcat =
            logcat(
                "[TestingFlowsUtils] Restore Credential Key present for package: $PACKAGE.other",
                "[TestingFlowsUtils] Restore Credential Key present for package: $PACKAGE",
                "[TestingFlowsUtils] Written 162 out of 162 bytes to Blockstore.",
                "[TestingFlowsUtils] Failed to set restore credential key in Blockstore.",
                "[CacheRestoreHelper] Some unrelated line",
            )

        val lines = restoreCredentialLogLines(logcat, PACKAGE)

        assertEquals(3, lines.size, "$lines")
        assertTrue(lines[0].contains("Restore Credential Key present for package: $PACKAGE"))
        assertTrue(lines[1].contains("Written 162 out of 162 bytes to Blockstore."))
        assertTrue(lines[2].contains("Failed to set restore credential key in Blockstore."))
    }

    @Test
    fun hasRestoreCredentialFailureLineDistinguishesErrorsAndPartialWritesFromBenignStatus() {
        val completeWrite =
            restoreCredentialLogLines(
                logcat(
                    "[TestingFlowsUtils] Restore Credential Key present for package: $PACKAGE",
                    "[TestingFlowsUtils] Written 162 out of 162 bytes to Blockstore.",
                ),
                PACKAGE,
            )
        assertEquals(2, completeWrite.size)
        assertFalse(hasRestoreCredentialFailureLine(completeWrite))

        val benignAbsence =
            restoreCredentialLogLines(
                logcat(
                    "[TestingFlowsUtils] Auth backup file does not exist.",
                    "[TestingFlowsUtils] Restore Credential Key not present in Auth backup file.",
                ),
                PACKAGE,
            )
        assertEquals(2, benignAbsence.size)
        assertFalse(hasRestoreCredentialFailureLine(benignAbsence))

        val failures =
            listOf(
                "[TestingFlowsUtils] Written 0 out of 162 bytes to Blockstore.",
                "[TestingFlowsUtils] Written 64 out of 162 bytes to Blockstore.",
                "[TestingFlowsUtils] Failed to read restore credential key from file.",
                "[TestingFlowsUtils] Failed to set restore credential key in Blockstore.",
                "[TestingFlowsUtils] Can't backup RestoreCreds for non-debuggable package: $PACKAGE",
                "[TestingFlowsUtils] Oldest signature is null for package: $PACKAGE",
            )
        for (line in failures) {
            val extracted = restoreCredentialLogLines(logcat(line), PACKAGE)
            assertEquals(1, extracted.size, line)
            assertTrue(hasRestoreCredentialFailureLine(extracted), line)
        }
    }

    private companion object {
        const val PACKAGE = "com.example.app"

        /** Returns [messages] as logcat entries of Google Play services, one per line. */
        fun logcat(vararg messages: String): String =
            messages.joinToString("") { "10-14 07:21:50.666 18335 18694 I Backup  : $it\n" }

        /** Returns [messages] as logcat entries of Android's BackupManagerService, one per line. */
        fun androidLogcat(vararg messages: String): String =
            messages.joinToString("") {
                "10-14 07:21:50.666   686  1708 W BackupManagerService: $it\n"
            }

        fun notEligible(packageName: String, eligibility: String): String =
            "[CacheRestoreHelper] Package $packageName is not eligible for D2D restore: " +
                eligibility

        fun emptyBackup(packageName: String): String =
            "[CacheRestoreHelper] Skipping restore of package: $packageName, as the " +
                "corresponding backup file is empty."
    }
}
