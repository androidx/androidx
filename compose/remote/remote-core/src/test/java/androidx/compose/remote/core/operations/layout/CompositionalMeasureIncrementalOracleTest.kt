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
import androidx.compose.remote.core.RemoteComposeState
import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.LayoutManager
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasurePool
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.HeightModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.WidthModifierOperation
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
 * Oracle tests for the dynamic partial relayout protocol of [LayoutManager.COMPOSITIONAL_MEASURE],
 * generated from `RemoteLayout/Incremental.lean` (section `INCREMENTAL_RELAYOUT` of
 * `lean_compositional_oracles.txt`).
 *
 * Each vector is a random nested `Column`/`Box` tree under an exact root, laid out once and then
 * driven through two or three frames of size edits (`E,id,w,h`: set exact width/height and
 * `invalidateMeasure()`) and extra invalidations (`I,id`). After every frame the engine's
 * authoritative layout rectangles (root coordinates) must equal the specification's denotational
 * `layoutFull`, i.e. the incremental pass must be indistinguishable from a full relayout. The Lean
 * generator asserts the same property on its own model of the protocol (`partialPass`), whose laws
 * (`layout()` never clears `mNeedsMeasure`, escalation re-queues processed tight ancestors) were
 * the ones broken in b/594293995.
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
