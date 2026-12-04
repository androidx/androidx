/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.text.vertical

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Paint.FontMetricsInt
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.BackgroundColorSpan
import android.text.style.CharacterStyle
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.UnderlineSpan
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.text.vertical.PixelTestUtils.INVISIBLE_STRING
import androidx.text.vertical.ResolvedOrientation.Rotate
import androidx.text.vertical.ResolvedOrientation.TateChuYoko
import androidx.text.vertical.ResolvedOrientation.Upright
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlin.math.ceil
import kotlin.math.floor
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SmallTest
class LayoutRunTest {
    private val PREFIX = "PREFIX_PREFIX_PREFIX"
    private val SUFFIX = "SUFFIX_SUFFIX_SUFFIX"
    private val JAPANESE_TEXT = "あいうえお"
    private val LATIN_TEXT = "abcde"

    private val TEXT = PREFIX + LATIN_TEXT + JAPANESE_TEXT + SUFFIX
    private val LATIN_START = PREFIX.length
    private val LATIN_END = LATIN_START + LATIN_TEXT.length
    private val JAPANESE_START = LATIN_END
    private val JAPANESE_END = JAPANESE_START + JAPANESE_TEXT.length

    private val ONE_EM = 10f // make 1em = 10px
    private val HALF_EM = ONE_EM / 2

    private val PAINT = TextPaint().apply { textSize = ONE_EM }

    private var canvasBitmap: Bitmap? = null

    @After
    fun recycleCanvasBitmap() {
        canvasBitmap?.recycle()
        canvasBitmap = null
    }

    private fun getVerticalAdvance(text: String): Float = PAINT.measureTextVertical(text)

    private fun getHorizontalAdvance(text: String): Float = PAINT.measureText(text)

    private fun getHorizontalLineHeight(text: String): Float {
        val fm = FontMetricsInt()
        PAINT.getFontMetricsIntCompat(text, 0, text.length, 0, text.length, false, fm)
        return (fm.descent - fm.ascent).toFloat()
    }

    private fun createLayoutRun(
        text: CharSequence,
        start: Int,
        end: Int,
        orientation: ResolvedOrientation,
    ) = createLayoutRun(text, start, end, PAINT, orientation)

    private data class DrawRectCall(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val color: Int,
    )

    private class MockCanvas(
        val drawTextCallback: (CharSequence, Int, Int, Paint) -> Unit = { _, _, _, _ -> }
    ) : Canvas() {
        val drawnRects = mutableListOf<DrawRectCall>()

        override fun drawRect(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            paint: Paint,
        ) {
            super.drawRect(left, top, right, bottom, paint)
            drawnRects.add(DrawRectCall(left, top, right, bottom, paint.color))
        }

        override fun drawText(
            text: CharSequence,
            start: Int,
            end: Int,
            x: Float,
            y: Float,
            paint: Paint,
        ) {
            super.drawText(text, start, end, x, y, paint)
            drawTextCallback(text, start, end, paint)
        }
    }

    @Test
    fun layoutRun_UprightSingleStyleLatin() {
        createLayoutRun(TEXT, LATIN_START, LATIN_END, Upright).run {
            assertThat(start).isEqualTo(LATIN_START)
            assertThat(end).isEqualTo(LATIN_END)
            assertThat(width).isEqualTo(ONE_EM) // width is 1em.
            assertThat(height).isEqualTo(getVerticalAdvance(LATIN_TEXT))
            assertThat(leftSideOffset).isEqualTo(-HALF_EM) // leftSide is half of 1em
            assertThat(rightSideOffset).isEqualTo(HALF_EM) // rightSide is half of 1em

            val usesVerticalTextFlag = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA
            val ranges = mutableListOf<Pair<Int, Int>>()
            draw(
                MockCanvas { text, start, end, paint ->
                    assertThat(text).isEqualTo(TEXT)
                    assertThat(paint.hasVerticalTextFlag()).isEqualTo(usesVerticalTextFlag)
                    ranges += start to end
                },
                0f,
                0f,
                PAINT,
            )
            if (usesVerticalTextFlag) {
                assertThat(ranges).containsExactly(LATIN_START to LATIN_END)
            } else {
                assertThat(ranges)
                    .containsExactlyElementsIn((LATIN_START until LATIN_END).map { it to it + 1 })
                    .inOrder()
            }
        }
    }

    @Test
    fun layoutRun_UprightSingleStyleJapanese() {
        createLayoutRun(TEXT, JAPANESE_START, JAPANESE_END, Upright).run {
            assertThat(start).isEqualTo(JAPANESE_START)
            assertThat(end).isEqualTo(JAPANESE_END)
            assertThat(width).isEqualTo(ONE_EM) // width is 1em.
            assertThat(height).isEqualTo(getVerticalAdvance(JAPANESE_TEXT))
            assertThat(leftSideOffset).isEqualTo(-HALF_EM) // leftSide is half of 1em
            assertThat(rightSideOffset).isEqualTo(HALF_EM) // rightSide is half of 1em

            val usesVerticalTextFlag = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA
            val ranges = mutableListOf<Pair<Int, Int>>()
            draw(
                MockCanvas { text, start, end, paint ->
                    assertThat(text).isEqualTo(TEXT)
                    assertThat(paint.hasVerticalTextFlag()).isEqualTo(usesVerticalTextFlag)
                    ranges += start to end
                },
                0f,
                0f,
                PAINT,
            )
            if (usesVerticalTextFlag) {
                assertThat(ranges).containsExactly(JAPANESE_START to JAPANESE_END)
            } else {
                assertThat(ranges)
                    .containsExactlyElementsIn(
                        (JAPANESE_START until JAPANESE_END).map { it to it + 1 }
                    )
                    .inOrder()
            }
        }
    }

    @Test
    fun layoutRun_RotateSingleStyleLatin() {
        createLayoutRun(TEXT, LATIN_START, LATIN_END, Rotate).run {
            assertThat(start).isEqualTo(LATIN_START)
            assertThat(end).isEqualTo(LATIN_END)
            assertThat(width).isEqualTo(ONE_EM) // width is 1em.
            assertThat(height).isEqualTo(getHorizontalAdvance(LATIN_TEXT))
            assertThat(leftSideOffset).isEqualTo(-HALF_EM) // leftSide is half of 1em
            assertThat(rightSideOffset).isEqualTo(HALF_EM) // rightSide is half of 1em

            draw(
                MockCanvas { text, start, end, paint ->
                    assertThat(text).isEqualTo(TEXT)
                    assertThat(start).isEqualTo(LATIN_START)
                    assertThat(end).isEqualTo(LATIN_END)
                    assertThat(paint.hasVerticalTextFlag()).isFalse()
                },
                0f,
                0f,
                PAINT,
            )
        }
    }

    @Test
    fun layoutRun_RotateSingleStyleJapanese() {
        createLayoutRun(TEXT, JAPANESE_START, JAPANESE_END, Rotate).run {
            assertThat(start).isEqualTo(JAPANESE_START)
            assertThat(end).isEqualTo(JAPANESE_END)
            assertThat(width).isEqualTo(ONE_EM) // width is 1em.
            assertThat(height).isEqualTo(getHorizontalAdvance(JAPANESE_TEXT))
            assertThat(leftSideOffset).isEqualTo(-HALF_EM) // leftSide is half of 1em
            assertThat(rightSideOffset).isEqualTo(HALF_EM) // rightSide is half of 1em

            draw(
                MockCanvas { text, start, end, paint ->
                    assertThat(text).isEqualTo(TEXT)
                    assertThat(start).isEqualTo(JAPANESE_START)
                    assertThat(end).isEqualTo(JAPANESE_END)
                    assertThat(paint.hasVerticalTextFlag()).isFalse()
                },
                0f,
                0f,
                PAINT,
            )
        }
    }

    @Test
    fun layoutRun_TateChuYokoSingleStyleLatinCanFitInto1em() {
        createLayoutRun(TEXT, LATIN_START, LATIN_START + 1, TateChuYoko).run {
            assertThat(start).isEqualTo(LATIN_START)
            assertThat(end).isEqualTo(LATIN_START + 1)
            assertThat(width).isEqualTo(ONE_EM) // width is 1em.
            assertThat(height).isEqualTo(getHorizontalLineHeight(LATIN_TEXT))
            assertThat(leftSideOffset).isEqualTo(-HALF_EM) // leftSide is half of 1em
            assertThat(rightSideOffset).isEqualTo(HALF_EM) // rightSide is half of 1em

            draw(
                MockCanvas { text, start, end, paint ->
                    assertThat(text).isEqualTo(TEXT)
                    assertThat(start).isEqualTo(LATIN_START)
                    assertThat(end).isEqualTo(LATIN_START + 1)
                    assertThat(paint.hasVerticalTextFlag()).isFalse()
                    assertThat(paint.textScaleX).isEqualTo(1f)
                },
                0f,
                0f,
                PAINT,
            )
        }
    }

    @Test
    fun layoutRun_TateChuYokoSingleStyleJapaneseCanFitInto1em() {
        createLayoutRun(TEXT, JAPANESE_START, JAPANESE_START + 1, TateChuYoko).run {
            assertThat(start).isEqualTo(JAPANESE_START)
            assertThat(end).isEqualTo(JAPANESE_START + 1)
            assertThat(width).isEqualTo(ONE_EM) // width is 1em.
            assertThat(height).isEqualTo(getHorizontalLineHeight(JAPANESE_TEXT))
            assertThat(leftSideOffset).isEqualTo(-HALF_EM) // leftSide is half of 1em
            assertThat(rightSideOffset).isEqualTo(HALF_EM) // rightSide is half of 1em

            draw(
                MockCanvas { text, start, end, paint ->
                    assertThat(text).isEqualTo(TEXT)
                    assertThat(start).isEqualTo(JAPANESE_START)
                    assertThat(end).isEqualTo(JAPANESE_START + 1)
                    assertThat(paint.hasVerticalTextFlag()).isFalse()
                    assertThat(paint.textScaleX).isEqualTo(1f)
                },
                0f,
                0f,
                PAINT,
            )
        }
    }

    @Test
    fun layoutRun_TateChuYokoSingleStyleLatinStretch() {
        createLayoutRun(TEXT, LATIN_START, LATIN_START + 4, TateChuYoko).run {
            assertThat(start).isEqualTo(LATIN_START)
            assertThat(end).isEqualTo(LATIN_START + 4)
            assertThat(width).isEqualTo(ONE_EM * 1.1f) // allocate 1.1em for stretched text
            assertThat(height).isEqualTo(getHorizontalLineHeight(LATIN_TEXT))
            assertThat(leftSideOffset).isEqualTo(-HALF_EM * 1.1f) // leftSide is half of 1.1em
            assertThat(rightSideOffset).isEqualTo(HALF_EM * 1.1f) // rightSide is half of 1.1em

            draw(
                MockCanvas { text, start, end, paint ->
                    assertThat(text).isEqualTo(TEXT)
                    assertThat(start).isEqualTo(LATIN_START)
                    assertThat(end).isEqualTo(LATIN_START + 4)
                    assertThat(paint.hasVerticalTextFlag()).isFalse()
                    assertThat(paint.textScaleX).isNotEqualTo(1f)
                },
                0f,
                0f,
                PAINT,
            )
        }
    }

    @Test
    fun layoutRun_TateChuYokoSingleStyleJapaneseStretch() {
        createLayoutRun(TEXT, JAPANESE_START, JAPANESE_START + 4, TateChuYoko).run {
            assertThat(start).isEqualTo(JAPANESE_START)
            assertThat(end).isEqualTo(JAPANESE_START + 4)
            assertThat(width).isEqualTo(ONE_EM * 1.1f) // allocate 1.1em for stretched text
            assertThat(height).isEqualTo(getHorizontalLineHeight(JAPANESE_TEXT))
            assertThat(leftSideOffset).isEqualTo(-HALF_EM * 1.1f) // leftSide is half of 1.1em
            assertThat(rightSideOffset).isEqualTo(HALF_EM * 1.1f) // rightSide is half of 1.1em

            draw(
                MockCanvas { text, start, end, paint ->
                    assertThat(text).isEqualTo(TEXT)
                    assertThat(start).isEqualTo(JAPANESE_START)
                    assertThat(end).isEqualTo(JAPANESE_START + 4)
                    assertThat(paint.hasVerticalTextFlag()).isFalse()
                    assertThat(paint.textScaleX).isNotEqualTo(1f)
                },
                0f,
                0f,
                PAINT,
            )
        }
    }

    @Test
    fun layoutRun_UprightPlainString_honorsBasePaintBgColor() {
        val bgPaint = bgTextPaint()
        val run = createLayoutRun(JAPANESE_TEXT, 0, JAPANESE_TEXT.length, bgPaint, Upright)
        assertRunDrawsBackground(run, bgPaint)
    }

    @Test
    fun layoutRun_RotatePlainString_honorsBasePaintBgColor() {
        val bgPaint = bgTextPaint()
        val run = createLayoutRun(LATIN_TEXT, 0, LATIN_TEXT.length, bgPaint, Rotate)
        assertRunDrawsBackground(run, bgPaint)
    }

    @Test
    fun rubyLayoutRun_plainStringRubyAnnotation_honorsBasePaintBgColor() {
        val bgPaint = bgTextPaint()
        val run = RubyLayoutRun("漢字", 0, 2, TextOrientation.Mixed, bgPaint, RubySpan("かな"))
        val bitmap =
            Bitmap.createBitmap(160, ceil(run.height).toInt() + 40, Bitmap.Config.ARGB_8888)
        canvasBitmap = bitmap
        val canvas = Canvas(bitmap).apply { drawColor(Color.WHITE) }

        run.draw(canvas, ORIGIN_X, ORIGIN_Y, bgPaint)

        // Check specifically inside the ruby annotation column to the right of the 1em body column.
        val rubyLeft = ceil(ORIGIN_X + bgPaint.textSize * 0.5f).toInt() + 1
        val rubyRight = floor(ORIGIN_X + run.rightSideOffset).toInt()
        val top = ORIGIN_Y.toInt()
        val bottom = ceil(ORIGIN_Y + run.height).toInt()
        assertWithMessage(
                "Expected Color.YELLOW pixel in [%s, %s) x [%s, %s)",
                rubyLeft,
                rubyRight,
                top,
                bottom,
            )
            .that(bitmap.hasPixelWithColor(Color.YELLOW, rubyLeft, top, rubyRight, bottom))
            .isTrue()
    }

    @Test
    fun uprightLayoutRun_multiStyleRuns_drawsBackgroundWithinRunHeight() {
        val text =
            SpannableString("あい").apply {
                setSpan(BackgroundColorSpan(Color.RED), 0, 1, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
                setSpan(BackgroundColorSpan(Color.BLUE), 1, 2, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
                setSpan(RelativeSizeSpan(2f), 1, 2, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
            }
        val run = createLayoutRun(text, 0, text.length, PAINT, Upright)
        val canvas = MockCanvas()
        run.draw(canvas, ORIGIN_X, ORIGIN_Y, PAINT)

        val run1Height = PAINT.measureTextVertical("あ")
        val run2Paint = TextPaint(PAINT).apply { textSize = PAINT.textSize * 2f }
        val run2Height = run2Paint.measureTextVertical("い")
        assertThat(canvas.drawnRects)
            .containsExactly(
                DrawRectCall(
                    left = ORIGIN_X + run.leftSideOffset,
                    top = ORIGIN_Y,
                    right = ORIGIN_X + run.rightSideOffset,
                    bottom = ORIGIN_Y + run1Height,
                    color = Color.RED,
                ),
                DrawRectCall(
                    left = ORIGIN_X + run.leftSideOffset,
                    top = ORIGIN_Y + run1Height,
                    right = ORIGIN_X + run.rightSideOffset,
                    bottom = ORIGIN_Y + run1Height + run2Height,
                    color = Color.BLUE,
                ),
            )
            .inOrder()
    }

    @Test
    fun uprightLayoutRun_mixedEmphasisPositions_drawsBackgroundOnlyOnEmphasisSide() {
        val text =
            SpannableString("あい").apply {
                setSpan(
                    EmphasisSpan(EmphasisStyle.Dot, isFilled = true, AnnotationPosition.After),
                    0,
                    1,
                    Spanned.SPAN_INCLUSIVE_EXCLUSIVE,
                )
                setSpan(
                    EmphasisSpan(EmphasisStyle.Dot, isFilled = true, AnnotationPosition.Before),
                    1,
                    2,
                    Spanned.SPAN_INCLUSIVE_EXCLUSIVE,
                )
            }
        val bgPaint = bgTextPaint()
        val run = createLayoutRun(text, 0, text.length, bgPaint, Upright)
        val canvas = MockCanvas()
        run.draw(canvas, ORIGIN_X, ORIGIN_Y, bgPaint)

        val run1Height = bgPaint.measureTextVertical("あ")
        val run2Height = bgPaint.measureTextVertical("い")
        val em = bgPaint.textSize
        assertThat(canvas.drawnRects)
            .containsExactly(
                DrawRectCall(
                    left = ORIGIN_X - em,
                    top = ORIGIN_Y,
                    right = ORIGIN_X + em * 0.5f,
                    bottom = ORIGIN_Y + run1Height,
                    color = Color.YELLOW,
                ),
                DrawRectCall(
                    left = ORIGIN_X - em * 0.5f,
                    top = ORIGIN_Y + run1Height,
                    right = ORIGIN_X + em,
                    bottom = ORIGIN_Y + run1Height + run2Height,
                    color = Color.YELLOW,
                ),
            )
            .inOrder()
    }

    private fun assertRunDrawsBackground(run: LayoutRun, bgPaint: TextPaint) {
        val bitmap =
            Bitmap.createBitmap(120, ceil(run.height).toInt() + 40, Bitmap.Config.ARGB_8888)
        canvasBitmap = bitmap
        val canvas = Canvas(bitmap).apply { drawColor(Color.WHITE) }

        run.draw(canvas, ORIGIN_X, ORIGIN_Y, bgPaint)

        val left = floor(ORIGIN_X + run.leftSideOffset).toInt()
        val top = ORIGIN_Y.toInt()
        val right = ceil(ORIGIN_X + run.rightSideOffset).toInt()
        val bottom = ceil(ORIGIN_Y + run.height).toInt()
        assertWithMessage(
                "Expected Color.YELLOW pixel in [%s, %s) x [%s, %s)",
                left,
                right,
                top,
                bottom,
            )
            .that(bitmap.hasPixelWithColor(Color.YELLOW, left, top, right, bottom))
            .isTrue()
    }

    @Test
    fun uprightLayoutRun_underlineSpan_drawsVerticalLineAlongRightEdge() {
        val paint =
            TextPaint().apply {
                textSize = DECO_TEXT_SIZE
                color = Color.RED
            }
        val strokeSpan =
            object : CharacterStyle() {
                override fun updateDrawState(tp: TextPaint) {
                    tp.style = Paint.Style.STROKE
                    tp.strokeWidth = 1f
                }
            }
        val text =
            SpannableString(INVISIBLE_STRING).apply {
                setSpan(UnderlineSpan(), 0, length, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
                setSpan(strokeSpan, 0, length, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
            }
        val run = createLayoutRun(text, 0, text.length, paint, Upright)
        val bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        canvasBitmap = bitmap
        run.draw(Canvas(bitmap), DECO_ORIGIN_X, DECO_ORIGIN_Y, paint)

        val rightEdgeX = (DECO_ORIGIN_X + DECO_TEXT_SIZE * 0.5f).toInt() - 1
        val negativeBandX = (DECO_ORIGIN_X - DECO_TEXT_SIZE * 0.3f).toInt()
        val top = DECO_ORIGIN_Y.toInt()
        val bottom = (DECO_ORIGIN_Y + run.height).toInt()
        assertThat(bitmap.columnCoverage(rightEdgeX, top, bottom)).isAtLeast(0.9f)
        assertThat(bitmap.columnCoverage(negativeBandX, top, bottom)).isEqualTo(0f)
    }

    @Test
    fun uprightLayoutRun_strikethroughSpan_drawsVerticalLineAlongCenter() {
        val paint =
            TextPaint().apply {
                textSize = DECO_TEXT_SIZE
                color = Color.RED
            }
        val text =
            SpannableString(INVISIBLE_STRING).apply {
                setSpan(StrikethroughSpan(), 0, length, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
            }
        val run = createLayoutRun(text, 0, text.length, paint, Upright)
        val bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        canvasBitmap = bitmap
        run.draw(Canvas(bitmap), DECO_ORIGIN_X, DECO_ORIGIN_Y, paint)

        val centerX = DECO_ORIGIN_X.toInt()
        val negativeBandX = (DECO_ORIGIN_X - DECO_TEXT_SIZE * 0.3f).toInt()
        val top = DECO_ORIGIN_Y.toInt()
        val bottom = (DECO_ORIGIN_Y + run.height).toInt()
        assertThat(bitmap.columnCoverage(centerX, top, bottom)).isAtLeast(0.9f)
        assertThat(bitmap.columnCoverage(negativeBandX, top, bottom)).isEqualTo(0f)
    }

    @Test
    fun uprightLayoutRun_partialRangeSpans_drawsBarsOnlyWithinStyledRun() {
        val paint =
            TextPaint().apply {
                textSize = DECO_TEXT_SIZE
                color = Color.RED
            }
        val text =
            SpannableString(INVISIBLE_STRING).apply {
                setSpan(UnderlineSpan(), 0, 1, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
                setSpan(StrikethroughSpan(), 0, 1, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
            }
        val run = createLayoutRun(text, 0, text.length, paint, Upright)
        val bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        canvasBitmap = bitmap
        run.draw(Canvas(bitmap), DECO_ORIGIN_X, DECO_ORIGIN_Y, paint)

        val rightEdgeX = (DECO_ORIGIN_X + DECO_TEXT_SIZE * 0.5f).toInt() - 1
        val centerX = DECO_ORIGIN_X.toInt()
        val top = DECO_ORIGIN_Y.toInt()
        val mid = (DECO_ORIGIN_Y + run.height * 0.5f).toInt()
        val bottom = (DECO_ORIGIN_Y + run.height).toInt()
        assertThat(bitmap.columnCoverage(rightEdgeX, top, mid)).isAtLeast(0.9f)
        assertThat(bitmap.columnCoverage(centerX, top, mid)).isAtLeast(0.9f)
        assertThat(bitmap.columnCoverage(rightEdgeX, mid + 2, bottom)).isEqualTo(0f)
        assertThat(bitmap.columnCoverage(centerX, mid + 2, bottom)).isEqualTo(0f)
    }

    @Test
    fun uprightLayoutRun_underlinePaint_restoresPaintFlagsAfterDraw() {
        val paint =
            TextPaint().apply {
                textSize = DECO_TEXT_SIZE
                color = Color.RED
                isUnderlineText = true
                isStrikeThruText = true
                style = Paint.Style.STROKE
                strokeWidth = 1f
            }
        val text = INVISIBLE_STRING
        val run = createLayoutRun(text, 0, text.length, paint, Upright)
        val bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        canvasBitmap = bitmap
        run.draw(Canvas(bitmap), DECO_ORIGIN_X, DECO_ORIGIN_Y, paint)

        assertThat(paint.isUnderlineText).isTrue()
        assertThat(paint.isStrikeThruText).isTrue()
        assertThat(paint.style).isEqualTo(Paint.Style.STROKE)
        val rightEdgeX = (DECO_ORIGIN_X + DECO_TEXT_SIZE * 0.5f).toInt() - 1
        val centerX = DECO_ORIGIN_X.toInt()
        val negativeBandX = (DECO_ORIGIN_X - DECO_TEXT_SIZE * 0.3f).toInt()
        val top = DECO_ORIGIN_Y.toInt()
        val bottom = (DECO_ORIGIN_Y + run.height).toInt()
        assertThat(bitmap.columnCoverage(rightEdgeX, top, bottom)).isAtLeast(0.9f)
        assertThat(bitmap.columnCoverage(centerX, top, bottom)).isAtLeast(0.9f)
        assertThat(bitmap.columnCoverage(negativeBandX, top, bottom)).isEqualTo(0f)
    }
}

/** Large enough that glyph strokes cannot cover every pixel of the background rectangle. */
private const val BG_TEXT_SIZE = 40f
private const val ORIGIN_X = 60f
private const val ORIGIN_Y = 10f
private const val DECO_TEXT_SIZE = 40f
private const val DECO_ORIGIN_X = 100f
private const val DECO_ORIGIN_Y = 20f

private fun bgTextPaint(): TextPaint =
    TextPaint().apply {
        textSize = BG_TEXT_SIZE
        color = Color.BLACK
        bgColor = Color.YELLOW
    }

private fun Paint.hasVerticalTextFlag() =
    (flags and Paint.VERTICAL_TEXT_FLAG) == Paint.VERTICAL_TEXT_FLAG

/** Returns the fraction of pixels at [x] in `[top, bottom)` with non-zero alpha. */
private fun Bitmap.columnCoverage(x: Int, top: Int, bottom: Int): Float {
    if (bottom <= top) return 0f
    var nonZeroCount = 0
    for (y in top until bottom) {
        if (Color.alpha(getPixel(x, y)) != 0) {
            nonZeroCount++
        }
    }
    return nonZeroCount.toFloat() / (bottom - top)
}

/** Returns true when any pixel in `[left, right) x [top, bottom)` equals [expectedColor]. */
private fun Bitmap.hasPixelWithColor(
    expectedColor: Int,
    left: Int,
    top: Int,
    right: Int,
    bottom: Int,
): Boolean {
    require(left in 0 until right && right <= width) {
        "Invalid horizontal range [$left, $right) for bitmap width $width"
    }
    require(top in 0 until bottom && bottom <= height) {
        "Invalid vertical range [$top, $bottom) for bitmap height $height"
    }
    for (y in top until bottom) {
        for (x in left until right) {
            if (getPixel(x, y) == expectedColor) {
                return true
            }
        }
    }
    return false
}
