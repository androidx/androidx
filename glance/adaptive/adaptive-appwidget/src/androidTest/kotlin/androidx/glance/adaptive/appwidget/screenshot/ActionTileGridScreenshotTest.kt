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

package androidx.glance.adaptive.appwidget.screenshot

import android.content.Context
import android.net.Uri
import android.widget.RemoteViews
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteViewsActions
import androidx.glance.adaptive.appwidget.components.density
import androidx.glance.adaptive.appwidget.components.icongrid.buildActionTileGridRemoteViews
import androidx.glance.adaptive.appwidget.components.setSlot
import androidx.glance.adaptive.appwidget.components.toPx
import androidx.glance.adaptive.appwidget.test.R as TestR
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.slots.IconGrid
import androidx.glance.adaptive.core.slots.IconTile
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Component screenshots of [buildActionTileGridRemoteViews] covering uniform grids, hero first-tile
 * grids across W2–W4, glyph-only H1 hero rows, and dark theme.
 */
@LargeTest
// Goldens are drawn on the API 35 emulator, as the screenshot rule requires.
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(Parameterized::class)
class ActionTileGridScreenshotTest(private val case: Case) {

    @get:Rule val screenshotRule = templateScreenshotRule()

    @Test
    fun matchesGolden() {
        screenshotRule.assertRemoteViewsAgainstGolden(
            dimensions = case.dimensions,
            golden = case.golden,
            nightMode = case.nightMode,
        ) { context ->
            buildGridCard(
                context = context,
                grid = case.grid,
                dimensions = case.dimensions,
                cardPadding = case.cardPadding,
            )
        }
    }

    /**
     * One component screenshot case.
     *
     * @property golden Name of the golden, which also names the test parameter.
     */
    class Case
    internal constructor(
        internal val golden: String,
        internal val grid: IconGrid,
        internal val dimensions: GlanceSurfaceSize,
        internal val cardPadding: Dp = 12.dp,
        internal val nightMode: Boolean = false,
    ) {
        override fun toString(): String = golden
    }

    companion object {
        private val ACTION = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://action-grid"))

        private val SmartHomeTiles =
            listOf(
                IconTile(
                    icon = TestR.drawable.glance_adaptive_appwidget_test_glyph_garage,
                    label = "Garage Door",
                    action = ACTION,
                    subtitle = TemplateText("Open"),
                    isActive = true,
                ),
                IconTile(
                    icon = TestR.drawable.glance_adaptive_appwidget_test_glyph_bolt,
                    label = "Tesla",
                    action = ACTION,
                    subtitle = TemplateText("Charging"),
                    isActive = true,
                ),
                IconTile(
                    icon = TestR.drawable.glance_adaptive_appwidget_test_glyph_house,
                    label = "Arrive Home",
                    action = ACTION,
                    subtitle = TemplateText("Routine"),
                    isActive = false,
                ),
                IconTile(
                    icon = TestR.drawable.glance_adaptive_appwidget_test_glyph_bedtime,
                    label = "Bedroom",
                    action = ACTION,
                    subtitle = TemplateText("Off"),
                    isActive = false,
                ),
                IconTile(
                    icon = TestR.drawable.glance_adaptive_appwidget_test_glyph_lock,
                    label = "Front Lock",
                    action = ACTION,
                    subtitle = TemplateText("Locked"),
                    isActive = false,
                ),
                IconTile(
                    icon = TestR.drawable.glance_adaptive_appwidget_test_glyph_lightbulb,
                    label = "Lights",
                    action = ACTION,
                    subtitle = TemplateText("On · 80%"),
                    isActive = true,
                ),
                IconTile(
                    icon = TestR.drawable.glance_adaptive_appwidget_test_glyph_logout,
                    label = "Leave Home",
                    action = ACTION,
                    isActive = false,
                ),
                IconTile(
                    icon = TestR.drawable.glance_adaptive_appwidget_test_glyph_videocam,
                    label = "Camera",
                    action = ACTION,
                    subtitle = TemplateText("Live"),
                    isActive = true,
                ),
            )

        private fun buildGridCard(
            context: Context,
            grid: IconGrid,
            dimensions: GlanceSurfaceSize,
            cardPadding: Dp,
        ): RemoteViews {
            val taps = RemoteViewsActions(context, widgetName = null)
            val padPx = cardPadding.toPx(context.density)
            val heroHeight = (dimensions.heightDp - 2f * cardPadding.value).dp

            val card =
                RemoteViews(
                    context.packageName,
                    R.layout.glance_adaptive_appwidget_remoteviews_matrix_card,
                )
            card.setViewPadding(android.R.id.background, padPx, padPx, padPx, padPx)
            card.setSlot(R.id.glance_adaptive_appwidget_remoteviews_slot_header, null)
            card.setSlot(
                R.id.glance_adaptive_appwidget_remoteviews_slot_hero,
                grid.buildActionTileGridRemoteViews(taps, heroHeight),
            )
            return card
        }

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> =
            listOf(
                Case(
                    golden = "action_tile_grid_remoteviews_uniform_4x2",
                    grid = IconGrid(SmartHomeTiles, columns = 4, rows = 2, heroFirstTile = false),
                    dimensions = GlanceSurfaceSize(344, 264),
                ),
                Case(
                    golden = "action_tile_grid_remoteviews_hero_4x2",
                    grid =
                        IconGrid(
                            SmartHomeTiles.take(7),
                            columns = 4,
                            rows = 2,
                            heroFirstTile = true,
                        ),
                    dimensions = GlanceSurfaceSize(344, 264),
                ),
                Case(
                    golden = "action_tile_grid_remoteviews_hero_3x2",
                    grid =
                        IconGrid(
                            SmartHomeTiles.take(5),
                            columns = 3,
                            rows = 2,
                            heroFirstTile = true,
                        ),
                    dimensions = GlanceSurfaceSize(264, 264),
                ),
                Case(
                    golden = "action_tile_grid_remoteviews_hero_2x2",
                    grid =
                        IconGrid(
                            SmartHomeTiles.take(3),
                            columns = 2,
                            rows = 2,
                            heroFirstTile = true,
                        ),
                    dimensions = GlanceSurfaceSize(176, 264),
                ),
                Case(
                    golden = "action_tile_grid_remoteviews_hero_h1_glyph_only",
                    grid =
                        IconGrid(
                            SmartHomeTiles.take(3),
                            columns = 4,
                            rows = 1,
                            showLabels = false,
                            heroFirstTile = true,
                        ),
                    dimensions = GlanceSurfaceSize(344, 88),
                ),
                Case(
                    golden = "action_tile_grid_remoteviews_hero_4x2_dark",
                    grid =
                        IconGrid(
                            SmartHomeTiles.take(7),
                            columns = 4,
                            rows = 2,
                            heroFirstTile = true,
                        ),
                    dimensions = GlanceSurfaceSize(344, 264),
                    nightMode = true,
                ),
            )
    }
}
