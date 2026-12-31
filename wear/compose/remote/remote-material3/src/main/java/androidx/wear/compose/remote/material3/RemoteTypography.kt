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

package androidx.wear.compose.remote.material3

import androidx.compose.remote.creation.compose.text.RemoteFontFamily
import androidx.compose.remote.creation.compose.text.RemoteTextStyle
import androidx.compose.remote.creation.compose.text.toRemoteTextStyle
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.CurvedTextStyle
import androidx.wear.compose.material3.Typography

/**
 * Class holding typography definitions for [RemoteMaterialTheme].
 *
 * The text styles in this typography are scaled according to the user's preferred font size in the
 * system settings. Larger font sizes scale slower in order to avoid pressure on screen space,
 * because they are already sufficiently accessible.
 *
 * Display styles are utilized for large, short strings of text used to display highly glanceable
 * hero information, significant metrics, confidence or expressive brand moments.
 *
 * Title styles are hierarchical text used as a mechanism for way-finding, like a page, section
 * title, or sub-section title (in the case of Title Small).
 *
 * Label styles are used for component level text that describes an action that would happen if
 * interacted with. The most common and widely used application for label is for text nested within
 * a button.
 *
 * Body styles are reserved for content text like paragraphs of body copy, text used in complex data
 * visualisation, time stamps and metadata.
 *
 * Numeral text styles are used for numerical digits, usually limited to a few characters. These can
 * take on more expressive properties at the larger display sizes. They give flexibility to expand
 * width axis with minimal localization and font scaling concerns.
 *
 * Arc text styles are used for curved text making up signposting on the UI such as [RemoteTimeText]
 * and curved labels.
 *
 * @property arcLarge ArcLarge is for curved arc headers and titles at the top or bottom of the
 *   screen, such as confirmation overlays.
 * @property arcMedium ArcMedium is for curved arc headers, page titles, and [RemoteTimeText] at the
 *   top or bottom of the screen.
 * @property arcSmall ArcSmall is for smaller curved arc text at the top or bottom of the screen.
 * @property displayLarge DisplayLarge is the largest headline. Displays are the largest text on the
 *   screen, reserved for short, important text or numerals.
 * @property displayMedium DisplayMedium is the second largest headline. Displays are the largest
 *   text on the screen, reserved for short, important text or numerals.
 * @property displaySmall DisplaySmall is the smallest headline. Displays are the largest text on
 *   the screen, reserved for short, important text or numerals.
 * @property titleLarge TitleLarge is the largest title. Titles are smaller than Displays. They are
 *   typically reserved for medium-emphasis text that is shorter in length.
 * @property titleMedium TitleMedium is the medium title. Titles are smaller than Displays. They are
 *   typically reserved for medium-emphasis text that is shorter in length.
 * @property titleSmall TitleSmall is the smallest title. Titles are smaller than Displays. They are
 *   typically reserved for medium-emphasis text that is shorter in length.
 * @property labelLarge LabelLarge is the largest label. They are used for displaying prominent
 *   texts like label on title buttons.
 * @property labelMedium LabelMedium is the medium label. They are used for displaying texts like
 *   primary label on buttons.
 * @property labelSmall LabelSmall is the small label. They are used for displaying texts like
 *   secondary label on buttons, labels on compact buttons.
 * @property bodyLarge BodyLarge is the largest body. Body texts are typically used for long-form
 *   writing as it works well for small text sizes. For longer sections of text, a serif or sans
 *   serif typeface is recommended.
 * @property bodyMedium BodyMedium is the second largest body. Body texts are typically used for
 *   long-form writing as it works well for small text sizes. For longer sections of text, a serif
 *   or sans serif typeface is recommended.
 * @property bodySmall BodySmall is the third largest body. Body texts are typically used for
 *   long-form writing as it works well for small text sizes. For longer sections of text, a serif
 *   or sans serif typeface is recommended.
 * @property bodyExtraSmall BodyExtraSmall is the smallest body. Body texts are typically used for
 *   long-form writing as it works well for small text sizes. For longer sections of text, a serif
 *   or sans serif typeface is recommended.
 * @property numeralExtraLarge NumeralExtraLarge is the largest role for digits. Numerals use
 *   tabular spacing by default. They highlight and express glanceable numbers that are limited to
 *   two or three characters only, where no localization is required like the charging screen.
 * @property numeralLarge NumeralLarge is the second largest role for digits. Numerals use tabular
 *   spacing by default. They are large sized number strings that are limited to big displays of
 *   time, where no localization is required like a timer countdown.
 * @property numeralMedium NumeralMedium is the third largest role for digits. Numerals use tabular
 *   spacing by default. They are medium sized numbers that are limited to short strings of digits,
 *   where no localization is required like a steps count.
 * @property numeralSmall NumeralSmall is the fourth largest role for digits. Numerals use tabular
 *   spacing by default. They are for numbers that need emphasis at a smaller scale, where no
 *   localization is required like date and time pickers.
 * @property numeralExtraSmall NumeralExtraSmall is the smallest role for digits. Numerals use
 *   tabular spacing by default. They are for numbers that need to accommodate longer strings of
 *   digits, where no localization is required like in-workout metrics.
 */
@Immutable
public class RemoteTypography(
    public val arcLarge: RemoteTextStyle,
    public val arcMedium: RemoteTextStyle,
    public val arcSmall: RemoteTextStyle,
    public val displayLarge: RemoteTextStyle,
    public val displayMedium: RemoteTextStyle,
    public val displaySmall: RemoteTextStyle,
    public val titleLarge: RemoteTextStyle,
    public val titleMedium: RemoteTextStyle,
    public val titleSmall: RemoteTextStyle,
    public val labelLarge: RemoteTextStyle,
    public val labelMedium: RemoteTextStyle,
    public val labelSmall: RemoteTextStyle,
    public val bodyLarge: RemoteTextStyle,
    public val bodyMedium: RemoteTextStyle,
    public val bodySmall: RemoteTextStyle,
    public val bodyExtraSmall: RemoteTextStyle,
    public val numeralExtraLarge: RemoteTextStyle,
    public val numeralLarge: RemoteTextStyle,
    public val numeralMedium: RemoteTextStyle,
    public val numeralSmall: RemoteTextStyle,
    public val numeralExtraSmall: RemoteTextStyle,
) {
    /**
     * Creates a [RemoteTypography] with default token styles and an optional [defaultFontFamily].
     *
     * @param defaultFontFamily The default [RemoteFontFamily] applied to styles without an explicit
     *   font family.
     * @param arcLarge The large curved arc text style.
     * @param arcMedium The medium curved arc text style, used by [RemoteTimeText].
     * @param arcSmall The small curved arc text style.
     * @param displayLarge The largest display headline style.
     * @param displayMedium The medium display headline style.
     * @param displaySmall The smallest display headline style.
     * @param titleLarge The largest title style.
     * @param titleMedium The medium title style.
     * @param titleSmall The smallest title style.
     * @param labelLarge The largest label style.
     * @param labelMedium The medium label style.
     * @param labelSmall The smallest label style.
     * @param bodyLarge The largest body text style.
     * @param bodyMedium The medium body text style.
     * @param bodySmall The small body text style.
     * @param bodyExtraSmall The smallest body text style.
     * @param numeralExtraLarge The extra-large numeral style.
     * @param numeralLarge The large numeral style.
     * @param numeralMedium The medium numeral style.
     * @param numeralSmall The small numeral style.
     * @param numeralExtraSmall The extra-small numeral style.
     */
    public constructor(
        defaultFontFamily: RemoteFontFamily = RemoteFontFamily.Default,
        arcLarge: RemoteTextStyle = RemoteTypographyTokens.ArcLarge,
        arcMedium: RemoteTextStyle = RemoteTypographyTokens.ArcMedium,
        arcSmall: RemoteTextStyle = RemoteTypographyTokens.ArcSmall,
        displayLarge: RemoteTextStyle = RemoteTypographyTokens.DisplayLarge,
        displayMedium: RemoteTextStyle = RemoteTypographyTokens.DisplayMedium,
        displaySmall: RemoteTextStyle = RemoteTypographyTokens.DisplaySmall,
        titleLarge: RemoteTextStyle = RemoteTypographyTokens.TitleLarge,
        titleMedium: RemoteTextStyle = RemoteTypographyTokens.TitleMedium,
        titleSmall: RemoteTextStyle = RemoteTypographyTokens.TitleSmall,
        labelLarge: RemoteTextStyle = RemoteTypographyTokens.LabelLarge,
        labelMedium: RemoteTextStyle = RemoteTypographyTokens.LabelMedium,
        labelSmall: RemoteTextStyle = RemoteTypographyTokens.LabelSmall,
        bodyLarge: RemoteTextStyle = RemoteTypographyTokens.BodyLarge,
        bodyMedium: RemoteTextStyle = RemoteTypographyTokens.BodyMedium,
        bodySmall: RemoteTextStyle = RemoteTypographyTokens.BodySmall,
        bodyExtraSmall: RemoteTextStyle = RemoteTypographyTokens.BodyExtraSmall,
        numeralExtraLarge: RemoteTextStyle = RemoteTypographyTokens.NumeralExtraLarge,
        numeralLarge: RemoteTextStyle = RemoteTypographyTokens.NumeralLarge,
        numeralMedium: RemoteTextStyle = RemoteTypographyTokens.NumeralMedium,
        numeralSmall: RemoteTextStyle = RemoteTypographyTokens.NumeralSmall,
        numeralExtraSmall: RemoteTextStyle = RemoteTypographyTokens.NumeralExtraSmall,
    ) : this(
        arcLarge = arcLarge.withDefaultFontFamily(defaultFontFamily),
        arcMedium = arcMedium.withDefaultFontFamily(defaultFontFamily),
        arcSmall = arcSmall.withDefaultFontFamily(defaultFontFamily),
        displayLarge = displayLarge.withDefaultFontFamily(defaultFontFamily),
        displayMedium = displayMedium.withDefaultFontFamily(defaultFontFamily),
        displaySmall = displaySmall.withDefaultFontFamily(defaultFontFamily),
        titleLarge = titleLarge.withDefaultFontFamily(defaultFontFamily),
        titleMedium = titleMedium.withDefaultFontFamily(defaultFontFamily),
        titleSmall = titleSmall.withDefaultFontFamily(defaultFontFamily),
        labelLarge = labelLarge.withDefaultFontFamily(defaultFontFamily),
        labelMedium = labelMedium.withDefaultFontFamily(defaultFontFamily),
        labelSmall = labelSmall.withDefaultFontFamily(defaultFontFamily),
        bodyLarge = bodyLarge.withDefaultFontFamily(defaultFontFamily),
        bodyMedium = bodyMedium.withDefaultFontFamily(defaultFontFamily),
        bodySmall = bodySmall.withDefaultFontFamily(defaultFontFamily),
        bodyExtraSmall = bodyExtraSmall.withDefaultFontFamily(defaultFontFamily),
        numeralExtraLarge = numeralExtraLarge.withDefaultFontFamily(defaultFontFamily),
        numeralLarge = numeralLarge.withDefaultFontFamily(defaultFontFamily),
        numeralMedium = numeralMedium.withDefaultFontFamily(defaultFontFamily),
        numeralSmall = numeralSmall.withDefaultFontFamily(defaultFontFamily),
        numeralExtraSmall = numeralExtraSmall.withDefaultFontFamily(defaultFontFamily),
    )

    /**
     * Creates a copy of Wear Remote Compose [RemoteTypography] from Wear Compose [Typography].
     *
     * Font families that can't be represented remotely, such as app-bundled resource fonts, are
     * dropped by the conversion. Use [defaultFontFamily] to map every style to a font available to
     * the player instead, for example `RemoteFontFamily.Named("device:google-sans-flex")`.
     *
     * @param typography the Wear Compose [Typography] to convert.
     * @param defaultFontFamily the [RemoteFontFamily] applied to every style. When
     *   [RemoteFontFamily.Default], styles keep any font family that could be converted from
     *   [typography].
     */
    public constructor(
        typography: Typography,
        defaultFontFamily: RemoteFontFamily,
    ) : this(
        defaultFontFamily = defaultFontFamily,
        arcLarge = typography.arcLarge.toRemoteTextStyle(),
        arcMedium = typography.arcMedium.toRemoteTextStyle(),
        arcSmall = typography.arcSmall.toRemoteTextStyle(),
        displayLarge = typography.displayLarge.toRemoteTextStyle(),
        displayMedium = typography.displayMedium.toRemoteTextStyle(),
        displaySmall = typography.displaySmall.toRemoteTextStyle(),
        titleLarge = typography.titleLarge.toRemoteTextStyle(),
        titleMedium = typography.titleMedium.toRemoteTextStyle(),
        titleSmall = typography.titleSmall.toRemoteTextStyle(),
        labelLarge = typography.labelLarge.toRemoteTextStyle(),
        labelMedium = typography.labelMedium.toRemoteTextStyle(),
        labelSmall = typography.labelSmall.toRemoteTextStyle(),
        bodyLarge = typography.bodyLarge.toRemoteTextStyle(),
        bodyMedium = typography.bodyMedium.toRemoteTextStyle(),
        bodySmall = typography.bodySmall.toRemoteTextStyle(),
        bodyExtraSmall = typography.bodyExtraSmall.toRemoteTextStyle(),
        numeralExtraLarge = typography.numeralExtraLarge.toRemoteTextStyle(),
        numeralLarge = typography.numeralLarge.toRemoteTextStyle(),
        numeralMedium = typography.numeralMedium.toRemoteTextStyle(),
        numeralSmall = typography.numeralSmall.toRemoteTextStyle(),
        numeralExtraSmall = typography.numeralExtraSmall.toRemoteTextStyle(),
    )

    /**
     * Returns a copy of this [RemoteTypography], optionally overriding some of the values.
     *
     * @param arcLarge The large curved arc text style.
     * @param arcMedium The medium curved arc text style, used by [RemoteTimeText].
     * @param arcSmall The small curved arc text style.
     * @param displayLarge The largest display headline style.
     * @param displayMedium The medium display headline style.
     * @param displaySmall The smallest display headline style.
     * @param titleLarge The largest title style.
     * @param titleMedium The medium title style.
     * @param titleSmall The smallest title style.
     * @param labelLarge The largest label style.
     * @param labelMedium The medium label style.
     * @param labelSmall The smallest label style.
     * @param bodyLarge The largest body text style.
     * @param bodyMedium The medium body text style.
     * @param bodySmall The small body text style.
     * @param bodyExtraSmall The smallest body text style.
     * @param numeralExtraLarge The extra-large numeral style.
     * @param numeralLarge The large numeral style.
     * @param numeralMedium The medium numeral style.
     * @param numeralSmall The small numeral style.
     * @param numeralExtraSmall The extra-small numeral style.
     * @return a copy of this [RemoteTypography] with the specified values overridden
     */
    public fun copy(
        arcLarge: RemoteTextStyle = this.arcLarge,
        arcMedium: RemoteTextStyle = this.arcMedium,
        arcSmall: RemoteTextStyle = this.arcSmall,
        displayLarge: RemoteTextStyle = this.displayLarge,
        displayMedium: RemoteTextStyle = this.displayMedium,
        displaySmall: RemoteTextStyle = this.displaySmall,
        titleLarge: RemoteTextStyle = this.titleLarge,
        titleMedium: RemoteTextStyle = this.titleMedium,
        titleSmall: RemoteTextStyle = this.titleSmall,
        labelLarge: RemoteTextStyle = this.labelLarge,
        labelMedium: RemoteTextStyle = this.labelMedium,
        labelSmall: RemoteTextStyle = this.labelSmall,
        bodyLarge: RemoteTextStyle = this.bodyLarge,
        bodyMedium: RemoteTextStyle = this.bodyMedium,
        bodySmall: RemoteTextStyle = this.bodySmall,
        bodyExtraSmall: RemoteTextStyle = this.bodyExtraSmall,
        numeralExtraLarge: RemoteTextStyle = this.numeralExtraLarge,
        numeralLarge: RemoteTextStyle = this.numeralLarge,
        numeralMedium: RemoteTextStyle = this.numeralMedium,
        numeralSmall: RemoteTextStyle = this.numeralSmall,
        numeralExtraSmall: RemoteTextStyle = this.numeralExtraSmall,
    ): RemoteTypography =
        RemoteTypography(
            arcLarge = arcLarge,
            arcMedium = arcMedium,
            arcSmall = arcSmall,
            displayLarge = displayLarge,
            displayMedium = displayMedium,
            displaySmall = displaySmall,
            titleLarge = titleLarge,
            titleMedium = titleMedium,
            titleSmall = titleSmall,
            labelLarge = labelLarge,
            labelMedium = labelMedium,
            labelSmall = labelSmall,
            bodyLarge = bodyLarge,
            bodyMedium = bodyMedium,
            bodySmall = bodySmall,
            bodyExtraSmall = bodyExtraSmall,
            numeralExtraLarge = numeralExtraLarge,
            numeralLarge = numeralLarge,
            numeralMedium = numeralMedium,
            numeralSmall = numeralSmall,
            numeralExtraSmall = numeralExtraSmall,
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteTypography) return false

        if (arcLarge != other.arcLarge) return false
        if (arcMedium != other.arcMedium) return false
        if (arcSmall != other.arcSmall) return false
        if (displayLarge != other.displayLarge) return false
        if (displayMedium != other.displayMedium) return false
        if (displaySmall != other.displaySmall) return false
        if (titleLarge != other.titleLarge) return false
        if (titleMedium != other.titleMedium) return false
        if (titleSmall != other.titleSmall) return false
        if (labelLarge != other.labelLarge) return false
        if (labelMedium != other.labelMedium) return false
        if (labelSmall != other.labelSmall) return false
        if (bodyLarge != other.bodyLarge) return false
        if (bodyMedium != other.bodyMedium) return false
        if (bodySmall != other.bodySmall) return false
        if (bodyExtraSmall != other.bodyExtraSmall) return false
        if (numeralExtraLarge != other.numeralExtraLarge) return false
        if (numeralLarge != other.numeralLarge) return false
        if (numeralMedium != other.numeralMedium) return false
        if (numeralSmall != other.numeralSmall) return false
        if (numeralExtraSmall != other.numeralExtraSmall) return false

        return true
    }

    override fun hashCode(): Int {
        var result = arcLarge.hashCode()
        result = 31 * result + arcMedium.hashCode()
        result = 31 * result + arcSmall.hashCode()
        result = 31 * result + displayLarge.hashCode()
        result = 31 * result + displayMedium.hashCode()
        result = 31 * result + displaySmall.hashCode()
        result = 31 * result + titleLarge.hashCode()
        result = 31 * result + titleMedium.hashCode()
        result = 31 * result + titleSmall.hashCode()
        result = 31 * result + labelLarge.hashCode()
        result = 31 * result + labelMedium.hashCode()
        result = 31 * result + labelSmall.hashCode()
        result = 31 * result + bodyLarge.hashCode()
        result = 31 * result + bodyMedium.hashCode()
        result = 31 * result + bodySmall.hashCode()
        result = 31 * result + bodyExtraSmall.hashCode()
        result = 31 * result + numeralExtraLarge.hashCode()
        result = 31 * result + numeralLarge.hashCode()
        result = 31 * result + numeralMedium.hashCode()
        result = 31 * result + numeralSmall.hashCode()
        result = 31 * result + numeralExtraSmall.hashCode()
        return result
    }

    override fun toString(): String {
        return "RemoteTypography(" +
            "arcLarge=$arcLarge, " +
            "arcMedium=$arcMedium, " +
            "arcSmall=$arcSmall, " +
            "displayLarge=$displayLarge, " +
            "displayMedium=$displayMedium, " +
            "displaySmall=$displaySmall, " +
            "titleLarge=$titleLarge, " +
            "titleMedium=$titleMedium, " +
            "titleSmall=$titleSmall, " +
            "labelLarge=$labelLarge, " +
            "labelMedium=$labelMedium, " +
            "labelSmall=$labelSmall, " +
            "bodyLarge=$bodyLarge, " +
            "bodyMedium=$bodyMedium, " +
            "bodySmall=$bodySmall, " +
            "bodyExtraSmall=$bodyExtraSmall, " +
            "numeralExtraLarge=$numeralExtraLarge, " +
            "numeralLarge=$numeralLarge, " +
            "numeralMedium=$numeralMedium, " +
            "numeralSmall=$numeralSmall, " +
            "numeralExtraSmall=$numeralExtraSmall)"
    }
}

/**
 * @return [this] if there is a [FontFamily] defined, otherwise copies [this] with [default] as the
 *   [FontFamily].
 */
private fun RemoteTextStyle.withDefaultFontFamily(default: RemoteFontFamily): RemoteTextStyle {
    return if (default == RemoteFontFamily.Default && fontFamily != null) this
    else copy(fontFamily = default)
}

internal fun CurvedTextStyle.toRemoteTextStyle(): RemoteTextStyle {
    val resolvedFontSize = if (fontSize.isSp) fontSize else TextUnit.Unspecified
    return TextStyle(
            color = color,
            fontSize = resolvedFontSize,
            fontWeight = fontWeight,
            fontStyle = fontStyle,
            fontSynthesis = fontSynthesis,
            fontFamily = fontFamily,
            letterSpacing = letterSpacing.resolveToSpOrUnspecified(resolvedFontSize),
            background = background,
            lineHeight = lineHeight.resolveToSpOrUnspecified(resolvedFontSize),
        )
        .toRemoteTextStyle()
}

private fun TextUnit.resolveToSpOrUnspecified(fontSize: TextUnit): TextUnit =
    when {
        isSp -> this
        isEm && value == 0f -> 0f.sp
        isEm && fontSize.isSp -> (value * fontSize.value).sp
        else -> TextUnit.Unspecified
    }
