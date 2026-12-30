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

import androidx.collection.floatListOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.core.selection.HeightTier
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.selection.WidthTier
import androidx.glance.adaptive.core.slots.ChartLabel
import androidx.glance.adaptive.core.slots.Graph
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class GraphDefaultsTest {

    private val week = Graph(floatListOf(0.2f, 0.45f, 0.65f, 1f, 0.3f, 0.8f, 0.9f))
    private val w4h5 = SizeTiers(WidthTier.W4, HeightTier.H5)

    private fun layout(heightDp: Int, fontScale: Float = 1f): GraphLayout =
        GraphDefaults.layout(
            graph = week,
            overlay =
                GraphOverlay(
                    barValues = listOf("4K", "7K", "9K", "12K", "5K", "10K", "14K"),
                    goalLabel = "10K GOAL",
                    goalFraction = 0.8f,
                ),
            width = 328.dp,
            height = heightDp.dp,
            tiers = w4h5,
            lineHeight = 15.dp * fontScale,
            fontScale = fontScale,
        )

    @Test
    fun narrowColumn_keepsTheValuesWithTheirBars() {
        val lastBars = week.lastBars(4)
        val layout =
            GraphDefaults.layout(
                graph = lastBars,
                overlay = GraphOverlay(listOf("4K", "7K", "9K", "12K", "5K", "10K", "14K")),
                width = 72.dp,
                height = 108.dp,
                tiers = SizeTiers(WidthTier.W1, HeightTier.H5),
                lineHeight = 15.dp,
                fontScale = 1f,
            )
        assertThat(layout.barValues).containsExactly("12K", "5K", "10K", "14K").inOrder()
    }

    @Test
    fun layout_showsOnlyTheValuesThatFitTheirBars() {
        assertThat(layout(heightDp = 100).barValues)
            .containsExactly(null, "7K", "9K", "12K", "5K", "10K", "14K")
            .inOrder()
        assertThat(layout(heightDp = 40).barValues.filterNotNull())
            .containsExactly("9K", "12K", "10K", "14K")
        // Wider than their bars at twice the size.
        assertThat(layout(heightDp = 100, fontScale = 2f).barValues).doesNotContain("12K")
        // Four-character values clip against the circular bottom cap of a 36 dp pill bar.
        val wideValueLayout =
            GraphDefaults.layout(
                graph = week,
                overlay = GraphOverlay(List(7) { "100K" }),
                width = 328.dp,
                height = 120.dp,
                tiers = w4h5,
                lineHeight = 15.dp,
                fontScale = 1f,
            )
        assertThat(wideValueLayout.barValues.filterNotNull()).isEmpty()
    }

    @Test
    fun layout_hidesTheGoalLineOverShortBars() {
        assertThat(layout(heightDp = 56).goalLabel).isEqualTo("10K GOAL")
        assertThat(layout(heightDp = 55).goalLabel).isNull()
    }

    @Test
    fun layout_centersTheGoalLabelAtTheGoalsHeight() {
        val lineHeight = 15f
        val halfLabel = lineHeight / 2 + 1f
        for (labels in listOf(emptyList(), List(7) { "M" })) {
            val axisLabels = if (labels.isEmpty()) 0f else 6f + lineHeight
            for (goal in listOf(0f, 0.3f, 0.5f, 0.8f, 0.95f, 1f)) {
                val layout =
                    GraphDefaults.layout(
                        graph = Graph(week.values, labels),
                        overlay = GraphOverlay(goalLabel = "10K GOAL", goalFraction = goal),
                        width = 328.dp,
                        height = (100f + axisLabels).dp,
                        tiers = w4h5,
                        lineHeight = lineHeight.dp,
                        fontScale = 1f,
                    )
                val inset = layout.goalBottomInset.value
                val topInset = layout.goalTopInset.value
                val aroundLabel = 100f + axisLabels - inset - 2 * halfLabel
                val center = inset + layout.goalWeight * aroundLabel + halfLabel
                val barsPlot = 100f - topInset
                if (goal == 0f && axisLabels < halfLabel) {
                    assertThat(layout.goalWeight).isEqualTo(0f)
                } else {
                    assertThat(center - axisLabels).isWithin(0.1f).of(barsPlot * goal)
                }
            }
        }
    }

    @Test
    fun layout_hidesTheGoalLineWhenFractionIsNonFiniteOrLabelFillsPlot() {
        for (goal in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            val layout =
                GraphDefaults.layout(
                    graph = week,
                    overlay = GraphOverlay(goalLabel = "10K GOAL", goalFraction = goal),
                    width = 328.dp,
                    height = 100.dp,
                    tiers = w4h5,
                    lineHeight = 15.dp,
                    fontScale = 1f,
                )
            assertThat(layout.goalLabel).isNull()
        }
        val oversizedLabel =
            GraphDefaults.layout(
                graph = week,
                overlay = GraphOverlay(goalLabel = "10K GOAL", goalFraction = 0.5f),
                width = 328.dp,
                height = 60.dp,
                tiers = w4h5,
                lineHeight = 58.dp,
                fontScale = 1f,
            )
        assertThat(oversizedLabel.goalLabel).isNull()
    }

    @Test
    fun layout_withUnspecifiedWidth_returnsDefaultLayout() {
        val narrow =
            GraphDefaults.layout(
                graph = week,
                overlay = GraphOverlay(List(7) { "10K" }, "10K GOAL"),
                width = Dp.Unspecified,
                height = 192.dp,
                tiers = SizeTiers(WidthTier.W1, HeightTier.H5),
                lineHeight = 15.dp,
                fontScale = 1f,
            )
        assertThat(narrow.rows).isNull()
        assertThat(narrow.barValues).isEmpty()
        assertThat(narrow.goalLabel).isNull()
    }

    @Test
    fun lastBars_collapsesBlankRemainingLabelsToEmpty() {
        val labeledPrefix =
            Graph(
                values = floatListOf(1f, 2f, 3f, 4f),
                labels = listOf("M", "T", "", " "),
                startLabel = ChartLabel("7 Day Avg"),
            )
        val sliced = labeledPrefix.lastBars(2)
        assertThat(sliced.labels).isEmpty()
        assertThat(sliced.startLabel?.text).isEqualTo("7 Day Avg")
    }

    @Test
    fun layout_stopsTheBarsFromGrowing() {
        assertThat(layout(heightDp = 160).verticalInset).isEqualTo(0.dp)
        assertThat(layout(heightDp = 200).verticalInset).isEqualTo(20.dp)
    }

    @Test
    fun fit_leavesOutWhatHasNoRoom() {
        val h3 = SizeTiers(WidthTier.W2, HeightTier.H3)
        fun fit(heightDp: Int, dotted: Boolean = false, icon: Int? = null) =
            GraphDefaults.fit(
                Graph(
                    values = floatListOf(1f, 2f),
                    labels = listOf("M", "T"),
                    dotted = dotted,
                    startLabel = ChartLabel("7 Day Avg", icon),
                ),
                heightDp.dp,
                h3,
                lineHeight = 15.dp,
            )

        // 12 dp of bars, then 2 + 15 dp of axis labels and 4 + 15 dp of captions.
        assertThat(fit(48)?.hasDescription).isTrue()
        assertThat(fit(47)?.hasDescription).isFalse()
        // A 16 dp icon is taller than its caption.
        assertThat(fit(48, icon = 1)?.hasDescription).isFalse()
        assertThat(fit(23)).isNotNull()
        assertThat(fit(22)).isNull()
        // A dot cannot be shorter than 12 dp.
        assertThat(fit(29, dotted = true)).isNotNull()
        assertThat(fit(28, dotted = true)).isNull()
    }

    @Test
    fun narrowColumn_drawsARowPerBarThatFits() {
        val w1h5 = SizeTiers(WidthTier.W1, HeightTier.H5)
        fun rows(heightDp: Int) = GraphDefaults.fit(week, heightDp.dp, w1h5, 15.dp)

        assertThat(rows(192)?.values?.size).isEqualTo(7)
        // Seven 16 dp rows and six 4 dp gaps.
        assertThat(rows(136)?.values?.size).isEqualTo(7)
        assertThat(rows(135)?.values?.size).isEqualTo(6)
        // The last bars are the ones kept.
        assertThat(rows(135)?.fractionAt(5)).isEqualTo(week.fractionAt(6))
        assertThat(rows(20)).isNull()
    }

    @Test
    fun narrowColumn_drawsBarsFromACircleToTheWholeWidth() {
        fun layout(widthDp: Int) =
            GraphDefaults.layout(
                graph = week,
                overlay = GraphOverlay(listOf("4K", "7K", "9K", "12K", "5K", "10K", "14K")),
                width = widthDp.dp,
                height = 192.dp,
                tiers = SizeTiers(WidthTier.W1, HeightTier.H5),
                lineHeight = 15.dp,
                fontScale = 1f,
            )
        val layout = layout(widthDp = 72)
        assertThat(layout.rows?.height).isEqualTo(24.dp)
        // Without axis labels a full bar spans the column; wider columns start at a full circle.
        for (widthDp in listOf(30, 56, 72)) {
            val fractions = layout(widthDp).rows!!.barFractions
            if (widthDp >= 48) {
                assertThat(fractions.min() * widthDp).isGreaterThan(24f)
            } else {
                assertThat(fractions.min()).isAtLeast(0.5f)
            }
            assertThat(fractions.max()).isEqualTo(1f)
            // However slim the column, a larger value has a longer bar.
            assertThat(fractions.distinct()).hasSize(7)
            assertThat(fractions.sorted())
                .isEqualTo(fractions.indices.sortedBy { week.fractionAt(it) }.map { fractions[it] })
        }
        assertThat(layout.barValues).doesNotContain(null)
        // The longest bars could hold theirs here, but no bar shows one.
        assertThat(layout(widthDp = 30).barValues.filterNotNull()).isEmpty()
    }

    @Test
    fun narrowColumn_isLaidOutAtAnyWidthAndFontScale() {
        val days = Graph(week.values, listOf("T", "F", "S", "S", "M", "T", "W"))
        for (widthDp in listOf(0, 24, 40, 72)) {
            for (fontScale in listOf(0.85f, 1f, 2f, 3f)) {
                val lineHeight = 15.dp * fontScale
                val rows =
                    GraphDefaults.layout(
                            graph = days,
                            overlay = GraphOverlay(List(7) { "10K" }),
                            width = widthDp.dp,
                            height = 192.dp,
                            tiers = SizeTiers(WidthTier.W1, HeightTier.H5),
                            lineHeight = lineHeight,
                            fontScale = fontScale,
                        )
                        .rows!!
                assertThat(rows.height).isAtLeast(lineHeight)
                assertThat(rows.labelWidth).isAtMost(widthDp.dp / 3)
                assertThat(rows.barFractions.distinct()).hasSize(7)
                assertThat(
                        rows.barFractions.all {
                            it.isFinite() && it >= GraphDefaults.MinBarFraction
                        }
                    )
                    .isTrue()
            }
        }
    }

    @Test
    fun barSpacing_leavesTheDesignsBarWidths() {
        // Inside the card's 12 dp padding, for the bars each width shows.
        for ((width, bars, barWidth) in
            listOf(
                Triple(WidthTier.W2 to 176, 4, 24f),
                Triple(WidthTier.W3 to 264, 5, 36f),
                Triple(WidthTier.W4 to 352, 7, 36f),
            )) {
            val spacing =
                GraphDefaults.barSpacing(
                        SizeTiers(width.first, HeightTier.H4),
                        barCount = bars,
                        width = (width.second - 24).dp,
                    )
                    .value
            val room = width.second - 24 - spacing * (bars - 1)
            assertThat(room / bars).isWithin(1f).of(barWidth)
        }
        // Dense direct graphs shrink spacing so bars and dots do not collapse.
        val w2 = SizeTiers(WidthTier.W2, HeightTier.H4)
        val denseSpacing = GraphDefaults.barSpacing(w2, barCount = 7, width = 108.dp)
        assertThat((108.dp - denseSpacing * 6) / 7).isAtLeast(8.dp)
        val dottedSpacing =
            GraphDefaults.barSpacing(w2, barCount = 8, dotted = true, width = 152.dp)
        assertThat((152.dp - dottedSpacing * 7) / 8).isAtLeast(GraphDefaults.DotSize)
    }
}
