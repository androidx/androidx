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

/**
 * A node in the [InlineNodeTree]: one inline construct, such as an emphasis, a code span or a link.
 *
 * The base class knows only where the construct is in the raw text (inclusive [start] to exclusive
 * [end]) and its place in the tree ([parent], [firstChild], [lastChild], [nextSibling]). What kind
 * of construct it is, and everything else that was parsed, is in the subclass: a reader checks the
 * class and reads its properties. The syntax that reads a construct creates its node.
 *
 * Plain text is not stored as nodes: it is the raw text between the child nodes.
 * - A node that contains text and other nodes says where that content is, in its own way: an
 *   emphasis node with its delimiter length, a link node with the offset of its `]`. The content of
 *   the [RootInlineNode] is the entire inline text of the parsed block (for example, all lines of a
 *   paragraph or heading).
 * - A node that contains nothing, such as a code span or an escape node, has what was parsed in its
 *   properties.
 *
 * A node is data only: it does not say what to show for it. The reader of the tree decides that
 * from the class of the node.
 *
 * @property start Offset where the construct starts, including its opening syntax: the first `*` of
 *   `**bold**`, the `[` of `[text](/url)`.
 * @property end Offset right after the construct, including its closing syntax.
 */
internal abstract class InlineNode(val start: Int, val end: Int) {
    init {
        require(start >= 0 && start <= end) {
            "A node range [$start, $end) must have 0 <= start <= end"
        }
    }

    /**
     * The class and the range of this node, such as `EmphasisNode[2, 9)`, for messages and logs. A
     * node does not hold the text that was parsed, so this is not the text of the node.
     */
    override fun toString(): String = "${javaClass.simpleName}[$start, $end)"

    var parent: InlineNode? = null
        private set

    var firstChild: InlineNode? = null
        private set

    var lastChild: InlineNode? = null
        private set

    // Internal set so DelimiterStack can link tentative children before attaching them to a parent.
    var nextSibling: InlineNode? = null
        internal set

    /** Appends a single [child] node to the end of this node's children list in `O(1)`. */
    fun appendChild(child: InlineNode) {
        require(child !== this && child.parent == null && child.nextSibling == null) {
            "Child $child is already attached to a parent or sibling chain"
        }
        child.parent = this
        val tail = lastChild
        if (tail == null) {
            firstChild = child
            lastChild = child
        } else {
            tail.nextSibling = child
            lastChild = child
        }
    }

    /**
     * Appends a pre-linked chain of sibling nodes starting at [head] to the end of this node's
     * children list and sets their [parent] to `this`.
     */
    fun appendChildren(head: InlineNode?) {
        var current = head ?: return
        while (true) {
            require(current !== this && current.parent == null) {
                "Child $current is already attached to a parent or is this node"
            }
            current.parent = this
            current = current.nextSibling ?: break
        }
        val currentTail = lastChild
        if (currentTail == null) {
            firstChild = head
            lastChild = current
        } else {
            currentTail.nextSibling = head
            lastChild = current
        }
    }
}

/** The root of an [InlineNodeTree]: its content is the whole text, `[0, textLength)`. */
internal class RootInlineNode(textLength: Int) : InlineNode(start = 0, end = textLength)

/**
 * Abstract Syntax Tree (AST) of inline Markdown nodes rooted at [root], paired with the [rawText]
 * whose character ranges those nodes index into.
 *
 * Pure data structure: all parent-child relationships are explicitly attached by the inline parser
 * via [InlineNode.appendChild] and [InlineNode.appendChildren].
 *
 * @property rawText The raw inline Markdown text that node ranges in this tree reference. Callers
 *   must not mutate [rawText] after creating or parsing the tree.
 */
internal class InlineNodeTree(val rawText: CharSequence) {
    /** The root node of the AST covering `[0, rawText.length)`. */
    val root: RootInlineNode = RootInlineNode(rawText.length)

    /** Returns `true` if the tree contains no nodes under [root]. */
    val isEmpty: Boolean
        get() = root.firstChild == null

    /**
     * Traverses all matched nodes under [root] in pre-order (parents before children,
     * left-to-right).
     */
    inline fun forEachNode(action: (InlineNode) -> Unit) {
        var current = root.firstChild
        while (current != null) {
            action(current)
            val child = current.firstChild
            if (child != null) {
                current = child
            } else {
                while (current != null && current !== root) {
                    val next = current.nextSibling
                    if (next != null) {
                        current = next
                        break
                    }
                    current = current.parent
                }
                if (current === root) break
            }
        }
    }

    companion object {
        val Empty: InlineNodeTree = InlineNodeTree("")
    }
}
