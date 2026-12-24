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

import com.android.adblib.ShellCommandOutput
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class BackupLocalTransportTest {

    @get:Rule val tempFolder = TemporaryFolder()

    private val device = FakeAdbDevice()
    private val transport =
        BackupLocalTransport(BackupDeviceShell(device.session, FAKE_SERIAL), PACKAGE)

    @Test
    fun backupRunsOnTheLocalTransportThenSelectsTheOriginalOneAgain() = runBlocking {
        onDevice(GMS_SELECTED)
        val archive = archive()

        transport.backup(archive)

        assertEquals(
            listOf(
                "dumpsys package $PACKAGE",
                "dumpsys backup",
                "bmgr transport '$LOCAL_TRANSPORT'",
                "bmgr backupnow @pm@ $PACKAGE",
                "bmgr transport '$GMS_TRANSPORT'",
            ),
            device.commands,
        )
        assertEquals(
            BackupLocalTransport.LocalBackup(PACKAGE, FAKE_SERIAL),
            BackupLocalTransport.localBackupOf(archive.toPath()),
        )
    }

    /** The marker is a zip file with one properties entry that names the app and the device. */
    @Test
    fun backupWritesAMarkerThatNamesTheAppAndTheDevice() = runBlocking {
        device.onShell { command ->
            if (command.contains("resolve-activity")) shellOutput("No activity found\n") else null
        }
        val archive = archive()

        transport.backup(archive)

        ZipFile(archive).use { zip ->
            assertEquals(
                listOf("androidx.test.backup.local.properties"),
                zip.entries().toList().map { it.name },
            )
            val properties = Properties()
            zip.getInputStream(zip.entries().nextElement()).use { properties.load(it) }
            assertEquals(PACKAGE, properties.getProperty("package"))
            assertEquals(FAKE_SERIAL, properties.getProperty("serial"))
        }
    }

    /** Earlier versions marked a LOCAL backup with a zip file holding only `token.txt`. */
    @Test
    fun localBackupOfReadsTheMarkerOfEarlierVersions() {
        val archive = zip("token.txt" to "1")

        assertEquals(
            BackupLocalTransport.LocalBackup(packageName = null, serialNumber = null),
            BackupLocalTransport.localBackupOf(archive),
        )
    }

    @Test
    fun localBackupOfRejectsOtherArchives() {
        val notAZip = tempFolder.newFile("backup_local_device.zip").toPath()
        val missing = tempFolder.root.toPath().resolve("missing.zip")
        val otherZip = zip("token.txt" to "1", "metadata.json" to "{}")

        assertNull(BackupLocalTransport.localBackupOf(notAZip))
        assertNull(BackupLocalTransport.localBackupOf(missing))
        assertNull(BackupLocalTransport.localBackupOf(otherZip))
    }

    @Test
    fun localBackupOfThrowsAnIOExceptionForAMalformedMarker() {
        val archive = zip("androidx.test.backup.local.properties" to "package=\\u00zz\n")

        val e = assertFailsWith<IOException> { BackupLocalTransport.localBackupOf(archive) }

        assertEquals("$archive has a malformed LOCAL backup marker", e.message)
        assertIs<IllegalArgumentException>(e.cause)
    }

    /** This version always writes both, so a marker without one of them has been altered. */
    @Test
    fun localBackupOfThrowsAnIOExceptionForAMarkerWithoutTheAppOrTheDevice() {
        for (content in
            listOf("serial=$FAKE_SERIAL\n", "package=$PACKAGE\n", "package=$PACKAGE\nserial= \n")) {
            val archive = zip("androidx.test.backup.local.properties" to content)

            val e = assertFailsWith<IOException> { BackupLocalTransport.localBackupOf(archive) }

            assertEquals("$archive has a malformed LOCAL backup marker", e.message, content)
        }
    }

    @Test
    fun restoreRejectsTheLocalBackupOfAnotherApp() {
        val e =
            assertFailsWith<IOException> {
                runBlocking {
                    transport.restore(
                        archive().toPath(),
                        BackupLocalTransport.LocalBackup("com.example.other", FAKE_SERIAL),
                    )
                }
            }

        assertEquals(
            "backup_local_device.zip is a LOCAL backup of com.example.other, not of $PACKAGE",
            e.message,
        )
        assertTrue(device.commands.isEmpty(), "${device.commands}")
    }

    /** The data of a LOCAL backup stays on the device that made it. */
    @Test
    fun restoreRejectsALocalBackupMadeOnAnotherDevice() {
        val e =
            assertFailsWith<IOException> {
                runBlocking {
                    transport.restore(
                        archive().toPath(),
                        BackupLocalTransport.LocalBackup(PACKAGE, "emulator-5556"),
                    )
                }
            }

        assertEquals(
            "backup_local_device.zip is a LOCAL backup made on emulator-5556. Its data stays in " +
                "the local transport of that device, so $FAKE_SERIAL can't restore it.",
            e.message,
        )
        assertTrue(device.commands.isEmpty(), "${device.commands}")
    }

    /** Backup skips packages in the stopped state, so the package is taken out of it first. */
    @Test
    fun backupUnstopsThePackageFirst() = runBlocking {
        device.onShell { command ->
            when (command) {
                "dumpsys package $PACKAGE" -> shellOutput(packageDump(PACKAGE, stopped = true))
                "pm unstop $PACKAGE" -> shellOutput("Package $PACKAGE new stopped state: false\n")
                else -> null
            }
        }

        transport.backup(archive())

        assertEquals(
            listOf("dumpsys package $PACKAGE", "pm unstop $PACKAGE", "dumpsys backup"),
            device.commands.take(3),
        )
    }

    @Test
    fun backupKeepsTheLocalTransportOnAnImageWithoutPlayServices() = runBlocking {
        onDevice(LOCAL_SELECTED) { command ->
            if (command == "bmgr list transports") shellOutput("  * $LOCAL_TRANSPORT\n") else null
        }

        transport.backup(archive())

        assertEquals(
            listOf(
                "dumpsys package $PACKAGE",
                "dumpsys backup",
                "bmgr list transports",
                "bmgr backupnow @pm@ $PACKAGE",
            ),
            device.commands,
        )
    }

    @Test
    fun backupRestoresGmsTransportWhenStartingOnLocalTransportWithGmsAvailable() = runBlocking {
        onDevice(LOCAL_SELECTED) { command ->
            if (command == "bmgr list transports") shellOutput(TRANSPORTS_WITH_LOCAL_SELECTED)
            else null
        }

        transport.backup(archive())

        assertEquals(
            listOf(
                "dumpsys package $PACKAGE",
                "dumpsys backup",
                "bmgr list transports",
                "bmgr backupnow @pm@ $PACKAGE",
                "bmgr transport '$GMS_TRANSPORT'",
            ),
            device.commands,
        )
    }

    @Test
    fun backupEnablesAndRestoresTheBackupManagerWhenItWasDisabled() = runBlocking {
        onDevice(backupDump(enabled = false, LOCAL_TRANSPORT)) { command ->
            if (command == "bmgr list transports") shellOutput("  * $LOCAL_TRANSPORT\n") else null
        }

        transport.backup(archive())

        assertEquals(
            listOf(
                "dumpsys package $PACKAGE",
                "dumpsys backup",
                "bmgr enable true",
                "bmgr list transports",
                "bmgr backupnow @pm@ $PACKAGE",
                "bmgr enable false",
            ),
            device.commands,
        )
    }

    @Test
    fun backupDisablesBackupManagerOnFailureWhenLocalTurnedItOn() {
        onDevice(backupDump(enabled = false, GMS_TRANSPORT)) { command ->
            if (command == "bmgr backupnow @pm@ $PACKAGE") throw IOException("backup failed")
            else null
        }

        assertFailsWith<IOException> { runBlocking { transport.backup(archive()) } }

        assertEquals(
            listOf("bmgr transport '$GMS_TRANSPORT'", "bmgr enable false"),
            device.commands.takeLast(2),
        )
    }

    /** Without a state that reads as expected, `bmgr` enables backup and tells the transport. */
    @Test
    fun backupAsksBmgrWhenTheStateOfTheBackupManagerDoesNotRead() = runBlocking {
        onDevice(backupDump = "") { command ->
            if (command == "bmgr list transports") shellOutput(TRANSPORTS_WITH_GMS_SELECTED)
            else null
        }

        transport.backup(archive())

        assertEquals(
            listOf(
                "dumpsys package $PACKAGE",
                "dumpsys backup",
                "bmgr enable true",
                "bmgr list transports",
                "bmgr transport '$LOCAL_TRANSPORT'",
                "bmgr backupnow @pm@ $PACKAGE",
                "bmgr transport '$GMS_TRANSPORT'",
            ),
            device.commands,
        )
    }

    @Test
    fun backupRestoresGmsTransportWhenBmgrMarksLocalSelectedWithGmsAvailable() = runBlocking {
        onDevice(backupDump = "") { command ->
            if (command == "bmgr list transports") shellOutput(TRANSPORTS_WITH_LOCAL_SELECTED)
            else null
        }

        transport.backup(archive())

        assertEquals(
            listOf(
                "dumpsys package $PACKAGE",
                "dumpsys backup",
                "bmgr enable true",
                "bmgr list transports",
                "bmgr backupnow @pm@ $PACKAGE",
                "bmgr transport '$GMS_TRANSPORT'",
            ),
            device.commands,
        )
    }

    /** A dump without a selected transport does not read as expected, so `bmgr` is asked. */
    @Test
    fun backupAssumesTheGmsTransportWhenNoneIsMarkedSelected() = runBlocking {
        onDevice(backupDump(enabled = true, selectedTransport = null)) { command ->
            if (command == "bmgr list transports") shellOutput("    $LOCAL_TRANSPORT\n") else null
        }

        transport.backup(archive())

        assertEquals(
            listOf(
                "dumpsys package $PACKAGE",
                "dumpsys backup",
                "bmgr enable true",
                "bmgr list transports",
                "bmgr transport '$LOCAL_TRANSPORT'",
                "bmgr backupnow @pm@ $PACKAGE",
                "bmgr transport '$GMS_TRANSPORT'",
            ),
            device.commands,
        )
    }

    /** Android 12 to 14 dump `Inactive` when backup is not active, which `bmgr` reports too. */
    @Test
    fun backupThrowsWhenTheBackupManagerCannotBeEnabled() {
        onDevice(backupDump = "Inactive\n") { command ->
            if (command == "bmgr enable true") {
                shellOutput(stderr = "Error: Backup Manager is not activated for user 0\n")
            } else {
                null
            }
        }

        val e =
            assertFailsWith<BackupRestoreException> { runBlocking { transport.backup(archive()) } }

        assertEquals(
            "Failed to enable the backup manager with bmgr: " +
                "Error: Backup Manager is not activated for user 0",
            e.message,
        )
        assertEquals(BackupErrorCode.BMGR_INIT_FAILED, e.errorCode)
        assertTrue(device.commands.none { it.startsWith("bmgr transport") }, "${device.commands}")
    }

    @Test
    fun backupThrowsWhenTheLocalTransportCannotBeSelected() {
        onDevice(GMS_SELECTED) { command ->
            if (command == "bmgr transport '$LOCAL_TRANSPORT'") {
                shellOutput("Unknown transport '$LOCAL_TRANSPORT' specified; no changes made.\n")
            } else {
                null
            }
        }

        val e =
            assertFailsWith<BackupRestoreException> { runBlocking { transport.backup(archive()) } }

        assertEquals(
            "Failed to select backup transport $LOCAL_TRANSPORT: " +
                "Unknown transport '$LOCAL_TRANSPORT' specified; no changes made.",
            e.message,
        )
        assertEquals(BackupErrorCode.BMGR_INIT_FAILED, e.errorCode)
        assertTrue(device.commands.none { it.startsWith("bmgr backupnow") }, "${device.commands}")
        assertEquals("bmgr transport '$GMS_TRANSPORT'", device.commands.last())
    }

    /** A backup pass reports success even when it skips the package, e.g. if it is not allowed. */
    @Test
    fun backupThrowsWhenThePackageIsNotBackedUp() {
        val output =
            "Running incremental backup for 2 requested packages.\n" +
                "Package @pm@ with result: Success\n" +
                "Package $PACKAGE with result: Backup is not allowed\n" +
                "Backup finished with result: Success\n"
        onDevice(GMS_SELECTED) { command ->
            if (command == "bmgr backupnow @pm@ $PACKAGE") shellOutput(output) else null
        }
        val archive = archive()

        val e =
            assertFailsWith<BackupRestoreException> { runBlocking { transport.backup(archive) } }

        assertEquals(
            "Local backup of $PACKAGE is not allowed: the app sets " +
                "android:allowBackup=\"false\" or is still in the stopped state. Set " +
                "android:allowBackup=\"true\" in AndroidManifest.xml or ensure the app is " +
                "enabled and not in the stopped state before backing up.",
            e.message,
        )
        assertEquals(BackupErrorCode.BACKUP_FAILED, e.errorCode)
        assertFalse(archive.exists())
        assertEquals("bmgr transport '$GMS_TRANSPORT'", device.commands.last())

        // Non-empty stderr is appended at the end so multi-line stderr does not break formatting.
        onDevice(GMS_SELECTED) { command ->
            if (command == "bmgr backupnow @pm@ $PACKAGE") {
                shellOutput(stdout = output, stderr = "warning line 1\nwarning line 2\n")
            } else {
                null
            }
        }
        val withStderr =
            assertFailsWith<BackupRestoreException> { runBlocking { transport.backup(archive) } }
        assertEquals(
            "Local backup of $PACKAGE is not allowed: the app sets " +
                "android:allowBackup=\"false\" or is still in the stopped state. Set " +
                "android:allowBackup=\"true\" in AndroidManifest.xml or ensure the app is " +
                "enabled and not in the stopped state before backing up. " +
                "(stderr: warning line 1\nwarning line 2)",
            withStderr.message,
        )

        // When @pm@ fails or the backup pass itself does not finish with Success, keep the raw
        // command failure message so the pass-level failure is not hidden.
        val pmFailedOutput =
            "Running incremental backup for 2 requested packages.\n" +
                "Package @pm@ with result: Transport error\n" +
                "Package $PACKAGE with result: Backup is not allowed\n" +
                "Backup finished with result: Backup cancelled\n"
        onDevice(GMS_SELECTED) { command ->
            if (command == "bmgr backupnow @pm@ $PACKAGE") shellOutput(pmFailedOutput) else null
        }
        val pmFailed =
            assertFailsWith<BackupRestoreException> { runBlocking { transport.backup(archive) } }
        assertEquals("Local backup of $PACKAGE failed: ${pmFailedOutput.trim()}", pmFailed.message)

        val agentErrorOutput =
            "Running incremental backup for 2 requested packages.\n" +
                "Package @pm@ with result: Success\n" +
                "Package $PACKAGE with result: Agent error\n" +
                "Backup finished with result: Success\n"
        onDevice(GMS_SELECTED) { command ->
            if (command == "bmgr backupnow @pm@ $PACKAGE") shellOutput(agentErrorOutput) else null
        }
        val agentErr =
            assertFailsWith<BackupRestoreException> { runBlocking { transport.backup(archive) } }
        assertEquals(
            "Local backup of $PACKAGE failed: ${agentErrorOutput.trim()}",
            agentErr.message,
        )
        assertEquals(BackupErrorCode.BACKUP_FAILED, agentErr.errorCode)
    }

    /** A restore checks the app against the package metadata, so its backup must succeed too. */
    @Test
    fun backupThrowsWhenThePackageMetadataIsNotBackedUp() {
        val output =
            "Running incremental backup for 2 requested packages.\n" +
                "Package @pm@ with result: Transport error\n" +
                "Package $PACKAGE with result: Success\n" +
                "Backup finished with result: Success\n"
        onDevice(GMS_SELECTED) { command ->
            if (command == "bmgr backupnow @pm@ $PACKAGE") shellOutput(output) else null
        }

        val e =
            assertFailsWith<BackupRestoreException> { runBlocking { transport.backup(archive()) } }

        assertEquals("Local backup of $PACKAGE failed: ${output.trim()}", e.message)
        assertEquals(BackupErrorCode.BACKUP_FAILED, e.errorCode)
    }

    @Test
    fun backupThrowsWhenTheBackupPassFails() {
        val output =
            "Running incremental backup for 2 requested packages.\n" +
                "Package @pm@ with result: Success\n" +
                "Package $PACKAGE with result: Success\n" +
                "Backup finished with result: Backup cancelled\n" +
                "Backups can be cancelled if a backup is already running, check backup dumpsys\n"
        onDevice(GMS_SELECTED) { command ->
            if (command == "bmgr backupnow @pm@ $PACKAGE") shellOutput(output) else null
        }

        val e = assertFailsWith<IOException> { runBlocking { transport.backup(archive()) } }

        assertEquals("Local backup of $PACKAGE failed: ${output.trim()}", e.message)
    }

    @Test
    fun backupExplainsLikelyCausesWhenLocalTransportRejectsPackage() {
        val rejectedReason =
            "Transport rejected package because it wasn't able to process it at the time"
        val output =
            "Running incremental backup for 2 requested packages.\n" +
                "Package @pm@ with result: Success\n" +
                "Package $PACKAGE with result: $rejectedReason\n" +
                "Backup finished with result: Success\n"
        onDevice(GMS_SELECTED) { command ->
            if (command == "bmgr backupnow @pm@ $PACKAGE") shellOutput(output) else null
        }
        val archive = archive()

        val e =
            assertFailsWith<BackupRestoreException> { runBlocking { transport.backup(archive) } }

        assertEquals(BackupErrorCode.BACKUP_FAILED, e.errorCode)
        assertFalse(archive.exists())
        assertEquals("bmgr transport '$GMS_TRANSPORT'", device.commands.last())
        assertEquals(
            "Local backup of $PACKAGE failed: the app most likely has no data to back up " +
                "(bmgr: $rejectedReason). Write app data before the backup and check that the " +
                "backup rules don't exclude it.",
            e.message,
        )
    }

    /** `bmgr` takes its time to exit after the line that ends its work. */
    @Test
    fun backupDoesNotWaitForBmgrToExit() = runTest {
        onDevice(backupDump(enabled = false, GMS_TRANSPORT))
        device.lingerOn { it.startsWith("bmgr") }

        withTimeout(10.seconds) { transport.backup(archive()) }

        assertEquals(
            listOf(
                "dumpsys package $PACKAGE",
                "dumpsys backup",
                "bmgr enable true",
                "bmgr transport '$LOCAL_TRANSPORT'",
                "bmgr backupnow @pm@ $PACKAGE",
                "bmgr transport '$GMS_TRANSPORT'",
                "bmgr enable false",
            ),
            device.commands,
        )
        assertEquals(emptyList(), device.runningCommands)
    }

    @Test
    fun backupSelectsTheOriginalTransportAgainWhenItFails() {
        onDevice(GMS_SELECTED) { command ->
            if (command == "bmgr backupnow @pm@ $PACKAGE")
                throw IOException("bmgr backupnow failed")
            else null
        }

        assertFailsWith<IOException> { runBlocking { transport.backup(archive()) } }
        assertEquals("bmgr transport '$GMS_TRANSPORT'", device.commands.last())
    }

    /** A backup that leaves the local transport selected would change later backups. */
    @Test
    fun backupThrowsWhenTheOriginalTransportCannotBeSelectedAgain() {
        onDevice(GMS_SELECTED) { command ->
            if (command == "bmgr transport '$GMS_TRANSPORT'") {
                shellOutput("Unknown transport '$GMS_TRANSPORT' specified; no changes made.\n")
            } else {
                null
            }
        }

        val e = assertFailsWith<IOException> { runBlocking { transport.backup(archive()) } }

        assertEquals(
            "Failed to select backup transport $GMS_TRANSPORT: " +
                "Unknown transport '$GMS_TRANSPORT' specified; no changes made.",
            e.message,
        )
    }

    @Test
    fun restoreSelectsTheOriginalTransportAgainWhenItFails() {
        onDevice(GMS_SELECTED) { command ->
            if (command == "bmgr restore 1 $PACKAGE") throw IOException("bmgr restore failed")
            else null
        }

        assertFailsWith<IOException> { runBlocking { transport.restore() } }
        assertEquals("bmgr transport '$GMS_TRANSPORT'", device.commands.last())
    }

    @Test
    fun restoreThrowsWhenTheLocalTransportHasNoBackup() {
        onDevice(GMS_SELECTED) { command ->
            if (command == "bmgr restore 1 $PACKAGE") {
                shellOutput("No available restore sets; no restore performed\ndone\n")
            } else {
                null
            }
        }

        val e = assertFailsWith<BackupRestoreException> { runBlocking { transport.restore() } }

        assertEquals(
            "Local restore of $PACKAGE failed: " +
                "No available restore sets; no restore performed\ndone",
            e.message,
        )
        assertEquals(BackupErrorCode.RESTORE_FAILED, e.errorCode)
        assertEquals(
            listOf("bmgr restore 1 $PACKAGE", "bmgr transport '$GMS_TRANSPORT'"),
            device.commands.takeLast(2),
        )
    }

    @Test
    fun restoreThrowsWhenTheRestoreFails() {
        onDevice(GMS_SELECTED) { command ->
            if (command == "bmgr restore 1 $PACKAGE") {
                shellOutput(
                    "Scheduling restore: Local disk image\n" +
                        "restoreStarting: 1 packages\n" +
                        "restoreFinished: -1000\n" +
                        "done\n"
                )
            } else {
                null
            }
        }

        val e = assertFailsWith<IOException> { runBlocking { transport.restore() } }

        assertTrue(e.message!!.startsWith("Local restore of $PACKAGE failed: "), e.message)
        assertTrue(e.message!!.contains("restoreFinished: -1000"), e.message)
    }

    @Test
    fun restoreThrowsWhenRestoreFinishedZeroWithoutDispatchingThePackage() {
        onDevice(GMS_SELECTED) { command ->
            if (command == "bmgr restore 1 $PACKAGE") {
                shellOutput(
                    "Scheduling restore: Local disk image\n" +
                        "restoreStarting: 1 packages\n" +
                        "restoreFinished: 0\n" +
                        "done\n"
                )
            } else {
                null
            }
        }

        val e = assertFailsWith<BackupRestoreException> { runBlocking { transport.restore() } }

        assertEquals(BackupErrorCode.RESTORE_FAILED, e.errorCode)
        assertTrue(
            e.message!!.startsWith("Local restore of $PACKAGE restored no data: "),
            e.message,
        )
        assertEquals("bmgr transport '$GMS_TRANSPORT'", device.commands.last())
    }

    @Test
    fun backupAndRestoreLogLinesNameTheApplicationPackageWithoutSimulationWording() = runBlocking {
        onDevice(LOCAL_SELECTED)
        val logger = Logger.getLogger(BackupLocalTransport::class.java.name)
        val messages = mutableListOf<String>()
        val handler =
            object : Handler() {
                override fun publish(record: LogRecord) {
                    if (record.level == Level.INFO) messages += record.message.orEmpty()
                }

                override fun flush() {}

                override fun close() {}
            }
        logger.addHandler(handler)
        try {
            transport.backup(archive())
            transport.restore()
        } finally {
            logger.removeHandler(handler)
        }

        assertEquals(
            listOf(
                "Backing up $PACKAGE through the local backup transport...",
                "Restoring $PACKAGE through the local backup transport...",
            ),
            messages,
        )
        assertTrue(messages.none { it.contains("simulation", ignoreCase = true) }, "$messages")
    }

    /**
     * Selecting the original transport again is bounded, so a device that stops responding cannot
     * keep a timed-out caller waiting.
     */
    @Test
    fun restoreStopsWaitingForAnUnresponsiveTransportReselection() = runTest {
        onDevice(GMS_SELECTED)
        device.hangOn {
            it == "bmgr restore 1 $PACKAGE" || it == "bmgr transport '$GMS_TRANSPORT'"
        }
        val boundedTransport =
            BackupLocalTransport(
                BackupDeviceShell(device.session, FAKE_SERIAL),
                PACKAGE,
                reselectTransportTimeout = 200.milliseconds,
            )

        val start = currentTime
        assertNull(withTimeoutOrNull(300.milliseconds) { boundedTransport.restore() })

        assertEquals(500L, currentTime - start)
        assertEquals("bmgr transport '$GMS_TRANSPORT'", device.commands.last())
    }

    @Test
    fun backupForwardsCommandTimeoutToBmgrBackupNow() = runTest {
        onDevice(GMS_SELECTED)
        device.hangOn { it == "bmgr backupnow @pm@ $PACKAGE" }

        val e =
            assertFailsWith<IOException> {
                transport.backup(archive(), commandTimeout = 3.minutes)
            }

        assertEquals(
            "Command 'bmgr backupnow @pm@ $PACKAGE' on $FAKE_SERIAL timed out after 3m",
            e.message,
        )
        assertEquals(3.minutes.inWholeMilliseconds, currentTime)
        assertEquals("bmgr transport '$GMS_TRANSPORT'", device.commands.last())
    }

    @Test
    fun restoreForwardsCommandTimeoutToBmgrRestore() = runTest {
        onDevice(GMS_SELECTED)
        device.hangOn { it == "bmgr restore 1 $PACKAGE" }

        val e =
            assertFailsWith<IOException> {
                transport.restore(
                    archive().toPath(),
                    BackupLocalTransport.LocalBackup(PACKAGE, FAKE_SERIAL),
                    commandTimeout = 3.minutes,
                )
            }

        assertEquals(
            "Command 'bmgr restore 1 $PACKAGE' on $FAKE_SERIAL timed out after 3m",
            e.message,
        )
        assertEquals(3.minutes.inWholeMilliseconds, currentTime)
        assertEquals("bmgr transport '$GMS_TRANSPORT'", device.commands.last())
    }

    @Test
    fun backupAndRestoreUseDefaultCommandTimeoutWhenOmitted() = runTest {
        onDevice(GMS_SELECTED)
        device.hangOn { it == "bmgr backupnow @pm@ $PACKAGE" || it == "bmgr restore 1 $PACKAGE" }

        val backupError = assertFailsWith<IOException> { transport.backup(archive()) }
        assertEquals(
            "Command 'bmgr backupnow @pm@ $PACKAGE' on $FAKE_SERIAL timed out after 2m",
            backupError.message,
        )
        assertEquals(BackupDeviceShell.DEFAULT_COMMAND_TIMEOUT.inWholeMilliseconds, currentTime)

        val restoreError = assertFailsWith<IOException> { transport.restore() }
        assertEquals(
            "Command 'bmgr restore 1 $PACKAGE' on $FAKE_SERIAL timed out after 2m",
            restoreError.message,
        )
        assertEquals(BackupDeviceShell.DEFAULT_COMMAND_TIMEOUT.inWholeMilliseconds * 2, currentTime)
        assertEquals("bmgr transport '$GMS_TRANSPORT'", device.commands.last())
    }

    @Test
    fun bmgrCommandsUseShellDefaultCommandTimeout() = runTest {
        val shortTransport =
            BackupLocalTransport(
                BackupDeviceShell(
                    device.session,
                    FAKE_SERIAL,
                    defaultCommandTimeout = 50.milliseconds,
                ),
                PACKAGE,
            )

        onDevice(GMS_SELECTED)
        device.hangOn { it == "bmgr transport '$LOCAL_TRANSPORT'" }
        val transportError = assertFailsWith<IOException> { shortTransport.backup(archive()) }
        assertEquals(
            "Command 'bmgr transport '$LOCAL_TRANSPORT'' on $FAKE_SERIAL timed out after 50ms",
            transportError.message,
        )
        assertEquals(50L, currentTime)
        assertEquals("bmgr transport '$GMS_TRANSPORT'", device.commands.last())

        onDevice(backupDump(enabled = false, GMS_TRANSPORT))
        device.hangOn { it == "bmgr enable true" }
        val enableError = assertFailsWith<IOException> { shortTransport.backup(archive()) }
        assertEquals(
            "Command 'bmgr enable true' on $FAKE_SERIAL timed out after 50ms",
            enableError.message,
        )
        assertEquals(100L, currentTime)

        onDevice(GMS_SELECTED)
        device.hangOn { it == "bmgr backupnow @pm@ $PACKAGE" || it == "bmgr restore 1 $PACKAGE" }
        val backupError = assertFailsWith<IOException> { shortTransport.backup(archive()) }
        assertEquals(
            "Command 'bmgr backupnow @pm@ $PACKAGE' on $FAKE_SERIAL timed out after 50ms",
            backupError.message,
        )
        assertEquals(150L, currentTime)

        val restoreError = assertFailsWith<IOException> { shortTransport.restore() }
        assertEquals(
            "Command 'bmgr restore 1 $PACKAGE' on $FAKE_SERIAL timed out after 50ms",
            restoreError.message,
        )
        assertEquals(200L, currentTime)
        assertEquals("bmgr transport '$GMS_TRANSPORT'", device.commands.last())
        assertEquals(emptyList(), device.runningCommands)
    }

    /** `bmgr restore` waits for the restore to finish, so nothing runs after it but cleanup. */
    @Test
    fun restoreRunsOnTheLocalTransportThenSelectsTheOriginalOneAgain() = runBlocking {
        onDevice(GMS_SELECTED)

        transport.restore()

        assertEquals(
            listOf(
                "dumpsys backup",
                "bmgr transport '$LOCAL_TRANSPORT'",
                "bmgr restore 1 $PACKAGE",
                "bmgr transport '$GMS_TRANSPORT'",
            ),
            device.commands,
        )
    }

    /** `bmgr` takes its time to exit after the line that ends its work. */
    @Test
    fun restoreDoesNotWaitForBmgrToExit() = runTest {
        onDevice(GMS_SELECTED)
        device.lingerOn { it.startsWith("bmgr") }

        withTimeout(10.seconds) { transport.restore() }

        assertEquals(
            listOf(
                "dumpsys backup",
                "bmgr transport '$LOCAL_TRANSPORT'",
                "bmgr restore 1 $PACKAGE",
                "bmgr transport '$GMS_TRANSPORT'",
            ),
            device.commands,
        )
        assertEquals(emptyList(), device.runningCommands)
    }

    /** `bmgr` ends the restore session after it has printed the result, and then prints `done`. */
    @Test
    fun restoreWaitsForBmgrToEndTheRestoreSession() = runTest {
        onDevice(LOCAL_SELECTED) { command ->
            if (command == "bmgr restore 1 $PACKAGE") {
                shellOutput(
                    "Scheduling restore: Local disk image\n" +
                        "restoreStarting: 1 packages\n" +
                        "onUpdate: 0 = $PACKAGE\n" +
                        "restoreFinished: 0\n"
                )
            } else {
                null
            }
        }
        device.lingerOn { it == "bmgr restore 1 $PACKAGE" }

        assertNull(withTimeoutOrNull(300.milliseconds) { transport.restore() })
        assertEquals(300L, currentTime)
        assertEquals(emptyList(), device.runningCommands)
    }

    @Test
    fun restoreKeepsTheLocalTransportOnAnImageWithoutPlayServices() = runBlocking {
        onDevice(LOCAL_SELECTED) { command ->
            if (command == "bmgr list transports") shellOutput("  * $LOCAL_TRANSPORT\n") else null
        }

        transport.restore()

        assertEquals(
            listOf("dumpsys backup", "bmgr list transports", "bmgr restore 1 $PACKAGE"),
            device.commands,
        )
    }

    @Test
    fun restoreRestoresGmsTransportWhenStartingOnLocalTransportWithGmsAvailable() = runBlocking {
        onDevice(LOCAL_SELECTED) { command ->
            if (command == "bmgr list transports") shellOutput(TRANSPORTS_WITH_LOCAL_SELECTED)
            else null
        }

        transport.restore()

        assertEquals(
            listOf(
                "dumpsys backup",
                "bmgr list transports",
                "bmgr restore 1 $PACKAGE",
                "bmgr transport '$GMS_TRANSPORT'",
            ),
            device.commands,
        )
    }

    /** Without a state that reads as expected, `bmgr` enables backup and tells the transport. */
    @Test
    fun restoreAsksBmgrWhenTheStateOfTheBackupManagerDoesNotRead() = runBlocking {
        onDevice(backupDump = "") { command ->
            if (command == "bmgr list transports") shellOutput(TRANSPORTS_WITH_GMS_SELECTED)
            else null
        }

        transport.restore()

        assertEquals(
            listOf(
                "dumpsys backup",
                "bmgr enable true",
                "bmgr list transports",
                "bmgr transport '$LOCAL_TRANSPORT'",
                "bmgr restore 1 $PACKAGE",
                "bmgr transport '$GMS_TRANSPORT'",
            ),
            device.commands,
        )
    }

    @Test
    fun restoreEnablesAndRestoresTheBackupManagerWhenItWasDisabled() = runBlocking {
        onDevice(backupDump(enabled = false, GMS_TRANSPORT))

        transport.restore()

        assertEquals(
            listOf(
                "dumpsys backup",
                "bmgr enable true",
                "bmgr transport '$LOCAL_TRANSPORT'",
                "bmgr restore 1 $PACKAGE",
                "bmgr transport '$GMS_TRANSPORT'",
                "bmgr enable false",
            ),
            device.commands,
        )
    }

    @Test
    fun backupThenRestoreSucceedsWhenBackupManagerStartsDisabled() = runBlocking {
        var bmgrEnabled = false
        var selectedTransport = GMS_TRANSPORT
        device.onShell { command ->
            when (command) {
                "dumpsys package $PACKAGE" -> shellOutput(packageDump(PACKAGE, stopped = false))
                "dumpsys backup" ->
                    shellOutput(backupDump(enabled = bmgrEnabled, selectedTransport))
                "bmgr enable true" -> {
                    bmgrEnabled = true
                    shellOutput("Backup Manager now enabled\n")
                }
                "bmgr enable false" -> {
                    bmgrEnabled = false
                    shellOutput("Backup Manager now disabled\n")
                }
                "bmgr transport '$LOCAL_TRANSPORT'" -> {
                    val prev = selectedTransport
                    selectedTransport = LOCAL_TRANSPORT
                    shellOutput("Selected transport $LOCAL_TRANSPORT (formerly $prev)\n")
                }
                "bmgr transport '$GMS_TRANSPORT'" -> {
                    val prev = selectedTransport
                    selectedTransport = GMS_TRANSPORT
                    shellOutput("Selected transport $GMS_TRANSPORT (formerly $prev)\n")
                }
                "bmgr backupnow @pm@ $PACKAGE" ->
                    if (!bmgrEnabled) shellOutput("Backup Manager is not enabled\n") else null
                "bmgr restore 1 $PACKAGE" ->
                    if (!bmgrEnabled) shellOutput("Backup Manager is not enabled\ndone\n") else null
                else -> null
            }
        }
        val archive = archive()

        transport.backup(archive)
        assertFalse(bmgrEnabled)
        assertEquals(GMS_TRANSPORT, selectedTransport)

        transport.restore(
            archive.toPath(),
            BackupLocalTransport.localBackupOf(archive.toPath())!!,
        )
        assertFalse(bmgrEnabled)
        assertEquals(GMS_TRANSPORT, selectedTransport)
    }

    /**
     * Answers shell commands as a device on which the app is not stopped and `dumpsys backup`
     * prints [backupDump], except where [override] returns an output or throws.
     */
    private fun onDevice(
        backupDump: String,
        override: (String) -> ShellCommandOutput? = { null },
    ) {
        device.onShell { command ->
            override(command)
                ?: when (command) {
                    "dumpsys package $PACKAGE" -> shellOutput(packageDump(PACKAGE, stopped = false))
                    "dumpsys backup" -> shellOutput(backupDump)
                    else -> null
                }
        }
    }

    private fun archive() = tempFolder.root.resolve("backup_local_device.zip")

    /** Returns a new zip file with the text [entries]. */
    private fun zip(vararg entries: Pair<String, String>): Path {
        val file = tempFolder.newFile().toPath()
        ZipOutputStream(Files.newOutputStream(file)).use { zip ->
            for ((name, text) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return file
    }

    /** Restores the LOCAL backup of [PACKAGE] made on this test's device. */
    private suspend fun BackupLocalTransport.restore() =
        restore(archive().toPath(), BackupLocalTransport.LocalBackup(PACKAGE, FAKE_SERIAL))

    private companion object {
        const val PACKAGE = "com.example.app"

        /** What `dumpsys backup` prints with backup enabled and the given transport selected. */
        val GMS_SELECTED = backupDump(enabled = true, GMS_TRANSPORT)
        val LOCAL_SELECTED = backupDump(enabled = true, LOCAL_TRANSPORT)

        /** What `bmgr list transports` prints with the given transport selected. */
        const val TRANSPORTS_WITH_GMS_SELECTED = "    $LOCAL_TRANSPORT\n  * $GMS_TRANSPORT\n"
        const val TRANSPORTS_WITH_LOCAL_SELECTED = "  * $LOCAL_TRANSPORT\n    $GMS_TRANSPORT\n"
    }
}
