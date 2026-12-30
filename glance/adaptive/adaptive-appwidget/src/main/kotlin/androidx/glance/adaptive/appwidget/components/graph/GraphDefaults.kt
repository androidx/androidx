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

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isUnspecified
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.takeOrElse
import androidx.glance.adaptive.appwidget.components.estimateTextWidthDp
import androidx.glance.adaptive.core.selection.HeightTier
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.selection.WidthTier
import androidx.glance.adaptive.core.slots.Graph
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Fewest rows worth drawing, as a [Graph] needs two values. */
private const val MIN_ROWS = 2

/** Approximate descender share of a text size, placing a bar value's baseline above the bottom. */
private const val VALUE_DESCENT_RATIO = 0.2f

/** Largest share of a narrow-column bar track reserved for the zero-value circle cap. */
private const val MAX_ROW_CIRCLE_FRACTION = 0.5f

/** Design values of the [Graph] component that every backend draws it with. */
internal object GraphDefaults {

    /** Type size of the axis labels. */
    val LabelTextSize: TextUnit = 12.sp

    /** Type size of the description captions. */
    val CaptionTextSize: TextUnit = 12.sp

    /** Largest edge length of an optional icon preceding a description caption. */
    val CaptionIconSize: Dp = 16.dp

    /**
     * Floor on a bar's height fraction, so a zero value still reads as a bar rather than as missing
     * data, and `1f / fillFraction` is always a finite weight sum.
     */
    const val MinBarFraction: Float = 0.05f

    /** Least height of the bars that is still worth showing the captions under them. */
    private val MinPlotHeight: Dp = 12.dp

    /** Edge length of each dot in a dotted graph, mirrored from the RemoteViews layouts. */
    val DotSize: Dp = 12.dp

    /** Least height of the bars that still tells them apart, below which there is no graph. */
    private val MinBarsHeight: Dp = 6.dp

    /** Gap between a bar and its axis label in a card at [tiers], tighter while it is short. */
    fun labelSpacing(tiers: SizeTiers): Dp = if (tiers.height <= HeightTier.H3) 2.dp else 6.dp

    /** Gap between the axis labels and the captions in a card at [tiers], as [labelSpacing]. */
    fun captionSpacing(tiers: SizeTiers): Dp = if (tiers.height <= HeightTier.H3) 4.dp else 8.dp

    /**
     * Height left for the bars of [graph] in a hero slot [height] tall, for text lines [lineHeight]
     * tall.
     */
    fun plotHeight(graph: Graph, height: Dp, tiers: SizeTiers, lineHeight: Dp): Dp {
        var plot = height
        if (graph.labels.isNotEmpty()) plot -= labelSpacing(tiers) + lineHeight
        if (graph.hasDescription) {
            val hasIcon = graph.startLabel?.icon != null || graph.endLabel?.icon != null
            plot -=
                captionSpacing(tiers) +
                    if (hasIcon) maxOf(lineHeight, CaptionIconSize) else lineHeight
        }
        return plot
    }

    /**
     * [graph] without what a hero slot [height] tall has no room for: its captions, or in a narrow
     * column its first bars. `null` when it has no room for a graph at all.
     */
    fun fit(graph: Graph, height: Dp, tiers: SizeTiers, lineHeight: Dp): Graph? {
        if (hasRows(graph, tiers)) {
            val rows = ((height + RowSpacing) / (minRowHeight(lineHeight) + RowSpacing)).toInt()
            return if (rows < MIN_ROWS) null else graph.lastBars(rows)
        }
        if (plotHeight(graph, height, tiers, lineHeight) >= MinPlotHeight) return graph
        val bars = graph.withoutDescription()
        val minHeight = if (graph.dotted) DotSize else MinBarsHeight
        return bars.takeIf { plotHeight(it, height, tiers, lineHeight) >= minHeight }
    }

    /** Whether a card at [tiers] is too narrow for the bars of [graph] side by side. */
    private fun hasRows(graph: Graph, tiers: SizeTiers): Boolean =
        tiers.width == WidthTier.W1 && !graph.dotted

    /** Least height of a row, which holds a line of text. */
    private fun minRowHeight(lineHeight: Dp): Dp = maxOf(lineHeight, 16.dp)

    /** Lays [graph] out in a column [width] wide and [height] tall, one row per bar. */
    private fun rowLayout(
        graph: Graph,
        overlay: GraphOverlay?,
        width: Dp,
        height: Dp,
        tiers: SizeTiers,
        lineHeight: Dp,
        spToDp: (Float) -> Float,
    ): GraphLayout {
        val bars = graph.values.size
        val textSizeDp = spToDp(LabelTextSize.value)
        val labelScale = textSizeDp / LabelTextSize.value
        val rowHeight =
            minOf((height - RowSpacing * (bars - 1)) / bars, RowHeight)
                .coerceAtLeast(minRowHeight(lineHeight))
        var labelWidth = 0.dp
        for (i in graph.labels.indices) {
            labelWidth = maxOf(labelWidth, estimateTextWidthDp(graph.labels[i], textSizeDp).dp)
        }
        if (labelWidth > 0.dp) {
            labelWidth = labelWidth.coerceAtLeast(RowLabelMinWidth * labelScale)
            labelWidth = labelWidth.coerceAtMost(width / 3)
        }
        val labelSpacing = if (labelWidth > 0.dp) RowLabelSpacing else 0.dp
        val barMaxWidth = (width - labelWidth - labelSpacing).coerceAtLeast(0.dp)
        val circleFraction =
            if (barMaxWidth > 0.dp) {
                (rowHeight / barMaxWidth).coerceIn(MinBarFraction, MAX_ROW_CIRCLE_FRACTION)
            } else {
                MinBarFraction
            }
        val barFractions =
            FloatArray(bars) { circleFraction + (1f - circleFraction) * graph.fractionAt(it) }
        // On the slimmest columns only the longest bars could hold their value, so none shows one.
        val showValues = barMaxWidth >= RowValuesMinBarWidth * labelScale
        return GraphLayout(
            tiers = tiers,
            barValues =
                List(bars) { index ->
                    overlay?.barValueAt(index, bars)?.takeIf {
                        showValues &&
                            barMaxWidth * barFractions[index] >=
                                estimateTextWidthDp(it, textSizeDp).dp + RowValueSideSpacing * 2
                    }
                },
            rows = GraphRows(rowHeight, barFractions, labelWidth),
        )
    }

    /** The value of the bar at [index] of the last [bars] bars. */
    private fun GraphOverlay.barValueAt(index: Int, bars: Int): String? =
        barValues.getOrNull(barValues.size - bars + index)

    /** Height past which bars stop growing, so that the tallest card does not stretch them. */
    private val MaxPlotHeight: Dp = 160.dp

    /** Least height of the bars that a goal line, or a footer under the card, leaves readable. */
    val ComfortablePlotHeight: Dp = 56.dp

    /** Height of a row of a graph in a narrow column, which gets less where the rows do not fit. */
    private val RowHeight: Dp = 24.dp

    /** Gap between the rows of a graph in a narrow column. */
    val RowSpacing: Dp = 4.dp

    /** Gap between the axis label of a row and its bar. */
    val RowLabelSpacing: Dp = 4.dp

    /** Least width of the axis labels of the rows, for one letter. */
    private val RowLabelMinWidth: Dp = 12.dp

    /** Least gap between the value in a bar that runs across and either end of the bar. */
    private val RowValueSideSpacing: Dp = 4.dp

    /** Least width of a full bar that runs across for the bars to show their values. */
    private val RowValuesMinBarWidth: Dp = 40.dp

    /** Gap between the bottom of a bar and the value in it. */
    val ValueBottomSpacing: Dp = 6.dp

    /** Least gap between the value in a bar and the top of the bar. */
    private val ValueTopSpacing: Dp = 4.dp

    /** Least gap between the value in a bar and either side of the bar. */
    private val ValueSideSpacing: Dp = 2.dp

    /** Vertical padding of the goal line's label. */
    val GoalLabelVerticalPadding: Dp = 1.dp

    /** Horizontal padding of the goal line's label. */
    val GoalLabelHorizontalPadding: Dp = 7.dp

    /** Thickness of the goal line. */
    val GoalLineThickness: Dp = 1.5.dp

    /** Length of a dash of the goal line, and of the gap after it. */
    private val GoalDashLength: Dp = 4.dp

    /** Smallest column width kept for non-dotted bars when capping [barSpacing]. */
    private val MinBarWidth: Dp = 8.dp

    /**
     * Lays [graph] out with [overlay] in a hero slot [width] wide and [height] tall, or
     * [Dp.Unspecified] when the container has no size, in which case only the bars are drawn.
     *
     * @param lineHeight Height of a line of the axis labels.
     * @param fontScale The user's font scale, used when [spToDp] is omitted.
     * @param spToDp Converts a text size from SP to DP, reflecting non-linear font scaling.
     */
    fun layout(
        graph: Graph,
        overlay: GraphOverlay?,
        width: Dp,
        height: Dp,
        tiers: SizeTiers,
        lineHeight: Dp,
        fontScale: Float,
        spToDp: (Float) -> Float = { it * fontScale },
    ): GraphLayout {
        if (width.isUnspecified) return GraphLayout(tiers)
        if (hasRows(graph, tiers)) {
            val rowsHeight = height.takeOrElse { (RowHeight + RowSpacing) * graph.values.size }
            return rowLayout(graph, overlay, width, rowsHeight, tiers, lineHeight, spToDp)
        }
        val spacing = barSpacing(tiers, graph.values.size, graph.dotted, width)
        if (height.isUnspecified) return GraphLayout(tiers, barSpacing = spacing)
        val available = plotHeight(graph, height, tiers, lineHeight)
        val plot = minOf(available, MaxPlotHeight)
        val inset = (available - plot) / 2
        if (overlay == null || graph.dotted) return GraphLayout(tiers, inset, barSpacing = spacing)

        val halfLabel = lineHeight / 2 + GoalLabelVerticalPadding
        val axisLabels = if (graph.labels.isNotEmpty()) labelSpacing(tiers) + lineHeight else 0.dp
        val bottomInset = (axisLabels - halfLabel).coerceAtLeast(0.dp)
        val aroundLabel = axisLabels + plot - halfLabel * 2 - bottomInset
        val goalFraction = overlay.goalFraction.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
        val topInset =
            if (
                overlay.goalLabel != null &&
                    plot >= ComfortablePlotHeight &&
                    goalFraction != null &&
                    goalFraction > 0f
            ) {
                ((halfLabel - plot * (1f - goalFraction)) / goalFraction).coerceAtLeast(0.dp)
            } else {
                0.dp
            }
        val barsPlot = plot - topInset
        val showGoal =
            overlay.goalLabel != null &&
                plot >= ComfortablePlotHeight &&
                goalFraction != null &&
                aroundLabel > 0.dp &&
                barsPlot > 0.dp
        val effectivePlot = if (showGoal) barsPlot else plot

        val bars = graph.values.size
        val barWidth = (width - spacing * (bars - 1)) / bars
        val textSizeDp = spToDp(LabelTextSize.value)
        val barValues =
            List(bars) { index ->
                overlay.barValueAt(index, bars)?.takeIf {
                    val barHeight = effectivePlot * graph.fractionAt(index)
                    barHeight >= lineHeight + ValueBottomSpacing + ValueTopSpacing &&
                        valueChordWidth(barWidth.value, barHeight.value, textSizeDp) >=
                            estimateTextWidthDp(it, textSizeDp) + ValueSideSpacing.value * 2
                }
            }
        if (!showGoal) {
            return GraphLayout(tiers, inset, barValues, barSpacing = spacing)
        }
        // The center of the label is at the goal's height, and the space around it shares the rest.
        val underLabel = axisLabels + barsPlot * goalFraction!! - halfLabel - bottomInset
        return GraphLayout(
            tiers = tiers,
            verticalInset = inset,
            barValues = barValues,
            goalLabel = overlay.goalLabel,
            goalTopInset = topInset,
            goalBottomInset = bottomInset,
            goalWeight = (underLabel / aroundLabel).coerceIn(0f, 1f),
            goalDashes = (width / (GoalDashLength * 2)).roundToInt(),
            barSpacing = spacing,
        )
    }

    /** Horizontal chord across a pill bar's bottom cap at the baseline of an in-bar value. */
    private fun valueChordWidth(barWidthDp: Float, barHeightDp: Float, textSizeDp: Float): Float {
        val radius = minOf(barWidthDp, barHeightDp) / 2f
        if (radius <= 0f) return 0f
        val baselineY = ValueBottomSpacing.value + textSizeDp * VALUE_DESCENT_RATIO
        if (baselineY >= radius) return barWidthDp
        val dy = radius - baselineY
        return 2f * sqrt(radius * radius - dy * dy)
    }

    /**
     * Horizontal gap between the bars of a graph in a card at [tiers], which leaves the design's 24
     * dp wide bars at W2 and 36 dp above for the bar counts Track shows, while shrinking when
     * [barCount] or [dotted] needs more room inside [width].
     */
    fun barSpacing(
        tiers: SizeTiers,
        barCount: Int = 0,
        dotted: Boolean = false,
        width: Dp = Dp.Unspecified,
    ): Dp {
        val preferred =
            when {
                barCount > 5 -> 12.dp
                tiers.width == WidthTier.W1 || tiers.width == WidthTier.W2 ->
                    if (barCount > 4) 15.dp else 18.dp
                tiers.width == WidthTier.W3 -> 15.dp
                else -> 12.dp
            }
        if (width.isUnspecified || barCount <= 1) return preferred
        val minColumn = if (dotted) DotSize else MinBarWidth
        val maxSpacing = ((width - minColumn * barCount) / (barCount - 1)).coerceAtLeast(0.dp)
        return minOf(preferred, maxSpacing)
    }
}
