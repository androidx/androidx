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
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.LayoutManager
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasurePool
import androidx.compose.remote.core.operations.layout.measure.MeasurePass
import androidx.compose.remote.core.operations.layout.modifiers.BackgroundModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.DimensionConstraintsModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.HeightModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.OffsetModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.PaddingModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ScrollModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ScrollModifierOperation2
import androidx.compose.remote.core.operations.layout.modifiers.WidthInModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.WidthModifierOperation
import androidx.compose.remote.core.testing.HeadlessRemoteContext
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/**
 * Unit tests for {@link LayoutManager#COMPOSITIONAL_MEASURE} / {@code CompositionalMeasurePolicy}:
 * verifies Compose-aligned modifier-chain composition matching {@code RemoteLayout/IdealSpec.lean}.
 */
@RunWith(JUnit4::class)
class CompositionalMeasurePolicyTest {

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
        children: List<Component> = emptyList(),
        hAlign: Int = BoxLayout.START,
        vAlign: Int = BoxLayout.TOP,
    ): BoxLayout {
        val box = BoxLayout(null, id, -1, 0f, 0f, 0f, 0f, hAlign, vAlign)
        for (m in mods) {
            box.mList.add(m as Operation)
        }
        for (c in children) {
            c.setParent(box)
            box.mList.add(c)
        }
        box.inflate()
        return box
    }

    private fun buildCountingBox(
        id: Int,
        mods: List<ModifierOperation>,
        onMeasure: () -> Unit,
    ): BoxLayout {
        val box =
            object : BoxLayout(null, id, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP) {
                override fun measure(
                    context: PaintContext,
                    minWidth: Float,
                    maxWidth: Float,
                    minHeight: Float,
                    maxHeight: Float,
                    measure: MeasurePass,
                ) {
                    onMeasure()
                    super.measure(context, minWidth, maxWidth, minHeight, maxHeight, measure)
                }
            }
        for (m in mods) {
            box.mList.add(m as Operation)
        }
        box.inflate()
        return box
    }

    @Test
    fun paddingBeforeFillFraction_vs_fillFractionBeforePadding() {
        val (_, _, pcComp) = makeContexts(LayoutManager.COMPOSITIONAL_MEASURE)
        val (_, _, pcLegacy) = makeContexts(LayoutManager.ENFORCE_CONSTRAINTS)

        // padding(10).fillMaxWidth(0.5) inside [0, 200]:
        // Compose / compositional: inner max = 180 -> fill = 90 -> outer = 90 + 20 = 110, content =
        // 90.
        val padBeforeFill =
            buildBox(
                1,
                listOf(
                    PaddingModifierOperation(10f, 0f, 10f, 0f),
                    WidthModifierOperation(DimensionModifierOperation.Type.FILL, 0.5f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
            )
        val mpPadBeforeComp = MeasurePass()
        padBeforeFill.measure(pcComp, 0f, 200f, 0f, 200f, mpPadBeforeComp)
        assertThat(mpPadBeforeComp.get(padBeforeFill).w).isEqualTo(110f)
        assertThat(padBeforeFill.componentModifiers.layoutContentWidth).isEqualTo(90f)

        // Contrast: legacy flat-bag gave outer = 100.
        val mpPadBeforeLegacy = MeasurePass()
        padBeforeFill.measure(pcLegacy, 0f, 200f, 0f, 200f, mpPadBeforeLegacy)
        assertThat(mpPadBeforeLegacy.get(padBeforeFill).w).isEqualTo(100f)

        // fillMaxWidth(0.5).padding(10) inside [0, 200]:
        // Compose / compositional: outer fill = 100 -> inner = 100 - 20 = 80.
        val fillBeforePad =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.FILL, 0.5f),
                    PaddingModifierOperation(10f, 0f, 10f, 0f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
            )
        val mpFillBeforeComp = MeasurePass()
        fillBeforePad.measure(pcComp, 0f, 200f, 0f, 200f, mpFillBeforeComp)
        assertThat(mpFillBeforeComp.get(fillBeforePad).w).isEqualTo(100f)
        assertThat(fillBeforePad.componentModifiers.layoutContentWidth).isEqualTo(80f)
    }

    @Test
    fun paddingBeforeWidthIn_vs_widthInBeforePadding() {
        val (_, _, pc) = makeContexts()

        // padding(10).widthIn(50, 100): inner min = 50 -> outer = 50 + 20 = 70.
        val padBeforeWidthIn =
            buildBox(
                1,
                listOf(
                    PaddingModifierOperation(10f, 0f, 10f, 0f),
                    WidthInModifierOperation(50f, 100f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f),
                ),
            )
        val mp1 = MeasurePass()
        padBeforeWidthIn.measure(pc, 0f, 300f, 0f, 300f, mp1)
        assertThat(mp1.get(padBeforeWidthIn).w).isEqualTo(70f)
        assertThat(padBeforeWidthIn.componentModifiers.layoutContentWidth).isEqualTo(50f)

        // widthIn(50, 100).padding(10): outer min = 50 -> inner = 50 - 20 = 30.
        val widthInBeforePad =
            buildBox(
                2,
                listOf(
                    WidthInModifierOperation(50f, 100f),
                    PaddingModifierOperation(10f, 0f, 10f, 0f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f),
                ),
            )
        val mp2 = MeasurePass()
        widthInBeforePad.measure(pc, 0f, 300f, 0f, 300f, mp2)
        assertThat(mp2.get(widthInBeforePad).w).isEqualTo(50f)
        assertThat(widthInBeforePad.componentModifiers.layoutContentWidth).isEqualTo(30f)
    }

    @Test
    fun chainedWidthModifiers_outerConstrainsInner() {
        val (_, _, pc) = makeContexts()

        // Compose: width(100).width(50) -> 100 (outer constrains inner).
        val chainedExact =
            buildBox(
                1,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f),
                ),
            )
        val mp1 = MeasurePass()
        chainedExact.measure(pc, 0f, 400f, 0f, 400f, mp1)
        assertThat(mp1.get(chainedExact).w).isEqualTo(100f)

        // Compose: widthIn(0, 80).width(100) -> 80.
        val narrowed =
            buildBox(
                2,
                listOf(
                    WidthInModifierOperation(0f, 80f),
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f),
                ),
            )
        val mp2 = MeasurePass()
        narrowed.measure(pc, 0f, 400f, 0f, 400f, mp2)
        assertThat(mp2.get(narrowed).w).isEqualTo(80f)

        // Compose: padding(left=20).width(50).widthIn(100, 200) -> 20 + 50 = 70.
        val padWidthWidthIn =
            buildBox(
                3,
                listOf(
                    PaddingModifierOperation(20f, 0f, 0f, 0f),
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                    WidthInModifierOperation(100f, 200f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f),
                ),
            )
        val mp3 = MeasurePass()
        padWidthWidthIn.measure(pc, 0f, 400f, 0f, 400f, mp3)
        assertThat(mp3.get(padWidthWidthIn).w).isEqualTo(70f)
        assertThat(padWidthWidthIn.componentModifiers.layoutContentWidth).isEqualTo(50f)
    }

    @Test
    fun requiredWidthOverflow_coercesOuterAndCentersViaApparentToRealOffset() {
        val (_, _, pc) = makeContexts()

        val bg = BackgroundModifierOperation(0, 0, 0, 0, 1f, 0f, 0f, 1f, 0)
        val child =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f),
                ),
            )
        val box =
            buildBox(
                1,
                listOf(
                    DimensionConstraintsModifierOperation(
                        DimensionConstraintsModifierOperation.REQUIRED_HORIZONTAL_CONSTRAINTS,
                        150f,
                        150f,
                    ),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                    bg,
                ),
                children = listOf(child),
                hAlign = BoxLayout.CENTER,
                vAlign = BoxLayout.TOP,
            )

        val mp = MeasurePass()
        box.measure(pc, 0f, 100f, 0f, 100f, mp)

        // Parent-visible width coerced to [0, 100] -> 100; real content = 150 centered at x = -25.
        assertThat(mp.get(box).w).isEqualTo(100f)
        assertThat(box.componentModifiers.layoutContentWidth).isEqualTo(150f)
        assertThat(box.componentModifiers.layoutContentOriginX).isEqualTo(-25f)

        // Background placed after requiredWidthIn receives the 150x40 frame shifted to x = -25.
        val bgFrame = FloatArray(4)
        box.componentModifiers.getLayoutFrame(2, bgFrame)
        assertThat(bgFrame).isEqualTo(floatArrayOf(-25f, 0f, 150f, 40f))

        // Child centered in 150px inner content -> local x = 50 (visual x = -25 + 50 = 25).
        assertThat(mp.get(child).x).isEqualTo(50f)
    }

    @Test
    fun widthThenRequiredWidthIn_coercesIntoOuterWidthAndCenters() {
        val (_, _, pc) = makeContexts()

        // width(100).requiredWidthIn(400, 500) -> outer = 100, content = 400, originX = -150.
        val expand =
            buildBox(
                1,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                    DimensionConstraintsModifierOperation(
                        DimensionConstraintsModifierOperation.REQUIRED_HORIZONTAL_CONSTRAINTS,
                        400f,
                        500f,
                    ),
                ),
            )
        val mp1 = MeasurePass()
        expand.measure(pc, 0f, 1000f, 0f, 1000f, mp1)
        assertThat(mp1.get(expand).w).isEqualTo(100f)
        assertThat(expand.componentModifiers.layoutContentWidth).isEqualTo(400f)
        assertThat(expand.componentModifiers.layoutContentOriginX).isEqualTo(-150f)

        // width(800).requiredWidthIn(400, 500) with a 600px child -> inner clamps 600 to
        // [400, 500] = 500, centered at +150.
        val wideChild =
            buildBox(
                3,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 600f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                ),
            )
        val shrink =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 800f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                    DimensionConstraintsModifierOperation(
                        DimensionConstraintsModifierOperation.REQUIRED_HORIZONTAL_CONSTRAINTS,
                        400f,
                        500f,
                    ),
                ),
                children = listOf(wideChild),
            )
        val mp2 = MeasurePass()
        shrink.measure(pc, 0f, 1000f, 0f, 1000f, mp2)
        assertThat(mp2.get(shrink).w).isEqualTo(800f)
        assertThat(shrink.componentModifiers.layoutContentWidth).isEqualTo(500f)
        assertThat(shrink.componentModifiers.layoutContentOriginX).isEqualTo(150f)
    }

    @Test
    fun offsetBeforeClickable_vs_clickableBeforeOffset() {
        val (doc, rc, pc) = makeContexts()

        var hitsA = 0
        val clickA =
            object : ClickModifierOperation() {
                override fun onClick(
                    context: RemoteContext,
                    document: CoreDocument,
                    component: Component,
                    x: Float,
                    y: Float,
                ): Boolean {
                    hitsA++
                    return true
                }
            }
        // offset(20, 0).clickable.size(40, 40) -> clickable rect is [20, 60) x [0, 40).
        val boxA =
            buildBox(
                1,
                listOf(
                    OffsetModifierOperation(20f, 0f),
                    clickA,
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
            )

        var hitsB = 0
        val clickB =
            object : ClickModifierOperation() {
                override fun onClick(
                    context: RemoteContext,
                    document: CoreDocument,
                    component: Component,
                    x: Float,
                    y: Float,
                ): Boolean {
                    hitsB++
                    return true
                }
            }
        // clickable.offset(20, 0).size(40, 40) -> clickable rect is [0, 40) x [0, 40).
        val boxB =
            buildBox(
                2,
                listOf(
                    clickB,
                    OffsetModifierOperation(20f, 0f),
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
            )

        val mp = MeasurePass()
        boxA.measure(pc, 0f, 200f, 0f, 200f, mp)
        boxA.layout(rc, mp)
        boxB.measure(pc, 0f, 200f, 0f, 200f, mp)
        boxB.layout(rc, mp)

        // Tap at (10, 20): misses boxA ([20, 60)), hits boxB ([0, 40)).
        assertThat(boxA.onClick(rc, doc, 10f, 20f)).isFalse()
        assertThat(hitsA).isEqualTo(0)
        assertThat(boxB.onClick(rc, doc, 10f, 20f)).isTrue()
        assertThat(hitsB).isEqualTo(1)

        // Tap at (50, 20): hits boxA ([20, 60)), misses boxB ([0, 40)).
        assertThat(boxA.onClick(rc, doc, 50f, 20f)).isTrue()
        assertThat(hitsA).isEqualTo(1)
        assertThat(boxB.onClick(rc, doc, 50f, 20f)).isFalse()
        assertThat(hitsB).isEqualTo(1)
    }

    @Test
    fun dynamicOffsetUpdatesLiveHitRectWithoutRelayout() {
        val (doc, rc, pc) = makeContexts()
        var hits = 0
        val click =
            object : ClickModifierOperation() {
                override fun onClick(
                    context: RemoteContext,
                    document: CoreDocument,
                    component: Component,
                    x: Float,
                    y: Float,
                ): Boolean {
                    hits++
                    return true
                }
            }
        val offsetOp = OffsetModifierOperation(0f, 0f)
        val box =
            buildBox(
                1,
                listOf(
                    offsetOp,
                    click,
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
            )
        val mp = MeasurePass()
        box.measure(pc, 0f, 200f, 0f, 200f, mp)
        box.layout(rc, mp)

        assertThat(box.onClick(rc, doc, 10f, 10f)).isTrue()
        assertThat(box.onClick(rc, doc, 90f, 10f)).isFalse()

        // Mutate offset without re-measuring (simulating an animating ComponentValue offset).
        offsetOp.setX(80f)
        assertThat(box.onClick(rc, doc, 10f, 10f)).isFalse()
        assertThat(box.onClick(rc, doc, 90f, 10f)).isTrue()
        assertThat(hits).isEqualTo(2)
    }

    @Test
    fun clickDecorator_receivesExactPaddedCoordinatorFrame() {
        val (_, rc, pc) = makeContexts()
        var laidOutW = -1f
        var laidOutH = -1f
        val click =
            object : ClickModifierOperation() {
                override fun layout(
                    context: RemoteContext,
                    component: Component,
                    width: Float,
                    height: Float,
                ) {
                    laidOutW = width
                    laidOutH = height
                    super.layout(context, component, width, height)
                }
            }
        val box =
            buildBox(
                1,
                listOf(
                    PaddingModifierOperation(10f, 10f, 10f, 10f),
                    click,
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 80f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
            )
        val mp = MeasurePass()
        box.measure(pc, 0f, 200f, 0f, 200f, mp)
        box.layout(rc, mp)

        assertThat(mp.get(box).w).isEqualTo(100f)
        assertThat(mp.get(box).h).isEqualTo(60f)
        // ClickModifierOperation sits after padding(10) and before size(80, 40) -> frame is 80x40.
        assertThat(laidOutW).isEqualTo(80f)
        assertThat(laidOutH).isEqualTo(40f)
        val frame = FloatArray(4)
        box.componentModifiers.getLayoutFrame(1, frame)
        assertThat(frame).isEqualTo(floatArrayOf(10f, 10f, 80f, 40f))
    }

    @Test
    fun singlePassScroll_measuresOnceAndPropagatesFiniteViewport() {
        val (_, _, pc) = makeContexts()
        var child1Measures = 0
        var child2Measures = 0

        val viewportChild =
            buildCountingBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                    HeightModifierOperation(
                        DimensionModifierOperation.Type.FILL_PARENT_MAX_HEIGHT,
                        0.5f,
                    ),
                ),
            ) {
                child1Measures++
            }
        val tallChild =
            buildCountingBox(
                3,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 1000f),
                ),
            ) {
                child2Measures++
            }

        val scrollOp = ScrollModifierOperation(0, 0f, 0f, 0f)
        val col =
            ColumnLayout(null, 1, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 0f)
        col.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 300f))
        col.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        col.mList.add(scrollOp)
        viewportChild.setParent(col)
        tallChild.setParent(col)
        col.mList.add(viewportChild)
        col.mList.add(tallChild)
        col.inflate()

        val mp = MeasurePass()
        col.measure(pc, 0f, 500f, 0f, 500f, mp)

        // Single-pass scroll: each child is measured EXACTLY ONCE!
        assertThat(child1Measures).isEqualTo(1)
        assertThat(child2Measures).isEqualTo(1)
        // Host viewport is 200; fillParentMaxHeight(0.5) = 100; total content = 1100.
        assertThat(mp.get(col).w).isEqualTo(300f)
        assertThat(mp.get(col).h).isEqualTo(200f)
        assertThat(col.componentModifiers.layoutContentHeight).isEqualTo(1100f)
        assertThat(mp.get(viewportChild).h).isEqualTo(100f)
        assertThat(mp.get(tallChild).h).isEqualTo(1000f)
        assertThat(scrollOp.contentHeight()).isEqualTo(1100f)
    }

    @Test
    fun singlePassScroll2_measuresOnceAndPropagatesFiniteViewport() {
        val (_, _, pc) = makeContexts()
        var child1Measures = 0
        var child2Measures = 0

        val viewportChild =
            buildCountingBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                    HeightModifierOperation(
                        DimensionModifierOperation.Type.FILL_PARENT_MAX_HEIGHT,
                        0.5f,
                    ),
                ),
            ) {
                child1Measures++
            }
        val tallChild =
            buildCountingBox(
                3,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 1000f),
                ),
            ) {
                child2Measures++
            }

        val scrollOp2 = ScrollModifierOperation2(0, 0f, 0f, 0f)
        val col =
            ColumnLayout(null, 1, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 0f)
        col.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 300f))
        col.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        col.mList.add(scrollOp2)
        viewportChild.setParent(col)
        tallChild.setParent(col)
        col.mList.add(viewportChild)
        col.mList.add(tallChild)
        col.inflate()

        val mp = MeasurePass()
        col.measure(pc, 0f, 500f, 0f, 500f, mp)

        assertThat(child1Measures).isEqualTo(1)
        assertThat(child2Measures).isEqualTo(1)
        assertThat(mp.get(col).w).isEqualTo(300f)
        assertThat(mp.get(col).h).isEqualTo(200f)
        assertThat(col.componentModifiers.layoutContentHeight).isEqualTo(1100f)
        assertThat(mp.get(viewportChild).h).isEqualTo(100f)
        assertThat(mp.get(tallChild).h).isEqualTo(1000f)
        assertThat(scrollOp2.contentHeight()).isEqualTo(1100f)
    }

    @Test
    fun chainStatePool_reusedAcrossDocumentsAndZeroModifiersSkipFrameArray() {
        val doc = CoreDocument().apply { setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE) }
        val rc = HeadlessRemoteContext().apply { setDocument(doc) }
        val pc =
            mock<PaintContext> {
                on { context } doReturn rc
                on { getDensity() } doReturn 1f
                on { getMeasureVersion() } doReturn LayoutManager.COMPOSITIONAL_MEASURE
            }
        rc.setPaintContext(pc)

        // Measure doc 1 (depth 2) on rc; its ChainStates should return to rc's pool.
        val doc1Child = buildBox(2, emptyList())
        val doc1Parent = buildBox(1, emptyList(), children = listOf(doc1Child))
        doc1Parent.measure(pc, 0f, 300f, 0f, 300f, MeasurePass())

        assertThat(doc1Child.componentModifiers.hasLayoutFrames()).isTrue()

        // Pop the pooled ChainState returned after doc 1, push it back, measure a completely
        // separate doc 2 on the same RemoteContext, and verify the same instance is reused.
        val pooledFromDoc1 = rc.obtainCompositionalChainState()
        rc.recycleCompositionalChainState(pooledFromDoc1)

        val doc2Box = buildBox(10, emptyList())
        doc2Box.measure(pc, 0f, 200f, 0f, 200f, MeasurePass())

        val afterDoc2 = rc.obtainCompositionalChainState()
        assertThat(afterDoc2).isSameInstanceAs(pooledFromDoc1)
        rc.recycleCompositionalChainState(afterDoc2)
    }
}
