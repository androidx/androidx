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
import androidx.compose.remote.core.Limits
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.remote.creation.modifiers.PropertyBundleModifier as CorePropertyBundleModifier
import androidx.compose.remote.creation.modifiers.RecordingModifier

internal class PropertyBundleModifier(propertyIds: IntArray, values: IntArray) :
    RemoteModifier.Element {

    private val propertyIds: IntArray
    private val values: IntArray

    init {
        require(propertyIds.size == values.size) {
            "Parallel arrays must have identical lengths: " +
                "propertyIds=${propertyIds.size}, values=${values.size}"
        }
        require(propertyIds.size <= Limits.MAX_PROPERTY_BUNDLE_ENTRIES) {
            "Too many property bundle entries: " +
                "${propertyIds.size} > ${Limits.MAX_PROPERTY_BUNDLE_ENTRIES}"
        }
        this.propertyIds = propertyIds.copyOf()
        this.values = values.copyOf()
    }

    override fun RemoteStateScope.toRecordingModifierElement(): RecordingModifier.Element =
        // TODO(b/594678476): Expose bundleId and parentBundleId instead of passing -1.
        CorePropertyBundleModifier(
            /* bundleId = */ -1,
            /* parentBundleId = */ -1,
            propertyIds,
            values,
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PropertyBundleModifier) return false
        return propertyIds.contentEquals(other.propertyIds) && values.contentEquals(other.values)
    }

    override fun hashCode(): Int {
        var result = propertyIds.contentHashCode()
        result = 31 * result + values.contentHashCode()
        return result
    }

    override fun toString(): String =
        "PropertyBundleModifier(" +
            "propertyIds=${propertyIds.contentToString()}, " +
            "values=${values.contentToString()}" +
            ")"
}

/**
 * Attaches a property bundle modifier to the component, mirroring
 * [RecordingModifier.propertyBundle].
 *
 * * Note: If multiple `propertyBundle` modifiers are chained on the same component, all operations
 *   are emitted in order and the last (innermost) one wins as the component's attached property
 *   bundle during inflation (entries are not merged).
 * * Note: `propertyIds` and `values` are parallel arrays copied defensively on creation; if
 *   `propertyIds` contains duplicate entries, the last value for that key wins during inflation.
 *   `propertyIds` has no reserved sentinel values.
 *
 * @param propertyIds parallel array of property identifiers
 * @param values parallel array of property values
 * @return a [RemoteModifier] that attaches the property bundle to the component
 * @throws IllegalArgumentException if [propertyIds] and [values] differ in length or exceed
 *   [Limits.MAX_PROPERTY_BUNDLE_ENTRIES]
 */
// TODO(b/594678476): Expose bundleId and parentBundleId parameters.
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteModifier.propertyBundle(
    propertyIds: IntArray,
    values: IntArray,
): RemoteModifier = then(PropertyBundleModifier(propertyIds, values))
