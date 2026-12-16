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

package androidx.compose.remote.core.operations.layout

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.Limits
import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.Operations
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.WireBuffer
import androidx.compose.remote.core.input.addChild
import androidx.compose.remote.core.operations.ConditionalOperations
import androidx.compose.remote.core.operations.PointerInputTestContext
import androidx.compose.remote.core.operations.ReferencedOperations
import androidx.compose.remote.core.operations.TextData
import androidx.compose.remote.core.operations.layout.PropertyBundleListenerOperation.SELF_COMPONENT_ID
import androidx.compose.remote.core.operations.layout.PropertyKeys.FOCUSED
import androidx.compose.remote.core.operations.layout.PropertyKeys.PROPERTY_PRESSED
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.modifiers.ValueIntegerChangeActionOperation
import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression
import androidx.compose.remote.core.operations.utilities.StringSerializer
import androidx.compose.remote.core.serialize.MapSerializer
import androidx.compose.remote.core.serialize.Serializable
import androidx.compose.remote.core.serialize.SerializeTags
import androidx.compose.remote.core.testing.HeadlessRemoteContext
import com.google.common.truth.Truth.assertThat
import kotlin.test.Test
import kotlin.test.assertFailsWith

class PropertyBundleListenerOperationTest {

    private val context = IntegerContext()

    @Test
    fun `a change of a listened property runs nested actions right away`() {
        // Arrange
        var runs = 0
        val listener =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, PROPERTY_PRESSED).apply {
                list.add(RecordingAction { _, _ -> runs++ })
                list.add(ValueIntegerChangeActionOperation(70, 123))
            }
        val box = box(1).apply { mList.add(listener) }
        documentWith(box)
        box.inflate()

        // Act
        box.propertyBundle!!.setValue(context, PROPERTY_PRESSED, 1)

        // Assert
        assertThat(runs).isEqualTo(1)
        assertThat(context.getInteger(70)).isEqualTo(123)
    }

    @Test
    fun `a change of any listened property triggers nested actions`() {
        // Arrange
        var runs = 0
        val listener =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, PROPERTY_PRESSED, FOCUSED, 42)
                .apply { list.add(RecordingAction { _, _ -> runs++ }) }
        val box = box(1).apply { mList.add(listener) }
        documentWith(box)
        box.inflate()

        // Act & Assert
        box.propertyBundle!!.setValue(context, PROPERTY_PRESSED, 1)
        assertThat(runs).isEqualTo(1)

        box.propertyBundle!!.setValue(context, FOCUSED, 1)
        assertThat(runs).isEqualTo(2)

        box.propertyBundle!!.setValue(context, 42, 7)
        assertThat(runs).isEqualTo(3)

        // Unlisted property does not trigger the listener.
        box.propertyBundle!!.setValue(context, 99, 5)
        assertThat(runs).isEqualTo(3)
    }

    @Test
    fun `duplicate property keys in a listener trigger actions only once per change`() {
        // Arrange
        var runs = 0
        val listener =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, 42, 42).apply {
                list.add(RecordingAction { _, _ -> runs++ })
            }
        val box = box(1).apply { mList.add(listener) }
        documentWith(box)
        box.inflate()

        // Act
        box.propertyBundle!!.setValue(context, 42, 1)

        // Assert
        assertThat(runs).isEqualTo(1)
    }

    @Test
    fun `constructor and apply require at least one property key`() {
        assertFailsWith<IllegalArgumentException> {
            PropertyBundleListenerOperation(SELF_COMPONENT_ID)
        }
        assertFailsWith<IllegalArgumentException> {
            PropertyBundleListenerOperation(0.toShort(), SELF_COMPONENT_ID, IntArray(0))
        }
        assertFailsWith<IllegalArgumentException> {
            PropertyBundleListenerOperation.apply(WireBuffer(), SELF_COMPONENT_ID)
        }
        assertFailsWith<IllegalArgumentException> {
            PropertyBundleListenerOperation.apply(
                WireBuffer(),
                0.toShort(),
                SELF_COMPONENT_ID,
                IntArray(0),
            )
        }
    }

    @Test
    fun `a change of another property does not trigger the listener`() {
        // Arrange
        var runs = 0
        val listener =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, PROPERTY_PRESSED).apply {
                list.add(RecordingAction { _, _ -> runs++ })
            }
        val box = box(1).apply { mList.add(listener) }
        documentWith(box)
        box.inflate()
        listener.apply(context)

        // Act
        box.propertyBundle!!.setValue(context, FOCUSED, 1)

        // Assert
        assertThat(runs).isEqualTo(0)
    }

    @Test
    fun `a change before the first apply runs actions right away for current component`() {
        // Arrange - Listener on current component attaches during inflate().
        var runs = 0
        val listener =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, PROPERTY_PRESSED).apply {
                list.add(RecordingAction { _, _ -> runs++ })
            }
        val box = box(1).apply { mList.add(listener) }
        documentWith(box)
        box.inflate()

        // Act
        box.propertyBundle!!.setValue(context, PROPERTY_PRESSED, 1)

        // Assert
        assertThat(runs).isEqualTo(1)
    }

    @Test
    fun `a listener of another component follows any of its listed properties after apply`() {
        // Arrange - Root > [watcher with listener, target]. Target has no bundle initially.
        var runs = 0
        val listener =
            PropertyBundleListenerOperation(2, PROPERTY_PRESSED, FOCUSED).apply {
                list.add(RecordingAction { _, _ -> runs++ })
            }
        val watcher = box(1).apply { mList.add(listener) }
        val target = box(2)
        documentWith(watcher, target)
        listener.apply(context)

        // Act
        target.propertyBundle!!.setValue(context, PROPERTY_PRESSED, 1)
        target.propertyBundle!!.setValue(context, FOCUSED, 1)

        // Assert
        assertThat(runs).isEqualTo(2)
    }

    @Test
    fun `a listener of another component does not follow its own component`() {
        // Arrange
        var runs = 0
        val listener =
            PropertyBundleListenerOperation(2, PROPERTY_PRESSED).apply {
                list.add(RecordingAction { _, _ -> runs++ })
            }
        val watcher = box(1).apply { mList.add(listener) }
        val target = box(2)
        documentWith(watcher, target)
        listener.apply(context)

        // Act
        watcher.getOrCreatePropertyBundle().setValue(context, PROPERTY_PRESSED, 1)

        // Assert
        assertThat(runs).isEqualTo(0)
    }

    @Test
    fun `a listener of a component that does not exist does nothing`() {
        // Arrange
        var runs = 0
        val listener =
            PropertyBundleListenerOperation(404, PROPERTY_PRESSED).apply {
                list.add(RecordingAction { _, _ -> runs++ })
            }
        val watcher = box(1).apply { mList.add(listener) }
        documentWith(watcher)

        // Act
        listener.apply(context)
        listener.apply(context)

        // Assert
        assertThat(runs).isEqualTo(0)
    }

    @Test
    fun `a listener inside layout content attaches to the enclosing layout bundle`() {
        // Arrange - Content inflates before its enclosing box, as in CoreDocument.nestContainers.
        var runs = 0
        val listener =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, PROPERTY_PRESSED).apply {
                list.add(RecordingAction { _, _ -> runs++ })
            }
        val declared =
            PropertyBundleModifierOperation(1, 0, intArrayOf(PROPERTY_PRESSED), intArrayOf(1))
        val content = LayoutComponentContent(2).apply { mList.add(listener) }
        val box =
            box(1).apply {
                mList.add(declared)
                mList.add(content)
            }
        documentWith(box)
        content.setParent(box)
        content.inflate()
        box.inflate()

        // Act
        listener.apply(context)
        declared.setValue(context, PROPERTY_PRESSED, 0)

        // Assert
        assertThat(box.propertyBundle).isSameInstanceAs(declared)
        assertThat(runs).isEqualTo(1)
    }

    @Test
    fun `a listener inside canvas operations, conditional, or canvas loop attaches to the layout`() {
        // Arrange - CanvasOperations and CanvasContent hold PaintOperations such as
        // ConditionalOperations and LoopOperation; CanvasContent inflates before its parent layout.
        var drawRuns = 0
        var conditionalRuns = 0
        var loopRuns = 0
        val drawListener =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, 42).apply {
                list.add(RecordingAction { _, _ -> drawRuns++ })
            }
        val conditionalListener =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, 42).apply {
                list.add(RecordingAction { _, _ -> conditionalRuns++ })
            }
        val loopListener =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, 42).apply {
                list.add(RecordingAction { _, _ -> loopRuns++ })
            }
        val canvas =
            CanvasContent(2).apply {
                mList.add(LoopOperation(0, 0f, 1f, 3f).apply { mList.add(loopListener) })
            }
        val box =
            box(1).apply {
                setCanvasOperations(
                    CanvasOperations().apply {
                        mList.add(drawListener)
                        mList.add(
                            ConditionalOperations(ConditionalOperations.TYPE_EQ, 0f, 0f).apply {
                                mList.add(conditionalListener)
                            }
                        )
                    }
                )
                mList.add(canvas)
            }
        documentWith(box)
        canvas.inflate()
        box.inflate()

        // Act
        box.propertyBundle!!.setValue(context, 42, 7)

        // Assert
        assertThat(drawRuns).isEqualTo(1)
        assertThat(conditionalRuns).isEqualTo(1)
        assertThat(loopRuns).isEqualTo(1)
    }

    @Test
    fun `a listener inside canvas operations on a non-LayoutComponent attaches to it`() {
        // Arrange - RootLayoutComponent is a Component (not LayoutComponent), so CanvasOperations
        // stays in mList.
        var runs = 0
        val listener =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, 42).apply {
                list.add(RecordingAction { _, _ -> runs++ })
            }
        val root =
            RootLayoutComponent(1, 0f, 0f, 100f, 100f, null, 0).apply {
                mList.add(CanvasOperations().apply { mList.add(listener) })
            }
        context.useDocument(
            object : CoreDocument() {
                override fun getRootLayoutComponent(): RootLayoutComponent = root

                override fun getComponent(id: Int): Component? = root.getComponent(id)
            }
        )

        // Act
        root.inflate()
        root.propertyBundle!!.setValue(context, 42, 9)

        // Assert
        assertThat(runs).isEqualTo(1)
    }

    @Test
    fun `a listener inside canvas operations attached after LayoutComponent inflate attaches`() {
        // Arrange - Matches CoreDocument.finishInflation where CanvasOperations follows a closed
        // LayoutComponent and calls setComponent() after the layout has already inflated.
        var runs = 0
        val declared = PropertyBundleModifierOperation(1, 0, intArrayOf(42), intArrayOf(3))
        val box = box(1).apply { mList.add(declared) }
        documentWith(box)
        box.inflate()

        val listener =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, 42).apply {
                list.add(RecordingAction { _, _ -> runs++ })
            }
        val canvasOps = CanvasOperations().apply { mList.add(listener) }

        // Act
        canvasOps.setComponent(box)
        listener.apply(context)
        declared.setValue(context, 42, 11)

        // Assert
        assertThat(box.propertyBundle).isSameInstanceAs(declared)
        assertThat(runs).isEqualTo(1)
    }

    @Test
    fun `a listener inside impulse operation or impulse process attaches to enclosing layout`() {
        // Arrange
        var impulseRuns = 0
        var processRuns = 0
        val impulseListener =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, 42).apply {
                list.add(RecordingAction { _, _ -> impulseRuns++ })
            }
        val processListener =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, 42).apply {
                list.add(RecordingAction { _, _ -> processRuns++ })
            }
        val impulse =
            ImpulseOperation(1f, 0f).apply {
                mList.add(impulseListener)
                mList.add(ImpulseProcess().apply { mList.add(processListener) })
            }
        val box =
            box(1).apply { setCanvasOperations(CanvasOperations().apply { mList.add(impulse) }) }
        documentWith(box)

        // Act
        box.inflate()
        box.propertyBundle!!.setValue(context, 42, 13)

        // Assert
        assertThat(impulseRuns).isEqualTo(1)
        assertThat(processRuns).isEqualTo(1)
    }

    @Test
    fun `a listener inside a modifier action container is not attached to the component`() {
        // Arrange - Modifier containers (like ClickModifierOperation2) do not call apply() on
        // non-TextData children, so listeners inside them are not attached.
        val listener = PropertyBundleListenerOperation(SELF_COMPONENT_ID, PROPERTY_PRESSED)
        val click = ClickModifierOperation2().apply { list.add(listener) }
        val box = box(1).apply { mList.add(click) }

        // Act
        box.inflate()

        // Assert
        assertThat(box.propertyBundle).isNull()
    }

    @Test
    fun `a listener inside referenced operations is not attached to the declaring component`() {
        // Arrange
        val shared = PropertyBundleListenerOperation(SELF_COMPONENT_ID, PROPERTY_PRESSED)
        val box = box(1).apply { mList.add(ReferencedOperations(5).apply { list.add(shared) }) }

        // Act
        box.inflate()

        // Assert
        assertThat(box.propertyBundle).isNull()
    }

    @Test
    fun `wire format writes opcode, short flags, int length, componentId, and propertyKeys`() {
        // Arrange
        val buffer = WireBuffer()

        // Act
        PropertyBundleListenerOperation(7, 15, 25, 35).write(buffer)
        buffer.setIndex(0)

        // Assert - Exact field layout on the wire.
        assertThat(buffer.readOperationType()).isEqualTo(Operations.PROPERTY_BUNDLE_LISTENER)
        assertThat(buffer.readShort().toShort())
            .isEqualTo(PropertyBundleListenerOperation.VERSION_ORIGINAL)
        assertThat(buffer.readInt()).isEqualTo(4) // 1 componentId + 3 propertyKeys
        assertThat(buffer.readInt()).isEqualTo(7)
        assertThat(buffer.readInt()).isEqualTo(15)
        assertThat(buffer.readInt()).isEqualTo(25)
        assertThat(buffer.readInt()).isEqualTo(35)
        assertThat(buffer.available()).isFalse()
    }

    @Test
    fun `the operation is read back the way it was written with multiple property keys`() {
        // Arrange
        val buffer = WireBuffer()
        PropertyBundleListenerOperation(7, 15, 25).write(buffer)
        buffer.setIndex(0)
        val operations = ArrayList<Operation>()

        // Act
        val opcode = buffer.readOperationType()
        PropertyBundleListenerOperation.read(buffer, operations)

        // Assert
        assertThat(opcode).isEqualTo(PropertyBundleListenerOperation.id())
        val read = operations.single() as PropertyBundleListenerOperation
        assertThat(read.flags).isEqualTo(0.toShort())
        assertThat(read.componentId).isEqualTo(7)
        assertThat(read.propertyKeys).asList().containsExactly(15, 25).inOrder()
    }

    @Test
    fun `the operation round-trips and preserves non-version flag bits`() {
        // Arrange - Bit 0 is 0 (original version), bit 1 is set.
        val flags: Short = 0x0002
        val buffer = WireBuffer()
        PropertyBundleListenerOperation(flags, 7, intArrayOf(15)).write(buffer)
        buffer.setIndex(0)
        val operations = ArrayList<Operation>()

        // Act
        val opcode = buffer.readOperationType()
        PropertyBundleListenerOperation.read(buffer, operations)

        // Assert
        assertThat(opcode).isEqualTo(Operations.PROPERTY_BUNDLE_LISTENER)
        val read = operations.single() as PropertyBundleListenerOperation
        assertThat(read.flags).isEqualTo(flags)
        assertThat(read.componentId).isEqualTo(7)
        assertThat(read.propertyKeys).asList().containsExactly(15)
    }

    @Test
    fun `read remaps componentId via readId without remapping propertyKeys`() {
        val remappingBuffer =
            object : WireBuffer() {
                override fun readId(): Int = super.readInt() + 2000
            }
        PropertyBundleListenerOperation.apply(remappingBuffer, 10, 15, 25)
        remappingBuffer.index = 0
        assertThat(remappingBuffer.readByte()).isEqualTo(Operations.PROPERTY_BUNDLE_LISTENER)

        val operations = ArrayList<Operation>()
        PropertyBundleListenerOperation.read(remappingBuffer, operations)

        val decoded = operations.single() as PropertyBundleListenerOperation
        assertThat(decoded.componentId).isEqualTo(2010)
        assertThat(decoded.propertyKeys).asList().containsExactly(15, 25).inOrder()
    }

    @Test
    fun `read throws on unsupported version bit in flags`() {
        for (badFlags in shortArrayOf(1, 3, 0x0101)) {
            val buffer =
                WireBuffer().apply {
                    writeShort(badFlags.toInt())
                    writeInt(2)
                    writeInt(7)
                    writeInt(15)
                    index = 0
                }

            val exception =
                assertFailsWith<RuntimeException> {
                    PropertyBundleListenerOperation.read(buffer, ArrayList())
                }

            assertThat(exception)
                .hasMessageThat()
                .contains("Unsupported PropertyBundleListenerOperation version: 1")
        }
    }

    @Test
    fun `read throws on invalid length`() {
        for (badLength in intArrayOf(-1, 0, 1, Limits.MAX_PROPERTY_BUNDLE_ENTRIES + 2)) {
            val buffer =
                WireBuffer().apply {
                    writeShort(0)
                    writeInt(badLength)
                    index = 0
                }

            val exception =
                assertFailsWith<RuntimeException> {
                    PropertyBundleListenerOperation.read(buffer, ArrayList())
                }

            assertThat(exception)
                .hasMessageThat()
                .contains("Invalid PropertyBundleListenerOperation length: $badLength")
        }
    }

    @Test
    fun `constructor rejects too many property keys and defends against external mutation`() {
        assertFailsWith<IllegalArgumentException> {
            PropertyBundleListenerOperation(
                SELF_COMPONENT_ID,
                *IntArray(Limits.MAX_PROPERTY_BUNDLE_ENTRIES + 1),
            )
        }

        val input = intArrayOf(10, 20)
        val op = PropertyBundleListenerOperation(0.toShort(), 7, input)
        input[0] = 999
        val copy = op.propertyKeys
        copy[1] = 888

        assertThat(op.propertyKeys).asList().containsExactly(10, 20).inOrder()
    }

    @Test
    fun `nested actions do not run on apply or unchanged setValue`() {
        // Arrange
        var runs = 0
        val bundle =
            PropertyBundleModifierOperation(1, 0, intArrayOf(PROPERTY_PRESSED), intArrayOf(1))
        val listener =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, PROPERTY_PRESSED).apply {
                list.add(RecordingAction { _, _ -> runs++ })
            }
        val box =
            box(1).apply {
                mList.add(bundle)
                mList.add(listener)
            }
        documentWith(box)
        box.inflate()

        // Act
        listener.apply(context)
        bundle.setValue(context, PROPERTY_PRESSED, 1)

        // Assert
        assertThat(runs).isEqualTo(0)
    }

    @Test
    fun `apply loads inline TextData nested inside the listener`() {
        // Arrange - Actions like ValueStringChange or named HostAction emit inline TextData inside
        // the listener container; apply() must load them even outside the DATA pass.
        val listener =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, PROPERTY_PRESSED).apply {
                list.add(TextData(77, "pressed"))
            }

        // Act
        listener.apply(context)

        // Assert
        assertThat(context.getText(77)).isEqualTo("pressed")
    }

    @Test
    fun `apply in DATA mode does not duplicate inline TextData loading`() {
        // Arrange - CoreDocument.applyOperations recurses into Container.getList() in DATA mode, so
        // apply() skips inline TextData to avoid double-applying and double-counting ops.
        context.mode = RemoteContext.ContextMode.DATA
        val listener =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, PROPERTY_PRESSED).apply {
                list.add(TextData(77, "pressed"))
            }

        // Act
        listener.apply(context)

        // Assert
        assertThat(context.getText(77)).isNull()
    }

    @Test
    fun `onPropertyChanged loads inline TextData before running actions even before apply`() {
        // Arrange - SELF_COMPONENT_ID listeners attach during inflate() and may fire before apply()
        // runs (for example, inside ImpulseProcess or non-DATA-pass CanvasOperations).
        var observedText: String? = null
        val listener =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, PROPERTY_PRESSED).apply {
                list.add(TextData(77, "pressed"))
                list.add(RecordingAction { ctx, _ -> observedText = ctx.getText(77) })
            }
        val box = box(1).apply { mList.add(listener) }
        documentWith(box)
        box.inflate()

        // Act - Property changes without any prior listener.apply(context).
        box.propertyBundle!!.setValue(context, PROPERTY_PRESSED, 1)

        // Assert
        assertThat(observedText).isEqualTo("pressed")
        assertThat(context.getText(77)).isEqualTo("pressed")
    }

    @Test
    fun `RemoteComposeBuffer addPropertyBundleListenerOperation overloads distinguish componentId and keys`() {
        val buffer = RemoteComposeBuffer()
        buffer.addPropertyBundleListenerOperation(10, 42)
        buffer.addPropertyBundleListenerOperation(11, intArrayOf(43, 44))
        buffer.addPropertyBundleListenerOperation(45)
        buffer.addPropertyBundleListenerOperation(intArrayOf(46, 47))

        val wire = buffer.buffer
        wire.index = 0
        val decoded = ArrayList<Operation>()
        while (wire.available()) {
            assertThat(wire.readOperationType()).isEqualTo(Operations.PROPERTY_BUNDLE_LISTENER)
            PropertyBundleListenerOperation.read(wire, decoded)
        }

        val ops = decoded.map { it as PropertyBundleListenerOperation }
        assertThat(ops).hasSize(4)
        assertThat(ops[0].componentId).isEqualTo(10)
        assertThat(ops[0].propertyKeys).asList().containsExactly(42)
        assertThat(ops[1].componentId).isEqualTo(11)
        assertThat(ops[1].propertyKeys).asList().containsExactly(43, 44).inOrder()
        assertThat(ops[2].componentId).isEqualTo(SELF_COMPONENT_ID)
        assertThat(ops[2].propertyKeys).asList().containsExactly(45)
        assertThat(ops[3].componentId).isEqualTo(SELF_COMPONENT_ID)
        assertThat(ops[3].propertyKeys).asList().containsExactly(46, 47).inOrder()
    }

    @Test
    fun `action mutating another listened property triggers nested dispatch`() {
        // Arrange - Listening to keys 42 and 43; when key 42 changes to 1, the action sets key 43
        // to 2 (converging on the second invocation since key 43 is already 2).
        var runs = 0
        lateinit var box: BoxLayout
        val listener =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, 42, 43).apply {
                list.add(
                    RecordingAction { ctx, _ ->
                        runs++
                        box.propertyBundle!!.setValue(ctx, 43, 2)
                    }
                )
            }
        box = box(1).apply { mList.add(listener) }
        documentWith(box)
        box.inflate()

        // Act
        box.propertyBundle!!.setValue(context, 42, 1)

        // Assert - Action ran for key 42 -> 1 and again for key 43 -> 2, then stopped when key 43
        // remained 2.
        assertThat(runs).isEqualTo(2)
        assertThat(box.propertyBundle!!.getValue(42)).isEqualTo(1)
        assertThat(box.propertyBundle!!.getValue(43)).isEqualTo(2)
    }

    @Test
    fun `sibling listener sees latest value and runs once when earlier listener mutates same property`() {
        // Arrange - Two listeners share (box, key=42); L1's action overwrites key 42 to 2.
        var firstRuns = 0
        val secondObserved = mutableListOf<Int?>()
        lateinit var box: BoxLayout
        val first =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, 42).apply {
                list.add(
                    RecordingAction { ctx, _ ->
                        firstRuns++
                        box.propertyBundle!!.setValue(ctx, 42, 2)
                    }
                )
            }
        val second =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, 42).apply {
                list.add(
                    RecordingAction { _, _ ->
                        secondObserved.add(box.propertyBundle!!.getValue(42))
                    }
                )
            }
        box =
            box(1).apply {
                mList.add(first)
                mList.add(second)
            }
        documentWith(box)
        box.inflate()

        // Act
        box.propertyBundle!!.setValue(context, 42, 1)

        // Assert - L1 runs for 1 and again for 2 (no-op on unchanged 2); L2 runs once with 2,
        // never with stale 1.
        assertThat(box.propertyBundle!!.getValue(42)).isEqualTo(2)
        assertThat(firstRuns).isEqualTo(2)
        assertThat(secondObserved).containsExactly(2)
    }

    @Test
    fun `sibling listener still runs when earlier listener mutates a different property`() {
        // Arrange - Two listeners on key=42; L1's action writes key=43 on the same bundle.
        val secondObserved = mutableListOf<Int?>()
        lateinit var box: BoxLayout
        val first =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, 42).apply {
                list.add(RecordingAction { ctx, _ -> box.propertyBundle!!.setValue(ctx, 43, 99) })
            }
        val second =
            PropertyBundleListenerOperation(SELF_COMPONENT_ID, 42).apply {
                list.add(
                    RecordingAction { _, _ ->
                        secondObserved.add(box.propertyBundle!!.getValue(42))
                    }
                )
            }
        box =
            box(1).apply {
                mList.add(first)
                mList.add(second)
            }
        documentWith(box)
        box.inflate()

        // Act
        box.propertyBundle!!.setValue(context, 42, 5)

        // Assert
        assertThat(box.propertyBundle!!.getValue(43)).isEqualTo(99)
        assertThat(secondObserved).containsExactly(5)
    }

    @Test
    fun `toString, serializeToString, and serialize report fields and nested actions`() {
        val action = ValueIntegerChangeActionOperation(70, 5)
        val op = PropertyBundleListenerOperation(7, 15, 25).apply { list.add(action) }
        assertThat(op.toString())
            .isEqualTo(
                "PropertyBundleListenerOperation(flags=0, componentId=7, propertyKeys=[15, 25])"
            )
        assertThat(op.deepToString("  "))
            .isEqualTo(
                "  PropertyBundleListenerOperation(flags=0, componentId=7, propertyKeys=[15, 25])"
            )

        val stringSerializer = StringSerializer()
        op.serializeToString(1, stringSerializer)
        assertThat(stringSerializer.toString())
            .isEqualTo(
                "  PROPERTY_BUNDLE_LISTENER flags=0 componentId=7 propertyKeys=[15, 25]\n" +
                    "    VALUE_INTEGER_CHANGE = 70 -> 5\n"
            )

        val mapSerializer = RecordingMapSerializer()
        op.serialize(mapSerializer)
        assertThat(mapSerializer.values["type_name"])
            .isEqualTo(PropertyBundleListenerOperation.CLASS_NAME)
        assertThat(mapSerializer.values["flags"]).isEqualTo(0.toShort())
        assertThat(mapSerializer.values["componentId"]).isEqualTo(7)
        assertThat(mapSerializer.values["propertyKeys"]).isEqualTo(listOf(15, 25))
        assertThat(mapSerializer.values["actions"]).isEqualTo(listOf(action))
    }

    @Test
    fun `P_DEREF FloatExpression round-trips through CoreDocument and reads updated property`() {
        val boxId = 123
        val targetVarId = 50
        val exprVarId = 51
        val profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL
        val opsMap = Operations.getOperations(CoreDocument.DOCUMENT_API_LEVEL, profileMask)!!
        val doc = CoreDocument().apply { mProfileMask = profileMask }
        val buffer =
            RemoteComposeBuffer().apply {
                setVersion(CoreDocument.DOCUMENT_API_LEVEL, profileMask, opsMap.keySet())
                setVersion(CoreDocument.DOCUMENT_API_LEVEL, profileMask, opsMap)
                addFloat(targetVarId, 0f)
                addAnimatedFloat(
                    exprVarId,
                    boxId.toFloat(),
                    PROPERTY_PRESSED.toFloat(),
                    -1f,
                    AnimatedFloatExpression.P_DEREF,
                )
                addRootStart()
                addBoxStart(
                    /* componentId = */ boxId,
                    /* animationId = */ -1,
                    /* horizontal = */ 0,
                    /* vertical = */ 0,
                )
                addContentStart()
                addPropertyBundleListenerOperation(SELF_COMPONENT_ID, intArrayOf(PROPERTY_PRESSED))
                addValueFloatExpressionChangeActionOperation(targetVarId, exprVarId)
                addContainerEnd() // listener
                addContainerEnd() // box content
                addContainerEnd() // box
                addContainerEnd() // root
            }

        doc.initFromBuffer(buffer)
        val headless = HeadlessRemoteContext()
        doc.initializeContext(headless)

        // Before PROPERTY_PRESSED is set, P_DEREF falls back to defaultValue (-1f).
        assertThat(headless.getFloat(exprVarId)).isEqualTo(-1f)
        assertThat(headless.getFloat(targetVarId)).isEqualTo(0f)

        val bundle = doc.getComponent(boxId)!!.propertyBundle!!
        bundle.setValue(headless, PROPERTY_PRESSED, 1)
        assertThat(headless.getFloat(targetVarId)).isEqualTo(1f)

        bundle.setValue(headless, PROPERTY_PRESSED, 0)
        assertThat(headless.getFloat(targetVarId)).isEqualTo(0f)
    }

    private fun box(id: Int) = BoxLayout(null, id, -1, 0f, 0f, 100f, 50f, 0, 0)

    /** Puts the boxes in a root, and makes a document with that root that the context knows. */
    private fun documentWith(vararg boxes: BoxLayout) {
        val root =
            RootLayoutComponent(0, 0f, 0f, 100f, 300f, null, 0).apply {
                for (box in boxes) {
                    addChild(context, box)
                }
            }
        context.useDocument(
            object : CoreDocument() {
                override fun getRootLayoutComponent(): RootLayoutComponent = root

                override fun getComponent(id: Int): Component? = root.getComponent(id)
            }
        )
    }

    /** A context that keeps the integer variables and loaded texts, and records each load. */
    private class IntegerContext : PointerInputTestContext() {
        val integers = HashMap<Int, Int>()
        val texts = HashMap<Int, String>()
        val loads = mutableListOf<Int>()

        fun useDocument(document: CoreDocument) {
            mDocument = document
        }

        override fun loadText(id: Int, text: String) {
            texts[id] = text
        }

        override fun getText(id: Int): String? = texts[id]

        override fun loadInteger(id: Int, value: Int) {
            loads.add(id)
            integers[id] = value
        }

        override fun overrideInteger(id: Int, value: Int) {
            loads.add(id)
            integers[id] = value
        }

        override fun getInteger(id: Int): Int = integers[id] ?: 0
    }

    private class RecordingAction(private val onRun: (RemoteContext, CoreDocument) -> Unit) :
        Operation(), ActionOperation {
        override fun write(buffer: WireBuffer) {}

        override fun apply(context: RemoteContext) {}

        override fun deepToString(indent: String): String = "${indent}RecordingAction"

        override fun runAction(context: RemoteContext, document: CoreDocument) {
            onRun(context, document)
        }

        override fun serializeToString(indent: Int, serializer: StringSerializer) {
            serializer.append(indent, "RECORDING_ACTION")
        }

        override fun serialize(serializer: MapSerializer) {}
    }

    private class RecordingMapSerializer : MapSerializer {
        val values = mutableMapOf<String, Any?>()

        override fun addType(type: String) = record("type_name", type)

        override fun addFloatExpressionSrc(key: String, value: FloatArray) =
            record(key, value.toList())

        override fun addIntExpressionSrc(key: String, value: IntArray, mask: Int) =
            record(key, value.toList())

        override fun addPath(key: String, path: FloatArray) = record(key, path.toList())

        override fun addTags(vararg value: SerializeTags) = record("tags", value.toList())

        override fun <T> add(key: String, value: List<T>?) = record(key, value)

        override fun <T> add(key: String, value: Map<String, T>?) = record(key, value)

        override fun add(key: String, value: Serializable?) = record(key, value)

        override fun add(key: String, value: String?) = record(key, value)

        override fun add(key: String, a: Float, r: Float, g: Float, b: Float) =
            record(key, listOf(a, r, g, b))

        override fun add(key: String, id: Float, value: Float) = record(key, listOf(id, value))

        override fun add(key: String, value: Byte?) = record(key, value)

        override fun add(key: String, value: Short?) = record(key, value)

        override fun add(key: String, value: Int?) = record(key, value)

        override fun add(key: String, value: Long?) = record(key, value)

        override fun add(key: String, value: Float?) = record(key, value)

        override fun add(key: String, value: Double?) = record(key, value)

        override fun add(key: String, value: Boolean?) = record(key, value)

        override fun <T : Enum<T>> add(key: String, value: Enum<T>?) = record(key, value)

        private fun record(key: String, value: Any?): MapSerializer {
            values[key] = value
            return this
        }
    }
}
