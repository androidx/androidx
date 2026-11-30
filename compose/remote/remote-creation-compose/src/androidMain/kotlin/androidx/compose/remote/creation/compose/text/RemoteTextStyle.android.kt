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

@file:JvmName("RemoteTextStyleKt")
@file:JvmMultifileClass

package androidx.compose.remote.creation.compose.text

import androidx.compose.remote.creation.compose.layout.toRemoteFontFamily
import androidx.compose.remote.creation.compose.layout.toRemoteFontStyle
import androidx.compose.remote.creation.compose.layout.toRemoteFontWeight
import androidx.compose.remote.creation.compose.layout.toRemoteHyphens
import androidx.compose.remote.creation.compose.layout.toRemoteLineBreak
import androidx.compose.remote.creation.compose.layout.toRemoteTextAlign
import androidx.compose.remote.creation.compose.layout.toRemoteTextDecoration
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.toRemoteTextUnit
import androidx.compose.remote.creation.compose.util.fastFilter
import androidx.compose.remote.creation.compose.util.fastFirstOrNull
import androidx.compose.runtime.Stable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontListFontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.ResourceFont
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.TextUnit

/**
 * Converts this Compose [TextStyle] to a [RemoteTextStyle].
 *
 * Preserved properties: `color`, `background`, `fontSize`, `fontWeight`, `fontStyle`,
 * `fontFamily` (generic system families only), `letterSpacing`, `textAlign`, `lineHeight`,
 * `textDecoration`, `lineBreak`, `hyphens`, `fontFeatureSettings`, and font variation settings
 * extracted from [FontListFontFamily].
 *
 * Unmapped [TextStyle] properties without a [RemoteTextStyle] counterpart (such as `brush`,
 * `shadow`, `baselineShift`, `textIndent`, `lineHeightStyle`, `localeList`, `fontSynthesis`,
 * `textDirection`, `textGeometricTransform`, `platformStyle`, `drawStyle`, and `textMotion`) are
 * ignored. Non-generic [androidx.compose.ui.text.font.FontFamily] instances (such as
 * [FontListFontFamily] and `LoadedFontFamily`) map to `fontFamily = null` even when variation
 * settings are extracted from a [FontListFontFamily]. A brush-styled [TextStyle] has
 * [Color.Unspecified] for `color`, producing `color = null`.
 *
 * [TextStyle.fontFeatureSettings] is carried over as [RemoteTextStyle.fontFeatureSettings] and
 * never affects [RemoteTextStyle.fontVariationSettings]. The variation settings are taken from the
 * [Font] in the [FontListFontFamily] that best matches the style's [FontWeight] and [FontStyle],
 * using the same CSS font matching rules as Compose, among the fonts that declare variation
 * settings.
 *
 * @return a [RemoteTextStyle] converted from this [TextStyle]
 * @throws IllegalArgumentException if [TextStyle.fontSize], [TextStyle.letterSpacing], or
 *   [TextStyle.lineHeight] is specified with a [androidx.compose.ui.unit.TextUnitType] other than
 *   [androidx.compose.ui.unit.TextUnitType.Sp] (for example, `Em`).
 */
@Stable
public fun TextStyle.toRemoteTextStyle(): RemoteTextStyle {
    // Maps unspecified color into null as it's not supported in remote compose.
    val color = if (this.color == Color.Unspecified) null else this.color.rc
    val background = if (this.background == Color.Unspecified) null else this.background.rc
    val fontSize =
        if (this.fontSize == TextUnit.Unspecified) null else this.fontSize.toRemoteTextUnit()
    val letterSpacing =
        if (this.letterSpacing == TextUnit.Unspecified) null
        else this.letterSpacing.toRemoteTextUnit()
    val lineHeight =
        if (this.lineHeight == TextUnit.Unspecified) null else this.lineHeight.toRemoteTextUnit()
    val fontVariationSettings =
        (this.fontFamily as? FontListFontFamily)?.matchFontVariationSettings(
            fontWeight = this.fontWeight ?: FontWeight.Normal,
            fontStyle = this.fontStyle ?: FontStyle.Normal,
        )
    return RemoteTextStyle(
        color = color,
        fontSize = fontSize,
        fontWeight = this.fontWeight?.toRemoteFontWeight(),
        fontStyle = this.fontStyle?.toRemoteFontStyle(),
        fontFamily = this.fontFamily?.toRemoteFontFamily(),
        letterSpacing = letterSpacing,
        background = background,
        textAlign = this.textAlign.toRemoteTextAlign(),
        lineHeight = lineHeight,
        textDecoration = this.textDecoration?.toRemoteTextDecoration(),
        lineBreak =
            if (this.lineBreak == LineBreak.Unspecified) RemoteLineBreak.Unspecified
            else this.lineBreak.toRemoteLineBreak(),
        hyphens =
            if (this.hyphens == Hyphens.Unspecified) RemoteHyphens.Unspecified
            else this.hyphens.toRemoteHyphens(),
        fontFeatureSettings = this.fontFeatureSettings,
        fontVariationSettings = fontVariationSettings?.toRemoteFontVariationSettings(),
    )
}

@OptIn(ExperimentalTextApi::class)
private fun Font.extractVariationSettings(): FontVariation.Settings? =
    when (this) {
        is AndroidFont -> variationSettings
        is ResourceFont -> variationSettings
        else -> null
    }

/**
 * Returns the [FontVariation.Settings] of the [Font] that Compose would select for [fontWeight] and
 * [fontStyle], considering only fonts that declare non-empty variation settings. Returns null if no
 * font declares variation settings.
 *
 * Remote documents carry a single set of font axes rather than the whole font list, so fonts
 * without variation settings are skipped instead of resolving to no axes.
 */
internal fun FontListFontFamily.matchFontVariationSettings(
    fontWeight: FontWeight,
    fontStyle: FontStyle,
): FontVariation.Settings? {
    val candidates = fonts.fastFilter {
        it.extractVariationSettings()?.settings?.isNotEmpty() == true
    }
    if (candidates.isEmpty()) return null
    return matchFont(candidates, fontWeight, fontStyle).extractVariationSettings()
}

/**
 * Selects the best [Font] for [fontWeight] and [fontStyle] using the
 * [CSS 4 font matching](https://www.w3.org/TR/css-fonts-4/#font-style-matching) rules, mirroring
 * Compose's internal `FontMatcher`.
 */
private fun matchFont(fonts: List<Font>, fontWeight: FontWeight, fontStyle: FontStyle): Font {
    fonts
        .fastFirstOrNull { it.weight == fontWeight && it.style == fontStyle }
        ?.let {
            return it
        }
    val fontsToSearch = fonts.fastFilter { it.style == fontStyle }.ifEmpty { fonts }
    val bestWeight =
        when {
            fontWeight < FontWeight.W400 ->
                fontsToSearch.closestWeight(fontWeight, preferBelow = true)
            fontWeight > FontWeight.W500 ->
                fontsToSearch.closestWeight(fontWeight, preferBelow = false)
            else ->
                fontsToSearch.closestWeight(
                    fontWeight,
                    preferBelow = false,
                    maxSearchRange = FontWeight.W500,
                )
                    ?: fontsToSearch.closestWeight(
                        fontWeight,
                        preferBelow = false,
                        minSearchRange = FontWeight.W500,
                    )
        }
    return fontsToSearch.fastFirstOrNull { it.weight == bestWeight } ?: fontsToSearch.first()
}

private fun List<Font>.closestWeight(
    fontWeight: FontWeight,
    preferBelow: Boolean,
    minSearchRange: FontWeight? = null,
    maxSearchRange: FontWeight? = null,
): FontWeight? {
    var bestWeightAbove: FontWeight? = null
    var bestWeightBelow: FontWeight? = null
    for (index in indices) {
        val weight = get(index).weight
        if (minSearchRange != null && weight < minSearchRange) continue
        if (maxSearchRange != null && weight > maxSearchRange) continue
        if (weight < fontWeight) {
            if (bestWeightBelow == null || weight > bestWeightBelow) bestWeightBelow = weight
        } else if (weight > fontWeight) {
            if (bestWeightAbove == null || weight < bestWeightAbove) bestWeightAbove = weight
        } else {
            return weight
        }
    }
    return if (preferBelow) bestWeightBelow ?: bestWeightAbove
    else bestWeightAbove ?: bestWeightBelow
}
