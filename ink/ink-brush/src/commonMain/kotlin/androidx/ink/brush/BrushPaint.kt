/*
 * Copyright (C) 2024 The Android Open Source Project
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

package androidx.ink.brush

import androidx.annotation.ColorInt
import androidx.annotation.ColorLong
import androidx.annotation.FloatRange
import androidx.annotation.IntRange
import androidx.annotation.RestrictTo
import androidx.collection.MutableIntObjectMap
import androidx.ink.brush.ImmutableCollections.unmodifiableList
import androidx.ink.brush.color.Color as ComposeColor
import androidx.ink.brush.color.toArgb
import androidx.ink.geometry.AngleDegreesFloat
import androidx.ink.geometry.MeshFormat
import androidx.ink.nativeloader.InkInternalOnlyApi
import androidx.ink.nativeloader.NativePointer
import kotlin.jvm.JvmField
import kotlin.jvm.JvmOverloads
import kotlin.jvm.JvmStatic

/**
 * Parameters that control stroke mesh rendering.
 *
 * The core of each paint consists of one or more texture layers. The output of each layer is
 * blended together in sequence, then the combined texture is blended with the output from the brush
 * color.
 * - Starting with the first [TextureLayer], the combined texture for layers 0 to i (source) is
 *   blended with layer i+1 (destination) using the blend mode for layer i.
 * - The final combined texture (source) is blended with the (possibly adjusted per-vertex) brush
 *   color (destination) according to the blend mode of the last texture layer.
 */
@OptIn(
    InkInternalOnlyApi::class,
    ExperimentalInkCustomBrushApi::class,
    ExperimentalInkAnimationApi::class,
)
public class BrushPaint
private constructor(
    nativeAlloc: () -> Long,
    // The [textureLayers] val below is a defensive copy of this parameter if provided.
    textureLayers: List<TextureLayer>? = null,
    // The [colorFunctions] val below is a defensive copy of this parameter if provided.
    colorFunctions: List<ColorFunction>? = null,
) {

    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // NonPublicApi
    @InkInternalOnlyApi
    public val nativePointer: Long by NativePointer(nativeAlloc, BrushPaintNative::free)

    /** An immutable list of the textures to apply to the stroke. */
    public val textureLayers: List<TextureLayer> =
        unmodifiableList(
            // If we just constructed this in Kotlin, use the list of TextureLayers provided.
            textureLayers
                // Otherwise, we need to copy the native TextureLayers into Kotlin objects.
                ?: (0 until BrushPaintNative.getTextureLayerCount(nativePointer)).map { index ->
                    TextureLayer.wrapNative(
                        BrushPaintNative.getTextureLayerMappingInt(nativePointer, index)
                    ) {
                        BrushPaintNative.newCopyOfTextureLayer(nativePointer, index)
                    }
                }
        )

    /**
     * An immutable list of the transformations to apply to the base brush color (in order) before
     * drawing this coat of paint. When this list is empty, the base brush color will be used
     * unchanged.
     */
    public val colorFunctions: List<ColorFunction> =
        unmodifiableList(
            // If we just constructed this in Kotlin, use the list of ColorFunctions provided.
            colorFunctions
                // Otherwise, we need to copy the native ColorFunctions into Kotlin objects.
                ?: (0 until BrushPaintNative.getColorFunctionCount(nativePointer)).map { index ->
                    ColorFunction.wrapNative(
                        BrushPaintNative.getColorFunctionParametersTypeInt(nativePointer, index)
                    ) {
                        BrushPaintNative.newCopyOfColorFunction(nativePointer, index)
                    }
                }
        )

    /** The self-overlap behavior to apply to this coat of the stroke. */
    public val selfOverlap: SelfOverlap =
        SelfOverlap.fromInt(BrushPaintNative.getSelfOverlapInt(nativePointer))

    /**
     * Returns the duration of a complete paint animation loop for this brush paint (such that the
     * paint goes through one complete loop and returns to its starting point), or zero if this
     * brush paint is not animated. If nonzero, this duration will be no greater than 2^24
     * milliseconds (about 4.66 hours).
     */
    @ExperimentalInkAnimationApi
    @get:IntRange(from = 0, to = 1 shl 24)
    // Uses lazy to avoid the opt-in annotation not applying to Java callers (can't be applied to
    // getters, and just applies to the backing field if there is one).
    public val paintAnimationLoopDurationMillis: Long by lazy {
        BrushPaintNative.getPaintAnimationLoopDurationMillis(nativePointer)
    }

    /**
     * Creates a [BrushPaint] with the given [textureLayers].
     *
     * @param textureLayers The textures to apply to the stroke.
     * @param colorFunctions The color functions to apply to the brush color.
     * @param selfOverlap The self-overlap behavior to apply to this coat of the stroke.
     */
    @JvmOverloads
    public constructor(
        textureLayers: List<TextureLayer> = emptyList(),
        colorFunctions: List<ColorFunction> = emptyList(),
        selfOverlap: SelfOverlap = SelfOverlap.ANY,
    ) : this(
        {
            BrushPaintNative.create(
                textureLayers.map { it.nativePointer }.toLongArray(),
                colorFunctions.map { it.nativePointer }.toLongArray(),
                selfOverlap.value,
            )
        },
        textureLayers,
        colorFunctions,
    )

    /** Uses this paint's color functions (if any) to transform the given brush color. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // NonPublicApi
    @InkInternalOnlyApi
    @Suppress("ValueClassUsageWithoutJvmName") // Internal-only API
    public fun applyColorFunctions(color: ComposeColor): ComposeColor {
        var transformedColor = color
        // Iterate by index to avoid allocating an Iterator on every coat draw (on JVM/Android,
        // Collections.unmodifiableList allocates an iterator wrapper even when empty).
        for (i in colorFunctions.indices) {
            transformedColor = colorFunctions[i].transformComposeColor(transformedColor)
        }
        return transformedColor
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BrushPaint) return false
        return textureLayers == other.textureLayers &&
            colorFunctions == other.colorFunctions &&
            selfOverlap == other.selfOverlap
    }

    override fun toString(): String =
        "BrushPaint(textureLayers=$textureLayers, colorFunctions=$colorFunctions, selfOverlap=$selfOverlap)"

    override fun hashCode(): Int {
        var result = textureLayers.hashCode()
        result = 31 * result + colorFunctions.hashCode()
        result = 31 * result + selfOverlap.hashCode()
        return result
    }

    /**
     * Returns the minimum required [Version] for this [BrushPaint].
     *
     * By default, decoding a [BrushFamily] containing a [BrushPaint] with a minimum required
     * version higher than [Version.MAX_SUPPORTED] will fail.
     */
    @ExperimentalInkCustomBrushApi
    public fun calculateMinimumRequiredVersion(): Version =
        Version.fromInt(BrushPaintNative.calculateMinimumRequiredVersion(nativePointer))

    /** Whether the given [MeshFormat] has sufficient attributes to render this [BrushPaint]. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // NonPublicApi
    @InkInternalOnlyApi
    public fun isCompatibleWithMeshFormat(meshFormat: MeshFormat): Boolean =
        BrushPaintNative.isCompatibleWithMeshFormat(nativePointer, meshFormat.nativePointer)

    /** Specifies what should happen when a brush paint animation repeats. */
    @ExperimentalInkAnimationApi
    public class AnimationRepeatMode
    private constructor(internal val value: Int, private val name: String) {
        init {
            check(value !in VALUE_TO_INSTANCE) { "Duplicate AnimationRepeatMode value: $value." }
            VALUE_TO_INSTANCE[value] = this
        }

        override fun toString(): String = "AnimationRepeatMode.$name"

        /**
         * Returns the minimum required [Version] for this [AnimationRepeatMode].
         *
         * By default, decoding a [BrushFamily] containing an [AnimationRepeatMode] with a minimum
         * required version higher than [Version.MAX_SUPPORTED] will fail.
         */
        @ExperimentalInkAnimationApi
        public fun calculateMinimumRequiredVersion(): Version =
            Version.fromInt(BrushPaintNative.getAnimationRepeatModeMinimumRequiredVersion(value))

        public companion object {
            private val VALUE_TO_INSTANCE = MutableIntObjectMap<AnimationRepeatMode>()

            internal fun fromInt(value: Int): AnimationRepeatMode =
                checkNotNull(VALUE_TO_INSTANCE.get(value)) {
                    "Invalid AnimationRepeatMode value: $value"
                }

            /** Return to the start of the animation for the next repetition. */
            @JvmField public val RESTART: AnimationRepeatMode = AnimationRepeatMode(0, "RESTART")
            /** Reverse animation direction for the next repetition. */
            @JvmField public val REVERSE: AnimationRepeatMode = AnimationRepeatMode(1, "REVERSE")
        }
    }

    /** Abstract base class for a texture layer. */
    public abstract class TextureLayer internal constructor(nativeAlloc: () -> Long) {
        internal val nativePointer: Long by NativePointer(nativeAlloc, TextureLayerNative::free)

        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // NonPublicApi
        @InkInternalOnlyApi
        public fun mappingInt(): Int = TextureLayerNative.getMappingInt(nativePointer)

        /**
         * Returns the minimum required [Version] for this [TextureLayer].
         *
         * By default, decoding a [BrushFamily] containing a [TextureLayer] with a minimum required
         * version higher than [Version.MAX_SUPPORTED] will fail.
         */
        @ExperimentalInkCustomBrushApi
        public fun calculateMinimumRequiredVersion(): Version =
            Version.fromInt(TextureLayerNative.calculateMinimumRequiredVersion(nativePointer))

        /**
         * The rule by which the texture layers up to and including this one are combined with the
         * subsequent layer.
         *
         * I.e. `textureLayers[index].blendMode` will be used to combine "src", which is the result
         * of blending layers `[0..index]`, with "dst", which is the layer at `index + 1`. If
         * `index` refers to the last texture layer, then the layer at `index + 1` is the brush
         * color layer.
         */
        public val blendMode: BlendMode =
            BrushPaint.TextureLayer.BlendMode.fromInt(
                TextureLayerNative.getBlendModeInt(nativePointer)
            )

        public companion object {

            @field:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // NonPublicApi
            @InkInternalOnlyApi
            @JvmField
            public val MAPPING_TILING: Int = 0

            @field:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // NonPublicApi
            @InkInternalOnlyApi
            @JvmField
            public val MAPPING_STAMPING: Int = 1

            /**
             * Constructs a [TextureLayer], taking a callback that heap-allocates a C++
             * `BrushPaint::TextureLayer` with the given mapping mode integer.
             */
            @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // NonPublicApi
            @InkInternalOnlyApi
            @Suppress("MissingJvmstatic") // Internal-only API
            public fun wrapNative(mappingInt: Int, nativeAlloc: () -> Long): TextureLayer =
                when (mappingInt) {
                    MAPPING_TILING -> TilingTexture.wrapNative(nativeAlloc)
                    MAPPING_STAMPING -> StampingTexture.wrapNative(nativeAlloc)
                    else -> throw IllegalArgumentException("Invalid texture mapping mode")
                }
        }

        /** Units for specifying [TextureLayer] dimensions. */
        public class SizeUnit
        private constructor(internal val value: Int, private val name: String) {
            init {
                check(value !in VALUE_TO_INSTANCE) { "Duplicate SizeUnit value: $value." }
                VALUE_TO_INSTANCE[value] = this
            }

            override fun toString(): String = "TextureLayer.SizeUnit.$name"

            /**
             * Returns the minimum required [Version] for this [SizeUnit].
             *
             * By default, decoding a [BrushFamily] containing a [SizeUnit] with a minimum required
             * version higher than [Version.MAX_SUPPORTED] will fail.
             */
            @ExperimentalInkCustomBrushApi
            public fun calculateMinimumRequiredVersion(): Version =
                Version.fromInt(BrushPaintNative.getTextureSizeUnitMinimumRequiredVersion(value))

            public companion object {
                private val VALUE_TO_INSTANCE = MutableIntObjectMap<SizeUnit>()

                internal fun fromInt(value: Int): SizeUnit =
                    checkNotNull(VALUE_TO_INSTANCE.get(value)) { "Invalid SizeUnit value: $value" }

                /** As multiples of brush size. */
                @JvmField public val BRUSH_SIZE: SizeUnit = SizeUnit(0, "BRUSH_SIZE")
                /** In the same units as the stroke's input positions and stored geometry. */
                @JvmField
                public val STROKE_COORDINATES: SizeUnit = SizeUnit(1, "STROKE_COORDINATES")
            }
        }

        /** Wrap modes for specifying [TextureLayer] wrapping behavior. */
        public class Wrap private constructor(internal val value: Int, private val name: String) {
            init {
                check(value !in VALUE_TO_INSTANCE) { "Duplicate Wrap value: $value." }
                VALUE_TO_INSTANCE[value] = this
            }

            override fun toString(): String = "TextureLayer.Wrap.$name"

            /**
             * Returns the minimum required [Version] for this [Wrap].
             *
             * By default, decoding a [BrushFamily] containing a [Wrap] with a minimum required
             * version higher than [Version.MAX_SUPPORTED] will fail.
             */
            @ExperimentalInkCustomBrushApi
            public fun calculateMinimumRequiredVersion(): Version =
                Version.fromInt(BrushPaintNative.getTextureWrapMinimumRequiredVersion(value))

            public companion object {
                private val VALUE_TO_INSTANCE = MutableIntObjectMap<Wrap>()

                internal fun fromInt(value: Int): Wrap =
                    checkNotNull(VALUE_TO_INSTANCE.get(value)) { "Invalid Wrap value: $value" }

                /** Repeats texture image horizontally/vertically. */
                @JvmField public val REPEAT: Wrap = Wrap(0, "REPEAT")
                /**
                 * Repeats texture image horizontally/vertically, alternating mirror images so that
                 * adjacent edges always match.
                 */
                @JvmField public val MIRROR: Wrap = Wrap(1, "MIRROR")
                /**
                 * Points outside of the texture have the color of the nearest texture edge point.
                 * This mode is typically most useful when the edge pixels of the texture image are
                 * all the same, e.g. either transparent or a single solid color.
                 */
                @JvmField public val CLAMP: Wrap = Wrap(2, "CLAMP")
            }
        }

        /**
         * The method by which the combined texture layers (index <= i) are blended with the next
         * layer. The blend mode on the final layer controls how the combined texture is blended
         * with the brush color, and should typically be a mode whose output alpha is proportional
         * to the destination alpha, so that it can be adjusted by anti-aliasing.
         */
        public class BlendMode
        private constructor(internal val value: Int, private val name: String) {
            init {
                check(value !in VALUE_TO_INSTANCE) { "Duplicate BlendMode value: $value." }
                VALUE_TO_INSTANCE[value] = this
            }

            override fun toString(): String = "TextureLayer.BlendMode.$name"

            /**
             * Returns the minimum required [Version] for this [BlendMode].
             *
             * By default, decoding a [BrushFamily] containing a [BlendMode] with a minimum required
             * version higher than [Version.MAX_SUPPORTED] will fail.
             */
            @ExperimentalInkCustomBrushApi
            public fun calculateMinimumRequiredVersion(): Version =
                Version.fromInt(BrushPaintNative.getBlendModeMinimumRequiredVersion(value))

            public companion object {
                private val VALUE_TO_INSTANCE = MutableIntObjectMap<BlendMode>()

                internal fun fromInt(value: Int): BlendMode =
                    checkNotNull(VALUE_TO_INSTANCE.get(value)) { "Invalid BlendMode value: $value" }

                /**
                 * Source and destination are component-wise multiplied, including opacity.
                 *
                 * ```
                 * Alpha = Alpha_src * Alpha_dst
                 * Color = Color_src * Color_dst
                 * ```
                 */
                @JvmField public val MODULATE: BlendMode = BlendMode(0, "MODULATE")
                /**
                 * Keeps destination pixels that cover source pixels. Discards remaining source and
                 * destination pixels.
                 *
                 * ```
                 * Alpha = Alpha_src * Alpha_dst
                 * Color = Alpha_src * Color_dst
                 * ```
                 */
                @JvmField public val DST_IN: BlendMode = BlendMode(1, "DST_IN")
                /**
                 * Keeps the destination pixels not covered by source pixels. Discards destination
                 * pixels that are covered by source pixels and all source pixels.
                 *
                 * ```
                 * Alpha = (1 - Alpha_src) * Alpha_dst
                 * Color = (1 - Alpha_src) * Color_dst
                 * ```
                 */
                @JvmField public val DST_OUT: BlendMode = BlendMode(2, "DST_OUT")
                /**
                 * Discards source pixels that do not cover destination pixels. Draws remaining
                 * pixels over destination pixels.
                 *
                 * ```
                 * Alpha = Alpha_dst
                 * Color = Alpha_dst * Color_src + (1 - Alpha_src) * Color_dst
                 * ```
                 */
                @JvmField public val SRC_ATOP: BlendMode = BlendMode(3, "SRC_ATOP")
                /**
                 * Keeps the source pixels that cover destination pixels. Discards remaining source
                 * and destination pixels.
                 *
                 * ```
                 * Alpha = Alpha_src * Alpha_dst
                 * Color = Color_src * Alpha_dst
                 * ```
                 */
                @JvmField public val SRC_IN: BlendMode = BlendMode(4, "SRC_IN")

                /*
                 * The following modes can't be used for the last TextureLayer, which defines the mode for
                 * blending the combined texture with the (possibly adjusted per-vertex) brush color. That
                 * blend mode needs the output Alpha to be a multiple of Alpha_dst so that per-vertex
                 * adjustment for anti-aliasing is preserved correctly.
                 */

                /**
                 * The source pixels are drawn over the destination pixels.
                 *
                 * ```
                 * Alpha = Alpha_src + (1 - Alpha_src) * Alpha_dst
                 * Color = Color_src + (1 - Alpha_src) * Color_dst
                 * ```
                 *
                 * This mode shouldn't normally be used for the final [TextureLayer], since its
                 * output alpha is not proportional to the destination alpha (so it wouldn't
                 * preserve alpha adjustments from anti-aliasing).
                 */
                @JvmField public val SRC_OVER: BlendMode = BlendMode(5, "SRC_OVER")
                /**
                 * The source pixels are drawn behind the destination pixels.
                 *
                 * ```
                 * Alpha = Alpha_dst + (1 - Alpha_dst) * Alpha_src
                 * Color = Color_dst + (1 - Alpha_dst) * Color_src
                 * ```
                 *
                 * This mode shouldn't normally be used for the final [TextureLayer], since its
                 * output alpha is not proportional to the destination alpha (so it wouldn't
                 * preserve alpha adjustments from anti-aliasing).
                 */
                @JvmField public val DST_OVER: BlendMode = BlendMode(6, "DST_OVER")
                /**
                 * Keeps the source pixels and discards the destination pixels.
                 *
                 * ```
                 * Alpha = Alpha_src
                 * Color = Color_src
                 * ```
                 *
                 * This mode shouldn't normally be used for the final [TextureLayer], since its
                 * output alpha is not proportional to the destination alpha (so it wouldn't
                 * preserve alpha adjustments from anti-aliasing).
                 */
                @JvmField public val SRC: BlendMode = BlendMode(7, "SRC")
                /**
                 * Keeps the destination pixels and discards the source pixels.
                 *
                 * ```
                 * Alpha = Alpha_dst
                 * Color = Color_dst
                 * ```
                 *
                 * This mode is unlikely to be useful, since it effectively causes the renderer to
                 * just ignore this [TextureLayer] and all layers before it, but it is included for
                 * completeness.
                 */
                @JvmField public val DST: BlendMode = BlendMode(8, "DST")
                /**
                 * Keeps the source pixels that do not cover destination pixels. Discards
                 * destination pixels and all source pixels that cover destination pixels.
                 *
                 * ```
                 * Alpha = (1 - Alpha_dst) * Alpha_src
                 * Color = (1 - Alpha_dst) * Color_src
                 * ```
                 *
                 * This mode shouldn't normally be used for the final [TextureLayer], since its
                 * output alpha is not proportional to the destination alpha (so it wouldn't
                 * preserve alpha adjustments from anti-aliasing).
                 */
                @JvmField public val SRC_OUT: BlendMode = BlendMode(9, "SRC_OUT")
                /**
                 * Discards destination pixels that aren't covered by source pixels. Remaining
                 * destination pixels are drawn over source pixels.
                 *
                 * ```
                 * Alpha = Alpha_src
                 * Color = Alpha_src * Color_dst + (1 - Alpha_dst) * Color_src
                 * ```
                 *
                 * This mode shouldn't normally be used for the final [TextureLayer], since its
                 * output alpha is not proportional to the destination alpha (so it wouldn't
                 * preserve alpha adjustments from anti-aliasing).
                 */
                @JvmField public val DST_ATOP: BlendMode = BlendMode(10, "DST_ATOP")
                /**
                 * Discards source and destination pixels that intersect; keeps source and
                 * destination pixels that do not intersect.
                 *
                 * ```
                 * Alpha = (1 - Alpha_dst) * Alpha_src + (1 - Alpha_src) * Alpha_dst
                 * Color = (1 - Alpha_dst) * Color_src + (1 - Alpha_src) * Color_dst
                 * ```
                 *
                 * This mode shouldn't normally be used for the final [TextureLayer], since its
                 * output alpha is not proportional to the destination alpha (so it wouldn't
                 * preserve alpha adjustments from anti-aliasing).
                 */
                @JvmField public val XOR: BlendMode = BlendMode(11, "XOR")
            }
        }
    }

    /**
     * A texture layer that will repeat according to a 2D affine transformation of vertex positions.
     * Each copy of the texture will have the same size and shape, modulo reflections.
     */
    public class TilingTexture private constructor(nativeAlloc: () -> Long) :
        TextureLayer(nativeAlloc) {

        /**
         * Creates a new [TilingTexture] with the specified parameters.
         *
         * Java callers should use the [Builder] class instead.
         *
         * @param clientTextureId A string identifier of an image that provides the color for a
         *   particular pixel for this layer. The coordinates within this image that will be used
         *   are determined by the other parameters.
         * @param sizeX The X size in [TextureLayer.SizeUnit] of the image specified by
         *   [clientTextureId].
         * @param sizeY The Y size in [TextureLayer.SizeUnit] of the image specified by
         *   [clientTextureId].
         * @param offsetX An offset into the texture, specified as fractions of the texture [sizeX].
         * @param offsetY An offset into the texture, specified as fractions of the texture [sizeY].
         * @param rotationDegrees Angle in degrees specifying the rotation of the texture. The
         *   rotation is carried out about the center of the texture's first repetition along both
         *   axes.
         * @param sizeUnit The units used to specify [sizeX] and [sizeY].
         * @param origin The origin point to be used for texture space.
         * @param wrapX The wrap mode along the horizontal texture axis.
         * @param wrapY The wrap mode along the vertical texture axis.
         * @param blendMode The method by which the texture layers up to this one (index <= i) are
         *   combined with the subsequent texture layer (index == i+1). For the last texture layer,
         *   this defines the method by which the texture layer is combined with the brush color
         *   (possibly after that color gets per-vertex adjustments).
         */
        public constructor(
            clientTextureId: String,
            @FloatRange(from = 0.0, fromInclusive = false, toInclusive = false) sizeX: Float,
            @FloatRange(from = 0.0, fromInclusive = false, toInclusive = false) sizeY: Float,
            offsetX: Float = 0f,
            offsetY: Float = 0f,
            @AngleDegreesFloat rotationDegrees: Float = 0F,
            sizeUnit: SizeUnit = SizeUnit.STROKE_COORDINATES,
            origin: Origin = Origin.STROKE_SPACE_ORIGIN,
            wrapX: Wrap = Wrap.REPEAT,
            wrapY: Wrap = Wrap.REPEAT,
            blendMode: BlendMode = BlendMode.MODULATE,
        ) : this({
            TilingTextureNative.create(
                clientTextureId = clientTextureId,
                sizeX = sizeX,
                sizeY = sizeY,
                offsetX = offsetX,
                offsetY = offsetY,
                rotationDegrees = rotationDegrees,
                sizeUnit = sizeUnit.value,
                origin = origin.value,
                wrapX = wrapX.value,
                wrapY = wrapY.value,
                blendMode = blendMode.value,
            )
        })

        /** The client texture ID for this texture layer. */
        public val clientTextureId: String = TilingTextureNative.getClientTextureId(nativePointer)

        // Caching the native accessors here even for primitive fields because these are accessed
        // mostly
        // in Kotlin.

        /** The width of the texture, specified in `sizeUnit`s. */
        @FloatRange(from = 0.0, fromInclusive = false, toInclusive = false)
        public val sizeX: Float = TilingTextureNative.getSizeX(nativePointer)

        /** The height of the texture, specified in `sizeUnit`s. */
        @FloatRange(from = 0.0, fromInclusive = false, toInclusive = false)
        public val sizeY: Float = TilingTextureNative.getSizeY(nativePointer)

        /** The horizontal offset for the texture, specified as a fraction of the texture width. */
        public val offsetX: Float = TilingTextureNative.getOffsetX(nativePointer)

        /** The vertical offset for the texture, specified as a fraction of the texture height. */
        public val offsetY: Float = TilingTextureNative.getOffsetY(nativePointer)

        /**
         * Angle specifying the rotation of the texture. The rotation is carried out about the
         * center of the texture's first repetition along both axes.
         */
        @AngleDegreesFloat
        public val rotationDegrees: Float = TilingTextureNative.getRotationDegrees(nativePointer)

        /** The units in which this texture layer's width and height are measured. */
        public val sizeUnit: SizeUnit =
            BrushPaint.TextureLayer.SizeUnit.fromInt(
                TilingTextureNative.getSizeUnitInt(nativePointer)
            )

        /** The origin that will be used for positioning this texture layer. */
        public val origin: Origin = Origin.fromInt(TilingTextureNative.getOriginInt(nativePointer))

        /** The horizontal wrapping mode for this texture layer. */
        public val wrapX: Wrap =
            BrushPaint.TextureLayer.Wrap.fromInt(TilingTextureNative.getWrapXInt(nativePointer))

        /** The vertical wrapping mode for this texture layer. */
        public val wrapY: Wrap =
            BrushPaint.TextureLayer.Wrap.fromInt(TilingTextureNative.getWrapYInt(nativePointer))

        /**
         * Creates a copy of `this` and allows named properties to be altered while keeping the rest
         * unchanged.
         *
         * Java callers should use [Builder] instead.
         */
        @Suppress("MissingJvmstatic") // no @JvmOverloads; not intended for Java callers
        public fun copy(
            clientTextureId: String = this.clientTextureId,
            @FloatRange(from = 0.0, fromInclusive = false, toInclusive = false)
            sizeX: Float = this.sizeX,
            @FloatRange(from = 0.0, fromInclusive = false, toInclusive = false)
            sizeY: Float = this.sizeY,
            offsetX: Float = this.offsetX,
            offsetY: Float = this.offsetY,
            @AngleDegreesFloat rotationDegrees: Float = this.rotationDegrees,
            sizeUnit: SizeUnit = this.sizeUnit,
            origin: Origin = this.origin,
            wrapX: Wrap = this.wrapX,
            wrapY: Wrap = this.wrapY,
            blendMode: BlendMode = this.blendMode,
        ): TilingTexture {
            if (
                clientTextureId == this.clientTextureId &&
                    sizeX == this.sizeX &&
                    sizeY == this.sizeY &&
                    offsetX == this.offsetX &&
                    offsetY == this.offsetY &&
                    rotationDegrees == this.rotationDegrees &&
                    sizeUnit == this.sizeUnit &&
                    origin == this.origin &&
                    wrapX == this.wrapX &&
                    wrapY == this.wrapY &&
                    blendMode == this.blendMode
            ) {
                return this
            }
            return TilingTexture(
                clientTextureId = clientTextureId,
                sizeX = sizeX,
                sizeY = sizeY,
                offsetX = offsetX,
                offsetY = offsetY,
                rotationDegrees = rotationDegrees,
                sizeUnit = sizeUnit,
                origin = origin,
                wrapX = wrapX,
                wrapY = wrapY,
                blendMode = blendMode,
            )
        }

        /**
         * Returns a [Builder] with values set equivalent to `this`. Java developers, use the
         * returned builder to build a copy of a [TilingTexture]. Kotlin developers, see [copy]
         * method.
         */
        public fun toBuilder(): Builder =
            Builder(
                clientTextureId = this.clientTextureId,
                sizeX = this.sizeX,
                sizeY = this.sizeY,
                offsetX = this.offsetX,
                offsetY = this.offsetY,
                rotationDegrees = this.rotationDegrees,
                sizeUnit = this.sizeUnit,
                origin = this.origin,
                wrapX = this.wrapX,
                wrapY = this.wrapY,
                blendMode = this.blendMode,
            )

        override fun equals(other: Any?): Boolean {
            if (other !is TilingTexture) return false
            return clientTextureId == other.clientTextureId &&
                sizeX == other.sizeX &&
                sizeY == other.sizeY &&
                offsetX == other.offsetX &&
                offsetY == other.offsetY &&
                rotationDegrees == other.rotationDegrees &&
                sizeUnit == other.sizeUnit &&
                origin == other.origin &&
                wrapX == other.wrapX &&
                wrapY == other.wrapY &&
                blendMode == other.blendMode
        }

        override fun toString(): String =
            "BrushPaint.TilingTexture(clientTextureId=$clientTextureId, sizeX=$sizeX, " +
                "sizeY=$sizeY, offset=[$offsetX, $offsetY], rotationDegrees=$rotationDegrees, " +
                "sizeUnit=$sizeUnit, origin=$origin, wrapX=$wrapX, wrapY=$wrapY, blendMode=$blendMode)"

        override fun hashCode(): Int {
            var result = clientTextureId.hashCode()
            result = 31 * result + sizeX.hashCode()
            result = 31 * result + sizeY.hashCode()
            result = 31 * result + offsetX.hashCode()
            result = 31 * result + offsetY.hashCode()
            result = 31 * result + rotationDegrees.hashCode()
            result = 31 * result + sizeUnit.hashCode()
            result = 31 * result + origin.hashCode()
            result = 31 * result + wrapX.hashCode()
            result = 31 * result + wrapY.hashCode()
            result = 31 * result + blendMode.hashCode()
            return result
        }

        /**
         * Builder for [TilingTexture].
         *
         * For Java developers, use `TilingTexture.Builder` to construct a [TilingTexture] with
         * default values, overriding only as needed. For example: `TilingTexture layer =
         * TilingTexture.builder().setClientTextureId(id).setSizeX(width).setSizeY(height).build();`
         */
        @Suppress(
            "ScopeReceiverThis"
        ) // Builder pattern supported for Java clients, despite being an anti-pattern in Kotlin.
        public class Builder
        internal constructor(
            private var clientTextureId: String? = null,
            private var sizeX: Float = -1f,
            private var sizeY: Float = -1f,
            private var offsetX: Float = 0f,
            private var offsetY: Float = 0f,
            @AngleDegreesFloat private var rotationDegrees: Float = 0F,
            private var sizeUnit: SizeUnit = SizeUnit.STROKE_COORDINATES,
            private var origin: Origin = Origin.STROKE_SPACE_ORIGIN,
            private var wrapX: Wrap = Wrap.REPEAT,
            private var wrapY: Wrap = Wrap.REPEAT,
            private var blendMode: BlendMode = BlendMode.MODULATE,
        ) {
            /** Sets the client texture ID for this texture layer. */
            public fun setClientTextureId(clientTextureId: String): Builder = apply {
                this.clientTextureId = clientTextureId
            }

            /**
             * Sets the width of this texture layer, measured in the units specified by `sizeUnit`.
             */
            public fun setSizeX(
                @FloatRange(from = 0.0, fromInclusive = false, toInclusive = false) sizeX: Float
            ): Builder = apply { this.sizeX = sizeX }

            /**
             * Sets the height of this texture layer, measured in the units specified by `sizeUnit`.
             */
            public fun setSizeY(
                @FloatRange(from = 0.0, fromInclusive = false, toInclusive = false) sizeY: Float
            ): Builder = apply { this.sizeY = sizeY }

            /**
             * Sets the horizontal offset of this texture layer, expressed as a fraction of the
             * texture width.
             */
            public fun setOffsetX(offsetX: Float): Builder = apply { this.offsetX = offsetX }

            /**
             * Sets the vertical offset of this texture layer, expressed as a fraction of the
             * texture height.
             */
            public fun setOffsetY(offsetY: Float): Builder = apply { this.offsetY = offsetY }

            /** Sets the rotation angle of this texture layer. */
            public fun setRotationDegrees(@AngleDegreesFloat degrees: Float): Builder = apply {
                rotationDegrees = degrees
            }

            /** Sets the units in which this texture layer's width and height are measured. */
            public fun setSizeUnit(sizeUnit: SizeUnit): Builder = apply { this.sizeUnit = sizeUnit }

            /** Sets the origin that should be used for positioning this texture layer. */
            public fun setOrigin(origin: Origin): Builder = apply { this.origin = origin }

            /** Sets the horizontal wrapping mode for this texture layer. */
            public fun setWrapX(wrapX: Wrap): Builder = apply { this.wrapX = wrapX }

            /** Sets the vertical wrapping mode for this texture layer. */
            public fun setWrapY(wrapY: Wrap): Builder = apply { this.wrapY = wrapY }

            /**
             * Sets the blend mode used for blending this and all previous texture layers with the
             * next one.
             */
            public fun setBlendMode(blendMode: BlendMode): Builder = apply {
                this.blendMode = blendMode
            }

            /**
             * Constructs a [TilingTexture] from this [Builder].
             *
             * @throws IllegalStateException if `clientTextureId`, `sizeX`, and/or `sizeY` were
             *   never set
             */
            @Suppress("Range") // we check() before passing floats
            public fun build(): TilingTexture {
                val clientTextureId =
                    checkNotNull(this.clientTextureId) {
                        "must set clientTextureId before calling build()"
                    }
                check(sizeX > 0f) { "must set sizeX before calling build()" }
                check(sizeY > 0f) { "must set sizeY before calling build()" }
                return TilingTexture(
                    clientTextureId = clientTextureId,
                    sizeX = sizeX,
                    sizeY = sizeY,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    rotationDegrees = rotationDegrees,
                    sizeUnit = sizeUnit,
                    origin = origin,
                    wrapX = wrapX,
                    wrapY = wrapY,
                    blendMode = blendMode,
                )
            }
        }

        // To be extended by extension methods.
        public companion object {
            /** Returns a new [TilingTexture.Builder]. */
            @JvmStatic public fun builder(): Builder = Builder()

            /**
             * Constructs a [TilingTexture], taking a callback that heap-allocates a C++
             * `BrushPaint::TextureLayer` that holds a `BrushPaint::TilingTexture`.
             */
            @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // NonPublicApi
            @InkInternalOnlyApi
            @Suppress("MissingJvmstatic") // Internal-only API
            public fun wrapNative(nativeAlloc: () -> Long): TilingTexture =
                TilingTexture(nativeAlloc)
        }

        /** Specification of the origin point to use for the texture. */
        public class Origin private constructor(internal val value: Int, private val name: String) {
            init {
                check(value !in VALUE_TO_INSTANCE) { "Duplicate Origin value: $value." }
                VALUE_TO_INSTANCE[value] = this
            }

            override fun toString(): String = "TilingTexture.Origin.$name"

            /**
             * Returns the minimum required [Version] for this [Origin].
             *
             * By default, decoding a [BrushFamily] containing an [Origin] with a minimum required
             * version higher than [Version.MAX_SUPPORTED] will fail.
             */
            @ExperimentalInkCustomBrushApi
            public fun calculateMinimumRequiredVersion(): Version =
                Version.fromInt(BrushPaintNative.getTextureOriginMinimumRequiredVersion(value))

            public companion object {
                private val VALUE_TO_INSTANCE = MutableIntObjectMap<Origin>()

                internal fun fromInt(value: Int): Origin =
                    checkNotNull(VALUE_TO_INSTANCE.get(value)) { "Invalid Origin value: $value" }

                /**
                 * The texture origin is the origin of stroke space, however that happens to be
                 * defined for a given stroke.
                 */
                @JvmField public val STROKE_SPACE_ORIGIN: Origin = Origin(0, "STROKE_SPACE_ORIGIN")
                /** The texture origin is the first input position for the stroke. */
                @JvmField public val FIRST_STROKE_INPUT: Origin = Origin(1, "FIRST_STROKE_INPUT")
                /**
                 * The texture origin is the last input position (including predicted inputs) for
                 * the stroke. Note that this means that the texture origin for an in-progress
                 * stroke will move as more inputs are added.
                 */
                @JvmField public val LAST_STROKE_INPUT: Origin = Origin(2, "LAST_STROKE_INPUT")
            }
        }
    }

    /**
     * A texture that is "stamped" onto each particle of the stroke, scaled or rotated appropriately
     * to cover the whole particle.
     */
    public class StampingTexture private constructor(nativeAlloc: () -> Long) :
        TextureLayer(nativeAlloc) {
        /**
         * Creates a new [StampingTexture] with the specified parameters.
         *
         * @param clientTextureId A string identifier of an image that provides the color for a
         *   particular pixel for this layer. The coordinates within this image that will be used
         *   are determined by the other parameters.
         * @param blendMode The method by which the texture layers up to this one (index <= i) are
         *   combined with the subsequent texture layer (index == i+1). For the last texture layer,
         *   this defines the method by which the texture layer is combined with the brush color
         *   (possibly after that color gets per-vertex adjustments).
         */
        @JvmOverloads
        public constructor(
            clientTextureId: String,
            blendMode: BlendMode = BlendMode.MODULATE,
        ) : this({
            StampingTextureNative.create(
                clientTextureId = clientTextureId,
                animationFrames = 1,
                animationRows = 1,
                animationColumns = 1,
                animationDurationMillis = 1000L,
                animationRepeatMode = AnimationRepeatMode.RESTART.value,
                blendMode = blendMode.value,
            )
        })

        /**
         * Creates a new [StampingTexture] with the specified parameters.
         *
         * Java callers should use the [Builder] class instead.
         *
         * @param clientTextureId A string identifier of an image that provides the color for a
         *   particular pixel for this layer. The coordinates within this image that will be used
         *   are determined by the other parameters.
         * @param blendMode The method by which the texture layers up to this one (index <= i) are
         *   combined with the subsequent texture layer (index == i+1). For the last texture layer,
         *   this defines the method by which the texture layer is combined with the brush color
         *   (possibly after that color gets per-vertex adjustments).
         * @param animationFrames The number of animation frames in this texture, or 1 for no
         *   animation. If greater than 1, then the texture image is treated as a grid of animation
         *   frame images, with dimensions of [animationRows] by [animationColumns] frames. The
         *   frames will be indexed in row-major order, where row=0 and column=0 is frame index 0,
         *   then row=0 and column=1 is frame index 1, and so on. [animationFrames] must be at most
         *   the product of [animationRows] and [animationColumns], and there may be unused frame
         *   cells in the final row.
         * @param animationRows The number of frame rows in this texture. See [animationFrames] for
         *   more detail. When constructing an animation texture image, avoid making it too large in
         *   any one dimension by choosing values for [animationRows] and [animationColumns] that
         *   are close to each other, but just large enough such that [animationFrames] <=
         *   [animationRows] * [animationColumns].
         * @param animationColumns Like [animationRows], but for columns.
         * @param animationDurationMillis The duration of one complete animation loop for this
         *   texture (either passing through each frame once if [animationRepeatMode] is
         *   [AnimationRepeatMode.RESTART], or passing back and forth through each frame if
         *   [animationRepeatMode] is [AnimationRepeatMode.REVERSE]), or zero to disable automatic
         *   looping animations (in which case the current animation frame will be controlled solely
         *   by any [androidx.ink.brush.behavior.TargetNode.Target.PAINT_ANIMATION_PROGRESS_OFFSET]
         *   behavior targets). Must be between 0 and 2^24 (inclusive). Ignored if [animationFrames]
         *   is 1 (its default value), because that indicates that animation is disabled.
         * @param animationRepeatMode Specifies what should happen when the animation reaches the
         *   last frame: either it can immediately restart back at the first frame, or it can
         *   reverse direction. Ignored if [animationFrames] is 1 (its default value), because that
         *   indicates that animation is disabled.
         */
        @ExperimentalInkAnimationApi
        public constructor(
            clientTextureId: String,
            blendMode: BlendMode = BlendMode.MODULATE,
            @IntRange(from = 1, to = 1 shl 24) animationFrames: Int = 1,
            @IntRange(from = 1, to = 1 shl 12) animationRows: Int = 1,
            @IntRange(from = 1, to = 1 shl 12) animationColumns: Int = 1,
            @IntRange(from = 0, to = 1 shl 24) animationDurationMillis: Long = 1000L,
            animationRepeatMode: AnimationRepeatMode = AnimationRepeatMode.RESTART,
        ) : this({
            StampingTextureNative.create(
                clientTextureId = clientTextureId,
                animationFrames = animationFrames,
                animationRows = animationRows,
                animationColumns = animationColumns,
                animationDurationMillis = animationDurationMillis,
                animationRepeatMode = animationRepeatMode.value,
                blendMode = blendMode.value,
            )
        })

        /** The client texture ID for this texture layer. */
        public val clientTextureId: String = StampingTextureNative.getClientTextureId(nativePointer)

        // Caching the native accessors here even for primitive fields because these are accessed
        // mostly
        // Kotlin. Uses lazy to avoid the opt-in annotation not applying to Java callers (can't be
        // applied to getters, and just applies to the backing field if there is one).

        /**
         * The number of animation frames in this texture, or 1 for no animation. If greater than 1,
         * then the texture image is treated as a grid of animation frame images, with dimensions of
         * [animationRows] by [animationColumns] frames. The frames will be indexed in row-major
         * order, where row=0 and column=0 is frame index 0, then row=0 and column=1 is frame index
         * 1, and so on. [animationFrames] must be at most the product of [animationRows] and
         * [animationColumns], and there may be unused frame cells in the final row.
         */
        @ExperimentalInkAnimationApi
        @get:IntRange(from = 1, to = 1 shl 24)
        public val animationFrames: Int by lazy {
            StampingTextureNative.getAnimationFrames(nativePointer)
        }

        /**
         * The number of frame rows in this texture. See [animationFrames] for more detail. When
         * constructing an animation texture image, avoid making it too large in any one dimension
         * by choosing values for [animationRows] and [animationColumns] that are close to each
         * other, but just large enough such that [animationFrames] <=
         * [animationRows] * [animationColumns].
         */
        @ExperimentalInkAnimationApi
        @get:IntRange(from = 1, to = 1 shl 12)
        public val animationRows: Int by lazy {
            StampingTextureNative.getAnimationRows(nativePointer)
        }

        /** Like [animationRows], but for columns. */
        @ExperimentalInkAnimationApi
        @get:IntRange(from = 1, to = 1 shl 12)
        public val animationColumns: Int by lazy {
            StampingTextureNative.getAnimationColumns(nativePointer)
        }

        /**
         * The duration of one complete animation loop for this texture (either passing through each
         * frame once if [animationRepeatMode] is [AnimationRepeatMode.RESTART], or passing back and
         * forth through each frame if [animationRepeatMode] is [AnimationRepeatMode.REVERSE]), or
         * zero to disable automatic looping animations (in which case the current animation frame
         * will be controlled solely by any
         * [androidx.ink.brush.behavior.TargetNode.Target.PAINT_ANIMATION_PROGRESS_OFFSET] behavior
         * targets). Must be between 0 and 2^24 (inclusive). Ignored if [animationFrames] is 1 (its
         * default value), because that indicates that animation is disabled.
         */
        @ExperimentalInkAnimationApi
        @get:IntRange(from = 0, to = 1 shl 24)
        public val animationDurationMillis: Long by lazy {
            StampingTextureNative.getAnimationDurationMillis(nativePointer)
        }

        /**
         * Specifies what should happen when the animation reaches the last frame: either it can
         * immediately restart back at the first frame, or it can reverse direction. Ignored if
         * [animationFrames] is 1 (its default value), because that indicates that animation is
         * disabled.
         */
        @ExperimentalInkAnimationApi
        public val animationRepeatMode: AnimationRepeatMode by lazy {
            AnimationRepeatMode.fromInt(
                StampingTextureNative.getAnimationRepeatModeInt(nativePointer)
            )
        }

        init {
            require(animationFrames <= animationRows * animationColumns) {
                "$animationFrames frames cannot fit into a grid with $animationRows and " +
                    "$animationColumns (up to ${animationRows * animationColumns} frames)"
            }
        }

        /**
         * Creates a copy of `this` and allows named properties to be altered while keeping the rest
         * unchanged.
         *
         * Java callers should use [Builder] instead.
         */
        @Suppress("MissingJvmstatic") // no @JvmOverloads; not intended for Java callers
        public fun copy(
            clientTextureId: String = this.clientTextureId,
            blendMode: BlendMode = this.blendMode,
        ): StampingTexture {
            if (clientTextureId == this.clientTextureId && blendMode == this.blendMode) {
                return this
            }
            return StampingTexture(
                clientTextureId = clientTextureId,
                blendMode = blendMode,
                animationFrames = this.animationFrames,
                animationRows = this.animationRows,
                animationColumns = this.animationColumns,
                animationDurationMillis = this.animationDurationMillis,
                animationRepeatMode = this.animationRepeatMode,
            )
        }

        /**
         * Creates a copy of `this` and allows named properties to be altered while keeping the rest
         * unchanged.
         *
         * Java callers should use [Builder] instead.
         */
        @ExperimentalInkAnimationApi
        @Suppress("MissingJvmstatic") // no @JvmOverloads; not intended for Java callers
        public fun copy(
            clientTextureId: String = this.clientTextureId,
            blendMode: BlendMode = this.blendMode,
            @IntRange(from = 1, to = 1 shl 24) animationFrames: Int = this.animationFrames,
            @IntRange(from = 1, to = 1 shl 12) animationRows: Int = this.animationRows,
            @IntRange(from = 1, to = 1 shl 12) animationColumns: Int = this.animationColumns,
            @IntRange(from = 0, to = 1 shl 24)
            animationDurationMillis: Long = this.animationDurationMillis,
            animationRepeatMode: AnimationRepeatMode = this.animationRepeatMode,
        ): StampingTexture {
            if (
                clientTextureId == this.clientTextureId &&
                    blendMode == this.blendMode &&
                    animationFrames == this.animationFrames &&
                    animationRows == this.animationRows &&
                    animationColumns == this.animationColumns &&
                    animationDurationMillis == this.animationDurationMillis &&
                    animationRepeatMode == this.animationRepeatMode
            ) {
                return this
            }
            return StampingTexture(
                clientTextureId = clientTextureId,
                blendMode = blendMode,
                animationFrames = animationFrames,
                animationRows = animationRows,
                animationColumns = animationColumns,
                animationDurationMillis = animationDurationMillis,
                animationRepeatMode = animationRepeatMode,
            )
        }

        /**
         * Returns a [Builder] with values set equivalent to `this`. Java developers, use the
         * returned builder to build a copy of a [StampingTexture]. Kotlin developers, see [copy]
         * method.
         */
        public fun toBuilder(): Builder =
            Builder(
                clientTextureId = this.clientTextureId,
                animationFrames = this.animationFrames,
                animationRows = this.animationRows,
                animationColumns = this.animationColumns,
                animationDurationMillis = this.animationDurationMillis,
                animationRepeatMode = this.animationRepeatMode,
                blendMode = this.blendMode,
            )

        override fun equals(other: Any?): Boolean {
            if (other !is StampingTexture) return false
            return clientTextureId == other.clientTextureId &&
                animationFrames == other.animationFrames &&
                animationRows == other.animationRows &&
                animationColumns == other.animationColumns &&
                animationDurationMillis == other.animationDurationMillis &&
                animationRepeatMode == other.animationRepeatMode &&
                blendMode == other.blendMode
        }

        override fun toString(): String =
            "BrushPaint.StampingTexture(clientTextureId=$clientTextureId, " +
                "animationFrames=$animationFrames, animationRows=$animationRows, " +
                "animationColumns=$animationColumns, animationDurationMillis=$animationDurationMillis, " +
                "animationRepeatMode=$animationRepeatMode, blendMode=$blendMode)"

        override fun hashCode(): Int {
            var result = clientTextureId.hashCode()
            result = 31 * result + animationFrames.hashCode()
            result = 31 * result + animationRows.hashCode()
            result = 31 * result + animationColumns.hashCode()
            result = 31 * result + animationDurationMillis.hashCode()
            result = 31 * result + animationRepeatMode.hashCode()
            result = 31 * result + blendMode.hashCode()
            return result
        }

        /**
         * Builder for [StampingTexture].
         *
         * For Java developers, use `StampingTexture.Builder` to construct a [StampingTexture] with
         * default values, overriding only as needed. For example: `StampingTexture layer =
         * StampingTexture.builder().setClientTextureId(id).build();`
         */
        @Suppress(
            "ScopeReceiverThis"
        ) // Builder pattern supported for Java clients, despite being an anti-pattern in Kotlin.
        public class Builder
        internal constructor(
            private var clientTextureId: String? = null,
            @IntRange(from = 1, to = 1 shl 24) private var animationFrames: Int = 1,
            @IntRange(from = 1, to = 1 shl 12) private var animationRows: Int = 1,
            @IntRange(from = 1, to = 1 shl 12) private var animationColumns: Int = 1,
            @IntRange(from = 0, to = 1 shl 24) private var animationDurationMillis: Long = 1000L,
            private var animationRepeatMode: AnimationRepeatMode = AnimationRepeatMode.RESTART,
            private var blendMode: BlendMode = BlendMode.MODULATE,
        ) {
            /** Sets the client texture ID for this texture layer. */
            public fun setClientTextureId(clientTextureId: String): Builder = apply {
                this.clientTextureId = clientTextureId
            }

            /** Sets the number of animation frames in this texture layer. */
            @ExperimentalInkAnimationApi
            public fun setAnimationFrames(
                @IntRange(from = 1, to = 1 shl 24) animationFrames: Int
            ): Builder = apply { this.animationFrames = animationFrames }

            /** Sets the number of animation rows in this texture layer. */
            @ExperimentalInkAnimationApi
            public fun setAnimationRows(
                @IntRange(from = 1, to = 1 shl 12) animationRows: Int
            ): Builder = apply {
                this.animationRows = animationRows
            }

            /** Sets the number of animation columns in this texture layer. */
            @ExperimentalInkAnimationApi
            public fun setAnimationColumns(
                @IntRange(from = 1, to = 1 shl 12) animationColumns: Int
            ): Builder = apply { this.animationColumns = animationColumns }

            /** Sets the duration of the animation for this texture layer. */
            @ExperimentalInkAnimationApi
            public fun setAnimationDurationMillis(
                @IntRange(from = 0, to = 1 shl 24) animationDurationMillis: Long
            ): Builder = apply { this.animationDurationMillis = animationDurationMillis }

            /** Sets what should happen when this texture layer's animation repeats. */
            @ExperimentalInkAnimationApi
            public fun setAnimationRepeatMode(animationRepeatMode: AnimationRepeatMode): Builder =
                apply {
                    this.animationRepeatMode = animationRepeatMode
                }

            /**
             * Sets the blend mode used for blending this and all previous texture layers with the
             * next one.
             */
            public fun setBlendMode(blendMode: BlendMode): Builder = apply {
                this.blendMode = blendMode
            }

            /**
             * Constructs a [StampingTexture] from this [Builder].
             *
             * @throws IllegalStateException if `clientTextureId` was never set
             */
            @Suppress("Range") // we check() before passing floats
            public fun build(): StampingTexture {
                val clientTextureId =
                    checkNotNull(this.clientTextureId) {
                        "must set clientTextureId before calling build()"
                    }
                return StampingTexture(
                    clientTextureId = clientTextureId,
                    animationFrames = animationFrames,
                    animationRows = animationRows,
                    animationColumns = animationColumns,
                    animationDurationMillis = animationDurationMillis,
                    animationRepeatMode = animationRepeatMode,
                    blendMode = blendMode,
                )
            }
        }

        public companion object {
            /** Returns a new [StampingTexture.Builder]. */
            @JvmStatic public fun builder(): Builder = Builder()

            /**
             * Constructs a [StampingTexture], taking a callback that heap-allocates a C++
             * `BrushPaint::TextureLayer` that holds a `BrushPaint::StampingTexture`.
             */
            @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // NonPublicApi
            @InkInternalOnlyApi
            @Suppress("MissingJvmstatic") // Internal-only API
            public fun wrapNative(nativeAlloc: () -> Long): StampingTexture =
                StampingTexture(nativeAlloc)
        }
    }

    /** A [ColorFunction] defines a mapping over colors. */
    public abstract class ColorFunction private constructor(nativeAlloc: () -> Long) {

        internal val nativePointer: Long by NativePointer(nativeAlloc, ColorFunctionNative::free)

        /**
         * Returns the minimum required [Version] for this [ColorFunction].
         *
         * By default, decoding a [BrushFamily] containing a [ColorFunction] with a minimum required
         * version higher than [Version.MAX_SUPPORTED] will fail.
         */
        @ExperimentalInkCustomBrushApi
        public fun calculateMinimumRequiredVersion(): Version =
            Version.fromInt(ColorFunctionNative.calculateMinimumRequiredVersion(nativePointer))

        /**
         * Transforms the input color into a new color. [color] must be in an Ink-supported color
         * space (this is guaranteed to be the case if [color] is coming from a [Brush]).
         */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // NonPublicApi
        @InkInternalOnlyApi
        @Suppress("ValueClassUsageWithoutJvmName") // Internal-only API
        public open fun transformComposeColor(color: ComposeColor): ComposeColor =
            ComposeColor(
                ColorFunctionNative.computeTransformedColorLong(
                        nativePointer,
                        color.red,
                        color.green,
                        color.blue,
                        color.alpha,
                        color.colorSpace.toInkColorSpaceId(),
                    )
                    .toULong()
            )

        /** Transforms the input color into a new color. */
        @ColorInt
        public fun transformColorIntArgb(@ColorInt colorIntArgb: Int): Int =
            transformComposeColor(ComposeColor(colorIntArgb)).toArgb()

        public companion object {
            /**
             * Constructs a [ColorFunction], taking a callback that heap-allocates a C++
             * `ColorFunction`.
             */
            @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // NonPublicApi
            @InkInternalOnlyApi
            @Suppress("MissingJvmstatic") // Internal-only API
            public fun wrapNative(parametersType: Int, nativeAlloc: () -> Long): ColorFunction =
                when (parametersType) {
                    0 -> OpacityMultiplier(nativeAlloc)
                    1 -> HueOffset(nativeAlloc)
                    2 -> ChromaMultiplier(nativeAlloc)
                    3 -> LightnessOffset(nativeAlloc)
                    4 -> ReplaceColor(nativeAlloc)
                    else -> throw IllegalArgumentException("Invalid color function type")
                }
        }

        /** A [ColorFunction] that scales the color opacity by a specified multiplier. */
        public class OpacityMultiplier internal constructor(nativeAlloc: () -> Long) :
            ColorFunction(nativeAlloc) {

            /**
             * Constructs a color function that applies the specified opacity multiplier.
             *
             * @param multiplier The opacity multiplier to apply.
             */
            public constructor(
                @FloatRange(from = 0.0) multiplier: Float
            ) : this({ ColorFunctionNative.createOpacityMultiplier(multiplier) })

            /** The opacity multiplier to apply. */
            @get:FloatRange(from = 0.0)
            public val multiplier: Float
                get() = ColorFunctionNative.getOpacityMultiplier(nativePointer)

            // This override is functionally equivalent to the base class implementation, but faster
            // since
            // it avoids converting between [ComposeColor] and the C++ `ink::Color` type.
            @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // NonPublicApi
            @InkInternalOnlyApi
            @Suppress("ValueClassUsageWithoutJvmName") // Internal-only API
            override fun transformComposeColor(color: ComposeColor): ComposeColor =
                color.copy(alpha = color.alpha * multiplier)

            override fun equals(other: Any?): Boolean {
                if (other == null || other !is OpacityMultiplier) {
                    return false
                }
                return multiplier == other.multiplier
            }

            override fun hashCode(): Int = multiplier.hashCode()

            override fun toString(): String = "ColorFunction.OpacityMultiplier($multiplier)"

            // Declared to make extension functions available.
            public companion object
        }

        /**
         * A [ColorFunction] that shifts the color hue by a specified offset, while maintaining the
         * same level of perceived lightness.
         */
        @ExperimentalInkCustomBrushApi
        public class HueOffset internal constructor(nativeAlloc: () -> Long) :
            ColorFunction(nativeAlloc) {

            /**
             * Constructs a color function that applies the specified hue offset.
             *
             * @param offsetDegrees The hue offset to apply, in degrees.
             */
            public constructor(
                @AngleDegreesFloat offsetDegrees: Float
            ) : this({ ColorFunctionNative.createHueOffset(offsetDegrees) })

            /** The hue offset to apply. */
            @get:AngleDegreesFloat
            public val offsetDegrees: Float
                get() = ColorFunctionNative.getHueOffsetDegrees(nativePointer)

            override fun equals(other: Any?): Boolean {
                if (other == null || other !is HueOffset) {
                    return false
                }
                return offsetDegrees == other.offsetDegrees
            }

            override fun hashCode(): Int = offsetDegrees.hashCode()

            override fun toString(): String = "ColorFunction.HueOffset($offsetDegrees)"

            // Declared to make extension functions available.
            @ExperimentalInkCustomBrushApi public companion object
        }

        /** A [ColorFunction] that scales the color chroma by a specified multiplier. */
        @ExperimentalInkCustomBrushApi
        public class ChromaMultiplier internal constructor(nativeAlloc: () -> Long) :
            ColorFunction(nativeAlloc) {

            /**
             * Constructs a color function that applies the specified chroma multiplier. A value
             * greater than 1 makes the color more saturated, a value less than 1 makes the color
             * less saturated, and a value of 0 makes the color grayscale.
             *
             * @param multiplier The chroma multiplier to apply.
             */
            public constructor(
                @FloatRange(from = 0.0) multiplier: Float
            ) : this({ ColorFunctionNative.createChromaMultiplier(multiplier) })

            /** The chroma multiplier to apply. */
            @get:FloatRange(from = 0.0)
            public val multiplier: Float
                get() = ColorFunctionNative.getChromaMultiplier(nativePointer)

            override fun equals(other: Any?): Boolean {
                if (other == null || other !is ChromaMultiplier) {
                    return false
                }
                return multiplier == other.multiplier
            }

            override fun hashCode(): Int = multiplier.hashCode()

            override fun toString(): String = "ColorFunction.ChromaMultiplier($multiplier)"

            // Declared to make extension functions available.
            @ExperimentalInkCustomBrushApi public companion object
        }

        /** A [ColorFunction] that shifts the color perceived lightness by a specified offset. */
        @ExperimentalInkCustomBrushApi
        public class LightnessOffset internal constructor(nativeAlloc: () -> Long) :
            ColorFunction(nativeAlloc) {

            /**
             * Constructs a color function that applies the specified lightness offset.
             *
             * @param offset The lightness offset to apply.
             */
            public constructor(
                offset: Float
            ) : this({ ColorFunctionNative.createLightnessOffset(offset) })

            /** The lightness offset to apply. */
            public val offset: Float
                get() = ColorFunctionNative.getLightnessOffset(nativePointer)

            override fun equals(other: Any?): Boolean {
                if (other == null || other !is LightnessOffset) {
                    return false
                }
                return offset == other.offset
            }

            override fun hashCode(): Int = offset.hashCode()

            override fun toString(): String = "ColorFunction.LightnessOffset($offset)"

            // Declared to make extension functions available.
            @ExperimentalInkCustomBrushApi public companion object
        }

        /**
         * A [ColorFunction] that ignores the input color and replaces it with the specified color.
         */
        public class ReplaceColor internal constructor(nativeAlloc: () -> Long) :
            ColorFunction(nativeAlloc) {

            internal val internalColor: ComposeColor =
                // Caching this because the native call is slow. Still doing the round-trip on
                // construction
                // to ensure this is exercised by tests and that deserialized color functions are
                // consistent
                // with newly constructed color functions.
                ComposeColor(ColorFunctionNative.computeReplaceColorLong(nativePointer).toULong())

            /** The color that will replace the input color, as a `@ColorLong`. */
            public val colorLong: Long
                @ColorLong get(): Long = internalColor.value.toLong()

            /** The color that will replace the input color, as a `@ColorInt`. */
            public val colorIntArgb: Int
                @ColorInt get(): Int = internalColor.toArgb()

            // This override is functionally equivalent to the base class implementation, but faster
            // since
            // it avoids converting between [ComposeColor] and the C++ `ink::Color` type.
            @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // NonPublicApi
            @InkInternalOnlyApi
            @Suppress("ValueClassUsageWithoutJvmName") // Internal-only API
            override fun transformComposeColor(color: ComposeColor): ComposeColor =
                this.internalColor

            override fun equals(other: Any?): Boolean {
                if (other == null || other !is ReplaceColor) {
                    return false
                }
                return internalColor.equals(other.internalColor)
            }

            override fun hashCode(): Int = internalColor.hashCode()

            override fun toString(): String = "ColorFunction.ReplaceColor($internalColor)"

            public companion object {
                /**
                 * Returns a color function that will replace its input color with the given color.
                 */
                @JvmStatic
                @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // NonPublicApi
                @InkInternalOnlyApi
                @Suppress("ValueClassUsageWithoutJvmName") // Internal-only API
                public fun withComposeColor(color: ComposeColor): ReplaceColor = ReplaceColor {
                    color.toColorInInkSupportedColorSpace().let { convertedColor ->
                        ColorFunctionNative.createReplaceColor(
                            convertedColor.red,
                            convertedColor.green,
                            convertedColor.blue,
                            convertedColor.alpha,
                            convertedColor.colorSpace.toInkColorSpaceId(),
                        )
                    }
                }

                /**
                 * Returns a color function that will replace its input color with the given color.
                 */
                @JvmStatic
                public fun withColorLong(@ColorLong colorLong: Long): ReplaceColor =
                    ReplaceColor.withComposeColor(ComposeColor(colorLong.toULong()))

                /**
                 * Returns a color function that will replace its input color with the given color.
                 */
                @JvmStatic
                public fun withColorIntArgb(@ColorInt colorIntArgb: Int): ReplaceColor =
                    ReplaceColor.withComposeColor(ComposeColor(colorIntArgb))
            }
        }
    }

    // To be extended by extension methods.
    public companion object {
        /** Construct a [BrushPaint], taking a callback that heap-allocates a C++ `BrushPaint`. */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // NonPublicApi
        @InkInternalOnlyApi
        @Suppress("MissingJvmstatic") // Internal-only API
        public fun wrapNative(nativeAlloc: () -> Long): BrushPaint = BrushPaint(nativeAlloc)
    }
}

/** Singleton wrapper around BrushPaint native JNI calls. */
expect internal object BrushPaintNative {
    /** Create underlying native object and return reference for all subsequent native calls. */
    fun create(
        textureLayerNativePointers: LongArray,
        colorFunctionNativePointers: LongArray,
        selfOverlapInt: Int,
    ): Long

    /** Release the underlying memory allocated in [create]. */
    fun free(nativePointer: Long)

    fun getTextureLayerCount(nativePointer: Long): Int

    fun getTextureLayerMappingInt(nativePointer: Long, index: Int): Int

    /**
     * Returns a new, unowned native pointer to a copy of the texture layer at the given index on
     * the pointed-at native `BrushPaint`.
     */
    fun newCopyOfTextureLayer(nativePointer: Long, index: Int): Long

    fun getColorFunctionCount(nativePointer: Long): Int

    fun getColorFunctionParametersTypeInt(nativePointer: Long, index: Int): Int

    /**
     * Returns a new, unowned native pointer to a copy of the color function at the given index on
     * the pointed-at native `BrushPaint`.
     */
    fun newCopyOfColorFunction(nativePointer: Long, index: Int): Long

    fun getSelfOverlapInt(nativePointer: Long): Int

    fun getPaintAnimationLoopDurationMillis(nativePointer: Long): Long

    fun isCompatibleWithMeshFormat(nativePointer: Long, meshFormatNativePointer: Long): Boolean

    fun calculateMinimumRequiredVersion(nativePointer: Long): Int

    fun getBlendModeMinimumRequiredVersion(blendModeInt: Int): Int

    fun getTextureWrapMinimumRequiredVersion(wrapInt: Int): Int

    fun getTextureOriginMinimumRequiredVersion(originInt: Int): Int

    fun getTextureSizeUnitMinimumRequiredVersion(sizeUnitInt: Int): Int

    fun getAnimationRepeatModeMinimumRequiredVersion(animationRepeatModeInt: Int): Int
}

expect internal object TextureLayerNative {
    fun getMappingInt(nativePointer: Long): Int

    fun getBlendModeInt(nativePointer: Long): Int

    fun free(nativePointer: Long)

    fun calculateMinimumRequiredVersion(nativePointer: Long): Int
}

expect internal object TilingTextureNative {
    fun create(
        clientTextureId: String,
        sizeX: Float,
        sizeY: Float,
        offsetX: Float,
        offsetY: Float,
        rotationDegrees: Float,
        sizeUnit: Int,
        origin: Int,
        wrapX: Int,
        wrapY: Int,
        blendMode: Int,
    ): Long

    fun getClientTextureId(nativePointer: Long): String

    fun getSizeX(nativePointer: Long): Float

    fun getSizeY(nativePointer: Long): Float

    fun getOffsetX(nativePointer: Long): Float

    fun getOffsetY(nativePointer: Long): Float

    fun getRotationDegrees(nativePointer: Long): Float

    fun getSizeUnitInt(nativePointer: Long): Int

    fun getOriginInt(nativePointer: Long): Int

    fun getWrapXInt(nativePointer: Long): Int

    fun getWrapYInt(nativePointer: Long): Int
}

expect internal object StampingTextureNative {
    fun create(
        clientTextureId: String,
        animationFrames: Int,
        animationRows: Int,
        animationColumns: Int,
        animationDurationMillis: Long,
        animationRepeatMode: Int,
        blendMode: Int,
    ): Long

    fun getClientTextureId(nativePointer: Long): String

    fun getAnimationFrames(nativePointer: Long): Int

    fun getAnimationRows(nativePointer: Long): Int

    fun getAnimationColumns(nativePointer: Long): Int

    fun getAnimationDurationMillis(nativePointer: Long): Long

    fun getAnimationRepeatModeInt(nativePointer: Long): Int
}

expect internal object ColorFunctionNative {

    fun createOpacityMultiplier(multiplier: Float): Long

    fun createHueOffset(offsetDegrees: Float): Long

    fun createChromaMultiplier(multiplier: Float): Long

    fun createLightnessOffset(offset: Float): Long

    fun createReplaceColor(
        colorRed: Float,
        colorGreen: Float,
        colorBlue: Float,
        colorAlpha: Float,
        colorSpace: Int,
    ): Long

    fun free(nativePointer: Long)

    fun getOpacityMultiplier(nativePointer: Long): Float

    fun getHueOffsetDegrees(nativePointer: Long): Float

    fun getChromaMultiplier(nativePointer: Long): Float

    fun getLightnessOffset(nativePointer: Long): Float

    fun computeReplaceColorLong(nativePointer: Long): Long

    fun computeTransformedColorLong(
        nativePointer: Long,
        colorRed: Float,
        colorGreen: Float,
        colorBlue: Float,
        colorAlpha: Float,
        colorSpace: Int,
    ): Long

    fun calculateMinimumRequiredVersion(nativePointer: Long): Int
}
