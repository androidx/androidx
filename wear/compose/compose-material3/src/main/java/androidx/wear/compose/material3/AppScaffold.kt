/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.wear.compose.material3

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.wear.compose.foundation.LocalScreenIsActive

/**
 * [AppScaffold] is one of the Wear Material3 scaffold components.
 *
 * The scaffold components [AppScaffold] and [ScreenScaffold] lay out the structure of a screen and
 * coordinate transitions of the [ScrollIndicator] and [TimeText] components.
 *
 * On devices that support the system status bar, the system status bar overlay replaces
 * application-rendered [TimeText] across screens inside this scaffold. On devices that do not
 * support the system status bar, this scaffold automatically falls back to rendering standard
 * in-app [TimeText]. It provides a slot for the main application content, which will usually be
 * supplied by a navigation component such as Navigation3's NavDisplay with
 * SwipeDismissableSceneStrategy.
 *
 * Example of using AppScaffold and ScreenScaffold:
 *
 * @sample androidx.wear.compose.material3.samples.ScaffoldSample
 *
 * ![ScaffoldSample Composite
 * Image](https://developer.android.com/wear/images/design/WearComposeM3_ScaffoldSample_CompositeImage.png)
 *
 * @param modifier The modifier for the top level of the scaffold.
 * @param containerColor The container color of the app drawn behind the [content], i.e. the color
 *   of the background behind the content.
 * @param contentColor The content color for the application [content].
 * @param content The main content for this application.
 */
@Composable
public fun AppScaffold(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.background,
    contentColor: Color = contentColorFor(containerColor),
    content: @Composable BoxScope.() -> Unit,
): Unit =
    AppScaffold(
        modifier = modifier,
        timeText = AppScaffoldDefaults.timeText,
        containerColor = containerColor,
        contentColor = contentColor,
        content = content,
    )

/**
 * [AppScaffold] is one of the Wear Material3 scaffold components.
 *
 * The scaffold components [AppScaffold] and [ScreenScaffold] lay out the structure of a screen and
 * coordinate transitions of the [ScrollIndicator] and [TimeText] components.
 *
 * [AppScaffold] allows static screen elements such as [TimeText] to remain visible during in-app
 * transitions such as swipe-to-dismiss. It provides a slot for the main application content, which
 * will usually be supplied by a navigation component such as SwipeDismissableNavHost.
 *
 * Example of using AppScaffold and ScreenScaffold:
 *
 * @sample androidx.wear.compose.material3.samples.ScaffoldSample
 *
 * ![ScaffoldSample Composite
 * Image](https://developer.android.com/wear/images/design/WearComposeM3_ScaffoldSample_CompositeImage.png)
 *
 * @param modifier The modifier for the top level of the scaffold.
 * @param timeText The default time text to display across screens in this application. Defaults to
 *   [AppScaffoldDefaults.timeText], which enables the system status bar overlay on supported Wear
 *   OS devices (API 35+). Passing any custom lambda disables the system status bar overlay and
 *   renders the provided composable locally instead.
 * @param containerColor The container color of the app drawn behind the [content], i.e. the color
 *   of the background behind the content.
 * @param contentColor The content color for the application [content].
 * @param content The main content for this application.
 */
@Composable
public fun AppScaffold(
    modifier: Modifier = Modifier,
    timeText: @Composable () -> Unit = AppScaffoldDefaults.timeText,
    containerColor: Color = MaterialTheme.colorScheme.background,
    contentColor: Color = contentColorFor(containerColor),
    content: @Composable BoxScope.() -> Unit,
) {
    val animationCoordinator = remember { AnimationCoordinator() }
    // Run the animator coordinator if needed.
    animationCoordinator.Looper()

    val statusBarState =
        rememberStatusBarState(
            timeText = timeText,
            unsuppressedStatusBarMode =
                if (timeText === AppScaffoldDefaults.timeText) StatusBarMode.Enabled
                else StatusBarMode.Disabled,
        )
    val doesAppScaffoldWantStatusBarState = statusBarState.showStatusBar
    val appWindowViewState = rememberUpdatedState(LocalView.current)

    val scaffoldState = remember {
        AppScaffoldState(
            appTimeText = statusBarState.timeText,
            doesAppScaffoldWantStatusBar = doesAppScaffoldWantStatusBarState,
            appWindowView = appWindowViewState,
        )
    }

    // Status bar orchestration must run whenever the device platform supports status bars,
    // regardless of whether AppScaffold has isStatusBarEnabled set to true or false. This allows
    // the orchestrator to actively hide the system bar when disabled and honor per-screen
    // overrides.
    if (LocalStatusBarEnabled.current) {
        // Restores all status bar states when AppScaffold leaves composition.
        DisposableEffect(scaffoldState) {
            onDispose { scaffoldState.screenContent.cleanupAllOrchestrators() }
        }
    }

    CompositionLocalProvider(
        LocalScaffoldState provides scaffoldState,
        LocalContentColor provides contentColor,
        LocalStatusBarState provides statusBarState,
        LocalAnimationCoordinator provides animationCoordinator,
    ) {
        Box(Modifier.fillMaxSize().background(containerColor)) {
            Box(
                modifier =
                    statusBarState.coordinatorModifier.then(modifier).fillMaxSize().graphicsLayer {
                        scaleX = scaffoldState.parentScale.floatValue
                        scaleY = scaffoldState.parentScale.floatValue
                    }
            ) {
                content()
                // Draw local time text when status bar is disabled or unsupported on the app
                // window. When system status bar is enabled and supported, system overlay takes
                // over. Note: When time bar is suppressed, screenContent.timeText() automatically
                // resolves to EmptyTimeText (via appTimeText's derivedStateOf), so reading
                // isSuppressed directly here is unnecessary and avoids invalidating content().
                if (!scaffoldState.screenContent.shouldAppWindowShowStatusBar.value) {
                    scaffoldState.screenContent.timeText()
                }
            }
        }
    }

    if (LocalStatusBarEnabled.current) {
        StatusBarVisibilitySynchronization(scaffoldState)
    }
}

@Composable
private fun StatusBarVisibilitySynchronization(scaffoldState: AppScaffoldState) {
    val screenIsActive = LocalScreenIsActive.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val showStatusBarOverlay by
        remember(scaffoldState) {
            derivedStateOf {
                val screenContent = scaffoldState.screenContent
                if (!screenContent.shouldActiveWindowShowStatusBar.value) {
                    return@derivedStateOf false
                }

                val stage = screenContent.screenStage.value
                val provider = screenContent.currentScrollInfoProvider.value
                val offset = screenContent.currentAnchorItemOffset.value

                stage != ScreenStage.Scrolling ||
                    provider?.isScrollAwayValid != true ||
                    (!offset.isNaN() && offset <= 0f)
            }
        }

    val orchestrator = scaffoldState.screenContent.currentActiveOrchestrator.value
    DisposableEffect(screenIsActive, lifecycle, orchestrator, showStatusBarOverlay) {
        orchestrator.update(
            visible = showStatusBarOverlay,
            isScreenActive = screenIsActive,
            lifecycle = lifecycle,
        )
        // Intentionally empty: restoring here would cause a flicker on every key change.
        // Teardown is already handled by cleanupAllOrchestrators() when AppScaffold
        // leaves composition.
        onDispose {}
    }
}

/** Contains default values used by [AppScaffold]. */
public object AppScaffoldDefaults {
    /** The default time text provided by [AppScaffold]. */
    public val timeText: @Composable () -> Unit = { TimeText() }
}
