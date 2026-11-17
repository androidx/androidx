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

class AppFunctionCallMatchModeTest {

    @Test
    fun toString_exact_isExact() {
        val text = AppFunctionCallMatchMode.Exact.toString()

        assertThat(text).isEqualTo("Exact")
    }

    @Test
    fun toString_inOrder_isInOrder() {
        val text = AppFunctionCallMatchMode.InOrder.toString()

        assertThat(text).isEqualTo("InOrder")
    }

    @Test
    fun toString_anyOrder_isAnyOrder() {
        val text = AppFunctionCallMatchMode.AnyOrder.toString()

        assertThat(text).isEqualTo("AnyOrder")
    }

    @Test
    fun equals_differentModes_areNotEqual() {
        val modes =
            listOf(
                AppFunctionCallMatchMode.Exact,
                AppFunctionCallMatchMode.InOrder,
                AppFunctionCallMatchMode.AnyOrder,
            )

        assertThat(modes).containsNoDuplicates()
    }
}
