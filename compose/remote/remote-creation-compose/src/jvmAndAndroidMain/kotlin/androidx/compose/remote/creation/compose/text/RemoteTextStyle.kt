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

import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteTextUnit
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.runtime.Immutable

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Immutable
public class RemoteTextStyle(
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val color: RemoteColor? = null,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val fontSize: RemoteTextUnit? = null,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val fontWeight: RemoteFontWeight? = null,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val fontStyle: RemoteFontStyle? = null,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val fontFamily: RemoteFontFamily? = null,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val letterSpacing: RemoteTextUnit? = null,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val background: RemoteColor? = null,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val textAlign: RemoteTextAlign = RemoteTextAlign.Unspecified,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val lineHeight: RemoteTextUnit? = null,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val textDecoration: RemoteTextDecoration? = null,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val lineBreak: RemoteLineBreak = RemoteLineBreak.Unspecified,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val hyphens: RemoteHyphens = RemoteHyphens.Unspecified,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val fontFeatureSettings: String? = null,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val fontVariationSettings: RemoteFontVariation.Settings? = null,
) {

    public fun merge(other: RemoteTextStyle?): RemoteTextStyle {
        if (other == null) return this
        return RemoteTextStyle(
            color = other.color ?: this.color,
            fontSize = other.fontSize ?: this.fontSize,
            fontWeight = other.fontWeight ?: this.fontWeight,
            fontStyle = other.fontStyle ?: this.fontStyle,
            fontFamily = other.fontFamily ?: this.fontFamily,
            letterSpacing = other.letterSpacing ?: this.letterSpacing,
            background = other.background ?: this.background,
            textAlign =
                if (other.textAlign != RemoteTextAlign.Unspecified) other.textAlign
                else this.textAlign,
            lineHeight = other.lineHeight ?: this.lineHeight,
            textDecoration = other.textDecoration ?: this.textDecoration,
            lineBreak =
                if (other.lineBreak != RemoteLineBreak.Unspecified) other.lineBreak
                else this.lineBreak,
            hyphens =
                if (other.hyphens != RemoteHyphens.Unspecified) other.hyphens else this.hyphens,
            fontFeatureSettings = other.fontFeatureSettings ?: this.fontFeatureSettings,
            fontVariationSettings = other.fontVariationSettings ?: this.fontVariationSettings,
        )
    }

    public fun merge(
        color: RemoteColor? = null,
        fontSize: RemoteTextUnit? = null,
        fontWeight: RemoteFontWeight? = null,
        fontStyle: RemoteFontStyle? = null,
        fontFamily: RemoteFontFamily? = null,
        letterSpacing: RemoteTextUnit? = null,
        background: RemoteColor? = null,
        textAlign: RemoteTextAlign = RemoteTextAlign.Unspecified,
        lineHeight: RemoteTextUnit? = null,
        textDecoration: RemoteTextDecoration? = null,
        lineBreak: RemoteLineBreak = RemoteLineBreak.Unspecified,
        hyphens: RemoteHyphens = RemoteHyphens.Unspecified,
        fontFeatureSettings: String? = null,
        fontVariationSettings: RemoteFontVariation.Settings? = null,
    ): RemoteTextStyle {
        return RemoteTextStyle(
            color = color ?: this.color,
            fontSize = fontSize ?: this.fontSize,
            fontWeight = fontWeight ?: this.fontWeight,
            fontStyle = fontStyle ?: this.fontStyle,
            fontFamily = fontFamily ?: this.fontFamily,
            letterSpacing = letterSpacing ?: this.letterSpacing,
            background = background ?: this.background,
            textAlign = if (textAlign != RemoteTextAlign.Unspecified) textAlign else this.textAlign,
            lineHeight = lineHeight ?: this.lineHeight,
            textDecoration = textDecoration ?: this.textDecoration,
            lineBreak = if (lineBreak != RemoteLineBreak.Unspecified) lineBreak else this.lineBreak,
            hyphens = if (hyphens != RemoteHyphens.Unspecified) hyphens else this.hyphens,
            fontFeatureSettings = fontFeatureSettings ?: this.fontFeatureSettings,
            fontVariationSettings = fontVariationSettings ?: this.fontVariationSettings,
        )
    }

    public fun copy(
        color: RemoteColor? = this.color,
        fontSize: RemoteTextUnit? = this.fontSize,
        fontWeight: RemoteFontWeight? = this.fontWeight,
        fontStyle: RemoteFontStyle? = this.fontStyle,
        fontFamily: RemoteFontFamily? = this.fontFamily,
        letterSpacing: RemoteTextUnit? = this.letterSpacing,
        background: RemoteColor? = this.background,
        textAlign: RemoteTextAlign = this.textAlign,
        lineHeight: RemoteTextUnit? = this.lineHeight,
        textDecoration: RemoteTextDecoration? = this.textDecoration,
        lineBreak: RemoteLineBreak = this.lineBreak,
        hyphens: RemoteHyphens = this.hyphens,
        fontFeatureSettings: String? = this.fontFeatureSettings,
        fontVariationSettings: RemoteFontVariation.Settings? = this.fontVariationSettings,
    ): RemoteTextStyle {
        return RemoteTextStyle(
            color = color,
            fontSize = fontSize,
            fontWeight = fontWeight,
            fontStyle = fontStyle,
            fontFamily = fontFamily,
            letterSpacing = letterSpacing,
            background = background,
            textAlign = textAlign,
            lineHeight = lineHeight,
            textDecoration = textDecoration,
            lineBreak = lineBreak,
            hyphens = hyphens,
            fontFeatureSettings = fontFeatureSettings,
            fontVariationSettings = fontVariationSettings,
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteTextStyle) return false

        if (color != other.color) return false
        if (fontSize != other.fontSize) return false
        if (fontWeight != other.fontWeight) return false
        if (fontStyle != other.fontStyle) return false
        if (fontFamily != other.fontFamily) return false
        if (letterSpacing != other.letterSpacing) return false
        if (background != other.background) return false
        if (textAlign != other.textAlign) return false
        if (lineHeight != other.lineHeight) return false
        if (textDecoration != other.textDecoration) return false
        if (lineBreak != other.lineBreak) return false
        if (hyphens != other.hyphens) return false
        if (fontFeatureSettings != other.fontFeatureSettings) return false
        if (fontVariationSettings != other.fontVariationSettings) return false

        return true
    }

    override fun hashCode(): Int {
        var result = color?.hashCode() ?: 0
        result = 31 * result + (fontSize?.hashCode() ?: 0)
        result = 31 * result + (fontWeight?.hashCode() ?: 0)
        result = 31 * result + (fontStyle?.hashCode() ?: 0)
        result = 31 * result + (fontFamily?.hashCode() ?: 0)
        result = 31 * result + (letterSpacing?.hashCode() ?: 0)
        result = 31 * result + (background?.hashCode() ?: 0)
        result = 31 * result + textAlign.hashCode()
        result = 31 * result + (lineHeight?.hashCode() ?: 0)
        result = 31 * result + (textDecoration?.hashCode() ?: 0)
        result = 31 * result + lineBreak.hashCode()
        result = 31 * result + hyphens.hashCode()
        result = 31 * result + (fontFeatureSettings?.hashCode() ?: 0)
        result = 31 * result + (fontVariationSettings?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String {
        return "RemoteTextStyle(" +
            "color=$color, " +
            "fontSize=$fontSize, " +
            "fontWeight=$fontWeight, " +
            "fontStyle=$fontStyle, " +
            "fontFamily=$fontFamily, " +
            "letterSpacing=$letterSpacing, " +
            "background=$background, " +
            "textAlign=$textAlign, " +
            "lineHeight=$lineHeight, " +
            "textDecoration=$textDecoration, " +
            "lineBreak=$lineBreak, " +
            "hyphens=$hyphens, " +
            "fontFeatureSettings=$fontFeatureSettings, " +
            "fontVariationSettings=$fontVariationSettings" +
            ")"
    }

    public companion object {
        public val Default: RemoteTextStyle = RemoteTextStyle()
    }
}

/**
 * Parses a CSS-style fontFeatureSettings string (e.g., "tnum", "tnum, zero", "'tnum' 1, 'smcp' 1")
 * into a list of [RemoteFontVariation.Setting].
 */
internal fun parseFontFeatureSettings(
    fontFeatureSettings: String?
): List<RemoteFontVariation.Setting> {
    if (fontFeatureSettings.isNullOrBlank()) return emptyList()
    val result = mutableListOf<RemoteFontVariation.Setting>()
    val parts = fontFeatureSettings.split(',')
    for (i in parts.indices) {
        val part = parts[i]
        val trimmed = part.trim()
        if (trimmed.isEmpty()) continue
        val tokens = trimmed.split(Regex("\\s+"))
        val rawTag = tokens[0].replace("'", "").replace("\"", "").trim()
        if (rawTag.isEmpty()) continue
        val value =
            if (tokens.size > 1) {
                tokens[1].toFloatOrNull() ?: 1f
            } else {
                1f
            }
        result.add(RemoteFontVariation.Setting(rawTag, value.rf))
    }
    return result
}

/**
 * Combines [fontFeatureSettings] string and [fontVariationSettings] into a single
 * [RemoteFontVariation.Settings]. Used when passing font settings to remote-creation APIs.
 */
internal fun combineFontSettings(
    fontFeatureSettings: String?,
    fontVariationSettings: RemoteFontVariation.Settings?,
): RemoteFontVariation.Settings? {
    val featureList = parseFontFeatureSettings(fontFeatureSettings)
    if (featureList.isEmpty()) return fontVariationSettings
    if (fontVariationSettings == null) {
        return RemoteFontVariation.Settings(*featureList.toTypedArray())
    }
    val combinedMap = mutableMapOf<String, RemoteFontVariation.Setting>()
    val settings = fontVariationSettings.settings
    for (i in settings.indices) {
        val setting = settings[i]
        combinedMap[setting.axisName] = setting
    }
    for (i in featureList.indices) {
        val setting = featureList[i]
        combinedMap[setting.axisName] = setting
    }
    return RemoteFontVariation.Settings(*combinedMap.values.toTypedArray())
}
