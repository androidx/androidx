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

package androidx.compose.material3

import androidx.compose.material3.tokens.TypeScaleTokens
import androidx.compose.material3.tokens.TypographyTokens
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class TypographyTest {
    @Test
    fun typography_defaultFontFamily() {
        val typ = Typography()
        assertThat(typ.displayLarge.fontFamily).isEqualTo(TypeScaleTokens.DisplayLargeFont)
        assertThat(typ.displayMedium.fontFamily).isEqualTo(TypeScaleTokens.DisplayMediumFont)
        assertThat(typ.displaySmall.fontFamily).isEqualTo(TypeScaleTokens.DisplaySmallFont)
        assertThat(typ.headlineLarge.fontFamily).isEqualTo(TypeScaleTokens.HeadlineLargeFont)
        assertThat(typ.headlineMedium.fontFamily).isEqualTo(TypeScaleTokens.HeadlineMediumFont)
        assertThat(typ.headlineSmall.fontFamily).isEqualTo(TypeScaleTokens.HeadlineSmallFont)
        assertThat(typ.titleLarge.fontFamily).isEqualTo(TypeScaleTokens.TitleLargeFont)
        assertThat(typ.titleMedium.fontFamily).isEqualTo(TypeScaleTokens.TitleMediumFont)
        assertThat(typ.titleSmall.fontFamily).isEqualTo(TypeScaleTokens.TitleSmallFont)
        assertThat(typ.bodyLarge.fontFamily).isEqualTo(TypeScaleTokens.BodyLargeFont)
        assertThat(typ.bodyMedium.fontFamily).isEqualTo(TypeScaleTokens.BodyMediumFont)
        assertThat(typ.bodySmall.fontFamily).isEqualTo(TypeScaleTokens.BodySmallFont)
        assertThat(typ.labelLarge.fontFamily).isEqualTo(TypeScaleTokens.LabelLargeFont)
        assertThat(typ.labelMedium.fontFamily).isEqualTo(TypeScaleTokens.LabelMediumFont)
        assertThat(typ.labelSmall.fontFamily).isEqualTo(TypeScaleTokens.LabelSmallFont)
    }

    @Test
    fun typography_customFontFamily() {
        val customFontFamily = FontFamily.Cursive
        val typ = Typography(fontFamily = customFontFamily)
        assertThat(typ.displayLarge.fontFamily).isEqualTo(customFontFamily)
        assertThat(typ.displayMedium.fontFamily).isEqualTo(customFontFamily)
        assertThat(typ.displaySmall.fontFamily).isEqualTo(customFontFamily)
        assertThat(typ.headlineLarge.fontFamily).isEqualTo(customFontFamily)
        assertThat(typ.headlineMedium.fontFamily).isEqualTo(customFontFamily)
        assertThat(typ.headlineSmall.fontFamily).isEqualTo(customFontFamily)
        assertThat(typ.titleLarge.fontFamily).isEqualTo(customFontFamily)
        assertThat(typ.titleMedium.fontFamily).isEqualTo(customFontFamily)
        assertThat(typ.titleSmall.fontFamily).isEqualTo(customFontFamily)
        assertThat(typ.bodyLarge.fontFamily).isEqualTo(customFontFamily)
        assertThat(typ.bodyMedium.fontFamily).isEqualTo(customFontFamily)
        assertThat(typ.bodySmall.fontFamily).isEqualTo(customFontFamily)
        assertThat(typ.labelLarge.fontFamily).isEqualTo(customFontFamily)
        assertThat(typ.labelMedium.fontFamily).isEqualTo(customFontFamily)
        assertThat(typ.labelSmall.fontFamily).isEqualTo(customFontFamily)
    }

    @Test
    fun typography_customFontFamily_overrideDefault() {
        val customFontFamily = FontFamily.Cursive
        val typ =
            Typography(
                fontFamily = customFontFamily,
                labelMedium = TextStyle(fontFamily = FontFamily.SansSerif),
            )
        assertThat(typ.labelMedium.fontFamily).isEqualTo(FontFamily.SansSerif)
    }

    @Test
    fun typography_nullValuesWithCustomFont_fallbackToCustomFontTokens() {
        val customFontFamily = FontFamily.Cursive
        val typ = Typography(fontFamily = customFontFamily, displayLarge = null)
        assertThat(typ.displayLarge.fontFamily).isEqualTo(customFontFamily)
    }

    @Test
    fun typography_customFontFamily_mergesWithNullFontFamilyStyles() {
        val customFontFamily = FontFamily.Cursive
        val typ =
            Typography(
                fontFamily = customFontFamily,
                displayLarge = TextStyle(fontWeight = FontWeight.Bold),
            )
        assertThat(typ.displayLarge.fontFamily).isEqualTo(customFontFamily)
        assertThat(typ.displayLarge.fontWeight).isEqualTo(FontWeight.Bold)
    }

    @Test
    fun typography_default_emphasizedStylesUseEmphasizedTokens() {
        val typ = Typography()
        val tokens = TypographyTokens()
        assertThat(typ.displayLargeEmphasized).isEqualTo(tokens.DisplayLargeEmphasized)
        assertThat(typ.displayMediumEmphasized).isEqualTo(tokens.DisplayMediumEmphasized)
        assertThat(typ.displaySmallEmphasized).isEqualTo(tokens.DisplaySmallEmphasized)
        assertThat(typ.headlineLargeEmphasized).isEqualTo(tokens.HeadlineLargeEmphasized)
        assertThat(typ.headlineMediumEmphasized).isEqualTo(tokens.HeadlineMediumEmphasized)
        assertThat(typ.headlineSmallEmphasized).isEqualTo(tokens.HeadlineSmallEmphasized)
        assertThat(typ.titleLargeEmphasized).isEqualTo(tokens.TitleLargeEmphasized)
        assertThat(typ.titleMediumEmphasized).isEqualTo(tokens.TitleMediumEmphasized)
        assertThat(typ.titleSmallEmphasized).isEqualTo(tokens.TitleSmallEmphasized)
        assertThat(typ.bodyLargeEmphasized).isEqualTo(tokens.BodyLargeEmphasized)
        assertThat(typ.bodyMediumEmphasized).isEqualTo(tokens.BodyMediumEmphasized)
        assertThat(typ.bodySmallEmphasized).isEqualTo(tokens.BodySmallEmphasized)
        assertThat(typ.labelLargeEmphasized).isEqualTo(tokens.LabelLargeEmphasized)
        assertThat(typ.labelMediumEmphasized).isEqualTo(tokens.LabelMediumEmphasized)
        assertThat(typ.labelSmallEmphasized).isEqualTo(tokens.LabelSmallEmphasized)
    }

    @Test
    fun typography_default_emphasizedStylesDifferFromBaseline() {
        val typ = Typography()
        baselineStyles.zip(emphasizedStyles).forEach { (baseline, emphasized) ->
            assertThat(emphasized(typ)).isNotEqualTo(baseline(typ))
        }
        assertThat(typ.bodyLargeEmphasized.fontWeight).isEqualTo(FontWeight.Medium)
        assertThat(typ.labelLargeEmphasized.fontWeight).isEqualTo(FontWeight.Bold)
    }

    @Test
    fun typography_customFontFamily_appliesToEmphasizedStyles() {
        val customFontFamily = FontFamily.Cursive
        val typ = Typography(fontFamily = customFontFamily)
        val tokens = TypographyTokens(customFontFamily)
        emphasizedStyles.forEach { assertThat(it(typ).fontFamily).isEqualTo(customFontFamily) }
        assertThat(typ.bodyLargeEmphasized).isEqualTo(tokens.BodyLargeEmphasized)
        assertThat(typ.labelSmallEmphasized).isEqualTo(tokens.LabelSmallEmphasized)
    }

    @Test
    fun typography_baselineOverride_emphasizedStyleKeepsEmphasizedToken() {
        val customBodyLarge = TextStyle(fontFamily = FontFamily.Cursive)
        val typ = Typography(bodyLarge = customBodyLarge)
        assertThat(typ.bodyLarge).isEqualTo(customBodyLarge)
        // Emphasized styles are independent of their baseline style; set them explicitly to
        // customize them.
        assertThat(typ.bodyLargeEmphasized).isEqualTo(TypographyTokens().BodyLargeEmphasized)
    }

    @Test
    fun typography_copyBaselineOnly_keepsEmphasizedStyles() {
        val customEmphasized = TextStyle(fontFamily = FontFamily.Monospace)
        val customBodyLarge = TextStyle(fontFamily = FontFamily.Cursive)
        val typ =
            Typography(bodyLargeEmphasized = customEmphasized).copy(bodyLarge = customBodyLarge)
        assertThat(typ.bodyLarge).isEqualTo(customBodyLarge)
        assertThat(typ.bodyLargeEmphasized).isEqualTo(customEmphasized)
        assertThat(typ.labelLargeEmphasized).isEqualTo(TypographyTokens().LabelLargeEmphasized)
    }

    @Test
    fun typography_copyWithoutArguments_isEqual() {
        val typ = Typography(bodyLargeEmphasized = TextStyle(fontFamily = FontFamily.Monospace))
        assertThat(typ.copy()).isEqualTo(typ)
        assertThat(typ.copy().hashCode()).isEqualTo(typ.hashCode())
    }

    @Test
    fun typography_copyEmphasizedOverride_changesOnlyThatStyle() {
        val typ = Typography()
        val customEmphasized = TextStyle(fontFamily = FontFamily.Monospace)
        val copied = typ.copy(titleSmallEmphasized = customEmphasized)
        assertThat(copied.titleSmallEmphasized).isEqualTo(customEmphasized)
        assertThat(copied.titleSmall).isEqualTo(typ.titleSmall)
        assertThat(copied.bodyLargeEmphasized).isEqualTo(typ.bodyLargeEmphasized)
    }

    @Test
    fun typography_equalsAndHashCode_considerEmphasizedStyles() {
        val typ = Typography()
        val other = typ.copy(labelMediumEmphasized = TextStyle(fontFamily = FontFamily.Monospace))
        assertThat(other).isNotEqualTo(typ)
        assertThat(other.hashCode()).isNotEqualTo(typ.hashCode())
    }

    // The 15-parameter constructor and copy() are hidden for source callers, but code compiled
    // against them still calls them, so their behavior must not change.
    @Test
    fun typography_hidden15ParamConstructor_keepsPreviousBehaviorForPrecompiledCallers() {
        val customBodyLarge = TextStyle(fontFamily = FontFamily.Cursive)
        val baseline = Typography()
        val args = baselineStyles.mapIndexed { i, style ->
            if (i == BodyLargeIndex) customBodyLarge else style(baseline)
        }
        val constructor =
            Typography::class.java.getConstructor(*Array(15) { TextStyle::class.java })

        val typ = constructor.newInstance(*args.toTypedArray())

        baselineStyles.zip(emphasizedStyles).forEachIndexed { index, (b, emphasized) ->
            assertThat(b(typ)).isEqualTo(args[index])
            // Precompiled callers keep getting emphasized styles equal to the baseline styles.
            assertThat(emphasized(typ)).isEqualTo(args[index])
        }
    }

    @Test
    fun typography_hidden15ParamCopy_keepsEmphasizedStylesForPrecompiledCallers() {
        val customEmphasized = TextStyle(fontFamily = FontFamily.Monospace)
        val customBodyLarge = TextStyle(fontFamily = FontFamily.Cursive)
        val typ = Typography(bodyLargeEmphasized = customEmphasized)
        val args = baselineStyles.mapIndexed { i, style ->
            if (i == BodyLargeIndex) customBodyLarge else style(typ)
        }
        val copy = Typography::class.java.getMethod("copy", *Array(15) { TextStyle::class.java })

        val copied = copy.invoke(typ, *args.toTypedArray()) as Typography

        assertThat(copied.bodyLarge).isEqualTo(customBodyLarge)
        emphasizedStyles.forEach { assertThat(it(copied)).isEqualTo(it(typ)) }
    }

    private val baselineStyles: List<(Typography) -> TextStyle> =
        listOf(
            { it.displayLarge },
            { it.displayMedium },
            { it.displaySmall },
            { it.headlineLarge },
            { it.headlineMedium },
            { it.headlineSmall },
            { it.titleLarge },
            { it.titleMedium },
            { it.titleSmall },
            { it.bodyLarge },
            { it.bodyMedium },
            { it.bodySmall },
            { it.labelLarge },
            { it.labelMedium },
            { it.labelSmall },
        )

    private val emphasizedStyles: List<(Typography) -> TextStyle> =
        listOf(
            { it.displayLargeEmphasized },
            { it.displayMediumEmphasized },
            { it.displaySmallEmphasized },
            { it.headlineLargeEmphasized },
            { it.headlineMediumEmphasized },
            { it.headlineSmallEmphasized },
            { it.titleLargeEmphasized },
            { it.titleMediumEmphasized },
            { it.titleSmallEmphasized },
            { it.bodyLargeEmphasized },
            { it.bodyMediumEmphasized },
            { it.bodySmallEmphasized },
            { it.labelLargeEmphasized },
            { it.labelMediumEmphasized },
            { it.labelSmallEmphasized },
        )
}

/** Index of [Typography.bodyLarge] in the constructor and copy() parameter order. */
private const val BodyLargeIndex = 9
