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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TraceEventTest {

    @Test
    internal fun testTraceEventOnePrimaryCategory() {
        val event = TraceEvent()
        val scope = TraceEventScope()
        scope.event = event
        event.primaryCategory = "primary"
        repeat(2) { scope.addCategory("category $it") }
        assertEquals(CATEGORIES_INITIAL_BLOCK_COUNT, event.categoriesBlockList.blkArray.size)
        assertEquals(3, event.categories.size)
        assertEquals(listOf("primary", "category 0", "category 1"), event.categories)
        event.reset()
        assertTrue(event.categories.isEmpty())
        assertEquals(EMPTY, event.primaryCategory)
        assertNull(event.categoriesBlockList.blkArray[0][0])
        assertNull(event.categoriesBlockList.blkArray[0][1])
        assertNull(event.categoriesBlockList.blkArray[0][2])
    }

    @Test
    internal fun testRecyclingOfTraceEventForCategories() {
        val event = TraceEvent()
        val scope = TraceEventScope()
        scope.event = event
        event.primaryCategory = "primary"
        // Exceed initial block capacity (1 * 8 = 8): primary slot + 10 secondary = 11 items
        repeat(10) { scope.addCategory("category $it") }
        assertEquals(expected = 11, actual = event.categories.size)
        assertEquals(expected = 2, actual = event.categoriesBlockList.blkArray.size)
        event.reset()
        // Shrinks back to initialBlockCount and nulls retained slots
        assertTrue(event.categories.isEmpty())
        assertEquals(
            expected = CATEGORIES_INITIAL_BLOCK_COUNT,
            actual = event.categoriesBlockList.blkArray.size,
        )
        for (slot in event.categoriesBlockList.blkArray[0]) {
            assertNull(slot)
        }
    }

    @Test
    internal fun testRecyclingOfTraceEventForMetadataEntries() {
        val event = TraceEvent()
        val scope = TraceEventScope()
        scope.event = event
        // Exceed initial block capacity (1 * 8 = 8): 10 entries -> grows 1 -> 2 blocks
        repeat(10) { scope.addMetadataEntry(name = "meta $it", value = it.toLong()) }
        assertEquals(expected = 10, actual = event.metadataEntries.size)
        assertEquals(expected = 2, actual = event.metadataEntriesBlockList.blkArray.size)
        val firstRef = event.metadataEntries[0]
        event.reset()
        assertTrue(event.metadataEntries.isEmpty())
        assertEquals(
            expected = METADATA_ENTRIES_INITIAL_BLOCK_COUNT,
            actual = event.metadataEntriesBlockList.blkArray.size,
        )
        assertNull(firstRef.name)
        assertEquals(METADATA_TYPE_UNKNOWN, firstRef.type)
        assertEquals(0L, firstRef.longValue)
        assertEquals(EMPTY, firstRef.stringValue)

        // Verify warm object reuse after reset
        scope.addMetadataEntry(name = "reused", value = "val")
        assertSame(firstRef, event.metadataEntries[0])
    }

    @Test
    internal fun testRecyclingOfTraceEventForCallStackFrames() {
        val event = TraceEvent()
        val scope = TraceEventScope()
        scope.event = event
        // Exceed initial block capacity (4 * 8 = 32): 35 frames -> grows 4 -> 8 blocks
        repeat(35) {
            scope.addCallStackEntry(
                name = "call stack $it",
                sourceFile = "File.kt",
                lineNumber = it,
            )
        }
        assertEquals(expected = 35, actual = event.frames.size)
        assertEquals(expected = 8, actual = event.framesBlockList.blkArray.size)
        val firstRef = event.frames[0]
        event.reset()
        assertTrue(event.frames.isEmpty())
        assertEquals(
            expected = FRAMES_INITIAL_BLOCK_COUNT,
            actual = event.framesBlockList.blkArray.size,
        )
        assertEquals(Frame(), firstRef)

        scope.addCallStackEntry(name = "reused", sourceFile = null, lineNumber = 1)
        assertSame(firstRef, event.frames[0])
    }

    @Test
    internal fun testRecyclingOfTraceEventAttributes() {
        val event = TraceEvent()
        val scope = TraceAttributesImpl()
        scope.event = event
        // Exceed initial block capacity (1 * 8 = 8): 10 attributes -> grows 1 -> 2 blocks
        repeat(10) { scope.addAttribute(name = "key $it", value = it.toLong()) }
        assertEquals(expected = 10, actual = event.attributes.size)
        assertEquals(expected = 2, actual = event.attributesBlockList.blkArray.size)
        val firstRef = event.attributes[0]
        event.reset()
        assertTrue(event.attributes.isEmpty())
        assertEquals(
            expected = ATTRIBUTES_INITIAL_BLOCK_COUNT,
            actual = event.attributesBlockList.blkArray.size,
        )
        assertEquals(AttributeEntry(), firstRef)

        scope.addAttribute(name = "reused", value = "val")
        assertSame(firstRef, event.attributes[0])
    }
}
