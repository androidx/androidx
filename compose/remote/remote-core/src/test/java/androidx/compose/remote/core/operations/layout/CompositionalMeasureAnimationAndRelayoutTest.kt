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
import androidx.compose.remote.core.operations.ComponentValue
import androidx.compose.remote.core.operations.DrawContent
import androidx.compose.remote.core.operations.FloatFunctionDefine
import androidx.compose.remote.core.operations.layout.animation.AnimationSpec
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.CoreText
import androidx.compose.remote.core.operations.layout.managers.FitBoxLayout
import androidx.compose.remote.core.operations.layout.managers.FlowLayout
import androidx.compose.remote.core.operations.layout.managers.LayoutManager
import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.core.operations.layout.managers.StateLayout
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasurePool
import androidx.compose.remote.core.operations.layout.measure.MeasurePass
import androidx.compose.remote.core.operations.layout.measure.Size
import androidx.compose.remote.core.operations.layout.modifiers.BackgroundModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.DecoratorModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.HeightModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.ModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.PaddingModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.WidthInModifierOperation
import androidx.compose.remote.core.operations.layout.modifiers.WidthModifierOperation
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

/**
 * Unit tests for {@link LayoutManager#COMPOSITIONAL_MEASURE} dual-box animation engine ({@code
 * ComponentAnimation}), live top-down {@code ComponentValue} tick propagation, C0-continuous
 * opacity reversals, and Compose-style dynamic relayout boundaries.
 */
@RunWith(JUnit4::class)
class CompositionalMeasureAnimationAndRelayoutTest {

    private class TestEnv {
        val floats = HashMap<Int, Float>()
        val ints = HashMap<Int, Int>()
        val objects = HashMap<Int, Any>()
        val doc =
            CoreDocument().apply {
                setMeasureVersion(LayoutManager.COMPOSITIONAL_MEASURE)
                setOptimizationLevel(CoreDocument.OPTIMIZATION_ALL)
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
                on { getFloat(any()) } doAnswer { inv -> floats[inv.getArgument<Int>(0)] ?: 0f }
                on { loadInteger(any(), any()) } doAnswer
                    { inv ->
                        ints[inv.getArgument<Int>(0)] = inv.getArgument<Int>(1)
                        Unit
                    }
                on { getInteger(any()) } doAnswer { inv -> ints[inv.getArgument<Int>(0)] ?: 0 }
                on { getObject(any()) } doAnswer { inv -> objects[inv.getArgument<Int>(0)] }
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
            rc.mRemoteComposeState = RemoteComposeState()
            rc.mWidth = 400f
            rc.mHeight = 600f
            rc.currentTime = 0L
        }
    }

    private fun linearSpec(
        animationId: Int = 1,
        motionMs: Float = 100f,
        visMs: Float = 100f,
        enterSeq: AnimationSpec.SEQUENCE = AnimationSpec.SEQUENCE.CONCURRENT,
        exitSeq: AnimationSpec.SEQUENCE = AnimationSpec.SEQUENCE.CONCURRENT,
        motionEasing: Int = GeneralEasing.CUBIC_LINEAR,
    ): AnimationSpec =
        AnimationSpec(
            animationId,
            motionMs,
            motionEasing,
            visMs,
            GeneralEasing.CUBIC_LINEAR,
            AnimationSpec.ANIMATION.FADE_IN,
            AnimationSpec.ANIMATION.FADE_OUT,
            0,
            0,
            enterSeq,
            exitSeq,
        )

    private fun buildBox(
        id: Int,
        mods: List<ModifierOperation>,
        children: List<Component> = emptyList(),
        spec: AnimationSpec = AnimationSpec.DEFAULT,
    ): BoxLayout {
        val box = BoxLayout(null, id, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
        box.setAnimationSpec(spec)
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

    @Test
    fun dualBoxSeparation_authoritativeLayoutImmutableDuringAnimation() {
        val env = TestEnv()
        val box =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                ),
                spec = linearSpec(motionMs = 100f),
            )

        // First layout at x = 0.
        env.rc.currentTime = 0L
        val mp1 = MeasurePass()
        mp1.get(box).apply {
            x = 0f
            y = 0f
            w = 50f
            h = 50f
            visibility = Component.Visibility.VISIBLE
        }
        box.layout(env.rc, mp1)
        assertThat(box.layoutX).isEqualTo(0f)
        assertThat(box.x).isEqualTo(0f)

        // Second layout moves target to x = 100.
        env.rc.currentTime = 100L
        val mp2 = MeasurePass()
        mp2.get(box).apply {
            x = 100f
            y = 0f
            w = 50f
            h = 50f
            visibility = Component.Visibility.VISIBLE
        }
        box.layout(env.rc, mp2)

        // Midpoint t = 150ms: presented mX = 50, authoritative layoutX stays 100.
        env.rc.currentTime = 150L
        box.animatingBounds(env.rc)
        assertThat(box.x).isWithin(0.01f).of(50f)
        assertThat(box.layoutX).isEqualTo(100f)

        // Completion t = 200ms: presented snaps to 100 and mComponentAnimation clears.
        env.rc.currentTime = 200L
        box.animatingBounds(env.rc)
        assertThat(box.x).isEqualTo(100f)
        assertThat(box.layoutX).isEqualTo(100f)
        assertThat(box.mComponentAnimation).isNull()
    }

    @Test
    fun topDownTick_propagatesAncestorMotionToNonAnimatingDescendantPosRootX() {
        val env = TestEnv()
        val child =
            buildBox(
                3,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 30f),
                ),
                spec = AnimationSpec.DEFAULT, // Child does NOT animate itself!
            )
        child.addComponentValue(ComponentValue(ComponentValue.POS_ROOT_X, 3, 501))

        val parent =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                ),
                children = listOf(child),
                spec = linearSpec(motionMs = 100f),
            )
        parent.addComponentValue(ComponentValue(ComponentValue.POS_X, 2, 500))

        // Initial layout: parent at x=0, child at local x=10.
        env.rc.currentTime = 0L
        val mp1 = MeasurePass()
        mp1.get(parent).apply {
            x = 0f
            y = 0f
            w = 200f
            h = 100f
        }
        mp1.get(child).apply {
            x = 10f
            y = 20f
            w = 40f
            h = 30f
        }
        parent.layout(env.rc, mp1)
        assertThat(env.floats[500]).isEqualTo(0f)
        assertThat(env.floats[501]).isEqualTo(10f)

        // Relayout moves parent to x=100; child stays at local x=10.
        env.rc.currentTime = 100L
        val mp2 = MeasurePass()
        mp2.get(parent).apply {
            x = 100f
            y = 0f
            w = 200f
            h = 100f
        }
        mp2.get(child).apply {
            x = 10f
            y = 20f
            w = 40f
            h = 30f
        }
        parent.layout(env.rc, mp2)

        // At midpoint t = 150ms: parent presented x = 50 -> non-animating child POS_ROOT_X = 60!
        env.rc.currentTime = 150L
        parent.animatingBounds(env.rc)
        assertThat(env.floats[500]).isWithin(0.01f).of(50f)
        assertThat(env.floats[501]).isWithin(0.01f).of(60f)
        // Parent's authoritative layoutX stayed untouched at 100.
        assertThat(parent.layoutX).isEqualTo(100f)

        // At completion t = 200ms: parent x = 100 -> child POS_ROOT_X = 110!
        env.rc.currentTime = 200L
        parent.animatingBounds(env.rc)
        assertThat(env.floats[500]).isEqualTo(100f)
        assertThat(env.floats[501]).isEqualTo(110f)
    }

    @Test
    fun presenceTrack_midFlightVisibilityReversalIsC0Continuous() {
        val env = TestEnv()
        val box =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 60f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
                spec = linearSpec(motionMs = 100f, visMs = 100f),
            )

        // Frame 0: VISIBLE at (0, 0, 60, 40).
        env.rc.currentTime = 0L
        val mp1 = MeasurePass()
        mp1.get(box).apply {
            w = 60f
            h = 40f
            visibility = Component.Visibility.VISIBLE
        }
        box.layout(env.rc, mp1)

        // t = 100ms: start exit VISIBLE -> GONE (100ms fade).
        env.rc.currentTime = 100L
        val mp2 = MeasurePass()
        mp2.get(box).apply {
            w = 60f
            h = 40f
            visibility = Component.Visibility.GONE
        }
        box.layout(env.rc, mp2)

        // t = 120ms: 20% through exit -> alpha = 0.8.
        env.rc.currentTime = 120L
        box.animatingBounds(env.rc)
        assertThat(box.mComponentAnimation!!.presentedAlpha).isWithin(0.01f).of(0.8f)

        // Reverse mid-flight back to VISIBLE at t = 120ms:
        // C0 continuity requires alpha to stay 0.8 (never teleport to 0.0).
        val mp3 = MeasurePass()
        mp3.get(box).apply {
            w = 60f
            h = 40f
            visibility = Component.Visibility.VISIBLE
        }
        box.layout(env.rc, mp3)
        assertThat(box.mComponentAnimation!!.presentedAlpha).isWithin(0.01f).of(0.8f)

        // Halfway through reversal (t = 170ms): alpha = 0.9.
        env.rc.currentTime = 170L
        box.animatingBounds(env.rc)
        assertThat(box.mComponentAnimation!!.presentedAlpha).isWithin(0.01f).of(0.9f)

        // Completion (t = 220ms): snaps to VISIBLE, alpha = 1.0, cleared.
        env.rc.currentTime = 220L
        box.animatingBounds(env.rc)
        assertThat(box.mComponentAnimation).isNull()
        assertThat(box.isVisible).isTrue()
    }

    @Test
    fun presenceTrack_hiddenToHiddenSilent_andExitSurvivesUnrelatedRelayout() {
        val env = TestEnv()
        val box =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                ),
                spec = linearSpec(motionMs = 100f, visMs = 100f),
            )

        // Start GONE -> transition to INVISIBLE: must be completely silent (no animation).
        env.rc.currentTime = 0L
        val mp0 = MeasurePass()
        mp0.get(box).apply { visibility = Component.Visibility.GONE }
        box.layout(env.rc, mp0)

        env.rc.currentTime = 50L
        val mp1 = MeasurePass()
        mp1.get(box).apply { visibility = Component.Visibility.INVISIBLE }
        box.layout(env.rc, mp1)
        assertThat(box.mComponentAnimation).isNull()

        // Make VISIBLE, complete enter, then start exit to GONE.
        env.rc.currentTime = 100L
        val mp2 = MeasurePass()
        mp2.get(box).apply {
            w = 50f
            h = 50f
            visibility = Component.Visibility.VISIBLE
        }
        box.layout(env.rc, mp2)
        env.rc.currentTime = 250L
        box.animatingBounds(env.rc)
        assertThat(box.mComponentAnimation).isNull()

        env.rc.currentTime = 300L
        val mpExit = MeasurePass()
        mpExit.get(box).apply {
            w = 50f
            h = 50f
            visibility = Component.Visibility.GONE
        }
        box.layout(env.rc, mpExit)

        // At t = 350ms, unrelated relayout runs with box still GONE:
        // active exit MUST survive with alpha = 0.5.
        env.rc.currentTime = 350L
        val mpRelayout = MeasurePass()
        mpRelayout.get(box).apply {
            w = 0f
            h = 0f
            visibility = Component.Visibility.GONE
        }
        box.layout(env.rc, mpRelayout)
        assertThat(box.mComponentAnimation).isNotNull()
        assertThat(box.mComponentAnimation!!.presentedAlpha).isWithin(0.01f).of(0.5f)
    }

    @Test
    fun afterSequence_frozenDelayPreventsMidFadeRewind() {
        val env = TestEnv()
        val box =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                ),
                spec =
                    linearSpec(
                        motionMs = 100f,
                        visMs = 100f,
                        enterSeq = AnimationSpec.SEQUENCE.AFTER,
                    ),
            )

        // Start INVISIBLE at x = 0.
        env.rc.currentTime = 0L
        val mp0 = MeasurePass()
        mp0.get(box).apply {
            x = 0f
            w = 50f
            h = 50f
            visibility = Component.Visibility.INVISIBLE
        }
        box.layout(env.rc, mp0)

        // t = 100ms: move to x = 100 AND enter VISIBLE with AFTER -> frozenDelay = 100ms.
        env.rc.currentTime = 100L
        val mp1 = MeasurePass()
        mp1.get(box).apply {
            x = 100f
            w = 50f
            h = 50f
            visibility = Component.Visibility.VISIBLE
        }
        box.layout(env.rc, mp1)

        // t = 250ms: motion done (100ms), fade is halfway (50/100ms -> alpha = 0.5).
        env.rc.currentTime = 250L
        box.animatingBounds(env.rc)
        assertThat(box.mComponentAnimation!!.presentedAlpha).isWithin(0.01f).of(0.5f)

        // Retarget geometry ONLY (x -> 200) mid-fade: fade MUST NOT rewind to 0.
        val mp2 = MeasurePass()
        mp2.get(box).apply {
            x = 200f
            w = 50f
            h = 50f
            visibility = Component.Visibility.VISIBLE
        }
        box.layout(env.rc, mp2)
        assertThat(box.mComponentAnimation!!.presentedAlpha).isWithin(0.01f).of(0.5f)
    }

    @Test
    fun overshootCurve_completesByElapsedTimeOnly() {
        val env = TestEnv()
        val box =
            buildBox(
                2,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                ),
                spec =
                    linearSpec(
                        motionMs = 200f,
                        visMs = 100f,
                        motionEasing = GeneralEasing.EASE_OUT_ELASTIC,
                    ),
            )

        env.rc.currentTime = 0L
        val mp0 = MeasurePass()
        mp0.get(box).apply {
            x = 0f
            w = 50f
            h = 50f
        }
        box.layout(env.rc, mp0)

        env.rc.currentTime = 100L
        val mp1 = MeasurePass()
        mp1.get(box).apply {
            x = 100f
            w = 50f
            h = 50f
        }
        box.layout(env.rc, mp1)

        // Even where EASE_OUT_ELASTIC crosses > 1.0, animation MUST NOT terminate early.
        for (t in listOf(140L, 180L, 220L, 260L, 290L)) {
            env.rc.currentTime = t
            box.animatingBounds(env.rc)
            assertThat(box.mComponentAnimation).isNotNull()
        }

        // At t = 300ms (elapsed == 200ms): completes and snaps to exact layoutX = 100.
        env.rc.currentTime = 300L
        box.animatingBounds(env.rc)
        assertThat(box.mComponentAnimation).isNull()
        assertThat(box.x).isEqualTo(100f)
    }

    @Test
    fun dynamicRelayoutBoundary_wrapContainerStopsWhenSizeUnchanged_andEscalatesWhenChanged() {
        val env = TestEnv()
        var columnMeasures = 0
        var siblingMeasures = 0

        val fixedHeightMod = HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f)
        val growingChild =
            buildBox(
                4,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                    fixedHeightMod,
                ),
            )
        val tallerAnchor =
            buildBox(
                5,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
            )
        // WRAP Box container dynamically isolates upward relayout whenever (w, h, selfHidden)
        // stays unchanged.
        val wrapBox =
            buildBox(
                3,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.WRAP),
                    HeightModifierOperation(DimensionModifierOperation.Type.WRAP),
                ),
                children = listOf(growingChild, tallerAnchor),
            )
        val sibling =
            object : BoxLayout(null, 6, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP) {
                override fun measure(
                    context: PaintContext,
                    minWidth: Float,
                    maxWidth: Float,
                    minHeight: Float,
                    maxHeight: Float,
                    measure: MeasurePass,
                ) {
                    siblingMeasures++
                    super.measure(context, minWidth, maxWidth, minHeight, maxHeight, measure)
                }
            }
        sibling.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f))
        sibling.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 30f))
        sibling.inflate()

        val col =
            object :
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
                    0f,
                ) {
                override fun measure(
                    context: PaintContext,
                    minWidth: Float,
                    maxWidth: Float,
                    minHeight: Float,
                    maxHeight: Float,
                    measure: MeasurePass,
                ) {
                    columnMeasures++
                    super.measure(context, minWidth, maxWidth, minHeight, maxHeight, measure)
                }
            }
        col.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
        col.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.FILL))
        wrapBox.setParent(col)
        sibling.setParent(col)
        col.mList.add(wrapBox)
        col.mList.add(sibling)
        col.inflate()

        val root = RootLayoutComponent(1)
        root.setDocument(env.doc)
        col.setParent(root)
        root.mList.add(col)

        // Initial full layout: wrapBox = 100x40, sibling at y = 40.
        root.layout(env.rc)
        assertThat(wrapBox.layoutWidth).isEqualTo(100f)
        assertThat(wrapBox.layoutHeight).isEqualTo(40f)
        assertThat(sibling.layoutY).isEqualTo(40f)
        val initialColMeasures = columnMeasures
        val initialSiblingMeasures = siblingMeasures

        // Case 1: growingChild grows 20 -> 30 (still <= tallerAnchor's 40 -> wrapBox stays 100x40).
        fixedHeightMod.setValue(30f)
        growingChild.invalidateMeasure()
        root.layout(env.rc)

        assertThat(growingChild.layoutHeight).isEqualTo(30f)
        assertThat(wrapBox.layoutHeight).isEqualTo(40f)
        // Dynamic WRAP relayout boundary stopped upward propagation: Column & Sibling untouched!
        assertThat(columnMeasures).isEqualTo(initialColMeasures)
        assertThat(siblingMeasures).isEqualTo(initialSiblingMeasures)

        // Case 2: growingChild grows 30 -> 70 (exceeds 40 -> wrapBox grows to 100x70!).
        fixedHeightMod.setValue(70f)
        growingChild.invalidateMeasure()
        root.layout(env.rc)

        // Automatically escalated to Column and repositioned sibling to y = 70!
        assertThat(wrapBox.layoutHeight).isEqualTo(70f)
        assertThat(sibling.layoutY).isEqualTo(70f)
        assertThat(columnMeasures).isGreaterThan(initialColMeasures)
    }

    @Test
    fun cubicStandardEasing_appliesNonLinearCurveAtMidpoint() {
        val env = TestEnv()
        val box =
            buildBox(
                1,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                ),
                spec = linearSpec(motionMs = 300f, motionEasing = GeneralEasing.CUBIC_STANDARD),
            )

        env.rc.currentTime = 0L
        val mp1 = MeasurePass()
        mp1.get(box).apply {
            x = 0f
            y = 0f
            w = 50f
            h = 50f
            visibility = Component.Visibility.VISIBLE
        }
        box.layout(env.rc, mp1)

        val mp2 = MeasurePass()
        mp2.get(box).apply {
            x = 350f
            y = 0f
            w = 50f
            h = 50f
            visibility = Component.Visibility.VISIBLE
        }
        box.layout(env.rc, mp2)

        // At t = 150ms (50% elapsed), CUBIC_STANDARD progress is ~0.775 -> x ~ 271.4 (NOT 175.0!).
        env.rc.currentTime = 150L
        box.animatingBounds(env.rc)
        assertThat(box.x).isGreaterThan(200f)
        assertThat(box.x).isLessThan(345f)
        assertThat(box.layoutX).isEqualTo(350f)
    }

    @Test
    fun customVisibilityAnimation_beforeExitAndAfterEnterSequencing() {
        val env = TestEnv()
        env.objects[301] = FloatFunctionDefine(301, intArrayOf(600, 601, 602))
        env.objects[302] = FloatFunctionDefine(302, intArrayOf(700, 701, 702))

        val box1Spec =
            AnimationSpec(
                1,
                400f,
                GeneralEasing.CUBIC_LINEAR,
                600f,
                GeneralEasing.CUBIC_LINEAR,
                AnimationSpec.ANIMATION.CUSTOM,
                AnimationSpec.ANIMATION.CUSTOM,
                301,
                302,
                AnimationSpec.SEQUENCE.AFTER,
                AnimationSpec.SEQUENCE.BEFORE,
            )
        val box1 =
            buildBox(
                71,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                ),
                spec = box1Spec,
            )
        val box2 =
            buildBox(
                72,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                ),
                spec = linearSpec(motionMs = 400f, visMs = 400f),
            )
        val col =
            ColumnLayout(null, 70, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 0f)
        col.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        col.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 300f))
        box1.setParent(col)
        box2.setParent(col)
        col.mList.add(box1)
        col.mList.add(box2)
        col.inflate()

        val root = RootLayoutComponent(-1)
        root.setDocument(env.doc)
        col.setParent(root)
        root.mList.add(col)

        // Initial layout at t = 1000: box1 at y = 0, box2 at y = 100.
        env.rc.currentTime = 1000L
        root.layout(env.rc)
        assertThat(box1.y).isEqualTo(0f)
        assertThat(box2.y).isEqualTo(100f)

        // Trigger BEFORE exit (VISIBLE -> GONE, visMs = 600): box1 holds layout, box2 stays at 100.
        box1.setVisibility(Component.Visibility.GONE)
        root.layout(env.rc)
        assertThat(box1.scheduledVisibility).isEqualTo(Component.Visibility.GONE)
        assertThat(box1.isVisible).isTrue()
        assertThat(box2.y).isEqualTo(100f)

        // Halfway through exit (t = 1300): custom exit function receives progress=0.5, w=200, h=100
        env.rc.currentTime = 1300L
        box1.paint(env.pc)
        assertThat(env.floats[700]).isWithin(0.05f).of(0.5f)
        assertThat(env.floats[701]).isEqualTo(200f)
        assertThat(env.floats[702]).isEqualTo(100f)
        assertThat(box2.y).isEqualTo(100f)

        // Completion inside layoutCompositional (t = 1600): box1 becomes GONE and triggers Phase-2.
        env.rc.currentTime = 1600L
        box1.invalidateMeasure()
        root.layout(env.rc)
        assertThat(box1.isGone).isTrue()
        assertThat(root.needsMeasure()).isTrue()

        // Phase-2 layout starts box2 animating y: 100 -> 0 over 400ms.
        root.layout(env.rc)
        env.rc.currentTime = 1800L
        root.animatingBounds(env.rc)
        assertThat(box2.y).isWithin(1f).of(50f)

        env.rc.currentTime = 2000L
        root.animatingBounds(env.rc)
        assertThat(box2.y).isEqualTo(0f)

        // Trigger AFTER enter from GONE (motionMs = 400, visMs = 600): hidden during 400ms delay.
        env.floats[600] = -1f
        env.rc.currentTime = 3000L
        box1.setVisibility(Component.Visibility.VISIBLE)
        root.layout(env.rc)

        env.rc.currentTime = 3200L
        root.animatingBounds(env.rc)
        box1.paint(env.pc)
        assertThat(box2.y).isWithin(1f).of(50f)
        assertThat(env.floats[600]).isEqualTo(-1f)

        // Past 400ms delay + 300ms into 600ms enter (t = 3700): custom enter runs at progress=0.5.
        env.rc.currentTime = 3700L
        root.animatingBounds(env.rc)
        box1.paint(env.pc)
        assertThat(box2.y).isEqualTo(100f)
        assertThat(env.floats[600]).isWithin(0.05f).of(0.5f)
    }

    // TODO(b/590011163): enable this test again when the new implementation of the property
    //  bundle lands. It is commented out, and not ignored, because it uses
    //  PropertyBundleModifierOperation and PropertyBundleLookupOperation, which the following
    //  changes revert, so it would not compile.
    // @Test
    // fun layoutCompositional_goneChildFlushesDirtyComponentData() {
    //     val env = TestEnv()
    //     env.ints[45] = 180
    //     val bundle = PropertyBundleModifierOperation(11, 0, intArrayOf(2), intArrayOf(45))
    //     val lookup = PropertyBundleLookupOperation(42, 81, 2, 50)
    //     lookup.markDirty()
    //
    //     val goneChild = buildBox(81, listOf(bundle))
    //     goneChild.mList.add(0, lookup)
    //     goneChild.setVisibility(Component.Visibility.GONE)
    //
    //     val col =
    //         ColumnLayout(null, 80, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 0f)
    //     goneChild.setParent(col)
    //     col.mList.add(goneChild)
    //     col.inflate()
    //
    //     val root = RootLayoutComponent(-1)
    //     root.setDocument(env.doc)
    //     col.setParent(root)
    //     root.mList.add(col)
    //
    //     root.layout(env.rc)
    //
    //     assertThat(goneChild.isGone).isTrue()
    //     assertThat(env.ints[42]).isEqualTo(180)
    //     assertThat(lookup.isDirty).isFalse()
    // }

    @Test
    fun stateLayout_firstTransitionAnimatesFromPreviousBoundsNotZero() {
        val env = TestEnv()
        val stateVarId = env.rc.mRemoteComposeState.cacheInteger(0)

        fun sizedBox(id: Int, animId: Int, w: Float, h: Float, weight: Float? = null): BoxLayout {
            val mods = mutableListOf<ModifierOperation>()
            mods.add(linearSpec(animationId = animId, motionMs = 100f))
            if (weight != null) {
                mods.add(WidthModifierOperation(DimensionModifierOperation.Type.WEIGHT, weight))
            } else {
                mods.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, w))
            }
            mods.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, h))
            return buildBox(id, mods)
        }

        // State 0: Row (300 x 260) with 3 boxes (middle box weighted).
        val rowRed = sizedBox(10, 100, 60f, 60f)
        val rowGreen = sizedBox(11, 101, 60f, 60f, weight = 1f)
        val rowBlue = sizedBox(12, 102, 60f, 60f)
        val row =
            RowLayout(null, 2, -1, 0f, 0f, 0f, 0f, RowLayout.SPACE_EVENLY, RowLayout.CENTER, 0f)
        row.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 300f))
        row.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 260f))
        for (c in listOf(rowRed, rowGreen, rowBlue)) {
            c.setParent(row)
            row.mList.add(c)
        }
        row.inflate()

        // State 1: Column (300 x 260) with matching animationIds 100, 101, 102.
        val colRed = sizedBox(20, 100, 60f, 60f)
        val colGreen = sizedBox(21, 101, 120f, 120f)
        val colBlue = sizedBox(22, 102, 60f, 60f)
        val col =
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
                0f,
            )
        col.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 300f))
        col.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 260f))
        for (c in listOf(colRed, colGreen, colBlue)) {
            c.setParent(col)
            col.mList.add(c)
        }
        col.inflate()

        val stateLayout = StateLayout(null, 1, -1, 0f, 0f, 0f, 0f, stateVarId)
        stateLayout.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 300f))
        stateLayout.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 260f))
        row.setParent(stateLayout)
        col.setParent(stateLayout)
        stateLayout.mList.add(row)
        stateLayout.mList.add(col)
        stateLayout.inflate()

        val root = RootLayoutComponent(-1)
        root.setDocument(env.doc)
        stateLayout.setParent(root)
        root.mList.add(stateLayout)

        // Frame 0: initial layout in State 0 (Row).
        env.rc.currentTime = 0L
        root.layout(env.rc)
        stateLayout.paint(env.pc)

        // Row bounds: red=(0,100,60,60), green=(60,100,180,60), blue=(240,100,60,60).
        val r0x = rowRed.x
        val r0y = rowRed.y
        val g0x = rowGreen.x
        val g0y = rowGreen.y
        val g0w = rowGreen.width
        val b0x = rowBlue.x
        val b0y = rowBlue.y
        assertThat(r0y).isWithin(0.01f).of(100f)
        assertThat(g0w).isWithin(0.01f).of(180f)
        assertThat(b0x).isWithin(0.01f).of(240f)

        // First transition State 0 -> State 1 at t = 100ms.
        env.rc.currentTime = 100L
        env.rc.mRemoteComposeState.updateInteger(stateVarId, 1)
        stateLayout.paint(env.pc)
        assertThat(stateLayout.inTransition).isTrue()
        root.layout(env.rc)

        // At t = 100ms (elapsed = 0): State 1 boxes MUST start at State 0's exact bounds,
        // never at (0, 0, 0, 0)!
        assertThat(colRed.x).isWithin(0.01f).of(r0x)
        assertThat(colRed.y).isWithin(0.01f).of(r0y)
        assertThat(colRed.width).isWithin(0.01f).of(60f)
        assertThat(colRed.height).isWithin(0.01f).of(60f)

        assertThat(colGreen.x).isWithin(0.01f).of(g0x)
        assertThat(colGreen.y).isWithin(0.01f).of(g0y)
        assertThat(colGreen.width).isWithin(0.01f).of(g0w)
        assertThat(colGreen.height).isWithin(0.01f).of(60f)

        assertThat(colBlue.x).isWithin(0.01f).of(b0x)
        assertThat(colBlue.y).isWithin(0.01f).of(b0y)
        assertThat(colBlue.width).isWithin(0.01f).of(60f)
        assertThat(colBlue.height).isWithin(0.01f).of(60f)

        // Authoritative layout bounds are already State 1 (Column) targets.
        val r1x = colRed.layoutX
        val r1y = colRed.layoutY
        val g1x = colGreen.layoutX
        val g1y = colGreen.layoutY
        val b1x = colBlue.layoutX
        val b1y = colBlue.layoutY
        assertThat(r1x).isWithin(0.01f).of(120f)
        assertThat(g1x).isWithin(0.01f).of(90f)
        assertThat(b1x).isWithin(0.01f).of(120f)

        // At midpoint t = 150ms: presented bounds are halfway from State 0 to State 1.
        env.rc.currentTime = 150L
        root.animatingBounds(env.rc)
        assertThat(colRed.x).isWithin(0.5f).of((r0x + r1x) / 2f)
        assertThat(colRed.y).isWithin(0.5f).of((r0y + r1y) / 2f)
        assertThat(colGreen.x).isWithin(0.5f).of((g0x + g1x) / 2f)
        assertThat(colGreen.y).isWithin(0.5f).of((g0y + g1y) / 2f)
        assertThat(colGreen.width).isWithin(0.5f).of((g0w + 120f) / 2f)
        assertThat(colGreen.height).isWithin(0.5f).of((60f + 120f) / 2f)
        assertThat(colBlue.x).isWithin(0.5f).of((b0x + b1x) / 2f)
        assertThat(colBlue.y).isWithin(0.5f).of((b0y + b1y) / 2f)

        // An unrelated relayout mid-transition must NOT reset State 1 boxes back to State 0.
        stateLayout.invalidateMeasure()
        root.layout(env.rc)
        assertThat(colRed.x).isWithin(0.5f).of((r0x + r1x) / 2f)
        assertThat(colGreen.width).isWithin(0.5f).of((g0w + 120f) / 2f)

        // At completion t = 200ms: boxes snap to Column targets and transition ends.
        env.rc.currentTime = 200L
        root.animatingBounds(env.rc)
        stateLayout.paint(env.pc)
        assertThat(colRed.x).isWithin(0.01f).of(r1x)
        assertThat(colRed.y).isWithin(0.01f).of(r1y)
        assertThat(colGreen.width).isWithin(0.01f).of(120f)
        assertThat(colGreen.height).isWithin(0.01f).of(120f)
        assertThat(colBlue.x).isWithin(0.01f).of(b1x)
        assertThat(colBlue.y).isWithin(0.01f).of(b1y)
        assertThat(colRed.mComponentAnimation).isNull()
        assertThat(stateLayout.inTransition).isFalse()
    }

    @Test
    fun stateLayout_midFlightAndMultiStateTransitionIsC0Continuous() {
        val env = TestEnv()
        val stateVarId = env.rc.mRemoteComposeState.cacheInteger(0)

        fun stateRow(rowId: Int, boxId: Int, horiz: Int, boxW: Float): Pair<RowLayout, BoxLayout> {
            val box =
                buildBox(
                    boxId,
                    listOf(
                        linearSpec(animationId = 100, motionMs = 100f),
                        WidthModifierOperation(DimensionModifierOperation.Type.EXACT, boxW),
                        HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 60f),
                    ),
                )
            val row = RowLayout(null, rowId, -1, 0f, 0f, 0f, 0f, horiz, RowLayout.CENTER, 0f)
            row.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 300f))
            row.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 120f))
            box.setParent(row)
            row.mList.add(box)
            row.inflate()
            return row to box
        }

        // State 0: box at x=0, w=60; State 1: box at x=110, w=80; State 2: box at x=240, w=60.
        val (row0, box0) = stateRow(2, 10, RowLayout.START, 60f)
        val (row1, box1) = stateRow(3, 11, RowLayout.CENTER, 80f)
        val (row2, box2) = stateRow(4, 12, RowLayout.END, 60f)

        val stateLayout = StateLayout(null, 1, -1, 0f, 0f, 0f, 0f, stateVarId)
        stateLayout.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 300f))
        stateLayout.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 120f))
        for (r in listOf(row0, row1, row2)) {
            r.setParent(stateLayout)
            stateLayout.mList.add(r)
        }
        stateLayout.inflate()

        val root = RootLayoutComponent(-1)
        root.setDocument(env.doc)
        stateLayout.setParent(root)
        root.mList.add(stateLayout)

        // Frame 0: settle in State 0 (x=0, y=30, w=60, h=60).
        env.rc.currentTime = 0L
        root.layout(env.rc)
        stateLayout.paint(env.pc)
        assertThat(box0.x).isWithin(0.01f).of(0f)
        assertThat(box0.width).isWithin(0.01f).of(60f)

        // t = 100ms: switch 0 -> 1 (target x=110, w=80).
        env.rc.currentTime = 100L
        env.rc.mRemoteComposeState.updateInteger(stateVarId, 1)
        stateLayout.paint(env.pc)
        root.layout(env.rc)
        assertThat(box1.x).isWithin(0.01f).of(0f)
        assertThat(box1.y).isWithin(0.01f).of(30f)
        assertThat(box1.width).isWithin(0.01f).of(60f)

        // t = 150ms (50% through 0 -> 1): box1 is at x=55, w=70.
        // Switch mid-flight 1 -> 2 (target x=240, w=60): box2 MUST start at (55, 30, 70, 60)!
        env.rc.currentTime = 150L
        root.animatingBounds(env.rc)
        assertThat(box1.x).isWithin(0.5f).of(55f)
        assertThat(box1.width).isWithin(0.5f).of(70f)

        env.rc.mRemoteComposeState.updateInteger(stateVarId, 2)
        stateLayout.paint(env.pc)
        root.layout(env.rc)
        assertThat(box2.x).isWithin(0.5f).of(55f)
        assertThat(box2.y).isWithin(0.01f).of(30f)
        assertThat(box2.width).isWithin(0.5f).of(70f)

        // t = 200ms (50% through 1 -> 2): box2 at x=(55+240)/2 = 147.5, w=(70+60)/2 = 65.
        env.rc.currentTime = 200L
        root.animatingBounds(env.rc)
        assertThat(box2.x).isWithin(0.5f).of(147.5f)
        assertThat(box2.width).isWithin(0.5f).of(65f)

        // t = 250ms: settle at State 2 (x=240, w=60).
        env.rc.currentTime = 250L
        root.animatingBounds(env.rc)
        stateLayout.paint(env.pc)
        assertThat(box2.x).isWithin(0.01f).of(240f)
        assertThat(box2.width).isWithin(0.01f).of(60f)
        assertThat(stateLayout.inTransition).isFalse()

        // t = 300ms: switch 2 -> 0 (target x=0, w=60), then reverse mid-flight 0 -> 2 at t = 350ms.
        env.rc.currentTime = 300L
        env.rc.mRemoteComposeState.updateInteger(stateVarId, 0)
        stateLayout.paint(env.pc)
        root.layout(env.rc)
        assertThat(box0.x).isWithin(0.01f).of(240f)

        env.rc.currentTime = 350L
        root.animatingBounds(env.rc)
        assertThat(box0.x).isWithin(0.5f).of(120f)

        env.rc.mRemoteComposeState.updateInteger(stateVarId, 2)
        stateLayout.paint(env.pc)
        root.layout(env.rc)
        assertThat(box2.x).isWithin(0.5f).of(120f)

        env.rc.currentTime = 450L
        root.animatingBounds(env.rc)
        stateLayout.paint(env.pc)
        assertThat(box2.x).isWithin(0.01f).of(240f)
        assertThat(stateLayout.inTransition).isFalse()
    }

    @Test
    fun fitBoxSwap_doesNotAnimateHiddenDescendantsFromZero_andResizesCleanly() {
        val env = TestEnv()

        // Mirrors WeatherDay: FitBox(fillMaxWidth) with:
        // - wide row (fillMaxWidth, widthIn(min=200)): Box(70) + w(1) + Box(70) + w(1) + Box(60)
        // - narrow row (fillMaxWidth): Box(26) + w(1) + Box(70) + w(1) + Box(60)
        fun weatherDayRow(
            rowId: Int,
            baseChildId: Int,
            dayW: Float,
            minRowW: Float?,
        ): Pair<RowLayout, List<BoxLayout>> {
            val dayBox =
                buildBox(
                    baseChildId,
                    listOf(
                        WidthModifierOperation(DimensionModifierOperation.Type.EXACT, dayW),
                        HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 24f),
                    ),
                    spec = linearSpec(motionMs = 100f, visMs = 100f),
                )
            val sp1 =
                buildBox(
                    baseChildId + 1,
                    listOf(
                        WidthModifierOperation(DimensionModifierOperation.Type.WEIGHT, 1f),
                        WidthInModifierOperation(0f, Float.MAX_VALUE),
                        HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 24f),
                    ),
                    spec = linearSpec(motionMs = 100f, visMs = 100f),
                )
            val midBox =
                buildBox(
                    baseChildId + 2,
                    listOf(
                        WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 70f),
                        HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 24f),
                    ),
                    spec = linearSpec(motionMs = 100f, visMs = 100f),
                )
            val sp2 =
                buildBox(
                    baseChildId + 3,
                    listOf(
                        WidthModifierOperation(DimensionModifierOperation.Type.WEIGHT, 1f),
                        WidthInModifierOperation(0f, Float.MAX_VALUE),
                        HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 24f),
                    ),
                    spec = linearSpec(motionMs = 100f, visMs = 100f),
                )
            val tempBox =
                buildBox(
                    baseChildId + 4,
                    listOf(
                        WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 60f),
                        HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 24f),
                    ),
                    spec = linearSpec(motionMs = 100f, visMs = 100f),
                )
            val row =
                RowLayout(null, rowId, -1, 0f, 0f, 0f, 0f, RowLayout.START, RowLayout.CENTER, 0f)
            row.mList.add(linearSpec(motionMs = 100f, visMs = 100f))
            row.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
            if (minRowW != null) {
                row.mList.add(WidthInModifierOperation(minRowW, Float.MAX_VALUE))
            }
            val children = listOf(dayBox, sp1, midBox, sp2, tempBox)
            for (c in children) {
                c.setParent(row)
                row.mList.add(c)
            }
            row.inflate()
            return row to children
        }

        val (wideRow, wideChildren) = weatherDayRow(2, 10, 70f, 200f)
        val (narrowRow, narrowChildren) = weatherDayRow(3, 20, 26f, null)

        val fitBox =
            FitBoxLayout(null, 1, -1, 0f, 0f, 0f, 0f, FitBoxLayout.CENTER, FitBoxLayout.CENTER)
        fitBox.mList.add(linearSpec(motionMs = 100f, visMs = 100f))
        fitBox.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.FILL))
        wideRow.setParent(fitBox)
        narrowRow.setParent(fitBox)
        fitBox.mList.add(wideRow)
        fitBox.mList.add(narrowRow)
        fitBox.inflate()

        val root = RootLayoutComponent(-1)
        root.setDocument(env.doc)
        fitBox.setParent(root)
        root.mList.add(fitBox)

        // Frame 0 at w = 260: wideRow selected; narrowRow hidden and its children never polluted.
        env.rc.mWidth = 260f
        env.rc.mHeight = 100f
        env.rc.currentTime = 0L
        root.layout(env.rc)
        assertThat(wideChildren[4].x).isEqualTo(200f)
        assertThat(narrowChildren.all { it.mFirstLayout }).isTrue()

        // Resize to w = 180 (< 200): swaps wideRow -> narrowRow!
        env.rc.mWidth = 180f
        env.rc.currentTime = 200L
        root.invalidateMeasure()
        root.layout(env.rc)

        // Narrow row children MUST snap immediately to 180px layout (no fly-out from 0,0!):
        // Box(26)@0, sp1(12)@26, mid(70)@38, sp2(12)@108, temp(60)@120.
        assertThat(narrowChildren[0].x).isWithin(0.01f).of(0f)
        assertThat(narrowChildren[0].width).isWithin(0.01f).of(26f)
        assertThat(narrowChildren[2].x).isWithin(0.01f).of(38f)
        assertThat(narrowChildren[4].x).isWithin(0.01f).of(120f)
        assertThat(narrowChildren[4].width).isWithin(0.01f).of(60f)
        assertThat(narrowChildren[4].mComponentAnimation).isNull()

        // Exiting wideRow stays visible during fade-out and keeps its children at 260px coords.
        assertThat(wideRow.isVisible).isTrue()
        assertThat(wideRow.mComponentAnimation!!.isExiting).isTrue()
        assertThat(wideChildren[4].x).isWithin(0.01f).of(200f)

        // Complete fade at t = 300ms: wideRow becomes GONE.
        env.rc.currentTime = 300L
        root.animatingBounds(env.rc)
        assertThat(wideRow.isGone).isTrue()

        // Continue resizing narrowRow: 180 -> 168 (mid-flight t = 350ms -> temp moves 120 -> 108).
        env.rc.mWidth = 168f
        env.rc.currentTime = 300L
        root.invalidateMeasure()
        root.layout(env.rc)
        env.rc.currentTime = 350L
        root.animatingBounds(env.rc)
        assertThat(narrowChildren[4].x).isWithin(0.5f).of(114f)
        env.rc.currentTime = 400L
        root.animatingBounds(env.rc)
        assertThat(narrowChildren[4].x).isWithin(0.01f).of(108f)

        // Shrink below 156 (w = 140): FitBox self-hides; widen back to 240: wideRow recovers
        // cleanly and snaps descendants to 240px coords (temp@180, NOT stale 200!).
        env.rc.mWidth = 140f
        env.rc.currentTime = 500L
        root.invalidateMeasure()
        root.layout(env.rc)
        env.rc.currentTime = 600L
        root.animatingBounds(env.rc)
        assertThat(fitBox.isGone).isTrue()

        env.rc.mWidth = 240f
        env.rc.currentTime = 700L
        root.invalidateMeasure()
        root.layout(env.rc)
        assertThat(fitBox.isGone).isFalse()
        assertThat(wideRow.isGone).isFalse()
        assertThat(wideChildren[4].x).isWithin(0.01f).of(180f)
        assertThat(wideChildren[4].mComponentAnimation).isNull()
    }

    @Test
    fun decoratorLayoutCompositional_tracksLiveAnimatedBoundsDuringResize() {
        val env = TestEnv()
        var lastDecW = -1f
        var lastDecH = -1f
        val spyDecorator =
            object : DecoratorModifierOperation() {
                override fun write(buffer: androidx.compose.remote.core.WireBuffer) {}

                override fun serializeToString(
                    indent: Int,
                    serializer: androidx.compose.remote.core.operations.utilities.StringSerializer,
                ) {}

                override fun serialize(
                    serializer: androidx.compose.remote.core.serialize.MapSerializer
                ) {}

                override fun paint(context: PaintContext) {}

                override fun layout(
                    context: RemoteContext,
                    component: Component,
                    width: Float,
                    height: Float,
                ) {
                    lastDecW = width
                    lastDecH = height
                }
            }

        val card =
            buildBox(
                1,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.FILL),
                    HeightModifierOperation(DimensionModifierOperation.Type.FILL),
                    PaddingModifierOperation(16f, 16f, 16f, 16f),
                    spyDecorator,
                    PaddingModifierOperation(8f, 8f, 8f, 8f),
                ),
                spec = linearSpec(motionMs = 100f, visMs = 100f),
            )
        val root = RootLayoutComponent(-1)
        root.setDocument(env.doc)
        card.setParent(root)
        root.mList.add(card)

        // Frame 0 at 300x400: decorator frame is (300 - 32) x (400 - 32) = 268 x 368.
        env.rc.mWidth = 300f
        env.rc.mHeight = 400f
        env.rc.currentTime = 0L
        root.layout(env.rc)
        assertThat(lastDecW).isWithin(0.01f).of(268f)
        assertThat(lastDecH).isWithin(0.01f).of(368f)

        // Resize to 200x300 at t = 100ms: at t = 150ms (50%), card is 250x350 -> decorator MUST
        // be 218x318 (NOT snapped early to final 168x268!).
        env.rc.mWidth = 200f
        env.rc.mHeight = 300f
        env.rc.currentTime = 100L
        root.invalidateMeasure()
        root.layout(env.rc)

        env.rc.currentTime = 150L
        root.animatingBounds(env.rc)
        assertThat(lastDecW).isWithin(0.5f).of(218f)
        assertThat(lastDecH).isWithin(0.5f).of(318f)

        // Completion at t = 200ms: settles cleanly at exact final 168x268.
        env.rc.currentTime = 200L
        root.animatingBounds(env.rc)
        assertThat(lastDecW).isWithin(0.01f).of(168f)
        assertThat(lastDecH).isWithin(0.01f).of(268f)
    }

    @Test
    fun customVisibilityAnimation_drawComponentContentPaintsDuringCompositionalEnterAndExit() {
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
            FloatFunctionDefine(401, intArrayOf(800, 801, 802, 803, 804)).apply {
                list.add(DrawContent())
            }
        val exitFn =
            FloatFunctionDefine(402, intArrayOf(810, 811, 812, 813, 814)).apply {
                list.add(DrawContent())
            }
        env.objects[401] = enterFn
        env.objects[402] = exitFn

        val spec =
            AnimationSpec(
                1,
                600f,
                GeneralEasing.CUBIC_LINEAR,
                1000f,
                GeneralEasing.CUBIC_LINEAR,
                AnimationSpec.ANIMATION.CUSTOM,
                AnimationSpec.ANIMATION.CUSTOM,
                401,
                402,
                AnimationSpec.SEQUENCE.AFTER,
                AnimationSpec.SEQUENCE.CONCURRENT,
            )
        val card =
            buildBox(
                10,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 300f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 64f),
                    BackgroundModifierOperation(0, 0, 0, 0, 1f, 0.3f, 0.1f, 1f, 0),
                ),
                spec = spec,
            )
        val root = RootLayoutComponent(-1)
        root.setDocument(env.doc)
        card.setParent(root)
        root.mList.add(card)

        // Frame 0: initial layout VISIBLE.
        env.rc.currentTime = 0L
        root.layout(env.rc)

        // Toggle VISIBLE -> GONE (concurrent custom exit, 1000ms).
        card.setVisibility(Component.Visibility.GONE)
        env.rc.currentTime = 1000L
        root.layout(env.rc)

        // Mid-exit at t = 1500ms: DrawContent MUST invoke saveLayer + paint the card background!
        saveLayerCalls = 0
        drawRectCalls = 0
        env.rc.currentTime = 1500L
        root.animatingBounds(env.rc)
        card.paint(env.pc)
        assertThat(env.floats[810]).isWithin(0.05f).of(0.5f)
        assertThat(saveLayerCalls).isEqualTo(1)
        assertThat(drawRectCalls).isEqualTo(1)

        // Complete exit at t = 2100ms.
        env.rc.currentTime = 2100L
        root.animatingBounds(env.rc)
        assertThat(card.isGone).isTrue()

        // Toggle GONE -> VISIBLE (AFTER enter: 600ms frozen delay + 1000ms custom enter).
        card.setVisibility(Component.Visibility.VISIBLE)
        env.rc.currentTime = 3000L
        root.layout(env.rc)

        // During AFTER delay (t = 3300ms): frozen hidden (0 paints).
        saveLayerCalls = 0
        drawRectCalls = 0
        env.rc.currentTime = 3300L
        root.animatingBounds(env.rc)
        card.paint(env.pc)
        assertThat(saveLayerCalls).isEqualTo(0)
        assertThat(drawRectCalls).isEqualTo(0)

        // Mid-enter at t = 4100ms (500ms into 1000ms enter): DrawContent MUST paint card content!
        saveLayerCalls = 0
        drawRectCalls = 0
        env.rc.currentTime = 4100L
        root.animatingBounds(env.rc)
        card.paint(env.pc)
        assertThat(env.floats[800]).isWithin(0.05f).of(0.5f)
        assertThat(saveLayerCalls).isEqualTo(1)
        assertThat(drawRectCalls).isEqualTo(1)
    }

    @Test
    fun rootTargetViewport_reachesFixedPointOnWrapContentAndSelfHiddenRoots() {
        val env = TestEnv()
        var layoutPassCount = 0
        val child =
            buildBox(
                10,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 120f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
            )
        val wrapBox =
            object : BoxLayout(null, 1, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP) {
                override fun measureInnerCompositional(
                    context: PaintContext,
                    minWidth: Float,
                    maxWidth: Float,
                    minHeight: Float,
                    maxHeight: Float,
                    measure: androidx.compose.remote.core.operations.layout.measure.MeasurePass,
                    outSize: androidx.compose.remote.core.operations.layout.measure.Size,
                ) {
                    layoutPassCount++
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
        wrapBox.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.WRAP))
        wrapBox.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.WRAP))
        child.setParent(wrapBox)
        wrapBox.mList.add(child)
        wrapBox.inflate()

        val root = RootLayoutComponent(-1)
        root.setDocument(env.doc)
        wrapBox.setParent(root)
        root.mList.add(wrapBox)
        CoreDocument::class
            .java
            .getDeclaredField("mRootLayoutComponent")
            .apply { isAccessible = true }
            .set(env.doc, root)

        // Frame 0 at viewport 360x640: wrapBox measures to 120x40 (!= 360x640).
        env.doc.measure(env.rc, 0f, 360f, 0f, 640f)
        assertThat(wrapBox.width).isWithin(0.01f).of(120f)
        assertThat(wrapBox.height).isWithin(0.01f).of(40f)
        assertThat(layoutPassCount).isEqualTo(1)
        assertThat(root.hasLastRootTargetSize()).isTrue()
        assertThat(root.lastRootTargetWidth).isWithin(0.01f).of(360f)
        assertThat(root.lastRootTargetHeight).isWithin(0.01f).of(640f)

        // Subsequent frames at the SAME 360x640 viewport MUST NOT trigger redundant relayouts
        // even though measured root size (120x40) != viewport (360x640).
        env.doc.measure(env.rc, 0f, 360f, 0f, 640f)
        env.doc.measure(env.rc, 0f, 360f, 0f, 640f)
        assertThat(layoutPassCount).isEqualTo(1)

        // Changing viewport to 300x500 triggers exactly 1 new measure pass, then converges again.
        env.doc.measure(env.rc, 0f, 300f, 0f, 500f)
        assertThat(layoutPassCount).isEqualTo(2)
        env.doc.measure(env.rc, 0f, 300f, 0f, 500f)
        assertThat(layoutPassCount).isEqualTo(2)
    }

    @Test
    fun measurePass_underOptimizationNone_seedsFromAuthoritativeLayoutBoundsDuringAnimation() {
        val env = TestEnv()
        env.doc.setOptimizationLevel(CoreDocument.OPTIMIZATION_NONE)

        val box =
            buildBox(
                10,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 100f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                ),
                spec = linearSpec(motionMs = 100f),
            )

        // Frame 0: initial layout at (0, 0, 100, 50).
        env.rc.currentTime = 0L
        val pass0 = MeasurePass().apply { setContext(env.rc) }
        pass0.get(box).apply {
            setX(0f)
            setY(0f)
            setW(100f)
            setH(50f)
            setVisibility(Component.Visibility.VISIBLE)
        }
        box.layout(env.rc, pass0)

        // Frame 1 at t = 0ms: authoritative layout moves to (200, 40, 160, 80).
        val pass1 = MeasurePass().apply { setContext(env.rc) }
        pass1.get(box).apply {
            setX(200f)
            setY(40f)
            setW(160f)
            setH(80f)
            setVisibility(Component.Visibility.VISIBLE)
        }
        box.layout(env.rc, pass1)

        // Advance to t = 50ms (50% through animation): presented box is (100, 20, 130, 65),
        // while authoritative layout snapshot remains (200, 40, 160, 80).
        env.rc.currentTime = 50L
        box.animatingBounds(env.rc)
        assertThat(box.x).isWithin(0.01f).of(100f)
        assertThat(box.width).isWithin(0.01f).of(130f)
        assertThat(box.layoutX).isWithin(0.01f).of(200f)
        assertThat(box.layoutWidth).isWithin(0.01f).of(160f)

        // Base MeasurePass (used when OPTIMIZATION_FLAT_MEASURE_PASS is off) MUST seed from
        // authoritative layout bounds, never from presented animation bounds.
        val pass2 = MeasurePass().apply { setContext(env.rc) }
        val seeded = pass2.get(box)
        assertThat(seeded.x).isWithin(0.01f).of(200f)
        assertThat(seeded.y).isWithin(0.01f).of(40f)
        assertThat(seeded.w).isWithin(0.01f).of(160f)
        assertThat(seeded.h).isWithin(0.01f).of(80f)
        assertThat(seeded.visibility).isEqualTo(Component.Visibility.VISIBLE)
    }

    @Test
    fun componentAnimationPaint_doesNotMutateBoundsWhenTicked_andRestoresOnDirectPaint() {
        val env = TestEnv()
        val paintedTranslateX = mutableListOf<Float>()
        whenever(env.pc.translate(any(), any())).thenAnswer { inv ->
            paintedTranslateX.add(inv.getArgument(0))
            Unit
        }

        val box =
            buildBox(
                11,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 80f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f),
                ),
                spec = linearSpec(motionMs = 100f),
            )

        // Frame 0: initial layout at x = 0, w = 80.
        env.rc.currentTime = 0L
        val pass0 = MeasurePass().apply { setContext(env.rc) }
        pass0.get(box).apply {
            setX(0f)
            setY(0f)
            setW(80f)
            setH(40f)
            setVisibility(Component.Visibility.VISIBLE)
        }
        box.layout(env.rc, pass0)

        // Frame 1: target layout moves to x = 200, w = 120.
        val pass1 = MeasurePass().apply { setContext(env.rc) }
        pass1.get(box).apply {
            setX(200f)
            setY(0f)
            setW(120f)
            setH(40f)
            setVisibility(Component.Visibility.VISIBLE)
        }
        box.layout(env.rc, pass1)

        // Normal path: tickAnimationsCompositional at t = 50ms sets presented box (100, 0, 100, 40)
        // and paint() at the same timestamp paints at x = 100 without mutating layout or bounds.
        env.rc.currentTime = 50L
        box.animatingBounds(env.rc)
        paintedTranslateX.clear()
        box.paint(env.pc)
        assertThat(paintedTranslateX).contains(100f)
        assertThat(box.x).isWithin(0.01f).of(100f)
        assertThat(box.width).isWithin(0.01f).of(100f)
        assertThat(box.layoutX).isWithin(0.01f).of(200f)
        assertThat(box.layoutWidth).isWithin(0.01f).of(120f)

        // Direct paint() at a new timestamp t = 75ms WITHOUT calling animatingBounds() first:
        // paints at interpolated x = 150 and restores the component's prior bounds on exit!
        env.rc.currentTime = 75L
        paintedTranslateX.clear()
        box.paint(env.pc)
        assertThat(paintedTranslateX).contains(150f)
        assertThat(box.x).isWithin(0.01f).of(100f)
        assertThat(box.width).isWithin(0.01f).of(100f)
        assertThat(box.layoutX).isWithin(0.01f).of(200f)
        assertThat(box.layoutWidth).isWithin(0.01f).of(120f)
    }

    @Test
    fun idleExitToGone_preservesPriorAuthoritativeBoxInsteadOfZero() {
        val env = TestEnv()
        val box =
            buildBox(
                12,
                listOf(
                    WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 80f),
                    HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 50f),
                ),
                spec = linearSpec(motionMs = 100f, visMs = 100f),
            )

        // Frame 0: idle component settled at (120, 40, 80, 50) with mComponentAnimation == null.
        env.rc.currentTime = 0L
        val pass0 = MeasurePass().apply { setContext(env.rc) }
        pass0.get(box).apply {
            setX(120f)
            setY(40f)
            setW(80f)
            setH(50f)
            setVisibility(Component.Visibility.VISIBLE)
        }
        box.layout(env.rc, pass0)
        assertThat(box.mComponentAnimation).isNull()

        // Frame 1: container hides box via OVERRIDE_GONE with unplaced (0, 0, 0, 0) coordinates.
        env.rc.currentTime = 100L
        val pass1 = MeasurePass().apply { setContext(env.rc) }
        pass1.get(box).apply {
            setX(0f)
            setY(0f)
            setW(0f)
            setH(0f)
            setVisibility(
                Component.Visibility.add(
                    Component.Visibility.VISIBLE,
                    Component.Visibility.OVERRIDE_GONE,
                )
            )
        }
        box.layout(env.rc, pass1)

        // Mid-exit at t = 150ms: exit fade MUST remain at prior box (120, 40, 80, 50), not (0,0)!
        env.rc.currentTime = 150L
        box.animatingBounds(env.rc)
        assertThat(box.mComponentAnimation).isNotNull()
        assertThat(box.x).isWithin(0.01f).of(120f)
        assertThat(box.y).isWithin(0.01f).of(40f)
        assertThat(box.width).isWithin(0.01f).of(80f)
        assertThat(box.height).isWithin(0.01f).of(50f)
        assertThat(box.mComponentAnimation!!.presentedAlpha).isWithin(0.05f).of(0.5f)
    }

    @Test
    fun dynamicPartialRelayout_deepWrapChainEscalation_remainsLinearAndPreservesCleanSiblings() {
        val env = TestEnv()
        env.doc.setOptimizationLevel(CoreDocument.OPTIMIZATION_ALL)

        var leafMeasures = 0
        var siblingMeasures = 0
        val leafWidthMod = WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 40f)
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
        leaf.mList.add(leafWidthMod)
        leaf.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f))
        leaf.inflate()

        // Depth-10 chain of WRAP ColumnLayouts inside a fixed-size card, each with a clean sibling.
        val wrappers = mutableListOf<ColumnLayout>()
        var current: Component = leaf
        for (level in 10 downTo 1) {
            val sibling =
                object :
                    BoxLayout(
                        null,
                        level * 10 + 1,
                        -1,
                        0f,
                        0f,
                        0f,
                        0f,
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                    override fun measureInnerCompositional(
                        context: PaintContext,
                        minWidth: Float,
                        maxWidth: Float,
                        minHeight: Float,
                        maxHeight: Float,
                        measure: MeasurePass,
                        outSize: androidx.compose.remote.core.operations.layout.measure.Size,
                    ) {
                        siblingMeasures++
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
            sibling.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 30f))
            sibling.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 10f))
            sibling.inflate()

            val col =
                ColumnLayout(
                    null,
                    level * 10,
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
            sibling.setParent(col)
            current.setParent(col)
            col.mList.add(sibling)
            col.mList.add(current)
            col.inflate()
            wrappers.add(col)
            current = col
        }

        val tightCard = BoxLayout(null, 5, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
        tightCard.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 300f))
        tightCard.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 400f))
        current.setParent(tightCard)
        tightCard.mList.add(current)
        tightCard.inflate()

        val root = RootLayoutComponent(-1)
        root.setDocument(env.doc)
        tightCard.setParent(root)
        root.mList.add(tightCard)
        root.assignIds(-100)

        // Initial full layout: every node measured once.
        root.layout(env.rc)
        assertThat(leafMeasures).isEqualTo(1)
        assertThat(siblingMeasures).isEqualTo(10)
        for (w in wrappers) {
            assertThat(w.layoutWidth).isWithin(0.01f).of(40f)
        }

        // Grow leaf width 40 -> 90 and run dynamic partial layout.
        // Without direct tight-boundary escalation + cache preservation, a depth-10 wrap chain
        // re-measured the leaf 11 times and clean siblings ~55 times.
        leafMeasures = 0
        siblingMeasures = 0
        leafWidthMod.setValue(90f)
        leaf.invalidateMeasure()
        root.layout(env.rc)

        assertThat(leaf.layoutWidth).isWithin(0.01f).of(90f)
        for (w in wrappers) {
            assertThat(w.layoutWidth).isWithin(0.01f).of(90f)
        }
        assertThat(leafMeasures).isAtMost(2)
        assertThat(siblingMeasures).isEqualTo(0)

        // Same test with NO tight ancestor above the depth-10 chain (escalates straight to root):
        // leaf is still measured at most twice (1 local probe + 1 root pass), never 11 times!
        val root2 = RootLayoutComponent(-2)
        root2.setDocument(env.doc)
        val leaf2Mod = WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 40f)
        var leaf2Measures = 0
        val leaf2 =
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
                    leaf2Measures++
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
        leaf2.mList.add(leaf2Mod)
        leaf2.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f))
        leaf2.inflate()

        var cur2: Component = leaf2
        val wrappers2 = mutableListOf<ColumnLayout>()
        for (level in 10 downTo 1) {
            val col =
                ColumnLayout(
                    null,
                    700 + level,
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
            cur2.setParent(col)
            col.mList.add(cur2)
            col.inflate()
            wrappers2.add(col)
            cur2 = col
        }
        cur2.setParent(root2)
        root2.mList.add(cur2)
        root2.assignIds(-200)

        root2.layout(env.rc)
        leaf2Measures = 0
        leaf2Mod.setValue(90f)
        leaf2.invalidateMeasure()
        root2.layout(env.rc)
        for (w in wrappers2) {
            assertThat(w.layoutWidth).isWithin(0.01f).of(90f)
        }
        assertThat(leaf2Measures).isAtMost(2)
    }

    @Test
    fun flatMeasurePass_layoutAndRelayout_avoidDocumentTreeDfs_O_1() {
        val env = TestEnv()
        env.doc.setOptimizationLevel(CoreDocument.OPTIMIZATION_ALL)

        var dfsCalls = 0
        val root =
            object : RootLayoutComponent(1, 0f, 0f, 400f, 400f, null, -1) {
                override fun getComponent(cid: Int): Component? {
                    dfsCalls++
                    return super.getComponent(cid)
                }
            }
        root.setDocument(env.doc)
        val rootField = CoreDocument::class.java.getDeclaredField("mRootLayoutComponent")
        rootField.isAccessible = true
        rootField.set(env.doc, root)

        val flow =
            FlowLayout(
                root,
                10,
                -1,
                RowLayout.START,
                RowLayout.TOP,
                4f,
                Int.MAX_VALUE,
                Int.MAX_VALUE,
            )
        flow.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        flow.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.WRAP))

        val leafWMod = WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 50f)
        var targetLeaf: BoxLayout? = null
        for (i in 0 until 8) {
            val child = BoxLayout(flow, 100 + i, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
            child.mList.add(
                if (i == 0) leafWMod
                else WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 40f)
            )
            child.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f))
            child.inflate()
            flow.mList.add(child)
            if (i == 0) targetLeaf = child
        }
        flow.inflate()
        root.mList.add(flow)
        root.assignIds(-500)
        env.doc.assignLayoutIndices(root, 0)

        // Full layout + partial relayout must use O(1) FlatMeasurePass indexing without
        // ever invoking RootLayoutComponent.getComponent(id) DFS.
        root.layout(env.rc)
        assertThat(dfsCalls).isEqualTo(0)
        assertThat(targetLeaf!!.layoutWidth).isWithin(0.01f).of(50f)

        leafWMod.setValue(80f)
        targetLeaf.invalidateMeasure()
        root.layout(env.rc)
        assertThat(dfsCalls).isEqualTo(0)
        assertThat(targetLeaf.layoutWidth).isWithin(0.01f).of(80f)
    }

    @Test
    fun dynamicPartialRelayout_nestedBoundaryBelowCachedContainer_isStillMeasured() {
        val env = TestEnv()
        var middleMeasures = 0
        var leafMeasures = 0
        val trigger = BoxLayout(null, 20, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
        trigger.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 20f))
        trigger.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f))
        trigger.inflate()
        val leaf =
            object : BoxLayout(null, 40, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP) {
                override fun measureInnerCompositional(
                    context: PaintContext,
                    minWidth: Float,
                    maxWidth: Float,
                    minHeight: Float,
                    maxHeight: Float,
                    measure: MeasurePass,
                    outSize: Size,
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
        val inner = BoxLayout(null, 35, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
        inner.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 80f))
        inner.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f))
        inner.mList.add(leaf)
        inner.inflate()
        val middle =
            object : RowLayout(null, 30, -1, 0f, 0f, 0f, 0f, RowLayout.START, RowLayout.TOP, 0f) {
                override fun measureInnerCompositional(
                    context: PaintContext,
                    minWidth: Float,
                    maxWidth: Float,
                    minHeight: Float,
                    maxHeight: Float,
                    measure: MeasurePass,
                    outSize: Size,
                ) {
                    middleMeasures++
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
        middle.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        middle.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f))
        middle.mList.add(inner)
        middle.inflate()
        val outer =
            ColumnLayout(null, 10, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 0f)
        outer.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        outer.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        outer.mList.add(trigger)
        outer.mList.add(middle)
        outer.inflate()
        val root = RootLayoutComponent(-1)
        root.setDocument(env.doc)
        outer.setParent(root)
        root.mList.add(outer)
        root.assignIds(-100)
        root.layout(env.rc)
        middleMeasures = 0
        leafMeasures = 0

        trigger.invalidateMeasure()
        leaf.invalidateMeasure()
        root.layout(env.rc)

        assertThat(leafMeasures).isEqualTo(1)
        assertThat(middleMeasures).isEqualTo(0)
        assertThat(inner.mNeedsMeasure).isFalse()
        assertThat(leaf.mNeedsMeasure).isFalse()
    }

    @Test
    fun dynamicPartialRelayout_nestedBoundarySizeChange_reEscalatesToProcessedTightAncestor() {
        val env = TestEnv()
        val trigger = BoxLayout(null, 20, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
        trigger.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 20f))
        trigger.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 10f))
        trigger.inflate()
        val leafHeightMod = HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 20f)
        val leaf = BoxLayout(null, 40, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
        leaf.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 40f))
        leaf.mList.add(leafHeightMod)
        leaf.inflate()
        val inner = BoxLayout(null, 35, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
        inner.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.WRAP))
        inner.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.WRAP))
        inner.mList.add(leaf)
        inner.inflate()
        val middle =
            ColumnLayout(null, 30, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 0f)
        middle.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.WRAP))
        middle.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.WRAP))
        middle.mList.add(inner)
        middle.inflate()
        val below = BoxLayout(null, 50, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
        below.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 20f))
        below.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 10f))
        below.inflate()
        val outer =
            ColumnLayout(null, 10, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 0f)
        outer.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        outer.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        outer.mList.add(trigger)
        outer.mList.add(middle)
        outer.mList.add(below)
        outer.inflate()
        val root = RootLayoutComponent(-1)
        root.setDocument(env.doc)
        outer.setParent(root)
        root.mList.add(outer)
        root.assignIds(-100)
        root.layout(env.rc)
        assertThat(below.layoutY).isWithin(0.01f).of(30f)

        trigger.invalidateMeasure()
        leafHeightMod.setValue(60f)
        leaf.invalidateMeasure()
        root.layout(env.rc)

        assertThat(leaf.layoutHeight).isWithin(0.01f).of(60f)
        assertThat(middle.layoutHeight).isWithin(0.01f).of(60f)
        assertThat(below.layoutY).isWithin(0.01f).of(70f)
        assertThat(outer.mNeedsMeasure).isFalse()
    }

    @Test
    fun dynamicPartialRelayout_nestedBoundaryBecomingVisible_isNotClearedByStaleGoneSlot() {
        val env = TestEnv()
        var leafMeasures = 0
        val trigger = BoxLayout(null, 20, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
        trigger.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 20f))
        trigger.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 10f))
        trigger.inflate()
        val leaf =
            object : BoxLayout(null, 40, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP) {
                override fun measureInnerCompositional(
                    context: PaintContext,
                    minWidth: Float,
                    maxWidth: Float,
                    minHeight: Float,
                    maxHeight: Float,
                    measure: MeasurePass,
                    outSize: Size,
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
        val inner = BoxLayout(null, 35, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
        inner.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 80f))
        inner.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f))
        inner.mList.add(leaf)
        inner.inflate()
        val middle = BoxLayout(null, 30, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
        middle.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        middle.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 60f))
        middle.mList.add(inner)
        middle.inflate()
        val outer =
            ColumnLayout(null, 10, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 0f)
        outer.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        outer.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        outer.mList.add(trigger)
        outer.mList.add(middle)
        outer.inflate()
        val root = RootLayoutComponent(-1)
        root.setDocument(env.doc)
        outer.setParent(root)
        root.mList.add(outer)
        root.assignIds(-100)
        root.layout(env.rc)
        inner.setVisibility(Component.Visibility.GONE)
        root.layout(env.rc)
        assertThat(Component.Visibility.isGone(inner.layoutVis)).isTrue()
        leafMeasures = 0

        trigger.invalidateMeasure()
        inner.setScheduledVisibility(Component.Visibility.VISIBLE)
        leaf.invalidateMeasure()
        root.layout(env.rc)

        assertThat(leafMeasures).isEqualTo(1)
        assertThat(inner.layoutVis).isEqualTo(Component.Visibility.VISIBLE)
        assertThat(inner.mNeedsMeasure).isFalse()
    }

    @Test
    fun dynamicPartialRelayout_nestedStateLayoutBelowCachedContainer_clearsNeedsMeasureOnMeasure() {
        val env = TestEnv()
        env.ints[77] = 0
        var paneMeasures = 0
        val trigger = BoxLayout(null, 20, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
        trigger.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 20f))
        trigger.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 10f))
        trigger.inflate()
        val pane0 =
            object : BoxLayout(null, 40, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP) {
                override fun measureInnerCompositional(
                    context: PaintContext,
                    minWidth: Float,
                    maxWidth: Float,
                    minHeight: Float,
                    maxHeight: Float,
                    measure: MeasurePass,
                    outSize: Size,
                ) {
                    paneMeasures++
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
        pane0.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 80f))
        pane0.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f))
        pane0.inflate()
        val stateLayout = StateLayout(null, 35, -1, 0f, 0f, 0f, 0f, 77)
        stateLayout.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 80f))
        stateLayout.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f))
        stateLayout.mList.add(pane0)
        stateLayout.inflate()
        val inner = BoxLayout(null, 32, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
        inner.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 80f))
        inner.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 40f))
        inner.mList.add(stateLayout)
        inner.inflate()
        val middle = BoxLayout(null, 30, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
        middle.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        middle.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 60f))
        middle.mList.add(inner)
        middle.inflate()
        val outer =
            ColumnLayout(null, 10, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 0f)
        outer.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        outer.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        outer.mList.add(trigger)
        outer.mList.add(middle)
        outer.inflate()
        val root = RootLayoutComponent(-1)
        root.setDocument(env.doc)
        outer.setParent(root)
        root.mList.add(outer)
        root.assignIds(-100)
        root.layout(env.rc)
        assertThat(stateLayout.mNeedsMeasure).isFalse()
        paneMeasures = 0

        trigger.invalidateMeasure()
        pane0.invalidateMeasure()
        root.layout(env.rc)

        assertThat(paneMeasures).isEqualTo(1)
        assertThat(stateLayout.mNeedsMeasure).isFalse()
        assertThat(pane0.mNeedsMeasure).isFalse()
    }

    @Test
    fun stablyGoneComponent_invalidateMeasure_doesNotDirtyVisibleAncestorsOrRequestRepaint() {
        val env = TestEnv()
        whenever(env.rc.isAnimationEnabled()).thenReturn(false)
        var leafMeasures = 0
        val leaf =
            object : BoxLayout(null, 40, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP) {
                override fun measureInnerCompositional(
                    context: PaintContext,
                    minWidth: Float,
                    maxWidth: Float,
                    minHeight: Float,
                    maxHeight: Float,
                    measure: MeasurePass,
                    outSize: Size,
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
        val goneContainer = BoxLayout(null, 30, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
        goneContainer.mList.add(leaf)
        goneContainer.inflate()
        val goneSibling = BoxLayout(null, 20, -1, 0f, 0f, 0f, 0f, BoxLayout.START, BoxLayout.TOP)
        goneSibling.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 20f))
        goneSibling.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 10f))
        goneSibling.inflate()
        val outer =
            ColumnLayout(null, 10, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 0f)
        outer.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        outer.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        outer.mList.add(goneSibling)
        outer.mList.add(goneContainer)
        outer.inflate()
        val root = RootLayoutComponent(-1)
        root.setDocument(env.doc)
        outer.setParent(root)
        root.mList.add(outer)
        root.assignIds(-100)

        goneSibling.setVisibility(Component.Visibility.GONE)
        goneContainer.setVisibility(Component.Visibility.GONE)
        root.layout(env.rc)
        root.mNeedsRepaint = false
        leafMeasures = 0

        // Invalidating a stably GONE component must mark itself dirty without dirtying visible
        // ancestors or requesting a root repaint.
        goneSibling.invalidateMeasure()
        assertThat(goneSibling.mNeedsMeasure).isTrue()
        assertThat(outer.mNeedsMeasure).isFalse()
        assertThat(root.needsMeasure()).isFalse()
        assertThat(root.doesNeedsRepaint()).isFalse()

        // Invalidating a VISIBLE descendant inside a stably GONE container must stop at the GONE
        // ancestor and not request a root repaint.
        leaf.invalidateMeasure()
        assertThat(leaf.mNeedsMeasure).isTrue()
        assertThat(goneContainer.mNeedsMeasure).isTrue()
        assertThat(outer.mNeedsMeasure).isFalse()
        assertThat(root.needsMeasure()).isFalse()
        assertThat(root.doesNeedsRepaint()).isFalse()

        // Transitioning back to VISIBLE must propagate and re-measure the previously-GONE subtree.
        goneContainer.setVisibility(Component.Visibility.VISIBLE)
        assertThat(root.needsMeasure()).isTrue()
        assertThat(root.doesNeedsRepaint()).isTrue()
        root.layout(env.rc)
        assertThat(leafMeasures).isEqualTo(1)
        assertThat(goneContainer.mNeedsMeasure).isFalse()
        assertThat(leaf.mNeedsMeasure).isFalse()
    }

    @Test
    fun stablyGoneCoreText_repeatedUpdateVariables_doesNotCauseRepaintLoop() {
        val env = TestEnv()
        whenever(env.rc.isAnimationEnabled()).thenReturn(false)
        var currentText = ""
        whenever(env.rc.getText(76)).thenAnswer { currentText }
        whenever(env.pc.getTextBounds(any(), any(), any(), any(), any())).thenAnswer { inv ->
            val bounds = inv.getArgument<FloatArray>(4)
            bounds[0] = 0f
            bounds[1] = -10f
            bounds[2] = currentText.length * 8f
            bounds[3] = 2f
            Unit
        }

        val subtitle =
            CoreText(
                null,
                20,
                -1,
                76,
                0xFFFFFFFF.toInt(),
                -1,
                11f,
                -1f,
                -1f,
                0,
                400f,
                -1,
                CoreText.TEXT_ALIGN_CENTER,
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
        subtitle.inflate()
        val column =
            ColumnLayout(null, 10, -1, 0f, 0f, 0f, 0f, ColumnLayout.START, ColumnLayout.TOP, 0f)
        column.mList.add(WidthModifierOperation(DimensionModifierOperation.Type.EXACT, 200f))
        column.mList.add(HeightModifierOperation(DimensionModifierOperation.Type.EXACT, 100f))
        column.mList.add(subtitle)
        column.inflate()
        val root = RootLayoutComponent(-1)
        root.setDocument(env.doc)
        column.setParent(root)
        root.mList.add(column)
        root.assignIds(-100)

        // Initial layout with subtitle GONE (matching initializeContext() marking ops not dirty):
        // computeWrapSize() is skipped under v5, leaving mCachedString == null and
        // mMeasureFontSize != mFontSizeValue.
        subtitle.markNotDirty()
        subtitle.setVisibility(Component.Visibility.GONE)
        root.layout(env.rc)
        assertThat(root.needsMeasure()).isFalse()
        root.mNeedsRepaint = false

        // Repeated updateVariables() calls (as triggered on every paint when TextMerge notifies
        // listeners) must not dirty ColumnLayout or request a root repaint while subtitle is GONE.
        repeat(4) {
            subtitle.updateVariables(env.rc)
            assertThat(column.mNeedsMeasure).isFalse()
            assertThat(root.needsMeasure()).isFalse()
            assertThat(root.doesNeedsRepaint()).isFalse()
        }

        // Making subtitle VISIBLE with new text must re-measure and clear dirty state.
        currentText = "Auto"
        subtitle.setVisibility(Component.Visibility.VISIBLE)
        subtitle.updateVariables(env.rc)
        assertThat(root.needsMeasure()).isTrue()
        assertThat(root.doesNeedsRepaint()).isTrue()
        root.layout(env.rc)
        assertThat(subtitle.mNeedsMeasure).isFalse()
        assertThat(subtitle.layoutWidth).isWithin(0.01f).of(32f)

        // Transitioning back VISIBLE -> GONE with changed text leaves mCachedString stale ("Auto"),
        // yet repeated updateVariables() calls while GONE must again not loop repaints.
        currentText = ""
        subtitle.setVisibility(Component.Visibility.GONE)
        root.layout(env.rc)
        assertThat(root.needsMeasure()).isFalse()
        root.mNeedsRepaint = false
        repeat(4) {
            subtitle.updateVariables(env.rc)
            assertThat(column.mNeedsMeasure).isFalse()
            assertThat(root.needsMeasure()).isFalse()
            assertThat(root.doesNeedsRepaint()).isFalse()
        }
    }
}
