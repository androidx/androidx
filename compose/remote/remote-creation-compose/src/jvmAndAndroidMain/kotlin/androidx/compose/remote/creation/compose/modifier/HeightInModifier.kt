/*
 * Copyright (C) 2024 The Android Open Source Project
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

import androidx.compose.remote.creation.compose.capture.RemoteDensityBehavior
import androidx.compose.remote.creation.compose.state.InternalRemoteStateScope
import androidx.compose.remote.creation.compose.state.RemoteDp
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.remote.creation.compose.state.densityBehavior
import androidx.compose.remote.creation.modifiers.HeightInModifier as CreationHeightInModifier
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.runtime.Stable

internal data class HeightInModifier(val min: RemoteDp? = null, val max: RemoteDp? = null) :
    RemoteModifier.Element {
    init {
        val minConst = min?.constantValueOrNull
        val maxConst = max?.constantValueOrNull
        require(minConst == null || minConst >= 0f) { "min height must be non-negative" }
        if (maxConst != null) {
            val effectiveMin = minConst ?: 0f
            require(maxConst >= effectiveMin) {
                "min height ($effectiveMin) must be <= max height ($maxConst)"
            }
        }
    }

    override fun RemoteStateScope.toRecordingModifierElement(): RecordingModifier.Element =
        with(this as InternalRemoteStateScope) {
            val isPixels = densityBehavior == RemoteDensityBehavior.Pixels
            var minValue = 0f
            var maxValue = Float.MAX_VALUE
            if (min != null) {
                minValue = if (isPixels) min.toPx().floatId else min.value.floatId
            }
            if (max != null) {
                maxValue = if (isPixels) max.toPx().floatId else max.value.floatId
            }
            CreationHeightInModifier(minValue, maxValue)
        }
}

/**
 * Constrains the height of the content to be between [min] and [max].
 *
 * @param min The minimum height, or `null` for no lower bound.
 * @param max The maximum height, or `null` for no upper bound.
 * @return a [RemoteModifier] that constrains the height between [min] and [max]
 * @throws IllegalArgumentException if [min] or [max] is a negative constant, or if both are
 *   constant and [min] is greater than [max].
 */
@Stable
public fun RemoteModifier.heightIn(min: RemoteDp? = null, max: RemoteDp? = null): RemoteModifier {
    return then(HeightInModifier(min = min, max = max))
}
