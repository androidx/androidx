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

package androidx.compose.remote.core.operations.layout.managers

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.operations.Theme
import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.ContainerEnd
import androidx.compose.remote.core.operations.layout.LayoutComponent
import androidx.compose.remote.core.operations.layout.LayoutComponentContent
import androidx.compose.remote.core.operations.layout.RootLayoutComponent
import androidx.compose.remote.core.operations.layout.measure.MeasurePass
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.HeightModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.WidthModifierOperation
import androidx.compose.remote.core.testing.HeadlessRemoteContext
import androidx.compose.remote.core.testing.SoftwareRasterPaintContext
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class StateLayoutPartialRelayoutTest {

    private data class BoxSnapshot(
        val id: Int,
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        val isGone: Boolean,
    )

    private fun buildNestedSharedElementBytes(state1Size: Float): ByteArray {
        val buf = RemoteComposeBuffer(CoreDocument.DOCUMENT_API_LEVEL)
        buf.header(200, 200, 1f, 0L)
        val wb = buf.buffer

        val stateVarId = 42

        // RootLayoutComponent (-2)
        RootLayoutComponent.apply(wb, -2)
        // ColumnLayout (-3): fillMaxSize
        ColumnLayout.apply(wb, -3, -1, 0, 0, 0f)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.FILL.ordinal, 1f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.FILL.ordinal, 1f)
        LayoutComponentContent.apply(wb, -1)

        // Top sibling BoxLayout (-5): 200x40
        BoxLayout.apply(wb, -5, -1, BoxLayout.START, BoxLayout.TOP)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 200f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 40f)
        LayoutComponentContent.apply(wb, -1)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)

        // StateLayout (-6): switches on stateVarId
        StateLayout.apply(wb, -6, -1, 0, 0, stateVarId)
        LayoutComponentContent.apply(wb, -1)

        // State 0: outer_120 (-8) -> middle_60 (-10) -> inner_24 (-12), all animationId = 700
        BoxLayout.apply(wb, -8, 700, BoxLayout.CENTER, BoxLayout.CENTER)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 120f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 120f)
        LayoutComponentContent.apply(wb, -1)

        BoxLayout.apply(wb, -10, 700, BoxLayout.CENTER, BoxLayout.CENTER)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 60f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 60f)
        LayoutComponentContent.apply(wb, -1)

        BoxLayout.apply(wb, -12, 700, BoxLayout.START, BoxLayout.TOP)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 24f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 24f)
        LayoutComponentContent.apply(wb, -1)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb) // end inner_24

        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb) // end middle_60

        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb) // end outer_120

        // State 1: state1 (-13), animationId = 700
        BoxLayout.apply(wb, -13, 700, BoxLayout.START, BoxLayout.TOP)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, state1Size)
        HeightModifierOperation.apply(
            wb,
            DimensionModifierOperation.Type.EXACT.ordinal,
            state1Size,
        )
        LayoutComponentContent.apply(wb, -1)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb) // end state1

        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb) // end StateLayout

        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb) // end ColumnLayout
        ContainerEnd.apply(wb) // end RootLayoutComponent

        return wb.cloneBytes()
    }

    private fun collectTree(c: Component, out: MutableList<BoxSnapshot>) {
        out.add(BoxSnapshot(c.componentId, c.x, c.y, c.width, c.height, c.isGone))
        if (c is LayoutComponent) {
            for (child in c.childrenComponents) {
                collectTree(child, out)
            }
        } else {
            for (op in c.mList) {
                if (op is Component) {
                    collectTree(op, out)
                }
            }
        }
    }

    private fun runStateSwitch(bytes: ByteArray, forceFullMeasure: Boolean): Map<Int, BoxSnapshot> {
        val parsed = RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(bytes))
        val doc = CoreDocument()
        doc.initFromBuffer(parsed)
        doc.setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE)

        val ctx = HeadlessRemoteContext()
        ctx.mWidth = 200f
        ctx.mHeight = 200f
        ctx.setPaintContext(SoftwareRasterPaintContext(ctx, 200, 200))
        ctx.currentTime = 9000L
        doc.initializeContext(ctx)
        ctx.loadInteger(42, 0)
        doc.applyDataOperations(ctx)

        for (f in 0 until 2) {
            ctx.setAnimationTime(f / 60f)
            doc.measure(ctx, 0f, 200f, 0f, 200f)
            doc.paint(ctx, Theme.UNSPECIFIED)
        }

        // Switch state 0 -> 1 at t = 10s
        ctx.currentTime = 10000L
        ctx.setAnimationTime(10f)
        ctx.loadInteger(42, 1)
        doc.paint(ctx, Theme.UNSPECIFIED)
        if (forceFullMeasure) {
            doc.rootLayoutComponent!!.mNeedsMeasure = true
        }
        doc.measure(ctx, 0f, 200f, 0f, 200f)
        doc.paint(ctx, Theme.UNSPECIFIED)

        // Advance past transition duration to settled state
        ctx.currentTime += 2000L
        ctx.setAnimationTime(ctx.currentTime / 1000f)
        doc.paint(ctx, Theme.UNSPECIFIED)
        if (forceFullMeasure) {
            doc.rootLayoutComponent!!.mNeedsMeasure = true
        }
        doc.measure(ctx, 0f, 200f, 0f, 200f)
        doc.paint(ctx, Theme.UNSPECIFIED)

        val snapshots = ArrayList<BoxSnapshot>()
        collectTree(doc.rootLayoutComponent!!, snapshots)
        return snapshots.associateBy { it.id }
    }

    @Test
    fun nestedSharedElement_partialRelayoutMatchesFullRelayout() {
        val bytes = buildNestedSharedElementBytes(state1Size = 40f)
        val partial = runStateSwitch(bytes, forceFullMeasure = false)
        val full = runStateSwitch(bytes, forceFullMeasure = true)

        assertThat(partial[-12]!!.x).isWithin(0.01f).of(0f)
        assertThat(partial[-12]!!.y).isWithin(0.01f).of(0f)
        assertThat(partial[-12]!!.width).isWithin(0.01f).of(40f)
        assertThat(partial[-12]!!.height).isWithin(0.01f).of(40f)
        assertThat(partial).isEqualTo(full)
    }

    @Test
    fun sameSizeStateSwitch_partialRelayoutPreservesParentPositionAndMatchesFull() {
        val bytes = buildNestedSharedElementBytes(state1Size = 120f)
        val partial = runStateSwitch(bytes, forceFullMeasure = false)
        val full = runStateSwitch(bytes, forceFullMeasure = true)

        // StateLayout stays below the 40px top sibling at y = 40
        assertThat(partial[-6]!!.x).isWithin(0.01f).of(0f)
        assertThat(partial[-6]!!.y).isWithin(0.01f).of(40f)
        assertThat(partial[-6]!!.width).isWithin(0.01f).of(120f)
        assertThat(partial[-6]!!.height).isWithin(0.01f).of(120f)

        // Shared element inner_24 (-12) settles at state 1 pane's (0, 0), not stale (30, 30)
        assertThat(partial[-12]!!.x).isWithin(0.01f).of(0f)
        assertThat(partial[-12]!!.y).isWithin(0.01f).of(0f)
        assertThat(partial[-12]!!.width).isWithin(0.01f).of(120f)
        assertThat(partial[-12]!!.height).isWithin(0.01f).of(120f)
        assertThat(partial).isEqualTo(full)
    }

    @Test
    fun compositionalStateLayoutMeasure_preservesOwnParentAssignedPosition() {
        val bytes = buildNestedSharedElementBytes(state1Size = 120f)
        val parsed = RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(bytes))
        val doc = CoreDocument()
        doc.initFromBuffer(parsed)
        doc.setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE)

        val ctx = HeadlessRemoteContext()
        ctx.mWidth = 200f
        ctx.mHeight = 200f
        val pc = SoftwareRasterPaintContext(ctx, 200, 200)
        pc.setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE)
        ctx.setPaintContext(pc)
        doc.initializeContext(ctx)
        ctx.loadInteger(42, 0)
        doc.applyDataOperations(ctx)

        val stateLayout = doc.getComponent(-6) as StateLayout
        val measurePass = MeasurePass()
        measurePass.setContext(ctx)
        val own = measurePass.get(stateLayout)
        own.setX(12f)
        own.setY(40f)

        stateLayout.measure(pc, 0f, 200f, 0f, 160f, measurePass)

        assertThat(own.x).isWithin(0.01f).of(12f)
        assertThat(own.y).isWithin(0.01f).of(40f)
        assertThat(own.w).isWithin(0.01f).of(120f)
        assertThat(own.h).isWithin(0.01f).of(120f)
    }
}
