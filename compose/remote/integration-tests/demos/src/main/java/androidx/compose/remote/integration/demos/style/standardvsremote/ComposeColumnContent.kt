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

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Preview(showBackground = true)
@Composable
internal fun ComposeColumnContent() {
    var buttonClicks by remember { mutableIntStateOf(0) }
    var switchChecked by remember { mutableStateOf(false) }
    var selectedPill by remember { mutableIntStateOf(0) }
    var cardHighlighted by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Box with background
        ComposeDemoSection(label = "1. Box with background", contentHeight = 60.dp) {
            Box(
                modifier =
                    Modifier.size(width = 120.dp, height = 48.dp).background(Color(0xFF1E88E5))
            )
        }

        // 2. Box with padding & border
        ComposeDemoSection(label = "2. Box with padding & border", contentHeight = 72.dp) {
            val shape = RoundedCornerShape(8.dp)
            Box(
                modifier =
                    Modifier.background(Color(0xFFEEEEEE))
                        .padding(8.dp)
                        .clip(shape)
                        .background(Color(0xFFE3F2FD))
                        .border(width = 2.dp, color = Color(0xFF1565C0), shape = shape)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = "Padded",
                    style = TextStyle(fontSize = 13.sp, color = Color(0xFF0D47A1)),
                )
            }
        }

        // 3. Text (default & emphasized)
        ComposeDemoSection(label = "3. Text (default & emphasized)", contentHeight = 52.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BasicText(
                    text = "Default text",
                    style = TextStyle(fontSize = 14.sp, color = Color(0xFF212121)),
                )
                BasicText(
                    text = "Emphasized text",
                    style =
                        TextStyle(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF6A1B9A),
                            textDecoration = TextDecoration.Underline,
                        ),
                )
            }
        }

        // 4. Row + nested Columns with Text
        ComposeDemoSection(label = "4. Row & nested Columns", contentHeight = 68.dp) {
            Row(
                modifier = Modifier.fillMaxWidth().background(Color(0xFFF3E5F5)).padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    text = "Row",
                    style = TextStyle(fontSize = 12.sp, color = Color(0xFF4A148C)),
                )
                Column(
                    modifier = Modifier.weight(1f).background(Color(0xFFE1BEE7)).padding(4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    BasicText(
                        text = "Col 1A",
                        style = TextStyle(fontSize = 11.sp, color = Color(0xFF4A148C)),
                    )
                    BasicText(
                        text = "Col 1B",
                        style = TextStyle(fontSize = 11.sp, color = Color(0xFF4A148C)),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f).background(Color(0xFFD1C4E9)).padding(4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    BasicText(
                        text = "Col 2A",
                        style = TextStyle(fontSize = 11.sp, color = Color(0xFF311B92)),
                    )
                    BasicText(
                        text = "Col 2B",
                        style = TextStyle(fontSize = 11.sp, color = Color(0xFF311B92)),
                    )
                }
            }
        }

        // 5. Button (enabled & disabled)
        ComposeDemoSection(label = "5. Button (enabled & disabled)", contentHeight = 84.dp) {
            val buttonShape = RoundedCornerShape(18.dp)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier =
                        Modifier.clip(buttonShape)
                            .background(Color(0xFF1976D2))
                            .clickable(role = Role.Button) { buttonClicks++ }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        text = "Clicked: $buttonClicks",
                        style =
                            TextStyle(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White,
                            ),
                    )
                }
                Row(
                    modifier =
                        Modifier.clip(buttonShape)
                            .background(Color(0xFFE0E0E0))
                            .clickable(enabled = false, role = Role.Button) {}
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        text = "Disabled",
                        style =
                            TextStyle(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color(0xFF9E9E9E),
                            ),
                    )
                }
            }
        }

        // 6. Switch toggle
        ComposeDemoSection(label = "6. Switch toggle", contentHeight = 44.dp) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier =
                        Modifier.size(width = 52.dp, height = 28.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (switchChecked) Color(0xFF2E7D32) else Color(0xFFBDBDBD))
                            .toggleable(
                                value = switchChecked,
                                role = Role.Switch,
                                onValueChange = { switchChecked = it },
                            )
                            .padding(4.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(
                        modifier =
                            Modifier.offset {
                                    IntOffset(
                                        x = if (switchChecked) 24.dp.roundToPx() else 0,
                                        y = 0,
                                    )
                                }
                                .size(20.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White)
                    )
                }
                BasicText(
                    text = if (switchChecked) "On" else "Off",
                    style = TextStyle(fontSize = 13.sp, color = Color(0xFF212121)),
                )
            }
        }

        // 7. Selectable pills
        ComposeDemoSection(label = "7. Selectable pills", contentHeight = 44.dp) {
            val labels = listOf("A", "B", "C")
            val pillShape = RoundedCornerShape(16.dp)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                labels.forEachIndexed { index, label ->
                    val isSelected = selectedPill == index
                    Box(
                        modifier =
                            Modifier.clip(pillShape)
                                .background(
                                    if (isSelected) Color(0xFF00695C) else Color(0xFFE0F2F1)
                                )
                                .selectable(
                                    selected = isSelected,
                                    role = Role.RadioButton,
                                    onClick = { selectedPill = index },
                                )
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            text = label,
                            style =
                                TextStyle(
                                    fontSize = 13.sp,
                                    fontWeight =
                                        if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) Color.White else Color(0xFF004D40),
                                ),
                        )
                    }
                }
            }
        }

        // 8. Titled Card
        ComposeDemoSection(label = "8. Titled Card", contentHeight = 84.dp) {
            val cardShape = RoundedCornerShape(12.dp)
            Column(
                modifier =
                    Modifier.fillMaxWidth()
                        .clip(cardShape)
                        .background(if (cardHighlighted) Color(0xFFFFF3E0) else Color(0xFFFAFAFA))
                        .border(
                            width = 2.dp,
                            color = if (cardHighlighted) Color(0xFFE65100) else Color(0xFFBDBDBD),
                            shape = cardShape,
                        )
                        .clickable { cardHighlighted = !cardHighlighted }
                        .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BasicText(
                    text = if (cardHighlighted) "Card Title (Active)" else "Card Title",
                    style =
                        TextStyle(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (cardHighlighted) Color(0xFFE65100) else Color(0xFF212121),
                        ),
                )
                BasicText(
                    text = "Tap card to toggle state",
                    style = TextStyle(fontSize = 11.sp, color = Color(0xFF616161)),
                )
            }
        }
    }
}

@Composable
private fun ComposeDemoSection(
    label: String,
    contentHeight: Dp,
    content: @Composable BoxScope.() -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BasicText(
            text = label,
            style = TextStyle(fontSize = 11.sp, color = Color(0xFF616161)),
            maxLines = 1,
        )
        Box(
            modifier = Modifier.fillMaxWidth().height(contentHeight),
            contentAlignment = Alignment.CenterStart,
            content = content,
        )
    }
}
