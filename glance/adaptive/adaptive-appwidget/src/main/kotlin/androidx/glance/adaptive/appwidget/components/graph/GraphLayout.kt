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

import androidx.collection.MutableFloatList
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.slots.Graph

/**
 * What the design draws over the bars of a [Graph] that the slot component has no field for.
 *
 * @property barValues A short value for each bar, or `null` for a bar without one.
 * @property goalLabel Label of the goal line, or `null` for no line.
 * @property goalFraction Height of the goal line, as a fraction of a full bar.
 */
internal class GraphOverlay(
    val barValues: List<String?> = emptyList(),
    val goalLabel: String? = null,
    val goalFraction: Float = 1f,
)

/**
 * A [Graph] laid out for its hero slot (see [GraphDefaults.layout]): everything a backend needs to
 * draw it besides the graph itself.
 *
 * @property tiers Size tiers of the card, which decide the gaps.
 * @property verticalInset Space above and below the graph, for bars that stop growing in a very
 *   tall slot.
 * @property barValues The value drawn in each bar, or `null` where it has no room.
 * @property goalLabel Label of the goal line, or `null` when it is hidden.
 * @property goalTopInset Space reserved above the bars when a high goal line's label pill extends
 *   past the top of the bars, keeping the dashed line aligned with the goal fraction.
 * @property goalBottomInset Space between the bottom of the axis labels and that of the box holding
 *   the goal line. The box reaches half the label's height below the bars, or the bottom of the
 *   axis labels where there is less than that.
 * @property goalWeight Share of that box, less the label's height, that is under the label. It puts
 *   the center of the label, and the line, at the goal's height.
 * @property goalDashes Number of dashes in the goal line, for a backend that draws them one by one.
 * @property barSpacing Horizontal gap between adjacent vertical bar or dot columns.
 * @property rows Sizes of the rows of a graph whose bars run across, or `null` when they stand up.
 */
internal class GraphLayout(
    val tiers: SizeTiers,
    val verticalInset: Dp = 0.dp,
    val barValues: List<String?> = emptyList(),
    val goalLabel: String? = null,
    val goalTopInset: Dp = 0.dp,
    val goalBottomInset: Dp = 0.dp,
    val goalWeight: Float = 0f,
    val goalDashes: Int = 0,
    val barSpacing: Dp = GraphDefaults.barSpacing(tiers),
    val rows: GraphRows? = null,
)

/**
 * Sizes of a [Graph] in a narrow column, which draws one row per bar.
 *
 * @property height Height of a row, and of its bar.
 * @property barFractions Length of each bar, as a fraction of a full one. It runs from a circle for
 *   zero to a full bar, so that short bars can still be told apart where a circle is a large part
 *   of the width.
 * @property labelWidth Width of the axis labels before the bars, alike for all so that the bars
 *   start together, or `0` when there are none.
 */
internal class GraphRows(val height: Dp, val barFractions: FloatArray, val labelWidth: Dp)

/** This graph with only its last [count] bars, keeping its captions. */
internal fun Graph.lastBars(count: Int): Graph {
    val first = values.size - count
    if (first <= 0) return this
    var hasLabel = false
    if (labels.isNotEmpty()) {
        for (i in 0 until count) {
            if (labels[first + i].isNotBlank()) {
                hasLabel = true
                break
            }
        }
    }
    val slicedLabels = if (hasLabel) List(count) { labels[first + it] } else emptyList()
    return Graph(
        values =
            MutableFloatList(count).apply {
                for (i in first until this@lastBars.values.size) add(this@lastBars.values[i])
            },
        labels = slicedLabels,
        goal = goal,
        emphasized = emphasized?.copyOfRange(first, values.size),
        dotted = dotted,
        startLabel = startLabel,
        endLabel = endLabel,
    )
}
