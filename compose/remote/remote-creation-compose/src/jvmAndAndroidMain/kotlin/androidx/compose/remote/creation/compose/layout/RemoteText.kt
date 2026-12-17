/*
 * Copyright 2025 The Android Open Source Project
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

@file:JvmName("RemoteTextKt")

package androidx.compose.remote.creation.compose.layout

import androidx.annotation.IntRange
import androidx.annotation.RestrictTo
import androidx.compose.remote.core.operations.layout.managers.CoreText
import androidx.compose.remote.creation.compose.capture.LocalFallbackDensity
import androidx.compose.remote.creation.compose.capture.LocalFontWeightAdjustment
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.creation.compose.capture.RemoteDensity
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.prepareModifiers
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteString
import androidx.compose.remote.creation.compose.state.RemoteTextUnit
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.remote.creation.compose.text.BoundedRemoteTextAutoSize
import androidx.compose.remote.creation.compose.text.RemoteFontFamily
import androidx.compose.remote.creation.compose.text.RemoteFontStyle
import androidx.compose.remote.creation.compose.text.RemoteFontVariation
import androidx.compose.remote.creation.compose.text.RemoteFontWeight
import androidx.compose.remote.creation.compose.text.RemoteHyphens
import androidx.compose.remote.creation.compose.text.RemoteLineBreak
import androidx.compose.remote.creation.compose.text.RemoteTextAlign
import androidx.compose.remote.creation.compose.text.RemoteTextAutoSize
import androidx.compose.remote.creation.compose.text.RemoteTextDecoration
import androidx.compose.remote.creation.compose.text.RemoteTextOverflow
import androidx.compose.remote.creation.compose.text.RemoteTextStyle
import androidx.compose.remote.creation.compose.text.combineFontSettings
import androidx.compose.remote.document.MaybeVariableFloat
import androidx.compose.remote.document.RemoteStringId
import androidx.compose.remote.document.mvf
import androidx.compose.runtime.Composable

/**
 * Creates a text component that displays [text].
 *
 * [fontSize] is converted to pixels using the active [RemoteDensity], which defaults to
 * [RemoteDensity.Host] so text scales dynamically with the host's display density and font scale at
 * runtime unless a fixed [RemoteDensity] is explicitly provided. [RemoteTextStyle.letterSpacing]
 * and [RemoteTextStyle.lineHeight] are applied relative to [fontSize] when they have constant
 * values.
 *
 * Basic text display with custom color and font size:
 *
 * @sample androidx.compose.remote.creation.compose.samples.RemoteTextSample
 *
 * Styling text with bold weight and italic font style:
 *
 * @sample androidx.compose.remote.creation.compose.samples.RemoteTextStylingSample
 *
 * Using standard font families and variable font settings:
 *
 * @sample androidx.compose.remote.creation.compose.samples.RemoteTextFontFamilySample
 * @param text text to be displayed
 * @param modifier [RemoteModifier] to be applied to this text. Defaults to [RemoteModifier].
 * @param color [RemoteColor] to apply to the text. If `null`, falls back to [style]'s color, or
 *   opaque black (`0xFF000000`) if unspecified.
 * @param fontSize size of the font, or `null` to fall back to [style]'s font size (defaulting to
 *   `12.rsp` if also unspecified)
 * @param fontStyle The [RemoteFontStyle] to apply to the text, or `null` to use [style]'s font
 *   style (defaulting to [RemoteFontStyle.Normal] if also unspecified)
 * @param fontWeight The [RemoteFontWeight] to apply to the text, or `null` to use [style]'s font
 *   weight (defaulting to `400` if also unspecified)
 * @param fontFamily The [RemoteFontFamily] to apply to the text, or `null` to use [style]'s font
 *   family (defaulting to the platform default font if also unspecified)
 * @param textAlign The [RemoteTextAlign] of the text within its container, or `null` to use
 *   [style]'s alignment (defaulting to [RemoteTextAlign.Start] if also unspecified)
 * @param overflow The [RemoteTextOverflow] specifying how visual overflow should be handled when
 *   text exceeds the available bounds (e.g., [RemoteTextOverflow.Clip] or
 *   [RemoteTextOverflow.Ellipsis]). Defaults to [RemoteTextOverflow.Clip].
 * @param maxLines maximum number of lines for the text. Must be at least `1`. Defaults to
 *   [Int.MAX_VALUE].
 * @param fontFeatureSettings advanced typography settings provided by font in CSS format (e.g.
 *   "smcp" or "tnum"), or `null` to use [style]'s settings
 * @param fontVariationSettings The [RemoteFontVariation.Settings] to apply to the text, or `null`
 *   to use [style]'s variation settings
 * @param style [RemoteTextStyle] to be applied to the text. Defaults to [RemoteTextStyle.Default].
 */
@Composable
@RemoteComposable
public fun RemoteText(
    text: RemoteString,
    modifier: RemoteModifier = RemoteModifier,
    color: RemoteColor? = null,
    fontSize: RemoteTextUnit? = null,
    fontStyle: RemoteFontStyle? = null,
    fontWeight: RemoteFontWeight? = null,
    fontFamily: RemoteFontFamily? = null,
    textAlign: RemoteTextAlign? = null,
    overflow: RemoteTextOverflow = RemoteTextOverflow.Clip,
    @IntRange(from = 1) maxLines: Int = Int.MAX_VALUE,
    fontFeatureSettings: String? = null,
    fontVariationSettings: RemoteFontVariation.Settings? = null,
    style: RemoteTextStyle = RemoteTextStyle.Default,
) {
    RemoteText(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        fontStyle = fontStyle,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        textAlign = textAlign,
        overflow = overflow,
        maxLines = maxLines,
        fontFeatureSettings = fontFeatureSettings,
        fontVariationSettings = fontVariationSettings,
        autoSize = null,
        style = style,
    )
}

/**
 * Creates a text component that displays [text] with optional [autoSize] configuration.
 *
 * @sample androidx.compose.remote.creation.compose.samples.RemoteTextAutoSizeSample
 * @param text text to be displayed
 * @param modifier [RemoteModifier] to be applied to this text. Defaults to [RemoteModifier].
 * @param color [RemoteColor] to apply to the text. If `null`, falls back to [style]'s color, or
 *   opaque black (`0xFF000000`) if unspecified.
 * @param fontSize size of the font, or `null` to fall back to [style]'s font size (defaulting to
 *   `12.rsp` if also unspecified)
 * @param fontStyle The [RemoteFontStyle] to apply to the text, or `null` to use [style]'s font
 *   style (defaulting to [RemoteFontStyle.Normal] if also unspecified)
 * @param fontWeight The [RemoteFontWeight] to apply to the text, or `null` to use [style]'s font
 *   weight (defaulting to `400` if also unspecified)
 * @param fontFamily The [RemoteFontFamily] to apply to the text, or `null` to use [style]'s font
 *   family (defaulting to the platform default font if also unspecified)
 * @param textAlign The [RemoteTextAlign] of the text within its container, or `null` to use
 *   [style]'s alignment (defaulting to [RemoteTextAlign.Start] if also unspecified)
 * @param overflow The [RemoteTextOverflow] specifying how visual overflow should be handled when
 *   text exceeds the available bounds (e.g., [RemoteTextOverflow.Clip] or
 *   [RemoteTextOverflow.Ellipsis]). Defaults to [RemoteTextOverflow.Clip].
 * @param maxLines maximum number of lines for the text. Must be at least `1`. Defaults to
 *   [Int.MAX_VALUE].
 * @param fontFeatureSettings advanced typography settings provided by font in CSS format (e.g.
 *   "smcp" or "tnum"), or `null` to use [style]'s settings
 * @param fontVariationSettings The [RemoteFontVariation.Settings] to apply to the text, or `null`
 *   to use [style]'s variation settings
 * @param autoSize optional [RemoteTextAutoSize] configuration that scales text to fit available
 *   bounds, overriding [fontSize] and [style]'s font size when non-null
 * @param style [RemoteTextStyle] to be applied to the text. Defaults to [RemoteTextStyle.Default].
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Composable
@RemoteComposable
public fun RemoteText(
    text: RemoteString,
    modifier: RemoteModifier = RemoteModifier,
    color: RemoteColor? = null,
    fontSize: RemoteTextUnit? = null,
    fontStyle: RemoteFontStyle? = null,
    fontWeight: RemoteFontWeight? = null,
    fontFamily: RemoteFontFamily? = null,
    textAlign: RemoteTextAlign? = null,
    overflow: RemoteTextOverflow = RemoteTextOverflow.Clip,
    @IntRange(from = 1) maxLines: Int = Int.MAX_VALUE,
    fontFeatureSettings: String? = null,
    fontVariationSettings: RemoteFontVariation.Settings? = null,
    autoSize: RemoteTextAutoSize?,
    style: RemoteTextStyle = RemoteTextStyle.Default,
) {
    val resolvedFontSize = fontSize ?: style.fontSize ?: 12.rsp
    // TODO handles dynamic letter spacing and line height in CoreText
    val letterSpacing: RemoteFloat =
        if (style.letterSpacing == null || !style.letterSpacing.hasConstantValue) 0f.rf
        else style.letterSpacing.value / resolvedFontSize.value

    val lineHeightMultiply =
        if (style.lineHeight == null || !style.lineHeight.hasConstantValue) null
        else // default lineHeight is descent — ascent
         style.lineHeight.value / resolvedFontSize.value
    val unadjustedFontWeight = (fontWeight ?: style.fontWeight)?.weight ?: 400f.rf

    RemoteText(
        text = text,
        color = color ?: style.color ?: RemoteColor.Black,
        fontSize = resolvedFontSize,
        modifier = modifier,
        fontStyle = fontStyle ?: style.fontStyle ?: RemoteFontStyle.Normal,
        fontWeight = unadjustedFontWeight,
        textAlign =
            textAlign?.takeUnless { it == RemoteTextAlign.Unspecified }
                ?: style.textAlign.takeUnless { it == RemoteTextAlign.Unspecified }
                ?: RemoteTextAlign.Start,
        fontFamily = (fontFamily ?: style.fontFamily)?.name,
        overflow = overflow,
        maxLines = maxLines,
        letterSpacing = letterSpacing,
        lineHeightMultiply = lineHeightMultiply,
        lineBreak =
            style.lineBreak.takeUnless { it == RemoteLineBreak.Unspecified }
                ?: RemoteLineBreak.Simple,
        hyphens =
            style.hyphens.takeUnless { it == RemoteHyphens.Unspecified } ?: RemoteHyphens.None,
        textDecoration = style.textDecoration,
        fontVariationSettings = fontVariationSettings ?: style.fontVariationSettings,
        fontFeatureSettings = fontFeatureSettings ?: style.fontFeatureSettings,
        autoSize = autoSize,
    )
}

@Composable
@RemoteComposable
@Suppress("RemoteCompositionLocalUsage")
internal fun RemoteText(
    text: RemoteString,
    color: RemoteColor,
    fontSize: RemoteTextUnit,
    modifier: RemoteModifier,
    fontStyle: RemoteFontStyle,
    fontWeight: RemoteFloat,
    textAlign: RemoteTextAlign,
    fontFamily: String?,
    overflow: RemoteTextOverflow,
    maxLines: Int,
    letterSpacing: RemoteFloat,
    lineHeightAdd: Float? = null,
    lineHeightMultiply: RemoteFloat?,
    lineBreak: RemoteLineBreak,
    hyphens: RemoteHyphens,
    textDecoration: RemoteTextDecoration?,
    fontVariationSettings: RemoteFontVariation.Settings?,
    fontFeatureSettings: String?,
    autoSize: RemoteTextAutoSize? = null,
) {
    val fontWeightAdjustment = LocalFontWeightAdjustment.current
    val fallbackDensity = LocalFallbackDensity.current

    RemoteComposeNode(
        factory = ::RemoteTextNode,
        update = {
            set(text) { this.text = it }
            set(modifier) { this.modifier = it }
            set(color) { this.color = it }
            set(fontWeightAdjustment) { this.fontWeightAdjustment = it }
            set(fallbackDensity) { this.fallbackDensity = it }
            set(fontWeight) { this.fontWeight = it }
            set(fontStyle) { this.fontStyle = it }
            set(fontSize) { this.fontSize = it }
            set(fontFamily) { this.fontFamily = it }
            set(textAlign) { this.textAlign = it }
            set(overflow) { this.overflow = it }
            set(maxLines) { this.maxLines = it }
            set(letterSpacing) { this.letterSpacing = it }
            set(lineHeightAdd) { this.lineHeightAdd = it }
            set(lineHeightMultiply) { this.lineHeightMultiply = it }
            set(textDecoration ?: RemoteTextDecoration.None) { this.textDecoration = it }
            set(lineBreak) { this.lineBreakStrategy = lineBreak.value }
            set(hyphens) { this.hyphenationFrequency = hyphens.value }
            set(fontVariationSettings) { this.fontVariationSettings = it }
            set(fontFeatureSettings) { this.fontFeatureSettings = it }
            set(autoSize) { this.autoSize = it }
        },
    )
}

internal class RemoteTextNode : RemoteComposeNode() {
    lateinit var text: RemoteString
    lateinit var color: RemoteColor
    lateinit var fontSize: RemoteTextUnit
    lateinit var fallbackDensity: RemoteDensity
    var fontWeightAdjustment: Int = 0
    var fontWeight: RemoteFloat = 400f.rf
    var fontStyle: RemoteFontStyle = RemoteFontStyle.Normal
    var fontFamily: String? = null
    var textAlign: RemoteTextAlign = RemoteTextAlign.Start
    var overflow: RemoteTextOverflow = RemoteTextOverflow.Clip
    var maxLines: Int = Int.MAX_VALUE
    var letterSpacing: RemoteFloat = 0f.rf
    var lineHeightAdd: Float? = null
    var lineHeightMultiply: RemoteFloat? = null
    var textDecoration: RemoteTextDecoration = RemoteTextDecoration.None
    var lineBreakStrategy: Int = 0
    var hyphenationFrequency: Int = 0
    var fontVariationSettings: RemoteFontVariation.Settings? = null
    var fontFeatureSettings: String? = null
    var autoSize: RemoteTextAutoSize? = null

    @Suppress("PrimitiveInCollection")
    private fun extractFontSettings(
        settings: List<RemoteFontVariation.Setting>?,
        creationState: RemoteComposeCreationState,
    ): Pair<Array<String>?, List<MaybeVariableFloat>?> {
        val size = settings?.size ?: return Pair(null, null)

        val fontAxisNames = Array(size) { settings[it].axisName }
        val fontAxisValues = List(size) { creationState.getMaybeVariableFloat(settings[it].value) }

        return Pair(fontAxisNames, fontAxisValues)
    }

    @Suppress("PrimitiveInCollection")
    override fun record(creationState: RemoteComposeCreationState, remoteCanvas: RemoteCanvas) {
        val textIdValue = creationState.getId(text)

        val colorInt = color.constantValueOrNull ?: BlackArgb
        val colorId =
            if (!color.hasConstantValue) {
                creationState.getId(color)
            } else {
                -1
            }

        val combinedSettings = combineFontSettings(fontFeatureSettings, fontVariationSettings)
        val (fontAxisNames, fontAxisValues) =
            extractFontSettings(combinedSettings?.settings, creationState)

        val fontSizePx = creationState.getMaybeVariableFloat(fontSize.toPx(remoteDensity))
        val autoSize = autoSize
        val minFontSizePx: MaybeVariableFloat?
        val maxFontSizePx: MaybeVariableFloat?
        when (autoSize) {
            null -> {
                minFontSizePx = null
                maxFontSizePx = null
            }
            is BoundedRemoteTextAutoSize -> {
                val minPx =
                    resolveAutoSizeBoundPx(
                        "minFontSize",
                        autoSize.minFontSize,
                        remoteDensity,
                        fallbackDensity,
                    )
                val maxPx =
                    resolveAutoSizeBoundPx(
                        "maxFontSize",
                        autoSize.maxFontSize,
                        remoteDensity,
                        fallbackDensity,
                    )
                require(minPx <= maxPx) {
                    "RemoteText autoSize minFontSize ($minPx px) must not exceed " +
                        "maxFontSize ($maxPx px)"
                }
                minFontSizePx = minPx.mvf
                maxFontSizePx = maxPx.mvf
            }
        }

        val letterSpacingValue = creationState.getMaybeVariableFloat(letterSpacing)
        val lineHeightMultiplyValue =
            lineHeightMultiply?.let { creationState.getMaybeVariableFloat(it) }
                ?: MaybeVariableFloat.NaN

        val scope = overriddenScope(remoteCanvas)
        val resolvedTextAlign =
            when (textAlign) {
                RemoteTextAlign.Start ->
                    if (scope.layoutDirection == RemoteLayoutDirection.Rtl) {
                        RemoteTextAlign.End
                    } else {
                        RemoteTextAlign.Start
                    }
                RemoteTextAlign.End ->
                    if (scope.layoutDirection == RemoteLayoutDirection.Rtl) {
                        RemoteTextAlign.Start
                    } else {
                        RemoteTextAlign.End
                    }
                else -> textAlign
            }

        val justificationMode =
            if (resolvedTextAlign == RemoteTextAlign.Justify) {
                CoreText.JUSTIFICATION_MODE_INTER_WORD
            } else {
                CoreText.JUSTIFICATION_MODE_NONE
            }

        val unadjustedFontWeight = creationState.getMaybeVariableFloat(fontWeight)
        val adjustedFontWeight =
            if (unadjustedFontWeight.isVariable) {
                // If it's a variable, we currently don't support host-side adjustment.
                unadjustedFontWeight
            } else {
                (unadjustedFontWeight.floatValue + fontWeightAdjustment)
                    .coerceIn(
                        FONT_WEIGHT_MIN,
                        FONT_WEIGHT_MAX,
                    )
                    .mvf
            }

        val writeModifiers = scope.prepareModifiers(modifier)
        creationState.document.textComponent(
            RemoteStringId(textIdValue),
            colorInt,
            colorId,
            fontSizePx,
            minFontSizePx,
            maxFontSizePx,
            fontStyle.value,
            adjustedFontWeight,
            fontFamily,
            resolvedTextAlign.value,
            overflow.value,
            maxLines,
            letterSpacingValue,
            lineHeightAdd?.mvf ?: MaybeVariableFloat.NaN,
            lineHeightMultiplyValue,
            lineBreakStrategy,
            hyphenationFrequency,
            justificationMode,
            textDecoration.contains(RemoteTextDecoration.Underline),
            textDecoration.contains(RemoteTextDecoration.LineThrough),
            fontAxisNames,
            fontAxisValues,
            autoSize != null,
            0, // flags
            componentId = writeModifiers.componentId,
        ) {
            writeModifiers(creationState.document)
        }
    }
}

/**
 * The minimum allowable font weight value (1.0f).
 *
 * Conforms to [androidx.compose.ui.text.font.FontWeight] which enforces `weight in 1..1000`.
 * Replaces [android.graphics.fonts.FontStyle.FONT_WEIGHT_MIN] to avoid coupling layout nodes to
 * Android framework classes.
 */
private const val FONT_WEIGHT_MIN: Float = 1f

/**
 * The maximum allowable font weight value (1000.0f).
 *
 * Conforms to [androidx.compose.ui.text.font.FontWeight] which enforces `weight in 1..1000`.
 * Replaces [android.graphics.fonts.FontStyle.FONT_WEIGHT_MAX] to avoid coupling layout nodes to
 * Android framework classes.
 */
private const val FONT_WEIGHT_MAX: Float = 1000f

private fun resolveAutoSizeBoundPx(
    name: String,
    fontSize: RemoteTextUnit,
    remoteDensity: RemoteDensity,
    fallbackDensity: RemoteDensity,
): Float {
    val directPx = fontSize.toPx(remoteDensity).constantValueOrNull
    val resolvedPx =
        directPx
            ?: run {
                val effectiveDensity =
                    RemoteDensity(
                        density =
                            if (remoteDensity.density.hasConstantValue) {
                                remoteDensity.density
                            } else {
                                fallbackDensity.density
                            },
                        fontScale =
                            if (remoteDensity.fontScale.hasConstantValue) {
                                remoteDensity.fontScale
                            } else {
                                fallbackDensity.fontScale
                            },
                    )
                fontSize.toPx(effectiveDensity).constantValueOrNull
            }
    require(resolvedPx != null) {
        "RemoteText autoSize $name must resolve to a constant pixel value; dynamic expressions " +
            "are not supported yet (was $fontSize)"
    }
    require(resolvedPx.isFinite() && resolvedPx > 0f && resolvedPx <= MAX_AUTO_SIZE_FONT_SIZE_PX) {
        "RemoteText autoSize $name must resolve to a finite pixel value in " +
            "(0, $MAX_AUTO_SIZE_FONT_SIZE_PX], was $resolvedPx"
    }
    return resolvedPx
}

/**
 * Upper pixel bound for autosize font sizes. `CoreText.computeWrapSize` binary-searches with a
 * `0.5f` px step and `(min + max) / 2f`, which can infinite-loop when float precision (`ulp`)
 * exceeds `0.5f` or `min + max` overflows.
 */
private const val MAX_AUTO_SIZE_FONT_SIZE_PX: Float = 4000f

private const val BlackArgb: Int = 0xFF000000.toInt()
