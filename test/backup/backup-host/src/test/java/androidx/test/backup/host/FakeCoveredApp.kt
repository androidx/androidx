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
import java.io.File
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger
import org.junit.rules.ExternalResource

/**
 * An installed app on a device whose file system is the host directory [root].
 *
 * Runs the commands of [BackupCoverageShell] for the app [packageName] in a shell on the host, with
 * shell functions in place of the programs that only a device has.
 *
 * @param pushedFiles the content of the files that the host has pushed so far, by device path
 */
internal class FakeCoveredApp(
    private val packageName: String,
    private val root: File,
    private val pushedFiles: Map<String, String> = emptyMap(),
) {

    private val dataDir = root.resolve("data/user/0/$packageName")

    val codeCache = dataDir.resolve("code_cache")

    val stagingDir = root.resolve("data/local/tmp/backup_coverage_$packageName")

    /** The agent that the device starts the app with, or null if there is none. */
    var registeredAgent: String?
        get() = root.resolve("registered_agent").takeIf { it.length() > 0 }?.readText()?.onDevice()
        set(value) = root.resolve("registered_agent").writeText(value.orEmpty())

    val hasAgent: Boolean
        get() = codeCache.resolve(AGENT).exists()

    /** The arguments of the class scanner, after its class path, once it has run. */
    val classScan: String?
        get() = root.resolve("class_scan").takeIf { it.exists() }?.readText()?.onDevice()

    /** What the class scanner prints when it fails, or null if it doesn't. */
    var classScanFailure: String? = null

    var isDebuggable = true

    /** The ABI of the app in `dumpsys package`. */
    var primaryCpuAbi = "arm64-v8a"

    val systemProperties = mutableMapOf("ro.product.cpu.abi" to "x86")

    /**
     * The process of the app, or null if the app isn't running. It has the agent if the agent is
     * there when the process starts.
     */
    var pid: Int? = null
        set(value) {
            field = value
            root.resolve("proc").deleteRecursively()
            if (value == null) return
            root.resolve("proc/$value").mkdirs()
            if (hasAgent) codeCache.resolve("cov_pid").writeText("$value\n")
        }

    /** What the process does when it is asked to save its data. */
    var onDumpRequest: () -> Unit = { addDump() }

    private var dumpCount = 0

    init {
        codeCache.mkdirs()
        root.resolve("data/local/tmp").mkdirs()
        root.resolve("data/app/$packageName/base.apk").writeTextWithParents("")
        // The test APKs, whose files are in a directory.
        val testApks = root.resolve("data/app/$packageName.test")
        testApks.resolve("base.apk/lib/x86/$AGENT").writeTextWithParents("x86 agent")
        testApks.resolve("split.apk/lib/arm64-v8a/$AGENT").writeTextWithParents("arm64 agent")
    }

    /** Saves data as the agent does, in a directory with the suffix [suffix]. */
    fun addDump(hits: String = "hits", metadata: String = "metadata", suffix: String = "") {
        val dump = codeCache.resolve("cov_${pid}_${++dumpCount}$suffix")
        dump.resolve("coverage_hits.pb").writeTextWithParents(hits)
        dump.resolve("coverage_metadata.pb").writeTextWithParents(metadata)
    }

    /** Deletes the data of the app, with all directories in it, which ends its process. */
    fun clearData() {
        pid = null
        codeCache.deleteRecursively()
    }

    fun uninstall() {
        pid = null
        dataDir.deleteRecursively()
    }

    /** Returns the output of [command], or null if it isn't one for code coverage. */
    fun answer(command: String): ShellCommandOutput? {
        if (command == "dumpsys package $packageName") {
            return shellOutput(packageDump(packageName, stopped = false))
        }
        if ("run-as $packageName " !in command && "ClassScanner" !in command) return null
        if ("am attach-agent $pid " in command) onDumpRequest()
        if (stagingDir.exists()) {
            for ((path, content) in pushedFiles) root.resolve(".$path").writeText(content)
        }

        val process =
            ProcessBuilder("bash", "-c", DEVICE_PROGRAMS + command.inRoot())
                .apply {
                    // Bash warns about a locale that the host doesn't have.
                    environment()["LC_ALL"] = "C"
                    environment()["ROOT"] = root.path
                    environment()["DEBUGGABLE"] = isDebuggable.toString()
                    environment()["ABI"] = primaryCpuAbi
                    environment()["PROPERTIES"] =
                        systemProperties.entries.joinToString("\n") { "${it.key}=${it.value}" }
                    environment()["SCAN_FAILURE"] = classScanFailure.orEmpty()
                }
                .start()
        val stdout = process.inputStream.bufferedReader().use { it.readText() }
        val stderr = process.errorStream.bufferedReader().use { it.readText() }
        return shellOutput(stdout.onDevice(), stderr.onDevice(), process.waitFor())
    }

    /** Replaces the device paths in this text with those on the host. */
    private fun String.inRoot() =
        replace(Regex("(?<![\\w/])/(?=(data|proc)/)"), Regex.escapeReplacement("${root.path}/"))

    private fun String.onDevice() = replace(root.path, "")

    private fun File.writeTextWithParents(text: String) {
        parentFile.mkdirs()
        writeText(text)
    }

    private companion object {
        const val AGENT = "coverage_agent.so"

        val DEVICE_PROGRAMS =
            $$"""
            sh() { bash "$@"; }
            run-as() (
                cd $ROOT/data/user/0/$1 2>/dev/null ||
                    { echo "run-as: unknown package: $1" >&2; exit 1; }
                $DEBUGGABLE || { echo "run-as: package not debuggable: $1" >&2; exit 1; }
                shift
                "$@"
            )
            dumpsys() { echo "    primaryCpuAbi=$ABI"; echo "    secondaryCpuAbi=null"; }
            getprop() {
                local value=$(echo "$PROPERTIES" | sed -n "s/^$1=//p")
                echo "${value:-$2}"
            }
            pm() { ls -d $ROOT/data/app/$2/*.apk | sed s/^/package:/; }
            # Doesn't fail if the entry is missing.
            unzip() { cat $2/$3 2>/dev/null; true; }
            am() { if [ $1 = set-agent-app ]; then echo -n "$3" > $ROOT/registered_agent; fi; }
            sleep() { :; }
            base64() { [ -f $3 ] && command base64 < $3 | tr -d '\n'; }
            app_process64() {
                if [ -n "$SCAN_FAILURE" ]; then echo "$SCAN_FAILURE" >&2; return 1; fi
                echo -n "$CLASSPATH $@" > $ROOT/class_scan
                echo -n "no hits" > $5/coverage_hits.pb
                echo -n "all classes" > $5/coverage_metadata.pb
            }
            app_process32() { app_process64 "$@"; echo -n " in 32 bits" >> $ROOT/class_scan; }
            export -f sh sleep base64

            """
                .trimIndent()
    }
}

/** Records the messages about code coverage, as `<level>: <message>`. */
class CoverageMessages : ExternalResource() {
    val messages = mutableListOf<String>()

    private val logger = Logger.getLogger(BackupCoverageSession::class.java.name)
    private val handler =
        object : Handler() {
            override fun publish(record: LogRecord) {
                messages += "${record.level.name}: ${record.message}"
            }

            override fun flush() {}

            override fun close() {}
        }

    override fun before() {
        logger.addHandler(handler)
        logger.useParentHandlers = false
    }

    override fun after() {
        logger.removeHandler(handler)
        logger.useParentHandlers = true
    }
}
