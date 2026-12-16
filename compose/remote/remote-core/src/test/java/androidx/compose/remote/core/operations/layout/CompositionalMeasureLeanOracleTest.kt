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
import androidx.compose.remote.core.RemoteComposeState
import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.operations.ComponentValue
import androidx.compose.remote.core.operations.DrawContent
import androidx.compose.remote.core.operations.FloatFunctionDefine
import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.core.operations.layout.animation.AnimationSpec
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
import androidx.compose.remote.core.operations.layout.managers.StateLayout
import androidx.compose.remote.core.operations.layout.managers.TextStyle
import androidx.compose.remote.core.operations.layout.managers.policies.CompositionalMeasurePolicy
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasurePool
import androidx.compose.remote.core.operations.layout.measure.MeasurePass
import androidx.compose.remote.core.operations.layout.modifiers.AlignByModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.BackgroundModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.CollapsiblePriorityModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.DimensionConstraintsModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.HeightInModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.HeightModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.OffsetModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.PaddingModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ScrollModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.WidthInModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.WidthModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ZIndexModifierOperation
import androidx.compose.remote.core.operations.paint.PaintBundle
import androidx.compose.remote.core.operations.utilities.easing.GeneralEasing
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/**
 * Lean 4 specification oracle tests for {@link LayoutManager#COMPOSITIONAL_MEASURE}.
 *
 * Every {@link OracleCase} vector is generated directly by compiling and executing
 * `RemoteLayout/IdealSpec.lean` via `LeanCompositionalTestGen.lean` over exact rational (`Rat`)
 * arithmetic into `src/test/resources/lean_compositional_oracles.txt`. The suite verifies 2,550
 * targeted and seeded-generated cases across twenty-three categories (twenty here, plus
 * `INCREMENTAL_RELAYOUT`, `FRAME_QUIESCENCE`, and `PAINT_VAR_QUIESCENCE` in
 * [CompositionalMeasureIncrementalOracleTest]):
 * 1. Compositional modifier chains (`evalModChain`: 250 vectors).
 * 2. Unified axis-polymorphic `RowLayout` / `ColumnLayout` (`measureLinear`: 250 vectors).
 * 3. `CollapsibleRowLayout`, `CollapsibleColumnLayout`, and `FitBoxLayout` (150 vectors).
 * 4. Dual-box `ComponentAnimation` timelines (100 vectors).
 * 5. Hit-testing (`evalModChain.hitRects` & `zOrderHitTest`: 100 vectors).
 * 6. DP density scaling (`Length.toPx`: 80 vectors at densities 1.5x–3.0x).
 * 7. Two-level nested containers (70 vectors: `Column`-of-`Row`s and `Row`-of-`Column`s).
 * 8. `BoxLayout` 9-way alignment & fractional `fillMax*` (`measureBox`: 100 vectors).
 * 9. `FlowLayout` multi-row wrapping, `maxItemsInEachRow`, `maxLines`, weights (`measureFlow`:
 *    150).
 * 10. Paint-phase decorator frames (`evalModChain.drawRects` via `paintCompositional`: 100
 *     vectors).
 * 11. Single-pass scroll overflow & content dims (`evalModChain.scrollMax`: 50 vectors).
 * 12. `StateLayout` cross-state handoff & multi-state transitions (`seedTransitionOrigin`: 100
 *     vectors).
 * 13. Nested same-axis `Collapsible` partial collapse + multi-frame `Collapsible`/`FitBox`
 *     shrink-to-zero recovery (`collapsibleSelectTree`, `fitBoxSelect`: 100 vectors).
 * 14. Multi-frame tree layout (`FitBox` swap, exit-fade painting, ancestor `GONE → VISIBLE`
 *     descendant snap) & live animated decorator tracking (`applyLayoutTree`, `evalModChain` at
 *     `presentedBox`: 100 vectors).
 * 15. Custom visibility paint dispatch & `CONCURRENT`/`BEFORE`/`AFTER` sequencing with real
 *     `DrawContent` `saveLayer` + `drawRect` verification (`PresenceTrack`: 100 vectors).
 * 16. Visibility edge cases (`GONE ↔ INVISIBLE` silence, `VISIBLE ↔ INVISIBLE` animations with
 *     `CONCURRENT`/`BEFORE` enter), 3-level parent–child visibility composition & hit-testing
 *     (`chainEffectiveVis`), and depth-3 2D multi-ancestor `tickTree` / re-entry snap
 *     (`VISIBILITY_AND_HIERARCHY`: 100 vectors).
 * 17. Depth-3 nested same-axis `Collapsible` with priority reordering & weighted outer leaf
 *     (`collapsibleSelectTree`), plus `CUBIC_OVERSHOOT` & `EASE_OUT_BOUNCE` non-linear easing
 *     timelines (`DEEP_COLLAPSIBLE_AND_EASING`: 100 vectors).
 * 18. Intrinsic size queries & `.intrinsic` modifier chains (`evalIntrinsicChain`,
 *     `computeLinearIntrinsic`, `evalModChainWithIntrinsic`: 50 vectors).
 * 19. Scroll viewport `FILL_PARENT_MAX_*` propagation (`evalModChain` viewport tracking: 50
 *     vectors).
 */
@RunWith(JUnit4::class)
class CompositionalMeasureLeanOracleTest {

    internal data class OracleCase(val name: String, val spec: String, val expected: String)

    private class TestEnv(
        optLevel: Int = CoreDocument.OPTIMIZATION_ALL,
        density: Float = 1f,
        densityBehavior: Int = CoreDocument.DENSITY_BEHAVIOR_PIXELS,
    ) {
        val floats = HashMap<Int, Float>()
        val objects = HashMap<Int, Any>()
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
                on { getDensity() } doReturn density
                on { getDensityBehavior() } doReturn densityBehavior
                on { getTouchVersion() } doReturn LayoutManager.FIX_TOUCH_EVENT
                on { isAnimationEnabled() } doReturn true
                on { getMode() } doReturn RemoteContext.ContextMode.PAINT
                on { clock } doReturn RemoteClock.SYSTEM
                on { getObject(any()) } doAnswer { inv -> objects[inv.getArgument<Int>(0)] }
                on { loadFloat(any(), any()) } doAnswer
                    { inv ->
                        floats[inv.getArgument<Int>(0)] = inv.getArgument<Float>(1)
                        Unit
                    }
            }
        val pc: PaintContext =
            mock<PaintContext> {
                on { context } doReturn rc
                on { getDensity() } doReturn density
                on { getDensityBehavior() } doReturn densityBehavior
                on { getMeasureVersion() } doReturn LayoutManager.COMPOSITIONAL_MEASURE
                on { isAnimationEnabled() } doReturn true
            }

        init {
            whenever(rc.paintContext).thenReturn(pc)
            rc.mRemoteComposeState = RemoteComposeState()
            rc.mWidth = 1000f
            rc.mHeight = 1000f
            rc.currentTime = 0L
        }
    }

    private fun parseOptBound(s: String): Float = if (s == "-") Float.MAX_VALUE else s.toFloat()

    private fun parseOptConstraint(s: String): Float = if (s == "-") -1f else s.toFloat()

    private fun parseVis(s: String): Int =
        when (s) {
            "V" -> Component.Visibility.VISIBLE
            "I" -> Component.Visibility.INVISIBLE
            "G" -> Component.Visibility.GONE
            else -> error("Unknown vis: $s")
        }

    private fun parseAlign(s: String, horizontal: Boolean): Int =
        when (s) {
            "S" -> if (horizontal) RowLayout.START else ColumnLayout.TOP
            "C" -> RowLayout.CENTER
            "E" -> if (horizontal) RowLayout.END else ColumnLayout.BOTTOM
            else -> error("Unknown align: $s")
        }

    private fun parseArrange(s: String, horizontal: Boolean): Pair<Int, Float> =
        when {
            s == "SB" -> RowLayout.SPACE_BETWEEN to 0f
            s == "SE" -> RowLayout.SPACE_EVENLY to 0f
            s == "SA" -> RowLayout.SPACE_AROUND to 0f
            s.startsWith("A:") -> {
                val parts = s.split(":")
                parseAlign(parts[1], horizontal) to parts[2].toFloat()
            }
            else -> error("Unknown arrange: $s")
        }

    private fun parseMod(
        tok: String,
        onDrawTag: ((Int) -> Unit)? = null,
    ): ModifierOperation {
        val parts = tok.split(":")
        return when (parts[0]) {
            "P" -> {
                val ps = parts[1].split(",").map { it.toFloat() }
                PaddingModifierOperation(ps[0], ps[1], ps[2], ps[3])
            }
            "S" -> {
                val horiz = parts[1] == "H"
                val lo = parseOptConstraint(parts[2])
                val hi = parseOptConstraint(parts[3])
                val req = parts[4] == "1"
                if (req) {
                    val type =
                        if (horiz) {
                            DimensionConstraintsModifierOperation.REQUIRED_HORIZONTAL_CONSTRAINTS
                        } else {
                            DimensionConstraintsModifierOperation.REQUIRED_VERTICAL_CONSTRAINTS
                        }
                    DimensionConstraintsModifierOperation(type, lo, hi)
                } else if (lo >= 0f && hi >= 0f && lo == hi) {
                    if (horiz) {
                        WidthModifierOperation(DimensionModifierOperation.Type.EXACT, lo)
                    } else {
                        HeightModifierOperation(DimensionModifierOperation.Type.EXACT, lo)
                    }
                } else {
                    if (horiz) {
                        WidthInModifierOperation(lo, hi)
                    } else {
                        HeightInModifierOperation(lo, hi)
                    }
                }
            }
            "F" -> {
                val horiz = parts[1] == "H"
                val frac = parts[2].toFloat()
                if (horiz) {
                    WidthModifierOperation(DimensionModifierOperation.Type.FILL, frac)
                } else {
                    HeightModifierOperation(DimensionModifierOperation.Type.FILL, frac)
                }
            }
            "FP" -> {
                val horiz = parts[1] == "H"
                val frac = parts[2].toFloat()
                if (horiz) {
                    WidthModifierOperation(
                        DimensionModifierOperation.Type.FILL_PARENT_MAX_WIDTH,
                        frac,
                    )
                } else {
                    HeightModifierOperation(
                        DimensionModifierOperation.Type.FILL_PARENT_MAX_HEIGHT,
                        frac,
                    )
                }
            }
            "IN" -> {
                val horiz = parts[1] == "H"
                val isMax = parts[2] == "1"
                val type =
                    if (isMax) {
                        DimensionModifierOperation.Type.INTRINSIC_MAX
                    } else {
                        DimensionModifierOperation.Type.INTRINSIC_MIN
                    }
                if (horiz) {
                    WidthModifierOperation(type, 0f)
                } else {
                    HeightModifierOperation(type, 0f)
                }
            }
            "O" -> {
                val os = parts[1].split(",").map { it.toFloat() }
                OffsetModifierOperation(os[0], os[1])
            }
            "D" -> {
                val tag = parts[1].toInt()
                if (onDrawTag != null) {
                    object : BackgroundModifierOperation(0, 0, 0, 0, tag / 10f, 0f, 0f, 1f, 0) {
                        override fun paint(context: PaintContext) {
                            onDrawTag(tag)
                            super.paint(context)
                        }
                    }
                } else {
                    BackgroundModifierOperation(0, 0, 0, 0, tag / 10f, 0f, 0f, 1f, 0)
                }
            }
            "K" -> ClickModifierOperation()
            "SC" -> {
                val dir = if (parts[1] == "H") 1 else 0
                ScrollModifierOperation(dir, 0f, Utils.asNan(201), Utils.asNan(202))
            }
            else -> error("Unknown modifier token: $tok")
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
    fun leanOracle_compositionalModifierChains_250Vectors() {
        val cases = section("MOD_CHAIN", 250)
        val env = TestEnv()
        for (tc in cases) {
            val parts = tc.spec.split("|")
            val bounds = parts[0].split(",").map { it.toFloat() }
            val childDims = parts[1].split(",").map { it.toFloat() }
            val mods =
                if (parts[2].isEmpty()) emptyList() else parts[2].split(";").map { parseMod(it) }

            val children =
                if (childDims[0] > 0f || childDims[1] > 0f) {
                    listOf(
                        buildBox(
                            2,
                            listOf(
                                WidthModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    childDims[0],
                                ),
                                HeightModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    childDims[1],
                                ),
                            ),
                        )
                    )
                } else {
                    emptyList()
                }
            val box = buildBox(1, mods, children)
            val mp = MeasurePass()
            box.measure(env.pc, bounds[0], bounds[1], bounds[2], bounds[3], mp)
            val cm = mp.get(box)

            val exp = tc.expected.split(",").map { it.toFloat() }
            val ctx = "${tc.name} [${tc.spec}]"
            assertWithMessage("$ctx w").that(cm.w).isWithin(TOL).of(exp[0])
            assertWithMessage("$ctx h").that(cm.h).isWithin(TOL).of(exp[1])
            assertWithMessage("$ctx contentW")
                .that(box.componentModifiers.layoutContentWidth)
                .isWithin(TOL)
                .of(exp[2])
            assertWithMessage("$ctx contentH")
                .that(box.componentModifiers.layoutContentHeight)
                .isWithin(TOL)
                .of(exp[3])
            assertWithMessage("$ctx contentOriginX")
                .that(box.componentModifiers.layoutContentOriginX)
                .isWithin(TOL)
                .of(exp[4])
            assertWithMessage("$ctx contentOriginY")
                .that(box.componentModifiers.layoutContentOriginY)
                .isWithin(TOL)
                .of(exp[5])
        }
    }

    @Test
    fun leanOracle_unifiedLinearRowAndColumn_250Vectors() {
        val cases = section("LINEAR", 250)
        for (optLevel in
            intArrayOf(CoreDocument.OPTIMIZATION_NONE, CoreDocument.OPTIMIZATION_ALL)) {
            val env = TestEnv(optLevel)
            for (tc in cases) {
                val parts = tc.spec.split("|")
                val horiz = parts[0] == "H"
                val bStr = parts[1].split(",")
                val minW = bStr[0].toFloat()
                val maxW = parseOptBound(bStr[1])
                val minH = bStr[2].toFloat()
                val maxH = parseOptBound(bStr[3])
                val (mainPos, spacedBy) = parseArrange(parts[2], horiz)
                val crossPos = parseAlign(parts[3], !horiz)

                val itemSpecs = parts[4].split(";")
                val children = ArrayList<Component>(itemSpecs.size)
                for (it in itemSpecs) {
                    val f = it.split(",")
                    val id = f[0].toInt()
                    val iw = f[1].toFloat()
                    val ih = f[2].toFloat()
                    val wt = if (f[3] == "-") null else f[3].toFloat()
                    val ab = if (f[4] == "-") null else f[4].toFloat()
                    val vis = parseVis(f[5])
                    val mods = ArrayList<ModifierOperation>()
                    if (horiz) {
                        if (wt != null) {
                            mods.add(
                                WidthModifierOperation(DimensionModifierOperation.Type.WEIGHT, wt)
                            )
                        } else {
                            mods.add(
                                WidthModifierOperation(DimensionModifierOperation.Type.EXACT, iw)
                            )
                        }
                        mods.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, ih))
                    } else {
                        mods.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, iw))
                        if (wt != null) {
                            mods.add(
                                HeightModifierOperation(DimensionModifierOperation.Type.WEIGHT, wt)
                            )
                        } else {
                            mods.add(
                                HeightModifierOperation(DimensionModifierOperation.Type.EXACT, ih)
                            )
                        }
                    }
                    children.add(buildBox(id, mods, vis = vis, alignVal = ab))
                }

                val container: LayoutManager =
                    if (horiz) {
                        RowLayout(null, 1, -1, 0f, 0f, 0f, 0f, mainPos, crossPos, spacedBy)
                    } else {
                        ColumnLayout(null, 1, -1, 0f, 0f, 0f, 0f, crossPos, mainPos, spacedBy)
                    }
                for (c in children) {
                    c.setParent(container)
                    container.mList.add(c)
                }
                container.inflate()

                val mp = MeasurePass()
                container.measure(env.pc, minW, maxW, minH, maxH, mp)
                val selfM = mp.get(container)

                val expParts = tc.expected.split("|")
                val expSize = expParts[0].split(",").map { it.toFloat() }
                val ctx = "${tc.name} (opt=$optLevel) [${tc.spec}]"
                assertWithMessage("$ctx container.w").that(selfM.w).isWithin(TOL).of(expSize[0])
                assertWithMessage("$ctx container.h").that(selfM.h).isWithin(TOL).of(expSize[1])

                val expById = HashMap<Int, List<String>>()
                if (expParts[1].isNotEmpty()) {
                    for (entry in expParts[1].split(";")) {
                        val ec = entry.split(":")
                        expById[ec[0].toInt()] = ec[1].split(",")
                    }
                }
                for (ch in children) {
                    val cm = mp.get(ch)
                    val ef = expById[ch.componentId]
                    val cCtx = "$ctx child#${ch.componentId}"
                    if (ef == null) {
                        assertWithMessage("$cCtx gone").that(cm.isGone).isTrue()
                    } else {
                        val expVis = parseVis(ef[4])
                        assertWithMessage("$cCtx vis").that(cm.visibility).isEqualTo(expVis)
                        assertWithMessage("$cCtx x").that(cm.x).isWithin(TOL).of(ef[0].toFloat())
                        assertWithMessage("$cCtx y").that(cm.y).isWithin(TOL).of(ef[1].toFloat())
                        assertWithMessage("$cCtx w").that(cm.w).isWithin(TOL).of(ef[2].toFloat())
                        assertWithMessage("$cCtx h").that(cm.h).isWithin(TOL).of(ef[3].toFloat())
                    }
                }
            }
        }
    }

    @Test
    fun leanOracle_collapsibleAndFitBox_150Vectors() {
        val cases = section("COLLAPSIBLE_FITBOX", 150)
        for (optLevel in
            intArrayOf(CoreDocument.OPTIMIZATION_NONE, CoreDocument.OPTIMIZATION_ALL)) {
            val env = TestEnv(optLevel)
            for (tc in cases) {
                val parts = tc.spec.split("|")
                val expParts = tc.expected.split("|")
                val expSelfHidden = expParts[0] == "1"
                val ctx = "${tc.name} (opt=$optLevel) [${tc.spec}]"

                if (parts[0] == "C") {
                    val horiz = parts[1] == "H"
                    val limit = parts[2].toFloat()
                    val sp = parts[3].toFloat()
                    val itemSpecs = parts[4].split(";")
                    val children = ArrayList<Component>(itemSpecs.size)
                    for (it in itemSpecs) {
                        val f = it.split(",")
                        val id = f[0].toInt()
                        val iw = f[1].toFloat()
                        val ih = f[2].toFloat()
                        val pr = if (f[3] == "-") null else f[3].toFloat()
                        val vis = parseVis(f[4])
                        val wt = if (f.size > 5 && f[5] != "-") f[5].toFloat() else null
                        val minMain = if (f.size > 6 && f[6] != "-") f[6].toFloat() else null
                        val mods = ArrayList<ModifierOperation>()
                        if (wt != null) {
                            if (horiz) {
                                mods.add(
                                    WidthModifierOperation(
                                        DimensionModifierOperation.Type.WEIGHT,
                                        wt,
                                    )
                                )
                                if (minMain != null) {
                                    mods.add(WidthInModifierOperation(minMain, -1f))
                                }
                                mods.add(
                                    HeightModifierOperation(
                                        DimensionModifierOperation.Type.EXACT,
                                        ih,
                                    )
                                )
                            } else {
                                mods.add(
                                    WidthModifierOperation(
                                        DimensionModifierOperation.Type.EXACT,
                                        iw,
                                    )
                                )
                                mods.add(
                                    HeightModifierOperation(
                                        DimensionModifierOperation.Type.WEIGHT,
                                        wt,
                                    )
                                )
                                if (minMain != null) {
                                    mods.add(HeightInModifierOperation(minMain, -1f))
                                }
                            }
                        } else {
                            mods.add(
                                WidthModifierOperation(DimensionModifierOperation.Type.EXACT, iw)
                            )
                            mods.add(
                                HeightModifierOperation(DimensionModifierOperation.Type.EXACT, ih)
                            )
                        }
                        if (pr != null) {
                            val orientation =
                                if (horiz) {
                                    CollapsiblePriority.HORIZONTAL
                                } else {
                                    CollapsiblePriority.VERTICAL
                                }
                            mods.add(CollapsiblePriorityModifierOperation(orientation, pr))
                        }
                        children.add(buildBox(id, mods, vis = vis))
                    }
                    val container: LayoutManager =
                        if (horiz) {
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
                                sp,
                            )
                        } else {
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
                                sp,
                            )
                        }
                    for (c in children) {
                        c.setParent(container)
                        container.mList.add(c)
                    }
                    container.inflate()

                    val mp = MeasurePass()
                    val maxW = if (horiz) limit else 1000f
                    val maxH = if (horiz) 1000f else limit
                    container.measure(env.pc, 0f, maxW, 0f, maxH, mp)
                    val selfM = mp.get(container)
                    assertWithMessage("$ctx selfHidden")
                        .that(selfM.isSelfHidden)
                        .isEqualTo(expSelfHidden)
                    assertWithMessage("$ctx selfGone").that(selfM.isGone).isEqualTo(expSelfHidden)

                    val expVisList = expParts[1].split(";")
                    for (i in children.indices) {
                        val ch = children[i]
                        val ev = parseVis(expVisList[i].split(":")[1])
                        val actualVis = mp.get(ch).visibility
                        val cCtx = "$ctx child#${ch.componentId}"
                        when (ev) {
                            Component.Visibility.GONE ->
                                assertWithMessage("$cCtx gone")
                                    .that(Component.Visibility.isGone(actualVis))
                                    .isTrue()
                            Component.Visibility.INVISIBLE ->
                                assertWithMessage("$cCtx invisible")
                                    .that(Component.Visibility.isInvisible(actualVis))
                                    .isTrue()
                            Component.Visibility.VISIBLE ->
                                assertWithMessage("$cCtx visible")
                                    .that(Component.Visibility.isVisible(actualVis))
                                    .isTrue()
                        }
                    }
                } else {
                    val b = parts[1].split(",").map { it.toFloat() }
                    val itemSpecs = parts[2].split(";")
                    val children = ArrayList<Component>(itemSpecs.size)
                    for (it in itemSpecs) {
                        val f = it.split(",")
                        val id = f[0].toInt()
                        val iw = f[1].toFloat()
                        val ih = f[2].toFloat()
                        val vis = parseVis(f[3])
                        children.add(
                            buildBox(
                                id,
                                listOf(
                                    WidthModifierOperation(
                                        DimensionModifierOperation.Type.EXACT,
                                        iw,
                                    ),
                                    HeightModifierOperation(
                                        DimensionModifierOperation.Type.EXACT,
                                        ih,
                                    ),
                                ),
                                vis = vis,
                            )
                        )
                    }
                    val fitBox =
                        FitBoxLayout(null, 1, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
                    for (c in children) {
                        c.setParent(fitBox)
                        fitBox.mList.add(c)
                    }
                    fitBox.inflate()
                    val mp = MeasurePass()
                    fitBox.measure(env.pc, 0f, b[0], 0f, b[1], mp)
                    val selfM = mp.get(fitBox)
                    assertWithMessage("$ctx selfHidden")
                        .that(selfM.isSelfHidden)
                        .isEqualTo(expSelfHidden)
                    assertWithMessage("$ctx selfGone").that(selfM.isGone).isEqualTo(expSelfHidden)

                    val selId = if (expParts[1] == "-") null else expParts[1].toInt()
                    for (ch in children) {
                        val cm = mp.get(ch)
                        if (ch.componentId == selId) {
                            assertWithMessage("$ctx selected#${ch.componentId} not gone")
                                .that(cm.isGone)
                                .isFalse()
                        } else {
                            assertWithMessage("$ctx unselected#${ch.componentId} gone")
                                .that(cm.isGone)
                                .isTrue()
                        }
                    }
                }
            }
        }
    }

    @Test
    fun leanOracle_dualBoxAnimationAndTickTimelines_100Vectors() {
        val cases = section("ANIMATION", 100)
        for (tc in cases) {
            val env = TestEnv()
            val parts = tc.spec.split("|")
            val ctx = "${tc.name} [${tc.spec}]"
            if (parts[0] == "G") {
                val v = parts[1].split(",").map { it.toFloat() }
                val x0 = v[0]
                val x1 = v[1]
                val x2 = v[2]
                val childX = v[3]
                val dur = v[4]
                val tMid = v[5].toLong()
                val tAfter = v[6].toLong()
                val tDone = v[7].toLong()

                val spec =
                    AnimationSpec(
                        1,
                        dur,
                        GeneralEasing.CUBIC_LINEAR,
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
                val child = BoxLayout(null, 2, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
                child.setParent(parent)
                parent.mList.add(child)
                parent.addComponentValue(ComponentValue(ComponentValue.POS_X, 1, 101))
                child.addComponentValue(ComponentValue(ComponentValue.POS_ROOT_X, 2, 102))
                parent.inflate()

                val root = RootLayoutComponent(0)
                root.setDocument(env.doc)
                parent.setParent(root)
                root.mList.add(parent)

                fun applyStep(nowMs: Long, px: Float) {
                    env.rc.currentTime = nowMs
                    val mp = MeasurePass()
                    mp.get(parent).apply {
                        x = px
                        y = 0f
                        w = 100f
                        h = 50f
                        visibility = Component.Visibility.VISIBLE
                    }
                    mp.get(child).apply {
                        x = childX
                        y = 10f
                        w = 30f
                        h = 20f
                        visibility = Component.Visibility.VISIBLE
                    }
                    parent.layout(env.rc, mp)
                    parent.tickAnimationsCompositional(env.rc, false)
                }

                applyStep(0L, x0)
                applyStep(0L, x1)
                applyStep(tMid, x2)

                val expParts = tc.expected.split("|")
                val expSamples = expParts[0].split(";")
                val expLayoutX = expParts[1].toFloat()

                val times = longArrayOf(tMid, tAfter, tDone)
                for (i in times.indices) {
                    env.rc.currentTime = times[i]
                    parent.tickAnimationsCompositional(env.rc, false)
                    val ep = expSamples[i].split(",").map { it.toFloat() }
                    assertWithMessage("$ctx t=${times[i]} parent.POS_X")
                        .that(env.floats[101]!!)
                        .isWithin(TOL)
                        .of(ep[0])
                    assertWithMessage("$ctx t=${times[i]} child.POS_ROOT_X")
                        .that(env.floats[102]!!)
                        .isWithin(TOL)
                        .of(ep[1])
                    assertWithMessage("$ctx t=${times[i]} layoutX immutable")
                        .that(parent.layoutX)
                        .isWithin(TOL)
                        .of(expLayoutX)
                }
            } else {
                val v = parts[1].split(",").map { it.toFloat() }
                val dur = v[0]
                val tRev = v[1].toLong()
                val tHalf = v[2].toLong()
                val tDone = v[3].toLong()

                val spec =
                    AnimationSpec(
                        1,
                        dur,
                        GeneralEasing.CUBIC_LINEAR,
                        dur,
                        GeneralEasing.CUBIC_LINEAR,
                        AnimationSpec.ANIMATION.FADE_IN,
                        AnimationSpec.ANIMATION.FADE_OUT,
                        0,
                        0,
                        AnimationSpec.SEQUENCE.CONCURRENT,
                        AnimationSpec.SEQUENCE.CONCURRENT,
                    )
                val box = BoxLayout(null, 1, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
                box.setAnimationSpec(spec)
                box.inflate()

                fun step(nowMs: Long, vis: Int) {
                    env.rc.currentTime = nowMs
                    val mp = MeasurePass()
                    mp.get(box).apply {
                        x = 0f
                        y = 0f
                        w = 100f
                        h = 50f
                        visibility = vis
                    }
                    box.layout(env.rc, mp)
                }

                step(0L, Component.Visibility.VISIBLE)
                step(0L, Component.Visibility.GONE)
                box.mComponentAnimation!!.evaluate(tRev)
                val alphaBefore = box.mComponentAnimation!!.presentedAlpha
                step(tRev, Component.Visibility.VISIBLE)
                box.mComponentAnimation!!.evaluate(tRev)
                val alphaAtRev = box.mComponentAnimation!!.presentedAlpha
                box.mComponentAnimation!!.evaluate(tHalf)
                val alphaHalf = box.mComponentAnimation!!.presentedAlpha
                box.mComponentAnimation!!.evaluate(tDone)
                val alphaDone = box.mComponentAnimation!!.presentedAlpha

                val exp = tc.expected.split(",").map { it.toFloat() }
                assertWithMessage("$ctx alphaBefore").that(alphaBefore).isWithin(TOL).of(exp[0])
                assertWithMessage("$ctx alphaAtRev (C0)").that(alphaAtRev).isWithin(TOL).of(exp[1])
                assertWithMessage("$ctx alphaHalf").that(alphaHalf).isWithin(TOL).of(exp[2])
                assertWithMessage("$ctx alphaDone").that(alphaDone).isWithin(TOL).of(exp[3])
            }
        }
    }

    @Test
    fun leanOracle_hitTestingCoordinatorFramesAndZOrder_100Vectors() {
        val cases = section("HIT_TEST", 100)
        val env = TestEnv()
        for (tc in cases) {
            val parts = tc.spec.split("|")
            val ctx = "${tc.name} [${tc.spec}]"
            if (parts[0] == "M") {
                val maxDims = parts[1].split(",").map { it.toFloat() }
                val mods = parts[2].split(";").map { parseMod(it) }
                val probes =
                    parts[3].split(";").map { p ->
                        val xy = p.split(",")
                        xy[0].toFloat() to xy[1].toFloat()
                    }
                val expHits = tc.expected.split(";").map { it == "1" }

                val box = buildBox(1, mods)
                val mp = MeasurePass()
                box.measure(env.pc, 0f, maxDims[0], 0f, maxDims[1], mp)
                box.layout(env.rc, mp)

                for (i in probes.indices) {
                    val (px, py) = probes[i]
                    val expHit = expHits[i]
                    val containsHit =
                        box.componentModifiers.containsInteractiveFrame(env.rc, px, py)
                    val clickHit = box.onClick(env.rc, env.doc, px, py)
                    assertWithMessage("$ctx probe#$i ($px,$py) containsInteractiveFrame")
                        .that(containsHit)
                        .isEqualTo(expHit)
                    assertWithMessage("$ctx probe#$i ($px,$py) onClick")
                        .that(clickHit)
                        .isEqualTo(expHit)
                }
            } else {
                val probe = parts[1].split(",").map { it.toFloat() }
                val px = probe[0]
                val py = probe[1]
                val itemSpecs = parts[2].split(";")
                var hitChildId: Int? = null

                val children = ArrayList<BoxLayout>(itemSpecs.size)
                val childRects = ArrayList<FloatArray>(itemSpecs.size)
                val childVis = IntArray(itemSpecs.size)
                for (idx in itemSpecs.indices) {
                    val f = itemSpecs[idx].split(",")
                    val id = f[0].toInt()
                    val cx = f[1].toFloat()
                    val cy = f[2].toFloat()
                    val cw = f[3].toFloat()
                    val ch = f[4].toFloat()
                    val z = f[5].toFloat()
                    val vis = parseVis(f[6])
                    val interactive = f[7] == "1"

                    val mods = ArrayList<ModifierOperation>()
                    mods.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, cw))
                    mods.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, ch))
                    mods.add(ZIndexModifierOperation(z))
                    if (interactive) {
                        mods.add(
                            object : ClickModifierOperation() {
                                override fun onClick(
                                    context: RemoteContext,
                                    document: CoreDocument,
                                    component: Component,
                                    x: Float,
                                    y: Float,
                                ): Boolean {
                                    val handled = super.onClick(context, document, component, x, y)
                                    if (handled) {
                                        hitChildId = component.componentId
                                    }
                                    return handled
                                }
                            }
                        )
                    }
                    children.add(buildBox(id, mods, vis = vis))
                    childRects.add(floatArrayOf(cx, cy, cw, ch))
                    childVis[idx] = vis
                }

                val parent = BoxLayout(null, 1, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
                for (c in children) {
                    c.setParent(parent)
                    parent.mList.add(c)
                }
                parent.inflate()

                val mp = MeasurePass()
                for (idx in children.indices) {
                    val ch = children[idx]
                    val r = childRects[idx]
                    ch.measure(env.pc, 0f, 500f, 0f, 500f, mp)
                    mp.get(ch).apply {
                        x = r[0]
                        y = r[1]
                        w = r[2]
                        h = r[3]
                        visibility = childVis[idx]
                    }
                }
                mp.get(parent).apply {
                    x = 0f
                    y = 0f
                    w = 500f
                    h = 500f
                    visibility = Component.Visibility.VISIBLE
                }
                parent.layout(env.rc, mp)

                val handled = parent.onClick(env.rc, env.doc, px, py)
                val expId = if (tc.expected == "-") null else tc.expected.toInt()
                assertWithMessage("$ctx handled").that(handled).isEqualTo(expId != null)
                assertWithMessage("$ctx hitChildId").that(hitChildId).isEqualTo(expId)
            }
        }
    }

    @Test
    fun leanOracle_dpDensityScaling_80Vectors() {
        val cases = section("DENSITY", 80)
        for (tc in cases) {
            val parts = tc.spec.split("|")
            val density = parts[1].toFloat()
            val env =
                TestEnv(
                    optLevel = CoreDocument.OPTIMIZATION_ALL,
                    density = density,
                    densityBehavior = CoreDocument.DENSITY_BEHAVIOR_DP,
                )
            val ctx = "${tc.name} [${tc.spec}]"
            if (parts[0] == "DM") {
                val maxDims = parts[2].split(",").map { it.toFloat() }
                val mods = parts[3].split(";").map { parseMod(it) }
                val box = buildBox(1, mods)
                val mp = MeasurePass()
                box.measure(env.pc, 0f, maxDims[0], 0f, maxDims[1], mp)
                val cm = mp.get(box)

                val exp = tc.expected.split(",").map { it.toFloat() }
                assertWithMessage("$ctx w").that(cm.w).isWithin(TOL).of(exp[0])
                assertWithMessage("$ctx h").that(cm.h).isWithin(TOL).of(exp[1])
                assertWithMessage("$ctx contentW")
                    .that(box.componentModifiers.layoutContentWidth)
                    .isWithin(TOL)
                    .of(exp[2])
                assertWithMessage("$ctx contentH")
                    .that(box.componentModifiers.layoutContentHeight)
                    .isWithin(TOL)
                    .of(exp[3])
                assertWithMessage("$ctx contentOriginX")
                    .that(box.componentModifiers.layoutContentOriginX)
                    .isWithin(TOL)
                    .of(exp[4])
                assertWithMessage("$ctx contentOriginY")
                    .that(box.componentModifiers.layoutContentOriginY)
                    .isWithin(TOL)
                    .of(exp[5])
            } else {
                val horiz = parts[2] == "H"
                val maxDims = parts[3].split(",").map { it.toFloat() }
                val (mainPos, spacedBy) = parseArrange(parts[4], horiz)
                val crossPos = parseAlign(parts[5], !horiz)
                val itemSpecs = parts[6].split(";")
                val children = ArrayList<Component>(itemSpecs.size)
                for (it in itemSpecs) {
                    val f = it.split(",")
                    val id = f[0].toInt()
                    val iw = f[1].toFloat()
                    val ih = f[2].toFloat()
                    val wt = if (f[3] == "-") null else f[3].toFloat()
                    val vis = parseVis(f[4])
                    val mods = ArrayList<ModifierOperation>()
                    if (horiz) {
                        if (wt != null) {
                            mods.add(
                                WidthModifierOperation(DimensionModifierOperation.Type.WEIGHT, wt)
                            )
                        } else {
                            mods.add(
                                WidthModifierOperation(DimensionModifierOperation.Type.EXACT, iw)
                            )
                        }
                        mods.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, ih))
                    } else {
                        mods.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, iw))
                        if (wt != null) {
                            mods.add(
                                HeightModifierOperation(DimensionModifierOperation.Type.WEIGHT, wt)
                            )
                        } else {
                            mods.add(
                                HeightModifierOperation(DimensionModifierOperation.Type.EXACT, ih)
                            )
                        }
                    }
                    children.add(buildBox(id, mods, vis = vis))
                }

                val container: LayoutManager =
                    if (horiz) {
                        RowLayout(null, 1, -1, 0f, 0f, 0f, 0f, mainPos, crossPos, spacedBy)
                    } else {
                        ColumnLayout(null, 1, -1, 0f, 0f, 0f, 0f, crossPos, mainPos, spacedBy)
                    }
                for (c in children) {
                    c.setParent(container)
                    container.mList.add(c)
                }
                container.inflate()

                val mp = MeasurePass()
                container.measure(env.pc, 0f, maxDims[0], 0f, maxDims[1], mp)
                val selfM = mp.get(container)

                val expParts = tc.expected.split("|")
                val expSize = expParts[0].split(",").map { it.toFloat() }
                assertWithMessage("$ctx container.w").that(selfM.w).isWithin(TOL).of(expSize[0])
                assertWithMessage("$ctx container.h").that(selfM.h).isWithin(TOL).of(expSize[1])

                val expById = HashMap<Int, List<String>>()
                if (expParts[1].isNotEmpty()) {
                    for (entry in expParts[1].split(";")) {
                        val ec = entry.split(":")
                        expById[ec[0].toInt()] = ec[1].split(",")
                    }
                }
                for (ch in children) {
                    val cm = mp.get(ch)
                    val ef = expById[ch.componentId]
                    val cCtx = "$ctx child#${ch.componentId}"
                    if (ef == null) {
                        assertWithMessage("$cCtx gone").that(cm.isGone).isTrue()
                    } else {
                        assertWithMessage("$cCtx vis")
                            .that(cm.visibility)
                            .isEqualTo(parseVis(ef[4]))
                        assertWithMessage("$cCtx x").that(cm.x).isWithin(TOL).of(ef[0].toFloat())
                        assertWithMessage("$cCtx y").that(cm.y).isWithin(TOL).of(ef[1].toFloat())
                        assertWithMessage("$cCtx w").that(cm.w).isWithin(TOL).of(ef[2].toFloat())
                        assertWithMessage("$cCtx h").that(cm.h).isWithin(TOL).of(ef[3].toFloat())
                    }
                }
            }
        }
    }

    @Test
    fun leanOracle_nestedTwoLevelContainers_70Vectors() {
        val cases = section("NESTED", 70)
        for (optLevel in
            intArrayOf(CoreDocument.OPTIMIZATION_NONE, CoreDocument.OPTIMIZATION_ALL)) {
            val env = TestEnv(optLevel)
            for (tc in cases) {
                val parts = tc.spec.split("|")
                val outerHoriz = parts[0] == "H"
                val innerHoriz = !outerHoriz
                val outerMax = parts[1].split(",").map { it.toFloat() }
                val outerPad = parts[2].toFloat()
                val (outerMain, outerSp) = parseArrange(parts[3], outerHoriz)
                val outerCross = parseAlign(parts[4], !outerHoriz)

                val midContainers = ArrayList<LayoutManager>()
                val activeLeavesByMid = HashMap<Int, List<Component>>()
                for (midSpec in parts[5].split(";")) {
                    val mpParts = midSpec.split("@")
                    val mf = mpParts[0].split(",")
                    val midId = mf[0].toInt()
                    val midPad = mf[1].toFloat()
                    val (midMain, midSp) = parseArrange(mf[2], innerHoriz)
                    val midCross = parseAlign(mf[3], !innerHoriz)
                    val midVis = parseVis(mf[4])

                    val leaves = ArrayList<Component>()
                    for (leafSpec in mpParts[1].split("/")) {
                        val lf = leafSpec.split(",")
                        val lid = lf[0].toInt()
                        val lw = lf[1].toFloat()
                        val lh = lf[2].toFloat()
                        val lv = parseVis(lf[3])
                        leaves.add(
                            buildBox(
                                lid,
                                listOf(
                                    WidthModifierOperation(
                                        DimensionModifierOperation.Type.EXACT,
                                        lw,
                                    ),
                                    HeightModifierOperation(
                                        DimensionModifierOperation.Type.EXACT,
                                        lh,
                                    ),
                                ),
                                vis = lv,
                            )
                        )
                    }
                    val mid: LayoutManager =
                        if (innerHoriz) {
                            RowLayout(null, midId, -1, 0f, 0f, 0f, 0f, midMain, midCross, midSp)
                        } else {
                            ColumnLayout(null, midId, -1, 0f, 0f, 0f, 0f, midCross, midMain, midSp)
                        }
                    mid.mVisibility = midVis
                    mid.setScheduledVisibility(midVis)
                    if (midPad > 0f) {
                        mid.mList.add(PaddingModifierOperation(midPad, midPad, midPad, midPad))
                    }
                    for (lf in leaves) {
                        lf.setParent(mid)
                        mid.mList.add(lf)
                    }
                    mid.inflate()
                    midContainers.add(mid)
                    activeLeavesByMid[midId] = leaves
                }

                val outer: LayoutManager =
                    if (outerHoriz) {
                        RowLayout(null, 1, -1, 0f, 0f, 0f, 0f, outerMain, outerCross, outerSp)
                    } else {
                        ColumnLayout(null, 1, -1, 0f, 0f, 0f, 0f, outerCross, outerMain, outerSp)
                    }
                if (outerPad > 0f) {
                    outer.mList.add(
                        PaddingModifierOperation(outerPad, outerPad, outerPad, outerPad)
                    )
                }
                for (mid in midContainers) {
                    mid.setParent(outer)
                    outer.mList.add(mid)
                }
                outer.inflate()

                val mp = MeasurePass()
                outer.measure(env.pc, 0f, outerMax[0], 0f, outerMax[1], mp)
                val selfM = mp.get(outer)

                val expParts = tc.expected.split("|")
                val expOuter = expParts[0].split(",").map { it.toFloat() }
                val ctx = "${tc.name} (opt=$optLevel) [${tc.spec}]"
                assertWithMessage("$ctx outer.w").that(selfM.w).isWithin(TOL).of(expOuter[0])
                assertWithMessage("$ctx outer.h").that(selfM.h).isWithin(TOL).of(expOuter[1])

                val expMids = HashMap<Int, List<String>>()
                if (expParts[1].isNotEmpty()) {
                    for (entry in expParts[1].split(";")) {
                        val ec = entry.split(":")
                        expMids[ec[0].toInt()] = ec[1].split(",")
                    }
                }
                val expLeaves = HashMap<Int, List<String>>()
                if (expParts[2].isNotEmpty()) {
                    for (entry in expParts[2].split(";")) {
                        val ec = entry.split(":")
                        expLeaves[ec[0].toInt()] = ec[1].split(",")
                    }
                }

                for (mid in midContainers) {
                    val mm = mp.get(mid)
                    val ef = expMids[mid.componentId]
                    val mCtx = "$ctx mid#${mid.componentId}"
                    if (ef == null) {
                        assertWithMessage("$mCtx gone").that(mm.isGone).isTrue()
                    } else {
                        assertWithMessage("$mCtx vis")
                            .that(mm.visibility)
                            .isEqualTo(parseVis(ef[4]))
                        assertWithMessage("$mCtx x").that(mm.x).isWithin(TOL).of(ef[0].toFloat())
                        assertWithMessage("$mCtx y").that(mm.y).isWithin(TOL).of(ef[1].toFloat())
                        assertWithMessage("$mCtx w").that(mm.w).isWithin(TOL).of(ef[2].toFloat())
                        assertWithMessage("$mCtx h").that(mm.h).isWithin(TOL).of(ef[3].toFloat())

                        for (lf in activeLeavesByMid[mid.componentId].orEmpty()) {
                            val lm = mp.get(lf)
                            val lef = expLeaves[lf.componentId]
                            val lCtx = "$ctx leaf#${lf.componentId}"
                            if (lef == null) {
                                assertWithMessage("$lCtx gone").that(lm.isGone).isTrue()
                            } else {
                                assertWithMessage("$lCtx vis")
                                    .that(lm.visibility)
                                    .isEqualTo(parseVis(lef[4]))
                                assertWithMessage("$lCtx x")
                                    .that(lm.x)
                                    .isWithin(TOL)
                                    .of(lef[0].toFloat())
                                assertWithMessage("$lCtx y")
                                    .that(lm.y)
                                    .isWithin(TOL)
                                    .of(lef[1].toFloat())
                                assertWithMessage("$lCtx w")
                                    .that(lm.w)
                                    .isWithin(TOL)
                                    .of(lef[2].toFloat())
                                assertWithMessage("$lCtx h")
                                    .that(lm.h)
                                    .isWithin(TOL)
                                    .of(lef[3].toFloat())
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun leanOracle_boxLayoutAlignmentAndFill_100Vectors() {
        val cases = section("BOX", 100)
        for (optLevel in
            intArrayOf(CoreDocument.OPTIMIZATION_NONE, CoreDocument.OPTIMIZATION_ALL)) {
            val env = TestEnv(optLevel)
            for (tc in cases) {
                val parts = tc.spec.split("|")
                val bounds = parts[0].split(",").map { it.toFloat() }
                val alignParts = parts[1].split(",")
                val hAlign = parseAlign(alignParts[0], horizontal = true)
                val vAlign = parseAlign(alignParts[1], horizontal = false)
                val itemSpecs = parts[2].split(";")
                val children = ArrayList<Component>(itemSpecs.size)
                for (it in itemSpecs) {
                    val f = it.split(",")
                    val id = f[0].toInt()
                    val iw = f[1].toFloat()
                    val ih = f[2].toFloat()
                    val fw = if (f[3] == "-") null else f[3].toFloat()
                    val fh = if (f[4] == "-") null else f[4].toFloat()
                    val vis = parseVis(f[5])
                    val mods = ArrayList<ModifierOperation>()
                    if (fw != null) {
                        mods.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL, fw))
                    } else {
                        mods.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, iw))
                    }
                    if (fh != null) {
                        mods.add(HeightModifierOperation(DimensionModifierOperation.Type.FILL, fh))
                    } else {
                        mods.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, ih))
                    }
                    children.add(buildBox(id, mods, vis = vis))
                }
                val box = BoxLayout(null, 1, -1, 0f, 0f, 0f, 0f, hAlign, vAlign)
                for (c in children) {
                    c.setParent(box)
                    box.mList.add(c)
                }
                box.inflate()

                val mp = MeasurePass()
                box.measure(env.pc, bounds[0], bounds[1], bounds[2], bounds[3], mp)
                val selfM = mp.get(box)

                val expParts = tc.expected.split("|")
                val expSize = expParts[0].split(",").map { it.toFloat() }
                val ctx = "${tc.name} (opt=$optLevel) [${tc.spec}]"
                assertWithMessage("$ctx box.w").that(selfM.w).isWithin(TOL).of(expSize[0])
                assertWithMessage("$ctx box.h").that(selfM.h).isWithin(TOL).of(expSize[1])

                val expById = HashMap<Int, List<String>>()
                if (expParts[1].isNotEmpty()) {
                    for (entry in expParts[1].split(";")) {
                        val ec = entry.split(":")
                        expById[ec[0].toInt()] = ec[1].split(",")
                    }
                }
                for (ch in children) {
                    val cm = mp.get(ch)
                    val ef = expById[ch.componentId]
                    val cCtx = "$ctx child#${ch.componentId}"
                    if (ef == null) {
                        assertWithMessage("$cCtx gone").that(cm.isGone).isTrue()
                    } else {
                        assertWithMessage("$cCtx vis")
                            .that(cm.visibility)
                            .isEqualTo(parseVis(ef[4]))
                        assertWithMessage("$cCtx x").that(cm.x).isWithin(TOL).of(ef[0].toFloat())
                        assertWithMessage("$cCtx y").that(cm.y).isWithin(TOL).of(ef[1].toFloat())
                        assertWithMessage("$cCtx w").that(cm.w).isWithin(TOL).of(ef[2].toFloat())
                        assertWithMessage("$cCtx h").that(cm.h).isWithin(TOL).of(ef[3].toFloat())
                    }
                }
            }
        }
    }

    @Test
    fun leanOracle_flowLayoutMultiRowAndWeights_150Vectors() {
        val cases = section("FLOW", 150)
        for (optLevel in
            intArrayOf(CoreDocument.OPTIMIZATION_NONE, CoreDocument.OPTIMIZATION_ALL)) {
            val env = TestEnv(optLevel)
            for (tc in cases) {
                val parts = tc.spec.split("|")
                val bounds = parts[0].split(",").map { it.toFloat() }
                val (hPos, spacedBy) = parseArrange(parts[1], horizontal = true)
                val vPos = parseAlign(parts[2], horizontal = false)
                val limits = parts[3].split(",").map { it.toInt() }
                val maxItems = limits[0]
                val maxLines = limits[1]
                val itemSpecs = parts[4].split(";")
                val children = ArrayList<Component>(itemSpecs.size)
                for (it in itemSpecs) {
                    val f = it.split(",")
                    val id = f[0].toInt()
                    val iw = f[1].toFloat()
                    val ih = f[2].toFloat()
                    val wt = if (f[3] == "-") null else f[3].toFloat()
                    val minW = if (f[4] == "-") null else f[4].toFloat()
                    val vis = parseVis(f[5])
                    val mods = ArrayList<ModifierOperation>()
                    if (wt != null) {
                        mods.add(WidthModifierOperation(DimensionModifierOperation.Type.WEIGHT, wt))
                        if (minW != null) {
                            mods.add(WidthInModifierOperation(minW, -1f))
                        }
                    } else {
                        mods.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, iw))
                    }
                    mods.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, ih))
                    children.add(buildBox(id, mods, vis = vis))
                }
                val flow =
                    FlowLayout(
                        null,
                        1,
                        -1,
                        0f,
                        0f,
                        0f,
                        0f,
                        hPos,
                        vPos,
                        spacedBy,
                        maxItems,
                        maxLines,
                    )
                for (c in children) {
                    c.setParent(flow)
                    flow.mList.add(c)
                }
                flow.inflate()

                val mp = MeasurePass()
                flow.measure(env.pc, bounds[0], bounds[1], bounds[2], bounds[3], mp)
                val selfM = mp.get(flow)

                val expParts = tc.expected.split("|")
                val expSize = expParts[0].split(",").map { it.toFloat() }
                val ctx = "${tc.name} (opt=$optLevel) [${tc.spec}]"
                assertWithMessage("$ctx flow.w").that(selfM.w).isWithin(TOL).of(expSize[0])
                assertWithMessage("$ctx flow.h").that(selfM.h).isWithin(TOL).of(expSize[1])

                val expById = HashMap<Int, List<String>>()
                if (expParts[1].isNotEmpty()) {
                    for (entry in expParts[1].split(";")) {
                        val ec = entry.split(":")
                        expById[ec[0].toInt()] = ec[1].split(",")
                    }
                }
                for (ch in children) {
                    val cm = mp.get(ch)
                    val ef = expById[ch.componentId]
                    val cCtx = "$ctx child#${ch.componentId}"
                    if (ef == null) {
                        assertWithMessage("$cCtx gone").that(cm.isGone).isTrue()
                    } else {
                        assertWithMessage("$cCtx vis")
                            .that(cm.visibility)
                            .isEqualTo(parseVis(ef[4]))
                        assertWithMessage("$cCtx x").that(cm.x).isWithin(TOL).of(ef[0].toFloat())
                        assertWithMessage("$cCtx y").that(cm.y).isWithin(TOL).of(ef[1].toFloat())
                        assertWithMessage("$cCtx w").that(cm.w).isWithin(TOL).of(ef[2].toFloat())
                        assertWithMessage("$cCtx h").that(cm.h).isWithin(TOL).of(ef[3].toFloat())
                    }
                }
            }
        }
    }

    @Test
    fun leanOracle_paintPhaseDrawFrames_100Vectors() {
        val cases = section("DRAW_FRAMES", 100)
        for (tc in cases) {
            val env = TestEnv()
            var tx = 0f
            var ty = 0f
            var saveDepth = 0
            var savePaintDepth = 0
            var currentTag = -1
            val recordedRects = ArrayList<Pair<Int, FloatArray>>()
            whenever(env.pc.translate(any(), any())).thenAnswer { inv ->
                tx += inv.getArgument<Float>(0)
                ty += inv.getArgument<Float>(1)
                Unit
            }
            whenever(env.pc.save()).thenAnswer {
                saveDepth++
                Unit
            }
            whenever(env.pc.restore()).thenAnswer {
                saveDepth--
                Unit
            }
            whenever(env.pc.savePaint()).thenAnswer {
                savePaintDepth++
                Unit
            }
            whenever(env.pc.restorePaint()).thenAnswer {
                savePaintDepth--
                Unit
            }
            whenever(env.pc.drawRect(any(), any(), any(), any())).thenAnswer { inv ->
                val l = inv.getArgument<Float>(0)
                val t = inv.getArgument<Float>(1)
                val r = inv.getArgument<Float>(2)
                val b = inv.getArgument<Float>(3)
                recordedRects.add(currentTag to floatArrayOf(tx + l, ty + t, r - l, b - t))
                Unit
            }

            val parts = tc.spec.split("|")
            val maxDims = parts[0].split(",").map { it.toFloat() }
            val childDims = parts[1].split(",").map { it.toFloat() }
            val mods = parts[2].split(";").map { parseMod(it) { tag -> currentTag = tag } }
            val children =
                if (childDims[0] > 0f || childDims[1] > 0f) {
                    listOf(
                        buildBox(
                            2,
                            listOf(
                                WidthModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    childDims[0],
                                ),
                                HeightModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    childDims[1],
                                ),
                            ),
                        )
                    )
                } else {
                    emptyList()
                }
            val box = buildBox(1, mods, children)
            val mp = MeasurePass()
            box.measure(env.pc, 0f, maxDims[0], 0f, maxDims[1], mp)
            box.layout(env.rc, mp)
            box.componentModifiers.paint(env.pc)

            val ctx = "${tc.name} [${tc.spec}]"
            val expParts = tc.expected.split("|")
            val expOuter = expParts[0].split(",").map { it.toFloat() }
            assertWithMessage("$ctx outer.w").that(mp.get(box).w).isWithin(TOL).of(expOuter[0])
            assertWithMessage("$ctx outer.h").that(mp.get(box).h).isWithin(TOL).of(expOuter[1])

            val expRects =
                if (expParts[1].isEmpty()) {
                    emptyList()
                } else {
                    expParts[1].split(";").map { entry ->
                        val kv = entry.split(":")
                        kv[0].toInt() to kv[1].split(",").map { it.toFloat() }
                    }
                }
            assertWithMessage("$ctx drawRect count")
                .that(recordedRects.size)
                .isEqualTo(expRects.size)
            for (i in expRects.indices) {
                val (actualTag, actual) = recordedRects[i]
                val (expTag, exp) = expRects[i]
                assertWithMessage("$ctx rect#$i tag").that(actualTag).isEqualTo(expTag)
                assertWithMessage("$ctx rect#$i x").that(actual[0]).isWithin(TOL).of(exp[0])
                assertWithMessage("$ctx rect#$i y").that(actual[1]).isWithin(TOL).of(exp[1])
                assertWithMessage("$ctx rect#$i w").that(actual[2]).isWithin(TOL).of(exp[2])
                assertWithMessage("$ctx rect#$i h").that(actual[3]).isWithin(TOL).of(exp[3])
            }
            assertWithMessage("$ctx translate X balanced").that(tx).isWithin(TOL).of(0f)
            assertWithMessage("$ctx translate Y balanced").that(ty).isWithin(TOL).of(0f)
            assertWithMessage("$ctx save/restore balanced").that(saveDepth).isEqualTo(0)
            assertWithMessage("$ctx savePaint/restorePaint balanced")
                .that(savePaintDepth)
                .isEqualTo(0)
        }
    }

    @Test
    fun leanOracle_scrollOverflowAndContentDims_50Vectors() {
        val cases = section("SCROLL", 50)
        for (tc in cases) {
            val env = TestEnv()
            val parts = tc.spec.split("|")
            val maxDims = parts[1].split(",").map { it.toFloat() }
            val childDims = parts[2].split(",").map { it.toFloat() }
            val mods = parts[3].split(";").map { parseMod(it) }
            val child =
                buildBox(
                    2,
                    listOf(
                        WidthModifierOperation(DimensionModifierOperation.Type.EXACT, childDims[0]),
                        HeightModifierOperation(
                            DimensionModifierOperation.Type.EXACT,
                            childDims[1],
                        ),
                    ),
                )
            val box = buildBox(1, mods, listOf(child))
            val mp = MeasurePass()
            box.measure(env.pc, 0f, maxDims[0], 0f, maxDims[1], mp)
            box.layout(env.rc, mp)

            val exp = tc.expected.split(",").map { it.toFloat() }
            val ctx = "${tc.name} [${tc.spec}]"
            assertWithMessage("$ctx host.w").that(mp.get(box).w).isWithin(TOL).of(exp[0])
            assertWithMessage("$ctx host.h").that(mp.get(box).h).isWithin(TOL).of(exp[1])
            assertWithMessage("$ctx scrollMax").that(env.floats[201]!!).isWithin(TOL).of(exp[2])
            assertWithMessage("$ctx contentDim").that(env.floats[202]!!).isWithin(TOL).of(exp[3])
        }
    }

    @Test
    fun leanOracle_stateLayoutTransitions_100Vectors() {
        val cases = section("STATE_TRANSITION", 100)

        fun parseBoxH(s: String): Int =
            when (s) {
                "S" -> BoxLayout.START
                "C" -> BoxLayout.CENTER
                "E" -> BoxLayout.END
                else -> error("Unknown horizontal align: $s")
            }

        fun parseBoxV(s: String): Int =
            when (s) {
                "S" -> BoxLayout.TOP
                "C" -> BoxLayout.CENTER
                "E" -> BoxLayout.BOTTOM
                else -> error("Unknown vertical align: $s")
            }

        fun assertRect(ctx: String, label: String, comp: Component, exp: List<Float>) {
            assertWithMessage("$ctx $label.x").that(comp.x).isWithin(TOL).of(exp[0])
            assertWithMessage("$ctx $label.y").that(comp.y).isWithin(TOL).of(exp[1])
            assertWithMessage("$ctx $label.w").that(comp.width).isWithin(TOL).of(exp[2])
            assertWithMessage("$ctx $label.h").that(comp.height).isWithin(TOL).of(exp[3])
        }

        for (tc in cases) {
            val env = TestEnv()
            val stateVarId = env.rc.mRemoteComposeState.cacheInteger(0)
            val parts = tc.spec.split("|")
            val kind = parts[0]
            val dims = parts[1].split(",").map { it.toFloat() }
            val cw = dims[0]
            val ch = dims[1]
            val expRects = tc.expected.split(";").map { r -> r.split(",").map { it.toFloat() } }
            val ctx = "${tc.name} [${tc.spec}]"

            fun buildPane(
                paneId: Int,
                childId: Int,
                paneSpec: String,
                dur: Float,
            ): Pair<BoxLayout, BoxLayout> {
                val ps = paneSpec.split(",")
                val spec =
                    AnimationSpec(
                        100,
                        dur,
                        GeneralEasing.CUBIC_LINEAR,
                        dur,
                        GeneralEasing.CUBIC_LINEAR,
                        AnimationSpec.ANIMATION.FADE_IN,
                        AnimationSpec.ANIMATION.FADE_OUT,
                        0,
                        0,
                        AnimationSpec.SEQUENCE.CONCURRENT,
                        AnimationSpec.SEQUENCE.CONCURRENT,
                    )
                val child =
                    BoxLayout(null, childId, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
                child.mList.add(spec)
                child.mList.add(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, ps[2].toFloat())
                )
                child.mList.add(
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, ps[3].toFloat())
                )
                child.inflate()

                val pane =
                    BoxLayout(
                        null,
                        paneId,
                        -1,
                        0f,
                        0f,
                        0f,
                        0f,
                        parseBoxH(ps[0]),
                        parseBoxV(ps[1]),
                    )
                pane.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, cw))
                pane.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, ch))
                child.setParent(pane)
                pane.mList.add(child)
                pane.inflate()
                return pane to child
            }

            if (kind == "F") {
                val times = parts[4].split(",").map { it.toFloat() }
                val dur = times[0]
                val tSwitch = times[1].toLong()
                val tMid = times[2].toLong()
                val tDone = times[3].toLong()

                val (pane0, _) = buildPane(2, 10, parts[2], dur)
                val (pane1, box1) = buildPane(3, 11, parts[3], dur)
                val stateLayout = StateLayout(null, 1, -1, 0f, 0f, 0f, 0f, stateVarId)
                stateLayout.mList.add(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, cw)
                )
                stateLayout.mList.add(
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, ch)
                )
                pane0.setParent(stateLayout)
                pane1.setParent(stateLayout)
                stateLayout.mList.add(pane0)
                stateLayout.mList.add(pane1)
                stateLayout.inflate()

                val root = RootLayoutComponent(-1)
                root.setDocument(env.doc)
                stateLayout.setParent(root)
                root.mList.add(stateLayout)

                // Initial State 0 layout at t = 0
                env.rc.currentTime = 0L
                root.layout(env.rc)
                stateLayout.paint(env.pc)

                // First transition 0 -> 1 at tSwitch
                env.rc.currentTime = tSwitch
                env.rc.mRemoteComposeState.updateInteger(stateVarId, 1)
                stateLayout.paint(env.pc)
                root.layout(env.rc)
                assertRect(ctx, "start", box1, expRects[0])

                // Midpoint at tMid
                env.rc.currentTime = tMid
                root.animatingBounds(env.rc)
                assertRect(ctx, "mid", box1, expRects[1])

                // Unrelated mid-transition relayout at tMid must preserve in-flight progress
                stateLayout.invalidateMeasure()
                root.layout(env.rc)
                assertRect(ctx, "afterRelayout", box1, expRects[2])

                // Completion at tDone
                env.rc.currentTime = tDone
                root.animatingBounds(env.rc)
                stateLayout.paint(env.pc)
                assertRect(ctx, "done", box1, expRects[3])
            } else {
                val times = parts[5].split(",").map { it.toFloat() }
                val dur = times[0]
                val t1 = times[1].toLong()
                val tCut = times[2].toLong()
                val tMid2 = times[3].toLong()
                val tDone2 = times[4].toLong()

                val (pane0, _) = buildPane(2, 10, parts[2], dur)
                val (pane1, box1) = buildPane(3, 11, parts[3], dur)
                val (pane2, box2) = buildPane(4, 12, parts[4], dur)
                val stateLayout = StateLayout(null, 1, -1, 0f, 0f, 0f, 0f, stateVarId)
                stateLayout.mList.add(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, cw)
                )
                stateLayout.mList.add(
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, ch)
                )
                for (p in listOf(pane0, pane1, pane2)) {
                    p.setParent(stateLayout)
                    stateLayout.mList.add(p)
                }
                stateLayout.inflate()

                val root = RootLayoutComponent(-1)
                root.setDocument(env.doc)
                stateLayout.setParent(root)
                root.mList.add(stateLayout)

                // State 0 at t = 0
                env.rc.currentTime = 0L
                root.layout(env.rc)
                stateLayout.paint(env.pc)

                // Switch 0 -> 1 at t1
                env.rc.currentTime = t1
                env.rc.mRemoteComposeState.updateInteger(stateVarId, 1)
                stateLayout.paint(env.pc)
                root.layout(env.rc)

                // Advance mid-flight to tCut
                env.rc.currentTime = tCut
                root.animatingBounds(env.rc)
                assertRect(ctx, "beforeCut", box1, expRects[0])

                // Switch mid-flight 1 -> 2 at tCut: box2 must start at box1's live bounds
                env.rc.mRemoteComposeState.updateInteger(stateVarId, 2)
                stateLayout.paint(env.pc)
                root.layout(env.rc)
                assertRect(ctx, "atCut", box2, expRects[1])

                // Midpoint of 1 -> 2 at tMid2
                env.rc.currentTime = tMid2
                root.animatingBounds(env.rc)
                assertRect(ctx, "mid2", box2, expRects[2])

                // Completion at tDone2
                env.rc.currentTime = tDone2
                root.animatingBounds(env.rc)
                stateLayout.paint(env.pc)
                assertRect(ctx, "done2", box2, expRects[3])
            }
        }
    }

    @Test
    fun leanOracle_nestedCollapsibleAndMultiFrameRecovery_100Vectors() {
        val cases = section("NESTED_COLLAPSIBLE", 100)
        for (tc in cases) {
            val env = TestEnv()
            val parts = tc.spec.split("|")
            val ctx = "${tc.name} [${tc.spec}]"
            if (parts[0] == "NC") {
                val horiz = parts[1] == "H"
                val outerSp = parts[2].toFloat()
                val nestedParams = parts[3].split(",").map { it.toFloat() }
                val padSide = nestedParams[0]
                val innerSp = nestedParams[1]
                val limits = parts[4].split(",").map { it.toFloat() }
                val childSpecs = parts[5].split(";")
                val prioOrientation =
                    if (horiz) CollapsiblePriority.HORIZONTAL else CollapsiblePriority.VERTICAL

                var nestedContainer: LayoutManager? = null
                val innerBoxes = ArrayList<BoxLayout>()

                val outer: LayoutManager =
                    if (horiz) {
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
                            outerSp,
                        )
                    } else {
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
                            outerSp,
                        )
                    }

                for (cs in childSpecs) {
                    if (cs.startsWith("L:")) {
                        val f = cs.substringAfter("L:").split(",")
                        val id = f[0].toInt()
                        val w = f[1].toFloat()
                        val h = f[2].toFloat()
                        val pr = if (f[3] == "-") null else f[3].toFloat()
                        val mods = ArrayList<ModifierOperation>()
                        mods.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, w))
                        mods.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, h))
                        if (pr != null) {
                            mods.add(CollapsiblePriorityModifierOperation(prioOrientation, pr))
                        }
                        val leaf = buildBox(id, mods)
                        leaf.setParent(outer)
                        outer.mList.add(leaf)
                    } else {
                        val body = cs.substringAfter("N:")
                        val hdrAndIns = body.split("@")
                        val hdr = hdrAndIns[0].split(",")
                        val nid = hdr[0].toInt()
                        val pr = if (hdr[1] == "-") null else hdr[1].toFloat()
                        val nested: LayoutManager =
                            if (horiz) {
                                CollapsibleRowLayout(
                                    null,
                                    nid,
                                    -1,
                                    0f,
                                    0f,
                                    0f,
                                    0f,
                                    RowLayout.START,
                                    RowLayout.TOP,
                                    innerSp,
                                )
                            } else {
                                CollapsibleColumnLayout(
                                    null,
                                    nid,
                                    -1,
                                    0f,
                                    0f,
                                    0f,
                                    0f,
                                    ColumnLayout.START,
                                    ColumnLayout.TOP,
                                    innerSp,
                                )
                            }
                        if (padSide > 0f) {
                            nested.mList.add(
                                PaddingModifierOperation(padSide, padSide, padSide, padSide)
                            )
                        }
                        if (pr != null) {
                            nested.mList.add(
                                CollapsiblePriorityModifierOperation(prioOrientation, pr)
                            )
                        }
                        for (inSpec in hdrAndIns[1].split("/")) {
                            val inf = inSpec.split(",")
                            val iid = inf[0].toInt()
                            val iw = inf[1].toFloat()
                            val ih = inf[2].toFloat()
                            val ib =
                                buildBox(
                                    iid,
                                    listOf(
                                        WidthModifierOperation(
                                            DimensionModifierOperation.Type.EXACT,
                                            iw,
                                        ),
                                        HeightModifierOperation(
                                            DimensionModifierOperation.Type.EXACT,
                                            ih,
                                        ),
                                    ),
                                )
                            ib.setParent(nested)
                            nested.mList.add(ib)
                            innerBoxes.add(ib)
                        }
                        nested.inflate()
                        nested.setParent(outer)
                        outer.mList.add(nested)
                        nestedContainer = nested
                    }
                }
                outer.inflate()

                val expFrames = tc.expected.split(";")
                var clockMs = 0L
                for (fi in limits.indices) {
                    val lim = limits[fi]
                    val maxW = if (horiz) lim else 1000f
                    val maxH = if (horiz) 1000f else lim
                    env.rc.currentTime = clockMs
                    val mp = MeasurePass()
                    outer.measure(env.pc, 0f, maxW, 0f, maxH, mp)
                    outer.layout(env.rc, mp)

                    val ef = expFrames[fi].split(",")
                    val expUsed = ef[0].toFloat()
                    val expSelfHidden = ef[1] == "1"
                    val expNestedKept = ef[2] == "1"
                    val expKeptCount = ef[3].toInt()
                    val expKeptIds =
                        if (ef[4] == "-") emptyList() else ef.subList(4, ef.size).map { it.toInt() }

                    val selfM = mp.get(outer)
                    val actualUsed = if (horiz) selfM.w else selfM.h
                    assertWithMessage("$ctx frame#$fi selfHidden")
                        .that(selfM.isSelfHidden)
                        .isEqualTo(expSelfHidden)
                    assertWithMessage("$ctx frame#$fi outer.layoutVisibility gone")
                        .that(Component.Visibility.isGone(outer.mLayoutVisibility))
                        .isEqualTo(expSelfHidden)
                    // Settle any default exit/enter fade so Frame 3 recovers from full post-fade
                    // GONE.
                    clockMs += 500L
                    env.rc.currentTime = clockMs
                    outer.tickAnimationsCompositional(env.rc, false)
                    assertWithMessage("$ctx frame#$fi outer.isGone (post-fade)")
                        .that(outer.isGone)
                        .isEqualTo(expSelfHidden)
                    assertWithMessage("$ctx frame#$fi outer.scheduledVisibility never poisoned")
                        .that(outer.scheduledVisibility)
                        .isEqualTo(Component.Visibility.VISIBLE)
                    if (!expSelfHidden) {
                        assertWithMessage("$ctx frame#$fi usedMain")
                            .that(actualUsed)
                            .isWithin(TOL)
                            .of(expUsed)
                    }

                    val nc = nestedContainer!!
                    assertWithMessage("$ctx frame#$fi nested.scheduledVisibility never poisoned")
                        .that(nc.scheduledVisibility)
                        .isEqualTo(Component.Visibility.VISIBLE)
                    val nestedVis = !mp.get(nc).isGone && !selfM.isGone
                    assertWithMessage("$ctx frame#$fi nestedKept")
                        .that(nestedVis)
                        .isEqualTo(expNestedKept)
                    if (expNestedKept) {
                        val actualKeptIds =
                            innerBoxes.filter { !mp.get(it).isGone }.map { it.componentId }
                        assertWithMessage("$ctx frame#$fi keptInnerCount")
                            .that(actualKeptIds.size)
                            .isEqualTo(expKeptCount)
                        assertWithMessage("$ctx frame#$fi keptInnerIds")
                            .that(actualKeptIds)
                            .isEqualTo(expKeptIds)
                    }
                }
            } else {
                // FR: 4-frame StatefulFitBox shrink-to-zero recovery
                val frameBounds =
                    parts[1].split(";").map { f ->
                        val xy = f.split(",")
                        xy[0].toFloat() to xy[1].toFloat()
                    }
                val candSpecs = parts[2].split(";")
                val children = ArrayList<BoxLayout>(candSpecs.size)
                for (cs in candSpecs) {
                    val f = cs.split(",")
                    children.add(
                        buildBox(
                            f[0].toInt(),
                            listOf(
                                WidthModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    f[1].toFloat(),
                                ),
                                HeightModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    f[2].toFloat(),
                                ),
                            ),
                        )
                    )
                }
                val fitBox =
                    FitBoxLayout(null, 1, -1, 0f, 0f, 0f, 0f, FitBoxLayout.START, FitBoxLayout.TOP)
                for (c in children) {
                    c.setParent(fitBox)
                    fitBox.mList.add(c)
                }
                fitBox.inflate()

                val expFrames = tc.expected.split(";")
                var clockMs = 0L
                for (fi in frameBounds.indices) {
                    val (fw, fh) = frameBounds[fi]
                    env.rc.currentTime = clockMs
                    val mp = MeasurePass()
                    fitBox.measure(env.pc, 0f, fw, 0f, fh, mp)
                    fitBox.layout(env.rc, mp)

                    val ef = expFrames[fi].split(",")
                    val expSelId = if (ef[0] == "-") null else ef[0].toInt()
                    val expSelfHidden = ef[1] == "1"

                    val selfM = mp.get(fitBox)
                    assertWithMessage("$ctx frame#$fi selfHidden")
                        .that(selfM.isSelfHidden)
                        .isEqualTo(expSelfHidden)
                    assertWithMessage("$ctx frame#$fi fitBox.layoutVisibility gone")
                        .that(Component.Visibility.isGone(fitBox.mLayoutVisibility))
                        .isEqualTo(expSelfHidden)
                    clockMs += 500L
                    env.rc.currentTime = clockMs
                    fitBox.tickAnimationsCompositional(env.rc, false)
                    assertWithMessage("$ctx frame#$fi fitBox.isGone (post-fade)")
                        .that(fitBox.isGone)
                        .isEqualTo(expSelfHidden)
                    assertWithMessage("$ctx frame#$fi fitBox.scheduledVisibility never poisoned")
                        .that(fitBox.scheduledVisibility)
                        .isEqualTo(Component.Visibility.VISIBLE)
                    for (ch in children) {
                        val expectedVisible = !expSelfHidden && ch.componentId == expSelId
                        assertWithMessage("$ctx frame#$fi child#${ch.componentId} visible")
                            .that(!mp.get(ch).isGone)
                            .isEqualTo(expectedVisible)
                    }
                }
            }
        }
    }

    @Test
    fun leanOracle_multiFrameTreeAndAnimatedDecorators_100Vectors() {
        val cases = section("MULTI_FRAME_TREE", 100)

        fun linearSpec(dur: Float, visDur: Float): AnimationSpec =
            AnimationSpec(
                1,
                dur,
                GeneralEasing.CUBIC_LINEAR,
                visDur,
                GeneralEasing.CUBIC_LINEAR,
                AnimationSpec.ANIMATION.FADE_IN,
                AnimationSpec.ANIMATION.FADE_OUT,
                0,
                0,
                AnimationSpec.SEQUENCE.CONCURRENT,
                AnimationSpec.SEQUENCE.CONCURRENT,
            )

        fun assertRect(ctx: String, label: String, comp: Component, exp: List<Float>) {
            assertWithMessage("$ctx $label.x").that(comp.x).isWithin(TOL).of(exp[0])
            assertWithMessage("$ctx $label.y").that(comp.y).isWithin(TOL).of(exp[1])
            assertWithMessage("$ctx $label.w").that(comp.width).isWithin(TOL).of(exp[2])
            assertWithMessage("$ctx $label.h").that(comp.height).isWithin(TOL).of(exp[3])
        }

        for (tc in cases) {
            val env = TestEnv()
            val parts = tc.spec.split("|")
            val ctx = "${tc.name} [${tc.spec}]"
            if (parts[0] == "FS") {
                val widths = parts[1].split(",").map { it.toFloat() }
                val minWide = widths[0]
                val w0 = widths[1]
                val w1 = widths[2]
                val w2 = widths[3]
                val wideDims = parts[2].split(",").map { it.toFloat() }
                val hWide = wideDims[0]
                val cwWide = wideDims[1]
                val chWide = wideDims[2]
                val narrowDims = parts[3].split(",").map { it.toFloat() }
                val hNarrow = narrowDims[0]
                val cwNarrow = narrowDims[1]
                val chNarrow = narrowDims[2]
                val times = parts[4].split(",").map { it.toFloat() }
                val dur = times[0]
                val visDur = times[1]
                val t1 = times[2].toLong()
                val tMid = times[3].toLong()
                val tDone = times[4].toLong()
                val t2 = times[5].toLong()

                val paintedIds = ArrayList<Int>()
                fun paintTracker(id: Int): BackgroundModifierOperation =
                    object : BackgroundModifierOperation(0, 0, 0, 0, 0f, 0f, 0f, 1f, 0) {
                        override fun paint(context: PaintContext) {
                            paintedIds.add(id)
                            super.paint(context)
                        }
                    }

                val wideChild =
                    buildBox(
                        20,
                        listOf(
                            WidthModifierOperation(DimensionModifierOperation.Type.EXACT, cwWide),
                            HeightModifierOperation(DimensionModifierOperation.Type.EXACT, chWide),
                            paintTracker(20),
                        ),
                    )
                wideChild.setAnimationSpec(linearSpec(dur, visDur))

                val wide =
                    BoxLayout(null, 2, -1, 0f, 0f, 0f, 0f, BoxLayout.END, BoxLayout.CENTER).apply {
                        setAnimationSpec(linearSpec(dur, visDur))
                        mList.add(WidthInModifierOperation(minWide, -1f))
                        mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                        mList.add(
                            HeightModifierOperation(DimensionModifierOperation.Type.EXACT, hWide)
                        )
                        mList.add(paintTracker(2))
                        wideChild.setParent(this)
                        mList.add(wideChild)
                        inflate()
                    }

                val narrowChild =
                    buildBox(
                        30,
                        listOf(
                            WidthModifierOperation(DimensionModifierOperation.Type.EXACT, cwNarrow),
                            HeightModifierOperation(
                                DimensionModifierOperation.Type.EXACT,
                                chNarrow,
                            ),
                            paintTracker(30),
                        ),
                    )
                narrowChild.setAnimationSpec(linearSpec(dur, visDur))

                val narrow =
                    BoxLayout(null, 3, -1, 0f, 0f, 0f, 0f, BoxLayout.CENTER, BoxLayout.CENTER)
                        .apply {
                            setAnimationSpec(linearSpec(dur, visDur))
                            mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                            mList.add(
                                HeightModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    hNarrow,
                                )
                            )
                            mList.add(paintTracker(3))
                            narrowChild.setParent(this)
                            mList.add(narrowChild)
                            inflate()
                        }

                val fitBox =
                    FitBoxLayout(null, 1, -1, 0f, 0f, 0f, 0f, FitBoxLayout.START, FitBoxLayout.TOP)
                        .apply {
                            mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                            mList.add(paintTracker(1))
                            wide.setParent(this)
                            narrow.setParent(this)
                            mList.add(wide)
                            mList.add(narrow)
                            inflate()
                        }

                val root = RootLayoutComponent(-1)
                root.setDocument(env.doc)
                fitBox.setParent(root)
                root.mList.add(fitBox)

                fun collectPaintedIds(): List<Int> {
                    paintedIds.clear()
                    fitBox.paint(env.pc)
                    return paintedIds.toList()
                }

                val expParts = tc.expected.split(";")
                val expNarrow1 = expParts[0].split(",").map { it.toFloat() }
                val expWide1 = expParts[1].split(",").map { it.toFloat() }
                val expMidVis = expParts[2].split(",").map { it.toInt() }
                val expDoneVis = expParts[3].split(",").map { it.toInt() }
                val expAlphas = expParts[4].split(",").map { it.toFloat() }
                val expWide2Parts = expParts[5].split(",")
                val expWide2 = expWide2Parts.subList(0, 4).map { it.toFloat() }
                val expWide2Anim = expWide2Parts[4] == "1"

                // Frame 0 at w0: wide visible, narrow unmeasured (mFirstLayout == true)
                env.rc.mWidth = w0
                env.rc.mHeight = 300f
                env.rc.currentTime = 0L
                root.layout(env.rc)
                assertWithMessage("$ctx frame0 narrowChild untouched")
                    .that(narrowChild.mFirstLayout)
                    .isTrue()

                // Frame 1 at w1 (t1): swap wide -> narrow
                env.rc.mWidth = w1
                env.rc.currentTime = t1
                root.invalidateMeasure()
                root.layout(env.rc)

                assertRect(ctx, "frame1.narrowChild", narrowChild, expNarrow1)
                assertWithMessage("$ctx frame1 narrowChild no zero fly-out anim")
                    .that(narrowChild.mComponentAnimation)
                    .isNull()
                assertRect(ctx, "frame1.wideChild preserved", wideChild, expWide1)
                assertWithMessage("$ctx frame1 wideChild no collapse anim")
                    .that(wideChild.mComponentAnimation)
                    .isNull()

                // Mid-fade at tMid: both branches painted with exact Lean alphas
                env.rc.currentTime = tMid
                root.animatingBounds(env.rc)
                assertWithMessage("$ctx tMid painted IDs")
                    .that(collectPaintedIds())
                    .isEqualTo(expMidVis)
                assertWithMessage("$ctx tMid wide exit alpha")
                    .that(wide.mComponentAnimation!!.presentedAlpha)
                    .isWithin(TOL)
                    .of(expAlphas[0])
                assertWithMessage("$ctx tMid narrow enter alpha")
                    .that(narrow.mComponentAnimation!!.presentedAlpha)
                    .isWithin(TOL)
                    .of(expAlphas[1])

                // Fade complete at tDone: exiting wide subtree cleanly hidden
                env.rc.currentTime = tDone
                root.animatingBounds(env.rc)
                assertWithMessage("$ctx tDone painted IDs")
                    .that(collectPaintedIds())
                    .isEqualTo(expDoneVis)
                assertWithMessage("$ctx tDone wide isGone").that(wide.isGone).isTrue()

                // Frame 2 at w2 (t2): wide re-enters at different width -> wideChild snaps cleanly!
                env.rc.mWidth = w2
                env.rc.currentTime = t2
                root.invalidateMeasure()
                root.layout(env.rc)
                assertRect(ctx, "frame2.wideChild snapped", wideChild, expWide2)
                assertWithMessage("$ctx frame2 wideChild anim")
                    .that(wideChild.mComponentAnimation != null)
                    .isEqualTo(expWide2Anim)
            } else {
                // AD: live animated decorator bounds + mid-flight redundant relayout stability
                var tx = 0f
                var ty = 0f
                val recordedRects = ArrayList<FloatArray>()
                whenever(env.pc.translate(any(), any())).thenAnswer { inv ->
                    tx += inv.getArgument<Float>(0)
                    ty += inv.getArgument<Float>(1)
                    Unit
                }
                whenever(env.pc.drawRect(any(), any(), any(), any())).thenAnswer { inv ->
                    val l = inv.getArgument<Float>(0)
                    val t = inv.getArgument<Float>(1)
                    val r = inv.getArgument<Float>(2)
                    val b = inv.getArgument<Float>(3)
                    recordedRects.add(floatArrayOf(tx + l, ty + t, r - l, b - t))
                    Unit
                }

                val pads = parts[1].split(",").map { it.toFloat() }
                val s0 = parts[2].split(",").map { it.toFloat() }
                val s1 = parts[3].split(",").map { it.toFloat() }
                val times = parts[4].split(",").map { it.toFloat() }
                val dur = times[0]
                val t1 = times[1].toLong()
                val tMid = times[2].toLong()
                val tDone = times[3].toLong()

                val card =
                    buildBox(
                        1,
                        listOf(
                            WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                            HeightModifierOperation(DimensionModifierOperation.Type.FILL),
                            PaddingModifierOperation(pads[0], pads[1], pads[2], pads[3]),
                            BackgroundModifierOperation(0, 0, 0, 0, 0f, 0f, 0f, 1f, 0),
                        ),
                    )
                card.setAnimationSpec(linearSpec(dur, dur))

                val root = RootLayoutComponent(-1)
                root.setDocument(env.doc)
                card.setParent(root)
                root.mList.add(card)

                fun paintAndPopRect(): FloatArray {
                    tx = 0f
                    ty = 0f
                    recordedRects.clear()
                    card.componentModifiers.paint(env.pc)
                    assertWithMessage("$ctx single decorator drawRect")
                        .that(recordedRects.size)
                        .isEqualTo(1)
                    return recordedRects[0]
                }

                fun assertDecRect(label: String, actual: FloatArray, exp: List<Float>) {
                    assertWithMessage("$ctx $label.x").that(actual[0]).isWithin(TOL).of(exp[0])
                    assertWithMessage("$ctx $label.y").that(actual[1]).isWithin(TOL).of(exp[1])
                    assertWithMessage("$ctx $label.w").that(actual[2]).isWithin(TOL).of(exp[2])
                    assertWithMessage("$ctx $label.h").that(actual[3]).isWithin(TOL).of(exp[3])
                }

                val expRects = tc.expected.split(";").map { r -> r.split(",").map { it.toFloat() } }

                // Frame 0 at (w0, h0)
                env.rc.mWidth = s0[0]
                env.rc.mHeight = s0[1]
                env.rc.currentTime = 0L
                root.layout(env.rc)

                // Frame 1 at (w1, h1) starting at t1
                env.rc.mWidth = s1[0]
                env.rc.mHeight = s1[1]
                env.rc.currentTime = t1
                root.invalidateMeasure()
                root.layout(env.rc)

                // Sample live animated decorator at tMid
                env.rc.currentTime = tMid
                root.animatingBounds(env.rc)
                assertDecRect("tMid", paintAndPopRect(), expRects[0])

                // Redundant mid-flight relayout at tMid with same (w1, h1): must NOT restart!
                root.invalidateMeasure()
                root.layout(env.rc)
                root.animatingBounds(env.rc)
                assertDecRect("afterMidRelayout", paintAndPopRect(), expRects[1])

                // Settle at tDone
                env.rc.currentTime = tDone
                root.animatingBounds(env.rc)
                assertDecRect("tDone", paintAndPopRect(), expRects[2])
            }
        }
    }

    @Test
    fun leanOracle_customVisibilityPaintAndSequencing_100Vectors() {
        val cases = section("CUSTOM_VISIBILITY", 100)

        fun parseSeq(s: String): AnimationSpec.SEQUENCE =
            when (s) {
                "C" -> AnimationSpec.SEQUENCE.CONCURRENT
                "B" -> AnimationSpec.SEQUENCE.BEFORE
                "A" -> AnimationSpec.SEQUENCE.AFTER
                else -> error("Unknown VisSequence: $s")
            }

        for (tc in cases) {
            val env = TestEnv()
            var saveLayerCalls = 0
            var drawRectCalls = 0
            whenever(env.pc.saveLayer(any(), any(), any(), any())).thenAnswer {
                saveLayerCalls++
                Unit
            }
            whenever(env.pc.drawRect(any(), any(), any(), any())).thenAnswer {
                drawRectCalls++
                Unit
            }

            val enterFn =
                FloatFunctionDefine(501, intArrayOf(900, 901, 902, 903, 904)).apply {
                    list.add(DrawContent())
                }
            val exitFn =
                FloatFunctionDefine(502, intArrayOf(910, 911, 912, 913, 914)).apply {
                    list.add(DrawContent())
                }
            env.objects[501] = enterFn
            env.objects[502] = exitFn

            val parts = tc.spec.split("|")
            val ctx = "${tc.name} [${tc.spec}]"
            val kind = parts[0]

            val exitSeq: AnimationSpec.SEQUENCE
            val enterSeq: AnimationSpec.SEQUENCE
            if (kind == "CE") {
                val seqs = parts[1].split(",")
                exitSeq = parseSeq(seqs[0])
                enterSeq = parseSeq(seqs[1])
            } else {
                exitSeq = AnimationSpec.SEQUENCE.CONCURRENT
                enterSeq = parseSeq(parts[1])
            }
            val dims = parts[2].split(",").map { it.toFloat() }
            val cardW = dims[0]
            val cardH = dims[1]
            val durs = parts[3].split(",").map { it.toFloat() }
            val motDur = durs[0]
            val visDur = durs[1]
            val times = parts[4].split(",").map { it.toFloat().toLong() }

            val spec =
                AnimationSpec(
                    1,
                    motDur,
                    GeneralEasing.CUBIC_LINEAR,
                    visDur,
                    GeneralEasing.CUBIC_LINEAR,
                    AnimationSpec.ANIMATION.CUSTOM,
                    AnimationSpec.ANIMATION.CUSTOM,
                    501,
                    502,
                    enterSeq,
                    exitSeq,
                )
            val card =
                buildBox(
                    10,
                    listOf(
                        WidthModifierOperation(DimensionModifierOperation.Type.EXACT, cardW),
                        HeightModifierOperation(DimensionModifierOperation.Type.EXACT, cardH),
                        BackgroundModifierOperation(0, 0, 0, 0, 1f, 0.3f, 0.1f, 1f, 0),
                    ),
                )
            card.setAnimationSpec(spec)

            val sibling =
                buildBox(
                    11,
                    listOf(
                        WidthModifierOperation(DimensionModifierOperation.Type.EXACT, cardW),
                        HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                    ),
                )
            sibling.setAnimationSpec(AnimationSpec.DISABLED)

            val col =
                ColumnLayout(null, 1, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 0f)
            col.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, cardW))
            col.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 400f))
            card.setParent(col)
            sibling.setParent(col)
            col.mList.add(card)
            col.mList.add(sibling)
            col.inflate()

            val root = RootLayoutComponent(-1)
            root.setDocument(env.doc)
            col.setParent(root)
            root.mList.add(col)

            fun assertPaintAction(label: String, expTok: String, isEnter: Boolean) {
                saveLayerCalls = 0
                drawRectCalls = 0
                env.floats.remove(900)
                env.floats.remove(910)
                card.paint(env.pc)
                when {
                    expTok == "N" -> {
                        assertWithMessage("$ctx $label none saveLayer")
                            .that(saveLayerCalls)
                            .isEqualTo(0)
                        assertWithMessage("$ctx $label none drawRect")
                            .that(drawRectCalls)
                            .isEqualTo(0)
                    }
                    expTok == "D" -> {
                        assertWithMessage("$ctx $label direct saveLayer")
                            .that(saveLayerCalls)
                            .isEqualTo(0)
                        assertWithMessage("$ctx $label direct drawRect")
                            .that(drawRectCalls)
                            .isEqualTo(1)
                    }
                    expTok.startsWith("C:") -> {
                        val cf = expTok.split(":")
                        val expProg = cf[1].toFloat()
                        val expPainted = cf[2] == "1"
                        val progVar = if (isEnter) 900 else 910
                        assertWithMessage("$ctx $label custom progress")
                            .that(env.floats[progVar]!!)
                            .isWithin(TOL)
                            .of(expProg)
                        assertWithMessage("$ctx $label DrawContent saveLayer")
                            .that(saveLayerCalls)
                            .isEqualTo(if (expPainted) 1 else 0)
                        assertWithMessage("$ctx $label DrawContent drawRect")
                            .that(drawRectCalls)
                            .isEqualTo(if (expPainted) 1 else 0)
                    }
                    else -> error("Unknown paint action token: $expTok")
                }
            }

            // Initial layout at t = 0
            env.rc.currentTime = 0L
            root.layout(env.rc)

            val expParts = tc.expected.split(";")
            if (kind == "CE") {
                val tExit0 = times[0]
                val tExitMid = times[1]
                val tExitDone = times[2]
                val tEnter0 = times[3]
                val tEnterEarly = times[4]
                val tEnterMid = times[5]
                val tEnterDone = times[6]

                // Trigger VISIBLE -> GONE at tExit0
                card.setVisibility(Component.Visibility.GONE)
                env.rc.currentTime = tExit0
                root.layout(env.rc)

                // Mid-exit at tExitMid
                env.rc.currentTime = tExitMid
                root.animatingBounds(env.rc)
                val e0 = expParts[0].split(",")
                assertWithMessage("$ctx exitMid sibling.layoutY")
                    .that(sibling.layoutY)
                    .isWithin(TOL)
                    .of(e0[0].toFloat())
                assertPaintAction("exitMid", e0[1], isEnter = false)

                // Exit completion at tExitDone (+ Phase-2 layout if BEFORE triggered it)
                env.rc.currentTime = tExitDone
                root.animatingBounds(env.rc)
                if (root.needsMeasure()) {
                    root.layout(env.rc)
                }
                val e1 = expParts[1].split(",")
                assertWithMessage("$ctx exitDone sibling.layoutY")
                    .that(sibling.layoutY)
                    .isWithin(TOL)
                    .of(e1[0].toFloat())
                assertPaintAction("exitDone", e1[1], isEnter = false)

                // Trigger GONE -> VISIBLE at tEnter0
                card.setVisibility(Component.Visibility.VISIBLE)
                env.rc.currentTime = tEnter0
                root.layout(env.rc)

                // Early enter (AFTER delay or early concurrent)
                env.rc.currentTime = tEnterEarly
                root.animatingBounds(env.rc)
                assertPaintAction("enterEarly", expParts[2], isEnter = true)

                // Active mid-enter
                env.rc.currentTime = tEnterMid
                root.animatingBounds(env.rc)
                assertPaintAction("enterMid", expParts[3], isEnter = true)

                // Enter completion
                env.rc.currentTime = tEnterDone
                root.animatingBounds(env.rc)
                assertPaintAction("enterDone", expParts[4], isEnter = true)
            } else {
                val tExit0 = times[0]
                val tRev = times[1]
                val tRevMid = times[2]
                val tRevDone = times[3]

                // Start CONCURRENT exit at tExit0
                card.setVisibility(Component.Visibility.GONE)
                env.rc.currentTime = tExit0
                root.layout(env.rc)

                // Sample exiting right before reversal at tRev
                env.rc.currentTime = tRev
                root.animatingBounds(env.rc)
                assertPaintAction("beforeRev", expParts[0], isEnter = false)

                // Reverse mid-flight back to VISIBLE at tRev
                card.setVisibility(Component.Visibility.VISIBLE)
                root.layout(env.rc)

                // Active mid reversed-enter at tRevMid
                env.rc.currentTime = tRevMid
                root.animatingBounds(env.rc)
                assertPaintAction("revMid", expParts[1], isEnter = true)

                // Completion at tRevDone
                env.rc.currentTime = tRevDone
                root.animatingBounds(env.rc)
                assertPaintAction("revDone", expParts[2], isEnter = true)
            }
        }
    }

    @Test
    fun leanOracle_visibilityEdgeCasesAndDeepHierarchy_100Vectors() {
        val cases = section("VISIBILITY_AND_HIERARCHY", 100)

        fun parseSeq(s: String): AnimationSpec.SEQUENCE =
            when (s) {
                "C" -> AnimationSpec.SEQUENCE.CONCURRENT
                "B" -> AnimationSpec.SEQUENCE.BEFORE
                "A" -> AnimationSpec.SEQUENCE.AFTER
                else -> error("Unknown VisSequence: $s")
            }

        fun assertEffectiveVis(ctx: String, label: String, comp: Component, expVis: Int) {
            when (expVis) {
                Component.Visibility.VISIBLE -> {
                    assertWithMessage("$ctx $label isVisible").that(comp.isVisible).isTrue()
                    assertWithMessage("$ctx $label !isInvisible").that(comp.isInvisible).isFalse()
                    assertWithMessage("$ctx $label !isGone").that(comp.isGone).isFalse()
                }
                Component.Visibility.INVISIBLE -> {
                    assertWithMessage("$ctx $label !isVisible").that(comp.isVisible).isFalse()
                    assertWithMessage("$ctx $label isInvisible").that(comp.isInvisible).isTrue()
                    assertWithMessage("$ctx $label !isGone").that(comp.isGone).isFalse()
                }
                Component.Visibility.GONE -> {
                    assertWithMessage("$ctx $label !isVisible").that(comp.isVisible).isFalse()
                    assertWithMessage("$ctx $label !isInvisible").that(comp.isInvisible).isFalse()
                    assertWithMessage("$ctx $label isGone").that(comp.isGone).isTrue()
                }
                else -> error("Unknown visibility: $expVis")
            }
        }

        for (tc in cases) {
            val env = TestEnv()
            val parts = tc.spec.split("|")
            val ctx = "${tc.name} [${tc.spec}]"
            when (parts[0]) {
                "HG" -> {
                    // GONE <-> INVISIBLE hidden-to-hidden silence across FADE & CUSTOM presets
                    var saveLayerCalls = 0
                    var drawRectCalls = 0
                    whenever(env.pc.saveLayer(any(), any(), any(), any())).thenAnswer {
                        saveLayerCalls++
                        Unit
                    }
                    whenever(env.pc.drawRect(any(), any(), any(), any())).thenAnswer {
                        drawRectCalls++
                        Unit
                    }

                    val enterFn =
                        FloatFunctionDefine(501, intArrayOf(900, 901, 902, 903, 904)).apply {
                            list.add(DrawContent())
                        }
                    val exitFn =
                        FloatFunctionDefine(502, intArrayOf(910, 911, 912, 913, 914)).apply {
                            list.add(DrawContent())
                        }
                    env.objects[501] = enterFn
                    env.objects[502] = exitFn

                    val visPair = parts[1].split(",").map { parseVis(it) }
                    val initVis = visPair[0]
                    val midVis = visPair[1]
                    val isCustom = parts[2] == "C"
                    val seqs = parts[3].split(",")
                    val exitSeq = parseSeq(seqs[0])
                    val enterSeq = parseSeq(seqs[1])
                    val dims = parts[4].split(",").map { it.toFloat() }
                    val cardW = dims[0]
                    val cardH = dims[1]
                    val durs = parts[5].split(",").map { it.toFloat() }
                    val motDur = durs[0]
                    val visDur = durs[1]
                    val times = parts[6].split(",").map { it.toFloat().toLong() }
                    val t1 = times[0]
                    val tMid1 = times[1]
                    val t2 = times[2]
                    val tMid2 = times[3]

                    val spec =
                        AnimationSpec(
                            1,
                            motDur,
                            GeneralEasing.CUBIC_LINEAR,
                            visDur,
                            GeneralEasing.CUBIC_LINEAR,
                            if (isCustom) AnimationSpec.ANIMATION.CUSTOM
                            else AnimationSpec.ANIMATION.FADE_IN,
                            if (isCustom) AnimationSpec.ANIMATION.CUSTOM
                            else AnimationSpec.ANIMATION.FADE_OUT,
                            if (isCustom) 501 else 0,
                            if (isCustom) 502 else 0,
                            enterSeq,
                            exitSeq,
                        )
                    val inner =
                        buildBox(
                            12,
                            listOf(
                                WidthModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    cardW / 2f,
                                ),
                                HeightModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    cardH / 2f,
                                ),
                                BackgroundModifierOperation(0, 0, 0, 0, 0.2f, 0.4f, 0.8f, 1f, 0),
                            ),
                        )
                    val card =
                        buildBox(
                            10,
                            listOf(
                                WidthModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    cardW,
                                ),
                                HeightModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    cardH,
                                ),
                                BackgroundModifierOperation(0, 0, 0, 0, 1f, 0.3f, 0.1f, 1f, 0),
                            ),
                            children = listOf(inner),
                            vis = initVis,
                        )
                    card.setAnimationSpec(spec)

                    val sibling =
                        buildBox(
                            11,
                            listOf(
                                WidthModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    cardW,
                                ),
                                HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                            ),
                        )
                    sibling.setAnimationSpec(AnimationSpec.DISABLED)

                    val col =
                        ColumnLayout(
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
                    col.mList.add(
                        WidthModifierOperation(DimensionModifierOperation.Type.EXACT, cardW)
                    )
                    col.mList.add(
                        HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 400f)
                    )
                    card.setParent(col)
                    sibling.setParent(col)
                    col.mList.add(card)
                    col.mList.add(sibling)
                    col.inflate()

                    val root = RootLayoutComponent(-1)
                    root.setDocument(env.doc)
                    col.setParent(root)
                    root.mList.add(col)

                    // Initial layout at t = 0
                    env.rc.currentTime = 0L
                    root.layout(env.rc)

                    val expSteps = tc.expected.split(";").map { it.split(",") }

                    // Step 1: initVis -> midVis (hidden <-> hidden must be completely silent!)
                    card.setVisibility(midVis)
                    env.rc.currentTime = t1
                    root.layout(env.rc)
                    env.rc.currentTime = tMid1
                    root.animatingBounds(env.rc)
                    saveLayerCalls = 0
                    drawRectCalls = 0
                    card.paint(env.pc)

                    assertWithMessage("$ctx step1 silent (no ComponentAnimation)")
                        .that(card.mComponentAnimation == null)
                        .isEqualTo(expSteps[0][0] == "1")
                    val alpha1 = card.mComponentAnimation?.presentedAlpha ?: 0f
                    assertWithMessage("$ctx step1 alpha")
                        .that(alpha1)
                        .isWithin(TOL)
                        .of(expSteps[0][1].toFloat())
                    assertWithMessage("$ctx step1 saveLayer == 0").that(saveLayerCalls).isEqualTo(0)
                    assertWithMessage("$ctx step1 drawRect == 0").that(drawRectCalls).isEqualTo(0)
                    assertWithMessage("$ctx step1 sibling.layoutY")
                        .that(sibling.layoutY)
                        .isWithin(TOL)
                        .of(expSteps[0][2].toFloat())
                    assertEffectiveVis(ctx, "step1.card", card, midVis)
                    assertEffectiveVis(ctx, "step1.inner", inner, midVis)

                    // Step 2: midVis -> initVis (also completely silent!)
                    card.setVisibility(initVis)
                    env.rc.currentTime = t2
                    root.layout(env.rc)
                    env.rc.currentTime = tMid2
                    root.animatingBounds(env.rc)
                    saveLayerCalls = 0
                    drawRectCalls = 0
                    card.paint(env.pc)

                    assertWithMessage("$ctx step2 silent (no ComponentAnimation)")
                        .that(card.mComponentAnimation == null)
                        .isEqualTo(expSteps[1][0] == "1")
                    val alpha2 = card.mComponentAnimation?.presentedAlpha ?: 0f
                    assertWithMessage("$ctx step2 alpha")
                        .that(alpha2)
                        .isWithin(TOL)
                        .of(expSteps[1][1].toFloat())
                    assertWithMessage("$ctx step2 saveLayer == 0").that(saveLayerCalls).isEqualTo(0)
                    assertWithMessage("$ctx step2 drawRect == 0").that(drawRectCalls).isEqualTo(0)
                    assertWithMessage("$ctx step2 sibling.layoutY")
                        .that(sibling.layoutY)
                        .isWithin(TOL)
                        .of(expSteps[1][2].toFloat())
                    assertEffectiveVis(ctx, "step2.card", card, initVis)
                    assertEffectiveVis(ctx, "step2.inner", inner, initVis)
                }
                "VI" -> {
                    // VISIBLE <-> INVISIBLE round-trip (FADE & CUSTOM, CONCURRENT & BEFORE enter)
                    var saveLayerCalls = 0
                    var drawRectCalls = 0
                    whenever(env.pc.saveLayer(any(), any(), any(), any())).thenAnswer {
                        saveLayerCalls++
                        Unit
                    }
                    whenever(env.pc.drawRect(any(), any(), any(), any())).thenAnswer {
                        drawRectCalls++
                        Unit
                    }

                    val enterFn =
                        FloatFunctionDefine(501, intArrayOf(900, 901, 902, 903, 904)).apply {
                            list.add(DrawContent())
                        }
                    val exitFn =
                        FloatFunctionDefine(502, intArrayOf(910, 911, 912, 913, 914)).apply {
                            list.add(DrawContent())
                        }
                    env.objects[501] = enterFn
                    env.objects[502] = exitFn

                    val isCustom = parts[1] == "C"
                    val seqs = parts[2].split(",")
                    val exitSeq = parseSeq(seqs[0])
                    val enterSeq = parseSeq(seqs[1])
                    val dims = parts[3].split(",").map { it.toFloat() }
                    val cardW = dims[0]
                    val cardH = dims[1]
                    val visDur = parts[4].toFloat()
                    val times = parts[5].split(",").map { it.toFloat().toLong() }
                    val tExit0 = times[0]
                    val tExitMid = times[1]
                    val tExitDone = times[2]
                    val tEnter0 = times[3]
                    val tEnterMid = times[4]
                    val tEnterDone = times[5]

                    val spec =
                        AnimationSpec(
                            1,
                            200f,
                            GeneralEasing.CUBIC_LINEAR,
                            visDur,
                            GeneralEasing.CUBIC_LINEAR,
                            if (isCustom) AnimationSpec.ANIMATION.CUSTOM
                            else AnimationSpec.ANIMATION.FADE_IN,
                            if (isCustom) AnimationSpec.ANIMATION.CUSTOM
                            else AnimationSpec.ANIMATION.FADE_OUT,
                            if (isCustom) 501 else 0,
                            if (isCustom) 502 else 0,
                            enterSeq,
                            exitSeq,
                        )
                    val inner =
                        buildBox(
                            12,
                            listOf(
                                WidthModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    cardW / 2f,
                                ),
                                HeightModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    cardH / 2f,
                                ),
                                BackgroundModifierOperation(0, 0, 0, 0, 0.2f, 0.4f, 0.8f, 1f, 0),
                            ),
                        )
                    val card =
                        buildBox(
                            10,
                            listOf(
                                WidthModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    cardW,
                                ),
                                HeightModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    cardH,
                                ),
                                BackgroundModifierOperation(0, 0, 0, 0, 1f, 0.3f, 0.1f, 1f, 0),
                            ),
                            children = listOf(inner),
                        )
                    card.setAnimationSpec(spec)

                    val sibling =
                        buildBox(
                            11,
                            listOf(
                                WidthModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    cardW,
                                ),
                                HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                            ),
                        )
                    sibling.setAnimationSpec(AnimationSpec.DISABLED)

                    val col =
                        ColumnLayout(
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
                    col.mList.add(
                        WidthModifierOperation(DimensionModifierOperation.Type.EXACT, cardW)
                    )
                    col.mList.add(
                        HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 400f)
                    )
                    card.setParent(col)
                    sibling.setParent(col)
                    col.mList.add(card)
                    col.mList.add(sibling)
                    col.inflate()

                    val root = RootLayoutComponent(-1)
                    root.setDocument(env.doc)
                    col.setParent(root)
                    root.mList.add(col)

                    env.rc.currentTime = 0L
                    root.layout(env.rc)

                    val expParts = tc.expected.split(";").map { it.split(",") }

                    // 1. VISIBLE -> INVISIBLE at tExit0
                    card.setVisibility(Component.Visibility.INVISIBLE)
                    env.rc.currentTime = tExit0
                    root.layout(env.rc)

                    // Mid-exit: sibling preserves cardH, BOTH card AND inner child paint!
                    env.rc.currentTime = tExitMid
                    root.animatingBounds(env.rc)
                    saveLayerCalls = 0
                    drawRectCalls = 0
                    env.floats.remove(910)
                    card.paint(env.pc)
                    assertWithMessage("$ctx exitMid sibling.layoutY")
                        .that(sibling.layoutY)
                        .isWithin(TOL)
                        .of(expParts[0][0].toFloat())
                    if (isCustom) {
                        assertWithMessage("$ctx exitMid custom progress")
                            .that(env.floats[910]!!)
                            .isWithin(TOL)
                            .of(expParts[0][1].toFloat())
                    } else {
                        assertWithMessage("$ctx exitMid fade alpha")
                            .that(card.mComponentAnimation!!.presentedAlpha)
                            .isWithin(TOL)
                            .of(expParts[0][1].toFloat())
                    }
                    assertWithMessage("$ctx exitMid saveLayer").that(saveLayerCalls).isEqualTo(1)
                    assertWithMessage("$ctx exitMid card+inner drawRect")
                        .that(drawRectCalls)
                        .isEqualTo(2)

                    // Exit done: sibling STILL preserves cardH, both card and inner are INVISIBLE
                    env.rc.currentTime = tExitDone
                    root.animatingBounds(env.rc)
                    if (root.needsMeasure()) {
                        root.layout(env.rc)
                    }
                    saveLayerCalls = 0
                    drawRectCalls = 0
                    card.paint(env.pc)
                    assertWithMessage("$ctx exitDone sibling.layoutY")
                        .that(sibling.layoutY)
                        .isWithin(TOL)
                        .of(expParts[1][0].toFloat())
                    assertEffectiveVis(ctx, "exitDone.inner", inner, parseVis(expParts[1][1]))
                    assertWithMessage("$ctx exitDone saveLayer").that(saveLayerCalls).isEqualTo(0)
                    assertWithMessage("$ctx exitDone drawRect").that(drawRectCalls).isEqualTo(0)

                    // 2. INVISIBLE -> VISIBLE at tEnter0
                    card.setVisibility(Component.Visibility.VISIBLE)
                    env.rc.currentTime = tEnter0
                    root.layout(env.rc)

                    // Mid-enter: sibling STILL preserves cardH, BOTH card AND inner child paint!
                    env.rc.currentTime = tEnterMid
                    root.animatingBounds(env.rc)
                    saveLayerCalls = 0
                    drawRectCalls = 0
                    env.floats.remove(900)
                    card.paint(env.pc)
                    assertWithMessage("$ctx enterMid sibling.layoutY")
                        .that(sibling.layoutY)
                        .isWithin(TOL)
                        .of(expParts[2][0].toFloat())
                    if (isCustom) {
                        assertWithMessage("$ctx enterMid custom progress")
                            .that(env.floats[900]!!)
                            .isWithin(TOL)
                            .of(expParts[2][1].toFloat())
                    } else {
                        assertWithMessage("$ctx enterMid fade alpha")
                            .that(card.mComponentAnimation!!.presentedAlpha)
                            .isWithin(TOL)
                            .of(expParts[2][1].toFloat())
                    }
                    assertWithMessage("$ctx enterMid saveLayer").that(saveLayerCalls).isEqualTo(1)
                    assertWithMessage("$ctx enterMid card+inner drawRect")
                        .that(drawRectCalls)
                        .isEqualTo(2)

                    // Enter done: direct paint of both card + inner, visible restored
                    env.rc.currentTime = tEnterDone
                    root.animatingBounds(env.rc)
                    if (root.needsMeasure()) {
                        root.layout(env.rc)
                    }
                    saveLayerCalls = 0
                    drawRectCalls = 0
                    card.paint(env.pc)
                    assertWithMessage("$ctx enterDone sibling.layoutY")
                        .that(sibling.layoutY)
                        .isWithin(TOL)
                        .of(expParts[3][0].toFloat())
                    assertEffectiveVis(ctx, "enterDone.inner", inner, parseVis(expParts[3][1]))
                    assertWithMessage("$ctx enterDone direct saveLayer")
                        .that(saveLayerCalls)
                        .isEqualTo(0)
                    assertWithMessage("$ctx enterDone direct drawRect")
                        .that(drawRectCalls)
                        .isEqualTo(2)
                }
                "CV" -> {
                    // 3-level parent-child visibility composition + hit-testing + recovery
                    val visTriple = parts[1].split(",").map { parseVis(it) }
                    val vGp = visTriple[0]
                    val vP = visTriple[1]
                    val vCh = visTriple[2]
                    val hasBg = parts[2] == "1"

                    var hitId: Int?
                    fun trackingClick(): ClickModifierOperation =
                        object : ClickModifierOperation() {
                            override fun onClick(
                                context: RemoteContext,
                                document: CoreDocument,
                                component: Component,
                                x: Float,
                                y: Float,
                            ): Boolean {
                                val handled = super.onClick(context, document, component, x, y)
                                if (handled) {
                                    hitId = component.componentId
                                }
                                return handled
                            }
                        }

                    val child =
                        buildBox(
                            30,
                            listOf(
                                WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f),
                                HeightModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    200f,
                                ),
                                trackingClick(),
                            ),
                        )
                    child.setAnimationSpec(AnimationSpec.DISABLED)

                    val p =
                        buildBox(
                            20,
                            listOf(
                                WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f),
                                HeightModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    200f,
                                ),
                            ),
                            children = listOf(child),
                        )
                    p.setAnimationSpec(AnimationSpec.DISABLED)

                    val gp =
                        buildBox(
                            10,
                            listOf(
                                WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f),
                                HeightModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    200f,
                                ),
                            ),
                            children = listOf(p),
                        )
                    gp.setAnimationSpec(AnimationSpec.DISABLED)

                    val rootChildren = ArrayList<Component>()
                    if (hasBg) {
                        val bg =
                            buildBox(
                                99,
                                listOf(
                                    WidthModifierOperation(
                                        DimensionModifierOperation.Type.EXACT,
                                        200f,
                                    ),
                                    HeightModifierOperation(
                                        DimensionModifierOperation.Type.EXACT,
                                        200f,
                                    ),
                                    trackingClick(),
                                ),
                            )
                        bg.setAnimationSpec(AnimationSpec.DISABLED)
                        rootChildren.add(bg)
                    }
                    rootChildren.add(gp)

                    val rootBox =
                        buildBox(
                            1,
                            listOf(
                                WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f),
                                HeightModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    200f,
                                ),
                            ),
                            children = rootChildren,
                        )
                    val root = RootLayoutComponent(-1)
                    root.setDocument(env.doc)
                    rootBox.setParent(root)
                    root.mList.add(rootBox)

                    // Frame 0: all visible baseline
                    env.rc.mWidth = 200f
                    env.rc.mHeight = 200f
                    env.rc.currentTime = 0L
                    root.layout(env.rc)

                    // Frame 1: apply (vGp, vP, vCh)
                    gp.setVisibility(vGp)
                    p.setVisibility(vP)
                    child.setVisibility(vCh)
                    env.rc.currentTime = 100L
                    root.layout(env.rc)

                    val expStates = tc.expected.split("|").map { it.split(",") }
                    val expEff = parseVis(expStates[0][0])
                    val expIsVis = expStates[0][1] == "1"
                    val expHit = if (expStates[0][2] == "-") null else expStates[0][2].toInt()

                    assertEffectiveVis(ctx, "frame1.child", child, expEff)
                    assertWithMessage("$ctx frame1.child.isVisible")
                        .that(child.isVisible)
                        .isEqualTo(expIsVis)
                    hitId = null
                    val handled1 = rootBox.onClick(env.rc, env.doc, 100f, 100f)
                    assertWithMessage("$ctx frame1 click handled")
                        .that(handled1)
                        .isEqualTo(expHit != null)
                    assertWithMessage("$ctx frame1 click target").that(hitId).isEqualTo(expHit)

                    // Frame 2: dynamic recovery to [V, V, V]
                    gp.setVisibility(Component.Visibility.VISIBLE)
                    p.setVisibility(Component.Visibility.VISIBLE)
                    child.setVisibility(Component.Visibility.VISIBLE)
                    env.rc.currentTime = 200L
                    root.layout(env.rc)

                    val recEff = parseVis(expStates[1][0])
                    val recHit = if (expStates[1][2] == "-") null else expStates[1][2].toInt()
                    assertEffectiveVis(ctx, "recovery.child", child, recEff)
                    hitId = null
                    val handled2 = rootBox.onClick(env.rc, env.doc, 100f, 100f)
                    assertWithMessage("$ctx recovery click handled")
                        .that(handled2)
                        .isEqualTo(recHit != null)
                    assertWithMessage("$ctx recovery click target").that(hitId).isEqualTo(recHit)
                }
                "DT" -> {
                    // Depth-3 applyLayoutTree + 2D multi-ancestor tickTree + ancestor re-entry snap
                    fun parseRect(s: String): FloatArray =
                        s.split(",").map { it.toFloat() }.toFloatArray()
                    val gp0 = parseRect(parts[1])
                    val p0 = parseRect(parts[2])
                    val c0 = parseRect(parts[3])
                    val gp1 = parseRect(parts[4])
                    val p1 = parseRect(parts[5])
                    val c1 = parseRect(parts[6])
                    val gp3 = parseRect(parts[7])
                    val p3 = parseRect(parts[8])
                    val c3 = parseRect(parts[9])
                    val times = parts[10].split(",").map { it.toFloat() }
                    val dur = times[0]
                    val visDur = times[1]
                    val t1 = times[2].toLong()
                    val tMid = times[3].toLong()
                    val tDone = times[4].toLong()
                    val t2 = times[5].toLong()
                    val t2Done = times[6].toLong()
                    val t3 = times[7].toLong()

                    val animSpec =
                        AnimationSpec(
                            1,
                            dur,
                            GeneralEasing.CUBIC_LINEAR,
                            visDur,
                            GeneralEasing.CUBIC_LINEAR,
                            AnimationSpec.ANIMATION.FADE_IN,
                            AnimationSpec.ANIMATION.FADE_OUT,
                            0,
                            0,
                            AnimationSpec.SEQUENCE.CONCURRENT,
                            AnimationSpec.SEQUENCE.CONCURRENT,
                        )
                    val child =
                        BoxLayout(null, 3, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
                            .apply {
                                setAnimationSpec(animSpec)
                                addComponentValue(ComponentValue(ComponentValue.POS_X, 3, 201))
                                addComponentValue(ComponentValue(ComponentValue.POS_Y, 3, 202))
                                addComponentValue(ComponentValue(ComponentValue.POS_ROOT_X, 3, 203))
                                addComponentValue(ComponentValue(ComponentValue.POS_ROOT_Y, 3, 204))
                                addComponentValue(ComponentValue(ComponentValue.WIDTH, 3, 205))
                                addComponentValue(ComponentValue(ComponentValue.HEIGHT, 3, 206))
                            }
                    val parent =
                        BoxLayout(null, 2, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
                            .apply {
                                setAnimationSpec(animSpec)
                                addComponentValue(ComponentValue(ComponentValue.POS_ROOT_X, 2, 103))
                                addComponentValue(ComponentValue(ComponentValue.POS_ROOT_Y, 2, 104))
                                child.setParent(this)
                                mList.add(child)
                                inflate()
                            }
                    val gp =
                        BoxLayout(null, 1, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
                            .apply {
                                setAnimationSpec(animSpec)
                                parent.setParent(this)
                                mList.add(parent)
                                inflate()
                            }
                    val root = RootLayoutComponent(0)
                    root.setDocument(env.doc)
                    gp.setParent(root)
                    root.mList.add(gp)

                    fun setMeasure(mp: MeasurePass, comp: Component, r: FloatArray, vis: Int) {
                        mp.get(comp).apply {
                            x = r[0]
                            y = r[1]
                            w = r[2]
                            h = r[3]
                            visibility = vis
                        }
                    }

                    fun applyAll(nowMs: Long, rGp: FloatArray, rP: FloatArray, rC: FloatArray) {
                        env.rc.currentTime = nowMs
                        val mp = MeasurePass()
                        setMeasure(mp, gp, rGp, Component.Visibility.VISIBLE)
                        setMeasure(mp, parent, rP, Component.Visibility.VISIBLE)
                        setMeasure(mp, child, rC, Component.Visibility.VISIBLE)
                        gp.layout(env.rc, mp)
                        gp.tickAnimationsCompositional(env.rc, false)
                    }

                    // Frame 0: initial snap
                    applyAll(0L, gp0, p0, c0)

                    // Frame 1: simultaneous 2D motion + resize on gp & p (and c when odd idx)
                    applyAll(t1, gp1, p1, c1)

                    val expParts = tc.expected.split("|")
                    val expPMid = expParts[0].split(",").map { it.toFloat() }
                    val expCMid = expParts[1].split(",").map { it.toFloat() }
                    val expCDone = expParts[2].split(",").map { it.toFloat() }
                    val expP3 = expParts[3].split(",")
                    val expC3 = expParts[4].split(",")
                    val expC3Root = expParts[5].split(",").map { it.toFloat() }

                    // Sample tMid
                    env.rc.currentTime = tMid
                    gp.tickAnimationsCompositional(env.rc, false)
                    assertWithMessage("$ctx tMid p.POS_ROOT_X")
                        .that(env.floats[103]!!)
                        .isWithin(TOL)
                        .of(expPMid[0])
                    assertWithMessage("$ctx tMid p.POS_ROOT_Y")
                        .that(env.floats[104]!!)
                        .isWithin(TOL)
                        .of(expPMid[1])
                    for (k in 0..5) {
                        assertWithMessage("$ctx tMid c.ComponentValue#${201 + k}")
                            .that(env.floats[201 + k]!!)
                            .isWithin(TOL)
                            .of(expCMid[k])
                    }
                    // Authoritative layout bounds stay untouched during animation
                    assertWithMessage("$ctx tMid gp.layoutX")
                        .that(gp.layoutX)
                        .isWithin(TOL)
                        .of(gp1[0])
                    assertWithMessage("$ctx tMid gp.layoutY")
                        .that(gp.layoutY)
                        .isWithin(TOL)
                        .of(gp1[1])
                    assertWithMessage("$ctx tMid p.layoutX")
                        .that(parent.layoutX)
                        .isWithin(TOL)
                        .of(p1[0])
                    assertWithMessage("$ctx tMid p.layoutY")
                        .that(parent.layoutY)
                        .isWithin(TOL)
                        .of(p1[1])

                    // Sample tDone
                    env.rc.currentTime = tDone
                    gp.tickAnimationsCompositional(env.rc, false)
                    for (k in 0..5) {
                        assertWithMessage("$ctx tDone c.ComponentValue#${201 + k}")
                            .that(env.floats[201 + k]!!)
                            .isWithin(TOL)
                            .of(expCDone[k])
                    }

                    // Frame 2: gp -> GONE (p and c unmeasured, preserved untouched)
                    env.rc.currentTime = t2
                    val mp2 = MeasurePass()
                    mp2.get(gp).apply {
                        x = 0f
                        y = 0f
                        w = 0f
                        h = 0f
                        visibility = Component.Visibility.GONE
                    }
                    gp.layout(env.rc, mp2)
                    assertWithMessage("$ctx frame2 p untouched anim")
                        .that(parent.mComponentAnimation)
                        .isNull()
                    assertWithMessage("$ctx frame2 c untouched anim")
                        .that(child.mComponentAnimation)
                        .isNull()

                    env.rc.currentTime = t2Done
                    gp.tickAnimationsCompositional(env.rc, false)
                    assertWithMessage("$ctx frame2Done gp isGone").that(gp.isGone).isTrue()

                    // Frame 3: gp -> VISIBLE at new 2D bounds -> BOTH p AND c snap cleanly!
                    applyAll(t3, gp3, p3, c3)
                    assertWithMessage("$ctx frame3 p.x")
                        .that(parent.x)
                        .isWithin(TOL)
                        .of(expP3[0].toFloat())
                    assertWithMessage("$ctx frame3 p.y")
                        .that(parent.y)
                        .isWithin(TOL)
                        .of(expP3[1].toFloat())
                    assertWithMessage("$ctx frame3 p.w")
                        .that(parent.width)
                        .isWithin(TOL)
                        .of(expP3[2].toFloat())
                    assertWithMessage("$ctx frame3 p.h")
                        .that(parent.height)
                        .isWithin(TOL)
                        .of(expP3[3].toFloat())
                    assertWithMessage("$ctx frame3 p snapped (no anim)")
                        .that(parent.mComponentAnimation != null)
                        .isEqualTo(expP3[4] == "1")
                    assertWithMessage("$ctx frame3 c.x")
                        .that(child.x)
                        .isWithin(TOL)
                        .of(expC3[0].toFloat())
                    assertWithMessage("$ctx frame3 c.y")
                        .that(child.y)
                        .isWithin(TOL)
                        .of(expC3[1].toFloat())
                    assertWithMessage("$ctx frame3 c.w")
                        .that(child.width)
                        .isWithin(TOL)
                        .of(expC3[2].toFloat())
                    assertWithMessage("$ctx frame3 c.h")
                        .that(child.height)
                        .isWithin(TOL)
                        .of(expC3[3].toFloat())
                    assertWithMessage("$ctx frame3 c snapped (no anim)")
                        .that(child.mComponentAnimation != null)
                        .isEqualTo(expC3[4] == "1")
                    assertWithMessage("$ctx frame3 c.POS_ROOT_X")
                        .that(env.floats[203]!!)
                        .isWithin(TOL)
                        .of(expC3Root[0])
                    assertWithMessage("$ctx frame3 c.POS_ROOT_Y")
                        .that(env.floats[204]!!)
                        .isWithin(TOL)
                        .of(expC3Root[1])
                }
                else -> error("Unknown VISIBILITY_AND_HIERARCHY tag: ${parts[0]}")
            }
        }
    }

    @Test
    fun leanOracle_depth3CollapsibleAndNonlinearEasing_100Vectors() {
        val cases = section("DEEP_COLLAPSIBLE_AND_EASING", 100)
        for (tc in cases) {
            val env = TestEnv()
            val parts = tc.spec.split("|")
            val ctx = "${tc.name} [${tc.spec}]"
            if (parts[0] == "D3") {
                val horiz = parts[1] == "H"
                val prioOrientation =
                    if (horiz) CollapsiblePriority.HORIZONTAL else CollapsiblePriority.VERTICAL
                val outerSp = parts[2].toFloat()
                val leaf1Spec = parts[3].split(",")
                val leaf1Weighted = leaf1Spec[0] == "W"
                val leaf1Dim = leaf1Spec[1].toFloat()
                val midSpec = parts[4].split(",").map { it.toFloat() }
                val midPadSide = midSpec[0]
                val midSp = midSpec[1]
                val midLeafMain = midSpec[2]
                val innerSpec = parts[5].split(",").map { it.toFloat() }
                val innerPadSide = innerSpec[0]
                val innerSp = innerSpec[1]
                val limits = parts[6].split(",").map { it.toFloat() }
                val innerItemSpecs = parts[7].split(";")
                val crossDim = 120f

                fun mainExact(v: Float): ModifierOperation =
                    if (horiz) WidthModifierOperation(DimensionModifierOperation.Type.EXACT, v)
                    else HeightModifierOperation(DimensionModifierOperation.Type.EXACT, v)

                fun crossExact(v: Float): ModifierOperation =
                    if (horiz) HeightModifierOperation(DimensionModifierOperation.Type.EXACT, v)
                    else WidthModifierOperation(DimensionModifierOperation.Type.EXACT, v)

                val leaf1Mods = ArrayList<ModifierOperation>()
                if (leaf1Weighted) {
                    leaf1Mods.add(
                        if (horiz)
                            WidthModifierOperation(DimensionModifierOperation.Type.WEIGHT, 1f)
                        else HeightModifierOperation(DimensionModifierOperation.Type.WEIGHT, 1f)
                    )
                    leaf1Mods.add(
                        if (horiz) WidthInModifierOperation(leaf1Dim, -1f)
                        else HeightInModifierOperation(leaf1Dim, -1f)
                    )
                } else {
                    leaf1Mods.add(mainExact(leaf1Dim))
                }
                leaf1Mods.add(crossExact(crossDim))
                leaf1Mods.add(CollapsiblePriorityModifierOperation(prioOrientation, 10f))
                val leaf1 = buildBox(10, leaf1Mods)

                val innerBoxes = ArrayList<BoxLayout>(innerItemSpecs.size)
                val inner: LayoutManager =
                    if (horiz) {
                        CollapsibleRowLayout(
                            null,
                            30,
                            -1,
                            0f,
                            0f,
                            0f,
                            0f,
                            RowLayout.START,
                            RowLayout.TOP,
                            innerSp,
                        )
                    } else {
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
                            innerSp,
                        )
                    }
                if (innerPadSide > 0f) {
                    val pl = if (horiz) innerPadSide else 0f
                    val pt = if (horiz) 0f else innerPadSide
                    inner.mList.add(PaddingModifierOperation(pl, pt, pl, pt))
                }
                inner.mList.add(CollapsiblePriorityModifierOperation(prioOrientation, 2f))
                for (inSpec in innerItemSpecs) {
                    val inf = inSpec.split(",")
                    val iid = inf[0].toInt()
                    val iMain = inf[1].toFloat()
                    val iPrio = if (inf[2] == "-") null else inf[2].toFloat()
                    val mods = ArrayList<ModifierOperation>()
                    mods.add(mainExact(iMain))
                    mods.add(crossExact(crossDim))
                    if (iPrio != null) {
                        mods.add(CollapsiblePriorityModifierOperation(prioOrientation, iPrio))
                    }
                    val ib = buildBox(iid, mods)
                    ib.setParent(inner)
                    inner.mList.add(ib)
                    innerBoxes.add(ib)
                }
                inner.inflate()

                val midLeaf =
                    buildBox(
                        21,
                        listOf(
                            mainExact(midLeafMain),
                            crossExact(crossDim),
                            CollapsiblePriorityModifierOperation(prioOrientation, 10f),
                        ),
                    )
                val mid: LayoutManager =
                    if (horiz) {
                        CollapsibleRowLayout(
                            null,
                            20,
                            -1,
                            0f,
                            0f,
                            0f,
                            0f,
                            RowLayout.START,
                            RowLayout.TOP,
                            midSp,
                        )
                    } else {
                        CollapsibleColumnLayout(
                            null,
                            20,
                            -1,
                            0f,
                            0f,
                            0f,
                            0f,
                            ColumnLayout.START,
                            ColumnLayout.TOP,
                            midSp,
                        )
                    }
                if (midPadSide > 0f) {
                    val pl = if (horiz) midPadSide else 0f
                    val pt = if (horiz) 0f else midPadSide
                    mid.mList.add(PaddingModifierOperation(pl, pt, pl, pt))
                }
                mid.mList.add(CollapsiblePriorityModifierOperation(prioOrientation, 5f))
                midLeaf.setParent(mid)
                inner.setParent(mid)
                mid.mList.add(midLeaf)
                mid.mList.add(inner)
                mid.inflate()

                val outer: LayoutManager =
                    if (horiz) {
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
                            outerSp,
                        )
                    } else {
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
                            outerSp,
                        )
                    }
                leaf1.setParent(outer)
                mid.setParent(outer)
                outer.mList.add(leaf1)
                outer.mList.add(mid)
                outer.inflate()

                val expFrames = tc.expected.split(";")
                var clockMs = 0L
                for (fi in limits.indices) {
                    val lim = limits[fi]
                    val maxW = if (horiz) lim else 1000f
                    val maxH = if (horiz) 1000f else lim
                    env.rc.currentTime = clockMs
                    val mp = MeasurePass()
                    outer.measure(env.pc, 0f, maxW, 0f, maxH, mp)
                    outer.layout(env.rc, mp)

                    val ef = expFrames[fi].split(",")
                    val expOuterHidden = ef[0] == "1"
                    val expOuterMain = ef[1].toFloat()
                    val expMidKept = ef[2] == "1"
                    val expMidMain = ef[3].toFloat()
                    val expMidLeafKept = ef[4] == "1"
                    val expInnerKept = ef[5] == "1"
                    val expInnerIds =
                        if (ef[6] == "-") emptyList() else ef.subList(6, ef.size).map { it.toInt() }

                    val outerM = mp.get(outer)
                    val actualOuterMain = if (horiz) outerM.w else outerM.h
                    assertWithMessage("$ctx frame#$fi outer.selfHidden")
                        .that(outerM.isSelfHidden)
                        .isEqualTo(expOuterHidden)
                    if (!expOuterHidden) {
                        assertWithMessage("$ctx frame#$fi outerMain")
                            .that(actualOuterMain)
                            .isWithin(TOL)
                            .of(expOuterMain)
                    }

                    // Settle fades so Frame 3 recovers cleanly from post-fade GONE
                    clockMs += 500L
                    env.rc.currentTime = clockMs
                    outer.tickAnimationsCompositional(env.rc, false)
                    assertWithMessage("$ctx frame#$fi outer.isGone (post-fade)")
                        .that(outer.isGone)
                        .isEqualTo(expOuterHidden)

                    val midM = mp.get(mid)
                    val actualMidKept = !outerM.isGone && !midM.isGone
                    assertWithMessage("$ctx frame#$fi midKept")
                        .that(actualMidKept)
                        .isEqualTo(expMidKept)
                    if (expMidKept) {
                        val actualMidMain = if (horiz) midM.w else midM.h
                        assertWithMessage("$ctx frame#$fi midMain")
                            .that(actualMidMain)
                            .isWithin(TOL)
                            .of(expMidMain)
                        val actualMidLeafKept = !mp.get(midLeaf).isGone
                        assertWithMessage("$ctx frame#$fi midLeafKept")
                            .that(actualMidLeafKept)
                            .isEqualTo(expMidLeafKept)
                        val actualInnerKept = !mp.get(inner).isGone
                        assertWithMessage("$ctx frame#$fi innerKept")
                            .that(actualInnerKept)
                            .isEqualTo(expInnerKept)
                        if (expInnerKept) {
                            val actualInnerIds =
                                innerBoxes.filter { !mp.get(it).isGone }.map { it.componentId }
                            assertWithMessage("$ctx frame#$fi keptInnerIds")
                                .that(actualInnerIds)
                                .isEqualTo(expInnerIds)
                        }
                    }
                }
            } else {
                // OE: CUBIC_OVERSHOOT & EASE_OUT_BOUNCE non-linear easing timelines
                val curveType =
                    when (parts[1]) {
                        "OV" -> GeneralEasing.CUBIC_OVERSHOOT
                        "BN" -> GeneralEasing.EASE_OUT_BOUNCE
                        else -> error("Unknown easing tag: ${parts[1]}")
                    }
                val b0 = parts[2].split(",").map { it.toFloat() }
                val b1 = parts[3].split(",").map { it.toFloat() }
                val dur = parts[4].toFloat()
                val sampleTimes = parts[5].split(",").map { it.toFloat().toLong() }

                val spec =
                    AnimationSpec(
                        1,
                        dur,
                        curveType,
                        dur,
                        GeneralEasing.CUBIC_LINEAR,
                        AnimationSpec.ANIMATION.FADE_IN,
                        AnimationSpec.ANIMATION.FADE_OUT,
                        0,
                        0,
                        AnimationSpec.SEQUENCE.CONCURRENT,
                        AnimationSpec.SEQUENCE.CONCURRENT,
                    )
                val box =
                    BoxLayout(null, 1, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP).apply {
                        setAnimationSpec(spec)
                        inflate()
                    }
                val root = RootLayoutComponent(0)
                root.setDocument(env.doc)
                box.setParent(root)
                root.mList.add(box)

                fun applyRect(nowMs: Long, r: List<Float>) {
                    env.rc.currentTime = nowMs
                    val mp = MeasurePass()
                    mp.get(box).apply {
                        x = r[0]
                        y = r[1]
                        w = r[2]
                        h = r[3]
                        visibility = Component.Visibility.VISIBLE
                    }
                    box.layout(env.rc, mp)
                }

                // Frame 0 at t = 0: snap to b0; Frame 1 at t = 100: animate b0 -> b1
                applyRect(0L, b0)
                applyRect(100L, b1)

                val expSamples = tc.expected.split(";").map { it.split(",") }
                for (si in sampleTimes.indices) {
                    val t = sampleTimes[si]
                    val expDone = expSamples[si][0] == "1"
                    val expX = expSamples[si][1].toFloat()
                    val expY = expSamples[si][2].toFloat()
                    val expW = expSamples[si][3].toFloat()
                    val expH = expSamples[si][4].toFloat()

                    env.rc.currentTime = t
                    box.tickAnimationsCompositional(env.rc, false)

                    assertWithMessage(
                            "$ctx sample#$si (t=$t) completed (mComponentAnimation==null)"
                        )
                        .that(box.mComponentAnimation == null)
                        .isEqualTo(expDone)
                    assertWithMessage("$ctx sample#$si (t=$t) x").that(box.x).isWithin(TOL).of(expX)
                    assertWithMessage("$ctx sample#$si (t=$t) y").that(box.y).isWithin(TOL).of(expY)
                    assertWithMessage("$ctx sample#$si (t=$t) w")
                        .that(box.width)
                        .isWithin(TOL)
                        .of(expW)
                    assertWithMessage("$ctx sample#$si (t=$t) h")
                        .that(box.height)
                        .isWithin(TOL)
                        .of(expH)
                    // Authoritative layout remains locked to b1 throughout overshoot/bounce
                    assertWithMessage("$ctx sample#$si layoutX immutable")
                        .that(box.layoutX)
                        .isWithin(TOL)
                        .of(b1[0])
                    assertWithMessage("$ctx sample#$si layoutY immutable")
                        .that(box.layoutY)
                        .isWithin(TOL)
                        .of(b1[1])
                }
            }
        }
    }

    @Test
    fun leanOracle_intrinsicSizeQueriesAndChains_50Vectors() {
        val cases = section("INTRINSIC", 50)
        val env = TestEnv()

        fun buildLinearChild(
            itemSpec: String,
            contHoriz: Boolean,
        ): BoxLayout {
            val f = itemSpec.split(",")
            val id = f[0].toInt()
            val iw = f[1].toFloat()
            val ih = f[2].toFloat()
            val wt = if (f[3] == "-") null else f[3].toFloat()
            val vis = parseVis(f[4])
            return if (wt != null) {
                val innerLeaf =
                    buildBox(
                        id * 100,
                        listOf(
                            WidthModifierOperation(DimensionModifierOperation.Type.EXACT, iw),
                            HeightModifierOperation(DimensionModifierOperation.Type.EXACT, ih),
                        ),
                    )
                val mods =
                    if (contHoriz) {
                        listOf(
                            WidthModifierOperation(DimensionModifierOperation.Type.WEIGHT, wt),
                            HeightModifierOperation(DimensionModifierOperation.Type.EXACT, ih),
                        )
                    } else {
                        listOf(
                            WidthModifierOperation(DimensionModifierOperation.Type.EXACT, iw),
                            HeightModifierOperation(DimensionModifierOperation.Type.WEIGHT, wt),
                        )
                    }
                buildBox(id, mods, children = listOf(innerLeaf), vis = vis)
            } else {
                buildBox(
                    id,
                    listOf(
                        WidthModifierOperation(DimensionModifierOperation.Type.EXACT, iw),
                        HeightModifierOperation(DimensionModifierOperation.Type.EXACT, ih),
                    ),
                    vis = vis,
                )
            }
        }

        for (tc in cases) {
            val parts = tc.spec.split("|")
            val ctx = "${tc.name} [${tc.spec}]"
            if (parts[0] == "IL") {
                val cfg = parts[1].split(",")
                val contHoriz = cfg[0] == "H"
                val queryHoriz = cfg[1] == "H"
                val isMax = cfg[2] == "1"
                val spPad = parts[2].split(",").map { it.toFloat() }
                val sp = spPad[0]
                val pad = spPad[1]
                val children = parts[3].split(";").map { buildLinearChild(it, contHoriz) }
                val container: LayoutManager =
                    if (contHoriz) {
                        RowLayout(null, 1, -1, 0f, 0f, 0f, 0f, RowLayout.START, RowLayout.TOP, sp)
                    } else {
                        ColumnLayout(
                            null,
                            1,
                            -1,
                            0f,
                            0f,
                            0f,
                            0f,
                            ColumnLayout.START,
                            ColumnLayout.TOP,
                            sp,
                        )
                    }
                if (pad > 0f) {
                    container.mList.add(PaddingModifierOperation(pad, pad, pad, pad))
                }
                for (c in children) {
                    c.setParent(container)
                    container.mList.add(c)
                }
                container.inflate()

                val actual =
                    CompositionalMeasurePolicy.computeIntrinsic(
                        container,
                        env.pc,
                        queryHoriz,
                        isMax,
                        Float.MAX_VALUE,
                    )
                assertWithMessage("$ctx intrinsic")
                    .that(actual)
                    .isWithin(TOL)
                    .of(tc.expected.toFloat())
            } else {
                // IM: Full evalModChainWithIntrinsic with INTRINSIC_MIN/MAX + padding
                val contHoriz = parts[1] == "H"
                val maxDims = parts[2].split(",").map { it.toFloat() }
                val sp = parts[3].toFloat()
                val mods = parts[4].split(";").map { parseMod(it) }
                val children = parts[5].split(";").map { buildLinearChild(it, contHoriz) }
                val container: LayoutManager =
                    if (contHoriz) {
                        RowLayout(null, 1, -1, 0f, 0f, 0f, 0f, RowLayout.START, RowLayout.TOP, sp)
                    } else {
                        ColumnLayout(
                            null,
                            1,
                            -1,
                            0f,
                            0f,
                            0f,
                            0f,
                            ColumnLayout.START,
                            ColumnLayout.TOP,
                            sp,
                        )
                    }
                for (m in mods) {
                    container.mList.add(m as Operation)
                }
                for (c in children) {
                    c.setParent(container)
                    container.mList.add(c)
                }
                container.inflate()

                val mp = MeasurePass()
                container.measure(env.pc, 0f, maxDims[0], 0f, maxDims[1], mp)
                val cm = mp.get(container)
                val exp = tc.expected.split(",").map { it.toFloat() }
                assertWithMessage("$ctx w").that(cm.w).isWithin(TOL).of(exp[0])
                assertWithMessage("$ctx h").that(cm.h).isWithin(TOL).of(exp[1])
                assertWithMessage("$ctx contentW")
                    .that(container.componentModifiers.layoutContentWidth)
                    .isWithin(TOL)
                    .of(exp[2])
                assertWithMessage("$ctx contentH")
                    .that(container.componentModifiers.layoutContentHeight)
                    .isWithin(TOL)
                    .of(exp[3])
            }
        }
    }

    @Test
    fun leanOracle_scrollViewportFillParentMax_50Vectors() {
        val cases = section("FILL_PARENT_MAX", 50)
        for (tc in cases) {
            val env = TestEnv()
            val parts = tc.spec.split("|")
            val ctx = "${tc.name} [${tc.spec}]"
            val maxDims = parts[2].split(",").map { it.toFloat() }
            if (parts[0] == "FP_SELF") {
                val mods = parts[3].split(";").map { parseMod(it) }
                val box = buildBox(1, mods)
                val mp = MeasurePass()
                box.measure(env.pc, 0f, maxDims[0], 0f, maxDims[1], mp)
                val cm = mp.get(box)
                val exp = tc.expected.split(",").map { it.toFloat() }
                assertWithMessage("$ctx w").that(cm.w).isWithin(TOL).of(exp[0])
                assertWithMessage("$ctx h").that(cm.h).isWithin(TOL).of(exp[1])
                assertWithMessage("$ctx contentW")
                    .that(box.componentModifiers.layoutContentWidth)
                    .isWithin(TOL)
                    .of(exp[2])
                assertWithMessage("$ctx contentH")
                    .that(box.componentModifiers.layoutContentHeight)
                    .isWithin(TOL)
                    .of(exp[3])
            } else {
                val hostMods = parts[3].split(";").map { parseMod(it) }
                val childMods = parts[4].split(";").map { parseMod(it) }
                val child = buildBox(2, childMods)
                val host = buildBox(1, hostMods, children = listOf(child))
                val mp = MeasurePass()
                host.measure(env.pc, 0f, maxDims[0], 0f, maxDims[1], mp)
                val hostM = mp.get(host)
                val childM = mp.get(child)
                val expParts = tc.expected.split("|")
                val expHost = expParts[0].split(",").map { it.toFloat() }
                val expChild = expParts[1].split(",").map { it.toFloat() }
                assertWithMessage("$ctx host.w").that(hostM.w).isWithin(TOL).of(expHost[0])
                assertWithMessage("$ctx host.h").that(hostM.h).isWithin(TOL).of(expHost[1])
                assertWithMessage("$ctx child.w").that(childM.w).isWithin(TOL).of(expChild[0])
                assertWithMessage("$ctx child.h").that(childM.h).isWithin(TOL).of(expChild[1])
            }
        }
    }

    // -------------------------------------------------------------------------
    // Category 23: COLLAPSIBLE_AUTOSIZE (100 vectors, b/564054337)
    // -------------------------------------------------------------------------

    private fun makeLinearAutosizeEnv(multByTextId: Map<Int, Int>): TestEnv {
        val env = TestEnv()
        for (id in multByTextId.keys) {
            val s = "sample_$id"
            whenever(env.rc.getText(id)).thenReturn(s)
            whenever(env.pc.getText(id)).thenReturn(s)
        }
        var currentFontSize = TextStyle.DEFAULT_FONT_SIZE
        val stack = ArrayDeque<Float>()
        whenever(env.pc.savePaint()).thenAnswer {
            stack.addLast(currentFontSize)
            Unit
        }
        whenever(env.pc.restorePaint()).thenAnswer {
            if (stack.isNotEmpty()) {
                currentFontSize = stack.removeLast()
            }
            Unit
        }
        whenever(env.pc.replacePaint(any())).thenAnswer { inv ->
            val bundle = inv.getArgument<PaintBundle>(0)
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
                env.pc.layoutComplexText(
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
                val maxW = inv.getArgument<Float>(6)
                val mult = multByTextId[textId] ?: 1
                val w = kotlin.math.min(maxW, 200f)
                val h = currentFontSize * mult
                object : RcPlatformServices.ComputedTextLayout {
                    override fun getWidth(): Float = w

                    override fun getHeight(): Float = h

                    override fun getVisibleLineCount(): Int = mult

                    override fun isHyphenatedText(): Boolean = false
                }
            }
        return env
    }

    private fun buildOracleCoreText(
        id: Int,
        textId: Int,
        minFs: Float,
        maxFs: Float,
        autosize: Boolean = true,
        baseFs: Float = minFs,
        rc: RemoteContext,
        extraModifiers: List<Operation> = emptyList(),
    ): CoreText {
        val ct =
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
                baseFs,
                minFs,
                maxFs,
                0,
                TextStyle.DEFAULT_FONT_WEIGHT,
                -1,
                CoreText.TEXT_ALIGN_CENTER,
                CoreText.OVERFLOW_ELLIPSIS,
                7,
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
        ct.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
        for (mod in extraModifiers) {
            ct.mList.add(mod)
        }
        ct.inflate()
        ct.updateVariables(rc)
        return ct
    }

    @Test
    fun leanOracle_collapsibleAutosize_100Vectors() {
        val cases = section("COLLAPSIBLE_AUTOSIZE", 100)
        for (tc in cases) {
            val parts = tc.spec.split("|")
            val kind = parts[0]
            val frames = parts[2].split(",").map { it.toFloat() }
            val expFrames = tc.expected.split(";")
            assertWithMessage("${tc.name} frame count").that(expFrames.size).isEqualTo(frames.size)

            when (kind) {
                "ERR" -> {
                    val cfg = parts[1].split(",").map { it.toInt() }
                    val titleH = cfg[0]
                    val btnH = cfg[1]
                    val spacerH = cfg[2]
                    val minFs = cfg[3]
                    val maxFs = cfg[4]
                    val linesMult = cfg[5]
                    val env = makeLinearAutosizeEnv(mapOf(1 to linesMult))
                    val title =
                        buildBox(
                            9,
                            listOf(
                                WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                                HeightModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    titleH.toFloat(),
                                ),
                            ),
                        )
                    val spacer =
                        buildBox(
                            15,
                            listOf(
                                WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                                HeightModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    spacerH.toFloat(),
                                ),
                            ),
                        )
                    val detailsText =
                        buildOracleCoreText(
                            17,
                            1,
                            minFs.toFloat(),
                            maxFs.toFloat(),
                            autosize = true,
                            rc = env.rc,
                        )
                    val detailsCol =
                        ColumnLayout(
                                null,
                                13,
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
                                mList.add(
                                    WidthModifierOperation(DimensionModifierOperation.Type.FILL)
                                )
                                mList.add(
                                    CollapsiblePriorityModifierOperation(
                                        CollapsiblePriority.VERTICAL,
                                        1f,
                                    )
                                )
                                spacer.setParent(this)
                                detailsText.setParent(this)
                                mList.add(spacer)
                                mList.add(detailsText)
                                inflate()
                            }
                    val btn =
                        buildBox(
                            19,
                            listOf(
                                WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                                HeightModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    btnH.toFloat(),
                                ),
                                CollapsiblePriorityModifierOperation(
                                    CollapsiblePriority.VERTICAL,
                                    2f,
                                ),
                            ),
                        )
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
                                mList.add(
                                    WidthModifierOperation(DimensionModifierOperation.Type.FILL)
                                )
                                mList.add(
                                    HeightModifierOperation(DimensionModifierOperation.Type.FILL)
                                )
                                title.setParent(this)
                                detailsCol.setParent(this)
                                btn.setParent(this)
                                mList.add(title)
                                mList.add(detailsCol)
                                mList.add(btn)
                                inflate()
                            }
                    for (fi in frames.indices) {
                        val lim = frames[fi]
                        val exp = expFrames[fi].split(",")
                        val mp = MeasurePass()
                        root.mNeedsMeasure = true
                        root.measure(env.pc, 400f, 400f, lim, lim, mp)
                        val ctx = "${tc.name}[f$fi lim=$lim]"
                        assertWithMessage("$ctx title kept")
                            .that(!mp.get(title).isGone)
                            .isEqualTo(exp[0] == "1")
                        assertWithMessage("$ctx details kept")
                            .that(!mp.get(detailsCol).isGone)
                            .isEqualTo(exp[1] == "1")
                        assertWithMessage("$ctx btn kept")
                            .that(!mp.get(btn).isGone)
                            .isEqualTo(exp[2] == "1")
                        if (exp[1] == "1") {
                            assertWithMessage("$ctx details.h")
                                .that(mp.get(detailsCol).h)
                                .isWithin(TOL)
                                .of(exp[3].toFloat())
                            assertWithMessage("$ctx spacer.h preserved")
                                .that(mp.get(spacer).h)
                                .isWithin(TOL)
                                .of(spacerH.toFloat())
                        }
                    }
                }
                "PAD" -> {
                    val cfg = parts[1].split(",").map { it.toInt() }
                    val padV = cfg[0].toFloat()
                    val colSp = cfg[1].toFloat()
                    val spacer1H = cfg[2].toFloat()
                    val spacer2H = cfg[3].toFloat()
                    val minFs = cfg[4].toFloat()
                    val maxFs = cfg[5].toFloat()
                    val linesMult = cfg[6]
                    val env = makeLinearAutosizeEnv(mapOf(1 to linesMult))
                    val text =
                        buildOracleCoreText(21, 1, minFs, maxFs, autosize = true, rc = env.rc)
                    val spacer1 =
                        buildBox(
                            22,
                            listOf(
                                WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                                HeightModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    spacer1H,
                                ),
                            ),
                        )
                    val spacer2 =
                        if (spacer2H > 0f) {
                            buildBox(
                                23,
                                listOf(
                                    WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                                    HeightModifierOperation(
                                        DimensionModifierOperation.Type.EXACT,
                                        spacer2H,
                                    ),
                                ),
                            )
                        } else {
                            null
                        }
                    val col =
                        ColumnLayout(
                                null,
                                20,
                                -1,
                                0f,
                                0f,
                                0f,
                                0f,
                                ColumnLayout.START,
                                ColumnLayout.TOP,
                                colSp,
                            )
                            .apply {
                                mList.add(
                                    WidthModifierOperation(DimensionModifierOperation.Type.FILL)
                                )
                                if (padV > 0f) {
                                    mList.add(PaddingModifierOperation(0f, padV, 0f, padV))
                                }
                                spacer1.setParent(this)
                                mList.add(spacer1)
                                if (spacer2 != null) {
                                    spacer2.setParent(this)
                                    mList.add(spacer2)
                                }
                                text.setParent(this)
                                mList.add(text)
                                inflate()
                            }
                    val root =
                        CollapsibleColumnLayout(
                                null,
                                10,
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
                                mList.add(
                                    WidthModifierOperation(DimensionModifierOperation.Type.FILL)
                                )
                                mList.add(
                                    HeightModifierOperation(DimensionModifierOperation.Type.FILL)
                                )
                                col.setParent(this)
                                mList.add(col)
                                inflate()
                            }
                    for (fi in frames.indices) {
                        val lim = frames[fi]
                        val exp = expFrames[fi].split(",")
                        val mp = MeasurePass()
                        root.mNeedsMeasure = true
                        root.measure(env.pc, 400f, 400f, lim, lim, mp)
                        val ctx = "${tc.name}[f$fi lim=$lim]"
                        assertWithMessage("$ctx col kept")
                            .that(!mp.get(col).isGone)
                            .isEqualTo(exp[0] == "1")
                        if (exp[0] == "1") {
                            assertWithMessage("$ctx col.h")
                                .that(mp.get(col).h)
                                .isWithin(TOL)
                                .of(exp[1].toFloat())
                            assertWithMessage("$ctx spacer1.h preserved")
                                .that(mp.get(spacer1).h)
                                .isWithin(TOL)
                                .of(exp[2].toFloat())
                        }
                    }
                }
                "PRIO" -> {
                    val cfg = parts[1].split(",").map { it.toInt() }
                    val rootSp = cfg[0].toFloat()
                    val headerH = cfg[1].toFloat()
                    val min1 = cfg[2].toFloat()
                    val max1 = cfg[3].toFloat()
                    val mult1 = cfg[4]
                    val min2 = cfg[5].toFloat()
                    val max2 = cfg[6].toFloat()
                    val mult2 = cfg[7]
                    val env = makeLinearAutosizeEnv(mapOf(1 to mult1, 2 to mult2))
                    val header =
                        buildBox(
                            30,
                            listOf(
                                WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                                HeightModifierOperation(
                                    DimensionModifierOperation.Type.EXACT,
                                    headerH,
                                ),
                            ),
                        )
                    val t1 =
                        buildOracleCoreText(
                            31,
                            1,
                            min1,
                            max1,
                            autosize = true,
                            rc = env.rc,
                            extraModifiers =
                                listOf(
                                    CollapsiblePriorityModifierOperation(
                                        CollapsiblePriority.VERTICAL,
                                        1f,
                                    )
                                ),
                        )
                    val t2 =
                        buildOracleCoreText(
                            32,
                            2,
                            min2,
                            max2,
                            autosize = true,
                            rc = env.rc,
                            extraModifiers =
                                listOf(
                                    CollapsiblePriorityModifierOperation(
                                        CollapsiblePriority.VERTICAL,
                                        2f,
                                    )
                                ),
                        )
                    val root =
                        CollapsibleColumnLayout(
                                null,
                                10,
                                -1,
                                0f,
                                0f,
                                0f,
                                0f,
                                ColumnLayout.START,
                                ColumnLayout.TOP,
                                rootSp,
                            )
                            .apply {
                                mList.add(
                                    WidthModifierOperation(DimensionModifierOperation.Type.FILL)
                                )
                                mList.add(
                                    HeightModifierOperation(DimensionModifierOperation.Type.FILL)
                                )
                                header.setParent(this)
                                t1.setParent(this)
                                t2.setParent(this)
                                mList.add(header)
                                mList.add(t1)
                                mList.add(t2)
                                inflate()
                            }
                    for (fi in frames.indices) {
                        val lim = frames[fi]
                        val exp = expFrames[fi].split(",")
                        val mp = MeasurePass()
                        root.mNeedsMeasure = true
                        root.measure(env.pc, 400f, 400f, lim, lim, mp)
                        val ctx = "${tc.name}[f$fi lim=$lim]"
                        assertWithMessage("$ctx header kept")
                            .that(!mp.get(header).isGone)
                            .isEqualTo(exp[0] == "1")
                        assertWithMessage("$ctx t1 kept")
                            .that(!mp.get(t1).isGone)
                            .isEqualTo(exp[1] == "1")
                        assertWithMessage("$ctx t2 kept")
                            .that(!mp.get(t2).isGone)
                            .isEqualTo(exp[2] == "1")
                        if (exp[1] == "1") {
                            assertWithMessage("$ctx t1.h")
                                .that(mp.get(t1).h)
                                .isWithin(TOL)
                                .of(exp[3].toFloat())
                        }
                        if (exp[2] == "1") {
                            assertWithMessage("$ctx t2.h")
                                .that(mp.get(t2).h)
                                .isWithin(TOL)
                                .of(exp[4].toFloat())
                        }
                    }
                }
                "CTL" -> {
                    val cfg = parts[1].split(",")
                    val subKind = cfg[0]
                    val param = cfg[1].toFloat()
                    val minFs = cfg[2].toFloat()
                    val maxFs = cfg[3].toFloat()
                    val mult = cfg[4].toInt()
                    val env = makeLinearAutosizeEnv(mapOf(1 to mult))
                    val item: Component =
                        when (subKind) {
                            "BOX" -> {
                                val t =
                                    buildOracleCoreText(
                                        41,
                                        1,
                                        minFs,
                                        maxFs,
                                        autosize = true,
                                        rc = env.rc,
                                    )
                                BoxLayout(
                                        null,
                                        40,
                                        -1,
                                        0f,
                                        0f,
                                        0f,
                                        0f,
                                        BoxLayout.START,
                                        BoxLayout.TOP,
                                    )
                                    .apply {
                                        mList.add(
                                            WidthModifierOperation(
                                                DimensionModifierOperation.Type.FILL
                                            )
                                        )
                                        mList.add(PaddingModifierOperation(0f, param, 0f, param))
                                        t.setParent(this)
                                        mList.add(t)
                                        inflate()
                                    }
                            }
                            "EXACT" -> {
                                val t =
                                    buildOracleCoreText(
                                        41,
                                        1,
                                        minFs,
                                        maxFs,
                                        autosize = true,
                                        rc = env.rc,
                                    )
                                ColumnLayout(
                                        null,
                                        40,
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
                                        mList.add(
                                            WidthModifierOperation(
                                                DimensionModifierOperation.Type.FILL
                                            )
                                        )
                                        mList.add(
                                            HeightModifierOperation(
                                                DimensionModifierOperation.Type.EXACT,
                                                param,
                                            )
                                        )
                                        t.setParent(this)
                                        mList.add(t)
                                        inflate()
                                    }
                            }
                            "FIXED" ->
                                buildOracleCoreText(
                                    41,
                                    1,
                                    minFs,
                                    maxFs,
                                    autosize = false,
                                    baseFs = param,
                                    rc = env.rc,
                                )
                            else -> error("Unknown CTL subKind: $subKind")
                        }
                    val root =
                        CollapsibleColumnLayout(
                                null,
                                10,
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
                                mList.add(
                                    WidthModifierOperation(DimensionModifierOperation.Type.FILL)
                                )
                                mList.add(
                                    HeightModifierOperation(DimensionModifierOperation.Type.FILL)
                                )
                                item.setParent(this)
                                mList.add(item)
                                inflate()
                            }
                    for (fi in frames.indices) {
                        val lim = frames[fi]
                        val exp = expFrames[fi].split(",")
                        val mp = MeasurePass()
                        root.mNeedsMeasure = true
                        root.measure(env.pc, 400f, 400f, lim, lim, mp)
                        val ctx = "${tc.name}[f$fi lim=$lim]"
                        assertWithMessage("$ctx item kept")
                            .that(!mp.get(item).isGone)
                            .isEqualTo(exp[0] == "1")
                        if (exp[0] == "1") {
                            assertWithMessage("$ctx item.h")
                                .that(mp.get(item).h)
                                .isWithin(TOL)
                                .of(exp[1].toFloat())
                        }
                    }
                }
                else -> error("Unknown COLLAPSIBLE_AUTOSIZE kind: $kind")
            }
        }
    }

    companion object {
        private const val TOL = 1e-2f
        private const val ORACLE_RESOURCE = "lean_compositional_oracles.txt"

        private val SECTIONS: Map<String, List<OracleCase>> by lazy { loadOracles() }

        private fun section(name: String, expectedCount: Int): List<OracleCase> {
            val cases = SECTIONS[name] ?: error("Missing Lean oracle section: $name")
            assertWithMessage("Lean oracle section $name count")
                .that(cases.size)
                .isEqualTo(expectedCount)
            return cases
        }

        private fun loadOracles(): Map<String, List<OracleCase>> {
            val stream =
                CompositionalMeasureLeanOracleTest::class
                    .java
                    .classLoader
                    ?.getResourceAsStream(ORACLE_RESOURCE)
                    ?: error("Missing test resource: $ORACLE_RESOURCE")
            val result = LinkedHashMap<String, MutableList<OracleCase>>()
            var currentTag: String? = null
            var declaredCount = -1
            stream.bufferedReader().useLines { lines ->
                for (raw in lines) {
                    val line = raw.trim()
                    if (line.isEmpty() || line.startsWith("//")) continue
                    if (line.startsWith("BEGIN ")) {
                        val header = line.split(" ")
                        currentTag = header[1]
                        declaredCount = header[2].toInt()
                        result[currentTag!!] = ArrayList(declaredCount)
                    } else if (line.startsWith("END ")) {
                        val endTag = line.substringAfter("END ").trim()
                        check(endTag == currentTag) {
                            "Mismatched END $endTag for section $currentTag"
                        }
                        val list = result[currentTag!!]!!
                        check(list.size == declaredCount) {
                            "Section $currentTag declared $declaredCount vectors but had ${list.size}"
                        }
                        currentTag = null
                        declaredCount = -1
                    } else {
                        val tag = currentTag ?: error("Oracle line outside BEGIN/END: $line")
                        val cols = line.split(" || ")
                        check(cols.size == 3) { "Malformed oracle vector: $line" }
                        result[tag]!!.add(OracleCase(cols[0], cols[1], cols[2]))
                    }
                }
            }
            val total = result.values.sumOf { it.size }
            check(total == 2550) { "Expected 2550 Lean oracle vectors, loaded $total" }
            return result
        }
    }
}
