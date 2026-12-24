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
import java.util.Base64

/**
 * Runs the device commands that collect the code coverage of the app [applicationId].
 *
 * The coverage agent and its data are in the `code_cache` directory of the app, which Android
 * leaves out of backups. Only the app can access that directory, so the commands go through
 * `run-as`, which works for debuggable apps only.
 *
 * A trip to the device takes longer than most commands, so each function does all it can in one.
 */
internal class BackupCoverageShell(
    private val shell: BackupDeviceShell,
    val applicationId: String,
) {
    val serialNumber: String
        get() = shell.serialNumber

    private val pkg = BackupDeviceShell.quoteIfNeeded(applicationId)

    /**
     * The device directory from which the agent is copied to the app. It exists for as long as the
     * agent is set up, so it also tells a later test run that an earlier one didn't clean up.
     */
    private val stagingDir =
        BackupDeviceShell.quoteIfNeeded("/data/local/tmp/backup_coverage_$applicationId")

    /**
     * The app that [setUp] prepared.
     *
     * @property dataDir the data directory of the app
     * @property abi the ABI of the process of the app, and so of the agent
     */
    class App(val dataDir: String, val abi: String)

    /** The coverage data of a process: which code there is, and which of it the process ran. */
    class Dump(val hits: ByteArray, val metadata: ByteArray)

    /**
     * What [collect] found.
     *
     * @property pid the running process of the app that has the agent, or null if there is none
     * @property hasAgent whether the agent was in the data directory of the app
     * @property dumps the data that the app has saved
     */
    class State(val pid: Int?, val hasAgent: Boolean, val dumps: List<Dump>)

    /** Tells that the app isn't debuggable. The Android Gradle Plugin looks for this message. */
    class NotDebuggableException(override val message: String) : IOException(message)

    /**
     * Makes the device start the app with the agent until the device restarts, as long as [collect]
     * copies the agent to the app. This only applies to the process that is named after the
     * application ID.
     *
     * Also deletes what an earlier test run left in the app. Returns null if the app isn't
     * installed.
     *
     * @throws NotDebuggableException if the app isn't debuggable
     */
    suspend fun setUp(config: BackupCoverageConfig): App? {
        val testPkg = BackupDeviceShell.quoteIfNeeded(config.testPackageId)
        val classPrefix = BackupDeviceShell.quoteIfNeeded(config.classPrefix)
        val output =
            shell.exec(
                $$"""
                umask 022
                data=$($${runAs("rm -rf code_cache/cov_* code_cache/coverage_*; pwd")}) || exit
                rm -rf $$stagingDir && mkdir $$stagingDir && cd $$stagingDir || exit
                set -- $(dumpsys package $$pkg | grep primaryCpuAbi=)
                abi=${1#*=}
                case $abi in
                    # An app without native code runs with the first ABI of the device.
                    null) abi=$(getprop ro.product.cpu.abi) ;;
                    # An x86 device runs an app for ARM in a process of its own ABI, and only
                    # translates the native code of the app. Other devices lack these properties.
                    arm64-v8a) abi=$(getprop ro.dalvik.vm.isa.arm64 $abi) ;;
                    armeabi-v7a) abi=$(getprop ro.dalvik.vm.isa.arm $abi) ;;
                esac
                agent=lib/$abi/coverage_agent.so
                for apk in $(pm path $$testPkg); do
                    unzip -p ${apk#package:} $agent > coverage_agent.so
                    [ -s coverage_agent.so ] && break
                done
                if [ ! -s coverage_agent.so ]; then
                    echo "$$testPkg has no $agent. Check the abiFilters of the build." >&2
                    exit 1
                fi
                options=$$pkg,$$classPrefix,$data/code_cache,dump_on_kill
                am set-agent-app $$pkg "$data/code_cache/coverage_agent.so=$options" || exit
                echo $data $abi
                """
                    .trimIndent()
            )
        if (!output.isAppInstalled()) return null
        val (dataDir, abi) =
            output.checkSuccess("set up the coverage agent").stdout.trim().split(' ')
        if (config.classList != null) {
            shell.pushFile(config.classList, "$stagingDir/coverage_classes.txt")
        }
        return App(dataDir, abi)
    }

    /**
     * Returns the data that the app has saved, which this deletes from the device, and what else
     * there is of the app. If [installAgent] is true, also copies the agent to the app if it isn't
     * there. Returns null if the app isn't installed.
     */
    suspend fun collect(installAgent: Boolean): State? {
        // Looks for the process first, so that nothing is missing from a process that is gone. The
        // agent writes the ID of its process to cov_pid, which another app can have after that.
        // The dumps come last, so that no other command can fail once they are gone from the
        // device.
        val output =
            shell.exec(
                runAs(
                    $$"""
                    set -e
                    [ -d code_cache ] || mkdir code_cache
                    cd code_cache
                    if [ -f cov_pid ] && read pid < cov_pid && [ -O /proc/$pid ]; then
                        echo pid $pid
                    fi
                    if [ -f coverage_agent.so ]; then
                        echo agent
                    elif $$installAgent; then
                        cp $$stagingDir/coverage_* .
                    fi
                    """
                        .trimIndent() + "\n" + MOVE_DUMPS
                )
            )
        if (!output.isAppInstalled()) return null
        val lines = output.checkSuccess("collect the coverage data").stdout.lines()
        return State(
            // The app can write anything to the file, which must not become part of a command of
            // the shell user.
            pid = lines.firstOrNull { it.startsWith("pid ") }?.removePrefix("pid ")?.toIntOrNull(),
            hasAgent = "agent" in lines,
            dumps = dumpsIn(lines),
        )
    }

    /**
     * Makes the agent in the process [pid] of [app] save its data, which the process does on its
     * main thread, and returns and deletes the data. If the process ends first, returns what it has
     * saved until then.
     *
     * @throws IOException if the process doesn't respond within about three seconds
     */
    suspend fun dump(pid: Int, app: App): List<Dump> {
        val agent = BackupDeviceShell.quote("${app.dataDir}/code_cache/coverage_agent.so=dump")
        // Android suspends a process that has been in the background for a while.
        val output =
            shell.exec(
                "am unfreeze $pkg; am attach-agent $pid $agent; " +
                    runAs(
                        $$"""
                        set -e
                        cd code_cache
                        tries=0
                        until set -- cov_*[0-9]; [ -d $1 ] || [ ! -d /proc/$$pid ]; do
                            if [ $tries = 100 ]; then
                                echo "The app didn't respond." >&2
                                exit 1
                            fi
                            sleep 0.02
                            tries=$((tries + 1))
                        done
                        """
                            .trimIndent() + "\n" + MOVE_DUMPS
                    )
            )
        return dumpsIn(output.checkSuccess("save the coverage data").stdout.lines())
    }

    /**
     * Returns which code of [app] can be covered, as the data of a process that ran none of it.
     * This doesn't start the app.
     */
    suspend fun scanClasses(app: App, config: BackupCoverageConfig): List<Dump> {
        val testPkg = BackupDeviceShell.quoteIfNeeded(config.testPackageId)
        val classPrefix = BackupDeviceShell.quoteIfNeeded(config.classPrefix)
        val appProcess = if ("64" in app.abi) "app_process64" else "app_process32"
        val output =
            shell.exec(
                $$"""
                set -e
                apks() { pm path $1 | sed s/package://; }
                cd $$stagingDir
                mkdir cov_0
                export CLASSPATH=$(apks $$testPkg | paste -s -d : -)
                $$appProcess / com.android.tools.coverage.ClassScanner \
                    $PWD $$classPrefix $PWD/cov_0 $(apks $$pkg)
                """
                    .trimIndent() + "\n" + MOVE_DUMPS
            )
        return dumpsIn(output.checkSuccess("scan the classes of the app").stdout.lines())
    }

    /**
     * Undoes what [setUp] and [collect] did to the device and the app, in this test run or in an
     * earlier one. Other registrations with `am set-agent-app` are left alone.
     */
    suspend fun removeAgent() {
        shell
            .exec(
                "if [ -d $stagingDir ]; then am set-agent-app $pkg && { " +
                    runAs("rm -rf code_cache/cov_* code_cache/coverage_*") +
                    "; rm -rf $stagingDir; }; fi"
            )
            .checkSuccess("remove the coverage agent")
    }

    private fun runAs(command: String) = "run-as $pkg sh -c ${BackupDeviceShell.quote(command)}"

    /** Returns whether `run-as` found the app, and throws if it isn't debuggable. */
    private fun ShellCommandOutput.isAppInstalled(): Boolean {
        if (exitCode != 0 && "not debuggable" in stderr) {
            throw NotDebuggableException(
                "Cannot collect code coverage because tested package '$applicationId' is not " +
                    "debuggable."
            )
        }
        return exitCode == 0 || "unknown package" !in stderr
    }

    private fun ShellCommandOutput.checkSuccess(action: String): ShellCommandOutput {
        if (exitCode == 0) return this
        // The output can have dumps, which are too large for a message.
        throw commandFailure("Failed to $action (exit code $exitCode)", stderr)
    }

    /** Returns the data that [MOVE_DUMPS] printed. */
    private fun dumpsIn(lines: List<String>): List<Dump> =
        lines
            .filter { it.startsWith("dump ") }
            .map { line ->
                val files = line.removePrefix("dump ").split(',').map(Base64.getDecoder()::decode)
                Dump(hits = files[0], metadata = files[1])
            }

    private companion object {
        /**
         * Prints each dump in the working directory as a line of its own, and then deletes all of
         * them. The agent writes a dump to a directory whose name only ends in a number once the
         * dump is complete.
         */
        val MOVE_DUMPS =
            $$"""
            set -- cov_*[0-9]
            if [ -d $1 ]; then
                for dump; do
                    echo -n "dump "
                    base64 -w 0 $dump/coverage_hits.pb
                    echo -n ,
                    base64 -w 0 $dump/coverage_metadata.pb
                    echo
                done
                rm -r $*
            fi
            """
                .trimIndent()
    }
}
