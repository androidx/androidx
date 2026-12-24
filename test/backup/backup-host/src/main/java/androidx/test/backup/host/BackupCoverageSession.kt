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
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean
import java.util.logging.Level
import java.util.logging.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.extension.ExtensionContext.Store.CloseableResource

/**
 * The code coverage of a test run.
 *
 * JUnit closes it at the end of the test run, before the ADB session. This also removes the
 * coverage agent from the devices, as does the end of the test process without that. If the process
 * is killed, the next test run removes the agent.
 *
 * @property scope runs the class scan, in the background of the tests
 */
internal class BackupCoverageSession(val scope: CoroutineScope) : CloseableResource, AutoCloseable {

    private val logger = Logger.getLogger(BackupCoverageSession::class.java.name)

    /** By serial number, since a test suite collects the coverage of a single app. */
    private val collectors = LinkedHashMap<String, BackupCoverageCollector>()

    private val cleanedUpApps = CopyOnWriteArraySet<String>()

    private val reportedMessages = CopyOnWriteArraySet<String>()

    private val isClassScanClaimed = AtomicBoolean()

    /** Removes the coverage agent if the test process ends without closing this. */
    val shutdownHook = Thread {
        runBlocking { allCollectors().forEach { removeAgent(it.device) } }
    }

    /**
     * Returns the collector for the app [applicationId] on the device of [shell], or null if the
     * test suite with [suiteProperties] doesn't collect the code coverage of the app.
     */
    fun collectorFor(
        shell: BackupDeviceShell,
        applicationId: String,
        suiteProperties: Properties,
    ): BackupCoverageCollector? {
        val serialNumber = shell.serialNumber
        val device = BackupCoverageShell(shell, applicationId)
        val config = BackupCoverageConfig.of(suiteProperties, applicationId, serialNumber)
        if (config != null && !config.isAgentSupported) {
            report(
                Level.SEVERE,
                "Can't collect the code coverage of $applicationId, because the coverage agent " +
                    "is too old for backup tests. Update the Android Gradle Plugin, or the agent " +
                    "if the build sets its version.",
            )
            return null
        }
        if (config != null) {
            return synchronized(collectors) {
                if (collectors.isEmpty()) Runtime.getRuntime().addShutdownHook(shutdownHook)
                collectors.getOrPut(serialNumber) { BackupCoverageCollector(device, config, this) }
            }
        }
        // Without code coverage, the agent of a test run that was killed must not slow down the
        // app.
        val isTurnedOff =
            BackupReportKeys.readProperty(
                suiteProperties,
                BackupCoverageConfig.PROP_COVERAGE_TYPE,
            ) == BackupCoverageConfig.TYPE_NONE
        if (isTurnedOff && cleanedUpApps.add("$applicationId on $serialNumber")) {
            runBlocking { removeAgent(device) }
        }
        return null
    }

    /**
     * Returns true for the first caller, which then has to look for the code of the app that can be
     * covered. One device is enough, since all of them have the same app.
     */
    fun claimClassScan(): Boolean = isClassScanClaimed.compareAndSet(false, true)

    /**
     * Logs [message] about the code coverage, once. The Android Gradle Plugin shows it in the build
     * output, and takes a message at [Level.SEVERE] as the reason why coverage data is missing.
     */
    fun report(level: Level, message: String) {
        val line = message.replace(CONTROL_CHARACTERS, " ")
        // The plugin looks for this prefix, since the name of the level depends on the locale.
        if (reportedMessages.add(line)) logger.log(level, "BackupCoverage/${level.name}: $line")
    }

    override fun close() {
        val collectors = allCollectors()
        if (collectors.isEmpty()) return
        runBlocking {
            for (collector in collectors) {
                launch {
                    collector.close()
                    removeAgent(collector.device)
                }
            }
        }
        try {
            Runtime.getRuntime().removeShutdownHook(shutdownHook)
        } catch (_: IllegalStateException) {
            // The hook already runs.
        }
    }

    private fun allCollectors() = synchronized(collectors) { collectors.values.toList() }

    /** Removes the coverage agent from [device], if a test run left it there. */
    private suspend fun removeAgent(device: BackupCoverageShell) {
        try {
            withTimeoutOrNull(DEFAULT_CLEANUP_TIMEOUT) { device.removeAgent() }
                ?: throw IOException("The device didn't respond within $DEFAULT_CLEANUP_TIMEOUT.")
        } catch (e: Exception) {
            report(
                Level.WARNING,
                "Can't remove the coverage agent from ${device.applicationId} on " +
                    "${device.serialNumber}, which the next test run tries again: ${e.message}",
            )
        }
    }

    private companion object {
        val CONTROL_CHARACTERS = Regex("""\p{Cntrl}+""")
    }
}
