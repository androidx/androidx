/*
 * Copyright 2026 The Android Open Source Project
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

package androidx.camera.testing.impl

import android.os.Build
import androidx.camera.core.Logger
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import java.io.IOException

/**
 * Dismisses pre-existing non-cancelable system ANR/crash dialogs belonging to unrelated background
 * apps so they do not hold window focus above test or benchmark Activities.
 */
internal object SystemErrorDialogDismisser {
    private const val TAG = "SystemErrorDialogDismisser"
    private const val ERROR_DIALOG_DISMISS_TIMEOUT_MS: Long = 1000
    private const val MAX_ERROR_DIALOG_DISMISS_ATTEMPTS = 3
    private const val ADB_SHELL_DUMPSYS_WINDOW_DISPLAYS = "dumpsys window displays"
    private const val ADB_SHELL_DUMPSYS_WINDOW_WINDOWS = "dumpsys window windows"
    private const val ERROR_DIALOG_CLOSE_RES_ID = "aerr_close"
    private const val ERROR_DIALOG_WAIT_RES_ID = "aerr_wait"

    // AOSP WindowState.toString() formats live windows as
    // "Window{<hexHash> u<userId> <title>}" and appends " EXITING}" once mAnimatingExit is set.
    // Matching the WindowState prefix prevents arbitrary app titles from matching, and requiring
    // "}" immediately after the process name excludes dialogs already animating out.
    private val SYSTEM_ERROR_DIALOG_REGEX =
        Regex(
            """mCurrentFocus=Window\{[0-9a-fA-F]+ u-?\d+ """ +
                """(Application Not Responding|Application Error): ([^\s}]+)\}"""
        )
    private val ANY_SYSTEM_ERROR_DIALOG_REGEX =
        Regex(
            """Window\{[0-9a-fA-F]+ u-?\d+ """ +
                """(?:Application Not Responding|Application Error): ([^\s}]+)\}"""
        )
    private val PROTECTED_PACKAGES =
        ForegroundPackagePolicy.SYSTEM_ALLOWED_FOREGROUND_PACKAGES +
            ForegroundPackagePolicy.NEVER_FORCE_STOP_PACKAGES +
            setOf(
                "com.android.phone",
                "com.android.shell",
                "com.android.bluetooth",
                "com.android.nfc",
                "com.android.networkstack",
                "com.google.android.networkstack",
                "com.android.permissioncontroller",
                "com.google.android.permissioncontroller",
                "com.android.providers",
                "com.google.android.providers",
                "com.google.process",
                "com.android.server.telecom",
                "androidx.camera",
                "androidx.test",
            )

    internal enum class SystemErrorDialogType {
        ANR,
        CRASH,
    }

    internal data class FocusedSystemErrorDialog(
        val packageName: String,
        val type: SystemErrorDialogType,
    )

    internal fun dismiss(device: UiDevice, protectedPackages: Set<String> = emptySet()) {
        dismiss(
            sdkInt = Build.VERSION.SDK_INT,
            isLabEnvironment = ForegroundPackagePolicy.isLabEnvironment(),
            queryWindowDump = { command -> device.executeShellCommand(command) },
            clickDialogButton = { buttonResId ->
                val button = device.findObject(By.pkg("android").res("android", buttonResId))
                if (button != null) {
                    button.click()
                    true
                } else {
                    false
                }
            },
            forceStopPackage = { pkg -> device.executeShellCommand("am force-stop $pkg") },
            waitForIdle = { timeoutMs -> device.waitForIdle(timeoutMs) },
            protectedPackages = protectedPackages,
        )
    }

    internal fun dismiss(
        sdkInt: Int,
        isLabEnvironment: Boolean,
        queryWindowDump: (String) -> String,
        clickDialogButton: (String) -> Boolean,
        forceStopPackage: (String) -> Unit,
        waitForIdle: (Long) -> Unit,
        protectedPackages: Set<String> = emptySet(),
    ) {
        val dumpCommand = windowFocusDumpCommand(sdkInt)
        val clickedPackages = mutableSetOf<String>()
        val forceStoppedPackages = mutableSetOf<String>()
        for (attempt in 0 until MAX_ERROR_DIALOG_DISMISS_ATTEMPTS) {
            val windowDump =
                runShellOrNull("query $dumpCommand") { queryWindowDump(dumpCommand) } ?: return
            val focusedDialog = extractFocusedSystemErrorDialog(windowDump) ?: return
            val focusedPkg = focusedDialog.packageName
            if (!isDismissibleForeignErrorDialogPackage(focusedPkg, protectedPackages)) {
                Logger.w(TAG, "Leaving protected system error dialog intact: $focusedPkg")
                return
            }
            if (focusedPkg in forceStoppedPackages) {
                Logger.w(TAG, "System error dialog still focused after force-stop: $focusedPkg")
                return
            }
            if (
                focusedPkg !in clickedPackages &&
                    !hasCoexistingProtectedDialog(
                        dumpCommand = dumpCommand,
                        focusedDump = windowDump,
                        queryWindowDump = queryWindowDump,
                        protectedPackages = protectedPackages,
                    ) &&
                    tryDismissByClick(focusedDialog, isLabEnvironment, clickDialogButton)
            ) {
                clickedPackages.add(focusedPkg)
                waitForIdleSafely(waitForIdle)
                continue
            }
            if (!isLabEnvironment) {
                Logger.w(
                    TAG,
                    "Skipping force-stop for system error dialog outside lab environment: " +
                        focusedPkg,
                )
                return
            }
            // Fallback when dialog buttons are unavailable, clicking fails or leaves focus stuck,
            // a protected error dialog coexists, or window state cannot be confirmed:
            // force-stopping the hung foreign app causes ActivityManagerService to dismiss its
            // error dialog unambiguously.
            Logger.w(TAG, "Force-stopping foreign app holding system error dialog: $focusedPkg")
            forceStoppedPackages.add(focusedPkg)
            runShellOrNull("force-stop foreign app $focusedPkg") { forceStopPackage(focusedPkg) }
                ?: return
            waitForIdleSafely(waitForIdle)
        }
    }

    internal fun windowFocusDumpCommand(sdkInt: Int): String =
        if (sdkInt >= Build.VERSION_CODES.Q) {
            ADB_SHELL_DUMPSYS_WINDOW_DISPLAYS
        } else {
            ADB_SHELL_DUMPSYS_WINDOW_WINDOWS
        }

    internal fun extractFocusedSystemErrorDialog(
        windowFocusOutput: String
    ): FocusedSystemErrorDialog? {
        val match = SYSTEM_ERROR_DIALOG_REGEX.find(windowFocusOutput) ?: return null
        val (dialogKind, rawProcessName) = match.destructured
        val packageName =
            rawProcessName.substringBefore(':').takeIf { it.isNotEmpty() } ?: return null
        val type =
            if (dialogKind == "Application Not Responding") {
                SystemErrorDialogType.ANR
            } else {
                SystemErrorDialogType.CRASH
            }
        return FocusedSystemErrorDialog(packageName = packageName, type = type)
    }

    internal fun hasProtectedSystemErrorDialog(
        windowFocusOutput: String,
        protectedPackages: Set<String> = emptySet(),
    ): Boolean =
        ANY_SYSTEM_ERROR_DIALOG_REGEX.findAll(windowFocusOutput).any { match ->
            val pkg = match.groupValues[1].substringBefore(':')
            pkg.isEmpty() || !isDismissibleForeignErrorDialogPackage(pkg, protectedPackages)
        }

    internal fun isDismissibleForeignErrorDialogPackage(
        packageName: String,
        protectedPackages: Set<String> = emptySet(),
    ): Boolean =
        ForegroundPackagePolicy.isSafePackageName(packageName) &&
            PROTECTED_PACKAGES.none { matchesPackageOrSubpackage(packageName, it) } &&
            protectedPackages.none { matchesPackageOrSubpackage(packageName, it) }

    private fun hasCoexistingProtectedDialog(
        dumpCommand: String,
        focusedDump: String,
        queryWindowDump: (String) -> String,
        protectedPackages: Set<String>,
    ): Boolean {
        if (hasProtectedSystemErrorDialog(focusedDump, protectedPackages)) {
            return true
        }
        if (dumpCommand == ADB_SHELL_DUMPSYS_WINDOW_WINDOWS) {
            return false
        }
        // On API 29+, dumpsys window displays may omit non-focused WindowState entries. Query
        // dumpsys window windows only on this rare error path so coexisting protected dialogs
        // behind the focused foreign dialog are detected before clicking. Fail closed on error.
        val allWindowsDump =
            runShellOrNull("query $ADB_SHELL_DUMPSYS_WINDOW_WINDOWS") {
                queryWindowDump(ADB_SHELL_DUMPSYS_WINDOW_WINDOWS)
            } ?: return true
        return hasProtectedSystemErrorDialog(allWindowsDump, protectedPackages)
    }

    private fun tryDismissByClick(
        focusedDialog: FocusedSystemErrorDialog,
        isLabEnvironment: Boolean,
        clickDialogButton: (String) -> Boolean,
    ): Boolean {
        val buttonResId =
            if (isLabEnvironment || focusedDialog.type == SystemErrorDialogType.CRASH) {
                ERROR_DIALOG_CLOSE_RES_ID
            } else {
                ERROR_DIALOG_WAIT_RES_ID
            }
        return try {
            if (clickDialogButton(buttonResId)) {
                Logger.w(
                    TAG,
                    "Dismissed foreign system error dialog via $buttonResId: " +
                        focusedDialog.packageName,
                )
                true
            } else {
                false
            }
        } catch (e: StaleObjectException) {
            Logger.d(TAG, "System error dialog dismissed before click", e)
            true
        } catch (e: IllegalStateException) {
            Logger.d(TAG, "Failed to interact with $buttonResId button", e)
            false
        }
    }

    private inline fun <T> runShellOrNull(actionDescription: String, block: () -> T): T? =
        try {
            block()
        } catch (e: IOException) {
            Logger.w(TAG, "Failed to $actionDescription", e)
            null
        } catch (e: IllegalStateException) {
            Logger.w(TAG, "Failed to $actionDescription", e)
            null
        }

    private fun waitForIdleSafely(waitForIdle: (Long) -> Unit) {
        try {
            waitForIdle(ERROR_DIALOG_DISMISS_TIMEOUT_MS)
        } catch (e: IllegalStateException) {
            Logger.d(TAG, "Fail to waitForIdle", e)
        }
    }

    private fun matchesPackageOrSubpackage(
        packageName: String,
        protectedPackage: String,
    ): Boolean =
        protectedPackage.isNotBlank() &&
            (packageName == protectedPackage || packageName.startsWith("$protectedPackage."))
}
