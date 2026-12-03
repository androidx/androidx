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

/**
 * Creation-time peephole rewrites for [RemoteString] concatenation, transforms, substrings,
 * emptiness/length queries, and string selects.
 */
internal object StringPeepholes {

    /**
     * Simplifies `left + right`:
     * - Empty-string identities (`"" + s -> s`, `s + "" -> s`)
     * - Adjacent literal reassociation (`(s + "a") + "b" -> s + "ab"`, `"a" + ("b" + s) -> "ab" +
     *   s`)
     */
    fun trySimplifyConcat(left: RemoteString, right: RemoteString): RemoteString? {
        val lConst = left.constantValueOrNull
        val rConst = right.constantValueOrNull
        if (lConst == "") return right
        if (rConst == "") return left

        // `(s + "a") + "b" -> s + "ab"`
        if (rConst != null) {
            matchConcat(left)?.let { (innerLeft, innerRight) ->
                val innerRightConst = innerRight.constantValueOrNull
                if (innerRightConst != null) {
                    return innerLeft + RemoteString(innerRightConst + rConst)
                }
            }
        }
        // `"a" + ("b" + s) -> "ab" + s`
        if (lConst != null) {
            matchConcat(right)?.let { (innerLeft, innerRight) ->
                val innerLeftConst = innerLeft.constantValueOrNull
                if (innerLeftConst != null) {
                    return RemoteString(lConst + innerLeftConst) + innerRight
                }
            }
        }
        return null
    }

    /** Eliminates redundant repeated idempotent transforms (`trim`, `uppercase`, `lowercase`). */
    fun trySimplifyIdempotentTransform(
        op: StringOperationKey,
        target: RemoteString,
    ): RemoteString? {
        val key = target.cacheKey
        return if (key is RemoteOperationCacheKey && key.op == op) target else null
    }

    private const val MAX_LENGTH_DEPTH: Int = 16
    private const val MAX_LENGTH_NODES: Int = 32

    /**
     * Simplifies `(a + b).length -> a.length + b.length`, avoiding a runtime string merge.
     *
     * Bounds traversal to [maxDepth] and [MAX_LENGTH_NODES] visited concatenation nodes so deeply
     * nested or DAG-shared concatenations fall back to runtime `textLength` without risking a
     * [StackOverflowError] or exponential blowup.
     */
    fun trySimplifyLength(
        target: RemoteString,
        maxDepth: Int = MAX_LENGTH_DEPTH,
    ): RemoteInt? {
        if (maxDepth <= 0) return null
        val (left, right) = matchConcat(target) ?: return null
        val budget = intArrayOf(MAX_LENGTH_NODES - 1)
        val leftLen = lengthWithDepth(left, maxDepth - 1, budget) ?: return null
        val rightLen = lengthWithDepth(right, maxDepth - 1, budget) ?: return null
        return leftLen + rightLen
    }

    private fun lengthWithDepth(
        target: RemoteString,
        remainingDepth: Int,
        remainingNodes: IntArray,
    ): RemoteInt? {
        val concat = matchConcat(target) ?: return target.length
        if (remainingDepth <= 0 || remainingNodes[0] <= 0) return null
        remainingNodes[0]--
        val leftLen =
            lengthWithDepth(concat.first, remainingDepth - 1, remainingNodes) ?: return null
        val rightLen =
            lengthWithDepth(concat.second, remainingDepth - 1, remainingNodes) ?: return null
        return leftLen + rightLen
    }

    /**
     * Simplifies `target.isEmpty` (when [negated] is `false`) or `target.isNotEmpty` (when
     * [negated] is `true`):
     * - A concatenation containing any known non-empty string is statically non-empty.
     * - Case transforms (`uppercase`, `lowercase`) preserve emptiness, avoiding a `TextTransform`.
     */
    fun trySimplifyEmptiness(target: RemoteString, negated: Boolean): RemoteBoolean? {
        if (target.cacheKey.isDeterministic() && isGuaranteedNonEmpty(target, maxDepth = 4)) {
            return RemoteBoolean(negated)
        }
        val key = target.cacheKey
        if (
            key is RemoteOperationCacheKey &&
                (key.op == StringOperationKey.Uppercase ||
                    key.op == StringOperationKey.Lowercase) &&
                key.args.size == 1
        ) {
            val inner = (key.args[0] as? BaseRemoteStateCacheKey)?.getState() as? RemoteString
            if (inner != null) {
                return if (negated) inner.isNotEmpty else inner.isEmpty
            }
        }
        return null
    }

    /** Collapses string `selectIf*` when arms are identical or a float self-comparison folds. */
    fun trySimplifyFloatSelect(
        a: RemoteFloat,
        b: RemoteFloat,
        op: FloatComparisonOp,
        ifTrue: RemoteString,
        ifFalse: RemoteString,
    ): RemoteString? {
        if (
            ifTrue.cacheKey == ifFalse.cacheKey &&
                ifTrue.cacheKey.isDeterministic() &&
                a.cacheKey.isDeterministic() &&
                b.cacheKey.isDeterministic()
        ) {
            return if (ifTrue is MutableRemoteValue<*> && ifFalse !is MutableRemoteValue<*>) {
                ifFalse
            } else {
                ifTrue
            }
        }
        if (a.cacheKey == b.cacheKey && FloatAlgebra.isSafeToCancel(a)) {
            val condTrue =
                when (op) {
                    FloatComparisonOp.LE,
                    FloatComparisonOp.GE -> true
                    FloatComparisonOp.LT,
                    FloatComparisonOp.GT -> false
                    else -> return null
                }
            val discarded = if (condTrue) ifFalse else ifTrue
            if (!discarded.cacheKey.isDeterministic()) return null
            return if (condTrue) ifTrue else ifFalse
        }
        return null
    }

    /** Collapses string `selectIf*` when arms are identical or an int self-comparison folds. */
    fun trySimplifyIntSelect(
        a: RemoteInt,
        b: RemoteInt,
        op: IntComparisonOp,
        ifTrue: RemoteString,
        ifFalse: RemoteString,
    ): RemoteString? {
        if (
            ifTrue.cacheKey == ifFalse.cacheKey &&
                ifTrue.cacheKey.isDeterministic() &&
                a.cacheKey.isDeterministic() &&
                b.cacheKey.isDeterministic()
        ) {
            return if (ifTrue is MutableRemoteValue<*> && ifFalse !is MutableRemoteValue<*>) {
                ifFalse
            } else {
                ifTrue
            }
        }
        if (a.cacheKey == b.cacheKey && a.cacheKey.isDeterministic()) {
            val condTrue =
                when (op) {
                    IntComparisonOp.LE,
                    IntComparisonOp.GE -> true
                    IntComparisonOp.LT,
                    IntComparisonOp.GT -> false
                    else -> return null
                }
            val discarded = if (condTrue) ifFalse else ifTrue
            if (!discarded.cacheKey.isDeterministic()) return null
            return if (condTrue) ifTrue else ifFalse
        }
        return null
    }

    private fun isGuaranteedNonEmpty(target: RemoteString, maxDepth: Int): Boolean {
        if (maxDepth < 0) return false
        target.constantValueOrNull?.let {
            return it.isNotEmpty()
        }
        val (left, right) = matchConcat(target) ?: return false
        return isGuaranteedNonEmpty(left, maxDepth - 1) || isGuaranteedNonEmpty(right, maxDepth - 1)
    }

    private fun matchConcat(value: RemoteString): Pair<RemoteString, RemoteString>? {
        val key = value.cacheKey
        if (
            key !is RemoteOperationCacheKey ||
                key.op != StringOperationKey.Concat ||
                key.args.size != 2
        ) {
            return null
        }
        val left = key.args[0].getOrCreateValueOrNull() as? RemoteString ?: return null
        val right = key.args[1].getOrCreateValueOrNull() as? RemoteString ?: return null
        return left to right
    }
}
