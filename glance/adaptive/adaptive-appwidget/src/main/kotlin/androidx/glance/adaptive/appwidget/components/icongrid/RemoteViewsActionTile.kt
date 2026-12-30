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

import android.view.Gravity
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.unit.Dp
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteViewsActions
import androidx.glance.adaptive.appwidget.components.accessibilityDescription
import androidx.glance.adaptive.appwidget.components.density
import androidx.glance.adaptive.appwidget.components.setHorizontalItemSpacing
import androidx.glance.adaptive.appwidget.components.setMaxSize
import androidx.glance.adaptive.appwidget.components.setOptionalText
import androidx.glance.adaptive.appwidget.components.styledText
import androidx.glance.adaptive.appwidget.components.toPx
import androidx.glance.adaptive.appwidget.components.visibility
import androidx.glance.adaptive.core.slots.IconTile

/**
 * Builds one action tile cell in a horizontal row, drawing [tile] in its active or inactive colors
 * with up to [textLines] lines of label and optional caption beneath a `24 dp` glyph, or centering
 * the glyph alone when [textLines] is `0`.
 *
 * When [tile] is `null`, the cell keeps its place with its tile hidden (`View.INVISIBLE`) so
 * sibling tiles keep the width of a full row. Taps are attached only when [tile] carries an action
 * that [taps] can run; callers adding cells to a row should keep tappable and inert cells under
 * distinct stable IDs (see [androidx.glance.adaptive.appwidget.components.tappableStableId]).
 *
 * @param taps Where the tile's tap goes, and the context its views are built for.
 * @param tile The tile to draw, or `null` for an empty trailing cell.
 * @param textLines Total text lines the row height leaves for label and caption, or `0` for a
 *   centered glyph-only tile.
 * @param isLast Whether this cell is the last in its row (suppressing trailing spacing).
 * @param spacing Horizontal gap after every cell except the last.
 * @param isHero Whether this cell spans two columns plus the gap between them (the hero first tile
 *   of an [androidx.glance.adaptive.core.slots.IconGrid]).
 * @return The cell's [RemoteViews].
 */
internal fun buildActionTileRemoteViews(
    taps: RemoteViewsActions,
    tile: IconTile?,
    textLines: Int,
    isLast: Boolean,
    spacing: Dp = ActionTileDefaults.GridSpacing,
    isHero: Boolean = false,
): RemoteViews {
    val context = taps.context
    val density = context.density
    val active = tile != null && tile.isActive
    val layout =
        when {
            isHero && active ->
                R.layout.glance_adaptive_appwidget_remoteviews_action_tile_hero_active
            isHero -> R.layout.glance_adaptive_appwidget_remoteviews_action_tile_hero_inactive
            active -> R.layout.glance_adaptive_appwidget_remoteviews_action_tile_active
            else -> R.layout.glance_adaptive_appwidget_remoteviews_action_tile_inactive
        }
    val cell = RemoteViews(context.packageName, layout)
    cell.setHorizontalItemSpacing(
        R.id.glance_adaptive_appwidget_remoteviews_action_tile_cell,
        spacing,
        isLast = isLast,
        density = density,
        isHero = isHero,
    )
    val tileId = R.id.glance_adaptive_appwidget_remoteviews_action_tile
    if (tile == null) {
        cell.setViewVisibility(tileId, View.INVISIBLE)
        return cell
    }

    cell.setViewVisibility(tileId, View.VISIBLE)
    val glyphId = R.id.glance_adaptive_appwidget_remoteviews_action_tile_glyph
    cell.setImageViewResource(glyphId, tile.icon)
    cell.setMaxSize(glyphId, ActionTileDefaults.GlyphSize.toPx(density))

    val caption = tile.subtitle
    val captionShown = ActionTileDefaults.showsCaption(textLines, hasCaption = caption != null)
    val labelLines = ActionTileDefaults.labelMaxLines(textLines, hasCaption = caption != null)
    val showText = labelLines > 0

    val tilePaddingPx =
        (if (showText) ActionTileDefaults.Padding else ActionTileDefaults.IconOnlyPadding).toPx(
            density
        )
    cell.setViewPadding(tileId, tilePaddingPx, tilePaddingPx, tilePaddingPx, tilePaddingPx)
    cell.setInt(
        tileId,
        "setGravity",
        if (showText) Gravity.TOP or Gravity.START else Gravity.CENTER,
    )

    val labelId = R.id.glance_adaptive_appwidget_remoteviews_action_tile_label
    cell.setViewVisibility(
        R.id.glance_adaptive_appwidget_remoteviews_action_tile_text,
        visibility(showText),
    )
    cell.setOptionalText(
        labelId,
        tile.label.takeIf { showText },
        ActionTileDefaults.TextSize.value,
    )
    if (showText) {
        cell.setInt(labelId, "setMaxLines", labelLines)
    }
    cell.setOptionalText(
        R.id.glance_adaptive_appwidget_remoteviews_action_tile_caption,
        caption?.takeIf { captionShown }?.styledText(),
        ActionTileDefaults.TextSize.value,
    )
    cell.setContentDescription(tileId, tile.accessibilityDescription())
    taps.pendingIntentFor(tile.action)?.let { cell.setOnClickPendingIntent(tileId, it) }
    return cell
}
