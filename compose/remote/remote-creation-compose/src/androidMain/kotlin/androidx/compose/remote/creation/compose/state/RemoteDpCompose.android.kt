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

@file:JvmName("RemoteDpComposeKt")

package androidx.compose.remote.creation.compose.state

import androidx.annotation.RestrictTo
import androidx.compose.runtime.Stable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteDp(value: Dp): RemoteDp = value.asRdp()

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteDp.toConstantDpOrNull(): Dp? = constantValueOrNull?.dp

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteDp.toConstantDp(): Dp = constantValue.dp

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun Dp.asRdp(): RemoteDp {
    check(isSpecified) { "Dp conversion not possible for unspecified Dp" }
    return RemoteDp(this.value.rf)
}

@get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public val Dp.rdp: RemoteDp
    get() = asRdp()
