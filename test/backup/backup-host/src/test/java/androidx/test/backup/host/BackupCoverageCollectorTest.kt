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

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class BackupCoverageCollectorTest {

    @get:Rule val tempDir = TemporaryFolder()

    @get:Rule val report = CoverageMessages()

    private val device = FakeAdbDevice()
    private val app by lazy {
        FakeCoveredApp(PACKAGE, tempDir.newFolder("device"), device.pushedContents)
    }
    private val collector by lazy { collector() }

    @Before
    fun setUp() {
        device.onShell { app.answer(it) }
    }

    @Test
    fun firstStartSetsUpTheAgent() = runBlocking {
        // An earlier test run left these.
        app.addDump("old", "old")
        app.codeCache.resolve("coverage_agent.so").writeText("old agent")
        app.stagingDir.resolve("cov_0").mkdirs()

        collector.beforeStart()

        assertEquals(AGENT_FILES, app.codeCache.list()!!.toSet())
        assertEquals("arm64 agent", app.codeCache.resolve("coverage_agent.so").readText())
        assertEquals(
            "com/example/app/Foo\n",
            app.codeCache.resolve("coverage_classes.txt").readText(),
        )
        assertEquals(
            "/data/user/0/$PACKAGE/code_cache/coverage_agent.so=$PACKAGE,com/example/app," +
                "/data/user/0/$PACKAGE/code_cache,dump_on_kill",
            app.registeredAgent,
        )
        assertEquals(emptyList(), hostFiles())
        assertEquals(emptyList(), report.messages)
    }

    @Test
    fun appWithoutNativeCodeGetsTheAgentForTheFirstAbiOfTheDevice() = runBlocking {
        app.primaryCpuAbi = "null"

        collector.beforeStart()

        assertEquals("x86 agent", app.codeCache.resolve("coverage_agent.so").readText())
    }

    /** The process of the app has the ABI of the device, which translates its native code. */
    @Test
    fun appForArmGetsTheAgentForX86OnAnX86Device() = runBlocking {
        app.systemProperties["ro.dalvik.vm.isa.arm64"] = "x86"

        collector.beforeStart()

        assertEquals("x86 agent", app.codeCache.resolve("coverage_agent.so").readText())
    }

    @Test
    fun laterStartOnlyTakesOneCommand() = runBlocking {
        collector.beforeStart()
        val before = device.commands.size

        collector.beforeStart()
        app.clearData()
        collector.beforeStart()

        assertEquals(2, device.commands.size - before)
        assertEquals(AGENT_FILES, app.codeCache.list()!!.toSet())
    }

    @Test
    fun saveMovesTheDataToTheHost() = runBlocking {
        collector.beforeStart()
        app.addDump("first hits", "first metadata")
        app.addDump("", "second metadata")
        app.pid = 42
        app.addDump("not", "complete", suffix = ".tmp")

        collector.save()

        assertEquals(
            listOf(
                "run-0001/coverage_hits.pb: first hits",
                "run-0001/coverage_metadata.pb: first metadata",
                "run-0002/coverage_hits.pb: ",
                "run-0002/coverage_metadata.pb: second metadata",
                "run-0003/coverage_hits.pb: hits",
                "run-0003/coverage_metadata.pb: metadata",
            ),
            hostFiles(),
        )
        assertEquals(AGENT_FILES + setOf("cov_pid", "cov_42_3.tmp"), app.codeCache.list()!!.toSet())
        assertEquals(emptyList(), report.messages)
    }

    @Test
    fun saveDoesNotCopyTheAgent() = runBlocking {
        collector.beforeStart()
        app.clearData()

        collector.save()

        assertFalse(app.hasAgent)
    }

    @Test
    fun processThatEndsFirstSavesNothingMore() = runBlocking {
        collector.beforeStart()
        app.addDump()
        app.pid = 42
        app.onDumpRequest = { app.pid = null }

        collector.save()

        assertEquals(2, hostFiles().size)
        assertEquals(emptyList(), report.messages)
    }

    @Test
    fun processThatDoesNotRespondIsReported() = runBlocking {
        collector.beforeStart()
        app.addDump()
        app.pid = 42
        app.onDumpRequest = {}

        collector.save()

        assertEquals(2, hostFiles().size)
        assertEquals(
            listOf(
                "SEVERE: BackupCoverage/SEVERE: Can't collect the code coverage of $PACKAGE on " +
                    "$FAKE_SERIAL: Failed to save the coverage data (exit code 1): " +
                    "The app didn't respond."
            ),
            report.messages,
        )
    }

    @Test
    fun processThatStartedWithoutTheAgentIsNotAskedForData() = runBlocking {
        app.pid = 42
        collector.beforeStart()

        collector.save()
        assertFalse(device.commands.any { "am attach-agent" in it })

        app.pid = 43
        collector.save()
        assertTrue(device.commands.any { "am attach-agent 43 " in it })

        app.pid = null
        val before = device.commands.size
        collector.save()
        assertEquals(1, device.commands.size - before)
    }

    /** The app can write anything to the file, and must not run a command as the shell user. */
    @Test
    fun processIdThatIsNotANumberIsIgnored() = runBlocking {
        collector.beforeStart()
        val command = "1;reboot;"
        tempDir.root.resolve("device/proc/$command").mkdirs()
        app.codeCache.resolve("cov_pid").writeText("$command\n")

        collector.save()

        assertFalse(device.commands.any { "reboot" in it })
        assertEquals(emptyList(), report.messages)
    }

    /** Several calls of a test can run at the same time. */
    @Test
    fun commandsRunOneAtATime() = runTest {
        device.hangOn { true }

        val calls = List(2) { launch { collector.beforeStart() } }
        runCurrent()
        assertEquals(1, device.runningCommands.size)
        calls.joinAll()

        // The wait for the other call counts towards the time limit.
        assertEquals(30.seconds.inWholeMilliseconds, currentTime)
    }

    @Test
    fun dataStaysOnTheDeviceUntilAllOfItCanBeRead() = runBlocking {
        collector.beforeStart()
        app.addDump()
        app.addDump()
        val metadata = app.codeCache.resolve("cov_null_2/coverage_metadata.pb")
        metadata.delete()

        collector.save()

        assertEquals(emptyList(), hostFiles())
        assertEquals(
            listOf(
                "SEVERE: BackupCoverage/SEVERE: Can't collect the code coverage of $PACKAGE on " +
                    "$FAKE_SERIAL: Failed to collect the coverage data (exit code 1)"
            ),
            report.messages,
        )

        metadata.writeText("metadata")
        collector.save()
        assertEquals(4, hostFiles().size)
    }

    @Test
    fun dataStaysOnTheDeviceIfTheAgentCannotBeCopied() = runBlocking {
        collector.beforeStart()
        app.clearData()
        app.addDump()
        app.stagingDir.deleteRecursively()

        collector.beforeStart()
        assertEquals(emptyList(), hostFiles())
        assertEquals(1, report.messages.size)

        collector.save()
        assertEquals(2, hostFiles().size)
    }

    @Test
    fun saveDoesNotTouchTheFilesOfAnotherTestProcess() = runBlocking {
        val other = coverageDir().resolve("127.0.0.1_6520/run-0001").also(Files::createDirectories)
        Files.write(other.resolve("coverage_hits.pb"), "other".toByteArray())
        val device = FakeAdbDevice("127.0.0.1:6520").apply { onShell { app.answer(it) } }
        val collector = collector(device)
        collector.beforeStart()
        app.addDump()

        collector.save()

        assertEquals(
            listOf(
                "run-0001/coverage_hits.pb: other",
                "run-0002/coverage_hits.pb: hits",
                "run-0002/coverage_metadata.pb: metadata",
            ),
            hostFiles("127.0.0.1_6520"),
        )
    }

    @Test
    fun saveBeforeTheFirstStartDoesNothing() = runBlocking {
        collector.save()
        collector.close()

        assertEquals(emptyList(), device.commands)
    }

    @Test
    fun actionWithoutDataIsReported() = runBlocking {
        collector.beforeStart()
        app.addDump()
        collector.afterAction()
        collector.save()
        assertEquals(emptyList(), report.messages)

        collector.save()
        assertEquals(emptyList(), report.messages)

        app.pid = 42
        collector.afterAction()
        collector.save()
        assertEquals(emptyList(), report.messages)

        app.pid = null
        collector.afterAction()
        collector.save()
        val message = report.messages.single()
        assertTrue(
            message.startsWith(
                "SEVERE: BackupCoverage/SEVERE: The code that runOnDevice() runs isn't covered " +
                    "on $FAKE_SERIAL, because $PACKAGE didn't save the coverage data."
            ),
            message,
        )
        // The Android Gradle Plugin only shows this much of it.
        assertTrue(message.length < 500, "${message.length}")
    }

    @Test
    fun restoreThatDeletesTheAgentIsReportedForAnAppWithABackupAgent() = runBlocking {
        collector.beforeStart()
        app.clearData()
        collector.afterRestore()
        collector.save()
        assertEquals(emptyList(), report.messages)

        val collectorForBackupAgent = collector(hasBackupAgent = true)
        collectorForBackupAgent.beforeStart()
        app.clearData()
        app.addDump()
        collectorForBackupAgent.afterRestore()
        collectorForBackupAgent.save()
        assertEquals(emptyList(), report.messages)

        // With the agent in place, a restore without data just ran no code of the app.
        collectorForBackupAgent.beforeStart()
        collectorForBackupAgent.afterRestore()
        collectorForBackupAgent.save()
        app.clearData()
        collectorForBackupAgent.save()
        assertEquals(emptyList(), report.messages)

        collectorForBackupAgent.afterRestore()
        collectorForBackupAgent.save()
        assertEquals(
            listOf(
                "WARNING: BackupCoverage/WARNING: The code that $PACKAGE runs in a restore isn't " +
                    "covered on $FAKE_SERIAL, because Android deleted the data of the app, and " +
                    "the coverage agent with it, at the start of the restore."
            ),
            report.messages,
        )
    }

    @Test
    fun closeSavesTheCodeThatCanBeCovered() = runBlocking {
        collector.beforeStart()

        collector.close()

        assertEquals(
            listOf(
                "run-0001/coverage_hits.pb: no hits",
                "run-0001/coverage_metadata.pb: all classes",
            ),
            hostFiles(),
        )
        val staging = "/data/local/tmp/backup_coverage_$PACKAGE"
        assertEquals(
            "/data/app/$PACKAGE.test/base.apk:/data/app/$PACKAGE.test/split.apk " +
                "/ com.android.tools.coverage.ClassScanner $staging com/example/app " +
                "$staging/cov_0 /data/app/$PACKAGE/base.apk",
            app.classScan,
        )
        assertEquals(emptyList(), report.messages)
    }

    @Test
    fun scannerHasTheAbiOfTheAgent() = runBlocking {
        app.primaryCpuAbi = "x86"

        collector.beforeStart()

        assertTrue(app.classScan!!.endsWith(" in 32 bits"))
    }

    @Test
    fun closeReportsAFailedScan() = runBlocking {
        app.classScanFailure = "java.io.FileNotFoundException: base.apk"
        collector.beforeStart()
        app.addDump()

        collector.close()

        assertEquals(2, hostFiles().size)
        assertEquals(
            listOf(
                "SEVERE: BackupCoverage/SEVERE: Can't collect the code coverage of $PACKAGE on " +
                    "$FAKE_SERIAL: Failed to scan the classes of the app (exit code 1): " +
                    "java.io.FileNotFoundException: base.apk"
            ),
            report.messages,
        )
    }

    /** The scan needs the APK of the app. */
    @Test
    fun beforeUninstallWaitsForTheScan() = runTest {
        device.hangOn { "ClassScanner" in it }
        collector.beforeStart()

        assertNotNull(withTimeoutOrNull(1.seconds) { collector.save() })
        assertNull(withTimeoutOrNull(29.seconds) { collector.beforeUninstall() })
        assertNotNull(withTimeoutOrNull(31.seconds) { collector.beforeUninstall() })
    }

    @Test
    fun appThatIsNotInstalledIsLeftAlone() = runBlocking {
        app.uninstall()

        collector.beforeStart()
        collector.close()

        assertFalse(app.stagingDir.exists())
        assertEquals(emptyList(), report.messages)
    }

    @Test
    fun appThatIsUninstalledLaterIsLeftAlone() = runBlocking {
        collector.beforeStart()
        app.uninstall()

        collector.beforeStart()
        collector.save()

        assertEquals(emptyList(), report.messages)
    }

    @Test
    fun appThatIsNotDebuggableIsReportedOnce() = runBlocking {
        app.isDebuggable = false

        collector.beforeStart()
        collector.beforeStart()

        assertFalse(app.stagingDir.exists())
        // The Android Gradle Plugin looks for this text.
        assertEquals(
            listOf(
                "WARNING: BackupCoverage/WARNING: Cannot collect code coverage because tested " +
                    "package '$PACKAGE' is not debuggable."
            ),
            report.messages,
        )
    }

    @Test
    fun testApkWithoutTheAgentIsReported() = runBlocking {
        app.primaryCpuAbi = "x86_64"

        collector.beforeStart()

        assertNull(app.registeredAgent)
        val message = report.messages.single()
        assertTrue(
            message.startsWith(
                "SEVERE: BackupCoverage/SEVERE: Can't collect the code coverage of $PACKAGE on " +
                    "$FAKE_SERIAL: Failed to set up the coverage agent (exit code 1): "
            ),
            message,
        )
        assertTrue(
            "$PACKAGE.test has no lib/x86_64/coverage_agent.so. Check the abiFilters" in message,
            message,
        )
    }

    /** Code coverage must not make a test fail or hang. */
    @Test
    fun failuresOfTheDeviceAreOnlyReported() = runTest {
        device.onShell { throw IOException("device\noffline") }
        collector.beforeStart()
        assertEquals(
            "SEVERE: BackupCoverage/SEVERE: Can't collect the code coverage of $PACKAGE on " +
                "$FAKE_SERIAL: device offline",
            report.messages.single(),
        )

        device.hangOn { true }
        collector.beforeStart()
        assertTrue(report.messages.last().endsWith(": The device didn't respond within 30s."))
    }

    @Test
    fun cancellationOfTheTestIsNotAFailure() = runTest {
        device.hangOn { true }

        assertFailsWith<TimeoutCancellationException> {
            withTimeout(1.seconds) { collector.beforeStart() }
        }

        assertEquals(emptyList(), report.messages)
    }

    private fun collector(
        device: FakeAdbDevice = this.device,
        hasBackupAgent: Boolean = false,
    ) =
        BackupCoverageCollector(
            BackupCoverageShell(
                BackupDeviceShell(device.session, device.serialNumber),
                PACKAGE,
            ),
            BackupCoverageConfig(
                coverageDir = coverageDir(),
                testPackageId = "$PACKAGE.test",
                classPrefix = "com/example/app",
                classList =
                    tempDir.root.toPath().resolve("classes.txt").also {
                        Files.write(it, "com/example/app/Foo\n".toByteArray())
                    },
                hasBackupAgent = hasBackupAgent,
                isAgentSupported = true,
            ),
            BackupCoverageSession(device.session.scope),
        )

    private fun coverageDir(): Path = tempDir.root.toPath().resolve("coverage")

    /** Returns the coverage files of the device on the host, as `<path>: <content>`. */
    private fun hostFiles(serialNumber: String = FAKE_SERIAL): List<String> {
        val dir = coverageDir().resolve(serialNumber).toFile()
        return dir.walk()
            .filter { it.isFile }
            .map { "${it.relativeTo(dir).invariantSeparatorsPath}: ${it.readText()}" }
            .sorted()
            .toList()
    }

    private companion object {
        const val PACKAGE = "com.example.app"

        val AGENT_FILES = setOf("coverage_agent.so", "coverage_classes.txt")
    }
}
