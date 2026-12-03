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
 * Creation-time algebraic peephole rewrites and safe in-place lowering predicates for
 * [RemoteMatrix3x3].
 *
 * Preserves [androidx.compose.remote.core.operations.utilities.MatrixOperations] and
 * [androidx.compose.remote.core.operations.utilities.Matrix] semantics:
 * - Never fuses `scaleX * scaleY` into `OP_SCALE2` (which zeroes the Z diagonal in `Matrix.java`).
 * - Only elides `IDENTITY ... MUL` when the RHS is a single post-multiplying op (`ROTATE`,
 *   `TRANSLATE_X`, `TRANSLATE_Y`, or `TRANSLATE_XY`), never for `SCALE_X`/`SCALE_Y` (which call
 *   `setScale` overwriting the diagonal) or `ROTATION_AROUND` (which pre-multiplies).
 */
internal object MatrixPeepholes {

    /**
     * Attempts to fuse `left * right` when both transforms commute on the same axis/pivot, or when
     * `left` is a product `prefix * tail` whose `tail` fuses with `right`.
     */
    fun tryFuseTimes(left: RemoteMatrix3x3, right: RemoteMatrix3x3): RemoteMatrix3x3? {
        tryFuseCompatibleTransforms(left, right)?.let {
            return it
        }
        val leftKey = left.cacheKey
        if (
            leftKey is RemoteOperationCacheKey &&
                leftKey.op == MatrixOperationKey.MUL &&
                leftKey.args.size == 2
        ) {
            val prefix =
                (leftKey.args[0] as? BaseRemoteStateCacheKey)?.getState() as? RemoteMatrix3x3
            val tail = (leftKey.args[1] as? BaseRemoteStateCacheKey)?.getState() as? RemoteMatrix3x3
            if (prefix != null && tail != null) {
                tryFuseCompatibleTransforms(tail, right)?.let { fused ->
                    return prefix * fused
                }
            }
        }
        return null
    }

    /**
     * Returns `true` when [other] can be appended directly onto an existing matrix RPN stream
     * without pushing `IDENTITY ... MUL` (safe only for ops that post-multiply in place in
     * `MatrixOperations.eval` with finite deterministic arguments).
     */
    fun canPostMultiplyInPlace(other: RemoteMatrix3x3): Boolean {
        val key = other.cacheKey as? RemoteOperationCacheKey ?: return false
        val op = key.op as? MatrixOperationKey ?: return false
        val isPostMulOp =
            op == MatrixOperationKey.ROTATE ||
                op == MatrixOperationKey.TRANSLATE_X ||
                op == MatrixOperationKey.TRANSLATE_Y ||
                op == MatrixOperationKey.TRANSLATE_XY
        if (!isPostMulOp) return false
        for (i in key.args.indices) {
            val arg = floatArg(key, i) ?: return false
            if (!FloatAlgebra.isSafeToCancel(arg)) return false
        }
        return true
    }

    private fun tryFuseCompatibleTransforms(
        left: RemoteMatrix3x3,
        right: RemoteMatrix3x3,
    ): RemoteMatrix3x3? {
        val lKey = left.cacheKey as? RemoteOperationCacheKey ?: return null
        val rKey = right.cacheKey as? RemoteOperationCacheKey ?: return null
        val lOp = lKey.op as? MatrixOperationKey ?: return null
        val rOp = rKey.op as? MatrixOperationKey ?: return null

        return when {
            lOp == MatrixOperationKey.TRANSLATE_X && rOp == MatrixOperationKey.TRANSLATE_X -> {
                val x1 = floatArg(lKey, 0) ?: return null
                val x2 = floatArg(rKey, 0) ?: return null
                val sum = safeAdd(x1, x2) ?: return null
                RemoteMatrix3x3.createTranslateX(sum)
            }
            lOp == MatrixOperationKey.TRANSLATE_Y && rOp == MatrixOperationKey.TRANSLATE_Y -> {
                val y1 = floatArg(lKey, 0) ?: return null
                val y2 = floatArg(rKey, 0) ?: return null
                val sum = safeAdd(y1, y2) ?: return null
                RemoteMatrix3x3.createTranslateY(sum)
            }
            lOp == MatrixOperationKey.TRANSLATE_X && rOp == MatrixOperationKey.TRANSLATE_Y -> {
                val x = floatArg(lKey, 0) ?: return null
                val y = floatArg(rKey, 0) ?: return null
                if (!FloatAlgebra.isSafeToCancel(x) || !FloatAlgebra.isSafeToCancel(y)) return null
                RemoteMatrix3x3.createTranslateXy(x, y)
            }
            lOp == MatrixOperationKey.TRANSLATE_Y && rOp == MatrixOperationKey.TRANSLATE_X -> {
                val y = floatArg(lKey, 0) ?: return null
                val x = floatArg(rKey, 0) ?: return null
                if (!FloatAlgebra.isSafeToCancel(x) || !FloatAlgebra.isSafeToCancel(y)) return null
                RemoteMatrix3x3.createTranslateXy(x, y)
            }
            lOp == MatrixOperationKey.TRANSLATE_XY && rOp == MatrixOperationKey.TRANSLATE_XY -> {
                val x1 = floatArg(lKey, 0) ?: return null
                val y1 = floatArg(lKey, 1) ?: return null
                val x2 = floatArg(rKey, 0) ?: return null
                val y2 = floatArg(rKey, 1) ?: return null
                val sumX = safeAdd(x1, x2) ?: return null
                val sumY = safeAdd(y1, y2) ?: return null
                RemoteMatrix3x3.createTranslateXy(sumX, sumY)
            }
            lOp == MatrixOperationKey.TRANSLATE_XY && rOp == MatrixOperationKey.TRANSLATE_X -> {
                val x1 = floatArg(lKey, 0) ?: return null
                val y1 = floatArg(lKey, 1) ?: return null
                val x2 = floatArg(rKey, 0) ?: return null
                if (!FloatAlgebra.isSafeToCancel(y1)) return null
                val sumX = safeAdd(x1, x2) ?: return null
                RemoteMatrix3x3.createTranslateXy(sumX, y1)
            }
            lOp == MatrixOperationKey.TRANSLATE_X && rOp == MatrixOperationKey.TRANSLATE_XY -> {
                val x1 = floatArg(lKey, 0) ?: return null
                val x2 = floatArg(rKey, 0) ?: return null
                val y2 = floatArg(rKey, 1) ?: return null
                if (!FloatAlgebra.isSafeToCancel(y2)) return null
                val sumX = safeAdd(x1, x2) ?: return null
                RemoteMatrix3x3.createTranslateXy(sumX, y2)
            }
            lOp == MatrixOperationKey.TRANSLATE_XY && rOp == MatrixOperationKey.TRANSLATE_Y -> {
                val x1 = floatArg(lKey, 0) ?: return null
                val y1 = floatArg(lKey, 1) ?: return null
                val y2 = floatArg(rKey, 0) ?: return null
                if (!FloatAlgebra.isSafeToCancel(x1)) return null
                val sumY = safeAdd(y1, y2) ?: return null
                RemoteMatrix3x3.createTranslateXy(x1, sumY)
            }
            lOp == MatrixOperationKey.TRANSLATE_Y && rOp == MatrixOperationKey.TRANSLATE_XY -> {
                val y1 = floatArg(lKey, 0) ?: return null
                val x2 = floatArg(rKey, 0) ?: return null
                val y2 = floatArg(rKey, 1) ?: return null
                if (!FloatAlgebra.isSafeToCancel(x2)) return null
                val sumY = safeAdd(y1, y2) ?: return null
                RemoteMatrix3x3.createTranslateXy(x2, sumY)
            }
            lOp == MatrixOperationKey.ROTATE && rOp == MatrixOperationKey.ROTATE -> {
                val a1 = floatArg(lKey, 0) ?: return null
                val a2 = floatArg(rKey, 0) ?: return null
                val sumA = safeAdd(a1, a2) ?: return null
                RemoteMatrix3x3.createRotate(sumA)
            }
            lOp == MatrixOperationKey.ROTATION_AROUND &&
                rOp == MatrixOperationKey.ROTATION_AROUND -> {
                val a1 = floatArg(lKey, 0) ?: return null
                val cx1 = floatArg(lKey, 1) ?: return null
                val cy1 = floatArg(lKey, 2) ?: return null
                val a2 = floatArg(rKey, 0) ?: return null
                val cx2 = floatArg(rKey, 1) ?: return null
                val cy2 = floatArg(rKey, 2) ?: return null
                if (
                    cx1.cacheKey == cx2.cacheKey &&
                        cy1.cacheKey == cy2.cacheKey &&
                        FloatAlgebra.isSafeToCancel(cx1) &&
                        FloatAlgebra.isSafeToCancel(cy1)
                ) {
                    val sumA = safeAdd(a1, a2) ?: return null
                    RemoteMatrix3x3.createRotationAround(sumA, cx1, cy1)
                } else {
                    null
                }
            }
            lOp == MatrixOperationKey.SCALE_X && rOp == MatrixOperationKey.SCALE_X -> {
                val s1 = floatArg(lKey, 0) ?: return null
                val s2 = floatArg(rKey, 0) ?: return null
                val prod = safeMul(s1, s2) ?: return null
                RemoteMatrix3x3.createScaleX(prod)
            }
            lOp == MatrixOperationKey.SCALE_Y && rOp == MatrixOperationKey.SCALE_Y -> {
                val s1 = floatArg(lKey, 0) ?: return null
                val s2 = floatArg(rKey, 0) ?: return null
                val prod = safeMul(s1, s2) ?: return null
                RemoteMatrix3x3.createScaleY(prod)
            }
            else -> null
        }
    }

    private fun safeAdd(a: RemoteFloat, b: RemoteFloat): RemoteFloat? {
        if (!FloatAlgebra.isSafeToCancel(a) || !FloatAlgebra.isSafeToCancel(b)) return null
        val c1 = a.constantValueOrNull
        val c2 = b.constantValueOrNull
        if (c1 != null && c2 != null && !(c1 + c2).isFinite()) return null
        return a + b
    }

    private fun safeMul(a: RemoteFloat, b: RemoteFloat): RemoteFloat? {
        if (!FloatAlgebra.isSafeToCancel(a) || !FloatAlgebra.isSafeToCancel(b)) return null
        val c1 = a.constantValueOrNull
        val c2 = b.constantValueOrNull
        if (c1 != null && c2 != null) {
            val prod = c1 * c2
            if (
                !prod.isFinite() ||
                    (c1 != 0f && c2 != 0f && kotlin.math.abs(prod) < java.lang.Float.MIN_NORMAL)
            ) {
                return null
            }
        }
        return a * b
    }

    private fun floatArg(key: RemoteOperationCacheKey, index: Int): RemoteFloat? =
        key.args.getOrNull(index)?.getOrCreateValueOrNull() as? RemoteFloat
}
