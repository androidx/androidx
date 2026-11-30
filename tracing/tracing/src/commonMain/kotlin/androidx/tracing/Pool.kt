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

package androidx.tracing

internal const val POOL_BLOCK_BIT_COUNT: Int = 3

/** Size of each block in [BlockQueue] is 2 ^ 3 (8) elements. */
internal const val POOL_BLOCK_CAPACITY: Int = 1.shl(bitCount = POOL_BLOCK_BIT_COUNT)

/**
 * Fixed-capacity array block used by [BlockQueue] to avoid reallocating and copying existing pooled
 * object references when a [Pool] dynamically grows.
 */
internal class PoolBlock {
    @JvmField internal val array: Array<Any?> = arrayOfNulls(size = POOL_BLOCK_CAPACITY)

    @JvmField internal var bIdx: Int = 0

    @Suppress("NOTHING_TO_INLINE")
    internal inline fun <T> addLast(value: T) {
        array[bIdx] = value
        bIdx += 1
    }

    @Suppress("NOTHING_TO_INLINE")
    internal inline fun <T> removeLast(): T {
        bIdx -= 1
        @Suppress("UNCHECKED_CAST") val element = array[bIdx] as T
        array[bIdx] = null
        return element
    }
}

/**
 * A block chained queue that stores pooled scrap instances using [PoolBlock]s.
 *
 * Individual instances are **not** thread-safe and must be externally synchronized by [Pool.lock].
 */
internal class BlockQueue<T : Any>(initialCapacity: Int) {
    @JvmField internal val initialCapacity: Int = initialCapacity.coerceAtLeast(1)

    @JvmField
    internal val initialBlkCount: Int =
        (this.initialCapacity + POOL_BLOCK_CAPACITY - 1).ushr(bitCount = POOL_BLOCK_BIT_COUNT)

    @JvmField
    internal var blkArray: Array<PoolBlock> = Array(size = initialBlkCount) { PoolBlock() }

    @JvmField internal var size: Int = 0

    @JvmField internal var blkIndex: Int = 0

    @JvmField internal var currentBlk: PoolBlock = blkArray[0]

    @Suppress("NOTHING_TO_INLINE")
    internal inline fun addLast(value: T) {
        val current = currentBlk
        if (current.bIdx < POOL_BLOCK_CAPACITY) {
            current.addLast(value)
        } else {
            addLastSlowPath(value)
        }
        size += 1
    }

    private fun addLastSlowPath(value: T) {
        val nextBlkIndex = blkIndex + 1
        val next: PoolBlock =
            if (nextBlkIndex < blkArray.size) {
                blkArray[nextBlkIndex]
            } else {
                val oldSize = blkArray.size
                val oldBlkArray = blkArray
                val newBlkArray =
                    Array(size = oldSize * 2) { i ->
                        if (i < oldSize) oldBlkArray[i] else PoolBlock()
                    }
                blkArray = newBlkArray
                newBlkArray[nextBlkIndex]
            }
        blkIndex = nextBlkIndex
        next.addLast(value)
        currentBlk = next
    }

    @Suppress("NOTHING_TO_INLINE")
    internal inline fun removeLastOrNull(): T? {
        val current = currentBlk
        if (current.bIdx > 0) {
            size -= 1
            return current.removeLast()
        }
        return removeLastSlowPath()
    }

    private fun removeLastSlowPath(): T? {
        if (blkIndex > 0) {
            val prevBlkIndex = blkIndex - 1
            blkIndex = prevBlkIndex
            val prev = blkArray[prevBlkIndex]
            currentBlk = prev
            size -= 1
            return prev.removeLast()
        }
        return null
    }
}

/**
 * An Object pool that keeps track of scrap objects in a dynamically resizable [BlockQueue].
 *
 * The pool pre-allocates [initialSize] instances eagerly and, if [obtain] repeatedly falls back to
 * [factory] (at least `currentMax` times), doubles its retention capacity up to [maxSize] so
 * sustained high-throughput tracks converge to zero steady-state allocations without
 * over-allocating cold or low-rate tracks.
 *
 * @param initialSize represents the initial warm reserve size of the Object pool (must be > 0).
 * @param maxSize represents the maximum capacity the Object pool may dynamically grow to.
 * @param isDebug enables tracking of outstanding checked-out poolables for testing.
 * @param factory is a function that can be used to create the instances of the Object for the pool.
 * @param T represents an object that can be re-used.
 */
internal class Pool<T : Any>(
    @JvmField internal val initialSize: Int,
    @JvmField internal val maxSize: Int = initialSize,
    @JvmField internal val isDebug: Boolean,
    @JvmField internal val factory: (owner: Pool<T>) -> T,
) {
    @JvmField internal var currentMax: Int = initialSize

    @JvmField internal var allocationsSinceResize: Int = 0

    @JvmField internal var counter: Long = 0L

    // Using a dedicated lock on the Pool here. That is safer than holding on to the Track `lock`
    // because `driver` offers a single flush() API which drains all the track packets. So if you
    // end up re-using the track lock then you can potentially deadlock the `TraceSink` which holds
    // a consumer control lock at its low watermark when it starts to drain packets.
    @JvmField internal val lock = Any()

    private val scrapPool: BlockQueue<T> = BlockQueue(initialCapacity = initialSize)

    init {
        // Eagerly create the initial warm reserve objects for the pool
        repeat(initialSize) { scrapPool.addLast(factory(this)) }
    }

    /** Obtain an instance of the object from the pool if possible. */
    internal fun obtain(): T {
        return synchronized(lock) {
            // Fallback to allocations when the scrap pool is empty.
            // It's not safe to drop trace packets the way given we might drop the packet which
            // represents ending the trace section. This will result in unmatched begin and ends.
            val element = scrapPool.removeLastOrNull() ?: factory(this).also { onAllocated() }
            if (isDebug) {
                counter += 1L
            }
            element
        }
    }

    private fun onAllocated() {
        if (currentMax < maxSize) {
            allocationsSinceResize += 1
            if (allocationsSinceResize >= currentMax) {
                currentMax = (currentMax * 2).coerceAtMost(maxSize)
                allocationsSinceResize = 0
            }
        }
    }

    internal fun release(element: T) {
        synchronized(lock) {
            if (isDebug) {
                counter -= 1L
            }
            if (scrapPool.size < currentMax) {
                scrapPool.addLast(element)
            }
        }
    }

    internal fun count(): Long {
        return synchronized(lock) { counter }
    }

    internal fun scrapCount(): Int {
        return synchronized(lock) { scrapPool.size }
    }

    internal fun currentCapacity(): Int {
        return synchronized(lock) { currentMax }
    }
}
