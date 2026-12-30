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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.adaptive.core.selection.HeightTier
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.selection.WidthTier
import androidx.glance.adaptive.core.slots.Graph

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
     * [graph] without its captions when a hero slot [height] tall has no room for them, or `null`
     * when it has none for the bars either.
     */
    fun fit(graph: Graph, height: Dp, tiers: SizeTiers, lineHeight: Dp): Graph? {
        if (plotHeight(graph, height, tiers, lineHeight) >= MinPlotHeight) return graph
        val bars = graph.withoutDescription()
        val minHeight = if (graph.dotted) DotSize else MinBarsHeight
        return bars.takeIf { plotHeight(it, height, tiers, lineHeight) >= minHeight }
    }

    /**
     * Horizontal gap between the bars of a graph in a card at [tiers], which leaves the design's 24
     * dp wide bars at W2 and 36 dp above, for the number of bars it shows at each width.
     */
    fun barSpacing(tiers: SizeTiers): Dp =
        when (tiers.width) {
            WidthTier.W1,
            WidthTier.W2 -> 18.dp
            WidthTier.W3 -> 15.dp
            WidthTier.W4 -> 12.dp
        }
}
