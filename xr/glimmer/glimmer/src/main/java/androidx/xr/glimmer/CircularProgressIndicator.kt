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

package androidx.xr.glimmer

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.xr.glimmer.internal.progressindicator.CircularAdditionalRotationDegreesTarget
import androidx.xr.glimmer.internal.progressindicator.CircularGlobalRotationDegreesTarget
import androidx.xr.glimmer.internal.progressindicator.CircularIndeterminateMaxProgress
import androidx.xr.glimmer.internal.progressindicator.CircularIndeterminateMinProgress
import androidx.xr.glimmer.internal.progressindicator.CircularIndicatorDiameter
import androidx.xr.glimmer.internal.progressindicator.CircularStrokeCap
import androidx.xr.glimmer.internal.progressindicator.ProgressIndicatorCanvas
import androidx.xr.glimmer.internal.progressindicator.ProgressIndicatorGapSize
import androidx.xr.glimmer.internal.progressindicator.ProgressIndicatorStrokeWidth
import androidx.xr.glimmer.internal.progressindicator.circularIndeterminateGlobalRotationAnimationSpec
import androidx.xr.glimmer.internal.progressindicator.circularIndeterminateProgressAnimationSpec
import androidx.xr.glimmer.internal.progressindicator.circularIndeterminateRotationAnimationSpec
import kotlin.math.PI
import kotlin.math.min

/**
 * A determinate circular progress indicator that shows how far a process has advanced.
 *
 * There is no animation between [progress] values; animate the value before passing it in if
 * needed.
 *
 * See [CircularWavyProgressIndicator] for a wavy variant.
 *
 * @sample androidx.xr.glimmer.samples.CircularProgressIndicatorSample
 * @param progress the progress of this indicator, where 0.0 represents no progress and 1.0
 *   represents full progress. Values outside of this range are coerced into the range
 * @param modifier the [Modifier] to be applied to this indicator
 * @param color the [Color] of the progress arc
 * @param trackColor the [Color] of the track that the progress arc hasn't reached yet. If
 *   [Color.Unspecified], uses a less prominent shade of the content color provided by the nearest
 *   [surface].
 * @param strokeWidth the thickness of the progress arc and the track. The stroke is drawn inside
 *   the indicator's bounds.
 * @param gapSize the visible gap between the progress arc and the track
 */
@Composable
public fun CircularProgressIndicator(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = CircularProgressIndicatorDefaults.color,
    trackColor: Color = Color.Unspecified,
    strokeWidth: Dp = CircularProgressIndicatorDefaults.StrokeWidth,
    gapSize: Dp = CircularProgressIndicatorDefaults.GapSize,
) {
    val coercedProgress = { progress().fastCoerceIn(0f, 1f) }
    val stroke =
        with(LocalDensity.current) { Stroke(width = strokeWidth.toPx(), cap = CircularStrokeCap) }
    ProgressIndicatorCanvas(
        modifier
            .semantics(mergeDescendants = true) {
                // Check for NaN, as the ProgressBarRangeInfo will throw an exception.
                progressBarRangeInfo =
                    ProgressBarRangeInfo(coercedProgress().takeUnless { it.isNaN() } ?: 0f, 0f..1f)
            }
            .size(CircularIndicatorDiameter),
        trackColor,
    ) { resolvedTrackColor ->
        // Start at 12 o'clock
        val startAngle = 270f
        val sweep = coercedProgress() * 360f
        val adjustedGapSize =
            if (size.height > size.width) {
                gapSize
            } else {
                gapSize + strokeWidth
            }
        val gapSizeSweep = (adjustedGapSize.value / (PI * size.width.toDp().value).toFloat()) * 360f

        drawCircularIndicator(
            startAngle + sweep + min(sweep, gapSizeSweep),
            360f - sweep - min(sweep, gapSizeSweep) * 2,
            resolvedTrackColor,
            stroke,
        )
        drawCircularIndicator(startAngle, sweep, color, stroke)
    }
}

/**
 * An indeterminate circular progress indicator that shows that a process is ongoing, without
 * indicating how far it has advanced.
 *
 * See [CircularWavyProgressIndicator] for a wavy variant.
 *
 * @sample androidx.xr.glimmer.samples.IndeterminateCircularProgressIndicatorSample
 * @param modifier the [Modifier] to be applied to this indicator
 * @param color the [Color] of the moving progress arc
 * @param trackColor the [Color] of the track behind the progress arc. If [Color.Unspecified], uses
 *   a less prominent shade of the content color provided by the nearest [surface].
 * @param strokeWidth the thickness of the progress arc and the track. The stroke is drawn inside
 *   the indicator's bounds.
 * @param gapSize the visible gap between the progress arc and the track
 */
@Composable
public fun CircularProgressIndicator(
    modifier: Modifier = Modifier,
    color: Color = CircularProgressIndicatorDefaults.color,
    trackColor: Color = Color.Unspecified,
    strokeWidth: Dp = CircularProgressIndicatorDefaults.StrokeWidth,
    gapSize: Dp = CircularProgressIndicatorDefaults.GapSize,
) {
    val stroke =
        with(LocalDensity.current) { Stroke(width = strokeWidth.toPx(), cap = CircularStrokeCap) }

    val infiniteTransition = rememberInfiniteTransition()
    // A global rotation that does a 360 degrees rotation in 6 seconds.
    val globalRotation =
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = CircularGlobalRotationDegreesTarget,
            animationSpec = circularIndeterminateGlobalRotationAnimationSpec,
        )

    // An additional rotation that moves by 90 degrees in 500ms and then rest for 1 second.
    val additionalRotation =
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = CircularAdditionalRotationDegreesTarget,
            animationSpec = circularIndeterminateRotationAnimationSpec,
        )

    // Indicator progress animation that will be changing the progress up and down as the indicator
    // rotates.
    val progressAnimation =
        infiniteTransition.animateFloat(
            initialValue = CircularIndeterminateMinProgress,
            targetValue = CircularIndeterminateMaxProgress,
            animationSpec = circularIndeterminateProgressAnimationSpec,
        )

    ProgressIndicatorCanvas(
        modifier.progressSemantics().size(CircularIndicatorDiameter),
        trackColor,
    ) { resolvedTrackColor ->
        val sweep = progressAnimation.value * 360f
        val adjustedGapSize =
            if (size.height > size.width) {
                gapSize
            } else {
                gapSize + strokeWidth
            }
        val gapSizeSweep = (adjustedGapSize.value / (PI * size.width.toDp().value).toFloat()) * 360f

        rotate(globalRotation.value + additionalRotation.value) {
            drawCircularIndicator(
                sweep + min(sweep, gapSizeSweep),
                360f - sweep - min(sweep, gapSizeSweep) * 2,
                resolvedTrackColor,
                stroke,
            )
            drawCircularIndicator(startAngle = 0f, sweep, color, stroke)
        }
    }
}

/** Contains default values used by [CircularProgressIndicator]. */
public object CircularProgressIndicatorDefaults {
    /** Default color of the progress arc. */
    public val color: Color
        @Composable get() = GlimmerTheme.colors.primary

    /** Default thickness of the progress arc and the track. */
    public val StrokeWidth: Dp = ProgressIndicatorStrokeWidth

    /** Default visible gap between the progress arc and the track. */
    public val GapSize: Dp = ProgressIndicatorGapSize
}

private fun DrawScope.drawCircularIndicator(
    startAngle: Float,
    sweep: Float,
    color: Color,
    stroke: Stroke,
) {
    // To draw this circle we need a rect with edges that line up with the midpoint of the stroke.
    // To do this we need to remove half the stroke width from the total diameter for both sides.
    val diameterOffset = stroke.width / 2
    val arcDimen = size.width - 2 * diameterOffset
    drawArc(
        color = color,
        startAngle = startAngle,
        sweepAngle = sweep,
        useCenter = false,
        topLeft = Offset(diameterOffset, diameterOffset),
        size = Size(arcDimen, arcDimen),
        style = stroke,
    )
}
