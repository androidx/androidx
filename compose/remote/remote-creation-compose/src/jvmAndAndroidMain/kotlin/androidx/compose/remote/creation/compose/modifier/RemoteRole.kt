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
import androidx.compose.remote.core.semantics.AccessibleComponent
import androidx.compose.runtime.Immutable

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Immutable
@JvmInline
public value class RemoteRole internal constructor(internal val value: Int) {
    internal fun toAccessibleRole(): AccessibleComponent.Role =
        when (this) {
            Button -> AccessibleComponent.Role.BUTTON
            Checkbox -> AccessibleComponent.Role.CHECKBOX
            Switch -> AccessibleComponent.Role.SWITCH
            RadioButton -> AccessibleComponent.Role.RADIO_BUTTON
            Tab -> AccessibleComponent.Role.TAB
            Image -> AccessibleComponent.Role.IMAGE
            DropdownList -> AccessibleComponent.Role.DROPDOWN_LIST
            ValuePicker -> AccessibleComponent.Role.PICKER
            Carousel -> AccessibleComponent.Role.CAROUSEL
            else -> AccessibleComponent.Role.UNKNOWN
        }

    override fun toString(): String =
        when (this) {
            Button -> "Button"
            Checkbox -> "Checkbox"
            Switch -> "Switch"
            RadioButton -> "RadioButton"
            Tab -> "Tab"
            Image -> "Image"
            DropdownList -> "DropdownList"
            ValuePicker -> "ValuePicker"
            Carousel -> "Carousel"
            else -> "Unknown"
        }

    public companion object {
        public val Button: RemoteRole = RemoteRole(0)

        public val Checkbox: RemoteRole = RemoteRole(1)

        public val Switch: RemoteRole = RemoteRole(2)

        public val RadioButton: RemoteRole = RemoteRole(3)

        public val Tab: RemoteRole = RemoteRole(4)

        public val Image: RemoteRole = RemoteRole(5)

        public val DropdownList: RemoteRole = RemoteRole(6)

        public val ValuePicker: RemoteRole = RemoteRole(7)

        public val Carousel: RemoteRole = RemoteRole(8)
    }
}
