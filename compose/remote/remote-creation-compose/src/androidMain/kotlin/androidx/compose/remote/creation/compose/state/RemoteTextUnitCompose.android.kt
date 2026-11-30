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

import androidx.annotation.RestrictTo
import androidx.compose.runtime.Stable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteTextUnit(
    value: RemoteFloat,
    textUnitType: TextUnitType,
): RemoteTextUnit =
    RemoteTextUnit(
        value,
        when (textUnitType) {
            TextUnitType.Sp -> RemoteTextUnitType.Sp
            else ->
                throw IllegalArgumentException(
                    "Only Sp is supported for RemoteTextUnit, but was $textUnitType"
                )
        },
    )

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteTextUnit.toConstantTextUnit(): TextUnit =
    when (type) {
        RemoteTextUnitType.Sp -> constantValue.sp
    }

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteTextUnit.toConstantTextUnitOrNull(): TextUnit? {
    val constValue = constantValueOrNull ?: return null
    return when (type) {
        RemoteTextUnitType.Sp -> constValue.sp
    }
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun TextUnit.asRemoteTextUnit(): RemoteTextUnit {
    val unitType =
        when (type) {
            TextUnitType.Sp -> RemoteTextUnitType.Sp
            else -> throw IllegalArgumentException("Unsupported TextUnitType: $type")
        }
    return RemoteTextUnit(this.value.rf, unitType)
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun Dp.toRsp(): RemoteTextUnit {
    check(isSpecified) { "Dp conversion not possible for unspecified Dp" }
    return value.rdp.toRsp()
}
