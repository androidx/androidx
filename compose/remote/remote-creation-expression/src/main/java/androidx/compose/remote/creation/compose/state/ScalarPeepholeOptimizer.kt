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

/** Algebraic category of a scalar unary or binary operation for [ScalarPeepholeOptimizer]. */
internal enum class AlgebraicOpKind {
    Add,
    Sub,
    Mul,
    Div,
    Neg,
    Idempotent,
    SelfZero,
    Other,
}

/** Polarity of an additive term (`+term` or `-term`). */
internal enum class TermSign {
    Positive,
    Negative;

    /** Flips `+` to `-` and `-` to `+`. */
    fun flip(): TermSign = if (this == Positive) Negative else Positive
}

/** Pairs an expression or constant [term] with its additive [sign] (`+term` or `-term`). */
internal data class SignedTerm<out T>(val term: T, val sign: TermSign = TermSign.Positive)

/** Result of folding two trailing additive constants `(x +/- c1) +/- c2`. */
internal sealed interface AdditiveConstFold<out T> {
    data object Zero : AdditiveConstFold<Nothing>

    data class Add<T>(val constant: T) : AdditiveConstFold<T>

    data class Sub<T>(val constant: T) : AdditiveConstFold<T>
}

/** Result of folding trailing multiplicative/divisive constants `(x *|/ c1) *|/ c2`. */
internal sealed interface MulDivConstFold<out T> {
    data object Zero : MulDivConstFold<Nothing>

    data object Identity : MulDivConstFold<Nothing>

    data class Mul<T>(val constant: T) : MulDivConstFold<T>

    data class Div<T>(val constant: T) : MulDivConstFold<T>
}

/** Matched binary AST node exposed to [ScalarPeepholeOptimizer]. */
internal data class BinaryMatch<E>(val kind: AlgebraicOpKind, val left: E, val right: E)

/** Matched constant-branch conditional select AST node exposed to [ScalarPeepholeOptimizer]. */
internal data class SelectMatch<T : Any, Cond>(
    val condition: Cond,
    val ifTrue: T,
    val ifFalse: T,
)

/**
 * Domain policy isolating numeric differences (IEEE-754 [Float] vs wrapping 32-bit [Int]) from the
 * shared algebraic rewrite rules in [ScalarPeepholeOptimizer].
 *
 * Domain-specific peephole modules plug into this policy through [trySimplifyDomainUnary],
 * [trySimplifyDomainBinary], and [tryFoldDomainTrailingConstant] so the core engine remains purely
 * algebraic and domain-agnostic.
 */
internal interface ScalarAlgebra<T : Any, E, Op : RemoteOperation, Cond> {
    val zero: T
    val one: T

    fun isZero(value: T): Boolean

    fun isOne(value: T): Boolean

    /** Returns `true` when [value] equals `-1`, enabling `x * -1 -> -x` and `x / -1 -> -x`. */
    fun isNegOne(value: T): Boolean = false

    fun constantsEqualExact(a: T, b: T): Boolean

    /**
     * Returns `-value` when negating [value] is safe to fold into a sibling factor or divisor, or
     * `null` if negation should not be absorbed (for example, non-finite floats).
     */
    fun tryNegateConstant(value: T): T? = null

    /**
     * Returns `-value` when [value] is a negative additive constant that can be canonicalized to
     * its positive magnitude (`x + (-c) -> x - c` and `x - (-c) -> x + c`), or `null` otherwise.
     */
    fun tryFlipNegativeAdditiveConstant(value: T): T? = null

    /**
     * Whether unary negation can be absorbed across division (`(-a) / (-b) -> a / b`, `(-a) / c ->
     * a / (-c)`, `c / (-a) -> (-c) / a`). `true` for IEEE-754 [Float], `false` for wrapping 32-bit
     * [Int] where `Int.MIN_VALUE` breaks sign symmetry.
     */
    val canAbsorbNegationInDiv: Boolean
        get() = false

    /** Checks whether binary [op] is commutative for constant-to-RHS canonicalization. */
    fun isCommutative(op: Op): Boolean {
        val kind = classifyBinaryOp(op)
        return kind == AlgebraicOpKind.Add ||
            kind == AlgebraicOpKind.Mul ||
            kind == AlgebraicOpKind.Idempotent ||
            kind == AlgebraicOpKind.SelfZero
    }

    /** Checks whether evaluating [expr] twice in the same frame yields identical values. */
    fun isDeterministic(expr: E): Boolean

    /**
     * Checks whether `expr - expr` is guaranteed to evaluate to [zero].
     *
     * Safe to cancel:
     * - Deterministic named state or pure integer math (e.g., `(x + y) - x` simplifies to `y`).
     *
     * Not safe to cancel:
     * - Non-deterministic calls such as [rand], where `rand() - rand()` samples two independent
     *   values.
     * - [RemoteFloat] expressions that may evaluate to `Infinity` or `NaN` (e.g., `(1f / y) - (1f /
     *   y)` when `y == 0f`, where `Infinity - Infinity` must remain `NaN` rather than `0f`).
     */
    fun isSafeToCancel(expr: E): Boolean

    /** Checks whether [condition] evaluates deterministically without side effects or [rand]. */
    fun isDeterministicCondition(condition: Cond): Boolean

    /** Extracts the known constant value of [expr], or returns `null` if [expr] is dynamic. */
    fun getConstantFrom(expr: E): T?

    fun wrapConstant(value: T): E

    /** Returns the structural [RemoteStateCacheKey] identifying [expr]. */
    fun getCacheKey(expr: E): RemoteStateCacheKey

    /** Classifies [op] into its [AlgebraicOpKind] category for unary rewrites. */
    fun classifyUnaryOp(op: Op): AlgebraicOpKind

    /** Classifies [op] into its [AlgebraicOpKind] category for binary rewrites. */
    fun classifyBinaryOp(op: Op): AlgebraicOpKind

    /** Unwraps and returns the inner operand if [expr] is unary negation, or `null`. */
    fun tryMatchUnaryNeg(expr: E): E?

    /** Unpacks [expr] into a [BinaryMatch] if it is a binary node, or returns `null`. */
    fun tryMatchBinary(expr: E): BinaryMatch<E>?

    /**
     * Unpacks [expr] into a [BinaryMatch] if it is an unpackable [AlgebraicOpKind.Add] or
     * [AlgebraicOpKind.Sub] node.
     */
    fun tryMatchAdditive(expr: E): BinaryMatch<E>?

    /**
     * Unpacks [expr] into a [SelectMatch] if it selects between two constants, or returns `null`.
     */
    fun tryMatchConstantSelect(expr: E): SelectMatch<T, Cond>?

    fun tryEvalConstantUnary(op: Op, value: T, directEval: (T) -> T): T?

    fun tryEvalConstantBinary(op: Op, a: T, b: T, directEval: (T, T) -> T): T?

    fun tryEvalUnaryOnSelectBranch(op: Op, value: T, directEval: (T) -> T): T?

    fun tryEvalBinaryOnSelectBranch(op: Op, a: T, b: T, directEval: (T, T) -> T): T?

    fun canCancelOppositeConstants(a: SignedTerm<T>, b: SignedTerm<T>): Boolean

    fun tryCombineAdditiveConstants(
        prev: T,
        prevIsSub: Boolean,
        next: T,
        nextIsSub: Boolean,
    ): AdditiveConstFold<T>?

    fun tryCombineMulDivConstants(
        innerKind: AlgebraicOpKind,
        prev: T,
        outerKind: AlgebraicOpKind,
        next: T,
    ): MulDivConstFold<T>?

    /**
     * Combines linear like-term coefficients `(base * c1) +/- (base * c2)` into a single
     * multiplicative fold result, or `null` if combining is unsafe for [base].
     */
    fun tryCombineLinearCoefficients(
        c1: T,
        c2: T,
        isSub: Boolean,
        base: E,
    ): MulDivConstFold<T>? = null

    /** Optional domain-specific unary rewrite (for example, `abs(abs(x)) -> abs(x)`). */
    fun trySimplifyDomainUnary(op: Op, operand: E): E? = null

    /**
     * Optional domain-specific binary rewrite (for example, bitwise, `pow`, `rem`, `min`/`max`).
     */
    fun trySimplifyDomainBinary(op: Op, left: E, right: E): E? = null

    /** Optional domain-specific trailing constant rewrite (`min`/`max`, bitwise/shift chains). */
    fun tryFoldDomainTrailingConstant(op: Op, left: E, rConst: T): E? = null

    fun add(a: E, b: E): E

    fun sub(a: E, b: E): E

    fun mul(a: E, b: E): E

    fun div(a: E, b: E): E

    fun addConst(a: E, b: T): E = add(a, wrapConstant(b))

    fun subConst(a: E, b: T): E = sub(a, wrapConstant(b))

    fun mulConst(a: E, b: T): E = mul(a, wrapConstant(b))

    fun divConst(a: E, b: T): E = div(a, wrapConstant(b))

    fun neg(a: E): E

    fun buildSelect(condition: Cond, ifTrue: T, ifFalse: T): E

    /** Constructs an unsimplified unary AST node applying [op] to [operand]. */
    fun buildRawUnaryOp(op: Op, operand: E): E

    /** Constructs an unsimplified binary AST node applying [op] to [left] and [right]. */
    fun buildRawBinaryOp(op: Op, left: E, right: E): E
}

/**
 * Shared creation-time algebraic simplifier for scalar remote expressions ([RemoteFloat] and
 * [RemoteInt]).
 *
 * Implements smart-constructor rewrites over typed AST nodes:
 * - Constant folding
 * - Algebraic identities (`x + 0`, `x - 0`, `0 - x`, `x * 0`, `x * 1`, `x * -1`, `0 / x`, `x / 1`,
 *   `x / -1`) and canonical constant placement (constants on RHS, positive additive RHS constants)
 * - Negation canonicalization (`-(-x) -> x`, `-(a - b) -> b - a`, `-(x + c) -> (-x) - c`, `a + (-b)
 *   -> a - b`, `a - (-b) -> a + b`, `(-a) * (-b) -> a * b`, `(-x) * c -> x * (-c)`)
 * - Creation-time trailing constant reassociation (`(x +/- c1) +/- c2`, `(x *|/ c1) *|/ c2`)
 * - Opposite-sign additive cancellation (`y + (c - y) -> c`, `(a + b) - a -> b`, bounded multi-term
 *   flattening for `(a + b + c) - a` and `(a + c1) + (b + c2)`) and like-term linear combining
 *   (`x + x -> x * 2`, `(x * c1) +/- (x * c2)`)
 * - Idempotent / self-cancelling collapse (`min`, `max`, `and`, `or`, `xor`)
 * - Conditional `Select` lifting (`op(select)`, `c op select`, `select op c`, `select op select`)
 *   with constant-branch collapse when both branches evaluate to the exact same value
 * - Delegation to domain-specific peephole hooks on [ScalarAlgebra]
 */
internal class ScalarPeepholeOptimizer<T : Any, E, Op : RemoteOperation, Cond>(
    internal val algebra: ScalarAlgebra<T, E, Op, Cond>
) {
    /** Simplifies a unary operation `op(operand)` at AST creation time. */
    fun simplifyUnaryOp(op: Op, operand: E, directEval: (T) -> T): E {
        algebra.getConstantFrom(operand)?.let { c ->
            val folded = algebra.tryEvalConstantUnary(op, c, directEval)
            return if (folded != null) {
                algebra.wrapConstant(folded)
            } else {
                algebra.buildRawUnaryOp(op, operand)
            }
        }

        // 1. Generic negation rules (`-(-x) -> x`, `-(a - b) -> b - a`, `-(x + c) -> (-x) - c`).
        if (algebra.classifyUnaryOp(op) == AlgebraicOpKind.Neg) {
            trySimplifyNegation(operand)?.let {
                return it
            }
        }

        // 2. Domain-specific unary peepholes (idempotence, parity, bitwise identities, etc.).
        algebra.trySimplifyDomainUnary(op, operand)?.let {
            return it
        }

        // 3. Lift unary op into constant-branch Select (`op(cond.select(t, f))`).
        algebra.tryMatchConstantSelect(operand)?.let { sel ->
            val newTrue = algebra.tryEvalUnaryOnSelectBranch(op, sel.ifTrue, directEval)
            val newFalse = algebra.tryEvalUnaryOnSelectBranch(op, sel.ifFalse, directEval)
            if (newTrue != null && newFalse != null) {
                if (algebra.constantsEqualExact(newTrue, newFalse)) {
                    if (algebra.isDeterministicCondition(sel.condition)) {
                        return algebra.wrapConstant(newTrue)
                    }
                } else {
                    return algebra.buildSelect(sel.condition, newTrue, newFalse)
                }
            }
        }

        return algebra.buildRawUnaryOp(op, operand)
    }

    /** Simplifies a binary operation `left op right` at AST creation time. */
    fun simplifyBinaryOp(op: Op, left: E, right: E, directEval: (T, T) -> T): E =
        simplifyBinaryOpInternal(
            op = op,
            left = left,
            lConst = algebra.getConstantFrom(left),
            right = right,
            rConst = algebra.getConstantFrom(right),
            directEval = directEval,
        )

    /**
     * Simplifies `lConst op right` with an unboxed left constant, avoiding eager wrapper
     * allocations on fast paths.
     */
    fun simplifyBinaryOpLeftConst(op: Op, lConst: T, right: E, directEval: (T, T) -> T): E =
        simplifyBinaryOpInternal(
            op = op,
            left = null,
            lConst = lConst,
            right = right,
            rConst = algebra.getConstantFrom(right),
            directEval = directEval,
        )

    /**
     * Simplifies `left op rConst` with an unboxed right constant, avoiding eager wrapper
     * allocations on fast paths.
     */
    fun simplifyBinaryOpRightConst(op: Op, left: E, rConst: T, directEval: (T, T) -> T): E =
        simplifyBinaryOpInternal(
            op = op,
            left = left,
            lConst = algebra.getConstantFrom(left),
            right = null,
            rConst = rConst,
            directEval = directEval,
        )

    private fun trySimplifyNegation(operand: E): E? {
        // `-(-x) -> x`
        algebra.tryMatchUnaryNeg(operand)?.let {
            return it
        }
        // `-(a - b) -> b - a`, `-((-x) + c) -> x - c`, `-(x + c) -> (-x) - c`,
        // `-(x - c) -> (-x) + c`
        val firstAdditive = algebra.tryMatchAdditive(operand) ?: return null
        val firstConst = algebra.getConstantFrom(firstAdditive.right)
        if (firstConst == null) {
            return if (firstAdditive.kind == AlgebraicOpKind.Sub) {
                algebra.sub(firstAdditive.right, firstAdditive.left)
            } else {
                null
            }
        }
        // Peel chained trailing-constant additions/subtractions iteratively so deep overflowing
        // float chains (`(((x + MAX) + MAX) + ...)`) never blow the call stack.
        val trailingConsts = ArrayList<T>(4)
        val wasSub = ArrayList<Boolean>(4)
        trailingConsts.add(firstConst)
        wasSub.add(firstAdditive.kind == AlgebraicOpKind.Sub)
        var base = firstAdditive.left
        while (true) {
            val nextAdditive = algebra.tryMatchAdditive(base) ?: break
            val nextConst = algebra.getConstantFrom(nextAdditive.right) ?: break
            trailingConsts.add(nextConst)
            wasSub.add(nextAdditive.kind == AlgebraicOpKind.Sub)
            base = nextAdditive.left
        }
        var acc =
            algebra.tryMatchUnaryNeg(base)
                ?: algebra
                    .tryMatchAdditive(base)
                    ?.takeIf { it.kind == AlgebraicOpKind.Sub }
                    ?.let {
                        algebra.sub(it.right, it.left)
                    }
                ?: algebra.neg(base)
        for (i in trailingConsts.lastIndex downTo 0) {
            acc =
                if (wasSub[i]) {
                    algebra.addConst(acc, trailingConsts[i])
                } else {
                    algebra.subConst(acc, trailingConsts[i])
                }
        }
        return acc
    }

    private fun simplifyBinaryOpInternal(
        op: Op,
        left: E?,
        lConst: T?,
        right: E?,
        rConst: T?,
        directEval: (T, T) -> T,
    ): E {
        val kind = algebra.classifyBinaryOp(op)

        // 1. Annihilating-zero short-circuits precede directEval so `0 / 0` and `Inf * 0f` match
        //    runtime/baseline semantics without dividing by zero or producing NaN.
        if (
            kind == AlgebraicOpKind.Mul &&
                ((rConst != null && algebra.isZero(rConst)) ||
                    (lConst != null && algebra.isZero(lConst)))
        ) {
            return algebra.wrapConstant(algebra.zero)
        }
        if (kind == AlgebraicOpKind.Div && lConst != null && algebra.isZero(lConst)) {
            return algebra.wrapConstant(algebra.zero)
        }

        // 2. Constant folding when both operands are known constants.
        if (lConst != null && rConst != null) {
            val folded = algebra.tryEvalConstantBinary(op, lConst, rConst, directEval)
            return if (folded != null) {
                algebra.wrapConstant(folded)
            } else {
                algebra.buildRawBinaryOp(
                    op,
                    left ?: algebra.wrapConstant(lConst),
                    right ?: algebra.wrapConstant(rConst),
                )
            }
        }

        // At most one operand is a constant below: when rConst != null, left != null; when
        // lConst != null, right != null.

        // 3. Algebraic identities, canonical constant placement (constants on RHS), and sign
        //    absorption with constants.
        trySimplifyIdentityOrConstPlacement(op, kind, left, lConst, right, rConst, directEval)
            ?.let {
                return it
            }

        // 4. Reassociate trailing constants at creation time (`(x op1 c1) op2 c2`).
        if (rConst != null) {
            tryFoldTrailingConstant(kind, left!!, rConst)?.let {
                return it
            }
            algebra.tryFoldDomainTrailingConstant(op, left, rConst)?.let {
                return it
            }
        }

        // 5. Lift binary op across constant-branch Select nodes before materializing constant
        //    wrappers.
        tryLiftBinaryOverSelect(op, left, lConst, right, rConst, directEval)?.let {
            return it
        }

        val leftExpr = left ?: algebra.wrapConstant(lConst!!)
        val rightExpr = right ?: algebra.wrapConstant(rConst!!)

        // 6. Negation absorption across dynamic operands (`a + (-b)`, `a - (-b)`, `(-a) * (-b)`).
        if (lConst == null && rConst == null) {
            tryAbsorbDynamicNegation(kind, leftExpr, rightExpr)?.let {
                return it
            }
        }

        // 7. Generic DAG simplifications (additive cancellation, like terms, idempotent,
        // self-zero).
        trySimplifyAlgebraicDag(kind, leftExpr, rightExpr)?.let {
            return it
        }

        // 8. Domain-specific binary peepholes (`min`/`max` bounds, bitwise, `pow`, `rem`, etc.).
        algebra.trySimplifyDomainBinary(op, leftExpr, rightExpr)?.let {
            return it
        }

        return algebra.buildRawBinaryOp(op, leftExpr, rightExpr)
    }

    private fun trySimplifyIdentityOrConstPlacement(
        op: Op,
        kind: AlgebraicOpKind,
        left: E?,
        lConst: T?,
        right: E?,
        rConst: T?,
        directEval: (T, T) -> T,
    ): E? {
        when (kind) {
            AlgebraicOpKind.Add -> {
                if (rConst != null) {
                    if (algebra.isZero(rConst)) return left!!
                    algebra.tryFlipNegativeAdditiveConstant(rConst)?.let { pos ->
                        return algebra.subConst(left!!, pos)
                    }
                }
                if (lConst != null) {
                    return if (algebra.isZero(lConst)) {
                        right!!
                    } else {
                        algebra.addConst(right!!, lConst)
                    }
                }
            }
            AlgebraicOpKind.Sub -> {
                if (rConst != null) {
                    if (algebra.isZero(rConst)) return left!!
                    algebra.tryFlipNegativeAdditiveConstant(rConst)?.let { pos ->
                        return algebra.addConst(left!!, pos)
                    }
                }
                if (lConst != null) {
                    return if (algebra.isZero(lConst)) {
                        algebra.neg(right!!)
                    } else {
                        algebra.addConst(algebra.neg(right!!), lConst)
                    }
                }
            }
            AlgebraicOpKind.Mul -> {
                if (rConst != null) {
                    if (algebra.isOne(rConst)) return left!!
                    if (algebra.isNegOne(rConst)) {
                        tryFoldTrailingConstant(kind, left!!, rConst)?.let {
                            return it
                        }
                        return algebra.neg(left)
                    }
                    val negLeft = algebra.tryMatchUnaryNeg(left!!)
                    if (negLeft != null) {
                        algebra.tryNegateConstant(rConst)?.let { negC ->
                            return algebra.mulConst(negLeft, negC)
                        }
                    }
                }
                if (lConst != null) {
                    return if (algebra.isOne(lConst)) {
                        right!!
                    } else {
                        algebra.mulConst(right!!, lConst)
                    }
                }
            }
            AlgebraicOpKind.Div -> {
                if (rConst != null) {
                    if (algebra.isOne(rConst)) return left!!
                    if (algebra.isNegOne(rConst)) {
                        tryFoldTrailingConstant(kind, left!!, rConst)?.let {
                            return it
                        }
                        return algebra.neg(left)
                    }
                    if (algebra.canAbsorbNegationInDiv && !algebra.isZero(rConst)) {
                        val negLeft = algebra.tryMatchUnaryNeg(left!!)
                        if (negLeft != null) {
                            algebra.tryNegateConstant(rConst)?.let { negC ->
                                return algebra.divConst(negLeft, negC)
                            }
                        }
                    }
                }
                if (lConst != null && algebra.canAbsorbNegationInDiv) {
                    val negRight = algebra.tryMatchUnaryNeg(right!!)
                    if (negRight != null) {
                        algebra.tryNegateConstant(lConst)?.let { negC ->
                            return algebra.div(algebra.wrapConstant(negC), negRight)
                        }
                    }
                }
            }
            AlgebraicOpKind.Idempotent,
            AlgebraicOpKind.SelfZero -> {
                // Canonicalize commutative `c op x -> x op c` so trailing-constant folding and
                // cache-key deduplication match regardless of operand order.
                if (lConst != null && algebra.isCommutative(op)) {
                    return simplifyBinaryOpRightConst(op, right!!, lConst, directEval)
                }
            }
            else -> {}
        }
        return null
    }

    private fun tryLiftBinaryOverSelect(
        op: Op,
        left: E?,
        lConst: T?,
        right: E?,
        rConst: T?,
        directEval: (T, T) -> T,
    ): E? {
        if (lConst != null) {
            algebra.tryMatchConstantSelect(right!!)?.let { rSel ->
                foldSelectWithConstant(op, lConst, rSel, isLeftConstant = true, directEval)?.let {
                    return it
                }
            }
        }
        if (rConst != null) {
            algebra.tryMatchConstantSelect(left!!)?.let { lSel ->
                foldSelectWithConstant(op, rConst, lSel, isLeftConstant = false, directEval)?.let {
                    return it
                }
            }
        }
        if (left != null && right != null) {
            val lSel = algebra.tryMatchConstantSelect(left)
            val rSel = algebra.tryMatchConstantSelect(right)
            if (
                lSel != null &&
                    rSel != null &&
                    lSel.condition == rSel.condition &&
                    algebra.isDeterministicCondition(lSel.condition)
            ) {
                foldSelectWithSelect(op, lSel, rSel, directEval)?.let {
                    return it
                }
            }
        }
        return null
    }

    private fun tryAbsorbDynamicNegation(kind: AlgebraicOpKind, left: E, right: E): E? {
        val negLeft = algebra.tryMatchUnaryNeg(left)
        val negRight = algebra.tryMatchUnaryNeg(right)
        return when (kind) {
            AlgebraicOpKind.Add ->
                when {
                    // `a + (-b) -> a - b` (including `(-a) + (-b) -> (-a) - b`)
                    negRight != null -> algebra.sub(left, negRight)
                    // `(-a) + b -> b - a` (non-constant `b`; `(-a) + c` stays canonical for `c -
                    // a`)
                    negLeft != null -> algebra.sub(right, negLeft)
                    else -> null
                }
            AlgebraicOpKind.Sub ->
                if (negRight != null) {
                    // `a - (-b) -> a + b`
                    algebra.add(left, negRight)
                } else {
                    null
                }
            AlgebraicOpKind.Mul ->
                if (negLeft != null && negRight != null) {
                    // `(-a) * (-b) -> a * b`
                    algebra.mul(negLeft, negRight)
                } else {
                    null
                }
            AlgebraicOpKind.Div ->
                if (algebra.canAbsorbNegationInDiv && negLeft != null && negRight != null) {
                    // `(-a) / (-b) -> a / b` (Float only)
                    algebra.div(negLeft, negRight)
                } else {
                    null
                }
            else -> null
        }
    }

    private fun trySimplifyAlgebraicDag(kind: AlgebraicOpKind, leftExpr: E, rightExpr: E): E? =
        when (kind) {
            AlgebraicOpKind.Add ->
                trySimplifyMatchingOppositeSignTerms(leftExpr, rightExpr, subtractRight = false)
                    ?: tryCombineLikeAdditiveTerms(leftExpr, rightExpr, subtractRight = false)
                    ?: trySimplifyMultiTermAdditive(leftExpr, rightExpr, subtractRight = false)
            AlgebraicOpKind.Sub ->
                trySimplifyMatchingOppositeSignTerms(leftExpr, rightExpr, subtractRight = true)
                    ?: tryCombineLikeAdditiveTerms(leftExpr, rightExpr, subtractRight = true)
                    ?: trySimplifyMultiTermAdditive(leftExpr, rightExpr, subtractRight = true)
            AlgebraicOpKind.Idempotent ->
                if (
                    algebra.getCacheKey(leftExpr) == algebra.getCacheKey(rightExpr) &&
                        algebra.isDeterministic(leftExpr) &&
                        algebra.isDeterministic(rightExpr)
                ) {
                    preferNonMutable(leftExpr, rightExpr)
                } else {
                    null
                }
            AlgebraicOpKind.SelfZero ->
                if (
                    algebra.getCacheKey(leftExpr) == algebra.getCacheKey(rightExpr) &&
                        algebra.isDeterministic(leftExpr) &&
                        algebra.isDeterministic(rightExpr)
                ) {
                    algebra.wrapConstant(algebra.zero)
                } else {
                    null
                }
            else -> null
        }

    /**
     * Folds a trailing constant [rConst] into [left] if [left] is a compatible `Add`/`Sub` or
     * `Mul`/`Div` node with a constant right-hand operand.
     */
    internal fun tryFoldTrailingConstant(kind: AlgebraicOpKind, left: E, rConst: T): E? {
        val inner = algebra.tryMatchBinary(left) ?: return null
        val prevConst = algebra.getConstantFrom(inner.right) ?: return null

        if (
            (kind == AlgebraicOpKind.Add || kind == AlgebraicOpKind.Sub) &&
                (inner.kind == AlgebraicOpKind.Add || inner.kind == AlgebraicOpKind.Sub)
        ) {
            val folded =
                algebra.tryCombineAdditiveConstants(
                    prev = prevConst,
                    prevIsSub = inner.kind == AlgebraicOpKind.Sub,
                    next = rConst,
                    nextIsSub = kind == AlgebraicOpKind.Sub,
                ) ?: return null
            return when (folded) {
                AdditiveConstFold.Zero -> inner.left
                is AdditiveConstFold.Add -> algebra.addConst(inner.left, folded.constant)
                is AdditiveConstFold.Sub -> algebra.subConst(inner.left, folded.constant)
            }
        }

        if (
            (kind == AlgebraicOpKind.Mul || kind == AlgebraicOpKind.Div) &&
                (inner.kind == AlgebraicOpKind.Mul || inner.kind == AlgebraicOpKind.Div)
        ) {
            val folded =
                algebra.tryCombineMulDivConstants(
                    innerKind = inner.kind,
                    prev = prevConst,
                    outerKind = kind,
                    next = rConst,
                ) ?: return null
            return applyMulDivFold(inner.left, folded)
        }

        return null
    }

    /** Rebuilds an expression from [base] and the combined constant result [folded]. */
    private fun applyMulDivFold(base: E, folded: MulDivConstFold<T>): E =
        when (folded) {
            MulDivConstFold.Zero -> algebra.wrapConstant(algebra.zero)
            MulDivConstFold.Identity -> base
            is MulDivConstFold.Mul -> algebra.mulConst(base, folded.constant)
            is MulDivConstFold.Div -> algebra.divConst(base, folded.constant)
        }

    /**
     * Absorbs one outer unary negation from [t] by unwrapping [SignedTerm.term] and flipping
     * [SignedTerm.sign].
     *
     * Turns `SignedTerm(-x, Positive)` into `SignedTerm(x, Negative)` and `SignedTerm(-x,
     * Negative)` into `SignedTerm(x, Positive)`, leaving non-negated terms unchanged.
     */
    private fun normalizeSign(t: SignedTerm<E>): SignedTerm<E> {
        val unwrapped = algebra.tryMatchUnaryNeg(t.term)
        return if (unwrapped != null) SignedTerm(unwrapped, t.sign.flip()) else t
    }

    /**
     * Splits an additive [SignedTerm] into its signed left and right child terms, or `null`.
     *
     * Absorbs outer unary negation first and propagates [SignedTerm.sign] across `+` and `-`:
     * `-(a - b)` unpacks to `(-a, +b)`, `-(a + b)` unpacks to `(-a, -b)`, and `+(a - b)` unpacks to
     * `(+a, -b)`.
     */
    private fun unpackAdditive(t: SignedTerm<E>): Pair<SignedTerm<E>, SignedTerm<E>>? {
        val norm = normalizeSign(t)
        val bin = algebra.tryMatchAdditive(norm.term) ?: return null
        val rightSign = if (bin.kind == AlgebraicOpKind.Sub) norm.sign.flip() else norm.sign
        return SignedTerm(bin.left, norm.sign) to SignedTerm(bin.right, rightSign)
    }

    /**
     * Materializes [t] back into an expression, negating [SignedTerm.term] when [SignedTerm.sign]
     * is [TermSign.Negative].
     */
    private fun toExpr(t: SignedTerm<E>): E =
        if (t.sign == TermSign.Positive) t.term else algebra.neg(t.term)

    /**
     * Checks whether signed terms [a] and [b] sum to zero safely.
     *
     * Unwraps at most one unary negation on each operand and delegates determinism/finiteness
     * safety to [ScalarAlgebra.isSafeToCancel].
     */
    internal fun sumsToZero(a: SignedTerm<E>, b: SignedTerm<E>): Boolean {
        val normA = normalizeSign(a)
        val normB = normalizeSign(b)

        val aConst = algebra.getConstantFrom(normA.term)
        val bConst = algebra.getConstantFrom(normB.term)
        if (aConst != null && bConst != null) {
            return algebra.canCancelOppositeConstants(
                SignedTerm(aConst, normA.sign),
                SignedTerm(bConst, normB.sign),
            )
        }
        if (normA.sign == normB.sign) return false
        return algebra.getCacheKey(normA.term) == algebra.getCacheKey(normB.term) &&
            algebra.isSafeToCancel(normA.term) &&
            algebra.isSafeToCancel(normB.term)
    }

    /** Sums two signed terms, placing a positive term first when available. */
    internal fun sumSigned(a: SignedTerm<E>, b: SignedTerm<E>): E =
        when {
            a.sign == TermSign.Positive && b.sign == TermSign.Positive ->
                algebra.add(a.term, b.term)
            a.sign == TermSign.Positive -> algebra.sub(a.term, b.term)
            b.sign == TermSign.Positive -> algebra.sub(b.term, a.term)
            else -> algebra.sub(algebra.neg(a.term), b.term)
        }

    /**
     * Cancels matching opposite-sign terms across `left + right` or `left - right` up to one level
     * deep.
     *
     * Handles direct cancellation (`a - a`), one-sided nested cancellation (`y + (c - y)`), and
     * immediate child cross-cancellation (`(a + c) + (b - c)`).
     */
    internal fun trySimplifyMatchingOppositeSignTerms(
        left: E,
        right: E,
        subtractRight: Boolean,
    ): E? {
        val a = SignedTerm(left, TermSign.Positive)
        val b = SignedTerm(right, if (subtractRight) TermSign.Negative else TermSign.Positive)
        if (sumsToZero(a, b)) {
            return algebra.wrapConstant(algebra.zero)
        }

        val aParts = unpackAdditive(a)
        val bParts = unpackAdditive(b)

        // a + (b0 + b1)
        if (bParts != null) {
            val (b0, b1) = bParts
            if (sumsToZero(a, b0)) return toExpr(b1)
            if (sumsToZero(a, b1)) return toExpr(b0)
        }
        // (a0 + a1) + b
        if (aParts != null) {
            val (a0, a1) = aParts
            if (sumsToZero(a0, b)) return toExpr(a1)
            if (sumsToZero(a1, b)) return toExpr(a0)
        }
        // (a0 + a1) + (b0 + b1)
        if (aParts != null && bParts != null) {
            val (a0, a1) = aParts
            val (b0, b1) = bParts
            if (sumsToZero(a0, b0)) return sumSigned(a1, b1)
            if (sumsToZero(a0, b1)) return sumSigned(a1, b0)
            if (sumsToZero(a1, b0)) return sumSigned(a0, b1)
            if (sumsToZero(a1, b1)) return sumSigned(a0, b0)
        }
        return null
    }

    /**
     * Combines linear like terms `x + x -> x * 2`, `(x * c1) +/- (x * c2) -> x * (c1 +/- c2)`,
     * `(x * c) +/- x`, and `(-x) - x -> x * (-2)`.
     */
    private fun tryCombineLikeAdditiveTerms(left: E, right: E, subtractRight: Boolean): E? {
        val (leftBase, leftCoeff) = extractLinearTerm(left) ?: return null
        val (rightBase, rightCoeff) = extractLinearTerm(right) ?: return null
        val leftKey = algebra.getCacheKey(leftBase)
        val rightKey = algebra.getCacheKey(rightBase)
        if (leftKey != rightKey) return null
        // Do not collapse mixed mutable and read-only aliases (or expressions wrapping them)
        // sharing a raw state ID: their `isResultWholeNumber` semantics differ.
        if (
            (leftBase is MutableRemoteValue<*>) != (rightBase is MutableRemoteValue<*>) ||
                leftKey.isResultWholeNumber != rightKey.isResultWholeNumber
        ) {
            return null
        }

        val folded =
            algebra.tryCombineLinearCoefficients(
                c1 = leftCoeff,
                c2 = rightCoeff,
                isSub = subtractRight,
                base = leftBase,
            ) ?: return null
        return applyMulDivFold(leftBase, folded)
    }

    private fun extractLinearTerm(expr: E): Pair<E, T>? {
        if (algebra.getConstantFrom(expr) != null) return null
        val bin = algebra.tryMatchBinary(expr)
        if (bin != null && bin.kind == AlgebraicOpKind.Mul) {
            val coeff = algebra.getConstantFrom(bin.right)
            if (coeff != null) return bin.left to coeff
        }
        val neg = algebra.tryMatchUnaryNeg(expr)
        if (neg != null) {
            val negOne = algebra.tryNegateConstant(algebra.one)
            if (negOne != null) return neg to negOne
        }
        return expr to algebra.one
    }

    /**
     * Bounded multi-level additive simplification for depth >= 2 trees (up to [MAX_ADDITIVE_TERMS]
     * flattened terms):
     * - Cancels opposite-sign pairs such as `((a + b) + c) - a -> b + c`
     * - Merges scattered constants such as `(a + 1) + (b + 2) -> (a + b) + 3` and `((a + 1) + b) +
     *   2 -> (a + b) + 3`
     */
    private fun trySimplifyMultiTermAdditive(left: E, right: E, subtractRight: Boolean): E? {
        val terms = ArrayList<SignedTerm<E>>(MAX_ADDITIVE_TERMS)
        if (!flattenAdditive(SignedTerm(left, TermSign.Positive), terms)) return null
        if (
            !flattenAdditive(
                SignedTerm(right, if (subtractRight) TermSign.Negative else TermSign.Positive),
                terms,
            )
        ) {
            return null
        }
        if (terms.size < 3) return null

        // 1. Cancel any matching opposite-sign pair across deeper nesting levels.
        for (i in terms.indices) {
            for (j in i + 1 until terms.size) {
                if (sumsToZero(terms[i], terms[j])) {
                    terms.removeAt(j)
                    terms.removeAt(i)
                    return rebuildSignedTerms(terms)
                }
            }
        }

        // 2. Fold two or more additive constants into a single trailing constant.
        var firstConstIdx = -1
        var secondConstIdx = -1
        for (i in terms.indices) {
            if (algebra.getConstantFrom(terms[i].term) != null) {
                if (firstConstIdx < 0) {
                    firstConstIdx = i
                } else {
                    secondConstIdx = i
                    break
                }
            }
        }
        if (secondConstIdx >= 0) {
            val c1 = algebra.getConstantFrom(terms[firstConstIdx].term)!!
            val c2 = algebra.getConstantFrom(terms[secondConstIdx].term)!!
            val folded =
                algebra.tryCombineAdditiveConstants(
                    prev = c1,
                    prevIsSub = terms[firstConstIdx].sign == TermSign.Negative,
                    next = c2,
                    nextIsSub = terms[secondConstIdx].sign == TermSign.Negative,
                )
            if (folded != null) {
                terms.removeAt(secondConstIdx)
                terms.removeAt(firstConstIdx)
                val base = rebuildSignedTerms(terms)
                return when (folded) {
                    AdditiveConstFold.Zero -> base
                    is AdditiveConstFold.Add -> algebra.addConst(base, folded.constant)
                    is AdditiveConstFold.Sub -> algebra.subConst(base, folded.constant)
                }
            }
        }

        return null
    }

    private fun flattenAdditive(term: SignedTerm<E>, out: MutableList<SignedTerm<E>>): Boolean {
        val pending = ArrayList<SignedTerm<E>>(MAX_ADDITIVE_TERMS)
        pending.add(term)
        while (pending.isNotEmpty()) {
            if (out.size + pending.size > MAX_ADDITIVE_TERMS) return false
            val norm = normalizeSign(pending.removeAt(pending.lastIndex))
            val parts = unpackAdditive(norm)
            if (parts == null) {
                out.add(norm)
            } else {
                // Push right first so left is popped first, preserving left-to-right term order.
                pending.add(parts.second)
                pending.add(parts.first)
            }
        }
        return true
    }

    private fun rebuildSignedTerms(terms: List<SignedTerm<E>>): E {
        if (terms.isEmpty()) return algebra.wrapConstant(algebra.zero)
        if (terms.size == 1) return toExpr(terms[0])

        val firstPositiveIdx = terms.indexOfFirst { it.sign == TermSign.Positive }
        val startIdx = if (firstPositiveIdx >= 0) firstPositiveIdx else 0
        var acc = toExpr(terms[startIdx])
        for (i in terms.indices) {
            if (i == startIdx) continue
            val term = terms[i]
            acc =
                if (term.sign == TermSign.Positive) {
                    algebra.add(acc, term.term)
                } else {
                    algebra.sub(acc, term.term)
                }
        }
        return acc
    }

    private fun preferNonMutable(a: E, b: E): E =
        if (a is MutableRemoteValue<*> && b !is MutableRemoteValue<*>) b else a

    /**
     * Distributes [op] with [constant] into the constant branches of [sel], collapsing equal
     * branches.
     */
    private fun foldSelectWithConstant(
        op: Op,
        constant: T,
        sel: SelectMatch<T, Cond>,
        isLeftConstant: Boolean,
        directEval: (T, T) -> T,
    ): E? {
        val newTrue =
            if (isLeftConstant) {
                algebra.tryEvalBinaryOnSelectBranch(op, constant, sel.ifTrue, directEval)
            } else {
                algebra.tryEvalBinaryOnSelectBranch(op, sel.ifTrue, constant, directEval)
            } ?: return null
        val newFalse =
            if (isLeftConstant) {
                algebra.tryEvalBinaryOnSelectBranch(op, constant, sel.ifFalse, directEval)
            } else {
                algebra.tryEvalBinaryOnSelectBranch(op, sel.ifFalse, constant, directEval)
            } ?: return null
        if (algebra.constantsEqualExact(newTrue, newFalse)) {
            return if (algebra.isDeterministicCondition(sel.condition)) {
                algebra.wrapConstant(newTrue)
            } else {
                null
            }
        }
        return algebra.buildSelect(sel.condition, newTrue, newFalse)
    }

    /**
     * Merges [leftSel] and [rightSel] sharing a deterministic condition under [op], collapsing
     * equal branches.
     */
    private fun foldSelectWithSelect(
        op: Op,
        leftSel: SelectMatch<T, Cond>,
        rightSel: SelectMatch<T, Cond>,
        directEval: (T, T) -> T,
    ): E? {
        val newTrue =
            algebra.tryEvalBinaryOnSelectBranch(op, leftSel.ifTrue, rightSel.ifTrue, directEval)
                ?: return null
        val newFalse =
            algebra.tryEvalBinaryOnSelectBranch(op, leftSel.ifFalse, rightSel.ifFalse, directEval)
                ?: return null
        if (algebra.constantsEqualExact(newTrue, newFalse)) {
            return algebra.wrapConstant(newTrue)
        }
        return algebra.buildSelect(leftSel.condition, newTrue, newFalse)
    }

    private companion object {
        /**
         * Maximum number of flattened additive terms scanned by [trySimplifyMultiTermAdditive].
         *
         * Pairwise cancellation inspects `O(n^2)` term pairs per `+` / `-` operation. Capping at 8
         * bounds each step to at most 28 pair checks while comfortably covering typical layout/math
         * sums (and staying well within the 30-token RPN inline limit).
         */
        private const val MAX_ADDITIVE_TERMS = 8
    }
}
