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

package androidx.wear.compose.foundation.rotary

import android.os.Build
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.annotation.FloatRange
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.Orientation.Horizontal
import androidx.compose.foundation.gestures.Orientation.Vertical
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollDispatcher
import androidx.compose.ui.input.nestedscroll.NestedScrollSource.Companion.UserInput
import androidx.compose.ui.input.nestedscroll.nestedScrollModifierNode
import androidx.compose.ui.input.rotary.RotaryInputModifierNode
import androidx.compose.ui.input.rotary.RotaryScrollEvent
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.debugInspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastSumBy
import androidx.compose.ui.util.lerp
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.WearComposeFoundationFlags
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnSnapPoints
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnSnapPointsProvider
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnSnapSprings
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnSnapTarget
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.inverseLerp
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnSnapPoints
import androidx.wear.compose.foundation.lazy.snapRemainingScrollDelta
import androidx.wear.compose.foundation.lazy.visibleItemsAverageHeight
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.PagerState
import androidx.wear.compose.foundation.pager.VerticalPager
import androidx.wear.compose.foundation.requestFocusOnHierarchyActive
import kotlin.math.abs
import kotlin.math.absoluteValue
import kotlin.math.sign
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/**
 * A modifier which connects rotary events with scrollable containers such as Column, LazyList and
 * others. [ScalingLazyColumn] has built-in rotary support, and accepts [RotaryScrollableBehavior]
 * directly as a parameter.
 *
 * This modifier handles rotary input devices, used for scrolling. These devices can be categorized
 * as high-resolution or low-resolution based on their precision.
 * - High-res devices: Offer finer control and can detect smaller rotations. This allows for more
 *   precise adjustments during scrolling. One example of a high-res device is the crown (also known
 *   as rotating side button), located on the side of the watch.
 * - Low-res devices: Have less granular control, registering larger rotations at a time. Scrolling
 *   behavior is adapted to compensate for these larger jumps. Examples include physical or virtual
 *   bezels, positioned around the screen.
 *
 * This modifier supports rotary scrolling and snapping. The behaviour is configured by the provided
 * [RotaryScrollableBehavior]: either provide [RotaryScrollableDefaults.behavior] for scrolling
 * with/without fling or pass [RotaryScrollableDefaults.snapBehavior] when snap is required.
 *
 * The default scroll direction of this modifier is aligned with the scroll direction of the
 * `Modifier.verticalScroll` and `Modifier.horizontalScroll`, (please be aware that
 * `Modifier.scrollable` has the opposite direction by default).
 *
 * To keep the scroll direction aligned, `reverseDirection` flag should have the same value as the
 * `reverseScrolling` parameter in `Modifier.verticalScroll` and `Modifier.horizontalScroll`, and
 * the opposite value to the `reverseDirection` parameter used in `Modifier.scrollable`. When used
 * for horizontal scrolling, RTL/LTR orientations should be taken into account, as these can affect
 * the expected scroll behavior. It's recommended to use `ScrollableDefaults.reverseDirection` for
 * handling LTR/RTL layouts for horizontal scrolling.
 *
 * This overload provides the access to [OverscrollEffect] that defines the behaviour of the rotary
 * over scrolling logic. Use [androidx.compose.foundation.rememberOverscrollEffect] to create an
 * instance of the current provided overscroll implementation.
 *
 * Example of scrolling with fling:
 *
 * @sample androidx.wear.compose.foundation.samples.RotaryScrollSample
 *
 * Example of scrolling with snap:
 *
 * @sample androidx.wear.compose.foundation.samples.RotarySnapSample
 *
 * Example of scrolling with overscroll:
 *
 * @sample androidx.wear.compose.foundation.samples.RotaryScrollWithOverscrollSample
 * @param behavior Specified [RotaryScrollableBehavior] for rotary handling with snap or fling.
 * @param focusRequester Used to request the focus for rotary input. Each composable with this
 *   modifier should have a separate focusRequester, and only one of them at a time can be active.
 *   We recommend using [requestFocusOnHierarchyActive] and passing this focusRequester to it to
 *   handle requesting focus, as this will guarantee the proper behavior.
 * @param reverseDirection Reverses the direction of the rotary scroll. This direction should be
 *   aligned with the general touch scroll direction - and should be reversed if, for example, it
 *   was reversed in `.verticalScroll` or `.horizontalScroll` modifiers. If used with a
 *   `.scrollable` modifier - the scroll direction should be the opposite to the one specified
 *   there. When used for horizontal scrolling, RTL/LTR orientations should be taken into account,
 *   as these can affect the expected scroll behavior. It's recommended to use
 *   `ScrollableDefaults.reverseDirection` for handling LTR/RTL layouts for horizontal scrolling.
 * @param overscrollEffect effect to which the deltas will be fed when the scrollable has some
 *   scrolling delta left. Pass `null` for no overscroll. If you pass an effect you should also
 *   apply [androidx.compose.foundation.overscroll] modifier.
 */
public fun Modifier.rotaryScrollable(
    behavior: RotaryScrollableBehavior,
    focusRequester: FocusRequester,
    reverseDirection: Boolean = false,
    overscrollEffect: OverscrollEffect? = null,
): Modifier =
    rotaryHandler(
            behavior = behavior,
            overscrollEffect = overscrollEffect,
            reverseDirection = reverseDirection,
        )
        .focusRequester(focusRequester)
        .focusTargetWithSemantics()

/**
 * A modifier which connects rotary events with scrollable containers such as Column, LazyList and
 * others. [ScalingLazyColumn] has built-in rotary support, and accepts [RotaryScrollableBehavior]
 * directly as a parameter.
 *
 * This modifier handles rotary input devices, used for scrolling. These devices can be categorized
 * as high-resolution or low-resolution based on their precision.
 * - High-res devices: Offer finer control and can detect smaller rotations. This allows for more
 *   precise adjustments during scrolling. One example of a high-res device is the crown (also known
 *   as rotating side button), located on the side of the watch.
 * - Low-res devices: Have less granular control, registering larger rotations at a time. Scrolling
 *   behavior is adapted to compensate for these larger jumps. Examples include physical or virtual
 *   bezels, positioned around the screen.
 *
 * This modifier supports rotary scrolling and snapping. The behaviour is configured by the provided
 * [RotaryScrollableBehavior]: either provide [RotaryScrollableDefaults.behavior] for scrolling
 * with/without fling or pass [RotaryScrollableDefaults.snapBehavior] when snap is required.
 *
 * Example of scrolling with fling:
 *
 * @sample androidx.wear.compose.foundation.samples.RotaryScrollSample
 *
 * Example of scrolling with snap:
 *
 * @sample androidx.wear.compose.foundation.samples.RotarySnapSample
 * @param behavior Specified [RotaryScrollableBehavior] for rotary handling with snap or fling.
 * @param focusRequester Used to request the focus for rotary input. Each composable with this
 *   modifier should have a separate focusRequester, and only one of them at a time can be active.
 *   We recommend using [requestFocusOnHierarchyActive] and passing this focusRequester to it to
 *   handle requesting focus, as this will guarantee the proper behavior.
 * @param reverseDirection Reverse the direction of scrolling if required for consistency with the
 *   scrollable state passed via [behavior].
 */
@Deprecated(
    "Deprecated, use another overload with overscroll parameter instead",
    level = DeprecationLevel.HIDDEN,
)
public fun Modifier.rotaryScrollable(
    behavior: RotaryScrollableBehavior,
    focusRequester: FocusRequester,
    reverseDirection: Boolean = false,
): Modifier =
    rotaryScrollable(
        behavior = behavior,
        overscrollEffect = null,
        focusRequester = focusRequester,
        reverseDirection = reverseDirection,
    )

/**
 * An interface for handling scroll events. Has implementations for handling scroll with/without
 * fling [FlingRotaryScrollableBehavior] and for handling snap [LowResSnapRotaryScrollableBehavior],
 * [HighResSnapRotaryScrollableBehavior] (see [Modifier.rotaryScrollable] for descriptions of
 * low-res and high-res devices). Note: It's not recommended to extend this interface directly.
 * Please use the provided implementations instead.
 */
public interface RotaryScrollableBehavior {

    /**
     * Executes a scrolling operation based on rotary input.
     *
     * @param timestampMillis The time in milliseconds at which this event occurred
     * @param delta The amount to scroll, in pixels
     * @param inputDeviceId The id for the input device that this event came from
     * @param orientation Orientation of the scrolling
     */
    public suspend fun CoroutineScope.performScroll(
        timestampMillis: Long,
        delta: Float,
        inputDeviceId: Int,
        orientation: Orientation,
    )
}

/**
 * A provider which connects scrollableState to a rotary input for snapping scroll actions.
 *
 * This interface defines the essential properties and methods required for a scrollable to be
 * controlled by rotary input and perform a snap action.
 */
public interface RotarySnapLayoutInfoProvider {

    /**
     * The average size in pixels of an item within the scrollable. This is used to estimate
     * scrolling distances for snapping when responding to rotary input.
     */
    public val averageItemSize: Float

    /** The index of the item that is closest to the center. */
    public val currentItemIndex: Int

    /**
     * The offset in pixels of the currently centered item from its centered position. This value
     * can be positive or negative.
     */
    public val currentItemOffset: Float

    /** The total number of items within the scrollable */
    public val totalItemCount: Int
}

/** Defaults for rotaryScrollable modifier */
public object RotaryScrollableDefaults {

    /**
     * Low snap sensitivity: the standard setting, intended for general use when the user is
     * performing typical UI navigation.
     */
    public const val LowSnapSensitivity: Float = 0.4f

    /**
     * High snap sensitivity: recommended for contexts where even a light or minimal gesture should
     * trigger movement, such as navigating a long list (e.g. at least 10 items) where quick
     * scrolling is desired.
     */
    public const val HighSnapSensitivity: Float = 0.8f

    /**
     * Implementation of [RotaryScrollableBehavior] to define scrolling behaviour with or without
     * fling - used with the [rotaryScrollable] modifier when snapping is not required.
     *
     * If fling is not required, set [flingBehavior] = null. In that case, flinging will not happen
     * and the scrollable content will stop scrolling immediately after the user stops interacting
     * with rotary input.
     *
     * @param scrollableState Scrollable state which will be scrolled while receiving rotary events.
     * @param flingBehavior Optional rotary fling behavior, pass null to turn off fling if
     *   necessary.
     * @param hapticFeedbackEnabled Controls whether haptic feedback is given during rotary
     *   scrolling (true by default). It's recommended to keep the default value of true for premium
     *   scrolling experience.
     */
    @Composable
    public fun behavior(
        scrollableState: ScrollableState,
        flingBehavior: FlingBehavior? = ScrollableDefaults.flingBehavior(),
        hapticFeedbackEnabled: Boolean = true,
    ): RotaryScrollableBehavior {
        val isLowRes = isLowResInput()
        val viewConfiguration = ViewConfiguration.get(LocalContext.current)
        val rotaryHaptics: RotaryHapticHandler =
            rememberRotaryHapticHandler(scrollableState, hapticFeedbackEnabled)

        return flingBehavior(
            scrollableState,
            rotaryHaptics,
            flingBehavior,
            isLowRes,
            viewConfiguration,
        )
    }

    /**
     * Implementation of [RotaryScrollableBehavior] to define scrolling behaviour with snap - used
     * with the [rotaryScrollable] modifier when snapping is required.
     *
     * @param scrollableState Scrollable state which will be scrolled while receiving rotary events.
     * @param layoutInfoProvider A connection between scrollable entities and rotary events.
     * @param snapOffset An optional offset to be applied when snapping the item. Defines the
     *   distance from the center of the scrollable to the center of the snapped item.
     * @param hapticFeedbackEnabled Controls whether haptic feedback is given during rotary
     *   scrolling (true by default). It's recommended to keep the default value of true for premium
     *   scrolling experience.
     * @param snapSensitivity Configures the sensitivity for rotary snapping. Defaults to
     *   [RotaryScrollableDefaults.LowSnapSensitivity].
     */
    @Composable
    public fun snapBehavior(
        scrollableState: ScrollableState,
        layoutInfoProvider: RotarySnapLayoutInfoProvider,
        snapOffset: Dp = 0.dp,
        hapticFeedbackEnabled: Boolean = true,
        @FloatRange(from = 0.0, to = 1.0) snapSensitivity: Float = LowSnapSensitivity,
    ): RotaryScrollableBehavior =
        snapBehavior(
            scrollableState = scrollableState,
            layoutInfoProvider = layoutInfoProvider,
            snapSensitivity = RotarySnapSensitivityValues(snapSensitivity),
            snapOffset = snapOffset,
            hapticFeedbackEnabled = hapticFeedbackEnabled,
        )

    /**
     * Implementation of [RotaryScrollableBehavior] to define scrolling behaviour with snap - used
     * with the [rotaryScrollable] modifier when snapping is required.
     *
     * @param scrollableState Scrollable state which will be scrolled while receiving rotary events.
     * @param layoutInfoProvider A connection between scrollable entities and rotary events.
     * @param snapOffset An optional offset to be applied when snapping the item. Defines the
     *   distance from the center of the scrollable to the center of the snapped item.
     * @param hapticFeedbackEnabled Controls whether haptic feedback is given during rotary
     *   scrolling (true by default). It's recommended to keep the default value of true for premium
     *   scrolling experience.
     */
    @Deprecated(
        "This snapBehavior overload is provided for backwards compatibility with Wear " +
            "Compose 1.5. Please use the new snapBehavior function that takes optional " +
            "snapSensitivity parameter.",
        level = DeprecationLevel.HIDDEN,
    )
    @Composable
    public fun snapBehavior(
        scrollableState: ScrollableState,
        layoutInfoProvider: RotarySnapLayoutInfoProvider,
        snapOffset: Dp = 0.dp,
        hapticFeedbackEnabled: Boolean = true,
    ): RotaryScrollableBehavior =
        snapBehavior(
            scrollableState = scrollableState,
            layoutInfoProvider = layoutInfoProvider,
            snapSensitivity = RotarySnapSensitivityValues.Default,
            snapOffset = snapOffset,
            hapticFeedbackEnabled = hapticFeedbackEnabled,
        )

    /**
     * Implementation of [RotaryScrollableBehavior] to define scrolling behaviour with snap for
     * [ScalingLazyColumn] - used with the [rotaryScrollable] modifier when snapping is required.
     *
     * @param scrollableState [ScalingLazyListState] to which rotary scroll will be connected.
     * @param snapOffset An optional offset to be applied when snapping the item. Defines the
     *   distance from the center of the scrollable to the center of the snapped item.
     * @param hapticFeedbackEnabled Controls whether haptic feedback is given during rotary
     *   scrolling (true by default). It's recommended to keep the default value of true for premium
     *   scrolling experience.
     * @param snapSensitivity Configures the sensitivity for rotary snapping. Defaults to
     *   [RotaryScrollableDefaults.LowSnapSensitivity].
     */
    @Composable
    public fun snapBehavior(
        scrollableState: ScalingLazyListState,
        snapOffset: Dp = 0.dp,
        hapticFeedbackEnabled: Boolean = true,
        @FloatRange(from = 0.0, to = 1.0) snapSensitivity: Float = LowSnapSensitivity,
    ): RotaryScrollableBehavior =
        snapBehavior(
            scrollableState = scrollableState,
            layoutInfoProvider =
                remember(scrollableState) {
                    ScalingLazyColumnRotarySnapLayoutInfoProvider(scrollableState)
                },
            snapOffset = snapOffset,
            snapSensitivity = RotarySnapSensitivityValues(snapSensitivity),
            hapticFeedbackEnabled = hapticFeedbackEnabled,
        )

    /**
     * Implementation of [RotaryScrollableBehavior] to define scrolling behaviour with snap for
     * [ScalingLazyColumn] - used with the [rotaryScrollable] modifier when snapping is required.
     *
     * @param scrollableState [ScalingLazyListState] to which rotary scroll will be connected.
     * @param snapOffset An optional offset to be applied when snapping the item. Defines the
     *   distance from the center of the scrollable to the center of the snapped item.
     * @param hapticFeedbackEnabled Controls whether haptic feedback is given during rotary
     *   scrolling (true by default). It's recommended to keep the default value of true for premium
     *   scrolling experience.
     */
    @Deprecated(
        "This snapBehavior overload is provided for backwards compatibility with Wear " +
            "Compose 1.5. Please use the new snapBehavior function that takes optional " +
            "snapSensitivity parameter.",
        level = DeprecationLevel.HIDDEN,
    )
    @Composable
    public fun snapBehavior(
        scrollableState: ScalingLazyListState,
        snapOffset: Dp = 0.dp,
        hapticFeedbackEnabled: Boolean = true,
    ): RotaryScrollableBehavior =
        snapBehavior(
            scrollableState = scrollableState,
            layoutInfoProvider =
                remember(scrollableState) {
                    ScalingLazyColumnRotarySnapLayoutInfoProvider(scrollableState)
                },
            snapOffset = snapOffset,
            snapSensitivity = RotarySnapSensitivityValues.Default,
            hapticFeedbackEnabled = hapticFeedbackEnabled,
        )

    /**
     * Implementation of [RotaryScrollableBehavior] to define scrolling behaviour with snap for
     * [TransformingLazyColumn] - used with the [rotaryScrollable] modifier when snapping is
     * required. Items taller than their snap segment threshold are split into equal segments, each
     * with its own snap point; see
     * [androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope.snapSegmentThreshold]
     * to customize or disable splitting for an item.
     *
     * Positive thresholds below an item's measured height (read from
     * [androidx.wear.compose.foundation.lazy.TransformingLazyColumnVisibleItemInfo.snapSegmentThreshold])
     * are coerced to between 20% and 100% of the viewport height; values at least the measured
     * height keep the item whole with a single snap point at its center, and `0` uses the default
     * threshold.
     *
     * @param scrollableState [TransformingLazyColumnState] to which rotary scroll will be
     *   connected.
     * @param snapOffset An optional offset to be applied when snapping. Defines the distance from
     *   the center of the scrollable to the center of the snapped item or segment.
     * @param hapticFeedbackEnabled Controls whether haptic feedback is given during rotary
     *   scrolling (true by default). It's recommended to keep the default value of true for premium
     *   scrolling experience.
     * @param snapSensitivity Configures the sensitivity for rotary snapping. Defaults to
     *   [LowSnapSensitivity].
     */
    @OptIn(ExperimentalWearFoundationApi::class)
    @Composable
    public fun snapBehavior(
        scrollableState: TransformingLazyColumnState,
        snapOffset: Dp = 0.dp,
        hapticFeedbackEnabled: Boolean = true,
        @FloatRange(from = 0.0, to = 1.0) snapSensitivity: Float = LowSnapSensitivity,
    ): RotaryScrollableBehavior {
        if (!WearComposeFoundationFlags.isTransformingLazyColumnSnapSegmentsEnabled) {
            return snapBehavior(
                scrollableState = scrollableState,
                layoutInfoProvider =
                    remember(scrollableState) {
                        TransformingLazyColumnRotarySnapLayoutInfoProvider(scrollableState)
                    },
                snapOffset = snapOffset,
                snapSensitivity = RotarySnapSensitivityValues(snapSensitivity),
                hapticFeedbackEnabled = hapticFeedbackEnabled,
            )
        }
        val isLowRes = isLowResInput()
        val density = LocalDensity.current
        val snapOffsetPx = with(density) { snapOffset.roundToPx() }
        val reverseSnapCancelThresholdPx = with(density) { ReverseSnapCancelThreshold.toPx() }
        val snapPoints = rememberTransformingLazyColumnSnapPoints(scrollableState, snapOffsetPx)
        val rotaryHaptics: RotaryHapticHandler =
            rememberRotaryHapticHandler(scrollableState, hapticFeedbackEnabled)

        return remember(
            scrollableState,
            snapPoints,
            rotaryHaptics,
            snapSensitivity,
            isLowRes,
            reverseSnapCancelThresholdPx,
        ) {
            snapBehavior(
                scrollableState = scrollableState,
                rotaryHaptics = rotaryHaptics,
                snapSensitivity = RotarySnapSensitivityValues(snapSensitivity),
                isLowRes = isLowRes,
                stepSize = { snapPoints.current().stepSize() },
                snapHandlerFactory = {
                    TransformingLazyColumnSnapHandler(scrollableState, snapPoints)
                },
                followRotaryInput = true,
                reverseSnapCancelThresholdPx = reverseSnapCancelThresholdPx,
            )
        }
    }

    /**
     * Implementation of [RotaryScrollableBehavior] to define scrolling behaviour with snap for
     * [HorizontalPager] and [VerticalPager].
     *
     * @param pagerState [PagerState] to which rotary scroll will be connected.
     * @param snapOffset An optional offset to be applied when snapping the item. Defines the
     *   distance from the center of the scrollable to the center of the snapped item.
     * @param hapticFeedbackEnabled Controls whether haptic feedback is given during rotary
     *   scrolling (true by default). It's recommended to keep the default value of true for premium
     *   scrolling experience.
     * @param snapSensitivity Configures the sensitivity for rotary snapping. Defaults to
     *   [RotaryScrollableDefaults.HighSnapSensitivity] which is suitable for Pagers with at least
     *   10 pages. See also [RotaryScrollableDefaults.LowSnapSensitivity] for context where there
     *   are fewer pages.
     */
    @Composable
    public fun snapBehavior(
        pagerState: PagerState,
        snapOffset: Dp = 0.dp,
        hapticFeedbackEnabled: Boolean = true,
        @FloatRange(from = 0.0, to = 1.0) snapSensitivity: Float = HighSnapSensitivity,
    ): RotaryScrollableBehavior =
        snapBehavior(
            scrollableState = pagerState,
            layoutInfoProvider =
                remember(pagerState) { PagerRotarySnapLayoutInfoProvider(pagerState) },
            snapSensitivity = RotarySnapSensitivityValues(snapSensitivity),
            snapOffset = snapOffset,
            hapticFeedbackEnabled = hapticFeedbackEnabled,
        )

    /**
     * Implementation of [RotaryScrollableBehavior] to define scrolling behaviour with snap for
     * [HorizontalPager] and [VerticalPager].
     *
     * @param pagerState [PagerState] to which rotary scroll will be connected.
     * @param snapOffset An optional offset to be applied when snapping the item. Defines the
     *   distance from the center of the scrollable to the center of the snapped item.
     * @param hapticFeedbackEnabled Controls whether haptic feedback is given during rotary
     *   scrolling (true by default). It's recommended to keep the default value of true for premium
     *   scrolling experience.
     */
    @Deprecated(
        "This snapBehavior overload is provided for backwards compatibility with Wear " +
            "Compose 1.5. Please use the new snapBehavior function that takes optional " +
            "snapSensitivity parameter.",
        level = DeprecationLevel.HIDDEN,
    )
    @Composable
    public fun snapBehavior(
        pagerState: PagerState,
        snapOffset: Dp = 0.dp,
        hapticFeedbackEnabled: Boolean = true,
    ): RotaryScrollableBehavior {
        return snapBehavior(
            scrollableState = pagerState,
            layoutInfoProvider =
                remember(pagerState) { PagerRotarySnapLayoutInfoProvider(pagerState) },
            snapSensitivity = RotarySnapSensitivityValues.High,
            snapOffset = snapOffset,
            hapticFeedbackEnabled = hapticFeedbackEnabled,
        )
    }

    @Composable
    private fun snapBehavior(
        scrollableState: ScrollableState,
        layoutInfoProvider: RotarySnapLayoutInfoProvider,
        snapSensitivity: RotarySnapSensitivityValues,
        snapOffset: Dp,
        hapticFeedbackEnabled: Boolean,
    ): RotaryScrollableBehavior {
        val isLowRes = isLowResInput()
        val snapOffsetPx = with(LocalDensity.current) { snapOffset.roundToPx() }
        val rotaryHaptics: RotaryHapticHandler =
            rememberRotaryHapticHandler(scrollableState, hapticFeedbackEnabled)

        return remember(scrollableState, layoutInfoProvider, rotaryHaptics, snapOffset, isLowRes) {
            snapBehavior(
                scrollableState = scrollableState,
                rotaryHaptics = rotaryHaptics,
                snapSensitivity = snapSensitivity,
                isLowRes = isLowRes,
                stepSize = { layoutInfoProvider.averageItemSize },
                snapHandlerFactory = {
                    RotarySnapHandler(scrollableState, layoutInfoProvider, snapOffsetPx)
                },
            )
        }
    }

    /** Returns whether the input is Low-res (a bezel) or high-res (a crown/rsb). */
    @Composable
    private fun isLowResInput(): Boolean =
        LocalContext.current.packageManager.hasSystemFeature(
            "android.hardware.rotaryencoder.lowres"
        )

    // These values represent the timeframe for a fling event. A bigger value is assigned
    // to low-res input due to the lower frequency of low-res rotary events.
    internal const val LowResFlingTimeframe: Long = 100L
    internal const val HighResFlingTimeframe: Long = 30L
}

/** An implementation of rotary scroll adapter for ScalingLazyColumn */
internal class ScalingLazyColumnRotarySnapLayoutInfoProvider(
    private val scrollableState: ScalingLazyListState
) : RotarySnapLayoutInfoProvider {

    /** Calculates the average item height by averaging the height of visible items. */
    override val averageItemSize: Float
        get() {
            val visibleItems = scrollableState.layoutInfo.visibleItemsInfo
            return if (visibleItems.isNotEmpty()) {
                (visibleItems.fastSumBy { it.unadjustedSize } / visibleItems.size).toFloat()
            } else 0f
        }

    /** Current (centered) item index */
    override val currentItemIndex: Int
        get() = scrollableState.centerItemIndex

    /** The offset from the item center. */
    override val currentItemOffset: Float
        get() = scrollableState.centerItemScrollOffset.toFloat()

    /** The total count of items in ScalingLazyColumn */
    override val totalItemCount: Int
        get() = scrollableState.layoutInfo.totalItemsCount
}

/** An implementation of rotary scroll adapter for TransformingLazyColumn */
internal class TransformingLazyColumnRotarySnapLayoutInfoProvider(
    private val scrollableState: TransformingLazyColumnState
) : RotarySnapLayoutInfoProvider {

    /** Calculates the average item height by averaging the height of visible items. */
    override val averageItemSize: Float
        get() {
            val measureResult = scrollableState.layoutInfoState.value
            return if (measureResult.visibleItems.isNotEmpty()) {
                (measureResult.visibleItemsAverageHeight + measureResult.itemSpacing).toFloat()
            } else 0f
        }

    /** Current (centered) item index */
    override val currentItemIndex: Int
        get() = scrollableState.anchorItemIndex

    /** The offset from the item center. */
    override val currentItemOffset: Float
        get() = scrollableState.anchorItemScrollOffset.toFloat()

    /** The total count of items in TransformingLazyColumn */
    override val totalItemCount: Int
        get() = scrollableState.layoutInfo.totalItemsCount
}

/** An implementation of rotary scroll adapter for Pager */
internal class PagerRotarySnapLayoutInfoProvider(private val state: PagerState) :
    RotarySnapLayoutInfoProvider {

    /** Calculates the average item height by just taking the pageSize. */
    override val averageItemSize: Float
        get() = state.pagerState.layoutInfo.pageSize.toFloat()

    /** Current page */
    override val currentItemIndex: Int
        get() = state.pagerState.currentPage

    /** The offset from the page center. */
    override val currentItemOffset: Float
        get() = state.pagerState.currentPageOffsetFraction * averageItemSize

    /** The total count of items in Pager */
    override val totalItemCount: Int
        get() = state.pagerState.pageCount
}

internal class RotaryScrollLogic(
    overscrollEffect: OverscrollEffect?,
    nestedScrollDispatcher: NestedScrollDispatcher?,
    reverseDirection: Boolean,
) {

    var overscrollEffect: OverscrollEffect? = overscrollEffect
        private set

    var nestedScrollDispatcher: NestedScrollDispatcher? = nestedScrollDispatcher
        private set

    var reverseDirection: Boolean = reverseDirection
        private set

    var orientation = Vertical

    fun ScrollScope.scroll(delta: Float, scrollableState: ScrollableState): Offset {
        val overscroll = overscrollEffect
        return if (overscroll != null && scrollableState.shouldDispatchOverscroll) {
            overscroll.applyToScroll(delta.toOffset().reverseIfNeeded(), UserInput) { offset ->
                performScroll(offset, nestedScrollDispatcher)
            }
        } else {
            performScroll(delta.toOffset().reverseIfNeeded(), nestedScrollDispatcher)
        }
    }

    suspend fun ScrollScope.fling(
        velocity: Float,
        flingBehavior: FlingBehavior?,
        scrollableState: ScrollableState,
    ): Float {
        var consumedVelocity = Velocity.Zero
        val overscroll = overscrollEffect
        if (overscroll != null && scrollableState.shouldDispatchOverscroll) {
            overscroll.applyToFling(velocity.reverseIfNeeded().toVelocity()) { velocityToApply ->
                consumedVelocity =
                    performFling(velocityToApply, nestedScrollDispatcher, flingBehavior)
                consumedVelocity
            }
        } else {
            consumedVelocity =
                performFling(
                    velocity.reverseIfNeeded().toVelocity(),
                    nestedScrollDispatcher,
                    flingBehavior,
                )
        }
        return consumedVelocity.toFloat().reverseIfNeeded()
    }

    private fun ScrollScope.performScroll(
        delta: Offset,
        nestedScrollDispatcher: NestedScrollDispatcher?,
    ): Offset {
        if (nestedScrollDispatcher != null) {
            val consumedByPreScroll = nestedScrollDispatcher.dispatchPreScroll(delta, UserInput)
            val scrollAvailableAfterPreScroll = delta - consumedByPreScroll

            val singleAxisDeltaForSelfScroll =
                scrollAvailableAfterPreScroll.toFloat().reverseIfNeeded()

            val consumedBySelfScroll =
                scrollBy(singleAxisDeltaForSelfScroll).reverseIfNeeded().toOffset()

            val deltaAvailableAfterScroll = scrollAvailableAfterPreScroll - consumedBySelfScroll

            val consumedByPostScroll =
                nestedScrollDispatcher.dispatchPostScroll(
                    consumedBySelfScroll,
                    deltaAvailableAfterScroll,
                    UserInput,
                )

            debugLog {
                "performScroll: Scrollable delta: $delta, " +
                    "consumedByPreScroll: $consumedByPreScroll, " +
                    "scrollAvailableAfterPreScroll: $scrollAvailableAfterPreScroll, " +
                    "scrollBy: $singleAxisDeltaForSelfScroll, " +
                    "consumedBySelfScroll: $consumedBySelfScroll, " +
                    "deltaAvailableAfterScroll: $deltaAvailableAfterScroll"
            }
            return consumedByPreScroll + consumedBySelfScroll + consumedByPostScroll
        } else {
            return scrollBy(delta.toFloat()).toOffset()
        }
    }

    private suspend fun ScrollScope.performFling(
        velocity: Velocity,
        nestedScrollDispatcher: NestedScrollDispatcher?,
        flingBehavior: FlingBehavior?,
    ): Velocity {
        val afterPreFling =
            velocity - (nestedScrollDispatcher?.dispatchPreFling(velocity) ?: Velocity.Zero)
        val afterFling =
            (if (flingBehavior != null) {
                    with(flingBehavior) {
                        performFling(afterPreFling.toFloat().reverseIfNeeded()).reverseIfNeeded()
                    }
                } else afterPreFling.toFloat().reverseIfNeeded())
                .toVelocity()

        val consumedByPostFling =
            nestedScrollDispatcher?.dispatchPostFling((afterPreFling - afterFling), afterFling)
                ?: Velocity.Zero
        val remainingVelocity = afterFling - consumedByPostFling

        debugLog {
            "performFling: Flinging with velocity: $velocity, " +
                "Velocity after dispatchPreFling: $afterPreFling, " +
                "Velocity after performFling: $afterFling, " +
                "remainingVelocity: $remainingVelocity"
        }
        // Returns consumed velocity
        return velocity - remainingVelocity
    }

    fun update(
        overscrollEffect: OverscrollEffect?,
        nestedScrollDispatcher: NestedScrollDispatcher?,
        reverseDirection: Boolean,
    ) {
        this.overscrollEffect = overscrollEffect
        this.nestedScrollDispatcher = nestedScrollDispatcher
        this.reverseDirection = reverseDirection
    }

    // TODO(b/397650406): Implement a more efficient way to reverse the scroll direction
    fun Float.reverseIfNeeded(): Float = if (reverseDirection) this else -this

    fun Offset.reverseIfNeeded(): Offset = if (reverseDirection) this else -this

    fun Float.toOffset(): Offset =
        when {
            orientation == Horizontal -> Offset(this, 0f)
            else -> Offset(0f, this)
        }

    fun Offset.singleAxisOffset(): Offset =
        if (orientation == Horizontal) copy(y = 0f) else copy(x = 0f)

    fun Offset.toFloat(): Float = if (orientation == Horizontal) this.x else this.y

    fun Float.toVelocity(): Velocity =
        when {
            orientation == Horizontal -> Velocity(this, 0f)
            else -> Velocity(0f, this)
        }

    private fun Velocity.toFloat(): Float = if (orientation == Horizontal) this.x else this.y

    private fun Velocity.singleAxisVelocity(): Velocity =
        if (orientation == Horizontal) copy(y = 0f) else copy(x = 0f)
}

/**
 * Handles scroll with fling.
 *
 * @param scrollableState Scrollable state which will be scrolled while receiving rotary events
 * @param flingBehavior Logic describing Fling behavior. If null - fling will not happen
 * @param isLowRes Whether the input is Low-res (a bezel) or high-res(a crown/rsb)
 * @param viewConfiguration [ViewConfiguration] for accessing default fling values
 * @return A scroll with fling implementation of [RotaryScrollableBehavior] which is suitable for
 *   both low-res and high-res inputs (see [Modifier.rotaryScrollable] for descriptions of low-res
 *   and high-res devices).
 */
private fun flingBehavior(
    scrollableState: ScrollableState,
    rotaryHaptics: RotaryHapticHandler,
    flingBehavior: FlingBehavior? = null,
    isLowRes: Boolean,
    viewConfiguration: ViewConfiguration,
): RotaryScrollableBehavior {

    fun rotaryFlingHandler(inputDeviceId: Int, initialTimestamp: Long) = flingBehavior?.run {
        RotaryFlingHandler(
            scrollableState = scrollableState,
            flingBehavior = flingBehavior,
            flingTimeframe =
                if (isLowRes) RotaryScrollableDefaults.LowResFlingTimeframe
                else RotaryScrollableDefaults.HighResFlingTimeframe,
            viewConfiguration = viewConfiguration,
            inputDeviceId = inputDeviceId,
            initialTimestamp = initialTimestamp,
        )
    }

    fun scrollHandler() = RotaryScrollHandler(scrollableState)

    return FlingRotaryScrollableBehavior(
        isLowRes,
        rotaryHaptics,
        rotaryFlingHandlerFactory = { inputDeviceId: Int, initialTimestamp: Long ->
            rotaryFlingHandler(inputDeviceId, initialTimestamp)
        },
        scrollHandlerFactory = { scrollHandler() },
    )
}

/**
 * Handles scroll with snap.
 *
 * @param rotaryHaptics Implementation of [RotaryHapticHandler] which handles haptics for rotary
 *   usage
 * @param snapSensitivity Sensitivity of the rotary snap.
 * @param isLowRes Whether the input is Low-res (a bezel) or high-res(a crown/rsb)
 * @param stepSize Distance between two snap positions, used for the snap threshold.
 * @param snapHandlerFactory Creates the handler that moves the list to the snap target.
 * @param followRotaryInput See [HighResSnapRotaryScrollableBehavior].
 * @return A snap implementation of [RotaryScrollableBehavior] which is either suitable for low-res
 *   or high-res input (see [Modifier.rotaryScrollable] for descriptions of low-res and high-res
 *   devices).
 */
private fun snapBehavior(
    scrollableState: ScrollableState,
    rotaryHaptics: RotaryHapticHandler,
    snapSensitivity: RotarySnapSensitivityValues,
    isLowRes: Boolean,
    stepSize: () -> Float,
    snapHandlerFactory: () -> RotarySnapTargetHandler,
    followRotaryInput: Boolean = false,
    reverseSnapCancelThresholdPx: Float = DefaultReverseSnapCancelThresholdPx,
): RotaryScrollableBehavior {
    return if (isLowRes) {
        LowResSnapRotaryScrollableBehavior(
            rotaryHaptics = rotaryHaptics,
            snapHandlerFactory = snapHandlerFactory,
        )
    } else {
        HighResSnapRotaryScrollableBehavior(
            rotaryHaptics = rotaryHaptics,
            scrollDistanceDivider = snapSensitivity.resistanceFactor,
            thresholdHandlerFactory = {
                ThresholdHandler(
                    minThresholdDivider = snapSensitivity.minThresholdDivider,
                    maxThresholdDivider = snapSensitivity.maxThresholdDivider,
                    averageItemSize = stepSize,
                )
            },
            snapHandlerFactory = snapHandlerFactory,
            scrollHandlerFactory = { RotaryScrollHandler(scrollableState) },
            followRotaryInput = followRotaryInput,
            reverseSnapCancelThresholdPx = reverseSnapCancelThresholdPx,
        )
    }
}

/**
 * An abstract base class for handling scroll events. Has implementations for handling scroll
 * with/without fling [FlingRotaryScrollableBehavior] and for handling snap
 * [LowResSnapRotaryScrollableBehavior], [HighResSnapRotaryScrollableBehavior] (see
 * [Modifier.rotaryScrollable] for descriptions of low-res and high-res devices ).
 */
internal abstract class BaseRotaryScrollableBehavior : RotaryScrollableBehavior {

    // Threshold for detection of a new gesture
    private val gestureThresholdTime = 200L
    protected var previousScrollEventTime = -1L

    protected fun isNewScrollEvent(timestamp: Long): Boolean {
        val timeDelta = timestamp - previousScrollEventTime
        return previousScrollEventTime == -1L || timeDelta > gestureThresholdTime
    }

    internal var scrollLogic: RotaryScrollLogic = RotaryScrollLogic(null, null, false)
}

/**
 * This class does a smooth animation when the scroll by N pixels is done. This animation works well
 * on Rsb(high-res) and Bezel(low-res) devices.
 */
internal class RotaryScrollHandler(private val scrollableState: ScrollableState) {
    private var sequentialAnimation = false
    private var scrollAnimation = AnimationState(0f)
    private var prevPosition = 0f
    private var scrollJob: Job = CompletableDeferred<Unit>()

    /** Produces scroll to [targetValue] */
    fun scrollToTarget(
        coroutineScope: CoroutineScope,
        targetValue: Float,
        scrollLogic: RotaryScrollLogic,
    ) {
        cancelScrollIfActive()

        scrollJob = coroutineScope.async { scrollTo(targetValue, scrollLogic) }
    }

    fun cancelScrollIfActive() {
        if (scrollJob.isActive) scrollJob.cancel()
    }

    /** Produces scroll to [targetValue] at once, without animation. */
    fun scrollToTargetDirectly(
        coroutineScope: CoroutineScope,
        targetValue: Float,
        scrollLogic: RotaryScrollLogic,
    ) {
        cancelScrollIfActive()

        scrollJob = coroutineScope.async {
            scrollableState.scroll(MutatePriority.Default) {
                with(scrollLogic) { scroll(targetValue - prevPosition, scrollableState) }
                prevPosition = targetValue
                scrollAnimation = AnimationState(targetValue)
                sequentialAnimation = false
            }
        }
    }

    private suspend fun scrollTo(targetValue: Float, scrollLogic: RotaryScrollLogic) {
        scrollableState.scroll(MutatePriority.Default) {
            debugLog { "ScrollAnimation value before start: ${scrollAnimation.value}" }

            val animationSpec =
                if (scrollableState.atTheEdge) {
                    spring(visibilityThreshold = EdgeVisibilityThreshold)
                } else {
                    spring()
                }

            scrollAnimation.animateTo(
                targetValue,
                animationSpec = animationSpec,
                sequentialAnimation = sequentialAnimation,
            ) {
                val delta = value - prevPosition
                with(scrollLogic) { scroll(delta, scrollableState) }

                prevPosition = value
                sequentialAnimation = value != this.targetValue
            }
            // After the scroll ends we need to call a fling with 0f velocity for proper overscroll
            // and nested scroll support.
            with(scrollLogic) { fling(0f, null, scrollableState) }
        }
    }
}

/**
 * Moves the list to the snap target for [HighResSnapRotaryScrollableBehavior] and
 * [LowResSnapRotaryScrollableBehavior]. See [RotarySnapHandler] for the item based implementation.
 */
internal interface RotarySnapTargetHandler {
    /**
     * Moves the snap target by [moveForElements] steps. See [RotarySnapHandler.updateSnapTarget].
     */
    fun updateSnapTarget(moveForElements: Int, sequentialSnap: Boolean)

    /** Performs snapping to the closest snap position. */
    suspend fun snapToClosestItem(scrollLogic: RotaryScrollLogic)

    /** Returns true if top edge was reached */
    fun topEdgeReached(): Boolean

    /** Returns true if bottom edge was reached */
    fun bottomEdgeReached(): Boolean

    /** Performs snapping to the target set in [updateSnapTarget]. */
    suspend fun snapToTargetItem(scrollLogic: RotaryScrollLogic)
}

/** A helper class for snapping with rotary. */
internal class RotarySnapHandler(
    private val scrollableState: ScrollableState,
    private val layoutInfoProvider: RotarySnapLayoutInfoProvider,
    private val snapOffset: Int,
) : RotarySnapTargetHandler {
    private var snapTarget: Int = layoutInfoProvider.currentItemIndex
    private var sequentialSnap: Boolean = false

    private var anim = AnimationState(0f)
    private var expectedDistance = 0f

    private val defaultStiffness = 200f
    private var snapTargetUpdated = true

    /**
     * Updating snapping target. This method should be called before [snapToTargetItem].
     *
     * Snapping is done for current + [moveForElements] items.
     *
     * If [sequentialSnap] is true, items are summed up together. For example, if [updateSnapTarget]
     * is called with [moveForElements] = 2, 3, 5 -> then the snapping will happen to current + 10
     * items
     *
     * If [sequentialSnap] is false, then [moveForElements] are not summed up together.
     */
    override fun updateSnapTarget(moveForElements: Int, sequentialSnap: Boolean) {
        this.sequentialSnap = sequentialSnap
        if (sequentialSnap) {
            snapTarget += moveForElements
        } else {
            snapTarget = layoutInfoProvider.currentItemIndex + moveForElements
        }
        snapTargetUpdated = true
        snapTarget =
            snapTarget.coerceIn(0..(layoutInfoProvider.totalItemCount - 1).coerceAtLeast(0))
        debugLog { "Snap target updated to $snapTarget, moveForElements: $moveForElements" }
    }

    /** Performs snapping to the closest item. */
    override suspend fun snapToClosestItem(scrollLogic: RotaryScrollLogic) {
        // Perform the snapping animation
        scrollableState.scroll(MutatePriority.Default) {
            debugLog {
                "snap to the closest item, centeredItem: ${layoutInfoProvider.currentItemIndex}, currentItemOffset: ${layoutInfoProvider.currentItemOffset}"
            }
            var prevPosition = 0f

            // Create and execute the snap animation
            AnimationState(0f).animateTo(
                targetValue = -layoutInfoProvider.currentItemOffset,
                animationSpec = tween(durationMillis = 100, easing = FastOutSlowInEasing),
            ) {
                val animDelta = value - prevPosition
                with(scrollLogic) { scroll(animDelta, scrollableState) }
                prevPosition = value
            }
            // Update the snap target to ensure consistency
            snapTarget = layoutInfoProvider.currentItemIndex
            // After the scroll ends we need to call a fling with 0f velocity for proper overscroll
            // and nested scroll support.
            with(scrollLogic) { fling(0f, null, scrollableState) }
        }
    }

    /** Returns true if top edge was reached */
    override fun topEdgeReached(): Boolean = snapTarget <= 0

    /** Returns true if bottom edge was reached */
    override fun bottomEdgeReached(): Boolean = snapTarget >= layoutInfoProvider.totalItemCount - 1

    /** Performs snapping to the specified in [updateSnapTarget] element */
    override suspend fun snapToTargetItem(scrollLogic: RotaryScrollLogic) {
        if (!sequentialSnap) anim = AnimationState(0f)

        scrollableState.scroll(MutatePriority.Default) {
            // If snapTargetUpdated is true -means the target was updated so we
            // need to do snap animation again
            while (snapTargetUpdated) {
                snapTargetUpdated = false
                var latestCenterItem: Int
                var continueFirstScroll = true
                debugLog { "snapTarget $snapTarget" }

                // First part of animation. Performing it until the target element centered.
                while (continueFirstScroll) {
                    latestCenterItem = layoutInfoProvider.currentItemIndex
                    expectedDistance = expectedDistanceTo(snapTarget, snapOffset)
                    debugLog {
                        "expectedDistance = $expectedDistance, " +
                            "scrollableState.centerItemScrollOffset " +
                            "${layoutInfoProvider.currentItemOffset}"
                    }

                    continueFirstScroll = false
                    var prevPosition = anim.value

                    val animationSpec =
                        if (scrollableState.atTheEdge) {
                            spring(visibilityThreshold = EdgeVisibilityThreshold)
                        } else {
                            spring(
                                stiffness = defaultStiffness,
                                visibilityThreshold = SnapVisibilityThreshold,
                            )
                        }

                    anim.animateTo(
                        prevPosition + expectedDistance,
                        animationSpec = animationSpec,
                        sequentialAnimation = (anim.velocity != 0f),
                    ) {
                        // Exit animation if snap target was updated
                        if (snapTargetUpdated) cancelAnimation()

                        val animDelta = value - prevPosition
                        debugLog {
                            "First animation, value:$value, velocity:$velocity, " +
                                "animDelta:$animDelta"
                        }
                        with(scrollLogic) { scroll(animDelta, scrollableState) }
                        prevPosition = value

                        if (latestCenterItem != layoutInfoProvider.currentItemIndex) {
                            continueFirstScroll = true
                            cancelAnimation()
                            return@animateTo
                        }

                        debugLog {
                            "centerItemIndex = ${layoutInfoProvider.currentItemIndex} " +
                                "currentItemOffset = ${layoutInfoProvider.currentItemOffset}"
                        }
                        if (layoutInfoProvider.currentItemIndex == snapTarget) {
                            debugLog { "Target is near the centre. Cancelling first animation" }
                            expectedDistance = -layoutInfoProvider.currentItemOffset + snapOffset
                            continueFirstScroll = false
                            cancelAnimation()
                            return@animateTo
                        }
                    }
                }

                // Exit animation if snap target was updated.
                // If we are at the edge, we also skip the second part of the animation.
                // This allows us to immediately trigger fling(0f), handing control to the
                // OverscrollEffect for a smooth bounce-back.
                if (snapTargetUpdated || scrollableState.atTheEdge) continue

                // Second part of Animation - animating to the centre of target element.
                var prevPosition = anim.value
                anim.animateTo(
                    prevPosition + expectedDistance,
                    animationSpec =
                        SpringSpec(
                            stiffness = defaultStiffness,
                            visibilityThreshold = SnapVisibilityThreshold,
                        ),
                    sequentialAnimation = (anim.velocity != 0f),
                ) {
                    // Exit animation if snap target was updated
                    if (snapTargetUpdated) cancelAnimation()

                    val animDelta = value - prevPosition
                    debugLog { "Final animation. velocity:$velocity, animDelta:$animDelta" }
                    with(scrollLogic) { scroll(animDelta, scrollableState) }
                    prevPosition = value
                }
            }
            // After the scroll ends we need to call a fling with 0f velocity for proper overscroll
            // and nested scroll support.
            with(scrollLogic) { fling(0f, null, scrollableState) }
        }
    }

    private fun expectedDistanceTo(index: Int, targetScrollOffset: Int): Float {
        val averageSize = layoutInfoProvider.averageItemSize
        val indexesDiff = index - layoutInfoProvider.currentItemIndex
        debugLog { "Average size $averageSize" }
        return (averageSize * indexesDiff) + targetScrollOffset -
            layoutInfoProvider.currentItemOffset
    }
}

/** [RotarySnapTargetHandler] for [TransformingLazyColumn] that steps through [snapPoints]. */
internal class TransformingLazyColumnSnapHandler(
    private val state: TransformingLazyColumnState,
    private val snapPoints: TransformingLazyColumnSnapPointsProvider,
) : RotarySnapTargetHandler {
    private var target: TransformingLazyColumnSnapTarget? = null
    /** Whether the list is settling back on the snap point it is on rather than advancing. */
    private var snapBack = false
    private var targetUpdated = false

    override fun updateSnapTarget(moveForElements: Int, sequentialSnap: Boolean) {
        if (moveForElements != 0) snapBack = false
        val points = snapPoints.current()
        val base = resolvedOrNearestTarget(points, useCurrentTarget = sequentialSnap) ?: return
        target = base.copy(pendingSteps = base.pendingSteps + moveForElements).resolve(points)
        targetUpdated = true
    }

    override suspend fun snapToClosestItem(scrollLogic: RotaryScrollLogic) {
        target = snapPoints.current().nearestTarget()
        snapBack = true
        targetUpdated = true
        snapToTargetItem(scrollLogic)
    }

    override fun topEdgeReached(): Boolean = !canStep(-1)

    override fun bottomEdgeReached(): Boolean = !canStep(1)

    override suspend fun snapToTargetItem(scrollLogic: RotaryScrollLogic) {
        state.scroll(MutatePriority.Default) {
            do {
                springToTarget(scrollLogic)
                if (!targetUpdated) {
                    settleRemainingOffset(scrollLogic)
                    // After the scroll ends we need to call a fling with 0f velocity for proper
                    // overscroll and nested scroll support.
                    with(scrollLogic) { fling(0f, null, state) }
                }
            } while (targetUpdated)
        }
    }

    private fun canStep(direction: Int): Boolean {
        val points = snapPoints.current()
        return resolvedOrNearestTarget(points)?.canStep(direction, points) ?: false
    }

    /** [target] resolved on [points] if still laid out, or [nearestTarget]. */
    private fun resolvedOrNearestTarget(
        points: TransformingLazyColumnSnapPoints,
        useCurrentTarget: Boolean = true,
    ): TransformingLazyColumnSnapTarget? =
        target?.takeIf { useCurrentTarget }?.resolve(points)?.takeIf { points.indexOf(it.key) >= 0 }
            ?: points.nearestTarget()

    /**
     * Remaining scroll to the target, or null if there is none. A target that is no longer laid out
     * moves to the first or last snap point if it is beyond them (for example an edge snap point
     * whose key changed), or else is replaced with the nearest snap point.
     */
    private fun distanceToTarget(): Float? {
        val points = snapPoints.current()
        val resolved = target?.resolve(points) ?: return null
        resolved.distance(points)?.let {
            target = resolved
            return it
        }
        val nearest = points.nearestTarget() ?: return null
        target = nearest
        return nearest.distance(points)
    }

    /** A target on the snap point nearest to the snap line, stepping by the current step size. */
    private fun TransformingLazyColumnSnapPoints.nearestTarget() = nearest?.let {
        TransformingLazyColumnSnapTarget(it.key, stepPx = stepSize())
    }

    private val snapSpring: SpringSpec<Float>
        get() =
            if (snapBack) {
                TransformingLazyColumnSnapSprings.SnapBackSpring
            } else {
                TransformingLazyColumnSnapSprings.SnapForwardSpring
            }

    /**
     * Springs the list to the target, re-aiming it with its velocity kept when the target moves
     * (items transformed at the edges, steps added). Stops at the edges of the list.
     *
     * Relies on [ScrollScope.scrollBy] remeasuring the list synchronously, so that the layout read
     * right after each scroll, to check the remaining distance, is up to date.
     */
    private suspend fun ScrollScope.springToTarget(scrollLogic: RotaryScrollLogic) {
        val anim = AnimationState(0f)
        repeat(TransformingLazyColumnSnapSprings.MaxRetargets) {
            if (!springOnce(anim, scrollLogic, reaim = true)) return
        }
        // Out of re-aims: settle on the target as it is now, without re-aiming, rather than stop
        // between snap points.
        springOnce(anim, scrollLogic, reaim = false)
    }

    /**
     * Continuous remaining scroll to the target, combining [distanceToTarget] with pending
     * sub-pixel [TransformingLazyColumnState.scrollToBeConsumed].
     */
    private fun remainingDistanceToTarget(): Float? =
        distanceToTarget()?.let { it + state.scrollToBeConsumed }

    private fun ScrollScope.settleRemainingOffset(scrollLogic: RotaryScrollLogic) {
        val remaining = distanceToTarget()
        if (
            remaining != null &&
                target?.pendingSteps == 0 &&
                abs(remaining) <= TransformingLazyColumnSnapSprings.RetargetDriftPx
        ) {
            val delta = snapRemainingScrollDelta(state, remaining)
            if (delta != 0f) {
                with(scrollLogic) { scroll(delta, state) }
            }
        }
        state.clearSubpixelScrollResidual()
    }

    /**
     * Springs [anim] to the target, stopping at the edges of the list. If [reaim], stops early and
     * returns true when the target moved, to spring again to where it is now.
     */
    private suspend fun ScrollScope.springOnce(
        anim: AnimationState<Float, AnimationVector1D>,
        scrollLogic: RotaryScrollLogic,
        reaim: Boolean,
    ): Boolean {
        targetUpdated = false
        val layoutDistance = distanceToTarget() ?: return false
        if (layoutDistance == 0f && anim.velocity == 0f) return false
        val goal = anim.value + layoutDistance + state.scrollToBeConsumed
        var previous = anim.value
        var retarget = false
        anim.animateTo(goal, snapSpring, sequentialAnimation = true) {
            val delta = value - previous
            previous = value
            with(scrollLogic) { scroll(delta, state) }
            // RotaryScrollLogic reverses the delta twice with its nested scroll dispatcher, so the
            // list scrolls in the direction of delta.
            if (
                (delta > 0f && !state.canScrollForward) || (delta < 0f && !state.canScrollBackward)
            ) {
                cancelAnimation()
            } else if (reaim) {
                val left = remainingDistanceToTarget()
                if (
                    targetUpdated ||
                        left == null ||
                        abs(left - (goal - value)) >
                            TransformingLazyColumnSnapSprings.RetargetDriftPx
                ) {
                    retarget = true
                    cancelAnimation()
                }
            }
        }
        return retarget || (reaim && targetUpdated)
    }
}

/**
 * A modifier which handles rotary events. It accepts [RotaryScrollableBehavior] as the input - a
 * class that handles the main scroll logic.
 */
internal fun Modifier.rotaryHandler(
    behavior: RotaryScrollableBehavior,
    overscrollEffect: OverscrollEffect?,
    reverseDirection: Boolean,
    inspectorInfo: InspectorInfo.() -> Unit = debugInspectorInfo {
        name = "rotaryHandler"
        properties["behavior"] = behavior
        properties["overscrollEffect"] = overscrollEffect
        properties["reverseDirection"] = reverseDirection
    },
): Modifier =
    this then RotaryHandlerElement(behavior, overscrollEffect, reverseDirection, inspectorInfo)

/**
 * Class responsible for Fling behaviour with rotary. It tracks rotary events and produces fling
 * when necessary.
 *
 * @param scrollableState The [ScrollableState] used to perform the fling.
 * @param flingBehavior The [FlingBehavior] used to control the fling animation.
 * @param flingTimeframe Represents a time interval (in milliseconds) used to determine whether a
 *   rotary input should trigger a fling. If no new events come during this interval, then the fling
 *   is triggered.
 * @param viewConfiguration The [ViewConfiguration] used to obtain fling velocity thresholds.
 * @param inputDeviceId The ID of the input device generating the rotary events.
 * @param initialTimestamp The initial timestamp of the fling tracking session.
 */
internal class RotaryFlingHandler(
    private val scrollableState: ScrollableState,
    private val flingBehavior: FlingBehavior,
    private val flingTimeframe: Long,
    viewConfiguration: ViewConfiguration,
    inputDeviceId: Int,
    initialTimestamp: Long,
) {
    private var flingJob: Job = CompletableDeferred<Unit>()

    // A time range during which the fling is valid.
    // For simplicity it's twice as long as [flingTimeframe]
    private val timeRangeToFling = flingTimeframe * 2

    //  A default fling factor for making fling slower
    private val flingScaleFactor = 0.7f

    private var previousVelocity = 0f

    private val rotaryVelocityTracker = RotaryVelocityTracker()

    private val minFlingSpeed: Float
    private val maxFlingSpeed: Float
    private var latestEventTimestamp: Long = 0

    private var flingVelocity: Float = 0f
    private var flingTimestamp: Long = 0

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            minFlingSpeed =
                viewConfiguration
                    .getScaledMinimumFlingVelocity(inputDeviceId, AxisScroll, RotaryInputSource)
                    .toFloat()
            maxFlingSpeed =
                viewConfiguration
                    .getScaledMaximumFlingVelocity(inputDeviceId, AxisScroll, RotaryInputSource)
                    .toFloat()
        } else {
            minFlingSpeed = viewConfiguration.scaledMinimumFlingVelocity.toFloat()
            maxFlingSpeed = viewConfiguration.scaledMaximumFlingVelocity.toFloat()
        }

        startFlingTracking(initialTimestamp)
    }

    fun cancelFlingIfActive() {
        if (flingJob.isActive) flingJob.cancel()
    }

    /** Observing new event within a fling tracking session with new timestamp and delta */
    fun observeEvent(timestamp: Long, delta: Float) {
        rotaryVelocityTracker.move(timestamp, delta)
        latestEventTimestamp = timestamp
    }

    fun performFlingIfRequired(
        coroutineScope: CoroutineScope,
        beforeFling: () -> Unit,
        scrollLogic: RotaryScrollLogic,
        edgeReached: (velocity: Float) -> Unit,
    ) {
        cancelFlingIfActive()

        flingJob = coroutineScope.launch { trackFling(beforeFling, scrollLogic, edgeReached) }
    }

    /** Starts a new fling tracking session with specified timestamp */
    private fun startFlingTracking(timestamp: Long) {
        rotaryVelocityTracker.start(timestamp)
        latestEventTimestamp = timestamp
        previousVelocity = 0f
    }

    /**
     * Performing fling if necessary and calling [beforeFling] lambda before it is triggered.
     * [edgeReached] is called when the scroll reaches the end of the list and can't scroll further
     */
    private suspend fun trackFling(
        beforeFling: () -> Unit,
        scrollLogic: RotaryScrollLogic,
        edgeReached: (velocity: Float) -> Unit,
    ) {
        val currentVelocity = rotaryVelocityTracker.velocity
        debugLog { "currentVelocity: $currentVelocity" }

        if (abs(currentVelocity) >= abs(previousVelocity)) {
            flingTimestamp = latestEventTimestamp
            flingVelocity = currentVelocity * flingScaleFactor
        }
        previousVelocity = currentVelocity

        // Waiting for a fixed amount of time before checking the fling
        delay(flingTimeframe)

        // For making a fling 2 criteria should be met:
        // 1) no more than
        // `timeRangeToFling` ms should pass between last fling detection
        // and the time of last motion event
        // 2) flingVelocity should exceed the minFlingSpeed
        debugLog {
            "Check fling:  flingVelocity: $flingVelocity " +
                "minFlingSpeed: $minFlingSpeed, maxFlingSpeed: $maxFlingSpeed"
        }
        if (
            latestEventTimestamp - flingTimestamp < timeRangeToFling &&
                abs(flingVelocity) > minFlingSpeed
        ) {
            scrollableState.scroll(MutatePriority.Default) {
                // Call beforeFling because a fling will be performed
                beforeFling()
                val coercedVelocity = flingVelocity.coerceIn(-maxFlingSpeed, maxFlingSpeed)
                with(scrollLogic) {
                    val consumedVelocity = fling(coercedVelocity, flingBehavior, scrollableState)
                    debugLog {
                        "After fling: original velocity: ${coercedVelocity}, consumed velocity: $consumedVelocity"
                    }
                    val remainingVelocity = coercedVelocity - consumedVelocity
                    if (remainingVelocity != 0.0f) {
                        edgeReached(remainingVelocity)
                    }
                }
            }
        }
    }
}

/**
 * A scroll behavior for scrolling without snapping and with or without fling. A list is scrolled by
 * the number of pixels received from the rotary device.
 *
 * For a high-res input it has a filtering for events which are coming with an opposite sign (this
 * might happen to devices with rsb, especially at the end of the scroll ) - see
 * [Modifier.rotaryScrollable] for descriptions of low-res and high-res devices.
 *
 * This scroll behavior supports fling. It can be set with [RotaryFlingHandler].
 */
internal class FlingRotaryScrollableBehavior(
    private val isLowRes: Boolean,
    private val rotaryHaptics: RotaryHapticHandler,
    private val rotaryFlingHandlerFactory:
        (inputDeviceId: Int, initialTimestamp: Long) -> RotaryFlingHandler?,
    private val scrollHandlerFactory: () -> RotaryScrollHandler,
) : BaseRotaryScrollableBehavior() {
    private var rotaryScrollDistance = 0f

    private var rotaryFlingHandler: RotaryFlingHandler? = null
    private var scrollHandler: RotaryScrollHandler = scrollHandlerFactory()

    override suspend fun CoroutineScope.performScroll(
        timestampMillis: Long,
        delta: Float,
        inputDeviceId: Int,
        orientation: Orientation,
    ) {
        debugLog { "FlingRotaryScrollableBehavior: performScroll" }

        if (isNewScrollEvent(timestampMillis)) {
            debugLog { "New scroll event" }
            resetScrolling()
            resetFlingTracking(timestampMillis, inputDeviceId)
        } else {
            // Due to the physics of high-res Rotary side button, some events might come
            // with an opposite axis value - either at the start or at the end of the motion.
            // We don't want to use these values for fling calculations.
            if (isLowRes || !isOppositeValueAfterScroll(delta)) {
                rotaryFlingHandler?.observeEvent(timestampMillis, delta)
            } else {
                debugLog { "Opposite value after scroll :$delta" }
            }
        }

        rotaryScrollDistance += delta
        debugLog { "Rotary scroll distance: $rotaryScrollDistance" }

        rotaryHaptics.handleScrollHaptic(timestampMillis, delta, inputDeviceId, AxisScroll)

        previousScrollEventTime = timestampMillis
        scrollHandler.scrollToTarget(this, rotaryScrollDistance, scrollLogic)

        rotaryFlingHandler?.performFlingIfRequired(
            this,
            beforeFling = {
                debugLog { "Calling beforeFling section" }
                resetScrolling()
            },
            scrollLogic = scrollLogic,
            edgeReached = { velocity ->
                debugLog { "Edge reached, velocity: $velocity" }
                rotaryHaptics.handleLimitHaptic(velocity > 0f, inputDeviceId, AxisScroll)
            },
        )
    }

    private fun resetScrolling() {
        scrollHandler.cancelScrollIfActive()
        scrollHandler = scrollHandlerFactory()
        rotaryScrollDistance = 0f
    }

    private fun resetFlingTracking(timestamp: Long, inputDeviceId: Int) {
        rotaryFlingHandler?.cancelFlingIfActive()
        rotaryFlingHandler = rotaryFlingHandlerFactory(inputDeviceId, timestamp)
    }

    private fun isOppositeValueAfterScroll(delta: Float): Boolean =
        rotaryScrollDistance * delta < 0f && (abs(delta) < abs(rotaryScrollDistance))
}

/**
 * A scroll behavior for RSB(high-res) input with snapping and without fling (see
 * [Modifier.rotaryScrollable] for descriptions of low-res and high-res devices ).
 *
 * Threshold for snapping is set dynamically in ThresholdBehavior, which depends on the scroll speed
 * and the average size of the items.
 *
 * This scroll handler doesn't support fling.
 *
 * @param followRotaryInput Whether the scroll before a snap follows the input linearly and at once,
 *   and a turn against a running snap, or while settling back, cancels it.
 */
internal class HighResSnapRotaryScrollableBehavior(
    private val rotaryHaptics: RotaryHapticHandler,
    private val scrollDistanceDivider: Float,
    private val thresholdHandlerFactory: () -> ThresholdHandler,
    private val snapHandlerFactory: () -> RotarySnapTargetHandler,
    private val scrollHandlerFactory: () -> RotaryScrollHandler,
    private val followRotaryInput: Boolean = false,
    private val reverseSnapCancelThresholdPx: Float = DefaultReverseSnapCancelThresholdPx,
) : BaseRotaryScrollableBehavior() {
    private val snapDelay = 100L

    // This parameter limits number of snaps which can happen during single event.
    private val maxSnapsPerEvent = 2

    private var snapJob: Job = CompletableDeferred<Unit>()

    /** Direction of the running snap: 1 or -1 when it advances, 0 when it settles back. */
    private var snapDirection = 0

    private var accumulatedSnapDelta = 0f
    private var rotaryScrollDistance = 0f

    /** Opposite-sign delta accumulated during an active snap to filter small crown rebound. */
    private var reverseSnapDelta = 0f

    private var snapHandler = snapHandlerFactory()
    private var scrollHandler = scrollHandlerFactory()
    private var thresholdHandler = thresholdHandlerFactory()

    private val scrollProximityEasing: Easing = CubicBezierEasing(0.0f, 0.0f, 0.5f, 1.0f)

    override suspend fun CoroutineScope.performScroll(
        timestampMillis: Long,
        delta: Float,
        inputDeviceId: Int,
        orientation: Orientation,
    ) {
        debugLog { "HighResSnapRotaryScrollableBehavior: performScroll" }

        if (isNewScrollEvent(timestampMillis)) {
            debugLog { "New scroll event" }
            resetScrolling()
            resetSnapping()
            resetThresholdTracking(timestampMillis)
        }

        var effectiveDelta = delta
        if (followRotaryInput && delta != 0f && snapJob.isActive) {
            if (snapDirection == 0) {
                debugLog { "Turn while settling back, cancelling it" }
                cancelActiveSnap(timestampMillis)
            } else if (delta.sign.toInt() != snapDirection) {
                reverseSnapDelta += delta
                if (abs(reverseSnapDelta) <= reverseSnapCancelThresholdPx) {
                    debugLog { "Ignoring small reverse delta during snap: $delta" }
                    previousScrollEventTime = timestampMillis
                    return
                }
                debugLog { "Turn against the snap, cancelling it" }
                effectiveDelta = reverseSnapDelta
                cancelActiveSnap(timestampMillis)
            } else {
                reverseSnapDelta = 0f
            }
        } else {
            reverseSnapDelta = 0f
        }

        if (!isOppositeValueAfterScroll(effectiveDelta)) {
            thresholdHandler.updateTracking(timestampMillis, effectiveDelta)
        } else {
            debugLog { "Opposite value after scroll :$effectiveDelta" }
        }

        val snapThreshold = thresholdHandler.calculateSnapThreshold()
        debugLog { "snapThreshold: $snapThreshold" }
        // Nothing to snap to, for example an empty list.
        if (snapThreshold <= 0f) return

        if (!snapJob.isActive) {
            val proximityFactor =
                if (followRotaryInput) 1f else calculateProximityFactor(snapThreshold)
            rotaryScrollDistance += effectiveDelta * proximityFactor
        }
        debugLog { "Rotary scroll distance: $rotaryScrollDistance" }

        accumulatedSnapDelta += effectiveDelta
        debugLog { "Accumulated snap delta: $accumulatedSnapDelta" }

        previousScrollEventTime = timestampMillis

        if (abs(accumulatedSnapDelta) > snapThreshold) {
            resetScrolling()

            // We limit a number of handled snap items per event to [maxSnapsPerEvent],
            // as otherwise the snap might happen too quickly
            val snapDistanceInItems =
                (accumulatedSnapDelta / snapThreshold)
                    .toInt()
                    .coerceIn(-maxSnapsPerEvent..maxSnapsPerEvent)
            accumulatedSnapDelta -= snapThreshold * snapDistanceInItems
            //
            val sequentialSnap = snapJob.isActive

            debugLog {
                "Snap threshold reached: snapDistanceInItems:$snapDistanceInItems, " +
                    "sequentialSnap: $sequentialSnap, " +
                    "Accumulated snap delta: $accumulatedSnapDelta"
            }
            if (edgeNotReached(snapDistanceInItems)) {
                rotaryHaptics.handleSnapHaptic(
                    timestampMillis,
                    effectiveDelta,
                    inputDeviceId,
                    AxisScroll,
                )
            }

            snapHandler.updateSnapTarget(snapDistanceInItems, sequentialSnap)
            if (!snapJob.isActive) {
                snapDirection = snapDistanceInItems.sign
                snapJob.cancel()
                snapJob =
                    with(this) {
                        async {
                            debugLog { "Snap started" }
                            try {
                                snapHandler.snapToTargetItem(scrollLogic)
                            } finally {
                                debugLog { "Snap called finally" }
                            }
                        }
                    }
            }
            rotaryScrollDistance = 0f
        } else {
            if (!snapJob.isActive) {
                val distanceWithDivider = rotaryScrollDistance / scrollDistanceDivider
                debugLog { "Scrolling for $distanceWithDivider px" }

                if (followRotaryInput) {
                    scrollHandler.scrollToTargetDirectly(this, distanceWithDivider, scrollLogic)
                } else {
                    scrollHandler.scrollToTarget(this, distanceWithDivider, scrollLogic)
                }
                delay(snapDelay)

                resetScrolling()
                accumulatedSnapDelta = 0f
                snapHandler.updateSnapTarget(0, false)

                snapJob.cancel()
                snapDirection = 0
                snapJob = with(this) { async { snapHandler.snapToClosestItem(scrollLogic) } }
            }
        }
    }

    /**
     * Cancels a running snap and resets velocity tracking so the opposing turn starts from where
     * the list currently is without inheriting the cancelled turn's speed.
     */
    private fun cancelActiveSnap(timestampMillis: Long) {
        snapJob.cancel()
        snapDirection = 0
        resetScrolling()
        accumulatedSnapDelta = 0f
        reverseSnapDelta = 0f
        resetThresholdTracking(timestampMillis)
        snapHandler.updateSnapTarget(0, false)
    }

    /**
     * Calculates a value based on the rotaryScrollDistance and size of snapThreshold. The closer
     * rotaryScrollDistance is to snapThreshold, the lower the value.
     */
    private fun calculateProximityFactor(snapThreshold: Float): Float =
        1 - scrollProximityEasing.transform(rotaryScrollDistance.absoluteValue / snapThreshold)

    private fun edgeNotReached(snapDistanceInItems: Int): Boolean =
        (!snapHandler.topEdgeReached() && snapDistanceInItems < 0) ||
            (!snapHandler.bottomEdgeReached() && snapDistanceInItems > 0)

    private fun resetScrolling() {
        scrollHandler.cancelScrollIfActive()
        scrollHandler = scrollHandlerFactory()
        rotaryScrollDistance = 0f
    }

    private fun resetSnapping() {
        snapJob.cancel()
        snapDirection = 0
        snapHandler = snapHandlerFactory()
        accumulatedSnapDelta = 0f
        reverseSnapDelta = 0f
    }

    private fun resetThresholdTracking(time: Long) {
        thresholdHandler = thresholdHandlerFactory()
        thresholdHandler.startThresholdTracking(time)
    }

    private fun isOppositeValueAfterScroll(delta: Float): Boolean =
        rotaryScrollDistance * delta < 0f && (abs(delta) < abs(rotaryScrollDistance))
}

/**
 * A scroll behavior for Bezel(low-res) input with snapping and without fling (see
 * [Modifier.rotaryScrollable] for descriptions of low-res and high-res devices ).
 *
 * This scroll behavior doesn't support fling.
 */
internal class LowResSnapRotaryScrollableBehavior(
    private val rotaryHaptics: RotaryHapticHandler,
    private val snapHandlerFactory: () -> RotarySnapTargetHandler,
) : BaseRotaryScrollableBehavior() {

    private var snapJob: Job = CompletableDeferred<Unit>()

    private var accumulatedSnapDelta = 0f

    private var snapHandler = snapHandlerFactory()

    override suspend fun CoroutineScope.performScroll(
        timestampMillis: Long,
        delta: Float,
        inputDeviceId: Int,
        orientation: Orientation,
    ) {
        debugLog { "LowResSnapRotaryScrollableBehavior: performScroll" }

        if (isNewScrollEvent(timestampMillis)) {
            debugLog { "New scroll event" }
            resetSnapping()
        }
        accumulatedSnapDelta += delta

        debugLog { "Accumulated snap delta: $accumulatedSnapDelta" }

        previousScrollEventTime = timestampMillis

        if (abs(accumulatedSnapDelta) > 1f) {

            val snapDistanceInItems = sign(accumulatedSnapDelta).toInt()
            rotaryHaptics.handleSnapHaptic(timestampMillis, delta, inputDeviceId, AxisScroll)
            val sequentialSnap = snapJob.isActive
            debugLog {
                "Snap threshold reached: snapDistanceInItems:$snapDistanceInItems, " +
                    "sequentialSnap: $sequentialSnap, " +
                    "Accumulated snap delta: $accumulatedSnapDelta"
            }

            snapHandler.updateSnapTarget(snapDistanceInItems, sequentialSnap)
            if (!snapJob.isActive) {
                snapJob.cancel()
                snapJob =
                    with(this) {
                        async {
                            debugLog { "Snap started" }
                            try {
                                snapHandler.snapToTargetItem(scrollLogic)
                            } finally {
                                debugLog { "Snap called finally" }
                            }
                        }
                    }
            }
            accumulatedSnapDelta = 0f
        }
    }

    private fun resetSnapping() {
        snapJob.cancel()
        snapHandler = snapHandlerFactory()
        accumulatedSnapDelta = 0f
    }
}

/**
 * This class is responsible for determining the dynamic 'snapping' threshold. The threshold
 * dictates how much rotary input is required to trigger a snapping action.
 *
 * The threshold is calculated dynamically based on the user's scroll input velocity. Faster
 * scrolling results in a lower threshold, making snapping easier to achieve. An exponential
 * smoothing is also applied to the velocity readings to reduce noise and provide more consistent
 * threshold calculations.
 */
internal class ThresholdHandler(
    // Factor to divide item size when calculating threshold.
    // Threshold is divided by a linear interpolation value between minThresholdDivider and
    // maxThresholdDivider, based on the scrolling speed.
    private val minThresholdDivider: Float,
    private val maxThresholdDivider: Float,
    // Min velocity for threshold calculation
    private val minVelocity: Float = 300f,
    // Max velocity for threshold calculation
    private val maxVelocity: Float = 3000f,
    // Smoothing factor for velocity readings
    private val smoothingConstant: Float = 0.4f,
    private val averageItemSize: () -> Float,
) {
    private val thresholdDividerEasing: Easing = CubicBezierEasing(0.5f, 0.0f, 0.5f, 1.0f)

    private val rotaryVelocityTracker = RotaryVelocityTracker()

    private var smoothedVelocity = 0f

    /**
     * Resets tracking state in preparation for a new scroll event. Initiates the velocity tracker
     * and resets smoothed velocity.
     */
    fun startThresholdTracking(time: Long) {
        rotaryVelocityTracker.start(time)
        smoothedVelocity = 0f
    }

    /** Updates the velocity tracker with the latest rotary input data. */
    fun updateTracking(timestamp: Long, delta: Float) {
        rotaryVelocityTracker.move(timestamp, delta)
        applySmoothing()
    }

    /**
     * Calculates the dynamic snapping threshold based on the current smoothed velocity.
     *
     * @return The threshold, in pixels, required to trigger a snapping action.
     */
    fun calculateSnapThreshold(): Float {
        // Calculate a divider fraction based on the smoothedVelocity within the defined range.
        val thresholdDividerFraction =
            thresholdDividerEasing.transform(
                inverseLerp(minVelocity, maxVelocity, smoothedVelocity)
            )
        // Calculate the final threshold size by dividing the average item size by a dynamically
        // adjusted threshold divider.
        return averageItemSize() /
            lerp(minThresholdDivider, maxThresholdDivider, thresholdDividerFraction)
    }

    /**
     * Applies exponential smoothing to the tracked velocity to reduce noise and provide more
     * consistent threshold calculations.
     */
    private fun applySmoothing() {
        if (rotaryVelocityTracker.velocity != 0.0f) {
            // smooth the velocity
            smoothedVelocity =
                exponentialSmoothing(
                    currentVelocity = rotaryVelocityTracker.velocity.absoluteValue,
                    prevVelocity = smoothedVelocity,
                    smoothingConstant = smoothingConstant,
                )
        }
        debugLog { "rotaryVelocityTracker velocity: ${rotaryVelocityTracker.velocity}" }
        debugLog { "SmoothedVelocity: $smoothedVelocity" }
    }

    private fun exponentialSmoothing(
        currentVelocity: Float,
        prevVelocity: Float,
        smoothingConstant: Float,
    ): Float = smoothingConstant * currentVelocity + (1 - smoothingConstant) * prevVelocity
}

private class RotaryHandlerElement(
    private val behavior: RotaryScrollableBehavior,
    private val overscrollEffect: OverscrollEffect?,
    private val reverseDirection: Boolean,
    private val inspectorInfo: InspectorInfo.() -> Unit,
) : ModifierNodeElement<RotaryInputNode>() {
    override fun create(): RotaryInputNode =
        RotaryInputNode(behavior, overscrollEffect, reverseDirection)

    override fun update(node: RotaryInputNode) {
        debugLog { "Update launched!" }
        node.update(behavior, overscrollEffect, reverseDirection)
    }

    override fun InspectorInfo.inspectableProperties() {
        inspectorInfo()
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || this::class != other::class) return false

        other as RotaryHandlerElement

        if (behavior != other.behavior) return false
        if (overscrollEffect != other.overscrollEffect) return false
        if (reverseDirection != other.reverseDirection) return false

        return true
    }

    override fun hashCode(): Int {
        var result = behavior.hashCode()
        result = 31 * result + overscrollEffect.hashCode()
        result = 31 * result + reverseDirection.hashCode()
        return result
    }
}

private class RotaryInputNode(
    private var behavior: RotaryScrollableBehavior,
    private var overscrollEffect: OverscrollEffect?,
    private var reverseDirection: Boolean,
) : RotaryInputModifierNode, DelegatingNode() {

    val channel = Channel<RotaryScrollEvent>(capacity = Channel.CONFLATED)
    val flow = channel.receiveAsFlow()
    val nestedScrollDispatcher = NestedScrollDispatcher()
    val nestedScrollConnection = object : NestedScrollConnection {}

    init {
        delegate(nestedScrollModifierNode(nestedScrollConnection, nestedScrollDispatcher))
    }

    override fun onAttach() {
        updateScrollLogic()
        coroutineScope.launch {
            flow.collectLatest { event ->
                val treatAsVerticalEvent = event.verticalScrollPixels != 0.0f
                val orientation: Orientation = if (treatAsVerticalEvent) Vertical else Horizontal
                val deltaInPixels =
                    if (treatAsVerticalEvent) event.verticalScrollPixels
                    else event.horizontalScrollPixels
                debugLog {
                    "Scroll event received: " +
                        "delta:$deltaInPixels, timestamp:${event.uptimeMillis}"
                }
                baseRotaryScrollableBehaviorScrollLogicOrNull()?.orientation = orientation
                with(behavior) {
                    performScroll(
                        timestampMillis = event.uptimeMillis,
                        // TODO(b/397650406): Implement a more efficient way to reverse the scroll
                        // direction
                        delta = deltaInPixels * if (reverseDirection) -1f else 1f,
                        inputDeviceId = event.inputDeviceId,
                        orientation = orientation,
                    )
                }
            }
        }
    }

    override fun onRotaryScrollEvent(event: RotaryScrollEvent): Boolean = false

    override fun onPreRotaryScrollEvent(event: RotaryScrollEvent): Boolean {
        debugLog { "onPreRotaryScrollEvent" }
        channel.trySend(event)
        return true
    }

    fun update(
        behavior: RotaryScrollableBehavior,
        overscrollEffect: OverscrollEffect?,
        reverseDirection: Boolean,
    ) {
        this.behavior = behavior
        this.overscrollEffect = overscrollEffect
        this.reverseDirection = reverseDirection
        updateScrollLogic()
    }

    private fun updateScrollLogic() {
        baseRotaryScrollableBehaviorScrollLogicOrNull()
            ?.update(overscrollEffect, nestedScrollDispatcher, reverseDirection)
    }

    private fun baseRotaryScrollableBehaviorScrollLogicOrNull(): RotaryScrollLogic? =
        (behavior as? BaseRotaryScrollableBehavior)?.scrollLogic
}

/**
 * Enum class representing the sensitivity of the rotary scroll.
 *
 * It defines two types of parameters that influence scroll behavior:
 * - min/max thresholdDivider : these parameters reduce the scroll threshold based on the speed of
 *   rotary input, making the UI more responsive to both slow, deliberate rotations and fast flicks
 *   of the rotary.
 * - resistanceFactor : Used to dampen the visual scroll effect. This allows the UI to scroll less
 *   than the actual input from the rotary device, providing a more controlled scrolling experience.
 */
internal class RotarySnapSensitivityValues
internal constructor(
    val minThresholdDivider: Float,
    val maxThresholdDivider: Float,
    val resistanceFactor: Float,
) {
    companion object {
        // Default sensitivity
        val Default = RotarySnapSensitivityValues(1f, 1.5f, 3f)

        // Used for full-screen pagers
        val High = RotarySnapSensitivityValues(5f, 7.5f, 5f)
    }
}

internal fun RotarySnapSensitivityValues(sensitivity: Float): RotarySnapSensitivityValues {
    // Calculate fraction of this sensitivity value, with reference to the two recommended values.
    val fraction =
        (sensitivity - RotaryScrollableDefaults.LowSnapSensitivity) /
            (RotaryScrollableDefaults.HighSnapSensitivity -
                RotaryScrollableDefaults.LowSnapSensitivity)
    val defaultValues = RotarySnapSensitivityValues.Default
    val highValues = RotarySnapSensitivityValues.High

    // Coerce the threshold divider values to at least 0.1f to avoid division by zero.
    return RotarySnapSensitivityValues(
        minThresholdDivider =
            lerp(defaultValues.minThresholdDivider, highValues.minThresholdDivider, fraction)
                .coerceAtLeast(0.1f),
        maxThresholdDivider =
            lerp(defaultValues.maxThresholdDivider, highValues.maxThresholdDivider, fraction)
                .coerceAtLeast(0.1f),
        resistanceFactor =
            lerp(defaultValues.resistanceFactor, highValues.resistanceFactor, fraction),
    )
}

private val ScrollableState.shouldDispatchOverscroll
    get() = canScrollForward || canScrollBackward

private val ScrollableState.atTheEdge
    get() = !canScrollForward || !canScrollBackward

private const val AxisScroll = MotionEvent.AXIS_SCROLL

private const val RotaryInputSource = InputDevice.SOURCE_ROTARY_ENCODER

private const val EdgeVisibilityThreshold = 0.3f
private const val SnapVisibilityThreshold = 0.1f

/**
 * Small reverse delta threshold required to cancel an active forward/backward rotary snap,
 * filtering single-event crown sensor rebound on release while keeping intentional reversals
 * responsive.
 */
private val ReverseSnapCancelThreshold = 2.dp
private const val DefaultReverseSnapCancelThresholdPx = 4f

/** Debug logging that can be enabled. */
private const val DEBUG = false

private inline fun debugLog(generateMsg: () -> String) {
    if (DEBUG) {
        println("RotaryScroll: ${generateMsg()}")
    }
}
