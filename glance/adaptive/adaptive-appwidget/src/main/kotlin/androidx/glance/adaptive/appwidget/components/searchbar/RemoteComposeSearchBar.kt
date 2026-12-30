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

package androidx.glance.adaptive.appwidget.components.searchbar

import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteArrangement
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteRow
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
import androidx.compose.remote.creation.compose.modifier.width
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.text.RemoteTextAlign
import androidx.compose.runtime.Composable
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteComposeActions
import androidx.glance.adaptive.appwidget.components.RemoteComposeFonts
import androidx.glance.adaptive.appwidget.components.RemoteComposePalette
import androidx.glance.adaptive.appwidget.components.RemoteVectorGlyph
import androidx.glance.adaptive.appwidget.components.SlotText
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction

/**
 * Draws the Quick Actions v2 search bar row — the RemoteCompose counterpart of
 * [buildSearchBarRemoteViews].
 *
 * Renders a `40 dp` `primaryContainer` full pill centered inside a `48 dp` touch target with a `20
 * dp` `onPrimaryContainer` search glyph and a single-line `14 sp` SemiBold [hint]. When [showHint]
 * is `false` (for example, in narrow `W1` cards), the hint text is hidden and the search glyph is
 * centered inside the pill while accessibility services still announce [hint].
 *
 * @param hint Resolved text displayed inside the pill (and announced for accessibility).
 * @param action Action to run when tapped, or `null` for an inert search bar.
 * @param taps Where the search bar's tap goes.
 * @param showHint Whether to show [hint] beside the search glyph, or center the glyph alone.
 * @param modifier Size and placement modifier from the enclosing layout.
 */
@RemoteComposable
@Composable
internal fun SearchBarContent(
    hint: String,
    action: GlanceAdaptiveAction?,
    taps: RemoteComposeActions,
    showHint: Boolean = true,
    modifier: RemoteModifier = RemoteModifier,
) {
    val isTappable = taps.isTappable(action)
    val pillModifier =
        RemoteModifier.fillMaxWidth()
            .height(SearchBarDefaults.VisualHeight.rdp)
            .clip(RemoteRoundedCornerShape(SearchBarDefaults.PillCornerRadius.rdp))
            .background(RemoteComposePalette.primaryContainer)
            .padding(horizontal = SearchBarDefaults.HorizontalPadding.rdp)

    RemoteBox(
        modifier =
            modifier
                .fillMaxWidth()
                .height(SearchBarDefaults.TouchHeight.rdp)
                .clearAndSetSemantics {
                    contentDescription = hint.rs
                    if (isTappable) {
                        role = RemoteRole.Button
                    }
                }
                .run { with(taps) { widgetClickable(action) } },
        contentAlignment = RemoteAlignment.Center,
    ) {
        if (showHint) {
            RemoteRow(
                modifier = pillModifier,
                verticalAlignment = RemoteAlignment.CenterVertically,
                horizontalArrangement = RemoteArrangement.Start,
            ) {
                RemoteVectorGlyph(
                    icon = R.drawable.glance_adaptive_appwidget_ic_search,
                    size = SearchBarDefaults.GlyphSize,
                    tint = RemoteComposePalette.onPrimaryContainer,
                )
                RemoteBox(modifier = RemoteModifier.width(SearchBarDefaults.GlyphToHintGap.rdp))
                SlotText(
                    text = hint,
                    fontSize = SearchBarDefaults.HintTextSize,
                    fontWeight = RemoteComposeFonts.SemiBold,
                    color = RemoteComposePalette.onPrimaryContainer,
                    modifier = RemoteModifier.weight(1f.rf),
                    maxLines = 1,
                    textAlign = RemoteTextAlign.Start,
                )
            }
        } else {
            RemoteBox(
                modifier = pillModifier,
                contentAlignment = RemoteAlignment.Center,
            ) {
                RemoteVectorGlyph(
                    icon = R.drawable.glance_adaptive_appwidget_ic_search,
                    size = SearchBarDefaults.GlyphSize,
                    tint = RemoteComposePalette.onPrimaryContainer,
                )
            }
        }
    }
}
