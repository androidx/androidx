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

import android.widget.RemoteViews
import androidx.compose.ui.unit.Dp
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteViewsActions
import androidx.glance.adaptive.appwidget.components.addChild
import androidx.glance.adaptive.appwidget.components.density
import androidx.glance.adaptive.appwidget.components.setVerticalItemSpacing
import androidx.glance.adaptive.appwidget.components.tappableStableId
import androidx.glance.adaptive.core.slots.IconGrid

/**
 * Draws an [IconGrid] using the Quick Actions v2 action tile design ([ActionTileDefaults] and
 * [buildActionTileRemoteViews]), including the optional hero first tile ([IconGrid.heroFirstTile]).
 *
 * Rows share the hero height equally with [ActionTileDefaults.GridSpacing] (`8 dp`) vertical and
 * horizontal gaps. When [IconGrid.heroFirstTile] is `true`, the first row has [IconGrid.columns] -
 * 1 cells and its leading hero cell spans two column slots plus the gap between them so every
 * remaining cell aligns with the columns of the rows beneath it.
 *
 * Kept separate from the v1 [IconGrid.buildRemoteViews] renderer until Quick Actions v2 selector
 * integration switches over.
 *
 * @param taps Where the tiles' taps go, and the context the views are built for.
 * @param heroHeight Estimated height of the hero container, or `null` when unknown (drawing up to
 *   [ActionTileDefaults.MaxTextLines] lines when [IconGrid.showLabels] is `true`).
 * @return The grid's [RemoteViews].
 */
internal fun IconGrid.buildActionTileGridRemoteViews(
    taps: RemoteViewsActions,
    heroHeight: Dp?,
): RemoteViews {
    val context = taps.context
    val density = context.density
    val gridId = R.id.glance_adaptive_appwidget_remoteviews_icon_grid
    val rowId = R.id.glance_adaptive_appwidget_remoteviews_icon_grid_row
    val grid =
        RemoteViews(context.packageName, R.layout.glance_adaptive_appwidget_remoteviews_icon_grid)
    // Emptied first, because the host reapplies an update onto the previous hierarchy.
    grid.removeAllViews(gridId)

    val lines =
        ActionTileDefaults.gridTextLines(
            rows = rows,
            heroHeight = heroHeight,
            showLabels = showLabels,
            fontScale = context.resources.configuration.fontScale,
        )

    for (row in 0 until rows) {
        val rowViews =
            RemoteViews(
                context.packageName,
                R.layout.glance_adaptive_appwidget_remoteviews_icon_grid_row,
            )
        rowViews.setVerticalItemSpacing(
            rowId,
            ActionTileDefaults.GridSpacing,
            isLast = row == rows - 1,
            density = density,
        )
        rowViews.removeAllViews(rowId)
        val cellCount = cellsInRow(row)
        for (column in 0 until cellCount) {
            val tile = tileAt(row, column)
            val isHero = heroFirstTile && row == 0 && column == 0
            rowViews.addChild(
                rowId,
                buildActionTileRemoteViews(
                    taps = taps,
                    tile = tile,
                    textLines = lines,
                    isLast = column == cellCount - 1,
                    isHero = isHero,
                ),
                tappableStableId(column, taps.isTappable(tile?.action)),
            )
        }
        grid.addChild(gridId, rowViews, stableId = row)
    }
    return grid
}
