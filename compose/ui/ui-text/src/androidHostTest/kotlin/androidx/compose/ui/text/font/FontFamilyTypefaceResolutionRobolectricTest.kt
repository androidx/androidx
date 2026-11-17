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

package androidx.compose.ui.text.font

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.text.Spanned
import androidx.compose.ui.text.AndroidComposeUiTextFlags
import androidx.compose.ui.text.AndroidParagraphIntrinsics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.InternalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.android.style.TypefaceSpan as ComposeTypefaceSpan
import androidx.compose.ui.text.featureFlagTest
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.platform.AndroidTypefaceWrapper
import androidx.compose.ui.unit.Density
import androidx.core.content.res.ResourcesCompat
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [24, 26, 27, 28, 35, 36])
class FontFamilyTypefaceResolutionRobolectricTest {

    private val context: Context
        get() = RuntimeEnvironment.getApplication()

    @OptIn(ExperimentalTextApi::class, InternalTextApi::class)
    @Test
    fun wrappers_equalityFlagOffAndResolution_acrossApi24To36() {
        val serif = Typeface.SERIF
        val family1 = FontFamily(serif) as LoadedFontFamily
        val family2 = FontFamily(serif) as LoadedFontFamily
        val wrapped1 = FontFamily(Typeface(serif)) as LoadedFontFamily

        assertThat(family1).isEqualTo(family2)
        assertThat(family1.hashCode()).isEqualTo(family2.hashCode())
        assertThat(family1).isEqualTo(wrapped1)
        assertThat(family1.hashCode()).isEqualTo(wrapped1.hashCode())
        assertThat(family1.typeface).isInstanceOf(AndroidTypefaceWrapper::class.java)

        val resolver = createFontFamilyResolver(context)
        val fastPath =
            resolver.resolveAsTypeface(family1, FontWeight.Normal, FontStyle.Normal).value
        if (Build.VERSION.SDK_INT < 28) {
            assertThat(fastPath).isSameInstanceAs(serif)
        } else {
            assertThat(fastPath).isNotNull()
        }

        val resolvedBold =
            resolver.resolveAsTypeface(family1, FontWeight.Bold, FontStyle.Normal).value
        val resolvedItalic =
            resolver.resolveAsTypeface(family1, FontWeight.Medium, FontStyle.Italic).value
        val wrappedBold =
            resolver.resolveAsTypeface(wrapped1, FontWeight.Bold, FontStyle.Normal).value
        assertThat(resolvedBold).isNotNull()
        assertThat(resolvedItalic).isNotNull()
        assertThat(wrappedBold).isEqualTo(resolvedBold)

        featureFlagTest(AndroidComposeUiTextFlags::isFontFamilyTypefaceResolutionEnabled, false) {
            val uncachedResolver = emptyCacheFontFamilyResolver(context)
            val flaggedOff =
                uncachedResolver.resolveAsTypeface(family1, FontWeight.Bold, FontStyle.Italic).value
            assertThat(flaggedOff).isSameInstanceAs(serif)
        }
    }

    @Test
    @Config(sdk = [24])
    fun fromHtml_emitsExpectedWeightedSpanStyles_onApi24() {
        val medium = AnnotatedString.fromHtml("<font face=\"sans-serif-medium\">a</font>")
        assertThat(medium.spanStyles.mapNotNull { it.item.fontWeight })
            .containsExactly(FontWeight.Medium)

        val light = AnnotatedString.fromHtml("<font face=\"sans-serif-light\">a</font>")
        assertThat(light.spanStyles.mapNotNull { it.item.fontWeight })
            .containsExactly(FontWeight.Light)
    }

    @OptIn(ExperimentalTextApi::class)
    @Test
    fun fromHtml_whenFlagDisabled_restoresLegacyWeightedFontFaceSpanStyles() {
        featureFlagTest(AndroidComposeUiTextFlags::isFontFamilyTypefaceResolutionEnabled, false) {
            val annotated =
                AnnotatedString.fromHtml("<font face=\"sans-serif-medium\"><b>bold</b></font>")
            val typefaceSpanStyle = annotated.spanStyles.single { it.item.fontFamily != null }.item
            assertThat(typefaceSpanStyle.fontWeight).isNull()
            assertThat(typefaceSpanStyle.fontStyle).isNull()
            assertThat(annotated.spanStyles.count { it.item.fontWeight == FontWeight.Bold })
                .isEqualTo(1)
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SdkSuppress(minSdkVersion = 26)
@Config(manifest = Config.NONE, sdk = [26, 27, 28, 35, 36])
class FontFamilyTypefaceNativeGraphicsRobolectricTest {

    private val context: Context
        get() = RuntimeEnvironment.getApplication()

    @OptIn(InternalTextApi::class)
    @Test
    fun pixelMath_matchesRealBoldAndItalic_notFakeOrDoubleBoldOrFakeItalic() {
        val resolver = emptyCacheFontFamilyResolver(context)
        val captionSerif = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
        val condensed = Typeface.create("sans-serif-condensed", Typeface.NORMAL)

        for ((label, baseTf) in listOf("SERIF" to captionSerif, "CONDENSED" to condensed)) {
            val family = FontFamily(baseTf)
            val composeBold =
                resolver.resolveAsTypeface(family, FontWeight.Bold, FontStyle.Normal).value
            val composeItalic =
                resolver.resolveAsTypeface(family, FontWeight.Normal, FontStyle.Italic).value
            val composeBoth =
                resolver.resolveAsTypeface(family, FontWeight.Bold, FontStyle.Italic).value

            val tvBold = Typeface.create(baseTf, Typeface.BOLD)
            val tvItalic = Typeface.create(baseTf, Typeface.ITALIC)
            val tvBoth = Typeface.create(baseTf, Typeface.BOLD_ITALIC)

            val composeBoldBmp = renderSample(composeBold, "Bold aa ff")
            val tvBoldBmp = renderSample(tvBold, "Bold aa ff")
            val fakeBoldBmp = renderSample(baseTf, "Bold aa ff", fakeBold = true)
            val doubleBoldBmp = renderSample(tvBold, "Bold aa ff", fakeBold = true)

            assertWithMessage("$label Bold vs TV")
                .that(countDiffPixels(composeBoldBmp, tvBoldBmp))
                .isEqualTo(0)
            assertWithMessage("$label Bold vs FakeBold")
                .that(countDiffPixels(composeBoldBmp, fakeBoldBmp))
                .isGreaterThan(0)
            assertWithMessage("$label Bold vs DoubleBold")
                .that(countDiffPixels(composeBoldBmp, doubleBoldBmp))
                .isGreaterThan(0)
            assertWithMessage("$label DoubleBold mass")
                .that(inkedMass(doubleBoldBmp))
                .isGreaterThan(inkedMass(composeBoldBmp))

            val composeItalicBmp = renderSample(composeItalic, "Italic aa ff")
            val tvItalicBmp = renderSample(tvItalic, "Italic aa ff")
            val fakeItalicBmp = renderSample(baseTf, "Italic aa ff", skewX = -0.25f)

            assertWithMessage("$label Italic vs TV")
                .that(countDiffPixels(composeItalicBmp, tvItalicBmp))
                .isEqualTo(0)
            assertWithMessage("$label Italic vs FakeItalic")
                .that(countDiffPixels(composeItalicBmp, fakeItalicBmp))
                .isGreaterThan(0)

            val composeBothBmp = renderSample(composeBoth, "Both aa ff")
            val tvBothBmp = renderSample(tvBoth, "Both aa ff")
            val doubleBothBmp = renderSample(tvBoth, "Both aa ff", fakeBold = true)

            assertWithMessage("$label Both vs TV")
                .that(countDiffPixels(composeBothBmp, tvBothBmp))
                .isEqualTo(0)
            assertWithMessage("$label Both vs DoubleBold")
                .that(countDiffPixels(composeBothBmp, doubleBothBmp))
                .isGreaterThan(0)
        }

        val html = AnnotatedString.fromHtml("Normal <b>Bold</b> <i>Italic</i> <b><i>Both</i></b>")
        val intrinsics =
            AndroidParagraphIntrinsics(
                text = html.text,
                style = TextStyle(fontFamily = FontFamily(captionSerif)),
                annotations = html.spanStyles,
                placeholders = emptyList(),
                fontFamilyResolver = resolver,
                defaultLocaleList = LocaleList("en-US"),
                density = Density(1f),
                softWrap = true,
            )
        assertThat(intrinsics.textPaint.isFakeBoldText).isFalse()
        assertThat(intrinsics.textPaint.textSkewX).isEqualTo(0f)
    }

    @OptIn(InternalTextApi::class)
    @Test
    fun typefaceCompatBackport_rendersDistinctWeightsOnApi26To27AndApi28Plus() {
        val resolver = emptyCacheFontFamilyResolver(context)
        val family = FontFamily(Typeface.SANS_SERIF)
        val w300 = resolver.resolveAsTypeface(family, FontWeight.W300, FontStyle.Normal).value
        val w400 = resolver.resolveAsTypeface(family, FontWeight.W400, FontStyle.Normal).value
        val w700 = resolver.resolveAsTypeface(family, FontWeight.W700, FontStyle.Normal).value
        val w900 = resolver.resolveAsTypeface(family, FontWeight.W900, FontStyle.Normal).value

        val m300 = inkedMass(renderSample(w300, "Weight Sample"))
        val m400 = inkedMass(renderSample(w400, "Weight Sample"))
        val m700 = inkedMass(renderSample(w700, "Weight Sample"))
        val m900 = inkedMass(renderSample(w900, "Weight Sample"))
        assertWithMessage("W400 > W300 on API ${Build.VERSION.SDK_INT}")
            .that(m400)
            .isGreaterThan(m300)
        assertWithMessage("W700 > W400 on API ${Build.VERSION.SDK_INT}")
            .that(m700)
            .isGreaterThan(m400)
        assertWithMessage("W900 >= W700 on API ${Build.VERSION.SDK_INT}").that(m900).isAtLeast(m700)
    }

    @Test
    fun fontFamilyTypeface_resolvesWeightsAndSlant_evenWithFontSynthesisNone() {
        val resolver = createFontFamilyResolver(context)
        val family = FontFamily(Typeface.SANS_SERIF)

        assertThat(
                resolver
                    .resolveAsTypeface(
                        family,
                        FontWeight.Normal,
                        FontStyle.Normal,
                        FontSynthesis.None,
                    )
                    .value
            )
            .isSameInstanceAs(Typeface.SANS_SERIF)
        assertThat(
                resolver
                    .resolveAsTypeface(
                        FontFamily(Typeface.SERIF),
                        FontWeight.Normal,
                        FontStyle.Normal,
                        FontSynthesis.None,
                    )
                    .value
            )
            .isSameInstanceAs(Typeface.SERIF)

        val bold =
            resolver
                .resolveAsTypeface(family, FontWeight.Bold, FontStyle.Normal, FontSynthesis.None)
                .value
        val italic =
            resolver
                .resolveAsTypeface(family, FontWeight.Normal, FontStyle.Italic, FontSynthesis.None)
                .value
        assertThat(bold.isBold).isTrue()
        assertThat(italic.isItalic).isTrue()

        if (Build.VERSION.SDK_INT >= 28) {
            for (w in listOf(100, 300, 400, 500, 700, 900, 1000)) {
                val upright =
                    resolver
                        .resolveAsTypeface(
                            family,
                            FontWeight(w),
                            FontStyle.Normal,
                            FontSynthesis.None,
                        )
                        .value
                assertThat(upright.weight).isEqualTo(w)
                assertThat(upright.isItalic).isFalse()

                val slanted =
                    resolver
                        .resolveAsTypeface(
                            family,
                            FontWeight(w),
                            FontStyle.Italic,
                            FontSynthesis.None,
                        )
                        .value
                assertThat(slanted.weight).isEqualTo(w)
                assertThat(slanted.isItalic).isTrue()
            }

            val mediumTf = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            val mediumFamily = FontFamily(mediumTf)
            assertThat(
                    resolver
                        .resolveAsTypeface(mediumFamily, FontWeight.Medium, FontStyle.Normal)
                        .value
                )
                .isSameInstanceAs(mediumTf)
            assertThat(
                    resolver
                        .resolveAsTypeface(mediumFamily, FontWeight.Normal, FontStyle.Normal)
                        .value
                        .weight
                )
                .isEqualTo(400)
            val mediumItalic =
                resolver.resolveAsTypeface(mediumFamily, FontWeight.Medium, FontStyle.Italic).value
            assertThat(mediumItalic.weight).isEqualTo(500)
            assertThat(mediumItalic.isItalic).isTrue()
            assertThat(
                    resolver
                        .resolveAsTypeface(mediumFamily, FontWeight.Bold, FontStyle.Normal)
                        .value
                        .weight
                )
                .isEqualTo(700)

            val boldFamily = FontFamily(Typeface.DEFAULT_BOLD)
            assertThat(
                    resolver.resolveAsTypeface(boldFamily, FontWeight.Bold, FontStyle.Normal).value
                )
                .isSameInstanceAs(Typeface.DEFAULT_BOLD)
            assertThat(
                    resolver
                        .resolveAsTypeface(boldFamily, FontWeight.Normal, FontStyle.Normal)
                        .value
                        .weight
                )
                .isEqualTo(400)
            assertThat(
                    resolver
                        .resolveAsTypeface(
                            FontFamily(mediumItalic),
                            FontWeight.Normal,
                            FontStyle.Normal,
                        )
                        .value
                        .isItalic
                )
                .isFalse()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 28)
    @Config(sdk = [28, 35, 36])
    fun fontFamilyTypeface_a11yBoldTextAdjustment_preservesBodyVsBoldContrast() {
        val boldTextResolver =
            FontFamilyResolverImpl(
                platformFontLoader = AndroidFontLoader(context),
                platformResolveInterceptor = AndroidFontResolveInterceptor(300),
                typefaceRequestCache = TypefaceRequestCache(),
                fontListFontFamilyTypefaceAdapter =
                    FontListFontFamilyTypefaceAdapter(AsyncTypefaceCache()),
                platformFamilyTypefaceAdapter = PlatformFontFamilyTypefaceAdapter(context),
            )
        val family = FontFamily(Typeface.SANS_SERIF)

        val body = boldTextResolver.resolveAsTypeface(family, FontWeight.Normal).value
        val medium = boldTextResolver.resolveAsTypeface(family, FontWeight.Medium).value
        val bold = boldTextResolver.resolveAsTypeface(family, FontWeight.Bold).value

        assertThat(body.weight).isEqualTo(700)
        assertThat(medium.weight).isEqualTo(800)
        assertThat(bold.weight).isEqualTo(1000)
        assertThat(bold.weight).isGreaterThan(body.weight)
    }

    @Suppress("DEPRECATION")
    @Test
    fun bridgeFontLoader_resolvesLoadedTypefaceWithAndWithoutContext() {
        val noopLoader =
            object : Font.ResourceLoader {
                @Deprecated("Deprecated in Java", ReplaceWith("Typeface.DEFAULT"))
                override fun load(font: Font): Any = Typeface.DEFAULT
            }
        val family = FontFamily(Typeface.SERIF)
        val expectedBold = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        for (resolver in
            listOf(
                createFontFamilyResolver(noopLoader, context),
                createFontFamilyResolver(noopLoader),
            )) {
            val bold = resolver.resolveAsTypeface(family, FontWeight.Bold, FontStyle.Normal).value
            assertThat(
                    countDiffPixels(renderSample(bold, "Bold"), renderSample(expectedBold, "Bold"))
                )
                .isEqualTo(0)
        }
        val contextResolver = createFontFamilyResolver(noopLoader, context)
        if (Build.VERSION.SDK_INT >= 28) {
            val light =
                contextResolver.resolveAsTypeface(family, FontWeight.W300, FontStyle.Normal).value
            assertThat(light.weight).isEqualTo(300)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 28)
    @Config(sdk = [28, 35, 36])
    fun variableFont_resolvesBaseAndDerivedWeights_withoutRedundantCreation() {
        val baseVariable =
            requireNotNull(
                ResourcesCompat.getFont(context, androidx.testutils.fonts.R.font.variable_font)
            )
        val boldVariable = Typeface.create(baseVariable, 700, false)
        assertThat(baseVariable.weight).isEqualTo(100)
        assertThat(boldVariable.weight).isEqualTo(700)

        val resolver = createFontFamilyResolver(context)
        val baseFamily = FontFamily(baseVariable)
        assertThat(resolver.resolveAsTypeface(baseFamily, FontWeight.W100, FontStyle.Normal).value)
            .isSameInstanceAs(baseVariable)
        val baseAsBold =
            resolver.resolveAsTypeface(baseFamily, FontWeight.Bold, FontStyle.Normal).value
        assertThat(baseAsBold.weight).isEqualTo(700)
        assertThat(
                countDiffPixels(renderSample(baseAsBold, "Var"), renderSample(baseVariable, "Var"))
            )
            .isGreaterThan(0)

        val boldFamily = FontFamily(boldVariable)
        assertThat(resolver.resolveAsTypeface(boldFamily, FontWeight.Bold, FontStyle.Normal).value)
            .isSameInstanceAs(boldVariable)
        val boldAsNormal =
            resolver.resolveAsTypeface(boldFamily, FontWeight.Normal, FontStyle.Normal).value
        assertThat(boldAsNormal.weight).isEqualTo(400)
        assertThat(boldAsNormal).isNotSameInstanceAs(boldVariable)
    }

    @Test
    fun fromHtml_fixesComment9Repro_condensedMediumLightAndBothNestingOrders() {
        val resolver = createFontFamilyResolver(context)
        val captionSerif = Typeface.create(Typeface.SERIF, Typeface.NORMAL)

        val comment9Html =
            AnnotatedString.fromHtml(
                "1. Caption Serif: Normal <b>Bold</b> <i>Italic</i> <b><i>Both</i></b>\n" +
                    "<font face=\"unknown\">2. face=\"unknown\": Normal <b>Bold</b> <i>Italic</i> <b><i>Both</i></b></font>\n" +
                    "<font face=\"sans-serif-condensed\">3. condensed: Normal <b>Bold</b> <i>Italic</i> <b><i>Both</i></b></font>"
            )
        val baseStyle = TextStyle(fontFamily = FontFamily(captionSerif))
        val spans = resolveSpanTypefaces(comment9Html, resolver, baseStyle)

        for (token in listOf("Normal", "Bold", "Italic", "Both")) {
            var pos = comment9Html.text.indexOf(token)
            var count = 0
            while (pos >= 0) {
                count++
                val tf = spans.typefaceAt(pos)
                val expectBold = token == "Bold" || token == "Both"
                val expectItalic = token == "Italic" || token == "Both"
                assertThat(tf.isBold).isEqualTo(expectBold)
                assertThat(tf.isItalic).isEqualTo(expectItalic)
                pos = comment9Html.text.indexOf(token, pos + token.length)
            }
            assertThat(count).isEqualTo(3)
        }

        val condensedNormalIdx = comment9Html.text.lastIndexOf("Normal")
        val condensedTf = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
        val resolvedCondensed = spans.typefaceAt(condensedNormalIdx)
        if (Build.VERSION.SDK_INT >= 28) {
            assertThat(resolvedCondensed).isEqualTo(condensedTf)
        } else {
            assertThat(renderSample(resolvedCondensed, "A"))
                .isEqualTo(renderSample(condensedTf, "A"))
        }

        val mediumInnerBold =
            AnnotatedString.fromHtml("<font face=\"sans-serif-medium\"><b>bold</b> plain</font>")
        val mediumOuterBold =
            AnnotatedString.fromHtml("<b>plain <font face=\"sans-serif-medium\">bold</font></b>")
        val mediumItalic =
            AnnotatedString.fromHtml("<font face=\"sans-serif-medium\"><i>italic</i></font>")
        val lightHtml =
            AnnotatedString.fromHtml("<font face=\"sans-serif-light\">light <b>bold</b></font>")
        val partialOverlapHtml =
            AnnotatedString.fromHtml(
                "<b>a <font face=\"sans-serif-medium\">b <i>c</i></font> d</b>"
            )

        val innerSpans = resolveSpanTypefaces(mediumInnerBold, resolver)
        val outerSpans = resolveSpanTypefaces(mediumOuterBold, resolver)
        val italicSpans = resolveSpanTypefaces(mediumItalic, resolver)
        val lightSpans = resolveSpanTypefaces(lightHtml, resolver)
        val partialSpans = resolveSpanTypefaces(partialOverlapHtml, resolver)

        if (Build.VERSION.SDK_INT >= 28) {
            assertThat(innerSpans.typefaceAt(0).weight).isEqualTo(700)
            assertThat(innerSpans.typefaceAt(5).weight).isEqualTo(500)
            assertThat(outerSpans.typefaceAt(6).weight).isEqualTo(700)

            val mediumItalicTf = italicSpans.typefaceAt(0)
            assertThat(mediumItalicTf.weight).isEqualTo(500)
            assertThat(mediumItalicTf.isItalic).isTrue()

            assertThat(lightSpans.typefaceAt(0).weight).isEqualTo(300)
            assertThat(lightSpans.typefaceAt(6).weight).isEqualTo(700)

            assertThat(partialSpans.typefaceAt(0).weight).isEqualTo(700)
            assertThat(partialSpans.typefaceAt(2).weight).isEqualTo(700)
            assertThat(partialSpans.typefaceAt(2).isItalic).isFalse()
            assertThat(partialSpans.typefaceAt(4).weight).isEqualTo(700)
            assertThat(partialSpans.typefaceAt(4).isItalic).isTrue()
            assertThat(partialSpans.typefaceAt(6).weight).isEqualTo(700)
            assertThat(partialSpans.typefaceAt(6).isItalic).isFalse()
        } else {
            assertThat(innerSpans.typefaceAt(0).isBold).isTrue()
            assertThat(outerSpans.typefaceAt(6).isBold).isTrue()
            assertThat(italicSpans.typefaceAt(0).isItalic).isTrue()
            assertThat(lightSpans.typefaceAt(6).isBold).isTrue()
            assertThat(partialSpans.typefaceAt(4).isBold).isTrue()
            assertThat(partialSpans.typefaceAt(4).isItalic).isTrue()
        }

        val unknownInsideBold =
            AnnotatedString.fromHtml("<b>a<font face=\"unknown-font\">b</font>c</b>")
        assertThat(unknownInsideBold.spanStyles).hasSize(1)
        assertThat(unknownInsideBold.spanStyles[0].start).isEqualTo(0)
        assertThat(unknownInsideBold.spanStyles[0].end).isEqualTo(3)

        val outerItalicMedium =
            AnnotatedString.fromHtml("<i><font face=\"sans-serif-medium\">italic</font></i>")
        val outerItalicSpans = resolveSpanTypefaces(outerItalicMedium, resolver)
        if (Build.VERSION.SDK_INT >= 28) {
            assertThat(outerItalicSpans.typefaceAt(0).weight).isEqualTo(500)
        }
        assertThat(outerItalicSpans.typefaceAt(0).isItalic).isTrue()
    }

    private fun renderSample(
        typeface: Typeface,
        text: String,
        fakeBold: Boolean = false,
        skewX: Float = 0f,
    ): IntArray {
        val w = 220
        val h = 64
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(android.graphics.Color.BLACK)
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.typeface = typeface
                textSize = 36f
                color = android.graphics.Color.WHITE
                isFakeBoldText = fakeBold
                textSkewX = skewX
            }
        canvas.drawText(text, 12f, 46f, paint)
        return IntArray(w * h).also { bmp.getPixels(it, 0, w, 0, 0, w, h) }
    }

    private fun countDiffPixels(a: IntArray, b: IntArray): Int {
        var diffs = 0
        for (i in a.indices) {
            if (a[i] != b[i]) diffs++
        }
        return diffs
    }

    private fun inkedMass(pixels: IntArray): Long {
        var total = 0L
        for (px in pixels) {
            total += (px and 0xFF)
        }
        return total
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
        resolver: FontFamily.Resolver,
        baseStyle: TextStyle = TextStyle.Default,
    ): ResolvedParagraphTypefaces {
        val intrinsics =
            AndroidParagraphIntrinsics(
                text = annotated.text,
                style = baseStyle,
                annotations = annotated.spanStyles,
                placeholders = emptyList(),
                fontFamilyResolver = resolver,
                defaultLocaleList = LocaleList("en-US"),
                density = Density(1f),
                softWrap = true,
            )
        val spanned = intrinsics.charSequence as Spanned
        val spans =
            spanned.getSpans(0, spanned.length, ComposeTypefaceSpan::class.java).map { span ->
                (spanned.getSpanStart(span) until spanned.getSpanEnd(span)) to span.typeface
            }
        return ResolvedParagraphTypefaces(intrinsics.textPaint.typeface ?: Typeface.DEFAULT, spans)
    }
}
