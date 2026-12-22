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

package androidx.a2ui.model.protocol

/**
 * Dynamic validation result object returned by a validation condition function or data binding.
 *
 * @property isValid Whether the validation check passed.
 * @property message Optional human-readable error, warning, or informational message to display.
 * @property code Optional machine-readable error code (for example, `"OUT_OF_RANGE"`).
 * @property severity Severity of a failed check, or `null` if unspecified. The renderer treats a
 *   failed check without a severity as [Severity.ERROR] and ignores severity when [isValid] is
 *   `true`.
 */
public class A2uiValidationResult
@JvmOverloads
public constructor(
    public val isValid: Boolean,
    public val message: String? = null,
    public val code: String? = null,
    public val severity: Severity? = null,
) {
    /**
     * Severity level of a failed [A2uiValidationResult].
     *
     * @property value Protocol wire string for this severity level (for example, `"error"`).
     */
    public class Severity private constructor(public val value: String) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Severity) return false
            return value == other.value
        }

        override fun hashCode(): Int = value.hashCode()

        override fun toString(): String = "Severity(value=$value)"

        public companion object {
            /** The check failed and blocks the user from proceeding. */
            @JvmField public val ERROR: Severity = Severity("error")

            /** The check raised a concern that does not block the user from proceeding. */
            @JvmField public val WARNING: Severity = Severity("warning")

            /** The check produced an informational note that does not block the user. */
            @JvmField public val INFO: Severity = Severity("info")
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is A2uiValidationResult) return false
        return (isValid == other.isValid) &&
            (message == other.message) &&
            (code == other.code) &&
            (severity == other.severity)
    }

    override fun hashCode(): Int {
        var result = isValid.hashCode()
        result = (31 * result) + (message?.hashCode() ?: 0)
        result = (31 * result) + (code?.hashCode() ?: 0)
        result = (31 * result) + (severity?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String {
        return "A2uiValidationResult(isValid=$isValid, message=$message, code=$code, " +
            "severity=$severity)"
    }
}
