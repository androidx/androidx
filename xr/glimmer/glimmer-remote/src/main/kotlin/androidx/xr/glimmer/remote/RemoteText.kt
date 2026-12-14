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

package androidx.xr.glimmer.remote

import androidx.annotation.IntRange
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteText as CoreRemoteText
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteString
import androidx.compose.remote.creation.compose.state.RemoteTextUnit
import androidx.compose.remote.creation.compose.text.RemoteFontFamily
import androidx.compose.remote.creation.compose.text.RemoteFontStyle
import androidx.compose.remote.creation.compose.text.RemoteFontVariation
import androidx.compose.remote.creation.compose.text.RemoteFontWeight
import androidx.compose.remote.creation.compose.text.RemoteTextAlign
import androidx.compose.remote.creation.compose.text.RemoteTextDecoration
import androidx.compose.remote.creation.compose.text.RemoteTextOverflow
import androidx.compose.remote.creation.compose.text.RemoteTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.structuralEqualityPolicy

/**
 * High level element that displays styled text in a Remote Compose document.
 *
 * The default [style] uses the [LocalRemoteTextStyle] provided by the [RemoteGlimmerTheme]. If you
 * are setting your own style, you may want to consider first retrieving [LocalRemoteTextStyle], and
 * using [RemoteTextStyle.copy] to keep any theme defined attributes, only modifying the specific
 * attributes you want to override.
 *
 * For ease of use, commonly used parameters from [RemoteTextStyle] are also present here. The order
 * of precedence is as follows:
 * - If a parameter is explicitly set here (i.e., it is _not_ `null` or an unspecified type), then
 *   this parameter will always be used.
 * - If a parameter is _not_ set, (`null` or unspecified), then the corresponding value from [style]
 *   will be used instead.
 *
 * Additionally, for [color], if [color] is not set, and [style] does not have a color, then
 * [RemoteColors.content] from [RemoteGlimmerTheme.colors] will be used.
 *
 * ## Font family
 *
 * Remote Compose documents don't bundle fonts. A font family set via [fontFamily] or [style] is
 * written to the document by name only, and it is up to the player that renders the document to
 * resolve it. If you set a custom font family, make sure that the player supports it and knows how
 * to load it. If the player can't resolve the font family, it falls back to its default font
 * family: the text is still rendered, but with different glyph shapes and metrics, and the font
 * variation axes that the fallback font doesn't support are ignored.
 *
 * [RemoteGlimmerTheme.typography] doesn't set a font family, so by default the text is rendered
 * with the default font family of the player. The recommended font family for Remote Compose
 * Glimmer is Google Sans Flex. The typography only defines the text styles: font size, line height,
 * weight, and font variation settings (rounded glyphs, optical size, etc.). To customize the font
 * variation settings, pass [fontVariationSettings] or a [style] with different
 * [RemoteTextStyle.fontVariationSettings].
 *
 * @param text text to display
 * @param modifier [RemoteModifier] to apply to this layout node
 * @param color [RemoteColor] to apply to the text. If `null` and [style] has no color set, uses
 *   [RemoteColors.content] from [RemoteGlimmerTheme.colors]
 * @param fontSize size of glyphs to use when painting the text. See [RemoteTextStyle.fontSize]
 * @param fontStyle typeface variant to use when drawing the letters (e.g.,
 *   [RemoteFontStyle.Italic]). See [RemoteTextStyle.fontStyle]
 * @param fontWeight typeface thickness to use when painting the text. It is only used by fonts that
 *   don't support the `wght` axis. Variable fonts, ignore it, so change their weight with
 *   [RemoteFontVariation.weight] instead. See [RemoteTextStyle.fontWeight].
 * @param fontFamily font family to use when rendering the text. It is written to the document by
 *   name only, so the player must support it and know how to load it. If `null` and [style] has no
 *   font family set, or if the player can't resolve it, the default font family of the player is
 *   used.
 * @param letterSpacing amount of space to add between each letter in [RemoteTextUnit] (SP). See
 *   [RemoteTextStyle.letterSpacing]
 * @param textDecoration decorations to paint on the text (e.g., [RemoteTextDecoration.Underline]).
 *   See [RemoteTextStyle.textDecoration]
 * @param textAlign horizontal alignment of the text within its container. See
 *   [RemoteTextStyle.textAlign]
 * @param lineHeight line height for the paragraph in [RemoteTextUnit] (SP). See
 *   [RemoteTextStyle.lineHeight]
 * @param overflow how visual overflow is handled
 * @param maxLines maximum number of lines for the text to span, wrapping if necessary. Text
 *   exceeding this count is truncated according to [overflow]
 * @param fontFeatureSettings advanced typography settings provided by the font in CSS format (e.g.,
 *   `"smcp"` or `"tnum"`). See [RemoteTextStyle.fontFeatureSettings]
 * @param fontVariationSettings OpenType variable font axis settings to apply to the text. If not
 *   `null`, replaces all the axes from [style]. See [RemoteTextStyle.fontVariationSettings].
 * @param style base [RemoteTextStyle] configuration such as color, font, and line height. Its
 *   values are used only for the parameters that aren't explicitly set: an explicitly set parameter
 *   (not `null` or unspecified) always overrides the corresponding value from [style]. Defaults to
 *   [LocalRemoteTextStyle]
 * @see LocalRemoteTextStyle
 * @see RemoteTypography
 */
@Composable
@RemoteComposable
public fun RemoteText(
    text: RemoteString,
    modifier: RemoteModifier = RemoteModifier,
    // TODO: b/588377603 - Use RemoteColor.Unspecified instead of null once it's landed.
    color: RemoteColor? = null,
    fontSize: RemoteTextUnit? = null,
    fontStyle: RemoteFontStyle? = null,
    fontWeight: RemoteFontWeight? = null,
    fontFamily: RemoteFontFamily? = null,
    letterSpacing: RemoteTextUnit? = null,
    textDecoration: RemoteTextDecoration? = null,
    textAlign: RemoteTextAlign = RemoteTextAlign.Unspecified,
    lineHeight: RemoteTextUnit? = null,
    overflow: RemoteTextOverflow = RemoteTextOverflow.Clip,
    @IntRange(from = 1) maxLines: Int = Int.MAX_VALUE,
    fontFeatureSettings: String? = null,
    fontVariationSettings: RemoteFontVariation.Settings? = null,
    style: RemoteTextStyle = LocalRemoteTextStyle.current,
) {
    // Color precedence rules:
    // 1. Explicit color parameter.
    // 2. Color from style.
    // 3. Content color from RemoteGlimmerTheme.
    val resolvedColor = color ?: style.color ?: RemoteGlimmerTheme.colors.content

    val mergedStyle =
        style.merge(
            color = resolvedColor,
            fontSize = fontSize,
            fontWeight = fontWeight,
            fontStyle = fontStyle,
            fontFamily = fontFamily,
            letterSpacing = letterSpacing,
            textAlign = textAlign,
            lineHeight = lineHeight,
            textDecoration = textDecoration,
            fontFeatureSettings = fontFeatureSettings,
            fontVariationSettings = fontVariationSettings,
        )

    CoreRemoteText(
        text = text,
        modifier = modifier,
        overflow = overflow,
        maxLines = maxLines,
        style = mergedStyle,
    )
}

/**
 * CompositionLocal containing the preferred [RemoteTextStyle] used by [RemoteText] by default.
 * [RemoteGlimmerTheme] provides [RemoteTypography.bodySmall].
 *
 * @see RemoteText
 */
public val LocalRemoteTextStyle: ProvidableCompositionLocal<RemoteTextStyle> =
    compositionLocalOf(structuralEqualityPolicy()) { RemoteTextStyle.Default }
