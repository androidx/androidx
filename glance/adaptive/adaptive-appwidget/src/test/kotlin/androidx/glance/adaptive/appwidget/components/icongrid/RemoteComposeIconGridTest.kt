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
import androidx.compose.remote.core.operations.layout.LayoutComponent
import androidx.compose.remote.core.operations.layout.modifiers.HostActionOperation
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.components.RemoteComposeActions
import androidx.glance.adaptive.appwidget.components.TEST_VECTOR_GLYPH
import androidx.glance.adaptive.appwidget.components.captureAndRender
import androidx.glance.adaptive.appwidget.components.dpToPx
import androidx.glance.adaptive.appwidget.components.layoutChildren
import androidx.glance.adaptive.appwidget.matrix.MatrixCardContent
import androidx.glance.adaptive.appwidget.matrix.remotecompose.RemoteComposeMatrixRenderer
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.slots.IconGrid
import androidx.glance.adaptive.core.slots.IconTile
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Suppress("RestrictedApiAndroidX")
@Config(sdk = [37], qualifiers = "xhdpi")
@RunWith(RobolectricTestRunner::class)
class RemoteComposeIconGridTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun uniformGrid_laysOutEqualTilesWith8DpRowAndColumnGaps() = runTest {
        val tiles =
            List(8) { i ->
                IconTile(
                    icon = TEST_VECTOR_GLYPH,
                    label = "Tile $i",
                    action = ACTION,
                    subtitle = TemplateText("State $i"),
                    isActive = i % 3 == 0,
                )
            }
        val grid = IconGrid(tiles, columns = 4, rows = 2, heroFirstTile = false)

        val rendered =
            captureAndRender(context, widthDp = 328, heightDp = 240) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    grid.Content(taps = RemoteComposeActions(), heroHeight = 240.dp)
                }
            }

        val gridColumn = rendered.firstLayoutChild().layoutChildren().single()
        val children = gridColumn.layoutChildren()
        // Row 0, 8dp spacer, Row 1.
        assertThat(children).hasSize(3)
        val row0 = children[0]
        val spacer = children[1]
        val row1 = children[2]
        assertThat(spacer.height).isWithin(1f).of(8.dpToPx(context))

        val row0Tiles = rowTileRects(row0)
        val row1Tiles = rowTileRects(row1)
        assertThat(row0Tiles).hasSize(4)
        assertThat(row1Tiles).hasSize(4)

        val expectedWidthPx = 76.dpToPx(context)
        val gapPx = 8.dpToPx(context)
        for (i in 0 until 4) {
            assertThat(row0Tiles[i].width).isWithin(1f).of(expectedWidthPx)
            assertThat(row1Tiles[i].width).isWithin(1f).of(expectedWidthPx)
            assertThat(row0Tiles[i].left).isWithin(1f).of(row1Tiles[i].left)
            if (i > 0) {
                assertThat(row0Tiles[i].left - row0Tiles[i - 1].right).isWithin(1f).of(gapPx)
            }
        }
        assertThat(rendered.operationsOfType<HostActionOperation>()).hasSize(8)
    }

    @Test
    fun heroGrid4x2_alignsHeroAndTrailingCellsWithUniformSecondRow() = runTest {
        val tiles =
            List(7) { i ->
                IconTile(
                    icon = TEST_VECTOR_GLYPH,
                    label = "Tile $i",
                    action = ACTION,
                    isActive = i == 0 || i == 1,
                )
            }
        val grid = IconGrid(tiles, columns = 4, rows = 2, heroFirstTile = true)

        val rendered =
            captureAndRender(context, widthDp = 328, heightDp = 240) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    grid.Content(taps = RemoteComposeActions(), heroHeight = 240.dp)
                }
            }

        val gridColumn = rendered.firstLayoutChild().layoutChildren().single()
        val row0 = rowTileRects(gridColumn.layoutChildren()[0])
        val row1 = rowTileRects(gridColumn.layoutChildren()[2])
        assertThat(row0).hasSize(3)
        assertThat(row1).hasSize(4)

        assertThat(row0[0].width).isWithin(1f).of(160.dpToPx(context))
        assertThat(row0[1].width).isWithin(1f).of(76.dpToPx(context))
        assertThat(row0[2].width).isWithin(1f).of(76.dpToPx(context))

        // Vertical column edges align across row 0 and row 1.
        assertThat(row0[0].left).isWithin(1f).of(row1[0].left)
        assertThat(row0[0].right).isWithin(1f).of(row1[1].right)
        assertThat(row0[1].left).isWithin(1f).of(row1[2].left)
        assertThat(row0[1].right).isWithin(1f).of(row1[2].right)
        assertThat(row0[2].left).isWithin(1f).of(row1[3].left)
        assertThat(row0[2].right).isWithin(1f).of(row1[3].right)

        assertThat(rendered.texts())
            .containsExactly("Tile 0", "Tile 1", "Tile 2", "Tile 3", "Tile 4", "Tile 5", "Tile 6")
            .inOrder()
    }

    @Test
    fun heroGrid3x2_alignsHeroRightEdgeWithSecondColumnOfRowBelow() = runTest {
        val tiles =
            List(5) { i -> IconTile(icon = TEST_VECTOR_GLYPH, label = "Tile $i", action = ACTION) }
        val grid = IconGrid(tiles, columns = 3, rows = 2, heroFirstTile = true)

        val rendered =
            captureAndRender(context, widthDp = 240, heightDp = 240) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    grid.Content(taps = RemoteComposeActions(), heroHeight = 240.dp)
                }
            }

        val gridColumn = rendered.firstLayoutChild().layoutChildren().single()
        val row0 = rowTileRects(gridColumn.layoutChildren()[0])
        val row1 = rowTileRects(gridColumn.layoutChildren()[2])
        assertThat(row0).hasSize(2)
        assertThat(row1).hasSize(3)

        assertThat(row0[0].left).isWithin(1f).of(row1[0].left)
        assertThat(row0[0].right).isWithin(1f).of(row1[1].right)
        assertThat(row0[1].left).isWithin(1f).of(row1[2].left)
        assertThat(row0[1].right).isWithin(1f).of(row1[2].right)
        assertThat(row0[1].left - row0[0].right).isWithin(1f).of(8.dpToPx(context))
    }

    @Test
    fun heroGrid2x2_spansFullRowWidthForHeroAboveTwoColumnSecondRow() = runTest {
        val tiles =
            listOf(
                IconTile(
                    icon = TEST_VECTOR_GLYPH,
                    label = "Hero",
                    action = ACTION,
                    isActive = false,
                ),
                IconTile(
                    icon = TEST_VECTOR_GLYPH,
                    label = "Second",
                    action = ACTION,
                    isActive = true,
                ),
                IconTile(
                    icon = TEST_VECTOR_GLYPH,
                    label = "Third",
                    action = ACTION,
                    isActive = false,
                ),
            )
        val grid = IconGrid(tiles, columns = 2, rows = 2, heroFirstTile = true)

        val rendered =
            captureAndRender(context, widthDp = 152, heightDp = 240) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    grid.Content(taps = RemoteComposeActions(), heroHeight = 240.dp)
                }
            }

        val gridColumn = rendered.firstLayoutChild().layoutChildren().single()
        val row0 = rowTileRects(gridColumn.layoutChildren()[0])
        val row1 = rowTileRects(gridColumn.layoutChildren()[2])
        assertThat(row0).hasSize(1)
        assertThat(row1).hasSize(2)

        assertThat(row0[0].left).isWithin(1f).of(row1[0].left)
        assertThat(row0[0].right).isWithin(1f).of(row1[1].right)
    }

    @Test
    fun partialHeroGrid_reservesEmptyTrailingBoundsWithoutClicksOrSemantics() = runTest {
        val tiles =
            List(5) { i -> IconTile(icon = TEST_VECTOR_GLYPH, label = "Tile $i", action = ACTION) }
        val grid = IconGrid(tiles, columns = 4, rows = 2, heroFirstTile = true)

        val rendered =
            captureAndRender(context, widthDp = 328, heightDp = 240) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    grid.Content(taps = RemoteComposeActions(), heroHeight = 240.dp)
                }
            }

        val gridColumn = rendered.firstLayoutChild().layoutChildren().single()
        val row0 = rowTileRects(gridColumn.layoutChildren()[0])
        val row1 = rowTileRects(gridColumn.layoutChildren()[2])
        assertThat(row0[0].right).isWithin(1f).of(row1[1].right)
        assertThat(rendered.texts())
            .containsExactly("Tile 0", "Tile 1", "Tile 2", "Tile 3", "Tile 4")
            .inOrder()
        assertThat(rendered.operationsOfType<HostActionOperation>()).hasSize(5)
        assertThat(rendered.accessibilityNodes()).hasSize(5)
    }

    @Test
    fun glyphOnlyHeroRow_hidesTextAndKeepsAccessibilityAndClicks() = runTest {
        val tiles =
            listOf(
                IconTile(
                    icon = TEST_VECTOR_GLYPH,
                    label = "Garage",
                    action = ACTION,
                    isActive = true,
                ),
                IconTile(
                    icon = TEST_VECTOR_GLYPH,
                    label = "Lights",
                    action = null,
                    isActive = false,
                ),
                IconTile(
                    icon = TEST_VECTOR_GLYPH,
                    label = "Camera",
                    action = ACTION,
                    isActive = false,
                ),
            )
        val grid = IconGrid(tiles, columns = 4, rows = 1, showLabels = false, heroFirstTile = true)

        val rendered =
            captureAndRender(context, widthDp = 328, heightDp = 64) {
                RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                    grid.Content(taps = RemoteComposeActions(), heroHeight = 64.dp)
                }
            }

        assertThat(rendered.texts()).isEmpty()
        assertThat(rendered.operationsOfType<HostActionOperation>()).hasSize(2)
        assertThat(rendered.accessibilityNodes()).hasSize(3)
    }

    @Test
    fun matrixRenderer_drawsIconGridHeroEndToEnd() = runTest {
        val tiles =
            List(7) { i ->
                IconTile(
                    icon = TEST_VECTOR_GLYPH,
                    label = "Device $i",
                    action = ACTION,
                    subtitle = TemplateText("On"),
                    isActive = i == 0,
                )
            }
        val surface =
            AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(352, 264))
        val content =
            RemoteComposeMatrixRenderer.renderRemoteCompose(
                template = DummyTemplate,
                archetype =
                    MatrixCardContent(
                        padding = 12.dp,
                        hero = IconGrid(tiles, columns = 4, rows = 2, heroFirstTile = true),
                    ),
                surface = surface,
            )
        val rendered = captureAndRender(context, widthDp = 352, heightDp = 264, content = content)

        assertThat(rendered.texts())
            .containsExactly(
                "Device 0",
                "On",
                "Device 1",
                "On",
                "Device 2",
                "On",
                "Device 3",
                "On",
                "Device 4",
                "On",
                "Device 5",
                "On",
                "Device 6",
                "On",
            )
            .inOrder()
        assertThat(rendered.operationsOfType<HostActionOperation>()).hasSize(7)
    }

    private data class RectF(val left: Float, val right: Float) {
        val width: Float
            get() = right - left
    }

    private fun rowTileRects(row: LayoutComponent): List<RectF> =
        row.layoutChildren().map { cellBox ->
            val tile = cellBox.layoutChildren().single()
            // Cell coordinates are relative to the row; tile sits inside the cell's padded area.
            val left = cellBox.x + cellBox.paddingLeft + tile.x
            RectF(left = left, right = left + tile.width)
        }

    private object DummyTemplate : GlanceAdaptiveTemplate(templateId = 0)

    companion object {
        private val ACTION = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://action-grid"))
    }
}
