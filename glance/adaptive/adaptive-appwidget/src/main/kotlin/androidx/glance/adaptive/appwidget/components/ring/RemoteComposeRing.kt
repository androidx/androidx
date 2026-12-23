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

import androidx.annotation.FloatRange
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteCanvas
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteOffset
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.modifier.widthIn
import androidx.compose.remote.creation.compose.shapes.RemoteCircleShape
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemotePaint
import androidx.compose.remote.creation.compose.state.RemotePaintingStyle
import androidx.compose.remote.creation.compose.state.RemoteStrokeCap
import androidx.compose.remote.creation.compose.state.max
import androidx.compose.remote.creation.compose.state.min
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.adaptive.appwidget.components.RemoteComposeFonts
import androidx.glance.adaptive.appwidget.components.RemoteComposePalette
import androidx.glance.adaptive.appwidget.components.RemoteVectorGlyph
import androidx.glance.adaptive.appwidget.components.SlotText
import androidx.glance.adaptive.appwidget.components.WideEmphasizedFont
import androidx.glance.adaptive.appwidget.components.dpToSp
import androidx.glance.adaptive.appwidget.components.fitMetric
import androidx.glance.adaptive.core.slots.ContainedRing
import androidx.glance.adaptive.core.slots.Ring

/** 12 o'clock, the angle progress starts from. Canvas angles are measured from 3 o'clock. */
private const val RING_START_ANGLE_DEGREES = -90f

/** Sweep of a full turn, in degrees. */
private const val FULL_SWEEP_DEGREES = 360f

/**
 * Draws the ring for the leading slot, [size] across.
 *
 * @param size Edge length the matrix gives the ring.
 */
@RemoteComposable
@Composable
internal fun Ring.Content(size: Dp) {
    RemoteBox(
        modifier = RemoteModifier.size(size.rdp),
        contentAlignment = RemoteAlignment.Center,
    ) {
        ProgressRingCanvas(
            progress = progress,
            size = size,
            strokeRatio = RingDefaults.StrokeRatio,
            trackColor = RemoteComposePalette.ringTrack,
            containerColor = RemoteComposePalette.secondaryContainer,
        )
        icon?.let { iconRes ->
            RemoteVectorGlyph(
                icon = iconRes,
                size = (size.value * RingDefaults.IconRatio).dp,
                tint = RemoteComposePalette.primary,
            )
        }
    }
}

/**
 * Draws the ring for the bulb slot, in a circle [containerSize] across.
 *
 * The circle is drawn by the component rather than by rounding the widget's own bounds: an oblong
 * box rounded to half its shorter axis keeps a flat run along its longer one, which reads as a
 * circle with its top and bottom sliced off.
 *
 * @param containerSize Diameter of the circle the bulb gives the ring.
 */
@RemoteComposable
@Composable
internal fun ContainedRing.Content(containerSize: Dp) {
    val geometry = RingDefaults.containedRingGeometry(containerSize)
    val metrics = LocalResources.current.displayMetrics
    RemoteBox(
        modifier =
            RemoteModifier.size(containerSize.rdp)
                .clip(RemoteCircleShape)
                .background(RemoteComposePalette.widgetBackground),
        contentAlignment = RemoteAlignment.Center,
    ) {
        ProgressRingCanvas(
            progress = progress,
            size = geometry.ringSize,
            strokeRatio = RingDefaults.ContainedStrokeRatio,
            trackColor = RemoteComposePalette.outlineVariant,
            containerColor = RemoteComposePalette.widgetBackground,
            gapDegrees = RingDefaults.ContainedGapDegrees,
        )
        // The glyph sits over the end of the value.
        RemoteColumn(horizontalAlignment = RemoteAlignment.End) {
            icon?.let { iconRes ->
                RemoteVectorGlyph(
                    icon = iconRes,
                    size = geometry.glyphSize,
                    tint = RemoteComposePalette.primary,
                )
            }
            val font = WideEmphasizedFont.forRemoteCompose()
            val room = geometry.valueMaxWidth.value
            val text = fitMetric(value, room, geometry.fontSize.value)
            val glyphSizeDp = if (icon != null) geometry.glyphSize.value else 0f
            val textSizeDp =
                font.fitTextSizeDp(
                    text = text,
                    fontSize = geometry.fontSize,
                    maxWidthDp = room,
                    glyphSizeDp = glyphSizeDp,
                    maxDiagonalDp = geometry.contentDiameter.value,
                    metrics = metrics,
                )
            // Centers a value narrower than the glyph below it.
            RemoteBox(
                modifier = RemoteModifier.widthIn(min = glyphSizeDp.dp.rdp),
                contentAlignment = RemoteAlignment.Center,
            ) {
                SlotText(
                    text = text,
                    fontSize = dpToSp(textSizeDp, metrics).sp,
                    fontWeight = RemoteComposeFonts.Black,
                    color = RemoteComposePalette.primary,
                    modifier = RemoteModifier.widthIn(max = geometry.valueEllipsisWidth.rdp),
                    style = font.remoteTextStyle(),
                )
            }
        }
    }
}

/**
 * Draws the circular fill, track ring and round-capped progress arc natively on a [RemoteCanvas].
 */
@RemoteComposable
@Composable
private fun ProgressRingCanvas(
    @FloatRange(from = 0.0, to = 1.0) progress: Float?,
    size: Dp,
    strokeRatio: Float,
    trackColor: RemoteColor,
    containerColor: RemoteColor,
    gapDegrees: Float = 0f,
) {
    val progressSweep = (progress ?: 0f).coerceIn(0f, 1f) * FULL_SWEEP_DEGREES
    val trackSweep = RingDefaults.trackSweep(progressSweep, gapDegrees)
    val primaryColor = RemoteComposePalette.primary
    RemoteCanvas(modifier = RemoteModifier.size(size.rdp)) {
        val diameter = min(width, height)
        val strokePx = max(diameter * strokeRatio.rf, 1f.rf)
        val fillRadius = max(diameter / 2f.rf - strokePx, 0f.rf)
        drawCircle(
            paint = RemotePaint { color = containerColor },
            radius = fillRadius,
            center = center,
        )

        val arcDiameter = max(diameter - strokePx, 0f.rf)
        val arcTopLeft = RemoteOffset((width - arcDiameter) / 2f.rf, (height - arcDiameter) / 2f.rf)
        val arcSize = RemoteSize(arcDiameter, arcDiameter)
        if (trackSweep > 0f) {
            drawArc(
                paint =
                    RemotePaint {
                        color = trackColor
                        style = RemotePaintingStyle.Stroke
                        strokeCap = RemoteStrokeCap.Round
                        strokeWidth = strokePx
                    },
                startAngle =
                    (RING_START_ANGLE_DEGREES -
                            RingDefaults.trackGap(progressSweep, gapDegrees) -
                            trackSweep)
                        .rf,
                sweepAngle = trackSweep.rf,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
            )
        }
        if (progressSweep > 0f) {
            drawArc(
                paint =
                    RemotePaint {
                        color = primaryColor
                        style = RemotePaintingStyle.Stroke
                        strokeCap = RemoteStrokeCap.Round
                        strokeWidth = strokePx
                    },
                startAngle = RING_START_ANGLE_DEGREES.rf,
                sweepAngle = progressSweep.rf,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
            )
        }
    }
}
