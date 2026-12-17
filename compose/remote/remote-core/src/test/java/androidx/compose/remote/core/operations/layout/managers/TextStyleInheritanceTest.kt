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

import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.PaintContext
import androidx.compose.remote.core.RcPlatformServices
import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.WireBuffer
import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.core.operations.layout.measure.MeasurePass
import androidx.compose.remote.core.operations.layout.measure.Size
import androidx.kruth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@RunWith(JUnit4::class)
class TextStyleInheritanceTest {

    @Test
    fun testCoreTextFontSizeInheritance() {
        val styleAId = 1
        val styleBId = 2

        // TextStyle A with fontSize 42
        val styleA =
            TextStyle(
                styleAId,
                0xFF000000.toInt(),
                -1,
                42f,
                -1f,
                -1f,
                0,
                400f,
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
                false,
            )

        // TextStyle B with DEFAULT_FONT_SIZE and parent TextStyle A
        val styleB =
            TextStyle(
                styleBId,
                0xFF000000.toInt(),
                -1,
                TextStyle.DEFAULT_FONT_SIZE,
                -1f,
                -1f,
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
                false,
                styleAId,
            )

        val mockContext =
            mock<RemoteContext> {
                on { getObject(styleAId) } doReturn styleA
                on { getObject(styleBId) } doReturn styleB
                on { getText(any()) } doReturn "Hello"
            }

        // Apply styles
        styleA.apply(mockContext)
        styleB.apply(mockContext)

        // Apply TextStyle B to a text operation (CoreText)
        val coreText =
            CoreText(
                null,
                1,
                -1,
                1, // textId
                0xFF000000.toInt(),
                -1,
                TextStyle.DEFAULT_FONT_SIZE,
                -1f,
                -1f,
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
                false,
                0,
                styleBId,
            )

        coreText.updateVariables(mockContext)

        // Check that the font size used by the text is 42f
        val fontSizeField = CoreText::class.java.getDeclaredField("mFontSize")
        fontSizeField.isAccessible = true
        assertThat(fontSizeField.get(coreText)).isEqualTo(TextStyle.DEFAULT_FONT_SIZE)
    }

    @Test
    fun testDeepInheritance() {
        val grandParentId = 1
        val parentId = 2
        val childId = 3

        // Grandparent defines base size and color
        val grandParent =
            TextStyle(
                grandParentId,
                0xFFFF0000.toInt(), // Red
                null,
                30f,
                null,
                null,
                null,
                400f,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
            )

        // Parent overrides color to Green, inherits fontSize 30f
        val parent =
            TextStyle(
                parentId,
                0xFF00FF00.toInt(), // Green
                null,
                null, // fontSize null -> inherit
                null,
                null,
                null,
                null, // fontWeight null -> inherit
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                grandParentId,
            )

        // Child overrides fontSize to 50f, inherits color Green from parent
        val child =
            TextStyle(
                childId,
                null, // color null -> inherit
                null,
                50f, // fontSize specified
                null,
                null,
                null,
                null, // fontWeight null -> inherit
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                parentId,
            )

        val mockContext =
            mock<RemoteContext> {
                on { getObject(grandParentId) } doReturn grandParent
                on { getObject(parentId) } doReturn parent
            }

        // Apply styles in order (simulating player lifecycle)
        grandParent.apply(mockContext)
        parent.apply(mockContext)
        child.apply(mockContext)

        assertThat(child.mFontSize).isEqualTo(50f)
        assertThat(child.mColor).isEqualTo(0xFF00FF00.toInt()) // Inherited from Parent
        assertThat(child.mFontWeight).isEqualTo(400f) // Inherited from Grandparent (via Parent)
    }

    @Test
    fun testPrecedenceWithExplicitDefaults() {
        val parentId = 1
        val childId = 2

        val parent =
            TextStyle(
                parentId,
                0xFFFF0000.toInt(), // Red
                -1,
                30f,
                -1f,
                -1f,
                0,
                700f,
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
                true,
                false,
                null,
                null,
                false,
            )

        // Child explicitly sets color to Black and underline to false
        // These should override the parent values.
        // Other fields (fontSize, fontWeight) are null so they should be inherited.
        val child =
            TextStyle(
                childId,
                0xFF000000.toInt(), // color specified
                null,
                null, // fontSize null -> inherit
                null,
                null,
                null,
                null, // fontWeight null -> inherit
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                false, // underline specified
                null,
                null,
                null,
                null,
                parentId,
            )

        val mockContext = mock<RemoteContext> { on { getObject(parentId) } doReturn parent }

        child.apply(mockContext)

        assertThat(child.mColor).isEqualTo(0xFF000000.toInt()) // Kept child's explicit black
        assertThat(child.mFontSize).isEqualTo(30f) // Inherited
        assertThat(child.mUnderline).isFalse() // Kept child's explicit false
        assertThat(child.mFontWeight).isEqualTo(700f) // Inherited
    }

    @Test
    fun testFlagsInheritance() {
        val parentId = 10
        val childId = 11

        val parent =
            TextStyle().apply {
                mId = parentId
                mFlags = PaintContext.TEXT_LINE_HEIGHT_RELATIVE_TO_FONT_HEIGHT
            }
        val child =
            TextStyle().apply {
                mId = childId
                mParentId = parentId
            }

        val buffer = WireBuffer()
        parent.write(buffer)
        child.write(buffer)

        val operations = mutableListOf<Operation>()
        buffer.reset(0)
        buffer.readByte()
        TextStyle.read(buffer, operations)
        buffer.readByte()
        TextStyle.read(buffer, operations)

        val readParent = operations[0] as TextStyle
        val readChild = operations[1] as TextStyle

        val mockContext =
            mock<RemoteContext> {
                on { getObject(parentId) } doReturn readParent
                on { getObject(childId) } doReturn readChild
                on { getText(any()) } doReturn "Hello"
            }

        readParent.apply(mockContext)
        readChild.apply(mockContext)

        val coreText = coreText(textStyleId = childId)

        coreText.updateVariables(mockContext)
        assertThat(coreText.flags).isEqualTo(PaintContext.TEXT_LINE_HEIGHT_RELATIVE_TO_FONT_HEIGHT)
    }

    @Test
    fun testCoreTextForwardsFontHeightLineHeightFlagToLayoutComplexText() {
        val coreText = coreText(flags = PaintContext.TEXT_LINE_HEIGHT_RELATIVE_TO_FONT_HEIGHT)

        val flags = argumentCaptor<Int>()
        verify(layOutTwoLines(coreText), atLeastOnce())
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
                flags.capture(),
            )
        assertThat(flags.lastValue and PaintContext.TEXT_LINE_HEIGHT_RELATIVE_TO_FONT_HEIGHT)
            .isEqualTo(PaintContext.TEXT_LINE_HEIGHT_RELATIVE_TO_FONT_HEIGHT)
    }

    @Test
    fun testCoreTextKeepsExplicitLineHeightMultiplierOfOneOnWire() {
        val buffer = WireBuffer()
        coreText(lineHeightMultiplier = 1f).write(buffer)

        val operations = mutableListOf<Operation>()
        buffer.reset(0)
        buffer.readByte()
        CoreText.read(buffer, operations)

        assertThat((operations[0] as CoreText).lineHeightMultiplier).isEqualTo(1f)
    }

    @Test
    fun testCoreTextKeepsVariableLineHeightMultiplierOnWire() {
        val buffer = WireBuffer()
        coreText(lineHeightMultiplier = Utils.asNan(42)).write(buffer)

        val operations = mutableListOf<Operation>()
        buffer.reset(0)
        buffer.readByte()
        CoreText.read(buffer, operations)

        val readMultiplier = (operations[0] as CoreText).lineHeightMultiplier
        assertThat(Utils.isNanId(readMultiplier)).isTrue()
        assertThat(Utils.idFromNan(readMultiplier)).isEqualTo(42)
    }

    @Test
    fun testCoreTextWithoutLineHeightMultiplierInheritsStyle() {
        val styleId = 10
        val style =
            TextStyle().apply {
                mId = styleId
                mLineHeightMultiplier = 1.25f
            }
        val mockContext = mock<RemoteContext> { on { getObject(styleId) } doReturn style }
        val coreText = coreText(lineHeightMultiplier = Float.NaN, textStyleId = styleId)

        coreText.updateVariables(mockContext)

        assertThat(coreText.lineHeightMultiplier).isEqualTo(1.25f)
    }

    @Test
    fun testCoreTextExplicitLineHeightMultiplierOfOneOverridesStyle() {
        val styleId = 10
        val style =
            TextStyle().apply {
                mId = styleId
                mLineHeightMultiplier = 1.25f
            }
        val mockContext = mock<RemoteContext> { on { getObject(styleId) } doReturn style }
        val coreText = coreText(lineHeightMultiplier = 1f, textStyleId = styleId)

        coreText.updateVariables(mockContext)

        assertThat(coreText.lineHeightMultiplier).isEqualTo(1f)
    }

    @Test
    fun testCoreTextWithLineHeightMultiplierOfOnePassesMultiplierOfOne() {
        val (_, lineHeightMultiplier) =
            layoutComplexTextLineHeight(coreText(lineHeightMultiplier = 1f))

        assertThat(lineHeightMultiplier).isEqualTo(1f)
    }

    @Test
    fun testCoreTextWithoutLineHeightPassesNaNLineHeight() {
        val (lineHeightAdd, lineHeightMultiplier) = layoutComplexTextLineHeight(coreText())

        assertThat(lineHeightAdd).isNaN()
        assertThat(lineHeightMultiplier).isNaN()
    }

    /** Returns the line height add and multiplier CoreText passed to layoutComplexText. */
    private fun layoutComplexTextLineHeight(coreText: CoreText): Pair<Float, Float> {
        val lineHeightAdd = argumentCaptor<Float>()
        val lineHeightMultiplier = argumentCaptor<Float>()
        verify(layOutTwoLines(coreText), atLeastOnce())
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
                lineHeightAdd.capture(),
                lineHeightMultiplier.capture(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        return Pair(lineHeightAdd.lastValue, lineHeightMultiplier.lastValue)
    }

    /** Lays out two lines of text and returns the mock PaintContext CoreText laid them out with. */
    private fun layOutTwoLines(coreText: CoreText): PaintContext {
        val mockComputedLayout: RcPlatformServices.ComputedTextLayout = mock {
            on { width } doReturn 100f
            on { height } doReturn 40f
            on { visibleLineCount } doReturn 2
            on { isHyphenatedText } doReturn false
        }
        val mockRemoteContext: RemoteContext = mock { on { getText(any()) } doReturn "A\nB" }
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
        return mockPaintContext
    }

    private fun coreText(
        lineHeightMultiplier: Float = Float.NaN,
        lineHeightAdd: Float = Float.NaN,
        textStyleId: Int = -1,
        flags: Int = 0,
    ) =
        CoreText(
            null,
            1,
            -1,
            1,
            0xFF000000.toInt(),
            -1,
            TextStyle.DEFAULT_FONT_SIZE,
            -1f,
            -1f,
            0,
            TextStyle.DEFAULT_FONT_WEIGHT,
            -1,
            1,
            1,
            Int.MAX_VALUE,
            0f,
            lineHeightAdd,
            lineHeightMultiplier,
            0,
            0,
            0,
            false,
            false,
            null,
            null,
            false,
            flags,
            textStyleId,
        )
}
