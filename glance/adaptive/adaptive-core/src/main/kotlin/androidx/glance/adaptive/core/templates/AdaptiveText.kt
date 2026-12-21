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
 * Displays formatted text inside a template slot, with optional lock-screen redaction.
 *
 * @property text non-blank formatted text (for example, `"11,056"` or `"Steps"`)
 * @property redactedText optional non-blank text shown instead of [text] on locked or
 *   privacy-restricted surfaces, or `null` when [text] is not sensitive
 * @throws IllegalArgumentException if [text] or [redactedText] is blank
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class AdaptiveText(
    public val text: String,
    public val redactedText: String? = null,
) : AdaptiveBlock() {
    init {
        require(text.isNotBlank()) { "Text must not be blank." }
        require(redactedText == null || redactedText.isNotBlank()) {
            "Redacted text must not be blank."
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AdaptiveText) return false
        return text == other.text && redactedText == other.redactedText
    }

    override fun hashCode(): Int = 31 * text.hashCode() + (redactedText?.hashCode() ?: 0)

    override fun toString(): String = "AdaptiveText(text=$text, redactedText=$redactedText)"
}
