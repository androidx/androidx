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

package androidx.compose.ui.draganddrop

import android.content.ClipData
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Point
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tests that [AndroidDragAndDropManager.requestDragAndDropTransfer] starts platform drags on the
 * provided [View] with the provided [Density], independent of `AndroidComposeView`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, minSdk = 29)
class AndroidDragAndDropManagerTest {
    @get:Rule val rule = createComposeRule()

    private val view: View = mock()
    private var densityReads = 0
    private var density = Density(density = 2f, fontScale = 2f)
    private val manager =
        AndroidDragAndDropManager(
            view = view,
            density = {
                densityReads++
                density
            },
        )

    private val transferData =
        DragAndDropTransferData(
            clipData = ClipData.newPlainText("label", "text"),
            localState = "localState",
            flags = View.DRAG_FLAG_GLOBAL,
        )

    @Test
    fun requestDragAndDropTransfer_startsDragOnView() {
        whenever(view.startDragAndDrop(any(), any(), anyOrNull(), any())).thenReturn(true)
        var result: Boolean? = null
        val node =
            setSourceContent(
                DragAndDropNode(
                    onStartTransfer = {
                        result = startDragAndDropTransfer(transferData, Size(10f, 20f)) {}
                    }
                )
            )

        rule.runOnIdle { manager.requestDragAndDropTransfer(node, Offset.Unspecified) }

        assertThat(result).isTrue()
        verify(view)
            .startDragAndDrop(
                eq(transferData.clipData),
                any<ComposeDragShadowBuilder>(),
                eq("localState"),
                eq(View.DRAG_FLAG_GLOBAL),
            )
    }

    @Test
    fun requestDragAndDropTransfer_shadowUsesProvidedDensity() {
        val shadowCaptor = argumentCaptor<View.DragShadowBuilder>()
        whenever(view.startDragAndDrop(any(), shadowCaptor.capture(), anyOrNull(), any()))
            .thenReturn(true)
        var drawnDensity = 0f
        var drawnFontScale = 0f
        var drawnTextSizePx = 0f
        val node =
            setSourceContent(
                DragAndDropNode(
                    onStartTransfer = {
                        startDragAndDropTransfer(transferData, Size(10f, 20f)) {
                            drawnDensity = density
                            drawnFontScale = fontScale
                            drawnTextSizePx = 16.sp.toPx()
                        }
                    }
                )
            )

        rule.runOnIdle { manager.requestDragAndDropTransfer(node, Offset.Unspecified) }

        val shadowBuilder = shadowCaptor.firstValue
        val shadowSize = Point()
        shadowBuilder.onProvideShadowMetrics(shadowSize, Point())
        // decorationSize is in px; the shadow size round-trips through the provided density.
        assertThat(shadowSize).isEqualTo(Point(10, 20))
        val bitmap = Bitmap.createBitmap(10, 20, Bitmap.Config.ARGB_8888)
        shadowBuilder.onDrawShadow(AndroidCanvas(bitmap))
        assertThat(drawnDensity).isEqualTo(2f)
        assertThat(drawnFontScale).isEqualTo(2f)
        assertThat(drawnTextSizePx).isEqualTo(density.run { 16.sp.toPx() })
    }

    @Test
    fun density_readOnlyWhenTransferStarts() {
        whenever(view.startDragAndDrop(any(), any(), anyOrNull(), any())).thenReturn(true)
        val node =
            setSourceContent(
                DragAndDropNode(
                    onStartTransfer = { startDragAndDropTransfer(transferData, Size(10f, 20f)) {} }
                )
            )
        rule.runOnIdle { assertThat(densityReads).isEqualTo(0) }

        density = Density(density = 3f, fontScale = 1.5f)
        val shadowCaptor = argumentCaptor<View.DragShadowBuilder>()
        whenever(view.startDragAndDrop(any(), shadowCaptor.capture(), anyOrNull(), any()))
            .thenReturn(true)
        rule.runOnIdle { manager.requestDragAndDropTransfer(node, Offset.Unspecified) }

        assertThat(densityReads).isEqualTo(1)
        val shadowSize = Point()
        shadowCaptor.firstValue.onProvideShadowMetrics(shadowSize, Point())
        assertThat(shadowSize).isEqualTo(Point(10, 20))
    }

    @Test
    fun requestDragAndDropTransfer_viewRejectsDrag_continuesToNextSource() {
        whenever(view.startDragAndDrop(any(), any(), anyOrNull(), any())).thenReturn(false)
        val starts = mutableListOf<String>()
        val inner =
            DragAndDropNode(
                onStartTransfer = {
                    starts += "inner"
                    startDragAndDropTransfer(transferData, Size(10f, 20f)) {}
                }
            )
        val outer =
            DragAndDropNode(
                onStartTransfer = {
                    starts += "outer"
                    startDragAndDropTransfer(transferData, Size(10f, 20f)) {}
                }
            )
        rule.setContent {
            TestBox(NodeElement(outer)) { TestBox(NodeElement(inner)) }
        }

        rule.runOnIdle { manager.requestDragAndDropTransfer(outer, Offset.Unspecified) }

        assertThat(starts).containsExactly("outer", "inner").inOrder()
    }

    @Test
    fun requestDragAndDropTransfer_viewStartsDrag_stopsTraversal() {
        whenever(view.startDragAndDrop(any(), any(), anyOrNull(), any())).thenReturn(true)
        val starts = mutableListOf<String>()
        val inner =
            DragAndDropNode(
                onStartTransfer = {
                    starts += "inner"
                    startDragAndDropTransfer(transferData, Size(10f, 20f)) {}
                }
            )
        val outer =
            DragAndDropNode(
                onStartTransfer = {
                    starts += "outer"
                    startDragAndDropTransfer(transferData, Size(10f, 20f)) {}
                }
            )
        rule.setContent {
            TestBox(NodeElement(outer)) { TestBox(NodeElement(inner)) }
        }

        rule.runOnIdle { manager.requestDragAndDropTransfer(outer, Offset.Unspecified) }

        assertThat(starts).containsExactly("outer")
    }

    @Test
    fun requestDragAndDropTransfer_noStart_doesNotCallView() {
        val node = setSourceContent(DragAndDropNode(onStartTransfer = {}))

        rule.runOnIdle { manager.requestDragAndDropTransfer(node, Offset.Unspecified) }

        verify(view, never()).startDragAndDrop(anyOrNull(), anyOrNull(), anyOrNull(), any())
        assertThat(densityReads).isEqualTo(0)
    }

    private fun setSourceContent(node: DragAndDropNode): DragAndDropNode {
        rule.setContent { TestBox(NodeElement(node)) }
        rule.waitForIdle()
        return node
    }

    @Composable
    private fun TestBox(modifier: Modifier, content: @Composable () -> Unit = {}) {
        Layout(content, modifier) { measurables, _ ->
            val placeables = measurables.map { it.measure(Constraints.fixed(50, 50)) }
            layout(50, 50) { placeables.forEach { it.place(0, 0) } }
        }
    }

    private class NodeElement(private val node: DragAndDropNode) :
        ModifierNodeElement<DragAndDropNode>() {
        override fun create() = node

        override fun update(node: DragAndDropNode) = Unit

        override fun InspectorInfo.inspectableProperties() {
            name = "testDragAndDropNode"
        }

        override fun hashCode(): Int = node.hashCode()

        override fun equals(other: Any?) = other is NodeElement && other.node === node
    }
}
