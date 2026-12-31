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
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Resources
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.collection.floatListOf
import androidx.compose.remote.core.operations.ColorTheme
import androidx.compose.remote.core.operations.DrawLine
import androidx.compose.remote.core.operations.layout.modifiers.HostActionOperation
import androidx.compose.remote.creation.compose.state.AndroidSystemColorMap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RenderedDocument
import androidx.glance.adaptive.appwidget.components.TEST_VECTOR_GLYPH
import androidx.glance.adaptive.appwidget.components.captureAndRender
import androidx.glance.adaptive.appwidget.components.dpToPx
import androidx.glance.adaptive.appwidget.components.graph.GraphOverlay
import androidx.glance.adaptive.appwidget.components.layoutChildren
import androidx.glance.adaptive.appwidget.components.list.checkboxListItem
import androidx.glance.adaptive.appwidget.components.list.compactListItem
import androidx.glance.adaptive.appwidget.components.withFontScale
import androidx.glance.adaptive.appwidget.matrix.remotecompose.RemoteComposeMatrixRenderer
import androidx.glance.adaptive.appwidget.renderer.AppWidgetRenderResult
import androidx.glance.adaptive.appwidget.renderer.RemoteComposeRenderResult
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.appwidget.templates.track.TrackMatrixSelector
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.action.GlanceAdaptiveActionCallback
import androidx.glance.adaptive.core.renderer.ArchetypeRenderer
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.slots.Badge
import androidx.glance.adaptive.core.slots.ChartLabel
import androidx.glance.adaptive.core.slots.ContainedRing
import androidx.glance.adaptive.core.slots.Graph
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.IconButton
import androidx.glance.adaptive.core.slots.ItemList
import androidx.glance.adaptive.core.slots.Ring
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.AdaptiveIcon
import androidx.glance.adaptive.core.templates.AdaptiveStatusTag
import androidx.glance.adaptive.core.templates.AdaptiveText
import androidx.glance.adaptive.core.templates.BarChart
import androidx.glance.adaptive.core.templates.ChartBar
import androidx.glance.adaptive.core.templates.ChartLabel as AdaptiveChartLabel
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.glance.adaptive.core.templates.ProgressRing
import androidx.glance.adaptive.core.templates.list.ListItemStyle
import androidx.glance.adaptive.core.templates.track.trackTemplate
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@Suppress("RestrictedApiAndroidX")
@Config(sdk = [37], qualifiers = "xhdpi")
@RunWith(RobolectricTestRunner::class)
class RemoteComposeMatrixRendererTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun graph_drawsTheGoalLineAndTheValuesAndTheFooter() = runTest {
        val content =
            MatrixCardContent(
                hero = Graph(floatListOf(0.2f, 1f), listOf("M", "T")),
                graphOverlay = GraphOverlay(listOf("2K", "12K"), "10K GOAL", goalFraction = 0.8f),
                footer = TemplateText("Averaging more"),
            )
        val tall = render(content, GlanceSurfaceSize(352, 352))
        assertThat(tall.texts())
            .containsExactly("2K", "M", "12K", "T", "10K GOAL", "Averaging more")
            .inOrder()
        // 328 dp of 4 dp dashes, 4 dp apart.
        assertThat(tall.operationsOfType<DrawLine>()).hasSize(41)

        // Bars under 56 dp have neither, and the footer would leave them shorter still.
        val short = render(content, GlanceSurfaceSize(352, 88))
        assertThat(short.texts()).containsExactly("M", "12K", "T").inOrder()
        assertThat(short.operationsOfType<DrawLine>()).isEmpty()
    }

    @Test
    fun actionRow_centersSingleActionWithoutHeroAndStartsWithHero() = runTest {
        val withoutHero =
            render(
                MatrixCardContent(actions = listOf(TemplateText("Goal 55%"))),
                GlanceSurfaceSize(176, 132),
            )
        val centeredRow = withoutHero.cardColumn().layoutChildren().last()
        val centeredText = withoutHero.coreText("Goal 55%")
        assertThat(centeredText.x + centeredText.width / 2f).isWithin(1f).of(centeredRow.width / 2f)

        val withHero =
            render(
                MatrixCardContent(
                    hero = Graph(floatListOf(0.5f, 1f)),
                    actions = listOf(TemplateText("Goal 55%")),
                ),
                GlanceSurfaceSize(176, 264),
            )
        assertThat(withHero.coreText("Goal 55%").x).isWithin(1f).of(0f)
    }

    @Test
    fun unitLabel_usesOnSurfaceVariantBesideHeadlineAndPrimaryOtherwise() = runTest {
        suspend fun secondaryColorPair(wideHeadline: Boolean): Pair<Int, Int> {
            val rendered =
                render(
                    MatrixCardContent(
                        primary = TemplateText("48"),
                        secondary = TemplateText("Steps"),
                        wideHeadline = wideHeadline,
                    ),
                    GlanceSurfaceSize(352, 264),
                )
            val theme =
                checkNotNull(rendered.document.themedColors).first {
                    it.mId == rendered.coreText("Steps").colorId
                }
            return AndroidSystemColorMap.getResourceId(theme.mLightModeIndex.toInt()) to
                AndroidSystemColorMap.getResourceId(theme.mDarkModeIndex.toInt())
        }
        assertThat(secondaryColorPair(wideHeadline = true))
            .isEqualTo(android.R.color.system_neutral2_700 to android.R.color.system_neutral2_200)
        assertThat(secondaryColorPair(wideHeadline = false))
            .isEqualTo(android.R.color.system_accent1_600 to android.R.color.system_accent1_200)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun header_drawsOnlyAWideHeadlineInTheWideType() = runTest {
        for ((width, height, expected) in
            listOf(Triple(176, 88, "11,056"), Triple(88, 176, "11K"))) {
            fun content(wide: Boolean) =
                MatrixCardContent(
                    leading = Ring(progress = 0.55f, icon = TEST_VECTOR_GLYPH),
                    primary = TemplateText("11,056"),
                    wideHeadline = wide,
                )
            val headline =
                render(content(wide = true), GlanceSurfaceSize(width, height)).coreText(expected)
            assertThat(headline.fontWeightValue).isEqualTo(900f)
            // Robolectric has no Roboto Flex, so these are the axes of the default font.
            assertThat(headline.fontAxisValues?.toList())
                .containsExactly(900f, 120f, 100f, 30f)
                .inOrder()

            val plain =
                render(content(wide = false), GlanceSurfaceSize(width, height)).coreText(expected)
            assertThat(plain.fontWeightValue).isEqualTo(700f)
            assertThat(plain.fontAxisValues).isNull()
        }
    }

    @Test
    fun fullCard_absorbsSlackInHeroAndSpreadsActionsAcrossBottom() = runTest {
        val content =
            MatrixCardContent(
                leading = Ring(progress = 0.55f, icon = TEST_VECTOR_GLYPH),
                primary = TemplateText("11,056"),
                secondary = TemplateText("Steps"),
                hero =
                    Graph(
                        values = floatListOf(0.5f, 1.0f, 0.8f),
                        labels = listOf("M", "T", "W"),
                        goal = 1.0f,
                        startLabel = ChartLabel("7 Day Avg"),
                        endLabel = ChartLabel("13,843", icon = TEST_VECTOR_GLYPH),
                    ),
                actions =
                    listOf(
                        TemplateText("55%"),
                        TemplateText("1,982 Cal"),
                        Badge("Z2", outlineColor = 0xFFFFE347.toInt()),
                    ),
            )

        val rendered = render(content, GlanceSurfaceSize(348, 264))
        assertThat(rendered.texts())
            .containsAtLeast("11,056", "Steps", "7 Day Avg", "13,843", "55%", "1,982 Cal", "Z2")

        val cardColumn = rendered.cardColumn()
        assertThat(cardColumn.width).isWithin(1f).of(348.dpToPx(context))
        assertThat(cardColumn.height).isWithin(1f).of(264.dpToPx(context))

        // Header + weighted hero + action row = 3 children in the card column.
        val children = cardColumn.layoutChildren()
        assertThat(children).hasSize(3)
        val header = children[0]
        val hero = children[1]
        val actionRow = children[2]
        // Coordinates are relative to the card's padded content box (264 - 2 * 12 = 240 dp tall).
        assertThat(header.y).isWithin(1f).of(0f)
        assertThat(hero.height).isGreaterThan(header.height)
        assertThat(actionRow.y + actionRow.height).isWithin(1f).of((264 - 24).dpToPx(context))

        // First action starts at left edge; third action reaches the right edge.
        val actionChildren = actionRow.layoutChildren()
        assertThat(actionChildren.first().x).isEqualTo(0f)
        assertThat(actionChildren.last().x + actionChildren.last().width)
            .isWithin(1f)
            .of(actionRow.width)
    }

    @Test
    fun cardWithoutHero_pinsActionsToBottomAndKeepsEmptyLeadingActionPlace() = runTest {
        val twoActionsWithNullFirst =
            MatrixCardContent(
                primary = TemplateText("11,056"),
                secondary = TemplateText("Steps"),
                actions = listOf(null, TemplateText("1,982 Cal")),
            )

        val rendered = render(twoActionsWithNullFirst, GlanceSurfaceSize(260, 140))
        val cardChildren = rendered.cardColumn().layoutChildren()
        // Header + weighted spacer + action row = 3 children.
        assertThat(cardChildren).hasSize(3)
        val header = cardChildren[0]
        val actionRow = cardChildren[2]
        assertThat(header.y).isWithin(1f).of(0f)
        assertThat(actionRow.y + actionRow.height).isWithin(1f).of((140 - 24).dpToPx(context))

        // Missing first action keeps its weighted spacer so the second action stays at the end.
        val trailingAction = actionRow.layoutChildren().last()
        assertThat(trailingAction.x + trailingAction.width).isWithin(1f).of(actionRow.width)

        val singleAction =
            render(
                MatrixCardContent(
                    primary = TemplateText("11,056"),
                    actions = listOf(TemplateText("55%")),
                ),
                GlanceSurfaceSize(176, 132),
            )
        val singleRow = singleAction.cardColumn().layoutChildren().last()
        val centeredItem = singleRow.layoutChildren().single()
        assertThat(centeredItem.x).isGreaterThan(0f)
        assertThat(centeredItem.x + centeredItem.width).isLessThan(singleRow.width)
    }

    @Test
    fun headerOnlyCard_centersVertically_and_emptyCardRendersBackgroundOnly() = runTest {
        val headerOnly =
            render(
                MatrixCardContent(
                    leading = Ring(progress = 0.55f, icon = TEST_VECTOR_GLYPH),
                    primary = TemplateText("11,056"),
                ),
                GlanceSurfaceSize(176, 120),
            )
        // Content box is 120 - 24 = 96 dp tall; 56 dp header centers at y = 20 dp inside it.
        val header = headerOnly.cardColumn().layoutChildren().single()
        assertThat(header.y).isWithin(1f).of(20.dpToPx(context))
        assertThat(header.y + header.height).isWithin(1f).of((96 - 20).dpToPx(context))

        val empty = render(MatrixCardContent(), GlanceSurfaceSize(176, 88))
        assertThat(empty.cardColumn().layoutChildren()).isEmpty()
    }

    @Test
    fun stackedHeader_stacksSlotsDropsTrailingAndKeepsEmptyPrimaryPlace() = runTest {
        val stacked =
            render(
                MatrixCardContent(
                    leading = Ring(progress = 0.55f, icon = TEST_VECTOR_GLYPH),
                    primary = TemplateText("11,056"),
                    secondary = TemplateText("Steps"),
                    trailing =
                        IconButton(
                            icon = TEST_VECTOR_GLYPH,
                            contentDescription = "Action",
                            action = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://action")),
                        ),
                ),
                GlanceSurfaceSize(88, 176),
            )
        val headerChildren = stacked.cardColumn().layoutChildren().single().layoutChildren()
        // Leading + 8dp spacer + primary + 8dp spacer + secondary = 5 children; trailing dropped.
        assertThat(headerChildren).hasSize(5)
        assertThat(headerChildren[2].y).isGreaterThan(headerChildren[0].y)
        assertThat(headerChildren[4].y).isGreaterThan(headerChildren[2].y)
        assertThat(stacked.captured.pendingIntents.size).isEqualTo(0)

        val missingPrimary =
            render(
                MatrixCardContent(secondary = TemplateText("Steps")),
                GlanceSurfaceSize(88, 132),
            )
        val missingPrimaryChildren =
            missingPrimary.cardColumn().layoutChildren().single().layoutChildren()
        // Primary placeholder + 8dp spacer + secondary = 3 children.
        assertThat(missingPrimaryChildren).hasSize(3)
        assertThat(missingPrimaryChildren.last().y).isGreaterThan(0f)
    }

    @Test
    fun compactHeaderAndForWidgetCallbacks_renderAndRouteTaps() = runTest {
        val callbackAction = GlanceAdaptiveAction.CallbackAction<NoOpCallback>()
        val deeplinkAction = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://workout"))
        val interactiveCard =
            MatrixCardContent(
                leading =
                    Icon(icon = TEST_VECTOR_GLYPH, contentDescription = "Run", contained = true),
                leadingSize = 56.dp,
                primary = TemplateText("11,056"),
                primaryTextSize = 20.sp,
                secondary = TemplateText("Steps today"),
                trailing =
                    IconButton(
                        icon = TEST_VECTOR_GLYPH,
                        contentDescription = "Refresh",
                        action = callbackAction,
                    ),
                hero = Graph(values = floatListOf(0.4f, 0.8f, 1.0f)),
                actions =
                    listOf(
                        IconButton(
                            icon = TEST_VECTOR_GLYPH,
                            contentDescription = "Open workout",
                            action = deeplinkAction,
                        ),
                        IconButton(
                            icon = TEST_VECTOR_GLYPH,
                            contentDescription = "Log lap",
                            action = callbackAction,
                        ),
                    ),
            )

        // Default renderer: deeplink is tappable (1 PendingIntent), callbacks are inert.
        val unnamed = render(interactiveCard, GlanceSurfaceSize(344, 264))
        assertThat(unnamed.texts()).containsAtLeast("11,056", "Steps today")
        assertThat(unnamed.captured.pendingIntents.size).isEqualTo(1)
        assertThat(shadowOf(unnamed.captured.pendingIntents[0]!!).savedIntent.dataString)
            .isEqualTo("app://workout")
        assertThat(unnamed.operationsOfType<HostActionOperation>()).hasSize(1)

        // Compact header stacks secondary below primary inside the weighted header text column,
        // and draws the trailing pill button at 64x56dp on the right.
        val headerRow = unnamed.cardColumn().layoutChildren().first()
        val headerChildren = headerRow.layoutChildren()
        val textColumn = headerChildren[2]
        assertThat(textColumn.layoutChildren()).hasSize(2)
        assertThat(textColumn.layoutChildren()[1].y).isGreaterThan(textColumn.layoutChildren()[0].y)
        val trailingPill = headerChildren.last()
        assertThat(trailingPill.width).isWithin(1f).of(64.dpToPx(context))
        assertThat(trailingPill.height).isWithin(1f).of(56.dpToPx(context))

        // Named renderer via forWidget("track_steps"): delivers all 3 tappable buttons,
        // deduplicating the shared callback PendingIntent (1 deeplink + 1 callback = 2).
        val named =
            render(
                interactiveCard,
                GlanceSurfaceSize(344, 264),
                renderer = RemoteComposeMatrixRenderer.forWidget("track_steps"),
            )
        assertThat(named.captured.pendingIntents.size).isEqualTo(2)
        assertThat(named.operationsOfType<HostActionOperation>()).hasSize(3)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun trackCard_w2PlacesSecondaryUnderPrimary() = runTest {
        val track = trackTemplate {
            smallVisual(ProgressRing(0.55f, AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH)))
            primary(AdaptiveText("11,056"))
            secondary(AdaptiveText("Steps"))
        }

        val w2Size = GlanceSurfaceSize(176, 132)
        val w2 =
            render(
                TrackMatrixSelector.select(
                    track,
                    AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(w2Size),
                ),
                w2Size,
            )
        assertThat(w2.texts()).containsExactly("11,056", "Steps").inOrder()
        val w2HeaderChildren = w2.cardColumn().layoutChildren().single().layoutChildren()
        // Leading ring + 8dp spacer + weighted vertical column [primary, gap, secondary].
        assertThat(w2HeaderChildren).hasSize(3)
        val textChildren = w2HeaderChildren[2].layoutChildren()
        assertThat(textChildren).hasSize(3)
        assertThat(textChildren[2].y).isGreaterThan(textChildren[0].y)
        assertThat(textChildren[2].x).isWithin(1f).of(textChildren[0].x)

        // At W3, secondary stays to the right of primary in the header row. The headline is larger
        // there, and the secondary text is not.
        val w3Size = GlanceSurfaceSize(264, 132)
        val w3 =
            render(
                TrackMatrixSelector.select(
                    track,
                    AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(w3Size),
                ),
                w3Size,
            )
        assertThat(w3.texts()).containsExactly("11,056", "Steps").inOrder()
        val w3HeaderChildren = w3.cardColumn().layoutChildren().single().layoutChildren()
        assertThat(w3HeaderChildren).hasSize(5)
        assertThat(w3HeaderChildren[4].x).isGreaterThan(w3HeaderChildren[2].x)
        assertThat(w2.coreText("11,056").height).isLessThan(w3.coreText("11,056").height)
        assertThat(w2.coreText("Steps").height).isWithin(1f).of(w3.coreText("Steps").height)
    }

    @Test
    fun header_shortensThePrimaryTextAtTheFontScaleOnlyWhenItNoLongerFits() = runTest {
        val content =
            MatrixCardContent(
                leading = Ring(progress = 0.55f, icon = TEST_VECTOR_GLYPH),
                primary = TemplateText("11,056"),
            )

        // The platform draws 20 sp text 28 dp large at font scale 1.5, and 32 dp large at 1.8.
        for ((fontScale, expected) in listOf(1f to "11,056", 1.5f to "11056", 1.8f to "11K")) {
            val rendered =
                render(
                    content,
                    GlanceSurfaceSize(176, 88),
                    captureContext = context.withFontScale(fontScale),
                )
            assertThat(rendered.texts()).containsExactly(expected)
        }
    }

    @Test
    fun shortRowCard_keepsItsSidePaddingAndGivesUpTheRest() = runTest {
        val card =
            render(
                MatrixCardContent(
                    leading = Ring(progress = 0.55f, icon = TEST_VECTOR_GLYPH),
                    primary = TemplateText("11,056"),
                    secondary = TemplateText("Steps"),
                ),
                GlanceSurfaceSize(344, 72),
            )

        val column = card.cardColumn()
        assertThat(column.paddingLeft).isWithin(1f).of(12.dpToPx(context))
        assertThat(column.paddingRight).isWithin(1f).of(12.dpToPx(context))
        assertThat(column.paddingTop).isWithin(1f).of(8.dpToPx(context))
        assertThat(column.paddingBottom).isWithin(1f).of(8.dpToPx(context))
        val header = column.layoutChildren().single()
        assertThat(header.width).isWithin(1f).of((344 - 24).dpToPx(context))
        assertThat(header.height).isWithin(1f).of((72 - 16).dpToPx(context))
        val steps = header.layoutChildren().last()
        assertThat(steps.x + steps.width).isWithin(1f).of(header.width)
    }

    @Test
    fun heroOnlyCard_hidesEmptyHeaderSoHeroTakesFullPaddedHeight() = runTest {
        val heroOnly =
            render(
                MatrixCardContent(hero = Graph(values = floatListOf(0.5f, 1.0f))),
                GlanceSurfaceSize(176, 132),
            )
        val cardChildren = heroOnly.cardColumn().layoutChildren()
        val heroBox = cardChildren.single()
        assertThat(heroBox.y).isWithin(1f).of(0f)
        assertThat(heroBox.height).isWithin(1f).of((132 - 24).dpToPx(context))
    }

    @Test
    fun bulb_centersContainedRingOrIconButtonInsideShorterAxisCircle() = runTest {
        val ringBulb =
            render(
                MatrixBulbContent(
                    ContainedRing(
                        progress = 0.55f,
                        value = "11,056",
                        icon = TEST_VECTOR_GLYPH,
                        sensitiveReplacement = "--",
                    )
                ),
                GlanceSurfaceSize(120, 88),
                surface = AppWidgetSurface.MOBILE_LOCK_SCREEN,
            )
        val ringCircle = ringBulb.firstLayoutChild().layoutChildren().single()
        assertThat(ringCircle.width).isWithin(1f).of(88.dpToPx(context))
        assertThat(ringCircle.height).isWithin(1f).of(88.dpToPx(context))
        assertThat(ringBulb.texts()).containsExactly("--")

        val buttonBulb =
            render(
                MatrixBulbContent(
                    IconButton(
                        icon = TEST_VECTOR_GLYPH,
                        contentDescription = "Quick action",
                        action = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://quick")),
                    )
                ),
                GlanceSurfaceSize(56, 56),
                surface = AppWidgetSurface.MOBILE_LOCK_SCREEN,
            )
        val buttonCircle = buttonBulb.firstLayoutChild().layoutChildren().single()
        assertThat(buttonCircle.width).isWithin(1f).of(56.dpToPx(context))
        assertThat(buttonBulb.captured.pendingIntents.size).isEqualTo(1)
    }

    @Test
    fun trackMatrixSelector_rendersAllTierShapesThroughRemoteComposeMatrixRenderer() = runTest {
        val template = trackTemplate {
            smallVisual(ProgressRing(0.55f, AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH)))
            primary(AdaptiveText("11,056"))
            secondary(AdaptiveText("Steps"))
            heroVisual(
                BarChart(
                    bars =
                        listOf(
                            ChartBar(0.65f, "M"),
                            ChartBar(1.0f, "T", isEmphasized = true),
                            ChartBar(0.80f, "W"),
                            ChartBar(1.0f, "T", isEmphasized = true),
                            ChartBar(0.45f, "F"),
                            ChartBar(1.0f, "S", isEmphasized = true),
                            ChartBar(0.55f, "S"),
                        ),
                    startLabel = AdaptiveChartLabel(AdaptiveText("7 Day Avg")),
                    endLabel =
                        AdaptiveChartLabel(
                            AdaptiveText("13,843"),
                            AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH),
                        ),
                )
            )
            supporting {
                add(AdaptiveText("55%"))
                add(AdaptiveText("3,118 to go"))
                add(AdaptiveStatusTag("Z2"))
            }
        }

        for (dimensions in
            listOf(
                GlanceSurfaceSize(88, 88), // W1H1 bulb
                GlanceSurfaceSize(88, 176), // W1H3 stacked card
                GlanceSurfaceSize(176, 88), // W2H1 row header card
                GlanceSurfaceSize(260, 140), // W3H2 header + 2 actions
                GlanceSurfaceSize(348, 264), // W4H4 full card with captioned graph + 3 actions
            )) {
            val sized = AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(dimensions)
            val matrix = TrackMatrixSelector.select(template, sized)
            val rendered = render(matrix, dimensions)
            assertThat(rendered.texts()).isNotEmpty()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun card_coldStartLightMode_resolvesDynamicWidgetBackground() = runTest {
        val priorWallpaperBackground = 0xFF112233.toInt()
        val captureContext =
            contextWithSystemColors(
                mapOf(android.R.color.system_accent2_50 to priorWallpaperBackground)
            )

        val rendered =
            render(MatrixCardContent(), GlanceSurfaceSize(176, 88), captureContext = captureContext)
        val theme = checkNotNull(rendered.document.themedColors).single()
        assertThat(theme.mLightModeFallback).isEqualTo(priorWallpaperBackground)
        val expectedBackground = context.getColor(android.R.color.system_accent2_50)
        assertThat(expectedBackground).isNotEqualTo(theme.mLightModeFallback)
        val centerPixel =
            rendered.bitmap.getPixel(rendered.bitmap.width / 2, rendered.bitmap.height / 2)
        assertThat(centerPixel).isEqualTo(expectedBackground)
        assertThat(rendered.root.list.filterIsInstance<ColorTheme>()).isEmpty()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun card_coldStartLightMode_firstPaintEllipsizedTextUsesDynamicPrimaryColor() = runTest {
        val activeDynamicPrimary = 0xFF8B4A00.toInt()
        val activeDynamicBackground = 0xFFFFEEDD.toInt()
        val staticPrimaryFallback = 0xFF6750A4.toInt()
        val wallpaperContext =
            contextWithSystemColors(
                mapOf(
                    android.R.color.system_accent1_600 to activeDynamicPrimary,
                    android.R.color.system_accent2_50 to activeDynamicBackground,
                )
            )

        // captureAndRender draws Frame 1 into rendered.bitmap before any second-frame variable
        // update pass, directly exercising CoreText's StaticLayout measure/paint on cold start.
        val rendered =
            render(
                MatrixCardContent(primary = TemplateText("\u2588\u2588\u2588\u2588")),
                GlanceSurfaceSize(176, 88),
                captureContext = wallpaperContext,
                playbackContext = wallpaperContext,
            )

        assertThat(rendered.bitmap.containsColor(activeDynamicPrimary)).isTrue()
        assertThat(rendered.bitmap.containsColor(staticPrimaryFallback)).isFalse()
    }

    @Test
    fun card_uncontainedTrailingAndHeaderHorizontalPadding_renderWithExpectedBounds() = runTest {
        val action = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://refresh"))
        val unpadded =
            MatrixCardContent(
                primary = TemplateText("Today"),
                trailing = IconButton(TEST_VECTOR_GLYPH, "Refresh", action, contained = false),
                compactHeader = true,
            )
        val padded =
            MatrixCardContent(
                primary = TemplateText("Today"),
                trailing = IconButton(TEST_VECTOR_GLYPH, "Refresh", action, contained = false),
                compactHeader = true,
                headerHorizontalPadding = 12.dp,
            )

        val h1 = render(padded, GlanceSurfaceSize(176, 88))
        val h1Children = h1.cardColumn().layoutChildren().single().layoutChildren()
        val h1Trailing = h1Children.last()
        assertThat(h1Trailing.width).isWithin(1f).of(40.dpToPx(context))
        assertThat(h1Trailing.height).isWithin(1f).of(24.dpToPx(context))

        val h2Padded = render(padded, GlanceSurfaceSize(176, 132))
        val h2Unpadded = render(unpadded, GlanceSurfaceSize(176, 132))
        val h2PaddedChildren = h2Padded.cardColumn().layoutChildren().single().layoutChildren()
        val h2UnpaddedChildren = h2Unpadded.cardColumn().layoutChildren().single().layoutChildren()
        val h2Trailing = h2PaddedChildren.last()
        assertThat(h2Trailing.width).isWithin(1f).of(40.dpToPx(context))
        assertThat(h2Trailing.height).isWithin(1f).of(40.dpToPx(context))
        // 12 dp horizontal padding on each side shrinks the weighted header text column by 24 dp.
        assertThat(h2UnpaddedChildren.first().width - h2PaddedChildren.first().width)
            .isWithin(1f)
            .of(24.dpToPx(context))

        // In narrow W1 horizontal headers, an uncontained trailing button shrinks to 24 x 24 dp.
        val w1 =
            render(
                MatrixCardContent(
                    primary = TemplateText("Brief"),
                    trailing = IconButton(TEST_VECTOR_GLYPH, "Refresh", action, contained = false),
                    compactHeader = true,
                    stackHeaderInNarrowWidth = false,
                ),
                GlanceSurfaceSize(88, 88),
            )
        val w1Trailing = w1.cardColumn().layoutChildren().single().layoutChildren().last()
        assertThat(w1Trailing.width).isWithin(1f).of(24.dpToPx(context))
        assertThat(w1Trailing.height).isWithin(1f).of(24.dpToPx(context))
    }

    @Test
    fun lockScreenTrackCard_shrinksRingAndHeaderMinHeightToFitContainer() = runTest {
        val template = trackTemplate {
            smallVisual(ProgressRing(0.78f, AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH)))
            primary(AdaptiveText("11,056", redactedText = "--"))
        }
        val dimensions = GlanceSurfaceSize(176, 56)
        val sized = AppWidgetSurface.MOBILE_LOCK_SCREEN.withDimensions(dimensions)
        val matrix = TrackMatrixSelector.select(template, sized)
        val rendered = render(matrix, dimensions, surface = AppWidgetSurface.MOBILE_LOCK_SCREEN)

        val headerRow = rendered.cardColumn().layoutChildren().single()
        val ringBox = headerRow.layoutChildren().first()
        val expectedRingPx = 40.dpToPx(context)
        assertThat(headerRow.height).isWithin(1f).of(expectedRingPx)
        assertThat(ringBox.width).isWithin(1f).of(expectedRingPx)
        assertThat(ringBox.height).isWithin(1f).of(expectedRingPx)
        assertThat(rendered.texts()).containsExactly("--")
    }

    @Test
    fun trackCard_withAdaptiveIcon_rendersContainedCircle() = runTest {
        val template = trackTemplate {
            smallVisual(AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH))
            primary(AdaptiveText("4,000"))
        }
        val dimensions = GlanceSurfaceSize(348, 132)
        val sized = AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(dimensions)
        val matrix = TrackMatrixSelector.select(template, sized)
        val rendered = render(matrix, dimensions)

        val headerRow = rendered.cardColumn().layoutChildren().single()
        val circleBox = headerRow.layoutChildren().first()
        assertThat(circleBox.width).isWithin(1f).of(56.dpToPx(context))
        assertThat(circleBox.height).isWithin(1f).of(56.dpToPx(context))
        val innerGlyph = circleBox.layoutChildren().single()
        assertThat(innerGlyph.width).isWithin(2f).of(30.dpToPx(context))
        assertThat(innerGlyph.height).isWithin(2f).of(30.dpToPx(context))
        assertThat(rendered.texts()).containsExactly("4,000")
    }

    @Test
    fun header_compactTrailingPillRenders52x48dpTouchTargetWith32dpVisualPill() = runTest {
        val action = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://refresh"))
        val rendered =
            render(
                MatrixCardContent(
                    primary = TemplateText("Morning Brief"),
                    trailing = IconButton(TEST_VECTOR_GLYPH, "Refresh", action, contained = true),
                    compactHeader = true,
                    compactTrailingPill = true,
                    padding = 12.dp,
                ),
                GlanceSurfaceSize(176, 132),
            )
        val headerRow = rendered.cardColumn().layoutChildren().single()
        val trailingTarget = headerRow.layoutChildren().last()
        assertThat(trailingTarget.width).isWithin(1f).of(52.dpToPx(context))
        assertThat(trailingTarget.height).isWithin(1f).of(48.dpToPx(context))
        val visualPill = trailingTarget.layoutChildren().single()
        assertThat(visualPill.width).isWithin(1f).of(52.dpToPx(context))
        assertThat(visualPill.height).isWithin(1f).of(32.dpToPx(context))
        assertThat(rendered.captured.pendingIntents.size).isEqualTo(1)
    }

    @Test
    fun listCard_rendersItemListHeroWithHeaderAndActions() = runTest {
        val openAction = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("calendar://event/1"))
        val toggleAction = GlanceAdaptiveAction.CallbackAction<NoOpCallback>()
        val content =
            MatrixCardContent(
                primary = TemplateText("Today"),
                hero =
                    ItemList(
                        items =
                            listOf(
                                compactListItem(
                                    "Team Sync",
                                    subtitle = "10:00",
                                    action = openAction,
                                    style = ListItemStyle.Focused,
                                ),
                                checkboxListItem(
                                    "Send notes",
                                    isChecked = true,
                                    isStruckThrough = true,
                                    action = toggleAction,
                                ),
                            ),
                        isScrollable = false,
                    ),
            )

        val rendered =
            render(
                content,
                GlanceSurfaceSize(264, 220),
                renderer = RemoteComposeMatrixRenderer.forWidget("list_widget"),
            )
        assertThat(rendered.texts()).containsAtLeast("Today", "Team Sync", "10:00", "Send notes")
        assertThat(rendered.struckThroughTexts()).containsExactly("Send notes")
        assertThat(rendered.operationsOfType<HostActionOperation>()).hasSize(2)
        assertThat(rendered.captured.pendingIntents.size).isEqualTo(2)
    }

    @Test
    fun adaptiveRail_transitionsLiveBetweenRailAndHeaderPillAcrossTiersAndGrowBack() = runTest {
        val actions =
            List(4) { i ->
                IconButton(
                    icon = TEST_VECTOR_GLYPH,
                    contentDescription = "Action $i",
                    action = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("keep://action/$i")),
                    contained = i == 0,
                )
            }
        val content =
            MatrixCardContent(
                primary = TemplateText("Keep"),
                trailing = actions[0],
                compactHeader = true,
                compactTrailingPill = true,
                hero =
                    ItemList(
                        items = listOf(compactListItem("Material Next")),
                        isScrollable = false,
                    ),
                quickActions = CardQuickActions.AdaptiveRail(actions, hideHeader = true),
                liveResize =
                    LiveResizeSpec(
                        collapseHeaderInCompactHeight = true,
                        collapseHeaderTrailingBelowWidthDp = 132.dp,
                    ),
                padding = 12.dp,
            )

        // W3 x H4 (264 x 240): full 4-action rail is visible, header is hidden, and shared
        // action[0] between rail and live-revealed header pill is deduplicated to 4 intents.
        val rendered = render(content, GlanceSurfaceSize(264, 240))
        assertThat(rendered.captured.pendingIntents.size).isEqualTo(4)
        assertThat(rendered.texts()).contains("Material Next")
        assertThat(rendered.texts()).doesNotContain("Keep")
        assertThat(rendered.semanticsDescriptions())
            .containsExactly("Action 0", "Action 1", "Action 2", "Action 3")

        // Shrink vertically to W3 x H3 (264 x 176): rail truncates to 3 actions, header stays
        // hidden.
        rendered.resize(widthDp = 264, heightDp = 176)
        assertThat(rendered.texts()).doesNotContain("Keep")
        assertThat(rendered.semanticsDescriptions())
            .containsExactly("Action 0", "Action 1", "Action 2")

        // Shrink vertically to W3 x H2 (264 x 132): rail collapses and header + primary pill
        // appear.
        rendered.resize(widthDp = 264, heightDp = 132)
        assertThat(rendered.texts()).containsAtLeast("Keep", "Material Next")
        assertThat(rendered.semanticsDescriptions()).containsExactly("Action 0")

        // Shrink vertically to W3 x H1 (264 x 88): both rail and header collapse.
        rendered.resize(widthDp = 264, heightDp = 88)
        assertThat(rendered.texts()).contains("Material Next")
        assertThat(rendered.texts()).doesNotContain("Keep")
        assertThat(rendered.semanticsDescriptions()).isEmpty()

        // Grow back to W3 x H4 (264 x 240): full 4-action rail returns and header hides again.
        rendered.resize(widthDp = 264, heightDp = 240)
        assertThat(rendered.texts()).doesNotContain("Keep")
        assertThat(rendered.semanticsDescriptions())
            .containsExactly("Action 0", "Action 1", "Action 2", "Action 3")

        // Shrink horizontally to W2 x H4 (176 x 240): rail collapses, header + pill appear.
        rendered.resize(widthDp = 176, heightDp = 240)
        assertThat(rendered.texts()).containsAtLeast("Keep", "Material Next")
        assertThat(rendered.semanticsDescriptions()).containsExactly("Action 0")

        // Shrink horizontally to W1 x H4 (110 x 240): header title stays, trailing pill collapses.
        rendered.resize(widthDp = 110, heightDp = 240)
        assertThat(rendered.texts()).containsAtLeast("Keep", "Material Next")
        assertThat(rendered.semanticsDescriptions()).isEmpty()

        // Grow back to W3 x H4: full 4-action rail returns cleanly.
        rendered.resize(widthDp = 264, heightDp = 240)
        assertThat(rendered.texts()).doesNotContain("Keep")
        assertThat(rendered.semanticsDescriptions())
            .containsExactly("Action 0", "Action 1", "Action 2", "Action 3")

        // When hideHeader = false, header stays visible full-width above the body+rail split.
        val visibleHeaderContent =
            MatrixCardContent(
                primary = TemplateText("Keep"),
                compactHeader = true,
                hero =
                    ItemList(
                        items = listOf(compactListItem("Material Next")),
                        isScrollable = false,
                    ),
                quickActions = CardQuickActions.AdaptiveRail(actions, hideHeader = false),
                liveResize = LiveResizeSpec(collapseHeaderInCompactHeight = true),
                padding = 12.dp,
            )
        val visibleHeaderRendered = render(visibleHeaderContent, GlanceSurfaceSize(264, 264))
        assertThat(visibleHeaderRendered.texts()).containsAtLeast("Keep", "Material Next")
        assertThat(visibleHeaderRendered.semanticsDescriptions())
            .containsExactly("Action 0", "Action 1", "Action 2", "Action 3")

        visibleHeaderRendered.resize(widthDp = 176, heightDp = 264)
        assertThat(visibleHeaderRendered.texts()).containsAtLeast("Keep", "Material Next")
        assertThat(visibleHeaderRendered.semanticsDescriptions()).isEmpty()

        visibleHeaderRendered.resize(widthDp = 264, heightDp = 88)
        assertThat(visibleHeaderRendered.texts()).contains("Material Next")
        assertThat(visibleHeaderRendered.texts()).doesNotContain("Keep")
        assertThat(visibleHeaderRendered.semanticsDescriptions()).isEmpty()
    }

    @Test
    fun liveResize_collapsesHeaderInCompactHeightAndTrailingInNarrowWidth() = runTest {
        val refreshAction = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("brief://refresh"))
        val content =
            MatrixCardContent(
                primary = TemplateText("Morning Brief"),
                trailing =
                    IconButton(TEST_VECTOR_GLYPH, "Refresh", refreshAction, contained = true),
                compactHeader = true,
                compactTrailingPill = true,
                hero = ItemList(items = listOf(compactListItem("Yosemite")), isScrollable = false),
                liveResize =
                    LiveResizeSpec(
                        collapseHeaderInCompactHeight = true,
                        collapseHeaderTrailingBelowWidthDp = 132.dp,
                    ),
                padding = 12.dp,
            )

        val rendered = render(content, GlanceSurfaceSize(176, 176))
        assertThat(rendered.texts()).containsAtLeast("Morning Brief", "Yosemite")
        assertThat(rendered.semanticsDescriptions()).containsExactly("Refresh")

        // Narrow width (W1): header title stays while trailing button collapses.
        rendered.resize(widthDp = 110, heightDp = 176)
        assertThat(rendered.texts()).containsAtLeast("Morning Brief", "Yosemite")
        assertThat(rendered.semanticsDescriptions()).isEmpty()

        // Compact height (H1): entire header collapses.
        rendered.resize(widthDp = 176, heightDp = 88)
        assertThat(rendered.texts()).contains("Yosemite")
        assertThat(rendered.texts()).doesNotContain("Morning Brief")
        assertThat(rendered.semanticsDescriptions()).isEmpty()

        // Grow back restores both header and trailing button.
        rendered.resize(widthDp = 176, heightDp = 176)
        assertThat(rendered.texts()).containsAtLeast("Morning Brief", "Yosemite")
        assertThat(rendered.semanticsDescriptions()).containsExactly("Refresh")

        // Trailing-only header collapses its entire header wrapper (including slotSpacing) at W1.
        val trailingOnly =
            MatrixCardContent(
                trailing =
                    IconButton(TEST_VECTOR_GLYPH, "Refresh", refreshAction, contained = true),
                compactHeader = true,
                compactTrailingPill = true,
                hero = ItemList(items = listOf(compactListItem("Yosemite")), isScrollable = false),
                liveResize =
                    LiveResizeSpec(
                        collapseHeaderInCompactHeight = true,
                        collapseHeaderTrailingBelowWidthDp = 132.dp,
                    ),
                padding = 12.dp,
                slotSpacing = 8.dp,
            )
        val trailingOnlyRendered = render(trailingOnly, GlanceSurfaceSize(176, 176))
        val cardColumn = trailingOnlyRendered.firstLayoutChild().layoutChildren().single()
        assertThat(trailingOnlyRendered.semanticsDescriptions()).containsExactly("Refresh")
        assertThat(cardColumn.layoutChildren()).hasSize(2)
        trailingOnlyRendered.resize(widthDp = 110, heightDp = 176)
        assertThat(trailingOnlyRendered.semanticsDescriptions()).isEmpty()
        assertThat(cardColumn.layoutChildren()).hasSize(1)

        // Compact pill with topPadding = 4dp and slotSpacing = 0dp restores both top padding and
        // a 4dp header-to-body gap when horizontal live resize collapses the pill.
        val zeroGapPill =
            MatrixCardContent(
                primary = TemplateText("Morning Brief"),
                trailing =
                    IconButton(TEST_VECTOR_GLYPH, "Refresh", refreshAction, contained = true),
                compactHeader = true,
                compactTrailingPill = true,
                hero = ItemList(items = listOf(compactListItem("Yosemite")), isScrollable = false),
                liveResize =
                    LiveResizeSpec(
                        collapseHeaderInCompactHeight = true,
                        collapseHeaderTrailingBelowWidthDp = 240.dp,
                    ),
                padding = 12.dp,
                topPadding = 4.dp,
                slotSpacing = 0.dp,
            )
        val zeroGapRendered = render(zeroGapPill, GlanceSurfaceSize(264, 176))
        assertThat(zeroGapRendered.semanticsDescriptions()).containsExactly("Refresh")
        // Pill visible: topPaddingSpacer is collapsed, so cardColumn has [headerWrapper, hero] and
        // headerWrapper has only [Header] (restored 4dp gap is collapsed).
        assertThat(zeroGapRendered.cardColumn().layoutChildren()).hasSize(2)
        val headerWrapper = zeroGapRendered.cardColumn().layoutChildren()[0]
        assertThat(headerWrapper.layoutChildren()).hasSize(1)

        zeroGapRendered.resize(widthDp = 176, heightDp = 176)
        assertThat(zeroGapRendered.semanticsDescriptions()).isEmpty()
        // Pill collapsed: cardColumn has [topPaddingSpacer (8dp), headerWrapper, hero] and
        // headerWrapper has [Header, restored 4dp gap].
        val collapsedChildren = zeroGapRendered.cardColumn().layoutChildren()
        assertThat(collapsedChildren).hasSize(3)
        assertThat(collapsedChildren[0].height).isWithin(1f).of(8.dpToPx(context))
        assertThat(headerWrapper.layoutChildren()).hasSize(2)
        assertThat(headerWrapper.layoutChildren()[1].height).isWithin(1f).of(4.dpToPx(context))
    }

    @Test
    fun bulb_listFallbackVector_rendersInRemoteCompose() = runTest {
        val bulb =
            MatrixBulbContent(
                component =
                    IconButton(
                        icon = R.drawable.glance_adaptive_appwidget_ic_list_fallback,
                        contentDescription = "Standup",
                    )
            )
        val rendered =
            render(bulb, GlanceSurfaceSize(56, 56), surface = AppWidgetSurface.MOBILE_LOCK_SCREEN)
        assertThat(rendered.captured.bytes).isNotEmpty()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun card_clipsCornersUsingSystemBackgroundRadius() = runTest {
        val density = context.resources.displayMetrics.density
        val rounded =
            render(
                MatrixCardContent(),
                GlanceSurfaceSize(176, 88),
                captureContext = contextWithSystemBackgroundRadius(24f * density),
            )
        val sharp =
            render(
                MatrixCardContent(),
                GlanceSurfaceSize(176, 88),
                captureContext = contextWithSystemBackgroundRadius(1f * density),
            )
        val expectedBackground = context.getColor(android.R.color.system_accent2_50)
        // At xhdpi (2.0), pixel (4, 4) lies outside a 24 dp (48 px) corner arc but inside a 1 dp
        // (2 px) corner arc.
        assertThat(rounded.bitmap.getPixel(4, 4)).isEqualTo(0)
        assertThat(sharp.bitmap.getPixel(4, 4)).isEqualTo(expectedBackground)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun card_withoutSystemBackgroundRadius_fallsBackTo24Dp() = runTest {
        val card =
            render(
                MatrixCardContent(),
                GlanceSurfaceSize(176, 88),
                captureContext = contextWithSystemBackgroundRadius(0f),
            )

        // At xhdpi (2.0), a 24 dp (48 px) corner arc crosses the diagonal at 14 px, and a 28 dp one
        // at 16.4 px.
        assertThat(card.bitmap.getPixel(12, 12)).isEqualTo(0)
        assertThat(card.bitmap.getPixel(15, 15))
            .isEqualTo(context.getColor(android.R.color.system_accent2_50))
    }

    @Test
    fun card_withOpenAppAction_capturesLaunchIntentWhenLauncherExistsAndThrowsWithoutLauncher() =
        runTest {
            val content =
                MatrixCardContent(
                    primary = TemplateText("11,056"),
                    action = GlanceAdaptiveAction.OpenAppAction,
                )

            // Without a launcher activity, OpenAppAction fails fast.
            val error =
                assertThrows(IllegalStateException::class.java) {
                    runBlocking { render(content, GlanceSurfaceSize(264, 132)) }
                }
            assertThat(error.message).contains("OpenAppAction")
            assertThat(error.message).contains("no launcher intent")

            val launcherComponent = registerLauncherActivity()
            val clickable = render(content, GlanceSurfaceSize(264, 132))
            assertThat(clickable.captured.pendingIntents.size).isEqualTo(1)
            val fired = clickable.clickAt(132.dpToPx(context), 66.dpToPx(context))
            assertThat(fired).hasSize(1)
            assertThat(shadowOf(fired.single()).savedIntent.component).isEqualTo(launcherComponent)
        }

    @Test
    fun card_withActionAndOptionalTrailingButton_routesTrailingAndRemainingAreaIndependently() =
        runTest {
            val cardAction = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://track/steps"))
            val trailingAction =
                GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://track/refresh"))
            val content =
                MatrixCardContent(
                    leading = Ring(progress = 0.55f, icon = TEST_VECTOR_GLYPH),
                    primary = TemplateText("11,056"),
                    secondary = TemplateText("Steps"),
                    trailing = IconButton(TEST_VECTOR_GLYPH, "Refresh", trailingAction),
                    action = cardAction,
                )

            val rendered = render(content, GlanceSurfaceSize(348, 132))
            assertThat(rendered.captured.pendingIntents.size).isEqualTo(2)

            // Tap the top-right trailing button (inside the 64x56dp pill at the right edge of the
            // header row): only trailingAction fires.
            val paddingPx = 12.dpToPx(context)
            val headerRow = rendered.cardColumn().layoutChildren().single()
            val trailingButton = headerRow.layoutChildren().last()
            val buttonCenterX =
                paddingPx + headerRow.x + trailingButton.x + trailingButton.width / 2f
            val buttonCenterY =
                paddingPx + headerRow.y + trailingButton.y + trailingButton.height / 2f
            val buttonFired = rendered.clickAt(buttonCenterX, buttonCenterY)
            assertThat(buttonFired).hasSize(1)
            assertThat(shadowOf(buttonFired.single()).savedIntent.dataString)
                .isEqualTo("app://track/refresh")

            // Tap the remaining area of the card (over the leading/primary region and outer
            // padding): only cardAction fires.
            val bodyFired = rendered.clickAt(40.dpToPx(context), 66.dpToPx(context))
            assertThat(bodyFired).hasSize(1)
            assertThat(shadowOf(bodyFired.single()).savedIntent.dataString)
                .isEqualTo("app://track/steps")
        }

    @Test
    fun bulb_containedRing_runsOpenAppAndCustomAction() = runTest {
        val inert =
            render(
                MatrixBulbContent(ContainedRing(progress = 0.55f, value = "42")),
                GlanceSurfaceSize(88, 88),
            )
        assertThat(inert.captured.pendingIntents.size).isEqualTo(0)

        val launcherComponent = registerLauncherActivity()
        val openApp =
            render(
                MatrixBulbContent(
                    ContainedRing(
                        progress = 0.55f,
                        value = "42",
                        action = GlanceAdaptiveAction.OpenAppAction,
                    )
                ),
                GlanceSurfaceSize(88, 88),
            )
        val openFired = openApp.clickAt(44.dpToPx(context), 44.dpToPx(context))
        assertThat(openFired).hasSize(1)
        assertThat(shadowOf(openFired.single()).savedIntent.component).isEqualTo(launcherComponent)

        val customAction = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://steps/bulb"))
        val locked =
            render(
                MatrixBulbContent(
                    ContainedRing(
                        progress = 0.55f,
                        value = "11,056",
                        sensitiveReplacement = "--",
                        action = customAction,
                    )
                ),
                GlanceSurfaceSize(88, 88),
                surface = AppWidgetSurface.MOBILE_LOCK_SCREEN,
            )
        assertThat(locked.texts()).containsExactly("--")
        val lockedFired = locked.clickAt(44.dpToPx(context), 44.dpToPx(context))
        assertThat(lockedFired).hasSize(1)
        assertThat(shadowOf(lockedFired.single()).savedIntent.dataString)
            .isEqualTo("app://steps/bulb")
    }

    @Test
    fun trackTemplate_defaultInertOpenAppAndCustomAction_wireCardAndBulb() = runTest {
        val launcherComponent = registerLauncherActivity()
        val cardSize = GlanceSurfaceSize(264, 132)
        val cardSurface = AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(cardSize)
        val bulbSize = GlanceSurfaceSize(88, 88)
        val bulbSurface = AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(bulbSize)

        val defaultTrack = trackTemplate {
            smallVisual(ProgressRing(0.55f, AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH)))
            primary(AdaptiveText("11,056"))
            secondary(AdaptiveText("Steps"))
        }
        val defaultCard = render(TrackMatrixSelector.select(defaultTrack, cardSurface), cardSize)
        assertThat(defaultCard.captured.pendingIntents.size).isEqualTo(0)
        assertThat(defaultCard.operationsOfType<HostActionOperation>()).isEmpty()

        val defaultBulb = render(TrackMatrixSelector.select(defaultTrack, bulbSurface), bulbSize)
        assertThat(defaultBulb.captured.pendingIntents.size).isEqualTo(0)
        assertThat(defaultBulb.operationsOfType<HostActionOperation>()).isEmpty()

        val openAppTrack = trackTemplate {
            smallVisual(ProgressRing(0.55f, AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH)))
            primary(AdaptiveText("11,056"))
            secondary(AdaptiveText("Steps"))
            action(GlanceAdaptiveAction.OpenAppAction)
        }
        val openAppCard = render(TrackMatrixSelector.select(openAppTrack, cardSurface), cardSize)
        val cardFired = openAppCard.clickAt(132.dpToPx(context), 66.dpToPx(context))
        assertThat(cardFired).hasSize(1)
        assertThat(shadowOf(cardFired.single()).savedIntent.component).isEqualTo(launcherComponent)

        val openAppBulb = render(TrackMatrixSelector.select(openAppTrack, bulbSurface), bulbSize)
        val bulbFired = openAppBulb.clickAt(44.dpToPx(context), 44.dpToPx(context))
        assertThat(bulbFired).hasSize(1)
        assertThat(shadowOf(bulbFired.single()).savedIntent.component).isEqualTo(launcherComponent)

        val customAction = GlanceAdaptiveAction.CallbackAction<NoOpCallback>()
        val customTrack = trackTemplate {
            smallVisual(ProgressRing(0.55f, AdaptiveIcon.fromResource(TEST_VECTOR_GLYPH)))
            primary(AdaptiveText("11,056"))
            action(customAction)
        }
        val customCard =
            render(
                TrackMatrixSelector.select(customTrack, cardSurface),
                cardSize,
                renderer = RemoteComposeMatrixRenderer.forWidget("track_steps"),
            )
        val customFired = customCard.clickAt(132.dpToPx(context), 66.dpToPx(context))
        assertThat(customFired).hasSize(1)
        assertThat(
                shadowOf(customFired.single())
                    .savedIntent
                    .getStringExtra("androidx.glance.adaptive.core.extra.WIDGET_NAME")
            )
            .isEqualTo("track_steps")
    }

    private suspend fun render(
        content: MatrixContent,
        dimensions: GlanceSurfaceSize,
        surface: AppWidgetSurface = AppWidgetSurface.MOBILE_HOME_SCREEN,
        captureContext: Context = context,
        playbackContext: Context = context,
        renderer:
            ArchetypeRenderer<
                GlanceAdaptiveTemplate,
                AppWidgetSurface,
                MatrixContent,
                AppWidgetRenderResult,
            > =
            RemoteComposeMatrixRenderer,
    ): RenderedDocument {
        val sizedSurface = surface.withDimensions(dimensions)
        val output = renderer.render(DummyTemplate, content, sizedSurface)
        assertThat(output).isInstanceOf(RemoteComposeRenderResult::class.java)
        val rcOutput = output as RemoteComposeRenderResult
        return captureAndRender(
            context = playbackContext,
            widthDp = dimensions.widthDp,
            heightDp = dimensions.heightDp,
            captureContext = captureContext,
            content = rcOutput.content,
        )
    }

    private fun contextWithSystemColors(colors: Map<Int, Int>): Context =
        object : ContextWrapper(context) {
            @Suppress("DEPRECATION")
            private val wrappedResources =
                object :
                    Resources(
                        context.resources.assets,
                        context.resources.displayMetrics,
                        context.resources.configuration,
                    ) {
                    override fun getColor(id: Int, theme: Theme?): Int =
                        colors[id] ?: context.resources.getColor(id, theme)
                }

            override fun getResources(): Resources = wrappedResources
        }

    private fun contextWithSystemBackgroundRadius(radiusPx: Float): Context =
        object : ContextWrapper(context) {
            @Suppress("DEPRECATION")
            private val wrappedResources =
                object :
                    Resources(
                        context.resources.assets,
                        context.resources.displayMetrics,
                        context.resources.configuration,
                    ) {
                    override fun getDimension(id: Int): Float =
                        if (id == android.R.dimen.system_app_widget_background_radius) {
                            radiusPx
                        } else {
                            context.resources.getDimension(id)
                        }
                }

            override fun getResources(): Resources = wrappedResources
        }

    private fun Bitmap.containsColor(color: Int): Boolean {
        val pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)
        return pixels.any { it == color }
    }

    private fun RenderedDocument.cardColumn() = firstLayoutChild().layoutChildren().single()

    private fun registerLauncherActivity(): ComponentName {
        val component = ComponentName(context, LauncherTestActivity::class.java)
        shadowOf(context.packageManager).apply {
            addActivityIfNotPresent(component)
            addIntentFilterForActivity(
                component,
                IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) },
            )
        }
        return component
    }

    private class LauncherTestActivity : Activity()

    private object DummyTemplate : GlanceAdaptiveTemplate(templateId = 0)

    private class NoOpCallback : GlanceAdaptiveActionCallback {
        override suspend fun onAction(
            context: Context,
            widgetName: String,
            widgetId: String?,
            parameters: Bundle,
        ) {}
    }
}
