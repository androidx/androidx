/*
 * Copyright 2025 The Android Open Source Project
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
import androidx.compose.remote.creation.RemotePath
import androidx.compose.remote.creation.compose.capture.LocalRemoteComposeCreationState
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.creation.compose.capture.RemoteDensity
import androidx.compose.remote.creation.compose.capture.RemoteDensityBehavior
import androidx.compose.remote.creation.compose.capture.RemoteDocumentScope
import androidx.compose.remote.creation.compose.capture.toRemotePath
import androidx.compose.remote.creation.compose.layout.RemoteComponentToken
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteLayoutDirection
import androidx.compose.remote.creation.compose.vector.RemotePathScope
import androidx.compose.remote.document.MaybeVariableFloat
import androidx.compose.remote.document.RemoteDocumentWriter
import androidx.compose.runtime.Composable

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public sealed interface RemoteStateScope {
    public val density: RemoteDensity

    public val layoutDirection: RemoteLayoutDirection
}

internal interface InternalRemoteStateScope : RemoteStateScope, RemoteDocumentScope {
    val parentScope: RemoteStateScope

    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    override val document: RemoteDocumentWriter
        get() = (parentScope as InternalRemoteStateScope).document

    override fun resolveComponentToken(): RemoteComponentToken? =
        (parentScope as InternalRemoteStateScope).resolveComponentToken()

    val densityBehavior: RemoteDensityBehavior
        get() = (parentScope as InternalRemoteStateScope).densityBehavior

    /** Returns the ID for this state within the scope. */
    val RemoteValue<*>.id: Int
        get() = creationState.getId(this)

    /** Returns the float ID for this state within the scope. */
    val RemoteValue<*>.floatId: Float
        get() = creationState.getFloatId(this)

    /** Returns this state as a [MaybeVariableFloat] within the scope. */
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    val RemoteValue<*>.maybeVariableFloat: MaybeVariableFloat
        get() = creationState.getMaybeVariableFloat(this)

    /** Returns the long ID for this state within the scope. */
    val RemoteValue<*>.longId: Long
        get() = creationState.getLongId(this)
}

@get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public val RemoteStateScope.document: RemoteDocumentWriter
    get() = (this as InternalRemoteStateScope).document

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteStateScope.resolveComponentToken(): RemoteComponentToken? =
    (this as InternalRemoteStateScope).resolveComponentToken()

@get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public val RemoteStateScope.densityBehavior: RemoteDensityBehavior
    get() = (this as InternalRemoteStateScope).densityBehavior

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteStateScope.remotePath(fn: RemotePathScope.() -> Unit): RemotePath {
    return RemotePathScope().apply(fn).nodes.toRemotePath(creationState = this)
}

@get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public val RemoteStateScope.creationState: RemoteComposeCreationState
    get() =
        this as? RemoteComposeCreationState
            ?: (this as InternalRemoteStateScope).parentScope.creationState

@Composable
@RemoteComposable
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun <T : RemoteValue<*>> T.withGlobalScope(): T {
    with(LocalRemoteComposeCreationState.current) {
        this.document.beginGlobal()
        // Force commit to the document via RemoteStateScope cache
        this@withGlobalScope.id
        this.document.endGlobal()
    }

    return this
}
