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

package androidx.compose.remote.creation.compose.layout

import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.action.RemoteAction
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.drawWithContent
import androidx.compose.remote.creation.compose.state.InternalRemoteStateScope
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.remote.creation.compose.state.resolveComponentToken
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember

internal val LocalRemoteComponentToken: ProvidableCompositionLocal<RemoteComponentToken?> =
    compositionLocalOf {
        null
    }

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Composable
@RemoteComposable
public fun remoteComponent(): RemoteComponent {
    val token =
        checkNotNull(LocalRemoteComponentToken.current) {
            "remoteComponent() must be called inside a RemoteCompose layout component."
        }
    return remember(token) { RemoteComponent(token) }
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteStateScope.remoteComponent(): RemoteComponent {
    val token = resolveComponentToken()
    return if (token != null) RemoteComponent(token)
    else RemoteComponent(this as InternalRemoteStateScope)
}
