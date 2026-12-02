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

package androidx.compose.remote.creation.compose.state

import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.creation.compose.state.RemoteFloat.Companion.createNamedRemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteInt.Companion.createNamedRemoteInt
import androidx.compose.remote.document.NanEncoding
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class RpnLoweringPeepholesTest {

    private fun assertAllApi6FloatOpcodes(array: FloatArray) {
        for (v in array) {
            if (AnimatedFloatExpression.isMathOperator(v)) {
                val offset = NanEncoding.idFromNan(v) - AnimatedFloatExpression.OFFSET
                assertThat(offset).isLessThan(50)
            }
        }
    }

    private fun evalFloat(
        creationState: RemoteComposeCreationState,
        id: Int,
        overrides: Map<String, Float> = emptyMap(),
    ): Float {
        val context = TestRemoteContext()
        context.loadDocument(creationState) {
            for ((name, v) in overrides) {
                context.setNamedFloatOverride("USER:$name", v)
            }
        }
        return context.getFloat(id)
    }

    private fun evalFloat(
        expr: RemoteFloat,
        overrides: Map<String, Float> = emptyMap(),
        creationState: RemoteComposeCreationState = testCreationState(),
    ): Float {
        val id = creationState.getId(expr)
        return evalFloat(creationState, id, overrides)
    }

    private fun evalInt(
        creationState: RemoteComposeCreationState,
        id: Int,
        overrides: Map<String, Int> = emptyMap(),
    ): Int {
        val context = TestRemoteContext()
        context.loadDocument(creationState) {
            for ((name, v) in overrides) {
                context.setNamedIntegerOverride("USER:$name", v)
            }
        }
        return context.getInteger(id)
    }

    private fun evalInt(
        expr: RemoteInt,
        overrides: Map<String, Int> = emptyMap(),
        creationState: RemoteComposeCreationState = testCreationState(),
    ): Int {
        val id = creationState.getId(expr)
        return evalInt(creationState, id, overrides)
    }

    // region CL 7: API-6 RPN Instruction Selection

    @Test
    fun floatLowering_constMinusVar_emitsSubAndPreservesSharedNegation() {
        val x = createNamedRemoteFloat("x", 4f)
        val expr = 10f.rf - x

        val cs1 = testCreationState()
        val arr = expr.arrayForCreationState(cs1)
        assertThat(arr).hasLength(3)
        assertThat(arr[0]).isEqualTo(10f)
        assertThat(arr[2].toRawBits()).isEqualTo(AnimatedFloatExpression.SUB.toRawBits())
        assertThat(evalFloat(expr)).isEqualTo(6f)

        // When `-x` is already written to the document, reuse its reference rather than
        // re-emitting.
        val sharedNeg = -x
        val cs2 = testCreationState()
        cs2.getId(sharedNeg)
        val sharedSum = sharedNeg + 10f
        val sharedArr = sharedSum.arrayForCreationState(cs2)
        assertThat(sharedArr).hasLength(3)
        assertThat(sharedArr[2].toRawBits()).isEqualTo(AnimatedFloatExpression.ADD.toRawBits())
        val sharedId = cs2.getId(sharedSum)
        assertThat(evalFloat(cs2, sharedId)).isEqualTo(6f)
    }

    @Test
    fun floatLowering_mad_fusesProductAndPowerOfTwoReciprocalWhilePreservingCse() {
        val x = createNamedRemoteFloat("x", 3f)
        val y = createNamedRemoteFloat("y", 4f)
        val z = createNamedRemoteFloat("z", 5f)

        val mad1 = (x * y) + z
        val arrMad1 = mad1.arrayForCreationState(testCreationState())
        assertThat(arrMad1).hasLength(4)
        assertThat(arrMad1[3].toRawBits()).isEqualTo(AnimatedFloatExpression.MAD.toRawBits())
        assertThat(evalFloat(mad1)).isEqualTo(17f)

        val mad2 = z + (x * y)
        val arrMad2 = mad2.arrayForCreationState(testCreationState())
        assertThat(arrMad2).hasLength(4)
        assertThat(arrMad2[3].toRawBits()).isEqualTo(AnimatedFloatExpression.MAD.toRawBits())
        assertThat(evalFloat(mad2)).isEqualTo(17f)

        val madSub = (x * y) - 2f
        val arrMadSub = madSub.arrayForCreationState(testCreationState())
        assertThat(arrMadSub).hasLength(4)
        assertThat(arrMadSub[2]).isEqualTo(-2f)
        assertThat(arrMadSub[3].toRawBits()).isEqualTo(AnimatedFloatExpression.MAD.toRawBits())
        assertThat(evalFloat(madSub)).isEqualTo(10f)

        val divPow2Mad = (x / 2f) + z
        val arrDivMad = divPow2Mad.arrayForCreationState(testCreationState())
        assertThat(arrDivMad).hasLength(4)
        assertThat(arrDivMad[1]).isEqualTo(0.5f)
        assertThat(arrDivMad[3].toRawBits()).isEqualTo(AnimatedFloatExpression.MAD.toRawBits())
        assertAllApi6FloatOpcodes(arrDivMad)
        assertThat(evalFloat(divPow2Mad)).isEqualTo(6.5f)

        val divPow2SubMad = (x / 4f) - 1f
        val arrDivSubMad = divPow2SubMad.arrayForCreationState(testCreationState())
        assertThat(arrDivSubMad).hasLength(4)
        assertThat(arrDivSubMad[1]).isEqualTo(0.25f)
        assertThat(arrDivSubMad[2]).isEqualTo(-1f)
        assertThat(arrDivSubMad[3].toRawBits()).isEqualTo(AnimatedFloatExpression.MAD.toRawBits())
        assertAllApi6FloatOpcodes(arrDivSubMad)
        assertThat(evalFloat(divPow2SubMad)).isEqualTo(-0.25f)

        // Power-of-two divisor whose reciprocal is subnormal (`2^127`) MUST NOT fuse into MAD.
        val subnormalRecipDiv = (x / Float.fromBits(0x7F000000)) + z
        val arrSubnormalRecip = subnormalRecipDiv.arrayForCreationState(testCreationState())
        assertThat(arrSubnormalRecip).hasLength(5)
        assertThat(arrSubnormalRecip[2].toRawBits())
            .isEqualTo(AnimatedFloatExpression.DIV.toRawBits())

        // Non-power-of-two divisor MUST NOT convert division to approximate reciprocal in MAD.
        val divNonPow2 = (x / 3f) + z
        val arrDivNonPow2 = divNonPow2.arrayForCreationState(testCreationState())
        assertThat(arrDivNonPow2).hasLength(5)
        assertThat(arrDivNonPow2[2].toRawBits()).isEqualTo(AnimatedFloatExpression.DIV.toRawBits())

        // Shared product preserves CSE reference instead of fusing MAD, and evaluates identically.
        val sharedProd = x * y
        val csShared = testCreationState()
        csShared.getId(sharedProd)
        val sharedMad = sharedProd + z
        val sharedMadArr = sharedMad.arrayForCreationState(csShared)
        assertThat(sharedMadArr).hasLength(3)
        assertThat(sharedMadArr[2].toRawBits()).isEqualTo(AnimatedFloatExpression.ADD.toRawBits())
        assertThat(evalFloat(csShared, csShared.getId(sharedMad))).isEqualTo(17f)
    }

    @Test
    fun floatLowering_squareAndSquareSum_emitCompactApi6Opcodes() {
        val x = createNamedRemoteFloat("x", 3f)
        val y = createNamedRemoteFloat("y", 4f)

        // `x * x` and `pow(x, 2f)` -> SQUARE (2 tokens)
        val sq = x * x
        val arrSq = sq.arrayForCreationState(testCreationState())
        assertThat(arrSq).hasLength(2)
        assertThat(arrSq[1].toRawBits()).isEqualTo(AnimatedFloatExpression.SQUARE.toRawBits())
        assertAllApi6FloatOpcodes(arrSq)
        assertThat(evalFloat(sq)).isEqualTo(9f)

        val powSq = pow(x, 2f)
        val arrPowSq = powSq.arrayForCreationState(testCreationState())
        assertThat(arrPowSq).hasLength(2)
        assertThat(arrPowSq[1].toRawBits()).isEqualTo(AnimatedFloatExpression.SQUARE.toRawBits())
        assertThat(evalFloat(powSq)).isEqualTo(9f)

        // Non-deterministic `rand() * rand()` MUST NOT lower to SQUARE.
        val randProd = rand() * rand()
        val arrRandProd = randProd.arrayForCreationState(testCreationState())
        assertThat(arrRandProd).hasLength(3)
        assertThat(arrRandProd[2].toRawBits()).isEqualTo(AnimatedFloatExpression.MUL.toRawBits())

        // `(x * x) + (y * y)` and `pow(x, 2f) + pow(y, 2f)` -> SQUARE_SUM (3 tokens)
        val sqSum = (x * x) + (y * y)
        val arrSqSum = sqSum.arrayForCreationState(testCreationState())
        assertThat(arrSqSum).hasLength(3)
        assertThat(arrSqSum[2].toRawBits())
            .isEqualTo(AnimatedFloatExpression.SQUARE_SUM.toRawBits())
        assertAllApi6FloatOpcodes(arrSqSum)
        assertThat(evalFloat(sqSum)).isEqualTo(25f)

        val powSqSum = pow(x, 2f) + pow(y, 2f)
        val arrPowSqSum = powSqSum.arrayForCreationState(testCreationState())
        assertThat(arrPowSqSum).hasLength(3)
        assertThat(arrPowSqSum[2].toRawBits())
            .isEqualTo(AnimatedFloatExpression.SQUARE_SUM.toRawBits())
        assertThat(evalFloat(powSqSum)).isEqualTo(25f)

        // Shared square preserves CSE reference instead of fusing SQUARE_SUM.
        val sharedSq = x * x
        val csSharedSq = testCreationState()
        csSharedSq.getId(sharedSq)
        val sharedSqSum = sharedSq + (y * y)
        val sharedSqSumArr = sharedSqSum.arrayForCreationState(csSharedSq)
        assertThat(sharedSqSumArr.last().toRawBits())
            .isEqualTo(AnimatedFloatExpression.ADD.toRawBits())
        assertThat(evalFloat(csSharedSq, csSharedSq.getId(sharedSqSum))).isEqualTo(25f)
    }

    @Test
    fun floatLowering_stepAndZeroComparisonSubElision() {
        val x = createNamedRemoteFloat("x", 3f)
        val y = createNamedRemoteFloat("y", 1f)

        // `selectIfGt(x, y, 1f, 0f)` & `selectIfLt(x, y, 1f, 0f)` -> STEP (3 tokens instead of 6)
        val gtStep = selectIfGt(x, y, 1f.rf, 0f.rf)
        val gtArr = gtStep.arrayForCreationState(testCreationState())
        assertThat(gtArr).hasLength(3)
        assertThat(gtArr[2].toRawBits()).isEqualTo(AnimatedFloatExpression.STEP.toRawBits())
        assertThat(evalFloat(gtStep, overrides = mapOf("x" to 3f, "y" to 1f))).isEqualTo(1f)
        assertThat(evalFloat(gtStep, overrides = mapOf("x" to 1f, "y" to 1f))).isEqualTo(0f)
        val neg = createNamedRemoteFloat("neg", -1f)
        assertThat(evalFloat(selectIfGt(sqrt(neg), y, 1f.rf, 0f.rf))).isEqualTo(0f)

        val ltStep = selectIfLt(x, y, 1f.rf, 0f.rf)
        val ltArr = ltStep.arrayForCreationState(testCreationState())
        assertThat(ltArr).hasLength(3)
        assertThat(ltArr[2].toRawBits()).isEqualTo(AnimatedFloatExpression.STEP.toRawBits())
        assertAllApi6FloatOpcodes(ltArr)
        assertThat(evalFloat(ltStep, overrides = mapOf("x" to 1f, "y" to 3f))).isEqualTo(1f)
        assertThat(evalFloat(ltStep, overrides = mapOf("x" to 3f, "y" to 3f))).isEqualTo(0f)

        // `-0.0f` false branch MUST NOT lower to STEP (which always returns `+0.0f`).
        val negZeroSelect = selectIfGt(x, y, 1f.rf, (-0.0f).rf)
        val negZeroArr = negZeroSelect.arrayForCreationState(testCreationState())
        assertThat(negZeroArr.last().toRawBits())
            .isEqualTo(AnimatedFloatExpression.IFELSE.toRawBits())
        assertThat(evalFloat(negZeroSelect, overrides = mapOf("x" to 1f, "y" to 3f)).toRawBits())
            .isEqualTo((-0.0f).toRawBits())

        // Zero-comparison SUB elision: `x > 0f ? 10 : 20` emits `[20, 10, x, IFELSE]` (4 tokens)
        val gtZero = selectIfGt(x, 0f.rf, 10f.rf, 20f.rf)
        val gtZeroArr = gtZero.arrayForCreationState(testCreationState())
        assertThat(gtZeroArr).hasLength(4)
        assertThat(gtZeroArr[3].toRawBits()).isEqualTo(AnimatedFloatExpression.IFELSE.toRawBits())
        assertThat(evalFloat(gtZero, overrides = mapOf("x" to 1f))).isEqualTo(10f)
        assertThat(evalFloat(gtZero, overrides = mapOf("x" to 0f))).isEqualTo(20f)
        assertThat(evalFloat(gtZero, overrides = mapOf("x" to -1f))).isEqualTo(20f)

        // Zero-comparison EQ elision: `x == 0f ? 10 : 20` emits `[10, 20, x, ABS, IFELSE]` (5
        // tokens)
        val eqZero = x.isEqualTo(0f.rf).select(10f.rf, 20f.rf)
        val eqZeroArr = eqZero.arrayForCreationState(testCreationState())
        assertThat(eqZeroArr).hasLength(5)
        assertThat(eqZeroArr[3].toRawBits()).isEqualTo(AnimatedFloatExpression.ABS.toRawBits())
        assertThat(evalFloat(eqZero, overrides = mapOf("x" to 0f))).isEqualTo(10f)
        assertThat(evalFloat(eqZero, overrides = mapOf("x" to -0f))).isEqualTo(10f)
        assertThat(evalFloat(eqZero, overrides = mapOf("x" to -2f))).isEqualTo(20f)
    }

    @Test
    fun floatLowering_compositeOpsPreserveWrittenReferences() {
        val x = createNamedRemoteFloat("x", 3f)
        val y = createNamedRemoteFloat("y", 1f)

        val sharedExpr = sin(x) + y
        val cs = testCreationState()
        cs.getId(sharedExpr)
        assertThat(lerp(0f, 10f, sharedExpr).arrayForCreationState(cs)).hasLength(3)
        assertThat(lerp(2f, 10f, sharedExpr).arrayForCreationState(cs)).hasLength(4)
        assertThat(clamp(sharedExpr, 0f, 10f).arrayForCreationState(cs)).hasLength(4)
        assertThat(mad(sharedExpr, y, 1f.rf).arrayForCreationState(cs)).hasLength(4)
        assertThat(randRange(sharedExpr, y).arrayForCreationState(cs)).hasLength(3)
    }

    @Test
    fun floatLowering_nonDeterministicComparisonsDoNotShareExpressionId() {
        val cs = testCreationState()
        val cmp1 = rand().isGreaterThan(0.5f.rf)
        val cmp2 = (0.5f.rf).isLessThan(rand())
        val id1 = cmp1.intValue.arrayForCreationState(cs).single()
        val id2 = cmp2.intValue.arrayForCreationState(cs).single()
        assertThat(id1).isNotEqualTo(id2)
    }

    @Test
    fun intLowering_constMinusVarIncrAndDecr() {
        val x = createNamedRemoteInt("x", 5)

        // `10 - x` -> `[10, x, OP_SUB]` (3 tokens instead of 4)
        val subArr = (10.ri - x).arrayForCreationState(testCreationState())
        assertThat(subArr).hasLength(3)
        assertThat(subArr[0]).isEqualTo(10L)
        assertThat(subArr[2]).isEqualTo(OP_SUB)
        assertThat(evalInt(10.ri - x)).isEqualTo(5)

        // `x + 1` / `1 + x` -> `[x, OP_INCR]` and `x - 1` -> `[x, OP_DECR]` (2 tokens, exact)
        val incrArr = (x + 1).arrayForCreationState(testCreationState())
        assertThat(incrArr).hasLength(2)
        assertThat(incrArr[1]).isEqualTo(OP_INCR)
        assertThat((1.ri + x).arrayForCreationState(testCreationState())).hasLength(2)
        assertThat(evalInt(x + 1, overrides = mapOf("x" to Int.MAX_VALUE))).isEqualTo(Int.MIN_VALUE)

        val decrArr = (x - 1).arrayForCreationState(testCreationState())
        assertThat(decrArr).hasLength(2)
        assertThat(decrArr[1]).isEqualTo(OP_DECR)
        assertThat(evalInt(x - 1, overrides = mapOf("x" to Int.MIN_VALUE))).isEqualTo(Int.MAX_VALUE)
    }

    @Test
    fun intLowering_madAndZeroComparisonElision() {
        val x = createNamedRemoteInt("x", 5)
        val y = createNamedRemoteInt("y", 3)
        val z = createNamedRemoteInt("z", 7)

        val madArr = ((x * y) + z).arrayForCreationState(testCreationState())
        assertThat(madArr).hasLength(4)
        assertThat(madArr[3]).isEqualTo(OP_MAD)
        assertThat(evalInt((x * y) + z)).isEqualTo(22)

        val madRhsArr = (z + (x * y)).arrayForCreationState(testCreationState())
        assertThat(madRhsArr).hasLength(4)
        assertThat(madRhsArr[3]).isEqualTo(OP_MAD)
        assertThat(evalInt(z + (x * y))).isEqualTo(22)

        // Shared Int product preserves CSE reference instead of fusing OP_MAD, and evaluates right.
        val sharedIntProd = x * y
        val csSharedInt = testCreationState()
        csSharedInt.getId(sharedIntProd)
        val sharedIntMad = sharedIntProd + z
        val sharedIntMadArr = sharedIntMad.arrayForCreationState(csSharedInt)
        assertThat(sharedIntMadArr).hasLength(3)
        assertThat(sharedIntMadArr[2]).isEqualTo(OP_ADD)
        assertThat(evalInt(csSharedInt, csSharedInt.getId(sharedIntMad))).isEqualTo(22)

        val madSubArr = ((x * y) - 2).arrayForCreationState(testCreationState())
        assertThat(madSubArr).hasLength(4)
        assertThat(madSubArr[2]).isEqualTo(-2L)
        assertThat(madSubArr[3]).isEqualTo(OP_MAD)
        assertThat(evalInt((x * y) - 2)).isEqualTo(13)

        val madMinSub = (x * y) - Int.MIN_VALUE
        assertThat(evalInt(madMinSub)).isEqualTo(15 - Int.MIN_VALUE)

        // Zero-comparison OP_SUB elision
        val gtZero = selectIfGt(x, 0.ri, 10.ri, 20.ri)
        val gtZeroArr = gtZero.arrayForCreationState(testCreationState())
        assertThat(gtZeroArr).hasLength(4)
        assertThat(gtZeroArr[3]).isEqualTo(OP_IFELSE)
        assertThat(evalInt(gtZero, overrides = mapOf("x" to 1))).isEqualTo(10)
        assertThat(evalInt(gtZero, overrides = mapOf("x" to 0))).isEqualTo(20)
        assertThat(evalInt(gtZero, overrides = mapOf("x" to Int.MIN_VALUE))).isEqualTo(20)

        val eqZero = x.isEqualTo(0.ri).select(10.ri, 20.ri)
        val eqZeroArr = eqZero.arrayForCreationState(testCreationState())
        assertThat(eqZeroArr).hasLength(5)
        assertThat(eqZeroArr[3]).isEqualTo(OP_ABS)
        assertThat(evalInt(eqZero, overrides = mapOf("x" to 0))).isEqualTo(10)
        assertThat(evalInt(eqZero, overrides = mapOf("x" to -5))).isEqualTo(20)
    }

    @Test
    fun writeFloatToDocument_doesNotDeduplicateCanonicalizedNonDeterministicRpn() {
        val a = createNamedRemoteFloat("a", 2f)
        val b = createNamedRemoteFloat("b", 3f)
        val cs = testCreationState()

        val mad1 = (a * b) + rand()
        val mad2 = rand() + (a * b)
        assertThat(cs.getId(mad1)).isNotEqualTo(cs.getId(mad2))

        val step1 = selectIfGt(rand(), 0.5f.rf, 1f.rf, 0f.rf)
        val step2 = selectIfLt(0.5f.rf, rand(), 1f.rf, 0f.rf)
        assertThat(cs.getId(step1)).isNotEqualTo(cs.getId(step2))
    }

    // endregion

}
