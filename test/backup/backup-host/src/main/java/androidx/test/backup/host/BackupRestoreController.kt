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

import androidx.annotation.CheckResult
import com.google.common.util.concurrent.ListenableFuture
import java.io.IOException
import java.nio.file.Path
import java.time.Duration

/**
 * Controls backup, restore, and verification workflows for a test device.
 *
 * Provides operations to seed test data with [runOnDevice], run backups with [performBackup], wipe
 * app data with [clearAppData], and restore data with [performRestore].
 */
public interface BackupRestoreController : AutoCloseable {
    public companion object {
        /**
         * Default package installation flags: reinstall, allow test, grant all runtime permissions.
         */
        @JvmField public val DEFAULT_INSTALL_OPTIONS: List<String> = listOf("-r", "-t", "-g")

        /**
         * Class name of [androidx.test.backup.actions.PopulateStorageAction], which seeds test data
         * into app storage.
         */
        @JvmField
        public val ACTION_POPULATE_STORAGE: String =
            "androidx.test.backup.actions.PopulateStorageAction"

        /**
         * Class name of [androidx.test.backup.actions.AssertStorageAction], which verifies restored
         * data in app storage.
         */
        @JvmField
        public val ACTION_ASSERT_STORAGE: String =
            "androidx.test.backup.actions.AssertStorageAction"
    }

    /**
     * Releases the resources held by this controller.
     *
     * The ADB session that the controller runs on stays open, since other controllers can share it.
     * The session is closed by whoever created it.
     */
    @Throws(IOException::class) override fun close()

    /** Serial number of this device or emulator. */
    public val serialNumber: String

    /** SDK API level of this device or emulator. */
    public val apiLevel: Int

    /** Application ID of the target package under test. */
    public val applicationId: String

    /**
     * Runs an on-device action inside the target application process.
     *
     * Device actions connect to `UiAutomation` and fail immediately if another `UiAutomation`
     * session is active on the device.
     *
     * @param actionClassName class name of the [androidx.test.backup.BackupDeviceAction] to run
     * @param args arguments to pass to the action. The keys `actionClass`, `argsFile`, `debug`,
     *   `redirect_dir` and `runToken` are reserved for the runner.
     * @param timeout maximum duration to wait for the action to complete. When it expires, the app
     *   is force-stopped and a [BackupActionResult.Failure] is returned. Must be positive.
     * @param waitForDebugger whether the runner waits for a debugger to attach before running
     * @return result of the action execution
     * @throws IOException if communicating with the device fails
     * @throws IllegalArgumentException if [timeout] is not positive, or if [args] uses a reserved
     *   key
     */
    @Throws(IOException::class)
    public suspend fun runOnDevice(
        actionClassName: String,
        args: Map<String, String> = emptyMap(),
        timeout: Duration = Duration.ofMinutes(1),
        waitForDebugger: Boolean = false,
    ): BackupActionResult

    /**
     * Runs a full backup and restore flow for a single storage domain.
     *
     * Seeds [storage] on this device, runs a backup to [outputDir] using [mode], then, on
     * [restoreOn], resets the app using [resetMode], restores the backup archive, and verifies
     * [storage].
     *
     * Unless [storage] is a [StorageDomain.CustomData], the backup and the restore must carry app
     * data: the flow fails if they have only authentication data, such as a restore credential, as
     * for an app with `android:allowBackup="false"`.
     *
     * @param storage storage domain to seed and verify
     * @param outputDir directory where the generated backup file is saved
     * @param mode transport mode to test
     * @param restoreOn device controller on which the app is reset, restored, and verified.
     *   Defaults to this controller. Must have the same [applicationId] as this controller, and for
     *   [BackupTransportMode.LOCAL], the same [serialNumber].
     * @param resetMode how the app is reset on [restoreOn] before restoring. Defaults to
     *   [AppResetMode.CLEAR_DATA]. [AppResetMode.REINSTALL] calls [reinstallApp] on [restoreOn],
     *   which installs the APK files of the app with [DEFAULT_INSTALL_OPTIONS].
     * @return this controller instance, even when the restore ran on [restoreOn]
     * @throws IOException if any step fails
     * @throws IllegalArgumentException if [storage] is a [StorageDomain.ExcludedData], or if
     *   [restoreOn] has a different [applicationId], or a different [serialNumber] with
     *   [BackupTransportMode.LOCAL], or if [resetMode] is [AppResetMode.REINSTALL] with
     *   [BackupTransportMode.LOCAL]
     * @throws IllegalStateException if [resetMode] is [AppResetMode.REINSTALL] and the test runner
     *   provided no APK files of the app for [restoreOn]
     */
    @Throws(IOException::class)
    public suspend fun runBackupRestoreFlow(
        storage: StorageDomain,
        outputDir: Path,
        mode: BackupTransportMode,
        restoreOn: BackupRestoreController = this,
        resetMode: AppResetMode = AppResetMode.CLEAR_DATA,
    ): BackupRestoreController

    /**
     * Runs a full backup and restore flow for multiple storage domains.
     *
     * Seeds each domain in [storages] on this device, runs a backup to [outputDir] using [mode],
     * then, on [restoreOn], resets the app using [resetMode], restores the backup archive, and
     * verifies each domain.
     *
     * Unless every domain is a [StorageDomain.CustomData] or a [StorageDomain.ExcludedData], the
     * backup and the restore must carry app data: the flow fails if they have only authentication
     * data, such as a restore credential, as for an app with `android:allowBackup="false"`.
     *
     * @param storages storage domains to seed and verify
     * @param outputDir directory where the generated backup file is saved
     * @param mode transport mode to test
     * @param restoreOn device controller on which the app is reset, restored, and verified.
     *   Defaults to this controller. Must have the same [applicationId] as this controller, and for
     *   [BackupTransportMode.LOCAL], the same [serialNumber].
     * @param resetMode how the app is reset on [restoreOn] before restoring. Defaults to
     *   [AppResetMode.CLEAR_DATA]. [AppResetMode.REINSTALL] calls [reinstallApp] on [restoreOn],
     *   which installs the APK files of the app with [DEFAULT_INSTALL_OPTIONS].
     * @return this controller instance, even when the restore ran on [restoreOn]
     * @throws IOException if any step fails
     * @throws IllegalArgumentException if [storages] is empty or has only
     *   [StorageDomain.ExcludedData], or if [restoreOn] has a different [applicationId], or a
     *   different [serialNumber] with [BackupTransportMode.LOCAL], or if [resetMode] is
     *   [AppResetMode.REINSTALL] with [BackupTransportMode.LOCAL]
     * @throws IllegalStateException if [resetMode] is [AppResetMode.REINSTALL] and the test runner
     *   provided no APK files of the app for [restoreOn]
     */
    @Throws(IOException::class)
    public suspend fun runBackupRestoreFlow(
        storages: List<StorageDomain>,
        outputDir: Path,
        mode: BackupTransportMode,
        restoreOn: BackupRestoreController = this,
        resetMode: AppResetMode = AppResetMode.CLEAR_DATA,
    ): BackupRestoreController

    /**
     * Captures an application backup archive using the specified transport mode.
     *
     * Modes other than [BackupTransportMode.LOCAL] require Google Play services and a debuggable
     * app build. Only [BackupTransportMode.DEVICE_TO_DEVICE] and
     * [BackupTransportMode.CLOUD_ENCRYPTED] include authentication data, such as restore
     * credentials; any restore credential key material in the generated archive is unencrypted.
     *
     * When the app sets `android:allowBackup="false"`, only a
     * [BackupTransportMode.DEVICE_TO_DEVICE] backup succeeds, and only if the archive contains
     * authentication data, such as a restore credential.
     *
     * @param mode transport mode to test
     * @param outputDir directory where the backup archive is saved
     * @param timeout maximum duration to wait for the backup to complete. When it expires, the app
     *   is force-stopped and the backup fails with an [IOException]. Must be positive.
     * @return path to the generated backup archive. A [BackupTransportMode.LOCAL] archive only
     *   marks the backup, whose data stays on the device.
     * @throws IOException if the backup operation fails, or the app does not allow backups and has
     *   no authentication data to back up
     * @throws IllegalArgumentException if [timeout] is not positive
     */
    @Throws(IOException::class)
    public suspend fun performBackup(
        mode: BackupTransportMode,
        outputDir: Path,
        timeout: Duration = Duration.ofMinutes(5),
    ): Path

    /**
     * Restores application data from a backup archive.
     *
     * Restoring an archive created in a mode other than [BackupTransportMode.LOCAL] requires Google
     * Play services and a debuggable app build. If the archive includes a restore credential,
     * restoring replaces any existing restore credential for the app on this device.
     * [BackupTransportMode.CLOUD_ENCRYPTED] restores credentials without verifying the Google
     * Account or source device screen lock.
     *
     * Restores that skip app data because the app's backup is empty or `android:allowBackup` is
     * `false` still succeed if the archive contains authentication data, such as a restore
     * credential, and Google Play services restores it to Block Store.
     *
     * @param backupFile backup archive generated by [performBackup]
     * @param timeout maximum duration to wait for the restore to complete. When it expires, the app
     *   is force-stopped and the restore fails with an [IOException]. Must be positive.
     * @return this controller instance
     * @throws IOException if the restore operation fails or restores neither app data nor
     *   authentication data, if Google Play services on the device is too old to restore
     *   [backupFile], if [backupFile] is an archive of another app, or if it is a
     *   [BackupTransportMode.LOCAL] archive of another device
     * @throws IllegalArgumentException if [timeout] is not positive
     */
    @Throws(IOException::class)
    public suspend fun performRestore(
        backupFile: Path,
        timeout: Duration = Duration.ofMinutes(5),
    ): BackupRestoreController

    /**
     * Saves recent device logcat entries to a local file.
     *
     * @param destinationPath local file path where logs will be written
     * @param duration time window of historical logs to capture
     * @return this controller instance
     * @throws IOException if capturing logs fails
     */
    @Throws(IOException::class)
    public suspend fun fetchDeviceLogs(
        destinationPath: Path,
        duration: Duration = Duration.ofSeconds(30),
    ): BackupRestoreController

    /**
     * Clears the device logcat buffer via `logcat -c`.
     *
     * @return this controller instance
     * @throws IOException if clearing the logcat buffer fails
     */
    @Throws(IOException::class) public suspend fun clearDeviceLogs(): BackupRestoreController

    /**
     * Clears application sandbox data on the device via `pm clear`.
     *
     * Also removes the app's restore credentials. On API level 34 and lower, Google Play services
     * keeps them instead if the app was restored a few seconds earlier, for example by the previous
     * test. Call [uninstallApp] or [reinstallApp] to always remove them.
     *
     * @return this controller instance
     * @throws IOException if clearing application data fails
     */
    @Throws(IOException::class) public suspend fun clearAppData(): BackupRestoreController

    /**
     * Copies a file from the device to the host machine via `adb pull`.
     *
     * @param devicePath path to the file on the device
     * @param hostDestination path to write the file on the host
     * @return this controller instance
     * @throws IOException if copying the file fails
     */
    @Throws(IOException::class)
    public suspend fun pullFile(devicePath: String, hostDestination: Path): BackupRestoreController

    /**
     * Installs an APK from the host onto the device via `pm install`.
     *
     * @param apkFile path to the APK on the host
     * @param options installation flags to pass to package manager
     * @return this controller instance
     * @throws IOException if package installation fails
     */
    @Throws(IOException::class)
    public suspend fun installApk(
        apkFile: Path,
        options: List<String> = DEFAULT_INSTALL_OPTIONS,
    ): BackupRestoreController

    /**
     * Uninstalls the target application from the device via `pm uninstall`, if it is installed.
     *
     * Always removes the app's data and restore credentials. The test APK stays installed. Until
     * [installApk] or [reinstallApp] installs the app again, the calls that need it, such as
     * [runOnDevice], [runBackupRestoreFlow] and [launchApp], fail.
     *
     * @return this controller instance
     * @throws IOException if uninstalling the application fails
     */
    @Throws(IOException::class) public suspend fun uninstallApp(): BackupRestoreController

    /**
     * Uninstalls and reinstalls the target application from its APK files.
     *
     * The test runner provides the APK files, as an Android Gradle Plugin backup test suite does.
     * Removes any existing installation of [applicationId] via `pm uninstall` so app data and local
     * credentials are cleared, then installs the APK files with [DEFAULT_INSTALL_OPTIONS]. The test
     * APK stays installed. To install other APK files, or with other options, call [uninstallApp]
     * and [installApk].
     *
     * On a device whose backup transport is the local transport, Android restores a
     * [BackupTransportMode.LOCAL] backup of the app as soon as the app is installed again.
     *
     * @return this controller instance
     * @throws IllegalStateException if the test runner provided no APK files for [applicationId]
     * @throws IOException if uninstalling or installing the application fails
     */
    @Throws(IOException::class) public suspend fun reinstallApp(): BackupRestoreController

    /**
     * Starts the target application on the device via `am start`.
     *
     * @param activityClass activity class to launch, or null for default launcher activity
     * @param intentExtras key-value pairs to pass as intent extras
     * @param action intent action string to launch with, or null for MAIN
     * @return this controller instance
     * @throws IOException if starting the application fails
     */
    @Throws(IOException::class)
    public suspend fun launchApp(
        activityClass: String? = null,
        intentExtras: Map<String, String> = emptyMap(),
        action: String? = null,
    ): BackupRestoreController

    /**
     * Force-stops the target application on the device via `am force-stop`.
     *
     * @return this controller instance
     * @throws IOException if stopping the application fails
     */
    @Throws(IOException::class) public suspend fun stopApp(): BackupRestoreController

    /**
     * Runs an on-device action asynchronously inside the target application process.
     *
     * Device actions connect to `UiAutomation` and fail immediately if another `UiAutomation`
     * session is active on the device.
     *
     * @param actionClassName class name of the [androidx.test.backup.BackupDeviceAction] to run
     * @return a [ListenableFuture] with the action result
     */
    @CheckResult
    public fun runOnDeviceAsync(actionClassName: String): ListenableFuture<BackupActionResult>

    /**
     * Runs an on-device action asynchronously inside the target application process.
     *
     * Device actions connect to `UiAutomation` and fail immediately if another `UiAutomation`
     * session is active on the device.
     *
     * @param actionClassName class name of the [androidx.test.backup.BackupDeviceAction] to run
     * @param args arguments to pass to the action. The keys `actionClass`, `argsFile`, `debug`,
     *   `redirect_dir` and `runToken` are reserved for the runner; with one of them, the returned
     *   future fails with an [IllegalArgumentException].
     * @return a [ListenableFuture] with the action result
     */
    @CheckResult
    public fun runOnDeviceAsync(
        actionClassName: String,
        args: Map<String, String>,
    ): ListenableFuture<BackupActionResult>

    /**
     * Runs an on-device action asynchronously inside the target application process.
     *
     * Device actions connect to `UiAutomation` and fail immediately if another `UiAutomation`
     * session is active on the device.
     *
     * @param actionClassName class name of the [androidx.test.backup.BackupDeviceAction] to run
     * @param args arguments to pass to the action. The keys `actionClass`, `argsFile`, `debug`,
     *   `redirect_dir` and `runToken` are reserved for the runner; with one of them, the returned
     *   future fails with an [IllegalArgumentException].
     * @param timeout maximum duration to wait for the action to complete. When it expires, the app
     *   is force-stopped and a [BackupActionResult.Failure] is returned. Must be positive, or the
     *   returned future fails with an [IllegalArgumentException].
     * @return a [ListenableFuture] with the action result
     */
    @CheckResult
    public fun runOnDeviceAsync(
        actionClassName: String,
        args: Map<String, String>,
        timeout: Duration,
    ): ListenableFuture<BackupActionResult>

    /**
     * Runs an on-device action asynchronously inside the target application process.
     *
     * Device actions connect to `UiAutomation` and fail immediately if another `UiAutomation`
     * session is active on the device.
     *
     * @param actionClassName class name of the [androidx.test.backup.BackupDeviceAction] to run
     * @param args arguments to pass to the action. The keys `actionClass`, `argsFile`, `debug`,
     *   `redirect_dir` and `runToken` are reserved for the runner; with one of them, the returned
     *   future fails with an [IllegalArgumentException].
     * @param timeout maximum duration to wait for the action to complete. When it expires, the app
     *   is force-stopped and a [BackupActionResult.Failure] is returned. Must be positive, or the
     *   returned future fails with an [IllegalArgumentException].
     * @param waitForDebugger whether the runner waits for a debugger to attach before running
     * @return a [ListenableFuture] with the action result
     */
    @CheckResult
    public fun runOnDeviceAsync(
        actionClassName: String,
        args: Map<String, String>,
        timeout: Duration,
        waitForDebugger: Boolean,
    ): ListenableFuture<BackupActionResult>

    /**
     * Runs a full backup and restore flow asynchronously for a single storage domain.
     *
     * Resets the app with [AppResetMode.CLEAR_DATA] before restoring on this device.
     *
     * @param storage storage domain to seed and verify. Must not be a [StorageDomain.ExcludedData],
     *   or the returned future fails with an [IllegalArgumentException].
     * @param outputDir directory where the generated backup file is saved
     * @param mode transport mode to test
     * @return a [ListenableFuture] with this controller instance
     */
    @CheckResult
    public fun runBackupRestoreFlowAsync(
        storage: StorageDomain,
        outputDir: Path,
        mode: BackupTransportMode,
    ): ListenableFuture<BackupRestoreController>

    /**
     * Runs a full backup and restore flow asynchronously for a single storage domain, restoring and
     * verifying on [restoreOn].
     *
     * Resets the app on [restoreOn] with [AppResetMode.CLEAR_DATA] before restoring.
     *
     * @param storage storage domain to seed and verify. Must not be a [StorageDomain.ExcludedData],
     *   or the returned future fails with an [IllegalArgumentException].
     * @param outputDir directory where the generated backup file is saved
     * @param mode transport mode to test
     * @param restoreOn device controller on which app data is cleared, restored, and verified. Must
     *   have the same [applicationId] as this controller, and for [BackupTransportMode.LOCAL], the
     *   same [serialNumber], or the returned future fails with an [IllegalArgumentException].
     * @return a [ListenableFuture] with this controller instance, even when the restore ran on
     *   [restoreOn]
     */
    @CheckResult
    public fun runBackupRestoreFlowAsync(
        storage: StorageDomain,
        outputDir: Path,
        mode: BackupTransportMode,
        restoreOn: BackupRestoreController,
    ): ListenableFuture<BackupRestoreController>

    /**
     * Runs a full backup and restore flow asynchronously for a single storage domain.
     *
     * Resets the app on [restoreOn] with [resetMode] before restoring.
     *
     * @param storage storage domain to seed and verify. Must not be a [StorageDomain.ExcludedData],
     *   or the returned future fails with an [IllegalArgumentException].
     * @param outputDir directory where the generated backup file is saved
     * @param mode transport mode to test
     * @param restoreOn device controller on which the app is reset, restored, and verified. Must
     *   have the same [applicationId] as this controller, and for [BackupTransportMode.LOCAL], the
     *   same [serialNumber], or the returned future fails with an [IllegalArgumentException].
     * @param resetMode how the app is reset on [restoreOn] before restoring.
     *   [AppResetMode.REINSTALL] calls [reinstallApp] on [restoreOn], which installs the APK files
     *   of the app with [DEFAULT_INSTALL_OPTIONS]. With it, the returned future fails with an
     *   [IllegalStateException] if the test runner provided no APK files of the app for
     *   [restoreOn], and with an [IllegalArgumentException] if [mode] is
     *   [BackupTransportMode.LOCAL].
     * @return a [ListenableFuture] with this controller instance, even when the restore ran on
     *   [restoreOn]
     */
    @CheckResult
    public fun runBackupRestoreFlowAsync(
        storage: StorageDomain,
        outputDir: Path,
        mode: BackupTransportMode,
        restoreOn: BackupRestoreController,
        resetMode: AppResetMode,
    ): ListenableFuture<BackupRestoreController>

    /**
     * Runs a full backup and restore flow asynchronously for multiple storage domains.
     *
     * Resets the app with [AppResetMode.CLEAR_DATA] before restoring on this device.
     *
     * @param storages storage domains to seed and verify. Must not be empty or hold only
     *   [StorageDomain.ExcludedData], or the returned future fails with an
     *   [IllegalArgumentException].
     * @param outputDir directory where the generated backup file is saved
     * @param mode transport mode to test
     * @return a [ListenableFuture] with this controller instance
     */
    @CheckResult
    public fun runBackupRestoreFlowAsync(
        storages: List<StorageDomain>,
        outputDir: Path,
        mode: BackupTransportMode,
    ): ListenableFuture<BackupRestoreController>

    /**
     * Runs a full backup and restore flow asynchronously for multiple storage domains, restoring
     * and verifying on [restoreOn].
     *
     * Resets the app on [restoreOn] with [AppResetMode.CLEAR_DATA] before restoring.
     *
     * @param storages storage domains to seed and verify. Must not be empty or hold only
     *   [StorageDomain.ExcludedData], or the returned future fails with an
     *   [IllegalArgumentException].
     * @param outputDir directory where the generated backup file is saved
     * @param mode transport mode to test
     * @param restoreOn device controller on which app data is cleared, restored, and verified. Must
     *   have the same [applicationId] as this controller, and for [BackupTransportMode.LOCAL], the
     *   same [serialNumber], or the returned future fails with an [IllegalArgumentException].
     * @return a [ListenableFuture] with this controller instance, even when the restore ran on
     *   [restoreOn]
     */
    @CheckResult
    public fun runBackupRestoreFlowAsync(
        storages: List<StorageDomain>,
        outputDir: Path,
        mode: BackupTransportMode,
        restoreOn: BackupRestoreController,
    ): ListenableFuture<BackupRestoreController>

    /**
     * Runs a full backup and restore flow asynchronously for multiple storage domains.
     *
     * Resets the app on [restoreOn] with [resetMode] before restoring.
     *
     * @param storages storage domains to seed and verify. Must not be empty or hold only
     *   [StorageDomain.ExcludedData], or the returned future fails with an
     *   [IllegalArgumentException].
     * @param outputDir directory where the generated backup file is saved
     * @param mode transport mode to test
     * @param restoreOn device controller on which the app is reset, restored, and verified. Must
     *   have the same [applicationId] as this controller, and for [BackupTransportMode.LOCAL], the
     *   same [serialNumber], or the returned future fails with an [IllegalArgumentException].
     * @param resetMode how the app is reset on [restoreOn] before restoring.
     *   [AppResetMode.REINSTALL] calls [reinstallApp] on [restoreOn], which installs the APK files
     *   of the app with [DEFAULT_INSTALL_OPTIONS]. With it, the returned future fails with an
     *   [IllegalStateException] if the test runner provided no APK files of the app for
     *   [restoreOn], and with an [IllegalArgumentException] if [mode] is
     *   [BackupTransportMode.LOCAL].
     * @return a [ListenableFuture] with this controller instance, even when the restore ran on
     *   [restoreOn]
     */
    @CheckResult
    public fun runBackupRestoreFlowAsync(
        storages: List<StorageDomain>,
        outputDir: Path,
        mode: BackupTransportMode,
        restoreOn: BackupRestoreController,
        resetMode: AppResetMode,
    ): ListenableFuture<BackupRestoreController>

    /**
     * Captures an application backup archive asynchronously using the specified transport mode.
     *
     * Waits up to 5 minutes for the backup to complete. Modes other than
     * [BackupTransportMode.LOCAL] require Google Play services and a debuggable app build. Only
     * [BackupTransportMode.DEVICE_TO_DEVICE] and [BackupTransportMode.CLOUD_ENCRYPTED] include
     * authentication data, such as restore credentials; any restore credential key material in the
     * generated archive is unencrypted.
     *
     * When the app sets `android:allowBackup="false"`, only a
     * [BackupTransportMode.DEVICE_TO_DEVICE] backup succeeds, and only if the archive contains
     * authentication data, such as a restore credential. The returned future fails with an
     * [IOException] if the backup fails or times out, or if the app does not allow backups and has
     * no authentication data to back up.
     *
     * @param mode transport mode to test
     * @param outputDir directory where the backup archive is saved
     * @return a [ListenableFuture] with the generated backup path. A [BackupTransportMode.LOCAL]
     *   archive only marks the backup, whose data stays on the device.
     */
    @CheckResult
    public fun performBackupAsync(
        mode: BackupTransportMode,
        outputDir: Path,
    ): ListenableFuture<Path>

    /**
     * Captures an application backup archive asynchronously using the specified transport mode.
     *
     * Modes other than [BackupTransportMode.LOCAL] require Google Play services and a debuggable
     * app build. Only [BackupTransportMode.DEVICE_TO_DEVICE] and
     * [BackupTransportMode.CLOUD_ENCRYPTED] include authentication data, such as restore
     * credentials; any restore credential key material in the generated archive is unencrypted.
     *
     * When the app sets `android:allowBackup="false"`, only a
     * [BackupTransportMode.DEVICE_TO_DEVICE] backup succeeds, and only if the archive contains
     * authentication data, such as a restore credential. The returned future fails with an
     * [IOException] if the backup fails or times out, or if the app does not allow backups and has
     * no authentication data to back up.
     *
     * @param mode transport mode to test
     * @param outputDir directory where the backup archive is saved
     * @param timeout maximum duration to wait for the backup to complete. When it expires, the app
     *   is force-stopped and the returned future fails with an [IOException]. Must be positive, or
     *   the returned future fails with an [IllegalArgumentException].
     * @return a [ListenableFuture] with the generated backup path. A [BackupTransportMode.LOCAL]
     *   archive only marks the backup, whose data stays on the device.
     */
    @CheckResult
    public fun performBackupAsync(
        mode: BackupTransportMode,
        outputDir: Path,
        timeout: Duration,
    ): ListenableFuture<Path>

    /**
     * Restores application data asynchronously from a backup archive.
     *
     * Waits up to 5 minutes for the restore to complete. Restoring an archive created in a mode
     * other than [BackupTransportMode.LOCAL] requires Google Play services and a debuggable app
     * build. If the archive includes a restore credential, restoring replaces any existing restore
     * credential for the app on this device. [BackupTransportMode.CLOUD_ENCRYPTED] restores
     * credentials without verifying the Google Account or source device screen lock.
     *
     * Restores that skip app data because the app's backup is empty or `android:allowBackup` is
     * `false` still succeed if the archive contains authentication data, such as a restore
     * credential, and Google Play services restores it to Block Store. The returned future fails
     * with an [IOException] if the restore fails, times out, or restores neither app data nor
     * authentication data, if Google Play services on the device is too old to restore
     * [backupFile], if [backupFile] is an archive of another app, or if it is a
     * [BackupTransportMode.LOCAL] archive of another device.
     *
     * @param backupFile backup archive generated by [performBackup] or [performBackupAsync]
     * @return a [ListenableFuture] with this controller instance
     */
    @CheckResult
    public fun performRestoreAsync(backupFile: Path): ListenableFuture<BackupRestoreController>

    /**
     * Restores application data asynchronously from a backup archive.
     *
     * Restoring an archive created in a mode other than [BackupTransportMode.LOCAL] requires Google
     * Play services and a debuggable app build. If the archive includes a restore credential,
     * restoring replaces any existing restore credential for the app on this device.
     * [BackupTransportMode.CLOUD_ENCRYPTED] restores credentials without verifying the Google
     * Account or source device screen lock.
     *
     * Restores that skip app data because the app's backup is empty or `android:allowBackup` is
     * `false` still succeed if the archive contains authentication data, such as a restore
     * credential, and Google Play services restores it to Block Store. The returned future fails
     * with an [IOException] if the restore fails, times out, or restores neither app data nor
     * authentication data, if Google Play services on the device is too old to restore
     * [backupFile], if [backupFile] is an archive of another app, or if it is a
     * [BackupTransportMode.LOCAL] archive of another device.
     *
     * @param backupFile backup archive generated by [performBackup] or [performBackupAsync]
     * @param timeout maximum duration to wait for the restore to complete. When it expires, the app
     *   is force-stopped and the returned future fails with an [IOException]. Must be positive, or
     *   the returned future fails with an [IllegalArgumentException].
     * @return a [ListenableFuture] with this controller instance
     */
    @CheckResult
    public fun performRestoreAsync(
        backupFile: Path,
        timeout: Duration,
    ): ListenableFuture<BackupRestoreController>

    /**
     * Saves recent device logcat entries asynchronously to a local file.
     *
     * @param destinationPath local file path where logs will be written
     * @return a [ListenableFuture] with this controller instance
     */
    @CheckResult
    public fun fetchDeviceLogsAsync(
        destinationPath: Path
    ): ListenableFuture<BackupRestoreController>

    /**
     * Saves recent device logcat entries asynchronously to a local file.
     *
     * @param destinationPath local file path where logs will be written
     * @param duration time window of historical logs to capture
     * @return a [ListenableFuture] with this controller instance
     */
    @CheckResult
    public fun fetchDeviceLogsAsync(
        destinationPath: Path,
        duration: Duration,
    ): ListenableFuture<BackupRestoreController>

    /**
     * Clears the device logcat buffer asynchronously.
     *
     * @return a [ListenableFuture] with this controller instance
     */
    @CheckResult public fun clearDeviceLogsAsync(): ListenableFuture<BackupRestoreController>

    /**
     * Clears application sandbox data asynchronously on the device.
     *
     * Also removes the app's restore credentials. On API level 34 and lower, Google Play services
     * keeps them instead if the app was restored a few seconds earlier, for example by the previous
     * test. Call [uninstallAppAsync] or [reinstallAppAsync] to always remove them. The returned
     * future fails with an [IOException] if clearing application data fails.
     *
     * @return a [ListenableFuture] with this controller instance
     */
    @CheckResult public fun clearAppDataAsync(): ListenableFuture<BackupRestoreController>

    /**
     * Copies a file asynchronously from the device to the host machine.
     *
     * @param devicePath path to the file on the device
     * @param hostDestination path to write the file on the host
     * @return a [ListenableFuture] with this controller instance
     */
    @CheckResult
    public fun pullFileAsync(
        devicePath: String,
        hostDestination: Path,
    ): ListenableFuture<BackupRestoreController>

    /**
     * Installs an APK asynchronously from the host onto the device.
     *
     * @param apkFile path to the APK on the host
     * @return a [ListenableFuture] with this controller instance
     */
    @CheckResult
    public fun installApkAsync(apkFile: Path): ListenableFuture<BackupRestoreController>

    /**
     * Installs an APK asynchronously from the host onto the device.
     *
     * @param apkFile path to the APK on the host
     * @param options installation flags to pass to package manager
     * @return a [ListenableFuture] with this controller instance
     */
    @CheckResult
    public fun installApkAsync(
        apkFile: Path,
        options: List<String>,
    ): ListenableFuture<BackupRestoreController>

    /**
     * Uninstalls the target application asynchronously from the device, if it is installed.
     *
     * Always removes the app's data and restore credentials. The test APK stays installed. Until
     * [installApkAsync] or [reinstallAppAsync] installs the app again, the calls that need it, such
     * as [runOnDeviceAsync], [runBackupRestoreFlowAsync] and [launchAppAsync], fail. The returned
     * future fails with an [IOException] if uninstalling the application fails.
     *
     * @return a [ListenableFuture] with this controller instance
     */
    @CheckResult public fun uninstallAppAsync(): ListenableFuture<BackupRestoreController>

    /**
     * Uninstalls and reinstalls the target application asynchronously from its APK files.
     *
     * Installs the APK files that the test runner provides, with [DEFAULT_INSTALL_OPTIONS]. The
     * returned future fails with an [IllegalStateException] if the test runner provided no APK
     * files for [applicationId], and with an [IOException] if uninstalling or installing the
     * application fails.
     *
     * @return a [ListenableFuture] with this controller instance
     */
    @CheckResult public fun reinstallAppAsync(): ListenableFuture<BackupRestoreController>

    /**
     * Starts the target application asynchronously on the device.
     *
     * @return a [ListenableFuture] with this controller instance
     */
    @CheckResult public fun launchAppAsync(): ListenableFuture<BackupRestoreController>

    /**
     * Starts the target application asynchronously on the device.
     *
     * @param activityClass activity class to launch, or null for default launcher activity
     * @return a [ListenableFuture] with this controller instance
     */
    @CheckResult
    public fun launchAppAsync(activityClass: String?): ListenableFuture<BackupRestoreController>

    /**
     * Starts the target application asynchronously on the device.
     *
     * @param activityClass activity class to launch, or null for default launcher activity
     * @param intentExtras key-value pairs to pass as intent extras
     * @return a [ListenableFuture] with this controller instance
     */
    @CheckResult
    public fun launchAppAsync(
        activityClass: String?,
        intentExtras: Map<String, String>,
    ): ListenableFuture<BackupRestoreController>

    /**
     * Starts the target application asynchronously on the device.
     *
     * @param activityClass activity class to launch, or null for default launcher activity
     * @param intentExtras key-value pairs to pass as intent extras
     * @param action intent action string to launch with
     * @return a [ListenableFuture] with this controller instance
     */
    @CheckResult
    public fun launchAppAsync(
        activityClass: String?,
        intentExtras: Map<String, String>,
        action: String?,
    ): ListenableFuture<BackupRestoreController>

    /**
     * Force-stops the target application asynchronously on the device.
     *
     * @return a [ListenableFuture] with this controller instance
     */
    @CheckResult public fun stopAppAsync(): ListenableFuture<BackupRestoreController>
}
