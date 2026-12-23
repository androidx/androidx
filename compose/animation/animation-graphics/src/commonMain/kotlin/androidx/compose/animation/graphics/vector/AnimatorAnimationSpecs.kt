/*
 * Copyright 2022 The Android Open Source Project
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

package androidx.compose.animation.graphics.vector

import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.AnimationVector3D
import androidx.compose.animation.core.AnimationVector4D
import androidx.compose.animation.core.DurationBasedAnimationSpec
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.VectorizedDurationBasedAnimationSpec
import androidx.compose.animation.core.VectorizedFiniteAnimationSpec
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.divide
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.util.fastCoerceAtLeast
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastFilter
import androidx.compose.ui.util.fastFold
import androidx.compose.ui.util.fastMap
import kotlin.math.max

private const val MillisToNanos = 1_000_000L
private const val NanosToSeconds = 1_000_000_000f

/** Returns this [FiniteAnimationSpec] reversed. */
internal fun <T> FiniteAnimationSpec<T>.reversed(durationMillis: Int): FiniteAnimationSpec<T> {
    return ReversedSpec(this, durationMillis)
}

private class ReversedSpec<T>(
    private val spec: FiniteAnimationSpec<T>,
    private val durationMillis: Int,
) : FiniteAnimationSpec<T> {
    override fun <V : AnimationVector> vectorize(
        converter: TwoWayConverter<T, V>
    ): VectorizedFiniteAnimationSpec<V> {
        return VectorizedReversedSpec(spec.vectorize(converter), durationMillis * MillisToNanos)
    }
}

private class VectorizedReversedSpec<V : AnimationVector>(
    private val animation: VectorizedFiniteAnimationSpec<V>,
    private val durationNanos: Long,
) : VectorizedFiniteAnimationSpec<V> {

    override fun getValueFromNanos(
        playTimeNanos: Long,
        initialValue: V,
        targetValue: V,
        initialVelocity: V,
    ): V {
        return animation.getValueFromNanos(
            durationNanos - playTimeNanos,
            targetValue,
            initialValue,
            initialVelocity,
        )
    }

    override fun getVelocityFromNanos(
        playTimeNanos: Long,
        initialValue: V,
        targetValue: V,
        initialVelocity: V,
    ): V {
        return animation
            .getVelocityFromNanos(
                durationNanos - playTimeNanos,
                targetValue,
                initialValue,
                initialVelocity,
            )
            .reversed()
    }

    override fun getDurationNanos(initialValue: V, targetValue: V, initialVelocity: V): Long {
        return durationNanos
    }
}

/**
 * Creates a [FiniteAnimationSpec] that combine and run multiple [specs] based on the start time (in
 * milliseconds) specified as the first half of the pairs.
 */
internal fun <T> combined(specs: List<Pair<Int, FiniteAnimationSpec<T>>>): FiniteAnimationSpec<T> {
    return CombinedSpec(specs)
}

private class CombinedSpec<T>(private val specs: List<Pair<Int, FiniteAnimationSpec<T>>>) :
    FiniteAnimationSpec<T> {

    override fun <V : AnimationVector> vectorize(
        converter: TwoWayConverter<T, V>
    ): VectorizedFiniteAnimationSpec<V> {
        return VectorizedCombinedSpec(
            specs.fastMap { (timeMillis, spec) ->
                timeMillis * MillisToNanos to spec.vectorize(converter)
            }
        )
    }
}

private class VectorizedCombinedSpec<V : AnimationVector>(
    private val animations: List<Pair<Long, VectorizedFiniteAnimationSpec<V>>>
) : VectorizedFiniteAnimationSpec<V> {

    private fun chooseAnimation(playTimeNanos: Long): Pair<Long, VectorizedFiniteAnimationSpec<V>> {
        return animations.lastOrNull { (timeNanos, _) -> timeNanos <= playTimeNanos }
            ?: animations.first()
    }

    override fun getValueFromNanos(
        playTimeNanos: Long,
        initialValue: V,
        targetValue: V,
        initialVelocity: V,
    ): V {
        val (timeNanos, animation) = chooseAnimation(playTimeNanos)
        val internalPlayTimeNanos = playTimeNanos - timeNanos
        return animation.getValueFromNanos(
            internalPlayTimeNanos,
            initialValue,
            targetValue,
            initialVelocity,
        )
    }

    override fun getVelocityFromNanos(
        playTimeNanos: Long,
        initialValue: V,
        targetValue: V,
        initialVelocity: V,
    ): V {
        val (timeNanos, animation) = chooseAnimation(playTimeNanos)
        return animation.getVelocityFromNanos(
            playTimeNanos - timeNanos,
            initialValue,
            targetValue,
            initialVelocity,
        )
    }

    override fun getDurationNanos(initialValue: V, targetValue: V, initialVelocity: V): Long {
        val (timeNanos, animation) = animations.last()
        return timeNanos + animation.getDurationNanos(initialValue, targetValue, initialVelocity)
    }
}

private fun <V : AnimationVector> V.reversed(): V {
    @Suppress("UNCHECKED_CAST")
    return when (this) {
        is AnimationVector1D -> AnimationVector1D(value * -1) as V
        is AnimationVector2D -> AnimationVector2D(v1 * -1, v2 * -1) as V
        is AnimationVector3D -> AnimationVector3D(v1 * -1, v2 * -1, v3 * -1) as V
        is AnimationVector4D -> AnimationVector4D(v1 * -1, v2 * -1, v3 * -1, v4 * -1) as V
    }
}

/**
 * Moves along [positions] over [durationMillis], applying [easing] to distance along the path.
 * Initial and target values passed by the animation system are ignored.
 */
internal fun pathAnimation(
    positions: PathPositions,
    durationMillis: Int,
    easing: Easing,
): DurationBasedAnimationSpec<Offset> = PathAnimationSpec(positions, durationMillis, easing)

private class PathAnimationSpec(
    private val positions: PathPositions,
    private val durationMillis: Int,
    private val easing: Easing,
) : DurationBasedAnimationSpec<Offset> {
    override fun <V : AnimationVector> vectorize(
        converter: TwoWayConverter<Offset, V>
    ): VectorizedDurationBasedAnimationSpec<V> =
        VectorizedPathAnimationSpec(positions, durationMillis, easing, converter)
}

private class VectorizedPathAnimationSpec<V : AnimationVector>(
    private val positions: PathPositions,
    override val durationMillis: Int,
    private val easing: Easing,
    private val converter: TwoWayConverter<Offset, V>,
) : VectorizedDurationBasedAnimationSpec<V> {

    // Start delay is handled by CombinedSpec.
    override val delayMillis: Int = 0

    private val durationNanos: Long = durationMillis * MillisToNanos

    // Reuse the last sample when getVelocityFromNanos queries the same timestamp.
    private var lastPlayTimeNanos = Long.MIN_VALUE
    private var lastPosition = Offset.Zero

    private fun positionAt(playTimeNanos: Long): Offset {
        if (durationNanos <= 0L) return positions.positionAt(easing.transform(1f))
        val clamped = playTimeNanos.fastCoerceIn(0L, durationNanos)
        if (clamped == lastPlayTimeNanos) return lastPosition
        val fraction = clamped.toFloat() / durationNanos
        lastPlayTimeNanos = clamped
        lastPosition = positions.positionAt(easing.transform(fraction))
        return lastPosition
    }

    override fun getValueFromNanos(
        playTimeNanos: Long,
        initialValue: V,
        targetValue: V,
        initialVelocity: V,
    ): V = converter.convertToVector(positionAt(playTimeNanos))

    override fun getVelocityFromNanos(
        playTimeNanos: Long,
        initialValue: V,
        targetValue: V,
        initialVelocity: V,
    ): V {
        if (durationNanos <= 0L) return initialVelocity
        val end = playTimeNanos.fastCoerceIn(0L, durationNanos)
        val start = (end - MillisToNanos).fastCoerceAtLeast(0L)
        if (start == end) return initialVelocity
        val distance = positionAt(end) - positionAt(start)
        // Velocity is in units per second.
        return converter.convertToVector(distance * (NanosToSeconds / (end - start)))
    }
}

/**
 * Samples positions along a path by arc length. Multi-contour paths are split into separate
 * [PathMeasure] instances because [PathMeasure] only inspects the first contour.
 */
internal class PathPositions(pathData: List<PathNode>) {
    private val contours: List<PathMeasure>

    private val origin: Offset
    private val scale: Float

    // Returned for empty or zero-length paths.
    private val fallback: Offset

    init {
        val path = pathData.toPath()
        val bounds = path.getBounds()
        fallback = bounds.topLeft
        val size = max(bounds.width, bounds.height)
        // Power of 2 avoids rounding error.
        var scale = 1f
        while (size > 0f && size * scale < MinMeasuredSize && scale < MaxScale) scale *= 2f
        this.scale = scale
        if (scale > 1f) {
            origin = bounds.topLeft
            path.transform(
                Matrix().apply {
                    scale(scale, scale)
                    translate(-origin.x, -origin.y)
                }
            )
        } else {
            origin = Offset.Zero
        }
        contours =
            if (pathData.hasMultipleContours()) {
                path
                    .divide()
                    .fastMap { PathMeasure().apply { setPath(it, forceClosed = false) } }
                    .fastFilter { it.length > 0f }
            } else {
                val measure = PathMeasure().apply { setPath(path, forceClosed = false) }
                if (measure.length > 0f) listOf(measure) else emptyList()
            }
    }

    private val measuredLength = contours.fastFold(0f) { sum, contour -> sum + contour.length }

    val start: Offset = positionAt(0f)
    val end: Offset = positionAt(1f)

    /** Returns the point at [fraction] of the path length, extrapolating linearly outside 0..1. */
    fun positionAt(fraction: Float): Offset {
        if (contours.isEmpty()) return fallback
        var distance = fraction * measuredLength
        var index = 0
        while (index < contours.lastIndex && distance >= contours[index].length) {
            distance -= contours[index].length
            index++
        }
        val contour = contours[index]
        val distanceOnPath = distance.fastCoerceIn(0f, contour.length)
        var position = contour.getPosition(distanceOnPath)
        if (distance != distanceOnPath) {
            position += contour.getTangent(distanceOnPath) * (distance - distanceOnPath)
        }
        return if (scale > 1f) origin + position / scale else position
    }
}

private fun List<PathNode>.hasMultipleContours(): Boolean {
    var seenContour = false
    var seenClose = false
    for (i in indices) {
        if (seenClose) return true
        when (this[i]) {
            is PathNode.MoveTo,
            is PathNode.RelativeMoveTo -> {
                if (seenContour) return true
                seenContour = true
            }
            is PathNode.Close -> seenClose = true
            else -> seenContour = true
        }
    }
    return false
}

// PathMeasure flattens curves to ~0.5 units. Scaling small paths to at least 256 units keeps
// error under ~0.2%, while larger paths skip scaling.
private const val MinMeasuredSize = 256f
// Cap at 2^20 so tiny paths cannot loop indefinitely or overflow float coordinates.
private const val MaxScale = 1_048_576f
