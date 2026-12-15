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
import androidx.camera.testing.impl.SystemErrorDialogDismisser.FocusedSystemErrorDialog
import androidx.camera.testing.impl.SystemErrorDialogDismisser.SystemErrorDialogType
import androidx.test.uiautomator.StaleObjectException
import com.google.common.truth.Truth.assertThat
import java.io.IOException
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

/** Unit tests for [SystemErrorDialogDismisser]. */
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class SystemErrorDialogDismisserTest {

    private data class DismissResult(
        val commands: List<String>,
        val clickedButtons: List<String>,
        val forceStopped: List<String>,
        val waitTimeouts: List<Long>,
    ) {
        val displayQueryCount: Int
            get() = commands.count { it == DUMPSYS_DISPLAYS }
    }

    private fun runDismiss(
        sdkInt: Int = Build.VERSION_CODES.Q,
        isLabEnvironment: Boolean = true,
        displayDumps: List<String> = emptyList(),
        windowsDump: String = "",
        queryWindowDump: ((String) -> String)? = null,
        clickDialogButton: (String) -> Boolean = { true },
        forceStopPackage: (String) -> Unit = {},
        waitForIdle: (Long) -> Unit = {},
        protectedPackages: Set<String> = emptySet(),
    ): DismissResult {
        val commands = mutableListOf<String>()
        val clickedButtons = mutableListOf<String>()
        val forceStopped = mutableListOf<String>()
        val waitTimeouts = mutableListOf<Long>()
        val queue = ArrayDeque(displayDumps)

        SystemErrorDialogDismisser.dismiss(
            sdkInt = sdkInt,
            isLabEnvironment = isLabEnvironment,
            queryWindowDump = { command ->
                commands.add(command)
                if (queryWindowDump != null) {
                    queryWindowDump(command)
                } else if (sdkInt >= Build.VERSION_CODES.Q && command == DUMPSYS_WINDOWS) {
                    windowsDump
                } else if (queue.size > 1) {
                    queue.removeFirst()
                } else {
                    queue.first()
                }
            },
            clickDialogButton = { resId ->
                clickedButtons.add(resId)
                clickDialogButton(resId)
            },
            forceStopPackage = { pkg ->
                forceStopped.add(pkg)
                forceStopPackage(pkg)
            },
            waitForIdle = { timeoutMs ->
                waitTimeouts.add(timeoutMs)
                waitForIdle(timeoutMs)
            },
            protectedPackages = protectedPackages,
        )

        return DismissResult(commands, clickedButtons, forceStopped, waitTimeouts)
    }

    @Test
    fun windowFocusDumpCommand_selectsWindowsBelowApi29AndDisplaysFromApi29() {
        assertThat(SystemErrorDialogDismisser.windowFocusDumpCommand(Build.VERSION_CODES.M))
            .isEqualTo(DUMPSYS_WINDOWS)
        assertThat(SystemErrorDialogDismisser.windowFocusDumpCommand(Build.VERSION_CODES.P))
            .isEqualTo(DUMPSYS_WINDOWS)
        assertThat(SystemErrorDialogDismisser.windowFocusDumpCommand(Build.VERSION_CODES.Q))
            .isEqualTo(DUMPSYS_DISPLAYS)
        assertThat(
                SystemErrorDialogDismisser.windowFocusDumpCommand(
                    Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                )
            )
            .isEqualTo(DUMPSYS_DISPLAYS)
    }

    @Test
    fun extractFocusedSystemErrorDialog_parsesAnrCrashAndMultiDisplayAndIgnoresExiting() {
        assertThat(
                SystemErrorDialogDismisser.extractFocusedSystemErrorDialog(
                    "  mCurrentFocus=Window{1a2b3c u0 Application Not Responding: " +
                        "com.example.hung}"
                )
            )
            .isEqualTo(FocusedSystemErrorDialog("com.example.hung", SystemErrorDialogType.ANR))
        assertThat(
                SystemErrorDialogDismisser.extractFocusedSystemErrorDialog(
                    "  mCurrentFocus=Window{4d5e6f u10 Application Error: " +
                        "com.example.crashed:remote}"
                )
            )
            .isEqualTo(FocusedSystemErrorDialog("com.example.crashed", SystemErrorDialogType.CRASH))
        assertThat(
                SystemErrorDialogDismisser.extractFocusedSystemErrorDialog(
                    "  mCurrentFocus=Window{4d5e6f u-1 Application Error: com.example.allusers}"
                )
            )
            .isEqualTo(
                FocusedSystemErrorDialog("com.example.allusers", SystemErrorDialogType.CRASH)
            )

        // Multi-display dump where display 0 has normal focus and display 1 has an error dialog.
        val multiDisplayDump =
            """
            Display: mDisplayId=0
              $LAUNCHER_FOCUS
            Display: mDisplayId=1
              mCurrentFocus=Window{222 u10 Application Error: com.example.secondary:bg}
            """
                .trimIndent()
        assertThat(SystemErrorDialogDismisser.extractFocusedSystemErrorDialog(multiDisplayDump))
            .isEqualTo(
                FocusedSystemErrorDialog("com.example.secondary", SystemErrorDialogType.CRASH)
            )

        // Windows already animating out (EXITING) are treated as cleared.
        assertThat(
                SystemErrorDialogDismisser.extractFocusedSystemErrorDialog(
                    "  mCurrentFocus=Window{7a8b9c u0 Application Not Responding: " +
                        "com.example.hung EXITING}"
                )
            )
            .isNull()
        assertThat(
                SystemErrorDialogDismisser.extractFocusedSystemErrorDialog(
                    "  mCurrentFocus=Window{7a8b9c u10 Application Error: " +
                        "com.example.crashed EXITING}"
                )
            )
            .isNull()

        // Non-focused Window #N entries must not match across lines.
        val nonFocusedErrorDump =
            """
            $LAUNCHER_FOCUS
            Window #5 Window{222 u0 Application Not Responding: com.example.hung}:
            """
                .trimIndent()
        assertThat(SystemErrorDialogDismisser.extractFocusedSystemErrorDialog(nonFocusedErrorDump))
            .isNull()
        assertThat(
                SystemErrorDialogDismisser.extractFocusedSystemErrorDialog("  mCurrentFocus=null")
            )
            .isNull()
        assertThat(
                SystemErrorDialogDismisser.extractFocusedSystemErrorDialog(
                    "  mCurrentFocus=Window{1a2b3c u0 Application Error: :isolated}"
                )
            )
            .isNull()
        // Regular Activity window whose title contains "Application Error:" must not match.
        assertThat(
                SystemErrorDialogDismisser.extractFocusedSystemErrorDialog(
                    "  mCurrentFocus=Window{1a2b3c u0 com.example.app/Activity " +
                        "Application Error: com.victim.app}"
                )
            )
            .isNull()
        assertThat(SystemErrorDialogDismisser.extractFocusedSystemErrorDialog("")).isNull()
    }

    @Test
    fun isDismissibleForeignErrorDialogPackage_protectsSystemGmsCameraTestAndCallerPackages() {
        val dismissibleForeign =
            listOf(
                "com.example.thirdparty",
                "com.google.android.googlequicksearchbox",
                "com.miui.global.packageinstaller",
            )
        for (pkg in dismissibleForeign) {
            assertThat(SystemErrorDialogDismisser.isDismissibleForeignErrorDialogPackage(pkg))
                .isTrue()
        }

        val protectedBuiltIns =
            listOf(
                "android",
                "android.process.acore",
                "com.android.systemui",
                "com.android.settings",
                "com.android.packageinstaller",
                "com.google.android.packageinstaller",
                "com.android.permissioncontroller",
                "com.google.android.permissioncontroller",
                "com.android.phone",
                "com.android.shell",
                "com.android.bluetooth",
                "com.android.nfc",
                "com.android.networkstack",
                "com.google.android.networkstack",
                "com.android.providers.media.module",
                "com.google.android.providers.media.module",
                "com.google.process.gapps",
                "com.android.server.telecom",
                "com.google.android.gms",
                "com.google.android.gms.chimera",
                "com.google.android.gsf",
                "com.android.vending",
                "androidx.camera",
                "androidx.camera.integration.macrobenchmark.target",
                "androidx.test",
                "androidx.test.services",
                "com.example.app;rm",
                "singleword",
                "",
            )
        for (pkg in protectedBuiltIns) {
            assertThat(SystemErrorDialogDismisser.isDismissibleForeignErrorDialogPackage(pkg))
                .isFalse()
        }

        val callerProtected = setOf("com.partner.camera", "")
        assertThat(
                SystemErrorDialogDismisser.isDismissibleForeignErrorDialogPackage(
                    "com.partner.camera",
                    callerProtected,
                )
            )
            .isFalse()
        assertThat(
                SystemErrorDialogDismisser.isDismissibleForeignErrorDialogPackage(
                    "com.partner.camera.test",
                    callerProtected,
                )
            )
            .isFalse()
        assertThat(
                SystemErrorDialogDismisser.isDismissibleForeignErrorDialogPackage(
                    "com.partner.camera2",
                    callerProtected,
                )
            )
            .isTrue()
        assertThat(
                SystemErrorDialogDismisser.isDismissibleForeignErrorDialogPackage(
                    "com.example.app",
                    callerProtected,
                )
            )
            .isTrue()
    }

    @Test
    fun hasProtectedSystemErrorDialog_ignoresExitingAndFailsClosedOnUnparseable() {
        val exitingProtectedDump =
            """
            mCurrentFocus=Window{1 u0 Application Not Responding: com.example.foreign}
            Window #2 Window{2 u0 Application Error: com.partner.app EXITING}:
            """
                .trimIndent()
        assertThat(
                SystemErrorDialogDismisser.hasProtectedSystemErrorDialog(
                    exitingProtectedDump,
                    protectedPackages = setOf("com.partner.app"),
                )
            )
            .isFalse()

        val unparseableCoexistingDump =
            """
            mCurrentFocus=Window{1 u0 Application Not Responding: com.example.foreign}
            Window #2 Window{2 u0 Application Error: :isolated}:
            """
                .trimIndent()
        assertThat(
                SystemErrorDialogDismisser.hasProtectedSystemErrorDialog(unparseableCoexistingDump)
            )
            .isTrue()
    }

    @Test
    fun dismiss_inLabClicksAerrCloseUntilCleared() {
        val result =
            runDismiss(
                sdkInt = Build.VERSION_CODES.P,
                isLabEnvironment = true,
                displayDumps =
                    listOf(
                        "mCurrentFocus=Window{1 u0 Application Not Responding: " +
                            "com.example.first:bg}",
                        "mCurrentFocus=Window{2 u0 Application Error: com.example.second}",
                        LAUNCHER_FOCUS,
                    ),
            )

        assertThat(result.commands)
            .containsExactly(DUMPSYS_WINDOWS, DUMPSYS_WINDOWS, DUMPSYS_WINDOWS)
        assertThat(result.clickedButtons).containsExactly("aerr_close", "aerr_close")
        assertThat(result.forceStopped).isEmpty()
        assertThat(result.waitTimeouts).containsExactly(1000L, 1000L)
    }

    @Test
    fun dismiss_onApi29HealthyStateOnlyQueriesWindowDisplays() {
        val result = runDismiss(displayDumps = listOf(LAUNCHER_FOCUS))

        assertThat(result.commands).containsExactly(DUMPSYS_DISPLAYS)
        assertThat(result.clickedButtons).isEmpty()
        assertThat(result.forceStopped).isEmpty()
    }

    @Test
    fun dismiss_outsideLabClicksAerrWaitForAnrAndAerrCloseForCrash() {
        val result =
            runDismiss(
                isLabEnvironment = false,
                displayDumps =
                    listOf(
                        "mCurrentFocus=Window{1 u0 Application Not Responding: " +
                            "com.example.personal}",
                        "mCurrentFocus=Window{2 u0 Application Error: com.example.crashed}",
                        LAUNCHER_FOCUS,
                    ),
            )

        assertThat(result.clickedButtons).containsExactly("aerr_wait", "aerr_close").inOrder()
        assertThat(result.forceStopped).isEmpty()
    }

    @Test
    fun dismiss_capsAttemptsAtThree() {
        val result =
            runDismiss(
                displayDumps =
                    listOf(
                        "mCurrentFocus=Window{1 u0 Application Not Responding: com.example.one}",
                        "mCurrentFocus=Window{2 u0 Application Not Responding: com.example.two}",
                        "mCurrentFocus=Window{3 u0 Application Not Responding: com.example.three}",
                        "mCurrentFocus=Window{4 u0 Application Not Responding: com.example.four}",
                    )
            )

        assertThat(result.displayQueryCount).isEqualTo(3)
        assertThat(result.clickedButtons).hasSize(3)
    }

    @Test
    fun dismiss_inLabFallsBackToForceStopWhenButtonMissing() {
        val result =
            runDismiss(
                displayDumps =
                    listOf(
                        "mCurrentFocus=Window{1 u0 Application Not Responding: com.oem.hung}",
                        LAUNCHER_FOCUS,
                    ),
                clickDialogButton = { false },
            )

        assertThat(result.commands)
            .containsExactly(DUMPSYS_DISPLAYS, DUMPSYS_WINDOWS, DUMPSYS_DISPLAYS)
            .inOrder()
        assertThat(result.forceStopped).containsExactly("com.oem.hung")
    }

    @Test
    fun dismiss_inLabEscalatesToForceStopWhenClickDoesNotClear() {
        val result =
            runDismiss(
                displayDumps =
                    listOf(
                        "mCurrentFocus=Window{1 u0 Application Not Responding: com.oem.stuck}",
                        "mCurrentFocus=Window{1 u0 Application Not Responding: com.oem.stuck}",
                        LAUNCHER_FOCUS,
                    )
            )

        assertThat(result.clickedButtons).containsExactly("aerr_close")
        assertThat(result.forceStopped).containsExactly("com.oem.stuck")
    }

    @Test
    fun dismiss_onApi29SkipsClickAndForceStopsInLabWhenProtectedDialogCoexistsInWindowList() {
        val result =
            runDismiss(
                displayDumps =
                    listOf(
                        "mCurrentFocus=Window{1 u0 Application Not Responding: " +
                            "com.example.foreign}",
                        LAUNCHER_FOCUS,
                    ),
                windowsDump = "Window #2 Window{2 u0 Application Error: com.partner.app}:",
                protectedPackages = setOf("com.partner.app"),
            )

        assertThat(result.commands)
            .containsExactly(DUMPSYS_DISPLAYS, DUMPSYS_WINDOWS, DUMPSYS_DISPLAYS)
            .inOrder()
        assertThat(result.clickedButtons).isEmpty()
        assertThat(result.forceStopped).containsExactly("com.example.foreign")
    }

    @Test
    fun dismiss_onApi29OutsideLabSkipsClickAndForceStopWhenProtectedDialogCoexistsInWindowList() {
        val result =
            runDismiss(
                isLabEnvironment = false,
                displayDumps =
                    listOf(
                        "mCurrentFocus=Window{1 u0 Application Not Responding: com.example.foreign}"
                    ),
                windowsDump = "Window #2 Window{2 u0 Application Error: com.partner.app}:",
                protectedPackages = setOf("com.partner.app"),
            )

        assertThat(result.commands).containsExactly(DUMPSYS_DISPLAYS, DUMPSYS_WINDOWS).inOrder()
        assertThat(result.clickedButtons).isEmpty()
        assertThat(result.forceStopped).isEmpty()
    }

    @Test
    fun dismiss_onApi29FailsClosedOnSecondaryWindowQueryIoException() {
        val displayQueue =
            ArrayDeque(
                listOf(
                    "mCurrentFocus=Window{1 u0 Application Not Responding: com.example.foreign}",
                    LAUNCHER_FOCUS,
                )
            )
        val result =
            runDismiss(
                queryWindowDump = { command ->
                    if (command == DUMPSYS_WINDOWS) {
                        throw IOException("windows dump failed")
                    } else {
                        displayQueue.removeFirst()
                    }
                }
            )

        assertThat(result.clickedButtons).isEmpty()
        assertThat(result.forceStopped).containsExactly("com.example.foreign")
    }

    @Test
    fun dismiss_onApi29OutsideLabFailsClosedOnSecondaryWindowQueryIllegalStateException() {
        val result =
            runDismiss(
                isLabEnvironment = false,
                queryWindowDump = { command ->
                    if (command == DUMPSYS_WINDOWS) {
                        throw IllegalStateException("UiAutomation not connected")
                    } else {
                        "mCurrentFocus=Window{1 u0 Application Not Responding: com.example.foreign}"
                    }
                },
            )

        assertThat(result.clickedButtons).isEmpty()
        assertThat(result.forceStopped).isEmpty()
    }

    @Test
    fun dismiss_skipsClickAndForceStopsInLabWhenProtectedDialogCoexists() {
        val result =
            runDismiss(
                sdkInt = Build.VERSION_CODES.P,
                displayDumps =
                    listOf(
                        """
                        mCurrentFocus=Window{1 u0 Application Not Responding: com.example.foreign}
                        Window #2 Window{2 u0 Application Error: com.partner.app}:
                        """
                            .trimIndent(),
                        LAUNCHER_FOCUS,
                    ),
                protectedPackages = setOf("com.partner.app"),
            )

        assertThat(result.clickedButtons).isEmpty()
        assertThat(result.forceStopped).containsExactly("com.example.foreign")
    }

    @Test
    fun dismiss_outsideLabSkipsClickAndForceStopWhenProtectedCoexists() {
        val result =
            runDismiss(
                sdkInt = Build.VERSION_CODES.P,
                isLabEnvironment = false,
                displayDumps =
                    listOf(
                        """
                        mCurrentFocus=Window{1 u0 Application Not Responding: com.example.foreign}
                        Window #2 Window{2 u0 Application Error: com.partner.app}:
                        """
                            .trimIndent()
                    ),
                protectedPackages = setOf("com.partner.app"),
            )

        assertThat(result.commands).containsExactly(DUMPSYS_WINDOWS)
        assertThat(result.clickedButtons).isEmpty()
        assertThat(result.forceStopped).isEmpty()
    }

    @Test
    fun dismiss_outsideLabSkipsForceStopWhenButtonMissing() {
        val result =
            runDismiss(
                isLabEnvironment = false,
                displayDumps =
                    listOf(
                        "mCurrentFocus=Window{1 u0 Application Not Responding: " +
                            "com.example.personal}"
                    ),
                clickDialogButton = { false },
            )

        assertThat(result.displayQueryCount).isEqualTo(1)
        assertThat(result.forceStopped).isEmpty()
    }

    @Test
    fun dismiss_outsideLabDoesNotRetryOrForceStopWhenClickStuck() {
        val result =
            runDismiss(
                isLabEnvironment = false,
                displayDumps =
                    listOf(
                        "mCurrentFocus=Window{1 u0 Application Not Responding: " +
                            "com.example.personal}"
                    ),
            )

        assertThat(result.displayQueryCount).isEqualTo(2)
        assertThat(result.clickedButtons).containsExactly("aerr_wait")
        assertThat(result.forceStopped).isEmpty()
    }

    @Test
    fun dismiss_outsideLabSkipsForceStopOnClickIllegalStateException() {
        val result =
            runDismiss(
                isLabEnvironment = false,
                displayDumps =
                    listOf("mCurrentFocus=Window{1 u0 Application Error: com.example.crashed}"),
                clickDialogButton = { throw IllegalStateException("UiAutomation not connected") },
            )

        assertThat(result.displayQueryCount).isEqualTo(1)
        assertThat(result.forceStopped).isEmpty()
    }

    @Test
    fun dismiss_stopsEarlyWhenDialogPersistsAfterForceStop() {
        val result =
            runDismiss(
                displayDumps =
                    listOf(
                        "mCurrentFocus=Window{1 u0 Application Not Responding: " +
                            "com.example.custom_proc}"
                    ),
                clickDialogButton = { false },
            )

        assertThat(result.displayQueryCount).isEqualTo(2)
        assertThat(result.forceStopped).containsExactly("com.example.custom_proc")
    }

    @Test
    fun dismiss_leavesProtectedPackagesIntact() {
        val result =
            runDismiss(
                displayDumps =
                    listOf(
                        "mCurrentFocus=Window{1 u0 Application Not Responding: " +
                            "com.partner.app.camera}"
                    ),
                protectedPackages = setOf("com.partner.app"),
            )

        assertThat(result.clickedButtons).isEmpty()
        assertThat(result.forceStopped).isEmpty()
    }

    @Test
    fun dismiss_handlesStaleClickAndWaitForIdleIllegalStateException() {
        val result =
            runDismiss(
                displayDumps =
                    listOf(
                        "mCurrentFocus=Window{1 u0 Application Not Responding: " +
                            "com.example.transient}",
                        LAUNCHER_FOCUS,
                    ),
                clickDialogButton = { throw StaleObjectException() },
                waitForIdle = { throw IllegalStateException("UiAutomation not connected") },
            )

        assertThat(result.displayQueryCount).isEqualTo(2)
        assertThat(result.forceStopped).isEmpty()
    }

    @Test
    fun dismiss_inLabFallsBackToForceStopOnClickIllegalStateException() {
        val result =
            runDismiss(
                displayDumps =
                    listOf(
                        "mCurrentFocus=Window{1 u0 Application Error: com.example.fallback}",
                        LAUNCHER_FOCUS,
                    ),
                clickDialogButton = { throw IllegalStateException("UiAutomation not connected") },
                waitForIdle = { throw IllegalStateException("UiAutomation not connected") },
            )

        assertThat(result.forceStopped).containsExactly("com.example.fallback")
    }

    @Test
    fun dismiss_returnsCleanlyOnQueryIoException() {
        val result = runDismiss(queryWindowDump = { throw IOException("shell failed") })

        assertThat(result.commands).containsExactly(DUMPSYS_DISPLAYS)
        assertThat(result.clickedButtons).isEmpty()
        assertThat(result.forceStopped).isEmpty()
    }

    @Test
    fun dismiss_returnsCleanlyOnForceStopIoException() {
        val result =
            runDismiss(
                displayDumps =
                    listOf("mCurrentFocus=Window{1 u0 Application Error: com.example.iofail}"),
                clickDialogButton = { false },
                forceStopPackage = { throw IOException("force-stop failed") },
            )

        assertThat(result.displayQueryCount).isEqualTo(1)
        assertThat(result.forceStopped).containsExactly("com.example.iofail")
    }

    @Test
    fun dismiss_returnsCleanlyOnQueryIllegalStateException() {
        val result =
            runDismiss(
                queryWindowDump = { throw IllegalStateException("UiAutomation not connected") }
            )

        assertThat(result.commands).containsExactly(DUMPSYS_DISPLAYS)
        assertThat(result.clickedButtons).isEmpty()
        assertThat(result.forceStopped).isEmpty()
    }

    @Test
    fun dismiss_returnsCleanlyOnForceStopIllegalStateException() {
        val result =
            runDismiss(
                displayDumps =
                    listOf("mCurrentFocus=Window{1 u0 Application Error: com.example.isefail}"),
                clickDialogButton = { false },
                forceStopPackage = { throw IllegalStateException("UiAutomation not connected") },
            )

        assertThat(result.displayQueryCount).isEqualTo(1)
        assertThat(result.forceStopped).containsExactly("com.example.isefail")
    }

    private companion object {
        const val DUMPSYS_DISPLAYS = "dumpsys window displays"
        const val DUMPSYS_WINDOWS = "dumpsys window windows"
        const val LAUNCHER_FOCUS = "mCurrentFocus=Window{3 u0 com.android.launcher3/Launcher}"
    }
}
