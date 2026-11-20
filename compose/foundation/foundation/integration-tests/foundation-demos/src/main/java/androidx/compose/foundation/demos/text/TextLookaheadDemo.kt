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

package androidx.compose.foundation.demos.text

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.animateBounds
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.Divider
import androidx.compose.material.Switch
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val SampleText =
    "Lookahead avoids repeated text layout passes while animating container bounds."
private const val RtlSampleText =
    "يعمل البحث المسبق على تجنب إعادة تخطيط النص المتكرر أثناء تغيير حجم الحاوية."

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TextLookaheadDemo() {
    val initialFlag = remember { ComposeFoundationFlags.isTextLookaheadOptimizationEnabled }
    var optimizationEnabled by remember { mutableStateOf(initialFlag) }
    var expanded by remember { mutableStateOf(false) }
    var slow by remember { mutableStateOf(false) }
    val layoutCount = remember { mutableIntStateOf(0) }
    var linkClicks by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) {
        onDispose { ComposeFoundationFlags.isTextLookaheadOptimizationEnabled = initialFlag }
    }

    val boundsTransform =
        remember(slow) { BoundsTransform { _, _ -> tween(if (slow) 1500 else 400) } }
    val targetWidth = if (expanded) 300.dp else 150.dp
    val onTextLayout: (TextLayoutResult) -> Unit = remember { { layoutCount.intValue++ } }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        ControlsBar(
            expanded = expanded,
            onToggleExpanded = { expanded = !expanded },
            optimizationEnabled = optimizationEnabled,
            onToggleOptimization = { enabled ->
                ComposeFoundationFlags.isTextLookaheadOptimizationEnabled = enabled
                optimizationEnabled = enabled
                layoutCount.intValue = 0
            },
            slow = slow,
            onToggleSlow = { slow = it },
            layoutCountProvider = { layoutCount.intValue },
        )
        Divider(modifier = Modifier.padding(vertical = 8.dp))

        key(optimizationEnabled) {
            LookaheadScope {
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SectionHeader("Alignment (LTR)")
                    for (align in listOf(TextAlign.Start, TextAlign.Center, TextAlign.End)) {
                        AnimatedTextBox("$align", targetWidth, boundsTransform) {
                            BasicText(
                                text = SampleText,
                                modifier = Modifier.fillMaxWidth(),
                                style = TextStyle(fontSize = 14.sp, textAlign = align),
                                onTextLayout = onTextLayout,
                            )
                        }
                    }

                    SectionHeader("Alignment (RTL)")
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        for (align in listOf(TextAlign.Start, TextAlign.End)) {
                            AnimatedTextBox("RTL $align", targetWidth, boundsTransform) {
                                BasicText(
                                    text = RtlSampleText,
                                    modifier = Modifier.fillMaxWidth(),
                                    style = TextStyle(fontSize = 14.sp, textAlign = align),
                                    onTextLayout = onTextLayout,
                                )
                            }
                        }
                    }

                    SectionHeader("Overflow (maxLines = 2)")
                    for (overflow in
                        listOf(TextOverflow.Ellipsis, TextOverflow.Clip, TextOverflow.Visible)) {
                        AnimatedTextBox("$overflow", targetWidth, boundsTransform) {
                            BasicText(
                                text = SampleText,
                                modifier = Modifier.fillMaxWidth(),
                                maxLines = 2,
                                overflow = overflow,
                                style = TextStyle(fontSize = 14.sp),
                                onTextLayout = onTextLayout,
                            )
                        }
                    }

                    SectionHeader("Inline content & link (clicks: $linkClicks)")
                    val annotatedText = remember {
                        buildAnnotatedString {
                            append("Badge ")
                            appendInlineContent("badge", "[NEW]")
                            append(" with a ")
                            withLink(
                                LinkAnnotation.Clickable(
                                    tag = "action",
                                    styles =
                                        TextLinkStyles(
                                            SpanStyle(
                                                color = Color(0xFF1A73E8),
                                                textDecoration = TextDecoration.Underline,
                                            )
                                        ),
                                ) {
                                    linkClicks++
                                }
                            ) {
                                append("clickable link")
                            }
                            append(" inside lookahead.")
                        }
                    }
                    val inlineContent = remember {
                        mapOf(
                            "badge" to
                                InlineTextContent(
                                    Placeholder(
                                        width = 44.sp,
                                        height = 18.sp,
                                        placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                                    )
                                ) {
                                    Box(
                                        modifier =
                                            Modifier.fillMaxSize()
                                                .background(
                                                    Color(0xFF1A73E8),
                                                    RoundedCornerShape(4.dp),
                                                ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        BasicText(
                                            text = "NEW",
                                            style =
                                                TextStyle(
                                                    color = Color.White,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                ),
                                        )
                                    }
                                }
                        )
                    }
                    AnimatedTextBox("Inline + Link", targetWidth, boundsTransform) {
                        BasicText(
                            text = annotatedText,
                            modifier = Modifier.fillMaxWidth(),
                            inlineContent = inlineContent,
                            style = TextStyle(fontSize = 14.sp),
                            onTextLayout = onTextLayout,
                        )
                    }

                    SectionHeader("Selection")
                    SelectionContainer {
                        AnimatedTextBox("Selectable", targetWidth, boundsTransform) {
                            BasicText(
                                text = SampleText,
                                modifier = Modifier.fillMaxWidth(),
                                style = TextStyle(fontSize = 14.sp),
                                onTextLayout = onTextLayout,
                            )
                        }
                    }

                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun ControlsBar(
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    optimizationEnabled: Boolean,
    onToggleOptimization: (Boolean) -> Unit,
    slow: Boolean,
    onToggleSlow: (Boolean) -> Unit,
    layoutCountProvider: () -> Int,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(onClick = onToggleExpanded) { Text(if (expanded) "Collapse" else "Expand") }
            Text("onTextLayout: ${layoutCountProvider()}", fontSize = 13.sp)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Lookahead opt", fontSize = 13.sp)
                Switch(checked = optimizationEnabled, onCheckedChange = onToggleOptimization)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Slow", fontSize = 13.sp)
                Switch(checked = slow, onCheckedChange = onToggleSlow)
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(text = title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
}

@Composable
private fun LookaheadScope.AnimatedTextBox(
    label: String,
    targetWidth: Dp,
    boundsTransform: BoundsTransform,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = label, fontSize = 12.sp, color = Color.DarkGray)
        Box(
            modifier =
                Modifier.animateBounds(
                        lookaheadScope = this@AnimatedTextBox,
                        modifier = Modifier.width(targetWidth),
                        boundsTransform = boundsTransform,
                    )
                    .border(1.dp, Color.Gray)
                    .padding(4.dp)
        ) {
            content()
        }
    }
}
