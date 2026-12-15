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

package androidx.compose.remote.core

import androidx.compose.remote.core.operations.ComponentValue
import androidx.compose.remote.core.operations.FloatConstant
import androidx.compose.remote.core.operations.FloatExpression
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.core.operations.layout.ClickModifierOperation
import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.ContainerEnd
import androidx.compose.remote.core.operations.layout.LayoutComponent
import androidx.compose.remote.core.operations.layout.LayoutComponentContent
import androidx.compose.remote.core.operations.layout.RootLayoutComponent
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
import androidx.compose.remote.core.operations.layout.managers.StateLayout
import androidx.compose.remote.core.operations.layout.measure.MeasurePass
import androidx.compose.remote.core.operations.layout.modifiers.CollapsiblePriorityModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ComponentVisibilityOperation
import androidx.compose.remote.core.operations.layout.modifiers.DimensionConstraintsModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.HeightInModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.HeightModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.OffsetModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.PaddingModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ScrollModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.WidthInModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.WidthModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ZIndexModifierOperation
import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression
import androidx.compose.remote.core.operations.utilities.easing.GeneralEasing
import androidx.compose.remote.core.types.IntegerConstant
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

/**
 * End-to-end wire round-trip, dynamic variable relayout, and IEEE-754 hostile-float adversarial
 * boundary tests for {@link LayoutManager#COMPOSITIONAL_MEASURE}.
 */
@RunWith(JUnit4::class)
class CompositionalMeasureWireAndBoundaryTest {

    private class WireTestContext(
        density: Float = 1f,
        densityBehavior: Int = CoreDocument.DENSITY_BEHAVIOR_PIXELS,
    ) : MacroTest.MockRemoteContext() {
        var currentDensity: Float = density
        var currentDensityBehavior: Int = densityBehavior

        init {
            mDensity = density
            val pc: PaintContext =
                mock<PaintContext> {
                    on { context } doReturn this@WireTestContext
                    on { getDensity() } doAnswer { currentDensity }
                    on { getDensityBehavior() } doAnswer { currentDensityBehavior }
                    on { isAnimationEnabled() } doAnswer { isAnimationEnabled() }
                    on { getMeasureVersion() } doReturn LayoutManager.COMPOSITIONAL_MEASURE
                }
            setPaintContext(pc)
            setTouchVersion(LayoutManager.FIX_TOUCH_EVENT)
        }

        override fun getDensity(): Float = currentDensity

        override fun getDensityBehavior(): Int = currentDensityBehavior

        override fun putObject(id: Int, value: Any) {
            mRemoteComposeState.updateObject(id, value)
        }

        override fun listensTo(id: Int, variableSupport: VariableSupport) {
            mRemoteComposeState.listenToVar(id, variableSupport)
        }

        override fun overrideFloat(id: Int, value: Float) {
            mRemoteComposeState.overrideFloat(id, value)
        }

        override fun updateOps(): Int = mRemoteComposeState.getOpsToUpdate(this, currentTime)
    }

    /**
     * Asserts the idle-frame quiescence invariant (`RemoteLayout/Incremental.lean`, b/596730091):
     * after at most one settling paint, subsequent idle frames with static inputs must report
     * `doc.needsRepaint() == -1` and `doc.needsMeasure() == false`.
     */
    private fun assertQuiescent(label: String, doc: CoreDocument, ctx: WireTestContext) {
        // One settling paint clears mNeedsRepaint latched by any preceding invalidation.
        doc.paint(ctx, 0)
        for (idle in 1..2) {
            doc.paint(ctx, 0)
            assertWithMessage("$label idle#$idle needsRepaint")
                .that(doc.needsRepaint())
                .isEqualTo(-1)
            assertWithMessage("$label idle#$idle needsMeasure").that(doc.needsMeasure()).isFalse()
        }
    }

    private fun newWireBuffer(
        width: Int,
        height: Int,
        densityBehavior: Int = CoreDocument.DENSITY_BEHAVIOR_PIXELS,
    ): RemoteComposeBuffer {
        val buffer = RemoteComposeBuffer()
        val tags =
            shortArrayOf(
                Header.DOC_WIDTH,
                Header.DOC_HEIGHT,
                Header.DOC_PROFILES,
                Header.DOC_DENSITY_BEHAVIOR,
                Header.FEATURE_MEASURE_VERSION,
            )
        val values =
            arrayOf<Any>(
                width,
                height,
                RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
                densityBehavior,
                LayoutManager.COMPOSITIONAL_MEASURE,
            )
        buffer.addHeader(tags, values)
        return buffer
    }

    private fun writeMod(wb: WireBuffer, tok: String) {
        val parts = tok.split(":")
        when (parts[0]) {
            "P" -> {
                val ps = parts[1].split(",").map { it.toFloat() }
                PaddingModifierOperation.apply(wb, ps[0], ps[1], ps[2], ps[3])
            }
            "S" -> {
                val horiz = parts[1] == "H"
                val lo = if (parts[2] == "-") -1f else parts[2].toFloat()
                val hi = if (parts[3] == "-") -1f else parts[3].toFloat()
                val req = parts[4] == "1"
                if (req) {
                    val type =
                        if (horiz) {
                            DimensionConstraintsModifierOperation.REQUIRED_HORIZONTAL_CONSTRAINTS
                        } else {
                            DimensionConstraintsModifierOperation.REQUIRED_VERTICAL_CONSTRAINTS
                        }
                    DimensionConstraintsModifierOperation.apply(wb, type.toByte(), lo, hi)
                } else if (lo >= 0f && hi >= 0f && lo == hi) {
                    if (horiz) {
                        WidthModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.EXACT.ordinal,
                            lo,
                        )
                    } else {
                        HeightModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.EXACT.ordinal,
                            lo,
                        )
                    }
                } else {
                    if (horiz) {
                        WidthInModifierOperation.apply(wb, lo, hi)
                    } else {
                        HeightInModifierOperation.apply(wb, lo, hi)
                    }
                }
            }
            "F" -> {
                val horiz = parts[1] == "H"
                val frac = parts[2].toFloat()
                if (horiz) {
                    WidthModifierOperation.apply(
                        wb,
                        DimensionModifierOperation.Type.FILL.ordinal,
                        frac,
                    )
                } else {
                    HeightModifierOperation.apply(
                        wb,
                        DimensionModifierOperation.Type.FILL.ordinal,
                        frac,
                    )
                }
            }
            "SC" -> {
                val dir = if (parts[1] == "H") 1 else 0
                ScrollModifierOperation.apply(wb, dir, 0f, 0f, 0f)
                ContainerEnd.apply(wb)
            }
            else -> error("Unsupported wire mod token: $tok")
        }
    }

    private fun parseAlign(s: String, horiz: Boolean): Int =
        when (s) {
            "S" -> if (horiz) RowLayout.START else ColumnLayout.TOP
            "C" -> RowLayout.CENTER
            "E" -> if (horiz) RowLayout.END else ColumnLayout.BOTTOM
            else -> error("Unknown align: $s")
        }

    private fun parseArrange(s: String, horiz: Boolean): Pair<Int, Float> =
        when {
            s == "SB" -> RowLayout.SPACE_BETWEEN to 0f
            s == "SE" -> RowLayout.SPACE_EVENLY to 0f
            s == "SA" -> RowLayout.SPACE_AROUND to 0f
            s.startsWith("A:") -> {
                val p = s.split(":")
                parseAlign(p[1], horiz) to p[2].toFloat()
            }
            else -> error("Unknown arrange: $s")
        }

    private fun parseVis(s: String): Int =
        when (s) {
            "V" -> Component.Visibility.VISIBLE
            "I" -> Component.Visibility.INVISIBLE
            "G" -> Component.Visibility.GONE
            else -> error("Unknown vis: $s")
        }

    private fun loadOracleSections(): Map<String, List<Triple<String, String, String>>> {
        val stream =
            javaClass.classLoader?.getResourceAsStream("lean_compositional_oracles.txt")
                ?: error("Missing lean_compositional_oracles.txt")
        val map = LinkedHashMap<String, MutableList<Triple<String, String, String>>>()
        var tag: String? = null
        stream.bufferedReader().useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("//")) continue
                if (line.startsWith("BEGIN ")) {
                    tag = line.split(" ")[1]
                    map[tag!!] = ArrayList()
                } else if (line.startsWith("END ")) {
                    tag = null
                } else if (tag != null) {
                    val c = line.split(" || ")
                    map[tag!!]!!.add(Triple(c[0], c[1], c[2]))
                }
            }
        }
        return map
    }

    @Test
    fun wireRoundTrip_leanOracleVectors_matchIdealSpecAcrossWireDecoding() {
        val sections = loadOracleSections()
        var verified = 0

        // 1. 35 MOD_CHAIN vectors with minW=0, minH=0 through full binary wire round-trip
        val modCases =
            sections["MOD_CHAIN"]!!
                .filter { (_, spec, _) ->
                    val b = spec.split("|")[0].split(",")
                    b[0].toFloat() == 0f && b[2].toFloat() == 0f
                }
                .take(35)
        for ((name, spec, expected) in modCases) {
            val parts = spec.split("|")
            val bounds = parts[0].split(",").map { it.toFloat() }
            val childDims = parts[1].split(",").map { it.toFloat() }
            val modToks = if (parts[2].isEmpty()) emptyList() else parts[2].split(";")

            val buffer = newWireBuffer(bounds[1].toInt(), bounds[3].toInt())
            val wb = buffer.buffer
            RootLayoutComponent.apply(wb, -1)
            BoxLayout.apply(wb, 10, -1, BoxLayout.START, BoxLayout.TOP)
            for (m in modToks) writeMod(wb, m)
            LayoutComponentContent.apply(wb, -1)
            if (childDims[0] > 0f || childDims[1] > 0f) {
                BoxLayout.apply(wb, 20, -1, BoxLayout.START, BoxLayout.TOP)
                WidthModifierOperation.apply(
                    wb,
                    DimensionModifierOperation.Type.EXACT.ordinal,
                    childDims[0],
                )
                HeightModifierOperation.apply(
                    wb,
                    DimensionModifierOperation.Type.EXACT.ordinal,
                    childDims[1],
                )
                LayoutComponentContent.apply(wb, -1)
                ContainerEnd.apply(wb)
                ContainerEnd.apply(wb)
            }
            ContainerEnd.apply(wb) // content
            ContainerEnd.apply(wb) // box 10
            ContainerEnd.apply(wb) // root

            val doc = CoreDocument()
            doc.initFromBuffer(buffer)
            val ctx = WireTestContext()
            doc.initializeContext(ctx)
            ctx.isAnimationEnabled = false
            doc.measure(ctx, 0f, bounds[1], 0f, bounds[3])
            doc.paint(ctx, 0)
            assertQuiescent("wire $name", doc, ctx)

            val box = doc.getComponent(10) as LayoutComponent
            val exp = expected.split(",").map { it.toFloat() }
            assertWithMessage("wire $name w").that(box.width).isWithin(TOL).of(exp[0])
            assertWithMessage("wire $name h").that(box.height).isWithin(TOL).of(exp[1])
            assertWithMessage("wire $name contentW")
                .that(box.componentModifiers.layoutContentWidth)
                .isWithin(TOL)
                .of(exp[2])
            assertWithMessage("wire $name contentH")
                .that(box.componentModifiers.layoutContentHeight)
                .isWithin(TOL)
                .of(exp[3])
            assertWithMessage("wire $name originX")
                .that(box.componentModifiers.layoutContentOriginX)
                .isWithin(TOL)
                .of(exp[4])
            assertWithMessage("wire $name originY")
                .that(box.componentModifiers.layoutContentOriginY)
                .isWithin(TOL)
                .of(exp[5])
            verified++
        }

        // 2. 20 LINEAR (Row/Column) vectors with finite bounds, min=0, no custom alignBy
        val linearCases =
            sections["LINEAR"]!!
                .filter { (_, spec, _) ->
                    val p = spec.split("|")
                    val b = p[1].split(",")
                    val noAlignBy = p[4].split(";").all { it.split(",")[4] == "-" }
                    b[0] == "0" && b[1] != "-" && b[2] == "0" && b[3] != "-" && noAlignBy
                }
                .take(20)
        for ((name, spec, expected) in linearCases) {
            val parts = spec.split("|")
            val horiz = parts[0] == "H"
            val b = parts[1].split(",").map { it.toFloat() }
            val (mainPos, spacedBy) = parseArrange(parts[2], horiz)
            val crossPos = parseAlign(parts[3], !horiz)
            val items = parts[4].split(";")

            val buffer = newWireBuffer(b[1].toInt(), b[3].toInt())
            val wb = buffer.buffer
            // Emit integer constants for every child's visibility id (600 + childId), including
            // VISIBLE children so ComponentVisibilityOperation runs on every frame.
            val visVars = HashMap<Int, Int>()
            for (it in items) {
                val f = it.split(",")
                val id = f[0].toInt()
                val vis = parseVis(f[5])
                val varId = 600 + id
                IntegerConstant.apply(wb, varId, vis)
                visVars[id] = varId
            }
            RootLayoutComponent.apply(wb, -1)
            if (horiz) {
                RowLayout.apply(wb, 10, -1, mainPos, crossPos, spacedBy)
            } else {
                ColumnLayout.apply(wb, 10, -1, crossPos, mainPos, spacedBy)
            }
            LayoutComponentContent.apply(wb, -1)
            for (it in items) {
                val f = it.split(",")
                val id = f[0].toInt()
                val iw = f[1].toFloat()
                val ih = f[2].toFloat()
                val wt = if (f[3] == "-") null else f[3].toFloat()
                BoxLayout.apply(wb, 100 + id, -1, BoxLayout.START, BoxLayout.TOP)
                if (horiz) {
                    if (wt != null) {
                        WidthModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.WEIGHT.ordinal,
                            wt,
                        )
                    } else {
                        WidthModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.EXACT.ordinal,
                            iw,
                        )
                    }
                    HeightModifierOperation.apply(
                        wb,
                        DimensionModifierOperation.Type.EXACT.ordinal,
                        ih,
                    )
                } else {
                    WidthModifierOperation.apply(
                        wb,
                        DimensionModifierOperation.Type.EXACT.ordinal,
                        iw,
                    )
                    if (wt != null) {
                        HeightModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.WEIGHT.ordinal,
                            wt,
                        )
                    } else {
                        HeightModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.EXACT.ordinal,
                            ih,
                        )
                    }
                }
                visVars[id]?.let { ComponentVisibilityOperation.apply(wb, it) }
                LayoutComponentContent.apply(wb, -1)
                ContainerEnd.apply(wb)
                ContainerEnd.apply(wb)
            }
            ContainerEnd.apply(wb)
            ContainerEnd.apply(wb)
            ContainerEnd.apply(wb)

            val doc = CoreDocument()
            doc.initFromBuffer(buffer)
            val ctx = WireTestContext()
            doc.initializeContext(ctx)
            ctx.isAnimationEnabled = false
            doc.applyDataOperations(ctx)
            doc.measure(ctx, 0f, b[1], 0f, b[3])
            doc.paint(ctx, 0)
            assertQuiescent("wire $name", doc, ctx)

            val container = doc.getComponent(10)!!
            val expParts = expected.split("|")
            val expSize = expParts[0].split(",").map { it.toFloat() }
            assertWithMessage("wire $name w").that(container.width).isWithin(TOL).of(expSize[0])
            assertWithMessage("wire $name h").that(container.height).isWithin(TOL).of(expSize[1])

            val expById = HashMap<Int, List<String>>()
            if (expParts[1].isNotEmpty()) {
                for (entry in expParts[1].split(";")) {
                    val ec = entry.split(":")
                    expById[ec[0].toInt()] = ec[1].split(",")
                }
            }
            for (it in items) {
                val id = it.split(",")[0].toInt()
                val ch = doc.getComponent(100 + id)!!
                val ef = expById[id]
                if (ef == null) {
                    assertWithMessage("wire $name ch#$id gone").that(ch.isGone).isTrue()
                } else {
                    assertWithMessage("wire $name ch#$id x")
                        .that(ch.x)
                        .isWithin(TOL)
                        .of(ef[0].toFloat())
                    assertWithMessage("wire $name ch#$id y")
                        .that(ch.y)
                        .isWithin(TOL)
                        .of(ef[1].toFloat())
                    assertWithMessage("wire $name ch#$id w")
                        .that(ch.width)
                        .isWithin(TOL)
                        .of(ef[2].toFloat())
                    assertWithMessage("wire $name ch#$id h")
                        .that(ch.height)
                        .isWithin(TOL)
                        .of(ef[3].toFloat())
                }
            }
            verified++
        }

        // 3. 27 BOX vectors + 25 FLOW vectors with minW=0, minH=0 through full binary wire
        val boxCases =
            sections["BOX"]!!
                .filter { (_, spec, _) ->
                    val b = spec.split("|")[0].split(",")
                    b[0] == "0" && b[2] == "0"
                }
                .take(27)
        for ((name, spec, expected) in boxCases) {
            val parts = spec.split("|")
            val b = parts[0].split(",").map { it.toFloat() }
            val ap = parts[1].split(",")
            val hAlign = parseAlign(ap[0], true)
            val vAlign = parseAlign(ap[1], false)
            val items = parts[2].split(";")

            val buffer = newWireBuffer(b[1].toInt(), b[3].toInt())
            val wb = buffer.buffer
            val visVars = HashMap<Int, Int>()
            for (it in items) {
                val f = it.split(",")
                val id = f[0].toInt()
                val vis = parseVis(f[5])
                val varId = 600 + id
                IntegerConstant.apply(wb, varId, vis)
                visVars[id] = varId
            }
            RootLayoutComponent.apply(wb, -1)
            BoxLayout.apply(wb, 10, -1, hAlign, vAlign)
            LayoutComponentContent.apply(wb, -1)
            for (it in items) {
                val f = it.split(",")
                val id = f[0].toInt()
                val iw = f[1].toFloat()
                val ih = f[2].toFloat()
                val fw = if (f[3] == "-") null else f[3].toFloat()
                val fh = if (f[4] == "-") null else f[4].toFloat()
                BoxLayout.apply(wb, 100 + id, -1, BoxLayout.START, BoxLayout.TOP)
                if (fw != null) {
                    WidthModifierOperation.apply(
                        wb,
                        DimensionModifierOperation.Type.FILL.ordinal,
                        fw,
                    )
                } else {
                    WidthModifierOperation.apply(
                        wb,
                        DimensionModifierOperation.Type.EXACT.ordinal,
                        iw,
                    )
                }
                if (fh != null) {
                    HeightModifierOperation.apply(
                        wb,
                        DimensionModifierOperation.Type.FILL.ordinal,
                        fh,
                    )
                } else {
                    HeightModifierOperation.apply(
                        wb,
                        DimensionModifierOperation.Type.EXACT.ordinal,
                        ih,
                    )
                }
                visVars[id]?.let { ComponentVisibilityOperation.apply(wb, it) }
                LayoutComponentContent.apply(wb, -1)
                ContainerEnd.apply(wb)
                ContainerEnd.apply(wb)
            }
            ContainerEnd.apply(wb)
            ContainerEnd.apply(wb)
            ContainerEnd.apply(wb)

            val doc = CoreDocument()
            doc.initFromBuffer(buffer)
            val ctx = WireTestContext()
            doc.initializeContext(ctx)
            ctx.isAnimationEnabled = false
            doc.applyDataOperations(ctx)
            doc.measure(ctx, 0f, b[1], 0f, b[3])
            doc.paint(ctx, 0)
            assertQuiescent("wire $name", doc, ctx)

            val container = doc.getComponent(10)!!
            val expParts = expected.split("|")
            val expSize = expParts[0].split(",").map { it.toFloat() }
            assertWithMessage("wire $name w").that(container.width).isWithin(TOL).of(expSize[0])
            assertWithMessage("wire $name h").that(container.height).isWithin(TOL).of(expSize[1])
            val expById = HashMap<Int, List<String>>()
            if (expParts[1].isNotEmpty()) {
                for (entry in expParts[1].split(";")) {
                    val ec = entry.split(":")
                    expById[ec[0].toInt()] = ec[1].split(",")
                }
            }
            for (it in items) {
                val id = it.split(",")[0].toInt()
                val ch = doc.getComponent(100 + id)!!
                val ef = expById[id]
                if (ef == null) {
                    assertWithMessage("wire $name ch#$id gone").that(ch.isGone).isTrue()
                } else {
                    assertWithMessage("wire $name ch#$id x")
                        .that(ch.x)
                        .isWithin(TOL)
                        .of(ef[0].toFloat())
                    assertWithMessage("wire $name ch#$id y")
                        .that(ch.y)
                        .isWithin(TOL)
                        .of(ef[1].toFloat())
                    assertWithMessage("wire $name ch#$id w")
                        .that(ch.width)
                        .isWithin(TOL)
                        .of(ef[2].toFloat())
                    assertWithMessage("wire $name ch#$id h")
                        .that(ch.height)
                        .isWithin(TOL)
                        .of(ef[3].toFloat())
                }
            }
            verified++
        }

        val flowCases =
            sections["FLOW"]!!
                .filter { (_, spec, _) ->
                    val b = spec.split("|")[0].split(",")
                    b[0] == "0" && b[2] == "0"
                }
                .take(25)
        for ((name, spec, expected) in flowCases) {
            val parts = spec.split("|")
            val b = parts[0].split(",").map { it.toFloat() }
            val (hPos, spacedBy) = parseArrange(parts[1], true)
            val vPos = parseAlign(parts[2], false)
            val limits = parts[3].split(",").map { it.toInt() }
            val items = parts[4].split(";")

            val buffer = newWireBuffer(b[1].toInt(), b[3].toInt())
            val wb = buffer.buffer
            val visVars = HashMap<Int, Int>()
            for (it in items) {
                val f = it.split(",")
                val id = f[0].toInt()
                val vis = parseVis(f[5])
                val varId = 600 + id
                IntegerConstant.apply(wb, varId, vis)
                visVars[id] = varId
            }
            RootLayoutComponent.apply(wb, -1)
            FlowLayout.apply(wb, 10, -1, hPos, vPos, spacedBy, limits[0], limits[1])
            LayoutComponentContent.apply(wb, -1)
            for (it in items) {
                val f = it.split(",")
                val id = f[0].toInt()
                val iw = f[1].toFloat()
                val ih = f[2].toFloat()
                val wt = if (f[3] == "-") null else f[3].toFloat()
                val minW = if (f[4] == "-") null else f[4].toFloat()
                BoxLayout.apply(wb, 100 + id, -1, BoxLayout.START, BoxLayout.TOP)
                if (wt != null) {
                    WidthModifierOperation.apply(
                        wb,
                        DimensionModifierOperation.Type.WEIGHT.ordinal,
                        wt,
                    )
                    if (minW != null) {
                        WidthInModifierOperation.apply(wb, minW, -1f)
                    }
                } else {
                    WidthModifierOperation.apply(
                        wb,
                        DimensionModifierOperation.Type.EXACT.ordinal,
                        iw,
                    )
                }
                HeightModifierOperation.apply(
                    wb,
                    DimensionModifierOperation.Type.EXACT.ordinal,
                    ih,
                )
                visVars[id]?.let { ComponentVisibilityOperation.apply(wb, it) }
                LayoutComponentContent.apply(wb, -1)
                ContainerEnd.apply(wb)
                ContainerEnd.apply(wb)
            }
            ContainerEnd.apply(wb)
            ContainerEnd.apply(wb)
            ContainerEnd.apply(wb)

            val doc = CoreDocument()
            doc.initFromBuffer(buffer)
            val ctx = WireTestContext()
            doc.initializeContext(ctx)
            ctx.isAnimationEnabled = false
            doc.applyDataOperations(ctx)
            doc.measure(ctx, 0f, b[1], 0f, b[3])
            doc.paint(ctx, 0)
            assertQuiescent("wire $name", doc, ctx)

            val container = doc.getComponent(10)!!
            val expParts = expected.split("|")
            val expSize = expParts[0].split(",").map { it.toFloat() }
            assertWithMessage("wire $name w").that(container.width).isWithin(TOL).of(expSize[0])
            assertWithMessage("wire $name h").that(container.height).isWithin(TOL).of(expSize[1])
            val expById = HashMap<Int, List<String>>()
            if (expParts[1].isNotEmpty()) {
                for (entry in expParts[1].split(";")) {
                    val ec = entry.split(":")
                    expById[ec[0].toInt()] = ec[1].split(",")
                }
            }
            for (it in items) {
                val id = it.split(",")[0].toInt()
                val ch = doc.getComponent(100 + id)!!
                val ef = expById[id]
                if (ef == null) {
                    assertWithMessage("wire $name ch#$id gone").that(ch.isGone).isTrue()
                } else {
                    assertWithMessage("wire $name ch#$id x")
                        .that(ch.x)
                        .isWithin(TOL)
                        .of(ef[0].toFloat())
                    assertWithMessage("wire $name ch#$id y")
                        .that(ch.y)
                        .isWithin(TOL)
                        .of(ef[1].toFloat())
                    assertWithMessage("wire $name ch#$id w")
                        .that(ch.width)
                        .isWithin(TOL)
                        .of(ef[2].toFloat())
                    assertWithMessage("wire $name ch#$id h")
                        .that(ch.height)
                        .isWithin(TOL)
                        .of(ef[3].toFloat())
                }
            }
            verified++
        }

        // 4. 30 COLLAPSIBLE_FITBOX vectors (15 Collapsible + 15 FitBox) with explicit
        // ComponentVisibilityOperation on every child AND the container itself, asserting both
        // Lean selection visibility and idle-frame quiescence (b/596730091).
        val cfbAll = sections["COLLAPSIBLE_FITBOX"]!!
        val cfbCases =
            cfbAll.filter { it.second.startsWith("C|") }.take(15) +
                cfbAll.filter { it.second.startsWith("F|") }.take(15)
        for ((name, spec, expected) in cfbCases) {
            val parts = spec.split("|")
            val expParts = expected.split("|")
            val expSelfHidden = expParts[0] == "1"
            if (parts[0] == "C") {
                val horiz = parts[1] == "H"
                val limit = parts[2].toFloat()
                val sp = parts[3].toFloat()
                val items = parts[4].split(";")
                val maxW = if (horiz) limit else 1000f
                val maxH = if (horiz) 1000f else limit

                val buffer = newWireBuffer(maxW.toInt(), maxH.toInt())
                val wb = buffer.buffer
                val containerVisVar = 599
                IntegerConstant.apply(wb, containerVisVar, Component.Visibility.VISIBLE)
                val visVars = HashMap<Int, Int>()
                for (it in items) {
                    val f = it.split(",")
                    val id = f[0].toInt()
                    val vis = parseVis(f[4])
                    val varId = 600 + id
                    IntegerConstant.apply(wb, varId, vis)
                    visVars[id] = varId
                }
                RootLayoutComponent.apply(wb, -1)
                if (horiz) {
                    CollapsibleRowLayout.apply(wb, 10, -1, RowLayout.START, RowLayout.TOP, sp)
                } else {
                    CollapsibleColumnLayout.apply(
                        wb,
                        10,
                        -1,
                        ColumnLayout.START,
                        ColumnLayout.TOP,
                        sp,
                    )
                }
                ComponentVisibilityOperation.apply(wb, containerVisVar)
                LayoutComponentContent.apply(wb, -1)
                for (it in items) {
                    val f = it.split(",")
                    val id = f[0].toInt()
                    val iw = f[1].toFloat()
                    val ih = f[2].toFloat()
                    val pr = if (f[3] == "-") null else f[3].toFloat()
                    val wt = if (f[5] == "-") null else f[5].toFloat()
                    val minMain = if (f[6] == "-") null else f[6].toFloat()
                    BoxLayout.apply(wb, 100 + id, -1, BoxLayout.START, BoxLayout.TOP)
                    if (horiz) {
                        if (wt != null) {
                            WidthModifierOperation.apply(
                                wb,
                                DimensionModifierOperation.Type.WEIGHT.ordinal,
                                wt,
                            )
                            if (minMain != null) {
                                WidthInModifierOperation.apply(wb, minMain, -1f)
                            }
                        } else {
                            WidthModifierOperation.apply(
                                wb,
                                DimensionModifierOperation.Type.EXACT.ordinal,
                                iw,
                            )
                        }
                        HeightModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.EXACT.ordinal,
                            ih,
                        )
                    } else {
                        WidthModifierOperation.apply(
                            wb,
                            DimensionModifierOperation.Type.EXACT.ordinal,
                            iw,
                        )
                        if (wt != null) {
                            HeightModifierOperation.apply(
                                wb,
                                DimensionModifierOperation.Type.WEIGHT.ordinal,
                                wt,
                            )
                            if (minMain != null) {
                                HeightInModifierOperation.apply(wb, minMain, -1f)
                            }
                        } else {
                            HeightModifierOperation.apply(
                                wb,
                                DimensionModifierOperation.Type.EXACT.ordinal,
                                ih,
                            )
                        }
                    }
                    if (pr != null) {
                        CollapsiblePriorityModifierOperation.apply(
                            wb,
                            if (horiz) CollapsiblePriority.HORIZONTAL
                            else CollapsiblePriority.VERTICAL,
                            pr,
                        )
                    }
                    ComponentVisibilityOperation.apply(wb, visVars[id]!!)
                    LayoutComponentContent.apply(wb, -1)
                    ContainerEnd.apply(wb)
                    ContainerEnd.apply(wb)
                }
                ContainerEnd.apply(wb)
                ContainerEnd.apply(wb)
                ContainerEnd.apply(wb)

                val doc = CoreDocument()
                doc.initFromBuffer(buffer)
                val ctx = WireTestContext()
                ctx.mWidth = maxW
                ctx.mHeight = maxH
                doc.initializeContext(ctx)
                ctx.isAnimationEnabled = false
                doc.applyDataOperations(ctx)
                doc.measure(ctx, 0f, maxW, 0f, maxH)
                doc.paint(ctx, 0)
                assertQuiescent("wire $name", doc, ctx)

                val container = doc.getComponent(10)!!
                assertWithMessage("wire $name selfGone")
                    .that(container.isGone)
                    .isEqualTo(expSelfHidden)
                val expVisList = expParts[1].split(";")
                for (i in items.indices) {
                    val id = items[i].split(",")[0].toInt()
                    val ch = doc.getComponent(100 + id)!!
                    val ev = parseVis(expVisList[i].split(":")[1])
                    when (ev) {
                        Component.Visibility.GONE ->
                            assertWithMessage("wire $name ch#$id gone").that(ch.isGone).isTrue()
                        Component.Visibility.INVISIBLE ->
                            assertWithMessage("wire $name ch#$id invisible")
                                .that(ch.isInvisible)
                                .isTrue()
                        Component.Visibility.VISIBLE ->
                            assertWithMessage("wire $name ch#$id visible")
                                .that(ch.isVisible)
                                .isTrue()
                    }
                }
            } else {
                val b = parts[1].split(",").map { it.toFloat() }
                val items = parts[2].split(";")
                val buffer = newWireBuffer(b[0].toInt(), b[1].toInt())
                val wb = buffer.buffer
                val containerVisVar = 599
                IntegerConstant.apply(wb, containerVisVar, Component.Visibility.VISIBLE)
                val visVars = HashMap<Int, Int>()
                for (it in items) {
                    val f = it.split(",")
                    val id = f[0].toInt()
                    val vis = parseVis(f[3])
                    val varId = 600 + id
                    IntegerConstant.apply(wb, varId, vis)
                    visVars[id] = varId
                }
                RootLayoutComponent.apply(wb, -1)
                FitBoxLayout.apply(wb, 10, -1, FitBoxLayout.START, FitBoxLayout.TOP)
                ComponentVisibilityOperation.apply(wb, containerVisVar)
                LayoutComponentContent.apply(wb, -1)
                for (it in items) {
                    val f = it.split(",")
                    val id = f[0].toInt()
                    val iw = f[1].toFloat()
                    val ih = f[2].toFloat()
                    BoxLayout.apply(wb, 100 + id, -1, BoxLayout.START, BoxLayout.TOP)
                    WidthModifierOperation.apply(
                        wb,
                        DimensionModifierOperation.Type.EXACT.ordinal,
                        iw,
                    )
                    HeightModifierOperation.apply(
                        wb,
                        DimensionModifierOperation.Type.EXACT.ordinal,
                        ih,
                    )
                    ComponentVisibilityOperation.apply(wb, visVars[id]!!)
                    LayoutComponentContent.apply(wb, -1)
                    ContainerEnd.apply(wb)
                    ContainerEnd.apply(wb)
                }
                ContainerEnd.apply(wb)
                ContainerEnd.apply(wb)
                ContainerEnd.apply(wb)

                val doc = CoreDocument()
                doc.initFromBuffer(buffer)
                val ctx = WireTestContext()
                ctx.mWidth = b[0]
                ctx.mHeight = b[1]
                doc.initializeContext(ctx)
                ctx.isAnimationEnabled = false
                doc.applyDataOperations(ctx)
                doc.measure(ctx, 0f, b[0], 0f, b[1])
                doc.paint(ctx, 0)
                assertQuiescent("wire $name", doc, ctx)

                val fitBox = doc.getComponent(10)!!
                assertWithMessage("wire $name selfGone")
                    .that(fitBox.isGone)
                    .isEqualTo(expSelfHidden)
                val selId = if (expParts[1] == "-") null else expParts[1].toInt()
                for (it in items) {
                    val id = it.split(",")[0].toInt()
                    val ch = doc.getComponent(100 + id)!!
                    if (id == selId) {
                        assertWithMessage("wire $name sel#$id not gone").that(ch.isGone).isFalse()
                    } else {
                        assertWithMessage("wire $name unsel#$id gone").that(ch.isGone).isTrue()
                    }
                }
            }
            verified++
        }

        assertWithMessage("Wire round-trip Lean oracle count").that(verified).isAtLeast(130)
    }

    @Test
    fun wireRoundTrip_dynamicVariablesPaddingWidthOffsetDensityAndZIndex_updateAcrossFrames() {
        val padVar = 401
        val widthVar = 402
        val offXVar = 403
        val z1Var = 404
        val z2Var = 405

        val buffer = newWireBuffer(600, 400, CoreDocument.DENSITY_BEHAVIOR_DP)
        val wb = buffer.buffer

        RootLayoutComponent.apply(wb, -1)
        BoxLayout.apply(wb, 10, -1, BoxLayout.START, BoxLayout.TOP)
        LayoutComponentContent.apply(wb, -1)

        // Child 20: dynamic padding + offset + clickable + width + z1
        BoxLayout.apply(wb, 20, -1, BoxLayout.START, BoxLayout.TOP)
        PaddingModifierOperation.apply(
            wb,
            Utils.asNan(padVar),
            0f,
            Utils.asNan(padVar),
            0f,
        )
        OffsetModifierOperation.apply(wb, Utils.asNan(offXVar), 0f)
        ClickModifierOperation.apply(wb)
        ContainerEnd.apply(wb)
        WidthModifierOperation.apply(
            wb,
            DimensionModifierOperation.Type.EXACT.ordinal,
            Utils.asNan(widthVar),
        )
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 40f)
        ZIndexModifierOperation.apply(wb, Utils.asNan(z1Var))
        LayoutComponentContent.apply(wb, -1)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)

        // Child 30: overlapping sibling with dynamic z2
        BoxLayout.apply(wb, 30, -1, BoxLayout.START, BoxLayout.TOP)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 100f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 40f)
        ZIndexModifierOperation.apply(wb, Utils.asNan(z2Var))
        LayoutComponentContent.apply(wb, -1)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)

        ContainerEnd.apply(wb) // root box content
        ContainerEnd.apply(wb) // root box 10
        ContainerEnd.apply(wb) // root

        val doc = CoreDocument()
        doc.initFromBuffer(buffer)
        val ctx = WireTestContext(density = 1f, densityBehavior = CoreDocument.DENSITY_BEHAVIOR_DP)
        doc.initializeContext(ctx)
        ctx.isAnimationEnabled = false
        ctx.loadFloat(padVar, 10f)
        ctx.loadFloat(widthVar, 60f)
        ctx.loadFloat(offXVar, 12f)
        ctx.loadFloat(z1Var, 1f)
        ctx.loadFloat(z2Var, 5f)
        doc.applyDataOperations(ctx)
        doc.measure(ctx, 0f, 600f, 0f, 400f)
        doc.paint(ctx, 0)
        assertQuiescent("dynVars frame1", doc, ctx)

        val c20 = doc.getComponent(20) as LayoutComponent
        val c30 = doc.getComponent(30) as LayoutComponent
        // Frame 1 (density=1): w = 10 + 60 + 10 = 80; hit rect x in [10 + 12, 10 + 12 + 60) = [22,
        // 82)
        assertThat(c20.width).isWithin(TOL).of(80f)
        assertThat(c20.height).isWithin(TOL).of(40f)
        assertThat(c20.componentModifiers.containsInteractiveFrame(ctx, 25f, 20f)).isTrue()
        assertThat(c20.componentModifiers.containsInteractiveFrame(ctx, 15f, 20f)).isFalse()
        assertThat(c20.zIndex).isWithin(TOL).of(1f)
        assertThat(c30.zIndex).isWithin(TOL).of(5f)

        // Frame 2: mutate host float variables AND density = 2f (first paint updates dirty
        // listeners & invalidates measure; second paint re-layouts with the updated DP values)
        ctx.currentDensity = 2f
        ctx.loadFloat(padVar, 20f)
        ctx.loadFloat(widthVar, 80f)
        ctx.loadFloat(offXVar, 25f)
        ctx.loadFloat(z1Var, 10f)
        ctx.loadFloat(z2Var, 2f)
        doc.paint(ctx, 0)
        doc.paint(ctx, 0)

        // Frame 2 (density=2): pad=40, w=160 -> outer w = 40+160+40 = 240, h = 80
        // Live hit rect x in [40 + 50, 40 + 50 + 160) = [90, 250)
        assertThat(c20.width).isWithin(TOL).of(240f)
        assertThat(c20.height).isWithin(TOL).of(80f)
        assertThat(c20.componentModifiers.containsInteractiveFrame(ctx, 85f, 40f)).isFalse()
        assertThat(c20.componentModifiers.containsInteractiveFrame(ctx, 95f, 40f)).isTrue()
        assertThat(c20.componentModifiers.containsInteractiveFrame(ctx, 245f, 40f)).isTrue()
        assertThat(c20.zIndex).isWithin(TOL).of(10f)
        assertThat(c30.zIndex).isWithin(TOL).of(2f)
        assertQuiescent("dynVars frame2", doc, ctx)
    }

    @Test
    fun wireRoundTrip_stateLayoutClampsOutOfBoundsIndicesAndSwitchesStates() {
        val stateVarId = 550
        val buffer = newWireBuffer(400, 300)
        val wb = buffer.buffer

        RootLayoutComponent.apply(wb, -1)
        StateLayout.apply(wb, 10, -1, BoxLayout.START, BoxLayout.TOP, stateVarId)
        LayoutComponentContent.apply(wb, -1)
        val stateSizes = arrayOf(40f to 20f, 80f to 50f, 120f to 90f)
        for ((idx, wh) in stateSizes.withIndex()) {
            BoxLayout.apply(wb, 20 + idx, -1, BoxLayout.START, BoxLayout.TOP)
            WidthModifierOperation.apply(
                wb,
                DimensionModifierOperation.Type.EXACT.ordinal,
                wh.first,
            )
            HeightModifierOperation.apply(
                wb,
                DimensionModifierOperation.Type.EXACT.ordinal,
                wh.second,
            )
            LayoutComponentContent.apply(wb, -1)
            ContainerEnd.apply(wb)
            ContainerEnd.apply(wb)
        }
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)

        val doc = CoreDocument()
        doc.initFromBuffer(buffer)
        val ctx = WireTestContext()
        doc.initializeContext(ctx)
        ctx.isAnimationEnabled = false
        ctx.loadInteger(stateVarId, -5)
        doc.applyDataOperations(ctx)

        // Negative out-of-bounds (-5) clamps safely to state 0 (40x20) without crashing
        doc.measure(ctx, 0f, 400f, 0f, 300f)
        doc.paint(ctx, 0)
        val stateLayout = doc.getComponent(10) as StateLayout
        assertThat(stateLayout.width).isWithin(TOL).of(40f)
        assertThat(stateLayout.height).isWithin(TOL).of(20f)

        // Valid state 1 (80x50): first paint detects index change & invalidates, second re-layouts
        ctx.loadInteger(stateVarId, 1)
        doc.paint(ctx, 0)
        doc.paint(ctx, 0)
        assertThat(stateLayout.width).isWithin(TOL).of(80f)
        assertThat(stateLayout.height).isWithin(TOL).of(50f)

        // Valid state 2 (120x90)
        ctx.loadInteger(stateVarId, 2)
        doc.paint(ctx, 0)
        doc.paint(ctx, 0)
        assertThat(stateLayout.width).isWithin(TOL).of(120f)
        assertThat(stateLayout.height).isWithin(TOL).of(90f)

        // High out-of-bounds (99) falls back safely to state 0 (40x20, matching
        // normalizeLayoutIndex)
        ctx.loadInteger(stateVarId, 99)
        doc.paint(ctx, 0)
        doc.paint(ctx, 0)
        assertThat(stateLayout.width).isWithin(TOL).of(40f)
        assertThat(stateLayout.height).isWithin(TOL).of(20f)
        assertQuiescent("stateLayout", doc, ctx)
    }

    @Test
    fun hostileFloatBoundaries_nanInfinityAndNegativeInputs_neverCrashOrPropagateNaN() {
        val ctx = WireTestContext()
        val doc = CoreDocument().apply { setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE) }
        ctx.mDocument = doc
        val pc = ctx.paintContext!!

        fun makeHostileChild(id: Int, w: Float, h: Float, wt: Float? = null): BoxLayout {
            val box = BoxLayout(null, id, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
            box.mList.add(PaddingModifierOperation(-10f, Float.NaN, Float.POSITIVE_INFINITY, -5f))
            if (wt != null) {
                box.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.WEIGHT, wt))
                box.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.WEIGHT, wt))
            } else {
                box.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, w))
                box.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, h))
            }
            box.mList.add(WidthInModifierOperation(Float.NaN, -20f))
            box.mList.add(HeightInModifierOperation(100f, 10f))
            box.mList.add(
                DimensionConstraintsModifierOperation(
                    DimensionConstraintsModifierOperation.REQUIRED_HORIZONTAL_CONSTRAINTS,
                    Float.NaN,
                    Float.POSITIVE_INFINITY,
                )
            )
            box.mList.add(OffsetModifierOperation(Float.NaN, Float.NEGATIVE_INFINITY))
            box.inflate()
            return box
        }

        val managers: List<LayoutManager> =
            listOf(
                BoxLayout(null, 1, -1, 0f, 0f, 0f, 0f, BoxLayout.CENTER, BoxLayout.CENTER),
                RowLayout(
                    null,
                    2,
                    -1,
                    0f,
                    0f,
                    0f,
                    0f,
                    RowLayout.SPACE_BETWEEN,
                    RowLayout.CENTER,
                    -8f,
                ),
                ColumnLayout(
                    null,
                    3,
                    -1,
                    0f,
                    0f,
                    0f,
                    0f,
                    ColumnLayout.CENTER,
                    ColumnLayout.SPACE_EVENLY,
                    Float.NaN,
                ),
                CollapsibleRowLayout(
                    null,
                    4,
                    -1,
                    0f,
                    0f,
                    0f,
                    0f,
                    RowLayout.START,
                    RowLayout.TOP,
                    -4f,
                ),
                CollapsibleColumnLayout(
                    null,
                    5,
                    -1,
                    0f,
                    0f,
                    0f,
                    0f,
                    ColumnLayout.START,
                    ColumnLayout.TOP,
                    Float.POSITIVE_INFINITY,
                ),
                FlowLayout(
                    null,
                    6,
                    -1,
                    0f,
                    0f,
                    0f,
                    0f,
                    FlowLayout.START,
                    FlowLayout.TOP,
                    -2f,
                    2,
                    2,
                ),
                FitBoxLayout(null, 7, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP),
            )

        val boundScenarios =
            listOf(
                floatArrayOf(-50f, 200f, -10f, 150f),
                floatArrayOf(300f, 100f, 200f, 50f), // inverted min > max
                floatArrayOf(0f, Float.POSITIVE_INFINITY, 0f, Float.POSITIVE_INFINITY),
                floatArrayOf(0f, 0f, 0f, 0f),
            )

        for (mgr in managers) {
            val c1 = makeHostileChild(10, Float.NaN, -30f)
            val c2 = makeHostileChild(11, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)
            val c3 = makeHostileChild(12, 50f, 40f, wt = -2f)
            val c4 = makeHostileChild(13, 50f, 40f, wt = 1e-6f)
            val c5 = makeHostileChild(14, 50f, 40f, wt = 1e6f)
            for (ch in listOf(c1, c2, c3, c4, c5)) {
                ch.setParent(mgr)
                mgr.mList.add(ch)
            }
            mgr.inflate()

            for (b in boundScenarios) {
                val mp = MeasurePass()
                mgr.measure(pc, b[0], b[1], b[2], b[3], mp)
                val selfM = mp.get(mgr)
                val label = "${mgr.javaClass.simpleName} bounds=${b.contentToString()}"
                assertWithMessage("$label w not NaN").that(selfM.w.isNaN()).isFalse()
                assertWithMessage("$label h not NaN").that(selfM.h.isNaN()).isFalse()
                assertWithMessage("$label w >= 0").that(selfM.w).isAtLeast(0f)
                assertWithMessage("$label h >= 0").that(selfM.h).isAtLeast(0f)
                assertWithMessage("$label w finite").that(selfM.w.isFinite()).isTrue()
                assertWithMessage("$label h finite").that(selfM.h.isFinite()).isTrue()
            }
        }
    }

    @Test
    fun hostileFloatBoundaries_componentAnimationZeroNegativeAndNaNDuration_safeCompletion() {
        val ctx = WireTestContext()
        val doc = CoreDocument().apply { setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE) }
        ctx.mDocument = doc

        val hostileDurations = floatArrayOf(0f, -100f, Float.NaN, Float.POSITIVE_INFINITY)
        for (dur in hostileDurations) {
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
            box.mList.add(spec)
            box.inflate()

            fun step(nowMs: Long, xPos: Float, vis: Int) {
                ctx.currentTime = nowMs
                val mp = MeasurePass()
                mp.get(box).apply {
                    x = xPos
                    y = 0f
                    w = 80f
                    h = 40f
                    visibility = vis
                }
                box.layout(ctx, mp)
            }

            step(1000L, 0f, Component.Visibility.VISIBLE)
            step(1000L, 100f, Component.Visibility.VISIBLE)
            // Probe past, exact, and out-of-order (now < startTime) timestamps
            for (probe in longArrayOf(500L, 1000L, 1500L, 100_000L)) {
                box.mComponentAnimation?.let { anim ->
                    anim.evaluate(probe)
                    assertWithMessage("dur=$dur t=$probe presentedX finite")
                        .that(anim.presentedX.isFinite())
                        .isTrue()
                    assertWithMessage("dur=$dur t=$probe presentedAlpha in [0,1]")
                        .that(anim.presentedAlpha)
                        .isIn(com.google.common.collect.Range.closed(0f, 1f))
                }
            }
            step(1200L, 100f, Component.Visibility.GONE)
            box.mComponentAnimation?.let { anim ->
                anim.evaluate(1200L)
                assertWithMessage("dur=$dur exit alpha in [0,1]")
                    .that(anim.presentedAlpha)
                    .isIn(com.google.common.collect.Range.closed(0f, 1f))
            }
        }
    }

    @Test
    fun wireRoundTrip_variableSpacedByAcrossRowColumnCollapsibleAndFlow_updatesAndPreservesNanPayload() {
        val gapVar = 601
        val rawGapNan = Utils.asNan(gapVar)
        val buffer = newWireBuffer(600, 600, CoreDocument.DENSITY_BEHAVIOR_DP)
        val wb = buffer.buffer

        fun writeBoxChild(id: Int, w: Float, h: Float) {
            BoxLayout.apply(wb, id, -1, BoxLayout.START, BoxLayout.TOP)
            WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, w)
            HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, h)
            LayoutComponentContent.apply(wb, -1)
            ContainerEnd.apply(wb)
            ContainerEnd.apply(wb)
        }

        RootLayoutComponent.apply(wb, -1)
        ColumnLayout.apply(wb, 1, -1, ColumnLayout.START, ColumnLayout.TOP, 0f)
        LayoutComponentContent.apply(wb, -1)

        // 1. RowLayout (id=10) with variable spacedBy: two 40x20 children
        RowLayout.apply(wb, 10, -1, RowLayout.START, RowLayout.TOP, rawGapNan)
        LayoutComponentContent.apply(wb, -1)
        writeBoxChild(11, 40f, 20f)
        writeBoxChild(12, 40f, 20f)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)

        // 2. ColumnLayout (id=20) with variable spacedBy: two 30x20 children
        ColumnLayout.apply(wb, 20, -1, ColumnLayout.START, ColumnLayout.TOP, rawGapNan)
        LayoutComponentContent.apply(wb, -1)
        writeBoxChild(21, 30f, 20f)
        writeBoxChild(22, 30f, 20f)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)

        // 3. CollapsibleRowLayout (id=30, width=100) with variable spacedBy: two 40x20 children
        // At gap=10 -> 40+10+40=90 <= 100 (both fit); at gap=24 -> 40+24+40=104 > 100 (2nd hides!)
        CollapsibleRowLayout.apply(wb, 30, -1, RowLayout.START, RowLayout.TOP, rawGapNan)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 100f)
        LayoutComponentContent.apply(wb, -1)
        writeBoxChild(31, 40f, 20f)
        writeBoxChild(32, 40f, 20f)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)

        // 4. CollapsibleColumnLayout (id=40, height=60) with variable spacedBy: two 30x20 children
        // At gap=10 -> 20+10+20=50 <= 60 (both fit); at gap=24 -> 20+24+20=64 > 60 (2nd hides!)
        CollapsibleColumnLayout.apply(wb, 40, -1, ColumnLayout.START, ColumnLayout.TOP, rawGapNan)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 60f)
        LayoutComponentContent.apply(wb, -1)
        writeBoxChild(41, 30f, 20f)
        writeBoxChild(42, 30f, 20f)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)

        // 5. FlowLayout (id=50, width=100) with variable spacedBy: two 40x20 children
        // At gap=10 -> single row (w=90, h=20); at gap=24 -> wraps to 2 rows (h=40)!
        FlowLayout.apply(wb, 50, -1, FlowLayout.START, FlowLayout.TOP, rawGapNan, 10, 10)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 100f)
        LayoutComponentContent.apply(wb, -1)
        writeBoxChild(51, 40f, 20f)
        writeBoxChild(52, 40f, 20f)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)

        ContainerEnd.apply(wb) // root column content
        ContainerEnd.apply(wb) // root column 1
        ContainerEnd.apply(wb) // root

        val doc = CoreDocument()
        doc.initFromBuffer(buffer)
        val ctx = WireTestContext(density = 1f, densityBehavior = CoreDocument.DENSITY_BEHAVIOR_DP)
        doc.initializeContext(ctx)
        ctx.isAnimationEnabled = false
        ctx.loadFloat(gapVar, 10f)
        doc.applyDataOperations(ctx)
        doc.measure(ctx, 0f, 600f, 0f, 600f)
        doc.paint(ctx, 0)
        assertQuiescent("varSpacedBy frame1", doc, ctx)

        val rootCol = doc.getComponent(1) as ColumnLayout
        val row = doc.getComponent(10) as RowLayout
        val r2 = doc.getComponent(12) as LayoutComponent
        val col = doc.getComponent(20) as ColumnLayout
        val c2 = doc.getComponent(22) as LayoutComponent
        val collRow = doc.getComponent(30) as CollapsibleRowLayout
        val cr2 = doc.getComponent(32) as LayoutComponent
        val collCol = doc.getComponent(40) as CollapsibleColumnLayout
        val cc2 = doc.getComponent(42) as LayoutComponent
        val flow = doc.getComponent(50) as FlowLayout
        val f2 = doc.getComponent(52) as LayoutComponent

        // Static spacedBy does not disable constraints caching; variable spacedBy does.
        assertThat(rootCol.hasDirectVariableReference()).isFalse()
        assertThat(row.hasDirectVariableReference()).isTrue()
        assertThat(col.hasDirectVariableReference()).isTrue()

        // Raw NaN-with-payload bits preserved across decode & re-serialization!
        assertThat(java.lang.Float.floatToRawIntBits(row.spacedBy))
            .isEqualTo(java.lang.Float.floatToRawIntBits(rawGapNan))
        val reEncoded = WireBuffer()
        row.write(reEncoded)
        reEncoded.index = 0
        reEncoded.readByte() // opcode
        val decodedOps = ArrayList<Operation>()
        RowLayout.read(reEncoded, decodedOps)
        assertThat(java.lang.Float.floatToRawIntBits((decodedOps[0] as RowLayout).spacedBy))
            .isEqualTo(java.lang.Float.floatToRawIntBits(rawGapNan))

        // Frame 1 (density=1, gap=10):
        assertThat(row.width).isWithin(TOL).of(90f)
        assertThat(r2.x).isWithin(TOL).of(50f)
        assertThat(col.height).isWithin(TOL).of(50f)
        assertThat(c2.y).isWithin(TOL).of(30f)
        assertThat(Component.Visibility.isGone(cr2.mVisibility)).isFalse()
        assertThat(cr2.x).isWithin(TOL).of(50f)
        assertThat(Component.Visibility.isGone(cc2.mVisibility)).isFalse()
        assertThat(cc2.y).isWithin(TOL).of(30f)
        assertThat(flow.height).isWithin(TOL).of(20f)
        assertThat(f2.x).isWithin(TOL).of(50f)
        assertThat(f2.y).isWithin(TOL).of(0f)

        // Frame 2 (density=1, gap=24): Row/Col expand, Collapsibles hide 2nd child, Flow wraps!
        ctx.loadFloat(gapVar, 24f)
        doc.paint(ctx, 0)
        doc.paint(ctx, 0)

        assertThat(row.width).isWithin(TOL).of(104f)
        assertThat(r2.x).isWithin(TOL).of(64f)
        assertThat(col.height).isWithin(TOL).of(64f)
        assertThat(c2.y).isWithin(TOL).of(44f)
        assertThat(Component.Visibility.isGone(cr2.mVisibility)).isTrue()
        assertThat(Component.Visibility.isGone(cc2.mVisibility)).isTrue()
        assertThat(flow.height).isWithin(TOL).of(40f)
        assertThat(f2.x).isWithin(TOL).of(0f)
        assertThat(f2.y).isWithin(TOL).of(20f)

        // Frame 3 (density=2, gap=10): DP scaling -> child=80x40, gap=20 -> row width=180, r2.x=100
        ctx.currentDensity = 2f
        ctx.loadFloat(gapVar, 10f)
        doc.paint(ctx, 0)
        doc.paint(ctx, 0)

        assertThat(row.width).isWithin(TOL).of(180f)
        assertThat(r2.x).isWithin(TOL).of(100f)
        assertThat(col.height).isWithin(TOL).of(100f)
        assertThat(c2.y).isWithin(TOL).of(60f)

        // Frame 4: hostile runtime variable values (NaN, -15, +Inf) clamp cleanly to 0f and
        // preserve the raw NaN-with-payload variable ID.
        ctx.currentDensity = 1f
        for (hostile in floatArrayOf(Float.NaN, -15f, Float.POSITIVE_INFINITY)) {
            ctx.loadFloat(gapVar, hostile)
            doc.paint(ctx, 0)
            doc.paint(ctx, 0)
            assertThat(row.width).isWithin(TOL).of(80f)
            assertThat(r2.x).isWithin(TOL).of(40f)
            assertThat(col.height).isWithin(TOL).of(40f)
            assertThat(c2.y).isWithin(TOL).of(20f)
            assertThat(java.lang.Float.floatToRawIntBits(row.spacedBy))
                .isEqualTo(java.lang.Float.floatToRawIntBits(rawGapNan))
            assertThat(java.lang.Float.floatToRawIntBits(collRow.spacedBy))
                .isEqualTo(java.lang.Float.floatToRawIntBits(rawGapNan))
            assertThat(java.lang.Float.floatToRawIntBits(collCol.spacedBy))
                .isEqualTo(java.lang.Float.floatToRawIntBits(rawGapNan))
            assertQuiescent("varSpacedBy hostile=$hostile", doc, ctx)
        }
    }

    @Test
    fun wireRoundTrip_variableWeightChildren_updateAcrossFrames() {
        val w1Var = 701
        val w2Var = 702
        val buffer = newWireBuffer(400, 400)
        val wb = buffer.buffer

        RootLayoutComponent.apply(wb, -1)
        RowLayout.apply(wb, 10, -1, RowLayout.START, RowLayout.TOP, 0f)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 400f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 100f)
        LayoutComponentContent.apply(wb, -1)

        BoxLayout.apply(wb, 11, -1, BoxLayout.START, BoxLayout.TOP)
        WidthModifierOperation.apply(
            wb,
            DimensionModifierOperation.Type.WEIGHT.ordinal,
            Utils.asNan(w1Var),
        )
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 50f)
        LayoutComponentContent.apply(wb, -1)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)

        BoxLayout.apply(wb, 12, -1, BoxLayout.START, BoxLayout.TOP)
        WidthModifierOperation.apply(
            wb,
            DimensionModifierOperation.Type.WEIGHT.ordinal,
            Utils.asNan(w2Var),
        )
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 50f)
        LayoutComponentContent.apply(wb, -1)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)

        ContainerEnd.apply(wb) // row content
        ContainerEnd.apply(wb) // row 10
        ContainerEnd.apply(wb) // root

        val doc = CoreDocument()
        doc.initFromBuffer(buffer)
        val ctx = WireTestContext()
        doc.initializeContext(ctx)
        ctx.isAnimationEnabled = false
        ctx.loadFloat(w1Var, 1f)
        ctx.loadFloat(w2Var, 1f)
        doc.applyDataOperations(ctx)
        doc.measure(ctx, 0f, 400f, 0f, 400f)
        doc.paint(ctx, 0)

        val c1 = doc.getComponent(11) as LayoutComponent
        val c2 = doc.getComponent(12) as LayoutComponent

        // Frame 1 (1:1 -> 200, 200)
        assertThat(c1.width).isWithin(TOL).of(200f)
        assertThat(c2.width).isWithin(TOL).of(200f)
        assertThat(c2.x).isWithin(TOL).of(200f)

        // Frame 2 (1:3 -> 100, 300) — must apply on the first paint without 1-frame lag or
        // spurious re-invalidation during measure (b/583948027).
        ctx.loadFloat(w1Var, 1f)
        ctx.loadFloat(w2Var, 3f)
        doc.paint(ctx, 0)

        assertThat(c1.width).isWithin(TOL).of(100f)
        assertThat(c2.width).isWithin(TOL).of(300f)
        assertThat(c2.x).isWithin(TOL).of(100f)
        assertThat(doc.needsMeasure()).isFalse()

        // Frame 3 (NaN : 2 -> child 1 safely unweighted 0f, child 2 gets full 400f)
        ctx.loadFloat(w1Var, Float.NaN)
        ctx.loadFloat(w2Var, 2f)
        doc.paint(ctx, 0)

        assertThat(c1.width).isWithin(TOL).of(0f)
        assertThat(c2.width).isWithin(TOL).of(400f)
        assertThat(doc.needsMeasure()).isFalse()
        assertQuiescent("varWeight frame3", doc, ctx)
    }

    @Test
    fun wireRoundTrip_dynamicDimensionModifiers_systemVarsInvisibleChildrenAndQuiescence() {
        // 1. System variable IDs in [10, 40] (e.g., ID_ANIMATION_TIME = 30, ID_TOUCH_POS_X = 13)
        //    must resolve for FILL, FILL_PARENT_MAX_WIDTH, and WEIGHT while plain Float.NaN (id=0)
        //    remains 100% default fill.
        run {
            val buffer = newWireBuffer(200, 100)
            val wb = buffer.buffer
            RootLayoutComponent.apply(wb, -1)
            RowLayout.apply(wb, 10, -1, RowLayout.START, RowLayout.TOP, 0f)
            WidthModifierOperation.apply(
                wb,
                DimensionModifierOperation.Type.FILL.ordinal,
                Float.NaN,
            )
            HeightModifierOperation.apply(
                wb,
                DimensionModifierOperation.Type.FILL.ordinal,
                Float.NaN,
            )
            LayoutComponentContent.apply(wb, -1)

            // Child 11: FILL driven by ID_ANIMATION_TIME (id=30, in [10, 40])
            BoxLayout.apply(wb, 11, -1, BoxLayout.START, BoxLayout.TOP)
            WidthModifierOperation.apply(
                wb,
                DimensionModifierOperation.Type.FILL.ordinal,
                RemoteContext.FLOAT_ANIMATION_TIME,
            )
            HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 50f)
            LayoutComponentContent.apply(wb, -1)
            ContainerEnd.apply(wb)
            ContainerEnd.apply(wb)

            // Child 12: WEIGHT driven by ID_TOUCH_POS_X (id=13, in [10, 40])
            BoxLayout.apply(wb, 12, -1, BoxLayout.START, BoxLayout.TOP)
            WidthModifierOperation.apply(
                wb,
                DimensionModifierOperation.Type.WEIGHT.ordinal,
                RemoteContext.FLOAT_TOUCH_POS_X,
            )
            HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 50f)
            LayoutComponentContent.apply(wb, -1)
            ContainerEnd.apply(wb)
            ContainerEnd.apply(wb)

            ContainerEnd.apply(wb) // row content
            ContainerEnd.apply(wb) // row
            ContainerEnd.apply(wb) // root

            val doc = CoreDocument()
            doc.initFromBuffer(buffer)
            val ctx = WireTestContext()
            ctx.mWidth = 200f
            ctx.mHeight = 100f
            doc.initializeContext(ctx)
            ctx.isAnimationEnabled = false
            doc.applyDataOperations(ctx)
            ctx.loadFloat(RemoteContext.ID_ANIMATION_TIME, 0.25f)
            ctx.loadFloat(RemoteContext.ID_TOUCH_POS_X, 1f)
            doc.paint(ctx, 0)

            val c11 = doc.getComponent(11) as LayoutComponent
            val c12 = doc.getComponent(12) as LayoutComponent
            assertThat(c11.width).isWithin(TOL).of(50f)
            assertThat(c12.width).isWithin(TOL).of(150f)
            assertThat(doc.needsMeasure()).isFalse()

            // Updating system var on next frame applies on the first paint without doc.invalidate()
            ctx.loadFloat(RemoteContext.ID_ANIMATION_TIME, 0.5f)
            doc.paint(ctx, 0)
            assertThat(c11.width).isWithin(TOL).of(100f)
            assertThat(c12.width).isWithin(TOL).of(100f)
            assertThat(doc.needsMeasure()).isFalse()
            assertQuiescent("systemVars", doc, ctx)
        }

        // 2. INVISIBLE weighted child + nested FloatExpression (1 - ratio inside RowLayout):
        //    must update on the first paint even without doc.invalidateMeasure(), and when
        //    doc.invalidateMeasure() IS called (setLocalFloat flow), must not leave
        //    needsMeasure == true after paint.
        run {
            val ratioVar = 720
            val exprVar = 721
            val visVar = 722
            val buffer = newWireBuffer(200, 100)
            val wb = buffer.buffer
            FloatConstant.apply(wb, ratioVar, 0.25f)
            IntegerConstant.apply(wb, visVar, Component.Visibility.INVISIBLE)

            RootLayoutComponent.apply(wb, -1)
            RowLayout.apply(wb, 20, -1, RowLayout.START, RowLayout.TOP, 0f)
            WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 200f)
            HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 100f)
            LayoutComponentContent.apply(wb, -1)

            // Nested expression inside RowLayout (matching remote-creation-compose emission)
            FloatExpression.apply(
                wb,
                exprVar,
                floatArrayOf(1f, Utils.asNan(ratioVar), AnimatedFloatExpression.SUB),
                null,
            )

            // Child 21: INVISIBLE child with dynamic weight(exprVar) = 1 - ratio
            BoxLayout.apply(wb, 21, -1, BoxLayout.START, BoxLayout.TOP)
            WidthModifierOperation.apply(
                wb,
                DimensionModifierOperation.Type.WEIGHT.ordinal,
                Utils.asNan(exprVar),
            )
            HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 50f)
            ComponentVisibilityOperation.apply(wb, visVar)
            LayoutComponentContent.apply(wb, -1)
            ContainerEnd.apply(wb)
            ContainerEnd.apply(wb)

            // Child 22: VISIBLE sibling with static weight(0.25f)
            BoxLayout.apply(wb, 22, -1, BoxLayout.START, BoxLayout.TOP)
            WidthModifierOperation.apply(
                wb,
                DimensionModifierOperation.Type.WEIGHT.ordinal,
                0.25f,
            )
            HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 50f)
            LayoutComponentContent.apply(wb, -1)
            ContainerEnd.apply(wb)
            ContainerEnd.apply(wb)

            ContainerEnd.apply(wb) // row content
            ContainerEnd.apply(wb) // row
            ContainerEnd.apply(wb) // root

            val doc = CoreDocument()
            doc.initFromBuffer(buffer)
            val ctx = WireTestContext()
            ctx.mWidth = 200f
            ctx.mHeight = 100f
            doc.initializeContext(ctx)
            ctx.isAnimationEnabled = false
            doc.applyDataOperations(ctx)
            doc.paint(ctx, 0)

            val c21 = doc.getComponent(21) as LayoutComponent
            val c22 = doc.getComponent(22) as LayoutComponent
            // Frame 1: w21 = 0.75, w22 = 0.25 -> 150, 50
            assertThat(c21.width).isWithin(TOL).of(150f)
            assertThat(c22.x).isWithin(TOL).of(150f)
            assertThat(c22.width).isWithin(TOL).of(50f)
            assertThat(doc.needsMeasure()).isFalse()

            // Frame 2: override ratio = 0.75 -> exprVar = 0.25 WITHOUT doc.invalidateMeasure().
            // Even though child 21 is INVISIBLE and exprVar is nested inside RowLayout, layout
            // must update on the very first paint (0.25 : 0.25 -> 100, 100).
            ctx.overrideFloat(ratioVar, 0.75f)
            doc.paint(ctx, 0)
            assertThat(c21.width).isWithin(TOL).of(100f)
            assertThat(c22.x).isWithin(TOL).of(100f)
            assertThat(c22.width).isWithin(TOL).of(100f)
            assertThat(doc.needsMeasure()).isFalse()

            // Frame 3: host setLocalFloat flow (overrideFloat + doc.invalidateMeasure()) must not
            // re-invalidate measure during layout (needsMeasure stays false after paint).
            ctx.overrideFloat(ratioVar, 0.5f)
            doc.invalidateMeasure()
            doc.paint(ctx, 0)
            // w21 = 0.5, w22 = 0.25 -> 133.33, 66.67
            assertThat(c21.width).isWithin(TOL).of(400f / 3f)
            assertThat(c22.width).isWithin(TOL).of(200f / 3f)
            assertThat(doc.needsMeasure()).isFalse()

            // Frame 4: NaN value stays quiescent across repeated updates (Float.compare NaN == NaN)
            ctx.overrideFloat(exprVar, Float.NaN)
            doc.paint(ctx, 0)
            assertThat(c21.width).isWithin(TOL).of(0f)
            assertThat(c22.width).isWithin(TOL).of(200f)
            assertThat(doc.needsMeasure()).isFalse()
            // Re-notifying NaN on the next frame must not spuriously re-invalidate measure
            ctx.overrideFloat(exprVar, Float.NaN)
            doc.paint(ctx, 0)
            assertThat(doc.needsMeasure()).isFalse()
            assertQuiescent("invisibleNestedExprNaN", doc, ctx)
        }
    }

    @Test
    fun performDynamicPartialLayoutPass_twoPhaseLayout_preventsDoubleLayoutAndPreservesReentrySnap() {
        val gpWrapW = 801
        val gpWrapH = 802
        val gpW = 803
        val gpH = 804
        val gpVis = 805
        val pRootX = 806

        val buffer = newWireBuffer(1000, 1000)
        val wb = buffer.buffer
        FloatConstant.apply(wb, gpWrapW, 500f)
        FloatConstant.apply(wb, gpWrapH, 360f)
        FloatConstant.apply(wb, gpW, 400f)
        FloatConstant.apply(wb, gpH, 320f)
        IntegerConstant.apply(wb, gpVis, Component.Visibility.VISIBLE)

        RootLayoutComponent.apply(wb, -1)
        // rootBox (id=1): tight boundary 1000x1000
        BoxLayout.apply(wb, 1, -1, BoxLayout.START, BoxLayout.TOP)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 1000f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 1000f)
        LayoutComponentContent.apply(wb, -1)

        // gpWrap (id=2): tight boundary (END/BOTTOM, no animation) positions gp at (wrapW-w,
        // wrapH-h)
        BoxLayout.apply(wb, 2, -1, BoxLayout.END, BoxLayout.BOTTOM)
        AnimationSpec.apply(wb, 0, 0f, 0, 0f, 0, 0, 0)
        WidthModifierOperation.apply(
            wb,
            DimensionModifierOperation.Type.EXACT.ordinal,
            Utils.asNan(gpWrapW),
        )
        HeightModifierOperation.apply(
            wb,
            DimensionModifierOperation.Type.EXACT.ordinal,
            Utils.asNan(gpWrapH),
        )
        LayoutComponentContent.apply(wb, -1)

        // gp (id=3): tight boundary with 400ms motion & visibility animations
        BoxLayout.apply(wb, 3, -1, BoxLayout.START, BoxLayout.TOP)
        AnimationSpec.apply(
            wb,
            100,
            400f,
            GeneralEasing.CUBIC_LINEAR,
            400f,
            GeneralEasing.CUBIC_LINEAR,
            AnimationSpec.ANIMATION.FADE_IN.ordinal,
            AnimationSpec.ANIMATION.FADE_OUT.ordinal,
        )
        WidthModifierOperation.apply(
            wb,
            DimensionModifierOperation.Type.EXACT.ordinal,
            Utils.asNan(gpW),
        )
        HeightModifierOperation.apply(
            wb,
            DimensionModifierOperation.Type.EXACT.ordinal,
            Utils.asNan(gpH),
        )
        ComponentVisibilityOperation.apply(wb, gpVis)
        LayoutComponentContent.apply(wb, -1)

        // p (id=4): child inside gp reporting POS_ROOT_X
        BoxLayout.apply(wb, 4, -1, BoxLayout.START, BoxLayout.TOP)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 100f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 80f)
        LayoutComponentContent.apply(wb, -1)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)

        ContainerEnd.apply(wb) // gp content
        ContainerEnd.apply(wb) // gp
        ContainerEnd.apply(wb) // gpWrap content
        ContainerEnd.apply(wb) // gpWrap
        ContainerEnd.apply(wb) // rootBox content
        ContainerEnd.apply(wb) // rootBox
        ContainerEnd.apply(wb) // root
        ComponentValue.apply(wb, ComponentValue.POS_ROOT_X, 4, pRootX)

        val doc = CoreDocument()
        doc.initFromBuffer(buffer)
        val ctx = WireTestContext()
        ctx.mWidth = 1000f
        ctx.mHeight = 1000f
        ctx.currentTime = 1000L
        ctx.isAnimationEnabled = true
        doc.initializeContext(ctx)
        doc.applyDataOperations(ctx)
        doc.measure(ctx, 0f, 1000f, 0f, 1000f)
        doc.paint(ctx, 0)

        val root = doc.rootLayoutComponent!!
        val rootBox = doc.getComponent(1) as LayoutComponent
        val gpWrap = doc.getComponent(2) as LayoutComponent
        val gp = doc.getComponent(3) as LayoutComponent

        // Frame 1: gp at x = 500 - 400 = 100, y = 360 - 320 = 40
        assertThat(gp.x).isWithin(TOL).of(100f)
        assertThat(ctx.getFloat(pRootX)).isWithin(TOL).of(100f)

        // Frame 2: hide gp and let exit animation complete (t=1200..1700)
        ctx.currentTime = 1200L
        ctx.loadInteger(gpVis, Component.Visibility.GONE)
        doc.paint(ctx, 0)
        ctx.currentTime = 1700L
        doc.paint(ctx, 0)
        assertThat(gp.isGone).isTrue()

        // Frame 3 (t=1800): re-enter gp at new position (510 - 380 = 130, 415 - 350 = 65) with
        // dirty boundaries explicitly registered child-before-ancestor (gp before gpWrap).
        // Two-phase partial layout must measure/escalate first and lay out gp once at x=130
        // (snapping on GONE -> VISIBLE instead of committing stale x=100 and animating).
        ctx.currentTime = 1800L
        ctx.loadInteger(gpVis, Component.Visibility.VISIBLE)
        ctx.loadFloat(gpWrapW, 510f)
        ctx.loadFloat(gpWrapH, 415f)
        ctx.loadFloat(gpW, 380f)
        ctx.loadFloat(gpH, 350f)
        // Force deterministic child-before-ancestor dirty boundary registration order.
        root.clearDirtyBoundaries()
        gp.mNeedsMeasure = true
        gpWrap.mNeedsMeasure = true
        rootBox.mNeedsMeasure = true
        root.registerDirtyBoundary(gp)
        root.registerDirtyBoundary(gpWrap)
        root.registerDirtyBoundary(rootBox)
        doc.paint(ctx, 0)

        assertWithMessage("gp must snap directly to x=130 on GONE->VISIBLE re-entry")
            .that(gp.x)
            .isWithin(TOL)
            .of(130f)
        assertWithMessage("gp must snap directly to y=65 on GONE->VISIBLE re-entry")
            .that(gp.y)
            .isWithin(TOL)
            .of(65f)
        assertWithMessage("child POS_ROOT_X must reflect final gp.x=130")
            .that(ctx.getFloat(pRootX))
            .isWithin(TOL)
            .of(130f)

        // Mid-way through the 400ms FADE_IN enter animation (t=2000), gp must remain anchored at
        // (130, 65) rather than interpolating from stale (100, 40).
        ctx.currentTime = 2000L
        doc.paint(ctx, 0)
        assertWithMessage("gp must stay at x=130 mid-enter (no bogus motion from stale x=100)")
            .that(gp.x)
            .isWithin(TOL)
            .of(130f)
        assertWithMessage("gp must stay at y=65 mid-enter (no bogus motion from stale y=40)")
            .that(gp.y)
            .isWithin(TOL)
            .of(65f)
        assertWithMessage("child POS_ROOT_X must stay 130 mid-enter")
            .that(ctx.getFloat(pRootX))
            .isWithin(TOL)
            .of(130f)

        // After enter animation finishes (t=2300), state settles and is quiescent.
        ctx.currentTime = 2300L
        doc.paint(ctx, 0)
        assertThat(gp.mComponentAnimation).isNull()
        assertThat(gp.x).isWithin(TOL).of(130f)
        assertThat(gp.y).isWithin(TOL).of(65f)
        assertQuiescent("twoPhaseReentrySnap", doc, ctx)
    }

    @Test
    fun rootLayout_clearsDirtyBoundariesBeforeLayout_preservesPhase2Invalidation() {
        fun runBeforeExitCompletionPass(useRootMeasure: Boolean) {
            val ctx = WireTestContext()
            ctx.mWidth = 200f
            ctx.mHeight = 200f
            ctx.currentTime = 1000L
            ctx.isAnimationEnabled = true

            val doc =
                CoreDocument().apply {
                    setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE)
                    setOptimizationLevel(CoreDocument.OPTIMIZATION_ALL)
                }
            ctx.mDocument = doc
            val root = RootLayoutComponent(0)
            root.setDocument(doc)

            // Nested tight boundaries (outer -> container) so Phase-2 child/container
            // invalidations register dirty boundaries on root without setting root.mNeedsMeasure.
            val outer = BoxLayout(root, 1, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
            outer.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
            outer.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))

            val container =
                ColumnLayout(outer, 2, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 0f)
            container.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
            container.mList.add(
                HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 200f)
            )

            val child = BoxLayout(container, 3, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
            child.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 80f))
            child.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f))
            child.mList.add(
                AnimationSpec(
                    10,
                    200f,
                    GeneralEasing.CUBIC_LINEAR,
                    200f,
                    GeneralEasing.CUBIC_LINEAR,
                    AnimationSpec.ANIMATION.FADE_IN,
                    AnimationSpec.ANIMATION.FADE_OUT,
                    0,
                    0,
                    AnimationSpec.SEQUENCE.BEFORE,
                    AnimationSpec.SEQUENCE.BEFORE,
                )
            )
            child.inflate()

            val sibling =
                BoxLayout(container, 4, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
            sibling.mList.add(AnimationSpec.DISABLED)
            sibling.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 80f))
            sibling.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f))
            sibling.inflate()

            container.mList.add(child)
            container.mList.add(sibling)
            container.inflate()
            outer.mList.add(container)
            outer.inflate()
            root.mList.add(outer)
            root.assignIds(-2)

            // Frame 1: initial VISIBLE layout (sibling sits below child at y=40)
            root.measure(ctx, 0f, 200f, 0f, 200f)
            assertThat(sibling.y).isWithin(TOL).of(40f)

            // Frame 2: transition child to GONE with BEFORE exit (holds layout while fading out)
            ctx.currentTime = 1100L
            child.setVisibility(Component.Visibility.GONE)
            root.measure(ctx, 0f, 200f, 0f, 200f)
            assertThat(child.mComponentAnimation).isNotNull()
            assertThat(sibling.y).isWithin(TOL).of(40f)

            // Frame 3 (t=1300): BEFORE exit completes during a full root pass and triggers Phase-2
            // invalidation on container/outer. Clearing mDirtyBoundaries before layout() preserves
            // those dirty boundaries so Phase-2 relayout runs and moves sibling to y=0.
            ctx.currentTime = 1300L
            if (useRootMeasure) {
                root.measure(ctx, 0f, 200f, 0f, 200f)
            } else {
                root.mNeedsMeasure = true
                root.layout(ctx)
            }
            val label = if (useRootMeasure) "root.measure" else "root.layout"
            assertWithMessage("$label must preserve Phase-2 dirty boundaries from BEFORE exit")
                .that(root.needsMeasure())
                .isTrue()

            // Phase-2 partial relayout reclaims child's space and moves sibling to y=0
            root.layout(ctx)
            assertWithMessage("$label Phase-2 relayout must move sibling to y=0")
                .that(sibling.y)
                .isWithin(TOL)
                .of(0f)
            assertThat(root.needsMeasure()).isFalse()
        }

        runBeforeExitCompletionPass(useRootMeasure = false)
        runBeforeExitCompletionPass(useRootMeasure = true)
    }

    @Test
    fun component_holdingBeforeEnter_syncsMeasurePassVisibility() {
        val ctx = WireTestContext()
        ctx.currentTime = 1000L
        ctx.isAnimationEnabled = true

        val doc =
            CoreDocument().apply {
                setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE)
                setOptimizationLevel(CoreDocument.OPTIMIZATION_ALL)
            }
        ctx.mDocument = doc
        val root = RootLayoutComponent(0)
        root.setDocument(doc)
        val box = BoxLayout(root, 1, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
        box.mList.add(
            AnimationSpec(
                20,
                200f,
                GeneralEasing.CUBIC_LINEAR,
                200f,
                GeneralEasing.CUBIC_LINEAR,
                AnimationSpec.ANIMATION.FADE_IN,
                AnimationSpec.ANIMATION.FADE_OUT,
                0,
                0,
                AnimationSpec.SEQUENCE.BEFORE,
                AnimationSpec.SEQUENCE.BEFORE,
            )
        )
        box.inflate()
        root.mList.add(box)
        root.assignIds(-2)

        val mp = MeasurePass()
        // Initial frame: INVISIBLE
        mp.get(box).apply {
            x = 0f
            y = 0f
            w = 80f
            h = 40f
            visibility = Component.Visibility.INVISIBLE
        }
        box.setVisibility(Component.Visibility.INVISIBLE)
        box.layout(ctx, mp)

        // Move + flip INVISIBLE -> VISIBLE under BEFORE enter: during holdingBefore, MeasurePass
        // entry still holds INVISIBLE while mScheduledVisibility is VISIBLE;
        // applyCompositionalLayout
        // must sync MeasurePass visibility to VISIBLE so cached ancestor relayouts don't see stale
        // INVISIBLE and cancel the enter animation.
        ctx.currentTime = 1100L
        box.setVisibility(Component.Visibility.VISIBLE)
        mp.get(box).apply {
            x = 40f
            y = 0f
            w = 80f
            h = 40f
            visibility = Component.Visibility.INVISIBLE
        }
        box.applyCompositionalLayout(ctx, mp)
        assertWithMessage("MeasurePass visibility must be synced to VISIBLE during holdingBefore")
            .that(mp.get(box).visibility)
            .isEqualTo(Component.Visibility.VISIBLE)
    }

    @Test
    fun wireRoundTrip_dynamicDimensionInAndPaddingInsideGoneAncestor_invalidateOnReentry() {
        val visVar = 820
        val minWVar = 821
        val padVar = 822

        val buffer = newWireBuffer(400, 200)
        val wb = buffer.buffer
        IntegerConstant.apply(wb, visVar, Component.Visibility.VISIBLE)
        FloatConstant.apply(wb, minWVar, 80f)
        FloatConstant.apply(wb, padVar, 10f)

        RootLayoutComponent.apply(wb, -1)
        // Nested tight boundaries (outer id=8 -> inner id=9) so toggling col 10 runs a partial
        // relayout without escalating to root (which would wipe MeasurePass caches on descendants).
        BoxLayout.apply(wb, 8, -1, BoxLayout.START, BoxLayout.TOP)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 400f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 200f)
        LayoutComponentContent.apply(wb, -1)
        BoxLayout.apply(wb, 9, -1, BoxLayout.START, BoxLayout.TOP)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 400f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 200f)
        LayoutComponentContent.apply(wb, -1)
        // Outer container toggled GONE -> VISIBLE (id=10)
        ColumnLayout.apply(wb, 10, -1, ColumnLayout.START, ColumnLayout.TOP, 0f)
        ComponentVisibilityOperation.apply(wb, visVar)
        LayoutComponentContent.apply(wb, -1)

        // Child 11: variable WidthIn min width
        BoxLayout.apply(wb, 11, -1, BoxLayout.START, BoxLayout.TOP)
        WidthInModifierOperation.apply(wb, Utils.asNan(minWVar), 300f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 40f)
        LayoutComponentContent.apply(wb, -1)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)

        // Child 12: variable Padding left around inner box 13
        BoxLayout.apply(wb, 12, -1, BoxLayout.START, BoxLayout.TOP)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 200f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 40f)
        PaddingModifierOperation.apply(wb, Utils.asNan(padVar), 0f, 0f, 0f)
        LayoutComponentContent.apply(wb, -1)
        BoxLayout.apply(wb, 13, -1, BoxLayout.START, BoxLayout.TOP)
        WidthModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 20f)
        HeightModifierOperation.apply(wb, DimensionModifierOperation.Type.EXACT.ordinal, 20f)
        LayoutComponentContent.apply(wb, -1)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb)
        ContainerEnd.apply(wb) // child 12 content
        ContainerEnd.apply(wb) // child 12

        ContainerEnd.apply(wb) // col 10 content
        ContainerEnd.apply(wb) // col 10
        ContainerEnd.apply(wb) // box 9 content
        ContainerEnd.apply(wb) // box 9
        ContainerEnd.apply(wb) // box 8 content
        ContainerEnd.apply(wb) // box 8
        ContainerEnd.apply(wb) // root

        val doc = CoreDocument()
        doc.initFromBuffer(buffer)
        val ctx = WireTestContext()
        ctx.mWidth = 400f
        ctx.mHeight = 200f
        ctx.isAnimationEnabled = false
        doc.initializeContext(ctx)
        doc.applyDataOperations(ctx)
        doc.measure(ctx, 0f, 400f, 0f, 200f)
        doc.paint(ctx, 0)

        val c11 = doc.getComponent(11) as LayoutComponent
        val c12 = doc.getComponent(12) as LayoutComponent
        val c13 = doc.getComponent(13) as LayoutComponent
        assertThat(c11.width).isWithin(TOL).of(80f)
        assertThat(c12.paddingLeft).isWithin(TOL).of(10f)
        assertThat(c13.x).isWithin(TOL).of(0f)
        assertQuiescent("dimInAndPadding frame1", doc, ctx)

        // Frame 2: direct dynamic update while visible must apply on the same frame
        ctx.loadFloat(minWVar, 110f)
        ctx.loadFloat(padVar, 20f)
        doc.paint(ctx, 0)
        assertWithMessage("WidthIn min must update on same frame when visible")
            .that(c11.width)
            .isWithin(TOL)
            .of(110f)
        assertWithMessage("Padding left must update on same frame when visible")
            .that(c12.paddingLeft)
            .isWithin(TOL)
            .of(20f)
        assertThat(doc.needsMeasure()).isFalse()
        assertQuiescent("dimInAndPadding frame2", doc, ctx)

        // Frame 3-4: hide ancestor (GONE), update both variable modifiers while hidden, then show
        // again under partial relayout (MeasurePass caches on c11/c12 remain intact)
        ctx.loadInteger(visVar, Component.Visibility.GONE)
        doc.paint(ctx, 0)
        ctx.loadFloat(minWVar, 140f)
        ctx.loadFloat(padVar, 30f)
        ctx.loadInteger(visVar, Component.Visibility.VISIBLE)
        doc.paint(ctx, 0)

        assertWithMessage(
                "WidthIn min must update on GONE->VISIBLE re-entry instead of hitting cache"
            )
            .that(c11.width)
            .isWithin(TOL)
            .of(140f)
        assertWithMessage(
                "Padding left must update on GONE->VISIBLE re-entry instead of hitting cache"
            )
            .that(c12.paddingLeft)
            .isWithin(TOL)
            .of(30f)
        assertThat(doc.needsMeasure()).isFalse()
        assertQuiescent("dimInAndPadding frame4", doc, ctx)
    }

    companion object {
        private const val TOL = 1e-2f
    }
}
