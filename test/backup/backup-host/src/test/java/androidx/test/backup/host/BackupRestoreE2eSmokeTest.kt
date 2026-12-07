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
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Locale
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

    private fun runLiveSmokeFlow(mode: BackupTransportMode) {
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
        val modeTag = mode.toString().lowercase(Locale.ROOT)
        val outputDir = tempFolder.newFolder("e2e_$modeTag").toPath()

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

                        val storages =
                            listOf(
                                StorageDomain.Preference(
                                    prefName = "e2e_smoke_prefs",
                                    key = "smoke_key_$modeTag",
                                    value = "smoke_value_$modeTag",
                                ),
                                StorageDomain.TextFile(
                                    path = "e2e_smoke_$modeTag.txt",
                                    content = "backup-smoke-payload-$modeTag",
                                ),
                            )

                        controller.runBackupRestoreFlow(storages, outputDir, mode)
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

        const val MIN_REQUIRED_API = 31
        const val ADB_DISCOVERY_TIMEOUT_MS = 30_000L
    }
}
