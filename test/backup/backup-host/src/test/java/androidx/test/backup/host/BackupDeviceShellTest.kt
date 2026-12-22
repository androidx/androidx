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

import androidx.test.backup.host.BackupDeviceShell.Companion.quote
import androidx.test.backup.host.BackupDeviceShell.Companion.quoteIfNeeded
import com.android.adblib.ShellCommandOutput
import java.io.IOException
import java.time.Duration
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class BackupDeviceShellTest {

    @get:Rule val tempFolder = TemporaryFolder()

    private val device = FakeAdbDevice()
    private val shell = BackupDeviceShell(device.session, FAKE_SERIAL)

    @Test
    fun quoteWrapsInSingleQuotesSoTheShellExpandsNothing() {
        assertEquals("'plain'", quote("plain"))
        assertEquals("''", quote(""))
        assertEquals("'\$HOME `id` \\ \"x\"'", quote("\$HOME `id` \\ \"x\""))
        assertEquals("""'O'\''Brian'""", quote("O'Brian"))
    }

    @Test
    fun quoteIfNeededLeavesShellSafeTokensBare() {
        assertEquals("com.example.app", quoteIfNeeded("com.example.app"))
        assertEquals("-r", quoteIfNeeded("-r"))
        assertEquals("--user=10", quoteIfNeeded("--user=10"))
        assertEquals("/data/local/tmp/a_b", quoteIfNeeded("/data/local/tmp/a_b"))
    }

    @Test
    fun quoteIfNeededQuotesEmptyAndUnsafeTokens() {
        assertEquals("''", quoteIfNeeded(""))
        assertEquals("'a b'", quoteIfNeeded("a b"))
        assertEquals("'danger;key\$1'", quoteIfNeeded("danger;key\$1"))
        assertEquals("'Outer\$Inner'", quoteIfNeeded("Outer\$Inner"))
    }

    @Test
    fun execReturnsTheCommandOutput() = runBlocking {
        device.onShell { shellOutput(stdout = "out", stderr = "err", exitCode = 3) }

        val output = shell.exec("echo hi")

        assertEquals(listOf("echo hi"), device.commands)
        assertEquals("out", output.stdout)
        assertEquals("err", output.stderr)
        assertEquals(3, output.exitCode)
    }

    /** Some tools take their time to exit after their last line, which tells all there is. */
    @Test
    fun execWithALastLineReturnsOnThatLineWithoutWaitingForTheCommandToExit() = runTest {
        device.onShell {
            shellOutput(stdout = "Running\nResult: 1\nBye\n", stderr = "warning\n")
        }
        device.lingerOn { true }

        val output = withTimeout(10.seconds) { shell.exec("tool", Regex("Result: \\d")) }

        assertEquals(listOf("tool"), device.commands)
        assertEquals("Running\nResult: 1", output.stdout)
        assertEquals("warning", output.stderr)
        assertEquals(0, output.exitCode)
        assertEquals(emptyList(), device.runningCommands)
    }

    @Test
    fun execWithALastLineReturnsTheWholeOutputOfACommandThatExitsWithoutThatLine() = runBlocking {
        for (expected in
            listOf(
                shellOutput(stdout = "Running\nError\n", stderr = "warning\n", exitCode = 3),
                shellOutput(stdout = "Running\nError", stderr = "warning"),
                shellOutput(),
            )) {
            device.onShell { expected }

            val output = shell.exec("tool", Regex("Result: \\d"))

            assertEquals(expected.stdout, output.stdout)
            assertEquals(expected.stderr, output.stderr)
            assertEquals(expected.exitCode, output.exitCode)
        }
    }

    @Test
    fun execWithALastLineGoesOnAfterALineThatOnlyHoldsAMatch() = runBlocking {
        device.onShell { shellOutput("not done\ndone, almost\ndone\nBye\n") }

        val output = shell.exec("tool", Regex("done"))

        assertEquals("not done\ndone, almost\ndone", output.stdout)
    }

    /** A caller that stops waiting, such as on a timeout, must not leave the command running. */
    @Test
    fun execWithALastLineEndsTheCommandWhenItIsCancelled() = runTest {
        device.onShell { shellOutput("Running\n") }
        device.lingerOn { true }

        val output = withTimeoutOrNull(100.milliseconds) { shell.exec("tool", Regex("Result")) }

        assertNull(output)
        assertEquals(100L, currentTime)
        assertEquals(listOf("tool"), device.commands)
        assertEquals(emptyList(), device.runningCommands)
    }

    @Test
    fun execAddressesOnlyTheShellsOwnDevice() {
        val otherShell = BackupDeviceShell(device.session, "other-serial")

        assertFailsWith<AssertionError> { runBlocking { otherShell.exec("echo hi") } }
        assertEquals(emptyList<String>(), device.commands)
    }

    @Test
    fun execTimesOutWithCommandAndDeviceSerialInMessage() = runTest {
        val shortShell =
            BackupDeviceShell(device.session, FAKE_SERIAL, defaultCommandTimeout = 100.milliseconds)
        device.hangOn { it == "pm clear com.example.app" }

        val e = assertFailsWith<IOException> { shortShell.exec("pm clear com.example.app") }

        assertEquals(
            "Command 'pm clear com.example.app' on $FAKE_SERIAL timed out after 100ms",
            e.message,
        )
        assertEquals(100L, currentTime)
        assertEquals(emptyList(), device.runningCommands)
    }

    @Test
    fun execWithLastLineTimesOutWithCommandAndDeviceSerialInMessage() = runTest {
        val shortShell =
            BackupDeviceShell(device.session, FAKE_SERIAL, defaultCommandTimeout = 100.milliseconds)
        device.hangOn { it == "bmgr backupnow @pm@ com.example.app" }

        val e =
            assertFailsWith<IOException> {
                shortShell.exec("bmgr backupnow @pm@ com.example.app", Regex("done"))
            }

        assertEquals(
            "Command 'bmgr backupnow @pm@ com.example.app' on $FAKE_SERIAL timed out after 100ms",
            e.message,
        )
        assertEquals(100L, currentTime)
        assertEquals(emptyList(), device.runningCommands)
    }

    @Test
    fun pullFileAndPushFileTimeOutWithPathAndDeviceSerialInMessage() = runTest {
        val shortShell =
            BackupDeviceShell(device.session, FAKE_SERIAL, defaultCommandTimeout = 100.milliseconds)
        device.hangOnTransfer { true }
        val hostFile = tempFolder.newFile("sample.bin").toPath()

        val pullError =
            assertFailsWith<IOException> {
                shortShell.pullFile("/data/local/tmp/out.json", hostFile)
            }
        assertEquals(
            "Command 'pull /data/local/tmp/out.json' on $FAKE_SERIAL timed out after 100ms",
            pullError.message,
        )

        val pushError =
            assertFailsWith<IOException> {
                shortShell.pushFile(hostFile, "/data/local/tmp/in.json")
            }
        assertEquals(
            "Command 'push /data/local/tmp/in.json' on $FAKE_SERIAL timed out after 100ms",
            pushError.message,
        )
        assertEquals(200L, currentTime)
    }

    @Test
    fun instrumentUsesCallerSuppliedTimeout() = runTest {
        val shortShell =
            BackupDeviceShell(device.session, FAKE_SERIAL, defaultCommandTimeout = 50.milliseconds)
        device.hangOn { it.startsWith("am instrument") }

        val start = currentTime
        val e =
            assertFailsWith<IOException> {
                shortShell.instrument(
                    "com.example.app.test/Runner",
                    mapOf("actionClass" to "com.example.A"),
                    timeout = 250.milliseconds,
                )
            }

        assertTrue(e.message.orEmpty().contains("am instrument -w"), e.message)
        assertTrue(e.message.orEmpty().contains(FAKE_SERIAL), e.message)
        assertTrue(e.message.orEmpty().contains("250ms"), e.message)
        assertEquals(250L, currentTime - start)
    }

    @Test
    fun installPackageUsesInstallTimeoutRatherThanDefaultCommandTimeout() = runTest {
        val shortShell =
            BackupDeviceShell(
                device.session,
                FAKE_SERIAL,
                defaultCommandTimeout = 50.milliseconds,
                installTimeout = 250.milliseconds,
            )
        device.hangOn { it.startsWith("pm install") }
        val apk = tempFolder.newFile("app.apk").toPath()

        val start = currentTime
        val e = assertFailsWith<IOException> { shortShell.installPackage(apk, listOf("-r")) }

        assertTrue(e.message.orEmpty().contains("pm install -r"), e.message)
        assertTrue(e.message.orEmpty().contains(FAKE_SERIAL), e.message)
        assertTrue(e.message.orEmpty().contains("250ms"), e.message)
        assertEquals(250L, currentTime - start)
    }

    @Test
    fun pullFileWritesTheDeviceFileToTheHost() = runBlocking {
        device.onPull { "content of $it" }
        val hostFile = tempFolder.root.toPath().resolve("pulled.txt")

        shell.pullFile("/sdcard/a.txt", hostFile)

        assertEquals(listOf("/sdcard/a.txt"), device.pulledPaths)
        assertEquals("content of /sdcard/a.txt", hostFile.toFile().readText())
    }

    @Test
    fun removeFileQuotesThePathAndEndsOptions() = runBlocking {
        shell.removeFile("/data/local/tmp/-odd \$name'.json")

        assertEquals(
            listOf("""rm -f -- '/data/local/tmp/-odd ${'$'}name'\''.json'"""),
            device.commands,
        )
    }

    @Test
    fun instrumentQuotesEveryValueAndOnlyUnsafeKeys() = runBlocking {
        device.onShell { shellOutput(stdout = "runner output") }

        val stdout =
            shell.instrument(
                "com.example.app.test/androidx.test.backup.BackupRestoreTestRunner",
                linkedMapOf(
                    "actionClass" to "com.example.My\$Action",
                    "value" to "`whoami` \$(id)",
                    "danger;key" to "v",
                    "" to "empty key",
                ),
            )

        assertEquals("runner output", stdout)
        assertEquals(
            listOf(
                "am instrument -w" +
                    " -e actionClass 'com.example.My\$Action'" +
                    " -e value '`whoami` \$(id)'" +
                    " -e 'danger;key' 'v'" +
                    " -e '' 'empty key'" +
                    " com.example.app.test/androidx.test.backup.BackupRestoreTestRunner"
            ),
            device.commands,
        )
    }

    @Test
    fun instrumentRunsTheCommandThatInstrumentCommandBuilds() = runBlocking {
        val args = linkedMapOf("actionClass" to "com.example.MyAction", "key" to "it's")

        shell.instrument("com.example.app.test/Runner", args)

        assertEquals(
            listOf(BackupDeviceShell.instrumentCommand("com.example.app.test/Runner", args)),
            device.commands,
        )
    }

    @Test
    fun pushFileGivesTheFileTheModeItIsAskedFor() = runBlocking {
        val hostFile = tempFolder.newFile("args.json").toPath()
        hostFile.toFile().writeText("{}")

        shell.pushFile(hostFile, "/data/local/tmp/a.json", BackupDeviceShell.SHELL_ONLY_FILE_MODE)
        shell.pushFile(hostFile, "/data/local/tmp/b.apk")

        assertEquals("{}", device.pushedContents["/data/local/tmp/a.json"])
        assertEquals(384, device.pushedModes.getValue("/data/local/tmp/a.json").modeBits)
        // Readable by every user, as the package manager needs for an APK.
        assertEquals(511, device.pushedModes.getValue("/data/local/tmp/b.apk").modeBits)
    }

    @Test
    fun startActivityTargetsTheComponentWhenGiven() = runBlocking {
        shell.startActivity(
            action = BackupDeviceShell.ACTION_MAIN,
            category = BackupDeviceShell.CATEGORY_LAUNCHER,
            component = "com.example.app/.Main\$Inner",
            packageName = "com.example.app",
            stringExtras = emptyMap(),
        )

        assertEquals(
            listOf(
                "am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER" +
                    " -n 'com.example.app/.Main\$Inner'"
            ),
            device.commands,
        )
    }

    @Test
    fun startActivityResolvesWithinThePackageWithoutAComponent() = runBlocking {
        shell.startActivity(
            action = "com.example.CUSTOM",
            category = null,
            component = null,
            packageName = "com.example.app",
            stringExtras = emptyMap(),
        )

        assertEquals(
            listOf("am start -W -a com.example.CUSTOM -p com.example.app"),
            device.commands,
        )
    }

    @Test
    fun startActivityQuotesExtras() = runBlocking {
        shell.startActivity(
            action = "android.intent.action.VIEW",
            category = null,
            component = null,
            packageName = "com.example.app",
            stringExtras =
                linkedMapOf(
                    "name" to "O'Brian",
                    "danger;cmd" to "'; rm -rf /; '",
                    "" to "empty_key_val",
                ),
        )

        assertEquals(
            "am start -W -a android.intent.action.VIEW -p com.example.app" +
                """ --es name 'O'\''Brian'""" +
                """ --es 'danger;cmd' ''\''; rm -rf /; '\'''""" +
                " --es '' 'empty_key_val'",
            device.commands.single(),
        )
    }

    @Test
    fun startActivityThrowsWhenTheActivityDoesNotExist() {
        // `am start -W` exits with 0 here.
        val stdout =
            "Starting: Intent { act=android.intent.action.MAIN cmp=com.example.app/.Missing }\n" +
                "Error type 3\n" +
                "Error: Activity class {com.example.app/com.example.app.Missing} does not exist.\n"
        device.onShell { shellOutput(stdout = stdout) }

        val e =
            assertFailsWith<IOException> {
                runBlocking { startMainActivity("com.example.app/.Missing") }
            }

        assertEquals(
            "Failed to start com.example.app/.Missing (exit code 0): ${stdout.trim()}",
            e.message,
        )
    }

    @Test
    fun startActivityThrowsWhenTheIntentDoesNotResolve() {
        val stdout =
            "Starting: Intent { act=android.intent.action.MAIN pkg=com.example.app }\n" +
                "Error: Activity not started, unable to resolve Intent " +
                "{ act=android.intent.action.MAIN flg=0x10000000 pkg=com.example.app }\n"
        device.onShell { shellOutput(stdout = stdout) }

        val e = assertFailsWith<IOException> { runBlocking { startMainActivity(component = null) } }

        assertEquals("Failed to start com.example.app (exit code 0): ${stdout.trim()}", e.message)
    }

    @Test
    fun startActivityThrowsWhenAmStartFails() {
        val stdout = "Starting: Intent { cmp=com.example.app/.Private }\n"
        val stderr =
            "\nException occurred while executing 'start':\n" +
                "java.lang.SecurityException: Permission Denial: starting Intent " +
                "{ cmp=com.example.app/.Private } not exported from uid 10123\n"
        device.onShell { shellOutput(stdout = stdout, stderr = stderr, exitCode = 255) }

        val e =
            assertFailsWith<IOException> {
                runBlocking { startMainActivity("com.example.app/.Private") }
            }

        assertEquals(
            "Failed to start com.example.app/.Private (exit code 255): " +
                "${stderr.trim()} ${stdout.trim()}",
            e.message,
        )
    }

    @Test
    fun startActivityAcceptsAnActivityThatIsAlreadyRunning() = runBlocking {
        device.onShell {
            shellOutput(
                stdout =
                    "Starting: Intent { act=android.intent.action.MAIN cmp=com.example.app/.Main }\n" +
                        "Warning: Activity not started, its current task has been brought to " +
                        "the front\n" +
                        "Status: ok\n" +
                        "LaunchState: HOT\n" +
                        "Activity: com.example.app/.Main\n" +
                        "TotalTime: 923\n" +
                        "WaitTime: 925\n" +
                        "Complete\n"
            )
        }

        startMainActivity("com.example.app/.Main")

        assertEquals(1, device.commands.size)
    }

    @Test
    fun resolveLauncherActivitySkipsTheOtherResolveFields() = runBlocking {
        device.onShell {
            shellOutput(RESOLVE_OUTPUT_PREFIX + "com.example.app/.ui.Main\$Launcher\n")
        }

        assertEquals(
            "com.example.app/.ui.Main\$Launcher",
            shell.resolveLauncherActivity("com.example.app"),
        )
        assertEquals(
            listOf(
                "cmd package resolve-activity --brief -c android.intent.category.LAUNCHER " +
                    "com.example.app"
            ),
            device.commands,
        )
    }

    @Test
    fun resolveLauncherActivityReturnsNullWithoutALauncher() = runBlocking {
        device.onShell { shellOutput("No activity found\n") }

        assertNull(shell.resolveLauncherActivity("com.example.app"))
    }

    /** `pm` shortens a class in the instrumentation's own package to `.<name>`. */
    @Test
    fun listInstrumentationsReturnsFullyQualifiedComponentsForTheTarget() = runBlocking {
        device.onShell {
            shellOutput(
                "instrumentation:com.example.app.test/androidx.test.backup.BackupRestoreTestRunner" +
                    " (target=com.example.app)\n" +
                    "instrumentation:com.example.tests/.Runner (target=com.example.app)\n" +
                    "instrumentation:com.other.test/.Runner (target=com.other)\n"
            )
        }

        assertEquals(
            listOf(
                "com.example.app.test/androidx.test.backup.BackupRestoreTestRunner",
                "com.example.tests/com.example.tests.Runner",
            ),
            shell.listInstrumentations("com.example.app"),
        )
        assertEquals(listOf("pm list instrumentation com.example.app"), device.commands)
    }

    @Test
    fun listInstrumentationsReturnsNothingWhenNoneIsInstalled() = runBlocking {
        assertEquals(emptyList(), shell.listInstrumentations("com.example.app"))
    }

    @Test
    fun listPackagePathsReturnsTheSortedLinesOfThePackagesThatMatchTheFilter() = runBlocking {
        val app = "package:/data/app/~~bW9Kg==/com.example.app-aXd2Q==/base.apk=com.example.app"
        val testApk =
            "package:/data/app/~~Zr3Fq==/com.example.app.test-Qm1Lp==/base.apk=com.example.app.test"
        device.onShell { shellOutput("$app\n$testApk\n") }

        assertEquals(listOf(testApk, app), shell.listPackagePaths("com.example.app"))
        assertEquals(listOf("pm list packages -f com.example.app"), device.commands)
    }

    @Test
    fun listPackagePathsReturnsNothingWhenNoPackageMatches() = runBlocking {
        device.onShell { shellOutput() }

        assertEquals(emptyList(), shell.listPackagePaths("com.example.app"))
    }

    /** The package manager lists every package whose name contains the one asked for. */
    @Test
    fun packageVersionCodeReturnsTheVersionCodeOfTheExactPackage() = runBlocking {
        device.onShell {
            shellOutput(
                "package:com.google.android.gms.supervision versionCode:106632\n" +
                    "package:com.google.android.gms versionCode:263933038\n"
            )
        }

        assertEquals(263933038L, shell.packageVersionCode("com.google.android.gms"))
        assertEquals(
            listOf("pm list packages --show-versioncode com.google.android.gms"),
            device.commands,
        )
    }

    @Test
    fun packageVersionCodeReturnsNullWhenThePackageIsNotInstalled() = runBlocking {
        device.onShell {
            shellOutput("package:com.google.android.gms.supervision versionCode:106632\n")
        }

        assertNull(shell.packageVersionCode("com.google.android.gms"))
    }

    @Test
    fun getPropertyReturnsTheValueOfTheProperty() = runBlocking {
        device.onShell { shellOutput("1\n") }

        assertEquals("1", shell.getProperty("ro.build.version.sdk_minor"))
        assertEquals(listOf("getprop ro.build.version.sdk_minor"), device.commands)
    }

    /** `getprop` prints an empty line for a property that is not set. */
    @Test
    fun getPropertyReturnsNullForAPropertyThatIsNotSet() = runBlocking {
        device.onShell { shellOutput("\n") }

        assertNull(shell.getProperty("ro.build.version.sdk_minor"))
    }

    @Test
    fun waitForBootCompletedReturnsAtOnceWhenAlreadyBooted() = runTest {
        device.onShell { if (it == "getprop sys.boot_completed") shellOutput("1\n") else null }
        val testShell = shellWithTestClock()

        testShell.waitForBootCompleted(timeout = 1.seconds, pollInterval = 50.milliseconds)

        assertEquals(listOf("getprop sys.boot_completed"), device.commands)
        assertEquals(0L, currentTime)
    }

    @Test
    fun waitForBootCompletedPollsUntilPropertyBecomesOne() = runTest {
        var polls = 0
        device.onShell { command ->
            if (command == "getprop sys.boot_completed") {
                when (++polls) {
                    1 -> shellOutput("\n")
                    2 -> shellOutput("0\n")
                    else -> shellOutput("1\n")
                }
            } else {
                null
            }
        }
        val testShell = shellWithTestClock()

        testShell.waitForBootCompleted(timeout = 5.seconds, pollInterval = 20.milliseconds)

        assertEquals(3, polls)
        assertEquals(40L, currentTime)
    }

    @Test
    fun waitForBootCompletedThrowsWhenDeviceDoesNotFinishBootingInTime() = runTest {
        device.onShell { if (it == "getprop sys.boot_completed") shellOutput("0\n") else null }
        val testShell = shellWithTestClock()

        val e =
            assertFailsWith<IOException> {
                testShell.waitForBootCompleted(
                    timeout = 120.milliseconds,
                    pollInterval = 25.milliseconds,
                )
            }

        assertEquals(
            "Device $FAKE_SERIAL did not finish booting (sys.boot_completed != 1) within 120ms",
            e.message,
        )
        assertEquals(120L, currentTime)
    }

    @Test
    fun waitForBootCompletedRespectsTimeoutWhenGetpropHangs() = runTest {
        device.hangOn { it == "getprop sys.boot_completed" }
        val boundedShell = shellWithTestClock(defaultCommandTimeout = 5.seconds)

        val e =
            assertFailsWith<IOException> {
                boundedShell.waitForBootCompleted(
                    timeout = 120.milliseconds,
                    pollInterval = 25.milliseconds,
                )
            }

        assertEquals(
            "Device $FAKE_SERIAL did not finish booting (sys.boot_completed != 1) within 120ms",
            e.message,
        )
        assertEquals(120L, currentTime)
    }

    @Test
    fun unstopPackageLeavesAPackageThatIsNotStoppedAlone() = runBlocking {
        device.onShell { shellOutput(packageDump(PACKAGE, stopped = false)) }

        shell.unstopPackage(PACKAGE)

        assertEquals(listOf("dumpsys package $PACKAGE"), device.commands)
    }

    @Test
    fun unstopPackageUnstopsAStoppedPackageWithPmUnstop() = runBlocking {
        device.onShell(unstopAnswers(packageDump(PACKAGE, stopped = true)))

        shell.unstopPackage(PACKAGE)

        assertEquals(listOf("dumpsys package $PACKAGE", "pm unstop $PACKAGE"), device.commands)
    }

    /** Android versions without `pm unstop` report it as an unknown command. */
    @Test
    fun unstopPackageStartsTheLauncherActivityThenGoesHomeWithoutPmUnstop() = runTest {
        device.onShell { command ->
            when {
                command == "dumpsys package $PACKAGE" ->
                    shellOutput(packageDump(PACKAGE, stopped = true))
                command == "pm unstop $PACKAGE" ->
                    shellOutput("Unknown command: unstop\n", exitCode = 255)
                command.contains("resolve-activity") ->
                    shellOutput(RESOLVE_OUTPUT_PREFIX + "$PACKAGE/$PACKAGE.Main\$Inner\n")
                else -> shellOutput()
            }
        }

        shell.unstopPackage(PACKAGE)

        assertEquals(
            listOf(
                "dumpsys package $PACKAGE",
                "pm unstop $PACKAGE",
                "am broadcast -a android.intent.action.MAIN -p $PACKAGE --include-stopped-packages",
                "cmd package resolve-activity --brief -c android.intent.category.LAUNCHER $PACKAGE",
                "am start -W -n '$PACKAGE/$PACKAGE.Main\$Inner'",
                "input keyevent KEYCODE_HOME",
            ),
            device.commands,
        )
    }

    @Test
    fun unstopPackageReliesOnTheBroadcastWithoutPmUnstopAndWithoutALauncher() = runBlocking {
        device.onShell { command ->
            when {
                command == "dumpsys package $PACKAGE" ->
                    shellOutput(packageDump(PACKAGE, stopped = true))
                command == "pm unstop $PACKAGE" ->
                    shellOutput("Unknown command: unstop\n", exitCode = 255)
                command.contains("resolve-activity") -> shellOutput("No activity found\n")
                else -> shellOutput()
            }
        }

        shell.unstopPackage(PACKAGE)

        assertEquals(
            listOf(
                "dumpsys package $PACKAGE",
                "pm unstop $PACKAGE",
                "am broadcast -a android.intent.action.MAIN -p $PACKAGE --include-stopped-packages",
                "cmd package resolve-activity --brief -c android.intent.category.LAUNCHER $PACKAGE",
            ),
            device.commands,
        )
    }

    /**
     * Other users, a system package that an update replaced and other sections have state lines of
     * their own. Only the line of user 0 in the entry of the installed package counts, in the form
     * of every supported Android version.
     */
    @Test
    fun unstopPackageReadsTheStateOfUser0InTheEntryOfTheInstalledPackage() = runBlocking {
        for (fields in USER_STATE_FIELDS) {
            for (stopped in listOf(true, false)) {
                val device = FakeAdbDevice()
                device.onShell(unstopAnswers(updatedSystemPackageDump(fields, stopped)))

                BackupDeviceShell(device.session, FAKE_SERIAL).unstopPackage(PACKAGE)

                assertEquals(
                    listOf("dumpsys package $PACKAGE") +
                        if (stopped) listOf("pm unstop $PACKAGE") else emptyList(),
                    device.commands,
                    "stopped=$stopped in: $fields",
                )
            }
        }
    }

    /** A package whose state does not read as expected is unstopped, as it may be stopped. */
    @Test
    fun unstopPackageUnstopsAPackageWhoseStateItCannotRead() = runBlocking {
        val notStopped = packageDump(PACKAGE, stopped = false)
        val unreadable =
            listOf(
                "",
                "Unable to find package: $PACKAGE\n",
                // The entry of another package.
                packageDump("$PACKAGE.other", stopped = false),
                // An entry that is not the one of the installed package.
                notStopped.replace("Packages:", "Hidden system packages:"),
                // No state for user 0.
                notStopped.replace("    User 0: ", "    User 10: "),
                // Not a state that is known.
                notStopped.replace("stopped=false", "stopped=0"),
                // Another field that ends like the state.
                notStopped.replace(" stopped=false", " unstopped=false"),
                // An entry that ends before the state, at a line that is not indented.
                notStopped.replace("    install permissions:", "install permissions:"),
            )
        for (dump in unreadable) {
            val device = FakeAdbDevice()
            device.onShell(unstopAnswers(dump))

            BackupDeviceShell(device.session, FAKE_SERIAL).unstopPackage(PACKAGE)

            assertEquals(
                listOf("dumpsys package $PACKAGE", "pm unstop $PACKAGE"),
                device.commands,
                dump,
            )
        }
    }

    @Test
    fun forceStopStopsThePackage() = runBlocking {
        shell.forceStop("com.example.app")

        assertEquals(listOf("am force-stop com.example.app"), device.commands)
    }

    @Test
    fun grantedRuntimePermissionsReadsOnlyUser0NonOneTimeGrantedPermissions() = runBlocking {
        val dump =
            packageDump(
                PACKAGE,
                stopped = false,
                runtimePermissions =
                    listOf(
                        "android.permission.POST_NOTIFICATIONS: granted=true, flags=[ USER_SET ]",
                        "android.permission.CAMERA: granted=false, flags=[ USER_SENSITIVE ]",
                        "android.permission.ACCESS_FINE_LOCATION: granted=true, flags=[ ONE_TIME ]",
                        "android.permission.READ_CONTACTS: granted=true, flags=[ GRANTED_BY_DEFAULT ]",
                    ),
            ) +
                "\n    User 10: installed=true\n" +
                "      runtime permissions:\n" +
                "        android.permission.RECORD_AUDIO: granted=true, flags=[ USER_SET ]\n"
        device.onShell { shellOutput(dump) }

        val granted = shell.grantedRuntimePermissions(PACKAGE)

        assertEquals(
            listOf(
                "android.permission.POST_NOTIFICATIONS",
                "android.permission.READ_CONTACTS",
            ),
            granted,
        )
        assertEquals(listOf("dumpsys package $PACKAGE"), device.commands)
    }

    @Test
    fun grantedRuntimePermissionsReadsAcrossOverlayPathsBlankLineAndIgnoresHiddenSystemPackages() =
        runBlocking {
            val dump =
                "Packages:\n" +
                    "  Package [$PACKAGE] (8754e51):\n" +
                    "    appId=10237\n" +
                    "    pkg=Package{579a02f $PACKAGE}\n" +
                    "\n" +
                    "    developerVerificationStatus=DeveloperVerificationStatusInternal { " +
                    "internalStatus = STATUS_UNKNOWN, appMetadataVerificationStatus = 0, " +
                    "liteVerification = false }\n" +
                    "    install permissions:\n" +
                    "      android.permission.INTERNET: granted=true\n" +
                    "    User 0: ceDataInode=557470 deDataInode=393766 pccCeDataInode=0 " +
                    "pccDeDataInode=0 installed=true hidden=false suspended=false " +
                    "appLockEnabled=false distractionFlags=0 stopped=false notLaunched=false " +
                    "enabled=0 instant=false virtual=false quarantined=false\n" +
                    "      installReason=0\n" +
                    "      overlay paths:\n" +
                    "        /product/overlay/NavigationBarModeGestural/" +
                    "NavigationBarModeGesturalOverlay.apk\n" +
                    "      legacy overlay paths:\n" +
                    "        /product/overlay/NavigationBarModeGestural/" +
                    "NavigationBarModeGesturalOverlay.apk\n" +
                    "      gids=[3003]\n" +
                    "      runtime permissions:\n" +
                    "        android.permission.POST_NOTIFICATIONS: granted=true, " +
                    "flags=[ USER_SENSITIVE_WHEN_GRANTED|USER_SENSITIVE_WHEN_DENIED]\n" +
                    "        android.permission.ACCESS_FINE_LOCATION: granted=true, " +
                    "flags=[ USER_SET|ONE_TIME ]\n" +
                    "        android.permission.CAMERA: granted=true, flags=[ USER_SET ]\n" +
                    "      enabledComponents:\n" +
                    "        $PACKAGE.MainReceiver\n" +
                    "\n" +
                    "Hidden system packages:\n" +
                    "  Package [$PACKAGE] (4f1d0c2):\n" +
                    "    appId=10237\n" +
                    "    User 0: ceDataInode=10010 deDataInode=10011 installed=true hidden=false " +
                    "suspended=false distractionFlags=0 stopped=true notLaunched=false enabled=0 " +
                    "instant=false virtual=false quarantined=false\n" +
                    "      runtime permissions:\n" +
                    "        android.permission.RECORD_AUDIO: granted=true, flags=[ USER_SET ]\n"
            device.onShell { shellOutput(dump) }

            assertEquals(
                listOf("android.permission.POST_NOTIFICATIONS", "android.permission.CAMERA"),
                shell.grantedRuntimePermissions(PACKAGE),
            )

            // When Packages: has no runtime permissions block, Hidden system packages: must not
            // leak into the parsed result.
            val withoutActivePermissions =
                "Packages:\n" +
                    "  Package [$PACKAGE] (8754e51):\n" +
                    "    appId=10237\n" +
                    "    User 0: ceDataInode=557470 deDataInode=393766 installed=true " +
                    "stopped=false notLaunched=false enabled=0\n" +
                    "      gids=[3003]\n" +
                    "\n" +
                    "Hidden system packages:\n" +
                    "  Package [$PACKAGE] (4f1d0c2):\n" +
                    "    appId=10237\n" +
                    "    User 0: ceDataInode=10010 deDataInode=10011 installed=true " +
                    "stopped=true notLaunched=false enabled=0\n" +
                    "      runtime permissions:\n" +
                    "        android.permission.RECORD_AUDIO: granted=true, flags=[ USER_SET ]\n"
            device.onShell { shellOutput(withoutActivePermissions) }

            assertEquals(emptyList(), shell.grantedRuntimePermissions(PACKAGE))
        }

    @Test
    fun grantedRuntimePermissionsReturnsEmptyWhenPackageHasNoneOrIsMissing() = runBlocking {
        device.onShell { shellOutput(packageDump(PACKAGE, stopped = false)) }
        assertEquals(emptyList(), shell.grantedRuntimePermissions(PACKAGE))

        device.onShell { shellOutput("Unable to find package: $PACKAGE\n") }
        assertEquals(emptyList(), shell.grantedRuntimePermissions(PACKAGE))
    }

    @Test
    fun grantRuntimePermissionsIsBestEffortPerPermission() = runBlocking {
        device.onShell { command ->
            when (command) {
                "pm grant $PACKAGE android.permission.NON_GRANTABLE" ->
                    shellOutput(
                        stderr = "Operation not allowed: java.lang.SecurityException\n",
                        exitCode = 1,
                    )
                "pm grant $PACKAGE android.permission.THROWING" -> throw IOException("transient")
                else -> shellOutput()
            }
        }

        val (_, warnings) =
            warningsOf {
                shell.grantRuntimePermissions(
                    PACKAGE,
                    listOf(
                        "android.permission.POST_NOTIFICATIONS",
                        "android.permission.NON_GRANTABLE",
                        "android.permission.THROWING",
                        "android.permission.READ_CONTACTS",
                    ),
                )
            }

        assertEquals(
            listOf(
                "pm grant $PACKAGE android.permission.POST_NOTIFICATIONS",
                "pm grant $PACKAGE android.permission.NON_GRANTABLE",
                "pm grant $PACKAGE android.permission.THROWING",
                "pm grant $PACKAGE android.permission.READ_CONTACTS",
            ),
            device.commands,
        )
        assertEquals(2, warnings.size)
    }

    @Test
    fun readAndRestoreTestingFlowsTypeRoundTripsSetAndUnsetValues() = runBlocking {
        device.onShell { command ->
            when (command) {
                "settings get secure backup_testing_flows_type" -> shellOutput("null\n")
                else -> null
            }
        }

        val unsetState = shell.readTestingFlowsType()
        assertEquals(BackupDeviceShell.SecureSettingState.Unset, unsetState)
        shell.restoreTestingFlowsType(unsetState)

        device.onShell { command ->
            when (command) {
                "settings get secure backup_testing_flows_type" -> shellOutput("1\n")
                else -> null
            }
        }

        val valueState = shell.readTestingFlowsType()
        assertEquals(BackupDeviceShell.SecureSettingState.Value("1"), valueState)
        shell.restoreTestingFlowsType(valueState)

        assertEquals(
            listOf(
                "settings get secure backup_testing_flows_type",
                "settings delete secure backup_testing_flows_type",
                "settings get secure backup_testing_flows_type",
                "settings put secure backup_testing_flows_type 1",
            ),
            device.commands,
        )
    }

    @Test
    fun restoreTestingFlowsTypeSkipsNullAndLogsWarningOnNonZeroExitOrFailure() = runBlocking {
        device.onShell { command ->
            when (command) {
                "settings get secure backup_testing_flows_type" -> shellOutput(exitCode = 1)
                "settings delete secure backup_testing_flows_type" ->
                    shellOutput(stderr = "SecurityException: denied\n", exitCode = 1)
                "settings put secure backup_testing_flows_type 1" ->
                    shellOutput(stdout = "Invalid value\n", exitCode = 2)
                "settings put secure backup_testing_flows_type 2" ->
                    throw IOException("device offline")
                else -> null
            }
        }

        val (_, warnings) =
            warningsOf {
                val unreadable = shell.readTestingFlowsType()
                assertNull(unreadable)
                shell.restoreTestingFlowsType(unreadable)
                shell.restoreTestingFlowsType(BackupDeviceShell.SecureSettingState.Unset)
                shell.restoreTestingFlowsType(BackupDeviceShell.SecureSettingState.Value("1"))
                shell.restoreTestingFlowsType(BackupDeviceShell.SecureSettingState.Value("2"))
            }

        assertEquals(
            listOf(
                "settings get secure backup_testing_flows_type",
                "settings delete secure backup_testing_flows_type",
                "settings put secure backup_testing_flows_type 1",
                "settings put secure backup_testing_flows_type 2",
            ),
            device.commands,
        )
        assertEquals(3, warnings.size, "$warnings")
        assertTrue(
            "backup_testing_flows_type" in warnings[0] &&
                "exit code 1" in warnings[0] &&
                "SecurityException: denied" in warnings[0],
            warnings[0],
        )
        assertTrue(
            "backup_testing_flows_type" in warnings[1] &&
                "exit code 2" in warnings[1] &&
                "Invalid value" in warnings[1],
            warnings[1],
        )
        assertTrue(
            "backup_testing_flows_type" in warnings[2] && "device offline" in warnings[2],
            warnings[2],
        )
    }

    @Test
    fun backupManagerStateTellsWhetherBackupIsEnabledAndTheSelectedTransport() = runBlocking {
        device.onShell { shellOutput(backupDump(enabled = true, GMS_TRANSPORT)) }
        assertEquals(
            BackupDeviceShell.BackupManagerState(isEnabled = true, GMS_TRANSPORT),
            shell.backupManagerState(),
        )

        device.onShell { shellOutput(backupDump(enabled = false, LOCAL_TRANSPORT)) }
        assertEquals(
            BackupDeviceShell.BackupManagerState(isEnabled = false, LOCAL_TRANSPORT),
            shell.backupManagerState(),
        )
        assertEquals(listOf("dumpsys backup", "dumpsys backup"), device.commands)
    }

    @Test
    fun backupManagerStateReadsTheDumpOfEverySupportedAndroidVersion() = runBlocking {
        val android14 = backupDump(enabled = true, GMS_TRANSPORT)
        val dumps =
            listOf(
                // Android 12 and 13 don't tell whether the framework schedules backups.
                android14.replace("Framework scheduling is enabled\n", "") to true,
                android14 to true,
                // Android 14 QPR3 and higher end the state of a user with its monitor events.
                (android14 + "NO BACKUP MANAGER MONITOR EVENTS\n") to true,
                // Uninitialized or disabled device states vary the setup/pending-init clauses.
                backupDump(enabled = false, GMS_TRANSPORT)
                    .replace(
                        "setup complete / not pending init",
                        "not setup complete / pending init",
                    ) to false,
            )
        for ((dump, expectedEnabled) in dumps) {
            device.onShell { shellOutput(dump) }

            assertEquals(
                BackupDeviceShell.BackupManagerState(isEnabled = expectedEnabled, GMS_TRANSPORT),
                shell.backupManagerState(),
                dump,
            )
        }
    }

    /** The state of user 0 comes first, and the lines of other users start with `User <id>:`. */
    @Test
    fun backupManagerStateIsTheOneOfUser0() = runBlocking {
        val user10 = forUser10(backupDump(enabled = false, LOCAL_TRANSPORT))

        device.onShell { shellOutput(backupDump(enabled = true, GMS_TRANSPORT) + user10) }
        assertEquals(
            BackupDeviceShell.BackupManagerState(isEnabled = true, GMS_TRANSPORT),
            shell.backupManagerState(),
        )

        device.onShell {
            shellOutput(backupDump(enabled = true, selectedTransport = null) + user10)
        }
        assertNull(shell.backupManagerState())
    }

    @Test
    fun backupManagerStateIsNullForADumpThatDoesNotReadAsExpected() = runBlocking {
        val dump = backupDump(enabled = true, GMS_TRANSPORT)
        val noneSelected = backupDump(enabled = true, selectedTransport = null)
        val unexpected =
            listOf(
                "",
                "Can't find service: backup\n",
                // Backup is not active.
                "Inactive\n",
                // No state of user 0.
                forUser10(dump),
                // Not a state that is known.
                dump.replace("Backup Manager is enabled", "Backup Manager is paused"),
                // Another line before the state.
                "\n" + dump,
                // No transports.
                dump.replace("Available transports:", "Transports:"),
                // Only the transports of another user.
                dump.replace("Available transports:", "Transports:") + forUser10(dump),
                noneSelected,
                // A transport that is marked, but not among the available transports.
                noneSelected.replace(
                    "    $GMS_TRANSPORT\nAvailable",
                    "  * $GMS_TRANSPORT\nAvailable",
                ),
                noneSelected.replace("Pending init: 0\n", "Pending init: 1\n  * $GMS_TRANSPORT\n"),
                // A selected transport whose name is not one word.
                dump.replace("  * $GMS_TRANSPORT", "  * Google Play services"),
            )
        for (output in unexpected) {
            device.onShell { shellOutput(output) }

            assertNull(shell.backupManagerState(), output)
        }
    }

    @Test
    fun currentUserParsesForegroundUserId() = runBlocking {
        device.onShell { shellOutput("0\n") }
        assertEquals(0, shell.currentUser())

        device.onShell { shellOutput("10\r\n") }
        assertEquals(10, shell.currentUser())

        assertEquals(listOf("am get-current-user", "am get-current-user"), device.commands)
    }

    @Test
    fun currentUserReturnsNullOnErrorOrUnexpectedOutput() = runBlocking {
        val outputs =
            listOf(
                shellOutput(""),
                shellOutput("-1\n"),
                shellOutput("Error: unknown user\n"),
                shellOutput("0\n", exitCode = 1),
            )
        for (out in outputs) {
            device.onShell { out }
            assertNull(shell.currentUser(), "$out")
        }
    }

    @Test
    fun userStateParsesStartedUserLifecycleStates() = runBlocking {
        device.onShell { shellOutput("BOOTING\n") }
        assertEquals(BackupDeviceShell.USER_STATE_BOOTING, shell.userState(0))

        device.onShell { shellOutput("RUNNING_UNLOCKED\n") }
        assertEquals(BackupDeviceShell.USER_STATE_RUNNING_UNLOCKED, shell.userState(0))

        device.onShell { shellOutput("RUNNING_LOCKED\n") }
        assertEquals(BackupDeviceShell.USER_STATE_RUNNING_LOCKED, shell.userState(0))

        device.onShell { shellOutput("User 0 is running: RUNNING_UNLOCKING\n") }
        assertEquals(BackupDeviceShell.USER_STATE_RUNNING_UNLOCKING, shell.userState(0))

        assertEquals(
            listOf(
                "am get-started-user-state 0",
                "am get-started-user-state 0",
                "am get-started-user-state 0",
                "am get-started-user-state 0",
            ),
            device.commands,
        )
    }

    @Test
    fun userStateReturnsNullWhenNotStartedOrUnreadable(): Unit = runBlocking {
        val outputs =
            listOf(
                shellOutput(""),
                shellOutput("User is not started: 0\n"),
                shellOutput("RUNNING_LOCKED\n", exitCode = 1),
            )
        for (out in outputs) {
            device.onShell { out }
            assertNull(shell.userState(0), "$out")
        }
        assertFailsWith<IllegalArgumentException> { runBlocking { shell.userState(-1) } }
    }

    @Test
    fun waitForUserUnlockedPollsTransientLockedStatesUntilUnlocked() = runTest {
        var polls = 0
        device.onShell { cmd ->
            if (cmd == "am get-started-user-state 0") {
                when (++polls) {
                    1 -> shellOutput("BOOTING\n")
                    2 -> shellOutput("RUNNING_LOCKED\n")
                    3 -> shellOutput("RUNNING_UNLOCKING\n")
                    else -> shellOutput("RUNNING_UNLOCKED\n")
                }
            } else {
                null
            }
        }
        val testShell = shellWithTestClock()

        val state =
            testShell.waitForUserUnlocked(
                userId = 0,
                timeout = 5.seconds,
                pollInterval = 15.milliseconds,
            )

        assertEquals(BackupDeviceShell.USER_STATE_RUNNING_UNLOCKED, state)
        assertEquals(4, polls)
        assertEquals(45L, currentTime)
    }

    @Test
    fun waitForUserUnlockedReturnsImmediatelyWhenUnlockedOrNull() = runTest {
        val testShell = shellWithTestClock()
        device.onShell { shellOutput("RUNNING_UNLOCKED\n") }
        assertEquals(
            BackupDeviceShell.USER_STATE_RUNNING_UNLOCKED,
            testShell.waitForUserUnlocked(
                userId = 0,
                timeout = 5.seconds,
                pollInterval = 1.seconds,
            ),
        )
        assertEquals(listOf("am get-started-user-state 0"), device.commands)

        device.onShell { shellOutput("User is not started: 0\n") }
        assertNull(
            testShell.waitForUserUnlocked(userId = 0, timeout = 5.seconds, pollInterval = 1.seconds)
        )
        assertEquals(2, device.commands.size)
        assertEquals(0L, currentTime)

        assertFailsWith<IllegalArgumentException> { testShell.waitForUserUnlocked(userId = -1) }
    }

    @Test
    fun waitForUserUnlockedReturnsLastLockedStateOnTimeoutAndHangingPoll() = runTest {
        val testShell = shellWithTestClock()
        device.onShell {
            if (it == "am get-started-user-state 0") shellOutput("RUNNING_LOCKED\n") else null
        }

        val timedOutStart = currentTime
        val timedOutState =
            testShell.waitForUserUnlocked(
                userId = 0,
                timeout = 120.milliseconds,
                pollInterval = 25.milliseconds,
            )
        assertEquals(BackupDeviceShell.USER_STATE_RUNNING_LOCKED, timedOutState)
        assertEquals(120L, currentTime - timedOutStart)

        var polls = 0
        device.onShell { cmd ->
            if (cmd == "am get-started-user-state 0") {
                polls++
                shellOutput("RUNNING_UNLOCKING\n")
            } else {
                null
            }
        }
        device.hangOn { it == "am get-started-user-state 0" && polls >= 1 }
        val boundedShell = shellWithTestClock(defaultCommandTimeout = 5.seconds)

        val hungStart = currentTime
        val hungState =
            boundedShell.waitForUserUnlocked(
                userId = 0,
                timeout = 120.milliseconds,
                pollInterval = 20.milliseconds,
            )
        assertEquals(BackupDeviceShell.USER_STATE_RUNNING_UNLOCKING, hungState)
        assertEquals(120L, currentTime - hungStart)
    }

    @Test
    fun isKeyguardShowingParsesDisplayPolicyAndDelegateFallback() = runBlocking {
        device.onShell {
            shellOutput("    mNotificationShade=Window{...}\n    isKeyguardShowing=true\n")
        }
        assertEquals(true, shell.isKeyguardShowing())

        device.onShell { shellOutput("    isKeyguardShowing=false\n") }
        assertEquals(false, shell.isKeyguardShowing())

        device.onShell {
            shellOutput(
                "    KeyguardServiceDelegate\n" + "      showing=true\n" + "      secure=true\n"
            )
        }
        assertEquals(true, shell.isKeyguardShowing())

        // Does not bleed past the KeyguardServiceDelegate block into another section.
        device.onShell {
            shellOutput(
                "    KeyguardServiceDelegate\n" +
                    "      secure=false\n" +
                    "    OtherSection\n" +
                    "      showing=true\n"
            )
        }
        assertNull(shell.isKeyguardShowing())

        device.onShell { shellOutput("    isKeyguardShowing=true\n", exitCode = 1) }
        assertNull(shell.isKeyguardShowing())

        assertTrue(device.commands.all { it == "dumpsys window" })
    }

    @Test
    fun isKeyguardShowingFallbackHandlesBlankLinesWithoutBleedingIntoOtherSections() = runBlocking {
        device.onShell {
            shellOutput(
                "    KeyguardServiceDelegate\n" +
                    "\n" +
                    "      secure=true\n" +
                    "\n" +
                    "      showing=true\n"
            )
        }
        assertEquals(true, shell.isKeyguardShowing())

        device.onShell {
            shellOutput(
                "    KeyguardServiceDelegate\n" +
                    "      secure=false\n" +
                    "\n" +
                    "    OtherSection\n" +
                    "      showing=true\n"
            )
        }
        assertNull(shell.isKeyguardShowing())
    }

    @Test
    fun hasGoogleAccountReadsCheckinForUser0Only() = runBlocking {
        device.onShell {
            shellOutput(
                "User UserInfo{0:Owner:c13}:\n" + "  com.google,1\n" + "  com.example.other,2\n"
            )
        }
        assertEquals(true, shell.hasGoogleAccount())

        // Unindented checkin output is also parsed within User 0's block.
        device.onShell {
            shellOutput("User UserInfo{0:Owner:c13}:\n" + "com.google,2\n")
        }
        assertEquals(true, shell.hasGoogleAccount())

        // Secondary user's Google account and non-com.google prefix types must not match user 0.
        device.onShell {
            shellOutput(
                "User UserInfo{0:Owner:c13}:\n" +
                    "  com.google.android.gm.legacyimap,1\n" +
                    "  com.google,0\n" +
                    "\n" +
                    "User UserInfo{10:Secondary:10}:\n" +
                    "  com.google,1\n"
            )
        }
        assertEquals(false, shell.hasGoogleAccount())

        // Fallback non-checkin format still detects Account entries without matching
        // authenticators.
        device.onShell {
            shellOutput(
                "User UserInfo{0:Owner:c13}:\n" +
                    "  Accounts: 1\n" +
                    "    Account {name=hidden@example.com, type=com.google}\n"
            )
        }
        assertEquals(true, shell.hasGoogleAccount())

        device.onShell {
            shellOutput(
                "User UserInfo{0:Owner:c13}:\n" +
                    "  Accounts: 0\n" +
                    "  RegisteredServicesCache: 1 services\n" +
                    "    ServiceInfo: AuthenticatorDescription {type=com.google}\n"
            )
        }
        assertEquals(false, shell.hasGoogleAccount())

        device.onShell { shellOutput("") }
        assertNull(shell.hasGoogleAccount())

        device.onShell {
            shellOutput("User UserInfo{0:Owner:c13}:\n  com.google,1\n", exitCode = 1)
        }
        assertNull(shell.hasGoogleAccount())

        assertTrue(device.commands.all { it == "dumpsys account --checkin" })
    }

    @Test
    fun hasSecureScreenLockReadsCredentialTypeForUser0Only() = runBlocking {
        for (credType in listOf("PIN", "PATTERN", "PASSWORD", "PASSWORD_OR_PIN")) {
            device.onShell {
                shellOutput(
                    "Current lock settings service state:\n\n" +
                        "User State:\n" +
                        "  User 0\n" +
                        "    Quality: 131072\n" +
                        "    CredentialType: $credType\n"
                )
            }
            assertEquals(true, shell.hasSecureScreenLock(), credType)
        }

        // User 10's PIN must not mask User 0's NONE credential type.
        device.onShell {
            shellOutput(
                "Current lock settings service state:\n\n" +
                    "User State:\n" +
                    "  User 0\n" +
                    "    Quality: 0\n" +
                    "    CredentialType: NONE\n" +
                    "  User 10\n" +
                    "    Quality: 131072\n" +
                    "    CredentialType: PIN\n"
            )
        }
        assertEquals(false, shell.hasSecureScreenLock())

        for (unreadable in
            listOf(
                shellOutput(""),
                shellOutput("User State:\n  User 0\n    CredentialType: UNKNOWN\n"),
                shellOutput("User State:\n  User 0\n    CredentialType: PIN\n", exitCode = 1),
            )) {
            device.onShell { unreadable }
            assertNull(shell.hasSecureScreenLock(), "$unreadable")
        }

        assertTrue(device.commands.all { it == "dumpsys lock_settings" })
    }

    @Test
    fun hasSecureScreenLockHandlesBlankLinesWithoutBleedingIntoOtherUsers() = runBlocking {
        device.onShell {
            shellOutput(
                "Current lock settings service state:\n\n" +
                    "User State:\n" +
                    "\n" +
                    "  User 0\n" +
                    "\n" +
                    "    Quality: 131072\n" +
                    "\n" +
                    "    CredentialType: PIN\n"
            )
        }
        assertEquals(true, shell.hasSecureScreenLock())

        device.onShell {
            shellOutput(
                "User State:\n" +
                    "  User 0\n" +
                    "    Quality: 0\n" +
                    "\n" +
                    "  User 10\n" +
                    "    CredentialType: PIN\n"
            )
        }
        assertNull(shell.hasSecureScreenLock())
    }

    @Test
    fun clearPackageDataSucceedsWhenPmClearReportsSuccess() = runBlocking {
        device.onShell { shellOutput("Success\n") }

        shell.clearPackageData("com.example.app")

        assertEquals(
            listOf("am stack list", "am force-stop com.example.app", "pm clear com.example.app"),
            device.commands,
        )
    }

    @Test
    fun clearPackageDataThrowsWhenPmClearReportsFailure() {
        device.onShell { shellOutput(stderr = "Failed\n", exitCode = 1) }

        val e = assertFailsWith<IOException> { runBlocking { shell.clearPackageData(PACKAGE) } }
        assertEquals("Failed to clear app data for $PACKAGE (exit code 1): Failed", e.message)
    }

    @Test
    fun clearPackageDataThrowsWhenPmClearDoesNotReportSuccess() {
        device.onShell { shellOutput() }

        val e = assertFailsWith<IOException> { runBlocking { shell.clearPackageData(PACKAGE) } }
        assertEquals("Failed to clear app data for $PACKAGE (exit code 0)", e.message)
    }

    @Test
    fun clearPackageDataThrowsWhenFailureIsReportedOnStdout() {
        // Without the shell v2 protocol stderr is merged into stdout and no exit code is reported.
        device.onShell { shellOutput("Failed\n") }

        val e = assertFailsWith<IOException> { runBlocking { shell.clearPackageData(PACKAGE) } }
        assertEquals("Failed to clear app data for $PACKAGE (exit code 0): Failed", e.message)
    }

    @Test
    fun clearPackageDataReportsIdenticalStreamsOnce() {
        device.onShell { shellOutput("Failed\n", "Failed\n", 1) }

        val e = assertFailsWith<IOException> { runBlocking { shell.clearPackageData(PACKAGE) } }
        assertEquals("Failed to clear app data for $PACKAGE (exit code 1): Failed", e.message)
    }

    /** A clear that removes no task of the app has nothing to wait for. */
    @Test
    fun clearPackageDataReturnsAtOnceWhenTheAppHasNoTask() = runBlocking {
        onClearedDevice { taskList("com.example.other/com.example.other.MainActivity") }

        shell.clearPackageData(PACKAGE)

        assertEquals(
            listOf("am stack list", "am force-stop $PACKAGE", "pm clear $PACKAGE"),
            device.commands,
        )
    }

    /**
     * The device can kill the processes of the app up to a time limit after the clear, also when
     * the task has left the task list by then, as it has when the clear returns late or when `am
     * force-stop` already tore the task down.
     */
    @Test
    fun clearPackageDataWaitsOutTheSettleTimeAfterItRemovedATask() = runTest {
        val shell = shellWithTaskRemoval(settleTime = 300.milliseconds, timeout = 5.seconds)
        var listings = 0
        onClearedDevice { if (++listings == 1) taskList(TASK) else taskList() }

        shell.clearPackageData(PACKAGE)

        assertEquals(
            listOf("am stack list", "am force-stop $PACKAGE", "pm clear $PACKAGE", "am stack list"),
            device.commands,
        )
        assertEquals(300L, currentTime)
    }

    /**
     * Checking `am stack list` before `am force-stop` ensures force-stopping the app does not
     * defeat the task-removal settle wait even if force-stop removes the task before `pm clear`.
     */
    @Test
    fun clearPackageDataChecksTasksBeforeForceStopSoTaskRemovalWaitIsNotDefeated() = runTest {
        val shell = shellWithTaskRemoval(settleTime = 200.milliseconds, timeout = 5.seconds)
        var forceStopped = false
        device.onShell { command ->
            when (command) {
                "am stack list" -> shellOutput(if (!forceStopped) taskList(TASK) else taskList())
                "am force-stop $PACKAGE" -> {
                    forceStopped = true
                    shellOutput()
                }
                "pm clear $PACKAGE" -> shellOutput("Success\n")
                else -> null
            }
        }

        shell.clearPackageData(PACKAGE)

        assertEquals(
            listOf("am stack list", "am force-stop $PACKAGE", "pm clear $PACKAGE", "am stack list"),
            device.commands,
        )
        assertEquals(200L, currentTime)
    }

    /** The device kills the processes of the app when the last activity of the task is gone. */
    @Test
    fun clearPackageDataWaitsUntilTheTaskIsGone() = runTest {
        val shell = shellWithTaskRemoval(settleTime = 1.milliseconds, timeout = 5.seconds)
        var listings = 0
        onClearedDevice { if (++listings <= 3) taskList(TASK) else taskList() }

        shell.clearPackageData(PACKAGE)

        assertEquals(4, listings)
        assertEquals("am stack list", device.commands.last())
    }

    @Test
    fun clearPackageDataGivesUpOnATaskThatStays() = runTest {
        val shell = shellWithTaskRemoval(settleTime = 50.milliseconds, timeout = 300.milliseconds)
        onClearedDevice { taskList(TASK) }

        val (_, warnings) = warningsOf { shell.clearPackageData(PACKAGE) }

        assertTrue(currentTime in 300L..400L, "Returned after ${currentTime}ms")
        assertEquals(
            listOf("$PACKAGE still has a task 300ms after its data was cleared."),
            warnings,
        )
    }

    /** A clear that fails removes no task. */
    @Test
    fun clearPackageDataDoesNotWaitWhenPmClearFails() {
        device.onShell { command ->
            if (command == "am stack list") shellOutput(taskList(TASK))
            else shellOutput(stderr = "Failed\n", exitCode = 1)
        }

        assertFailsWith<IOException> { runBlocking { shell.clearPackageData(PACKAGE) } }

        assertEquals(
            listOf("am stack list", "am force-stop $PACKAGE", "pm clear $PACKAGE"),
            device.commands,
        )
    }

    /** A task belongs to the app that started it, whatever is on top of it now. */
    @Test
    fun clearPackageDataWaitsForATaskThatTheAppStarted() = runTest {
        val tasksOfTheApp =
            listOf(
                TASK,
                "$PACKAGE/com.example.library.SharedActivity",
                // A task without an activity is listed with its package alone.
                PACKAGE,
                "$TASK bounds=[0,0][1080,2400] userId=0 visible=true topActivity=" +
                    "ComponentInfo{com.android.permissioncontroller/" +
                    "com.android.permissioncontroller.permission.ui.GrantPermissionsActivity}",
            )
        for (task in tasksOfTheApp) {
            val shell = shellWithTaskRemoval(settleTime = 1.milliseconds, timeout = 5.seconds)
            var listings = 0
            onClearedDevice { if (++listings == 1) taskList(task) else taskList() }

            shell.clearPackageData(PACKAGE)

            assertEquals(2, listings, task)
        }
    }

    @Test
    fun clearPackageDataDoesNotWaitForTheTasksOfOtherApps() = runBlocking {
        var listings = 0
        onClearedDevice {
            listings++
            taskList(
                "${PACKAGE}2/${PACKAGE}2.MainActivity",
                "$PACKAGE.debug/$PACKAGE.MainActivity",
                "com.example/$PACKAGE.MainActivity",
                "unknown",
                // An activity of the app on top of the task of another app.
                "com.example.other/com.example.other.MainActivity bounds=[0,0][1080,2400] " +
                    "userId=0 visible=true topActivity=ComponentInfo{$TASK}",
            )
        }

        shell.clearPackageData(PACKAGE)

        assertEquals(1, listings)
    }

    @Test
    fun writeLineReplacesTheFileWithTheLineForTheShellUserOnly() = runBlocking {
        shell.writeLine("/data/local/tmp/a file", "it's")

        assertEquals(
            listOf(
                "umask 077; rm -f -- '/data/local/tmp/a file' && " +
                    "printf '%s\\n' 'it'\\''s' > '/data/local/tmp/a file'"
            ),
            device.commands,
        )
    }

    @Test
    fun writeLineWritesFlagLikeStringsSafely() = runBlocking {
        shell.writeLine("/data/local/tmp/flag.token", "-n")

        assertEquals(
            listOf(
                "umask 077; rm -f -- '/data/local/tmp/flag.token' && " +
                    "printf '%s\\n' '-n' > '/data/local/tmp/flag.token'"
            ),
            device.commands,
        )
    }

    @Test
    fun writeLineThrowsWhenTheFileCannotBeWritten() {
        device.onShell {
            shellOutput(stderr = "sh: can't create /x: Read-only file system\n", exitCode = 1)
        }

        val e = assertFailsWith<IOException> { runBlocking { shell.writeLine("/x", "line") } }
        assertEquals(
            "Failed to write /x (exit code 1): sh: can't create /x: Read-only file system",
            e.message,
        )
    }

    @Test
    fun installPackageStagesInstallsAndRemovesTheApk() = runBlocking {
        device.onShell { command ->
            if (command.startsWith("pm install")) shellOutput("Success\n") else shellOutput()
        }

        shell.installPackage(tempFolder.newFile("app.apk").toPath(), listOf("-r", "-t"))

        val stagedApk = device.pushedPaths.single()
        assertTrue(STAGED_APK.matches(stagedApk), stagedApk)
        assertEquals(
            listOf("pm install -r -t '$stagedApk'", "rm -f -- '$stagedApk'"),
            device.commands,
        )
    }

    @Test
    fun installPackageStagesEachApkAtItsOwnPath() = runBlocking {
        device.onShell { command ->
            if (command.startsWith("pm install")) shellOutput("Success\n") else shellOutput()
        }
        val apk = tempFolder.newFile("app.apk").toPath()

        shell.installPackage(apk, emptyList())
        shell.installPackage(apk, emptyList())

        assertEquals(2, device.pushedPaths.distinct().size, "${device.pushedPaths}")
    }

    @Test
    fun installPackageRemovesTheStagedApkWhenPmInstallFails() {
        device.onShell { command ->
            if (command.startsWith("pm install")) {
                shellOutput("Failure [INSTALL_FAILED_OLDER_SDK]\n", exitCode = 1)
            } else {
                shellOutput()
            }
        }
        val apk = tempFolder.newFile("app.apk").toPath()

        val e =
            assertFailsWith<IOException> { runBlocking { shell.installPackage(apk, emptyList()) } }
        assertEquals(
            "Failed to install $apk (exit code 1): Failure [INSTALL_FAILED_OLDER_SDK]",
            e.message,
        )
        assertEquals("rm -f -- '${device.pushedPaths.single()}'", device.commands.last())
    }

    @Test
    fun installPackageThrowsWhenPmInstallCannotParseTheApk() {
        val stderr =
            "\nException occurred while executing 'install':\n" +
                "java.lang.IllegalArgumentException: Error: Failed to parse APK file\n"
        device.onShell { command ->
            if (command.startsWith("pm install")) {
                shellOutput(stderr = stderr, exitCode = 255)
            } else {
                shellOutput()
            }
        }
        val apk = tempFolder.newFile("not_an.apk").toPath()

        val e =
            assertFailsWith<IOException> { runBlocking { shell.installPackage(apk, emptyList()) } }
        assertEquals("Failed to install $apk (exit code 255): ${stderr.trim()}", e.message)
    }

    @Test
    fun uninstallPackageUninstallsOnlyAnInstalledPackage() = runBlocking {
        device.onShell { shellOutput() }
        shell.uninstallPackage(PACKAGE)
        assertEquals(listOf("pm path $PACKAGE"), device.commands)

        device.onShell { command ->
            when (command) {
                "pm path $PACKAGE" -> shellOutput("package:/data/app/a/base.apk\n")
                "pm uninstall $PACKAGE" -> shellOutput("Success\n")
                else -> shellOutput()
            }
        }
        shell.uninstallPackage(PACKAGE)
        assertEquals(
            listOf("pm path $PACKAGE", "pm path $PACKAGE", "pm uninstall $PACKAGE"),
            device.commands,
        )
    }

    @Test
    fun uninstallPackageThrowsWhenPmUninstallFails() {
        device.onShell { command ->
            when (command) {
                "pm path $PACKAGE" -> shellOutput("package:/data/app/a/base.apk\n")
                "pm uninstall $PACKAGE" ->
                    shellOutput("Failure [DELETE_FAILED_INTERNAL_ERROR]\n", exitCode = 1)
                else -> shellOutput()
            }
        }

        val e = assertFailsWith<IOException> { runBlocking { shell.uninstallPackage(PACKAGE) } }
        assertEquals(
            "Failed to uninstall $PACKAGE (exit code 1): Failure [DELETE_FAILED_INTERNAL_ERROR]",
            e.message,
        )
    }

    @Test
    fun withCleanupCleansUpAfterAFailure() {
        var cleanedUp = false

        assertFailsWith<IOException> {
            runBlocking { withCleanup(cleanup = { cleanedUp = true }) { throw IOException() } }
        }
        assertTrue(cleanedUp)
    }

    /** A cleanup that fails for the same reason as the block must not hide the root cause. */
    @Test
    fun withCleanupKeepsTheBlockFailureWhenCleanupAlsoFails() {
        val e =
            assertFailsWith<IOException> {
                runBlocking {
                    withCleanup(cleanup = { throw IOException("device offline") }) {
                        throw IOException("bmgr restore failed")
                    }
                }
            }
        assertEquals("bmgr restore failed", e.message)
        assertEquals(listOf("device offline"), e.suppressed.map { it.message })
    }

    @Test
    fun withCleanupRunsASuspendingCleanupWhenCancelled() = runBlocking {
        var cleanedUp = false
        val job =
            launch(start = CoroutineStart.UNDISPATCHED) {
                withCleanup(
                    cleanup = {
                        yield()
                        cleanedUp = true
                    }
                ) {
                    awaitCancellation()
                }
            }

        job.cancelAndJoin()

        assertTrue(cleanedUp)
    }

    @Test
    fun withCleanupRunsASuspendingCleanupWhenCancelledAfterTheBlockSucceeds() = runBlocking {
        var cleanedUp = false
        launch {
            withCleanup(
                cleanup = {
                    yield()
                    cleanedUp = true
                }
            ) {
                currentCoroutineContext().job.cancel()
            }
        }
            .join()

        assertTrue(cleanedUp)
    }

    @Test
    fun withCleanupFailsWhenCleanupDoesNotFinishInTime() = runTest {
        val e =
            assertFailsWith<IOException> {
                withCleanup(cleanup = { awaitCancellation() }, cleanupTimeout = 100.milliseconds) {}
            }
        assertEquals("Cleanup did not finish within 100ms", e.message)
        assertEquals(100L, currentTime)
    }

    @Test
    fun withCleanupKeepsTheBlockFailureWhenCleanupDoesNotFinishInTime() = runTest {
        val e =
            assertFailsWith<IOException> {
                withCleanup(cleanup = { awaitCancellation() }, cleanupTimeout = 100.milliseconds) {
                    throw IOException("bmgr restore failed")
                }
            }
        assertEquals("bmgr restore failed", e.message)
        assertEquals(
            listOf("Cleanup did not finish within 100ms"),
            e.suppressed.map { it.message },
        )
        assertEquals(100L, currentTime)
    }

    @Test
    fun wakeAndDismissKeyguardWakesTheScreenFirst() = runBlocking {
        shell.wakeAndDismissKeyguard()

        assertEquals(
            listOf("input keyevent KEYCODE_WAKEUP", "wm dismiss-keyguard"),
            device.commands,
        )
    }

    @Test
    fun pressHomeSendsTheHomeKey() = runBlocking {
        shell.pressHome()

        assertEquals(listOf("input keyevent KEYCODE_HOME"), device.commands)
    }

    @Test
    fun dumpLogcatReadsTheEntriesSinceTheStartOfTheWindow() = runBlocking {
        onDeviceClock(logcat = shellOutput("log line\n"))

        assertEquals("log line\n", shell.dumpLogcat(Duration.ofSeconds(30)))
        assertEquals(listOf("date +%s", "logcat -d -t 1699999970.000"), device.commands)
    }

    @Test
    fun dumpLogcatKeepsTheMillisecondsOfTheWindow() = runBlocking {
        onDeviceClock()

        shell.dumpLogcat(Duration.ofMillis(1_500))

        assertEquals("logcat -d -t 1699999998.500", device.commands.last())
    }

    @Test
    fun dumpLogcatLimitsTheWindowToTheTimeSinceTheEpoch() = runBlocking {
        onDeviceClock()

        shell.dumpLogcat(Duration.ofSeconds(Long.MAX_VALUE))
        shell.dumpLogcat(Duration.ofSeconds(-30))

        assertEquals(
            listOf("logcat -d -t 0.000", "logcat -d -t 1700000000.000"),
            device.commands.filter { it.startsWith("logcat") },
        )
    }

    @Test
    fun dumpLogcatThrowsWhenLogcatFails() {
        onDeviceClock(
            logcat =
                shellOutput(
                    stderr = "logcat: -t '1699999970.000' not in time format\n",
                    exitCode = 1,
                )
        )

        val e = assertFailsWith<IOException> { runBlocking { shell.dumpLogcat(THIRTY_SECONDS) } }
        assertEquals(
            "logcat failed (exit code 1): logcat: -t '1699999970.000' not in time format",
            e.message,
        )
    }

    @Test
    fun dumpLogcatThrowsWhenTheDeviceClockCannotBeRead() {
        device.onShell { shellOutput(stderr = "date: not found\n", exitCode = 127) }

        val e = assertFailsWith<IOException> { runBlocking { shell.dumpLogcat(THIRTY_SECONDS) } }
        assertEquals("Failed to read the device clock (exit code 127): date: not found", e.message)
        assertEquals(listOf("date +%s"), device.commands)
    }

    /** A Linux clock cannot be set before the epoch, so a negative reading is not a time. */
    @Test
    fun dumpLogcatThrowsWhenTheDeviceClockReadsBeforeTheEpoch() {
        onDeviceClock(epochSeconds = -1)

        val e = assertFailsWith<IOException> { runBlocking { shell.dumpLogcat(THIRTY_SECONDS) } }
        assertEquals("Failed to read the device clock (exit code 0): -1", e.message)
        assertEquals(listOf("date +%s"), device.commands)
    }

    @Test
    fun dumpLogcatDoesNotOverflowOnTheLargestClockReading() = runBlocking {
        onDeviceClock(epochSeconds = Long.MAX_VALUE)

        shell.dumpLogcat(THIRTY_SECONDS)

        assertEquals("logcat -d -t ${Long.MAX_VALUE - 30}.000", device.commands.last())
    }

    @Test
    fun dumpLogcatSinceReadsTheEntriesSinceTheStart() = runBlocking {
        onDeviceClock(logcat = shellOutput("log line\n"))

        assertEquals("log line\n", shell.dumpLogcatSince(Duration.ofMillis(1_699_999_998_500)))
        assertEquals(listOf("logcat -d -t 1699999998.500"), device.commands)
    }

    @Test
    fun timeSinceEpochReadsTheDeviceClock() = runBlocking {
        onDeviceClock()

        assertEquals(Duration.ofSeconds(DEVICE_EPOCH_SECONDS), shell.timeSinceEpoch())
        assertEquals(listOf("date +%s"), device.commands)
    }

    @Test
    fun clearLogcatClearsTheBuffer() = runBlocking {
        shell.clearLogcat()

        assertEquals(listOf("logcat -c"), device.commands)
    }

    @Test
    fun isPackageInstalledChecksPmPathPrefix() = runBlocking {
        device.onShell { shellOutput("package:/data/app/a/base.apk\n") }
        assertTrue(shell.isPackageInstalled(PACKAGE))

        device.onShell {
            shellOutput(
                "package:/data/app/a/base.apk\n" +
                    "package:/data/app/a/split_config.arm64_v8a.apk\n"
            )
        }
        assertTrue(shell.isPackageInstalled(PACKAGE))

        device.onShell { shellOutput("") }
        assertFalse(shell.isPackageInstalled(PACKAGE))
    }

    @Test
    fun readonlyPropertiesReadsStubbedProperties() = runBlocking {
        device.stubReadonlyProperties(mapOf("ro.product.model" to "Pixel 8"))

        val props = shell.readonlyProperties()

        assertEquals("Pixel 8", props["ro.product.model"])
    }

    @Test
    fun execLogsFineTraceWhenFineLoggingIsEnabled() = runBlocking {
        val logger = Logger.getLogger(BackupDeviceShell::class.java.name)
        val previousLevel = logger.level
        val messages = mutableListOf<String>()
        val handler =
            object : Handler() {
                override fun publish(record: LogRecord) {
                    if (record.level == Level.FINE) {
                        messages += record.message.orEmpty()
                    }
                }

                override fun flush() {}

                override fun close() {}
            }
        handler.level = Level.FINE
        logger.level = Level.FINE
        logger.addHandler(handler)
        try {
            device.onShell { shellOutput(stdout = "ok", exitCode = 0) }
            shell.exec("echo trace")
        } finally {
            logger.removeHandler(handler)
            logger.level = previousLevel
        }

        assertEquals(listOf("adb -s $FAKE_SERIAL shell echo trace"), messages)
    }

    /** Returns a shell whose wait-loop clock is driven by this test's virtual scheduler. */
    private fun TestScope.shellWithTestClock(
        defaultCommandTimeout: kotlin.time.Duration = BackupDeviceShell.DEFAULT_COMMAND_TIMEOUT
    ) =
        BackupDeviceShell(
            device.session,
            FAKE_SERIAL,
            defaultCommandTimeout = defaultCommandTimeout,
            timeSource = testScheduler.timeSource,
        )

    /**
     * Returns a shell of the device that takes the device to be done with a removed task
     * [settleTime] after a data clear, and waits for the task to go until [timeout] after it.
     */
    private fun TestScope.shellWithTaskRemoval(
        settleTime: kotlin.time.Duration,
        timeout: kotlin.time.Duration,
    ) =
        BackupDeviceShell(
            device.session,
            FAKE_SERIAL,
            settleTime,
            timeout,
            timeSource = testScheduler.timeSource,
        )

    /** Answers `pm clear` with success, and each `am stack list` with what [taskList] returns. */
    private fun onClearedDevice(taskList: () -> String) {
        device.onShell { command ->
            when {
                command.startsWith("pm clear ") -> shellOutput("Success\n")
                command == "am stack list" -> shellOutput(taskList())
                else -> null
            }
        }
    }

    /**
     * Returns what `am stack list` prints, in the form of an API 34 device, for the task of the
     * launcher and a task for each of [tasks]: the activity or the package that started the task,
     * and optionally the rest of its line.
     */
    private fun taskList(vararg tasks: String): String {
        val launcher = "com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher"
        return (listOf(launcher) + tasks)
            .mapIndexed { index, task ->
                val id = index + 1
                val line =
                    if (task.contains(' ')) task
                    else "$task bounds=[0,0][1080,2400] userId=0 visible=false"
                "RootTask id=$id bounds=[0,0][1080,2400] displayId=0 userId=0\n" +
                    " configuration={1.0 310mcc260mnc [en_US] ldltr sw411dp w411dp h914dp 420dpi " +
                    "nrml long port finger qwerty/v/v dpad/v winConfig={ mBounds=Rect(0, 0 - " +
                    "1080, 2400) mWindowingMode=fullscreen} s.36}\n" +
                    "  taskId=$id: $line\n"
            }
            .joinToString("\n")
    }

    /** Runs [block], and returns its result with the warnings that the shell logged in it. */
    private inline fun <T> warningsOf(block: () -> T): Pair<T, List<String>> {
        val logger = Logger.getLogger(BackupDeviceShell::class.java.name)
        val warnings = mutableListOf<String>()
        val handler =
            object : Handler() {
                override fun publish(record: LogRecord) {
                    if (record.level == Level.WARNING) warnings += record.message.orEmpty()
                }

                override fun flush() {}

                override fun close() {}
            }
        logger.addHandler(handler)
        try {
            return block() to warnings
        } finally {
            logger.removeHandler(handler)
        }
    }

    /** Answers `date +%s` with [epochSeconds] and logcat dumps with [logcat]. */
    private fun onDeviceClock(
        epochSeconds: Long = DEVICE_EPOCH_SECONDS,
        logcat: ShellCommandOutput = shellOutput(),
    ) {
        device.onShell { command ->
            if (command == "date +%s") shellOutput("$epochSeconds\n") else logcat
        }
    }

    /** Starts the main activity [component], or resolves one within [PACKAGE] if it is null. */
    private suspend fun startMainActivity(component: String?) {
        shell.startActivity(
            action = BackupDeviceShell.ACTION_MAIN,
            category = null,
            component = component,
            packageName = PACKAGE,
            stringExtras = emptyMap(),
        )
    }

    /**
     * Returns [dump], which `dumpsys backup` prints for user 0, as it prints the state of user 10.
     */
    private fun forUser10(dump: String): String =
        dump.replace(
            Regex(
                "(?m)^(?=Backup Manager is |Transport whitelist:|Available transports:|" +
                    "Pending |Ancestral|Current: |Participants:|Ever backed up: |" +
                    "Full backup queue:)"
            ),
            "User 10:",
        )

    /**
     * Returns a shell handler for a device with `pm unstop`, whose `dumpsys package` prints
     * [packageDump] for [PACKAGE].
     */
    private fun unstopAnswers(packageDump: String): (String) -> ShellCommandOutput? = { command ->
        when (command) {
            "dumpsys package $PACKAGE" -> shellOutput(packageDump)
            "pm unstop $PACKAGE" -> shellOutput("Package $PACKAGE new stopped state: false\n")
            else -> shellOutput()
        }
    }

    /**
     * Returns what `dumpsys package` prints for [PACKAGE] as a system package that an update
     * replaced, on a device with a second user. The state lines have [fields], one of
     * [USER_STATE_FIELDS]. User 0 of the installed package is stopped or not as [stopped] says, and
     * every other state line says the opposite.
     */
    private fun updatedSystemPackageDump(fields: String, stopped: Boolean): String {
        fun entry(hash: String, stoppedForUser0: Boolean) =
            "  Package [$PACKAGE] ($hash):\n" +
                "    appId=10190\n" +
                "    pkg=Package{d3f4a5b $PACKAGE}\n" +
                // Android 16 QPR2 sets this line off with an empty one.
                "\n" +
                "    developerVerificationStatus=DeveloperVerificationStatusInternal { " +
                "internalStatus = STATUS_UNKNOWN, appMetadataVerificationStatus = 0, " +
                "liteVerification = false }\n" +
                "    install permissions:\n" +
                "      android.permission.INTERNET: granted=true\n" +
                "    User 0: ${fields.format(stoppedForUser0)}\n" +
                "      installReason=0\n" +
                "    User 10: ${fields.format(!stopped)}\n" +
                "      installReason=0\n"
        return "Packages:\n" +
            entry("9a8b7c6", stopped) +
            "\n" +
            "Hidden system packages:\n" +
            entry("4f1d0c2", !stopped) +
            "\n" +
            "Queries:\n" +
            "  queryable via interaction:\n" +
            "    User 0:\n" +
            "      com.android.shell:\n" +
            "        $PACKAGE\n" +
            "\n" +
            "Shared users:\n" +
            "  SharedUser [com.example.uid.shared] (e4d8072):\n" +
            "    appId=10190\n" +
            "    User 0: \n" +
            "      gids=[3003]\n"
    }

    private companion object {
        const val PACKAGE = "com.example.app"

        /** The task of [PACKAGE] as `am stack list` names it: by the activity that started it. */
        const val TASK = "$PACKAGE/$PACKAGE.MainActivity"
        val STAGED_APK = Regex("""/data/local/tmp/backup_test_[0-9a-f-]{36}\.apk""")
        const val RESOLVE_OUTPUT_PREFIX =
            "priority=0 preferredOrder=0 match=0x108000 specificIndex=-1 isDefault=true\n"
        const val DEVICE_EPOCH_SECONDS = 1_700_000_000L
        val THIRTY_SECONDS: Duration = Duration.ofSeconds(30)

        /**
         * The fields of the line of `dumpsys package` with the state of a package for a user: as
         * Android 12 to 14, Android 14 QPR3 to 16, and Android 17 print them. `%s` stands for
         * whether the package is stopped.
         */
        val USER_STATE_FIELDS =
            listOf(
                "ceDataInode=131450 installed=true hidden=false suspended=false " +
                    "distractionFlags=0 stopped=%s notLaunched=false enabled=0 instant=false " +
                    "virtual=false",
                "ceDataInode=131450 deDataInode=131451 installed=true hidden=false " +
                    "suspended=false distractionFlags=0 stopped=%s notLaunched=false enabled=0 " +
                    "instant=false virtual=false quarantined=false",
                "ceDataInode=557470 deDataInode=393766 pccCeDataInode=0 pccDeDataInode=0 " +
                    "installed=true hidden=false suspended=false appLockEnabled=false " +
                    "distractionFlags=0 stopped=%s notLaunched=true enabled=0 instant=false " +
                    "virtual=false quarantined=false",
            )
    }
}
