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

package androidx.camera.camera2.pipe

import androidx.annotation.RestrictTo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * A pool of accounted memory, which supports acquiring and releasing a memory chunk. The current
 * capacity can be queried using the [capacityFlow]. It also accounts for evictable memory, i.e. a
 * memory block that can be released safely when needed without affecting any external resource in
 * use.
 */
@JvmDefaultWithCompatibility
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface MemoryEstimator {
    /** Maximum capacity in bytes. This is the value that the estimator is initialized with. */
    public val maxCapacity: Long

    /** Flow of the total memory usage (non-evictable + evictable) in bytes. */
    public val memoryUsage: StateFlow<Long>

    /**
     * Flow of immediate available capacity (`maxCapacity - memoryUsage`), excluding evictable
     * memory.
     */
    public val capacityFlow: Flow<Long>

    /** Flow of total evictable memory usage in bytes. */
    public val evictableMemory: StateFlow<Long>

    /**
     * Flow of available memory in bytes, including memory currently held by evictable allocations
     * (`maxCapacity - (memoryUsage - evictableMemory)`, clamped at [maxCapacity]). Acquiring or
     * releasing evictable memory via [incrementUsage] / [decrementUsage] with `evictable = true`
     * does not emit on this flow.
     */
    public val availableMemoryFlow: Flow<Long>

    /**
     * The total available memory in bytes at this point in time, including evictable memory
     * (clamped at [maxCapacity]; may be negative when non-evictable usage exceeds [maxCapacity]).
     */
    public val availableMemory: Long

    /**
     * Acquires a resource of [size] bytes, irrespective of the available capacity. This can cause
     * the immediate capacity to temporarily go negative.
     *
     * When [evictable] is `true`, both [memoryUsage] and [evictableMemory] increase by [size],
     * leaving [availableMemory] unchanged and avoiding emissions on [availableMemoryFlow].
     */
    public fun incrementUsage(size: Long, evictable: Boolean = false)

    /**
     * Releases a resource of [size] bytes back to the pool.
     *
     * When [evictable] is `true`, both [memoryUsage] and [evictableMemory] decrease by [size],
     * leaving [availableMemory] unchanged and avoiding emissions on [availableMemoryFlow].
     */
    public fun decrementUsage(size: Long, evictable: Boolean = false)

    /**
     * Reclassifies [size] bytes of already-accounted non-evictable usage as evictable.
     * [evictableMemory] and [availableMemory] increase by [size], while [memoryUsage] is unchanged.
     */
    public fun markEvictable(size: Long)

    /**
     * Reclassifies [size] bytes of already-accounted evictable usage as non-evictable.
     * [evictableMemory] and [availableMemory] decrease by [size], while [memoryUsage] is unchanged.
     */
    public fun markNonEvictable(size: Long)

    /**
     * Checks if the current capacity is large enough for an immediate allocation of a given size.
     * Note that this doesn't factor in evictable memory, since this meant to decide if memory is
     * available right away, without any other process cleaning up the evictable memory.
     */
    public fun canAllocateNow(size: Long): Boolean

    public companion object {
        @JvmStatic
        /**
         * Create an instance of [MemoryEstimator] with a given totalCapacity bound. The default is
         * unbounded.
         */
        public fun create(initialCapacity: Long = Long.MAX_VALUE): MemoryEstimator =
            MemoryEstimatorImpl(initialCapacity)
    }
}

internal class MemoryEstimatorImpl(override val maxCapacity: Long) : MemoryEstimator {
    private val _usage = MutableStateFlow(0L)
    override val memoryUsage: StateFlow<Long> = _usage.asStateFlow()

    override val capacityFlow: Flow<Long> = _usage.map { usage -> maxCapacity - usage }

    private val _evictable = MutableStateFlow(0L)
    override val evictableMemory: StateFlow<Long> = _evictable.asStateFlow()

    // Tracks non-evictable memory usage (usage - evictable) directly so evictable allocations and
    // releases do not emit on availableMemoryFlow.
    private val _nonEvictableUsage = MutableStateFlow(0L)

    override val availableMemoryFlow: Flow<Long> =
        _nonEvictableUsage.map(::availableMemoryFromNonEvictable).distinctUntilChanged()

    override val availableMemory: Long
        get() = availableMemoryFromNonEvictable(_nonEvictableUsage.value)

    private fun availableMemoryFromNonEvictable(nonEvictableUsage: Long): Long =
        if (nonEvictableUsage <= 0L) {
            maxCapacity
        } else {
            maxCapacity - nonEvictableUsage
        }

    override fun incrementUsage(size: Long, evictable: Boolean) {
        if (size == 0L) return
        _usage.update { current -> current + size }
        if (evictable) {
            _evictable.update { current -> current + size }
        } else {
            _nonEvictableUsage.update { current -> current + size }
        }
    }

    override fun decrementUsage(size: Long, evictable: Boolean) {
        if (size == 0L) return
        if (evictable) {
            _evictable.update { current -> current - size }
            _usage.update { current -> current - size }
        } else {
            _usage.update { current -> current - size }
            _nonEvictableUsage.update { current -> current - size }
        }
    }

    override fun markEvictable(size: Long) {
        if (size == 0L) return
        _evictable.update { current -> current + size }
        _nonEvictableUsage.update { current -> current - size }
    }

    override fun markNonEvictable(size: Long) {
        if (size == 0L) return
        _evictable.update { current -> current - size }
        _nonEvictableUsage.update { current -> current + size }
    }

    override fun canAllocateNow(size: Long): Boolean {
        return (maxCapacity - _usage.value) >= size
    }
}
