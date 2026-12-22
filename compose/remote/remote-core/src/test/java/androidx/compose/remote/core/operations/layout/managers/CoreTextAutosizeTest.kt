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

package androidx.compose.remote.core.operations.layout.managers

import androidx.compose.remote.core.PaintContext
import androidx.compose.remote.core.RcPlatformServices
import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.measure.MeasurePass
import androidx.compose.remote.core.operations.layout.measure.Size
import androidx.compose.remote.core.operations.paint.PaintBundle
import com.google.common.truth.Truth.assertThat
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@RunWith(JUnit4::class)
class CoreTextAutosizeTest {

    @Test
    fun testAutosizeDoesNotMutateBaseFontSizeAndPreventsInfiniteRelayout() {
        val textId = 1
        val mockPaintContext: PaintContext = mock { on { density } doReturn 1.0f }
        val mockRemoteContext: RemoteContext = mock {
            on { paintContext } doReturn mockPaintContext
            on { getText(textId) } doReturn "Hello Autosize Layout"
        }

        val baseFontSize = 14f
        val coreText =
            CoreText(
                null, // parent
                100, // componentId
                -1, // animationId
                0f,
                0f,
                200f,
                200f, // x, y, width, height
                textId,
                0xFF000000.toInt(), // color
                -1, // colorId
                baseFontSize,
                8f, // minFontSize
                100f, // maxFontSize
                0, // fontStyle
                TextStyle.DEFAULT_FONT_WEIGHT,
                -1, // fontFamilyId
                1, // textAlign
                1, // overflow
                Int.MAX_VALUE, // maxLines
                0f,
                0f,
                1f, // letterSpacing, lineHeightAdd, lineHeightMultiplier
                0,
                0,
                0, // lineBreakStrategy, hyphenationFrequency, justificationMode
                false,
                false, // underline, strikethrough
                null,
                null, // fontAxis, fontAxisValues
                true, // autosize enabled
                0, // flags
                -1, // textStyleId
            )

        // 1. Initial variable update
        coreText.updateVariables(mockRemoteContext)

        val fontSizeValueField = CoreText::class.java.getDeclaredField("mFontSizeValue")
        fontSizeValueField.isAccessible = true
        assertThat(fontSizeValueField.get(coreText)).isEqualTo(baseFontSize)

        // 2. Measure pass with autosize
        val measurePass = MeasurePass()
        val outSize = Size(0f, 0f)

        coreText.computeWrapSize(
            mockPaintContext,
            0f,
            200f,
            0f,
            200f,
            true,
            true,
            measurePass,
            outSize,
        )

        val measureFontSizeField = CoreText::class.java.getDeclaredField("mMeasureFontSize")
        measureFontSizeField.isAccessible = true
        val computedMeasureFontSize = measureFontSizeField.get(coreText) as Float

        // mFontSizeValue must remain the original base font size (not mutated to current)
        assertThat(fontSizeValueField.get(coreText)).isEqualTo(baseFontSize)
        // mMeasureFontSize should be updated to fitted size (greater than base size for 200x200
        // box)
        assertThat(computedMeasureFontSize).isGreaterThan(baseFontSize)

        // Reset mNeedsMeasure (simulating layout pass completion) before testing subsequent tick
        val needsMeasureField = Component::class.java.getDeclaredField("mNeedsMeasure")
        needsMeasureField.isAccessible = true
        needsMeasureField.set(coreText, false)

        // 3. Subsequent variable update should NOT trigger invalidateMeasure (no infinite relayout)
        coreText.updateVariables(mockRemoteContext)

        val needsMeasure = needsMeasureField.get(coreText) as Boolean
        assertThat(needsMeasure).isFalse()
    }

    @Test
    fun testAutosizeMeasuresLayoutWithComputedFontSize() {
        val textId = 1
        val mockPaintContext: PaintContext = mock { on { density } doReturn 1.0f }
        val mockRemoteContext: RemoteContext = mock {
            on { paintContext } doReturn mockPaintContext
            on { getText(textId) } doReturn "Autosize Paint Test"
        }

        val baseFontSize = 14f
        val coreText =
            CoreText(
                null,
                101,
                -1,
                0f,
                0f,
                200f,
                200f,
                textId,
                0xFF000000.toInt(),
                -1,
                baseFontSize,
                8f,
                100f,
                0,
                TextStyle.DEFAULT_FONT_WEIGHT,
                -1,
                1,
                1,
                Int.MAX_VALUE,
                0f,
                0f,
                1f,
                0,
                0,
                0,
                false,
                false,
                null,
                null,
                true,
                0,
                -1,
            )

        coreText.updateVariables(mockRemoteContext)

        val measurePass = MeasurePass()
        val outSize = Size(0f, 0f)

        coreText.computeWrapSize(
            mockPaintContext,
            0f,
            200f,
            0f,
            200f,
            true,
            true,
            measurePass,
            outSize,
        )

        val measureFontSizeField = CoreText::class.java.getDeclaredField("mMeasureFontSize")
        measureFontSizeField.isAccessible = true
        val computedMeasureFontSize = measureFontSizeField.get(coreText) as Float

        assertThat(computedMeasureFontSize).isGreaterThan(baseFontSize)
    }

    @Test
    fun testAutosizeCenteredText_calculatesCorrectPxAndTranslates() {
        val textId = 1
        val computedLayoutWidth = 100f
        val computedLayoutHeight = 40f
        val mockComputedLayout: RcPlatformServices.ComputedTextLayout = mock {
            on { width } doReturn computedLayoutWidth
            on { height } doReturn computedLayoutHeight
            on { visibleLineCount } doReturn 1
            on { isHyphenatedText } doReturn false
        }

        val mockRemoteContext: RemoteContext = mock {
            on { getText(textId) } doReturn "Centered Autosize"
        }
        val mockPaintContext: PaintContext = mock {
            on { density } doReturn 1.0f
            on { context } doReturn mockRemoteContext
            on {
                layoutComplexText(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                )
            } doReturn mockComputedLayout
        }
        whenever(mockRemoteContext.paintContext).thenReturn(mockPaintContext)

        val containerWidth = 300f
        val coreText =
            CoreText(
                null,
                102,
                -1,
                0f,
                0f,
                containerWidth,
                100f,
                textId,
                0xFF000000.toInt(),
                -1,
                14f,
                8f,
                100f,
                0,
                TextStyle.DEFAULT_FONT_WEIGHT,
                -1,
                CoreText.TEXT_ALIGN_CENTER,
                1,
                Int.MAX_VALUE,
                0f,
                0f,
                1f,
                0,
                0,
                0,
                false,
                false,
                null,
                null,
                true,
                0,
                -1,
            )

        coreText.updateVariables(mockRemoteContext)
        val measurePass = MeasurePass()
        val outSize = Size(0f, 0f)
        coreText.computeWrapSize(
            mockPaintContext,
            0f,
            containerWidth,
            0f,
            100f,
            true,
            true,
            measurePass,
            outSize,
        )

        // Text width is 100f, container width is 300f -> expected px is (300 - 100) / 2 = 100f
        coreText.paintingComponent(mockPaintContext)

        val expectedPx = (containerWidth - computedLayoutWidth) / 2f
        verify(mockPaintContext).translate(expectedPx, 0f)
        verify(mockPaintContext).drawComplexText(mockComputedLayout)
    }

    @Test
    fun testAutosizeRightAlignedText_calculatesCorrectPxAndTranslates() {
        val textId = 1
        val computedLayoutWidth = 80f
        val computedLayoutHeight = 30f
        val mockComputedLayout: RcPlatformServices.ComputedTextLayout = mock {
            on { width } doReturn computedLayoutWidth
            on { height } doReturn computedLayoutHeight
            on { visibleLineCount } doReturn 1
            on { isHyphenatedText } doReturn false
        }

        val mockRemoteContext: RemoteContext = mock {
            on { getText(textId) } doReturn "Right Autosize"
        }
        val mockPaintContext: PaintContext = mock {
            on { density } doReturn 1.0f
            on { context } doReturn mockRemoteContext
            on {
                layoutComplexText(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                )
            } doReturn mockComputedLayout
        }
        whenever(mockRemoteContext.paintContext).thenReturn(mockPaintContext)

        val containerWidth = 250f
        val coreText =
            CoreText(
                null,
                103,
                -1,
                0f,
                0f,
                containerWidth,
                100f,
                textId,
                0xFF000000.toInt(),
                -1,
                14f,
                8f,
                100f,
                0,
                TextStyle.DEFAULT_FONT_WEIGHT,
                -1,
                CoreText.TEXT_ALIGN_RIGHT,
                1,
                Int.MAX_VALUE,
                0f,
                0f,
                1f,
                0,
                0,
                0,
                false,
                false,
                null,
                null,
                true,
                0,
                -1,
            )

        coreText.updateVariables(mockRemoteContext)
        val measurePass = MeasurePass()
        val outSize = Size(0f, 0f)
        coreText.computeWrapSize(
            mockPaintContext,
            0f,
            containerWidth,
            0f,
            100f,
            true,
            true,
            measurePass,
            outSize,
        )

        // Text width is 80f, container width is 250f -> expected px is 250 - 80 = 170f
        coreText.paintingComponent(mockPaintContext)

        val expectedPx = containerWidth - computedLayoutWidth
        verify(mockPaintContext).translate(expectedPx, 0f)
        verify(mockPaintContext).drawComplexText(mockComputedLayout)
    }

    @Test
    fun testCoreTextAndTextLayout_withPackedFlags_passesMaskedAlignmentToLayoutComplexText() {
        val textId = 1
        val mockComputedLayout: RcPlatformServices.ComputedTextLayout = mock {
            on { width } doReturn 100f
            on { height } doReturn 40f
            on { visibleLineCount } doReturn 2
            on { isHyphenatedText } doReturn false
        }

        val mockRemoteContext: RemoteContext = mock {
            on { getText(textId) } doReturn "Line 1\nLine 2"
        }
        val mockPaintContext: PaintContext = mock {
            on { density } doReturn 1.0f
            on { context } doReturn mockRemoteContext
            on {
                layoutComplexText(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                )
            } doReturn mockComputedLayout
        }
        whenever(mockRemoteContext.paintContext).thenReturn(mockPaintContext)

        val packedAlignment = (1 shl 16) or CoreText.TEXT_ALIGN_CENTER
        val coreText =
            CoreText(
                null,
                104,
                -1,
                0f,
                0f,
                300f,
                100f,
                textId,
                0xFF000000.toInt(),
                -1,
                14f,
                -1f,
                -1f,
                0,
                TextStyle.DEFAULT_FONT_WEIGHT,
                -1,
                packedAlignment,
                CoreText.OVERFLOW_ELLIPSIS,
                2,
                0f,
                0f,
                1f,
                0,
                0,
                0,
                false,
                false,
                null,
                null,
                false,
                0,
                -1,
            )

        coreText.updateVariables(mockRemoteContext)
        coreText.computeWrapSize(
            mockPaintContext,
            0f,
            300f,
            0f,
            100f,
            true,
            true,
            MeasurePass(),
            Size(0f, 0f),
        )

        verify(mockPaintContext)
            .layoutComplexText(
                eq(textId),
                eq(0),
                eq(13),
                eq(CoreText.TEXT_ALIGN_CENTER),
                eq(CoreText.OVERFLOW_ELLIPSIS),
                eq(2),
                eq(300f),
                eq(100f),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
            )

        val textLayout =
            TextLayout(
                null,
                105,
                -1,
                0f,
                0f,
                300f,
                100f,
                textId,
                0xFF000000.toInt(),
                14f,
                0,
                400f,
                -1,
                packedAlignment,
                TextLayout.OVERFLOW_ELLIPSIS,
                2,
            )

        textLayout.updateVariables(mockRemoteContext)
        textLayout.computeWrapSize(
            mockPaintContext,
            0f,
            300f,
            0f,
            100f,
            true,
            true,
            MeasurePass(),
            Size(0f, 0f),
        )

        verify(mockPaintContext, times(2))
            .layoutComplexText(
                eq(textId),
                eq(0),
                eq(13),
                eq(TextLayout.TEXT_ALIGN_CENTER),
                eq(TextLayout.OVERFLOW_ELLIPSIS),
                eq(2),
                eq(300f),
                eq(100f),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
            )
    }

    private data class FinalLayoutResult(
        var maxLines: Int = -1,
        var overflow: Int = -1,
        var fontSize: Float = -1f,
        var neededLines: Int = -1,
    )

    private fun measureAutosizeWithMaxLines(
        text: String,
        minFontSize: Float,
        maxFontSize: Float,
        maxLines: Int,
        maxWidth: Float,
        maxHeight: Float,
    ): FinalLayoutResult {
        val textId = 55
        var currentFontSize = TextStyle.DEFAULT_FONT_SIZE
        val result = FinalLayoutResult()
        val mockRemoteContext: RemoteContext = mock { on { getText(textId) } doReturn text }
        val mockPaintContext: PaintContext = mock {
            on { density } doReturn 1.0f
            on { context } doReturn mockRemoteContext
        }
        whenever(mockRemoteContext.paintContext).thenReturn(mockPaintContext)
        whenever(mockPaintContext.replacePaint(any())).thenAnswer { inv ->
            val s = inv.getArgument<PaintBundle>(0).toString()
            val idx = s.lastIndexOf("TextSize(")
            if (idx >= 0) {
                s.substring(idx + 9, s.indexOf(')', idx + 9)).toFloatOrNull()?.let {
                    currentFontSize = it
                }
            }
            Unit
        }
        whenever(
                mockPaintContext.layoutComplexText(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                )
            )
            .thenAnswer { inv ->
                val overflow = inv.getArgument<Int>(4)
                val requestedMaxLines = inv.getArgument<Int>(5)
                val maxW = inv.getArgument<Float>(6)
                val maxH = inv.getArgument<Float>(7)
                val flags = inv.getArgument<Int>(16)
                val fs = currentFontSize
                val charsPerLine = max(1, floor(maxW / max(1f, fs * 0.55f)).toInt())
                val neededLines = max(1, ceil(text.length.toDouble() / charsPerLine).toInt())
                val lines = min(max(1, requestedMaxLines), neededLines)
                val width = min(maxW, if (lines == 1) text.length * fs * 0.55f else maxW)
                val height = lines * fs * 1.25f
                val visibleLines =
                    if (
                        height > maxH &&
                            overflow == CoreText.OVERFLOW_ELLIPSIS &&
                            lines >= requestedMaxLines
                    ) {
                        max(0, floor(maxH / (fs * 1.25f)).toInt())
                    } else {
                        lines
                    }
                if ((flags and PaintContext.TEXT_MEASURE_AUTOSIZE) == 0) {
                    result.maxLines = requestedMaxLines
                    result.overflow = overflow
                    result.fontSize = fs
                    result.neededLines = neededLines
                }
                object : RcPlatformServices.ComputedTextLayout {
                    override fun getWidth(): Float = width

                    override fun getHeight(): Float = height

                    override fun getVisibleLineCount(): Int = visibleLines

                    override fun isHyphenatedText(): Boolean = false
                }
            }

        val coreText =
            CoreText(
                null,
                106,
                -1,
                0f,
                0f,
                0f,
                0f,
                textId,
                0xFF000000.toInt(),
                -1,
                minFontSize,
                minFontSize,
                maxFontSize,
                0,
                TextStyle.DEFAULT_FONT_WEIGHT,
                -1,
                CoreText.TEXT_ALIGN_CENTER,
                CoreText.OVERFLOW_ELLIPSIS,
                maxLines,
                0f,
                0f,
                1f,
                0,
                0,
                0,
                false,
                false,
                null,
                null,
                true,
                0,
                -1,
            )
        coreText.updateVariables(mockRemoteContext)
        coreText.computeWrapSize(
            mockPaintContext,
            0f,
            maxWidth,
            0f,
            maxHeight,
            true,
            true,
            MeasurePass(),
            Size(0f, 0f),
        )
        return result
    }

    @Test
    fun testAutosizeRespectsMaxLinesWithUnboundedOrTallHeight_b564054337() {
        val details =
            "When is your flight to Haleiwa? To be best able to help you, I need to know the date of your flight."
        val res =
            measureAutosizeWithMaxLines(
                text = details,
                minFontSize = 28f,
                maxFontSize = 112f,
                maxLines = 7,
                maxWidth = 543f,
                maxHeight = 1100f,
            )

        assertThat(res.maxLines).isEqualTo(7)
        assertThat(res.overflow).isEqualTo(CoreText.OVERFLOW_ELLIPSIS)
        assertThat(res.neededLines).isAtMost(7)
        assertThat(res.fontSize).isAtLeast(28f)
        assertThat(res.fontSize).isLessThan(112f)
    }

    @Test
    fun testAutosizeSingleLineShrinksToFitWithinOneLine() {
        val res =
            measureAutosizeWithMaxLines(
                text = "Clarification needed right now",
                minFontSize = 8f,
                maxFontSize = 80f,
                maxLines = 1,
                maxWidth = 300f,
                maxHeight = 500f,
            )

        assertThat(res.maxLines).isEqualTo(1)
        assertThat(res.neededLines).isEqualTo(1)
        assertThat(res.fontSize).isAtLeast(8f)
        assertThat(res.fontSize).isLessThan(80f)
    }

    @Test
    fun testAutosizeClampsToMinFontSizeAndPreservesEllipsisWhenMinStillExceedsMaxLines() {
        val res =
            measureAutosizeWithMaxLines(
                text = "A".repeat(200),
                minFontSize = 12f,
                maxFontSize = 60f,
                maxLines = 2,
                maxWidth = 100f,
                maxHeight = 500f,
            )

        assertThat(res.fontSize).isWithin(0.01f).of(12f)
        assertThat(res.maxLines).isEqualTo(2)
        assertThat(res.overflow).isEqualTo(CoreText.OVERFLOW_ELLIPSIS)
    }
}
