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
 * Creation-time algebraic peephole optimizer for [RemoteBoolean] operations and boolean-driven
 * `select` calls.
 *
 * Keeps [RemoteBoolean] implementations concise while handling:
 * - Double negation and direct comparison inversion (`!(a < b) -> a >= b`, bit-exact even on `NaN`
 *   and 32-bit overflow because RemoteCompose evaluates complementary comparison pairs using the
 *   exact same difference expression with swapped arms)
 * - Complement detection across both `!b` and complementary float/int comparisons
 * - Absorption, complement absorption, XOR cancellation, and De Morgan reductions
 * - Negated-condition arm swapping across all `select` overloads (`(!c).select(t, f) -> c.select(f,
 *   t)`), nested same-condition select collapse, and boolean-arm `select` reductions
 */
internal object BooleanPeepholes {

    /**
     * Reports whether [value]'s underlying [RemoteInt] is guaranteed to evaluate strictly to `0` or
     * `1` at runtime (as opposed to arbitrary integers wrapped via [RemoteBoolean.fromRemoteInt] or
     * [RemoteBoolean.createForId]).
     */
    fun isCanonicalBoolean(value: RemoteBoolean, maxDepth: Int = 8): Boolean {
        if (value.constantValueOrNull != null) return true
        if (value.floatComparison != null || value.intComparison != null) return true
        val key = value.cacheKey
        if (key is RemoteNamedCacheKey) return true
        if (maxDepth <= 0 || key !is RemoteOperationCacheKey) return false
        return when (key.op) {
            RemoteFloatOperationKey.CompareLT,
            RemoteFloatOperationKey.CompareLE,
            RemoteFloatOperationKey.CompareGT,
            RemoteFloatOperationKey.CompareGE,
            RemoteFloatOperationKey.CompareEQ,
            RemoteFloatOperationKey.CompareNE,
            RemoteIntOperationKey.CompareLT,
            RemoteIntOperationKey.CompareLE,
            RemoteIntOperationKey.CompareGT,
            RemoteIntOperationKey.CompareGE,
            RemoteIntOperationKey.CompareEQ,
            RemoteIntOperationKey.CompareNE,
            BooleanOperationKey.Equal,
            BooleanOperationKey.NotEqual,
            StringOperationKey.IsEmpty,
            StringOperationKey.IsNotEmpty -> true
            BooleanOperationKey.Not,
            BooleanOperationKey.And,
            BooleanOperationKey.Or,
            BooleanOperationKey.Xor ->
                key.args.isNotEmpty() &&
                    key.args.all { arg ->
                        val child = (arg as? BaseRemoteStateCacheKey)?.getState() as? RemoteBoolean
                        child != null && isCanonicalBoolean(child, maxDepth - 1)
                    }
            BooleanOperationKey.SelectBoolean -> {
                if (key.args.size != 3) return false
                val ifTrue = (key.args[1] as? BaseRemoteStateCacheKey)?.getState() as? RemoteBoolean
                val ifFalse =
                    (key.args[2] as? BaseRemoteStateCacheKey)?.getState() as? RemoteBoolean
                ifTrue != null &&
                    ifFalse != null &&
                    isCanonicalBoolean(ifTrue, maxDepth - 1) &&
                    isCanonicalBoolean(ifFalse, maxDepth - 1)
            }
            else -> false
        }
    }

    /** Unwraps `x` if [value] is `!x`, or returns `null`. */
    fun unwrapNegation(value: RemoteBoolean): RemoteBoolean? {
        val key = value.cacheKey
        if (
            key is RemoteOperationCacheKey &&
                key.op == BooleanOperationKey.Not &&
                key.args.size == 1
        ) {
            return (key.args[0] as? BaseRemoteStateCacheKey)?.getState() as? RemoteBoolean
        }
        return null
    }

    /**
     * Unwraps `x` if [value] is `!x` and `x` is guaranteed canonical (`{0, 1}`), or returns `null`.
     *
     * Used before `select` arm-swaps (`(!c).select(t, f) -> c.select(f, t)`), since `I_IFELSE`
     * tests `> 0` and `!x` is `x xor 1`, which only inverts truthiness on `{0, 1}`.
     */
    fun unwrapCanonicalNegation(value: RemoteBoolean): RemoteBoolean? =
        unwrapNegation(value)?.takeIf { it.cacheKey.isDeterministic() && isCanonicalBoolean(it) }

    /**
     * Reports whether [a] and [b] are logical complements — either via explicit negation (`!x`) on
     * a canonical `{0, 1}` boolean or complementary comparison operators (`a < b` vs `a >= b`, `a
     * == b` vs `a != b`, etc.).
     */
    fun isComplement(a: RemoteBoolean, b: RemoteBoolean): Boolean {
        val aKey = a.cacheKey
        val bKey = b.cacheKey
        if (!aKey.isDeterministic() || !bKey.isDeterministic()) return false
        if (
            aKey is RemoteOperationCacheKey &&
                aKey.op == BooleanOperationKey.Not &&
                aKey.args.size == 1 &&
                aKey.args[0] == bKey &&
                isCanonicalBoolean(b)
        ) {
            return true
        }
        if (
            bKey is RemoteOperationCacheKey &&
                bKey.op == BooleanOperationKey.Not &&
                bKey.args.size == 1 &&
                bKey.args[0] == aKey &&
                isCanonicalBoolean(a)
        ) {
            return true
        }
        val fa = a.floatComparison
        val fb = b.floatComparison
        if (
            fa != null &&
                fb != null &&
                fa.a.cacheKey == fb.a.cacheKey &&
                fa.b.cacheKey == fb.b.cacheKey &&
                fa.op == invertFloatOp(fb.op)
        ) {
            return true
        }
        val ia = a.intComparison
        val ib = b.intComparison
        if (
            ia != null &&
                ib != null &&
                ia.a.cacheKey == ib.a.cacheKey &&
                ia.b.cacheKey == ib.b.cacheKey &&
                ia.op == invertIntOp(ib.op)
        ) {
            return true
        }
        return false
    }

    /**
     * Simplifies `![value]` by eliminating double negation or inverting direct float/int
     * comparisons in place (avoiding an extra `xor 1` operation).
     */
    fun trySimplifyNot(value: RemoteBoolean): RemoteBoolean? {
        unwrapNegation(value)?.let {
            return it
        }
        // Only invert direct comparisons when deterministic; inverting a `rand()`-backed
        // comparison creates a distinct cacheKey and splits CSE into two independent `RAND` draws.
        if (!value.cacheKey.isDeterministic()) return null
        value.floatComparison?.let { cmp ->
            return when (cmp.op) {
                FloatComparisonOp.LT -> cmp.a.isGreaterThanOrEqualTo(cmp.b)
                FloatComparisonOp.LE -> cmp.a.isGreaterThan(cmp.b)
                FloatComparisonOp.GT -> cmp.a.isLessThanOrEqualTo(cmp.b)
                FloatComparisonOp.GE -> cmp.a.isLessThan(cmp.b)
                FloatComparisonOp.EQ -> cmp.a.isNotEqualTo(cmp.b)
                FloatComparisonOp.NE -> cmp.a.isEqualTo(cmp.b)
            }
        }
        value.intComparison?.let { cmp ->
            return when (cmp.op) {
                IntComparisonOp.LT -> cmp.a.isGreaterThanOrEqualTo(cmp.b)
                IntComparisonOp.LE -> cmp.a.isGreaterThan(cmp.b)
                IntComparisonOp.GT -> cmp.a.isLessThanOrEqualTo(cmp.b)
                IntComparisonOp.GE -> cmp.a.isLessThan(cmp.b)
                IntComparisonOp.EQ -> cmp.a.isNotEqualTo(cmp.b)
                IntComparisonOp.NE -> cmp.a.isEqualTo(cmp.b)
            }
        }
        return null
    }

    /** Simplifies `a and b` beyond constant folding, self-idempotence, and direct complements. */
    fun trySimplifyAnd(a: RemoteBoolean, b: RemoteBoolean): RemoteBoolean? {
        // De Morgan: `(!x) and (!y) -> !(x or y)` (saves one `xor 1` operation; requires `{0, 1}`).
        val negA = unwrapCanonicalNegation(a)
        val negB = unwrapCanonicalNegation(b)
        if (negA != null && negB != null) {
            return !(negA or negB)
        }
        // Absorption & complement absorption:
        // `a and (a or x) -> a`, `a and (!a or x) -> a and x`.
        tryAbsorbWithDual(a, b, dualOp = BooleanOperationKey.Or, isAnd = true)?.let {
            return it
        }
        tryAbsorbWithDual(b, a, dualOp = BooleanOperationKey.Or, isAnd = true)?.let {
            return it
        }
        return null
    }

    /** Simplifies `a or b` beyond constant folding, self-idempotence, and direct complements. */
    fun trySimplifyOr(a: RemoteBoolean, b: RemoteBoolean): RemoteBoolean? {
        // De Morgan: `(!x) or (!y) -> !(x and y)` (saves one `xor 1` operation; requires `{0, 1}`).
        val negA = unwrapCanonicalNegation(a)
        val negB = unwrapCanonicalNegation(b)
        if (negA != null && negB != null) {
            return !(negA and negB)
        }
        // Absorption & complement absorption:
        // `a or (a and x) -> a`, `a or (!a and x) -> a or x`.
        tryAbsorbWithDual(a, b, dualOp = BooleanOperationKey.And, isAnd = false)?.let {
            return it
        }
        tryAbsorbWithDual(b, a, dualOp = BooleanOperationKey.And, isAnd = false)?.let {
            return it
        }
        return null
    }

    /** Simplifies `a xor b` beyond constant folding, self-zero, and direct complements. */
    fun trySimplifyXor(a: RemoteBoolean, b: RemoteBoolean): RemoteBoolean? {
        // `(!x) xor (!y) -> x xor y` (saves two `xor 1` operations).
        val negA = unwrapNegation(a)
        val negB = unwrapNegation(b)
        if (negA != null && negB != null) {
            return negA xor negB
        }
        // Cancellation: `(x xor y) xor y -> x`, `x xor (x xor y) -> y`.
        if (b.cacheKey.isDeterministic()) {
            matchBinaryBoolean(a, BooleanOperationKey.Xor)?.let { (x, y) ->
                if (y.cacheKey == b.cacheKey) return x
                if (x.cacheKey == b.cacheKey) return y
            }
        }
        if (a.cacheKey.isDeterministic()) {
            matchBinaryBoolean(b, BooleanOperationKey.Xor)?.let { (x, y) ->
                if (x.cacheKey == a.cacheKey) return y
                if (y.cacheKey == a.cacheKey) return x
            }
        }
        return null
    }

    /** Simplifies `a.isEqualTo(b)` and `a.isNotEqualTo(b)` when both operands are negated. */
    fun trySimplifyEquality(
        a: RemoteBoolean,
        b: RemoteBoolean,
        isNotEqual: Boolean,
    ): RemoteBoolean? {
        val negA = unwrapNegation(a)
        val negB = unwrapNegation(b)
        if (negA != null && negB != null) {
            return if (isNotEqual) negA.isNotEqualTo(negB) else negA.isEqualTo(negB)
        }
        return null
    }

    /**
     * Simplifies `cond.select(ifTrue, ifFalse)` for [RemoteBoolean] branches:
     * - Negated condition arm swap (`(!c).select(t, f) -> c.select(f, t)`) for canonical `c`
     * - Constant-branch reductions (`c ? true : b -> c or b`, `c ? b : false -> c and b`, etc.)
     *   when both `c` and the remaining branch are canonical `{0, 1}` booleans
     * - Condition-in-branch reductions (`c ? c : b -> c or b`, `c ? a : c -> c and a`, etc.) when
     *   both `c` and the remaining branch are canonical `{0, 1}` booleans
     * - Nested same-condition select collapse (`c ? (c ? a : b) : d -> c ? a : d`)
     */
    fun trySimplifySelectBoolean(
        cond: RemoteBoolean,
        ifTrue: RemoteBoolean,
        ifFalse: RemoteBoolean,
    ): RemoteBoolean? {
        unwrapCanonicalNegation(cond)?.let { inner ->
            return inner.select(ifFalse, ifTrue)
        }

        val condCanonical = isCanonicalBoolean(cond)
        if (condCanonical) {
            val ifTrueConst = ifTrue.constantValueOrNull
            val ifFalseConst = ifFalse.constantValueOrNull
            if (ifTrueConst != null && isCanonicalBoolean(ifFalse)) {
                return if (ifTrueConst) cond or ifFalse else (!cond) and ifFalse
            }
            if (ifFalseConst != null && isCanonicalBoolean(ifTrue)) {
                return if (ifFalseConst) (!cond) or ifTrue else cond and ifTrue
            }
        }

        if (cond.cacheKey.isDeterministic()) {
            if (condCanonical) {
                if (cond.cacheKey == ifTrue.cacheKey && isCanonicalBoolean(ifFalse)) {
                    return cond or ifFalse
                }
                if (cond.cacheKey == ifFalse.cacheKey && isCanonicalBoolean(ifTrue)) {
                    return cond and ifTrue
                }
                if (isComplement(cond, ifTrue) && isCanonicalBoolean(ifFalse)) {
                    return (!cond) and ifFalse
                }
                if (isComplement(cond, ifFalse) && isCanonicalBoolean(ifTrue)) {
                    return (!cond) or ifTrue
                }
            }

            // Nested same-condition select collapse: only drop the unreachable inner branch when
            // it is deterministic so non-deterministic draws are never elided.
            val collapsedTrue =
                matchSelectBoolean(ifTrue)
                    ?.takeIf {
                        it.first.cacheKey == cond.cacheKey && it.third.cacheKey.isDeterministic()
                    }
                    ?.second ?: ifTrue
            val collapsedFalse =
                matchSelectBoolean(ifFalse)
                    ?.takeIf {
                        it.first.cacheKey == cond.cacheKey && it.second.cacheKey.isDeterministic()
                    }
                    ?.third ?: ifFalse
            if (collapsedTrue !== ifTrue || collapsedFalse !== ifFalse) {
                return cond.select(collapsedTrue, collapsedFalse)
            }
        }
        return null
    }

    /**
     * Unwraps `b` when [intValue] is `b.toRemoteInt()`, enabling `fromRemoteInt(b.toRemoteInt())`.
     */
    fun tryUnwrapFromRemoteInt(intValue: RemoteInt): RemoteBoolean? {
        val key = intValue.cacheKey
        if (
            key is RemoteOperationCacheKey &&
                key.op == BooleanOperationKey.ToRemoteInt &&
                key.args.size == 1
        ) {
            return (key.args[0] as? BaseRemoteStateCacheKey)?.getState() as? RemoteBoolean
        }
        return null
    }

    private fun tryAbsorbWithDual(
        outer: RemoteBoolean,
        inner: RemoteBoolean,
        dualOp: BooleanOperationKey,
        isAnd: Boolean,
    ): RemoteBoolean? {
        if (!outer.cacheKey.isDeterministic()) return null
        val (x, y) = matchBinaryBoolean(inner, dualOp) ?: return null
        val matched =
            when {
                outer.cacheKey == x.cacheKey -> x
                outer.cacheKey == y.cacheKey -> y
                else -> null
            }
        if (matched != null) {
            return if (inner.cacheKey.isDeterministic()) preferNonMutable(outer, matched) else null
        }
        if (isCanonicalBoolean(outer)) {
            if (isComplement(outer, x) && isCanonicalBoolean(y)) {
                return if (isAnd) outer and y else outer or y
            }
            if (isComplement(outer, y) && isCanonicalBoolean(x)) {
                return if (isAnd) outer and x else outer or x
            }
        }
        return null
    }

    private fun preferNonMutable(a: RemoteBoolean, b: RemoteBoolean): RemoteBoolean =
        if (a is MutableRemoteValue<*> && b !is MutableRemoteValue<*>) b else a

    private fun matchBinaryBoolean(
        value: RemoteBoolean,
        op: BooleanOperationKey,
    ): Pair<RemoteBoolean, RemoteBoolean>? {
        val key = value.cacheKey
        if (key !is RemoteOperationCacheKey || key.op != op || key.args.size != 2) return null
        val a =
            (key.args[0] as? BaseRemoteStateCacheKey)?.getState() as? RemoteBoolean ?: return null
        val b =
            (key.args[1] as? BaseRemoteStateCacheKey)?.getState() as? RemoteBoolean ?: return null
        return a to b
    }

    private fun matchSelectBoolean(
        value: RemoteBoolean
    ): Triple<RemoteBoolean, RemoteBoolean, RemoteBoolean>? {
        val key = value.cacheKey
        if (
            key !is RemoteOperationCacheKey ||
                key.op != BooleanOperationKey.SelectBoolean ||
                key.args.size != 3
        ) {
            return null
        }
        val cond =
            (key.args[0] as? BaseRemoteStateCacheKey)?.getState() as? RemoteBoolean ?: return null
        val ifTrue =
            (key.args[1] as? BaseRemoteStateCacheKey)?.getState() as? RemoteBoolean ?: return null
        val ifFalse =
            (key.args[2] as? BaseRemoteStateCacheKey)?.getState() as? RemoteBoolean ?: return null
        return Triple(cond, ifTrue, ifFalse)
    }

    private fun invertFloatOp(op: FloatComparisonOp): FloatComparisonOp =
        when (op) {
            FloatComparisonOp.LT -> FloatComparisonOp.GE
            FloatComparisonOp.LE -> FloatComparisonOp.GT
            FloatComparisonOp.GT -> FloatComparisonOp.LE
            FloatComparisonOp.GE -> FloatComparisonOp.LT
            FloatComparisonOp.EQ -> FloatComparisonOp.NE
            FloatComparisonOp.NE -> FloatComparisonOp.EQ
        }

    private fun invertIntOp(op: IntComparisonOp): IntComparisonOp =
        when (op) {
            IntComparisonOp.LT -> IntComparisonOp.GE
            IntComparisonOp.LE -> IntComparisonOp.GT
            IntComparisonOp.GT -> IntComparisonOp.LE
            IntComparisonOp.GE -> IntComparisonOp.LT
            IntComparisonOp.EQ -> IntComparisonOp.NE
            IntComparisonOp.NE -> IntComparisonOp.EQ
        }
}
