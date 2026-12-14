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

package androidx.glance.adaptive.appwidget.components.actionrail

import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteCollapsibleColumn
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.fillMaxHeight
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.modifier.width
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.state.RemoteConfiguration
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.runtime.Composable
import androidx.glance.adaptive.appwidget.components.RemoteComposeActions
import androidx.glance.adaptive.appwidget.components.RemoteComposePalette
import androidx.glance.adaptive.appwidget.components.RemoteComposeTierBreakpoints
import androidx.glance.adaptive.appwidget.components.RemoteVectorGlyph
import androidx.glance.adaptive.appwidget.components.buttonSemantics
import androidx.glance.adaptive.appwidget.components.collapseHeightWhenNot
import androidx.glance.adaptive.core.slots.IconButton

/**
 * Draws the trailing vertical action rail on expanded cards (`W3–W4 × H3+`) — the RemoteCompose
 * counterpart of [buildActionRailRemoteViews].
 *
 * Every action occupies a flush `48 × 48 dp` touch target (`0 dp` vertical gap): action 0 renders a
 * centered `38 × 38 dp` (`r = 12 dp`) primary squircle with a `20 dp` `onPrimary` glyph; secondary
 * actions render centered `20 dp` `onSecondaryContainer` glyphs. At `H3` (`< 220 dp`), indices `>=
 * 3` collapse cleanly; at `H4+` up to `5` actions render. Any secondary action that would overflow
 * the remaining height is dropped cleanly by [RemoteCollapsibleColumn] rather than crushing
 * buttons.
 */
@RemoteComposable
@Composable
internal fun TrailingActionRail(actions: List<IconButton>, taps: RemoteComposeActions) {
    if (actions.isEmpty()) return
    val count = actions.size.coerceAtMost(ActionRailDefaults.MAX_ACTIONS_H4)
    val showH4Actions =
        RemoteConfiguration.windowHeight.isGreaterThanOrEqualTo(
            RemoteComposeTierBreakpoints.H4_MIN_HEIGHT_DP.rdp
        )
    val primary = actions[0]

    RemoteColumn(
        modifier = RemoteModifier.width(ActionRailDefaults.Width.rdp).fillMaxHeight(),
        horizontalAlignment = RemoteAlignment.CenterHorizontally,
    ) {
        RemoteBox(
            modifier =
                RemoteModifier.size(ActionRailDefaults.SlotSize.rdp)
                    .buttonSemantics(
                        tappable = taps.isTappable(primary.action),
                        description = primary.contentDescription,
                    )
                    .run { with(taps) { widgetClickable(primary.action) } },
            contentAlignment = RemoteAlignment.Center,
        ) {
            RemoteBox(
                modifier =
                    RemoteModifier.size(ActionRailDefaults.PrimaryVisualSize.rdp)
                        .clip(RemoteRoundedCornerShape(ActionRailDefaults.PrimaryCornerRadius.rdp))
                        .background(RemoteComposePalette.primary),
                contentAlignment = RemoteAlignment.Center,
            ) {
                RemoteVectorGlyph(
                    icon = primary.icon,
                    size = ActionRailDefaults.GlyphSize,
                    tint = RemoteComposePalette.onPrimary,
                )
            }
        }
        if (count > 1) {
            // Host RemoteCollapsibleColumn inside a weighted RemoteBox rather than weighting the
            // collapsible column directly: when zero secondary items fit (e.g. while the rail is
            // collapsed below W3xH3), CollapsibleColumnLayout marks itself OVERRIDE_GONE, which
            // causes a parent ColumnLayout to skip its weight on subsequent grow-back passes.
            RemoteBox(modifier = RemoteModifier.weight(1f.rf).fillMaxWidth()) {
                RemoteCollapsibleColumn(
                    modifier = RemoteModifier.fillMaxSize(),
                    horizontalAlignment = RemoteAlignment.CenterHorizontally,
                ) {
                    for (i in 1 until count) {
                        val button = actions[i]
                        if (i >= ActionRailDefaults.MAX_ACTIONS_H3) {
                            RemoteBox(
                                modifier = RemoteModifier.collapseHeightWhenNot(showH4Actions),
                                contentAlignment = RemoteAlignment.Center,
                            ) {
                                SecondaryRailButton(button, taps)
                            }
                        } else {
                            SecondaryRailButton(button, taps)
                        }
                    }
                }
            }
        }
    }
}

@RemoteComposable
@Composable
private fun SecondaryRailButton(button: IconButton, taps: RemoteComposeActions) {
    RemoteBox(
        modifier =
            RemoteModifier.size(ActionRailDefaults.SlotSize.rdp)
                .buttonSemantics(
                    tappable = taps.isTappable(button.action),
                    description = button.contentDescription,
                )
                .run { with(taps) { widgetClickable(button.action) } },
        contentAlignment = RemoteAlignment.Center,
    ) {
        RemoteVectorGlyph(
            icon = button.icon,
            size = ActionRailDefaults.GlyphSize,
            tint = RemoteComposePalette.onSecondaryContainer,
        )
    }
}
