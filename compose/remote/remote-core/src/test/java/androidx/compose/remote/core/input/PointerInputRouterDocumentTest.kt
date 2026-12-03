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

package androidx.compose.remote.core.input

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.PaintContext
import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.WireBuffer
import androidx.compose.remote.core.events.Event
import androidx.compose.remote.core.events.EventHandler
import androidx.compose.remote.core.input.PointerInputRouter.EVENT_TYPE_POINTER
import androidx.compose.remote.core.input.PointerInputRouter.POINTER_PASS_FINAL
import androidx.compose.remote.core.input.PointerInputRouter.POINTER_PASS_INITIAL
import androidx.compose.remote.core.input.PointerInputRouter.POINTER_PASS_MAIN
import androidx.compose.remote.core.input.PointerInputRouter.POINTER_STATUS_CONSUMED
import androidx.compose.remote.core.input.PointerInputRouter.POINTER_STATUS_DISPATCHED
import androidx.compose.remote.core.input.PointerInputRouter.POINTER_STATUS_NOT_CONSUMED
import androidx.compose.remote.core.input.PointerInputRouter.POINTER_SUBTYPE_DOWN
import androidx.compose.remote.core.input.PointerInputRouter.POINTER_SUBTYPE_MOVE
import androidx.compose.remote.core.input.PointerInputRouter.POINTER_SUBTYPE_UP
import androidx.compose.remote.core.operations.CountingAction
import androidx.compose.remote.core.operations.PointerInputTestContext
import androidx.compose.remote.core.operations.layout.ClickModifierOperation2
import androidx.compose.remote.core.operations.layout.RootLayoutComponent
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.LayoutManager
import androidx.compose.remote.core.operations.layout.measure.MeasurePass
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.EventHandlerModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.HeightModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.PaddingModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.RippleModifierOperation2
import androidx.compose.remote.core.operations.layout.modifiers.WidthModifierOperation
import com.google.common.truth.Truth.assertThat
import kotlin.test.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

/**
 * One [PointerInputRouter] serves every document that a player shows. It must send the events to
 * the document it is given, cope with a document that has no layout, and call the handlers of the
 * root component once.
 */
class PointerInputRouterDocumentTest {

    private val context = PointerInputTestContext()
    private val router = PointerInputRouter()

    @Test
    fun `tap after the document is replaced clicks in the new document`() {
        // Arrange - Two documents, each one: Root(100x300) > Box(100x50, clickable).
        val click1 = CountingAction()
        val root1 =
            RootLayoutComponent(0, 0f, 0f, 100f, 300f, null, 0).apply {
                addChild(
                    context,
                    BoxLayout(null, 1, 0, 0f, 0f, 100f, 50f, 0, 0).apply {
                        mList.add(ClickModifierOperation2().apply { mList.add(click1) })
                    },
                )
            }
        val document1 =
            object : CoreDocument() {
                override fun getRootLayoutComponent(): RootLayoutComponent = root1
            }
        val click2 = CountingAction()
        val root2 =
            RootLayoutComponent(0, 0f, 0f, 100f, 300f, null, 0).apply {
                addChild(
                    context,
                    BoxLayout(null, 1, 0, 0f, 0f, 100f, 50f, 0, 0).apply {
                        mList.add(ClickModifierOperation2().apply { mList.add(click2) })
                    },
                )
            }
        val document2 =
            object : CoreDocument() {
                override fun getRootLayoutComponent(): RootLayoutComponent = root2
            }
        router.routeEvent(context, document1, pointerEvent(POINTER_SUBTYPE_DOWN, x = 50f, y = 25f))
        router.routeEvent(context, document1, pointerEvent(POINTER_SUBTYPE_UP, x = 50f, y = 25f))

        // Act.
        router.routeEvent(context, document2, pointerEvent(POINTER_SUBTYPE_DOWN, x = 50f, y = 25f))
        router.routeEvent(context, document2, pointerEvent(POINTER_SUBTYPE_UP, x = 50f, y = 25f))

        // Assert.
        assertThat(click1.count).isEqualTo(1)
        assertThat(click2.count).isEqualTo(1)
    }

    @Test
    fun `document replaced while the pointer is down gets a new gesture`() {
        // Arrange - Two documents, each one: Root(100x300) > Box(100x50, clickable).
        val click1 = CountingAction()
        val root1 =
            RootLayoutComponent(0, 0f, 0f, 100f, 300f, null, 0).apply {
                addChild(
                    context,
                    BoxLayout(null, 1, 0, 0f, 0f, 100f, 50f, 0, 0).apply {
                        mList.add(ClickModifierOperation2().apply { mList.add(click1) })
                    },
                )
            }
        val document1 =
            object : CoreDocument() {
                override fun getRootLayoutComponent(): RootLayoutComponent = root1
            }
        val click2 = CountingAction()
        val root2 =
            RootLayoutComponent(0, 0f, 0f, 100f, 300f, null, 0).apply {
                addChild(
                    context,
                    BoxLayout(null, 1, 0, 0f, 0f, 100f, 50f, 0, 0).apply {
                        mList.add(ClickModifierOperation2().apply { mList.add(click2) })
                    },
                )
            }
        val document2 =
            object : CoreDocument() {
                override fun getRootLayoutComponent(): RootLayoutComponent = root2
            }
        router.routeEvent(
            context,
            document1,
            pointerEvent(POINTER_SUBTYPE_DOWN, x = 50f, y = 25f),
        )

        // Act - The up of the press that started on the first document.
        router.routeEvent(
            context,
            document2,
            pointerEvent(POINTER_SUBTYPE_UP, x = 50f, y = 25f),
        )
        router.routeEvent(context, document2, pointerEvent(POINTER_SUBTYPE_DOWN, x = 50f, y = 25f))
        router.routeEvent(context, document2, pointerEvent(POINTER_SUBTYPE_UP, x = 50f, y = 25f))

        // Assert.
        assertThat(click1.count).isEqualTo(0)
        assertThat(click2.count).isEqualTo(1)
    }

    @Test
    fun `document without a layout is neither dispatched nor consumed`() {
        // Arrange.
        val document = CoreDocument()

        // Act.
        val statuses =
            listOf(POINTER_SUBTYPE_DOWN, POINTER_SUBTYPE_MOVE, POINTER_SUBTYPE_UP).map {
                router.routeEvent(context, document, pointerEvent(it, x = 50f, y = 25f))
            }

        // Assert.
        for (status in statuses) {
            assertThat(status and (POINTER_STATUS_DISPATCHED or POINTER_STATUS_CONSUMED))
                .isEqualTo(0)
        }
    }

    @Test
    fun `tap after a document without a layout clicks`() {
        // Arrange - Root(100x300) > Box(100x50, clickable).
        val click = CountingAction()
        val root =
            RootLayoutComponent(0, 0f, 0f, 100f, 300f, null, 0).apply {
                addChild(
                    context,
                    BoxLayout(null, 1, 0, 0f, 0f, 100f, 50f, 0, 0).apply {
                        mList.add(ClickModifierOperation2().apply { mList.add(click) })
                    },
                )
            }
        val document =
            object : CoreDocument() {
                override fun getRootLayoutComponent(): RootLayoutComponent = root
            }
        val emptyDocument = CoreDocument()
        router.routeEvent(
            context,
            emptyDocument,
            pointerEvent(POINTER_SUBTYPE_DOWN, x = 50f, y = 25f),
        )
        router.routeEvent(
            context,
            emptyDocument,
            pointerEvent(POINTER_SUBTYPE_UP, x = 50f, y = 25f),
        )

        // Act.
        router.routeEvent(context, document, pointerEvent(POINTER_SUBTYPE_DOWN, x = 50f, y = 25f))
        router.routeEvent(context, document, pointerEvent(POINTER_SUBTYPE_UP, x = 50f, y = 25f))

        // Assert.
        assertThat(click.count).isEqualTo(1)
    }

    @Test
    fun `handler on the root component gets every pass once`() {
        // Arrange - Root(100x300) with a handler of its own.
        val handler = PassRecordingHandler()
        val root =
            RootLayoutComponent(0, 0f, 0f, 100f, 300f, null, 0).apply {
                mList.add(handler)
            }
        val document =
            object : CoreDocument() {
                override fun getRootLayoutComponent(): RootLayoutComponent = root
            }

        // Act.
        router.routeEvent(context, document, pointerEvent(POINTER_SUBTYPE_DOWN, x = 50f, y = 25f))

        // Assert.
        assertThat(handler.passes)
            .containsExactly(POINTER_PASS_INITIAL, POINTER_PASS_MAIN, POINTER_PASS_FINAL)
            .inOrder()
    }

    @Test
    fun `eventHandler with padding hits padding and uses outer origin`() {
        // Arrange - Root(100x100) > Box(100x100, padding(20), onPointer(DOWN -> xId, yId)).
        val xId = 101
        val yId = 102
        val downFilter =
            MetadataUtil.pack(POINTER_PASS_MAIN, POINTER_SUBTYPE_DOWN, POINTER_STATUS_NOT_CONSUMED)
        val box =
            BoxLayout(null, 1, 0, 0f, 0f, 0f, 0f, 0, 0).apply {
                mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f))
                mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 100f))
                mList.add(PaddingModifierOperation(20f, 20f, 20f, 20f))
                mList.add(
                    EventHandlerModifierOperation(
                        EVENT_TYPE_POINTER,
                        downFilter,
                        POINTER_STATUS_NOT_CONSUMED,
                        intArrayOf(0, xId, yId),
                        null,
                    )
                )
            }
        val document = measureCompositionalBox(box)

        // Act - Tap inside the 20px padding.
        router.routeEvent(context, document, pointerEvent(POINTER_SUBTYPE_DOWN, x = 10f, y = 15f))
        router.routeEvent(context, document, pointerEvent(POINTER_SUBTYPE_UP, x = 10f, y = 15f))

        // Assert - EventHandlerModifierOperation receives component outer-bounds coordinates.
        assertThat(context.getFloat(xId)).isEqualTo(10f)
        assertThat(context.getFloat(yId)).isEqualTo(15f)
    }

    @Test
    fun `decorator ripple after padding uses modifier frame`() {
        // Arrange - Root(100x100) > Box(100x100, padding(20), ripple).
        val ripple = RippleModifierOperation2()
        val box =
            BoxLayout(null, 1, 0, 0f, 0f, 0f, 0f, 0, 0).apply {
                mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f))
                mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 100f))
                mList.add(PaddingModifierOperation(20f, 20f, 20f, 20f))
                mList.add(ripple)
            }
        val document = measureCompositionalBox(box)

        // Act 1 - Tap inside the 20px padding (outside the 60x60 ripple frame).
        router.routeEvent(context, document, pointerEvent(POINTER_SUBTYPE_DOWN, x = 10f, y = 15f))
        router.routeEvent(context, document, pointerEvent(POINTER_SUBTYPE_UP, x = 10f, y = 15f))
        assertThat(ripple.isRippleActive).isFalse()

        // Act 2 - Tap inside the padded ripple frame.
        router.routeEvent(context, document, pointerEvent(POINTER_SUBTYPE_DOWN, x = 50f, y = 55f))
        assertThat(ripple.isRippleActive).isTrue()
        assertThat(ripple.isPointerDown).isTrue()
        router.routeEvent(context, document, pointerEvent(POINTER_SUBTYPE_UP, x = 50f, y = 55f))
    }

    // ------------------------------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------------------------------

    private fun measureCompositionalBox(box: BoxLayout): CoreDocument {
        val root =
            RootLayoutComponent(0, 0f, 0f, 100f, 100f, null, 0).apply {
                box.setParent(this)
                box.inflate()
                mList.add(box)
            }
        val document =
            object : CoreDocument() {
                    override fun getRootLayoutComponent(): RootLayoutComponent = root
                }
                .apply { setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE) }
        context.setDocument(document)
        context.setTouchVersion(LayoutManager.FIX_TOUCH_EVENT)
        val paintContext =
            mock<PaintContext> {
                on { context } doReturn this@PointerInputRouterDocumentTest.context
                on { getMeasureVersion() } doReturn LayoutManager.COMPOSITIONAL_MEASURE
            }
        context.setPaintContext(paintContext)
        root.setDocument(document)
        root.inflate()
        val measure = MeasurePass()
        box.measure(paintContext, 0f, 100f, 0f, 100f, measure)
        box.layout(context, measure)
        assertThat(box.componentModifiers.hasLayoutFrames()).isTrue()
        return document
    }

    /** A pointer event handler that records the pass of each event it gets. */
    private class PassRecordingHandler : Operation(), EventHandler {
        val passes = mutableListOf<Int>()

        override fun matchesEvent(eventType: Int): Boolean = eventType == EVENT_TYPE_POINTER

        override fun onEvent(context: RemoteContext, document: CoreDocument, event: Event): Int {
            passes.add(MetadataUtil.unpackPass(event.metadata))
            return POINTER_STATUS_NOT_CONSUMED
        }

        override fun write(buffer: WireBuffer) {}

        override fun apply(context: RemoteContext) {}

        override fun deepToString(indent: String): String = "PassRecordingHandler"
    }
}
