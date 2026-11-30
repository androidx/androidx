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

@file:JvmName("RemoteImageBitmapComposeKt")

package androidx.compose.remote.creation.compose.state

import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.annotation.RememberInComposition
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteImageBitmap(value: ImageBitmap): RemoteImageBitmap =
    MutableRemoteImageBitmap(
        constantValueOrNull = value,
        cacheKey = RemoteConstantCacheKey(value),
        declaredWidth = value.width,
        declaredHeight = value.height,
        idProvider = { creationState -> creationState.document.addBitmap(value.asAndroidBitmap()) },
    )

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@RememberInComposition
public fun RemoteImageBitmap.Companion.createNamedRemoteImageBitmap(
    name: String,
    defaultValue: ImageBitmap,
    domain: RemoteValue.Domain = RemoteValue.Domain.User,
): RemoteImageBitmap =
    MutableRemoteImageBitmap(
        constantValueOrNull = null,
        cacheKey = RemoteNamedCacheKey(domain, name),
        declaredWidth = defaultValue.width,
        declaredHeight = defaultValue.height,
    ) { creationState ->
        creationState.document.addNamedBitmap(domain.prefixed(name), defaultValue.asAndroidBitmap())
    }

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@RememberInComposition
public fun MutableRemoteImageBitmap(initialValue: ImageBitmap): MutableRemoteImageBitmap =
    MutableRemoteImageBitmap(
        constantValueOrNull = initialValue,
        cacheKey = RemoteStateInstanceKey(),
        declaredWidth = initialValue.width,
        declaredHeight = initialValue.height,
        idProvider = { creationState ->
            creationState.document.addBitmap(initialValue.asAndroidBitmap())
        },
    )

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@RemoteComposable
@Composable
public fun rememberMutableRemoteImageBitmap(initialValue: ImageBitmap): MutableRemoteImageBitmap {
    return remember { MutableRemoteImageBitmap(initialValue) }
}

@get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public val ImageBitmap.rb: RemoteImageBitmap
    get() = asRemoteImageBitmap()

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun ImageBitmap.asRemoteImageBitmap(): RemoteImageBitmap = RemoteImageBitmap(this)

@get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public val RemoteImageBitmap.imageBitmap: ImageBitmap?
    get() = constantValueOrNull as? ImageBitmap
