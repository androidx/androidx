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

import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.RemoteRole
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clearAndSetSemantics
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.contentDescription
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.height
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.role
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.text.RemoteTextAlign
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteComposeActions
import androidx.glance.adaptive.appwidget.components.RemoteComposeFonts
import androidx.glance.adaptive.appwidget.components.RemoteComposePalette
import androidx.glance.adaptive.appwidget.components.RemoteVectorGlyph
import androidx.glance.adaptive.appwidget.components.SlotText
import androidx.glance.adaptive.appwidget.components.accessibilityDescription
import androidx.glance.adaptive.appwidget.components.remoteTextDecoration
import androidx.glance.adaptive.core.slots.IconTile

/** Fallback tile corner radius in DP when `inner_corner_radius` resolves to `0`. */
private const val DEFAULT_TILE_CORNER_RADIUS_DP = 16f

/**
 * Draws one action tile — the RemoteCompose counterpart of [buildActionTileRemoteViews].
 *
 * Active tiles use `primaryContainer` with `onPrimaryContainer` glyph, label, and caption; inactive
 * tiles use `surfaceContainerHighest` with `onSurfaceVariant` glyph and caption and `onSurface`
 * label. When [textLines] is `0`, the `24 dp` glyph is centered inside
 * [ActionTileDefaults.IconOnlyPadding] and the label and caption remain announced via semantics.
 * When [tile] is `null`, an empty spacer preserves the sibling cell's bounds without click or
 * accessibility semantics.
 *
 * @param tile The tile to draw, or `null` for an empty trailing cell.
 * @param taps Where the tile's tap goes.
 * @param textLines Total text lines the row height leaves for label and caption, or `0` for a
 *   centered glyph-only tile.
 * @param modifier Size and placement modifier from the enclosing row.
 */
@RemoteComposable
@Composable
internal fun ActionTileContent(
    tile: IconTile?,
    taps: RemoteComposeActions,
    textLines: Int,
    modifier: RemoteModifier = RemoteModifier,
) {
    if (tile == null) {
        RemoteBox(modifier = modifier)
        return
    }

    val containerColor =
        if (tile.isActive) {
            RemoteComposePalette.primaryContainer
        } else {
            RemoteComposePalette.surfaceContainerHighest
        }
    val glyphColor =
        if (tile.isActive) {
            RemoteComposePalette.onPrimaryContainer
        } else {
            RemoteComposePalette.onSurfaceVariant
        }
    val labelColor =
        if (tile.isActive) {
            RemoteComposePalette.onPrimaryContainer
        } else {
            RemoteComposePalette.onSurface
        }
    val captionColor =
        if (tile.isActive) {
            RemoteComposePalette.onPrimaryContainer
        } else {
            RemoteComposePalette.onSurfaceVariant
        }

    val caption = tile.subtitle
    val captionShown = ActionTileDefaults.showsCaption(textLines, hasCaption = caption != null)
    val labelLines = ActionTileDefaults.labelMaxLines(textLines, hasCaption = caption != null)
    val showText = labelLines > 0
    val description = tile.accessibilityDescription()
    val isTappable = taps.isTappable(tile.action)

    val tileModifier =
        modifier
            .clip(RemoteRoundedCornerShape(resolveTileCornerRadiusDp().rdp))
            .background(containerColor)
            .clearAndSetSemantics {
                contentDescription = description.rs
                if (isTappable) {
                    role = RemoteRole.Button
                }
            }
            .run { with(taps) { widgetClickable(tile.action) } }

    if (!showText) {
        RemoteBox(
            modifier = tileModifier.padding(ActionTileDefaults.IconOnlyPadding.rdp),
            contentAlignment = RemoteAlignment.Center,
        ) {
            RemoteVectorGlyph(
                icon = tile.icon,
                size = ActionTileDefaults.GlyphSize,
                tint = glyphColor,
            )
        }
        return
    }

    RemoteColumn(
        modifier = tileModifier.padding(ActionTileDefaults.Padding.rdp),
        horizontalAlignment = RemoteAlignment.Start,
    ) {
        RemoteVectorGlyph(
            icon = tile.icon,
            size = ActionTileDefaults.GlyphSize,
            tint = glyphColor,
        )
        RemoteBox(modifier = RemoteModifier.height(ActionTileDefaults.GlyphToTextGap.rdp))
        SlotText(
            text = tile.label,
            fontSize = ActionTileDefaults.TextSize,
            fontWeight = RemoteComposeFonts.Medium,
            color = labelColor,
            modifier = RemoteModifier.fillMaxWidth(),
            maxLines = labelLines,
            textAlign = RemoteTextAlign.Start,
        )
        if (captionShown && caption != null) {
            RemoteBox(modifier = RemoteModifier.height(ActionTileDefaults.LabelToCaptionGap.rdp))
            SlotText(
                text = caption.value,
                fontSize = ActionTileDefaults.TextSize,
                fontWeight = RemoteComposeFonts.Medium,
                color = captionColor,
                modifier = RemoteModifier.fillMaxWidth(),
                maxLines = 1,
                textAlign = RemoteTextAlign.Start,
                textDecoration = caption.remoteTextDecoration(),
            )
        }
    }
}

/**
 * Resolves the tile corner radius from
 * `R.dimen.glance_adaptive_appwidget_remoteviews_inner_corner_radius`
 * (`@android:dimen/system_app_widget_inner_radius` on API 31+, `16.dp` fallback below API 31).
 */
@Composable
private fun resolveTileCornerRadiusDp(): Float {
    val resources = LocalResources.current
    val px =
        resources.getDimension(R.dimen.glance_adaptive_appwidget_remoteviews_inner_corner_radius)
    return if (px > 0f) px / resources.displayMetrics.density else DEFAULT_TILE_CORNER_RADIUS_DP
}
