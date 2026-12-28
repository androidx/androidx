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

package androidx.glance.adaptive.appwidget.components.icongrid

import android.content.Context
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteViewsActions
import androidx.glance.adaptive.appwidget.components.density
import androidx.glance.adaptive.appwidget.components.toPx
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.slots.IconGrid
import androidx.glance.adaptive.core.slots.IconTile
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@Config(sdk = [Config.TARGET_SDK], qualifiers = "xhdpi")
@RunWith(RobolectricTestRunner::class)
class RemoteViewsActionTileGridTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val taps = RemoteViewsActions(context, widgetName = "test_action_tile_grid_widget")

    @Test
    fun uniformGrid_laysOutEqualTilesWith8DpRowAndColumnGaps() {
        val tiles =
            List(8) { i ->
                IconTile(
                    icon = GLYPH,
                    label = "Tile $i",
                    action = ACTION,
                    subtitle = TemplateText("State $i"),
                    isActive = i % 3 == 0,
                )
            }
        val root =
            inflateGrid(
                IconGrid(tiles, columns = 4, rows = 2, heroFirstTile = false),
                widthDp = 328,
                heightDp = 240,
            )

        val rows = gridRows(root)
        assertThat(rows).hasSize(2)
        val row0Tiles = rowTileContainers(rows[0])
        val row1Tiles = rowTileContainers(rows[1])
        assertThat(row0Tiles).hasSize(4)
        assertThat(row1Tiles).hasSize(4)

        val density = context.density
        val gapPx = ActionTileDefaults.GridSpacing.toPx(density)
        // 328 dp - 3 * 8 dp = 304 dp -> 76 dp per tile.
        val expectedTileWidthPx = 76.dp.toPx(density)
        for (i in 0 until 4) {
            assertThat(row0Tiles[i].width).isEqualTo(expectedTileWidthPx)
            assertThat(row1Tiles[i].width).isEqualTo(expectedTileWidthPx)
            assertThat(absoluteLeft(row0Tiles[i], root)).isEqualTo(absoluteLeft(row1Tiles[i], root))
            if (i > 0) {
                assertThat(absoluteLeft(row0Tiles[i], root) - absoluteRight(row0Tiles[i - 1], root))
                    .isEqualTo(gapPx)
            }
        }
        assertThat(rows[1].top - rows[0].bottom).isEqualTo(gapPx)

        // Active vs inactive backgrounds follow each tile's state.
        assertThat(shadowOf(row0Tiles[0].background).createdFromResId)
            .isEqualTo(R.drawable.glance_adaptive_appwidget_remoteviews_tile_background)
        assertThat(shadowOf(row0Tiles[1].background).createdFromResId)
            .isEqualTo(R.drawable.glance_adaptive_appwidget_remoteviews_tile_inactive_background)
    }

    @Test
    fun heroGrid4x2_alignsHeroAndTrailingCellsWithUniformSecondRow() {
        val tiles =
            List(7) { i ->
                IconTile(
                    icon = GLYPH,
                    label = "Tile $i",
                    action = ACTION,
                    isActive = i == 0 || i == 1,
                )
            }
        val root =
            inflateGrid(
                IconGrid(tiles, columns = 4, rows = 2, heroFirstTile = true),
                widthDp = 328,
                heightDp = 240,
            )

        val rows = gridRows(root)
        val row0 = rowTileContainers(rows[0])
        val row1 = rowTileContainers(rows[1])
        assertThat(row0).hasSize(3)
        assertThat(row1).hasSize(4)

        val density = context.density
        // Row 1: 4 x 76 dp + 3 x 8 dp = 328 dp. Row 0: 160 dp hero + 2 x 76 dp + 2 x 8 dp = 328 dp.
        assertThat(row0[0].width).isEqualTo(160.dp.toPx(density))
        assertThat(row0[1].width).isEqualTo(76.dp.toPx(density))
        assertThat(row0[2].width).isEqualTo(76.dp.toPx(density))

        // Vertical column boundaries align across both rows.
        assertThat(absoluteLeft(row0[0], root)).isEqualTo(absoluteLeft(row1[0], root))
        assertThat(absoluteRight(row0[0], root)).isEqualTo(absoluteRight(row1[1], root))
        assertThat(absoluteLeft(row0[1], root)).isEqualTo(absoluteLeft(row1[2], root))
        assertThat(absoluteRight(row0[1], root)).isEqualTo(absoluteRight(row1[2], root))
        assertThat(absoluteLeft(row0[2], root)).isEqualTo(absoluteLeft(row1[3], root))
        assertThat(absoluteRight(row0[2], root)).isEqualTo(absoluteRight(row1[3], root))

        // Tiles map in priority order: 0..2 on row 0, 3..6 on row 1.
        assertThat(rowLabels(rows[0])).containsExactly("Tile 0", "Tile 1", "Tile 2").inOrder()
        assertThat(rowLabels(rows[1]))
            .containsExactly("Tile 3", "Tile 4", "Tile 5", "Tile 6")
            .inOrder()
    }

    @Test
    fun heroGrid3x2_alignsHeroRightEdgeWithSecondColumnOfRowBelow() {
        val tiles = List(5) { i -> IconTile(icon = GLYPH, label = "Tile $i", action = ACTION) }
        val root =
            inflateGrid(
                IconGrid(tiles, columns = 3, rows = 2, heroFirstTile = true),
                widthDp = 240,
                heightDp = 240,
            )

        val rows = gridRows(root)
        val row0 = rowTileContainers(rows[0])
        val row1 = rowTileContainers(rows[1])
        assertThat(row0).hasSize(2)
        assertThat(row1).hasSize(3)

        assertThat(absoluteRight(row0[0], root).toFloat())
            .isWithin(1f)
            .of(absoluteRight(row1[1], root).toFloat())
        assertThat(absoluteLeft(row0[1], root).toFloat())
            .isWithin(1f)
            .of(absoluteLeft(row1[2], root).toFloat())
        assertThat(absoluteRight(row0[1], root).toFloat())
            .isWithin(1f)
            .of(absoluteRight(row1[2], root).toFloat())
    }

    @Test
    fun heroGrid2x2_spansFullRowWidthForHeroAboveTwoColumnSecondRow() {
        val tiles =
            listOf(
                IconTile(icon = GLYPH, label = "Hero", action = ACTION, isActive = false),
                IconTile(icon = GLYPH, label = "Second", action = ACTION, isActive = true),
                IconTile(icon = GLYPH, label = "Third", action = ACTION, isActive = false),
            )
        val root =
            inflateGrid(
                IconGrid(tiles, columns = 2, rows = 2, heroFirstTile = true),
                widthDp = 152,
                heightDp = 240,
            )

        val rows = gridRows(root)
        val row0 = rowTileContainers(rows[0])
        val row1 = rowTileContainers(rows[1])
        assertThat(row0).hasSize(1)
        assertThat(row1).hasSize(2)

        assertThat(absoluteLeft(row0[0], root)).isEqualTo(absoluteLeft(row1[0], root))
        assertThat(absoluteRight(row0[0], root)).isEqualTo(absoluteRight(row1[1], root))
        // Inactive hero uses the inactive background.
        assertThat(shadowOf(row0[0].background).createdFromResId)
            .isEqualTo(R.drawable.glance_adaptive_appwidget_remoteviews_tile_inactive_background)
    }

    @Test
    @Config(sdk = [28], qualifiers = "xhdpi")
    fun heroGrid4x2_preApi31SymmetricPaddingAlignsHeroWithSecondColumn() {
        val tiles = List(7) { i -> IconTile(icon = GLYPH, label = "Tile $i", action = ACTION) }
        val root =
            inflateGrid(
                IconGrid(tiles, columns = 4, rows = 2, heroFirstTile = true),
                widthDp = 328,
                heightDp = 240,
            )

        val rows = gridRows(root)
        val row0 = rowTileContainers(rows[0])
        val row1 = rowTileContainers(rows[1])
        assertThat(row0).hasSize(3)
        assertThat(row1).hasSize(4)

        assertThat(absoluteLeft(row0[0], root)).isEqualTo(absoluteLeft(row1[0], root))
        assertThat(absoluteRight(row0[0], root)).isEqualTo(absoluteRight(row1[1], root))
        assertThat(absoluteLeft(row0[1], root)).isEqualTo(absoluteLeft(row1[2], root))
        assertThat(absoluteRight(row0[2], root)).isEqualTo(absoluteRight(row1[3], root))
    }

    @Test
    fun partialHeroGrid_hidesTrailingEmptyCellsWhilePreservingColumnAlignment() {
        val tiles = List(5) { i -> IconTile(icon = GLYPH, label = "Tile $i", action = ACTION) }
        val root =
            inflateGrid(
                IconGrid(tiles, columns = 4, rows = 2, heroFirstTile = true),
                widthDp = 328,
                heightDp = 240,
            )

        val rows = gridRows(root)
        val row0 = rowTileContainers(rows[0])
        val row1 = rowTileContainers(rows[1])
        assertThat(row0.map { it.visibility })
            .containsExactly(View.VISIBLE, View.VISIBLE, View.VISIBLE)
        assertThat(row1.map { it.visibility })
            .containsExactly(View.VISIBLE, View.VISIBLE, View.INVISIBLE, View.INVISIBLE)
            .inOrder()
        assertThat(absoluteRight(row0[0], root)).isEqualTo(absoluteRight(row1[1], root))
    }

    @Test
    fun glyphOnlyHeroRow_centersGlyphsAndPreservesClickAndAccessibility() {
        val tiles =
            listOf(
                IconTile(icon = GLYPH, label = "Garage", action = ACTION, isActive = true),
                IconTile(icon = GLYPH, label = "Lights", action = null, isActive = false),
                IconTile(icon = GLYPH, label = "Camera", action = ACTION, isActive = false),
            )
        val root =
            inflateGrid(
                IconGrid(tiles, columns = 4, rows = 1, showLabels = false, heroFirstTile = true),
                widthDp = 328,
                heightDp = 64,
            )

        val row0 = rowTileContainers(gridRows(root).single())
        assertThat(row0).hasSize(3)
        for (tile in row0) {
            assertThat(tile.gravity).isEqualTo(Gravity.CENTER)
            assertThat(
                    tile
                        .findViewById<View>(
                            R.id.glance_adaptive_appwidget_remoteviews_action_tile_text
                        )
                        .visibility
                )
                .isEqualTo(View.GONE)
        }
        assertThat(row0[0].hasOnClickListeners()).isTrue()
        assertThat(row0[1].hasOnClickListeners()).isFalse()
        assertThat(row0[2].hasOnClickListeners()).isTrue()
        assertThat(row0[0].contentDescription.toString()).isEqualTo("Garage")
        assertThat(row0[1].contentDescription.toString()).isEqualTo("Lights")
    }

    private fun inflateGrid(
        grid: IconGrid,
        widthDp: Int,
        heightDp: Int,
        heroHeight: Dp? = heightDp.dp,
    ): ViewGroup {
        val host = FrameLayout(context)
        val view = grid.buildActionTileGridRemoteViews(taps, heroHeight).apply(context, host)
        host.addView(view)
        val density = context.density
        host.measure(
            MeasureSpec.makeMeasureSpec(widthDp.dp.toPx(density), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(heightDp.dp.toPx(density), MeasureSpec.EXACTLY),
        )
        host.layout(0, 0, host.measuredWidth, host.measuredHeight)
        return view as ViewGroup
    }

    private fun gridRows(root: ViewGroup): List<LinearLayout> {
        val grid =
            root.findViewById<LinearLayout>(R.id.glance_adaptive_appwidget_remoteviews_icon_grid)
        return List(grid.childCount) { i -> grid.getChildAt(i) as LinearLayout }
    }

    private fun rowTileContainers(row: LinearLayout): List<LinearLayout> =
        List(row.childCount) { i ->
            row.getChildAt(i).findViewById(R.id.glance_adaptive_appwidget_remoteviews_action_tile)
        }

    private fun rowLabels(row: LinearLayout): List<String> =
        rowTileContainers(row).map { tile ->
            tile
                .findViewById<TextView>(
                    R.id.glance_adaptive_appwidget_remoteviews_action_tile_label
                )
                .text
                .toString()
        }

    private fun absoluteLeft(view: View, ancestor: View): Int {
        var left = view.left
        var parent = view.parent
        while (parent is View && parent !== ancestor) {
            left += parent.left
            parent = parent.parent
        }
        return left
    }

    private fun absoluteRight(view: View, ancestor: View): Int =
        absoluteLeft(view, ancestor) + view.width

    companion object {
        private const val GLYPH = android.R.drawable.ic_menu_compass
        private val ACTION = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://action-grid"))
    }
}
