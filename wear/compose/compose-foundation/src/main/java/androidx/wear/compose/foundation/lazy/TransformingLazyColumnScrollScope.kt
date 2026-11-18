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

import androidx.compose.animation.core.AnimationConstants
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.copy
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastSumBy
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sqrt

// TODO: b/373832623 - Migrate to `LazyLayoutScrollScope` when `animateScrollToItem` is available.
internal class TransformingLazyColumnScrollScope(
    private val state: TransformingLazyColumnState,
    scrollScope: ScrollScope,
) : ScrollScope by scrollScope {
    val firstVisibleItemIndex: Int
        get() = state.layoutInfo.visibleItems.firstOrNull()?.index ?: 0

    val firstVisibleItemScrollOffset: Int
        get() = state.layoutInfo.visibleItems.firstOrNull()?.offset ?: 0

    val lastVisibleItemIndex: Int
        get() = state.layoutInfo.visibleItems.lastOrNull()?.index ?: 0

    val anchorItemIndex: Int
        get() = state.layoutInfoState.value.anchorItemIndex

    val anchorItemScrollOffset: Int
        get() = state.layoutInfoState.value.anchorItemScrollOffset

    val itemCount: Int
        get() = state.layoutInfo.totalItemsCount

    // Opposite sign to ScrollScope.scrollBy (via ScrollableState { -onScroll(-it) }), so pending
    // forward scroll is negative.
    val scrollToBeConsumed: Float
        get() = state.scrollToBeConsumed

    fun snapToItem(index: Int, offset: Int = 0) {
        state.snapToItemIndexInternal(index, offset)
    }

    fun approximateDistanceTo(targetIndex: Int, targetOffset: Int = 0): Int {
        val layoutInfo = state.layoutInfoState.value
        val visibleItems = layoutInfo.visibleItems
        if (visibleItems.isEmpty()) return 0

        val anchorIndex = layoutInfo.anchorItemIndex
        if (targetIndex == anchorIndex) return -layoutInfo.anchorItemScrollOffset + targetOffset

        val averageHeight = layoutInfo.visibleItemsAverageHeight
        fun heightOf(index: Int) =
            visibleItems.fastFirstOrNull { it.index == index }?.measuredHeight ?: averageHeight

        val start = minOf(anchorIndex, targetIndex)
        val end = maxOf(anchorIndex, targetIndex)
        var betweenHeight = 0
        var visibleBetween = 0
        visibleItems.fastForEach {
            if (it.index > start && it.index < end) {
                betweenHeight += it.measuredHeight
                visibleBetween++
            }
        }
        betweenHeight += (end - start - 1 - visibleBetween) * averageHeight

        val centerToCenter =
            heightOf(anchorIndex) / 2 +
                betweenHeight +
                heightOf(targetIndex) / 2 +
                (end - start) * layoutInfo.itemSpacing
        val direction = if (targetIndex > anchorIndex) 1 else -1
        return direction * centerToCenter - layoutInfo.anchorItemScrollOffset + targetOffset
    }

    /**
     * Returns the scroll distance needed to position the untransformed (measured) center of the
     * visible item at [targetIndex] at [targetOffset] relative to the viewport center, accounting
     * for any pending sub-pixel scroll, or `null` if the item is not currently visible. Positive
     * [targetOffset] shifts the item upward above the viewport center to `viewportCenter -
     * targetOffset`, matching [TransformingLazyColumnState.animateScrollToItem].
     */
    fun visibleRemainingDistanceTo(targetIndex: Int, targetOffset: Int = 0): Float? {
        val layoutInfo = state.layoutInfoState.value
        val visibleItem = layoutInfo.visibleItems.findVisibleItem(targetIndex) ?: return null
        val viewportCenter = layoutInfo.viewportSize.height / 2
        val itemCenter = visibleItem.offset + visibleItem.measuredHeight / 2
        return (itemCenter - viewportCenter).toFloat() + targetOffset + scrollToBeConsumed
    }

    internal fun TransformingLazyColumnScrollScope.isItemVisible(index: Int): Boolean {
        return index in firstVisibleItemIndex..lastVisibleItemIndex
    }
}

internal val TransformingLazyColumnMeasureResult.visibleItemsAverageHeight: Int
    get() = visibleItems.fastSumBy { it.measuredHeight } / visibleItems.size

private class ItemFoundInScroll(val previousAnimation: AnimationState<Float, AnimationVector1D>) :
    CancellationException()

private val TargetDistance = 500.dp
private val BoundDistance = 300.dp
private val MinimumDistance = 10.dp
private const val NumberOfItemsToTeleport = 20

// Critically damped (DampingRatioNoBouncy) so that clamping initial velocity between 0 and
// SeekSpringNaturalFrequency * distance guarantees no overshoot.
private val SeekSpringSpec =
    spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
private val SeekSpringNaturalFrequency = sqrt(SeekSpringSpec.stiffness)

private const val DEBUG = false

private inline fun debugLog(generateMsg: () -> String) {
    if (DEBUG) {
        println("LazyScrolling: ${generateMsg()}")
    }
}

internal suspend fun TransformingLazyColumnScrollScope.animateScrollToItem(
    index: Int,
    scrollOffset: Int,
    density: Density,
    scrollScope: ScrollScope,
) {
    with(scrollScope) {
        try {
            val targetDistancePx = with(density) { TargetDistance.toPx() }
            val boundDistancePx = with(density) { BoundDistance.toPx() }
            val minDistancePx = with(density) { MinimumDistance.toPx() }
            var loop = true
            var anim = AnimationState(0f)
            if (isItemVisible(index)) {
                // It's already visible, just animate directly
                throw ItemFoundInScroll(anim)
            }
            val forward = index > anchorItemIndex
            fun isOvershot(): Boolean {
                // Did we scroll past the item?
                @Suppress("RedundantIf") // It's way easier to understand the logic this way
                return if (forward) {
                    if (anchorItemIndex > index) {
                        true
                    } else if (anchorItemIndex == index && anchorItemScrollOffset > scrollOffset) {
                        true
                    } else {
                        false
                    }
                } else { // backward
                    if (anchorItemIndex < index) {
                        true
                    } else if (anchorItemIndex == index && anchorItemScrollOffset < scrollOffset) {
                        true
                    } else {
                        false
                    }
                }
            }
            var loops = 1
            while (loop && itemCount > 0) {
                val expectedDistance = approximateDistanceTo(index) + scrollOffset
                val target =
                    if (abs(expectedDistance) < targetDistancePx) {
                        maxOf(abs(expectedDistance.toFloat()), minDistancePx)
                    } else {
                        targetDistancePx
                    } * if (forward) 1 else -1
                debugLog {
                    "Scrolling to index=$index offset=$scrollOffset from " +
                        "index=$firstVisibleItemIndex offset=$firstVisibleItemScrollOffset with " +
                        "calculated target=$target"
                }
                anim = anim.copy(value = 0f)
                var prevValue = 0f
                anim.animateTo(target, sequentialAnimation = (anim.velocity != 0f)) {
                    // If we haven't found the item yet, check if it's visible.
                    debugLog { "firstVisibleItemIndex=$firstVisibleItemIndex" }
                    if (!isItemVisible(index)) {
                        // Springs can overshoot their target, clamp to the desired range
                        val coercedValue =
                            if (target > 0) {
                                value.coerceAtMost(target)
                            } else {
                                value.coerceAtLeast(target)
                            }
                        val delta = coercedValue - prevValue
                        debugLog {
                            "Scrolling by $delta (target: $target, coercedValue: $coercedValue)"
                        }
                        val consumed = scrollBy(delta)
                        if (isItemVisible(index)) {
                            debugLog { "Found the item after performing scrollBy()" }
                        } else if (!isOvershot()) {
                            if (delta != consumed) {
                                debugLog { "Hit end without finding the item" }
                                cancelAnimation()
                                loop = false
                                return@animateTo
                            }
                            prevValue += delta
                            if (forward) {
                                if (value > boundDistancePx) {
                                    debugLog { "Struck bound going forward" }
                                    cancelAnimation()
                                }
                            } else {
                                if (value < -boundDistancePx) {
                                    debugLog { "Struck bound going backward" }
                                    cancelAnimation()
                                }
                            }
                            if (forward) {
                                if (
                                    loops >= 2 &&
                                        index - lastVisibleItemIndex > NumberOfItemsToTeleport
                                ) {
                                    // Teleport
                                    debugLog { "Teleport forward" }
                                    snapToItem(index = index - NumberOfItemsToTeleport, offset = 0)
                                }
                            } else {
                                if (
                                    loops >= 2 &&
                                        firstVisibleItemIndex - index > NumberOfItemsToTeleport
                                ) {
                                    // Teleport
                                    debugLog { "Teleport backward" }
                                    snapToItem(index = index + NumberOfItemsToTeleport, offset = 0)
                                }
                            }
                        }
                    }
                    // We don't throw ItemFoundInScroll when we snap, because once we've snapped to
                    // the final position, there's no need to animate to it.
                    if (isOvershot()) {
                        debugLog {
                            "Overshot, " +
                                "item $firstVisibleItemIndex at  $firstVisibleItemScrollOffset," +
                                " target is $scrollOffset"
                        }
                        snapToItem(index = index, offset = scrollOffset)
                        loop = false
                        cancelAnimation()
                        return@animateTo
                    } else if (isItemVisible(index)) {
                        debugLog { "Found item" }
                        throw ItemFoundInScroll(anim)
                    }
                }
                loops++
            }
        } catch (itemFound: ItemFoundInScroll) {
            // We found it, animate to it
            // Bring to the requested position - will be automatically stopped if not possible
            val target =
                visibleRemainingDistanceTo(index, scrollOffset)
                    ?: (approximateDistanceTo(index, scrollOffset) + scrollToBeConsumed)
            // Animate the magnitude of the distance; the sign is only needed to project the
            // carried-over velocity and to track the target's last known position.
            val distance = abs(target)
            if (distance > 0.5f) {
                // Clamp the carried-over velocity between 0 and ω * distance (the critically
                // damped spring's non-overshooting bound, where ω = sqrt(stiffness)). This zeroes
                // opposite-sign velocity and prevents a high approach speed into a short remaining
                // distance from overshooting on the first frame before transformed heights settle.
                val initialVelocity =
                    (itemFound.previousAnimation.velocity * target.sign).coerceIn(
                        0f,
                        SeekSpringNaturalFrequency * distance,
                    )
                val anim = itemFound.previousAnimation.copy(value = 0f, velocity = initialVelocity)
                var previousProgress = 0f
                var scrolled = 0f
                var lastKnownTargetPosition = target
                debugLog { "Seeking by $target at velocity $initialVelocity" }
                anim.animateTo(
                    targetValue = distance,
                    animationSpec = SeekSpringSpec,
                    // Continue on the same frame when handing over from the approach loop (even
                    // when the carried velocity was clamped to 0f), so the seek does not stall
                    // for a frame; an already visible target starts on the next frame.
                    sequentialAnimation =
                        (anim.lastFrameTimeNanos != AnimationConstants.UnspecifiedTime),
                ) {
                    // The clamped initial velocity guarantees no overshoot; coerce only to guard
                    // against floating-point error.
                    val progress = (value / distance).coerceIn(previousProgress, 1f)
                    // Items may change their transformed or measured height while scrolling,
                    // shifting the target item. Recompute the remaining distance each frame and
                    // spread it over the remaining animation progress so we converge smoothly
                    // without a jump on the final snapToItem. If the target leaves visibleItems
                    // (e.g., for a large scrollOffset), extrapolate from its last known position,
                    // assuming visible items keep their height while the target is off-screen.
                    val remaining =
                        visibleRemainingDistanceTo(index, scrollOffset)
                            ?: (lastKnownTargetPosition - scrolled)
                    lastKnownTargetPosition = scrolled + remaining
                    val delta = remaining.spreadOver(previousProgress, progress)
                    debugLog {
                        "Seeking by $delta (progress = $progress, remaining = $remaining)"
                    }
                    val consumed = scrollBy(delta)
                    scrolled += consumed
                    if (delta != consumed) {
                        // Hit the end, stop
                        cancelAnimation()
                    }
                    previousProgress = progress
                }
            }
            // Once we're finished the animation, snap to the exact position to account for
            // rounding error (otherwise we tend to end up with the previous item scrolled the
            // tiniest bit onscreen). This also clears any pending sub-pixel scroll, so a remaining
            // distance of at most half a pixel skips the seek animation above.
            // TODO: prevent temporarily scrolling *past* the item
            snapToItem(index = index, offset = scrollOffset)
        }
    }
}

private fun List<TransformingLazyColumnVisibleItemInfo>.findVisibleItem(
    targetIndex: Int
): TransformingLazyColumnVisibleItemInfo? {
    val first = firstOrNull() ?: return null
    if (targetIndex < first.index || targetIndex > last().index) return null
    return getOrNull(targetIndex - first.index)?.takeIf { it.index == targetIndex }
        ?: fastFirstOrNull { it.index == targetIndex }
}

/**
 * The part of this remaining scroll, left to do at [fromProgress] of an animation, to do by
 * [toProgress] (both in `0f..1f`).
 */
internal fun Float.spreadOver(fromProgress: Float, toProgress: Float): Float =
    if (fromProgress >= 1f || toProgress >= 1f) {
        this
    } else {
        this * (toProgress - fromProgress) / (1f - fromProgress)
    }
