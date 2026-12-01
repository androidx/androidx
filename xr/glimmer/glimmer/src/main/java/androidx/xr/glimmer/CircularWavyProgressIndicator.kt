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

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.xr.glimmer.internal.progressindicator.CircularIndicatorDiameter
import androidx.xr.glimmer.internal.progressindicator.CircularStrokeCap
import androidx.xr.glimmer.internal.progressindicator.IndicatorAmplitude
import androidx.xr.glimmer.internal.progressindicator.ProgressIndicatorGapSize
import androidx.xr.glimmer.internal.progressindicator.ProgressIndicatorStrokeWidth
import androidx.xr.glimmer.internal.progressindicator.circularWavyProgressIndicator

/**
 * A determinate wavy circular progress indicator that shows how far a process has advanced.
 *
 * The progress arc follows a wave that moves by one [wavelength] per second, while the track stays
 * circular. The wave scales with the indicator's size and flattens when the progress is close to
 * empty or full. There is no animation between [progress] values; animate the value before passing
 * it in if needed.
 *
 * See [CircularProgressIndicator] for a non-wavy variant.
 *
 * @sample androidx.xr.glimmer.samples.CircularWavyProgressIndicatorSample
 * @param progress the progress of this indicator, where 0.0 represents no progress and 1.0
 *   represents full progress. Values outside of this range are coerced into the range. Return a
 *   non-finite value, such as [Float.NaN], while the progress is unknown to show an indeterminate
 *   indicator.
 * @param modifier the [Modifier] to be applied to this indicator
 * @param color the [Color] of the progress arc
 * @param trackColor the [Color] of the track that the progress arc hasn't reached yet. If
 *   [Color.Unspecified], uses a less prominent shade of the content color provided by the nearest
 *   [surface].
 * @param strokeWidth the thickness of the progress arc and the track. The stroke is drawn inside
 *   the indicator's bounds.
 * @param gapSize the visible gap between the progress arc and the track
 * @param wavelength the length of one wave. It's adjusted slightly so that a whole number of waves
 *   fits around the circle.
 */
@Composable
public fun CircularWavyProgressIndicator(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    color: Color = CircularWavyProgressIndicatorDefaults.color,
    trackColor: Color = Color.Unspecified,
    strokeWidth: Dp = CircularWavyProgressIndicatorDefaults.StrokeWidth,
    gapSize: Dp = CircularWavyProgressIndicatorDefaults.GapSize,
    wavelength: Dp = CircularWavyProgressIndicatorDefaults.Wavelength,
) {
    val stroke =
        with(LocalDensity.current) { Stroke(width = strokeWidth.toPx(), cap = CircularStrokeCap) }
    Spacer(
        modifier =
            modifier
                .semantics(mergeDescendants = true) {
                    val currentProgress = progress()
                    progressBarRangeInfo =
                        if (!currentProgress.isFinite()) {
                            ProgressBarRangeInfo.Indeterminate
                        } else {
                            ProgressBarRangeInfo(currentProgress.fastCoerceIn(0f, 1f), 0f..1f)
                        }
                }
                .size(CircularIndicatorDiameter)
                .circularWavyProgressIndicator(
                    progress = progress,
                    color = color,
                    trackColor = trackColor,
                    stroke = stroke,
                    trackStroke = stroke,
                    gapSize = gapSize,
                    amplitude = IndicatorAmplitude,
                    wavelength = wavelength,
                    waveSpeed = wavelength, // Match to 1 wavelength per second
                )
    )
}

/**
 * An indeterminate wavy circular progress indicator that shows that a process is ongoing, without
 * indicating how far it has advanced.
 *
 * The progress arc follows a wave that moves by one [wavelength] per second, while the track stays
 * circular. The wave scales with the indicator's size.
 *
 * See [CircularProgressIndicator] for a non-wavy variant.
 *
 * @sample androidx.xr.glimmer.samples.IndeterminateCircularWavyProgressIndicatorSample
 * @param modifier the [Modifier] to be applied to this indicator
 * @param color the [Color] of the moving progress arc
 * @param trackColor the [Color] of the track behind the progress arc. If [Color.Unspecified], uses
 *   a less prominent shade of the content color provided by the nearest [surface].
 * @param strokeWidth the thickness of the progress arc and the track. The stroke is drawn inside
 *   the indicator's bounds.
 * @param gapSize the visible gap between the progress arc and the track
 * @param wavelength the length of one wave. It's adjusted slightly so that a whole number of waves
 *   fits around the circle.
 */
@Composable
public fun CircularWavyProgressIndicator(
    modifier: Modifier = Modifier,
    color: Color = CircularWavyProgressIndicatorDefaults.color,
    trackColor: Color = Color.Unspecified,
    strokeWidth: Dp = CircularWavyProgressIndicatorDefaults.StrokeWidth,
    gapSize: Dp = CircularWavyProgressIndicatorDefaults.GapSize,
    wavelength: Dp = CircularWavyProgressIndicatorDefaults.Wavelength,
) {
    val stroke =
        with(LocalDensity.current) { Stroke(width = strokeWidth.toPx(), cap = CircularStrokeCap) }
    Spacer(
        modifier =
            modifier
                .progressSemantics()
                .size(CircularIndicatorDiameter)
                .circularWavyProgressIndicator(
                    progress = { Float.NaN },
                    color = color,
                    trackColor = trackColor,
                    stroke = stroke,
                    trackStroke = stroke,
                    gapSize = gapSize,
                    amplitude = { 1f },
                    wavelength = wavelength,
                    waveSpeed = wavelength, // Match to 1 wavelength per second
                )
    )
}

/** Contains default values used by [CircularWavyProgressIndicator]. */
public object CircularWavyProgressIndicatorDefaults {
    /** Default color of the progress arc. */
    public val color: Color
        @Composable get() = CircularProgressIndicatorDefaults.color

    /** Default thickness of the progress arc and the track. */
    public val StrokeWidth: Dp = ProgressIndicatorStrokeWidth

    /** Default visible gap between the progress arc and the track. */
    public val GapSize: Dp = ProgressIndicatorGapSize

    /** Default length of one wave. */
    public val Wavelength: Dp = 15.dp
}
