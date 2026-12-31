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

package androidx.glance.adaptive.core.templates.track

import android.app.Activity
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.templates.AdaptiveBlock
import androidx.glance.adaptive.core.templates.AdaptiveIcon
import androidx.glance.adaptive.core.templates.AdaptiveStatusTag
import androidx.glance.adaptive.core.templates.AdaptiveText
import androidx.glance.adaptive.core.templates.BarChart
import androidx.glance.adaptive.core.templates.ChartBar
import androidx.glance.adaptive.core.templates.ChartLabel
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.glance.adaptive.core.templates.ProgressRing
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import org.junit.Test

class TrackTemplateTest {

    @Test
    fun constructor_populatesTypedBlocksAndPreservesRawValues() {
        val template = sampleTemplate("11,056")

        assertThat(template).isInstanceOf(GlanceAdaptiveTemplate::class.java)
        assertThat(template.templateId).isEqualTo(TrackTemplate.TEMPLATE_ID)
        assertThat(TrackTemplate.TEMPLATE_ID).isEqualTo(1)

        assertThat(template.primary).isEqualTo(AdaptiveText("11,056", redactedText = "--"))
        assertThat(template.secondary).isEqualTo(AdaptiveText("Steps"))
        assertThat(template.smallVisual)
            .isEqualTo(ProgressRing(1.25f, AdaptiveIcon.fromResource(1)))
        assertThat((template.smallVisual as ProgressRing).progress).isEqualTo(1.25f)
        val hero = template.heroVisual as BarChart
        assertThat(hero.startLabel)
            .isEqualTo(ChartLabel(AdaptiveText("7 Day Avg", redactedText = "--")))
        assertThat(hero.endLabel).isEqualTo(ChartLabel(AdaptiveText("13,843")))
        assertThat(template.supporting)
            .containsExactly(AdaptiveText("55%"), AdaptiveStatusTag("Z2", outlineColor = 0))
            .inOrder()
    }

    @Test
    fun constructor_acceptsRequiredSlotsOnly() {
        val template =
            TrackTemplate(
                primary = AdaptiveText("2,500"),
                smallVisual = AdaptiveIcon.fromResource(1),
            )
        assertThat(template.primary).isEqualTo(AdaptiveText("2,500"))
        assertThat(template.smallVisual).isEqualTo(AdaptiveIcon.fromResource(1))
        assertThat(template.secondary).isNull()
        assertThat(template.heroVisual).isNull()
        assertThat(template.supporting).isEmpty()
        assertThat(template.action).isNull()
    }

    @Test
    fun constructor_defensivelyCopiesSupportingAndRejectsMoreThanThree() {
        val source = mutableListOf<AdaptiveBlock>(AdaptiveText("1"), AdaptiveStatusTag("Z2"))
        val template =
            TrackTemplate(
                primary = AdaptiveText("11,056"),
                smallVisual = ProgressRing(0.5f),
                supporting = source,
            )
        source.add(AdaptiveText("3"))
        assertThat(template.supporting)
            .containsExactly(AdaptiveText("1"), AdaptiveStatusTag("Z2"))
            .inOrder()

        val tooManySupporting =
            assertFailsWith<IllegalArgumentException> {
                TrackTemplate(
                    primary = AdaptiveText("11,056"),
                    smallVisual = ProgressRing(0.5f),
                    supporting =
                        listOf(
                            AdaptiveText("1"),
                            AdaptiveText("2"),
                            AdaptiveText("3"),
                            AdaptiveStatusTag("4"),
                        ),
                )
            }
        assertThat(tooManySupporting.message).contains("at most 3 supporting items")
    }

    @Test
    fun equalsHashCodeAndToString_compareAllSlots() {
        val base = sampleTemplate("11,056")
        val same = sampleTemplate("11,056")
        val diffPrimary = sampleTemplate("12,000")
        val diffSecondary =
            TrackTemplate(
                primary = base.primary,
                secondary = AdaptiveText("Min"),
                smallVisual = base.smallVisual,
                heroVisual = base.heroVisual,
                supporting = base.supporting,
            )
        val diffSmallVisual =
            TrackTemplate(
                primary = base.primary,
                secondary = base.secondary,
                smallVisual = ProgressRing(0.75f, AdaptiveIcon.fromResource(1)),
                heroVisual = base.heroVisual,
                supporting = base.supporting,
            )
        val diffHeroVisual =
            TrackTemplate(
                primary = base.primary,
                secondary = base.secondary,
                smallVisual = base.smallVisual,
                heroVisual = BarChart(listOf(ChartBar(0.2f, "M"), ChartBar(0.9f, "T"))),
                supporting = base.supporting,
            )
        val diffSupporting =
            TrackTemplate(
                primary = base.primary,
                secondary = base.secondary,
                smallVisual = base.smallVisual,
                heroVisual = base.heroVisual,
                supporting = listOf(AdaptiveText("55%"), AdaptiveStatusTag("Z3")),
            )
        val diffAction =
            TrackTemplate(
                primary = base.primary,
                secondary = base.secondary,
                smallVisual = base.smallVisual,
                heroVisual = base.heroVisual,
                supporting = base.supporting,
                action = GlanceAdaptiveAction.LaunchAction<TestActivity>(),
            )

        assertThat(base).isEqualTo(same)
        assertThat(base.hashCode()).isEqualTo(same.hashCode())
        assertThat(base).isNotEqualTo(diffPrimary)
        assertThat(base).isNotEqualTo(diffSecondary)
        assertThat(base).isNotEqualTo(diffSmallVisual)
        assertThat(base).isNotEqualTo(diffHeroVisual)
        assertThat(base).isNotEqualTo(diffSupporting)
        assertThat(base).isNotEqualTo(diffAction)
        assertThat(base.toString())
            .isEqualTo(
                "TrackTemplate(primary=${base.primary}, secondary=${base.secondary}, " +
                    "smallVisual=${base.smallVisual}, heroVisual=${base.heroVisual}, " +
                    "supporting=${base.supporting}, action=${base.action})"
            )
    }

    private class TestActivity : Activity()

    private fun sampleTemplate(primaryValue: String): TrackTemplate =
        TrackTemplate(
            primary = AdaptiveText(primaryValue, redactedText = "--"),
            secondary = AdaptiveText("Steps"),
            smallVisual = ProgressRing(1.25f, AdaptiveIcon.fromResource(1)),
            heroVisual =
                BarChart(
                    bars = listOf(ChartBar(0.5f, "M"), ChartBar(1.0f, "T")),
                    startLabel = ChartLabel(AdaptiveText("7 Day Avg", redactedText = "--")),
                    endLabel = ChartLabel(AdaptiveText("13,843")),
                ),
            supporting = listOf(AdaptiveText("55%"), AdaptiveStatusTag("Z2", outlineColor = 0)),
        )
}
