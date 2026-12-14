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

import androidx.compose.ui.geometry.Offset

/**
 * Class that represents the corresponding Shader implementation on a platform. This maps to
 * Gradients or `ImageShaders`
 */
public expect class Shader

/**
 * Class that applies the transform matrix to the corresponding [Shader]. This is useful for
 * encapsulating platform dependencies to convert between the Compose and platform specific [Matrix]
 * classes in a manner that can be cached and reused for efficiency
 */
internal expect class TransformShader() {

    /**
     * The [Shader] to which transformations will be applied.
     *
     * When set, this [Shader] becomes the base for subsequent transformations using [transform].
     * When get, it returns the [Shader] instance that incorporates any transformations applied via
     * the [transform] method or implicitly due to previous state.
     *
     * Note: The `[Shader]` instance returned by this property may differ from the instance
     * initially assigned. This can occur immediately after setting the `shader` property (due to
     * internal logic for previously applied transforms) or after calling `transform(matrix)`. This
     * is because applying a transform matrix recreates the underlying native shader object.
     * Android's implementation encapsulates this native object within a managed object, whereas
     * non-Android implementations bind more directly (1-to-1). As a result, the reference to the
     * `[Shader]` object can be updated, meaning this property might not return the original
     * instance.
     */
    var shader: Shader?

    /** Sets the transform to [matrix]. */
    fun transform(matrix: Matrix?)
}

/**
 * Creates a linear gradient from `from` to `to`.
 *
 * If `colorStops` is provided, each value is a number from 0.0 to 1.0 that specifies where the
 * color at the corresponding index in [colors] begins in the gradient. If `colorStops` is not
 * provided, then the colors are dispersed evenly
 *
 * The behavior before [from] and after [to] is described by the `tileMode` argument. For details,
 * see the [TileMode] enum. If no [TileMode] is provided the default value of [TileMode.Clamp] is
 * used
 */
public fun LinearGradientShader(
    from: Offset,
    to: Offset,
    colors: List<Color>,
    colorStops: List<Float>? = null,
    tileMode: TileMode = TileMode.Clamp,
): Shader = ActualLinearGradientShader(from, to, colors, colorStops, tileMode)

internal expect fun ActualLinearGradientShader(
    from: Offset,
    to: Offset,
    colors: List<Color>,
    colorStops: List<Float>?,
    tileMode: TileMode,
): Shader

/**
 * Creates a radial gradient centered at `center` that ends at `radius` distance from the center.
 *
 * If `colorStops` is provided, each value is a number from 0.0 to 1.0 that specifies where the
 * color at the corresponding index in [colors] begins in the gradient. If `colorStops` is not
 * provided, then the colors are dispersed evenly
 *
 * The behavior before and after the radius is described by the `tileMode` argument. For details,
 * see the [TileMode] enum.
 *
 * The behavior outside of the bounds of [center] +/- [radius] is described by the `tileMode`
 * argument. For details, see the [TileMode] enum. If no [TileMode] is provided the default value of
 * [TileMode.Clamp] is used
 */
public fun RadialGradientShader(
    center: Offset,
    radius: Float,
    colors: List<Color>,
    colorStops: List<Float>? = null,
    tileMode: TileMode = TileMode.Clamp,
): Shader = ActualRadialGradientShader(center, radius, colors, colorStops, tileMode)

internal expect fun ActualRadialGradientShader(
    center: Offset,
    radius: Float,
    colors: List<Color>,
    colorStops: List<Float>?,
    tileMode: TileMode,
): Shader

/**
 * Creates a circular gradient that sweeps around a provided center point. The sweep begins relative
 * to 3 o'clock and continues clockwise until it reaches the starting position again.
 *
 * If `colorStops` is provided, each value is a number from 0.0 to 1.0 that specifies where the
 * color at the corresponding index in [colors] begins in the gradient. If `colorStops` is not
 * provided, then the colors are dispersed evenly
 *
 * @param center Position for the gradient to sweep around
 * @param colors Colors to be rendered as part of the gradient
 * @param colorStops Placement of the colors along the sweep about the center position
 */
public fun SweepGradientShader(
    center: Offset,
    colors: List<Color>,
    colorStops: List<Float>? = null,
): Shader = ActualSweepGradientShader(center, colors, colorStops)

internal expect fun ActualSweepGradientShader(
    center: Offset,
    colors: List<Color>,
    colorStops: List<Float>?,
): Shader

/**
 * Creates a Shader using the given [ImageBitmap] as an input texture. If the shader is to be drawn
 * in an area larger than the size of the [ImageBitmap], the region is filled in the horizontal and
 * vertical directions based on the [tileModeX] and [tileModeY] parameters.
 */
public fun ImageShader(
    image: ImageBitmap,
    tileModeX: TileMode = TileMode.Clamp,
    tileModeY: TileMode = TileMode.Clamp,
): Shader = ActualImageShader(image, tileModeX, tileModeY)

internal expect fun ActualImageShader(
    image: ImageBitmap,
    tileModeX: TileMode,
    tileModeY: TileMode,
): Shader

/**
 * Creates a composited result between 2 shaders and the specified [BlendMode]. The specified
 * destination and source Shader inputs will be consumed as the source and destination images for
 * the corresponding blending algorithm.
 *
 * @param dst Shader used as the destination content
 * @param src Shader used as the source content
 * @param blendMode [BlendMode] used to composite the source against the destination shader
 * @see BlendMode
 */
public fun CompositeShader(dst: Shader, src: Shader, blendMode: BlendMode): Shader =
    ActualCompositeShader(dst, src, blendMode)

internal expect fun ActualCompositeShader(dst: Shader, src: Shader, blendMode: BlendMode): Shader
