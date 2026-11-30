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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class PoolTest {

    @Test
    internal fun testBlockQueueLifoAndMultiBlockGrowth() {
        val queue = BlockQueue<Int>(initialCapacity = 2)
        assertEquals(1, queue.blkArray.size)
        assertEquals(0, queue.size)
        assertNull(queue.removeLastOrNull())

        // Push across multiple PoolBlocks (POOL_BLOCK_CAPACITY = 8 -> 40 items = 5 blocks)
        val totalItems = POOL_BLOCK_CAPACITY * 5
        for (i in 0 until totalItems) {
            queue.addLast(i)
            assertEquals(i + 1, queue.size)
        }

        // Ping-pong right across a block boundary (8 <-> 9) to verify zero thrashing / corruption
        val top = queue.removeLastOrNull()
        assertEquals(totalItems - 1, top)
        queue.addLast(totalItems - 1)
        assertEquals(totalItems, queue.size)

        // Verify strict LIFO order all the way down to empty
        for (i in (totalItems - 1) downTo 0) {
            assertEquals(i, queue.removeLastOrNull())
            assertEquals(i, queue.size)
        }
        assertNull(queue.removeLastOrNull())

        // Verify popped slots were nulled out in every PoolBlock to prevent retaining references
        for (block in queue.blkArray) {
            assertEquals(0, block.bIdx)
            for (slot in block.array) {
                assertNull(slot)
            }
        }
    }

    @Test
    internal fun testFixedPoolDoesNotExceedMaxSize() {
        var factoryCalls = 0
        val pool = Pool(initialSize = 4, isDebug = true) { Any().also { factoryCalls += 1 } }
        assertEquals(4, factoryCalls)
        assertEquals(4, pool.currentCapacity())
        assertEquals(4, pool.scrapCount())

        val checkedOut = MutableList(10) { pool.obtain() }
        assertEquals(10, factoryCalls)
        assertEquals(10L, pool.count())
        assertEquals(4, pool.currentCapacity())

        checkedOut.forEach { pool.release(it) }
        assertEquals(0L, pool.count())
        assertEquals(4, pool.scrapCount())
    }

    @Test
    internal fun testDynamicPoolThresholdedGrowthAndCap() {
        var factoryCalls = 0
        val pool =
            Pool(initialSize = 4, maxSize = 16, isDebug = true) {
                Any().also { factoryCalls += 1 }
            }
        // Eagerly allocates initialSize = 4
        assertEquals(4, factoryCalls)
        assertEquals(4, pool.currentCapacity())
        assertEquals(4, pool.scrapCount())

        // 3 misses (< threshold of 4): capacity must remain at 4 (transient spike ignored)
        repeat(3) {
            val items = MutableList(5) { pool.obtain() } // 4 from scrap + 1 from factory
            items.forEach { pool.release(it) }
        }
        assertEquals(7, factoryCalls) // 4 initial + 3 misses
        assertEquals(4, pool.currentCapacity())
        assertEquals(4, pool.scrapCount())

        // 4th cumulative miss crosses threshold (4 >= 4) -> capacity doubles from 4 to 8
        val burstOf8 =
            MutableList(8) {
                pool.obtain()
            } // 4 from scrap + 4 from factory (1st hits threshold -> 8, next 3 accumulate toward 8)
        assertEquals(8, pool.currentCapacity())
        burstOf8.forEach { pool.release(it) }
        assertEquals(0L, pool.count())
        assertEquals(8, pool.scrapCount())

        // Subsequent bursts of 8 now incur ZERO factory allocations!
        val callsBeforeSteadyBurst = factoryCalls
        repeat(10) {
            val steadyItems = MutableList(8) { pool.obtain() }
            // Verify LIFO warm-object reuse: obtaining 1 and releasing 1 returns the exact same ref
            steadyItems.forEach { pool.release(it) }
        }
        assertEquals(callsBeforeSteadyBurst, factoryCalls)
        val first = pool.obtain()
        pool.release(first)
        val second = pool.obtain()
        assertSame(first, second)
        pool.release(second)

        // Huge burst of 40 items: grows 8 -> 16 and caps strictly at maxSize = 16
        val hugeBurst = MutableList(40) { pool.obtain() }
        assertEquals(16, pool.currentCapacity())
        assertEquals(40L, pool.count())
        hugeBurst.forEach { pool.release(it) }
        assertEquals(0L, pool.count())
        assertEquals(16, pool.scrapCount())
    }

    @Test
    internal fun testTrackSpecificPoolSizes() {
        val context =
            TraceContext(
                sink = EmptyTraceSink,
                isGloballyEnabled = true,
                isCategoryEnabled = { true },
                isDebug = true,
            )
        val tracer = PerfettoTracer(context = context, categoryEnabled = { true })
        context.use {
            tracer.trace(category = "test", name = "slice") {}
            tracer.counter(category = "test", name = "counter").setValue(1L)

            val processPool = context.process.protoPool().tracePacketArrayPool
            assertEquals(PROCESS_TRACK_POOL_SIZE, processPool.initialSize)
            assertEquals(TRACE_PACKET_POOL_ARRAY_POOL_SIZE, processPool.maxSize)
            assertEquals(PROCESS_TRACK_POOL_SIZE, processPool.currentCapacity())

            val threadPool = context.process.currentThreadTrack().protoPool().tracePacketArrayPool
            assertEquals(THREAD_TRACK_POOL_SIZE, threadPool.initialSize)
            assertEquals(TRACE_PACKET_POOL_ARRAY_POOL_SIZE, threadPool.maxSize)
            assertEquals(THREAD_TRACK_POOL_SIZE, threadPool.currentCapacity())

            val counterPool =
                context.process.getOrCreateCounterTrack("counter").protoPool().tracePacketArrayPool
            assertEquals(COUNTER_TRACK_POOL_SIZE, counterPool.initialSize)
            assertEquals(TRACE_PACKET_POOL_ARRAY_POOL_SIZE, counterPool.maxSize)
            assertEquals(COUNTER_TRACK_POOL_SIZE, counterPool.currentCapacity())
        }
    }
}
