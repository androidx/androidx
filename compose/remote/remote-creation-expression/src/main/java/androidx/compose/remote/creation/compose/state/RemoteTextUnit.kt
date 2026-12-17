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

package androidx.compose.remote.creation.compose.state

import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.creation.compose.capture.RemoteDensity
import androidx.compose.remote.creation.compose.text.RemoteFontScaleConverter
import androidx.compose.runtime.Stable
import kotlin.reflect.KClass

/** The type of a [RemoteTextUnit]. */
public enum class RemoteTextUnitType {
    Sp
}

/**
 * Represents a `TextUnit` value backed by a [RemoteFloat].
 *
 * Comparing [RemoteTextUnit] values with `==` checks structural equality (matching constant values
 * or expression DAGs); see [RemoteValue].
 *
 * @property value The [RemoteFloat] that holds the scalar value.
 * @property type The [RemoteTextUnitType].
 */
@Stable
public sealed interface RemoteTextUnit : RemoteValue<Float> {
    public val value: RemoteFloat
    public val type: RemoteTextUnitType

    @get:Suppress("AutoBoxing") override val constantValueOrNull: Float?

    /**
     * Converts this [RemoteTextUnit] to pixels using the provided [density].
     *
     * @param density The [RemoteDensity] used to convert this [RemoteTextUnit] to pixels.
     * @return A [RemoteFloat] representing this text size in pixels.
     */
    public fun toPx(density: RemoteDensity): RemoteFloat

    /**
     * Converts this [RemoteTextUnit] to pixels using the current [RemoteDensity].
     *
     * @return A [RemoteFloat] representing this text size in pixels.
     */
    public fun toPx(): RemoteFloat
}

private class RemoteTextUnitImpl(
    override val value: RemoteFloat,
    override val type: RemoteTextUnitType,
    cacheKey: RemoteStateCacheKey,
) : BaseRemoteValue<Float>(cacheKey), RemoteTextUnit {
    override val equalityType: KClass<*>
        get() = RemoteTextUnit::class

    override val valueKind: RemoteValueKind
        get() = RemoteValueKind.TEXT_UNIT

    override val constantValueOrNull: Float?
        get() = value.constantValueOrNull

    override fun toPx(density: RemoteDensity): RemoteFloat {
        check(type == RemoteTextUnitType.Sp) { "Only Sp is supported for conversion to pixels" }
        val constValue = value.constantValueOrNull
        if (constValue?.toRawBits() == 0 && density.isSafeZeroConversion()) {
            return RemoteFloat(0f)
        }
        val constDensity = density.density.constantValueOrNull
        val constFontScale = density.fontScale.constantValueOrNull

        if (constValue != null && constDensity != null && constFontScale != null) {
            val dp = RemoteFontScaleConverter.NonLinear.convertSpToDp(this, density.fontScale)
            return dp * density.density
        }

        return RemoteFloat(
            constantValueOrNull = null,
            cacheKey =
                RemoteOperationCacheKey.create(
                    TextUnitOperationKey.ToPx,
                    value,
                    type,
                    density.density,
                    density.fontScale,
                ),
        ) { creationState ->
            val dp = RemoteFontScaleConverter.NonLinear.convertSpToDp(this, density.fontScale)
            (dp * density.density).arrayForCreationState(creationState)
        }
    }

    override fun toPx(): RemoteFloat {
        check(type == RemoteTextUnitType.Sp) { "Only Sp is supported for conversion to pixels" }
        if (value.constantValueOrNull?.toRawBits() == 0) return RemoteFloat(0f)
        return RemoteFloat(
            constantValueOrNull = null,
            cacheKey = RemoteOperationCacheKey.create(TextUnitOperationKey.ToPx, value, type),
        ) { creationState ->
            val density = creationState.remoteDensity
            val dp = RemoteFontScaleConverter.NonLinear.convertSpToDp(this, density.fontScale)
            (dp * density.density).arrayForCreationState(creationState)
        }
    }

    override fun writeToDocument(creationState: RemoteComposeCreationState): Int {
        return toPx(creationState.remoteDensity).writeToDocument(creationState)
    }
}

private val HOST_REMOTE_DENSITY: RemoteDensity = RemoteDensity.Host

private fun RemoteDensity.isSafeZeroConversion(): Boolean =
    (FloatAlgebra.isSafeToCancel(density) && FloatAlgebra.isSafeToCancel(fontScale)) ||
        this == HOST_REMOTE_DENSITY

internal enum class TextUnitOperationKey : RemoteOperation {
    Sp,
    DpToSp,
    ToPx;

    override fun toDebugString(args: List<RemoteStateCacheKey>): String {
        return when (this) {
            Sp -> "${args[0].toOperandString(100)}.sp"
            DpToSp -> "${args[0].toDebugString()}.dpToSp()"
            ToPx -> "${args[0].toOperandString(100)}.toPx()"
        }
    }

    // DpToSp backs the inner RemoteFloat scalar; Sp wraps it in RemoteTextUnit.
    override val resultKind: RemoteValueKind
        get() = if (this == Sp) RemoteValueKind.TEXT_UNIT else RemoteValueKind.FLOAT
}

/**
 * Creates a [RemoteTextUnit] backed by a [RemoteFloat].
 *
 * @param value The [RemoteFloat] that holds the scalar value.
 * @param type The [RemoteTextUnitType]. Defaults to [RemoteTextUnitType.Sp].
 * @return A [RemoteTextUnit] wrapping the given [RemoteFloat].
 */
public fun RemoteTextUnit(
    value: RemoteFloat,
    type: RemoteTextUnitType = RemoteTextUnitType.Sp,
): RemoteTextUnit =
    RemoteTextUnitImpl(
        value = value,
        type = type,
        cacheKey = RemoteOperationCacheKey.create(TextUnitOperationKey.Sp, value, type),
    )

/**
 * Creates a [RemoteTextUnit] with the given literal [Float] [value] and [type].
 *
 * @param value The literal float value.
 * @param type The [RemoteTextUnitType]. Defaults to [RemoteTextUnitType.Sp].
 * @return A [RemoteTextUnit] representing the constant text unit.
 */
public fun RemoteTextUnit(
    value: Float,
    type: RemoteTextUnitType = RemoteTextUnitType.Sp,
): RemoteTextUnit = RemoteTextUnit(value.rf, type)

/** Extension property to convert an [Int] to a [RemoteTextUnit] in Sp. */
public val Int.rsp: RemoteTextUnit
    get() = RemoteTextUnit(this.rf, RemoteTextUnitType.Sp)

/** Extension property to convert a [Float] to a [RemoteTextUnit] in Sp. */
public val Float.rsp: RemoteTextUnit
    get() = RemoteTextUnit(this.rf, RemoteTextUnitType.Sp)

/**
 * Extension property to convert a [RemoteFloat] to a [RemoteTextUnit] in Sp.
 *
 * Example of computing a dynamic font size from a [RemoteFloat] expression:
 *
 * @sample androidx.compose.remote.creation.compose.samples.RemoteTextDynamicFontSizeSample
 */
public val RemoteFloat.rsp: RemoteTextUnit
    get() = RemoteTextUnit(this, RemoteTextUnitType.Sp)

/**
 * Converts this [RemoteDp] to a [RemoteTextUnit] in Sp.
 *
 * @return A [RemoteTextUnit] in Sp converted from this [RemoteDp].
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteDp.toRsp(): RemoteTextUnit {
    return RemoteTextUnit(
        value =
            RemoteFloat(
                constantValueOrNull = null,
                cacheKey = RemoteOperationCacheKey.create(TextUnitOperationKey.DpToSp, value),
            ) { creationState ->
                (this@toRsp.value / creationState.remoteDensity.fontScale).arrayForCreationState(
                    creationState
                )
            },
        type = RemoteTextUnitType.Sp,
    )
}
