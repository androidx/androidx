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
import androidx.compose.remote.creation.actions.ValueFloatExpressionChange
import androidx.compose.remote.creation.compose.modifier.RemoteScrollState
import androidx.compose.remote.creation.compose.state.InternalRemoteStateScope
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.runtime.Stable

internal data class ScrollByAction(
    public val scrollState: RemoteScrollState,
    public val value: RemoteFloat,
) : InternalRemoteAction() {
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    override fun RemoteStateScope.toRemoteAction(): CreationAction =
        with(this as InternalRemoteStateScope) {
            val positionState = scrollState.value
            val updatedValue = positionState + value
            ValueFloatExpressionChange(positionState.id, updatedValue.id)
        }
}

internal data class ScrollToAction(
    public val scrollState: RemoteScrollState,
    public val value: RemoteFloat,
) : InternalRemoteAction() {
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    override fun RemoteStateScope.toRemoteAction(): CreationAction =
        with(this as InternalRemoteStateScope) {
            val positionState = scrollState.value
            ValueFloatExpressionChange(positionState.id, value.id)
        }
}

/**
 * Creates an [RemoteAction] that scrolls this [RemoteScrollState] by a delta [value].
 *
 * @param value The delta in pixels to scroll by.
 * @return An [RemoteAction] representing the scroll change.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteScrollState.scrollBy(value: RemoteFloat): RemoteAction =
    ScrollByAction(this, value)

/**
 * Creates an [RemoteAction] that scrolls this [RemoteScrollState] to a target [value].
 *
 * @param value The target position in pixels to scroll to.
 * @return An [RemoteAction] representing the scroll change.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteScrollState.scrollTo(value: RemoteFloat): RemoteAction =
    ScrollToAction(this, value)
