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

package androidx.glance.adaptive.appwidget.templates.track

import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.matrix.MatrixBulbContent
import androidx.glance.adaptive.appwidget.matrix.MatrixCardContent
import androidx.glance.adaptive.appwidget.matrix.MatrixContent
import androidx.glance.adaptive.appwidget.matrix.resolve
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.selection.HeightTier
import androidx.glance.adaptive.core.selection.WidthTier
import androidx.glance.adaptive.core.slots.Badge
import androidx.glance.adaptive.core.slots.ContainedRing
import androidx.glance.adaptive.core.slots.Graph
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.Ring
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.AdaptiveIcon
import androidx.glance.adaptive.core.templates.AdaptiveStatusTag
import androidx.glance.adaptive.core.templates.AdaptiveText
import androidx.glance.adaptive.core.templates.BarChart
import androidx.glance.adaptive.core.templates.ChartBar
import androidx.glance.adaptive.core.templates.ChartLabel
import androidx.glance.adaptive.core.templates.ProgressRing
import androidx.glance.adaptive.core.templates.track.TrackTemplate
import androidx.glance.adaptive.core.templates.track.trackTemplate
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class TrackMatrixSelectorTest {

    private val template = fullTemplate()

    @Test
    fun narrowAndShort_usesTheBulbWithTemplateRingAndSensitivePrimary() {
        for (height in listOf(HeightTier.H0, HeightTier.H1)) {
            val bulb = select(WidthTier.W1, height) as MatrixBulbContent
            val ring = bulb.component as ContainedRing
            assertThat(ring.value).isEqualTo(PRIMARY)
            assertThat(ring.progress).isEqualTo(PROGRESS)
            assertThat(ring.icon).isEqualTo(ICON_RES)
            assertThat(ring.sensitiveReplacement).isEqualTo(SENSITIVE_PRIMARY)
        }
    }

    @Test
    fun narrowAndShort_withLeadingIcon_preservesIconInBulbWithoutDroppingSlots() {
        val iconTemplate = trackTemplate {
            smallVisual(AdaptiveIcon.fromResource(ICON_RES))
            primary(AdaptiveText("4,000", redactedText = "--"))
        }

        for (height in listOf(HeightTier.H0, HeightTier.H1)) {
            val bulb = select(WidthTier.W1, height, iconTemplate) as MatrixBulbContent
            val ring = bulb.component as ContainedRing
            assertThat(ring.value).isEqualTo("4,000")
            assertThat(ring.sensitiveReplacement).isEqualTo("--")
            assertThat(ring.progress).isNull()
            assertThat(ring.icon).isEqualTo(ICON_RES)
            assertThat(bulb.hasDroppedSlots).isFalse()
        }
        assertThat(card(WidthTier.W2, HeightTier.H2, iconTemplate).leading)
            .isEqualTo(Icon(ICON_RES, contained = true))
    }

    @Test
    fun card_alwaysHasLeadingAndPrimaryFromTemplate() {
        for (width in WidthTier.entries) {
            for (height in listOf(HeightTier.H2, HeightTier.H3, HeightTier.H4)) {
                val card = card(width, height)
                assertThat((card.leading as Ring).progress).isEqualTo(PROGRESS)
                assertThat((card.primary as TemplateText).value).isEqualTo(PRIMARY)
                assertThat(card.wideHeadline).isTrue()
                assertThat(card.slotSpacing).isEqualTo(if (width == WidthTier.W1) 6.dp else 8.dp)
            }
        }
    }

    @Test
    fun card_secondaryFollowsWidthAndNarrowHeight() {
        assertThat(card(WidthTier.W1, HeightTier.H2).secondary).isNull()
        assertThat(card(WidthTier.W1, HeightTier.H3).secondary).isNotNull()
        assertThat(card(WidthTier.W1, HeightTier.H3).compactHeader).isFalse()
        assertThat(card(WidthTier.W2, HeightTier.H1).secondary).isNotNull()
        assertThat(card(WidthTier.W2, HeightTier.H1).compactHeader).isTrue()
        assertThat(card(WidthTier.W2, HeightTier.H4).secondary).isNotNull()
        assertThat(card(WidthTier.W2, HeightTier.H4).compactHeader).isTrue()
        assertThat(card(WidthTier.W2, HeightTier.H4, fullTemplate(secondaryText = null)).secondary)
            .isNull()
        assertThat(card(WidthTier.W3, HeightTier.H2).secondary).isNotNull()
        assertThat(card(WidthTier.W3, HeightTier.H2).compactHeader).isFalse()
        assertThat(card(WidthTier.W4, HeightTier.H2).secondary).isNotNull()
        assertThat(card(WidthTier.W4, HeightTier.H2).compactHeader).isFalse()
        assertThat(card(WidthTier.W4, HeightTier.H2, fullTemplate(secondaryText = null)).secondary)
            .isNull()
    }

    @Test
    fun card_actionCountFollowsWidthFromH2AndPreservesComponentTypes() {
        val expectedFirst = TemplateText(FIRST_SUPPORTING)
        val expectedSecond = TemplateText(SECOND_SUPPORTING)
        val expectedBadge = Badge(BADGE_LABEL, outlineColor = 0)
        assertThat(card(WidthTier.W4, HeightTier.H1).actions).isEmpty()
        assertThat(card(WidthTier.W2, HeightTier.H2).actions).containsExactly(expectedFirst)
        assertThat(card(WidthTier.W3, HeightTier.H2).actions)
            .containsExactly(expectedFirst, expectedSecond)
            .inOrder()
        val w4Actions = card(WidthTier.W4, HeightTier.H2).actions
        assertThat(w4Actions)
            .containsExactly(expectedFirst, expectedSecond, expectedBadge)
            .inOrder()
        assertThat((w4Actions[0] as TemplateText).value).isEqualTo(FIRST_SUPPORTING)
        assertThat((w4Actions[1] as TemplateText).value).isEqualTo(SECOND_SUPPORTING)
        assertThat((w4Actions[2] as Badge).label).isEqualTo(BADGE_LABEL)
        for (height in listOf(HeightTier.H2, HeightTier.H3, HeightTier.H4)) {
            assertThat(card(WidthTier.W1, height).actions).containsExactly(expectedFirst)
        }
    }

    @Test
    fun card_heroGraphKeepsItsDescriptionFromH4() {
        assertThat(card(WidthTier.W4, HeightTier.H2).hero).isNull()
        assertThat(card(WidthTier.W1, HeightTier.H3).hero).isNull()

        for (width in listOf(WidthTier.W2, WidthTier.W3, WidthTier.W4)) {
            val hero = card(width, HeightTier.H3).hero as Graph
            assertThat(hero.hasDescription).isFalse()
        }
        for (height in listOf(HeightTier.H4, HeightTier.H5)) {
            val hero = card(WidthTier.W4, height).hero as Graph
            assertThat(hero.startLabel?.text).isEqualTo(START_LABEL)
            assertThat(hero.endLabel?.text).isEqualTo(END_LABEL)
            assertThat(hero.endLabel?.icon).isEqualTo(ICON_RES)
        }
    }

    @Test
    fun card_heroGraphShowsTheLastBarsThatFitTheWidth() {
        val week = weekTemplate(bars = 7)
        val shown =
            mapOf(
                WidthTier.W2 to "SMTW",
                WidthTier.W3 to "SSMTW",
                WidthTier.W4 to "TFSSMTW",
            )
        for ((width, expectedDays) in shown) {
            val graph = card(width, HeightTier.H4, week).hero as Graph
            assertThat(graph.labels.joinToString("")).isEqualTo(expectedDays)
            assertThat(graph.values.size).isEqualTo(expectedDays.length)
            // Keep the app's own caption so it still matches the app's reported value.
            assertThat(graph.startLabel?.text).isEqualTo(START_LABEL)
            assertThat(graph.startLabel?.sensitiveReplacement).isEqualTo("--")
            assertThat(graph.endLabel?.text).isEqualTo(END_LABEL)
            // Only the last day met its goal, at any width.
            assertThat((0 until graph.values.size).filter { graph.isEmphasizedAt(it) })
                .containsExactly(graph.values.size - 1)
            assertThat(graph.fractionAt(0)).isEqualTo(0.5f)
        }

        // W1 has a row for each bar, and none for the captions.
        for ((height, days) in listOf(HeightTier.H4 to "SMTW", HeightTier.H5 to "TFSSMTW")) {
            val graph = card(WidthTier.W1, height, week).hero as Graph
            assertThat(graph.labels.joinToString("")).isEqualTo(days)
            assertThat(graph.hasDescription).isFalse()
        }

        // An app with fewer bars keeps its own caption.
        val short = card(WidthTier.W2, HeightTier.H4, weekTemplate(bars = 4)).hero as Graph
        assertThat(short.startLabel?.text).isEqualTo(START_LABEL)
    }

    @Test
    fun card_goalLineValuesAndFooterFollowTheSize() {
        val week = weekTemplate(bars = 7)
        for (width in listOf(WidthTier.W2, WidthTier.W3, WidthTier.W4)) {
            for (height in listOf(HeightTier.H3, HeightTier.H4, HeightTier.H5)) {
                val card = card(width, height, week)
                val isWide = width == WidthTier.W4
                val expectGoal = isWide && height >= HeightTier.H4
                val expectValues = isWide && height == HeightTier.H5
                assertThat(card.graphOverlay != null).isEqualTo(expectGoal || expectValues)
                assertThat(card.graphOverlay?.goalLabel != null).isEqualTo(expectGoal)
                assertThat(card.graphOverlay?.barValues.orEmpty().isNotEmpty())
                    .isEqualTo(expectValues)
                assertThat(card.footer != null).isEqualTo(height == HeightTier.H5)
            }
        }
        val narrow = card(WidthTier.W1, HeightTier.H5, week)
        assertThat(narrow.footer).isNull()
        assertThat(narrow.graphOverlay?.goalLabel).isNull()
        assertThat(narrow.graphOverlay?.barValues).hasSize(7)
        assertThat(card(WidthTier.W1, HeightTier.H4, week).graphOverlay).isNull()
    }

    @Test
    fun card_atTheShortestH5_fitsTheFooterTheGoalLineAndTheValues() {
        // 308 dp is where H5 starts, and 312 dp is three rows of a Pixel Fold.
        for (heightDp in listOf(308, 312)) {
            for (widthDp in listOf(176, 264, 308, 352)) {
                val surface =
                    AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(
                        GlanceSurfaceSize(widthDp, heightDp)
                    )
                val content =
                    TrackMatrixSelector.select(weekTemplate(bars = 7), surface) as MatrixCardContent
                val headless =
                    MatrixCardContent(
                        leading = content.leading,
                        hero = content.hero,
                        actions = listOf(TemplateText(FIRST_SUPPORTING)),
                        graphOverlay = content.graphOverlay,
                        footer = content.footer,
                        slotSpacing = content.slotSpacing,
                    )
                val card = resolve(headless, surface)
                assertThat(card.footer).isNotNull()
                assertThat((card.hero as Graph).hasDescription).isTrue()
                if (widthDp >= 308) {
                    assertThat(card.graphLayout.goalLabel).isNotNull()
                    assertThat(card.graphLayout.barValues.filterNotNull())
                        .containsExactly("7K", "9K", "12K", "10K", "14K")
                }
            }
        }
    }

    private fun weekTemplate(bars: Int): TrackTemplate = trackTemplate {
        smallVisual(ProgressRing(0.4f))
        primary(AdaptiveText("4,000"))
        heroVisual(
            BarChart(
                bars =
                    "TFSSMTW".takeLast(bars).mapIndexed { i, day ->
                        val isLast = i == bars - 1
                        ChartBar(if (isLast) 1f else 0.5f, day.toString(), isEmphasized = isLast)
                    },
                startLabel = ChartLabel(AdaptiveText(START_LABEL, redactedText = "--")),
                endLabel = ChartLabel(AdaptiveText(END_LABEL)),
            )
        )
    }

    @Test
    fun card_withoutHero_leavesHeroNull() {
        val ringOnly = trackTemplate {
            smallVisual(ProgressRing(0.4f))
            primary(AdaptiveText("4,000"))
        }

        assertThat(card(WidthTier.W4, HeightTier.H4, ringOnly).hero).isNull()
    }

    @Test
    fun action_defaultsToNullAndPropagatesExplicitActionToCardAndBulb() {
        val defaultBulb = select(WidthTier.W1, HeightTier.H1) as MatrixBulbContent
        assertThat((defaultBulb.component as ContainedRing).action).isNull()
        for (width in WidthTier.entries) {
            for (height in listOf(HeightTier.H2, HeightTier.H3, HeightTier.H4)) {
                assertThat(card(width, height).action).isNull()
            }
        }

        val openAppTemplate = trackTemplate {
            smallVisual(ProgressRing(0.5f))
            primary(AdaptiveText("4,000"))
            action(GlanceAdaptiveAction.OpenAppAction)
        }
        val openAppBulb = select(WidthTier.W1, HeightTier.H1, openAppTemplate) as MatrixBulbContent
        assertThat((openAppBulb.component as ContainedRing).action)
            .isEqualTo(GlanceAdaptiveAction.OpenAppAction)
        assertThat(card(WidthTier.W3, HeightTier.H3, openAppTemplate).action)
            .isEqualTo(GlanceAdaptiveAction.OpenAppAction)

        val customAction = GlanceAdaptiveAction.CallbackAction<NoOpCallback>()
        val customTemplate = trackTemplate {
            smallVisual(ProgressRing(0.5f))
            primary(AdaptiveText("4,000"))
            action(customAction)
        }
        val customBulb = select(WidthTier.W1, HeightTier.H1, customTemplate) as MatrixBulbContent
        assertThat((customBulb.component as ContainedRing).action).isEqualTo(customAction)
        assertThat(customBulb.hasDroppedSlots).isFalse()

        val customCard = card(WidthTier.W3, HeightTier.H3, customTemplate)
        assertThat(customCard.action).isEqualTo(customAction)
        assertThat(customCard.hasDroppedSlots).isFalse()
    }

    @Test
    fun hasDroppedSlots_whenOptionalSlotsAbsent_isAlwaysFalse() {
        val absent = trackTemplate {
            smallVisual(ProgressRing(0.8f))
            primary(AdaptiveText("7,922"))
        }

        for (width in WidthTier.entries) {
            for (height in HeightTier.entries) {
                assertThat(select(width, height, absent).hasDroppedSlots).isFalse()
            }
        }
    }

    @Test
    fun hasDroppedSlots_whenSecondaryPresent_isTrueWhereSecondaryIsHidden() {
        val template = trackTemplate {
            smallVisual(ProgressRing(0.8f))
            primary(AdaptiveText("7,922"))
            secondary(AdaptiveText("steps"))
        }

        for (width in WidthTier.entries) {
            for (height in HeightTier.entries) {
                val expectedDropped = width == WidthTier.W1 && height < HeightTier.H3
                assertThat(select(width, height, template).hasDroppedSlots)
                    .isEqualTo(expectedDropped)
            }
        }
    }

    @Test
    fun hasDroppedSlots_whenSupportingPresent_isTrueWhereSupportingIsHidden() {
        val template = trackTemplate {
            smallVisual(ProgressRing(0.8f))
            primary(AdaptiveText("7,922"))
            supporting { add(AdaptiveText("340 kcal")) }
        }

        for (width in WidthTier.entries) {
            for (height in HeightTier.entries) {
                assertThat(select(width, height, template).hasDroppedSlots)
                    .isEqualTo(height < HeightTier.H2)
            }
        }
    }

    @Test
    fun hasDroppedSlots_whenHeroPresent_isTrueWhereHeroIsHidden() {
        val template = trackTemplate {
            smallVisual(ProgressRing(0.8f))
            primary(AdaptiveText("7,922"))
            heroVisual(BarChart(listOf(ChartBar(0.5f), ChartBar(1.0f, isEmphasized = true))))
        }

        for (width in WidthTier.entries) {
            for (height in HeightTier.entries) {
                val firstHeight = if (width == WidthTier.W1) HeightTier.H4 else HeightTier.H3
                val expectedDropped = height < firstHeight
                assertThat(select(width, height, template).hasDroppedSlots)
                    .isEqualTo(expectedDropped)
            }
        }
    }

    @Test
    fun hasDroppedSlots_whenBothOptionalSlotsPresent_isFalseOnlyWhereBothFit() {
        val template = trackTemplate {
            smallVisual(ProgressRing(0.8f))
            primary(AdaptiveText("7,922"))
            secondary(AdaptiveText("steps"))
            supporting { add(AdaptiveText("Goal: 10,000")) }
        }

        for (width in WidthTier.entries) {
            for (height in HeightTier.entries) {
                val bothFit =
                    (width == WidthTier.W1 && height >= HeightTier.H3) ||
                        (width >= WidthTier.W2 && height >= HeightTier.H2)
                assertThat(select(width, height, template).hasDroppedSlots).isEqualTo(!bothFit)
            }
        }
    }

    private fun card(
        width: WidthTier,
        height: HeightTier,
        template: TrackTemplate = this.template,
    ): MatrixCardContent = select(width, height, template) as MatrixCardContent

    private fun select(
        width: WidthTier,
        height: HeightTier,
        template: TrackTemplate = this.template,
    ): MatrixContent =
        TrackMatrixSelector.select(
            template,
            AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(nominalDimensions(width, height)),
        )

    private fun fullTemplate(secondaryText: String? = SECONDARY): TrackTemplate = trackTemplate {
        smallVisual(ProgressRing(progress = PROGRESS, icon = AdaptiveIcon.fromResource(ICON_RES)))
        primary(AdaptiveText(PRIMARY, redactedText = SENSITIVE_PRIMARY))
        if (secondaryText != null) secondary(AdaptiveText(secondaryText))
        heroVisual(
            BarChart(
                bars =
                    listOf(
                        ChartBar(0.65f, "M"),
                        ChartBar(1.0f, "T", isEmphasized = true),
                        ChartBar(0.80f, "W"),
                    ),
                startLabel = ChartLabel(AdaptiveText(START_LABEL)),
                endLabel = ChartLabel(AdaptiveText(END_LABEL), AdaptiveIcon.fromResource(ICON_RES)),
            )
        )
        supporting {
            add(AdaptiveText(FIRST_SUPPORTING))
            add(AdaptiveText(SECOND_SUPPORTING))
            add(AdaptiveStatusTag(BADGE_LABEL, outlineColor = 0))
        }
    }

    private companion object {
        const val PRIMARY = "11,056"
        const val SENSITIVE_PRIMARY = "--"
        const val SECONDARY = "Steps"
        const val PROGRESS = 0.55f
        const val FIRST_SUPPORTING = "1,982 Cal"
        const val SECOND_SUPPORTING = "3,118 to go"
        const val BADGE_LABEL = "Z2"
        const val START_LABEL = "7 Day Avg"
        const val END_LABEL = "13,843"
        const val ICON_RES = 101
    }

    private class NoOpCallback : androidx.glance.adaptive.core.action.GlanceAdaptiveActionCallback {
        override suspend fun onAction(
            context: android.content.Context,
            widgetName: String,
            widgetId: String?,
            parameters: android.os.Bundle,
        ) = Unit
    }
}
