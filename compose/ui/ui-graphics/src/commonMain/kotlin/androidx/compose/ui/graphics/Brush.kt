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

package androidx.compose.ui.graphics

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.isFinite
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush.Companion.verticalGradient
import androidx.compose.ui.util.fastIsFinite
import androidx.compose.ui.util.fastMap
import androidx.compose.ui.util.lerp
import kotlin.math.abs

@Immutable
public sealed class Brush {

    /**
     * Return the intrinsic size of the [Brush]. If the there is no intrinsic size (i.e. filling
     * bounds with an arbitrary color) return [Size.Unspecified]. If there is no intrinsic size in a
     * single dimension, return [Size] with [Float.NaN] in the desired dimension.
     */
    public open val intrinsicSize: Size = Size.Unspecified

    public abstract fun applyTo(size: Size, p: Paint, alpha: Float)

    public companion object {

        /**
         * Creates a linear gradient with the provided colors along the given start and end
         * coordinates. The colors are dispersed at the provided offset defined in the colorstop
         * pair.
         *
         * ```
         *  Brush.linearGradient(
         *      0.0f to Color.Red,
         *      0.3f to Color.Green,
         *      1.0f to Color.Blue,
         *      start = Offset(0.0f, 50.0f),
         *      end = Offset(0.0f, 100.0f)
         * )
         * ```
         *
         * @sample androidx.compose.ui.graphics.samples.LinearGradientColorStopSample
         * @sample androidx.compose.ui.graphics.samples.GradientBrushSample
         * @param colorStops Colors and their offset in the gradient area
         * @param start Starting position of the linear gradient. This can be set to [Offset.Zero]
         *   to position at the far left and top of the drawing area
         * @param end Ending position of the linear gradient. This can be set to [Offset.Infinite]
         *   to position at the far right and bottom of the drawing area
         * @param tileMode Determines the behavior for how the shader is to fill a region outside
         *   its bounds. Defaults to [TileMode.Clamp] to repeat the edge pixels
         */
        @Stable
        public fun linearGradient(
            vararg colorStops: Pair<Float, Color>,
            start: Offset = Offset.Zero,
            end: Offset = Offset.Infinite,
            tileMode: TileMode = TileMode.Clamp,
        ): Brush =
            LinearGradient(
                colors = List<Color>(colorStops.size) { i -> colorStops[i].second },
                stops = List<Float>(colorStops.size) { i -> colorStops[i].first },
                start = start,
                end = end,
                tileMode = tileMode,
            )

        /**
         * Creates a linear gradient with the provided colors along the given start and end
         * coordinates. The colors are
         *
         * ```
         *  Brush.linearGradient(
         *      listOf(Color.Red, Color.Green, Color.Blue),
         *      start = Offset(0.0f, 50.0f),
         *      end = Offset(0.0f, 100.0f)
         * )
         * ```
         *
         * @sample androidx.compose.ui.graphics.samples.LinearGradientSample
         * @sample androidx.compose.ui.graphics.samples.GradientBrushSample
         * @param colors Colors to be rendered as part of the gradient
         * @param start Starting position of the linear gradient. This can be set to [Offset.Zero]
         *   to position at the far left and top of the drawing area
         * @param end Ending position of the linear gradient. This can be set to [Offset.Infinite]
         *   to position at the far right and bottom of the drawing area
         * @param tileMode Determines the behavior for how the shader is to fill a region outside
         *   its bounds. Defaults to [TileMode.Clamp] to repeat the edge pixels
         */
        @Stable
        public fun linearGradient(
            colors: List<Color>,
            start: Offset = Offset.Zero,
            end: Offset = Offset.Infinite,
            tileMode: TileMode = TileMode.Clamp,
        ): Brush =
            LinearGradient(
                colors = colors,
                stops = null,
                start = start,
                end = end,
                tileMode = tileMode,
            )

        /**
         * Creates a horizontal gradient with the given colors evenly dispersed within the gradient
         *
         * Ex:
         * ```
         *  Brush.horizontalGradient(
         *      listOf(Color.Red, Color.Green, Color.Blue),
         *      startX = 10.0f,
         *      endX = 20.0f
         * )
         * ```
         *
         * @sample androidx.compose.ui.graphics.samples.HorizontalGradientSample
         * @sample androidx.compose.ui.graphics.samples.GradientBrushSample
         * @param colors colors Colors to be rendered as part of the gradient
         * @param startX Starting x position of the horizontal gradient. Defaults to 0 which
         *   represents the left of the drawing area
         * @param endX Ending x position of the horizontal gradient. Defaults to
         *   [Float.POSITIVE_INFINITY] which indicates the right of the specified drawing area
         * @param tileMode Determines the behavior for how the shader is to fill a region outside
         *   its bounds. Defaults to [TileMode.Clamp] to repeat the edge pixels
         */
        @Stable
        public fun horizontalGradient(
            colors: List<Color>,
            startX: Float = 0.0f,
            endX: Float = Float.POSITIVE_INFINITY,
            tileMode: TileMode = TileMode.Clamp,
        ): Brush = linearGradient(colors, Offset(startX, 0.0f), Offset(endX, 0.0f), tileMode)

        /**
         * Creates a horizontal gradient with the given colors dispersed at the provided offset
         * defined in the colorstop pair.
         *
         * Ex:
         * ```
         *  Brush.horizontalGradient(
         *      0.0f to Color.Red,
         *      0.3f to Color.Green,
         *      1.0f to Color.Blue,
         *      startX = 0.0f,
         *      endX = 100.0f
         * )
         * ```
         *
         * @sample androidx.compose.ui.graphics.samples.HorizontalGradientColorStopSample
         * @sample androidx.compose.ui.graphics.samples.GradientBrushSample
         * @param colorStops Colors and offsets to determine how the colors are dispersed throughout
         *   the vertical gradient
         * @param startX Starting x position of the horizontal gradient. Defaults to 0 which
         *   represents the left of the drawing area
         * @param endX Ending x position of the horizontal gradient. Defaults to
         *   [Float.POSITIVE_INFINITY] which indicates the right of the specified drawing area
         * @param tileMode Determines the behavior for how the shader is to fill a region outside
         *   its bounds. Defaults to [TileMode.Clamp] to repeat the edge pixels
         */
        @Stable
        public fun horizontalGradient(
            vararg colorStops: Pair<Float, Color>,
            startX: Float = 0.0f,
            endX: Float = Float.POSITIVE_INFINITY,
            tileMode: TileMode = TileMode.Clamp,
        ): Brush =
            linearGradient(
                *colorStops,
                start = Offset(startX, 0.0f),
                end = Offset(endX, 0.0f),
                tileMode = tileMode,
            )

        /**
         * Creates a vertical gradient with the given colors evenly dispersed within the gradient
         * Ex:
         * ```
         *  Brush.verticalGradient(
         *      listOf(Color.Red, Color.Green, Color.Blue),
         *      startY = 0.0f,
         *      endY = 100.0f
         * )
         * ```
         *
         * @sample androidx.compose.ui.graphics.samples.VerticalGradientSample
         * @sample androidx.compose.ui.graphics.samples.GradientBrushSample
         * @param colors colors Colors to be rendered as part of the gradient
         * @param startY Starting y position of the vertical gradient. Defaults to 0 which
         *   represents the top of the drawing area
         * @param endY Ending y position of the vertical gradient. Defaults to
         *   [Float.POSITIVE_INFINITY] which indicates the bottom of the specified drawing area
         * @param tileMode Determines the behavior for how the shader is to fill a region outside
         *   its bounds. Defaults to [TileMode.Clamp] to repeat the edge pixels
         */
        @Stable
        public fun verticalGradient(
            colors: List<Color>,
            startY: Float = 0.0f,
            endY: Float = Float.POSITIVE_INFINITY,
            tileMode: TileMode = TileMode.Clamp,
        ): Brush = linearGradient(colors, Offset(0.0f, startY), Offset(0.0f, endY), tileMode)

        /**
         * Creates a vertical gradient with the given colors at the provided offset defined in the
         * [Pair<Float, Color>]
         *
         * Ex:
         * ```
         *  Brush.verticalGradient(
         *      0.1f to Color.Red,
         *      0.3f to Color.Green,
         *      0.5f to Color.Blue,
         *      startY = 0.0f,
         *      endY = 100.0f
         * )
         * ```
         *
         * @sample androidx.compose.ui.graphics.samples.VerticalGradientColorStopSample
         * @sample androidx.compose.ui.graphics.samples.GradientBrushSample
         * @param colorStops Colors and offsets to determine how the colors are dispersed throughout
         *   the vertical gradient
         * @param startY Starting y position of the vertical gradient. Defaults to 0 which
         *   represents the top of the drawing area
         * @param endY Ending y position of the vertical gradient. Defaults to
         *   [Float.POSITIVE_INFINITY] which indicates the bottom of the specified drawing area
         * @param tileMode Determines the behavior for how the shader is to fill a region outside
         *   its bounds. Defaults to [TileMode.Clamp] to repeat the edge pixels
         */
        @Stable
        public fun verticalGradient(
            vararg colorStops: Pair<Float, Color>,
            startY: Float = 0f,
            endY: Float = Float.POSITIVE_INFINITY,
            tileMode: TileMode = TileMode.Clamp,
        ): Brush =
            linearGradient(
                *colorStops,
                start = Offset(0.0f, startY),
                end = Offset(0.0f, endY),
                tileMode = tileMode,
            )

        /**
         * Creates a radial gradient with the given colors at the provided offset defined in the
         * colorstop pair.
         *
         * ```
         * Brush.radialGradient(
         *      0.0f to Color.Red,
         *      0.3f to Color.Green,
         *      1.0f to Color.Blue,
         *      center = Offset(side1 / 2.0f, side2 / 2.0f),
         *      radius = side1 / 2.0f,
         *      tileMode = TileMode.Repeated
         * )
         * ```
         *
         * @sample androidx.compose.ui.graphics.samples.RadialBrushColorStopSample
         * @sample androidx.compose.ui.graphics.samples.GradientBrushSample
         * @param colorStops Colors and offsets to determine how the colors are dispersed throughout
         *   the radial gradient
         * @param center Center position of the radial gradient circle. If this is set to
         *   [Offset.Unspecified] then the center of the drawing area is used as the center for the
         *   radial gradient. [Float.POSITIVE_INFINITY] can be used for either [Offset.x] or
         *   [Offset.y] to indicate the far right or far bottom of the drawing area respectively.
         * @param radius Radius for the radial gradient. Defaults to positive infinity to indicate
         *   the largest radius that can fit within the bounds of the drawing area
         * @param tileMode Determines the behavior for how the shader is to fill a region outside
         *   its bounds. Defaults to [TileMode.Clamp] to repeat the edge pixels
         */
        @Stable
        public fun radialGradient(
            vararg colorStops: Pair<Float, Color>,
            center: Offset = Offset.Unspecified,
            radius: Float = Float.POSITIVE_INFINITY,
            tileMode: TileMode = TileMode.Clamp,
        ): Brush =
            RadialGradient(
                colors = List<Color>(colorStops.size) { i -> colorStops[i].second },
                stops = List<Float>(colorStops.size) { i -> colorStops[i].first },
                center = center,
                radius = radius,
                tileMode = tileMode,
            )

        /**
         * Creates a radial gradient with the given colors evenly dispersed within the gradient
         *
         * ```
         * Brush.radialGradient(
         *      listOf(Color.Red, Color.Green, Color.Blue),
         *      center = Offset(side1 / 2.0f, side2 / 2.0f),
         *      radius = side1 / 2.0f,
         *      tileMode = TileMode.Repeated
         * )
         * ```
         *
         * @sample androidx.compose.ui.graphics.samples.RadialBrushSample
         * @sample androidx.compose.ui.graphics.samples.GradientBrushSample
         * @param colors Colors to be rendered as part of the gradient
         * @param center Center position of the radial gradient circle. If this is set to
         *   [Offset.Unspecified] then the center of the drawing area is used as the center for the
         *   radial gradient. [Float.POSITIVE_INFINITY] can be used for either [Offset.x] or
         *   [Offset.y] to indicate the far right or far bottom of the drawing area respectively.
         * @param radius Radius for the radial gradient. Defaults to positive infinity to indicate
         *   the largest radius that can fit within the bounds of the drawing area
         * @param tileMode Determines the behavior for how the shader is to fill a region outside
         *   its bounds. Defaults to [TileMode.Clamp] to repeat the edge pixels
         */
        @Stable
        public fun radialGradient(
            colors: List<Color>,
            center: Offset = Offset.Unspecified,
            radius: Float = Float.POSITIVE_INFINITY,
            tileMode: TileMode = TileMode.Clamp,
        ): Brush =
            RadialGradient(
                colors = colors,
                stops = null,
                center = center,
                radius = radius,
                tileMode = tileMode,
            )

        /**
         * Creates a sweep gradient with the given colors dispersed around the center with offsets
         * defined in each colorstop pair. The sweep begins relative to 3 o'clock and continues
         * clockwise until it reaches the starting position again.
         *
         * Ex:
         * ```
         *  Brush.sweepGradient(
         *      0.0f to Color.Red,
         *      0.3f to Color.Green,
         *      1.0f to Color.Blue,
         *      center = Offset(0.0f, 100.0f)
         * )
         * ```
         *
         * @sample androidx.compose.ui.graphics.samples.SweepGradientColorStopSample
         * @sample androidx.compose.ui.graphics.samples.GradientBrushSample
         * @param colorStops Colors and offsets to determine how the colors are dispersed throughout
         *   the sweep gradient
         * @param center Center position of the sweep gradient circle. If this is set to
         *   [Offset.Unspecified] then the center of the drawing area is used as the center for the
         *   sweep gradient
         */
        @Stable
        public fun sweepGradient(
            vararg colorStops: Pair<Float, Color>,
            center: Offset = Offset.Unspecified,
        ): Brush =
            SweepGradient(
                colors = List<Color>(colorStops.size) { i -> colorStops[i].second },
                stops = List<Float>(colorStops.size) { i -> colorStops[i].first },
                center = center,
            )

        /**
         * Creates a sweep gradient with the given colors dispersed evenly around the center. The
         * sweep begins relative to 3 o'clock and continues clockwise until it reaches the starting
         * position again.
         *
         * Ex:
         * ```
         *  Brush.sweepGradient(
         *      listOf(Color.Red, Color.Green, Color.Blue),
         *      center = Offset(10.0f, 20.0f)
         * )
         * ```
         *
         * @sample androidx.compose.ui.graphics.samples.SweepGradientSample
         * @sample androidx.compose.ui.graphics.samples.GradientBrushSample
         * @param colors List of colors to fill the sweep gradient
         * @param center Center position of the sweep gradient circle. If this is set to
         *   [Offset.Unspecified] then the center of the drawing area is used as the center for the
         *   sweep gradient
         */
        @Stable
        public fun sweepGradient(colors: List<Color>, center: Offset = Offset.Unspecified): Brush =
            SweepGradient(colors = colors, stops = null, center = center)

        /**
         * Creates a composited result between 2 [Brush] instances and the specified [BlendMode].
         * The specified destination and source [Brush] inputs will be consumed as the source and
         * destination images for the corresponding blending algorithm.
         *
         * @sample androidx.compose.ui.graphics.samples.CompositeShaderSample
         * @param dstBrush ShaderBrush used as the destination content
         * @param srcBrush ShaderBrush used as the source content
         * @param blendMode [BlendMode] used to composite the source against the destination shader
         * @see BlendMode
         */
        @Stable
        public fun composite(dstBrush: Brush, srcBrush: Brush, blendMode: BlendMode): Brush =
            CompositeShaderBrush(dstBrush.toShaderBrush(), srcBrush.toShaderBrush(), blendMode)
    }
}

internal fun Brush.toShaderBrush(): ShaderBrush =
    when (this) {
        is ShaderBrush -> this
        is SolidColor -> verticalGradient(listOf(value, value)) as ShaderBrush
    }

@Immutable
public class SolidColor(public val value: Color) : Brush(), Interpolatable {
    override fun applyTo(size: Size, p: Paint, alpha: Float) {
        p.alpha = DefaultAlpha
        p.color =
            if (alpha != DefaultAlpha) {
                value.copy(alpha = value.alpha * alpha)
            } else {
                value
            }
        if (p.shader != null) p.shader = null
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SolidColor) return false
        if (value != other.value) return false

        return true
    }

    override fun hashCode(): Int {
        return value.hashCode()
    }

    override fun toString(): String {
        return "SolidColor(value=$value)"
    }

    override fun lerp(other: Any?, t: Float): Any? {
        var other = other
        if (other == null) {
            other = SolidColor(Color.Transparent)
        }
        if (other is SolidColor) {
            return SolidColor(lerp(value, other.value, t))
        }
        return null
    }
}

/** Brush implementation used to apply a linear gradient on a given [Paint] */
@Immutable
public class LinearGradient
internal constructor(
    @Suppress("PrimitiveInCollection") internal val colors: List<Color>,
    @Suppress("PrimitiveInCollection") internal val stops: List<Float>? = null,
    internal val start: Offset,
    internal val end: Offset,
    internal val tileMode: TileMode = TileMode.Clamp,
) : ShaderBrush(), Interpolatable {

    override val intrinsicSize: Size
        get() =
            Size(
                if (start.x.isFinite() && end.x.isFinite()) abs(start.x - end.x) else Float.NaN,
                if (start.y.isFinite() && end.y.isFinite()) abs(start.y - end.y) else Float.NaN,
            )

    override fun createShader(size: Size): Shader {
        val startX = if (start.x == Float.POSITIVE_INFINITY) size.width else start.x
        val startY = if (start.y == Float.POSITIVE_INFINITY) size.height else start.y
        val endX = if (end.x == Float.POSITIVE_INFINITY) size.width else end.x
        val endY = if (end.y == Float.POSITIVE_INFINITY) size.height else end.y
        return LinearGradientShader(
            colors = colors,
            colorStops = stops,
            from = Offset(startX, startY),
            to = Offset(endX, endY),
            tileMode = tileMode,
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LinearGradient) return false

        if (colors != other.colors) return false
        if (stops != other.stops) return false
        if (start != other.start) return false
        if (end != other.end) return false
        if (tileMode != other.tileMode) return false

        return true
    }

    override fun hashCode(): Int {
        var result = colors.hashCode()
        result = 31 * result + (stops?.hashCode() ?: 0)
        result = 31 * result + start.hashCode()
        result = 31 * result + end.hashCode()
        result = 31 * result + tileMode.hashCode()
        return result
    }

    override fun toString(): String {
        val startValue = if (start.isFinite) "start=$start, " else ""
        val endValue = if (end.isFinite) "end=$end, " else ""
        return "LinearGradient(colors=$colors, " +
            "stops=$stops, " +
            startValue +
            endValue +
            "tileMode=$tileMode)"
    }

    override fun lerp(other: Any?, t: Float): Any? {
        var other: Any? = other
        if (other == null) {
            other = SolidColor(Color.Transparent)
        }
        if (other is SolidColor) {
            // if it's a solid color, it means the entire shape is filled in solid. We want to
            // create a LinearGradient that creates a similar visual effect, so that we can lerp
            // between it and the target gradient without causing visual jumps
            other =
                LinearGradient(
                    colors = colors.fastMap { other.value },
                    stops = stops, // use the same color stops
                    start = start,
                    end = end,
                    tileMode = tileMode,
                )
        }
        if (other is LinearGradient) {
            return LinearGradient(
                colors = lerpColorList(colors, other.colors, t),
                stops = lerpNullableFloatList(stops, other.stops, t),
                start = lerpSafe(start, other.start, t),
                end = lerpSafe(end, other.end, t),
                tileMode = if (t < 0.5f) tileMode else other.tileMode,
            )
        }
        return null
    }
}

/** Brush implementation used to apply a radial gradient on a given [Paint] */
@Immutable
public class RadialGradient
internal constructor(
    @Suppress("PrimitiveInCollection") internal val colors: List<Color>,
    @Suppress("PrimitiveInCollection") internal val stops: List<Float>? = null,
    internal val center: Offset,
    internal val radius: Float,
    internal val tileMode: TileMode = TileMode.Clamp,
) : ShaderBrush(), Interpolatable {

    override val intrinsicSize: Size
        get() =
            if (radius.fastIsFinite()) {
                Size(radius * 2, radius * 2)
            } else {
                Size.Unspecified
            }

    override fun createShader(size: Size): Shader {
        val centerX: Float
        val centerY: Float
        if (center.isUnspecified) {
            val drawCenter = size.center
            centerX = drawCenter.x
            centerY = drawCenter.y
        } else {
            centerX = if (center.x == Float.POSITIVE_INFINITY) size.width else center.x
            centerY = if (center.y == Float.POSITIVE_INFINITY) size.height else center.y
        }

        return RadialGradientShader(
            colors = colors,
            colorStops = stops,
            center = Offset(centerX, centerY),
            radius = if (radius == Float.POSITIVE_INFINITY) size.minDimension / 2 else radius,
            tileMode = tileMode,
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RadialGradient) return false

        if (colors != other.colors) return false
        if (stops != other.stops) return false
        if (center != other.center) return false
        if (radius != other.radius) return false
        if (tileMode != other.tileMode) return false

        return true
    }

    override fun hashCode(): Int {
        var result = colors.hashCode()
        result = 31 * result + (stops?.hashCode() ?: 0)
        result = 31 * result + center.hashCode()
        result = 31 * result + radius.hashCode()
        result = 31 * result + tileMode.hashCode()
        return result
    }

    override fun toString(): String {
        val centerValue = if (center.isSpecified) "center=$center, " else ""
        val radiusValue = if (radius.fastIsFinite()) "radius=$radius, " else ""
        return "RadialGradient(" +
            "colors=$colors, " +
            "stops=$stops, " +
            centerValue +
            radiusValue +
            "tileMode=$tileMode)"
    }

    override fun lerp(other: Any?, t: Float): Any? {
        var other: Any? = other
        if (other == null) {
            other = SolidColor(Color.Transparent)
        }
        if (other is SolidColor) {
            // if it's a solid color, it means the entire shape is filled in solid. We want to
            // create a RadialGradient that creates a similar visual effect, so that we can lerp
            // between it and the target gradient without causing visual jumps
            other =
                RadialGradient(
                    colors = colors.fastMap { other.value },
                    stops = stops, // use the same color stops
                    center = center,
                    radius = radius,
                    tileMode = tileMode,
                )
        }
        if (other is RadialGradient) {
            return RadialGradient(
                colors = lerpColorList(colors, other.colors, t),
                stops = lerpNullableFloatList(stops, other.stops, t),
                center = lerp(center, other.center, t),
                radius = lerp(radius, other.radius, t),
                tileMode = if (t < 0.5f) tileMode else other.tileMode,
            )
        }
        return null
    }
}

@Suppress("PrimitiveInCollection")
internal fun lerpColorList(left: List<Color>, right: List<Color>, t: Float): List<Color> {
    return List(maxOf(left.size, right.size)) {
        val l = minOf(it, left.size - 1)
        val r = minOf(it, right.size - 1)
        lerp(left[l], right[r], t)
    }
}

@Suppress("PrimitiveInCollection")
internal fun lerpNullableFloatList(
    left: List<Float>?,
    right: List<Float>?,
    t: Float,
): List<Float>? {
    if (right == null || left == null) return null
    return lerpFloatList(left, right, t)
}

@Suppress("PrimitiveInCollection")
internal fun lerpFloatList(left: List<Float>, right: List<Float>, t: Float): List<Float> {
    return List(maxOf(left.size, right.size)) {
        val l = minOf(it, left.size - 1)
        val r = minOf(it, right.size - 1)
        lerp(left[l], right[r], t)
    }
}

internal fun lerpSafe(left: Offset, right: Offset, t: Float): Offset {
    return if (left.isFinite && right.isFinite) lerp(left, right, t)
    else if (t < 0.5f) left else right
}

/**
 * Creates a composited result between 2 ShaderBrushes and the specified BlendMode. The specified
 * destination and source Shader inputs will be consumed as the source and destination images for
 * the corresponding blending algorithm.
 *
 * @param dstBrush ShaderBrush used as the destination content
 * @param srcBrush ShaderBrush used as the source content
 * @param blendMode BlendMode used to composite the source against the destination shader
 * @see BlendMode
 */
@Immutable
internal class CompositeShaderBrush(
    val dstBrush: ShaderBrush,
    val srcBrush: ShaderBrush,
    val blendMode: BlendMode,
) : ShaderBrush() {

    override fun createShader(size: Size): Shader =
        CompositeShader(dstBrush.createShader(size), srcBrush.createShader(size), blendMode)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CompositeShaderBrush) return false

        if (dstBrush != other.dstBrush) return false
        if (srcBrush != other.srcBrush) return false
        if (blendMode != other.blendMode) return false

        return true
    }

    override fun hashCode(): Int {
        var result = dstBrush.hashCode()
        result = 31 * result + srcBrush.hashCode()
        result = 31 * result + blendMode.hashCode()
        return result
    }

    override fun toString(): String {
        return "CompositeShaderBrush(dstBrush=$dstBrush, srcBrush=$srcBrush, blendMode=$blendMode)"
    }
}

/** Brush implementation used to apply a sweep gradient on a given [Paint] */
@Immutable
public class SweepGradient
internal constructor(
    internal val center: Offset,
    @Suppress("PrimitiveInCollection") internal val colors: List<Color>,
    @Suppress("PrimitiveInCollection") internal val stops: List<Float>? = null,
) : ShaderBrush(), Interpolatable {

    override fun createShader(size: Size): Shader =
        SweepGradientShader(
            if (center.isUnspecified) {
                size.center
            } else {
                Offset(
                    if (center.x == Float.POSITIVE_INFINITY) size.width else center.x,
                    if (center.y == Float.POSITIVE_INFINITY) size.height else center.y,
                )
            },
            colors,
            stops,
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SweepGradient) return false

        if (center != other.center) return false
        if (colors != other.colors) return false
        if (stops != other.stops) return false

        return true
    }

    override fun hashCode(): Int {
        var result = center.hashCode()
        result = 31 * result + colors.hashCode()
        result = 31 * result + (stops?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String {
        val centerValue = if (center.isSpecified) "center=$center, " else ""
        return "SweepGradient(" + centerValue + "colors=$colors, stops=$stops)"
    }

    override fun lerp(other: Any?, t: Float): Any? {
        var other: Any? = other
        if (other == null) {
            other = SolidColor(Color.Transparent)
        }
        if (other is SolidColor) {
            other =
                SweepGradient(
                    center = center,
                    colors = colors.fastMap { other.value },
                    stops = stops,
                )
        }
        if (other is SweepGradient) {
            return SweepGradient(
                center = lerp(center, other.center, t),
                colors = lerpColorList(colors, other.colors, t),
                stops = lerpNullableFloatList(stops, other.stops, t),
            )
        }
        return null
    }
}

/**
 * Convenience method to create a [ShaderBrush] that always returns the same shader instance
 * regardless of size
 */
public fun ShaderBrush(shader: Shader): ShaderBrush =
    object : ShaderBrush() {

        /** Create a shader based on the given size that represents the current drawing area */
        override fun createShader(size: Size): Shader = shader
    }

/**
 * Brush implementation that wraps and applies a the provided shader to a [Paint] The shader can be
 * lazily created based on a given size, or provided directly as a parameter
 */
@Immutable
public abstract class ShaderBrush() : Brush() {

    private var internalTransformShader: TransformShader? = null
    private var createdSize = Size.Unspecified

    /** A transformation matrix for the shader. */
    public var transform: Matrix? = null
        set(value) {
            field = value
            internalTransformShader?.transform(value)
        }

    public abstract fun createShader(size: Size): Shader

    private fun obtainTransformShader(): TransformShader =
        internalTransformShader ?: TransformShader().also { internalTransformShader = it }

    final override fun applyTo(size: Size, p: Paint, alpha: Float) {
        var transformShader = internalTransformShader
        if (transformShader == null || createdSize != size) {
            if (size.isEmpty()) {
                transformShader = null
                internalTransformShader = null
                createdSize = Size.Unspecified
            } else {
                transformShader =
                    obtainTransformShader().apply {
                        if (transform != null) {
                            transform(transform)
                        }
                        shader = createShader(size)
                    }
                internalTransformShader = transformShader
                createdSize = size
            }
        }
        if (p.color != Color.Black) p.color = Color.Black
        // Note that [transformShader.shader] might not be equal to returned object from
        // [createShader] function.
        if (p.shader != transformShader?.shader) p.shader = transformShader?.shader
        if (p.alpha != alpha) p.alpha = alpha
    }
}
