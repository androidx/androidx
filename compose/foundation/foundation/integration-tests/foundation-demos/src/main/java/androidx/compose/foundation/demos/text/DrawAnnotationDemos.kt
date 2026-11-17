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

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.Divider
import androidx.compose.material.Slider
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Paint as ComposePaint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.BackgroundAnnotation
import androidx.compose.ui.text.BackgroundAnnotation.SpreadValues
import androidx.compose.ui.text.DrawAnnotation
import androidx.compose.ui.text.DrawAnnotationScope
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withDrawAnnotation
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEach
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
internal fun DrawAnnotationDemos() {
    var cornerRadiusDp by remember { mutableFloatStateOf(6f) }
    var drawHorizontalDp by remember { mutableFloatStateOf(1f) }
    var drawVerticalDp by remember { mutableFloatStateOf(1f) }
    val cornerRadius = cornerRadiusDp.roundToInt().dp
    val drawExpansion =
        SpreadValues(
            horizontal = drawHorizontalDp.roundToInt().dp,
            vertical = drawVerticalDp.roundToInt().dp,
        )

    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        DrawAnnotationControlPanel(
            cornerRadiusDp = cornerRadiusDp,
            onCornerRadiusDpChange = { cornerRadiusDp = it },
            drawHorizontalDp = drawHorizontalDp,
            onDrawHorizontalDpChange = { drawHorizontalDp = it },
            drawVerticalDp = drawVerticalDp,
            onDrawVerticalDpChange = { drawVerticalDp = it },
            onReset = {
                cornerRadiusDp = 6f
                drawHorizontalDp = 1f
                drawVerticalDp = 1f
            },
        )
        SelectionContainer(modifier = Modifier.weight(1f).fillMaxWidth()) {
            Column(
                modifier =
                    Modifier.fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MergedRoundedHighlightDemo(
                    cornerRadius = cornerRadius,
                    drawExpansion = drawExpansion,
                )
                ClonedRoundedPillsDemo(
                    cornerRadius = cornerRadius,
                    drawExpansion = drawExpansion,
                )
                BidiRangeDecorationDemo(
                    cornerRadius = cornerRadius,
                    drawExpansion = drawExpansion,
                )
                RtlRangeDecorationDemo(
                    cornerRadius = cornerRadius,
                    drawExpansion = drawExpansion,
                )
                AnimatedPulseAndWaveDemo(
                    cornerRadius = cornerRadius,
                    drawExpansion = drawExpansion,
                )
                HiddenSpoilerTooltipDemo(
                    cornerRadius = cornerRadius,
                    drawExpansion = drawExpansion,
                )
                AnimatedShaderSecretDemo(
                    cornerRadius = cornerRadius,
                    drawExpansion = drawExpansion,
                )
                ItalicHighlightSweepDemo(drawExpansion = drawExpansion)
                DropShadowCalloutDemo(cornerRadius = cornerRadius)
            }
        }
    }
}

@Composable
private fun DrawAnnotationControlPanel(
    cornerRadiusDp: Float,
    onCornerRadiusDpChange: (Float) -> Unit,
    drawHorizontalDp: Float,
    onDrawHorizontalDpChange: (Float) -> Unit,
    drawVerticalDp: Float,
    onDrawVerticalDpChange: (Float) -> Unit,
    onReset: () -> Unit,
) {
    Surface(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CompactSliderControl(
                        modifier = Modifier.weight(1f),
                        label = "Corner R: ${cornerRadiusDp.roundToInt()}dp",
                        value = cornerRadiusDp,
                        onValueChange = onCornerRadiusDpChange,
                        valueRange = 0f..24f,
                    )
                    Button(
                        modifier = Modifier.height(28.dp),
                        onClick = onReset,
                        contentPadding = PaddingValues(vertical = 2.dp, horizontal = 12.dp),
                    ) {
                        Text(
                            text = "Reset",
                            style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CompactSliderControl(
                        modifier = Modifier.weight(1f),
                        label = "Draw H: ${drawHorizontalDp.roundToInt()}dp",
                        value = drawHorizontalDp,
                        onValueChange = onDrawHorizontalDpChange,
                        valueRange = -16f..16f,
                    )
                    CompactSliderControl(
                        modifier = Modifier.weight(1f),
                        label = "Draw V: ${drawVerticalDp.roundToInt()}dp",
                        value = drawVerticalDp,
                        onValueChange = onDrawVerticalDpChange,
                        valueRange = -16f..16f,
                    )
                }
            }
            Divider()
        }
    }
}

@Composable
private fun CompactSliderControl(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
        )
        Slider(
            modifier = Modifier.height(24.dp),
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
        )
    }
}

@Composable
private fun MergedRoundedHighlightDemo(
    cornerRadius: Dp,
    drawExpansion: SpreadValues,
) {
    val mergedHighlightAnnotation =
        remember(cornerRadius, drawExpansion) {
            BackgroundAnnotation(
                brush = Brush.linearGradient(listOf(Color(0x5542A5F5), Color(0x55AB47BC))),
                cornerRadius = cornerRadius,
                spread = drawExpansion,
                mergeLines = true,
                border = BackgroundAnnotation.Border(width = 1.5.dp, color = Color(0xFF1E88E5)),
            )
        }
    SecondTagLine(tag = "1. Multi-line Merged Rounded Highlight + Border (mergeLines = true)")
    Text(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        text =
            buildAnnotatedString {
                append("Compose ")
                withDrawAnnotation(mergedHighlightAnnotation) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Medium)) {
                        append(
                            "DrawAnnotation unifies multi-line highlights into a " +
                                "smooth rounded polygon with continuous borders"
                        )
                    }
                }
                append(" without triggering relayout.")
            },
        style = TextStyle(fontSize = fontSize6, lineHeight = 28.sp),
    )
}

@Composable
private fun ClonedRoundedPillsDemo(
    cornerRadius: Dp,
    drawExpansion: SpreadValues,
) {
    val codePillAnnotation =
        remember(cornerRadius, drawExpansion) {
            BackgroundAnnotation(
                color = Color(0xFFE8EAF6),
                cornerRadius = cornerRadius,
                spread = drawExpansion,
                mergeLines = false,
                border = BackgroundAnnotation.Border(width = 1.dp, color = Color(0xFF5C6BC0)),
            )
        }
    SecondTagLine(tag = "2. Per-line Cloned Rounded Pills (mergeLines = false)")
    Text(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        text =
            buildAnnotatedString {
                append("Inline code pills: ")
                withDrawAnnotation(codePillAnnotation) {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFF283593),
                        )
                    ) {
                        append(
                            "BackgroundAnnotation(cornerRadius = 6.dp, mergeLines = false) " +
                                "clones each wrapped line segment"
                        )
                    }
                }
                append(" cleanly.")
            },
        style = TextStyle(fontSize = fontSize4, lineHeight = 26.sp),
    )
}

@Composable
private fun BidiRangeDecorationDemo(
    cornerRadius: Dp,
    drawExpansion: SpreadValues,
) {
    val splitBidiAnnotation =
        remember(cornerRadius, drawExpansion) {
            BackgroundAnnotation(
                color = Color(0x55FFB300),
                cornerRadius = cornerRadius,
                spread = drawExpansion,
                mergeLines = false,
                border = BackgroundAnnotation.Border(width = 1.5.dp, color = Color(0xFFF57C00)),
            )
        }
    val mergedBidiAnnotation =
        remember(cornerRadius, drawExpansion) {
            BackgroundAnnotation(
                brush = Brush.linearGradient(listOf(Color(0x5526C6DA), Color(0x557E57C2))),
                cornerRadius = cornerRadius,
                spread = drawExpansion,
                mergeLines = true,
                border = BackgroundAnnotation.Border(width = 1.5.dp, color = Color(0xFF5E35B1)),
            )
        }
    SecondTagLine(tag = "3. Mixed LTR / RTL (BiDi) Range Decoration")
    Text(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        text =
            buildAnnotatedString {
                append("Split BiDi: ")
                // Logical range spans across LTR ("Order ") + first RTL word ("שלום"), while
                // " עולם" follows in RTL — producing two disjoint visual boxes from one range.
                withDrawAnnotation(splitBidiAnnotation) { append("Order שלום") }
                append(" עולם today, and ")
                withDrawAnnotation(mergedBidiAnnotation) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Medium)) {
                        append(
                            "multi-line BiDi highlights עם טקסט דו-כיווני و النصوص العربية " +
                                "wrap smoothly across lines"
                        )
                    }
                }
                append(" in Compose.")
            },
        style = TextStyle(fontSize = fontSize6, lineHeight = 28.sp),
    )
}

@Composable
private fun RtlRangeDecorationDemo(
    cornerRadius: Dp,
    drawExpansion: SpreadValues,
) {
    val rtlMergedAnnotation =
        remember(cornerRadius, drawExpansion) {
            BackgroundAnnotation(
                brush = Brush.linearGradient(listOf(Color(0x55EC407A), Color(0x55FFA726))),
                cornerRadius = cornerRadius,
                spread = drawExpansion,
                mergeLines = true,
                border = BackgroundAnnotation.Border(width = 1.5.dp, color = Color(0xFFD81B60)),
            )
        }
    val rtlPillAnnotation =
        remember(cornerRadius, drawExpansion) {
            BackgroundAnnotation(
                color = Color(0xFFE8F5E9),
                cornerRadius = cornerRadius,
                spread = drawExpansion,
                mergeLines = false,
                border = BackgroundAnnotation.Border(width = 1.dp, color = Color(0xFF2E7D32)),
            )
        }
    SecondTagLine(tag = "4. Right-to-Left (RTL) Paragraph & Multi-Line Range Decoration")
    Text(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        text =
            buildAnnotatedString {
                append("فقرة من اليمين إلى اليسار: ")
                withDrawAnnotation(rtlMergedAnnotation) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Medium)) {
                        append(
                            "يدعم Compose UI تظليل النصوص متعددة الأسطر بسلاسة مع حدود " +
                                "مستديرة متصلة"
                        )
                    }
                }
                append(" وشارات مضمنة مثل ")
                withDrawAnnotation(rtlPillAnnotation) {
                    withStyle(
                        SpanStyle(
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF1B5E20),
                        )
                    ) {
                        append("שלום עולם")
                    }
                }
                append(" داخل الفقرة.")
            },
        style =
            TextStyle(
                fontSize = fontSize6,
                lineHeight = 28.sp,
                textDirection = TextDirection.Rtl,
            ),
    )
}

@Composable
private fun AnimatedPulseAndWaveDemo(
    cornerRadius: Dp,
    drawExpansion: SpreadValues,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "pulseAndWaveTransition")
    val pulseAlpha by
        infiniteTransition.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.65f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(durationMillis = 1200, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
            label = "pulseAlpha",
        )
    val wavePhase by
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 6.2831855f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(durationMillis = 1500, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
            label = "wavePhase",
        )
    val pulseAndWaveAnnotation =
        remember(cornerRadius, drawExpansion) {
            AnimatedPulseAndWaveDrawAnnotation(
                pulseAlphaProvider = { pulseAlpha },
                wavePhaseProvider = { wavePhase },
                cornerRadius = cornerRadius,
                spread = drawExpansion,
            )
        }
    SecondTagLine(tag = "5. Animated Draw-Phase Highlight (drawBehind) + Wavy Underline (drawOver)")
    Text(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        text =
            remember(pulseAndWaveAnnotation) {
                buildAnnotatedString {
                    append("Draw-phase only: ")
                    withDrawAnnotation(pulseAndWaveAnnotation) {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                            append("60fps pulsing background & animated wavy underline")
                        }
                    }
                }
            },
        style = TextStyle(fontSize = fontSize6, lineHeight = 28.sp),
    )
}

@Composable
private fun HiddenSpoilerTooltipDemo(
    cornerRadius: Dp,
    drawExpansion: SpreadValues,
) {
    // 0 = Hidden, 1 = Tooltip Shown, 2 = Revealed
    var spoilerState by remember { mutableIntStateOf(0) }
    val spoilerCoverAlpha by
        animateFloatAsState(
            targetValue = if (spoilerState == 2) 0f else 1f,
            animationSpec = tween(durationMillis = 350),
            label = "spoilerCoverAlpha",
        )
    var spoilerFirstBox by remember { mutableStateOf<Rect?>(null) }
    val spoilerAnnotation =
        remember(cornerRadius, drawExpansion) {
            SpoilerDrawAnnotation(
                spoilerStateProvider = { spoilerState },
                spoilerCoverAlphaProvider = { spoilerCoverAlpha },
                onFirstBoxChanged = { first ->
                    if (spoilerFirstBox != first) {
                        spoilerFirstBox = first
                    }
                },
                cornerRadius = cornerRadius,
                spread = drawExpansion,
            )
        }

    SecondTagLine(
        tag = "6. Hidden Spoiler with Tooltip (LinkAnnotation.Clickable + DrawAnnotation)"
    )
    val density = LocalDensity.current
    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        Text(
            modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
            text =
                remember(spoilerAnnotation) {
                    buildAnnotatedString {
                        append("Spoiler alert: in the season finale, ")
                        withLink(
                            LinkAnnotation.Clickable("spoiler") {
                                spoilerState = (spoilerState + 1) % 3
                            }
                        ) {
                            withDrawAnnotation(spoilerAnnotation) {
                                withStyle(
                                    SpanStyle(
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFFBF360C),
                                    )
                                ) {
                                    append("Keyser Soze was Verbal Kint the entire time")
                                }
                            }
                        }
                        append(" — tap once for tooltip, tap again to reveal!")
                    }
                },
            style = TextStyle(fontSize = fontSize6, lineHeight = 28.sp),
        )
        val firstBox = spoilerFirstBox
        if (spoilerState == 1 && firstBox != null) {
            val topPaddingPx = with(density) { 24.dp.roundToPx() }
            val badgeHeightPx = with(density) { 26.dp.roundToPx() }
            val arrowHeightPx = with(density) { 8.dp.roundToPx() }
            val xOffset = (firstBox.left.roundToInt()).coerceAtLeast(0)
            val yOffset =
                (topPaddingPx + firstBox.top.roundToInt() - badgeHeightPx - arrowHeightPx)
                    .coerceAtLeast(0)
            Box(
                modifier =
                    Modifier.offset { IntOffset(xOffset, yOffset) }
                        .background(Color(0xFF1E88E5), RoundedCornerShape(cornerRadius))
                        .clickable { spoilerState = 2 }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "Click to reveal!",
                    style =
                        TextStyle(
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                )
            }
        }
    }
}

@Composable
private fun AnimatedShaderSecretDemo(
    cornerRadius: Dp,
    drawExpansion: SpreadValues,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "shaderSecretTransition")
    val shimmerShift by
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 400f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(durationMillis = 1800, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
            label = "shimmerShift",
        )
    var secretRevealed by remember { mutableStateOf(false) }
    val shaderCoverAlpha by
        animateFloatAsState(
            targetValue = if (secretRevealed) 0f else 1f,
            animationSpec = tween(durationMillis = 400),
            label = "shaderCoverAlpha",
        )
    val shaderSecretAnnotation =
        remember(cornerRadius, drawExpansion) {
            ShaderSecretDrawAnnotation(
                shimmerShiftProvider = { shimmerShift },
                shaderCoverAlphaProvider = { shaderCoverAlpha },
                cornerRadius = cornerRadius,
                spread = drawExpansion,
            )
        }
    SecondTagLine(
        tag = "7. Animated Shader Over Secret (LinkAnnotation.Clickable + DrawAnnotation)"
    )
    Text(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        text =
            remember(shaderSecretAnnotation) {
                buildAnnotatedString {
                    append("Vault launch code: ")
                    withLink(
                        LinkAnnotation.Clickable("shader_secret") {
                            secretRevealed = !secretRevealed
                        }
                    ) {
                        withDrawAnnotation(shaderSecretAnnotation) {
                            withStyle(
                                SpanStyle(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF2E7D32),
                                )
                            ) {
                                append("OMEGA-9942-QUANTUM-KEY")
                            }
                        }
                    }
                    append(" (tap shader to toggle reveal).")
                }
            },
        style = TextStyle(fontSize = fontSize6, lineHeight = 28.sp),
    )
}

@Composable
private fun ItalicHighlightSweepDemo(drawExpansion: SpreadValues) {
    val infiniteTransition = rememberInfiniteTransition(label = "italicSweepTransition")
    val sweepProgressRaw by
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1.25f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(durationMillis = 2800, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
            label = "sweepProgress",
        )
    val italicSweepAnnotation =
        remember(drawExpansion) {
            ItalicSweepDrawAnnotation(
                sweepProgressProvider = { sweepProgressRaw },
                spread = drawExpansion,
            )
        }
    SecondTagLine(tag = "8. Multi-Line Italic Yellow Highlight Sweep Animation")
    Text(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        text =
            remember(italicSweepAnnotation) {
                buildAnnotatedString {
                    append("Marker sweep: ")
                    withDrawAnnotation(italicSweepAnnotation) {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                            append(
                                "This multi-line italic passage is progressively highlighted " +
                                    "from start to finish with a slanted marker stroke that " +
                                    "matches the italic angle across wrapped lines."
                            )
                        }
                    }
                }
            },
        style = TextStyle(fontSize = fontSize6, lineHeight = 28.sp),
    )
}

@Composable
private fun DropShadowCalloutDemo(cornerRadius: Dp) {
    val shadowPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val dropShadowAnnotation =
        remember(shadowPaint, cornerRadius) {
            DropShadowCalloutDrawAnnotation(
                shadowPaint = shadowPaint,
                cornerRadius = cornerRadius,
            )
        }
    SecondTagLine(tag = "9. Contour Path Drop Shadow Behind Drawn Text")
    Text(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        text =
            buildAnnotatedString {
                append("Elevated callout: ")
                withDrawAnnotation(dropShadowAnnotation) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Medium)) {
                        append(
                            "merged multi-line contour path casts a real blurred drop shadow " +
                                "underneath an elevated card surface behind the text span"
                        )
                    }
                }
                append(" inline.")
            },
        style = TextStyle(fontSize = fontSize6, lineHeight = 28.sp),
    )
}

private class AnimatedPulseAndWaveDrawAnnotation(
    val pulseAlphaProvider: () -> Float,
    val wavePhaseProvider: () -> Float,
    val cornerRadius: Dp,
    val spread: SpreadValues,
) : DrawAnnotation() {
    private val backgroundAnnotation =
        BackgroundAnnotation(
            colorProducer = { Color(0xFF26A69A).copy(alpha = pulseAlphaProvider()) },
            cornerRadius = cornerRadius,
            spread = spread,
        )

    override fun DrawAnnotationScope.drawBehind() {
        with(backgroundAnnotation) { drawBehind() }
    }

    override fun DrawAnnotationScope.drawOver() {
        drawWavyUnderline(
            wavePhase = wavePhaseProvider(),
            spread = spread,
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AnimatedPulseAndWaveDrawAnnotation) return false
        return pulseAlphaProvider === other.pulseAlphaProvider &&
            wavePhaseProvider === other.wavePhaseProvider &&
            cornerRadius == other.cornerRadius &&
            spread == other.spread
    }

    override fun hashCode(): Int {
        var result = pulseAlphaProvider.hashCode()
        result = 31 * result + wavePhaseProvider.hashCode()
        result = 31 * result + cornerRadius.hashCode()
        result = 31 * result + spread.hashCode()
        return result
    }
}

private class SpoilerDrawAnnotation(
    val spoilerStateProvider: () -> Int,
    val spoilerCoverAlphaProvider: () -> Float,
    val onFirstBoxChanged: (Rect) -> Unit,
    val cornerRadius: Dp,
    val spread: SpreadValues,
) : DrawAnnotation() {
    private val coverAnnotation =
        BackgroundAnnotation(
            colorProducer = { Color(0xFF263238).copy(alpha = spoilerCoverAlphaProvider()) },
            cornerRadius = cornerRadius,
            spread = spread,
        )
    private val arrowPath = Path()

    override fun DrawAnnotationScope.drawOver() {
        val boxes =
            textLayoutResult.getBoundingBoxesForRange(start, end).map {
                it.expand(spread, this)
            }
        boxes.firstOrNull()?.let(onFirstBoxChanged)
        val coverAlpha = spoilerCoverAlphaProvider()
        if (coverAlpha > 0.01f) {
            with(coverAnnotation) { drawBehind() }
        }
        if (spoilerStateProvider() == 1) {
            boxes.firstOrNull()?.let { first ->
                val tipX = first.center.x
                val tipY = first.top - 2.dp.toPx()
                arrowPath.reset()
                arrowPath.moveTo(tipX, tipY)
                arrowPath.lineTo(tipX - 6.dp.toPx(), tipY - 6.dp.toPx())
                arrowPath.lineTo(tipX + 6.dp.toPx(), tipY - 6.dp.toPx())
                arrowPath.close()
                drawPath(path = arrowPath, color = Color(0xFF1E88E5))
            }
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SpoilerDrawAnnotation) return false
        return spoilerStateProvider === other.spoilerStateProvider &&
            spoilerCoverAlphaProvider === other.spoilerCoverAlphaProvider &&
            onFirstBoxChanged === other.onFirstBoxChanged &&
            cornerRadius == other.cornerRadius &&
            spread == other.spread
    }

    override fun hashCode(): Int {
        var result = spoilerStateProvider.hashCode()
        result = 31 * result + spoilerCoverAlphaProvider.hashCode()
        result = 31 * result + onFirstBoxChanged.hashCode()
        result = 31 * result + cornerRadius.hashCode()
        result = 31 * result + spread.hashCode()
        return result
    }
}

private class ShaderSecretDrawAnnotation(
    val shimmerShiftProvider: () -> Float,
    val shaderCoverAlphaProvider: () -> Float,
    val cornerRadius: Dp,
    val spread: SpreadValues,
) : DrawAnnotation() {
    private val shaderMatrix = Matrix()
    private val layerPaint = ComposePaint()
    private val shaderBrush =
        Brush.linearGradient(
            colors =
                listOf(
                    Color(0xFF311B92),
                    Color(0xFF7B1FA2),
                    Color(0xFF00ACC1),
                    Color(0xFF311B92),
                ),
            start = Offset.Zero,
            end = Offset(180f, 90f),
            tileMode = TileMode.Mirror,
        ) as ShaderBrush
    private val fillAnnotation =
        BackgroundAnnotation(
            brush = shaderBrush,
            cornerRadius = cornerRadius,
            spread = spread,
            border = BackgroundAnnotation.Border(width = 1.dp, color = Color(0xFFB388FF)),
        )

    override fun DrawAnnotationScope.drawOver() {
        val coverAlpha = shaderCoverAlphaProvider()
        if (coverAlpha > 0.01f) {
            shaderMatrix.reset()
            shaderMatrix.translate(x = shimmerShiftProvider())
            shaderBrush.transform = shaderMatrix
            if (coverAlpha < 0.99f) {
                layerPaint.alpha = coverAlpha
                drawContext.canvas.saveLayer(Rect(Offset.Zero, size), layerPaint)
                with(fillAnnotation) { drawBehind() }
                drawContext.canvas.restore()
            } else {
                with(fillAnnotation) { drawBehind() }
            }
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ShaderSecretDrawAnnotation) return false
        return shimmerShiftProvider === other.shimmerShiftProvider &&
            shaderCoverAlphaProvider === other.shaderCoverAlphaProvider &&
            cornerRadius == other.cornerRadius &&
            spread == other.spread
    }

    override fun hashCode(): Int {
        var result = shimmerShiftProvider.hashCode()
        result = 31 * result + shaderCoverAlphaProvider.hashCode()
        result = 31 * result + cornerRadius.hashCode()
        result = 31 * result + spread.hashCode()
        return result
    }
}

private class ItalicSweepDrawAnnotation(
    val sweepProgressProvider: () -> Float,
    val spread: SpreadValues,
) : DrawAnnotation() {
    private val parallelogram = Path()

    override fun DrawAnnotationScope.drawBehind() {
        val sweepProgress = sweepProgressProvider().coerceIn(0f, 1f)
        val boxes =
            textLayoutResult.getBoundingBoxesForRange(start, end).map {
                it.expand(spread, this)
            }
        val totalWidth = boxes.sumOf { it.width.toDouble() }.toFloat()
        var remaining = totalWidth * sweepProgress
        boxes.fastForEach { box ->
            val w = remaining.coerceIn(0f, box.width)
            remaining -= box.width
            if (w > 0f) {
                val slant = box.height * 0.16f
                parallelogram.reset()
                parallelogram.moveTo(box.left + slant, box.top)
                parallelogram.lineTo(box.left + w + slant, box.top)
                parallelogram.lineTo(box.left + w - slant, box.bottom)
                parallelogram.lineTo(box.left - slant, box.bottom)
                parallelogram.close()
                drawPath(path = parallelogram, color = Color(0x99FDD835))
            }
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ItalicSweepDrawAnnotation) return false
        return sweepProgressProvider === other.sweepProgressProvider && spread == other.spread
    }

    override fun hashCode(): Int {
        var result = sweepProgressProvider.hashCode()
        result = 31 * result + spread.hashCode()
        return result
    }
}

private class DropShadowCalloutDrawAnnotation(
    val shadowPaint: Paint,
    val cornerRadius: Dp,
) : DrawAnnotation() {
    private val contourPath = Path()
    private val cardBackground =
        BackgroundAnnotation(
            color = Color(0xFFFFFBF0),
            cornerRadius = cornerRadius,
            mergeLines = true,
            border = BackgroundAnnotation.Border(width = 1.dp, color = Color(0xFFD7CCC8)),
        )

    override fun DrawAnnotationScope.drawBehind() {
        textLayoutResult.fillPathForRange(
            start = start,
            end = end,
            target = contourPath,
            cornerRadius = CornerRadius(cornerRadius.toPx()),
            mergeLines = true,
        )
        val blurRadius = 6.dp.toPx()
        val dx = 2.dp.toPx()
        val dy = 4.dp.toPx()
        drawIntoCanvas { canvas ->
            shadowPaint.color = Color(0x5A000000).toArgb()
            shadowPaint.maskFilter = BlurMaskFilter(blurRadius, BlurMaskFilter.Blur.NORMAL)
            val native = canvas.nativeCanvas
            native.save()
            native.translate(dx, dy)
            native.drawPath(contourPath.asAndroidPath(), shadowPaint)
            native.restore()
        }
        with(cardBackground) { drawBehind() }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DropShadowCalloutDrawAnnotation) return false
        return shadowPaint == other.shadowPaint && cornerRadius == other.cornerRadius
    }

    override fun hashCode(): Int {
        var result = shadowPaint.hashCode()
        result = 31 * result + cornerRadius.hashCode()
        return result
    }
}

private fun Rect.expand(spread: SpreadValues, scope: DrawAnnotationScope): Rect =
    with(scope) {
        Rect(
            left = left - spread.left.toPx(),
            top = top - spread.top.toPx(),
            right = right + spread.right.toPx(),
            bottom = bottom + spread.bottom.toPx(),
        )
    }

private fun DrawAnnotationScope.drawWavyUnderline(
    wavePhase: Float,
    spread: SpreadValues,
    color: Color = Color(0xFFD81B60),
) {
    val wavePath = Path()
    val wavelength = 14.dp.toPx()
    val amplitude = 1.75.dp.toPx()
    textLayoutResult.getBoundingBoxesForRange(start, end).fastForEach { rawBox ->
        val box = rawBox.expand(spread, this)
        wavePath.addSinusoidWave(
            left = box.left,
            right = box.right,
            yBase = box.bottom - 2.dp.toPx(),
            wavelength = wavelength,
            amplitude = amplitude,
            phase = wavePhase,
        )
    }
    drawPath(
        path = wavePath,
        color = color,
        style =
            Stroke(
                width = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
    )
}

private fun Path.addSinusoidWave(
    left: Float,
    right: Float,
    yBase: Float,
    wavelength: Float,
    amplitude: Float,
    phase: Float,
) {
    val omega = (2.0 * PI / wavelength).toFloat()
    val quarterWave = wavelength / 4f
    var x0 = left
    moveTo(x0, yBase + sin(omega * x0 + phase) * amplitude)
    while (x0 < right) {
        val x1 = (x0 + quarterWave).coerceAtMost(right)
        val dx = x1 - x0
        if (dx <= 0.01f) break
        val phase0 = omega * x0 + phase
        val phase1 = omega * x1 + phase
        val y0 = yBase + sin(phase0) * amplitude
        val y1 = yBase + sin(phase1) * amplitude
        val dy0 = amplitude * omega * cos(phase0)
        val dy1 = amplitude * omega * cos(phase1)
        cubicTo(
            x0 + dx / 3f,
            y0 + (dx / 3f) * dy0,
            x1 - dx / 3f,
            y1 - (dx / 3f) * dy1,
            x1,
            y1,
        )
        x0 = x1
    }
}
