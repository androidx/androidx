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

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class SupportingScopeTest {

    @Test
    fun build_whenEmpty_returnsEmptyList() {
        assertThat(SupportingScope.build {}).isEmpty()
    }

    @Test
    fun add_preservesMixedOrderWithoutHardCap() {
        val first = AdaptiveText("55%")
        val second = AdaptiveStatusTag("Z2")
        val third = AdaptiveText("3,118 to go", "--")
        val fourth = AdaptiveStatusTag("Peak")

        val result = SupportingScope.build {
            add(first)
            add(second)
            add(third)
            add(fourth)
        }

        assertThat(result).containsExactly(first, second, third, fourth).inOrder()
    }

    @Test
    fun add_afterBuildCompletes_throwsIllegalStateExceptionAndDoesNotMutateResult() {
        lateinit var leaked: SupportingScope
        val existing = AdaptiveText("55%")
        val result = SupportingScope.build {
            leaked = this
            add(existing)
        }

        val textError =
            assertThrows(IllegalStateException::class.java) { leaked.add(AdaptiveText("later")) }
        assertThat(textError)
            .hasMessageThat()
            .isEqualTo("SupportingScope cannot be modified after its block completes.")

        val tagError =
            assertThrows(IllegalStateException::class.java) { leaked.add(AdaptiveStatusTag("Z2")) }
        assertThat(tagError)
            .hasMessageThat()
            .isEqualTo("SupportingScope cannot be modified after its block completes.")

        assertThat(result).containsExactly(existing)
    }

    @Test
    fun add_afterBlockThrows_throwsIllegalStateException() {
        lateinit var leaked: SupportingScope
        assertThrows(IllegalArgumentException::class.java) {
            SupportingScope.build {
                leaked = this
                add(AdaptiveText("partial"))
                throw IllegalArgumentException("boom")
            }
        }

        val textError =
            assertThrows(IllegalStateException::class.java) { leaked.add(AdaptiveText("later")) }
        assertThat(textError)
            .hasMessageThat()
            .isEqualTo("SupportingScope cannot be modified after its block completes.")

        val tagError =
            assertThrows(IllegalStateException::class.java) { leaked.add(AdaptiveStatusTag("Z2")) }
        assertThat(tagError)
            .hasMessageThat()
            .isEqualTo("SupportingScope cannot be modified after its block completes.")
    }
}
