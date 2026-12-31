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

package androidx.glance.adaptive.appwidget.components.graph

import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteArrangement
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.fillMaxHeight
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.height
import androidx.compose.remote.creation.compose.modifier.width
import androidx.compose.remote.creation.compose.shapes.RemoteCircleShape
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.text.RemoteTextAlign
import androidx.compose.remote.creation.compose.text.RemoteTextOverflow
import androidx.compose.runtime.Composable
import androidx.glance.adaptive.appwidget.components.RemoteComposeFonts
import androidx.glance.adaptive.appwidget.components.RemoteComposePalette
import androidx.glance.adaptive.appwidget.components.SlotText
import androidx.glance.adaptive.core.slots.Graph

/** Draws this graph in a narrow column: a row per bar, which runs across after its axis label. */
@RemoteComposable
@Composable
internal fun Graph.Rows(layout: GraphLayout, rows: GraphRows) {
    RemoteColumn(
        modifier = RemoteModifier.fillMaxSize(),
        verticalArrangement = RemoteArrangement.Center,
    ) {
        for (index in values.indices) {
            if (index > 0) {
                RemoteBox(modifier = RemoteModifier.height(GraphDefaults.RowSpacing.rdp))
            }
            RemoteRow(
                modifier = RemoteModifier.fillMaxWidth().height(rows.height.rdp),
                verticalAlignment = RemoteAlignment.CenterVertically,
            ) {
                labelAt(index)
                    ?.takeIf { rows.labelWidth.value > 0f }
                    ?.let { label ->
                        RemoteBox(
                            modifier = RemoteModifier.width(rows.labelWidth.rdp),
                            contentAlignment = RemoteAlignment.Center,
                        ) {
                            SlotText(
                                text = label,
                                fontSize = GraphDefaults.LabelTextSize,
                                fontWeight = RemoteComposeFonts.SemiBold,
                                color = RemoteComposePalette.onSurfaceVariant,
                                modifier = RemoteModifier.fillMaxWidth(),
                                textAlign = RemoteTextAlign.Center,
                                overflow = RemoteTextOverflow.Visible,
                            )
                        }
                        RemoteBox(
                            modifier = RemoteModifier.width(GraphDefaults.RowLabelSpacing.rdp)
                        )
                    }
                RemoteBox(
                    modifier = RemoteModifier.weight(1f.rf).fillMaxHeight(),
                    contentAlignment = RemoteAlignment.CenterStart,
                ) {
                    RemoteBox(
                        modifier =
                            RemoteModifier.fillMaxWidth(rows.barFractions[index].rf)
                                .fillMaxHeight()
                                .clip(RemoteCircleShape)
                                .background(barColor(index)),
                        contentAlignment = RemoteAlignment.Center,
                    ) {
                        layout.barValues.getOrNull(index)?.let {
                            BarValue(it, barValueColor(index))
                        }
                    }
                }
            }
        }
    }
}
