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

package androidx.glance.adaptive.appwidget.components.graph

import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteArrangement
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteCanvas
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteColumnScope
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteOffset
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.fillMaxHeight
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.height
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.modifier.width
import androidx.compose.remote.creation.compose.shapes.RemoteCircleShape
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemotePaint
import androidx.compose.remote.creation.compose.state.RemotePaintingStyle
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.text.RemoteTextAlign
import androidx.compose.remote.creation.compose.text.RemoteTextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.glance.adaptive.appwidget.components.RemoteComposeFonts
import androidx.glance.adaptive.appwidget.components.RemoteComposePalette
import androidx.glance.adaptive.appwidget.components.RemoteVectorGlyph
import androidx.glance.adaptive.appwidget.components.SlotText
import androidx.glance.adaptive.core.slots.ChartLabel
import androidx.glance.adaptive.core.slots.Graph

/** Horizontal gap between an optional caption icon and its caption text. */
private const val CHART_CAPTION_ICON_GAP_DP = 2f

/** Minimum horizontal gap between start and end description captions. */
private const val CHART_CAPTION_GAP_DP = 4f

/**
 * Draws the graph for the hero slot — the RemoteCompose counterpart of [Graph.buildRemoteViews].
 *
 * Every column stretches across the full height of the bars row. Explicit spacer boxes separate the
 * weighted columns so every bar has the exact same width while the outer bars stay flush with the
 * container's edges. A bar fills its fraction of the vertical space above its label from the bottom
 * up, while a dotted graph draws a circular dot at the bottom of its column instead.
 *
 * @param layout This graph laid out for its slot.
 */
@RemoteComposable
@Composable
internal fun Graph.Content(layout: GraphLayout) {
    if (layout.rows != null) {
        Rows(layout, layout.rows)
        return
    }
    RemoteColumn(
        modifier = RemoteModifier.fillMaxSize().padding(vertical = layout.verticalInset.rdp),
        horizontalAlignment = RemoteAlignment.CenterHorizontally,
    ) {
        val barsModifier = RemoteModifier.weight(1f.rf).fillMaxWidth()
        if (layout.goalLabel == null) {
            Bars(layout, barsModifier)
        } else {
            RemoteBox(modifier = barsModifier) {
                Bars(layout, RemoteModifier.fillMaxSize().padding(top = layout.goalTopInset.rdp))
                GoalLine(layout.goalLabel, layout)
            }
        }

        if (hasDescription) {
            RemoteBox(
                modifier = RemoteModifier.height(GraphDefaults.captionSpacing(layout.tiers).rdp)
            )
            RemoteRow(
                modifier = RemoteModifier.fillMaxWidth(),
                verticalAlignment = RemoteAlignment.CenterVertically,
            ) {
                startLabel?.let {
                    RemoteBox(
                        modifier = RemoteModifier.weight(1f.rf),
                        contentAlignment = RemoteAlignment.CenterStart,
                    ) {
                        ChartCaption(it, RemoteComposePalette.primary)
                    }
                }
                if (startLabel != null && endLabel != null) {
                    RemoteBox(modifier = RemoteModifier.width(CHART_CAPTION_GAP_DP.rdp))
                }
                endLabel?.let {
                    RemoteBox(
                        modifier =
                            if (startLabel == null) RemoteModifier.weight(1f.rf)
                            else RemoteModifier,
                        contentAlignment = RemoteAlignment.CenterEnd,
                    ) {
                        ChartCaption(it, RemoteComposePalette.onSecondaryContainer)
                    }
                }
            }
        }
    }
}

/** Draws this graph in a narrow column: a row per bar, which runs across after its axis label. */
@RemoteComposable
@Composable
private fun Graph.Rows(layout: GraphLayout, rows: GraphRows) {
    RemoteColumn(
        modifier = RemoteModifier.fillMaxSize(),
        verticalArrangement = RemoteArrangement.Center,
    ) {
        for (index in values.indices) {
            if (index > 0) {
                RemoteBox(modifier = RemoteModifier.height(GraphDefaults.RowSpacing.rdp))
            }
            RemoteRow(
                modifier = RemoteModifier.fillMaxWidth().height(rows.height.rdp),
                verticalAlignment = RemoteAlignment.CenterVertically,
            ) {
                labelAt(index)
                    ?.takeIf { rows.labelWidth.value > 0f }
                    ?.let { label ->
                        RemoteBox(
                            modifier = RemoteModifier.width(rows.labelWidth.rdp),
                            contentAlignment = RemoteAlignment.Center,
                        ) {
                            SlotText(
                                text = label,
                                fontSize = GraphDefaults.LabelTextSize,
                                fontWeight = RemoteComposeFonts.SemiBold,
                                color = RemoteComposePalette.onSurfaceVariant,
                                modifier = RemoteModifier.fillMaxWidth(),
                                textAlign = RemoteTextAlign.Center,
                                overflow = RemoteTextOverflow.Visible,
                            )
                        }
                        RemoteBox(
                            modifier = RemoteModifier.width(GraphDefaults.RowLabelSpacing.rdp)
                        )
                    }
                RemoteBox(
                    modifier = RemoteModifier.weight(1f.rf).fillMaxHeight(),
                    contentAlignment = RemoteAlignment.CenterStart,
                ) {
                    RemoteBox(
                        modifier =
                            RemoteModifier.fillMaxWidth(rows.barFractions[index].rf)
                                .fillMaxHeight()
                                .clip(RemoteCircleShape)
                                .background(barColor(index)),
                        contentAlignment = RemoteAlignment.Center,
                    ) {
                        layout.barValues.getOrNull(index)?.let {
                            BarValue(it, barValueColor(index))
                        }
                    }
                }
            }
        }
    }
}

/** Color of the bar at [index]: the accent color when it reached its goal. */
@Composable
@ReadOnlyComposable
private fun Graph.barColor(index: Int): RemoteColor =
    if (isEmphasizedAt(index)) RemoteComposePalette.tertiary else RemoteComposePalette.primary

/** Color of the value inside the bar at [index], paired with [barColor]. */
@Composable
@ReadOnlyComposable
private fun Graph.barValueColor(index: Int): RemoteColor =
    if (isEmphasizedAt(index)) RemoteComposePalette.onTertiary else RemoteComposePalette.onPrimary

/** Draws the value in a bar. */
@RemoteComposable
@Composable
private fun BarValue(value: String, color: RemoteColor, modifier: RemoteModifier = RemoteModifier) {
    SlotText(
        text = value,
        fontSize = GraphDefaults.LabelTextSize,
        fontWeight = RemoteComposeFonts.SemiBold,
        color = color,
        modifier = modifier,
    )
}

/** Draws the columns of this graph, each a bar or dot above its axis label. */
@RemoteComposable
@Composable
private fun Graph.Bars(layout: GraphLayout, modifier: RemoteModifier) {
    val barSpacing = layout.barSpacing
    RemoteRow(modifier = modifier, verticalAlignment = RemoteAlignment.Bottom) {
        for (index in values.indices) {
            if (index > 0) {
                RemoteBox(modifier = RemoteModifier.width(barSpacing.rdp))
            }
            RemoteColumn(
                modifier = RemoteModifier.weight(1f.rf).fillMaxHeight(),
                verticalArrangement = RemoteArrangement.Bottom,
                horizontalAlignment = RemoteAlignment.CenterHorizontally,
            ) {
                GraphColumnIndicator(
                    graph = this@Bars,
                    index = index,
                    value = layout.barValues.getOrNull(index),
                )
                val label = labelAt(index)
                if (label != null) {
                    RemoteBox(
                        modifier =
                            RemoteModifier.height(GraphDefaults.labelSpacing(layout.tiers).rdp)
                    )
                    SlotText(
                        text = label,
                        fontSize = GraphDefaults.LabelTextSize,
                        fontWeight = RemoteComposeFonts.Medium,
                        color = RemoteComposePalette.onSecondaryContainer,
                        modifier = RemoteModifier.fillMaxWidth(),
                        textAlign = RemoteTextAlign.Center,
                        // A letter wider than its column is cut by the player, but not replaced by
                        // dots.
                        overflow = RemoteTextOverflow.Visible,
                    )
                }
            }
        }
    }
}

/** Draws the dashed goal line over the bars, with its [label] at the end. */
@RemoteComposable
@Composable
private fun GoalLine(label: String, layout: GraphLayout) {
    val lineColor = RemoteComposePalette.primary
    RemoteColumn(
        modifier = RemoteModifier.fillMaxSize().padding(bottom = layout.goalBottomInset.rdp)
    ) {
        if (layout.goalWeight < 1f) {
            RemoteBox(modifier = RemoteModifier.weight((1f - layout.goalWeight).rf))
        }
        RemoteBox(
            modifier = RemoteModifier.fillMaxWidth(),
            contentAlignment = RemoteAlignment.CenterEnd,
        ) {
            RemoteCanvas(
                modifier = RemoteModifier.fillMaxWidth().height(GraphDefaults.GoalLineThickness.rdp)
            ) {
                val paint = RemotePaint {
                    color = lineColor
                    style = RemotePaintingStyle.Stroke
                    strokeWidth = height
                }
                // The public API has no dashed stroke.
                val y = height / 2f.rf
                for (dash in 0 until layout.goalDashes) {
                    drawLine(
                        paint = paint,
                        start = RemoteOffset(width * (dash.toFloat() / layout.goalDashes).rf, y),
                        end = RemoteOffset(width * ((dash + 0.5f) / layout.goalDashes).rf, y),
                    )
                }
            }
            SlotText(
                text = label,
                fontSize = GraphDefaults.LabelTextSize,
                fontWeight = RemoteComposeFonts.SemiBold,
                color = RemoteComposePalette.primary,
                modifier =
                    RemoteModifier.clip(RemoteCircleShape)
                        .background(RemoteComposePalette.surfaceContainerLowest)
                        .padding(
                            horizontal = GraphDefaults.GoalLabelHorizontalPadding.rdp,
                            vertical = GraphDefaults.GoalLabelVerticalPadding.rdp,
                        ),
            )
        }
        if (layout.goalWeight > 0f) {
            RemoteBox(modifier = RemoteModifier.weight(layout.goalWeight.rf))
        }
    }
}

/** Draws one description caption ([ChartLabel]) in [textColor], with its optional leading icon. */
@RemoteComposable
@Composable
private fun ChartCaption(label: ChartLabel, textColor: RemoteColor) {
    RemoteRow(verticalAlignment = RemoteAlignment.CenterVertically) {
        label.icon?.let { iconRes ->
            RemoteVectorGlyph(
                icon = iconRes,
                size = GraphDefaults.CaptionIconSize,
                tint = RemoteComposePalette.primary,
            )
            RemoteBox(modifier = RemoteModifier.width(CHART_CAPTION_ICON_GAP_DP.rdp))
        }
        SlotText(
            text = label.text,
            fontSize = GraphDefaults.CaptionTextSize,
            fontWeight = RemoteComposeFonts.Medium,
            color = textColor,
        )
    }
}

/** Draws the bar, with [value] in it, or the dot for column [index] above any axis label. */
@RemoteComposable
@Composable
private fun RemoteColumnScope.GraphColumnIndicator(graph: Graph, index: Int, value: String?) {
    if (graph.dotted) {
        val dotColor =
            if (graph.isDotFilledAt(index)) {
                RemoteComposePalette.tertiary
            } else {
                RemoteComposePalette.dotMuted
            }
        RemoteBox(
            modifier =
                RemoteModifier.size(GraphDefaults.DotSize.rdp)
                    .clip(RemoteCircleShape)
                    .background(dotColor)
        )
    } else {
        val fillFraction = graph.fractionAt(index).coerceIn(GraphDefaults.MinBarFraction, 1f)
        RemoteBox(
            modifier = RemoteModifier.weight(1f.rf).fillMaxWidth(),
            contentAlignment = RemoteAlignment.BottomCenter,
        ) {
            RemoteBox(
                modifier =
                    RemoteModifier.fillMaxWidth()
                        .fillMaxHeight(fillFraction.rf)
                        .clip(RemoteCircleShape)
                        .background(graph.barColor(index)),
                contentAlignment = RemoteAlignment.BottomCenter,
            ) {
                if (value != null) {
                    BarValue(
                        value,
                        graph.barValueColor(index),
                        RemoteModifier.padding(bottom = GraphDefaults.ValueBottomSpacing.rdp),
                    )
                }
            }
        }
    }
}
