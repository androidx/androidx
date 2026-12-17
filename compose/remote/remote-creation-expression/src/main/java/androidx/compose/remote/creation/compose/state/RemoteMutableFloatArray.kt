/*
 * Copyright 2025 The Android Open Source Project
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

import androidx.annotation.RestrictTo
import androidx.collection.MutableIntObjectMap
import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.document.RemoteArrayId
import androidx.compose.remote.document.floatArrayOf
import androidx.compose.remote.document.mvf
import androidx.compose.runtime.annotation.RememberInComposition
import kotlin.reflect.KClass

/**
 * Represents a mutable array of floats.
 *
 * @property size The size of the array
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public sealed interface RemoteMutableFloatArray : RemoteValue<List<RemoteFloat>> {
    public val size: Int

    /**
     * Array access operator for [RemoteMutableFloatArray] with an [Int] index. Performs a
     * dereference operation on a remote float array.
     */
    public operator fun get(v: Int): RemoteFloat

    /**
     * Array access operator for [RemoteMutableFloatArray] with a [RemoteInt] index. Performs a
     * dereference operation on a remote float array.
     */
    public operator fun get(v: RemoteInt): RemoteFloat

    public operator fun set(index: Int, v: RemoteFloat)

    public operator fun set(index: RemoteInt, v: RemoteFloat)
}

private enum class MutableFloatArrayOperationKey : RemoteOperation {
    Create {
        override val resultKind: RemoteValueKind
            get() = RemoteValueKind.FLOAT_ARRAY

        override fun toDebugString(args: List<RemoteStateCacheKey>): String =
            "mutableFloatArrayOf(${args.joinToDebugString()})"

        override fun reconstruct(args: List<RemoteValue<*>>): RemoteValue<*> =
            RemoteMutableFloatArray(args.size)
    },
    Get {
        override val precedence: Int
            get() = 100

        override val resultKind: RemoteValueKind
            get() = RemoteValueKind.FLOAT

        override fun toDebugString(args: List<RemoteStateCacheKey>): String =
            args.formatArrayAccess(precedence)

        override fun reconstruct(args: List<RemoteValue<*>>): RemoteValue<*> =
            (args[0] as RemoteMutableFloatArray)[args[1] as RemoteInt]

        override fun canFailOnOperandIndex(operandIndex: Int): Boolean = operandIndex == 1
    },
}

private class RemoteMutableFloatArrayImpl(override val size: Int) :
    BaseRemoteValue<List<RemoteFloat>>(RemoteStateArrayKey(size), isMutable = true),
    RemoteMutableFloatArray {
    override val equalityType: KClass<*>
        get() = RemoteMutableFloatArray::class

    override val valueKind: RemoteValueKind
        get() = RemoteValueKind.FLOAT_ARRAY

    override val constantValueOrNull: List<RemoteFloat>? = null

    private class PendingSet(val index: RemoteInt, val value: RemoteFloat, val generation: Int)

    private val pendingSetList = mutableListOf<PendingSet>()
    private val constantValueCache =
        MutableIntObjectMap<RemoteFloat>().apply {
            val zero = RemoteFloat(0f)
            for (i in 0 until this@RemoteMutableFloatArrayImpl.size) {
                this[i] = zero
            }
        }
    private var generation = 0

    override fun writeToDocument(creationState: RemoteComposeCreationState): Int {
        return creationState.document.addDynamicFloatArray(size.toFloat().mvf).id
    }

    override fun get(v: Int): RemoteFloat = get(RemoteInt(v))

    override fun get(v: RemoteInt): RemoteFloat {
        if (v.hasConstantValue) {
            constantValueCache[v.constantValue]?.let {
                return it
            }
        }

        val currentGeneration = generation
        return RemoteFloat(
            constantValueOrNull = null,
            cacheKey =
                RemoteOperationCacheKey.create(
                    MutableFloatArrayOperationKey.Get,
                    this,
                    v,
                    RemoteConstantCacheKey(currentGeneration),
                ),
        ) { creationState ->
            maybeWritePendingSets(currentGeneration, creationState)

            floatArrayOf(
                creationState.document.addFloatExpression(
                    *arrayForCreationState(creationState),
                    creationState.getFloatId(v),
                    AnimatedFloatExpression.A_DEREF,
                )
            )
        }
    }

    override fun set(index: Int, v: RemoteFloat) {
        constantValueCache[index] = v
        pendingSetList.add(PendingSet(RemoteInt(index), v, generation++))
    }

    override fun set(index: RemoteInt, v: RemoteFloat) {
        if (index.hasConstantValue) {
            constantValueCache[index.constantValue] = v
        } else {
            // We've no idea which index is getting written to, so we have to throw away cached
            // values.
            constantValueCache.clear()
        }
        pendingSetList.add(PendingSet(index, v, generation++))
    }

    private fun maybeWritePendingSets(upTo: Int, creationState: RemoteComposeCreationState) {
        val iterator = pendingSetList.iterator()
        while (iterator.hasNext()) {
            val element = iterator.next()
            if (element.generation <= upTo) {
                iterator.remove()
                creationState.document.setArrayValue(
                    RemoteArrayId(getId(creationState)),
                    creationState.getMaybeVariableFloat(element.index),
                    creationState.getMaybeVariableFloat(element.value),
                )
            }
        }
    }

    private fun arrayForCreationState(creationState: RemoteComposeCreationState): FloatArray {
        return creationState.getOrPutFloatArray(cacheKey) {
            floatArrayOf(getFloatId(creationState))
        }
    }
}

/** Constructs a [RemoteMutableFloatArray] with [size] elements which are initialized to 0 */
@RememberInComposition
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteMutableFloatArray(size: Int): RemoteMutableFloatArray =
    RemoteMutableFloatArrayImpl(size)
