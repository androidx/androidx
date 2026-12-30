/*
 * Copyright 2026 The Android Open Source Project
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
package androidx.glance.adaptive.appwidget.components.ring

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.adaptive.core.slots.ContainedRing
import androidx.glance.adaptive.core.slots.Ring

/**
 * Design values of the [Ring] and [ContainedRing] components that every backend draws them with.
 */
internal object RingDefaults {

    /** Thickness of the leading ring, whatever its diameter. */
    private val StrokeWidth: Dp = 5.09.dp

    /** Largest edge length of the icon inside the leading ring, that of the design's symbol. */
    private val IconSize: Dp = 24.dp

    /** Smallest ring the design draws, below which the icon shrinks with the space inside it. */
    private val MinDesignSize: Dp = 48.dp

    /** Clear space between the round ends of the leading ring's progress and its track. */
    private val EndSpacing: Dp = 1.dp

    /**
     * Ratio of icon edge to ring edge inside the contained ring, from the design's 16 dp glyph
     * inside an 80 dp ring.
     *
     * Far smaller than the leading ring's because here the glyph shares the ring with the value
     * rather than filling it alone.
     */
    private const val ContainedIconRatio: Float = 0.2f

    /**
     * Thickness of the contained ring as a fraction of its diameter, from the design's 5.09 dp
     * stroke on an 80 dp ring.
     */
    const val ContainedStrokeRatio: Float = 5.09f / 80f

    /**
     * Sweep the design leaves between the ends of the contained ring's progress and its track,
     * between the centers of their round caps.
     */
    const val ContainedGapDegrees: Float = 12.6f

    /**
     * Total inset of the contained ring inside its circle, from the design's 80 dp ring in 88 dp.
     */
    private const val ContainedRingInsetDp: Float = 8f

    /**
     * Diameter of the contained ring the design draws, at which its value is [ContainedRingTextSp].
     */
    private const val ContainedRingDesignSizeDp: Float = 80f

    /** Type size of the contained ring's value at [ContainedRingDesignSizeDp]. */
    private const val ContainedRingTextSp: Float = 20f

    /** Clearance the design keeps between the ring's inner edge and its value, on each side. */
    private const val ContainedRingValueInsetDp: Float = 10f

    /** Room the value has across the ring at [ContainedRingDesignSizeDp]. */
    private const val ContainedRingValueWidthDp: Float =
        ContainedRingDesignSizeDp * (1f - 2f * ContainedStrokeRatio) -
            2f * ContainedRingValueInsetDp

    /**
     * Diameter of the circle the glyph and the value have to stay in together, at
     * [ContainedRingDesignSizeDp]. The design's own stack, 46 by 41 dp, is within it, and it is 2.4
     * dp inside the ring's inner edge.
     */
    private const val ContainedRingContentDiameterDp: Float = 65f

    /**
     * Room added to [ContainedRingValueWidthDp] so that rounding never ellipsizes a fitted value.
     */
    private const val ContainedRingValueSlackDp: Float = 1f

    /** Thickness of a leading ring [size] across, as a fraction of its diameter. */
    fun strokeRatio(size: Dp): Float =
        if (size.value > 0f) (StrokeWidth / size).coerceAtMost(0.5f) else 0f

    /** Edge length of the icon in a leading ring [size] across. */
    fun iconSize(size: Dp): Dp {
        val innerSize = (size - StrokeWidth * 2).coerceAtLeast(0.dp)
        return minOf(IconSize, innerSize * (IconSize / (MinDesignSize - StrokeWidth * 2)))
    }

    /** Sweep between the centers of the round ends of a leading ring's progress and its track. */
    fun gapDegrees(size: Dp): Float {
        val radius = (size - StrokeWidth) / 2f
        if (radius.value <= 0f) return 0f
        return Math.toDegrees(((StrokeWidth + EndSpacing) / radius).toDouble())
            .toFloat()
            .coerceAtMost(360f)
    }

    /**
     * Resolves the layout of a [ContainedRing] inside a circle [containerSize] across.
     *
     * The value and its room shrink with a ring drawn smaller than the design's, so the glyph and
     * the value stacked inside it still clear the ring. Neither grows with a larger ring, so a
     * metric is abbreviated alike in every ring: five digits never fit, and `11,056` is always
     * drawn as `11K`. The glyph does grow, and with it the circle that has to hold them both.
     *
     * @param containerSize Diameter of the circle the bulb gives the ring.
     * @return The ring's size, and the room and type size of its value.
     */
    fun containedRingGeometry(containerSize: Dp): ContainedRingGeometry {
        val ringDp = (containerSize.value - ContainedRingInsetDp).coerceAtLeast(0f)
        val scale = (ringDp / ContainedRingDesignSizeDp).coerceAtMost(1f)
        return ContainedRingGeometry(
            ringSize = ringDp.dp,
            glyphSize = (ringDp * ContainedIconRatio).dp,
            contentDiameter =
                (ringDp * ContainedRingContentDiameterDp / ContainedRingDesignSizeDp).dp,
            valueMaxWidth = (ContainedRingValueWidthDp * scale).dp,
            valueEllipsisWidth = (ContainedRingValueWidthDp * scale + ContainedRingValueSlackDp).dp,
            fontSize = (ContainedRingTextSp * scale).sp,
        )
    }

    /**
     * Resolves the gap between either end of the progress and the track. It opens up to
     * [gapDegrees] with the progress, like Material's circular indicator, so that the first steps
     * do not cut a gap out of a ring that still looks empty.
     */
    fun trackGap(progressSweep: Float, gapDegrees: Float): Float =
        minOf(progressSweep, gapDegrees).coerceAtLeast(0f)

    /**
     * Resolves the sweep of the track left beside [progressSweep], with a [trackGap] on either side
     * of it. `360` when [gapDegrees] is `0`, as the track is then drawn under the progress, and `0`
     * once the progress is so close to a full turn that only the gaps are left.
     */
    fun trackSweep(progressSweep: Float, gapDegrees: Float): Float =
        if (gapDegrees <= 0f) 360f
        else (360f - progressSweep - 2f * trackGap(progressSweep, gapDegrees)).coerceAtLeast(0f)
}

/**
 * A [ContainedRing] laid out for its circle (see [RingDefaults.containedRingGeometry]).
 *
 * @property ringSize Outer diameter of the ring.
 * @property glyphSize Edge length of the glyph above the value.
 * @property contentDiameter Diameter of the circle the glyph and the value stay in together.
 * @property valueMaxWidth Room the value has across the ring, which a metric is abbreviated to fit.
 * @property valueEllipsisWidth Width past which a value too long for its smallest size is
 *   ellipsized.
 * @property fontSize Type size of the value, before a value too wide for its room is shrunk to it.
 */
internal class ContainedRingGeometry(
    val ringSize: Dp,
    val glyphSize: Dp,
    val contentDiameter: Dp,
    val valueMaxWidth: Dp,
    val valueEllipsisWidth: Dp,
    val fontSize: TextUnit,
)
