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

package androidx.compose.markuptext.parser.inline

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class InlineNodeTreeTest {

    private class SampleNode(start: Int, end: Int) : InlineNode(start, end)

    @Test
    fun testNodeRangeValidationAndToString() {
        val emptyRangeNode = SampleNode(start = 4, end = 4)
        assertEquals(4, emptyRangeNode.start)
        assertEquals(4, emptyRangeNode.end)
        assertEquals("SampleNode[4, 4)", emptyRangeNode.toString())

        val normalNode = SampleNode(start = 2, end = 9)
        assertEquals("SampleNode[2, 9)", normalNode.toString())

        assertFailsWith<IllegalArgumentException> { SampleNode(start = -1, end = 0) }
        assertFailsWith<IllegalArgumentException> { SampleNode(start = 5, end = 4) }
    }

    @Test
    fun testAppendChildLinksParentAndSiblingsAndRejectsAlreadyAttached() {
        val parent = RootInlineNode(textLength = 10)
        val first = SampleNode(start = 0, end = 3)
        val second = SampleNode(start = 4, end = 7)
        val third = SampleNode(start = 8, end = 10)

        parent.appendChild(first)
        assertSame(parent, first.parent)
        assertSame(first, parent.firstChild)
        assertSame(first, parent.lastChild)
        assertNull(first.nextSibling)

        parent.appendChild(second)
        parent.appendChild(third)
        assertSame(parent, second.parent)
        assertSame(parent, third.parent)
        assertSame(first, parent.firstChild)
        assertSame(second, first.nextSibling)
        assertSame(third, second.nextSibling)
        assertSame(third, parent.lastChild)
        assertNull(third.nextSibling)

        val otherParent = RootInlineNode(textLength = 10)
        assertFailsWith<IllegalArgumentException> { otherParent.appendChild(first) }

        val linkedNode = SampleNode(start = 0, end = 1).apply { nextSibling = SampleNode(1, 2) }
        assertFailsWith<IllegalArgumentException> { otherParent.appendChild(linkedNode) }
        assertFailsWith<IllegalArgumentException> { otherParent.appendChild(otherParent) }
    }

    @Test
    fun testAppendChildrenLinksChainAndValidatesNodes() {
        val parent = RootInlineNode(textLength = 20)
        parent.appendChildren(head = null)
        assertNull(parent.firstChild)
        assertNull(parent.lastChild)

        // Single-node chain.
        val single = SampleNode(start = 0, end = 1)
        parent.appendChildren(head = single)
        assertSame(parent, single.parent)
        assertSame(single, parent.firstChild)
        assertSame(single, parent.lastChild)
        assertNull(single.nextSibling)

        // Multi-node chain appended after existing child.
        val second = SampleNode(start = 2, end = 4)
        val third = SampleNode(start = 5, end = 7)
        second.nextSibling = third
        parent.appendChildren(head = second)

        assertSame(parent, second.parent)
        assertSame(parent, third.parent)
        assertSame(second, single.nextSibling)
        assertSame(third, parent.lastChild)
        assertNull(third.nextSibling)

        // Already-attached node, self-append, and sibling cycles are rejected.
        val otherParent = RootInlineNode(textLength = 20)
        assertFailsWith<IllegalArgumentException> { otherParent.appendChildren(single) }
        assertFailsWith<IllegalArgumentException> { otherParent.appendChildren(otherParent) }

        val cycleA = SampleNode(start = 0, end = 1)
        val cycleB = SampleNode(start = 1, end = 2)
        cycleA.nextSibling = cycleB
        cycleB.nextSibling = cycleA
        assertFailsWith<IllegalArgumentException> { otherParent.appendChildren(cycleA) }
    }

    @Test
    fun testTreeIsEmptyAndPreOrderTraversalClimbsMultipleLevels() {
        val rawText = "01234567890123456789"
        val tree = InlineNodeTree(rawText)
        assertSame(rawText, tree.rawText)
        assertEquals(0, tree.root.start)
        assertEquals(20, tree.root.end)
        assertTrue(tree.isEmpty)

        val visitedEmpty = mutableListOf<InlineNode>()
        tree.forEachNode { visitedEmpty += it }
        assertTrue(visitedEmpty.isEmpty())

        val outerFirst = SampleNode(start = 0, end = 10)
        val innerFirst = SampleNode(start = 1, end = 4)
        val deepLeaf = SampleNode(start = 2, end = 3)
        val innerSecond = SampleNode(start = 5, end = 9)
        val deepTrailingLeaf = SampleNode(start = 6, end = 8)
        val outerSecond = SampleNode(start = 12, end = 18)
        val outerSecondChild = SampleNode(start = 13, end = 17)
        val outerSecondGrandchild = SampleNode(start = 14, end = 16)

        innerFirst.appendChild(deepLeaf)
        innerSecond.appendChild(deepTrailingLeaf)
        outerFirst.appendChild(innerFirst)
        outerFirst.appendChild(innerSecond)
        outerSecondChild.appendChild(outerSecondGrandchild)
        outerSecond.appendChild(outerSecondChild)
        tree.root.appendChild(outerFirst)
        tree.root.appendChild(outerSecond)

        assertFalse(tree.isEmpty)

        val visited = mutableListOf<InlineNode>()
        tree.forEachNode { visited += it }
        assertEquals(
            listOf<InlineNode>(
                outerFirst,
                innerFirst,
                deepLeaf,
                innerSecond,
                deepTrailingLeaf,
                outerSecond,
                outerSecondChild,
                outerSecondGrandchild,
            ),
            visited,
        )
    }

    @Test
    fun testInlineNodeTreeEmptyAndRawText() {
        assertEquals("", InlineNodeTree.Empty.rawText)
        assertEquals(0, InlineNodeTree.Empty.root.start)
        assertEquals(0, InlineNodeTree.Empty.root.end)
        assertTrue(InlineNodeTree.Empty.isEmpty)

        val tree = InlineNodeTree(rawText = "hello")
        assertEquals("hello", tree.rawText)
        assertEquals(5, tree.root.end)
        val child = SampleNode(start = 0, end = 5)
        tree.root.appendChild(child)

        val visited = mutableListOf<InlineNode>()
        tree.forEachNode { visited += it }
        assertEquals(listOf<InlineNode>(child), visited)
    }
}
