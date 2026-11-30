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
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class BlockListTest {

    private class PooledItem(var value: Int = -1) {
        var resetCalls: Int = 0

        fun reset() {
            value = -1
            resetCalls += 1
        }
    }

    @Test
    internal fun testInitialBlockCountCoercionAndCapacity() {
        assertEquals(8, BLOCK_LIST_CAPACITY)

        val zeroBlocks = BlockList<String>(initialBlockCount = 0)
        assertEquals(1, zeroBlocks.initialBlockCount)
        assertEquals(1, zeroBlocks.blkArray.size)
        assertEquals(0, zeroBlocks.size)
        assertTrue(zeroBlocks.isEmpty())

        val negativeBlocks = BlockList<String>(initialBlockCount = -5)
        assertEquals(1, negativeBlocks.initialBlockCount)
        assertEquals(1, negativeBlocks.blkArray.size)

        val multiBlocks = BlockList<String>(initialBlockCount = 3)
        assertEquals(3, multiBlocks.initialBlockCount)
        assertEquals(3, multiBlocks.blkArray.size)
        for (block in multiBlocks.blkArray) {
            assertEquals(BLOCK_LIST_CAPACITY, block.size)
        }
    }

    @Test
    internal fun testAddGetSetAndBoundsChecking() {
        val list = BlockList<String>(initialBlockCount = 1)
        assertFailsWith<IndexOutOfBoundsException> { list[-1] }
        assertFailsWith<IndexOutOfBoundsException> { list[0] }
        assertFailsWith<IndexOutOfBoundsException> { list[-1] = "bad" }
        assertFailsWith<IndexOutOfBoundsException> { list[0] = "bad" }

        list.add("zero")
        list.add("one")
        list.add("two")
        assertEquals(3, list.size)
        assertEquals("zero", list[0])
        assertEquals("one", list[1])
        assertEquals("two", list[2])

        list[1] = "ONE"
        assertEquals("ONE", list[1])

        assertFailsWith<IndexOutOfBoundsException> { list[-1] }
        assertFailsWith<IndexOutOfBoundsException> { list[3] }
        assertFailsWith<IndexOutOfBoundsException> { list[3] = "oob" }

        // Even after reset { ... } retains warm objects in block 0, indices >= size must throw
        val pooled = BlockList<PooledItem>(initialBlockCount = 1)
        pooled.next { PooledItem(value = 10) }
        pooled.next { PooledItem(value = 20) }
        pooled.reset { it.reset() }
        assertEquals(0, pooled.size)
        assertFailsWith<IndexOutOfBoundsException> { pooled[0] }
        assertFailsWith<IndexOutOfBoundsException> { pooled[0] = PooledItem(value = 99) }
    }

    @Test
    internal fun testMultiBlockGrowthAcrossBoundaries() {
        val list = BlockList<Int>(initialBlockCount = 1)
        assertEquals(1, list.blkArray.size)

        // Add across 5 blocks (8 * 4 + 1 = 33 elements -> block count grows 1 -> 2 -> 4 -> 8)
        val total = BLOCK_LIST_CAPACITY * 4 + 1
        for (i in 0 until total) {
            list.add(i)
            assertEquals(i + 1, list.size)
        }

        assertEquals(total, list.size)
        assertEquals(8, list.blkArray.size)
        for (i in 0 until total) {
            assertEquals(i, list[i])
        }

        // Update elements right around block boundaries (7, 8, 15, 16, 31, 32)
        for (boundary in intArrayOf(7, 8, 15, 16, 31, 32)) {
            list[boundary] = boundary * 10
            assertEquals(boundary * 10, list[boundary])
        }
    }

    @Test
    internal fun testResetClearsSlotsAndShrinks() {
        val list = BlockList<String>(initialBlockCount = 2)
        assertEquals(2, list.blkArray.size)

        // Initial capacity is 2 * 8 = 16; add 20 elements to force growth to 4 blocks
        val total = BLOCK_LIST_CAPACITY * 2 + 4
        for (i in 0 until total) {
            list.add("item-$i")
        }
        assertEquals(total, list.size)
        assertEquals(4, list.blkArray.size)

        list.reset()
        assertEquals(0, list.size)
        assertTrue(list.isEmpty())
        assertEquals(2, list.blkArray.size)

        for (block in list.blkArray) {
            for (slot in block) {
                assertNull(slot)
            }
        }
        assertFailsWith<IndexOutOfBoundsException> { list[0] }
    }

    @Test
    internal fun testNextWarmObjectReuseAndShrink() {
        var factoryCalls = 0
        val list = BlockList<PooledItem>(initialBlockCount = 2)
        val initialCapacity = BLOCK_LIST_CAPACITY * 2

        // Cycle 1: cold populate 10 items (< initialCapacity = 16)
        val firstPassRefs = mutableListOf<PooledItem>()
        repeat(10) { i ->
            val item = list.next { PooledItem().also { factoryCalls += 1 } }
            item.value = i
            firstPassRefs.add(item)
        }
        assertEquals(10, factoryCalls)
        assertEquals(10, list.size)
        assertEquals(2, list.blkArray.size)

        var resetCallbacks = 0
        list.reset {
            it.reset()
            resetCallbacks += 1
        }
        assertEquals(10, resetCallbacks)
        assertEquals(0, list.size)
        assertEquals(2, list.blkArray.size)

        // Cycle 2: reuse all 10 warm slots with zero factory allocations, then overflow to 20
        for (i in 0 until 10) {
            val reused = list.next { PooledItem().also { factoryCalls += 1 } }
            assertSame(firstPassRefs[i], reused)
            assertEquals(-1, reused.value)
            reused.value = i + 100
        }
        assertEquals(10, factoryCalls)

        for (i in 10 until 20) {
            val created = list.next { PooledItem().also { factoryCalls += 1 } }
            created.value = i + 100
        }
        assertEquals(20, factoryCalls)
        assertEquals(20, list.size)
        assertEquals(4, list.blkArray.size)

        // Reset should invoke callback on all 20 active items and shrink blkArray back to 2
        resetCallbacks = 0
        list.reset {
            it.reset()
            resetCallbacks += 1
        }
        assertEquals(20, resetCallbacks)
        assertEquals(0, list.size)
        assertEquals(2, list.blkArray.size)

        // Cycle 3: first initialCapacity (16) slots in blocks 0..1 are warm; 17th needs factory
        val callsBeforeWarm = factoryCalls
        for (i in 0 until initialCapacity) {
            val reused = list.next { PooledItem().also { factoryCalls += 1 } }
            assertEquals(-1, reused.value)
            if (i < 10) {
                assertSame(firstPassRefs[i], reused)
            }
        }
        assertEquals(callsBeforeWarm, factoryCalls)

        val overflowItem = list.next { PooledItem().also { factoryCalls += 1 } }
        assertEquals(callsBeforeWarm + 1, factoryCalls)
        assertEquals(-1, overflowItem.value)
    }

    @Test
    internal fun testRepeatedGrowResetGrowCycles() {
        val valueList = BlockList<String>(initialBlockCount = 1)
        val pooledList = BlockList<PooledItem>(initialBlockCount = 1)
        var factoryCalls = 0

        repeat(4) { cycle ->
            val count = BLOCK_LIST_CAPACITY * 3 + cycle
            for (i in 0 until count) {
                valueList.add("c$cycle-$i")
                pooledList.next { PooledItem().also { factoryCalls += 1 } }.value = i
            }
            assertEquals(count, valueList.size)
            assertEquals(count, pooledList.size)
            assertEquals(4, valueList.blkArray.size)
            assertEquals(4, pooledList.blkArray.size)

            valueList.reset()
            pooledList.reset { it.reset() }
            assertEquals(0, valueList.size)
            assertEquals(0, pooledList.size)
            assertEquals(1, valueList.blkArray.size)
            assertEquals(1, pooledList.blkArray.size)
        }
    }

    @Test
    internal fun testForEachAndListRandomAccessSemantics() {
        val list = BlockList<String>(initialBlockCount = 1)
        assertIs<RandomAccess>(list)

        val expected = List(size = BLOCK_LIST_CAPACITY * 2 + 5) { "elem-$it" }
        expected.forEach { list.add(it) }

        val collectedByMemberForEach = mutableListOf<String>()
        list.forEach { collectedByMemberForEach.add(it) }
        assertEquals(expected, collectedByMemberForEach)

        // List / AbstractList interoperability
        assertEquals(expected, list)
        assertEquals(expected.hashCode(), list.hashCode())
        assertTrue(list.contains("elem-0"))
        assertTrue(list.contains("elem-20"))
        assertFalse(list.contains("missing"))
        assertEquals(9, list.indexOf("elem-9"))
        assertEquals(expected.subList(6, 12), list.subList(6, 12))

        val collectedByIterator = mutableListOf<String>()
        for (item in list) {
            collectedByIterator.add(item)
        }
        assertEquals(expected, collectedByIterator)
    }
}
