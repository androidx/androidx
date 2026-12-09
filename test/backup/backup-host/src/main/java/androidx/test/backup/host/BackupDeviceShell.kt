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

import com.android.adblib.AdbSession
import com.android.adblib.DeviceSelector
import com.android.adblib.RemoteFileMode
import com.android.adblib.ShellCommandOutput
import com.android.adblib.ShellCommandOutputElement
import com.android.adblib.deviceProperties
import com.android.adblib.shellAsLines
import com.android.adblib.shellAsText
import java.io.IOException
import java.nio.file.Path
import java.time.Duration
import java.util.Locale
import java.util.UUID
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.time.Duration as KotlinDuration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs shell commands and file transfers on one device over ADB.
 *
 * Every shell command of this library goes through this class. Each method builds one device
 * command, quotes the values it interpolates, runs it, and interprets its output, so callers never
 * assemble shell strings themselves.
 *
 * @property serialNumber the serial number of the device
 * @param taskRemovalSettleTime how long after a data clear that removes a task of the app the
 *   device can still kill the processes of the app
 * @param taskRemovalTimeout how long after such a data clear to wait for the task to go, at most
 * @param defaultCommandTimeout default time limit for a shell command or file transfer
 * @param installTimeout time limit for pushing and installing an APK
 * @param timeSource measures elapsed time for the boot, user-unlock, and task-removal waits
 */
internal class BackupDeviceShell(
    private val adbSession: AdbSession,
    val serialNumber: String,
    private val taskRemovalSettleTime: KotlinDuration = TASK_REMOVAL_SETTLE_TIME,
    private val taskRemovalTimeout: KotlinDuration = TASK_REMOVAL_TIMEOUT,
    private val defaultCommandTimeout: KotlinDuration = DEFAULT_COMMAND_TIMEOUT,
    private val installTimeout: KotlinDuration = INSTALL_TIMEOUT,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {

    private val device = DeviceSelector.fromSerialNumber(serialNumber)

    private val logger = Logger.getLogger(BackupDeviceShell::class.java.name)

    /**
     * Runs [command] through the device shell within [timeout] and returns its output.
     *
     * @throws IOException if the command does not finish within [timeout]
     */
    suspend fun exec(
        command: String,
        timeout: KotlinDuration = defaultCommandTimeout,
    ): ShellCommandOutput {
        logCommand(command)
        return withTimeoutOrNull(timeout) {
            @Suppress("AdbDeviceServicesCommand")
            adbSession.deviceServices.shellAsText(device, command)
        } ?: throw IOException(commandTimeoutMessage(command, timeout))
    }

    /**
     * Runs [command] through the device shell within [timeout], closing the shell stream and
     * returning as soon as stdout prints a line that fully matches [lastLine] (which signals `adbd`
     * to terminate the remote process). The output holds stdout up to and including that line and
     * stderr up to then, with exit code 0.
     *
     * If no line matches, returns the whole output when the command exits, as the other `exec`
     * does.
     *
     * @throws IOException if the command does not finish within [timeout]
     */
    suspend fun exec(
        command: String,
        lastLine: Regex,
        timeout: KotlinDuration = defaultCommandTimeout,
    ): ShellCommandOutput {
        logCommand(command)
        val stdout = mutableListOf<String>()
        val stderr = mutableListOf<String>()
        var exitCode = 0
        withTimeoutOrNull(timeout) {
            @Suppress("AdbDeviceServicesCommand")
            adbSession.deviceServices
                .shellAsLines(device, command)
                // Ending the collection closes the shell stream, on which the device signals the
                // command to end.
                .takeWhile { output ->
                    when (output) {
                        is ShellCommandOutputElement.StdoutLine -> {
                            stdout += output.contents
                            !lastLine.matches(output.contents)
                        }
                        is ShellCommandOutputElement.StderrLine -> {
                            stderr += output.contents
                            true
                        }
                        is ShellCommandOutputElement.ExitCode -> {
                            exitCode = output.exitCode
                            true
                        }
                    }
                }
                .collect()
        } ?: throw IOException(commandTimeoutMessage(command, timeout))
        // The last line of each stream is the text after its last line break, even when empty.
        return ShellCommandOutput(stdout.joinToString("\n"), stderr.joinToString("\n"), exitCode)
    }

    private fun logCommand(command: String) {
        if (logger.isLoggable(Level.FINE)) {
            logger.fine("adb -s $serialNumber shell $command")
        }
    }

    private fun commandTimeoutMessage(command: String, timeout: KotlinDuration): String {
        val summary =
            if (command.length <= MAX_TIMEOUT_COMMAND_CHARS) command
            else command.take(MAX_TIMEOUT_COMMAND_CHARS) + "..."
        return "Command '$summary' on $serialNumber timed out after $timeout"
    }

    /**
     * Copies [devicePath] from the device to [hostPath] within [timeout].
     *
     * @throws IOException if the transfer does not finish within [timeout]
     */
    suspend fun pullFile(
        devicePath: String,
        hostPath: Path,
        timeout: KotlinDuration = defaultCommandTimeout,
    ) {
        withTimeoutOrNull(timeout) {
            adbSession.channelFactory.createFile(hostPath).use { output ->
                adbSession.deviceServices.sync(device).use { sync ->
                    sync.recv(devicePath, output, null)
                }
            }
        } ?: throw IOException(commandTimeoutMessage("pull $devicePath", timeout))
    }

    /**
     * Copies [hostPath] to [devicePath] on the device within [timeout], which gets the permission
     * bits [mode]: by default readable by every user, as the package manager needs for an APK.
     *
     * @throws IOException if the transfer does not finish within [timeout]
     */
    suspend fun pushFile(
        hostPath: Path,
        devicePath: String,
        mode: RemoteFileMode = PUSHED_FILE_MODE,
        timeout: KotlinDuration = defaultCommandTimeout,
    ) {
        withTimeoutOrNull(timeout) {
            adbSession.channelFactory.openFile(hostPath).use { input ->
                adbSession.deviceServices.sync(device).use { sync ->
                    sync.send(input, devicePath, mode, null, null)
                }
            }
        } ?: throw IOException(commandTimeoutMessage("push $devicePath", timeout))
    }

    /** Deletes [devicePath] on the device, if it exists. */
    suspend fun removeFile(devicePath: String) {
        exec("rm -f -- ${quote(devicePath)}")
    }

    /**
     * Writes [line] and a line break to [devicePath] on the device, in place of what the file
     * holds. Only the shell user can read a file that this creates.
     *
     * @throws IOException if the file can't be written
     */
    suspend fun writeLine(devicePath: String, line: String) {
        val quotedPath = quote(devicePath)
        val output =
            exec("umask 077; rm -f -- $quotedPath && printf '%s\\n' ${quote(line)} > $quotedPath")
        if (output.exitCode != 0) {
            throw commandFailure(
                "Failed to write $devicePath (exit code ${output.exitCode})",
                output.stderr,
                output.stdout,
            )
        }
    }

    /**
     * Runs the instrumentation [component] with string [args], waits for it to finish within
     * [timeout], and returns what it printed.
     *
     * @throws IOException if the instrumentation command does not finish within [timeout]
     */
    suspend fun instrument(
        component: String,
        args: Map<String, String>,
        timeout: KotlinDuration = defaultCommandTimeout,
    ): String = exec(instrumentCommand(component, args), timeout).stdout

    /**
     * Starts an activity and waits for it to launch.
     *
     * Targets [component] when it is not null, and otherwise lets the system resolve the intent
     * within [packageName].
     *
     * @throws IOException if the activity does not start
     */
    suspend fun startActivity(
        action: String,
        category: String?,
        component: String?,
        packageName: String,
        stringExtras: Map<String, String>,
    ) {
        val command = buildString {
            append("am start -W -a ").append(quoteIfNeeded(action))
            if (category != null) append(" -c ").append(quoteIfNeeded(category))
            if (component != null) {
                append(" -n ").append(quote(component))
            } else {
                append(" -p ").append(quoteIfNeeded(packageName))
            }
            for ((key, value) in stringExtras) {
                append(" --es ").append(quoteIfNeeded(key)).append(' ').append(quote(value))
            }
        }
        logger.info("Launching app via am start: $command")
        val output = exec(command)
        // With -W, `am start` reports an activity that it did not start, such as one that does
        // not exist, as an "Error" line on stdout, and still exits with 0. Outcomes that leave the
        // activity running, such as bringing its task to the front, are "Warning" lines.
        val started =
            output.exitCode == 0 &&
                output.stdout.lineSequence().none { it.trim().startsWith("Error") }
        if (!started) {
            throw commandFailure(
                "Failed to start ${component ?: packageName} (exit code ${output.exitCode})",
                output.stderr,
                output.stdout,
            )
        }
    }

    /**
     * Returns the launcher activity of [packageName] as `package/class`, or null if it has none.
     */
    suspend fun resolveLauncherActivity(packageName: String): String? {
        val output =
            exec(
                    "cmd package resolve-activity --brief -c $CATEGORY_LAUNCHER " +
                        quoteIfNeeded(packageName)
                )
                .stdout
        // Matches `package/class`, skipping other fields such as `priority=`. Allows `$` for
        // nested activity classes.
        val component = Regex("""\b${Regex.escape(packageName)}/[a-zA-Z0-9._${'$'}]+\b""")
        return component.find(output)?.value
    }

    /**
     * Returns the instrumentations installed for [targetPackage], as `package/class` components
     * with a fully qualified class.
     */
    suspend fun listInstrumentations(targetPackage: String): List<String> =
        exec("pm list instrumentation ${quoteIfNeeded(targetPackage)}")
            .stdout
            .lineSequence()
            .mapNotNull { INSTRUMENTATION_LINE.matchEntire(it.trim())?.destructured }
            .filter { (_, _, target) -> target == targetPackage }
            // pm abbreviates a class inside the instrumentation's package as ".<name>".
            .map { (pkg, cls, _) -> if (cls.startsWith(".")) "$pkg/$pkg$cls" else "$pkg/$cls" }
            .toList()

    /**
     * Returns the installed packages whose name contains [filter], as the sorted lines
     * `package:<path of the base APK>=<package>` that `pm list packages -f` prints for them.
     *
     * The package manager installs each package at a new path, so the lines change whenever one of
     * the packages is installed again.
     */
    suspend fun listPackagePaths(filter: String): List<String> =
        exec("pm list packages -f ${quoteIfNeeded(filter)}")
            .stdout
            .lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("package:") }
            .sorted()
            .toList()

    /** Returns the version code of the installed package [packageName], or null if it isn't. */
    suspend fun packageVersionCode(packageName: String): Long? {
        // pm lists every package whose name contains the filter, as `package:<name>
        // versionCode:<code>`.
        val prefix = "package:$packageName versionCode:"
        return exec("pm list packages --show-versioncode ${quoteIfNeeded(packageName)}")
            .stdout
            .lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith(prefix) }
            ?.removePrefix(prefix)
            ?.toLongOrNull()
    }

    /** Returns whether [packageName] is installed on the device. */
    suspend fun isPackageInstalled(packageName: String): Boolean =
        exec("pm path ${quoteIfNeeded(packageName)}").stdout.isNotBlank()

    /** Returns cached read-only (`ro.*`) system properties of the device. */
    suspend fun readonlyProperties(): Map<String, String> =
        withTimeoutOrNull(defaultCommandTimeout) {
            adbSession.deviceServices.deviceProperties(device).allReadonly()
        } ?: throw IOException(commandTimeoutMessage("getprop", defaultCommandTimeout))

    /** Returns the value of the system property [name], or null if it isn't set. */
    suspend fun getProperty(
        name: String,
        timeout: KotlinDuration = defaultCommandTimeout,
    ): String? = exec("getprop ${quoteIfNeeded(name)}", timeout).stdout.trim().ifEmpty { null }

    /**
     * Waits until `sys.boot_completed` reports `"1"`, up to [timeout].
     *
     * @throws IOException if the device does not finish booting within [timeout]
     */
    suspend fun waitForBootCompleted(
        timeout: KotlinDuration = BOOT_COMPLETED_TIMEOUT,
        pollInterval: KotlinDuration = BOOT_POLL_INTERVAL,
    ) {
        val start = timeSource.markNow()
        while (true) {
            val remainingBefore = timeout - start.elapsedNow()
            if (remainingBefore <= KotlinDuration.ZERO) {
                throw bootCompletedTimeout(timeout)
            }
            val callTimeout = minOf(defaultCommandTimeout, remainingBefore)
            val bootCompleted =
                try {
                    getProperty(PROP_BOOT_COMPLETED, callTimeout)
                } catch (e: IOException) {
                    val timedOutByCommand =
                        e.message ==
                            commandTimeoutMessage("getprop $PROP_BOOT_COMPLETED", callTimeout)
                    if (
                        timedOutByCommand &&
                            (callTimeout == remainingBefore ||
                                timeout - start.elapsedNow() <= KotlinDuration.ZERO)
                    ) {
                        throw bootCompletedTimeout(timeout, e)
                    }
                    throw e
                }
            if (bootCompleted == "1") return
            val remaining = timeout - start.elapsedNow()
            if (remaining <= KotlinDuration.ZERO) {
                throw bootCompletedTimeout(timeout)
            }
            delay(minOf(pollInterval, remaining))
        }
    }

    private fun bootCompletedTimeout(
        timeout: KotlinDuration,
        cause: Throwable? = null,
    ): IOException =
        IOException(
            "Device $serialNumber did not finish booting (sys.boot_completed != 1) within $timeout",
            cause,
        )

    /**
     * Takes [packageName] out of the stopped state (`FLAG_STOPPED`), if it is in it.
     *
     * Freshly installed, cleared or force-stopped packages are stopped, and `BackupManagerService`
     * skips stopped packages. `pm unstop` takes a package out of the state on the Android versions
     * that have it. On the others, a broadcast with `--include-stopped-packages` wakes packages
     * that have receivers or services without touching the UI. Some of those versions only unstop
     * activity-based apps on an explicit activity start, so the launcher activity, if any, is also
     * started and then sent to the background once it has had time to initialize.
     */
    suspend fun unstopPackage(packageName: String) {
        if (isPackageStopped(packageName) == false) return
        val pkg = quoteIfNeeded(packageName)
        val unstopped =
            exec("pm unstop $pkg").stdout.lineSequence().any {
                it.trim() == "Package $packageName new stopped state: false"
            }
        if (unstopped) return

        exec("am broadcast -a $ACTION_MAIN -p $pkg --include-stopped-packages")

        val launcher = resolveLauncherActivity(packageName)
        if (launcher == null) {
            logger.warning(
                "No launcher activity found for package $packageName; relied on broadcast wake-up."
            )
            return
        }
        exec("am start -W -n ${quote(launcher)}")
        delay(ACTIVITY_SETTLE_DELAY_MS)
        pressHome()
    }

    /**
     * Returns whether [packageName] is in the stopped state for user 0, or null if the package
     * manager does not report the state in the form that is expected of it.
     */
    private suspend fun isPackageStopped(packageName: String): Boolean? {
        // The package manager dumps the installed package first under `Packages:`, with the state
        // for each user on a line of its own:
        //
        //   Packages:
        //     Package [com.example.app] (9a8b7c6):
        //       appId=10190
        //       ...
        //       User 0: ceDataInode=131450 installed=true ... stopped=false notLaunched=false ...
        //
        // Every line of the entry is empty or indented deeper than its first one. Later sections,
        // such as the one of a system package that an update replaced, have `User 0:` lines of
        // their own.
        val entry =
            exec("dumpsys package ${quoteIfNeeded(packageName)}")
                .stdout
                .lines()
                .dropWhile { it != "Packages:" }
                .drop(1)
        if (entry.firstOrNull()?.startsWith("  Package [$packageName] (") != true) return null
        return entry
            .drop(1)
            .takeWhile { it.isEmpty() || it.startsWith("    ") }
            .firstNotNullOfOrNull { USER_0_STATE_LINE.matchEntire(it) }
            ?.groupValues
            ?.get(1)
            ?.toBooleanStrict()
    }

    /**
     * Returns the runtime permissions currently granted to [packageName] for user 0, excluding
     * one-time grants.
     */
    suspend fun grantedRuntimePermissions(packageName: String): List<String> {
        val entry =
            exec("dumpsys package ${quoteIfNeeded(packageName)}")
                .stdout
                .lines()
                .dropWhile { it != "Packages:" }
                .drop(1)
        if (entry.firstOrNull()?.startsWith("  Package [$packageName] (") != true)
            return emptyList()
        return entry
            .drop(1)
            .takeWhile { it.isEmpty() || it.startsWith("    ") }
            .dropWhile { !it.startsWith("    User 0:") }
            .drop(1)
            .takeWhile { it.isEmpty() || it.startsWith("      ") }
            .dropWhile { it != "      runtime permissions:" }
            .drop(1)
            .takeWhile { it.startsWith("        ") }
            .filter { it.contains("granted=true") && !it.contains("ONE_TIME") }
            .map { it.trim().substringBefore(':').trim() }
            .filter { it.isNotEmpty() && !it.any(Char::isWhitespace) }
            .distinct()
    }

    /**
     * Grants each runtime permission in [permissions] to [packageName] on a best-effort basis.
     *
     * Non-grantable permissions are logged and skipped so isolation never fails a test because of a
     * permission that `pm grant` cannot restore.
     */
    suspend fun grantRuntimePermissions(packageName: String, permissions: List<String>) {
        if (permissions.isEmpty()) return
        val pkg = quoteIfNeeded(packageName)
        for (permission in permissions) {
            try {
                val output = exec("pm grant $pkg ${quoteIfNeeded(permission)}")
                if (output.exitCode != 0 || output.stderr.isNotBlank()) {
                    logger.warning(
                        commandFailureMessage(
                            "Failed to grant permission $permission to $packageName " +
                                "(exit code ${output.exitCode})",
                            output.stderr,
                            output.stdout,
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warning(
                    "Failed to grant permission $permission to $packageName: ${e.message}"
                )
            }
        }
    }

    /** Force-stops [packageName]. */
    suspend fun forceStop(packageName: String) {
        logger.info("Force-stopping $packageName...")
        exec("am force-stop ${quoteIfNeeded(packageName)}")
    }

    /**
     * Returns the backup transports reported by `bmgr list transports` and whichever transport is
     * marked selected.
     */
    suspend fun listBackupTransports(): BackupTransportList {
        var selected: String? = null
        val available = mutableListOf<String>()
        for (rawLine in exec("bmgr list transports").stdout.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            val isSelected = trimmed.startsWith("*")
            val name = if (isSelected) trimmed.removePrefix("*").trim() else trimmed
            if (name.isNotEmpty() && !name.any(Char::isWhitespace)) {
                available += name
                if (isSelected && selected == null) selected = name
            }
        }
        return BackupTransportList(selected, available)
    }

    /** The transports returned by `bmgr list transports`, and whichever one is selected. */
    data class BackupTransportList(val selected: String?, val available: List<String>)

    /** The value of an Android secure setting: either explicitly set or absent (`null`). */
    sealed interface SecureSettingState {
        data object Unset : SecureSettingState

        data class Value(val value: String) : SecureSettingState
    }

    /**
     * Snapshot of the device backup settings that Google Play services testing flows mutate.
     *
     * Any field that could not be read from the device is null and left untouched on restore.
     */
    data class TestingFlowSettings(
        val bmgrEnabled: Boolean?,
        val selectedTransport: String?,
        val enableTestingFlows: SecureSettingState?,
        val testingFlowsType: SecureSettingState?,
    )

    /** Reads the device backup settings mutated by Google Play services testing flows. */
    suspend fun readTestingFlowSettings(): TestingFlowSettings =
        TestingFlowSettings(
            bmgrEnabled = readBestEffort("bmgr enabled") { readBmgrEnabled() },
            selectedTransport =
                readBestEffort("bmgr list transports") { listBackupTransports().selected },
            enableTestingFlows =
                readBestEffort(SETTING_ENABLE_TESTING_FLOWS) {
                    readSecureSetting(SETTING_ENABLE_TESTING_FLOWS)
                },
            testingFlowsType =
                readBestEffort(SETTING_TESTING_FLOWS_TYPE) {
                    readSecureSetting(SETTING_TESTING_FLOWS_TYPE)
                },
        )

    /**
     * Restores the device backup settings captured in [settings] on a best-effort basis.
     *
     * Each step runs independently so a failure in one command does not skip restoring the rest.
     */
    suspend fun restoreTestingFlowSettings(settings: TestingFlowSettings) {
        // Restore transport and testing-flow flags before disabling bmgr, mirroring teardown order.
        settings.selectedTransport?.let { transport ->
            runBestEffort("restore backup transport $transport") {
                exec("bmgr transport ${quote(transport)}")
            }
        }
        restoreSecureSetting(SETTING_ENABLE_TESTING_FLOWS, settings.enableTestingFlows)
        restoreSecureSetting(SETTING_TESTING_FLOWS_TYPE, settings.testingFlowsType)
        settings.bmgrEnabled?.let { enabled ->
            runBestEffort("restore bmgr enabled=$enabled") { exec("bmgr enable $enabled") }
        }
    }

    private suspend fun readBmgrEnabled(): Boolean? =
        when (exec("bmgr enabled").stdout.trim()) {
            "Backup Manager currently enabled" -> true
            "Backup Manager currently disabled" -> false
            else -> null
        }

    private suspend fun readSecureSetting(key: String): SecureSettingState? {
        val output = exec("settings get secure ${quoteIfNeeded(key)}")
        if (output.exitCode != 0) return null
        val value = output.stdout.trim()
        return when {
            value.isEmpty() -> null
            value == "null" -> SecureSettingState.Unset
            else -> SecureSettingState.Value(value)
        }
    }

    private suspend fun restoreSecureSetting(key: String, state: SecureSettingState?) {
        when (state) {
            null -> return
            SecureSettingState.Unset ->
                runBestEffort("delete secure setting $key") {
                    exec("settings delete secure ${quoteIfNeeded(key)}")
                }
            is SecureSettingState.Value ->
                runBestEffort("restore secure setting $key") {
                    exec("settings put secure ${quoteIfNeeded(key)} ${quoteIfNeeded(state.value)}")
                }
        }
    }

    private suspend inline fun <T> readBestEffort(label: String, block: () -> T?): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning("Failed to read $label on $serialNumber: ${e.message}")
            null
        }

    private suspend inline fun runBestEffort(label: String, block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning("Failed to $label on $serialNumber: ${e.message}")
        }
    }

    /**
     * Returns the state of the backup manager for user 0, or null if the backup manager does not
     * report it in the form that is expected of it.
     */
    suspend fun backupManagerState(): BackupManagerState? {
        // The backup manager dumps user 0 first, with the lines below. For every other user, the
        // first line and the line above the transports start with `User <id>:`. The transports end
        // at the next line that is not indented, and the selected one is marked:
        //
        //   Backup Manager is enabled / setup complete / not pending init
        //   ...
        //   Available transports:
        //       com.google.android.gms/.backup.BackupTransportService
        //          destination: Need to set the backup account
        //     * com.android.localtransport/.LocalTransport
        //          destination: Backing up to debug-only private cache
        //   Transport clients created: 2
        val lines = exec("dumpsys backup").stdout.lines()
        val enabled =
            BACKUP_ENABLED_LINE.matchEntire(lines.first())?.groupValues?.get(1) ?: return null
        val selectedTransport =
            lines
                .dropWhile { it != "Available transports:" }
                .drop(1)
                .takeWhile { it.startsWith(" ") }
                .firstNotNullOfOrNull { SELECTED_TRANSPORT_LINE.matchEntire(it) }
                ?.groupValues
                ?.get(1) ?: return null
        return BackupManagerState(enabled == "enabled", selectedTransport)
    }

    /**
     * Whether backup is enabled for user 0, and the name of the backup transport that is selected
     * for it.
     */
    data class BackupManagerState(val isEnabled: Boolean, val selectedTransport: String)

    /**
     * Returns the foreground user ID reported by `am get-current-user`, or null if it cannot be
     * read.
     */
    suspend fun currentUser(): Int? {
        val output = exec("am get-current-user")
        if (output.exitCode != 0) return null
        return output.stdout.trim().toIntOrNull()?.takeIf { it >= 0 }
    }

    /**
     * Returns the lifecycle state reported by `am get-started-user-state` for [userId] (for example
     * [USER_STATE_RUNNING_UNLOCKED] or [USER_STATE_RUNNING_LOCKED]), or null if the user is not
     * started or the output cannot be read.
     */
    suspend fun userState(
        userId: Int = 0,
        timeout: KotlinDuration = defaultCommandTimeout,
    ): String? {
        require(userId >= 0) { "userId must be non-negative: $userId" }
        val output = exec("am get-started-user-state $userId", timeout)
        if (output.exitCode != 0) return null
        return output.stdout
            .lineSequence()
            .map { it.trim() }
            .firstNotNullOfOrNull { line ->
                USER_STATE_TOKEN.matchEntire(line)?.value
                    ?: USER_STATE_SUFFIX.find(line)?.groupValues?.get(1)
            }
    }

    /**
     * Polls `am get-started-user-state` for [userId] while it reports a transient locked state in
     * [LOCKED_USER_STATES], up to [timeout].
     *
     * Returns immediately once the user reports [USER_STATE_RUNNING_UNLOCKED], `null`, or any
     * non-locked state. If [timeout] elapses while the user remains locked, returns the last
     * observed locked state.
     */
    suspend fun waitForUserUnlocked(
        userId: Int = 0,
        timeout: KotlinDuration = USER_UNLOCK_TIMEOUT,
        pollInterval: KotlinDuration = BOOT_POLL_INTERVAL,
    ): String? {
        require(userId >= 0) { "userId must be non-negative: $userId" }
        val start = timeSource.markNow()
        var lastState: String? = null
        while (true) {
            val remainingBefore = timeout - start.elapsedNow()
            if (remainingBefore <= KotlinDuration.ZERO) {
                return lastState
            }
            val callTimeout = minOf(defaultCommandTimeout, remainingBefore)
            val state =
                try {
                    userState(userId, callTimeout)
                } catch (e: IOException) {
                    val timedOutByCommand =
                        e.message ==
                            commandTimeoutMessage("am get-started-user-state $userId", callTimeout)
                    if (
                        lastState != null &&
                            timedOutByCommand &&
                            (callTimeout == remainingBefore ||
                                timeout - start.elapsedNow() <= KotlinDuration.ZERO)
                    ) {
                        return lastState
                    }
                    throw e
                }
            if (state == null || state !in LOCKED_USER_STATES) {
                return state
            }
            lastState = state
            val remaining = timeout - start.elapsedNow()
            if (remaining <= KotlinDuration.ZERO) {
                return lastState
            }
            delay(minOf(pollInterval, remaining))
        }
    }

    /**
     * Returns whether the keyguard is currently showing according to `dumpsys window`, or null if
     * the state cannot be read.
     */
    suspend fun isKeyguardShowing(): Boolean? {
        val output = exec("dumpsys window")
        if (output.exitCode != 0) return null
        IS_KEYGUARD_SHOWING_PATTERN.find(output.stdout)
            ?.groupValues
            ?.get(1)
            ?.toBooleanStrictOrNull()
            ?.let {
                return it
            }
        val lines = output.stdout.lines()
        val headerIndex = lines.indexOfFirst { it.trim() == "KeyguardServiceDelegate" }
        if (headerIndex < 0) return null
        val headerIndent = leadingWhitespaceLength(lines[headerIndex])
        return lines
            .drop(headerIndex + 1)
            .takeWhile { it.isBlank() || leadingWhitespaceLength(it) > headerIndent }
            .firstNotNullOfOrNull {
                KEYGUARD_SHOWING_LINE.matchEntire(it.trim())?.groupValues?.get(1)
            }
            ?.toBooleanStrictOrNull()
    }

    /**
     * Returns whether user 0 has at least one Google (`com.google`) account registered, or null if
     * the account state cannot be read.
     *
     * Uses `dumpsys account --checkin`, which prints only account types and counts without account
     * names or email addresses.
     */
    suspend fun hasGoogleAccount(): Boolean? {
        val output = exec("dumpsys account --checkin")
        if (output.exitCode != 0) return null
        val lines = output.stdout.lines()
        val user0Index = lines.indexOfFirst { it.trim().startsWith("User UserInfo{0:") }
        if (user0Index < 0) return null
        val user0Lines =
            lines.drop(user0Index + 1).takeWhile { !it.trimStart().startsWith("User UserInfo{") }
        return user0Lines.any { line ->
            val trimmed = line.trim()
            val checkinCount =
                GOOGLE_ACCOUNT_CHECKIN_LINE.matchEntire(trimmed)?.groupValues?.get(1)?.toIntOrNull()
            (checkinCount != null && checkinCount > 0) ||
                (trimmed.startsWith("Account {") && trimmed.endsWith("type=com.google}"))
        }
    }

    /**
     * Returns whether user 0 has a secure screen lock (PIN, pattern, or password) configured
     * according to `dumpsys lock_settings`, or null if the state cannot be read.
     */
    suspend fun hasSecureScreenLock(): Boolean? {
        val output = exec("dumpsys lock_settings")
        if (output.exitCode != 0) return null
        val lines = output.stdout.lines()
        val userStateIndex = lines.indexOfFirst { it.trim() == "User State:" }
        if (userStateIndex < 0) return null
        val userStateIndent = leadingWhitespaceLength(lines[userStateIndex])
        val userStateLines =
            lines.drop(userStateIndex + 1).takeWhile {
                it.isBlank() || leadingWhitespaceLength(it) > userStateIndent
            }
        val user0Index = userStateLines.indexOfFirst { it.trim() == "User 0" }
        if (user0Index < 0) return null
        val user0Indent = leadingWhitespaceLength(userStateLines[user0Index])
        val credentialType =
            userStateLines
                .drop(user0Index + 1)
                .takeWhile { it.isBlank() || leadingWhitespaceLength(it) > user0Indent }
                .firstNotNullOfOrNull {
                    CREDENTIAL_TYPE_LINE.matchEntire(it.trim())?.groupValues?.get(1)
                } ?: return null
        return when (credentialType.uppercase(Locale.ROOT)) {
            "NONE" -> false
            in SECURE_CREDENTIAL_TYPES -> true
            else -> null
        }
    }

    /**
     * Clears the data of [packageName]. Stops the app before clearing so background workers and
     * services cannot race with `pm clear`. If the app had a task before being stopped and cleared,
     * returns only once the device is done with removing it, so that it no longer kills processes
     * of the app on account of it.
     *
     * @throws IOException if the package manager does not report success
     */
    suspend fun clearPackageData(packageName: String) {
        // Clearing the data of an app removes its tasks. When an activity of such a task was on
        // the screen, Android 14 and later put off killing the processes of the app until that
        // activity is destroyed, or for one second at most. They then kill the processes that the
        // app has by then, such as the one of a device action that was started in the meantime.
        //
        // Nothing on the device tells that this kill is still to come: the task leaves the recent
        // tasks at once, the old process is gone when `pm clear` returns, and the task can leave
        // the task list well before the second is over. Inspect the task list BEFORE force-stopping
        // or clearing so that an `am force-stop` tearing down an activity cannot hide a task that
        // still triggers the deferred process-group kill. Without a task there is nothing to wait
        // for.
        val hadTask = hasTask(packageName)
        // Stop running services and scheduled background work (such as WorkManager workers) before
        // wiping app data so they cannot restart and race with `pm clear`.
        forceStop(packageName)
        val start = timeSource.markNow()
        val output = exec("pm clear ${quoteIfNeeded(packageName)}")
        // `pm clear` prints "Success" on stdout when the data was removed. Otherwise it prints
        // "Failed", or the exception that stopped it, on stderr with a non-zero exit code.
        // Continuing after a failed clear would restore onto the seeded data and let verification
        // pass without a restore having taken place.
        if (!output.reportsSuccess()) {
            throw commandFailure(
                "Failed to clear app data for $packageName (exit code ${output.exitCode})",
                output.stderr,
                output.stdout,
            )
        }
        if (!hadTask) return
        logger.info("Waiting for the device to remove the task of $packageName...")
        delay(taskRemovalSettleTime - start.elapsedNow())
        while (hasTask(packageName)) {
            if (start.elapsedNow() >= taskRemovalTimeout) {
                logger.warning(
                    "$packageName still has a task $taskRemovalTimeout after its data was cleared."
                )
                return
            }
            delay(TASK_POLL_INTERVAL)
        }
    }

    /** Returns whether the task list of the device has a task that [packageName] started. */
    private suspend fun hasTask(packageName: String): Boolean =
        // `am stack list` prints each task on a line of its own, with the activity or the package
        // that started it:
        //
        //   RootTask id=42 bounds=[0,0][1080,2400] displayId=0 userId=0
        //    configuration={1.0 310mcc260mnc [en_US] ...}
        //     taskId=42: com.example.app/com.example.app.MainActivity bounds=[0,0][1080,2400] ...
        exec("am stack list").stdout.lineSequence().any { line ->
            val startedBy = TASK_LINE.matchEntire(line.trim())?.groupValues?.get(1)
            startedBy == packageName || startedBy?.startsWith("$packageName/") == true
        }

    /**
     * Installs [apkFile] with the package manager [options].
     *
     * @throws IOException if the package manager does not report success
     */
    suspend fun installPackage(apkFile: Path, options: List<String>) {
        // A path of its own, so that concurrent installs on the device cannot overwrite or delete
        // each other's staged APK.
        val stagedApk = "$STAGING_DIR/backup_test_${UUID.randomUUID()}.apk"
        withCleanup(cleanup = { removeFile(stagedApk) }) {
            logger.info("Pushing APK: ${apkFile.toAbsolutePath()} to device staging area...")
            pushFile(apkFile, stagedApk, timeout = installTimeout)

            logger.info("Installing staged APK via pm install...")
            val flags = options.joinToString(" ") { quoteIfNeeded(it) }
            val output = exec("pm install $flags ${quote(stagedApk)}", timeout = installTimeout)
            // `pm install` prints "Success" on stdout. It reports a rejected package as
            // "Failure [<reason>]" on stdout, and an error such as an unreadable APK on stderr with
            // a non-zero exit code.
            if (!output.reportsSuccess()) {
                throw commandFailure(
                    "Failed to install $apkFile (exit code ${output.exitCode})",
                    output.stderr,
                    output.stdout,
                )
            }
        }
    }

    /**
     * Uninstalls [packageName], if it is installed.
     *
     * @throws IOException if the package manager does not report success
     */
    suspend fun uninstallPackage(packageName: String) {
        if (!isPackageInstalled(packageName)) return
        val pkg = quoteIfNeeded(packageName)
        logger.info("Uninstalling $packageName via pm uninstall...")
        val output = exec("pm uninstall $pkg")
        if (!output.reportsSuccess()) {
            throw commandFailure(
                "Failed to uninstall $packageName (exit code ${output.exitCode})",
                output.stderr,
                output.stdout,
            )
        }
    }

    /** Turns the screen on and dismisses the keyguard. */
    suspend fun wakeAndDismissKeyguard() {
        exec("input keyevent KEYCODE_WAKEUP")
        exec("wm dismiss-keyguard")
    }

    /** Sends the home key event, moving any foreground activity to the background. */
    suspend fun pressHome() {
        exec("input keyevent KEYCODE_HOME")
    }

    /**
     * Returns the logcat entries logged within the last [duration], as measured by the device
     * clock.
     *
     * @throws IOException if the device clock cannot be read or logcat fails
     */
    suspend fun dumpLogcat(duration: Duration): String {
        val now = timeSinceEpoch()
        return dumpLogcatSince(now - duration.coerceIn(Duration.ZERO, now))
    }

    /**
     * Returns the logcat entries logged since [start], a time since the epoch on the device clock.
     *
     * @throws IOException if logcat fails
     */
    suspend fun dumpLogcatSince(start: Duration): String {
        // logcat takes no relative window, only a start time, here as `<epoch seconds>.<millis>`.
        val startArg = String.format(Locale.ROOT, "%d.%03d", start.seconds, start.nano / 1_000_000)
        val output = exec("logcat -d -t $startArg")
        if (output.exitCode != 0) {
            // stdout is left out of the message, since it can hold entries read before the failure.
            throw commandFailure("logcat failed (exit code ${output.exitCode})", output.stderr)
        }
        return output.stdout
    }

    /**
     * Returns the time since the epoch on the device clock, to the second.
     *
     * @throws IOException unless `date` prints the number of seconds since the epoch
     */
    suspend fun timeSinceEpoch(): Duration {
        val output = exec("date +%s")
        val seconds =
            output.stdout.trim().toLongOrNull()?.takeIf { it >= 0 }
                ?: throw commandFailure(
                    "Failed to read the device clock (exit code ${output.exitCode})",
                    output.stderr,
                    output.stdout,
                )
        return Duration.ofSeconds(seconds)
    }

    /** Clears the logcat buffer. */
    suspend fun clearLogcat() {
        exec("logcat -c")
    }

    companion object {
        const val ACTION_MAIN = "android.intent.action.MAIN"
        const val CATEGORY_LAUNCHER = "android.intent.category.LAUNCHER"

        const val USER_STATE_BOOTING = "BOOTING"
        const val USER_STATE_RUNNING_LOCKED = "RUNNING_LOCKED"
        const val USER_STATE_RUNNING_UNLOCKING = "RUNNING_UNLOCKING"
        const val USER_STATE_RUNNING_UNLOCKED = "RUNNING_UNLOCKED"

        val LOCKED_USER_STATES =
            setOf(USER_STATE_BOOTING, USER_STATE_RUNNING_LOCKED, USER_STATE_RUNNING_UNLOCKING)

        /** Where APKs are pushed before they are installed, which the package manager can read. */
        private const val STAGING_DIR = "/data/local/tmp"
        private const val ACTIVITY_SETTLE_DELAY_MS = 500L

        /** Default time limit for a shell command or file transfer. */
        internal val DEFAULT_COMMAND_TIMEOUT = 2.minutes

        /** Time limit for pushing and installing an APK. */
        internal val INSTALL_TIMEOUT = 5.minutes

        /** Maximum characters of a shell command included in a timeout error message. */
        private const val MAX_TIMEOUT_COMMAND_CHARS = 200

        /** Default time limit to wait for `sys.boot_completed` to report `"1"`. */
        private val BOOT_COMPLETED_TIMEOUT = 60.seconds

        /** Default time limit to wait for user 0 to leave a locked state after boot. */
        internal val USER_UNLOCK_TIMEOUT = 20.seconds

        /** Interval between polls while waiting for a device to finish boot or user unlock. */
        internal val BOOT_POLL_INTERVAL = 500.milliseconds

        private const val PROP_BOOT_COMPLETED = "sys.boot_completed"
        private const val SETTING_ENABLE_TESTING_FLOWS = "backup_enable_testing_flows"
        private const val SETTING_TESTING_FLOWS_TYPE = "backup_testing_flows_type"

        /**
         * How long after a data clear that removes a task the device can still kill the processes
         * of the app: the one second that Android gives the last activity of the task to be
         * destroyed, and half a second more for a device that is busy.
         */
        private val TASK_REMOVAL_SETTLE_TIME = 1500.milliseconds

        /** How long after a data clear to wait for the task that it removes to go, at most. */
        private val TASK_REMOVAL_TIMEOUT = 3.seconds

        /** How long to wait before looking again for a task that is still listed. */
        private val TASK_POLL_INTERVAL = 100.milliseconds

        /**
         * A task line of `am stack list`, without its indentation: `taskId=<id>:`, then the
         * activity that started the task as `<package>/<class>`, or only its package.
         */
        private val TASK_LINE = Regex("""taskId=\d+: (\S+)(?: .*)?""")

        /** `rwxrwxrwx`, so the package manager can read the staged file. */
        private val PUSHED_FILE_MODE = RemoteFileMode.fromModeBits(511)

        /** `rw-------`, for a file that only the shell user, which pushes it, reads. */
        val SHELL_ONLY_FILE_MODE: RemoteFileMode = RemoteFileMode.fromModeBits(384)

        /**
         * Returns the `am instrument` command that runs the instrumentation [component] with string
         * [args] and waits for it to finish.
         */
        fun instrumentCommand(component: String, args: Map<String, String>): String = buildString {
            append("am instrument -w")
            for ((key, value) in args) {
                append(" -e ").append(quoteIfNeeded(key)).append(' ').append(quote(value))
            }
            append(' ').append(quoteIfNeeded(component))
        }

        /**
         * A line of `pm list instrumentation`, which reads `instrumentation:<package>/<class>
         * (target=<package>)`. A class in the instrumentation's own package can be shortened to
         * `.<name>`.
         */
        private val INSTRUMENTATION_LINE =
            Regex("""instrumentation:([^/\s]+)/(\S+) \(target=([^)\s]+)\)""")

        /**
         * The line of a package entry of `dumpsys package` with the state of the package for user
         * 0: `User 0:`, then fields such as `stopped=true`, each after one space.
         */
        private val USER_0_STATE_LINE =
            Regex("""    User 0: (?:\S+ )*stopped=(true|false)(?: \S+)*""")

        /** The first line of `dumpsys backup`, which tells whether backup is enabled for user 0. */
        private val BACKUP_ENABLED_LINE =
            Regex(
                "Backup Manager is (enabled|disabled) / (?:not )?setup complete / " +
                    "(?:not )?pending init"
            )

        /** The line of the selected transport among the transports of `dumpsys backup`. */
        private val SELECTED_TRANSPORT_LINE = Regex("""  \* (\S+)""")

        /** Valid user lifecycle states printed by `am get-started-user-state`. */
        private val USER_STATE_TOKEN =
            Regex("BOOTING|RUNNING_LOCKED|RUNNING_UNLOCKING|RUNNING_UNLOCKED|STOPPING|SHUTDOWN")

        private val USER_STATE_SUFFIX = Regex(""":\s*(${USER_STATE_TOKEN.pattern})$""")

        /** Keyguard visibility field printed by `DisplayPolicy` in `dumpsys window`. */
        private val IS_KEYGUARD_SHOWING_PATTERN = Regex("""\bisKeyguardShowing=(true|false)\b""")

        /** Keyguard visibility field printed inside `KeyguardServiceDelegate`. */
        private val KEYGUARD_SHOWING_LINE = Regex("""showing=(true|false)""")

        /** Google account count line printed by `dumpsys account --checkin`. */
        private val GOOGLE_ACCOUNT_CHECKIN_LINE = Regex("""com\.google,(\d+)""")

        /** Credential type line printed for a user in `dumpsys lock_settings`. */
        private val CREDENTIAL_TYPE_LINE = Regex("""CredentialType:\s*(\S+)""")

        private val SECURE_CREDENTIAL_TYPES = setOf("PIN", "PATTERN", "PASSWORD", "PASSWORD_OR_PIN")

        private fun leadingWhitespaceLength(line: String): Int =
            line.indexOfFirst { !it.isWhitespace() }.let { if (it < 0) line.length else it }

        /**
         * Returns whether a package manager command succeeded: it exited with 0 and printed a
         * `Success` line.
         */
        private fun ShellCommandOutput.reportsSuccess(): Boolean =
            exitCode == 0 &&
                stdout.lineSequence().any { it.trim().equals("Success", ignoreCase = true) }

        /**
         * Quotes [arg] as a single POSIX shell word, so the shell passes it through unchanged:
         * without expanding `$`, backticks or backslashes, and without splitting it on spaces.
         */
        fun quote(arg: String): String = "'" + arg.replace("'", "'\\''") + "'"

        /**
         * Returns [token] unchanged when every character is shell-safe, and [quote]s it otherwise.
         *
         * Keeps commands readable for the common case of package names, keys and flags. An empty
         * token is always quoted, so it still counts as an argument.
         */
        fun quoteIfNeeded(token: String): String =
            if (token.isNotEmpty() && token.all { it.isLetterOrDigit() || it in SHELL_SAFE }) {
                token
            } else {
                quote(token)
            }

        /** Characters, besides letters and digits, that the shell never interprets in a word. */
        private const val SHELL_SAFE = "._/:=@%+,-"
    }
}

/**
 * Returns [message], followed by [output]: what a failed command printed, so that the failure
 * explains itself. Blank and repeated entries of [output] are left out.
 */
internal fun commandFailureMessage(message: String, vararg output: String): String {
    val details = output.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" ")
    return if (details.isEmpty()) message else "$message: $details"
}

/** Returns an [IOException] with the [commandFailureMessage] of [message] and [output]. */
internal fun commandFailure(message: String, vararg output: String): IOException =
    IOException(commandFailureMessage(message, *output))

/** Upper bound for a [withCleanup] cleanup, which cannot be cancelled. */
internal val DEFAULT_CLEANUP_TIMEOUT = 10.seconds

/**
 * Runs [block], then [cleanup], even when [block] fails or its coroutine is cancelled.
 *
 * [cleanup] cannot be cancelled, so it is bounded by [cleanupTimeout] instead: an unresponsive
 * device must not keep a cancelled or timed-out caller waiting. A cleanup that does not finish in
 * time fails with an [IOException].
 *
 * When both fail, the failure of [block] is thrown with that of [cleanup] suppressed, so a cleanup
 * that fails for the same underlying reason, such as a disconnected device, never hides the root
 * cause.
 */
internal suspend fun <T> withCleanup(
    cleanup: suspend () -> Unit,
    cleanupTimeout: KotlinDuration = DEFAULT_CLEANUP_TIMEOUT,
    block: suspend () -> T,
): T {
    val result =
        try {
            block()
        } catch (e: Throwable) {
            try {
                runCleanup(cleanup, cleanupTimeout)
            } catch (cleanupFailure: Throwable) {
                e.addSuppressed(cleanupFailure)
            }
            throw e
        }
    runCleanup(cleanup, cleanupTimeout)
    return result
}

private suspend fun runCleanup(cleanup: suspend () -> Unit, timeout: KotlinDuration) {
    withContext(NonCancellable) {
        withTimeoutOrNull(timeout) { cleanup() }
            ?: throw IOException("Cleanup did not finish within $timeout")
    }
}
