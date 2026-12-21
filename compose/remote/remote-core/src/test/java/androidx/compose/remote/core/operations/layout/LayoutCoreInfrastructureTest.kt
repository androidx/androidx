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
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.RemoteComposeState
import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.WireBuffer
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.core.operations.layout.animation.AnimationSpec
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.CollapsiblePriority
import androidx.compose.remote.core.operations.layout.managers.CollapsibleRowLayout
import androidx.compose.remote.core.operations.layout.managers.FitBoxLayout
import androidx.compose.remote.core.operations.layout.managers.LayoutManager
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasure
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasurePool
import androidx.compose.remote.core.operations.layout.measure.FlatMeasurePass
import androidx.compose.remote.core.operations.layout.measure.MeasurePass
import androidx.compose.remote.core.operations.layout.modifiers.CollapsiblePriorityModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ComponentVisibilityOperation
import androidx.compose.remote.core.operations.layout.modifiers.DimensionConstraintsModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.HeightInModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.HeightModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.PaddingModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.WidthInModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.WidthModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ZIndexModifierOperation
import androidx.compose.remote.core.operations.utilities.easing.Easing
import androidx.compose.remote.core.operations.utilities.easing.FloatAnimation
import androidx.compose.remote.core.operations.utilities.easing.GeneralEasing
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/** Unit tests for shared layout infrastructure, modifier serialization, and easing fixes. */
@RunWith(JUnit4::class)
class LayoutCoreInfrastructureTest {

    private fun makeMockContext(
        doc: CoreDocument,
        state: RemoteComposeState = RemoteComposeState(),
        clockMillis: () -> Long = { 1000L },
    ): Pair<RemoteContext, PaintContext> {
        val pool = ComponentMeasurePool()
        var currentMeasureVersion = doc.measureVersion
        val clock =
            object : RemoteClock {
                override fun millis(): Long = clockMillis()

                override fun nanoTime(): Long = clockMillis() * 1_000_000L

                override fun getZoneId(): String = "UTC"

                override fun snapshot(millis: Long?): RemoteClock.TimeSnapshot =
                    RemoteClock.SYSTEM.snapshot(millis ?: clockMillis())
            }
        val remoteContext =
            mock<RemoteContext> {
                on { document } doReturn doc
                on { componentMeasurePool } doReturn pool
                on { isAnimationEnabled } doReturn true
                on { getDensity() } doReturn 1f
                on { getClock() } doReturn clock
            }
        remoteContext.mRemoteComposeState = state
        val paintContext =
            mock<PaintContext> {
                on { context } doReturn remoteContext
                on { density } doReturn 1f
                on { getClock() } doReturn clock
                on { measureVersion } doAnswer { currentMeasureVersion }
                on { setMeasureVersion(any()) } doAnswer
                    { invocation ->
                        currentMeasureVersion = invocation.getArgument(0)
                        Unit
                    }
            }
        whenever(remoteContext.paintContext).thenReturn(paintContext)
        return remoteContext to paintContext
    }

    private fun makeBox(
        parent: Component?,
        id: Int,
        wMod: WidthModifierOperation,
        hMod: HeightModifierOperation,
    ): BoxLayout {
        return BoxLayout(parent, id, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP).apply {
            mWidthModifier = wMod
            mHeightModifier = hMod
            mComponentModifiers.add(wMod)
            mComponentModifiers.add(hMod)
        }
    }

    @Test
    fun measureBeforePaint_syncsMeasureVersion_andPreservesDefaultWhenHeaderAbsent() {
        assertThat(LayoutManager.DEFAULT_MEASURE_TYPE)
            .isEqualTo(LayoutManager.COMPOSITIONAL_MEASURE)

        val emptyDoc = CoreDocument()
        emptyDoc.initFromBuffer(RemoteComposeBuffer())
        assertThat(emptyDoc.measureVersion).isEqualTo(LayoutManager.COMPOSITIONAL_MEASURE)

        // Document with explicit compositional measure version syncs PaintContext during measure().
        val compBuffer = RemoteComposeBuffer()
        compBuffer.addHeader(
            shortArrayOf(Header.DOC_WIDTH, Header.DOC_HEIGHT, Header.FEATURE_MEASURE_VERSION),
            arrayOf<Any>(400, 400, LayoutManager.COMPOSITIONAL_MEASURE),
        )
        compBuffer.addRootStart()
        compBuffer.addContainerEnd()
        val compDoc = CoreDocument()
        compDoc.initFromBuffer(compBuffer)
        assertThat(compDoc.measureVersion).isEqualTo(LayoutManager.COMPOSITIONAL_MEASURE)
        val (compRc, compPc) = makeMockContext(compDoc)
        compPc.measureVersion = 0
        compDoc.measure(compRc, 0f, 400f, 0f, 400f)
        assertThat(compPc.measureVersion).isEqualTo(LayoutManager.COMPOSITIONAL_MEASURE)

        // Explicit opt-out to ENFORCE_CONSTRAINTS (version 4) is preserved and synced.
        val legacyBuffer = RemoteComposeBuffer()
        legacyBuffer.addHeader(
            shortArrayOf(Header.DOC_WIDTH, Header.DOC_HEIGHT, Header.FEATURE_MEASURE_VERSION),
            arrayOf<Any>(400, 400, LayoutManager.ENFORCE_CONSTRAINTS),
        )
        legacyBuffer.addRootStart()
        legacyBuffer.addContainerEnd()
        val legacyDoc = CoreDocument()
        legacyDoc.initFromBuffer(legacyBuffer)
        assertThat(legacyDoc.measureVersion).isEqualTo(LayoutManager.ENFORCE_CONSTRAINTS)
        val (legacyRc, legacyPc) = makeMockContext(legacyDoc)
        legacyPc.measureVersion = 0
        legacyDoc.measure(legacyRc, 0f, 400f, 0f, 400f)
        assertThat(legacyPc.measureVersion).isEqualTo(LayoutManager.ENFORCE_CONSTRAINTS)

        // Negative measureVersion clamps safely to 0 without ArrayIndexOutOfBoundsException.
        val negDoc = CoreDocument()
        negDoc.measureVersion = -3
        val (negRc, negPc) = makeMockContext(negDoc)
        val box =
            makeBox(
                null,
                1,
                WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
            )
        val pass = MeasurePass()
        pass.setContext(negRc)
        box.measure(negPc, 0f, 200f, 0f, 200f, pass)
        assertThat(pass.get(box).w).isEqualTo(50f)
        assertThat(pass.get(box).h).isEqualTo(40f)
    }

    @Test
    fun componentMeasure_hasCachedConstraints_strictModeRejectsSingleAxisLooseMatch() {
        val m = ComponentMeasure(1, 0f, 0f, 80f, 40f)
        m.setCachedConstraints(0f, 200f, 0f, 100f)

        assertThat(m.hasCachedConstraints(0f, 200f, 0f, 100f, false)).isTrue()
        // Legacy loose compatibility matches fixed height = mH, while strict mode rejects it.
        assertThat(m.hasCachedConstraints(0f, 200f, 40f, 40f, true)).isTrue()
        assertThat(m.hasCachedConstraints(0f, 200f, 40f, 40f, false)).isFalse()
        assertThat(m.hasCachedConstraints(80f, 80f, 0f, 100f, true)).isTrue()
        assertThat(m.hasCachedConstraints(80f, 80f, 0f, 100f, false)).isFalse()
    }

    @Test
    fun flatMeasurePass_unregisteredComponentFallsBackUnderCompositionalMeasure() {
        val doc = CoreDocument()
        doc.measureVersion = LayoutManager.COMPOSITIONAL_MEASURE
        val (rc, _) = makeMockContext(doc)
        val pass = FlatMeasurePass(4)
        pass.setContext(rc)

        val orphan =
            makeBox(
                null,
                777,
                WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 30f),
                HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f),
            )
        val m = pass.get(orphan)
        m.w = 30f
        // Both get(Component) and get(id) must resolve to the same fallback entry.
        assertThat(pass.get(orphan)).isSameInstanceAs(pass.get(777))
        assertThat(pass.get(777).w).isEqualTo(30f)
        assertThat(pass.contains(777)).isTrue()
    }

    @Test
    fun visibilityAdd_usesBitwiseOrWithoutCarryCorruption() {
        val base = Component.Visibility.VISIBLE
        val withGone = Component.Visibility.add(base, Component.Visibility.OVERRIDE_GONE)
        assertThat(Component.Visibility.isGone(withGone)).isTrue()
        // Adding OVERRIDE_GONE a second time must not carry into OVERRIDE_INVISIBLE.
        val doubled = Component.Visibility.add(withGone, Component.Visibility.OVERRIDE_GONE)
        assertThat(Component.Visibility.isGone(doubled)).isTrue()
        assertThat(Component.Visibility.isInvisible(doubled)).isFalse()

        val cleared = Component.Visibility.add(doubled, Component.Visibility.CLEAR_OVERRIDE)
        assertThat(Component.Visibility.isVisible(cleared)).isTrue()
        assertThat(Component.Visibility.hasOverride(cleared)).isFalse()
    }

    @Test
    fun ancestorVisibility_propagatesToGoneAndInvisibleUnderCompositionalMeasure() {
        val doc = CoreDocument()
        doc.measureVersion = LayoutManager.COMPOSITIONAL_MEASURE
        val root = RootLayoutComponent(1)
        root.setDocument(doc)
        val parent =
            makeBox(
                root,
                2,
                WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
            )
        val child =
            makeBox(
                parent,
                3,
                WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
            )

        parent.mChildrenComponents.add(child)
        parent.setCurrentVisibility(Component.Visibility.GONE)
        child.setCurrentVisibility(Component.Visibility.VISIBLE)
        assertThat(child.isVisible).isFalse()
        assertThat(child.isGone).isTrue()
        assertThat(child.isInvisible).isFalse()

        parent.setCurrentVisibility(Component.Visibility.INVISIBLE)
        assertThat(child.isVisible).isFalse()
        assertThat(child.isGone).isFalse()
        assertThat(child.isInvisible).isTrue()

        // GONE ancestor dominates INVISIBLE descendant.
        parent.setCurrentVisibility(Component.Visibility.GONE)
        child.setCurrentVisibility(Component.Visibility.INVISIBLE)
        assertThat(child.isGone).isTrue()
        assertThat(child.isInvisible).isFalse()

        // Reparenting to a legacy document invalidates the cached RootLayoutComponent and
        // refreshes ancestor visibility from the new parent.
        val legacyDoc = CoreDocument()
        legacyDoc.measureVersion = LayoutManager.ENFORCE_CONSTRAINTS
        val legacyRoot = RootLayoutComponent(10)
        legacyRoot.setDocument(legacyDoc)
        child.setParent(legacyRoot)
        assertThat(child.isCompositionalMeasure).isFalse()
        assertThat(child.isGone).isFalse()
        assertThat(child.isInvisible).isTrue()
    }

    @Test
    fun relayoutBoundary_excludesCollapsibleFitBoxFractionalFillAndFillInsideWrap() {
        val doc = CoreDocument()
        doc.measureVersion = LayoutManager.COMPOSITIONAL_MEASURE
        val root = RootLayoutComponent(1)
        root.setDocument(doc)

        val exactBox =
            makeBox(
                root,
                2,
                WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
            )
        assertThat(exactBox.isRelayoutBoundary(doc)).isTrue()

        val fitBox =
            FitBoxLayout(root, 3, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP).apply {
                mWidthModifier = WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f)
                mHeightModifier =
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 100f)
            }
        assertThat(fitBox.isRelayoutBoundary(doc)).isFalse()

        val collapsible =
            CollapsibleRowLayout(root, 4, -1, 0f, 0f, 0f, 0f, 0, 0, 0f).apply {
                mWidthModifier = WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f)
                mHeightModifier =
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 100f)
            }
        assertThat(collapsible.isRelayoutBoundary(doc)).isFalse()

        val fractionalFill =
            makeBox(
                exactBox,
                5,
                WidthModifierOperation(DimensionModifierOperation.Type.FILL, 0.5f),
                HeightModifierOperation(DimensionModifierOperation.Type.FILL, 1f),
            )
        assertThat(fractionalFill.isRelayoutBoundary(doc)).isFalse()

        val wrapParent =
            makeBox(
                root,
                6,
                WidthModifierOperation(DimensionModifierOperation.Type.WRAP),
                HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
            )
        val fillInWrap =
            makeBox(
                wrapParent,
                7,
                WidthModifierOperation(DimensionModifierOperation.Type.FILL, 1f),
                HeightModifierOperation(DimensionModifierOperation.Type.FILL, 1f),
            )
        assertThat(fillInWrap.isRelayoutBoundary(doc)).isFalse()
    }

    @Test
    fun getBoundsInSemanticParent_excludesParentOwnOriginUnderCompositionalMeasure() {
        val doc = CoreDocument()
        doc.measureVersion = LayoutManager.COMPOSITIONAL_MEASURE
        val root = RootLayoutComponent(1)
        root.setDocument(doc)
        val parent =
            makeBox(
                root,
                10,
                WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f),
                HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 200f),
            )
        parent.setX(40f)
        parent.setY(30f)
        parent.mPaddingLeft = 5f
        parent.mPaddingTop = 7f

        val child =
            makeBox(
                parent,
                20,
                WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 60f),
            )
        child.setX(10f)
        child.setY(12f)
        child.setWidth(50f)
        child.setHeight(60f)

        val bounds = IntArray(4)
        child.getBoundsInSemanticParent(bounds, 10)
        // Relative to parent (id 10): child (10, 12) + parent padding (5, 7) = (15, 19).
        assertThat(bounds).isEqualTo(intArrayOf(15, 19, 65, 79))
    }

    @Test
    fun modifierWrite_preservesVariableNanIdsAndVisibilityId() {
        val varMin = Utils.asNan(42)
        val varMax = Utils.asNan(43)

        val widthIn = WidthInModifierOperation(varMin, varMax)
        val wb1 = WireBuffer()
        widthIn.write(wb1)
        wb1.setIndex(0)
        wb1.readByte() // opcode
        val out1 = ArrayList<Operation>()
        WidthInModifierOperation.read(wb1, out1)
        val readWidthIn = out1[0] as WidthInModifierOperation
        assertThat(Utils.idFromNan(readWidthIn.rawMin)).isEqualTo(42)
        assertThat(Utils.idFromNan(readWidthIn.rawMax)).isEqualTo(43)

        val heightIn = HeightInModifierOperation(varMin, varMax)
        val wb2 = WireBuffer()
        heightIn.write(wb2)
        wb2.setIndex(0)
        wb2.readByte()
        val out2 = ArrayList<Operation>()
        HeightInModifierOperation.read(wb2, out2)
        val readHeightIn = out2[0] as HeightInModifierOperation
        assertThat(Utils.idFromNan(readHeightIn.rawMin)).isEqualTo(42)
        assertThat(Utils.idFromNan(readHeightIn.rawMax)).isEqualTo(43)

        val dimConstraints =
            DimensionConstraintsModifierOperation(
                DimensionConstraintsModifierOperation.REQUIRED_HORIZONTAL_CONSTRAINTS,
                varMin,
                varMax,
            )
        val wb3 = WireBuffer()
        dimConstraints.write(wb3)
        wb3.setIndex(0)
        wb3.readByte()
        val out3 = ArrayList<Operation>()
        DimensionConstraintsModifierOperation.read(wb3, out3)
        val readDc = out3[0] as DimensionConstraintsModifierOperation
        assertThat(Utils.idFromNan(readDc.rawMin)).isEqualTo(42)
        assertThat(Utils.idFromNan(readDc.rawMax)).isEqualTo(43)

        val visOp = ComponentVisibilityOperation(99)
        val wb4 = WireBuffer()
        visOp.write(wb4)
        wb4.setIndex(0)
        wb4.readByte()
        val out4 = ArrayList<Operation>()
        ComponentVisibilityOperation.read(wb4, out4)
        val readVis = out4[0] as ComponentVisibilityOperation
        assertThat(readVis.visibilityId).isEqualTo(99)
    }

    @Test
    fun zIndexEvaluateValue_andFractionalCollapsiblePrioritySort() {
        val doc = CoreDocument()
        val state = RemoteComposeState()
        state.updateFloat(55, 2.5f)
        val (rc, _) = makeMockContext(doc, state)

        val staticZOp = ZIndexModifierOperation(3.5f)
        assertThat(staticZOp.value).isEqualTo(3.5f)
        val zOp = ZIndexModifierOperation(Utils.asNan(55))
        assertThat(zOp.evaluateValue(rc)).isEqualTo(2.5f)

        // Cached z-index sorting reuses the same list and updates when a dynamic z-index changes.
        val container =
            makeBox(
                null,
                10,
                WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
            )
        val childA =
            makeBox(
                    container,
                    11,
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 10f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 10f),
                )
                .apply { mZIndexModifier = ZIndexModifierOperation(Utils.asNan(55)) }
        val childB =
            makeBox(
                    container,
                    12,
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 10f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 10f),
                )
                .apply { mZIndexModifier = ZIndexModifierOperation(1.0f) }
        container.mChildrenComponents.add(childA)
        container.mChildrenComponents.add(childB)
        val firstOrder = container.getSortedZIndexChildren(rc)
        assertThat(firstOrder.map { it.componentId }).containsExactly(12, 11).inOrder()
        val secondOrder = container.getSortedZIndexChildren(rc)
        assertThat(secondOrder).isSameInstanceAs(firstOrder)
        state.updateFloat(55, 0.5f)
        val thirdOrder = container.getSortedZIndexChildren(rc)
        assertThat(thirdOrder).isSameInstanceAs(firstOrder)
        assertThat(thirdOrder.map { it.componentId }).containsExactly(11, 12).inOrder()

        val low =
            makeBox(
                    null,
                    1,
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 10f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 10f),
                )
                .apply {
                    mComponentModifiers.add(
                        CollapsiblePriorityModifierOperation(CollapsiblePriority.HORIZONTAL, 0.2f)
                    )
                }
        val high =
            makeBox(
                    null,
                    2,
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 10f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 10f),
                )
                .apply {
                    mComponentModifiers.add(
                        CollapsiblePriorityModifierOperation(CollapsiblePriority.HORIZONTAL, 0.7f)
                    )
                }

        val sorted =
            CollapsiblePriority.sortWithPriorities(
                arrayListOf<Component>(low, high),
                CollapsiblePriority.HORIZONTAL,
                /* useFloatCompare= */ true,
            )
        assertThat(sorted[0].componentId).isEqualTo(2)
        assertThat(sorted[1].componentId).isEqualTo(1)
    }

    @Test
    fun easingAndAnimationSpec_safeFallbacksAndCustomWireFormat() {
        // FloatAnimation falls back safely when params are null or easing type is unknown.
        val customNull = FloatAnimation(Easing.CUBIC_CUSTOM, 1f, null, 0f, Float.NaN)
        customNull.setTargetValue(1f)
        assertThat(customNull.get(0.5f)).isGreaterThan(0f)

        val splineNull = FloatAnimation(Easing.SPLINE_CUSTOM, 1f, null, 0f, Float.NaN)
        splineNull.setTargetValue(1f)
        assertThat(splineNull.get(0.5f)).isGreaterThan(0f)

        val unknownType = FloatAnimation(9999, 1f, null, 0f, Float.NaN)
        unknownType.setTargetValue(1f)
        assertThat(unknownType.get(0.5f)).isGreaterThan(0f)

        // GeneralEasing handles EASE_OUT_ELASTIC (overshoots > 1 at x = 0.15).
        val ge = GeneralEasing()
        ge.curveSpecification = floatArrayOf(Float.fromBits(Easing.EASE_OUT_ELASTIC))
        assertThat(ge.get(0.15f)).isGreaterThan(1f)

        // AnimationSpec.apply only emits enter/exit function IDs when enter/exit is CUSTOM.
        val wb = WireBuffer()
        AnimationSpec.apply(
            wb,
            1,
            300f,
            Easing.CUBIC_STANDARD,
            300f,
            Easing.CUBIC_STANDARD,
            AnimationSpec.ANIMATION.FADE_IN.ordinal,
            AnimationSpec.ANIMATION.FADE_OUT.ordinal,
            10,
            20,
        )
        val sizeWithoutCustom = wb.size()
        wb.setIndex(0)
        wb.readByte()
        val ops = ArrayList<Operation>()
        AnimationSpec.read(wb, ops)
        assertThat(wb.index).isEqualTo(sizeWithoutCustom)
    }

    @Test
    fun animatableValue_usesSecondsAndHonorsAnimateFlagUnderCompositionalMeasure() {
        val doc = CoreDocument()
        doc.measureVersion = LayoutManager.COMPOSITIONAL_MEASURE
        val state = RemoteComposeState()
        state.updateFloat(60, 10f)
        var now = 1000L
        val (_, pc) = makeMockContext(doc, state) { now }

        val nonAnimated = AnimatableValue(Utils.asNan(60), /* animateValueChanges= */ false)
        assertThat(nonAnimated.evaluate(pc)).isEqualTo(10f)
        now = 2000L
        state.updateFloat(60, 50f)
        assertThat(nonAnimated.evaluate(pc)).isEqualTo(50f)

        val animated = AnimatableValue(Utils.asNan(60), /* animateValueChanges= */ true)
        now = 1000L
        state.updateFloat(60, 0f)
        assertThat(animated.evaluate(pc)).isEqualTo(0f)
        now = 2000L
        state.updateFloat(60, 100f)
        assertThat(animated.evaluate(pc)).isEqualTo(0f)
        now = 2150L
        val mid = animated.evaluate(pc)
        assertThat(mid).isGreaterThan(0f)
        assertThat(mid).isLessThan(100f)
        now = 2300L
        assertThat(animated.evaluate(pc)).isEqualTo(100f)
    }

    @Test
    fun layoutComponentInflate_sanitizesUnresolvedVariableDimensions_andPreservesFiniteGoneBounds() {
        val widthVar = Utils.asNan(70)
        val heightVar = Utils.asNan(71)

        // Variable-backed EXACT and EXACT_DP dimensions have NaN-encoded IDs before
        // updateVariables() runs; inflate() with context == null must not poison mWidth/mHeight,
        // while preserving static padding and widthIn/heightIn minimums.
        val dynamicChild =
            BoxLayout(null, 101, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP).apply {
                mList.add(PaddingModifierOperation(4f, 6f, 8f, 10f))
                mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, widthVar))
                mList.add(
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT_DP, heightVar)
                )
                mList.add(WidthInModifierOperation(20f, 100f))
                mList.add(HeightInModifierOperation(30f, 200f))
            }
        dynamicChild.inflate()

        assertThat(dynamicChild.width).isEqualTo(32f) // 4 + max(0, 20) + 8
        assertThat(dynamicChild.height).isEqualTo(46f) // 6 + max(0, 30) + 10

        // Non-finite min constraints must be ignored while preserving finite EXACT dimensions.
        val nonFiniteMinChild =
            BoxLayout(null, 102, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP).apply {
                mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 25f))
                mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 35f))
                mList.add(WidthInModifierOperation(Float.POSITIVE_INFINITY, 100f))
                mList.add(HeightInModifierOperation(Float.POSITIVE_INFINITY, 100f))
            }
        nonFiniteMinChild.inflate()
        assertThat(nonFiniteMinChild.width).isEqualTo(25f)
        assertThat(nonFiniteMinChild.height).isEqualTo(35f)

        // FILL with isMin == false must still return Float.MAX_VALUE while keeping its NaN 100%
        // sentinel in mOutValue, and static EXACT stays intact.
        val fillAndExact =
            BoxLayout(null, 103, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP).apply {
                mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
                mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 50f))
            }
        fillAndExact.inflate()
        assertThat(fillAndExact.width).isEqualTo(0f)
        assertThat(fillAndExact.height).isEqualTo(50f)
        assertThat(fillAndExact.widthModifier?.value).isNaN()
        assertThat(fillAndExact.computeModifierDefinedWidth(null, /* isMin= */ false))
            .isEqualTo(Float.MAX_VALUE)

        val fillHeight =
            BoxLayout(null, 104, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP).apply {
                mList.add(HeightModifierOperation(DimensionModifierOperation.Type.FILL))
            }
        fillHeight.inflate()
        assertThat(fillHeight.height).isEqualTo(0f)
        assertThat(fillHeight.heightModifier?.value).isNaN()
        assertThat(fillHeight.computeModifierDefinedHeight(null, /* isMin= */ false))
            .isEqualTo(Float.MAX_VALUE)

        // Under COMPOSITIONAL_MEASURE (v5), a GONE child with variable-backed dimensions is skipped
        // during measure/layout and must retain finite bounds rather than NaN.
        val doc = CoreDocument()
        doc.measureVersion = LayoutManager.COMPOSITIONAL_MEASURE
        val state = RemoteComposeState()
        state.updateInteger(72, Component.Visibility.GONE)
        state.updateFloat(70, 0f)
        state.updateFloat(71, 64f)

        val root = RootLayoutComponent(1, 0f, 0f, 300f, 300f, null)
        root.setDocument(doc)
        val container =
            BoxLayout(root, 2, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP).apply {
                mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 300f))
                mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 300f))
            }
        val goneGrandchild =
            BoxLayout(null, 4, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP).apply {
                mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, widthVar))
                mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, heightVar))
            }
        val visOp = ComponentVisibilityOperation(72)
        val goneWidthMod = WidthModifierOperation(DimensionModifierOperation.Type.EXACT, widthVar)
        val goneHeightMod =
            HeightModifierOperation(DimensionModifierOperation.Type.EXACT, heightVar)
        val goneChild =
            BoxLayout(container, 3, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP).apply {
                mList.add(visOp)
                mList.add(goneWidthMod)
                mList.add(goneHeightMod)
            }
        goneGrandchild.setParent(goneChild)
        goneGrandchild.inflate()
        goneChild.inflate()
        goneChild.mChildrenComponents.add(goneGrandchild)
        container.inflate()
        container.mChildrenComponents.add(goneChild)
        root.mList.add(container)
        root.inflate()

        val (rc, pc) = makeMockContext(doc, state)
        whenever(rc.getFloat(any())).thenAnswer { state.getFloat(it.getArgument(0)) }
        whenever(rc.getInteger(any())).thenAnswer { state.getInteger(it.getArgument(0)) }
        visOp.updateVariables(rc)
        val measure = MeasurePass()
        container.measure(pc, 0f, 300f, 0f, 300f, measure)
        container.layout(rc, measure)

        assertThat(goneChild.isGone).isTrue()
        assertThat(goneChild.width).isEqualTo(0f)
        assertThat(goneChild.height).isEqualTo(0f)
        assertThat(goneGrandchild.width).isEqualTo(0f)
        assertThat(goneGrandchild.height).isEqualTo(0f)

        // Once the child becomes VISIBLE, DimensionModifierOperation still resolves variables
        // cleanly (including detecting the first resolution to 0f and positive values).
        state.updateInteger(72, Component.Visibility.VISIBLE)
        visOp.updateVariables(rc)
        assertThat(goneWidthMod.resolveVariables(rc)).isTrue()
        assertThat(goneHeightMod.resolveVariables(rc)).isTrue()
        val visibleMeasure = MeasurePass()
        container.measure(pc, 0f, 300f, 0f, 300f, visibleMeasure)
        container.layout(rc, visibleMeasure)

        assertThat(goneChild.isVisible).isTrue()
        assertThat(goneChild.width).isEqualTo(0f)
        assertThat(goneChild.height).isEqualTo(64f)
    }
}
