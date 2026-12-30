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
import com.android.backup.BackupException
import com.android.backup.BackupProgressListener
import com.android.backup.BackupResult
import com.android.backup.BackupService
import com.android.backup.BackupType
import com.android.backup.ErrorCode
import java.io.IOException
import java.net.URI
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import java.time.Duration
import java.time.Instant
import java.util.Collections
import java.util.concurrent.ExecutionException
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.RETURNS_DEFAULTS
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify

@OptIn(ExperimentalCoroutinesApi::class)
class BackupRestoreControllerImplTest {

    @get:Rule val tempFolder = TemporaryFolder()

    private val device = FakeAdbDevice()
    private val publishedMetrics = mutableMapOf<String, String>()

    /** What every backup through the fake backup service ends with. */
    private var backupServiceResult: BackupResult = BackupResult.Success

    /** What every restore through the fake backup service ends with. */
    private var restoreServiceResult: BackupResult = BackupResult.Success

    /** Runs when a backup through the fake backup service writes its archive; null writes text. */
    private var onServiceBackup: ((Path) -> Unit)? = null

    /** Runs when a restore through the fake backup service starts. */
    private var onServiceRestore: () -> Unit = {}
    private val controller = controllerOnApi(34)

    @Test
    fun propertiesAreExposed() {
        assertEquals(FAKE_SERIAL, controller.serialNumber)
        assertEquals(34, controller.apiLevel)
        assertEquals(PACKAGE, controller.applicationId)
    }

    @Test
    fun runOnDeviceRunsTheActionAndReturnsItsPayload() = runBlocking {
        device.onShell { shellOutput(runnerStdout("""{"user_id":"123"}""")) }

        val result = controller.runOnDevice("com.example.MyAction", mapOf("user_id" to "123"))

        assertEquals(BackupActionResult.Success(mapOf("user_id" to "123")), result)
        val command = instrumentCommand()
        assertTrue(
            command.startsWith("am instrument -w -e actionClass 'com.example.MyAction' "),
            command,
        )
        assertTrue(command.contains(" -e user_id '123' "), command)
        assertTrue(command.endsWith(" $PACKAGE.test/$RUNNER"), command)
    }

    /** The runner reads these keys itself, so an action argument must not set them. */
    @Test
    fun runOnDeviceRejectsArgumentsWithTheKeysOfTheRunner() {
        for (key in listOf("actionClass", "debug", "argsFile", "runToken", "redirect_dir")) {
            val e =
                assertFailsWith<IllegalArgumentException> {
                    runBlocking {
                        controller.runOnDevice("com.example.MyAction", mapOf(key to "x"))
                    }
                }
            assertTrue(e.message.orEmpty().contains(key), e.message)
        }
        assertTrue(device.commands.isEmpty(), "${device.commands}")
    }

    /** Arguments that would make the command too long for adb reach the runner in a file. */
    @Test
    fun runOnDevicePassesArgumentsTooLongForTheCommandInAFile() = runBlocking {
        device.onShell { command ->
            if (command.startsWith("am instrument")) shellOutput(runnerStdout("{}")) else null
        }
        val args = mapOf("content" to "x'y".repeat(12_000), "other" to "1")

        val result = controller.runOnDevice("com.example.MyAction", args)

        assertEquals(BackupActionResult.Success(emptyMap()), result)
        val argsFile = device.pushedPaths.single()
        assertTrue(Regex("/data/local/tmp/backup_args_[0-9a-f-]+\\.json").matches(argsFile))
        assertEquals(
            args,
            Json.parseToJsonElement(device.pushedContents.getValue(argsFile))
                .jsonObject
                .mapValues { (_, value) ->
                    value.jsonPrimitive.content
                },
        )
        assertEquals(384, device.pushedModes.getValue(argsFile).modeBits)
        assertEquals(
            "am instrument -w -e actionClass 'com.example.MyAction' -e argsFile '$argsFile' " +
                "-e runToken '${runTokenOf(instrumentCommand())}' $PACKAGE.test/$RUNNER",
            instrumentCommand(),
        )
        assertEquals(
            listOf("rm -f -- '$argsFile'", "rm -f -- '$RUN_TOKEN_FILE'"),
            device.commands.takeLast(2),
        )
    }

    @Test
    fun runOnDeviceKeepsArgumentsThatFitInTheCommandInline() = runBlocking {
        device.onShell { shellOutput(runnerStdout("{}")) }

        controller.runOnDevice("com.example.MyAction", mapOf("content" to "x".repeat(30_000)))

        assertTrue(device.pushedPaths.isEmpty(), "${device.pushedPaths}")
        assertTrue(instrumentCommand().contains(" -e content 'xxx"), "Arguments not inline")
    }

    /** The arguments file is deleted however the action ends. */
    @Test
    fun runOnDeviceDeletesTheArgumentsFileWhenTheActionTimesOut() = runTest {
        device.hangOn { it.startsWith("am instrument") }

        val result =
            controller.runOnDevice(
                "com.example.MyAction",
                mapOf("content" to "x".repeat(40_000)),
                timeout = SHORT_TIMEOUT,
            )

        assertEquals(BackupActionResult.Failure("Timed out after 200ms"), result)
        val argsFile = device.pushedPaths.single()
        assertTrue(device.commands.contains("rm -f -- '$argsFile'"), "${device.commands}")
    }

    /**
     * The runner executes an action only while the run token file of the app holds the token of its
     * run, so the host keeps the token there for as long as it waits for the action.
     */
    @Test
    fun runOnDeviceKeepsTheRunTokenOnTheDeviceWhileItWaitsForTheAction() = runBlocking {
        device.onShell { command ->
            if (command.startsWith("am instrument")) shellOutput(runnerStdout("{}")) else null
        }

        controller.runOnDevice("com.example.MyAction", mapOf("key" to "value"))

        val runToken = runTokenOf(instrumentCommand())
        assertEquals(
            listOf(
                "pm list instrumentation $PACKAGE",
                "umask 077; rm -f -- '$RUN_TOKEN_FILE' && " +
                    "printf '%s\\n' '$runToken' > '$RUN_TOKEN_FILE'",
                "am instrument -w -e actionClass 'com.example.MyAction' -e key 'value' " +
                    "-e runToken '$runToken' $PACKAGE.test/$RUNNER",
                "rm -f -- '$RUN_TOKEN_FILE'",
            ),
            device.commands,
        )
    }

    @Test
    fun runOnDeviceGivesEachCallARunTokenOfItsOwn() = runBlocking {
        device.onShell { shellOutput(runnerStdout("{}")) }

        controller.runOnDevice("com.example.MyAction")
        controller.runOnDevice("com.example.MyAction")

        assertEquals(2, instrumentCommands().map(::runTokenOf).distinct().size)
    }

    /** With the token gone, an action that the device starts late does not run. */
    @Test
    fun runOnDeviceRemovesTheRunTokenWhenTheActionTimesOut() = runTest {
        device.hangOn { it.startsWith("am instrument") }

        val result = controller.runOnDevice("com.example.MyAction", timeout = SHORT_TIMEOUT)

        assertEquals(BackupActionResult.Failure("Timed out after 200ms"), result)
        assertTrue(instrumentCommand() !in device.runningCommands, "${device.runningCommands}")
        assertEquals(
            listOf("rm -f -- '$RUN_TOKEN_FILE'", "am force-stop $PACKAGE"),
            device.commands.takeLast(2),
        )
    }

    @Test
    fun runOnDeviceRemovesTheRunTokenWhenTheCallIsCancelled() = runTest {
        device.hangOn { it.startsWith("am instrument") }

        val call = launch { controller.runOnDevice("com.example.MyAction") }
        runCurrent()
        assertTrue(device.commands.any { it.startsWith("am instrument") }, "${device.commands}")
        call.cancelAndJoin()

        assertEquals("rm -f -- '$RUN_TOKEN_FILE'", device.commands.last())
    }

    @Test
    fun runOnDeviceRemovesTheRunTokenWhenTheDeviceFailsTheAction() {
        device.onShell { command ->
            if (command.startsWith("am instrument")) throw IOException("device offline") else null
        }

        val e =
            assertFailsWith<IOException> {
                runBlocking { controller.runOnDevice("com.example.MyAction") }
            }

        assertEquals("device offline", e.message)
        assertEquals("rm -f -- '$RUN_TOKEN_FILE'", device.commands.last())
    }

    /** Without its token on the device, the runner would refuse the action. */
    @Test
    fun runOnDeviceFailsWithoutRunningTheActionWhenTheRunTokenCannotBeWritten() {
        device.onShell { command ->
            if (command.startsWith("umask ")) {
                shellOutput(
                    stderr = "sh: can't create $RUN_TOKEN_FILE: No space left\n",
                    exitCode = 1,
                )
            } else {
                null
            }
        }

        val e =
            assertFailsWith<IOException> {
                runBlocking { controller.runOnDevice("com.example.MyAction") }
            }

        assertEquals(
            "Failed to write $RUN_TOKEN_FILE (exit code 1): sh: can't create $RUN_TOKEN_FILE: " +
                "No space left",
            e.message,
        )
        assertTrue(instrumentCommands().isEmpty(), "${device.commands}")
    }

    /** The device reports a process that was gone before any code of the action ran in it. */
    @Test
    fun runOnDeviceRunsTheActionAgainWhenItsProcessNeverAttached() = runBlocking {
        var runs = 0
        device.onShell { command ->
            when {
                !command.startsWith("am instrument") -> null
                ++runs == 1 -> shellOutput(neverAttachedOutput())
                else -> shellOutput(runnerStdout("""{"user_id":"123"}"""))
            }
        }

        val result = controller.runOnDevice("com.example.MyAction", mapOf("user_id" to "123"))

        assertEquals(BackupActionResult.Success(mapOf("user_id" to "123")), result)
        val runToken = runTokenOf(instrumentCommands().first())
        val instrument =
            "am instrument -w -e actionClass 'com.example.MyAction' -e user_id '123' " +
                "-e runToken '$runToken' $PACKAGE.test/$RUNNER"
        assertEquals(
            listOf(
                "pm list instrumentation $PACKAGE",
                "umask 077; rm -f -- '$RUN_TOKEN_FILE' && " +
                    "printf '%s\\n' '$runToken' > '$RUN_TOKEN_FILE'",
                instrument,
                instrument,
                "rm -f -- '$RUN_TOKEN_FILE'",
            ),
            device.commands,
        )
    }

    @Test
    fun runOnDeviceRunsAnActionWhoseProcessNeverAttachedAgainOnlyOnce() = runBlocking {
        device.onShell { command ->
            if (command.startsWith("am instrument")) shellOutput(neverAttachedOutput()) else null
        }

        val result = controller.runOnDevice("com.example.MyAction")

        assertEquals(
            BackupActionResult.Failure(
                "No execution result was received from device. Raw stdout:\n" +
                    neverAttachedOutput()
            ),
            result,
        )
        assertEquals(2, instrumentCommands().size)
    }

    /** The action can have run, in part or in whole, in a process that crashed. */
    @Test
    fun runOnDeviceDoesNotRunTheActionAgainWhenItsProcessCrashed() = runBlocking {
        device.onShell { command ->
            if (command.startsWith("am instrument")) shellOutput(processCrashedOutput()) else null
        }

        val result = controller.runOnDevice("com.example.MyAction")

        assertEquals(
            BackupActionResult.Failure(
                "No execution result was received from device. Raw stdout:\n" +
                    processCrashedOutput()
            ),
            result,
        )
        assertEquals(1, instrumentCommands().size)
    }

    /**
     * A runner that can't read the run token, and so can't end its run either, answers at once with
     * a status. The device reports its process as crashed, not as one that never attached.
     */
    @Test
    fun runOnDeviceReturnsTheFailureOfARunnerThatCouldNotEndItsRun() = runBlocking {
        val refusal = "Did not run com.example.MyAction: the run token can't be read"
        device.onShell { command ->
            if (command.startsWith("am instrument")) {
                shellOutput(
                    unfinishedRunOutput(
                        buildJsonObject {
                            put("isSuccess", false)
                            put("errorMessage", refusal)
                            put("stackTrace", "")
                        }
                            .toString()
                    )
                )
            } else {
                null
            }
        }

        val result = controller.runOnDevice("com.example.MyAction")

        assertEquals(BackupActionResult.Failure(refusal, ""), result)
        assertEquals(1, instrumentCommands().size)
    }

    /** The runner sends a result too large for one Binder transaction in parts. */
    @Test
    fun runOnDeviceReturnsAPayloadThatTheRunnerSentInParts() = runBlocking {
        val data = "d".repeat(200_000)
        val resultJson = buildJsonObject {
            put("isSuccess", true)
            put("payloadJson", buildJsonObject { put("data", data) }.toString())
        }
            .toString()
        device.onShell { command ->
            if (command.startsWith("am instrument")) {
                shellOutput(partedInstrumentOutput(resultJson, partLength = 65_536))
            } else {
                null
            }
        }

        val result = controller.runOnDevice("com.example.MyAction")

        assertEquals(BackupActionResult.Success(mapOf("data" to data)), result)
    }

    @Test
    fun runOnDeviceReturnsTheRunnerFailureAndStackTrace() = runBlocking {
        device.onShell {
            shellOutput(
                instrumentOutput(
                    """{"isSuccess":false,"errorMessage":"Something broke","stackTrace":"at MyAction.kt:15"}"""
                )
            )
        }

        assertEquals(
            BackupActionResult.Failure("Something broke", "at MyAction.kt:15"),
            controller.runOnDevice("com.example.MyAction", emptyMap()),
        )
    }

    @Test
    fun runOnDeviceEscapesActionClassAndArgsForShell() = runBlocking {
        device.onShell { shellOutput(runnerStdout("""{"status":"success"}""")) }

        val result =
            controller.runOnDevice(
                actionClassName = "com.example.MyTest\$CustomAction",
                args =
                    mapOf(
                        "dollar_var" to "\$100 \${USER} \$(id)",
                        "backticks" to "`whoami`",
                        "trailing_slash" to """C:\path\trailing\""",
                        "double_quotes" to """{"k":"v"}""",
                        "single_quote" to "O'Brian",
                        "danger;key\$1" to "val",
                        "" to "empty_key_val",
                    ),
            )

        assertIs<BackupActionResult.Success>(result)
        val cmd = instrumentCommand()
        listOf(
                "-e actionClass 'com.example.MyTest\$CustomAction'",
                "-e dollar_var '\$100 \${USER} \$(id)'",
                "-e backticks '`whoami`'",
                """-e trailing_slash 'C:\path\trailing\'""",
                """-e double_quotes '{"k":"v"}'""",
                """-e single_quote 'O'\''Brian'""",
                "-e 'danger;key\$1' 'val'",
                "-e '' 'empty_key_val'",
            )
            .forEach { expected -> assertTrue(cmd.contains(expected), "No `$expected` in: $cmd") }
    }

    @Test
    fun runOnDeviceAsksTheRunnerToWaitForADebugger() = runBlocking {
        device.onShell { shellOutput(runnerStdout("{}")) }

        controller.runOnDevice("com.example.MyAction", emptyMap(), waitForDebugger = true)

        val command = instrumentCommand()
        assertTrue(command.startsWith("am instrument -w -e debug 'true' -e actionClass "), command)
    }

    /** `<applicationId>.test` is only the package that AGP gives the test APK. */
    @Test
    fun runOnDeviceRunsTheRunnerInstalledForTheApp() = runBlocking {
        onDeviceWithInstrumentations(
            "com.example.tests/$RUNNER",
            "$PACKAGE.test/androidx.test.runner.AndroidJUnitRunner",
        )

        controller.runOnDevice("com.example.MyAction")

        assertTrue(instrumentCommand().endsWith(" com.example.tests/$RUNNER"), instrumentCommand())
        assertEquals("pm list instrumentation $PACKAGE", device.commands.first())
    }

    @Test
    fun runOnDevicePrefersTheRunnerOfAgpAmongSeveral() = runBlocking {
        onDeviceWithInstrumentations("com.example.tests/$RUNNER", "$PACKAGE.test/$RUNNER")

        controller.runOnDevice("com.example.MyAction")

        assertTrue(instrumentCommand().endsWith(" $PACKAGE.test/$RUNNER"), instrumentCommand())
    }

    /** A test application ID picks its runner among the ones installed for the app. */
    @Test
    fun runOnDeviceRunsTheRunnerOfTheTestApplicationId() = runBlocking {
        onDeviceWithInstrumentations("com.example.tests/$RUNNER", "$PACKAGE.test/$RUNNER")
        val controller =
            BackupRestoreControllerImpl(
                device.session,
                FAKE_SERIAL,
                34,
                PACKAGE,
                testApplicationId = "com.example.tests",
            )

        controller.runOnDevice("com.example.MyAction")

        assertTrue(instrumentCommand().endsWith(" com.example.tests/$RUNNER"), instrumentCommand())
    }

    /**
     * A test application ID whose test APK has no runner for the app fails the action with the test
     * APKs that have one, rather than running in the process of another app or failing in `am`.
     */
    @Test
    fun runOnDeviceFailsWhenTheTestApkOfTheTestApplicationIdHasNoRunnerForTheApp() = runBlocking {
        device.onShell { command ->
            if (command == "pm list instrumentation $PACKAGE") {
                shellOutput(
                    "instrumentation:com.example.tests/$RUNNER (target=com.example.other)\n" +
                        "instrumentation:$PACKAGE.test/$RUNNER (target=$PACKAGE)\n"
                )
            } else {
                null
            }
        }
        val controller =
            BackupRestoreControllerImpl(
                device.session,
                FAKE_SERIAL,
                34,
                PACKAGE,
                testApplicationId = "com.example.tests",
            )

        val result = controller.runOnDevice("com.example.MyAction")

        assertEquals(
            BackupActionResult.Failure(
                "Test APK com.example.tests isn't installed or has no $RUNNER for $PACKAGE. Test " +
                    "APKs with one: $PACKAGE.test"
            ),
            result,
        )
        assertTrue(device.commands.none { it.startsWith("am instrument") }, "${device.commands}")
    }

    @Test
    fun runOnDeviceFailsWhenNoTestApkHasARunnerForTheTestApplicationId() = runBlocking {
        onDeviceWithInstrumentations()
        val controller =
            BackupRestoreControllerImpl(
                device.session,
                FAKE_SERIAL,
                34,
                PACKAGE,
                testApplicationId = "com.example.tests",
            )

        val result = controller.runOnDevice("com.example.MyAction")

        assertEquals(
            BackupActionResult.Failure(
                "Test APK com.example.tests isn't installed or has no $RUNNER for $PACKAGE. Test " +
                    "APKs with one: none"
            ),
            result,
        )
    }

    /**
     * The installed paths identify an installation of the app and of its test APKs, whatever the
     * test application ID of the controller.
     */
    @Test
    fun installedApkPathsCoverATestApkOutsideThePackagesOfTheApp() = runBlocking {
        device.onShell { command ->
            when (command) {
                "pm list instrumentation $PACKAGE" ->
                    shellOutput(
                        "instrumentation:com.example.tests/$RUNNER (target=$PACKAGE)\n" +
                            "instrumentation:$PACKAGE.test/$RUNNER (target=$PACKAGE)\n"
                    )
                "pm list packages -f $PACKAGE" ->
                    shellOutput(
                        "package:/data/app/b/base.apk=$PACKAGE.test\n" +
                            "package:/data/app/a/base.apk=$PACKAGE\n"
                    )
                "pm list packages -f com.example.tests" ->
                    shellOutput("package:/data/app/t/base.apk=com.example.tests\n")
                else -> null
            }
        }
        val paths =
            listOf(
                "package:/data/app/a/base.apk=$PACKAGE",
                "package:/data/app/b/base.apk=$PACKAGE.test",
                "package:/data/app/t/base.apk=com.example.tests",
            )

        assertEquals(paths, controller.installedApkPaths())
        assertEquals(
            paths,
            BackupRestoreControllerImpl(
                    device.session,
                    FAKE_SERIAL,
                    34,
                    PACKAGE,
                    testApplicationId = "com.example.tests",
                )
                .installedApkPaths(),
        )
        // The packages of the app already include its test APK.
        assertTrue(device.commands.none { it == "pm list packages -f $PACKAGE.test" })
    }

    /**
     * Without an installed runner, the default one is run so `am instrument` reports it missing,
     * and it is not cached so a runner installed later is picked up on the next call.
     */
    @Test
    fun runOnDeviceDoesNotCacheDefaultFallbackWhenNoRunnerIsInstalled() = runBlocking {
        onDeviceWithInstrumentations()
        controller.runOnDevice("com.example.MyAction")
        onDeviceWithInstrumentations("com.example.tests/$RUNNER")
        controller.runOnDevice("com.example.MyAction")

        assertEquals(
            listOf("$PACKAGE.test/$RUNNER", "com.example.tests/$RUNNER"),
            device.commands
                .filter { it.startsWith("am instrument") }
                .map { it.substringAfterLast(' ') },
        )
        assertEquals(2, device.commands.count { it == "pm list instrumentation $PACKAGE" })
    }

    @Test
    fun runOnDeviceCachesTheResolvedRunnerAcrossCalls() = runBlocking {
        onDeviceWithInstrumentations("com.example.tests/$RUNNER")

        controller.runOnDevice("com.example.ActionOne")
        controller.runOnDevice("com.example.ActionTwo")

        assertEquals(1, device.commands.count { it == "pm list instrumentation $PACKAGE" })
        assertEquals(
            listOf("com.example.tests/$RUNNER", "com.example.tests/$RUNNER"),
            instrumentCommands().map { it.substringAfterLast(' ') },
        )
    }

    @Test
    fun packageMutationsInvalidateTheCachedRunner() = runBlocking {
        val apk = tempFolder.newFile("app-debug.apk").toPath()
        val controllerWithApk = controllerOnApi(34, testedApks = listOf(apk))
        var activeRunner = "com.example.first/$RUNNER"
        device.onShell { command ->
            when {
                command == "pm list instrumentation $PACKAGE" ->
                    shellOutput("instrumentation:$activeRunner (target=$PACKAGE)\n")
                command.startsWith("am instrument") -> shellOutput(runnerStdout("{}"))
                command == "pm path $PACKAGE" -> shellOutput("package:/data/app/a/base.apk\n")
                command.startsWith("pm install ") || command.startsWith("pm uninstall ") ->
                    shellOutput("Success\n")
                else -> null
            }
        }

        controllerWithApk.runOnDevice("com.example.A")
        activeRunner = "com.example.afterInstall/$RUNNER"
        controllerWithApk.installApk(apk)
        controllerWithApk.runOnDevice("com.example.A")

        activeRunner = "com.example.afterUninstall/$RUNNER"
        controllerWithApk.uninstallApp()
        controllerWithApk.runOnDevice("com.example.A")

        activeRunner = "com.example.afterReinstall/$RUNNER"
        controllerWithApk.reinstallApp()
        controllerWithApk.runOnDevice("com.example.A")

        assertEquals(4, device.commands.count { it == "pm list instrumentation $PACKAGE" })
        assertEquals(
            listOf(
                "com.example.first/$RUNNER",
                "com.example.afterInstall/$RUNNER",
                "com.example.afterUninstall/$RUNNER",
                "com.example.afterReinstall/$RUNNER",
            ),
            instrumentCommands().map { it.substringAfterLast(' ') },
        )
    }

    @Test
    fun runOnDeviceRefreshesAndRetriesOnceWhenCachedRunnerIsMissing() = runBlocking {
        var activeRunner = "com.example.old/$RUNNER"
        device.onShell { command ->
            when {
                command == "pm list instrumentation $PACKAGE" ->
                    shellOutput("instrumentation:$activeRunner (target=$PACKAGE)\n")
                command.startsWith("am instrument") &&
                    command.endsWith(" com.example.old/$RUNNER") &&
                    activeRunner != "com.example.old/$RUNNER" ->
                    shellOutput(
                        "INSTRUMENTATION_STATUS: Error=Unable to find instrumentation info for: " +
                            "ComponentInfo{com.example.old/$RUNNER}\n" +
                            "INSTRUMENTATION_STATUS_CODE: -1\n"
                    )
                command.startsWith("am instrument") -> shellOutput(runnerStdout("""{"ok":"1"}"""))
                else -> null
            }
        }

        assertEquals(
            BackupActionResult.Success(mapOf("ok" to "1")),
            controller.runOnDevice("com.example.A"),
        )
        activeRunner = "com.example.new/$RUNNER"
        val refreshedResult = controller.runOnDevice("com.example.A")

        assertEquals(BackupActionResult.Success(mapOf("ok" to "1")), refreshedResult)
        assertEquals(2, device.commands.count { it == "pm list instrumentation $PACKAGE" })
        assertEquals(
            listOf("com.example.old/$RUNNER", "com.example.old/$RUNNER", "com.example.new/$RUNNER"),
            instrumentCommands().map { it.substringAfterLast(' ') },
        )
    }

    @Test
    fun runOnDevicePullsAndRemovesTheOverflowPayload() = runBlocking {
        val overflowPath = "/data/local/tmp/overflow_\$special'file.json"
        device.onShell { command ->
            if (command.startsWith("am instrument")) shellOutput(overflowStdout(overflowPath))
            else shellOutput()
        }
        device.onPull {
            buildJsonObject { put("payloadJson", """{"status":"success","rows":"5"}""") }.toString()
        }

        val result = controller.runOnDevice("com.example.MyAction", emptyMap())

        assertEquals(
            BackupActionResult.Success(mapOf("status" to "success", "rows" to "5")),
            result,
        )
        assertEquals(listOf(overflowPath), device.pulledPaths)
        assertEquals(
            """rm -f -- '/data/local/tmp/overflow_${'$'}special'\''file.json'""",
            device.commands.last(),
        )
    }

    @Test
    fun runOnDeviceReportsAFailedOverflowPullAndKeepsTheFile() = runBlocking {
        device.onShell { command ->
            if (command.startsWith("am instrument")) shellOutput(overflowStdout("/tmp/p.json"))
            else shellOutput()
        }
        device.onPull { throw IOException("device disconnected") }

        assertEquals(
            BackupActionResult.Failure(
                "Failed to pull Binder overflow payload: device disconnected"
            ),
            controller.runOnDevice("com.example.MyAction", emptyMap()),
        )
        assertTrue("rm -f -- '/tmp/p.json'" !in device.commands, "${device.commands}")
    }

    @Test
    fun launchAppStartsTheLauncherActivityByDefault() = runBlocking {
        device.onShell { command ->
            if (command.contains("resolve-activity")) {
                shellOutput("priority=0 isDefault=true\n$PACKAGE/$PACKAGE.MainActivity\n")
            } else {
                shellOutput()
            }
        }

        controller.launchApp()

        assertEquals(
            listOf(
                "input keyevent KEYCODE_WAKEUP",
                "wm dismiss-keyguard",
                "dumpsys window",
                "cmd package resolve-activity --brief -c android.intent.category.LAUNCHER $PACKAGE",
                "am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER " +
                    "-n '$PACKAGE/$PACKAGE.MainActivity'",
            ),
            device.commands,
        )
    }

    @Test
    fun launchAppWarnsWhenKeyguardRemainsShowingWithoutFailing() = runBlocking {
        device.onShell { command ->
            when {
                command == "dumpsys window" -> shellOutput("    isKeyguardShowing=true\n")
                command.contains("resolve-activity") ->
                    shellOutput("priority=0 isDefault=true\n$PACKAGE/$PACKAGE.MainActivity\n")
                else -> shellOutput()
            }
        }
        val warnings = mutableListOf<String>()
        val logger =
            java.util.logging.Logger.getLogger(BackupRestoreControllerImpl::class.java.name)
        val handler =
            object : java.util.logging.Handler() {
                override fun publish(record: java.util.logging.LogRecord) {
                    if (record.level == java.util.logging.Level.WARNING) {
                        warnings += record.message.orEmpty()
                    }
                }

                override fun flush() {}

                override fun close() {}
            }
        logger.addHandler(handler)
        try {
            controller.launchApp()
        } finally {
            logger.removeHandler(handler)
        }

        assertTrue(device.commands.any { it.startsWith("am start -W ") })
        assertTrue(
            warnings.any { "Keyguard is still showing" in it && FAKE_SERIAL in it },
            "Expected keyguard warning, got: $warnings",
        )
    }

    @Test
    fun launchAppDoesNotWarnWhenKeyguardIsDismissed() = runBlocking {
        device.onShell { command ->
            when {
                command == "dumpsys window" -> shellOutput("    isKeyguardShowing=false\n")
                command.contains("resolve-activity") ->
                    shellOutput("priority=0 isDefault=true\n$PACKAGE/$PACKAGE.MainActivity\n")
                else -> shellOutput()
            }
        }
        val warnings = mutableListOf<String>()
        val logger =
            java.util.logging.Logger.getLogger(BackupRestoreControllerImpl::class.java.name)
        val handler =
            object : java.util.logging.Handler() {
                override fun publish(record: java.util.logging.LogRecord) {
                    if (record.level == java.util.logging.Level.WARNING) {
                        warnings += record.message.orEmpty()
                    }
                }

                override fun flush() {}

                override fun close() {}
            }
        logger.addHandler(handler)
        try {
            controller.launchApp()
        } finally {
            logger.removeHandler(handler)
        }

        assertTrue(warnings.none { "Keyguard" in it }, "Unexpected keyguard warning: $warnings")
    }

    @Test
    fun launchAppQualifiesTheActivityClassWithTheApplicationId() = runBlocking {
        mapOf(
                ".MyActivity" to "$PACKAGE/.MyActivity",
                ".subpackage.MyActivity" to "$PACKAGE/.subpackage.MyActivity",
                "SimpleActivity" to "$PACKAGE/.SimpleActivity",
                "$PACKAGE.subpackage.MyActivity" to "$PACKAGE/$PACKAGE.subpackage.MyActivity",
                "com.other.library.MyActivity" to "$PACKAGE/com.other.library.MyActivity",
                "$PACKAGE.MainActivity\$Inner" to "$PACKAGE/$PACKAGE.MainActivity\$Inner",
                "com.other/.Explicit" to "com.other/.Explicit",
            )
            .forEach { (activityClass, component) ->
                controller.launchApp(activityClass)

                assertTrue(
                    device.commands.last().endsWith(" -n '$component'"),
                    "For $activityClass: ${device.commands.last()}",
                )
            }
        assertTrue(device.commands.none { it.contains("resolve-activity") })
    }

    @Test
    fun launchAppWithOnlyAnActionResolvesItWithinThePackage() = runBlocking {
        controller.launchApp(activityClass = null, action = "com.example.CUSTOM_ACTION")

        assertEquals("am start -W -a com.example.CUSTOM_ACTION -p $PACKAGE", device.commands.last())
        assertTrue(device.commands.none { it.contains("resolve-activity") })
    }

    @Test
    fun launchAppPassesTheActionAndExtras() = runBlocking {
        controller.launchApp(
            activityClass = ".MyActivity",
            intentExtras = linkedMapOf("foo" to "bar value", "baz" to "qux"),
            action = "android.intent.action.VIEW",
        )

        assertEquals(
            "am start -W -a android.intent.action.VIEW -n '$PACKAGE/.MyActivity' " +
                "--es foo 'bar value' --es baz 'qux'",
            device.commands.last(),
        )
    }

    @Test
    fun launchAppThrowsWhenTheActivityDoesNotExist() {
        device.onShell { command ->
            if (command.startsWith("am start")) {
                shellOutput(
                    "Starting: Intent { act=android.intent.action.MAIN " +
                        "cmp=$PACKAGE/.DoesNotExistActivity }\n" +
                        "Error type 3\n" +
                        "Error: Activity class {$PACKAGE/$PACKAGE.DoesNotExistActivity} " +
                        "does not exist.\n"
                )
            } else {
                null
            }
        }

        val e =
            assertFailsWith<IOException> {
                runBlocking { controller.launchApp(".DoesNotExistActivity") }
            }

        assertTrue(
            e.message.orEmpty().startsWith("Failed to start $PACKAGE/.DoesNotExistActivity "),
            e.message,
        )
    }

    @Test
    fun deviceOperationsRunOnTheApplication() = runBlocking {
        device.onShell { command ->
            when {
                command.startsWith("pm clear") -> shellOutput("Success\n")
                command == "pm path $PACKAGE" -> shellOutput("package:/data/app/a/base.apk\n")
                command == "pm uninstall $PACKAGE" -> shellOutput("Success\n")
                else -> shellOutput()
            }
        }

        assertEquals(controller, controller.stopApp())
        assertEquals(controller, controller.clearAppData())
        assertEquals(controller, controller.uninstallApp())
        assertEquals(controller, controller.clearDeviceLogs())
        assertEquals(
            controller,
            controller.pullFile("/sdcard/a.txt", tempFolder.root.toPath().resolve("a.txt")),
        )

        assertEquals(
            listOf(
                "am force-stop $PACKAGE",
                "am stack list",
                "am force-stop $PACKAGE",
                "pm clear $PACKAGE",
                "pm path $PACKAGE",
                "pm uninstall $PACKAGE",
                "logcat -c",
            ),
            device.commands,
        )
        assertEquals(listOf("/sdcard/a.txt"), device.pulledPaths)
    }

    @Test
    fun fetchDeviceLogsWritesTheLogcatEntriesOfTheLast30Seconds() = runBlocking {
        device.onShell { command ->
            if (command == "date +%s") shellOutput("1700000000\n")
            else shellOutput("line 1\nline 2\n")
        }
        val destination = tempFolder.root.toPath().resolve("logcat.txt")

        controller.fetchDeviceLogs(destination)

        assertEquals("line 1\nline 2\n", destination.toFile().readText())
        assertEquals("logcat -d -t 1699999970.000", device.commands.last())
    }

    @Test
    fun fetchDeviceLogsThrowsWithoutWritingTheFileWhenLogcatFails() {
        device.onShell { command ->
            if (command == "date +%s") shellOutput("1700000000\n")
            else shellOutput(stderr = "logcat: Unexpected EOF!\n", exitCode = 1)
        }
        val destination = tempFolder.root.toPath().resolve("logcat.txt")

        assertFailsWith<IOException> { runBlocking { controller.fetchDeviceLogs(destination) } }
        assertFalse(destination.toFile().exists())
    }

    @Test
    fun asyncMethodsCompleteWithTheController() {
        assertEquals(controller, controller.stopAppAsync().get())
        assertEquals(controller, controller.uninstallAppAsync().get())
    }

    @Test
    fun asyncMethodsPropagateRepeatedFailuresOnTheSameDevice() {
        device.onShell { command ->
            if (command.startsWith("pm clear")) shellOutput(stderr = "Failed\n", exitCode = 1)
            else null
        }

        val first = assertFailsWith<ExecutionException> { controller.clearAppDataAsync().get() }
        val second = assertFailsWith<ExecutionException> { controller.clearAppDataAsync().get() }

        assertIs<IOException>(first.cause)
        assertIs<IOException>(second.cause)
    }

    /** Other controllers can run on the same session, so closing one must leave it open. */
    @Test
    fun closeLeavesTheAdbSessionOpen() {
        controller.close()

        verify(device.session, never()).close()
    }

    @Test
    fun performBackupWritesTheLocalArchiveToTheOutputDirectory() = runBlocking {
        onHealthyDevice()

        val archive = controller.performBackup(BackupTransportMode.LOCAL, tempFolder.root.toPath())

        assertEquals(tempFolder.root.toPath(), archive.parent)
        assertTrue(
            Regex("""backup_local_[0-9a-f-]+\.zip""").matches(archive.fileName.toString()),
            archive.fileName.toString(),
        )
        assertTrue(archive.toFile().isFile)
    }

    @Test
    fun performBackupGivesUniqueNamesToRepeatedBackupsInTheSameDirectory() = runBlocking {
        onHealthyDevice()
        var backupIndex = 0
        onServiceBackup = { path ->
            writeServiceArchive(path, appBackup = "payload-${++backupIndex}".toByteArray())
        }
        val dir = outputDir()

        val localFirst = controller.performBackup(LOCAL, dir)
        val localSecond = controller.performBackup(LOCAL, dir)
        val cloudFirst = controller.performBackup(CLOUD, dir)
        val cloudSecond = controller.performBackup(CLOUD, dir)

        assertEquals(4, setOf(localFirst, localSecond, cloudFirst, cloudSecond).size)
        assertTrue(localFirst.toFile().isFile)
        assertTrue(localSecond.toFile().isFile)
        assertTrue(cloudFirst.toFile().isFile)
        assertTrue(cloudSecond.toFile().isFile)
        ZipFile(cloudFirst.toFile()).use { zip ->
            assertEquals(
                "payload-1",
                zip.getInputStream(zip.getEntry(BackupService.APP_DATA_FILE))
                    .readBytes()
                    .decodeToString(),
            )
        }
        ZipFile(cloudSecond.toFile()).use { zip ->
            assertEquals(
                "payload-2",
                zip.getInputStream(zip.getEntry(BackupService.APP_DATA_FILE))
                    .readBytes()
                    .decodeToString(),
            )
        }
    }

    @Test
    fun performRestoreUsesTheLocalTransportForALocalArchive() = runBlocking {
        onHealthyDevice()

        controller.performRestore(localArchive())

        assertEquals(
            listOf("date +%s", "dumpsys backup", "bmgr list transports", "bmgr restore 1 $PACKAGE"),
            device.commands,
        )
    }

    @Test
    fun performRestoreRestoresTheLocalArchiveThatPerformBackupWrote() = runBlocking {
        onHealthyDevice()
        val archive = controller.performBackup(LOCAL, outputDir())

        controller.performRestore(archive)

        assertTrue(device.commands.contains("bmgr restore 1 $PACKAGE"), "${device.commands}")
    }

    /** A LOCAL archive is recognized by what it holds, so it can be renamed or moved. */
    @Test
    fun performRestoreRecognizesALocalArchiveWhateverItsName() = runBlocking {
        onHealthyDevice()

        controller.performRestore(localArchive(name = "renamed.zip"))

        assertTrue(device.commands.contains("bmgr restore 1 $PACKAGE"), "${device.commands}")
    }

    @Test
    fun performRestoreRejectsTheLocalArchiveOfAnotherDevice() {
        onHealthyDevice()

        val e =
            assertFailsWith<IOException> {
                runBlocking { controller.performRestore(localArchive(serial = "emulator-5556")) }
            }

        assertTrue(e.message!!.startsWith("backup_local_device.zip is a LOCAL backup made on"))
        assertTrue(device.commands.none { it.startsWith("bmgr") }, "${device.commands}")
    }

    /** A file named like a LOCAL archive that isn't one goes to the backup service. */
    @Test
    fun performRestoreSendsAnArchiveThatIsNotALocalOneToTheBackupService() {
        val failure = BackupException(ErrorCode.INVALID_BACKUP_FILE, "File is not a valid backup")
        restoreServiceResult = BackupResult.Error(ErrorCode.INVALID_BACKUP_FILE, failure)
        val archive = tempFolder.newFile("backup_local_device.zip").toPath()

        val e =
            assertFailsWith<BackupRestoreException> {
                runBlocking { controller.performRestore(archive) }
            }

        assertSame(failure, e.rootCause())
        assertTrue(
            device.commands.none {
                it.startsWith("bmgr restore") || it.startsWith("bmgr transport")
            },
            "${device.commands}",
        )
    }

    @Test
    fun performBackupReturnsTheArchiveOfACloudBackup() = runBlocking {
        val archive = controller.performBackup(BackupTransportMode.CLOUD_ENCRYPTED, outputDir())

        assertEquals(outputDir(), archive.parent)
        assertTrue(
            Regex("""backup_cloud_encrypted_[0-9a-f-]+\.zip""")
                .matches(archive.fileName.toString()),
            archive.fileName.toString(),
        )
        assertTrue(archive.toFile().isFile)
    }

    /** The backup service backs up an app that is not stopped as it is, without a launch. */
    @Test
    fun performBackupOfACloudBackupLeavesAnAppThatIsNotStoppedAlone() = runBlocking {
        onHealthyDevice()

        controller.performBackup(BackupTransportMode.CLOUD_ENCRYPTED, outputDir())

        assertEquals(
            listOf(
                "dumpsys package $PACKAGE",
                "settings get secure backup_testing_flows_type",
            ),
            device.commands,
        )
    }

    /** A backup with neither app data nor authentication data has nothing to restore. */
    @Test
    fun performBackupThrowsAndDeletesTheArchiveWhenItHoldsNoAppData() {
        backupServiceResult = BackupResult.WithoutAppData

        val e =
            assertFailsWith<IOException> {
                runBlocking {
                    controller.performBackup(BackupTransportMode.CLOUD_ENCRYPTED, outputDir())
                }
            }

        assertEquals(
            "Backup (CLOUD_ENCRYPTED) of $PACKAGE contains no app data, because the app does not " +
                "allow backups (android:allowBackup=\"false\")",
            e.message,
        )
        assertTrue(outputDir().toFile().list().isNullOrEmpty())
    }

    @Test
    fun performBackupAllowsWithoutAppDataWhenArchiveContainsAuthBackup() = runBlocking {
        backupServiceResult = BackupResult.WithoutAppData
        onServiceBackup = { path -> writeServiceArchive(path, authBackup = byteArrayOf(1, 2, 3)) }

        val archive = controller.performBackup(BackupTransportMode.DEVICE_TO_DEVICE, outputDir())

        assertTrue(archive.toFile().isFile)
        assertEquals(3L, BackupRestoreControllerImpl.authBackupByteSize(archive.toFile()))
    }

    @Test
    fun performBackupRejectsWithoutAppDataWhenTheAuthBackupIsEmpty() {
        backupServiceResult = BackupResult.WithoutAppData
        onServiceBackup = { path -> writeServiceArchive(path, authBackup = ByteArray(0)) }

        assertFailsWith<IOException> {
            runBlocking {
                controller.performBackup(BackupTransportMode.DEVICE_TO_DEVICE, outputDir())
            }
        }

        assertTrue(outputDir().toFile().list().isNullOrEmpty())
    }

    @Test
    fun performBackupRejectsWithoutAppDataInTheCloudModesEvenWithAuthBackup() {
        backupServiceResult = BackupResult.WithoutAppData
        onServiceBackup = { path -> writeServiceArchive(path, authBackup = byteArrayOf(1, 2, 3)) }

        for (mode in listOf(CLOUD, BackupTransportMode.CLOUD_UNENCRYPTED)) {
            val e =
                assertFailsWith<IOException> {
                    runBlocking { controller.performBackup(mode, outputDir()) }
                }

            assertEquals(
                "Backup ($mode) of $PACKAGE contains no app data, because the app does not " +
                    "allow backups (android:allowBackup=\"false\")",
                e.message,
            )
            assertTrue(outputDir().toFile().list().isNullOrEmpty())
        }
    }

    @Test
    fun performBackupClearsAuthBackupInCloudUnencryptedArchive() = runBlocking {
        onServiceBackup = { path ->
            writeServiceArchive(
                path,
                appBackup = "app-bytes".toByteArray(),
                authBackup = "secret-key".toByteArray(),
            )
        }

        val archive = controller.performBackup(BackupTransportMode.CLOUD_UNENCRYPTED, outputDir())

        assertEquals(listOf(archive.fileName.toString()), outputDir().toFile().list()?.toList())
        assertEquals(0L, BackupRestoreControllerImpl.authBackupByteSize(archive.toFile()))
        ZipFile(archive.toFile()).use { zip ->
            assertNotNull(zip.getEntry(BackupService.AUTH_DATA_FILE))
            assertEquals(
                "app-bytes",
                zip.getInputStream(zip.getEntry(BackupService.APP_DATA_FILE))
                    .readBytes()
                    .decodeToString(),
            )
            assertEquals(
                "metadata",
                zip.getInputStream(zip.getEntry(BackupService.METADATA_FILE))
                    .readBytes()
                    .decodeToString(),
            )
        }
    }

    /** An archive that may still have authentication data must not stay behind as a backup. */
    @Test
    fun performBackupDeletesACloudUnencryptedArchiveThatItCannotRead() {
        onServiceBackup = { path -> path.toFile().writeText("not a zip file") }

        val e =
            assertFailsWith<IOException> {
                runBlocking {
                    controller.performBackup(BackupTransportMode.CLOUD_UNENCRYPTED, outputDir())
                }
            }

        assertTrue(
            Regex(
                    """Failed to remove authentication data from backup_cloud_unencrypted_[0-9a-f-]+\.zip"""
                )
                .matches(e.message.orEmpty()),
            e.message,
        )
        assertTrue(outputDir().toFile().list().isNullOrEmpty())
    }

    @Test
    fun performBackupLogsAndPublishesRestoreCredentialBytesAndCloudCaveat() = runBlocking {
        val keyBytes = ByteArray(162) { 7 }

        // 1. DEVICE_TO_DEVICE with a restore credential logs byte size without the cloud caveat.
        onServiceBackup = { path -> writeServiceArchive(path, authBackup = keyBytes) }
        val d2dLogs = infoLogsOf {
            runBlocking {
                controller.performBackup(BackupTransportMode.DEVICE_TO_DEVICE, outputDir())
            }
        }
        assertEquals("162", publishedMetrics[BackupReportKeys.RESTORE_CREDENTIAL_BYTES])
        assertTrue(
            d2dLogs.any { it.contains("holds a restore credential (auth_backup, 162 bytes)") },
            "$d2dLogs",
        )
        assertTrue(
            d2dLogs.none { it.contains("cloud testing flows restore local-only keys too") },
            "$d2dLogs",
        )

        // 2. CLOUD_ENCRYPTED with a restore credential logs both byte size and the cloud caveat.
        val cloudEncLogs = infoLogsOf {
            runBlocking {
                controller.performBackup(BackupTransportMode.CLOUD_ENCRYPTED, outputDir())
            }
        }
        assertEquals("162", publishedMetrics[BackupReportKeys.RESTORE_CREDENTIAL_BYTES])
        assertTrue(
            cloudEncLogs.any { it.contains("holds a restore credential (auth_backup, 162 bytes)") },
            "$cloudEncLogs",
        )
        assertTrue(
            cloudEncLogs.any { it.contains("cloud testing flows restore local-only keys too") },
            "$cloudEncLogs",
        )

        // 3. CLOUD_UNENCRYPTED strips auth_backup, reports 0 bytes, and logs clearly without
        // caveat.
        val cloudUnencLogs = infoLogsOf {
            runBlocking {
                controller.performBackup(BackupTransportMode.CLOUD_UNENCRYPTED, outputDir())
            }
        }
        assertEquals("0", publishedMetrics[BackupReportKeys.RESTORE_CREDENTIAL_BYTES])
        assertTrue(
            cloudUnencLogs.any {
                it.contains("Removed restore credential (auth_backup)") &&
                    it.contains("holds no restore credential")
            },
            "$cloudUnencLogs",
        )
        assertTrue(
            cloudUnencLogs.none { it.contains("cloud testing flows restore local-only keys too") },
            "$cloudUnencLogs",
        )

        // 4. Archive with no auth_backup reports 0 bytes and logs no restore credential.
        onServiceBackup = { path -> writeServiceArchive(path, authBackup = null) }
        val emptyKeyLogs = infoLogsOf {
            runBlocking {
                controller.performBackup(BackupTransportMode.DEVICE_TO_DEVICE, outputDir())
            }
        }
        assertEquals("0", publishedMetrics[BackupReportKeys.RESTORE_CREDENTIAL_BYTES])
        assertTrue(
            emptyKeyLogs.any { it.contains("holds no restore credential.") },
            "$emptyKeyLogs",
        )
    }

    @Test
    fun performBackupThrowsAFailureOfTheBackupServiceAsAnIOException() {
        val failure = BackupException(ErrorCode.APP_NOT_INSTALLED, "$PACKAGE is not installed")
        backupServiceResult = BackupResult.Error(ErrorCode.APP_NOT_INSTALLED, failure)

        val e =
            assertFailsWith<BackupRestoreException> {
                runBlocking {
                    controller.performBackup(BackupTransportMode.CLOUD_ENCRYPTED, outputDir())
                }
            }

        assertEquals("$PACKAGE is not installed", e.message)
        assertSame(failure, e.rootCause())
        assertEquals(BackupErrorCode.BACKUP_FAILED, e.errorCode)
    }

    @Test
    fun performRestoreThrowsAFailureOfTheBackupServiceAsAnIOException() {
        val failure = BackupException(ErrorCode.INVALID_BACKUP_FILE, "File is not a valid backup")
        restoreServiceResult = BackupResult.Error(ErrorCode.INVALID_BACKUP_FILE, failure)
        val archive = tempFolder.newFile("backup_cloud_encrypted_device.zip").toPath()

        val e =
            assertFailsWith<BackupRestoreException> {
                runBlocking { controller.performRestore(archive) }
            }

        assertEquals("File is not a valid backup", e.message)
        assertSame(failure, e.rootCause())
        assertEquals(BackupErrorCode.RESTORE_FAILED, e.errorCode)
    }

    @Test
    fun performRestoreRejectsAGmsArchiveOfAnotherApp() {
        var serviceRestores = 0
        onServiceRestore = { serviceRestores++ }
        val cases =
            listOf(
                BackupType.CLOUD to "CLOUD_ENCRYPTED",
                BackupType.CLOUD_UNENCRYPTED to "CLOUD_UNENCRYPTED",
                BackupType.DEVICE_TO_DEVICE to "DEVICE_TO_DEVICE",
            )

        for ((backupType, modeName) in cases) {
            val name = "backup_${backupType.name.lowercase()}.zip"
            val archive = serviceArchiveWithMetadata(name, "com.example.other", backupType)

            val e =
                assertFailsWith<IOException> { runBlocking { controller.performRestore(archive) } }

            assertEquals(
                "$name is a $modeName backup of com.example.other, not of $PACKAGE",
                e.message,
            )
        }
        assertEquals(0, serviceRestores)
        assertTrue(device.commands.isEmpty(), "${device.commands}")
    }

    @Test
    fun performRestoreRestoresAGmsArchiveWithMatchingApplicationId() = runBlocking {
        var serviceRestores = 0
        onServiceRestore = { serviceRestores++ }
        val archive =
            serviceArchiveWithMetadata(
                "backup_cloud_encrypted_device.zip",
                PACKAGE,
                BackupType.CLOUD,
            )

        assertSame(controller, controller.performRestore(archive))
        assertEquals(1, serviceRestores)
    }

    @Test
    fun performRestoreForwardsArchiveWithMissingOrUnreadableMetadataToBackupService() {
        var serviceRestores = 0
        onServiceRestore = { serviceRestores++ }
        val failure = BackupException(ErrorCode.INVALID_BACKUP_FILE, "File is not a valid backup")
        restoreServiceResult = BackupResult.Error(ErrorCode.INVALID_BACKUP_FILE, failure)
        val missingMetadata =
            tempFolder.newFile("missing_metadata.zip").toPath().also { path ->
                ZipOutputStream(Files.newOutputStream(path)).use { zip ->
                    zip.putNextEntry(ZipEntry(BackupService.APP_DATA_FILE))
                    zip.closeEntry()
                }
            }
        val malformedMetadata =
            tempFolder.newFile("malformed_metadata.zip").toPath().also { writeServiceArchive(it) }
        val unreadableArchive =
            tempFolder.newFile("unreadable_archive.zip").toPath().also {
                it.toFile().writeText("not-a-zip")
            }

        for (archive in listOf(missingMetadata, malformedMetadata, unreadableArchive)) {
            val e =
                assertFailsWith<BackupRestoreException> {
                    runBlocking { controller.performRestore(archive) }
                }
            assertSame(failure, e.rootCause())
        }
        assertEquals(3, serviceRestores)
    }

    @Test
    fun performRestoreThrowsWhenTheBackupServiceRestoresNoAppData() {
        restoreServiceResult = BackupResult.WithoutAppData
        val archive = tempFolder.newFile("backup_cloud_encrypted_device.zip").toPath()

        val e = assertFailsWith<IOException> { runBlocking { controller.performRestore(archive) } }

        assertEquals(
            "Restore of $PACKAGE from backup_cloud_encrypted_device.zip restored no app data",
            e.message,
        )
    }

    /** Google Play services reports the restore of an app that it skips as successful. */
    @Test
    fun performRestoreThrowsWhenGooglePlayServicesLogsThatItSkippedTheApp() {
        val events = mutableListOf<String>()
        onServiceRestore = { events += "restore" }
        device.onShell { command ->
            events += command
            when {
                command == "date +%s" -> shellOutput("1700000000\n")
                command.startsWith("logcat") ->
                    shellOutput(
                        "10-14 07:21:50.666 18335 18694 I Backup  : [CacheRestoreHelper] " +
                            "Package $PACKAGE is not eligible for D2D restore: " +
                            "INELIGIBLE_DENYLISTED\n"
                    )
                else -> null
            }
        }
        val archive = tempFolder.newFile("backup_cloud_encrypted_device.zip").toPath()

        val e = assertFailsWith<IOException> { runBlocking { controller.performRestore(archive) } }

        assertEquals(
            "Restore of $PACKAGE from backup_cloud_encrypted_device.zip restored no app data: " +
                "Google Play services skipped the app as not eligible for restore " +
                "(INELIGIBLE_DENYLISTED)",
            e.message,
        )
        // Only the entries logged since the restore started are read.
        assertEquals(
            listOf(
                "input keyevent KEYCODE_HOME",
                "date +%s",
                "settings get secure backup_testing_flows_type",
                "restore",
                "logcat -d -t 1700000000.000",
            ),
            events,
        )
    }

    @Test
    fun performRestoreSucceedsWhenGooglePlayServicesLogsNoSkipOfTheApp() = runBlocking {
        device.onShell { command ->
            when {
                command == "date +%s" -> shellOutput("1700000000\n")
                command.startsWith("logcat") ->
                    shellOutput(
                        "10-14 07:29:35.360   686  1708 D BackupManagerService: restoreFinished " +
                            "packageName=$PACKAGE\n"
                    )
                else -> null
            }
        }
        val archive = tempFolder.newFile("backup_cloud_encrypted_device.zip").toPath()

        assertSame(controller, controller.performRestore(archive))
        assertEquals("logcat -d -t 1700000000.000", device.commands.last())
    }

    @Test
    fun performRestoreSucceedsWhenAppBackupIsEmptyOrDisallowedButAuthDataWasRestored() =
        runBlocking {
            val archive = outputDir().resolve("backup_device_to_device_device.zip")
            writeServiceArchive(archive, authBackup = byteArrayOf(1, 2, 3, 4))
            for (skipLine in
                listOf(
                    "[CacheRestoreHelper] Skipping restore of package: $PACKAGE, as the " +
                        "corresponding backup file is empty.",
                    "[CacheRestoreHelper] Skipping restore of package: $PACKAGE as allow_backup " +
                        "is set to false.",
                )) {
                device.onShell { command ->
                    when {
                        command == "date +%s" -> shellOutput("1700000000\n")
                        command.startsWith("logcat") ->
                            shellOutput(
                                RESTORED_KEY_LOG +
                                    "10-14 07:21:50.800 18335 18694 I Backup  : $skipLine\n"
                            )
                        else -> null
                    }
                }

                assertSame(controller, controller.performRestore(archive))
            }
        }

    @Test
    fun performRestoreThrowsWhenEmptyBackupHasAuthEntryButBlockstoreWriteIsMissing() {
        val archive = outputDir().resolve("backup_device_to_device_device.zip")
        writeServiceArchive(archive, authBackup = byteArrayOf(1, 2, 3, 4))
        device.onShell { command ->
            when {
                command == "date +%s" -> shellOutput("1700000000\n")
                command.startsWith("logcat") ->
                    shellOutput(
                        "10-14 07:21:50.666 18335 18694 I Backup  : [TestingFlowsUtils] " +
                            "Restore Credential Key present for package: $PACKAGE\n" +
                            "10-14 07:21:50.800 18335 18694 I Backup  : [CacheRestoreHelper] " +
                            "Skipping restore of package: $PACKAGE, as the corresponding backup " +
                            "file is empty.\n"
                    )
                else -> null
            }
        }

        val e = assertFailsWith<IOException> { runBlocking { controller.performRestore(archive) } }

        assertTrue(e.message.orEmpty().contains("because its backup is empty"), e.message)
    }

    @Test
    fun performRestoreThrowsWhenAppIsIneligibleEvenIfAuthDataWasRestored() {
        val archive = outputDir().resolve("backup_device_to_device_device.zip")
        writeServiceArchive(archive, authBackup = byteArrayOf(1, 2, 3, 4))
        device.onShell { command ->
            when {
                command == "date +%s" -> shellOutput("1700000000\n")
                command.startsWith("logcat") ->
                    shellOutput(
                        RESTORED_KEY_LOG +
                            "10-14 07:21:50.800 18335 18694 I Backup  : [CacheRestoreHelper] " +
                            "Package $PACKAGE is not eligible for D2D restore: " +
                            "INELIGIBLE_FIRST_PARTY\n"
                    )
                else -> null
            }
        }

        val e = assertFailsWith<IOException> { runBlocking { controller.performRestore(archive) } }

        assertTrue(e.message.orEmpty().contains("INELIGIBLE_FIRST_PARTY"), e.message)
        assertTrue(
            e.message.orEmpty().contains("Restore Credential Key present for package: $PACKAGE"),
            e.message,
        )
        assertTrue(
            e.message.orEmpty().contains("Written 4 out of 4 bytes to Blockstore."),
            e.message,
        )
    }

    @Test
    fun performRestoreThrowsWhenAndroidSkipsALocalRestoreForVersionDowngrade() {
        onHealthyDevice { command ->
            when {
                command == "date +%s" -> shellOutput("1700000000\n")
                command.startsWith("logcat") ->
                    shellOutput(
                        "10-14 07:21:50.666   686  1708 I BackupManagerService: " +
                            "Package $PACKAGE: Source version 14 > installed version 13\n"
                    )
                else -> null
            }
        }

        val e =
            assertFailsWith<IOException> {
                runBlocking { controller.performRestore(localArchive()) }
            }

        assertTrue(
            e.message.orEmpty().contains("source version 14 > installed version 13"),
            e.message,
        )
        assertTrue(
            e.message.orEmpty().contains("android:restoreAnyVersion=\"true\""),
            e.message,
        )
        assertEquals("logcat -d -t 1700000000.000", device.commands.last())
    }

    @Test
    fun performRestoreThrowsWhenAndroidSkipsRestoreForSignatureMismatchOrMissingMetadata() {
        val cases =
            listOf(
                "Signature mismatch restoring $PACKAGE" to "signing certificate",
                "No metadata for $PACKAGE" to "package metadata (@pm@) is missing",
            )
        for ((logLine, expectedPhrase) in cases) {
            onHealthyDevice { command ->
                when {
                    command == "date +%s" -> shellOutput("1700000000\n")
                    command.startsWith("logcat") ->
                        shellOutput(
                            "10-14 07:21:50.666   686  1708 W BackupManagerService: $logLine\n"
                        )
                    else -> null
                }
            }

            val localError =
                assertFailsWith<IOException> {
                    runBlocking { controller.performRestore(localArchive()) }
                }
            assertTrue(localError.message.orEmpty().contains(expectedPhrase), localError.message)

            val cloudArchive = tempFolder.newFile().toPath()
            writeServiceArchive(cloudArchive, appBackup = byteArrayOf(1, 2))
            val cloudError =
                assertFailsWith<IOException> {
                    runBlocking { controller.performRestore(cloudArchive) }
                }
            assertTrue(cloudError.message.orEmpty().contains(expectedPhrase), cloudError.message)
        }
    }

    @Test
    fun performRestoreReportsMissingPmMetadataEvenWhenLocalBmgrFailsWithTransportError() {
        onHealthyDevice { command ->
            when {
                command == "date +%s" -> shellOutput("1700000000\n")
                command == "bmgr restore 1 $PACKAGE" ->
                    shellOutput(
                        "Scheduling restore: Local disk image\n" +
                            "restoreStarting: 1 packages\n" +
                            "restoreFinished: -1000\n" +
                            "done\n"
                    )
                command.startsWith("logcat") ->
                    shellOutput(
                        "10-14 07:21:50.666   686  1708 E BackupManagerService: " +
                            "PM agent has no metadata, so not restoring\n"
                    )
                else -> null
            }
        }

        val e =
            assertFailsWith<BackupRestoreException> {
                runBlocking { controller.performRestore(localArchive()) }
            }

        assertEquals(BackupErrorCode.RESTORE_FAILED, e.errorCode)
        assertTrue(e.message.orEmpty().contains("package metadata (@pm@) is missing"), e.message)
    }

    @Test
    fun performRestorePreservesBmgrInitFailedWithoutMaskingFromStaleLogcat() {
        onHealthyDevice { command ->
            when {
                command == "date +%s" -> shellOutput("1700000000\n")
                command == "dumpsys backup" ->
                    shellOutput(backupDump(enabled = true, GMS_TRANSPORT))
                command == "bmgr transport '$LOCAL_TRANSPORT'" ->
                    shellOutput("Error: transport not found\n", exitCode = 1)
                command.startsWith("logcat") ->
                    shellOutput(
                        "10-14 07:21:50.666   686  1708 W BackupManagerService: " +
                            "Package $PACKAGE: Source version 20 > installed version 10\n"
                    )
                else -> null
            }
        }

        val e =
            assertFailsWith<BackupRestoreException> {
                runBlocking { controller.performRestore(localArchive()) }
            }

        assertEquals(BackupErrorCode.BMGR_INIT_FAILED, e.errorCode)
        assertTrue(e.message.orEmpty().contains("Failed to select backup transport"), e.message)
        assertFalse(e.message.orEmpty().contains("Source version"), e.message)
        assertTrue(device.commands.none { it.startsWith("logcat") }, "${device.commands}")
    }

    @Test
    fun performRestoreLogsAndPublishesRestoreCredentialRestoredFlag() = runBlocking {
        val withKey = tempFolder.newFile().toPath()
        writeServiceArchive(withKey, authBackup = ByteArray(162) { 1 })
        val withoutKey = tempFolder.newFile().toPath()
        writeServiceArchive(withoutKey, authBackup = null)

        // 1. Key in archive and written to Blockstore -> true.
        device.onShell { command ->
            when {
                command == "date +%s" -> shellOutput("1700000000\n")
                command.startsWith("logcat") -> shellOutput(RESTORED_KEY_LOG)
                else -> null
            }
        }
        val restoredLogs = infoLogsOf { runBlocking { controller.performRestore(withKey) } }
        assertEquals("true", publishedMetrics[BackupReportKeys.RESTORE_CREDENTIAL_RESTORED])
        assertTrue(
            restoredLogs.any { it.contains("restored a restore credential (auth_backup)") },
            "$restoredLogs",
        )

        // 2. Key in archive but Blockstore write failed -> false.
        device.onShell { command ->
            when {
                command == "date +%s" -> shellOutput("1700000000\n")
                command.startsWith("logcat") ->
                    shellOutput(
                        "10-14 07:21:50.666 18335 18694 I Backup  : [TestingFlowsUtils] " +
                            "Restore Credential Key present for package: $PACKAGE\n" +
                            "10-14 07:21:50.700 18335 18694 E Backup  : [TestingFlowsUtils] " +
                            "Failed to set restore credential key in Blockstore.\n"
                    )
                else -> null
            }
        }
        val failedKeyLogs = infoLogsOf { runBlocking { controller.performRestore(withKey) } }
        assertEquals("false", publishedMetrics[BackupReportKeys.RESTORE_CREDENTIAL_RESTORED])
        assertTrue(
            failedKeyLogs.any { it.contains("did not restore the restore credential") },
            "$failedKeyLogs",
        )

        // 3. Archive has no key -> false.
        device.onShell { command ->
            when {
                command == "date +%s" -> shellOutput("1700000000\n")
                command.startsWith("logcat") -> shellOutput("")
                else -> null
            }
        }
        val noKeyLogs = infoLogsOf { runBlocking { controller.performRestore(withoutKey) } }
        assertEquals("false", publishedMetrics[BackupReportKeys.RESTORE_CREDENTIAL_RESTORED])
        assertTrue(
            noKeyLogs.any { it.contains("No restore credential was restored") },
            "$noKeyLogs",
        )
    }

    @Test
    fun performRestoreIncludesPlayServicesRestoreCredentialLogsWhenRestoreServiceFails() {
        val failure = BackupException(ErrorCode.UNEXPECTED_ERROR, "Restore failed")
        restoreServiceResult = BackupResult.Error(ErrorCode.UNEXPECTED_ERROR, failure)
        device.onShell { command ->
            when {
                command == "date +%s" -> shellOutput("1700000000\n")
                command.startsWith("logcat") ->
                    shellOutput(
                        "10-14 07:21:50.666 18335 18694 E Backup  : [TestingFlowsUtils] " +
                            "Failed to set restore credential key in Blockstore.\n"
                    )
                else -> null
            }
        }
        val archive = tempFolder.newFile().toPath()
        writeServiceArchive(archive, authBackup = byteArrayOf(1, 2, 3))

        val e =
            assertFailsWith<BackupRestoreException> {
                runBlocking { controller.performRestore(archive) }
            }

        assertEquals(BackupErrorCode.RESTORE_FAILED, e.errorCode)
        assertSame(failure, e.rootCause())
        assertTrue(
            e.message.orEmpty().contains("Google Play services restore credential logs:"),
            e.message,
        )
        assertTrue(
            e.message.orEmpty().contains("Failed to set restore credential key in Blockstore."),
            e.message,
        )
    }

    /** The log only explains a skip, so a log that cannot be read leaves the restore successful. */
    @Test
    fun performRestoreSucceedsWhenLogcatCannotBeRead() = runBlocking {
        device.onShell { command ->
            when {
                command == "date +%s" -> shellOutput("1700000000\n")
                command.startsWith("logcat") ->
                    shellOutput(stderr = "logcat: Unexpected EOF!\n", exitCode = 1)
                else -> null
            }
        }
        val archive = tempFolder.newFile("backup_cloud_encrypted_device.zip").toPath()

        assertSame(controller, controller.performRestore(archive))
    }

    @Test
    fun performRestoreDoesNotReadLogcatWhenTheDeviceClockCannotBeRead() = runBlocking {
        device.onShell { command ->
            if (command == "date +%s") shellOutput(stderr = "date: not found\n", exitCode = 127)
            else null
        }
        val archive = tempFolder.newFile("backup_cloud_encrypted_device.zip").toPath()

        assertSame(controller, controller.performRestore(archive))
        assertTrue(device.commands.none { it.startsWith("logcat") }, "${device.commands}")
    }

    @Test
    fun performRestoreThrowsWhenGooglePlayServicesIsTooOldToRestoreOnApi37() {
        val controller = controllerOnApi(37)
        var serviceRestores = 0
        onServiceRestore = { serviceRestores++ }
        device.onShell(gmsAnswers(gmsVersionCode = 263238038))
        val archive = tempFolder.newFile("backup_cloud_encrypted_device.zip").toPath()

        val e =
            assertFailsWith<BackupRestoreException> {
                runBlocking { controller.performRestore(archive) }
            }

        assertEquals(BackupErrorCode.GMSCORE_OUTDATED_OR_MISSING, e.errorCode)
        assertEquals(
            "Can't restore the backup on $FAKE_SERIAL: Google Play services 26.32.38 is too old. " +
                "On Android 16 QPR2 (API level 36.1) and higher, restoring cloud and " +
                "device-to-device backups requires Google Play services 26.33.30 or higher. " +
                "Update Google Play services through the Play Store on the device, or use a " +
                "system image that comes with a newer version",
            e.message,
        )
        assertEquals(0, serviceRestores)
        assertEquals(
            listOf("pm list packages --show-versioncode com.google.android.gms"),
            device.commands,
        )
    }

    @Test
    fun performRestoreThrowsWhenGooglePlayServicesIsTooOldToRestoreOnApi36Point1() {
        val controller = controllerOnApi(36)
        device.onShell(gmsAnswers(gmsVersionCode = 263238038, sdkMinor = "1"))
        val archive = tempFolder.newFile("backup_cloud_encrypted_device.zip").toPath()

        val e =
            assertFailsWith<BackupRestoreException> {
                runBlocking { controller.performRestore(archive) }
            }

        assertEquals(BackupErrorCode.GMSCORE_OUTDATED_OR_MISSING, e.errorCode)
    }

    @Test
    fun performRestoreThrowsWhenGooglePlayServicesIsTooOldOnApi36ViaSdkFull() {
        for ((index, sdkFull) in listOf("36.1", "  36.1 ", "37.0").withIndex()) {
            val controller = controllerOnApi(36)
            var serviceRestores = 0
            onServiceRestore = { serviceRestores++ }
            device.onShell(gmsAnswers(gmsVersionCode = 263238038, sdkFull = sdkFull))
            val archive = tempFolder.newFile("backup_cloud_encrypted_sdkfull_$index.zip").toPath()
            val before = device.commands.size

            val e =
                assertFailsWith<BackupRestoreException> {
                    runBlocking { controller.performRestore(archive) }
                }

            val iterCommands = device.commands.drop(before)
            assertEquals(BackupErrorCode.GMSCORE_OUTDATED_OR_MISSING, e.errorCode, "sdk='$sdkFull'")
            assertEquals(0, serviceRestores, "sdk_full='$sdkFull'")
            assertEquals(
                listOf(
                    "getprop ro.build.version.sdk_full",
                    "pm list packages --show-versioncode com.google.android.gms",
                ),
                iterCommands,
                "sdk_full='$sdkFull'",
            )
        }
    }

    /** Android 15 (API level 35) restores without probing the minor SDK or Play services. */
    @Test
    fun performRestoreDoesNotCheckTheGooglePlayServicesVersionOnApi35() = runBlocking {
        val controller = controllerOnApi(35)
        var serviceRestores = 0
        onServiceRestore = { serviceRestores++ }
        device.onShell(gmsAnswers(gmsVersionCode = 263238038))
        val archive = tempFolder.newFile("backup_cloud_encrypted_device.zip").toPath()

        assertSame(controller, controller.performRestore(archive))
        assertEquals(1, serviceRestores)
        assertTrue(device.commands.none { it == "getprop ro.build.version.sdk_full" })
        assertTrue(device.commands.none { it == "getprop ro.build.version.sdk_minor" })
        assertTrue(device.commands.none { it.startsWith("pm list packages") }, "${device.commands}")
    }

    /** Android 16 (API level 36.0) restores with any version of Google Play services. */
    @Test
    fun performRestoreDoesNotCheckTheGooglePlayServicesVersionOnApi36() = runBlocking {
        for (sdkMinor in listOf("", "0")) {
            val controller = controllerOnApi(36)
            var serviceRestores = 0
            onServiceRestore = { serviceRestores++ }
            device.onShell(gmsAnswers(gmsVersionCode = 263238038, sdkMinor = sdkMinor))
            val archive =
                tempFolder
                    .newFile("backup_cloud_encrypted_api36_${sdkMinor.ifEmpty { "unset" }}.zip")
                    .toPath()
            val before = device.commands.size

            assertSame(controller, controller.performRestore(archive))
            val iterCommands = device.commands.drop(before)
            assertEquals(1, serviceRestores, "sdk_minor='$sdkMinor'")
            assertTrue(
                iterCommands.contains("getprop ro.build.version.sdk_minor"),
                "sdk_minor='$sdkMinor': $iterCommands",
            )
            assertTrue(
                iterCommands.none { it.startsWith("pm list packages") },
                "sdk_minor='$sdkMinor': $iterCommands",
            )
        }
    }

    @Test
    fun performRestoreGoesAheadWhenGooglePlayServicesIsRecentEnoughOnApi36Point1() = runBlocking {
        val controller = controllerOnApi(36)
        var serviceRestores = 0
        onServiceRestore = { serviceRestores++ }
        device.onShell(gmsAnswers(gmsVersionCode = 263330038, sdkMinor = "1"))
        val archive = tempFolder.newFile("backup_cloud_encrypted_device.zip").toPath()

        assertSame(controller, controller.performRestore(archive))
        assertEquals(1, serviceRestores)
        assertTrue(device.commands.contains("getprop ro.build.version.sdk_minor"))
        assertTrue(
            device.commands.contains("pm list packages --show-versioncode com.google.android.gms")
        )
    }

    /** Valid `sdk_full` below 36.1 takes precedence over `sdk_minor` without checking it. */
    @Test
    fun performRestoreDoesNotCheckGmsOnApi36WhenSdkFullIsBelow36Point1() = runBlocking {
        val cases = listOf("36.0" to "", "36.0" to "1", "36" to "")
        for ((index, case) in cases.withIndex()) {
            val (sdkFull, sdkMinor) = case
            val controller = controllerOnApi(36)
            var serviceRestores = 0
            onServiceRestore = { serviceRestores++ }
            device.onShell(
                gmsAnswers(gmsVersionCode = 263238038, sdkMinor = sdkMinor, sdkFull = sdkFull)
            )
            val archive =
                tempFolder.newFile("backup_cloud_encrypted_sdkfull_low_$index.zip").toPath()
            val before = device.commands.size

            assertSame(controller, controller.performRestore(archive))
            val iterCommands = device.commands.drop(before)
            assertEquals(1, serviceRestores, "sdk_full='$sdkFull' sdk_minor='$sdkMinor'")
            assertTrue(
                iterCommands.contains("getprop ro.build.version.sdk_full"),
                "sdk_full='$sdkFull': $iterCommands",
            )
            assertTrue(
                iterCommands.none { it == "getprop ro.build.version.sdk_minor" },
                "sdk_full='$sdkFull': $iterCommands",
            )
            assertTrue(
                iterCommands.none { it.startsWith("pm list packages") },
                "sdk_full='$sdkFull': $iterCommands",
            )
        }
    }

    @Test
    fun performRestoreGoesAheadOnApi36WhenSdkFullIs36Point1AndGmsIsRecentEnough() = runBlocking {
        val controller = controllerOnApi(36)
        var serviceRestores = 0
        onServiceRestore = { serviceRestores++ }
        device.onShell(gmsAnswers(gmsVersionCode = 263330038, sdkFull = "36.1"))
        val archive = tempFolder.newFile("backup_cloud_encrypted_device.zip").toPath()

        assertSame(controller, controller.performRestore(archive))
        assertEquals(1, serviceRestores)
        assertTrue(device.commands.contains("getprop ro.build.version.sdk_full"))
        assertTrue(device.commands.none { it == "getprop ro.build.version.sdk_minor" })
        assertTrue(
            device.commands.contains("pm list packages --show-versioncode com.google.android.gms")
        )
    }

    @Test
    fun performRestoreFallsBackToSdkMinorWhenSdkFullIsMalformed() = runBlocking {
        val malformedValues = listOf("36.1.0", "abc", "36.abc", "36.", ".1", "36.-1")
        for ((index, sdkFull) in malformedValues.withIndex()) {
            val controller = controllerOnApi(36)
            device.onShell(
                gmsAnswers(gmsVersionCode = 263238038, sdkMinor = "1", sdkFull = sdkFull)
            )
            val archive =
                tempFolder.newFile("backup_cloud_encrypted_sdkfull_bad_$index.zip").toPath()
            val before = device.commands.size

            val e = assertFailsWith<BackupRestoreException> { controller.performRestore(archive) }
            val iterCommands = device.commands.drop(before)
            assertEquals(BackupErrorCode.GMSCORE_OUTDATED_OR_MISSING, e.errorCode, "sdk='$sdkFull'")
            assertTrue(
                iterCommands.contains("getprop ro.build.version.sdk_minor"),
                "sdk_full='$sdkFull': $iterCommands",
            )
        }
        val controller = controllerOnApi(36)
        var serviceRestores = 0
        onServiceRestore = { serviceRestores++ }
        device.onShell(gmsAnswers(gmsVersionCode = 263238038, sdkMinor = "0", sdkFull = "36.1.0"))
        val archive = tempFolder.newFile("backup_cloud_encrypted_sdkfull_bad_zero.zip").toPath()
        val before = device.commands.size

        assertSame(controller, controller.performRestore(archive))
        val iterCommands = device.commands.drop(before)
        assertEquals(1, serviceRestores)
        assertTrue(iterCommands.contains("getprop ro.build.version.sdk_minor"), "$iterCommands")
        assertTrue(iterCommands.none { it.startsWith("pm list packages") }, "$iterCommands")
    }

    @Test
    fun performRestoreGoesAheadWhenGooglePlayServicesIsRecentEnoughOnApi37() = runBlocking {
        val controller = controllerOnApi(37)
        var serviceRestores = 0
        onServiceRestore = { serviceRestores++ }
        device.onShell(gmsAnswers(gmsVersionCode = 263330038))
        val archive = tempFolder.newFile("backup_cloud_encrypted_device.zip").toPath()

        assertSame(controller, controller.performRestore(archive))
        assertEquals(1, serviceRestores)
    }

    /** The backup service reports a device without Google Play services itself. */
    @Test
    fun performRestoreGoesAheadWhenGooglePlayServicesIsNotInstalled() = runBlocking {
        val controller = controllerOnApi(37)
        var serviceRestores = 0
        onServiceRestore = { serviceRestores++ }
        device.onShell(gmsAnswers(gmsVersionCode = null))
        val archive = tempFolder.newFile("backup_cloud_encrypted_device.zip").toPath()

        assertSame(controller, controller.performRestore(archive))
        assertEquals(1, serviceRestores)
    }

    @Test
    fun performRestoreDoesNotCheckTheGooglePlayServicesVersionForALocalArchive() = runBlocking {
        val controller = controllerOnApi(37)
        onHealthyDevice(gmsAnswers(gmsVersionCode = 263238038))

        controller.performRestore(localArchive())

        assertTrue(device.commands.none { it.startsWith("pm list packages") }, "${device.commands}")
    }

    /** Studio's backup service returns its own cancellation, such as by a timeout, as an error. */
    @Test
    fun performBackupTimesOutWhenTheBackupServiceReturnsItsCancellation() = runTest {
        val controller =
            BackupRestoreControllerImpl(
                device.session,
                FAKE_SERIAL,
                34,
                PACKAGE,
                backupServiceProvider = { CancellationReturningBackupService() },
            )

        val e =
            assertFailsWith<IOException> {
                controller.performBackup(
                    BackupTransportMode.CLOUD_ENCRYPTED,
                    outputDir(),
                    SHORT_TIMEOUT,
                )
            }

        assertEquals("Backup (CLOUD_ENCRYPTED) timed out after 200ms", e.message)
        assertEquals("am force-stop $PACKAGE", device.commands.last())
    }

    @Test
    fun performBackupRestoresTestingFlowsTypeWhenTimedOut() = runTest {
        device.onShell { command ->
            when (command) {
                "settings get secure backup_testing_flows_type" -> shellOutput("null\n")
                else -> null
            }
        }
        val controller =
            BackupRestoreControllerImpl(
                device.session,
                FAKE_SERIAL,
                34,
                PACKAGE,
                backupServiceProvider = { CancellationReturningBackupService() },
            )

        assertFailsWith<IOException> {
            controller.performBackup(
                BackupTransportMode.CLOUD_ENCRYPTED,
                outputDir(),
                SHORT_TIMEOUT,
            )
        }

        assertEquals(
            listOf(
                "settings delete secure backup_testing_flows_type",
                "am force-stop $PACKAGE",
            ),
            device.commands.takeLast(2),
        )
        assertEquals(
            1,
            device.commands.count { it == "settings delete secure backup_testing_flows_type" },
        )
    }

    @Test
    fun performRestoreRestoresTestingFlowsTypeWhenCancelled() = runTest {
        device.onShell { command ->
            when (command) {
                "settings get secure backup_testing_flows_type" -> shellOutput("1\n")
                else -> null
            }
        }
        var restoreStarted = false
        val hangingRestoreService =
            object : BackupService by mock(BackupService::class.java) {
                override suspend fun restore(
                    serialNumber: String,
                    backupFile: Path,
                    listener: BackupProgressListener?,
                ): BackupResult {
                    restoreStarted = true
                    awaitCancellation()
                }
            }
        val controller =
            BackupRestoreControllerImpl(
                device.session,
                FAKE_SERIAL,
                34,
                PACKAGE,
                backupServiceProvider = { hangingRestoreService },
            )
        val archive = tempFolder.newFile("backup_cloud_encrypted_device.zip").toPath()

        val job = launch { controller.performRestore(archive) }
        runCurrent()
        assertTrue(restoreStarted)
        job.cancelAndJoin()

        assertEquals(
            "settings put secure backup_testing_flows_type 1",
            device.commands.last(),
        )
        assertEquals(
            1,
            device.commands.count { it == "settings put secure backup_testing_flows_type 1" },
        )
    }

    @Test
    fun performBackupAndRestoreRestoreTestingFlowsTypeOnSuccess() = runBlocking {
        stubTestingFlowsType("null")
        val archive = controller.performBackup(CLOUD, outputDir())
        assertTrue(archive.toFile().isFile)
        assertEquals(
            1,
            device.commands.count { it == "settings delete secure backup_testing_flows_type" },
        )

        stubTestingFlowsType("2")
        assertSame(controller, controller.performRestore(archive))
        assertEquals(
            1,
            device.commands.count { it == "settings put secure backup_testing_flows_type 2" },
        )
    }

    @Test
    fun performBackupRestoresTestingFlowsTypeOnWithoutAppData() = runBlocking {
        backupServiceResult = BackupResult.WithoutAppData
        stubTestingFlowsType("null")
        assertFailsWith<IOException> { controller.performBackup(CLOUD, outputDir()) }
        assertEquals(
            1,
            device.commands.count { it == "settings delete secure backup_testing_flows_type" },
        )

        onServiceBackup = { path -> writeServiceArchive(path, authBackup = byteArrayOf(1, 2, 3)) }
        stubTestingFlowsType("2")
        val archive = controller.performBackup(BackupTransportMode.DEVICE_TO_DEVICE, outputDir())
        assertTrue(archive.toFile().isFile)
        assertEquals(
            1,
            device.commands.count { it == "settings put secure backup_testing_flows_type 2" },
        )
    }

    @Test
    fun performBackupRestoresTestingFlowsTypeOnServiceError() = runBlocking {
        backupServiceResult =
            BackupResult.Error(
                ErrorCode.UNEXPECTED_ERROR,
                BackupException(ErrorCode.UNEXPECTED_ERROR, "service failed"),
            )
        stubTestingFlowsType("1")

        val e =
            assertFailsWith<BackupRestoreException> { controller.performBackup(CLOUD, outputDir()) }
        assertEquals("service failed", e.message)
        assertEquals(
            1,
            device.commands.count { it == "settings put secure backup_testing_flows_type 1" },
        )
    }

    @Test
    fun performBackupRestoresTestingFlowsTypeOnUnexpectedException() = runBlocking {
        onServiceBackup = { throw IllegalStateException("service crashed") }
        stubTestingFlowsType("1")

        val e =
            assertFailsWith<IllegalStateException> { controller.performBackup(CLOUD, outputDir()) }
        assertEquals("service crashed", e.message)
        assertEquals(
            1,
            device.commands.count { it == "settings put secure backup_testing_flows_type 1" },
        )
    }

    @Test
    fun performBackupSkipsRestoringTestingFlowsTypeWhenReadFails() = runBlocking {
        device.onShell {
            if (it == "settings get secure backup_testing_flows_type") {
                shellOutput(stderr = "read failed", exitCode = 1)
            } else {
                null
            }
        }

        assertTrue(controller.performBackup(CLOUD, outputDir()).toFile().isFile)
        assertTrue(
            device.commands.none {
                it.startsWith("settings delete ") || it.startsWith("settings put ")
            },
            "${device.commands}",
        )
    }

    @Test
    fun performBackupRestoresTestingFlowsTypeOnceAfterPermissionDenialRetry() = runBlocking {
        var attempts = 0
        val denial =
            BackupException(
                ErrorCode.READ_CONTENT_FAILED,
                "SecurityException: Permission Denial: opening provider GmsFileProvider",
            )
        val retryingService =
            object : BackupService by mock(BackupService::class.java) {
                override suspend fun backup(
                    serialNumber: String,
                    applicationId: String,
                    type: BackupType,
                    backupFile: Path,
                    listener: BackupProgressListener?,
                ): BackupResult =
                    if (++attempts == 1) {
                        BackupResult.Error(ErrorCode.READ_CONTENT_FAILED, denial)
                    } else {
                        backupFile.toFile().writeText("archive")
                        BackupResult.Success
                    }
            }
        stubTestingFlowsType("3")

        controllerWith(service = retryingService).performBackup(CLOUD, outputDir())
        assertEquals(2, attempts)
        assertEquals(
            1,
            device.commands.count { it == "settings get secure backup_testing_flows_type" },
        )
        assertEquals(
            1,
            device.commands.count { it == "settings put secure backup_testing_flows_type 3" },
        )
    }

    @Test
    fun performBackupDoesNotMaskSuccessWhenRestoringTestingFlowsTypeFails() = runTest {
        val timedController = controllerWith(cleanupTimeout = 50.milliseconds)
        val cases =
            listOf(
                Triple(
                    {
                        stubTestingFlowsType("1") { shellOutput(stderr = "denied\n", exitCode = 1) }
                    },
                    BackupDeviceShell::class.java,
                    "exit code 1",
                ),
                Triple(
                    { stubTestingFlowsType("1") { throw IOException("adb disconnected") } },
                    BackupDeviceShell::class.java,
                    "adb disconnected",
                ),
                Triple(
                    {
                        stubTestingFlowsType("1")
                        device.hangOn { it == "settings put secure backup_testing_flows_type 1" }
                    },
                    BackupRestoreControllerImpl::class.java,
                    "50ms",
                ),
            )
        for ((arrange, loggerClass, expectedFragment) in cases) {
            device.hangOn { false }
            arrange()
            val warnings =
                logsOf(Level.WARNING, loggerClass) {
                    assertTrue(timedController.performBackup(CLOUD, outputDir()).toFile().isFile)
                }
            assertTrue(
                warnings.any { "backup_testing_flows_type" in it && expectedFragment in it },
                "$warnings",
            )
        }
    }

    @Test
    fun performBackupDoesNotMaskErrorOrThrowWhenRestoringTestingFlowsTypeFails() = runTest {
        backupServiceResult =
            BackupResult.Error(
                ErrorCode.UNEXPECTED_ERROR,
                BackupException(ErrorCode.UNEXPECTED_ERROR, "primary error"),
            )
        stubTestingFlowsType("1")
        device.hangOn { it == "settings put secure backup_testing_flows_type 1" }
        val timeoutWarnings =
            logsOf(Level.WARNING) {
                val e =
                    assertFailsWith<BackupRestoreException> {
                        controllerWith(cleanupTimeout = 50.milliseconds)
                            .performBackup(CLOUD, outputDir())
                    }
                assertEquals("primary error", e.message)
            }
        assertTrue(
            timeoutWarnings.any { "backup_testing_flows_type" in it && "50ms" in it },
            "$timeoutWarnings",
        )

        device.hangOn { false }
        backupServiceResult = BackupResult.Success
        onServiceBackup = { throw IllegalStateException("primary crash") }
        stubTestingFlowsType("1") { throw IOException("cleanup failed") }
        val ioWarnings =
            logsOf(Level.WARNING, BackupDeviceShell::class.java) {
                val e =
                    assertFailsWith<IllegalStateException> {
                        controller.performBackup(CLOUD, outputDir())
                    }
                assertEquals("primary crash", e.message)
            }
        assertTrue(
            ioWarnings.any { "backup_testing_flows_type" in it && "cleanup failed" in it },
            "$ioWarnings",
        )
    }

    @Test
    fun performRestoreDoesNotMaskCancellationWhenRestoringTestingFlowsTypeTimesOut() = runTest {
        stubTestingFlowsType("1")
        device.hangOn { it == "settings put secure backup_testing_flows_type 1" }
        var restoreStarted = false
        val hangingRestoreService =
            object : BackupService by mock(BackupService::class.java) {
                override suspend fun restore(
                    serialNumber: String,
                    backupFile: Path,
                    listener: BackupProgressListener?,
                ): BackupResult {
                    restoreStarted = true
                    awaitCancellation()
                }
            }
        val timedController =
            controllerWith(cleanupTimeout = 50.milliseconds, service = hangingRestoreService)
        val archive = tempFolder.newFile("backup_cloud_encrypted_device.zip").toPath()
        var caught: Throwable? = null
        val warnings =
            logsOf(Level.WARNING) {
                val job = launch {
                    try {
                        timedController.performRestore(archive)
                    } catch (e: Throwable) {
                        caught = e
                        throw e
                    }
                }
                runCurrent()
                assertTrue(restoreStarted)
                job.cancelAndJoin()
            }

        assertIs<CancellationException>(caught)
        assertTrue(warnings.any { "backup_testing_flows_type" in it && "50ms" in it }, "$warnings")
    }

    @Test
    fun performBackupAndRestoreRetryOnceOnTestingFlowPermissionDenial() = runBlocking {
        var backupCalls = 0
        var restoreCalls = 0
        val denial =
            BackupException(
                ErrorCode.READ_CONTENT_FAILED,
                "SecurityException: Permission Denial: opening provider " +
                    "com.google.android.gms.backup.common.testingflows.GmsFileProvider",
            )
        val flakyService =
            object : BackupService by mock(BackupService::class.java) {
                override suspend fun backup(
                    serialNumber: String,
                    applicationId: String,
                    type: BackupType,
                    backupFile: Path,
                    listener: BackupProgressListener?,
                ): BackupResult {
                    return if (++backupCalls == 1) {
                        BackupResult.Error(ErrorCode.READ_CONTENT_FAILED, denial)
                    } else {
                        backupFile.toFile().writeText("archive")
                        BackupResult.Success
                    }
                }

                override suspend fun restore(
                    serialNumber: String,
                    backupFile: Path,
                    listener: BackupProgressListener?,
                ): BackupResult {
                    return if (++restoreCalls == 1) {
                        BackupResult.Error(ErrorCode.WRITE_CONTENT_FAILED, denial)
                    } else {
                        BackupResult.Success
                    }
                }
            }
        val flakyController =
            BackupRestoreControllerImpl(
                device.session,
                FAKE_SERIAL,
                34,
                PACKAGE,
                backupServiceProvider = { flakyService },
            )

        val archive =
            flakyController.performBackup(BackupTransportMode.CLOUD_ENCRYPTED, outputDir())
        flakyController.performRestore(archive)

        assertEquals(2, backupCalls)
        assertEquals(2, restoreCalls)
    }

    @Test
    fun performRestorePermissionDenialRetryRefreshesLogcatWindowAndRestoresSettingsOnTimeout() =
        runTest {
            val archive = tempFolder.newFile().toPath()
            writeServiceArchive(archive, authBackup = ByteArray(162) { 1 })
            val denial =
                BackupException(
                    ErrorCode.READ_CONTENT_FAILED,
                    "SecurityException: Permission Denial: opening provider GmsFileProvider",
                )

            // 1. Retry succeeds: logcat uses refreshed retry clock and publishes telemetry once.
            var clockCall = 0
            var restoreAttempts = 0
            val publishedKeys = mutableListOf<Pair<String, String>>()
            device.onShell { cmd ->
                when {
                    cmd == "date +%s" -> shellOutput("${1700000000 + (++clockCall) * 10}\n")
                    cmd.startsWith("logcat -d -t ") -> shellOutput(RESTORED_KEY_LOG)
                    else -> null
                }
            }
            val retrySuccessService =
                object : BackupService by mock(BackupService::class.java) {
                    override suspend fun restore(
                        serialNumber: String,
                        backupFile: Path,
                        listener: BackupProgressListener?,
                    ): BackupResult =
                        if (++restoreAttempts == 1) {
                            BackupResult.Error(ErrorCode.READ_CONTENT_FAILED, denial)
                        } else {
                            BackupResult.Success
                        }
                }
            val retryController =
                BackupRestoreControllerImpl(
                    device.session,
                    FAKE_SERIAL,
                    34,
                    PACKAGE,
                    telemetryPublisher = { k, v -> publishedKeys += k to v },
                    backupServiceProvider = { retrySuccessService },
                )

            retryController.performRestore(archive)

            assertEquals(2, restoreAttempts)
            assertEquals("logcat -d -t 1700000020.000", device.commands.last())
            assertEquals(
                listOf(BackupReportKeys.RESTORE_CREDENTIAL_RESTORED to "true"),
                publishedKeys,
            )

            // 2. Retry times out: original pre-attempt-1 testing-flows type is restored.
            var timeoutAttempts = 0
            device.onShell { cmd ->
                when (cmd) {
                    "settings get secure backup_testing_flows_type" -> shellOutput("null\n")
                    else -> null
                }
            }
            val retryTimeoutService =
                object : BackupService by mock(BackupService::class.java) {
                    override suspend fun restore(
                        serialNumber: String,
                        backupFile: Path,
                        listener: BackupProgressListener?,
                    ): BackupResult =
                        if (++timeoutAttempts == 1) {
                            BackupResult.Error(ErrorCode.READ_CONTENT_FAILED, denial)
                        } else {
                            delay(60_000)
                            BackupResult.Success
                        }
                }
            val timeoutController =
                BackupRestoreControllerImpl(
                    device.session,
                    FAKE_SERIAL,
                    34,
                    PACKAGE,
                    backupServiceProvider = { retryTimeoutService },
                )

            assertFailsWith<BackupRestoreException> {
                timeoutController.performRestore(archive, Duration.ofMillis(500))
            }

            assertEquals(2, timeoutAttempts)
            assertTrue(
                device.commands.contains("settings delete secure backup_testing_flows_type"),
                "${device.commands}",
            )
        }

    @Test
    fun performBackupRetriesTestingFlowPermissionDenialAtMostOnce() {
        var backupCalls = 0
        val denial =
            BackupException(
                ErrorCode.READ_CONTENT_FAILED,
                "Permission Denial: opening provider GmsFileProvider",
            )
        val alwaysDeniedService =
            object : BackupService by mock(BackupService::class.java) {
                override suspend fun backup(
                    serialNumber: String,
                    applicationId: String,
                    type: BackupType,
                    backupFile: Path,
                    listener: BackupProgressListener?,
                ): BackupResult {
                    backupCalls++
                    return BackupResult.Error(ErrorCode.READ_CONTENT_FAILED, denial)
                }
            }
        val flakyController =
            BackupRestoreControllerImpl(
                device.session,
                FAKE_SERIAL,
                34,
                PACKAGE,
                backupServiceProvider = { alwaysDeniedService },
            )

        assertFailsWith<BackupRestoreException> {
            runBlocking {
                flakyController.performBackup(BackupTransportMode.CLOUD_ENCRYPTED, outputDir())
            }
        }
        assertEquals(2, backupCalls)
    }

    @Test
    fun runOnDeviceWithTimeoutLongerThanDefaultShellTimeoutIsNotCutShort() = runTest {
        val controllerWithShortShellDefault =
            BackupRestoreControllerImpl(
                device.session,
                FAKE_SERIAL,
                34,
                PACKAGE,
                defaultCommandTimeout = 50.milliseconds,
            )
        device.hangOn { it.startsWith("am instrument") }

        val start = currentTime
        val result =
            controllerWithShortShellDefault.runOnDevice(
                "com.example.SlowAction",
                timeout = Duration.ofMillis(250),
            )

        assertEquals(BackupActionResult.Failure("Timed out after 250ms"), result)
        assertEquals(250L, currentTime - start)
    }

    @Test
    fun clearAppDataForIsolationRegrantsRuntimePermissionsWhileExplicitClearAppDataDoesNot() =
        runBlocking {
            device.onShell { command ->
                when (command) {
                    "dumpsys package $PACKAGE" ->
                        shellOutput(
                            packageDump(
                                PACKAGE,
                                stopped = false,
                                runtimePermissions =
                                    listOf(
                                        "android.permission.POST_NOTIFICATIONS: granted=true, " +
                                            "flags=[ USER_SET ]",
                                        "android.permission.CAMERA: granted=false",
                                    ),
                            )
                        )
                    "pm clear $PACKAGE" -> shellOutput("Success\n")
                    else -> null
                }
            }

            controller.clearAppData()
            assertTrue(device.commands.none { it.startsWith("pm grant ") }, "${device.commands}")

            controller.clearAppDataForIsolation()
            assertEquals(
                listOf("pm grant $PACKAGE android.permission.POST_NOTIFICATIONS"),
                device.commands.filter { it.startsWith("pm grant ") },
            )
        }

    @Test
    fun clearAppDataForIsolationWaitsRemainingWindowAfterGmsRestoreOnlyOnApi31To34() = runTest {
        device.onShell { command ->
            when (command) {
                "pm clear $PACKAGE" -> shellOutput("Success\n")
                else -> null
            }
        }
        val tracker =
            RestoreCredentialWindowTracker(
                window = 250.milliseconds,
                timeSource = testScheduler.timeSource,
            )
        val api34Controller =
            BackupRestoreControllerImpl(
                device.session,
                FAKE_SERIAL,
                34,
                PACKAGE,
                backupServiceProvider = { fakeBackupService() },
                restoreWindowTracker = tracker,
            )
        val api35Controller =
            BackupRestoreControllerImpl(
                device.session,
                FAKE_SERIAL,
                35,
                PACKAGE,
                backupServiceProvider = { fakeBackupService() },
                restoreWindowTracker = tracker,
            )
        val archive = tempFolder.newFile("backup_d2d.zip").toPath()

        // No restore has run yet -> 0 ms wait on API 34.
        val beforeStart = currentTime
        api34Controller.clearAppDataForIsolation()
        assertEquals(0L, currentTime - beforeStart)

        // After a GMS restore on API 34, automatic isolation waits out the remaining window.
        api34Controller.performRestore(archive)
        delay(100.milliseconds)
        val afterStart = currentTime
        api34Controller.clearAppDataForIsolation()
        assertEquals(150L, currentTime - afterStart)

        // On API 35, no wait is needed even immediately after a recorded restore.
        tracker.recordRestoreCompleted(FAKE_SERIAL)
        val api35Start = currentTime
        api35Controller.clearAppDataForIsolation()
        assertEquals(0L, currentTime - api35Start)
    }

    @Test
    fun uninstallAppAndReinstallAppClearRestoreCredentialWindowTracker() = runTest {
        val apk = tempFolder.newFile("app-debug.apk").toPath()
        device.onShell { command ->
            when {
                command == "pm clear $PACKAGE" -> shellOutput("Success\n")
                command == "pm path $PACKAGE" -> shellOutput("package:/data/app/a/base.apk\n")
                command == "pm uninstall $PACKAGE" -> shellOutput("Success\n")
                command.startsWith("pm install ") -> shellOutput("Success\n")
                else -> null
            }
        }
        val tracker =
            RestoreCredentialWindowTracker(
                window = 2.seconds,
                timeSource = testScheduler.timeSource,
            )
        val api34Controller =
            BackupRestoreControllerImpl(
                device.session,
                FAKE_SERIAL,
                34,
                PACKAGE,
                testedApks = listOf(apk),
                backupServiceProvider = { fakeBackupService() },
                restoreWindowTracker = tracker,
            )
        val archive = tempFolder.newFile("backup_d2d.zip").toPath()

        api34Controller.performRestore(archive)
        assertTrue(tracker.remainingWindow(FAKE_SERIAL) > kotlin.time.Duration.ZERO)
        api34Controller.uninstallApp()
        assertEquals(kotlin.time.Duration.ZERO, tracker.remainingWindow(FAKE_SERIAL))
        val afterUninstallStart = currentTime
        api34Controller.clearAppDataForIsolation()
        assertEquals(0L, currentTime - afterUninstallStart)

        api34Controller.performRestore(archive)
        assertTrue(tracker.remainingWindow(FAKE_SERIAL) > kotlin.time.Duration.ZERO)
        api34Controller.reinstallApp()
        assertEquals(kotlin.time.Duration.ZERO, tracker.remainingWindow(FAKE_SERIAL))
        val afterReinstallStart = currentTime
        api34Controller.clearAppDataForIsolation()
        assertEquals(0L, currentTime - afterReinstallStart)
    }

    @Test
    fun runOnDeviceReturnsAFailureAndStopsTheAppWhenTheActionTimesOut() = runTest {
        device.hangOn { it.startsWith("am instrument") }

        val result = controller.runOnDevice("com.example.MyAction", timeout = SHORT_TIMEOUT)

        assertEquals(BackupActionResult.Failure("Timed out after 200ms"), result)
        assertEquals("am force-stop $PACKAGE", device.commands.last())
    }

    /** A force-stop that fails must not replace the timeout as the reported outcome. */
    @Test
    fun runOnDeviceReportsTheTimeoutWhenForceStopFails() = runTest {
        device.onShell { command ->
            if (command.startsWith("am force-stop")) throw IOException("device offline")
            shellOutput()
        }
        device.hangOn { it.startsWith("am instrument") }

        val result = controller.runOnDevice("com.example.MyAction", timeout = SHORT_TIMEOUT)

        assertEquals(BackupActionResult.Failure("Timed out after 200ms"), result)
        assertEquals("am force-stop $PACKAGE", device.commands.last())
    }

    /** A force-stop that never returns is abandoned after its own bound. */
    @Test
    fun runOnDeviceReportsTheTimeoutWhenForceStopHangs() = runTest {
        val controller =
            BackupRestoreControllerImpl(
                device.session,
                FAKE_SERIAL,
                34,
                PACKAGE,
                cleanupTimeout = 100.milliseconds,
            )
        device.hangOn { it.startsWith("am instrument") || it.startsWith("am force-stop") }

        val start = currentTime
        val result = controller.runOnDevice("com.example.MyAction", timeout = SHORT_TIMEOUT)

        assertEquals(BackupActionResult.Failure("Timed out after 200ms"), result)
        assertEquals(300L, currentTime - start)
        assertEquals("am force-stop $PACKAGE", device.commands.last())
    }

    /** A timeout truncated to zero would expire before the action sends any command. */
    @Test
    fun runOnDeviceRunsTheActionForASubMillisecondTimeout() = runTest {
        device.hangOn { it.startsWith("am instrument") }

        val result = controller.runOnDevice("com.example.MyAction", timeout = Duration.ofNanos(500))

        assertEquals(BackupActionResult.Failure("Timed out after 500ns"), result)
        assertTrue(device.commands.any { it.startsWith("am instrument") }, "${device.commands}")
        assertEquals(1L, currentTime)
    }

    @Test
    fun runOnDeviceRejectsANonPositiveTimeout() {
        assertFailsWith<IllegalArgumentException> {
            runBlocking { controller.runOnDevice("com.example.MyAction", timeout = Duration.ZERO) }
        }
        assertTrue(device.commands.isEmpty(), "${device.commands}")
    }

    @Test
    fun performBackupThrowsAndStopsTheAppWhenTheBackupTimesOut() = runTest {
        onHealthyDevice()
        device.hangOn { it == "bmgr backupnow @pm@ $PACKAGE" }

        val e =
            assertFailsWith<IOException> {
                controller.performBackup(LOCAL, outputDir(), SHORT_TIMEOUT)
            }

        assertEquals("Backup (LOCAL) timed out after 200ms", e.message)
        assertEquals("am force-stop $PACKAGE", device.commands.last())
        assertEquals(emptyList(), device.runningCommands)
    }

    @Test
    fun performRestoreThrowsAndStopsTheAppWhenTheRestoreTimesOut() = runTest {
        onHealthyDevice()
        device.hangOn { it == "bmgr restore 1 $PACKAGE" }
        val archive = localArchive()

        val e =
            assertFailsWith<BackupRestoreException> {
                controller.performRestore(archive, SHORT_TIMEOUT)
            }

        assertEquals("Restore timed out after 200ms", e.message)
        assertEquals(BackupErrorCode.RESTORE_POLL_TIMEOUT, e.errorCode)
        assertEquals("am force-stop $PACKAGE", device.commands.last())
        assertEquals(emptyList(), device.runningCommands)
    }

    @Test
    fun performBackupLocalWithTimeoutLongerThanDefaultShellTimeoutIsNotCutShort() = runTest {
        onHealthyDevice()
        device.hangOn { it == "bmgr backupnow @pm@ $PACKAGE" }

        val e = assertFailsWith<IOException> { controller.performBackup(LOCAL, outputDir()) }

        assertEquals("Backup (LOCAL) timed out after 5m", e.message)
        assertEquals(Duration.ofMinutes(5).toMillis(), currentTime)
        assertEquals("am force-stop $PACKAGE", device.commands.last())
        assertEquals(emptyList(), device.runningCommands)
    }

    @Test
    fun performRestoreLocalWithTimeoutLongerThanDefaultShellTimeoutIsNotCutShort() = runTest {
        onHealthyDevice()
        device.hangOn { it == "bmgr restore 1 $PACKAGE" }
        val archive = localArchive()

        val e = assertFailsWith<BackupRestoreException> { controller.performRestore(archive) }

        assertEquals("Restore timed out after 5m", e.message)
        assertEquals(BackupErrorCode.RESTORE_POLL_TIMEOUT, e.errorCode)
        assertEquals(Duration.ofMinutes(5).toMillis(), currentTime)
        assertEquals("am force-stop $PACKAGE", device.commands.last())
        assertEquals(emptyList(), device.runningCommands)
    }

    @Test
    fun performBackupAndRestoreLocalAtDefaultShellTimeoutStopApp() = runTest {
        onHealthyDevice()
        device.hangOn { it == "bmgr backupnow @pm@ $PACKAGE" || it == "bmgr restore 1 $PACKAGE" }
        val boundary = Duration.ofMinutes(2)

        val backupError =
            assertFailsWith<IOException> { controller.performBackup(LOCAL, outputDir(), boundary) }
        assertEquals("Backup (LOCAL) timed out after 2m", backupError.message)
        assertEquals(boundary.toMillis(), currentTime)
        assertEquals("am force-stop $PACKAGE", device.commands.last())

        val restoreError =
            assertFailsWith<BackupRestoreException> {
                controller.performRestore(localArchive(), boundary)
            }
        assertEquals("Restore timed out after 2m", restoreError.message)
        assertEquals(BackupErrorCode.RESTORE_POLL_TIMEOUT, restoreError.errorCode)
        assertEquals(boundary.toMillis() * 2, currentTime)
        assertEquals("am force-stop $PACKAGE", device.commands.last())
        assertEquals(emptyList(), device.runningCommands)
    }

    @Test
    fun performBackupAndRestoreLocalHandleMaxDurationWithoutOverflow() = runTest {
        onHealthyDevice()
        val maxDuration = Duration.ofSeconds(Long.MAX_VALUE, 999_999_999)

        val archive = controller.performBackup(LOCAL, outputDir(), maxDuration)
        controller.performRestore(archive, maxDuration)
    }

    @Test
    fun runOnDeviceDoesNotReportCancellationAsATimeout() = runTest {
        device.hangOn { it.startsWith("am instrument") }
        var result: BackupActionResult? = null

        val job = launch { result = controller.runOnDevice("com.example.MyAction") }
        runCurrent()
        assertTrue(device.commands.any { it.startsWith("am instrument") }, "${device.commands}")
        job.cancelAndJoin()

        assertNull(result)
        assertTrue(device.commands.none { it.startsWith("am force-stop") }, "${device.commands}")
    }

    @Test
    fun flowRunsEveryStageInOrderAndPublishesTheSummary() {
        onHealthyDevice()

        runBlocking { controller.runBackupRestoreFlow(PREFERENCE, outputDir(), LOCAL) }

        val stageCommands =
            listOf(
                    BackupRestoreController.ACTION_POPULATE_STORAGE,
                    "bmgr backupnow @pm@ $PACKAGE",
                    "pm clear",
                    "bmgr restore",
                    BackupRestoreController.ACTION_ASSERT_STORAGE,
                )
                .map { stage -> device.commands.indexOfFirst { it.contains(stage) } }
        assertEquals(stageCommands.sorted(), stageCommands, "${device.commands}")
        assertFalse(stageCommands.contains(-1), "${device.commands}")

        val summary = assertNotNull(controller.lastExecutionSummary)
        assertEquals(LOCAL, summary.transportMode)
        assertEquals(1, summary.storageDomainCount)
        assertTrue(summary.isSuccess)
        assertEquals(BackupErrorCode.NONE, summary.errorCode)
        assertEquals("LOCAL", publishedMetrics[BackupReportKeys.TRANSPORT_MODE])
        assertEquals("SUCCESS", publishedMetrics[BackupReportKeys.STATUS])
    }

    @Test
    fun flowStopsBeforeRestoreWhenClearingDataFails() {
        onHealthyDevice { command ->
            if (command.startsWith("pm clear")) shellOutput(stderr = "Failed\n", exitCode = 1)
            else null
        }

        assertFailsWith<IOException> {
            runBlocking { controller.runBackupRestoreFlow(PREFERENCE, outputDir(), LOCAL) }
        }

        assertFailure(BackupExecutionStage.CLEAR_DATA, BackupErrorCode.CLEAR_DATA_FAILED)
        assertEquals("FAILURE", publishedMetrics[BackupReportKeys.STATUS])
        assertEquals("CLEAR_DATA_FAILED", publishedMetrics[BackupReportKeys.ERROR_CODE])
        assertEquals("CLEAR_DATA", publishedMetrics[BackupReportKeys.FAILURE_STAGE])
        assertTrue(
            device.commands.none {
                it.contains("bmgr restore") ||
                    it.contains(BackupRestoreController.ACTION_ASSERT_STORAGE)
            },
            "Restore and verification must not run after a failed clear: ${device.commands}",
        )
    }

    /** The seed actions leave the app without a process and not stopped, ready for a backup. */
    @Test
    fun flowNeitherStopsNorLaunchesTheAppBeforeTheBackup() {
        onHealthyDevice()

        runBlocking { controller.runBackupRestoreFlow(PREFERENCE, outputDir(), LOCAL) }

        val seed =
            device.commands.indexOfFirst {
                it.contains(BackupRestoreController.ACTION_POPULATE_STORAGE)
            }
        val backup = device.commands.indexOfFirst { it.startsWith("bmgr") }
        assertEquals(
            listOf("rm -f -- '$RUN_TOKEN_FILE'", "dumpsys package $PACKAGE", "dumpsys backup"),
            device.commands.subList(seed + 1, backup),
        )
    }

    @Test
    fun flowAttributesAFailureToReadTheStoppedStateToTheBackup() {
        onHealthyDevice { command ->
            if (command.startsWith("dumpsys package")) throw IOException("device offline") else null
        }

        assertFailsWith<IOException> {
            runBlocking { controller.runBackupRestoreFlow(PREFERENCE, outputDir(), LOCAL) }
        }

        assertFailure(BackupExecutionStage.BACKUP, BackupErrorCode.BACKUP_FAILED)
    }

    @Test
    fun flowAttributesASeedingTimeoutToSeedingRatherThanRestore() {
        onHealthyDevice { command ->
            if (command.startsWith("am instrument")) {
                throw IOException("Command execution timed out after 30 seconds")
            } else {
                null
            }
        }

        assertFailsWith<IOException> {
            runBlocking { controller.runBackupRestoreFlow(PREFERENCE, outputDir(), LOCAL) }
        }

        assertFailure(BackupExecutionStage.SEEDING, BackupErrorCode.SEEDING_FAILED)
    }

    @Test
    fun flowClassifiesAFailureToSelectTheLocalTransportForTheRestoreAsABmgrFailure() {
        var transportSelections = 0
        onHealthyDevice { command ->
            when {
                command == "dumpsys backup" ->
                    shellOutput(backupDump(enabled = true, GMS_TRANSPORT))
                // The backup selects the local transport first; the restore's selection fails.
                command == "bmgr transport '$LOCAL_TRANSPORT'" && ++transportSelections == 2 ->
                    shellOutput(
                        "Unknown transport '$LOCAL_TRANSPORT' specified; no changes made.\n"
                    )
                else -> null
            }
        }

        assertFailsWith<IOException> {
            runBlocking { controller.runBackupRestoreFlow(PREFERENCE, outputDir(), LOCAL) }
        }

        assertFailure(BackupExecutionStage.RESTORE, BackupErrorCode.BMGR_INIT_FAILED)
    }

    /** The cause comes from the step that failed, not from words in the message. */
    @Test
    fun flowClassifiesAFailedRestoreCommandAsARestoreFailureWhateverItsMessage() {
        onHealthyDevice { command ->
            if (command.startsWith("bmgr restore")) {
                throw IOException("bmgr: transport initialization error, timed out polling")
            } else {
                null
            }
        }

        assertFailsWith<IOException> {
            runBlocking { controller.runBackupRestoreFlow(PREFERENCE, outputDir(), LOCAL) }
        }

        assertFailure(BackupExecutionStage.RESTORE, BackupErrorCode.RESTORE_FAILED)
    }

    @Test
    fun flowClassifiesAPackageThatIsNotBackedUpAsABackupFailure() {
        onHealthyDevice { command ->
            if (command == "bmgr backupnow @pm@ $PACKAGE") {
                shellOutput(
                    "Running incremental backup for 2 requested packages.\n" +
                        "Package @pm@ with result: Success\n" +
                        "Package $PACKAGE with result: Backup is not allowed\n" +
                        "Backup finished with result: Success\n"
                )
            } else {
                null
            }
        }

        assertFailsWith<IOException> {
            runBlocking { controller.runBackupRestoreFlow(PREFERENCE, outputDir(), LOCAL) }
        }

        assertFailure(BackupExecutionStage.BACKUP, BackupErrorCode.BACKUP_FAILED)
    }

    @Test
    fun flowClassifiesAnUnknownLocalTransportAsABmgrFailure() {
        onHealthyDevice { command ->
            when (command) {
                "dumpsys backup" -> shellOutput(backupDump(enabled = true, GMS_TRANSPORT))
                "bmgr transport '$LOCAL_TRANSPORT'" ->
                    shellOutput(
                        "Unknown transport '$LOCAL_TRANSPORT' specified; no changes made.\n"
                    )
                else -> null
            }
        }

        assertFailsWith<IOException> {
            runBlocking { controller.runBackupRestoreFlow(PREFERENCE, outputDir(), LOCAL) }
        }

        assertFailure(BackupExecutionStage.BACKUP, BackupErrorCode.BMGR_INIT_FAILED)
    }

    @Test
    fun flowClassifiesAMissingLocalBackupAsARestoreFailure() {
        onHealthyDevice { command ->
            if (command == "bmgr restore 1 $PACKAGE") {
                shellOutput("No available restore sets; no restore performed\ndone\n")
            } else {
                null
            }
        }

        assertFailsWith<IOException> {
            runBlocking { controller.runBackupRestoreFlow(PREFERENCE, outputDir(), LOCAL) }
        }

        assertFailure(BackupExecutionStage.RESTORE, BackupErrorCode.RESTORE_FAILED)
        assertTrue(
            device.commands.none { it.contains(BackupRestoreController.ACTION_ASSERT_STORAGE) },
            "${device.commands}",
        )
    }

    /** One app data domain is enough for the flow to need more than authentication data. */
    @Test
    fun flowClassifiesABackupWithoutAppDataAsABackupFailure() {
        onHealthyDevice()
        backupServiceResult = BackupResult.WithoutAppData
        onServiceBackup = { path -> writeServiceArchive(path, authBackup = byteArrayOf(1, 2, 3)) }

        assertFailsWith<IOException> {
            runBlocking {
                controller.runBackupRestoreFlow(
                    listOf(CUSTOM_DATA, PREFERENCE),
                    outputDir(),
                    BackupTransportMode.DEVICE_TO_DEVICE,
                )
            }
        }

        assertFailure(BackupExecutionStage.BACKUP, BackupErrorCode.BACKUP_FAILED)
        assertTrue(device.commands.none { it.startsWith("pm clear") }, "${device.commands}")
    }

    @Test
    fun flowWithoutAppDataDomainsSucceedsWhenBackupHasOnlyAuthData() = runBlocking {
        onHealthyDevice { command ->
            when {
                command == "date +%s" -> shellOutput("1700000000\n")
                command.startsWith("logcat") ->
                    shellOutput(
                        RESTORED_KEY_LOG +
                            "10-14 07:21:50.800 18335 18694 I Backup  : [CacheRestoreHelper] " +
                            "Skipping restore of package: $PACKAGE as allow_backup is set to " +
                            "false.\n"
                    )
                else -> null
            }
        }
        backupServiceResult = BackupResult.WithoutAppData
        onServiceBackup = { path ->
            writeServiceArchive(path, authBackup = byteArrayOf(1, 2, 3, 4))
        }

        controller.runBackupRestoreFlow(
            listOf(CUSTOM_DATA, EXCLUDED_FILE),
            outputDir(),
            BackupTransportMode.DEVICE_TO_DEVICE,
        )

        val summary = assertNotNull(controller.lastExecutionSummary)
        assertTrue(summary.isSuccess)
    }

    @Test
    fun flowWithoutAppDataDomainsStillFailsWhenAndroidSkipsRestoreEvenIfAuthDataWasRestored() {
        onHealthyDevice { command ->
            when {
                command == "date +%s" -> shellOutput("1700000000\n")
                command.startsWith("logcat") ->
                    shellOutput(
                        RESTORED_KEY_LOG +
                            "10-14 07:21:50.800   686  1708 I BackupManagerService: " +
                            "Package $PACKAGE: Source version 14 > installed version 13\n"
                    )
                else -> null
            }
        }
        onServiceBackup = { path ->
            writeServiceArchive(path, authBackup = byteArrayOf(1, 2, 3, 4))
        }

        val e =
            assertFailsWith<IOException> {
                runBlocking {
                    controller.runBackupRestoreFlow(
                        listOf(CUSTOM_DATA),
                        outputDir(),
                        BackupTransportMode.DEVICE_TO_DEVICE,
                    )
                }
            }

        assertTrue(e.message.orEmpty().contains("android:restoreAnyVersion=\"true\""), e.message)
        assertTrue(
            e.message.orEmpty().contains("Written 4 out of 4 bytes to Blockstore."),
            e.message,
        )
        assertFailure(BackupExecutionStage.RESTORE, BackupErrorCode.RESTORE_FAILED)
    }

    @Test
    fun flowIncludesPlayServicesRestoreCredentialLogsWhenVerificationFails() {
        onHealthyDevice { command ->
            when {
                command == "date +%s" -> shellOutput("1700000000\n")
                command.startsWith("logcat") ->
                    shellOutput(
                        "10-14 07:21:50.666 18335 18694 I Backup  : [TestingFlowsUtils] " +
                            "Restore Credential Key present for package: $PACKAGE\n" +
                            "10-14 07:21:50.700 18335 18694 E Backup  : [TestingFlowsUtils] " +
                            "Failed to set restore credential key in Blockstore.\n"
                    )
                command.contains(CUSTOM_VERIFY) ->
                    shellOutput(runnerStdout("""{"status":"failure","error":"No restore key"}"""))
                else -> null
            }
        }
        onServiceBackup = { path ->
            writeServiceArchive(path, authBackup = ByteArray(162) { 1 })
        }

        val e =
            assertFailsWith<IOException> {
                runBlocking {
                    controller.runBackupRestoreFlow(
                        CUSTOM_DATA,
                        outputDir(),
                        BackupTransportMode.CLOUD_ENCRYPTED,
                    )
                }
            }

        assertTrue(
            e.message
                .orEmpty()
                .startsWith("VerifyKeyAction failed for $CUSTOM_DATA: No restore key"),
            e.message,
        )
        assertTrue(
            e.message.orEmpty().contains("Google Play services restore credential logs:"),
            e.message,
        )
        assertTrue(
            e.message.orEmpty().contains("Failed to set restore credential key in Blockstore."),
            e.message,
        )
        assertEquals("162", publishedMetrics[BackupReportKeys.RESTORE_CREDENTIAL_BYTES])
        assertEquals("false", publishedMetrics[BackupReportKeys.RESTORE_CREDENTIAL_RESTORED])
        assertFailure(BackupExecutionStage.VERIFICATION, BackupErrorCode.VERIFICATION_FAILED)
    }

    @Test
    fun flowOmitsBenignRestoreCredentialAbsenceLogsForNonCredentialPreferenceFailure() {
        onHealthyDevice { command ->
            when {
                command == "date +%s" -> shellOutput("1700000000\n")
                command.startsWith("logcat") ->
                    shellOutput(
                        "10-14 07:21:50.666 18335 18694 I Backup  : [TestingFlowsUtils] " +
                            "Auth backup file does not exist.\n"
                    )
                command.contains(BackupRestoreController.ACTION_ASSERT_STORAGE) ->
                    shellOutput(
                        runnerStdout(
                            """{"status":"failure","error":"Expected 'dark' but found 'light'"}"""
                        )
                    )
                else -> null
            }
        }
        onServiceBackup = { path -> writeServiceArchive(path, authBackup = null) }

        val e =
            assertFailsWith<IOException> {
                runBlocking {
                    controller.runBackupRestoreFlow(
                        StorageDomain.Preference("prefs", "theme", "dark"),
                        outputDir(),
                        BackupTransportMode.CLOUD_ENCRYPTED,
                    )
                }
            }

        assertTrue(
            e.message.orEmpty().contains("Expected 'dark' but found 'light'"),
            e.message,
        )
        assertFalse(
            e.message.orEmpty().contains("Google Play services restore credential logs:"),
            e.message,
        )
        assertFalse(
            e.message.orEmpty().contains("Auth backup file does not exist."),
            e.message,
        )
        assertFailure(BackupExecutionStage.VERIFICATION, BackupErrorCode.VERIFICATION_FAILED)
    }

    /** Authentication data doesn't make up for the app data that the storage domains need. */
    @Test
    fun flowWithAppDataDomainsFailsAtARestoreThatRestoresOnlyAuthData() {
        onHealthyDevice { command ->
            when {
                command == "date +%s" -> shellOutput("1700000000\n")
                command.startsWith("logcat") ->
                    shellOutput(
                        RESTORED_KEY_LOG +
                            "10-14 07:21:50.800 18335 18694 I Backup  : [CacheRestoreHelper] " +
                            "Skipping restore of package: $PACKAGE, as the corresponding backup " +
                            "file is empty.\n"
                    )
                else -> null
            }
        }
        onServiceBackup = { path ->
            writeServiceArchive(path, authBackup = byteArrayOf(1, 2, 3, 4))
        }

        val e =
            assertFailsWith<IOException> {
                runBlocking {
                    controller.runBackupRestoreFlow(
                        PREFERENCE,
                        outputDir(),
                        BackupTransportMode.DEVICE_TO_DEVICE,
                    )
                }
            }

        assertTrue(e.message.orEmpty().contains("because its backup is empty"), e.message)
        assertFailure(BackupExecutionStage.RESTORE, BackupErrorCode.RESTORE_FAILED)
    }

    @Test
    fun reinstallAppUninstallsAndInstallsTestedApks() = runBlocking {
        val apk = tempFolder.newFile("app-debug.apk").toPath()
        val controllerWithApk = controllerOnApi(34, testedApks = listOf(apk))
        device.onShell { command ->
            when {
                command == "pm path $PACKAGE" -> shellOutput("package:/data/app/a/base.apk\n")
                command == "pm uninstall $PACKAGE" -> shellOutput("Success\n")
                command.startsWith("pm install ") -> shellOutput("Success\n")
                else -> shellOutput()
            }
        }

        assertSame(controllerWithApk, controllerWithApk.reinstallApp())
        assertSame(controllerWithApk, controllerWithApk.reinstallAppAsync().get())
        assertEquals("pm uninstall $PACKAGE", device.commands[1])
        assertTrue(device.commands[2].startsWith("pm install -r -t -g "), device.commands[2])
        assertEquals(
            2,
            device.commands.count { it.startsWith("pm install -r -t -g ") },
            "${device.commands}",
        )
    }

    @Test
    fun reinstallAppThrowsWhenNoTestedApksAreAvailable() {
        val e = assertFailsWith<IllegalStateException> { runBlocking { controller.reinstallApp() } }

        assertTrue(e.message.orEmpty().contains("No APK files are available"), e.message)
    }

    /** The device that restores reinstalls the app, with the APK files of its controller. */
    @Test
    fun flowWithReinstallResetModeReinstallsOnTheRestoreDeviceInsteadOfClearingData() {
        onHealthyDevice()
        val targetDevice = FakeAdbDevice("target-serial")
        targetDevice.onShell { command ->
            when {
                command.startsWith("am instrument") -> shellOutput(runnerStdout("{}"))
                command == "pm path $PACKAGE" -> shellOutput("package:/data/app/a/base.apk\n")
                command == "pm uninstall $PACKAGE" -> shellOutput("Success\n")
                command.startsWith("pm install ") -> shellOutput("Success\n")
                else -> null
            }
        }
        val targetController =
            BackupRestoreControllerImpl(
                targetDevice.session,
                "target-serial",
                34,
                PACKAGE,
                testedApks = listOf(tempFolder.newFile("app-debug.apk").toPath()),
                backupServiceProvider = { fakeBackupService() },
            )

        runBlocking {
            controller.runBackupRestoreFlow(
                PREFERENCE,
                outputDir(),
                BackupTransportMode.DEVICE_TO_DEVICE,
                restoreOn = targetController,
                resetMode = AppResetMode.REINSTALL,
            )
        }

        val commands = "${device.commands} ${targetDevice.commands}"
        assertTrue(
            device.commands.none { it.startsWith("pm uninstall") || it.startsWith("pm install") },
            commands,
        )
        assertTrue(
            (device.commands + targetDevice.commands).none { it.startsWith("pm clear") },
            commands,
        )
        assertTrue(targetDevice.commands.contains("pm uninstall $PACKAGE"), commands)
        assertTrue(
            targetDevice.commands.any { it.startsWith("pm install -r -t -g ") },
            commands,
        )
    }

    /** The APK files of the controller that restores count, not those of the one that backs up. */
    @Test
    fun flowWithReinstallResetModeFailsFastWithoutTestedApksOnTheRestoreDevice() {
        val source =
            controllerOnApi(34, testedApks = listOf(tempFolder.newFile("app-debug.apk").toPath()))

        val e =
            assertFailsWith<IllegalStateException> {
                runBlocking {
                    source.runBackupRestoreFlow(
                        PREFERENCE,
                        outputDir(),
                        BackupTransportMode.DEVICE_TO_DEVICE,
                        restoreOn = controller,
                        resetMode = AppResetMode.REINSTALL,
                    )
                }
            }

        assertTrue(e.message.orEmpty().contains("No APK files are available"), e.message)
        assertFailure(BackupExecutionStage.PRECONDITION, BackupErrorCode.UNKNOWN_ERROR, source)
        assertTrue(device.commands.isEmpty(), "${device.commands}")
    }

    /** Android can restore a LOCAL backup as soon as the app is installed again. */
    @Test
    fun flowRejectsTheReinstallResetModeWithALocalBackup() {
        val controllerWithApk =
            controllerOnApi(34, testedApks = listOf(tempFolder.newFile("app-debug.apk").toPath()))

        val e =
            assertFailsWith<IllegalArgumentException> {
                runBlocking {
                    controllerWithApk.runBackupRestoreFlow(
                        PREFERENCE,
                        outputDir(),
                        LOCAL,
                        resetMode = AppResetMode.REINSTALL,
                    )
                }
            }

        assertEquals(
            "AppResetMode.REINSTALL can't be used with a LOCAL backup, because Android can " +
                "restore a local backup as soon as the app is installed again. Use " +
                "AppResetMode.CLEAR_DATA.",
            e.message,
        )
        assertFailure(
            BackupExecutionStage.PRECONDITION,
            BackupErrorCode.UNKNOWN_ERROR,
            controllerWithApk,
        )
        assertTrue(device.commands.isEmpty(), "${device.commands}")
    }

    /** The future of a flow with a reset mode fails with what the suspending flow throws. */
    @Test
    fun asyncFlowFailsItsFutureForTheReinstallResetModeWithALocalBackup() {
        val controllerWithApk =
            controllerOnApi(34, testedApks = listOf(tempFolder.newFile("app-debug.apk").toPath()))

        val e =
            assertFailsWith<ExecutionException> {
                controllerWithApk
                    .runBackupRestoreFlowAsync(
                        PREFERENCE,
                        outputDir(),
                        LOCAL,
                        controllerWithApk,
                        AppResetMode.REINSTALL,
                    )
                    .get()
            }

        val cause = assertIs<IllegalArgumentException>(e.cause)
        assertTrue(cause.message.orEmpty().contains("LOCAL backup"), cause.message)
    }

    @Test
    fun asyncFlowFailsItsFutureForTheReinstallResetModeWithoutTestedApks() {
        val e =
            assertFailsWith<ExecutionException> {
                controller
                    .runBackupRestoreFlowAsync(
                        listOf(PREFERENCE),
                        outputDir(),
                        BackupTransportMode.DEVICE_TO_DEVICE,
                        controller,
                        AppResetMode.REINSTALL,
                    )
                    .get()
            }

        val cause = assertIs<IllegalStateException>(e.cause)
        assertTrue(cause.message.orEmpty().contains("No APK files are available"), cause.message)
    }

    @Test
    fun flowStopsBeforeRestoreWhenReinstallingFails() {
        val controllerWithApk =
            controllerOnApi(34, testedApks = listOf(tempFolder.newFile("app-debug.apk").toPath()))
        var serviceRestores = 0
        onServiceRestore = { serviceRestores++ }
        onHealthyDevice { command ->
            if (command.startsWith("pm install ")) {
                shellOutput("Failure [INSTALL_FAILED_INVALID_APK]\n")
            } else {
                null
            }
        }

        assertFailsWith<IOException> {
            runBlocking {
                controllerWithApk.runBackupRestoreFlow(
                    PREFERENCE,
                    outputDir(),
                    BackupTransportMode.DEVICE_TO_DEVICE,
                    resetMode = AppResetMode.REINSTALL,
                )
            }
        }

        assertFailure(
            BackupExecutionStage.CLEAR_DATA,
            BackupErrorCode.CLEAR_DATA_FAILED,
            controllerWithApk,
        )
        assertEquals(0, serviceRestores)
        assertTrue(
            device.commands.none { it.contains(BackupRestoreController.ACTION_ASSERT_STORAGE) },
            "Verification must not run after a failed reinstall: ${device.commands}",
        )
    }

    /** The message of this backup service error names neither GmsCore nor the Play Store. */
    @Test
    fun flowClassifiesAnOutdatedGmsCoreByTheErrorCodeOfTheBackupService() {
        onHealthyDevice()
        backupServiceResult =
            BackupResult.Error(
                ErrorCode.GMSCORE_IS_TOO_OLD,
                BackupException(ErrorCode.GMSCORE_IS_TOO_OLD, "Google Services are outdated"),
            )

        assertFailsWith<IOException> {
            runBlocking { controller.runBackupRestoreFlow(PREFERENCE, outputDir(), CLOUD) }
        }

        assertFailure(BackupExecutionStage.BACKUP, BackupErrorCode.GMSCORE_OUTDATED_OR_MISSING)
    }

    @Test
    fun flowClassifiesGooglePlayServicesTooOldToRestoreAsAnOutdatedGmsCore() {
        val controller = controllerOnApi(37)
        onHealthyDevice(gmsAnswers(gmsVersionCode = 263238038))

        assertFailsWith<IOException> {
            runBlocking { controller.runBackupRestoreFlow(PREFERENCE, outputDir(), CLOUD) }
        }

        assertFailure(
            BackupExecutionStage.PRECONDITION,
            BackupErrorCode.GMSCORE_OUTDATED_OR_MISSING,
            controller,
        )
        assertEquals(
            listOf("pm list packages --show-versioncode com.google.android.gms"),
            device.commands,
        )
    }

    @Test
    fun flowFailsFastBeforeSeedingWhenRestoreTargetHasOutdatedGooglePlayServices() {
        onHealthyDevice()
        val targetDevice = FakeAdbDevice("target-api37")
        targetDevice.onShell(gmsAnswers(gmsVersionCode = 263238038))
        val targetController =
            BackupRestoreControllerImpl(
                targetDevice.session,
                "target-api37",
                37,
                PACKAGE,
                backupServiceProvider = { fakeBackupService() },
            )

        assertFailsWith<BackupRestoreException> {
            runBlocking {
                controller.runBackupRestoreFlow(
                    PREFERENCE,
                    outputDir(),
                    BackupTransportMode.DEVICE_TO_DEVICE,
                    restoreOn = targetController,
                )
            }
        }

        assertFailure(
            BackupExecutionStage.PRECONDITION,
            BackupErrorCode.GMSCORE_OUTDATED_OR_MISSING,
        )
        assertTrue(
            device.commands.isEmpty(),
            "Source must not seed before GMS check: ${device.commands}",
        )
        assertEquals(
            listOf("pm list packages --show-versioncode com.google.android.gms"),
            targetDevice.commands,
        )
    }

    /** The error code decides the cause, even though the message says "Timed out". */
    @Test
    fun flowClassifiesATransportFailureByTheErrorCodeOfTheBackupService() {
        onHealthyDevice()
        restoreServiceResult =
            BackupResult.Error(
                ErrorCode.TRANSPORT_NOT_SELECTED,
                BackupException(
                    ErrorCode.TRANSPORT_NOT_SELECTED,
                    "Timed out when setting transport",
                ),
            )

        assertFailsWith<IOException> {
            runBlocking { controller.runBackupRestoreFlow(PREFERENCE, outputDir(), CLOUD) }
        }

        assertFailure(BackupExecutionStage.RESTORE, BackupErrorCode.BMGR_INIT_FAILED)
    }

    @Test
    fun flowClassifiesAnyOtherErrorOfTheBackupServiceByItsStage() {
        onHealthyDevice()
        backupServiceResult =
            BackupResult.Error(ErrorCode.UNEXPECTED_ERROR, IOException("bmgr transport GmsCore"))

        assertFailsWith<IOException> {
            runBlocking { controller.runBackupRestoreFlow(PREFERENCE, outputDir(), CLOUD) }
        }

        assertFailure(BackupExecutionStage.BACKUP, BackupErrorCode.BACKUP_FAILED)
    }

    @Test
    fun flowReportsWhichDomainFailedVerification() {
        onHealthyDevice { command ->
            if (command.contains(BackupRestoreController.ACTION_ASSERT_STORAGE)) {
                shellOutput(
                    runnerStdout("""{"status":"failure","error":"Expected 'v' but found 'x'"}""")
                )
            } else {
                null
            }
        }

        val e =
            assertFailsWith<IOException> {
                runBlocking { controller.runBackupRestoreFlow(PREFERENCE, outputDir(), LOCAL) }
            }

        assertEquals(
            "AssertStorageAction failed for $PREFERENCE: Expected 'v' but found 'x'",
            e.message,
        )
        assertFailure(BackupExecutionStage.VERIFICATION, BackupErrorCode.VERIFICATION_FAILED)
    }

    /**
     * A custom domain runs its populate action before the backup and its verify action after the
     * restore, which gets the arguments and the data that the populate action returned.
     */
    @Test
    fun flowPassesTheDataOfACustomPopulateActionToItsVerifyAction() {
        onHealthyDevice { command ->
            if (command.contains(CUSTOM_POPULATE)) {
                shellOutput(runnerStdout("""{"status":"success","credential_id":"abc"}"""))
            } else {
                null
            }
        }

        runBlocking {
            controller.runBackupRestoreFlow(listOf(PREFERENCE, CUSTOM_DATA), outputDir(), LOCAL)
        }

        val populate = device.commands.indexOfFirst { it.contains(CUSTOM_POPULATE) }
        val verify = device.commands.indexOfFirst { it.contains(CUSTOM_VERIFY) }
        assertTrue(populate < device.commands.indexOf("bmgr backupnow @pm@ $PACKAGE"))
        assertTrue(verify > device.commands.indexOfFirst { it.startsWith("bmgr restore") })
        assertTrue(device.commands[populate].contains("-e rp_id 'example.com'"))
        assertTrue(device.commands[verify].contains("-e rp_id 'example.com'"))
        assertTrue(device.commands[verify].contains("-e credential_id 'abc'"))
        assertEquals(2, assertNotNull(controller.lastExecutionSummary).storageDomainCount)
    }

    @Test
    fun flowFailsWhenACustomVerifyActionFails() {
        onHealthyDevice { command ->
            if (command.contains(CUSTOM_VERIFY)) {
                shellOutput(runnerStdout("""{"status":"failure","error":"No restore key"}"""))
            } else {
                null
            }
        }

        val e =
            assertFailsWith<IOException> {
                runBlocking { controller.runBackupRestoreFlow(CUSTOM_DATA, outputDir(), LOCAL) }
            }

        assertEquals("VerifyKeyAction failed for $CUSTOM_DATA: No restore key", e.message)
        assertFailure(BackupExecutionStage.VERIFICATION, BackupErrorCode.VERIFICATION_FAILED)
    }

    @Test
    fun flowIncludesDeviceStackTraceWhenCustomActionThrowsAndKeepsReportCalloutTitle() {
        val stackTrace =
            "java.lang.IllegalStateException: missing user_session token\n" +
                "\tat com.example.backup.VerifyKeyAction.execute(VerifyKeyAction.kt:42)\n" +
                "\tat androidx.test.backup.BackupRestoreTestRunner.onStart(BackupRestoreTestRunner.kt:210)"
        onHealthyDevice { command ->
            if (command.contains(CUSTOM_VERIFY)) {
                shellOutput(
                    instrumentOutput(
                        buildJsonObject {
                            put("isSuccess", false)
                            put(
                                "errorMessage",
                                "Exception executing action: missing user_session token",
                            )
                            put("stackTrace", stackTrace)
                        }
                            .toString()
                    )
                )
            } else {
                null
            }
        }
        val capture =
            TestExecutionCapture(
                start = Instant.now(),
                isShared = false,
                testClassName = null,
                testMethodName = null,
            )
        try {
            val e =
                assertFailsWith<IOException> {
                    runBlocking {
                        controller.runBackupRestoreFlow(CUSTOM_DATA, outputDir(), LOCAL)
                    }
                }

            assertEquals(
                "VerifyKeyAction failed for $CUSTOM_DATA: " +
                    "Exception executing action: missing user_session token\n$stackTrace",
                e.message,
            )
            assertFailure(BackupExecutionStage.VERIFICATION, BackupErrorCode.VERIFICATION_FAILED)

            val record =
                capture
                    .buildFinalizedReport(
                        savedLogcatFiles = emptyMap(),
                        failure = e,
                        suiteProperties =
                            suiteBackupProperties(
                                dataExtractionRulesRef = "@xml/data_extraction_rules",
                                dataExtractionRulesXml =
                                    """<data-extraction-rules><cloud-backup>""" +
                                        """<exclude domain="sharedpref" path="user_session.xml" />""" +
                                        """</cloud-backup></data-extraction-rules>""",
                            ),
                        filePublisher = null,
                    )
                    .record
            val callout = assertNotNull(record.callout)
            assertEquals(5, callout.failedStep)
            assertEquals("Assertion failed at Verify", callout.title)
            assertEquals(e.message, callout.message)
            assertEquals(
                "data_extraction_rules.xml excludes domain=\"sharedpref\" " +
                    "path=\"user_session.xml\" for <cloud-backup>.",
                callout.likelyCause,
            )
        } finally {
            capture.close()
        }
    }

    /** The verify action can't get a key that the runner reads itself, so the flow stops early. */
    @Test
    fun flowFailsBeforeTheBackupWhenACustomPopulateActionReturnsARunnerKey() {
        onHealthyDevice { command ->
            if (command.contains(CUSTOM_POPULATE)) {
                shellOutput(runnerStdout("""{"status":"success","debug":"true"}"""))
            } else {
                null
            }
        }

        val e =
            assertFailsWith<IOException> {
                runBlocking { controller.runBackupRestoreFlow(CUSTOM_DATA, outputDir(), LOCAL) }
            }

        assertEquals(
            "CreateKeyAction returned the keys [debug], which the runner reads itself, so " +
                "VerifyKeyAction can't get them. Use other keys.",
            e.message,
        )
        assertFailure(BackupExecutionStage.SEEDING, BackupErrorCode.SEEDING_FAILED)
        assertTrue(device.commands.none { it.startsWith("bmgr backupnow") }, "${device.commands}")
    }

    /** Domains with built-in actions are seeded in one device run, and verified in one. */
    @Test
    fun flowSeedsAndVerifiesBuiltInDomainsInOneDeviceRunEach() {
        onHealthyDevice()
        val storages = listOf(PREFERENCE, DATABASE, EXCLUDED_FILE)

        runBlocking { controller.runBackupRestoreFlow(storages, outputDir(), LOCAL) }

        val commands = instrumentCommands()
        assertEquals(2, commands.size, "$commands")
        val (seed, verify) = commands
        assertEquals(storages.map { BackupActionWireProtocol.populateCall(it) }, batchCalls(seed))
        assertEquals(
            storages.map { BackupActionWireProtocol.verifyCall(it, emptyMap()) },
            batchCalls(verify),
        )
        assertTrue(
            device.commands.indexOf(seed) <
                device.commands.indexOfFirst { it.startsWith("bmgr backupnow") },
            "${device.commands}",
        )
        assertTrue(
            device.commands.indexOf(verify) >
                device.commands.indexOfFirst { it.startsWith("bmgr restore") },
            "${device.commands}",
        )
        assertEquals(3, assertNotNull(controller.lastExecutionSummary).storageDomainCount)
    }

    /** The device calls keep the order of the storages, so a custom action splits a batch. */
    @Test
    fun flowRunsACustomActionBetweenBuiltInDomainsOnItsOwn() {
        onHealthyDevice { command ->
            if (command.contains(CUSTOM_POPULATE)) {
                shellOutput(runnerStdout("""{"status":"success","credential_id":"abc"}"""))
            } else {
                null
            }
        }
        val before = listOf(PREFERENCE, DATABASE)
        val after = listOf(FILE, EXCLUDED_FILE)

        runBlocking {
            controller.runBackupRestoreFlow(before + CUSTOM_DATA + after, outputDir(), LOCAL)
        }

        val commands = instrumentCommands()
        assertEquals(
            listOf(BATCH, CUSTOM_POPULATE, BATCH, BATCH, CUSTOM_VERIFY, BATCH),
            commands.map { actionClassOf(it) },
        )
        assertEquals(
            before.map { BackupActionWireProtocol.populateCall(it) },
            batchCalls(commands[0]),
        )
        assertEquals(
            after.map { BackupActionWireProtocol.populateCall(it) },
            batchCalls(commands[2]),
        )
        assertEquals(
            before.map { BackupActionWireProtocol.verifyCall(it, emptyMap()) },
            batchCalls(commands[3]),
        )
        assertTrue(commands[4].contains("-e credential_id 'abc'"), commands[4])
        assertEquals(
            after.map { BackupActionWireProtocol.verifyCall(it, emptyMap()) },
            batchCalls(commands[5]),
        )
    }

    /** A domain with no neighbor to share a device run with is a call of its own action. */
    @Test
    fun flowRunsABuiltInDomainOnItsOwnAsACallOfItsAction() {
        onHealthyDevice()

        runBlocking {
            controller.runBackupRestoreFlow(
                listOf(PREFERENCE, CUSTOM_DATA, FILE),
                outputDir(),
                LOCAL,
            )
        }

        val commands = instrumentCommands().map(::withoutRunToken)
        assertEquals(
            listOf(POPULATE, CUSTOM_POPULATE, POPULATE, ASSERT, CUSTOM_VERIFY, ASSERT),
            commands.map { actionClassOf(it) },
        )
        assertEquals(
            "am instrument -w -e actionClass '$POPULATE' -e storage_type 'PREFS' " +
                "-e pref_name 'app_prefs' -e pref_key 'key' -e value 'val' " +
                "-e value_type 'STRING' $PACKAGE.test/$RUNNER",
            commands[0],
        )
        assertEquals(
            "am instrument -w -e actionClass '$ASSERT' -e storage_type 'FILES' " +
                "-e path 'notes.txt' -e value 'it'\\''s here' $PACKAGE.test/$RUNNER",
            commands[5],
        )
    }

    /** A call that fails in a batch fails the flow with the message that it has on its own. */
    @Test
    fun flowReportsACallThatFailedInABatchAsItReportsTheCallOnItsOwn() {
        val storages = listOf(PREFERENCE, FILE, DATABASE)
        val error = "Expected 'v' but found 'x'"
        onHealthyDevice { command ->
            when {
                actionClassOf(command) == BATCH -> shellOutput(missingActionStdout(BATCH))
                actionClassOf(command) == ASSERT && command.contains("-e path 'notes.txt' ") ->
                    shellOutput(runnerStdout("""{"status":"failure","error":"$error"}"""))
                else -> null
            }
        }
        val onItsOwn =
            assertFailsWith<IOException> {
                runBlocking { controller.runBackupRestoreFlow(storages, outputDir(), LOCAL) }
            }
        val commandsOneByOne = instrumentCommands().size
        onHealthyDevice { command ->
            if (actionClassOf(command) == BATCH && command.contains(ASSERT)) {
                shellOutput(failedBatchStdout(failedCall = 1, error))
            } else {
                null
            }
        }
        val batchingController = controllerOnApi(34)

        val e =
            assertFailsWith<IOException> {
                runBlocking {
                    batchingController.runBackupRestoreFlow(storages, outputDir(), LOCAL)
                }
            }

        assertEquals("AssertStorageAction failed for $FILE: $error", e.message)
        assertEquals(onItsOwn.message, e.message)
        assertFailure(
            BackupExecutionStage.VERIFICATION,
            BackupErrorCode.VERIFICATION_FAILED,
            batchingController,
        )
        // The failed batch is not run again call by call.
        assertEquals(
            listOf(BATCH, BATCH),
            instrumentCommands().drop(commandsOneByOne).map { actionClassOf(it) },
        )
    }

    @Test
    fun flowStopsBeforeTheBackupWhenACallOfTheSeedBatchFails() {
        onHealthyDevice { command ->
            if (actionClassOf(command) == BATCH) {
                shellOutput(failedBatchStdout(failedCall = 2, "Failed to open the database"))
            } else {
                null
            }
        }

        val e =
            assertFailsWith<IOException> {
                runBlocking {
                    controller.runBackupRestoreFlow(
                        listOf(PREFERENCE, FILE, DATABASE),
                        outputDir(),
                        LOCAL,
                    )
                }
            }

        assertEquals(
            "PopulateStorageAction failed for $DATABASE: Failed to open the database",
            e.message,
        )
        assertFailure(BackupExecutionStage.SEEDING, BackupErrorCode.SEEDING_FAILED)
        assertEquals(1, instrumentCommands().size, "${device.commands}")
        assertTrue(device.commands.none { it.startsWith("bmgr backupnow") }, "${device.commands}")
    }

    /**
     * The test report gets the same failure for a call that failed in a batch as for one that
     * failed on its own: the failed step, the message that names the domain, and the likely cause.
     */
    @Test
    fun flowReportsACallThatFailedInABatchToTheTestReport() {
        val error = "File not found at path: /data/user/0/$PACKAGE/files/notes.txt"
        onHealthyDevice { command ->
            if (actionClassOf(command) == BATCH && command.contains(ASSERT)) {
                shellOutput(failedBatchStdout(failedCall = 1, error))
            } else {
                null
            }
        }
        val capture =
            TestExecutionCapture(
                start = Instant.now(),
                isShared = false,
                testClassName = null,
                testMethodName = null,
            )
        try {
            val e =
                assertFailsWith<IOException> {
                    runBlocking {
                        controller.runBackupRestoreFlow(
                            listOf(PREFERENCE, FILE),
                            outputDir(),
                            LOCAL,
                        )
                    }
                }

            val record =
                capture
                    .buildFinalizedReport(
                        savedLogcatFiles = emptyMap(),
                        failure = e,
                        suiteProperties =
                            suiteBackupProperties(
                                fullBackupContentRef = "@xml/backup_rules",
                                fullBackupContentXml =
                                    """<full-backup-content><exclude domain="file" """ +
                                        """path="notes.txt" /></full-backup-content>""",
                            ),
                        filePublisher = null,
                    )
                    .record
            assertEquals(
                listOf("PASSED", "PASSED", "PASSED", "PASSED", "FAILED"),
                record.steps.map { it.status },
            )
            val callout = assertNotNull(record.callout)
            assertEquals(5, callout.failedStep)
            assertEquals("Assertion failed at Verify", callout.title)
            assertEquals("AssertStorageAction failed for $FILE: $error", callout.message)
            assertEquals(
                "backup_rules.xml excludes domain=\"file\" path=\"notes.txt\" in " +
                    "<full-backup-content>.",
                callout.likelyCause,
            )
        } finally {
            capture.close()
        }
    }

    /**
     * A device library that predates the batch action runs the storage actions one by one, and the
     * controller doesn't ask it for a batch again.
     */
    @Test
    fun flowRunsStorageActionsOneByOneOnADeviceLibraryWithoutTheBatchAction() {
        onHealthyDevice { command ->
            if (actionClassOf(command) == BATCH) shellOutput(missingActionStdout(BATCH)) else null
        }
        val storages = listOf(PREFERENCE, FILE)

        val logs = infoLogsOf {
            runBlocking {
                controller.runBackupRestoreFlow(storages, outputDir(), CLOUD)
                controller.runBackupRestoreFlow(storages, outputDir(), CLOUD)
            }
        }

        val commands = instrumentCommands()
        assertEquals(
            listOf(BATCH, POPULATE, POPULATE, ASSERT, ASSERT, POPULATE, POPULATE, ASSERT, ASSERT),
            commands.map { actionClassOf(it) },
        )
        for (command in listOf(commands[1], commands[3])) {
            assertTrue(command.contains("-e pref_name 'app_prefs' "), command)
        }
        for (command in listOf(commands[2], commands[4])) {
            assertTrue(command.contains("-e path 'notes.txt' "), command)
        }
        assertTrue(assertNotNull(controller.lastExecutionSummary).isSuccess)
        assertEquals(
            listOf(
                "The test APK on $FAKE_SERIAL has a version of androidx.test.backup:backup that " +
                    "can't run several storage actions in one device run, so they run one by " +
                    "one. Update it to the version of androidx.test.backup:backup-host to seed " +
                    "and verify storage domains faster."
            ),
            logs.filter { it.startsWith("The test APK") },
        )
    }

    /** Each controller finds out for its own device whether it has the batch action. */
    @Test
    fun flowRunsStorageActionsOneByOneOnlyOnTheDeviceWithoutTheBatchAction() {
        onHealthyDevice()
        val targetDevice = FakeAdbDevice("target-serial")
        targetDevice.onShell { command ->
            when {
                actionClassOf(command) == BATCH -> shellOutput(missingActionStdout(BATCH))
                command.startsWith("am instrument") -> shellOutput(runnerStdout("{}"))
                command.startsWith("pm clear") -> shellOutput("Success\n")
                else -> null
            }
        }
        val targetController =
            BackupRestoreControllerImpl(
                targetDevice.session,
                "target-serial",
                34,
                PACKAGE,
                backupServiceProvider = { fakeBackupService() },
            )

        runBlocking {
            repeat(2) {
                controller.runBackupRestoreFlow(
                    listOf(PREFERENCE, FILE),
                    outputDir(),
                    CLOUD,
                    restoreOn = targetController,
                )
            }
        }

        assertEquals(listOf(BATCH, BATCH), instrumentCommands().map { actionClassOf(it) })
        assertEquals(
            listOf(BATCH, ASSERT, ASSERT, ASSERT, ASSERT),
            instrumentCommands(targetDevice).map { actionClassOf(it) },
        )
    }

    /**
     * A batch that fails without naming a call, as when its process crashes, tells nothing about
     * its calls. They run one by one, so the call that fails reports itself as it always did.
     */
    @Test
    fun flowRunsTheCallsOfABatchThatNamesNoFailedCallOneByOne() {
        onHealthyDevice { command ->
            when {
                actionClassOf(command) == BATCH ->
                    shellOutput(
                        "INSTRUMENTATION_RESULT: shortMsg=Process crashed.\n" +
                            "INSTRUMENTATION_CODE: 0\n"
                    )
                actionClassOf(command) == ASSERT && command.contains("-e path 'notes.txt' ") ->
                    shellOutput(
                        runnerStdout("""{"status":"failure","error":"File not found at path: x"}""")
                    )
                else -> null
            }
        }

        lateinit var e: IOException
        val logs = infoLogsOf {
            e =
                assertFailsWith<IOException> {
                    runBlocking {
                        controller.runBackupRestoreFlow(
                            listOf(PREFERENCE, FILE, DATABASE),
                            outputDir(),
                            LOCAL,
                        )
                    }
                }
        }

        assertEquals("AssertStorageAction failed for $FILE: File not found at path: x", e.message)
        assertFailure(BackupExecutionStage.VERIFICATION, BackupErrorCode.VERIFICATION_FAILED)
        // The crash says nothing about the device library, so the verification tries a batch too.
        assertEquals(
            listOf(BATCH, POPULATE, POPULATE, POPULATE, BATCH, ASSERT, ASSERT),
            instrumentCommands().map { actionClassOf(it) },
        )
        val fallback =
            "Running 3 storage actions on $FAKE_SERIAL one by one, because running them in one " +
                "device run failed: No execution result was received from device."
        assertEquals(2, logs.count { it.startsWith(fallback) }, "$logs")
    }

    /** A batch too long for the command reaches the runner in a file, as any arguments do. */
    @Test
    fun flowPassesABatchTooLongForTheCommandInAFile() {
        onHealthyDevice()
        // Each call fits in a command; both together don't.
        val storages =
            listOf(
                StorageDomain.TextFile("a.txt", "a".repeat(18_000)),
                StorageDomain.TextFile("b.txt", "b".repeat(18_000)),
            )

        runBlocking { controller.runBackupRestoreFlow(storages, outputDir(), LOCAL) }

        assertEquals(2, device.pushedPaths.size, "${device.pushedPaths}")
        val (seedFile, verifyFile) = device.pushedPaths
        assertEquals(
            listOf(seedFile, verifyFile).map {
                "am instrument -w -e actionClass '$BATCH' -e argsFile '$it' $PACKAGE.test/$RUNNER"
            },
            instrumentCommands().map(::withoutRunToken),
        )
        val seedArgs = Json.parseToJsonElement(device.pushedContents.getValue(seedFile)).jsonObject
        assertEquals(setOf("calls"), seedArgs.keys)
        assertEquals(
            storages.map { BackupActionWireProtocol.populateCall(it) },
            decodeCalls(seedArgs.getValue("calls").jsonPrimitive.content),
        )
        for (file in listOf(seedFile, verifyFile)) {
            assertTrue(device.commands.contains("rm -f -- '$file'"), "${device.commands}")
        }
    }

    /** Only a controller of this library is known to run the batch action. */
    @Test
    fun flowRunsStorageActionsOneByOneOnAControllerOfAnotherImplementation() {
        onHealthyDevice()
        val otherImplementation = object : BackupRestoreController by controller {}

        runBlocking {
            controller.runBackupRestoreFlow(
                listOf(PREFERENCE, FILE),
                outputDir(),
                LOCAL,
                restoreOn = otherImplementation,
            )
        }

        assertEquals(
            listOf(BATCH, ASSERT, ASSERT),
            instrumentCommands().map { actionClassOf(it) },
        )
    }

    @Test
    fun flowRestoresAndVerifiesOnTargetControllerWhenRestoreOnIsSpecified() {
        onHealthyDevice { command ->
            if (command.contains(CUSTOM_POPULATE)) {
                shellOutput(runnerStdout("""{"status":"success","credential_id":"abc"}"""))
            } else {
                null
            }
        }
        val targetDevice = FakeAdbDevice()
        targetDevice.onShell { command ->
            when {
                command.startsWith("am instrument") -> shellOutput(runnerStdout("{}"))
                command.startsWith("pm clear") -> shellOutput("Success\n")
                else -> null
            }
        }
        val targetController =
            BackupRestoreControllerImpl(
                targetDevice.session,
                FAKE_SERIAL,
                34,
                PACKAGE,
                backupServiceProvider = { fakeBackupService() },
            )
        runBlocking {
            controller.runBackupRestoreFlow(
                listOf(PREFERENCE, CUSTOM_DATA),
                outputDir(),
                CLOUD,
                restoreOn = targetController,
            )
        }

        assertTrue(
            device.commands.any { it.contains(BackupRestoreController.ACTION_POPULATE_STORAGE) }
        )
        assertTrue(device.commands.any { it.contains(CUSTOM_POPULATE) })
        assertTrue(device.commands.none { it.startsWith("pm clear") }, "${device.commands}")
        assertTrue(
            device.commands.none { it.contains(BackupRestoreController.ACTION_ASSERT_STORAGE) },
            "${device.commands}",
        )
        assertTrue(device.commands.none { it.contains(CUSTOM_VERIFY) }, "${device.commands}")

        assertTrue(
            targetDevice.commands.none {
                it.contains(BackupRestoreController.ACTION_POPULATE_STORAGE)
            },
            "${targetDevice.commands}",
        )
        assertTrue(targetDevice.commands.any { it.startsWith("pm clear") })
        val assertCommands =
            targetDevice.commands.filter {
                it.contains(BackupRestoreController.ACTION_ASSERT_STORAGE)
            }
        assertEquals(1, assertCommands.size, "${targetDevice.commands}")
        val verifyCommand = targetDevice.commands.single { it.contains(CUSTOM_VERIFY) }
        assertTrue(verifyCommand.contains("-e rp_id 'example.com'"), verifyCommand)
        assertTrue(verifyCommand.contains("-e credential_id 'abc'"), verifyCommand)
    }

    @Test
    fun flowRejectsARestoreTargetForADifferentApplication() {
        val otherController =
            BackupRestoreControllerImpl(
                device.session,
                FAKE_SERIAL,
                34,
                "com.example.other",
                backupServiceProvider = { fakeBackupService() },
            )

        assertFailsWith<IllegalArgumentException> {
            runBlocking {
                controller.runBackupRestoreFlow(
                    PREFERENCE,
                    outputDir(),
                    CLOUD,
                    restoreOn = otherController,
                )
            }
        }

        assertFailure(BackupExecutionStage.PRECONDITION, BackupErrorCode.UNKNOWN_ERROR)
        assertTrue(device.commands.isEmpty(), "${device.commands}")
    }

    /** The data of a LOCAL backup stays on its device, so the flow fails before it seeds. */
    @Test
    fun flowRejectsALocalBackupThatAnotherDeviceWouldRestore() {
        val otherDevice =
            BackupRestoreControllerImpl(
                device.session,
                "other-serial",
                34,
                PACKAGE,
                backupServiceProvider = { fakeBackupService() },
            )

        val e =
            assertFailsWith<IllegalArgumentException> {
                runBlocking {
                    controller.runBackupRestoreFlow(
                        PREFERENCE,
                        outputDir(),
                        LOCAL,
                        restoreOn = otherDevice,
                    )
                }
            }

        assertEquals(
            "A LOCAL backup stays in the local transport of $FAKE_SERIAL, so other-serial can't " +
                "restore it. To restore on another device, use a cloud or device-to-device mode.",
            e.message,
        )
        assertFailure(BackupExecutionStage.PRECONDITION, BackupErrorCode.UNKNOWN_ERROR)
        assertTrue(device.commands.isEmpty(), "${device.commands}")
    }

    @Test
    fun flowSucceedsWhenPublishingTelemetryFails() {
        onHealthyDevice()
        val controller =
            BackupRestoreControllerImpl(
                device.session,
                FAKE_SERIAL,
                34,
                PACKAGE,
                telemetryPublisher = { _, _ -> throw RuntimeException("Telemetry publish failed") },
            )

        runBlocking { controller.runBackupRestoreFlow(PREFERENCE, outputDir(), LOCAL) }

        assertTrue(assertNotNull(controller.lastExecutionSummary).isSuccess)
    }

    @Test
    fun flowRejectsAnEmptyDomainListAsAPreconditionFailure() {
        assertFailsWith<IllegalArgumentException> {
            runBlocking { controller.runBackupRestoreFlow(emptyList(), outputDir(), LOCAL) }
        }

        assertFailure(BackupExecutionStage.PRECONDITION, BackupErrorCode.UNKNOWN_ERROR)
        assertTrue(device.commands.isEmpty(), "${device.commands}")
    }

    /** Absence checks alone pass even when nothing was restored, so they need a restored domain. */
    @Test
    fun flowRejectsOnlyExcludedDataAsAPreconditionFailure() {
        val e =
            assertFailsWith<IllegalArgumentException> {
                runBlocking {
                    controller.runBackupRestoreFlow(
                        StorageDomain.ExcludedData(PREFERENCE),
                        outputDir(),
                        LOCAL,
                    )
                }
            }

        assertEquals(
            "All storages are ExcludedData, so the flow can't verify that the restore happened. " +
                "Add a domain that the restore brings back.",
            e.message,
        )
        assertFailure(BackupExecutionStage.PRECONDITION, BackupErrorCode.UNKNOWN_ERROR)
        assertTrue(device.commands.isEmpty(), "${device.commands}")
    }

    /** A cancelled flow, such as one that a test timeout stops, neither failed nor succeeded. */
    @Test
    fun flowRecordsNothingWhenCancelled() = runTest {
        device.hangOn { it.startsWith("am instrument") }

        val flow = launch { controller.runBackupRestoreFlow(PREFERENCE, outputDir(), LOCAL) }
        runCurrent()
        assertTrue(device.commands.any { it.startsWith("am instrument") }, "${device.commands}")
        flow.cancelAndJoin()

        assertNull(controller.lastExecutionSummary)
        assertTrue(publishedMetrics.isEmpty(), "$publishedMetrics")
    }

    /** A CancellationException that does not cancel the flow reports an error, like a timeout. */
    @Test
    fun flowRecordsACancellationExceptionOfAnActiveFlowAsAFailure() {
        onHealthyDevice { command ->
            if (command.startsWith("am instrument")) throw CancellationException("Timed out")
            else null
        }

        assertFailsWith<CancellationException> {
            runBlocking { controller.runBackupRestoreFlow(PREFERENCE, outputDir(), LOCAL) }
        }

        assertFailure(BackupExecutionStage.SEEDING, BackupErrorCode.SEEDING_FAILED)
        assertEquals("FAILURE", publishedMetrics[BackupReportKeys.STATUS])
    }

    @Test
    fun performBackupRestrictsPlayServicesArchivePermissionsToOwnerOnly() = runBlocking {
        Assume.assumeTrue("posix" in FileSystems.getDefault().supportedFileAttributeViews())
        onHealthyDevice()
        val worldReadable = PosixFilePermissions.fromString("rw-r--r--")
        val ownerOnly = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)
        onServiceBackup = { path ->
            writeServiceArchive(
                path,
                appBackup = "app".toByteArray(),
                authBackup = "secret-key".toByteArray(),
            )
            Files.setPosixFilePermissions(path, worldReadable)
        }

        for (mode in
            listOf(
                BackupTransportMode.DEVICE_TO_DEVICE,
                BackupTransportMode.CLOUD_ENCRYPTED,
                BackupTransportMode.CLOUD_UNENCRYPTED,
            )) {
            val backupPath = controller.performBackup(mode, outputDir())
            assertEquals(
                ownerOnly,
                Files.getPosixFilePermissions(backupPath),
                "Expected 0600 permissions for $mode backup archive",
            )
        }

        // Also verify CLOUD_UNENCRYPTED when no auth_backup is present (no clearAuthBackupData
        // rewrite), directly exercising restrictArchivePermissions on the archive.
        onServiceBackup = { path ->
            writeServiceArchive(path, appBackup = "app".toByteArray(), authBackup = null)
            Files.setPosixFilePermissions(path, worldReadable)
        }
        val cloudNoAuthPath =
            controller.performBackup(BackupTransportMode.CLOUD_UNENCRYPTED, outputDir())
        assertEquals(
            ownerOnly,
            Files.getPosixFilePermissions(cloudNoAuthPath),
            "Expected 0600 permissions for CLOUD_UNENCRYPTED archive without auth_backup",
        )

        // D2D auth_backup-only (WithoutAppData) archives also receive 0600 permissions.
        onServiceBackup = { path ->
            writeServiceArchive(
                path,
                appBackup = "app".toByteArray(),
                authBackup = "secret-key".toByteArray(),
            )
            Files.setPosixFilePermissions(path, worldReadable)
        }
        backupServiceResult = BackupResult.WithoutAppData
        val authOnlyPath =
            controller.performBackup(BackupTransportMode.DEVICE_TO_DEVICE, outputDir())
        assertEquals(
            ownerOnly,
            Files.getPosixFilePermissions(authOnlyPath),
            "Expected 0600 permissions for WithoutAppData auth_backup archive",
        )
    }

    @Test
    fun restrictArchivePermissionsIgnoresRealNonPosixZipFilesystem() {
        val zipPath = tempFolder.root.toPath().resolve("non-posix.zip")
        val zipUri = URI.create("jar:${zipPath.toUri()}")
        FileSystems.newFileSystem(zipUri, mapOf("create" to "true")).use { zipFs ->
            val entry = zipFs.getPath("/archive.zip")
            Files.write(entry, "archive-bytes".toByteArray())
            assertTrue(Files.exists(entry))
            assertFailsWith<UnsupportedOperationException> {
                Files.setPosixFilePermissions(
                    entry,
                    setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                )
            }

            restrictArchivePermissions(entry)

            assertEquals("archive-bytes", Files.readAllBytes(entry).decodeToString())
        }

        // Non-existent path is a no-op.
        val missing = tempFolder.root.toPath().resolve("does-not-exist.zip")
        restrictArchivePermissions(missing)
        assertFalse(Files.exists(missing))
    }

    /**
     * Answers shell commands as a device on which every step of the local backup and restore flow
     * succeeds, except where [override] returns an output or throws.
     */
    private fun onHealthyDevice(override: (String) -> ShellCommandOutput? = { null }) {
        device.onShell { command ->
            override(command)
                ?: when {
                    command.startsWith("am instrument") -> shellOutput(runnerStdout("{}"))
                    command.startsWith("pm clear") -> shellOutput("Success\n")
                    command == "dumpsys package $PACKAGE" ->
                        shellOutput(packageDump(PACKAGE, stopped = false))
                    command == "dumpsys backup" ->
                        shellOutput(backupDump(enabled = true, LOCAL_TRANSPORT))
                    else -> null
                }
        }
    }

    /**
     * Answers shell commands as a device on which [instrumentations] target the app, given as
     * `package/class` components, and every action succeeds.
     */
    private fun onDeviceWithInstrumentations(vararg instrumentations: String) {
        device.onShell { command ->
            when {
                command.startsWith("pm list instrumentation") ->
                    shellOutput(
                        instrumentations.joinToString("") {
                            "instrumentation:$it (target=$PACKAGE)\n"
                        }
                    )
                command.startsWith("am instrument") -> shellOutput(runnerStdout("{}"))
                else -> null
            }
        }
    }

    /** Returns the only `am instrument` command run on the device. */
    private fun instrumentCommand(): String =
        device.commands.single { it.startsWith("am instrument") }

    /** Returns the `am instrument` commands run on [device], in order. */
    private fun instrumentCommands(device: FakeAdbDevice = this.device): List<String> =
        device.commands.filter { it.startsWith("am instrument") }

    /** Returns the run token that the `am instrument` command [command] passes to the runner. */
    private fun runTokenOf(command: String): String =
        assertNotNull(RUN_TOKEN_ARGUMENT.find(command), command).groupValues[1]

    /** Returns the `am instrument` command [command] without its run token, which no other has. */
    private fun withoutRunToken(command: String): String = command.replace(RUN_TOKEN_ARGUMENT, "")

    /** Returns the class of the action that [command] runs, or nothing if it runs none. */
    private fun actionClassOf(command: String): String =
        command.substringAfter("-e actionClass '", "").substringBefore("'")

    /**
     * Returns the class names and the arguments of the calls of the storage batch that [command]
     * runs with its calls inline.
     */
    private fun batchCalls(command: String): List<Pair<String, Map<String, String>>> {
        assertEquals(BATCH, actionClassOf(command), command)
        return decodeCalls(
            withoutRunToken(command)
                .substringAfter(" -e calls '")
                .substringBeforeLast("' ")
                // Undoes the shell quoting of the argument.
                .replace("'\\''", "'")
        )
    }

    /** Returns the class names and the arguments of the calls in [json], as a batch gets them. */
    private fun decodeCalls(json: String): List<Pair<String, Map<String, String>>> =
        Json.parseToJsonElement(json).jsonArray.map { call ->
            val members = call.jsonObject
            assertEquals(setOf("action", "args"), members.keys)
            members.getValue("action").jsonPrimitive.content to
                members.getValue("args").jsonObject.mapValues { (_, value) ->
                    value.jsonPrimitive.content
                }
        }

    /**
     * Returns what `am instrument` prints for a storage batch whose call at the index [failedCall]
     * reported [error].
     */
    private fun failedBatchStdout(failedCall: Int, error: String): String =
        instrumentOutput(
            buildJsonObject {
                put("isSuccess", false)
                put("errorMessage", error)
                put("stackTrace", "")
                put(
                    "payloadJson",
                    buildJsonObject {
                        put("failed_call", failedCall.toString())
                        put("status", "failure")
                        put("error", error)
                    }
                        .toString(),
                )
            }
                .toString()
        )

    /**
     * Returns what `am instrument` prints for a runner whose device library has no action
     * [actionClassName].
     */
    private fun missingActionStdout(actionClassName: String): String =
        instrumentOutput(
            buildJsonObject {
                put("isSuccess", false)
                put(
                    "errorMessage",
                    "Exception executing action: Could not load class $actionClassName",
                )
                put(
                    "stackTrace",
                    "java.lang.ClassNotFoundException: Could not load class $actionClassName\n",
                )
            }
                .toString()
        )

    /** Returns the messages that the controllers logged at INFO while [block] ran. */
    private fun infoLogsOf(block: () -> Unit): List<String> = logsOf(Level.INFO, block = block)

    /** Returns the messages logged by [loggerClass] at [level] while [block] ran. */
    private inline fun logsOf(
        level: Level,
        loggerClass: Class<*> = BackupRestoreControllerImpl::class.java,
        block: () -> Unit,
    ): List<String> {
        val logger = Logger.getLogger(loggerClass.name)
        val messages = Collections.synchronizedList(mutableListOf<String>())
        val handler =
            object : Handler() {
                override fun publish(record: LogRecord) {
                    if (record.level == level) messages += record.message.orEmpty()
                }

                override fun flush() {}

                override fun close() {}
            }
        logger.addHandler(handler)
        try {
            block()
        } finally {
            logger.removeHandler(handler)
        }
        return messages.toList()
    }

    /** Stubs reading `backup_testing_flows_type` as [value] and optional restore responses. */
    private fun stubTestingFlowsType(
        value: String,
        onRestore: () -> ShellCommandOutput? = { null },
    ) {
        device.onShell { command ->
            when {
                command == "settings get secure backup_testing_flows_type" ->
                    shellOutput("$value\n")
                command == "settings delete secure backup_testing_flows_type" ||
                    command.startsWith("settings put secure backup_testing_flows_type ") ->
                    onRestore()
                else -> null
            }
        }
    }

    /** Returns a controller on API 34 with custom [cleanupTimeout] and [service]. */
    private fun controllerWith(
        cleanupTimeout: kotlin.time.Duration = DEFAULT_CLEANUP_TIMEOUT,
        service: BackupService = fakeBackupService(),
    ) =
        BackupRestoreControllerImpl(
            device.session,
            FAKE_SERIAL,
            34,
            PACKAGE,
            cleanupTimeout = cleanupTimeout,
            backupServiceProvider = { service },
        )

    /** Returns a controller of the app on the fake device, taken to run API level [apiLevel]. */
    private fun controllerOnApi(apiLevel: Int, testedApks: List<Path> = emptyList()) =
        BackupRestoreControllerImpl(
            device.session,
            FAKE_SERIAL,
            apiLevel,
            PACKAGE,
            testedApks = testedApks,
            telemetryPublisher = { key, value -> publishedMetrics[key] = value },
            backupServiceProvider = { fakeBackupService() },
        )

    /**
     * Returns a shell handler that reports the full and minor API levels as [sdkFull] and
     * [sdkMinor] and Google Play services as installed with [gmsVersionCode], or as not installed
     * when it is null, and leaves other commands to the default output.
     */
    private fun gmsAnswers(
        gmsVersionCode: Long?,
        sdkMinor: String = "",
        sdkFull: String = "",
    ): (String) -> ShellCommandOutput? = { command ->
        when (command) {
            "getprop ro.build.version.sdk_full" -> shellOutput("$sdkFull\n")
            "getprop ro.build.version.sdk_minor" -> shellOutput("$sdkMinor\n")
            "pm list packages --show-versioncode com.google.android.gms" ->
                shellOutput(
                    "package:com.google.android.gms.supervision versionCode:106632\n" +
                        gmsVersionCode
                            ?.let { "package:com.google.android.gms versionCode:$it\n" }
                            .orEmpty()
                )
            else -> null
        }
    }

    /**
     * Returns a backup service whose backups end with [backupServiceResult] and whose restores end
     * with [restoreServiceResult]. Unless the backup result is an error, a backup first writes the
     * archive, as Studio's backup service does.
     */
    private fun fakeBackupService(): BackupService =
        // `backup` and `restore` are suspend functions, which Mockito cannot stub with `when`.
        mock(BackupService::class.java) { invocation ->
            when (invocation.method.name) {
                "backup" -> {
                    val result = backupServiceResult
                    if (result !is BackupResult.Error) {
                        val path = invocation.arguments[3] as Path
                        val writer = onServiceBackup
                        if (writer != null) {
                            writer(path)
                        } else {
                            path.toFile().writeText("archive")
                        }
                    }
                    result
                }
                "restore" -> {
                    onServiceRestore()
                    restoreServiceResult
                }
                else -> RETURNS_DEFAULTS.answer(invocation)
            }
        }

    /**
     * A backup service whose backups run until they are cancelled and then return the cancellation
     * as an error, as Studio's backup service does.
     */
    private class CancellationReturningBackupService :
        BackupService by mock(BackupService::class.java) {
        override suspend fun backup(
            serialNumber: String,
            applicationId: String,
            type: BackupType,
            backupFile: Path,
            listener: BackupProgressListener?,
        ): BackupResult =
            try {
                awaitCancellation()
            } catch (e: CancellationException) {
                BackupResult.Error(ErrorCode.UNEXPECTED_ERROR, e)
            }
    }

    private fun assertFailure(
        stage: BackupExecutionStage,
        errorCode: BackupErrorCode,
        controller: BackupRestoreControllerImpl = this.controller,
    ) {
        val summary = assertNotNull(controller.lastExecutionSummary)
        assertFalse(summary.isSuccess)
        assertEquals(stage, summary.failureStage)
        assertEquals(errorCode, summary.errorCode)
    }

    private fun outputDir() = tempFolder.root.toPath()

    private fun writeServiceArchive(
        archive: Path,
        appBackup: ByteArray = ByteArray(0),
        authBackup: ByteArray? = null,
    ) {
        ZipOutputStream(Files.newOutputStream(archive)).use { zip ->
            zip.putNextEntry(ZipEntry(BackupService.METADATA_FILE))
            zip.write("metadata".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(BackupService.APP_DATA_FILE))
            zip.write(appBackup)
            zip.closeEntry()
            if (authBackup != null) {
                zip.putNextEntry(ZipEntry(BackupService.AUTH_DATA_FILE))
                zip.write(authBackup)
                zip.closeEntry()
            }
        }
    }

    /** Returns a new marker of a LOCAL backup of [packageName] made on [serial], named [name]. */
    private fun localArchive(
        packageName: String = PACKAGE,
        serial: String = FAKE_SERIAL,
        name: String = "backup_local_device.zip",
    ): Path {
        val archive = tempFolder.root.toPath().resolve(name)
        ZipOutputStream(Files.newOutputStream(archive)).use { zip ->
            zip.putNextEntry(ZipEntry("androidx.test.backup.local.properties"))
            zip.write("package=$packageName\nserial=$serial\n".toByteArray())
            zip.closeEntry()
        }
        return archive
    }

    private fun serviceArchiveWithMetadata(
        name: String,
        packageName: String,
        backupType: BackupType,
    ): Path {
        val archive = tempFolder.root.toPath().resolve(name)
        ZipOutputStream(Files.newOutputStream(archive)).use { zip ->
            zip.putNextEntry(ZipEntry(BackupService.METADATA_FILE))
            zip.write(
                ("${BackupService.PROPERTY_APPLICATION_ID}=$packageName\n" +
                        "${BackupService.PROPERTY_BACKUP_TYPE}=${backupType.name}\n")
                    .toByteArray(Charsets.UTF_8)
            )
            zip.closeEntry()
        }
        return archive
    }

    /** Stack-trace recovery may wrap an exception that crosses a coroutine in a copy of it. */
    private fun Throwable.rootCause(): Throwable = generateSequence(this) { it.cause }.last()

    private companion object {
        const val PACKAGE = "com.example.app"
        const val RUNNER = "androidx.test.backup.BackupRestoreTestRunner"

        /** The device file in which the host keeps the token of the run that it waits for. */
        const val RUN_TOKEN_FILE = "/data/local/tmp/backup_run_$PACKAGE.token"

        /** The run token in an `am instrument` command, as the last argument of the runner. */
        val RUN_TOKEN_ARGUMENT = Regex(" -e runToken '([0-9a-f-]{36})'(?= \\S+$)")
        const val POPULATE = "androidx.test.backup.actions.PopulateStorageAction"
        const val ASSERT = "androidx.test.backup.actions.AssertStorageAction"
        const val BATCH = "androidx.test.backup.actions.StorageBatchAction"
        val LOCAL = BackupTransportMode.LOCAL
        val CLOUD = BackupTransportMode.CLOUD_ENCRYPTED
        val PREFERENCE = StorageDomain.Preference("app_prefs", "key", "val")
        val FILE = StorageDomain.TextFile("notes.txt", "it's here")
        val DATABASE = StorageDomain.Database("app.db", "users", "id", 1, mapOf("name" to "Ann"))
        val EXCLUDED_FILE = StorageDomain.ExcludedData(StorageDomain.TextFile("cache.txt", "tmp"))
        val SHORT_TIMEOUT: Duration = Duration.ofMillis(200)
        const val CUSTOM_POPULATE = "com.example.backup.CreateKeyAction"
        const val CUSTOM_VERIFY = "com.example.backup.VerifyKeyAction"

        /** What Google Play services logs when it restores the restore key of the app. */
        const val RESTORED_KEY_LOG =
            "10-14 07:21:50.666 18335 18694 I Backup  : [TestingFlowsUtils] Restore Credential " +
                "Key present for package: $PACKAGE\n" +
                "10-14 07:21:50.700 18335 18694 I Backup  : [TestingFlowsUtils] Written 4 out " +
                "of 4 bytes to Blockstore.\n"
        val CUSTOM_DATA =
            StorageDomain.CustomData(
                CUSTOM_POPULATE,
                CUSTOM_VERIFY,
                populateArgs = mapOf("rp_id" to "example.com"),
                verifyArgs = mapOf("rp_id" to "example.com"),
            )
    }
}
