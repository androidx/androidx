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

package androidx.glance.adaptive.appwidget.matrix

import android.app.Activity
import android.net.Uri
import androidx.collection.floatListOf
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.adaptive.appwidget.components.TestNoOpActionCallback
import androidx.glance.adaptive.appwidget.components.WideEmphasizedFont
import androidx.glance.adaptive.appwidget.components.actionrail.ActionRailDefaults
import androidx.glance.adaptive.appwidget.components.graph.GraphOverlay
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.selection.HeightTier
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.selection.WidthTier
import androidx.glance.adaptive.core.slots.Badge
import androidx.glance.adaptive.core.slots.ChartLabel
import androidx.glance.adaptive.core.slots.ContainedRing
import androidx.glance.adaptive.core.slots.Graph
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.IconButton
import androidx.glance.adaptive.core.slots.IconGrid
import androidx.glance.adaptive.core.slots.IconTile
import androidx.glance.adaptive.core.slots.ItemList
import androidx.glance.adaptive.core.slots.ItemListLayoutMode
import androidx.glance.adaptive.core.slots.ListItem
import androidx.glance.adaptive.core.slots.Ring
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.list.ListItemStyle
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.kotlin.mock

@RunWith(JUnit4::class)
class InformationMatrixTest {

    @Test
    fun card_rowHeaderUsesTheTierDefaults() {
        val card = resolve(MatrixCardContent(primary = TemplateText("11,056")), at(348, 132))

        assertThat(card.stacked).isFalse()
        assertThat(card.padding).isEqualTo(12.dp)
        assertThat(card.slotSpacing).isEqualTo(12.dp)
        assertThat(card.primaryTextSize).isEqualTo(40.sp)
    }

    @Test
    fun card_defaultPaddingIs8DpAtW1And12DpAtWiderTiersAtEveryHeight() {
        // Empty, so that no header takes padding from the shortest card.
        for (heightDp in listOf(56, 88, 132, 176, 264)) {
            for ((widthDp, expected) in
                listOf(88 to 8.dp, 131 to 8.dp, 132 to 12.dp, 264 to 12.dp, 352 to 12.dp)) {
                val card = resolve(MatrixCardContent(), at(widthDp, heightDp))
                assertThat(card.padding).isEqualTo(expected)
                assertThat(card.topPadding).isEqualTo(expected)
                assertThat(card.bottomPadding).isEqualTo(expected)
            }
        }
    }

    @Test
    fun card_explicitContainerValuesOverrideTheDefaults() {
        val card =
            resolve(
                MatrixCardContent(
                    primary = TemplateText("11,056"),
                    padding = 4.dp,
                    slotSpacing = 2.dp,
                ),
                at(348, 132),
            )

        assertThat(card.padding).isEqualTo(4.dp)
        assertThat(card.slotSpacing).isEqualTo(2.dp)
    }

    @Test
    fun card_stackedHeaderShrinksTheLeadingComponentToItsColumn() {
        val content =
            MatrixCardContent(leading = Ring(progress = 0.5f), primary = TemplateText("1"))

        val nominal = resolve(content, at(88, 176))
        assertThat(nominal.stacked).isTrue()
        assertThat(nominal.padding).isEqualTo(8.dp)
        assertThat(nominal.leadingSize).isEqualTo(48.dp)

        val narrow = resolve(content, at(56, 176))
        assertThat(narrow.padding).isEqualTo(8.dp)
        assertThat(narrow.leadingSize).isEqualTo(40.dp)
    }

    @Test
    fun card_stackedHeaderShortensThePrimaryTextToTheLeadingComponentsWidth() {
        val metric = TemplateText("11,056")

        for (widthDp in listOf(88, 120)) {
            val underRing =
                resolve(
                    MatrixCardContent(leading = Ring(progress = 0.5f), primary = metric),
                    at(widthDp, 132),
                )
            assertThat((underRing.primary as TemplateText).value).isEqualTo("11K")
        }

        // 56 dp of height shrinks the ring to 40 dp, too narrow for the digits of this one.
        val underShrunkRing =
            resolve(
                MatrixCardContent(leading = Ring(progress = 0.5f), primary = TemplateText("1,234")),
                at(88, 56),
            )
        assertThat(underShrunkRing.leadingSize).isEqualTo(40.dp)
        assertThat((underShrunkRing.primary as TemplateText).value).isEqualTo("1K")

        // Alone, it has the whole 72 dp content width.
        val alone = resolve(MatrixCardContent(primary = metric), at(88, 132))
        assertThat((alone.primary as TemplateText).value).isEqualTo("11,056")
    }

    @Test
    fun card_rowHeaderGivesUpPaddingBeforeShrinkingTheLeadingComponentInShortContainers() {
        val content =
            MatrixCardContent(leading = Ring(progress = 0.5f), primary = TemplateText("11,056"))

        val nominal = resolve(content, at(176, 88))
        assertThat(nominal.padding).isEqualTo(12.dp)
        assertThat(nominal.leadingSize).isEqualTo(56.dp)
        assertThat(nominal.headerRowMinHeight).isEqualTo(56.dp)

        // Tight H1 cell first gives up padding above and below, so the ring keeps its 56 dp size.
        val tightHome = resolve(content, at(176, 76))
        assertThat(tightHome.padding).isEqualTo(12.dp)
        assertThat(tightHome.topPadding).isEqualTo(10.dp)
        assertThat(tightHome.bottomPadding).isEqualTo(10.dp)
        assertThat(tightHome.leadingSize).isEqualTo(56.dp)
        assertThat(tightHome.headerRowMinHeight).isEqualTo(56.dp)

        // Lock screen 176x56 dp hits the 8 dp padding floor and shrinks the ring and row minHeight
        // to the remaining 40 dp content height.
        val lockScreen = resolve(content, at(176, 56, AppWidgetSurface.MOBILE_LOCK_SCREEN))
        assertThat(lockScreen.padding).isEqualTo(12.dp)
        assertThat(lockScreen.topPadding).isEqualTo(8.dp)
        assertThat(lockScreen.bottomPadding).isEqualTo(8.dp)
        assertThat(lockScreen.leadingSize).isEqualTo(40.dp)
        assertThat(lockScreen.headerRowMinHeight).isEqualTo(40.dp)

        // A row header with no leading component also yields padding against the 56 dp row
        // minHeight.
        val textOnly =
            resolve(
                MatrixCardContent(primary = TemplateText("11,056")),
                at(176, 56, AppWidgetSurface.MOBILE_LOCK_SCREEN),
            )
        assertThat(textOnly.padding).isEqualTo(12.dp)
        assertThat(textOnly.bottomPadding).isEqualTo(8.dp)
        assertThat(textOnly.headerRowMinHeight).isEqualTo(40.dp)
    }

    @Test
    fun card_columnTooShortForItsActionKeepsTheHeader() {
        val content =
            MatrixCardContent(
                leading = Ring(progress = 0.5f),
                primary = TemplateText("48"),
                actions = listOf(TemplateText("Goal 55%")),
            )
        assertThat(resolve(content, at(88, 132)).actions).hasSize(1)
        assertThat(resolve(content, at(88, 132), fontScale = 1.3f).actions).hasSize(1)
        assertThat(resolve(content, at(88, 110)).actions).isEmpty()
        // A slimmer column needs two lines for it.
        assertThat(resolve(content, at(63, 205)).actions).hasSize(1)
        assertThat(resolve(content, at(63, 120)).actions).isEmpty()
        assertThat(resolve(content, at(88, 132), fontScale = 2f).actions).isEmpty()
    }

    @Test
    fun card_columnCountsTheSecondaryTextBeforeItKeepsItsAction() {
        // Without a primary text, whose width a plain JUnit test cannot measure.
        val content =
            MatrixCardContent(
                leading = Ring(progress = 0.5f),
                secondary = TemplateText("Steps"),
                actions = listOf(TemplateText("Goal 55%")),
                wideHeadline = true,
            )
        // 48 dp of ring, 8 dp gap, 20 dp empty headline placeholder, 8 dp gap, 16 dp of text, and
        // the row.
        assertThat(resolve(content, at(88, 141)).actions).hasSize(1)
        assertThat(resolve(content, at(88, 139)).actions).isEmpty()
    }

    @Test
    fun card_leavesOutTheLastActionsButNeverTheOnlyOne() {
        val long = TemplateText("A value far too long for its card")
        val actions = resolve(MatrixCardContent(actions = listOf(null, long)), at(176, 132)).actions
        assertThat(actions).containsExactly(null, long).inOrder()
    }

    @Test
    fun card_leavesOutTheLastActionsThatHaveNoRoomBesideTheOthers() {
        val actions = listOf("Goal 55%", "3,118 to go", "Avg 13.8K").map { TemplateText(it) }
        fun shown(count: Int, widthDp: Int, fontScale: Float) =
            resolve(MatrixCardContent(actions = actions.take(count)), at(widthDp, 132), fontScale)
                .actions
                .size

        assertThat(shown(3, widthDp = 352, fontScale = 1f)).isEqualTo(3)
        assertThat(shown(3, widthDp = 352, fontScale = 1.3f)).isEqualTo(2)
        assertThat(shown(2, widthDp = 264, fontScale = 1.3f)).isEqualTo(2)
        assertThat(shown(2, widthDp = 264, fontScale = 2f)).isEqualTo(1)
    }

    @Test
    fun card_centersItsOnlyActionUnlessItIsUnderAHero() {
        val action = listOf(TemplateText("Goal 55%"))
        val hero = Graph(floatListOf(1f, 2f))
        val withoutHero = MatrixCardContent(actions = action)
        val withHero = MatrixCardContent(hero = hero, actions = action)

        assertThat(resolve(withoutHero, at(176, 132)).centersActions).isTrue()
        assertThat(resolve(withHero, at(176, 264)).centersActions).isFalse()
        assertThat(resolve(withHero, at(88, 264)).centersActions).isTrue()
        assertThat(
                resolve(MatrixCardContent(actions = action + action), at(264, 132)).centersActions
            )
            .isFalse()
    }

    @Test
    fun card_graphGivesUpItsCaptionsWhereTheyLeaveNoRoomForBars() {
        val graph =
            Graph(
                values = floatListOf(1f, 2f),
                labels = listOf("M", "T"),
                startLabel = ChartLabel("7 Day Avg"),
            )
        val content =
            MatrixCardContent(
                leading = Ring(progress = 0.5f),
                hero = graph,
                actions = listOf(TemplateText("Goal 55%")),
                slotSpacing = 8.dp,
            )
        fun hero(heightDp: Int, fontScale: Float = 1f) =
            resolve(content, at(264, heightDp), fontScale).hero as Graph?

        assertThat(hero(176)?.hasDescription).isTrue()
        assertThat(hero(154)?.hasDescription).isFalse()
        assertThat(hero(264, fontScale = 2f)?.hasDescription).isTrue()
        // Not even the bars have room.
        val short = resolve(content, at(264, 154), fontScale = 2f)
        assertThat(short.hero).isNull()
        assertThat(short.heroHeight).isNull()
    }

    @Test
    fun card_nonLinearSpToDpKeepsGraphAndCaptionsAtLargeFontScale() {
        val content =
            MatrixCardContent(
                leading = Ring(progress = 0.55f),
                primary = TemplateText("11,056"),
                secondary = TemplateText("Steps"),
                hero =
                    Graph(
                        values = floatListOf(1f, 2f),
                        labels = listOf("M", "T"),
                        startLabel = ChartLabel("7 Day Avg"),
                        endLabel = ChartLabel("13,843 steps"),
                    ),
                actions = listOf(TemplateText("Goal 55%")),
                slotSpacing = 8.dp,
                wideHeadline = true,
            )
        val measureHeadline: (WideEmphasizedFont, String, Float) -> Float = { _, text, sizeDp ->
            text.length * sizeDp * 0.62f
        }
        // Approximate API 34+ non-linear scaling where large headlines grow less than 2x.
        val nonLinear2x: (Float) -> Float = { sp ->
            when (sp) {
                40f -> 58.6f
                16f -> 32f
                12f -> 24f
                else -> sp * 2f
            }
        }
        val w4h4 =
            resolve(
                content,
                at(344, 264),
                fontScale = 2f,
                spToDp = nonLinear2x,
                headlineWidthDp = measureHeadline,
            )
        assertThat((w4h4.hero as Graph?)?.hasDescription).isTrue()

        val nonLinear15x: (Float) -> Float = { sp ->
            when (sp) {
                40f -> 49f
                16f -> 24f
                12f -> 18f
                else -> sp * 1.5f
            }
        }
        val w4h3 =
            resolve(
                content,
                at(344, 176),
                fontScale = 1.5f,
                spToDp = nonLinear15x,
                headlineWidthDp = measureHeadline,
            )
        assertThat(w4h3.hero).isNotNull()
    }

    @Test
    fun card_columnDropsActionsWhenHeroDoesNotFit() {
        val content =
            MatrixCardContent(
                leading = Ring(progress = 0.55f),
                primary = TemplateText("11,056"),
                secondary = TemplateText("Steps"),
                hero = Graph(floatListOf(1f, 2f), listOf("M", "T")),
                actions = listOf(TemplateText("Goal 55%")),
                slotSpacing = 6.dp,
                wideHeadline = true,
            )
        val card =
            resolve(
                content,
                at(88, 220),
                fontScale = 2f,
                headlineWidthDp = { _, text, sizeDp -> text.length * sizeDp * 0.62f },
            )
        assertThat(card.hero).isNull()
        assertThat(card.actions).isEmpty()
    }

    @Test
    fun card_graphOverlayIsOmittedOnTheLockScreen() {
        val content =
            MatrixCardContent(
                hero = Graph(floatListOf(0.5f, 1f), listOf("M", "T")),
                graphOverlay = GraphOverlay(listOf("5K", "10K"), "10K GOAL", goalFraction = 0.8f),
            )
        val home = resolve(content, at(352, 352))
        assertThat(home.graphLayout.goalLabel).isEqualTo("10K GOAL")
        assertThat(home.graphLayout.barValues).containsExactly("5K", "10K").inOrder()

        val locked = resolve(content, at(352, 352, AppWidgetSurface.MOBILE_LOCK_SCREEN))
        assertThat(locked.graphLayout.goalLabel).isNull()
        assertThat(locked.graphLayout.barValues).isEmpty()
    }

    @Test
    fun card_secondaryTextStaysUnderAHeadlineOnlyWhereBothFit() {
        fun content(actions: List<TemplateText> = emptyList()) =
            MatrixCardContent(
                leading = Ring(progress = 0.5f),
                secondary = TemplateText("Steps"),
                actions = actions,
                wideHeadline = true,
                compactHeader = true,
            )
        val nominal = resolve(content(), at(176, 88))
        assertThat(nominal.secondary).isNotNull()
        // 176 dp less the padding, the ring and the gap after it.
        assertThat(nominal.secondaryMaxWidth).isEqualTo(88.dp)

        // The lock screen's slot leaves 40 dp, less than both lines need.
        val short = resolve(content(), at(176, 56, AppWidgetSurface.MOBILE_LOCK_SCREEN))
        assertThat(short.secondary).isNull()

        // The supporting value keeps its place at a large font scale, and this text gives way.
        val withAction = content(listOf(TemplateText("Goal 55%")))
        assertThat(resolve(withAction, at(176, 132)).secondary).isNotNull()
        assertThat(resolve(withAction, at(176, 132), fontScale = 2f).secondary).isNull()
        assertThat(resolve(content(), at(176, 132), fontScale = 2f).secondary).isNotNull()
    }

    @Test
    fun card_footerIsOnlyOnThePlainCard() {
        val footer = TemplateText("Averaging more steps")
        val rail = CardQuickActions.AdaptiveRail(listOf(IconButton(GLYPH, "Refresh", ACTION)))
        assertThat(resolve(MatrixCardContent(footer = footer), at(264, 264)).footer).isNotNull()
        assertThat(
                resolve(MatrixCardContent(footer = footer, quickActions = rail), at(264, 264))
                    .footer
            )
            .isNull()
    }

    @Test
    fun card_footerGivesWayToTheBarsAndIsRedactedOnTheLockScreen() {
        val content =
            MatrixCardContent(
                leading = Ring(progress = 0.5f),
                hero = Graph(floatListOf(1f, 2f)),
                footer = TemplateText("Averaging more steps", sensitiveReplacement = "--"),
            )
        val tall = resolve(content, at(264, 264))
        val withoutFooter =
            resolve(MatrixCardContent(leading = content.leading, hero = content.hero), at(264, 264))
        assertThat(tall.footer?.value).isEqualTo("Averaging more steps")
        assertThat(tall.heroHeight!!).isLessThan(withoutFooter.heroHeight!!)
        assertThat(resolve(content, at(264, 160)).footer).isNull()
        assertThat(
                resolve(content, at(264, 264, AppWidgetSurface.MOBILE_LOCK_SCREEN)).footer?.value
            )
            .isEqualTo("--")
    }

    @Test
    fun card_primaryTextGrowsWithTheWidth() {
        val sizes = listOf(88, 176, 264, 352).map { resolve(MatrixCardContent(), at(it, 176)) }
        assertThat(sizes.map { it.primaryTextSize }).isEqualTo(listOf(20.sp, 20.sp, 30.sp, 40.sp))
    }

    @Test
    fun card_wideHeadlineKeepsItsDigitsInTheNextFontBeforeItIsShortened() {
        val wide = WideEmphasizedFont.GoogleSansFlexExtraWide
        val regular = WideEmphasizedFont.GoogleSansFlex
        fun card(widthDp: Int) =
            resolve(
                MatrixCardContent(
                    leading = Ring(progress = 0.5f),
                    primary = TemplateText("11,056"),
                    secondary = TemplateText("Steps"),
                    wideHeadline = true,
                ),
                at(widthDp, 132),
                headlineFontFor = { if (it == WidthTier.W4) wide else regular },
                // Close to the real widths, about 198 and 148 dp for "11,056" at 40 sp.
                headlineWidthDp = { font, text, sizeDp ->
                    text.length * sizeDp * if (font == wide) 0.83f else 0.62f
                },
            )

        for ((widthDp, font) in listOf(352 to wide, 328 to regular, 308 to regular)) {
            assertThat(card(widthDp).headlineFont).isEqualTo(font)
            assertThat((card(widthDp).primary as TemplateText).value).isEqualTo("11,056")
        }
        assertThat((card(224).primary as TemplateText).value).isEqualTo("11056")
    }

    @Test
    fun card_wideHeadlineIsDrawnWithTheBackendsFontIncludingCompactHeaders() {
        fun font(content: MatrixCardContent) =
            resolve(content, at(352, 132), headlineFontFor = { WideEmphasizedFont.RobotoFlex })
                .headlineFont

        assertThat(font(MatrixCardContent(wideHeadline = true)))
            .isEqualTo(WideEmphasizedFont.RobotoFlex)
        assertThat(font(MatrixCardContent(wideHeadline = true, compactHeader = true)))
            .isEqualTo(WideEmphasizedFont.RobotoFlex)
        assertThat(font(MatrixCardContent(compactHeader = true))).isNull()
        assertThat(font(MatrixCardContent())).isNull()
    }

    @Test
    fun card_rowHeaderShortensThePrimaryTextToItsBudgetAtTheFontScale() {
        val content =
            MatrixCardContent(leading = Ring(progress = 0.5f), primary = TemplateText("11,056"))

        assertThat((resolve(content, at(176, 88)).primary as TemplateText).value)
            .isEqualTo("11,056")
        val scaled = resolve(content, at(176, 88), fontScale = 1.6f)
        assertThat((scaled.primary as TemplateText).value).isEqualTo("11K")
    }

    @Test
    fun card_rowHeaderShortensThePrimaryTextToItsBudget() {
        val card =
            resolve(
                MatrixCardContent(
                    leading = Ring(progress = 0.5f),
                    primary = TemplateText("1,234,567"),
                    secondary = TemplateText("Steps"),
                ),
                at(176, 132),
            )

        val primary = card.primary as TemplateText
        assertThat(primary.value).isNotEqualTo("1,234,567")
        assertThat(primary.value.length).isLessThan("1,234,567".length)
    }

    @Test
    fun card_rowHeaderCapsALongSecondaryTextBeforeItSqueezesThePrimaryText() {
        val card =
            resolve(
                MatrixCardContent(
                    primary = TemplateText("11,056"),
                    secondary = TemplateText("Steps walked since midnight on all of your devices"),
                ),
                at(348, 132),
            )

        // 348 dp wide less 2 x 12 dp padding leaves 324 dp, of which the secondary takes 40%.
        assertThat(card.secondaryMaxWidth).isEqualTo((324f * 0.4f).dp)
        assertThat((card.primary as TemplateText).value).isEqualTo("11,056")
    }

    @Test
    fun card_stackedSecondaryTextIsNotCapped() {
        val card =
            resolve(
                MatrixCardContent(primary = TemplateText("1"), secondary = TemplateText("Steps")),
                at(88, 176),
            )

        assertThat(card.stacked).isTrue()
        assertThat(card.secondaryMaxWidth).isNull()
    }

    @Test
    fun card_trailingEmptyActionsAreTrimmed() {
        val action = TemplateText("3,118 to go")
        val card =
            resolve(
                MatrixCardContent(
                    primary = TemplateText("11,056"),
                    actions = listOf(null, action, null),
                ),
                at(348, 132),
            )

        assertThat(card.actions).containsExactly(null, action).inOrder()
    }

    @Test
    fun card_emptyPrimaryStaysEmpty() {
        val card = resolve(MatrixCardContent(secondary = TemplateText("Steps")), at(348, 132))

        assertThat(card.primary).isNull()
    }

    @Test
    fun card_withEverySlotEmptyResolvesToAnEmptyCard() {
        val card = resolve(MatrixCardContent(actions = listOf(null, null)), at(348, 176))

        assertThat(card.leading).isNull()
        assertThat(card.primary).isNull()
        assertThat(card.secondary).isNull()
        assertThat(card.hero).isNull()
        assertThat(card.actions).isEmpty()
        assertThat(card.padding).isEqualTo(12.dp)
    }

    @Test
    fun card_carriesTheTiersItWasLaidOutAt() {
        val card = resolve(MatrixCardContent(primary = TemplateText("1")), at(264, 176))

        assertThat(card.tiers).isEqualTo(SizeTiers(WidthTier.W3, HeightTier.H3))
    }

    @Test
    fun card_sensitiveTextIsReplacedOnlyOnTheLockScreen() {
        val content =
            MatrixCardContent(
                primary = TemplateText("6 / 8", sensitiveReplacement = "-- / 8"),
                secondary = TemplateText("Glasses", sensitiveReplacement = "Water"),
                actions = listOf(TemplateText("2 to go", sensitiveReplacement = "Keep going")),
            )

        val home = resolve(content, at(348, 132))
        assertThat((home.primary as TemplateText).value).isEqualTo("6 / 8")
        assertThat((home.secondary as TemplateText).value).isEqualTo("Glasses")
        assertThat((home.actions.single() as TemplateText).value).isEqualTo("2 to go")

        val locked = resolve(content, at(348, 132, AppWidgetSurface.MOBILE_LOCK_SCREEN))
        assertThat((locked.primary as TemplateText).value).isEqualTo("-- / 8")
        assertThat((locked.secondary as TemplateText).value).isEqualTo("Water")
        assertThat((locked.actions.single() as TemplateText).value).isEqualTo("Keep going")
    }

    @Test
    fun card_sensitiveGraphLabelIsKeptOffTheLockScreen() {
        val graph =
            Graph(
                values = floatListOf(1f, 2f),
                startLabel = ChartLabel("13,843", icon = GLYPH, sensitiveReplacement = "--"),
            )

        assertThat(resolveHero(graph, AppWidgetSurface.MOBILE_HOME_SCREEN)).isSameInstanceAs(graph)
    }

    @Test
    fun card_lockScreenReplacesOnlyTheSensitiveGraphLabel() {
        val unredactedEnd = ChartLabel("7 Day Avg", icon = 2)
        val graph =
            Graph(
                values = floatListOf(0.4f, 1.0f),
                labels = listOf("M", "T"),
                goal = 1.0f,
                emphasized = booleanArrayOf(true, false),
                dotted = true,
                startLabel = ChartLabel("13,843", icon = GLYPH, sensitiveReplacement = "--"),
                endLabel = unredactedEnd,
            )

        val locked = resolveHero(graph, AppWidgetSurface.MOBILE_LOCK_SCREEN)

        assertThat(locked.startLabel).isEqualTo(ChartLabel("--"))
        assertThat(locked.endLabel).isSameInstanceAs(unredactedEnd)
        assertThat(locked.values).isEqualTo(graph.values)
        assertThat(locked.labels).isEqualTo(graph.labels)
        assertThat(locked.goal).isEqualTo(graph.goal)
        assertThat(locked.emphasized).isEqualTo(graph.emphasized)
        assertThat(locked.dotted).isTrue()
    }

    @Test
    fun card_lockScreenReplacesBothSensitiveGraphLabels() {
        val graph =
            Graph(
                values = floatListOf(1f, 2f),
                startLabel = ChartLabel("Avg 12k", sensitiveReplacement = "Avg"),
                endLabel = ChartLabel("+10%", icon = GLYPH, sensitiveReplacement = "--"),
            )

        val locked = resolveHero(graph, AppWidgetSurface.MOBILE_LOCK_SCREEN)

        assertThat(locked.startLabel).isEqualTo(ChartLabel("Avg"))
        assertThat(locked.endLabel).isEqualTo(ChartLabel("--"))
    }

    @Test
    fun card_lockScreenReplacesASensitiveEndLabelWithoutAStartLabel() {
        val graph =
            Graph(
                values = floatListOf(1f, 2f),
                endLabel = ChartLabel("13,843", icon = GLYPH, sensitiveReplacement = "--"),
            )

        val locked = resolveHero(graph, AppWidgetSurface.MOBILE_LOCK_SCREEN)

        assertThat(locked.startLabel).isNull()
        assertThat(locked.endLabel).isEqualTo(ChartLabel("--"))
    }

    @Test
    fun card_lockScreenKeepsAGraphWithoutSensitiveLabels() {
        val graph =
            Graph(
                values = floatListOf(1f, 2f),
                startLabel = ChartLabel("7 Day Avg"),
                endLabel = ChartLabel("13,843", icon = GLYPH),
            )

        assertThat(resolveHero(graph, AppWidgetSurface.MOBILE_LOCK_SCREEN)).isSameInstanceAs(graph)
    }

    @Test
    fun card_lockScreenKeepsAGraphWithoutLabels() {
        val graph = Graph(values = floatListOf(1f, 2f))

        assertThat(resolveHero(graph, AppWidgetSurface.MOBILE_LOCK_SCREEN)).isSameInstanceAs(graph)
    }

    @Test
    fun bulb_spansTheShorterSideAndNeverCollapses() {
        val ring = ContainedRing(progress = 0.5f, value = "42")

        assertThat(resolve(MatrixBulbContent(ring), at(88, 120)).containerSize).isEqualTo(88.dp)
        assertThat(resolve(MatrixBulbContent(ring), at(0, 0)).containerSize).isEqualTo(48.dp)
    }

    @Test
    fun bulb_sensitiveValueIsReplacedOnlyOnTheLockScreen() {
        val content =
            MatrixBulbContent(
                ContainedRing(progress = 0.75f, value = "6 / 8", sensitiveReplacement = "-- / 8")
            )

        val home = resolve(content, at(88, 88)).component as ContainedRing
        assertThat(home.value).isEqualTo("6 / 8")

        val locked =
            resolve(content, at(88, 88, AppWidgetSurface.MOBILE_LOCK_SCREEN)).component
                as ContainedRing
        assertThat(locked.value).isEqualTo("-- / 8")
        assertThat(locked.progress).isEqualTo(0.75f)
    }

    @Test
    fun card_compactCardUsesItsLeadingAndPrimaryTextSizes() {
        val card =
            resolve(
                MatrixCardContent(
                    leading = Icon(icon = GLYPH),
                    primary = TemplateText("Start a run"),
                    padding = 0.dp,
                    leadingSize = 16.dp,
                    primaryTextSize = 14.sp,
                ),
                at(168, 28, AppWidgetSurface.MOBILE_LOCK_SCREEN),
            )

        assertThat(card.padding).isEqualTo(0.dp)
        assertThat(card.leadingSize).isEqualTo(16.dp)
        assertThat(card.primaryTextSize).isEqualTo(14.sp)
        assertThat((card.primary as TemplateText).value).isEqualTo("Start a run")
    }

    @Test
    fun card_rejectsNegativeLeadingSizeOrNonPositivePrimaryTextSize() {
        assertThrows(IllegalArgumentException::class.java) {
            MatrixCardContent(leadingSize = (-1).dp)
        }
        assertThrows(IllegalArgumentException::class.java) {
            MatrixCardContent(primaryTextSize = 0.sp)
        }
        assertThrows(IllegalArgumentException::class.java) {
            MatrixCardContent(primaryTextSize = (-1).sp)
        }
        assertThat(MatrixCardContent(leadingSize = 0.dp).leadingSize).isEqualTo(0.dp)
    }

    @Test
    fun card_compactHeaderGivesTheSecondaryTextTheLineUnderThePrimaryText() {
        val card =
            resolve(
                MatrixCardContent(
                    leading = Icon(icon = GLYPH),
                    primary = TemplateText("1,234,567"),
                    secondary = TemplateText("Steps walked since midnight"),
                    leadingSize = 40.dp,
                    primaryTextSize = 16.sp,
                ),
                at(176, 88),
            )

        // 176 dp less 2 x 12 dp padding, a 40 dp icon and an 8 dp gap leaves 104 dp for both lines.
        assertThat(card.compactHeader).isTrue()
        assertThat(card.secondaryMaxWidth).isEqualTo(104.dp)
        assertThat((card.primary as TemplateText).value).isEqualTo("1,234,567")
    }

    @Test
    fun card_stackedHeaderShrinksAnOverriddenLeadingSizeToItsColumn() {
        val card =
            resolve(
                MatrixCardContent(leading = Icon(icon = GLYPH), leadingSize = 100.dp),
                at(88, 176),
            )

        // 88 dp wide less 2 x 8 dp padding leaves 72 dp for the leading component.
        assertThat(card.stacked).isTrue()
        assertThat(card.leadingSize).isEqualTo(72.dp)
    }

    @Test
    fun card_carriesItsInteractiveComponents() {
        val button = IconButton(GLYPH, "More", ACTION)
        val grid = IconGrid(listOf(IconTile(GLYPH, "Run", ACTION)), columns = 2, rows = 1)
        val card = resolve(MatrixCardContent(hero = grid, actions = listOf(button)), at(348, 132))

        assertThat(card.hero).isSameInstanceAs(grid)
        assertThat(card.actions.single()).isSameInstanceAs(button)
    }

    @Test
    fun card_trailingTakesTheDefaultButtonSizeOutOfTheRow() {
        val button = IconButton(GLYPH, "Other workouts", ACTION)
        fun content(trailing: IconButton?) =
            MatrixCardContent(
                leading = Icon(GLYPH),
                primary = TemplateText("1,234,567"),
                trailing = trailing,
                leadingSize = 40.dp,
                primaryTextSize = 16.sp,
            )

        val without = resolve(content(trailing = null), at(176, 88))
        val with = resolve(content(trailing = button), at(176, 88))

        assertThat(with.trailing).isSameInstanceAs(button)
        // Contained trailing buttons keep the full 56 dp pill height independent of leadingSize.
        assertThat(with.trailingSize).isEqualTo(MatrixDefaults.LeadingSize)
        assertThat(without.trailing).isNull()
        assertThat(without.trailingSize).isEqualTo(0.dp)
        // 176 dp less 2 x 12 dp padding, a 40 dp icon and an 8 dp gap leaves 104 dp for the
        // metric, or 32 dp with a 64 dp trailing pill + 8 dp gap: too narrow for it at 16 sp.
        assertThat((without.primary as TemplateText).value).isEqualTo("1,234,567")
        assertThat((with.primary as TemplateText).value).isNotEqualTo("1,234,567")
    }

    @Test
    fun card_containedTrailingButtonShrinksWithLeadingInShortContainers() {
        val content =
            MatrixCardContent(
                leading = Icon(GLYPH),
                primary = TemplateText("Workout"),
                trailing = IconButton(GLYPH, "Start", ACTION),
                padding = 12.dp,
                leadingSize = 56.dp,
            )

        val nominal = resolve(content, at(264, 88))
        assertThat(nominal.leadingSize).isEqualTo(56.dp)
        assertThat(nominal.trailingSize).isEqualTo(56.dp)

        // Tight H1 cell (76 - 24 = 52 dp content height) shrinks both slots together.
        val tight = resolve(content, at(264, 76))
        assertThat(tight.leadingSize).isEqualTo(52.dp)
        assertThat(tight.trailingSize).isEqualTo(52.dp)

        // With default padding and a small leading icon, the 56 dp contained trailing button
        // still yields padding first before shrinking.
        val smallLeading =
            MatrixCardContent(
                leading = Icon(GLYPH),
                primary = TemplateText("Workout"),
                trailing = IconButton(GLYPH, "Start", ACTION),
                leadingSize = 20.dp,
            )
        val tightDefaultPadding = resolve(smallLeading, at(176, 76))
        assertThat(tightDefaultPadding.bottomPadding).isEqualTo(10.dp)
        assertThat(tightDefaultPadding.trailingSize).isEqualTo(56.dp)

        val shortDefaultPadding =
            resolve(smallLeading, at(176, 56, AppWidgetSurface.MOBILE_LOCK_SCREEN))
        assertThat(shortDefaultPadding.bottomPadding).isEqualTo(8.dp)
        assertThat(shortDefaultPadding.trailingSize).isEqualTo(40.dp)
    }

    @Test
    fun card_stackedHeaderHidesTheTrailingComponent() {
        val card =
            resolve(
                MatrixCardContent(
                    primary = TemplateText("Start"),
                    trailing = IconButton(GLYPH, "More", ACTION),
                ),
                at(88, 176),
            )

        assertThat(card.stacked).isTrue()
        assertThat(card.trailing).isNull()
    }

    @Test
    fun card_sensitiveTrailingDescriptionIsReplacedOnTheLockScreen() {
        val content =
            MatrixCardContent(
                primary = TemplateText("Favorites"),
                trailing = IconButton(GLYPH, "Call Alex", ACTION, sensitiveReplacement = "Call"),
            )

        val home = resolve(content, at(348, 132)).trailing as IconButton
        val locked =
            resolve(content, at(348, 132, AppWidgetSurface.MOBILE_LOCK_SCREEN)).trailing
                as IconButton
        assertThat(home.contentDescription).isEqualTo("Call Alex")
        assertThat(locked.contentDescription).isEqualTo("Call")
        assertThat(locked.action).isEqualTo(ACTION)
    }

    @Test
    fun card_redactedGridKeepsItsHeroTileAndResetsSensitiveActiveState() {
        val grid =
            IconGrid(
                listOf(
                    IconTile(
                        GLYPH,
                        "Call Alex",
                        ACTION,
                        sensitiveReplacement = "Call",
                        isActive = true,
                    ),
                    IconTile(GLYPH, "Run", ACTION, isActive = true),
                ),
                columns = 3,
                rows = 1,
                heroFirstTile = true,
            )

        val home = resolve(MatrixCardContent(hero = grid), at(348, 176)).hero as IconGrid
        assertThat(home).isSameInstanceAs(grid)
        assertThat(home.tiles[0].isActive).isTrue()

        val locked =
            resolve(
                    MatrixCardContent(hero = grid),
                    at(348, 176, AppWidgetSurface.MOBILE_LOCK_SCREEN),
                )
                .hero as IconGrid

        assertThat(locked).isNotSameInstanceAs(grid)
        assertThat(locked.tiles[0].label).isEqualTo("Call")
        assertThat(locked.tiles[0].isActive).isFalse()
        assertThat(locked.tiles[1].isActive).isTrue()
        assertThat(locked.heroFirstTile).isTrue()
    }

    @Test
    fun card_sensitiveButtonTextIsReplacedOnlyOnTheLockScreen() {
        val content =
            MatrixCardContent(
                hero =
                    IconGrid(
                        listOf(
                            IconTile(GLYPH, "Call Alex", ACTION, sensitiveReplacement = "Call"),
                            IconTile(GLYPH, "Run", ACTION),
                        ),
                        columns = 2,
                        rows = 1,
                        showLabels = false,
                    ),
                actions =
                    listOf(
                        IconButton(GLYPH, "Message Alex", ACTION, sensitiveReplacement = "Message")
                    ),
            )

        val home = resolve(content, at(348, 176))
        val homeGrid = home.hero as IconGrid
        assertThat(homeGrid.tiles.map { it.label }).containsExactly("Call Alex", "Run")
        assertThat((home.actions[0] as IconButton).contentDescription).isEqualTo("Message Alex")

        val locked = resolve(content, at(348, 176, AppWidgetSurface.MOBILE_LOCK_SCREEN))
        val lockedGrid = locked.hero as IconGrid
        assertThat(lockedGrid.tiles.map { it.label }).containsExactly("Call", "Run")
        assertThat(lockedGrid.tiles.map { it.action }).containsExactly(ACTION, ACTION)
        assertThat(lockedGrid.columns).isEqualTo(2)
        assertThat(lockedGrid.showLabels).isFalse()
        val lockedButton = locked.actions[0] as IconButton
        assertThat(lockedButton.contentDescription).isEqualTo("Message")
        assertThat(lockedButton.action).isEqualTo(ACTION)

        val nonSensitiveGrid =
            IconGrid(listOf(IconTile(GLYPH, "Run", ACTION)), columns = 1, rows = 1)
        assertThat(
                resolve(
                        MatrixCardContent(hero = nonSensitiveGrid),
                        at(348, 176, AppWidgetSurface.MOBILE_LOCK_SCREEN),
                    )
                    .hero
            )
            .isSameInstanceAs(nonSensitiveGrid)
    }

    @Test
    fun card_tileSubtitleIsReplacedOnlyOnTheLockScreen() {
        val content =
            MatrixCardContent(
                hero =
                    IconGrid(
                        listOf(
                            IconTile(
                                GLYPH,
                                "Home Alarm",
                                ACTION,
                                subtitle =
                                    TemplateText("Code 1234", sensitiveReplacement = "Armed"),
                            ),
                            IconTile(GLYPH, "Garage Door", subtitle = TemplateText("Open")),
                        ),
                        columns = 2,
                        rows = 1,
                    )
            )

        val home = resolve(content, at(348, 176)).hero as IconGrid
        assertThat(home.tiles.map { it.subtitle?.value }).containsExactly("Code 1234", "Open")
        assertThat(home.tiles.map { it.isActive }).containsExactly(true, true)

        val locked =
            resolve(content, at(348, 176, AppWidgetSurface.MOBILE_LOCK_SCREEN)).hero as IconGrid
        assertThat(locked.tiles.map { it.label }).containsExactly("Home Alarm", "Garage Door")
        assertThat(locked.tiles.map { it.subtitle?.value }).containsExactly("Armed", "Open")
        assertThat(locked.tiles.map { it.isActive }).containsExactly(false, true).inOrder()
        // A tile with nothing sensitive is kept as it is.
        assertThat(locked.tiles[1]).isSameInstanceAs((content.hero as IconGrid).tiles[1])
    }

    @Test
    fun card_redactedTileDropsCallbackActionAndSubtitleStrikethrough() {
        val callback = GlanceAdaptiveAction.CallbackAction<TestNoOpActionCallback>()
        val deeplink = GlanceAdaptiveAction.DeeplinkAction(mock<Uri>())
        val content =
            MatrixCardContent(
                hero =
                    IconGrid(
                        listOf(
                            IconTile(
                                GLYPH,
                                "Front Door",
                                action = callback,
                                sensitiveReplacement = "Door",
                                subtitle = TemplateText("Main floor", isStruckThrough = true),
                                isActive = true,
                            ),
                            IconTile(
                                GLYPH,
                                "Home Alarm",
                                action = callback,
                                subtitle =
                                    TemplateText(
                                        "Disarmed",
                                        sensitiveReplacement = "Status",
                                        isStruckThrough = true,
                                    ),
                                isActive = true,
                            ),
                            IconTile(
                                GLYPH,
                                "Garage Door",
                                action = ACTION,
                                sensitiveReplacement = "Garage",
                                isActive = true,
                            ),
                            IconTile(
                                GLYPH,
                                "Thermostat",
                                action = deeplink,
                                sensitiveReplacement = "Climate",
                                isActive = true,
                            ),
                            IconTile(
                                GLYPH,
                                "Lights",
                                action = callback,
                                subtitle = TemplateText("Off", isStruckThrough = true),
                                isActive = true,
                            ),
                        ),
                        columns = 4,
                        rows = 2,
                    )
            )

        val home = resolve(content, at(348, 264)).hero as IconGrid
        assertThat(home.tiles[0].action).isEqualTo(callback)
        assertThat(home.tiles[0].subtitle?.isStruckThrough).isTrue()
        assertThat(home.tiles[1].action).isEqualTo(callback)
        assertThat(home.tiles[1].subtitle?.isStruckThrough).isTrue()

        val locked =
            resolve(content, at(348, 264, AppWidgetSurface.MOBILE_LOCK_SCREEN)).hero as IconGrid
        // Label-sensitive tile drops background CallbackAction and unredacted subtitle
        // strikethrough.
        assertThat(locked.tiles[0].label).isEqualTo("Door")
        assertThat(locked.tiles[0].action).isNull()
        assertThat(locked.tiles[0].subtitle?.value).isEqualTo("Main floor")
        assertThat(locked.tiles[0].subtitle?.isStruckThrough).isFalse()
        assertThat(locked.tiles[0].isActive).isFalse()
        // Subtitle-only-sensitive tile also drops CallbackAction, strikethrough, and active state.
        assertThat(locked.tiles[1].label).isEqualTo("Home Alarm")
        assertThat(locked.tiles[1].action).isNull()
        assertThat(locked.tiles[1].subtitle?.value).isEqualTo("Status")
        assertThat(locked.tiles[1].subtitle?.isStruckThrough).isFalse()
        assertThat(locked.tiles[1].isActive).isFalse()
        // Sensitive tiles with Activity launches (LaunchAction & DeeplinkAction) keep their
        // actions.
        assertThat(locked.tiles[2].label).isEqualTo("Garage")
        assertThat(locked.tiles[2].action).isEqualTo(ACTION)
        assertThat(locked.tiles[2].isActive).isFalse()
        assertThat(locked.tiles[3].label).isEqualTo("Climate")
        assertThat(locked.tiles[3].action).isEqualTo(deeplink)
        assertThat(locked.tiles[3].isActive).isFalse()
        // Non-sensitive tile stays completely unchanged.
        assertThat(locked.tiles[4]).isSameInstanceAs((content.hero as IconGrid).tiles[4])
    }

    @Test
    fun bulb_iconButtonContentDescriptionIsReplacedOnlyOnTheLockScreen() {
        val button = IconButton(GLYPH, "Call Alex", ACTION, sensitiveReplacement = "Call")

        assertThat(resolve(MatrixBulbContent(button), at(88, 88)).component)
            .isSameInstanceAs(button)
        val locked =
            resolve(MatrixBulbContent(button), at(88, 88, AppWidgetSurface.MOBILE_LOCK_SCREEN))
                .component as IconButton
        assertThat(locked.contentDescription).isEqualTo("Call")
        assertThat(locked.icon).isEqualTo(GLYPH)
        assertThat(locked.action).isEqualTo(ACTION)
    }

    @Test
    fun card_preservesStruckThroughAcrossPrimaryFitToAndDropsOnLockScreenRedaction() {
        val fitted =
            resolve(
                MatrixCardContent(
                    leading = Icon(GLYPH),
                    primary = TemplateText("1,234,567", isStruckThrough = true),
                    trailing = IconButton(GLYPH, "More", ACTION),
                    leadingSize = 40.dp,
                    primaryTextSize = 16.sp,
                ),
                at(176, 88),
            )
        val fittedPrimary = fitted.primary as TemplateText
        assertThat(fittedPrimary.value).isNotEqualTo("1,234,567")
        assertThat(fittedPrimary.isStruckThrough).isTrue()

        val locked =
            resolve(
                MatrixCardContent(
                    primary =
                        TemplateText(
                            "Secret",
                            sensitiveReplacement = "Hidden",
                            isStruckThrough = true,
                        ),
                    secondary =
                        TemplateText(
                            "10:00",
                            sensitiveReplacement = "Time",
                            isStruckThrough = true,
                        ),
                ),
                at(348, 132, AppWidgetSurface.MOBILE_LOCK_SCREEN),
            )
        val lockedPrimary = locked.primary as TemplateText
        val lockedSecondary = locked.secondary as TemplateText
        assertThat(lockedPrimary.value).isEqualTo("Hidden")
        assertThat(lockedPrimary.isStruckThrough).isFalse()
        assertThat(lockedSecondary.value).isEqualTo("Time")
        assertThat(lockedSecondary.isStruckThrough).isFalse()
    }

    @Test
    fun cardAndBulb_preserveUncontainedIconButtonAcrossLockScreenRedaction() {
        val button =
            IconButton(GLYPH, "Call Alex", ACTION, sensitiveReplacement = "Call", contained = false)

        val lockedCardTrailing =
            resolve(
                    MatrixCardContent(primary = TemplateText("Favorites"), trailing = button),
                    at(348, 132, AppWidgetSurface.MOBILE_LOCK_SCREEN),
                )
                .trailing as IconButton
        assertThat(lockedCardTrailing.contentDescription).isEqualTo("Call")
        assertThat(lockedCardTrailing.contained).isFalse()

        val lockedBulbButton =
            resolve(MatrixBulbContent(button), at(88, 88, AppWidgetSurface.MOBILE_LOCK_SCREEN))
                .component as IconButton
        assertThat(lockedBulbButton.contentDescription).isEqualTo("Call")
        assertThat(lockedBulbButton.contained).isFalse()
    }

    @Test
    fun card_itemListRedactionPreservesLayoutAndItemMetadata() {
        val leadingIcon = Icon(GLYPH, "Check")
        val trailingIcon = Icon(GLYPH, "Video")
        val tertiaryIcon = Icon(GLYPH)
        val trailingChip = Badge("New")
        val sensitiveCompact =
            ListItem.Compact(
                title =
                    TemplateText(
                        "Salary review",
                        sensitiveReplacement = "Busy",
                        isStruckThrough = true,
                    ),
                subtitle = TemplateText("10:00", isStruckThrough = true),
                tertiaryText = TemplateText("Room 204", sensitiveReplacement = "Office"),
                tertiaryIcon = tertiaryIcon,
                leadingIcon = leadingIcon,
                trailingChip = trailingChip,
                action = ACTION,
                style = ListItemStyle.Focused,
            )
        val plainCompact =
            ListItem.Compact(
                title = TemplateText("Team Lunch", isStruckThrough = true),
                trailingIcon = trailingIcon,
                action = ACTION,
            )
        val sensitiveCheckbox =
            ListItem.Checkbox(
                title = TemplateText("Buy birthday gift", sensitiveReplacement = "Task"),
                isChecked = true,
                action = ACTION,
            )
        val sensitiveCard =
            ListItem.DetailCard(
                title = TemplateText("Passcodes", sensitiveReplacement = "Note"),
                body = TemplateText("1234", sensitiveReplacement = "Hidden"),
                action = ACTION,
                style = ListItemStyle.Neutral,
            )
        val plainChecklistEntry =
            ListItem.DetailCard.ChecklistEntry(
                TemplateText("Flour", isStruckThrough = true),
                isChecked = true,
            )
        val sensitiveChecklistCard =
            ListItem.DetailCard(
                title = TemplateText("Bread"),
                checklistItems =
                    listOf(
                        plainChecklistEntry,
                        ListItem.DetailCard.ChecklistEntry(
                            TemplateText("Secret spice", sensitiveReplacement = "Ingredient"),
                            isChecked = true,
                        ),
                    ),
            )
        val plainDivider = ListItem.Divider(title = TemplateText("TOMORROW"))
        val sensitiveDivider =
            ListItem.Divider(title = TemplateText("Q4 REVIEW", sensitiveReplacement = "UPCOMING"))
        val list =
            ItemList(
                items =
                    listOf(
                        sensitiveCompact,
                        plainCompact,
                        sensitiveCheckbox,
                        sensitiveCard,
                        sensitiveChecklistCard,
                        plainDivider,
                        sensitiveDivider,
                    ),
                isScrollable = false,
                showTertiaryText = true,
                layoutMode = ItemListLayoutMode.Default,
            )
        val content =
            MatrixCardContent(
                primary = TemplateText("Today"),
                trailing =
                    IconButton(
                        GLYPH,
                        "Refresh",
                        ACTION,
                        sensitiveReplacement = "Action",
                        contained = false,
                    ),
                liveResize = LiveResizeSpec(collapseHeaderInCompactHeight = true),
                hero = list,
            )

        // Unlocked surfaces return the exact same ItemList instance without copying.
        val unlocked = resolve(content, at(176, 88))
        assertThat(unlocked.hero).isSameInstanceAs(list)

        val resolved = resolve(content, at(176, 88, AppWidgetSurface.MOBILE_LOCK_SCREEN))
        assertThat(resolved.liveResize?.collapseHeaderInCompactHeight).isTrue()
        val lockedTrailing = resolved.trailing as IconButton
        assertThat(lockedTrailing.contentDescription).isEqualTo("Action")
        assertThat(lockedTrailing.contained).isFalse()
        val lockedList = resolved.hero as ItemList
        assertThat(lockedList.isScrollable).isFalse()
        assertThat(lockedList.showTertiaryText).isTrue()
        assertThat(lockedList.layoutMode).isEqualTo(ItemListLayoutMode.Default)

        val lockedFirst = lockedList.items[0] as ListItem.Compact
        assertThat(lockedFirst.title.value).isEqualTo("Busy")
        // Redacted rows drop strikethrough across all fields (including unredacted siblings) so
        // declined/completed state is not leaked.
        assertThat(lockedFirst.title.isStruckThrough).isFalse()
        assertThat(lockedFirst.subtitle?.value).isEqualTo("10:00")
        assertThat(lockedFirst.subtitle?.isStruckThrough).isFalse()
        assertThat(lockedFirst.tertiaryText?.value).isEqualTo("Office")
        assertThat(lockedFirst.tertiaryIcon).isEqualTo(tertiaryIcon)
        assertThat(lockedFirst.leadingIcon).isEqualTo(leadingIcon)
        assertThat(lockedFirst.trailingChip).isEqualTo(trailingChip)
        assertThat(lockedFirst.action).isEqualTo(ACTION)
        assertThat(lockedFirst.style).isEqualTo(ListItemStyle.Focused)
        val lockedCheckbox = lockedList.items[2] as ListItem.Checkbox
        assertThat(lockedCheckbox.title.value).isEqualTo("Task")
        // Redacted checkable items reset isChecked and drop action so obscured lock-screen boxes
        // neither leak completion state nor toggle real state while locked.
        assertThat(lockedCheckbox.isChecked).isFalse()
        assertThat(lockedCheckbox.action).isNull()

        val lockedCard = lockedList.items[3] as ListItem.DetailCard
        assertThat(lockedCard.title.value).isEqualTo("Note")
        assertThat(lockedCard.body?.value).isEqualTo("Hidden")
        assertThat(lockedCard.style).isEqualTo(ListItemStyle.Neutral)

        val lockedChecklistCard = lockedList.items[4] as ListItem.DetailCard
        assertThat(lockedChecklistCard.title.value).isEqualTo("Bread")
        assertThat(lockedChecklistCard.checklistItems[0]).isSameInstanceAs(plainChecklistEntry)
        assertThat(lockedChecklistCard.checklistItems[0].isChecked).isTrue()
        assertThat(lockedChecklistCard.checklistItems[1].text.value).isEqualTo("Ingredient")
        assertThat(lockedChecklistCard.checklistItems[1].isChecked).isFalse()

        val lockedSensitiveDivider = lockedList.items[6] as ListItem.Divider
        assertThat(lockedSensitiveDivider.title.value).isEqualTo("UPCOMING")

        // Non-sensitive items (including strikethrough) and dividers are reused as-is.
        assertThat(lockedList.items[1]).isSameInstanceAs(plainCompact)
        assertThat(lockedList.items[1].title.isStruckThrough).isTrue()
        assertThat(lockedList.items[5]).isSameInstanceAs(plainDivider)

        // An ItemList with no sensitive fields returns itself on the lock screen too.
        val nonSensitiveList = ItemList(listOf(plainCompact, plainDivider))
        val lockedPlain =
            resolve(
                MatrixCardContent(hero = nonSensitiveList),
                at(176, 88, AppWidgetSurface.MOBILE_LOCK_SCREEN),
            )
        assertThat(lockedPlain.hero).isSameInstanceAs(nonSensitiveList)
    }

    @Test
    fun card_compactHeaderValidationPaddingBudgetAndUncontainedTrailingSizing() {
        assertThrows(IllegalArgumentException::class.java) {
            MatrixCardContent(headerHorizontalPadding = (-1).dp)
        }
        assertThrows(IllegalArgumentException::class.java) {
            MatrixCardContent(leadingSize = 40.dp, compactHeader = false)
        }

        // headerHorizontalPadding deducts from both primary and beside secondary width budgets,
        // and is zeroed on stacked W1 headers.
        val unpadded =
            resolve(
                MatrixCardContent(
                    primary = TemplateText("123456"),
                    secondary = TemplateText("Steps"),
                ),
                at(220, 176),
            )
        val padded =
            resolve(
                MatrixCardContent(
                    primary = TemplateText("123456"),
                    secondary = TemplateText("Steps"),
                    headerHorizontalPadding = 16.dp,
                ),
                at(220, 176),
            )
        assertThat(padded.headerHorizontalPadding).isEqualTo(16.dp)
        assertThat(padded.secondaryMaxWidth!!.value).isLessThan(unpadded.secondaryMaxWidth!!.value)

        val unpaddedPrimary =
            resolve(
                MatrixCardContent(
                    leading = Icon(GLYPH),
                    primary = TemplateText("1,234,567"),
                    leadingSize = 40.dp,
                    primaryTextSize = 16.sp,
                ),
                at(176, 88),
            )
        val paddedPrimary =
            resolve(
                MatrixCardContent(
                    leading = Icon(GLYPH),
                    primary = TemplateText("1,234,567"),
                    leadingSize = 40.dp,
                    primaryTextSize = 16.sp,
                    headerHorizontalPadding = 24.dp,
                ),
                at(176, 88),
            )
        assertThat((unpaddedPrimary.primary as TemplateText).value).isEqualTo("1,234,567")
        assertThat((paddedPrimary.primary as TemplateText).value).isNotEqualTo("1,234,567")
        val stackedPadded =
            resolve(
                MatrixCardContent(
                    primary = TemplateText("Title"),
                    headerHorizontalPadding = 16.dp,
                ),
                at(88, 176),
            )
        assertThat(stackedPadded.stacked).isTrue()
        assertThat(stackedPadded.headerHorizontalPadding).isEqualTo(0.dp)

        // Uncontained trailing buttons budget narrower width (40dp vs 64dp) and shrink to 24dp at
        // H1 only on compact headers (standard H1 headers already enforce 56dp minHeight and keep
        // the full 40dp touch target). Contained trailing buttons keep 56dp even alongside a small
        // leading icon.
        val containedCard =
            MatrixCardContent(
                leading = Icon(GLYPH),
                primary = TemplateText("Agenda"),
                secondary = TemplateText("Sub"),
                trailing = IconButton(GLYPH, "Add", ACTION, contained = true),
                hero = ItemList(listOf(ListItem.Compact(TemplateText("Event")))),
                leadingSize = 20.dp,
                compactHeader = true,
            )
        val uncontainedCard =
            MatrixCardContent(
                leading = Icon(GLYPH),
                primary = TemplateText("Morning Brief"),
                secondary = TemplateText("Sub"),
                trailing = IconButton(GLYPH, "Refresh", ACTION, contained = false),
                hero = ItemList(listOf(ListItem.Compact(TemplateText("Event")))),
                leadingSize = 20.dp,
                compactHeader = true,
            )
        val standardUncontainedCard =
            MatrixCardContent(
                primary = TemplateText("Morning Brief"),
                trailing = IconButton(GLYPH, "Refresh", ACTION, contained = false),
                compactHeader = false,
            )
        val resolvedContainedH2 = resolve(containedCard, at(220, 132))
        val resolvedUncontainedH1 = resolve(uncontainedCard, at(176, 88))
        val resolvedUncontainedH2 = resolve(uncontainedCard, at(220, 132))
        val resolvedStandardUncontainedH1 = resolve(standardUncontainedCard, at(176, 88))

        assertThat(resolvedContainedH2.compactHeader).isTrue()
        assertThat(resolvedContainedH2.leadingSize).isEqualTo(20.dp)
        assertThat(resolvedContainedH2.trailingSize).isEqualTo(MatrixDefaults.LeadingSize)
        assertThat(resolvedUncontainedH1.trailingSize).isEqualTo(24.dp)
        assertThat(resolvedUncontainedH2.trailingSize).isEqualTo(40.dp)
        assertThat(resolvedStandardUncontainedH1.trailingSize).isEqualTo(40.dp)
        assertThat(resolvedUncontainedH2.secondaryMaxWidth!!.value)
            .isGreaterThan(resolvedContainedH2.secondaryMaxWidth!!.value)
        assertThat(resolvedUncontainedH2.heroHeight!!.value)
            .isGreaterThan(resolvedContainedH2.heroHeight!!.value)
    }

    @Test
    fun card_quickActionsValidationRedactionAndWidthBudget() {
        val primary = IconButton(GLYPH, "New note", ACTION, sensitiveReplacement = "Add")
        val secondary = IconButton(GLYPH, "Voice note", ACTION, contained = false)

        assertThrows(IllegalArgumentException::class.java) {
            CardQuickActions.AdaptiveRail(emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            MatrixCardContent(
                actions = listOf(TemplateText("Goal")),
                quickActions = CardQuickActions.AdaptiveRail(listOf(primary)),
            )
        }

        // When hideHeader = false, the header sits full-width above the rail split so it keeps
        // the full card width budget while heroHeight deducts the header above the body+rail.
        val railWithHeaderCard =
            MatrixCardContent(
                primary = TemplateText("Notes"),
                secondary = TemplateText("Updated"),
                hero = ItemList(listOf(ListItem.Compact(TemplateText("Note")))),
                quickActions =
                    CardQuickActions.AdaptiveRail(listOf(primary, secondary), hideHeader = false),
                padding = 12.dp,
            )
        val unlockedRailWithHeader = resolve(railWithHeaderCard, at(264, 264))
        assertThat(unlockedRailWithHeader.contentHeight).isEqualTo(240.dp)
        assertThat(unlockedRailWithHeader.heroHeight!!.value).isLessThan(240f)
        assertThat(unlockedRailWithHeader.quickActions)
            .isSameInstanceAs(railWithHeaderCard.quickActions)

        val noRail =
            resolve(
                MatrixCardContent(
                    primary = TemplateText("Notes"),
                    secondary = TemplateText("Updated"),
                    padding = 12.dp,
                ),
                at(264, 264),
            )
        assertThat(unlockedRailWithHeader.secondaryMaxWidth).isEqualTo(noRail.secondaryMaxWidth)

        // Optional topPadding overrides only the top edge and updates contentHeight accordingly.
        val customTopPadding =
            resolve(MatrixCardContent(padding = 12.dp, topPadding = 4.dp), at(264, 264))
        assertThat(customTopPadding.padding).isEqualTo(12.dp)
        assertThat(customTopPadding.topPadding).isEqualTo(4.dp)
        assertThat(customTopPadding.contentHeight).isEqualTo(248.dp)
        assertThrows(IllegalArgumentException::class.java) {
            MatrixCardContent(topPadding = (-1).dp)
        }

        // When hideHeader = true (default), heroHeight gets full content height (no header
        // deducted).
        val railHidesHeaderCard =
            MatrixCardContent(
                primary = TemplateText("Keep"),
                hero = ItemList(listOf(ListItem.Compact(TemplateText("Note")))),
                quickActions = CardQuickActions.AdaptiveRail(listOf(primary, secondary)),
                padding = 12.dp,
            )
        val resolvedHiddenHeader = resolve(railHidesHeaderCard, at(264, 264))
        assertThat(resolvedHiddenHeader.heroHeight).isEqualTo(240.dp)

        val lockedRail =
            resolve(railWithHeaderCard, at(264, 264, AppWidgetSurface.MOBILE_LOCK_SCREEN))
                .quickActions as CardQuickActions.AdaptiveRail
        assertThat(lockedRail.actions[0].contentDescription).isEqualTo("Add")
        assertThat(lockedRail.actions[1]).isSameInstanceAs(secondary)
        assertThat(lockedRail.hideHeader).isFalse()

        // Non-sensitive quickActions return the exact same instance on the lock screen, and
        // unsized containers leave contentHeight null.
        val plainRail = CardQuickActions.AdaptiveRail(listOf(secondary))
        assertThat(
                resolve(
                        MatrixCardContent(quickActions = plainRail),
                        at(0, 0, AppWidgetSurface.MOBILE_LOCK_SCREEN),
                    )
                    .also { assertThat(it.contentHeight).isNull() }
                    .quickActions
            )
            .isSameInstanceAs(plainRail)
        assertThat(
                resolve(
                        MatrixCardContent(quickActions = plainRail),
                        at(264, 264, AppWidgetSurface.MOBILE_LOCK_SCREEN),
                    )
                    .quickActions
            )
            .isSameInstanceAs(plainRail)
    }

    @Test
    fun card_compactTrailingPillBudgets52x48dpWithoutChangingClassicPill() {
        val compactPillCard =
            MatrixCardContent(
                primary = TemplateText("Morning Brief"),
                trailing = IconButton(GLYPH, "Refresh", ACTION, contained = true),
                compactHeader = true,
                compactTrailingPill = true,
                padding = 12.dp,
            )
        val resolved = resolve(compactPillCard, at(176, 132))
        assertThat(resolved.compactTrailingPill).isTrue()
        assertThat(resolved.trailingSize).isEqualTo(MatrixDefaults.CompactTrailingPillTouchHeight)

        // Uncontained trailing buttons ignore compactTrailingPill = true and stay uncontained.
        val uncontainedCard =
            MatrixCardContent(
                primary = TemplateText("Morning Brief"),
                trailing = IconButton(GLYPH, "Refresh", ACTION, contained = false),
                compactHeader = true,
                compactTrailingPill = true,
                padding = 12.dp,
            )
        val resolvedUncontained = resolve(uncontainedCard, at(176, 132))
        assertThat(resolvedUncontained.compactTrailingPill).isFalse()
        assertThat(resolvedUncontained.trailingSize)
            .isEqualTo(MatrixDefaults.uncontainedTrailingHeight(resolvedUncontained.tiers, true))
    }

    @Test
    fun liveResizeSpec_rejectsNonPositiveWidthThreshold() {
        assertThrows(IllegalArgumentException::class.java) {
            LiveResizeSpec(collapseHeaderTrailingBelowWidthDp = 0.dp)
        }
        assertThrows(IllegalArgumentException::class.java) {
            LiveResizeSpec(collapseHeaderTrailingBelowWidthDp = (-10).dp)
        }
        val spec =
            LiveResizeSpec(
                collapseHeaderInCompactHeight = true,
                collapseHeaderTrailingBelowWidthDp = 132.dp,
            )
        assertThat(spec.collapseHeaderInCompactHeight).isTrue()
        assertThat(spec.collapseHeaderTrailingBelowWidthDp).isEqualTo(132.dp)
    }

    @Test
    fun card_stackHeaderInNarrowWidthFalseKeepsHorizontalHeaderAndCompactUncontainedTrailing() {
        val card =
            MatrixCardContent(
                primary = TemplateText("Brief"),
                trailing = IconButton(GLYPH, "Refresh", ACTION, contained = false),
                compactHeader = true,
                stackHeaderInNarrowWidth = false,
            )
        val resolved = resolve(card, at(88, 88))
        assertThat(resolved.stacked).isFalse()
        assertThat(resolved.trailing).isNotNull()
        assertThat(MatrixDefaults.uncontainedTrailingWidth(resolved.tiers)).isEqualTo(24.dp)
        assertThat(MatrixDefaults.uncontainedTrailingGlyphSize(resolved.tiers)).isEqualTo(16.dp)
        assertThat(MatrixDefaults.uncontainedTrailingWidth(SizeTiers(WidthTier.W2, HeightTier.H2)))
            .isEqualTo(40.dp)
        assertThat(
                MatrixDefaults.uncontainedTrailingGlyphSize(SizeTiers(WidthTier.W2, HeightTier.H2))
            )
            .isEqualTo(24.dp)
    }

    @Test
    fun actionRailDefaults_maxFittingActionsPreventsCrushedIcons() {
        assertThat(ActionRailDefaults.maxFittingActions(null, HeightTier.H3)).isEqualTo(3)
        assertThat(ActionRailDefaults.maxFittingActions(null, HeightTier.H4)).isEqualTo(5)
        assertThat(ActionRailDefaults.maxFittingActions(240f, HeightTier.H4)).isEqualTo(5)
        assertThat(ActionRailDefaults.maxFittingActions(192f, HeightTier.H4)).isEqualTo(4)
        assertThat(ActionRailDefaults.maxFittingActions(152f, HeightTier.H3)).isEqualTo(3)
        assertThat(ActionRailDefaults.maxFittingActions(100f, HeightTier.H3)).isEqualTo(2)
        assertThat(ActionRailDefaults.maxFittingActions(20f, HeightTier.H3)).isEqualTo(1)
    }

    @Test
    fun card_propagatesActionAndDefaultsToNull() {
        assertThat(
                resolve(MatrixCardContent(primary = TemplateText("11,056")), at(264, 132)).action
            )
            .isNull()
        val withOpenApp =
            resolve(
                MatrixCardContent(
                    primary = TemplateText("11,056"),
                    action = GlanceAdaptiveAction.OpenAppAction,
                ),
                at(264, 132),
            )
        assertThat(withOpenApp.action).isEqualTo(GlanceAdaptiveAction.OpenAppAction)
        val withCustom =
            resolve(
                MatrixCardContent(primary = TemplateText("11,056"), action = ACTION),
                at(264, 132),
            )
        assertThat(withCustom.action).isEqualTo(ACTION)
    }

    @Test
    fun bulb_redactedContainedRingPreservesAction() {
        val content =
            MatrixBulbContent(
                ContainedRing(
                    progress = 0.75f,
                    value = "11,056",
                    sensitiveReplacement = "--",
                    action = GlanceAdaptiveAction.OpenAppAction,
                )
            )
        val locked =
            resolve(content, at(88, 88, AppWidgetSurface.MOBILE_LOCK_SCREEN)).component
                as ContainedRing
        assertThat(locked.value).isEqualTo("--")
        assertThat(locked.action).isEqualTo(GlanceAdaptiveAction.OpenAppAction)
    }

    @Test
    fun card_redactedGridRetainsOpenAppAction() {
        val grid =
            IconGrid(
                listOf(
                    IconTile(
                        GLYPH,
                        "Steps",
                        GlanceAdaptiveAction.OpenAppAction,
                        sensitiveReplacement = "Metric",
                        isActive = true,
                    )
                ),
                columns = 1,
                rows = 1,
            )
        val locked =
            resolve(
                    MatrixCardContent(hero = grid),
                    at(176, 132, AppWidgetSurface.MOBILE_LOCK_SCREEN),
                )
                .hero as IconGrid
        assertThat(locked.tiles[0].label).isEqualTo("Metric")
        assertThat(locked.tiles[0].action).isEqualTo(GlanceAdaptiveAction.OpenAppAction)
    }

    /** The graph that a card with [graph] in its hero slot shows on [surface]. */
    private fun resolveHero(graph: Graph, surface: AppWidgetSurface): Graph =
        resolve(
                MatrixCardContent(primary = TemplateText("Steps"), hero = graph),
                at(348, 264, surface),
            )
            .hero as Graph

    private fun at(
        widthDp: Int,
        heightDp: Int,
        surface: AppWidgetSurface = AppWidgetSurface.MOBILE_HOME_SCREEN,
    ) = surface.withDimensions(GlanceSurfaceSize(widthDp, heightDp))

    private companion object {
        const val GLYPH = 1
        val ACTION = GlanceAdaptiveAction.LaunchAction<Activity>()
    }
}
