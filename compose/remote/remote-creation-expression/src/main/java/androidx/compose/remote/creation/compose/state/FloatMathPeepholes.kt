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
 * Domain-specific creation-time peephole rewrites for unary and binary [RemoteFloat] math.
 *
 * Every rewrite preserves IEEE-754 `NaN`, `±Infinity`, `-0.0f`, `OP_ROUND` int saturation, and
 * `OP_CBRT` negative-input `NaN` semantics.
 */
internal object FloatMathPeepholes {

    // region Unary Math Peepholes

    fun trySimplifyUnary(op: RemoteFloatOperationKey, operand: RemoteFloat): RemoteFloat? =
        when (op) {
            RemoteFloatOperationKey.Abs -> trySimplifyAbs(operand)
            RemoteFloatOperationKey.Floor,
            RemoteFloatOperationKey.Ceil ->
                if (operand.cacheKey.isResultWholeNumber) operand else null
            RemoteFloatOperationKey.Round -> trySimplifyRound(operand)
            RemoteFloatOperationKey.Sign ->
                if (operand is UnaryRemoteFloatOp && operand.op == RemoteFloatOperationKey.Sign) {
                    operand
                } else {
                    null
                }
            RemoteFloatOperationKey.Cos ->
                // Even function: `cos(-x) == cos(x)` bit-exact in IEEE-754.
                unwrapNeg(operand)?.let { cos(it) }
            RemoteFloatOperationKey.UnaryMinus -> trySimplifyNegatedExpression(operand)
            else -> null
        }

    private fun trySimplifyAbs(operand: RemoteFloat): RemoteFloat? {
        if (operand is UnaryRemoteFloatOp) {
            return when (operand.op) {
                RemoteFloatOperationKey.Abs,
                RemoteFloatOperationKey.Exp -> operand
                RemoteFloatOperationKey.UnaryMinus -> abs(operand.operand)
                else -> null
            }
        }
        if (operand is BinaryRemoteFloatOp) {
            // `abs(copySign(x, y)) == abs(x)` because OP_COPY_SIGN only reads `y`'s sign bit and
            // ignores `y`'s NaN payload; guard determinism so a `rand()` draw is not silently
            // dropped.
            if (
                operand.op == RemoteFloatOperationKey.CopySign &&
                    operand.right.cacheKey.isDeterministic()
            ) {
                return abs(operand.left)
            }
            // `abs(x * x) == x * x` bit-exact in IEEE-754 (including `(-0f) * (-0f) == +0f` and
            // `NaN * NaN == NaN`) when `x` is deterministic.
            if (
                operand.op == RemoteFloatOperationKey.Times &&
                    operand.left.cacheKey == operand.right.cacheKey &&
                    operand.left.cacheKey.isDeterministic()
            ) {
                return operand
            }
            // `abs(pow(x, 2f)) == pow(x, 2f)` bit-exact in IEEE-754 (`Math.pow(-0.0, 2.0) == +0.0`,
            // `NaN -> NaN`, `±Inf -> +Inf`).
            if (
                operand.op == RemoteFloatOperationKey.Pow && operand.right.constantValueOrNull == 2f
            ) {
                return operand
            }
        }
        return null
    }

    private fun trySimplifyRound(operand: RemoteFloat): RemoteFloat? {
        // `round(round(x)) == round(x)` (already in saturated Int range and whole).
        if (operand is UnaryRemoteFloatOp && operand.op == RemoteFloatOperationKey.Round) {
            return operand
        }
        // Every 32-bit `Int` converted to `Float` is exact within `[-2^31, 2^31]`, where player
        // `(float) Math.round(n.toFloat()) == n.toFloat()` bit-for-bit (including `Int.MIN_VALUE`
        // and `Int.MAX_VALUE`). Arbitrary `isResultWholeNumber` floats (e.g. `floor(1e20f)`) are
        // NOT simplified because `OP_ROUND` saturates at `±2^31`.
        val key = operand.cacheKey
        if (key is RemoteOperationCacheKey && key.op == RemoteIntOperationKey.ToFloat) {
            return operand
        }
        return null
    }

    private fun trySimplifyNegatedExpression(operand: RemoteFloat): RemoteFloat? {
        if (operand !is UnaryRemoteFloatOp) return null
        val innerArg = unwrapNeg(operand.operand) ?: return null
        return when (operand.op) {
            RemoteFloatOperationKey.Floor -> ceil(innerArg)
            RemoteFloatOperationKey.Ceil -> floor(innerArg)
            // Odd functions (`-f(-x) == f(x)`). OP_CBRT is intentionally excluded because player
            // `OP_CBRT` computes `Math.pow(x, 1/3)` which yields `NaN` for all negative inputs.
            RemoteFloatOperationKey.Sin -> sin(innerArg)
            RemoteFloatOperationKey.Tan -> tan(innerArg)
            RemoteFloatOperationKey.Asin -> asin(innerArg)
            RemoteFloatOperationKey.Atan -> atan(innerArg)
            RemoteFloatOperationKey.Sign -> sign(innerArg)
            else -> null
        }
    }

    // endregion

    // region Binary Math Peepholes

    fun trySimplifyBinary(
        op: RemoteFloatOperationKey,
        left: RemoteFloat,
        right: RemoteFloat,
    ): RemoteFloat? =
        when (op) {
            RemoteFloatOperationKey.Min -> trySimplifyMinMax(isMin = true, left, right)
            RemoteFloatOperationKey.Max -> trySimplifyMinMax(isMin = false, left, right)
            RemoteFloatOperationKey.Rem -> trySimplifyRem(left, right)
            RemoteFloatOperationKey.Pow -> trySimplifyPow(left, right)
            RemoteFloatOperationKey.CopySign -> trySimplifyCopySign(left, right)
            RemoteFloatOperationKey.Times -> trySimplifyLeftConstDivProduct(left, right)
            RemoteFloatOperationKey.Div -> trySimplifyLeftConstDivQuotient(left, right)
            else -> null
        }

    fun tryFoldTrailingConstant(
        op: RemoteFloatOperationKey,
        left: RemoteFloat,
        rConst: Float,
    ): RemoteFloat? {
        if (op != RemoteFloatOperationKey.Min && op != RemoteFloatOperationKey.Max) return null
        if (left !is BinaryRemoteFloatOp || left.op != op) return null
        val prevConst = left.right.constantValueOrNull ?: return null
        val combined =
            if (op == RemoteFloatOperationKey.Min) {
                mathMin(prevConst, rConst)
            } else {
                mathMax(prevConst, rConst)
            }
        return if (op == RemoteFloatOperationKey.Min) min(left.left, combined)
        else max(left.left, combined)
    }

    private fun trySimplifyMinMax(
        isMin: Boolean,
        left: RemoteFloat,
        right: RemoteFloat,
    ): RemoteFloat? {
        val rConst = right.constantValueOrNull

        // Infinity identities and annihilators (constants are canonicalized onto RHS).
        if (rConst != null) {
            if (isMin) {
                // `min(x, +Inf) == x` for all floats including `NaN` and `-0.0f`.
                if (rConst == Float.POSITIVE_INFINITY) return left
                if (rConst == Float.NEGATIVE_INFINITY && FloatAlgebra.isSafeToCancel(left)) {
                    return right
                }
            } else {
                // `max(x, -Inf) == x` for all floats including `NaN` and `-0.0f`.
                if (rConst == Float.NEGATIVE_INFINITY) return left
                if (rConst == Float.POSITIVE_INFINITY && FloatAlgebra.isSafeToCancel(left)) {
                    return right
                }
                // `abs(x) >= 0f` (and propagates `NaN` identically), so `max(abs(x), c <= 0f) ==
                // abs(x)`.
                if (
                    rConst <= 0f &&
                        left is UnaryRemoteFloatOp &&
                        left.op == RemoteFloatOperationKey.Abs
                ) {
                    return left
                }
            }
        }

        // `min(-a, -b) -> -max(a, b)` and `max(-a, -b) -> -min(a, b)`.
        val negLeft = unwrapNeg(left)
        val negRight = unwrapNeg(right)
        if (negLeft != null && negRight != null) {
            return if (isMin) -max(negLeft, negRight) else -min(negLeft, negRight)
        }

        // `max(x, -x) -> abs(x)` and `min(x, -x) -> -abs(x)` (bit-exact for all IEEE-754 values).
        if (
            negRight != null &&
                left.cacheKey == negRight.cacheKey &&
                left.cacheKey.isDeterministic()
        ) {
            return if (isMin) -abs(left) else abs(left)
        }
        if (
            negLeft != null &&
                negLeft.cacheKey == right.cacheKey &&
                right.cacheKey.isDeterministic()
        ) {
            return if (isMin) -abs(right) else abs(right)
        }

        // `min(max(x, lo), hi) -> clamp(x, lo, hi)` and `max(min(x, hi), lo) -> clamp(x, lo, hi)`
        // when constant bounds satisfy `lo <= hi`.
        if (rConst != null && left is BinaryRemoteFloatOp) {
            val innerConst = left.right.constantValueOrNull
            if (isMin && left.op == RemoteFloatOperationKey.Max && innerConst != null) {
                if (java.lang.Float.compare(innerConst, rConst) <= 0) {
                    return clamp(value = left.left, min = innerConst.rf, max = rConst.rf)
                }
            } else if (!isMin && left.op == RemoteFloatOperationKey.Min && innerConst != null) {
                if (java.lang.Float.compare(rConst, innerConst) <= 0) {
                    return clamp(value = left.left, min = rConst.rf, max = innerConst.rf)
                }
            }
        }

        // Lattice absorption: `min(x, max(x, y)) -> x`, `max(x, min(x, y)) -> x` when both `x` and
        // `y` are finite and deterministic (so a potential `NaN` in `y` is never dropped).
        val dualOp = if (isMin) RemoteFloatOperationKey.Max else RemoteFloatOperationKey.Min
        tryAbsorbDualMinMax(left, right, dualOp)?.let {
            return it
        }
        tryAbsorbDualMinMax(right, left, dualOp)?.let {
            return it
        }

        return null
    }

    private fun tryAbsorbDualMinMax(
        outer: RemoteFloat,
        inner: RemoteFloat,
        dualOp: RemoteFloatOperationKey,
    ): RemoteFloat? {
        if (inner !is BinaryRemoteFloatOp || inner.op != dualOp) return null
        val (matched, other) =
            when (outer.cacheKey) {
                inner.left.cacheKey -> inner.left to inner.right
                inner.right.cacheKey -> inner.right to inner.left
                else -> return null
            }
        return if (FloatAlgebra.isSafeToCancel(outer) && FloatAlgebra.isSafeToCancel(other)) {
            preferNonMutable(outer, matched)
        } else {
            null
        }
    }

    private fun trySimplifyRem(left: RemoteFloat, right: RemoteFloat): RemoteFloat? {
        val rConst = right.constantValueOrNull
        // IEEE-754 remainder sign depends strictly on dividend: `x % (-c) == x % c`.
        if (rConst != null && rConst.isFinite() && rConst < 0f) {
            return left % (-rConst)
        }
        if (left is BinaryRemoteFloatOp && left.op == RemoteFloatOperationKey.Rem) {
            // `(x % y) % y -> x % y`
            if (left.right.cacheKey == right.cacheKey && right.cacheKey.isDeterministic()) {
                return left
            }
            // `(x % c1) % c2 -> x % c1` when `0 < |c1| <= |c2|` (finite)
            val innerConst = left.right.constantValueOrNull
            if (
                innerConst != null &&
                    rConst != null &&
                    innerConst.isFinite() &&
                    rConst.isFinite() &&
                    innerConst != 0f &&
                    mathAbs(innerConst) <= mathAbs(rConst)
            ) {
                return left
            }
        }
        return null
    }

    private fun trySimplifyPow(left: RemoteFloat, right: RemoteFloat): RemoteFloat? {
        val rConst = right.constantValueOrNull
        if (rConst != null) {
            // Java `Math.pow(x, ±0.0) == 1.0` unconditionally (even for `NaN`/`Inf`).
            if (rConst == 0f && left.cacheKey.isDeterministic()) return RemoteFloat(1f)
            if (rConst == 1f) return left
            if (rConst == -1f) return 1f.rf / left
            // Keep `pow(x, 2f)` as `Pow` (retaining `FLAG_HAS_NON_FINITE_FLOAT` so large-value
            // overflow to `+Infinity` is never cancelled downstream); still strip redundant
            // negation on the base (`pow(-x, 2f) == pow(x, 2f)`).
            if (rConst == 2f) {
                unwrapNeg(left)?.let {
                    return pow(it, right)
                }
            }
        }
        val lConst = left.constantValueOrNull
        // Java `Math.pow(1.0, Inf/NaN) == NaN`, so require finite deterministic exponent.
        if (lConst == 1f && FloatAlgebra.isSafeToCancel(right)) {
            return RemoteFloat(1f)
        }
        return null
    }

    private fun trySimplifyCopySign(left: RemoteFloat, right: RemoteFloat): RemoteFloat? {
        val rConst = right.constantValueOrNull
        if (rConst != null) {
            // Use raw sign bit so `-0.0f` selects `-abs(left)` rather than `abs(left)`.
            return if (rConst.toRawBits() >= 0) abs(left) else -abs(left)
        }
        if (left.cacheKey == right.cacheKey && left.cacheKey.isDeterministic()) {
            return preferNonMutable(left, right)
        }
        // Magnitude-preserving inner ops on `left` are redundant when `copySign` overwrites sign.
        if (
            left is UnaryRemoteFloatOp &&
                (left.op == RemoteFloatOperationKey.UnaryMinus ||
                    left.op == RemoteFloatOperationKey.Abs)
        ) {
            return copySign(left.operand, right)
        }
        if (
            left is BinaryRemoteFloatOp &&
                left.op == RemoteFloatOperationKey.CopySign &&
                left.right.cacheKey.isDeterministic()
        ) {
            return copySign(left.left, right)
        }
        return null
    }

    /** Reassociates `(c1 / x) * c2 -> (c1 * c2) / x` for finite normal products. */
    private fun trySimplifyLeftConstDivProduct(
        left: RemoteFloat,
        right: RemoteFloat,
    ): RemoteFloat? {
        val rConst = right.constantValueOrNull ?: return null
        if (left !is BinaryRemoteFloatOp || left.op != RemoteFloatOperationKey.Div) return null
        val lConst = left.left.constantValueOrNull ?: return null
        if (!lConst.isFinite() || !rConst.isFinite()) return null
        val combined = lConst * rConst
        if (!isSafeNormalFloat(combined)) return null
        return RemoteFloat(combined) / left.right
    }

    /**
     * Reassociates float division chains with a constant numerator:
     * - `(c1 / x) / c2 -> (c1 / c2) / x`
     * - `c1 / (x * c2) -> (c1 / c2) / x`
     * - `c1 / (x / c2) -> (c1 * c2) / x`
     */
    private fun trySimplifyLeftConstDivQuotient(
        left: RemoteFloat,
        right: RemoteFloat,
    ): RemoteFloat? {
        val rConst = right.constantValueOrNull
        if (
            rConst != null && left is BinaryRemoteFloatOp && left.op == RemoteFloatOperationKey.Div
        ) {
            val lConst = left.left.constantValueOrNull
            if (lConst != null && lConst.isFinite() && rConst.isFinite() && rConst != 0f) {
                val combined = lConst / rConst
                if (isSafeNormalFloat(combined)) {
                    return RemoteFloat(combined) / left.right
                }
            }
        }

        val lConst = left.constantValueOrNull ?: return null
        if (!lConst.isFinite() || right !is BinaryRemoteFloatOp) return null

        val innerRightConst = right.right.constantValueOrNull
        if (innerRightConst != null && innerRightConst.isFinite()) {
            when (right.op) {
                RemoteFloatOperationKey.Times -> {
                    if (innerRightConst != 0f) {
                        val combined = lConst / innerRightConst
                        if (isSafeNormalFloat(combined)) {
                            return RemoteFloat(combined) / right.left
                        }
                    }
                }
                RemoteFloatOperationKey.Div -> {
                    val combined = lConst * innerRightConst
                    if (isSafeNormalFloat(combined)) {
                        return RemoteFloat(combined) / right.left
                    }
                }
                else -> {}
            }
        }

        return null
    }

    private fun isSafeNormalFloat(value: Float): Boolean =
        value.isFinite() && mathAbs(value) >= java.lang.Float.MIN_NORMAL

    // endregion

    private fun preferNonMutable(a: RemoteFloat, b: RemoteFloat): RemoteFloat =
        if (a is MutableRemoteValue<*> && b !is MutableRemoteValue<*>) b else a

    private fun unwrapNeg(expr: RemoteFloat): RemoteFloat? =
        if (expr is UnaryRemoteFloatOp && expr.op == RemoteFloatOperationKey.UnaryMinus) {
            expr.operand
        } else {
            null
        }
}
