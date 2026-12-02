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
    if (
        operand is UnaryRemoteFloatOp &&
            operand.op == RemoteFloatOperationKey.UnaryMinus &&
            !operand.hasBeenWrittenToDoc(creationState)
    ) {
        return operand.operand.arrayForCreationState(creationState)
    }
    if (
        operand is BinaryRemoteFloatOp &&
            (operand.op == RemoteFloatOperationKey.Times ||
                operand.op == RemoteFloatOperationKey.Div) &&
            !operand.hasBeenWrittenToDoc(creationState)
    ) {
        val c = operand.right.constantValueOrNull
        if (c != null) {
            val negC = -c
            return if (negC == 1f) {
                operand.left.arrayForCreationState(creationState)
            } else {
                combineToFloatArray(creationState, arrayOf(operand.left), negC, operand.opCode)
            }
        }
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
 * Performs instruction selection without changing AST structure or invalidating CSE of already
 * written subexpressions ([hasBeenWrittenToDoc]):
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
    when (op) {
        RemoteFloatOperationKey.Plus -> {
            val rConst = right.constantValueOrNull
            // `(-x) + c -> [c, x, SUB]` when `-x` is unshared (canonical form of `c - x`).
            if (
                rConst != null &&
                    left is UnaryRemoteFloatOp &&
                    left.op == RemoteFloatOperationKey.UnaryMinus &&
                    !left.hasBeenWrittenToDoc(creationState)
            ) {
                return combineToFloatArray(
                    creationState,
                    arrayOf(right, left.operand),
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
            tryLowerFloatMad(creationState, product = left, addend = right)?.let {
                return it
            }
            tryLowerFloatMad(creationState, product = right, addend = left)?.let {
                return it
            }
        }
        RemoteFloatOperationKey.Minus -> {
            val rConst = right.constantValueOrNull
            if (rConst != null && rConst.isFinite()) {
                tryLowerFloatMadConstAddend(creationState, product = left, addendConst = -rConst)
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
        RemoteFloatOperationKey.Pow -> {
            if (right.constantValueOrNull == 2f) {
                return combineToFloatArray(
                    creationState,
                    arrayOf(left),
                    AnimatedFloatExpression.SQUARE,
                )
            }
        }
        else -> {}
    }

    val rConst = right.constantValueOrNull
    return if (rConst != null) {
        combineToFloatArray(creationState, arrayOf(left), rConst, opCode)
    } else {
        combineToFloatArray(creationState, arrayOf(left, right), opCode)
    }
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
        RemoteFloatOperationKey.Pow -> if (expr.right.constantValueOrNull == 2f) expr.left else null
        else -> null
    }
}

private fun tryLowerFloatMad(
    creationState: RemoteComposeCreationState,
    product: RemoteFloat,
    addend: RemoteFloat,
): FloatArray? {
    if (product !is BinaryRemoteFloatOp || product.hasBeenWrittenToDoc(creationState)) return null
    if (product.op == RemoteFloatOperationKey.Times) {
        if (
            product.left.cacheKey == product.right.cacheKey &&
                product.left.cacheKey.isDeterministic()
        ) {
            return null
        }
        return combineToFloatArray(
            creationState,
            arrayOf(product.left, product.right, addend),
            AnimatedFloatExpression.MAD,
        )
    }
    val reciprocal = extractExactPowerOfTwoReciprocal(product) ?: return null
    return combineToFloatArray(
        creationState,
        arrayOf(product.left, RemoteFloat(reciprocal), addend),
        AnimatedFloatExpression.MAD,
    )
}

private fun tryLowerFloatMadConstAddend(
    creationState: RemoteComposeCreationState,
    product: RemoteFloat,
    addendConst: Float,
): FloatArray? {
    if (product !is BinaryRemoteFloatOp || product.hasBeenWrittenToDoc(creationState)) return null
    if (product.op == RemoteFloatOperationKey.Times) {
        if (
            product.left.cacheKey == product.right.cacheKey &&
                product.left.cacheKey.isDeterministic()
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
    val reciprocal = extractExactPowerOfTwoReciprocal(product) ?: return null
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
private fun extractExactPowerOfTwoReciprocal(expr: BinaryRemoteFloatOp): Float? {
    if (expr.op != RemoteFloatOperationKey.Div) return null
    val d = expr.right.constantValueOrNull ?: return null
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
        ): FloatArray {
            // API-6 `STEP` computes `(stack[sp-1] > stack[sp]) ? 1f : 0f`, matching `IFELSE`
            // semantics (including `NaN -> 0f`) in 3 tokens instead of 6. Require positive zero
            // (`toRawBits() == 0`) so `-0.0f` is not silently converted to `+0.0f`.
            if (ifFalse.constantValueOrNull?.toRawBits() == 0 && ifTrue.constantValueOrNull == 1f) {
                when (op) {
                    FloatComparisonOp.GT ->
                        return combineToFloatArray(
                            creationState,
                            arrayOf(a, b),
                            AnimatedFloatExpression.STEP,
                        )
                    FloatComparisonOp.LT ->
                        return combineToFloatArray(
                            creationState,
                            arrayOf(b, a),
                            AnimatedFloatExpression.STEP,
                        )
                    else -> {}
                }
            }
            return when (op) {
                FloatComparisonOp.LT ->
                    lowerFloatDiffSelect(creationState, ifFalse, ifTrue, lhs = b, rhs = a)
                FloatComparisonOp.GT ->
                    lowerFloatDiffSelect(creationState, ifFalse, ifTrue, lhs = a, rhs = b)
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
        ): FloatArray =
            combineToFloatArray(
                creationState,
                arrayOf(ifFalse, ifTrue, bool.intValue.toRemoteFloat()),
                AnimatedFloatExpression.IFELSE,
            )
    }
}

internal typealias SealedFloatCondition = SelectFloatCondition

/** Emits `(lhs - rhs > 0) ? whenPositive : whenNotPositive`, eliding `- 0f`. */
private fun lowerFloatDiffSelect(
    creationState: RemoteComposeCreationState,
    whenNotPositive: RemoteFloat,
    whenPositive: RemoteFloat,
    lhs: RemoteFloat,
    rhs: RemoteFloat,
): FloatArray =
    if (rhs.constantValueOrNull == 0f) {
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

/** Emits `(abs(lhs - rhs) > 0) ? whenNonZero : whenZero`, eliding `0f - x` and `x - 0f`. */
private fun lowerFloatAbsDiffSelect(
    creationState: RemoteComposeCreationState,
    whenZero: RemoteFloat,
    whenNonZero: RemoteFloat,
    lhs: RemoteFloat,
    rhs: RemoteFloat,
): FloatArray =
    when {
        rhs.constantValueOrNull == 0f ->
            combineToFloatArray(
                creationState,
                arrayOf(whenZero, whenNonZero, lhs),
                AnimatedFloatExpression.ABS,
                AnimatedFloatExpression.IFELSE,
            )
        lhs.constantValueOrNull == 0f ->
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

    return combinedArray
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
