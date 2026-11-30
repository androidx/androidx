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

@file:JvmName("RemoteColorComposeKt")

package androidx.compose.remote.creation.compose.state

import androidx.annotation.ColorRes
import androidx.annotation.RestrictTo
import androidx.compose.runtime.Stable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteColor(color: Color): RemoteColor = RemoteColor(color.toArgb())

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteColor.Companion.createThemedRemoteColor(
    @ColorRes lightColorRes: Int,
    @ColorRes darkColorRes: Int,
    lightFallback: Color,
    darkFallback: Color,
): RemoteColor =
    createThemedRemoteColor(
        lightColorRes = lightColorRes,
        darkColorRes = darkColorRes,
        lightFallback = lightFallback.toArgb(),
        darkFallback = darkFallback.toArgb(),
    )

@get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public val Color.rc: RemoteColor
    get() = RemoteColor(this.toArgb())

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteColor.toConstantColor(): Color = Color(constantValue)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteColor.toConstantColorOrNull(): Color? = constantValueOrNull?.let { Color(it) }
