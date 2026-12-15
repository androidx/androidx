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
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RemoteClock
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.RemoteComposeState
import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.WireBuffer
import androidx.compose.remote.core.operations.ColorConstant
import androidx.compose.remote.core.operations.ColorExpression
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.core.operations.TextData
import androidx.compose.remote.core.operations.TextMerge
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.CollapsibleColumnLayout
import androidx.compose.remote.core.operations.layout.managers.CollapsibleRowLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.CoreText
import androidx.compose.remote.core.operations.layout.managers.FitBoxLayout
import androidx.compose.remote.core.operations.layout.managers.LayoutManager
import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasurePool
import androidx.compose.remote.core.operations.layout.modifiers.ComponentVisibilityOperation
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.HeightModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.WidthModifierOperation
import androidx.compose.remote.core.testing.HeadlessRemoteContext
import androidx.compose.remote.core.types.IntegerConstant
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
 * Oracle tests for the incremental relayout, frame-loop visibility quiescence, and paint-phase
 * `VariableSupport` quiescence protocols of [LayoutManager.COMPOSITIONAL_MEASURE], generated from
 * `RemoteLayout/Incremental.lean` (sections `INCREMENTAL_RELAYOUT`, `FRAME_QUIESCENCE`, and
 * `PAINT_VAR_QUIESCENCE` of `lean_compositional_oracles.txt`).
 *
 * - `INCREMENTAL_RELAYOUT` (150 vectors): random nested `Column`/`Box` trees under an exact root,
 *   driven through two or three frames of size edits (`E,id,w,h`: set exact width/height and
 *   `invalidateMeasure()`) and extra invalidations (`I,id`). After every frame the engine's
 *   authoritative layout rectangles must equal `layoutFull`, and `root.needsMeasure()` must be
 *   false (b/594293995).
 * - `FRAME_QUIESCENCE` (100 vectors): multi-frame wire documents (`CollapsibleRow`,
 *   `CollapsibleColumn`, `FitBox`, and `GONE`-ancestor hierarchies) where every variable-driven
 *   component (including `VISIBLE` children) carries a [ComponentVisibilityOperation]. Drives full
 *   `CoreDocument.paint` frames across visibility and viewport changes and asserts both exact
 *   per-node effective visibilities and idle-frame quiescence (`needsRepaint() == -1`,
 *   `!needsMeasure()`, b/596730091).
 * - `PAINT_VAR_QUIESCENCE` (100 vectors): multi-frame wire documents combining `Column`, `Box`,
 *   `FitBox`, and `CollapsibleRow` with dynamic [CoreText] leaves driven by [TextMerge],
 *   [ColorExpression], and [ComponentVisibilityOperation]. Asserts exact effective visibilities,
 *   measured [CoreText] widths, and strict idle-frame quiescence (`needsRepaint() == -1`,
 *   `!needsMeasure()`, b/597263636).
 */
@RunWith(JUnit4::class)
class CompositionalMeasureIncrementalOracleTest {

    private class OracleCase(val name: String, val spec: String, val expected: String)

    private class TestEnv(optLevel: Int) {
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
                on { isAnimationEnabled() } doReturn false
                on { getMode() } doReturn RemoteContext.ContextMode.PAINT
                on { clock } doReturn RemoteClock.SYSTEM
                on { loadFloat(any(), any()) } doAnswer { Unit }
            }
        val pc: PaintContext =
            mock<PaintContext> {
                on { context } doReturn rc
                on { getDensity() } doReturn 1f
                on { getDensityBehavior() } doReturn CoreDocument.DENSITY_BEHAVIOR_PIXELS
                on { getMeasureVersion() } doReturn LayoutManager.COMPOSITIONAL_MEASURE
                on { isAnimationEnabled() } doReturn false
            }

        init {
            whenever(rc.paintContext).thenReturn(pc)
            rc.mRemoteComposeState = RemoteComposeState()
            rc.mWidth = 1000f
            rc.mHeight = 1000f
            rc.currentTime = 0L
        }
    }

    /** A built node: the component and its width/height modifiers (null for wrap). */
    private class Built(
        val component: LayoutManager,
        val width: WidthModifierOperation,
        val height: HeightModifierOperation,
    )

    private fun exactOrWrap(w: String): Pair<DimensionModifierOperation.Type, Float> =
        if (w == "-") DimensionModifierOperation.Type.WRAP to 0f
        else DimensionModifierOperation.Type.EXACT to w.toFloat()

    private fun buildTree(treeSpec: String): Map<Int, Built> {
        val built = LinkedHashMap<Int, Built>()
        val parents = HashMap<Int, Int>()
        for (nodeSpec in treeSpec.split(";")) {
            val f = nodeSpec.split(",")
            val id = f[0].toInt()
            val parent = f[1].toInt()
            val kind = f[2]
            val (wt, wv) = exactOrWrap(f[3])
            val (ht, hv) = exactOrWrap(f[4])
            val wMod = WidthModifierOperation(wt, wv)
            val hMod = HeightModifierOperation(ht, hv)
            // Component ids are offset by one so that the model's root 0 is not id 0.
            val component: LayoutManager =
                when (kind) {
                    "C" ->
                        ColumnLayout(
                            null,
                            id + 1,
                            -1,
                            0f,
                            0f,
                            0f,
                            0f,
                            ColumnLayout.START,
                            ColumnLayout.TOP,
                            0f,
                        )
                    "B",
                    "L" ->
                        BoxLayout(null, id + 1, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
                    else -> error("Unknown node kind $kind")
                }
            component.mList.add(wMod as Operation)
            component.mList.add(hMod as Operation)
            built[id] = Built(component, wMod, hMod)
            parents[id] = parent
        }
        // Attach children in spec (pre-)order, then inflate bottom-up.
        for ((id, b) in built) {
            if (id == 0) continue
            val parent = built[parents[id]!!]!!.component
            b.component.setParent(parent)
            parent.mList.add(b.component)
        }
        for (id in built.keys.reversed()) {
            built[id]!!.component.inflate()
        }
        return built
    }

    private fun absoluteRect(c: Component): FloatArray {
        var x = 0f
        var y = 0f
        var cur: Component? = c
        while (cur != null && cur !is RootLayoutComponent) {
            x += cur.layoutX
            y += cur.layoutY
            cur = cur.parent
        }
        return floatArrayOf(x, y, c.layoutWidth, c.layoutHeight)
    }

    private fun runSection(optLevel: Int) {
        val cases = section("INCREMENTAL_RELAYOUT", 150)
        for (tc in cases) {
            val env = TestEnv(optLevel)
            val parts = tc.spec.split("|")
            val built = buildTree(parts[0])
            val root = RootLayoutComponent(-1)
            root.setDocument(env.doc)
            val top = built[0]!!.component
            top.setParent(root)
            root.mList.add(top)
            root.layout(env.rc)

            val frames = parts[1].split("/")
            val expectedFrames = tc.expected.split("/")
            for ((frameIndex, frame) in frames.withIndex()) {
                for (edit in frame.split(";")) {
                    val e = edit.split(",")
                    val node = built[e[1].toInt()]!!
                    when (e[0]) {
                        "E" -> {
                            node.width.setValue(e[2].toFloat())
                            node.height.setValue(e[3].toFloat())
                            node.component.invalidateMeasure()
                        }
                        "I" -> node.component.invalidateMeasure()
                        else -> error("Unknown edit ${e[0]}")
                    }
                }
                root.layout(env.rc)
                assertWithMessage("${tc.name} opt=$optLevel frame=$frameIndex quiescent")
                    .that(root.needsMeasure())
                    .isFalse()

                for (rectSpec in expectedFrames[frameIndex].split(";")) {
                    val r = rectSpec.split(",").map { it.toFloat() }
                    val id = r[0].toInt()
                    val actual = absoluteRect(built[id]!!.component)
                    val ctx = "${tc.name} opt=$optLevel frame=$frameIndex node=$id"
                    assertWithMessage("$ctx x").that(actual[0]).isWithin(TOL).of(r[1])
                    assertWithMessage("$ctx y").that(actual[1]).isWithin(TOL).of(r[2])
                    assertWithMessage("$ctx w").that(actual[2]).isWithin(TOL).of(r[3])
                    assertWithMessage("$ctx h").that(actual[3]).isWithin(TOL).of(r[4])
                }
            }
        }
    }

    /** Dynamic partial relayout (caches + layout boundaries) must match the full layout. */
    @Test
    fun leanOracle_incrementalRelayout_150Vectors_partialRelayout() {
        runSection(CoreDocument.OPTIMIZATION_ALL)
    }

    /** Control: with every optimization off, each frame is a full relayout. */
    @Test
    fun leanOracle_incrementalRelayout_150Vectors_fullRelayout() {
        runSection(CoreDocument.OPTIMIZATION_NONE)
    }

    private class FrameWireContext(private var currentMeasureVersion: Int) :
        HeadlessRemoteContext() {
        init {
            mDensity = 1f
            val pc: PaintContext =
                mock<PaintContext> {
                    on { context } doReturn this@FrameWireContext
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
                            val textId = inv.getArgument<Int>(0)
                            val text = getText(textId) ?: ""
                            val bounds = inv.getArgument<FloatArray>(4)
                            bounds[0] = 0f
                            bounds[1] = -10f
                            bounds[2] = text.length * 8f
                            bounds[3] = 2f
                            Unit
                        }
                }
            setPaintContext(pc)
            setTouchVersion(LayoutManager.FIX_TOUCH_EVENT)
        }

        override fun loadText(id: Int, text: String) {
            if (!mRemoteComposeState.containsId(id)) {
                mRemoteComposeState.cacheData(id, text)
            } else {
                mRemoteComposeState.updateData(id, text)
            }
        }

        override fun getText(id: Int): String? = mRemoteComposeState.getFromId(id) as? String

        override fun overrideText(id: Int, text: String) {
            mRemoteComposeState.overrideData(id, text)
        }

        override fun loadColor(id: Int, color: Int) {
            mRemoteComposeState.updateColor(id, color)
        }

        override fun getColor(id: Int): Int = mRemoteComposeState.getColor(id)

        override fun updateOps(): Int = mRemoteComposeState.getOpsToUpdate(this, currentTime)
    }

    private data class FQNode(
        val id: Int,
        val parent: Int,
        val kind: String,
        val mainSize: Float,
        val visVar: Int?,
    )

    private fun parseVis(s: String): Int =
        when (s) {
            "V" -> Component.Visibility.VISIBLE
            "I" -> Component.Visibility.INVISIBLE
            "G" -> Component.Visibility.GONE
            else -> error("Unknown visibility token: $s")
        }

    private fun runFrameQuiescence(measureVersion: Int, verifyEffectiveVis: Boolean) {
        val cases = section("FRAME_QUIESCENCE", 100)
        for (tc in cases) {
            val parts = tc.spec.split("|")
            val family = parts[0]
            val nodes =
                parts[1].split(";").map { raw ->
                    val f = raw.split(",")
                    FQNode(
                        id = f[0].toInt(),
                        parent = f[1].toInt(),
                        kind = f[2],
                        mainSize = f[3].toFloat(),
                        visVar = if (f[4] == "-") null else f[4].toInt(),
                    )
                }
            val childrenByParent = HashMap<Int, MutableList<FQNode>>()
            for (n in nodes) {
                childrenByParent.getOrPut(n.parent) { ArrayList() }.add(n)
            }
            val frames =
                parts[2].split("/").map { raw ->
                    val fp = raw.split("@")
                    val limit = fp[0].toFloat()
                    val assigns =
                        fp[1].split(",").map { pair ->
                            val kv = pair.split("=")
                            kv[0].toInt() to parseVis(kv[1])
                        }
                    limit to assigns
                }
            val expectedFrames =
                tc.expected.split("/").map { raw ->
                    raw.split(",").map { entry ->
                        val kv = entry.split(":")
                        kv[0].toInt() to parseVis(kv[1])
                    }
                }

            val (initW, initH) =
                if (family == "CC") 100 to frames[0].first.toInt()
                else frames[0].first.toInt() to 200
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
                    initW,
                    initH,
                    RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
                    CoreDocument.DENSITY_BEHAVIOR_PIXELS,
                    measureVersion,
                ),
            )
            val wb: WireBuffer = buffer.buffer
            for ((vid, initVis) in frames[0].second) {
                IntegerConstant.apply(wb, vid, initVis)
            }

            fun writeNode(node: FQNode) {
                val kids = childrenByParent[node.id].orEmpty()
                when (node.kind) {
                    "C" -> {
                        ColumnLayout.apply(
                            wb,
                            node.id,
                            -1,
                            ColumnLayout.START,
                            ColumnLayout.TOP,
                            0f,
                        )
                        WidthModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.FILL.ordinal,
                            1f,
                        )
                        HeightModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.FILL.ordinal,
                            1f,
                        )
                    }
                    "B" -> {
                        BoxLayout.apply(wb, node.id, -1, BoxLayout.START, BoxLayout.TOP)
                        if (kids.isNotEmpty()) {
                            WidthModifierOperation.apply(
                                wb,
                                DimensionModifierOperation.Type.FILL.ordinal,
                                1f,
                            )
                            HeightModifierOperation.apply(
                                wb,
                                DimensionModifierOperation.Type.EXACT.ordinal,
                                100f,
                            )
                        } else if (family == "CC") {
                            WidthModifierOperation.apply(
                                wb,
                                DimensionModifierOperation.Type.EXACT.ordinal,
                                40f,
                            )
                            HeightModifierOperation.apply(
                                wb,
                                DimensionModifierOperation.Type.EXACT.ordinal,
                                node.mainSize,
                            )
                        } else {
                            WidthModifierOperation.apply(
                                wb,
                                DimensionModifierOperation.Type.EXACT.ordinal,
                                node.mainSize,
                            )
                            HeightModifierOperation.apply(
                                wb,
                                DimensionModifierOperation.Type.EXACT.ordinal,
                                40f,
                            )
                        }
                    }
                    "CR" -> {
                        CollapsibleRowLayout.apply(
                            wb,
                            node.id,
                            -1,
                            RowLayout.START,
                            RowLayout.TOP,
                            0f,
                        )
                        WidthModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.FILL.ordinal,
                            1f,
                        )
                        HeightModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.EXACT.ordinal,
                            60f,
                        )
                    }
                    "CC" -> {
                        CollapsibleColumnLayout.apply(
                            wb,
                            node.id,
                            -1,
                            ColumnLayout.START,
                            ColumnLayout.TOP,
                            0f,
                        )
                        WidthModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.EXACT.ordinal,
                            60f,
                        )
                        HeightModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.FILL.ordinal,
                            1f,
                        )
                    }
                    "FB" -> {
                        FitBoxLayout.apply(wb, node.id, -1, FitBoxLayout.START, FitBoxLayout.TOP)
                        WidthModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.FILL.ordinal,
                            1f,
                        )
                        HeightModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.EXACT.ordinal,
                            100f,
                        )
                    }
                    else -> error("Unknown FRAME_QUIESCENCE node kind: ${node.kind}")
                }
                if (node.visVar != null) {
                    ComponentVisibilityOperation.apply(wb, node.visVar)
                }
                LayoutComponentContent.apply(wb, -1)
                for (child in kids) {
                    writeNode(child)
                }
                ContainerEnd.apply(wb) // LayoutComponentContent
                ContainerEnd.apply(wb) // node
            }

            RootLayoutComponent.apply(wb, -1)
            for (top in childrenByParent[0].orEmpty()) {
                writeNode(top)
            }
            ContainerEnd.apply(wb) // Root

            val doc = CoreDocument()
            doc.initFromBuffer(buffer)
            val ctx = FrameWireContext(measureVersion)
            ctx.mWidth = initW.toFloat()
            ctx.mHeight = initH.toFloat()
            ctx.isAnimationEnabled = false
            ctx.currentTime = 1000L
            doc.initializeContext(ctx)

            for ((fi, frame) in frames.withIndex()) {
                val (limit, assigns) = frame
                if (family == "CC") {
                    ctx.mWidth = 100f
                    ctx.mHeight = limit
                } else {
                    ctx.mWidth = limit
                    ctx.mHeight = 200f
                }
                for ((vid, vis) in assigns) {
                    ctx.overrideInteger(vid, vis)
                }
                // Settling paints (matching st1, st2 in VTree.paintFrame)
                ctx.currentTime += 16L
                doc.paint(ctx, 0)
                ctx.currentTime += 16L
                doc.paint(ctx, 0)

                // Subsequent idle frames must be strictly quiescent.
                for (idle in 1..3) {
                    ctx.currentTime += 16L
                    doc.paint(ctx, 0)
                    val label = "${tc.name} mv=$measureVersion frame=$fi idle=$idle"
                    assertWithMessage("$label needsRepaint").that(doc.needsRepaint()).isEqualTo(-1)
                    assertWithMessage("$label needsMeasure").that(doc.needsMeasure()).isFalse()
                }

                if (verifyEffectiveVis) {
                    for ((nid, expVis) in expectedFrames[fi]) {
                        val comp = doc.getComponent(nid)!!
                        val label = "${tc.name} mv=$measureVersion frame=$fi node=$nid"
                        when (expVis) {
                            Component.Visibility.VISIBLE ->
                                assertWithMessage("$label visible").that(comp.isVisible).isTrue()
                            Component.Visibility.INVISIBLE ->
                                assertWithMessage("$label invisible")
                                    .that(comp.isInvisible)
                                    .isTrue()
                            Component.Visibility.GONE ->
                                assertWithMessage("$label gone").that(comp.isGone).isTrue()
                        }
                    }
                }
            }
        }
    }

    /**
     * Frame-loop visibility quiescence and exact effective-visibility oracle under MV=5
     * (`COMPOSITIONAL_MEASURE`, b/596730091).
     */
    @Test
    fun leanOracle_frameQuiescence_100Vectors_compositionalMeasure() {
        runFrameQuiescence(
            measureVersion = LayoutManager.COMPOSITIONAL_MEASURE,
            verifyEffectiveVis = true,
        )
    }

    /**
     * Legacy MV=4 (`ENFORCE_CONSTRAINTS`) must also quiesce cleanly without repaint loops on all
     * 100 `FRAME_QUIESCENCE` wire documents.
     */
    @Test
    fun leanOracle_frameQuiescence_100Vectors_legacyMeasureVersion4() {
        runFrameQuiescence(
            measureVersion = LayoutManager.ENFORCE_CONSTRAINTS,
            verifyEffectiveVis = false,
        )
    }

    private data class PVNode(
        val id: Int,
        val parent: Int,
        val kind: String,
        val param: Int,
        val visVar: Int?,
    )

    private data class PVFrame(
        val limit: Float,
        val visAssigns: List<Pair<Int, Int>>,
        val valAssigns: List<Pair<Int, Int>>,
    )

    private fun splitTextForWidth(pxWidth: Int): Pair<String, String> {
        val chars = pxWidth / 8
        val half = chars / 2
        return "a".repeat(half) to "b".repeat(chars - half)
    }

    private fun runPaintVarQuiescence(measureVersion: Int, verifyState: Boolean) {
        val cases = section("PAINT_VAR_QUIESCENCE", 100)
        for (tc in cases) {
            val parts = tc.spec.split("|")
            val nodes =
                parts[1].split(";").map { raw ->
                    val f = raw.split(",")
                    PVNode(
                        id = f[0].toInt(),
                        parent = f[1].toInt(),
                        kind = f[2],
                        param = f[3].toInt(),
                        visVar = if (f[4] == "-") null else f[4].toInt(),
                    )
                }
            val childrenByParent = HashMap<Int, MutableList<PVNode>>()
            for (n in nodes) {
                childrenByParent.getOrPut(n.parent) { ArrayList() }.add(n)
            }
            val frames =
                parts[2].split("/").map { raw ->
                    val fp = raw.split("@")
                    val limit = fp[0].toFloat()
                    val visAssigns =
                        if (fp[1].isEmpty() || fp[1] == "-") emptyList()
                        else
                            fp[1].split(",").map { pair ->
                                val kv = pair.split("=")
                                kv[0].toInt() to parseVis(kv[1])
                            }
                    val valAssigns =
                        if (fp[2].isEmpty() || fp[2] == "-") emptyList()
                        else
                            fp[2].split(",").map { pair ->
                                val kv = pair.split("=")
                                kv[0].toInt() to kv[1].toInt()
                            }
                    PVFrame(limit, visAssigns, valAssigns)
                }
            val expectedFrames =
                tc.expected.split("/").map { raw ->
                    val ep = raw.split("@")
                    val expVis =
                        ep[0].split(",").map { entry ->
                            val kv = entry.split(":")
                            kv[0].toInt() to parseVis(kv[1])
                        }
                    val expWidths =
                        if (ep[1].isEmpty()) emptyList()
                        else
                            ep[1].split(",").map { entry ->
                                val kv = entry.split(":")
                                kv[0].toInt() to if (kv[1] == "-") null else kv[1].toInt()
                            }
                    expVis to expWidths
                }

            val initW = frames[0].limit.toInt()
            val initH = 200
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
                    initW,
                    initH,
                    RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
                    CoreDocument.DENSITY_BEHAVIOR_PIXELS,
                    measureVersion,
                ),
            )
            val wb: WireBuffer = buffer.buffer
            for ((vid, initVis) in frames[0].visAssigns) {
                IntegerConstant.apply(wb, vid, initVis)
            }
            for ((tid, initWidth) in frames[0].valAssigns) {
                val (prefix, suffix) = splitTextForWidth(initWidth)
                TextData.apply(wb, 100 + tid, prefix)
                TextData.apply(wb, 200 + tid, suffix)
                ColorConstant.apply(wb, 300 + tid, 0xFF112233.toInt())
            }

            fun writeNode(node: PVNode) {
                val kids = childrenByParent[node.id].orEmpty()
                when (node.kind) {
                    "C" -> {
                        ColumnLayout.apply(
                            wb,
                            node.id,
                            -1,
                            ColumnLayout.START,
                            ColumnLayout.TOP,
                            0f,
                        )
                        WidthModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.FILL.ordinal,
                            1f,
                        )
                        HeightModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.FILL.ordinal,
                            1f,
                        )
                    }
                    "B" -> {
                        BoxLayout.apply(wb, node.id, -1, BoxLayout.START, BoxLayout.TOP)
                        if (kids.isNotEmpty()) {
                            WidthModifierOperation.apply(
                                wb,
                                DimensionModifierOperation.Type.FILL.ordinal,
                                1f,
                            )
                            HeightModifierOperation.apply(
                                wb,
                                DimensionModifierOperation.Type.EXACT.ordinal,
                                100f,
                            )
                        } else {
                            WidthModifierOperation.apply(
                                wb,
                                DimensionModifierOperation.Type.EXACT.ordinal,
                                node.param.toFloat(),
                            )
                            HeightModifierOperation.apply(
                                wb,
                                DimensionModifierOperation.Type.EXACT.ordinal,
                                40f,
                            )
                        }
                    }
                    "CR" -> {
                        CollapsibleRowLayout.apply(
                            wb,
                            node.id,
                            -1,
                            RowLayout.START,
                            RowLayout.TOP,
                            0f,
                        )
                        WidthModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.FILL.ordinal,
                            1f,
                        )
                        HeightModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.EXACT.ordinal,
                            60f,
                        )
                    }
                    "FB" -> {
                        FitBoxLayout.apply(wb, node.id, -1, FitBoxLayout.START, FitBoxLayout.TOP)
                        WidthModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.FILL.ordinal,
                            1f,
                        )
                        HeightModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.EXACT.ordinal,
                            100f,
                        )
                    }
                    "T" -> {
                        val tid = node.param
                        CoreText.apply(
                            wb,
                            node.id,
                            -1,
                            tid,
                            0xFFFFFFFF.toInt(),
                            400 + tid,
                            11f,
                            -1f,
                            -1f,
                            0,
                            400f,
                            -1,
                            CoreText.TEXT_ALIGN_START,
                            CoreText.OVERFLOW_CLIP,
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
                    }
                    else -> error("Unknown PAINT_VAR_QUIESCENCE node kind: ${node.kind}")
                }
                if (node.visVar != null) {
                    ComponentVisibilityOperation.apply(wb, node.visVar)
                }
                if (node.kind != "T") {
                    LayoutComponentContent.apply(wb, -1)
                    // Emit TextMerge and ColorExpression inside the direct parent of each CoreText
                    // child (matching CarControlsWidget's ComponentData layout).
                    for (child in kids) {
                        if (child.kind == "T") {
                            val tid = child.param
                            TextMerge.apply(wb, tid, 100 + tid, 200 + tid)
                            ColorExpression.apply(
                                wb,
                                400 + tid,
                                1,
                                300 + tid,
                                0xFF445566.toInt(),
                                0f,
                            )
                        }
                    }
                    for (child in kids) {
                        writeNode(child)
                    }
                    ContainerEnd.apply(wb) // LayoutComponentContent
                }
                ContainerEnd.apply(wb) // node
            }

            RootLayoutComponent.apply(wb, -1)
            for (top in childrenByParent[0].orEmpty()) {
                writeNode(top)
            }
            ContainerEnd.apply(wb) // Root

            val doc = CoreDocument()
            doc.initFromBuffer(buffer)
            val ctx = FrameWireContext(measureVersion)
            ctx.mWidth = initW.toFloat()
            ctx.mHeight = initH.toFloat()
            ctx.isAnimationEnabled = false
            ctx.currentTime = 1000L
            doc.initializeContext(ctx)

            for ((fi, frame) in frames.withIndex()) {
                ctx.mWidth = frame.limit
                ctx.mHeight = 200f
                for ((vid, vis) in frame.visAssigns) {
                    ctx.overrideInteger(vid, vis)
                }
                for ((tid, pxWidth) in frame.valAssigns) {
                    val (prefix, suffix) = splitTextForWidth(pxWidth)
                    ctx.overrideText(100 + tid, prefix)
                    ctx.overrideText(200 + tid, suffix)
                }
                // Settling paints (matching st1..st3 in GTree.paintFrameG).
                repeat(3) {
                    ctx.currentTime += 16L
                    doc.paint(ctx, 0)
                }

                // Subsequent idle frames must be strictly quiescent.
                for (idle in 1..3) {
                    ctx.currentTime += 16L
                    doc.paint(ctx, 0)
                    val label = "${tc.name} mv=$measureVersion frame=$fi idle=$idle"
                    assertWithMessage("$label needsRepaint").that(doc.needsRepaint()).isEqualTo(-1)
                    assertWithMessage("$label needsMeasure").that(doc.needsMeasure()).isFalse()
                }

                if (verifyState) {
                    val (expVis, expWidths) = expectedFrames[fi]
                    val visById = expVis.toMap()
                    for ((nid, vis) in expVis) {
                        val comp = doc.getComponent(nid)!!
                        val label = "${tc.name} mv=$measureVersion frame=$fi node=$nid"
                        when (vis) {
                            Component.Visibility.VISIBLE ->
                                assertWithMessage("$label visible").that(comp.isVisible).isTrue()
                            Component.Visibility.INVISIBLE ->
                                assertWithMessage("$label invisible")
                                    .that(comp.isInvisible)
                                    .isTrue()
                            Component.Visibility.GONE ->
                                assertWithMessage("$label gone").that(comp.isGone).isTrue()
                        }
                    }
                    for ((nid, expW) in expWidths) {
                        if (expW != null && visById[nid] != Component.Visibility.GONE) {
                            val comp = doc.getComponent(nid)!!
                            val label = "${tc.name} mv=$measureVersion frame=$fi text=$nid"
                            assertWithMessage("$label layoutWidth")
                                .that(comp.layoutWidth)
                                .isWithin(TOL)
                                .of(expW.toFloat())
                        }
                    }
                }
            }
        }
    }

    /**
     * Post-layout paint-phase `CoreText` / `TextMerge` / `ColorExpression` quiescence and exact
     * visibility/width oracle under MV=5 (`COMPOSITIONAL_MEASURE`, b/597263636).
     */
    @Test
    fun leanOracle_paintVarQuiescence_100Vectors_compositionalMeasure() {
        runPaintVarQuiescence(
            measureVersion = LayoutManager.COMPOSITIONAL_MEASURE,
            verifyState = true,
        )
    }

    /**
     * Legacy MV=4 (`ENFORCE_CONSTRAINTS`) must also quiesce cleanly without repaint loops on all
     * 100 `PAINT_VAR_QUIESCENCE` wire documents.
     */
    @Test
    fun leanOracle_paintVarQuiescence_100Vectors_legacyMeasureVersion4() {
        runPaintVarQuiescence(
            measureVersion = LayoutManager.ENFORCE_CONSTRAINTS,
            verifyState = false,
        )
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
                CompositionalMeasureIncrementalOracleTest::class
                    .java
                    .classLoader
                    ?.getResourceAsStream(ORACLE_RESOURCE)
                    ?: error("Missing test resource: $ORACLE_RESOURCE")
            val result = LinkedHashMap<String, MutableList<OracleCase>>()
            var currentTag: String? = null
            stream.bufferedReader().useLines { lines ->
                for (raw in lines) {
                    val line = raw.trim()
                    if (line.isEmpty() || line.startsWith("//")) continue
                    if (line.startsWith("BEGIN ")) {
                        currentTag = line.split(" ")[1]
                        result[currentTag!!] = ArrayList()
                    } else if (line.startsWith("END ")) {
                        currentTag = null
                    } else {
                        val tag = currentTag ?: error("Oracle line outside BEGIN/END: $line")
                        val cols = line.split(" || ")
                        check(cols.size == 3) { "Malformed oracle vector: $line" }
                        result[tag]!!.add(OracleCase(cols[0], cols[1], cols[2]))
                    }
                }
            }
            return result
        }
    }
}
