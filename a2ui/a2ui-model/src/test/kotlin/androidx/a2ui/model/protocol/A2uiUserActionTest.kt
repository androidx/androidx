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

import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class A2uiUserActionTest {

    @Test
    fun eventAction_defaults_useRootPathAndNoIterationIndex() {
        val action = A2uiEventAction("s1", "c1", 100L, "e1", mapOf("k" to "v"))

        assertThat(action.userMessage).isNull()
        assertThat(action.baseDataPath).isSameInstanceAs(A2uiDataPath.ROOT)
        assertThat(action.iterationIndex).isEqualTo(A2uiProtocolConstants.NO_ITERATION_INDEX)
    }

    @Test
    fun eventAction_invalidIterationIndex_throws() {
        assertFailsWith<IllegalArgumentException> {
            A2uiEventAction("s1", "c1", 100L, "e1", mapOf("k" to "v"), iterationIndex = -2)
        }
    }

    @Test
    fun eventAction_relativeBaseDataPath_throws() {
        assertFailsWith<IllegalArgumentException> {
            A2uiEventAction(
                "s1",
                "c1",
                100L,
                "e1",
                mapOf("k" to "v"),
                baseDataPath = A2uiDataPath("items/0"),
            )
        }
    }

    @Test
    fun eventAction_equalsAndHashCode_contracts() {
        com.google.common.testing
            .EqualsTester()
            .addEqualityGroup(
                A2uiEventAction("s1", "c1", 100L, "e1", mapOf("k" to "v")),
                A2uiEventAction(
                    "s1",
                    "c1",
                    100L,
                    "e1",
                    mapOf("k" to "v"),
                    userMessage = null,
                    baseDataPath = A2uiDataPath.ROOT,
                    iterationIndex = A2uiProtocolConstants.NO_ITERATION_INDEX,
                ),
            )
            .addEqualityGroup(A2uiEventAction("s2", "c1", 100L, "e1", mapOf("k" to "v")))
            .addEqualityGroup(A2uiEventAction("s1", "c2", 100L, "e1", mapOf("k" to "v")))
            .addEqualityGroup(A2uiEventAction("s1", "c1", 200L, "e1", mapOf("k" to "v")))
            .addEqualityGroup(A2uiEventAction("s1", "c1", 100L, "e2", mapOf("k" to "v")))
            .addEqualityGroup(A2uiEventAction("s1", "c1", 100L, "e1", mapOf("k2" to "v2")))
            .addEqualityGroup(
                A2uiEventAction("s1", "c1", 100L, "e1", mapOf("k" to "v"), userMessage = "Clicked")
            )
            .addEqualityGroup(
                A2uiEventAction(
                    "s1",
                    "c1",
                    100L,
                    "e1",
                    mapOf("k" to "v"),
                    baseDataPath = A2uiDataPath("/items/0"),
                )
            )
            .addEqualityGroup(
                A2uiEventAction("s1", "c1", 100L, "e1", mapOf("k" to "v"), iterationIndex = 0)
            )
            .testEquals()
    }

    @Test
    fun eventAction_toString_returnsExpectedFormat() {
        val action = A2uiEventAction("s1", "c1", 100L, "e1", mapOf("k" to "v"))
        assertThat(action.toString())
            .isEqualTo(
                "A2uiEventAction(surfaceId=s1, componentId=c1, timestamp=100, eventName=e1, " +
                    "context={k=v}, userMessage=null, " +
                    "baseDataPath=A2uiDataPath(path='/', normalizedPath='', isAbsolute=true), " +
                    "iterationIndex=-1)"
            )
    }

    @Test
    fun functionCallAction_defaults_useRootPathAndNoIterationIndex() {
        val action = A2uiFunctionCallAction("s1", "c1", 100L, "f1", mapOf("k" to "v"))

        assertThat(action.baseDataPath).isSameInstanceAs(A2uiDataPath.ROOT)
        assertThat(action.iterationIndex).isEqualTo(A2uiProtocolConstants.NO_ITERATION_INDEX)
    }

    @Test
    fun functionCallAction_invalidIterationIndex_throws() {
        assertFailsWith<IllegalArgumentException> {
            A2uiFunctionCallAction("s1", "c1", 100L, "f1", mapOf("k" to "v"), iterationIndex = -2)
        }
    }

    @Test
    fun functionCallAction_relativeBaseDataPath_throws() {
        assertFailsWith<IllegalArgumentException> {
            A2uiFunctionCallAction(
                "s1",
                "c1",
                100L,
                "f1",
                mapOf("k" to "v"),
                baseDataPath = A2uiDataPath("items/0"),
            )
        }
    }

    @Test
    fun functionCallAction_equalsAndHashCode_contracts() {
        com.google.common.testing
            .EqualsTester()
            .addEqualityGroup(
                A2uiFunctionCallAction("s1", "c1", 100L, "f1", mapOf("k" to "v")),
                A2uiFunctionCallAction(
                    "s1",
                    "c1",
                    100L,
                    "f1",
                    mapOf("k" to "v"),
                    baseDataPath = A2uiDataPath.ROOT,
                    iterationIndex = A2uiProtocolConstants.NO_ITERATION_INDEX,
                ),
            )
            .addEqualityGroup(A2uiFunctionCallAction("s2", "c1", 100L, "f1", mapOf("k" to "v")))
            .addEqualityGroup(A2uiFunctionCallAction("s1", "c2", 100L, "f1", mapOf("k" to "v")))
            .addEqualityGroup(A2uiFunctionCallAction("s1", "c1", 200L, "f1", mapOf("k" to "v")))
            .addEqualityGroup(A2uiFunctionCallAction("s1", "c1", 100L, "f2", mapOf("k" to "v")))
            .addEqualityGroup(A2uiFunctionCallAction("s1", "c1", 100L, "f1", mapOf("k2" to "v2")))
            .addEqualityGroup(
                A2uiFunctionCallAction(
                    "s1",
                    "c1",
                    100L,
                    "f1",
                    mapOf("k" to "v"),
                    baseDataPath = A2uiDataPath("/items/1"),
                )
            )
            .addEqualityGroup(
                A2uiFunctionCallAction(
                    "s1",
                    "c1",
                    100L,
                    "f1",
                    mapOf("k" to "v"),
                    iterationIndex = 1,
                )
            )
            .testEquals()
    }

    @Test
    fun functionCallAction_toString_returnsExpectedFormat() {
        val action = A2uiFunctionCallAction("s1", "c1", 100L, "f1", mapOf("k" to "v"))
        assertThat(action.toString())
            .isEqualTo(
                "A2uiFunctionCallAction(surfaceId=s1, componentId=c1, timestamp=100, " +
                    "functionName=f1, args={k=v}, " +
                    "baseDataPath=A2uiDataPath(path='/', normalizedPath='', isAbsolute=true), " +
                    "iterationIndex=-1)"
            )
    }
}
