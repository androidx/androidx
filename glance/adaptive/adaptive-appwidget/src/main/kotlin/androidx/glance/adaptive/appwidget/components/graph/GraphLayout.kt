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
 * @property goalBottomInset Space between the bottom of the axis labels and that of the box holding
 *   the goal line. The box reaches half the label's height below the bars, or the bottom of the
 *   axis labels where there is less than that.
 * @property goalWeight Share of that box, less the label's height, that is under the label. It puts
 *   the center of the label, and the line, at the goal's height.
 * @property goalDashes Number of dashes in the goal line, for a backend that draws them one by one.
 */
internal class GraphLayout(
    val tiers: SizeTiers,
    val verticalInset: Dp = 0.dp,
    val barValues: List<String?> = emptyList(),
    val goalLabel: String? = null,
    val goalBottomInset: Dp = 0.dp,
    val goalWeight: Float = 0f,
    val goalDashes: Int = 0,
)
