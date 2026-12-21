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

package androidx.glance.adaptive.core.templates

import androidx.annotation.FloatRange
import androidx.annotation.RestrictTo

/**
 * Shows determinate progress as a ring with an optional centered [icon].
 *
 * Accepts finite values greater than `1.0f` to preserve over-goal progress (for example, `1.25f`).
 * Normalizes negative zero (`-0.0f`) to `0.0f`.
 *
 * @param progress finite non-negative progress fraction, where `1.0f` marks completion
 * @property icon optional centered decorative [AdaptiveIcon] tinted with the active surface's
 *   accent color
 * @throws IllegalArgumentException if [progress] is negative or not finite
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class ProgressRing(
    @FloatRange(from = 0.0, toInclusive = false) progress: Float,
    public val icon: AdaptiveIcon? = null,
) : AdaptiveVisual() {
    /** Finite non-negative progress fraction, where `1.0f` marks completion. */
    @get:FloatRange(from = 0.0, toInclusive = false)
    public val progress: Float = if (progress == 0f) 0f else progress

    init {
        require(progress.isFinite() && progress >= 0f) {
            "Progress must be finite and non-negative, was $progress."
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ProgressRing) return false
        return progress.compareTo(other.progress) == 0 && icon == other.icon
    }

    override fun hashCode(): Int = 31 * progress.hashCode() + (icon?.hashCode() ?: 0)

    override fun toString(): String = "ProgressRing(progress=$progress, icon=$icon)"
}
