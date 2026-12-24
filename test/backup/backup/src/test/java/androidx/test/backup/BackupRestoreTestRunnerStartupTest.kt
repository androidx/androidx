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
import android.os.Bundle
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowInstrumentation

/** Verifies that [BackupRestoreTestRunner.onStart] waits for the main thread to go idle. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK], shadows = [RecordingShadowInstrumentation::class])
class BackupRestoreTestRunnerStartupTest {

    @After
    fun tearDown() {
        RecordingStartupAction.reset()
    }

    @Test
    fun onStartWaitsForIdleSyncBeforeInstantiatingOrExecutingAction() {
        val runner = BackupRestoreTestRunner()
        val shadow = Shadow.extract<RecordingShadowInstrumentation>(runner)
        RecordingStartupAction.onInit = { shadow.events += "init" }
        RecordingStartupAction.onExecute = { shadow.events += "execute" }

        runner.onCreate(
            Bundle().apply { putString("actionClass", RecordingStartupAction::class.java.name) }
        )
        runner.onStart()

        assertEquals(
            listOf("start", "waitForIdleSync", "init", "execute", "finish:${Activity.RESULT_OK}"),
            shadow.events,
        )
        val resultJson = JSONObject(shadow.finishedResults!!.getString("resultJson")!!)
        assertTrue(resultJson.getBoolean("isSuccess"))
    }

    @Test
    fun onStartWaitsForIdleSyncBeforeReadingRunToken() {
        val runner = BackupRestoreTestRunner()
        val shadow = Shadow.extract<RecordingShadowInstrumentation>(runner)

        runner.onCreate(
            Bundle().apply {
                putString("actionClass", RecordingStartupAction::class.java.name)
                putString("runToken", "token-123")
            }
        )
        runner.onStart()

        assertEquals(
            listOf(
                "start",
                "waitForIdleSync",
                "getUiAutomation",
                "finish:${Activity.RESULT_OK}",
            ),
            shadow.events,
        )
        val resultJson = JSONObject(shadow.finishedResults!!.getString("resultJson")!!)
        assertFalse(resultJson.getBoolean("isSuccess"))
        assertTrue(resultJson.getString("errorMessage").startsWith("Did not run "))
    }

    /** The end of the run ends the process too. */
    @Test
    fun onStartSavesCoverageAfterTheActionAndBeforeTheEndOfTheRun() {
        val runner = BackupRestoreTestRunner()
        val shadow = Shadow.extract<RecordingShadowInstrumentation>(runner)
        RecordingStartupAction.onExecute = { shadow.events += "execute" }
        runner.saveCoverage = { shadow.events += "saveCoverage" }

        runner.onCreate(
            Bundle().apply { putString("actionClass", RecordingStartupAction::class.java.name) }
        )
        runner.onStart()

        assertEquals(
            listOf("execute", "saveCoverage", "finish:${Activity.RESULT_OK}"),
            shadow.events.takeLast(3),
        )
    }
}

/** Action recording construction and execution order for [BackupRestoreTestRunnerStartupTest]. */
class RecordingStartupAction : BackupDeviceAction {
    init {
        onInit()
    }

    override fun execute(context: Context, args: BackupDeviceActionArgs): BackupDeviceActionResult {
        onExecute()
        return BackupDeviceActionResult.success()
    }

    companion object {
        var onInit: () -> Unit = {}
        var onExecute: () -> Unit = {}

        fun reset() {
            onInit = {}
            onExecute = {}
        }
    }
}

/** Records lifecycle calls on [Instrumentation] in startup order tests. */
@Implements(Instrumentation::class)
class RecordingShadowInstrumentation : ShadowInstrumentation() {
    val events: MutableList<String> = mutableListOf()

    var finishedResults: Bundle? = null
        private set

    @Implementation
    protected fun start() {
        events += "start"
    }

    @Implementation
    protected fun waitForIdleSync() {
        events += "waitForIdleSync"
    }

    @Implementation protected fun getContext(): Context = RuntimeEnvironment.getApplication()

    @Implementation protected fun getTargetContext(): Context = RuntimeEnvironment.getApplication()

    @Implementation
    override fun getUiAutomation(flags: Int): UiAutomation? {
        events += "getUiAutomation"
        return null
    }

    @Implementation
    protected fun finish(resultCode: Int, results: Bundle?) {
        finishedResults = results
        events += "finish:$resultCode"
    }
}
