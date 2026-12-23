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

package androidx.a2ui.engine.processor

import androidx.a2ui.model.protocol.A2uiAgentFunctionResponseMessage
import androidx.a2ui.model.protocol.A2uiCallRendererFunctionMessage
import androidx.a2ui.model.protocol.A2uiUpdateDataModelMessage
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import org.junit.Test

class A2uiEngineExternalMessageTest {
    @Test
    fun dataModelUpdate_mismatchedDestination_throwsIllegalArgumentException() {
        val update = A2uiUpdateDataModelMessage("cart", "/total", 42)

        assertFailsWith<IllegalArgumentException> {
            A2uiEngineExternalMessage(update, surfaceId = "profile")
        }
    }

    @Test
    fun rendererFunctionCall_mismatchedDestination_throwsIllegalArgumentException() {
        val call =
            A2uiCallRendererFunctionMessage("call", "catalog", "getTotal", surfaceId = "cart")

        assertFailsWith<IllegalArgumentException> {
            A2uiEngineExternalMessage(call, surfaceId = "profile")
        }
    }

    @Test
    fun agentFunctionResponse_noExplicitSurfaceId_usesResolvedDestination() {
        val response = A2uiAgentFunctionResponseMessage("call", value = 42)

        val routed = A2uiEngineExternalMessage(response, surfaceId = "cart")

        assertThat(routed.surfaceId).isEqualTo("cart")
        assertThat(routed.message).isSameInstanceAs(response)
    }
}
