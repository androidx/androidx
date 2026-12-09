/*
 * Copyright 2024 The Android Open Source Project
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

import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.AlignmentSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.SubscriptSpan
import android.text.style.SuperscriptSpan
import android.text.style.TypefaceSpan
import android.text.style.URLSpan
import android.text.style.UnderlineSpan
import androidx.compose.foundation.text.BasicText
import androidx.compose.testutils.assertContainsColor
import androidx.compose.testutils.assertDoesNotContainColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.android.style.TextDecorationSpan
import androidx.compose.ui.text.android.style.TypefaceSpan as ComposeTypefaceSpan
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.em
import androidx.compose.ui.util.fastFilter
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AnnotatedStringFromHtmlTest {

    @get:Rule val rule = createComposeRule()

    @Test
    // pre-N block-level elements were separated with two new lines
    @SdkSuppress(minSdkVersion = 25)
    fun buildAnnotatedString_fromHtml() {
        rule.setContent {
            val expected = buildAnnotatedString {
                fun add(block: () -> Unit) {
                    block()
                    append("a")
                    pop()
                    append(" ")
                }
                fun addStyle(style: SpanStyle) {
                    add { pushStyle(style) }
                }

                fun addBullet(level: Int) {
                    pushStyle(
                        ParagraphStyle(
                            textIndent =
                                TextIndent(
                                    Bullet.DefaultIndentation * level,
                                    Bullet.DefaultIndentation * level,
                                )
                        )
                    )
                    pushBullet(Bullet.Default)
                    append("a")
                    pop()
                    pop()
                }

                add { pushLink(LinkAnnotation.Url("https://example.com")) }
                add { pushStringAnnotation("foo", "Bar") }
                addStyle(SpanStyle(fontWeight = FontWeight.Bold))
                addStyle(SpanStyle(fontSize = 1.25.em))
                append("\na\n") // <div>
                addStyle(SpanStyle(fontFamily = FontFamily.Serif))
                addStyle(SpanStyle(color = Color.Green))
                addStyle(SpanStyle(fontStyle = FontStyle.Italic))
                append("\na\n") // <p>
                addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
                addStyle(SpanStyle(fontSize = 0.8.em))
                addStyle(SpanStyle(background = Color.Red))
                addStyle(SpanStyle(baselineShift = BaselineShift.Subscript))
                addStyle(SpanStyle(baselineShift = BaselineShift.Superscript))
                addStyle(SpanStyle(fontFamily = FontFamily.Monospace))
                addStyle(SpanStyle(textDecoration = TextDecoration.Underline))
                addBullet(level = 1)
                addBullet(level = 2)
                addBullet(level = 1)
                append(" ")
            }

            val actual =
                AnnotatedString.fromHtml(
                    stringResource(androidx.compose.ui.text.test.R.string.html)
                )

            assertThat(actual.text).isEqualTo(expected.text)
            assertThat(actual.spanStyles).containsExactlyElementsIn(expected.spanStyles).inOrder()
            assertThat(actual.paragraphStyles)
                .containsExactlyElementsIn(expected.paragraphStyles)
                .inOrder()
            assertThat(actual.getStringAnnotations(0, actual.length))
                .containsExactlyElementsIn(expected.getStringAnnotations(0, expected.length))
                .inOrder()
            assertThat(actual.getLinkAnnotations(0, actual.length))
                .containsExactlyElementsIn(expected.getLinkAnnotations(0, expected.length))
                .inOrder()
            assertThat(actual.annotations!!.fastFilter { it.item is Bullet })
                .containsExactlyElementsIn(expected.annotations!!.fastFilter { it.item is Bullet })
                .inOrder()
        }
    }

    @Test
    fun formattedString_withStyling() {
        rule.setContent {
            val actual =
                AnnotatedString.fromHtml(
                    stringResource(androidx.compose.ui.text.test.R.string.formatting, "computer")
                )
            assertThat(actual.text).isEqualTo("Hello, computer!")
            assertThat(actual.spanStyles)
                .containsExactly(
                    AnnotatedString.Range(SpanStyle(fontWeight = FontWeight.Bold), 7, 15)
                )
        }
    }

    @Test
    fun annotationTag_withNoText_noStringAnnotation() {
        rule.setContent {
            val actual = AnnotatedString.fromHtml("a<annotation key1=value1></annotation>")

            assertThat(actual.text).isEqualTo("a")
            assertThat(actual.getStringAnnotations(0, actual.length)).isEmpty()
        }
    }

    @Test
    fun annotationTag_withNoAttributes_noStringAnnotation() {
        rule.setContent {
            val actual = AnnotatedString.fromHtml("<annotation>a</annotation>")

            assertThat(actual.text).isEqualTo("a")
            assertThat(actual.getStringAnnotations(0, actual.length)).isEmpty()
        }
    }

    @Test
    fun annotationTag_withOneAttribute_oneStringAnnotation() {
        rule.setContent {
            val actual = AnnotatedString.fromHtml("<annotation key1=value1>a</annotation>")

            assertThat(actual.text).isEqualTo("a")
            assertThat(actual.getStringAnnotations(0, actual.length))
                .containsExactly(AnnotatedString.Range("value1", 0, 1, "key1"))
        }
    }

    @Test
    fun annotationTag_withMultipleAttributes_multipleStringAnnotations() {
        rule.setContent {
            val actual =
                AnnotatedString.fromHtml(
                    """
                    <annotation key1="value1" key2=value2 keyThree="valueThree">a</annotation>
                    """
                        .trimIndent()
                )

            assertThat(actual.text).isEqualTo("a")
            assertThat(actual.getStringAnnotations(0, actual.length))
                .containsExactly(
                    AnnotatedString.Range("value1", 0, 1, "key1"),
                    AnnotatedString.Range("value2", 0, 1, "key2"),
                    AnnotatedString.Range("valueThree", 0, 1, "keythree"),
                )
        }
    }

    @Test
    fun annotationTag_withMultipleAnnotations_multipleStringAnnotations() {
        rule.setContent {
            val actual =
                AnnotatedString.fromHtml(
                    """
                    <annotation key1=val1>a</annotation>a<annotation key2="val2">a</annotation>
                    """
                        .trimIndent()
                )

            assertThat(actual.text).isEqualTo("aaa")
            assertThat(actual.getStringAnnotations(0, actual.length))
                .containsExactly(
                    AnnotatedString.Range("val1", 0, 1, "key1"),
                    AnnotatedString.Range("val2", 2, 3, "key2"),
                )
        }
    }

    @Test
    fun annotationTag_withOtherTag() {
        rule.setContent {
            val actual =
                AnnotatedString.fromHtml("<annotation key1=\"value1\">a</annotation><b>a</b>")

            assertThat(actual.text).isEqualTo("aa")
            assertThat(actual.spanStyles)
                .containsExactly(
                    AnnotatedString.Range(SpanStyle(fontWeight = FontWeight.Bold), 1, 2)
                )
            assertThat(actual.getStringAnnotations(0, actual.length))
                .containsExactly(AnnotatedString.Range("value1", 0, 1, "key1"))
        }
    }

    @Test
    fun annotationTag_wrappedByOtherTag() {
        rule.setContent {
            val actual =
                AnnotatedString.fromHtml("<b><annotation key1=\"value1\">a</annotation></b>")

            assertThat(actual.text).isEqualTo("a")
            assertThat(actual.spanStyles)
                .containsExactly(
                    AnnotatedString.Range(SpanStyle(fontWeight = FontWeight.Bold), 0, 1)
                )
            assertThat(actual.getStringAnnotations(0, actual.length))
                .containsExactly(AnnotatedString.Range("value1", 0, 1, "key1"))
        }
    }

    fun verify_alignmentSpan() {
        val expected = buildAnnotatedString {
            withStyle(ParagraphStyle(textAlign = TextAlign.Center)) { append("a") }
        }
        val actual =
            buildSpannableString(AlignmentSpan.Standard(Layout.Alignment.ALIGN_CENTER))
                .toAnnotatedString()

        assertThat(actual.text).isEqualTo(expected.text)
        assertThat(actual.paragraphStyles).containsExactlyElementsIn(expected.paragraphStyles)
    }

    fun verify_backgroundColorSpan() {
        val expected = buildAnnotatedString {
            withStyle(SpanStyle(background = Color.Red)) { append("a") }
        }
        val actual =
            buildSpannableString(BackgroundColorSpan(Color.Red.toArgb())).toAnnotatedString()

        assertThat(actual.text).isEqualTo(expected.text)
        assertThat(actual.spanStyles).containsExactlyElementsIn(expected.spanStyles)
    }

    @Test
    fun verify_foregroundColorSpan() {
        val expected = buildAnnotatedString {
            withStyle(SpanStyle(color = Color.Blue)) { append("a") }
        }
        val actual =
            buildSpannableString(ForegroundColorSpan(Color.Blue.toArgb())).toAnnotatedString()

        assertThat(actual.text).isEqualTo(expected.text)
        assertThat(actual.spanStyles).containsExactlyElementsIn(expected.spanStyles)
    }

    @Test
    fun verify_relativeSizeSpan() {
        val expected = buildAnnotatedString {
            withStyle(SpanStyle(fontSize = 0.6f.em)) { append("a") }
        }
        val actual = buildSpannableString(RelativeSizeSpan(0.6f)).toAnnotatedString()

        assertThat(actual.text).isEqualTo(expected.text)
        assertThat(actual.spanStyles).containsExactlyElementsIn(expected.spanStyles)
    }

    @Test
    fun verify_strikeThroughSpan() {
        val expected = buildAnnotatedString {
            withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append("a") }
        }
        val actual = buildSpannableString(StrikethroughSpan()).toAnnotatedString()

        assertThat(actual.text).isEqualTo(expected.text)
        assertThat(actual.spanStyles).containsExactlyElementsIn(expected.spanStyles)
    }

    @Test
    fun verify_styleSpan() {
        val expected = buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)) {
                append("a")
            }
        }
        val actual = buildSpannableString(StyleSpan(Typeface.BOLD_ITALIC)).toAnnotatedString()

        assertThat(actual.text).isEqualTo(expected.text)
        assertThat(actual.spanStyles).containsExactlyElementsIn(expected.spanStyles)
    }

    fun verify_subscriptSpan() {
        val expected = buildAnnotatedString {
            withStyle(SpanStyle(baselineShift = BaselineShift.Subscript)) { append("a") }
        }
        val actual = buildSpannableString(SubscriptSpan()).toAnnotatedString()

        assertThat(actual.text).isEqualTo(expected.text)
        assertThat(actual.spanStyles).containsExactlyElementsIn(expected.spanStyles)
    }

    @Test
    fun verify_superScriptSpan() {
        val expected = buildAnnotatedString {
            withStyle(SpanStyle(baselineShift = BaselineShift.Superscript)) { append("a") }
        }
        val actual = buildSpannableString(SuperscriptSpan()).toAnnotatedString()

        assertThat(actual.text).isEqualTo(expected.text)
        assertThat(actual.spanStyles).containsExactlyElementsIn(expected.spanStyles)
    }

    @Test
    fun verify_typefaceSpan() {
        val expected = buildAnnotatedString {
            withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append("a") }
        }
        val actual = buildSpannableString(TypefaceSpan("monospace")).toAnnotatedString()

        assertThat(actual.text).isEqualTo(expected.text)
        assertThat(actual.spanStyles).containsExactlyElementsIn(expected.spanStyles)
    }

    @Test
    fun verify_underlineSpan() {
        val expected = buildAnnotatedString {
            withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) { append("a") }
        }
        val actual = buildSpannableString(UnderlineSpan()).toAnnotatedString()

        assertThat(actual.text).isEqualTo(expected.text)
        assertThat(actual.spanStyles).containsExactlyElementsIn(expected.spanStyles)
    }

    @Test
    fun verify_urlSpan() {
        val spannable = SpannableStringBuilder()
        spannable.append("a", URLSpan("url"), Spanned.SPAN_INCLUSIVE_INCLUSIVE)

        val expected = buildAnnotatedString {
            withLink(LinkAnnotation.Url("url", null)) { append("a") }
        }
        assertThat(spannable.toAnnotatedString().text).isEqualTo(expected.text)
        assertThat(spannable.toAnnotatedString().getLinkAnnotations(0, 1))
            .containsExactlyElementsIn(expected.getLinkAnnotations(0, 1))
    }

    @Test
    fun verify_bulletSpanInternal() {
        val spannable = SpannableStringBuilder()
        spannable.append(
            "a",
            BulletSpanWithLevel(Bullet.Default, 1, 0),
            Spanned.SPAN_INCLUSIVE_INCLUSIVE,
        )

        val expected = buildAnnotatedString {
            withStyle(
                ParagraphStyle(
                    textIndent = TextIndent(Bullet.DefaultIndentation, Bullet.DefaultIndentation)
                )
            ) {
                append("a")
                addBullet(Bullet.Default, 0, 1)
            }
        }
        assertThat(spannable.toAnnotatedString().text).isEqualTo(expected.text)
        assertThat(spannable.toAnnotatedString().annotations)
            .containsExactlyElementsIn(expected.annotations)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun link_appliesColorFromHtmlTag() {
        val stringWithColoredLink = "<span style=\"color:blue\"><a href=\"url\">link</a></span>"
        val annotatedString = AnnotatedString.fromHtml(stringWithColoredLink)

        rule.setContent { BasicText(text = annotatedString) }

        rule
            .onNode(hasClickAction(), useUnmergedTree = true)
            .captureToImage()
            .assertContainsColor(Color.Blue)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun link_appliesColorFromHtmlTag_rightMostAlwaysWinsInNestedStyling() {
        val stringWithColoredLink = "<span style=\"color:blue\">text<a href=\"url\">link</a></span>"
        val annotatedString =
            AnnotatedString.fromHtml(
                stringWithColoredLink,
                TextLinkStyles(SpanStyle(color = Color.Green)),
            )

        rule.setContent { BasicText(text = annotatedString) }

        // b/347661747 closing tags always win in fromHtml method therefore nested styling is not
        // fully supported.
        rule
            .onNodeWithText("text", substring = true)
            .captureToImage()
            .assertContainsColor(Color.Blue)
            .assertDoesNotContainColor(Color.Green)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun link_appliesColorFromMethod_whenNoNestedStyling() {
        val stringWithColoredLink = "<a href=\"url\">link</a>"
        val annotatedString =
            AnnotatedString.fromHtml(
                stringWithColoredLink,
                TextLinkStyles(SpanStyle(color = Color.Green)),
            )

        rule.setContent { BasicText(text = annotatedString) }

        // b/347661747 closing tags always win in fromHtml method therefore nested styling is not
        // fully supported.
        rule.onNodeWithText("link").captureToImage().assertContainsColor(Color.Green)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun link_mergesDecorationFromMethod() {
        val stringWithColoredLink = "<span style=\"color:blue\"><a href=\"url\">link</a></span>"
        val annotatedString =
            AnnotatedString.fromHtml(
                stringWithColoredLink,
                TextLinkStyles(SpanStyle(background = Color.Red)),
            )

        rule.setContent { BasicText(text = annotatedString) }

        rule
            .onNode(hasClickAction(), useUnmergedTree = true)
            .captureToImage()
            .assertContainsColor(Color.Blue)
            .assertContainsColor(Color.Red)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun linkAnnotation_constructedFromMethodArguments() {
        val stringWithLink = "<a href=\"url\">link</a>"
        val annotatedString =
            AnnotatedString.fromHtml(
                stringWithLink,
                TextLinkStyles(
                    style = SpanStyle(color = Color.Red),
                    focusedStyle = SpanStyle(color = Color.Green),
                    hoveredStyle = SpanStyle(color = Color.Blue),
                    pressedStyle = SpanStyle(color = Color.Gray),
                ),
                linkInteractionListener = {},
            )

        val link = annotatedString.getLinkAnnotations(0, 4).first().item as LinkAnnotation.Url
        assertThat(link.url).isEqualTo("url")
        assertThat(link.styles?.style).isEqualTo(SpanStyle(color = Color.Red))
        assertThat(link.styles?.focusedStyle).isEqualTo(SpanStyle(color = Color.Green))
        assertThat(link.styles?.hoveredStyle).isEqualTo(SpanStyle(color = Color.Blue))
        assertThat(link.styles?.pressedStyle).isEqualTo(SpanStyle(color = Color.Gray))
        assertThat(link.linkInteractionListener).isNotNull()
    }

    @Test
    fun fromHtml_condensed_appliesFontFamilyAndBoldItalic() {
        val html =
            AnnotatedString.fromHtml(
                "<font face=\"sans-serif-condensed\">plain <b>bold</b> <i>italic</i></font>"
            )
        val fontFamilies = html.spanStyles.mapNotNull { it.item.fontFamily }.distinct()
        assertThat(fontFamilies)
            .containsExactly(FontFamily(Typeface.create("sans-serif-condensed", Typeface.NORMAL)))
        assertThat(html.spanStyles.mapNotNull { it.item.fontWeight }).contains(FontWeight.Bold)
        assertThat(html.spanStyles.mapNotNull { it.item.fontStyle }).contains(FontStyle.Italic)
    }

    @Test
    @SdkSuppress(minSdkVersion = 28)
    fun fromHtml_medium_resolves500PlainAndItalic_and700Bold_inBothNestingOrders() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = createFontFamilyResolver(context)

        val innerBold =
            AnnotatedString.fromHtml(
                "<font face=\"sans-serif-medium\"><b>bold</b> plain <i>italic</i></font>"
            )
        val outerBold =
            AnnotatedString.fromHtml("<b>plain <font face=\"sans-serif-medium\">bold</font></b>")

        val innerSpans = resolveSpanTypefaces(innerBold, TextStyle.Default, resolver, context)
        val outerSpans = resolveSpanTypefaces(outerBold, TextStyle.Default, resolver, context)

        assertThat(innerSpans.typefaceAt(0).weight).isEqualTo(700)
        assertThat(innerSpans.typefaceAt(5).weight).isEqualTo(500)
        val italicTf = innerSpans.typefaceAt(11)
        assertThat(italicTf.weight).isEqualTo(500)
        assertThat(italicTf.isItalic).isTrue()

        assertThat(outerSpans.typefaceAt(6).weight).isEqualTo(700)
    }

    @Test
    fun fromHtml_unknownFontFace_emitsNoFontFamily() {
        val html = AnnotatedString.fromHtml("<font face=\"unknown-nonexistent-font\">a</font>")
        assertThat(html.text).isEqualTo("a")
        assertThat(html.spanStyles.mapNotNull { it.item.fontFamily }).isEmpty()
    }

    @Test
    fun fromHtml_captionSerifAndCondensed_resolvesBoldAndItalic() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val captionSerif = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
        val html =
            "1. Caption Serif: Normal <b>Bold</b> <i>Italic</i> <b><i>Both</i></b><br>" +
                "<font face=\"unknown\">2. face=\"unknown\": Normal <b>Bold</b> <i>Italic</i> <b><i>Both</i></b></font><br>" +
                "<font face=\"sans-serif-condensed\">3. condensed: Normal <b>Bold</b> <i>Italic</i> <b><i>Both</i></b></font>"
        val annotated = AnnotatedString.fromHtml(html)
        val composeStyle = TextStyle(fontFamily = FontFamily(captionSerif))
        val resolver = createFontFamilyResolver(context)

        val resolvedSpans = resolveSpanTypefaces(annotated, composeStyle, resolver, context)
        for (token in listOf("Normal", "Bold", "Italic", "Both")) {
            var pos = annotated.text.indexOf(token)
            var seen = 0
            while (pos >= 0) {
                seen++
                val tf = resolvedSpans.typefaceAt(pos)
                val expectBold = token == "Bold" || token == "Both"
                val expectItalic = token == "Italic" || token == "Both"
                if (Build.VERSION.SDK_INT >= 28) {
                    val expectWeight = if (expectBold) 700 else 400
                    assertThat(tf.weight).isEqualTo(expectWeight)
                } else {
                    assertThat(tf.isBold).isEqualTo(expectBold)
                }
                assertThat(tf.isItalic).isEqualTo(expectItalic)
                pos = annotated.text.indexOf(token, pos + token.length)
            }
            assertThat(seen).isEqualTo(3)
        }
        val condensedTf = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
        val resolvedCondensed = resolvedSpans.typefaceAt(annotated.text.lastIndexOf("Normal"))
        assertThat(resolvedCondensed.isBold).isFalse()
        assertThat(resolvedCondensed.isItalic).isFalse()
        if (Build.VERSION.SDK_INT >= 28) {
            assertThat(resolvedCondensed).isEqualTo(condensedTf)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 28)
    fun fromHtml_light_resolves300And700_inBothNestingOrders() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = createFontFamilyResolver(context)

        val innerBold =
            AnnotatedString.fromHtml("<font face=\"sans-serif-light\">light <b>bold</b></font>")
        val outerBold =
            AnnotatedString.fromHtml("<b>plain <font face=\"sans-serif-light\">bold</font></b>")

        val innerSpans = resolveSpanTypefaces(innerBold, TextStyle.Default, resolver, context)
        val outerSpans = resolveSpanTypefaces(outerBold, TextStyle.Default, resolver, context)

        assertThat(innerSpans.typefaceAt(0).weight).isEqualTo(300)
        assertThat(innerSpans.typefaceAt(6).weight).isEqualTo(700)
        assertThat(outerSpans.typefaceAt(6).weight).isEqualTo(700)
    }

    @Test
    fun fromHtml_weightedFontFace_andNestedUnderlineBold_setsExpectedWeights() {
        val medium = AnnotatedString.fromHtml("<font face=\"sans-serif-medium\">medium</font>")
        assertThat(medium.spanStyles.mapNotNull { it.item.fontWeight })
            .containsExactly(FontWeight.Medium)

        val light = AnnotatedString.fromHtml("<font face=\"sans-serif-light\">light</font>")
        assertThat(light.spanStyles.mapNotNull { it.item.fontWeight })
            .containsExactly(FontWeight.Light)

        val nestedUnderlineBold =
            AnnotatedString.fromHtml("<u><b><font face=\"sans-serif-medium\">bold</font></b></u>")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = createFontFamilyResolver(context)
        val resolved =
            resolveSpanTypefaces(nestedUnderlineBold, TextStyle.Default, resolver, context)
        val tf = resolved.typefaceAt(0)
        assertThat(tf.isBold).isTrue()
        if (Build.VERSION.SDK_INT >= 28) {
            assertThat(tf.weight).isEqualTo(700)
        }
    }

    @Test
    fun fromHtml_nonOverlappingStyleSpanAndTypefaceSpan_preservesSpanOrder() {
        val annotated = AnnotatedString.fromHtml("<b>a</b> <font face=\"serif\">b</font>")
        assertThat(annotated.spanStyles.map { it.start to it.end })
            .containsExactly(0 to 1, 2 to 3)
            .inOrder()
        assertThat(annotated.spanStyles[0].item.fontWeight).isEqualTo(FontWeight.Bold)
        assertThat(annotated.spanStyles[1].item.fontFamily).isEqualTo(FontFamily.Serif)
    }

    @Test
    fun fromHtml_unweightedTypefaceWithBold_doesNotReapplyStyleSpan() {
        val condensed =
            AnnotatedString.fromHtml("<font face=\"sans-serif-condensed\"><b>bold</b></font>")
        assertThat(condensed.spanStyles.count { it.item.fontWeight == FontWeight.Bold })
            .isEqualTo(1)
        assertThat(condensed.spanStyles.single { it.item.fontFamily != null }.item.fontWeight)
            .isNull()
    }

    @Test
    fun fromHtml_overlappingUnderlineAndStrikethrough_combinesTextDecorations() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = createFontFamilyResolver(context)

        for (html in
            listOf(
                "<u><s>text</s></u>",
                "<s><u>text</u></s>",
                "<u><s><u>text</u></s></u>",
                "<u><del>text</del></u>",
                "<u><span style=\"text-decoration:line-through\">text</span></u>",
            )) {
            val annotated = AnnotatedString.fromHtml(html)
            assertThat(annotated.text).isEqualTo("text")
            val decorations = resolveTextDecorations(annotated, resolver, context)
            for (index in annotated.text.indices) {
                assertThat(decorations.at(index)).isEqualTo(true to true)
            }
        }
    }

    @Test
    fun toAnnotatedString_partialOverlapUnderlineAndStrikethrough_combinesOnlyOverlap() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = createFontFamilyResolver(context)
        val spannable =
            SpannableStringBuilder("0123456789").apply {
                setSpan(UnderlineSpan(), 2, 7, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(StrikethroughSpan(), 4, 9, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }

        val annotated = spannable.toAnnotatedString()
        val decorations = resolveTextDecorations(annotated, resolver, context)

        assertThat(decorations.at(0)).isEqualTo(false to false)
        assertThat(decorations.at(1)).isEqualTo(false to false)
        assertThat(decorations.at(2)).isEqualTo(true to false)
        assertThat(decorations.at(3)).isEqualTo(true to false)
        assertThat(decorations.at(4)).isEqualTo(true to true)
        assertThat(decorations.at(5)).isEqualTo(true to true)
        assertThat(decorations.at(6)).isEqualTo(true to true)
        assertThat(decorations.at(7)).isEqualTo(false to true)
        assertThat(decorations.at(8)).isEqualTo(false to true)
        assertThat(decorations.at(9)).isEqualTo(false to false)
    }

    @Test
    fun fromHtml_nonOverlappingUnderlineAndStrikethrough_doesNotCombine() {
        val annotated = AnnotatedString.fromHtml("<u>a</u> <s>b</s>")
        assertThat(annotated.text).isEqualTo("a b")
        assertThat(annotated.spanStyles)
            .containsExactly(
                AnnotatedString.Range(SpanStyle(textDecoration = TextDecoration.Underline), 0, 1),
                AnnotatedString.Range(SpanStyle(textDecoration = TextDecoration.LineThrough), 2, 3),
            )
            .inOrder()
    }

    private class ResolvedParagraphDecorations(
        private val spans: List<Pair<IntRange, TextDecorationSpan>>
    ) {
        fun at(index: Int): Pair<Boolean, Boolean> {
            val paint = TextPaint()
            for ((range, span) in spans) {
                if (index in range) {
                    span.updateDrawState(paint)
                }
            }
            return paint.isUnderlineText to paint.isStrikeThruText
        }
    }

    private fun resolveTextDecorations(
        annotated: AnnotatedString,
        resolver: FontFamily.Resolver,
        context: android.content.Context,
    ): ResolvedParagraphDecorations {
        val intrinsics =
            AndroidParagraphIntrinsics(
                text = annotated.text,
                style = TextStyle.Default,
                annotations = annotated.spanStyles,
                placeholders = emptyList(),
                fontFamilyResolver = resolver,
                defaultLocaleList = LocaleList("en-US"),
                density = Density(context),
                softWrap = true,
            )
        val spanned = intrinsics.charSequence as Spanned
        val spans =
            spanned.getSpans(0, spanned.length, TextDecorationSpan::class.java).map { span ->
                (spanned.getSpanStart(span) until spanned.getSpanEnd(span)) to span
            }
        return ResolvedParagraphDecorations(spans)
    }

    private class ResolvedParagraphTypefaces(
        private val baseTypeface: Typeface,
        private val spans: List<Pair<IntRange, Typeface>>,
    ) {
        fun typefaceAt(index: Int): Typeface {
            return spans.lastOrNull { index in it.first }?.second ?: baseTypeface
        }
    }

    private fun resolveSpanTypefaces(
        annotated: AnnotatedString,
        baseStyle: TextStyle,
        resolver: FontFamily.Resolver,
        context: android.content.Context,
    ): ResolvedParagraphTypefaces {
        val intrinsics =
            AndroidParagraphIntrinsics(
                text = annotated.text,
                style = baseStyle,
                annotations = annotated.spanStyles,
                placeholders = emptyList(),
                fontFamilyResolver = resolver,
                defaultLocaleList = LocaleList("en-US"),
                density = Density(context),
                softWrap = true,
            )
        val spanned = intrinsics.charSequence as Spanned
        assertThat(intrinsics.textPaint.isFakeBoldText).isFalse()
        assertThat(intrinsics.textPaint.textSkewX).isEqualTo(0f)
        val spans =
            spanned.getSpans(0, spanned.length, ComposeTypefaceSpan::class.java).map { span ->
                (spanned.getSpanStart(span) until spanned.getSpanEnd(span)) to span.typeface
            }
        return ResolvedParagraphTypefaces(intrinsics.textPaint.typeface ?: Typeface.DEFAULT, spans)
    }

    private fun buildSpannableString(span: Any) =
        SpannableStringBuilder().also { it.append("a", span, Spanned.SPAN_INCLUSIVE_INCLUSIVE) }
}
