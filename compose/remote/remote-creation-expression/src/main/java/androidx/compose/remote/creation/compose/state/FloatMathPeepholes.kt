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
 * Domain-specific creation-time peephole rewrites for [RemoteFloat] math, ternary composites
 * ([lerp], [mad], [clamp]), comparisons, selects, and float-to-int conversions.
 *
 * Every rewrite preserves IEEE-754 `NaN`, `±Infinity`, `OP_ROUND` int saturation, and `OP_CBRT`
 * negative-input `NaN` semantics (and preserves `-0.0f` except where algebraic identities such as
 * `lerp(0f, ...)`, `mad(..., 0f)`, or `OP_IFELSE -> min/max/abs` canonicalize `±0.0f`).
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

    // region Ternary & Composite Peepholes (lerp, mad, clamp, cubicEasing, interpolate)

    fun trySimplifyLerp(from: RemoteFloat, to: RemoteFloat, tween: RemoteFloat): RemoteFloat? {
        val cFrom = from.constantValueOrNull
        val cTo = to.constantValueOrNull
        val cTween = tween.constantValueOrNull
        if (cFrom != null && cTo != null && cTween != null) {
            val folded = cFrom + (cTo - cFrom) * cTween
            // Never fall through on `NaN` (e.g., `lerp(-3e38f, 3e38f, 0f)` overflows `to - from`
            // to `+Infinity`, yielding `NaN`, not `from`).
            return if (!folded.isNaN()) RemoteFloat(folded) else null
        }

        // Note: `lerp(from, to, 0f)` is intentionally NOT folded to `from` when `from` or `to` is
        // dynamic because `to - from` can overflow to `±Infinity` (`±Inf * 0f == NaN`).
        // `lerp(from, to, 1f)` is also NOT folded to `to` because IEEE-754 float32
        // `from + (to - from) * 1f` can differ from `to` due to cancellation when `|from| >> |to|`.
        // Also guard `-0.0f` because runtime `(-0.0f) + (-0.0f - (-0.0f)) * t == +0.0f`.
        if (
            cFrom != null &&
                cTo != null &&
                FloatAlgebra.constantsEqualExact(cFrom, cTo) &&
                cFrom.isFinite() &&
                cFrom.toRawBits() != (-0.0f).toRawBits() &&
                FloatAlgebra.isSafeToCancel(tween)
        ) {
            return RemoteFloat(cFrom)
        }
        if (cFrom == 0f) {
            if (cTo == 1f) return tween
            // Skip `cTo == 0f` so `0f * tween` cannot bypass the `isSafeToCancel(tween)` guard.
            if (cTo != 0f && FloatAlgebra.isSafeToCancel(to)) return to * tween
        }

        // Lift `lerp(cFrom, cTo, constSelect)` into the select branches.
        if (
            cFrom != null && cTo != null && tween is RemoteFloatSelect && tween.hasConstantBranches
        ) {
            val tVal = cFrom + (cTo - cFrom) * tween.ifTrue.constantValueOrNull!!
            val fVal = cFrom + (cTo - cFrom) * tween.ifFalse.constantValueOrNull!!
            if (!tVal.isNaN() && !fVal.isNaN()) {
                return when {
                    !FloatAlgebra.constantsEqualExact(tVal, fVal) ->
                        tween.condition.createSelect(RemoteFloat(tVal), RemoteFloat(fVal))
                    tween.condition.isDeterministic() -> RemoteFloat(tVal)
                    else -> null
                }
            }
        }

        return null
    }

    fun trySimplifyMad(a: RemoteFloat, b: RemoteFloat, c: RemoteFloat): RemoteFloat? {
        val cA = a.constantValueOrNull
        val cB = b.constantValueOrNull
        val cC = c.constantValueOrNull
        if (cA != null && cB != null && cC != null) {
            val folded = cA * cB + cC
            return if (!folded.isNaN()) RemoteFloat(folded) else null
        }

        if (cA == 0f && FloatAlgebra.isSafeToCancel(b)) return c
        if (cB == 0f && FloatAlgebra.isSafeToCancel(a)) return c
        if (cA == 1f) return b + c
        if (cB == 1f) return a + c
        if (cA == -1f) return c - b
        if (cB == -1f) return c - a
        if (cC == 0f && cA != 0f && cB != 0f) return a * b
        if (cA != null && cB != null) {
            val prod = cA * cB
            if (!prod.isNaN()) return c + prod
        }
        val negA = unwrapNeg(a)
        val negB = unwrapNeg(b)
        if (negA != null && negB != null) {
            return mad(negA, negB, c)
        }

        return null
    }

    fun trySimplifyClamp(value: RemoteFloat, min: RemoteFloat, max: RemoteFloat): RemoteFloat? {
        val cMin = min.constantValueOrNull
        val cMax = max.constantValueOrNull
        val cVal = value.constantValueOrNull

        // Match player `OP_CLAMP`: `Math.min(Math.max(min, value), max)` (including `min > max`).
        if (cMin != null && cMax != null && cVal != null) {
            val folded = mathMin(mathMax(cMin, cVal), cMax)
            return if (!folded.isNaN()) RemoteFloat(folded) else null
        }

        // Note: `clamp(value, c, c)` is intentionally NOT folded to `c` for arbitrary dynamic
        // `value` because `value` may be `NaN` at runtime (handled by `IntervalOptimizer` when
        // `value` is proven finite).
        if (cMin == Float.NEGATIVE_INFINITY && cMax == Float.POSITIVE_INFINITY) return value
        if (cMin == Float.NEGATIVE_INFINITY) return min(value, max)
        if (cMax == Float.POSITIVE_INFINITY) return max(value, min)

        // Degenerate bounds where `value` is also one of the bounds.
        // Player `OP_CLAMP` computes `min(max(min, value), max)`:
        // - `min(max(x, x), max) = min(x, max)`
        // - `min(max(min, x), x) = x` whenever `min` is finite and deterministic (even if `min >
        // x`)
        if (value.cacheKey.isDeterministic()) {
            if (value.cacheKey == min.cacheKey) {
                return min(preferNonMutable(value, min), max)
            }
            if (value.cacheKey == max.cacheKey && FloatAlgebra.isSafeToCancel(min)) {
                return preferNonMutable(value, max)
            }
        }

        // Constant-bound simplifications (`lo <= hi` under Java's total order matching
        // `Math.min`/`max`).
        if (
            cMin != null &&
                cMax != null &&
                !cMin.isNaN() &&
                !cMax.isNaN() &&
                java.lang.Float.compare(cMin, cMax) <= 0
        ) {
            // Nested `clamp(clamp(x, lo1, hi1), lo2, hi2)` -> single `clamp` when ranges overlap.
            val innerClamp = tryMatchConstantClamp(value)
            if (innerClamp != null) {
                val (innerVal, lo1, hi1) = innerClamp
                if (java.lang.Float.compare(lo1, hi1) <= 0) {
                    val newLo = mathMax(lo1, cMin)
                    val newHi = mathMin(hi1, cMax)
                    if (java.lang.Float.compare(newLo, newHi) <= 0) {
                        return clamp(value = innerVal, min = newLo.rf, max = newHi.rf)
                    }
                }
            }

            // Redundant bounds on inherently bounded expressions.
            trySimplifyBoundedClamp(value, cMin, cMax, max)?.let {
                return it
            }

            // Lift constant-bound clamp into constant-branch Select.
            if (value is RemoteFloatSelect && value.hasConstantBranches) {
                val tVal = mathMin(mathMax(cMin, value.ifTrue.constantValueOrNull!!), cMax)
                val fVal = mathMin(mathMax(cMin, value.ifFalse.constantValueOrNull!!), cMax)
                if (!tVal.isNaN() && !fVal.isNaN()) {
                    return when {
                        !FloatAlgebra.constantsEqualExact(tVal, fVal) ->
                            value.condition.createSelect(RemoteFloat(tVal), RemoteFloat(fVal))
                        value.condition.isDeterministic() -> RemoteFloat(tVal)
                        else -> null
                    }
                }
            }
        }

        return null
    }

    private fun tryMatchConstantClamp(expr: RemoteFloat): Triple<RemoteFloat, Float, Float>? {
        val key = expr.cacheKey
        if (key !is RemoteOperationCacheKey || key.op != RemoteFloatOperationKey.Clamp) return null
        if (key.args.size != 3) return null
        val lo = (key.args[0] as? RemoteConstantCacheKey)?.value as? Float ?: return null
        val hi = (key.args[1] as? RemoteConstantCacheKey)?.value as? Float ?: return null
        val innerVal = key.args[2].getOrCreateValueOrNull() as? RemoteFloat ?: return null
        return Triple(innerVal, lo, hi)
    }

    private fun trySimplifyBoundedClamp(
        value: RemoteFloat,
        lo: Float,
        hi: Float,
        maxExpr: RemoteFloat,
    ): RemoteFloat? {
        if (value is UnaryRemoteFloatOp) {
            return when (value.op) {
                RemoteFloatOperationKey.Abs -> if (lo <= 0f) min(value, maxExpr) else null
                RemoteFloatOperationKey.Sin,
                RemoteFloatOperationKey.Cos,
                RemoteFloatOperationKey.Sign -> if (lo <= -1f && hi >= 1f) value else null
                else -> null
            }
        }
        val key = value.cacheKey
        if (key is RemoteOperationCacheKey && key.op == RemoteFloatOperationKey.Rand) {
            if (lo <= 0f && hi >= 1f) return value
        }
        return null
    }

    // endregion

    // region Comparisons, Selects & Conversions

    /** Simplifies self-comparisons `x op x` when `x` is finite and deterministic. */
    fun trySimplifySelfComparison(
        a: RemoteFloat,
        b: RemoteFloat,
        op: RemoteFloatOperationKey,
    ): RemoteBoolean? {
        if (a.cacheKey != b.cacheKey || !FloatAlgebra.isSafeToCancel(a)) return null
        return when (op) {
            RemoteFloatOperationKey.CompareEQ,
            RemoteFloatOperationKey.CompareLE,
            RemoteFloatOperationKey.CompareGE -> RemoteBoolean(true)
            RemoteFloatOperationKey.CompareNE,
            RemoteFloatOperationKey.CompareLT,
            RemoteFloatOperationKey.CompareGT -> RemoteBoolean(false)
            else -> null
        }
    }

    /**
     * Simplifies comparison-driven [RemoteFloatSelect] creation:
     * - Self-comparison folding
     * - `selectIfLt/Le(a, b, a, b) -> min(a, b)` and `selectIfGt/Ge(a, b, a, b) -> max(a, b)`
     * - `selectIfLt/Le(x, 0, -x, x)` and `selectIfGt/Ge(x, 0, x, -x)` -> `abs(x)`
     * - Nested same-condition select collapse (`c ? (c ? a : b) : d -> c ? a : d`)
     */
    fun trySimplifyComparisonSelect(
        condition: SelectFloatCondition.FloatComparison,
        ifTrue: RemoteFloat,
        ifFalse: RemoteFloat,
    ): RemoteFloat? {
        val a = condition.a
        val b = condition.b
        val op = condition.op

        // 1. Self-comparison (`x < x`, `x <= x`, etc.) on finite deterministic `x`.
        if (a.cacheKey == b.cacheKey && FloatAlgebra.isSafeToCancel(a)) {
            val result =
                when (op) {
                    FloatComparisonOp.EQ,
                    FloatComparisonOp.LE,
                    FloatComparisonOp.GE -> true
                    FloatComparisonOp.NE,
                    FloatComparisonOp.LT,
                    FloatComparisonOp.GT -> false
                }
            return if (result) ifTrue else ifFalse
        }

        // 2. Min / Max / Abs recognition (guarded by `isSafeToCancel` for NaN fidelity).
        if (FloatAlgebra.isSafeToCancel(a) && FloatAlgebra.isSafeToCancel(b)) {
            when (op) {
                FloatComparisonOp.LT,
                FloatComparisonOp.LE -> {
                    if (ifTrue.cacheKey == a.cacheKey && ifFalse.cacheKey == b.cacheKey) {
                        return min(a, b)
                    }
                    if (ifTrue.cacheKey == b.cacheKey && ifFalse.cacheKey == a.cacheKey) {
                        return max(a, b)
                    }
                    if (
                        b.constantValueOrNull == 0f &&
                            unwrapNeg(ifTrue)?.cacheKey == a.cacheKey &&
                            ifFalse.cacheKey == a.cacheKey
                    ) {
                        return abs(a)
                    }
                }
                FloatComparisonOp.GT,
                FloatComparisonOp.GE -> {
                    if (ifTrue.cacheKey == a.cacheKey && ifFalse.cacheKey == b.cacheKey) {
                        return max(a, b)
                    }
                    if (ifTrue.cacheKey == b.cacheKey && ifFalse.cacheKey == a.cacheKey) {
                        return min(a, b)
                    }
                    if (
                        b.constantValueOrNull == 0f &&
                            ifTrue.cacheKey == a.cacheKey &&
                            unwrapNeg(ifFalse)?.cacheKey == a.cacheKey
                    ) {
                        return abs(a)
                    }
                }
                else -> {}
            }
        }

        return tryCollapseNestedSelect(condition, ifTrue, ifFalse)
    }

    /** Collapses nested selects sharing a deterministic [condition]. */
    fun tryCollapseNestedSelect(
        condition: SelectFloatCondition,
        ifTrue: RemoteFloat,
        ifFalse: RemoteFloat,
    ): RemoteFloat? {
        if (!condition.isDeterministic()) return null
        val collapsedTrue =
            if (
                ifTrue is RemoteFloatSelect &&
                    ifTrue.condition == condition &&
                    ifTrue.ifFalse.cacheKey.isDeterministic()
            ) {
                ifTrue.ifTrue
            } else {
                ifTrue
            }
        val collapsedFalse =
            if (
                ifFalse is RemoteFloatSelect &&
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

    /**
     * Simplifies `value.toRemoteInt()` for round-trips that are exact across all 32-bit floats and
     * constant-branch boolean selects.
     *
     * Note: arbitrary `n.toRemoteFloat().toRemoteInt()` is intentionally NOT folded because 32-bit
     * `Int` values with magnitude > 2^24 lose precision when converted to IEEE-754 `Float`.
     */
    fun trySimplifyToRemoteInt(value: RemoteFloat): RemoteInt? {
        // `(f.toRemoteInt()).toRemoteFloat().toRemoteInt() -> f.toRemoteInt()` and
        // `(bool.toRemoteInt()).toRemoteFloat().toRemoteInt() -> bool.toRemoteInt()` are bit-exact
        // because every finite int produced by `Float.toInt()` (and every 0/1 boolean) round-trips
        // through Float without loss.
        val key = value.cacheKey
        if (key is RemoteOperationCacheKey && key.op == RemoteIntOperationKey.ToFloat) {
            val innerIntKey = key.args.singleOrNull() as? RemoteOperationCacheKey
            if (innerIntKey != null) {
                val isExact =
                    when (innerIntKey.op) {
                        RemoteFloatOperationKey.ToInt -> true
                        BooleanOperationKey.ToRemoteInt -> {
                            val bool =
                                (innerIntKey.args.singleOrNull() as? BaseRemoteStateCacheKey)
                                    ?.getState() as? RemoteBoolean
                            bool != null &&
                                (bool.constantValueOrNull != null ||
                                    bool.floatComparison != null ||
                                    bool.intComparison != null ||
                                    bool.cacheKey is RemoteNamedCacheKey)
                        }
                        else -> false
                    }
                if (isExact) {
                    (innerIntKey.getState() as? RemoteInt)?.let {
                        return it
                    }
                }
            }
        }

        // Lift `.toRemoteInt()` into constant-branch boolean `RemoteFloatSelect`.
        if (
            value is RemoteFloatSelect &&
                value.hasConstantBranches &&
                value.condition is SelectFloatCondition.BooleanCondition
        ) {
            val tInt = value.ifTrue.constantValueOrNull!!.toInt()
            val fInt = value.ifFalse.constantValueOrNull!!.toInt()
            return when {
                tInt != fInt -> value.condition.bool.select(RemoteInt(tInt), RemoteInt(fInt))
                value.condition.isDeterministic() -> RemoteInt(tInt)
                else -> null
            }
        }

        return null
    }

    /**
     * Simplifies `value.toRemoteFloat()` for exact round-trips and constant-branch boolean selects:
     * - `round(x).toRemoteInt().toRemoteFloat() -> round(x)` (bit-exact across all float32 inputs
     *   because player `OP_ROUND` produces a whole float in `[-2^31, 2^31]` and maps `NaN -> 0f`)
     * - `flag.select(c1, c2).toRemoteFloat() -> flag.select(c1.toFloat().rf, c2.toFloat().rf)`
     */
    fun trySimplifyIntToRemoteFloat(value: RemoteInt): RemoteFloat? {
        val key = value.cacheKey
        if (
            key is RemoteOperationCacheKey &&
                key.op == RemoteFloatOperationKey.ToInt &&
                key.args.size == 1
        ) {
            val innerFloat = (key.args[0] as? BaseRemoteStateCacheKey)?.getState() as? RemoteFloat
            if (
                innerFloat is UnaryRemoteFloatOp && innerFloat.op == RemoteFloatOperationKey.Round
            ) {
                return innerFloat
            }
        }
        if (
            value is RemoteIntSelect &&
                value.hasConstantBranches &&
                value.condition is SelectIntCondition.BooleanCondition
        ) {
            val tFloat = value.ifTrue.constantValueOrNull!!.toFloat()
            val fFloat = value.ifFalse.constantValueOrNull!!.toFloat()
            return when {
                !FloatAlgebra.constantsEqualExact(tFloat, fFloat) ->
                    value.condition.bool.select(RemoteFloat(tFloat), RemoteFloat(fFloat))
                value.condition.isDeterministic() -> RemoteFloat(tFloat)
                else -> null
            }
        }
        return null
    }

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
