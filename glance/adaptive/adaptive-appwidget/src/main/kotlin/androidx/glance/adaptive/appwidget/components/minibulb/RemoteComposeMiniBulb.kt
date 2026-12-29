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

package androidx.glance.adaptive.appwidget.components.minibulb

import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.RemoteRole
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clearAndSetSemantics
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.contentDescription
import androidx.compose.remote.creation.compose.modifier.role
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.shapes.RemoteCircleShape
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.components.RemoteComposeActions
import androidx.glance.adaptive.appwidget.components.RemoteComposePalette
import androidx.glance.adaptive.appwidget.components.RemoteVectorGlyph
import androidx.glance.adaptive.appwidget.components.accessibilityDescription
import androidx.glance.adaptive.core.slots.IconTile

/**
 * Draws a circular Quick Actions mini bulb of diameter [containerSize] — the RemoteCompose
 * counterpart of [buildMiniBulbRemoteViews].
 *
 * Active bulbs use `primaryContainer` fill with an `onPrimaryContainer` glyph; inactive bulbs use
 * `surfaceContainerHighest` fill with an `onSurfaceVariant` glyph. The centered glyph scales via
 * [MiniBulbDefaults.glyphSize] (`26 dp` in `56 dp` bulbs, `44 dp` from `72 dp`). [modifier] should
 * not set an explicit size because this box applies `.size(containerSize)` internally; callers
 * wanting outer spacing should wrap [MiniBulbContent] rather than passing `padding`.
 *
 * @param tile The action tile whose icon, state, accessibility text, and action populate the bulb.
 * @param taps Where the bulb's tap goes.
 * @param modifier Placement modifier from the enclosing layout (must not set explicit size).
 * @param containerSize Diameter of the circular bulb.
 */
@RemoteComposable
@Composable
internal fun MiniBulbContent(
    tile: IconTile,
    taps: RemoteComposeActions,
    modifier: RemoteModifier = RemoteModifier,
    containerSize: Dp = MiniBulbDefaults.DesignSize,
) {
    val resolvedContainer = containerSize.coerceAtLeast(1.dp)
    val resolvedGlyph = MiniBulbDefaults.glyphSize(resolvedContainer)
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
    val description = tile.accessibilityDescription()
    val isTappable = taps.isTappable(tile.action)

    RemoteBox(
        modifier =
            modifier
                .size(resolvedContainer.rdp)
                .clip(RemoteCircleShape)
                .background(containerColor)
                .clearAndSetSemantics {
                    contentDescription = description.rs
                    if (isTappable) {
                        role = RemoteRole.Button
                    }
                }
                .run { with(taps) { widgetClickable(tile.action) } },
        contentAlignment = RemoteAlignment.Center,
    ) {
        RemoteVectorGlyph(
            icon = tile.icon,
            size = resolvedGlyph,
            tint = glyphColor,
        )
    }
}
