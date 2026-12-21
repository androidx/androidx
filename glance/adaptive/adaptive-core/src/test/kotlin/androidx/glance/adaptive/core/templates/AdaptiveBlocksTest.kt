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

import androidx.collection.MutableIntList
import androidx.collection.emptyIntList
import androidx.collection.intListOf
import androidx.collection.mutableIntListOf
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class AdaptiveBlocksTest {

    @Test
    fun adaptiveText_storesTextAndDefaultRedactedText() {
        val text = AdaptiveText("11,056")
        assertThat(text.text).isEqualTo("11,056")
        assertThat(text.redactedText).isNull()
        assertThat(text.toString()).isEqualTo("AdaptiveText(text=11,056, redactedText=null)")
    }

    @Test
    fun adaptiveText_storesRedactedTextAndComparesAllProperties() {
        val first = AdaptiveText(text = "11,056", redactedText = "--")
        val second = AdaptiveText("11,056", "--")
        val differentText = AdaptiveText("12,000", "--")
        val differentRedacted = AdaptiveText("11,056", "***")
        val unredacted = AdaptiveText("11,056")

        assertThat(first.text).isEqualTo("11,056")
        assertThat(first.redactedText).isEqualTo("--")
        assertThat(first).isEqualTo(second)
        assertThat(first.hashCode()).isEqualTo(second.hashCode())
        assertThat(first).isNotEqualTo(differentText)
        assertThat(first).isNotEqualTo(differentRedacted)
        assertThat(first).isNotEqualTo(unredacted)
        assertThat(first.toString()).isEqualTo("AdaptiveText(text=11,056, redactedText=--)")
    }

    @Test
    fun adaptiveText_rejectsBlankTextOrRedactedText() {
        assertThrows(IllegalArgumentException::class.java) { AdaptiveText("") }
        val blankText = assertThrows(IllegalArgumentException::class.java) { AdaptiveText("   ") }
        assertThat(blankText).hasMessageThat().isEqualTo("Text must not be blank.")

        assertThrows(IllegalArgumentException::class.java) { AdaptiveText("11,056", "") }
        val blankRedacted =
            assertThrows(IllegalArgumentException::class.java) { AdaptiveText("11,056", " ") }
        assertThat(blankRedacted).hasMessageThat().isEqualTo("Redacted text must not be blank.")
    }

    @Test
    fun adaptiveStatusTag_singleArgConstructor_setsDefaults() {
        val tag = AdaptiveStatusTag("Z2")
        assertThat(tag.label).isEqualTo("Z2")
        assertThat(tag.outlineColor).isNull()
        assertThat(tag.dotColors).isEqualTo(emptyIntList())
        assertThat(tag.toString())
            .isEqualTo("AdaptiveStatusTag(label=Z2, outlineColor=null, dotColors=[])")
    }

    @Test
    fun adaptiveStatusTag_libraryGroupOverload_storesColorsAndDefensivelyCopiesDotColors() {
        val outline = 0xFF112233.toInt()
        val dots = mutableIntListOf(0xFFAA0000.toInt(), 0xFF00AA00.toInt())
        val tag = AdaptiveStatusTag("Z2", outlineColor = outline, dotColors = dots)
        dots.add(0xFF0000AA.toInt())

        assertThat(tag.label).isEqualTo("Z2")
        assertThat(tag.outlineColor).isEqualTo(outline)
        assertThat(tag.dotColors).isEqualTo(intListOf(0xFFAA0000.toInt(), 0xFF00AA00.toInt()))
        assertThat(tag.toString())
            .isEqualTo(
                "AdaptiveStatusTag(label=Z2, outlineColor=$outline, " +
                    "dotColors=[${0xFFAA0000.toInt()}, ${0xFF00AA00.toInt()}])"
            )

        val defaultDots = AdaptiveStatusTag("Z2", outlineColor = outline)
        assertThat(defaultDots.dotColors).isEqualTo(emptyIntList())

        val emptyMutableDots = MutableIntList()
        val withEmptyMutable =
            AdaptiveStatusTag("Z2", outlineColor = null, dotColors = emptyMutableDots)
        emptyMutableDots.add(1)
        assertThat(withEmptyMutable.dotColors).isEqualTo(emptyIntList())
        assertThat(withEmptyMutable).isEqualTo(AdaptiveStatusTag("Z2"))
        assertThat(withEmptyMutable.hashCode()).isEqualTo(AdaptiveStatusTag("Z2").hashCode())
    }

    @Test
    fun adaptiveStatusTag_equalsAndHashCode_compareAllProperties() {
        val base = AdaptiveStatusTag("Z2", outlineColor = 1, dotColors = intListOf(2, 3))
        val same = AdaptiveStatusTag("Z2", outlineColor = 1, dotColors = intListOf(2, 3))
        val differentLabel = AdaptiveStatusTag("Z3", outlineColor = 1, dotColors = intListOf(2, 3))
        val differentOutline =
            AdaptiveStatusTag("Z2", outlineColor = 9, dotColors = intListOf(2, 3))
        val differentDots = AdaptiveStatusTag("Z2", outlineColor = 1, dotColors = intListOf(2))

        assertThat(base).isEqualTo(same)
        assertThat(base.hashCode()).isEqualTo(same.hashCode())
        assertThat(base).isNotEqualTo(differentLabel)
        assertThat(base).isNotEqualTo(differentOutline)
        assertThat(base).isNotEqualTo(differentDots)
    }

    @Test
    fun adaptiveStatusTag_rejectsBlankLabelOnBothConstructors() {
        assertThrows(IllegalArgumentException::class.java) { AdaptiveStatusTag("") }
        val blank = assertThrows(IllegalArgumentException::class.java) { AdaptiveStatusTag("  ") }
        assertThat(blank).hasMessageThat().isEqualTo("Status tag label must not be blank.")

        assertThrows(IllegalArgumentException::class.java) {
            AdaptiveStatusTag("", outlineColor = 1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AdaptiveStatusTag(" ", outlineColor = null, dotColors = intListOf(1))
        }
    }

    @Test
    fun adaptiveIcon_fromResource_storesResIdAndComparesEquality() {
        val first = AdaptiveIcon.fromResource(42)
        val second = AdaptiveIcon.fromResource(42)
        val different = AdaptiveIcon.fromResource(99)

        assertThat(first.resId).isEqualTo(42)
        assertThat(first).isEqualTo(second)
        assertThat(first.hashCode()).isEqualTo(second.hashCode())
        assertThat(first).isNotEqualTo(different)
        assertThat(first.toString()).isEqualTo("AdaptiveIcon(resId=42)")
    }

    @Test
    fun adaptiveIcon_fromResource_rejectsZeroResourceId() {
        val error =
            assertThrows(IllegalArgumentException::class.java) { AdaptiveIcon.fromResource(0) }
        assertThat(error).hasMessageThat().isEqualTo("Icon resource ID must not be 0.")
    }

    @Test
    fun progressRing_acceptsZeroInRangeAndOverflowProgress() {
        val icon = AdaptiveIcon.fromResource(10)
        val zero = ProgressRing(0f)
        val partial = ProgressRing(0.55f, icon)
        val full = ProgressRing(1f)
        val overflow = ProgressRing(1.25f)

        assertThat(zero.progress).isEqualTo(0f)
        assertThat(zero.icon).isNull()
        assertThat(partial.progress).isEqualTo(0.55f)
        assertThat(partial.icon).isEqualTo(icon)
        assertThat(full.progress).isEqualTo(1f)
        assertThat(overflow.progress).isEqualTo(1.25f)
        assertThat(partial.toString())
            .isEqualTo("ProgressRing(progress=0.55, icon=AdaptiveIcon(resId=10))")
    }

    @Test
    fun progressRing_normalizesNegativeZeroToPositiveZero() {
        val positiveZero = ProgressRing(0.0f)
        val negativeZero = ProgressRing(-0.0f)

        assertThat(negativeZero.progress.toRawBits()).isEqualTo(0.0f.toRawBits())
        assertThat(negativeZero).isEqualTo(positiveZero)
        assertThat(negativeZero.hashCode()).isEqualTo(positiveZero.hashCode())
        assertThat(negativeZero.toString()).isEqualTo("ProgressRing(progress=0.0, icon=null)")
    }

    @Test
    fun progressRing_rejectsNegativeOrNonFiniteProgress() {
        val negative = assertThrows(IllegalArgumentException::class.java) { ProgressRing(-0.01f) }
        assertThat(negative)
            .hasMessageThat()
            .isEqualTo("Progress must be finite and non-negative, was -0.01.")
        assertThrows(IllegalArgumentException::class.java) { ProgressRing(Float.NaN) }
        assertThrows(IllegalArgumentException::class.java) {
            ProgressRing(Float.POSITIVE_INFINITY)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProgressRing(Float.NEGATIVE_INFINITY)
        }
    }

    @Test
    fun progressRing_equalsAndHashCode_compareAllProperties() {
        val icon = AdaptiveIcon.fromResource(7)
        val first = ProgressRing(0.5f, icon)
        val second = ProgressRing(0.5f, AdaptiveIcon.fromResource(7))
        val differentProgress = ProgressRing(0.75f, icon)
        val differentIcon = ProgressRing(0.5f, null)

        assertThat(first).isEqualTo(second)
        assertThat(first.hashCode()).isEqualTo(second.hashCode())
        assertThat(first).isNotEqualTo(differentProgress)
        assertThat(first).isNotEqualTo(differentIcon)
    }

    @Test
    fun chartLabel_storesFieldsAndComparesEquality() {
        val icon = AdaptiveIcon.fromResource(5)
        val text = AdaptiveText("7 Day Avg", "--")
        val withoutIcon = ChartLabel(text)
        val withIcon = ChartLabel(text, icon)
        val sameWithIcon = ChartLabel(AdaptiveText("7 Day Avg", "--"), AdaptiveIcon.fromResource(5))
        val differentText = ChartLabel(AdaptiveText("30 Day Avg"), icon)

        assertThat(withoutIcon.text).isEqualTo(text)
        assertThat(withoutIcon.icon).isNull()
        assertThat(withIcon).isEqualTo(sameWithIcon)
        assertThat(withIcon.hashCode()).isEqualTo(sameWithIcon.hashCode())
        assertThat(withIcon).isNotEqualTo(withoutIcon)
        assertThat(withIcon).isNotEqualTo(differentText)
        assertThat(withIcon.toString())
            .isEqualTo(
                "ChartLabel(text=AdaptiveText(text=7 Day Avg, redactedText=--), " +
                    "icon=AdaptiveIcon(resId=5))"
            )
    }

    @Test
    fun barChart_storesFieldsDefaultsAndDefensivelyCopiesBars() {
        val source = mutableListOf(ChartBar(0.4f, "M"), ChartBar(0.8f, "T"))
        val minimal = BarChart(source)
        source.add(ChartBar(1.0f, "W"))

        assertThat(minimal.bars).containsExactly(ChartBar(0.4f, "M"), ChartBar(0.8f, "T")).inOrder()
        assertThat(minimal.startLabel).isNull()
        assertThat(minimal.endLabel).isNull()

        val start = ChartLabel(AdaptiveText("7 Day Avg", "--"))
        val end = ChartLabel(AdaptiveText("13,843"), AdaptiveIcon.fromResource(3))
        val full = BarChart(bars = minimal.bars, startLabel = start, endLabel = end)
        val sameFull =
            BarChart(
                bars = listOf(ChartBar(0.4f, "M"), ChartBar(0.8f, "T")),
                startLabel = ChartLabel(AdaptiveText("7 Day Avg", "--")),
                endLabel = ChartLabel(AdaptiveText("13,843"), AdaptiveIcon.fromResource(3)),
            )

        assertThat(full).isEqualTo(sameFull)
        assertThat(full.hashCode()).isEqualTo(sameFull.hashCode())
        assertThat(full).isNotEqualTo(minimal)
        assertThat(full).isNotEqualTo(BarChart(bars = minimal.bars, startLabel = start))
        assertThat(full)
            .isNotEqualTo(
                BarChart(bars = listOf(ChartBar(0.4f, "M"), ChartBar(0.9f, "T")), start, end)
            )
        assertThat(full.toString())
            .isEqualTo("BarChart(bars=${minimal.bars}, startLabel=$start, endLabel=$end)")
    }

    @Test
    fun barChart_rejectsFewerThanTwoBars() {
        assertThrows(IllegalArgumentException::class.java) { BarChart(emptyList()) }
        val single =
            assertThrows(IllegalArgumentException::class.java) {
                BarChart(listOf(ChartBar(0.5f)))
            }
        assertThat(single).hasMessageThat().isEqualTo("A bar chart needs at least 2 bars, had 1.")
    }

    @Test
    fun hierarchy_matchesBlockVisualAndChartContracts() {
        val text: Any = AdaptiveText("11,056")
        val tag: Any = AdaptiveStatusTag("Z2")
        val icon: Any = AdaptiveIcon.fromResource(1)
        val ring: Any = ProgressRing(0.5f)
        val chart: Any = BarChart(listOf(ChartBar(0.2f), ChartBar(0.8f)))
        val label: Any = ChartLabel(AdaptiveText("Avg"))

        assertThat(text is AdaptiveBlock).isTrue()
        assertThat(text is AdaptiveVisual).isFalse()

        assertThat(tag is AdaptiveBlock).isTrue()
        assertThat(tag is AdaptiveVisual).isFalse()

        assertThat(icon is AdaptiveVisual).isTrue()
        assertThat(icon is AdaptiveBlock).isTrue()
        assertThat(icon is AdaptiveChart).isFalse()

        assertThat(ring is AdaptiveVisual).isTrue()
        assertThat(ring is AdaptiveBlock).isTrue()
        assertThat(ring is AdaptiveChart).isFalse()

        assertThat(chart is AdaptiveChart).isTrue()
        assertThat(chart is AdaptiveVisual).isFalse()
        assertThat(chart is AdaptiveBlock).isTrue()

        assertThat(label is AdaptiveBlock).isFalse()
    }
}
