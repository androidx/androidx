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

package androidx.compose.remote.integration.demos.style.standardvsremote

import androidx.compose.remote.creation.compose.action.RemoteAction
import androidx.compose.remote.creation.compose.action.valueChangeAction
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteArrangement
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.layout.RemoteText
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.RemoteScrollState
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.border
import androidx.compose.remote.creation.compose.modifier.clickable
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.height
import androidx.compose.remote.creation.compose.modifier.offset
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.modifier.verticalScroll
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.state.MutableRemoteBoolean
import androidx.compose.remote.creation.compose.state.MutableRemoteInt
import androidx.compose.remote.creation.compose.state.RemoteDp
import androidx.compose.remote.creation.compose.state.rb
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.ri
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.remote.creation.compose.text.RemoteFontWeight
import androidx.compose.remote.creation.compose.text.RemoteTextDecoration
import androidx.compose.remote.creation.compose.text.RemoteTextStyle
import androidx.compose.remote.tooling.preview.RemoteComponentPreview
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color

@Suppress("RestrictedApiAndroidX")
@RemoteComponentPreview
@Composable
@RemoteComposable
internal fun RemoteComposeColumnContent() {
    val scrollState = remember { RemoteScrollState() }
    val buttonClicks = remember { MutableRemoteInt(0) }
    val switchChecked = remember { MutableRemoteBoolean(false) }
    val selectedPill = remember { MutableRemoteInt(0) }
    val cardHighlighted = remember { MutableRemoteBoolean(false) }

    RemoteColumn(
        modifier =
            RemoteModifier.fillMaxSize()
                .background(Color.White.rc)
                .verticalScroll(scrollState)
                .padding(8.rdp),
        verticalArrangement = RemoteArrangement.spacedBy(12.rdp),
    ) {
        // 1. Box with background
        RemoteDemoSection(label = "1. Box with background", contentHeight = 60.rdp) {
            RemoteBox(
                modifier =
                    RemoteModifier.size(width = 120.rdp, height = 48.rdp)
                        .background(Color(0xFF1E88E5).rc)
            )
        }

        // 2. Box with padding & border
        RemoteDemoSection(label = "2. Box with padding & border", contentHeight = 72.rdp) {
            val shape = RemoteRoundedCornerShape(8.rdp)
            RemoteBox(
                modifier =
                    RemoteModifier.background(Color(0xFFEEEEEE).rc)
                        .padding(8.rdp)
                        .clip(shape)
                        .background(Color(0xFFE3F2FD).rc)
                        .border(width = 2.rdp, color = Color(0xFF1565C0).rc, shape = shape)
                        .padding(horizontal = 12.rdp, vertical = 8.rdp),
                contentAlignment = RemoteAlignment.Center,
            ) {
                RemoteText(
                    text = "Padded".rs,
                    fontSize = 13.rsp,
                    color = Color(0xFF0D47A1).rc,
                )
            }
        }

        // 3. Text (default & emphasized)
        RemoteDemoSection(label = "3. Text (default & emphasized)", contentHeight = 52.rdp) {
            RemoteColumn(verticalArrangement = RemoteArrangement.spacedBy(4.rdp)) {
                RemoteText(
                    text = "Default text".rs,
                    fontSize = 14.rsp,
                    color = Color(0xFF212121).rc,
                )
                RemoteText(
                    text = "Emphasized text".rs,
                    fontSize = 16.rsp,
                    fontWeight = RemoteFontWeight.Bold,
                    color = Color(0xFF6A1B9A).rc,
                    style = RemoteTextStyle(textDecoration = RemoteTextDecoration.Underline),
                )
            }
        }

        // 4. Row + nested Columns with Text
        RemoteDemoSection(label = "4. Row & nested Columns", contentHeight = 68.rdp) {
            RemoteRow(
                modifier =
                    RemoteModifier.fillMaxWidth().background(Color(0xFFF3E5F5).rc).padding(6.rdp),
                horizontalArrangement = RemoteArrangement.spacedBy(6.rdp),
                verticalAlignment = RemoteAlignment.CenterVertically,
            ) {
                RemoteText(
                    text = "Row".rs,
                    fontSize = 12.rsp,
                    color = Color(0xFF4A148C).rc,
                )
                RemoteColumn(
                    modifier =
                        RemoteModifier.weight(1f.rf)
                            .background(Color(0xFFE1BEE7).rc)
                            .padding(4.rdp),
                    verticalArrangement = RemoteArrangement.spacedBy(2.rdp),
                ) {
                    RemoteText(
                        text = "Col 1A".rs,
                        fontSize = 11.rsp,
                        color = Color(0xFF4A148C).rc,
                    )
                    RemoteText(
                        text = "Col 1B".rs,
                        fontSize = 11.rsp,
                        color = Color(0xFF4A148C).rc,
                    )
                }
                RemoteColumn(
                    modifier =
                        RemoteModifier.weight(1f.rf)
                            .background(Color(0xFFD1C4E9).rc)
                            .padding(4.rdp),
                    verticalArrangement = RemoteArrangement.spacedBy(2.rdp),
                ) {
                    RemoteText(
                        text = "Col 2A".rs,
                        fontSize = 11.rsp,
                        color = Color(0xFF311B92).rc,
                    )
                    RemoteText(
                        text = "Col 2B".rs,
                        fontSize = 11.rsp,
                        color = Color(0xFF311B92).rc,
                    )
                }
            }
        }

        // 5. Button (enabled & disabled)
        RemoteDemoSection(label = "5. Button (enabled & disabled)", contentHeight = 84.rdp) {
            val buttonShape = RemoteRoundedCornerShape(18.rdp)
            RemoteColumn(verticalArrangement = RemoteArrangement.spacedBy(8.rdp)) {
                RemoteRow(
                    modifier =
                        RemoteModifier.clip(buttonShape)
                            .background(Color(0xFF1976D2).rc)
                            .clickable(valueChangeAction(buttonClicks, buttonClicks + 1.ri))
                            .padding(horizontal = 14.rdp, vertical = 8.rdp),
                    verticalAlignment = RemoteAlignment.CenterVertically,
                ) {
                    RemoteText(
                        text = "Clicked: ".rs + buttonClicks.toRemoteString(),
                        fontSize = 13.rsp,
                        fontWeight = RemoteFontWeight.Medium,
                        color = Color.White.rc,
                    )
                }
                RemoteRow(
                    modifier =
                        RemoteModifier.clip(buttonShape)
                            .background(Color(0xFFE0E0E0).rc)
                            .clickable(onClick = RemoteAction.None, enabled = false.rb)
                            .padding(horizontal = 14.rdp, vertical = 8.rdp),
                    verticalAlignment = RemoteAlignment.CenterVertically,
                ) {
                    RemoteText(
                        text = "Disabled".rs,
                        fontSize = 13.rsp,
                        fontWeight = RemoteFontWeight.Medium,
                        color = Color(0xFF9E9E9E).rc,
                    )
                }
            }
        }

        // 6. Switch toggle
        RemoteDemoSection(label = "6. Switch toggle", contentHeight = 44.rdp) {
            RemoteRow(
                horizontalArrangement = RemoteArrangement.spacedBy(8.rdp),
                verticalAlignment = RemoteAlignment.CenterVertically,
            ) {
                RemoteBox(
                    modifier =
                        RemoteModifier.size(width = 52.rdp, height = 28.rdp)
                            .clip(RemoteRoundedCornerShape(14.rdp))
                            .background(
                                switchChecked.select(
                                    Color(0xFF2E7D32).rc,
                                    Color(0xFFBDBDBD).rc,
                                )
                            )
                            .clickable(valueChangeAction(switchChecked, !switchChecked))
                            .padding(4.rdp),
                    contentAlignment = RemoteAlignment.CenterStart,
                ) {
                    RemoteBox(
                        modifier =
                            RemoteModifier.offset(
                                    x = switchChecked.select(24.rdp, 0.rdp),
                                    y = 0.rdp,
                                )
                                .size(20.rdp)
                                .clip(RemoteRoundedCornerShape(10.rdp))
                                .background(Color.White.rc)
                    )
                }
                RemoteText(
                    text = switchChecked.select("On".rs, "Off".rs),
                    fontSize = 13.rsp,
                    color = Color(0xFF212121).rc,
                )
            }
        }

        // 7. Selectable pills
        RemoteDemoSection(label = "7. Selectable pills", contentHeight = 44.rdp) {
            val labels = listOf("A", "B", "C")
            val pillShape = RemoteRoundedCornerShape(16.rdp)
            RemoteRow(
                horizontalArrangement = RemoteArrangement.spacedBy(6.rdp),
                verticalAlignment = RemoteAlignment.CenterVertically,
            ) {
                labels.forEachIndexed { index, label ->
                    val isSelected = selectedPill.isEqualTo(index.ri)
                    RemoteBox(
                        modifier =
                            RemoteModifier.clip(pillShape)
                                .background(
                                    isSelected.select(
                                        Color(0xFF00695C).rc,
                                        Color(0xFFE0F2F1).rc,
                                    )
                                )
                                .clickable(valueChangeAction(selectedPill, index.ri))
                                .padding(horizontal = 12.rdp, vertical = 6.rdp),
                        contentAlignment = RemoteAlignment.Center,
                    ) {
                        RemoteText(
                            text = label.rs,
                            fontSize = 13.rsp,
                            fontWeight = RemoteFontWeight(isSelected.select(700f.rf, 400f.rf)),
                            color =
                                isSelected.select(
                                    Color.White.rc,
                                    Color(0xFF004D40).rc,
                                ),
                        )
                    }
                }
            }
        }

        // 8. Titled Card
        RemoteDemoSection(label = "8. Titled Card", contentHeight = 84.rdp) {
            val cardShape = RemoteRoundedCornerShape(12.rdp)
            RemoteColumn(
                modifier =
                    RemoteModifier.fillMaxWidth()
                        .clip(cardShape)
                        .background(
                            cardHighlighted.select(
                                Color(0xFFFFF3E0).rc,
                                Color(0xFFFAFAFA).rc,
                            )
                        )
                        .border(
                            width = 2.rdp,
                            color =
                                cardHighlighted.select(
                                    Color(0xFFE65100).rc,
                                    Color(0xFFBDBDBD).rc,
                                ),
                            shape = cardShape,
                        )
                        .clickable(valueChangeAction(cardHighlighted, !cardHighlighted))
                        .padding(10.rdp),
                verticalArrangement = RemoteArrangement.spacedBy(4.rdp),
            ) {
                RemoteText(
                    text =
                        cardHighlighted.select(
                            "Card Title (Active)".rs,
                            "Card Title".rs,
                        ),
                    fontSize = 13.rsp,
                    fontWeight = RemoteFontWeight.SemiBold,
                    color =
                        cardHighlighted.select(
                            Color(0xFFE65100).rc,
                            Color(0xFF212121).rc,
                        ),
                )
                RemoteText(
                    text = "Tap card to toggle state".rs,
                    fontSize = 11.rsp,
                    color = Color(0xFF616161).rc,
                )
            }
        }
    }
}

@Composable
@RemoteComposable
private fun RemoteDemoSection(
    label: String,
    contentHeight: RemoteDp,
    content: @Composable @RemoteComposable () -> Unit,
) {
    RemoteColumn(
        modifier = RemoteModifier.fillMaxWidth(),
        verticalArrangement = RemoteArrangement.spacedBy(4.rdp),
    ) {
        RemoteText(
            text = label.rs,
            fontSize = 11.rsp,
            color = Color(0xFF616161).rc,
            maxLines = 1,
        )
        RemoteBox(
            modifier = RemoteModifier.fillMaxWidth().height(contentHeight),
            contentAlignment = RemoteAlignment.CenterStart,
        ) {
            content()
        }
    }
}
