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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.annotation.RememberInComposition
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap

/**
 * Creates a [RemoteImageBitmap] instance from a [ImageBitmap] value.
 *
 * @param value The [ImageBitmap] value.
 * @return A [RemoteImageBitmap] representing the provided bitmap.
 * @throws UnsupportedOperationException if [value] is not backed by an `android.graphics.Bitmap`.
 */
@Stable
public fun RemoteImageBitmap(value: ImageBitmap): RemoteImageBitmap =
    RemoteImageBitmap(
        constantValueOrNull = value,
        cacheKey = RemoteConstantCacheKey(value),
        declaredWidth = value.width,
        declaredHeight = value.height,
        idProvider = { creationState -> creationState.document.addBitmap(value.asAndroidBitmap()) },
    )

/**
 * Creates a named [RemoteImageBitmap] with an initial value.
 *
 * Named remote bitmaps can be updated dynamically at playback time by the remote player.
 *
 * @param name A unique name to identify this state within its [domain].
 * @param defaultValue The initial [ImageBitmap] value for the named remote bitmap.
 * @param domain The domain for the named state. Defaults to [RemoteValue.Domain.User].
 * @return A [RemoteImageBitmap] representing the named bitmap.
 */
public fun RemoteImageBitmap.Companion.createNamedRemoteImageBitmap(
    name: String,
    defaultValue: ImageBitmap,
    domain: RemoteValue.Domain = RemoteValue.Domain.User,
): RemoteImageBitmap =
    RemoteImageBitmap(
        constantValueOrNull = null,
        cacheKey = RemoteNamedCacheKey(domain, name),
        declaredWidth = defaultValue.width,
        declaredHeight = defaultValue.height,
    ) { creationState ->
        creationState.document.addNamedBitmap(domain.prefixed(name), defaultValue.asAndroidBitmap())
    }

/**
 * Remembers a named [RemoteImageBitmap] initialized with [defaultValue].
 *
 * @param name A unique name to identify this state within its [domain].
 * @param defaultValue The initial [ImageBitmap] value for the named remote bitmap.
 * @param domain The domain for the named state. Defaults to [RemoteValue.Domain.User].
 * @return A [RemoteImageBitmap] bound to the named bitmap state.
 */
@RemoteComposable
@Composable
public fun rememberNamedRemoteImageBitmap(
    name: String,
    defaultValue: ImageBitmap,
    domain: RemoteValue.Domain = RemoteValue.Domain.User,
): RemoteImageBitmap {
    return remember(name, defaultValue, domain) {
        RemoteImageBitmap.createNamedRemoteImageBitmap(name, defaultValue, domain)
    }
}

/**
 * Creates a [MutableRemoteImageBitmap] with an [initialValue].
 *
 * @param initialValue The initial [ImageBitmap] value.
 * @return a [MutableRemoteImageBitmap] initialized with [initialValue]
 */
@RememberInComposition
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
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

/**
 * Factory for mutable remote bitmap state.
 *
 * @param initialValue The initial [ImageBitmap] value.
 * @return A [MutableRemoteImageBitmap] instance that will be remembered across recompositions.
 */
@RemoteComposable
@Composable
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun rememberMutableRemoteImageBitmap(initialValue: ImageBitmap): MutableRemoteImageBitmap {
    return remember { MutableRemoteImageBitmap(initialValue) }
}

/**
 * Returns the constant [ImageBitmap] value of this [RemoteImageBitmap], or `null` if it is not a
 * constant [ImageBitmap].
 */
@Stable
public fun RemoteImageBitmap.toConstantImageBitmapOrNull(): ImageBitmap? =
    constantValueOrNull as? ImageBitmap

/**
 * Returns the constant [ImageBitmap] value of this [RemoteImageBitmap].
 *
 * @throws IllegalStateException if this [RemoteImageBitmap] is not a constant [ImageBitmap].
 */
@Stable
public fun RemoteImageBitmap.toConstantImageBitmap(): ImageBitmap =
    checkNotNull(toConstantImageBitmapOrNull()) {
        "RemoteImageBitmap is not a constant ImageBitmap"
    }
