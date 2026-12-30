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
import android.os.Debug
import android.os.ParcelFileDescriptor
import android.os.PersistableBundle
import android.os.RemoteException
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import java.io.IOException
import java.io.PrintWriter
import java.io.StringWriter
import org.json.JSONObject

/**
 * Executes on-device backup actions dispatched by host orchestrators.
 *
 * Stays dormant until the host orchestrator asks for an action, runs the requested
 * [BackupDeviceAction], and returns its result. Actions can get this instrumentation from
 * [InstrumentationRegistry].
 */
/*
 * NOTE: The host wakes this runner up via `am instrument`, and the action class is loaded and
 * instantiated dynamically by name.
 *
 * Arguments too large for the `am instrument` command line arrive in a file that the host pushed to
 * the device, which the runner reads as the shell user. A result too large for one Binder
 * transaction goes back in parts, each sent as an instrumentation status, which `am instrument`
 * prints before the final result.
 *
 * The device can start the runner after the host has stopped waiting for it, in a process of the
 * app that was started for something else. The host therefore gives each run a token, and keeps
 * that token in a device file for as long as it waits for the run. The runner executes the action
 * only if it can read its own token from that file as the shell user.
 *
 * NOTE: This class MUST remain public. Custom `Instrumentation` subclasses must be public because
 * the Android operating system platform's system server (`system_server` via
 * `ActivityManagerService`) dynamically loads and instantiates the instrumentation class via
 * reflection from outside the package/module boundary. Making it internal or private will result in
 * a runtime security/instantiation exception on startup.
 */
public class BackupRestoreTestRunner : Instrumentation() {

    private var arguments: Bundle? = null

    internal val lifecycleMonitor: BackupActivityLifecycleMonitor = BackupActivityLifecycleMonitor()

    /** Invokes `super.callActivityOn*`; replaceable in tests to verify dispatch order. */
    internal var dispatchLifecycleSuper: (name: String, call: () -> Unit) -> Unit = { _, call ->
        call()
    }

    /** Saves the code coverage of the process; replaceable in tests to verify when it runs. */
    internal var saveCoverage: () -> Unit = { saveCoverageData() }

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        this.arguments = arguments
        InstrumentationRegistry.registerInstance(this, arguments ?: Bundle())
        ActivityLifecycleMonitorRegistry.registerInstance(lifecycleMonitor)
        start()
    }

    override fun callActivityOnCreate(activity: Activity?, icicle: Bundle?) {
        activity?.let { lifecycleMonitor.signalLifecycleChange(Stage.PRE_ON_CREATE, it) }
        dispatchLifecycleSuper("callActivityOnCreate(Bundle)") {
            super.callActivityOnCreate(activity, icicle)
        }
        activity?.let { lifecycleMonitor.signalLifecycleChange(Stage.CREATED, it) }
    }

    override fun callActivityOnCreate(
        activity: Activity?,
        icicle: Bundle?,
        persistentState: PersistableBundle?,
    ) {
        activity?.let { lifecycleMonitor.signalLifecycleChange(Stage.PRE_ON_CREATE, it) }
        dispatchLifecycleSuper("callActivityOnCreate(Bundle,PersistableBundle)") {
            super.callActivityOnCreate(activity, icicle, persistentState)
        }
        activity?.let { lifecycleMonitor.signalLifecycleChange(Stage.CREATED, it) }
    }

    override fun callActivityOnStart(activity: Activity?) {
        dispatchLifecycleSuper("callActivityOnStart") { super.callActivityOnStart(activity) }
        activity?.let { lifecycleMonitor.signalLifecycleChange(Stage.STARTED, it) }
    }

    override fun callActivityOnResume(activity: Activity?) {
        dispatchLifecycleSuper("callActivityOnResume") { super.callActivityOnResume(activity) }
        activity?.let { lifecycleMonitor.signalLifecycleChange(Stage.RESUMED, it) }
    }

    override fun callActivityOnPause(activity: Activity?) {
        dispatchLifecycleSuper("callActivityOnPause") { super.callActivityOnPause(activity) }
        activity?.let { lifecycleMonitor.signalLifecycleChange(Stage.PAUSED, it) }
    }

    override fun callActivityOnStop(activity: Activity?) {
        dispatchLifecycleSuper("callActivityOnStop") { super.callActivityOnStop(activity) }
        activity?.let { lifecycleMonitor.signalLifecycleChange(Stage.STOPPED, it) }
    }

    override fun callActivityOnRestart(activity: Activity?) {
        dispatchLifecycleSuper("callActivityOnRestart") { super.callActivityOnRestart(activity) }
        activity?.let { lifecycleMonitor.signalLifecycleChange(Stage.RESTARTED, it) }
    }

    override fun callActivityOnDestroy(activity: Activity?) {
        dispatchLifecycleSuper("callActivityOnDestroy") { super.callActivityOnDestroy(activity) }
        activity?.let { lifecycleMonitor.signalLifecycleChange(Stage.DESTROYED, it) }
    }

    override fun onStart() {
        super.onStart()
        // Wait for the main thread to become idle so Application.onCreate and any immediate
        // startup work posted by it finish before dispatching the action.
        waitForIdleSync()
        var shellFailure: RuntimeException? = null
        val results =
            runAction(
                arguments,
                context,
                targetContext,
                readFile = { path ->
                    try {
                        readFileAsShell(this, path)
                    } catch (e: RuntimeException) {
                        shellFailure = e
                        throw e
                    }
                },
                sendStatus = ::sendStatus,
            )
        saveCoverage()
        endRun(
            results,
            shellFailure,
            finish = { finish(Activity.RESULT_OK, results) },
            sendStatus = ::sendStatus,
        )
    }

    internal companion object {
        private const val TAG = "BackupRestoreTestRunner"

        /** The argument naming the fully-qualified class of the action to run. */
        private const val KEY_ACTION_CLASS = "actionClass"

        /** The argument that, when "true", makes the runner wait for a debugger to attach. */
        private const val KEY_DEBUG = "debug"

        /**
         * The argument naming the device file that holds the arguments of the action, as a JSON
         * object of strings. Without it, the action gets the other instrumentation arguments.
         */
        private const val KEY_ARGS_FILE = "argsFile"

        /**
         * The argument with the token of this run, which the host also keeps in the run token file
         * of the app while it waits for the run. Without it, as from an older host, the action runs
         * unconditionally.
         */
        private const val KEY_RUN_TOKEN = "runToken"

        /** An argument that older hosts send, which the runner ignores. */
        private const val KEY_REDIRECT_DIR = "redirect_dir"

        /** The arguments that the runner reads itself, which are not passed to the action. */
        private val RUNNER_KEYS =
            setOf(KEY_ACTION_CLASS, KEY_DEBUG, KEY_ARGS_FILE, KEY_RUN_TOKEN, KEY_REDIRECT_DIR)

        /** The result bundle key enclosing the JSON-serialized execution outcome. */
        private const val KEY_RESULT_JSON = "resultJson"

        /** The status key of one part of a result that is sent in parts. */
        private const val KEY_RESULT_PART = "resultPart"

        /** The result bundle key with the number of parts of a result that was sent in parts. */
        private const val KEY_RESULT_PARTS = "resultParts"

        /** The result bundle key with the length of a result that was sent in parts. */
        private const val KEY_RESULT_LENGTH = "resultLength"

        /** The code of the statuses that carry the parts of a result. */
        private const val RESULT_PART_STATUS_CODE = 1

        /** The code of the status that carries the result of a run that can't finish. */
        private const val UNFINISHED_RESULT_STATUS_CODE = 2

        /**
         * The maximum length, in characters, of a result in one Binder transaction. A Bundle holds
         * each character in two bytes, so this keeps a transaction far below the 1 MB Binder limit.
         */
        private const val MAX_RESULT_CHARS_PER_TRANSACTION = 64 * 1024

        /** The maximum length of an error message or a stack trace in a result (50 KB). */
        internal const val MAX_TEXT_LENGTH_CHARS = 50 * 1024

        /**
         * Returns the content of the device file at [path], read as the shell user through the
         * `UiAutomation` of [instrumentation]. The shell user can read the files that the host
         * pushes to the device, which the app can't.
         *
         * @throws IOException if the file can't be read
         */
        internal fun readFileAsShell(instrumentation: Instrumentation, path: String): String {
            // The command is split on whitespace and runs without a shell, so a path must have no
            // whitespace to be one argument, and must be absolute not to be taken for an option.
            if (!path.startsWith("/") || path.any { it.isWhitespace() }) {
                throw IOException("Not an absolute path without whitespace: '$path'")
            }
            val automation =
                instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_USE_ACCESSIBILITY)
                    ?: throw IOException("Can't connect to UiAutomation to read $path")
            val content =
                ParcelFileDescriptor.AutoCloseInputStream(
                        automation.executeShellCommand("cat $path")
                    )
                    .use { it.readBytes().toString(Charsets.UTF_8) }
            // cat prints why it fails on stderr, which this doesn't read, and nothing on stdout.
            if (content.isEmpty()) throw IOException("$path is empty or can't be read")
            return content
        }

        /**
         * Runs the action that the instrumentation [arguments] name, and returns the result bundle
         * that reports its outcome.
         *
         * @param testContext context of the test APK, whose class loader loads the action
         * @param targetContext context of the app under test, which the action runs in
         * @param readFile returns the content of a device file that the host pushed
         * @param sendStatus sends an instrumentation status to the host, which receives it before
         *   the call returns
         */
        internal fun runAction(
            arguments: Bundle?,
            testContext: Context,
            targetContext: Context,
            readFile: (path: String) -> String,
            sendStatus: (resultCode: Int, results: Bundle) -> Unit,
        ): Bundle =
            resultBundle(outcomeOf(arguments, testContext, targetContext, readFile), sendStatus)

        /** Runs the action that [arguments] name, and returns its outcome as a JSON object. */
        private fun outcomeOf(
            arguments: Bundle?,
            testContext: Context,
            targetContext: Context,
            readFile: (path: String) -> String,
        ): String {
            if (arguments == null) {
                return outcome(
                    isSuccess = false,
                    errorMessage = "No instrumentation arguments received.",
                )
            }
            val actionClassName =
                arguments.getString(KEY_ACTION_CLASS)
                    ?: return outcome(
                        isSuccess = false,
                        errorMessage = "No actionClass parameter specified.",
                    )

            val runToken = arguments.getString(KEY_RUN_TOKEN)
            if (runToken != null) {
                val obstacle = runObstacle(runToken, targetContext.packageName, readFile)
                if (obstacle != null) {
                    return outcome(
                        isSuccess = false,
                        errorMessage = "Did not run $actionClassName: $obstacle",
                    )
                }
            }

            if (arguments.getString(KEY_DEBUG).toBoolean()) {
                Debug.waitForDebugger()
            }

            val argsFile = arguments.getString(KEY_ARGS_FILE)
            val actionArgs =
                if (argsFile != null) {
                    try {
                        argsOf(JSONObject(readFile(argsFile)))
                    } catch (e: Exception) {
                        return outcome(
                            isSuccess = false,
                            errorMessage =
                                "Failed to read the action arguments from $argsFile: ${e.message}",
                        )
                    }
                } else {
                    buildMap {
                        for (key in arguments.keySet()) {
                            if (key !in RUNNER_KEYS) arguments.getString(key)?.let { put(key, it) }
                        }
                    }
                }

            return try {
                val actionClass =
                    try {
                        testContext.classLoader.loadClass(actionClassName)
                    } catch (e: Throwable) {
                        try {
                            targetContext.classLoader.loadClass(actionClassName)
                        } catch (cnfe: Throwable) {
                            try {
                                Class.forName(actionClassName)
                            } catch (classNotFound: Throwable) {
                                val available =
                                    ActionClassDiscovery.discover(testContext, targetContext)
                                throw ClassNotFoundException(
                                    ActionClassDiscovery.formatMissingActionMessage(
                                        actionClassName,
                                        available,
                                    ),
                                    classNotFound,
                                )
                            }
                        }
                    }
                val actionInstance =
                    actionClass.getDeclaredConstructor().newInstance() as BackupDeviceAction

                val actionResult =
                    actionInstance.execute(targetContext, BackupDeviceActionArgs(actionArgs))

                outcome(
                    isSuccess = actionResult.isSuccess,
                    errorMessage = actionResult.errorMessage,
                    payloadJson = JSONObject(actionResult.payload).toString(),
                )
            } catch (e: Throwable) {
                val stackTrace = StringWriter()
                e.printStackTrace(PrintWriter(stackTrace))
                outcome(
                    isSuccess = false,
                    errorMessage = thrownMessage(e),
                    stackTrace = stackTrace.toString(),
                )
            }
        }

        /**
         * Returns why the run with [runToken] must not execute its action, or null if the host is
         * waiting for it: the run token file of the app [packageName] holds [runToken].
         *
         * A file that can't be read counts as one without the token. The host deletes the file when
         * it stops waiting. The read as the shell user also fails once the host has dropped the `am
         * instrument` call that started the run, and while UiAutomation, through which the
         * instrumentation reaches the shell, does not connect.
         */
        private fun runObstacle(
            runToken: String,
            packageName: String,
            readFile: (path: String) -> String,
        ): String? {
            val path = runTokenFilePath(packageName)
            val awaitedToken =
                try {
                    readFile(path).trim()
                } catch (e: IOException) {
                    return "the host is not waiting for this run (${e.message})."
                } catch (e: Exception) {
                    return "the run token can't be read as the shell user (${e.message ?: e}). " +
                        "Another UiAutomation session on the device, such as the one of a UI " +
                        "test, can be the cause."
                }
            return if (awaitedToken == runToken) {
                null
            } else {
                "the host is waiting for another run ($path does not hold the token of this one)."
            }
        }

        /**
         * Ends a run that has the result bundle [results].
         *
         * A run ends with [finish], which reports the results and stops the app. That is not
         * possible after [shellFailure], with which UiAutomation failed during a read as the shell
         * user: an instrumentation can't finish with a UiAutomation connection that failed. What
         * the run does instead depends on the `am instrument` call that started it:
         * - The call is gone, which a [RemoteException] behind the failure tells. There is nobody
         *   to report to, and the process belongs to whatever started it, such as a launch or a
         *   backup of the app, so the run ends without stopping it.
         * - The call is there, so the host is waiting. The run sends it the results in a status,
         *   and then ends its process by throwing, which the device reports as a crash.
         *
         * @throws IllegalStateException to end the process of a run that can't finish while the
         *   host waits for it
         */
        internal fun endRun(
            results: Bundle,
            shellFailure: RuntimeException?,
            finish: () -> Unit,
            sendStatus: (resultCode: Int, results: Bundle) -> Unit,
        ) {
            when {
                shellFailure == null -> finish()
                // UiAutomation runs in the process of the `am instrument` call, and a call to a
                // process that is gone fails with a RemoteException.
                generateSequence<Throwable>(shellFailure) { it.cause }
                    .any { it is RemoteException } ->
                    Log.w(
                        TAG,
                        "The host has dropped this run. Leaving the process as it is.",
                        shellFailure,
                    )
                else -> {
                    sendStatus(UNFINISHED_RESULT_STATUS_CODE, results)
                    throw IllegalStateException(
                        "Ending the process: the run can't finish, because UiAutomation failed.",
                        shellFailure,
                    )
                }
            }
        }

        /**
         * Returns the device path of the run token file of the app [packageName], where the host
         * keeps the token of the run that it is waiting for.
         */
        internal fun runTokenFilePath(packageName: String): String =
            "/data/local/tmp/backup_run_$packageName.token"

        /** Returns the error message that reports [e], which an action threw. */
        internal fun thrownMessage(e: Throwable): String =
            "Exception executing action: ${e.message ?: e.toString()}"

        /**
         * Returns the action arguments that [json] holds, whose values are all strings.
         *
         * @throws IllegalArgumentException if a value is not a string
         */
        internal fun argsOf(json: JSONObject): Map<String, String> =
            json.keys().asSequence().associateWith { key ->
                json.get(key) as? String
                    ?: throw IllegalArgumentException("The value of '$key' is not a string")
            }

        /**
         * Returns an outcome as the JSON object that the host decodes. The error message and the
         * stack trace are bounded, so that a huge one can't hide the rest of the outcome.
         */
        private fun outcome(
            isSuccess: Boolean,
            errorMessage: String?,
            payloadJson: String? = null,
            stackTrace: String? = null,
        ): String {
            val outcome = mutableMapOf<String, Any?>()
            outcome["isSuccess"] = isSuccess
            outcome["errorMessage"] = errorMessage?.let { truncated(it, MAX_TEXT_LENGTH_CHARS) }
            outcome["stackTrace"] = stackTrace?.let { truncated(it, MAX_TEXT_LENGTH_CHARS) } ?: ""
            if (payloadJson != null) outcome["payloadJson"] = payloadJson
            return JSONObject(outcome).toString()
        }

        /**
         * Returns the result bundle that reports [outcomeJson].
         *
         * An outcome too large for one Binder transaction is sent in parts with [sendStatus] first,
         * and the result bundle then names how many parts there are.
         */
        private fun resultBundle(
            outcomeJson: String,
            sendStatus: (resultCode: Int, results: Bundle) -> Unit,
        ): Bundle {
            if (outcomeJson.length <= MAX_RESULT_CHARS_PER_TRANSACTION) {
                return Bundle().apply { putString(KEY_RESULT_JSON, outcomeJson) }
            }
            var parts = 0
            var start = 0
            while (start < outcomeJson.length) {
                val end =
                    surrogateSafeEnd(
                        outcomeJson,
                        minOf(start + MAX_RESULT_CHARS_PER_TRANSACTION, outcomeJson.length),
                    )
                sendStatus(
                    RESULT_PART_STATUS_CODE,
                    Bundle().apply {
                        putString(KEY_RESULT_PART, outcomeJson.substring(start, end))
                    },
                )
                parts++
                start = end
            }
            return Bundle().apply {
                putString(KEY_RESULT_PARTS, parts.toString())
                putString(KEY_RESULT_LENGTH, outcomeJson.length.toString())
            }
        }
    }
}
