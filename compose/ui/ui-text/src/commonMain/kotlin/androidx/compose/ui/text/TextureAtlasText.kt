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

package androidx.compose.ui.text

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TextureAtlasScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.takeOrElse
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isUnspecified
import androidx.compose.ui.unit.takeOrElse
import androidx.compose.ui.util.fastRoundToInt
import kotlin.math.min

/**
 * Adds a text or emoji sprite to the atlas.
 *
 * Defaults [TextStyle.color] to [Color.White] (when neither [TextStyle.color] nor [TextStyle.brush]
 * is specified) so sprites can be tinted when drawn, and [TextStyle.textAlign] to
 * [TextAlign.Center].
 *
 * - When [size] is [DpSize.Unspecified], sizes the sprite to the measured [text] bounds and
 *   defaults [TextStyle.fontSize] to the equivalent of `48.dp`, regardless of font scale. Clips any
 *   drawing outside the measured bounds, such as a [TextStyle.shadow]. If [text] measures to zero
 *   width or height, adds a `1x1` pixel blank sprite.
 * - When [size] is specified, centers [text] vertically inside [size], wraps at [size]'s width, and
 *   clips overflow. Defaults [TextStyle.fontSize] to 80% of [size]'s smaller dimension, regardless
 *   of font scale. An explicit [TextStyle.fontSize] in `sp` scales with font scale while [size]
 *   does not, so large values can clip.
 *
 * In either case, if either dimension exceeds `1024` pixels, scales both down proportionally so the
 * larger dimension is `1024` pixels (at least `1` pixel per dimension).
 *
 * Resolves fonts synchronously when building the atlas. If [style] uses an asynchronous
 * downloadable font that has not finished loading, draws the fallback font into the sprite; call
 * [FontFamily.Resolver.preload] beforehand or rebuild the atlas once the font finishes loading.
 *
 * Measures [text] with [textMeasurer] on the thread that builds the atlas. In composition, pass the
 * [TextMeasurer] from [rememberTextMeasurer] (with a cache size at least the number of distinct
 * text sprites) so rebuilds reuse cached layouts for unchanged sprites.
 *
 * Note: [TextMeasurer] is not safe to use from multiple threads at once; when calling
 * [buildTextureAtlas][androidx.compose.ui.graphics.buildTextureAtlas] off the main thread, use a
 * [TextMeasurer] that no other thread uses during the build.
 *
 * @sample androidx.compose.ui.text.samples.TextureAtlasAddTextSample
 * @param textMeasurer measures and lays out [text] using its font family resolver and locale list;
 *   [addText] overrides its default density and layout direction to match the atlas
 * @param text text or emoji to render into the sprite
 * @param style text styling configuration such as color, font size, or font family
 * @param size fixed sprite size. Defaults to [DpSize.Unspecified] to fit the measured [text] bounds
 * @throws IllegalArgumentException if [size] is specified and does not have finite positive width
 *   and height
 * @throws IllegalStateException if called outside
 *   [buildTextureAtlas][androidx.compose.ui.graphics.buildTextureAtlas] or
 *   [rememberTextureAtlas][androidx.compose.ui.graphics.rememberTextureAtlas], or from inside an
 *   [addSprite][TextureAtlasScope.addSprite] callback
 */
public fun TextureAtlasScope.addText(
    textMeasurer: TextMeasurer,
    text: String,
    style: TextStyle = TextStyle.Default,
    size: DpSize = DpSize.Unspecified,
) {
    if (size.isUnspecified) {
        addIntrinsicText(textMeasurer, text, style)
    } else {
        addSizedText(textMeasurer, text, style, size)
    }
}

private fun TextureAtlasScope.addIntrinsicText(
    textMeasurer: TextMeasurer,
    text: String,
    style: TextStyle,
) {
    // Reading density first also throws if the scope is used outside its block, before any text
    // is measured.
    val measureDensity = density
    val measureLayoutDirection = layoutDirection
    val textLayoutResult =
        textMeasurer.measure(
            text = text,
            style = resolveTextStyle(style) { with(measureDensity) { DefaultTextSize.toSp() } },
            overflow = TextOverflow.Visible,
            layoutDirection = measureLayoutDirection,
            density = measureDensity,
        )
    val measuredWidth = textLayoutResult.size.width
    val measuredHeight = textLayoutResult.size.height
    if (measuredWidth <= 0 || measuredHeight <= 0) {
        addSprite(size = with(measureDensity) { DpSize(1.toDp(), 1.toDp()) }) {}
    } else {
        val spriteSize =
            with(measureDensity) { DpSize(measuredWidth.toDp(), measuredHeight.toDp()) }
        addSprite(size = spriteSize) { drawScaledText(textLayoutResult) }
    }
}

private fun TextureAtlasScope.addSizedText(
    textMeasurer: TextMeasurer,
    text: String,
    style: TextStyle,
    targetSize: DpSize,
) {
    addSprite(size = targetSize) {
        val drawDensity = drawContext.density
        val textLayoutResult =
            textMeasurer.measure(
                text = text,
                style =
                    resolveTextStyle(style) {
                        with(drawDensity) { (size.minDimension * DefaultTextSizeRatio).toSp() }
                    },
                overflow = TextOverflow.Visible,
                constraints = Constraints.fixedWidth(size.width.fastRoundToInt()),
                layoutDirection = layoutDirection,
                density = drawDensity,
            )
        drawText(
            textLayoutResult = textLayoutResult,
            topLeft = Offset(0f, (size.height - textLayoutResult.size.height) / 2f),
        )
    }
}

private inline fun resolveTextStyle(
    style: TextStyle,
    defaultFontSize: () -> TextUnit,
): TextStyle {
    val color = if (style.brush == null) style.color.takeOrElse { Color.White } else style.color
    val fontSize = style.fontSize.takeOrElse(defaultFontSize)
    val textAlign = style.textAlign.takeOrElse { TextAlign.Center }
    return style.copy(color = color, fontSize = fontSize, textAlign = textAlign)
}

private fun DrawScope.drawScaledText(textLayoutResult: TextLayoutResult) {
    val textWidth = textLayoutResult.size.width
    val textHeight = textLayoutResult.size.height
    val scale = min(size.width / textWidth, size.height / textHeight)
    if (scale < 1f) {
        translate(
            left = (size.width - textWidth * scale) / 2f,
            top = (size.height - textHeight * scale) / 2f,
        ) {
            scale(scale = scale, pivot = Offset.Zero) {
                drawText(textLayoutResult = textLayoutResult)
            }
        }
    } else {
        drawText(textLayoutResult = textLayoutResult)
    }
}

/** Default font size used by [addText] when [TextStyle.fontSize] is unspecified. */
private val DefaultTextSize = 48.dp

/**
 * Default ratio of font size to the smaller dimension of `size` when an explicit size is provided,
 * leaving room for font ascenders, descenders, and emoji glyph overhang.
 */
private const val DefaultTextSizeRatio = 0.8f
