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
import androidx.compose.remote.core.RemoteClock
import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.operations.ComponentValue
import androidx.compose.remote.core.operations.layout.animation.AnimationSpec
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.CollapsibleColumnLayout
import androidx.compose.remote.core.operations.layout.managers.CollapsiblePriority
import androidx.compose.remote.core.operations.layout.managers.CollapsibleRowLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.FitBoxLayout
import androidx.compose.remote.core.operations.layout.managers.FlowLayout
import androidx.compose.remote.core.operations.layout.managers.LayoutManager
import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasurePool
import androidx.compose.remote.core.operations.layout.measure.MeasurePass
import androidx.compose.remote.core.operations.layout.modifiers.AlignByModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.CollapsiblePriorityModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.DimensionConstraintsModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.HeightInModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.HeightModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.PaddingModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.WidthInModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.WidthModifierOperation
import androidx.compose.remote.core.operations.utilities.easing.GeneralEasing
import com.google.common.truth.Truth.assertWithMessage
import java.util.Random
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/**
 * Deterministic seeded property-based tests verifying the universal Lean 4-proven theorems of
 * {@code RemoteLayout/IdealSpec.lean} against {@link LayoutManager#COMPOSITIONAL_MEASURE} on the
 * JVM runtime:
 * 1. Universal parent constraint adherence — even under arbitrary {@code requiredWidthIn} / {@code
 *    requiredHeightIn} chains ({@code ideal_modChain_respects_constraints}).
 * 2. Exact {@code Row} <-> {@code Column} transpose duality across standard, weighted, {@code
 *    SPACE_*}, {@code alignBy} (both axes!), and {@code Collapsible*} containers ({@code
 *    ideal_row_column_transpose_duality}).
 * 3. {@code GONE} child transparency across all 7 layout managers ({@code Box}, {@code Row}, {@code
 *    Column}, {@code CollapsibleRow}, {@code CollapsibleColumn}, {@code Flow}, {@code FitBox})
 *    ({@code ideal_linear_gone_transparent}).
 * 4. Multi-step {@code OPTIMIZATION_NONE} == {@code OPTIMIZATION_ALL} equivalence under dynamic
 *    {@code WRAP} and {@code EXACT} relayout boundaries ({@code ideal_dynamic_boundary_sound}).
 * 5. Dual-box animation invariants: authoritative layout immutability, C0 geometry & opacity
 *    retargeting continuity, {@code [0, 1]} opacity bounds, {@code GONE <-> INVISIBLE} silence,
 *    elapsed-time completion under {@code EASE_OUT_ELASTIC}, and top-down ancestor-to-descendant
 *    {@code POS_ROOT_X/Y} propagation ({@code
 *    ideal_tick_propagates_ancestor_motion_to_descendant_root_pos}).
 */
@RunWith(JUnit4::class)
class CompositionalMeasureLeanPropertyTest {

    private class TestEnv(optLevel: Int = CoreDocument.OPTIMIZATION_ALL) {
        val floats = HashMap<Int, Float>()
        val doc =
            CoreDocument().apply {
                setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE)
                setOptimizationLevel(optLevel)
            }
        val pool = ComponentMeasurePool()
        val rc: RemoteContext =
            mock<RemoteContext> {
                on { document } doReturn doc
                on { componentMeasurePool } doReturn pool
                on { getDensity() } doReturn 1f
                on { getDensityBehavior() } doReturn CoreDocument.DENSITY_BEHAVIOR_PIXELS
                on { getTouchVersion() } doReturn LayoutManager.FIX_TOUCH_EVENT
                on { isAnimationEnabled() } doReturn true
                on { getMode() } doReturn RemoteContext.ContextMode.PAINT
                on { clock } doReturn RemoteClock.SYSTEM
                on { loadFloat(any(), any()) } doAnswer
                    { inv ->
                        floats[inv.getArgument<Int>(0)] = inv.getArgument<Float>(1)
                        Unit
                    }
            }
        val pc: PaintContext =
            mock<PaintContext> {
                on { context } doReturn rc
                on { getDensity() } doReturn 1f
                on { getMeasureVersion() } doReturn LayoutManager.COMPOSITIONAL_MEASURE
                on { isAnimationEnabled() } doReturn true
            }

        init {
            whenever(rc.paintContext).thenReturn(pc)
            rc.mWidth = 400f
            rc.mHeight = 600f
            rc.currentTime = 0L
        }
    }

    private fun buildBox(
        id: Int,
        mods: List<ModifierOperation>,
        children: List<Component> = emptyList(),
        vis: Int = Component.Visibility.VISIBLE,
        alignVal: Float? = null,
    ): BoxLayout {
        val box =
            if (alignVal != null) {
                object : BoxLayout(null, id, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP) {
                    override fun getAlignValue(context: PaintContext, line: Float): Float = alignVal
                }
            } else {
                BoxLayout(null, id, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
            }
        box.mVisibility = vis
        box.setScheduledVisibility(vis)
        for (m in mods) {
            box.mList.add(m as Operation)
        }
        if (alignVal != null) {
            box.mList.add(AlignByModifierOperation(alignVal, 0))
        }
        for (c in children) {
            c.setParent(box)
            box.mList.add(c)
        }
        box.inflate()
        return box
    }

    @Test
    fun property_universalParentConstraintAdherenceEvenWithRequired() {
        val rng = Random(SEED_CONSTRAINTS)
        val env = TestEnv()
        for (trial in 0 until 200) {
            val maxW = (40 + rng.nextInt(360)).toFloat()
            val minW = if (rng.nextBoolean()) 0f else (rng.nextInt(maxW.toInt() + 1)).toFloat()
            val maxH = (40 + rng.nextInt(360)).toFloat()
            val minH = if (rng.nextBoolean()) 0f else (rng.nextInt(maxH.toInt() + 1)).toFloat()

            val nMods = 1 + rng.nextInt(6)
            val mods = ArrayList<ModifierOperation>(nMods)
            for (k in 0 until nMods) {
                when (rng.nextInt(6)) {
                    0 ->
                        mods.add(
                            PaddingModifierOperation(
                                rng.nextInt(30).toFloat(),
                                rng.nextInt(30).toFloat(),
                                rng.nextInt(30).toFloat(),
                                rng.nextInt(30).toFloat(),
                            )
                        )
                    1 ->
                        mods.add(
                            WidthModifierOperation(
                                DimensionModifierOperation.Type.EXACT,
                                (10 + rng.nextInt(300)).toFloat(),
                            )
                        )
                    2 ->
                        mods.add(
                            HeightModifierOperation(
                                DimensionModifierOperation.Type.EXACT,
                                (10 + rng.nextInt(300)).toFloat(),
                            )
                        )
                    3 -> {
                        val lo = rng.nextInt(200).toFloat()
                        val hi = lo + rng.nextInt(200).toFloat()
                        val horiz = rng.nextBoolean()
                        val req = rng.nextBoolean()
                        if (req) {
                            val type =
                                if (horiz) {
                                    DimensionConstraintsModifierOperation
                                        .REQUIRED_HORIZONTAL_CONSTRAINTS
                                } else {
                                    DimensionConstraintsModifierOperation
                                        .REQUIRED_VERTICAL_CONSTRAINTS
                                }
                            mods.add(DimensionConstraintsModifierOperation(type, lo, hi))
                        } else if (horiz) {
                            mods.add(WidthInModifierOperation(lo, hi))
                        } else {
                            mods.add(HeightInModifierOperation(lo, hi))
                        }
                    }
                    4 ->
                        mods.add(
                            WidthModifierOperation(
                                DimensionModifierOperation.Type.FILL,
                                (1 + rng.nextInt(4)) * 0.25f,
                            )
                        )
                    else ->
                        mods.add(
                            HeightModifierOperation(
                                DimensionModifierOperation.Type.FILL,
                                (1 + rng.nextInt(4)) * 0.25f,
                            )
                        )
                }
            }
            val childW = rng.nextInt(300).toFloat()
            val childH = rng.nextInt(300).toFloat()
            val child =
                buildBox(
                    2,
                    listOf(
                        WidthModifierOperation(DimensionModifierOperation.Type.EXACT, childW),
                        HeightModifierOperation(DimensionModifierOperation.Type.EXACT, childH),
                    ),
                )
            val box = buildBox(1, mods, listOf(child))
            val mp = MeasurePass()
            box.measure(env.pc, minW, maxW, minH, maxH, mp)
            val cm = mp.get(box)

            assertWithMessage("trial=$trial w finite").that(cm.w.isFinite()).isTrue()
            assertWithMessage("trial=$trial h finite").that(cm.h.isFinite()).isTrue()
            assertWithMessage("trial=$trial w >= minW").that(cm.w).isAtLeast(minW - TOL)
            assertWithMessage("trial=$trial w <= maxW").that(cm.w).isAtMost(maxW + TOL)
            assertWithMessage("trial=$trial h >= minH").that(cm.h).isAtLeast(minH - TOL)
            assertWithMessage("trial=$trial h <= maxH").that(cm.h).isAtMost(maxH + TOL)
            assertWithMessage("trial=$trial contentW >= 0")
                .that(box.componentModifiers.layoutContentWidth)
                .isAtLeast(-TOL)
            assertWithMessage("trial=$trial contentH >= 0")
                .that(box.componentModifiers.layoutContentHeight)
                .isAtLeast(-TOL)
        }
    }

    @Test
    fun property_exactRowColumnTransposeDuality() {
        val rng = Random(SEED_TRANSPOSE)
        val env = TestEnv()
        val mainPositions =
            intArrayOf(
                RowLayout.START,
                RowLayout.CENTER,
                RowLayout.END,
                RowLayout.SPACE_BETWEEN,
                RowLayout.SPACE_EVENLY,
                RowLayout.SPACE_AROUND,
            )
        val crossPositions = intArrayOf(RowLayout.START, RowLayout.CENTER, RowLayout.END)

        fun mapColMain(p: Int): Int =
            when (p) {
                RowLayout.START -> ColumnLayout.TOP
                RowLayout.END -> ColumnLayout.BOTTOM
                else -> p
            }

        for (trial in 0 until 150) {
            val collapsible = trial >= 100
            val mainPos = mainPositions[rng.nextInt(mainPositions.size)]
            val crossPos = crossPositions[rng.nextInt(crossPositions.size)]
            val spacedBy = if (rng.nextBoolean()) 0f else (4 + rng.nextInt(16)).toFloat()
            val maxMain = (120 + rng.nextInt(280)).toFloat()
            val minMain = if (rng.nextBoolean()) 0f else rng.nextInt(maxMain.toInt() + 1).toFloat()
            val maxCross = (80 + rng.nextInt(200)).toFloat()
            val minCross =
                if (rng.nextBoolean()) 0f else rng.nextInt(maxCross.toInt() + 1).toFloat()

            val n = 1 + rng.nextInt(5)
            val rowChildren = ArrayList<Component>(n)
            val colChildren = ArrayList<Component>(n)
            for (k in 0 until n) {
                val mainSz = (20 + rng.nextInt(90)).toFloat()
                val crossSz = (15 + rng.nextInt(70)).toFloat()
                val useWt = !collapsible && rng.nextInt(4) == 0
                val wt = (1 + rng.nextInt(3)).toFloat()
                val useAlign = !collapsible && !useWt && rng.nextInt(3) == 0
                val alignVal = if (useAlign) (4 + rng.nextInt(30)).toFloat() else null
                val vis =
                    when (rng.nextInt(5)) {
                        0 -> Component.Visibility.GONE
                        1 -> Component.Visibility.INVISIBLE
                        else -> Component.Visibility.VISIBLE
                    }
                val prio =
                    if (collapsible && rng.nextBoolean()) (1 + rng.nextInt(50)).toFloat() else null

                val rMods = ArrayList<ModifierOperation>()
                val cMods = ArrayList<ModifierOperation>()
                if (useWt) {
                    rMods.add(WidthModifierOperation(DimensionModifierOperation.Type.WEIGHT, wt))
                    cMods.add(HeightModifierOperation(DimensionModifierOperation.Type.WEIGHT, wt))
                } else {
                    rMods.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, mainSz))
                    cMods.add(
                        HeightModifierOperation(DimensionModifierOperation.Type.EXACT, mainSz)
                    )
                }
                rMods.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, crossSz))
                cMods.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, crossSz))
                if (prio != null) {
                    rMods.add(
                        CollapsiblePriorityModifierOperation(CollapsiblePriority.HORIZONTAL, prio)
                    )
                    cMods.add(
                        CollapsiblePriorityModifierOperation(CollapsiblePriority.VERTICAL, prio)
                    )
                }

                rowChildren.add(buildBox(k + 2, rMods, vis = vis, alignVal = alignVal))
                colChildren.add(buildBox(k + 2, cMods, vis = vis, alignVal = alignVal))
            }

            val row: LayoutManager =
                if (collapsible) {
                    CollapsibleRowLayout(
                        null,
                        1,
                        -1,
                        0f,
                        0f,
                        0f,
                        0f,
                        mainPos,
                        mapColMain(crossPos),
                        spacedBy,
                    )
                } else {
                    RowLayout(null, 1, -1, 0f, 0f, 0f, 0f, mainPos, mapColMain(crossPos), spacedBy)
                }
            val col: LayoutManager =
                if (collapsible) {
                    CollapsibleColumnLayout(
                        null,
                        1,
                        -1,
                        0f,
                        0f,
                        0f,
                        0f,
                        crossPos,
                        mapColMain(mainPos),
                        spacedBy,
                    )
                } else {
                    ColumnLayout(
                        null,
                        1,
                        -1,
                        0f,
                        0f,
                        0f,
                        0f,
                        crossPos,
                        mapColMain(mainPos),
                        spacedBy,
                    )
                }
            for (c in rowChildren) {
                c.setParent(row)
                row.mList.add(c)
            }
            for (c in colChildren) {
                c.setParent(col)
                col.mList.add(c)
            }
            row.inflate()
            col.inflate()

            val mpR = MeasurePass()
            val mpC = MeasurePass()
            row.measure(env.pc, minMain, maxMain, minCross, maxCross, mpR)
            col.measure(env.pc, minCross, maxCross, minMain, maxMain, mpC)

            val rm = mpR.get(row)
            val cm = mpC.get(col)
            val ctx = "transpose trial=$trial collapsible=$collapsible"
            assertWithMessage("$ctx self w <-> h").that(rm.w).isWithin(TOL).of(cm.h)
            assertWithMessage("$ctx self h <-> w").that(rm.h).isWithin(TOL).of(cm.w)
            assertWithMessage("$ctx selfHidden").that(rm.isSelfHidden).isEqualTo(cm.isSelfHidden)

            for (k in 0 until n) {
                val rch = mpR.get(rowChildren[k])
                val cch = mpC.get(colChildren[k])
                assertWithMessage("$ctx child#$k vis")
                    .that(rch.visibility)
                    .isEqualTo(cch.visibility)
                if (!rch.isGone) {
                    assertWithMessage("$ctx child#$k x <-> y").that(rch.x).isWithin(TOL).of(cch.y)
                    assertWithMessage("$ctx child#$k y <-> x").that(rch.y).isWithin(TOL).of(cch.x)
                    assertWithMessage("$ctx child#$k w <-> h").that(rch.w).isWithin(TOL).of(cch.h)
                    assertWithMessage("$ctx child#$k h <-> w").that(rch.h).isWithin(TOL).of(cch.w)
                }
            }
        }
    }

    @Test
    fun property_goneTransparencyAcrossAllSevenManagers() {
        val rng = Random(SEED_GONE)
        val env = TestEnv()
        val managers = arrayOf("BOX", "ROW", "COL", "CROW", "CCOL", "FLOW", "FITBOX")

        for (mgr in managers) {
            for (trial in 0 until 20) {
                val maxW = (140 + rng.nextInt(220)).toFloat()
                val maxH = (120 + rng.nextInt(200)).toFloat()
                val nActive = 1 + rng.nextInt(4)
                val activeSpecs =
                    List(nActive) { k ->
                        val w = (30 + rng.nextInt(80)).toFloat()
                        val h = (25 + rng.nextInt(60)).toFloat()
                        val vis =
                            if (rng.nextInt(4) == 0) Component.Visibility.INVISIBLE
                            else Component.Visibility.VISIBLE
                        val prio = (1 + rng.nextInt(30)).toFloat()
                        Quad(k + 10, w, h, vis, prio)
                    }

                fun makeManager(): LayoutManager =
                    when (mgr) {
                        "BOX" ->
                            BoxLayout(
                                null,
                                1,
                                -1,
                                0f,
                                0f,
                                0f,
                                0f,
                                BoxLayout.CENTER,
                                BoxLayout.CENTER,
                            )
                        "ROW" ->
                            RowLayout(
                                null,
                                1,
                                -1,
                                0f,
                                0f,
                                0f,
                                0f,
                                RowLayout.SPACE_EVENLY,
                                RowLayout.CENTER,
                                8f,
                            )
                        "COL" ->
                            ColumnLayout(
                                null,
                                1,
                                -1,
                                0f,
                                0f,
                                0f,
                                0f,
                                ColumnLayout.CENTER,
                                ColumnLayout.SPACE_BETWEEN,
                                8f,
                            )
                        "CROW" ->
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
                                6f,
                            )
                        "CCOL" ->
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
                                6f,
                            )
                        "FLOW" ->
                            FlowLayout(
                                null,
                                1,
                                -1,
                                0f,
                                0f,
                                0f,
                                0f,
                                RowLayout.START,
                                RowLayout.TOP,
                                6f,
                                100,
                                100,
                            )
                        else ->
                            FitBoxLayout(
                                null,
                                1,
                                -1,
                                0f,
                                0f,
                                0f,
                                0f,
                                BoxLayout.START,
                                BoxLayout.TOP,
                            )
                    }

                fun makeChild(q: Quad): BoxLayout {
                    val mods = ArrayList<ModifierOperation>()
                    mods.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, q.w))
                    mods.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, q.h))
                    if (mgr == "CROW") {
                        mods.add(
                            CollapsiblePriorityModifierOperation(
                                CollapsiblePriority.HORIZONTAL,
                                q.prio,
                            )
                        )
                    } else if (mgr == "CCOL") {
                        mods.add(
                            CollapsiblePriorityModifierOperation(
                                CollapsiblePriority.VERTICAL,
                                q.prio,
                            )
                        )
                    }
                    return buildBox(q.id, mods, vis = q.vis)
                }

                val cleanMgr = makeManager()
                val cleanKids = activeSpecs.map { makeChild(it) }
                for (c in cleanKids) {
                    c.setParent(cleanMgr)
                    cleanMgr.mList.add(c)
                }
                cleanMgr.inflate()

                val withGoneMgr = makeManager()
                val withGoneActiveKids = ArrayList<BoxLayout>()
                var goneId = 100
                for (q in activeSpecs) {
                    if (rng.nextBoolean()) {
                        val g =
                            makeChild(
                                Quad(
                                    goneId++,
                                    (50 + rng.nextInt(150)).toFloat(),
                                    (50 + rng.nextInt(150)).toFloat(),
                                    Component.Visibility.GONE,
                                    999f,
                                )
                            )
                        g.setParent(withGoneMgr)
                        withGoneMgr.mList.add(g)
                    }
                    val a = makeChild(q)
                    a.setParent(withGoneMgr)
                    withGoneMgr.mList.add(a)
                    withGoneActiveKids.add(a)
                }
                val trailingGone =
                    makeChild(Quad(goneId, 180f, 180f, Component.Visibility.GONE, 999f))
                trailingGone.setParent(withGoneMgr)
                withGoneMgr.mList.add(trailingGone)
                withGoneMgr.inflate()

                val mpClean = MeasurePass()
                val mpGone = MeasurePass()
                cleanMgr.measure(env.pc, 0f, maxW, 0f, maxH, mpClean)
                withGoneMgr.measure(env.pc, 0f, maxW, 0f, maxH, mpGone)

                val ctx = "gone mgr=$mgr trial=$trial"
                assertWithMessage("$ctx container w")
                    .that(mpGone.get(withGoneMgr).w)
                    .isWithin(TOL)
                    .of(mpClean.get(cleanMgr).w)
                assertWithMessage("$ctx container h")
                    .that(mpGone.get(withGoneMgr).h)
                    .isWithin(TOL)
                    .of(mpClean.get(cleanMgr).h)
                assertWithMessage("$ctx selfHidden")
                    .that(mpGone.get(withGoneMgr).isSelfHidden)
                    .isEqualTo(mpClean.get(cleanMgr).isSelfHidden)
                for (k in cleanKids.indices) {
                    val ca = mpClean.get(cleanKids[k])
                    val ga = mpGone.get(withGoneActiveKids[k])
                    assertWithMessage("$ctx kid#$k vis")
                        .that(ga.visibility)
                        .isEqualTo(ca.visibility)
                    if (!ca.isGone) {
                        assertWithMessage("$ctx kid#$k x").that(ga.x).isWithin(TOL).of(ca.x)
                        assertWithMessage("$ctx kid#$k y").that(ga.y).isWithin(TOL).of(ca.y)
                        assertWithMessage("$ctx kid#$k w").that(ga.w).isWithin(TOL).of(ca.w)
                        assertWithMessage("$ctx kid#$k h").that(ga.h).isWithin(TOL).of(ca.h)
                    }
                }
            }
        }
    }

    @Test
    fun property_dynamicRelayoutBoundaryEquivalence_optNoneEqualsOptAll() {
        val rng = Random(SEED_RELAYOUT)
        for (trial in 0 until 80) {
            val envNone = TestEnv(CoreDocument.OPTIMIZATION_NONE)
            val envAll = TestEnv(CoreDocument.OPTIMIZATION_ALL)

            class TreePair(val env: TestEnv) {
                val root = RootLayoutComponent(1)
                val outer =
                    ColumnLayout(
                        null,
                        2,
                        -1,
                        0f,
                        0f,
                        0f,
                        0f,
                        ColumnLayout.START,
                        ColumnLayout.TOP,
                        8f,
                    )
                val leafAWidth = WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f)
                val leafAHeight =
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f)
                val leafA = buildBox(4, listOf(leafAWidth, leafAHeight))
                val leafBWidth = WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 120f)
                val leafBHeight =
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f)
                val leafB = buildBox(5, listOf(leafBWidth, leafBHeight))
                val wrapCard = buildBox(3, emptyList(), listOf(leafA, leafB))
                val sibling =
                    buildBox(
                        6,
                        listOf(
                            WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 80f),
                            HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 30f),
                        ),
                    )
                val all = listOf(outer, wrapCard, leafA, leafB, sibling)

                init {
                    root.setDocument(env.doc)
                    wrapCard.setParent(outer)
                    sibling.setParent(outer)
                    outer.mList.add(wrapCard)
                    outer.mList.add(sibling)
                    outer.inflate()
                    outer.setParent(root)
                    root.mList.add(outer)
                    root.mNeedsMeasure = true
                }

                fun runPass(w: Float, h: Float) {
                    env.rc.mWidth = w
                    env.rc.mHeight = h
                    root.layout(env.rc)
                }
            }

            val tNone = TreePair(envNone)
            val tAll = TreePair(envAll)
            tNone.runPass(400f, 600f)
            tAll.runPass(400f, 600f)

            for (step in 0 until 5) {
                val newAw = (40 + rng.nextInt(180)).toFloat()
                val newAh = (20 + rng.nextInt(120)).toFloat()
                val newVis =
                    if (rng.nextInt(5) == 0) Component.Visibility.GONE
                    else Component.Visibility.VISIBLE
                val rootW = if (rng.nextInt(4) == 0) (300 + rng.nextInt(200)).toFloat() else 400f
                val rootH = 600f

                for (t in listOf(tNone, tAll)) {
                    t.leafAWidth.setValue(newAw)
                    t.leafAHeight.setValue(newAh)
                    t.leafA.setVisibility(newVis)
                    t.leafA.invalidateMeasure()
                    if (rootW != t.root.layoutWidth) {
                        t.root.mNeedsMeasure = true
                    }
                    t.runPass(rootW, rootH)
                }

                for (i in tNone.all.indices) {
                    val a = tNone.all[i]
                    val b = tAll.all[i]
                    val ctx = "relayout trial=$trial step=$step comp#${a.componentId}"
                    assertWithMessage("$ctx vis").that(b.layoutVis).isEqualTo(a.layoutVis)
                    assertWithMessage("$ctx x").that(b.layoutX).isWithin(TOL).of(a.layoutX)
                    assertWithMessage("$ctx y").that(b.layoutY).isWithin(TOL).of(a.layoutY)
                    assertWithMessage("$ctx w").that(b.layoutWidth).isWithin(TOL).of(a.layoutWidth)
                    assertWithMessage("$ctx h")
                        .that(b.layoutHeight)
                        .isWithin(TOL)
                        .of(a.layoutHeight)
                }
            }
        }
    }

    @Test
    fun property_dualBoxAnimationC0ContinuityAndLiveTickInvariants() {
        val rng = Random(SEED_ANIM)
        val easings =
            intArrayOf(
                GeneralEasing.CUBIC_LINEAR,
                GeneralEasing.CUBIC_STANDARD,
                GeneralEasing.EASE_OUT_ELASTIC,
                GeneralEasing.EASE_OUT_BOUNCE,
            )

        for (trial in 0 until 120) {
            val env = TestEnv()
            val dur = (60 + rng.nextInt(180)).toFloat()
            val easing = easings[rng.nextInt(easings.size)]
            val spec =
                AnimationSpec(
                    1,
                    dur,
                    easing,
                    dur,
                    GeneralEasing.CUBIC_LINEAR,
                    AnimationSpec.ANIMATION.FADE_IN,
                    AnimationSpec.ANIMATION.FADE_OUT,
                    0,
                    0,
                    AnimationSpec.SEQUENCE.CONCURRENT,
                    AnimationSpec.SEQUENCE.CONCURRENT,
                )

            val parent = BoxLayout(null, 1, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
            parent.setAnimationSpec(spec)
            val childX = (5 + rng.nextInt(30)).toFloat()
            val childY = (5 + rng.nextInt(20)).toFloat()
            val child = BoxLayout(null, 2, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
            child.setParent(parent)
            parent.mList.add(child)
            parent.addComponentValue(ComponentValue(ComponentValue.POS_X, 1, 201))
            child.addComponentValue(ComponentValue(ComponentValue.POS_ROOT_X, 2, 202))
            child.addComponentValue(ComponentValue(ComponentValue.POS_ROOT_Y, 2, 203))
            parent.inflate()

            val root = RootLayoutComponent(0)
            root.setDocument(env.doc)
            parent.setParent(root)
            root.mList.add(parent)

            var curTime = 0L
            var curX = rng.nextInt(200).toFloat()
            var curY = rng.nextInt(100).toFloat()
            var curW = (40 + rng.nextInt(100)).toFloat()
            var curH = (30 + rng.nextInt(80)).toFloat()
            var curVis = Component.Visibility.VISIBLE

            fun apply(nowMs: Long, x: Float, y: Float, w: Float, h: Float, vis: Int) {
                env.rc.currentTime = nowMs
                val mp = MeasurePass()
                mp.get(parent).apply {
                    this.x = x
                    this.y = y
                    this.w = w
                    this.h = h
                    this.visibility = vis
                }
                mp.get(child).apply {
                    this.x = childX
                    this.y = childY
                    this.w = 20f
                    this.h = 15f
                    this.visibility = Component.Visibility.VISIBLE
                }
                parent.layout(env.rc, mp)
            }

            apply(curTime, curX, curY, curW, curH, curVis)
            for (step in 0 until 4) {
                curTime += (10 + rng.nextInt(dur.toInt() + 40)).toLong()
                val animBefore = parent.mComponentAnimation
                animBefore?.evaluate(curTime)
                val xBefore = animBefore?.presentedX ?: curX
                val yBefore = animBefore?.presentedY ?: curY
                val alphaBefore =
                    animBefore?.presentedAlpha
                        ?: if (curVis == Component.Visibility.VISIBLE) 1f else 0f

                val nextX = rng.nextInt(260).toFloat()
                val nextY = rng.nextInt(140).toFloat()
                val nextW = (40 + rng.nextInt(120)).toFloat()
                val nextH = (30 + rng.nextInt(90)).toFloat()
                val nextVis =
                    when (rng.nextInt(4)) {
                        0 -> Component.Visibility.GONE
                        1 -> Component.Visibility.INVISIBLE
                        else -> Component.Visibility.VISIBLE
                    }
                val wasHidden = curVis != Component.Visibility.VISIBLE
                val nowHidden = nextVis != Component.Visibility.VISIBLE

                apply(curTime, nextX, nextY, nextW, nextH, nextVis)

                val animAfter = parent.mComponentAnimation
                animAfter?.evaluate(curTime)
                val xAfter = animAfter?.presentedX ?: nextX
                val yAfter = animAfter?.presentedY ?: nextY
                val alphaAfter =
                    animAfter?.presentedAlpha
                        ?: if (nextVis == Component.Visibility.VISIBLE) 1f else 0f
                val ctx = "anim trial=$trial step=$step easing=$easing"

                // 1. Dual-box immutability: authoritative layout snapshot equals target
                // immediately.
                assertWithMessage("$ctx layoutX").that(parent.layoutX).isWithin(TOL).of(nextX)
                assertWithMessage("$ctx layoutY").that(parent.layoutY).isWithin(TOL).of(nextY)
                assertWithMessage("$ctx layoutW").that(parent.layoutWidth).isWithin(TOL).of(nextW)
                assertWithMessage("$ctx layoutH").that(parent.layoutHeight).isWithin(TOL).of(nextH)

                // 2. C0 continuity at retarget instant (when both before and after are active).
                if (!wasHidden && !nowHidden) {
                    assertWithMessage("$ctx C0 x").that(xAfter).isWithin(TOL).of(xBefore)
                    assertWithMessage("$ctx C0 y").that(yAfter).isWithin(TOL).of(yBefore)
                }
                assertWithMessage("$ctx C0 alpha").that(alphaAfter).isWithin(TOL).of(alphaBefore)
                assertWithMessage("$ctx alpha in [0,1]").that(alphaAfter).isAtLeast(-TOL)
                assertWithMessage("$ctx alpha in [0,1]").that(alphaAfter).isAtMost(1f + TOL)

                // 3. Mid-flight live tick propagates exact presented ancestor coords to descendant!
                val sampleT = curTime + (dur * 0.4f).toLong()
                env.rc.currentTime = sampleT
                parent.tickAnimationsCompositional(env.rc, false)
                val liveAnim = parent.mComponentAnimation
                val presX = liveAnim?.presentedX ?: parent.layoutX
                val presY = liveAnim?.presentedY ?: parent.layoutY
                val presAlpha =
                    liveAnim?.presentedAlpha
                        ?: if (nextVis == Component.Visibility.VISIBLE) 1f else 0f
                assertWithMessage("$ctx sample alpha in [0,1]").that(presAlpha).isAtLeast(-TOL)
                assertWithMessage("$ctx sample alpha in [0,1]").that(presAlpha).isAtMost(1f + TOL)
                assertWithMessage("$ctx parent POS_X")
                    .that(env.floats[201]!!)
                    .isWithin(TOL)
                    .of(presX)
                assertWithMessage("$ctx descendant POS_ROOT_X")
                    .that(env.floats[202]!!)
                    .isWithin(TOL)
                    .of(presX + childX)
                assertWithMessage("$ctx descendant POS_ROOT_Y")
                    .that(env.floats[203]!!)
                    .isWithin(TOL)
                    .of(presY + childY)
                // Tick MUST NOT mutate authoritative layout snapshot!
                assertWithMessage("$ctx layoutX after tick")
                    .that(parent.layoutX)
                    .isWithin(TOL)
                    .of(nextX)

                // 4. Elapsed-time completion (even for EASE_OUT_ELASTIC / EASE_OUT_BOUNCE!).
                val doneT = curTime + dur.toLong() + 1L
                if (liveAnim != null && !nowHidden) {
                    liveAnim.evaluate(doneT)
                    assertWithMessage("$ctx done x")
                        .that(liveAnim.presentedX)
                        .isWithin(TOL)
                        .of(nextX)
                    assertWithMessage("$ctx done y")
                        .that(liveAnim.presentedY)
                        .isWithin(TOL)
                        .of(nextY)
                }

                curX = nextX
                curY = nextY
                curW = nextW
                curH = nextH
                curVis = nextVis
            }
        }
    }

    private data class Quad(
        val id: Int,
        val w: Float,
        val h: Float,
        val vis: Int,
        val prio: Float,
    )

    companion object {
        private const val TOL = 1e-2f
        private const val SEED_CONSTRAINTS = 20260601L
        private const val SEED_TRANSPOSE = 20260602L
        private const val SEED_GONE = 20260603L
        private const val SEED_RELAYOUT = 20260604L
        private const val SEED_ANIM = 20260605L
    }
}
