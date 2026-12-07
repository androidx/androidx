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

package androidx.compose.ui.node

import androidx.compose.ui.Modifier
import com.google.common.truth.Truth.assertWithMessage
import java.lang.ref.WeakReference
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class NodeChainRetentionTest {
    private val owner = MockOwner()
    private val root = LayoutNode().also { it.attach(owner) }

    @Test
    fun structuralUpdate_doesNotRetainModifiersOfRemovedNode() {
        val survivor = LayoutNode()
        root.insertAt(0, survivor)
        val element = RetentionTestElement(Any())
        survivor.modifier = element
        survivor.modifier = element.then(RetentionTestElement(Any()))

        val captured = insertAndRemoveNode()

        assertCollected(captured)
    }

    @Test
    fun updateAfterStructuralUpdate_doesNotRetainModifiersOfRemovedNode() {
        val survivor = LayoutNode()
        root.insertAt(0, survivor)
        val element = RetentionTestElement(Any())
        survivor.modifier = element
        survivor.modifier = element.then(RetentionTestElement(Any()))
        survivor.modifier = element.then(RetentionTestElement(Any()))

        val captured = insertAndRemoveNode()

        assertCollected(captured)
    }

    @Test
    fun removingAllModifiers_doesNotRetainTheirNodes() {
        val node = LayoutNode()
        root.insertAt(0, node)

        val captured = insertAndRemoveModifierNode(node)

        assertCollected(captured)
    }

    private fun insertAndRemoveNode(): WeakReference<Any> {
        val captured = Any()
        val node = LayoutNode()
        root.insertAt(1, node)
        node.modifier = RetentionTestElement(captured)
        root.removeAt(1, 1)
        return WeakReference(captured)
    }

    private fun insertAndRemoveModifierNode(node: LayoutNode): WeakReference<Any> {
        val captured = Any()
        val element = RetentionTestElement(Any())
        node.modifier = element
        node.modifier = element.then(RetentionTestElement(captured))
        // Removing all modifiers doesn't diff.
        node.modifier = Modifier
        return WeakReference(captured)
    }

    private fun assertCollected(captured: WeakReference<Any>) {
        // MockOwner records the nodes it attached, detached and measured.
        owner.onAttachParams.clear()
        owner.onDetachParams.clear()
        owner.onRequestMeasureParams.clear()
        repeat(10) { Runtime.getRuntime().gc() }
        assertWithMessage("an object captured by a removed modifier is still reachable")
            .that(captured.get())
            .isNull()
    }
}

private class RetentionTestElement(val value: Any) : ModifierNodeElement<RetentionTestNode>() {
    override fun create() = RetentionTestNode(value)

    override fun update(node: RetentionTestNode) {
        node.value = value
    }

    override fun equals(other: Any?): Boolean =
        other is RetentionTestElement && other.value === value

    override fun hashCode(): Int = System.identityHashCode(value)
}

private class RetentionTestNode(var value: Any) : Modifier.Node()
