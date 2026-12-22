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

import android.util.Log
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
    private var keepIndicatorVisibleCount = 0
    private val _keepIndicatorVisible = mutableStateOf(false)

    /** Whether any active hold requires the scroll indicator to stay visible even when idle. */
    val keepIndicatorVisible: State<Boolean>
        get() = _keepIndicatorVisible

    /**
     * Acquires a hold keeping the scroll indicator visible even when idle. Each call must be paired
     * with one call to [releaseKeepIndicatorVisible].
     */
    fun acquireKeepIndicatorVisible() {
        if (keepIndicatorVisibleCount++ == 0) {
            _keepIndicatorVisible.value = true
        }
    }

    /**
     * Releases a hold previously acquired via [acquireKeepIndicatorVisible]. Logs a warning and
     * leaves the count at zero if no holds are active.
     */
    fun releaseKeepIndicatorVisible() {
        if (keepIndicatorVisibleCount <= 0) {
            Log.w(TAG, "Attempted to release a keepIndicatorVisible hold when none are active.")
        } else if (--keepIndicatorVisibleCount == 0) {
            _keepIndicatorVisible.value = false
        }
    }

    /** Holds and derives [screenStage] from the active [ScrollInfoProvider] for this scaffold. */
    protected abstract val screenStageHolder: ScreenStageHolder

    /**
     * The current [ScreenStage] (e.g. [ScreenStage.New], [ScreenStage.Scrolling],
     * [ScreenStage.Idle]).
     */
    val screenStage: State<ScreenStage>
        get() = screenStageHolder.screenStage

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

    /**
     * Registers an active screen content layer ([timeText] and [scrollInfoProvider]) with this
     * scaffold state.
     *
     * For [AppScaffoldState], this registers the screen with [AppScaffoldState.screenContent] so
     * [AppScaffold] coordinates [TimeText], scroll-away, and idling detection. For standalone
     * [ScreenScaffoldState], this runs the screen's scroll idling detector directly since there is
     * no enclosing [AppScaffold]; standalone callers must invoke this exactly once per
     * [ScreenScaffoldState] instance, passing the same [scrollInfoProvider] state given to
     * [resolveScaffoldState], so idling detection runs without introducing competing
     * `delay(IDLE_DELAY)` timers.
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
     * Callers must pass a remembered [StatusBarState] instance whose underlying states update
     * reactively across recompositions.
     */
    @Composable abstract fun StatusBarRegistration(statusBarState: StatusBarState)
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

    override val screenStageHolder = ScreenStageHolder(screenContent.currentScrollInfoProvider)

    private val _parentScale = mutableFloatStateOf(1f)

    /**
     * Represents the scale factor applied to the parent screen. This should be used when scaling is
     * needed for transitions or other animations affecting the parent.
     */
    val parentScale: FloatState
        get() = _parentScale

    override val sharedStateForChildScreen: ScaffoldState
        get() = this

    override fun updateParentScale(scale: Float) {
        _parentScale.floatValue = scale
    }

    /**
     * Runs the scroll idling detector for the active screen's [ScrollInfoProvider].
     *
     * Must only be called once per [AppScaffoldState] instance (from [AppScaffold]) to avoid
     * introducing competing `delay(IDLE_DELAY)` timers.
     */
    @Composable
    fun IdlingDetector() {
        screenStageHolder.IdlingDetector()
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
    override fun StatusBarRegistration(statusBarState: StatusBarState) {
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
    override val screenStageHolder = ScreenStageHolder(scrollInfoProvider)

    override val sharedStateForChildScreen: ScaffoldState?
        get() = null

    override fun updateParentScale(scale: Float) {
        // Standalone screens do not scale an enclosing app container.
    }

    @Composable
    override fun ScreenContentRegistration(
        timeText: State<(@Composable () -> Unit)?>,
        scrollInfoProvider: State<ScrollInfoProvider?>,
    ) {
        require(scrollInfoProvider === this.scrollInfoProvider) {
            "ScreenScaffoldState.ScreenContentRegistration must receive the same " +
                "scrollInfoProvider State passed to resolveScaffoldState."
        }
        // Standalone screens have no application-level time text or scroll-away coordination, and
        // no enclosing AppScaffold to drive idling detection, so run the idling detector here.
        screenStageHolder.IdlingDetector()
    }

    @Composable
    override fun StatusBarRegistration(statusBarState: StatusBarState) {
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
 *
 * Callers receiving a standalone [ScreenScaffoldState] must invoke
 * [ScaffoldState.ScreenContentRegistration] exactly once with the same [scrollInfoProviderState]
 * instance to drive the screen's idling detector.
 */
@Composable
internal fun resolveScaffoldState(
    scrollInfoProviderState: State<ScrollInfoProvider?>
): ScaffoldState =
    LocalScaffoldState.current?.sharedStateForChildScreen
        ?: remember(scrollInfoProviderState) { ScreenScaffoldState(scrollInfoProviderState) }

/**
 * Holds and updates the [ScreenStage] for a reactive [ScrollInfoProvider] state without mutating
 * state during composition.
 *
 * [screenStage] synchronously reflects scrolling and provider changes via [derivedStateOf], while
 * [IdlingDetector] observes `(provider, isScrollInProgress)` across compositions via
 * [LaunchedEffect] to latch [ScreenStage.Scrolling] and drive the [IDLE_DELAY] cooldown. Reading
 * these states in [IdlingDetector]'s restartable scope ensures transient synchronous `false -> true
 * -> false` pulses (such as `scrollToItem`'s `forceRemeasure()` under `UnconfinedTestDispatcher`)
 * are conflated before the next recomposition rather than latching [ScreenStage.Scrolling].
 */
@Stable
internal class ScreenStageHolder(private val scrollInfoProvider: State<ScrollInfoProvider?>) {
    private var baseStage by mutableStateOf(ScreenStage.New)
    private var lastProvider by mutableStateOf<ScrollInfoProvider?>(null)

    val screenStage: State<ScreenStage> = derivedStateOf {
        val provider = scrollInfoProvider.value
        when {
            provider?.isScrollInProgress == true -> ScreenStage.Scrolling
            provider != lastProvider -> ScreenStage.New
            else -> baseStage
        }
    }

    /**
     * Launches the scroll idling detector for this holder.
     *
     * Must only be called once per [ScreenStageHolder] instance to avoid introducing competing
     * `delay(IDLE_DELAY)` timers.
     */
    @Composable
    fun IdlingDetector() {
        val provider = scrollInfoProvider.value
        val isScrolling = provider?.isScrollInProgress == true
        LaunchedEffect(this, provider, isScrolling) {
            val providerChanged = provider != lastProvider
            if (isScrolling) {
                baseStage = ScreenStage.Scrolling
                lastProvider = provider
            } else {
                if (providerChanged) {
                    baseStage = ScreenStage.New
                }
                lastProvider = provider
                if (baseStage != ScreenStage.Idle) {
                    // Entering the idle state will show the Time text (if it's hidden) AND
                    // hide the scroll indicator.
                    delay(IDLE_DELAY)
                    baseStage = ScreenStage.Idle
                }
            }
        }
    }
}

internal val LocalScaffoldState = compositionLocalOf<ScaffoldState?> { null }

internal const val IDLE_DELAY = 2000L

private const val TAG = "Scaffold"
