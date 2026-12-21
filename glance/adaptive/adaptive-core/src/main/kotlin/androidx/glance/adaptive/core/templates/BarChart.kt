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

package androidx.glance.adaptive.core.templates

import androidx.annotation.RestrictTo
import androidx.annotation.Size
import androidx.glance.adaptive.core.slots.MIN_GRAPH_VALUES

/**
 * Shows ordered [ChartBar] columns with optional leading and trailing summary captions.
 *
 * Axis labels on [ChartBar] entries are optional; when only some bars set [ChartBar.label],
 * unlabeled columns keep empty label space so labels stay aligned.
 *
 * @param bars ordered list of at least 2 [ChartBar] columns, from leading to trailing
 * @property startLabel optional leading [ChartLabel] in the summary row beneath the bars
 * @property endLabel optional trailing [ChartLabel] in the summary row beneath the bars
 * @throws IllegalArgumentException if [bars] contains fewer than 2 entries
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class BarChart(
    @Size(min = MIN_GRAPH_VALUES.toLong()) bars: List<ChartBar>,
    public val startLabel: ChartLabel? = null,
    public val endLabel: ChartLabel? = null,
) : AdaptiveChart() {
    /** Ordered list of at least 2 [ChartBar] columns, defensively copied. */
    @get:Size(min = MIN_GRAPH_VALUES.toLong()) public val bars: List<ChartBar> = bars.toList()

    init {
        require(this.bars.size >= MIN_GRAPH_VALUES) {
            "A bar chart needs at least $MIN_GRAPH_VALUES bars, had ${this.bars.size}."
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BarChart) return false
        return bars == other.bars && startLabel == other.startLabel && endLabel == other.endLabel
    }

    override fun hashCode(): Int {
        var result = bars.hashCode()
        result = 31 * result + (startLabel?.hashCode() ?: 0)
        result = 31 * result + (endLabel?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "BarChart(bars=$bars, startLabel=$startLabel, endLabel=$endLabel)"
}
