/*
 * Copyright 2019 The Android Open Source Project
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

import androidx.collection.LruCache
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrain
import kotlin.math.ceil

/**
 * Use cases that converge to this number;
 * - Static text is drawn on canvas for legend and labels.
 * - Text toggles between enumerated states bold, italic.
 * - Multiple texts drawn but only their colors are animated.
 *
 * If text layout is always called with different inputs, this number is a good stopping point so
 * that cache does not becomes unnecessarily large and miss penalty stays low. Of course developers
 * should be aware that in a use case like that the cache should explicitly be disabled.
 */
private const val DefaultCacheSize = 8

/**
 * Measures text to prepare it for drawing.
 *
 * Create instances using [rememberTextMeasurer] in Composable contexts to inherit default
 * composition locals.
 *
 * Caches layout results internally using an LRU cache to optimize repeated measure calls.
 *
 * Reuses the cached layout when changing only draw-affected parameters:
 * - [TextStyle.color] or [TextStyle.brush]
 * - [TextStyle.shadow]
 * - [TextStyle.textDecoration]
 * - [TextStyle.drawStyle]
 *
 * This makes animating draw-only parameters highly efficient.
 *
 * Layout-affecting changes like text, font size, or constraints calculate a new layout. These new
 * layouts may evict older entries once the cache reaches capacity.
 *
 * Provide [FontFamily.Resolver], [LayoutDirection], [Density] and [Locale] during construction.
 * [TextMeasurer] uses these as defaults when skipped in [measure] calls.
 *
 * @param defaultFontFamilyResolver resolver to load fonts defined in styles
 * @param defaultLocaleList the default locale list to use for formatting.
 * @param defaultLayoutDirection layout direction of the measurement environment
 * @param defaultDensity density of the measurement environment, used for scaling fonts
 * @param cacheSize sets the maximum number of cached layouts. Match this to the number of distinct
 *   layouts calculated repeatedly
 */
@Immutable
public class TextMeasurer(
    private val defaultFontFamilyResolver: FontFamily.Resolver,
    private val defaultLocaleList: LocaleList,
    private val defaultDensity: Density,
    private val defaultLayoutDirection: LayoutDirection,
    private val cacheSize: Int = DefaultCacheSize,
) {
    @Deprecated("Replace with overload that takes a default locale list")
    @Suppress("DEPRECATION")
    public constructor(
        defaultFontFamilyResolver: FontFamily.Resolver,
        defaultDensity: Density,
        defaultLayoutDirection: LayoutDirection,
        cacheSize: Int = DefaultCacheSize,
    ) : this(
        defaultFontFamilyResolver,
        LocaleList.current,
        defaultDensity,
        defaultLayoutDirection,
        cacheSize,
    )

    private val textLayoutCache: TextLayoutCache? =
        if (cacheSize > 0) {
            TextLayoutCache(cacheSize)
        } else null

    /**
     * Creates a [TextLayoutResult] according to given parameters.
     *
     * This function supports laying out text that consists of multiple paragraphs, includes
     * placeholders, wraps around soft line breaks, and might overflow outside the specified size.
     *
     * Most parameters for text affect the final text layout. One pixel change in [constraints]
     * boundaries can displace a word to another line which would cause a chain reaction that
     * completely changes how text is rendered.
     *
     * On the other hand, some attributes only play a role when drawing the created text layout. For
     * example text layout can be created completely in black color but we can apply
     * [TextStyle.color] later in draw phase. This also means that animating text color shouldn't
     * invalidate text layout.
     *
     * Thus, [textLayoutCache] helps in the process of converting a set of text layout inputs to a
     * text layout while ignoring non-layout-affecting attributes. Iterative calls that use the same
     * input parameters should benefit from substantial performance improvements.
     *
     * @param text the text to be laid out
     * @param style the [TextStyle] to be applied to the whole text
     * @param overflow How visual overflow should be handled.
     * @param softWrap whether to wrap text at soft line breaks. When true, wraps text to the next
     *   line when it exceeds layout bounds. When false, positions text as if there was unlimited
     *   horizontal space, which may cause it to clip or overflow according to [overflow].
     * @param maxLines An optional maximum number of lines for the text to span, wrapping if
     *   necessary. If the text exceeds the given number of lines, it will be truncated according to
     *   [overflow] and [softWrap]. If it is not null, then it must be greater than zero.
     * @param placeholders a list of [Placeholder]s that specify ranges of text which will be
     *   skipped during layout and replaced with [Placeholder]. It's required that the range of each
     *   [Placeholder] doesn't cross paragraph boundary, otherwise [IllegalArgumentException] is
     *   thrown.
     * @param constraints how wide and tall the text is allowed to be. [Constraints.maxWidth] will
     *   define the width of the MultiParagraph. [Constraints.maxHeight] helps defining the number
     *   of lines that fit with ellipsis is true. [Constraints.minWidth] defines the minimum width
     *   the resulting [TextLayoutResult.size] will report. [Constraints.minHeight] is no-op.
     * @param layoutDirection layout direction of the measurement environment. If not specified,
     *   defaults to the value that was given during initialization of this [TextMeasurer].
     * @param density density of the measurement environment. If not specified, defaults to the
     *   value that was given during initialization of this [TextMeasurer].
     * @param fontFamilyResolver to be used to load the font given in [SpanStyle]s. If not
     *   specified, defaults to the value that was given during initialization of this
     *   [TextMeasurer].
     * @param skipCache Disables cache optimization if it is passed as true.
     * @param defaultLocaleList the locale list to use if none is specified as part of [style]. If
     *   not specified, defaults to the value that was given during initialization of this
     *   [TextMeasurer].
     * @sample androidx.compose.ui.text.samples.measureTextAnnotatedString
     */
    @Stable
    public fun measure(
        text: AnnotatedString,
        style: TextStyle = TextStyle.Default,
        overflow: TextOverflow = TextOverflow.Clip,
        softWrap: Boolean = true,
        maxLines: Int = Int.MAX_VALUE,
        placeholders: List<AnnotatedString.Range<Placeholder>> = listOf(),
        constraints: Constraints = Constraints(),
        layoutDirection: LayoutDirection = this.defaultLayoutDirection,
        density: Density = this.defaultDensity,
        fontFamilyResolver: FontFamily.Resolver = this.defaultFontFamilyResolver,
        skipCache: Boolean = false,
        defaultLocaleList: LocaleList = this.defaultLocaleList,
    ): TextLayoutResult {
        val requestedTextLayoutInput =
            TextLayoutInput(
                text,
                style,
                placeholders,
                maxLines,
                softWrap,
                overflow,
                density,
                layoutDirection,
                fontFamilyResolver,
                defaultLocaleList,
                constraints,
            )

        if (skipCache || textLayoutCache == null) {
            return layout(requestedTextLayoutInput)
        }

        val cacheResult = textLayoutCache.get(requestedTextLayoutInput)

        return if (cacheResult != null) {
            cacheResult.copy(
                layoutInput = requestedTextLayoutInput,
                size =
                    constraints.constrain(
                        IntSize(
                            cacheResult.multiParagraph.width.ceilToInt(),
                            cacheResult.multiParagraph.height.ceilToInt(),
                        )
                    ),
            )
        } else {
            layout(requestedTextLayoutInput).also {
                textLayoutCache.put(requestedTextLayoutInput, it)
            }
        }
    }

    /**
     * Creates a [TextLayoutResult] according to given parameters.
     *
     * This function supports laying out text that consists of multiple paragraphs, includes
     * placeholders, wraps around soft line breaks, and might overflow outside the specified size.
     *
     * Most parameters for text affect the final text layout. One pixel change in [constraints]
     * boundaries can displace a word to another line which would cause a chain reaction that
     * completely changes how text is rendered.
     *
     * On the other hand, some attributes only play a role when drawing the created text layout. For
     * example text layout can be created completely in black color but we can apply
     * [TextStyle.color] later in draw phase. This also means that animating text color shouldn't
     * invalidate text layout.
     *
     * Thus, [textLayoutCache] helps in the process of converting a set of text layout inputs to a
     * text layout while ignoring non-layout-affecting attributes. Iterative calls that use the same
     * input parameters should benefit from substantial performance improvements.
     *
     * @param text the text to be laid out
     * @param style the [TextStyle] to be applied to the whole text
     * @param overflow How visual overflow should be handled.
     * @param softWrap whether to wrap text at soft line breaks. When true, wraps text to the next
     *   line when it exceeds layout bounds. When false, positions text as if there was unlimited
     *   horizontal space, which may cause it to clip or overflow according to [overflow].
     * @param maxLines An optional maximum number of lines for the text to span, wrapping if
     *   necessary. If the text exceeds the given number of lines, it will be truncated according to
     *   [overflow] and [softWrap]. If it is not null, then it must be greater than zero.
     * @param placeholders a list of [Placeholder]s that specify ranges of text which will be
     *   skipped during layout and replaced with [Placeholder]. It's required that the range of each
     *   [Placeholder] doesn't cross paragraph boundary, otherwise [IllegalArgumentException] is
     *   thrown.
     * @param constraints how wide and tall the text is allowed to be. [Constraints.maxWidth] will
     *   define the width of the MultiParagraph. [Constraints.maxHeight] helps defining the number
     *   of lines that fit with ellipsis is true. [Constraints.minWidth] defines the minimum width
     *   the resulting [TextLayoutResult.size] will report. [Constraints.minHeight] is no-op.
     * @param layoutDirection layout direction of the measurement environment. If not specified,
     *   defaults to the value that was given during initialization of this [TextMeasurer].
     * @param density density of the measurement environment. If not specified, defaults to the
     *   value that was given during initialization of this [TextMeasurer].
     * @param fontFamilyResolver to be used to load the font given in [SpanStyle]s. If not
     *   specified, defaults to the value that was given during initialization of this
     *   [TextMeasurer].
     * @param skipCache Disables cache optimization if it is passed as true.
     * @sample androidx.compose.ui.text.samples.measureTextAnnotatedString
     */
    @Stable
    @Deprecated("Maintained for binary compatibility", level = DeprecationLevel.HIDDEN)
    public fun measure(
        text: AnnotatedString,
        style: TextStyle = TextStyle.Default,
        overflow: TextOverflow = TextOverflow.Clip,
        softWrap: Boolean = true,
        maxLines: Int = Int.MAX_VALUE,
        placeholders: List<AnnotatedString.Range<Placeholder>> = listOf(),
        constraints: Constraints = Constraints(),
        layoutDirection: LayoutDirection = this.defaultLayoutDirection,
        density: Density = this.defaultDensity,
        fontFamilyResolver: FontFamily.Resolver = this.defaultFontFamilyResolver,
        skipCache: Boolean = false,
    ): TextLayoutResult =
        measure(
            text = text,
            style = style,
            overflow = overflow,
            softWrap = softWrap,
            maxLines = maxLines,
            placeholders = placeholders,
            constraints = constraints,
            layoutDirection = layoutDirection,
            density = density,
            fontFamilyResolver = fontFamilyResolver,
            skipCache = skipCache,
        )

    /**
     * Creates a [TextLayoutResult] according to given parameters.
     *
     * This function supports laying out text that consists of multiple paragraphs, includes
     * placeholders, wraps around soft line breaks, and might overflow outside the specified size.
     *
     * Most parameters for text affect the final text layout. One pixel change in [constraints]
     * boundaries can displace a word to another line which would cause a chain reaction that
     * completely changes how text is rendered.
     *
     * On the other hand, some attributes only play a role when drawing the created text layout. For
     * example text layout can be created completely in black color but we can apply
     * [TextStyle.color] later in draw phase. This also means that animating text color shouldn't
     * invalidate text layout.
     *
     * Thus, [textLayoutCache] helps in the process of converting a set of text layout inputs to a
     * text layout while ignoring non-layout-affecting attributes. Iterative calls that use the same
     * input parameters should benefit from substantial performance improvements.
     *
     * @param text the text to be laid out
     * @param style the [TextStyle] to be applied to the whole text
     * @param overflow How visual overflow should be handled.
     * @param softWrap whether to wrap text at soft line breaks. When true, wraps text to the next
     *   line when it exceeds layout bounds. When false, positions text as if there was unlimited
     *   horizontal space, which may cause it to clip or overflow according to [overflow].
     * @param maxLines An optional maximum number of lines for the text to span, wrapping if
     *   necessary. If the text exceeds the given number of lines, it will be truncated according to
     *   [overflow] and [softWrap]. If it is not null, then it must be greater than zero.
     * @param constraints how wide and tall the text is allowed to be. [Constraints.maxWidth] will
     *   define the width of the MultiParagraph. [Constraints.maxHeight] helps defining the number
     *   of lines that fit with ellipsis is true. [Constraints.minWidth] defines the minimum width
     *   the resulting [TextLayoutResult.size] will report. [Constraints.minHeight] is no-op.
     * @param layoutDirection layout direction of the measurement environment. If not specified,
     *   defaults to the value that was given during initialization of this [TextMeasurer].
     * @param density density of the measurement environment. If not specified, defaults to the
     *   value that was given during initialization of this [TextMeasurer].
     * @param fontFamilyResolver to be used to load the font given in [SpanStyle]s. If not
     *   specified, defaults to the value that was given during initialization of this
     *   [TextMeasurer].
     * @param skipCache Disables cache optimization if it is passed as true.
     * @param defaultLocaleList the locale list to use if none is specified as part of [style]. If
     *   specified, defaults to the value that was given during initialization of this
     *   [TextMeasurer].
     * @sample androidx.compose.ui.text.samples.measureTextStringWithConstraints
     */
    @Stable
    public fun measure(
        text: String,
        style: TextStyle = TextStyle.Default,
        overflow: TextOverflow = TextOverflow.Clip,
        softWrap: Boolean = true,
        maxLines: Int = Int.MAX_VALUE,
        constraints: Constraints = Constraints(),
        layoutDirection: LayoutDirection = this.defaultLayoutDirection,
        density: Density = this.defaultDensity,
        fontFamilyResolver: FontFamily.Resolver = this.defaultFontFamilyResolver,
        skipCache: Boolean = false,
        defaultLocaleList: LocaleList = this.defaultLocaleList,
    ): TextLayoutResult =
        measure(
            text = AnnotatedString(text),
            style = style,
            overflow = overflow,
            softWrap = softWrap,
            maxLines = maxLines,
            constraints = constraints,
            layoutDirection = layoutDirection,
            density = density,
            fontFamilyResolver = fontFamilyResolver,
            skipCache = skipCache,
            defaultLocaleList = defaultLocaleList,
        )

    /**
     * Creates a [TextLayoutResult] according to given parameters.
     *
     * This function supports laying out text that consists of multiple paragraphs, includes
     * placeholders, wraps around soft line breaks, and might overflow outside the specified size.
     *
     * Most parameters for text affect the final text layout. One pixel change in [constraints]
     * boundaries can displace a word to another line which would cause a chain reaction that
     * completely changes how text is rendered.
     *
     * On the other hand, some attributes only play a role when drawing the created text layout. For
     * example text layout can be created completely in black color but we can apply
     * [TextStyle.color] later in draw phase. This also means that animating text color shouldn't
     * invalidate text layout.
     *
     * Thus, [textLayoutCache] helps in the process of converting a set of text layout inputs to a
     * text layout while ignoring non-layout-affecting attributes. Iterative calls that use the same
     * input parameters should benefit from substantial performance improvements.
     *
     * @param text the text to be laid out
     * @param style the [TextStyle] to be applied to the whole text
     * @param overflow How visual overflow should be handled.
     * @param softWrap whether to wrap text at soft line breaks. When true, wraps text to the next
     *   line when it exceeds layout bounds. When false, positions text as if there was unlimited
     *   horizontal space, which may cause it to clip or overflow according to [overflow].
     * @param maxLines An optional maximum number of lines for the text to span, wrapping if
     *   necessary. If the text exceeds the given number of lines, it will be truncated according to
     *   [overflow] and [softWrap]. If it is not null, then it must be greater than zero.
     * @param constraints how wide and tall the text is allowed to be. [Constraints.maxWidth] will
     *   define the width of the MultiParagraph. [Constraints.maxHeight] helps defining the number
     *   of lines that fit with ellipsis is true. [Constraints.minWidth] defines the minimum width
     *   the resulting [TextLayoutResult.size] will report. [Constraints.minHeight] is no-op.
     * @param layoutDirection layout direction of the measurement environment. If not specified,
     *   defaults to the value that was given during initialization of this [TextMeasurer].
     * @param density density of the measurement environment. If not specified, defaults to the
     *   value that was given during initialization of this [TextMeasurer].
     * @param fontFamilyResolver to be used to load the font given in [SpanStyle]s. If not
     *   specified, defaults to the value that was given during initialization of this
     *   [TextMeasurer].
     * @param skipCache Disables cache optimization if it is passed as true.
     * @sample androidx.compose.ui.text.samples.measureTextStringWithConstraints
     */
    @Stable
    @Deprecated("Maintained for binary compatibility", level = DeprecationLevel.HIDDEN)
    public fun measure(
        text: String,
        style: TextStyle = TextStyle.Default,
        overflow: TextOverflow = TextOverflow.Clip,
        softWrap: Boolean = true,
        maxLines: Int = Int.MAX_VALUE,
        constraints: Constraints = Constraints(),
        layoutDirection: LayoutDirection = this.defaultLayoutDirection,
        density: Density = this.defaultDensity,
        fontFamilyResolver: FontFamily.Resolver = this.defaultFontFamilyResolver,
        skipCache: Boolean = false,
    ): TextLayoutResult =
        measure(
            text = text,
            style = style,
            overflow = overflow,
            softWrap = softWrap,
            maxLines = maxLines,
            constraints = constraints,
            layoutDirection = layoutDirection,
            density = density,
            fontFamilyResolver = fontFamilyResolver,
            skipCache = skipCache,
        )

    internal companion object {
        /**
         * Computes the visual position of the glyphs for painting the text.
         *
         * The text will layout with a width that's as close to its max intrinsic width as possible
         * while still being greater than or equal to `minWidth` and less than or equal to
         * `maxWidth`.
         */
        private fun layout(textLayoutInput: TextLayoutInput): TextLayoutResult =
            with(textLayoutInput) {
                val nonNullIntrinsics =
                    MultiParagraphIntrinsics(
                        annotatedString = text,
                        style = resolveDefaults(style, layoutDirection),
                        density = density,
                        fontFamilyResolver = fontFamilyResolver,
                        defaultLocaleList = defaultLocaleList,
                        placeholders = placeholders,
                        softWrap = softWrap,
                    )

                val minWidth = constraints.minWidth
                val widthMatters = softWrap || overflow.isEllipsis
                val maxWidth =
                    if (widthMatters && constraints.hasBoundedWidth) {
                        constraints.maxWidth
                    } else {
                        Constraints.Infinity
                    }

                // This is a fallback behavior because native text layout doesn't support multiple
                // ellipsis in one text layout.
                // When softWrap is turned off and overflow is ellipsis, it's expected that each
                // line
                // that exceeds maxWidth will be ellipsized.
                // For example,
                // input text:
                //     "AAAA\nAAAA"
                // maxWidth:
                //     3 * fontSize that only allow 3 characters to be displayed each line.
                // expected output:
                //     AA…
                //     AA…
                // Here we assume there won't be any '\n' character when softWrap is false. And make
                // maxLines 1 to implement the similar behavior.
                val overwriteMaxLines = !softWrap && overflow.isEllipsis
                val finalMaxLines = if (overwriteMaxLines) 1 else maxLines

                // if minWidth == maxWidth the width is fixed.
                //    therefore we can pass that value to our paragraph and use it
                // if minWidth != maxWidth there is a range
                //    then we should check if the max intrinsic width is in this range to decide the
                //    width to be passed to Paragraph
                //        if max intrinsic width is between minWidth and maxWidth
                //           we can use it to layout
                //        else if max intrinsic width is greater than maxWidth, we can only use
                // maxWidth
                //        else if max intrinsic width is less than minWidth, we should use minWidth
                val width =
                    if (minWidth == maxWidth) {
                        maxWidth
                    } else {
                        nonNullIntrinsics.maxIntrinsicWidth.ceilToInt().coerceIn(minWidth, maxWidth)
                    }

                val multiParagraph =
                    MultiParagraph(
                        intrinsics = nonNullIntrinsics,
                        constraints =
                            Constraints.fitPrioritizingWidth(
                                minWidth = 0,
                                maxWidth = width,
                                minHeight = 0,
                                maxHeight = constraints.maxHeight,
                            ),
                        // This is a fallback behavior for ellipsis. Native
                        maxLines = finalMaxLines,
                        overflow = overflow,
                    )

                return TextLayoutResult(
                    layoutInput = textLayoutInput,
                    multiParagraph = multiParagraph,
                    size =
                        constraints.constrain(
                            IntSize(
                                ceil(multiParagraph.width).toInt(),
                                ceil(multiParagraph.height).toInt(),
                            )
                        ),
                )
            }
    }
}

/**
 * Keeps a layout cache of TextLayoutInput, TextLayoutResult pairs. Any non-layout affecting change
 * in TextLayoutInput (color, brush, shadow, TextDecoration) is ignored by this cache.
 *
 * @param capacity Maximum size of the cache. Size unit is the number of [CacheTextLayoutInput] and
 *   [TextLayoutResult] pairs.
 * @throws IllegalArgumentException if capacity is not a positive integer.
 */
internal class TextLayoutCache(capacity: Int = DefaultCacheSize) {
    // Do not allocate an LRU cache if the size is just 1.
    private val cache: LruCache<CacheTextLayoutInput, TextLayoutResult>? =
        if (capacity != 1) {
            // 0 or negative cache size is also handled by LruCache.
            LruCache(capacity)
        } else {
            null
        }

    private var singleSizeCacheInput: CacheTextLayoutInput? = null
    private var singleSizeCacheResult: TextLayoutResult? = null

    fun get(key: TextLayoutInput): TextLayoutResult? {
        val cacheKey = CacheTextLayoutInput(key)
        val resultFromCache =
            if (cache != null) {
                cache[cacheKey]
            } else if (singleSizeCacheInput == cacheKey) {
                singleSizeCacheResult
            } else {
                return null
            }

        if (resultFromCache == null) return null

        if (resultFromCache.multiParagraph.intrinsics.hasStaleResolvedFonts) {
            // one of the resolved fonts has updated, and this MeasuredText is no longer valid for
            // measure or display
            return null
        }

        return resultFromCache
    }

    fun put(key: TextLayoutInput, value: TextLayoutResult) {
        if (cache != null) {
            cache.put(CacheTextLayoutInput(key), value)
        } else {
            singleSizeCacheInput = CacheTextLayoutInput(key)
            singleSizeCacheResult = value
        }
    }
}

/**
 * Provides custom hashCode and equals function that are only interested in layout affecting
 * attributes in TextLayoutInput. Used as a key in [TextLayoutCache].
 */
@Immutable
internal class CacheTextLayoutInput(val textLayoutInput: TextLayoutInput) {

    override fun hashCode(): Int =
        with(textLayoutInput) {
            var result = text.text.hashCode()
            result = 31 * result + text.hashCodeLayoutAffectingAnnotations()
            result = 31 * result + style.hashCodeLayoutAffectingAttributes()
            result = 31 * result + placeholders.hashCode()
            result = 31 * result + maxLines
            result = 31 * result + softWrap.hashCode()
            result = 31 * result + overflow.hashCode()
            result = 31 * result + density.hashCode()
            result = 31 * result + layoutDirection.hashCode()
            result = 31 * result + fontFamilyResolver.hashCode()
            result = 31 * result + defaultLocaleList.hashCode()
            result = 31 * result + constraints.hashCode()
            return result
        }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CacheTextLayoutInput) return false

        with(textLayoutInput) {
            if (text.text != other.textLayoutInput.text.text) return false
            if (!text.hasSameLayoutAffectingAnnotations(other.textLayoutInput.text)) return false
            if (!style.hasSameLayoutAffectingAttributes(other.textLayoutInput.style)) return false
            if (placeholders != other.textLayoutInput.placeholders) return false
            if (maxLines != other.textLayoutInput.maxLines) return false
            if (softWrap != other.textLayoutInput.softWrap) return false
            if (overflow != other.textLayoutInput.overflow) return false
            if (density != other.textLayoutInput.density) return false
            if (layoutDirection != other.textLayoutInput.layoutDirection) return false
            if (fontFamilyResolver !== other.textLayoutInput.fontFamilyResolver) return false
            if (defaultLocaleList != other.textLayoutInput.defaultLocaleList) return false
            if (constraints != other.textLayoutInput.constraints) return false
        }

        return true
    }
}

private val TextOverflow.isEllipsis: Boolean
    get() {
        return this == TextOverflow.Ellipsis ||
            this == TextOverflow.StartEllipsis ||
            this == TextOverflow.MiddleEllipsis
    }
