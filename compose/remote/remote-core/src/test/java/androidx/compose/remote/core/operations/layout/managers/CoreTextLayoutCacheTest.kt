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
import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.core.operations.layout.measure.MeasurePass
import androidx.compose.remote.core.operations.layout.measure.Size
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@RunWith(JUnit4::class)
class CoreTextLayoutCacheTest {

    @Test
    fun coreText_repeatedComputeWrapSizeWithSameInputs_reusesComputedTextLayout() {
        val textId = 1
        val mockLayout: RcPlatformServices.ComputedTextLayout = mock {
            on { width } doReturn 120f
            on { height } doReturn 48f
            on { visibleLineCount } doReturn 2
            on { isHyphenatedText } doReturn false
        }
        val mockRemoteContext: RemoteContext = mock {
            on { getText(textId) } doReturn "Line 1\nLine 2"
        }
        val mockPaintContext: PaintContext = mock {
            on { density } doReturn 1.0f
            on { measureVersion } doReturn LayoutManager.COMPOSITIONAL_MEASURE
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
            } doReturn mockLayout
        }
        whenever(mockRemoteContext.paintContext).thenReturn(mockPaintContext)

        val coreText = createCoreText(textId = textId, overflow = CoreText.OVERFLOW_ELLIPSIS)
        coreText.updateVariables(mockRemoteContext)

        val size1 = Size(0f, 0f)
        val size2 = Size(0f, 0f)
        coreText.computeWrapSize(
            mockPaintContext,
            0f,
            300f,
            0f,
            200f,
            true,
            true,
            MeasurePass(),
            size1,
        )
        coreText.computeWrapSize(
            mockPaintContext,
            0f,
            300f,
            0f,
            200f,
            true,
            true,
            MeasurePass(),
            size2,
        )

        assertThat(size2.width).isEqualTo(size1.width)
        assertThat(size2.height).isEqualTo(size1.height)
        assertThat(coreText.mComputedTextLayout).isSameInstanceAs(mockLayout)
        verify(mockPaintContext, times(1))
            .layoutComplexText(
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
    }

    @Test
    fun coreText_cacheInvalidatesWhenInputsChange() {
        val textId = 1
        val colorId = 2
        val fontSizeId = 3
        val fontWeightId = 4
        var currentText = "Hello\nWorld"
        var currentColor = 0xFF000000.toInt()
        var currentFontSize = 16f
        var currentFontWeight = 400f
        var currentDensity = 1.0f

        val mockLayout: RcPlatformServices.ComputedTextLayout = mock {
            on { width } doReturn 100f
            on { height } doReturn 40f
            on { visibleLineCount } doReturn 2
            on { isHyphenatedText } doReturn false
        }
        val mockRemoteContext: RemoteContext = mock()
        whenever(mockRemoteContext.getText(textId)).thenAnswer { currentText }
        whenever(mockRemoteContext.getColor(colorId)).thenAnswer { currentColor }
        whenever(mockRemoteContext.getFloat(fontSizeId)).thenAnswer { currentFontSize }
        whenever(mockRemoteContext.getFloat(fontWeightId)).thenAnswer { currentFontWeight }
        whenever(mockRemoteContext.density).thenAnswer { currentDensity }

        val mockPaintContext: PaintContext = mock {
            on { measureVersion } doReturn LayoutManager.COMPOSITIONAL_MEASURE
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
            } doReturn mockLayout
        }
        whenever(mockPaintContext.density).thenAnswer { currentDensity }
        whenever(mockRemoteContext.paintContext).thenReturn(mockPaintContext)

        val coreText =
            createCoreText(
                textId = textId,
                colorId = colorId,
                fontSize = Utils.asNan(fontSizeId),
                fontWeight = Utils.asNan(fontWeightId),
                overflow = CoreText.OVERFLOW_ELLIPSIS,
            )

        fun measure(maxW: Float = 300f, maxH: Float = 200f) {
            coreText.updateVariables(mockRemoteContext)
            coreText.computeWrapSize(
                mockPaintContext,
                0f,
                maxW,
                0f,
                maxH,
                true,
                true,
                MeasurePass(),
                Size(0f, 0f),
            )
        }

        // 1. Initial measure
        measure()
        // Duplicate with no changes -> cached (count stays 1)
        measure()

        // 2. Text changes
        currentText = "Updated\nText"
        measure()

        // 3. maxWidth changes
        measure(maxW = 250f)

        // 4. maxHeight changes
        measure(maxW = 250f, maxH = 150f)

        // 5. color changes
        currentColor = 0xFFFF0000.toInt()
        measure(maxW = 250f, maxH = 150f)

        // 6. fontSize changes
        currentFontSize = 24f
        measure(maxW = 250f, maxH = 150f)

        // 7. fontWeight changes
        currentFontWeight = 700f
        measure(maxW = 250f, maxH = 150f)

        // 8. density changes
        currentDensity = 2.0f
        measure(maxW = 250f, maxH = 150f)

        // Duplicate after all changes -> cached (count stays 8)
        measure(maxW = 250f, maxH = 150f)

        verify(mockPaintContext, times(8))
            .layoutComplexText(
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
    }

    @Test
    fun coreText_autosize_repeatedComputeWrapSizeWithSameInputs_skipsBinarySearch() {
        val textId = 1
        var layoutCalls = 0
        val mockLayout: RcPlatformServices.ComputedTextLayout = mock {
            on { width } doReturn 150f
            on { height } doReturn 50f
            on { visibleLineCount } doReturn 1
            on { isHyphenatedText } doReturn false
        }
        val mockRemoteContext: RemoteContext = mock { on { getText(textId) } doReturn "Autosize" }
        val mockPaintContext: PaintContext = mock {
            on { density } doReturn 1.0f
            on { measureVersion } doReturn LayoutManager.COMPOSITIONAL_MEASURE
            on { context } doReturn mockRemoteContext
        }
        whenever(mockRemoteContext.paintContext).thenReturn(mockPaintContext)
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
            .thenAnswer {
                layoutCalls++
                mockLayout
            }

        val coreText = createCoreText(textId = textId, autosize = true)
        coreText.updateVariables(mockRemoteContext)

        val size1 = Size(0f, 0f)
        coreText.computeWrapSize(
            mockPaintContext,
            0f,
            300f,
            0f,
            200f,
            true,
            true,
            MeasurePass(),
            size1,
        )
        val callsAfterFirstMeasure = layoutCalls
        assertThat(callsAfterFirstMeasure).isGreaterThan(1)

        val measureFontSizeField = CoreText::class.java.getDeclaredField("mMeasureFontSize")
        measureFontSizeField.isAccessible = true
        val fittedFontSize = measureFontSizeField.get(coreText) as Float

        val size2 = Size(0f, 0f)
        coreText.computeWrapSize(
            mockPaintContext,
            0f,
            300f,
            0f,
            200f,
            true,
            true,
            MeasurePass(),
            size2,
        )

        assertThat(layoutCalls).isEqualTo(callsAfterFirstMeasure)
        assertThat(size2.width).isEqualTo(size1.width)
        assertThat(size2.height).isEqualTo(size1.height)
        assertThat(measureFontSizeField.get(coreText)).isEqualTo(fittedFontSize)
    }

    @Test
    fun coreText_cacheInvalidatesOnTextLayoutVersionStyleAndFontAxisChanges() {
        val textId = 1
        val axisVarId = 42
        var axisValue = 400f
        var textLayoutVersion = 0

        val mockLayout: RcPlatformServices.ComputedTextLayout = mock {
            on { width } doReturn 100f
            on { height } doReturn 40f
            on { visibleLineCount } doReturn 2
            on { isHyphenatedText } doReturn false
        }
        val mockRemoteContext: RemoteContext = mock { on { getText(textId) } doReturn "A\nB" }
        whenever(mockRemoteContext.getFloat(axisVarId)).thenAnswer { axisValue }

        val mockPaintContext: PaintContext = mock {
            on { density } doReturn 1.0f
            on { measureVersion } doReturn LayoutManager.COMPOSITIONAL_MEASURE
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
            } doReturn mockLayout
        }
        whenever(mockPaintContext.textLayoutVersion).thenAnswer { textLayoutVersion }
        whenever(mockRemoteContext.paintContext).thenReturn(mockPaintContext)

        val coreText =
            CoreText(
                null,
                100,
                -1,
                0f,
                0f,
                300f,
                200f,
                textId,
                0xFF000000.toInt(),
                -1,
                TextStyle.DEFAULT_FONT_SIZE,
                -1f,
                -1f,
                0,
                TextStyle.DEFAULT_FONT_WEIGHT,
                -1,
                CoreText.TEXT_ALIGN_START,
                CoreText.OVERFLOW_CLIP,
                2,
                0f,
                Float.NaN,
                Float.NaN,
                0,
                0,
                0,
                false,
                false,
                intArrayOf(1),
                floatArrayOf(Utils.asNan(axisVarId)),
                false,
                0,
                -1,
            )
        coreText.updateVariables(mockRemoteContext)

        fun measure() {
            coreText.computeWrapSize(
                mockPaintContext,
                0f,
                300f,
                0f,
                200f,
                true,
                true,
                MeasurePass(),
                Size(0f, 0f),
            )
        }

        // 1. Initial measure + cached repeat
        measure()
        measure()

        // 2. Platform text layout version bump (e.g. async font loaded or TypefaceResolver changed)
        textLayoutVersion++
        measure()

        // 3. Variable font axis value changed
        axisValue = 700f
        measure()

        // 4. applyStyle updates an inherited property
        val style = TextStyle().apply { mUnderline = true }
        coreText.applyStyle(style)
        measure()

        // Repeat with unchanged style -> cached (stays at 4)
        coreText.applyStyle(style)
        measure()

        verify(mockPaintContext, times(4))
            .layoutComplexText(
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
    }

    @Test
    fun coreText_computeInnerIntrinsicCompositional_preservesCachedLayout() {
        val textId = 1
        val measureLayout: RcPlatformServices.ComputedTextLayout = mock {
            on { width } doReturn 120f
            on { height } doReturn 48f
            on { visibleLineCount } doReturn 2
            on { isHyphenatedText } doReturn false
        }
        val intrinsicLayout: RcPlatformServices.ComputedTextLayout = mock {
            on { width } doReturn 200f
            on { height } doReturn 24f
            on { visibleLineCount } doReturn 1
            on { isHyphenatedText } doReturn false
        }
        val mockRemoteContext: RemoteContext = mock { on { getText(textId) } doReturn "A\nB" }
        val mockPaintContext: PaintContext = mock {
            on { density } doReturn 1.0f
            on { measureVersion } doReturn LayoutManager.COMPOSITIONAL_MEASURE
            on { context } doReturn mockRemoteContext
        }
        whenever(mockRemoteContext.paintContext).thenReturn(mockPaintContext)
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
            .thenReturn(measureLayout, intrinsicLayout)

        val coreText = createCoreText(textId = textId, overflow = CoreText.OVERFLOW_ELLIPSIS)
        coreText.updateVariables(mockRemoteContext)

        val size1 = Size(0f, 0f)
        coreText.computeWrapSize(
            mockPaintContext,
            0f,
            300f,
            0f,
            200f,
            true,
            true,
            MeasurePass(),
            size1,
        )
        assertThat(coreText.mComputedTextLayout).isSameInstanceAs(measureLayout)

        // Intrinsic query runs layoutComplexText once, then restores measureLayout.
        coreText.computeInnerIntrinsicCompositional(mockPaintContext, true, true, 200f)
        assertThat(coreText.mComputedTextLayout).isSameInstanceAs(measureLayout)

        // Subsequent computeWrapSize with same constraints still hits cache (total 2 calls: 1
        // measure + 1 intrinsic).
        val size2 = Size(0f, 0f)
        coreText.computeWrapSize(
            mockPaintContext,
            0f,
            300f,
            0f,
            200f,
            true,
            true,
            MeasurePass(),
            size2,
        )
        assertThat(size2.width).isEqualTo(120f)
        assertThat(size2.height).isEqualTo(48f)
        assertThat(coreText.mComputedTextLayout).isSameInstanceAs(measureLayout)
        verify(mockPaintContext, times(2))
            .layoutComplexText(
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
    }

    private fun createCoreText(
        textId: Int,
        colorId: Int = -1,
        fontSize: Float = 16f,
        fontWeight: Float = TextStyle.DEFAULT_FONT_WEIGHT,
        overflow: Int = CoreText.OVERFLOW_CLIP,
        autosize: Boolean = false,
    ) =
        CoreText(
            null,
            100,
            -1,
            0f,
            0f,
            300f,
            200f,
            textId,
            0xFF000000.toInt(),
            colorId,
            fontSize,
            8f,
            100f,
            0,
            fontWeight,
            -1,
            CoreText.TEXT_ALIGN_START,
            overflow,
            2,
            0f,
            Float.NaN,
            Float.NaN,
            0,
            0,
            0,
            false,
            false,
            null,
            null,
            autosize,
            0,
            -1,
        )
}
