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

package androidx.test.backup

import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.DeadObjectException
import android.os.ParcelFileDescriptor
import android.os.PersistableBundle
import androidx.annotation.RequiresApi
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import java.io.IOException
import java.util.UUID
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Tests how [BackupRestoreTestRunner] runs an action and reports its outcome to the host. */
@RunWith(AndroidJUnit4::class)
public class BackupRestoreTestRunnerTest {

    /** The statuses that the runner sent, in order. */
    private val statuses = mutableListOf<Pair<Int, Bundle>>()

    /** The device file in which the host keeps the token of the run that it waits for. */
    private val runTokenFile =
        "/data/local/tmp/backup_run_" +
            InstrumentationRegistry.getInstrumentation().targetContext.packageName +
            ".token"

    @Before
    public fun resetCountedRuns() {
        CountingAction.runs = 0
    }

    /** The arguments that the runner reads itself are not the action's. */
    @Test
    public fun passesTheActionOnlyItsOwnArguments() {
        val result =
            resultOf(
                runAction(
                    bundleOf(
                        "actionClass" to EchoArgsAction::class.java.name,
                        "debug" to "false",
                        "runToken" to RUN_TOKEN,
                        "redirect_dir" to "/data/local/tmp",
                        "key" to "value",
                    ),
                    readFile = { RUN_TOKEN },
                )
            )

        assertTrue(result.getBoolean("isSuccess"))
        assertEquals(mapOf("key" to "value", "status" to "success"), payloadOf(result))
    }

    /** The host keeps the token of a run in the run token file of the app while it waits. */
    @Test
    public fun runsTheActionOfTheRunThatTheHostWaitsFor() {
        val filesRead = mutableListOf<String>()

        val result =
            resultOf(
                runAction(
                    countingRun(),
                    readFile = { path ->
                        filesRead += path
                        "$RUN_TOKEN\n"
                    },
                )
            )

        assertTrue(result.getBoolean("isSuccess"))
        assertEquals(1, CountingAction.runs)
        assertEquals(listOf(runTokenFile), filesRead)
    }

    /** The host deletes the run token file when it stops waiting for the run. */
    @Test
    public fun doesNotRunTheActionWhenTheRunTokenFileIsMissing() {
        val result =
            resultOf(
                runAction(
                    countingRun(),
                    readFile = { throw IOException("$it is empty or can't be read") },
                )
            )

        assertEquals(0, CountingAction.runs)
        assertFalse(result.getBoolean("isSuccess"))
        assertEquals(
            "Did not run $COUNTING_ACTION: the host is not waiting for this run ($runTokenFile " +
                "is empty or can't be read).",
            result.getString("errorMessage"),
        )
        assertFalse(result.has("payloadJson"))
    }

    /** The run token file holds the token of the run that the host started last. */
    @Test
    public fun doesNotRunTheActionWhenTheRunTokenFileHoldsAnotherToken() {
        for (content in listOf("another-token\n", "$RUN_TOKEN-2", "prefix-$RUN_TOKEN", "\n")) {
            val result = resultOf(runAction(countingRun(), readFile = { content }))

            assertEquals(content, 0, CountingAction.runs)
            assertFalse(content, result.getBoolean("isSuccess"))
            assertEquals(
                "Did not run $COUNTING_ACTION: the host is waiting for another run " +
                    "($runTokenFile does not hold the token of this one).",
                result.getString("errorMessage"),
            )
        }
    }

    /**
     * An instrumentation has a UiAutomation only through the `am instrument` call that started it,
     * so without one the host can't be waiting for the run.
     */
    @Test
    public fun doesNotRunTheActionWithoutUiAutomation() {
        // An instrumentation that `am instrument` did not start has no UiAutomation.
        val detached = Instrumentation()

        val result =
            resultOf(
                runAction(
                    countingRun(),
                    readFile = { BackupRestoreTestRunner.readFileAsShell(detached, it) },
                )
            )

        assertEquals(0, CountingAction.runs)
        assertFalse(result.getBoolean("isSuccess"))
        assertEquals(
            "Did not run $COUNTING_ACTION: the host is not waiting for this run (Can't connect " +
                "to UiAutomation to read $runTokenFile).",
            result.getString("errorMessage"),
        )
    }

    /** UiAutomation, through which the shell is reached, fails to connect while another is. */
    @Test
    public fun doesNotRunTheActionWhenUiAutomationFailsToConnect() {
        val result =
            resultOf(
                runAction(
                    countingRun(),
                    readFile = { throw IllegalStateException("UiAutomationService registered!") },
                )
            )

        assertEquals(0, CountingAction.runs)
        assertFalse(result.getBoolean("isSuccess"))
        assertEquals(
            "Did not run $COUNTING_ACTION: the run token can't be read as the shell user " +
                "(UiAutomationService registered!). Another UiAutomation session on the device, " +
                "such as the one of a UI test, can be the cause.",
            result.getString("errorMessage"),
        )
    }

    /** A host that predates run tokens sends none, and its actions run as before. */
    @Test
    public fun runsTheActionWithoutARunToken() {
        val result = runWith("actionClass" to COUNTING_ACTION)

        assertTrue(result.getBoolean("isSuccess"))
        assertEquals(1, CountingAction.runs)
    }

    /** Nothing of a run that the host doesn't wait for is read, loaded or waited for. */
    @Test
    public fun checksTheRunTokenBeforeAnythingElseOfTheRun() {
        val filesRead = mutableListOf<String>()

        val result =
            resultOf(
                runAction(
                    bundleOf(
                        "actionClass" to "com.example.MissingAction",
                        "runToken" to RUN_TOKEN,
                        "argsFile" to ARGS_FILE,
                    ),
                    readFile = { path ->
                        filesRead += path
                        "another-token"
                    },
                )
            )

        assertEquals(listOf(runTokenFile), filesRead)
        assertTrue(result.getString("errorMessage").startsWith("Did not run "))
    }

    /** The host writes the run token file as the shell user, and deletes it the same way. */
    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    public fun runsTheActionOnlyWhileTheShellKeepsItsRunTokenInTheFile() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val readAsShell = { path: String ->
            BackupRestoreTestRunner.readFileAsShell(instrumentation, path)
        }
        try {
            // As the host writes it: the token and a line break.
            writeFileAsShell(runTokenFile, "$RUN_TOKEN\n")
            assertTrue(resultOf(runAction(countingRun(), readAsShell)).getBoolean("isSuccess"))
            assertEquals(1, CountingAction.runs)

            writeFileAsShell(runTokenFile, "another-token\n")
            assertFalse(resultOf(runAction(countingRun(), readAsShell)).getBoolean("isSuccess"))
        } finally {
            runAsShell("rm -f $runTokenFile")
        }
        assertFalse(resultOf(runAction(countingRun(), readAsShell)).getBoolean("isSuccess"))
        assertEquals(1, CountingAction.runs)
    }

    @Test
    public fun reportsTheFailureThatTheActionReturns() {
        val result = runWith("actionClass" to FailingAction::class.java.name)

        assertFalse(result.getBoolean("isSuccess"))
        assertEquals("Expected 'a' but found 'b'", result.getString("errorMessage"))
        assertEquals("failure", payloadOf(result)["status"])
    }

    @Test
    public fun reportsAnExceptionOfTheActionWithItsStackTrace() {
        val result = runWith("actionClass" to ThrowingAction::class.java.name)

        assertFalse(result.getBoolean("isSuccess"))
        assertEquals("Exception executing action: Action crashed", result.getString("errorMessage"))
        assertTrue(result.getString("stackTrace").contains("ThrowingAction.execute"))
        assertFalse(result.has("payloadJson"))
    }

    /**
     * The host reads the `"Could not load class <name>"` prefix to tell that the device library
     * predates an action, and the message also lists available [BackupDeviceAction] classes.
     */
    @Test
    public fun reportsAnActionClassThatCannotBeLoaded() {
        val result = runWith("actionClass" to "com.example.MissingAction")

        assertFalse(result.getBoolean("isSuccess"))
        val errorMessage = result.getString("errorMessage")
        assertTrue(
            errorMessage,
            errorMessage.startsWith(
                "Exception executing action: Could not load class com.example.MissingAction"
            ),
        )
        assertTrue(errorMessage, errorMessage.contains("Available BackupDeviceAction classes:"))
        val listedClasses =
            errorMessage.substringAfter("Available BackupDeviceAction classes: ").split(", ")
        assertTrue(errorMessage, EchoArgsAction::class.java.name in listedClasses)
        assertTrue(errorMessage, COUNTING_ACTION in listedClasses)
        assertTrue(
            errorMessage,
            "androidx.test.backup.actions.PopulateStorageAction" in listedClasses,
        )
        assertTrue(
            errorMessage,
            "androidx.test.backup.actions.AssertStorageAction" in listedClasses,
        )
        assertFalse(
            errorMessage,
            "androidx.test.backup.actions.StorageBatchAction" in listedClasses,
        )
        assertTrue(errorMessage, errorMessage.length < MAX_TEXT_CHARS)
    }

    /**
     * [BackupActivityLifecycleMonitor] tracks all activity lifecycle stages, notifies callbacks
     * safely even under re-entrant removal or throwing listeners, and enforces main-thread access.
     */
    @Test
    public fun tracksActivityLifecycleStagesAndCallbacksInMonitor() {
        val monitor = BackupRestoreTestRunner().lifecycleMonitor
        val stages = mutableListOf<Stage>()
        lateinit var oneShotCallback: ActivityLifecycleCallback
        oneShotCallback = ActivityLifecycleCallback { _, stage ->
            if (stage == Stage.CREATED) {
                monitor.removeLifecycleCallback(oneShotCallback)
            }
        }
        val throwingCallback = ActivityLifecycleCallback { _, _ ->
            throw IllegalStateException("listener boom")
        }
        val callback = ActivityLifecycleCallback { _, stage -> stages += stage }
        monitor.addLifecycleCallback(oneShotCallback)
        monitor.addLifecycleCallback(throwingCallback)
        monitor.addLifecycleCallback(callback)

        val instrumentation = InstrumentationRegistry.getInstrumentation()
        lateinit var activity: Activity
        lateinit var unknownActivity: Activity
        instrumentation.runOnMainSync {
            activity = TestUiActivity()
            unknownActivity = TestUiActivity()
            assertThrows(IllegalArgumentException::class.java) {
                monitor.getLifecycleStageOf(unknownActivity)
            }

            for (stage in
                listOf(
                    Stage.PRE_ON_CREATE,
                    Stage.CREATED,
                    Stage.STARTED,
                    Stage.RESUMED,
                    Stage.PAUSED,
                    Stage.STOPPED,
                    Stage.RESTARTED,
                    Stage.DESTROYED,
                )) {
                monitor.signalLifecycleChange(stage, activity)
                assertEquals(stage, monitor.getLifecycleStageOf(activity))
                assertTrue(activity in monitor.getActivitiesInStage(stage))
            }
        }
        assertThrows(IllegalStateException::class.java) {
            monitor.getLifecycleStageOf(activity)
        }
        monitor.removeLifecycleCallback(throwingCallback)
        monitor.removeLifecycleCallback(callback)

        assertEquals(
            listOf(
                Stage.PRE_ON_CREATE,
                Stage.CREATED,
                Stage.STARTED,
                Stage.RESUMED,
                Stage.PAUSED,
                Stage.STOPPED,
                Stage.RESTARTED,
                Stage.DESTROYED,
            ),
            stages,
        )
    }

    /** `ActivityScenario` and Espresso `onView` succeed inside a [BackupDeviceAction]. */
    @Test
    public fun runsDeviceActionUsingActivityScenarioAndEspresso() {
        val previousMonitor = ActivityLifecycleMonitorRegistry.getInstance()
        val backupMonitor = BackupRestoreTestRunner().lifecycleMonitor
        val bridge = ActivityLifecycleCallback { activity, stage ->
            backupMonitor.signalLifecycleChange(stage, activity)
        }
        previousMonitor.addLifecycleCallback(bridge)
        ActivityLifecycleMonitorRegistry.registerInstance(backupMonitor)
        try {
            val result = runWith("actionClass" to UiVerificationAction::class.java.name)

            assertTrue(result.toString(), result.getBoolean("isSuccess"))
            assertEquals(TestUiActivity.LABEL_TEXT, payloadOf(result)["verified_text"])
        } finally {
            ActivityLifecycleMonitorRegistry.registerInstance(previousMonitor)
            previousMonitor.removeLifecycleCallback(bridge)
        }
    }

    /**
     * All eight `callActivityOn*` overrides on [BackupRestoreTestRunner] forward lifecycle stages
     * to [BackupRestoreTestRunner.lifecycleMonitor] in order (with `PRE_ON_CREATE` before
     * `onCreate` and `CREATED` after it for both `callActivityOnCreate` overloads) and never signal
     * the monitor when given a null `Activity`.
     */
    @Test
    public fun callActivityOnOverridesSignalLifecycleMonitorAndIgnoreNullActivity() {
        val runner = BackupRestoreTestRunner()
        val monitor = runner.lifecycleMonitor
        val events = mutableListOf<String>()
        val stages = mutableListOf<Stage>()
        val callback = ActivityLifecycleCallback { _, stage ->
            events += stage.name
            stages += stage
        }
        monitor.addLifecycleCallback(callback)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        try {
            // 1. Exercise real super.callActivityOn* delegation on a live TestUiActivity for the
            //    7 non-destructive overrides, verifying PRE_ON_CREATE -> onCreate -> CREATED.
            ActivityScenario.launch(TestUiActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    TestUiActivity.onLifecycleEvent = { events += it }

                    runner.callActivityOnCreate(activity, null)
                    assertEquals(
                        listOf("PRE_ON_CREATE", "onCreate(Bundle)", "CREATED"),
                        events.toList(),
                    )
                    assertEquals(Stage.CREATED, monitor.getLifecycleStageOf(activity))

                    events.clear()
                    runner.callActivityOnCreate(activity, null, PersistableBundle())
                    assertEquals("PRE_ON_CREATE", events.first())
                    assertEquals("CREATED", events.last())
                    assertTrue(
                        events.toString(),
                        events.indexOf("onCreate(Bundle,PersistableBundle)") in
                            1 until events.lastIndex,
                    )
                    assertEquals(Stage.CREATED, monitor.getLifecycleStageOf(activity))

                    TestUiActivity.onLifecycleEvent = null
                    stages.clear()

                    runner.callActivityOnStart(activity)
                    assertEquals(Stage.STARTED, monitor.getLifecycleStageOf(activity))

                    runner.callActivityOnResume(activity)
                    assertEquals(Stage.RESUMED, monitor.getLifecycleStageOf(activity))

                    runner.callActivityOnPause(activity)
                    assertEquals(Stage.PAUSED, monitor.getLifecycleStageOf(activity))

                    runner.callActivityOnStop(activity)
                    assertEquals(Stage.STOPPED, monitor.getLifecycleStageOf(activity))

                    runner.callActivityOnRestart(activity)
                    assertEquals(Stage.RESTARTED, monitor.getLifecycleStageOf(activity))
                }
            }
            assertEquals(
                listOf(
                    Stage.STARTED,
                    Stage.RESUMED,
                    Stage.PAUSED,
                    Stage.STOPPED,
                    Stage.RESTARTED,
                ),
                stages,
            )

            // 2. Verify all 8 overrides (including callActivityOnDestroy) dispatch super before
            //    signaling the post-call stage, and tolerate a null Activity without signaling.
            val dispatchRunner = BackupRestoreTestRunner()
            val dispatchEvents = mutableListOf<String>()
            val dispatchCallback = ActivityLifecycleCallback { _, stage ->
                dispatchEvents += stage.name
            }
            dispatchRunner.lifecycleMonitor.addLifecycleCallback(dispatchCallback)
            dispatchRunner.dispatchLifecycleSuper = { name, _ -> dispatchEvents += "super:$name" }
            try {
                instrumentation.runOnMainSync {
                    val activity = TestUiActivity()
                    dispatchRunner.callActivityOnCreate(activity, null)
                    dispatchRunner.callActivityOnCreate(activity, null, PersistableBundle())
                    dispatchRunner.callActivityOnStart(activity)
                    dispatchRunner.callActivityOnResume(activity)
                    dispatchRunner.callActivityOnPause(activity)
                    dispatchRunner.callActivityOnStop(activity)
                    dispatchRunner.callActivityOnRestart(activity)
                    dispatchRunner.callActivityOnDestroy(activity)
                    assertEquals(
                        Stage.DESTROYED,
                        dispatchRunner.lifecycleMonitor.getLifecycleStageOf(activity),
                    )
                }
                assertEquals(
                    listOf(
                        "PRE_ON_CREATE",
                        "super:callActivityOnCreate(Bundle)",
                        "CREATED",
                        "PRE_ON_CREATE",
                        "super:callActivityOnCreate(Bundle,PersistableBundle)",
                        "CREATED",
                        "super:callActivityOnStart",
                        "STARTED",
                        "super:callActivityOnResume",
                        "RESUMED",
                        "super:callActivityOnPause",
                        "PAUSED",
                        "super:callActivityOnStop",
                        "STOPPED",
                        "super:callActivityOnRestart",
                        "RESTARTED",
                        "super:callActivityOnDestroy",
                        "DESTROYED",
                    ),
                    dispatchEvents,
                )

                // Null Activity never signals lifecycleMonitor (with either stubbed or real super).
                dispatchEvents.clear()
                instrumentation.runOnMainSync {
                    dispatchRunner.callActivityOnCreate(null, null)
                    dispatchRunner.callActivityOnCreate(null, null, PersistableBundle())
                    dispatchRunner.callActivityOnStart(null)
                    dispatchRunner.callActivityOnResume(null)
                    dispatchRunner.callActivityOnPause(null)
                    dispatchRunner.callActivityOnStop(null)
                    dispatchRunner.callActivityOnRestart(null)
                    dispatchRunner.callActivityOnDestroy(null)
                }
                assertTrue(
                    dispatchEvents.toString(),
                    dispatchEvents.all { it.startsWith("super:") },
                )
                assertEquals(8, dispatchEvents.size)
            } finally {
                dispatchRunner.lifecycleMonitor.removeLifecycleCallback(dispatchCallback)
            }

            stages.clear()
            instrumentation.runOnMainSync {
                for (call in
                    listOf<() -> Unit>(
                        { runner.callActivityOnCreate(null, null) },
                        { runner.callActivityOnCreate(null, null, PersistableBundle()) },
                        { runner.callActivityOnStart(null) },
                        { runner.callActivityOnResume(null) },
                        { runner.callActivityOnPause(null) },
                        { runner.callActivityOnStop(null) },
                        { runner.callActivityOnRestart(null) },
                        { runner.callActivityOnDestroy(null) },
                    )) {
                    assertThrows(NullPointerException::class.java) { call() }
                }
            }
            assertTrue(stages.toString(), stages.isEmpty())
        } finally {
            TestUiActivity.onLifecycleEvent = null
            monitor.removeLifecycleCallback(callback)
        }
    }

    @Test
    public fun reportsAMissingActionClass() {
        val result = runWith("key" to "value")

        assertFalse(result.getBoolean("isSuccess"))
        assertEquals("No actionClass parameter specified.", result.getString("errorMessage"))
    }

    @Test
    public fun reportsMissingArguments() {
        val result = resultOf(runAction(arguments = null))

        assertFalse(result.getBoolean("isSuccess"))
        assertEquals("No instrumentation arguments received.", result.getString("errorMessage"))
    }

    /** The action gets the arguments in the file, and none of the instrumentation arguments. */
    @Test
    public fun passesTheActionTheArgumentsInTheArgsFile() {
        val filesRead = mutableListOf<String>()

        val result =
            resultOf(
                runAction(
                    bundleOf(
                        "actionClass" to EchoArgsAction::class.java.name,
                        "argsFile" to ARGS_FILE,
                        "extra" to "not for the action",
                    ),
                    readFile = { path ->
                        filesRead += path
                        """{"key":"value","quote":"a\"b"}"""
                    },
                )
            )

        assertEquals(listOf(ARGS_FILE), filesRead)
        assertEquals(
            mapOf("key" to "value", "quote" to "a\"b", "status" to "success"),
            payloadOf(result),
        )
    }

    @Test
    public fun reportsAnArgsFileThatCannotBeRead() {
        val result =
            resultOf(
                runAction(
                    bundleOf(
                        "actionClass" to EchoArgsAction::class.java.name,
                        "argsFile" to ARGS_FILE,
                    ),
                    readFile = { throw IOException("No such file") },
                )
            )

        assertFalse(result.getBoolean("isSuccess"))
        assertEquals(
            "Failed to read the action arguments from $ARGS_FILE: No such file",
            result.getString("errorMessage"),
        )
    }

    @Test
    public fun reportsAnArgsFileWithAValueThatIsNotAString() {
        val result =
            resultOf(
                runAction(
                    bundleOf(
                        "actionClass" to EchoArgsAction::class.java.name,
                        "argsFile" to ARGS_FILE,
                    ),
                    readFile = { """{"count":1}""" },
                )
            )

        assertEquals(
            "Failed to read the action arguments from $ARGS_FILE: The value of 'count' is not a " +
                "string",
            result.getString("errorMessage"),
        )
    }

    /** A result too large for one Binder transaction goes to the host in parts, as statuses. */
    @Test
    public fun sendsAResultTooLargeForOneTransactionInParts() {
        val data = "x".repeat(3 * MAX_RESULT_CHARS_PER_TRANSACTION)

        val bundle =
            runAction(bundleOf("actionClass" to EchoArgsAction::class.java.name, "data" to data))

        assertNull(bundle.getString("resultJson"))
        val parts = statuses.map { (code, status) ->
            status.getString("resultPart")!!.also {
                assertEquals(1, code)
            }
        }
        assertEquals(parts.size.toString(), bundle.getString("resultParts"))
        assertTrue(parts.all { it.length <= MAX_RESULT_CHARS_PER_TRANSACTION })
        val outcomeJson = parts.joinToString("")
        assertEquals(outcomeJson.length.toString(), bundle.getString("resultLength"))
        assertEquals(
            mapOf("data" to data, "status" to "success"),
            payloadOf(JSONObject(outcomeJson)),
        )
    }

    /** A lone surrogate does not survive the trip to the host, so parts keep pairs whole. */
    @Test
    public fun neverSplitsASurrogatePairBetweenParts() {
        val emoji = "\uD83D\uDE00"
        // Each of the two lengths of padding puts a part boundary inside a pair for one of them.
        for (padding in listOf("", "a")) {
            statuses.clear()
            val data = padding + emoji.repeat(MAX_RESULT_CHARS_PER_TRANSACTION)

            runAction(bundleOf("actionClass" to EchoArgsAction::class.java.name, "data" to data))

            val parts = statuses.map { (_, status) -> status.getString("resultPart")!! }
            assertTrue(parts.size > 1)
            for (part in parts) {
                assertFalse(Character.isHighSurrogate(part.last()))
                assertFalse(Character.isLowSurrogate(part.first()))
            }
            assertEquals(data, payloadOf(JSONObject(parts.joinToString("")))["data"])
        }
    }

    @Test
    public fun truncatesALongStackTrace() {
        val result = runWith("actionClass" to LongMessageThrowingAction::class.java.name)

        val stackTrace = result.getString("stackTrace")
        assertTrue(stackTrace.startsWith("java.lang.IllegalStateException: xxx"))
        assertTrue(stackTrace.endsWith(TRUNCATION_MARKER))
        assertEquals(MAX_TEXT_CHARS + TRUNCATION_MARKER.length, stackTrace.length)
    }

    @Test
    public fun truncatesALongErrorMessage() {
        val result = runWith("actionClass" to LongMessageThrowingAction::class.java.name)

        val errorMessage = result.getString("errorMessage")
        assertTrue(errorMessage.startsWith("Exception executing action: xxx"))
        assertTrue(errorMessage.endsWith(TRUNCATION_MARKER))
        assertEquals(MAX_TEXT_CHARS + TRUNCATION_MARKER.length, errorMessage.length)
    }

    @Test
    public fun finishesARunWhoseReadsAsTheShellWorked() {
        var finished = false

        BackupRestoreTestRunner.endRun(
            Bundle(),
            shellFailure = null,
            finish = { finished = true },
            sendStatus = { code, status -> statuses += code to status },
        )

        assertTrue(finished)
        assertTrue(statuses.isEmpty())
    }

    /**
     * UiAutomation runs in the `am instrument` call that started the run. Once the host has dropped
     * that call, the process of the run belongs to whatever started it since.
     */
    @Test
    public fun leavesTheProcessAloneWhenTheHostHasDroppedTheRun() {
        var finished = false

        BackupRestoreTestRunner.endRun(
            Bundle(),
            shellFailure = RuntimeException("Error while connecting", DeadObjectException()),
            finish = { finished = true },
            sendStatus = { code, status -> statuses += code to status },
        )

        assertFalse(finished)
        assertTrue(statuses.isEmpty())
    }

    /** A host that waits for the run gets its result at once, although the run can't finish. */
    @Test
    public fun sendsTheResultInAStatusAndEndsTheProcessWhenUiAutomationFailedForAWaitingHost() {
        var finished = false
        val results = Bundle().apply { putString("resultJson", """{"isSuccess":false}""") }
        val failure = IllegalStateException("UiAutomationService registered!")

        val e =
            assertThrows(IllegalStateException::class.java) {
                BackupRestoreTestRunner.endRun(
                    results,
                    shellFailure = failure,
                    finish = { finished = true },
                    sendStatus = { code, status -> statuses += code to status },
                )
            }

        assertEquals(failure, e.cause)
        assertFalse(finished)
        assertEquals(listOf(2), statuses.map { (code, _) -> code })
        assertEquals("""{"isSuccess":false}""", statuses.single().second.getString("resultJson"))
    }

    /** The host pushes the arguments file as the shell user, which the app itself can't read. */
    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    public fun runsTheActionWithTheArgumentsInAFileThatTheShellWrote() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val path = "/data/local/tmp/backup_runner_test_${UUID.randomUUID()}.json"
        writeFileAsShell(path, """{"key":"value from the shell"}""")
        try {
            val result =
                resultOf(
                    runAction(
                        bundleOf(
                            "actionClass" to EchoArgsAction::class.java.name,
                            "argsFile" to path,
                        ),
                        readFile = { BackupRestoreTestRunner.readFileAsShell(instrumentation, it) },
                    )
                )

            assertEquals(
                mapOf("key" to "value from the shell", "status" to "success"),
                payloadOf(result),
            )
        } finally {
            runAsShell("rm -f $path")
        }
    }

    @Test
    public fun readFileAsShellReportsAFileThatDoesNotExist() {
        val path = "/data/local/tmp/backup_runner_test_${UUID.randomUUID()}.json"

        val e =
            assertThrows(IOException::class.java) {
                BackupRestoreTestRunner.readFileAsShell(
                    InstrumentationRegistry.getInstrumentation(),
                    path,
                )
            }

        assertEquals("$path is empty or can't be read", e.message)
    }

    /** The shell command is split on whitespace and runs without a shell. */
    @Test
    public fun readFileAsShellRejectsAPathThatTheCommandWouldMisread() {
        for (path in listOf("args.json", "-n", "/data/local/tmp/a b.json")) {
            val e =
                assertThrows(IOException::class.java) {
                    BackupRestoreTestRunner.readFileAsShell(
                        InstrumentationRegistry.getInstrumentation(),
                        path,
                    )
                }
            assertEquals("Not an absolute path without whitespace: '$path'", e.message)
        }
    }

    /** Runs the runner with the instrumentation [arguments], and returns the result it reports. */
    private fun runWith(vararg arguments: Pair<String, String>): JSONObject =
        resultOf(runAction(bundleOf(*arguments)))

    private fun runAction(
        arguments: Bundle?,
        readFile: (String) -> String = { throw AssertionError("Unexpected read of $it") },
    ): Bundle {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        return BackupRestoreTestRunner.runAction(
            arguments,
            instrumentation.context,
            instrumentation.targetContext,
            readFile,
            sendStatus = { code, status -> statuses += code to status },
        )
    }

    private fun bundleOf(vararg arguments: Pair<String, String>): Bundle =
        Bundle().apply { arguments.forEach { (key, value) -> putString(key, value) } }

    /** Returns the arguments of a run of [CountingAction] with the run token [RUN_TOKEN]. */
    private fun countingRun(): Bundle =
        bundleOf("actionClass" to COUNTING_ACTION, "runToken" to RUN_TOKEN)

    /**
     * Returns the result that the host reads from the result bundle of the runner, and from the
     * parts that the runner sent before it when the result is too large for one transaction.
     */
    private fun resultOf(bundle: Bundle): JSONObject =
        JSONObject(
            bundle.getString("resultJson")
                ?: statuses.joinToString("") { (_, status) -> status.getString("resultPart")!! }
        )

    private fun payloadOf(result: JSONObject): Map<String, String> =
        toMap(result.getString("payloadJson"))

    /** Returns the members of the JSON object [json], whose values are all strings. */
    private fun toMap(json: String): Map<String, String> {
        val jsonObject = JSONObject(json)
        return jsonObject.keys().asSequence().associateWith { jsonObject.getString(it) }
    }

    /** Writes [content] to [path] as the shell user, the way the host pushes a file. */
    @RequiresApi(Build.VERSION_CODES.S)
    private fun writeFileAsShell(path: String, content: String) {
        val (stdout, stdin) = uiAutomation().executeShellCommandRw("tee $path")
        ParcelFileDescriptor.AutoCloseOutputStream(stdin).use { it.write(content.toByteArray()) }
        // tee echoes what it wrote, and ends once its input does.
        ParcelFileDescriptor.AutoCloseInputStream(stdout).use { it.readBytes() }
    }

    /** Runs [command] as the shell user and waits for it to end. */
    private fun runAsShell(command: String) {
        ParcelFileDescriptor.AutoCloseInputStream(uiAutomation().executeShellCommand(command)).use {
            it.readBytes()
        }
    }

    private fun uiAutomation(): UiAutomation =
        InstrumentationRegistry.getInstrumentation()
            .getUiAutomation(UiAutomation.FLAG_DONT_USE_ACCESSIBILITY)

    /** Returns its arguments as its result. */
    public class EchoArgsAction : BackupDeviceAction {
        override fun execute(
            context: Context,
            args: BackupDeviceActionArgs,
        ): BackupDeviceActionResult = BackupDeviceActionResult.success(args.payload)
    }

    /** Counts how often it runs. */
    public class CountingAction : BackupDeviceAction {
        override fun execute(
            context: Context,
            args: BackupDeviceActionArgs,
        ): BackupDeviceActionResult {
            runs++
            return BackupDeviceActionResult.success()
        }

        public companion object {
            /** The number of runs since the test last reset it. */
            @JvmStatic public var runs: Int = 0
        }
    }

    /** Reports a failed check, as an assertion does. */
    public class FailingAction : BackupDeviceAction {
        override fun execute(
            context: Context,
            args: BackupDeviceActionArgs,
        ): BackupDeviceActionResult = BackupDeviceActionResult.failure("Expected 'a' but found 'b'")
    }

    /** Crashes. */
    public class ThrowingAction : BackupDeviceAction {
        override fun execute(
            context: Context,
            args: BackupDeviceActionArgs,
        ): BackupDeviceActionResult = throw IllegalStateException("Action crashed")
    }

    /** Crashes with a message, and so a stack trace, longer than the runner reports. */
    public class LongMessageThrowingAction : BackupDeviceAction {
        override fun execute(
            context: Context,
            args: BackupDeviceActionArgs,
        ): BackupDeviceActionResult = throw IllegalStateException("x".repeat(2 * MAX_TEXT_CHARS))
    }

    /** Launches [TestUiActivity] with `ActivityScenario` and verifies its text with Espresso. */
    public class UiVerificationAction : BackupDeviceAction {
        override fun execute(
            context: Context,
            args: BackupDeviceActionArgs,
        ): BackupDeviceActionResult {
            // Confirm a lifecycle monitor is registered (required by ActivityScenario and
            // Espresso).
            ActivityLifecycleMonitorRegistry.getInstance()
            ActivityScenario.launch(TestUiActivity::class.java).use {
                onView(withText(TestUiActivity.LABEL_TEXT)).check(matches(isDisplayed()))
            }
            return BackupDeviceActionResult.success(
                mapOf("verified_text" to TestUiActivity.LABEL_TEXT)
            )
        }
    }

    private companion object {
        /** Length of the longest result that the runner sends in one Binder transaction. */
        const val MAX_RESULT_CHARS_PER_TRANSACTION = 64 * 1024

        /** Length to which the runner cuts an error message or a stack trace. */
        const val MAX_TEXT_CHARS = 50 * 1024

        /** A device path for an arguments file that is never read from the device. */
        const val ARGS_FILE = "/data/local/tmp/backup_args_test.json"

        /** The token of the run under test, in the form that the host gives it. */
        const val RUN_TOKEN = "0f8fad5b-d9cb-469f-a165-70867728950e"

        val COUNTING_ACTION: String = CountingAction::class.java.name
    }
}
