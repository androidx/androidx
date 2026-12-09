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

import androidx.compose.remote.core.operations.utilities.IntegerExpressionEvaluator
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.document.NanEncoding

internal const val OP_ABS = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_ABS
internal const val OP_ADD = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_ADD
internal const val OP_AND = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_AND
internal const val OP_CLAMP = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_CLAMP
internal const val OP_COPY_SIGN =
    NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_COPY_SIGN
internal const val OP_DECR = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_DECR
internal const val OP_DIV = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_DIV
internal const val OP_IFELSE = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_IFELSE
internal const val OP_INCR = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_INCR
internal const val OP_MAD = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_MAD
internal const val OP_MAX = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_MAX
internal const val OP_MIN = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_MIN
internal const val OP_MOD = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_MOD
internal const val OP_MUL = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_MUL
internal const val OP_NEG = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_NEG
internal const val OP_NOT = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_NOT
internal const val OP_OR = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_OR
internal const val OP_SUB = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_SUB
internal const val OP_SHL = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_SHL
internal const val OP_SHR = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_SHR
internal const val OP_SIGN = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_SIGN
internal const val OP_USHR = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_USHR
internal const val OP_XOR = NanEncoding.LONG_ID_OFFSET + IntegerExpressionEvaluator.I_XOR

internal const val MAX_SAFE_LONG_ARRAY = 30

/**
 * Unary [RemoteInt] AST operation node retaining its typed [operand] for optimization and RPN
 * lowering.
 */
internal class UnaryRemoteIntOp(
    val op: RemoteIntOperationKey,
    val operand: RemoteInt,
    val opCode: Long = op.opCode,
) : BaseRemoteInt(RemoteOperationCacheKey.create(op, operand)) {
    override val constantValueOrNull: Int?
        get() = null

    override val arrayProvider: (creationState: RemoteComposeCreationState) -> LongArray =
        { creationState ->
            combineToLongArray(creationState, arrayOf(operand), opCode)
        }
}

/**
 * Lowers a binary [RemoteInt] AST node to compact API-6 RPN [LongArray] bytecode.
 *
 * Performs lowering-time constant folding (for expressions whose operands lower to single literals
 * under [creationState]) and instruction selection without changing AST structure or invalidating
 * CSE of already written subexpressions ([hasBeenWrittenToDoc]):
 * - Both operands lower to literals -> folded via [tryFoldConstantIntRpn]
 * - One operand lowers to a literal identity/absorbing value -> simplified directly
 * - `(-x) + c -> [c, x, OP_SUB]` (3 tokens instead of 4)
 * - `(a * b) + c` / `c + (a * b)` / `(a * b) - constC -> [a, b, c, OP_MAD]` (4 tokens instead of 5)
 * - `x + 1 -> [x, OP_INCR]` and `x - 1 -> [x, OP_DECR]` (2 tokens instead of 3)
 */
internal fun lowerBinaryIntOp(
    creationState: RemoteComposeCreationState,
    op: RemoteIntOperationKey,
    left: RemoteInt,
    right: RemoteInt,
    opCode: Long,
): LongArray {
    val leftLit = left.singleLiteralOrNull(creationState)
    val rightLit = right.singleLiteralOrNull(creationState)
    if (leftLit != null && rightLit != null) {
        return tryFoldConstantIntRpn(longArrayOf(leftLit.toLong(), rightLit.toLong(), opCode))
    }
    trySimplifyBinaryIntWithSingleLiteral(creationState, op, left, right, leftLit, rightLit)?.let {
        return it
    }

    when (op) {
        RemoteIntOperationKey.Add -> {
            // `(-x) + c -> [c, x, OP_SUB]` when `-x` is unshared (canonical form of `c - x`).
            if (
                rightLit != null &&
                    left is UnaryRemoteIntOp &&
                    left.op == RemoteIntOperationKey.Neg &&
                    !left.hasBeenWrittenToDoc(creationState)
            ) {
                return combineToLongArray(
                    creationState,
                    arrayOf(RemoteInt(rightLit), left.operand),
                    OP_SUB,
                )
            }

            // `(a * b) + c` / `c + (a * b)` -> `[a, b, c, OP_MAD]`
            tryLowerIntMad(creationState, product = left, productLit = leftLit, addend = right)
                ?.let {
                    return it
                }
            tryLowerIntMad(creationState, product = right, productLit = rightLit, addend = left)
                ?.let {
                    return it
                }

            // `x + 1 -> [x, OP_INCR]`
            if (rightLit == 1) {
                return combineToLongArray(creationState, arrayOf(left), OP_INCR)
            }
            if (leftLit == 1) {
                return combineToLongArray(creationState, arrayOf(right), OP_INCR)
            }
        }
        RemoteIntOperationKey.Sub -> {
            // `(a * b) - constC -> [a, b, -constC, OP_MAD]` (exact for all 32-bit Ints)
            if (rightLit != null) {
                tryLowerIntMadConstAddend(
                        creationState,
                        product = left,
                        productLit = leftLit,
                        addendConst = -rightLit,
                    )
                    ?.let {
                        return it
                    }
            }

            // `x - 1 -> [x, OP_DECR]`
            if (rightLit == 1) {
                return combineToLongArray(creationState, arrayOf(left), OP_DECR)
            }
        }
        else -> {}
    }

    return when {
        rightLit != null ->
            combineToLongArray(creationState, arrayOf(left), rightLit.toLong(), opCode)
        leftLit != null ->
            combineToLongArray(creationState, arrayOf(RemoteInt(leftLit), right), opCode)
        else -> combineToLongArray(creationState, arrayOf(left, right), opCode)
    }
}

private fun tryLowerIntMad(
    creationState: RemoteComposeCreationState,
    product: RemoteInt,
    productLit: Int?,
    addend: RemoteInt,
): LongArray? {
    if (productLit != null) return null
    if (
        product !is BinaryRemoteIntOp ||
            product.op != RemoteIntOperationKey.Mul ||
            product.hasBeenWrittenToDoc(creationState)
    ) {
        return null
    }
    if (
        product.left.singleLiteralOrNull(creationState) == 1 ||
            product.right.singleLiteralOrNull(creationState) == 1
    ) {
        return null
    }
    return combineToLongArray(creationState, arrayOf(product.left, product.right, addend), OP_MAD)
}

private fun tryLowerIntMadConstAddend(
    creationState: RemoteComposeCreationState,
    product: RemoteInt,
    productLit: Int?,
    addendConst: Int,
): LongArray? {
    if (productLit != null) return null
    if (
        product !is BinaryRemoteIntOp ||
            product.op != RemoteIntOperationKey.Mul ||
            product.hasBeenWrittenToDoc(creationState)
    ) {
        return null
    }
    if (
        product.left.singleLiteralOrNull(creationState) == 1 ||
            product.right.singleLiteralOrNull(creationState) == 1
    ) {
        return null
    }
    return combineToLongArray(
        creationState,
        arrayOf(product.left, product.right),
        addendConst.toLong(),
        OP_MAD,
    )
}

private fun trySimplifyBinaryIntWithSingleLiteral(
    creationState: RemoteComposeCreationState,
    op: RemoteIntOperationKey,
    left: RemoteInt,
    right: RemoteInt,
    leftLit: Int?,
    rightLit: Int?,
): LongArray? {
    if (rightLit != null) {
        return when (op) {
            RemoteIntOperationKey.Add,
            RemoteIntOperationKey.Sub,
            RemoteIntOperationKey.Or,
            RemoteIntOperationKey.Xor ->
                if (rightLit == 0) left.loweredOrReference(creationState) else null
            RemoteIntOperationKey.Shl,
            RemoteIntOperationKey.Shr ->
                if ((rightLit and 31) == 0) left.loweredOrReference(creationState) else null
            RemoteIntOperationKey.Mul ->
                when {
                    rightLit == 1 -> left.loweredOrReference(creationState)
                    rightLit == -1 -> combineToLongArray(creationState, arrayOf(left), OP_NEG)
                    rightLit == 0 && left.cacheKey.isDeterministic() -> longArrayOf(0L)
                    else -> null
                }
            RemoteIntOperationKey.Div ->
                when (rightLit) {
                    1 -> left.loweredOrReference(creationState)
                    -1 -> combineToLongArray(creationState, arrayOf(left), OP_NEG)
                    else -> null
                }
            RemoteIntOperationKey.Mod ->
                if ((rightLit == 1 || rightLit == -1) && left.cacheKey.isDeterministic()) {
                    longArrayOf(0L)
                } else {
                    null
                }
            RemoteIntOperationKey.And ->
                when {
                    rightLit == -1 -> left.loweredOrReference(creationState)
                    rightLit == 0 && left.cacheKey.isDeterministic() -> longArrayOf(0L)
                    else -> null
                }
            else -> null
        }
    }
    if (leftLit != null) {
        return when (op) {
            RemoteIntOperationKey.Add,
            RemoteIntOperationKey.Xor ->
                if (leftLit == 0) right.loweredOrReference(creationState) else null
            RemoteIntOperationKey.Or ->
                when {
                    leftLit == 0 -> right.loweredOrReference(creationState)
                    leftLit == -1 && right.cacheKey.isDeterministic() -> longArrayOf(-1L)
                    else -> null
                }
            RemoteIntOperationKey.Sub ->
                if (leftLit == 0) combineToLongArray(creationState, arrayOf(right), OP_NEG)
                else null
            RemoteIntOperationKey.Mul ->
                when {
                    leftLit == 1 -> right.loweredOrReference(creationState)
                    leftLit == -1 -> combineToLongArray(creationState, arrayOf(right), OP_NEG)
                    leftLit == 0 && right.cacheKey.isDeterministic() -> longArrayOf(0L)
                    else -> null
                }
            RemoteIntOperationKey.And ->
                when {
                    leftLit == -1 -> right.loweredOrReference(creationState)
                    leftLit == 0 && right.cacheKey.isDeterministic() -> longArrayOf(0L)
                    else -> null
                }
            RemoteIntOperationKey.Div,
            RemoteIntOperationKey.Mod,
            RemoteIntOperationKey.Shl ->
                if (leftLit == 0 && right.cacheKey.isDeterministic()) longArrayOf(0L) else null
            RemoteIntOperationKey.Shr ->
                when {
                    leftLit == 0 && right.cacheKey.isDeterministic() -> longArrayOf(0L)
                    leftLit == -1 && right.cacheKey.isDeterministic() -> longArrayOf(-1L)
                    else -> null
                }
            else -> null
        }
    }
    return null
}

/**
 * Binary [RemoteInt] AST operation node retaining typed [left] and [right] operands for
 * optimization and RPN lowering.
 */
internal class BinaryRemoteIntOp(
    val op: RemoteIntOperationKey,
    val left: RemoteInt,
    val right: RemoteInt,
    val opCode: Long = op.opCode,
) : BaseRemoteInt(RemoteOperationCacheKey.create(op, left, right)) {
    override val constantValueOrNull: Int?
        get() = null

    override val arrayProvider: (creationState: RemoteComposeCreationState) -> LongArray =
        { creationState ->
            lowerBinaryIntOp(creationState, op, left, right, opCode)
        }
}

/** Comparison operators for evaluating [RemoteInt] select conditions. */
internal enum class IntComparisonOp {
    LT,
    LE,
    GT,
    GE,
    EQ,
    NE,
}

/** Condition determining branch selection in a [RemoteIntSelect]. */
internal sealed class SelectIntCondition {
    /**
     * Builds the [LongArray] bytecode for selecting between [ifFalse] and [ifTrue].
     *
     * @param creationState creation state used to resolve variable IDs
     * @param ifFalse value selected when the condition evaluates to false
     * @param ifTrue value selected when the condition evaluates to true
     * @return long array encoding the selection expression in RPN
     */
    abstract fun buildLongArray(
        creationState: RemoteComposeCreationState,
        ifFalse: RemoteInt,
        ifTrue: RemoteInt,
    ): LongArray

    /**
     * Checks whether this condition always selects the same branch within a frame.
     *
     * Returns `false` when an operand derives from a non-deterministic expression—for example,
     * `selectIfLt((rand() * 10f).toRemoteInt(), 5.ri, ...)` or `((rand() *
     * 10f).toRemoteInt().isLessThan(5.ri)).select(...)`, where merging two selects would collapse
     * independent random draws into one.
     *
     * @return `true` if all operand cache keys are deterministic
     */
    abstract fun isDeterministic(): Boolean

    /**
     * Constructs a canonical [RemoteInt] selecting between [ifTrue] and [ifFalse] under this
     * condition.
     */
    abstract fun createSelect(ifTrue: RemoteInt, ifFalse: RemoteInt): RemoteInt

    /**
     * Direct comparison between two [RemoteInt] instances.
     *
     * @property a left-hand operand
     * @property b right-hand operand
     * @property op comparison operator
     */
    data class IntComparison(
        val a: RemoteInt,
        val b: RemoteInt,
        val op: IntComparisonOp,
    ) : SelectIntCondition() {
        override fun isDeterministic(): Boolean =
            a.cacheKey.isDeterministic() && b.cacheKey.isDeterministic()

        override fun createSelect(ifTrue: RemoteInt, ifFalse: RemoteInt): RemoteInt {
            if (ifTrue.cacheKey == ifFalse.cacheKey) {
                return if (ifTrue is MutableRemoteValue<*> && ifFalse !is MutableRemoteValue<*>) {
                    ifFalse
                } else {
                    ifTrue
                }
            }
            IntMathPeepholes.trySimplifyComparisonSelect(this, ifTrue, ifFalse)?.let {
                return it
            }
            val key =
                when (op) {
                    IntComparisonOp.LT ->
                        RemoteOperationCacheKey.create(
                            RemoteIntOperationKey.SelectIfLT,
                            a,
                            b,
                            ifTrue,
                            ifFalse,
                        )
                    IntComparisonOp.LE ->
                        RemoteOperationCacheKey.create(
                            RemoteIntOperationKey.SelectIfLE,
                            a,
                            b,
                            ifTrue,
                            ifFalse,
                        )
                    IntComparisonOp.GT ->
                        RemoteOperationCacheKey.create(
                            RemoteIntOperationKey.SelectIfGT,
                            a,
                            b,
                            ifTrue,
                            ifFalse,
                        )
                    IntComparisonOp.GE ->
                        RemoteOperationCacheKey.create(
                            RemoteIntOperationKey.SelectIfGE,
                            a,
                            b,
                            ifTrue,
                            ifFalse,
                        )
                    IntComparisonOp.EQ ->
                        RemoteOperationCacheKey.create(
                            BooleanOperationKey.SelectInt,
                            a.isEqualTo(b),
                            ifTrue,
                            ifFalse,
                        )
                    IntComparisonOp.NE ->
                        RemoteOperationCacheKey.create(
                            BooleanOperationKey.SelectInt,
                            a.isNotEqualTo(b),
                            ifTrue,
                            ifFalse,
                        )
                }
            return RemoteIntSelect(
                condition = this,
                ifTrue = ifTrue,
                ifFalse = ifFalse,
                cacheKey = key,
            )
        }

        override fun buildLongArray(
            creationState: RemoteComposeCreationState,
            ifFalse: RemoteInt,
            ifTrue: RemoteInt,
        ): LongArray =
            when (op) {
                IntComparisonOp.LT,
                IntComparisonOp.LE,
                IntComparisonOp.GT,
                IntComparisonOp.GE ->
                    lowerIntOrderedSelect(creationState, ifFalse, ifTrue, a, b, op)
                IntComparisonOp.EQ -> lowerIntEqualitySelect(creationState, ifTrue, ifFalse, a, b)
                IntComparisonOp.NE -> lowerIntEqualitySelect(creationState, ifFalse, ifTrue, a, b)
            }
    }

    /**
     * Boolean condition wrapping a [RemoteBoolean].
     *
     * @property bool boolean expression driving the branch selection
     */
    data class BooleanCondition(val bool: RemoteBoolean) : SelectIntCondition() {
        override fun isDeterministic(): Boolean = bool.cacheKey.isDeterministic()

        override fun createSelect(ifTrue: RemoteInt, ifFalse: RemoteInt): RemoteInt {
            if (ifTrue.cacheKey == ifFalse.cacheKey) {
                return if (ifTrue is MutableRemoteValue<*> && ifFalse !is MutableRemoteValue<*>) {
                    ifFalse
                } else {
                    ifTrue
                }
            }
            IntMathPeepholes.tryCollapseNestedSelect(this, ifTrue, ifFalse)?.let {
                return it
            }
            return RemoteIntSelect(
                condition = this,
                ifTrue = ifTrue,
                ifFalse = ifFalse,
                cacheKey =
                    RemoteOperationCacheKey.create(
                        BooleanOperationKey.SelectInt,
                        bool,
                        ifTrue,
                        ifFalse,
                    ),
            )
        }

        override fun buildLongArray(
            creationState: RemoteComposeCreationState,
            ifFalse: RemoteInt,
            ifTrue: RemoteInt,
        ): LongArray {
            val condLit = bool.intValue.singleLiteralOrNull(creationState)
            if (condLit != null) {
                return (if (condLit != 0) ifTrue else ifFalse).loweredOrReference(creationState)
            }
            return combineToLongArray(
                creationState,
                arrayOf(ifFalse, ifTrue, bool.intValue),
                OP_IFELSE,
            )
        }
    }
}

internal typealias SealedIntCondition = SelectIntCondition

/**
 * Returns a 1-token variable reference when [this] has already been written to [creationState]
 * (preserving CSE and avoiding re-inlining multi-token expressions), unless it lowers to a single
 * literal; otherwise lowers [this] inline.
 */
private fun RemoteInt.loweredOrReference(creationState: RemoteComposeCreationState): LongArray {
    if (hasBeenWrittenToDoc(creationState)) {
        val cachedLit = arrayForCreationState(creationState).singleLiteralOrNull()
        return if (cachedLit != null) {
            longArrayOf(cachedLit.toLong())
        } else {
            longArrayOf(creationState.getLongId(this))
        }
    }
    return arrayForCreationState(creationState)
}

private fun flipOrderedOp(op: IntComparisonOp): IntComparisonOp =
    when (op) {
        IntComparisonOp.LT -> IntComparisonOp.GT
        IntComparisonOp.LE -> IntComparisonOp.GE
        IntComparisonOp.GT -> IntComparisonOp.LT
        IntComparisonOp.GE -> IntComparisonOp.LE
        IntComparisonOp.EQ,
        IntComparisonOp.NE -> error("Expected ordered comparison op, got $op")
    }

private fun invertOrderedOp(op: IntComparisonOp): IntComparisonOp =
    when (op) {
        IntComparisonOp.LT -> IntComparisonOp.GE
        IntComparisonOp.LE -> IntComparisonOp.GT
        IntComparisonOp.GT -> IntComparisonOp.LE
        IntComparisonOp.GE -> IntComparisonOp.LT
        IntComparisonOp.EQ,
        IntComparisonOp.NE -> error("Expected ordered comparison op, got $op")
    }

private fun evalOrderedIntComparison(a: Int, b: Int, op: IntComparisonOp): Boolean =
    when (op) {
        IntComparisonOp.LT -> a < b
        IntComparisonOp.LE -> a <= b
        IntComparisonOp.GT -> a > b
        IntComparisonOp.GE -> a >= b
        IntComparisonOp.EQ,
        IntComparisonOp.NE -> error("Expected ordered comparison op, got $op")
    }

private fun lowerZeroOrderedComparison(
    creationState: RemoteComposeCreationState,
    x: RemoteInt,
    op: IntComparisonOp,
): LongArray =
    when (op) {
        IntComparisonOp.GT ->
            combineToLongArray(creationState, arrayOf(RemoteInt(0), RemoteInt(1), x), OP_IFELSE)
        IntComparisonOp.LE ->
            combineToLongArray(creationState, arrayOf(RemoteInt(1), RemoteInt(0), x), OP_IFELSE)
        IntComparisonOp.LT -> combineToLongArray(creationState, arrayOf(x), 31L, OP_USHR)
        IntComparisonOp.GE ->
            combineToLongArray(creationState, arrayOf(x), 31L, OP_USHR, 1L, OP_XOR)
        IntComparisonOp.EQ,
        IntComparisonOp.NE -> error("Expected ordered comparison op, got $op")
    }

private fun lowerZeroOrderedSelect(
    creationState: RemoteComposeCreationState,
    ifFalse: RemoteInt,
    ifTrue: RemoteInt,
    x: RemoteInt,
    op: IntComparisonOp,
): LongArray =
    when (op) {
        IntComparisonOp.GT ->
            combineToLongArray(creationState, arrayOf(ifFalse, ifTrue, x), OP_IFELSE)
        IntComparisonOp.LE ->
            combineToLongArray(creationState, arrayOf(ifTrue, ifFalse, x), OP_IFELSE)
        IntComparisonOp.LT ->
            combineToLongArray(creationState, arrayOf(ifFalse, ifTrue, x), 31L, OP_USHR, OP_IFELSE)
        IntComparisonOp.GE ->
            combineToLongArray(creationState, arrayOf(ifTrue, ifFalse, x), 31L, OP_USHR, OP_IFELSE)
        IntComparisonOp.EQ,
        IntComparisonOp.NE -> error("Expected ordered comparison op, got $op")
    }

/**
 * Lowers a signed 32-bit ordered comparison (`<`, `<=`, `>`, `>=`) to RPN returning `1` or `0`.
 *
 * Short-circuits when both operands lower to constants, uses compact overflow-free fast paths when
 * comparing against `0`, and uses native signed `OP_MIN`/`OP_MAX` with `abs(sign(min/max xor
 * operand))` in the general case.
 */
internal fun lowerIntOrderedComparison(
    creationState: RemoteComposeCreationState,
    a: RemoteInt,
    b: RemoteInt,
    op: IntComparisonOp,
): LongArray {
    val aLit = a.singleLiteralOrNull(creationState)
    val bLit = b.singleLiteralOrNull(creationState)
    if (aLit != null && bLit != null) {
        return longArrayOf(if (evalOrderedIntComparison(aLit, bLit, op)) 1L else 0L)
    }
    if (bLit == 0) {
        return lowerZeroOrderedComparison(creationState, a, op)
    }
    if (aLit == 0) {
        return lowerZeroOrderedComparison(creationState, b, flipOrderedOp(op))
    }

    val isLessSide =
        when (op) {
            IntComparisonOp.LT,
            IntComparisonOp.GE -> true
            IntComparisonOp.GT,
            IntComparisonOp.LE -> false
            IntComparisonOp.EQ,
            IntComparisonOp.NE -> error("Expected ordered comparison op, got $op")
        }
    val isStrict = op == IntComparisonOp.LT || op == IntComparisonOp.GT

    var aArray =
        if (aLit != null) longArrayOf(aLit.toLong()) else a.loweredOrReference(creationState)
    var bArray =
        if (bLit != null) longArrayOf(bLit.toLong()) else b.loweredOrReference(creationState)
    val duplicateB =
        when {
            bLit != null -> true
            aLit != null -> false
            aArray.size == 1 && bArray.size > 1 -> false
            else -> true
        }
    if (duplicateB && bArray.size > 1) {
        bArray = longArrayOf(creationState.getLongId(b))
        if (aArray.size > 1 && a.hasBeenWrittenToDoc(creationState)) {
            aArray = longArrayOf(creationState.getLongId(a))
        }
    }

    val trailingCount = if (isStrict) 5 else 7
    if (aArray.size + bArray.size + trailingCount > MAX_SAFE_LONG_ARRAY) {
        if (aArray.size > 1) {
            aArray = longArrayOf(creationState.getLongId(a))
        }
        if (bArray.size > 1) {
            bArray = longArrayOf(creationState.getLongId(b))
        }
    }

    val dupToken = if (duplicateB) bArray[0] else aArray[0]
    val minOrMax =
        if (duplicateB) {
            if (isLessSide) OP_MIN else OP_MAX
        } else {
            if (isLessSide) OP_MAX else OP_MIN
        }

    val result = LongArray(aArray.size + bArray.size + trailingCount)
    var idx = 0
    System.arraycopy(aArray, 0, result, idx, aArray.size)
    idx += aArray.size
    System.arraycopy(bArray, 0, result, idx, bArray.size)
    idx += bArray.size
    result[idx++] = minOrMax
    result[idx++] = dupToken
    result[idx++] = OP_XOR
    result[idx++] = OP_SIGN
    result[idx++] = OP_ABS
    if (!isStrict) {
        result[idx++] = 1L
        result[idx] = OP_XOR
    }
    return tryFoldConstantIntRpn(result)
}

/**
 * Lowers a conditional select between [ifTrue] and [ifFalse] driven by a signed 32-bit ordered
 * comparison (`<`, `<=`, `>`, `>=`), short-circuiting when both comparison operands lower to
 * constants.
 */
internal fun lowerIntOrderedSelect(
    creationState: RemoteComposeCreationState,
    ifFalse: RemoteInt,
    ifTrue: RemoteInt,
    a: RemoteInt,
    b: RemoteInt,
    op: IntComparisonOp,
): LongArray {
    val aLit = a.singleLiteralOrNull(creationState)
    val bLit = b.singleLiteralOrNull(creationState)
    if (aLit != null && bLit != null) {
        return (if (evalOrderedIntComparison(aLit, bLit, op)) ifTrue else ifFalse)
            .loweredOrReference(creationState)
    }
    val ifFalseLit = ifFalse.singleLiteralOrNull(creationState)
    val ifTrueLit = ifTrue.singleLiteralOrNull(creationState)
    if (ifFalseLit == 0 && ifTrueLit == 1) {
        return lowerIntOrderedComparison(creationState, a, b, op)
    }
    if (ifFalseLit == 1 && ifTrueLit == 0) {
        return lowerIntOrderedComparison(creationState, a, b, invertOrderedOp(op))
    }
    if (bLit == 0) {
        return lowerZeroOrderedSelect(creationState, ifFalse, ifTrue, a, op)
    }
    if (aLit == 0) {
        return lowerZeroOrderedSelect(creationState, ifFalse, ifTrue, b, flipOrderedOp(op))
    }

    val isLessSide =
        when (op) {
            IntComparisonOp.LT,
            IntComparisonOp.GE -> true
            IntComparisonOp.GT,
            IntComparisonOp.LE -> false
            IntComparisonOp.EQ,
            IntComparisonOp.NE -> error("Expected ordered comparison op, got $op")
        }
    val isStrict = op == IntComparisonOp.LT || op == IntComparisonOp.GT
    val firstBranch = if (isStrict) ifFalse else ifTrue
    val secondBranch = if (isStrict) ifTrue else ifFalse

    var firstArray = firstBranch.loweredOrReference(creationState)
    var secondArray = secondBranch.loweredOrReference(creationState)
    var aArray =
        if (aLit != null) longArrayOf(aLit.toLong()) else a.loweredOrReference(creationState)
    var bArray =
        if (bLit != null) longArrayOf(bLit.toLong()) else b.loweredOrReference(creationState)

    val duplicateB =
        when {
            bLit != null -> true
            aLit != null -> false
            aArray.size == 1 && bArray.size > 1 -> false
            else -> true
        }
    if (duplicateB && bArray.size > 1) {
        bArray = longArrayOf(creationState.getLongId(b))
        if (aArray.size > 1 && a.hasBeenWrittenToDoc(creationState)) {
            aArray = longArrayOf(creationState.getLongId(a))
        }
        if (firstArray.size > 1 && firstBranch.hasBeenWrittenToDoc(creationState)) {
            firstArray = longArrayOf(creationState.getLongId(firstBranch))
        }
        if (secondArray.size > 1 && secondBranch.hasBeenWrittenToDoc(creationState)) {
            secondArray = longArrayOf(creationState.getLongId(secondBranch))
        }
    }

    val totalSizeInline = firstArray.size + secondArray.size + aArray.size + bArray.size + 6
    if (totalSizeInline > MAX_SAFE_LONG_ARRAY) {
        if (firstArray.size > 1) {
            firstArray = longArrayOf(creationState.getLongId(firstBranch))
        }
        if (secondArray.size > 1) {
            secondArray = longArrayOf(creationState.getLongId(secondBranch))
        }
        if (aArray.size > 1) {
            aArray = longArrayOf(creationState.getLongId(a))
        }
        if (bArray.size > 1) {
            bArray = longArrayOf(creationState.getLongId(b))
        }
    }

    val dupToken = if (duplicateB) bArray[0] else aArray[0]
    val minOrMax =
        if (duplicateB) {
            if (isLessSide) OP_MIN else OP_MAX
        } else {
            if (isLessSide) OP_MAX else OP_MIN
        }

    val result = LongArray(firstArray.size + secondArray.size + aArray.size + bArray.size + 6)
    var idx = 0
    System.arraycopy(firstArray, 0, result, idx, firstArray.size)
    idx += firstArray.size
    System.arraycopy(secondArray, 0, result, idx, secondArray.size)
    idx += secondArray.size
    System.arraycopy(aArray, 0, result, idx, aArray.size)
    idx += aArray.size
    System.arraycopy(bArray, 0, result, idx, bArray.size)
    idx += bArray.size
    result[idx++] = minOrMax
    result[idx++] = dupToken
    result[idx++] = OP_XOR
    result[idx++] = OP_SIGN
    result[idx++] = OP_ABS
    result[idx] = OP_IFELSE
    return tryFoldConstantIntRpn(result)
}

/**
 * Lowers a non-constant integer equality (`==` when [invert] is `true`, `!=` when `false`)
 * comparison to RPN using `abs(sign(a xor b))`, eliding `xor` when either operand lowers to `0`.
 */
private fun lowerIntEquality(
    creationState: RemoteComposeCreationState,
    a: RemoteInt,
    b: RemoteInt,
    aLit: Int?,
    bLit: Int?,
    invert: Boolean,
): LongArray =
    when {
        bLit == 0 ->
            if (invert) {
                combineToLongArray(creationState, arrayOf(a), OP_SIGN, OP_ABS, 1L, OP_XOR)
            } else {
                combineToLongArray(creationState, arrayOf(a), OP_SIGN, OP_ABS)
            }
        aLit == 0 ->
            if (invert) {
                combineToLongArray(creationState, arrayOf(b), OP_SIGN, OP_ABS, 1L, OP_XOR)
            } else {
                combineToLongArray(creationState, arrayOf(b), OP_SIGN, OP_ABS)
            }
        else ->
            if (invert) {
                combineToLongArray(
                    creationState,
                    arrayOf(a, b),
                    OP_XOR,
                    OP_SIGN,
                    OP_ABS,
                    1L,
                    OP_XOR,
                )
            } else {
                combineToLongArray(creationState, arrayOf(a, b), OP_XOR, OP_SIGN, OP_ABS)
            }
    }

/**
 * Lowers a conditional select between [whenEqual] and [whenNotEqual] based on `a == b` using
 * `abs(sign(a xor b))`, short-circuiting when both comparison operands lower to constants and
 * eliding `xor` when either operand lowers to `0`.
 */
internal fun lowerIntEqualitySelect(
    creationState: RemoteComposeCreationState,
    whenEqual: RemoteInt,
    whenNotEqual: RemoteInt,
    a: RemoteInt,
    b: RemoteInt,
): LongArray {
    val aLit = a.singleLiteralOrNull(creationState)
    val bLit = b.singleLiteralOrNull(creationState)
    if (aLit != null && bLit != null) {
        return (if (aLit != bLit) whenNotEqual else whenEqual).loweredOrReference(creationState)
    }
    val whenEqualLit = whenEqual.singleLiteralOrNull(creationState)
    val whenNotEqualLit = whenNotEqual.singleLiteralOrNull(creationState)
    if (whenEqualLit == 1 && whenNotEqualLit == 0) {
        return lowerIntEquality(creationState, a, b, aLit, bLit, invert = true)
    }
    if (whenEqualLit == 0 && whenNotEqualLit == 1) {
        return lowerIntEquality(creationState, a, b, aLit, bLit, invert = false)
    }
    return when {
        bLit == 0 ->
            combineToLongArray(
                creationState,
                arrayOf(whenEqual, whenNotEqual, a),
                OP_SIGN,
                OP_ABS,
                OP_IFELSE,
            )
        aLit == 0 ->
            combineToLongArray(
                creationState,
                arrayOf(whenEqual, whenNotEqual, b),
                OP_SIGN,
                OP_ABS,
                OP_IFELSE,
            )
        else ->
            combineToLongArray(
                creationState,
                arrayOf(whenEqual, whenNotEqual, a, b),
                OP_XOR,
                OP_SIGN,
                OP_ABS,
                OP_IFELSE,
            )
    }
}

/**
 * Select expression choosing between [ifTrue] and [ifFalse] based on [condition].
 *
 * @property condition selection condition, either direct integer comparison or a boolean
 * @property ifTrue value returned when [condition] evaluates to true
 * @property ifFalse value returned when [condition] evaluates to false
 */
internal class RemoteIntSelect(
    val condition: SelectIntCondition,
    val ifTrue: RemoteInt,
    val ifFalse: RemoteInt,
    cacheKey: RemoteStateCacheKey,
) : BaseRemoteInt(cacheKey) {
    override val constantValueOrNull: Int?
        get() = null

    override val arrayProvider: (creationState: RemoteComposeCreationState) -> LongArray =
        { creationState ->
            condition.buildLongArray(creationState, ifFalse, ifTrue)
        }

    val hasConstantBranches: Boolean
        get() = ifTrue.constantValueOrNull != null && ifFalse.constantValueOrNull != null
}

internal fun RemoteInt.writeIntToDocument(creationState: RemoteComposeCreationState): Int {
    val array = arrayForCreationState(creationState)

    // In case we have a single element array, check if the element is an id or not;
    // if it is an existing id, just return this one, no need to create a new one.
    if (
        array.size == 1 && NanEncoding.isLongId(array[0]) && array[0] > NanEncoding.LONG_ID_OFFSET
    ) {
        return NanEncoding.decodeLongId(array[0])
    }
    return creationState.getOrPutIntExpressionId(array) {
        creationState.document.addIntegerExpression(*array)
    }
}

/**
 * Constructs a [LongArray] that either inlines or references the contents of [remoteInts] followed
 * by [extras]. Inlining is preferred as long as the resulting array length is at most
 * [MAX_SAFE_LONG_ARRAY].
 */
internal fun combineToLongArray(
    creationState: RemoteComposeCreationState,
    remoteInts: Array<RemoteInt>,
    vararg extras: Long,
): LongArray {
    var totalSizeInline = extras.size
    val totalSizeReference = extras.size + remoteInts.size
    val arrays =
        Array<LongArray>(remoteInts.size) { i ->
            val remoteInt = remoteInts[i]
            // If remoteInt has already been written to the document then use a reference
            // rather than inlining the expression, unless it lowers to a single literal.
            if (remoteInt.hasBeenWrittenToDoc(creationState)) {
                val cachedLit = remoteInt.arrayForCreationState(creationState).singleLiteralOrNull()
                totalSizeInline += 1
                if (cachedLit != null) {
                    longArrayOf(cachedLit.toLong())
                } else {
                    longArrayOf(creationState.getLongId(remoteInt))
                }
            } else {
                val array = remoteInt.arrayForCreationState(creationState)
                totalSizeInline += array.size
                array
            }
        }

    val combinedArray: LongArray
    var idx = 0

    if (totalSizeInline > MAX_SAFE_LONG_ARRAY) {
        // Add references for non-literal RemoteInt values (keep single literals inline).
        combinedArray = LongArray(totalSizeReference)
        for (i in 0 until remoteInts.size) {
            val lit = arrays[i].singleLiteralOrNull()
            combinedArray[i] = lit?.toLong() ?: creationState.getLongId(remoteInts[i])
        }
        idx = remoteInts.size
    } else {
        // Inline the RemoteInt arrays.
        combinedArray = LongArray(totalSizeInline)
        for (array in arrays) {
            System.arraycopy(array, 0, combinedArray, idx, array.size)
            idx += array.size
        }
    }

    for (extra in extras) {
        combinedArray[idx++] = extra
    }

    return tryFoldConstantIntRpn(combinedArray)
}

/** Returns the literal [Int] if this array is a single literal value, or `null` otherwise. */
internal fun LongArray.singleLiteralOrNull(): Int? =
    if (size == 1 && RemoteInt.isLiteral(this[0])) this[0].toInt() else null

/**
 * Returns the literal [Int] that this [RemoteInt] resolves to under [creationState], or `null` if
 * it requires runtime evaluation.
 *
 * Uses a pure side-effect-free evaluator ([tryEvalPureIntLiteral]) rather than invoking
 * `arrayForCreationState`, so speculative probing can never spill or register dead variables or
 * expressions in [creationState].
 */
internal fun RemoteInt.singleLiteralOrNull(creationState: RemoteComposeCreationState): Int? {
    constantValueOrNull?.let {
        return it
    }
    if (this is MutableRemoteValue<*>) return null
    creationState.longArrayCache[cacheKey]?.let {
        return it.singleLiteralOrNull()
    }
    return tryEvalPureIntLiteral(cacheKey, creationState)
}

private val constantIntRpnEvaluator: ThreadLocal<IntegerExpressionEvaluator> =
    ThreadLocal.withInitial {
        IntegerExpressionEvaluator()
    }

/**
 * Evaluates [array] to a single-element constant literal array when it contains only literal
 * integers and pure, deterministic integer operators (`I_ADD..I_MAD`).
 */
internal fun tryFoldConstantIntRpn(array: LongArray): LongArray {
    if (array.size <= 1 || array.size > 31) return array
    var mask = 0
    val exp = IntArray(array.size)
    for (i in array.indices) {
        val v = array[i]
        if (RemoteInt.isLiteral(v)) {
            exp[i] = v.toInt()
        } else if (isFoldableIntOperator(v)) {
            mask = mask or (1 shl i)
            exp[i] = NanEncoding.decodeLongId(v)
        } else {
            return array
        }
    }
    return longArrayOf(constantIntRpnEvaluator.get().eval(mask, exp).toLong())
}

private fun isFoldableIntOperator(value: Long): Boolean {
    if (!NanEncoding.isLongId(value)) return false
    val opOffset = NanEncoding.decodeLongId(value) - IntegerExpressionEvaluator.OFFSET
    return opOffset in 1..23
}
