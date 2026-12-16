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

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.font.toFontFamily
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.matchers.assertThat
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SmallTest
class TextMeasurerTest {
    private val fontFamilyMeasureFont = FontTestData.BASIC_MEASURE_FONT.toFontFamily()
    private val context = InstrumentationRegistry.getInstrumentation().context
    private val fontFamilyResolver = createFontFamilyResolver(context)
    private val defaultLocaleList = TEST_LOCALE_LIST
    private val defaultDensity = Density(density = 1f)
    private val layoutDirection = LayoutDirection.Ltr

    private val longText =
        AnnotatedString(
            "Lorem ipsum dolor sit amet, consectetur " +
                "adipiscing elit. Curabitur augue leo, finibus vitae felis ac, pretium condimentum " +
                "augue. Nullam non libero sed lectus aliquet venenatis non at purus. Fusce id arcu " +
                "eu mauris pulvinar laoreet."
        )

    private val multiLineText = AnnotatedString("Lorem\nipsum\ndolor\nsit\namet")

    @Test
    fun stringAndAnnotatedString_shouldReturnTheSameInstance_whenCacheIsEnabled() {
        val textMeasurer = textMeasurer(cacheSize = 8)
        val textLayoutResult1 = textMeasurer.measure("Hello")
        val textLayoutResult2 = textMeasurer.measure(AnnotatedString("Hello"))

        assertThat(textLayoutResult1.multiParagraph)
            .isSameInstanceAs(textLayoutResult2.multiParagraph)
    }

    @Test
    fun width_shouldMatter_ifSoftwrapIsEnabled() {
        val textLayoutResult =
            layoutText(
                textLayoutInput(
                    text = longText,
                    softWrap = true,
                    constraints = Constraints(maxWidth = 200),
                )
            )

        assertThat(textLayoutResult.multiParagraph.width).isEqualTo(200)
    }

    @Test
    fun width_shouldMatter_ifSoftwrapIsDisabled_butOverflowIsEllipsis() {
        val textLayoutResult =
            layoutText(
                textLayoutInput(
                    text = longText,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    constraints = Constraints(maxWidth = 200),
                )
            )

        assertThat(textLayoutResult.multiParagraph.width).isEqualTo(200)
    }

    @Test
    fun width_shouldMatter_ifSoftwrapIsDisabled_butOverflowIsStartEllipsis() {
        val textLayoutResult =
            layoutText(
                textLayoutInput(
                    text = longText,
                    softWrap = false,
                    overflow = TextOverflow.StartEllipsis,
                    constraints = Constraints(maxWidth = 200),
                )
            )

        assertThat(textLayoutResult.multiParagraph.width).isEqualTo(200)
    }

    @Test
    fun width_shouldMatter_ifSoftwrapIsDisabled_butOverflowIsMiddleEllipsis() {
        val textLayoutResult =
            layoutText(
                textLayoutInput(
                    text = longText,
                    softWrap = false,
                    overflow = TextOverflow.MiddleEllipsis,
                    constraints = Constraints(maxWidth = 200),
                )
            )

        assertThat(textLayoutResult.multiParagraph.width).isEqualTo(200)
    }

    @Test
    fun width_shouldBeMaxIntrinsicWidth_ifSoftwrapIsDisabled_andOverflowIsClip() {
        val textLayoutResult =
            layoutText(
                textLayoutInput(
                    text = longText,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    constraints = Constraints(maxWidth = 200),
                )
            )

        val intrinsics = multiParagraphIntrinsics(text = longText)

        assertThat(textLayoutResult.multiParagraph.width).isEqualTo(intrinsics.maxIntrinsicWidth)
    }

    @Test
    fun width_shouldBeMaxIntrinsicWidth_ifSoftwrapIsDisabled_andOverflowIsVisible() {
        val textLayoutResult =
            layoutText(
                textLayoutInput(
                    text = longText,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    constraints = Constraints(maxWidth = 200),
                )
            )

        val intrinsics = multiParagraphIntrinsics(text = longText)

        assertThat(textLayoutResult.multiParagraph.width).isEqualTo(intrinsics.maxIntrinsicWidth)
    }

    @Test
    fun overwriteMaxLines_ifSoftwrapIsDisabled_andTextOverflowIsEllipsis() {
        val textLayoutResult =
            layoutText(
                textLayoutInput(
                    text = multiLineText,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            )

        assertThat(textLayoutResult.multiParagraph.lineCount).isEqualTo(1)
    }

    @Test
    fun overwriteMaxLines_ifSoftwrapIsDisabled_andTextOverflowIsStartEllipsis() {
        val textLayoutResult =
            layoutText(
                textLayoutInput(
                    text = multiLineText,
                    softWrap = false,
                    overflow = TextOverflow.StartEllipsis,
                )
            )

        assertThat(textLayoutResult.multiParagraph.lineCount).isEqualTo(1)
    }

    @Test
    fun overwriteMaxLines_ifSoftwrapIsDisabled_andTextOverflowIsMiddleEllipsis() {
        val textLayoutResult =
            layoutText(
                textLayoutInput(
                    text = multiLineText,
                    softWrap = false,
                    overflow = TextOverflow.MiddleEllipsis,
                )
            )

        assertThat(textLayoutResult.multiParagraph.lineCount).isEqualTo(1)
    }

    @Test
    fun dontOverwriteMaxLines_endEllipsis_ifSoftwrapIsEnabled() {
        val textLayoutResult =
            layoutText(
                textLayoutInput(
                    text = multiLineText,
                    softWrap = true,
                    overflow = TextOverflow.Ellipsis,
                )
            )

        assertThat(textLayoutResult.multiParagraph.lineCount).isEqualTo(5)
    }

    @Test
    fun dontOverwriteMaxLines_middleEllipsis_ifSoftwrapIsEnabled() {
        val textLayoutResult =
            layoutText(
                textLayoutInput(
                    text = multiLineText,
                    softWrap = true,
                    overflow = TextOverflow.MiddleEllipsis,
                )
            )

        assertThat(textLayoutResult.multiParagraph.lineCount).isEqualTo(5)
    }

    @Test
    fun dontOverwriteMaxLines_startEllipsis_ifSoftwrapIsEnabled() {
        val textLayoutResult =
            layoutText(
                textLayoutInput(
                    text = multiLineText,
                    softWrap = true,
                    overflow = TextOverflow.StartEllipsis,
                )
            )

        assertThat(textLayoutResult.multiParagraph.lineCount).isEqualTo(5)
    }

    @Test
    fun disabledSoftwrap_andOverflowClip_shouldConstrainLayoutSize() {
        val textLayoutResult =
            layoutText(
                textLayoutInput(
                    text = longText,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    constraints = Constraints(maxWidth = 200),
                )
            )

        assertThat(textLayoutResult.multiParagraph.width).isNotEqualTo(200f)
        assertThat(textLayoutResult.size.width).isEqualTo(200)
    }

    @Test
    fun disabledSoftwrap_andOverflowVisible_shouldConstrainLayoutSize() {
        val textLayoutResult =
            layoutText(
                textLayoutInput(
                    text = longText,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    constraints = Constraints(maxWidth = 200),
                )
            )

        assertThat(textLayoutResult.multiParagraph.width).isNotEqualTo(200f)
        assertThat(textLayoutResult.size.width).isEqualTo(200)
    }

    @Test
    fun textLayout_cannotBeSmallerThan_minWidth() {
        val textLayoutResult =
            layoutText(
                textLayoutInput(
                    text = AnnotatedString("A"),
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    constraints = Constraints.fixedWidth(400),
                )
            )

        assertThat(textLayoutResult.size.width).isEqualTo(400)
    }

    @Test
    fun textLayout_canBeSmallerThan_maxWidth() {
        val fontSize = 10
        val textLayoutResult =
            layoutText(
                textLayoutInput(
                    text = AnnotatedString("A"),
                    style = TextStyle(fontSize = fontSize.sp),
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    constraints = Constraints(maxWidth = 400),
                )
            )

        assertThat(textLayoutResult.size.width).isEqualTo(fontSize)
    }

    @Test
    fun textLayout_cannotBeSmallerThan_minHeight() {
        val textLayoutResult =
            layoutText(
                textLayoutInput(
                    text = AnnotatedString("A"),
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    constraints = Constraints.fixedHeight(400),
                )
            )

        assertThat(textLayoutResult.size.height).isEqualTo(400)
    }

    @Test
    fun textLayout_canBeSmallerThan_maxHeight() {
        val fontSize = 10.sp
        val textLayoutResult =
            layoutText(
                textLayoutInput(
                    text = AnnotatedString("A"),
                    style = TextStyle(fontSize = fontSize),
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    constraints = Constraints(maxHeight = 400),
                )
            )

        assertThat(textLayoutResult.size.height).isEqualTo(10)
    }

    @Test
    fun layoutDirection_shouldDictate_textDirection() {
        val textLayoutResult1 =
            layoutText(textLayoutInput(text = multiLineText, layoutDirection = LayoutDirection.Rtl))

        val textLayoutResult2 =
            layoutText(
                textLayoutInput(
                    text = multiLineText,
                    style = TextStyle(textDirection = TextDirection.Rtl),
                )
            )

        assertThat(textLayoutResult1.multiParagraph.bitmap())
            .isEqualToBitmap(textLayoutResult2.multiParagraph.bitmap())
    }

    @Test
    fun colorShouldChangeInResult_whenCacheIsActive() {
        val textMeasurer = textMeasurer(cacheSize = 8)
        val firstTextLayout =
            layoutText(
                textLayoutInput(text = longText, style = TextStyle(color = Color.Red)),
                textMeasurer,
            )

        val secondTextLayout =
            layoutText(
                textLayoutInput(text = longText, style = TextStyle(color = Color.Blue)),
                textMeasurer,
            )

        assertThat(firstTextLayout.multiParagraph).isSameInstanceAs(secondTextLayout.multiParagraph)
        assertThat(firstTextLayout.layoutInput.style.color).isEqualTo(Color.Red)
        assertThat(secondTextLayout.layoutInput.style.color).isEqualTo(Color.Blue)
    }

    @Test
    fun brushShouldChangeInResult_whenCacheIsActive() {
        val textMeasurer = textMeasurer(cacheSize = 8)
        val firstTextLayout =
            layoutText(
                textLayoutInput(
                    text = longText,
                    style = TextStyle(brush = Brush.linearGradient(listOf(Color.Red, Color.Blue))),
                ),
                textMeasurer,
            )

        val secondTextLayout =
            layoutText(
                textLayoutInput(
                    text = longText,
                    style =
                        TextStyle(brush = Brush.linearGradient(listOf(Color.Green, Color.Yellow))),
                ),
                textMeasurer,
            )

        assertThat(firstTextLayout.multiParagraph).isSameInstanceAs(secondTextLayout.multiParagraph)
        assertThat(firstTextLayout.layoutInput.style.brush)
            .isEqualTo(Brush.linearGradient(listOf(Color.Red, Color.Blue)))
        assertThat(secondTextLayout.layoutInput.style.brush)
            .isEqualTo(Brush.linearGradient(listOf(Color.Green, Color.Yellow)))
    }

    @Test
    fun shadowShouldChangeInResult_whenCacheIsActive() {
        val textMeasurer = textMeasurer(cacheSize = 8)
        val firstTextLayout =
            layoutText(
                textLayoutInput(text = longText, style = TextStyle(shadow = Shadow(Color.Red))),
                textMeasurer,
            )

        val secondTextLayout =
            layoutText(
                textLayoutInput(text = longText, style = TextStyle(shadow = Shadow(Color.Blue))),
                textMeasurer,
            )

        assertThat(firstTextLayout.multiParagraph).isSameInstanceAs(secondTextLayout.multiParagraph)
        assertThat(firstTextLayout.layoutInput.style.shadow).isEqualTo(Shadow(Color.Red))
        assertThat(secondTextLayout.layoutInput.style.shadow).isEqualTo(Shadow(Color.Blue))
    }

    @Test
    fun textDecorationShouldChangeInResult_whenCacheIsActive() {
        val textMeasurer = textMeasurer(cacheSize = 8)
        val firstTextLayout =
            layoutText(
                textLayoutInput(
                    text = longText,
                    style = TextStyle(textDecoration = TextDecoration.Underline),
                ),
                textMeasurer,
            )

        val secondTextLayout =
            layoutText(
                textLayoutInput(
                    text = longText,
                    style = TextStyle(textDecoration = TextDecoration.LineThrough),
                ),
                textMeasurer,
            )

        assertThat(firstTextLayout.multiParagraph).isSameInstanceAs(secondTextLayout.multiParagraph)
        assertThat(firstTextLayout.layoutInput.style.textDecoration)
            .isEqualTo(TextDecoration.Underline)
        assertThat(secondTextLayout.layoutInput.style.textDecoration)
            .isEqualTo(TextDecoration.LineThrough)
    }

    @Test
    fun decreasingMinWidth_decreasesTheCalculatedWidth() {
        val textMeasurer = textMeasurer(cacheSize = 8)
        val firstTextLayout =
            layoutText(
                textLayoutInput(
                    constraints = Constraints(minWidth = 1000, maxWidth = Int.MAX_VALUE)
                ),
                textMeasurer,
            )

        val secondTextLayout =
            layoutText(
                textLayoutInput(
                    constraints = Constraints(minWidth = 500, maxWidth = Int.MAX_VALUE)
                ),
                textMeasurer,
            )

        assertThat(firstTextLayout.multiParagraph)
            .isNotSameInstanceAs(secondTextLayout.multiParagraph)
        assertThat(firstTextLayout.size.width).isEqualTo(1000)
        assertThat(secondTextLayout.size.width).isEqualTo(500)
    }

    @Test
    fun emptyConstraints_hugeString_dontCrash() {
        val subject = textMeasurer()
        subject.measure("A".repeat(100_000), TextStyle.Default)
    }

    @Test
    fun skipCache_emptyCache_doesNotInsert() {
        for (cacheSize in intArrayOf(1, 8)) {
            val textMeasurer = textMeasurer(cacheSize = cacheSize)
            val uncached = textMeasurer.measure("transient", skipCache = true)
            val cached = textMeasurer.measure("transient", skipCache = false)

            assertThat(cached.multiParagraph).isNotSameInstanceAs(uncached.multiParagraph)
        }
    }

    @Test
    fun skipCache_singleEntryCache_doesNotInsertOrEvict() {
        val textMeasurer = textMeasurer(cacheSize = 1)
        val steady = textMeasurer.measure("steady", skipCache = false)
        val transient = textMeasurer.measure("transient", skipCache = true)

        assertThat(textMeasurer.measure("steady", skipCache = false).multiParagraph)
            .isSameInstanceAs(steady.multiParagraph)
        assertThat(textMeasurer.measure("transient", skipCache = false).multiParagraph)
            .isNotSameInstanceAs(transient.multiParagraph)
    }

    @Test
    fun skipCache_lruCache_doesNotInsertOrEvict() {
        val textMeasurer = textMeasurer(cacheSize = 2)
        val first = textMeasurer.measure(AnnotatedString("first"))
        val second = textMeasurer.measure(AnnotatedString("second"))
        val transient = textMeasurer.measure(AnnotatedString("transient"), skipCache = true)

        assertThat(textMeasurer.measure(AnnotatedString("first")).multiParagraph)
            .isSameInstanceAs(first.multiParagraph)
        assertThat(textMeasurer.measure(AnnotatedString("second")).multiParagraph)
            .isSameInstanceAs(second.multiParagraph)
        assertThat(textMeasurer.measure(AnnotatedString("transient")).multiParagraph)
            .isNotSameInstanceAs(transient.multiParagraph)
    }

    @Test
    fun skipCache_doesNotReadOrOverwriteExistingEntry() {
        for (cacheSize in intArrayOf(1, 8)) {
            val textMeasurer = textMeasurer(cacheSize = cacheSize)
            val cached = textMeasurer.measure("Hello")
            val uncached = textMeasurer.measure("Hello", skipCache = true)
            val after = textMeasurer.measure("Hello")

            assertThat(uncached.multiParagraph).isNotSameInstanceAs(cached.multiParagraph)
            assertThat(after.multiParagraph).isSameInstanceAs(cached.multiParagraph)
        }
    }

    private fun textLayoutInput(
        text: AnnotatedString = AnnotatedString("Hello"),
        style: TextStyle = TextStyle.Default,
        placeholders: List<AnnotatedString.Range<Placeholder>> = emptyList(),
        maxLines: Int = Int.MAX_VALUE,
        softWrap: Boolean = true,
        overflow: TextOverflow = TextOverflow.Clip,
        density: Density = this.defaultDensity,
        layoutDirection: LayoutDirection = this.layoutDirection,
        fontFamilyResolver: FontFamily.Resolver = this.fontFamilyResolver,
        defaultLocaleList: LocaleList = this.defaultLocaleList,
        constraints: Constraints = Constraints(),
    ): TextLayoutInput {
        return TextLayoutInput(
            text = text,
            style = style.merge(TextStyle(fontFamily = fontFamilyMeasureFont)),
            placeholders = placeholders,
            maxLines = maxLines,
            softWrap = softWrap,
            overflow = overflow,
            density = density,
            layoutDirection = layoutDirection,
            fontFamilyResolver = fontFamilyResolver,
            defaultLocaleList = defaultLocaleList,
            constraints = constraints,
        )
    }

    private fun multiParagraphIntrinsics(
        text: AnnotatedString = AnnotatedString("Hello"),
        style: TextStyle = TextStyle.Default,
        placeholders: List<AnnotatedString.Range<Placeholder>> = emptyList(),
        density: Density = this.defaultDensity,
        layoutDirection: LayoutDirection = this.layoutDirection,
        fontFamilyResolver: FontFamily.Resolver = this.fontFamilyResolver,
        defaultLocaleList: LocaleList = this.defaultLocaleList,
    ): MultiParagraphIntrinsics {
        return MultiParagraphIntrinsics(
            annotatedString = text,
            style =
                resolveDefaults(
                    style.merge(TextStyle(fontFamily = fontFamilyMeasureFont)),
                    layoutDirection,
                ),
            placeholders = placeholders,
            density = density,
            fontFamilyResolver = fontFamilyResolver,
            softWrap = true,
            defaultLocaleList = defaultLocaleList,
        )
    }

    private fun textMeasurer(
        fontFamilyResolver: FontFamily.Resolver = this.fontFamilyResolver,
        defaultLocaleList: LocaleList = this.defaultLocaleList,
        density: Density = this.defaultDensity,
        layoutDirection: LayoutDirection = this.layoutDirection,
        cacheSize: Int = 0,
    ): TextMeasurer =
        TextMeasurer(
            defaultFontFamilyResolver = fontFamilyResolver,
            defaultLocaleList = defaultLocaleList,
            defaultDensity = density,
            defaultLayoutDirection = layoutDirection,
            cacheSize = cacheSize,
        )

    private fun layoutText(
        textLayoutInput: TextLayoutInput,
        textMeasurer: TextMeasurer? = null,
        skipCache: Boolean = false,
    ) =
        with(textLayoutInput) {
            (textMeasurer ?: textMeasurer()).measure(
                text = text,
                style = style,
                overflow = overflow,
                softWrap = softWrap,
                maxLines = maxLines,
                placeholders = placeholders,
                constraints = constraints,
                layoutDirection = layoutDirection,
                density = density,
                fontFamilyResolver = fontFamilyResolver,
                skipCache = skipCache,
            )
        }
}
