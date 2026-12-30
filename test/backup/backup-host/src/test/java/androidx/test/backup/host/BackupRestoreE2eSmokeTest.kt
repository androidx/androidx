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
import com.android.adblib.connectedDevicesTracker
import com.android.adblib.deviceProperties
import com.android.adblib.isOnline
import com.android.adblib.serialNumber
import com.android.adblib.tools.createStandaloneSession
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Locale
import java.util.Properties
import java.util.zip.ZipFile
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Opt-in end-to-end smoke harness verifying real [BackupTransportMode.LOCAL] and Google Play
 * services (`DEVICE_TO_DEVICE` / `CLOUD_ENCRYPTED` / `CLOUD_UNENCRYPTED`) flows against a connected
 * Android device or emulator.
 *
 * When enabled, each test installs any configured APKs (`appApk` / `testApk`), dismisses the
 * keyguard, and isolates the target application's data while preserving granted permissions and
 * waiting out the API 31-34 post-restore credential window. Optional `testApplicationId` overrides
 * the default `<applicationId>.test` instrumentation package name. When more than one online device
 * is attached, `-Dandroidx.test.backup.device.serial=<serial>` is required so the harness never
 * targets the wrong device.
 *
 * Excluded from default `:test:backup:backup-host:test` runs in `build.gradle` unless
 * `-Dandroidx.test.backup.e2e.enabled=true` is passed (with JUnit 4 assumptions as an extra guard),
 * keeping CI runs strictly pure-JVM with zero skipped tests and zero ADB calls. The Gradle build
 * forwards all `androidx.test.backup.*` system properties to the test JVM.
 *
 * The code coverage flows are skipped unless `testApk` contains the coverage agent. The Android
 * Gradle Plugin adds it for a suite in `testOptions.backupTests` with `codeCoverage = true`, if the
 * Gradle property `android.experimental.androidTest.coverage.useOnDeviceAgent` is `true`. The app
 * needs a launcher activity, whose package the flows cover, and a backup agent of its own, since
 * Android otherwise deletes its data, and the coverage agent with it, at the start of a restore.
 *
 * Example invocation against a running API 31+ emulator with a test app and instrumentation APK:
 * ```
 * ./gradlew :test:backup:backup-host:test --rerun \
 *   --tests androidx.test.backup.host.BackupRestoreE2eSmokeTest \
 *   -Dandroidx.test.backup.e2e.enabled=true \
 *   -Dandroidx.test.backup.e2e.applicationId=com.example.backupapp \
 *   -Dandroidx.test.backup.e2e.testApplicationId=com.example.backupapp.test \
 *   -Dandroidx.test.backup.e2e.appApk=/path/to/app-debug.apk \
 *   -Dandroidx.test.backup.e2e.testApk=/path/to/app-debug-androidTest.apk \
 *   -Dandroidx.test.backup.e2e.gmsMode=DEVICE_TO_DEVICE \
 *   -Dandroidx.test.backup.device.serial=emulator-5554
 * ```
 */
class BackupRestoreE2eSmokeTest {

    @get:Rule val tempFolder = TemporaryFolder()

    @get:Rule val coverageReport = CoverageMessages()

    @Test
    fun localBackupRestoreSmokeFlow() {
        assumeEnabled()
        runLiveSmokeFlow(BackupTransportMode.LOCAL)
    }

    @Test
    fun gmsBackupRestoreSmokeFlow() {
        assumeEnabled()
        runLiveSmokeFlow(readGmsMode())
    }

    @Test
    fun localCodeCoverageSmokeFlow() {
        assumeEnabled()
        runCodeCoverageSmokeFlow(BackupTransportMode.LOCAL)
    }

    @Test
    fun gmsCodeCoverageSmokeFlow() {
        assumeEnabled()
        runCodeCoverageSmokeFlow(readGmsMode())
    }

    private fun runLiveSmokeFlow(mode: BackupTransportMode) = runWithController { _, controller ->
        val modeTag = mode.toString().lowercase(Locale.ROOT)
        val outputDir = tempFolder.newFolder("e2e_$modeTag").toPath()
        val storages =
            listOf(
                smokePreference(modeTag),
                StorageDomain.TextFile(
                    path = "e2e_smoke_$modeTag.txt",
                    content = "backup-smoke-payload-$modeTag",
                ),
            )

        controller.runBackupRestoreFlow(storages, outputDir, mode)
    }

    /**
     * Checks that each step of a backup test saves code coverage, and that no files of the coverage
     * agent are left on the device at the end.
     */
    private fun runCodeCoverageSmokeFlow(mode: BackupTransportMode) {
        val testApk = optionalPath(PROP_TEST_APK)
        assumeTrue(
            "Set -D$PROP_TEST_APK to the test APK of a test suite with code coverage.",
            testApk != null && hasCoverageAgent(testApk),
        )
        val outputDir = tempFolder.newFolder("e2e_coverage").toPath()
        val coverageDir = outputDir.resolve("coverage")

        runWithController { adbSession, controller ->
            val applicationId = controller.applicationId
            val shell = controller.deviceShell
            val properties = coverageProperties(controller, coverageDir)

            val session = BackupCoverageSession(adbSession.scope)
            val runsOfSteps = session.use {
                controller.coverage = session.collectorFor(shell, applicationId, properties)
                runCoveredSteps(controller, mode, outputDir, coverageDir)
                savedRuns(coverageDir)
            }

            // Closing the session also saves the result of the class scan, which runs no code.
            val runsOfClose = savedRuns(coverageDir) - runsOfSteps
            assertEquals(emptyList(), coverageReport.messages)
            assertTrue(
                runsOfClose.any { !it.hasData(HITS_FILE) && it.hasData(METADATA_FILE) },
                "The class scan saved no classes.",
            )
            val leftFiles =
                shell.exec(
                    "ls -d /data/local/tmp/backup_coverage_$applicationId; " +
                        "run-as $applicationId sh -c 'ls -d code_cache/cov*'"
                )
            assertEquals("", leftFiles.stdout)
        }
    }

    /** Runs the steps of a backup test one by one, and checks what each of them saves. */
    private suspend fun runCoveredSteps(
        controller: BackupRestoreControllerImpl,
        mode: BackupTransportMode,
        outputDir: Path,
        coverageDir: Path,
    ) {
        val collector = assertNotNull(controller.coverage)

        suspend fun assertSavesCoverage(name: String, step: suspend () -> Unit) {
            val earlierRuns = savedRuns(coverageDir)
            step()
            collector.save()
            assertEquals(emptyList(), coverageReport.messages)
            val runs = savedRuns(coverageDir) - earlierRuns
            assertTrue(runs.isNotEmpty(), "$name saved no code coverage.")
        }

        assertSavesCoverage("launchApp()") { controller.launchApp() }
        assertTrue(
            savedRuns(coverageDir).any { it.hasData(HITS_FILE) },
            "The launched app ran no covered code.",
        )

        // Each step also saves the data of a process that still runs, so the step before it must
        // leave none. The backup follows a device action, since that ends the process, but unlike
        // stopApp() doesn't make older devices start the app again for the backup.
        controller.stopApp()
        val (action, args) = BackupActionWireProtocol.populateCall(smokePreference("coverage"))
        assertSavesCoverage("runOnDevice()") { controller.runOnDevice(action, args).getOrThrow() }

        lateinit var archive: Path
        assertSavesCoverage("performBackup()") {
            archive = controller.performBackup(mode, outputDir)
        }
        controller.clearAppData()
        assertSavesCoverage("performRestore()") { controller.performRestore(archive) }
    }

    private fun smokePreference(tag: String) =
        StorageDomain.Preference(
            prefName = "e2e_smoke_prefs",
            key = "smoke_key_$tag",
            value = "smoke_value_$tag",
        )

    private fun hasCoverageAgent(testApk: Path): Boolean =
        ZipFile(testApk.toFile()).use { zip ->
            zip.entries().asSequence().any { it.name.endsWith("/coverage_agent.so") }
        }

    /**
     * Returns what the Android Gradle Plugin would tell the library, to cover the package of the
     * launcher activity.
     */
    private suspend fun coverageProperties(
        controller: BackupRestoreControllerImpl,
        coverageDir: Path,
    ): Properties {
        val applicationId = controller.applicationId
        val launcher =
            assertNotNull(
                controller.deviceShell.resolveLauncherActivity(applicationId),
                "$applicationId has no launcher activity, whose package the flow covers.",
            )
        val activity = launcher.substringAfter('/')
        val activityClass = if (activity.startsWith('.')) applicationId + activity else activity
        val classPrefix = activityClass.substringBeforeLast('.').replace('.', '/')
        return Properties().apply {
            setProperty("com.android.agp.test.COVERAGE_TYPE", "ON_THE_FLY")
            setProperty("com.android.tools.coverage.dumpOnKill", "true")
            // The library only checks whether the app has a backup agent.
            setProperty("com.android.agp.test.BACKUP_AGENT", "any")
            setProperty("com.android.junit.engine.tested.application.id", applicationId)
            setProperty("com.android.junit.engine.coverage.dir", coverageDir.toString())
            setProperty(
                "android-test.test-package-id",
                optionalProperty(PROP_TEST_APPLICATION_ID) ?: "$applicationId.test",
            )
            setProperty(
                "android-test.instrumentation-args",
                "com.android.tools.coverage.prefixes=$classPrefix",
            )
        }
    }

    /** Returns the directories in [coverageDir] that each have the data of one process. */
    private fun savedRuns(coverageDir: Path): Set<File> =
        coverageDir
            .toFile()
            .walk()
            .filter { it.name == METADATA_FILE }
            .map { it.parentFile }
            .toSet()

    /** Returns whether the [file] of this run has more than the version of its format. */
    private fun File.hasData(file: String) = resolve(file).length() > 2

    /** Runs [block] with the installed app, which has no data. */
    private fun runWithController(
        block: suspend (AdbSession, BackupRestoreControllerImpl) -> Unit
    ) {
        val applicationId = requireProperty(PROP_APPLICATION_ID)
        val testApplicationId = optionalProperty(PROP_TEST_APPLICATION_ID)
        val appApk =
            optionalPath(PROP_APP_APK)?.also { apk ->
                require(Files.isRegularFile(apk)) { "App APK not found: $apk" }
            }
        val testApk =
            optionalPath(PROP_TEST_APK)?.also { apk ->
                require(Files.isRegularFile(apk)) { "Test APK not found: $apk" }
            }
        val requestedSerial = optionalProperty(PROP_DEVICE_SERIAL)

        runBlocking {
            createStandaloneSession().use { adbSession ->
                val (serialNumber, apiLevel) = selectSmokeDevice(adbSession, requestedSerial)
                BackupRestoreControllerImpl(
                        adbSession = adbSession,
                        serialNumber = serialNumber,
                        apiLevel = apiLevel,
                        applicationId = applicationId,
                        testApplicationId = testApplicationId,
                    )
                    .use { controller ->
                        controller.deviceShell.waitForBootCompleted()
                        appApk?.let { controller.installApk(it) }
                        testApk?.let { controller.installApk(it) }
                        controller.wakeAndDismissKeyguard()
                        controller.clearAppDataForIsolation()

                        block(adbSession, controller)
                    }
            }
        }
    }

    private fun assumeEnabled() {
        val enabled = System.getProperty(PROP_ENABLED)?.trim().equals("true", ignoreCase = true)
        assumeTrue(
            "Opt-in E2E smoke test disabled. Pass -D$PROP_ENABLED=true to run against a " +
                "connected API $MIN_REQUIRED_API+ device.",
            enabled,
        )
    }

    private fun readGmsMode(): BackupTransportMode {
        val raw = optionalProperty(PROP_GMS_MODE) ?: return BackupTransportMode.DEVICE_TO_DEVICE
        return when (raw.uppercase(Locale.ROOT)) {
            "DEVICE_TO_DEVICE" -> BackupTransportMode.DEVICE_TO_DEVICE
            "CLOUD_ENCRYPTED" -> BackupTransportMode.CLOUD_ENCRYPTED
            "CLOUD_UNENCRYPTED" -> BackupTransportMode.CLOUD_UNENCRYPTED
            else ->
                throw IllegalArgumentException(
                    "Invalid $PROP_GMS_MODE='$raw'. Expected one of: " +
                        "DEVICE_TO_DEVICE, CLOUD_ENCRYPTED, CLOUD_UNENCRYPTED."
                )
        }
    }

    private fun requireProperty(name: String): String =
        requireNotNull(optionalProperty(name)) {
            "Set -D$name=<value> when running with -D$PROP_ENABLED=true."
        }

    private fun optionalProperty(name: String): String? =
        System.getProperty(name)?.trim()?.takeIf { it.isNotEmpty() }

    private fun optionalPath(name: String): Path? = optionalProperty(name)?.let(Paths::get)

    private suspend fun selectSmokeDevice(
        adbSession: AdbSession,
        requestedSerial: String?,
    ): Pair<String, Int> {
        val onlineDevices =
            withTimeoutOrNull(ADB_DISCOVERY_TIMEOUT_MS) {
                    adbSession.connectedDevicesTracker.connectedDevices.first { list ->
                        list.any {
                            it.isOnline &&
                                (requestedSerial == null || it.serialNumber == requestedSerial)
                        }
                    }
                }
                ?.filter { it.isOnline }
                .orEmpty()
        check(onlineDevices.isNotEmpty()) {
            if (requestedSerial != null) {
                "Requested device '$requestedSerial' did not come online via ADB within " +
                    "${ADB_DISCOVERY_TIMEOUT_MS}ms."
            } else {
                "No online Android devices or emulators were detected via ADB."
            }
        }
        val target =
            if (requestedSerial != null) {
                onlineDevices.first { it.serialNumber == requestedSerial }
            } else if (onlineDevices.size > 1) {
                val available = onlineDevices.joinToString { it.serialNumber }
                throw IllegalStateException(
                    "Multiple online devices detected ($available). " +
                        "Set -D$PROP_DEVICE_SERIAL=<serial> to choose the target device."
                )
            } else {
                onlineDevices.single()
            }
        val api = withTimeout(ADB_DISCOVERY_TIMEOUT_MS) { target.deviceProperties().api(0) }
        check(api >= MIN_REQUIRED_API) {
            "Device ${target.serialNumber} is running API $api, but backup " +
                "testing requires API $MIN_REQUIRED_API+."
        }
        return target.serialNumber to api
    }

    private companion object {
        const val PROP_ENABLED = "androidx.test.backup.e2e.enabled"
        const val PROP_APPLICATION_ID = "androidx.test.backup.e2e.applicationId"
        const val PROP_TEST_APPLICATION_ID = "androidx.test.backup.e2e.testApplicationId"
        const val PROP_APP_APK = "androidx.test.backup.e2e.appApk"
        const val PROP_TEST_APK = "androidx.test.backup.e2e.testApk"
        const val PROP_GMS_MODE = "androidx.test.backup.e2e.gmsMode"
        const val PROP_DEVICE_SERIAL = "androidx.test.backup.device.serial"

        // The files of a run: which code the process ran, and which code there is.
        const val HITS_FILE = "coverage_hits.pb"
        const val METADATA_FILE = "coverage_metadata.pb"

        const val MIN_REQUIRED_API = 31
        const val ADB_DISCOVERY_TIMEOUT_MS = 30_000L
    }
}
