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
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import java.util.logging.Level
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Collects the code coverage of an app on one device.
 *
 * The coverage agent of the Android Gradle Plugin runs in the process of the app, and records which
 * code it runs. It saves the data to files on the device at the end of a device action, when the
 * app ends its own process, which it does after most backups and restores, and on request. The
 * collector moves the data to the host before the next step of the test, where the plugin makes a
 * report of it.
 *
 * No function throws if that fails, since this must not change the result of a test. They report
 * the problem to the [session] instead.
 */
internal class BackupCoverageCollector(
    val device: BackupCoverageShell,
    private val config: BackupCoverageConfig,
    private val session: BackupCoverageSession,
) {
    private val applicationId = device.applicationId
    private val serialNumber = device.serialNumber

    private val hostDir =
        config.coverageDir.resolve(serialNumber.replace(Regex("""[^\w.-]"""), "_"))

    /**
     * Guards the state below, except for the volatile flags. The device commands run one at a time,
     * except for the class scan.
     */
    private val mutex = Mutex()

    /** The app that this test run has set up the agent for, or null until then. */
    private var app: BackupCoverageShell.App? = null

    /** Looks for the code of the app that can be covered, if this is the device for it. */
    private var classScan: Deferred<List<BackupCoverageShell.Dump>>? = null

    private var runCount = 0

    /** Whether a device action has succeeded in the app since the last time that this looked. */
    @Volatile private var hasRunAction = false

    @Volatile private var hasRestored = false

    /**
     * Saves the data that the app has collected, and makes sure that it starts with the agent. Call
     * this before each start of the app.
     */
    suspend fun beforeStart(timeout: Duration = 30.seconds) =
        attempt(timeout) { collect(installAgent = true) }

    /** Saves the data that the app has collected. Call this before its data is deleted. */
    suspend fun save() = attempt { if (app != null) collect(installAgent = false) }

    /**
     * Like [save], before the APK of the app, which the class scan reads, is replaced or removed.
     */
    suspend fun beforeUninstall() {
        save()
        attempt { classScan?.join() }
    }

    /** Tells that a device action has succeeded in the app, which must have data then. */
    fun afterAction() {
        hasRunAction = true
    }

    /** Tells that the app has been restored. */
    fun afterRestore() {
        hasRestored = true
    }

    /** Saves the data that is left at the end of the test run. */
    suspend fun close() {
        save()
        attempt { classScan?.await()?.forEach(::write) }
    }

    /** Implements [beforeStart] and [save]. Does nothing if the app isn't installed. */
    private suspend fun collect(installAgent: Boolean) {
        val app = app ?: setUp() ?: return
        val state = device.collect(installAgent) ?: return
        state.dumps.forEach(::write)
        val lastDumps = if (state.pid == null) emptyList() else device.dump(state.pid, app)
        lastDumps.forEach(::write)
        if (state.dumps.isEmpty() && lastDumps.isEmpty()) reportMissingData(state)
        hasRunAction = false
        hasRestored = false
    }

    /** Reports if the app must have run code since the last time, but there is no data of it. */
    private fun reportMissingData(state: BackupCoverageShell.State) {
        if (hasRunAction) {
            session.report(
                Level.SEVERE,
                "The code that runOnDevice() runs isn't covered on $serialNumber, because " +
                    "$applicationId didn't save the coverage data. Check that " +
                    "${config.testPackageId} uses the same version of " +
                    "androidx.test.backup:backup as of backup-host, and that the application " +
                    "doesn't set android:process in the manifest. The device log has the errors " +
                    "of the coverage agent, with the tag studio.coverage.",
            )
        }
        // Android can delete the data of an app, and the agent with it, before it starts the app
        // for a restore. Without a backup agent of its own, the app runs no code then.
        if (hasRestored && !state.hasAgent && config.hasBackupAgent) {
            session.report(
                Level.WARNING,
                "The code that $applicationId runs in a restore isn't covered on $serialNumber, " +
                    "because Android deleted the data of the app, and the coverage agent with " +
                    "it, at the start of the restore.",
            )
        }
    }

    private suspend fun setUp(): BackupCoverageShell.App? {
        val app = device.setUp(config) ?: return null
        this.app = app
        if (session.claimClassScan()) {
            classScan = session.scope.async { device.scanClasses(app, config) }
        }
        return app
    }

    /** Writes the files of a [dump] to a directory of their own. */
    private fun write(dump: BackupCoverageShell.Dump) {
        val runDir = createRunDir()
        val files = mapOf("coverage_hits.pb" to dump.hits, "coverage_metadata.pb" to dump.metadata)
        // The files get their names once they are complete, since the plugin also reads the
        // directory of a test process that was killed.
        for ((name, content) in files) Files.write(runDir.resolve("$name.tmp"), content)
        for (name in files.keys) Files.move(runDir.resolve("$name.tmp"), runDir.resolve(name))
    }

    private fun createRunDir(): Path {
        Files.createDirectories(hostDir)
        while (true) {
            try {
                val name = "run-%04d".format(Locale.ROOT, ++runCount)
                return Files.createDirectory(hostDir.resolve(name))
            } catch (_: FileAlreadyExistsException) {
                // Another test process uses the same directory.
            }
        }
    }

    /**
     * Runs [block] on the device within [timeout], and reports its failure. Only throws if the
     * coroutine is cancelled.
     */
    private suspend fun attempt(timeout: Duration = 30.seconds, block: suspend () -> Unit) {
        try {
            withTimeoutOrNull(timeout) { mutex.withLock { block() } }
                ?: throw IOException("The device didn't respond within $timeout.")
        } catch (e: BackupCoverageShell.NotDebuggableException) {
            session.report(Level.WARNING, e.message)
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            session.report(
                Level.SEVERE,
                "Can't collect the code coverage of $applicationId on $serialNumber: ${e.message}",
            )
        }
    }
}
