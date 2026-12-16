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
import androidx.compose.remote.core.operations.TextFromFloat.GROUPING_BY3
import androidx.compose.remote.core.operations.TextFromFloat.GROUPING_BY32
import androidx.compose.remote.core.operations.TextFromFloat.GROUPING_BY4
import androidx.compose.remote.core.operations.TextFromFloat.PAD_AFTER_NONE
import androidx.compose.remote.core.operations.TextFromFloat.PAD_AFTER_SPACE
import androidx.compose.remote.core.operations.TextFromFloat.PAD_AFTER_ZERO
import androidx.compose.remote.core.operations.TextFromFloat.PAD_PRE_NONE
import androidx.compose.remote.core.operations.TextFromFloat.PAD_PRE_SPACE
import androidx.compose.remote.core.operations.TextFromFloat.PAD_PRE_ZERO
import androidx.compose.remote.core.operations.TextFromFloat.SEPARATOR_COMMA_PERIOD
import androidx.compose.remote.core.operations.TextFromFloat.SEPARATOR_PERIOD_COMMA
import androidx.compose.remote.core.operations.TextFromFloat.SEPARATOR_SPACE_COMMA
import androidx.compose.remote.core.operations.TextFromFloat.SEPARATOR_UNDER_PERIOD
import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression
import androidx.compose.remote.core.operations.utilities.StringUtils
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.creation.compose.text.RemoteFontScaleConverter
import androidx.compose.remote.document.NanEncoding

internal const val MAX_SAFE_FLOAT_ARRAY = 30

/**
 * Unary [RemoteFloat] AST operation node retaining its typed [operand] for optimization and RPN
 * lowering.
 */
internal class UnaryRemoteFloatOp(
    val op: RemoteFloatOperationKey,
    val operand: RemoteFloat,
    val opCode: Float = op.opCode,
) : BaseRemoteFloat(RemoteOperationCacheKey.create(op, operand)) {
    override val constantValueOrNull: Float?
        get() = null

    override val arrayProvider: (creationState: RemoteComposeCreationState) -> FloatArray =
        if (op == RemoteFloatOperationKey.UnaryMinus) {
            { creationState -> lowerFloatNegation(creationState, operand) }
        } else {
            { creationState -> combineToFloatArray(creationState, arrayOf(operand), opCode) }
        }
}

/**
 * Lowers unary negation of [operand] to RPN [FloatArray] bytecode.
 *
 * Since float RPN lacks a dedicated unary-negate opcode, negation normally emits `[operand, -1f,
 * MUL]`:
 * * If [operand] is an unshared [BinaryRemoteFloatOp] multiplying or dividing by a constant `c` (`x
 *     * c` or `x / c` where [hasBeenWrittenToDoc] is `false`), folds the sign directly into `-c`
 *       (or returns `x`'s array directly when `-c == 1f`).
 * * Otherwise, emits `[operand, -1f, AnimatedFloatExpression.MUL]` via [combineToFloatArray].
 *
 * @param creationState state resolving variable IDs and cached RPN arrays
 * @param operand expression to negate
 * @return RPN [FloatArray] evaluating to `-[operand]`
 */
internal fun lowerFloatNegation(
    creationState: RemoteComposeCreationState,
    operand: RemoteFloat,
): FloatArray {
    operand.constantValueOrNull?.let {
        return floatArrayOf(-it)
    }
    if (
        operand is UnaryRemoteFloatOp &&
            operand.op == RemoteFloatOperationKey.UnaryMinus &&
            !operand.hasBeenWrittenToDoc(creationState)
    ) {
        return operand.operand.loweredOrReference(creationState)
    }
    if (
        operand is BinaryRemoteFloatOp &&
            (operand.op == RemoteFloatOperationKey.Times ||
                operand.op == RemoteFloatOperationKey.Div) &&
            !operand.hasBeenWrittenToDoc(creationState)
    ) {
        val c = operand.right.singleLiteralOrNull(creationState)
        if (c != null) {
            val leftLit = operand.left.singleLiteralOrNull(creationState)
            if (leftLit != null) {
                val folded =
                    tryFoldConstantRpn(floatArrayOf(leftLit, c, operand.opCode))
                        .singleLiteralOrNull()
                return if (folded != null) {
                    floatArrayOf(-folded)
                } else {
                    combineToFloatArray(
                        creationState,
                        arrayOf(operand),
                        -1f,
                        AnimatedFloatExpression.MUL,
                    )
                }
            }
            if (c != 0f || operand.op == RemoteFloatOperationKey.Times) {
                val negC = -c
                return when {
                    negC == 1f -> operand.left.loweredOrReference(creationState)
                    negC == 0f &&
                        operand.op == RemoteFloatOperationKey.Times &&
                        FloatAlgebra.isSafeToCancel(operand.left) -> floatArrayOf(0f)
                    else ->
                        combineToFloatArray(
                            creationState,
                            arrayOf(operand.left),
                            negC,
                            operand.opCode,
                        )
                }
            }
        }
        if (operand.op == RemoteFloatOperationKey.Times) {
            val leftC = operand.left.singleLiteralOrNull(creationState)
            if (leftC != null) {
                val negC = -leftC
                return when {
                    negC == 1f -> operand.right.loweredOrReference(creationState)
                    negC == 0f && FloatAlgebra.isSafeToCancel(operand.right) -> floatArrayOf(0f)
                    else ->
                        combineToFloatArray(
                            creationState,
                            arrayOf(RemoteFloat(negC), operand.right),
                            operand.opCode,
                        )
                }
            }
        }
    }
    operand.singleLiteralOrNull(creationState)?.let {
        return floatArrayOf(-it)
    }
    return combineToFloatArray(
        creationState,
        arrayOf(operand),
        -1f,
        AnimatedFloatExpression.MUL,
    )
}

/**
 * Lowers a binary [RemoteFloat] AST node to compact API-6 RPN [FloatArray] bytecode.
 *
 * Performs lowering-time constant folding (for creation-state-dependent constants such as
 * [RemoteDp.toPx] or [RemoteComposeCreationState.remoteDensity]) and instruction selection without
 * changing AST structure or invalidating CSE of already written subexpressions
 * ([hasBeenWrittenToDoc]):
 * - Both operands lower to literals -> folded via [tryFoldConstantRpn]
 * - One operand lowers to a literal identity/absorbing value -> simplified directly
 * - `(-x) + c -> [c, x, SUB]` (3 tokens instead of 5)
 * - `(a * a) + (b * b) -> [a, b, SQUARE_SUM]` (3 tokens instead of 7)
 * - `(a * b) + c` / `c + (a * b)` / `(a * b) - constC -> [a, b, c, MAD]` (4 tokens instead of 5)
 * - `(a / 2^k) +/- constC -> [a, 2^-k, +/-c, MAD]` (exact power-of-2 reciprocal fused into MAD)
 * - `x * x -> [x, SQUARE]` (2 tokens instead of 3+, evaluating `x` once)
 */
internal fun lowerBinaryFloatOp(
    creationState: RemoteComposeCreationState,
    op: RemoteFloatOperationKey,
    left: RemoteFloat,
    right: RemoteFloat,
    opCode: Float,
): FloatArray {
    val leftLit = left.singleLiteralOrNull(creationState)
    val rightLit = right.singleLiteralOrNull(creationState)
    if (leftLit != null && rightLit != null) {
        return tryFoldConstantRpn(floatArrayOf(leftLit, rightLit, opCode))
    }
    trySimplifyBinaryFloatWithSingleLiteral(creationState, op, left, right, leftLit, rightLit)
        ?.let {
            return it
        }

    when (op) {
        RemoteFloatOperationKey.Plus -> {
            // `(-x) + c -> [c, x, SUB]` when `-x` is unshared (canonical form of `c - x`).
            if (
                rightLit != null &&
                    left is UnaryRemoteFloatOp &&
                    left.op == RemoteFloatOperationKey.UnaryMinus &&
                    !left.hasBeenWrittenToDoc(creationState)
            ) {
                return combineToFloatArray(
                    creationState,
                    arrayOf(RemoteFloat(rightLit), left.operand),
                    AnimatedFloatExpression.SUB,
                )
            }

            // `(a * a) + (b * b) -> [a, b, SQUARE_SUM]` for unshared deterministic squares.
            val leftSq = matchUnsharedSquareBase(left, creationState)
            val rightSq = matchUnsharedSquareBase(right, creationState)
            if (leftSq != null && rightSq != null) {
                return combineToFloatArray(
                    creationState,
                    arrayOf(leftSq, rightSq),
                    AnimatedFloatExpression.SQUARE_SUM,
                )
            }

            // `(a * b) + c` or `(a / 2^k) + c` -> `[a, b, c, MAD]`
            tryLowerFloatMad(
                    creationState,
                    product = left,
                    productLit = leftLit,
                    addend = right,
                )
                ?.let {
                    return it
                }
            tryLowerFloatMad(
                    creationState,
                    product = right,
                    productLit = rightLit,
                    addend = left,
                )
                ?.let {
                    return it
                }
        }
        RemoteFloatOperationKey.Minus -> {
            if (rightLit != null && rightLit.isFinite()) {
                tryLowerFloatMadConstAddend(
                        creationState,
                        product = left,
                        productLit = leftLit,
                        addendConst = -rightLit,
                    )
                    ?.let {
                        return it
                    }
            }
        }
        RemoteFloatOperationKey.Times -> {
            if (left.cacheKey == right.cacheKey && left.cacheKey.isDeterministic()) {
                return combineToFloatArray(
                    creationState,
                    arrayOf(left),
                    AnimatedFloatExpression.SQUARE,
                )
            }
        }
        else -> {}
    }

    return when {
        rightLit != null -> combineToFloatArray(creationState, arrayOf(left), rightLit, opCode)
        leftLit != null ->
            combineToFloatArray(creationState, arrayOf(RemoteFloat(leftLit), right), opCode)
        else -> combineToFloatArray(creationState, arrayOf(left, right), opCode)
    }
}

private fun trySimplifyBinaryFloatWithSingleLiteral(
    creationState: RemoteComposeCreationState,
    op: RemoteFloatOperationKey,
    left: RemoteFloat,
    right: RemoteFloat,
    leftLit: Float?,
    rightLit: Float?,
): FloatArray? {
    if (rightLit != null) {
        return when (op) {
            RemoteFloatOperationKey.Plus,
            RemoteFloatOperationKey.Minus ->
                if (rightLit == 0f) left.loweredOrReference(creationState) else null
            RemoteFloatOperationKey.Times ->
                when {
                    rightLit == 1f -> left.loweredOrReference(creationState)
                    rightLit == -1f -> lowerFloatNegation(creationState, left)
                    rightLit == 0f && FloatAlgebra.isSafeToCancel(left) -> floatArrayOf(0f)
                    else -> null
                }
            RemoteFloatOperationKey.Div ->
                when (rightLit) {
                    1f -> left.loweredOrReference(creationState)
                    -1f -> lowerFloatNegation(creationState, left)
                    else -> null
                }
            RemoteFloatOperationKey.Pow ->
                when {
                    rightLit == 1f -> left.loweredOrReference(creationState)
                    rightLit == 0f && FloatAlgebra.isSafeToCancel(left) -> floatArrayOf(1f)
                    rightLit == 2f ->
                        combineToFloatArray(
                            creationState,
                            arrayOf(left),
                            AnimatedFloatExpression.SQUARE,
                        )
                    else -> null
                }
            RemoteFloatOperationKey.Min ->
                if (rightLit == Float.POSITIVE_INFINITY) {
                    left.loweredOrReference(creationState)
                } else {
                    null
                }
            RemoteFloatOperationKey.Max ->
                if (rightLit == Float.NEGATIVE_INFINITY) {
                    left.loweredOrReference(creationState)
                } else {
                    null
                }
            else -> null
        }
    }
    if (leftLit != null) {
        return when (op) {
            RemoteFloatOperationKey.Plus ->
                if (leftLit == 0f) right.loweredOrReference(creationState) else null
            RemoteFloatOperationKey.Minus ->
                if (leftLit == 0f) lowerFloatNegation(creationState, right) else null
            RemoteFloatOperationKey.Times ->
                when {
                    leftLit == 1f -> right.loweredOrReference(creationState)
                    leftLit == -1f -> lowerFloatNegation(creationState, right)
                    leftLit == 0f && FloatAlgebra.isSafeToCancel(right) -> floatArrayOf(0f)
                    else -> null
                }
            RemoteFloatOperationKey.Min ->
                if (leftLit == Float.POSITIVE_INFINITY) {
                    right.loweredOrReference(creationState)
                } else {
                    null
                }
            RemoteFloatOperationKey.Max ->
                if (leftLit == Float.NEGATIVE_INFINITY) {
                    right.loweredOrReference(creationState)
                } else {
                    null
                }
            else -> null
        }
    }
    return null
}

private fun matchUnsharedSquareBase(
    expr: RemoteFloat,
    creationState: RemoteComposeCreationState,
): RemoteFloat? {
    if (expr !is BinaryRemoteFloatOp || expr.hasBeenWrittenToDoc(creationState)) return null
    return when (expr.op) {
        RemoteFloatOperationKey.Times ->
            if (expr.left.cacheKey == expr.right.cacheKey && expr.left.cacheKey.isDeterministic()) {
                expr.left
            } else {
                null
            }
        RemoteFloatOperationKey.Pow ->
            if (expr.right.singleLiteralOrNull(creationState) == 2f) expr.left else null
        else -> null
    }
}

private fun tryLowerFloatMad(
    creationState: RemoteComposeCreationState,
    product: RemoteFloat,
    productLit: Float?,
    addend: RemoteFloat,
): FloatArray? {
    if (productLit != null) return null
    if (product !is BinaryRemoteFloatOp || product.hasBeenWrittenToDoc(creationState)) return null
    if (product.op == RemoteFloatOperationKey.Times) {
        if (
            product.left.singleLiteralOrNull(creationState) == 1f ||
                product.right.singleLiteralOrNull(creationState) == 1f ||
                (product.left.cacheKey == product.right.cacheKey &&
                    product.left.cacheKey.isDeterministic())
        ) {
            return null
        }
        return combineToFloatArray(
            creationState,
            arrayOf(product.left, product.right, addend),
            AnimatedFloatExpression.MAD,
        )
    }
    val reciprocal = extractExactPowerOfTwoReciprocal(product, creationState) ?: return null
    return combineToFloatArray(
        creationState,
        arrayOf(product.left, RemoteFloat(reciprocal), addend),
        AnimatedFloatExpression.MAD,
    )
}

private fun tryLowerFloatMadConstAddend(
    creationState: RemoteComposeCreationState,
    product: RemoteFloat,
    productLit: Float?,
    addendConst: Float,
): FloatArray? {
    if (productLit != null) return null
    if (product !is BinaryRemoteFloatOp || product.hasBeenWrittenToDoc(creationState)) return null
    if (product.op == RemoteFloatOperationKey.Times) {
        if (
            product.left.singleLiteralOrNull(creationState) == 1f ||
                product.right.singleLiteralOrNull(creationState) == 1f ||
                (product.left.cacheKey == product.right.cacheKey &&
                    product.left.cacheKey.isDeterministic())
        ) {
            return null
        }
        return combineToFloatArray(
            creationState,
            arrayOf(product.left, product.right),
            addendConst,
            AnimatedFloatExpression.MAD,
        )
    }
    val reciprocal = extractExactPowerOfTwoReciprocal(product, creationState) ?: return null
    return combineToFloatArray(
        creationState,
        arrayOf(product.left),
        reciprocal,
        addendConst,
        AnimatedFloatExpression.MAD,
    )
}

/**
 * Returns `1f / d` if [expr] is `x / d` where `d` is a finite non-zero exact power of two (other
 * than `1f`, which collapses `x / 1f` to `x`) whose reciprocal is a normal float (so `x / d` and
 * `x * (1f / d)` are bit-exact in IEEE-754).
 */
private fun extractExactPowerOfTwoReciprocal(
    expr: BinaryRemoteFloatOp,
    creationState: RemoteComposeCreationState,
): Float? {
    if (expr.op != RemoteFloatOperationKey.Div) return null
    val d = expr.right.singleLiteralOrNull(creationState) ?: return null
    if (!d.isFinite() || d == 0f || d == 1f) return null
    if ((d.toRawBits() and 0x007FFFFF) != 0) return null
    val reciprocal = 1f / d
    return if (reciprocal.isFinite() && kotlin.math.abs(reciprocal) >= java.lang.Float.MIN_NORMAL) {
        reciprocal
    } else {
        null
    }
}

/**
 * Binary [RemoteFloat] AST operation node retaining typed [left] and [right] operands for
 * optimization and RPN lowering.
 */
internal class BinaryRemoteFloatOp(
    val op: RemoteFloatOperationKey,
    val left: RemoteFloat,
    val right: RemoteFloat,
    val opCode: Float = op.opCode,
) : BaseRemoteFloat(RemoteOperationCacheKey.create(op, left, right)) {
    override val constantValueOrNull: Float?
        get() = null

    override val arrayProvider: (creationState: RemoteComposeCreationState) -> FloatArray =
        { creationState ->
            lowerBinaryFloatOp(creationState, op, left, right, opCode)
        }
}

/** Comparison operators for evaluating [RemoteFloat] select conditions. */
internal enum class FloatComparisonOp {
    LT,
    LE,
    GT,
    GE,
    EQ,
    NE,
}

/** Condition determining branch selection in a [RemoteFloatSelect]. */
internal sealed class SelectFloatCondition {
    /**
     * Builds the [FloatArray] bytecode for selecting between [ifFalse] and [ifTrue].
     *
     * @param creationState creation state used to resolve variable IDs
     * @param ifFalse value selected when the condition evaluates to false
     * @param ifTrue value selected when the condition evaluates to true
     * @return float array encoding the selection expression in RPN
     */
    abstract fun buildFloatArray(
        creationState: RemoteComposeCreationState,
        ifFalse: RemoteFloat,
        ifTrue: RemoteFloat,
    ): FloatArray

    /**
     * Checks whether this condition always selects the same branch within a frame.
     *
     * Returns `false` when an operand contains a non-deterministic expression such as [rand] or
     * [randRange]—for example, `selectIfLt(rand(), 0.5f.rf, ...)` or
     * `(rand().isLessThan(0.5f.rf)).select(...)`, where merging two selects would collapse two
     * independent random draws into one.
     *
     * @return `true` if all operand cache keys are deterministic
     */
    abstract fun isDeterministic(): Boolean

    /**
     * Constructs a canonical [RemoteFloat] selecting between [ifTrue] and [ifFalse] under this
     * condition.
     */
    abstract fun createSelect(ifTrue: RemoteFloat, ifFalse: RemoteFloat): RemoteFloat

    /**
     * Direct comparison between two [RemoteFloat] instances.
     *
     * @property a left-hand operand
     * @property b right-hand operand
     * @property op comparison operator
     */
    data class FloatComparison(
        val a: RemoteFloat,
        val b: RemoteFloat,
        val op: FloatComparisonOp,
    ) : SelectFloatCondition() {
        override fun isDeterministic(): Boolean =
            a.cacheKey.isDeterministic() && b.cacheKey.isDeterministic()

        override fun createSelect(ifTrue: RemoteFloat, ifFalse: RemoteFloat): RemoteFloat {
            if (ifTrue.cacheKey == ifFalse.cacheKey) {
                return if (ifTrue is MutableRemoteValue<*> && ifFalse !is MutableRemoteValue<*>) {
                    ifFalse
                } else {
                    ifTrue
                }
            }
            FloatMathPeepholes.trySimplifyComparisonSelect(this, ifTrue, ifFalse)?.let {
                return it
            }
            val key =
                when (op) {
                    FloatComparisonOp.LT ->
                        RemoteOperationCacheKey.create(
                            RemoteFloatOperationKey.SelectIfLT,
                            a,
                            b,
                            ifTrue,
                            ifFalse,
                        )
                    FloatComparisonOp.LE ->
                        RemoteOperationCacheKey.create(
                            RemoteFloatOperationKey.SelectIfLE,
                            a,
                            b,
                            ifTrue,
                            ifFalse,
                        )
                    FloatComparisonOp.GT ->
                        RemoteOperationCacheKey.create(
                            RemoteFloatOperationKey.SelectIfGT,
                            a,
                            b,
                            ifTrue,
                            ifFalse,
                        )
                    FloatComparisonOp.GE ->
                        RemoteOperationCacheKey.create(
                            RemoteFloatOperationKey.SelectIfGE,
                            a,
                            b,
                            ifTrue,
                            ifFalse,
                        )
                    FloatComparisonOp.EQ ->
                        RemoteOperationCacheKey.create(
                            BooleanOperationKey.SelectFloat,
                            a.isEqualTo(b),
                            ifTrue,
                            ifFalse,
                        )
                    FloatComparisonOp.NE ->
                        RemoteOperationCacheKey.create(
                            BooleanOperationKey.SelectFloat,
                            a.isNotEqualTo(b),
                            ifTrue,
                            ifFalse,
                        )
                }
            return RemoteFloatSelect(
                condition = this,
                ifTrue = ifTrue,
                ifFalse = ifFalse,
                cacheKey = key,
            )
        }

        override fun buildFloatArray(
            creationState: RemoteComposeCreationState,
            ifFalse: RemoteFloat,
            ifTrue: RemoteFloat,
        ): FloatArray =
            when (op) {
                FloatComparisonOp.LT ->
                    lowerFloatDiffSelect(
                        creationState,
                        ifFalse,
                        ifTrue,
                        lhs = b,
                        rhs = a,
                        allowStep = true,
                    )
                FloatComparisonOp.GT ->
                    lowerFloatDiffSelect(
                        creationState,
                        ifFalse,
                        ifTrue,
                        lhs = a,
                        rhs = b,
                        allowStep = true,
                    )
                FloatComparisonOp.LE ->
                    lowerFloatDiffSelect(creationState, ifTrue, ifFalse, lhs = a, rhs = b)
                FloatComparisonOp.GE ->
                    lowerFloatDiffSelect(creationState, ifTrue, ifFalse, lhs = b, rhs = a)
                FloatComparisonOp.EQ ->
                    lowerFloatAbsDiffSelect(creationState, ifTrue, ifFalse, lhs = b, rhs = a)
                FloatComparisonOp.NE ->
                    lowerFloatAbsDiffSelect(creationState, ifFalse, ifTrue, lhs = b, rhs = a)
            }
    }

    /**
     * Boolean condition wrapping a [RemoteBoolean].
     *
     * @property bool boolean expression driving the branch selection
     */
    data class BooleanCondition(val bool: RemoteBoolean) : SelectFloatCondition() {
        override fun isDeterministic(): Boolean = bool.cacheKey.isDeterministic()

        override fun createSelect(ifTrue: RemoteFloat, ifFalse: RemoteFloat): RemoteFloat {
            if (ifTrue.cacheKey == ifFalse.cacheKey) {
                return if (ifTrue is MutableRemoteValue<*> && ifFalse !is MutableRemoteValue<*>) {
                    ifFalse
                } else {
                    ifTrue
                }
            }
            FloatMathPeepholes.tryCollapseNestedSelect(this, ifTrue, ifFalse)?.let {
                return it
            }
            return RemoteFloatSelect(
                condition = this,
                ifTrue = ifTrue,
                ifFalse = ifFalse,
                cacheKey =
                    RemoteOperationCacheKey.create(
                        BooleanOperationKey.SelectFloat,
                        bool,
                        ifTrue,
                        ifFalse,
                    ),
            )
        }

        override fun buildFloatArray(
            creationState: RemoteComposeCreationState,
            ifFalse: RemoteFloat,
            ifTrue: RemoteFloat,
        ): FloatArray {
            val condLit = bool.intValue.singleLiteralOrNull(creationState)
            if (condLit != null) {
                return (if (condLit != 0) ifTrue else ifFalse).loweredOrReference(creationState)
            }
            return combineToFloatArray(
                creationState,
                arrayOf(ifFalse, ifTrue, bool.intValue.toRemoteFloat()),
                AnimatedFloatExpression.IFELSE,
            )
        }
    }
}

internal typealias SealedFloatCondition = SelectFloatCondition

/**
 * Returns a 1-token variable reference when [this] has already been written to [creationState]
 * (preserving CSE and single evaluation of non-deterministic expressions), unless it lowers to a
 * single literal; otherwise lowers [this] inline.
 */
private fun RemoteFloat.loweredOrReference(creationState: RemoteComposeCreationState): FloatArray {
    if (hasBeenWrittenToDoc(creationState)) {
        val cachedLit = arrayForCreationState(creationState).singleLiteralOrNull()
        return if (cachedLit != null) {
            floatArrayOf(cachedLit)
        } else {
            floatArrayOf(NanEncoding.asNan(creationState.getId(this)))
        }
    }
    return arrayForCreationState(creationState)
}

/**
 * Emits `(lhs - rhs > 0) ? whenPositive : whenNotPositive`, short-circuiting when both comparison
 * operands lower to constants and eliding `- 0f`.
 */
private fun lowerFloatDiffSelect(
    creationState: RemoteComposeCreationState,
    whenNotPositive: RemoteFloat,
    whenPositive: RemoteFloat,
    lhs: RemoteFloat,
    rhs: RemoteFloat,
    allowStep: Boolean = false,
): FloatArray {
    val lhsLit = lhs.singleLiteralOrNull(creationState)
    val rhsLit = rhs.singleLiteralOrNull(creationState)
    if (lhsLit != null && rhsLit != null) {
        return (if (lhsLit > rhsLit) whenPositive else whenNotPositive).loweredOrReference(
            creationState
        )
    }
    // API-6 `STEP` computes `(stack[sp-1] > stack[sp]) ? 1f : 0f`, matching `IFELSE`
    // semantics (including `NaN -> 0f`) in 3 tokens instead of 6. Require positive zero
    // (`toRawBits() == 0`) so `-0.0f` is not silently converted to `+0.0f`.
    if (
        allowStep &&
            whenNotPositive.singleLiteralOrNull(creationState)?.toRawBits() == 0 &&
            whenPositive.singleLiteralOrNull(creationState) == 1f
    ) {
        return combineToFloatArray(creationState, arrayOf(lhs, rhs), AnimatedFloatExpression.STEP)
    }
    return if (rhsLit == 0f) {
        combineToFloatArray(
            creationState,
            arrayOf(whenNotPositive, whenPositive, lhs),
            AnimatedFloatExpression.IFELSE,
        )
    } else {
        combineToFloatArray(
            creationState,
            arrayOf(whenNotPositive, whenPositive, lhs, rhs),
            AnimatedFloatExpression.SUB,
            AnimatedFloatExpression.IFELSE,
        )
    }
}

/**
 * Emits `(abs(lhs - rhs) > 0) ? whenNonZero : whenZero`, short-circuiting when both comparison
 * operands lower to constants and eliding `0f - x` and `x - 0f`.
 */
private fun lowerFloatAbsDiffSelect(
    creationState: RemoteComposeCreationState,
    whenZero: RemoteFloat,
    whenNonZero: RemoteFloat,
    lhs: RemoteFloat,
    rhs: RemoteFloat,
): FloatArray {
    val lhsLit = lhs.singleLiteralOrNull(creationState)
    val rhsLit = rhs.singleLiteralOrNull(creationState)
    if (lhsLit != null && rhsLit != null) {
        return (if (lhsLit != rhsLit) whenNonZero else whenZero).loweredOrReference(creationState)
    }
    return when {
        rhsLit == 0f ->
            combineToFloatArray(
                creationState,
                arrayOf(whenZero, whenNonZero, lhs),
                AnimatedFloatExpression.ABS,
                AnimatedFloatExpression.IFELSE,
            )
        lhsLit == 0f ->
            combineToFloatArray(
                creationState,
                arrayOf(whenZero, whenNonZero, rhs),
                AnimatedFloatExpression.ABS,
                AnimatedFloatExpression.IFELSE,
            )
        else ->
            combineToFloatArray(
                creationState,
                arrayOf(whenZero, whenNonZero, lhs, rhs),
                AnimatedFloatExpression.SUB,
                AnimatedFloatExpression.ABS,
                AnimatedFloatExpression.IFELSE,
            )
    }
}

/**
 * Select expression choosing between [ifTrue] and [ifFalse] based on [condition].
 *
 * @property condition selection condition, either direct float comparison or a boolean
 * @property ifTrue value returned when [condition] evaluates to true
 * @property ifFalse value returned when [condition] evaluates to false
 */
internal class RemoteFloatSelect(
    val condition: SelectFloatCondition,
    val ifTrue: RemoteFloat,
    val ifFalse: RemoteFloat,
    cacheKey: RemoteStateCacheKey,
) : BaseRemoteFloat(cacheKey) {
    override val constantValueOrNull: Float?
        get() = null

    override val arrayProvider: (creationState: RemoteComposeCreationState) -> FloatArray =
        { creationState ->
            condition.buildFloatArray(creationState, ifFalse, ifTrue)
        }

    val hasConstantBranches: Boolean
        get() = ifTrue.constantValueOrNull != null && ifFalse.constantValueOrNull != null

    val hasNonFiniteConstantBranch: Boolean
        get() =
            ifTrue.constantValueOrNull?.isFinite() == false ||
                ifFalse.constantValueOrNull?.isFinite() == false
}

internal fun RemoteFloat.writeFloatToDocument(creationState: RemoteComposeCreationState): Int {
    val array = arrayForCreationState(creationState)
    // In case we have a single element array, check if the element is a variable id
    // (and not a 0-argument math operator like RAND); if it is an existing id, just
    // return this one, no need to create a new floatExpression.
    if (
        array.size == 1 &&
            NanEncoding.isNan(array[0]) &&
            !AnimatedFloatExpression.isMathOperator(array[0])
    ) {
        return NanEncoding.idFromNan(array[0])
    }

    if (!cacheKey.isDeterministic()) {
        return creationState.document.addFloatExpression(*array).id
    }
    return creationState.getOrPutFloatExpressionId(array, animation = null) {
        creationState.document.addFloatExpression(*array)
    }
}

internal fun RemoteFloat.floatIdForCreationState(creationState: RemoteComposeCreationState): Float {
    constantValueOrNull?.let {
        return it
    }
    val array = arrayForCreationState(creationState)
    if (array.size == 1) {
        return array[0]
    }
    return NanEncoding.asNan(creationState.getId(this))
}

internal fun floatToString(v: Float, before: Short, after: Short, flags: Int): String =
    StringUtils.floatToString(
        v,
        before.toInt(),
        after.toInt(),
        when (flags and 12) {
            PAD_PRE_SPACE -> ' '
            PAD_PRE_NONE -> 0.toChar()
            PAD_PRE_ZERO -> '0'
            else -> ' '
        },
        when (flags and 3) {
            PAD_AFTER_SPACE -> ' '
            PAD_AFTER_NONE -> 0.toChar()
            PAD_AFTER_ZERO -> '0'
            else -> ' '
        },
        when (flags and (3 shl 6)) {
            SEPARATOR_PERIOD_COMMA -> StringUtils.SEPARATOR_PERIOD_COMMA
            SEPARATOR_COMMA_PERIOD -> StringUtils.SEPARATOR_COMMA_PERIOD
            SEPARATOR_SPACE_COMMA -> StringUtils.SEPARATOR_SPACE_COMMA
            SEPARATOR_UNDER_PERIOD -> StringUtils.SEPARATOR_UNDER_PERIOD
            else -> StringUtils.SEPARATOR_PERIOD_COMMA
        },
        when (flags and (3 shl 4)) {
            GROUPING_BY3 -> StringUtils.GROUPING_BY3
            GROUPING_BY4 -> StringUtils.GROUPING_BY4
            GROUPING_BY32 -> StringUtils.GROUPING_BY32
            else -> StringUtils.GROUPING_NONE
        },
        flags shr 8,
    )

/**
 * Constructs a [FloatArray] that either inlines or references the contents of [remoteFloats]
 * followed by [extras]. Inlining is preferred as long as the resulting array length is at most
 * [MAX_SAFE_FLOAT_ARRAY].
 */
internal fun combineToFloatArray(
    creationState: RemoteComposeCreationState,
    remoteFloats: Array<RemoteFloat>,
    vararg extras: Float,
): FloatArray {
    var totalSizeInline = extras.size
    val totalSizeReference = extras.size + remoteFloats.size
    val arrays =
        Array<FloatArray>(remoteFloats.size) { i ->
            val remoteFloat = remoteFloats[i]
            // If remoteFloat has already been written to the document then use a reference
            // rather than inlining the expression. This results in smaller documents.
            if (remoteFloat.hasBeenWrittenToDoc(creationState)) {
                totalSizeInline += 1
                floatArrayOf(creationState.getFloatId(remoteFloat))
            } else {
                val array = remoteFloat.arrayForCreationState(creationState)
                totalSizeInline += array.size
                array
            }
        }

    val combinedArray: FloatArray
    var idx = 0

    if (totalSizeInline > MAX_SAFE_FLOAT_ARRAY) {
        // Add references for the RemoteFloat values.
        combinedArray = FloatArray(totalSizeReference)
        for (i in remoteFloats.indices) {
            combinedArray[i] = creationState.getFloatId(remoteFloats[i])
        }
        idx = remoteFloats.size
    } else {
        // Inline the RemoteFloat arrays.
        combinedArray = FloatArray(totalSizeInline)
        for (array in arrays) {
            array.copyInto(
                combinedArray,
                destinationOffset = idx,
                startIndex = 0,
                endIndex = array.size,
            )
            idx += array.size
        }
    }

    for (extra in extras) {
        combinedArray[idx++] = extra
    }

    return tryFoldConstantRpn(combinedArray)
}

/** Returns the literal [Float] if this array is a single non-NaN literal, or `null` otherwise. */
internal fun FloatArray.singleLiteralOrNull(): Float? =
    if (size == 1 && !this[0].isNaN()) this[0] else null

/**
 * Returns the literal [Float] that this [RemoteFloat] resolves to under [creationState], or `null`
 * if it requires runtime evaluation.
 *
 * Uses a pure side-effect-free evaluator ([tryEvalPureFloatLiteral]) rather than invoking
 * `arrayForCreationState`, so speculative probing can never spill or register dead variables or
 * expressions in [creationState].
 */
internal fun RemoteFloat.singleLiteralOrNull(creationState: RemoteComposeCreationState): Float? {
    constantValueOrNull?.let {
        return it
    }
    if (this is MutableRemoteValue<*>) return null
    creationState.floatArrayCache[cacheKey]?.let {
        return it.singleLiteralOrNull()
    }
    return tryEvalPureFloatLiteral(cacheKey, creationState)
}

private const val MAX_PURE_EVAL_NODES = 64
private const val MAX_PURE_EVAL_DEPTH = 32

private object PureEvalFailed

internal fun tryEvalPureFloatLiteral(
    root: RemoteStateCacheKey,
    creationState: RemoteComposeCreationState,
): Float? {
    if (!canStartPureEval(root)) return null
    return PureLoweringEvaluator(creationState).evalFloat(root, depth = 0)
}

internal fun tryEvalPureIntLiteral(
    root: RemoteStateCacheKey,
    creationState: RemoteComposeCreationState,
): Int? {
    if (!canStartPureEval(root)) return null
    return PureLoweringEvaluator(creationState).evalInt(root, depth = 0)
}

private fun canStartPureEval(root: RemoteStateCacheKey): Boolean {
    if (root !is BaseRemoteStateCacheKey) return false
    val flags = root.expressionFlags
    val required = FLAG_DETERMINISTIC or FLAG_CAN_CONSTANT_FOLD
    return (flags and required) == required && (flags and FLAG_HAS_STATE_ID) == 0
}

/**
 * Pure, side-effect-free evaluator for lowering-time constant and density-resolvable scalar DAGs.
 *
 * Never mutates [creationState] or emits expressions/variables to `creationState.document`.
 */
private class PureLoweringEvaluator(private val creationState: RemoteComposeCreationState) {
    private val memo = HashMap<RemoteStateCacheKey, Any>()

    fun evalFloat(key: RemoteStateCacheKey, depth: Int): Float? {
        memo[key]?.let {
            return it as? Float
        }
        if (depth > MAX_PURE_EVAL_DEPTH || memo.size >= MAX_PURE_EVAL_NODES) return null
        val result = evalFloatImpl(key, depth)
        memo[key] = result ?: PureEvalFailed
        return result
    }

    fun evalInt(key: RemoteStateCacheKey, depth: Int): Int? {
        memo[key]?.let {
            return it as? Int
        }
        if (depth > MAX_PURE_EVAL_DEPTH || memo.size >= MAX_PURE_EVAL_NODES) return null
        val result = evalIntImpl(key, depth)
        memo[key] = result ?: PureEvalFailed
        return result
    }

    private fun evalFloatImpl(key: RemoteStateCacheKey, depth: Int): Float? {
        if (key !is BaseRemoteStateCacheKey || key.getState() is MutableRemoteValue<*>) return null
        if (key is RemoteConstantCacheKey) {
            val v = (key.value as? Number)?.toFloat() ?: return null
            return if (v.isNaN()) null else v
        }
        creationState.floatArrayCache[key]?.singleLiteralOrNull()?.let {
            return it
        }
        if (key !is RemoteOperationCacheKey) return null
        val nextDepth = depth + 1
        val args = key.args
        return when (val op = key.op) {
            DpOperationKey.Dp -> args.getOrNull(0)?.let { evalFloat(it, nextDepth) }
            DpOperationKey.ToPx -> {
                val d = creationState.remoteDensity.density.constantValueOrNull ?: return null
                val v = args.getOrNull(0)?.let { evalFloat(it, nextDepth) } ?: return null
                val res = if (v == 0f || d == 0f) 0f else v * d
                if (res.isNaN()) null else res
            }
            DpOperationKey.ToDp -> {
                val d = creationState.remoteDensity.density.constantValueOrNull ?: return null
                val v = args.getOrNull(0)?.let { evalFloat(it, nextDepth) } ?: return null
                val res = if (v == 0f) 0f else v / d
                if (res.isNaN()) null else res
            }
            TextUnitOperationKey.Sp -> args.getOrNull(0)?.let { evalFloat(it, nextDepth) }
            TextUnitOperationKey.DpToSp -> {
                val fs = creationState.remoteDensity.fontScale.constantValueOrNull ?: return null
                val v = args.getOrNull(0)?.let { evalFloat(it, nextDepth) } ?: return null
                val res = if (v == 0f) 0f else v / fs
                if (res.isNaN()) null else res
            }
            TextUnitOperationKey.ToPx -> {
                val type = (args.getOrNull(1) as? RemoteConstantCacheKey)?.value
                if (type != RemoteTextUnitType.Sp) return null
                val v = args.getOrNull(0)?.let { evalFloat(it, nextDepth) } ?: return null
                val d =
                    if (args.size >= 4) {
                        evalFloat(args[2], nextDepth)
                    } else {
                        creationState.remoteDensity.density.constantValueOrNull
                    } ?: return null
                val fs =
                    if (args.size >= 4) {
                        evalFloat(args[3], nextDepth)
                    } else {
                        creationState.remoteDensity.fontScale.constantValueOrNull
                    } ?: return null
                val dp = RemoteFontScaleConverter.NonLinear.convertSpToDp(v.rsp, fs.rf)
                (dp * d.rf).constantValueOrNull
            }
            RemoteIntOperationKey.ToFloat ->
                args.getOrNull(0)?.let { evalInt(it, nextDepth) }?.toFloat()
            BooleanOperationKey.SelectFloat -> {
                if (args.size != 3) return null
                val cond = evalInt(args[0], nextDepth) ?: return null
                evalFloat(if (cond != 0) args[1] else args[2], nextDepth)
            }
            is RemoteFloatOperationKey -> evalFloatOp(op, args, nextDepth)
            else -> null
        }
    }

    private fun evalFloatOp(
        op: RemoteFloatOperationKey,
        args: List<RemoteStateCacheKey>,
        nextDepth: Int,
    ): Float? {
        return when (op) {
            RemoteFloatOperationKey.UnaryMinus ->
                args.getOrNull(0)?.let { evalFloat(it, nextDepth) }?.let { -it }
            RemoteFloatOperationKey.Abs,
            RemoteFloatOperationKey.Floor,
            RemoteFloatOperationKey.Ceil,
            RemoteFloatOperationKey.Round,
            RemoteFloatOperationKey.Sin,
            RemoteFloatOperationKey.Cos,
            RemoteFloatOperationKey.Tan,
            RemoteFloatOperationKey.Asin,
            RemoteFloatOperationKey.Acos,
            RemoteFloatOperationKey.Atan,
            RemoteFloatOperationKey.Cbrt,
            RemoteFloatOperationKey.ToDeg,
            RemoteFloatOperationKey.ToRad,
            RemoteFloatOperationKey.Log,
            RemoteFloatOperationKey.Ln,
            RemoteFloatOperationKey.Sqrt,
            RemoteFloatOperationKey.Exp,
            RemoteFloatOperationKey.Sign -> {
                val a = args.getOrNull(0)?.let { evalFloat(it, nextDepth) } ?: return null
                tryFoldConstantRpn(floatArrayOf(a, op.opCode)).singleLiteralOrNull()
            }
            RemoteFloatOperationKey.Plus,
            RemoteFloatOperationKey.Minus,
            RemoteFloatOperationKey.Times,
            RemoteFloatOperationKey.Div,
            RemoteFloatOperationKey.Rem,
            RemoteFloatOperationKey.Min,
            RemoteFloatOperationKey.Max,
            RemoteFloatOperationKey.Atan2,
            RemoteFloatOperationKey.Pow,
            RemoteFloatOperationKey.CopySign -> {
                if (args.size != 2) return null
                val a = evalFloat(args[0], nextDepth) ?: return null
                val b = evalFloat(args[1], nextDepth) ?: return null
                tryFoldConstantRpn(floatArrayOf(a, b, op.opCode)).singleLiteralOrNull()
            }
            RemoteFloatOperationKey.Lerp,
            RemoteFloatOperationKey.Mad,
            RemoteFloatOperationKey.Clamp -> {
                if (args.size != 3) return null
                val a = evalFloat(args[0], nextDepth) ?: return null
                val b = evalFloat(args[1], nextDepth) ?: return null
                val c = evalFloat(args[2], nextDepth) ?: return null
                tryFoldConstantRpn(floatArrayOf(a, b, c, op.opCode)).singleLiteralOrNull()
            }
            RemoteFloatOperationKey.SelectIfLT -> {
                if (args.size != 4) return null
                val a = evalFloat(args[0], nextDepth) ?: return null
                val b = evalFloat(args[1], nextDepth) ?: return null
                evalFloat(if (b > a) args[2] else args[3], nextDepth)
            }
            RemoteFloatOperationKey.SelectIfLE -> {
                if (args.size != 4) return null
                val a = evalFloat(args[0], nextDepth) ?: return null
                val b = evalFloat(args[1], nextDepth) ?: return null
                evalFloat(if (a > b) args[3] else args[2], nextDepth)
            }
            RemoteFloatOperationKey.SelectIfGT -> {
                if (args.size != 4) return null
                val a = evalFloat(args[0], nextDepth) ?: return null
                val b = evalFloat(args[1], nextDepth) ?: return null
                evalFloat(if (a > b) args[2] else args[3], nextDepth)
            }
            RemoteFloatOperationKey.SelectIfGE -> {
                if (args.size != 4) return null
                val a = evalFloat(args[0], nextDepth) ?: return null
                val b = evalFloat(args[1], nextDepth) ?: return null
                evalFloat(if (b > a) args[3] else args[2], nextDepth)
            }
            else -> null
        }
    }

    private fun evalIntImpl(key: RemoteStateCacheKey, depth: Int): Int? {
        if (key !is BaseRemoteStateCacheKey || key.getState() is MutableRemoteValue<*>) return null
        if (key is RemoteConstantCacheKey) {
            return when (val v = key.value) {
                is Int -> v
                is Boolean -> if (v) 1 else 0
                is Enum<*> -> v.ordinal
                else -> null
            }
        }
        creationState.longArrayCache[key]?.singleLiteralOrNull()?.let {
            return it
        }
        if (key !is RemoteOperationCacheKey) return null
        val nextDepth = depth + 1
        val args = key.args
        return when (val op = key.op) {
            RemoteFloatOperationKey.ToInt ->
                args.getOrNull(0)?.let { evalFloat(it, nextDepth) }?.toInt()
            RemoteFloatOperationKey.CompareLT -> {
                if (args.size != 2) return null
                val a = evalFloat(args[0], nextDepth) ?: return null
                val b = evalFloat(args[1], nextDepth) ?: return null
                if (b > a) 1 else 0
            }
            RemoteFloatOperationKey.CompareLE -> {
                if (args.size != 2) return null
                val a = evalFloat(args[0], nextDepth) ?: return null
                val b = evalFloat(args[1], nextDepth) ?: return null
                if (a > b) 0 else 1
            }
            RemoteFloatOperationKey.CompareGT -> {
                if (args.size != 2) return null
                val a = evalFloat(args[0], nextDepth) ?: return null
                val b = evalFloat(args[1], nextDepth) ?: return null
                if (a > b) 1 else 0
            }
            RemoteFloatOperationKey.CompareGE -> {
                if (args.size != 2) return null
                val a = evalFloat(args[0], nextDepth) ?: return null
                val b = evalFloat(args[1], nextDepth) ?: return null
                if (b > a) 0 else 1
            }
            RemoteFloatOperationKey.CompareEQ -> {
                if (args.size != 2) return null
                val a = evalFloat(args[0], nextDepth) ?: return null
                val b = evalFloat(args[1], nextDepth) ?: return null
                if (b != a) 0 else 1
            }
            RemoteFloatOperationKey.CompareNE -> {
                if (args.size != 2) return null
                val a = evalFloat(args[0], nextDepth) ?: return null
                val b = evalFloat(args[1], nextDepth) ?: return null
                if (b != a) 1 else 0
            }
            BooleanOperationKey.ToRemoteInt,
            BooleanOperationKey.RemoteBoolean,
            EnumOperationKey.RemoteEnum,
            EnumOperationKey.Ordinal -> args.getOrNull(0)?.let { evalInt(it, nextDepth) }
            BooleanOperationKey.Not -> args.getOrNull(0)?.let { evalInt(it, nextDepth) }?.xor(1)
            BooleanOperationKey.And -> {
                if (args.size != 2) return null
                val a = evalInt(args[0], nextDepth) ?: return null
                val b = evalInt(args[1], nextDepth) ?: return null
                a and b
            }
            BooleanOperationKey.Or -> {
                if (args.size != 2) return null
                val a = evalInt(args[0], nextDepth) ?: return null
                val b = evalInt(args[1], nextDepth) ?: return null
                a or b
            }
            BooleanOperationKey.Xor -> {
                if (args.size != 2) return null
                val a = evalInt(args[0], nextDepth) ?: return null
                val b = evalInt(args[1], nextDepth) ?: return null
                a xor b
            }
            BooleanOperationKey.Equal -> {
                if (args.size != 2) return null
                val a = evalInt(args[0], nextDepth) ?: return null
                val b = evalInt(args[1], nextDepth) ?: return null
                if (a == b) 1 else 0
            }
            BooleanOperationKey.NotEqual -> {
                if (args.size != 2) return null
                val a = evalInt(args[0], nextDepth) ?: return null
                val b = evalInt(args[1], nextDepth) ?: return null
                if (a != b) 1 else 0
            }
            BooleanOperationKey.SelectInt,
            BooleanOperationKey.SelectBoolean -> {
                if (args.size != 3) return null
                val cond = evalInt(args[0], nextDepth) ?: return null
                evalInt(if (cond != 0) args[1] else args[2], nextDepth)
            }
            is RemoteIntOperationKey -> evalIntOp(op, args, nextDepth)
            else -> null
        }
    }

    private fun evalIntOp(
        op: RemoteIntOperationKey,
        args: List<RemoteStateCacheKey>,
        nextDepth: Int,
    ): Int? {
        return when (op) {
            RemoteIntOperationKey.Abs,
            RemoteIntOperationKey.Neg,
            RemoteIntOperationKey.Not -> {
                val a = args.getOrNull(0)?.let { evalInt(it, nextDepth) } ?: return null
                tryFoldConstantIntRpn(longArrayOf(a.toLong(), op.opCode)).singleLiteralOrNull()
            }
            RemoteIntOperationKey.Add,
            RemoteIntOperationKey.Sub,
            RemoteIntOperationKey.Mul,
            RemoteIntOperationKey.Div,
            RemoteIntOperationKey.Mod,
            RemoteIntOperationKey.And,
            RemoteIntOperationKey.Or,
            RemoteIntOperationKey.Xor,
            RemoteIntOperationKey.Shl,
            RemoteIntOperationKey.Shr,
            RemoteIntOperationKey.CopySign,
            RemoteIntOperationKey.Min,
            RemoteIntOperationKey.Max -> {
                if (args.size != 2) return null
                val a = evalInt(args[0], nextDepth) ?: return null
                val b = evalInt(args[1], nextDepth) ?: return null
                tryFoldConstantIntRpn(longArrayOf(a.toLong(), b.toLong(), op.opCode))
                    .singleLiteralOrNull()
            }
            RemoteIntOperationKey.Clamp -> {
                if (args.size != 3) return null
                val a = evalInt(args[0], nextDepth) ?: return null
                val b = evalInt(args[1], nextDepth) ?: return null
                val c = evalInt(args[2], nextDepth) ?: return null
                tryFoldConstantIntRpn(longArrayOf(a.toLong(), b.toLong(), c.toLong(), op.opCode))
                    .singleLiteralOrNull()
            }
            RemoteIntOperationKey.CompareLT -> {
                if (args.size != 2) return null
                val a = evalInt(args[0], nextDepth) ?: return null
                val b = evalInt(args[1], nextDepth) ?: return null
                if (b > a) 1 else 0
            }
            RemoteIntOperationKey.CompareLE -> {
                if (args.size != 2) return null
                val a = evalInt(args[0], nextDepth) ?: return null
                val b = evalInt(args[1], nextDepth) ?: return null
                if (a > b) 0 else 1
            }
            RemoteIntOperationKey.CompareGT -> {
                if (args.size != 2) return null
                val a = evalInt(args[0], nextDepth) ?: return null
                val b = evalInt(args[1], nextDepth) ?: return null
                if (a > b) 1 else 0
            }
            RemoteIntOperationKey.CompareGE -> {
                if (args.size != 2) return null
                val a = evalInt(args[0], nextDepth) ?: return null
                val b = evalInt(args[1], nextDepth) ?: return null
                if (b > a) 0 else 1
            }
            RemoteIntOperationKey.CompareEQ -> {
                if (args.size != 2) return null
                val a = evalInt(args[0], nextDepth) ?: return null
                val b = evalInt(args[1], nextDepth) ?: return null
                if (b != a) 0 else 1
            }
            RemoteIntOperationKey.CompareNE -> {
                if (args.size != 2) return null
                val a = evalInt(args[0], nextDepth) ?: return null
                val b = evalInt(args[1], nextDepth) ?: return null
                if (b != a) 1 else 0
            }
            RemoteIntOperationKey.SelectIfLT -> {
                if (args.size != 4) return null
                val a = evalInt(args[0], nextDepth) ?: return null
                val b = evalInt(args[1], nextDepth) ?: return null
                evalInt(if (b > a) args[2] else args[3], nextDepth)
            }
            RemoteIntOperationKey.SelectIfLE -> {
                if (args.size != 4) return null
                val a = evalInt(args[0], nextDepth) ?: return null
                val b = evalInt(args[1], nextDepth) ?: return null
                evalInt(if (a > b) args[3] else args[2], nextDepth)
            }
            RemoteIntOperationKey.SelectIfGT -> {
                if (args.size != 4) return null
                val a = evalInt(args[0], nextDepth) ?: return null
                val b = evalInt(args[1], nextDepth) ?: return null
                evalInt(if (a > b) args[2] else args[3], nextDepth)
            }
            RemoteIntOperationKey.SelectIfGE -> {
                if (args.size != 4) return null
                val a = evalInt(args[0], nextDepth) ?: return null
                val b = evalInt(args[1], nextDepth) ?: return null
                evalInt(if (b > a) args[3] else args[2], nextDepth)
            }
            else -> null
        }
    }
}

private val constantFloatRpnEvaluator: ThreadLocal<AnimatedFloatExpression> =
    ThreadLocal.withInitial {
        AnimatedFloatExpression()
    }

/**
 * Evaluates [array] to a single-element constant literal array when it contains only non-NaN
 * literals and pure, deterministic scalar math operators.
 *
 * Returns [array] unchanged if it already has length <= 1, exceeds evaluator stack capacity,
 * references any variable or impure operator, or evaluates to `NaN` (which cannot be stored as a
 * literal in RPN bytecode).
 */
internal fun tryFoldConstantRpn(array: FloatArray): FloatArray {
    if (array.size <= 1 || array.size > 128) return array
    for (v in array) {
        if (v.isNaN() && !isFoldableMathOperator(v)) {
            return array
        }
    }
    val result = constantFloatRpnEvaluator.get().eval(array, array.size)
    return if (result.isNaN()) array else floatArrayOf(result)
}

private fun isFoldableMathOperator(value: Float): Boolean {
    if (!AnimatedFloatExpression.isMathOperator(value)) return false
    val opOffset = NanEncoding.idFromNan(value) - AnimatedFloatExpression.OFFSET
    return opOffset in 1..31 || opOffset in 43..55 || opOffset == 73 || opOffset == 74
}

internal fun toArray(a: Number): FloatArray =
    when (a) {
        is Float -> floatArrayOf(a)
        else -> floatArrayOf(a.toFloat())
    }

internal fun toArray(a: RemoteFloat, creationState: RemoteComposeCreationState): FloatArray =
    a.arrayForCreationState(creationState)

internal fun isTimeVar(fl: Float): Boolean = RemoteContext.isTime(fl)

internal fun toString(array: FloatArray): String {
    val labels = arrayOfNulls<String>(array.size)
    for (i in array.indices) {
        if (NanEncoding.isNan(array[i])) {
            labels[i] = "[" + Utils.idString(NanEncoding.idFromNan(array[i])) + "]"
        }
    }
    return AnimatedFloatExpression.toString(array, labels)
}

/** An inline value class representing a reference to a remote float. */
@JvmInline internal value class RemoteFloatReference(private val v: Float)

/** Extension function to get either a Float ID or a Float literal from a [Number]. */
internal fun Number.getFloatId(creationState: RemoteComposeCreationState): Float =
    when (this) {
        is Float -> this
        else -> toFloat()
    }
