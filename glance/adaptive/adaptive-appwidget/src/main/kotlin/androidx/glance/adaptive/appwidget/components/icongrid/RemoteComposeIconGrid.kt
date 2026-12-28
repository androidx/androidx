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

import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.fillMaxHeight
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.height
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Dp
import androidx.glance.adaptive.appwidget.components.RemoteComposeActions
import androidx.glance.adaptive.core.slots.IconGrid

/**
 * Draws an [IconGrid] in RemoteCompose using [ActionTileContent] and [ActionTileDefaults],
 * supporting both uniform grids and a hero first tile ([IconGrid.heroFirstTile]).
 *
 * Each cell occupies weighted column slots (`2f` for the hero cell, `1f` for regular cells) with
 * fractional edge insets (`startCol * gap / columns` on the start edge and `(columns - 1 -
 * endCol) * gap / columns` on the end edge). That keeps outer edges flush, every gap equal to
 * [ActionTileDefaults.GridSpacing] (`8 dp`), every regular tile width equal to `(width -
 * (columns - 1) * gap) / columns`, and the hero tile width equal to `2 * W + gap` so its trailing
 * edge aligns with the second column of the rows beneath it across every width and during live
 * resize.
 *
 * @param taps Where the tiles' taps go.
 * @param heroHeight Estimated height of the hero container, or `null` when unknown (drawing up to
 *   [ActionTileDefaults.MaxTextLines] lines when [IconGrid.showLabels] is `true`).
 */
@RemoteComposable
@Composable
internal fun IconGrid.Content(taps: RemoteComposeActions, heroHeight: Dp?) {
    val spacingDp = ActionTileDefaults.GridSpacing.value
    val lines =
        ActionTileDefaults.gridTextLines(
            rows = rows,
            heroHeight = heroHeight,
            showLabels = showLabels,
            fontScale = LocalResources.current.configuration.fontScale,
        )

    RemoteColumn(modifier = RemoteModifier.fillMaxSize()) {
        for (row in 0 until rows) {
            if (row > 0) {
                RemoteBox(modifier = RemoteModifier.height(spacingDp.rdp))
            }
            val isHeroRow = heroFirstTile && row == 0
            val cellCount = cellsInRow(row)
            RemoteRow(modifier = RemoteModifier.weight(1f.rf).fillMaxWidth()) {
                for (column in 0 until cellCount) {
                    val isHeroCell = isHeroRow && column == 0
                    val span = if (isHeroCell) 2 else 1
                    val startCol = if (isHeroRow && column > 0) column + 1 else column
                    val endCol = if (isHeroCell) 1 else startCol
                    val startPadDp = startCol * spacingDp / columns
                    val endPadDp = (columns - 1 - endCol) * spacingDp / columns

                    val cellModifier =
                        RemoteModifier.weight(span.toFloat().rf).fillMaxHeight().let { base ->
                            if (startPadDp > 0f || endPadDp > 0f) {
                                base.padding(start = startPadDp.rdp, end = endPadDp.rdp)
                            } else {
                                base
                            }
                        }

                    RemoteBox(modifier = cellModifier) {
                        ActionTileContent(
                            tile = tileAt(row, column),
                            taps = taps,
                            textLines = lines,
                            modifier = RemoteModifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}
