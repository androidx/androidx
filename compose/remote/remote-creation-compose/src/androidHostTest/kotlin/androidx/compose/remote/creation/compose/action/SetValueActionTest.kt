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
import androidx.compose.remote.core.operations.layout.modifiers.ValueFloatChangeActionOperation
import androidx.compose.remote.core.operations.layout.modifiers.ValueFloatExpressionChangeActionOperation
import androidx.compose.remote.core.operations.layout.modifiers.ValueIntegerChangeActionOperation
import androidx.compose.remote.core.operations.layout.modifiers.ValueIntegerExpressionChangeActionOperation
import androidx.compose.remote.core.operations.layout.modifiers.ValueStringChangeActionOperation
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.clickable
import androidx.compose.remote.creation.compose.state.MutableRemoteBoolean
import androidx.compose.remote.creation.compose.state.MutableRemoteEnum
import androidx.compose.remote.creation.compose.state.MutableRemoteFloat
import androidx.compose.remote.creation.compose.state.MutableRemoteInt
import androidx.compose.remote.creation.compose.state.MutableRemoteString
import androidx.compose.remote.creation.compose.state.RemoteEnum
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteInt
import androidx.compose.remote.creation.compose.state.rb
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.ri
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.document.NanEncoding
import androidx.compose.remote.player.core.platform.AndroidRemoteContext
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
class SetValueActionTest {

    @get:Rule val captureRule = RemoteCaptureTestRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private enum class SampleEnum {
        A,
        B,
    }

    @Test
    fun setValueAction_dynamicRemoteString_capturesWithoutCrash() = runTest {
        val doc =
            captureRule.captureDocument(context) {
                val label = remember { MutableRemoteString("initial") }
                val count = remember { MutableRemoteInt(1) }
                RemoteBox(
                    modifier =
                        RemoteModifier.clickable(
                            label.setValueAction("Count: ".rs + count.toRemoteString())
                        )
                )
            }
        val ops = doc.findOperations<ValueStringChangeActionOperation>()
        assertThat(ops).hasSize(1)
        val op = ops.single()
        assertThat(op.targetValueId).isGreaterThan(0)
        assertThat(op.valueId).isGreaterThan(0)
        assertThat(op.valueId).isNotEqualTo(op.targetValueId)

        val remoteContext = AndroidRemoteContext()
        doc.initializeContext(remoteContext)
        assertThat(remoteContext.getText(op.targetValueId)).isEqualTo("initial")
        op.runAction(remoteContext, doc)
        assertThat(remoteContext.getText(op.targetValueId)).isEqualTo("Count: 1")
    }

    @Test
    fun setValueAction_constantRemoteString_capturesOperation() = runTest {
        val doc =
            captureRule.captureDocument(context) {
                val label = remember { MutableRemoteString("initial") }
                RemoteBox(modifier = RemoteModifier.clickable(label.setValueAction("updated".rs)))
            }
        val ops = doc.findOperations<ValueStringChangeActionOperation>()
        assertThat(ops).hasSize(1)
        val op = ops.single()
        assertThat(op.targetValueId).isGreaterThan(0)
        assertThat(doc.getText(op.valueId)).isEqualTo("updated")

        val remoteContext = AndroidRemoteContext()
        doc.initializeContext(remoteContext)
        assertThat(remoteContext.getText(op.targetValueId)).isEqualTo("initial")
        op.runAction(remoteContext, doc)
        assertThat(remoteContext.getText(op.targetValueId)).isEqualTo("updated")
    }

    @Test
    fun setValueAction_constantRemoteInt_capturesOperation() = runTest {
        val doc =
            captureRule.captureDocument(context) {
                val count = remember { MutableRemoteInt(1) }
                RemoteBox(modifier = RemoteModifier.clickable(count.setValueAction(42.ri)))
            }
        val ops = doc.findOperations<ValueIntegerChangeActionOperation>()
        assertThat(ops).hasSize(1)
        val op = ops.single()
        assertThat(op.targetValueId).isGreaterThan(0)
        assertThat(op.value).isEqualTo(42)

        val remoteContext = AndroidRemoteContext()
        doc.initializeContext(remoteContext)
        assertThat(remoteContext.getInteger(op.targetValueId)).isEqualTo(1)
        op.runAction(remoteContext, doc)
        assertThat(remoteContext.getInteger(op.targetValueId)).isEqualTo(42)
    }

    @Test
    fun setValueAction_dynamicRemoteInt_capturesOperation() = runTest {
        val doc =
            captureRule.captureDocument(context) {
                val count = remember { MutableRemoteInt(1) }
                RemoteBox(modifier = RemoteModifier.clickable(count.setValueAction(count + 1.ri)))
            }
        val ops = doc.findOperations<ValueIntegerExpressionChangeActionOperation>()
        assertThat(ops).hasSize(1)
        val op = ops.single()
        assertThat(NanEncoding.isLongId(op.targetValueId)).isTrue()
        assertThat(NanEncoding.isLongId(op.valueExpressionId)).isTrue()
        val decodedTargetId = NanEncoding.decodeLongId(op.targetValueId)
        val decodedExprId = NanEncoding.decodeLongId(op.valueExpressionId)
        assertThat(decodedTargetId).isGreaterThan(0)
        assertThat(decodedExprId).isGreaterThan(0)
        assertThat(decodedExprId).isNotEqualTo(decodedTargetId)

        val remoteContext = AndroidRemoteContext()
        doc.initializeContext(remoteContext)
        assertThat(remoteContext.getInteger(decodedTargetId)).isEqualTo(1)
        op.runAction(remoteContext, doc)
        assertThat(remoteContext.getInteger(decodedTargetId)).isEqualTo(2)
    }

    @Test
    fun setValueAction_constantRemoteFloat_capturesOperation() = runTest {
        val doc =
            captureRule.captureDocument(context) {
                val progress = remember { MutableRemoteFloat(0f) }
                RemoteBox(modifier = RemoteModifier.clickable(progress.setValueAction(1f.rf)))
            }
        val ops = doc.findOperations<ValueFloatChangeActionOperation>()
        assertThat(ops).hasSize(1)
        val op = ops.single()
        assertThat(op.targetValueId).isGreaterThan(0)
        assertThat(op.value).isEqualTo(1f)

        val remoteContext = AndroidRemoteContext()
        doc.initializeContext(remoteContext)
        assertThat(remoteContext.getFloat(op.targetValueId)).isEqualTo(0f)
        op.runAction(remoteContext, doc)
        assertThat(remoteContext.getFloat(op.targetValueId)).isEqualTo(1f)
    }

    @Test
    fun setValueAction_mutableIntToMutableInt_updatesTargetAtRuntime() = runTest {
        val doc =
            captureRule.captureDocument(context) {
                val target = remember { MutableRemoteInt(1) }
                val source = remember { MutableRemoteInt(7) }
                RemoteBox(modifier = RemoteModifier.clickable(target.setValueAction(source)))
            }
        val op = doc.findOperations<ValueIntegerExpressionChangeActionOperation>().single()
        assertThat(NanEncoding.isLongId(op.targetValueId)).isTrue()
        assertThat(NanEncoding.isLongId(op.valueExpressionId)).isTrue()
        val decodedTargetId = NanEncoding.decodeLongId(op.targetValueId)
        val remoteContext = AndroidRemoteContext()
        doc.initializeContext(remoteContext)
        assertThat(remoteContext.getInteger(decodedTargetId)).isEqualTo(1)
        op.runAction(remoteContext, doc)
        assertThat(remoteContext.getInteger(decodedTargetId)).isEqualTo(7)
    }

    @Test
    fun setValueAction_namedIntToMutableInt_updatesTargetAtRuntime() = runTest {
        val doc =
            captureRule.captureDocument(context) {
                val target = remember { MutableRemoteInt(1) }
                val source = remember { RemoteInt.createNamedRemoteInt("srcInt", 9) }
                RemoteBox(modifier = RemoteModifier.clickable(target.setValueAction(source)))
            }
        val op = doc.findOperations<ValueIntegerExpressionChangeActionOperation>().single()
        assertThat(NanEncoding.isLongId(op.targetValueId)).isTrue()
        assertThat(NanEncoding.isLongId(op.valueExpressionId)).isTrue()
        val decodedTargetId = NanEncoding.decodeLongId(op.targetValueId)
        val remoteContext = AndroidRemoteContext()
        doc.initializeContext(remoteContext)
        assertThat(remoteContext.getInteger(decodedTargetId)).isEqualTo(1)
        op.runAction(remoteContext, doc)
        assertThat(remoteContext.getInteger(decodedTargetId)).isEqualTo(9)
    }

    @Test
    fun setValueAction_mutableFloatToMutableFloat_updatesTargetAtRuntime() = runTest {
        val doc =
            captureRule.captureDocument(context) {
                val target = remember { MutableRemoteFloat(1f) }
                val source = remember { MutableRemoteFloat(3.5f) }
                RemoteBox(modifier = RemoteModifier.clickable(target.setValueAction(source)))
            }
        val op = doc.findOperations<ValueFloatExpressionChangeActionOperation>().single()
        val remoteContext = AndroidRemoteContext()
        doc.initializeContext(remoteContext)
        assertThat(remoteContext.getFloat(op.targetValueId)).isEqualTo(1f)
        op.runAction(remoteContext, doc)
        assertThat(remoteContext.getFloat(op.targetValueId)).isEqualTo(3.5f)
    }

    @Test
    fun setValueAction_namedFloatToMutableFloat_updatesTargetAtRuntime() = runTest {
        val doc =
            captureRule.captureDocument(context) {
                val target = remember { MutableRemoteFloat(1f) }
                val source = remember { RemoteFloat.createNamedRemoteFloat("srcFloat", 4.25f) }
                RemoteBox(modifier = RemoteModifier.clickable(target.setValueAction(source)))
            }
        val op = doc.findOperations<ValueFloatExpressionChangeActionOperation>().single()
        val remoteContext = AndroidRemoteContext()
        doc.initializeContext(remoteContext)
        assertThat(remoteContext.getFloat(op.targetValueId)).isEqualTo(1f)
        op.runAction(remoteContext, doc)
        assertThat(remoteContext.getFloat(op.targetValueId)).isEqualTo(4.25f)
    }

    @Test
    fun setValueAction_dynamicRemoteFloat_capturesOperation() = runTest {
        val doc =
            captureRule.captureDocument(context) {
                val progress = remember { MutableRemoteFloat(0f) }
                RemoteBox(
                    modifier = RemoteModifier.clickable(progress.setValueAction(progress + 0.5f.rf))
                )
            }
        val ops = doc.findOperations<ValueFloatExpressionChangeActionOperation>()
        assertThat(ops).hasSize(1)
        val op = ops.single()
        assertThat(op.targetValueId).isGreaterThan(0)
        assertThat(op.valueExpressionId).isGreaterThan(0)
        assertThat(op.valueExpressionId).isNotEqualTo(op.targetValueId)

        val remoteContext = AndroidRemoteContext()
        doc.initializeContext(remoteContext)
        assertThat(remoteContext.getFloat(op.targetValueId)).isEqualTo(0f)
        op.runAction(remoteContext, doc)
        assertThat(remoteContext.getFloat(op.targetValueId)).isEqualTo(0.5f)
    }

    @Test
    fun setValueAction_constantRemoteBoolean_capturesOperation() = runTest {
        val doc =
            captureRule.captureDocument(context) {
                val checked = remember { MutableRemoteBoolean(false) }
                RemoteBox(
                    modifier =
                        RemoteModifier.clickable(
                            combinedAction(
                                checked.setValueAction(true.rb),
                                checked.setValueAction(false.rb),
                            )
                        )
                )
            }
        val ops = doc.findOperations<ValueIntegerChangeActionOperation>()
        assertThat(ops).hasSize(2)
        assertThat(ops[0].targetValueId).isGreaterThan(0)
        assertThat(ops[0].value).isEqualTo(1)
        assertThat(ops[1].targetValueId).isEqualTo(ops[0].targetValueId)
        assertThat(ops[1].value).isEqualTo(0)

        val remoteContext = AndroidRemoteContext()
        doc.initializeContext(remoteContext)
        assertThat(remoteContext.getInteger(ops[0].targetValueId)).isEqualTo(0)
        ops[0].runAction(remoteContext, doc)
        assertThat(remoteContext.getInteger(ops[0].targetValueId)).isEqualTo(1)
        ops[1].runAction(remoteContext, doc)
        assertThat(remoteContext.getInteger(ops[0].targetValueId)).isEqualTo(0)
    }

    @Test
    fun setValueAction_dynamicRemoteBoolean_capturesOperation() = runTest {
        val doc =
            captureRule.captureDocument(context) {
                val checked = remember { MutableRemoteBoolean(false) }
                RemoteBox(modifier = RemoteModifier.clickable(checked.setValueAction(!checked)))
            }
        val ops = doc.findOperations<ValueIntegerExpressionChangeActionOperation>()
        assertThat(ops).hasSize(1)
        val op = ops.single()
        assertThat(NanEncoding.isLongId(op.targetValueId)).isTrue()
        assertThat(NanEncoding.isLongId(op.valueExpressionId)).isTrue()
        val decodedTargetId = NanEncoding.decodeLongId(op.targetValueId)
        val decodedExprId = NanEncoding.decodeLongId(op.valueExpressionId)
        assertThat(decodedTargetId).isGreaterThan(0)
        assertThat(decodedExprId).isGreaterThan(0)
        assertThat(decodedExprId).isNotEqualTo(decodedTargetId)

        val remoteContext = AndroidRemoteContext()
        doc.initializeContext(remoteContext)
        assertThat(remoteContext.getInteger(decodedTargetId)).isEqualTo(0)
        op.runAction(remoteContext, doc)
        assertThat(remoteContext.getInteger(decodedTargetId)).isEqualTo(1)
        op.runAction(remoteContext, doc)
        assertThat(remoteContext.getInteger(decodedTargetId)).isEqualTo(0)
    }

    @Test
    fun setValueAction_constantRemoteEnum_capturesOperation() = runTest {
        val doc =
            captureRule.captureDocument(context) {
                val state = remember { MutableRemoteEnum(SampleEnum.A) }
                RemoteBox(
                    modifier =
                        RemoteModifier.clickable(state.setValueAction(RemoteEnum(SampleEnum.B)))
                )
            }
        val ops = doc.findOperations<ValueIntegerChangeActionOperation>()
        assertThat(ops).hasSize(1)
        val op = ops.single()
        assertThat(op.targetValueId).isGreaterThan(0)
        assertThat(op.value).isEqualTo(SampleEnum.B.ordinal)

        val remoteContext = AndroidRemoteContext()
        doc.initializeContext(remoteContext)
        assertThat(remoteContext.getInteger(op.targetValueId)).isEqualTo(SampleEnum.A.ordinal)
        op.runAction(remoteContext, doc)
        assertThat(remoteContext.getInteger(op.targetValueId)).isEqualTo(SampleEnum.B.ordinal)
    }

    @Test
    fun setValueAction_dynamicRemoteEnum_capturesOperation() = runTest {
        val doc =
            captureRule.captureDocument(context) {
                val state = remember { MutableRemoteEnum(SampleEnum.A) }
                val next = RemoteEnum((state.ordinal + 1.ri) % 2.ri, SampleEnum.entries)
                RemoteBox(modifier = RemoteModifier.clickable(state.setValueAction(next)))
            }
        val ops = doc.findOperations<ValueIntegerExpressionChangeActionOperation>()
        assertThat(ops).hasSize(1)
        val op = ops.single()
        assertThat(NanEncoding.isLongId(op.targetValueId)).isTrue()
        assertThat(NanEncoding.isLongId(op.valueExpressionId)).isTrue()
        val decodedTargetId = NanEncoding.decodeLongId(op.targetValueId)
        val decodedExprId = NanEncoding.decodeLongId(op.valueExpressionId)
        assertThat(decodedTargetId).isGreaterThan(0)
        assertThat(decodedExprId).isGreaterThan(0)
        assertThat(decodedExprId).isNotEqualTo(decodedTargetId)

        val remoteContext = AndroidRemoteContext()
        doc.initializeContext(remoteContext)
        assertThat(remoteContext.getInteger(decodedTargetId)).isEqualTo(SampleEnum.A.ordinal)
        op.runAction(remoteContext, doc)
        assertThat(remoteContext.getInteger(decodedTargetId)).isEqualTo(SampleEnum.B.ordinal)
        op.runAction(remoteContext, doc)
        assertThat(remoteContext.getInteger(decodedTargetId)).isEqualTo(SampleEnum.A.ordinal)
    }

    @Test
    fun setValueAction_structuralEquality() {
        val countA = MutableRemoteInt(0)
        val countB = MutableRemoteInt(0)
        val intAction1 = countA.setValueAction(1.ri)
        val intAction2 = countA.setValueAction(1.ri)
        assertThat(intAction1).isEqualTo(intAction2)
        assertThat(intAction1.hashCode()).isEqualTo(intAction2.hashCode())
        assertThat(intAction1).isNotEqualTo(countA.setValueAction(2.ri))
        assertThat(intAction1).isNotEqualTo(countB.setValueAction(1.ri))

        val floatStateA = MutableRemoteFloat(0f)
        val floatStateB = MutableRemoteFloat(0f)
        val floatAction1 = floatStateA.setValueAction(1f.rf)
        val floatAction2 = floatStateA.setValueAction(1f.rf)
        assertThat(floatAction1).isEqualTo(floatAction2)
        assertThat(floatAction1.hashCode()).isEqualTo(floatAction2.hashCode())
        assertThat(floatAction1).isNotEqualTo(floatStateA.setValueAction(2f.rf))
        assertThat(floatAction1).isNotEqualTo(floatStateB.setValueAction(1f.rf))
        assertThat(floatAction1).isNotEqualTo(intAction1)

        val stringStateA = MutableRemoteString("a")
        val stringStateB = MutableRemoteString("a")
        val stringAction1 = stringStateA.setValueAction("b".rs)
        val stringAction2 = stringStateA.setValueAction("b".rs)
        assertThat(stringAction1).isEqualTo(stringAction2)
        assertThat(stringAction1.hashCode()).isEqualTo(stringAction2.hashCode())
        assertThat(stringAction1).isNotEqualTo(stringStateA.setValueAction("c".rs))
        assertThat(stringAction1).isNotEqualTo(stringStateB.setValueAction("b".rs))

        val boolStateA = MutableRemoteBoolean(false)
        val boolStateB = MutableRemoteBoolean(false)
        val boolAction1 = boolStateA.setValueAction(true.rb)
        val boolAction2 = boolStateA.setValueAction(true.rb)
        assertThat(boolAction1).isEqualTo(boolAction2)
        assertThat(boolAction1.hashCode()).isEqualTo(boolAction2.hashCode())
        assertThat(boolAction1).isNotEqualTo(boolStateA.setValueAction(false.rb))
        assertThat(boolAction1).isNotEqualTo(boolStateB.setValueAction(true.rb))

        val enumStateA = MutableRemoteEnum(SampleEnum.A)
        val enumStateB = MutableRemoteEnum(SampleEnum.A)
        val enumAction1 = enumStateA.setValueAction(RemoteEnum(SampleEnum.B))
        val enumAction2 = enumStateA.setValueAction(RemoteEnum(SampleEnum.B))
        assertThat(enumAction1).isEqualTo(enumAction2)
        assertThat(enumAction1.hashCode()).isEqualTo(enumAction2.hashCode())
        assertThat(enumAction1).isNotEqualTo(enumStateA.setValueAction(RemoteEnum(SampleEnum.A)))
        assertThat(enumAction1).isNotEqualTo(enumStateB.setValueAction(RemoteEnum(SampleEnum.B)))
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
