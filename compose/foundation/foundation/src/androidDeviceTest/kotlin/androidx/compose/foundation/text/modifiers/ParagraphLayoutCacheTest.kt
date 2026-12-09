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

package androidx.compose.foundation.text.modifiers

import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.DefaultMinLines
import androidx.compose.foundation.text.TEST_FONT_FAMILY
import androidx.compose.foundation.text.TEST_LOCALE_LIST
import androidx.compose.foundation.text.toIntPx
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.Paragraph
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import kotlin.math.roundToInt
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SmallTest
class ParagraphLayoutCacheTest {

    private val fontFamily = TEST_FONT_FAMILY
    private val density = Density(density = 1f)
    private val context = InstrumentationRegistry.getInstrumentation().context
    private val fontFamilyResolver = createFontFamilyResolver(context)
    private val defaultLocaleList = TEST_LOCALE_LIST

    @Test
    fun minIntrinsicWidth_getter() {
        with(density) {
            val fontSize = 20.sp
            val text = "Hello"
            val textDelegate =
                ParagraphLayoutCache(
                        text = text,
                        style = createTextStyle(fontSize = fontSize),
                        fontFamilyResolver = fontFamilyResolver,
                        defaultLocaleList = defaultLocaleList,
                    )
                    .also { it.density = this }

            assertThat(textDelegate.minIntrinsicWidth(LayoutDirection.Ltr))
                .isEqualTo((fontSize.toPx() * text.length).toIntPx())
        }
    }

    @Test
    fun maxIntrinsicWidth_getter() {
        with(density) {
            val fontSize = 20.sp
            val text = "Hello"
            val textDelegate =
                ParagraphLayoutCache(
                        text = text,
                        style = createTextStyle(fontSize = fontSize),
                        fontFamilyResolver = fontFamilyResolver,
                        defaultLocaleList = defaultLocaleList,
                    )
                    .also { it.density = this }

            assertThat(textDelegate.maxIntrinsicWidth(LayoutDirection.Ltr))
                .isEqualTo((fontSize.toPx() * text.length).toIntPx())
        }
    }

    @Test
    fun minIntrinsicsHeight_respectsMinLines() {
        with(density) {
            val fontSize = 20.sp
            val text = "A"
            val singleLineLayout =
                ParagraphLayoutCache(
                        text = text,
                        style = createTextStyle(fontSize = fontSize),
                        fontFamilyResolver = fontFamilyResolver,
                        defaultLocaleList = defaultLocaleList,
                        minLines = 1,
                    )
                    .also { it.density = this }
            val withMinLinesLayout =
                ParagraphLayoutCache(
                        text = text,
                        style = createTextStyle(fontSize = fontSize),
                        fontFamilyResolver = fontFamilyResolver,
                        defaultLocaleList = defaultLocaleList,
                        minLines = 3,
                    )
                    .also { it.density = this }

            assertThat(withMinLinesLayout.intrinsicHeight(200, LayoutDirection.Ltr))
                .isEqualTo(singleLineLayout.intrinsicHeight(200, LayoutDirection.Ltr) * 3)
        }
    }

    @OptIn(ExperimentalTextApi::class)
    @Test
    fun TextLayoutInput_reLayout_withDifferentHeight() {
        val textDelegate =
            ParagraphLayoutCache(
                    text = "Hello World",
                    style = TextStyle.Default.copy(fontFamily = fontFamily),
                    fontFamilyResolver = fontFamilyResolver,
                    defaultLocaleList = defaultLocaleList,
                )
                .also { it.density = density }
        val width = 200
        val heightFirstLayout = 100
        val heightSecondLayout = 200

        val constraintsFirstLayout = Constraints.fixed(width, heightFirstLayout)
        textDelegate.layoutWithConstraints(constraintsFirstLayout, LayoutDirection.Ltr)
        val resultFirstLayout = textDelegate.layoutSize

        val constraintsSecondLayout = Constraints.fixed(width, heightSecondLayout)
        textDelegate.layoutWithConstraints(constraintsSecondLayout, LayoutDirection.Ltr)
        val resultSecondLayout = textDelegate.layoutSize

        assertThat(resultFirstLayout.height).isLessThan(resultSecondLayout.height)
    }

    @Test
    fun TextLayoutInput_reLayout_withDifferentDensity() {
        var backingDensity = 1f
        val density =
            object : Density {
                override val density: Float
                    get() = backingDensity

                override val fontScale: Float
                    get() = 1f
            }
        val textDelegate =
            ParagraphLayoutCache(
                    text = "Hello World",
                    style = TextStyle.Default.copy(fontFamily = fontFamily),
                    fontFamilyResolver = fontFamilyResolver,
                    defaultLocaleList = defaultLocaleList,
                )
                .also { it.density = density }

        textDelegate.layoutWithConstraints(Constraints(), LayoutDirection.Ltr)
        val resultFirstLayout = textDelegate.layoutSize

        backingDensity = 2f
        // Compose makes sure to notify us that density has changed but using the same object
        textDelegate.density = density

        textDelegate.layoutWithConstraints(Constraints(), LayoutDirection.Ltr)
        val resultSecondLayout = textDelegate.layoutSize

        assertThat(resultFirstLayout.width).isLessThan(resultSecondLayout.width)
        assertThat(resultFirstLayout.height).isLessThan(resultSecondLayout.height)
    }

    @Test
    fun TextLayoutInput_reLayout_withDifferentFontScale() {
        var backingFontScale = 1f
        val density =
            object : Density {
                override val density: Float
                    get() = 1f

                override val fontScale: Float
                    get() = backingFontScale
            }
        val textDelegate =
            ParagraphLayoutCache(
                    text = "Hello World",
                    style = TextStyle.Default.copy(fontFamily = fontFamily),
                    fontFamilyResolver = fontFamilyResolver,
                    defaultLocaleList = defaultLocaleList,
                )
                .also { it.density = density }

        textDelegate.layoutWithConstraints(Constraints(), LayoutDirection.Ltr)
        val resultFirstLayout = textDelegate.layoutSize

        backingFontScale = 2f
        // Compose makes sure to notify us that density has changed but using the same object
        textDelegate.density = density

        textDelegate.layoutWithConstraints(Constraints(), LayoutDirection.Ltr)
        val resultSecondLayout = textDelegate.layoutSize

        assertThat(resultFirstLayout.width).isLessThan(resultSecondLayout.width)
        assertThat(resultFirstLayout.height).isLessThan(resultSecondLayout.height)
    }

    @OptIn(ExperimentalTextApi::class)
    @Test
    fun TextLayoutResult_reLayout_withDifferentHeight() {
        val textDelegate =
            ParagraphLayoutCache(
                    text = "Hello World",
                    style = TextStyle.Default.copy(fontFamily = fontFamily),
                    fontFamilyResolver = fontFamilyResolver,
                    defaultLocaleList = defaultLocaleList,
                )
                .also { it.density = density }
        val width = 200
        val heightFirstLayout = 100
        val heightSecondLayout = 200

        val constraintsFirstLayout = Constraints.fixed(width, heightFirstLayout)
        textDelegate.layoutWithConstraints(constraintsFirstLayout, LayoutDirection.Ltr)
        val resultFirstLayout = textDelegate.layoutSize
        assertThat(resultFirstLayout.height).isEqualTo(heightFirstLayout)

        val constraintsSecondLayout = Constraints.fixed(width, heightSecondLayout)
        textDelegate.layoutWithConstraints(constraintsSecondLayout, LayoutDirection.Ltr)
        val resultSecondLayout = textDelegate.layoutSize
        assertThat(resultSecondLayout.height).isEqualTo(heightSecondLayout)
    }

    @Test
    fun TextLayoutResult_layout_withEllipsis_withoutSoftWrap() {
        val fontSize = 20f
        val textDelegate =
            ParagraphLayoutCache(
                    text = "Hello World! Hello World! Hello World! Hello World!",
                    style = createTextStyle(fontSize = fontSize.sp),
                    fontFamilyResolver = fontFamilyResolver,
                    defaultLocaleList = defaultLocaleList,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
                .also { it.density = density }

        textDelegate.layoutWithConstraints(Constraints.fixed(0, 0), LayoutDirection.Ltr)
        // Makes width smaller than needed.
        val width = textDelegate.maxIntrinsicWidth(LayoutDirection.Ltr) / 2
        val constraints = Constraints(maxWidth = width)
        textDelegate.layoutWithConstraints(constraints, LayoutDirection.Ltr)
        val layoutResult = textDelegate.paragraph!!

        assertThat(layoutResult.lineCount).isEqualTo(1)
        assertThat(layoutResult.isLineEllipsized(0)).isTrue()
    }

    @Test
    fun TextLayoutResult_layout_withStartEllipsis_withoutSoftWrap() {
        val fontSize = 20f
        val textDelegate =
            ParagraphLayoutCache(
                    text = "Hello World! Hello World! Hello World! Hello World!",
                    style = createTextStyle(fontSize = fontSize.sp),
                    fontFamilyResolver = fontFamilyResolver,
                    defaultLocaleList = defaultLocaleList,
                    softWrap = false,
                    overflow = TextOverflow.StartEllipsis,
                )
                .also { it.density = density }

        textDelegate.layoutWithConstraints(Constraints.fixed(0, 0), LayoutDirection.Ltr)
        // Makes width smaller than needed.
        val width = textDelegate.maxIntrinsicWidth(LayoutDirection.Ltr) / 2
        val constraints = Constraints(maxWidth = width)
        textDelegate.layoutWithConstraints(constraints, LayoutDirection.Ltr)
        val layoutResult = textDelegate.paragraph!!

        assertThat(layoutResult.lineCount).isEqualTo(1)
        assertThat(layoutResult.isLineEllipsized(0)).isTrue()
    }

    @Test
    fun TextLayoutResult_layout_withMiddleEllipsis_withoutSoftWrap() {
        val fontSize = 20f
        val textDelegate =
            ParagraphLayoutCache(
                    text = "Hello World! Hello World! Hello World! Hello World!",
                    style = createTextStyle(fontSize = fontSize.sp),
                    fontFamilyResolver = fontFamilyResolver,
                    defaultLocaleList = defaultLocaleList,
                    softWrap = false,
                    overflow = TextOverflow.MiddleEllipsis,
                )
                .also { it.density = density }

        textDelegate.layoutWithConstraints(Constraints.fixed(0, 0), LayoutDirection.Ltr)
        // Makes width smaller than needed.
        val width = textDelegate.maxIntrinsicWidth(LayoutDirection.Ltr) / 2
        val constraints = Constraints(maxWidth = width)
        textDelegate.layoutWithConstraints(constraints, LayoutDirection.Ltr)
        val layoutResult = textDelegate.paragraph!!

        assertThat(layoutResult.lineCount).isEqualTo(1)
        assertThat(layoutResult.isLineEllipsized(0)).isTrue()
    }

    @Test
    fun TextLayoutResult_layoutWithLimitedHeight_withEllipsis() {
        val fontSize = 20f

        val textDelegate =
            ParagraphLayoutCache(
                    text = "Hello World! Hello World! Hello World! Hello World!",
                    style = createTextStyle(fontSize = fontSize.sp),
                    fontFamilyResolver = fontFamilyResolver,
                    defaultLocaleList = defaultLocaleList,
                    overflow = TextOverflow.Ellipsis,
                )
                .also { it.density = density }
        textDelegate.layoutWithConstraints(Constraints.fixed(0, 0), LayoutDirection.Ltr)
        val constraints =
            Constraints(
                maxWidth = textDelegate.maxIntrinsicWidth(LayoutDirection.Ltr) / 4,
                maxHeight = (fontSize * 2.7).roundToInt(), // fully fits at most 2 lines
            )
        textDelegate.layoutWithConstraints(constraints, LayoutDirection.Ltr)
        val layoutResult = textDelegate.paragraph!!

        assertThat(layoutResult.lineCount).isEqualTo(2)
        assertThat(layoutResult.isLineEllipsized(1)).isTrue()
    }

    @Test
    fun TextLayoutResult_sameWidth_inRtlAndLtr_withLetterSpacing() {
        val fontSize = 20f

        val textDelegate =
            ParagraphLayoutCache(
                    text = "Hello World",
                    style = createTextStyle(fontSize = fontSize.sp, letterSpacing = 0.5.sp),
                    fontFamilyResolver = fontFamilyResolver,
                    defaultLocaleList = defaultLocaleList,
                    overflow = TextOverflow.Ellipsis,
                )
                .also { it.density = density }

        textDelegate.layoutWithConstraints(Constraints(), LayoutDirection.Ltr)
        val layoutResultLtr = textDelegate.layoutSize
        textDelegate.layoutWithConstraints(Constraints(), LayoutDirection.Rtl)
        val layoutResultRtl = textDelegate.layoutSize

        assertThat(layoutResultLtr.width).isEqualTo(layoutResultRtl.width)
    }

    @Test
    fun maxHeight_hasSameHeight_asParagraph() {
        val text = "a\n".repeat(20)
        val textDelegate =
            ParagraphLayoutCache(
                    text = text,
                    style = createTextStyle(fontSize = 1.sp),
                    fontFamilyResolver = fontFamilyResolver,
                    defaultLocaleList = defaultLocaleList,
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 5,
                )
                .also { it.density = density }
        textDelegate.layoutWithConstraints(Constraints(), LayoutDirection.Ltr)
        val actual = textDelegate.paragraph!!

        val expected =
            Paragraph(
                text,
                createTextStyle(fontSize = 1.sp),
                Constraints(),
                density,
                fontFamilyResolver,
                defaultLocaleList,
                emptyList(),
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
            )
        assertThat(actual.height).isEqualTo(expected.height)
    }

    @Test
    fun slowCreate_null_beforeLayout() {
        val text = "hello"
        val style = createTextStyle(fontSize = 1.sp)
        val subject =
            ParagraphLayoutCache(text, style, fontFamilyResolver, defaultLocaleList).also {
                it.density = density
            }

        assertThat(subject.slowCreateTextLayoutResultOrNull(style = style)).isNull()
    }

    @Test
    fun slowCreate_not_null_afterLayout() {
        val text = "hello"
        val style = createTextStyle(fontSize = 1.sp)
        val subject =
            ParagraphLayoutCache(text, style, fontFamilyResolver, defaultLocaleList).also {
                it.density = density
            }

        subject.layoutWithConstraints(Constraints(), LayoutDirection.Ltr)
        assertThat(subject.slowCreateTextLayoutResultOrNull(style = style)).isNotNull()
    }

    @Test
    fun slowCreate_not_null_afterLayout_minWidthMinHeight() {
        val text = "hello"
        val style = createTextStyle(fontSize = 1.sp)
        val subject =
            ParagraphLayoutCache(text, style, fontFamilyResolver, defaultLocaleList).also {
                it.density = density
            }

        val constraints = Constraints(minWidth = 5, minHeight = 5)
        subject.layoutWithConstraints(constraints, LayoutDirection.Ltr)
        val result = subject.slowCreateTextLayoutResultOrNull(style = style)
        assertThat(result).isNotNull()
        assertThat(result!!.layoutInput.constraints).isEqualTo(constraints)
    }

    @Test
    fun slowCreate_boundedWidthGreaterThanText_doesNotReportOverflow() {
        val text = "hello"
        val style = createTextStyle(fontSize = 10.sp)
        val subject =
            ParagraphLayoutCache(text, style, fontFamilyResolver, defaultLocaleList).also {
                it.density = density
            }

        subject.layoutWithConstraints(Constraints(maxWidth = 200), LayoutDirection.Ltr)
        val result = subject.slowCreateTextLayoutResultOrNull(style = style)!!
        assertThat(result.didOverflowWidth).isFalse()
        assertThat(result.hasVisualOverflow).isFalse()
        assertThat(result.multiParagraph.width).isEqualTo(result.size.width.toFloat())
    }

    @Test
    fun slowCreate_unwrappedEllipsis_clampsMaxLinesToOne() {
        val text = "hello\nworld"
        val style = createTextStyle(fontSize = 10.sp)
        val subject =
            ParagraphLayoutCache(
                    text = text,
                    style = style,
                    fontFamilyResolver = fontFamilyResolver,
                    defaultLocaleList = defaultLocaleList,
                    overflow = TextOverflow.Ellipsis,
                    softWrap = false,
                    maxLines = 2,
                )
                .also { it.density = density }

        subject.layoutWithConstraints(Constraints(maxWidth = 200), LayoutDirection.Ltr)
        val result = subject.slowCreateTextLayoutResultOrNull(style = style)!!
        assertThat(result.multiParagraph.maxLines).isEqualTo(1)
    }

    @Test
    fun hugeString_doesntCrash() {
        val text = "A".repeat(100_000)
        val style = createTextStyle(fontSize = 100.sp)
        val subject =
            ParagraphLayoutCache(text, style, fontFamilyResolver, defaultLocaleList).also {
                it.density = density
            }
        subject.layoutWithConstraints(Constraints(), LayoutDirection.Ltr)
    }

    @Test
    fun history_isRecorded() {
        val text = "Hello, World"
        val subject =
            ParagraphLayoutCache(
                    text = text,
                    style = TextStyle(fontSize = 100.sp),
                    fontFamilyResolver = fontFamilyResolver,
                    defaultLocaleList = defaultLocaleList,
                )
                .also { it.density = density }

        subject.layoutWithConstraints(Constraints.fixed(100, 100), LayoutDirection.Ltr)
        subject.update(
            text = "Hello again, World",
            style = TextStyle(fontSize = 100.sp),
            fontFamilyResolver = fontFamilyResolver,
            defaultLocaleList = defaultLocaleList,
            overflow = TextOverflow.Clip,
            softWrap = true,
            maxLines = Int.MAX_VALUE,
            minLines = DefaultMinLines,
        )
        subject.layoutWithConstraints(Constraints.fixed(100, 100), LayoutDirection.Ltr)
        subject.density = Density(2f, 3f)

        assertThat(subject.historyFlag).isEqualTo(0b011101101)
    }

    @Test
    fun minIntrinsicWidth_doesNotClearParagraph_afterLayout() {
        val text = "hello"
        val style = createTextStyle(fontSize = 1.sp)
        val subject =
            ParagraphLayoutCache(text, style, fontFamilyResolver, defaultLocaleList).also {
                it.density = density
            }

        subject.layoutWithConstraints(Constraints(), LayoutDirection.Ltr)
        assertThat(subject.paragraph).isNotNull()

        subject.minIntrinsicWidth(LayoutDirection.Ltr)
        assertThat(subject.paragraph).isNotNull()
    }

    @Test
    fun minIntrinsicWidth_withDifferentLayoutDirection_doesNotClearParagraph_afterLayout() {
        val text = "hello"
        val style = createTextStyle(fontSize = 1.sp)
        val subject =
            ParagraphLayoutCache(text, style, fontFamilyResolver, defaultLocaleList).also {
                it.density = density
            }

        subject.layoutWithConstraints(Constraints(), LayoutDirection.Ltr)
        val firstParagraph = subject.paragraph
        assertThat(firstParagraph).isNotNull()

        // Query intrinsic with different layout direction
        subject.minIntrinsicWidth(LayoutDirection.Rtl)

        // Paragraph should still not be null/cleared
        assertThat(subject.paragraph).isNotNull()
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun layoutWithConstraints_afterIntrinsicWithDifferentLayoutDirection_updatesParagraph_whenFlagEnabled() {
        val previous = ComposeFoundationFlags.isParagraphLayoutCacheStaleDirectionFixEnabled
        ComposeFoundationFlags.isParagraphLayoutCacheStaleDirectionFixEnabled = true
        try {
            val text = "(212) 555-0143"
            val style = createTextStyle(fontSize = 10.sp)
            val subject =
                ParagraphLayoutCache(text, style, fontFamilyResolver, defaultLocaleList).also {
                    it.density = density
                }

            subject.layoutWithConstraints(Constraints(), LayoutDirection.Rtl)
            val rtlParagraph = subject.paragraph!!

            // Intrinsics query for Ltr updates intrinsicsLayoutDirection before
            // layoutWithConstraints
            subject.maxIntrinsicWidth(LayoutDirection.Ltr)
            val didChange = subject.layoutWithConstraints(Constraints(), LayoutDirection.Ltr)

            assertThat(didChange).isTrue()
            assertThat(subject.paragraph).isNotSameInstanceAs(rtlParagraph)
        } finally {
            ComposeFoundationFlags.isParagraphLayoutCacheStaleDirectionFixEnabled = previous
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun layoutWithConstraints_afterIntrinsicWithDifferentLayoutDirection_keepsParagraph_whenFlagDisabled() {
        val previous = ComposeFoundationFlags.isParagraphLayoutCacheStaleDirectionFixEnabled
        ComposeFoundationFlags.isParagraphLayoutCacheStaleDirectionFixEnabled = false
        try {
            val text = "(212) 555-0143"
            val style = createTextStyle(fontSize = 10.sp)
            val subject =
                ParagraphLayoutCache(text, style, fontFamilyResolver, defaultLocaleList).also {
                    it.density = density
                }

            subject.layoutWithConstraints(Constraints(), LayoutDirection.Rtl)
            val rtlParagraph = subject.paragraph!!

            // Intrinsics query for Ltr updates intrinsicsLayoutDirection before
            // layoutWithConstraints
            subject.maxIntrinsicWidth(LayoutDirection.Ltr)
            val didChange = subject.layoutWithConstraints(Constraints(), LayoutDirection.Ltr)

            assertThat(didChange).isFalse()
            assertThat(subject.paragraph).isSameInstanceAs(rtlParagraph)
        } finally {
            ComposeFoundationFlags.isParagraphLayoutCacheStaleDirectionFixEnabled = previous
        }
    }

    private fun createTextStyle(
        fontSize: TextUnit,
        letterSpacing: TextUnit = TextUnit.Unspecified,
    ): TextStyle {
        return TextStyle(
            fontSize = fontSize,
            fontFamily = fontFamily,
            letterSpacing = letterSpacing,
        )
    }
}
