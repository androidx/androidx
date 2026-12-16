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

/** Wrapping 32-bit [Int] algebra policy for [IntPeepholeOptimizer]. */
internal object IntAlgebra :
    ScalarAlgebra<Int, RemoteInt, RemoteIntOperationKey, SelectIntCondition> {
    override val zero: Int = 0
    override val one: Int = 1

    override fun isZero(value: Int): Boolean = value == 0

    override fun isOne(value: Int): Boolean = value == 1

    override fun isNegOne(value: Int): Boolean = value == -1

    override fun constantsEqualExact(a: Int, b: Int): Boolean = a == b

    override fun tryNegateConstant(value: Int): Int = -value

    override fun tryFlipNegativeAdditiveConstant(value: Int): Int? =
        if (value < 0 && value != Int.MIN_VALUE) -value else null

    override val canAbsorbNegationInDiv: Boolean = false

    override fun isDeterministic(expr: RemoteInt): Boolean = expr.cacheKey.isDeterministic()

    override fun isSafeToCancel(expr: RemoteInt): Boolean = expr.cacheKey.isDeterministic()

    override fun isDeterministicCondition(condition: SelectIntCondition): Boolean =
        condition.isDeterministic()

    override fun getConstantFrom(expr: RemoteInt): Int? = expr.constantValueOrNull

    override fun wrapConstant(value: Int): RemoteInt = RemoteInt(value)

    override fun getCacheKey(expr: RemoteInt): RemoteStateCacheKey = expr.cacheKey

    override fun classifyUnaryOp(op: RemoteIntOperationKey): AlgebraicOpKind =
        if (op == RemoteIntOperationKey.Neg) AlgebraicOpKind.Neg else AlgebraicOpKind.Other

    override fun classifyBinaryOp(op: RemoteIntOperationKey): AlgebraicOpKind =
        when (op) {
            RemoteIntOperationKey.Add -> AlgebraicOpKind.Add
            RemoteIntOperationKey.Sub -> AlgebraicOpKind.Sub
            RemoteIntOperationKey.Mul -> AlgebraicOpKind.Mul
            RemoteIntOperationKey.Div -> AlgebraicOpKind.Div
            RemoteIntOperationKey.Min,
            RemoteIntOperationKey.Max,
            RemoteIntOperationKey.And,
            RemoteIntOperationKey.Or -> AlgebraicOpKind.Idempotent
            RemoteIntOperationKey.Xor -> AlgebraicOpKind.SelfZero
            else -> AlgebraicOpKind.Other
        }

    override fun tryMatchUnaryNeg(expr: RemoteInt): RemoteInt? =
        if (expr is UnaryRemoteIntOp && expr.op == RemoteIntOperationKey.Neg) expr.operand else null

    override fun tryMatchBinary(expr: RemoteInt): BinaryMatch<RemoteInt>? {
        if (expr !is BinaryRemoteIntOp) return null
        return BinaryMatch(classifyBinaryOp(expr.op), expr.left, expr.right)
    }

    override fun tryMatchAdditive(expr: RemoteInt): BinaryMatch<RemoteInt>? {
        if (expr !is BinaryRemoteIntOp) return null
        val kind =
            when (expr.op) {
                RemoteIntOperationKey.Add -> AlgebraicOpKind.Add
                RemoteIntOperationKey.Sub -> AlgebraicOpKind.Sub
                else -> return null
            }
        return BinaryMatch(kind, expr.left, expr.right)
    }

    override fun tryMatchConstantSelect(expr: RemoteInt): SelectMatch<Int, SelectIntCondition>? {
        if (expr !is RemoteIntSelect || !expr.hasConstantBranches) return null
        return SelectMatch(
            expr.condition,
            expr.ifTrue.constantValueOrNull!!,
            expr.ifFalse.constantValueOrNull!!,
        )
    }

    override fun tryEvalConstantUnary(
        op: RemoteIntOperationKey,
        value: Int,
        directEval: (Int) -> Int,
    ): Int = directEval(value)

    override fun tryEvalConstantBinary(
        op: RemoteIntOperationKey,
        a: Int,
        b: Int,
        directEval: (Int, Int) -> Int,
    ): Int? {
        if ((op == RemoteIntOperationKey.Div || op == RemoteIntOperationKey.Mod) && b == 0) {
            return null
        }
        return directEval(a, b)
    }

    override fun tryEvalUnaryOnSelectBranch(
        op: RemoteIntOperationKey,
        value: Int,
        directEval: (Int) -> Int,
    ): Int = directEval(value)

    override fun tryEvalBinaryOnSelectBranch(
        op: RemoteIntOperationKey,
        a: Int,
        b: Int,
        directEval: (Int, Int) -> Int,
    ): Int? {
        if ((op == RemoteIntOperationKey.Div || op == RemoteIntOperationKey.Mod) && b == 0) {
            return null
        }
        // IntegerExpressionEvaluator.OP_COPY_SIGN computes `(a ^ (b >> 31)) - (b >> 31)` (flipping
        // `a`'s sign when `b < 0` without taking `|a|`), diverging from host `withSign` when
        // `a < 0`. Skip Select lifting so runtime evaluation is preserved.
        if (op == RemoteIntOperationKey.CopySign) {
            return null
        }
        return directEval(a, b)
    }

    override fun canCancelOppositeConstants(a: SignedTerm<Int>, b: SignedTerm<Int>): Boolean {
        val signedA = if (a.sign == TermSign.Positive) a.term else -a.term
        val signedB = if (b.sign == TermSign.Positive) b.term else -b.term
        return signedA + signedB == 0
    }

    override fun tryCombineAdditiveConstants(
        prev: Int,
        prevIsSub: Boolean,
        next: Int,
        nextIsSub: Boolean,
    ): AdditiveConstFold<Int> {
        val prevSigned = if (prevIsSub) -prev else prev
        val delta = if (nextIsSub) -next else next
        val combined = prevSigned + delta
        return when {
            combined == 0 -> AdditiveConstFold.Zero
            combined < 0 && combined != Int.MIN_VALUE -> AdditiveConstFold.Sub(-combined)
            else -> AdditiveConstFold.Add(combined)
        }
    }

    override fun tryCombineMulDivConstants(
        innerKind: AlgebraicOpKind,
        prev: Int,
        outerKind: AlgebraicOpKind,
        next: Int,
    ): MulDivConstFold<Int>? =
        when (outerKind) {
            AlgebraicOpKind.Mul ->
                if (innerKind == AlgebraicOpKind.Mul) {
                    val prod = prev * next
                    when (prod) {
                        0 -> MulDivConstFold.Zero
                        1 -> MulDivConstFold.Identity
                        else -> MulDivConstFold.Mul(prod)
                    }
                } else {
                    // Integer division is not associative with multiplication: (x / 10) * 2 != x /
                    // 5.
                    null
                }
            AlgebraicOpKind.Div ->
                when (innerKind) {
                    AlgebraicOpKind.Mul ->
                        // Intentionally reassociates `(x * prev) / next -> x * (prev / next)` when
                        // `next` divides `prev` evenly, assuming the intermediate `x * prev`
                        // product does not overflow 32-bit signed `Int` (unlike `(x / prev) / next`
                        // below, where `prev * next` overflows the constants themselves even for
                        // small `x`).
                        if (
                            next != 0 && !(prev == Int.MIN_VALUE && next == -1) && prev % next == 0
                        ) {
                            when (val quot = prev / next) {
                                0 -> MulDivConstFold.Zero
                                1 -> MulDivConstFold.Identity
                                else -> MulDivConstFold.Mul(quot)
                            }
                        } else {
                            null
                        }
                    AlgebraicOpKind.Div -> {
                        val prodLong = prev.toLong() * next.toLong()
                        if (
                            next != 0 &&
                                !(prev == -1 && next != 1 && next != -1) &&
                                prodLong >= Int.MIN_VALUE &&
                                prodLong <= Int.MAX_VALUE
                        ) {
                            val prod = prodLong.toInt()
                            if (prod == 1) MulDivConstFold.Identity else MulDivConstFold.Div(prod)
                        } else {
                            null
                        }
                    }
                    else -> null
                }
            else -> null
        }

    override fun tryCombineLinearCoefficients(
        c1: Int,
        c2: Int,
        isSub: Boolean,
        base: RemoteInt,
    ): MulDivConstFold<Int>? {
        if (!isDeterministic(base)) return null
        return when (val combined = if (isSub) c1 - c2 else c1 + c2) {
            0 -> MulDivConstFold.Zero
            1 -> MulDivConstFold.Identity
            else -> MulDivConstFold.Mul(combined)
        }
    }

    override fun trySimplifyDomainUnary(
        op: RemoteIntOperationKey,
        operand: RemoteInt,
    ): RemoteInt? = IntMathPeepholes.trySimplifyUnary(op, operand)

    override fun trySimplifyDomainBinary(
        op: RemoteIntOperationKey,
        left: RemoteInt,
        right: RemoteInt,
    ): RemoteInt? = IntMathPeepholes.trySimplifyBinary(op, left, right)

    override fun tryFoldDomainTrailingConstant(
        op: RemoteIntOperationKey,
        left: RemoteInt,
        rConst: Int,
    ): RemoteInt? = IntMathPeepholes.tryFoldTrailingConstant(op, left, rConst)

    override fun add(a: RemoteInt, b: RemoteInt): RemoteInt = a + b

    override fun sub(a: RemoteInt, b: RemoteInt): RemoteInt = a - b

    override fun mul(a: RemoteInt, b: RemoteInt): RemoteInt = a * b

    override fun div(a: RemoteInt, b: RemoteInt): RemoteInt = a / b

    override fun addConst(a: RemoteInt, b: Int): RemoteInt =
        binaryOp(a, b, RemoteIntOperationKey.Add) { l, r -> l + r }

    override fun subConst(a: RemoteInt, b: Int): RemoteInt =
        binaryOp(a, b, RemoteIntOperationKey.Sub) { l, r -> l - r }

    override fun mulConst(a: RemoteInt, b: Int): RemoteInt =
        binaryOp(a, b, RemoteIntOperationKey.Mul) { l, r -> l * r }

    override fun divConst(a: RemoteInt, b: Int): RemoteInt =
        binaryOp(a, b, RemoteIntOperationKey.Div) { l, r -> l / r }

    override fun neg(a: RemoteInt): RemoteInt = -a

    override fun buildSelect(
        condition: SelectIntCondition,
        ifTrue: Int,
        ifFalse: Int,
    ): RemoteInt = condition.createSelect(RemoteInt(ifTrue), RemoteInt(ifFalse))

    override fun buildRawUnaryOp(op: RemoteIntOperationKey, operand: RemoteInt): RemoteInt =
        UnaryRemoteIntOp(op, operand)

    override fun buildRawBinaryOp(
        op: RemoteIntOperationKey,
        left: RemoteInt,
        right: RemoteInt,
    ): RemoteInt = BinaryRemoteIntOp(op, left, right)
}

/** Shared peephole optimizer instance for [RemoteInt] expressions. */
internal val IntPeepholeOptimizer = ScalarPeepholeOptimizer(IntAlgebra)
