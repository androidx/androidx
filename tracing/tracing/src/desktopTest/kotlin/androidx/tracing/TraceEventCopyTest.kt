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
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TraceEventCopyTest {
    @Test
    fun testCopyFrom() {
        val source = TraceEvent()
        source.type = TRACE_EVENT_TYPE_BEGIN
        source.trackUuid = 123L
        source.timestamp = 456L
        source.name = "test-event"
        source.counterLongValue = 789L
        source.correlationId = 101L
        source.correlationIdString = "cor-id"
        source.primaryCategory = "cat-prim"

        // Metadata
        source.metadataEntriesBlockList
            .next { MetadataEntry() }
            .apply {
                name = "meta1"
                type = METADATA_TYPE_STRING
                stringValue = "val1"
            }

        // Categories
        source.categoriesBlockList.add("cat-1")

        // Frames
        source.framesBlockList
            .next { Frame() }
            .apply {
                name = "func1"
                sourceFile = "file1"
                lineNumber = 10
            }

        // Attributes
        source.attributesBlockList
            .next { AttributeEntry() }
            .apply {
                name = "attr1"
                longValue = 42L
            }

        val dest = TraceEvent()
        dest.copyFrom(source)

        assertEquals(source.type, dest.type)
        assertEquals(source.trackUuid, dest.trackUuid)
        assertEquals(source.timestamp, dest.timestamp)
        assertEquals(source.name, dest.name)
        assertEquals(source.counterLongValue, dest.counterLongValue)
        assertEquals(source.correlationId, dest.correlationId)
        assertEquals(source.correlationIdString, dest.correlationIdString)
        assertEquals(source.primaryCategory, dest.primaryCategory)

        assertEquals(1, dest.metadataEntries.size)
        assertEquals(source.metadataEntries[0].name, dest.metadataEntries[0].name)
        assertEquals(source.metadataEntries[0].stringValue, dest.metadataEntries[0].stringValue)

        assertEquals(listOf("cat-1"), dest.categories)

        assertEquals(1, dest.frames.size)
        assertEquals(source.frames[0].name, dest.frames[0].name)
        assertEquals(source.frames[0].sourceFile, dest.frames[0].sourceFile)
        assertEquals(source.frames[0].lineNumber, dest.frames[0].lineNumber)

        assertEquals(1, dest.attributes.size)
        assertEquals(source.attributes[0].name, dest.attributes[0].name)
        assertEquals(source.attributes[0].longValue, dest.attributes[0].longValue)

        // Modify source and check dest is unchanged (for list contents)
        source.metadataEntries[0].stringValue = "val2"
        assertEquals("val1", dest.metadataEntries[0].stringValue)

        source.categoriesBlockList[0] = "cat-2"
        assertEquals("cat-1", dest.categories[0])

        source.frames[0].name = "func2"
        assertEquals("func1", dest.frames[0].name)

        source.attributes[0].longValue = 99L
        assertEquals(42L, dest.attributes[0].longValue)
    }

    @Test
    fun testCopyFromResizesLists() {
        val source = TraceEvent()
        // Exceed initial BlockList capacity (1 * 8 = 8)
        val metadataCount = METADATA_ENTRIES_INITIAL_BLOCK_COUNT * BLOCK_LIST_CAPACITY + 5
        for (i in 0 until metadataCount) {
            source.metadataEntriesBlockList
                .next { MetadataEntry() }
                .apply {
                    name = "meta-$i"
                    type = METADATA_TYPE_LONG
                    longValue = i.toLong()
                }
        }
        val categoryCount = CATEGORIES_INITIAL_BLOCK_COUNT * BLOCK_LIST_CAPACITY + 4
        for (i in 0 until categoryCount) {
            source.categoriesBlockList.add("cat-$i")
        }
        val frameCount = FRAMES_INITIAL_BLOCK_COUNT * BLOCK_LIST_CAPACITY + 3
        for (i in 0 until frameCount) {
            source.framesBlockList
                .next { Frame() }
                .apply {
                    name = "fn-$i"
                    lineNumber = i
                }
        }

        val dest = TraceEvent()
        dest.copyFrom(source)

        assertEquals(metadataCount, dest.metadataEntries.size)
        assertEquals("meta-${metadataCount - 1}", dest.metadataEntries[metadataCount - 1].name)
        assertEquals(categoryCount, dest.categories.size)
        assertEquals("cat-${categoryCount - 1}", dest.categories[categoryCount - 1])
        assertEquals(frameCount, dest.frames.size)
        assertEquals("fn-${frameCount - 1}", dest.frames[frameCount - 1].name)
    }

    @Test
    fun testCopyFromDoesNotLeakOldData() {
        val source = TraceEvent()
        source.metadataEntriesBlockList
            .next { MetadataEntry() }
            .apply {
                name = "meta-1"
                type = METADATA_TYPE_STRING
                stringValue = "val-1"
            }
        source.categoriesBlockList.add("cat-1")
        source.framesBlockList
            .next { Frame() }
            .apply {
                name = "frame-1"
                sourceFile = "file-1"
            }

        val dest = TraceEvent()
        // Overflow dest beyond initial block counts with leaked data before copyFrom
        repeat(40) {
            dest.metadataEntriesBlockList
                .next { MetadataEntry() }
                .apply {
                    name = "leaked-meta-$it"
                    stringValue = "leaked-meta-val-$it"
                }
        }
        repeat(20) { dest.categoriesBlockList.add("leaked-cat-$it") }
        repeat(70) {
            dest.framesBlockList
                .next { Frame() }
                .apply {
                    name = "leaked-frame-$it"
                    sourceFile = "leaked-file-$it"
                }
        }

        val warmMetadataSlot1 = dest.metadataEntries[1]
        val warmFrameSlot1 = dest.frames[1]

        dest.copyFrom(source)

        assertEquals(1, dest.metadataEntries.size)
        assertEquals(
            METADATA_ENTRIES_INITIAL_BLOCK_COUNT,
            dest.metadataEntriesBlockList.blkArray.size,
        )
        assertFailsWith<IndexOutOfBoundsException> { dest.metadataEntries[1] }
        assertNull(warmMetadataSlot1.name, "Metadata name not cleared")
        assertEquals(EMPTY, warmMetadataSlot1.stringValue, "Metadata stringValue not cleared")

        assertEquals(1, dest.categories.size)
        assertEquals(CATEGORIES_INITIAL_BLOCK_COUNT, dest.categoriesBlockList.blkArray.size)
        assertFailsWith<IndexOutOfBoundsException> { dest.categories[1] }
        assertNull(dest.categoriesBlockList.blkArray[0][1])

        assertEquals(1, dest.frames.size)
        assertEquals(FRAMES_INITIAL_BLOCK_COUNT, dest.framesBlockList.blkArray.size)
        assertFailsWith<IndexOutOfBoundsException> { dest.frames[1] }
        assertNull(warmFrameSlot1.name, "Frame name not cleared")
        assertNull(warmFrameSlot1.sourceFile, "Frame sourceFile not cleared")

        // Next allocated slot in dest must reuse the cleared slot with no stale fields
        val nextMeta = dest.metadataEntriesBlockList.next { MetadataEntry() }
        assertSame(warmMetadataSlot1, nextMeta)
        assertNull(nextMeta.name)
    }

    @Test
    fun testCopyTraceAttributes() {
        val scope = TraceAttributesImpl()
        val source = TraceEvent()
        scope.event = source
        repeat(6) { scope.addAttribute("src-$it", it.toLong()) }
        val dest = TraceEvent()
        scope.event = dest
        repeat(20) { scope.addAttribute("dest-$it", it.toLong()) }
        assertEquals(4, dest.attributesBlockList.blkArray.size)
        dest.copyFrom(source)
        assertEquals(6, dest.attributes.size)
        assertEquals(ATTRIBUTES_INITIAL_BLOCK_COUNT, dest.attributesBlockList.blkArray.size)
        repeat(dest.attributes.size) {
            val key = dest.attributes[it].name!!
            assertTrue(key.startsWith("src"))
        }
        dest.reset()
        assertTrue(dest.attributes.isEmpty())
        assertEquals(ATTRIBUTES_INITIAL_BLOCK_COUNT, dest.attributesBlockList.blkArray.size)
    }
}
