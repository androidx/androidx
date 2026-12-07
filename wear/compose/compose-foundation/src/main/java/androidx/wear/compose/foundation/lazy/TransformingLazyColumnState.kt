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

package androidx.wear.compose.foundation.lazy

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.layout.LazyLayoutPinnedItemList
import androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.annotation.FrequentlyChangingValue
import androidx.compose.runtime.annotation.RememberInComposition
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.OnGloballyPositionedModifier
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RemeasurementModifier
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.wear.compose.foundation.lazy.layout.LazyLayoutItemAnimator
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Creates a [TransformingLazyColumnState] that is remembered across compositions.
 *
 * @param initialAnchorItemIndex The index of the item to be used as the anchor. If a non-negative
 *   index is provided, the state will attempt to center this item in the viewport. If a negative
 *   index is provided then the list will be initialized with the first item (index 0) pinned to the
 *   start of the viewport, respecting any content padding. This is the default behavior.
 * @param initialAnchorItemScrollOffset The offset, in pixels, to be applied to the anchor item.
 *   Defaults to 0. This offset is ONLY used when a non-negative `initialAnchorItemIndex` is
 *   provided (i.e., when the item is being centered). It is ignored if `initialAnchorItemIndex` is
 *   less than 0. The offset is applied relative to the item's untransformed
 *   ([TransformingLazyColumnVisibleItemInfo.measuredHeight]) center when placing it in the center
 *   of the viewport; a positive value shifts the item towards the start of the list (scrolling the
 *   list forward), and a negative value shifts it towards the end. This correlates with
 *   [TransformingLazyColumnState.anchorItemScrollOffset].
 */
@Composable
public fun rememberTransformingLazyColumnState(
    initialAnchorItemIndex: Int = -1,
    initialAnchorItemScrollOffset: Int = 0,
): TransformingLazyColumnState =
    rememberSaveable(saver = TransformingLazyColumnState.Saver) {
        TransformingLazyColumnState(initialAnchorItemIndex, initialAnchorItemScrollOffset)
    }

/**
 * A state object that can be hoisted to control and observe scrolling in a
 * [TransformingLazyColumn].
 *
 * @param initialAnchorItemIndex The index of the item to be used as the anchor. If a non-negative
 *   index is provided, the state will attempt to center this item in the viewport. If a negative
 *   index is provided then the list will be initialized with the first item (index 0) pinned to the
 *   start of the viewport, respecting any content padding. This is the default behavior.
 * @param initialAnchorItemScrollOffset The offset, in pixels, to be applied to the anchor item.
 *   Defaults to 0. This offset is ONLY used when a non-negative `initialAnchorItemIndex` is
 *   provided (i.e., when the item is being centered). It is ignored if `initialAnchorItemIndex` is
 *   less than 0. The offset is applied relative to the item's untransformed
 *   ([TransformingLazyColumnVisibleItemInfo.measuredHeight]) center when placing it in the center
 *   of the viewport; a positive value shifts the item towards the start of the list (scrolling the
 *   list forward), and a negative value shifts it towards the end. This correlates with
 *   [TransformingLazyColumnState.anchorItemScrollOffset].
 */
@Stable
public class TransformingLazyColumnState
@RememberInComposition
constructor(initialAnchorItemIndex: Int = -1, initialAnchorItemScrollOffset: Int = 0) :
    ScrollableState {

    private val actualInitialAnchorItemIndex = max(0, initialAnchorItemIndex)

    private val actualInitialAnchorItemScrollOffset =
        // Determine if we should use the special "pin to start" behavior.
        // This is triggered whenever initialAnchorItemIndex is negative.
        if (initialAnchorItemIndex < 0) {
            // Default behavior: Pin the first item (index 0) to the start of the viewport.
            OffsetToTriggerInitialPin
        } else {
            // Explicit non-negative index provided: Use the centering logic.
            initialAnchorItemScrollOffset
        }

    override val isScrollInProgress: Boolean
        get() = scrollableState.isScrollInProgress

    @get:Suppress("GetterSetterNames")
    override val lastScrolledForward: Boolean
        get() = scrollableState.lastScrolledForward

    @get:Suppress("GetterSetterNames")
    override val lastScrolledBackward: Boolean
        get() = scrollableState.lastScrolledBackward

    override fun dispatchRawDelta(delta: Float): Float = scrollableState.dispatchRawDelta(delta)

    override suspend fun scroll(
        scrollPriority: MutatePriority,
        block: suspend ScrollScope.() -> Unit,
    ) {
        awaitLayoutModifier.waitForFirstLayout()
        scrollableState.scroll(scrollPriority, block)
    }

    internal val layoutInfoState =
        mutableStateOf(EmptyTransformingLazyColumnMeasureResult, neverEqualPolicy())

    internal val itemsCount: Int
        get() = layoutInfoState.value.totalItemsCount

    /**
     * The object of LazyColumnLayoutInfo calculated during the last layout pass. For example, you
     * can use it to calculate what items are currently visible. Note that this property is
     * observable and is updated after every scroll or remeasure. If you use it in the composable
     * function it will be recomposed on every change causing potential performance issues including
     * infinite recomposition loop. Therefore, avoid using it in the composition. If you want to run
     * some side effects like sending an analytics event or updating a state based on this value
     * consider using "snapshotFlow":
     */
    public val layoutInfo: TransformingLazyColumnLayoutInfo
        @FrequentlyChangingValue get() = layoutInfoState.value

    internal val density: Density
        get() = layoutInfoState.value.density

    internal var scrollToBeConsumed = 0f
        private set

    override var canScrollForward: Boolean by mutableStateOf(false)
        private set

    override var canScrollBackward: Boolean by mutableStateOf(false)
        private set

    /**
     * The index of the item that is used in scrolling. For the most cases that is the item closest
     * to the center of viewport from [TransformingLazyColumnLayoutInfo.visibleItems], however it
     * might change during scroll.
     *
     * Note that this property is observable and if you use it in the composable function it will be
     * recomposed on every change causing potential performance issues.
     *
     * If you need to use it in the composition then consider wrapping the calculation into a
     * derived state in order to only have recompositions when the derived value changes:
     *
     * @sample androidx.wear.compose.foundation.samples.TransformingLazyColumnScrollToItemSample
     */
    @get:FrequentlyChangingValue
    public var anchorItemIndex: Int by mutableIntStateOf(actualInitialAnchorItemIndex)
        private set

    /**
     * The scroll offset, in pixels, of the anchor item's untransformed
     * ([TransformingLazyColumnVisibleItemInfo.measuredHeight]) center relative to the viewport
     * center. Scrolling forward is positive - i.e., the amount that the item is offset backwards.
     * When height transformation changes the item's height
     * ([TransformingLazyColumnVisibleItemInfo.transformedHeight] differs from
     * [TransformingLazyColumnVisibleItemInfo.measuredHeight]), the item's visual center may differ
     * from its untransformed center.
     *
     * Note that this property is observable and if you use it in the composable function it will be
     * recomposed on every scroll causing potential performance issues.
     *
     * @see anchorItemIndex for samples with the recommended usage patterns.
     */
    @get:FrequentlyChangingValue
    public var anchorItemScrollOffset: Int by mutableIntStateOf(actualInitialAnchorItemScrollOffset)
        private set

    /**
     * The key of the item that is currently considered the anchor for scrolling purposes.
     *
     * This property is closely related to [anchorItemIndex], which provides the numerical index of
     * the anchor item. `anchorItemKey` provides a more stable way to identify the anchor item
     * across data changes, assuming unique keys are provided for the items in the
     * [TransformingLazyColumn].
     */
    internal var anchorItemKey: Any = EmptyAnchorKey
        private set

    internal var nearestRange: IntRange by
        mutableStateOf(
            calculateNearestItemsRange(actualInitialAnchorItemIndex),
            structuralEqualityPolicy(),
        )
        private set

    internal var lastMeasuredAnchorItemHeight: Int = Int.MIN_VALUE
        private set

    /** Only used for testing to disable prefetching when needed to test the main logic. */
    /*@VisibleForTesting*/
    internal var prefetchingEnabled: Boolean = true

    internal var remeasurement: Remeasurement? = null
        private set

    /** The modifier which provides [remeasurement]. */
    internal val remeasurementModifier =
        object : RemeasurementModifier {
            override fun onRemeasurementAvailable(remeasurement: Remeasurement) {
                this@TransformingLazyColumnState.remeasurement = remeasurement
            }
        }

    internal val prefetchStrategy: TransformingLazyColumnPrefetchStrategy =
        TransformingLazyColumnPrefetchStrategy()
    internal val prefetchState = LazyLayoutPrefetchState()
    internal val pinnedItems = LazyLayoutPinnedItemList()

    private val prefetchScope: TransformingLazyColumnPrefetchScope =
        object : TransformingLazyColumnPrefetchScope {
            override fun schedulePrefetch(index: Int): LazyLayoutPrefetchState.PrefetchHandle {
                // Without read observation since this can be triggered from scroll - this will then
                // cause us to recompose when the measure result changes. We don't care since the
                // prefetch is best effort.
                val constraints = Snapshot.withoutReadObservation {
                    layoutInfoState.value.childConstraints
                }
                return prefetchState.schedulePrecompositionAndPremeasure(index, constraints)
            }
        }

    private fun notifyPrefetchOnScroll(
        delta: Float,
        measureResult: TransformingLazyColumnMeasureResult,
    ) {
        if (prefetchingEnabled) {
            with(prefetchStrategy) { prefetchScope.onScroll(delta, measureResult) }
        }
    }

    /**
     * Provides a modifier which allows to delay some interactions (e.g. scroll) until layout is
     * ready.
     */
    internal val awaitLayoutModifier = AwaitFirstLayoutModifier()

    internal val animator = LazyLayoutItemAnimator<TransformingLazyColumnMeasuredItem>()

    internal fun applyMeasureResult(measureResult: TransformingLazyColumnMeasureResult) {
        scrollToBeConsumed -= measureResult.consumedScroll
        anchorItemKey = measureResult.anchorItemKey
        anchorItemIndex = measureResult.anchorItemIndex
        anchorItemScrollOffset = measureResult.anchorItemScrollOffset
        lastMeasuredAnchorItemHeight = measureResult.lastMeasuredItemHeight
        layoutInfoState.value = measureResult
        canScrollBackward = measureResult.canScrollBackward
        canScrollForward = measureResult.canScrollForward
        nearestRange = calculateNearestItemsRange(measureResult.anchorItemIndex)
        if (prefetchingEnabled) {
            with(prefetchStrategy) { prefetchScope.onVisibleItemsUpdated(measureResult) }
        }
    }

    internal companion object {
        /**
         * We use the idea of sliding window as an optimization, so user can scroll up to this
         * number of items until we have to regenerate the key to index map.
         */
        private const val NearestItemsSlidingWindowSize = 20

        /**
         * The minimum amount of items near the current first visible item we want to have mapping
         * for.
         */
        private const val NearestItemsExtraItemCount = 30

        private fun calculateNearestItemsRange(anchorItemIndex: Int): IntRange {
            val slidingWindowStart =
                NearestItemsSlidingWindowSize * (anchorItemIndex / NearestItemsSlidingWindowSize)

            val start = maxOf(slidingWindowStart - NearestItemsExtraItemCount, 0)
            val end =
                slidingWindowStart + NearestItemsSlidingWindowSize + NearestItemsExtraItemCount
            return start until end
        }

        /**
         * A very large scroll offset used to intentionally trigger the overscroll correction logic
         * on the first composition. This is a trick to ensure that when the state is created with
         * default arguments, the list is correctly pinned to the start of the viewport (top or
         * bottom, depending on `reverseLayout`).
         */
        internal const val OffsetToTriggerInitialPin = -1_000_000

        /** The default [Saver] implementation for [TransformingLazyColumnState]. */
        internal val Saver =
            listSaver<TransformingLazyColumnState, Int>(
                save = { listOf(it.anchorItemIndex, it.anchorItemScrollOffset) },
                restore = {
                    TransformingLazyColumnState(
                        initialAnchorItemIndex = it[0],
                        initialAnchorItemScrollOffset = it[1],
                    )
                },
            )
    }

    private val scrollableState = ScrollableState { -onScroll(-it) }

    /**
     * Scrolls the item specified by [index] to the center of the screen.
     *
     * The scroll position [anchorItemIndex] and [anchorItemScrollOffset] will be updated to take
     * into account the new layout. There is no guarantee that [index] will become the new
     * [anchorItemIndex] since requested [scrollOffset] may position item with another index closer
     * to the anchor point.
     *
     * @sample androidx.wear.compose.foundation.samples.TransformingLazyColumnScrollToItemSample
     *
     * This operation happens instantly without animation.
     *
     * @param index The index of the item to scroll to. Must be non-negative.
     * @param scrollOffset The offset, in pixels, between the viewport center and the item's
     *   untransformed ([TransformingLazyColumnVisibleItemInfo.measuredHeight]) center. A positive
     *   offset shifts the item towards the start of the list (e.g., up when `reverseLayout` is
     *   `false`).
     */
    public suspend fun scrollToItem(
        @androidx.annotation.IntRange(from = 0) index: Int,
        scrollOffset: Int = 0,
    ) {
        scroll { snapToItemIndexInternal(index, scrollOffset) }
    }

    /**
     * Requests the item at [index] to be at the center of the viewport during the next remeasure,
     * offset by [scrollOffset].
     *
     * The scroll position [anchorItemIndex] and [anchorItemScrollOffset] will be updated to take
     * into account the new layout. There is no guarantee that [index] will become the new
     * [anchorItemIndex] since requested [scrollOffset] may position item with another index closer
     * to the anchor point.
     *
     * The scroll position will be updated to the requested position rather than maintain the index
     * based on the center item key (when a data set change will also be applied during the next
     * remeasure), but *only* for the next remeasure.
     *
     * Any scroll in progress will be cancelled.
     *
     * @param index the index to which to scroll. Must be non-negative.
     * @param scrollOffset The offset, in pixels, between the viewport center and the item's
     *   untransformed ([TransformingLazyColumnVisibleItemInfo.measuredHeight]) center. A positive
     *   offset shifts the item towards the start of the list (e.g., up when `reverseLayout` is
     *   `false`).
     */
    public fun requestScrollToItem(
        @androidx.annotation.IntRange(from = 0) index: Int,
        scrollOffset: Int = 0,
    ) {
        // Cancel any scroll in progress.
        if (isScrollInProgress) {
            layoutInfoState.value.coroutineScope.launch { scroll {} }
        }

        snapToItemIndexInternal(index, scrollOffset, forceRemeasure = false)
    }

    /**
     * Animate (smooth scroll) to the given item.
     *
     * The scroll position [anchorItemIndex] and [anchorItemScrollOffset] will be updated to take
     * into account the new layout. There is no guarantee that [index] will become the new
     * [anchorItemIndex] since requested [scrollOffset] may position item with another index closer
     * to the anchor point.
     *
     * @sample androidx.wear.compose.foundation.samples.TransformingLazyColumnScrollToItemSample
     * @param index the index to which to scroll. Must be non-negative.
     * @param scrollOffset The offset, in pixels, between the viewport center and the item's
     *   untransformed ([TransformingLazyColumnVisibleItemInfo.measuredHeight]) center. A positive
     *   offset shifts the item towards the start of the list (e.g., up when `reverseLayout` is
     *   `false`).
     */
    public suspend fun animateScrollToItem(
        @androidx.annotation.IntRange(from = 0) index: Int,
        scrollOffset: Int = 0,
    ) {
        scroll {
            TransformingLazyColumnScrollScope(this@TransformingLazyColumnState, this)
                .animateScrollToItem(index, scrollOffset, density, this)
        }
    }

    internal fun snapToItemIndexInternal(
        index: Int,
        scrollOffset: Int,
        forceRemeasure: Boolean = true,
    ) {
        anchorItemIndex = index
        anchorItemKey = EmptyAnchorKey // reset anchorItemKey as anchorItemIndex changed
        anchorItemScrollOffset = scrollOffset
        lastMeasuredAnchorItemHeight = Int.MIN_VALUE
        // The snap replaces the scroll position: drop any pending sub-pixel scroll, which would
        // otherwise round to a pixel on the next measure pass (or never be consumed when the list
        // is at a scroll bound).
        scrollToBeConsumed = 0f
        if (forceRemeasure) {
            remeasurement?.forceRemeasure()
        }
        nearestRange = calculateNearestItemsRange(anchorItemIndex)
    }

    /**
     * Discards a pending sub-pixel [scrollToBeConsumed] residual (`abs <= 0.5f`) once a snap
     * gesture has settled on its target whole pixel, preventing a `+0.5f` residual from rounding to
     * `+1px` on the post-scroll measure pass (including at `!canScrollForward`, where [onScroll]
     * cannot cancel a positive residual).
     */
    internal fun clearSubpixelScrollResidual() {
        if (abs(scrollToBeConsumed) <= 0.5f) {
            scrollToBeConsumed = 0f
        }
    }

    internal fun onScroll(distance: Float): Float {
        if (distance < 0 && !canScrollForward || distance > 0 && !canScrollBackward) {
            return 0f
        }

        scrollToBeConsumed += distance
        if (abs(scrollToBeConsumed) > 0.5f) {
            val preScrollToBeConsumed = scrollToBeConsumed
            remeasurement?.forceRemeasure()

            notifyPrefetchOnScroll(
                preScrollToBeConsumed - scrollToBeConsumed,
                layoutInfoState.value,
            )
        }

        // here scrollToBeConsumed is already consumed during the forceRemeasure invocation
        if (abs(scrollToBeConsumed) <= 0.5f) {
            // We consumed all of it - we'll hold onto the fractional scroll for later, so report
            // that we consumed the whole thing
            return distance
        } else {

            val scrollConsumed = distance - scrollToBeConsumed

            // We did not consume all of it - return the rest to be consumed elsewhere (e.g.,
            // nested scrolling)
            scrollToBeConsumed = 0f // We're not consuming the rest, give it back
            return scrollConsumed
        }
    }
}

private val EmptyTransformingLazyColumnMeasureResult =
    TransformingLazyColumnMeasureResult(
        anchorItemKey = EmptyAnchorKey,
        anchorItemIndex = 0,
        anchorItemScrollOffset = 0,
        visibleItems = emptyList(),
        positionedItems = emptyList(),
        totalItemsCount = 0,
        lastMeasuredItemHeight = Int.MIN_VALUE,
        canScrollForward = false,
        canScrollBackward = false,
        coroutineScope = CoroutineScope(EmptyCoroutineContext),
        density = Density(1f),
        itemSpacing = 0,
        beforeContentPadding = 0,
        afterContentPadding = 0,
        childConstraints = Constraints(),
        reverseLayout = false,
        consumedScroll = 0f,
        measureResult =
            object : MeasureResult {
                override val width: Int = 0
                override val height: Int = 0

                @Suppress("PrimitiveInCollection")
                override val alignmentLines: Map<AlignmentLine, Int> = emptyMap()

                override fun placeChildren() {}
            },
    )

/** A modifier that allows to delay some interactions (e.g. scroll) until layout is ready. */
internal class AwaitFirstLayoutModifier : OnGloballyPositionedModifier {
    private val firstLayoutDeferred = CompletableDeferred<Unit>()

    suspend fun waitForFirstLayout() {
        firstLayoutDeferred.await()
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        firstLayoutDeferred.complete(Unit)
    }
}
