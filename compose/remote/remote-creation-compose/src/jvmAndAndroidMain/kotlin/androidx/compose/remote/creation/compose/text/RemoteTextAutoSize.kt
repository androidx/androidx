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

package androidx.compose.remote.creation.compose.text

import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.state.RemoteTextUnit
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable

/**
 * Configures automatic font sizing for [androidx.compose.remote.creation.compose.layout.RemoteText]
 * to fit layout bounds.
 *
 * Use [Bounded] to scale text within minimum and maximum font size bounds.
 *
 * @sample androidx.compose.remote.creation.compose.samples.RemoteTextAutoSizeSample
 */
@Immutable
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public sealed interface RemoteTextAutoSize {
    public companion object {
        /**
         * Scales text to the largest font size between [minFontSize] and [maxFontSize] that fits.
         *
         * Bounds are converted to pixels using the active
         * [androidx.compose.remote.creation.compose.capture.RemoteDensity]. Resolved pixel bounds
         * must be greater than `0` and at most `4000` px.
         *
         * Because current players require constant pixel bounds for autosize, non-constant density
         * or font scale components fall back to creation-time display metrics during conversion.
         * Non-constant [minFontSize] or [maxFontSize] expressions that cannot be resolved to
         * constants fail when rendering the document.
         *
         * @sample androidx.compose.remote.creation.compose.samples.RemoteTextAutoSizeSample
         * @param minFontSize smallest allowed font size. Defaults to
         *   [RemoteTextAutoSizeDefaults.MinFontSize]. When constant, must be finite, greater than
         *   `0`, and not exceed [maxFontSize]
         * @param maxFontSize largest allowed font size. Defaults to
         *   [RemoteTextAutoSizeDefaults.MaxFontSize]. When constant, must be finite, greater than
         *   `0`, and not less than [minFontSize]
         * @return a [RemoteTextAutoSize] configured with the given font size bounds
         */
        @Stable
        public fun Bounded(
            minFontSize: RemoteTextUnit = RemoteTextAutoSizeDefaults.MinFontSize,
            maxFontSize: RemoteTextUnit = RemoteTextAutoSizeDefaults.MaxFontSize,
        ): RemoteTextAutoSize = BoundedRemoteTextAutoSize(minFontSize, maxFontSize)
    }
}

/** Contains default values used by [RemoteTextAutoSize]. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public object RemoteTextAutoSizeDefaults {
    /** The default minimum font size for [RemoteTextAutoSize.Bounded] (`12.sp`). */
    public val MinFontSize: RemoteTextUnit = 12.rsp

    /** The default maximum font size for [RemoteTextAutoSize.Bounded] (`112.sp`). */
    public val MaxFontSize: RemoteTextUnit = 112.rsp
}

@Immutable
internal class BoundedRemoteTextAutoSize(
    val minFontSize: RemoteTextUnit,
    val maxFontSize: RemoteTextUnit,
) : RemoteTextAutoSize {
    init {
        val min = minFontSize.constantValueOrNull
        val max = maxFontSize.constantValueOrNull
        require(min == null || (min.isFinite() && min > 0f)) {
            "minFontSize must be finite and positive, was $minFontSize"
        }
        require(max == null || (max.isFinite() && max > 0f)) {
            "maxFontSize must be finite and positive, was $maxFontSize"
        }
        require(min == null || max == null || min <= max) {
            "minFontSize ($minFontSize) must not exceed maxFontSize ($maxFontSize)"
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BoundedRemoteTextAutoSize) return false
        return minFontSize == other.minFontSize && maxFontSize == other.maxFontSize
    }

    override fun hashCode(): Int {
        var result = minFontSize.hashCode()
        result = 31 * result + maxFontSize.hashCode()
        return result
    }

    override fun toString(): String =
        "RemoteTextAutoSize.Bounded(minFontSize=$minFontSize, maxFontSize=$maxFontSize)"
}
