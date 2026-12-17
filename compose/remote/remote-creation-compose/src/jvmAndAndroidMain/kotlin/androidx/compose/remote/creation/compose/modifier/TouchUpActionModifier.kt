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

import androidx.compose.remote.creation.compose.action.RemoteAction
import androidx.compose.remote.creation.compose.action.toCreationAction
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.remote.creation.modifiers.TouchActionModifier
import androidx.compose.runtime.Stable

internal data class TouchUpActionModifier(public val action: RemoteAction) :
    RemoteModifier.Element {
    override fun RemoteStateScope.toRecordingModifierElement(): RecordingModifier.Element {
        return TouchActionModifier(
            TouchActionModifier.UP,
            listOf(toCreationAction(action)),
        )
    }
}

/**
 * Performs [action] when a touch up event occurs on the element.
 *
 * @param action The [RemoteAction] to perform on touch up.
 * @return a [RemoteModifier] that runs [action] on touch up
 */
@Stable
public fun RemoteModifier.onTouchUp(action: RemoteAction): RemoteModifier =
    then(TouchUpActionModifier(action))
