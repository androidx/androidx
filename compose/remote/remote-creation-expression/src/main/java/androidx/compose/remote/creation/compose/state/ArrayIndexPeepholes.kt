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
 * Peephole helpers for indexing constant-backed remote arrays ([RemoteFloatArray],
 * [RemoteIntArray], [RemoteStringArray]) with boolean or constant-branch select indices.
 *
 * Turning `array[flag.toRemoteInt()]` or `array[cond.select(i, j)]` into a direct `select`
 * eliminates an array allocation and runtime `A_DEREF`/`idLookup`/`textLookup` indirection.
 */
internal object ArrayIndexPeepholes {

    /**
     * Simplifies indexing [elements] by [index] when [index] is a `RemoteBoolean.toRemoteInt()` (0
     * or 1) or a constant-branch [RemoteIntSelect] whose branch indices are both in bounds.
     */
    inline fun <T : RemoteValue<*>> trySimplifyIntIndex(
        elements: List<T>,
        index: RemoteInt,
        selectWithBool: (RemoteBoolean, T, T) -> T?,
        selectWithCondition: (SelectIntCondition.IntComparison, T, T) -> T? = { _, _, _ -> null },
    ): T? {
        // `array[flag.toRemoteInt()]` -> `flag.select(array[1], array[0])` when `flag` is
        // guaranteed canonical (`{0, 1}`), avoiding silent mis-indexing on arbitrary
        // `RemoteBoolean.fromRemoteInt` / `createForId` values.
        if (elements.size >= 2) {
            BooleanPeepholes.tryUnwrapFromRemoteInt(index)
                ?.takeIf { BooleanPeepholes.isCanonicalBoolean(it) }
                ?.let { bool ->
                    if (
                        elements[1].cacheKey != elements[0].cacheKey ||
                            bool.cacheKey.isDeterministic()
                    ) {
                        selectWithBool(bool, elements[1], elements[0])?.let {
                            return it
                        }
                    }
                }
        }
        // `array[cond.select(i, j)]` -> `cond.select(array[i], array[j])` when both in bounds
        if (index is RemoteIntSelect && index.hasConstantBranches) {
            val tIdx = index.ifTrue.constantValueOrNull!!
            val fIdx = index.ifFalse.constantValueOrNull!!
            if (tIdx in elements.indices && fIdx in elements.indices) {
                val ifTrueVal = elements[tIdx]
                val ifFalseVal = elements[fIdx]
                val cond = index.condition
                if (ifTrueVal.cacheKey == ifFalseVal.cacheKey && !cond.isDeterministic()) {
                    return null
                }
                return when (cond) {
                    is SelectIntCondition.BooleanCondition ->
                        selectWithBool(cond.bool, ifTrueVal, ifFalseVal)
                    is SelectIntCondition.IntComparison ->
                        selectWithCondition(cond, ifTrueVal, ifFalseVal)
                }
            }
        }
        return null
    }

    /**
     * Simplifies indexing [elements] by a [RemoteFloat] [index] when [index] is a constant-branch
     * [RemoteFloatSelect] whose truncated branch indices are both in bounds.
     */
    inline fun <T : RemoteValue<*>> trySimplifyFloatIndex(
        elements: List<T>,
        index: RemoteFloat,
        selectWithBool: (RemoteBoolean, T, T) -> T?,
        selectWithCondition: (SelectFloatCondition.FloatComparison, T, T) -> T? = { _, _, _ ->
            null
        },
    ): T? {
        if (index is RemoteFloatSelect && index.hasConstantBranches) {
            val tIdx = index.ifTrue.constantValueOrNull!!.toInt()
            val fIdx = index.ifFalse.constantValueOrNull!!.toInt()
            if (tIdx in elements.indices && fIdx in elements.indices) {
                val ifTrueVal = elements[tIdx]
                val ifFalseVal = elements[fIdx]
                val cond = index.condition
                if (ifTrueVal.cacheKey == ifFalseVal.cacheKey && !cond.isDeterministic()) {
                    return null
                }
                return when (cond) {
                    is SelectFloatCondition.BooleanCondition ->
                        selectWithBool(cond.bool, ifTrueVal, ifFalseVal)
                    is SelectFloatCondition.FloatComparison ->
                        selectWithCondition(cond, ifTrueVal, ifFalseVal)
                }
            }
        }
        return null
    }
}
