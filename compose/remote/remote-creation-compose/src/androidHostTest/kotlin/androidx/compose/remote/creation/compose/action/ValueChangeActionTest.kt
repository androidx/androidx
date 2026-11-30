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

package androidx.compose.remote.creation.compose.action

import android.content.Context
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.operations.layout.Container
import androidx.compose.remote.core.operations.layout.LayoutComponent
import androidx.compose.remote.core.operations.layout.modifiers.ValueStringChangeActionOperation
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.clickable
import androidx.compose.remote.creation.compose.state.MutableRemoteInt
import androidx.compose.remote.creation.compose.state.MutableRemoteString
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.testing.RemoteCaptureTestRule
import androidx.compose.runtime.remember
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class ValueChangeActionTest {

    @get:Rule val captureRule = RemoteCaptureTestRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun valueChangeAction_dynamicRemoteString_capturesWithoutCrash() = runTest {
        val doc =
            captureRule.captureDocument(context) {
                val label = remember { MutableRemoteString("initial") }
                val count = remember { MutableRemoteInt(1) }
                RemoteBox(
                    modifier =
                        RemoteModifier.clickable(
                            valueChangeAction(label, "Count: ".rs + count.toRemoteString())
                        )
                )
            }
        val ops = doc.findOperations<ValueStringChangeActionOperation>()
        assertThat(ops).hasSize(1)
    }

    @Test
    fun valueChangeAction_constantRemoteString_capturesOperation() = runTest {
        val doc =
            captureRule.captureDocument(context) {
                val label = remember { MutableRemoteString("initial") }
                RemoteBox(
                    modifier = RemoteModifier.clickable(valueChangeAction(label, "updated".rs))
                )
            }
        val ops = doc.findOperations<ValueStringChangeActionOperation>()
        assertThat(ops).hasSize(1)
    }

    private fun <T : Operation> CoreDocument.findOperations(clazz: Class<T>): List<T> {
        val result = mutableListOf<T>()
        fun collect(ops: List<Operation>) {
            for (op in ops) {
                if (clazz.isInstance(op)) {
                    result.add(clazz.cast(op)!!)
                }
                if (op is Container) {
                    collect(op.list)
                }
                if (op is LayoutComponent) {
                    collect(op.componentModifiers.list)
                }
            }
        }
        collect(operations)
        return result
    }

    private inline fun <reified T : Operation> CoreDocument.findOperations(): List<T> =
        findOperations(T::class.java)
}
