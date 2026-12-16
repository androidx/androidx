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

import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.creation.compose.capture.RemoteDensity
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
        val sharedSum = sharedNeg + 10f.rf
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

        val madSub = (x * y) - 2f.rf
        val arrMadSub = madSub.arrayForCreationState(testCreationState())
        assertThat(arrMadSub).hasLength(4)
        assertThat(arrMadSub[2]).isEqualTo(-2f)
        assertThat(arrMadSub[3].toRawBits()).isEqualTo(AnimatedFloatExpression.MAD.toRawBits())
        assertThat(evalFloat(madSub)).isEqualTo(10f)

        val divPow2Mad = (x / 2f.rf) + z
        val arrDivMad = divPow2Mad.arrayForCreationState(testCreationState())
        assertThat(arrDivMad).hasLength(4)
        assertThat(arrDivMad[1]).isEqualTo(0.5f)
        assertThat(arrDivMad[3].toRawBits()).isEqualTo(AnimatedFloatExpression.MAD.toRawBits())
        assertAllApi6FloatOpcodes(arrDivMad)
        assertThat(evalFloat(divPow2Mad)).isEqualTo(6.5f)

        val divPow2SubMad = (x / 4f.rf) - 1f.rf
        val arrDivSubMad = divPow2SubMad.arrayForCreationState(testCreationState())
        assertThat(arrDivSubMad).hasLength(4)
        assertThat(arrDivSubMad[1]).isEqualTo(0.25f)
        assertThat(arrDivSubMad[2]).isEqualTo(-1f)
        assertThat(arrDivSubMad[3].toRawBits()).isEqualTo(AnimatedFloatExpression.MAD.toRawBits())
        assertAllApi6FloatOpcodes(arrDivSubMad)
        assertThat(evalFloat(divPow2SubMad)).isEqualTo(-0.25f)

        // Power-of-two divisor whose reciprocal is subnormal (`2^127`) MUST NOT fuse into MAD.
        val subnormalRecipDiv = (x / Float.fromBits(0x7F000000).rf) + z
        val arrSubnormalRecip = subnormalRecipDiv.arrayForCreationState(testCreationState())
        assertThat(arrSubnormalRecip).hasLength(5)
        assertThat(arrSubnormalRecip[2].toRawBits())
            .isEqualTo(AnimatedFloatExpression.DIV.toRawBits())

        // Non-power-of-two divisor MUST NOT convert division to approximate reciprocal in MAD.
        val divNonPow2 = (x / 3f.rf) + z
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
        val incrArr = (x + 1.ri).arrayForCreationState(testCreationState())
        assertThat(incrArr).hasLength(2)
        assertThat(incrArr[1]).isEqualTo(OP_INCR)
        assertThat((1.ri + x).arrayForCreationState(testCreationState())).hasLength(2)
        assertThat(evalInt(x + 1.ri, overrides = mapOf("x" to Int.MAX_VALUE)))
            .isEqualTo(Int.MIN_VALUE)

        val decrArr = (x - 1.ri).arrayForCreationState(testCreationState())
        assertThat(decrArr).hasLength(2)
        assertThat(decrArr[1]).isEqualTo(OP_DECR)
        assertThat(evalInt(x - 1.ri, overrides = mapOf("x" to Int.MIN_VALUE)))
            .isEqualTo(Int.MAX_VALUE)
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

        val madSubArr = ((x * y) - 2.ri).arrayForCreationState(testCreationState())
        assertThat(madSubArr).hasLength(4)
        assertThat(madSubArr[2]).isEqualTo(-2L)
        assertThat(madSubArr[3]).isEqualTo(OP_MAD)
        assertThat(evalInt((x * y) - 2.ri)).isEqualTo(13)

        val madMinSub = (x * y) - Int.MIN_VALUE.ri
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
        assertThat(eqZeroArr).hasLength(6)
        assertThat(eqZeroArr[3]).isEqualTo(OP_SIGN)
        assertThat(eqZeroArr[4]).isEqualTo(OP_ABS)
        assertThat(eqZeroArr[5]).isEqualTo(OP_IFELSE)
        assertThat(evalInt(eqZero, overrides = mapOf("x" to 0))).isEqualTo(10)
        assertThat(evalInt(eqZero, overrides = mapOf("x" to -5))).isEqualTo(20)
        assertThat(evalInt(eqZero, overrides = mapOf("x" to Int.MIN_VALUE))).isEqualTo(20)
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

    // region CL 8: Lowering-Time Constant Folding

    @Test
    fun loweringConstFold_densityFloatArithmeticSelectAndConversion() {
        val cs = testCreationState(remoteDensity = RemoteDensity(2.5f.rf, 1f.rf))
        val densityPx = 1.rdp.toPx()
        assertThat(densityPx.constantValueOrNull).isNull()

        assertThat(cs.getFloatId(densityPx * 10f.rf)).isEqualTo(25f)
        assertThat(cs.getFloatId(densityPx + 1f.rf)).isEqualTo(3.5f)
        assertThat(cs.getFloatId(-densityPx)).isEqualTo(-2.5f)
        assertThat(cs.getFloatId((-densityPx).absoluteValue)).isEqualTo(2.5f)
        assertThat(cs.getFloatId(densityPx * 10f.rf + 5f.rf)).isEqualTo(30f)
        assertThat(cs.getFloatId(selectIfLt(densityPx, 3f.rf, 10f.rf, 20f.rf))).isEqualTo(10f)
        assertThat(densityPx.toRemoteInt().arrayForCreationState(cs)).isEqualTo(longArrayOf(2L))
        assertThat((-densityPx).toRemoteInt().arrayForCreationState(cs)).isEqualTo(longArrayOf(-2L))
        assertThat((densityPx.toRemoteInt() + 5.ri).arrayForCreationState(cs))
            .isEqualTo(longArrayOf(7L))
        assertThat(cs.getFloatId((densityPx.toRemoteInt() + 5.ri).toRemoteFloat())).isEqualTo(7f)
        assertThat(densityPx.isEqualTo(2.5f.rf).intValue.arrayForCreationState(cs))
            .isEqualTo(longArrayOf(1L))
        assertThat((!densityPx.isEqualTo(2.5f.rf)).intValue.arrayForCreationState(cs))
            .isEqualTo(longArrayOf(0L))

        // Select with dynamic branches short-circuits dead branch WITHOUT registering it in doc.
        val dynX = createNamedRemoteFloat("dynX", 7f)
        val deadY = createNamedRemoteFloat("deadY", 9f)
        assertThat(selectIfLt(densityPx, 3f.rf, dynX, deadY).arrayForCreationState(cs))
            .isEqualTo(dynX.arrayForCreationState(cs))
        assertThat(deadY.hasBeenWrittenToDoc(cs)).isFalse()
        assertThat(cs.floatArrayCache.containsKey(deadY.cacheKey)).isFalse()

        val deadY2 = createNamedRemoteFloat("deadY2", 11f)
        assertThat(densityPx.isEqualTo(2.5f.rf).select(dynX, deadY2).arrayForCreationState(cs))
            .isEqualTo(dynX.arrayForCreationState(cs))
        assertThat(deadY2.hasBeenWrittenToDoc(cs)).isFalse()
        assertThat(cs.floatArrayCache.containsKey(deadY2.cacheKey)).isFalse()

        // BooleanCondition false-branch short-circuiting also skips the dead true branch.
        val deadTrue = createNamedRemoteFloat("deadTrue", 13f)
        assertThat(densityPx.isEqualTo(99f.rf).select(deadTrue, dynX).arrayForCreationState(cs))
            .isEqualTo(dynX.arrayForCreationState(cs))
        assertThat(deadTrue.hasBeenWrittenToDoc(cs)).isFalse()
        assertThat(cs.floatArrayCache.containsKey(deadTrue.cacheKey)).isFalse()

        // Float div/rem by lowering-time zero: `2.5f / 0f -> +Inf`, while `0f / 0f` and `2.5f % 0f`
        // evaluate to NaN and must remain unfolded.
        val zeroShift = densityPx - 2.5f.rf
        assertThat((densityPx / zeroShift).arrayForCreationState(cs))
            .isEqualTo(floatArrayOf(Float.POSITIVE_INFINITY))
        assertThat((zeroShift / zeroShift).arrayForCreationState(cs).size).isGreaterThan(1)
        assertThat((densityPx % zeroShift).arrayForCreationState(cs).size).isGreaterThan(1)

        assertThat(cs.floatExpressionIds.isEmpty()).isTrue()
    }

    @Test
    fun loweringConstFold_unitDensityFloatIdentitiesAndNegation() {
        val cs = testCreationState(remoteDensity = RemoteDensity(1f.rf, 1f.rf))
        val unitDensity = 1.rdp.toPx()
        val zeroShift = 1.rdp.toPx() - 1f.rf
        val negUnit = -1.rdp.toPx()

        assertThat(cs.getFloatId(RemoteConfiguration.windowWidthPx / unitDensity).toRawBits())
            .isEqualTo(RemoteContext.FLOAT_WINDOW_WIDTH.toRawBits())
        assertThat(cs.getFloatId(RemoteConfiguration.windowWidthPx * unitDensity).toRawBits())
            .isEqualTo(RemoteContext.FLOAT_WINDOW_WIDTH.toRawBits())
        assertThat(cs.getFloatId(unitDensity * RemoteConfiguration.windowWidthPx).toRawBits())
            .isEqualTo(RemoteContext.FLOAT_WINDOW_WIDTH.toRawBits())
        assertThat(cs.getFloatId(RemoteConfiguration.windowWidthPx + zeroShift).toRawBits())
            .isEqualTo(RemoteContext.FLOAT_WINDOW_WIDTH.toRawBits())
        assertThat(cs.getFloatId(zeroShift + RemoteConfiguration.windowWidthPx).toRawBits())
            .isEqualTo(RemoteContext.FLOAT_WINDOW_WIDTH.toRawBits())
        assertThat(cs.getFloatId(RemoteConfiguration.windowWidthPx - zeroShift).toRawBits())
            .isEqualTo(RemoteContext.FLOAT_WINDOW_WIDTH.toRawBits())
        assertThat(cs.getFloatId(RemoteConfiguration.windowWidthPx * zeroShift)).isEqualTo(0f)

        val negWidthArr = (RemoteConfiguration.windowWidthPx * negUnit).arrayForCreationState(cs)
        assertThat(negWidthArr).hasLength(3)
        assertThat(negWidthArr[0].toRawBits())
            .isEqualTo(RemoteContext.FLOAT_WINDOW_WIDTH.toRawBits())
        assertThat(negWidthArr[1]).isEqualTo(-1f)
        assertThat(negWidthArr[2].toRawBits()).isEqualTo(AnimatedFloatExpression.MUL.toRawBits())

        // Non-deterministic `rand() * zeroShift` MUST NOT cancel to 0f.
        assertThat((rand() * zeroShift).arrayForCreationState(cs).size).isGreaterThan(1)

        // Absorbing literal MUST NOT register dead named operands (direct or compound) in
        // creationState.
        val deadFloat = createNamedRemoteFloat("deadFloat", 42f)
        assertThat((deadFloat * zeroShift).arrayForCreationState(cs)).isEqualTo(floatArrayOf(0f))
        assertThat(deadFloat.hasBeenWrittenToDoc(cs)).isFalse()
        assertThat(cs.floatArrayCache.containsKey(deadFloat.cacheKey)).isFalse()

        val deadCompoundLhs = createNamedRemoteFloat("deadCompoundLhs", 42f)
        assertThat(((deadCompoundLhs + 1f.rf) * zeroShift).arrayForCreationState(cs))
            .isEqualTo(floatArrayOf(0f))
        assertThat(cs.floatArrayCache.containsKey(deadCompoundLhs.cacheKey)).isFalse()

        val deadCompoundRhs = createNamedRemoteFloat("deadCompoundRhs", 42f)
        assertThat((zeroShift * (deadCompoundRhs + 1f.rf)).arrayForCreationState(cs))
            .isEqualTo(floatArrayOf(0f))
        assertThat(cs.floatArrayCache.containsKey(deadCompoundRhs.cacheKey)).isFalse()

        // Lowering-time overflow to `+Infinity` multiplied by lowering-time `0f` (or negated)
        // MUST preserve `NaN` rather than short-circuiting to `0f`.
        val loweredInf = (unitDensity * 1e25f.rf) * 1e25f.rf
        val unitDensitySpec = RemoteDensity(1f.rf, 1f.rf)
        assertThat(
                evalFloat(
                    zeroShift * loweredInf,
                    creationState = testCreationState(remoteDensity = unitDensitySpec),
                )
            )
            .isNaN()
        assertThat(
                evalFloat(
                    loweredInf * zeroShift,
                    creationState = testCreationState(remoteDensity = unitDensitySpec),
                )
            )
            .isNaN()
        assertThat(
                evalFloat(
                    -(loweredInf * zeroShift),
                    creationState = testCreationState(remoteDensity = unitDensitySpec),
                )
            )
            .isNaN()
        assertThat(
                evalFloat(
                    -(zeroShift * loweredInf),
                    creationState = testCreationState(remoteDensity = unitDensitySpec),
                )
            )
            .isNaN()

        // Lowered-constant product & unit-factor product MUST NOT unfold into 4-token MAD.
        val dynX = createNamedRemoteFloat("dynX", 3f)
        val dynZ = createNamedRemoteFloat("dynZ", 5f)
        val constProdAdd = ((2.rdp.toPx() * 3.rdp.toPx()) + dynZ).arrayForCreationState(cs)
        assertThat(constProdAdd).hasLength(3)
        assertThat(constProdAdd[0]).isEqualTo(6f)
        assertThat(constProdAdd[2].toRawBits()).isEqualTo(AnimatedFloatExpression.ADD.toRawBits())

        val unitMulAdd = ((dynX * unitDensity) + dynZ).arrayForCreationState(cs)
        assertThat(unitMulAdd).hasLength(3)
        assertThat(unitMulAdd[2].toRawBits()).isEqualTo(AnimatedFloatExpression.ADD.toRawBits())

        val unitDivAdd = ((dynX / unitDensity) + dynZ).arrayForCreationState(cs)
        assertThat(unitDivAdd).hasLength(3)
        assertThat(unitDivAdd[2].toRawBits()).isEqualTo(AnimatedFloatExpression.ADD.toRawBits())

        // `-(dynX * negUnit)` -> `dynX`, and `-(dynX * densityPx)` absorbs sign into `-2.5f`.
        assertThat((-(dynX * negUnit)).arrayForCreationState(cs))
            .isEqualTo(dynX.arrayForCreationState(cs))
        val cs25 = testCreationState(remoteDensity = RemoteDensity(2.5f.rf, 1f.rf))
        val negDensityProd = -(dynX * 1.rdp.toPx())
        val negDensityArr = negDensityProd.arrayForCreationState(cs25)
        assertThat(negDensityArr).hasLength(3)
        assertThat(negDensityArr[1]).isEqualTo(-2.5f)
        assertThat(negDensityArr[2].toRawBits()).isEqualTo(AnimatedFloatExpression.MUL.toRawBits())
        assertThat(evalFloat(negDensityProd, creationState = cs25)).isEqualTo(-7.5f)

        assertThat(cs.floatExpressionIds.isEmpty()).isTrue()
    }

    @Test
    fun loweringConstFold_intSingleLiteralIdentitiesAndMultiOpFolding() {
        val cs = testCreationState(remoteDensity = RemoteDensity(1f.rf, 1f.rf))
        val x = createNamedRemoteInt("x", 11)
        val y = createNamedRemoteInt("y", 4)
        val deadInt = createNamedRemoteInt("deadInt", 77)
        val loweredZero = (1.rdp.toPx() - 1f.rf).toRemoteInt()
        val loweredOne = 1.rdp.toPx().toRemoteInt()
        val loweredNegOne = (-1.rdp.toPx()).toRemoteInt()
        val loweredTwo = 2.rdp.toPx().toRemoteInt()
        val loweredThree = 3.rdp.toPx().toRemoteInt()
        val loweredShift32 = 32.rdp.toPx().toRemoteInt()

        // Single-literal identities & absorbing ops (including dead-operand isolation)
        assertThat((deadInt * loweredZero).arrayForCreationState(cs)).isEqualTo(longArrayOf(0L))
        assertThat(deadInt.hasBeenWrittenToDoc(cs)).isFalse()
        assertThat(cs.longArrayCache.containsKey(deadInt.cacheKey)).isFalse()
        assertThat((x + loweredZero).arrayForCreationState(cs))
            .isEqualTo(x.arrayForCreationState(cs))
        assertThat((x - loweredZero).arrayForCreationState(cs))
            .isEqualTo(x.arrayForCreationState(cs))
        assertThat((loweredZero - x).arrayForCreationState(cs))
            .isEqualTo((-x).arrayForCreationState(cs))
        assertThat((x * loweredOne).arrayForCreationState(cs))
            .isEqualTo(x.arrayForCreationState(cs))
        assertThat((x * loweredNegOne).arrayForCreationState(cs))
            .isEqualTo((-x).arrayForCreationState(cs))
        assertThat((x / loweredOne).arrayForCreationState(cs))
            .isEqualTo(x.arrayForCreationState(cs))
        assertThat((x / loweredNegOne).arrayForCreationState(cs))
            .isEqualTo((-x).arrayForCreationState(cs))
        assertThat((x % loweredOne).arrayForCreationState(cs)).isEqualTo(longArrayOf(0L))
        assertThat((x % loweredNegOne).arrayForCreationState(cs)).isEqualTo(longArrayOf(0L))
        assertThat((x and loweredZero).arrayForCreationState(cs)).isEqualTo(longArrayOf(0L))
        assertThat((x and loweredNegOne).arrayForCreationState(cs))
            .isEqualTo(x.arrayForCreationState(cs))
        assertThat((x or loweredZero).arrayForCreationState(cs))
            .isEqualTo(x.arrayForCreationState(cs))
        assertThat((x xor loweredZero).arrayForCreationState(cs))
            .isEqualTo(x.arrayForCreationState(cs))
        assertThat((x shl loweredShift32).arrayForCreationState(cs))
            .isEqualTo(x.arrayForCreationState(cs))
        assertThat((x shr loweredShift32).arrayForCreationState(cs))
            .isEqualTo(x.arrayForCreationState(cs))

        // `(-x) + loweredC -> [c, x, OP_SUB]` and `(x * y) - loweredC -> [x, y, -c, OP_MAD]`
        val negAddConst = ((-x) + loweredThree).arrayForCreationState(cs)
        assertThat(negAddConst).hasLength(3)
        assertThat(negAddConst[0]).isEqualTo(3L)
        assertThat(negAddConst[2]).isEqualTo(OP_SUB)
        val prodSubConst = ((x * y) - loweredTwo).arrayForCreationState(cs)
        assertThat(prodSubConst).hasLength(4)
        assertThat(prodSubConst[2]).isEqualTo(-2L)
        assertThat(prodSubConst[3]).isEqualTo(OP_MAD)

        // Multi-op constant Int RPN folding, INCR/DECR & unit-factor MAD guard
        assertThat(((loweredTwo + loweredThree) * 4.ri).arrayForCreationState(cs))
            .isEqualTo(longArrayOf(20L))
        assertThat(((x * loweredOne) + loweredOne).arrayForCreationState(cs)[1]).isEqualTo(OP_INCR)
        assertThat(((x * loweredOne) - loweredOne).arrayForCreationState(cs)[1]).isEqualTo(OP_DECR)
        val constIntProdAdd = ((loweredTwo * loweredThree) + x).arrayForCreationState(cs)
        assertThat(constIntProdAdd).hasLength(3)
        assertThat(constIntProdAdd[0]).isEqualTo(6L)
        assertThat(constIntProdAdd[2]).isEqualTo(OP_ADD)

        // RemoteInt comparison folding & IntComparison select short-circuiting
        assertThat(loweredTwo.isLessThan(loweredThree).intValue.arrayForCreationState(cs))
            .isEqualTo(longArrayOf(1L))
        assertThat(loweredTwo.isEqualTo(loweredThree).intValue.arrayForCreationState(cs))
            .isEqualTo(longArrayOf(0L))
        val deadBranch = createNamedRemoteInt("deadBranch", 99)
        assertThat(selectIfLt(loweredTwo, loweredThree, x, deadBranch).arrayForCreationState(cs))
            .isEqualTo(x.arrayForCreationState(cs))
        assertThat(deadBranch.hasBeenWrittenToDoc(cs)).isFalse()
        assertThat(cs.longArrayCache.containsKey(deadBranch.cacheKey)).isFalse()

        val deadEqBranch = createNamedRemoteInt("deadEqBranch", 88)
        assertThat(
                loweredTwo.isEqualTo(loweredTwo).select(x, deadEqBranch).arrayForCreationState(cs)
            )
            .isEqualTo(x.arrayForCreationState(cs))
        assertThat(deadEqBranch.hasBeenWrittenToDoc(cs)).isFalse()
        assertThat(cs.longArrayCache.containsKey(deadEqBranch.cacheKey)).isFalse()

        // `combineToLongArray` cachedLit path: already-written lowering-time literal still folds.
        cs.getId(loweredTwo)
        assertThat(combineToLongArray(cs, arrayOf(loweredTwo), 5L, OP_ADD))
            .isEqualTo(longArrayOf(7L))

        // Div / mod by lowering-time zero folds to 0L cleanly (matching
        // IntegerExpressionEvaluator).
        assertThat((5.ri / loweredZero).arrayForCreationState(cs)).isEqualTo(longArrayOf(0L))
        assertThat((5.ri % loweredZero).arrayForCreationState(cs)).isEqualTo(longArrayOf(0L))

        // Absorbing literal (`false and rhs` and `lhs and false`) short-circuits WITHOUT lowering
        // the dead float comparison expression or registering its named operand.
        val deadFloat = createNamedRemoteFloat("deadLhsAndFloat", 2f)
        val falseCond = 1.rdp.toPx().isEqualTo(99f.rf)
        val deadCmp = deadFloat.isEqualTo(1f.rf)
        assertThat((falseCond and deadCmp).intValue.arrayForCreationState(cs))
            .isEqualTo(longArrayOf(0L))
        assertThat(deadFloat.hasBeenWrittenToDoc(cs)).isFalse()
        assertThat(cs.floatArrayCache.containsKey(deadFloat.cacheKey)).isFalse()

        val deadFloatRhs = createNamedRemoteFloat("deadRhsAndFloat", 2f)
        val deadCmpRhs = deadFloatRhs.isEqualTo(1f.rf)
        assertThat((deadCmpRhs and falseCond).intValue.arrayForCreationState(cs))
            .isEqualTo(longArrayOf(0L))
        assertThat(cs.floatArrayCache.containsKey(deadFloatRhs.cacheKey)).isFalse()

        // Probing a NaN-producing conversion (`sqrt((-1).rdp.toPx()).toRemoteInt()`) under an
        // absorbing `0 * ...` MUST NOT write dead float or int expressions to `creationState`.
        val nanProbeCs = testCreationState(remoteDensity = RemoteDensity(1f.rf, 1f.rf))
        val nanIntExpr = sqrt((-1).rdp.toPx()).toRemoteInt()
        assertThat(
                ((1.rdp.toPx() - 1f.rf).toRemoteInt() * nanIntExpr).arrayForCreationState(
                    nanProbeCs
                )
            )
            .isEqualTo(longArrayOf(0L))
        assertThat(nanProbeCs.floatExpressionIds.isEmpty()).isTrue()
        assertThat(nanProbeCs.intExpressionIds.isEmpty()).isTrue()
        assertThat(nanProbeCs.remoteVariableToId.isEmpty()).isTrue()
        assertThat(cs.floatExpressionIds.isEmpty()).isTrue()
    }

    @Test
    fun loweringConstFold_preservesWrittenReferencesOnIdentityAndSelectShortCircuit() {
        val cs = testCreationState(remoteDensity = RemoteDensity(1f.rf, 1f.rf))
        val zeroShift = 1.rdp.toPx() - 1f.rf
        val unitDensity = 1.rdp.toPx()
        val loweredZero = zeroShift.toRemoteInt()

        // Already-written multi-token Float (`randRange`) simplified against a lowering-time
        // identity or constant select must emit a 1-token variable reference, NOT re-inline tokens.
        val writtenRand = randRange(0f.rf, 1f.rf)
        val randRef = cs.getFloatId(writtenRand)
        assertThat(writtenRand.hasBeenWrittenToDoc(cs)).isTrue()
        assertThat((writtenRand + zeroShift).arrayForCreationState(cs).map { it.toRawBits() })
            .isEqualTo(listOf(randRef.toRawBits()))
        assertThat(
                selectIfLt(zeroShift, unitDensity, writtenRand, 0f.rf)
                    .arrayForCreationState(cs)
                    .map { it.toRawBits() }
            )
            .isEqualTo(listOf(randRef.toRawBits()))

        // Already-written 1-token `rand()` must emit its variable reference, NOT raw `RAND`.
        val writtenUnitRand = rand()
        val unitRandId = cs.getId(writtenUnitRand)
        assertThat(writtenUnitRand.hasBeenWrittenToDoc(cs)).isTrue()
        assertThat((writtenUnitRand + zeroShift).arrayForCreationState(cs).map { it.toRawBits() })
            .isEqualTo(
                listOf(androidx.compose.remote.document.NanEncoding.asNan(unitRandId).toRawBits())
            )

        // Already-written multi-token Int simplified against a lowering-time identity or constant
        // select must also emit a 1-token variable reference instead of re-inlining.
        val ix = createNamedRemoteInt("ix", 5)
        val iy = createNamedRemoteInt("iy", 7)
        val writtenIntExpr = ix * iy + 3.ri
        val intRef = cs.getLongId(writtenIntExpr)
        assertThat(writtenIntExpr.hasBeenWrittenToDoc(cs)).isTrue()
        assertThat((writtenIntExpr + loweredZero).arrayForCreationState(cs))
            .isEqualTo(longArrayOf(intRef))
        assertThat(
                selectIfLt(loweredZero, unitDensity.toRemoteInt(), writtenIntExpr, 0.ri)
                    .arrayForCreationState(cs)
            )
            .isEqualTo(longArrayOf(intRef))
        assertThat(evalInt(cs, cs.getId((writtenIntExpr + loweredZero) + 1.ri))).isEqualTo(39)
    }

    @Test
    fun loweringConstFold_hostDensityAndNanResultsRemainUnfolded() {
        val hostCs = testCreationState(remoteDensity = RemoteDensity.Host)
        val array = (1.rdp.toPx() * 10f.rf).arrayForCreationState(hostCs)
        assertThat(array.size).isEqualTo(3)
        assertThat(array[0].toRawBits()).isEqualTo(RemoteContext.FLOAT_DENSITY.toRawBits())
        assertThat(array[1]).isEqualTo(10f)
        assertThat(array[2].toRawBits()).isEqualTo(AnimatedFloatExpression.MUL.toRawBits())

        // Expressions evaluating to NaN at lowering time must NOT fold to a literal NaN token.
        val constCs = testCreationState(remoteDensity = RemoteDensity(2f.rf, 1f.rf))
        val negConst = -(1.rdp.toPx())
        val sqrtNanArr = sqrt(negConst).arrayForCreationState(constCs)
        assertThat(sqrtNanArr.size).isGreaterThan(1)
    }

    // endregion
}
