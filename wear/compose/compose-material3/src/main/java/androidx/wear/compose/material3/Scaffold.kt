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

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalView
import androidx.wear.compose.foundation.LocalScreenIsActive
import androidx.wear.compose.foundation.ScrollInfoProvider
import kotlinx.coroutines.delay

/**
 * Base state class for scaffold components ([AppScaffold], [ScreenScaffold],
 * [HorizontalPagerScaffold], and [VerticalPagerScaffold]) that coordinates [ScrollIndicator]
 * visibility, screen idling state, screen content/status bar registration, and parent scaling.
 */
internal sealed class ScaffoldState {
    /** Whether the scroll indicator should be kept visible even when it's idle. */
    val keepIndicatorVisible: MutableState<Boolean> = mutableStateOf(false)

    /**
     * The current [ScreenStage] (e.g. [ScreenStage.New], [ScreenStage.Scrolling],
     * [ScreenStage.Idle]).
     */
    abstract val screenStage: State<ScreenStage>

    /**
     * The [ScaffoldState] a nested screen ([ScreenScaffold], [HorizontalPagerScaffold], or
     * [VerticalPagerScaffold]) should inherit when this state is provided via [LocalScaffoldState],
     * or `null` if the nested screen should create its own standalone [ScreenScaffoldState].
     */
    abstract val sharedStateForChildScreen: ScaffoldState?

    /**
     * Updates the scale factor applied to the enclosing app-level container (e.g., while a [Dialog]
     * is displayed or being dismissed).
     */
    abstract fun updateParentScale(scale: Float)

    /** Updates [screenStage] based on active scroll progress and idling timeout. */
    @Composable abstract fun UpdateIdlingDetectorIfNeeded()

    /**
     * Registers an active screen content layer ([timeText] and [scrollInfoProvider]) with this
     * scaffold state.
     *
     * Callers must pass stable [State] instances whose values update reactively across
     * recompositions.
     */
    @Composable
    abstract fun ScreenContentRegistration(
        timeText: State<(@Composable () -> Unit)?>,
        scrollInfoProvider: State<ScrollInfoProvider?>,
    )

    /**
     * Registers an active status bar layer with this scaffold state.
     *
     * Callers must pass a remembered [ScaffoldStatusBarState] instance whose underlying states
     * update reactively across recompositions.
     */
    @Composable abstract fun StatusBarRegistration(statusBarState: ScaffoldStatusBarState)
}

/**
 * State object for [AppScaffold] that coordinates application-level scaffold state between
 * [AppScaffold], individual [ScreenScaffold] instances, and [HorizontalPagerScaffold] or
 * [VerticalPagerScaffold] instances.
 *
 * @param appTimeText The default time text composable provided by [AppScaffold].
 * @param doesAppScaffoldWantStatusBar Whether the system status bar overlay is enabled at the app
 *   level.
 * @param appWindowView The [View] associated with the root [AppScaffold] window.
 */
internal class AppScaffoldState(
    appTimeText: State<(@Composable () -> Unit)?> = mutableStateOf(null),
    doesAppScaffoldWantStatusBar: State<Boolean> = mutableStateOf(true),
    appWindowView: State<View>,
) : ScaffoldState() {
    val screenContent =
        ScreenContent(
            doesAppScaffoldWantStatusBar = doesAppScaffoldWantStatusBar,
            appTimeText = appTimeText,
            appWindowView = appWindowView,
        )

    private val _parentScale = mutableFloatStateOf(1f)

    /**
     * Represents the scale factor applied to the parent screen. This should be used when scaling is
     * needed for transitions or other animations affecting the parent.
     */
    val parentScale: FloatState
        get() = _parentScale

    override val screenStage: State<ScreenStage>
        get() = screenContent.screenStage

    override val sharedStateForChildScreen: ScaffoldState
        get() = this

    override fun updateParentScale(scale: Float) {
        _parentScale.floatValue = scale
    }

    @Composable
    override fun UpdateIdlingDetectorIfNeeded() {
        screenContent.UpdateIdlingDetectorIfNeeded()
    }

    @Composable
    override fun ScreenContentRegistration(
        timeText: State<(@Composable () -> Unit)?>,
        scrollInfoProvider: State<ScrollInfoProvider?>,
    ) {
        if (LocalScreenIsActive.current) {
            // Key on `this` so swapping to a different AppScaffoldState unregisters from the
            // previous instance before registering with the new one.
            DisposableEffect(this) {
                val key = Any()
                screenContent.addScreenContent(
                    key = key,
                    timeText = timeText,
                    scrollInfoProvider = scrollInfoProvider,
                )
                onDispose { screenContent.removeScreenContent(key) }
            }
        }
    }

    @Composable
    override fun StatusBarRegistration(statusBarState: ScaffoldStatusBarState) {
        // Register showStatusBar into the shared screen stack to govern app-level status bar
        // visibility across screens.
        if (LocalScreenIsActive.current) {
            val viewState = rememberUpdatedState(LocalView.current)

            // Key on `this` so swapping to a different AppScaffoldState unregisters from the
            // previous instance before registering with the new one.
            DisposableEffect(this) {
                val key = Any()
                screenContent.addStatusBar(
                    key = key,
                    view = viewState,
                    showStatusBar = statusBarState.showStatusBar,
                )
                onDispose { screenContent.removeStatusBar(key) }
            }
        }
    }
}

/**
 * Lightweight [ScaffoldState] implementation used when there is no enclosing [AppScaffold]. Tracks
 * scroll idling state and [keepIndicatorVisible] for a single screen without maintaining a screen
 * stack or status bar orchestrators.
 *
 * @param scrollInfoProvider The [ScrollInfoProvider] state for this screen.
 */
internal class ScreenScaffoldState(private val scrollInfoProvider: State<ScrollInfoProvider?>) :
    ScaffoldState() {
    override val screenStage: MutableState<ScreenStage> = mutableStateOf(ScreenStage.New)

    override val sharedStateForChildScreen: ScaffoldState?
        get() = null

    override fun updateParentScale(scale: Float) {
        // Standalone screens do not scale an enclosing app container.
    }

    @Composable
    override fun UpdateIdlingDetectorIfNeeded() {
        UpdateIdlingDetectorIfNeeded(scrollInfoProvider.value, screenStage)
    }

    @Composable
    override fun ScreenContentRegistration(
        timeText: State<(@Composable () -> Unit)?>,
        scrollInfoProvider: State<ScrollInfoProvider?>,
    ) {
        // Standalone screens have no application-level time text or scroll-away coordination.
    }

    @Composable
    override fun StatusBarRegistration(statusBarState: ScaffoldStatusBarState) {
        // Standalone scaffolds do not own app-level status bar visibility, but their
        // StatusBarCoordinatorModifierNode intercepts descendant Modifier.suppressStatusBar()
        // nodes so they cannot fall back to standalone window orchestration on their own.
        // Coordinate physical window suppression directly using isStandaloneSuppressed.
        StandaloneStatusBarSuppression(isSuppressed = { statusBarState.isStandaloneSuppressed })
    }
}

/**
 * Returns the shared enclosing [ScaffoldState] if present (e.g. inside an [AppScaffold]), or
 * creates and remembers a standalone [ScreenScaffoldState] for the current screen.
 */
@Composable
internal fun resolveScaffoldState(
    scrollInfoProviderState: State<ScrollInfoProvider?>
): ScaffoldState =
    LocalScaffoldState.current?.sharedStateForChildScreen
        ?: remember(scrollInfoProviderState) { ScreenScaffoldState(scrollInfoProviderState) }

@Composable
internal fun UpdateIdlingDetectorIfNeeded(
    scrollInfoProvider: ScrollInfoProvider?,
    screenStage: MutableState<ScreenStage>,
) {
    SideEffect(scrollInfoProvider) { screenStage.value = ScreenStage.New }
    if (scrollInfoProvider?.isScrollInProgress == true) {
        screenStage.value = ScreenStage.Scrolling
    } else {
        LaunchedEffect(scrollInfoProvider) {
            // Entering the idle state will show the Time text (if it's hidden) AND hide the
            // scroll indicator.
            delay(IDLE_DELAY)
            screenStage.value = ScreenStage.Idle
        }
    }
}

internal val LocalScaffoldState = compositionLocalOf<ScaffoldState?> { null }

private const val IDLE_DELAY = 2000L
