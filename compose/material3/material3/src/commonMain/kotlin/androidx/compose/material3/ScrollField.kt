/*
 * Copyright 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package androidx.compose.material3

import androidx.annotation.IntRange
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private const val InfinitePageCount = 100_000

/**
 * A state object that can be hoisted to observe and control the scrolling behavior of a
 * [ScrollField].
 *
 * In most cases, this state should be created via [rememberScrollFieldState].
 *
 * @param pagerState the underlying [PagerState] used to handle the scroll logic.
 * @param itemCount the total number of unique items available in the scroll field.
 */
@Stable
public class ScrollFieldState(internal val pagerState: PagerState, public val itemCount: Int) {
    init {
        require(itemCount > 0) { "itemCount must be greater than 0" }
    }

    /**
     * The index of the currently selected option.
     *
     * This value is always clamped between 0 and [itemCount] - 1. When the internal pager is
     * scrolled, this value updates to reflect the item closest to the snap position.
     *
     * Setting this value will instantly scroll to the specified option.
     */
    public var selectedOption: Int
        get() = if (itemCount > 0) pagerState.currentPage % itemCount else 0
        set(value) {
            if (itemCount > 0) {
                pagerState.requestScrollToPage(
                    calculateTargetPage(value.coerceIn(0, itemCount - 1))
                )
            }
        }

    /**
     * Instantly scrolls to the specified [option].
     *
     * @param option the index of the item to scroll to.
     * @see animateScrollToOption for a smooth transition.
     */
    public suspend fun scrollToOption(option: Int) {
        val targetPage = calculateTargetPage(option.coerceIn(0, itemCount - 1))
        pagerState.scrollToPage(targetPage)
    }

    /**
     * Animates the scroll to the specified [option].
     *
     * @param option the index of the item to animate to.
     * @see scrollToOption for an instant scroll.
     */
    public suspend fun animateScrollToOption(option: Int) {
        val targetPage = calculateTargetPage(option.coerceIn(0, itemCount - 1))
        pagerState.animateScrollToPage(targetPage)
    }

    private fun calculateTargetPage(option: Int): Int {
        val currentContextPage = pagerState.currentPage
        val currentOption = currentContextPage % itemCount
        val diff = option - currentOption
        return currentContextPage + diff
    }

    /**
     * The option the pager will settle on once any in-progress scroll finishes. Equal to
     * [selectedOption] when the pager is at rest.
     */
    public val targetOption: Int
        get() = if (itemCount > 0) pagerState.targetPage % itemCount else 0

    /**
     * Whether this [ScrollField] is currently scrolling, either by user gesture or by animation.
     */
    public val isScrollInProgress: Boolean
        get() = pagerState.isScrollInProgress
}

/**
 * Creates and remembers a [ScrollFieldState] to be used with a [ScrollField].
 *
 * @param itemCount the total number of unique items to be displayed in the scrollable wheel.
 * @param index the initial selected index of the scroll field.
 * @return a [ScrollFieldState] that can be used to control or observe the scroll field.
 */
@Composable
public fun rememberScrollFieldState(itemCount: Int, index: Int = 0): ScrollFieldState {
    val initialPage =
        remember(itemCount, index) {
            val coercedIndex = if (itemCount > 0) index.coerceIn(0, itemCount - 1) else 0
            (InfinitePageCount / 2) - (InfinitePageCount / 2 % itemCount) + coercedIndex
        }
    val pagerState = rememberPagerState(initialPage = initialPage) { InfinitePageCount }
    return remember(pagerState, itemCount) { ScrollFieldState(pagerState, itemCount) }
}

/**
 * [ScrollField]'s can be used to provide a more interactive way to select a time or other numerical
 * value.
 *
 * Generic [ScrollField] for scrollable numerical selection:
 *
 * @sample androidx.compose.material3.samples.ScrollFieldSample
 *
 * [ScrollField] for time selection:
 *
 * @sample androidx.compose.material3.samples.TimeScrollFieldSample
 *
 * [ScrollField] for unit selection:
 *
 * @sample androidx.compose.material3.samples.UnitScrollFieldSample
 *
 * ScrollField with overshoot selection animation spec:
 *
 * @sample androidx.compose.material3.samples.OvershootScrollFieldSample
 *
 * ScrollField with custom fling behavior:
 *
 * @sample androidx.compose.material3.samples.FlingScrollFieldSample
 * @param state the state object to be used to control or observe the pager's state.
 * @param contentDescription text used by accessibility services to describe what this field
 *   selects. This should include the available range when it is not obvious from context (e.g.,
 *   "Select year between 2000 and 2025"). Because the wheel wraps around endlessly, this
 *   description is the only way for an accessibility user to learn the field's bounds.
 * @param modifier the [Modifier] to be applied to the [ScrollField] container.
 * @param enabled whether the [ScrollField] is enabled. When false the disabled colors from
 *   [ScrollFieldColors] will be used, and the [ScrollField] will not be interactable.
 * @param colors [ScrollFieldColors] that will be used to resolve the colors used for this
 *   [ScrollField] in different states.
 * @param fieldAccessibilityDescription returns the text accessibility services (e.g. TalkBack)
 *   announced for the option at the given index. It should match the text rendered by [field].
 * @param interactionSource [MutableInteractionSource] for observing and controlling the
 *   interactions with the scroll field.
 * @param selectionAnimationSpec the [FiniteAnimationSpec] used for the item selection animation.
 * @param flingBehavior the [TargetedFlingBehavior] to use for the scroll field's fling motion. See
 *   [ScrollFieldDefaults.flingBehavior] for creating a fling behavior configured for a
 *   [ScrollFieldState].
 * @param field the composable used to render each item in the wheel. Each item is centered in its
 *   slot. Content taller than the slot isn't clipped and overlaps the neighboring items.
 *
 * @material3expressive
 */
@Composable
public fun ScrollField(
    state: ScrollFieldState,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ScrollFieldColors = ScrollFieldDefaults.colors(),
    fieldAccessibilityDescription: (index: Int) -> String = { index -> index.toLocalString() },
    interactionSource: MutableInteractionSource? = null,
    selectionAnimationSpec: FiniteAnimationSpec<Float> = ScrollFieldDefaults.selectionAnimationSpec,
    flingBehavior: TargetedFlingBehavior = ScrollFieldDefaults.flingBehavior(state = state),
    field: @Composable (index: Int, selected: Boolean, enabled: Boolean) -> Unit =
        { index, selected, enabled ->
            ScrollFieldDefaults.Item(
                index = index,
                selected = selected,
                modifier = Modifier,
                enabled = enabled,
                colors = colors,
            )
        },
) {
    ScrollFieldImpl(
        state = state,
        contentDescription = contentDescription,
        modifier = modifier,
        enabled = enabled,
        colors = colors,
        fieldAccessibilityDescription = fieldAccessibilityDescription,
        interactionSource = interactionSource,
        selectionAnimationSpec = selectionAnimationSpec,
        flingBehavior = flingBehavior,
        field = field,
    )
}

@Deprecated(
    message = "Maintained for binary compatibility",
    level = DeprecationLevel.HIDDEN,
)
@Composable
public fun ScrollField(
    state: ScrollFieldState,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ScrollFieldColors = ScrollFieldDefaults.colors(),
    fieldAccessibilityDescription: (index: Int) -> String = { index -> index.toLocalString() },
    interactionSource: MutableInteractionSource? = null,
    field: @Composable (index: Int, selected: Boolean, enabled: Boolean) -> Unit =
        { index, selected, enabled ->
            ScrollFieldDefaults.Item(
                index = index,
                selected = selected,
                modifier = Modifier,
                enabled = enabled,
                colors = colors,
            )
        },
): Unit =
    ScrollField(
        state = state,
        contentDescription = contentDescription,
        modifier = modifier,
        enabled = enabled,
        colors = colors,
        fieldAccessibilityDescription = fieldAccessibilityDescription,
        interactionSource = interactionSource,
        selectionAnimationSpec = ScrollFieldDefaults.selectionAnimationSpec,
        flingBehavior = ScrollFieldDefaults.flingBehavior(state = state),
        field = field,
    )

/**
 * [ScrollField] implementation with a configurable [itemHeight], which is the height of each item's
 * slot and the distance between the centers of adjacent items.
 */
@Composable
internal fun ScrollFieldImpl(
    state: ScrollFieldState,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ScrollFieldColors = ScrollFieldDefaults.colors(),
    fieldAccessibilityDescription: (index: Int) -> String = { index -> index.toLocalString() },
    itemHeight: Dp = ScrollFieldDefaults.ItemHeight,
    interactionSource: MutableInteractionSource? = null,
    selectionAnimationSpec: FiniteAnimationSpec<Float> = ScrollFieldDefaults.selectionAnimationSpec,
    flingBehavior: TargetedFlingBehavior = ScrollFieldDefaults.flingBehavior(state = state),
    field: @Composable (index: Int, selected: Boolean, enabled: Boolean) -> Unit =
        { index, selected, enabled ->
            ScrollFieldDefaults.Item(
                index = index,
                selected = selected,
                modifier = Modifier,
                enabled = enabled,
                colors = colors,
            )
        },
) {
    CompositionLocalProvider(LocalSelectionAnimationSpec provides selectionAnimationSpec) {
        val interactionSource = interactionSource ?: remember { MutableInteractionSource() }
        val scope = rememberCoroutineScope()

        VerticalPager(
            state = state.pagerState,
            userScrollEnabled = enabled,
            flingBehavior = flingBehavior,
            modifier =
                modifier
                    .clip(ScrollFieldDefaults.shape)
                    .indication(
                        interactionSource,
                        ripple(focusRingShape = ScrollFieldDefaults.shape),
                    )
                    .background(
                        color =
                            if (enabled) colors.containerColor else colors.disabledContainerColor,
                        shape = ScrollFieldDefaults.shape,
                    )
                    .onKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                        val direction =
                            when (event.key) {
                                Key.DirectionDown -> 1
                                Key.DirectionUp -> -1
                                else -> return@onKeyEvent false
                            }
                        val nextPage = state.pagerState.targetPage + direction
                        scope.launch { state.pagerState.animateScrollToPage(nextPage) }
                        true
                    }
                    .focusable(interactionSource = interactionSource, enabled = enabled)
                    .clearAndSetSemantics {
                        if (contentDescription != null) {
                            this.contentDescription = contentDescription
                        }
                        stateDescription = fieldAccessibilityDescription(state.targetOption)
                        progressBarRangeInfo =
                            ProgressBarRangeInfo(
                                current = state.pagerState.targetPage.toFloat(),
                                range = 0f..(InfinitePageCount - 1).toFloat(),
                                steps = InfinitePageCount - 2,
                            )

                        setProgress { targetValue ->
                            val targetPage = targetValue.roundToInt()
                            if (targetPage != state.pagerState.targetPage) {
                                scope.launch { state.pagerState.animateScrollToPage(targetPage) }
                                true
                            } else {
                                false
                            }
                        }
                    },
            pageSize = PageSize.Fixed(itemHeight),
            horizontalAlignment = Alignment.CenterHorizontally,
            snapPosition = SnapPosition.Center,
        ) { page ->
            val index = page % state.itemCount
            val isSelected = state.pagerState.currentPage == page
            Box(
                modifier =
                    Modifier.fillMaxHeight()
                        .focusProperties { canFocus = false }
                        .clickable(interactionSource = null, indication = null, enabled = enabled) {
                            scope.launch { state.animateScrollToOption(index) }
                        }
                        .semantics { selected = isSelected }
                        // Must be the last modifier. It lets content taller than the slot, like the
                        // larger selected text, stay centered and overlap the neighbors instead of
                        // being clipped. The modifiers above still use the slot height, so the
                        // click
                        // area and semantics bounds stay one slot tall.
                        .wrapContentHeight(unbounded = true),
                contentAlignment = Alignment.Center,
            ) {
                field(index, isSelected, enabled)
            }
        }
    }
}

/**
 * Represents the colors used by a [ScrollField] in different states.
 *
 * @param containerColor The color of the [ScrollField] container, when enabled.
 * @param contentColor The color of the numerical value(s) visible on the screen that are not
 *   chosen, when enabled.
 * @param selectedContentColor The color of the numerical value that is centered and snapped into
 *   place, when enabled.
 * @param disabledContainerColor The color of the [ScrollField] container, when disabled.
 * @param disabledContentColor The color of the numerical value(s) visible on the screen that are
 *   not chosen, when disabled.
 * @param disabledSelectedContentColor The color of the numerical value that is centered and snapped
 *   into place, when disabled.
 */
@Immutable
public class ScrollFieldColors(
    public val containerColor: Color,
    public val contentColor: Color,
    public val selectedContentColor: Color,
    public val disabledContainerColor: Color,
    public val disabledContentColor: Color,
    public val disabledSelectedContentColor: Color,
) {
    /**
     * Returns a copy of this [ScrollFieldColors], optionally overriding some of the values. This
     * uses the [Color.Unspecified] to mean “use the value from the source".
     */
    public fun copy(
        containerColor: Color = this.containerColor,
        contentColor: Color = this.contentColor,
        selectedContentColor: Color = this.selectedContentColor,
        disabledContainerColor: Color = this.disabledContainerColor,
        disabledContentColor: Color = this.disabledContentColor,
        disabledSelectedContentColor: Color = this.disabledSelectedContentColor,
    ): ScrollFieldColors =
        ScrollFieldColors(
            containerColor.takeOrElse { this.containerColor },
            contentColor.takeOrElse { this.contentColor },
            selectedContentColor.takeOrElse { this.selectedContentColor },
            disabledContainerColor.takeOrElse { this.disabledContainerColor },
            disabledContentColor.takeOrElse { this.disabledContentColor },
            disabledSelectedContentColor.takeOrElse { this.disabledSelectedContentColor },
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || other !is ScrollFieldColors) return false
        if (containerColor != other.containerColor) return false
        if (contentColor != other.contentColor) return false
        if (selectedContentColor != other.selectedContentColor) return false
        if (disabledContainerColor != other.disabledContainerColor) return false
        if (disabledContentColor != other.disabledContentColor) return false
        if (disabledSelectedContentColor != other.disabledSelectedContentColor) return false
        return true
    }

    override fun hashCode(): Int {
        var result = containerColor.hashCode()
        result = 31 * result + contentColor.hashCode()
        result = 31 * result + selectedContentColor.hashCode()
        result = 31 * result + disabledContainerColor.hashCode()
        result = 31 * result + disabledContentColor.hashCode()
        result = 31 * result + disabledSelectedContentColor.hashCode()
        return result
    }
}

/** Object to hold defaults used by [ScrollField]. */
@Stable
public object ScrollFieldDefaults {
    /**
     * The default height for a [ScrollField]. This can be used as a reference when providing a
     * Modifier.height to the ScrollField. At this height the selected item is displayed with the
     * items above and below it partially visible. A taller ScrollField displays more items.
     */
    public val ScrollFieldHeight: Dp = 120.dp

    /**
     * The default height of each item's slot in a [ScrollField], which is also the distance between
     * the centers of adjacent items. This results in a 16dp visual gap between the default items.
     */
    internal val ItemHeight: Dp = 52.dp

    /** The default shape for the [ScrollField] container background. */
    public val shape: Shape
        @Composable get() = ShapeDefaults.Large

    /** Default colors used by a [ScrollField]. */
    @Composable
    public fun colors(): ScrollFieldColors = MaterialTheme.colorScheme.defaultScrollFieldColors

    /**
     * Creates a [ScrollFieldColors] that represents the default container, content, and selected
     * colors used in a [ScrollField].
     *
     * @param containerColor The color of the [ScrollField] container, when enabled.
     * @param contentColor The color of the numerical value(s) visible on the screen that are not
     *   chosen, when enabled.
     * @param selectedContentColor The color of the numerical value that is centered and snapped
     *   into place, when enabled.
     * @param disabledContainerColor The color of the [ScrollField] container, when disabled.
     * @param disabledContentColor The color of the numerical value(s) visible on the screen that
     *   are not chosen, when disabled.
     * @param disabledSelectedContentColor The color of the numerical value that is centered and
     *   snapped into place, when disabled.
     */
    @Composable
    public fun colors(
        containerColor: Color = Color.Unspecified,
        contentColor: Color = Color.Unspecified,
        selectedContentColor: Color = Color.Unspecified,
        disabledContainerColor: Color = Color.Unspecified,
        disabledContentColor: Color = Color.Unspecified,
        disabledSelectedContentColor: Color = Color.Unspecified,
    ): ScrollFieldColors =
        MaterialTheme.colorScheme.defaultScrollFieldColors.copy(
            containerColor = containerColor,
            contentColor = contentColor,
            selectedContentColor = selectedContentColor,
            disabledContainerColor = disabledContainerColor,
            disabledContentColor = disabledContentColor,
            disabledSelectedContentColor = disabledSelectedContentColor,
        )

    internal val ColorScheme.defaultScrollFieldColors: ScrollFieldColors
        @Composable
        get() {
            return defaultScrollFieldColorsCached
                ?: ScrollFieldColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        contentColor = MaterialTheme.colorScheme.outline,
                        selectedContentColor = MaterialTheme.colorScheme.onSurface,
                        disabledContainerColor =
                            MaterialTheme.colorScheme.surfaceContainerLowest.copy(DisabledAlpha),
                        disabledContentColor =
                            MaterialTheme.colorScheme.onSurface.copy(DisabledAlpha),
                        disabledSelectedContentColor =
                            MaterialTheme.colorScheme.onSurface.copy(DisabledAlpha),
                    )
                    .also { defaultScrollFieldColorsCached = it }
        }

    /** Default selection animation spec used in [ScrollField]. */
    /** The default selection animation spec for [ScrollField]. */
    @get:ReadOnlyComposable
    @get:Composable
    public val selectionAnimationSpec: FiniteAnimationSpec<Float>
        get() = MaterialTheme.motionScheme.fastSpatialSpec()

    /** An overshoot selection animation spec for [ScrollField]. */
    @get:ReadOnlyComposable
    @get:Composable
    public val overshootSelectionAnimationSpec: FiniteAnimationSpec<Float>
        get() = spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessMediumLow)

    /**
     * Creates a [TargetedFlingBehavior] to be used in [ScrollField].
     *
     * @sample androidx.compose.material3.samples.FlingScrollFieldSample
     * @param state the [ScrollFieldState] to create the fling behavior for. Must be the same
     *   [ScrollFieldState] instance passed to [ScrollField].
     * @param maxFlingItems the maximum number of items to fling during a gesture. Must be greater
     *   than or equal to 1.
     * @param decayAnimationSpec the decay animation spec to be used for initial fling deceleration.
     * @param snapAnimationSpec the snap animation spec to be used when settling and snapping to an
     *   item.
     * @return a [TargetedFlingBehavior] to be used in [ScrollField].
     */
    @Composable
    public fun flingBehavior(
        state: ScrollFieldState,
        @IntRange(from = 1) maxFlingItems: Int = 1,
        decayAnimationSpec: DecayAnimationSpec<Float> = rememberSplineBasedDecay(),
        snapAnimationSpec: AnimationSpec<Float> =
            spring(
                stiffness = Spring.StiffnessMediumLow,
                visibilityThreshold = Int.VisibilityThreshold.toFloat(),
            ),
    ): TargetedFlingBehavior {
        require(maxFlingItems >= 1) {
            "maxFlingItems must be greater than or equal to 1. You have used $maxFlingItems."
        }
        return PagerDefaults.flingBehavior(
            state = state.pagerState,
            pagerSnapDistance = PagerSnapDistance.atMost(maxFlingItems),
            decayAnimationSpec = decayAnimationSpec,
            snapAnimationSpec = snapAnimationSpec,
        )
    }

    /**
     * The default item implementation for [ScrollField].
     *
     * @param index the current item index.
     * @param selected whether this item is currently selected (centered).
     * @param modifier the [Modifier] to be applied to the item.
     * @param enabled whether this item is currently enabled.
     * @param selectionAnimationSpec the [FiniteAnimationSpec] used for the item selection
     *   animation.
     * @param colors the colors to use for the text content.
     */
    @Composable
    public fun Item(
        index: Int,
        selected: Boolean,
        modifier: Modifier = Modifier,
        enabled: Boolean = true,
        selectionAnimationSpec: FiniteAnimationSpec<Float> =
            LocalSelectionAnimationSpec.current ?: ScrollFieldDefaults.selectionAnimationSpec,
        colors: ScrollFieldColors = colors(),
    ) {
        val selectionFraction by
            animateFloatAsState(
                targetValue = if (selected) 1f else 0f,
                animationSpec = selectionAnimationSpec,
            )

        val startColor = if (enabled) colors.contentColor else colors.disabledContentColor
        val endColor =
            if (enabled) colors.selectedContentColor else colors.disabledSelectedContentColor
        val color =
            androidx.compose.ui.graphics.lerp(
                startColor,
                endColor,
                selectionFraction,
            )

        val text = remember(index) { index.toLocalString(minDigits = 2) }

        Text(
            text = text,
            modifier = modifier,
            style =
                lerp(
                    MaterialTheme.typography.displayMedium,
                    MaterialTheme.typography.displayLargeEmphasized,
                    selectionFraction.coerceAtLeast(0f),
                ),
            color = color,
        )
    }

    /** The default item implementation for [ScrollField]. */
    @Deprecated(
        message = "Maintained for binary compatibility",
        level = DeprecationLevel.HIDDEN,
    )
    @Composable
    public fun Item(
        index: Int,
        selected: Boolean,
        enabled: Boolean = true,
        colors: ScrollFieldColors = colors(),
    ): Unit =
        Item(
            index = index,
            selected = selected,
            modifier = Modifier,
            enabled = enabled,
            colors = colors,
        )
}

internal val LocalSelectionAnimationSpec = compositionLocalOf<FiniteAnimationSpec<Float>?> { null }
