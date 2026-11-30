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

package androidx.compose.remote.creation.compose.layout

import androidx.annotation.RestrictTo
import androidx.compose.remote.core.PaintContext
import androidx.compose.remote.core.operations.TextAttribute
import androidx.compose.remote.creation.compose.capture.LocalRemoteDensity
import androidx.compose.remote.creation.compose.capture.RemoteDensity
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteString
import androidx.compose.remote.creation.compose.state.RemoteTextUnit
import androidx.compose.remote.creation.compose.state.cacheKey
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.remote.creation.compose.text.RemoteFontStyle
import androidx.compose.remote.creation.compose.text.RemoteFontWeight
import androidx.compose.remote.creation.compose.text.RemoteTextStyle
import androidx.compose.remote.document.RemoteStringId
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember

private val DefaultFontSize: RemoteTextUnit = 12.rsp
private val EmptyRemoteString: RemoteString = "".rs

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@RemoteComposable
@Composable
public fun rememberRemoteTextMeasurer(
    style: RemoteTextStyle = RemoteTextStyle.Default
): RemoteTextMeasurer {
    val density = LocalRemoteDensity.current
    return remember(density, style) { RemoteTextMeasurer(density = density, style = style) }
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Immutable
public class RemoteTextMeasurer(
    internal val density: RemoteDensity,
    internal val style: RemoteTextStyle = RemoteTextStyle.Default,
) {
    @Stable
    public fun measureSingleLine(
        text: RemoteString,
        style: RemoteTextStyle = this.style,
        density: RemoteDensity = this.density,
    ): RemoteSingleLineTextBounds {
        val width = measureLayoutWidth(text, style, density)
        val height = measureLayoutHeight(text, style, density)
        val ascent = measureAscent(text, style, density)
        return RemoteSingleLineTextBounds(
            size = RemoteSize(width, height),
            baseline = 0f.rf - ascent,
        )
    }

    @Stable
    public fun measureFontMetrics(
        style: RemoteTextStyle = this.style,
        density: RemoteDensity = this.density,
    ): RemoteFontMetrics =
        RemoteFontMetrics(
            ascent = measureAscent(EmptyRemoteString, style, density),
            descent = measureDescent(EmptyRemoteString, style, density),
        )

    @Stable
    public fun measurePaintBounds(
        text: RemoteString,
        style: RemoteTextStyle = this.style,
        density: RemoteDensity = this.density,
    ): RemotePaintBounds =
        RemotePaintBounds(
            left = measureGlyphLeft(text, style, density),
            top = measureGlyphTop(text, style, density),
            right = measureGlyphRight(text, style, density),
            bottom = measureGlyphBottom(text, style, density),
        )

    @Stable
    public fun measureMonospaceWidth(
        text: RemoteString,
        style: RemoteTextStyle = this.style,
        density: RemoteDensity = this.density,
    ): RemoteFloat =
        measureAttribute(
            text,
            style,
            density,
            (TextAttribute.MEASURE_WIDTH.toInt() or TextAttribute.MEASURE_MONOSPACE_FLAG).toShort(),
        )

    /** Measures the layout advance width of [text], including side-bearings and spaces. */
    internal fun measureLayoutWidth(
        text: RemoteString,
        style: RemoteTextStyle = this.style,
        density: RemoteDensity = this.density,
    ): RemoteFloat =
        measureAttribute(
            text,
            style,
            density,
            (TextAttribute.MEASURE_WIDTH.toInt() or (PaintContext.TEXT_MEASURE_SPACES shl 8))
                .toShort(),
        )

    /** Measures the font-box layout height (`descent - ascent`) of [text]. */
    internal fun measureLayoutHeight(
        text: RemoteString,
        style: RemoteTextStyle = this.style,
        density: RemoteDensity = this.density,
    ): RemoteFloat =
        measureAttribute(
            text,
            style,
            density,
            (TextAttribute.MEASURE_HEIGHT.toInt() or TextAttribute.MEASURE_MAX_HEIGHT_FLAG)
                .toShort(),
        )

    /** Measures the tight left glyph ink bound of [text] relative to its origin. */
    internal fun measureGlyphLeft(
        text: RemoteString,
        style: RemoteTextStyle = this.style,
        density: RemoteDensity = this.density,
    ): RemoteFloat = measureAttribute(text, style, density, TextAttribute.MEASURE_LEFT)

    /** Measures the tight top glyph ink bound of [text] relative to its baseline. */
    internal fun measureGlyphTop(
        text: RemoteString,
        style: RemoteTextStyle = this.style,
        density: RemoteDensity = this.density,
    ): RemoteFloat = measureAttribute(text, style, density, TextAttribute.MEASURE_TOP)

    /** Measures the tight right glyph ink bound of [text] relative to its origin. */
    internal fun measureGlyphRight(
        text: RemoteString,
        style: RemoteTextStyle = this.style,
        density: RemoteDensity = this.density,
    ): RemoteFloat = measureAttribute(text, style, density, TextAttribute.MEASURE_RIGHT)

    /** Measures the tight bottom glyph ink bound of [text] relative to its baseline. */
    internal fun measureGlyphBottom(
        text: RemoteString,
        style: RemoteTextStyle = this.style,
        density: RemoteDensity = this.density,
    ): RemoteFloat = measureAttribute(text, style, density, TextAttribute.MEASURE_BOTTOM)

    /** Measures the font ascent of [text] relative to its baseline. */
    internal fun measureAscent(
        text: RemoteString,
        style: RemoteTextStyle = this.style,
        density: RemoteDensity = this.density,
    ): RemoteFloat =
        measureAttribute(
            text,
            style,
            density,
            (TextAttribute.MEASURE_TOP.toInt() or TextAttribute.MEASURE_MAX_HEIGHT_FLAG).toShort(),
        )

    /** Measures the font descent of [text] relative to its baseline. */
    internal fun measureDescent(
        text: RemoteString,
        style: RemoteTextStyle = this.style,
        density: RemoteDensity = this.density,
    ): RemoteFloat =
        measureAttribute(
            text,
            style,
            density,
            (TextAttribute.MEASURE_BOTTOM.toInt() or TextAttribute.MEASURE_MAX_HEIGHT_FLAG)
                .toShort(),
        )

    private fun measureAttribute(
        text: RemoteString,
        style: RemoteTextStyle,
        density: RemoteDensity,
        attributeType: Short,
    ): RemoteFloat {
        val resolvedFontSize = style.fontSize ?: this.style.fontSize ?: DefaultFontSize
        val textSize = resolvedFontSize.toPx(density)
        val resolvedWeight = style.fontWeight ?: this.style.fontWeight ?: RemoteFontWeight.Normal
        val resolvedStyle = style.fontStyle ?: this.style.fontStyle

        return RemoteFloat {
            val textSizeValue = getMaybeVariableFloat(textSize)
            document.writePaint { paint ->
                paint.setTextSize(textSizeValue)
                paint.setTextStyle(
                    0,
                    resolvedWeight.weight.constantValueOrNull?.toInt() ?: 400,
                    resolvedStyle == RemoteFontStyle.Italic,
                )
            }

            RemoteFloat(
                document.textAttribute(
                    RemoteStringId(getId(text)),
                    attributeType.toInt(),
                )
            )
        }
    }
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Immutable
public class RemoteSingleLineTextBounds(
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val size: RemoteSize,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val baseline: RemoteFloat,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteSingleLineTextBounds) return false
        return size.width == other.size.width &&
            size.height == other.size.height &&
            baseline == other.baseline
    }

    override fun hashCode(): Int {
        var result = size.width.cacheKey.hashCode()
        result = 31 * result + size.height.cacheKey.hashCode()
        result = 31 * result + baseline.cacheKey.hashCode()
        return result
    }

    override fun toString(): String = "RemoteSingleLineTextBounds(size=$size, baseline=$baseline)"
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Immutable
public class RemoteFontMetrics(
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val ascent: RemoteFloat,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val descent: RemoteFloat,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteFontMetrics) return false
        return ascent == other.ascent && descent == other.descent
    }

    override fun hashCode(): Int {
        var result = ascent.cacheKey.hashCode()
        result = 31 * result + descent.cacheKey.hashCode()
        return result
    }

    override fun toString(): String = "RemoteFontMetrics(ascent=$ascent, descent=$descent)"
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Immutable
public class RemotePaintBounds(
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val left: RemoteFloat,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val top: RemoteFloat,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val right: RemoteFloat,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val bottom: RemoteFloat,
) {
    public val width: RemoteFloat
        get() = right - left

    public val height: RemoteFloat
        get() = bottom - top

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemotePaintBounds) return false
        return left == other.left &&
            top == other.top &&
            right == other.right &&
            bottom == other.bottom
    }

    override fun hashCode(): Int {
        var result = left.cacheKey.hashCode()
        result = 31 * result + top.cacheKey.hashCode()
        result = 31 * result + right.cacheKey.hashCode()
        result = 31 * result + bottom.cacheKey.hashCode()
        return result
    }

    override fun toString(): String =
        "RemotePaintBounds(left=$left, top=$top, right=$right, bottom=$bottom)"
}
