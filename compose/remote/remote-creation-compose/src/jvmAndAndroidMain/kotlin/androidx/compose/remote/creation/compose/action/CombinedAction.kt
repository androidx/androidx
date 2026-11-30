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

package androidx.compose.remote.creation.compose.action

import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.actions.Action as CreationAction
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.runtime.Stable

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun combinedAction(vararg actions: RemoteAction): RemoteAction = CombinedAction(*actions)

internal class CombinedAction(public vararg val actions: RemoteAction) : RemoteAction {
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public override fun RemoteStateScope.toRemoteAction(): CreationAction {
        return CreationAction { writer ->
            for (action in actions) {
                with(action) { toRemoteAction().write(writer) }
            }
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CombinedAction) return false
        return actions.contentEquals(other.actions)
    }

    override fun hashCode(): Int = actions.contentHashCode()

    override fun toString(): String = "CombinedAction(actions=${actions.contentToString()})"
}
