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
package androidx.glance.adaptive.appwidget.components

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.style.TextAppearanceSpan
import android.util.DisplayMetrics
import android.util.TypedValue
import androidx.annotation.StyleRes
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.text.RemoteFontFamily
import androidx.compose.remote.creation.compose.text.RemoteFontVariation
import androidx.compose.remote.creation.compose.text.RemoteTextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.core.selection.WidthTier
import java.io.File
import kotlin.math.sqrt

/** Size text is measured at. Only its ratio to the width matters, so any size would do. */
private const val MEASURE_TEXT_SIZE = 100f

/** Smallest fraction of its type size a value is shrunk to before it is ellipsized instead. */
private const val MIN_TEXT_SCALE = 0.6f

/**
 * Largest `x` at which a box `width * x + extraWidth` wide and `height * x + extraHeight` high has
 * a diagonal of at most [diagonal], or `0` if there is none.
 */
private fun fitDiagonal(
    width: Float,
    extraWidth: Float,
    height: Float,
    extraHeight: Float,
    diagonal: Float,
): Float {
    val a = width * width + height * height
    val b = 2f * (width * extraWidth + height * extraHeight)
    val c = extraWidth * extraWidth + extraHeight * extraHeight - diagonal * diagonal
    if (c >= 0f || a <= 0f) return 0f
    return (sqrt(b * b - 4f * a * c) - b) / (2f * a)
}

/**
 * Converts a size in DP to the SP that are drawn that large at the font scale of [metrics], for
 * RemoteCompose text, which has no size in DP.
 */
internal fun dpToSp(sizeDp: Float, metrics: DisplayMetrics): Float {
    val px = sizeDp * metrics.density
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        TypedValue.deriveDimension(TypedValue.COMPLEX_UNIT_SP, px, metrics)
    } else {
        @Suppress("DEPRECATION")
        px / metrics.scaledDensity
    }
}

/**
 * A font that draws the design's `medium-wide-emphasized` type: a heavy, wide, rounded headline.
 *
 * The device's default font family cannot draw it: Roboto has no width past 100, so a heavy value
 * reads as condensed. Fonts are looked up on the app's device, which is also the host's except for
 * a widget projected to another device, where an unknown font falls back to the default one.
 *
 * The axes match the `TextAppearance.WideEmphasized` styles in
 * `res/values-v29/remoteviews_styles.xml`.
 *
 * @property family System font family, or `null` for the default one.
 * @property width The `wdth` axis.
 * @property opticalSize The `opsz` axis.
 * @property appearance Text appearance that draws the font with RemoteViews.
 */
internal enum class WideEmphasizedFont(
    private val family: String?,
    private val width: Float,
    private val opticalSize: Float,
    @StyleRes private val appearance: Int,
) {
    /** The design's font. */
    GoogleSansFlex(
        family = "google-sans-flex",
        width = 120f,
        opticalSize = 30f,
        appearance =
            R.style.GlanceAdaptiveAppwidgetRemoteviews_TextAppearance_WideEmphasized_GoogleSansFlex,
    ),

    /**
     * The design's font as its `extra-large-wide-emphasized` type draws it, on the widest cards.
     */
    GoogleSansFlexExtraWide(
        family = "google-sans-flex",
        width = 151f,
        opticalSize = 80f,
        appearance =
            R.style
                .GlanceAdaptiveAppwidgetRemoteviews_TextAppearance_WideEmphasized_GoogleSansFlexExtraWide,
    ),

    /** Not rounded, and narrower than the design's font at the same `wdth`, so drawn wider. */
    RobotoFlex(
        family = "roboto-flex",
        width = 151f,
        opticalSize = 30f,
        appearance =
            R.style.GlanceAdaptiveAppwidgetRemoteviews_TextAppearance_WideEmphasized_RobotoFlex,
    ),

    /** The default font family, as heavy and as wide as it goes. */
    Default(
        family = null,
        width = 120f,
        opticalSize = 30f,
        appearance =
            R.style.GlanceAdaptiveAppwidgetRemoteviews_TextAppearance_WideEmphasized_Default,
    );

    /**
     * Whether the device has [family]. Looking up an unknown family returns the default typeface,
     * but so does looking up a family that is the default one, which only its name tells apart.
     */
    private val isAvailable: Boolean
        get() {
            if (family == null) return true
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
            val typeface = Typeface.create(family, Typeface.NORMAL)
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                typeface.systemFontFamilyName == family
            } else {
                typeface != Typeface.DEFAULT
            }
        }

    /** The type for RemoteCompose, to be drawn at [RemoteComposeFonts.Black]. */
    fun remoteTextStyle(): RemoteTextStyle =
        RemoteTextStyle(
            // The player only applies axes to a font it finds by its file name in /system/fonts.
            fontFamily = if (this == RobotoFlex) RemoteFontFamily.Named("RobotoFlex") else null,
            fontVariationSettings =
                RemoteFontVariation.Settings(
                    RemoteFontVariation.weight(WEIGHT.toFloat().rf),
                    RemoteFontVariation.width(width.rf),
                    RemoteFontVariation.Setting("ROND", ROUNDNESS.rf),
                    RemoteFontVariation.opticalSizing(opticalSize.rf),
                ),
        )

    /**
     * The type for RemoteViews. A span, since RemoteViews cannot set a view's font. Below API 29,
     * where a span has no axes, the view's own bold text appearance is left to draw [text]. Any
     * spans [text] has already are kept.
     */
    fun styledText(context: Context, text: CharSequence): CharSequence {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return text
        val span = TextAppearanceSpan(context, appearance)
        return SpannableString(text).apply {
            setSpan(span, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    /** Width, in DP, of [text] drawn [textSizeDp] large. */
    fun textWidthDp(text: String, textSizeDp: Float): Float = widthMeasurer(textSizeDp)(text)

    /**
     * Returns a function measuring the width, in DP, of text drawn [textSizeDp] large, reusing one
     * [Paint] across calls.
     */
    fun widthMeasurer(textSizeDp: Float): (String) -> Float {
        val paint = measuringPaint()
        val scale = textSizeDp / MEASURE_TEXT_SIZE
        return { text -> paint.measureText(text) * scale }
    }

    /**
     * Returns the size, in DP, to draw [text] at below a glyph: [fontSize] at the user's font
     * scale, or smaller when that does not fit. A value is not shrunk below [MIN_TEXT_SCALE] of its
     * unscaled size, past which it is left to ellipsize.
     *
     * In DP rather than SP because the ring does not grow with the font scale, and because SP is
     * not proportional to it from API 34 on.
     *
     * @param maxWidthDp Room for the text's width.
     * @param glyphSizeDp Edge length of the glyph stacked on the text, or `0` for none.
     * @param maxDiagonalDp Diameter of the circle the glyph and the text have to stay in together.
     * @param metrics Display metrics carrying the user's font scale.
     */
    fun fitTextSizeDp(
        text: String,
        fontSize: TextUnit,
        maxWidthDp: Float,
        glyphSizeDp: Float,
        maxDiagonalDp: Float,
        metrics: DisplayMetrics,
    ): Float {
        val paint = measuringPaint()
        val width = paint.measureText(text) / MEASURE_TEXT_SIZE
        val height = paint.fontMetrics.run { descent - ascent } / MEASURE_TEXT_SIZE
        val scaled =
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, fontSize.value, metrics) /
                metrics.density
        val fitted =
            minOf(
                scaled,
                maxWidthDp / width,
                // The stack is as wide as the wider of the two, so both have to fit.
                fitDiagonal(width, 0f, height, glyphSizeDp, maxDiagonalDp),
                fitDiagonal(0f, glyphSizeDp, height, glyphSizeDp, maxDiagonalDp),
            )
        return maxOf(fitted, minOf(scaled, fontSize.value * MIN_TEXT_SCALE))
    }

    /** A paint that measures text as this font draws it, at [MEASURE_TEXT_SIZE]. */
    private fun measuringPaint(): Paint {
        val paint = Paint()
        paint.textSize = MEASURE_TEXT_SIZE
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            paint.typeface = Typeface.DEFAULT_BOLD
        } else {
            paint.typeface =
                if (family != null) Typeface.create(family, Typeface.NORMAL)
                else Typeface.create(Typeface.DEFAULT, WEIGHT, false)
            paint.fontVariationSettings =
                "'wght' $WEIGHT, 'wdth' $width, 'ROND' $ROUNDNESS, 'opsz' $opticalSize"
        }
        return paint
    }

    companion object {
        /** Where the player finds [RobotoFlex]. */
        private const val ROBOTO_FLEX_PATH = "/system/fonts/RobotoFlex-Regular.ttf"

        /** Looked up once, as the system's fonts do not change while it runs. */
        private val hasRobotoFlexFile: Boolean by
            lazy(LazyThreadSafetyMode.PUBLICATION) { File(ROBOTO_FLEX_PATH).exists() }

        private const val WEIGHT = 900
        private const val ROUNDNESS = 100f

        /**
         * The closest font to the design's that this device's RemoteViews hosts can draw, on a
         * widget [width] wide.
         */
        fun forRemoteViews(width: WidthTier = WidthTier.W1): WideEmphasizedFont =
            when {
                GoogleSansFlex.isAvailable ->
                    if (width == WidthTier.W4) GoogleSansFlexExtraWide else GoogleSansFlex
                RobotoFlex.isAvailable -> RobotoFlex
                else -> Default
            }

        /**
         * The closest font to the design's that this device's RemoteCompose player can draw.
         *
         * Never [GoogleSansFlex]: devices keep it outside `/system/fonts`, where the player does
         * not look for fonts to apply axes to, so it would be neither wide nor rounded.
         */
        fun forRemoteCompose(): WideEmphasizedFont = if (hasRobotoFlexFile) RobotoFlex else Default
    }
}
