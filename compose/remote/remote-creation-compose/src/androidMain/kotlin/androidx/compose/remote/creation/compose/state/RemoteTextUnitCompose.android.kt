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

@file:JvmName("RemoteTextUnitComposeKt")

package androidx.compose.remote.creation.compose.state

import androidx.compose.runtime.Stable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

/**
 * Creates a [RemoteTextUnit] from a [RemoteFloat] and a Compose [TextUnitType].
 *
 * @param value The [RemoteFloat] value of the text unit.
 * @param type The [TextUnitType] (only [TextUnitType.Sp] is supported).
 * @return a [RemoteTextUnit] with the given [value] and [type]
 * @throws IllegalArgumentException if [type] is not [TextUnitType.Sp].
 */
@Stable
public fun RemoteTextUnit(value: RemoteFloat, type: TextUnitType): RemoteTextUnit =
    RemoteTextUnit(
        value,
        when (type) {
            TextUnitType.Sp -> RemoteTextUnitType.Sp
            else ->
                throw IllegalArgumentException(
                    "Only Sp is supported for RemoteTextUnit, but was $type"
                )
        },
    )

/**
 * Converts this [RemoteTextUnit] to a [TextUnit] if it has a constant value.
 *
 * @return the constant [TextUnit] value of this [RemoteTextUnit]
 * @throws IllegalStateException if this state does not have a constant value.
 */
@Stable
public fun RemoteTextUnit.toConstantTextUnit(): TextUnit =
    when (type) {
        RemoteTextUnitType.Sp -> constantValue.sp
    }

/**
 * Converts this [RemoteTextUnit] to a [TextUnit] if it has a constant value, or `null` otherwise.
 *
 * @return the constant [TextUnit] value of this [RemoteTextUnit], or `null` if it is dynamic
 */
@Stable
public fun RemoteTextUnit.toConstantTextUnitOrNull(): TextUnit? {
    val constValue = constantValueOrNull ?: return null
    return when (type) {
        RemoteTextUnitType.Sp -> constValue.sp
    }
}

/**
 * Extension function to convert a [TextUnit] to a [RemoteTextUnit].
 *
 * @return a [RemoteTextUnit] representing this [TextUnit]
 * @throws IllegalArgumentException if [TextUnit.type] is not [TextUnitType.Sp].
 */
@Stable
public fun TextUnit.toRemoteTextUnit(): RemoteTextUnit {
    val unitType =
        when (type) {
            TextUnitType.Sp -> RemoteTextUnitType.Sp
            else -> throw IllegalArgumentException("Unsupported TextUnitType: $type")
        }
    return RemoteTextUnit(this.value.rf, unitType)
}

/**
 * Extension function to convert a [Dp] to a [RemoteTextUnit] in Sp.
 *
 * @return a [RemoteTextUnit] in SP converted from this [Dp]
 */
@Stable
public fun Dp.toRsp(): RemoteTextUnit {
    check(isSpecified) { "Dp conversion not possible for unspecified Dp" }
    return value.rdp.toRsp()
}
