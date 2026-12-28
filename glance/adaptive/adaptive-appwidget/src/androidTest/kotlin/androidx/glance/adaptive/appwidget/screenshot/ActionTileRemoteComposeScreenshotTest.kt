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

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Build
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.fillMaxHeight
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.width
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.components.RemoteComposeActions
import androidx.glance.adaptive.appwidget.components.RemoteComposePalette
import androidx.glance.adaptive.appwidget.components.icongrid.ActionTileContent
import androidx.glance.adaptive.appwidget.components.icongrid.ActionTileDefaults
import androidx.glance.adaptive.appwidget.test.R as TestR
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.slots.IconTile
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Component screenshots of [ActionTileContent] in RemoteCompose mirroring
 * [ActionTileScreenshotTest]: active and inactive states, captions, centered glyph-only tiles,
 * multi-line label wrapping, dark theme, and large font scale.
 */
@LargeTest
// Goldens are drawn on the API 35 emulator, as the screenshot rule requires.
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(Parameterized::class)
class ActionTileRemoteComposeScreenshotTest(private val case: Case) {

    @get:Rule val screenshotRule = templateScreenshotRule()

    @Test
    fun matchesGolden() {
        screenshotRule.assertRemoteComposeAgainstGolden(
            dimensions = case.dimensions,
            golden = case.golden,
            nightMode = case.nightMode,
            fontScale = case.fontScale,
        ) {
            TileRowCard(
                tiles = case.tiles,
                dimensions = case.dimensions,
                cardPadding = case.cardPadding,
                showLabels = case.showLabels,
            )
        }
    }

    /**
     * One RemoteCompose component screenshot case.
     *
     * @property golden Name of the golden, which also names the test parameter.
     */
    class Case
    internal constructor(
        internal val golden: String,
        internal val tiles: List<IconTile?>,
        internal val dimensions: GlanceSurfaceSize,
        internal val cardPadding: Dp = 12.dp,
        internal val showLabels: Boolean = true,
        internal val nightMode: Boolean = false,
        internal val fontScale: Float = 1f,
    ) {
        override fun toString(): String = golden
    }

    companion object {
        private const val DEFAULT_CARD_CORNER_RADIUS_DP = 28f
        private val ACTION = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://action-tile"))

        private val SmartHomeRow =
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
            )

        private val LongLabelsRow =
            listOf(
                IconTile(
                    icon = TestR.drawable.glance_adaptive_appwidget_test_glyph_garage,
                    label = "Main Garage Door Control",
                    action = ACTION,
                    isActive = true,
                ),
                IconTile(
                    icon = TestR.drawable.glance_adaptive_appwidget_test_glyph_lightbulb,
                    label = "Living Room Ceiling Lights",
                    action = ACTION,
                    subtitle = TemplateText("On · 80%"),
                    isActive = true,
                ),
                IconTile(
                    icon = TestR.drawable.glance_adaptive_appwidget_test_glyph_lock,
                    label = "Front Entrance Smart Deadbolt Lock",
                    action = ACTION,
                    isActive = false,
                ),
                IconTile(
                    icon = TestR.drawable.glance_adaptive_appwidget_test_glyph_videocam,
                    label = "Driveway Security Camera",
                    action = ACTION,
                    subtitle = TemplateText("Idle"),
                    isActive = false,
                ),
            )

        @RemoteComposable
        @Composable
        private fun TileRowCard(
            tiles: List<IconTile?>,
            dimensions: GlanceSurfaceSize,
            cardPadding: Dp,
            showLabels: Boolean,
        ) {
            val resources = LocalResources.current
            val rowHeightDp = dimensions.heightDp - 2f * cardPadding.value
            val lines =
                if (showLabels) {
                    ActionTileDefaults.textLines(rowHeightDp, resources.configuration.fontScale)
                } else {
                    0
                }
            val taps = RemoteComposeActions(widgetName = null)
            val cornerRadius = resolveCardCornerRadius()

            // Wrap so widgetBackground's ColorTheme is emitted inside a LayoutComponent.
            RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                RemoteRow(
                    modifier =
                        RemoteModifier.fillMaxSize()
                            .clip(RemoteRoundedCornerShape(cornerRadius.rdp))
                            .background(RemoteComposePalette.widgetBackground)
                            .padding(cardPadding.rdp)
                ) {
                    for (index in tiles.indices) {
                        if (index > 0) {
                            RemoteBox(
                                modifier = RemoteModifier.width(ActionTileDefaults.GridSpacing.rdp)
                            )
                        }
                        ActionTileContent(
                            tile = tiles[index],
                            taps = taps,
                            textLines = lines,
                            modifier = RemoteModifier.weight(1f.rf).fillMaxHeight(),
                        )
                    }
                }
            }
        }

        @SuppressLint("InlinedApi")
        @Composable
        private fun resolveCardCornerRadius(): Dp {
            val resources = LocalResources.current
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val px = resources.getDimension(android.R.dimen.system_app_widget_background_radius)
                if (px > 0f) (px / resources.displayMetrics.density).dp
                else DEFAULT_CARD_CORNER_RADIUS_DP.dp
            } else {
                DEFAULT_CARD_CORNER_RADIUS_DP.dp
            }
        }

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> =
            listOf(
                Case(
                    golden = "action_tile_remotecompose_active_inactive_row",
                    tiles = SmartHomeRow,
                    dimensions = GlanceSurfaceSize(344, 132),
                ),
                Case(
                    golden = "action_tile_remotecompose_glyph_only_row",
                    tiles = SmartHomeRow,
                    dimensions = GlanceSurfaceSize(344, 88),
                    showLabels = false,
                ),
                Case(
                    golden = "action_tile_remotecompose_w1_glyph_only",
                    tiles = listOf(SmartHomeRow[0]),
                    dimensions = GlanceSurfaceSize(88, 88),
                    cardPadding = 8.dp,
                    showLabels = false,
                ),
                Case(
                    golden = "action_tile_remotecompose_long_labels",
                    tiles = LongLabelsRow,
                    dimensions = GlanceSurfaceSize(344, 132),
                ),
                Case(
                    golden = "action_tile_remotecompose_dark",
                    tiles = SmartHomeRow,
                    dimensions = GlanceSurfaceSize(344, 132),
                    nightMode = true,
                ),
                Case(
                    golden = "action_tile_remotecompose_fontscale2",
                    tiles = SmartHomeRow,
                    dimensions = GlanceSurfaceSize(344, 132),
                    fontScale = 2f,
                ),
            )
    }
}
