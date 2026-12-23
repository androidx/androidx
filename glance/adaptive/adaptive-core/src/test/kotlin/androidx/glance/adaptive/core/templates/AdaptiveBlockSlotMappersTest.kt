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

import androidx.collection.emptyIntList
import androidx.collection.intListOf
import androidx.glance.adaptive.core.slots.Badge
import androidx.glance.adaptive.core.slots.ChartLabel as SlotChartLabel
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.Ring
import androidx.glance.adaptive.core.slots.TemplateText
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class AdaptiveBlockSlotMappersTest {

    private class UnknownVisual : AdaptiveVisual()

    private class UnknownChart : AdaptiveChart()

    @Test
    fun toSlotText_forwardsTextAndRedactedText() {
        assertThat(AdaptiveText("Steps").toSlotText()).isEqualTo(TemplateText("Steps"))
        assertThat(AdaptiveText("11,056", "--").toSlotText())
            .isEqualTo(TemplateText("11,056", sensitiveReplacement = "--"))
    }

    @Test
    fun toSlotBadge_forwardsLabelOutlineColorAndDotColors() {
        assertThat(AdaptiveStatusTag("Z2").toSlotBadge())
            .isEqualTo(Badge("Z2", outlineColor = null, dotColors = emptyIntList()))

        val outline = 0xFF112233.toInt()
        val dots = intListOf(0xFFAA0000.toInt(), 0xFF00AA00.toInt())
        assertThat(AdaptiveStatusTag("Z2", outlineColor = outline, dotColors = dots).toSlotBadge())
            .isEqualTo(Badge("Z2", outlineColor = outline, dotColors = dots))
    }

    @Test
    fun toSlotIcon_mapsToUncontainedIconWithoutDescription() {
        val icon = AdaptiveIcon.fromResource(42).toSlotIcon()
        assertThat(icon).isEqualTo(Icon(icon = 42, contentDescription = null, contained = false))
    }

    @Test
    fun toSlotRing_clampsOverflowProgressAndPreservesRawBlockValue() {
        val icon = AdaptiveIcon.fromResource(7)
        assertThat(ProgressRing(0f).toSlotRing()).isEqualTo(Ring(0f, null))
        assertThat(ProgressRing(0.55f, icon).toSlotRing()).isEqualTo(Ring(0.55f, 7))
        assertThat(ProgressRing(1f).toSlotRing()).isEqualTo(Ring(1f, null))

        val overflow = ProgressRing(1.25f, icon)
        assertThat(overflow.toSlotRing()).isEqualTo(Ring(1.0f, 7))
        assertThat(overflow.progress).isEqualTo(1.25f)
    }

    @Test
    fun toSlotChartLabel_forwardsTextIconAndRedactedText() {
        assertThat(ChartLabel(AdaptiveText("7 Day Avg")).toSlotChartLabel())
            .isEqualTo(SlotChartLabel("7 Day Avg", icon = null, sensitiveReplacement = null))
        assertThat(
                ChartLabel(AdaptiveText("13,843", "--"), AdaptiveIcon.fromResource(9))
                    .toSlotChartLabel()
            )
            .isEqualTo(SlotChartLabel("13,843", icon = 9, sensitiveReplacement = "--"))
    }

    @Test
    fun toSlotGraph_preservesValuesSparseLabelsEmphasisGoalAndCaptions() {
        val chart =
            BarChart(
                bars =
                    listOf(
                        ChartBar(0.4f, "M"),
                        ChartBar(0.8f, isEmphasized = true),
                        ChartBar(0.6f, "W"),
                    ),
                startLabel = ChartLabel(AdaptiveText("7 Day Avg", "Avg")),
                endLabel = ChartLabel(AdaptiveText("13,843", "--"), AdaptiveIcon.fromResource(5)),
            )

        val graph = chart.toSlotGraph()
        assertThat(graph.values.size).isEqualTo(3)
        assertThat(graph.goal).isEqualTo(1.0f)
        assertThat(graph.fractionAt(0)).isWithin(1e-6f).of(0.4f)
        assertThat(graph.fractionAt(1)).isWithin(1e-6f).of(0.8f)
        assertThat(graph.fractionAt(2)).isWithin(1e-6f).of(0.6f)
        assertThat(graph.labels).containsExactly("M", "", "W").inOrder()
        assertThat(graph.isEmphasizedAt(0)).isFalse()
        assertThat(graph.isEmphasizedAt(1)).isTrue()
        assertThat(graph.isEmphasizedAt(2)).isFalse()
        assertThat(graph.startLabel).isEqualTo(SlotChartLabel("7 Day Avg", null, "Avg"))
        assertThat(graph.endLabel).isEqualTo(SlotChartLabel("13,843", 5, "--"))

        val unlabeled = BarChart(listOf(ChartBar(0.2f), ChartBar(0.5f))).toSlotGraph()
        assertThat(unlabeled.labels).isEmpty()
        assertThat(unlabeled.startLabel).isNull()
        assertThat(unlabeled.endLabel).isNull()
    }

    @Test
    fun polymorphicMappers_dispatchKnownTypesAndReturnNullForUnsupported() {
        assertThat(ProgressRing(0.5f).toSlotLeading()).isEqualTo(Ring(0.5f))
        assertThat(AdaptiveIcon.fromResource(3).toSlotLeading()).isEqualTo(Icon(3))
        assertThat(UnknownVisual().toSlotLeading()).isNull()

        val chart = BarChart(listOf(ChartBar(0.2f), ChartBar(0.8f)))
        assertThat(chart.toSlotHero()).isEqualTo(chart.toSlotGraph())
        assertThat(UnknownChart().toSlotHero()).isNull()

        assertThat(AdaptiveText("55%").toSlotSupporting()).isEqualTo(TemplateText("55%"))
        assertThat(AdaptiveStatusTag("Z2").toSlotSupporting()).isEqualTo(Badge("Z2"))
        assertThat(AdaptiveIcon.fromResource(3).toSlotSupporting()).isNull()
        assertThat(ProgressRing(0.5f).toSlotSupporting()).isNull()
        assertThat(chart.toSlotSupporting()).isNull()
    }
}
