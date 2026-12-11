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
import androidx.compose.remote.core.PaintOperation
import androidx.compose.remote.core.RemoteClock
import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.WireBuffer
import androidx.compose.remote.core.operations.BitmapData
import androidx.compose.remote.core.operations.ComponentValue
import androidx.compose.remote.core.operations.DrawContent
import androidx.compose.remote.core.operations.FloatExpression
import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.core.operations.layout.animation.AnimationSpec
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.CollapsibleRowLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.CoreText
import androidx.compose.remote.core.operations.layout.managers.FitBoxLayout
import androidx.compose.remote.core.operations.layout.managers.FlowLayout
import androidx.compose.remote.core.operations.layout.managers.ImageLayout
import androidx.compose.remote.core.operations.layout.managers.LayoutManager
import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.core.operations.layout.managers.policies.CompositionalMeasurePolicy
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasurePool
import androidx.compose.remote.core.operations.layout.measure.MeasurePass
import androidx.compose.remote.core.operations.layout.modifiers.AlignByModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.BackgroundModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.DimensionConstraintsModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.DrawContentOperation
import androidx.compose.remote.core.operations.layout.modifiers.HeightModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.OffsetModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.PaddingModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ScrollModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ScrollModifierOperation2
import androidx.compose.remote.core.operations.layout.modifiers.WidthInModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.WidthModifierOperation
import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression
import androidx.compose.remote.core.operations.utilities.ImageScaling
import androidx.compose.remote.core.operations.utilities.easing.GeneralEasing
import androidx.compose.remote.core.testing.HeadlessRemoteContext
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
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

    @Test
    fun preMeasureComponentValue_feedsChildWidthInOnFirstPass() {
        val doc = CoreDocument().apply { setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE) }
        val rc =
            HeadlessRemoteContext().apply {
                setDocument(doc)
                setDensity(1f)
            }
        val pc =
            mock<PaintContext> {
                on { context } doReturn rc
                on { getDensity() } doReturn 1f
                on { getDensityBehavior() } doReturn CoreDocument.DENSITY_BEHAVIOR_PIXELS
                on { getMeasureVersion() } doReturn LayoutManager.COMPOSITIONAL_MEASURE
            }
        rc.setPaintContext(pc)

        val widthVarId = 42
        val halfWidthVarId = 43
        rc.loadFloat(widthVarId, 0f)
        rc.loadFloat(halfWidthVarId, 0f)

        val childLeaf =
            buildBox(
                3,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 300f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
            )
        val widthInOp = WidthInModifierOperation(0f, Utils.asNan(halfWidthVarId))
        val childRow =
            RowLayout(null, 2, -1, 0f, 0f, 0f, 0f, RowLayout.CENTER, RowLayout.CENTER, 0f).apply {
                mList.add(widthInOp)
                childLeaf.setParent(this)
                mList.add(childLeaf)
                inflate()
            }
        widthInOp.registerListening(rc)

        val compVal = ComponentValue(ComponentValue.WIDTH, 1, widthVarId)
        val halfExpr =
            FloatExpression(
                halfWidthVarId,
                floatArrayOf(Utils.asNan(widthVarId), 0.5f, AnimatedFloatExpression.MUL),
                null,
            )
        halfExpr.registerListening(rc)

        val parentBox =
            BoxLayout(null, 1, -1, 0f, 0f, 0f, 0f, BoxLayout.CENTER, BoxLayout.CENTER).apply {
                mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 100f))
                mList.add(compVal)
                mList.add(halfExpr)
                childRow.setParent(this)
                mList.add(childRow)
                inflate()
            }
        parentBox.addComponentValue(compVal)

        val mp = MeasurePass()
        parentBox.measure(pc, 0f, 500f, 0f, 260f, mp)

        // Parent width = 500 -> ComponentValue updates before measuring childRow -> widthIn max
        // evaluates to 250 on the very first pass instead of collapsing to 0.
        assertThat(mp.get(parentBox).w).isEqualTo(500f)
        assertThat(mp.get(childRow).w).isEqualTo(250f)
        assertThat(mp.get(childLeaf).w).isEqualTo(250f)
    }

    @Test
    fun dynamicWidthInUpdate_invalidatesOwnerMeasure() {
        val doc = CoreDocument().apply { setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE) }
        val rc =
            HeadlessRemoteContext().apply {
                setDocument(doc)
                setDensity(1f)
            }
        val maxVarId = 50
        rc.loadFloat(maxVarId, 100f)

        val widthIn = WidthInModifierOperation(0f, Utils.asNan(maxVarId))
        val box = buildBox(1, listOf(widthIn))
        widthIn.registerListening(rc)
        widthIn.updateVariables(rc)
        box.mNeedsMeasure = false

        rc.loadFloat(maxVarId, 180f)
        widthIn.updateVariables(rc)

        assertThat(widthIn.max).isEqualTo(180f)
        assertThat(box.mNeedsMeasure).isTrue()
    }

    @Test
    fun intrinsicMinHeight_withDownstreamPaddingAndWrappedText_includesPaddingAndMeasuresText() {
        val doc = CoreDocument().apply { setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE) }
        val rc = HeadlessRemoteContext().apply { setDocument(doc) }
        val textId = 60
        rc.loadText(textId, "Long wrapped paragraph")
        val pc =
            mock<PaintContext> {
                on { context } doReturn rc
                on { getDensity() } doReturn 1f
                on { getDensityBehavior() } doReturn CoreDocument.DENSITY_BEHAVIOR_PIXELS
                on { getMeasureVersion() } doReturn LayoutManager.COMPOSITIONAL_MEASURE
                on { getTextBounds(any(), any(), any(), any(), any()) } doAnswer
                    { inv ->
                        val bounds = inv.getArgument<FloatArray>(4)
                        bounds[0] = 0f
                        bounds[1] = -20f
                        bounds[2] = 400f // Forces wrapping at narrower column widths
                        bounds[3] = 0f
                        Unit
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
                    { inv ->
                        val maxW = inv.getArgument<Float>(6)
                        val lines = if (maxW < 200f) 4 else 1
                        object :
                            androidx.compose.remote.core.RcPlatformServices.ComputedTextLayout {
                            override fun getWidth(): Float = minOf(maxW, 120f)

                            override fun getHeight(): Float = lines * 20f

                            override fun getVisibleLineCount(): Int = lines

                            override fun isHyphenatedText(): Boolean = false
                        }
                    }
            }
        rc.setPaintContext(pc)

        val coreText =
            CoreText(
                null,
                4,
                -1,
                textId,
                0xFF000000.toInt(),
                -1,
                16f,
                -1f,
                -1f,
                0,
                400f,
                -1,
                CoreText.TEXT_ALIGN_LEFT,
                CoreText.OVERFLOW_CLIP,
                Integer.MAX_VALUE,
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
        coreText.inflate()
        coreText.registerListening(rc)
        coreText.markDirty()

        val textCol =
            ColumnLayout(null, 3, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 0f)
                .apply {
                    mList.add(WidthModifierOperation(DimensionModifierOperation.Type.WEIGHT, 1f))
                    mList.add(PaddingModifierOperation(8f, 8f, 8f, 8f))
                    coreText.setParent(this)
                    mList.add(coreText)
                    inflate()
                }
        val divider =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 2f),
                    HeightModifierOperation(DimensionModifierOperation.Type.FILL),
                ),
            )
        val row =
            RowLayout(null, 1, -1, 0f, 0f, 0f, 0f, RowLayout.START, RowLayout.TOP, 0f).apply {
                mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                mList.add(HeightModifierOperation(DimensionModifierOperation.Type.INTRINSIC_MIN))
                mList.add(PaddingModifierOperation(0f, 0f, 0f, 4f))
                divider.setParent(this)
                textCol.setParent(this)
                mList.add(divider)
                mList.add(textCol)
                inflate()
            }

        val mp = MeasurePass()
        row.measure(pc, 0f, 200f, 0f, 500f, mp)

        // Allocated column width = 200 - 2 = 198; inner text width = 198 - 16 = 182 < 200 -> 4
        // lines = 80px. Column height = 80 + 16 = 96px. Row height = 96 + 4 (bottom pad) = 100px.
        // Divider fills the 96px inner row height without stretching to 500px or collapsing to 0.
        assertThat(mp.get(coreText).h).isEqualTo(80f)
        assertThat(mp.get(textCol).h).isEqualTo(96f)
        assertThat(mp.get(divider).h).isEqualTo(96f)
        assertThat(mp.get(row).h).isEqualTo(100f)
    }

    @Test
    fun drawWithContent_appliesPrecedingOffsetWithoutDoubleOffsettingContent() {
        val doc = CoreDocument().apply { setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE) }
        val rc = HeadlessRemoteContext().apply { setDocument(doc) }
        var curX = 0f
        var curY = 0f
        val stack = ArrayDeque<Pair<Float, Float>>()
        var drawWithContentOrigin: Pair<Float, Float>? = null
        var childDrawOrigin: Pair<Float, Float>? = null

        val pc =
            mock<PaintContext> {
                on { context } doReturn rc
                on { getDensity() } doReturn 1f
                on { getDensityBehavior() } doReturn CoreDocument.DENSITY_BEHAVIOR_PIXELS
                on { getMeasureVersion() } doReturn LayoutManager.COMPOSITIONAL_MEASURE
                on { save() } doAnswer
                    {
                        stack.addLast(curX to curY)
                        Unit
                    }
                on { restore() } doAnswer
                    {
                        val saved = stack.removeLast()
                        curX = saved.first
                        curY = saved.second
                        Unit
                    }
                on { translate(any(), any()) } doAnswer
                    { inv ->
                        curX += inv.getArgument<Float>(0)
                        curY += inv.getArgument<Float>(1)
                        Unit
                    }
            }
        rc.setPaintContext(pc)

        val innerChild =
            object : BoxLayout(null, 2, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP) {
                    override fun paintingComponent(context: PaintContext) {
                        childDrawOrigin = (curX + mX) to (curY + mY)
                    }
                }
                .apply {
                    mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 15f))
                    mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 15f))
                    inflate()
                }

        val outerBox =
            buildBox(
                1,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 60f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 60f),
                    OffsetModifierOperation(10f, 10f),
                    PaddingModifierOperation(12f, 12f, 12f, 12f),
                    DrawContentOperation(),
                ),
                children = listOf(innerChild),
            )

        val drawContent = DrawContent().apply { setComponent(outerBox) }
        val canvasOps =
            CanvasOperations().apply {
                mList.add(
                    object : PaintOperation() {
                        override fun paint(context: PaintContext) {
                            // Mirrors RemoteComposeNode: translates by preceding padding (12, 12),
                            // draws, then backs out (-12, -12) around drawContent().
                            context.save()
                            context.translate(12f, 12f)
                            drawWithContentOrigin = curX to curY
                            context.translate(-12f, -12f)
                            drawContent.paint(context)
                            context.translate(12f, 12f)
                            context.restore()
                        }

                        override fun write(buffer: androidx.compose.remote.core.WireBuffer) {}

                        override fun serialize(
                            serializer: androidx.compose.remote.core.serialize.MapSerializer
                        ) {}
                    }
                )
            }
        canvasOps.setComponent(outerBox)

        val mp = MeasurePass()
        outerBox.measure(pc, 0f, 200f, 0f, 200f, mp)
        outerBox.layout(rc, mp)
        rc.mode = RemoteContext.ContextMode.PAINT
        outerBox.paint(pc)

        // Both drawWithContent (after padding) and innerChild see offset(10,10) + padding(12,12).
        assertThat(drawWithContentOrigin).isEqualTo(22f to 22f)
        assertThat(childDrawOrigin).isEqualTo(22f to 22f)
    }

    @Test
    fun boxLayout_skipsMeasuringAndPlacingGoneChildrenUnderCompositional() {
        val (_, _, pc) = makeContexts()
        var goneMeasured = false
        val goneChild =
            object : BoxLayout(null, 2, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP) {
                    override fun measure(
                        context: PaintContext,
                        minWidth: Float,
                        maxWidth: Float,
                        minHeight: Float,
                        maxHeight: Float,
                        measure: MeasurePass,
                    ) {
                        goneMeasured = true
                        super.measure(context, minWidth, maxWidth, minHeight, maxHeight, measure)
                    }
                }
                .apply {
                    mVisibility = Component.Visibility.GONE
                    setScheduledVisibility(Component.Visibility.GONE)
                    mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
                    mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 100f))
                    inflate()
                }
        val activeChild =
            buildBox(
                3,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 30f),
                ),
            )
        val box =
            BoxLayout(null, 1, -1, 0f, 0f, 0f, 0f, BoxLayout.CENTER, BoxLayout.CENTER).apply {
                goneChild.setParent(this)
                activeChild.setParent(this)
                mList.add(goneChild)
                mList.add(activeChild)
                inflate()
            }

        val mp = MeasurePass()
        box.measure(pc, 0f, 300f, 0f, 300f, mp)

        assertThat(goneMeasured).isFalse()
        assertThat(mp.get(box).w).isWithin(0.01f).of(40f)
        assertThat(mp.get(box).h).isWithin(0.01f).of(30f)
        assertThat(mp.get(goneChild).isGone).isTrue()
        assertThat(mp.get(goneChild).w).isWithin(0.01f).of(0f)
        assertThat(mp.get(goneChild).h).isWithin(0.01f).of(0f)
    }

    @Test
    fun coreTextAndImageLayout_paintUsesLiveContentOriginAndContentSize() {
        val doc = CoreDocument().apply { setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE) }
        val rc =
            HeadlessRemoteContext().apply {
                setDocument(doc)
                setDensity(1f)
            }
        val textId = 71
        val bmpId = 72
        rc.loadText(textId, "Hi")
        rc.putObject(bmpId, BitmapData(bmpId, 20, 10, ByteArray(20 * 10 * 4)))

        var curX = 0f
        var curY = 0f
        val stack = ArrayDeque<Pair<Float, Float>>()
        var textDrawOrigin: Pair<Float, Float>? = null
        var imgClip: FloatArray? = null
        var imgDrawOrigin: Pair<Float, Float>? = null
        val pc =
            mock<PaintContext> {
                on { context } doReturn rc
                on { getDensity() } doReturn 1f
                on { getDensityBehavior() } doReturn CoreDocument.DENSITY_BEHAVIOR_PIXELS
                on { getMeasureVersion() } doReturn LayoutManager.COMPOSITIONAL_MEASURE
                on { save() } doAnswer
                    {
                        stack.addLast(curX to curY)
                        Unit
                    }
                on { restore() } doAnswer
                    {
                        val s = stack.removeLast()
                        curX = s.first
                        curY = s.second
                        Unit
                    }
                on { translate(any(), any()) } doAnswer
                    { inv ->
                        curX += inv.getArgument<Float>(0)
                        curY += inv.getArgument<Float>(1)
                        Unit
                    }
                on { clipRect(any(), any(), any(), any()) } doAnswer
                    { inv ->
                        imgClip =
                            floatArrayOf(
                                inv.getArgument<Float>(0),
                                inv.getArgument<Float>(1),
                                inv.getArgument<Float>(2),
                                inv.getArgument<Float>(3),
                            )
                        Unit
                    }
                on { getTextBounds(any(), any(), any(), any(), any()) } doAnswer
                    { inv ->
                        val b = inv.getArgument<FloatArray>(4)
                        b[0] = 0f
                        b[1] = -16f
                        b[2] = 20f
                        b[3] = 4f
                        Unit
                    }
                on {
                    drawTextRun(any(), any(), any(), any(), any(), any(), any(), any())
                } doAnswer
                    {
                        textDrawOrigin = curX to curY
                        Unit
                    }
                on {
                    drawBitmap(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
                } doAnswer
                    {
                        imgDrawOrigin = curX to curY
                        Unit
                    }
            }
        rc.setPaintContext(pc)

        // CoreText with offset(15, 7) + padding(8, 4, 8, 4) + negative padding(-5) sanitized to 0
        val coreText =
            CoreText(
                    null,
                    10,
                    -1,
                    textId,
                    0xFF000000.toInt(),
                    -1,
                    16f,
                    -1f,
                    -1f,
                    0,
                    400f,
                    -1,
                    CoreText.TEXT_ALIGN_LEFT,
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
                .apply {
                    mList.add(OffsetModifierOperation(15f, 7f))
                    mList.add(PaddingModifierOperation(8f, 4f, 8f, 4f))
                    mList.add(PaddingModifierOperation(-5f, -3f, -5f, -3f))
                    inflate()
                    markDirty()
                }
        val mp1 = MeasurePass()
        coreText.measure(pc, 0f, 200f, 0f, 100f, mp1)
        coreText.layout(rc, mp1)
        rc.mode = RemoteContext.ContextMode.PAINT
        coreText.paint(pc)
        assertThat(textDrawOrigin).isEqualTo(23f to 11f)
        assertThat(coreText.paddingLeft).isWithin(0.01f).of(8f)

        // ImageLayout with offset(12, 6) + requiredWidth(100) overflowing 60px parent -> centers
        // (-20)
        val image =
            ImageLayout(null, 11, -1, bmpId, ImageScaling.SCALE_FIT, 1f).apply {
                mList.add(OffsetModifierOperation(12f, 6f))
                mList.add(
                    DimensionConstraintsModifierOperation(
                        DimensionConstraintsModifierOperation.REQUIRED_HORIZONTAL_CONSTRAINTS,
                        100f,
                        100f,
                    )
                )
                mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f))
                inflate()
            }
        val mp2 = MeasurePass()
        image.measure(pc, 0f, 60f, 0f, 100f, mp2)
        image.layout(rc, mp2)
        image.paint(pc)
        // Outer width = 60, inner required width = 100 -> centering (-20) + offset(12) = -8
        assertThat(imgDrawOrigin).isEqualTo(-8f to 6f)
        assertThat(imgClip!![2]).isWithin(0.01f).of(100f)
        assertThat(imgClip!![3]).isWithin(0.01f).of(40f)
    }

    @Test
    fun componentAnimation_frozenDelayHoldsInterruptedAlphaAndIgnoresStaleGeomTrack() {
        val doc = CoreDocument().apply { setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE) }
        val rc = HeadlessRemoteContext().apply { setDocument(doc) }
        var saveLayerCalls = 0
        var directPaintCalls = 0
        val pc =
            mock<PaintContext> {
                on { context } doReturn rc
                on { getDensity() } doReturn 1f
                on { getDensityBehavior() } doReturn CoreDocument.DENSITY_BEHAVIOR_PIXELS
                on { getMeasureVersion() } doReturn LayoutManager.COMPOSITIONAL_MEASURE
                on { isAnimationEnabled() } doReturn true
                on { saveLayer(any(), any(), any(), any()) } doAnswer
                    {
                        saveLayerCalls++
                        Unit
                    }
            }
        rc.setPaintContext(pc)

        val spec =
            AnimationSpec(
                1,
                200f, // motionDuration = 200ms
                GeneralEasing.CUBIC_LINEAR,
                400f, // visibilityDuration = 400ms
                GeneralEasing.CUBIC_LINEAR,
                AnimationSpec.ANIMATION.FADE_IN,
                AnimationSpec.ANIMATION.FADE_OUT,
                0,
                0,
                AnimationSpec.SEQUENCE.AFTER,
                AnimationSpec.SEQUENCE.CONCURRENT,
            )
        val box =
            object : BoxLayout(null, 1, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP) {
                    override fun paintingComponent(context: PaintContext) {
                        directPaintCalls++
                    }
                }
                .apply {
                    setAnimationSpec(spec)
                    inflate()
                }

        fun applyFrame(nowMs: Long, x: Float, vis: Int) {
            rc.currentTime = nowMs
            val mp = MeasurePass()
            mp.get(box).apply {
                this.x = x
                this.y = 0f
                this.w = 80f
                this.h = 40f
                this.visibility = vis
            }
            box.layout(rc, mp)
        }

        // 1. Mount at t=0, start geom anim [0 -> 50] at t=0 (finishes at t=200), then fade out at
        //    t=500 (long after geom finished!), then reverse to VISIBLE with AFTER enter at t=700.
        applyFrame(0L, 0f, Component.Visibility.VISIBLE)
        applyFrame(0L, 50f, Component.Visibility.VISIBLE)
        applyFrame(500L, 50f, Component.Visibility.GONE)
        // At t=700 (halfway through 400ms fade-out), alpha = 0.5 -> reverse to VISIBLE (AFTER)
        applyFrame(700L, 50f, Component.Visibility.VISIBLE)

        // Because the old geom track finished at t=200, AFTER delay MUST use motionDuration
        // (200ms),
        // NOT stale (200 - 700 = 0ms). At t=800 (mid frozen delay), presentedAlpha holds 0.5 and
        // painting MUST saveLayer at 0.5 instead of dropping to 0!
        rc.currentTime = 800L
        box.mComponentAnimation!!.evaluate(800L)
        assertThat(box.mComponentAnimation!!.presentedAlpha).isWithin(0.01f).of(0.5f)
        saveLayerCalls = 0
        directPaintCalls = 0
        box.mComponentAnimation!!.paint(pc)
        assertThat(saveLayerCalls).isEqualTo(1)
        assertThat(directPaintCalls).isEqualTo(1)
    }

    @Test
    fun fitBox_rejectsSelfHiddenCollapsibleCandidateAndFallsBackToNext() {
        val (doc, rc, pc) = makeContexts()
        doc.setOptimizationLevel(CoreDocument.OPTIMIZATION_ALL)
        // Candidate 1: CollapsibleRow whose single 150px child cannot fit in 100px -> self-hides!
        val bigLeaf =
            buildBox(
                20,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 150f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 30f),
                ),
            )
        val collapsible =
            CollapsibleRowLayout(null, 2, -1, 0f, 0f, 0f, 0f, RowLayout.START, RowLayout.TOP, 0f)
                .apply {
                    bigLeaf.setParent(this)
                    mList.add(bigLeaf)
                    inflate()
                }
        // Candidate 2: Compact 60x30 fallback that DOES fit inside 100px!
        val fallback =
            buildBox(
                3,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 60f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 30f),
                ),
            )
        val fitBox =
            FitBoxLayout(null, 1, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP).apply {
                collapsible.setParent(this)
                fallback.setParent(this)
                mList.add(collapsible)
                mList.add(fallback)
                inflate()
            }

        // Pass 1 (narrow): collapsible self-hides -> fallback (60x30) is selected.
        val mp = MeasurePass()
        fitBox.measure(pc, 0f, 100f, 0f, 100f, mp)
        fitBox.layout(rc, mp)
        assertThat(mp.get(collapsible).isGone).isTrue()
        assertThat(mp.get(fallback).isGone).isFalse()
        assertThat(mp.get(fitBox).w).isWithin(0.01f).of(60f)
        assertThat(mp.get(fitBox).h).isWithin(0.01f).of(30f)

        // Pass 2 (same narrow width, collapsible hits constraint cache): still rejects self-hidden!
        fitBox.mNeedsMeasure = true
        collapsible.mNeedsMeasure = false
        fitBox.measure(pc, 0f, 100f, 0f, 100f, mp)
        fitBox.layout(rc, mp)
        assertThat(mp.get(collapsible).isGone).isTrue()
        assertThat(mp.get(fallback).isGone).isFalse()
        assertThat(mp.get(fitBox).w).isWithin(0.01f).of(60f)
        assertThat(mp.get(fitBox).h).isWithin(0.01f).of(30f)

        // Pass 3 (wide enough for collapsible): previous OVERRIDE_GONE is NOT sticky!
        fitBox.mNeedsMeasure = true
        fitBox.measure(pc, 0f, 200f, 0f, 100f, mp)
        fitBox.layout(rc, mp)
        assertThat(mp.get(collapsible).isGone).isFalse()
        assertThat(mp.get(fallback).isGone).isTrue()
        assertThat(mp.get(fitBox).w).isWithin(0.01f).of(150f)
        assertThat(mp.get(fitBox).h).isWithin(0.01f).of(30f)
    }

    @Test
    fun paddingModifierOperation_sanitizesOnWireAndVariableUpdate() {
        val doc = CoreDocument().apply { setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE) }
        val rc =
            HeadlessRemoteContext().apply {
                setDocument(doc)
                setDensity(1f)
            }
        val varId = 51
        val varNan = Utils.asNan(varId)

        // Serialization (apply) sanitizes negative / NaN / Infinity literals while preserving varId
        val wb = WireBuffer(64)
        PaddingModifierOperation.apply(wb, -10f, Float.NaN, Float.POSITIVE_INFINITY, varNan)
        wb.setIndex(0)
        assertThat(wb.readByte()).isEqualTo(PaddingModifierOperation.id())
        val ops = ArrayList<Operation>()
        PaddingModifierOperation.read(wb, ops)
        val deserialized = ops[0] as PaddingModifierOperation
        assertThat(deserialized.left).isEqualTo(0f)
        assertThat(deserialized.top).isEqualTo(0f)
        assertThat(deserialized.right).isEqualTo(0f)
        // Unresolved variable starts at 0f (never raw NaN), while raw variable ID is preserved
        assertThat(deserialized.bottom).isEqualTo(0f)
        assertThat(Utils.idFromNan(deserialized.rawBottom)).isEqualTo(varId)

        // Deserialization (read) also sanitizes raw hostile bytes directly off the wire
        val rawWb = WireBuffer(64)
        rawWb.writeFloat(-4f)
        rawWb.writeFloat(Float.NEGATIVE_INFINITY)
        rawWb.writeFloat(Float.NaN)
        rawWb.writeFloat(12f)
        rawWb.setIndex(0)
        val rawOps = ArrayList<Operation>()
        PaddingModifierOperation.read(rawWb, rawOps)
        val fromHostileWire = rawOps[0] as PaddingModifierOperation
        assertThat(fromHostileWire.left).isEqualTo(0f)
        assertThat(fromHostileWire.top).isEqualTo(0f)
        assertThat(fromHostileWire.right).isEqualTo(0f)
        assertThat(fromHostileWire.bottom).isEqualTo(12f)

        // Dynamic variable updates clamp negative / NaN / Infinity runtime values to 0f
        rc.loadFloat(varId, 14f)
        deserialized.updateVariables(rc)
        assertThat(deserialized.bottom).isWithin(0.01f).of(14f)

        rc.loadFloat(varId, -7f)
        deserialized.updateVariables(rc)
        assertThat(deserialized.bottom).isEqualTo(0f)

        rc.loadFloat(varId, Float.POSITIVE_INFINITY)
        deserialized.updateVariables(rc)
        assertThat(deserialized.bottom).isEqualTo(0f)
    }

    @Test
    fun intrinsicQueries_honorMinWordWidthForTextAndBitmapDimensionsForImage() {
        val doc = CoreDocument().apply { setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE) }
        val rc = HeadlessRemoteContext().apply { setDocument(doc) }
        val textId = 80
        val bmpId = 81
        rc.loadText(textId, "hi widest ok")
        rc.putObject(bmpId, BitmapData(bmpId, 120, 48, ByteArray(120 * 48 * 4)))

        val pc =
            mock<PaintContext> {
                on { context } doReturn rc
                on { getDensity() } doReturn 1f
                on { getDensityBehavior() } doReturn CoreDocument.DENSITY_BEHAVIOR_PIXELS
                on { getMeasureVersion() } doReturn LayoutManager.COMPOSITIONAL_MEASURE
                on { getTextBounds(any(), any(), any(), any(), any()) } doAnswer
                    { inv ->
                        val start = inv.getArgument<Int>(1)
                        val end = inv.getArgument<Int>(2)
                        val b = inv.getArgument<FloatArray>(4)
                        b[0] = 0f
                        b[1] = -16f
                        b[2] = (end - start) * 10f // 10px per char
                        b[3] = 4f
                        Unit
                    }
            }
        rc.setPaintContext(pc)

        val coreText =
            CoreText(
                    null,
                    1,
                    -1,
                    textId,
                    0xFF000000.toInt(),
                    -1,
                    16f,
                    -1f,
                    -1f,
                    0,
                    400f,
                    -1,
                    CoreText.TEXT_ALIGN_LEFT,
                    CoreText.OVERFLOW_CLIP,
                    4,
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
                .apply {
                    inflate()
                    markDirty()
                }
        // "hi widest ok" = 12 chars (120px max), longest word "widest" = 6 chars (60px min)
        val minW =
            CompositionalMeasurePolicy.computeIntrinsic(coreText, pc, true, false, Float.MAX_VALUE)
        val maxW =
            CompositionalMeasurePolicy.computeIntrinsic(coreText, pc, true, true, Float.MAX_VALUE)
        assertThat(minW).isWithin(0.01f).of(60f)
        assertThat(maxW).isWithin(0.01f).of(120f)

        val image = ImageLayout(null, 3, -1, bmpId, ImageScaling.SCALE_FIT, 1f).apply { inflate() }
        assertThat(
                CompositionalMeasurePolicy.computeIntrinsic(image, pc, true, false, Float.MAX_VALUE)
            )
            .isWithin(0.01f)
            .of(120f)
        assertThat(
                CompositionalMeasurePolicy.computeIntrinsic(image, pc, false, true, Float.MAX_VALUE)
            )
            .isWithin(0.01f)
            .of(48f)
    }

    @Test
    fun flowLayout_preservesAlignByExpandedRowHeightAcrossRows() {
        val (_, _, pc) = makeContexts()
        // Row 1 has two alignBy children: c1 (h=20, baseline=18) and c2 (h=20, baseline=2)
        // Aligned row height = max(18, 2) + max(20-18, 20-2) = 18 + 18 = 36 (NOT max(20, 20) = 20!)
        fun alignedBox(id: Int, w: Float, h: Float, base: Float): BoxLayout =
            object : BoxLayout(null, id, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP) {
                    override fun getAlignValue(context: PaintContext, line: Float): Float = base
                }
                .apply {
                    mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, w))
                    mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, h))
                    mList.add(AlignByModifierOperation(base, 0))
                    inflate()
                }
        val c1 = alignedBox(2, 60f, 20f, 18f)
        val c2 = alignedBox(3, 60f, 20f, 2f)
        // Row 2 item (wrapped because maxItemsInEachRow = 2)
        val c3 =
            buildBox(
                4,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 25f),
                ),
            )
        val flow =
            FlowLayout(null, 1, -1, 0f, 0f, 0f, 0f, RowLayout.START, RowLayout.TOP, 0f, 2, 10)
                .apply {
                    c1.setParent(this)
                    c2.setParent(this)
                    c3.setParent(this)
                    mList.add(c1)
                    mList.add(c2)
                    mList.add(c3)
                    inflate()
                }

        val mp = MeasurePass()
        flow.measure(pc, 0f, 200f, 0f, 200f, mp)

        assertThat(mp.get(flow).h).isWithin(0.01f).of(61f) // 36 + 25
        assertThat(mp.get(c1).y).isWithin(0.01f).of(0f) // 18 - 18
        assertThat(mp.get(c2).y).isWithin(0.01f).of(16f) // 18 - 2
        // Row 2 MUST start at y = 36 (the alignBy-expanded row 1 height), NOT y = 20!
        assertThat(mp.get(c3).y).isWithin(0.01f).of(36f)
    }

    @Test
    fun dynamicPartialRelayout_restoresScrollViewportAndDetectsAlignByBaselineChange() {
        val doc = CoreDocument().apply { setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE) }
        val rc = HeadlessRemoteContext().apply { setDocument(doc) }
        val pc =
            mock<PaintContext> {
                on { context } doReturn rc
                on { getDensity() } doReturn 1f
                on { getDensityBehavior() } doReturn CoreDocument.DENSITY_BEHAVIOR_PIXELS
                on { getMeasureVersion() } doReturn LayoutManager.COMPOSITIONAL_MEASURE
            }
        rc.setPaintContext(pc)
        rc.mWidth = 300f
        rc.mHeight = 200f

        // Part A: Scroll viewport restoration during partial relayout of FILL_PARENT_MAX_WIDTH
        // child
        val fpmChild =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(
                        DimensionModifierOperation.Type.FILL_PARENT_MAX_WIDTH,
                        0.5f,
                    ),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
            )
        val scrollHost =
            buildBox(
                1,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 300f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 200f),
                    ScrollModifierOperation(1, 0f, 0f, 0f),
                ),
                children = listOf(fpmChild),
            )
        val root1 = RootLayoutComponent(-1)
        root1.setDocument(doc)
        scrollHost.setParent(root1)
        root1.mList.add(scrollHost)

        root1.layout(rc)
        assertThat(fpmChild.layoutWidth).isWithin(0.01f).of(150f)

        // Trigger partial relayout directly on fpmChild (scrollHost stays clean!)
        fpmChild.invalidateMeasure()
        root1.performDynamicPartialLayoutPass(rc)
        assertThat(fpmChild.layoutWidth).isWithin(0.01f).of(150f)

        // Part B: AlignBy baseline change inside fixed-size child must escalate to parent Row!
        var dynamicBaseline = 10f
        val dynAligned =
            object : BoxLayout(null, 12, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP) {
                    override fun getAlignValue(context: PaintContext, line: Float): Float =
                        dynamicBaseline
                }
                .apply {
                    mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 50f))
                    mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 30f))
                    mList.add(AlignByModifierOperation(10f, 0))
                    inflate()
                }
        val fixedAligned =
            object : BoxLayout(null, 13, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP) {
                    override fun getAlignValue(context: PaintContext, line: Float): Float = 15f
                }
                .apply {
                    mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 50f))
                    mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 30f))
                    mList.add(AlignByModifierOperation(15f, 0))
                    inflate()
                }
        val row =
            RowLayout(null, 11, -1, 0f, 0f, 0f, 0f, RowLayout.START, RowLayout.TOP, 0f).apply {
                dynAligned.setParent(this)
                fixedAligned.setParent(this)
                mList.add(dynAligned)
                mList.add(fixedAligned)
                inflate()
            }
        val root2 = RootLayoutComponent(-1)
        root2.setDocument(doc)
        row.setParent(root2)
        root2.mList.add(row)

        root2.layout(rc)
        assertThat(dynAligned.layoutY).isWithin(0.01f).of(5f) // max(10, 15) - 10
        assertThat(fixedAligned.layoutY).isWithin(0.01f).of(0f) // max(10, 15) - 15

        // Change dynAligned's baseline from 10 -> 25 without changing its 50x30 size!
        dynamicBaseline = 25f
        dynAligned.invalidateMeasure()
        root2.performDynamicPartialLayoutPass(rc)
        assertThat(dynAligned.layoutY).isWithin(0.01f).of(0f) // max(25, 15) - 25
        assertThat(fixedAligned.layoutY).isWithin(0.01f).of(10f) // max(25, 15) - 15
    }

    @Test
    fun intermediateContainer_flushesDirtyExpressionsBeforeChildren() {
        val doc = CoreDocument().apply { setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE) }
        val rc =
            HeadlessRemoteContext().apply {
                setDocument(doc)
                setDensity(1f)
                mRemoteComposeState.setContext(this)
                mWidth = 618f
                mHeight = 400f
            }
        val pc =
            mock<PaintContext> {
                on { context } doReturn rc
                on { getDensity() } doReturn 1f
                on { getDensityBehavior() } doReturn CoreDocument.DENSITY_BEHAVIOR_PIXELS
                on { getMeasureVersion() } doReturn LayoutManager.COMPOSITIONAL_MEASURE
            }
        rc.setPaintContext(pc)
        val outerWidthId = 51
        val halfWidthId = 52
        val cardWidthId = 53
        val fillWidthId = 54
        rc.loadFloat(outerWidthId, 1f)
        rc.loadFloat(halfWidthId, 0.5f)
        rc.loadFloat(cardWidthId, -25.5f)
        rc.loadFloat(fillWidthId, 0.25f)
        val cardWidthMod =
            WidthModifierOperation(DimensionModifierOperation.Type.EXACT, Utils.asNan(cardWidthId))
        val fillWidthMod =
            WidthModifierOperation(DimensionModifierOperation.Type.EXACT, Utils.asNan(fillWidthId))
        val card =
            buildBox(
                5,
                listOf(
                    cardWidthMod,
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                ),
            )
        val fill =
            buildBox(
                6,
                listOf(
                    fillWidthMod,
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f),
                ),
            )
        val fillExpr =
            FloatExpression(
                fillWidthId,
                floatArrayOf(Utils.asNan(halfWidthId), 0.5f, AnimatedFloatExpression.MUL),
                null,
            )
        val trackBox =
            BoxLayout(null, 4, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP).apply {
                mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f))
                mList.add(fillExpr)
                fill.setParent(this)
                mList.add(fill)
                inflate()
            }
        val halfExpr =
            FloatExpression(
                halfWidthId,
                floatArrayOf(Utils.asNan(outerWidthId), 0.5f, AnimatedFloatExpression.MUL),
                null,
            )
        val cardExpr =
            FloatExpression(
                cardWidthId,
                floatArrayOf(Utils.asNan(halfWidthId), 26f, AnimatedFloatExpression.SUB),
                null,
            )
        val intermediate =
            ColumnLayout(null, 3, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 0f)
                .apply {
                    mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                    mList.add(HeightModifierOperation(DimensionModifierOperation.Type.WRAP))
                    mList.add(halfExpr)
                    mList.add(cardExpr)
                    card.setParent(this)
                    trackBox.setParent(this)
                    mList.add(card)
                    mList.add(trackBox)
                    inflate()
                }
        val compVal = ComponentValue(ComponentValue.WIDTH, 2, outerWidthId)
        val outer =
            ColumnLayout(null, 2, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 0f)
                .apply {
                    mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                    mList.add(HeightModifierOperation(DimensionModifierOperation.Type.WRAP))
                    mList.add(compVal)
                    intermediate.setParent(this)
                    mList.add(intermediate)
                    inflate()
                }
        outer.addComponentValue(compVal)
        for (expr in listOf(halfExpr, cardExpr, fillExpr)) {
            expr.registerListening(rc)
            expr.updateVariables(rc)
            expr.markNotDirty()
        }
        for (mod in listOf(cardWidthMod, fillWidthMod)) {
            mod.registerListening(rc)
            mod.updateVariables(rc)
            mod.markNotDirty()
        }
        val root = RootLayoutComponent(-1)
        root.setDocument(doc)
        outer.setParent(root)
        root.mList.add(outer)
        root.assignIds(-100)

        root.layout(rc)

        assertThat(intermediate.hasComponentValues()).isFalse()
        assertThat(trackBox.hasComponentValues()).isFalse()
        assertThat(card.layoutWidth).isWithin(0.01f).of(283f)
        assertThat(card.width).isWithin(0.01f).of(283f)
        assertThat(fill.layoutWidth).isWithin(0.01f).of(154.5f)
        assertThat(fill.width).isWithin(0.01f).of(154.5f)
    }
}
