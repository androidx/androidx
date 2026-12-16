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

import kotlin.math.abs as mathAbs
import kotlin.math.max as mathMax
import kotlin.math.min as mathMin

/**
 * Domain-specific creation-time peephole rewrites for [RemoteInt] bitwise, shift, modulo,
 * min/max/clamp, comparison, and select operations.
 *
 * Every rewrite preserves wrapping 32-bit two's-complement semantics and
 * [androidx.compose.remote.core.operations.utilities.IntegerExpressionEvaluator] behavior
 * (including `Int.MIN_VALUE`, `I_DIV`/`I_MOD` returning `0` on zero divisor, 5-bit shift masks, and
 * `I_COPY_SIGN` bit-flip semantics).
 */
internal object IntMathPeepholes {

    // region Unary Peepholes

    fun trySimplifyUnary(op: RemoteIntOperationKey, operand: RemoteInt): RemoteInt? {
        if (operand !is UnaryRemoteIntOp) return null
        return when (op) {
            RemoteIntOperationKey.Not ->
                when (operand.op) {
                    // `x.inv().inv() -> x`
                    RemoteIntOperationKey.Not -> operand.operand
                    // `(-x).inv() -> x - 1` (exact in two's complement including `Int.MIN_VALUE`)
                    RemoteIntOperationKey.Neg -> operand.operand - 1.ri
                    else -> null
                }
            RemoteIntOperationKey.Neg ->
                // `-(x.inv()) -> x + 1` (exact in two's complement including `Int.MAX_VALUE`)
                if (operand.op == RemoteIntOperationKey.Not) operand.operand + 1.ri else null
            RemoteIntOperationKey.Abs ->
                when (operand.op) {
                    // Exact even for `Int.MIN_VALUE` where `abs(Int.MIN_VALUE) == Int.MIN_VALUE`.
                    RemoteIntOperationKey.Abs -> operand
                    RemoteIntOperationKey.Neg -> operand.operand.absoluteValue
                    else -> null
                }
            else -> null
        }
    }

    // endregion

    // region Binary Peepholes

    fun trySimplifyBinary(
        op: RemoteIntOperationKey,
        left: RemoteInt,
        right: RemoteInt,
    ): RemoteInt? =
        when (op) {
            RemoteIntOperationKey.And -> trySimplifyAnd(left, right)
            RemoteIntOperationKey.Or -> trySimplifyOr(left, right)
            RemoteIntOperationKey.Xor -> trySimplifyXor(left, right)
            RemoteIntOperationKey.Shl -> trySimplifyShift(isShl = true, left, right)
            RemoteIntOperationKey.Shr -> trySimplifyShift(isShl = false, left, right)
            RemoteIntOperationKey.Mod -> trySimplifyMod(left, right)
            RemoteIntOperationKey.Min -> trySimplifyMinMax(isMin = true, left, right)
            RemoteIntOperationKey.Max -> trySimplifyMinMax(isMin = false, left, right)
            else -> null
        }

    fun tryFoldTrailingConstant(
        op: RemoteIntOperationKey,
        left: RemoteInt,
        rConst: Int,
    ): RemoteInt? {
        if (left !is BinaryRemoteIntOp || left.op != op) return null
        val prevConst = left.right.constantValueOrNull ?: return null
        return when (op) {
            RemoteIntOperationKey.And -> left.left and RemoteInt(prevConst and rConst)
            RemoteIntOperationKey.Or -> left.left or RemoteInt(prevConst or rConst)
            RemoteIntOperationKey.Xor -> left.left xor RemoteInt(prevConst xor rConst)
            RemoteIntOperationKey.Shl -> {
                val totalShift = (prevConst and 31) + (rConst and 31)
                if (totalShift >= 32) {
                    if (left.left.cacheKey.isDeterministic()) RemoteInt(0) else null
                } else {
                    left.left shl RemoteInt(totalShift)
                }
            }
            RemoteIntOperationKey.Shr -> {
                // Arithmetic right shift saturates at 31 (all bits filled with sign bit).
                val totalShift = mathMin((prevConst and 31) + (rConst and 31), 31)
                left.left shr RemoteInt(totalShift)
            }
            RemoteIntOperationKey.Min -> min(left.left, RemoteInt(mathMin(prevConst, rConst)))
            RemoteIntOperationKey.Max -> max(left.left, RemoteInt(mathMax(prevConst, rConst)))
            else -> null
        }
    }

    private fun trySimplifyAnd(left: RemoteInt, right: RemoteInt): RemoteInt? {
        val rConst = right.constantValueOrNull
        if (rConst == 0 && left.cacheKey.isDeterministic()) return RemoteInt(0)
        if (rConst == -1) return left

        if (isBitwiseComplement(left, right) && left.cacheKey.isDeterministic()) {
            return RemoteInt(0)
        }
        // Absorption: `x and (x or y) -> x` and `(x or y) and x -> x`.
        tryAbsorbDualBinary(left, right, RemoteIntOperationKey.Or)?.let {
            return it
        }
        tryAbsorbDualBinary(right, left, RemoteIntOperationKey.Or)?.let {
            return it
        }
        return null
    }

    private fun trySimplifyOr(left: RemoteInt, right: RemoteInt): RemoteInt? {
        val rConst = right.constantValueOrNull
        if (rConst == 0) return left
        if (rConst == -1 && left.cacheKey.isDeterministic()) return RemoteInt(-1)

        if (isBitwiseComplement(left, right) && left.cacheKey.isDeterministic()) {
            return RemoteInt(-1)
        }
        // Absorption: `x or (x and y) -> x` and `(x and y) or x -> x`.
        tryAbsorbDualBinary(left, right, RemoteIntOperationKey.And)?.let {
            return it
        }
        tryAbsorbDualBinary(right, left, RemoteIntOperationKey.And)?.let {
            return it
        }
        return null
    }

    private fun trySimplifyXor(left: RemoteInt, right: RemoteInt): RemoteInt? {
        val rConst = right.constantValueOrNull
        if (rConst == 0) return left
        if (rConst == -1) return left.inv()

        if (isBitwiseComplement(left, right) && left.cacheKey.isDeterministic()) {
            return RemoteInt(-1)
        }
        // Self-inverse cancellation: `(x xor y) xor y -> x`, `x xor (x xor y) -> y`.
        if (
            left is BinaryRemoteIntOp &&
                left.op == RemoteIntOperationKey.Xor &&
                right.cacheKey.isDeterministic()
        ) {
            if (left.right.cacheKey == right.cacheKey) return left.left
            if (left.left.cacheKey == right.cacheKey) return left.right
        }
        if (
            right is BinaryRemoteIntOp &&
                right.op == RemoteIntOperationKey.Xor &&
                left.cacheKey.isDeterministic()
        ) {
            if (right.left.cacheKey == left.cacheKey) return right.right
            if (right.right.cacheKey == left.cacheKey) return right.left
        }
        return null
    }

    private fun trySimplifyShift(isShl: Boolean, left: RemoteInt, right: RemoteInt): RemoteInt? {
        val lConst = left.constantValueOrNull
        if (lConst == 0 && right.cacheKey.isDeterministic()) return RemoteInt(0)
        if (!isShl && lConst == -1 && right.cacheKey.isDeterministic()) return RemoteInt(-1)

        val rConst = right.constantValueOrNull ?: return null
        val masked = rConst and 31
        if (masked == 0) return left
        if (masked != rConst) {
            return if (isShl) left shl RemoteInt(masked) else left shr RemoteInt(masked)
        }
        return null
    }

    private fun trySimplifyMod(left: RemoteInt, right: RemoteInt): RemoteInt? {
        // Player `I_MOD` returns `0` on zero divisor (never throws), so `0 % x == 0` and
        // `x % x == 0` hold even when `x == 0` or `x == Int.MIN_VALUE`.
        if (left.constantValueOrNull == 0 && right.cacheKey.isDeterministic()) return RemoteInt(0)

        val rConst = right.constantValueOrNull
        if ((rConst == 1 || rConst == -1) && left.cacheKey.isDeterministic()) return RemoteInt(0)
        if (rConst != null && rConst < 0 && rConst != Int.MIN_VALUE) {
            return left % (-rConst).ri
        }

        if (left.cacheKey == right.cacheKey && left.cacheKey.isDeterministic()) {
            return RemoteInt(0)
        }

        if (left is BinaryRemoteIntOp && left.op == RemoteIntOperationKey.Mod) {
            if (left.right.cacheKey == right.cacheKey && right.cacheKey.isDeterministic()) {
                return left
            }
            val innerConst = left.right.constantValueOrNull
            if (
                innerConst != null &&
                    rConst != null &&
                    innerConst != 0 &&
                    rConst != 0 &&
                    mathAbs(innerConst.toLong()) <= mathAbs(rConst.toLong())
            ) {
                return left
            }
        }
        return null
    }

    private fun trySimplifyMinMax(isMin: Boolean, left: RemoteInt, right: RemoteInt): RemoteInt? {
        val rConst = right.constantValueOrNull
        if (rConst != null) {
            if (isMin) {
                if (rConst == Int.MAX_VALUE) return left
                if (rConst == Int.MIN_VALUE && left.cacheKey.isDeterministic()) return right
            } else {
                if (rConst == Int.MIN_VALUE) return left
                if (rConst == Int.MAX_VALUE && left.cacheKey.isDeterministic()) return right
            }
        }

        // `min(max(x, lo), hi) -> clamp(lo, hi, x)` and `max(min(x, hi), lo) -> clamp(lo, hi, x)`.
        if (rConst != null && left is BinaryRemoteIntOp) {
            val innerConst = left.right.constantValueOrNull
            if (isMin && left.op == RemoteIntOperationKey.Max && innerConst != null) {
                if (innerConst <= rConst) {
                    return clamp(min = RemoteInt(innerConst), max = right, value = left.left)
                }
            } else if (!isMin && left.op == RemoteIntOperationKey.Min && innerConst != null) {
                if (rConst <= innerConst) {
                    return clamp(min = right, max = RemoteInt(innerConst), value = left.left)
                }
            }
        }

        // Lattice absorption: `min(x, max(x, y)) -> x`, `max(x, min(x, y)) -> x`.
        val dualOp = if (isMin) RemoteIntOperationKey.Max else RemoteIntOperationKey.Min
        tryAbsorbDualBinary(left, right, dualOp)?.let {
            return it
        }
        tryAbsorbDualBinary(right, left, dualOp)?.let {
            return it
        }

        return null
    }

    private fun isBitwiseComplement(a: RemoteInt, b: RemoteInt): Boolean =
        (a is UnaryRemoteIntOp &&
            a.op == RemoteIntOperationKey.Not &&
            a.operand.cacheKey == b.cacheKey) ||
            (b is UnaryRemoteIntOp &&
                b.op == RemoteIntOperationKey.Not &&
                b.operand.cacheKey == a.cacheKey)

    private fun tryAbsorbDualBinary(
        outer: RemoteInt,
        inner: RemoteInt,
        dualOp: RemoteIntOperationKey,
    ): RemoteInt? {
        if (inner !is BinaryRemoteIntOp || inner.op != dualOp) return null
        val matched =
            when {
                outer.cacheKey == inner.left.cacheKey -> inner.left
                outer.cacheKey == inner.right.cacheKey -> inner.right
                else -> return null
            }
        return if (outer.cacheKey.isDeterministic() && inner.cacheKey.isDeterministic()) {
            preferNonMutable(outer, matched)
        } else {
            null
        }
    }

    // endregion

    // region Clamp, Comparisons & Selects

    fun trySimplifyClamp(min: RemoteInt, max: RemoteInt, value: RemoteInt): RemoteInt? {
        val cMin = min.constantValueOrNull
        val cMax = max.constantValueOrNull
        val cVal = value.constantValueOrNull

        // Match player `OP_CLAMP`: `Math.min(Math.max(min, val), max)` (including `min > max`).
        if (cMin != null && cMax != null && cVal != null) {
            return RemoteInt(mathMin(mathMax(cMin, cVal), cMax))
        }

        if (
            min.cacheKey == max.cacheKey &&
                min.cacheKey.isDeterministic() &&
                value.cacheKey.isDeterministic()
        ) {
            return preferNonMutable(min, max)
        }
        if (cMin == Int.MIN_VALUE && cMax == Int.MAX_VALUE) return value
        if (cMin == Int.MIN_VALUE) return min(value, max)
        if (cMax == Int.MAX_VALUE) return max(value, min)

        // Player `OP_CLAMP` computes `Math.min(Math.max(min, value), max)`:
        // - `min(max(x, x), max) = min(x, max)`
        // - `min(max(min, x), x) = x` whenever `min` is deterministic (even if `min > x`)
        if (value.cacheKey.isDeterministic()) {
            if (value.cacheKey == min.cacheKey) {
                return min(preferNonMutable(value, min), max)
            }
            if (value.cacheKey == max.cacheKey && min.cacheKey.isDeterministic()) {
                return preferNonMutable(value, max)
            }
        }

        if (cMin != null && cMax != null && cMin <= cMax) {
            val innerClamp = tryMatchConstantClamp(value)
            if (innerClamp != null) {
                val (innerVal, lo1, hi1) = innerClamp
                if (lo1 <= hi1) {
                    if (hi1 <= cMin && innerVal.cacheKey.isDeterministic()) return min
                    if (lo1 >= cMax && innerVal.cacheKey.isDeterministic()) return max
                    val newLo = mathMax(lo1, cMin)
                    val newHi = mathMin(hi1, cMax)
                    if (newLo <= newHi) {
                        return clamp(
                            min = RemoteInt(newLo),
                            max = RemoteInt(newHi),
                            value = innerVal,
                        )
                    }
                }
            }

            if (value is RemoteIntSelect && value.hasConstantBranches) {
                val tVal = mathMin(mathMax(cMin, value.ifTrue.constantValueOrNull!!), cMax)
                val fVal = mathMin(mathMax(cMin, value.ifFalse.constantValueOrNull!!), cMax)
                return when {
                    tVal != fVal -> value.condition.createSelect(RemoteInt(tVal), RemoteInt(fVal))
                    value.condition.isDeterministic() -> RemoteInt(tVal)
                    else -> null
                }
            }
        }

        return null
    }

    private fun tryMatchConstantClamp(expr: RemoteInt): Triple<RemoteInt, Int, Int>? {
        val key = expr.cacheKey
        if (key !is RemoteOperationCacheKey || key.op != RemoteIntOperationKey.Clamp) return null
        if (key.args.size != 3) return null
        val lo = (key.args[0] as? RemoteConstantCacheKey)?.value as? Int ?: return null
        val hi = (key.args[1] as? RemoteConstantCacheKey)?.value as? Int ?: return null
        val innerVal = key.args[2].getOrCreateValueOrNull() as? RemoteInt ?: return null
        return Triple(innerVal, lo, hi)
    }

    /** Simplifies self-comparisons `x op x` when `x` is deterministic. */
    fun trySimplifySelfComparison(
        a: RemoteInt,
        b: RemoteInt,
        op: RemoteIntOperationKey,
    ): RemoteBoolean? {
        if (a.cacheKey != b.cacheKey || !a.cacheKey.isDeterministic()) return null
        return when (op) {
            RemoteIntOperationKey.CompareEQ,
            RemoteIntOperationKey.CompareLE,
            RemoteIntOperationKey.CompareGE -> RemoteBoolean(true)
            RemoteIntOperationKey.CompareNE,
            RemoteIntOperationKey.CompareLT,
            RemoteIntOperationKey.CompareGT -> RemoteBoolean(false)
            else -> null
        }
    }

    /**
     * Simplifies comparison-driven [RemoteIntSelect] creation:
     * - Self-comparison folding
     * - `selectIfLt/Le(a, b, a, b) -> min(a, b)` and `selectIfGt/Ge(a, b, a, b) -> max(a, b)`
     * - `selectIfLt/Le(x, 0, -x, x)` and `selectIfGt/Ge(x, 0, x, -x)` -> `x.absoluteValue`
     * - Nested same-condition select collapse
     */
    fun trySimplifyComparisonSelect(
        condition: SelectIntCondition.IntComparison,
        ifTrue: RemoteInt,
        ifFalse: RemoteInt,
    ): RemoteInt? {
        val a = condition.a
        val b = condition.b
        val op = condition.op

        if (a.cacheKey == b.cacheKey && a.cacheKey.isDeterministic()) {
            val result =
                when (op) {
                    IntComparisonOp.EQ,
                    IntComparisonOp.LE,
                    IntComparisonOp.GE -> true
                    IntComparisonOp.NE,
                    IntComparisonOp.LT,
                    IntComparisonOp.GT -> false
                }
            return if (result) ifTrue else ifFalse
        }

        if (a.cacheKey.isDeterministic() && b.cacheKey.isDeterministic()) {
            when (op) {
                IntComparisonOp.LT,
                IntComparisonOp.LE -> {
                    if (ifTrue.cacheKey == a.cacheKey && ifFalse.cacheKey == b.cacheKey) {
                        return min(preferNonMutable(a, ifTrue), preferNonMutable(b, ifFalse))
                    }
                    if (ifTrue.cacheKey == b.cacheKey && ifFalse.cacheKey == a.cacheKey) {
                        return max(preferNonMutable(a, ifFalse), preferNonMutable(b, ifTrue))
                    }
                    if (
                        b.constantValueOrNull == 0 &&
                            unwrapNeg(ifTrue)?.cacheKey == a.cacheKey &&
                            ifFalse.cacheKey == a.cacheKey
                    ) {
                        return preferNonMutable(a, ifFalse).absoluteValue
                    }
                }
                IntComparisonOp.GT,
                IntComparisonOp.GE -> {
                    if (ifTrue.cacheKey == a.cacheKey && ifFalse.cacheKey == b.cacheKey) {
                        return max(preferNonMutable(a, ifTrue), preferNonMutable(b, ifFalse))
                    }
                    if (ifTrue.cacheKey == b.cacheKey && ifFalse.cacheKey == a.cacheKey) {
                        return min(preferNonMutable(a, ifFalse), preferNonMutable(b, ifTrue))
                    }
                    if (
                        b.constantValueOrNull == 0 &&
                            ifTrue.cacheKey == a.cacheKey &&
                            unwrapNeg(ifFalse)?.cacheKey == a.cacheKey
                    ) {
                        return preferNonMutable(a, ifTrue).absoluteValue
                    }
                }
                else -> {}
            }
        }

        return tryCollapseNestedSelect(condition, ifTrue, ifFalse)
    }

    /** Collapses nested selects sharing a deterministic [condition]. */
    fun tryCollapseNestedSelect(
        condition: SelectIntCondition,
        ifTrue: RemoteInt,
        ifFalse: RemoteInt,
    ): RemoteInt? {
        if (!condition.isDeterministic()) return null
        val collapsedTrue =
            if (
                ifTrue is RemoteIntSelect &&
                    ifTrue.condition == condition &&
                    ifTrue.ifFalse.cacheKey.isDeterministic()
            ) {
                ifTrue.ifTrue
            } else {
                ifTrue
            }
        val collapsedFalse =
            if (
                ifFalse is RemoteIntSelect &&
                    ifFalse.condition == condition &&
                    ifFalse.ifTrue.cacheKey.isDeterministic()
            ) {
                ifFalse.ifFalse
            } else {
                ifFalse
            }
        if (collapsedTrue !== ifTrue || collapsedFalse !== ifFalse) {
            return condition.createSelect(collapsedTrue, collapsedFalse)
        }
        return null
    }

    // endregion

    private fun preferNonMutable(a: RemoteInt, b: RemoteInt): RemoteInt =
        if (a is MutableRemoteValue<*> && b !is MutableRemoteValue<*>) b else a

    private fun unwrapNeg(expr: RemoteInt): RemoteInt? =
        if (expr is UnaryRemoteIntOp && expr.op == RemoteIntOperationKey.Neg) expr.operand else null
}
