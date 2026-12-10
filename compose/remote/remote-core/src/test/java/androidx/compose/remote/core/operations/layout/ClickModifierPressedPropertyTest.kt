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
import androidx.compose.remote.core.input.PointerInputEvent
import androidx.compose.remote.core.input.PointerInputRouter
import androidx.compose.remote.core.input.PointerInputRouter.POINTER_PASS_MAIN
import androidx.compose.remote.core.input.PointerInputRouter.POINTER_SUBTYPE_CANCEL
import androidx.compose.remote.core.input.PointerInputRouter.POINTER_SUBTYPE_DOWN
import androidx.compose.remote.core.input.PointerInputRouter.POINTER_SUBTYPE_MOVE
import androidx.compose.remote.core.input.PointerInputRouter.POINTER_SUBTYPE_UP
import androidx.compose.remote.core.input.addChild
import androidx.compose.remote.core.input.pointerEvent
import androidx.compose.remote.core.operations.CountingAction
import androidx.compose.remote.core.operations.PointerInputTestContext
import androidx.compose.remote.core.operations.layout.PropertyKeys.PROPERTY_PRESSED
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import com.google.common.truth.Truth.assertThat
import kotlin.test.Test

/** [ClickModifierOperation2] keeps its pressed state in the property bundle of its component. */
class ClickModifierPressedPropertyTest {

    private val context = PointerInputTestContext()
    private val router = PointerInputRouter()

    // Root(100x300) > Box(100x50, clickable).
    private val click = CountingAction()
    private val clickModifier = ClickModifierOperation2().apply { mList.add(click) }
    private val box =
        BoxLayout(null, 1, 0, 0f, 0f, 100f, 50f, 0, 0).apply { mList.add(clickModifier) }
    private val root =
        RootLayoutComponent(0, 0f, 0f, 100f, 300f, null, 0).apply { addChild(context, box) }
    private val document = documentOf(root)

    @Test
    fun `the component of a click modifier has no bundle before the first press`() {
        // Act
        val bundle = box.propertyBundle

        // Assert
        assertThat(bundle).isNull()
    }

    @Test
    fun `a down makes a bundle and sets the pressed property`() {
        // Act
        route(POINTER_SUBTYPE_DOWN, x = 50f, y = 25f)

        // Assert
        assertThat(box.propertyBundle?.getValue(PROPERTY_PRESSED)).isEqualTo(1)
        assertThat(click.count).isEqualTo(0)
    }

    @Test
    fun `an up after a down clears the pressed property and runs the click`() {
        // Arrange
        route(POINTER_SUBTYPE_DOWN, x = 50f, y = 25f)

        // Act
        route(POINTER_SUBTYPE_UP, x = 50f, y = 25f)

        // Assert
        assertThat(box.propertyBundle?.getValue(PROPERTY_PRESSED)).isEqualTo(0)
        assertThat(click.count).isEqualTo(1)
    }

    @Test
    fun `an up with no down before it does not make a bundle`() {
        // Act
        route(POINTER_SUBTYPE_UP, x = 50f, y = 25f)

        // Assert
        assertThat(box.propertyBundle).isNull()
        assertThat(click.count).isEqualTo(0)
    }

    @Test
    fun `a cancel clears the pressed property and there is no click`() {
        // Arrange
        route(POINTER_SUBTYPE_DOWN, x = 50f, y = 25f)

        // Act
        route(POINTER_SUBTYPE_CANCEL, x = 50f, y = 25f)

        // Assert
        assertThat(isPressed(box)).isFalse()
        assertThat(click.count).isEqualTo(0)
    }

    @Test
    fun `a move out of the box clears the pressed property and the up does not click`() {
        // Arrange
        route(POINTER_SUBTYPE_DOWN, x = 50f, y = 25f)

        // Act
        route(POINTER_SUBTYPE_MOVE, x = 50f, y = 200f)
        val pressedAfterMove = isPressed(box)
        route(POINTER_SUBTYPE_UP, x = 50f, y = 200f)

        // Assert
        assertThat(pressedAfterMove).isFalse()
        assertThat(click.count).isEqualTo(0)
    }

    @Test
    fun `a move that something else consumed clears the pressed property`() {
        // Arrange - The move is given to the modifier directly, already consumed.
        route(POINTER_SUBTYPE_DOWN, x = 50f, y = 25f)
        val consumedMove =
            mainPassEvent(POINTER_SUBTYPE_MOVE, x = 50f, y = 25f).apply { markConsumed() }

        // Act
        clickModifier.onEvent(context, document, consumedMove)

        // Assert
        assertThat(isPressed(box)).isFalse()
    }

    @Test
    fun `the pressed property is written into the bundle the document gave the component`() {
        // Arrange - Root(100x300) > Box(100x50, clickable, with a bundle that has one property).
        val declared = PropertyBundleModifierOperation(7, 0, intArrayOf(15), intArrayOf(99))
        val boxWithBundle =
            BoxLayout(null, 1, 0, 0f, 0f, 100f, 50f, 0, 0).apply {
                mList.add(declared)
                mList.add(ClickModifierOperation2())
            }
        val rootWithBundle =
            RootLayoutComponent(0, 0f, 0f, 100f, 300f, null, 0).apply {
                addChild(context, boxWithBundle)
            }

        // Act
        router.routeEvent(
            context,
            documentOf(rootWithBundle),
            pointerEvent(POINTER_SUBTYPE_DOWN, 50f, 25f),
        )

        // Assert
        assertThat(boxWithBundle.propertyBundle).isSameInstanceAs(declared)
        assertThat(declared.getValue(PROPERTY_PRESSED)).isEqualTo(1)
        assertThat(declared.getValue(15)).isEqualTo(99)
    }

    @Test
    fun `a press on a component with a full bundle does not throw and does not click`() {
        // Arrange - The bundle of the box has the most properties a bundle can have, and none of
        // them is the pressed property, so there is no room to keep the press in.
        val ids = IntArray(Limits.MAX_PROPERTY_BUNDLE_ENTRIES) { 1000 + it }
        val full = PropertyBundleModifierOperation(7, 0, ids, IntArray(ids.size))
        val action = CountingAction()
        val fullBox =
            BoxLayout(null, 1, 0, 0f, 0f, 100f, 50f, 0, 0).apply {
                mList.add(full)
                mList.add(ClickModifierOperation2().apply { mList.add(action) })
            }
        val fullRoot =
            RootLayoutComponent(0, 0f, 0f, 100f, 300f, null, 0).apply { addChild(context, fullBox) }
        val fullDocument = documentOf(fullRoot)

        // Act
        router.routeEvent(context, fullDocument, pointerEvent(POINTER_SUBTYPE_DOWN, 50f, 25f))
        router.routeEvent(context, fullDocument, pointerEvent(POINTER_SUBTYPE_UP, 50f, 25f))

        // Assert
        assertThat(full.hasProperty(PROPERTY_PRESSED)).isFalse()
        assertThat(action.count).isEqualTo(0)
    }

    @Test
    fun `a click modifier that was not laid out does not click`() {
        // Arrange - This modifier is in no component, so it has no bundle to keep the press in.
        val action = CountingAction()
        val modifier = ClickModifierOperation2().apply { mList.add(action) }

        // Act
        modifier.onEvent(context, document, mainPassEvent(POINTER_SUBTYPE_DOWN, x = 50f, y = 25f))
        modifier.onEvent(context, document, mainPassEvent(POINTER_SUBTYPE_UP, x = 50f, y = 25f))

        // Assert
        assertThat(action.count).isEqualTo(0)
    }

    @Test
    fun `pressing and releasing notifies property listeners right away`() {
        // Arrange
        val changes = mutableListOf<Int>()
        box.getOrCreatePropertyBundle().addListener(PROPERTY_PRESSED) { _, _, value ->
            changes.add(value)
        }

        // Act
        route(POINTER_SUBTYPE_DOWN, x = 50f, y = 25f)
        route(POINTER_SUBTYPE_UP, x = 50f, y = 25f)

        // Assert
        assertThat(changes).containsExactly(1, 0).inOrder()
    }

    private fun route(subtype: Int, x: Float, y: Float) {
        router.routeEvent(context, document, pointerEvent(subtype, x, y))
    }

    private fun documentOf(root: RootLayoutComponent): CoreDocument =
        object : CoreDocument() {
            override fun getRootLayoutComponent(): RootLayoutComponent = root
        }

    /** An event in the main pass, to give to a modifier directly, without the router. */
    private fun mainPassEvent(subtype: Int, x: Float, y: Float): PointerInputEvent =
        PointerInputEvent.obtain().apply {
            setPass(POINTER_PASS_MAIN)
            setSubtype(subtype)
            data[1] = x
            data[2] = y
        }

    private fun isPressed(component: Component): Boolean =
        component.propertyBundle?.getValue(PROPERTY_PRESSED, 0) == 1
}
