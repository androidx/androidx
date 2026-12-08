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

package androidx.appstate.statestore

import androidx.kruth.assertThat
import kotlin.test.Test
import kotlinx.serialization.Serializable

class StateStoreTest {

    @Serializable object StringKey : StateStoreKey<String>("default")

    @Serializable object IntKey : StateStoreKey<Int>(0)

    @Test
    fun testGetReturnsDefaultValue() {
        val stateStore = StateStore()

        val state = stateStore[StringKey]
        assertThat(state.value).isEqualTo("default")
    }

    @Test
    fun testGetOrPutUsesDefaultValueWhenAbsentAndKeepsExistingWhenPresent() {
        val stateStore = StateStore()
        var calls = 0

        val state =
            stateStore.getOrPut(StringKey) {
                calls++
                "custom"
            }
        assertThat(state.value).isEqualTo("custom")
        assertThat(calls).isEqualTo(1)

        val existing =
            stateStore.getOrPut(StringKey) {
                calls++
                "other"
            }
        assertThat(existing.value).isEqualTo("custom")
        assertThat(calls).isEqualTo(1)
    }

    @Test
    fun testPutReturnsPreviousValueAndUpdatesExistingState() {
        val stateStore = StateStore()

        assertThat(stateStore.put(StringKey, "first")).isNull()

        val state = stateStore[StringKey]
        assertThat(state.value).isEqualTo("first")

        assertThat(stateStore.put(StringKey, "second")).isEqualTo("first")
        assertThat(state.value).isEqualTo("second")
    }

    @Test
    fun testSetUpdatesValue() {
        val stateStore = StateStore()

        stateStore[StringKey] = "new value"

        val state = stateStore[StringKey]
        assertThat(state.value).isEqualTo("new value")
    }

    @Test
    fun testUpdate() {
        val stateStore = StateStore()

        stateStore[IntKey] = 5
        stateStore.update(IntKey) { it + 5 }

        val state = stateStore[IntKey]
        assertThat(state.value).isEqualTo(10)
    }

    @Test
    fun testUpdateWhenAbsentUsesDefaultValue() {
        val stateStore = StateStore()

        stateStore.update(IntKey) { it + 5 }
        assertThat(stateStore[IntKey].value).isEqualTo(5)
    }

    @Test
    fun testKeysContainsAddedKeys() {
        val stateStore = StateStore()
        assertThat(stateStore.keys).isEmpty()

        stateStore[StringKey]
        stateStore[IntKey] = 1
        assertThat(stateStore.keys).containsExactly(StringKey, IntKey)
    }

    @Test
    fun testContainsChecksPresenceWithoutInitializing() {
        val stateStore = StateStore()

        assertThat(StringKey in stateStore).isFalse()
        assertThat(stateStore.keys).isEmpty()

        stateStore[StringKey]
        assertThat(StringKey in stateStore).isTrue()
    }

    @Test
    fun testResetToDefaultValueUpdatesExistingState() {
        val stateStore = StateStore()
        val state = stateStore[StringKey]

        stateStore[StringKey] = "updated"
        assertThat(state.value).isEqualTo("updated")

        stateStore[StringKey] = StringKey.defaultValue
        assertThat(state.value).isEqualTo("default")
    }
}
