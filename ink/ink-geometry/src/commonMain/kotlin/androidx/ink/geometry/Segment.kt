/*
 * Copyright (C) 2024 The Android Open Source Project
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

package androidx.ink.geometry

import androidx.annotation.FloatRange
import kotlin.math.abs
import kotlin.math.hypot

/** Represents a directed line segment between two points. */
public abstract class Segment internal constructor() {
    public abstract val start: Vec
    public abstract val end: Vec

    /** The length of the [Segment]. */
    @FloatRange(from = 0.0)
    public fun computeLength(): Float = hypot(start.x - end.x, start.y - end.y)

    /**
     * Returns an ImmutableVec with the displacement from start to end. This is equivalent to
     * `subtract(end, start, output)`.
     *
     * For performance-sensitive code, prefer to use [computeDisplacement] with a pre-allocated
     * instance of [MutableVec].
     */
    public fun computeDisplacement(): ImmutableVec = ImmutableVec(end.x - start.x, end.y - start.y)

    /**
     * Populates [outVec] with the displacement from start to end. This is equivalent to
     * `subtract(end, start, output)`. Returns [outVec].
     */
    public fun computeDisplacement(outVec: MutableVec): MutableVec {
        outVec.x = end.x - start.x
        outVec.y = end.y - start.y
        return outVec
    }

    /**
     * Returns an [ImmutableVec] that lies halfway along the segment.
     *
     * For performance-sensitive code, prefer to use [computeMidpoint] with a pre-allocated instance
     * of [MutableVec].
     */
    public fun computeMidpoint(): ImmutableVec =
        ImmutableVec((start.x + end.x) / 2, (start.y + end.y) / 2)

    /** Populates [outVec] with the point halfway along the segment. */
    public fun computeMidpoint(outVec: MutableVec): MutableVec {
        outVec.x = (start.x + end.x) / 2
        outVec.y = (start.y + end.y) / 2
        return outVec
    }

    /**
     * Returns the minimum bounding box containing the [Segment].
     *
     * For performance-sensitive code, prefer to use [computeBoundingBox] with a pre-allocated
     * instance of [MutableBox].
     */
    public fun computeBoundingBox(): ImmutableBox = withXAndYBounds { minX, maxX, minY, maxY ->
        ImmutableBox.fromTwoPoints(minX, minY, maxX, maxY)
    }

    /** Populates [outBox] with the minimum bounding box containing the [Segment]. */
    public fun computeBoundingBox(outBox: MutableBox): MutableBox =
        withXAndYBounds { minX, maxX, minY, maxY ->
            outBox.setXBounds(minX, maxX)
            outBox.setYBounds(minY, maxY)
        }

    /**
     * Returns the point on the segment at the given ratio of the segment's length, measured from
     * the start point. You may also think of this as linearly interpolating from the start of the
     * segment to the end. Values outside the interval [0, 1] will be extrapolated along the
     * infinite line passing through this segment. This is the inverse of [project].
     *
     * For performance-sensitive code, prefer to use [computeLerpPoint] with a pre-allocated
     * instance of [MutableVec].
     */
    public fun computeLerpPoint(ratio: Float): ImmutableVec =
        ImmutableVec(
            (1.0f - ratio) * start.x + ratio * end.x,
            (1.0f - ratio) * start.y + ratio * end.y,
        )

    /**
     * Fills [outVec] with the point on the segment at the given ratio of the segment's length,
     * measured from the start point. You may also think of this as linearly interpolating from the
     * start of the segment to the end. Values outside the interval [0, 1] will be extrapolated
     * along the infinite line passing through this segment. This is the inverse of [project].
     */
    public fun computeLerpPoint(ratio: Float, outVec: MutableVec): MutableVec {
        outVec.x = (1.0f - ratio) * start.x + ratio * end.x
        outVec.y = (1.0f - ratio) * start.y + ratio * end.y
        return outVec
    }

    /**
     * Returns the multiple of the segment's length at which the infinite extrapolation of this
     * segment is closest to [pointToProject]. This is the inverse of [computeLerpPoint]. If [start]
     * and [end] are equal, then the projection is undefined and this will throw an
     * [IllegalArgumentException]. For distinct finite endpoints and a finite [pointToProject], this
     * always returns a non-NaN value (which may be infinite if the true ratio lies outside [Float]
     * range).
     */
    public fun project(pointToProject: Vec): Float {
        if (Vec.areEquivalent(start, end)) {
            throw IllegalArgumentException("Projecting onto a segment of zero length is undefined.")
        }
        val displacementX = end.x - start.x
        val displacementY = end.y - start.y
        val magnitudeSquared = displacementX * displacementX + displacementY * displacementY
        if (isNormalFloat(magnitudeSquared)) {
            val dot =
                (pointToProject.x - start.x) * displacementX +
                    (pointToProject.y - start.y) * displacementY
            if (isNormalFloat(dot)) {
                return dot / magnitudeSquared
            }
        }
        // Recompute in Double when intermediate Float arithmetic is zero, subnormal, or non-finite
        // so finite inputs with distinct endpoints do not fail, lose precision (or sign on
        // dot-product underflow to zero), or yield NaN (from inf / inf or inf - inf) or spurious
        // zero/infinity results. Every pair of distinct finite floats has `dx * dx + dy * dy`
        // strictly positive and normal in Double (at least 2^-298), and products remain far below
        // Double.MAX_VALUE.
        val dx = end.x.toDouble() - start.x.toDouble()
        val dy = end.y.toDouble() - start.y.toDouble()
        val px = pointToProject.x.toDouble() - start.x.toDouble()
        val py = pointToProject.y.toDouble() - start.y.toDouble()
        val projection = (px * dx + py * dy) / (dx * dx + dy * dy)
        if (projection > Float.MAX_VALUE) {
            return Float.POSITIVE_INFINITY
        }
        if (projection < -Float.MAX_VALUE) {
            return Float.NEGATIVE_INFINITY
        }
        return projection.toFloat()
    }

    /**
     * Returns an immutable copy of this object. This will return itself if called on an immutable
     * instance.
     */
    public abstract fun toImmutable(): ImmutableSegment

    /**
     * Compares this [Segment] with [other], and returns true if both [start] points are considered
     * almost equal with the given [tolerance], and likewise for both [end] points.
     */
    public fun isAlmostEqual(other: Segment, @FloatRange(from = 0.0) tolerance: Float): Boolean =
        this === other ||
            (start.isAlmostEqual(other.start, tolerance) && end.isAlmostEqual(other.end, tolerance))

    /**
     * Calls the provided callback with four floats corresponding to the (minX, maxX, minY, maxY)
     * bounds of the segment. These bounds are used to compute the bounding rectangle of segment.
     */
    private inline fun <R> withXAndYBounds(callback: (Float, Float, Float, Float) -> R) =
        callback(
            minOf(start.x, end.x),
            maxOf(start.x, end.x),
            minOf(start.y, end.y),
            maxOf(start.y, end.y),
        )

    public companion object {
        /**
         * Returns true if [first] and [second] have the same values for all properties of
         * [Segment].
         */
        internal fun areEquivalent(first: Segment, second: Segment): Boolean {
            return Vec.areEquivalent(first.start, second.start) &&
                Vec.areEquivalent(first.end, second.end)
        }

        /** Returns a hash code for [segment] using its [Segment] properties. */
        internal fun hash(segment: Segment): Int =
            31 * segment.start.hashCode() + segment.end.hashCode()

        /** Returns a string representation for [segment] using its [Segment] properties. */
        internal fun string(segment: Segment): String =
            "Segment(start=${segment.start}, end=${segment.end})"

        // Smallest positive normal IEEE 754 binary32 float (2^-126). Unlike Kotlin's
        // Float.MIN_VALUE (2^-149), values with smaller magnitude are subnormal or zero.
        private const val MIN_NORMAL_FLOAT: Float = 1.17549435e-38f

        private fun isNormalFloat(value: Float): Boolean =
            abs(value) >= MIN_NORMAL_FLOAT && value.isFinite()
    }
}
