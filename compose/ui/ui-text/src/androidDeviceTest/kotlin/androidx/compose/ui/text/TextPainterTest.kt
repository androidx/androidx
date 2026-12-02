/*
 * Copyright 2022 The Android Open Source Project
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

package androidx.compose.ui.text

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.font.toFontFamily
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.matchers.assertThat
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@MediumTest
class TextPainterTest {

    private val fontFamilyMeasureFont = FontTestData.BASIC_MEASURE_FONT.toFontFamily()
    private val context = InstrumentationRegistry.getInstrumentation().context
    private val fontFamilyResolver = createFontFamilyResolver(context)
    private val defaultLocaleList = TEST_LOCALE_LIST
    private var defaultDensity = Density(density = 1f)
    private var layoutDirection = LayoutDirection.Ltr

    private val longString =
        "Lorem ipsum dolor sit amet, consectetur " +
            "adipiscing elit. Curabitur augue leo, finibus vitae felis ac, pretium condimentum " +
            "augue. Nullam non libero sed lectus aliquet venenatis non at purus. Fusce id arcu " +
            "eu mauris pulvinar laoreet."

    private val longText = AnnotatedString(longString)

    @Test
    fun drawTextWithMeasurer_shouldBeEqualTo_drawTextLayoutResult() {
        val measurer = textMeasurer()
        val textLayoutResult =
            measurer.measure(
                text = longText,
                style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 20.sp),
                constraints = Constraints(maxWidth = 400, maxHeight = 400),
            )

        val bitmap = draw { drawText(textLayoutResult) }
        val bitmap2 = draw {
            drawText(
                measurer,
                text = longText,
                style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 20.sp),
                size = Size(400f, 400f),
            )
        }

        assertThat(bitmap).isEqualToBitmap(bitmap2)
    }

    @Test
    fun drawTextString_sizeUnspecified_shouldFitTheTextInside() {
        // We check whether drawing with unspecified size tries to fit the text in a given
        // canvas area.
        val measurer = textMeasurer()

        // No size constrained
        val bitmap =
            draw(300f, 300f, 200f, 200f) {
                drawText(
                    measurer,
                    text = longString,
                    style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 12.sp),
                    topLeft = Offset(100f, 100f),
                )
            }

        // size constrained but larger than drawing area
        val bitmap2 =
            draw(300f, 300f, 200f, 200f) {
                drawText(
                    measurer,
                    text = longString,
                    style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 12.sp),
                    topLeft = Offset(100f, 100f),
                    size = Size(200f, 200f),
                )
            }

        // size constrained to drawing area
        val bitmap3 =
            draw(300f, 300f, 200f, 200f) {
                drawText(
                    measurer,
                    text = longString,
                    style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 12.sp),
                    topLeft = Offset(100f, 100f),
                    size = Size(100f, 100f),
                )
            }

        // when size is not constrained by Size.Unspecified, default behavior should limit size to
        // drawing area. Hence bitmap != bitmap2, bitmap == bitmap3
        assertThat(bitmap).isNotEqualToBitmap(bitmap2)
        assertThat(bitmap).isEqualToBitmap(bitmap3)
    }

    @Test
    fun drawTextString_widthUnspecified_shouldFitTheTextHorizontally() {
        val measurer = textMeasurer()

        // No width constrained
        val bitmap =
            draw(300f, 300f, 200f, 200f) {
                drawText(
                    measurer,
                    text = longString,
                    style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 12.sp),
                    topLeft = Offset(100f, 100f),
                    size = Size(Float.NaN, 200f),
                )
            }

        // width constrained but larger than drawing area
        val bitmap2 =
            draw(300f, 300f, 200f, 200f) {
                drawText(
                    measurer,
                    text = longString,
                    style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 12.sp),
                    topLeft = Offset(100f, 100f),
                    size = Size(200f, 200f),
                )
            }

        // width constrained to drawing area
        val bitmap3 =
            draw(300f, 300f, 200f, 200f) {
                drawText(
                    measurer,
                    text = longString,
                    style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 12.sp),
                    topLeft = Offset(100f, 100f),
                    size = Size(100f, 200f),
                )
            }

        // when width is not constrained by Float.NaN, default behavior should limit width to
        // drawing area. Hence bitmap != bitmap2, bitmap == bitmap3
        assertThat(bitmap).isNotEqualToBitmap(bitmap2)
        assertThat(bitmap).isEqualToBitmap(bitmap3)
    }

    @Test
    fun drawTextString_heightUnspecified_shouldFitTheTextVertically() {
        val measurer = textMeasurer()

        // No height constrained
        val bitmap =
            draw(300f, 300f, 200f, 200f) {
                drawText(
                    measurer,
                    text = longString,
                    style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 12.sp),
                    topLeft = Offset(100f, 100f),
                    size = Size(200f, Float.NaN),
                )
            }

        // height constrained but larger than drawing area
        val bitmap2 =
            draw(300f, 300f, 200f, 200f) {
                drawText(
                    measurer,
                    text = longString,
                    style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 12.sp),
                    topLeft = Offset(100f, 100f),
                    size = Size(200f, 200f),
                )
            }

        // height constrained to drawing area
        val bitmap3 =
            draw(300f, 300f, 200f, 200f) {
                drawText(
                    measurer,
                    text = longString,
                    style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 12.sp),
                    topLeft = Offset(100f, 100f),
                    size = Size(200f, 100f),
                )
            }

        // when height is not constrained by Float.NaN, default behavior should limit height to
        // drawing area. Hence bitmap != bitmap2, bitmap == bitmap3
        assertThat(bitmap).isNotEqualToBitmap(bitmap2)
        assertThat(bitmap).isEqualToBitmap(bitmap3)
    }

    @Test
    fun drawTextAnnotatedString_sizeUnspecified_shouldFitTheTextInside() {
        // We check whether drawing with unspecified size tries to fit the text in a given
        // canvas area.
        val measurer = textMeasurer()

        val bitmap =
            draw(300f, 300f, 200f, 200f) {
                drawText(
                    measurer,
                    text = longText,
                    style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 12.sp),
                    topLeft = Offset(100f, 100f),
                )
            }

        val bitmap2 =
            draw(300f, 300f, 200f, 200f) {
                drawText(
                    measurer,
                    text = longText,
                    style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 12.sp),
                    topLeft = Offset(100f, 100f),
                    size = Size(200f, 200f),
                )
            }

        assertThat(bitmap).isNotEqualToBitmap(bitmap2)
    }

    /**
     * Draws [longText] with [style] via [drawText] with [measurer], and returns the bitmap and the
     * layout that [drawText] used.
     *
     * @param useStringOverload Whether to call the [drawText] overload that takes a [String] rather
     *   than an [AnnotatedString].
     */
    private fun drawWithMeasurerAndGetLayout(
        measurer: TextMeasurer,
        drawScope: CanvasDrawScope,
        style: TextStyle,
        useStringOverload: Boolean,
    ): Pair<Bitmap, TextLayoutResult> {
        lateinit var textLayoutResult: TextLayoutResult
        val bitmap =
            draw(drawScope = drawScope) {
                if (useStringOverload) {
                    drawText(
                        textMeasurer = measurer,
                        text = longString,
                        style = style,
                        size = Size(400f, 400f),
                    )
                } else {
                    drawText(
                        textMeasurer = measurer,
                        text = longText,
                        style = style,
                        size = Size(400f, 400f),
                    )
                }
                // Retrieve the layout drawText used, with the same parameters it measured with
                textLayoutResult =
                    measurer.measure(
                        text = longText,
                        style = style,
                        constraints = Constraints.fixed(400, 400),
                        layoutDirection = layoutDirection,
                        density = this,
                    )
            }
        return Pair(bitmap, textLayoutResult)
    }

    /**
     * Draws [longText] via [drawText] with a [TextMeasurer], first with [style1] and then with
     * [style2], which differ only in draw-affecting attributes. Asserts that the second draw reused
     * the cached layout, and that it was nevertheless drawn differently.
     *
     * Checks both the [String] and the [AnnotatedString] overloads of [drawText].
     */
    private fun assertCachedLayoutIsDrawnWithNewStyle(style1: TextStyle, style2: TextStyle) {
        for (useStringOverload in listOf(false, true)) {
            val measurer = textMeasurer(cacheSize = 8)
            // The draw scope is the density passed to TextMeasurer, so it's part of the cache key
            val drawScope = CanvasDrawScope()

            val (bitmap, textLayoutResult) =
                drawWithMeasurerAndGetLayout(measurer, drawScope, style1, useStringOverload)
            val (bitmap2, textLayoutResult2) =
                drawWithMeasurerAndGetLayout(measurer, drawScope, style2, useStringOverload)

            // Make sure the cached layout was reused
            assertThat(textLayoutResult2.multiParagraph)
                .isSameInstanceAs(textLayoutResult.multiParagraph)
            assertThat(bitmap).isNotEqualToBitmap(bitmap2)
        }
    }

    private val cacheTestStyle = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 20.sp)

    @Test
    fun textMeasurerCache_shouldNotAffectTheResult_forColor() {
        assertCachedLayoutIsDrawnWithNewStyle(
            cacheTestStyle.copy(color = Color.Red),
            cacheTestStyle.copy(color = Color.Blue),
        )
    }

    @Test
    fun textMeasurerCache_shouldNotAffectTheResult_forBrush() {
        assertCachedLayoutIsDrawnWithNewStyle(
            cacheTestStyle.copy(brush = Brush.verticalGradient(listOf(Color.Red, Color.Blue))),
            cacheTestStyle.copy(brush = Brush.verticalGradient(listOf(Color.Green, Color.Yellow))),
        )
    }

    @Test
    fun textMeasurerCache_shouldNotAffectTheResult_forBrushAlpha() {
        val brush = Brush.verticalGradient(listOf(Color.Red, Color.Blue))
        assertCachedLayoutIsDrawnWithNewStyle(
            cacheTestStyle.copy(brush = brush, alpha = 1f),
            cacheTestStyle.copy(brush = brush, alpha = 0.5f),
        )
    }

    @Test
    fun textMeasurerCache_shouldNotAffectTheResult_forShadow() {
        assertCachedLayoutIsDrawnWithNewStyle(
            cacheTestStyle.copy(shadow = Shadow(Color.Red, offset = Offset(5f, 5f))),
            cacheTestStyle.copy(shadow = Shadow(Color.Blue, offset = Offset(5f, 5f))),
        )
    }

    @Test
    fun textMeasurerCache_shouldNotAffectTheResult_forTextDecoration() {
        assertCachedLayoutIsDrawnWithNewStyle(
            cacheTestStyle.copy(textDecoration = TextDecoration.Underline),
            cacheTestStyle.copy(textDecoration = TextDecoration.LineThrough),
        )
    }

    @Test
    fun textMeasurerCache_shouldNotAffectTheResult_forDrawStyle() {
        assertCachedLayoutIsDrawnWithNewStyle(
            cacheTestStyle.copy(drawStyle = Fill),
            cacheTestStyle.copy(drawStyle = Stroke(width = 2f)),
        )
    }

    /**
     * Draws [longText] via [drawText] with a [TextMeasurer], first with [style1] and then with
     * [style2], which differ only in draw-affecting attributes. Asserts that the second draw reused
     * the cached layout, and that it was drawn the same as [style2] with a new layout.
     *
     * Checks both the [String] and the [AnnotatedString] overloads of [drawText].
     */
    private fun assertCachedLayoutIsDrawnLikeNewLayout(style1: TextStyle, style2: TextStyle) {
        for (useStringOverload in listOf(false, true)) {
            val measurer = textMeasurer(cacheSize = 8)
            // The draw scope is the density passed to TextMeasurer, so it's part of the cache key
            val drawScope = CanvasDrawScope()

            val (_, textLayoutResult) =
                drawWithMeasurerAndGetLayout(measurer, drawScope, style1, useStringOverload)
            val (bitmap, textLayoutResult2) =
                drawWithMeasurerAndGetLayout(measurer, drawScope, style2, useStringOverload)
            val (expectedBitmap, _) =
                drawWithMeasurerAndGetLayout(
                    textMeasurer(cacheSize = 8),
                    CanvasDrawScope(),
                    style2,
                    useStringOverload,
                )

            // Make sure the cached layout was reused
            assertThat(textLayoutResult2.multiParagraph)
                .isSameInstanceAs(textLayoutResult.multiParagraph)
            assertThat(bitmap).isEqualToBitmap(expectedBitmap)
        }
    }

    /**
     * Asserts that drawing a [TextLayoutResult] with [drawLayout] after drawing it with
     * [previousDraw] gives the same result as drawing a new [TextLayoutResult] with [drawLayout].
     *
     * The [TextLayoutResult] keeps its paint between draws, so this checks that [drawLayout] resets
     * the attributes it doesn't specify.
     */
    private fun assertDrawnLayoutIsDrawnLikeNewLayout(
        previousDraw: DrawScope.(TextLayoutResult) -> Unit,
        drawLayout: DrawScope.(TextLayoutResult) -> Unit,
    ) {
        fun newLayout() =
            textMeasurer()
                .measure(
                    text = longText,
                    style = cacheTestStyle,
                    constraints = Constraints(maxWidth = 400, maxHeight = 400),
                )

        val newLayout = newLayout()
        val expectedBitmap = draw { drawLayout(newLayout) }

        val textLayoutResult = newLayout()
        draw { previousDraw(textLayoutResult) }
        val bitmap = draw { drawLayout(textLayoutResult) }

        assertThat(bitmap).isEqualToBitmap(expectedBitmap)
    }

    @Test
    fun textMeasurerCache_shouldNotAffectTheResult_forUnspecifiedColor() {
        assertCachedLayoutIsDrawnLikeNewLayout(
            cacheTestStyle.copy(color = Color.Red),
            cacheTestStyle,
        )
    }

    @Test
    fun textMeasurerCache_shouldNotAffectTheResult_forUnspecifiedBrush() {
        assertCachedLayoutIsDrawnLikeNewLayout(
            cacheTestStyle.copy(brush = Brush.verticalGradient(listOf(Color.Red, Color.Blue))),
            cacheTestStyle,
        )
    }

    @Test
    fun textMeasurerCache_shouldNotAffectTheResult_forUnspecifiedBrushAlpha() {
        val brush = Brush.verticalGradient(listOf(Color.Red, Color.Blue))
        assertCachedLayoutIsDrawnLikeNewLayout(
            cacheTestStyle.copy(brush = brush, alpha = 0.5f),
            cacheTestStyle.copy(brush = brush),
        )
    }

    @Test
    fun textMeasurerCache_shouldNotAffectTheResult_forUnspecifiedShadow() {
        assertCachedLayoutIsDrawnLikeNewLayout(
            cacheTestStyle.copy(shadow = Shadow(Color.Red, offset = Offset(5f, 5f))),
            cacheTestStyle,
        )
    }

    @Test
    fun textMeasurerCache_shouldNotAffectTheResult_forUnspecifiedTextDecoration() {
        assertCachedLayoutIsDrawnLikeNewLayout(
            cacheTestStyle.copy(textDecoration = TextDecoration.Underline),
            cacheTestStyle,
        )
    }

    @Test
    fun textMeasurerCache_shouldNotAffectTheResult_forUnspecifiedDrawStyle() {
        assertCachedLayoutIsDrawnLikeNewLayout(
            cacheTestStyle.copy(drawStyle = Stroke(width = 2f)),
            cacheTestStyle,
        )
    }

    private val gradient = Brush.verticalGradient(listOf(Color.Red, Color.Blue))

    @Test
    fun drawTextLayout_unspecifiedColor_shouldNotKeepPreviousColor() {
        assertDrawnLayoutIsDrawnLikeNewLayout(
            previousDraw = { drawText(it, color = Color.Red) },
            drawLayout = { drawText(it) },
        )
    }

    @Test
    fun drawTextLayout_unspecifiedDrawStyle_shouldNotKeepPreviousDrawStyle() {
        assertDrawnLayoutIsDrawnLikeNewLayout(
            previousDraw = { drawText(it, drawStyle = Stroke(width = 2f)) },
            drawLayout = { drawText(it) },
        )
    }

    @Test
    fun drawTextLayoutWithBrush_unspecifiedAlpha_shouldNotKeepPreviousAlpha() {
        assertDrawnLayoutIsDrawnLikeNewLayout(
            previousDraw = { drawText(it, gradient, alpha = 0.5f) },
            drawLayout = { drawText(it, gradient) },
        )
    }

    @Test
    fun drawTextLayoutWithBrush_unspecifiedShadow_shouldNotKeepPreviousShadow() {
        assertDrawnLayoutIsDrawnLikeNewLayout(
            previousDraw = {
                drawText(it, gradient, shadow = Shadow(Color.Red, offset = Offset(5f, 5f)))
            },
            drawLayout = { drawText(it, gradient) },
        )
    }

    @Test
    fun drawTextLayoutWithBrush_unspecifiedTextDecoration_shouldNotKeepPreviousTextDecoration() {
        assertDrawnLayoutIsDrawnLikeNewLayout(
            previousDraw = { drawText(it, gradient, textDecoration = TextDecoration.Underline) },
            drawLayout = { drawText(it, gradient) },
        )
    }

    @Test
    fun drawTextLayoutWithBrush_unspecifiedDrawStyle_shouldNotKeepPreviousDrawStyle() {
        assertDrawnLayoutIsDrawnLikeNewLayout(
            previousDraw = { drawText(it, gradient, drawStyle = Stroke(width = 2f)) },
            drawLayout = { drawText(it, gradient) },
        )
    }

    @Test
    fun drawTextLayout_shouldApplyAlpha_withUnspecifiedColor() {
        val textLayoutResult =
            textMeasurer()
                .measure(
                    text = longText,
                    style = cacheTestStyle,
                    constraints = Constraints(maxWidth = 400, maxHeight = 400),
                )

        val bitmap = draw { drawText(textLayoutResult) }
        val bitmap2 = draw { drawText(textLayoutResult, alpha = 0.5f) }

        assertThat(bitmap).isNotEqualToBitmap(bitmap2)
    }

    @Test
    fun textMeasurerCache_shouldNotAffectTheResult_forFontSize() {
        val measurer = textMeasurer(cacheSize = 8)

        val bitmap = draw {
            drawText(
                textMeasurer = measurer,
                text = longText,
                style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 20.sp),
                size = Size(400f, 400f),
            )
        }
        val bitmap2 = draw {
            drawText(
                textMeasurer = measurer,
                text = longText,
                style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 24.sp),
                size = Size(400f, 400f),
            )
        }

        assertThat(bitmap).isNotEqualToBitmap(bitmap2)
    }

    @Test
    fun drawTextLayout_shouldChangeColor() {
        val measurer = textMeasurer()
        val textLayoutResultRed =
            measurer.measure(
                text = longText,
                style =
                    TextStyle(
                        color = Color.Red,
                        fontFamily = fontFamilyMeasureFont,
                        fontSize = 20.sp,
                    ),
                constraints = Constraints.fixed(400, 400),
            )

        val textLayoutResultBlue =
            measurer.measure(
                text = longText,
                style =
                    TextStyle(
                        color = Color.Blue,
                        fontFamily = fontFamilyMeasureFont,
                        fontSize = 20.sp,
                    ),
                constraints = Constraints.fixed(400, 400),
            )

        val bitmap = draw { drawText(textLayoutResultRed, color = Color.Blue) }
        val bitmap2 = draw { drawText(textLayoutResultBlue) }

        assertThat(bitmap).isEqualToBitmap(bitmap2)
    }

    @Test
    fun drawTextLayout_shouldChangeAlphaColor() {
        val measurer = textMeasurer()
        val textLayoutResultOpaque =
            measurer.measure(
                text = longText,
                style =
                    TextStyle(
                        color = Color.Red,
                        fontFamily = fontFamilyMeasureFont,
                        fontSize = 20.sp,
                    ),
                constraints = Constraints.fixed(400, 400),
            )

        val textLayoutResultHalfOpaque =
            measurer.measure(
                text = longText,
                style =
                    TextStyle(
                        color = Color.Red.copy(alpha = 0.5f),
                        fontFamily = fontFamilyMeasureFont,
                        fontSize = 20.sp,
                    ),
                constraints = Constraints.fixed(400, 400),
            )

        val bitmap = draw { drawText(textLayoutResultOpaque, alpha = 0.5f) }
        val bitmap2 = draw { drawText(textLayoutResultHalfOpaque) }

        assertThat(bitmap).isEqualToBitmap(bitmap2)
    }

    @Test
    fun drawTextLayout_shouldChangeBrush() {
        val rbBrush = Brush.radialGradient(listOf(Color.Red, Color.Blue))
        val gyBrush = Brush.radialGradient(listOf(Color.Green, Color.Yellow))
        val measurer = textMeasurer()
        val textLayoutResultRB =
            measurer.measure(
                text = longText,
                style =
                    TextStyle(
                        brush = rbBrush,
                        fontFamily = fontFamilyMeasureFont,
                        fontSize = 20.sp,
                    ),
                constraints = Constraints.fixed(400, 400),
            )

        val textLayoutResultGY =
            measurer.measure(
                text = longText,
                style =
                    TextStyle(
                        brush = gyBrush,
                        fontFamily = fontFamilyMeasureFont,
                        fontSize = 20.sp,
                    ),
                constraints = Constraints.fixed(400, 400),
            )

        val bitmap = draw { drawText(textLayoutResultRB, brush = gyBrush) }
        val bitmap2 = draw { drawText(textLayoutResultGY) }

        assertThat(bitmap).isEqualToBitmap(bitmap2)
    }

    @Test
    fun drawTextLayout_shouldChangeAlphaForBrush() {
        val rbBrush = Brush.radialGradient(listOf(Color.Red, Color.Blue))
        val measurer = textMeasurer()
        val textLayoutResultOpaque =
            measurer.measure(
                text = longText,
                style =
                    TextStyle(
                        brush = rbBrush,
                        alpha = 1f,
                        fontFamily = fontFamilyMeasureFont,
                        fontSize = 20.sp,
                    ),
                constraints = Constraints.fixed(400, 400),
            )

        val textLayoutResultHalfOpaque =
            measurer.measure(
                text = longText,
                style =
                    TextStyle(
                        brush = rbBrush,
                        alpha = 0.5f,
                        fontFamily = fontFamilyMeasureFont,
                        fontSize = 20.sp,
                    ),
                constraints = Constraints.fixed(400, 400),
            )

        val bitmap = draw { drawText(textLayoutResultOpaque, alpha = 0.5f) }
        val bitmap2 = draw { drawText(textLayoutResultHalfOpaque) }

        assertThat(bitmap).isEqualToBitmap(bitmap2)
    }

    @Test
    fun drawTextLayout_shouldChangeDrawStyle() {
        val fillDrawStyle = Fill
        val strokeDrawStyle = Stroke(8f, cap = StrokeCap.Round)
        val measurer = textMeasurer()
        val textLayoutResultFill =
            measurer.measure(
                text = longText,
                style =
                    TextStyle(
                        drawStyle = fillDrawStyle,
                        fontFamily = fontFamilyMeasureFont,
                        fontSize = 20.sp,
                    ),
                constraints = Constraints(maxWidth = 400, maxHeight = 400),
            )

        val textLayoutResultStroke =
            measurer.measure(
                text = longText,
                style =
                    TextStyle(
                        drawStyle = strokeDrawStyle,
                        fontFamily = fontFamilyMeasureFont,
                        fontSize = 20.sp,
                    ),
                constraints = Constraints(maxWidth = 400, maxHeight = 400),
            )

        val bitmap = draw { drawText(textLayoutResultFill, drawStyle = strokeDrawStyle) }
        val bitmap2 = draw { drawText(textLayoutResultStroke) }

        assertThat(bitmap).isEqualToBitmap(bitmap2)
    }

    @Test
    fun drawTextLayout_shaderBrush_doesNotOverrideSpanStyleColor() {
        val measurer = textMeasurer()
        val blueGradient = Brush.linearGradient(listOf(Color.Blue, Color.Blue))
        val textWithRedSpan = buildAnnotatedString {
            withStyle(SpanStyle(color = Color.Red)) { append("Hello") }
        }
        val spannedLayout =
            measurer.measure(
                text = textWithRedSpan,
                style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 24.sp),
                constraints = Constraints(maxWidth = 300, maxHeight = 100),
            )
        val plainLayout =
            measurer.measure(
                text = AnnotatedString("Hello"),
                style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 24.sp),
                constraints = Constraints(maxWidth = 300, maxHeight = 100),
            )

        val actual = draw(300f, 100f) { drawText(spannedLayout, brush = blueGradient) }
        val expectedRed = draw(300f, 100f) { drawText(plainLayout, color = Color.Red) }
        val expectedBlue = draw(300f, 100f) { drawText(plainLayout, color = Color.Blue) }

        assertThat(actual).isEqualToBitmap(expectedRed)
        assertThat(actual).isNotEqualToBitmap(expectedBlue)
    }

    @Test
    fun drawTextLayout_innerSpanStyleColor_overridesOuterShaderBrushSpan() {
        val measurer = textMeasurer()
        val blueGradient = Brush.linearGradient(listOf(Color.Blue, Color.Blue))
        val nestedText = buildAnnotatedString {
            withStyle(SpanStyle(brush = blueGradient)) {
                withStyle(SpanStyle(color = Color.Red)) { append("Hello") }
            }
        }
        val nestedLayout =
            measurer.measure(
                text = nestedText,
                style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 24.sp),
                constraints = Constraints(maxWidth = 300, maxHeight = 100),
            )
        val plainLayout =
            measurer.measure(
                text = AnnotatedString("Hello"),
                style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 24.sp),
                constraints = Constraints(maxWidth = 300, maxHeight = 100),
            )

        val actual = draw(300f, 100f) { drawText(nestedLayout) }
        val expectedRed = draw(300f, 100f) { drawText(plainLayout, color = Color.Red) }

        assertThat(actual).isEqualToBitmap(expectedRed)
    }

    @Test
    fun textMeasurerDraw_isConstrainedTo_canvasSizeByDefault() {
        val measurer = textMeasurer()
        // coerceIn the width, height is ignored
        val textLayoutResult =
            measurer.measure(
                text = longText,
                style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 20.sp),
                constraints = Constraints.fixed(200, 4000),
            )

        val bitmap = draw(200f, 4000f) { drawText(textLayoutResult) }
        val bitmap2 =
            draw(200f, 4000f) {
                drawText(
                    measurer,
                    longText,
                    style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 20.sp),
                )
            }

        assertThat(bitmap).isEqualToBitmap(bitmap2)
    }

    @Test
    fun textMeasurerDraw_usesCanvasDensity_ByDefault() {
        val measurer = textMeasurer()
        // coerceIn the width, height is ignored
        val textLayoutResult =
            measurer.measure(
                text = longText,
                style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 20.sp),
                density = Density(4f),
                constraints = Constraints.fixed(1000, 1000),
            )

        val bitmap = draw { drawText(textLayoutResult) }

        defaultDensity = Density(4f)
        val bitmap2 = draw {
            drawText(
                measurer,
                longText,
                style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 20.sp),
            )
        }

        assertThat(bitmap).isEqualToBitmap(bitmap2)
    }

    @Test
    fun drawTextClipsTheContent_ifOverflowIsClip() {
        val measurer = textMeasurer()
        // coerceIn the width, height is ignored
        val textLayoutResult =
            measurer.measure(
                text = longText,
                style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 14.sp),
                softWrap = false,
                overflow = TextOverflow.Clip,
                constraints = Constraints.fixed(200, 200),
            )

        val bitmap = draw(400f, 200f) { drawText(textLayoutResult) }
        val croppedBitmap = Bitmap.createBitmap(bitmap, 200, 0, 200, 200)

        // cropped part should be empty
        assertThat(croppedBitmap)
            .isEqualToBitmap(Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888))
    }

    @Test
    fun drawTextClipsTheContent_ifOverflowIsEllipsis_ifLessThanOneLineFits() {
        val measurer = textMeasurer()
        with(defaultDensity) {
            val fontSize = 20.sp
            val height = fontSize.toPx().ceilToInt() / 2
            val textLayoutResult =
                measurer.measure(
                    text = longText,
                    style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = fontSize),
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    constraints = Constraints.fixed(200, height),
                )

            val bitmap = draw(200f, 200f) { drawText(textLayoutResult) }
            val croppedBitmap = Bitmap.createBitmap(bitmap, 0, height, 200, 200 - height)

            // cropped part should be empty
            assertThat(croppedBitmap)
                .isEqualToBitmap(Bitmap.createBitmap(200, 200 - height, Bitmap.Config.ARGB_8888))
        }
    }

    @Test
    fun drawTextDoesNotClipTheContent_ifOverflowIsVisible() {
        val measurer = textMeasurer()
        // coerceIn the width, height is ignored
        val textLayoutResult =
            measurer.measure(
                text = longText,
                style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 14.sp),
                softWrap = false,
                overflow = TextOverflow.Clip,
                constraints = Constraints.fixed(400, 200),
            )

        val textLayoutResultNoClip =
            measurer.measure(
                text = longText,
                style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 14.sp),
                softWrap = false,
                overflow = TextOverflow.Visible,
                constraints = Constraints.fixed(200, 200),
            )

        val bitmap = draw(400f, 200f) { drawText(textLayoutResult) }

        val bitmapNoClip = draw(400f, 200f) { drawText(textLayoutResultNoClip) }

        // cropped part should be empty
        assertThat(bitmap).isEqualToBitmap(bitmapNoClip)
    }

    private fun textMeasurer(
        fontFamilyResolver: FontFamily.Resolver = this.fontFamilyResolver,
        defaultLocaleList: LocaleList = this.defaultLocaleList,
        density: Density = this.defaultDensity,
        layoutDirection: LayoutDirection = this.layoutDirection,
        cacheSize: Int = 0,
    ): TextMeasurer =
        TextMeasurer(fontFamilyResolver, defaultLocaleList, density, layoutDirection, cacheSize)

    fun draw(
        bitmapWidth: Float = 1000f,
        bitmapHeight: Float = 1000f,
        canvasWidth: Float = bitmapWidth,
        canvasHeight: Float = bitmapHeight,
        drawScope: CanvasDrawScope = CanvasDrawScope(),
        block: DrawScope.() -> Unit,
    ): Bitmap {
        val size = Size(bitmapWidth, bitmapHeight)
        val bitmap =
            Bitmap.createBitmap(
                size.width.toIntPx(),
                size.height.toIntPx(),
                Bitmap.Config.ARGB_8888,
            )
        val canvas = Canvas(bitmap.asImageBitmap())
        drawScope.draw(
            defaultDensity,
            layoutDirection,
            canvas,
            Size(canvasWidth, canvasHeight),
            block,
        )
        return bitmap
    }

    @Test // regression test b/274849941
    fun drawTextString_sizeUnspecified_topLeftOutsideCanvas_shouldNotCrash() {
        val measurer = textMeasurer()
        draw(100f, 100f, 100f, 100f) {
            drawText(
                measurer,
                text = "Hello",
                style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 12.sp),
                topLeft = Offset(200f, 50f), // x is outside
                size = Size.Unspecified,
            )
        }

        draw(100f, 100f, 100f, 100f) {
            drawText(
                measurer,
                text = "Hello",
                style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 12.sp),
                topLeft = Offset(50f, 200f), // y is outside
                size = Size.Unspecified,
            )
        }

        draw(100f, 100f, 100f, 100f) {
            drawText(
                measurer,
                text = "Hello",
                style = TextStyle(fontFamily = fontFamilyMeasureFont, fontSize = 12.sp),
                topLeft = Offset(200f, 200f), // x and y are outside
                size = Size.Unspecified,
            )
        }
        // No assertion needed, the test pass if no exception is thrown.
    }
}
