/*
 * Copyright (C) 2025 The Android Open Source Project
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

package androidx.compose.remote.creation.compose.state

import androidx.annotation.ColorInt
import androidx.annotation.RestrictTo
import androidx.compose.remote.core.operations.ColorAttribute
import androidx.compose.remote.core.operations.NamedVariable
import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.document.RemoteColorId
import androidx.compose.remote.document.floatArrayOf
import androidx.compose.remote.document.mvf
import androidx.compose.runtime.Stable
import kotlin.reflect.KClass

private const val WhiteArgb = 0xFFFFFFFF.toInt()
private const val TransparentArgb = 0x00000000
private const val BlackArgb = 0xFF000000.toInt()
private const val RgbMask: Int = 0x00FFFFFF

/**
 * Canvas color supporting constant values, named variables, and dynamic expressions.
 *
 * Operations on [RemoteColor] are evaluated dynamically on the remote player at runtime unless all
 * inputs are known constants, in which case constant folding evaluates the result immediately at
 * creation time (see [RemoteValue]).
 *
 * Constant color values are backed by a 32-bit packed ARGB integer ([ColorInt]) in sRGB color
 * space:
 * - Bits 24-31: Alpha component (0-255).
 * - Bits 16-23: Red component (0-255).
 * - Bits 8-15: Green component (0-255).
 * - Bits 0-7: Blue component (0-255).
 *
 * Comparing [RemoteColor] values with `==` checks structural equality (matching constant values or
 * expression DAGs); see [RemoteValue].
 */
@Stable
public sealed interface RemoteColor : RemoteValue<Int> {
    /** Constant 32-bit ARGB [ColorInt] value of this color, or `null` if dynamic. */
    @get:ColorInt @get:Suppress("AutoBoxing") public override val constantValueOrNull: Int?

    /**
     * Constant 32-bit ARGB [ColorInt] value of this color.
     *
     * @throws IllegalStateException if this color is dynamic.
     */
    @get:ColorInt @get:Suppress("AutoBoxing") public override val constantValue: Int

    /**
     * Returns a [RemoteFloat] that evaluates to the alpha of this [RemoteColor] in the range
     * [0..1].
     */
    public val alpha: RemoteFloat

    /**
     * Returns a [RemoteFloat] that evaluates to the red of this [RemoteColor] in the range [0..1].
     */
    public val red: RemoteFloat

    /**
     * Returns a [RemoteFloat] that evaluates to the green of this [RemoteColor] in the range
     * [0..1].
     */
    public val green: RemoteFloat

    /**
     * Returns a [RemoteFloat] that evaluates to the blue of this [RemoteColor] in the range [0..1].
     */
    public val blue: RemoteFloat

    /**
     * Returns a [RemoteFloat] that evaluates to the hue of this [RemoteColor] in the range [0..1].
     */
    public val hue: RemoteFloat

    /**
     * Returns a [RemoteFloat] that evaluates to the saturation of this [RemoteColor] in the range
     * [0..1].
     */
    public val saturation: RemoteFloat

    /**
     * Returns a [RemoteFloat] that evaluates to the brightness of this [RemoteColor] in the range
     * [0..1].
     */
    public val brightness: RemoteFloat

    /**
     * Computes the pairwise product of this [RemoteColor] with [other].
     *
     * @param other The [RemoteColor] to multiply with this [RemoteColor].
     * @return The result of multiplying [RemoteColor] by [other].
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public operator fun times(other: RemoteColor): RemoteColor

    /**
     * Creates a copy of this [RemoteColor] with the ability to override individual ARGB components.
     * If a component is not specified, it defaults to the corresponding component of the original
     * [RemoteColor].
     *
     * @param alpha Optional [RemoteFloat] to override the alpha component.
     * @param red Optional [RemoteFloat] to override the red component.
     * @param green Optional [RemoteFloat] to override the green component.
     * @param blue Optional [RemoteFloat] to override the blue component.
     * @return A new [RemoteColor] with the specified components overridden.
     */
    public fun copy(
        alpha: RemoteFloat? = null,
        red: RemoteFloat? = null,
        green: RemoteFloat? = null,
        blue: RemoteFloat? = null,
    ): RemoteColor

    public companion object {
        /** Black color (`0xFF000000`). */
        @Stable public val Black: RemoteColor = BlackArgb.rc

        /** Dark gray color (`0xFF444444`). */
        @Stable public val DarkGray: RemoteColor = 0xFF444444.rc

        /** Gray color (`0xFF888888`). */
        @Stable public val Gray: RemoteColor = 0xFF888888.rc

        /** Light gray color (`0xFFCCCCCC`). */
        @Stable public val LightGray: RemoteColor = 0xFFCCCCCC.rc

        /** White color (`0xFFFFFFFF`). */
        @Stable public val White: RemoteColor = WhiteArgb.rc

        /** Red color (`0xFFFF0000`). */
        @Stable public val Red: RemoteColor = 0xFFFF0000.rc

        /** Green color (`0xFF00FF00`). */
        @Stable public val Green: RemoteColor = 0xFF00FF00.rc

        /** Blue color (`0xFF0000FF`). */
        @Stable public val Blue: RemoteColor = 0xFF0000FF.rc

        /** Yellow color (`0xFFFFFF00`). */
        @Stable public val Yellow: RemoteColor = 0xFFFFFF00.rc

        /** Cyan color (`0xFF00FFFF`). */
        @Stable public val Cyan: RemoteColor = 0xFF00FFFF.rc

        /** Magenta color (`0xFFFF00FF`). */
        @Stable public val Magenta: RemoteColor = 0xFFFF00FF.rc

        /** Transparent color (`0x00000000`). */
        @Stable public val Transparent: RemoteColor = TransparentArgb.rc

        /**
         * Creates a [RemoteColor] referencing a remote ID.
         *
         * @param id The remote ID.
         * @return A [RemoteColor] referencing the ID.
         */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun createForId(id: Int): RemoteColor =
            RemoteColorImpl(idProvider = { id }, cacheKey = RemoteStateIdKey(id))

        /**
         * Creates a named [RemoteColor] with an initial value.
         *
         * Named remote colors can be set via `AndroidRemoteContext.setNamedColor`.
         *
         * @param name A unique name to identify this state within its [domain].
         * @param defaultValue The initial ARGB integer value for the named remote color.
         * @param domain The domain for the named state. Defaults to [RemoteValue.Domain.User].
         * @return A [RemoteColor] representing the named color.
         */
        @JvmStatic
        public fun createNamedRemoteColor(
            name: String,
            @ColorInt defaultValue: Int,
            domain: RemoteValue.Domain = RemoteValue.Domain.User,
        ): RemoteColor {
            return RemoteColorImpl(
                constantValueOrNull = null,
                cacheKey = RemoteNamedCacheKey(domain, name),
                configuredRed = null,
                configuredGreen = null,
                configuredBlue = null,
                configuredAlpha = null,
                idProvider = { creationState ->
                    creationState.document
                        .addNamedColor(
                            domain.prefixed(name),
                            defaultValue,
                        )
                        .id
                },
            )
        }

        /**
         * Creates a named [RemoteColor] with an initial [defaultValue].
         *
         * Named remote colors can be overridden by [name] at playback time.
         *
         * @param name unique name identifying this state within its [domain]
         * @param defaultValue initial [RemoteColor] constant or expression
         * @param domain domain for the named state, defaulting to [RemoteValue.Domain.User]
         * @return a named [RemoteColor] initialized to [defaultValue]
         */
        @JvmStatic
        public fun createNamedRemoteColor(
            name: String,
            defaultValue: RemoteColor,
            domain: RemoteValue.Domain = RemoteValue.Domain.User,
        ): RemoteColor {
            return RemoteColorImpl(
                constantValueOrNull = null,
                cacheKey = RemoteNamedCacheKey(domain, name),
                configuredRed = null,
                configuredGreen = null,
                configuredBlue = null,
                configuredAlpha = null,
                hasDropSideEffects = !defaultValue.cacheKey.isSafeToDropColor(),
                idProvider = { creationState ->
                    val constValue = defaultValue.constantValueOrNull
                    if (constValue != null) {
                        creationState.document.addNamedColor(domain.prefixed(name), constValue).id
                    } else {
                        val baseId = RemoteColorId(creationState.getId(defaultValue))
                        val colorId = creationState.document.addColorIdTween(baseId, baseId, 0f.mvf)
                        creationState.document.setNamedVariable(
                            colorId.id,
                            domain.prefixed(name),
                            NamedVariable.COLOR_TYPE,
                        )
                        colorId.id
                    }
                },
            )
        }

        /**
         * Creates a [RemoteColor] from remote [hue], [saturation], and [value] (brightness)
         * components. The resulting color is expressed as a [RemoteColor] expression that combines
         * these inputs.
         *
         * @param hue A [RemoteFloat] representing the hue in the range [0..1].
         * @param saturation A [RemoteFloat] representing the saturation in the range [0..1].
         * @param value A [RemoteFloat] representing the brightness in the range [0..1].
         * @param alpha A [RemoteFloat] representing the alpha in the range [0..1].
         * @return A new [RemoteColor] derived from the provided HSV components.
         */
        public fun hsv(
            hue: RemoteFloat,
            saturation: RemoteFloat,
            value: RemoteFloat,
            alpha: RemoteFloat = 1.rf,
        ): RemoteColor {
            val constH = hue.constantValueOrNull
            val constS = saturation.constantValueOrNull
            val constV = value.constantValueOrNull
            val alphaV = alpha.constantValueOrNull
            if (constH != null && constS != null && constV != null && alphaV != null) {
                val rgb = Utils.hsvToRgb(constH, constS, constV)
                val alphaInt = floatComponentToByte(alphaV)
                val argb = packArgbWithRgb(alpha = alphaInt, rgb = rgb)
                return RemoteColor(argb)
            }

            // ColorExpression requires alpha to be constant in the range [0..255]
            val fixedAlpha = floatComponentToByte(alpha.constantValueOrNull ?: 1f)
            if (alpha.hasConstantValue && fixedAlpha != 255) {
                return fromAHSV(fixedAlpha, hue, saturation, value)
            }

            val colorWithConstantAlpha =
                RemoteColorImpl(
                    cacheKey =
                        RemoteOperationCacheKey.create(
                            ColorOperationKey.FromHSV,
                            hue,
                            saturation,
                            value,
                        ),
                    idProvider = { creationState ->
                        creationState.getOrPutVariableId(
                            RemoteOperationCacheKey.create(
                                ColorOperationKey.FromHSV,
                                hue,
                                saturation,
                                value,
                            )
                        ) {
                            creationState.document
                                .addColorExpressionHsv(
                                    fixedAlpha,
                                    creationState.getMaybeVariableFloat(hue),
                                    creationState.getMaybeVariableFloat(saturation),
                                    creationState.getMaybeVariableFloat(value),
                                )
                                .id
                        }
                    },
                )

            return if (alpha.hasConstantValue) {
                colorWithConstantAlpha
            } else {
                colorWithConstantAlpha.copy(alpha = alpha)
            }
        }

        /**
         * Creates a [RemoteColor] from a fixed alpha value and remote [hue], [saturation], and
         * [value] (brightness) components. This allows creating a remote color with a constant
         * opacity and dynamic HSV.
         *
         * @param alpha The fixed alpha value the range [0..255].
         * @param hue A [RemoteFloat] representing the hue in the range [0..1].
         * @param saturation A [RemoteFloat] representing the saturation in the range [0..1].
         * @param value A [RemoteFloat] representing the brightness in the range [0..1].
         * @return A new [RemoteColor] derived from the provided AHSV components.
         */
        internal fun fromAHSV(
            alpha: Int,
            hue: RemoteFloat,
            saturation: RemoteFloat,
            value: RemoteFloat,
        ): RemoteColor {
            val constH = hue.constantValueOrNull
            val constS = saturation.constantValueOrNull
            val constV = value.constantValueOrNull
            if (constH != null && constS != null && constV != null) {
                val rgb = Utils.hsvToRgb(constH, constS, constV)
                val argb = packArgbWithRgb(alpha = alpha, rgb = rgb)
                return RemoteColor(argb)
            }

            return RemoteColorImpl(
                cacheKey =
                    RemoteOperationCacheKey.create(
                        ColorOperationKey.FromAHSV,
                        alpha,
                        hue,
                        saturation,
                        value,
                    ),
                idProvider = { creationState ->
                    creationState.getOrPutVariableId(
                        RemoteOperationCacheKey.create(
                            ColorOperationKey.FromAHSV,
                            alpha,
                            hue,
                            saturation,
                            value,
                        )
                    ) {
                        creationState.document
                            .addColorExpressionHsv(
                                alpha,
                                creationState.getMaybeVariableFloat(hue),
                                creationState.getMaybeVariableFloat(saturation),
                                creationState.getMaybeVariableFloat(value),
                            )
                            .id
                    }
                },
            )
        }

        /**
         * Creates a [RemoteColor] from remote [red], [green], [blue], and [alpha] components.
         *
         * @param red A [RemoteFloat] representing red in the range [0..1].
         * @param green A [RemoteFloat] representing green in the range [0..1].
         * @param blue A [RemoteFloat] representing blue in the range [0..1].
         * @param alpha [RemoteFloat] representing the alpha in the range [0..1].
         * @return A new [RemoteColor] derived from the provided RGBA components.
         */
        public fun rgb(
            red: RemoteFloat,
            green: RemoteFloat,
            blue: RemoteFloat,
            alpha: RemoteFloat = 1.rf,
        ): RemoteColor {
            return RemoteColor(red = red, green = green, blue = blue, alpha = alpha)
        }

        /**
         * Creates a [RemoteColor] from [red], [green], [blue], and [alpha] components.
         *
         * @param red A [Float] representing red in the range [0..1].
         * @param green A [Float] representing green in the range [0..1].
         * @param blue A [Float] representing blue in the range [0..1].
         * @param alpha [Float] representing the alpha in the range [0..1].
         * @return A new [RemoteColor] derived from the provided RGBA components.
         */
        internal fun rgb(red: Float, green: Float, blue: Float, alpha: Float = 1f): RemoteColor {
            val argb = packArgb(red = red, green = green, blue = blue, alpha = alpha)
            return RemoteColor(argb)
        }

        /**
         * Creates a themed [RemoteColor] resolved from [group] with [lightModeIndex] and
         * [darkModeIndex], falling back to [lightFallback] and [darkFallback].
         */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun createThemedRemoteColor(
            group: String,
            lightModeIndex: Short,
            darkModeIndex: Short,
            @ColorInt lightFallback: Int,
            @ColorInt darkFallback: Int,
        ): RemoteColor {
            val cacheKey =
                RemoteStateThemeColorKey(
                    group = group,
                    lightModeIndex = lightModeIndex,
                    darkModeIndex = darkModeIndex,
                    lightFallback = lightFallback,
                    darkFallback = darkFallback,
                )
            return RemoteColorImpl(
                cacheKey = cacheKey,
                idProvider = { creationState ->
                    creationState.getOrPutVariableId(cacheKey) {
                        creationState.document
                            .addThemedColor(
                                group,
                                lightModeIndex,
                                darkModeIndex,
                                lightFallback,
                                darkFallback,
                            )
                            .id
                    }
                },
            )
        }

        /**
         * Creates a themed [RemoteColor] that switches between [light] and [dark] by theme.
         *
         * Works with constant, named, or dynamic [RemoteColor]s, and returns [light] directly when
         * [light] and [dark] are equal.
         *
         * @param light [RemoteColor] used in light theme
         * @param dark [RemoteColor] used in dark theme
         * @return a themed [RemoteColor] switching between [light] and [dark]
         */
        @JvmStatic
        public fun createThemedRemoteColor(light: RemoteColor, dark: RemoteColor): RemoteColor {
            if (light.cacheKey == dark.cacheKey) {
                return light
            }
            val cacheKey =
                RemoteOperationCacheKey.create(ColorOperationKey.ThemeLightDark, light, dark)
            return RemoteColorImpl(
                cacheKey = cacheKey,
                idProvider = { creationState ->
                    creationState.document
                        .addThemedColor(
                            RemoteColorId(creationState.getId(light)),
                            RemoteColorId(creationState.getId(dark)),
                        )
                        .id
                },
            )
        }
    }
}

private class RemoteColorImpl(
    // Backing with Long was considered to support wide color gamuts and color spaces (similar to
    // Compose UI Color or Android ColorLong), but handling color spaces would be difficult
    // outside of Android in platform-agnostic JVM targets, so 32-bit packed ARGB Int was chosen
    // instead.
    override val constantValueOrNull: Int?,
    cacheKey: RemoteStateCacheKey,
    private val configuredRed: RemoteFloat?,
    private val configuredGreen: RemoteFloat?,
    private val configuredBlue: RemoteFloat?,
    private val configuredAlpha: RemoteFloat?,
    internal val hasDropSideEffects: Boolean = false,
    private val idProvider: (creationState: RemoteComposeCreationState) -> Int,
) : BaseRemoteValue<Int>(cacheKey), RemoteColor {
    override val equalityType: KClass<*>
        get() = RemoteColor::class

    override val valueKind: RemoteValueKind
        get() = RemoteValueKind.COLOR

    constructor(
        cacheKey: RemoteStateCacheKey,
        idProvider: (creationState: RemoteComposeCreationState) -> Int,
    ) : this(
        constantValueOrNull = null,
        cacheKey = cacheKey,
        configuredRed = null,
        configuredGreen = null,
        configuredBlue = null,
        configuredAlpha = null,
        idProvider = idProvider,
    )

    override val constantValue: Int
        get() = checkNotNull(constantValueOrNull) { "No constant value for this RemoteValue" }

    override fun times(other: RemoteColor): RemoteColor {
        val thisConst = this.constantValueOrNull
        val otherConst = other.constantValueOrNull
        return when {
            thisConst == WhiteArgb -> other
            otherConst == WhiteArgb -> this
            thisConst == TransparentArgb -> this
            otherConst == TransparentArgb -> other
            thisConst == BlackArgb && other.alpha.constantValueOrNull == 1f -> this
            otherConst == BlackArgb && this.alpha.constantValueOrNull == 1f -> other
            else ->
                RemoteColor.rgb(
                    red = red * other.red,
                    green = green * other.green,
                    blue = blue * other.blue,
                    alpha = alpha * other.alpha,
                )
        }
    }

    override fun copy(
        alpha: RemoteFloat?,
        red: RemoteFloat?,
        green: RemoteFloat?,
        blue: RemoteFloat?,
    ): RemoteColor {
        if (alpha == null && red == null && green == null && blue == null) {
            return this
        }

        return RemoteColor.rgb(
            red = red ?: this.red,
            green = green ?: this.green,
            blue = blue ?: this.blue,
            alpha = alpha ?: this.alpha,
        )
    }

    override fun toString(): String {
        val col = constantValueOrNull
        if (col != null) {
            return col.toUInt().toString(16).uppercase()
        }
        return cacheKey.toDebugString()
    }

    override fun writeToDocument(creationState: RemoteComposeCreationState): Int {
        return idProvider(creationState)
    }

    private fun colorComponent(component: Short): RemoteFloat {
        val key = RemoteOperationCacheKey.create(ColorOperationKey.Component, this, component)
        return RemoteFloat(
            constantValueOrNull =
                when (component) {
                    ColorAttribute.COLOR_ALPHA -> constantValueOrNull?.let(::extractAlphaFloat)
                    ColorAttribute.COLOR_RED -> constantValueOrNull?.let(::extractRedFloat)
                    ColorAttribute.COLOR_GREEN -> constantValueOrNull?.let(::extractGreenFloat)
                    ColorAttribute.COLOR_BLUE -> constantValueOrNull?.let(::extractBlueFloat)
                    ColorAttribute.COLOR_HUE -> constantValueOrNull?.let { Utils.getHue(it) }
                    ColorAttribute.COLOR_SATURATION ->
                        constantValueOrNull?.let { Utils.getSaturation(it) }
                    ColorAttribute.COLOR_BRIGHTNESS ->
                        constantValueOrNull?.let { Utils.getBrightness(it) }
                    else -> throw IllegalArgumentException("Unsupported $component")
                },
            cacheKey = key,
        ) { creationState ->
            floatArrayOf(
                creationState.document.getColorAttribute(
                    RemoteColorId(
                        creationState.getOrPutVariableId(cacheKey) { idProvider(creationState) }
                    ),
                    component.toInt(),
                )
            )
        }
    }

    override val alpha: RemoteFloat
        get() = configuredAlpha ?: colorComponent(ColorAttribute.COLOR_ALPHA)

    override val red: RemoteFloat
        get() = configuredRed ?: colorComponent(ColorAttribute.COLOR_RED)

    override val green: RemoteFloat
        get() = configuredGreen ?: colorComponent(ColorAttribute.COLOR_GREEN)

    override val blue: RemoteFloat
        get() = configuredBlue ?: colorComponent(ColorAttribute.COLOR_BLUE)

    override val hue: RemoteFloat
        get() =
            constantValueOrNull?.let { Utils.getHue(it).rf }
                ?: colorComponent(ColorAttribute.COLOR_HUE)

    override val saturation: RemoteFloat
        get() =
            constantValueOrNull?.let { Utils.getSaturation(it).rf }
                ?: colorComponent(ColorAttribute.COLOR_SATURATION)

    override val brightness: RemoteFloat
        get() =
            constantValueOrNull?.let { Utils.getBrightness(it).rf }
                ?: colorComponent(ColorAttribute.COLOR_BRIGHTNESS)
}

internal enum class ColorOperationKey : RemoteOperation {
    FromHSV,
    FromAHSV,
    FromArgb,
    Component,
    Multiply,
    Tween,
    TweenInt,
    ThemeLightDark;

    override fun toDebugString(args: List<RemoteStateCacheKey>): String =
        when (this) {
            Multiply -> args.formatOp("*", 3)
            else -> formatCamelCaseFunction(args)
        }

    override fun reconstruct(args: List<RemoteValue<*>>): RemoteValue<*> {
        return when (this) {
            FromArgb ->
                RemoteColor(
                    red = args[0] as RemoteFloat,
                    green = args[1] as RemoteFloat,
                    blue = args[2] as RemoteFloat,
                    alpha = args[3] as RemoteFloat,
                )
            FromHSV ->
                RemoteColor.hsv(
                    args[0] as RemoteFloat,
                    args[1] as RemoteFloat,
                    args[2] as RemoteFloat,
                )
            FromAHSV ->
                RemoteColor.fromAHSV(
                    asConstantInt(args[0], default = 255),
                    args[1] as RemoteFloat,
                    args[2] as RemoteFloat,
                    args[3] as RemoteFloat,
                )
            Multiply -> asRemoteColor(args[0]) * asRemoteColor(args[1])
            Tween -> lerp(asRemoteColor(args[0]), asRemoteColor(args[1]), args[2] as RemoteFloat)
            TweenInt -> {
                val from = args[0]
                val to = args[1]
                val t = args[2] as RemoteFloat
                val fromInt = (from.constantValueOrNull as? Number)?.toInt()
                val toInt = (to.constantValueOrNull as? Number)?.toInt()
                if (fromInt != null && toInt != null) {
                    lerp(fromInt, toInt, t)
                } else {
                    lerp(asRemoteColor(from), asRemoteColor(to), t)
                }
            }
            Component -> {
                val color = asRemoteColor(args[0])
                when (val component = asConstantInt(args[1]).toShort()) {
                    ColorAttribute.COLOR_ALPHA -> color.alpha
                    ColorAttribute.COLOR_RED -> color.red
                    ColorAttribute.COLOR_GREEN -> color.green
                    ColorAttribute.COLOR_BLUE -> color.blue
                    ColorAttribute.COLOR_HUE -> color.hue
                    ColorAttribute.COLOR_SATURATION -> color.saturation
                    ColorAttribute.COLOR_BRIGHTNESS -> color.brightness
                    else -> throw IllegalArgumentException("Unknown component: $component")
                }
            }
            ThemeLightDark ->
                RemoteColor.createThemedRemoteColor(
                    light = asRemoteColor(args[0]),
                    dark = asRemoteColor(args[1]),
                )
        }
    }

    override fun requiresConstantForOperandIndex(operandIndex: Int): Boolean =
        when (this) {
            FromAHSV -> operandIndex == 0
            Component -> operandIndex == 1
            TweenInt -> operandIndex == 0 || operandIndex == 1
            else -> false
        }

    override val resultKind: RemoteValueKind
        get() = if (this == Component) RemoteValueKind.FLOAT else RemoteValueKind.COLOR
}

internal fun RemoteColor(
    cacheKey: RemoteStateCacheKey,
    idProvider: (creationState: RemoteComposeCreationState) -> Int,
): RemoteColor = RemoteColorImpl(cacheKey, idProvider)

/**
 * Creates a [RemoteColor] from a packed ARGB integer [color] value.
 *
 * @param color The ARGB integer color value.
 * @return A [RemoteColor] representing the constant ARGB color.
 */
public fun RemoteColor(@ColorInt color: Int): RemoteColor =
    RemoteColorImpl(
        constantValueOrNull = color,
        configuredRed = extractRedFloat(color).rf,
        configuredGreen = extractGreenFloat(color).rf,
        configuredBlue = extractBlueFloat(color).rf,
        configuredAlpha = extractAlphaFloat(color).rf,
        cacheKey = RemoteColorConstantCacheKey(color),
        idProvider = { creationState -> creationState.document.addColorConstant(color).id },
    )

/**
 * Creates a [RemoteColor] from remote [red], [green], [blue], and [alpha] components.
 *
 * @param red A [RemoteFloat] representing red in the range [0..1].
 * @param green A [RemoteFloat] representing green in the range [0..1].
 * @param blue A [RemoteFloat] representing blue in the range [0..1].
 * @param alpha A [RemoteFloat] representing the alpha in the range [0..1].
 * @return A [RemoteColor] representing the RGBA color.
 */
public fun RemoteColor(
    red: RemoteFloat,
    green: RemoteFloat,
    blue: RemoteFloat,
    alpha: RemoteFloat = 1.rf,
): RemoteColor {
    val constantColor = constantColorOrNull(red = red, green = green, blue = blue, alpha = alpha)
    if (constantColor != null) {
        return RemoteColor(constantColor)
    }
    val cacheKey =
        RemoteOperationCacheKey.create(ColorOperationKey.FromArgb, red, green, blue, alpha)
    return RemoteColorImpl(
        constantValueOrNull = null,
        configuredRed = red,
        configuredGreen = green,
        configuredBlue = blue,
        configuredAlpha = alpha,
        cacheKey = cacheKey,
        idProvider = { creationState ->
            creationState.getOrPutVariableId(cacheKey) {
                creationState.document
                    .addColorExpressionArgb(
                        creationState.getMaybeVariableFloat(alpha),
                        creationState.getMaybeVariableFloat(red),
                        creationState.getMaybeVariableFloat(green),
                        creationState.getMaybeVariableFloat(blue),
                    )
                    .id
            }
        },
    )
}

/**
 * Creates a remote color that interpolates between two integer ARGB colors based on [fraction].
 *
 * @param from The starting color (ARGB integer).
 * @param to The ending color (ARGB integer).
 * @param fraction A [RemoteFloat] representing the interpolation factor in range [0..1].
 * @return A new [RemoteColor] representing the interpolated color.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun lerp(@ColorInt from: Int, @ColorInt to: Int, fraction: RemoteFloat): RemoteColor {
    if (from == to) {
        return RemoteColor(from)
    }
    fraction.constantValueOrNull?.let {
        return RemoteColor(Utils.interpolateColor(from, to, it))
    }

    return RemoteColorImpl(
        cacheKey = RemoteOperationCacheKey.create(ColorOperationKey.TweenInt, from, to, fraction),
        idProvider = { creationState ->
            creationState.getOrPutVariableId(
                RemoteOperationCacheKey.create(ColorOperationKey.TweenInt, from, to, fraction)
            ) {
                creationState.document
                    .addColorTween(
                        from,
                        to,
                        creationState.getMaybeVariableFloat(fraction),
                    )
                    .id
            }
        },
    )
}

/**
 * Creates a remote color that interpolates between two [RemoteColor]s based on [fraction]. This
 * allows for dynamic color transitions where both the start/end colors and the interpolation factor
 * can be remote expressions.
 *
 * @param from The starting [RemoteColor].
 * @param to The ending [RemoteColor].
 * @param fraction A [RemoteFloat] representing the interpolation factor in range [0..1].
 * @return A new [RemoteColor] representing the interpolated color.
 */
public fun lerp(from: RemoteColor, to: RemoteColor, fraction: RemoteFloat): RemoteColor {
    if (from.cacheKey == to.cacheKey) {
        return from
    }
    val constFraction = fraction.constantValueOrNull
    if (constFraction == 0f && to.cacheKey.isSafeToDropColor()) return from
    if (constFraction == 1f && from.cacheKey.isSafeToDropColor()) return to

    val constFrom = from.constantValueOrNull
    val constTo = to.constantValueOrNull
    if (constFrom != null && constTo != null) {
        return lerp(constFrom, constTo, fraction)
    }

    return RemoteColorImpl(
        cacheKey = RemoteOperationCacheKey.create(ColorOperationKey.Tween, from, to, fraction),
        idProvider = { creationState ->
            creationState.getOrPutVariableId(
                RemoteOperationCacheKey.create(ColorOperationKey.Tween, from, to, fraction)
            ) {
                creationState.document
                    .addColorIdTween(
                        RemoteColorId(creationState.getId(from)),
                        RemoteColorId(creationState.getId(to)),
                        creationState.getMaybeVariableFloat(fraction),
                    )
                    .id
            }
        },
    )
}

/** Extension property to convert an ARGB [Int] to a [RemoteColor]. */
public val @receiver:ColorInt Int.rc: RemoteColor
    get() = RemoteColor(this)

/**
 * Extension property to convert a 32-bit ARGB [Long] literal to a [RemoteColor].
 *
 * This is useful for specifying colors with alpha greater than 0x80 in numeric form without using
 * [Long.toInt]: `val color = 0xFFFFEE70.rc`.
 */
public val Long.rc: RemoteColor
    get() = RemoteColor(this.toInt())

/**
 * Returns `true` when dropping a [RemoteColor] with this cache key has no observable side effects.
 *
 * Excludes non-deterministic expressions (`rand`), themed colors ([RemoteStateThemeColorKey]), and
 * named colors whose default value carries theme or non-deterministic side effects, because
 * emitting a themed color registers a `ColorTheme` operation discovered by
 * `CoreDocument.getThemedColors()`.
 */
private fun RemoteStateCacheKey.isSafeToDropColor(requireFiniteFloats: Boolean = false): Boolean =
    isDeterministic(requireFiniteFloats = requireFiniteFloats) && !containsDropSideEffects()

private fun RemoteStateCacheKey.containsDropSideEffects(): Boolean {
    if (this is RemoteStateThemeColorKey) return true
    if ((this as? BaseRemoteStateCacheKey)?.getState()?.hasColorDropSideEffects() == true) {
        return true
    }
    if (this !is RemoteOperationCacheKey) return false
    val visited = HashSet<RemoteStateCacheKey>()
    val pending = ArrayList<RemoteStateCacheKey>()
    pending.add(this)
    while (pending.isNotEmpty()) {
        val key = pending.removeAt(pending.lastIndex)
        if (!visited.add(key)) continue
        if (key is RemoteStateThemeColorKey) return true
        if ((key as? BaseRemoteStateCacheKey)?.getState()?.hasColorDropSideEffects() == true) {
            return true
        }
        if (key is RemoteOperationCacheKey) {
            for (i in key.args.indices) {
                pending.add(key.args[i])
            }
        }
    }
    return false
}

private fun RemoteValue<*>.hasColorDropSideEffects(): Boolean =
    this is RemoteColorImpl && hasDropSideEffects

/**
 * Composites this color on top of [background] using the Porter-Duff 'source over' mode.
 *
 * @param background The background [RemoteColor].
 * @return A new [RemoteColor] representing this color composited on top of [background].
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteColor.compositeOver(background: RemoteColor): RemoteColor {
    // Both colors are constant
    val fg = this.constantValueOrNull
    val bg = background.constantValueOrNull
    if (fg != null && bg != null) {
        return RemoteColor(compositeOver(fg, bg))
    }

    val constFgA = this.alpha.constantValueOrNull
    val constBgA = background.alpha.constantValueOrNull
    val fgSafeToDrop = cacheKey.isSafeToDropColor(requireFiniteFloats = true)
    val bgSafeToDrop = background.cacheKey.isSafeToDropColor(requireFiniteFloats = true)

    // Opaque foreground: result is always `this` visually; only short-circuit directly when
    // `background` has no observable theme, PRNG, or non-finite side effects.
    if (constFgA == 1f) {
        if (bgSafeToDrop) return this
        if (background.cacheKey.containsDropSideEffects()) {
            return lerp(background, this, 1f.rf)
        }
        return RemoteColor.rgb(
            red = lerp(background.red, this.red, 1f.rf),
            green = lerp(background.green, this.green, 1f.rf),
            blue = lerp(background.blue, this.blue, 1f.rf),
            alpha = lerp(background.alpha, 1.rf, 1f.rf),
        )
    }

    // Transparent foreground: short-circuit directly to `background` only when `background.alpha`
    // is a known non-zero finite constant and `this` is safe to drop (dynamic `background.alpha`
    // must still zero RGB channels whenever `background.alpha == 0f` at runtime).
    if (constFgA == 0f) {
        if (constBgA != null && constBgA != 0f && constBgA.isFinite()) {
            if (fgSafeToDrop) return background
            if (cacheKey.containsDropSideEffects()) {
                return lerp(this, background, 1f.rf)
            }
            return RemoteColor.rgb(
                red = lerp(background.red, this.red, 0f.rf),
                green = lerp(background.green, this.green, 0f.rf),
                blue = lerp(background.blue, this.blue, 0f.rf),
                alpha = constBgA.rf,
            )
        }
        if (constBgA == 0f) {
            if (fgSafeToDrop && bgSafeToDrop) {
                return RemoteColor.rgb(red = 0.rf, green = 0.rf, blue = 0.rf, alpha = 0.rf)
            }
            if (
                cacheKey.containsDropSideEffects() || background.cacheKey.containsDropSideEffects()
            ) {
                var result: RemoteColor = RemoteColor(TransparentArgb)
                if (background.cacheKey.containsDropSideEffects()) {
                    result = lerp(background, result, 1f.rf)
                }
                if (cacheKey.containsDropSideEffects()) {
                    result = lerp(this, result, 1f.rf)
                }
                return result
            }
            return RemoteColor.rgb(
                red = lerp(0.rf, this.red, 0f.rf) + lerp(0.rf, background.red, 0f.rf),
                green = lerp(0.rf, this.green, 0f.rf) + lerp(0.rf, background.green, 0f.rf),
                blue = lerp(0.rf, this.blue, 0f.rf) + lerp(0.rf, background.blue, 0f.rf),
                alpha = 0.rf,
            )
        }
        val a = background.alpha
        val isZero = a.isEqualTo(0.rf)
        val r = isZero.select(ifTrue = 0.rf, ifFalse = background.red)
        val g = isZero.select(ifTrue = 0.rf, ifFalse = background.green)
        val b = isZero.select(ifTrue = 0.rf, ifFalse = background.blue)
        val composed = RemoteColor.rgb(red = r, green = g, blue = b, alpha = a)
        return when {
            fgSafeToDrop -> composed
            cacheKey.containsDropSideEffects() -> lerp(this, composed, 1f.rf)
            else ->
                RemoteColor.rgb(
                    red = lerp(r, this.red, 0f.rf),
                    green = lerp(g, this.green, 0f.rf),
                    blue = lerp(b, this.blue, 0f.rf),
                    alpha = a,
                )
        }
    }

    // Both alphas are constant
    if (constBgA != null && constFgA != null) {
        val aVal = constFgA + constBgA * (1f - constFgA)
        if (aVal == 0f) {
            return RemoteColor.rgb(red = 0.rf, green = 0.rf, blue = 0.rf, alpha = 0.rf)
        } else {
            val foregroundFraction = constFgA / aVal
            val r = lerp(background.red, this.red, foregroundFraction.rf)
            val g = lerp(background.green, this.green, foregroundFraction.rf)
            val b = lerp(background.blue, this.blue, foregroundFraction.rf)
            return RemoteColor.rgb(red = r, green = g, blue = b, alpha = aVal.rf)
        }
    }

    // Opaque background
    if (constBgA == 1f) {
        val r = lerp(background.red, this.red, this.alpha)
        val g = lerp(background.green, this.green, this.alpha)
        val b = lerp(background.blue, this.blue, this.alpha)
        return RemoteColor.rgb(red = r, green = g, blue = b, alpha = 1.rf)
    }

    val a = this.alpha + (background.alpha * (1.rf - this.alpha))
    val r = compositeComponent(this.red, background.red, this.alpha, background.alpha, a)
    val g = compositeComponent(this.green, background.green, this.alpha, background.alpha, a)
    val b = compositeComponent(this.blue, background.blue, this.alpha, background.alpha, a)
    return RemoteColor.rgb(red = r, green = g, blue = b, alpha = a)
}

/**
 * Composites two packed ARGB integer colors using the standard Porter-Duff Source Over formula.
 *
 * Adapted from Compose UI's `Color.compositeOver`
 * (`compose/ui/ui-graphics/src/commonMain/kotlin/androidx/compose/ui/graphics/Color.kt`) to operate
 * directly on primitive 32-bit packed ARGB integers in sRGB color space without depending on
 * Compose UI graphics types.
 *
 * @param fg foreground ARGB color (source)
 * @param bg background ARGB color (destination)
 * @return blended ARGB integer color
 */
private fun compositeOver(fg: Int, bg: Int): Int {
    val fgA = extractAlpha(fg)
    val bgA = extractAlpha(bg)
    if (fgA == 0xFF) return fg
    if (fgA == 0) return bg
    val aFg = fgA / 255f
    val aBg = bgA / 255f
    val aOut = aFg + aBg * (1f - aFg)
    if (aOut == 0f) return TransparentArgb
    fun comp(fgC: Int, bgC: Int): Int {
        val cFg = fgC / 255f
        val cBg = bgC / 255f
        val cOut = (cFg * aFg + cBg * aBg * (1f - aFg)) / aOut
        return floatComponentToByte(cOut)
    }
    val r = comp(extractRed(fg), extractRed(bg))
    val g = comp(extractGreen(fg), extractGreen(bg))
    val b = comp(extractBlue(fg), extractBlue(bg))
    val a = floatComponentToByte(aOut)
    return packArgb(alpha = a, red = r, green = g, blue = b)
}

private fun compositeComponent(
    fgC: RemoteFloat,
    bgC: RemoteFloat,
    fgA: RemoteFloat,
    bgA: RemoteFloat,
    a: RemoteFloat,
): RemoteFloat {
    val isZero = a.isEqualTo(0.rf)
    val numerator = (fgC * fgA) + ((bgC * bgA) * (1.rf - fgA))
    return isZero.select(ifTrue = 0.rf, ifFalse = numerator / a)
}

/**
 * Converts a normalized floating-point color component in `[0..1]` to an 8-bit integer in
 * `[0..255]`.
 *
 * Rounds to the nearest integer and clamps to the `[0..255]` byte range.
 *
 * @param c normalized color component in `[0..1]`
 * @return clamped 8-bit integer color component in `[0..255]`
 */
private fun floatComponentToByte(c: Float): Int = (c * 255f + 0.5f).toInt().coerceIn(0, 255)

/** Extracts the alpha component (0..255) from a packed ARGB integer. */
private fun extractAlpha(color: Int): Int = (color ushr 24) and 0xFF

/** Extracts the red component (0..255) from a packed ARGB integer. */
private fun extractRed(color: Int): Int = (color ushr 16) and 0xFF

/** Extracts the green component (0..255) from a packed ARGB integer. */
private fun extractGreen(color: Int): Int = (color ushr 8) and 0xFF

/** Extracts the blue component (0..255) from a packed ARGB integer. */
private fun extractBlue(color: Int): Int = color and 0xFF

/** Extracts the alpha component as a normalized float in `[0..1]` from a packed ARGB integer. */
private fun extractAlphaFloat(color: Int): Float = extractAlpha(color) / 255f

/** Extracts the red component as a normalized float in `[0..1]` from a packed ARGB integer. */
private fun extractRedFloat(color: Int): Float = extractRed(color) / 255f

/** Extracts the green component as a normalized float in `[0..1]` from a packed ARGB integer. */
private fun extractGreenFloat(color: Int): Float = extractGreen(color) / 255f

/** Extracts the blue component as a normalized float in `[0..1]` from a packed ARGB integer. */
private fun extractBlueFloat(color: Int): Float = extractBlue(color) / 255f

/**
 * Packs [alpha], [red], [green], and [blue] byte components (0..255) into a packed ARGB integer.
 */
private fun packArgb(alpha: Int, red: Int, green: Int, blue: Int): Int =
    (alpha shl 24) or (red shl 16) or (green shl 8) or blue

/** Packs an [alpha] byte (0..255) and an [rgb] 24-bit integer into a packed ARGB integer. */
private fun packArgbWithRgb(alpha: Int, rgb: Int): Int = (alpha shl 24) or (rgb and RgbMask)

/**
 * Packs [red], [green], [blue], and [alpha] normalized floats in `[0..1]` into a packed ARGB
 * integer.
 */
private fun packArgb(red: Float, green: Float, blue: Float, alpha: Float): Int =
    packArgb(
        alpha = floatComponentToByte(alpha),
        red = floatComponentToByte(red),
        green = floatComponentToByte(green),
        blue = floatComponentToByte(blue),
    )

private fun constantColorOrNull(
    red: RemoteFloat,
    green: RemoteFloat,
    blue: RemoteFloat,
    alpha: RemoteFloat,
): Int? {
    val constA = alpha.constantValueOrNull
    val constR = red.constantValueOrNull
    val constG = green.constantValueOrNull
    val constB = blue.constantValueOrNull
    return if (constA != null && constR != null && constG != null && constB != null) {
        packArgb(red = constR, green = constG, blue = constB, alpha = constA)
    } else {
        null
    }
}

private fun asRemoteColor(arg: RemoteValue<*>): RemoteColor =
    when (arg) {
        is RemoteColor -> arg
        is RemoteInt ->
            arg.constantValueOrNull?.let { RemoteColor(it) }
                ?: throw IllegalArgumentException(
                    "Dynamic RemoteInt cannot be used as a color: $arg"
                )
        else -> throw IllegalArgumentException("Expected RemoteColor or RemoteInt, but found $arg")
    }

private fun asConstantInt(arg: RemoteValue<*>, default: Int = 0): Int =
    (arg.constantValueOrNull as? Number)?.toInt() ?: default

/**
 * A cache key for themed colors, identified by their [group], [lightModeIndex], [darkModeIndex],
 * [lightFallback], and [darkFallback].
 */
internal class RemoteStateThemeColorKey(
    internal val group: String,
    internal val lightModeIndex: Short,
    internal val darkModeIndex: Short,
    @ColorInt internal val lightFallback: Int,
    @ColorInt internal val darkFallback: Int,
) : BaseRemoteStateCacheKey() {
    private var state: RemoteValue<*>? = null

    override fun getState(): RemoteValue<*>? = state

    override fun setState(state: RemoteValue<*>?) {
        this.state = state
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteStateThemeColorKey) return false
        if (group != other.group) return false
        if (lightModeIndex != other.lightModeIndex) return false
        if (darkModeIndex != other.darkModeIndex) return false
        if (lightFallback != other.lightFallback) return false
        if (darkFallback != other.darkFallback) return false
        return true
    }

    override fun hashCodeImpl(): Int {
        var result = group.hashCode()
        result = 31 * result + lightModeIndex.hashCode()
        result = 31 * result + darkModeIndex.hashCode()
        result = 31 * result + lightFallback.hashCode()
        result = 31 * result + darkFallback.hashCode()
        return result
    }

    override fun toString(): String =
        "RemoteStateThemeColorKey(group=$group, lightModeIndex=$lightModeIndex, darkModeIndex=$darkModeIndex, lightFallback=$lightFallback, darkFallback=$darkFallback)"

    override fun toDebugString(): String =
        "themeColor($group, light=$lightModeIndex, dark=$darkModeIndex)"
}
