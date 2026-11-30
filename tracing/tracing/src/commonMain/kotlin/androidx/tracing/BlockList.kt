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

package androidx.tracing

import androidx.annotation.RestrictTo

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public const val BLOCK_LIST_BIT_COUNT: Int = 3

/** Capacity of each block in [BlockList] is 2 ^ 3 (8) elements. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public const val BLOCK_LIST_CAPACITY: Int = 1.shl(bitCount = BLOCK_LIST_BIT_COUNT)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public const val BLOCK_LIST_INDEX_MASK: Int = BLOCK_LIST_CAPACITY - 1

/**
 * A block-backed random-access [List] optimized for pooled mutable event data, growing via
 * fixed-capacity blocks without copying existing element references and shrinking back to
 * [initialBlockCount] on [reset].
 *
 * Individual instances are **not** thread-safe.
 *
 * @param initialBlockCount the number of blocks initially allocated and retained across [reset]
 *   calls (coerced to at least `1`).
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class BlockList<T : Any>(initialBlockCount: Int = 1) : AbstractList<T>(), RandomAccess {
    @PublishedApi @JvmField internal val initialBlockCount: Int = initialBlockCount.coerceAtLeast(1)

    @field:Suppress("MutableBareField") // public / mutable to minimize overhead
    @PublishedApi
    @JvmField
    internal var blkArray: Array<Array<Any?>> =
        Array(size = this.initialBlockCount) { arrayOfNulls(size = BLOCK_LIST_CAPACITY) }

    @field:Suppress("MutableBareField") // public / mutable to minimize overhead
    @PublishedApi
    @JvmField
    internal var currentSize: Int = 0

    /** The number of active elements in this [BlockList]. */
    public override val size: Int
        get() = currentSize

    /** Returns the element at the specified [index]. */
    public override fun get(index: Int): T {
        if (index < 0 || index >= currentSize) {
            throwIndexOutOfBounds(index)
        }
        val blockIndex = index.ushr(bitCount = BLOCK_LIST_BIT_COUNT)
        val elementIndex = index and BLOCK_LIST_INDEX_MASK
        @Suppress("UNCHECKED_CAST")
        return blkArray[blockIndex][elementIndex] as T
    }

    /** Replaces the element at the specified [index] with [value]. */
    public operator fun set(index: Int, value: T) {
        if (index < 0 || index >= currentSize) {
            throwIndexOutOfBounds(index)
        }
        val blockIndex = index.ushr(bitCount = BLOCK_LIST_BIT_COUNT)
        val elementIndex = index and BLOCK_LIST_INDEX_MASK
        blkArray[blockIndex][elementIndex] = value
    }

    /** Appends [value] to the end of this [BlockList], growing backing blocks if necessary. */
    public fun add(value: T) {
        val index = currentSize
        val blockIndex = index.ushr(bitCount = BLOCK_LIST_BIT_COUNT)
        val elementIndex = index and BLOCK_LIST_INDEX_MASK
        val block = if (blockIndex < blkArray.size) blkArray[blockIndex] else growBlocks(blockIndex)
        block[elementIndex] = value
        currentSize = index + 1
    }

    /**
     * Advances the list by one slot and returns either the pre-allocated element at that slot or a
     * new instance created by [factory].
     */
    public inline fun next(factory: () -> T): T {
        val index = currentSize
        val blockIndex = index.ushr(bitCount = BLOCK_LIST_BIT_COUNT)
        val elementIndex = index and BLOCK_LIST_INDEX_MASK
        val block = if (blockIndex < blkArray.size) blkArray[blockIndex] else growBlocks(blockIndex)
        val existing = block[elementIndex]
        val element =
            if (existing != null) {
                @Suppress("UNCHECKED_CAST")
                existing as T
            } else {
                val created = factory()
                block[elementIndex] = created
                created
            }
        currentSize = index + 1
        return element
    }

    /** Performs [action] on each active element in order without allocating an iterator. */
    public inline fun forEach(action: (T) -> Unit) {
        var remaining = currentSize
        var b = 0
        while (remaining > 0) {
            val block = blkArray[b]
            val count = if (remaining < BLOCK_LIST_CAPACITY) remaining else BLOCK_LIST_CAPACITY
            for (i in 0 until count) {
                @Suppress("UNCHECKED_CAST") action(block[i] as T)
            }
            remaining -= count
            b += 1
        }
    }

    /**
     * Clears all active references in this [BlockList], resets [size] to `0`, and shrinks excess
     * backing blocks back to [initialBlockCount].
     */
    public fun reset() {
        var remaining = currentSize
        if (remaining > 0) {
            var b = 0
            while (remaining > 0) {
                val block = blkArray[b]
                val count = if (remaining < BLOCK_LIST_CAPACITY) remaining else BLOCK_LIST_CAPACITY
                for (i in 0 until count) {
                    block[i] = null
                }
                remaining -= count
                b += 1
            }
            currentSize = 0
            if (blkArray.size > initialBlockCount) {
                shrinkBlocks()
            }
        }
    }

    /**
     * Resets all active pooled elements using [onReset] while keeping those object shells in the
     * retained initial blocks for reuse, resets [size] to `0`, and shrinks excess backing blocks
     * back to [initialBlockCount].
     */
    public inline fun reset(onReset: (T) -> Unit) {
        var remaining = currentSize
        if (remaining > 0) {
            var b = 0
            while (remaining > 0) {
                val block = blkArray[b]
                val count = if (remaining < BLOCK_LIST_CAPACITY) remaining else BLOCK_LIST_CAPACITY
                for (i in 0 until count) {
                    @Suppress("UNCHECKED_CAST") onReset(block[i] as T)
                }
                remaining -= count
                b += 1
            }
            currentSize = 0
            if (blkArray.size > initialBlockCount) {
                shrinkBlocks()
            }
        }
    }

    @PublishedApi
    internal fun growBlocks(requiredBlockIndex: Int): Array<Any?> {
        val oldSize = blkArray.size
        var newSize = oldSize * 2
        while (newSize <= requiredBlockIndex) {
            newSize *= 2
        }
        val oldBlkArray = blkArray
        val newBlkArray =
            Array(size = newSize) { i ->
                if (i < oldSize) oldBlkArray[i] else arrayOfNulls(size = BLOCK_LIST_CAPACITY)
            }
        blkArray = newBlkArray
        return newBlkArray[requiredBlockIndex]
    }

    @PublishedApi
    internal fun shrinkBlocks() {
        val oldBlkArray = blkArray
        blkArray = Array(size = initialBlockCount) { i -> oldBlkArray[i] }
    }

    @PublishedApi
    internal fun throwIndexOutOfBounds(index: Int): Nothing {
        throw IndexOutOfBoundsException("index: $index, size: $currentSize")
    }
}
