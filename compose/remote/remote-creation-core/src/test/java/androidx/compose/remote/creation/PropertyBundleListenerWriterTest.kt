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

package androidx.compose.remote.creation

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.Limits
import androidx.compose.remote.core.PaintContext
import androidx.compose.remote.core.RcPlatformServices
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.SystemInfo
import androidx.compose.remote.core.VariableSupport
import androidx.compose.remote.core.input.PointerInputEvent
import androidx.compose.remote.core.input.PointerInputRouter
import androidx.compose.remote.core.input.PointerInputRouter.POINTER_SUBTYPE_DOWN
import androidx.compose.remote.core.input.PointerInputRouter.POINTER_SUBTYPE_UP
import androidx.compose.remote.core.operations.FloatExpression
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.core.operations.ShaderData
import androidx.compose.remote.core.operations.TextData
import androidx.compose.remote.core.operations.Theme
import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.core.operations.layout.PropertyBundleListenerOperation
import androidx.compose.remote.core.operations.layout.PropertyKeys.FOCUSED
import androidx.compose.remote.core.operations.layout.PropertyKeys.PROPERTY_PRESSED
import androidx.compose.remote.core.operations.layout.RootLayoutComponent
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.modifiers.BackgroundModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.PaddingModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ValueIntegerChangeActionOperation
import androidx.compose.remote.core.operations.layout.modifiers.ValueIntegerExpressionChangeActionOperation
import androidx.compose.remote.core.operations.layout.modifiers.ValueStringChangeActionOperation
import androidx.compose.remote.core.operations.paint.PaintBundle
import androidx.compose.remote.core.operations.utilities.ArrayAccess
import androidx.compose.remote.core.operations.utilities.DataMap
import androidx.compose.remote.creation.actions.ValueIntegerChange
import androidx.compose.remote.creation.actions.ValueIntegerExpressionChange
import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcComponentId
import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.RcHeaderTag
import androidx.compose.remote.creation.dsl.RcInteger
import androidx.compose.remote.creation.dsl.RcProfile
import androidx.compose.remote.creation.dsl.RcText
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.componentId
import androidx.compose.remote.creation.dsl.createRcBuffer
import androidx.compose.remote.creation.dsl.onClick
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.propertyListener
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.modifiers.PropertyBundleListenerModifier
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.remote.creation.profile.Profile
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class PropertyBundleListenerWriterTest {

    private val displayInfo = CreationDisplayInfo(450, 450, 320)
    private val experimentalMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL

    @Test
    fun recordingModifier_propertyListener_returnsSelfAndAddsElement() {
        val keys = intArrayOf(PROPERTY_PRESSED, FOCUSED)
        val action = ValueIntegerChange(70, 1)
        val modifier = RecordingModifier()

        val returned = modifier.propertyListener(101, keys, action)
        keys[0] = 999

        assertThat(returned).isSameInstanceAs(modifier)
        val element = modifier.list.single() as PropertyBundleListenerModifier
        assertThat(element.componentId).isEqualTo(101)
        assertThat(element.propertyKeys)
            .asList()
            .containsExactly(PROPERTY_PRESSED, FOCUSED)
            .inOrder()
        assertThat(element.actions).containsExactly(action)
    }

    @Test
    fun recordingModifier_propertyListener_writesAListenerOfTheCurrentComponentIntoModifiers() {
        // Arrange
        val writer = createExperimentalWriter()

        // Act
        writer.root {
            writer.startBox(RecordingModifier().size(200).propertyListener(100))
            writer.endBox()
        }

        // Assert
        val box = parseDocument(writer).findBox()
        val listener = box.findListeners().single()
        assertThat(box.list.filterIsInstance<PropertyBundleListenerOperation>()).isEmpty()
        assertThat(listener.flags).isEqualTo(0.toShort())
        assertThat(listener.componentId)
            .isEqualTo(PropertyBundleListenerOperation.SELF_COMPONENT_ID)
        assertThat(listener.propertyKeys).asList().containsExactly(100)
    }

    @Test
    fun recordingModifier_propertyListener_withMultipleKeys_writesAllPropertyKeys() {
        // Arrange
        val writer = createExperimentalWriter()

        // Act
        writer.root {
            writer.startBox(
                RecordingModifier()
                    .size(200)
                    .propertyListener(intArrayOf(PROPERTY_PRESSED, FOCUSED, 100))
            )
            writer.endBox()
        }

        // Assert
        val listener = parseDocument(writer).findBox().findListeners().single()
        assertThat(listener.componentId)
            .isEqualTo(PropertyBundleListenerOperation.SELF_COMPONENT_ID)
        assertThat(listener.propertyKeys)
            .asList()
            .containsExactly(PROPERTY_PRESSED, FOCUSED, 100)
            .inOrder()
    }

    @Test
    fun recordingModifier_propertyListener_withAComponentId_writesThatIdAndPropertyKeys() {
        // Arrange
        val writer = createExperimentalWriter()

        // Act
        writer.root {
            writer.startBox(
                RecordingModifier()
                    .size(200)
                    .propertyListener(101, intArrayOf(PROPERTY_PRESSED, FOCUSED))
            )
            writer.endBox()
        }

        // Assert
        val listener = parseDocument(writer).findBox().findListeners().single()
        assertThat(listener.componentId).isEqualTo(101)
        assertThat(listener.propertyKeys)
            .asList()
            .containsExactly(PROPERTY_PRESSED, FOCUSED)
            .inOrder()
    }

    @Test
    fun recordingModifier_propertyListener_withActions_nestsActionsAndClosesContainer() {
        // Arrange
        val writer = createExperimentalWriter()
        val targetId = writer.addInteger(0).toVariableId()

        // Act
        writer.root {
            writer.startBox(
                RecordingModifier()
                    .size(200)
                    .propertyListener(PROPERTY_PRESSED, ValueIntegerChange(targetId, 7))
                    .propertyListener(100)
            )
            writer.endBox()
        }

        // Assert - Both listeners are sibling modifiers on the box; only the first has the action.
        val listeners = parseDocument(writer).findBox().findListeners()
        assertThat(listeners).hasSize(2)
        val action = listeners[0].list.single() as ValueIntegerChangeActionOperation
        assertThat(action.targetValueId).isEqualTo(targetId)
        assertThat(action.value).isEqualTo(7)
        assertThat(listeners[1].list).isEmpty()
    }

    @Test
    fun recordingModifier_propertyListener_chainsInOrderWithOtherModifiers() {
        // Arrange
        val writer = createExperimentalWriter()

        // Act
        writer.root {
            writer.startBox(
                RecordingModifier()
                    .padding(8)
                    .propertyListener(PROPERTY_PRESSED)
                    .background(0xFF00FF00.toInt())
            )
            writer.endBox()
        }

        // Assert
        val box = parseDocument(writer).findBox()
        assertThat(box.componentModifiers.modifiersList.map { it.javaClass })
            .containsExactly(
                PaddingModifierOperation::class.java,
                PropertyBundleListenerOperation::class.java,
                BackgroundModifierOperation::class.java,
            )
            .inOrder()
    }

    @Test
    fun writer_addPropertyBundleListenerOperation_overloadsDistinguishComponentIdAndKeys() {
        // Arrange
        val writer = createExperimentalWriter()

        // Act
        writer.root {
            writer.startBox(
                RecordingModifier().then { w ->
                    w.addPropertyBundleListenerOperation(10, 42)
                    w.addContainerEnd()
                    w.addPropertyBundleListenerOperation(11, intArrayOf(43, 44))
                    w.addContainerEnd()
                    w.addPropertyBundleListenerOperation(45)
                    w.addContainerEnd()
                    w.addPropertyBundleListenerOperation(intArrayOf(46, 47))
                    w.addContainerEnd()
                }
            )
            writer.endBox()
        }

        // Assert
        val listeners = parseDocument(writer).findBox().findListeners()
        assertThat(listeners).hasSize(4)
        assertThat(listeners[0].componentId).isEqualTo(10)
        assertThat(listeners[0].propertyKeys).asList().containsExactly(42)
        assertThat(listeners[1].componentId).isEqualTo(11)
        assertThat(listeners[1].propertyKeys).asList().containsExactly(43, 44).inOrder()
        assertThat(listeners[2].componentId)
            .isEqualTo(PropertyBundleListenerOperation.SELF_COMPONENT_ID)
        assertThat(listeners[2].propertyKeys).asList().containsExactly(45)
        assertThat(listeners[3].componentId)
            .isEqualTo(PropertyBundleListenerOperation.SELF_COMPONENT_ID)
        assertThat(listeners[3].propertyKeys).asList().containsExactly(46, 47).inOrder()
    }

    @Test
    fun pressingAndReleasingABox_runsActionToIncrementCounter() {
        // Arrange - Clickable box with a listener modifier that increments changeCountId.
        val writer = createExperimentalWriter(unifiedPointerInput = true)
        val changeCountId = writer.addInteger(0)
        val nextChangeCountId =
            writer.integerExpression(changeCountId, 1L, Rc.IntegerExpression.L_ADD)
        writer.root {
            writer.startBox(
                RecordingModifier()
                    .size(200)
                    .onClick()
                    .propertyListener(
                        PropertyBundleListenerOperation.SELF_COMPONENT_ID,
                        PROPERTY_PRESSED,
                        ValueIntegerExpressionChange(changeCountId, nextChangeCountId),
                    )
            )
            writer.endBox()
        }
        val doc = parseDocument(writer)
        val context = MinimalTestRemoteContext(displayInfo)
        val router = PointerInputRouter()
        doc.initializeContext(context)
        doc.paint(context, Theme.UNSPECIFIED)
        val countVarId = changeCountId.toVariableId()

        // Assert initial state before any interaction.
        assertThat(context.getInteger(countVarId)).isEqualTo(0)

        // Act & Assert - Press (0 -> 1) increments counter to 1.
        router.routeEvent(context, doc, pointerEvent(POINTER_SUBTYPE_DOWN, 50f, 50f))
        assertThat(context.getInteger(countVarId)).isEqualTo(1)

        // Act & Assert - Release (1 -> 0) increments counter to 2.
        router.routeEvent(context, doc, pointerEvent(POINTER_SUBTYPE_UP, 50f, 50f))
        assertThat(context.getInteger(countVarId)).isEqualTo(2)

        // Act & Assert - Second press (0 -> 1) increments counter to 3.
        router.routeEvent(context, doc, pointerEvent(POINTER_SUBTYPE_DOWN, 50f, 50f))
        assertThat(context.getInteger(countVarId)).isEqualTo(3)
    }

    @Test
    fun pressingABox_triggersListenerInAnotherBox() {
        // Arrange - Column > [watcher box (100x100) with listener modifier, clickable box
        // (200x200)].
        // The listener comes before the box it listens to.
        val writer = createExperimentalWriter(unifiedPointerInput = true)
        val clickableId = 101
        val changeCountId = writer.addInteger(0)
        val nextChangeCountId =
            writer.integerExpression(changeCountId, 1L, Rc.IntegerExpression.L_ADD)
        writer.root {
            writer.startColumn(RecordingModifier(), ColumnLayout.START, ColumnLayout.TOP)
            writer.startBox(
                RecordingModifier()
                    .size(100)
                    .propertyListener(
                        clickableId,
                        PROPERTY_PRESSED,
                        ValueIntegerExpressionChange(changeCountId, nextChangeCountId),
                    )
            )
            writer.endBox()
            writer.startBox(RecordingModifier().componentId(clickableId).size(200).onClick())
            writer.endBox()
            writer.endColumn()
        }
        val doc = parseDocument(writer)
        val context = MinimalTestRemoteContext(displayInfo)
        val router = PointerInputRouter()
        doc.initializeContext(context)
        doc.paint(context, Theme.UNSPECIFIED)
        val countVarId = changeCountId.toVariableId()

        // Act - Pointer goes down then up on the clickable box, below the watcher box.
        router.routeEvent(context, doc, pointerEvent(POINTER_SUBTYPE_DOWN, 50f, 200f))
        val afterDown = context.getInteger(countVarId)
        router.routeEvent(context, doc, pointerEvent(POINTER_SUBTYPE_UP, 50f, 200f))
        val afterUp = context.getInteger(countVarId)

        // Assert
        assertThat(afterDown).isEqualTo(1)
        assertThat(afterUp).isEqualTo(2)
    }

    @Test
    fun multiKeyListener_triggersWhenAnyListenedPropertyChanges() {
        // Arrange - Clickable box listening to both PROPERTY_PRESSED and FOCUSED.
        val writer = createExperimentalWriter(unifiedPointerInput = true)
        val changeCountId = writer.addInteger(0)
        val nextChangeCountId =
            writer.integerExpression(changeCountId, 1L, Rc.IntegerExpression.L_ADD)
        writer.root {
            writer.startBox(
                RecordingModifier()
                    .size(200)
                    .onClick()
                    .propertyListener(
                        intArrayOf(PROPERTY_PRESSED, FOCUSED),
                        ValueIntegerExpressionChange(changeCountId, nextChangeCountId),
                    )
            )
            writer.endBox()
        }
        val doc = parseDocument(writer)
        val context = MinimalTestRemoteContext(displayInfo)
        val router = PointerInputRouter()
        doc.initializeContext(context)
        doc.paint(context, Theme.UNSPECIFIED)
        val countVarId = changeCountId.toVariableId()
        val box = doc.findBox()

        // Act & Assert - Pointer press triggers via PROPERTY_PRESSED.
        router.routeEvent(context, doc, pointerEvent(POINTER_SUBTYPE_DOWN, 50f, 50f))
        assertThat(context.getInteger(countVarId)).isEqualTo(1)

        // Act & Assert - Changing FOCUSED also triggers the same listener.
        box.propertyBundle!!.setValue(context, FOCUSED, 1)
        assertThat(context.getInteger(countVarId)).isEqualTo(2)

        // Act & Assert - Changing an unrelated key does not trigger.
        box.propertyBundle!!.setValue(context, 999, 1)
        assertThat(context.getInteger(countVarId)).isEqualTo(2)
    }

    @Test
    fun dslPropertyListener_writesListenersOfCurrentAndOtherComponent() {
        // Act
        val bytes =
            createRcBuffer(
                RcProfile(experimentalProfile(), isExperimental = true),
                RcHeaderTag.docWidth(100),
                RcHeaderTag.docHeight(100),
            ) {
                Box(
                    modifier =
                        Modifier.propertyListener(PROPERTY_PRESSED, FOCUSED) {}
                            .propertyListener(100, component = RcComponentId.of(101)) {}
                ) {}
            }

        // Assert
        val box = parseDocument(bytes).findBox()
        assertThat(box.list.filterIsInstance<PropertyBundleListenerOperation>()).isEmpty()
        val listeners = box.findListeners()
        assertThat(listeners.map { it.componentId })
            .containsExactly(PropertyBundleListenerOperation.SELF_COMPONENT_ID, 101)
            .inOrder()
        assertThat(listeners[0].propertyKeys)
            .asList()
            .containsExactly(PROPERTY_PRESSED, FOCUSED)
            .inOrder()
        assertThat(listeners[1].propertyKeys).asList().containsExactly(100)
    }

    @Test
    fun dslPropertyListener_chainsWithOtherModifiersInOrder() {
        // Act
        val bytes =
            createRcBuffer(
                RcProfile(experimentalProfile(), isExperimental = true),
                RcHeaderTag.docWidth(100),
                RcHeaderTag.docHeight(100),
            ) {
                Box(
                    modifier =
                        Modifier.padding(4f)
                            .propertyListener(PROPERTY_PRESSED) {}
                            .background(0xFF0000FF.toInt())
                ) {}
            }

        // Assert
        val box = parseDocument(bytes).findBox()
        assertThat(box.componentModifiers.modifiersList.map { it.javaClass })
            .containsExactly(
                PaddingModifierOperation::class.java,
                PropertyBundleListenerOperation::class.java,
                BackgroundModifierOperation::class.java,
            )
            .inOrder()
    }

    @Test
    fun dslPropertyListener_withOnChange_runsActionsWhenAnyListenedPropertyChanges() {
        // Arrange
        var counter: RcInteger? = null
        val bytes =
            createRcBuffer(
                RcProfile(experimentalProfile(unifiedPointerInput = true), isExperimental = true),
                RcHeaderTag.docWidth(200),
                RcHeaderTag.docHeight(200),
                RcHeaderTag.raw(Header.FEATURE_UNIFIED_POINTER_INPUT, 1),
            ) {
                val count = remoteInteger(0)
                counter = count
                Box(
                    modifier =
                        Modifier.size(200f)
                            .onClick {}
                            .propertyListener(PROPERTY_PRESSED, FOCUSED) {
                                setValue(count, count + 1)
                            }
                ) {}
            }
        val doc = parseDocument(bytes)
        val box = doc.findBox()
        val listener = box.findListeners().single()
        assertThat(listener.list.single())
            .isInstanceOf(ValueIntegerExpressionChangeActionOperation::class.java)

        val context = MinimalTestRemoteContext(displayInfo)
        val router = PointerInputRouter()
        doc.initializeContext(context)
        doc.paint(context, Theme.UNSPECIFIED)
        val countVarId = counter!!.id.toVariableId()
        assertThat(context.getInteger(countVarId)).isEqualTo(0)

        // Act
        router.routeEvent(context, doc, pointerEvent(POINTER_SUBTYPE_DOWN, 50f, 50f))
        val afterDown = context.getInteger(countVarId)
        router.routeEvent(context, doc, pointerEvent(POINTER_SUBTYPE_UP, 50f, 50f))
        val afterUp = context.getInteger(countVarId)
        box.propertyBundle!!.setValue(context, FOCUSED, 1)
        val afterFocus = context.getInteger(countVarId)

        // Assert
        assertThat(afterDown).isEqualTo(1)
        assertThat(afterUp).isEqualTo(2)
        assertThat(afterFocus).isEqualTo(3)
    }

    @Test
    fun dslPropertyListener_withInlineTextData_loadsTextDuringDataPassAndRunsAction() {
        // Arrange
        var statusText: RcText? = null
        val bytes =
            createRcBuffer(
                RcProfile(experimentalProfile(unifiedPointerInput = true), isExperimental = true),
                RcHeaderTag.docWidth(200),
                RcHeaderTag.docHeight(200),
                RcHeaderTag.raw(Header.FEATURE_UNIFIED_POINTER_INPUT, 1),
            ) {
                val status = remoteText("idle")
                statusText = status
                Box(
                    modifier =
                        Modifier.size(200f)
                            .onClick {}
                            .propertyListener(PROPERTY_PRESSED) { setValue(status, "pressed") }
                ) {}
            }
        val doc = parseDocument(bytes)
        val box = doc.findBox()
        val nested = box.findListeners().single().list
        assertThat(nested.map { it.javaClass })
            .containsExactly(
                TextData::class.java,
                ValueStringChangeActionOperation::class.java,
            )
            .inOrder()
        val inlineTextId = (nested[0] as TextData).mTextId

        val context = MinimalTestRemoteContext(displayInfo)
        val router = PointerInputRouter()
        doc.initializeContext(context)
        doc.paint(context, Theme.UNSPECIFIED)

        // Assert - Inline TextData was loaded during initializeContext (DATA pass).
        assertThat(context.getText(inlineTextId)).isEqualTo("pressed")
        assertThat(context.getText(statusText!!.id)).isEqualTo("idle")

        // Act
        router.routeEvent(context, doc, pointerEvent(POINTER_SUBTYPE_DOWN, 50f, 50f))

        // Assert
        assertThat(context.getText(statusText!!.id)).isEqualTo("pressed")
    }

    @Test
    fun dslPropertyValue_withPropertyListener_readsPressedPropertyAndUpdatesColor() {
        // Arrange
        var pressedState: RcFloat? = null
        var boxColor: RcColor? = null
        val bytes =
            createRcBuffer(
                RcProfile(experimentalProfile(unifiedPointerInput = true), isExperimental = true),
                RcHeaderTag.docWidth(200),
                RcHeaderTag.docHeight(200),
                RcHeaderTag.raw(Header.FEATURE_UNIFIED_POINTER_INPUT, 1),
            ) {
                val boxId = RcComponentId.of(123)
                val pressedProp = global { propertyValue(boxId, PROPERTY_PRESSED, 0).flush() }
                val state = global { remoteFloat(0f) }
                val color = global {
                    remoteColorExpression(
                        alpha = 0xFF,
                        hue = state * (2f / 3f),
                        saturation = 1f,
                        value = 1f,
                    )
                }
                pressedState = state
                boxColor = color
                Box(
                    modifier =
                        Modifier.componentId(boxId)
                            .size(200f)
                            .background(color)
                            .onClick {}
                            .propertyListener(PROPERTY_PRESSED) { setValue(state, pressedProp) }
                ) {}
            }
        val doc = parseDocument(bytes)
        val context = MinimalTestRemoteContext(displayInfo)
        val router = PointerInputRouter()
        doc.initializeContext(context)
        doc.paint(context, Theme.UNSPECIFIED)
        val stateVarId = Utils.idFromNan(pressedState!!.toFloat())
        val colorId = boxColor!!.id

        assertThat(context.getFloat(stateVarId)).isEqualTo(0f)
        assertThat(context.getColor(colorId)).isEqualTo(0xFFFF0000.toInt())

        // Act & Assert - Pointer press updates state to 1f and color to blue.
        router.routeEvent(context, doc, pointerEvent(POINTER_SUBTYPE_DOWN, 50f, 50f))
        doc.paint(context, Theme.UNSPECIFIED)
        assertThat(context.getFloat(stateVarId)).isEqualTo(1f)
        assertThat(context.getColor(colorId)).isEqualTo(0xFF0000FF.toInt())

        // Act & Assert - Pointer release updates state to 0f and color back to red.
        router.routeEvent(context, doc, pointerEvent(POINTER_SUBTYPE_UP, 50f, 50f))
        doc.paint(context, Theme.UNSPECIFIED)
        assertThat(context.getFloat(stateVarId)).isEqualTo(0f)
        assertThat(context.getColor(colorId)).isEqualTo(0xFFFF0000.toInt())
    }

    @Test
    fun propertyListener_modifiersAndDsl_validatePropertyKeyCount() {
        val tooMany = IntArray(Limits.MAX_PROPERTY_BUNDLE_ENTRIES + 1)
        assertThrows(IllegalArgumentException::class.java) {
            RecordingModifier().propertyListener(IntArray(0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            RecordingModifier().propertyListener(tooMany)
        }
        assertThrows(IllegalArgumentException::class.java) {
            createRcBuffer(
                RcProfile(experimentalProfile(), isExperimental = true),
                RcHeaderTag.docWidth(100),
                RcHeaderTag.docHeight(100),
            ) {
                Box(modifier = Modifier.propertyListener {}) {}
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            createRcBuffer(
                RcProfile(experimentalProfile(), isExperimental = true),
                RcHeaderTag.docWidth(100),
                RcHeaderTag.docHeight(100),
            ) {
                Box(modifier = Modifier.propertyListener(*tooMany) {}) {}
            }
        }
    }

    private fun Long.toVariableId(): Int = (this - 0x100000000L).toInt()

    private fun CoreDocument.findBox(): BoxLayout =
        operations
            .filterIsInstance<RootLayoutComponent>()
            .single()
            .list
            .filterIsInstance<BoxLayout>()
            .single()

    private fun BoxLayout.findListeners(): List<PropertyBundleListenerOperation> =
        componentModifiers.modifiersList.filterIsInstance<PropertyBundleListenerOperation>()

    /** A pointer event, the way a player creates it before it routes it. */
    private fun pointerEvent(subtype: Int, x: Float, y: Float): PointerInputEvent =
        PointerInputEvent.obtain().apply {
            setPass(PointerInputRouter.POINTER_PASS_DISPATCH)
            setSubtype(subtype)
            data[0] = 0f
            data[1] = x
            data[2] = y
        }

    private fun experimentalProfile(unifiedPointerInput: Boolean = false): Profile =
        Profile(CoreDocument.DOCUMENT_API_LEVEL, experimentalMask, RcPlatformServices.None) {
            info,
            prof,
            _ ->
            RemoteComposeWriter(
                prof,
                RemoteComposeBuffer(),
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, info.width),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, info.height),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, experimentalMask),
                RemoteComposeWriter.hTag(
                    Header.FEATURE_UNIFIED_POINTER_INPUT,
                    if (unifiedPointerInput) 1 else 0,
                ),
            )
        }

    private fun createExperimentalWriter(
        unifiedPointerInput: Boolean = false
    ): RemoteComposeWriter = experimentalProfile(unifiedPointerInput).create(displayInfo, "test")

    private fun parseDocument(writer: RemoteComposeWriter): CoreDocument =
        parseDocument(writer.encodeToByteArray())

    private fun parseDocument(bytes: ByteArray): CoreDocument {
        val readBuffer = RemoteComposeBuffer()
        readBuffer.buffer.setSystemInfo(
            SystemInfo(CoreDocument.DOCUMENT_API_LEVEL, experimentalMask)
        )
        readBuffer.buffer.reset(bytes.size)
        for (b in bytes) {
            readBuffer.buffer.writeByte(b.toInt())
        }
        readBuffer.buffer.setIndex(0)
        return CoreDocument().apply { initFromBuffer(readBuffer) }
    }

    private class MinimalTestRemoteContext(displayInfo: CreationDisplayInfo) : RemoteContext() {
        private val namedIds = mutableMapOf<String, Int>()

        init {
            mWidth = displayInfo.width.toFloat()
            mHeight = displayInfo.height.toFloat()
            mPaintContext = MinimalTestPaintContext(this)
        }

        override fun loadPathData(instanceId: Int, winding: Int, floatPath: FloatArray) {}

        override fun getPathData(instanceId: Int): FloatArray? = null

        override fun loadVariableName(varName: String, varId: Int, varType: Int) {
            namedIds[varName] = varId
        }

        override fun loadColor(id: Int, color: Int) {
            mRemoteComposeState.updateColor(id, color)
        }

        override fun setNamedColorOverride(colorName: String, color: Int) {}

        override fun setNamedStringOverride(stringName: String, value: String) {}

        override fun clearNamedStringOverride(stringName: String) {}

        override fun setNamedBooleanOverride(booleanName: String, value: Boolean) {}

        override fun clearNamedBooleanOverride(booleanName: String) {}

        override fun setNamedIntegerOverride(integerName: String, value: Int) {
            namedIds[integerName]?.let { overrideInteger(it, value) }
        }

        override fun clearNamedIntegerOverride(integerName: String) {}

        override fun setNamedFloatOverride(floatName: String, value: Float) {}

        override fun clearNamedFloatOverride(floatName: String) {}

        override fun setNamedLong(name: String, value: Long) {}

        override fun setNamedDataOverride(dataName: String, value: Any) {}

        override fun clearNamedDataOverride(dataName: String) {}

        override fun addCollection(id: Int, collection: ArrayAccess) {
            mRemoteComposeState.addCollection(id, collection)
        }

        override fun putDataMap(id: Int, map: DataMap) {
            mRemoteComposeState.putDataMap(id, map)
        }

        override fun getDataMap(id: Int): DataMap? = mRemoteComposeState.getDataMap(id)

        override fun runAction(id: Int, metadata: String) {}

        override fun runNamedAction(id: Int, value: Any?) {}

        override fun putObject(id: Int, value: Any) {
            mRemoteComposeState.updateObject(id, value)
        }

        override fun getObject(id: Int): Any? = mRemoteComposeState.getObject(id)

        override fun hapticEffect(type: Int) {}

        override fun loadBitmap(
            imageId: Int,
            encoding: Short,
            type: Short,
            width: Int,
            height: Int,
            bitmap: ByteArray,
        ) {}

        override fun loadText(id: Int, text: String) {
            mRemoteComposeState.cacheData(id, text)
        }

        override fun getText(id: Int): String? = mRemoteComposeState.getFromId(id) as? String

        override fun loadFloat(id: Int, value: Float) {
            mRemoteComposeState.updateFloat(id, value)
        }

        override fun overrideFloat(id: Int, value: Float) {
            mRemoteComposeState.overrideFloat(id, value)
        }

        override fun loadInteger(id: Int, value: Int) {
            mRemoteComposeState.updateInteger(id, value)
        }

        override fun overrideInteger(id: Int, value: Int) {
            mRemoteComposeState.overrideInteger(id, value)
        }

        override fun overrideText(id: Int, valueId: Int) {
            getText(valueId)?.let { mRemoteComposeState.overrideData(id, it) }
        }

        override fun loadAnimatedFloat(id: Int, animatedFloat: FloatExpression) {
            mRemoteComposeState.cacheData(id, animatedFloat)
        }

        override fun loadShader(id: Int, value: ShaderData) {
            mRemoteComposeState.cacheData(id, value)
        }

        override fun getFloat(id: Int): Float = mRemoteComposeState.getFloat(id)

        override fun getInteger(id: Int): Int = mRemoteComposeState.getInteger(id)

        override fun getLong(id: Int): Long = 0L

        override fun getColor(id: Int): Int = mRemoteComposeState.getColor(id)

        override fun listensTo(id: Int, variableSupport: VariableSupport) {
            mRemoteComposeState.listenToVar(id, variableSupport)
        }

        override fun updateOps(): Int = mRemoteComposeState.getOpsToUpdate(this, currentTime)

        override fun getShader(id: Int): ShaderData? =
            mRemoteComposeState.getFromId(id) as? ShaderData

        override fun addClickArea(
            id: Int,
            contentDescriptionId: Int,
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            metadataId: Int,
        ) {}
    }

    private class MinimalTestPaintContext(context: RemoteContext) : PaintContext(context) {
        override fun drawBitmap(
            imageId: Int,
            srcLeft: Int,
            srcTop: Int,
            srcRight: Int,
            srcBottom: Int,
            dstLeft: Int,
            dstTop: Int,
            dstRight: Int,
            dstBottom: Int,
            cdId: Int,
        ) {}

        override fun scale(scaleX: Float, scaleY: Float) {}

        override fun translate(translateX: Float, translateY: Float) {}

        override fun drawArc(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            startAngle: Float,
            sweepAngle: Float,
        ) {}

        override fun drawSector(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            startAngle: Float,
            sweepAngle: Float,
        ) {}

        override fun drawBitmap(id: Int, left: Float, top: Float, right: Float, bottom: Float) {}

        override fun drawCircle(centerX: Float, centerY: Float, radius: Float) {}

        override fun drawLine(x1: Float, y1: Float, x2: Float, y2: Float) {}

        override fun drawOval(left: Float, top: Float, right: Float, bottom: Float) {}

        override fun drawPath(id: Int, start: Float, end: Float) {}

        override fun drawRect(left: Float, top: Float, right: Float, bottom: Float) {}

        override fun savePaint() {}

        override fun restorePaint() {}

        override fun replacePaint(paintBundle: PaintBundle) {}

        override fun drawRoundRect(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            radiusX: Float,
            radiusY: Float,
        ) {}

        override fun drawTextOnPath(textId: Int, pathId: Int, hOffset: Float, vOffset: Float) {}

        override fun getTextBounds(
            textId: Int,
            start: Int,
            end: Int,
            flags: Int,
            bounds: FloatArray,
        ) {}

        override fun layoutComplexText(
            textId: Int,
            start: Int,
            end: Int,
            alignment: Int,
            overflow: Int,
            maxLines: Int,
            maxWidth: Float,
            maxHeight: Float,
            letterSpacing: Float,
            lineHeightAdd: Float,
            lineHeightMultiplier: Float,
            lineBreakStrategy: Int,
            hyphenationFrequency: Int,
            justificationMode: Int,
            useUnderline: Boolean,
            strikethrough: Boolean,
            flags: Int,
        ): RcPlatformServices.ComputedTextLayout? = null

        override fun drawComplexText(computedTextLayout: RcPlatformServices.ComputedTextLayout?) {}

        override fun drawTextRun(
            textId: Int,
            start: Int,
            end: Int,
            contextStart: Int,
            contextEnd: Int,
            x: Float,
            y: Float,
            rtl: Boolean,
        ) {}

        override fun drawTweenPath(
            path1Id: Int,
            path2Id: Int,
            tween: Float,
            start: Float,
            end: Float,
        ) {}

        override fun tweenPath(out: Int, path1: Int, path2: Int, tween: Float) {}

        override fun combinePath(out: Int, path1: Int, path2: Int, operation: Byte) {}

        override fun applyPaint(mPaintData: PaintBundle) {}

        override fun matrixScale(scaleX: Float, scaleY: Float, centerX: Float, centerY: Float) {}

        override fun matrixTranslate(translateX: Float, translateY: Float) {}

        override fun matrixSkew(skewX: Float, skewY: Float) {}

        override fun matrixRotate(rotate: Float, pivotX: Float, pivotY: Float) {}

        override fun matrixSave() {}

        override fun matrixRestore() {}

        override fun clipRect(left: Float, top: Float, right: Float, bottom: Float) {}

        override fun clipPath(pathId: Int, regionOp: Int) {}

        override fun roundedClipRect(
            width: Float,
            height: Float,
            topStart: Float,
            topEnd: Float,
            bottomStart: Float,
            bottomEnd: Float,
        ) {}

        override fun reset() {}

        override fun startGraphicsLayer(w: Int, h: Int) {}

        override fun setGraphicsLayer(attributes: HashMap<Int?, in Any>) {}

        override fun endGraphicsLayer() {}

        override fun getText(id: Int): String? = null

        override fun matrixFromPath(pathId: Int, fraction: Float, vOffset: Float, flags: Int) {}

        override fun drawToBitmap(bitmapId: Int, mode: Int, color: Int) {}
    }
}
