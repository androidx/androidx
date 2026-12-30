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
import java.util.Properties
import java.util.logging.Level
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupCoverageSessionTest {

    @get:Rule val tempDir = TemporaryFolder()

    @get:Rule val report = CoverageMessages()

    private val session = BackupCoverageSession(CoroutineScope(Dispatchers.Unconfined))

    private val properties by lazy {
        Properties().apply {
            setProperty("com.android.agp.test.COVERAGE_TYPE", "ON_THE_FLY")
            setProperty("com.android.junit.engine.tested.application.id", PACKAGE)
            setProperty(
                "com.android.junit.engine.coverage.dir",
                tempDir.root.resolve("coverage").path,
            )
            setProperty("android-test.test-package-id", "$PACKAGE.test")
            setProperty("com.android.tools.coverage.dumpOnKill", "true")
        }
    }

    @After
    fun closeSession() {
        session.close()
    }

    @Test
    fun collectorIsSharedByTheTestsOnADevice() {
        val device = Device("first")
        val collector = assertNotNull(collectorFor(device))

        assertSame(collector, collectorFor(device))
        assertTrue(collector !== collectorFor(Device("second")))
        assertNull(collectorFor(device, applicationId = "com.example.other"))
        assertEquals(emptyList(), device.adb.commands)
    }

    @Test
    fun withoutThePluginThereIsNoCollectorAndNoCommand() {
        properties.clear()
        val device = Device("first")

        assertNull(collectorFor(device))
        session.close()

        assertEquals(emptyList(), device.adb.commands)
    }

    @Test
    fun runWithoutCoverageRemovesTheAgentOfAnEarlierRunOnce() {
        val devices = listOf(Device("first"), Device("second"))
        for (device in devices) runBlocking { collectorFor(device)!!.beforeStart() }
        properties.setProperty("com.android.agp.test.COVERAGE_TYPE", "NONE")

        for (device in devices) {
            val before = device.adb.commands.size

            assertNull(collectorFor(device))
            assertNull(collectorFor(device))

            assertFalse(device.app.stagingDir.exists())
            assertFalse(device.app.hasAgent)
            assertNull(device.app.registeredAgent)
            assertEquals(1, device.adb.commands.size - before)
        }
    }

    /** Another tool can have set an agent of its own for the app. */
    @Test
    fun runWithoutCoverageLeavesAnotherAgentAlone() {
        properties.setProperty("com.android.agp.test.COVERAGE_TYPE", "NONE")
        val device = Device("first")
        device.app.registeredAgent = "other_agent.so"

        assertNull(collectorFor(device))

        assertEquals("other_agent.so", device.app.registeredAgent)
    }

    @Test
    fun agentThatIsTooOldIsReported() {
        properties.remove("com.android.tools.coverage.dumpOnKill")
        val device = Device("first")

        assertNull(collectorFor(device))
        assertNull(collectorFor(device))

        assertEquals(emptyList(), device.adb.commands)
        assertEquals(
            listOf(
                "SEVERE: BackupCoverage/SEVERE: Can't collect the code coverage of $PACKAGE, " +
                    "because the coverage agent is too old for backup tests. Update the Android " +
                    "Gradle Plugin, or the agent if the build sets its version."
            ),
            report.messages,
        )
    }

    @Test
    fun closeSavesTheDataAndRemovesTheAgentOfEachDevice() {
        val devices = listOf(Device("first"), Device("second"))
        for (device in devices) {
            runBlocking { collectorFor(device)!!.beforeStart() }
            device.app.pid = 42
        }

        session.close()

        for (device in devices) {
            assertTrue(device.adb.commands.any { "am attach-agent 42 " in it })
            assertFalse(device.app.stagingDir.exists())
            assertFalse(device.app.hasAgent)
            assertNull(device.app.registeredAgent)
        }
        assertFalse(Runtime.getRuntime().removeShutdownHook(session.shutdownHook))
        assertEquals(emptyList(), report.messages)
    }

    /** The test process can end without closing the session. */
    @Test
    fun shutdownHookRemovesTheAgent() {
        val device = Device("first")
        runBlocking { collectorFor(device)!!.beforeStart() }

        session.shutdownHook.run()

        assertFalse(device.app.stagingDir.exists())
        assertFalse(device.app.hasAgent)
        assertNull(device.app.registeredAgent)
        assertTrue(Runtime.getRuntime().removeShutdownHook(session.shutdownHook))
    }

    /** The app is the same on all devices. */
    @Test
    fun oneDeviceScansTheClassesOfTheApp() {
        val devices = listOf(Device("first"), Device("second"), Device("third"))
        devices[0].app.uninstall()

        for (device in devices) runBlocking { collectorFor(device)!!.beforeStart() }

        assertEquals(listOf(false, true, false), devices.map { it.app.classScan != null })
    }

    /** An exception would fail the test run. */
    @Test
    fun closeOnlyReportsTheFailuresOfADevice() {
        val device = Device("first")
        runBlocking { collectorFor(device)!!.beforeStart() }
        device.adb.onShell { throw IOException("device offline") }

        session.close()

        assertEquals(2, report.messages.size)
        assertTrue(report.messages.all { it.endsWith(": device offline") }, "${report.messages}")
    }

    @Test
    fun closeReportsAnAgentThatCannotBeRemoved() {
        val device = Device("first")
        collectorFor(device)
        device.adb.onShell { command ->
            if (command.startsWith("if [ -d ")) shellOutput(stderr = "am failed", exitCode = 1)
            else device.app.answer(command)
        }

        session.close()

        assertEquals(
            listOf(
                "WARNING: BackupCoverage/WARNING: Can't remove the coverage agent from $PACKAGE " +
                    "on first, which the next test run tries again: Failed to remove the " +
                    "coverage agent (exit code 1): am failed"
            ),
            report.messages,
        )
    }

    @Test
    fun reportLogsEachMessageOnceOnALineOfItsOwn() {
        session.report(Level.SEVERE, "No agent:\n\tnot installed")
        session.report(Level.SEVERE, "No agent:\n\tnot installed")
        session.report(Level.WARNING, "Older runner")

        assertEquals(
            listOf(
                "SEVERE: BackupCoverage/SEVERE: No agent: not installed",
                "WARNING: BackupCoverage/WARNING: Older runner",
            ),
            report.messages,
        )
    }

    private fun collectorFor(device: Device, applicationId: String = PACKAGE) =
        session.collectorFor(
            BackupDeviceShell(device.adb.session, device.adb.serialNumber),
            applicationId,
            properties,
        )

    private inner class Device(serialNumber: String) {
        val app = FakeCoveredApp(PACKAGE, tempDir.newFolder(serialNumber))
        val adb = FakeAdbDevice(serialNumber).apply { onShell { app.answer(it) } }
    }

    private companion object {
        const val PACKAGE = "com.example.app"
    }
}
