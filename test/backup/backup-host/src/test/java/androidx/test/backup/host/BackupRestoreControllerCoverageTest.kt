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

import com.android.backup.BackupProgressListener
import com.android.backup.BackupResult
import com.android.backup.BackupService
import com.android.backup.BackupType
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.mock

/** Verifies when a [BackupRestoreControllerImpl] collects the code coverage of the app. */
@OptIn(ExperimentalCoroutinesApi::class)
class BackupRestoreControllerCoverageTest {

    @get:Rule val tempDir = TemporaryFolder()

    @get:Rule val report = CoverageMessages()

    private val device = FakeAdbDevice()
    private val app by lazy { FakeCoveredApp(PACKAGE, tempDir.newFolder("device")) }
    private var hasOlderRunner = false
    private val service = FakeBackupService()
    private val apk by lazy { tempDir.newFile("app.apk").toPath() }

    private val controller by lazy {
        BackupRestoreControllerImpl(
                device.session,
                FAKE_SERIAL,
                apiLevel = 34,
                PACKAGE,
                testedApks = listOf(apk),
                backupServiceProvider = { service },
            )
            .also {
                it.coverage =
                    BackupCoverageCollector(
                        BackupCoverageShell(it.deviceShell, PACKAGE),
                        BackupCoverageConfig(
                            coverageDir = tempDir.root.toPath().resolve("coverage"),
                            testPackageId = "$PACKAGE.test",
                            classPrefix = "com/example/app",
                            classList = null,
                            hasBackupAgent = true,
                            isAgentSupported = true,
                        ),
                        BackupCoverageSession(device.session.scope),
                    )
            }
    }

    @Before
    fun setUp() {
        device.onShell { command ->
            app.answer(command)
                ?: when {
                    command.startsWith("am instrument") -> {
                        // The runner saves the data before the device ends the app.
                        if (!hasOlderRunner) app.addDump()
                        app.pid = null
                        shellOutput(runnerStdout("{}"))
                    }
                    command.startsWith("am force-stop") -> shellOutput().also { app.pid = null }
                    command.startsWith("pm clear") || command.startsWith("pm uninstall") ->
                        shellOutput("Success\n").also { app.clearData() }
                    command.startsWith("pm install") -> shellOutput("Success\n")
                    command == "pm path $PACKAGE" -> shellOutput("package:/data/app/base.apk\n")
                    command.startsWith("cmd package resolve-activity") ->
                        shellOutput("$PACKAGE/.MainActivity\n")
                    command.startsWith("am start") -> shellOutput().also { app.pid = 42 }
                    else -> null
                }
        }
    }

    @Test
    fun deviceActionIsCovered() = runBlocking {
        controller.runOnDevice(ACTION)
        assertNotNull(app.registeredAgent)
        assertEquals(0, savedDumps())

        controller.runOnDevice(ACTION)
        assertEquals(1, savedDumps())
        assertEquals(emptyList(), report.messages)
    }

    /** An older version of the device library doesn't save the data. */
    @Test
    fun deviceActionWithoutDataIsReported() = runBlocking {
        hasOlderRunner = true
        controller.runOnDevice(ACTION)
        controller.stopApp()
        assertTrue("The code that runOnDevice() runs isn't covered" in report.messages.single())
    }

    /** An action that fails can have ended the app before the runner saves the data. */
    @Test
    fun failedDeviceActionWithoutDataIsNotReported() = runBlocking {
        device.onShell { command ->
            app.answer(command)
                ?: if (command.startsWith("am instrument")) shellOutput("Process crashed.")
                else null
        }
        assertIs<BackupActionResult.Failure>(controller.runOnDevice(ACTION))
        controller.stopApp()
        assertEquals(emptyList(), report.messages)
    }

    @Test
    fun launchedAppIsAskedForItsDataBeforeSomethingEndsIt() = runBlocking {
        val steps =
            listOf<Pair<String, suspend () -> Unit>>(
                "am instrument" to { controller.runOnDevice(ACTION) },
                "am start" to { controller.launchApp() },
                "am force-stop" to { controller.stopApp() },
                "am force-stop" to { controller.clearAppData() },
                "pm install" to { controller.installApk(apk) },
                "pm uninstall" to { controller.uninstallApp() },
                "pm uninstall" to { controller.reinstallApp() },
                "bmgr backupnow" to
                    {
                        controller.performBackup(BackupTransportMode.LOCAL, tempDir.root.toPath())
                    },
                // Before the backup service deletes the data of the app.
                "input keyevent KEYCODE_HOME" to
                    {
                        controller.performRestore(tempDir.newFile("archive").toPath())
                    },
            )
        for ((command, step) in steps) {
            controller.launchApp()
            val before = device.commands.size

            step()

            val commands = device.commands.drop(before)
            assertBefore("am unfreeze $PACKAGE; am attach-agent 42 ", command, commands)
        }
        assertEquals(emptyList(), report.messages)
    }

    /** The class scan reads the APK of the app. */
    @Test
    fun appIsNotReplacedOrRemovedDuringTheClassScan() = runTest {
        device.hangOn { "ClassScanner" in it }
        controller.launchApp()
        val steps =
            listOf<suspend () -> Unit>(
                { controller.installApk(apk) },
                { controller.uninstallApp() },
                { controller.reinstallApp() },
            )

        for (step in steps) {
            val start = currentTime
            step()
            assertEquals(30_000, currentTime - start)
        }
    }

    /** The backup service clears the data of the app, and the agent with it, before a restore. */
    @Test
    fun agentIsBackInPlaceWhenTheRestoreStarts() = runBlocking {
        val archive = tempDir.newFile("archive").toPath()
        var hasAgent = false
        service.onRestore = { listener ->
            app.clearData()
            listener.onStep(BackupProgressListener.Step(9, 14, "Restoring $PACKAGE"))
            hasAgent = app.hasAgent
            app.addDump()
        }

        controller.performRestore(archive)
        controller.stopApp()

        assertTrue(hasAgent)
        assertEquals(1, savedDumps())
    }

    @Test
    fun restoreThatDeletesTheAgentIsReported() = runBlocking {
        service.onRestore = { app.clearData() }

        controller.performRestore(tempDir.newFile("archive").toPath())
        controller.stopApp()

        assertTrue("runs in a restore isn't covered" in report.messages.single())
    }

    /** The backup service fails a restore if its listener throws. */
    @Test
    fun restoreGoesOnWithoutTheAgentWhenTheDeviceDoesNotRespond() = runTest {
        val archive = tempDir.newFile("archive").toPath()
        var isRestored = false
        service.onRestore = { listener ->
            device.hangOn { true }
            listener.onStep(BackupProgressListener.Step(9, 14, "Restoring $PACKAGE"))
            device.hangOn { false }
            isRestored = true
        }

        controller.performRestore(archive, timeout = Duration.ofSeconds(10))

        assertTrue(isRestored)
        assertTrue(report.messages.single().endsWith("The device didn't respond within 5s."))
    }

    @Test
    fun backupIsCovered() = runBlocking {
        service.onBackup = { app.addDump() }

        controller.performBackup(BackupTransportMode.DEVICE_TO_DEVICE, tempDir.root.toPath())
        controller.stopApp()

        assertEquals(1, savedDumps())
    }

    /** A device that doesn't respond to the coverage commands must not make a step fail. */
    @Test
    fun coverageDoesNotCountTowardsTheTimeoutOfAStep() = runTest {
        val archive = tempDir.newFile("archive").toPath()
        val timeout = Duration.ofSeconds(1)
        device.hangOn { "run-as " in it }

        val result = controller.runOnDevice(ACTION, timeout = timeout)
        controller.performBackup(
            BackupTransportMode.DEVICE_TO_DEVICE,
            tempDir.root.toPath(),
            timeout,
        )
        controller.performRestore(archive, timeout)

        assertIs<BackupActionResult.Success>(result)
        assertTrue(report.messages.single().endsWith("The device didn't respond within 30s."))
    }

    @Test
    fun actionThatTimesOutIsStoppedWithoutAskingForData() = runTest {
        controller.coverage!!.beforeStart()
        device.hangOn { command ->
            command.startsWith("am instrument").also { if (it) app.pid = 42 }
        }

        controller.runOnDevice(ACTION, timeout = Duration.ofSeconds(1))

        val afterAction =
            device.commands
                .dropWhile { !it.startsWith("am instrument") }
                .drop(1)
                .filter {
                    it.startsWith("am ")
                }
        assertEquals(listOf("am force-stop $PACKAGE"), afterAction)
    }

    /** Asserts that a command that starts with [first] ran before one that starts with [second]. */
    private fun assertBefore(
        first: String,
        second: String,
        commands: List<String> = device.commands,
    ) {
        val firstIndex = commands.indexOfFirst { it.startsWith(first) }
        val secondIndex = commands.indexOfFirst { it.startsWith(second) }
        assertTrue(firstIndex in 0 until secondIndex, "$first, $second: $commands")
    }

    /** Returns how many dumps of the app were saved on the host. */
    private fun savedDumps(): Int =
        tempDir.root.resolve("coverage").walk().count { it.name == "coverage_metadata.pb" }

    /** A backup service that runs [onBackup] and [onRestore] while the app is backed up. */
    private class FakeBackupService : BackupService by mock(BackupService::class.java) {
        var onBackup: suspend () -> Unit = {}
        var onRestore: suspend (listener: BackupProgressListener) -> Unit = {}

        override suspend fun backup(
            serialNumber: String,
            applicationId: String,
            type: BackupType,
            backupFile: Path,
            listener: BackupProgressListener?,
        ): BackupResult {
            onBackup()
            Files.write(backupFile, "archive".toByteArray())
            return BackupResult.Success
        }

        override suspend fun restore(
            serialNumber: String,
            backupFile: Path,
            listener: BackupProgressListener?,
        ): BackupResult {
            onRestore(listener!!)
            return BackupResult.Success
        }
    }

    private companion object {
        const val PACKAGE = "com.example.app"
        const val ACTION = "com.example.app.SomeAction"
    }
}
