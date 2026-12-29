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

import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.onConsumedWindowInsetsChanged
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.overscroll
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.ScrollInfoProvider
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.material3.internal.scaffold.ScreenScaffoldEdgeButtonContent
import androidx.wear.compose.material3.internal.scaffold.WrapWithOverscrollFactoryIfRequired

/**
 * [ScreenScaffold] is one of the Wear Material3 scaffold components.
 *
 * The scaffold components [AppScaffold] and [ScreenScaffold] lay out the structure of a screen and
 * coordinate transitions of the [ScrollIndicator] and [TimeText] components. [AppScaffold] should
 * be at the top of the composition and [ScreenScaffold] should be part of [AppScaffold]'s content.
 * When used in conjunction with a navigation component such as Navigation3's NavDisplay with
 * SwipeDismissableSceneStrategy or Navigation's SwipeDismissableNavHost, [AppScaffold] remains at
 * the top of the composition, whilst [ScreenScaffold] will be placed for each individual composable
 * route.
 *
 * On devices that support the system status bar, the system status bar overlay replaces
 * application-rendered [TimeText]. On devices that do not support the system status bar, this
 * scaffold automatically falls back to inheriting standard in-app [TimeText] from [AppScaffold].
 *
 * [ScreenScaffold] displays the [ScrollIndicator] at the center-end of the screen by default and
 * coordinates showing/hiding the system status bar (or [TimeText]) and [ScrollIndicator] according
 * to [scrollState].
 *
 * This version of [ScreenScaffold] has a special slot for a button at the bottom, that grows and
 * shrinks to take the available space after the scrollable content.
 *
 * When using ScreenScaffold with [EdgeButton] and [ScalingLazyColumn], you should pass
 * autoCentering = null for the [ScalingLazyColumn] in order to achieve the correct spacing above
 * the [EdgeButton].
 *
 * @param scrollState The scroll state for [ScalingLazyColumn], used to drive screen transitions
 *   such as system status bar (or [TimeText]) scroll away and showing/hiding [ScrollIndicator].
 * @param edgeButton Slot for an [EdgeButton] that takes the available space below a scrolling list.
 *   It will scale up and fade in when the user scrolls to the end of the list, and scale down and
 *   fade out as the user scrolls up.
 * @param modifier The modifier for the screen scaffold.
 * @param contentPadding The padding to apply around the entire content. This contentPadding is then
 *   received by the [content] and should be consumed by using
 *   [androidx.compose.foundation.layout.padding] or contentPadding parameter of the lazy lists. To
 *   guarantee frame-0 inset stability when using [Modifier.suppressStatusBar], pass this padding to
 *   containers like TransformingLazyColumn or layout modifiers like `Modifier.padding`, rather than
 *   inspecting its values directly during composition via functions like calculateTopPadding.
 *
 *   The bottom padding value is always ignored because we instead use [edgeButtonSpacing] to
 *   specify the gap between edge button and content - and the [EdgeButton] hugs the bottom of the
 *   screen.
 *
 * @param scrollIndicator The [ScrollIndicator] to display on this screen, which is expected to be
 *   aligned to Center-End. It is recommended to use the Material3 [ScrollIndicator] which is
 *   provided by default. No scroll indicator is displayed if null is passed.
 * @param edgeButtonSpacing The space between [EdgeButton] and the list content.
 * @param overscrollEffect the [OverscrollEffect] that will be used to render overscroll for this
 *   layout. This overscroll effect will be shared with all components within this ScreenScaffold
 *   such as [edgeButton] and [scrollIndicator] through [LocalOverscrollFactory]. If necessary, this
 *   behaviour can be disabled by passing overscrollEffect = null.
 * @param content The body content for this screen. The lambda receives a [PaddingValues] that
 *   should be applied to the content root via [androidx.compose.foundation.layout.padding] or
 *   contentPadding parameter when used with lists to properly offset the [EdgeButton].
 */
@Composable
public fun ScreenScaffold(
    scrollState: ScalingLazyListState,
    edgeButton: @Composable BoxScope.() -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = ScreenScaffoldDefaults.contentPadding,
    scrollIndicator: (@Composable BoxScope.() -> Unit)? = { ScrollIndicator(scrollState) },
    edgeButtonSpacing: Dp = ScreenScaffoldDefaults.EdgeButtonSpacing,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    content: @Composable BoxScope.(PaddingValues) -> Unit,
): Unit =
    ScreenScaffold(
        scrollState = scrollState,
        edgeButton = edgeButton,
        modifier = modifier,
        contentPadding = contentPadding,
        timeText = null,
        scrollIndicator = scrollIndicator,
        edgeButtonSpacing = edgeButtonSpacing,
        overscrollEffect = overscrollEffect,
        content = content,
    )

/**
 * [ScreenScaffold] is one of the Wear Material3 scaffold components.
 *
 * The scaffold components [AppScaffold] and [ScreenScaffold] lay out the structure of a screen and
 * coordinate transitions of the [ScrollIndicator] and [TimeText] components. [AppScaffold] should
 * be at the top of the composition and [ScreenScaffold] should be part of [AppScaffold]'s content.
 * When used in conjunction with a navigation component such as Navigation3's NavDisplay with
 * SwipeDismissableSceneStrategy or Navigation's SwipeDismissableNavHost, [AppScaffold] remains at
 * the top of the composition, whilst [ScreenScaffold] will be placed for each individual composable
 * route.
 *
 * This overload supports passing a custom [timeText] or disabling the system status bar overlay for
 * this screen. For screens that do not require custom time text, use the overload without the
 * timeText parameter.
 *
 * [ScreenScaffold] displays the [ScrollIndicator] at the center-end of the screen by default and
 * coordinates showing/hiding the status bar (or [TimeText]) and [ScrollIndicator] according to
 * [scrollState].
 *
 * This version of [ScreenScaffold] has a special slot for a button at the bottom, that grows and
 * shrinks to take the available space after the scrollable content.
 *
 * When using ScreenScaffold with [EdgeButton] and [ScalingLazyColumn], you should pass
 * autoCentering = null for the [ScalingLazyColumn] in order to achieve the correct spacing above
 * the [EdgeButton].
 *
 * @param scrollState The scroll state for [ScalingLazyColumn], used to drive screen transitions
 *   such as status bar (or [TimeText]) scroll away and showing/hiding [ScrollIndicator].
 * @param edgeButton Slot for an [EdgeButton] that takes the available space below a scrolling list.
 *   It will scale up and fade in when the user scrolls to the end of the list, and scale down and
 *   fade out as the user scrolls up.
 * @param modifier The modifier for the screen scaffold.
 * @param contentPadding The padding to apply around the entire content. This contentPadding is then
 *   received by the [content] and should be consumed by using
 *   [androidx.compose.foundation.layout.padding] or contentPadding parameter of the lazy lists. To
 *   guarantee frame-0 inset stability when using [Modifier.suppressStatusBar], pass this padding to
 *   containers like TransformingLazyColumn or layout modifiers like `Modifier.padding`, rather than
 *   inspecting its values directly during composition via functions like calculateTopPadding.
 *
 *   The bottom padding value is always ignored because we instead use [edgeButtonSpacing] to
 *   specify the gap between edge button and content - and the [EdgeButton] hugs the bottom of the
 *   screen.
 *
 * @param timeText The time text and status bar configuration for this screen:
 *     - `null` (default): inherits status bar mode and time text from [AppScaffold] or underlying
 *       screens.
 *     - Any custom composable: disables the system status bar overlay and renders this composable
 *       locally in place of the status bar.
 *
 * @param scrollIndicator The [ScrollIndicator] to display on this screen, which is expected to be
 *   aligned to Center-End. It is recommended to use the Material3 [ScrollIndicator] which is
 *   provided by default. No scroll indicator is displayed if null is passed.
 * @param edgeButtonSpacing The space between [EdgeButton] and the list content.
 * @param overscrollEffect the [OverscrollEffect] that will be used to render overscroll for this
 *   layout. This overscroll effect will be shared with all components within this ScreenScaffold
 *   such as [edgeButton] and [scrollIndicator] through [LocalOverscrollFactory]. If necessary, this
 *   behaviour can be disabled by passing overscrollEffect = null.
 * @param content The body content for this screen. The lambda receives a [PaddingValues] that
 *   should be applied to the content root via [androidx.compose.foundation.layout.padding] or
 *   contentPadding parameter when used with lists to properly offset the [EdgeButton].
 */
@Composable
public fun ScreenScaffold(
    scrollState: ScalingLazyListState,
    edgeButton: @Composable BoxScope.() -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = ScreenScaffoldDefaults.contentPadding,
    timeText: (@Composable () -> Unit)? = null,
    scrollIndicator: (@Composable BoxScope.() -> Unit)? = { ScrollIndicator(scrollState) },
    edgeButtonSpacing: Dp = ScreenScaffoldDefaults.EdgeButtonSpacing,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    content: @Composable BoxScope.(PaddingValues) -> Unit,
): Unit =
    ScreenScaffold(
        edgeButton = edgeButton,
        scrollInfoProvider = remember(scrollState) { ScrollInfoProvider(scrollState) },
        modifier = modifier,
        contentPadding = contentPadding,
        timeText = timeText,
        scrollIndicator = scrollIndicator,
        edgeButtonSpacing = edgeButtonSpacing,
        overscrollEffect = overscrollEffect,
        content = content,
    )

/**
 * [ScreenScaffold] is one of the Wear Material3 scaffold components.
 *
 * The scaffold components [AppScaffold] and [ScreenScaffold] lay out the structure of a screen and
 * coordinate transitions of the [ScrollIndicator] and [TimeText] components. [AppScaffold] should
 * be at the top of the composition and [ScreenScaffold] should be part of [AppScaffold]'s content.
 * When used in conjunction with a navigation component such as Navigation3's NavDisplay with
 * SwipeDismissableSceneStrategy or Navigation's SwipeDismissableNavHost, [AppScaffold] remains at
 * the top of the composition, whilst [ScreenScaffold] will be placed for each individual composable
 * route.
 *
 * On devices that support the system status bar, the system status bar overlay replaces
 * application-rendered [TimeText]. On devices that do not support the system status bar, this
 * scaffold automatically falls back to inheriting standard in-app [TimeText] from [AppScaffold].
 *
 * [ScreenScaffold] displays the [ScrollIndicator] at the center-end of the screen by default and
 * coordinates showing/hiding the system status bar (or [TimeText]) and [ScrollIndicator] according
 * to [scrollState].
 *
 * @param scrollState The scroll state for [ScalingLazyColumn], used to drive screen transitions
 *   such as system status bar (or [TimeText]) scroll away and showing/hiding [ScrollIndicator].
 * @param modifier The modifier for the screen scaffold.
 * @param contentPadding The padding to apply around the entire content. This contentPadding is then
 *   received by the [content] and should be consumed by using
 *   [androidx.compose.foundation.layout.padding] or contentPadding parameter of the lazy lists. To
 *   guarantee frame-0 inset stability when using [Modifier.suppressStatusBar], pass this padding to
 *   containers like TransformingLazyColumn or layout modifiers like `Modifier.padding`, rather than
 *   inspecting its values directly during composition via functions like calculateTopPadding.
 * @param scrollIndicator The [ScrollIndicator] to display on this screen, which is expected to be
 *   aligned to Center-End. It is recommended to use the Material3 [ScrollIndicator] which is
 *   provided by default. No scroll indicator is displayed if null is passed.
 * @param overscrollEffect the [OverscrollEffect] that will be used to render overscroll for this
 *   layout. This overscroll effect will be shared with all components within this ScreenScaffold
 *   such as [scrollIndicator] through [LocalOverscrollFactory]. If necessary, this behaviour can be
 *   disabled by passing overscrollEffect = null.
 * @param content The body content for this screen. The lambda receives a [PaddingValues] that
 *   should be applied to the content root via [androidx.compose.foundation.layout.padding] or
 *   contentPadding parameter when used with lists.
 */
@Composable
public fun ScreenScaffold(
    scrollState: ScalingLazyListState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = ScreenScaffoldDefaults.contentPadding,
    scrollIndicator: (@Composable BoxScope.() -> Unit)? = { ScrollIndicator(scrollState) },
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    content: @Composable BoxScope.(PaddingValues) -> Unit,
): Unit =
    ScreenScaffold(
        scrollState = scrollState,
        modifier = modifier,
        contentPadding = contentPadding,
        timeText = null,
        scrollIndicator = scrollIndicator,
        overscrollEffect = overscrollEffect,
        content = content,
    )

/**
 * [ScreenScaffold] is one of the Wear Material3 scaffold components.
 *
 * The scaffold components [AppScaffold] and [ScreenScaffold] lay out the structure of a screen and
 * coordinate transitions of the [ScrollIndicator] and [TimeText] components. [AppScaffold] should
 * be at the top of the composition and [ScreenScaffold] should be part of [AppScaffold]'s content.
 * When used in conjunction with a navigation component such as Navigation3's NavDisplay with
 * SwipeDismissableSceneStrategy or Navigation's SwipeDismissableNavHost, [AppScaffold] remains at
 * the top of the composition, whilst [ScreenScaffold] will be placed for each individual composable
 * route.
 *
 * This overload supports passing a custom [timeText] or disabling the system status bar overlay for
 * this screen. For screens that do not require custom time text, use the overload without the
 * timeText parameter.
 *
 * [ScreenScaffold] displays the [ScrollIndicator] at the center-end of the screen by default and
 * coordinates showing/hiding the status bar (or [TimeText]) and [ScrollIndicator] according to
 * [scrollState].
 *
 * @param scrollState The scroll state for [ScalingLazyColumn], used to drive screen transitions
 *   such as status bar (or [TimeText]) scroll away and showing/hiding [ScrollIndicator].
 * @param modifier The modifier for the screen scaffold.
 * @param contentPadding The padding to apply around the entire content. This contentPadding is then
 *   received by the [content] and should be consumed by using
 *   [androidx.compose.foundation.layout.padding] or contentPadding parameter of the lazy lists. To
 *   guarantee frame-0 inset stability when using [Modifier.suppressStatusBar], pass this padding to
 *   containers like TransformingLazyColumn or layout modifiers like `Modifier.padding`, rather than
 *   inspecting its values directly during composition via functions like calculateTopPadding.
 * @param timeText The time text and status bar configuration for this screen:
 *     - `null` (default): inherits status bar mode and time text from [AppScaffold] or underlying
 *       screens.
 *     - Any custom composable: disables the system status bar overlay and renders this composable
 *       locally in place of the status bar.
 *
 * @param scrollIndicator The [ScrollIndicator] to display on this screen, which is expected to be
 *   aligned to Center-End. It is recommended to use the Material3 [ScrollIndicator] which is
 *   provided by default. No scroll indicator is displayed if null is passed.
 * @param overscrollEffect the [OverscrollEffect] that will be used to render overscroll for this
 *   layout. This overscroll effect will be shared with all components within this ScreenScaffold
 *   such as [scrollIndicator] through [LocalOverscrollFactory]. If necessary, this behaviour can be
 *   disabled by passing overscrollEffect = null.
 * @param content The body content for this screen. The lambda receives a [PaddingValues] that
 *   should be applied to the content root via [androidx.compose.foundation.layout.padding] or
 *   contentPadding parameter when used with lists.
 */
@Composable
public fun ScreenScaffold(
    scrollState: ScalingLazyListState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = ScreenScaffoldDefaults.contentPadding,
    timeText: (@Composable () -> Unit)? = null,
    scrollIndicator: (@Composable BoxScope.() -> Unit)? = { ScrollIndicator(scrollState) },
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    content: @Composable BoxScope.(PaddingValues) -> Unit,
): Unit =
    ScreenScaffold(
        modifier = modifier,
        contentPadding = contentPadding,
        timeText = timeText,
        scrollInfoProvider = remember(scrollState) { ScrollInfoProvider(scrollState) },
        scrollIndicator = scrollIndicator,
        overscrollEffect = overscrollEffect,
        content = content,
    )

/**
 * [ScreenScaffold] is one of the Wear Material3 scaffold components.
 *
 * The scaffold components [AppScaffold] and [ScreenScaffold] lay out the structure of a screen and
 * coordinate transitions of the [ScrollIndicator] and [TimeText] components. [AppScaffold] should
 * be at the top of the composition and [ScreenScaffold] should be part of [AppScaffold]'s content.
 * When used in conjunction with a navigation component such as Navigation3's NavDisplay with
 * SwipeDismissableSceneStrategy or Navigation's SwipeDismissableNavHost, [AppScaffold] remains at
 * the top of the composition, whilst [ScreenScaffold] will be placed for each individual composable
 * route.
 *
 * On devices that support the system status bar, the system status bar overlay replaces
 * application-rendered [TimeText]. On devices that do not support the system status bar, this
 * scaffold automatically falls back to inheriting standard in-app [TimeText] from [AppScaffold].
 *
 * [ScreenScaffold] displays the [ScrollIndicator] at the center-end of the screen by default and
 * coordinates showing/hiding the system status bar (or [TimeText]) and [ScrollIndicator] according
 * to [scrollState].
 *
 * This version of [ScreenScaffold] has a special slot for a button at the bottom, that grows and
 * shrinks to take the available space after the scrollable content.
 *
 * Example of using AppScaffold and ScreenScaffold with TransformingLazyColumn:
 *
 * @sample androidx.wear.compose.material3.samples.ScaffoldWithTLCEdgeButtonSample
 *
 * <video
 * src=https://developer.android.com/wear/images/design/WearComposeM3_ScaffoldWithTLCEdgeButtonSample_CompositeImage.mp4
 * autoplay loop muted playsinline style=border-radius:2.4%/6.8%;overflow:hidden; />
 *
 * @param scrollState The scroll state for [TransformingLazyColumn], used to drive screen
 *   transitions such as system status bar (or [TimeText]) scroll away and showing/hiding
 *   [ScrollIndicator].
 * @param edgeButton Slot for an [EdgeButton] that takes the available space below a scrolling list.
 *   It will scale up and fade in when the user scrolls to the end of the list, and scale down and
 *   fade out as the user scrolls up.
 * @param modifier The modifier for the screen scaffold.
 * @param contentPadding The padding to apply around the entire content. This contentPadding is then
 *   received by the [content] and should be consumed by using
 *   [androidx.compose.foundation.layout.padding] or contentPadding parameter of the lazy lists. To
 *   guarantee frame-0 inset stability when using [Modifier.suppressStatusBar], pass this padding to
 *   containers like TransformingLazyColumn or layout modifiers like `Modifier.padding`, rather than
 *   inspecting its values directly during composition via functions like calculateTopPadding.
 *
 *   The bottom padding value is always ignored because we instead use [edgeButtonSpacing] to
 *   specify the gap between edge button and content - and the [EdgeButton] hugs the bottom of the
 *   screen.
 *
 * @param scrollIndicator The [ScrollIndicator] to display on this screen, which is expected to be
 *   aligned to Center-End. It is recommended to use the Material3 [ScrollIndicator] which is
 *   provided by default. No scroll indicator is displayed if null is passed.
 * @param edgeButtonSpacing The space between [EdgeButton] and the list content.
 * @param overscrollEffect the [OverscrollEffect] that will be used to render overscroll for this
 *   layout. This overscroll effect will be shared with all components within this ScreenScaffold
 *   such as [edgeButton] and [scrollIndicator] through [LocalOverscrollFactory]. If necessary, this
 *   behaviour can be disabled by passing overscrollEffect = null.
 * @param content The body content for this screen. The lambda receives a [PaddingValues] that
 *   should be applied to the content root via [androidx.compose.foundation.layout.padding] or
 *   contentPadding parameter when used with lists to properly offset the [EdgeButton].
 */
@Composable
public fun ScreenScaffold(
    scrollState: TransformingLazyColumnState,
    edgeButton: @Composable BoxScope.() -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = ScreenScaffoldDefaults.contentPadding,
    scrollIndicator: (@Composable BoxScope.() -> Unit)? = { ScrollIndicator(scrollState) },
    edgeButtonSpacing: Dp = ScreenScaffoldDefaults.EdgeButtonSpacing,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    content: @Composable BoxScope.(PaddingValues) -> Unit,
): Unit =
    ScreenScaffold(
        scrollState = scrollState,
        edgeButton = edgeButton,
        modifier = modifier,
        contentPadding = contentPadding,
        timeText = null,
        scrollIndicator = scrollIndicator,
        edgeButtonSpacing = edgeButtonSpacing,
        overscrollEffect = overscrollEffect,
        content = content,
    )

/**
 * [ScreenScaffold] is one of the Wear Material3 scaffold components.
 *
 * The scaffold components [AppScaffold] and [ScreenScaffold] lay out the structure of a screen and
 * coordinate transitions of the [ScrollIndicator] and [TimeText] components. [AppScaffold] should
 * be at the top of the composition and [ScreenScaffold] should be part of [AppScaffold]'s content.
 * When used in conjunction with a navigation component such as Navigation3's NavDisplay with
 * SwipeDismissableSceneStrategy or Navigation's SwipeDismissableNavHost, [AppScaffold] remains at
 * the top of the composition, whilst [ScreenScaffold] will be placed for each individual composable
 * route.
 *
 * This overload supports passing a custom [timeText] or disabling the system status bar overlay for
 * this screen. For screens that do not require custom time text, use the overload without the
 * timeText parameter.
 *
 * [ScreenScaffold] displays the [ScrollIndicator] at the center-end of the screen by default and
 * coordinates showing/hiding the status bar (or [TimeText]) and [ScrollIndicator] according to
 * [scrollState].
 *
 * This version of [ScreenScaffold] has a special slot for a button at the bottom, that grows and
 * shrinks to take the available space after the scrollable content.
 *
 * Example of using AppScaffold and ScreenScaffold with TransformingLazyColumn:
 *
 * @sample androidx.wear.compose.material3.samples.ScaffoldWithTLCEdgeButtonSample
 *
 * <video
 * src=https://developer.android.com/wear/images/design/WearComposeM3_ScaffoldWithTLCEdgeButtonSample_CompositeImage.mp4
 * autoplay loop muted playsinline style=border-radius:2.4%/6.8%;overflow:hidden; />
 *
 * @param scrollState The scroll state for [TransformingLazyColumn], used to drive screen
 *   transitions such as status bar (or [TimeText]) scroll away and showing/hiding
 *   [ScrollIndicator].
 * @param edgeButton Slot for an [EdgeButton] that takes the available space below a scrolling list.
 *   It will scale up and fade in when the user scrolls to the end of the list, and scale down and
 *   fade out as the user scrolls up.
 * @param modifier The modifier for the screen scaffold.
 * @param contentPadding The padding to apply around the entire content. This contentPadding is then
 *   received by the [content] and should be consumed by using
 *   [androidx.compose.foundation.layout.padding] or contentPadding parameter of the lazy lists. To
 *   guarantee frame-0 inset stability when using [Modifier.suppressStatusBar], pass this padding to
 *   containers like TransformingLazyColumn or layout modifiers like `Modifier.padding`, rather than
 *   inspecting its values directly during composition via functions like calculateTopPadding.
 *
 *   The bottom padding value is always ignored because we instead use [edgeButtonSpacing] to
 *   specify the gap between edge button and content - and the [EdgeButton] hugs the bottom of the
 *   screen.
 *
 * @param timeText The time text and status bar configuration for this screen:
 *     - `null` (default): inherits status bar mode and time text from [AppScaffold] or underlying
 *       screens.
 *     - Any custom composable: disables the system status bar overlay and renders this composable
 *       locally in place of the status bar.
 *
 * @param scrollIndicator The [ScrollIndicator] to display on this screen, which is expected to be
 *   aligned to Center-End. It is recommended to use the Material3 [ScrollIndicator] which is
 *   provided by default. No scroll indicator is displayed if null is passed.
 * @param edgeButtonSpacing The space between [EdgeButton] and the list content.
 * @param overscrollEffect the [OverscrollEffect] that will be used to render overscroll for this
 *   layout. This overscroll effect will be shared with all components within this ScreenScaffold
 *   such as [edgeButton] and [scrollIndicator] through [LocalOverscrollFactory]. If necessary, this
 *   behaviour can be disabled by passing overscrollEffect = null.
 * @param content The body content for this screen. The lambda receives a [PaddingValues] that
 *   should be applied to the content root via [androidx.compose.foundation.layout.padding] or
 *   contentPadding parameter when used with lists to properly offset the [EdgeButton].
 */
@Composable
public fun ScreenScaffold(
    scrollState: TransformingLazyColumnState,
    edgeButton: @Composable BoxScope.() -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = ScreenScaffoldDefaults.contentPadding,
    timeText: (@Composable () -> Unit)? = null,
    scrollIndicator: (@Composable BoxScope.() -> Unit)? = { ScrollIndicator(scrollState) },
    edgeButtonSpacing: Dp = ScreenScaffoldDefaults.EdgeButtonSpacing,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    content: @Composable BoxScope.(PaddingValues) -> Unit,
): Unit =
    ScreenScaffold(
        scrollInfoProvider = remember(scrollState) { ScrollInfoProvider(scrollState) },
        edgeButton = edgeButton,
        modifier = modifier,
        contentPadding = contentPadding,
        timeText = timeText,
        scrollIndicator = scrollIndicator,
        edgeButtonSpacing = edgeButtonSpacing,
        overscrollEffect = overscrollEffect,
        content = content,
    )

/**
 * [ScreenScaffold] is one of the Wear Material3 scaffold components.
 *
 * The scaffold components [AppScaffold] and [ScreenScaffold] lay out the structure of a screen and
 * coordinate transitions of the [ScrollIndicator] and [TimeText] components. [AppScaffold] should
 * be at the top of the composition and [ScreenScaffold] should be part of [AppScaffold]'s content.
 * When used in conjunction with a navigation component such as Navigation3's NavDisplay with
 * SwipeDismissableSceneStrategy or Navigation's SwipeDismissableNavHost, [AppScaffold] remains at
 * the top of the composition, whilst [ScreenScaffold] will be placed for each individual composable
 * route.
 *
 * On devices that support the system status bar, the system status bar overlay replaces
 * application-rendered [TimeText]. On devices that do not support the system status bar, this
 * scaffold automatically falls back to inheriting standard in-app [TimeText] from [AppScaffold].
 *
 * [ScreenScaffold] displays the [ScrollIndicator] at the center-end of the screen by default and
 * coordinates showing/hiding the system status bar (or [TimeText]) and [ScrollIndicator] according
 * to [scrollState].
 *
 * Example of using AppScaffold and ScreenScaffold:
 *
 * @sample androidx.wear.compose.material3.samples.ScaffoldSample
 *
 * ![ScaffoldSample Composite
 * Image](https://developer.android.com/wear/images/design/WearComposeM3_ScaffoldSample_CompositeImage.png)
 *
 * @param scrollState The scroll state for [TransformingLazyColumn], used to drive screen
 *   transitions such as system status bar (or [TimeText]) scroll away and showing/hiding
 *   [ScrollIndicator].
 * @param modifier The modifier for the screen scaffold.
 * @param contentPadding The padding to apply around the entire content. This contentPadding is then
 *   received by the [content] and should be consumed by using
 *   [androidx.compose.foundation.layout.padding] or contentPadding parameter of the lazy lists. To
 *   guarantee frame-0 inset stability when using [Modifier.suppressStatusBar], pass this padding to
 *   containers like TransformingLazyColumn or layout modifiers like `Modifier.padding`, rather than
 *   inspecting its values directly during composition via functions like calculateTopPadding.
 * @param scrollIndicator The [ScrollIndicator] to display on this screen, which is expected to be
 *   aligned to Center-End. It is recommended to use the Material3 [ScrollIndicator] which is
 *   provided by default. No scroll indicator is displayed if null is passed.
 * @param overscrollEffect the [OverscrollEffect] that will be used to render overscroll for this
 *   layout. This overscroll effect will be shared with all components within this ScreenScaffold
 *   such as [scrollIndicator] through [LocalOverscrollFactory]. If necessary, this behaviour can be
 *   disabled by passing overscrollEffect = null.
 * @param content The body content for this screen. The lambda receives a [PaddingValues] that
 *   should be applied to the content root via [androidx.compose.foundation.layout.padding] or
 *   contentPadding parameter when used with lists.
 */
@Composable
public fun ScreenScaffold(
    scrollState: TransformingLazyColumnState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = ScreenScaffoldDefaults.contentPadding,
    scrollIndicator: (@Composable BoxScope.() -> Unit)? = { ScrollIndicator(scrollState) },
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    content: @Composable BoxScope.(PaddingValues) -> Unit,
): Unit =
    ScreenScaffold(
        scrollState = scrollState,
        modifier = modifier,
        contentPadding = contentPadding,
        timeText = null,
        scrollIndicator = scrollIndicator,
        overscrollEffect = overscrollEffect,
        content = content,
    )

/**
 * [ScreenScaffold] is one of the Wear Material3 scaffold components.
 *
 * The scaffold components [AppScaffold] and [ScreenScaffold] lay out the structure of a screen and
 * coordinate transitions of the [ScrollIndicator] and [TimeText] components. [AppScaffold] should
 * be at the top of the composition and [ScreenScaffold] should be part of [AppScaffold]'s content.
 * When used in conjunction with a navigation component such as Navigation3's NavDisplay with
 * SwipeDismissableSceneStrategy or Navigation's SwipeDismissableNavHost, [AppScaffold] remains at
 * the top of the composition, whilst [ScreenScaffold] will be placed for each individual composable
 * route.
 *
 * This overload supports passing a custom [timeText] or disabling the system status bar overlay for
 * this screen. For screens that do not require custom time text, use the overload without the
 * timeText parameter.
 *
 * [ScreenScaffold] displays the [ScrollIndicator] at the center-end of the screen by default and
 * coordinates showing/hiding the status bar (or [TimeText]) and [ScrollIndicator] according to
 * [scrollState].
 *
 * Example of using AppScaffold and ScreenScaffold:
 *
 * @sample androidx.wear.compose.material3.samples.ScaffoldSample
 *
 * ![ScaffoldSample Composite
 * Image](https://developer.android.com/wear/images/design/WearComposeM3_ScaffoldSample_CompositeImage.png)
 *
 * @param scrollState The scroll state for [TransformingLazyColumn], used to drive screen
 *   transitions such as status bar (or [TimeText]) scroll away and showing/hiding
 *   [ScrollIndicator].
 * @param modifier The modifier for the screen scaffold.
 * @param contentPadding The padding to apply around the entire content. This contentPadding is then
 *   received by the [content] and should be consumed by using
 *   [androidx.compose.foundation.layout.padding] or contentPadding parameter of the lazy lists. To
 *   guarantee frame-0 inset stability when using [Modifier.suppressStatusBar], pass this padding to
 *   containers like TransformingLazyColumn or layout modifiers like `Modifier.padding`, rather than
 *   inspecting its values directly during composition via functions like calculateTopPadding.
 * @param timeText The time text and status bar configuration for this screen:
 *     - `null` (default): inherits status bar mode and time text from [AppScaffold] or underlying
 *       screens.
 *     - Any custom composable: disables the system status bar overlay and renders this composable
 *       locally in place of the status bar.
 *
 * @param scrollIndicator The [ScrollIndicator] to display on this screen, which is expected to be
 *   aligned to Center-End. It is recommended to use the Material3 [ScrollIndicator] which is
 *   provided by default. No scroll indicator is displayed if null is passed.
 * @param overscrollEffect the [OverscrollEffect] that will be used to render overscroll for this
 *   layout. This overscroll effect will be shared with all components within this ScreenScaffold
 *   such as [scrollIndicator] through [LocalOverscrollFactory]. If necessary, this behaviour can be
 *   disabled by passing overscrollEffect = null.
 * @param content The body content for this screen. The lambda receives a [PaddingValues] that
 *   should be applied to the content root via [androidx.compose.foundation.layout.padding] or
 *   contentPadding parameter when used with lists.
 */
@Composable
public fun ScreenScaffold(
    scrollState: TransformingLazyColumnState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = ScreenScaffoldDefaults.contentPadding,
    timeText: (@Composable () -> Unit)? = null,
    scrollIndicator: (@Composable BoxScope.() -> Unit)? = { ScrollIndicator(scrollState) },
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    content: @Composable BoxScope.(PaddingValues) -> Unit,
): Unit =
    ScreenScaffold(
        scrollInfoProvider = remember(scrollState) { ScrollInfoProvider(scrollState) },
        modifier = modifier,
        contentPadding = contentPadding,
        timeText = timeText,
        scrollIndicator = scrollIndicator,
        overscrollEffect = overscrollEffect,
        content = content,
    )

/**
 * [ScreenScaffold] is one of the Wear Material3 scaffold components.
 *
 * The scaffold components [AppScaffold] and [ScreenScaffold] lay out the structure of a screen and
 * coordinate transitions of the [ScrollIndicator] and [TimeText] components. [AppScaffold] should
 * be at the top of the composition and [ScreenScaffold] should be part of [AppScaffold]'s content.
 * When used in conjunction with a navigation component such as Navigation3's NavDisplay with
 * SwipeDismissableSceneStrategy or Navigation's SwipeDismissableNavHost, [AppScaffold] remains at
 * the top of the composition, whilst [ScreenScaffold] will be placed for each individual composable
 * route.
 *
 * On devices that support the system status bar, the system status bar overlay replaces
 * application-rendered [TimeText]. On devices that do not support the system status bar, this
 * scaffold automatically falls back to inheriting standard in-app [TimeText] from [AppScaffold].
 *
 * [ScreenScaffold] displays the [ScrollIndicator] at the center-end of the screen by default and
 * coordinates showing/hiding the system status bar (or [TimeText]) and [ScrollIndicator] according
 * to [scrollState].
 *
 * This version of [ScreenScaffold] has a special slot for a button at the bottom, that grows and
 * shrinks to take the available space after the scrollable content.
 *
 * @param scrollState The scroll state for [androidx.compose.foundation.lazy.LazyColumn], used to
 *   drive screen transitions such as system status bar (or [TimeText]) scroll away and
 *   showing/hiding [ScrollIndicator].
 * @param edgeButton Slot for an [EdgeButton] that takes the available space below a scrolling list.
 *   It will scale up and fade in when the user scrolls to the end of the list, and scale down and
 *   fade out as the user scrolls up.
 * @param modifier The modifier for the screen scaffold.
 * @param contentPadding The padding to apply around the entire content. This contentPadding is then
 *   received by the [content] and should be consumed by using
 *   [androidx.compose.foundation.layout.padding] or contentPadding parameter of the lazy lists. To
 *   guarantee frame-0 inset stability when using [Modifier.suppressStatusBar], pass this padding to
 *   containers like TransformingLazyColumn or layout modifiers like `Modifier.padding`, rather than
 *   inspecting its values directly during composition via functions like calculateTopPadding.
 *
 *   The bottom padding value is always ignored because we instead use [edgeButtonSpacing] to
 *   specify the gap between edge button and content - and the [EdgeButton] hugs the bottom of the
 *   screen.
 *
 * @param scrollIndicator The [ScrollIndicator] to display on this screen, which is expected to be
 *   aligned to Center-End. It is recommended to use the Material3 [ScrollIndicator] which is
 *   provided by default. No scroll indicator is displayed if null is passed.
 * @param overscrollEffect the [OverscrollEffect] that will be used to render overscroll for this
 *   layout. This overscroll effect will be shared with all components within this ScreenScaffold
 *   such as [edgeButton] and [scrollIndicator] through [LocalOverscrollFactory]. If necessary, this
 *   behaviour can be disabled by passing overscrollEffect = null.
 * @param edgeButtonSpacing The space between [EdgeButton] and the list content.
 * @param content The body content for this screen. The lambda receives a [PaddingValues] that
 *   should be applied to the content root via [androidx.compose.foundation.layout.padding] or
 *   contentPadding parameter when used with lists to properly offset the [EdgeButton].
 */
@Composable
public fun ScreenScaffold(
    scrollState: LazyListState,
    edgeButton: @Composable BoxScope.() -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = ScreenScaffoldDefaults.contentPadding,
    scrollIndicator: (@Composable BoxScope.() -> Unit)? = { ScrollIndicator(scrollState) },
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    edgeButtonSpacing: Dp = ScreenScaffoldDefaults.EdgeButtonSpacing,
    content: @Composable BoxScope.(PaddingValues) -> Unit,
): Unit =
    ScreenScaffold(
        scrollState = scrollState,
        edgeButton = edgeButton,
        modifier = modifier,
        contentPadding = contentPadding,
        timeText = null,
        scrollIndicator = scrollIndicator,
        overscrollEffect = overscrollEffect,
        edgeButtonSpacing = edgeButtonSpacing,
        content = content,
    )

/**
 * [ScreenScaffold] is one of the Wear Material3 scaffold components.
 *
 * The scaffold components [AppScaffold] and [ScreenScaffold] lay out the structure of a screen and
 * coordinate transitions of the [ScrollIndicator] and [TimeText] components. [AppScaffold] should
 * be at the top of the composition and [ScreenScaffold] should be part of [AppScaffold]'s content.
 * When used in conjunction with a navigation component such as Navigation3's NavDisplay with
 * SwipeDismissableSceneStrategy or Navigation's SwipeDismissableNavHost, [AppScaffold] remains at
 * the top of the composition, whilst [ScreenScaffold] will be placed for each individual composable
 * route.
 *
 * This overload supports passing a custom [timeText] or disabling the system status bar overlay for
 * this screen. For screens that do not require custom time text, use the overload without the
 * timeText parameter.
 *
 * [ScreenScaffold] displays the [ScrollIndicator] at the center-end of the screen by default and
 * coordinates showing/hiding the status bar (or [TimeText]) and [ScrollIndicator] according to
 * [scrollState].
 *
 * This version of [ScreenScaffold] has a special slot for a button at the bottom, that grows and
 * shrinks to take the available space after the scrollable content.
 *
 * @param scrollState The scroll state for [androidx.compose.foundation.lazy.LazyColumn], used to
 *   drive screen transitions such as status bar (or [TimeText]) scroll away and showing/hiding
 *   [ScrollIndicator].
 * @param edgeButton Slot for an [EdgeButton] that takes the available space below a scrolling list.
 *   It will scale up and fade in when the user scrolls to the end of the list, and scale down and
 *   fade out as the user scrolls up.
 * @param modifier The modifier for the screen scaffold.
 * @param contentPadding The padding to apply around the entire content. This contentPadding is then
 *   received by the [content] and should be consumed by using
 *   [androidx.compose.foundation.layout.padding] or contentPadding parameter of the lazy lists. To
 *   guarantee frame-0 inset stability when using [Modifier.suppressStatusBar], pass this padding to
 *   containers like TransformingLazyColumn or layout modifiers like `Modifier.padding`, rather than
 *   inspecting its values directly during composition via functions like calculateTopPadding.
 *
 *   The bottom padding value is always ignored because we instead use [edgeButtonSpacing] to
 *   specify the gap between edge button and content - and the [EdgeButton] hugs the bottom of the
 *   screen.
 *
 * @param timeText The time text and status bar configuration for this screen:
 *     - `null` (default): inherits status bar mode and time text from [AppScaffold] or underlying
 *       screens.
 *     - Any custom composable: disables the system status bar overlay and renders this composable
 *       locally in place of the status bar.
 *
 * @param scrollIndicator The [ScrollIndicator] to display on this screen, which is expected to be
 *   aligned to Center-End. It is recommended to use the Material3 [ScrollIndicator] which is
 *   provided by default. No scroll indicator is displayed if null is passed.
 * @param overscrollEffect the [OverscrollEffect] that will be used to render overscroll for this
 *   layout. This overscroll effect will be shared with all components within this ScreenScaffold
 *   such as [edgeButton] and [scrollIndicator] through [LocalOverscrollFactory]. If necessary, this
 *   behaviour can be disabled by passing overscrollEffect = null.
 * @param edgeButtonSpacing The space between [EdgeButton] and the list content.
 * @param content The body content for this screen. The lambda receives a [PaddingValues] that
 *   should be applied to the content root via [androidx.compose.foundation.layout.padding] or
 *   contentPadding parameter when used with lists to properly offset the [EdgeButton].
 */
@Composable
public fun ScreenScaffold(
    scrollState: LazyListState,
    edgeButton: @Composable BoxScope.() -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = ScreenScaffoldDefaults.contentPadding,
    timeText: (@Composable () -> Unit)? = null,
    scrollIndicator: (@Composable BoxScope.() -> Unit)? = { ScrollIndicator(scrollState) },
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    edgeButtonSpacing: Dp = ScreenScaffoldDefaults.EdgeButtonSpacing,
    content: @Composable BoxScope.(PaddingValues) -> Unit,
): Unit =
    ScreenScaffold(
        scrollInfoProvider = remember(scrollState) { ScrollInfoProvider(scrollState) },
        edgeButton = edgeButton,
        modifier = modifier,
        contentPadding = contentPadding,
        timeText = timeText,
        scrollIndicator = scrollIndicator,
        edgeButtonSpacing = edgeButtonSpacing,
        overscrollEffect = overscrollEffect,
        content = content,
    )

/**
 * [ScreenScaffold] is one of the Wear Material3 scaffold components.
 *
 * The scaffold components [AppScaffold] and [ScreenScaffold] lay out the structure of a screen and
 * coordinate transitions of the [ScrollIndicator] and [TimeText] components. [AppScaffold] should
 * be at the top of the composition and [ScreenScaffold] should be part of [AppScaffold]'s content.
 * When used in conjunction with a navigation component such as Navigation3's NavDisplay with
 * SwipeDismissableSceneStrategy or Navigation's SwipeDismissableNavHost, [AppScaffold] remains at
 * the top of the composition, whilst [ScreenScaffold] will be placed for each individual composable
 * route.
 *
 * On devices that support the system status bar, the system status bar overlay replaces
 * application-rendered [TimeText]. On devices that do not support the system status bar, this
 * scaffold automatically falls back to inheriting standard in-app [TimeText] from [AppScaffold].
 *
 * [ScreenScaffold] displays the [ScrollIndicator] at the center-end of the screen by default and
 * coordinates showing/hiding the system status bar (or [TimeText]) and [ScrollIndicator] according
 * to [scrollState].
 *
 * @param scrollState The scroll state for [androidx.compose.foundation.lazy.LazyColumn], used to
 *   drive screen transitions such as system status bar (or [TimeText]) scroll away and
 *   showing/hiding [ScrollIndicator].
 * @param modifier The modifier for the screen scaffold.
 * @param contentPadding The padding to apply around the entire content. This contentPadding is then
 *   received by the [content] and should be consumed by using
 *   [androidx.compose.foundation.layout.padding] or contentPadding parameter of the lazy lists. To
 *   guarantee frame-0 inset stability when using [Modifier.suppressStatusBar], pass this padding to
 *   containers like TransformingLazyColumn or layout modifiers like `Modifier.padding`, rather than
 *   inspecting its values directly during composition via functions like calculateTopPadding.
 * @param scrollIndicator The [ScrollIndicator] to display on this screen, which is expected to be
 *   aligned to Center-End. It is recommended to use the Material3 [ScrollIndicator] which is
 *   provided by default. No scroll indicator is displayed if null is passed.
 * @param overscrollEffect the [OverscrollEffect] that will be used to render overscroll for this
 *   layout. This overscroll effect will be shared with all components within this ScreenScaffold
 *   such as [scrollIndicator] through [LocalOverscrollFactory]. If necessary, this behaviour can be
 *   disabled by passing overscrollEffect = null.
 * @param content The body content for this screen. The lambda receives a [PaddingValues] that
 *   should be applied to the content root via [androidx.compose.foundation.layout.padding] or
 *   contentPadding parameter when used with lists.
 */
@Composable
public fun ScreenScaffold(
    scrollState: LazyListState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = ScreenScaffoldDefaults.contentPadding,
    scrollIndicator: (@Composable BoxScope.() -> Unit)? = { ScrollIndicator(scrollState) },
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    content: @Composable BoxScope.(PaddingValues) -> Unit,
): Unit =
    ScreenScaffold(
        scrollState = scrollState,
        modifier = modifier,
        contentPadding = contentPadding,
        timeText = null,
        scrollIndicator = scrollIndicator,
        overscrollEffect = overscrollEffect,
        content = content,
    )

/**
 * [ScreenScaffold] is one of the Wear Material3 scaffold components.
 *
 * The scaffold components [AppScaffold] and [ScreenScaffold] lay out the structure of a screen and
 * coordinate transitions of the [ScrollIndicator] and [TimeText] components. [AppScaffold] should
 * be at the top of the composition and [ScreenScaffold] should be part of [AppScaffold]'s content.
 * When used in conjunction with a navigation component such as Navigation3's NavDisplay with
 * SwipeDismissableSceneStrategy or Navigation's SwipeDismissableNavHost, [AppScaffold] remains at
 * the top of the composition, whilst [ScreenScaffold] will be placed for each individual composable
 * route.
 *
 * This overload supports passing a custom [timeText] or disabling the system status bar overlay for
 * this screen. For screens that do not require custom time text, use the overload without the
 * timeText parameter.
 *
 * [ScreenScaffold] displays the [ScrollIndicator] at the center-end of the screen by default and
 * coordinates showing/hiding the status bar (or [TimeText]) and [ScrollIndicator] according to
 * [scrollState].
 *
 * @param scrollState The scroll state for [androidx.compose.foundation.lazy.LazyColumn], used to
 *   drive screen transitions such as status bar (or [TimeText]) scroll away and showing/hiding
 *   [ScrollIndicator].
 * @param modifier The modifier for the screen scaffold.
 * @param contentPadding The padding to apply around the entire content. This contentPadding is then
 *   received by the [content] and should be consumed by using
 *   [androidx.compose.foundation.layout.padding] or contentPadding parameter of the lazy lists. To
 *   guarantee frame-0 inset stability when using [Modifier.suppressStatusBar], pass this padding to
 *   containers like TransformingLazyColumn or layout modifiers like `Modifier.padding`, rather than
 *   inspecting its values directly during composition via functions like calculateTopPadding.
 * @param timeText The time text and status bar configuration for this screen:
 *     - `null` (default): inherits status bar mode and time text from [AppScaffold] or underlying
 *       screens.
 *     - Any custom composable: disables the system status bar overlay and renders this composable
 *       locally in place of the status bar.
 *
 * @param scrollIndicator The [ScrollIndicator] to display on this screen, which is expected to be
 *   aligned to Center-End. It is recommended to use the Material3 [ScrollIndicator] which is
 *   provided by default. No scroll indicator is displayed if null is passed.
 * @param overscrollEffect the [OverscrollEffect] that will be used to render overscroll for this
 *   layout. This overscroll effect will be shared with all components within this ScreenScaffold
 *   such as [scrollIndicator] through [LocalOverscrollFactory]. If necessary, this behaviour can be
 *   disabled by passing overscrollEffect = null.
 * @param content The body content for this screen. The lambda receives a [PaddingValues] that
 *   should be applied to the content root via [androidx.compose.foundation.layout.padding] or
 *   contentPadding parameter when used with lists.
 */
@Composable
public fun ScreenScaffold(
    scrollState: LazyListState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = ScreenScaffoldDefaults.contentPadding,
    timeText: (@Composable () -> Unit)? = null,
    scrollIndicator: (@Composable BoxScope.() -> Unit)? = { ScrollIndicator(scrollState) },
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    content: @Composable BoxScope.(PaddingValues) -> Unit,
): Unit =
    ScreenScaffold(
        scrollInfoProvider = remember(scrollState) { ScrollInfoProvider(scrollState) },
        modifier = modifier,
        contentPadding = contentPadding,
        timeText = timeText,
        scrollIndicator = scrollIndicator,
        overscrollEffect = overscrollEffect,
        content = content,
    )

/**
 * [ScreenScaffold] is one of the Wear Material3 scaffold components.
 *
 * The scaffold components [AppScaffold] and [ScreenScaffold] lay out the structure of a screen and
 * coordinate transitions of the [ScrollIndicator] and [TimeText] components. [AppScaffold] should
 * be at the top of the composition and [ScreenScaffold] should be part of [AppScaffold]'s content.
 * When used in conjunction with a navigation component such as Navigation3's NavDisplay with
 * SwipeDismissableSceneStrategy or Navigation's SwipeDismissableNavHost, [AppScaffold] remains at
 * the top of the composition, whilst [ScreenScaffold] will be placed for each individual composable
 * route.
 *
 * On devices that support the system status bar, the system status bar overlay replaces
 * application-rendered [TimeText]. On devices that do not support the system status bar, this
 * scaffold automatically falls back to inheriting standard in-app [TimeText] from [AppScaffold].
 *
 * [ScreenScaffold] displays the [ScrollIndicator] at the center-end of the screen by default and
 * coordinates showing/hiding the system status bar (or [TimeText]) and [ScrollIndicator] according
 * to [scrollState]. Note that this version doesn't support a bottom button slot, for that use the
 * overload that takes [LazyListState] or the one that takes a [ScalingLazyListState].
 *
 * Example of using AppScaffold and ScreenScaffold:
 *
 * @sample androidx.wear.compose.material3.samples.ScaffoldSample
 *
 * ![ScaffoldSample Composite
 * Image](https://developer.android.com/wear/images/design/WearComposeM3_ScaffoldSample_CompositeImage.png)
 *
 * @param scrollState The scroll state for a Column, used to drive screen transitions such as system
 *   status bar (or [TimeText]) scroll away and showing/hiding [ScrollIndicator].
 * @param modifier The modifier for the screen scaffold.
 * @param contentPadding The padding to apply around the entire content. This contentPadding is then
 *   received by the [content] and should be consumed by using
 *   [androidx.compose.foundation.layout.padding] or contentPadding parameter of the lazy lists. To
 *   guarantee frame-0 inset stability when using [Modifier.suppressStatusBar], pass this padding to
 *   containers like TransformingLazyColumn or layout modifiers like `Modifier.padding`, rather than
 *   inspecting its values directly during composition via functions like calculateTopPadding.
 * @param scrollIndicator The [ScrollIndicator] to display on this screen, which is expected to be
 *   aligned to Center-End. It is recommended to use the Material3 [ScrollIndicator] which is
 *   provided by default. No scroll indicator is displayed if null is passed.
 * @param overscrollEffect the [OverscrollEffect] that will be used to render overscroll for this
 *   layout. This overscroll effect will be shared with all components within this ScreenScaffold
 *   such as [scrollIndicator] through [LocalOverscrollFactory]. If necessary, this behaviour can be
 *   disabled by passing overscrollEffect = null.
 * @param content The body content for this screen. The lambda receives a [PaddingValues] that
 *   should be applied to the content root via [androidx.compose.foundation.layout.padding] or
 *   contentPadding parameter when used with lists.
 */
@Composable
public fun ScreenScaffold(
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = ScreenScaffoldDefaults.contentPadding,
    scrollIndicator: (@Composable BoxScope.() -> Unit)? = { ScrollIndicator(scrollState) },
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    content: @Composable BoxScope.(PaddingValues) -> Unit,
): Unit =
    ScreenScaffold(
        scrollState = scrollState,
        modifier = modifier,
        contentPadding = contentPadding,
        timeText = null,
        scrollIndicator = scrollIndicator,
        overscrollEffect = overscrollEffect,
        content = content,
    )

/**
 * [ScreenScaffold] is one of the Wear Material3 scaffold components.
 *
 * The scaffold components [AppScaffold] and [ScreenScaffold] lay out the structure of a screen and
 * coordinate transitions of the [ScrollIndicator] and [TimeText] components. [AppScaffold] should
 * be at the top of the composition and [ScreenScaffold] should be part of [AppScaffold]'s content.
 * When used in conjunction with a navigation component such as Navigation3's NavDisplay with
 * SwipeDismissableSceneStrategy or Navigation's SwipeDismissableNavHost, [AppScaffold] remains at
 * the top of the composition, whilst [ScreenScaffold] will be placed for each individual composable
 * route.
 *
 * This overload supports passing a custom [timeText] or disabling the system status bar overlay for
 * this screen. For screens that do not require custom time text, use the overload without the
 * timeText parameter.
 *
 * [ScreenScaffold] displays the [ScrollIndicator] at the center-end of the screen by default and
 * coordinates showing/hiding the status bar (or [TimeText]) and [ScrollIndicator] according to
 * [scrollState]. Note that this version doesn't support a bottom button slot, for that use the
 * overload that takes [LazyListState] or the one that takes a [ScalingLazyListState].
 *
 * Example of using AppScaffold and ScreenScaffold:
 *
 * @sample androidx.wear.compose.material3.samples.ScaffoldSample
 *
 * ![ScaffoldSample Composite
 * Image](https://developer.android.com/wear/images/design/WearComposeM3_ScaffoldSample_CompositeImage.png)
 *
 * @param scrollState The scroll state for a Column, used to drive screen transitions such as status
 *   bar (or [TimeText]) scroll away and showing/hiding [ScrollIndicator].
 * @param modifier The modifier for the screen scaffold.
 * @param contentPadding The padding to apply around the entire content. This contentPadding is then
 *   received by the [content] and should be consumed by using
 *   [androidx.compose.foundation.layout.padding] or contentPadding parameter of the lazy lists. To
 *   guarantee frame-0 inset stability when using [Modifier.suppressStatusBar], pass this padding to
 *   containers like TransformingLazyColumn or layout modifiers like `Modifier.padding`, rather than
 *   inspecting its values directly during composition via functions like calculateTopPadding.
 * @param timeText The time text and status bar configuration for this screen:
 *     - `null` (default): inherits status bar mode and time text from [AppScaffold] or underlying
 *       screens.
 *     - Any custom composable: disables the system status bar overlay and renders this composable
 *       locally in place of the status bar.
 *
 * @param scrollIndicator The [ScrollIndicator] to display on this screen, which is expected to be
 *   aligned to Center-End. It is recommended to use the Material3 [ScrollIndicator] which is
 *   provided by default. No scroll indicator is displayed if null is passed.
 * @param overscrollEffect the [OverscrollEffect] that will be used to render overscroll for this
 *   layout. This overscroll effect will be shared with all components within this ScreenScaffold
 *   such as [scrollIndicator] through [LocalOverscrollFactory]. If necessary, this behaviour can be
 *   disabled by passing overscrollEffect = null.
 * @param content The body content for this screen. The lambda receives a [PaddingValues] that
 *   should be applied to the content root via [androidx.compose.foundation.layout.padding] or
 *   contentPadding parameter when used with lists.
 */
@Composable
public fun ScreenScaffold(
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = ScreenScaffoldDefaults.contentPadding,
    timeText: (@Composable () -> Unit)? = null,
    scrollIndicator: (@Composable BoxScope.() -> Unit)? = { ScrollIndicator(scrollState) },
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    content: @Composable BoxScope.(PaddingValues) -> Unit,
): Unit =
    ScreenScaffold(
        scrollInfoProvider = remember(scrollState) { ScrollInfoProvider(scrollState) },
        modifier = modifier,
        contentPadding = contentPadding,
        timeText = timeText,
        scrollIndicator = scrollIndicator,
        overscrollEffect = overscrollEffect,
        content = content,
    )

/**
 * [ScreenScaffold] is one of the Wear Material3 scaffold components.
 *
 * The scaffold components [AppScaffold] and [ScreenScaffold] lay out the structure of a screen and
 * coordinate transitions of the [ScrollIndicator] and [TimeText] components. [AppScaffold] should
 * be at the top of the composition and [ScreenScaffold] should be part of [AppScaffold]'s content.
 * When used in conjunction with a navigation component such as Navigation3's NavDisplay with
 * SwipeDismissableSceneStrategy or Navigation's SwipeDismissableNavHost, [AppScaffold] remains at
 * the top of the composition, whilst [ScreenScaffold] will be placed for each individual composable
 * route.
 *
 * On devices that support the system status bar, the system status bar overlay replaces
 * application-rendered [TimeText]. On devices that do not support the system status bar, this
 * scaffold automatically falls back to inheriting standard in-app [TimeText] from [AppScaffold].
 *
 * [ScreenScaffold] displays the [ScrollIndicator] at the center-end of the screen by default and
 * coordinates showing/hiding the system status bar (or [TimeText]), [ScrollIndicator] and the
 * bottom button according to a [scrollInfoProvider].
 *
 * This version of [ScreenScaffold] has a special slot for a button at the bottom, that grows and
 * shrinks to take the available space after the scrollable content. In this overload, both
 * edgeButton and scrollInfoProvider must be specified.
 *
 * @param scrollInfoProvider Provider for scroll information used to scroll away screen elements
 *   such as the system status bar (or [TimeText]) and coordinate showing/hiding the
 *   [ScrollIndicator].
 * @param edgeButton slot for an [EdgeButton] that takes the available space below a scrolling list.
 *   It will scale up and fade in when the user scrolls to the end of the list, and scale down and
 *   fade out as the user scrolls up.
 * @param modifier The modifier for the screen scaffold.
 * @param contentPadding The padding to apply around the entire content. This contentPadding is then
 *   received by the [content] and should be consumed by using
 *   [androidx.compose.foundation.layout.padding] or contentPadding parameter of the lazy lists. To
 *   guarantee frame-0 inset stability when using [Modifier.suppressStatusBar], pass this padding to
 *   containers like TransformingLazyColumn or layout modifiers like `Modifier.padding`, rather than
 *   inspecting its values directly during composition via functions like calculateTopPadding.
 *
 *   The bottom padding value is always ignored because we instead use [edgeButtonSpacing] to
 *   specify the gap between edge button and content - and the [EdgeButton] hugs the bottom of the
 *   screen.
 *
 * @param scrollIndicator The [ScrollIndicator] to display on this screen, which is expected to be
 *   aligned to Center-End. It is recommended to use the Material3 [ScrollIndicator] which is
 *   provided by default. No scroll indicator is displayed if null is passed.
 * @param edgeButtonSpacing The space between [EdgeButton] and the list content. This gap size could
 *   not be smaller than [ScreenScaffoldDefaults.EdgeButtonMinSpacing].
 * @param overscrollEffect the [OverscrollEffect] that will be used to render overscroll for this
 *   layout. This overscroll effect will be shared with all components within this ScreenScaffold
 *   such as [edgeButton] and [scrollIndicator] through [LocalOverscrollFactory]. If necessary, this
 *   behaviour can be disabled by passing overscrollEffect = null.
 * @param content The body content for this screen. The lambda receives a [PaddingValues] that
 *   should be applied to the content root via [androidx.compose.foundation.layout.padding] or
 *   contentPadding parameter when used with lists to properly offset the [EdgeButton].
 */
@Composable
public fun ScreenScaffold(
    scrollInfoProvider: ScrollInfoProvider,
    edgeButton: @Composable BoxScope.() -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = ScreenScaffoldDefaults.contentPadding,
    scrollIndicator: (@Composable BoxScope.() -> Unit)? = null,
    edgeButtonSpacing: Dp = ScreenScaffoldDefaults.EdgeButtonSpacing,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    content: @Composable BoxScope.(PaddingValues) -> Unit,
): Unit =
    ScreenScaffold(
        scrollInfoProvider = scrollInfoProvider,
        edgeButton = edgeButton,
        modifier = modifier,
        contentPadding = contentPadding,
        timeText = null,
        scrollIndicator = scrollIndicator,
        edgeButtonSpacing = edgeButtonSpacing,
        overscrollEffect = overscrollEffect,
        content = content,
    )

/**
 * [ScreenScaffold] is one of the Wear Material3 scaffold components.
 *
 * The scaffold components [AppScaffold] and [ScreenScaffold] lay out the structure of a screen and
 * coordinate transitions of the [ScrollIndicator] and [TimeText] components. [AppScaffold] should
 * be at the top of the composition and [ScreenScaffold] should be part of [AppScaffold]'s content.
 * When used in conjunction with a navigation component such as Navigation3's NavDisplay with
 * SwipeDismissableSceneStrategy or Navigation's SwipeDismissableNavHost, [AppScaffold] remains at
 * the top of the composition, whilst [ScreenScaffold] will be placed for each individual composable
 * route.
 *
 * This overload supports passing a custom [timeText] or disabling the system status bar overlay for
 * this screen. For screens that do not require custom time text, use the overload without the
 * timeText parameter.
 *
 * [ScreenScaffold] displays the [ScrollIndicator] at the center-end of the screen by default and
 * coordinates showing/hiding the status bar (or [TimeText]), [ScrollIndicator] and the bottom
 * button according to a [scrollInfoProvider].
 *
 * This version of [ScreenScaffold] has a special slot for a button at the bottom, that grows and
 * shrinks to take the available space after the scrollable content. In this overload, both
 * edgeButton and scrollInfoProvider must be specified.
 *
 * @param scrollInfoProvider Provider for scroll information used to scroll away screen elements
 *   such as the status bar (or [TimeText]) and coordinate showing/hiding the [ScrollIndicator].
 * @param edgeButton slot for an [EdgeButton] that takes the available space below a scrolling list.
 *   It will scale up and fade in when the user scrolls to the end of the list, and scale down and
 *   fade out as the user scrolls up.
 * @param modifier The modifier for the screen scaffold.
 * @param contentPadding The padding to apply around the entire content. This contentPadding is then
 *   received by the [content] and should be consumed by using
 *   [androidx.compose.foundation.layout.padding] or contentPadding parameter of the lazy lists. To
 *   guarantee frame-0 inset stability when using [Modifier.suppressStatusBar], pass this padding to
 *   containers like TransformingLazyColumn or layout modifiers like `Modifier.padding`, rather than
 *   inspecting its values directly during composition via functions like calculateTopPadding.
 *
 *   The bottom padding value is always ignored because we instead use [edgeButtonSpacing] to
 *   specify the gap between edge button and content - and the [EdgeButton] hugs the bottom of the
 *   screen.
 *
 * @param timeText The time text and status bar configuration for this screen:
 *     - `null` (default): inherits status bar mode and time text from [AppScaffold] or underlying
 *       screens.
 *     - Any custom composable: disables the system status bar overlay and renders this composable
 *       locally in place of the status bar.
 *
 * @param scrollIndicator The [ScrollIndicator] to display on this screen, which is expected to be
 *   aligned to Center-End. It is recommended to use the Material3 [ScrollIndicator] which is
 *   provided by default. No scroll indicator is displayed if null is passed.
 * @param edgeButtonSpacing The space between [EdgeButton] and the list content. This gap size could
 *   not be smaller than [ScreenScaffoldDefaults.EdgeButtonMinSpacing].
 * @param overscrollEffect the [OverscrollEffect] that will be used to render overscroll for this
 *   layout. This overscroll effect will be shared with all components within this ScreenScaffold
 *   such as [edgeButton] and [scrollIndicator] through [LocalOverscrollFactory]. If necessary, this
 *   behaviour can be disabled by passing overscrollEffect = null.
 * @param content The body content for this screen. The lambda receives a [PaddingValues] that
 *   should be applied to the content root via [androidx.compose.foundation.layout.padding] or
 *   contentPadding parameter when used with lists to properly offset the [EdgeButton].
 */
@Composable
public fun ScreenScaffold(
    scrollInfoProvider: ScrollInfoProvider,
    edgeButton: @Composable BoxScope.() -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = ScreenScaffoldDefaults.contentPadding,
    timeText: (@Composable () -> Unit)? = null,
    scrollIndicator: (@Composable BoxScope.() -> Unit)? = null,
    edgeButtonSpacing: Dp = ScreenScaffoldDefaults.EdgeButtonSpacing,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    content: @Composable BoxScope.(PaddingValues) -> Unit,
) {
    ScreenScaffold(
        modifier = modifier,
        contentPadding = contentPadding,
        timeText = timeText,
        scrollInfoProvider = scrollInfoProvider,
        scrollIndicator = scrollIndicator,
        overscrollEffect = overscrollEffect,
        content = { innerContentPadding ->
            ScreenScaffoldEdgeButtonContent(
                scrollInfoProvider = scrollInfoProvider,
                edgeButton = edgeButton,
                edgeButtonSpacing = edgeButtonSpacing,
                innerContentPadding = innerContentPadding,
                content = content,
            )
        },
    )
}

/**
 * [ScreenScaffold] is one of the Wear Material3 scaffold components.
 *
 * The scaffold components [AppScaffold] and [ScreenScaffold] lay out the structure of a screen and
 * coordinate transitions of the [ScrollIndicator] and [TimeText] components. [AppScaffold] should
 * be at the top of the composition and [ScreenScaffold] should be part of [AppScaffold]'s content.
 * When used in conjunction with a navigation component such as Navigation3's NavDisplay with
 * SwipeDismissableSceneStrategy or Navigation's SwipeDismissableNavHost, [AppScaffold] remains at
 * the top of the composition, whilst [ScreenScaffold] will be placed for each individual composable
 * route.
 *
 * On devices that support the system status bar, the system status bar overlay replaces
 * application-rendered [TimeText]. On devices that do not support the system status bar, this
 * scaffold automatically falls back to inheriting standard in-app [TimeText] from [AppScaffold].
 *
 * [ScreenScaffold] displays the [ScrollIndicator] at the center-end of the screen by default and
 * coordinates showing/hiding the system status bar (or [TimeText]) and [ScrollIndicator] according
 * to [scrollInfoProvider].
 *
 * Example of using AppScaffold and ScreenScaffold:
 *
 * @sample androidx.wear.compose.material3.samples.ScaffoldSample
 *
 * ![ScaffoldSample Composite
 * Image](https://developer.android.com/wear/images/design/WearComposeM3_ScaffoldSample_CompositeImage.png)
 *
 * @param modifier The modifier for the screen scaffold.
 * @param scrollInfoProvider Provider for scroll information used to scroll away screen elements
 *   such as the system status bar (or [TimeText]) and coordinate showing/hiding the
 *   [ScrollIndicator].
 * @param contentPadding The padding to apply around the entire content. This contentPadding is then
 *   received by the [content] and should be consumed by using
 *   [androidx.compose.foundation.layout.padding] or contentPadding parameter of the lazy lists. To
 *   guarantee frame-0 inset stability when using [Modifier.suppressStatusBar], pass this padding to
 *   containers like TransformingLazyColumn or layout modifiers like `Modifier.padding`, rather than
 *   inspecting its values directly during composition via functions like calculateTopPadding.
 * @param scrollIndicator The [ScrollIndicator] to display on this screen, which is expected to be
 *   aligned to Center-End. It is recommended to use the Material3 [ScrollIndicator] which is
 *   provided by default. No scroll indicator is displayed if null is passed.
 * @param overscrollEffect the [OverscrollEffect] that will be used to render overscroll for this
 *   layout. This overscroll effect will be shared with all components within this ScreenScaffold
 *   such as [scrollIndicator] through [LocalOverscrollFactory]. If necessary, this behaviour can be
 *   disabled by passing overscrollEffect = null.
 * @param content The body content for this screen. The lambda receives a [PaddingValues] that
 *   should be applied to the content root via [androidx.compose.foundation.layout.padding] or
 *   contentPadding parameter when used with lists.
 */
@Composable
public fun ScreenScaffold(
    modifier: Modifier = Modifier,
    scrollInfoProvider: ScrollInfoProvider? = null,
    contentPadding: PaddingValues = ScreenScaffoldDefaults.contentPadding,
    scrollIndicator: (@Composable BoxScope.() -> Unit)? = null,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    content: @Composable BoxScope.(PaddingValues) -> Unit,
): Unit =
    ScreenScaffold(
        modifier = modifier,
        scrollInfoProvider = scrollInfoProvider,
        contentPadding = contentPadding,
        timeText = null,
        scrollIndicator = scrollIndicator,
        overscrollEffect = overscrollEffect,
        content = content,
    )

/**
 * [ScreenScaffold] is one of the Wear Material3 scaffold components.
 *
 * The scaffold components [AppScaffold] and [ScreenScaffold] lay out the structure of a screen and
 * coordinate transitions of the [ScrollIndicator] and [TimeText] components. [AppScaffold] should
 * be at the top of the composition and [ScreenScaffold] should be part of [AppScaffold]'s content.
 * When used in conjunction with a navigation component such as Navigation3's NavDisplay with
 * SwipeDismissableSceneStrategy or Navigation's SwipeDismissableNavHost, [AppScaffold] remains at
 * the top of the composition, whilst [ScreenScaffold] will be placed for each individual composable
 * route.
 *
 * This overload supports passing a custom [timeText] or disabling the system status bar overlay for
 * this screen. For screens that do not require custom time text, use the overload without the
 * timeText parameter.
 *
 * [ScreenScaffold] displays the [ScrollIndicator] at the center-end of the screen by default and
 * coordinates showing/hiding the status bar (or [TimeText]) and [ScrollIndicator] according to
 * [scrollInfoProvider].
 *
 * Example of using AppScaffold and ScreenScaffold:
 *
 * @sample androidx.wear.compose.material3.samples.ScaffoldSample
 *
 * ![ScaffoldSample Composite
 * Image](https://developer.android.com/wear/images/design/WearComposeM3_ScaffoldSample_CompositeImage.png)
 *
 * @param modifier The modifier for the screen scaffold.
 * @param scrollInfoProvider Provider for scroll information used to scroll away screen elements
 *   such as the status bar (or [TimeText]) and coordinate showing/hiding the [ScrollIndicator].
 * @param contentPadding The padding to apply around the entire content. This contentPadding is then
 *   received by the [content] and should be consumed by using
 *   [androidx.compose.foundation.layout.padding] or contentPadding parameter of the lazy lists.
 * @param timeText The time text and status bar configuration for this screen:
 *     - `null` (default): inherits status bar mode and time text from [AppScaffold] or underlying
 *       screens.
 *     - Any custom composable: disables the system status bar overlay and renders this composable
 *       locally in place of the status bar.
 *
 * @param scrollIndicator The [ScrollIndicator] to display on this screen, which is expected to be
 *   aligned to Center-End. It is recommended to use the Material3 [ScrollIndicator] which is
 *   provided by default. No scroll indicator is displayed if null is passed.
 * @param overscrollEffect the [OverscrollEffect] that will be used to render overscroll for this
 *   layout. This overscroll effect will be shared with all components within this ScreenScaffold
 *   such as [scrollIndicator] through [LocalOverscrollFactory]. If necessary, this behaviour can be
 *   disabled by passing overscrollEffect = null.
 * @param content The body content for this screen. The lambda receives a [PaddingValues] that
 *   should be applied to the content root via [androidx.compose.foundation.layout.padding] or
 *   contentPadding parameter when used with lists.
 */
@Composable
public fun ScreenScaffold(
    modifier: Modifier = Modifier,
    scrollInfoProvider: ScrollInfoProvider? = null,
    contentPadding: PaddingValues = ScreenScaffoldDefaults.contentPadding,
    timeText: (@Composable () -> Unit)? = null,
    scrollIndicator: (@Composable BoxScope.() -> Unit)? = null,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    content: @Composable BoxScope.(PaddingValues) -> Unit,
): Unit {
    val statusBarState =
        rememberStatusBarState(
            timeText = timeText,
            unsuppressedStatusBarMode =
                if (timeText != null) StatusBarMode.Disabled else StatusBarMode.Inherit,
        )
    val showStatusBarState = statusBarState.showStatusBar
    val scrollInfoProviderState = rememberUpdatedState(scrollInfoProvider)
    val scaffoldState = resolveScaffoldState(scrollInfoProviderState)

    scaffoldState.ScreenContentRegistration(
        timeText = statusBarState.timeText,
        scrollInfoProvider = scrollInfoProviderState,
    )
    scaffoldState.StatusBarRegistration(statusBarState)

    // Resolve the system status bar top inset boundaries.
    // Keep baseInsets unconditional during composition so that showStatusBarState.value is not read
    // eagerly during Step 1 (Composition). finalContentPadding.calculateTopPadding() evaluates
    // showStatusBarState.value during Step 3 (Measure & Layout), by which time onAttach() has
    // already executed and updated suppressionCount.
    val baseInsets = WindowInsets.statusBarsIgnoringVisibility
    val safeInsets = remember(baseInsets) { MutableWindowInsets(baseInsets) }
    val localDensity = LocalDensity.current

    val finalContentPadding =
        remember(contentPadding, safeInsets, localDensity, showStatusBarState) {
            ScreenScaffoldPaddingValues(
                contentPadding = contentPadding,
                safeInsets = safeInsets,
                density = localDensity,
                showStatusBarState = showStatusBarState,
            )
        }

    CompositionLocalProvider(
        LocalStatusBarState provides statusBarState,
        LocalScaffoldState provides scaffoldState,
    ) {
        WrapWithOverscrollFactoryIfRequired(overscrollEffect) {
            Box(statusBarState.coordinatorModifier.then(modifier).fillMaxSize()) {
                Box(
                    modifier =
                        Modifier.overscroll(overscrollEffect).onConsumedWindowInsetsChanged {
                            consumed ->
                            safeInsets.insets = baseInsets.exclude(consumed)
                        }
                ) {
                    content(finalContentPadding)
                }

                scrollInfoProvider?.let {
                    AnimatedIndicator(
                        isVisible = {
                            ((scaffoldState.screenStage.value != ScreenStage.Idle) ||
                                scaffoldState.keepIndicatorVisible.value) &&
                                scrollInfoProvider.isScrollable
                        },
                        modifier = Modifier.align(Alignment.CenterEnd),
                        content = scrollIndicator,
                    )
                } ?: scrollIndicator?.let { it() }
            }
        }
    }
}

/** Contains the default values used by [ScreenScaffold] */
public object ScreenScaffoldDefaults {

    /** The default space between [EdgeButton] and list content in [ScreenScaffold]. */
    public val EdgeButtonSpacing: Dp = 16.dp

    /** The minimum space between [EdgeButton] and list content in [ScreenScaffold]. */
    public val EdgeButtonMinSpacing: Dp = EdgeButtonVerticalPadding

    /** Default contentPadding added to the [ScreenScaffold]. */
    public val contentPadding: PaddingValues
        @Composable
        get() =
            PaddingValues(
                horizontal = PaddingDefaults.horizontalContentPadding(),
                vertical = PaddingDefaults.verticalContentPadding(),
            )
}

/**
 * A [WindowInsets] whose values can change without changing the instance. This is useful to avoid
 * recomposition when [WindowInsets] can change.
 *
 * Copied from [androidx.compose.foundation.layout.MutableWindowInsets] in
 * `compose/foundation/foundation-layout/src/commonMain/kotlin/androidx/compose/foundation/layout/WindowInsets.kt`
 * to avoid using the experimental `@ExperimentalLayoutApi` API from `compose.foundation.layout`.
 */
private class MutableWindowInsets(initialInsets: WindowInsets = WindowInsets(0, 0, 0, 0)) :
    WindowInsets {
    /**
     * The [WindowInsets] that are used for [left][getLeft], [top][getTop], [right][getRight], and
     * [bottom][getBottom] values.
     */
    var insets: WindowInsets by mutableStateOf(initialInsets)

    override fun getLeft(density: Density, layoutDirection: LayoutDirection): Int =
        insets.getLeft(density, layoutDirection)

    override fun getTop(density: Density): Int = insets.getTop(density)

    override fun getRight(density: Density, layoutDirection: LayoutDirection): Int =
        insets.getRight(density, layoutDirection)

    override fun getBottom(density: Density): Int = insets.getBottom(density)
}

@Stable
private class ScreenScaffoldPaddingValues(
    private val contentPadding: PaddingValues,
    private val safeInsets: WindowInsets,
    private val density: Density,
    private val showStatusBarState: State<Boolean>,
) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp =
        contentPadding.calculateLeftPadding(layoutDirection)

    override fun calculateTopPadding(): Dp {
        val computedStatusBarTopPadding =
            if (showStatusBarState.value) {
                with(density) { safeInsets.getTop(this).toDp() }
            } else {
                0.dp
            }
        return maxOf(computedStatusBarTopPadding, contentPadding.calculateTopPadding())
    }

    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp =
        contentPadding.calculateRightPadding(layoutDirection)

    override fun calculateBottomPadding(): Dp = contentPadding.calculateBottomPadding()

    override fun toString(): String =
        "ScreenScaffoldPaddingValues(contentPadding=$contentPadding, safeInsets=$safeInsets, " +
            "density=$density, showStatusBarState=$showStatusBarState)"

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ScreenScaffoldPaddingValues) return false
        return contentPadding == other.contentPadding &&
            safeInsets == other.safeInsets &&
            density == other.density &&
            showStatusBarState == other.showStatusBarState
    }

    override fun hashCode(): Int {
        var result = contentPadding.hashCode()
        result = 31 * result + safeInsets.hashCode()
        result = 31 * result + density.hashCode()
        result = 31 * result + showStatusBarState.hashCode()
        return result
    }
}
