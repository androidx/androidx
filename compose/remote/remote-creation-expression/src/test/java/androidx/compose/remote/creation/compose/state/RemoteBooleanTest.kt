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

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.VariableSupport
import androidx.compose.remote.creation.compose.state.RemoteBoolean.Companion.createNamedRemoteBoolean
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class RemoteBooleanTest {
    private val context = TestRemoteContext()
    private val creationState = testCreationState()

    @Test
    fun stringSelect_true() {
        val bool = RemoteBoolean(true)
        val str = bool.select(RemoteString("true"), RemoteString("false"))
        val strId = creationState.getId(str)
        makeAndPaintCoreDocument()

        assertThat(context.getText(strId)).isEqualTo("true")
    }

    @Test
    fun stringSelect_false() {
        val bool = RemoteBoolean(false)
        val str = bool.select(RemoteString("true"), RemoteString("false"))
        val strId = creationState.getId(str)
        makeAndPaintCoreDocument()

        assertThat(context.getText(strId)).isEqualTo("false")
    }

    @Test
    fun floatSelect_true() {
        val bool = RemoteBoolean(true)
        val result = bool.select(RemoteFloat(10f), RemoteFloat(20f))
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        assertThat(context.getFloat(resultId)).isEqualTo(10f)
        assertThat(result.arrayProvider(creationState).size).isEqualTo(1)
        assertThat(result.arrayProvider(creationState)[0]).isEqualTo(10f)
    }

    @Test
    fun floatSelect_false() {
        val bool = RemoteBoolean(false)
        val result = bool.select(RemoteFloat(10f), RemoteFloat(20f))
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        assertThat(context.getFloat(resultId)).isEqualTo(20f)
        assertThat(result.arrayProvider(creationState).size).isEqualTo(1)
        assertThat(result.arrayProvider(creationState)[0]).isEqualTo(20f)
    }

    @Test
    fun intSelect_true() {
        val bool = RemoteBoolean(true)
        val result = bool.select(RemoteInt(10), RemoteInt(20))
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        assertThat(context.getInteger(resultId)).isEqualTo(10)
        assertThat(result.arrayProvider(creationState).size).isEqualTo(1)
        assertThat(result.arrayProvider(creationState)[0]).isEqualTo(10L)
    }

    @Test
    fun intSelect_false() {
        val bool = RemoteBoolean(false)
        val result = bool.select(RemoteInt(10), RemoteInt(20))
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        assertThat(context.getInteger(resultId)).isEqualTo(20)
        assertThat(result.arrayProvider(creationState).size).isEqualTo(1)
        assertThat(result.arrayProvider(creationState)[0]).isEqualTo(20L)
    }

    @Test
    fun booleanSelect_true() {
        val bool = RemoteBoolean(true)
        val result = bool.select(RemoteBoolean(false), RemoteBoolean(true))
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        assertThat(context.getInteger(resultId)).isEqualTo(0)
    }

    @Test
    fun booleanSelect_false() {
        val bool = RemoteBoolean(false)
        val result = bool.select(RemoteBoolean(false), RemoteBoolean(true))
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        assertThat(context.getInteger(resultId)).isEqualTo(1)
    }

    @Test
    fun peepholeOptimization_selectTrueFalse() {
        val flag = createNamedRemoteBoolean("flag", false)
        val result = flag.select(true.rb, false.rb)

        assertThat(result).isSameInstanceAs(flag)

        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()
        assertThat(context.getInteger(resultId)).isEqualTo(0)

        makeAndUpdateCoreDocument { context.setNamedIntegerOverride("USER:flag", 1) }
        assertThat(context.getInteger(resultId)).isEqualTo(1)
    }

    @Test
    fun peepholeOptimization_selectFalseTrue() {
        val flag = createNamedRemoteBoolean("flag", false)
        val result = flag.select(false.rb, true.rb)

        assertThat(result.cacheKey).isEqualTo((!flag).cacheKey)

        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()
        assertThat(context.getInteger(resultId)).isEqualTo(1)

        makeAndUpdateCoreDocument { context.setNamedIntegerOverride("USER:flag", 1) }
        assertThat(context.getInteger(resultId)).isEqualTo(0)
    }

    @Test
    fun peepholeOptimization_constantSelect() {
        val trueFlag = true.rb
        val falseFlag = false.rb

        assertThat(trueFlag.select(true.rb, false.rb)).isSameInstanceAs(trueFlag)
        assertThat(falseFlag.select(true.rb, false.rb)).isSameInstanceAs(falseFlag)

        val notTrue = trueFlag.select(false.rb, true.rb)
        val notFalse = falseFlag.select(false.rb, true.rb)
        assertThat(notTrue.constantValueOrNull).isFalse()
        assertThat(notFalse.constantValueOrNull).isTrue()
    }

    @Test
    fun peepholeOptimization_sameBranch() {
        val flag = createNamedRemoteBoolean("flag", false)
        val trueConst = true.rb
        val falseConst = false.rb

        assertThat(flag.select(trueConst, trueConst)).isSameInstanceAs(trueConst)
        assertThat(flag.select(falseConst, falseConst)).isSameInstanceAs(falseConst)

        val other = createNamedRemoteBoolean("other", true)
        assertThat(flag.select(other, other)).isSameInstanceAs(other)
    }

    @Test
    fun peepholeOptimization_selfSelect() {
        val flag = createNamedRemoteBoolean("flag", false)
        val trueConst = true.rb
        val falseConst = false.rb

        assertThat(flag.select(flag, falseConst)).isSameInstanceAs(flag)
        assertThat(flag.select(trueConst, flag)).isSameInstanceAs(flag)
        assertThat(flag.select(flag, trueConst)).isSameInstanceAs(trueConst)
        assertThat(flag.select(falseConst, flag)).isSameInstanceAs(falseConst)
    }

    @Test
    fun intEqual_true() {
        val v1 = RemoteInt(10)
        val v2 = RemoteInt(10)
        val bool = v1.isEqualTo(v2)
        val str = bool.select(RemoteString("true"), RemoteString("false"))
        val strId = creationState.getId(str)
        makeAndPaintCoreDocument()

        assertThat(context.getText(strId)).isEqualTo("true")
    }

    @Test
    fun intEqual_false() {
        val v1 = RemoteInt(10)
        val v2 = RemoteInt(9)
        val v3 = RemoteInt(11)
        val bool1 = v1.isEqualTo(v2)
        val bool2 = v3.isEqualTo(v2)
        val str1 = bool1.select(RemoteString("true"), RemoteString("false"))
        val str2 = bool2.select(RemoteString("true"), RemoteString("false"))
        val str1Id = creationState.getId(str1)
        val str2Id = creationState.getId(str2)
        makeAndPaintCoreDocument()

        assertThat(context.getText(str1Id)).isEqualTo("false")
        assertThat(context.getText(str2Id)).isEqualTo("false")
    }

    @Test
    fun intNotEqual_true() {
        val v1 = RemoteInt(10)
        val v2 = RemoteInt(10)
        val bool = v1.isNotEqualTo(v2)
        val str = bool.select(RemoteString("true"), RemoteString("false"))
        val strId = creationState.getId(str)
        makeAndPaintCoreDocument()

        assertThat(context.getText(strId)).isEqualTo("false")
    }

    @Test
    fun intNotEqual_false() {
        val v1 = RemoteInt(10)
        val v2 = RemoteInt(9)
        val v3 = RemoteInt(11)
        val bool1 = v1.isNotEqualTo(v2)
        val bool2 = v3.isNotEqualTo(v2)
        val str1 = bool1.select(RemoteString("true"), RemoteString("false"))
        val str2 = bool2.select(RemoteString("true"), RemoteString("false"))
        val str1Id = creationState.getId(str1)
        val str2Id = creationState.getId(str2)
        makeAndPaintCoreDocument()

        assertThat(context.getText(str1Id)).isEqualTo("true")
        assertThat(context.getText(str2Id)).isEqualTo("true")
    }

    @Test
    fun intLessThanSelect_true() {
        val v1 = RemoteInt(10)
        val v2 = RemoteInt(20)
        val bool = v1.isLessThan(v2)
        val str = bool.select(RemoteString("true"), RemoteString("false"))
        val strId = creationState.getId(str)
        makeAndPaintCoreDocument()

        assertThat(context.getText(strId)).isEqualTo("true")
    }

    @Test
    fun intLessThanSelect_false() {
        val v1 = RemoteInt(10)
        val v2 = RemoteInt(20)
        val bool1 = v2.isLessThan(v1)
        val bool2 = v2.isLessThan(v2)
        val str1 = bool1.select(RemoteString("true"), RemoteString("false"))
        val str2 = bool2.select(RemoteString("true"), RemoteString("false"))
        val str1Id = creationState.getId(str1)
        val str2Id = creationState.getId(str2)
        makeAndPaintCoreDocument()

        assertThat(context.getText(str1Id)).isEqualTo("false")
        assertThat(context.getText(str2Id)).isEqualTo("false")
    }

    @Test
    fun intLessThanOrEqualToSelect_true() {
        val v1 = RemoteInt(10)
        val v2 = RemoteInt(20)
        val bool1 = v1.isLessThanOrEqualTo(v2)
        val bool2 = v2.isLessThanOrEqualTo(v2)
        val str1 = bool1.select(RemoteString("true"), RemoteString("false"))
        val str2 = bool2.select(RemoteString("true"), RemoteString("false"))
        val str1Id = creationState.getId(str1)
        val str2Id = creationState.getId(str2)
        makeAndPaintCoreDocument()

        assertThat(context.getText(str1Id)).isEqualTo("true")
        assertThat(context.getText(str2Id)).isEqualTo("true")
    }

    @Test
    fun intLessThanOrEqualToSelect_false() {
        val v1 = RemoteInt(10)
        val v2 = RemoteInt(20)
        val bool = v2.isLessThanOrEqualTo(v1)
        val str = bool.select(RemoteString("true"), RemoteString("false"))
        val strId = creationState.getId(str)
        makeAndPaintCoreDocument()

        assertThat(context.getText(strId)).isEqualTo("false")
    }

    @Test
    fun intGreaterThanSelect_true() {
        val v1 = RemoteInt(20)
        val v2 = RemoteInt(10)
        val bool = v1.isGreaterThan(v2)
        val str = bool.select(RemoteString("true"), RemoteString("false"))
        val strId = creationState.getId(str)
        makeAndPaintCoreDocument()

        assertThat(context.getText(strId)).isEqualTo("true")
    }

    @Test
    fun intGreaterThanSelect_false() {
        val v1 = RemoteInt(20)
        val v2 = RemoteInt(10)
        val bool1 = v2.isGreaterThan(v1)
        val bool2 = v2.isGreaterThan(v2)
        val str1 = bool1.select(RemoteString("true"), RemoteString("false"))
        val str2 = bool2.select(RemoteString("true"), RemoteString("false"))
        val str1Id = creationState.getId(str1)
        val str2Id = creationState.getId(str2)
        makeAndPaintCoreDocument()

        assertThat(context.getText(str1Id)).isEqualTo("false")
        assertThat(context.getText(str2Id)).isEqualTo("false")
    }

    @Test
    fun intGreaterThanOrEqualToSelect_true() {
        val v1 = RemoteInt(20)
        val v2 = RemoteInt(10)
        val bool1 = v1.isGreaterThanOrEqualTo(v2)
        val bool2 = v2.isGreaterThanOrEqualTo(v2)
        val str1 = bool1.select(RemoteString("true"), RemoteString("false"))
        val str2 = bool2.select(RemoteString("true"), RemoteString("false"))
        val str1Id = creationState.getId(str1)
        val str2Id = creationState.getId(str2)
        makeAndPaintCoreDocument()

        assertThat(context.getText(str1Id)).isEqualTo("true")
        assertThat(context.getText(str2Id)).isEqualTo("true")
    }

    @Test
    fun intGreaterThanOrEqualToSelect_false() {
        val v1 = RemoteInt(20)
        val v2 = RemoteInt(10)
        val bool = v2.isGreaterThanOrEqualTo(v1)
        val str = bool.select(RemoteString("true"), RemoteString("false"))
        val strId = creationState.getId(str)
        makeAndPaintCoreDocument()

        assertThat(context.getText(strId)).isEqualTo("false")
    }

    @Test
    fun floatEqual_true() {
        val v1 = RemoteFloat(10f)
        val v2 = RemoteFloat(10f)
        val bool = v1.isEqualTo(v2)
        val str = bool.select(RemoteString("true"), RemoteString("false"))
        val strId = creationState.getId(str)
        makeAndPaintCoreDocument()

        assertThat(context.getText(strId)).isEqualTo("true")
    }

    @Test
    fun floatEqual_false() {
        val v1 = RemoteFloat(10f)
        val v2 = RemoteFloat(9f)
        val v3 = RemoteFloat(11f)
        val bool1 = v1.isEqualTo(v2)
        val bool2 = v3.isEqualTo(v2)
        val str1 = bool1.select(RemoteString("true"), RemoteString("false"))
        val str2 = bool2.select(RemoteString("true"), RemoteString("false"))
        val str1Id = creationState.getId(str1)
        val str2Id = creationState.getId(str2)
        makeAndPaintCoreDocument()

        assertThat(context.getText(str1Id)).isEqualTo("false")
        assertThat(context.getText(str2Id)).isEqualTo("false")
    }

    @Test
    fun floatNotEqual_true() {
        val v1 = RemoteFloat(10f)
        val v2 = RemoteFloat(10f)
        val bool = v1.isNotEqualTo(v2)
        val str = bool.select(RemoteString("true"), RemoteString("false"))
        val strId = creationState.getId(str)
        makeAndPaintCoreDocument()

        assertThat(context.getText(strId)).isEqualTo("false")
    }

    @Test
    fun floatNotEqual_false() {
        val v1 = RemoteFloat(10f)
        val v2 = RemoteFloat(9f)
        val v3 = RemoteFloat(11f)
        val bool1 = v1.isNotEqualTo(v2)
        val bool2 = v3.isNotEqualTo(v2)
        val str1 = bool1.select(RemoteString("true"), RemoteString("false"))
        val str2 = bool2.select(RemoteString("true"), RemoteString("false"))
        val str1Id = creationState.getId(str1)
        val str2Id = creationState.getId(str2)
        makeAndPaintCoreDocument()

        assertThat(context.getText(str1Id)).isEqualTo("true")
        assertThat(context.getText(str2Id)).isEqualTo("true")
    }

    @Test
    fun floatLessThanSelect_true() {
        val v1 = RemoteFloat(10f)
        val v2 = RemoteFloat(20f)
        val bool = v1.isLessThan(v2)
        val str = bool.select(RemoteString("true"), RemoteString("false"))
        val strId = creationState.getId(str)
        makeAndPaintCoreDocument()

        assertThat(context.getText(strId)).isEqualTo("true")
    }

    @Test
    fun floatLessThanSelect_false() {
        val v1 = RemoteFloat(10f)
        val v2 = RemoteFloat(20f)
        val bool1 = v2.isLessThan(v1)
        val bool2 = v2.isLessThan(v2)
        val str1 = bool1.select(RemoteString("true"), RemoteString("false"))
        val str2 = bool2.select(RemoteString("true"), RemoteString("false"))
        val str1Id = creationState.getId(str1)
        val str2Id = creationState.getId(str2)
        makeAndPaintCoreDocument()

        assertThat(context.getText(str1Id)).isEqualTo("false")
        assertThat(context.getText(str2Id)).isEqualTo("false")
    }

    @Test
    fun floatLessThanOrEqualToSelect_true() {
        val v1 = RemoteFloat(10f)
        val v2 = RemoteFloat(20f)
        val bool1 = v1.isLessThanOrEqualTo(v2)
        val bool2 = v2.isLessThanOrEqualTo(v2)
        val str1 = bool1.select(RemoteString("true"), RemoteString("false"))
        val str2 = bool2.select(RemoteString("true"), RemoteString("false"))
        val str1Id = creationState.getId(str1)
        val str2Id = creationState.getId(str2)
        makeAndPaintCoreDocument()

        assertThat(context.getText(str1Id)).isEqualTo("true")
        assertThat(context.getText(str2Id)).isEqualTo("true")
    }

    @Test
    fun floatLessThanOrEqualToSelect_false() {
        val v1 = RemoteFloat(10f)
        val v2 = RemoteFloat(20f)
        val bool = v2.isLessThanOrEqualTo(v1)
        val str = bool.select(RemoteString("true"), RemoteString("false"))
        val strId = creationState.getId(str)
        makeAndPaintCoreDocument()

        assertThat(context.getText(strId)).isEqualTo("false")
    }

    @Test
    fun floatGreaterThanSelect_true() {
        val v1 = RemoteFloat(20f)
        val v2 = RemoteFloat(10f)
        val bool = v1.isGreaterThan(v2)
        val str = bool.select(RemoteString("true"), RemoteString("false"))
        val strId = creationState.getId(str)
        makeAndPaintCoreDocument()

        assertThat(context.getText(strId)).isEqualTo("true")
    }

    @Test
    fun floatGreaterThanSelect_false() {
        val v1 = RemoteFloat(20f)
        val v2 = RemoteFloat(10f)
        val bool1 = v2.isGreaterThan(v1)
        val bool2 = v2.isGreaterThan(v2)
        val str1 = bool1.select(RemoteString("true"), RemoteString("false"))
        val str2 = bool2.select(RemoteString("true"), RemoteString("false"))
        val str1Id = creationState.getId(str1)
        val str2Id = creationState.getId(str2)
        makeAndPaintCoreDocument()

        assertThat(context.getText(str1Id)).isEqualTo("false")
        assertThat(context.getText(str2Id)).isEqualTo("false")
    }

    @Test
    fun floatGreaterThanOrEqualToSelect_true() {
        val v1 = RemoteFloat(20f)
        val v2 = RemoteFloat(10f)
        val bool1 = v1.isGreaterThanOrEqualTo(v2)
        val bool2 = v2.isGreaterThanOrEqualTo(v2)
        val str1 = bool1.select(RemoteString("true"), RemoteString("false"))
        val str2 = bool2.select(RemoteString("true"), RemoteString("false"))
        val str1Id = creationState.getId(str1)
        val str2Id = creationState.getId(str2)
        makeAndPaintCoreDocument()

        assertThat(context.getText(str1Id)).isEqualTo("true")
        assertThat(context.getText(str2Id)).isEqualTo("true")
    }

    @Test
    fun floatGreaterThanOrEqualToSelect_false() {
        val v1 = RemoteFloat(20f)
        val v2 = RemoteFloat(10f)
        val bool = v2.isGreaterThanOrEqualTo(v1)
        val str = bool.select(RemoteString("true"), RemoteString("false"))
        val strId = creationState.getId(str)
        makeAndPaintCoreDocument()

        assertThat(context.getText(strId)).isEqualTo("false")
    }

    @Test
    fun colorIntSelect_true() {
        val v1 = RemoteFloat(20f)
        val v2 = RemoteFloat(10f)
        val bool = v1.isGreaterThanOrEqualTo(v2)
        val color = bool.select(COLOR_RED, COLOR_GREEN)
        val colorId = creationState.getId(color)
        makeAndPaintCoreDocument()

        assertThat(context.getColor(colorId)).isEqualTo(COLOR_RED)
    }

    @Test
    fun colorIntSelect_false() {
        val v1 = RemoteFloat(10f)
        val v2 = RemoteFloat(20f)
        val bool = v1.isGreaterThanOrEqualTo(v2)
        val color = bool.select(COLOR_RED, COLOR_GREEN)
        val colorId = creationState.getId(color)
        makeAndPaintCoreDocument()

        assertThat(context.getColor(colorId)).isEqualTo(COLOR_GREEN)
    }

    @Test
    fun colorSelect_true() {
        val v1 = RemoteFloat(20f)
        val v2 = RemoteFloat(10f)
        val bool = v1.isGreaterThanOrEqualTo(v2)
        val color = bool.select(RemoteColor(COLOR_RED), RemoteColor(COLOR_GREEN))
        val colorId = creationState.getId(color)
        makeAndPaintCoreDocument()

        assertThat(context.getColor(colorId)).isEqualTo(COLOR_RED)
    }

    @Test
    fun colorSelect_false() {
        val v1 = RemoteFloat(10f)
        val v2 = RemoteFloat(20f)
        val bool = v1.isGreaterThanOrEqualTo(v2)
        val color = bool.select(RemoteColor(COLOR_RED), RemoteColor(COLOR_GREEN))
        val colorId = creationState.getId(color)
        makeAndPaintCoreDocument()

        assertThat(context.getColor(colorId)).isEqualTo(COLOR_GREEN)
    }

    @Test
    fun or() {
        val b00 = RemoteBoolean(false) or RemoteBoolean(false)
        val b01 = RemoteBoolean(false) or RemoteBoolean(true)
        val b10 = RemoteBoolean(true) or RemoteBoolean(false)
        val b11 = RemoteBoolean(true) or RemoteBoolean(true)
        val result00 = b00.select(RemoteString("true"), RemoteString("false"))
        val result01 = b01.select(RemoteString("true"), RemoteString("false"))
        val result10 = b10.select(RemoteString("true"), RemoteString("false"))
        val result11 = b11.select(RemoteString("true"), RemoteString("false"))
        val result00Id = creationState.getId(result00)
        val result01Id = creationState.getId(result01)
        val result10Id = creationState.getId(result10)
        val result11Id = creationState.getId(result11)
        makeAndPaintCoreDocument()

        assertThat(context.getText(result00Id)).isEqualTo("false")
        assertThat(context.getText(result01Id)).isEqualTo("true")
        assertThat(context.getText(result10Id)).isEqualTo("true")
        assertThat(context.getText(result11Id)).isEqualTo("true")
    }

    @Test
    fun and() {
        val b00 = RemoteBoolean(false) and RemoteBoolean(false)
        val b01 = RemoteBoolean(false) and RemoteBoolean(true)
        val b10 = RemoteBoolean(true) and RemoteBoolean(false)
        val b11 = RemoteBoolean(true) and RemoteBoolean(true)
        val result00 = b00.select(RemoteString("true"), RemoteString("false"))
        val result01 = b01.select(RemoteString("true"), RemoteString("false"))
        val result10 = b10.select(RemoteString("true"), RemoteString("false"))
        val result11 = b11.select(RemoteString("true"), RemoteString("false"))
        val result00Id = creationState.getId(result00)
        val result01Id = creationState.getId(result01)
        val result10Id = creationState.getId(result10)
        val result11Id = creationState.getId(result11)
        makeAndPaintCoreDocument()

        assertThat(context.getText(result00Id)).isEqualTo("false")
        assertThat(context.getText(result01Id)).isEqualTo("false")
        assertThat(context.getText(result10Id)).isEqualTo("false")
        assertThat(context.getText(result11Id)).isEqualTo("true")
    }

    @Test
    fun xor() {
        val b00 = RemoteBoolean(false) xor RemoteBoolean(false)
        val b01 = RemoteBoolean(false) xor RemoteBoolean(true)
        val b10 = RemoteBoolean(true) xor RemoteBoolean(false)
        val b11 = RemoteBoolean(true) xor RemoteBoolean(true)
        val result00 = b00.select(RemoteString("true"), RemoteString("false"))
        val result01 = b01.select(RemoteString("true"), RemoteString("false"))
        val result10 = b10.select(RemoteString("true"), RemoteString("false"))
        val result11 = b11.select(RemoteString("true"), RemoteString("false"))
        val result00Id = creationState.getId(result00)
        val result01Id = creationState.getId(result01)
        val result10Id = creationState.getId(result10)
        val result11Id = creationState.getId(result11)
        makeAndPaintCoreDocument()

        assertThat(context.getText(result00Id)).isEqualTo("false")
        assertThat(context.getText(result01Id)).isEqualTo("true")
        assertThat(context.getText(result10Id)).isEqualTo("true")
        assertThat(context.getText(result11Id)).isEqualTo("false")
    }

    @Test
    fun eq() {
        val b00 = RemoteBoolean(false).isEqualTo(RemoteBoolean(false))
        val b01 = RemoteBoolean(false).isEqualTo(RemoteBoolean(true))
        val b10 = RemoteBoolean(true).isEqualTo(RemoteBoolean(false))
        val b11 = RemoteBoolean(true).isEqualTo(RemoteBoolean(true))
        val result00 = b00.select(RemoteString("true"), RemoteString("false"))
        val result01 = b01.select(RemoteString("true"), RemoteString("false"))
        val result10 = b10.select(RemoteString("true"), RemoteString("false"))
        val result11 = b11.select(RemoteString("true"), RemoteString("false"))
        val result00Id = creationState.getId(result00)
        val result01Id = creationState.getId(result01)
        val result10Id = creationState.getId(result10)
        val result11Id = creationState.getId(result11)
        makeAndPaintCoreDocument()

        assertThat(context.getText(result00Id)).isEqualTo("true")
        assertThat(context.getText(result01Id)).isEqualTo("false")
        assertThat(context.getText(result10Id)).isEqualTo("false")
        assertThat(context.getText(result11Id)).isEqualTo("true")
    }

    @Test
    fun ne() {
        val b00 = RemoteBoolean(false).isNotEqualTo(RemoteBoolean(false))
        val b01 = RemoteBoolean(false).isNotEqualTo(RemoteBoolean(true))
        val b10 = RemoteBoolean(true).isNotEqualTo(RemoteBoolean(false))
        val b11 = RemoteBoolean(true).isNotEqualTo(RemoteBoolean(true))
        val result00 = b00.select(RemoteString("true"), RemoteString("false"))
        val result01 = b01.select(RemoteString("true"), RemoteString("false"))
        val result10 = b10.select(RemoteString("true"), RemoteString("false"))
        val result11 = b11.select(RemoteString("true"), RemoteString("false"))
        val result00Id = creationState.getId(result00)
        val result01Id = creationState.getId(result01)
        val result10Id = creationState.getId(result10)
        val result11Id = creationState.getId(result11)
        makeAndPaintCoreDocument()

        assertThat(context.getText(result00Id)).isEqualTo("false")
        assertThat(context.getText(result01Id)).isEqualTo("true")
        assertThat(context.getText(result10Id)).isEqualTo("true")
        assertThat(context.getText(result11Id)).isEqualTo("false")
    }

    @Test
    fun not() {
        val b0 = !RemoteBoolean(false)
        val b1 = !RemoteBoolean(true)
        val result0 = b0.select(RemoteString("true"), RemoteString("false"))
        val result1 = b1.select(RemoteString("true"), RemoteString("false"))
        val result0Id = creationState.getId(result0)
        val result2Id = creationState.getId(result1)
        makeAndPaintCoreDocument()

        assertThat(context.getText(result0Id)).isEqualTo("true")
        assertThat(context.getText(result2Id)).isEqualTo("false")
    }

    @Test
    fun toRemoteInt() {
        val b0 = RemoteBoolean(true)
        val b1 = RemoteBoolean(false)
        val i0 = b0.toRemoteInt()
        val i1 = b1.toRemoteInt()
        val i0Id = creationState.getId(i0)
        val i1Id = creationState.getId(i1)
        makeAndPaintCoreDocument()

        assertThat(context.getInteger(i0Id)).isEqualTo(1)
        assertThat(context.getInteger(i1Id)).isEqualTo(0)
    }

    @Test
    fun constantValue() {
        assertThat((RemoteInt(10).isGreaterThan(RemoteInt(5))).constantValue).isTrue()

        assertThat(
                (RemoteFloat(100f).isGreaterThan(RemoteTimeVariables.continuousSeconds))
                    .constantValueOrNull
            )
            .isNull()
    }

    @Test
    fun select_complexExpression() {
        // Create a complex float expression
        var complexFloat = RemoteFloat(0f)
        for (i in 1..50) {
            complexFloat += RemoteFloat(i.toFloat())
        }

        val bool = createNamedRemoteBoolean("testBool", true)
        // usage of select with complex expression
        val result = bool.select(complexFloat, RemoteFloat(0f))

        // Assertions similar to longExpression_usesReferences
        val finalArray = result.arrayProvider(creationState)
        assertThat(finalArray.size < 20).isTrue()

        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()
        val expected = (50 * 51) / 2f
        assertThat(context.getFloat(resultId)).isEqualTo(expected)
    }

    @Test
    fun cacheKeys() {
        val constant = RemoteBoolean(true)
        assertThat(constant.cacheKey).isEqualTo(RemoteConstantCacheKey(true))
        assertThat(RemoteBoolean(RemoteInt(1))).isEqualTo(RemoteBoolean(true))
        assertThat(RemoteBoolean(RemoteInt(0))).isEqualTo(RemoteBoolean(false))

        val named = createNamedRemoteBoolean("test", false)
        val named2 = createNamedRemoteBoolean("test2", true)
        val op = named and named2
        val key = op.cacheKey as RemoteOperationCacheKey
        assertThat(key.op.name).isEqualTo("And")
        assertThat(key.args).isEqualTo(listOf(named.cacheKey, named2.cacheKey))

        // Comparison, string-emptiness, and SelectBoolean inner intValues use a distinct
        // ToRemoteInt cacheKey matching toRemoteInt() rather than colliding with the outer boolean.
        val fa = RemoteFloat.createNamedRemoteFloat("fa", 1f)
        val floatCmp = fa.isLessThan(5f.rf)
        assertThat(floatCmp.cacheKey).isNotEqualTo(floatCmp.intValue.cacheKey)
        assertThat(floatCmp.toRemoteInt().cacheKey).isEqualTo(floatCmp.intValue.cacheKey)

        val ia = RemoteInt.createNamedRemoteInt("ia", 1)
        val intCmp = ia.isEqualTo(2.ri)
        assertThat(intCmp.cacheKey).isNotEqualTo(intCmp.intValue.cacheKey)
        assertThat(intCmp.toRemoteInt().cacheKey).isEqualTo(intCmp.intValue.cacheKey)

        val str = RemoteString.createNamedRemoteString("s", "")
        val empty = str.isEmpty
        assertThat(empty.cacheKey).isNotEqualTo(empty.intValue.cacheKey)
        assertThat(empty.toRemoteInt().cacheKey).isEqualTo(empty.intValue.cacheKey)

        val selBool = named.select(named2, !named2)
        assertThat(selBool.cacheKey).isNotEqualTo(selBool.intValue.cacheKey)
        assertThat(selBool.toRemoteInt().cacheKey).isEqualTo(selBool.intValue.cacheKey)
    }

    @Test
    fun booleanPeepholes_preserveIdentitiesAndRespectDeterminism() {
        val b = createNamedRemoteBoolean("b", true)
        assertThat(!(!b)).isEqualTo(b)
        assertThat(b and b).isEqualTo(b)
        assertThat(b or b).isEqualTo(b)
        assertThat(b xor b).isEqualTo(RemoteBoolean(false))
        assertThat(b and !b).isEqualTo(RemoteBoolean(false))
        assertThat(!b and b).isEqualTo(RemoteBoolean(false))
        assertThat(b or !b).isEqualTo(RemoteBoolean(true))
        assertThat(!b or b).isEqualTo(RemoteBoolean(true))
        assertThat(b xor !b).isEqualTo(RemoteBoolean(true))
        assertThat(b.isEqualTo(b)).isEqualTo(RemoteBoolean(true))
        assertThat(b.isEqualTo(!b)).isEqualTo(RemoteBoolean(false))
        assertThat(b.isNotEqualTo(b)).isEqualTo(RemoteBoolean(false))
        assertThat(b.isNotEqualTo(!b)).isEqualTo(RemoteBoolean(true))

        // Non-deterministic boolean expressions must not collapse x op x / x op !x / x ? x : c
        val r = rand().isLessThan(0.5f.rf)
        assertThat((r and r).hasConstantValue).isFalse()
        assertThat((r and r).cacheKey).isNotEqualTo(r.cacheKey)
        assertThat((r or r).cacheKey).isNotEqualTo(r.cacheKey)
        assertThat((r xor r).hasConstantValue).isFalse()
        assertThat((r and !r).hasConstantValue).isFalse()
        assertThat((r or !r).hasConstantValue).isFalse()
        assertThat(r.isEqualTo(r).hasConstantValue).isFalse()
        assertThat(r.isNotEqualTo(r).hasConstantValue).isFalse()
        assertThat(r.select(r, true.rb).hasConstantValue).isFalse()
        assertThat(r.select(false.rb, r).hasConstantValue).isFalse()
        assertThat(r.select(r, false.rb).cacheKey).isNotEqualTo(r.cacheKey)
        assertThat(r.select(true.rb, r).cacheKey).isNotEqualTo(r.cacheKey)
        // Single-evaluation identities on non-deterministic booleans are safe to fold
        assertThat(r.select(true.rb, false.rb)).isSameInstanceAs(r)
        assertThat(r or true.rb).isSameInstanceAs(true.rb)
        assertThat(true.rb or r).isSameInstanceAs(true.rb)
        assertThat(r or false.rb).isSameInstanceAs(r)
        assertThat(false.rb or r).isSameInstanceAs(r)
        assertThat(r and false.rb).isSameInstanceAs(false.rb)
        assertThat(false.rb and r).isSameInstanceAs(false.rb)
        assertThat(r and true.rb).isSameInstanceAs(r)
        assertThat(true.rb and r).isSameInstanceAs(r)
        assertThat(r xor false.rb).isSameInstanceAs(r)
        assertThat(false.rb xor r).isSameInstanceAs(r)
        assertThat(r xor true.rb).isEqualTo(!r)
        assertThat(true.rb xor r).isEqualTo(!r)
        assertThat(r.isEqualTo(true.rb)).isSameInstanceAs(r)
        assertThat(r.isEqualTo(false.rb)).isEqualTo(!r)
        assertThat(r.isNotEqualTo(false.rb)).isSameInstanceAs(r)
        assertThat(r.isNotEqualTo(true.rb)).isEqualTo(!r)
    }

    @Test
    fun singleSidedConstantFolding() {
        val named = createNamedRemoteBoolean("flag", false)
        val comparison = RemoteFloat.createNamedRemoteFloat("x", 0f).isGreaterThan(0f.rf)
        val mutable = MutableRemoteBoolean(false)
        val fromId = RemoteBoolean.createForId(42)
        val mutableFromId = MutableRemoteBoolean.createMutableForId(43L)
        val fromInt = RemoteBoolean.fromRemoteInt(RemoteInt.createNamedRemoteInt("raw", 1))

        for (b in listOf(named, comparison, mutable, fromId, mutableFromId, fromInt)) {
            assertThat(b or true.rb).isSameInstanceAs(true.rb)
            assertThat(true.rb or b).isSameInstanceAs(true.rb)
            assertThat(b or false.rb).isSameInstanceAs(b)
            assertThat(false.rb or b).isSameInstanceAs(b)

            assertThat(b and false.rb).isSameInstanceAs(false.rb)
            assertThat(false.rb and b).isSameInstanceAs(false.rb)
            assertThat(b and true.rb).isSameInstanceAs(b)
            assertThat(true.rb and b).isSameInstanceAs(b)

            assertThat(b xor false.rb).isSameInstanceAs(b)
            assertThat(false.rb xor b).isSameInstanceAs(b)
            assertThat(b xor true.rb).isEqualTo(!b)
            assertThat(true.rb xor b).isEqualTo(!b)

            assertThat(b.isEqualTo(true.rb)).isSameInstanceAs(b)
            assertThat(true.rb.isEqualTo(b)).isSameInstanceAs(b)
            assertThat(b.isEqualTo(false.rb)).isEqualTo(!b)
            assertThat(false.rb.isEqualTo(b)).isEqualTo(!b)

            assertThat(b.isNotEqualTo(false.rb)).isSameInstanceAs(b)
            assertThat(false.rb.isNotEqualTo(b)).isSameInstanceAs(b)
            assertThat(b.isNotEqualTo(true.rb)).isEqualTo(!b)
            assertThat(true.rb.isNotEqualTo(b)).isEqualTo(!b)
        }

        // Partial substitution via transform folds absorbed connectives immediately
        val x = RemoteFloat.createNamedRemoteFloat("x", 0f)
        val orExpr = named or x.isGreaterThan(0f.rf)
        assertThat(orExpr.transform { if (it == x) 1f.rf else null }).isSameInstanceAs(true.rb)
        assertThat(orExpr.transform { if (it == x) 0f.rf else null }).isEqualTo(named)

        val andExpr = named and x.isGreaterThan(0f.rf)
        assertThat(andExpr.transform { if (it == x) 0f.rf else null }).isSameInstanceAs(false.rb)
        assertThat(andExpr.transform { if (it == x) 1f.rf else null }).isEqualTo(named)
    }

    @Test
    fun computeRequiredCodePointSet_true() {
        val bool = RemoteBoolean(true)
        val str = bool.select(RemoteString("A"), RemoteString("B"))

        assertThat(str.computeRequiredCodePointSet(creationState)).containsExactly("A")
    }

    @Test
    fun computeRequiredCodePointSet_false() {
        val bool = RemoteBoolean(false)
        val str = bool.select(RemoteString("A"), RemoteString("B"))

        assertThat(str.computeRequiredCodePointSet(creationState)).containsExactly("B")
    }

    @Test
    fun computeRequiredCodePointSet_dynamic() {
        val bool = createNamedRemoteBoolean("test", true)
        val str = bool.select(RemoteString("A"), RemoteString("B"))

        assertThat(str.computeRequiredCodePointSet(creationState)).containsExactly("A", "B")
    }

    @Test
    fun mutableRemoteBoolean_smokeTest() {
        val mutableBool = MutableRemoteBoolean(true)
        val resultId = creationState.getId(mutableBool)
        assertThat(resultId).isGreaterThan(0)
    }

    @Test
    fun toString_logicalAnd() {
        val a = createNamedRemoteBoolean("a", true)
        val b = createNamedRemoteBoolean("b", false)
        val expr = a and b
        assertThat(expr.toString()).isEqualTo("user:a and user:b")
    }

    @Test
    fun toString_logicalOr() {
        val a = createNamedRemoteBoolean("a", true)
        val b = createNamedRemoteBoolean("b", false)
        val expr = a or b
        assertThat(expr.toString()).isEqualTo("user:a or user:b")
    }

    @Test
    fun toString_logicalXor() {
        val a = createNamedRemoteBoolean("a", true)
        val b = createNamedRemoteBoolean("b", false)
        val expr = a xor b
        assertThat(expr.toString()).isEqualTo("user:a xor user:b")
    }

    @Test
    fun toString_select() {
        val b = createNamedRemoteBoolean("b", true)
        val selectStr = b.select(RemoteString("yes"), RemoteString("no"))
        assertThat(selectStr.toString()).isEqualTo("""user:b ? "yes" : "no"""")

        val selectInt = b.select(RemoteInt(10), RemoteInt(20))
        assertThat(selectInt.toString()).isEqualTo("user:b ? 10 : 20")
    }

    @Test
    fun toString_not() {
        val b = createNamedRemoteBoolean("b", true)
        assertThat((!b).toString()).isEqualTo("!user:b")
    }

    @Test
    fun toString_contextVariable() {
        val continuousSecFloat = RemoteTimeVariables.continuousSeconds
        val boolExpr = continuousSecFloat.toRemoteInt().isGreaterThan(0.ri)
        assertThat(boolExpr.toString()).isEqualTo("context:continuous_sec.toRemoteInt() > 0")
    }

    @Test
    fun toString_constant() {
        val bTrue = RemoteBoolean(true)
        val bFalse = RemoteBoolean(false)
        assertThat(bTrue.toString()).isEqualTo("true")
        assertThat(bFalse.toString()).isEqualTo("false")
    }

    @Test
    fun select_alwaysZeroExpression() {
        val interactiveState = createNamedRemoteBoolean("interactive_state", false)
        val term1 = interactiveState.select(255f.rf, 0f.rf) // Non-constant
        val term2 = interactiveState.select(0f.rf, 0f.rf) // Constant
        val expr = (term1 / 255f.rf) * (term2 / 255f.rf)

        assertThat(expr.constantValueOrNull).isEqualTo(0f)
        assertThat(expr.hasConstantValue).isTrue()

        val exprId = creationState.getId(expr)
        makeAndPaintCoreDocument()
        assertThat(context.getFloat(exprId)).isEqualTo(0f)

        // Even with override, it should always be 0
        makeAndUpdateCoreDocument { context.setNamedIntegerOverride("USER:interactive_state", 1) }
        assertThat(context.getFloat(exprId)).isEqualTo(0f)
    }

    @Test
    fun select_notConstantExpression() {
        val interactiveState = createNamedRemoteBoolean("interactive_state", false)
        val term = interactiveState.select(255f.rf, 0f.rf) // Non-constant
        val expr = (term / 255f.rf) * (term / 255f.rf)

        assertThat(expr.constantValueOrNull).isNull()
        assertThat(expr.hasConstantValue).isFalse()

        val exprId = creationState.getId(expr)
        makeAndPaintCoreDocument()
        // Default value: interactive_state is false, so select(255, 0) is 0
        // (0 / 255) * (0 / 255) = 0
        assertThat(context.getFloat(exprId)).isEqualTo(0f)

        // Override: interactive_state is true, so select(255, 0) is 255
        // (255 / 255) * (255 / 255) = 1
        makeAndUpdateCoreDocument { context.setNamedIntegerOverride("USER:interactive_state", 1) }
        assertThat(context.getFloat(exprId)).isEqualTo(1f)
    }

    @Test
    fun equality_readOnlyAndMutableOverSameMutableInt_notEqual() {
        val id = 42L
        val mutableInt = MutableRemoteInt.createMutableForId(id)
        val readOnly = RemoteBoolean(mutableInt)
        val mutable = MutableRemoteBoolean.createMutableForId(id)

        assertThat(readOnly).isNotEqualTo(mutable)
        assertThat(mutable).isNotEqualTo(readOnly)
        assertThat(mutable).isEqualTo(MutableRemoteBoolean.createMutableForId(id))
        assertThat(mutable.hashCode())
            .isEqualTo(MutableRemoteBoolean.createMutableForId(id).hashCode())
        assertThat(MutableRemoteBoolean(false)).isNotEqualTo(MutableRemoteBoolean(false))
    }

    @Test
    fun comparisonSelect_canonicalizesCacheKeyWithSelectIfHelpers() {
        val fa = RemoteFloat.createNamedRemoteFloat("fa", 1f)
        val fb = RemoteFloat.createNamedRemoteFloat("fb", 2f)

        assertThat(fa.isLessThan(fb).select(10f.rf, 20f.rf))
            .isEqualTo(selectIfLt(fa, fb, 10f.rf, 20f.rf))
        assertThat(fa.isLessThanOrEqualTo(fb).select(10f.rf, 20f.rf))
            .isEqualTo(selectIfLe(fa, fb, 10f.rf, 20f.rf))
        assertThat(fa.isGreaterThan(fb).select(10f.rf, 20f.rf))
            .isEqualTo(selectIfGt(fa, fb, 10f.rf, 20f.rf))
        assertThat(fa.isGreaterThanOrEqualTo(fb).select(10f.rf, 20f.rf))
            .isEqualTo(selectIfGe(fa, fb, 10f.rf, 20f.rf))
        assertThat(fa.isEqualTo(fb).select(10f.rf, 20f.rf))
            .isEqualTo(
                SelectFloatCondition.FloatComparison(fa, fb, FloatComparisonOp.EQ)
                    .createSelect(10f.rf, 20f.rf)
            )
        assertThat(fa.isNotEqualTo(fb).select(10f.rf, 20f.rf))
            .isEqualTo(
                SelectFloatCondition.FloatComparison(fa, fb, FloatComparisonOp.NE)
                    .createSelect(10f.rf, 20f.rf)
            )

        val ia = RemoteInt.createNamedRemoteInt("ia", 1)
        val ib = RemoteInt.createNamedRemoteInt("ib", 2)

        assertThat(ia.isLessThan(ib).select(10.ri, 20.ri))
            .isEqualTo(selectIfLt(ia, ib, 10.ri, 20.ri))
        assertThat(ia.isLessThanOrEqualTo(ib).select(10.ri, 20.ri))
            .isEqualTo(selectIfLe(ia, ib, 10.ri, 20.ri))
        assertThat(ia.isGreaterThan(ib).select(10.ri, 20.ri))
            .isEqualTo(selectIfGt(ia, ib, 10.ri, 20.ri))
        assertThat(ia.isGreaterThanOrEqualTo(ib).select(10.ri, 20.ri))
            .isEqualTo(selectIfGe(ia, ib, 10.ri, 20.ri))
        assertThat(ia.isEqualTo(ib).select(10.ri, 20.ri))
            .isEqualTo(
                SelectIntCondition.IntComparison(ia, ib, IntComparisonOp.EQ)
                    .createSelect(10.ri, 20.ri)
            )
        assertThat(ia.isNotEqualTo(ib).select(10.ri, 20.ri))
            .isEqualTo(
                SelectIntCondition.IntComparison(ia, ib, IntComparisonOp.NE)
                    .createSelect(10.ri, 20.ri)
            )
    }

    private fun makeAndPaintCoreDocument() =
        CoreDocument().apply {
            val buffer = creationState.document.buffer
            buffer.buffer.index = 0
            initFromBuffer(buffer)
            paint(context, 0)
        }

    private fun makeAndUpdateCoreDocument(
        buffer: RemoteComposeBuffer? = null,
        runAfterInit: (CoreDocument) -> Unit = {},
    ) =
        CoreDocument().apply {
            val buffer = buffer ?: creationState.document.buffer
            buffer.buffer.index = 0
            initFromBuffer(buffer)
            initializeContext(context)

            runAfterInit(this)

            for (op in operations) {
                if (op is VariableSupport) {
                    op.updateVariables(context)
                }
                op.apply(context)
            }
        }

    private companion object {
        private const val COLOR_RED = 0xFFFF0000.toInt()
        private const val COLOR_GREEN = 0xFF00FF00.toInt()
    }
}
