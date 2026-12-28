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

@file:Suppress("DEPRECATION") // b/552879150

package androidx.compose.material3

import androidx.annotation.FloatRange
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideIn
import androidx.compose.animation.slideOut
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.onConsumedWindowInsetsChanged
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.SearchBarDefaults.InputField
import androidx.compose.material3.SearchBarDefaults.InputFieldHeight
import androidx.compose.material3.SearchBarDefaults.inputFieldColors
import androidx.compose.material3.SearchBarState.Companion.Saver
import androidx.compose.material3.internal.BackEventCompat
import androidx.compose.material3.internal.BackEventProgress
import androidx.compose.material3.internal.BackHandler
import androidx.compose.material3.internal.BasicEdgeToEdgeDialog
import androidx.compose.material3.internal.MutableWindowInsets
import androidx.compose.material3.internal.PredictiveBack
import androidx.compose.material3.internal.PredictiveBackHandler
import androidx.compose.material3.internal.PredictiveBackState
import androidx.compose.material3.internal.Strings
import androidx.compose.material3.internal.SwipeEdge
import androidx.compose.material3.internal.getString
import androidx.compose.material3.internal.systemBarsForVisualComponents
import androidx.compose.material3.internal.textFieldBackground
import androidx.compose.material3.tokens.AppBarTokens
import androidx.compose.material3.tokens.ElevationTokens
import androidx.compose.material3.tokens.FilledTextFieldTokens
import androidx.compose.material3.tokens.MotionSchemeKeyTokens
import androidx.compose.material3.tokens.MotionTokens
import androidx.compose.material3.tokens.ScrimTokens
import androidx.compose.material3.tokens.SearchBarTokens
import androidx.compose.material3.tokens.SearchViewTokens
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.annotation.FrequentlyChangingValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.Ref
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.isUnspecified
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.round
import androidx.compose.ui.util.fastFirst
import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastMap
import androidx.compose.ui.util.fastMaxOfOrNull
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import kotlin.DeprecationLevel.HIDDEN
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.absoluteValue
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * [Material Design search](https://m3.material.io/components/search/overview)
 *
 * A search bar represents a field that allows users to enter a keyword or phrase and get relevant
 * information. It can be used as a way to navigate through an app via search queries.
 *
 * ![Search bar
 * image](https://developer.android.com/images/reference/androidx/compose/material3/search-bar.png)
 *
 * The [SearchBar] component represents a search bar in the collapsed state. It should be used in
 * conjunction with an [ExpandedFullScreenSearchBar] or [ExpandedDockedSearchBar] to display search
 * results when expanded.
 *
 * @sample androidx.compose.material3.samples.SimpleSearchBarSample
 * @param state the state of the search bar. This state should also be passed to the [inputField]
 *   and the expanded search bar.
 * @param inputField the input field of this search bar that allows entering a query, typically a
 *   [SearchBarDefaults.InputField].
 * @param modifier the [Modifier] to be applied to this search bar when collapsed.
 * @param shape the shape of this search bar when collapsed.
 * @param colors [SearchBarColors] that will be used to resolve the colors used for this search bar
 *   in different states. See [SearchBarDefaults.colors].
 * @param tonalElevation when [SearchBarColors.containerColor] is [ColorScheme.surface], a
 *   translucent primary color overlay is applied on top of the container. A higher tonal elevation
 *   value will result in a darker color in light theme and lighter color in dark theme. See also:
 *   [Surface].
 * @param shadowElevation the elevation for the shadow below this search bar.
 */
@Suppress("ComposableLambdaParameterNaming", "ComposableLambdaParameterPosition")
@Composable
public fun SearchBar(
    state: SearchBarState,
    inputField: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = SearchBarDefaults.inputFieldShape,
    colors: SearchBarColors = SearchBarDefaults.colors(),
    tonalElevation: Dp = SearchBarDefaults.TonalElevation,
    shadowElevation: Dp = SearchBarDefaults.ShadowElevation,
) {
    SearchBarImpl(
        state = state,
        inputField = inputField,
        modifier = modifier,
        shape = shape,
        containerColor = colors.containerColor,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
    )
}

@Suppress("ComposableLambdaParameterNaming", "ComposableLambdaParameterPosition")
@Composable
private fun SearchBarImpl(
    state: SearchBarState,
    inputField: @Composable () -> Unit,
    modifier: Modifier,
    shape: Shape,
    containerColor: Color,
    tonalElevation: Dp,
    shadowElevation: Dp,
) {
    DisableSoftKeyboard {
        Surface(
            modifier =
                modifier.onGloballyPositioned {
                    state.collapsedCoords = it
                    state.collapsedPosition = it.positionInWindow().round()
                    state.collapsedSize = it.size
                },
            shape = shape,
            color = containerColor,
            contentColor = contentColorFor(containerColor),
            tonalElevation = tonalElevation,
            shadowElevation = shadowElevation,
            content = inputField,
        )
    }
}

/**
 * [Material Design search](https://m3.material.io/components/search/overview)
 *
 * A search bar represents a field that allows users to enter a keyword or phrase and get relevant
 * information. It can be used as a way to navigate through an app via search queries.
 *
 * ![Search bar
 * image](https://developer.android.com/images/reference/androidx/compose/material3/search-bar.png)
 *
 * A [TopSearchBar] is a [SearchBar] with additional handling for top app bar behavior, such as
 * window insets and scrolling. Using a [TopSearchBar] as the top bar of a [Scaffold] ensures that
 * the search bar remains at the top of the screen. Like with [SearchBar], [TopSearchBar] should be
 * used in conjunction with an [ExpandedFullScreenSearchBar] or [ExpandedDockedSearchBar] to display
 * search results when expanded.
 *
 * @sample androidx.compose.material3.samples.FullScreenSearchBarScaffoldSample
 * @sample androidx.compose.material3.samples.DockedSearchBarScaffoldSample
 * @param state the state of the search bar. This state should also be passed to the [inputField]
 *   and the expanded search bar.
 * @param inputField the input field of this search bar that allows entering a query, typically a
 *   [SearchBarDefaults.InputField].
 * @param modifier the [Modifier] to be applied to this search bar when collapsed.
 * @param shape the shape of this search bar when collapsed.
 * @param colors [SearchBarColors] that will be used to resolve the colors used for this search bar
 *   in different states. See [SearchBarDefaults.colors].
 * @param tonalElevation when [SearchBarColors.containerColor] is [ColorScheme.surface], a
 *   translucent primary color overlay is applied on top of the container. A higher tonal elevation
 *   value will result in a darker color in light theme and lighter color in dark theme. See also:
 *   [Surface].
 * @param shadowElevation the elevation for the shadow below this search bar.
 * @param windowInsets the window insets that the search bar will respect when collapsed.
 * @param scrollBehavior a [SearchBarScrollBehavior] which works in conjunction with a scrolled
 *   content to change the search bar appearance as the content scrolls. If null, the search bar
 *   will not automatically react to scrolling.
 */
@Deprecated(message = "Renamed to `SearchTopAppBar`")
@Suppress("ComposableLambdaParameterNaming", "ComposableLambdaParameterPosition")
@ExperimentalMaterial3Api
@Composable
public fun TopSearchBar(
    state: SearchBarState,
    inputField: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = SearchBarDefaults.inputFieldShape,
    colors: SearchBarColors = SearchBarDefaults.colors(),
    tonalElevation: Dp = SearchBarDefaults.TonalElevation,
    shadowElevation: Dp = SearchBarDefaults.ShadowElevation,
    windowInsets: WindowInsets = SearchBarDefaults.windowInsets,
    scrollBehavior: SearchBarScrollBehavior? = null,
) {
    SearchTopAppBar(
        state = state,
        inputField = inputField,
        modifier = modifier,
        shape = shape,
        colors =
            SearchBarDefaults.searchTopAppBarColors(
                searchBarColors = colors,
                scrolledSearchBarContainerColor = Color.Unspecified,
                appBarContainerColor = Color.Transparent,
                scrolledAppBarContainerColor = Color.Unspecified,
            ),
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        windowInsets = windowInsets,
        scrollBehavior = scrollBehavior,
    )
}

/**
 * [Material Design search](https://m3.material.io/components/search/overview)
 *
 * Displays a [SearchBar] in a top app bar with navigation, actions, insets, and scrolling.
 *
 * ![Search bar
 * image](https://developer.android.com/images/reference/androidx/compose/material3/search-bar.png)
 *
 * Using a `SearchTopAppBar` as the top bar of a [Scaffold] keeps the search bar anchored at the top
 * of the screen. Like with [SearchBar], pair `SearchTopAppBar` with an
 * [ExpandedFullScreenSearchBar] or [ExpandedDockedSearchBar] to display search results when
 * expanded.
 *
 * @sample androidx.compose.material3.samples.FullScreenSearchBarScaffoldSample
 * @sample androidx.compose.material3.samples.DockedSearchBarScaffoldSample
 * @param state the state of the search bar. This state should also be passed to the [inputField]
 *   and the expanded search bar.
 * @param inputField the input field of this search bar that allows entering a query, typically a
 *   [SearchBarDefaults.InputField].
 * @param modifier the [Modifier] to be applied to this search bar when collapsed.
 * @param navigationIcon the icon displayed at the start of the app bar before the search bar. This
 *   should typically be an [IconButton] or [IconToggleButton].
 * @param actions the icons displayed at the end of the app bar after the search bar. This should
 *   typically be [IconButton]s. The default layout here is a [Row], so icons inside will be placed
 *   horizontally.
 * @param shape the shape of this search bar when collapsed.
 * @param colors [SearchTopAppBarColors] that will be used to resolve the colors used for this app
 *   bar and its search bar. See [SearchBarDefaults.searchTopAppBarColors].
 * @param tonalElevation when [SearchBarColors.containerColor] is [ColorScheme.surface], a
 *   translucent primary color overlay is applied on top of the container. A higher tonal elevation
 *   value will result in a darker color in light theme and lighter color in dark theme. See also:
 *   [Surface].
 * @param shadowElevation the elevation for the shadow below this search bar.
 * @param contentPadding the spacing values to apply internally between the container and the
 *   content.
 * @param windowInsets the window insets that the search bar will respect when collapsed.
 * @param scrollBehavior a [SearchBarScrollBehavior] which works in conjunction with a scrolled
 *   content to change the search bar appearance as the content scrolls. If null, the search bar
 *   will not automatically react to scrolling.
 * @param searchBarHorizontalAlignment horizontal alignment of the search bar within the space
 *   between [navigationIcon] and [actions]. This has no visible effect while the search bar fills
 *   the available space.
 * @param searchBarWidth [SearchBarWidth] policy that controls the width of the search bar
 *   container. Defaults to [SearchBarWidth.Bounded], which constrains width between 360.dp and
 *   720.dp. Use [SearchBarWidth.adaptive] for adaptive Material 3 sizing. With
 *   [SearchBarWidth.adaptive], the [inputField] is measured at the resulting fixed width, so width
 *   modifiers set on the input field itself are ignored.
 */
@Suppress("ComposableLambdaParameterNaming", "ComposableLambdaParameterPosition")
@ExperimentalMaterial3Api
@Composable
public fun SearchTopAppBar(
    state: SearchBarState,
    inputField: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable (() -> Unit)? = null,
    actions: @Composable (RowScope.() -> Unit)? = null,
    shape: Shape = SearchBarDefaults.inputFieldShape,
    colors: SearchTopAppBarColors = SearchBarDefaults.searchTopAppBarColors(),
    tonalElevation: Dp = SearchBarDefaults.TonalElevation,
    shadowElevation: Dp = SearchBarDefaults.ShadowElevation,
    contentPadding: PaddingValues = SearchBarDefaults.AppBarContentPadding,
    windowInsets: WindowInsets = SearchBarDefaults.windowInsets,
    scrollBehavior: SearchBarScrollBehavior? = null,
    searchBarHorizontalAlignment: Alignment.Horizontal = Alignment.CenterHorizontally,
    searchBarWidth: SearchBarWidth = SearchBarWidth.Bounded,
) {
    SearchTopAppBarImpl(
        state = state,
        inputField = inputField,
        modifier = modifier,
        navigationIcon = navigationIcon,
        actions = actions,
        shape = shape,
        searchBarContainerColor = colors.searchBarColors.containerColor,
        scrolledSearchBarContainerColor = colors.scrolledSearchBarContainerColor,
        appBarContainerColor = colors.appBarContainerColor,
        scrolledAppBarContainerColor = colors.scrolledAppBarContainerColor,
        appBarNavigationIconColor = colors.appBarNavigationIconColor,
        appBarActionIconColor = colors.appBarActionIconColor,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        contentPadding = contentPadding,
        windowInsets = windowInsets,
        scrollBehavior = scrollBehavior,
        searchBarHorizontalAlignment = searchBarHorizontalAlignment,
        searchBarWidth = searchBarWidth,
    )
}

@Deprecated(
    message = "Renamed to `SearchTopAppBar`. Migrate custom colors to `SearchTopAppBarColors`."
)
@Suppress("ComposableLambdaParameterNaming", "ComposableLambdaParameterPosition", "DEPRECATION")
@ExperimentalMaterial3Api
@Composable
public fun AppBarWithSearch(
    state: SearchBarState,
    inputField: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable (() -> Unit)? = null,
    actions: @Composable (RowScope.() -> Unit)? = null,
    shape: Shape = SearchBarDefaults.inputFieldShape,
    colors: AppBarWithSearchColors = SearchBarDefaults.appBarWithSearchColors(),
    tonalElevation: Dp = SearchBarDefaults.TonalElevation,
    shadowElevation: Dp = SearchBarDefaults.ShadowElevation,
    contentPadding: PaddingValues = SearchBarDefaults.AppBarContentPadding,
    windowInsets: WindowInsets = SearchBarDefaults.windowInsets,
    scrollBehavior: SearchBarScrollBehavior? = null,
) {
    SearchTopAppBarImpl(
        state = state,
        inputField = inputField,
        modifier = modifier,
        navigationIcon = navigationIcon,
        actions = actions,
        shape = shape,
        searchBarContainerColor = colors.searchBarColors.containerColor,
        scrolledSearchBarContainerColor = colors.scrolledSearchBarContainerColor,
        appBarContainerColor = colors.appBarContainerColor,
        scrolledAppBarContainerColor = colors.scrolledAppBarContainerColor,
        appBarNavigationIconColor = colors.appBarNavigationIconColor,
        appBarActionIconColor = colors.appBarActionIconColor,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        contentPadding = contentPadding,
        windowInsets = windowInsets,
        scrollBehavior = scrollBehavior,
        searchBarHorizontalAlignment = Alignment.CenterHorizontally,
        searchBarWidth = SearchBarWidth.Bounded,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ComposableLambdaParameterNaming", "ComposableLambdaParameterPosition")
@Composable
private fun SearchTopAppBarImpl(
    state: SearchBarState,
    inputField: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable (() -> Unit)?,
    actions: @Composable (RowScope.() -> Unit)?,
    shape: Shape,
    searchBarContainerColor: Color,
    scrolledSearchBarContainerColor: Color,
    appBarContainerColor: Color,
    scrolledAppBarContainerColor: Color,
    appBarNavigationIconColor: Color,
    appBarActionIconColor: Color,
    tonalElevation: Dp,
    shadowElevation: Dp,
    contentPadding: PaddingValues,
    windowInsets: WindowInsets,
    scrollBehavior: SearchBarScrollBehavior?,
    searchBarHorizontalAlignment: Alignment.Horizontal,
    searchBarWidth: SearchBarWidth,
) {
    if (
        !ComposeMaterial3Flags.isDockedSearchBarMatchCollapsedWidthEnabled &&
            searchBarWidth.isAdaptive
    ) {
        DisposableEffect(state) {
            state.isAdaptiveWidth = true
            onDispose { state.isAdaptiveWidth = false }
        }
    }
    // TODO Load the motionScheme tokens from the component tokens file
    val animationSpec = MotionSchemeKeyTokens.DefaultEffects

    val isContainerTransparent =
        remember(appBarContainerColor) { appBarContainerColor == Color.Transparent }

    val (targetAppBarContainerColor, targetSearchBarContainerColor) =
        remember(
                appBarContainerColor,
                scrolledAppBarContainerColor,
                searchBarContainerColor,
                scrolledSearchBarContainerColor,
                scrollBehavior,
            ) {
                derivedStateOf {
                    val overlappingFraction = scrollBehavior?.scrollState?.overlappedFraction ?: 0f
                    val colorTransitionFraction = if (overlappingFraction > 0.01f) 1f else 0f
                    Pair(
                        getAppBarContainerColor(
                            colorTransitionFraction,
                            appBarContainerColor,
                            scrolledAppBarContainerColor,
                        ),
                        getSearchBarContainerColor(
                            colorTransitionFraction,
                            searchBarContainerColor,
                            scrolledSearchBarContainerColor,
                        ),
                    )
                }
            }
            .value

    val appBarContainerColor by
        animateColorAsState(targetAppBarContainerColor, animationSpec = animationSpec.value())

    val searchBarContainerColor by
        remember(targetSearchBarContainerColor) { mutableStateOf(targetSearchBarContainerColor) }

    val blockPointerInput =
        targetAppBarContainerColor != Color.Unspecified && targetAppBarContainerColor.alpha > 0f

    val appBarDragModifier: Modifier
    val contentScrollModifier: Modifier
    if (blockPointerInput && scrollBehavior is BaseEnterAlwaysSearchBarScrollBehavior) {
        appBarDragModifier = scrollBehavior.dragModifier
        contentScrollModifier = scrollBehavior.contentScrollModifier
    } else {
        appBarDragModifier = Modifier
        contentScrollModifier = scrollBehavior?.searchBarScrollBehaviorModifier ?: Modifier
    }

    Surface(
        backgroundColor = { appBarContainerColor },
        modifier =
            modifier
                .fillMaxWidth()
                .then(appBarDragModifier)
                .semantics { isTraversalGroup = true }
                .then(if (blockPointerInput) Modifier.pointerInput(Unit) {} else Modifier),
        tonalElevation = if (!isContainerTransparent) tonalElevation else 0.dp,
        shadowElevation = if (!isContainerTransparent) shadowElevation else 0.dp,
    ) {
        Layout(
            modifier = Modifier.windowInsetsPadding(windowInsets),
            measurePolicy = SearchTopAppBarContentMeasurePolicy,
            content = {
                Row(
                    modifier = contentScrollModifier.padding(contentPadding),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    navigationIcon?.let {
                        Box(Modifier.padding(start = SearchTopAppBarHorizontalPadding)) {
                            CompositionLocalProvider(
                                LocalContentColor provides appBarNavigationIconColor,
                                content = it,
                            )
                        }
                    }
                    val searchBarAlignment =
                        remember(searchBarHorizontalAlignment) {
                            searchBarHorizontalAlignment + Alignment.CenterVertically
                        }
                    Box(
                        modifier =
                            Modifier.weight(1f).graphicsLayer {
                                // Keep the collapsed bar visible until the full-screen dialog has
                                // drawn its first frame to prevent flickering, then hide it so it
                                // cannot peek out or show through while expanding or collapsing.
                                val isVisible =
                                    !state.expandsToFullScreen ||
                                        !state.isExpanded ||
                                        !state.isFullScreenDialogDrawn
                                alpha = if (isVisible) 1f else 0f
                            }
                    ) {
                        SearchBarImpl(
                            state = state,
                            inputField = inputField,
                            modifier =
                                Modifier.padding(
                                        horizontal = SearchBarAsTopBarPadding,
                                        vertical = SearchTopAppBarVerticalPadding,
                                    )
                                    .appBarSearchBarWidth(searchBarWidth)
                                    .align(searchBarAlignment),
                            shape = shape,
                            containerColor = searchBarContainerColor,
                            tonalElevation = if (isContainerTransparent) tonalElevation else 0.dp,
                            shadowElevation = if (isContainerTransparent) shadowElevation else 0.dp,
                        )
                    }
                    actions?.let {
                        // Wrap the given action icons in a Row.
                        val actionsRow =
                            @Composable {
                                Row(
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically,
                                    content = it,
                                )
                            }
                        Box(Modifier.padding(end = SearchTopAppBarHorizontalPadding)) {
                            CompositionLocalProvider(
                                LocalContentColor provides appBarActionIconColor,
                                content = actionsRow,
                            )
                        }
                    }
                }
            },
        )
    }
}

private val SearchTopAppBarContentMeasurePolicy = MeasurePolicy { measurables, constraints ->
    val placeable = measurables[0].measure(constraints)
    layout(placeable.width, placeable.height) {
        if (placeable.height > 0) {
            placeable.place(0, 0)
        }
    }
}

/**
 * [ExpandedFullScreenContainedSearchBar] represents a search bar that is currently expanding or in
 * the expanded state, showing search results, preserving the collapsed shape of the [inputField]
 * without divider. This component is displayed in a new full-screen dialog. If this expansion
 * behavior is undesirable, for example on medium or large screens such as tablets,
 * [ExpandedDockedSearchBar] can be used instead.
 *
 * @sample androidx.compose.material3.samples.FullScreenSearchBarScaffoldSample
 * @param state the state of the search bar. This state should also be passed to the [inputField]
 *   and the collapsed search bar.
 * @param inputField the input field of this search bar that allows entering a query, typically a
 *   [SearchBarDefaults.InputField].
 * @param modifier the [Modifier] to be applied to this expanded search bar.
 * @param collapsedShape the shape of the search bar when it is collapsed. When fully expanded, the
 *   shape will always be [SearchBarDefaults.fullScreenShape].
 * @param colors [SearchBarColors] that will be used to resolve the colors used for this search bar
 *   in different states. See [SearchBarDefaults.containedColors].
 * @param tonalElevation when [SearchBarColors.containerColor] is [ColorScheme.surface], a
 *   translucent primary color overlay is applied on top of the container. A higher tonal elevation
 *   value will result in a darker color in light theme and lighter color in dark theme. See also:
 *   [Surface].
 * @param shadowElevation the elevation for the shadow below this search bar.
 * @param windowInsets the window insets that this search bar will respect when expanded.
 * @param properties the platform-specific properties to configure the dialog's behavior. Any
 *   properties which limit the dialog's size (e.g. [DialogProperties.usePlatformDefaultWidth]) are
 *   ignored.
 * @param content the content of this search bar to display search results below the [inputField].
 *
 * @material3expressive
 */
@Composable
public fun ExpandedFullScreenContainedSearchBar(
    state: SearchBarState,
    inputField: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    collapsedShape: Shape = SearchBarDefaults.inputFieldShape,
    colors: SearchBarColors = SearchBarDefaults.containedColors(state = state),
    tonalElevation: Dp = SearchBarDefaults.TonalElevation,
    shadowElevation: Dp = SearchBarDefaults.ShadowElevation,
    windowInsets: @Composable () -> WindowInsets = { SearchBarDefaults.fullScreenWindowInsets },
    properties: DialogProperties = DialogProperties(),
    content: @Composable ColumnScope.() -> Unit,
) {
    state.expandsToFullScreen = true
    ExpandedFullScreenSearchBarImpl(state = state, properties = properties) {
        focusRequester,
        predictiveBackState ->
        FullScreenSearchBarLayout(
            state = state,
            predictiveBackState = predictiveBackState,
            inputField = {
                Box(
                    modifier = Modifier.focusRequester(focusRequester),
                    propagateMinConstraints = true,
                ) {
                    inputField()
                }
            },
            inputFieldPadding = PaddingValues(horizontal = FullScreenExpandedHorizontalPadding),
            modifier = modifier,
            collapsedShape = collapsedShape,
            containerColor = colors.containerColor,
            tonalElevation = tonalElevation,
            shadowElevation = shadowElevation,
            windowInsets = windowInsets(),
            isContained = true,
            content = content,
        )
    }
}

/**
 * [ExpandedFullScreenSearchBar] represents a search bar that is currently expanding or in the
 * expanded state, showing search results. This component is displayed in a new full-screen dialog.
 * If this expansion behavior is undesirable, for example on medium or large screens such as
 * tablets, [ExpandedDockedSearchBar] can be used instead.
 *
 * @sample androidx.compose.material3.samples.FullScreenSearchBarScaffoldSample
 * @param state the state of the search bar. This state should also be passed to the [inputField]
 *   and the collapsed search bar.
 * @param inputField the input field of this search bar that allows entering a query, typically a
 *   [SearchBarDefaults.InputField].
 * @param modifier the [Modifier] to be applied to this expanded search bar.
 * @param collapsedShape the shape of the search bar when it is collapsed. When fully expanded, the
 *   shape will always be [SearchBarDefaults.fullScreenShape].
 * @param colors [SearchBarColors] that will be used to resolve the colors used for this search bar
 *   in different states. See [SearchBarDefaults.colors].
 * @param tonalElevation when [SearchBarColors.containerColor] is [ColorScheme.surface], a
 *   translucent primary color overlay is applied on top of the container. A higher tonal elevation
 *   value will result in a darker color in light theme and lighter color in dark theme. See also:
 *   [Surface].
 * @param shadowElevation the elevation for the shadow below this search bar.
 * @param windowInsets the window insets that this search bar will respect when expanded.
 * @param properties the platform-specific properties to configure the dialog's behavior. Any
 *   properties which limit the dialog's size (e.g. [DialogProperties.usePlatformDefaultWidth]) are
 *   ignored.
 * @param content the content of this search bar to display search results below the [inputField].
 */
@Composable
public fun ExpandedFullScreenSearchBar(
    state: SearchBarState,
    inputField: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    collapsedShape: Shape = SearchBarDefaults.inputFieldShape,
    colors: SearchBarColors = SearchBarDefaults.colors(),
    tonalElevation: Dp = SearchBarDefaults.TonalElevation,
    shadowElevation: Dp = SearchBarDefaults.ShadowElevation,
    windowInsets: @Composable () -> WindowInsets = { SearchBarDefaults.fullScreenWindowInsets },
    properties: DialogProperties = DialogProperties(),
    content: @Composable ColumnScope.() -> Unit,
) {
    state.expandsToFullScreen = true
    ExpandedFullScreenSearchBarImpl(state = state, properties = properties) {
        focusRequester,
        predictiveBackState ->
        FullScreenSearchBarLayout(
            state = state,
            predictiveBackState = predictiveBackState,
            inputField = {
                Box(
                    modifier = Modifier.focusRequester(focusRequester),
                    propagateMinConstraints = true,
                ) {
                    inputField()
                }
            },
            inputFieldPadding = PaddingValues(),
            modifier = modifier,
            collapsedShape = collapsedShape,
            containerColor = colors.containerColor,
            tonalElevation = tonalElevation,
            shadowElevation = shadowElevation,
            windowInsets = windowInsets(),
            isContained = false,
            content = {
                HorizontalDivider(color = colors.dividerColor)
                content()
            },
        )
    }
}

@Composable
private fun ExpandedFullScreenSearchBarImpl(
    state: SearchBarState,
    properties: DialogProperties = DialogProperties(),
    content: @Composable (FocusRequester, PredictiveBackState) -> Unit,
) {
    if (!state.isExpanded) return

    val coroutineScope = rememberCoroutineScope()

    BasicEdgeToEdgeDialog(
        onDismissRequest = { coroutineScope.launch { state.animateToCollapsed() } },
        properties = properties,
    ) { predictiveBackState ->
        val focusRequester = remember { FocusRequester() }

        DisposableEffect(state) { onDispose { state.isFullScreenDialogDrawn = false } }

        content(focusRequester, predictiveBackState)

        // Focus the input field on the first expansion,
        // but no need to re-focus if the focus gets cleared.
        LaunchedEffect(Unit) { focusRequester.requestFocus() }

        // Manually dismiss keyboard when search bar is collapsed.
        // Otherwise, the search bar's window closes and the keyboard disappears suddenly.
        val softwareKeyboardController = LocalSoftwareKeyboardController.current
        LaunchedEffect(state.targetValue) {
            if (state.targetValue == SearchBarValue.Collapsed) {
                softwareKeyboardController?.hide()
            }
        }
    }
}

/**
 * [ExpandedDockedSearchBarWithGap] represents a search bar that is currently expanding or in the
 * expanded state, showing search results. This component is displayed in a popup under (with a gap)
 * the collapsed search bar. It is recommended to use [ExpandedDockedSearchBarWithGap] on medium and
 * large screens such as tablets, and to instead use [ExpandedFullScreenSearchBar] on compact screen
 * such as phones.
 *
 * @sample androidx.compose.material3.samples.DockedSearchBarScaffoldSample
 * @param state the state of the search bar. This state should also be passed to the [inputField]
 *   and the collapsed search bar.
 * @param inputField the input field of this search bar that allows entering a query, typically a
 *   [SearchBarDefaults.InputField].
 * @param modifier the [Modifier] to be applied to this expanded search bar. By default, the
 *   expanded search bar matches the width of the collapsed search bar. A width modifier overrides
 *   this.
 * @param shape the shape of the container wrapping both the [inputField] and [content].
 * @param dropdownShape the shape of the drop-down containing search results.
 * @param dropdownGapSize the size of the gap between the drop-down containing search results and
 *   the search bar.
 * @param dropdownScrimColor [Color] that will be used for the scrim behind the drop-down. Use
 *   [Color.Unspecified] to remove it.
 * @param colors [SearchBarColors] that will be used to resolve the colors used for this search bar
 *   in different states. See [SearchBarDefaults.colors].
 * @param tonalElevation when [SearchBarColors.containerColor] is [ColorScheme.surface], a
 *   translucent primary color overlay is applied on top of the container. A higher tonal elevation
 *   value will result in a darker color in light theme and lighter color in dark theme. See also:
 *   [Surface].
 * @param shadowElevation the elevation for the shadow below this search bar.
 * @param properties the platform-specific properties to configure the dialog's behavior. Any
 *   properties which limit the dialog's size (e.g. [DialogProperties.usePlatformDefaultWidth]) are
 *   ignored.
 * @param content the content of this search bar to display search results below the [inputField].
 *
 * @material3expressive
 */
@Composable
public fun ExpandedDockedSearchBarWithGap(
    state: SearchBarState,
    inputField: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = SearchBarDefaults.dockedShape,
    dropdownShape: Shape = SearchBarDefaults.dockedDropdownShape,
    dropdownGapSize: Dp = SearchBarDefaults.dockedDropdownGapSize,
    dropdownScrimColor: Color = SearchBarDefaults.dockedDropdownScrimColor,
    colors: SearchBarColors = SearchBarDefaults.colors(),
    tonalElevation: Dp = SearchBarDefaults.TonalElevation,
    shadowElevation: Dp = SearchBarDefaults.ShadowElevation,
    properties: PopupProperties = PopupProperties(focusable = true, clippingEnabled = false),
    content: @Composable ColumnScope.() -> Unit,
): Unit =
    ExpandedDockedSearchBarImpl(
        state = state,
        properties = properties,
        scrimColor = dropdownScrimColor,
    ) { focusRequester ->
        DockedSearchBarLayout(
            state = state,
            inputField = {
                Box(
                    modifier = Modifier.focusRequester(focusRequester),
                    propagateMinConstraints = true,
                ) {
                    inputField()
                }
            },
            modifier = modifier,
            searchBarShape = shape,
            dropdownShape = dropdownShape,
            dropdownGapSize = dropdownGapSize,
            containerColor = colors.containerColor,
            dividerColor = colors.dividerColor,
            tonalElevation = tonalElevation,
            shadowElevation = shadowElevation,
            content = content,
        )
    }

/**
 * [ExpandedDockedSearchBar] represents a search bar that is currently expanding or in the expanded
 * state, showing search results. This component is displayed in a popup over the collapsed search
 * bar. It is recommended to use [ExpandedDockedSearchBar] on medium and large screens such as
 * tablets, and to instead use [ExpandedFullScreenSearchBar] on compact screen such as phones.
 *
 * @sample androidx.compose.material3.samples.DockedSearchBarScaffoldSample
 * @param state the state of the search bar. This state should also be passed to the [inputField]
 *   and the collapsed search bar.
 * @param inputField the input field of this search bar that allows entering a query, typically a
 *   [SearchBarDefaults.InputField].
 * @param modifier the [Modifier] to be applied to this expanded search bar. By default, the
 *   expanded search bar matches the width of the collapsed search bar. A width modifier overrides
 *   this.
 * @param shape the shape of the container wrapping both the [inputField] and [content].
 * @param colors [SearchBarColors] that will be used to resolve the colors used for this search bar
 *   in different states. See [SearchBarDefaults.colors].
 * @param tonalElevation when [SearchBarColors.containerColor] is [ColorScheme.surface], a
 *   translucent primary color overlay is applied on top of the container. A higher tonal elevation
 *   value will result in a darker color in light theme and lighter color in dark theme. See also:
 *   [Surface].
 * @param shadowElevation the elevation for the shadow below this search bar.
 * @param properties the platform-specific properties to configure the dialog's behavior. Any
 *   properties which limit the dialog's size (e.g. [DialogProperties.usePlatformDefaultWidth]) are
 *   ignored.
 * @param content the content of this search bar to display search results below the [inputField].
 */
@Composable
public fun ExpandedDockedSearchBar(
    state: SearchBarState,
    inputField: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = SearchBarDefaults.dockedShape,
    colors: SearchBarColors = SearchBarDefaults.colors(),
    tonalElevation: Dp = SearchBarDefaults.TonalElevation,
    shadowElevation: Dp = SearchBarDefaults.ShadowElevation,
    properties: PopupProperties = PopupProperties(focusable = true, clippingEnabled = false),
    content: @Composable ColumnScope.() -> Unit,
): Unit =
    ExpandedDockedSearchBarImpl(
        state = state,
        properties = properties,
        scrimColor = Color.Unspecified,
    ) { focusRequester ->
        DockedSearchBarLayout(
            state = state,
            inputField = {
                Box(
                    modifier = Modifier.focusRequester(focusRequester),
                    propagateMinConstraints = true,
                ) {
                    inputField()
                }
            },
            modifier = modifier,
            searchBarShape = shape,
            dropdownShape = null,
            dropdownGapSize = null,
            containerColor = colors.containerColor,
            dividerColor = colors.dividerColor,
            tonalElevation = tonalElevation,
            shadowElevation = shadowElevation,
            content = content,
        )
    }

@Composable
private fun ExpandedDockedSearchBarImpl(
    state: SearchBarState,
    properties: PopupProperties,
    scrimColor: Color,
    content: @Composable (FocusRequester) -> Unit,
) {
    if (!state.isExpanded) return

    val hasScrim = scrimColor != Color.Unspecified && scrimColor != Color.Transparent
    val positionProvider =
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset = if (hasScrim) IntOffset.Zero else state.collapsedBounds.topLeft
        }
    val scope = rememberCoroutineScope()
    val onDismiss: (() -> Unit) = { scope.launch { state.animateToCollapsed() } }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        properties = properties,
    ) {
        val focusRequester = remember { FocusRequester() }

        if (hasScrim) {
            Box(
                modifier =
                    Modifier.fillMaxSize()
                        .drawBehind { drawRect(color = scrimColor, alpha = state.progress) }
                        .clickable(onClick = onDismiss)
                        .absoluteOffset { state.collapsedBounds.topLeft },
                contentAlignment = AbsoluteAlignment.TopLeft,
            ) {
                content(focusRequester)
            }
        } else {
            content(focusRequester)
        }

        // Focus the input field on the first expansion,
        // but no need to re-focus if the focus gets cleared.
        LaunchedEffect(Unit) { focusRequester.requestFocus() }

        // Manually dismiss keyboard when search bar is collapsed.
        // Otherwise, the search bar's window closes and the keyboard disappears suddenly.
        val softwareKeyboardController = LocalSoftwareKeyboardController.current
        LaunchedEffect(state.targetValue) {
            if (state.targetValue == SearchBarValue.Collapsed) {
                softwareKeyboardController?.hide()
            }
        }
    }
}

/**
 * [Material Design search](https://m3.material.io/components/search/overview)
 *
 * A search bar represents a floating search field that allows users to enter a keyword or phrase
 * and get relevant information. It can be used as a way to navigate through an app via search
 * queries.
 *
 * A search bar expands into a search "view" and can be used to display dynamic suggestions or
 * search results.
 *
 * ![Search bar
 * image](https://developer.android.com/images/reference/androidx/compose/material3/search-bar.png)
 *
 * A [SearchBar] tries to occupy the entirety of its allowed size in the expanded state. For
 * full-screen behavior as specified by Material guidelines, parent layouts of the [SearchBar] must
 * not pass any [Constraints] that limit its size, and the host activity should set
 * `WindowCompat.setDecorFitsSystemWindows(window, false)`.
 *
 * If this expansion behavior is undesirable, for example on large tablet screens, [DockedSearchBar]
 * can be used instead.
 *
 * @param inputField the input field of this search bar that allows entering a query, typically a
 *   [SearchBarDefaults.InputField].
 * @param expanded whether this search bar is expanded and showing search results.
 * @param onExpandedChange the callback to be invoked when this search bar's expanded state is
 *   changed.
 * @param modifier the [Modifier] to be applied to this search bar.
 * @param shape the shape of this search bar when it is not [expanded]. When [expanded], the shape
 *   will always be [SearchBarDefaults.fullScreenShape].
 * @param colors [SearchBarColors] that will be used to resolve the colors used for this search bar
 *   in different states. See [SearchBarDefaults.colors].
 * @param tonalElevation when [SearchBarColors.containerColor] is [ColorScheme.surface], a
 *   translucent primary color overlay is applied on top of the container. A higher tonal elevation
 *   value will result in a darker color in light theme and lighter color in dark theme. See also:
 *   [Surface].
 * @param shadowElevation the elevation for the shadow below this search bar
 * @param windowInsets the window insets that this search bar will respect
 * @param content the content of this search bar to display search results below the [inputField].
 */
@Deprecated(
    message =
        "Use SearchBar with SearchBarState, and ExpandedFullScreenSearchBar or " +
            "ExpandedDockedSearchBar to display results."
)
@ExperimentalMaterial3Api
@Composable
public fun SearchBar(
    inputField: @Composable () -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = SearchBarDefaults.inputFieldShape,
    colors: SearchBarColors = SearchBarDefaults.colors(),
    tonalElevation: Dp = SearchBarDefaults.TonalElevation,
    shadowElevation: Dp = SearchBarDefaults.ShadowElevation,
    windowInsets: WindowInsets = SearchBarDefaults.windowInsets,
    content: @Composable ColumnScope.() -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val animationProgress = remember { Animatable(initialValue = if (expanded) 1f else 0f) }
    val finalBackProgress = remember { mutableFloatStateOf(Float.NaN) }
    val firstBackEvent = remember { mutableStateOf<BackEventCompat?>(null) }
    val currentBackEvent = remember { mutableStateOf<BackEventCompat?>(null) }

    LaunchedEffect(expanded) {
        val animationInProgress = animationProgress.value > 0 && animationProgress.value < 1
        val animationSpec =
            if (animationInProgress) AnimationPredictiveBackExitFloatSpec
            else if (expanded) AnimationEnterFloatSpec else AnimationExitFloatSpec
        val targetValue = if (expanded) 1f else 0f
        if (animationProgress.value != targetValue) {
            animationProgress.animateTo(targetValue, animationSpec)
        }
        if (!expanded) {
            finalBackProgress.floatValue = Float.NaN
            firstBackEvent.value = null
            currentBackEvent.value = null
        }
    }

    val mutatorMutex = remember { MutatorMutex() }
    PredictiveBackHandler(enabled = expanded) { progress ->
        mutatorMutex.mutate {
            try {
                finalBackProgress.floatValue = Float.NaN
                progress.collect { backEvent ->
                    if (firstBackEvent.value == null) {
                        firstBackEvent.value = backEvent
                    }
                    currentBackEvent.value = backEvent
                    val interpolatedProgress = PredictiveBack.transform(backEvent.progress)
                    animationProgress.snapTo(targetValue = 1 - interpolatedProgress)
                }
                finalBackProgress.floatValue = animationProgress.value
                onExpandedChange(false)
            } catch (e: CancellationException) {
                coroutineScope.launch {
                    animationProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = AnimationPredictiveBackExitFloatSpec,
                    )
                    finalBackProgress.floatValue = Float.NaN
                    firstBackEvent.value = null
                    currentBackEvent.value = null
                }
            }
        }
    }

    SearchBarImpl(
        animationProgress = animationProgress,
        finalBackProgress = finalBackProgress,
        firstBackEvent = firstBackEvent,
        currentBackEvent = currentBackEvent,
        modifier = modifier,
        inputField = inputField,
        shape = shape,
        colors = colors,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        windowInsets = windowInsets,
        content = content,
    )
}

/**
 * [Material Design search](https://m3.material.io/components/search/overview)
 *
 * A search bar represents a floating search field that allows users to enter a keyword or phrase
 * and get relevant information. It can be used as a way to navigate through an app via search
 * queries.
 *
 * An search bar expands into a search "view" and can be used to display dynamic suggestions or
 * search results.
 *
 * ![Search bar
 * image](https://developer.android.com/images/reference/androidx/compose/material3/docked-search-bar.png)
 *
 * A [DockedSearchBar] displays search results in a bounded table below the input field. It is an
 * alternative to [SearchBar] when expanding to full-screen size is undesirable on large screens
 * such as tablets.
 *
 * @param inputField the input field of this search bar that allows entering a query, typically a
 *   [SearchBarDefaults.InputField].
 * @param expanded whether this search bar is expanded and showing search results.
 * @param onExpandedChange the callback to be invoked when this search bar's expanded state is
 *   changed.
 * @param modifier the [Modifier] to be applied to this search bar.
 * @param shape the shape of this search bar.
 * @param colors [SearchBarColors] that will be used to resolve the colors used for this search bar
 *   in different states. See [SearchBarDefaults.colors].
 * @param tonalElevation when [SearchBarColors.containerColor] is [ColorScheme.surface], a
 *   translucent primary color overlay is applied on top of the container. A higher tonal elevation
 *   value will result in a darker color in light theme and lighter color in dark theme. See also:
 *   [Surface].
 * @param shadowElevation the elevation for the shadow below the search bar.
 * @param content the content of this search bar to display search results below the [inputField].
 */
@Deprecated(
    message = "Use SearchBar with SearchBarState, and ExpandedDockedSearchBar to display results."
)
@ExperimentalMaterial3Api
@Composable
public fun DockedSearchBar(
    inputField: @Composable () -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = SearchBarDefaults.dockedShape,
    colors: SearchBarColors = SearchBarDefaults.colors(),
    tonalElevation: Dp = SearchBarDefaults.TonalElevation,
    shadowElevation: Dp = SearchBarDefaults.ShadowElevation,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = shape,
        color = colors.containerColor,
        contentColor = contentColorFor(colors.containerColor),
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        modifier = modifier.zIndex(1f).width(SearchBarMinWidth),
    ) {
        Column {
            inputField()

            AnimatedVisibility(
                visible = expanded,
                enter = DockedEnterTransition,
                exit = DockedExitTransition,
            ) {
                val windowContainerHeight = getWindowContainerHeight()
                val maxHeight = windowContainerHeight * DockedExpandedTableMaxHeightScreenRatio
                val minHeight = DockedExpandedTableMinHeight.coerceAtMost(maxHeight)

                Column(Modifier.heightIn(min = minHeight, max = maxHeight)) {
                    HorizontalDivider(color = colors.dividerColor)
                    content()
                }
            }
        }
    }

    BackHandler(enabled = expanded) { onExpandedChange(false) }
}

/** Possible values of [SearchBarState]. */
public enum class SearchBarValue {
    /** The state of the search bar when it is collapsed. */
    Collapsed,

    /** The state of the search bar when it is expanded. */
    Expanded,
}

/** The state of a search bar. */
@Stable
public class SearchBarState
private constructor(
    internal val animatable: Animatable<Float, AnimationVector1D>,
    private val contentAnimatable: Animatable<Float, AnimationVector1D>,
    internal val animationSpecForExpand: AnimationSpec<Float>,
    internal val animationSpecForCollapse: AnimationSpec<Float>,
    private val animationSpecForContentFadeIn: AnimationSpec<Float>,
    private val animationSpecForContentFadeOut: AnimationSpec<Float>,
) {
    /**
     * Construct a [SearchBarState].
     *
     * @param initialValue the initial value of whether the search bar is collapsed or expanded.
     * @param animationSpecForExpand the animation spec used when the search bar expands.
     * @param animationSpecForCollapse the animation spec used when the search bar collapses.
     */
    public constructor(
        initialValue: SearchBarValue,
        animationSpecForExpand: AnimationSpec<Float>,
        animationSpecForCollapse: AnimationSpec<Float>,
    ) : this(
        animatable =
            Animatable(if (initialValue == SearchBarValue.Expanded) Expanded else Collapsed),
        contentAnimatable =
            Animatable(if (initialValue == SearchBarValue.Expanded) Expanded else Collapsed),
        animationSpecForExpand = animationSpecForExpand,
        animationSpecForCollapse = animationSpecForCollapse,
        animationSpecForContentFadeIn = snap(),
        animationSpecForContentFadeOut = snap(),
    )

    /**
     * Construct a [SearchBarState].
     *
     * @param initialValue the initial value of whether the search bar is collapsed or expanded.
     * @param animationSpecForExpand the animation spec used when the search bar expands.
     * @param animationSpecForCollapse the animation spec used when the search bar collapses.
     * @param animationSpecForContentFadeIn the animation spec used for the content when the search
     *   bar expands.
     * @param animationSpecForContentFadeOut the animation spec used for the content when the search
     *   bar collapses.
     */
    public constructor(
        initialValue: SearchBarValue,
        animationSpecForExpand: AnimationSpec<Float>,
        animationSpecForCollapse: AnimationSpec<Float>,
        animationSpecForContentFadeIn: AnimationSpec<Float>,
        animationSpecForContentFadeOut: AnimationSpec<Float>,
    ) : this(
        animatable =
            Animatable(if (initialValue == SearchBarValue.Expanded) Expanded else Collapsed),
        contentAnimatable =
            Animatable(if (initialValue == SearchBarValue.Expanded) Expanded else Collapsed),
        animationSpecForExpand = animationSpecForExpand,
        animationSpecForCollapse = animationSpecForCollapse,
        animationSpecForContentFadeIn = animationSpecForContentFadeIn,
        animationSpecForContentFadeOut = animationSpecForContentFadeOut,
    )

    internal var expandsToFullScreen by mutableStateOf(false)

    internal var isFullScreenDialogDrawn by mutableStateOf(false)

    /**
     * Whether the collapsed search bar is configured with an adaptive width
     * ([SearchBarWidth.adaptive]), used by docked expanded search bars to match the collapsed
     * width.
     */
    // TODO(b/594474383): Remove along with
    // ComposeMaterial3Flags.isDockedSearchBarMatchCollapsedWidthEnabled.
    internal var isAdaptiveWidth by mutableStateOf(false)

    /**
     * The layout coordinates, if available, of the search bar when it is collapsed. Used to
     * coordinate the expansion animation.
     */
    internal var collapsedCoords: LayoutCoordinates? by mutableStateOf(null)

    /**
     * The window-relative position of the collapsed search bar. Stored separately from
     * [collapsedCoords] so position changes invalidate snapshot readers even when
     * [onGloballyPositioned] reuses the same [LayoutCoordinates] instance.
     */
    internal var collapsedPosition: IntOffset by mutableStateOf(IntOffset.Zero)

    /**
     * The measured size of the collapsed search bar. Stored separately from [collapsedCoords] so
     * size changes invalidate snapshot readers even when [onGloballyPositioned] reuses the same
     * [LayoutCoordinates] instance.
     */
    internal var collapsedSize: IntSize by mutableStateOf(IntSize.Zero)

    /**
     * Collapsed bounds snapshotted when [animateToExpanded] begins, held while the expand animation
     * runs so layout shifts in the collapsed search bar do not jump the animation's origin.
     */
    internal var expandOriginBounds: IntRect? = null

    /**
     * The animation progress of the search bar, where 0 represents [SearchBarValue.Collapsed] and 1
     * represents [SearchBarValue.Expanded].
     */
    @get:FloatRange(from = 0.0, to = 1.0)
    @get:FrequentlyChangingValue
    public val progress: Float
        get() = animatable.value.coerceIn(0f, 1f)

    @get:FloatRange(from = 0.0, to = 1.0)
    internal val contentProgress: Float
        get() = contentAnimatable.value.coerceIn(0f, 1f)

    /** Whether the state is currently animating */
    public val isAnimating: Boolean
        get() = animatable.isRunning

    /** Whether the search bar is going to be expanded or collapsed. */
    public val targetValue: SearchBarValue
        get() =
            if (animatable.targetValue == Expanded) {
                SearchBarValue.Expanded
            } else {
                SearchBarValue.Collapsed
            }

    /**
     * Whether the search bar is currently expanded or collapsed. If the search bar is currently
     * animating to/from the expanded state, [currentValue] is [SearchBarValue.Expanded] until the
     * animation completes.
     */
    public val currentValue: SearchBarValue by derivedStateOf {
        val threshold = 0.02f // tolerance for spring anim
        if (animatable.value <= Collapsed + threshold) {
            SearchBarValue.Collapsed
        } else {
            SearchBarValue.Expanded
        }
    }

    /** Animate the search bar to its expanded state. */
    public suspend fun animateToExpanded() {
        val isAlreadyExpanding = targetValue == SearchBarValue.Expanded && isAnimating
        if (!isAlreadyExpanding || expandOriginBounds == null) {
            expandOriginBounds = collapsedBounds.takeIf { it != IntRect.Zero }
        }
        coroutineScope {
            launch {
                animatable.animateTo(targetValue = Expanded, animationSpec = animationSpecForExpand)
            }
            launch {
                contentAnimatable.animateTo(
                    targetValue = Expanded,
                    animationSpec = animationSpecForContentFadeIn,
                )
            }
        }
    }

    /** Animate the search bar to its collapsed state. */
    public suspend fun animateToCollapsed() {
        coroutineScope {
            launch {
                contentAnimatable.animateTo(
                    targetValue = Collapsed,
                    animationSpec = animationSpecForContentFadeOut,
                )
            }
            launch {
                animatable.animateTo(
                    targetValue = Collapsed,
                    animationSpec = animationSpecForCollapse,
                )
            }
        }
    }

    /**
     * Snap the search bar progress to the given [fraction], where 0 represents
     * [SearchBarValue.Collapsed] and 1 represents [SearchBarValue.Expanded].
     */
    public suspend fun snapTo(fraction: Float) {
        animatable.snapTo(fraction)
    }

    public companion object {
        private const val Collapsed = 0f
        private const val Expanded = 1f

        /** The default [Saver] implementation for [SearchBarState]. */
        public fun Saver(
            animationSpecForExpand: AnimationSpec<Float>,
            animationSpecForCollapse: AnimationSpec<Float>,
        ): Saver<SearchBarState, *> =
            listSaver(
                save = { listOf(it.progress, it.contentProgress) },
                restore = {
                    SearchBarState(
                        animatable = Animatable(it[0], Float.VectorConverter),
                        contentAnimatable = Animatable(it[1], Float.VectorConverter),
                        animationSpecForExpand = animationSpecForExpand,
                        animationSpecForCollapse = animationSpecForCollapse,
                        animationSpecForContentFadeIn = snap(),
                        animationSpecForContentFadeOut = snap(),
                    )
                },
            )

        /** The default [Saver] implementation for [SearchBarState]. */
        public fun Saver(
            animationSpecForExpand: AnimationSpec<Float>,
            animationSpecForCollapse: AnimationSpec<Float>,
            animationSpecForContentFadeIn: AnimationSpec<Float>,
            animationSpecForContentFadeOut: AnimationSpec<Float>,
        ): Saver<SearchBarState, *> =
            listSaver(
                save = { listOf(it.progress, it.contentProgress) },
                restore = {
                    SearchBarState(
                        animatable = Animatable(it[0], Float.VectorConverter),
                        contentAnimatable = Animatable(it[1], Float.VectorConverter),
                        animationSpecForExpand = animationSpecForExpand,
                        animationSpecForCollapse = animationSpecForCollapse,
                        animationSpecForContentFadeIn = animationSpecForContentFadeIn,
                        animationSpecForContentFadeOut = animationSpecForContentFadeOut,
                    )
                },
            )
    }
}

/**
 * Create and remember a [SearchBarState].
 *
 * @param initialValue the initial value of whether the search bar is collapsed or expanded.
 * @param animationSpecForExpand the animation spec used when the search bar expands.
 * @param animationSpecForCollapse the animation spec used when the search bar collapses.
 */
@Composable
public fun rememberSearchBarState(
    initialValue: SearchBarValue = SearchBarValue.Collapsed,
    animationSpecForExpand: AnimationSpec<Float> = MotionSchemeKeyTokens.SlowSpatial.value(),
    animationSpecForCollapse: AnimationSpec<Float> = MotionSchemeKeyTokens.DefaultSpatial.value(),
): SearchBarState {
    return rememberSaveable(
        initialValue,
        animationSpecForExpand,
        animationSpecForCollapse,
        saver =
            Saver(
                animationSpecForExpand = animationSpecForExpand,
                animationSpecForCollapse = animationSpecForCollapse,
            ),
    ) {
        SearchBarState(
            initialValue = initialValue,
            animationSpecForExpand = animationSpecForExpand,
            animationSpecForCollapse = animationSpecForCollapse,
        )
    }
}

/**
 * Create and remember a [SearchBarState] to use in conjunction with
 * [ExpandedFullScreenContainedSearchBar].
 *
 * @param initialValue the initial value of whether the search bar is collapsed or expanded.
 * @param animationSpecForExpand the animation spec used when the search bar expands.
 * @param animationSpecForCollapse the animation spec used when the search bar collapses.
 * @param animationSpecForContentFadeIn the animation spec used for the content when the search bar
 *   expands.
 * @param animationSpecForContentFadeOut the animation spec used for the content when the search bar
 *   collapses.
 */
@Composable
public fun rememberContainedSearchBarState(
    initialValue: SearchBarValue = SearchBarValue.Collapsed,
    animationSpecForExpand: AnimationSpec<Float> = MotionSchemeKeyTokens.FastSpatial.value(),
    animationSpecForCollapse: AnimationSpec<Float> = MotionSchemeKeyTokens.FastSpatial.value(),
    animationSpecForContentFadeIn: AnimationSpec<Float> = AnimationForContentFadeInSpec,
    animationSpecForContentFadeOut: AnimationSpec<Float> = AnimationForContentFadeOutSpec,
): SearchBarState {
    return rememberSaveable(
        initialValue,
        animationSpecForExpand,
        animationSpecForCollapse,
        animationSpecForContentFadeIn,
        animationSpecForContentFadeOut,
        saver =
            Saver(
                animationSpecForExpand = animationSpecForExpand,
                animationSpecForCollapse = animationSpecForCollapse,
                animationSpecForContentFadeIn = animationSpecForContentFadeIn,
                animationSpecForContentFadeOut = animationSpecForContentFadeOut,
            ),
    ) {
        SearchBarState(
            initialValue = initialValue,
            animationSpecForExpand = animationSpecForExpand,
            animationSpecForCollapse = animationSpecForCollapse,
            animationSpecForContentFadeIn = animationSpecForContentFadeIn,
            animationSpecForContentFadeOut = animationSpecForContentFadeOut,
        )
    }
}

/**
 * Create and remember a [SearchBarState] to use in conjunction with
 * [ExpandedDockedSearchBarWithGap].
 *
 * @param initialValue the initial value of whether the search bar is collapsed or expanded.
 * @param animationSpecForExpand the animation spec used when the search bar expands.
 * @param animationSpecForCollapse the animation spec used when the search bar collapses.
 * @param animationSpecForContentFadeIn the animation spec used for the content when the search bar
 *   expands.
 * @param animationSpecForContentFadeOut the animation spec used for the content when the search bar
 *   collapses.
 */
@Composable
public fun rememberSearchBarWithGapState(
    initialValue: SearchBarValue = SearchBarValue.Collapsed,
    animationSpecForExpand: AnimationSpec<Float> = MotionSchemeKeyTokens.DefaultSpatial.value(),
    animationSpecForCollapse: AnimationSpec<Float> = MotionSchemeKeyTokens.FastSpatial.value(),
    animationSpecForContentFadeIn: AnimationSpec<Float> = AnimationForContentFadeInSpec,
    animationSpecForContentFadeOut: AnimationSpec<Float> = AnimationForContentFadeOutSpec,
): SearchBarState {
    return rememberSaveable(
        initialValue,
        animationSpecForExpand,
        animationSpecForCollapse,
        animationSpecForContentFadeIn,
        animationSpecForContentFadeOut,
        saver =
            Saver(
                animationSpecForExpand = animationSpecForExpand,
                animationSpecForCollapse = animationSpecForCollapse,
                animationSpecForContentFadeIn = animationSpecForContentFadeIn,
                animationSpecForContentFadeOut = animationSpecForContentFadeOut,
            ),
    ) {
        SearchBarState(
            initialValue = initialValue,
            animationSpecForExpand = animationSpecForExpand,
            animationSpecForCollapse = animationSpecForCollapse,
            animationSpecForContentFadeIn = animationSpecForContentFadeIn,
            animationSpecForContentFadeOut = animationSpecForContentFadeOut,
        )
    }
}

/**
 * A state object that can be hoisted to control and observe the search bar's scroll state. The
 * state is read and updated by a [SearchBarScrollBehavior] implementation.
 *
 * In most cases, this state will be created via [rememberSearchBarScrollState].
 *
 * @param initialScrollOffsetLimit the initial value for [SearchBarScrollState.scrollOffsetLimit]
 * @param initialScrollOffset the initial value for [SearchBarScrollState.scrollOffset]
 * @param initialContentOffset the initial value for [SearchBarScrollState.contentOffset]
 */
@Stable
public class SearchBarScrollState(
    initialScrollOffsetLimit: Float,
    initialScrollOffset: Float,
    initialContentOffset: Float,
) {
    /**
     * The search bar's current offset due to scrolling, in pixels. This offset is applied to the
     * fixed size of the search bar to control the displayed size when content is being scrolled.
     *
     * This value is typically negative.
     *
     * Updates to the [scrollOffset] value are coerced between [scrollOffsetLimit] and 0.
     */
    public var scrollOffset: Float
        @FrequentlyChangingValue get() = _scrollOffset.floatValue
        set(newOffset) {
            _scrollOffset.floatValue = newOffset.coerceIn(scrollOffsetLimit, 0f)
        }

    /**
     * The limit that a search bar can be offset due to scrolling, in pixels.
     *
     * This value is typically negative.
     *
     * Use this limit to coerce the [scrollOffset] value when it's updated.
     */
    public var scrollOffsetLimit: Float by mutableFloatStateOf(initialScrollOffsetLimit)

    /**
     * The total offset of the content scrolled under the search bar, in pixels.
     *
     * "Content" is the scrollable content laid out beneath the search bar, such as a list in the
     * body of a [Scaffold]. It is not the search bar's own input field or search results.
     *
     * The content offset is used to compute the [overlappedFraction], which can later be read by an
     * implementation.
     *
     * This value is updated by a [SearchBarScrollBehavior] whenever a nested scroll connection
     * consumes scroll events. A common implementation would update the value to be the sum of all
     * [NestedScrollConnection.onPostScroll] `consumed.y` values. Scrolling that does not dispatch
     * nested scroll events, such as [androidx.compose.foundation.lazy.LazyListState.scrollToItem],
     * does not update this value.
     */
    @get:FrequentlyChangingValue
    public var contentOffset: Float by mutableFloatStateOf(initialContentOffset)

    /**
     * Optional provider returning the current scroll offset (in pixels from the top edge of the
     * scrollable content) from a [ScrollableState]'s [ScrollableState.scrollIndicatorState]. When
     * `null` or returning `null` or [Int.MAX_VALUE], [overlappedFraction] falls back to
     * [contentOffset].
     */
    internal var contentScrollOffsetProvider: (() -> Int?)? by mutableStateOf(null)

    /**
     * Fraction of the search bar area overlapping content scrolled behind it.
     *
     * `0.0` indicates no overlap, while `1.0` indicates the entire visible search bar overlaps
     * scrolled content. For pre-scrolled, reversed, or programmatically scrolled content, use the
     * [SearchBarDefaults.enterAlwaysSearchBarScrollBehavior] overload taking a [ScrollableState]
     * for accurate overlap tracking.
     */
    @get:FrequentlyChangingValue
    @get:FloatRange(from = 0.0, to = 1.0)
    public val overlappedFraction: Float
        get() =
            if (scrollOffsetLimit < 0f) {
                val indicatorScrollOffset = contentScrollOffsetProvider?.invoke()
                if (indicatorScrollOffset != null && indicatorScrollOffset != Int.MAX_VALUE) {
                    (indicatorScrollOffset / -scrollOffsetLimit).coerceIn(0f, 1f)
                } else {
                    (contentOffset.absoluteValue / -scrollOffsetLimit).coerceIn(0f, 1f)
                }
            } else {
                0f
            }

    private var _scrollOffset = mutableFloatStateOf(initialScrollOffset)

    public companion object {
        /** The default [Saver] implementation for [SearchBarScrollState]. */
        public val Saver: Saver<SearchBarScrollState, *> =
            listSaver(
                save = { listOf(it.scrollOffsetLimit, it.scrollOffset, it.contentOffset) },
                restore = {
                    SearchBarScrollState(
                        initialScrollOffsetLimit = it[0],
                        initialScrollOffset = it[1],
                        initialContentOffset = it[2],
                    )
                },
            )
    }
}

/**
 * Creates a [SearchBarScrollState] that is remembered across compositions.
 *
 * @param initialScrollOffsetLimit the initial value for [SearchBarScrollState.scrollOffsetLimit],
 *   which represents the pixel limit that a search bar is allowed to scroll off-screen when the
 *   content is scrolled.
 * @param initialScrollOffset the initial value for [SearchBarScrollState.scrollOffset]. The initial
 *   offset should be between [initialScrollOffsetLimit] and 0.
 * @param initialContentOffset the initial value for [SearchBarScrollState.contentOffset].
 */
@Composable
public fun rememberSearchBarScrollState(
    initialScrollOffsetLimit: Float = -Float.MAX_VALUE,
    initialScrollOffset: Float = 0f,
    initialContentOffset: Float = 0f,
): SearchBarScrollState {
    return rememberSaveable(saver = SearchBarScrollState.Saver) {
        SearchBarScrollState(initialScrollOffsetLimit, initialScrollOffset, initialContentOffset)
    }
}

/**
 * A [SearchBarScrollBehavior] defines how a search bar should behave when the content beneath it is
 * scrolled.
 *
 * @see [SearchBarDefaults.enterAlwaysSearchBarScrollBehavior]
 */
@Stable
public interface SearchBarScrollBehavior {
    /**
     * A [SearchBarScrollState] that is attached to this behavior and is read and updated when
     * scrolling happens.
     */
    public val scrollState: SearchBarScrollState

    /**
     * A [NestedScrollConnection] that should be attached to a
     * [androidx.compose.ui.input.nestedscroll.nestedScroll] in order to keep track of scroll
     * events.
     */
    public val nestedScrollConnection: NestedScrollConnection

    /**
     * Adds scrolling behavior to the search bar component.
     *
     * [SearchTopAppBar] applies this modifier to its inner content inside `windowInsets` rather
     * than the outer container, so size measurements and [SearchBarScrollState.scrollOffsetLimit]
     * exclude `windowInsets`, and the outer container stays painted behind `windowInsets` when
     * collapsed. Custom implementations that translate content should clip to bounds (for example,
     * with [androidx.compose.ui.draw.clipToBounds]).
     */
    public val searchBarScrollBehaviorModifier: Modifier
}

@Stable
private abstract class BaseEnterAlwaysSearchBarScrollBehavior(
    override val scrollState: SearchBarScrollState,
    val canScroll: () -> Boolean,
    val snapAnimationSpec: AnimationSpec<Float>?,
    val flingAnimationSpec: DecayAnimationSpec<Float>?,
) : SearchBarScrollBehavior {
    private val canScrollState = derivedStateOf(structuralEqualityPolicy(), canScroll)

    private val draggableState = DraggableState { delta ->
        if (canScroll()) {
            scrollState.scrollOffset += delta
        }
    }

    private val onDragStopped: suspend CoroutineScope.(Float) -> Unit = { velocity ->
        if (canScroll()) {
            settleSearchBar(velocity)
        }
    }

    private val enabledDragModifier: Modifier =
        Modifier.draggable(
            orientation = Orientation.Vertical,
            state = draggableState,
            onDragStopped = onDragStopped,
            enabled = true,
        )

    private val disabledDragModifier: Modifier =
        Modifier.draggable(
            orientation = Orientation.Vertical,
            state = draggableState,
            onDragStopped = onDragStopped,
            enabled = false,
        )

    val dragModifier: Modifier
        get() = if (canScrollState.value) enabledDragModifier else disabledDragModifier

    val contentScrollModifier: Modifier =
        Modifier.clipToBounds()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val scrollOffset = scrollState.scrollOffset.roundToInt()
                val scrolledHeight = (placeable.height + scrollOffset).coerceAtLeast(0)
                layout(placeable.width, scrolledHeight) {
                    placeable.placeWithLayer(0, scrollOffset)
                }
            }
            .onSizeChanged { size -> scrollState.scrollOffsetLimit = -size.height.toFloat() }

    private val enabledSearchBarScrollBehaviorModifier: Modifier =
        enabledDragModifier.then(contentScrollModifier)

    private val disabledSearchBarScrollBehaviorModifier: Modifier =
        disabledDragModifier.then(contentScrollModifier)

    override val searchBarScrollBehaviorModifier: Modifier
        get() =
            if (canScrollState.value) {
                enabledSearchBarScrollBehaviorModifier
            } else {
                disabledSearchBarScrollBehaviorModifier
            }

    protected suspend fun settleSearchBar(velocity: Float): Velocity {
        // Check if the search bar scroll is at a scroll limit. If so, no need to settle the search
        // bar, and just return Velocity.Zero.
        // Note that we don't check for 0f due to float precision with the scrollFraction
        // calculation.
        val scrollFraction =
            if (scrollState.scrollOffsetLimit != 0f)
                scrollState.scrollOffset / scrollState.scrollOffsetLimit
            else 0f
        if (scrollFraction < 0.01f || scrollFraction == 1f) {
            return Velocity.Zero
        }
        var remainingVelocity = velocity
        // In case there is an initial velocity that was left after a previous user fling, animate
        // to continue the motion to scroll the search bar.
        if (flingAnimationSpec != null && abs(velocity) > 1f) {
            var lastValue = 0f
            AnimationState(initialValue = 0f, initialVelocity = velocity).animateDecay(
                flingAnimationSpec
            ) {
                val delta = value - lastValue
                val initialScrollOffset = scrollState.scrollOffset
                scrollState.scrollOffset = initialScrollOffset + delta
                val consumed = abs(initialScrollOffset - scrollState.scrollOffset)
                lastValue = value
                remainingVelocity = this.velocity
                // avoid rounding errors and stop if anything is unconsumed
                if (abs(delta - consumed) > 0.5f) this.cancelAnimation()
            }
        }
        // Snap if animation specs were provided.
        if (
            snapAnimationSpec != null &&
                scrollState.scrollOffsetLimit < scrollState.scrollOffset &&
                scrollState.scrollOffset < 0
        ) {
            val updatedScrollFraction =
                if (scrollState.scrollOffsetLimit != 0f) {
                    scrollState.scrollOffset / scrollState.scrollOffsetLimit
                } else {
                    0f
                }
            AnimationState(initialValue = scrollState.scrollOffset).animateTo(
                targetValue =
                    if (updatedScrollFraction < 0.5f) 0f else scrollState.scrollOffsetLimit,
                animationSpec = snapAnimationSpec,
            ) {
                scrollState.scrollOffset = value
            }
        }

        return Velocity(0f, velocity - remainingVelocity)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Stable
private class LegacyEnterAlwaysSearchBarScrollBehavior(
    scrollState: SearchBarScrollState,
    canScroll: () -> Boolean,
    val reverseLayout: Boolean,
    snapAnimationSpec: AnimationSpec<Float>?,
    flingAnimationSpec: DecayAnimationSpec<Float>?,
) :
    BaseEnterAlwaysSearchBarScrollBehavior(
        scrollState = scrollState,
        canScroll = canScroll,
        snapAnimationSpec = snapAnimationSpec,
        flingAnimationSpec = flingAnimationSpec,
    ) {
    override val nestedScrollConnection: NestedScrollConnection =
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!canScroll()) return Offset.Zero
                val prevScrollOffset = scrollState.scrollOffset
                scrollState.scrollOffset += available.y
                // The scrollOffset is coerced between scrollOffsetLimit and 0, so we check if its
                // value was actually changed after available.y is added. If so, the search bar is
                // currently  in between scroll states.
                // Note: when the content is set with reversed layout, we always return Offset.Zero.
                return if (!reverseLayout && prevScrollOffset != scrollState.scrollOffset) {
                    available.copy(x = 0f)
                } else {
                    Offset.Zero
                }
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (!canScroll()) return Offset.Zero
                if (reverseLayout && available.y > 0f) {
                    // In a reversed layout, consume scroll if it's a pull down
                    // to reveal the search bar but not if it's a pull up to hide.
                    scrollState.scrollOffset += available.y
                    return available.copy(x = 0f)
                }
                if (!reverseLayout) {
                    scrollState.scrollOffset += consumed.y
                    scrollState.contentOffset += consumed.y
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (!canScroll()) return Velocity.Zero
                return settleSearchBar(available.y)
            }
        }
}

@Stable
private class EnterAlwaysSearchBarScrollBehavior(
    scrollState: SearchBarScrollState,
    canScroll: () -> Boolean,
    snapAnimationSpec: AnimationSpec<Float>?,
    flingAnimationSpec: DecayAnimationSpec<Float>?,
) :
    BaseEnterAlwaysSearchBarScrollBehavior(
        scrollState = scrollState,
        canScroll = canScroll,
        snapAnimationSpec = snapAnimationSpec,
        flingAnimationSpec = flingAnimationSpec,
    ) {

    override val nestedScrollConnection: NestedScrollConnection =
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!canScroll()) return Offset.Zero
                val prevScrollOffset = scrollState.scrollOffset
                scrollState.scrollOffset += available.y
                // The scrollOffset is coerced between scrollOffsetLimit and 0, so we check if its
                // value was actually changed after available.y is added. If so, the search bar is
                // currently in between scroll states.
                return if (prevScrollOffset != scrollState.scrollOffset) {
                    available.copy(x = 0f)
                } else {
                    Offset.Zero
                }
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (!canScroll()) return Offset.Zero
                scrollState.contentOffset += consumed.y
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (!canScroll()) return Velocity.Zero
                if (available.y > 0f) {
                    // Reset the total content offset to zero when scrolling all the way down.
                    // This will eliminate some float precision inaccuracies.
                    scrollState.contentOffset = 0f
                }
                return settleSearchBar(available.y)
            }
        }
}

/** Defaults used in [SearchBar] and [DockedSearchBar]. */
public object SearchBarDefaults {
    /** Default tonal elevation for a search bar. */
    public val TonalElevation: Dp = ElevationTokens.Level0

    /** Default shadow elevation for a search bar. */
    public val ShadowElevation: Dp = ElevationTokens.Level0

    @Deprecated(
        message = "Renamed to TonalElevation. Not to be confused with ShadowElevation.",
        replaceWith = ReplaceWith("TonalElevation"),
        level = DeprecationLevel.WARNING,
    )
    public val Elevation: Dp = TonalElevation

    /** Default height for a search bar's input field, or a search bar in the unexpanded state. */
    public val InputFieldHeight: Dp = SearchBarTokens.ContainerHeight

    /** Default shape for a search bar's input field, or a search bar in the unexpanded state. */
    public val inputFieldShape: Shape
        @Composable get() = SearchBarTokens.ContainerShape.value

    /** Default shape for a [SearchBar] in the expanded state. */
    public val fullScreenShape: Shape
        @Composable get() = SearchViewTokens.FullScreenContainerShape.value

    /**
     * Default container color for an [ExpandedFullScreenContainedSearchBar] in the collapsed state.
     */
    public val collapsedContainedSearchBarColor: Color
        @Composable get() = SearchBarTokens.ContainerColor.value

    /**
     * Default container color for an [ExpandedFullScreenContainedSearchBar] in the expanded state.
     */
    public val fullScreenContainedSearchBarColor: Color
        @Composable get() = SearchViewTokens.ContainedBackgroundColor.value

    /** Default shape for a [DockedSearchBar]. */
    public val dockedShape: Shape
        @Composable get() = SearchViewTokens.DockedContainerShape.value

    /** Default shape for a drop-down containing search results attached to a [DockedSearchBar]. */
    public val dockedDropdownShape: Shape
        get() = RoundedCornerShape(corner = CornerSize(12.dp)) // TODO: replace with token.

    /** Default gap size for a drop-down attached to a [DockedSearchBar]. */
    public val dockedDropdownGapSize: Dp = SearchViewTokens.ContainedDockedBarResultsGap

    /** Default scrim color for a drop-down attached to a [DockedSearchBar]. */
    public val dockedDropdownScrimColor: Color
        @Composable
        get() = ScrimTokens.ContainerColor.value.copy(alpha = ScrimTokens.ContainerOpacity)

    /** Default padding used for [SearchTopAppBar] content */
    public val AppBarContentPadding: PaddingValues = PaddingValues(all = 0.dp)

    /** Default window insets for a [SearchTopAppBar]. */
    public val windowInsets: WindowInsets
        @Composable
        get() =
            WindowInsets.systemBarsForVisualComponents.only(
                WindowInsetsSides.Horizontal + WindowInsetsSides.Top
            )

    /** Default window insets used and consumed by [ExpandedFullScreenSearchBar]. */
    public val fullScreenWindowInsets: WindowInsets
        @Composable get() = WindowInsets.safeDrawing

    /**
     * Returns a [SearchBarScrollBehavior]. A search bar that is set up with this behavior will
     * immediately scroll upward off-screen when the content is pulled up, and will immediately
     * appear when the content is pulled down. Note: If your layout uses `reverseLayout` or
     * `reverseScrolling`, or starts pre-scrolled, please use the overload that takes a
     * [ScrollableState] parameter.
     *
     * The returned [SearchBarScrollBehavior] is remembered across compositions.
     *
     * @param scrollState the state object to be used to control or observe the search bar's scroll
     *   state. See [rememberSearchBarScrollState] for a state that is remembered across
     *   compositions.
     * @param canScroll a callback used to determine whether scroll events are to be handled by this
     *   [SearchBarScrollBehavior].
     * @param snapAnimationSpec an optional [AnimationSpec] that defines how the search bar's scroll
     *   offset snaps to either its limit or 0 when a fling or a drag scrolls it into an
     *   intermediate position. If `null` is provided, the search bar will not snap and will remain
     *   in its current state.
     * @param flingAnimationSpec an optional [DecayAnimationSpec] that defines how to fling the
     *   search bar when the user flings the search bar itself, or the content beneath it. If `null`
     *   is provided, the search bar will not continue to animate its offset based on the scroll
     *   velocity.
     */
    @Composable
    public fun enterAlwaysSearchBarScrollBehavior(
        scrollState: SearchBarScrollState = rememberSearchBarScrollState(),
        canScroll: () -> Boolean = { true },
        // TODO Load the motionScheme tokens from the component tokens file
        snapAnimationSpec: AnimationSpec<Float>? = MotionSchemeKeyTokens.DefaultEffects.value(),
        flingAnimationSpec: DecayAnimationSpec<Float>? = rememberSplineBasedDecay(),
    ): SearchBarScrollBehavior =
        remember(scrollState, canScroll, snapAnimationSpec, flingAnimationSpec) {
            EnterAlwaysSearchBarScrollBehavior(
                scrollState = scrollState,
                canScroll = canScroll,
                snapAnimationSpec = snapAnimationSpec,
                flingAnimationSpec = flingAnimationSpec,
            )
        }

    /**
     * Returns a [SearchBarScrollBehavior]. A search bar that is set up with this behavior will
     * immediately scroll upward off-screen when the content is pulled up, and will immediately
     * appear when the content is pulled down.
     *
     * The returned [SearchBarScrollBehavior] is remembered across compositions.
     *
     * @param scrollState the state object to be used to control or observe the search bar's scroll
     *   state. See [rememberSearchBarScrollState] for a state that is remembered across
     *   compositions.
     * @param canScroll a callback used to determine whether scroll events are to be handled by this
     *   [SearchBarScrollBehavior].
     * @param snapAnimationSpec an optional [AnimationSpec] that defines how the search bar's scroll
     *   offset snaps to either its limit or 0 when a fling or a drag scrolls it into an
     *   intermediate position. If `null` is provided, the search bar will not snap and will remain
     *   in its current state.
     * @param flingAnimationSpec an optional [DecayAnimationSpec] that defines how to fling the
     *   search bar when the user flings the search bar itself, or the content beneath it. If `null`
     *   is provided, the search bar will not continue to animate its offset based on the scroll
     *   velocity.
     * @param reverseLayout indicates that this behavior is applied to a scrollable content that has
     *   a reversed direction of scrolling and layout.
     */
    @Deprecated(
        message =
            "Use the enterAlwaysSearchBarScrollBehavior overload without reverseLayout, or the " +
                "overload taking a ScrollableState for reversed or pre-scrolled layouts.",
        level = DeprecationLevel.WARNING,
    )
    @Composable
    public fun enterAlwaysSearchBarScrollBehavior(
        scrollState: SearchBarScrollState = rememberSearchBarScrollState(),
        canScroll: () -> Boolean = { true },
        // TODO Load the motionScheme tokens from the component tokens file
        snapAnimationSpec: AnimationSpec<Float>? = MotionSchemeKeyTokens.DefaultEffects.value(),
        flingAnimationSpec: DecayAnimationSpec<Float>? = rememberSplineBasedDecay(),
        reverseLayout: Boolean = false,
    ): SearchBarScrollBehavior =
        remember(scrollState, canScroll, snapAnimationSpec, flingAnimationSpec, reverseLayout) {
            LegacyEnterAlwaysSearchBarScrollBehavior(
                scrollState = scrollState,
                canScroll = canScroll,
                reverseLayout = reverseLayout,
                snapAnimationSpec = snapAnimationSpec,
                flingAnimationSpec = flingAnimationSpec,
            )
        }

    /**
     * Returns a [SearchBarScrollBehavior]. A search bar that is set up with this behavior will
     * immediately scroll upward off-screen when the content is pulled up, and will immediately
     * appear when the content is pulled down.
     *
     * This overload is intended for use cases with scrollable containers (such as
     * [androidx.compose.foundation.lazy.LazyColumn], a [Column] with
     * [androidx.compose.foundation.verticalScroll], or any other container that implements
     * [ScrollableState]) when the content is pre-scrolled or uses
     * `reverseLayout`/`reverseScrolling`, as it reads [scrollableState] to keep
     * [SearchBarScrollState.overlappedFraction] accurate for these scroll states.
     *
     * A [SearchTopAppBar] with reverse scrolling looks like:
     *
     * @sample androidx.compose.material3.samples.EnterAlwaysSearchBarWithReverseScrollingSample
     *
     * The returned [SearchBarScrollBehavior] is remembered across compositions.
     *
     * @param scrollableState the [ScrollableState] of the scrollable content beneath the search
     *   bar, used to determine whether the content is at its top edge (no content scrolled behind
     *   the search bar). Custom [ScrollableState] implementations must provide a non-null
     *   [ScrollableState.scrollIndicatorState] for accurate overlap tracking.
     * @param scrollState the state object to be used to control or observe the search bar's scroll
     *   state. See [rememberSearchBarScrollState] for a state that is remembered across
     *   compositions.
     * @param canScroll a callback used to determine whether scroll events are to be handled by this
     *   [SearchBarScrollBehavior].
     * @param snapAnimationSpec an optional [AnimationSpec] that defines how the search bar's scroll
     *   offset snaps to either its limit or 0 when a fling or a drag scrolls it into an
     *   intermediate position. If `null` is provided, the search bar will not snap and will remain
     *   in its current state.
     * @param flingAnimationSpec an optional [DecayAnimationSpec] that defines how to fling the
     *   search bar when the user flings the search bar itself, or the content beneath it. If `null`
     *   is provided, the search bar will not continue to animate its offset based on the scroll
     *   velocity.
     */
    @Composable
    public fun enterAlwaysSearchBarScrollBehavior(
        scrollableState: ScrollableState,
        scrollState: SearchBarScrollState = rememberSearchBarScrollState(),
        canScroll: () -> Boolean = { true },
        // TODO Load the motionScheme tokens from the component tokens file
        snapAnimationSpec: AnimationSpec<Float>? = MotionSchemeKeyTokens.DefaultEffects.value(),
        flingAnimationSpec: DecayAnimationSpec<Float>? = rememberSplineBasedDecay(),
    ): SearchBarScrollBehavior {
        DisposableEffect(scrollState, scrollableState) {
            val provider = { scrollableState.scrollIndicatorState?.scrollOffset }
            scrollState.contentScrollOffsetProvider = provider
            onDispose {
                if (scrollState.contentScrollOffsetProvider === provider) {
                    scrollState.contentScrollOffsetProvider = null
                }
            }
        }
        return remember(scrollState, canScroll, snapAnimationSpec, flingAnimationSpec) {
            EnterAlwaysSearchBarScrollBehavior(
                scrollState = scrollState,
                canScroll = canScroll,
                snapAnimationSpec = snapAnimationSpec,
                flingAnimationSpec = flingAnimationSpec,
            )
        }
    }

    @Deprecated(
        message =
            "Use `enterAlwaysSearchBarScrollBehavior` that accepts a `SearchBarScrollState` " +
                "parameter.",
        level = DeprecationLevel.WARNING,
    )
    @Composable
    public fun enterAlwaysSearchBarScrollBehavior(
        initialOffset: Float = 0f,
        initialOffsetLimit: Float = -Float.MAX_VALUE,
        initialContentOffset: Float = 0f,
        canScroll: () -> Boolean = { true },
        // TODO Load the motionScheme tokens from the component tokens file
        snapAnimationSpec: AnimationSpec<Float>? = MotionSchemeKeyTokens.DefaultEffects.value(),
        flingAnimationSpec: DecayAnimationSpec<Float>? = rememberSplineBasedDecay(),
        reverseLayout: Boolean = false,
    ): SearchBarScrollBehavior =
        enterAlwaysSearchBarScrollBehavior(
            scrollState =
                rememberSearchBarScrollState(
                    initialScrollOffset = initialOffset,
                    initialScrollOffsetLimit = initialOffsetLimit,
                    initialContentOffset = initialContentOffset,
                ),
            canScroll = canScroll,
            snapAnimationSpec = snapAnimationSpec,
            flingAnimationSpec = flingAnimationSpec,
            reverseLayout = reverseLayout,
        )

    /**
     * Creates a [SearchBarColors] that represents the different colors used in parts of the search
     * bar.
     *
     * @param containerColor the container color of the search bar
     * @param dividerColor the color of the divider between the input field and the search results
     * @param inputFieldColors the colors of the input field. This can be accessed using
     *   [SearchBarColors.inputFieldColors] and should be passed to the `inputField` slot of the
     *   search bar.
     */
    @Composable
    public fun colors(
        containerColor: Color = SearchBarTokens.ContainerColor.value,
        dividerColor: Color = SearchViewTokens.DividerColor.value,
        inputFieldColors: TextFieldColors = inputFieldColors(),
    ): SearchBarColors =
        SearchBarColors(
            containerColor = containerColor,
            dividerColor = dividerColor,
            inputFieldColors = inputFieldColors,
        )

    /**
     * Creates a [SearchBarColors] that represents the different colors used in parts of the search
     * bar based on [SearchBarState].
     *
     * This should be used in conjunction with an [ExpandedFullScreenContainedSearchBar] and this
     * value's [inputFieldColors] passed to the associated [InputField].
     *
     * @param state the state of the search bar.
     */
    @Composable
    public fun containedColors(state: SearchBarState): SearchBarColors {
        val containerColor =
            if (state.isExpanded) {
                fullScreenContainedSearchBarColor
            } else {
                collapsedContainedSearchBarColor
            }
        return colors(
            containerColor = containerColor,
            inputFieldColors =
                inputFieldColors(
                    focusedContainerColor = collapsedContainedSearchBarColor,
                    unfocusedContainerColor = collapsedContainedSearchBarColor,
                    disabledContainerColor = collapsedContainedSearchBarColor,
                ),
        )
    }

    /**
     * Creates a [SearchTopAppBarColors] representing the colors used in parts of a
     * [SearchTopAppBar].
     *
     * [scrolledSearchBarContainerColor] and [scrolledAppBarContainerColor] apply when content
     * beneath the app bar is scrolled behind it, as reported by
     * [SearchBarScrollState.overlappedFraction] on the [SearchBarScrollBehavior] passed to
     * [SearchTopAppBar] (matching [TopAppBarColors.scrolledContainerColor]). They are not used when
     * no scroll behavior is provided.
     *
     * @param searchBarColors the search bar colors
     * @param scrolledSearchBarContainerColor the container color of the search bar when content is
     *   scrolled behind the app bar. Use [Color.Unspecified] to keep the container color of
     *   [searchBarColors].
     * @param appBarContainerColor the app bar container color
     * @param scrolledAppBarContainerColor the app bar container color when content is scrolled
     *   behind the app bar. Use [Color.Unspecified] to keep [appBarContainerColor].
     * @param appBarNavigationIconColor the color used for the app bar navigation icon
     * @param appBarActionIconColor the color used for the app bar action icons
     * @return the resulting [SearchTopAppBarColors] used for a [SearchTopAppBar]
     */
    @ExperimentalMaterial3Api
    @Composable
    public fun searchTopAppBarColors(
        searchBarColors: SearchBarColors = colors(),
        scrolledSearchBarContainerColor: Color = AppBarTokens.SearchOnScrollContainerColor.value,
        appBarContainerColor: Color = AppBarTokens.ContainerColor.value,
        scrolledAppBarContainerColor: Color = AppBarTokens.OnScrollContainerColor.value,
        appBarNavigationIconColor: Color = AppBarTokens.LeadingIconColor.value,
        appBarActionIconColor: Color = AppBarTokens.TrailingIconColor.value,
    ): SearchTopAppBarColors =
        SearchTopAppBarColors(
            searchBarColors = searchBarColors,
            scrolledSearchBarContainerColor = scrolledSearchBarContainerColor,
            appBarContainerColor = appBarContainerColor,
            scrolledAppBarContainerColor = scrolledAppBarContainerColor,
            appBarNavigationIconColor = appBarNavigationIconColor,
            appBarActionIconColor = appBarActionIconColor,
        )

    @Deprecated(message = "Renamed to `searchTopAppBarColors` for use with `SearchTopAppBar`.")
    @Suppress("DEPRECATION")
    @ExperimentalMaterial3Api
    @Composable
    public fun appBarWithSearchColors(
        searchBarColors: SearchBarColors = colors(),
        scrolledSearchBarContainerColor: Color = AppBarTokens.SearchOnScrollContainerColor.value,
        appBarContainerColor: Color = AppBarTokens.ContainerColor.value,
        scrolledAppBarContainerColor: Color = AppBarTokens.OnScrollContainerColor.value,
        appBarNavigationIconColor: Color = AppBarTokens.LeadingIconColor.value,
        appBarActionIconColor: Color = AppBarTokens.TrailingIconColor.value,
    ): AppBarWithSearchColors =
        AppBarWithSearchColors(
            searchBarColors = searchBarColors,
            scrolledSearchBarContainerColor = scrolledSearchBarContainerColor,
            appBarContainerColor = appBarContainerColor,
            scrolledAppBarContainerColor = scrolledAppBarContainerColor,
            appBarNavigationIconColor = appBarNavigationIconColor,
            appBarActionIconColor = appBarActionIconColor,
        )

    /**
     * Creates a [TextFieldColors] that represents the different colors used in the search bar input
     * field in different states.
     *
     * Only a subset of the full list of [TextFieldColors] parameters are used in the input field.
     * All other parameters have no effect.
     *
     * @param focusedTextColor the color used for the input text of this input field when focused
     * @param unfocusedTextColor the color used for the input text of this input field when not
     *   focused
     * @param disabledTextColor the color used for the input text of this input field when disabled
     * @param cursorColor the cursor color for this input field
     * @param selectionColors the colors used when the input text of this input field is selected
     * @param focusedLeadingIconColor the leading icon color for this input field when focused
     * @param unfocusedLeadingIconColor the leading icon color for this input field when not focused
     * @param disabledLeadingIconColor the leading icon color for this input field when disabled
     * @param focusedTrailingIconColor the trailing icon color for this input field when focused
     * @param unfocusedTrailingIconColor the trailing icon color for this input field when not
     *   focused
     * @param disabledTrailingIconColor the trailing icon color for this input field when disabled
     * @param focusedPlaceholderColor the placeholder color for this input field when focused
     * @param unfocusedPlaceholderColor the placeholder color for this input field when not focused
     * @param disabledPlaceholderColor the placeholder color for this input field when disabled
     * @param focusedPrefixColor the prefix color for this input field when focused
     * @param unfocusedPrefixColor the prefix color for this input field when not focused
     * @param disabledPrefixColor the prefix color for this input field when disabled
     * @param focusedSuffixColor the suffix color for this input field when focused
     * @param unfocusedSuffixColor the suffix color for this input field when not focused
     * @param disabledSuffixColor the suffix color for this input field when disabled
     * @param focusedContainerColor the container color for this input field when focused
     * @param unfocusedContainerColor the container color for this input field when not focused
     * @param disabledContainerColor the container color for this input field when disabled
     */
    @Composable
    public fun inputFieldColors(
        focusedTextColor: Color = SearchBarTokens.InputTextColor.value,
        unfocusedTextColor: Color = SearchBarTokens.InputTextColor.value,
        disabledTextColor: Color =
            FilledTextFieldTokens.DisabledInputColor.value.copy(
                alpha = FilledTextFieldTokens.DisabledInputOpacity
            ),
        cursorColor: Color = FilledTextFieldTokens.CaretColor.value,
        selectionColors: TextSelectionColors = LocalTextSelectionColors.current,
        focusedLeadingIconColor: Color = SearchBarTokens.LeadingIconColor.value,
        unfocusedLeadingIconColor: Color = SearchBarTokens.LeadingIconColor.value,
        disabledLeadingIconColor: Color =
            FilledTextFieldTokens.DisabledLeadingIconColor.value.copy(
                alpha = FilledTextFieldTokens.DisabledLeadingIconOpacity
            ),
        focusedTrailingIconColor: Color = SearchBarTokens.TrailingIconColor.value,
        unfocusedTrailingIconColor: Color = SearchBarTokens.TrailingIconColor.value,
        disabledTrailingIconColor: Color =
            FilledTextFieldTokens.DisabledTrailingIconColor.value.copy(
                alpha = FilledTextFieldTokens.DisabledTrailingIconOpacity
            ),
        focusedPlaceholderColor: Color = SearchBarTokens.SupportingTextColor.value,
        unfocusedPlaceholderColor: Color = SearchBarTokens.SupportingTextColor.value,
        disabledPlaceholderColor: Color =
            FilledTextFieldTokens.DisabledInputColor.value.copy(
                alpha = FilledTextFieldTokens.DisabledInputOpacity
            ),
        focusedPrefixColor: Color = FilledTextFieldTokens.InputPrefixColor.value,
        unfocusedPrefixColor: Color = FilledTextFieldTokens.InputPrefixColor.value,
        disabledPrefixColor: Color =
            FilledTextFieldTokens.InputPrefixColor.value.copy(
                alpha = FilledTextFieldTokens.DisabledInputOpacity
            ),
        focusedSuffixColor: Color = FilledTextFieldTokens.InputSuffixColor.value,
        unfocusedSuffixColor: Color = FilledTextFieldTokens.InputSuffixColor.value,
        disabledSuffixColor: Color =
            FilledTextFieldTokens.InputSuffixColor.value.copy(
                alpha = FilledTextFieldTokens.DisabledInputOpacity
            ),
        focusedContainerColor: Color = Color.Transparent,
        unfocusedContainerColor: Color = Color.Transparent,
        disabledContainerColor: Color = Color.Transparent,
    ): TextFieldColors =
        TextFieldDefaults.colors(
            focusedTextColor = focusedTextColor,
            unfocusedTextColor = unfocusedTextColor,
            disabledTextColor = disabledTextColor,
            cursorColor = cursorColor,
            selectionColors = selectionColors,
            focusedLeadingIconColor = focusedLeadingIconColor,
            unfocusedLeadingIconColor = unfocusedLeadingIconColor,
            disabledLeadingIconColor = disabledLeadingIconColor,
            focusedTrailingIconColor = focusedTrailingIconColor,
            unfocusedTrailingIconColor = unfocusedTrailingIconColor,
            disabledTrailingIconColor = disabledTrailingIconColor,
            focusedPlaceholderColor = focusedPlaceholderColor,
            unfocusedPlaceholderColor = unfocusedPlaceholderColor,
            disabledPlaceholderColor = disabledPlaceholderColor,
            focusedPrefixColor = focusedPrefixColor,
            unfocusedPrefixColor = unfocusedPrefixColor,
            disabledPrefixColor = disabledPrefixColor,
            focusedSuffixColor = focusedSuffixColor,
            unfocusedSuffixColor = unfocusedSuffixColor,
            disabledSuffixColor = disabledSuffixColor,
            focusedContainerColor = focusedContainerColor,
            unfocusedContainerColor = unfocusedContainerColor,
            disabledContainerColor = disabledContainerColor,
        )

    /**
     * A text field to input a query in a search bar.
     *
     * This overload of [InputField] uses [TextFieldState] to keep track of the text content and
     * position of the cursor or selection, and [SearchBarState] to keep track of the state of the
     * search bar. It should be used with the search bar APIs which also accept a [SearchBarState].
     *
     * @param textFieldState [TextFieldState] that holds the internal editing state of the input
     *   field.
     * @param searchBarState the state of the search bar as a whole.
     * @param onSearch the callback to be invoked when the input service triggers the
     *   [ImeAction.Search] action. The current query in the [textFieldState] comes as a parameter
     *   of the callback.
     * @param modifier the [Modifier] to be applied to this input field.
     * @param enabled the enabled state of this input field. When `false`, this component will not
     *   respond to user input, and it will appear visually disabled and disabled to accessibility
     *   services.
     * @param readOnly controls the editable state of the input field. When `true`, the field cannot
     *   be modified. However, a user can focus it and copy text from it.
     * @param textStyle the style to be applied to the input text. Defaults to [LocalTextStyle].
     * @param placeholder the placeholder to be displayed when the input text is empty.
     * @param leadingIcon the leading icon to be displayed at the start of the input field.
     * @param trailingIcon the trailing icon to be displayed at the end of the input field.
     * @param prefix the optional prefix to be displayed before the input text.
     * @param suffix the optional suffix to be displayed after the input text.
     * @param inputTransformation optional [InputTransformation] that will be used to transform
     *   changes to the [TextFieldState] made by the user. The transformation will be applied to
     *   changes made by hardware and software keyboard events, pasting or dropping text,
     *   accessibility services, and tests. The transformation will _not_ be applied when changing
     *   the [textFieldState] programmatically, or when the transformation is changed. If the
     *   transformation is changed on an existing text field, it will be applied to the next user
     *   edit. The transformation will not immediately affect the current [textFieldState].
     * @param outputTransformation optional [OutputTransformation] that transforms how the contents
     *   of the text field are presented.
     * @param scrollState scroll state that manages the horizontal scroll of the input field.
     * @param shape the shape of the input field.
     * @param colors [TextFieldColors] that will be used to resolve the colors used for this input
     *   field in different states. See [SearchBarDefaults.inputFieldColors].
     * @param interactionSource an optional hoisted [MutableInteractionSource] for observing and
     *   emitting [Interaction]s for this input field. You can use this to change the search bar's
     *   appearance or preview the search bar in different states. Note that if `null` is provided,
     *   interactions will still happen internally.
     * @param keyboardOptions software keyboard options that contains configuration such as
     *   [KeyboardType]. Note that the [ImeAction] will always be overwritten with
     *   [ImeAction.Search].
     * @param lineLimits whether the text field should be [TextFieldLineLimits.SingleLine], scroll
     *   horizontally, and ignore newlines; or [TextFieldLineLimits.MultiLine] and grow and scroll
     *   vertically.
     */
    @Composable
    public fun InputField(
        textFieldState: TextFieldState,
        searchBarState: SearchBarState,
        onSearch: (String) -> Unit,
        modifier: Modifier = Modifier,
        enabled: Boolean = true,
        readOnly: Boolean = false,
        textStyle: TextStyle = LocalTextStyle.current,
        placeholder: @Composable (() -> Unit)? = null,
        leadingIcon: @Composable (() -> Unit)? = null,
        trailingIcon: @Composable (() -> Unit)? = null,
        prefix: @Composable (() -> Unit)? = null,
        suffix: @Composable (() -> Unit)? = null,
        inputTransformation: InputTransformation? = null,
        outputTransformation: OutputTransformation? = null,
        scrollState: ScrollState = rememberScrollState(),
        shape: Shape = inputFieldShape,
        colors: TextFieldColors = inputFieldColors(),
        interactionSource: MutableInteractionSource? = null,
        keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
        lineLimits: TextFieldLineLimits = TextFieldLineLimits.SingleLine,
    ) {
        @Suppress("NAME_SHADOWING")
        val interactionSource = interactionSource ?: remember { MutableInteractionSource() }

        /*
        Relationship between focus and expansion state:
            * In touch mode, the two are coupled:
                * Text field gains focus => search bar expands
                * Search bar collapses => text field loses focus
            * In non-touch/keyboard mode, they are independent. Instead, expansion triggers when:
                * the user starts typing
                * the user presses the down direction key
         */
        val focused by interactionSource.collectIsFocusedAsState()
        val focusManager = LocalFocusManager.current
        val isInTouchMode = LocalInputModeManager.current.inputMode == InputMode.Touch

        val searchSemantics = getString(Strings.SearchBarSearch)
        val suggestionsAvailableSemantics = getString(Strings.SuggestionsAvailable)

        val textColor =
            textStyle.color.takeOrElse {
                colors.textColor(enabled, isError = false, focused = focused)
            }
        val mergedTextStyle = textStyle.merge(TextStyle(color = textColor))

        val coroutineScope = rememberCoroutineScope()

        BasicTextField(
            state = textFieldState,
            modifier =
                modifier
                    .onPreviewKeyEvent {
                        val expandOnDownKey = !isInTouchMode && !searchBarState.isExpanded
                        if (
                            expandOnDownKey &&
                                (it.key == Key.DirectionDown || it.key == Key.NumPadDirectionDown)
                        ) {
                            coroutineScope.launch { searchBarState.animateToExpanded() }
                            return@onPreviewKeyEvent true
                        }
                        // Make sure arrow key down moves to list of suggestions.
                        if (
                            searchBarState.isExpanded &&
                                (it.key == Key.DirectionDown || it.key == Key.NumPadDirectionDown)
                        ) {
                            focusManager.moveFocus(FocusDirection.Down)
                            return@onPreviewKeyEvent true
                        }
                        false
                    }
                    .sizeIn(
                        minWidth = SearchBarMinWidth,
                        maxWidth = SearchBarMaxWidth,
                        minHeight = InputFieldHeight,
                    )
                    .onFocusChanged {
                        if (it.isFocused && isInTouchMode) {
                            coroutineScope.launch { searchBarState.animateToExpanded() }
                        }
                    }
                    .semantics {
                        contentDescription = searchSemantics
                        if (searchBarState.isExpanded) {
                            stateDescription = suggestionsAvailableSemantics
                        }
                    },
            enabled = enabled,
            readOnly = readOnly,
            lineLimits = lineLimits,
            textStyle = mergedTextStyle,
            cursorBrush = SolidColor(colors.cursorColor(isError = false)),
            keyboardOptions = keyboardOptions.merge(KeyboardOptions(imeAction = ImeAction.Search)),
            onKeyboardAction = { onSearch(textFieldState.text.toString()) },
            interactionSource = interactionSource,
            inputTransformation = inputTransformation,
            outputTransformation = outputTransformation,
            scrollState = scrollState,
            decorator =
                TextFieldDefaults.decorator(
                    state = textFieldState,
                    enabled = enabled,
                    lineLimits = lineLimits,
                    outputTransformation = outputTransformation,
                    interactionSource = interactionSource,
                    placeholder = placeholder,
                    leadingIcon =
                        leadingIcon?.let { leading ->
                            { Box(Modifier.offset(x = SearchBarIconOffsetX)) { leading() } }
                        },
                    trailingIcon =
                        trailingIcon?.let { trailing ->
                            { Box(Modifier.offset(x = -SearchBarIconOffsetX)) { trailing() } }
                        },
                    prefix = prefix,
                    suffix = suffix,
                    colors = colors,
                    contentPadding = TextFieldDefaults.contentPaddingWithoutLabel(),
                    container = {
                        val containerColor =
                            animateColorAsState(
                                targetValue =
                                    colors.containerColor(
                                        enabled = enabled,
                                        isError = false,
                                        focused = focused,
                                    ),
                                animationSpec = MotionSchemeKeyTokens.FastEffects.value(),
                            )
                        Box(
                            Modifier.textFieldBackground(containerColor::value, shape)
                                .then(
                                    if (
                                        !isInTouchMode &&
                                            LocalRippleThemeConfiguration.current.focus is
                                                RippleThemeConfiguration.Focus.InsetRing
                                    ) {
                                        Modifier.indication(
                                            interactionSource,
                                            ripple(
                                                focusRingShape = shape,
                                                enablePressIndication = false,
                                                enableFocusIndication = true,
                                                enableDragIndication = false,
                                                enableHoverIndication = false,
                                            ),
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                        )
                    },
                ),
        )

        // Most expansions from touch happen via `onFocusChanged` above, but in a mixed
        // keyboard-touch flow, the user can focus via keyboard (with no expansion),
        // and subsequent touches won't change focus state. So this effect is needed as well.
        DetectClickFromInteractionSource(interactionSource) {
            if (!searchBarState.isExpanded) {
                coroutineScope.launch { searchBarState.animateToExpanded() }
            }
        }

        // Expand search bar if the user starts typing
        LaunchedEffect(searchBarState, textFieldState) {
            if (!searchBarState.isExpanded) {
                var prevLength = textFieldState.text.length
                snapshotFlow { textFieldState.text }
                    .onEach {
                        val currLength = it.length
                        if (currLength > prevLength && focused && !searchBarState.isExpanded) {
                            // Don't use LaunchedEffect's coroutine because
                            // cancelling the animation shouldn't cancel the Flow
                            coroutineScope.launch { searchBarState.animateToExpanded() }
                        }
                        prevLength = currLength
                    }
                    .collect {}
            }
        }

        val shouldClearFocusOnCollapse = !searchBarState.isExpanded && focused && isInTouchMode
        LaunchedEffect(searchBarState.isExpanded) {
            if (shouldClearFocusOnCollapse) {
                // Not strictly needed according to the motion spec, but since the animation
                // already has a delay, this works around b/261632544.
                delay(AnimationDelayMillis.toLong())
                focusManager.clearFocus()
            }
        }
    }

    /**
     * A text field to input a query in a search bar.
     *
     * This overload of [InputField] uses [TextFieldState] to keep track of the text content and
     * position of the cursor or selection, and [expanded] and [onExpandedChange] to keep track of
     * the state of the search bar. It should be used with the search bar APIs which also accept
     * [expanded] and [onExpandedChange].
     *
     * @param state [TextFieldState] that holds the internal editing state of the input field.
     * @param onSearch the callback to be invoked when the input service triggers the
     *   [ImeAction.Search] action. The current query in the [state] comes as a parameter of the
     *   callback.
     * @param expanded whether the search bar is expanded and showing search results.
     * @param onExpandedChange the callback to be invoked when the search bar's expanded state is
     *   changed.
     * @param modifier the [Modifier] to be applied to this input field.
     * @param enabled the enabled state of this input field. When `false`, this component will not
     *   respond to user input, and it will appear visually disabled and disabled to accessibility
     *   services.
     * @param readOnly controls the editable state of the input field. When `true`, the field cannot
     *   be modified. However, a user can focus it and copy text from it.
     * @param textStyle the style to be applied to the input text. Defaults to [LocalTextStyle].
     * @param placeholder the placeholder to be displayed when the input text is empty.
     * @param leadingIcon the leading icon to be displayed at the start of the input field.
     * @param trailingIcon the trailing icon to be displayed at the end of the input field.
     * @param prefix the optional prefix to be displayed before the input text.
     * @param suffix the optional suffix to be displayed after the input text.
     * @param inputTransformation optional [InputTransformation] that will be used to transform
     *   changes to the [TextFieldState] made by the user. The transformation will be applied to
     *   changes made by hardware and software keyboard events, pasting or dropping text,
     *   accessibility services, and tests. The transformation will _not_ be applied when changing
     *   the [state] programmatically, or when the transformation is changed. If the transformation
     *   is changed on an existing text field, it will be applied to the next user edit. The
     *   transformation will not immediately affect the current [state].
     * @param outputTransformation optional [OutputTransformation] that transforms how the contents
     *   of the text field are presented.
     * @param scrollState scroll state that manages the horizontal scroll of the input field.
     * @param shape the shape of the input field.
     * @param colors [TextFieldColors] that will be used to resolve the colors used for this input
     *   field in different states. See [SearchBarDefaults.inputFieldColors].
     * @param interactionSource an optional hoisted [MutableInteractionSource] for observing and
     *   emitting [Interaction]s for this input field. You can use this to change the search bar's
     *   appearance or preview the search bar in different states. Note that if `null` is provided,
     *   interactions will still happen internally.
     */
    @Deprecated(message = "Use SearchBarDefaults.InputField with SearchBarState.")
    @ExperimentalMaterial3Api
    @Composable
    public fun InputField(
        state: TextFieldState,
        onSearch: (String) -> Unit,
        expanded: Boolean,
        onExpandedChange: (Boolean) -> Unit,
        modifier: Modifier = Modifier,
        enabled: Boolean = true,
        readOnly: Boolean = false,
        textStyle: TextStyle = LocalTextStyle.current,
        placeholder: @Composable (() -> Unit)? = null,
        leadingIcon: @Composable (() -> Unit)? = null,
        trailingIcon: @Composable (() -> Unit)? = null,
        prefix: @Composable (() -> Unit)? = null,
        suffix: @Composable (() -> Unit)? = null,
        inputTransformation: InputTransformation? = null,
        outputTransformation: OutputTransformation? = null,
        scrollState: ScrollState = rememberScrollState(),
        shape: Shape = inputFieldShape,
        colors: TextFieldColors = inputFieldColors(),
        interactionSource: MutableInteractionSource? = null,
    ) {
        @Suppress("NAME_SHADOWING")
        val interactionSource = interactionSource ?: remember { MutableInteractionSource() }

        val focused = interactionSource.collectIsFocusedAsState().value
        val focusRequester = remember { FocusRequester() }
        val focusManager = LocalFocusManager.current

        val searchSemantics = getString(Strings.SearchBarSearch)
        val suggestionsAvailableSemantics = getString(Strings.SuggestionsAvailable)

        val textColor =
            textStyle.color.takeOrElse {
                colors.textColor(enabled, isError = false, focused = focused)
            }
        val mergedTextStyle = textStyle.merge(TextStyle(color = textColor))

        BasicTextField(
            state = state,
            modifier =
                modifier
                    .sizeIn(
                        minWidth = SearchBarMinWidth,
                        maxWidth = SearchBarMaxWidth,
                        minHeight = InputFieldHeight,
                    )
                    .focusRequester(focusRequester)
                    .onFocusChanged { if (it.isFocused) onExpandedChange(true) }
                    .semantics {
                        contentDescription = searchSemantics
                        if (expanded) {
                            stateDescription = suggestionsAvailableSemantics
                        }
                    },
            enabled = enabled,
            readOnly = readOnly,
            lineLimits = TextFieldLineLimits.SingleLine,
            textStyle = mergedTextStyle,
            cursorBrush = SolidColor(colors.cursorColor(isError = false)),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            onKeyboardAction = { onSearch(state.text.toString()) },
            interactionSource = interactionSource,
            inputTransformation = inputTransformation,
            outputTransformation = outputTransformation,
            scrollState = scrollState,
            decorator =
                TextFieldDefaults.decorator(
                    state = state,
                    enabled = enabled,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    outputTransformation = outputTransformation,
                    interactionSource = interactionSource,
                    placeholder = placeholder,
                    leadingIcon =
                        leadingIcon?.let { leading ->
                            { Box(Modifier.offset(x = SearchBarIconOffsetX)) { leading() } }
                        },
                    trailingIcon =
                        trailingIcon?.let { trailing ->
                            { Box(Modifier.offset(x = -SearchBarIconOffsetX)) { trailing() } }
                        },
                    prefix = prefix,
                    suffix = suffix,
                    colors = colors,
                    contentPadding = TextFieldDefaults.contentPaddingWithoutLabel(),
                    container = {
                        val containerColor =
                            animateColorAsState(
                                targetValue =
                                    colors.containerColor(
                                        enabled = enabled,
                                        isError = false,
                                        focused = focused,
                                    ),
                                animationSpec = MotionSchemeKeyTokens.FastEffects.value(),
                            )
                        Box(
                            Modifier.textFieldBackground(containerColor::value, shape)
                                .then(
                                    if (
                                        LocalRippleThemeConfiguration.current.focus
                                            is RippleThemeConfiguration.Focus.InsetRing
                                    ) {
                                        Modifier.indication(
                                            interactionSource,
                                            ripple(focusRingShape = shape),
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                        )
                    },
                ),
        )

        val shouldClearFocus = !expanded && focused
        LaunchedEffect(expanded) {
            if (shouldClearFocus) {
                // Not strictly needed according to the motion spec, but since the animation
                // already has a delay, this works around b/261632544.
                delay(AnimationDelayMillis.toLong())
                focusManager.clearFocus()
            }
        }
    }

    /**
     * A text field to input a query in a search bar.
     *
     * This overload of [InputField] takes a [query] and [onQueryChange] callback to keep track of
     * the text content. Consider using the overload which takes a [TextFieldState] instead.
     *
     * @param query the query text to be shown in the input field.
     * @param onQueryChange the callback to be invoked when the input service updates the query. An
     *   updated text comes as a parameter of the callback.
     * @param onSearch the callback to be invoked when the input service triggers the
     *   [ImeAction.Search] action. The current [query] comes as a parameter of the callback.
     * @param expanded whether the search bar is expanded and showing search results.
     * @param onExpandedChange the callback to be invoked when the search bar's expanded state is
     *   changed.
     * @param modifier the [Modifier] to be applied to this input field.
     * @param enabled the enabled state of this input field. When `false`, this component will not
     *   respond to user input, and it will appear visually disabled and disabled to accessibility
     *   services.
     * @param placeholder the placeholder to be displayed when the [query] is empty.
     * @param leadingIcon the leading icon to be displayed at the start of the input field.
     * @param trailingIcon the trailing icon to be displayed at the end of the input field.
     * @param colors [TextFieldColors] that will be used to resolve the colors used for this input
     *   field in different states. See [SearchBarDefaults.inputFieldColors].
     * @param interactionSource an optional hoisted [MutableInteractionSource] for observing and
     *   emitting [Interaction]s for this input field. You can use this to change the search bar's
     *   appearance or preview the search bar in different states. Note that if `null` is provided,
     *   interactions will still happen internally.
     */
    @Deprecated(
        message = "Use SearchBarDefaults.InputField with TextFieldState and SearchBarState."
    )
    @ExperimentalMaterial3Api
    @Composable
    public fun InputField(
        query: String,
        onQueryChange: (String) -> Unit,
        onSearch: (String) -> Unit,
        expanded: Boolean,
        onExpandedChange: (Boolean) -> Unit,
        modifier: Modifier = Modifier,
        enabled: Boolean = true,
        placeholder: @Composable (() -> Unit)? = null,
        leadingIcon: @Composable (() -> Unit)? = null,
        trailingIcon: @Composable (() -> Unit)? = null,
        colors: TextFieldColors = inputFieldColors(),
        interactionSource: MutableInteractionSource? = null,
    ) {
        @Suppress("NAME_SHADOWING")
        val interactionSource = interactionSource ?: remember { MutableInteractionSource() }

        val focused = interactionSource.collectIsFocusedAsState().value
        val focusRequester = remember { FocusRequester() }
        val focusManager = LocalFocusManager.current

        val searchSemantics = getString(Strings.SearchBarSearch)
        val suggestionsAvailableSemantics = getString(Strings.SuggestionsAvailable)

        val textColor =
            LocalTextStyle.current.color.takeOrElse {
                colors.textColor(enabled, isError = false, focused = focused)
            }

        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier =
                modifier
                    .sizeIn(
                        minWidth = SearchBarMinWidth,
                        maxWidth = SearchBarMaxWidth,
                        minHeight = InputFieldHeight,
                    )
                    .focusRequester(focusRequester)
                    .onFocusChanged { if (it.isFocused) onExpandedChange(true) }
                    .semantics {
                        contentDescription = searchSemantics
                        if (expanded) {
                            stateDescription = suggestionsAvailableSemantics
                        }
                    },
            enabled = enabled,
            singleLine = true,
            textStyle = LocalTextStyle.current.merge(TextStyle(color = textColor)),
            cursorBrush = SolidColor(colors.cursorColor(isError = false)),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch(query) }),
            interactionSource = interactionSource,
            decorationBox =
                @Composable { innerTextField ->
                    TextFieldDefaults.DecorationBox(
                        value = query,
                        innerTextField = innerTextField,
                        enabled = enabled,
                        singleLine = true,
                        visualTransformation = VisualTransformation.None,
                        interactionSource = interactionSource,
                        placeholder = placeholder,
                        leadingIcon =
                            leadingIcon?.let { leading ->
                                { Box(Modifier.offset(x = SearchBarIconOffsetX)) { leading() } }
                            },
                        trailingIcon =
                            trailingIcon?.let { trailing ->
                                { Box(Modifier.offset(x = -SearchBarIconOffsetX)) { trailing() } }
                            },
                        shape = inputFieldShape,
                        colors = colors,
                        contentPadding = TextFieldDefaults.contentPaddingWithoutLabel(),
                        container = {
                            val containerColor =
                                animateColorAsState(
                                    targetValue =
                                        colors.containerColor(
                                            enabled = enabled,
                                            isError = false,
                                            focused = focused,
                                        ),
                                    animationSpec = MotionSchemeKeyTokens.FastEffects.value(),
                                )
                            Box(
                                Modifier.textFieldBackground(containerColor::value, inputFieldShape)
                            )
                        },
                    )
                },
        )

        val shouldClearFocus = !expanded && focused
        LaunchedEffect(expanded) {
            if (shouldClearFocus) {
                // Not strictly needed according to the motion spec, but since the animation
                // already has a delay, this works around b/261632544.
                delay(AnimationDelayMillis.toLong())
                focusManager.clearFocus()
            }
        }
    }

    @Deprecated(message = "Maintained for binary compatibility", level = HIDDEN)
    @Composable
    public fun colors(
        containerColor: Color = SearchBarTokens.ContainerColor.value,
        dividerColor: Color = SearchViewTokens.DividerColor.value,
    ): SearchBarColors =
        SearchBarColors(
            containerColor = containerColor,
            dividerColor = dividerColor,
            inputFieldColors =
                inputFieldColors(
                    focusedContainerColor = containerColor,
                    unfocusedContainerColor = containerColor,
                    disabledContainerColor = containerColor,
                ),
        )

    @Deprecated("Maintained for binary compatibility", level = HIDDEN)
    @Composable
    public fun inputFieldColors(
        focusedTextColor: Color = SearchBarTokens.InputTextColor.value,
        unfocusedTextColor: Color = SearchBarTokens.InputTextColor.value,
        disabledTextColor: Color =
            FilledTextFieldTokens.DisabledInputColor.value.copy(
                alpha = FilledTextFieldTokens.DisabledInputOpacity
            ),
        cursorColor: Color = FilledTextFieldTokens.CaretColor.value,
        selectionColors: TextSelectionColors = LocalTextSelectionColors.current,
        focusedLeadingIconColor: Color = SearchBarTokens.LeadingIconColor.value,
        unfocusedLeadingIconColor: Color = SearchBarTokens.LeadingIconColor.value,
        disabledLeadingIconColor: Color =
            FilledTextFieldTokens.DisabledLeadingIconColor.value.copy(
                alpha = FilledTextFieldTokens.DisabledLeadingIconOpacity
            ),
        focusedTrailingIconColor: Color = SearchBarTokens.TrailingIconColor.value,
        unfocusedTrailingIconColor: Color = SearchBarTokens.TrailingIconColor.value,
        disabledTrailingIconColor: Color =
            FilledTextFieldTokens.DisabledTrailingIconColor.value.copy(
                alpha = FilledTextFieldTokens.DisabledTrailingIconOpacity
            ),
        focusedPlaceholderColor: Color = SearchBarTokens.SupportingTextColor.value,
        unfocusedPlaceholderColor: Color = SearchBarTokens.SupportingTextColor.value,
        disabledPlaceholderColor: Color =
            FilledTextFieldTokens.DisabledInputColor.value.copy(
                alpha = FilledTextFieldTokens.DisabledInputOpacity
            ),
    ): TextFieldColors =
        inputFieldColors(
            focusedTextColor = focusedTextColor,
            unfocusedTextColor = unfocusedTextColor,
            disabledTextColor = disabledTextColor,
            cursorColor = cursorColor,
            selectionColors = selectionColors,
            focusedLeadingIconColor = focusedLeadingIconColor,
            unfocusedLeadingIconColor = unfocusedLeadingIconColor,
            disabledLeadingIconColor = disabledLeadingIconColor,
            focusedTrailingIconColor = focusedTrailingIconColor,
            unfocusedTrailingIconColor = unfocusedTrailingIconColor,
            disabledTrailingIconColor = disabledTrailingIconColor,
            focusedPlaceholderColor = focusedPlaceholderColor,
            unfocusedPlaceholderColor = unfocusedPlaceholderColor,
            disabledPlaceholderColor = disabledPlaceholderColor,
            focusedPrefixColor = FilledTextFieldTokens.InputPrefixColor.value,
            unfocusedPrefixColor = FilledTextFieldTokens.InputPrefixColor.value,
            disabledPrefixColor =
                FilledTextFieldTokens.InputPrefixColor.value.copy(
                    alpha = FilledTextFieldTokens.DisabledInputOpacity
                ),
            focusedSuffixColor = FilledTextFieldTokens.InputSuffixColor.value,
            unfocusedSuffixColor = FilledTextFieldTokens.InputSuffixColor.value,
            disabledSuffixColor =
                FilledTextFieldTokens.InputSuffixColor.value.copy(
                    alpha = FilledTextFieldTokens.DisabledInputOpacity
                ),
            focusedContainerColor = SearchBarTokens.ContainerColor.value,
            unfocusedContainerColor = SearchBarTokens.ContainerColor.value,
            disabledContainerColor = SearchBarTokens.ContainerColor.value,
        )

    @Deprecated("Maintained for binary compatibility", level = HIDDEN)
    @Composable
    public fun inputFieldColors(
        textColor: Color = SearchBarTokens.InputTextColor.value,
        disabledTextColor: Color =
            FilledTextFieldTokens.DisabledInputColor.value.copy(
                alpha = FilledTextFieldTokens.DisabledInputOpacity
            ),
        cursorColor: Color = FilledTextFieldTokens.CaretColor.value,
        selectionColors: TextSelectionColors = LocalTextSelectionColors.current,
        focusedLeadingIconColor: Color = SearchBarTokens.LeadingIconColor.value,
        unfocusedLeadingIconColor: Color = SearchBarTokens.LeadingIconColor.value,
        disabledLeadingIconColor: Color =
            FilledTextFieldTokens.DisabledLeadingIconColor.value.copy(
                alpha = FilledTextFieldTokens.DisabledLeadingIconOpacity
            ),
        focusedTrailingIconColor: Color = SearchBarTokens.TrailingIconColor.value,
        unfocusedTrailingIconColor: Color = SearchBarTokens.TrailingIconColor.value,
        disabledTrailingIconColor: Color =
            FilledTextFieldTokens.DisabledTrailingIconColor.value.copy(
                alpha = FilledTextFieldTokens.DisabledTrailingIconOpacity
            ),
        placeholderColor: Color = SearchBarTokens.SupportingTextColor.value,
        disabledPlaceholderColor: Color =
            FilledTextFieldTokens.DisabledInputColor.value.copy(
                alpha = FilledTextFieldTokens.DisabledInputOpacity
            ),
    ): TextFieldColors =
        inputFieldColors(
            focusedTextColor = textColor,
            unfocusedTextColor = textColor,
            disabledTextColor = disabledTextColor,
            cursorColor = cursorColor,
            selectionColors = selectionColors,
            focusedLeadingIconColor = focusedLeadingIconColor,
            unfocusedLeadingIconColor = unfocusedLeadingIconColor,
            disabledLeadingIconColor = disabledLeadingIconColor,
            focusedTrailingIconColor = focusedTrailingIconColor,
            unfocusedTrailingIconColor = unfocusedTrailingIconColor,
            disabledTrailingIconColor = disabledTrailingIconColor,
            focusedPlaceholderColor = placeholderColor,
            unfocusedPlaceholderColor = placeholderColor,
            disabledPlaceholderColor = disabledPlaceholderColor,
        )
}

/**
 * Represents the colors used by a search bar.
 *
 * See [SearchBarDefaults.colors] for the default implementation that follows Material
 * specifications.
 */
@Immutable
public class SearchBarColors(
    public val containerColor: Color,
    public val dividerColor: Color,
    public val inputFieldColors: TextFieldColors,
) {
    @Deprecated(
        message = "Use overload that takes `inputFieldColors`",
        replaceWith =
            ReplaceWith("SearchBarColors(containerColor, dividerColor, inputFieldColors)"),
    )
    public constructor(
        containerColor: Color,
        dividerColor: Color,
    ) : this(containerColor, dividerColor, UnspecifiedTextFieldColors)

    /** Returns a copy of this [SearchBarColors], optionally overriding some of the values. */
    public fun copy(
        containerColor: Color = this.containerColor,
        dividerColor: Color = this.dividerColor,
        inputFieldColors: TextFieldColors = this.inputFieldColors,
    ): SearchBarColors =
        SearchBarColors(
            containerColor = containerColor,
            dividerColor = dividerColor,
            inputFieldColors = inputFieldColors,
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SearchBarColors) return false

        if (containerColor != other.containerColor) return false
        if (dividerColor != other.dividerColor) return false
        if (inputFieldColors != other.inputFieldColors) return false

        return true
    }

    override fun hashCode(): Int {
        var result = containerColor.hashCode()
        result = 31 * result + dividerColor.hashCode()
        result = 31 * result + inputFieldColors.hashCode()
        return result
    }
}

/**
 * Colors used by a [SearchTopAppBar].
 *
 * See [SearchBarDefaults.searchTopAppBarColors] for the default implementation that follows
 * Material specifications.
 *
 * [scrolledSearchBarContainerColor] and [scrolledAppBarContainerColor] apply when content beneath
 * the app bar is scrolled behind it, as reported by [SearchBarScrollState.overlappedFraction] on
 * the [SearchBarScrollBehavior] passed to [SearchTopAppBar] (matching
 * [TopAppBarColors.scrolledContainerColor]). They are not used when no scroll behavior is provided.
 *
 * @property searchBarColors the color used for the [SearchBar] of this app bar.
 * @property scrolledSearchBarContainerColor the container color of the search bar when content is
 *   scrolled behind the app bar. Use [Color.Unspecified] to keep the container color of
 *   [searchBarColors].
 * @property appBarContainerColor the app bar container color. Use [Color.Transparent] to have no
 *   color.
 * @property scrolledAppBarContainerColor the app bar container color when content is scrolled
 *   behind the app bar. Use [Color.Unspecified] to keep [appBarContainerColor].
 * @property appBarNavigationIconColor the color used for the app bar navigation icon
 * @property appBarActionIconColor the color used for the app bar action icons
 */
@ExperimentalMaterial3Api
@Immutable
public class SearchTopAppBarColors(
    public val searchBarColors: SearchBarColors,
    public val scrolledSearchBarContainerColor: Color,
    public val appBarContainerColor: Color,
    public val scrolledAppBarContainerColor: Color,
    public val appBarNavigationIconColor: Color,
    public val appBarActionIconColor: Color,
) {
    /**
     * Returns a copy of this `SearchTopAppBarColors`, optionally overriding some of the values.
     *
     * @param searchBarColors the colors used for the [SearchBar] of this app bar
     * @param scrolledSearchBarContainerColor the container color of the search bar when content is
     *   scrolled behind the app bar. Use [Color.Unspecified] to keep the container color of
     *   [searchBarColors].
     * @param appBarContainerColor the app bar container color. Use [Color.Transparent] to have no
     *   color.
     * @param scrolledAppBarContainerColor the app bar container color when content is scrolled
     *   behind the app bar. Use [Color.Unspecified] to keep [appBarContainerColor].
     * @param appBarNavigationIconColor the color used for the app bar navigation icon
     * @param appBarActionIconColor the color used for the app bar action icons
     * @return a copy with the overridden values
     */
    public fun copy(
        searchBarColors: SearchBarColors = this.searchBarColors,
        scrolledSearchBarContainerColor: Color = this.scrolledSearchBarContainerColor,
        appBarContainerColor: Color = this.appBarContainerColor,
        scrolledAppBarContainerColor: Color = this.scrolledAppBarContainerColor,
        appBarNavigationIconColor: Color = this.appBarNavigationIconColor,
        appBarActionIconColor: Color = this.appBarActionIconColor,
    ): SearchTopAppBarColors =
        SearchTopAppBarColors(
            searchBarColors = searchBarColors,
            scrolledSearchBarContainerColor = scrolledSearchBarContainerColor,
            appBarContainerColor = appBarContainerColor,
            scrolledAppBarContainerColor = scrolledAppBarContainerColor,
            appBarNavigationIconColor = appBarNavigationIconColor,
            appBarActionIconColor = appBarActionIconColor,
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SearchTopAppBarColors) return false

        if (searchBarColors != other.searchBarColors) return false
        if (scrolledSearchBarContainerColor != other.scrolledSearchBarContainerColor) return false
        if (appBarContainerColor != other.appBarContainerColor) return false
        if (scrolledAppBarContainerColor != other.scrolledAppBarContainerColor) return false
        if (appBarNavigationIconColor != other.appBarNavigationIconColor) return false
        if (appBarActionIconColor != other.appBarActionIconColor) return false

        return true
    }

    override fun hashCode(): Int {
        var result = searchBarColors.hashCode()
        result = 31 * result + scrolledSearchBarContainerColor.hashCode()
        result = 31 * result + appBarContainerColor.hashCode()
        result = 31 * result + scrolledAppBarContainerColor.hashCode()
        result = 31 * result + appBarNavigationIconColor.hashCode()
        result = 31 * result + appBarActionIconColor.hashCode()
        return result
    }
}

@Deprecated(message = "Renamed to `SearchTopAppBarColors` for use with `SearchTopAppBar`.")
@ExperimentalMaterial3Api
@Immutable
public class AppBarWithSearchColors(
    public val searchBarColors: SearchBarColors,
    public val scrolledSearchBarContainerColor: Color,
    public val appBarContainerColor: Color,
    public val scrolledAppBarContainerColor: Color,
    public val appBarNavigationIconColor: Color,
    public val appBarActionIconColor: Color,
) {

    public constructor(
        searchBarColors: SearchBarColors,
        appBarContainerColor: Color,
        appBarNavigationIconColor: Color,
        appBarActionIconColor: Color,
    ) : this(
        searchBarColors,
        Color.Unspecified,
        appBarContainerColor,
        Color.Unspecified,
        appBarNavigationIconColor,
        appBarActionIconColor,
    )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        @Suppress("DEPRECATION") if (other !is AppBarWithSearchColors) return false

        if (searchBarColors != other.searchBarColors) return false
        if (scrolledSearchBarContainerColor != other.scrolledSearchBarContainerColor) return false
        if (appBarContainerColor != other.appBarContainerColor) return false
        if (scrolledAppBarContainerColor != other.scrolledAppBarContainerColor) return false
        if (appBarNavigationIconColor != other.appBarNavigationIconColor) return false
        if (appBarActionIconColor != other.appBarActionIconColor) return false

        return true
    }

    override fun hashCode(): Int {
        var result = searchBarColors.hashCode()
        result = 31 * result + scrolledSearchBarContainerColor.hashCode()
        result = 31 * result + appBarContainerColor.hashCode()
        result = 31 * result + scrolledAppBarContainerColor.hashCode()
        result = 31 * result + appBarNavigationIconColor.hashCode()
        result = 31 * result + appBarActionIconColor.hashCode()
        return result
    }
}

/**
 * Controls the width of the search bar container inside a [SearchTopAppBar].
 *
 * * [Bounded]: constrains the search bar between 360.dp and 720.dp.
 * * [adaptive]: fills the available space up to 312.dp, stays 312.dp wide while the available space
 *   is between 312.dp and 624.dp, and is 50% of the available space above 624.dp.
 *
 * @sample androidx.compose.material3.samples.DockedSearchBarScaffoldSample
 */
@ExperimentalMaterial3Api
@Immutable
public class SearchBarWidth
internal constructor(internal val isAdaptive: Boolean, internal val maxWidth: Dp) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SearchBarWidth) return false
        if (isAdaptive != other.isAdaptive) return false
        if (maxWidth != other.maxWidth) return false
        return true
    }

    override fun hashCode(): Int {
        var result = isAdaptive.hashCode()
        result = 31 * result + maxWidth.hashCode()
        return result
    }

    override fun toString(): String =
        if (isAdaptive) {
            "SearchBarWidth.adaptive(maxWidth=$maxWidth)"
        } else {
            "SearchBarWidth.Bounded"
        }

    public companion object {
        private val AdaptiveUnspecified: SearchBarWidth =
            SearchBarWidth(isAdaptive = true, maxWidth = Dp.Unspecified)

        /** Constrains the search bar container between 360.dp and 720.dp. */
        public val Bounded: SearchBarWidth =
            SearchBarWidth(isAdaptive = false, maxWidth = Dp.Unspecified)

        /**
         * Sizes the search bar adaptively based on the available space, which is the space between
         * the leading and trailing app bar elements after the horizontal search bar padding.
         *
         * * Up to 312.dp of available space: the search bar fills the available space.
         * * Between 312.dp and 624.dp of available space: the search bar stays 312.dp wide.
         * * Above 624.dp of available space: the search bar is 50% of the available space.
         *
         * The input field is measured at the resulting fixed width, so width modifiers set on the
         * input field itself are ignored.
         *
         * @sample androidx.compose.material3.samples.DockedSearchBarScaffoldSample
         * @param maxWidth maximum width cap for the search bar container, or [Dp.Unspecified] /
         *   [Dp.Infinity] for no upper cap. The cap is applied after the rules above, so a value
         *   below 312.dp also limits the first two ranges.
         * @return a [SearchBarWidth] that sizes the search bar adaptively
         * @throws IllegalArgumentException if [maxWidth] is not positive
         */
        public fun adaptive(maxWidth: Dp = Dp.Unspecified): SearchBarWidth {
            require(maxWidth.isUnspecified || maxWidth > 0.dp) {
                "maxWidth must be > 0.dp or Dp.Unspecified"
            }
            return if (maxWidth.isUnspecified || maxWidth == Dp.Infinity) {
                AdaptiveUnspecified
            } else {
                SearchBarWidth(isAdaptive = true, maxWidth = maxWidth)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
private fun Modifier.appBarSearchBarWidth(searchBarWidth: SearchBarWidth): Modifier =
    if (!searchBarWidth.isAdaptive) {
        this.widthIn(min = SearchBarMinWidth, max = SearchBarMaxWidth)
    } else {
        this then AppBarSearchBarWidthElement(searchBarWidth.maxWidth)
    }

private class AppBarSearchBarWidthElement(private val maxWidth: Dp) :
    ModifierNodeElement<AppBarSearchBarWidthNode>() {
    override fun create(): AppBarSearchBarWidthNode = AppBarSearchBarWidthNode(maxWidth)

    override fun update(node: AppBarSearchBarWidthNode) {
        node.maxWidth = maxWidth
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "appBarSearchBarWidth"
        properties["maxWidth"] = maxWidth
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AppBarSearchBarWidthElement) return false
        return maxWidth == other.maxWidth
    }

    override fun hashCode(): Int = maxWidth.hashCode()
}

private class AppBarSearchBarWidthNode(var maxWidth: Dp) : LayoutModifierNode, Modifier.Node() {

    private fun Density.calculateTargetWidth(availableWidth: Int): Int {
        val breakpointPx = SearchBarAdaptiveWidthBreakpoint.roundToPx()
        val targetWidth =
            if (availableWidth == Constraints.Infinity) {
                breakpointPx
            } else if (availableWidth <= breakpointPx) {
                availableWidth
            } else {
                max(breakpointPx, (availableWidth * SearchBarAdaptiveWidthFraction).roundToInt())
            }
        return if (maxWidth.isSpecified) {
            targetWidth.coerceAtMost(maxWidth.roundToPx())
        } else {
            targetWidth
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val finalWidth = constraints.constrainWidth(calculateTargetWidth(constraints.maxWidth))
        val placeable =
            measurable.measure(constraints.copy(minWidth = finalWidth, maxWidth = finalWidth))
        return layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int,
    ): Int =
        measurable
            .minIntrinsicWidth(height)
            .coerceAtMost(calculateTargetWidth(Constraints.Infinity))

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int,
    ): Int = calculateTargetWidth(Constraints.Infinity)
}

/**
 * Represents the container color used for the search bar.
 *
 * A [colorTransitionFraction] provides a percentage value that can be used to generate a color.
 *
 * @param colorTransitionFraction a `0.0` to `1.0` value that represents a color transition
 *   percentage
 */
@OptIn(ExperimentalMaterial3Api::class)
@Stable
internal fun SearchTopAppBarColors.searchBarContainerColor(colorTransitionFraction: Float): Color {
    if (scrolledSearchBarContainerColor == Color.Unspecified) {
        return searchBarColors.containerColor
    }
    return androidx.compose.ui.graphics.lerp(
        searchBarColors.containerColor,
        scrolledSearchBarContainerColor,
        FastOutLinearInEasing.transform(colorTransitionFraction),
    )
}

private fun getSearchBarContainerColor(
    colorTransitionFraction: Float,
    searchBarContainerColor: Color,
    scrolledSearchBarContainerColor: Color,
): Color {
    if (scrolledSearchBarContainerColor == Color.Unspecified) {
        return searchBarContainerColor
    }
    return androidx.compose.ui.graphics.lerp(
        searchBarContainerColor,
        scrolledSearchBarContainerColor,
        FastOutLinearInEasing.transform(colorTransitionFraction),
    )
}

/**
 * Represents the container color used for the app bar.
 *
 * A [colorTransitionFraction] provides a percentage value that can be used to generate a color.
 *
 * @param colorTransitionFraction a `0.0` to `1.0` value that represents a color transition
 *   percentage
 */
@OptIn(ExperimentalMaterial3Api::class)
@Stable
internal fun SearchTopAppBarColors.appBarContainerColor(colorTransitionFraction: Float): Color {
    if (scrolledAppBarContainerColor == Color.Unspecified) {
        return appBarContainerColor
    }
    return androidx.compose.ui.graphics.lerp(
        appBarContainerColor,
        scrolledAppBarContainerColor,
        FastOutLinearInEasing.transform(colorTransitionFraction),
    )
}

private fun getAppBarContainerColor(
    colorTransitionFraction: Float,
    appBarContainerColor: Color,
    scrolledAppBarContainerColor: Color,
): Color {
    if (scrolledAppBarContainerColor == Color.Unspecified) {
        return appBarContainerColor
    }
    return androidx.compose.ui.graphics.lerp(
        appBarContainerColor,
        scrolledAppBarContainerColor,
        FastOutLinearInEasing.transform(colorTransitionFraction),
    )
}

@Suppress("DEPRECATION")
@Deprecated(
    message = "Use overload which takes inputField as a parameter",
    replaceWith =
        ReplaceWith(
            "SearchBar(\n" +
                "    inputField = {\n" +
                "        SearchBarDefaults.InputField(\n" +
                "            textFieldState = textFieldState,\n" +
                "            searchBarState = searchBarState,\n" +
                "            onSearch = onSearch,\n" +
                "            modifier = modifier,\n" +
                "            enabled = enabled,\n" +
                "            readOnly = readOnly,\n" +
                "            textStyle = textStyle,\n" +
                "            placeholder = placeholder,\n" +
                "            leadingIcon = leadingIcon,\n" +
                "            trailingIcon = trailingIcon,\n" +
                "            prefix = prefix,\n" +
                "            suffix = suffix,\n" +
                "            inputTransformation = inputTransformation,\n" +
                "            outputTransformation = outputTransformation,\n" +
                "            scrollState = scrollState,\n" +
                "            shape = shape,\n" +
                "            colors = colors,\n" +
                "            interactionSource = interactionSource,\n" +
                "            keyboardOptions = keyboardOptions,\n" +
                "            lineLimits = lineLimits,\n" +
                "        )\n" +
                "    },\n" +
                "    expanded = active,\n" +
                "    onExpandedChange = onActiveChange,\n" +
                "    modifier = modifier,\n" +
                "    shape = shape,\n" +
                "    colors = colors,\n" +
                "    tonalElevation = tonalElevation,\n" +
                "    shadowElevation = shadowElevation,\n" +
                "    windowInsets = windowInsets,\n" +
                "    content = content,\n" +
                ")"
        ),
)
@ExperimentalMaterial3Api
@Composable
public fun SearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    active: Boolean,
    onActiveChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    shape: Shape = SearchBarDefaults.inputFieldShape,
    colors: SearchBarColors = SearchBarDefaults.colors(),
    tonalElevation: Dp = SearchBarDefaults.TonalElevation,
    shadowElevation: Dp = SearchBarDefaults.ShadowElevation,
    windowInsets: WindowInsets = SearchBarDefaults.windowInsets,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable ColumnScope.() -> Unit,
): Unit =
    SearchBar(
        inputField = {
            InputField(
                modifier = Modifier.fillMaxWidth(),
                query = query,
                onQueryChange = onQueryChange,
                onSearch = onSearch,
                expanded = active,
                onExpandedChange = onActiveChange,
                enabled = enabled,
                placeholder = placeholder,
                leadingIcon = leadingIcon,
                trailingIcon = trailingIcon,
                colors = colors.inputFieldColors,
                interactionSource = interactionSource,
            )
        },
        expanded = active,
        onExpandedChange = onActiveChange,
        modifier = modifier,
        shape = shape,
        colors = colors,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        windowInsets = windowInsets,
        content = content,
    )

@Suppress("DEPRECATION")
@Deprecated(
    message = "Use overload which takes inputField as a parameter",
    replaceWith =
        ReplaceWith(
            "DockedSearchBar(\n" +
                "    inputField = {\n" +
                "        SearchBarDefaults.InputField(\n" +
                "            textFieldState = textFieldState,\n" +
                "            searchBarState = searchBarState,\n" +
                "            onSearch = onSearch,\n" +
                "            modifier = modifier,\n" +
                "            enabled = enabled,\n" +
                "            readOnly = readOnly,\n" +
                "            textStyle = textStyle,\n" +
                "            placeholder = placeholder,\n" +
                "            leadingIcon = leadingIcon,\n" +
                "            trailingIcon = trailingIcon,\n" +
                "            prefix = prefix,\n" +
                "            suffix = suffix,\n" +
                "            inputTransformation = inputTransformation,\n" +
                "            outputTransformation = outputTransformation,\n" +
                "            keyboardOptions = keyboardOptions,\n" +
                "            lineLimits = lineLimits,\n" +
                "            scrollState = scrollState,\n" +
                "            shape = shape,\n" +
                "            colors = colors,\n" +
                "            interactionSource = interactionSource,\n" +
                "        )\n" +
                "    },\n" +
                "    expanded = active,\n" +
                "    onExpandedChange = onActiveChange,\n" +
                "    modifier = modifier,\n" +
                "    shape = shape,\n" +
                "    colors = colors,\n" +
                "    tonalElevation = tonalElevation,\n" +
                "    shadowElevation = shadowElevation,\n" +
                "    content = content,\n" +
                ")"
        ),
)
@ExperimentalMaterial3Api
@Composable
public fun DockedSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    active: Boolean,
    onActiveChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    shape: Shape = SearchBarDefaults.dockedShape,
    colors: SearchBarColors = SearchBarDefaults.colors(),
    tonalElevation: Dp = SearchBarDefaults.TonalElevation,
    shadowElevation: Dp = SearchBarDefaults.ShadowElevation,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable ColumnScope.() -> Unit,
): Unit =
    DockedSearchBar(
        inputField = {
            InputField(
                modifier = Modifier.fillMaxWidth(),
                query = query,
                onQueryChange = onQueryChange,
                onSearch = onSearch,
                expanded = active,
                onExpandedChange = onActiveChange,
                enabled = enabled,
                placeholder = placeholder,
                leadingIcon = leadingIcon,
                trailingIcon = trailingIcon,
                colors = colors.inputFieldColors,
                interactionSource = interactionSource,
            )
        },
        expanded = active,
        onExpandedChange = onActiveChange,
        modifier = modifier,
        shape = shape,
        colors = colors,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        content = content,
    )

@OptIn(ExperimentalMaterial3Api::class)
private val SearchBarState.isExpanded
    get() = this.currentValue == SearchBarValue.Expanded

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchBarImpl(
    animationProgress: Animatable<Float, AnimationVector1D>,
    finalBackProgress: MutableFloatState,
    firstBackEvent: MutableState<BackEventCompat?>,
    currentBackEvent: MutableState<BackEventCompat?>,
    modifier: Modifier = Modifier,
    inputField: @Composable () -> Unit,
    shape: Shape = SearchBarDefaults.inputFieldShape,
    colors: SearchBarColors = SearchBarDefaults.colors(),
    tonalElevation: Dp = SearchBarDefaults.TonalElevation,
    shadowElevation: Dp = SearchBarDefaults.ShadowElevation,
    windowInsets: WindowInsets = SearchBarDefaults.windowInsets,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current

    val defaultFullScreenShape = SearchBarDefaults.fullScreenShape
    val useFullScreenShape by remember {
        derivedStateOf(structuralEqualityPolicy()) { animationProgress.value == 1f }
    }
    val animatedShape =
        remember(useFullScreenShape, shape, defaultFullScreenShape) {
            when {
                shape == CircleShape && defaultFullScreenShape == RectangleShape ->
                    // The shape can only be animated if it's the default spec value
                    GenericShape { size, _ ->
                        val radius =
                            with(density) {
                                (SearchBarCornerRadius * (1 - animationProgress.value)).toPx()
                            }
                        addRoundRect(RoundRect(size.toRect(), CornerRadius(radius)))
                    }

                useFullScreenShape -> defaultFullScreenShape
                else -> shape
            }
        }
    val surface =
        @Composable {
            Surface(
                shape = animatedShape,
                color = colors.containerColor,
                contentColor = contentColorFor(colors.containerColor),
                tonalElevation = tonalElevation,
                shadowElevation = shadowElevation,
                content = {},
            )
        }

    val showContent by remember {
        derivedStateOf(structuralEqualityPolicy()) { animationProgress.value > 0 }
    }
    val wrappedContent: (@Composable () -> Unit)? =
        if (showContent) {
            {
                Column(Modifier.graphicsLayer { alpha = animationProgress.value }) {
                    HorizontalDivider(color = colors.dividerColor)
                    CompositionLocalProvider(
                        LocalContentColor provides contentColorFor(colors.containerColor)
                    ) {
                        content()
                    }
                }
            }
        } else null

    SearchBarLayout(
        animationProgress = animationProgress,
        finalBackProgress = finalBackProgress,
        firstBackEvent = firstBackEvent,
        currentBackEvent = currentBackEvent,
        modifier = modifier,
        windowInsets = windowInsets,
        inputField = inputField,
        surface = surface,
        content = wrappedContent,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchBarLayout(
    animationProgress: Animatable<Float, AnimationVector1D>,
    finalBackProgress: MutableFloatState,
    firstBackEvent: MutableState<BackEventCompat?>,
    currentBackEvent: MutableState<BackEventCompat?>,
    modifier: Modifier,
    windowInsets: WindowInsets,
    inputField: @Composable () -> Unit,
    surface: @Composable () -> Unit,
    content: (@Composable () -> Unit)?,
) {
    // `Modifier.windowInsetsPadding` does not support animation,
    // so the insets are converted to paddings in the Layout's MeasureScope
    // and the animation calculations are done manually.
    val unconsumedInsets = remember { MutableWindowInsets() }
    Layout(
        modifier =
            modifier
                .zIndex(1f)
                .onConsumedWindowInsetsChanged { consumedInsets ->
                    unconsumedInsets.insets = windowInsets.exclude(consumedInsets)
                }
                .consumeWindowInsets(windowInsets),
        content = {
            Box(Modifier.layoutId(LayoutIdSurface), propagateMinConstraints = true) { surface() }
            Box(Modifier.layoutId(LayoutIdInputField), propagateMinConstraints = true) {
                inputField()
            }
            content?.let { content ->
                Box(Modifier.layoutId(LayoutIdSearchContent), propagateMinConstraints = true) {
                    content()
                }
            }
        },
    ) { measurables, constraints ->
        @Suppress("NAME_SHADOWING") val animationProgress = animationProgress.value

        val inputFieldMeasurable = measurables.fastFirst { it.layoutId == LayoutIdInputField }
        val surfaceMeasurable = measurables.fastFirst { it.layoutId == LayoutIdSurface }
        val contentMeasurable = measurables.fastFirstOrNull { it.layoutId == LayoutIdSearchContent }

        val topPadding = unconsumedInsets.getTop(this) + SearchBarVerticalPadding.roundToPx()
        val bottomPadding = SearchBarVerticalPadding.roundToPx()

        val defaultStartWidth =
            constraints.constrainWidth(
                inputFieldMeasurable.maxIntrinsicWidth(constraints.maxHeight)
            )
        val defaultStartHeight =
            constraints.constrainHeight(
                inputFieldMeasurable.minIntrinsicHeight(constraints.maxWidth)
            )

        val predictiveBackStartWidth =
            (constraints.maxWidth * SearchBarPredictiveBackMinScale).roundToInt()
        val predictiveBackStartHeight =
            (constraints.maxHeight * SearchBarPredictiveBackMinScale).roundToInt()
        val predictiveBackMultiplier =
            calculatePredictiveBackMultiplier(
                currentBackEvent.value,
                animationProgress,
                finalBackProgress.floatValue,
            )

        val startWidth = lerp(defaultStartWidth, predictiveBackStartWidth, predictiveBackMultiplier)
        val startHeight =
            lerp(
                topPadding + defaultStartHeight,
                predictiveBackStartHeight,
                predictiveBackMultiplier,
            )

        val maxWidth = constraints.maxWidth
        val maxHeight = constraints.maxHeight

        val minWidth = lerp(startWidth, maxWidth, animationProgress)
        val height = lerp(startHeight, maxHeight, animationProgress)

        // Note: animatedTopPadding decreases w.r.t. animationProgress
        val animatedTopPadding = lerp(topPadding, 0, animationProgress)
        val animatedBottomPadding = lerp(0, bottomPadding, animationProgress)

        val inputFieldPlaceable =
            inputFieldMeasurable.measure(
                Constraints(
                    minWidth = minWidth,
                    maxWidth = maxWidth,
                    minHeight = defaultStartHeight,
                    maxHeight = defaultStartHeight,
                )
            )
        val width = inputFieldPlaceable.width

        // As the animation proceeds, the surface loses its padding
        // and expands to cover the entire container.
        val surfacePlaceable =
            surfaceMeasurable.measure(Constraints.fixed(width, height - animatedTopPadding))
        val contentPlaceable =
            contentMeasurable?.measure(
                Constraints(
                    minWidth = width,
                    maxWidth = width,
                    minHeight = 0,
                    maxHeight =
                        if (constraints.hasBoundedHeight) {
                            (constraints.maxHeight -
                                    (topPadding + defaultStartHeight + bottomPadding))
                                .coerceAtLeast(0)
                        } else {
                            constraints.maxHeight
                        },
                )
            )

        layout(width, height) {
            val minOffsetMargin = SearchBarPredictiveBackMinMargin.roundToPx()
            val predictiveBackOffsetX =
                calculatePredictiveBackOffsetX(
                    constraints = constraints,
                    minMargin = minOffsetMargin,
                    currentBackEvent = currentBackEvent.value,
                    layoutDirection = layoutDirection,
                    progress = animationProgress,
                    predictiveBackMultiplier = predictiveBackMultiplier,
                )
            val predictiveBackOffsetY =
                calculatePredictiveBackOffsetY(
                    constraints = constraints,
                    minMargin = minOffsetMargin,
                    currentBackEvent = currentBackEvent.value,
                    firstBackEvent = firstBackEvent.value,
                    height = height,
                    maxOffsetY = SearchBarPredictiveBackMaxOffsetY.roundToPx(),
                    predictiveBackMultiplier = predictiveBackMultiplier,
                )

            surfacePlaceable.placeRelative(
                predictiveBackOffsetX,
                predictiveBackOffsetY + animatedTopPadding,
            )
            inputFieldPlaceable.placeRelative(
                predictiveBackOffsetX,
                predictiveBackOffsetY + topPadding,
            )
            contentPlaceable?.placeRelative(
                predictiveBackOffsetX,
                predictiveBackOffsetY +
                    topPadding +
                    inputFieldPlaceable.height +
                    animatedBottomPadding,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DockedSearchBarLayout(
    state: SearchBarState,
    inputField: @Composable () -> Unit,
    modifier: Modifier,
    searchBarShape: Shape,
    dropdownShape: Shape?,
    dropdownGapSize: Dp?,
    containerColor: Color,
    dividerColor: Color,
    tonalElevation: Dp,
    shadowElevation: Dp,
    content: @Composable ColumnScope.() -> Unit,
) =
    DockedSearchBarLayoutImpl(
        shape = if (dropdownShape != null) RectangleShape else searchBarShape,
        state = state,
        inputField = {
            if (dropdownShape != null) {
                Box(
                    modifier =
                        Modifier.background(color = containerColor, shape = searchBarShape)
                            .clip(searchBarShape),
                    propagateMinConstraints = true,
                ) {
                    inputField()
                }
            } else {
                inputField()
            }
        },
        modifier = modifier,
        containerColor = if (dropdownShape != null) Color.Transparent else containerColor,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        hasGap = dropdownGapSize != null,
        content = {
            if (dropdownShape != null) {
                @Suppress("UNCHECKED_CAST")
                val slideInSpec =
                    state.animationSpecForExpand as? FiniteAnimationSpec<IntOffset> ?: snap()
                @Suppress("UNCHECKED_CAST")
                val slideOutSpec =
                    state.animationSpecForCollapse as? FiniteAnimationSpec<IntOffset> ?: snap()
                val hasSufficientProgress by remember {
                    derivedStateOf(structuralEqualityPolicy()) { state.progress > 0.1f }
                }
                AnimatedVisibility(
                    modifier =
                        Modifier.padding(top = dropdownGapSize ?: 0.dp)
                            .background(color = containerColor, shape = dropdownShape)
                            .clip(dropdownShape)
                            .alpha(state.contentProgress),
                    visible = hasSufficientProgress && state.targetValue == SearchBarValue.Expanded,
                    enter =
                        slideIn(
                            animationSpec = slideInSpec,
                            initialOffset = {
                                IntOffset(x = 0, y = (-it.height / 2f).roundToInt())
                            },
                        ),
                    exit =
                        slideOut(
                            animationSpec = slideOutSpec,
                            targetOffset = { IntOffset(x = 0, y = (-it.height / 2f).roundToInt()) },
                        ),
                ) {
                    Column(content = content)
                }
            } else {
                Column {
                    HorizontalDivider(color = dividerColor)
                    content()
                }
            }
        },
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DockedSearchBarLayoutImpl(
    shape: Shape,
    state: SearchBarState,
    inputField: @Composable () -> Unit,
    modifier: Modifier,
    containerColor: Color,
    tonalElevation: Dp,
    shadowElevation: Dp,
    hasGap: Boolean,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    BackHandler(enabled = state.isExpanded) { scope.launch { state.animateToCollapsed() } }

    Surface(
        shape = shape,
        color = containerColor,
        contentColor = contentColorFor(containerColor),
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        modifier = modifier.imePadding(),
    ) {
        val windowContainerHeight = getWindowContainerHeight()
        val maxHeightScreenRatio =
            if (hasGap) {
                DockedExpandedWithGapTableMaxHeightScreenRatio
            } else {
                DockedExpandedTableMaxHeightScreenRatio
            }
        val maxHeight = windowContainerHeight * maxHeightScreenRatio
        val minHeight = DockedExpandedTableMinHeight.coerceAtMost(maxHeight)

        Layout(contents = listOf(inputField, content)) { measurables, baseConstraints ->
            val (inputFieldMeasurables, contentMeasurables) = measurables
            val collapsedCoords = state.collapsedCoords?.takeIf { it.isAttached }
            val collapsedSize = if (collapsedCoords != null) state.collapsedSize else null
            val constraintMaxHeight =
                lerp(
                    collapsedSize?.height ?: 0,
                    maxHeight.roundToPx(),
                    state.animatable.value.coerceAtLeast(0f),
                )
            val collapsedWidth = collapsedSize?.width ?: -1
            val isTightWidth =
                collapsedWidth >= 0 &&
                    (ComposeMaterial3Flags.isDockedSearchBarMatchCollapsedWidthEnabled ||
                        state.isAdaptiveWidth)
            val constraints =
                baseConstraints.constrain(
                    Constraints(
                        minWidth = if (isTightWidth) collapsedWidth else 0,
                        maxWidth =
                            if (collapsedWidth >= 0) collapsedWidth else baseConstraints.maxWidth,
                        minHeight = minHeight.roundToPx().coerceAtMost(constraintMaxHeight),
                        maxHeight = constraintMaxHeight,
                    )
                )
            val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
            val inputFieldConstraints =
                if (isTightWidth) constraints.copy(minHeight = 0) else looseConstraints

            val inputFieldPlaceables = inputFieldMeasurables.fastMap {
                it.measure(inputFieldConstraints)
            }
            val inputFieldWidth = inputFieldPlaceables.fastMaxOfOrNull { it.width } ?: 0
            val inputFieldHeight = inputFieldPlaceables.fastMaxOfOrNull { it.height } ?: 0

            val contentConstraints =
                looseConstraints
                    .offset(vertical = -inputFieldHeight)
                    .copy(maxWidth = inputFieldWidth)
            val contentPlaceables = contentMeasurables.fastMap { it.measure(contentConstraints) }

            val height = inputFieldHeight + (contentPlaceables.fastMaxOfOrNull { it.height } ?: 0)
            val width = max(inputFieldWidth, contentPlaceables.fastMaxOfOrNull { it.width } ?: 0)

            layout(constraints.constrainWidth(width), constraints.constrainHeight(height)) {
                inputFieldPlaceables.fastForEach { it.place(0, 0) }
                contentPlaceables.fastForEach { it.place(0, inputFieldHeight) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FullScreenSearchBarLayout(
    state: SearchBarState,
    predictiveBackState: PredictiveBackState,
    inputField: @Composable () -> Unit,
    inputFieldPadding: PaddingValues,
    modifier: Modifier,
    collapsedShape: Shape,
    containerColor: Color,
    tonalElevation: Dp,
    shadowElevation: Dp,
    windowInsets: WindowInsets,
    isContained: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    val backEvent by remember { derivedStateOf { predictiveBackState.value } }
    val firstInProgressValue = remember {
        mutableStateOf<BackEventProgress.InProgress?>(null)
    }
        .apply {
            when (val event = backEvent) {
                is BackEventProgress.InProgress -> if (value == null) value = event
                BackEventProgress.NotRunning -> value = null
                BackEventProgress.Completed -> Unit
            }
        }
    val lastInProgressValue = remember {
        mutableStateOf<BackEventProgress.InProgress?>(null)
    }
        .apply {
            when (val event = backEvent) {
                is BackEventProgress.InProgress -> value = event
                BackEventProgress.NotRunning -> value = null
                BackEventProgress.Completed -> Unit
            }
        }

    val density = LocalDensity.current
    val fullScreenShape = SearchBarDefaults.fullScreenShape
    val animatedShape =
        remember(density, fullScreenShape) {
            GenericShape { size, layoutDirection ->
                if (collapsedShape === CircleShape && fullScreenShape === RectangleShape) {
                    // The shape can only be animated if it's the default spec value
                    val radius =
                        with(density) {
                            val fraction =
                                max(1 - state.progress, lastInProgressValue.value.transform())
                            (SearchBarCornerRadius * fraction).toPx()
                        }
                    if (radius < 1e-3) {
                        addRect(size.toRect())
                    } else {
                        addRoundRect(RoundRect(size.toRect(), CornerRadius(radius)))
                    }
                } else {
                    val shape = if (state.progress < 0.5f) collapsedShape else fullScreenShape
                    addOutline(shape.createOutline(size, layoutDirection, density))
                }
            }
        }

    // Top window insets need to be animated, but `Modifier.windowInsetsPadding` does not support
    // animation. The top insets are separated out so the animation calculations can be done
    // manually in the Layout's MeasureScope.
    val unconsumedInsets = remember { MutableWindowInsets() }
    val nonTopInsets =
        unconsumedInsets.insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
    val notifiedDialogDrawn = remember(state) { Ref<Boolean>() }
    Layout(
        modifier =
            modifier
                .onConsumedWindowInsetsChanged { consumedInsets ->
                    unconsumedInsets.insets = windowInsets.exclude(consumedInsets)
                }
                .consumeWindowInsets(windowInsets)
                .drawWithContent {
                    drawContent()
                    if (notifiedDialogDrawn.value != true) {
                        notifiedDialogDrawn.value = true
                        state.isFullScreenDialogDrawn = true
                    }
                },
        content = {
            Box(
                modifier =
                    Modifier.layoutId(LayoutIdInputField)
                        .padding(nonTopInsets.only(WindowInsetsSides.Horizontal).asPaddingValues())
                        .clip(shape = collapsedShape),
                propagateMinConstraints = true,
            ) {
                inputField()
            }

            Surface(
                modifier = Modifier.layoutId(LayoutIdSurface),
                shape = animatedShape,
                color = containerColor,
                contentColor = contentColorFor(containerColor),
                tonalElevation = tonalElevation,
                shadowElevation = shadowElevation,
                content = {},
            )

            Column(
                modifier =
                    Modifier.layoutId(LayoutIdSearchContent)
                        .padding(nonTopInsets.asPaddingValues()),
                content = content,
            )
        },
    ) { measurables, constraints ->
        // While the expand animation runs, keep using the collapsed bounds snapshotted when
        // expansion began (falling back to the first non-zero bounds if expansion started before
        // layout), so that layout changes in the app bar (e.g. icons being removed) do not move the
        // animation's origin. Otherwise, follow the current bounds of the collapsed search bar.
        val isExpanding = state.targetValue == SearchBarValue.Expanded && state.isAnimating
        val collapsedBounds =
            if (isExpanding) {
                state.expandOriginBounds
                    ?: state.collapsedBounds.also {
                        if (it != IntRect.Zero) state.expandOriginBounds = it
                    }
            } else {
                state.collapsedBounds
            }

        val predictiveBackProgress = lastInProgressValue.value.transform()
        val collapsedWidth =
            collapsedBounds.width.takeIf { it != 0 } ?: SearchBarMinWidth.roundToPx()
        val collapsedHeight =
            collapsedBounds.height.takeIf { it != 0 } ?: InputFieldHeight.roundToPx()

        val predictiveBackEndWidth =
            (constraints.maxWidth * SearchBarPredictiveBackMinScale)
                .roundToInt()
                .coerceAtLeast(collapsedWidth)
        val predictiveBackEndHeight =
            (constraints.maxHeight * SearchBarPredictiveBackMinScale)
                .roundToInt()
                .coerceAtLeast(collapsedHeight)
        val endWidth = lerp(constraints.maxWidth, predictiveBackEndWidth, predictiveBackProgress)
        val endHeight = lerp(constraints.maxHeight, predictiveBackEndHeight, predictiveBackProgress)
        val width: Int
        val height: Int
        if (isContained) {
            width = endWidth
            height = endHeight
        } else {
            width = constraints.constrainWidth(lerp(collapsedWidth, endWidth, state.progress))
            height = constraints.constrainHeight(lerp(collapsedHeight, endHeight, state.progress))
        }

        val surfaceMeasurable = measurables.fastFirst { it.layoutId == LayoutIdSurface }
        val surfacePlaceable = surfaceMeasurable.measure(Constraints.fixed(width, height))

        val startPadding =
            inputFieldPadding.calculateStartPadding(this@Layout.layoutDirection).roundToPx()
        val endPadding =
            inputFieldPadding.calculateEndPadding(this@Layout.layoutDirection).roundToPx()
        val paddedInputFieldWidth =
            lerp(collapsedWidth, width - startPadding - endPadding, state.animatable.value)
        val inputFieldMeasurable = measurables.fastFirst { it.layoutId == LayoutIdInputField }
        val inputFieldPlaceable =
            inputFieldMeasurable.measure(Constraints.fixed(paddedInputFieldWidth, collapsedHeight))

        val topPadding =
            unconsumedInsets.getTop(this@Layout) +
                if (isContained) {
                    SearchTopAppBarVerticalPadding.roundToPx()
                } else {
                    SearchBarVerticalPadding.roundToPx()
                }
        val animatedTopPadding =
            lerp(0, topPadding, min(state.progress, 1 - predictiveBackProgress))
        val bottomPadding =
            if (isContained) {
                SearchBarVerticalPadding.roundToPx()
            } else {
                lerp(0, SearchBarVerticalPadding.roundToPx(), state.progress)
            }

        val paddedInputFieldHeight = inputFieldPlaceable.height + animatedTopPadding + bottomPadding
        val contentMeasurable = measurables.fastFirst { it.layoutId == LayoutIdSearchContent }
        val contentPlaceable =
            contentMeasurable.measure(
                Constraints(
                    minWidth = width,
                    maxWidth = width,
                    minHeight = 0,
                    maxHeight = (height - paddedInputFieldHeight).coerceAtLeast(0),
                )
            )

        layout(constraints.maxWidth, constraints.maxHeight) {
            fun BackEventProgress.InProgress.endOffsetX(): Int =
                (if (swipeEdge == SwipeEdge.Left) {
                        constraints.maxWidth -
                            SearchBarPredictiveBackMinMargin.roundToPx() -
                            predictiveBackEndWidth
                    } else {
                        SearchBarPredictiveBackMinMargin.roundToPx()
                    })
                    .coerceAtLeast(collapsedBounds.right - predictiveBackEndWidth)
                    .coerceAtMost(collapsedBounds.left)

            fun BackEventProgress.InProgress.endOffsetY(): Int {
                val absoluteDeltaY = this.touchY - (firstInProgressValue.value?.touchY ?: return 0)
                val relativeDeltaY = abs(absoluteDeltaY) / constraints.maxHeight

                val availableVerticalSpace =
                    ((constraints.maxHeight - predictiveBackEndHeight) / 2 -
                            SearchBarPredictiveBackMinMargin.roundToPx())
                        .coerceAtLeast(0)
                val totalOffsetY =
                    min(availableVerticalSpace, SearchBarPredictiveBackMaxOffsetY.roundToPx())
                val interpolatedOffsetY = lerp(0, totalOffsetY, relativeDeltaY)
                return (interpolatedOffsetY * sign(absoluteDeltaY).toInt() + topPadding)
                    .coerceAtMost(collapsedBounds.top)
            }

            val predictiveBackOffsetX =
                lerp(0, lastInProgressValue.value?.endOffsetX() ?: 0, predictiveBackProgress)
            val offsetX =
                if (isContained) {
                    predictiveBackOffsetX
                } else {
                    lerp(collapsedBounds.left, predictiveBackOffsetX, state.progress)
                }
            val currentCenterX =
                lerp(
                    collapsedBounds.center.x.toFloat(),
                    offsetX + width / 2f,
                    state.animatable.value,
                )
            val offsetY =
                lerp(0, lastInProgressValue.value?.endOffsetY() ?: 0, predictiveBackProgress)
            val animatedOffsetY = lerp(collapsedBounds.top, offsetY, state.progress)

            surfacePlaceable.placeWithLayer(
                x = offsetX,
                y = if (isContained) offsetY else animatedOffsetY,
                layerBlock = {
                    if (isContained) {
                        alpha = state.progress
                    }
                },
            )
            inputFieldPlaceable.place(
                x = (currentCenterX - inputFieldPlaceable.width / 2f).roundToInt(),
                y = animatedOffsetY + animatedTopPadding,
            )
            contentPlaceable.placeWithLayer(
                x = offsetX,
                y =
                    animatedOffsetY +
                        animatedTopPadding +
                        inputFieldPlaceable.height +
                        bottomPadding,
                layerBlock = {
                    alpha =
                        if (isContained) {
                            state.contentProgress
                        } else {
                            state.progress
                        }
                },
            )
        }
    }
}

private fun BackEventProgress.InProgress?.transform(): Float =
    if (this == null) 0f else PredictiveBack.transform(this.progress)

@Composable
private fun DisableSoftKeyboard(content: @Composable () -> Unit) {
    InterceptPlatformTextInput(interceptor = { _, _ -> awaitCancellation() }, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
private val SearchBarState.collapsedBounds: IntRect
    get() =
        collapsedCoords
            ?.takeIf { it.isAttached }
            ?.let {
                // Subscribe to snapshot position/size updates when onGloballyPositioned reuses the
                // same LayoutCoordinates instance, while still querying live coordinates for
                // transforms (e.g. graphicsLayer) that do not trigger onGloballyPositioned.
                collapsedPosition
                collapsedSize
                IntRect(offset = it.positionInWindow().round(), size = it.size)
            } ?: IntRect.Zero

@Composable
private fun DetectClickFromInteractionSource(
    interactionSource: InteractionSource,
    onClick: () -> Unit,
) {
    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Release) onClick()
        }
    }
}

private fun calculatePredictiveBackMultiplier(
    currentBackEvent: BackEventCompat?,
    progress: Float,
    finalBackProgress: Float,
) =
    when {
        currentBackEvent == null -> 0f // Not in predictive back at all.
        finalBackProgress.isNaN() -> 1f // User is currently swiping predictive back.
        finalBackProgress <= 0 -> 0f // Safety check for divide by zero.
        else -> progress / finalBackProgress // User has released predictive back swipe.
    }

private fun calculatePredictiveBackOffsetX(
    constraints: Constraints,
    minMargin: Int,
    currentBackEvent: BackEventCompat?,
    layoutDirection: LayoutDirection,
    progress: Float,
    predictiveBackMultiplier: Float,
): Int {
    if (currentBackEvent == null || predictiveBackMultiplier == 0f) {
        return 0
    }
    val directionMultiplier = if (currentBackEvent.swipeEdge == BackEventCompat.EDGE_LEFT) 1 else -1
    val rtlMultiplier = if (layoutDirection == LayoutDirection.Ltr) 1 else -1
    val maxOffsetX = (constraints.maxWidth * SearchBarPredictiveBackMaxOffsetXRatio) - minMargin
    val interpolatedOffsetX = maxOffsetX * (1 - progress)
    return (interpolatedOffsetX * predictiveBackMultiplier * directionMultiplier * rtlMultiplier)
        .roundToInt()
}

private fun calculatePredictiveBackOffsetY(
    constraints: Constraints,
    minMargin: Int,
    currentBackEvent: BackEventCompat?,
    firstBackEvent: BackEventCompat?,
    height: Int,
    maxOffsetY: Int,
    predictiveBackMultiplier: Float,
): Int {
    if (firstBackEvent == null || currentBackEvent == null || predictiveBackMultiplier == 0f) {
        return 0
    }
    val availableVerticalSpace = max(0, (constraints.maxHeight - height) / 2 - minMargin)
    val adjustedMaxOffsetY = min(availableVerticalSpace, maxOffsetY)
    val yDelta = currentBackEvent.touchY - firstBackEvent.touchY
    val yProgress = abs(yDelta) / constraints.maxHeight
    val directionMultiplier = sign(yDelta)
    val interpolatedOffsetY = lerp(0, adjustedMaxOffsetY, yProgress)
    return (interpolatedOffsetY * predictiveBackMultiplier * directionMultiplier).roundToInt()
}

private val UnspecifiedTextFieldColors: TextFieldColors =
    TextFieldColors(
        focusedTextColor = Color.Unspecified,
        unfocusedTextColor = Color.Unspecified,
        disabledTextColor = Color.Unspecified,
        errorTextColor = Color.Unspecified,
        focusedContainerColor = Color.Unspecified,
        unfocusedContainerColor = Color.Unspecified,
        disabledContainerColor = Color.Unspecified,
        errorContainerColor = Color.Unspecified,
        cursorColor = Color.Unspecified,
        errorCursorColor = Color.Unspecified,
        textSelectionColors = TextSelectionColors(Color.Unspecified, Color.Unspecified),
        focusedIndicatorColor = Color.Unspecified,
        unfocusedIndicatorColor = Color.Unspecified,
        disabledIndicatorColor = Color.Unspecified,
        errorIndicatorColor = Color.Unspecified,
        focusedLeadingIconColor = Color.Unspecified,
        unfocusedLeadingIconColor = Color.Unspecified,
        disabledLeadingIconColor = Color.Unspecified,
        errorLeadingIconColor = Color.Unspecified,
        focusedTrailingIconColor = Color.Unspecified,
        unfocusedTrailingIconColor = Color.Unspecified,
        disabledTrailingIconColor = Color.Unspecified,
        errorTrailingIconColor = Color.Unspecified,
        focusedLabelColor = Color.Unspecified,
        unfocusedLabelColor = Color.Unspecified,
        disabledLabelColor = Color.Unspecified,
        errorLabelColor = Color.Unspecified,
        focusedPlaceholderColor = Color.Unspecified,
        unfocusedPlaceholderColor = Color.Unspecified,
        disabledPlaceholderColor = Color.Unspecified,
        errorPlaceholderColor = Color.Unspecified,
        focusedSupportingTextColor = Color.Unspecified,
        unfocusedSupportingTextColor = Color.Unspecified,
        disabledSupportingTextColor = Color.Unspecified,
        errorSupportingTextColor = Color.Unspecified,
        focusedPrefixColor = Color.Unspecified,
        unfocusedPrefixColor = Color.Unspecified,
        disabledPrefixColor = Color.Unspecified,
        errorPrefixColor = Color.Unspecified,
        focusedSuffixColor = Color.Unspecified,
        unfocusedSuffixColor = Color.Unspecified,
        disabledSuffixColor = Color.Unspecified,
        errorSuffixColor = Color.Unspecified,
    )

@Composable
@ReadOnlyComposable
private fun getWindowContainerHeight(): Dp =
    with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.height.coerceAtLeast(0).toDp()
    }

private const val LayoutIdInputField = "InputField"
private const val LayoutIdSurface = "Surface"
private const val LayoutIdSearchContent = "Content"

// Measurement specs
internal val SearchBarAsTopBarPadding
    get() = 8.dp
private val SearchTopAppBarHorizontalPadding
    get() = 4.dp
internal val SearchTopAppBarVerticalPadding
    get() = 4.dp

@OptIn(ExperimentalMaterial3Api::class)
private val SearchBarCornerRadius: Dp
    get() = InputFieldHeight / 2
private val FullScreenExpandedHorizontalPadding
    get() = 8.dp
internal val DockedExpandedTableMinHeight: Dp
    get() = 240.dp
private const val DockedExpandedTableMaxHeightScreenRatio: Float = 2f / 3f
private const val DockedExpandedWithGapTableMaxHeightScreenRatio: Float = 1f / 2f
internal val SearchBarMinWidth: Dp
    get() = 360.dp
internal val SearchBarMaxWidth: Dp
    get() = 720.dp
internal val SearchBarAdaptiveWidthBreakpoint: Dp
    get() = 312.dp
internal const val SearchBarAdaptiveWidthFraction: Float = 0.5f
internal val SearchBarVerticalPadding: Dp
    get() = 8.dp

// Search bar has 16dp padding between icons and start/end, while by default text field has 12dp.
private val SearchBarIconOffsetX: Dp
    get() = 4.dp
private const val SearchBarPredictiveBackMinScale: Float = 9f / 10f
private val SearchBarPredictiveBackMinMargin: Dp
    get() = 8.dp
private const val SearchBarPredictiveBackMaxOffsetXRatio: Float = 1f / 20f
private val SearchBarPredictiveBackMaxOffsetY: Dp
    get() = 24.dp

// Animation specs
private const val AnimationEnterDurationMillis: Int = MotionTokens.DurationLong4.toInt()
private const val AnimationExitDurationMillis: Int = MotionTokens.DurationMedium3.toInt()
private const val AnimationDelayMillis: Int = MotionTokens.DurationShort2.toInt()
private val AnimationEnterEasing = MotionTokens.EasingEmphasizedDecelerateCubicBezier
private val AnimationExitEasing = CubicBezierEasing(0.0f, 1.0f, 0.0f, 1.0f)
private val AnimationEnterFloatSpec: FiniteAnimationSpec<Float> =
    tween(
        durationMillis = AnimationEnterDurationMillis,
        delayMillis = AnimationDelayMillis,
        easing = AnimationEnterEasing,
    )
private val AnimationExitFloatSpec: FiniteAnimationSpec<Float> =
    tween(
        durationMillis = AnimationExitDurationMillis,
        delayMillis = AnimationDelayMillis,
        easing = AnimationExitEasing,
    )
private val AnimationPredictiveBackExitFloatSpec: FiniteAnimationSpec<Float> =
    tween(durationMillis = AnimationExitDurationMillis, easing = AnimationExitEasing)
private val AnimationEnterSizeSpec: FiniteAnimationSpec<IntSize> =
    tween(
        durationMillis = AnimationEnterDurationMillis,
        delayMillis = AnimationDelayMillis,
        easing = AnimationEnterEasing,
    )
private val AnimationExitSizeSpec: FiniteAnimationSpec<IntSize> =
    tween(
        durationMillis = AnimationExitDurationMillis,
        delayMillis = AnimationDelayMillis,
        easing = AnimationExitEasing,
    )
private val DockedEnterTransition: EnterTransition =
    fadeIn(AnimationEnterFloatSpec) + expandVertically(AnimationEnterSizeSpec)
private val DockedExitTransition: ExitTransition =
    fadeOut(AnimationExitFloatSpec) + shrinkVertically(AnimationExitSizeSpec)
private val AnimationForContentFadeInSpec: FiniteAnimationSpec<Float> =
    tween(
        durationMillis = MotionTokens.DurationShort2.toInt(),
        delayMillis = MotionTokens.DurationShort1.toInt(),
        easing = MotionTokens.EasingStandardAccelerateCubicBezier,
    )
private val AnimationForContentFadeOutSpec: FiniteAnimationSpec<Float> =
    tween(
        durationMillis = MotionTokens.DurationShort2.toInt(),
        easing = MotionTokens.EasingStandardDecelerateCubicBezier,
    )
