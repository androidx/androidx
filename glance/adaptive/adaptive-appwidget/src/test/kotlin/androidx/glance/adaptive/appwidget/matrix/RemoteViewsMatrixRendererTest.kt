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
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Spanned
import android.text.style.TextAppearanceSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.collection.floatListOf
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteViewsActions
import androidx.glance.adaptive.appwidget.components.density
import androidx.glance.adaptive.appwidget.components.dpToPx
import androidx.glance.adaptive.appwidget.components.graph.GraphOverlay
import androidx.glance.adaptive.appwidget.components.icon.buildRemoteViews
import androidx.glance.adaptive.appwidget.components.iconbutton.buildRemoteViews
import androidx.glance.adaptive.appwidget.matrix.remoteviews.RemoteViewsMatrixRenderer
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.appwidget.templates.quickactions.QuickActionsMatrixSelector
import androidx.glance.adaptive.appwidget.templates.track.TrackMatrixSelector
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.action.GlanceAdaptiveActionCallback
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.slots.Badge
import androidx.glance.adaptive.core.slots.ChartLabel
import androidx.glance.adaptive.core.slots.ContainedRing
import androidx.glance.adaptive.core.slots.Graph
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.IconButton
import androidx.glance.adaptive.core.slots.IconGrid
import androidx.glance.adaptive.core.slots.IconTile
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
import androidx.glance.adaptive.core.templates.quickactions.QuickActionsTemplate
import androidx.glance.adaptive.core.templates.track.trackTemplate
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
class RemoteViewsMatrixRendererTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    /** The renderer reads the matrix only, so the template is never looked at. */
    private val template = object : GlanceAdaptiveTemplate() {}

    private val week =
        Graph(
            values = floatListOf(*FloatArray(7) { i -> 1_000f * (i + 1) }),
            labels = listOf("T", "F", "S", "S", "M", "T", "W"),
            goal = 5_000f,
        )

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun graph_drawsTheGoalLineAndTheValuesAndTheFooter() {
        fun content(overlay: GraphOverlay?, footer: TemplateText?) =
            MatrixCardContent(
                leading = Ring(progress = 0.55f),
                hero = Graph(week.values, week.labels, week.goal),
                actions = listOf(TemplateText("Goal 55%")),
                graphOverlay = overlay,
                footer = footer,
                slotSpacing = 8.dp,
            )
        val size = GlanceSurfaceSize(352, 352)
        val overlay =
            GraphOverlay(
                barValues = listOf(null, null, null, "7K", "9K", "12K", "14K"),
                goalLabel = "10K GOAL",
                goalFraction = 0.5f,
            )
        val root = render(content(overlay, TemplateText("Averaging more")), size)
        val chart =
            root.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_bar_chart)
        val bars = root.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_bars)
        val label = root.findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_goal_label)
        val full =
            bars
                .getChildAt(6)
                .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_bar_fill)

        fun center(view: View) =
            Rect(0, 0, view.width, view.height)
                .also { chart.offsetDescendantRectToMyCoords(view, it) }
                .exactCenterY()
        // The last bar is a full one, so its center is where a goal of half a bar is.
        assertThat(center(label)).isWithin(2 * context.density).of(center(full))

        fun value(bar: Int) =
            bars
                .getChildAt(bar)
                .findViewById<TextView>(R.id.glance_adaptive_appwidget_remoteviews_bar_value)
        assertThat(value(6).text.toString()).isEqualTo("14K")
        assertThat(value(6).visibility).isEqualTo(View.VISIBLE)
        assertThat(value(0).visibility).isEqualTo(View.GONE)

        val footerId = R.id.glance_adaptive_appwidget_remoteviews_footer
        assertThat(root.findViewById<TextView>(footerId).text.toString())
            .isEqualTo("Averaging more")
        assertThat(root.findViewById<TextView>(footerId).maxLines).isEqualTo(2)

        // The host reapplies an update to the same views, which must not keep any of it.
        RemoteViewsMatrixRenderer.renderRemoteViews(
                context,
                template,
                content(overlay = null, footer = null),
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(size),
            )
            .reapply(context, root)
        assertThat(root.findViewById<View>(footerId).visibility).isEqualTo(View.GONE)
        assertThat(
                root.findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_goal).visibility
            )
            .isEqualTo(View.GONE)
        val updated = root.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_bars)
        assertThat(
                updated
                    .getChildAt(6)
                    .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_bar_value)
                    .visibility
            )
            .isEqualTo(View.GONE)
    }

    @Test
    fun graph_labelsAreTwelveSpAndNeverShortenedToDots() {
        val gaps =
            listOf(176, 264).map { heightDp ->
                val root = render(fullCard(), GlanceSurfaceSize(176, heightDp))
                val label =
                    root.findViewById<TextView>(
                        R.id.glance_adaptive_appwidget_remoteviews_bar_label
                    )
                assertThat(label.textSize).isWithin(0.5f).of(spToPx(12f))
                assertThat(label.ellipsize).isNull()
                label.paddingTop
            }
        assertThat(gaps)
            .containsExactly(2f.dpToPx(context.density), 6f.dpToPx(context.density))
            .inOrder()
    }

    @Test
    fun supportingValue_isASmallCenteredLabelOnlyInANarrowColumn() {
        fun value(size: GlanceSurfaceSize, hero: Graph? = null): TextView =
            render(MatrixCardContent(hero = hero, actions = listOf(TemplateText("Goal 55%"))), size)
                .findViewById(R.id.glance_adaptive_appwidget_remoteviews_supporting_value)

        val narrow = value(GlanceSurfaceSize(88, 176))
        assertThat(narrow.textSize).isWithin(0.5f).of(spToPx(12f))
        assertThat(narrow.maxLines).isEqualTo(2)
        assertThat(narrow.gravity and Gravity.HORIZONTAL_GRAVITY_MASK)
            .isEqualTo(Gravity.CENTER_HORIZONTAL)

        val wide = value(GlanceSurfaceSize(176, 264), hero = week)
        assertThat(wide.textSize).isWithin(0.5f).of(spToPx(16f))
        assertThat(wide.maxLines).isEqualTo(1)
        for (text in listOf(narrow, wide)) {
            assertThat(text.currentTextColor)
                .isEqualTo(
                    context.getColor(R.color.glance_adaptive_appwidget_remoteviews_on_surface)
                )
        }
        val withoutHero =
            render(
                MatrixCardContent(actions = listOf(TemplateText("Goal 55%"))),
                GlanceSurfaceSize(176, 132),
            )
        val withHero =
            render(
                MatrixCardContent(hero = week, actions = listOf(TemplateText("Goal 55%"))),
                GlanceSurfaceSize(176, 264),
            )
        assertThat(
                (actionRow(withoutHero) as LinearLayout).gravity and
                    Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK
            )
            .isEqualTo(Gravity.CENTER_HORIZONTAL)
        assertThat(
                (actionRow(withHero) as LinearLayout).gravity and
                    Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK
            )
            .isEqualTo(Gravity.START)
    }

    @Test
    fun colors_followTheDesignsRoles() {
        fun color(id: Int) = context.getColor(id)
        fun textColor(root: View, id: Int) = root.findViewById<TextView>(id).currentTextColor

        val headline =
            render(
                MatrixCardContent(
                    primary = TemplateText("48"),
                    secondary = TemplateText("Steps"),
                    wideHeadline = true,
                    hero =
                        Graph(
                            values = floatListOf(1f, 2f),
                            labels = listOf("M", "T"),
                            startLabel = ChartLabel("7 Day Avg"),
                            endLabel = ChartLabel("13,843"),
                        ),
                ),
                GlanceSurfaceSize(352, 264),
            )
        assertThat(secondary(headline).currentTextColor)
            .isEqualTo(color(R.color.glance_adaptive_appwidget_remoteviews_on_surface_variant))
        val onSecondaryContainer =
            color(R.color.glance_adaptive_appwidget_remoteviews_on_secondary_container)
        assertThat(textColor(headline, R.id.glance_adaptive_appwidget_remoteviews_bar_label))
            .isEqualTo(onSecondaryContainer)
        assertThat(
                textColor(
                    headline,
                    R.id.glance_adaptive_appwidget_remoteviews_chart_caption_end,
                )
            )
            .isEqualTo(onSecondaryContainer)
        val primary = color(R.color.glance_adaptive_appwidget_remoteviews_primary)
        assertThat(
                textColor(
                    headline,
                    R.id.glance_adaptive_appwidget_remoteviews_chart_caption_start,
                )
            )
            .isEqualTo(primary)
        val bar = headline.findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_bar_fill)
        assertThat(bar.backgroundTintList?.defaultColor).isEqualTo(primary)

        val plain =
            render(
                MatrixCardContent(
                    primary = TemplateText("48"),
                    secondary = TemplateText("Steps"),
                ),
                GlanceSurfaceSize(352, 264),
            )
        assertThat(secondary(plain).currentTextColor).isEqualTo(primary)

        val onTertiary = color(R.color.glance_adaptive_appwidget_remoteviews_on_tertiary)
        val onPrimary = color(R.color.glance_adaptive_appwidget_remoteviews_on_primary)
        val emphasized =
            Graph(
                values = floatListOf(0.5f, 1f),
                labels = listOf("M", "T"),
                emphasized = booleanArrayOf(false, true),
            )
        val overlay = GraphOverlay(listOf("5K", "10K"))
        for (size in listOf(GlanceSurfaceSize(352, 352), GlanceSurfaceSize(88, 352))) {
            val bars =
                render(MatrixCardContent(hero = emphasized, graphOverlay = overlay), size)
                    .findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_bars)
            assertThat(
                    textColor(
                        bars.getChildAt(0),
                        R.id.glance_adaptive_appwidget_remoteviews_bar_value,
                    )
                )
                .isEqualTo(onPrimary)
            assertThat(
                    textColor(
                        bars.getChildAt(1),
                        R.id.glance_adaptive_appwidget_remoteviews_bar_value,
                    )
                )
                .isEqualTo(onTertiary)
        }
    }

    @Test
    fun graph_allBarsHaveConsistentWidthAndFlushOuterEdges() {
        for (widthDp in listOf(176, 264, 348)) {
            for (heightDp in listOf(176, 264)) {
                val root = render(fullCard(), GlanceSurfaceSize(widthDp, heightDp))
                val barsRow =
                    root.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_bars)
                assertThat(barsRow.childCount).isEqualTo(week.values.size)

                val firstColumn = barsRow.getChildAt(0)
                val lastColumn = barsRow.getChildAt(barsRow.childCount - 1)
                assertThat(firstColumn.left).isEqualTo(0)
                assertThat(lastColumn.right).isEqualTo(barsRow.width)

                val barWidths =
                    (0 until barsRow.childCount).map { i ->
                        barsRow
                            .getChildAt(i)
                            .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_bar_fill)
                            .width
                    }
                // LinearLayout distributes integer remainder pixels across weighted children by at
                // most 1px; no bar (including first or last) may be wider than that.
                assertThat(barWidths.max() - barWidths.min()).isAtMost(1)
            }
        }
    }

    @Test
    fun graph_rendersStartAndEndLabelsWithOptionalIcon() {
        val captioned =
            Graph(
                values = floatListOf(0.4f, 0.95f),
                labels = listOf("T", "W"),
                goal = 1.0f,
                emphasized = booleanArrayOf(true, false),
                startLabel = ChartLabel("7 Day Avg"),
                endLabel = ChartLabel("13,843", icon = GLYPH),
            )
        val root =
            render(
                MatrixCardContent(primary = TemplateText("11,056"), hero = captioned),
                GlanceSurfaceSize(348, 264),
            )

        val startText =
            root.findViewById<TextView>(
                R.id.glance_adaptive_appwidget_remoteviews_chart_caption_start
            )
        val startIcon =
            root.findViewById<ImageView>(
                R.id.glance_adaptive_appwidget_remoteviews_chart_caption_start_icon
            )
        val endText =
            root.findViewById<TextView>(
                R.id.glance_adaptive_appwidget_remoteviews_chart_caption_end
            )
        val endIcon =
            root.findViewById<ImageView>(
                R.id.glance_adaptive_appwidget_remoteviews_chart_caption_end_icon
            )

        assertThat(startText.text.toString()).isEqualTo("7 Day Avg")
        assertThat(startIcon.visibility).isEqualTo(View.GONE)
        assertThat(endText.text.toString()).isEqualTo("13,843")
        assertThat(endIcon.visibility).isEqualTo(View.VISIBLE)

        // Neither bar reaches the goal, so only the explicit flag can tell them apart.
        val barsRow = root.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_bars)
        val barTints =
            (0 until barsRow.childCount).map { i ->
                barsRow
                    .getChildAt(i)
                    .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_bar_fill)
                    .backgroundTintList
                    ?.defaultColor
            }
        assertThat(barTints[0]).isNotNull()
        assertThat(barTints[0]).isNotEqualTo(barTints[1])
    }

    @Test
    fun graph_rendersEndLabelAlone() {
        val root =
            render(
                MatrixCardContent(
                    primary = TemplateText("11,056"),
                    hero =
                        Graph(values = floatListOf(0.4f, 0.95f), endLabel = ChartLabel("13,843")),
                ),
                GlanceSurfaceSize(348, 264),
            )

        val startText =
            root.findViewById<TextView>(
                R.id.glance_adaptive_appwidget_remoteviews_chart_caption_start
            )
        val endText =
            root.findViewById<TextView>(
                R.id.glance_adaptive_appwidget_remoteviews_chart_caption_end
            )

        assertThat(startText.visibility).isEqualTo(View.GONE)
        assertThat(endText.visibility).isEqualTo(View.VISIBLE)
        assertThat(endText.text.toString()).isEqualTo("13,843")
    }

    @Test
    fun graph_tallestBarFillsFullAvailableHeightAboveLabel() {
        for (heightDp in listOf(176, 264)) {
            val root = render(fullCard(), GlanceSurfaceSize(348, heightDp))
            val barsRow =
                root.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_bars)
            val lastColumn = barsRow.getChildAt(barsRow.childCount - 1)
            val lastBarFill =
                lastColumn.findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_bar_fill)
            val lastLabel =
                lastColumn.findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_bar_label)

            assertThat(lastColumn.height).isEqualTo(barsRow.height)
            assertThat(lastBarFill.top).isEqualTo(0)
            assertThat(lastLabel.bottom).isEqualTo(lastColumn.height)
        }
    }

    @Test
    fun graph_dottedDrawsOneDotPerValueWithoutLabels() {
        val water =
            Graph(values = floatListOf(*FloatArray(8) { if (it < 6) 1f else 0f }), dotted = true)
        val root =
            render(
                MatrixCardContent(primary = TemplateText("6 / 8"), hero = water),
                GlanceSurfaceSize(348, 176),
            )
        val barsRow = root.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_bars)

        assertThat(barsRow.childCount).isEqualTo(8)
        val dots =
            (0 until barsRow.childCount).map { i ->
                barsRow
                    .getChildAt(i)
                    .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_bar_fill)
            }
        // Dots keep their own size, square, rather than stretching like bars.
        assertThat(dots.map { it.height }.toSet()).hasSize(1)
        assertThat(dots[0].width).isEqualTo(dots[0].height)
        val label =
            barsRow
                .getChildAt(0)
                .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_bar_label)
        assertThat(label.visibility).isEqualTo(View.GONE)
    }

    @Test
    fun actionRow_isShownWithActionsAndHiddenWithout() {
        val withActions = render(fullCard(), GlanceSurfaceSize(348, 132))
        assertThat(actionRow(withActions).visibility).isEqualTo(View.VISIBLE)

        val withoutActions =
            render(MatrixCardContent(primary = TemplateText("11,056")), GlanceSurfaceSize(348, 132))
        assertThat(actionRow(withoutActions).visibility).isEqualTo(View.GONE)
    }

    @Test
    fun actionRow_keepsThePositionOfAMissingAction() {
        val card =
            MatrixCardContent(
                primary = TemplateText("11,056"),
                actions = listOf(null, TemplateText("3,118 to go")),
            )
        val row = actionRow(render(card, GlanceSurfaceSize(348, 132)))

        // The empty first position keeps its spacer, so the value stays at the trailing edge.
        assertThat(row.childCount).isEqualTo(2)
        assertThat(row.getChildAt(1).right).isEqualTo(row.width)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun trackCard_w2PlacesSecondaryUnderPrimary() {
        val track = trackTemplate {
            smallVisual(ProgressRing(0.55f))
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
        val w2Primary =
            w2.findViewById<TextView>(R.id.glance_adaptive_appwidget_remoteviews_primary)
        val w2Secondary = secondary(w2)

        assertThat(w2Primary.text.toString()).isEqualTo("11,056")
        assertThat(w2Secondary.visibility).isEqualTo(View.VISIBLE)
        assertThat(w2Secondary.text.toString()).isEqualTo("Steps")
        assertThat(w2Secondary.top).isAtLeast(w2Primary.bottom)
        assertThat(w2Secondary.left).isEqualTo(w2Primary.left)

        val w3Size = GlanceSurfaceSize(264, 132)
        val w3 =
            render(
                TrackMatrixSelector.select(
                    track,
                    AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(w3Size),
                ),
                w3Size,
            )
        val w3Primary =
            w3.findViewById<TextView>(R.id.glance_adaptive_appwidget_remoteviews_primary)
        val w3Secondary = secondary(w3)

        assertThat(w3Secondary.left).isAtLeast(w3Primary.right)
        assertThat(w2Primary.textSize).isLessThan(w3Primary.textSize)
        assertThat(w2Secondary.textSize).isEqualTo(w3Secondary.textSize)
    }

    @Test
    fun header_showsSecondaryTextOnlyWhenPresent() {
        val withSecondary = render(fullCard(), GlanceSurfaceSize(348, 132))
        assertThat(secondary(withSecondary).visibility).isEqualTo(View.VISIBLE)
        assertThat(secondary(withSecondary).text.toString()).isEqualTo("Steps")

        val withoutSecondary =
            render(MatrixCardContent(primary = TemplateText("11,056")), GlanceSurfaceSize(348, 132))
        assertThat(secondary(withoutSecondary).visibility).isEqualTo(View.GONE)
    }

    @Test
    fun header_longSecondaryTextIsEllipsizedBeforeItSqueezesThePrimaryText() {
        val root =
            render(
                MatrixCardContent(
                    leading = Ring(progress = 0.55f),
                    primary = TemplateText("11,056"),
                    secondary = TemplateText("Steps walked since midnight on all of your devices"),
                ),
                GlanceSurfaceSize(348, 132),
            )

        val primary =
            root.findViewById<TextView>(R.id.glance_adaptive_appwidget_remoteviews_primary)
        // 348 dp wide less 2 x 12 dp padding leaves 324 dp, of which the secondary takes 40%.
        val capPx = (324f * 0.4f).dpToPx(context.density)
        assertThat(secondary(root).maxWidth).isEqualTo(capPx)
        assertThat(secondary(root).width).isAtMost(capPx)
        assertThat(primary.width).isGreaterThan(0)
    }

    // The platform draws 20 sp text 28 dp large at font scale 1.5, and 32 dp large at 1.8.

    @Test
    @Config(fontScale = 1.5f)
    fun header_keepsThePrimaryDigitsThatStillFitAtTheFontScale() {
        assertThat(primaryText(GlanceSurfaceSize(176, 88), secondary = null)).isEqualTo("11056")
        // The secondary text does grow, and leaves less room.
        assertThat(primaryText(GlanceSurfaceSize(220, 88), secondary = "Steps")).isEqualTo("11K")
    }

    @Test
    @Config(fontScale = 1.8f)
    fun header_shortensThePrimaryTextThatNoLongerFitsAtTheFontScale() {
        assertThat(primaryText(GlanceSurfaceSize(176, 88), secondary = null)).isEqualTo("11K")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun header_drawsAWideHeadlineInFullFromW2() {
        fun content(size: GlanceSurfaceSize) =
            MatrixCardContent(
                leading = Ring(progress = 0.55f),
                primary = TemplateText("11,056"),
                secondary = TemplateText("Steps"),
                wideHeadline = true,
                compactHeader = size.widthDp == 176,
            )
        for ((size, expected) in
            listOf(
                GlanceSurfaceSize(88, 176) to "11K",
                GlanceSurfaceSize(176, 88) to "11,056",
                GlanceSurfaceSize(264, 88) to "11,056",
                GlanceSurfaceSize(352, 88) to "11,056",
            )) {
            val root = render(content(size), size)
            val headline =
                root.findViewById<TextView>(R.id.glance_adaptive_appwidget_remoteviews_primary)
            assertThat(headline.text.toString()).isEqualTo(expected)
            val spans =
                (headline.text as Spanned).getSpans(
                    0,
                    headline.text.length,
                    TextAppearanceSpan::class.java,
                )
            assertThat(spans).hasLength(1)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun graph_inANarrowColumnShowsEveryRowInFull() {
        val content =
            MatrixCardContent(
                leading = Ring(progress = 0.55f),
                primary = TemplateText("11,056"),
                secondary = TemplateText("Steps"),
                hero = Graph(week.values, week.labels, week.goal),
                actions = listOf(TemplateText("Goal 55%")),
                graphOverlay = GraphOverlay(List(7) { "10K" }),
                slotSpacing = 6.dp,
                wideHeadline = true,
            )
        for (heightDp in listOf(308, 312, 352, 419)) {
            val rows =
                render(content, GlanceSurfaceSize(88, heightDp))
                    .findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_bars)
            assertThat(rows.childCount).isEqualTo(7)
            assertThat(rows.getChildAt(0).top).isAtLeast(0)
            assertThat(rows.getChildAt(6).bottom).isAtMost(rows.height)
            // No bar is flattened to make the rows fit.
            val barHeights =
                (0..6).map {
                    rows
                        .getChildAt(it)
                        .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_bar_fill)
                        .height
                }
            assertThat(barHeights.distinct()).hasSize(1)
            assertThat(barHeights.first()).isAtLeast(16f.dpToPx(context.density))
            val value =
                rows
                    .getChildAt(6)
                    .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_bar_value)
            assertThat(value.visibility).isEqualTo(View.VISIBLE)
        }
    }

    @Test
    @Config(qualifiers = "420dpi", fontScale = 2f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun graph_inANarrowColumnWithLargeFontScaleDoesNotOverflow() {
        val content =
            MatrixCardContent(
                leading = Ring(progress = 0.55f),
                primary = TemplateText("11,056"),
                secondary = TemplateText("Steps"),
                hero = Graph(week.values, week.labels, week.goal),
                actions = listOf(TemplateText("Goal 55%")),
                slotSpacing = 6.dp,
                wideHeadline = true,
            )
        val root = render(content, GlanceSurfaceSize(88, 352))
        val bars = root.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_bars)
        if (bars != null && bars.childCount > 0) {
            assertThat(bars.getChildAt(bars.childCount - 1).bottom).isAtMost(bars.height)
        }
    }

    @Test
    @Config(qualifiers = "420dpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun graph_inANarrowColumnDoesNotOverflowOrEllipsizeLabelsAt420Dpi() {
        val content =
            MatrixCardContent(
                hero = Graph(week.values, week.labels, week.goal),
                graphOverlay = GraphOverlay(List(7) { "10K" }),
            )
        // 136 dp hero height (152 dp card with 8 dp vertical padding) holds seven 16 dp rows and
        // six 4 dp gaps without rounding overflow at 2.625 density.
        for (heightDp in listOf(220, 308, 352)) {
            val rows =
                render(content, GlanceSurfaceSize(88, heightDp))
                    .findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_bars)
            assertThat(rows.childCount).isEqualTo(7)
            assertThat(rows.getChildAt(0).top).isAtLeast(0)
            assertThat(rows.getChildAt(6).bottom).isAtMost(rows.height)
            val label =
                rows
                    .getChildAt(0)
                    .findViewById<TextView>(R.id.glance_adaptive_appwidget_remoteviews_bar_label)
            assertThat(label.ellipsize).isNull()
        }
        // Extreme goal fractions (0f and 1f) also render without invalid weight sums.
        for (goal in listOf(0f, 1f)) {
            render(
                MatrixCardContent(
                    hero = Graph(week.values, week.labels),
                    graphOverlay = GraphOverlay(goalLabel = "10K GOAL", goalFraction = goal),
                ),
                GlanceSurfaceSize(352, 352),
            )
        }
    }

    private fun primaryText(dimensions: GlanceSurfaceSize, secondary: String?): String {
        val root =
            render(
                MatrixCardContent(
                    leading = Ring(progress = 0.55f),
                    primary = TemplateText("11,056"),
                    secondary = secondary?.let { TemplateText(it) },
                ),
                dimensions,
            )
        return root
            .findViewById<TextView>(R.id.glance_adaptive_appwidget_remoteviews_primary)
            .text
            .toString()
    }

    @Test
    @Config(fontScale = 1.15f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun graph_inANarrowColumnKeepsWholeRowsAtALargeFontScale() {
        val content =
            MatrixCardContent(
                leading = Ring(progress = 0.55f),
                primary = TemplateText("11,056"),
                secondary = TemplateText("Steps"),
                hero = Graph(week.values, week.labels, week.goal),
                actions = listOf(TemplateText("Goal 55%")),
                slotSpacing = 6.dp,
                wideHeadline = true,
            )
        for (heightDp in listOf(264, 310, 332)) {
            val rows =
                render(content, GlanceSurfaceSize(88, heightDp))
                    .findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_bars)
            assertThat(rows.getChildAt(0).top).isAtLeast(0)
            assertThat(rows.getChildAt(rows.childCount - 1).bottom).isAtMost(rows.height)
        }
    }

    @Test
    fun card_shortRowKeepsItsSidePaddingAndGivesUpTheRest() {
        val root =
            render(
                MatrixCardContent(
                    leading = Ring(progress = 0.55f),
                    primary = TemplateText("11,056"),
                    secondary = TemplateText("Steps"),
                ),
                GlanceSurfaceSize(344, 72),
            )

        val card = root.findViewById<View>(android.R.id.background)
        val density = context.density
        assertThat(card.paddingLeft).isEqualTo(12f.dpToPx(density))
        assertThat(card.paddingRight).isEqualTo(12f.dpToPx(density))
        assertThat(card.paddingTop).isEqualTo(8f.dpToPx(density))
        assertThat(card.paddingBottom).isEqualTo(8f.dpToPx(density))
    }

    @Test
    fun header_emptyPrimaryKeepsItsPlace() {
        val root =
            render(
                MatrixCardContent(secondary = TemplateText("Steps")),
                GlanceSurfaceSize(348, 132),
            )

        assertThat(
                root
                    .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_primary)
                    .visibility
            )
            .isEqualTo(View.INVISIBLE)
    }

    @Test
    fun card_withEverySlotEmptyDrawsOnlyItsBackground() {
        val root = render(MatrixCardContent(), GlanceSurfaceSize(348, 176))

        assertThat(
                root
                    .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_slot_header)
                    .visibility
            )
            .isEqualTo(View.GONE)
        assertThat(
                root
                    .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_slot_hero)
                    .visibility
            )
            .isEqualTo(View.GONE)
        assertThat(actionRow(root).visibility).isEqualTo(View.GONE)
    }

    @Test
    fun bulb_drawsTheValueInsideTheRing() {
        val root =
            render(
                MatrixBulbContent(ContainedRing(progress = 0.5f, value = "42")),
                GlanceSurfaceSize(88, 88),
            )

        assertThat(
                root
                    .findViewById<TextView>(R.id.glance_adaptive_appwidget_remoteviews_ring_value)
                    .text
                    .toString()
            )
            .isEqualTo("42")
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun bulb_abbreviatesAFiveDigitValueInsideTheRing() {
        val root =
            render(
                MatrixBulbContent(ContainedRing(progress = 0.55f, value = "11,056", icon = GLYPH)),
                GlanceSurfaceSize(88, 88),
            )

        val value =
            root.findViewById<TextView>(R.id.glance_adaptive_appwidget_remoteviews_ring_value)
        assertThat(value.text.toString()).isEqualTo("11K")
        val span =
            (value.text as Spanned)
                .getSpans(0, value.text.length, TextAppearanceSpan::class.java)
                .single()
        assertThat(span.fontVariationSettings)
            .isEqualTo("'wght' 900, 'wdth' 120, 'ROND' 100, 'opsz' 30")
        // The glyph sits over the end of the value.
        val glyph = root.findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_ring_glyph)
        assertThat(glyph.right).isEqualTo(maxOf(value.right, glyph.width))
    }

    @Config(sdk = [28])
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun bulb_drawsABoldValueBelowApi29() {
        val root =
            render(
                MatrixBulbContent(ContainedRing(progress = 0.55f, value = "11,056", icon = GLYPH)),
                GlanceSurfaceSize(88, 88),
            )

        val value =
            root.findViewById<TextView>(R.id.glance_adaptive_appwidget_remoteviews_ring_value)
        assertThat(value.text.toString()).isEqualTo("11K")
        assertThat(value.text).isNotInstanceOf(Spanned::class.java)
        assertThat(value.typeface.isBold).isTrue()
    }

    @Test
    fun trackTemplateSlots_renderEndToEndWithLockScreenPrivacyRedaction() {
        val track = trackTemplate {
            smallVisual(
                ProgressRing(0.55f, AdaptiveIcon.fromResource(android.R.drawable.ic_menu_compass))
            )
            primary(AdaptiveText("11,056", redactedText = "--"))
            secondary(AdaptiveText("Steps"))
            heroVisual(
                BarChart(
                    bars =
                        listOf(
                            ChartBar(0.65f, "M"),
                            ChartBar(1.0f, "T", isEmphasized = true),
                            ChartBar(0.80f, "W"),
                        ),
                    startLabel = AdaptiveChartLabel(AdaptiveText("7 Day Avg")),
                    endLabel =
                        AdaptiveChartLabel(
                            AdaptiveText("13,843"),
                            AdaptiveIcon.fromResource(android.R.drawable.ic_menu_compass),
                        ),
                )
            )
            supporting {
                add(AdaptiveText("55%"))
                add(AdaptiveText("3,118 to go"))
                add(AdaptiveStatusTag("Z2", outlineColor = 0xFFFFE347.toInt()))
            }
        }
        val dimensions = GlanceSurfaceSize(348, 264)
        val homeSurface = AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(dimensions)
        val homeRoot = render(TrackMatrixSelector.select(track, homeSurface), dimensions)

        assertThat(
                homeRoot
                    .findViewById<TextView>(R.id.glance_adaptive_appwidget_remoteviews_primary)
                    .text
                    .toString()
            )
            .isEqualTo("11,056")
        assertThat(secondary(homeRoot).text.toString()).isEqualTo("Steps")
        assertThat(
                homeRoot
                    .findViewById<TextView>(
                        R.id.glance_adaptive_appwidget_remoteviews_chart_caption_end
                    )
                    .text
                    .toString()
            )
            .isEqualTo("13,843")
        assertThat(
                homeRoot
                    .findViewById<TextView>(R.id.glance_adaptive_appwidget_remoteviews_badge_label)
                    .text
                    .toString()
            )
            .isEqualTo("Z2")

        val lockSurface = AppWidgetSurface.MOBILE_LOCK_SCREEN.withDimensions(dimensions)
        val lockRv =
            RemoteViewsMatrixRenderer.renderRemoteViews(
                context,
                track,
                TrackMatrixSelector.select(track, lockSurface),
                lockSurface,
            )
        val lockRoot = lockRv.apply(context, FrameLayout(context))
        assertThat(
                lockRoot
                    .findViewById<TextView>(R.id.glance_adaptive_appwidget_remoteviews_primary)
                    .text
                    .toString()
            )
            .isEqualTo("--")
    }

    @Test
    fun card_isNotClickable() {
        val root =
            render(MatrixCardContent(primary = TemplateText("11,056")), GlanceSurfaceSize(176, 88))

        val card = root.findViewById<View>(android.R.id.background)
        assertThat(card.hasOnClickListeners()).isFalse()
        assertThat(card.isClickable).isFalse()
    }

    @Test
    fun card_withOpenAppAction_launchesAppWhenLauncherExistsAndThrowsWithoutLauncher() {
        val content =
            MatrixCardContent(
                primary = TemplateText("11,056"),
                action = GlanceAdaptiveAction.OpenAppAction,
            )

        // Without a launcher activity declared, OpenAppAction fails fast.
        val error =
            assertThrows(IllegalStateException::class.java) {
                render(content, GlanceSurfaceSize(264, 132))
            }
        assertThat(error.message).contains("OpenAppAction")
        assertThat(error.message).contains("no launcher intent")

        val launcherComponent = registerLauncherActivity()
        val root = render(content, GlanceSurfaceSize(264, 132))
        val card = root.findViewById<View>(android.R.id.background)
        assertThat(card.hasOnClickListeners()).isTrue()
        card.performClick()
        assertThat(shadowOf(context as Application).nextStartedActivity.component)
            .isEqualTo(launcherComponent)
    }

    @Test
    fun card_withCustomActionAndOptionalTrailingButton_keepsBothClickableIndependently() {
        val cardAction = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://track/steps"))
        val trailingAction = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://track/refresh"))
        val content =
            MatrixCardContent(
                leading = Ring(progress = 0.55f),
                primary = TemplateText("11,056"),
                secondary = TemplateText("Steps"),
                trailing = IconButton(GLYPH, "Refresh", trailingAction),
                action = cardAction,
            )
        val root = render(content, GlanceSurfaceSize(348, 132))

        val trailingButton = iconButton(root)
        trailingButton.performClick()
        assertThat(shadowOf(context as Application).nextStartedActivity.data)
            .isEqualTo(Uri.parse("app://track/refresh"))

        val card = root.findViewById<View>(android.R.id.background)
        card.performClick()
        assertThat(shadowOf(context as Application).nextStartedActivity.data)
            .isEqualTo(Uri.parse("app://track/steps"))
    }

    @Test
    fun card_clickableAndInertCardsUseDistinctLayouts() {
        val surface =
            AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(264, 132))
        val clickableRv =
            RemoteViewsMatrixRenderer.renderRemoteViews(
                context,
                template,
                MatrixCardContent(primary = TemplateText("11,056"), action = RUN),
                surface,
            )
        val inertRv =
            RemoteViewsMatrixRenderer.renderRemoteViews(
                context,
                template,
                MatrixCardContent(primary = TemplateText("11,056")),
                surface,
            )

        assertThat(clickableRv.layoutId).isNotEqualTo(inertRv.layoutId)
    }

    @Test
    fun bulb_containedRing_runsOpenAppAndCustomActionAndIsInertWithoutAction() {
        val inertRoot =
            render(
                MatrixBulbContent(ContainedRing(progress = 0.5f, value = "42")),
                GlanceSurfaceSize(88, 88),
            )
        val inertCircle =
            inertRoot.findViewById<View>(
                R.id.glance_adaptive_appwidget_remoteviews_contained_circle
            )
        assertThat(inertCircle.hasOnClickListeners()).isFalse()
        assertThat(inertCircle.isClickable).isFalse()

        val launcherComponent = registerLauncherActivity()
        val openAppRoot =
            render(
                MatrixBulbContent(
                    ContainedRing(
                        progress = 0.5f,
                        value = "42",
                        action = GlanceAdaptiveAction.OpenAppAction,
                    )
                ),
                GlanceSurfaceSize(88, 88),
            )
        openAppRoot
            .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_contained_circle)
            .performClick()
        assertThat(shadowOf(context as Application).nextStartedActivity.component)
            .isEqualTo(launcherComponent)

        val customRoot =
            render(
                MatrixBulbContent(
                    ContainedRing(
                        progress = 0.5f,
                        value = "42",
                        sensitiveReplacement = "--",
                        action = RUN,
                    )
                ),
                GlanceSurfaceSize(88, 88),
                surface = AppWidgetSurface.MOBILE_LOCK_SCREEN,
            )
        customRoot
            .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_contained_circle)
            .performClick()
        assertThat(shadowOf(context as Application).nextStartedActivity.data)
            .isEqualTo(Uri.parse(RUN_URI))
    }

    @Test
    fun trackTemplate_defaultInertOpenAppAndCustomAction_wireCardAndBulb() = runTest {
        val launcherComponent = registerLauncherActivity()
        val cardSize = GlanceSurfaceSize(264, 132)
        val cardSurface = AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(cardSize)
        val bulbSize = GlanceSurfaceSize(88, 88)
        val bulbSurface = AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(bulbSize)

        val defaultTrack = trackTemplate {
            smallVisual(ProgressRing(0.55f))
            primary(AdaptiveText("11,056"))
            secondary(AdaptiveText("Steps"))
        }
        val defaultCard = render(TrackMatrixSelector.select(defaultTrack, cardSurface), cardSize)
        val defaultCardRoot = defaultCard.findViewById<View>(android.R.id.background)
        assertThat(defaultCardRoot.hasOnClickListeners()).isFalse()
        assertThat(defaultCardRoot.isClickable).isFalse()

        val defaultBulb = render(TrackMatrixSelector.select(defaultTrack, bulbSurface), bulbSize)
        val defaultBulbCircle =
            defaultBulb.findViewById<View>(
                R.id.glance_adaptive_appwidget_remoteviews_contained_circle
            )
        assertThat(defaultBulbCircle.hasOnClickListeners()).isFalse()
        assertThat(defaultBulbCircle.isClickable).isFalse()

        val openAppTrack = trackTemplate {
            smallVisual(ProgressRing(0.55f))
            primary(AdaptiveText("11,056"))
            secondary(AdaptiveText("Steps"))
            action(GlanceAdaptiveAction.OpenAppAction)
        }
        val openAppCard = render(TrackMatrixSelector.select(openAppTrack, cardSurface), cardSize)
        openAppCard.findViewById<View>(android.R.id.background).performClick()
        assertThat(shadowOf(context as Application).nextStartedActivity.component)
            .isEqualTo(launcherComponent)

        val openAppBulb = render(TrackMatrixSelector.select(openAppTrack, bulbSurface), bulbSize)
        openAppBulb
            .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_contained_circle)
            .performClick()
        assertThat(shadowOf(context as Application).nextStartedActivity.component)
            .isEqualTo(launcherComponent)

        val customAction = GlanceAdaptiveAction.CallbackAction<NoOpCallback>()
        val customTrack = trackTemplate {
            smallVisual(ProgressRing(0.55f))
            primary(AdaptiveText("11,056"))
            action(customAction)
        }
        val output =
            RemoteViewsMatrixRenderer.forWidget("track_steps")
                .render(
                    customTrack,
                    TrackMatrixSelector.select(customTrack, cardSurface),
                    cardSurface,
                )
        val customCardView =
            output.toRemoteViews(context, cardSize).apply(context, FrameLayout(context))
        customCardView.findViewById<View>(android.R.id.background).performClick()
        assertThat(
                shadowOf(context as Application)
                    .broadcastIntents
                    .last()
                    .getStringExtra(EXTRA_WIDGET_NAME)
            )
            .isEqualTo("track_steps")
    }

    @Test
    fun actions_equalActionsShareAPendingIntentAndDifferentOnesDoNot() {
        val actions = RemoteViewsActions(context, widgetName = "quick_actions")

        val run = actions.pendingIntentFor(RUN)
        assertThat(run).isNotNull()
        val runCopy = GlanceAdaptiveAction.DeeplinkAction(Uri.parse(RUN_URI))
        val bike = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://bike"))
        assertThat(actions.pendingIntentFor(runCopy)).isEqualTo(run)
        assertThat(actions.pendingIntentFor(bike)).isNotEqualTo(run)
        assertThat(actions.pendingIntentFor(null)).isNull()
    }

    @Test
    fun actions_callbackRunsOnlyWithTheNameOfItsWidget() {
        val callback = GlanceAdaptiveAction.CallbackAction<NoOpCallback>()

        assertThat(
                RemoteViewsActions(context, widgetName = "quick_actions").pendingIntentFor(callback)
            )
            .isNotNull()
        // Without the widget's name, a callback cannot be delivered, so the view ignores taps.
        assertThat(RemoteViewsActions(context, widgetName = null).pendingIntentFor(callback))
            .isNull()
    }

    @Test
    fun icon_isCappedAtTheLeadingSizeAndDescribed() {
        val root =
            render(
                MatrixCardContent(
                    leading = Icon(GLYPH, contentDescription = "Fitbit"),
                    primary = TemplateText("Start a workout"),
                    leadingSize = 24.dp,
                    primaryTextSize = 16.sp,
                ),
                GlanceSurfaceSize(348, 264),
            )

        val icon = root.findViewById<ImageView>(R.id.glance_adaptive_appwidget_remoteviews_icon)
        assertThat(icon.maxWidth).isEqualTo(24f.dpToPx(context.density))
        assertThat(icon.maxHeight).isEqualTo(24f.dpToPx(context.density))
        assertThat(icon.contentDescription.toString()).isEqualTo("Fitbit")
    }

    @Test
    fun icon_whenContainedIsDrawnInACircle() {
        val root =
            render(
                MatrixCardContent(
                    leading = Icon(GLYPH, contentDescription = "Fitbit", contained = true),
                    primary = TemplateText("Start a workout"),
                    leadingSize = 56.dp,
                    primaryTextSize = 18.sp,
                ),
                GlanceSurfaceSize(348, 264),
            )

        val density = context.density
        val container =
            root.findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_icon_container)
        val icon = root.findViewById<ImageView>(R.id.glance_adaptive_appwidget_remoteviews_icon)
        assertThat(icon.maxWidth).isEqualTo(30f.dpToPx(density))
        assertThat(container.paddingLeft + container.paddingRight)
            .isEqualTo(56f.dpToPx(density) - 30f.dpToPx(density))
        assertThat(icon.contentDescription.toString()).isEqualTo("Fitbit")

        // A small icon, as on the lock screen strip, is the glyph alone.
        val strip =
            render(
                MatrixCardContent(
                    leading = Icon(GLYPH),
                    primary = TemplateText("Start a run"),
                    padding = 0.dp,
                    leadingSize = 16.dp,
                ),
                GlanceSurfaceSize(168, 28),
            )
        assertThat(
                strip.findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_icon_container)
            )
            .isNull()
    }

    @Test
    fun compactCard_headerIsAsTallAsItsSlotsRatherThanTheDefaultLeadingComponent() {
        val root =
            render(
                MatrixCardContent(
                    leading = Icon(GLYPH),
                    primary = TemplateText("Start a workout"),
                    hero = week,
                    leadingSize = 24.dp,
                    primaryTextSize = 16.sp,
                ),
                GlanceSurfaceSize(348, 264),
            )

        val header = root.findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_slot_header)
        assertThat(header.height).isLessThan(56f.dpToPx(context.density))
    }

    @Test
    fun compactHeader_runsTheSecondaryTextUnderThePrimaryText() {
        val root =
            render(
                MatrixCardContent(
                    leading = Icon(GLYPH),
                    primary = TemplateText("Start a workout"),
                    secondary = TemplateText("Fitbit"),
                    leadingSize = 40.dp,
                    primaryTextSize = 16.sp,
                ),
                GlanceSurfaceSize(348, 132),
            )

        val primary =
            root.findViewById<TextView>(R.id.glance_adaptive_appwidget_remoteviews_primary)
        val secondary = secondary(root)
        assertThat(secondary.text.toString()).isEqualTo("Fitbit")
        assertThat(secondary.top).isAtLeast(primary.bottom)
        assertThat(secondary.left).isEqualTo(primary.left)
    }

    @Test
    fun compactCard_fitsTheLockScreenStrip() {
        val root =
            render(
                MatrixCardContent(
                    leading = Icon(GLYPH),
                    primary = TemplateText("Start a run"),
                    padding = 0.dp,
                    leadingSize = 16.dp,
                    primaryTextSize = 14.sp,
                ),
                GlanceSurfaceSize(168, 28),
                AppWidgetSurface.MOBILE_LOCK_SCREEN,
            )

        val primary =
            root.findViewById<TextView>(R.id.glance_adaptive_appwidget_remoteviews_primary)
        assertThat(primary.text.toString()).isEqualTo("Start a run")
        assertThat(primary.bottom).isAtMost(28f.dpToPx(context.density))
    }

    @Test
    fun card_withoutHeaderStartsItsHeroAtThePadding() {
        val root =
            render(MatrixCardContent(hero = week, padding = 12.dp), GlanceSurfaceSize(176, 176))

        assertThat(
                root.findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_slot_hero).top
            )
            .isEqualTo(12f.dpToPx(context.density))
    }

    @Test
    fun iconButton_bulbIsACircleAroundTheDesignGlyphAndRunsItsAction() {
        val button = IconButton(GLYPH, "Start a run", RUN)
        val density = context.density

        val large = render(MatrixBulbContent(button), GlanceSurfaceSize(88, 88))
        val largeButton = iconButton(large)
        assertThat(iconButtonGlyph(large).maxWidth).isEqualTo(44f.dpToPx(density))
        // The circle is padded out from the glyph to the 88 dp diameter.
        assertThat(largeButton.paddingLeft + largeButton.paddingRight)
            .isEqualTo(88f.dpToPx(density) - 44f.dpToPx(density))
        assertThat(largeButton.contentDescription.toString()).isEqualTo("Start a run")

        val small = render(MatrixBulbContent(button), GlanceSurfaceSize(56, 56))
        assertThat(iconButtonGlyph(small).maxWidth).isEqualTo(26f.dpToPx(density))

        largeButton.performClick()
        assertThat(shadowOf(context as Application).nextStartedActivity.data)
            .isEqualTo(Uri.parse(RUN_URI))
    }

    @Test
    fun iconButton_trailingTheHeaderIsAPillAsTallAsTheLeadingComponentAndRunsItsAction() {
        val root =
            render(
                MatrixCardContent(
                    leading = Icon(GLYPH),
                    primary = TemplateText("Start a workout"),
                    secondary = TemplateText("Fitbit"),
                    trailing = IconButton(GLYPH, "Other workouts", RUN),
                    leadingSize = 56.dp,
                    primaryTextSize = 18.sp,
                ),
                GlanceSurfaceSize(264, 88),
            )

        val density = context.density
        val trailingSlot =
            root.findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_slot_trailing)
        assertThat(trailingSlot.visibility).isEqualTo(View.VISIBLE)
        val button = iconButton(root)
        assertThat(button.contentDescription.toString()).isEqualTo("Other workouts")
        // The design's 64 x 56 dp pill around a 30 dp glyph.
        assertThat(iconButtonGlyph(root).maxWidth).isEqualTo(30f.dpToPx(density))
        assertThat(button.paddingLeft + button.paddingRight)
            .isEqualTo(64f.dpToPx(density) - 30f.dpToPx(density))
        assertThat(button.paddingTop + button.paddingBottom)
            .isEqualTo(56f.dpToPx(density) - 30f.dpToPx(density))
        // The trailing button sits at the header's end, after the texts.
        assertThat(button.right + trailingSlot.left).isAtMost(root.width)
        assertThat(trailingSlot.left).isAtLeast(secondary(root).right)

        button.performClick()
        assertThat(shadowOf(context as Application).nextStartedActivity.data)
            .isEqualTo(Uri.parse(RUN_URI))
    }

    @Test
    fun header_withoutTrailingComponentHidesTheTrailingSlot() {
        val root =
            render(MatrixCardContent(primary = TemplateText("11,056")), GlanceSurfaceSize(348, 132))

        assertThat(
                root
                    .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_slot_trailing)
                    .visibility
            )
            .isEqualTo(View.GONE)
    }

    @Test
    fun header_withOnlyATrailingComponentIsShown() {
        val root =
            render(
                MatrixCardContent(trailing = IconButton(GLYPH, "Other workouts", RUN), hero = week),
                GlanceSurfaceSize(348, 176),
            )

        assertThat(
                root
                    .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_slot_header)
                    .visibility
            )
            .isEqualTo(View.VISIBLE)
        assertThat(iconButton(root).contentDescription.toString()).isEqualTo("Other workouts")
    }

    @Test
    fun iconButton_withoutActionIsNotClickable() {
        val root = render(MatrixBulbContent(IconButton(GLYPH, "Run")), GlanceSurfaceSize(88, 88))

        assertThat(iconButton(root).isClickable).isFalse()
        assertThat(iconButton(root).hasOnClickListeners()).isFalse()
    }

    @Test
    fun forWidget_callbackTapIsDeliveredForTheWidget() = runTest {
        val size = GlanceSurfaceSize(88, 88)
        val surface = AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(size)
        val content =
            MatrixBulbContent(
                IconButton(GLYPH, "Run", GlanceAdaptiveAction.CallbackAction<NoOpCallback>())
            )
        val output =
            RemoteViewsMatrixRenderer.forWidget("quick_actions").render(template, content, surface)
        val view = output.toRemoteViews(context, size).apply(context, FrameLayout(context))

        view
            .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_icon_button)
            .performClick()

        val broadcast = shadowOf(context as Application).broadcastIntents.last()
        assertThat(broadcast.getStringExtra(EXTRA_WIDGET_NAME)).isEqualTo("quick_actions")
    }

    @Test
    fun iconButton_callbackWithoutAWidgetNameIsNotClickable() {
        val root =
            render(
                MatrixBulbContent(
                    IconButton(GLYPH, "Run", GlanceAdaptiveAction.CallbackAction<NoOpCallback>())
                ),
                GlanceSurfaceSize(88, 88),
            )

        assertThat(iconButton(root).isClickable).isFalse()
        assertThat(iconButton(root).hasOnClickListeners()).isFalse()
    }

    @Test
    fun iconButton_inAnActionSlotIsATouchTargetSizedCircle() {
        val root =
            render(
                MatrixCardContent(
                    primary = TemplateText("11,056"),
                    actions = listOf(TemplateText("1"), IconButton(GLYPH, "More", RUN)),
                ),
                GlanceSurfaceSize(348, 132),
            )

        val button = iconButton(root)
        assertThat(iconButtonGlyph(root).maxWidth).isEqualTo(24f.dpToPx(context.density))
        assertThat(button.paddingLeft + button.paddingRight)
            .isEqualTo(48f.dpToPx(context.density) - 24f.dpToPx(context.density))
        assertThat(button.hasOnClickListeners()).isTrue()
    }

    @Test
    fun iconGrid_drawsItsTilesRowByRowAndKeepsEmptyCells() {
        val root =
            render(
                MatrixCardContent(
                    hero =
                        IconGrid(
                            List(5) { IconTile(GLYPH, "Workout $it", RUN) },
                            columns = 3,
                            rows = 2,
                        )
                ),
                GlanceSurfaceSize(264, 176),
            )

        val grid =
            root.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_icon_grid)
        assertThat(grid.childCount).isEqualTo(2)
        val rows = List(grid.childCount) { grid.getChildAt(it) as ViewGroup }
        assertThat(rows.map { it.childCount }).containsExactly(3, 3)
        assertThat(tile(rows[0], 0).contentDescription.toString()).isEqualTo("Workout 0")
        assertThat(tile(rows[1], 1).contentDescription.toString()).isEqualTo("Workout 4")
        // The sixth cell is empty but keeps its place, so the tiles keep their size.
        assertThat(tile(rows[1], 2).visibility).isEqualTo(View.INVISIBLE)
        assertThat(rows[1].getChildAt(2).width).isEqualTo(rows[1].getChildAt(1).width)
    }

    @Test
    fun iconGrid_rowsShareTheHeroHeightAndTilesShareTheRowWidth() {
        val root =
            render(
                MatrixCardContent(
                    hero = IconGrid(List(6) { IconTile(GLYPH, "Workout $it") }, 3, 2),
                    padding = 12.dp,
                ),
                GlanceSurfaceSize(264, 248),
            )

        val grid =
            root.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_icon_grid)
        val rows = List(grid.childCount) { grid.getChildAt(it) as ViewGroup }
        assertThat(rows[0].height - rows[1].height).isIn(-1..1)
        val tiles = List(3) { tile(rows[0], it) }
        assertThat(tiles.maxOf { it.width } - tiles.minOf { it.width }).isAtMost(1)
        // The rows fill the grid, with the design's gap between them.
        assertThat(rows[1].bottom).isEqualTo(grid.height)
        assertThat(rows[1].top - rows[0].bottom).isEqualTo(6f.dpToPx(context.density))
        assertThat(
                rows[0]
                    .getChildAt(0)
                    .findViewById<ImageView>(
                        R.id.glance_adaptive_appwidget_remoteviews_icon_tile_glyph
                    )
                    .maxWidth
            )
            .isEqualTo(30f.dpToPx(context.density))
    }

    @Test
    fun iconGrid_cellFilledAgainOnAnUpdateShowsItsTile() {
        val surface =
            AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(264, 176))
        fun content(tiles: Int) =
            MatrixCardContent(hero = IconGrid(List(tiles) { IconTile(GLYPH, "Workout $it") }, 3, 2))
        val view =
            RemoteViewsMatrixRenderer.renderRemoteViews(context, template, content(5), surface)
                .apply(context, FrameLayout(context))

        // The host reapplies an update onto the hierarchy it already has, recycling the cells.
        RemoteViewsMatrixRenderer.renderRemoteViews(context, template, content(6), surface)
            .reapply(context, view)

        val grid =
            view.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_icon_grid)
        val lastRow = grid.getChildAt(1) as ViewGroup
        assertThat(tile(lastRow, 2).visibility).isEqualTo(View.VISIBLE)
        assertThat(tile(lastRow, 2).contentDescription.toString()).isEqualTo("Workout 5")
    }

    @Test
    fun iconGrid_tileShowsItsLabelBeneathItsGlyph() {
        val root =
            render(
                MatrixCardContent(
                    hero = IconGrid(listOf(IconTile(GLYPH, "Rachel", RUN)), columns = 1, rows = 1)
                ),
                GlanceSurfaceSize(176, 132),
            )

        val row =
            root.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_icon_grid_row)
        val labelled = tile(row, 0)
        val label =
            labelled.findViewById<TextView>(
                R.id.glance_adaptive_appwidget_remoteviews_icon_tile_label
            )
        val glyph =
            labelled.findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_icon_tile_glyph)
        assertThat(label.visibility).isEqualTo(View.VISIBLE)
        assertThat(label.text.toString()).isEqualTo("Rachel")
        val text =
            labelled.findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_icon_tile_text)
        assertThat(text.top).isAtLeast(glyph.bottom)
        // The glyph sits at the tile's top start, inside its 4 dp padding.
        val density = context.density
        assertThat(glyph.left).isEqualTo(4f.dpToPx(density))
        assertThat(glyph.top).isEqualTo(4f.dpToPx(density))
        assertThat(labelled.contentDescription.toString()).isEqualTo("Rachel")
    }

    @Test
    fun iconGrid_rowsFillATallHeroWithTheirContentAtTheTop() {
        val content =
            MatrixCardContent(
                hero = IconGrid(List(8) { IconTile(GLYPH, "Workout $it") }, 4, 2),
                padding = 12.dp,
            )
        // The host may draw the widget taller than the size it reports, as a phone launcher does in
        // portrait; the rows fill the size it draws at.
        val root =
            render(content, GlanceSurfaceSize(348, 200), drawnAt = GlanceSurfaceSize(348, 400))

        val density = context.density
        val grid =
            root.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_icon_grid)
        val rows = List(grid.childCount) { grid.getChildAt(it) as ViewGroup }
        // A 376 dp hero holds two 185 dp rows 6 dp apart, edge to edge.
        assertThat(grid.height - 376f.dpToPx(density)).isIn(-1..1)
        for (row in rows) {
            assertThat(row.height - 185f.dpToPx(density)).isIn(-1..1)
        }
        assertThat(rows[0].top).isEqualTo(0)
        assertThat(rows[1].bottom).isEqualTo(grid.height)
        // The tiles fill their rows, with their glyphs at the top start.
        val tile = tile(rows[0], 0)
        assertThat(tile.height).isEqualTo(rows[0].height)
        assertThat(
                tile
                    .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_icon_tile_glyph)
                    .top
            )
            .isEqualTo(4f.dpToPx(density))
    }

    @Test
    fun iconGrid_singleRowFillsTheHero() {
        val root =
            render(
                MatrixCardContent(
                    hero = IconGrid(List(4) { IconTile(GLYPH, "Workout $it") }, 4, 1),
                    padding = 12.dp,
                ),
                GlanceSurfaceSize(348, 400),
            )

        val grid =
            root.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_icon_grid)
        assertThat(grid.getChildAt(0).height).isEqualTo(grid.height)
        assertThat(grid.height - 376f.dpToPx(context.density)).isIn(-1..1)
    }

    @Test
    fun iconGrid_tileBudgetsItsTextLinesAtTheDefaultFontScale() {
        val tile = subtitledTileIn(GlanceSurfaceSize(176, 120))

        // A 96 dp row leaves 52 dp beneath the glyph: 3 lines of 16 dp.
        assertThat(tileLabel(tile).maxLines).isEqualTo(2)
        assertThat(tileSubtitle(tile).visibility).isEqualTo(View.VISIBLE)
    }

    @Test
    @Config(fontScale = 2f)
    fun iconGrid_tileDropsTextLinesAtALargeFontScale() {
        val tile = subtitledTileIn(GlanceSurfaceSize(176, 120))

        // At twice the font size, the same 52 dp holds a single line of label.
        assertThat(tileLabel(tile).maxLines).isEqualTo(1)
        assertThat(tileSubtitle(tile).visibility).isEqualTo(View.GONE)
        assertThat(tile.contentDescription.toString()).isEqualTo("Garage Door, Open")
    }

    @Test
    fun iconGrid_tileDrawsItsSubtitleWhereTheRowHasRoom() {
        fun tileIn(heightDp: Int): View {
            val root =
                render(
                    MatrixCardContent(
                        hero =
                            IconGrid(
                                listOf(
                                    IconTile(
                                        GLYPH,
                                        "Garage Door",
                                        RUN,
                                        subtitle = TemplateText("Open"),
                                    )
                                ),
                                columns = 1,
                                rows = 1,
                            ),
                        padding = 12.dp,
                    ),
                    GlanceSurfaceSize(176, heightDp),
                )
            return tile(
                root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_icon_grid_row),
                0,
            )
        }

        // A tall row has room for two lines of label and the subtitle, and never draws more.
        val tall = tileIn(200)
        val tallLabel =
            tall.findViewById<TextView>(R.id.glance_adaptive_appwidget_remoteviews_icon_tile_label)
        val tallSubtitle =
            tall.findViewById<TextView>(
                R.id.glance_adaptive_appwidget_remoteviews_icon_tile_subtitle
            )
        assertThat(tallLabel.maxLines).isEqualTo(2)
        assertThat(tallSubtitle.visibility).isEqualTo(View.VISIBLE)
        assertThat(tallSubtitle.text.toString()).isEqualTo("Open")
        assertThat(tallSubtitle.top).isAtLeast(tallLabel.bottom)
        assertThat(tall.contentDescription.toString()).isEqualTo("Garage Door, Open")

        // A 72 dp row has room for a line of label only, but still announces the subtitle.
        val short = tileIn(96)
        assertThat(
                short
                    .findViewById<TextView>(
                        R.id.glance_adaptive_appwidget_remoteviews_icon_tile_label
                    )
                    .maxLines
            )
            .isEqualTo(1)
        assertThat(
                short
                    .findViewById<View>(
                        R.id.glance_adaptive_appwidget_remoteviews_icon_tile_subtitle
                    )
                    .visibility
            )
            .isEqualTo(View.GONE)
        assertThat(short.contentDescription.toString()).isEqualTo("Garage Door, Open")
    }

    @Test
    fun iconGrid_withoutLabelsDrawsGlyphsAloneButStillDescribesTiles() {
        val root =
            render(
                MatrixCardContent(
                    hero =
                        IconGrid(
                            listOf(IconTile(GLYPH, "Rachel", RUN), IconTile(GLYPH, "Walk")),
                            columns = 2,
                            rows = 1,
                            showLabels = false,
                        )
                ),
                GlanceSurfaceSize(176, 132),
            )

        val row =
            root.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_icon_grid_row)
        for (column in 0 until 2) {
            val bare = tile(row, column)
            assertThat(
                    bare
                        .findViewById<View>(
                            R.id.glance_adaptive_appwidget_remoteviews_icon_tile_label
                        )
                        .visibility
                )
                .isEqualTo(View.GONE)
        }
        assertThat(tile(row, 0).contentDescription.toString()).isEqualTo("Rachel")
        assertThat(tile(row, 1).contentDescription.toString()).isEqualTo("Walk")
    }

    @Test
    fun iconGrid_tileTapRunsItsActionAndInertTilesAreNotClickable() {
        val root =
            render(
                MatrixCardContent(
                    hero =
                        IconGrid(
                            listOf(IconTile(GLYPH, "Run", RUN), IconTile(GLYPH, "Walk")),
                            columns = 2,
                            rows = 1,
                        )
                ),
                GlanceSurfaceSize(176, 132),
            )

        val row =
            root.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_icon_grid_row)
        assertThat(tile(row, 1).isClickable).isFalse()
        tile(row, 0).performClick()
        assertThat(shadowOf(context as Application).nextStartedActivity.data)
            .isEqualTo(Uri.parse(RUN_URI))
    }

    @Test
    fun iconGrid_sensitiveTileIsDescribedByItsReplacementOnTheLockScreen() {
        val root =
            render(
                MatrixCardContent(
                    hero =
                        IconGrid(
                            listOf(
                                IconTile(GLYPH, "Call Alex", RUN, sensitiveReplacement = "Call")
                            ),
                            columns = 2,
                            rows = 1,
                        )
                ),
                GlanceSurfaceSize(176, 132),
                AppWidgetSurface.MOBILE_LOCK_SCREEN,
            )

        val row =
            root.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_icon_grid_row)
        assertThat(tile(row, 0).contentDescription.toString()).isEqualTo("Call")
    }

    @Test
    fun badge_withDefaultOutlineColor_rendersWithSystemThemeOutline() {
        val root =
            render(
                MatrixCardContent(
                    primary = TemplateText("11,056"),
                    actions = listOf(Badge("Z2")),
                ),
                GlanceSurfaceSize(348, 132),
            )

        val badgeLabel =
            root.findViewById<TextView>(R.id.glance_adaptive_appwidget_remoteviews_badge_label)
        assertThat(badgeLabel.text.toString()).isEqualTo("Z2")
        val tertiary = context.getColor(R.color.glance_adaptive_appwidget_remoteviews_tertiary)
        assertThat(badgeOutline(root).colorFilter).isEqualTo(outlineFilter(tertiary))
    }

    @Test
    fun badge_withOutlineColor_rendersWithThatOutline() {
        val yellow = 0xFFFFE347.toInt()
        val root =
            render(
                MatrixCardContent(
                    primary = TemplateText("11,056"),
                    actions = listOf(Badge("Z2", outlineColor = yellow)),
                ),
                GlanceSurfaceSize(348, 132),
            )

        assertThat(badgeOutline(root).colorFilter).isEqualTo(outlineFilter(yellow))
    }

    /** A card with every slot filled. */
    private fun fullCard() =
        MatrixCardContent(
            leading = Ring(progress = 0.55f),
            primary = TemplateText("11,056"),
            secondary = TemplateText("Steps"),
            hero = week,
            actions =
                listOf(
                    TemplateText("1,982 Cal"),
                    TemplateText("3,118 to go"),
                    Badge(label = "Z2", outlineColor = 0xFFFFE347.toInt()),
                ),
        )

    private fun actionRow(root: View): ViewGroup =
        root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_slot_supporting)

    private fun badgeOutline(root: View): ImageView =
        root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_badge_outline)

    /** The filter `ImageView.setColorFilter(color)` sets. */
    private fun outlineFilter(color: Int) = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_ATOP)

    private fun iconButton(root: View): View =
        root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_icon_button)

    private fun iconButtonGlyph(root: View): ImageView =
        root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_icon_button_glyph)

    /** The only tile of a one-tile grid with a subtitle, drawn in a 12 dp padded card. */
    private fun subtitledTileIn(dimensions: GlanceSurfaceSize): View {
        val root =
            render(
                MatrixCardContent(
                    hero =
                        IconGrid(
                            listOf(
                                IconTile(GLYPH, "Garage Door", RUN, subtitle = TemplateText("Open"))
                            ),
                            columns = 1,
                            rows = 1,
                        ),
                    padding = 12.dp,
                ),
                dimensions,
            )
        return tile(
            root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_icon_grid_row),
            0,
        )
    }

    @Test
    fun remoteViewsIconButton_uncontainedClearsBackgroundAndAppliesPrimaryTint() {
        val taps = RemoteViewsActions(context, widgetName = "test")
        val contained =
            IconButton(GLYPH, "Add", RUN, contained = true)
                .buildRemoteViews(taps, diameter = 56.dp, glyphSize = 30.dp, width = 64.dp)
                .apply(context, FrameLayout(context))
        assertThat(contained.background).isNotNull()
        assertThat(
                contained
                    .findViewById<ImageView>(
                        R.id.glance_adaptive_appwidget_remoteviews_icon_button_glyph
                    )
                    .imageTintList
                    ?.defaultColor
            )
            .isEqualTo(
                context.getColor(
                    R.color.glance_adaptive_appwidget_remoteviews_on_secondary_container
                )
            )

        val uncontained =
            IconButton(GLYPH, "Refresh", RUN, contained = false)
                .buildRemoteViews(taps, diameter = 40.dp, glyphSize = 24.dp, width = 40.dp)
                .apply(context, FrameLayout(context))
        assertThat(uncontained.background).isNull()
        assertThat(
                uncontained
                    .findViewById<ImageView>(
                        R.id.glance_adaptive_appwidget_remoteviews_icon_button_glyph
                    )
                    .imageTintList
                    ?.defaultColor
            )
            .isEqualTo(context.getColor(R.color.glance_adaptive_appwidget_remoteviews_primary))

        // Reapplying a contained trailing button onto a card previously showing an uncontained
        // button replaces the dedicated uncontained layout cleanly on API 31+.
        val surface =
            AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(264, 132))
        val cardView =
            RemoteViewsMatrixRenderer.renderRemoteViews(
                    context,
                    template,
                    MatrixCardContent(
                        primary = TemplateText("Today"),
                        trailing = IconButton(GLYPH, "Refresh", RUN, contained = false),
                        compactHeader = true,
                    ),
                    surface,
                )
                .apply(context, FrameLayout(context))
        assertThat(iconButton(cardView).background).isNull()
        assertThat(iconButtonGlyph(cardView).imageTintList?.defaultColor)
            .isEqualTo(context.getColor(R.color.glance_adaptive_appwidget_remoteviews_primary))

        RemoteViewsMatrixRenderer.renderRemoteViews(
                context,
                template,
                MatrixCardContent(
                    primary = TemplateText("Today"),
                    trailing = IconButton(GLYPH, "Add", RUN, contained = true),
                    compactHeader = true,
                ),
                surface,
            )
            .reapply(context, cardView)
        assertThat(iconButton(cardView).background).isNotNull()
        assertThat(iconButtonGlyph(cardView).imageTintList?.defaultColor)
            .isEqualTo(
                context.getColor(
                    R.color.glance_adaptive_appwidget_remoteviews_on_secondary_container
                )
            )
    }

    @Test
    fun remoteViewsIcon_customUncontainedTintAndReapplyBackToDefault() {
        val host = FrameLayout(context)
        val customRv =
            Icon(GLYPH, "Busy")
                .buildRemoteViews(
                    context,
                    size = 20.dp,
                    uncontainedTintRes =
                        R.color.glance_adaptive_appwidget_remoteviews_on_primary_container,
                )
        val image = customRv.apply(context, host) as ImageView
        assertThat(image.imageTintList?.defaultColor)
            .isEqualTo(
                context.getColor(R.color.glance_adaptive_appwidget_remoteviews_on_primary_container)
            )

        // Reapplying with default tint clears the previous custom tint on recycled API 31+ views.
        Icon(GLYPH, "Default").buildRemoteViews(context, size = 20.dp).reapply(context, image)
        assertThat(image.imageTintList?.defaultColor)
            .isEqualTo(context.getColor(R.color.glance_adaptive_appwidget_remoteviews_primary))
    }

    @Test
    @Config(sdk = [30])
    fun remoteViewsIconAndButton_preApi31_fallBackToColorFilter() {
        val icon =
            Icon(GLYPH, "Busy")
                .buildRemoteViews(
                    context,
                    size = 20.dp,
                    uncontainedTintRes =
                        R.color.glance_adaptive_appwidget_remoteviews_on_primary_container,
                )
                .apply(context, FrameLayout(context)) as ImageView
        assertThat(icon.colorFilter)
            .isEqualTo(
                PorterDuffColorFilter(
                    context.getColor(
                        R.color.glance_adaptive_appwidget_remoteviews_on_primary_container
                    ),
                    PorterDuff.Mode.SRC_ATOP,
                )
            )

        // Uncontained buttons use a dedicated XML layout with primary android:tint so below API 31
        // they leave colorFilter unset and follow day/night theme switches without stale ints.
        val button =
            IconButton(GLYPH, "Refresh", RUN, contained = false)
                .buildRemoteViews(
                    RemoteViewsActions(context, widgetName = "test"),
                    diameter = 40.dp,
                    glyphSize = 24.dp,
                )
                .apply(context, FrameLayout(context))
        assertThat(button.background).isNull()
        val uncontainedGlyph =
            button.findViewById<ImageView>(
                R.id.glance_adaptive_appwidget_remoteviews_icon_button_glyph
            )
        assertThat(uncontainedGlyph.colorFilter).isNull()
        assertThat(uncontainedGlyph.imageTintList?.defaultColor)
            .isEqualTo(context.getColor(R.color.glance_adaptive_appwidget_remoteviews_primary))

        // Default contained buttons below API 31 also leave colorFilter unset to preserve XML tint.
        val containedButton =
            IconButton(GLYPH, "Add", RUN, contained = true)
                .buildRemoteViews(
                    RemoteViewsActions(context, widgetName = "test"),
                    diameter = 40.dp,
                    glyphSize = 24.dp,
                )
                .apply(context, FrameLayout(context))
        val containedGlyph =
            containedButton.findViewById<ImageView>(
                R.id.glance_adaptive_appwidget_remoteviews_icon_button_glyph
            )
        assertThat(containedGlyph.colorFilter).isNull()
        assertThat(containedGlyph.imageTintList?.defaultColor)
            .isEqualTo(
                context.getColor(
                    R.color.glance_adaptive_appwidget_remoteviews_on_secondary_container
                )
            )
    }

    @Test
    fun card_uncontainedTrailingAndHeaderHorizontalPadding_renderWithExpectedSizeAndPadding() {
        val density = context.density
        val content =
            MatrixCardContent(
                primary = TemplateText("Today"),
                trailing = IconButton(GLYPH, "Refresh", RUN, contained = false),
                compactHeader = true,
                headerHorizontalPadding = 12.dp,
            )

        // At H1, an uncontained trailing button renders 40 x 24 dp around a 24 dp glyph.
        val h1 = render(content, GlanceSurfaceSize(176, 88))
        val h1Header = h1.findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_header_row)
        assertThat(h1Header.paddingLeft).isEqualTo(12f.dpToPx(density))
        assertThat(h1Header.paddingRight).isEqualTo(12f.dpToPx(density))
        val h1Button = iconButton(h1)
        assertThat(h1Button.background).isNull()
        assertThat(iconButtonGlyph(h1).maxWidth).isEqualTo(24f.dpToPx(density))
        assertThat(h1Button.paddingLeft + h1Button.paddingRight)
            .isEqualTo(40f.dpToPx(density) - 24f.dpToPx(density))
        assertThat(h1Button.paddingTop + h1Button.paddingBottom).isEqualTo(0)

        // At H2+, an uncontained trailing button expands vertically to a 40 x 40 dp touch target.
        val h2 = render(content, GlanceSurfaceSize(176, 132))
        val h2Button = iconButton(h2)
        assertThat(h2Button.background).isNull()
        assertThat(iconButtonGlyph(h2).maxWidth).isEqualTo(24f.dpToPx(density))
        assertThat(h2Button.paddingLeft + h2Button.paddingRight)
            .isEqualTo(40f.dpToPx(density) - 24f.dpToPx(density))
        assertThat(h2Button.paddingTop + h2Button.paddingBottom)
            .isEqualTo(40f.dpToPx(density) - 24f.dpToPx(density))

        // Reapplying an unpadded header resets horizontal padding on recycled API 31+ views.
        val surface =
            AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(176, 132))
        val view =
            RemoteViewsMatrixRenderer.renderRemoteViews(context, template, content, surface)
                .apply(context, FrameLayout(context))
        val unpaddedContent =
            MatrixCardContent(
                primary = TemplateText("Today"),
                trailing = IconButton(GLYPH, "Refresh", RUN, contained = false),
                compactHeader = true,
            )
        RemoteViewsMatrixRenderer.renderRemoteViews(context, template, unpaddedContent, surface)
            .reapply(context, view)
        val reappliedHeader =
            view.findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_header_row)
        assertThat(reappliedHeader.paddingLeft).isEqualTo(0)
        assertThat(reappliedHeader.paddingRight).isEqualTo(0)

        // In narrow W1 horizontal headers, an uncontained trailing button shrinks to 24 x 24 dp
        // around a 16 dp glyph.
        val narrow =
            render(
                MatrixCardContent(
                    primary = TemplateText("Brief"),
                    trailing = IconButton(GLYPH, "Refresh", RUN, contained = false),
                    compactHeader = true,
                    stackHeaderInNarrowWidth = false,
                ),
                GlanceSurfaceSize(88, 88),
            )
        val narrowButton = iconButton(narrow)
        assertThat(narrowButton.background).isNull()
        assertThat(iconButtonGlyph(narrow).maxWidth).isEqualTo(16f.dpToPx(density))
        assertThat(narrowButton.paddingLeft + narrowButton.paddingRight)
            .isEqualTo(24f.dpToPx(density) - 16f.dpToPx(density))
        assertThat(narrowButton.paddingTop + narrowButton.paddingBottom)
            .isEqualTo(24f.dpToPx(density) - 16f.dpToPx(density))
    }

    @Test
    fun lockScreenTrackCard_shrinksRingAndHeaderMinHeightAndResetsOnReapply() {
        val track = trackTemplate {
            smallVisual(ProgressRing(0.78f, AdaptiveIcon.fromResource(GLYPH)))
            primary(AdaptiveText("11,056", redactedText = "--"))
        }
        val lockSurface =
            AppWidgetSurface.MOBILE_LOCK_SCREEN.withDimensions(GlanceSurfaceSize(264, 56))
        val root =
            render(
                TrackMatrixSelector.select(track, lockSurface),
                GlanceSurfaceSize(264, 56),
                surface = AppWidgetSurface.MOBILE_LOCK_SCREEN,
            )

        val density = context.density
        val header = root.findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_header_row)
        val ring = root.findViewById<ImageView>(R.id.glance_adaptive_appwidget_remoteviews_ring)
        assertThat(header.minimumHeight).isEqualTo(40f.dpToPx(density))
        assertThat(ring.maxWidth).isEqualTo(40f.dpToPx(density))
        assertThat(ring.maxHeight).isEqualTo(40f.dpToPx(density))
        assertThat(ring.bottom).isAtMost(header.height)

        // Resizing back to a nominal 88 dp home screen card restores the 56 dp header minHeight.
        val homeSurface =
            AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(264, 88))
        RemoteViewsMatrixRenderer.renderRemoteViews(
                context,
                track,
                TrackMatrixSelector.select(track, homeSurface),
                homeSurface,
            )
            .reapply(context, root)
        val reappliedHeader =
            root.findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_header_row)
        assertThat(reappliedHeader.minimumHeight).isEqualTo(56f.dpToPx(density))
    }

    @Test
    fun trackCard_withAdaptiveIcon_rendersContainedCircle() {
        val track = trackTemplate {
            smallVisual(AdaptiveIcon.fromResource(GLYPH))
            primary(AdaptiveText("4,000"))
        }
        val dimensions = GlanceSurfaceSize(348, 132)
        val surface = AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(dimensions)
        val root = render(TrackMatrixSelector.select(track, surface), dimensions)

        val density = context.density
        val container =
            root.findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_icon_container)
        val icon = root.findViewById<ImageView>(R.id.glance_adaptive_appwidget_remoteviews_icon)
        assertThat(icon.maxWidth).isEqualTo(30f.dpToPx(density))
        assertThat(icon.maxHeight).isEqualTo(30f.dpToPx(density))
        assertThat(container.paddingLeft + container.paddingRight)
            .isEqualTo(56f.dpToPx(density) - 30f.dpToPx(density))
        assertThat(icon.contentDescription).isNull()
        assertThat(
                root
                    .findViewById<TextView>(R.id.glance_adaptive_appwidget_remoteviews_primary)
                    .text
                    .toString()
            )
            .isEqualTo("4,000")
    }

    @Test
    fun header_compactTrailingPillRenders52x48dpTouchTargetWith32dpVisualPill() {
        val root =
            render(
                MatrixCardContent(
                    primary = TemplateText("Morning Brief"),
                    trailing = IconButton(GLYPH, "Refresh", RUN, contained = true),
                    compactHeader = true,
                    compactTrailingPill = true,
                    padding = 12.dp,
                ),
                GlanceSurfaceSize(176, 132),
            )
        val density = context.density
        val button =
            root.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_icon_button)
        assertThat(button.width).isEqualTo(52f.dpToPx(density))
        assertThat(button.height).isEqualTo(48f.dpToPx(density))
        assertThat(button.contentDescription?.toString()).isEqualTo("Refresh")
        assertThat(button.hasOnClickListeners()).isTrue()
        val pillVisual = button.getChildAt(0)
        assertThat(pillVisual.width).isEqualTo(52f.dpToPx(density))
        assertThat(pillVisual.height).isEqualTo(32f.dpToPx(density))
    }

    @Test
    fun cardAndIconGrid_useSystemOuterAndInnerCornerRadii() {
        val expectedOuterRadius =
            context.resources.getDimension(android.R.dimen.system_app_widget_background_radius)
        val expectedInnerRadius =
            context.resources.getDimension(android.R.dimen.system_app_widget_inner_radius)
        val dimensions = GlanceSurfaceSize(264, 176)
        val surface = AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(dimensions)

        val quickActions =
            QuickActionsTemplate(
                leading = Icon(GLYPH),
                primary = TemplateText("Quick actions"),
                actions = listOf(IconTile(GLYPH, "Run", RUN), IconTile(GLYPH, "Walk", RUN)),
            )
        val quickActionsRoot =
            render(QuickActionsMatrixSelector.select(quickActions, surface), dimensions)
        val quickActionsBg =
            quickActionsRoot.findViewById<View>(android.R.id.background).background
                as GradientDrawable
        assertThat(quickActionsBg.cornerRadius).isWithin(0.5f).of(expectedOuterRadius)

        val gridRow =
            quickActionsRoot.findViewById<ViewGroup>(
                R.id.glance_adaptive_appwidget_remoteviews_icon_grid_row
            )
        val tileBg = tile(gridRow, 0).background as GradientDrawable
        assertThat(tileBg.cornerRadius).isWithin(0.5f).of(expectedInnerRadius)

        // Actions-only card and narrow W1 column also use the system outer corner radius.
        val actionsOnly = QuickActionsTemplate(actions = listOf(IconTile(GLYPH, "Run", RUN)))
        val actionsOnlyBg =
            render(QuickActionsMatrixSelector.select(actionsOnly, surface), dimensions)
                .findViewById<View>(android.R.id.background)
                .background as GradientDrawable
        assertThat(actionsOnlyBg.cornerRadius).isWithin(0.5f).of(expectedOuterRadius)

        val narrowDimensions = GlanceSurfaceSize(88, 176)
        val narrowSurface = AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(narrowDimensions)
        val narrowBg =
            render(QuickActionsMatrixSelector.select(quickActions, narrowSurface), narrowDimensions)
                .findViewById<View>(android.R.id.background)
                .background as GradientDrawable
        assertThat(narrowBg.cornerRadius).isWithin(0.5f).of(expectedOuterRadius)

        val track = trackTemplate {
            smallVisual(ProgressRing(0.5f))
            primary(AdaptiveText("11,056"))
        }
        val trackRoot = render(TrackMatrixSelector.select(track, surface), dimensions)
        val trackBg =
            trackRoot.findViewById<View>(android.R.id.background).background as GradientDrawable
        assertThat(trackBg.cornerRadius).isWithin(0.5f).of(expectedOuterRadius)
    }

    @Test
    @Config(sdk = [30])
    fun iconGrid_preApi31_tileFallsBackTo16dpCornerRadius() {
        val root =
            render(
                MatrixCardContent(
                    hero = IconGrid(listOf(IconTile(GLYPH, "Run", RUN)), columns = 1, rows = 1)
                ),
                GlanceSurfaceSize(176, 132),
            )
        val gridRow =
            root.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_icon_grid_row)
        val tileBg = tile(gridRow, 0).background as GradientDrawable
        assertThat(tileBg.cornerRadius).isWithin(0.5f).of(16 * context.density)
    }

    private fun tileLabel(tile: View): TextView =
        tile.findViewById(R.id.glance_adaptive_appwidget_remoteviews_icon_tile_label)

    private fun tileSubtitle(tile: View): TextView =
        tile.findViewById(R.id.glance_adaptive_appwidget_remoteviews_icon_tile_subtitle)

    private fun tile(row: ViewGroup, column: Int): View =
        row.getChildAt(column).findViewById(R.id.glance_adaptive_appwidget_remoteviews_icon_tile)

    private fun spToPx(sizeSp: Float): Float =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            sizeSp,
            context.resources.displayMetrics,
        )

    private fun secondary(root: View): TextView =
        root.findViewById(R.id.glance_adaptive_appwidget_remoteviews_secondary)

    /**
     * Renders [content] for a container of [dimensions] on [surface], and lays it out at [drawnAt],
     * which the host may draw a widget at instead of the size it reports.
     */
    private fun render(
        content: MatrixContent,
        dimensions: GlanceSurfaceSize,
        surface: AppWidgetSurface = AppWidgetSurface.MOBILE_HOME_SCREEN,
        drawnAt: GlanceSurfaceSize = dimensions,
    ): View {
        val surface = surface.withDimensions(dimensions)
        val rv = RemoteViewsMatrixRenderer.renderRemoteViews(context, template, content, surface)

        val host = FrameLayout(context)
        val view = rv.apply(context, host)
        host.addView(view)

        val widthPx = drawnAt.widthDp.toFloat().dpToPx(context.density)
        val heightPx = drawnAt.heightDp.toFloat().dpToPx(context.density)
        view.measure(
            MeasureSpec.makeMeasureSpec(widthPx, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(heightPx, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, widthPx, heightPx)
        return view
    }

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

    private companion object {
        /** A framework drawable standing in for an app-provided glyph. */
        const val GLYPH = android.R.drawable.ic_menu_compass

        const val RUN_URI = "app://run"
        val RUN = GlanceAdaptiveAction.DeeplinkAction(Uri.parse(RUN_URI))

        /** Extra under which a callback broadcast names its widget. */
        const val EXTRA_WIDGET_NAME = "androidx.glance.adaptive.core.extra.WIDGET_NAME"
    }
}

/** A callback that does nothing, for taps that are only checked for delivery. */
class NoOpCallback : GlanceAdaptiveActionCallback {
    override suspend fun onAction(
        context: Context,
        widgetName: String,
        widgetId: String?,
        parameters: Bundle,
    ) {}
}
