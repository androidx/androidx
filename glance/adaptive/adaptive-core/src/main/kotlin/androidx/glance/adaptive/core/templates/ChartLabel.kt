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

import androidx.annotation.RestrictTo

/**
 * Captions a chart summary row with [text] and an optional leading [icon].
 *
 * @property text [AdaptiveText] shown for the caption (for example, `"7 Day Avg"` or `"13,843"`)
 * @property icon optional [AdaptiveIcon] drawn before [text], or `null` when omitted. Hidden on the
 *   lock screen when [text] is redacted.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class ChartLabel(public val text: AdaptiveText, public val icon: AdaptiveIcon? = null) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ChartLabel) return false
        return text == other.text && icon == other.icon
    }

    override fun hashCode(): Int = 31 * text.hashCode() + (icon?.hashCode() ?: 0)

    override fun toString(): String = "ChartLabel(text=$text, icon=$icon)"
}
