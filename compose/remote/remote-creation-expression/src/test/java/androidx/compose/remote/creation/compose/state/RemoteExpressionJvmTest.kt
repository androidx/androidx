/*
 * Copyright (C) 2026 The Android Open Source Project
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

import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.operations.ColorExpression
import androidx.compose.remote.core.operations.FloatConstant
import androidx.compose.remote.core.operations.NamedVariable
import androidx.compose.remote.creation.compose.action.RemoteAction
import androidx.compose.remote.creation.compose.action.RemoteActionAccess
import androidx.compose.remote.creation.compose.action.SetValueAction
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.creation.compose.layout.RemoteComponent
import androidx.compose.remote.creation.compose.layout.RemoteComponentToken
import androidx.compose.remote.creation.compose.layout.RemoteOffset
import androidx.compose.remote.document.MaybeVariableFloat
import androidx.compose.remote.document.NanEncoding
import androidx.compose.remote.document.RemoteDocumentWriter
import com.google.common.truth.Truth.assertThat
import java.lang.reflect.Proxy
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

/**
 * Tests AST expression creation, evaluation, and constant folding on pure JVM without any Android
 * or Compose UI runtime dependencies.
 */
@RunWith(JUnit4::class)
class RemoteExpressionJvmTest {

    @Test
    fun testRemoteFloatConstantFolding() {
        val a = 3f.rf
        val b = 4f.rf
        val sum = a + b
        assertThat(sum.constantValue).isEqualTo(7f)

        val prod = a * b
        assertThat(prod.constantValue).isEqualTo(12f)

        val diff = b - a
        assertThat(diff.constantValue).isEqualTo(1f)

        val quot = 12f.rf / 4f.rf
        assertThat(quot.constantValue).isEqualTo(3f)
    }

    @Test
    fun testRemoteFloatComparison() {
        val a = 5f.rf
        val b = 10f.rf
        val lt = a.isLessThan(b)
        assertThat(lt.constantValue).isTrue()

        val gt = a.isGreaterThan(b)
        assertThat(gt.constantValue).isFalse()

        val eq = a.isEqualTo(5f.rf)
        assertThat(eq.constantValue).isTrue()
    }

    @Test
    fun testRemoteIntOperations() {
        val x = 10.ri
        val y = 20.ri
        val sum = x + y
        assertThat(sum.constantValue).isEqualTo(30)

        val prod = x * 2.ri
        assertThat(prod.constantValue).isEqualTo(20)

        val condition = x.isLessThan(y)
        val selected = condition.select(ifTrue = 100.ri, ifFalse = 200.ri)
        assertThat(selected.constantValue).isEqualTo(100)
    }

    @Test
    fun testRemoteBooleanLogic() {
        val t = true.rb
        val f = false.rb

        assertThat((!t).constantValue).isFalse()
        assertThat((!f).constantValue).isTrue()
        assertThat((t and f).constantValue).isFalse()
        assertThat((t or f).constantValue).isTrue()
    }

    @Test
    fun testRemoteColorFromArgb() {
        val colorInt = 0xFF112233.toInt()
        val color = RemoteColor(colorInt)
        assertThat(color.constantValue).isEqualTo(colorInt)
        assertThat(color.alpha.constantValue).isWithin(0.01f).of(1.0f)
        assertThat(color.red.constantValue).isWithin(0.01f).of(0x11 / 255f)
        assertThat(color.green.constantValue).isWithin(0.01f).of(0x22 / 255f)
        assertThat(color.blue.constantValue).isWithin(0.01f).of(0x33 / 255f)
    }

    @Test
    fun testRemoteColorCompanionConstants() {
        assertThat(RemoteColor.Black.constantValue).isEqualTo(0xFF000000.toInt())
        assertThat(RemoteColor.DarkGray.constantValue).isEqualTo(0xFF444444.toInt())
        assertThat(RemoteColor.Gray.constantValue).isEqualTo(0xFF888888.toInt())
        assertThat(RemoteColor.LightGray.constantValue).isEqualTo(0xFFCCCCCC.toInt())
        assertThat(RemoteColor.White.constantValue).isEqualTo(0xFFFFFFFF.toInt())
        assertThat(RemoteColor.Red.constantValue).isEqualTo(0xFFFF0000.toInt())
        assertThat(RemoteColor.Green.constantValue).isEqualTo(0xFF00FF00.toInt())
        assertThat(RemoteColor.Blue.constantValue).isEqualTo(0xFF0000FF.toInt())
        assertThat(RemoteColor.Yellow.constantValue).isEqualTo(0xFFFFFF00.toInt())
        assertThat(RemoteColor.Cyan.constantValue).isEqualTo(0xFF00FFFF.toInt())
        assertThat(RemoteColor.Magenta.constantValue).isEqualTo(0xFFFF00FF.toInt())
        assertThat(RemoteColor.Transparent.constantValue).isEqualTo(0x00000000)
        assertThat(0xFFFFEE70.rc.constantValue).isEqualTo(0xFFFFEE70.toInt())
    }

    @Test
    fun testRemoteColorRgb() {
        val color = RemoteColor.rgb(red = 1f.rf, green = 0f.rf, blue = 0f.rf, alpha = 1f.rf)
        assertThat(color.constantValue).isEqualTo(0xFFFF0000.toInt())
    }

    @Test
    fun testRemoteColorInvoke_rgbaRemoteFloats() {
        val color = RemoteColor(0f.rf, 0f.rf, 1f.rf, 0.8f.rf)
        assertThat(color.red.constantValue).isWithin(0.01f).of(0.0f)
        assertThat(color.green.constantValue).isWithin(0.01f).of(0.0f)
        assertThat(color.blue.constantValue).isWithin(0.01f).of(1.0f)
        assertThat(color.alpha.constantValue).isWithin(0.01f).of(0.8f)

        val opaqueColor = RemoteColor(1f.rf, 1f.rf, 0f.rf)
        assertThat(opaqueColor.alpha.constantValue).isWithin(0.01f).of(1.0f)
        assertThat(opaqueColor.constantValue).isEqualTo(0xFFFFFF00.toInt())
    }

    @Test
    fun testRemoteColorRgb_floats() {
        val color = RemoteColor.rgb(1f, 0f, 0f, 1f)
        assertThat(color.constantValue).isEqualTo(0xFFFF0000.toInt())

        val opaqueBlue = RemoteColor.rgb(0f, 0f, 1f)
        assertThat(opaqueBlue.constantValue).isEqualTo(0xFF0000FF.toInt())
    }

    @Test
    fun testRemoteDpOperations() {
        val dp1 = RemoteDp(16f.rf)
        val dp2 = RemoteDp(8f.rf)
        val sum = dp1 + dp2
        assertThat(sum.constantValue).isEqualTo(24f)

        val scaled = dp1 * 2f.rf
        assertThat(scaled.constantValue).isEqualTo(32f)
    }

    @Test
    fun testRemoteStringOperations() {
        val hello = "Hello".rs
        val world = "World".rs
        val message = hello + " ".rs + world
        assertThat(message.constantValue).isEqualTo("Hello World")
    }

    @Test
    fun testRemoteTextUnitSp() {
        val sp = 14f.rsp
        assertThat(sp.type).isEqualTo(RemoteTextUnitType.Sp)
        assertThat(sp.constantValue).isEqualTo(14f)
    }

    enum class TestStatus {
        Active,
        Inactive,
    }

    @Test
    fun testRemoteEnum_computeRequiredCodePointSet_allConstants() {
        val dynamicInt = RemoteInt.createNamedRemoteInt("status", 0)
        val enumState = RemoteEnum(dynamicInt, TestStatus.entries)
        val remoteStr = enumState.toRemoteString()
        val creationState = RemoteComposeCreationState()
        val codePoints = remoteStr.computeRequiredCodePointSet(creationState)
        assertThat(codePoints as Any?).isNotNull()
        assertThat(codePoints).containsAtLeast("A", "c", "t", "i", "v", "e", "I", "n")
    }

    @Test
    fun testRemoteEnum_computeRequiredCodePointSet_unknownReturnsNull() {
        val dynamicInt = RemoteInt.createNamedRemoteInt("status", 0)
        val enumState = RemoteEnum(dynamicInt, TestStatus.entries)
        val remoteStr = enumState.toRemoteString {
            if (it == TestStatus.Active) {
                RemoteString.createNamedRemoteString("dyn", "Active")
            } else {
                it.name.rs
            }
        }
        val creationState = RemoteComposeCreationState()
        val codePoints = remoteStr.computeRequiredCodePointSet(creationState)
        assertThat(codePoints as Any?).isNull()
    }

    @Test
    fun testRemoteStringArray_computeRequiredCodePointSet_unknownReturnsNull() {
        val dynamicString = RemoteString.createNamedRemoteString("dynamic", "fallback")
        val stringArray = RemoteStringArray(listOf("Constant".rs, dynamicString))
        val deref = stringArray[RemoteInt.createNamedRemoteInt("idx", 0)]
        val creationState = RemoteComposeCreationState()
        val codePoints = deref.computeRequiredCodePointSet(creationState)
        assertThat(codePoints as Any?).isNull()
    }

    @Test
    fun testRemoteStringArray_computeRequiredCodePointSet_allConstants() {
        val stringArray = RemoteStringArray(listOf("AB".rs, "BC".rs))
        val deref = stringArray[RemoteInt.createNamedRemoteInt("idx", 0)]
        val creationState = RemoteComposeCreationState()
        val codePoints = deref.computeRequiredCodePointSet(creationState)
        assertThat(codePoints as Any?).isNotNull()
        assertThat(codePoints).containsExactly("A", "B", "C")
    }

    @Test
    fun testCustomVisitor_collectsNamedVariables() {
        val a = RemoteFloat.createNamedRemoteFloat("a", 1f)
        val b = RemoteFloat.createNamedRemoteFloat("b", 2f)
        val c = RemoteFloat.createNamedRemoteFloat("c", 3f)
        val expr = (a + b) * c

        val names = expr.accept { key, _, visitedArgs ->
            val fromArgs = visitedArgs.flatten().toSet()
            if (key is RemoteNamedCacheKey) fromArgs + key.name else fromArgs
        }
        assertThat(names).containsExactly("a", "b", "c")
    }

    @Test
    fun testRemoteComponent_tokenPropertiesAndEquality() {
        val token = RemoteComponentToken()
        val component = RemoteComponent(token)

        assertThat(token.isRequested(RemoteComponentToken.PROP_WIDTH)).isFalse()
        assertThat(component.width.hasConstantValue).isFalse()
        assertThat(token.isRequested(RemoteComponentToken.PROP_WIDTH)).isTrue()

        assertThat(token.isRequested(RemoteComponentToken.PROP_HEIGHT)).isFalse()
        assertThat(component.height.hasConstantValue).isFalse()
        assertThat(token.isRequested(RemoteComponentToken.PROP_HEIGHT)).isTrue()

        val centerToken = RemoteComponentToken()
        val centerComponent = RemoteComponent(centerToken)
        assertThat(centerComponent.centerX.hasConstantValue).isFalse()
        assertThat(centerToken.isRequested(RemoteComponentToken.PROP_WIDTH)).isTrue()
        assertThat(centerComponent.centerY.hasConstantValue).isFalse()
        assertThat(centerToken.isRequested(RemoteComponentToken.PROP_HEIGHT)).isTrue()

        val posInParent = component.positionInParent
        assertThat(posInParent.x.hasConstantValue).isFalse()
        assertThat(token.isRequested(RemoteComponentToken.PROP_X)).isTrue()
        assertThat(posInParent.y.hasConstantValue).isFalse()
        assertThat(token.isRequested(RemoteComponentToken.PROP_Y)).isTrue()
        val posInRoot = component.positionInRoot
        assertThat(posInRoot.x.hasConstantValue).isFalse()
        assertThat(token.isRequested(RemoteComponentToken.PROP_ROOT_X)).isTrue()
        assertThat(posInRoot.y.hasConstantValue).isFalse()
        assertThat(token.isRequested(RemoteComponentToken.PROP_ROOT_Y)).isTrue()

        assertThat(component).isEqualTo(RemoteComponent(token))
        assertThat(component.hashCode()).isEqualTo(RemoteComponent(token).hashCode())
        assertThat(component).isNotEqualTo(centerComponent)
    }

    private fun createBufferBackedWriter(rawBuffer: RemoteComposeBuffer): RemoteDocumentWriter {
        var nextId = 42
        return Proxy.newProxyInstance(
            RemoteDocumentWriter::class.java.classLoader,
            arrayOf(RemoteDocumentWriter::class.java),
        ) { _, method, args ->
            when {
                method.name == "allocateId" -> nextId++
                method.name.startsWith("setNamedFloatArray") -> {
                    rawBuffer.setNamedVariable(
                        args[0] as Int,
                        args[1] as String,
                        NamedVariable.FLOAT_ARRAY_TYPE,
                    )
                    Unit
                }
                method.name.startsWith("setNamedFloat") -> {
                    rawBuffer.setNamedVariable(
                        args[0] as Int,
                        args[1] as String,
                        NamedVariable.FLOAT_TYPE,
                    )
                    Unit
                }
                method.name.startsWith("setNamedColor") -> {
                    rawBuffer.setNamedVariable(
                        args[0] as Int,
                        args[1] as String,
                        NamedVariable.COLOR_TYPE,
                    )
                    Unit
                }
                method.name.startsWith("setNamedBitmap") -> {
                    rawBuffer.setNamedVariable(
                        args[0] as Int,
                        args[1] as String,
                        NamedVariable.IMAGE_TYPE,
                    )
                    Unit
                }
                method.name.startsWith("addNamedFloat") -> {
                    val id = nextId++
                    rawBuffer.setNamedVariable(id, args[0] as String, NamedVariable.FLOAT_TYPE)
                    FloatConstant.apply(rawBuffer.buffer, id, args[1] as Float)
                    id
                }
                method.name.startsWith("addNamedColor") -> {
                    val id = nextId++
                    rawBuffer.addColor(id, args[1] as Int)
                    rawBuffer.setNamedVariable(id, args[0] as String, NamedVariable.COLOR_TYPE)
                    id
                }
                method.name.startsWith("addColorExpressionArgb") -> {
                    val id = nextId++
                    val a = Float.fromBits(args[0] as Int)
                    val r = Float.fromBits(args[1] as Int)
                    val g = Float.fromBits(args[2] as Int)
                    val b = Float.fromBits(args[3] as Int)
                    rawBuffer.addColorExpression(id, a, r, g, b)
                    id
                }
                method.name.startsWith("addColorIdTween") -> {
                    val id = nextId++
                    val c1 = (args[0] as Int).toShort()
                    val c2 = (args[1] as Int).toShort()
                    val tween = Float.fromBits(args[2] as Int)
                    rawBuffer.addColorExpression(id, c1, c2, tween)
                    id
                }
                else -> throw UnsupportedOperationException(method.name)
            }
        } as RemoteDocumentWriter
    }

    @Test
    fun testCreateNamedRemoteColor_constantValueParity() {
        val rawBuffer = RemoteComposeBuffer().apply { header(100, 100, 1f, 0L) }
        val creationState =
            RemoteComposeCreationState().apply { document = createBufferBackedWriter(rawBuffer) }
        val constantColor = 0xFFFF0000.toInt().rc
        val namedColor = RemoteColor.createNamedRemoteColor("primary", constantColor)
        val id = creationState.getId(namedColor)

        val directNamedColor = RemoteColor.createNamedRemoteColor("primary_int", 0xFFFF0000.toInt())
        val directId = creationState.getId(directNamedColor)

        assertThat(namedColor.constantValueOrNull).isNull()
        assertThat(directNamedColor.constantValueOrNull).isNull()

        rawBuffer.buffer.index = 0
        val operations = ArrayList<Operation>()
        rawBuffer.inflateFromBuffer(operations)

        val namedVars = operations.filterIsInstance<NamedVariable>()
        assertThat(namedVars.any { it.mVarId == id && it.mVarName == "USER:primary" }).isTrue()
        assertThat(namedVars.any { it.mVarId == directId && it.mVarName == "USER:primary_int" })
            .isTrue()
    }

    @Test
    fun testCreateNamedRemoteColor_dynamicExpressionUniqueness() {
        val rawBuffer = RemoteComposeBuffer().apply { header(100, 100, 1f, 0L) }
        val creationState =
            RemoteComposeCreationState().apply { document = createBufferBackedWriter(rawBuffer) }
        val dynamicExpr =
            RemoteColor.rgb(
                red = RemoteFloat.createNamedRemoteFloat("r", 0.5f),
                green = 0.5f.rf,
                blue = 0.5f.rf,
            )
        val namedColor1 = RemoteColor.createNamedRemoteColor("color1", dynamicExpr)
        val namedColor2 = RemoteColor.createNamedRemoteColor("color2", dynamicExpr)

        val id1 = creationState.getId(namedColor1)
        val id2 = creationState.getId(namedColor2)

        assertThat(id1).isNotEqualTo(id2)

        rawBuffer.buffer.index = 0
        val operations = ArrayList<Operation>()
        rawBuffer.inflateFromBuffer(operations)

        val colorExpressions = operations.filterIsInstance<ColorExpression>()
        assertThat(colorExpressions.any { it.mId == id1 }).isTrue()
        assertThat(colorExpressions.any { it.mId == id2 }).isTrue()

        val namedVars = operations.filterIsInstance<NamedVariable>()
        assertThat(namedVars.any { it.mVarId == id1 && it.mVarName == "USER:color1" }).isTrue()
        assertThat(namedVars.any { it.mVarId == id2 && it.mVarName == "USER:color2" }).isTrue()
    }

    @Test
    fun testCreation_mutableForId_isStandardized() {
        val state = RemoteComposeCreationState()
        assertThat(MutableRemoteInt.createMutableForId(42L).writeToDocument(state)).isEqualTo(42)
        assertThat(MutableRemoteBoolean.createMutableForId(42L).writeToDocument(state))
            .isEqualTo(42)
        assertThat(MutableRemoteString.createMutableForId(42).writeToDocument(state)).isEqualTo(42)
        assertThat(MutableRemoteFloat.createMutableForId(1f).hasConstantValue).isFalse()
    }

    @Test
    fun testRemoteLong_lowHigh_and_fromLowHigh() {
        val long1 = RemoteLong(0x123456789ABCDEFL)
        assertThat(long1.low.constantValueOrNull).isEqualTo(0x89ABCDEF.toInt())
        assertThat(long1.high.constantValueOrNull).isEqualTo(0x01234567)

        val long2 = RemoteLong(0x11111111111111L)
        val sumDynamic = RemoteLong(long1.low, long1.high) + RemoteLong(long2.low, long2.high)
        assertThat(sumDynamic.constantValueOrNull).isEqualTo(0x123456789ABCDEFL + 0x11111111111111L)

        val carry1 = RemoteLong(0x10000000FFFFFFFFL)
        val carry2 = RemoteLong(0x0000000000000001L)
        val sumCarry = RemoteLong(carry1.low, carry1.high) + RemoteLong(carry2.low, carry2.high)
        assertThat(sumCarry.constantValueOrNull)
            .isEqualTo(0x10000000FFFFFFFFL + 0x0000000000000001L)

        val diffDynamic = RemoteLong(long1.low, long1.high) - RemoteLong(long2.low, long2.high)
        assertThat(diffDynamic.constantValueOrNull)
            .isEqualTo(0x123456789ABCDEFL - 0x11111111111111L)

        val borrow1 = RemoteLong(0x1000000100000000L)
        val borrow2 = RemoteLong(0x0000000000000001L)
        val diffBorrow =
            RemoteLong(borrow1.low, borrow1.high) - RemoteLong(borrow2.low, borrow2.high)
        assertThat(diffBorrow.constantValueOrNull)
            .isEqualTo(0x1000000100000000L - 0x0000000000000001L)

        val continuousSecFloat = RemoteTimeVariables.continuousSeconds
        val longExpr = RemoteLong.fromLowHigh(continuousSecFloat.toRemoteInt(), 0.ri)
        assertThat(longExpr.toString())
            .isEqualTo("fromLowHigh(context:continuous_sec.toRemoteInt(), 0)")
    }

    @Test
    fun testRemoteOffsetCompanionConstants() {
        assertThat(RemoteOffset.Zero.x.constantValue).isEqualTo(0f)
        assertThat(RemoteOffset.Zero.y.constantValue).isEqualTo(0f)
        assertThat(RemoteOffset.Infinite.x.constantValue).isEqualTo(Float.POSITIVE_INFINITY)
        assertThat(RemoteOffset.Infinite.y.constantValue).isEqualTo(Float.POSITIVE_INFINITY)
    }

    @Test
    fun testUnsupportedRemoteValue_throwsIllegalArgumentException() {
        val state = RemoteComposeCreationState()
        val unsupported =
            object : RemoteValue<Float> {
                override val constantValueOrNull: Float? = null
            }

        assertThat(unsupported.isMutable).isFalse()
        assertThrows(IllegalArgumentException::class.java) { unsupported.cacheKey }
        assertThrows(IllegalArgumentException::class.java) { state.asEncoded(unsupported) }
        assertThrows(IllegalArgumentException::class.java) { state.asEncodedMutable(unsupported) }
        assertThrows(IllegalArgumentException::class.java) { state.asEncodedMutable(1.ri) }
        assertThat(1f.rf == unsupported).isFalse()
        assertThat(unsupported == 1f.rf).isFalse()
        assertThrows(IllegalArgumentException::class.java) {
            state.getId(unsupported)
        }
        assertThrows(IllegalArgumentException::class.java) {
            state.getLongId(unsupported)
        }
        assertThrows(IllegalArgumentException::class.java) {
            state.getFloatId(unsupported)
        }
    }

    private enum class SampleMutableEnum {
        A,
        B,
    }

    @Test
    fun testIsMutable_reflectsMutability() {
        assertThat(1.ri.isMutable).isFalse()
        assertThat(1f.rf.isMutable).isFalse()
        assertThat(true.rb.isMutable).isFalse()
        assertThat("hello".rs.isMutable).isFalse()
        assertThat(RemoteEnum(SampleMutableEnum.A).isMutable).isFalse()
        assertThat(RemoteLong(1L).isMutable).isFalse()
        assertThat(RemoteColor(0xFF0000FF.toInt()).isMutable).isFalse()
        assertThat(RemoteDp(16f.rf).isMutable).isFalse()

        assertThat(MutableRemoteInt(1).isMutable).isTrue()
        assertThat(MutableRemoteFloat(1f).isMutable).isTrue()
        assertThat(MutableRemoteBoolean(true).isMutable).isTrue()
        assertThat(MutableRemoteString("hello").isMutable).isTrue()
        assertThat(MutableRemoteEnum(SampleMutableEnum.A).isMutable).isTrue()
        assertThat(RemoteMutableFloatArray(2).isMutable).isTrue()

        val state = RemoteComposeCreationState()
        val mutableInt = MutableRemoteInt(1)
        assertThat(state.asEncodedMutable(mutableInt)).isSameInstanceAs(mutableInt)
        val mutableFloat = MutableRemoteFloat(1f)
        assertThat(state.asEncodedMutable(mutableFloat)).isSameInstanceAs(mutableFloat)
        val mutableString = MutableRemoteString("hello")
        assertThat(state.asEncodedMutable(mutableString)).isSameInstanceAs(mutableString)
        val mutableBool = MutableRemoteBoolean(true)
        assertThat(state.asEncodedMutable(mutableBool)).isInstanceOf(MutableRemoteInt::class.java)
        val mutableEnum = MutableRemoteEnum(SampleMutableEnum.A)
        assertThat(state.asEncodedMutable(mutableEnum)).isSameInstanceAs(mutableEnum.remoteInt)
    }

    @Test
    fun testMaybeVariableFloat_andNanEncoding_negativeQuietNanNotVariable() {
        val negativeQuietNanBits = 0xFFC00000.toInt()
        val negativeQuietNan = MaybeVariableFloat.fromRawBits(negativeQuietNanBits)
        assertThat(negativeQuietNan.isVariable).isFalse()
        assertThat(negativeQuietNan.variableId).isEqualTo(-1)
        assertThat(NanEncoding.isNan(Float.fromBits(negativeQuietNanBits))).isFalse()
        assertThat(NanEncoding.idFromNan(Float.fromBits(negativeQuietNanBits))).isEqualTo(-1)

        assertThat(MaybeVariableFloat.NaN.isVariable).isFalse()
        assertThat(MaybeVariableFloat.NaN.variableId).isEqualTo(-1)

        val negInf = MaybeVariableFloat.literal(Float.NEGATIVE_INFINITY)
        assertThat(negInf.isVariable).isFalse()
        assertThat(negInf.variableId).isEqualTo(-1)

        for (id in intArrayOf(1, 42, NanEncoding.START_ARRAY_ID, NanEncoding.ID_MASK)) {
            val variable = MaybeVariableFloat.variable(id)
            assertThat(variable.isVariable).isTrue()
            assertThat(variable.variableId).isEqualTo(id)
            assertThat(NanEncoding.isNan(variable.floatValue)).isTrue()
            assertThat(NanEncoding.idFromNan(variable.floatValue)).isEqualTo(id)
        }

        // Hardware-quieted NaN with non-zero 22-bit payload still decodes to the same variable ID.
        val quietedVar = MaybeVariableFloat.fromRawBits(negativeQuietNanBits or 42)
        assertThat(quietedVar.isVariable).isTrue()
        assertThat(quietedVar.variableId).isEqualTo(42)

        // Long-encoded ID bounds check (lower and upper 32-bit signed int limit).
        val maxEncoded = NanEncoding.encodeLongId(Int.MAX_VALUE)
        assertThat(NanEncoding.isLongId(maxEncoded)).isTrue()
        assertThat(NanEncoding.decodeLongId(maxEncoded)).isEqualTo(Int.MAX_VALUE)
        val overflowEncoded = maxEncoded + 1L
        assertThat(NanEncoding.isLongId(overflowEncoded)).isFalse()
        assertThrows(IllegalArgumentException::class.java) {
            NanEncoding.decodeLongId(overflowEncoded)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NanEncoding.decodeLongId(NanEncoding.LONG_ID_OFFSET - 1L)
        }
    }

    @Test
    fun testSetValueAction_readOnlyTarget_throwsImmediately() {
        assertThrows(IllegalArgumentException::class.java) { SetValueAction(1.ri, 2.ri) }
    }

    @Test
    fun testSetValueAction_unsupportedMutableTarget_throws() {
        val array = RemoteMutableFloatArray(2)
        val action = SetValueAction(array, array)
        assertThrows(IllegalStateException::class.java) {
            action.toDocumentAction(RemoteComposeCreationState())
        }
    }

    @Test
    fun testSetValueAction_toDocumentAction_emitsExpectedWriterCalls() {
        var nextId = 100
        val calls = mutableListOf<String>()
        val recordingWriter =
            Proxy.newProxyInstance(
                RemoteDocumentWriter::class.java.classLoader,
                arrayOf(RemoteDocumentWriter::class.java),
            ) { _, method, _ ->
                val name = method.name.substringBefore('-')
                calls.add(name)
                when (name) {
                    "addMutableInt",
                    "addIntegerExpression",
                    "addMutableFloat",
                    "addFloatExpression",
                    "addMutableText",
                    "addText" -> nextId++
                    "addValueIntegerChangeAction",
                    "addValueIntegerExpressionChangeAction",
                    "addValueFloatChangeAction",
                    "addValueFloatExpressionChangeAction",
                    "addValueStringChangeAction" -> Unit
                    else -> throw UnsupportedOperationException(method.name)
                }
            } as RemoteDocumentWriter

        val state = RemoteComposeCreationState().apply { document = recordingWriter }

        // 1. Constant int -> addValueIntegerChangeAction (two-phase: IDs resolved before emit)
        val intVar = MutableRemoteInt(1)
        val constIntEmit =
            (intVar.setValueAction(42.ri) as RemoteActionAccess).toDocumentAction(state)!!
        assertThat(calls).contains("addMutableInt")
        assertThat(calls).doesNotContain("addValueIntegerChangeAction")
        constIntEmit(recordingWriter)
        assertThat(calls.last()).isEqualTo("addValueIntegerChangeAction")

        // 2. Dynamic int -> addValueIntegerExpressionChangeAction
        calls.clear()
        val dynIntEmit =
            (intVar.setValueAction(intVar + 1.ri) as RemoteActionAccess).toDocumentAction(state)!!
        assertThat(calls).contains("addIntegerExpression")
        assertThat(calls).doesNotContain("addValueIntegerExpressionChangeAction")
        dynIntEmit(recordingWriter)
        assertThat(calls.last()).isEqualTo("addValueIntegerExpressionChangeAction")

        // 3. Constant float -> addValueFloatChangeAction; dynamic float ->
        // addValueFloatExpressionChangeAction
        calls.clear()
        val floatVar = MutableRemoteFloat(0f)
        val constFloatEmit =
            (floatVar.setValueAction(1f.rf) as RemoteActionAccess).toDocumentAction(state)!!
        assertThat(calls).contains("addMutableFloat")
        assertThat(calls).doesNotContain("addValueFloatChangeAction")
        constFloatEmit(recordingWriter)
        assertThat(calls.last()).isEqualTo("addValueFloatChangeAction")

        calls.clear()
        val floatEmit =
            (floatVar.setValueAction(floatVar + 1f.rf) as RemoteActionAccess).toDocumentAction(
                state
            )!!
        assertThat(calls).contains("addFloatExpression")
        assertThat(calls).doesNotContain("addValueFloatExpressionChangeAction")
        floatEmit(recordingWriter)
        assertThat(calls.last()).isEqualTo("addValueFloatExpressionChangeAction")

        // 4. String -> addValueStringChangeAction
        calls.clear()
        val stringVar = MutableRemoteString("a")
        val stringEmit =
            (stringVar.setValueAction("b".rs) as RemoteActionAccess).toDocumentAction(state)!!
        assertThat(calls).contains("addText")
        assertThat(calls).doesNotContain("addValueStringChangeAction")
        stringEmit(recordingWriter)
        assertThat(calls.last()).isEqualTo("addValueStringChangeAction")

        // 5. Boolean & Enum delegate to int actions
        calls.clear()
        val boolVar = MutableRemoteBoolean(false)
        (boolVar.setValueAction(true.rb) as RemoteActionAccess).toDocumentAction(state)!!(
            recordingWriter
        )
        assertThat(calls.last()).isEqualTo("addValueIntegerChangeAction")

        calls.clear()
        val enumVar = MutableRemoteEnum(SampleMutableEnum.A)
        (enumVar.setValueAction(RemoteEnum(SampleMutableEnum.B)) as RemoteActionAccess)
            .toDocumentAction(state)!!(recordingWriter)
        assertThat(calls.last()).isEqualTo("addValueIntegerChangeAction")
    }

    @Test
    fun testRemoteAction_none_implementsRemoteActionAccess() {
        assertThat(RemoteAction.None).isInstanceOf(RemoteActionAccess::class.java)
        assertThat(RemoteAction.None).isSameInstanceAs(RemoteAction.None)
        assertThat(
                (RemoteAction.None as RemoteActionAccess).toDocumentAction(
                    RemoteComposeCreationState()
                )
            )
            .isNull()
    }
}
