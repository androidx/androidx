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
import androidx.compose.remote.core.PaintContext
import androidx.compose.remote.core.RcPlatformServices
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.WireBuffer
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.core.operations.TextData
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.CollapsibleColumnLayout
import androidx.compose.remote.core.operations.layout.managers.CollapsiblePriority
import androidx.compose.remote.core.operations.layout.managers.CollapsibleRowLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.CoreText
import androidx.compose.remote.core.operations.layout.managers.FitBoxLayout
import androidx.compose.remote.core.operations.layout.managers.FlowLayout
import androidx.compose.remote.core.operations.layout.managers.LayoutManager
import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.core.operations.layout.modifiers.CollapsiblePriorityModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ComponentVisibilityOperation
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.HeightModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.WidthModifierOperation
import androidx.compose.remote.core.testing.HeadlessRemoteContext
import androidx.compose.remote.core.types.IntegerConstant
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

/**
 * Regression tests for b/596730091: ensures [Component.setVisibility] does not trigger infinite
 * relayout/repaint loops when [ComponentVisibilityOperation] is evaluated on components whose
 * resolved `mVisibility` carries a container override (`OVERRIDE_GONE` / `OVERRIDE_VISIBLE`) or
 * lags behind `mScheduledVisibility` (e.g. descendants skipped beneath a `GONE` ancestor).
 */
@RunWith(JUnit4::class)
class ComponentVisibilityTest {

    private class RepaintTestContext : HeadlessRemoteContext() {
        var textLayoutCalls = 0
        private var currentMeasureVersion = LayoutManager.COMPOSITIONAL_MEASURE

        init {
            mDensity = 1f
            val pc: PaintContext =
                mock<PaintContext> {
                    on { context } doReturn this@RepaintTestContext
                    on { getDensity() } doReturn 1f
                    on { getDensityBehavior() } doReturn CoreDocument.DENSITY_BEHAVIOR_PIXELS
                    on { isAnimationEnabled() } doAnswer { isAnimationEnabled() }
                    on { getMeasureVersion() } doAnswer { currentMeasureVersion }
                    on { setMeasureVersion(any()) } doAnswer
                        {
                            currentMeasureVersion = it.getArgument(0)
                        }
                    on { getTextBounds(any(), any(), any(), any(), any()) } doAnswer
                        { inv ->
                            textLayoutCalls++
                            val bounds = inv.getArgument<FloatArray>(4)
                            bounds[0] = 0f
                            bounds[1] = 0f
                            bounds[2] = 60f
                            bounds[3] = 20f
                        }
                    on {
                        layoutComplexText(
                            any(),
                            any(),
                            any(),
                            any(),
                            any(),
                            any(),
                            any(),
                            any(),
                            any(),
                            any(),
                            any(),
                            any(),
                            any(),
                            any(),
                            any(),
                            any(),
                            any(),
                        )
                    } doAnswer
                        {
                            textLayoutCalls++
                            object : RcPlatformServices.ComputedTextLayout {
                                override fun getWidth(): Float = 60f

                                override fun getHeight(): Float = 20f

                                override fun getVisibleLineCount(): Int = 1

                                override fun isHyphenatedText(): Boolean = false
                            }
                        }
                }
            setPaintContext(pc)
            setTouchVersion(LayoutManager.FIX_TOUCH_EVENT)
        }

        override fun updateOps(): Int = mRemoteComposeState.getOpsToUpdate(this, currentTime)
    }

    private fun newBuffer(
        width: Int,
        height: Int,
        measureVersion: Int = LayoutManager.COMPOSITIONAL_MEASURE,
    ): RemoteComposeBuffer {
        val buffer = RemoteComposeBuffer()
        buffer.addHeader(
            shortArrayOf(
                Header.DOC_WIDTH,
                Header.DOC_HEIGHT,
                Header.DOC_PROFILES,
                Header.DOC_DENSITY_BEHAVIOR,
                Header.FEATURE_MEASURE_VERSION,
            ),
            arrayOf<Any>(
                width,
                height,
                RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
                CoreDocument.DENSITY_BEHAVIOR_PIXELS,
                measureVersion,
            ),
        )
        return buffer
    }

    private fun writeExactBox(
        wb: WireBuffer,
        id: Int,
        w: Float,
        h: Float,
        visVarId: Int? = null,
        priorityAxis: Int? = null,
        priority: Float = 0f,
    ) {
        BoxLayout.apply(wb, id, -1, BoxLayout.START, BoxLayout.TOP)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, w)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, h)
        if (visVarId != null) {
            ComponentVisibilityOperation.apply(wb, visVarId)
        }
        if (priorityAxis != null) {
            CollapsiblePriorityModifierOperation.apply(wb, priorityAxis, priority)
        }
        LayoutComponentContent.apply(wb, -1)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)
    }

    private fun initDoc(
        buffer: RemoteComposeBuffer,
        width: Int,
        height: Int,
        animationsEnabled: Boolean = false,
    ): Pair<CoreDocument, RepaintTestContext> {
        val doc = CoreDocument()
        doc.initFromBuffer(buffer)
        val ctx = RepaintTestContext()
        ctx.mWidth = width.toFloat()
        ctx.mHeight = height.toFloat()
        ctx.isAnimationEnabled = animationsEnabled
        ctx.currentTime = 1000L
        doc.initializeContext(ctx)
        return doc to ctx
    }

    private fun assertSettlesIdle(doc: CoreDocument, ctx: RepaintTestContext) {
        // Initial paint(s) may legitimately complete layout/variable settling.
        ctx.currentTime = 1016L
        doc.paint(ctx, 0)
        ctx.currentTime = 1032L
        doc.paint(ctx, 0)

        // Subsequent idle frames must not request further repaints or re-layout text.
        for (frame in 3..6) {
            ctx.currentTime = 1000L + frame * 16L
            ctx.textLayoutCalls = 0
            doc.paint(ctx, 0)
            assertThat(doc.needsRepaint()).isEqualTo(-1)
            assertThat(doc.needsMeasure()).isFalse()
            assertThat(ctx.textLayoutCalls).isEqualTo(0)
        }
    }

    @Test
    fun collapsibleRow_overflowedVisibleChild_doesNotLoopRepaints() {
        val visVar = 100
        val textId = 101
        val buffer = newBuffer(100, 50)
        val wb = buffer.buffer

        IntegerConstant.apply(wb, visVar, Component.Visibility.VISIBLE)
        TextData.apply(wb, textId, "Stocks")

        RootLayoutComponent.apply(wb, -1)
        CollapsibleRowLayout.apply(wb, 10, -1, RowLayout.START, RowLayout.TOP, 0f)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.FILL.ordinal, 1f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.FILL.ordinal, 1f)

        // Priority 2 text (60px) fits in 100px; priority 1 icon (60px) overflows -> OVERRIDE_GONE.
        CoreText.apply(
            wb,
            11,
            -1,
            textId,
            0xFF000000.toInt(),
            -1,
            14f,
            -1f,
            -1f,
            0,
            400f,
            -1,
            1,
            0,
            1,
            0f,
            0f,
            1f,
            0,
            0,
            0,
            false,
            false,
            null,
            null,
            false,
            0,
            -1,
        )
        CollapsiblePriorityModifierOperation.apply(wb, CollapsiblePriority.HORIZONTAL, 2f)
        LayoutComponentContent.apply(wb, -1)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)

        writeExactBox(
            wb,
            12,
            60f,
            40f,
            visVarId = visVar,
            priorityAxis = CollapsiblePriority.HORIZONTAL,
            priority = 1f,
        )

        ContainerEnd.apply(wb) // CollapsibleRow
        ContainerEnd.apply(wb) // Root

        val (doc, ctx) = initDoc(buffer, 100, 50)
        assertSettlesIdle(doc, ctx)

        val icon = doc.getComponent(12)!!
        assertThat(icon.isGone).isTrue()
        assertThat(Component.Visibility.hasOverride(icon.mVisibility)).isTrue()

        // Resizing wider allows the overflowed child to become visible again and settle.
        ctx.mWidth = 200f
        assertSettlesIdle(doc, ctx)
        assertThat(icon.isVisible).isTrue()

        // Toggling the visibility variable to GONE hides the child and settles.
        ctx.overrideInteger(visVar, Component.Visibility.GONE)
        assertSettlesIdle(doc, ctx)
        assertThat(icon.isGone).isTrue()

        // Shrinking back to narrow and toggling back to VISIBLE overflows again without looping.
        ctx.mWidth = 100f
        ctx.overrideInteger(visVar, Component.Visibility.VISIBLE)
        assertSettlesIdle(doc, ctx)
        assertThat(icon.isGone).isTrue()
    }

    @Test
    fun collapsibleRow_overflowedInvisibleChild_doesNotLoopRepaints() {
        val visVar = 100
        val buffer = newBuffer(100, 50)
        val wb = buffer.buffer

        IntegerConstant.apply(wb, visVar, Component.Visibility.INVISIBLE)

        RootLayoutComponent.apply(wb, -1)
        CollapsibleRowLayout.apply(wb, 10, -1, RowLayout.START, RowLayout.TOP, 0f)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 100f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 50f)
        writeExactBox(wb, 11, 80f, 50f)
        writeExactBox(wb, 12, 80f, 50f, visVarId = visVar)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)

        val (doc, ctx) = initDoc(buffer, 100, 50)
        assertSettlesIdle(doc, ctx)
        assertThat(doc.getComponent(12)!!.isGone).isTrue()
    }

    @Test
    fun collapsibleColumn_overflowedVisibleChild_doesNotLoopRepaints() {
        val visVar = 100
        val buffer = newBuffer(50, 100)
        val wb = buffer.buffer

        IntegerConstant.apply(wb, visVar, Component.Visibility.VISIBLE)

        RootLayoutComponent.apply(wb, -1)
        CollapsibleColumnLayout.apply(wb, 10, -1, RowLayout.START, RowLayout.TOP, 0f)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 50f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 100f)
        writeExactBox(wb, 11, 50f, 80f)
        writeExactBox(wb, 12, 50f, 80f, visVarId = visVar)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)

        val (doc, ctx) = initDoc(buffer, 50, 100)
        assertSettlesIdle(doc, ctx)
        assertThat(doc.getComponent(12)!!.isGone).isTrue()
    }

    @Test
    fun collapsibleRow_selfHiddenWithOwnVisibility_doesNotLoopRepaints() {
        val visVar = 100
        val buffer = newBuffer(100, 50)
        val wb = buffer.buffer

        IntegerConstant.apply(wb, visVar, Component.Visibility.VISIBLE)

        RootLayoutComponent.apply(wb, -1)
        CollapsibleRowLayout.apply(wb, 10, -1, RowLayout.START, RowLayout.TOP, 0f)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 100f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 50f)
        ComponentVisibilityOperation.apply(wb, visVar)
        // Single child wider than container -> 0 children fit -> container selfHidden OVERRIDE_GONE
        writeExactBox(wb, 11, 150f, 50f)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)

        val (doc, ctx) = initDoc(buffer, 100, 50)
        assertSettlesIdle(doc, ctx)
        assertThat(doc.getComponent(10)!!.isGone).isTrue()
    }

    @Test
    fun fitBox_hiddenVisibleChild_doesNotLoopRepaints() {
        val visVar = 100
        val buffer = newBuffer(100, 100)
        val wb = buffer.buffer

        IntegerConstant.apply(wb, visVar, Component.Visibility.VISIBLE)

        RootLayoutComponent.apply(wb, -1)
        FitBoxLayout.apply(wb, 10, -1, FitBoxLayout.START, FitBoxLayout.TOP)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 100f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 100f)
        writeExactBox(wb, 11, 80f, 80f)
        writeExactBox(wb, 12, 80f, 80f, visVarId = visVar)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)

        val (doc, ctx) = initDoc(buffer, 100, 100)
        assertSettlesIdle(doc, ctx)
        assertThat(doc.getComponent(11)!!.isVisible).isTrue()
        assertThat(doc.getComponent(12)!!.isGone).isTrue()
    }

    @Test
    fun flowLayout_overflowedVisibleChild_doesNotLoopRepaints() {
        val visVar = 100
        val buffer = newBuffer(100, 100)
        val wb = buffer.buffer

        IntegerConstant.apply(wb, visVar, Component.Visibility.VISIBLE)

        RootLayoutComponent.apply(wb, -1)
        FlowLayout.apply(wb, 10, -1, FlowLayout.START, FlowLayout.TOP, 0f, 1, 1)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 100f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 100f)
        writeExactBox(wb, 11, 80f, 80f)
        writeExactBox(wb, 12, 80f, 80f, visVarId = visVar)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)

        val (doc, ctx) = initDoc(buffer, 100, 100)
        assertSettlesIdle(doc, ctx)
        assertThat(doc.getComponent(11)!!.isVisible).isTrue()
        assertThat(doc.getComponent(12)!!.isGone).isTrue()
    }

    @Test
    fun goneAncestor_descendantWithGoneVisibility_doesNotLoopRepaints() {
        val outerVisVar = 100
        val innerVisVar = 101
        val buffer = newBuffer(200, 200)
        val wb = buffer.buffer

        IntegerConstant.apply(wb, outerVisVar, Component.Visibility.GONE)
        IntegerConstant.apply(wb, innerVisVar, Component.Visibility.GONE)

        RootLayoutComponent.apply(wb, -1)
        ColumnLayout.apply(wb, 5, -1, ColumnLayout.START, ColumnLayout.TOP, 0f)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.FILL.ordinal, 1f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.FILL.ordinal, 1f)

        BoxLayout.apply(wb, 10, -1, BoxLayout.START, BoxLayout.TOP)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.FILL.ordinal, 1f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 50f)
        ComponentVisibilityOperation.apply(wb, outerVisVar)

        CollapsibleRowLayout.apply(wb, 11, -1, RowLayout.START, RowLayout.TOP, 0f)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.FILL.ordinal, 1f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.FILL.ordinal, 1f)
        writeExactBox(wb, 12, 40f, 40f, visVarId = innerVisVar)
        writeExactBox(wb, 13, 40f, 40f)
        ContainerEnd.apply(wb) // CollapsibleRow

        ContainerEnd.apply(wb) // outer Box
        ContainerEnd.apply(wb) // Column
        ContainerEnd.apply(wb) // Root

        val (doc, ctx) = initDoc(buffer, 200, 200)
        assertSettlesIdle(doc, ctx)

        val outer = doc.getComponent(10)!!
        val inner = doc.getComponent(12)!!
        assertThat(outer.isGone).isTrue()
        assertThat(inner.isGone).isTrue()

        // When the outer ancestor later becomes VISIBLE, the inner descendant stays GONE and
        // settles cleanly.
        ctx.overrideInteger(outerVisVar, Component.Visibility.VISIBLE)
        assertSettlesIdle(doc, ctx)
        assertThat(outer.isVisible).isTrue()
        assertThat(inner.isGone).isTrue()
    }

    @Test
    fun legacyMeasureVersion4_collapsibleRow_goneAndOverflowedChildren_doNotLoopRepaints() {
        val goneVar = 100
        val visibleVar = 101
        val buffer = newBuffer(100, 50, measureVersion = LayoutManager.ENFORCE_CONSTRAINTS)
        val wb = buffer.buffer

        IntegerConstant.apply(wb, goneVar, Component.Visibility.GONE)
        IntegerConstant.apply(wb, visibleVar, Component.Visibility.VISIBLE)

        RootLayoutComponent.apply(wb, -1)
        CollapsibleRowLayout.apply(wb, 10, -1, RowLayout.START, RowLayout.TOP, 0f)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.FILL.ordinal, 1f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.FILL.ordinal, 1f)
        writeExactBox(wb, 11, 80f, 50f)
        writeExactBox(wb, 12, 40f, 50f, visVarId = goneVar)
        writeExactBox(wb, 13, 80f, 50f, visVarId = visibleVar)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)

        val (doc, ctx) = initDoc(buffer, 100, 50)
        assertSettlesIdle(doc, ctx)

        val goneChild = doc.getComponent(12)!!
        val overflowedChild = doc.getComponent(13)!!
        assertThat(goneChild.isGone).isTrue()
        assertThat(overflowedChild.isGone).isTrue()

        // Widening and toggling the GONE child to VISIBLE updates visibility and settles.
        ctx.mWidth = 300f
        ctx.overrideInteger(goneVar, Component.Visibility.VISIBLE)
        assertSettlesIdle(doc, ctx)
        assertThat(goneChild.isVisible).isTrue()
        assertThat(overflowedChild.isVisible).isTrue()
    }
}
