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

package androidx.compose.remote.creation.compose.modifier

import androidx.annotation.RestrictTo
import androidx.compose.remote.core.focus.FocusManager
import androidx.compose.remote.core.operations.layout.PropertyKeys
import androidx.compose.remote.creation.compose.focus.RemoteFocusRequester
import androidx.compose.runtime.Stable

/**
 * Configures focus properties for this component, including whether it can receive focus and custom
 * directional focus traversal targets.
 *
 * Only non-null parameters are applied; omitted parameters leave the corresponding property unset.
 *
 * @param canFocus whether this component can receive focus, or `null` to leave unset
 * @param next custom target when moving focus forward, or `null` to use default traversal
 * @param previous custom target when moving focus backward, or `null` to use default traversal
 * @param left custom target when moving focus left, or `null` to use default traversal
 * @param right custom target when moving focus right, or `null` to use default traversal
 * @param up custom target when moving focus up, or `null` to use default traversal
 * @param down custom target when moving focus down, or `null` to use default traversal
 * @return a [RemoteModifier] applying the specified focus properties to this component
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteModifier.focusProperties(
    canFocus: Boolean? = null,
    next: RemoteFocusRequester? = null,
    previous: RemoteFocusRequester? = null,
    left: RemoteFocusRequester? = null,
    right: RemoteFocusRequester? = null,
    up: RemoteFocusRequester? = null,
    down: RemoteFocusRequester? = null,
): RemoteModifier {
    var count = 0
    if (canFocus != null) count++
    if (next != null) count++
    if (previous != null) count++
    if (left != null) count++
    if (right != null) count++
    if (up != null) count++
    if (down != null) count++
    if (count == 0) return this

    val propertyIds = IntArray(count)
    val values = IntArray(count)
    var index = 0
    if (canFocus != null) {
        propertyIds[index] = PropertyKeys.CAN_FOCUS
        values[index] = if (canFocus) FocusManager.CAN_FOCUS_TRUE else FocusManager.CAN_FOCUS_FALSE
        index++
    }
    if (next != null) {
        propertyIds[index] = PropertyKeys.FOCUS_NEXT_ID
        values[index] = next.id
        index++
    }
    if (previous != null) {
        propertyIds[index] = PropertyKeys.FOCUS_PREVIOUS_ID
        values[index] = previous.id
        index++
    }
    if (left != null) {
        propertyIds[index] = PropertyKeys.FOCUS_LEFT_ID
        values[index] = left.id
        index++
    }
    if (right != null) {
        propertyIds[index] = PropertyKeys.FOCUS_RIGHT_ID
        values[index] = right.id
        index++
    }
    if (up != null) {
        propertyIds[index] = PropertyKeys.FOCUS_UP_ID
        values[index] = up.id
        index++
    }
    if (down != null) {
        propertyIds[index] = PropertyKeys.FOCUS_DOWN_ID
        values[index] = down.id
    }
    return propertyBundle(propertyIds = propertyIds, values = values)
}
