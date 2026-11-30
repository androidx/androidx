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
import androidx.compose.remote.creation.compose.layout.RemoteCanvas
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteComposeNode
import androidx.compose.remote.creation.compose.state.RemoteBoolean.Companion.createNamedRemoteBoolean
import androidx.compose.remote.creation.compose.state.RemoteFloat.Companion.createNamedRemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteInt.Companion.createNamedRemoteInt
import androidx.compose.remote.creation.compose.state.RemoteLong.Companion.createNamedRemoteLong
import androidx.compose.remote.creation.compose.state.RemoteString.Companion.createNamedRemoteString
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlin.enums.EnumEntries
import kotlin.enums.enumEntries

// ==============================================================================================
// RemoteBoolean Composables
// ==============================================================================================

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Composable
@RemoteComposable
public fun rememberNamedRemoteBoolean(
    name: String,
    defaultValue: Boolean,
    domain: RemoteValue.Domain = RemoteValue.Domain.User,
): RemoteBoolean {
    return remember(name, domain) { createNamedRemoteBoolean(name, defaultValue, domain) }
}

// ==============================================================================================
// RemoteString Composables
// ==============================================================================================

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@RemoteComposable
@Composable
public fun rememberNamedRemoteString(
    name: String,
    defaultValue: String,
    domain: RemoteValue.Domain = RemoteValue.Domain.User,
): RemoteString {
    return remember(name, domain) { createNamedRemoteString(name, defaultValue, domain) }
}

// ==============================================================================================
// RemoteLong Composables
// ==============================================================================================

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@RemoteComposable
@Composable
public fun rememberNamedRemoteLong(
    name: String,
    defaultValue: Long,
    domain: RemoteValue.Domain = RemoteValue.Domain.User,
): RemoteLong {
    return remember(name, domain) { createNamedRemoteLong(name, defaultValue, domain) }
}

// ==============================================================================================
// RemoteEnum Composables
// ==============================================================================================

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Composable
@RemoteComposable
public inline fun <reified T : Enum<T>> rememberNamedRemoteEnum(
    name: String,
    defaultValue: T,
    domain: RemoteValue.Domain = RemoteValue.Domain.User,
): RemoteEnum<T> {
    return rememberNamedRemoteEnum(name, defaultValue, enumEntries(), domain)
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Composable
@RemoteComposable
public fun <T : Enum<T>> rememberNamedRemoteEnum(
    name: String,
    defaultValue: T,
    enumEntries: EnumEntries<T>,
    domain: RemoteValue.Domain = RemoteValue.Domain.User,
): RemoteEnum<T> {
    return remember(name, domain) {
        RemoteEnum(createNamedRemoteInt(name, defaultValue.ordinal, domain), enumEntries)
    }
}

// ==============================================================================================
// RemoteFloat Composables
// ==============================================================================================

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Composable
@RemoteComposable
public fun rememberNamedRemoteFloat(
    name: String,
    defaultValue: RemoteFloat,
    domain: RemoteValue.Domain = RemoteValue.Domain.User,
): RemoteFloat {
    return remember(name, domain) { createNamedRemoteFloat(name, defaultValue, domain) }
}

// ==============================================================================================
// RemoteColor Composables
// ==============================================================================================

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Composable
@RemoteComposable
public fun rememberNamedRemoteColor(
    name: String,
    defaultValue: RemoteColor,
    domain: RemoteValue.Domain = RemoteValue.Domain.User,
): RemoteColor =
    remember(name, domain) { RemoteColor.createNamedRemoteColor(name, defaultValue, domain) }

// ==============================================================================================
// RemoteDp Composables
// ==============================================================================================

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Composable
@RemoteComposable
public fun rememberNamedRemoteDp(
    name: String,
    defaultValue: RemoteDp,
    domain: RemoteValue.Domain = RemoteValue.Domain.User,
): RemoteDp {
    return remember(name, domain) { RemoteDp.createNamedRemoteDp(name, domain) { defaultValue } }
}

// ==============================================================================================
// RemoteImageBitmap Composables
// ==============================================================================================

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@RemoteComposable
@Composable
public fun rememberRemoteImageBitmap(url: String): RemoteImageBitmap {
    return remember(url) { RemoteImageBitmap(url) }
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@RemoteComposable
@Composable
public fun rememberNamedRemoteImageBitmap(
    name: String,
    url: String,
    domain: RemoteValue.Domain = RemoteValue.Domain.User,
): RemoteImageBitmap {
    return remember(name, domain) {
        RemoteImageBitmap.createNamedRemoteImageBitmap(name, url, domain)
    }
}

// ==============================================================================================
// RemoteInt Composables
// ==============================================================================================

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Composable
@RemoteComposable
public fun rememberNamedRemoteInt(
    name: String,
    defaultValue: Int,
    domain: RemoteValue.Domain = RemoteValue.Domain.User,
): RemoteInt {
    return remember(name, domain) { createNamedRemoteInt(name, defaultValue, domain) }
}

// ==============================================================================================
// RemoteValue Hoisting Composables
// ==============================================================================================

internal class RemoteHoistNode : RemoteComposeNode() {
    var states: Array<out RemoteValue<*>> = emptyArray()

    override val supportsComponentToken: Boolean
        get() = false

    override fun render(creationState: RemoteComposeCreationState, remoteCanvas: RemoteCanvas) {
        for (state in states) {
            creationState.getId(state)
        }
    }
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@RemoteComposable
@Composable
public fun Hoist(vararg values: RemoteValue<*>) {
    RemoteComposeNode(factory = ::RemoteHoistNode, update = { set(values) { this.states = it } })
}
