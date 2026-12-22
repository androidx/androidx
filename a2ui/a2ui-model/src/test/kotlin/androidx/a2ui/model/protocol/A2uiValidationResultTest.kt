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

import com.google.common.testing.EqualsTester
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class A2uiValidationResultTest {

    @Test
    fun constructor_onlyRequiredArgument_usesDefaults() {
        val result = A2uiValidationResult(isValid = true)

        assertThat(result.isValid).isTrue()
        assertThat(result.message).isNull()
        assertThat(result.code).isNull()
        assertThat(result.severity).isNull()
    }

    @Test
    fun constructor_allArguments_storesProperties() {
        val result =
            A2uiValidationResult(
                isValid = false,
                message = "Must be at least 3 characters",
                code = "TOO_SHORT",
                severity = A2uiValidationResult.Severity.WARNING,
            )

        assertThat(result.isValid).isFalse()
        assertThat(result.message).isEqualTo("Must be at least 3 characters")
        assertThat(result.code).isEqualTo("TOO_SHORT")
        assertThat(result.severity).isEqualTo(A2uiValidationResult.Severity.WARNING)
    }

    @Test
    fun severity_values_matchProtocolStrings() {
        assertThat(A2uiValidationResult.Severity.ERROR.value).isEqualTo("error")
        assertThat(A2uiValidationResult.Severity.WARNING.value).isEqualTo("warning")
        assertThat(A2uiValidationResult.Severity.INFO.value).isEqualTo("info")
    }

    @Test
    fun severity_equalsAndHashCode_contracts() {
        EqualsTester()
            .addEqualityGroup(A2uiValidationResult.Severity.ERROR)
            .addEqualityGroup(A2uiValidationResult.Severity.WARNING)
            .addEqualityGroup(A2uiValidationResult.Severity.INFO)
            .testEquals()
    }

    @Test
    fun severity_toString_returnsExpectedFormat() {
        assertThat(A2uiValidationResult.Severity.WARNING.toString())
            .isEqualTo("Severity(value=warning)")
    }

    @Test
    fun equalsAndHashCode_contracts() {
        EqualsTester()
            .addEqualityGroup(
                A2uiValidationResult(
                    isValid = false,
                    message = "Invalid",
                    code = "ERR",
                    severity = A2uiValidationResult.Severity.ERROR,
                ),
                A2uiValidationResult(
                    isValid = false,
                    message = "Invalid",
                    code = "ERR",
                    severity = A2uiValidationResult.Severity.ERROR,
                ),
            )
            .addEqualityGroup(
                A2uiValidationResult(
                    isValid = true,
                    message = "Invalid",
                    code = "ERR",
                    severity = A2uiValidationResult.Severity.ERROR,
                )
            )
            .addEqualityGroup(
                A2uiValidationResult(
                    isValid = false,
                    message = "Other",
                    code = "ERR",
                    severity = A2uiValidationResult.Severity.ERROR,
                )
            )
            .addEqualityGroup(
                A2uiValidationResult(
                    isValid = false,
                    message = "Invalid",
                    code = "OTHER",
                    severity = A2uiValidationResult.Severity.ERROR,
                )
            )
            .addEqualityGroup(
                A2uiValidationResult(
                    isValid = false,
                    message = "Invalid",
                    code = "ERR",
                    severity = A2uiValidationResult.Severity.WARNING,
                )
            )
            .addEqualityGroup(
                A2uiValidationResult(isValid = false, message = "Invalid", code = "ERR")
            )
            .addEqualityGroup(A2uiValidationResult(isValid = false))
            .testEquals()
    }

    @Test
    fun toString_returnsExpectedFormat() {
        val result =
            A2uiValidationResult(
                isValid = false,
                message = "Invalid",
                code = "ERR",
                severity = A2uiValidationResult.Severity.INFO,
            )

        assertThat(result.toString())
            .isEqualTo(
                "A2uiValidationResult(isValid=false, message=Invalid, code=ERR, " +
                    "severity=Severity(value=info))"
            )
    }

    @Test
    fun toString_severityNotSpecified_printsNull() {
        val result = A2uiValidationResult(isValid = true)

        assertThat(result.toString())
            .isEqualTo("A2uiValidationResult(isValid=true, message=null, code=null, severity=null)")
    }
}
