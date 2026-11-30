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

package androidx.compose.remote.creation.compose.modifier

import androidx.annotation.IntRange
import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.state.InternalRemoteStateScope
import androidx.compose.remote.creation.compose.state.MutableRemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.remote.creation.modifiers.ScrollModifier as CoreScrollModifier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.annotation.RememberInComposition
import androidx.compose.runtime.remember

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public class RemoteScrollState
@RememberInComposition
constructor(
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val positionState: MutableRemoteFloat = MutableRemoteFloat.createReserved(),
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @IntRange(from = 0) public val notches: Int = 0,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteScrollState) return false
        if (positionState != other.positionState) return false
        if (notches != other.notches) return false
        return true
    }

    override fun hashCode(): Int {
        var result = positionState.hashCode()
        result = 31 * result + notches
        return result
    }

    override fun toString(): String {
        return "RemoteScrollState(positionState=$positionState, notches=$notches)"
    }
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@RemoteComposable
@Composable
public fun rememberRemoteScrollState(@IntRange(from = 0) notches: Int = 0): RemoteScrollState {
    return remember(notches) { RemoteScrollState(notches = notches) }
}

internal data class ScrollModifier(val direction: Int, val state: RemoteScrollState) :
    RemoteModifier.Element {

    // Not used
    override fun RemoteStateScope.toRecordingModifierElement(): RecordingModifier.Element =
        with(this as InternalRemoteStateScope) {
            CoreScrollModifier(direction, state.positionState.floatId, state.notches)
        }
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteModifier.verticalScroll(state: RemoteScrollState): RemoteModifier {
    return this.then(ClipModifier()).then(ScrollModifier(CoreScrollModifier.VERTICAL, state))
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteModifier.horizontalScroll(state: RemoteScrollState): RemoteModifier {
    return this.then(ClipModifier()).then(ScrollModifier(CoreScrollModifier.HORIZONTAL, state))
}
