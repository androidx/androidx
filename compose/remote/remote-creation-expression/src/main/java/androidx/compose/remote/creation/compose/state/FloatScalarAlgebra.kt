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

/** IEEE-754 [Float] algebra policy for [FloatPeepholeOptimizer]. */
internal object FloatAlgebra :
    ScalarAlgebra<Float, RemoteFloat, RemoteFloatOperationKey, SelectFloatCondition> {
    override val zero: Float = 0f
    override val one: Float = 1f

    override fun isZero(value: Float): Boolean = value == 0f

    override fun isOne(value: Float): Boolean = value == 1f

    override fun isNegOne(value: Float): Boolean = value == -1f

    override fun constantsEqualExact(a: Float, b: Float): Boolean = a.toRawBits() == b.toRawBits()

    override fun tryNegateConstant(value: Float): Float? = if (value.isFinite()) -value else null

    override fun tryFlipNegativeAdditiveConstant(value: Float): Float? =
        if (value.isFinite() && value < 0f) -value else null

    override val canAbsorbNegationInDiv: Boolean = true

    override fun isDeterministic(expr: RemoteFloat): Boolean = expr.cacheKey.isDeterministic()

    override fun isSafeToCancel(expr: RemoteFloat): Boolean =
        (expr !is RemoteFloatSelect || !expr.hasNonFiniteConstantBranch) &&
            expr.cacheKey.isDeterministic(requireFiniteFloats = true)

    override fun isDeterministicCondition(condition: SelectFloatCondition): Boolean =
        condition.isDeterministic()

    override fun getConstantFrom(expr: RemoteFloat): Float? = expr.constantValueOrNull

    override fun wrapConstant(value: Float): RemoteFloat = RemoteFloat(value)

    override fun getCacheKey(expr: RemoteFloat): RemoteStateCacheKey = expr.cacheKey

    override fun classifyUnaryOp(op: RemoteFloatOperationKey): AlgebraicOpKind =
        if (op == RemoteFloatOperationKey.UnaryMinus) AlgebraicOpKind.Neg else AlgebraicOpKind.Other

    override fun classifyBinaryOp(op: RemoteFloatOperationKey): AlgebraicOpKind =
        when (op) {
            RemoteFloatOperationKey.Plus -> AlgebraicOpKind.Add
            RemoteFloatOperationKey.Minus -> AlgebraicOpKind.Sub
            RemoteFloatOperationKey.Times -> AlgebraicOpKind.Mul
            RemoteFloatOperationKey.Div -> AlgebraicOpKind.Div
            RemoteFloatOperationKey.Min,
            RemoteFloatOperationKey.Max -> AlgebraicOpKind.Idempotent
            else -> AlgebraicOpKind.Other
        }

    override fun tryMatchUnaryNeg(expr: RemoteFloat): RemoteFloat? =
        if (expr is UnaryRemoteFloatOp && expr.op == RemoteFloatOperationKey.UnaryMinus) {
            expr.operand
        } else {
            null
        }

    override fun tryMatchBinary(expr: RemoteFloat): BinaryMatch<RemoteFloat>? {
        if (expr !is BinaryRemoteFloatOp) return null
        return BinaryMatch(classifyBinaryOp(expr.op), expr.left, expr.right)
    }

    override fun tryMatchAdditive(expr: RemoteFloat): BinaryMatch<RemoteFloat>? {
        if (expr !is BinaryRemoteFloatOp) return null
        val kind =
            when (expr.op) {
                RemoteFloatOperationKey.Plus -> AlgebraicOpKind.Add
                RemoteFloatOperationKey.Minus -> AlgebraicOpKind.Sub
                else -> return null
            }
        if (
            expr.left.constantValueOrNull?.isFinite() == false ||
                expr.right.constantValueOrNull?.isFinite() == false
        ) {
            return null
        }
        return BinaryMatch(kind, expr.left, expr.right)
    }

    override fun tryMatchConstantSelect(
        expr: RemoteFloat
    ): SelectMatch<Float, SelectFloatCondition>? {
        if (expr !is RemoteFloatSelect || !expr.hasConstantBranches) return null
        return SelectMatch(
            expr.condition,
            expr.ifTrue.constantValueOrNull!!,
            expr.ifFalse.constantValueOrNull!!,
        )
    }

    override fun tryEvalConstantUnary(
        op: RemoteFloatOperationKey,
        value: Float,
        directEval: (Float) -> Float,
    ): Float? {
        // Player OP_CBRT evaluates `Math.pow(x, 1/3)` which returns NaN for negative inputs,
        // `+0.0f` for `-0.0f`, and `+Infinity` for `-Infinity` (unlike `kotlin.math.cbrt`).
        if (op == RemoteFloatOperationKey.Cbrt && value.hasNegativeSignBit()) {
            return null
        }
        // Host arithmetic produces IEEE-754 quiet NaN (0x7FC00000), which NanEncoding.isNan
        // intentionally excludes because NanEncoding only matches non-zero variable/op IDs.
        val result = directEval(value)
        return if (result.isNaN()) null else result
    }

    override fun tryEvalConstantBinary(
        op: RemoteFloatOperationKey,
        a: Float,
        b: Float,
        directEval: (Float, Float) -> Float,
    ): Float? {
        val result = directEval(a, b)
        return if (result.isNaN()) null else result
    }

    override fun tryEvalUnaryOnSelectBranch(
        op: RemoteFloatOperationKey,
        value: Float,
        directEval: (Float) -> Float,
    ): Float? {
        // Player OP_CBRT evaluates `Math.pow(x, 1/3)` which returns NaN for negative inputs and
        // `+0.0f` for `-0.0f` (whereas `kotlin.math.cbrt(-0.0f)` returns `-0.0f`).
        if (op == RemoteFloatOperationKey.Cbrt && value.hasNegativeSignBit()) {
            return null
        }
        // Player OP_ROUND evaluates `(float) Math.round(x)`, which saturates outside Int range;
        // only lift within the exact non-saturating finite range.
        if (
            op == RemoteFloatOperationKey.Round &&
                (!value.isFinite() ||
                    value <= Int.MIN_VALUE.toFloat() ||
                    value >= Int.MAX_VALUE.toFloat())
        ) {
            return null
        }
        val result = directEval(value)
        return if (result.isNaN()) null else result
    }

    override fun tryEvalBinaryOnSelectBranch(
        op: RemoteFloatOperationKey,
        a: Float,
        b: Float,
        directEval: (Float, Float) -> Float,
    ): Float? {
        val result = directEval(a, b)
        return if (result.isNaN()) null else result
    }

    override fun canCancelOppositeConstants(
        a: SignedTerm<Float>,
        b: SignedTerm<Float>,
    ): Boolean {
        if (!a.term.isFinite() || !b.term.isFinite()) return false
        val signedA = if (a.sign == TermSign.Positive) a.term else -a.term
        val signedB = if (b.sign == TermSign.Positive) b.term else -b.term
        return signedA + signedB == 0f
    }

    override fun tryCombineAdditiveConstants(
        prev: Float,
        prevIsSub: Boolean,
        next: Float,
        nextIsSub: Boolean,
    ): AdditiveConstFold<Float>? {
        if (!prev.isFinite() || !next.isFinite()) return null
        val prevSigned = if (prevIsSub) -prev else prev
        val delta = if (nextIsSub) -next else next
        val combined = prevSigned + delta
        if (!combined.isFinite()) return null
        return when {
            combined == 0f -> AdditiveConstFold.Zero
            combined < 0f -> AdditiveConstFold.Sub(-combined)
            else -> AdditiveConstFold.Add(combined)
        }
    }

    override fun tryCombineMulDivConstants(
        innerKind: AlgebraicOpKind,
        prev: Float,
        outerKind: AlgebraicOpKind,
        next: Float,
    ): MulDivConstFold<Float>? {
        if (!prev.isFinite() || !next.isFinite()) return null
        val updated =
            when (outerKind) {
                AlgebraicOpKind.Mul ->
                    if (innerKind == AlgebraicOpKind.Mul) prev * next else prev / next
                AlgebraicOpKind.Div ->
                    if (innerKind == AlgebraicOpKind.Mul) prev / next else prev * next
                else -> return null
            }
        if (!updated.isFinite()) return null
        // Reject subnormal/zero underflow where mantissa precision would be lost on dynamic `x`.
        if (
            kotlin.math.abs(updated) < java.lang.Float.MIN_NORMAL &&
                (innerKind == AlgebraicOpKind.Div || (prev != 0f && next != 0f))
        ) {
            return null
        }
        return when {
            innerKind == AlgebraicOpKind.Mul && updated == 0f -> MulDivConstFold.Zero
            updated == 1f -> MulDivConstFold.Identity
            innerKind == AlgebraicOpKind.Mul -> MulDivConstFold.Mul(updated)
            else -> MulDivConstFold.Div(updated)
        }
    }

    override fun tryCombineLinearCoefficients(
        c1: Float,
        c2: Float,
        isSub: Boolean,
        base: RemoteFloat,
    ): MulDivConstFold<Float>? {
        if (!c1.isFinite() || !c2.isFinite() || c1 == 0f || c2 == 0f) return null
        val signedC2 = if (isSub) -c2 else c2
        val opposingSigns = (c1 > 0f && signedC2 < 0f) || (c1 < 0f && signedC2 > 0f)
        if (opposingSigns) {
            if (!isSafeToCancel(base)) return null
        } else {
            if (!isDeterministic(base)) return null
        }
        val combined = c1 + signedC2
        if (!combined.isFinite()) return null
        if (combined == 0f) return MulDivConstFold.Zero
        if (kotlin.math.abs(combined) < java.lang.Float.MIN_NORMAL) return null
        return if (combined == 1f) MulDivConstFold.Identity else MulDivConstFold.Mul(combined)
    }

    override fun trySimplifyDomainUnary(
        op: RemoteFloatOperationKey,
        operand: RemoteFloat,
    ): RemoteFloat? = FloatMathPeepholes.trySimplifyUnary(op, operand)

    override fun trySimplifyDomainBinary(
        op: RemoteFloatOperationKey,
        left: RemoteFloat,
        right: RemoteFloat,
    ): RemoteFloat? = FloatMathPeepholes.trySimplifyBinary(op, left, right)

    override fun tryFoldDomainTrailingConstant(
        op: RemoteFloatOperationKey,
        left: RemoteFloat,
        rConst: Float,
    ): RemoteFloat? = FloatMathPeepholes.tryFoldTrailingConstant(op, left, rConst)

    override fun add(a: RemoteFloat, b: RemoteFloat): RemoteFloat = a + b

    override fun sub(a: RemoteFloat, b: RemoteFloat): RemoteFloat = a - b

    override fun mul(a: RemoteFloat, b: RemoteFloat): RemoteFloat = a * b

    override fun div(a: RemoteFloat, b: RemoteFloat): RemoteFloat = a / b

    override fun addConst(a: RemoteFloat, b: Float): RemoteFloat =
        binaryOp(a, b, RemoteFloatOperationKey.Plus) { l, r -> l + r }

    override fun subConst(a: RemoteFloat, b: Float): RemoteFloat =
        binaryOp(a, b, RemoteFloatOperationKey.Minus) { l, r -> l - r }

    override fun mulConst(a: RemoteFloat, b: Float): RemoteFloat =
        binaryOp(a, b, RemoteFloatOperationKey.Times) { l, r -> l * r }

    override fun divConst(a: RemoteFloat, b: Float): RemoteFloat =
        binaryOp(a, b, RemoteFloatOperationKey.Div) { l, r -> l / r }

    override fun neg(a: RemoteFloat): RemoteFloat = -a

    override fun buildSelect(
        condition: SelectFloatCondition,
        ifTrue: Float,
        ifFalse: Float,
    ): RemoteFloat = condition.createSelect(RemoteFloat(ifTrue), RemoteFloat(ifFalse))

    override fun buildRawUnaryOp(
        op: RemoteFloatOperationKey,
        operand: RemoteFloat,
    ): RemoteFloat = UnaryRemoteFloatOp(op, operand)

    override fun buildRawBinaryOp(
        op: RemoteFloatOperationKey,
        left: RemoteFloat,
        right: RemoteFloat,
    ): RemoteFloat = BinaryRemoteFloatOp(op, left, right)
}

/** Shared peephole optimizer instance for [RemoteFloat] expressions. */
internal val FloatPeepholeOptimizer = ScalarPeepholeOptimizer(FloatAlgebra)

private fun Float.hasNegativeSignBit(): Boolean = toRawBits() < 0
