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
import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.PaintContext
import androidx.compose.remote.core.RcPlatformServices
import androidx.compose.remote.core.RemoteClock
import androidx.compose.remote.core.RemoteContext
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
import androidx.compose.remote.core.operations.layout.managers.TextStyle
import androidx.compose.remote.core.operations.layout.managers.policies.CompositionalMeasurePolicy
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasurePool
import androidx.compose.remote.core.operations.layout.measure.MeasurePass
import androidx.compose.remote.core.operations.layout.modifiers.AlignByModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.CollapsiblePriorityModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.DimensionConstraintsModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.HeightModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.PaddingModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ScrollModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.WidthInModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.WidthModifierOperation
import androidx.compose.remote.core.operations.paint.PaintBundle
import com.google.common.truth.Truth.assertThat
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/**
 * Unit tests for {@link LayoutManager#COMPOSITIONAL_MEASURE} unified axis-polymorphic containers
 * ({@code RowLayout}, {@code ColumnLayout}, {@code Collapsible*}, {@code FitBoxLayout}, {@code
 * FlowLayout}) matching Jetpack Compose and {@code IdealSpec.lean}.
 */
@RunWith(JUnit4::class)
class CompositionalMeasureContainersTest {

    private fun makeContexts(
        measureVersion: Int = LayoutManager.COMPOSITIONAL_MEASURE
    ): Triple<CoreDocument, RemoteContext, PaintContext> {
        val doc = CoreDocument().apply { setMeasureVersion(measureVersion) }
        val pool = ComponentMeasurePool()
        val remoteContext =
            mock<RemoteContext> {
                on { document } doReturn doc
                on { componentMeasurePool } doReturn pool
                on { getDensity() } doReturn 1f
                on { getDensityBehavior() } doReturn CoreDocument.DENSITY_BEHAVIOR_PIXELS
                on { getTouchVersion() } doReturn LayoutManager.FIX_TOUCH_EVENT
                on { isAnimationEnabled() } doReturn false
                on { clock } doReturn RemoteClock.SYSTEM
            }
        val paintContext =
            mock<PaintContext> {
                on { context } doReturn remoteContext
                on { getDensity() } doReturn 1f
                on { getMeasureVersion() } doReturn measureVersion
            }
        whenever(remoteContext.paintContext).thenReturn(paintContext)
        return Triple(doc, remoteContext, paintContext)
    }

    private fun buildBox(
        id: Int,
        mods: List<ModifierOperation>,
        vis: Int = Component.Visibility.VISIBLE,
    ): BoxLayout {
        val box = BoxLayout(null, id, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
        box.mVisibility = vis
        box.setScheduledVisibility(vis)
        for (m in mods) {
            box.mList.add(m as Operation)
        }
        box.inflate()
        return box
    }

    private fun buildAlignedBox(id: Int, w: Float, h: Float, alignVal: Float): BoxLayout {
        val box =
            object : BoxLayout(null, id, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP) {
                override fun getAlignValue(context: PaintContext, line: Float): Float = alignVal
            }
        box.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, w))
        box.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, h))
        box.mList.add(AlignByModifierOperation(alignVal, 0))
        box.inflate()
        return box
    }

    @Test
    fun spaceBetweenSingleItem_placedAtStartInBothRowAndColumn() {
        val (_, _, pcComp) = makeContexts(LayoutManager.COMPOSITIONAL_MEASURE)
        val (_, _, pcLegacy) = makeContexts(LayoutManager.ENFORCE_CONSTRAINTS)

        val rowChild =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f),
                ),
            )
        val row = RowLayout(null, 1, -1, 0f, 0f, 0f, 0f, RowLayout.SPACE_BETWEEN, RowLayout.TOP, 0f)
        row.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        row.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 50f))
        rowChild.setParent(row)
        row.mList.add(rowChild)
        row.inflate()

        val mpComp = MeasurePass()
        row.measure(pcComp, 0f, 300f, 0f, 300f, mpComp)
        // Compose / compositional: single child under SpaceBetween starts at 0.
        assertThat(mpComp.get(rowChild).x).isEqualTo(0f)

        // Contrast: legacy centered it at (200 - 40)/2 = 80.
        val mpLegacy = MeasurePass()
        row.measure(pcLegacy, 0f, 300f, 0f, 300f, mpLegacy)
        assertThat(mpLegacy.get(rowChild).x).isEqualTo(80f)

        // Exact transpose in Column.
        val colChild =
            buildBox(
                4,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 20f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
            )
        val col =
            ColumnLayout(
                null,
                3,
                -1,
                0f,
                0f,
                0f,
                0f,
                ColumnLayout.START,
                ColumnLayout.SPACE_BETWEEN,
                0f,
            )
        col.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 50f))
        col.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        colChild.setParent(col)
        col.mList.add(colChild)
        col.inflate()

        val mpCol = MeasurePass()
        col.measure(pcComp, 0f, 300f, 0f, 300f, mpCol)
        assertThat(mpCol.get(colChild).y).isEqualTo(0f)
    }

    @Test
    fun spaceArrangements_ignoreSpacedByInWeightBudget() {
        val (_, _, pc) = makeContexts()

        val fixed =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 30f),
                ),
            )
        val weighted =
            buildBox(
                3,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.WEIGHT, 1f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 30f),
                ),
            )
        // SPACE_BETWEEN with raw spacedBy = 40f: mutually exclusive -> spacedBy ignored!
        val row =
            RowLayout(null, 1, -1, 0f, 0f, 0f, 0f, RowLayout.SPACE_BETWEEN, RowLayout.TOP, 40f)
        row.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 300f))
        row.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 50f))
        fixed.setParent(row)
        weighted.setParent(row)
        row.mList.add(fixed)
        row.mList.add(weighted)
        row.inflate()

        val mp = MeasurePass()
        row.measure(pc, 0f, 400f, 0f, 400f, mp)

        // Full remaining 200px goes to weighted child (not 300 - 100 - 40 = 160).
        assertThat(mp.get(weighted).w).isEqualTo(200f)
        assertThat(mp.get(weighted).x).isEqualTo(100f)
    }

    @Test
    fun weightedChildInsideUnboundedScroll_receivesZeroMainAxisSize() {
        val (_, _, pc) = makeContexts()

        val fixed =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 80f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
            )
        val weighted =
            buildBox(
                3,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.WEIGHT, 1f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
            )
        val scroll = ScrollModifierOperation(1, 0f, 0f, 0f) // horizontal scroll
        val row = RowLayout(null, 1, -1, 0f, 0f, 0f, 0f, RowLayout.START, RowLayout.TOP, 0f)
        row.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.WRAP))
        row.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f))
        row.mList.add(scroll)
        fixed.setParent(row)
        weighted.setParent(row)
        row.mList.add(fixed)
        row.mList.add(weighted)
        row.inflate()

        val mp = MeasurePass()
        row.measure(pc, 0f, 200f, 0f, 200f, mp)

        // Compose RowColumnMeasurePolicy.kt:157: unbounded main axis -> targetSpace = mainMin = 0.
        assertThat(mp.get(weighted).w).isEqualTo(0f)
        assertThat(mp.get(fixed).w).isEqualTo(80f)
        assertThat(mp.get(row).w).isEqualTo(80f)
    }

    @Test
    fun alignBy_overridesCrossAxisAlignmentInBothRowAndColumn() {
        val (_, _, pc) = makeContexts()

        // Row with vertical = CENTER: aligned group anchors to y = 0, unaligned centers in 100px.
        val rA = buildAlignedBox(2, 30f, 30f, 20f)
        val rB = buildAlignedBox(3, 30f, 30f, 5f)
        val rPlain =
            buildBox(
                4,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 30f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f),
                ),
            )
        val row = RowLayout(null, 1, -1, 0f, 0f, 0f, 0f, RowLayout.START, RowLayout.CENTER, 0f)
        row.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        row.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 100f))
        for (c in listOf(rA, rB, rPlain)) {
            c.setParent(row)
            row.mList.add(c)
        }
        row.inflate()

        val mpRow = MeasurePass()
        row.measure(pc, 0f, 200f, 0f, 100f, mpRow)
        assertThat(mpRow.get(rA).y).isEqualTo(0f) // maxBefore(20) - 20 = 0 (overrides CENTER!)
        assertThat(mpRow.get(rB).y).isEqualTo(15f) // maxBefore(20) - 5 = 15
        assertThat(mpRow.get(rPlain).y).isEqualTo(40f) // unaligned follows CENTER: (100 - 20)/2

        // Exact transpose in Column with horizontal = CENTER!
        val cA = buildAlignedBox(12, 30f, 30f, 20f)
        val cB = buildAlignedBox(13, 30f, 30f, 5f)
        val cPlain =
            buildBox(
                14,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 20f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 30f),
                ),
            )
        val col =
            ColumnLayout(null, 11, -1, 0f, 0f, 0f, 0f, ColumnLayout.CENTER, ColumnLayout.TOP, 0f)
        col.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f))
        col.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        for (c in listOf(cA, cB, cPlain)) {
            c.setParent(col)
            col.mList.add(c)
        }
        col.inflate()

        val mpCol = MeasurePass()
        col.measure(pc, 0f, 100f, 0f, 200f, mpCol)
        assertThat(mpCol.get(cA).x).isEqualTo(0f)
        assertThat(mpCol.get(cB).x).isEqualTo(15f)
        assertThat(mpCol.get(cPlain).x).isEqualTo(40f)
        assertThat(mpCol.get(cA).y).isEqualTo(mpRow.get(rA).x)
        assertThat(mpCol.get(cB).y).isEqualTo(mpRow.get(rB).x)
        assertThat(mpCol.get(cPlain).y).isEqualTo(mpRow.get(rPlain).x)
    }

    @Test
    fun collapsible_preservesInvisibleSurvivors_selfHidesAtZeroFit_andRecovers() {
        val (_, _, pc) = makeContexts()

        val invChild =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                    CollapsiblePriorityModifierOperation(CollapsiblePriority.HORIZONTAL, 10f),
                ),
                vis = Component.Visibility.INVISIBLE,
            )
        val lowPrio =
            buildBox(
                3,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 80f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                    CollapsiblePriorityModifierOperation(CollapsiblePriority.HORIZONTAL, 1f),
                ),
            )
        val row =
            CollapsibleRowLayout(null, 1, -1, 0f, 0f, 0f, 0f, RowLayout.START, RowLayout.TOP, 0f)
        row.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
        row.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f))
        invChild.setParent(row)
        lowPrio.setParent(row)
        row.mList.add(invChild)
        row.mList.add(lowPrio)
        row.inflate()

        // Width 120: invChild (prio 10, 100px) survives and MUST preserve INVISIBLE; lowPrio GONE.
        val mp1 = MeasurePass()
        row.measure(pc, 0f, 120f, 0f, 100f, mp1)
        assertThat(mp1.get(row).isSelfHidden).isFalse()
        assertThat(mp1.get(row).isVisible).isTrue()
        assertThat(mp1.get(invChild).isInvisible).isTrue()
        assertThat(mp1.get(lowPrio).isGone).isTrue()

        // Width 50: 0 children fit -> container selfHides (honoring CollapsibleUI contract).
        val mp2 = MeasurePass()
        row.measure(pc, 0f, 50f, 0f, 100f, mp2)
        assertThat(mp2.get(row).isSelfHidden).isTrue()
        assertThat(mp2.get(row).isGone).isTrue()

        // Width 250: recovers cleanly without sticky OVERRIDE_GONE!
        val mp3 = MeasurePass()
        row.measure(pc, 0f, 250f, 0f, 100f, mp3)
        assertThat(mp3.get(row).isSelfHidden).isFalse()
        assertThat(mp3.get(row).isVisible).isTrue()
        assertThat(mp3.get(invChild).isInvisible).isTrue()
        assertThat(mp3.get(lowPrio).isVisible).isTrue()
    }

    @Test
    fun fitBox_preservesInvisibleCandidate_andSelfHidesWhenNoneFit() {
        val (_, _, pc) = makeContexts()

        val large =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 300f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                ),
            )
        val mediumInv =
            buildBox(
                3,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 120f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                ),
                vis = Component.Visibility.INVISIBLE,
            )
        val fitBox = FitBoxLayout(null, 1, -1, 0f, 0f, 0f, 0f, FitBoxLayout.START, FitBoxLayout.TOP)
        fitBox.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
        fitBox.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 50f))
        large.setParent(fitBox)
        mediumInv.setParent(fitBox)
        fitBox.mList.add(large)
        fitBox.mList.add(mediumInv)
        fitBox.inflate()

        val mp1 = MeasurePass()
        fitBox.measure(pc, 0f, 200f, 0f, 100f, mp1)
        assertThat(mp1.get(fitBox).isSelfHidden).isFalse()
        assertThat(mp1.get(large).isGone).isTrue()
        assertThat(mp1.get(mediumInv).isInvisible).isTrue()

        val mp2 = MeasurePass()
        fitBox.measure(pc, 0f, 50f, 0f, 100f, mp2)
        assertThat(mp2.get(fitBox).isSelfHidden).isTrue()
        assertThat(mp2.get(fitBox).isGone).isTrue()
    }

    @Test
    fun flowLayout_spaceBetweenSingleItemRowAtStart_andMaxLinesOverflow() {
        val (_, _, pc) = makeContexts()

        val c1 =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
            )
        val c2 =
            buildBox(
                3,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
            )
        val c3 =
            buildBox(
                4,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 80f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
            )
        val c4 =
            buildBox(
                5,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 80f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
            )
        val flow =
            FlowLayout(
                null,
                1,
                -1,
                0f,
                0f,
                0f,
                0f,
                RowLayout.SPACE_BETWEEN,
                RowLayout.TOP,
                0f,
                2,
                2,
            )
        flow.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 250f))
        flow.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.WRAP))
        for (c in listOf(c1, c2, c3, c4)) {
            c.setParent(flow)
            flow.mList.add(c)
        }
        flow.inflate()

        val mp = MeasurePass()
        flow.measure(pc, 0f, 300f, 0f, 300f, mp)

        // Row 1: c1 at x=0, c2 at x=150 (SpaceBetween in 250px).
        assertThat(mp.get(c1).x).isEqualTo(0f)
        assertThat(mp.get(c2).x).isEqualTo(150f)
        // Row 2: c3 and c4 fit in 250px -> c3 at x=0, c4 at x=170.
        assertThat(mp.get(c3).x).isEqualTo(0f)
        assertThat(mp.get(c3).y).isEqualTo(40f)
        assertThat(mp.get(c4).x).isEqualTo(170f)
        assertThat(mp.get(flow).h).isEqualTo(80f)
    }

    @Test
    fun collapsibleRow_weightedChildShrinksOnResizeWithoutStaleMinIntrinsicCollapse() {
        val (_, rc, pc) = makeContexts()
        val fixed =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                    CollapsiblePriorityModifierOperation(CollapsiblePriority.HORIZONTAL, 100f),
                ),
            )
        val weighted =
            buildBox(
                3,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.WEIGHT, 1f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                    CollapsiblePriorityModifierOperation(CollapsiblePriority.HORIZONTAL, 10f),
                ),
            )
        val row =
            CollapsibleRowLayout(
                null,
                1,
                -1,
                0f,
                0f,
                0f,
                0f,
                RowLayout.START,
                RowLayout.TOP,
                0f,
            )
        fixed.setParent(row)
        weighted.setParent(row)
        row.mList.add(fixed)
        row.mList.add(weighted)
        row.inflate()

        // First layout at width = 1000: weighted gets 900.
        val mp1 = MeasurePass()
        row.measure(pc, 0f, 1000f, 0f, 200f, mp1)
        row.layout(rc, mp1)
        assertThat(mp1.get(weighted).w).isEqualTo(900f)
        assertThat(mp1.get(weighted).isGone).isFalse()

        // Shrink to width = 150: weighted has no widthIn(min), so it must shrink to 50 (not GONE!).
        val mp2 = MeasurePass()
        row.measure(pc, 0f, 150f, 0f, 200f, mp2)
        row.layout(rc, mp2)
        assertThat(mp2.get(weighted).isGone).isFalse()
        assertThat(mp2.get(weighted).w).isEqualTo(50f)
        assertThat(mp2.get(weighted).x).isEqualTo(100f)
    }

    @Test
    fun fitBox_requiredWidthInOverflowFallsBackToSmallerCandidate() {
        val (_, _, pc) = makeContexts()

        val largeRequired =
            buildBox(
                2,
                listOf(
                    DimensionConstraintsModifierOperation(
                        DimensionConstraintsModifierOperation.REQUIRED_HORIZONTAL_CONSTRAINTS,
                        400f,
                        500f,
                    ),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                ),
            )
        val small =
            buildBox(
                3,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                ),
            )
        val fitBox =
            FitBoxLayout(null, 1, -1, 0f, 0f, 0f, 0f, FitBoxLayout.CENTER, FitBoxLayout.CENTER)
        fitBox.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
        fitBox.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        largeRequired.setParent(fitBox)
        small.setParent(fitBox)
        fitBox.mList.add(largeRequired)
        fitBox.mList.add(small)
        fitBox.inflate()

        // Width 450: largeRequired (min 400 <= 450) fits and is selected.
        val mpFit = MeasurePass()
        fitBox.measure(pc, 0f, 450f, 0f, 200f, mpFit)
        assertThat(mpFit.get(largeRequired).isVisible).isTrue()
        assertThat(mpFit.get(largeRequired).w).isEqualTo(400f)
        assertThat(mpFit.get(small).isGone).isTrue()

        // Width 300: largeRequired (min 400 > 300) overflows -> falls back to small (200px)!
        val mpFallback = MeasurePass()
        fitBox.measure(pc, 0f, 300f, 0f, 200f, mpFallback)
        assertThat(mpFallback.get(largeRequired).isGone).isTrue()
        assertThat(mpFallback.get(small).isVisible).isTrue()
        assertThat(mpFallback.get(small).w).isEqualTo(200f)
        assertThat(mpFallback.get(small).x).isEqualTo(50f)
    }

    @Test
    fun collapsibleRow_priorityOrderCachedAtInflationAndReusedAcrossMeasures() {
        val low =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f),
                    CollapsiblePriorityModifierOperation(CollapsiblePriority.HORIZONTAL, 1f),
                ),
            )
        val high =
            buildBox(
                3,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f),
                    CollapsiblePriorityModifierOperation(CollapsiblePriority.HORIZONTAL, 10f),
                ),
            )
        val row =
            CollapsibleRowLayout(null, 1, -1, 0f, 0f, 0f, 0f, RowLayout.START, RowLayout.TOP, 0f)
        low.setParent(row)
        high.setParent(row)
        row.mList.add(low)
        row.mList.add(high)
        row.inflate()

        val firstOrder = row.getPriorityOrderedChildren(CollapsiblePriority.HORIZONTAL, true)
        assertThat(firstOrder).containsExactly(high, low).inOrder()
        val secondOrder = row.getPriorityOrderedChildren(CollapsiblePriority.HORIZONTAL, true)
        assertThat(secondOrder).isSameInstanceAs(firstOrder)

        val unprioritized =
            CollapsibleRowLayout(null, 4, -1, 0f, 0f, 0f, 0f, RowLayout.START, RowLayout.TOP, 0f)
        val plain =
            buildBox(
                5,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f),
                ),
            )
        plain.setParent(unprioritized)
        unprioritized.mList.add(plain)
        unprioritized.inflate()
        assertThat(unprioritized.getPriorityOrderedChildren(CollapsiblePriority.HORIZONTAL, true))
            .isSameInstanceAs(unprioritized.childrenComponents)
    }

    @Test
    fun nestedCollapsibleColumn_displaysAsManyRowsAsFitAndRecoversAfterFullHide() {
        val (_, _, pc) = makeContexts()

        // Mirrors WeatherDemo: outer CollapsibleColumn containing Header(90) + HourlyRow(122) +
        // nested CollapsibleColumn (48px vertical padding, 8 day rows of 24px each).
        val header =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 90f),
                ),
            )
        val hourly =
            buildBox(
                3,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 122f),
                ),
            )
        val daysCol =
            CollapsibleColumnLayout(
                null,
                4,
                -1,
                0f,
                0f,
                0f,
                0f,
                ColumnLayout.START,
                ColumnLayout.SPACE_EVENLY,
                0f,
            )
        daysCol.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
        daysCol.mList.add(PaddingModifierOperation(16f, 16f, 16f, 16f))
        daysCol.mList.add(PaddingModifierOperation(8f, 8f, 8f, 8f))
        val days =
            (0 until 8).map { idx ->
                buildBox(
                        10 + idx,
                        listOf(
                            WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                            HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 24f),
                        ),
                    )
                    .also { day ->
                        day.setParent(daysCol)
                        daysCol.mList.add(day)
                    }
            }
        daysCol.inflate()

        val outer =
            CollapsibleColumnLayout(
                null,
                1,
                -1,
                0f,
                0f,
                0f,
                0f,
                ColumnLayout.START,
                ColumnLayout.TOP,
                0f,
            )
        outer.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
        for (c in listOf(header, hourly, daysCol)) {
            c.setParent(outer)
            outer.mList.add(c)
        }
        outer.inflate()

        fun visibleDayCount(mp: MeasurePass): Int = days.count { !mp.get(it).isGone }

        // 1. Plenty of height (500): all 8 days fit (90 + 122 + 48 + 192 = 452).
        val mpAll = MeasurePass()
        outer.measure(pc, 0f, 300f, 0f, 500f, mpAll)
        assertThat(mpAll.get(daysCol).isGone).isFalse()
        assertThat(visibleDayCount(mpAll)).isEqualTo(8)

        // 2. Partial height (380): remaining for daysCol = 168, inner = 120 -> 5 of 8 days fit!
        val mpFive = MeasurePass()
        outer.measure(pc, 0f, 300f, 0f, 380f, mpFive)
        assertThat(mpFive.get(daysCol).isGone).isFalse()
        assertThat(visibleDayCount(mpFive)).isEqualTo(5)
        assertThat(mpFive.get(daysCol).h).isEqualTo(168f)

        // 3. Tighter height (308): remaining = 96, inner = 48 -> 2 of 8 days fit!
        val mpTwo = MeasurePass()
        outer.measure(pc, 0f, 300f, 0f, 308f, mpTwo)
        assertThat(mpTwo.get(daysCol).isGone).isFalse()
        assertThat(visibleDayCount(mpTwo)).isEqualTo(2)

        // 4. Too small for any day (260): remaining = 48, inner = 0 -> daysCol self-hides without
        // poisoning mScheduledVisibility!
        val mpZero = MeasurePass()
        outer.measure(pc, 0f, 300f, 0f, 260f, mpZero)
        assertThat(mpZero.get(daysCol).isGone).isTrue()
        assertThat(Component.Visibility.isGone(daysCol.scheduledVisibility)).isFalse()

        // 5. Grow back to 500: daysCol and all 8 days MUST recover!
        val mpRecover = MeasurePass()
        outer.measure(pc, 0f, 300f, 0f, 500f, mpRecover)
        assertThat(mpRecover.get(daysCol).isGone).isFalse()
        assertThat(visibleDayCount(mpRecover)).isEqualTo(8)

        // 6. Priority order check: low-priority nested CollapsibleColumn declared BEFORE a
        // high-priority fixed sibling MUST NOT re-expand past its priority budget in measureLinear.
        val lowNested =
            CollapsibleColumnLayout(
                null,
                30,
                -1,
                0f,
                0f,
                0f,
                0f,
                ColumnLayout.START,
                ColumnLayout.TOP,
                0f,
            )
        lowNested.mList.add(CollapsiblePriorityModifierOperation(CollapsiblePriority.VERTICAL, 1f))
        val nestedItems =
            (0 until 5).map { idx ->
                buildBox(
                        40 + idx,
                        listOf(
                            WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                            HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                        ),
                    )
                    .also { item ->
                        item.setParent(lowNested)
                        lowNested.mList.add(item)
                    }
            }
        lowNested.inflate()

        val highFixed =
            buildBox(
                31,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 150f),
                    CollapsiblePriorityModifierOperation(CollapsiblePriority.VERTICAL, 10f),
                ),
            )
        val prioOuter =
            CollapsibleColumnLayout(
                null,
                29,
                -1,
                0f,
                0f,
                0f,
                0f,
                ColumnLayout.START,
                ColumnLayout.TOP,
                0f,
            )
        lowNested.setParent(prioOuter)
        highFixed.setParent(prioOuter)
        prioOuter.mList.add(lowNested)
        prioOuter.mList.add(highFixed)
        prioOuter.inflate()

        val mpPrio = MeasurePass()
        prioOuter.measure(pc, 0f, 200f, 0f, 300f, mpPrio)
        assertThat(mpPrio.get(highFixed).isGone).isFalse()
        assertThat(mpPrio.get(lowNested).isGone).isFalse()
        assertThat(nestedItems.count { !mpPrio.get(it).isGone }).isEqualTo(3)
        assertThat(mpPrio.get(lowNested).h).isEqualTo(150f)
        assertThat(mpPrio.get(prioOuter).h).isEqualTo(300f)
    }

    @Test
    fun fitBox_selfHiddenRecoversWhenSpaceGrowsBack() {
        val (_, _, pc) = makeContexts()

        val wide =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                    WidthInModifierOperation(200f, Float.MAX_VALUE),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 30f),
                ),
            )
        val narrow =
            buildBox(
                3,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 150f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 30f),
                ),
            )
        val fitBox =
            FitBoxLayout(null, 1, -1, 0f, 0f, 0f, 0f, FitBoxLayout.CENTER, FitBoxLayout.CENTER)
        fitBox.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
        wide.setParent(fitBox)
        narrow.setParent(fitBox)
        fitBox.mList.add(wide)
        fitBox.mList.add(narrow)
        fitBox.inflate()

        // Too small for either child -> self-hides without poisoning scheduledVisibility.
        val mpHidden = MeasurePass()
        fitBox.measure(pc, 0f, 100f, 0f, 100f, mpHidden)
        assertThat(mpHidden.get(fitBox).isGone).isTrue()
        assertThat(Component.Visibility.isGone(fitBox.scheduledVisibility)).isFalse()

        // Grows to 180 -> recovers with narrow child.
        val mpNarrow = MeasurePass()
        fitBox.measure(pc, 0f, 180f, 0f, 100f, mpNarrow)
        assertThat(mpNarrow.get(fitBox).isGone).isFalse()
        assertThat(mpNarrow.get(wide).isGone).isTrue()
        assertThat(mpNarrow.get(narrow).isGone).isFalse()

        // Grows to 240 -> recovers with wide child.
        val mpWide = MeasurePass()
        fitBox.measure(pc, 0f, 240f, 0f, 100f, mpWide)
        assertThat(mpWide.get(fitBox).isGone).isFalse()
        assertThat(mpWide.get(wide).isGone).isFalse()
        assertThat(mpWide.get(narrow).isGone).isTrue()
    }

    @Test
    fun nestedFlowLayout_deepTree_measuresEachNodeOnce_O_N() {
        val (_, _, pc) = makeContexts()
        var leafMeasures = 0
        val leaf =
            object : BoxLayout(null, 500, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP) {
                override fun measureInnerCompositional(
                    context: PaintContext,
                    minWidth: Float,
                    maxWidth: Float,
                    minHeight: Float,
                    maxHeight: Float,
                    measure: MeasurePass,
                    outSize: androidx.compose.remote.core.operations.layout.measure.Size,
                ) {
                    leafMeasures++
                    super.measureInnerCompositional(
                        context,
                        minWidth,
                        maxWidth,
                        minHeight,
                        maxHeight,
                        measure,
                        outSize,
                    )
                }
            }
        leaf.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 30f))
        leaf.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f))
        leaf.inflate()

        // Depth-6 nested FlowLayout where each nested Flow is the NON-FIRST child in its row.
        // Without reuseMeasuredFixedChildren, shrinking remainingMain misses the 4-tuple cache
        // and measures the inner leaf 2^6 = 64 times per pass.
        var current: Component = leaf
        for (level in 6 downTo 1) {
            val prefix =
                buildBox(
                    level * 10 + 1,
                    listOf(
                        WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 20f),
                        HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f),
                    ),
                )
            val flow =
                FlowLayout(
                    null,
                    level * 10,
                    -1,
                    0f,
                    0f,
                    0f,
                    0f,
                    RowLayout.START,
                    ColumnLayout.TOP,
                    0f,
                    Int.MAX_VALUE,
                    Int.MAX_VALUE,
                )
            flow.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.WRAP))
            flow.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.WRAP))
            prefix.setParent(flow)
            current.setParent(flow)
            flow.mList.add(prefix)
            flow.mList.add(current)
            flow.inflate()
            current = flow
        }

        val mp = MeasurePass()
        current.measure(pc, 0f, 500f, 0f, 500f, mp)
        assertThat(mp.get(current).w).isWithin(0.01f).of(6 * 20f + 30f)
        assertThat(mp.get(current).h).isWithin(0.01f).of(20f)
        assertThat(leafMeasures).isEqualTo(1)
    }

    @Test
    fun nestedCollapsibleColumn_deepInterleavedTree_measuresEachNodeOnce_O_N() {
        val (_, _, pc) = makeContexts()
        var leafMeasures = 0
        val leaf =
            object : BoxLayout(null, 600, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP) {
                override fun measureInnerCompositional(
                    context: PaintContext,
                    minWidth: Float,
                    maxWidth: Float,
                    minHeight: Float,
                    maxHeight: Float,
                    measure: MeasurePass,
                    outSize: androidx.compose.remote.core.operations.layout.measure.Size,
                ) {
                    leafMeasures++
                    super.measureInnerCompositional(
                        context,
                        minWidth,
                        maxWidth,
                        minHeight,
                        maxHeight,
                        measure,
                        outSize,
                    )
                }
            }
        leaf.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 40f))
        leaf.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f))
        leaf.inflate()

        // Depth-6 CollapsibleColumnLayout interleaved with WRAP BoxLayout wrappers.
        // Without reuseMeasuredFixedChildren, probing at Infinity then re-measuring at finite
        // remMain misses the 4-tuple cache and measures the inner leaf 2^6 = 64 times per pass.
        var current: Component = leaf
        for (level in 6 downTo 1) {
            val wrapper = BoxLayout(null, level * 20 + 2, -1, 0f, 0f, 0f, 0f, 0, 0)
            wrapper.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.WRAP))
            wrapper.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.WRAP))
            current.setParent(wrapper)
            wrapper.mList.add(current)
            wrapper.inflate()

            val header =
                buildBox(
                    level * 20 + 1,
                    listOf(
                        WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                        HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 15f),
                    ),
                )
            val col =
                CollapsibleColumnLayout(
                    null,
                    level * 20,
                    -1,
                    0f,
                    0f,
                    0f,
                    0f,
                    ColumnLayout.START,
                    ColumnLayout.TOP,
                    0f,
                )
            col.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.WRAP))
            col.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.WRAP))
            header.setParent(col)
            wrapper.setParent(col)
            col.mList.add(header)
            col.mList.add(wrapper)
            col.inflate()
            current = col
        }

        val mp = MeasurePass()
        current.measure(pc, 0f, 400f, 0f, 400f, mp)
        assertThat(mp.get(current).h).isWithin(0.01f).of(6 * 15f + 20f)
        assertThat(leafMeasures).isEqualTo(1)
    }

    private fun makeAutosizeTextContexts(
        texts: Map<Int, String>
    ): Triple<CoreDocument, RemoteContext, PaintContext> {
        val (doc, rc, pc) = makeContexts()
        for ((id, str) in texts) {
            whenever(rc.getText(id)).thenReturn(str)
            whenever(pc.getText(id)).thenReturn(str)
        }
        var currentFontSize = TextStyle.DEFAULT_FONT_SIZE
        val fontSizeStack = ArrayDeque<Float>()
        whenever(pc.savePaint()).thenAnswer {
            fontSizeStack.addLast(currentFontSize)
            Unit
        }
        whenever(pc.restorePaint()).thenAnswer {
            if (fontSizeStack.isNotEmpty()) {
                currentFontSize = fontSizeStack.removeLast()
            }
            Unit
        }
        whenever(pc.replacePaint(any())).thenAnswer { inv ->
            val bundle = inv.getArgument<PaintBundle>(0)
            // Extract the latest text size from serialized PaintBundle ("TextSize(X)")
            val s = bundle.toString()
            val marker = "TextSize("
            val idx = s.lastIndexOf(marker)
            if (idx >= 0) {
                val end = s.indexOf(')', idx + marker.length)
                if (end > idx) {
                    s.substring(idx + marker.length, end).toFloatOrNull()?.let {
                        currentFontSize = it
                    }
                }
            }
            Unit
        }
        whenever(
                pc.layoutComplexText(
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
            )
            .thenAnswer { inv ->
                val textId = inv.getArgument<Int>(0)
                val maxLines = inv.getArgument<Int>(5)
                val maxW = inv.getArgument<Float>(6)
                val maxH = inv.getArgument<Float>(7)
                val str = texts[textId] ?: ""
                val fs = currentFontSize
                val charW = max(1f, fs * 0.55f)
                val lineH = fs * 1.25f
                val charsPerLine =
                    if (maxW >= Float.MAX_VALUE * 0.5f) {
                        max(1, str.length)
                    } else {
                        max(1, floor(maxW / charW).toInt())
                    }
                val neededLines = max(1, ceil(str.length.toDouble() / charsPerLine).toInt())
                val lines = min(max(1, maxLines), neededLines)
                val width =
                    if (lines == 1) min(maxW, str.length * charW)
                    else min(maxW, charsPerLine * charW)
                val height = lines * lineH
                val visibleLines =
                    if (height > maxH && maxH > 0f) {
                        max(0, floor(maxH / lineH).toInt())
                    } else {
                        lines
                    }
                object : RcPlatformServices.ComputedTextLayout {
                    override fun getWidth(): Float = width

                    override fun getHeight(): Float = height

                    override fun getVisibleLineCount(): Int = visibleLines

                    override fun isHyphenatedText(): Boolean = false
                }
            }
        return Triple(doc, rc, pc)
    }

    private fun buildAutosizeCoreText(
        id: Int,
        textId: Int,
        minFontSize: Float,
        maxFontSize: Float,
        maxLines: Int = 7,
        autosize: Boolean = true,
        baseFontSize: Float = minFontSize,
        overflow: Int = CoreText.OVERFLOW_ELLIPSIS,
        mods: List<ModifierOperation> =
            listOf(WidthModifierOperation(DimensionModifierOperation.Type.FILL)),
    ): CoreText {
        val text =
            CoreText(
                null,
                id,
                -1,
                0f,
                0f,
                0f,
                0f,
                textId,
                0xFF000000.toInt(),
                -1,
                baseFontSize,
                minFontSize,
                maxFontSize,
                0,
                TextStyle.DEFAULT_FONT_WEIGHT,
                -1,
                CoreText.TEXT_ALIGN_CENTER,
                overflow,
                maxLines,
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
                autosize,
                0,
                -1,
            )
        for (m in mods) {
            text.mList.add(m as Operation)
        }
        text.inflate()
        return text
    }

    private fun readMeasureFontSize(text: CoreText): Float {
        val f = CoreText::class.java.getDeclaredField("mMeasureFontSize")
        f.isAccessible = true
        return f.getFloat(text)
    }

    @Test
    fun collapsibleColumn_autosizeCoreTextInColumn_adaptsBeforeCollapsing_b564054337() {
        val titleId = 48
        val detailsId = 56
        val texts =
            mapOf(
                titleId to "Clarification needed",
                detailsId to
                    "When is your flight to Haleiwa? To be best able to help you, I need to know the date of your flight.",
            )

        fun buildErrorLayout(detailsMaxFontSize: Float): QuadLayout {
            val (_, rc, pc) = makeAutosizeTextContexts(texts)
            val titleText =
                buildAutosizeCoreText(
                    id = 11,
                    textId = titleId,
                    minFontSize = 49f,
                    maxFontSize = 56f,
                    maxLines = 2,
                )
            titleText.updateVariables(rc)
            val titleBox =
                BoxLayout(null, 9, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP).apply {
                    mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                    titleText.setParent(this)
                    mList.add(titleText)
                    inflate()
                }

            val detailsSpacer =
                buildBox(
                    15,
                    listOf(
                        WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                        HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 28f),
                    ),
                )
            val detailsText =
                buildAutosizeCoreText(
                    id = 17,
                    textId = detailsId,
                    minFontSize = 28f,
                    maxFontSize = detailsMaxFontSize,
                    maxLines = 7,
                )
            detailsText.updateVariables(rc)
            val detailsCol =
                ColumnLayout(null, 13, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 0f)
                    .apply {
                        mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                        mList.add(
                            CollapsiblePriorityModifierOperation(
                                CollapsiblePriority.VERTICAL,
                                1f,
                            )
                        )
                        detailsSpacer.setParent(this)
                        detailsText.setParent(this)
                        mList.add(detailsSpacer)
                        mList.add(detailsText)
                        inflate()
                    }

            val buttonSpacer =
                buildBox(
                    21,
                    listOf(
                        WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                        HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 28f),
                    ),
                )
            val buttonBox =
                buildBox(
                    23,
                    listOf(
                        WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 182f),
                        HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 168f),
                    ),
                )
            val buttonCol =
                ColumnLayout(null, 19, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 0f)
                    .apply {
                        mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                        mList.add(
                            CollapsiblePriorityModifierOperation(
                                CollapsiblePriority.VERTICAL,
                                2f,
                            )
                        )
                        buttonSpacer.setParent(this)
                        buttonBox.setParent(this)
                        mList.add(buttonSpacer)
                        mList.add(buttonBox)
                        inflate()
                    }

            val root =
                CollapsibleColumnLayout(
                        null,
                        7,
                        -1,
                        0f,
                        0f,
                        0f,
                        0f,
                        ColumnLayout.START,
                        ColumnLayout.TOP,
                        0f,
                    )
                    .apply {
                        mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                        mList.add(HeightModifierOperation(DimensionModifierOperation.Type.FILL))
                        titleBox.setParent(this)
                        detailsCol.setParent(this)
                        buttonCol.setParent(this)
                        mList.add(titleBox)
                        mList.add(detailsCol)
                        mList.add(buttonCol)
                        inflate()
                    }
            return QuadLayout(rc, pc, root, titleBox, detailsCol, detailsText, buttonCol)
        }

        val layout32 = buildErrorLayout(detailsMaxFontSize = 112f)
        val layout12 = buildErrorLayout(detailsMaxFontSize = 42f)

        // 1. 2x3 tall size (543x1337): even with ample vertical space, details (maxLines = 7,
        // maxFontSize = 112f) MUST shrink from 112f so the 100-char text fits within 7 lines
        // without ellipsizing!
        val mp2x3 = MeasurePass()
        layout32.root.mNeedsMeasure = true
        layout32.root.measure(layout32.pc, 543f, 543f, 1337f, 1337f, mp2x3)
        assertThat(mp2x3.get(layout32.titleBox).isGone).isFalse()
        assertThat(mp2x3.get(layout32.detailsCol).isGone).isFalse()
        assertThat(mp2x3.get(layout32.buttonCol).isGone).isFalse()
        val font2x3 = readMeasureFontSize(layout32.detailsText)
        val charsPerLine2x3 = max(1, floor(543f / max(1f, font2x3 * 0.55f)).toInt())
        val neededLines2x3 = ceil(texts[detailsId]!!.length.toDouble() / charsPerLine2x3).toInt()
        assertThat(font2x3).isAtLeast(28f)
        assertThat(font2x3).isLessThan(112f)
        assertThat(neededLines2x3).isAtMost(7)

        // 2. 2x2 / 3x2 / 4x2 sizes: details at 12dp fits natively; widening maxFontSize to 32dp
        // MUST adapt down into [28f, 112f) instead of collapsing!
        for ((w, h) in listOf(516f to 640f, 816f to 540f, 1170f to 543f, 516f to 540f)) {
            val mp12 = MeasurePass()
            layout12.root.mNeedsMeasure = true
            layout12.root.measure(layout12.pc, w, w, h, h, mp12)
            assertThat(mp12.get(layout12.detailsCol).isGone).isFalse()

            val mp32 = MeasurePass()
            layout32.root.mNeedsMeasure = true
            layout32.root.measure(layout32.pc, w, w, h, h, mp32)
            assertThat(mp32.get(layout32.titleBox).isGone).isFalse()
            assertThat(mp32.get(layout32.buttonCol).isGone).isFalse()
            assertThat(mp32.get(layout32.detailsCol).isGone).isFalse()
            assertThat(mp32.get(layout32.buttonCol).h).isWithin(0.01f).of(196f)
            val totalUsed =
                mp32.get(layout32.titleBox).h +
                    mp32.get(layout32.detailsCol).h +
                    mp32.get(layout32.buttonCol).h
            assertThat(totalUsed).isAtMost(h + 0.01f)
            val adaptedFont = readMeasureFontSize(layout32.detailsText)
            assertThat(adaptedFont).isAtLeast(28f)
            assertThat(adaptedFont).isLessThan(112f)
        }

        // 2. Tight height (490 < 140 + 196 + 28 + 140 = 504) where even minFontSize (28px) +
        // 28px spacer overflows remaining space: details MUST collapse while title + button stay
        // visible at full height.
        val mpTight = MeasurePass()
        layout32.root.mNeedsMeasure = true
        layout32.root.measure(layout32.pc, 516f, 516f, 490f, 490f, mpTight)
        assertThat(mpTight.get(layout32.titleBox).isGone).isFalse()
        assertThat(mpTight.get(layout32.buttonCol).isGone).isFalse()
        assertThat(mpTight.get(layout32.buttonCol).h).isWithin(0.01f).of(196f)
        assertThat(mpTight.get(layout32.detailsCol).isGone).isTrue()

        // 3. 2x1 height: only title fits; both button and details collapse.
        val mpTiny = MeasurePass()
        layout32.root.mNeedsMeasure = true
        layout32.root.measure(layout32.pc, 516f, 516f, 180f, 180f, mpTiny)
        assertThat(mpTiny.get(layout32.titleBox).isGone).isFalse()
        assertThat(mpTiny.get(layout32.buttonCol).isGone).isTrue()
        assertThat(mpTiny.get(layout32.detailsCol).isGone).isTrue()

        // 4. Recovery after full collapse: resizing back up from 2x1 -> 3x2 restores both button
        // and adapted details cleanly (no sticky OVERRIDE_GONE or stale constraint cache).
        val mpRecover = MeasurePass()
        layout32.root.mNeedsMeasure = true
        layout32.root.measure(layout32.pc, 816f, 816f, 540f, 540f, mpRecover)
        assertThat(mpRecover.get(layout32.titleBox).isGone).isFalse()
        assertThat(mpRecover.get(layout32.buttonCol).isGone).isFalse()
        assertThat(mpRecover.get(layout32.detailsCol).isGone).isFalse()
        assertThat(readMeasureFontSize(layout32.detailsText)).isAtLeast(28f)
    }

    @Test
    fun collapsibleColumn_autosizeEdgeCases_paddingPriorityFixedAndNonAutosize() {
        val textId = 1
        val longText =
            "When is your flight to Haleiwa? To be best able to help you, I need to know the date of your flight."
        val (_, rc, pc) = makeAutosizeTextContexts(mapOf(textId to longText))

        // Case A: Padded/spaced Column { leadingSpacer(40f); CoreText(autosize) } honors padding,
        // spacedBy, and sequential Compose measurement (spacer keeps 40f, text shrinks to fit).
        val textAfter = buildAutosizeCoreText(101, textId, minFontSize = 20f, maxFontSize = 100f)
        textAfter.updateVariables(rc)
        val leadingSpacer =
            buildBox(
                102,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
            )
        val colSpacedPadded =
            ColumnLayout(null, 100, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 10f)
                .apply {
                    mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                    mList.add(PaddingModifierOperation(0f, 15f, 0f, 15f))
                    leadingSpacer.setParent(this)
                    textAfter.setParent(this)
                    mList.add(leadingSpacer)
                    mList.add(textAfter)
                    inflate()
                }
        val rootA =
            CollapsibleColumnLayout(
                    null,
                    99,
                    -1,
                    0f,
                    0f,
                    0f,
                    0f,
                    ColumnLayout.START,
                    ColumnLayout.TOP,
                    0f,
                )
                .apply {
                    mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                    mList.add(HeightModifierOperation(DimensionModifierOperation.Type.FILL))
                    colSpacedPadded.setParent(this)
                    mList.add(colSpacedPadded)
                    inflate()
                }
        // Min = 30 (pad) + 40 (spacer) + 10 (spacedBy) + 75 (text at 20px) = 155px.
        val mpA = MeasurePass()
        rootA.measure(pc, 500f, 500f, 220f, 220f, mpA)
        assertThat(mpA.get(colSpacedPadded).isGone).isFalse()
        assertThat(mpA.get(leadingSpacer).h).isWithin(0.01f).of(40f)
        assertThat(mpA.get(colSpacedPadded).h).isAtMost(220.01f)
        assertThat(readMeasureFontSize(textAfter)).isAtLeast(20f)
        assertThat(readMeasureFontSize(textAfter)).isLessThan(100f)
        val mpASmall = MeasurePass()
        rootA.mNeedsMeasure = true
        rootA.measure(pc, 500f, 500f, 150f, 150f, mpASmall)
        assertThat(mpASmall.get(colSpacedPadded).isGone).isTrue()

        // Case B: Non-autosize CoreText that overflows MUST still collapse (never clamped to fit!).
        val nonAutosize =
            buildAutosizeCoreText(
                201,
                textId,
                minFontSize = 20f,
                maxFontSize = 100f,
                autosize = false,
                baseFontSize = 60f,
            )
        nonAutosize.updateVariables(rc)
        val header =
            buildBox(
                200,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                ),
            )
        val rootB =
            CollapsibleColumnLayout(
                    null,
                    199,
                    -1,
                    0f,
                    0f,
                    0f,
                    0f,
                    ColumnLayout.START,
                    ColumnLayout.TOP,
                    0f,
                )
                .apply {
                    mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                    mList.add(HeightModifierOperation(DimensionModifierOperation.Type.FILL))
                    header.setParent(this)
                    nonAutosize.setParent(this)
                    mList.add(header)
                    mList.add(nonAutosize)
                    inflate()
                }
        val mpB = MeasurePass()
        rootB.measure(pc, 500f, 500f, 200f, 200f, mpB)
        assertThat(mpB.get(header).isGone).isFalse()
        assertThat(mpB.get(nonAutosize).isGone).isTrue()

        // Case C: Column with explicit EXACT height wrapping autosize CoreText MUST still collapse
        // when remaining budget < exact height.
        val textInExact = buildAutosizeCoreText(301, textId, minFontSize = 20f, maxFontSize = 100f)
        textInExact.updateVariables(rc)
        val exactCol =
            ColumnLayout(null, 300, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 0f)
                .apply {
                    mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                    mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 300f))
                    textInExact.setParent(this)
                    mList.add(textInExact)
                    inflate()
                }
        val rootC =
            CollapsibleColumnLayout(
                    null,
                    299,
                    -1,
                    0f,
                    0f,
                    0f,
                    0f,
                    ColumnLayout.START,
                    ColumnLayout.TOP,
                    0f,
                )
                .apply {
                    mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                    mList.add(HeightModifierOperation(DimensionModifierOperation.Type.FILL))
                    exactCol.setParent(this)
                    mList.add(exactCol)
                    inflate()
                }
        val mpC = MeasurePass()
        rootC.measure(pc, 500f, 500f, 220f, 220f, mpC)
        assertThat(mpC.get(exactCol).isGone).isTrue()

        // Case D: Two priority-ordered autosize items in CollapsibleColumn(spacedBy = 10f).
        val tLow =
            buildAutosizeCoreText(
                401,
                textId,
                minFontSize = 20f,
                maxFontSize = 100f,
                mods =
                    listOf(
                        WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                        CollapsiblePriorityModifierOperation(CollapsiblePriority.VERTICAL, 1f),
                    ),
            )
        val tHigh =
            buildAutosizeCoreText(
                402,
                textId,
                minFontSize = 20f,
                maxFontSize = 100f,
                mods =
                    listOf(
                        WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                        CollapsiblePriorityModifierOperation(CollapsiblePriority.VERTICAL, 2f),
                    ),
            )
        tLow.updateVariables(rc)
        tHigh.updateVariables(rc)
        val rootD =
            CollapsibleColumnLayout(
                    null,
                    399,
                    -1,
                    0f,
                    0f,
                    0f,
                    0f,
                    ColumnLayout.START,
                    ColumnLayout.TOP,
                    10f,
                )
                .apply {
                    mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                    mList.add(HeightModifierOperation(DimensionModifierOperation.Type.FILL))
                    tLow.setParent(this)
                    tHigh.setParent(this)
                    mList.add(tLow)
                    mList.add(tHigh)
                    inflate()
                }
        // At 20px font on 500px width: 3 lines -> 75px min each.
        // Budget 160px: tHigh (prio 2) adapts to <= 160px, tLow (prio 1) collapses cleanly.
        val mpD = MeasurePass()
        rootD.measure(pc, 500f, 500f, 160f, 160f, mpD)
        assertThat(mpD.get(tHigh).isGone).isFalse()
        assertThat(mpD.get(tHigh).h).isAtMost(160.01f)
        assertThat(mpD.get(tHigh).h).isAtLeast(74.9f)
        assertThat(readMeasureFontSize(tHigh)).isAtLeast(20f)
        assertThat(mpD.get(tLow).isGone).isTrue()

        // Budget 60px < 75px min -> both collapse cleanly!
        val mpDSmall = MeasurePass()
        rootD.mNeedsMeasure = true
        rootD.measure(pc, 500f, 500f, 60f, 60f, mpDSmall)
        assertThat(mpDSmall.get(tHigh).isGone).isTrue()
        assertThat(mpDSmall.get(tLow).isGone).isTrue()

        // Case E: Box with vertical padding wrapping autosize CoreText honors padding!
        val tPad = buildAutosizeCoreText(501, textId, minFontSize = 20f, maxFontSize = 100f)
        tPad.updateVariables(rc)
        val paddedBox =
            BoxLayout(null, 500, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP).apply {
                mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                mList.add(PaddingModifierOperation(0f, 30f, 0f, 30f))
                tPad.setParent(this)
                mList.add(tPad)
                inflate()
            }
        val rootE =
            CollapsibleColumnLayout(
                    null,
                    499,
                    -1,
                    0f,
                    0f,
                    0f,
                    0f,
                    ColumnLayout.START,
                    ColumnLayout.TOP,
                    0f,
                )
                .apply {
                    mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                    mList.add(HeightModifierOperation(DimensionModifierOperation.Type.FILL))
                    paddedBox.setParent(this)
                    mList.add(paddedBox)
                    inflate()
                }
        // Min = 60 (padding) + 75 (text at 20px) = 135px.
        val mpEFits = MeasurePass()
        rootE.measure(pc, 500f, 500f, 160f, 160f, mpEFits)
        assertThat(mpEFits.get(paddedBox).isGone).isFalse()
        assertThat(mpEFits.get(paddedBox).h).isAtMost(160.01f)
        assertThat(mpEFits.get(paddedBox).h).isAtLeast(134.9f)

        val mpECollapse = MeasurePass()
        rootE.mNeedsMeasure = true
        rootE.measure(pc, 500f, 500f, 120f, 120f, mpECollapse)
        assertThat(mpECollapse.get(paddedBox).isGone).isTrue()
    }

    @Test
    fun flowLayout_verticalIntrinsics_andAutosizeInCollapsibleColumn() {
        val textId = 1
        val longText =
            "When is your flight to Haleiwa? To be best able to help you, I need to know the date of your flight."
        val (_, rc, pc) = makeAutosizeTextContexts(mapOf(textId to longText))

        // 1. Multi-row FlowLayout vertical intrinsic sums wrapped row heights (and respects
        // maxLines / maxItemsInEachRow).
        val chips =
            (1..4).map { idx ->
                buildBox(
                    600 + idx,
                    listOf(
                        WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 150f),
                        HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                    ),
                )
            }
        val flow =
            FlowLayout(
                    null,
                    600,
                    -1,
                    0f,
                    0f,
                    0f,
                    0f,
                    FlowLayout.START,
                    FlowLayout.TOP,
                    10f,
                    Int.MAX_VALUE,
                    Int.MAX_VALUE,
                )
                .apply {
                    mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                    for (chip in chips) {
                        chip.setParent(this)
                        mList.add(chip)
                    }
                    inflate()
                }
        // Width 350px fits 2 chips per row (150 + 10 + 150 = 310 <= 350) -> 2 rows * 40px = 80px.
        assertThat(CompositionalMeasurePolicy.computeIntrinsic(flow, pc, false, false, 350f))
            .isWithin(0.01f)
            .of(80f)
        // Width 700px fits all 4 chips on 1 row -> 40px.
        assertThat(CompositionalMeasurePolicy.computeIntrinsic(flow, pc, false, false, 700f))
            .isWithin(0.01f)
            .of(40f)
        // Width 200px fits 1 chip per row -> 4 rows * 40px = 160px.
        assertThat(CompositionalMeasurePolicy.computeIntrinsic(flow, pc, false, false, 200f))
            .isWithin(0.01f)
            .of(160f)

        // 2. FlowLayout wrapping a chip row + full-width autosize CoreText inside
        // CollapsibleColumn:
        // min height = 40px (chip row) + 75px (text at 20px on 500px width) = 115px.
        val leadChip =
            buildBox(
                701,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 120f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
            )
        val flowText = buildAutosizeCoreText(702, textId, minFontSize = 20f, maxFontSize = 100f)
        flowText.updateVariables(rc)
        val flowWithAutosize =
            FlowLayout(
                    null,
                    700,
                    -1,
                    0f,
                    0f,
                    0f,
                    0f,
                    FlowLayout.START,
                    FlowLayout.TOP,
                    10f,
                    Int.MAX_VALUE,
                    Int.MAX_VALUE,
                )
                .apply {
                    mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                    leadChip.setParent(this)
                    flowText.setParent(this)
                    mList.add(leadChip)
                    mList.add(flowText)
                    inflate()
                }
        assertThat(
                CompositionalMeasurePolicy.computeIntrinsic(
                    flowWithAutosize,
                    pc,
                    false,
                    false,
                    500f,
                )
            )
            .isWithin(0.01f)
            .of(115f)

        val root =
            CollapsibleColumnLayout(
                    null,
                    699,
                    -1,
                    0f,
                    0f,
                    0f,
                    0f,
                    ColumnLayout.START,
                    ColumnLayout.TOP,
                    0f,
                )
                .apply {
                    mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                    mList.add(HeightModifierOperation(DimensionModifierOperation.Type.FILL))
                    flowWithAutosize.setParent(this)
                    mList.add(flowWithAutosize)
                    inflate()
                }
        // Budget 180px >= 115px min -> adapts and keeps FlowLayout visible with both rows!
        val mpFits = MeasurePass()
        root.measure(pc, 500f, 500f, 180f, 180f, mpFits)
        assertThat(mpFits.get(flowWithAutosize).isGone).isFalse()
        assertThat(mpFits.get(leadChip).isGone).isFalse()
        assertThat(mpFits.get(flowText).isGone).isFalse()
        assertThat(mpFits.get(flowWithAutosize).h).isAtMost(180.01f)
        assertThat(readMeasureFontSize(flowText)).isAtLeast(20f)
        assertThat(readMeasureFontSize(flowText)).isLessThan(100f)

        // Budget 100px < 115px min -> collapses the whole FlowLayout cleanly instead of dropping
        // the text row!
        val mpCollapse = MeasurePass()
        root.mNeedsMeasure = true
        root.measure(pc, 500f, 500f, 100f, 100f, mpCollapse)
        assertThat(mpCollapse.get(flowWithAutosize).isGone).isTrue()
    }

    private data class QuadLayout(
        val rc: RemoteContext,
        val pc: PaintContext,
        val root: CollapsibleColumnLayout,
        val titleBox: BoxLayout,
        val detailsCol: ColumnLayout,
        val detailsText: CoreText,
        val buttonCol: ColumnLayout,
    )
}
