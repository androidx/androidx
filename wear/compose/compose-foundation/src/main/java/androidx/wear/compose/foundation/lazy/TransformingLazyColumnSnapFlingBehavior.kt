/*
 * Copyright 2025 The Android Open Source Project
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

import android.util.Log
import androidx.compose.animation.core.AnimationConstants
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * Shared spring specs and re-aiming constants used by both rotary snapping
 * ([androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults.snapBehavior]) and touch fling
 * snapping ([TransformingLazyColumnDefaults.snapFlingBehavior]) so both land with the same feel.
 */
internal object TransformingLazyColumnSnapSprings {
    /** Re-aimed on every added step and while items are transformed at the edges. */
    const val MaxRetargets = 100

    /** Above the 1px rounding of the layout, which alone must not re-aim the spring. */
    const val RetargetDriftPx = 1.5f

    /** Visibility threshold, in px, shared by rotary and touch fling snap springs. */
    private const val SnapVisibilityThreshold = 0.1f

    /** Settles back on the current snap point; stiffer, as the distance is short. */
    val SnapBackSpring: SpringSpec<Float> =
        spring(
            stiffness = 350f,
            dampingRatio = 0.75f,
            visibilityThreshold = SnapVisibilityThreshold,
        )

    /** Advances to the next snap point. */
    val SnapForwardSpring: SpringSpec<Float> =
        spring(
            stiffness = 200f,
            dampingRatio = 0.8f,
            visibilityThreshold = SnapVisibilityThreshold,
        )
}

/**
 * Scroll delta that settles a non-zero whole-pixel [remaining] layout offset to a snap point while
 * canceling pending sub-pixel [scrollToBeConsumed], or 0f when already aligned (`remaining == 0f`)
 * or at the scroll bound in that direction.
 *
 * Because [TransformingLazyColumnSnapPointsProvider] places the snap line and snap points on whole
 * pixels, scrolling by `remaining + s` updates `scrollToBeConsumed` to `s - (remaining + s) =
 * -remaining` (magnitude >= 1), triggering an immediate remeasure of `remaining` pixels and leaving
 * zero residual. Callers should follow with
 * [TransformingLazyColumnState.clearSubpixelScrollResidual] to discard any leftover sub-pixel
 * residual when `remaining == 0f`, at a scroll bound, or after partial nested-scroll interception.
 */
internal fun snapRemainingScrollDelta(
    remaining: Float,
    scrollToBeConsumed: Float,
    canScrollForward: Boolean,
    canScrollBackward: Boolean,
): Float {
    if (remaining == 0f) return 0f
    val delta = remaining + scrollToBeConsumed
    val atBound = (delta > 0f && !canScrollForward) || (delta < 0f && !canScrollBackward)
    return if (atBound) 0f else delta
}

internal fun snapRemainingScrollDelta(state: TransformingLazyColumnState, remaining: Float): Float =
    snapRemainingScrollDelta(
        remaining = remaining,
        scrollToBeConsumed = state.scrollToBeConsumed,
        canScrollForward = state.canScrollForward,
        canScrollBackward = state.canScrollBackward,
    )

internal class TransformingLazyColumnSnapFlingBehavior(
    val state: TransformingLazyColumnState,
    /** The provider of snap points that the fling snaps to. */
    val snapPoints: TransformingLazyColumnSnapPointsProvider,
    /** Speed in px/s above which a fling moves to a snap point in its direction. */
    val minFlingVelocity: Float,
    /** Speed in px/s below which the decay hands over to the final snap spring. */
    val springSnapSpeedThreshold: Float,
    val decay: DecayAnimationSpec<Float> = exponentialDecay(),
) : FlingBehavior {

    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        if (initialVelocity.isNaN()) {
            Log.w(
                "WearCompose",
                "TransformingLazyColumnSnapFlingBehavior: ScrollScope.performFling called with initialVelocity NaN. Please use a valid value.",
            )
            return Float.NaN
        }

        // Treat sub-1 px/s velocities (e.g., VelocityTracker noise on a zero-velocity release) as
        // rest, matching the fling threshold in ScalingLazyColumnSnapFlingBehavior.
        val startVelocity = if (abs(initialVelocity) <= 1f) 0f else initialVelocity
        val animationState = AnimationState(initialValue = 0f, initialVelocity = startVelocity)
        val snapTarget =
            findSnapFlingTarget(animationState, startVelocity) ?: return animationState.velocity

        val layoutDistance = snapTarget.layoutDistance
        val velocity = animationState.velocity
        // Checked against the whole-pixel layout distance so sub-pixel scrollToBeConsumed alone
        // does not launch a spring when the item already sits on the target pixel.
        if (abs(layoutDistance) <= MAX_FINAL_CORRECTION && isAtScrollBoundTowards(velocity)) {
            snapRemainingPixels(layoutDistance)
            return velocity
        }
        if (layoutDistance == 0.0f) {
            snapRemainingPixels(0f)
            return 0.0f
        }

        val distance = snapTarget.targetKey?.let { remainingDistanceTo(it) } ?: layoutDistance
        // Stopped at a hard scroll bound: snap back from rest rather than pushing into the bound.
        val initialSpeed =
            if (snapTarget.endOfListReached || isAtScrollBoundTowards(velocity)) 0f else velocity
        val snapResult =
            springFinalSnap(
                targetKey = snapTarget.targetKey,
                distance = distance,
                initialSpeed = initialSpeed,
                lastFrameTimeNanos = animationState.lastFrameTimeNanos,
            )
        // Stopped at a scroll bound on the target edge snap point while still moving in the
        // fling's direction: the remaining velocity goes to overscroll and nested scrolling
        // (capped at the handover speed so consumed velocity never flips sign). Never forward
        // velocity generated by a back spring from rest or reversing off content padding.
        // Otherwise, if the spring stopped on content padding past the last snap point, settle
        // back onto the target with SnapBackSpring below.
        if (shouldForwardRemainingVelocity(snapTarget, snapResult, velocity)) {
            snapRemainingPixels(distanceToTargetOrNearest(snapTarget.targetKey) ?: 0f)
            return snapResult.remainingVelocity.coerceIn(-abs(velocity), abs(velocity))
        }
        settleRemainingOffset(snapTarget.targetKey)

        // We consider all velocity consumed
        return 0.0f
    }

    /**
     * Decays [animationState] when [initialVelocity] starts a fling and chooses the snap target to
     * finish on. Returns null when the decay already stopped on an edge snap point, leaving any
     * unconsumed velocity in [animationState] for overscroll and nested scrolling.
     */
    private suspend fun ScrollScope.findSnapFlingTarget(
        animationState: AnimationState<Float, AnimationVector1D>,
        initialVelocity: Float,
    ): SnapFlingTarget? {
        // A single visible item can still be flung past: it may have several snap points, or other
        // items beyond it in the direction of the fling, as an item kept whole that is taller
        // than the viewport.
        val points = snapPoints.current()
        val isAFling =
            abs(initialVelocity) > 1f &&
                (points.points.size > 1 || points.hasItemsBeyond(initialVelocity.sign.toInt()))
        if (!isAFling) {
            // Not a fling, just snap to the nearest snap point.
            val current = snapPoints.current()
            val layoutDistance = current.nearest?.let { current.distanceTo(it) } ?: 0f
            return SnapFlingTarget(current.nearest?.key, layoutDistance, endOfListReached = false)
        }

        val endOfListReached = decayTowardsTarget(animationState)
        if (endOfListReached) {
            val current = snapPoints.current()
            val nearest = current.nearest
            val distanceToNearest = nearest?.let { current.distanceTo(it) } ?: 0f
            if (abs(distanceToNearest) <= MAX_FINAL_CORRECTION) {
                // Already on the edge snap point: finish and keep the remaining velocity
                // for overscroll and nested scrolling.
                snapRemainingPixels(distanceToNearest)
                return null
            }
            // Stopped on content padding past the edge snap point: animate back onto it.
            return SnapFlingTarget(
                targetKey = nearest?.key,
                layoutDistance = distanceToNearest,
                endOfListReached = true,
            )
        }

        // Look ahead by the forward spring's natural stopping distance (velocity / sqrt(stiffness),
        // ~53.dp at 750.dp/s) so handover glides past a snap point just ahead instead of braking
        // abruptly, stays within the no-pull reach (~speed / 8.8), and allows collapsed edge snap
        // points to be re-picked. Using the same lookahead with direction = 0 below
        // minFlingVelocity preserves monotonicity across minFlingVelocity while letting slow
        // releases settle back to the nearest point.
        val current = snapPoints.current()
        val lookahead =
            animationState.velocity /
                sqrt(TransformingLazyColumnSnapSprings.SnapForwardSpring.stiffness)
        val direction =
            if (abs(initialVelocity) >= minFlingVelocity) initialVelocity.sign.toInt() else 0
        val target = current.flingTarget(decayDistance = lookahead, direction = direction)
        return SnapFlingTarget(
            targetKey = target?.key,
            layoutDistance =
                target?.let { current.distanceTo(it) }
                    ?: decay.calculateTargetValue(0f, animationState.velocity),
            endOfListReached = false,
        )
    }

    /** Runs the decay phase of a fling and returns whether it hit the end of the scroll range. */
    private suspend fun ScrollScope.decayTowardsTarget(
        animationState: AnimationState<Float, AnimationVector1D>
    ): Boolean {
        // Already slow enough for the final snap: no decay.
        if (abs(animationState.velocity) < springSnapSpeedThreshold) return false
        var lastValue = 0f
        var endOfListReached = false
        animationState.animateDecay(decay) {
            val delta = value - lastValue
            val consumed = scrollBy(delta)
            lastValue = value

            // When we are "slow" enough, switch from decay to the final snap.
            if (abs(velocity) < springSnapSpeedThreshold) cancelAnimation()

            // If we can't consume the scroll, also stop.
            if (abs(delta - consumed) > 0.1f) {
                endOfListReached = true
                cancelAnimation()
            }
        }
        return endOfListReached
    }

    /**
     * Springs the list from the end of decay onto the snap target, [distance] away, with the shared
     * rotary snap springs ([TransformingLazyColumnSnapSprings]): the forward spring when the target
     * is ahead of the motion, otherwise the back spring (cushioning opposing [initialSpeed] into
     * open padding before rebounding, or starting from rest when stopped at a scroll bound).
     * Following [targetKey] as items transform, the spring is re-aimed with its velocity kept when
     * the target snap point moves.
     *
     * Continues from [lastFrameTimeNanos] (from the preceding decay, if any) so that the handover
     * does not stall for a frame; assumes no suspension occurred between decay and this call.
     */
    private suspend fun ScrollScope.springFinalSnap(
        targetKey: TransformingLazyColumnSnapPointKey?,
        distance: Float,
        initialSpeed: Float,
        lastFrameTimeNanos: Long = AnimationConstants.UnspecifiedTime,
    ): SpringSnapResult {
        val forward = initialSpeed * distance > 0f
        val spring =
            if (forward) {
                TransformingLazyColumnSnapSprings.SnapForwardSpring
            } else {
                TransformingLazyColumnSnapSprings.SnapBackSpring
            }
        val initialVelocity =
            if (!forward || isTargetAtScrollBound(targetKey, initialSpeed)) {
                // Moving away from the target (cushion smoothly into content padding before
                // rebounding, or 0f at a hard bound), or targeting a snap point directly at a
                // scroll bound (preserve full handover speed for overscroll).
                initialSpeed
            } else {
                // Cap handover speed over short distances (~2x natural frequency sqrt(stiffness))
                // to keep a small rotary-like overshoot (up to ~35%) without the large bounce of
                // carrying full handover speed into a few pixels.
                val maxSpeed = abs(distance) * MAX_SPRING_SPEED_PER_PX
                initialSpeed.coerceIn(-maxSpeed, maxSpeed)
            }
        val anim =
            AnimationState(
                initialValue = 0f,
                initialVelocity = initialVelocity,
                lastFrameTimeNanos = lastFrameTimeNanos,
            )
        // Last known target position, kept if targetKey stops being laid out.
        var targetPosition = distance
        repeat(TransformingLazyColumnSnapSprings.MaxRetargets + 1) { attempt ->
            // Out of re-aims: settle on the target as it is now, rather than stop between snap
            // points.
            val reaim = attempt < TransformingLazyColumnSnapSprings.MaxRetargets
            val goal =
                anim.value +
                    (targetKey?.let { remainingDistanceTo(it) } ?: (targetPosition - anim.value))
            targetPosition = goal
            var previous = anim.value
            var retarget = false
            var stoppedAtBound = false
            anim.animateTo(goal, spring, sequentialAnimation = true) {
                val delta = value - previous
                previous = value
                val layoutBefore = state.layoutInfoState.value
                scrollBy(delta)
                // scrollBy remeasures synchronously, updating canScrollForward / canScrollBackward.
                // Checking scrollability directly (as in rotary snapping) stops at the list's bound
                // even when an ancestor NestedScrollConnection or OverscrollEffect consumes the
                // leftover scroll.
                if (isAtScrollBoundTowards(delta)) {
                    stoppedAtBound = true
                    cancelAnimation()
                } else if (reaim && state.layoutInfoState.value !== layoutBefore) {
                    // Items grow or shrink as they move, which moves the target snap point.
                    // Only check drift after an actual remeasure so an ancestor
                    // NestedScrollConnection consuming delta in onPreScroll does not re-aim on
                    // every frame.
                    val left = targetKey?.let { remainingDistanceTo(it) }
                    if (
                        left != null &&
                            abs(left - (goal - value)) >
                                TransformingLazyColumnSnapSprings.RetargetDriftPx
                    ) {
                        retarget = true
                        cancelAnimation()
                    }
                }
            }
            if (stoppedAtBound) return SpringSnapResult(stoppedAtBound = true, anim.velocity)
            if (!retarget) return SpringSnapResult(stoppedAtBound = false, remainingVelocity = 0f)
        }
        return SpringSnapResult(stoppedAtBound = false, remainingVelocity = 0f)
    }

    /**
     * Corrects any offset left after [springFinalSnap] (for example, after stopping at a padded
     * bound or item transformation on the final frame). Small offsets resolve in one frame; larger
     * rebounds reuse [TransformingLazyColumnSnapSprings.SnapBackSpring] from rest.
     */
    private suspend fun ScrollScope.settleRemainingOffset(
        targetKey: TransformingLazyColumnSnapPointKey?
    ) {
        val points = snapPoints.current()
        val resolvedTarget =
            targetKey?.takeIf { points.pointFor(it) != null } ?: points.nearest?.key
        val remaining = resolvedTarget?.let { points.distanceTo(it) } ?: 0f
        if (abs(remaining) <= MAX_FINAL_CORRECTION || resolvedTarget == null) {
            snapRemainingPixels(remaining)
        } else {
            springFinalSnap(
                targetKey = resolvedTarget,
                distance = remainingDistanceTo(resolvedTarget) ?: remaining,
                initialSpeed = 0f,
            )
            val finalRemaining = distanceToTargetOrNearest(resolvedTarget) ?: 0f
            if (abs(finalRemaining) <= MAX_FINAL_CORRECTION) {
                snapRemainingPixels(finalRemaining)
            } else {
                state.clearSubpixelScrollResidual()
            }
        }
    }

    private fun ScrollScope.snapRemainingPixels(remaining: Float) {
        val delta = snapRemainingScrollDelta(state, remaining)
        if (delta != 0f) {
            scrollBy(delta)
        }
        state.clearSubpixelScrollResidual()
    }

    /** Whether the list cannot scroll any further in the direction of [velocity]. */
    private fun isAtScrollBoundTowards(velocity: Float): Boolean =
        (velocity > 0f && !state.canScrollForward) || (velocity < 0f && !state.canScrollBackward)

    /** Whether [targetKey] sits at the list's scroll bound in the direction of [velocity]. */
    private fun isTargetAtScrollBound(
        targetKey: TransformingLazyColumnSnapPointKey?,
        velocity: Float,
    ): Boolean =
        targetKey != null && snapPoints.current().isAtScrollBound(targetKey, velocity.sign.toInt())

    private fun distanceToTargetOrNearest(targetKey: TransformingLazyColumnSnapPointKey?): Float? {
        val points = snapPoints.current()
        return targetKey?.let { points.distanceTo(it) }
            ?: points.nearest?.let { points.distanceTo(it) }
    }

    /**
     * Whether the list rests on [targetKey] (falling back to the nearest snap point if [targetKey]
     * is no longer laid out) within [MAX_FINAL_CORRECTION]. Returns true when there are no snap
     * points, so unconsumed velocity passes through.
     */
    private fun isOnSnapPoint(targetKey: TransformingLazyColumnSnapPointKey?): Boolean {
        val distance = distanceToTargetOrNearest(targetKey) ?: return true
        return abs(distance) <= MAX_FINAL_CORRECTION
    }

    private fun shouldForwardRemainingVelocity(
        snapTarget: SnapFlingTarget,
        snapResult: SpringSnapResult,
        velocity: Float,
    ): Boolean =
        snapResult.stoppedAtBound &&
            !snapTarget.endOfListReached &&
            snapResult.remainingVelocity * velocity > 0f &&
            isOnSnapPoint(snapTarget.targetKey)

    private class SnapFlingTarget(
        val targetKey: TransformingLazyColumnSnapPointKey?,
        val layoutDistance: Float,
        val endOfListReached: Boolean,
    )

    private class SpringSnapResult(val stoppedAtBound: Boolean, val remainingVelocity: Float)

    /**
     * Scroll needed to bring the snap point for [key] onto the snap line, falling back to the first
     * or last snap point at the ends of the list (see [TransformingLazyColumnSnapPoints.pointFor]),
     * or null.
     */
    private fun distanceTo(key: TransformingLazyColumnSnapPointKey): Float? =
        snapPoints.current().distanceTo(key)

    /**
     * Continuous scroll distance to [key], combining its whole-pixel layout offset ([distanceTo])
     * with pending sub-pixel [TransformingLazyColumnState.scrollToBeConsumed].
     */
    private fun remainingDistanceTo(key: TransformingLazyColumnSnapPointKey): Float? =
        distanceTo(key)?.let { it + state.scrollToBeConsumed }

    internal companion object {
        /** Same as the minimum fling velocity of the Compose Foundation snapping, in dp/s. */
        val MinFlingVelocity = 400.dp

        // Largest correction after the final snap, in pixels, applied in a single frame. As
        // large as the drift that the final snap spring tolerates without re-aiming, so that it
        // does not finish with an extra animation.
        private const val MAX_FINAL_CORRECTION = TransformingLazyColumnSnapSprings.RetargetDriftPx

        /**
         * Speed, in dp/s, below which the decay hands over to the final snap spring. The forward
         * spring takes over without pulling (re-accelerating) the list when the snap point ahead is
         * within `speed * (2 * dampingRatio / sqrt(stiffness))` (~`speed / 8.8`, or ~85.dp at
         * 750.dp/s). Expressed in dp/s so that reach scales with card height at any screen density
         * (750.dp/s = 1500 px/s at density 2).
         */
        val SpringSnapSpeedThreshold = 750.dp

        /**
         * Largest speed handed over to the final snap spring per px left to the target, in px/s per
         * px (~2x the natural frequency sqrt(stiffness) ≈ 14 of
         * [TransformingLazyColumnSnapSprings.SnapForwardSpring]). Tuned on device to keep a small
         * rotary-like overshoot (up to ~35% peak) while avoiding large bounce-back over short
         * distances. Only limits non-bound targets within `SpringSnapSpeedThreshold / this`
         * (~25.dp).
         */
        private const val MAX_SPRING_SPEED_PER_PX = 30f
    }
}

/**
 * Legacy item-based snap [FlingBehavior] used when
 * [androidx.wear.compose.foundation.WearComposeFoundationFlags.isTransformingLazyColumnSnapSegmentsEnabled]
 * is `false`.
 */
internal class LegacyTransformingLazyColumnSnapFlingBehavior(
    val state: TransformingLazyColumnState,
    val snapOffset: Int = 0,
    val decay: DecayAnimationSpec<Float> = exponentialDecay(),
) : FlingBehavior {

    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        if (initialVelocity.isNaN()) {
            Log.w(
                "WearCompose",
                "TransformingLazyColumnSnapFlingBehavior: ScrollScope.performFling called with initialVelocity NaN. Please use a valid value.",
            )
            return Float.NaN
        }

        val animationState = AnimationState(initialValue = 0f, initialVelocity = initialVelocity)
        var lastValue = 0f

        val visibleItemsInfo = state.layoutInfo.visibleItems
        val isAFling = abs(initialVelocity) > 1f && visibleItemsInfo.size > 1

        val finalTarget =
            if (isAFling) {
                // Target we will land on given initialVelocity & decay
                val decayTarget = decay.calculateTargetValue(0f, initialVelocity)
                var endOfListReached = false

                animationState.animateDecay(decay) {
                    val delta = value - lastValue
                    val consumed = scrollBy(delta)
                    lastValue = value

                    // When we are "slow" enough, switch from decay to the final snap.
                    if (abs(velocity) < SNAP_SPEED_THRESHOLD) cancelAnimation()

                    // If we can't consume the scroll, also stop.
                    if (abs(delta - consumed) > 0.1f) {
                        endOfListReached = true
                        cancelAnimation()
                    }
                }

                if (endOfListReached) {
                    // We couldn't scroll as much as we wanted, likely we reached the end of the
                    // list, Snap to the current item and finish.
                    scrollBy((snapOffset - state.anchorItemScrollOffset).toFloat())
                    return animationState.velocity
                } else {
                    calculateFlingTarget(
                        decayTarget = decayTarget,
                        currentScrollOffset = animationState.value,
                    )
                }
            } else {
                // Not a fling, just snap to the current item.
                (snapOffset - state.anchorItemScrollOffset).toFloat()
            }

        // We have a velocity (animationState.velocity), and a target (finalTarget),
        // Construct a cubic bezier with the given initial velocity, and ending at 0 speed,
        // unless that will mean that we need to accelerate and decelerate.
        // We can also control the inertia of these speeds, i.e. how much it will accelerate/
        // decelerate at the beginning and end.
        val distance = finalTarget - animationState.value

        // If the distance to fling is zero, nothing to do (and must avoid divide-by-zero below).
        if (distance != 0.0f) {
            val initialSpeed = animationState.velocity

            // Inertia of the initial speed.
            val initialInertia = 0.5f

            // Compute how much time we want to spend on the final snap, depending on the speed
            val finalSnapDuration =
                lerp(
                    FINAL_SNAP_DURATION_MIN,
                    FINAL_SNAP_DURATION_MAX,
                    abs(initialSpeed) / SNAP_SPEED_THRESHOLD,
                )

            // Initial control point. Has slope (velocity) adjustedSpeed and magnitude (inertia)
            // initialInertia
            val adjustedSpeed = initialSpeed * finalSnapDuration / distance
            val easingX0 = initialInertia / sqrt(1f + adjustedSpeed * adjustedSpeed)
            val easingY0 = easingX0 * adjustedSpeed

            // Final control point. Has slope 0, unless that will make us accelerate then
            // decelerate, in that case we set the slope to 1.
            val easingX1 = 0.8f
            val easingY1 = if (easingX0 > easingY0) 0.8f else 1f

            animationState.animateTo(
                finalTarget,
                tween(
                    (finalSnapDuration * 1000).fastRoundToInt(),
                    easing = CubicBezierEasing(easingX0, easingY0, easingX1, easingY1),
                ),
            ) {
                scrollBy(value - lastValue)
                lastValue = value
            }

            // We consider all velocity consumed
            return 0.0f
        }

        return animationState.velocity
    }

    /**
     * Calculates the best snapping target by reconstructing the linear layout structure relative to
     * the anchor item. This accounts for the fact that scrollBy() moves the anchor linearly, even
     * though other items transformed.
     */
    private fun calculateFlingTarget(decayTarget: Float, currentScrollOffset: Float): Float {
        val layoutInfo = state.layoutInfoState.value
        val visibleItems = layoutInfo.visibleItems
        // Find the index of the anchor within the visible items list
        val anchorVisualIndex = visibleItems.indexOfFirst { it.index == state.anchorItemIndex }
        if (anchorVisualIndex == -1 || visibleItems.isEmpty()) {
            return decayTarget
        }

        val anchorItem = visibleItems[anchorVisualIndex]
        val viewportCenter = layoutInfo.viewportSize.height / 2
        val itemSpacing = layoutInfo.itemSpacing

        var bestTarget = decayTarget
        var minDiff = Float.MAX_VALUE
        // Helper to check if a calculated target is the best one so far
        fun checkCandidate(untransformedOffset: Int, untransformedHeight: Int) {
            val distToCenter = untransformedOffset + (untransformedHeight / 2) - viewportCenter
            val target = currentScrollOffset + distToCenter + snapOffset
            val diff = abs(target - decayTarget)
            if (diff < minDiff) {
                minDiff = diff
                bestTarget = target
            }
        }
        // Check Anchor and items after it (Forward pass)
        var currentUntransformedOffset = anchorItem.offset
        for (i in anchorVisualIndex until visibleItems.size) {
            val item = visibleItems[i]
            if (i > anchorVisualIndex) {
                val prevItem = visibleItems[i - 1]
                currentUntransformedOffset += prevItem.measuredHeight + itemSpacing
            }
            checkCandidate(currentUntransformedOffset, item.measuredHeight)
        }
        // Check items before Anchor (Backward pass)
        currentUntransformedOffset = anchorItem.offset
        for (i in anchorVisualIndex - 1 downTo 0) {
            val item = visibleItems[i]
            currentUntransformedOffset -= (item.measuredHeight + itemSpacing)
            checkCandidate(currentUntransformedOffset, item.measuredHeight)
        }
        return bestTarget
    }
}

// Speed, in pixels per second, to switch between decay and final snap, in the legacy behavior.
private const val SNAP_SPEED_THRESHOLD = 1200f

// Minimum duration for the final snap after the fling, in seconds, used when the initial
// speed is 0
private const val FINAL_SNAP_DURATION_MIN = .1f

// Maximum duration for the final snap after the fling, in seconds, used when the speed is
// SNAP_SPEED_THRESHOLD
private const val FINAL_SNAP_DURATION_MAX = .35f
