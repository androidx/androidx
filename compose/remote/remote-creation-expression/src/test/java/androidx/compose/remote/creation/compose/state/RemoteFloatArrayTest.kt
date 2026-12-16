/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.compose.remote.creation.compose.state

import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.creation.compose.state.RemoteFloat.Companion.createNamedRemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteInt.Companion.createNamedRemoteInt
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class RemoteFloatArrayTest {
    val context = TestRemoteContext()
    val creationState = testCreationState()

    @Test
    fun arrayDeref_fetchesValueFromArray() {
        val remoteFloatArray = RemoteFloatArray(listOf(1.rf, 2.rf, 3.rf, 4.rf))

        val result = remoteFloatArray[1.rf]
        val resultId = creationState.getId(result)

        makeAndPaintCoreDocument()

        assertThat(context.getFloat(resultId)).isEqualTo(2f)
    }

    @Test
    fun arrayDeref_fetchesVariableFromArray() {
        val remoteFloatArray = RemoteFloatArray(listOf(1.rf, RemoteFloat(2f), 3.rf))

        val result = remoteFloatArray[1.rf]
        val resultId = creationState.getId(result)

        makeAndPaintCoreDocument()

        assertThat(context.getFloat(resultId)).isEqualTo(2f)
    }

    @Test
    fun arrayDeref_variableIndexFetchesFromArray() {
        val remoteFloatArray = RemoteFloatArray(listOf(1.rf, 2.rf, 3.rf, 4.rf))
        val index = RemoteFloat(1f)

        val result = remoteFloatArray[index]
        val resultId = creationState.getId(result)

        makeAndPaintCoreDocument()

        assertThat(context.getFloat(resultId)).isEqualTo(2f)
    }

    @Test
    fun arrayDeref_dynamicElementsAndDynamicIntIndex() {
        val v7State = testCreationState(profiles = RcProfiles.PROFILE_ANDROIDX)
        val base = createNamedRemoteFloat("base", 1f)
        val index = createNamedRemoteInt("idx", 1)
        val remoteFloatArray = RemoteFloatArray(base + 0.5f.rf, base + 1.5f.rf, base + 2.5f.rf)

        val result = remoteFloatArray[index]
        val resultId = v7State.getId(result)

        makeAndPaintCoreDocument(v7State)

        assertThat(context.getFloat(resultId)).isEqualTo(2.5f)
    }

    @Test
    fun arrayDeref_dynamicElementsAndDynamicFloatIndex() {
        val v7State = testCreationState(profiles = RcProfiles.PROFILE_ANDROIDX)
        val dynamic = createNamedRemoteFloat("v", 20f)
        val index = createNamedRemoteFloat("idx", 2f)
        val remoteFloatArray = RemoteFloatArray(10.rf, dynamic, dynamic + 5f.rf, 40.rf)

        val result = remoteFloatArray[index]
        val resultId = v7State.getId(result)

        makeAndPaintCoreDocument(v7State)

        assertThat(context.getFloat(resultId)).isEqualTo(25f)
    }

    @Test
    fun arrayDeref_constantElementsAndDynamicIntIndex() {
        val index = createNamedRemoteInt("idx", 2)
        val remoteFloatArray = RemoteFloatArray(10f, 20f, 30f, 40f)

        val result = remoteFloatArray[index]
        val resultId = creationState.getId(result)

        makeAndPaintCoreDocument()

        assertThat(context.getFloat(resultId)).isEqualTo(30f)
    }

    @Test
    fun namedArrayDeref_fetchesValueFromArray() {
        val namedArray =
            RemoteFloatArray.createNamedRemoteFloatArray("data", floatArrayOf(10f, 20f, 30f))
        val result = namedArray[1.rf]
        val resultId = creationState.getId(result)

        makeAndPaintCoreDocument()

        assertThat(context.getFloat(resultId)).isEqualTo(20f)
    }

    @Test
    fun toString_creation() {
        val remoteFloatArray = RemoteFloatArray(listOf(1.rf, 2.rf, 3.rf))
        assertThat(remoteFloatArray.toString()).isEqualTo("arrayOf(1.0, 2.0, 3.0)")
    }

    @Test
    fun toString_named() {
        val namedArray =
            RemoteFloatArray.createNamedRemoteFloatArray("data", floatArrayOf(10f, 20f))
        assertThat(namedArray.toString()).isEqualTo("user:data")

        val result = namedArray[0]
        assertThat(result.toString()).isEqualTo("user:data[0.0]")
    }

    @Test
    fun toString_indexing() {
        val remoteFloatArray = RemoteFloatArray(listOf(1.rf, 2.rf, 3.rf))
        val idx = createNamedRemoteFloat("idx", 1f)
        val result = remoteFloatArray[idx]
        assertThat(result.toString()).isEqualTo("arrayOf(1.0, 2.0, 3.0)[user:idx]")

        val intIdx = createNamedRemoteInt("i", 1)
        assertThat(remoteFloatArray[intIdx].toString()).isEqualTo("arrayOf(1.0, 2.0, 3.0)[user:i]")
    }

    private fun makeAndPaintCoreDocument(state: RemoteComposeCreationState = creationState) =
        context.loadDocument(state)
}
