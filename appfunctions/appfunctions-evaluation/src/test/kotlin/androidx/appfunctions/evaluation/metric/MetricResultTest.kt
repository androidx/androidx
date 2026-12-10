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

package androidx.appfunctions.evaluation.metric

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MetricResultTest {

    // Pass

    @Test
    fun passEquals_anotherPass_isEqualWithSameHashCode() {
        val result = MetricResult.Pass()
        val same = MetricResult.Pass()

        assertThat(result).isEqualTo(same)
        assertThat(result.hashCode()).isEqualTo(same.hashCode())
    }

    @Test
    fun passToString_isClassName() {
        assertThat(MetricResult.Pass().toString()).isEqualTo("Pass()")
    }

    // Fail

    @Test
    fun failConstructor_givenReason_isExposedAsProperty() {
        val result = MetricResult.Fail(reason = "Expected (createNote).")

        assertThat(result.reason).isEqualTo("Expected (createNote).")
    }

    @Test
    fun failConstructor_withoutReason_hasNullReason() {
        val result = MetricResult.Fail()

        assertThat(result.reason).isNull()
    }

    @Test
    fun failEquals_sameReason_isEqualWithSameHashCode() {
        val result = MetricResult.Fail("no")
        val same = MetricResult.Fail("no")

        assertThat(result).isEqualTo(same)
        assertThat(result.hashCode()).isEqualTo(same.hashCode())
    }

    @Test
    fun failEquals_withoutReason_isEqualWithSameHashCode() {
        val result = MetricResult.Fail()
        val same = MetricResult.Fail()

        assertThat(result).isEqualTo(same)
        assertThat(result.hashCode()).isEqualTo(same.hashCode())
    }

    @Test
    fun failEquals_differentReason_isNotEqual() {
        assertThat(MetricResult.Fail("no")).isNotEqualTo(MetricResult.Fail("nope"))
        assertThat(MetricResult.Fail("no")).isNotEqualTo(MetricResult.Fail())
    }

    @Test
    fun failEquals_pass_isNotEqual() {
        assertThat(MetricResult.Fail("ok")).isNotEqualTo(MetricResult.Pass())
        assertThat(MetricResult.Pass()).isNotEqualTo(MetricResult.Fail("ok"))
    }

    @Test
    fun failToString_showsReason() {
        assertThat(MetricResult.Fail("no").toString()).isEqualTo("Fail(reason='no')")
    }

    @Test
    fun failToString_withoutReason_showsNull() {
        assertThat(MetricResult.Fail().toString()).isEqualTo("Fail(reason=null)")
    }

    // Error

    @Test
    fun errorConstructor_givenMessage_isExposedAsProperty() {
        val result = MetricResult.Error("HTTP 503")

        assertThat(result.errorMessage).isEqualTo("HTTP 503")
    }

    @Test
    fun errorEquals_sameMessage_isEqualWithSameHashCode() {
        val result = MetricResult.Error("HTTP 503")
        val same = MetricResult.Error("HTTP 503")

        assertThat(result).isEqualTo(same)
        assertThat(result.hashCode()).isEqualTo(same.hashCode())
    }

    @Test
    fun errorEquals_differentMessage_isNotEqual() {
        assertThat(MetricResult.Error("HTTP 503")).isNotEqualTo(MetricResult.Error("HTTP 500"))
    }

    @Test
    fun errorEquals_failWithSameText_isNotEqual() {
        assertThat(MetricResult.Error("no")).isNotEqualTo(MetricResult.Fail("no"))
        assertThat(MetricResult.Fail("no")).isNotEqualTo(MetricResult.Error("no"))
    }

    @Test
    fun errorToString_showsErrorMessage() {
        assertThat(MetricResult.Error("HTTP 503").toString())
            .isEqualTo("Error(errorMessage='HTTP 503')")
    }

    @Test
    fun equals_valueOfAnotherType_isNotEqual() {
        assertThat(MetricResult.Pass()).isNotEqualTo("Pass()")
    }
}
