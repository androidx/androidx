/*
 * Copyright (C) 2026 The Android Open Source Project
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

package androidx.ink.authoring

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.widget.FrameLayout
import androidx.ink.authoring.internal.FinishedStroke
import androidx.ink.brush.Brush
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.BrushPaint
import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.ink.nativeloader.InkInternalOnlyApi
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.rendering.android.view.StrokePaintAnimator
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokePaintAnimationClock
import androidx.test.annotation.UiThreadTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.TimeUnit
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSystemClock

@OptIn(ExperimentalInkAnimationApi::class, InkInternalOnlyApi::class)
@RunWith(AndroidJUnit4::class)
@UiThreadTest
class FinishedShapesViewTest {

    private lateinit var activity: Activity
    private lateinit var container: FrameLayout
    private lateinit var animator: StrokePaintAnimator
    private lateinit var view: FinishedShapesView<Stroke>
    private val canvas = Canvas()
    private val canvasStrokeRenderer = mock<CanvasStrokeRenderer> {}

    @Before
    fun setUp() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        activity = controller.get()
        container = FrameLayout(activity)
        activity.setContentView(container)
        ShadowLooper.idleMainLooper()
        assertThat(container.isAttachedToWindow).isTrue()
        ShadowChoreographer.setPaused(true)
        animator = makeRunningAnimator()
        view = createView(animator)
    }

    @Test
    fun withNonAnimatedStroke_drawsAndDoesNotInvalidateOnAnimatorFrames() {
        val stroke = makeFinishedStroke(animated = false)
        addStrokes(stroke)

        view.draw(canvas)
        advanceFrame(millis = 50L)

        assertThat(shadowOf(view).wasInvalidated()).isFalse()
        verifyDrewStroke(stroke, animatorClockStateMillis = 0L)
    }

    @Test
    fun withAnimatedStrokeAndRunningAnimator_invalidatesAndDrawsWithUpdatedClockState() {
        val stroke = makeFinishedStroke(animated = true)
        addStrokes(stroke)

        assertThat(wasInvalidatedOnNextFrame(millis = 50L)).isTrue()
        view.draw(canvas)
        verifyDrewStroke(stroke, animatorClockStateMillis = 50L)

        clearInvocations(canvasStrokeRenderer)
        assertThat(wasInvalidatedOnNextFrame(millis = 75L)).isTrue()
        view.draw(canvas)
        verifyDrewStroke(stroke, animatorClockStateMillis = 125L)
    }

    @Test
    fun withAnimatedStrokeAndStoppedClock_drawsAtZeroAndDoesNotLoopInvalidate() {
        val viewWithStoppedClock = createView(clock = StrokePaintAnimationClock.STOPPED_CLOCK)
        val stroke = makeFinishedStroke(animated = true)
        addStrokes(stroke, targetView = viewWithStoppedClock)

        viewWithStoppedClock.draw(canvas)
        advanceFrame(millis = 50L)

        assertThat(shadowOf(viewWithStoppedClock).wasInvalidated()).isFalse()
        verifyDrewStroke(stroke, animatorClockStateMillis = 0L)
    }

    @Test
    fun withCustomClock_pollsNextAnimationFrameOnlyWhileHoldingAnimatedStroke() {
        var clockMillis = 50L
        val viewWithCustomClock = createView(clock = StrokePaintAnimationClock { clockMillis })
        val nonAnimated = makeFinishedStroke(animated = false)
        val animated = makeFinishedStroke(animated = true)

        addStrokes(nonAnimated, targetView = viewWithCustomClock)
        viewWithCustomClock.draw(canvas)
        advanceFrame(millis = 50L)
        assertThat(shadowOf(viewWithCustomClock).wasInvalidated()).isFalse()

        addStrokes(animated, targetView = viewWithCustomClock)
        viewWithCustomClock.draw(canvas)
        verifyDrewStroke(animated, animatorClockStateMillis = 50L)
        assertThat(shadowOf(viewWithCustomClock).wasInvalidated()).isFalse()
        clockMillis = 125L
        advanceFrame(millis = 75L)
        assertThat(shadowOf(viewWithCustomClock).wasInvalidated()).isTrue()
        clearInvocations(canvasStrokeRenderer)
        viewWithCustomClock.draw(canvas)
        verifyDrewStroke(animated, animatorClockStateMillis = 125L)

        viewWithCustomClock.removeStrokes(setOf(animated.strokeId))
        // Drain the invalidation queued by the prior animated draw and removeStrokes.
        advanceFrame(millis = 50L)
        shadowOf(viewWithCustomClock).clearWasInvalidated()
        viewWithCustomClock.draw(canvas)
        advanceFrame(millis = 50L)
        assertThat(shadowOf(viewWithCustomClock).wasInvalidated()).isFalse()
    }

    @Test
    fun withAnimatedStrokeAndPausedAnimator_doesNotInvalidateUntilResumed() {
        val pausedAnimator = StrokePaintAnimator().apply { resetClockState() }
        val viewWithPausedAnimator = createView(pausedAnimator)
        addStrokes(makeFinishedStroke(animated = true), targetView = viewWithPausedAnimator)

        viewWithPausedAnimator.draw(canvas)
        advanceFrame(millis = 50L)
        assertThat(shadowOf(viewWithPausedAnimator).wasInvalidated()).isFalse()

        pausedAnimator.resume()
        // Prime the first frame after resume so the animator records its baseline frame timestamp.
        advanceFrame(millis = 16L)
        assertThat(wasInvalidatedOnNextFrame(viewWithPausedAnimator, millis = 40L)).isTrue()

        pausedAnimator.pause()
        assertThat(wasInvalidatedOnNextFrame(viewWithPausedAnimator, millis = 40L)).isFalse()
    }

    @Test
    fun removeStrokes_stopsInvalidatingOnlyAfterLastAnimatedStrokeRemoved() {
        val animated1 = makeFinishedStroke(animated = true)
        val animated2 = makeFinishedStroke(animated = true)
        addStrokes(animated1, animated2, makeFinishedStroke(animated = false))

        view.removeStrokes(setOf(animated1.strokeId))
        assertThat(wasInvalidatedOnNextFrame()).isTrue()

        view.removeStrokes(setOf(animated2.strokeId))
        assertThat(wasInvalidatedOnNextFrame()).isFalse()
    }

    @Test
    fun detachAndReattach_unregistersAndReregistersAnimationListener() {
        addStrokes(makeFinishedStroke(animated = true))

        assertThat(wasInvalidatedOnNextFrame()).isTrue()

        container.removeView(view)
        assertThat(wasInvalidatedOnNextFrame()).isFalse()

        container.addView(view)
        assertThat(wasInvalidatedOnNextFrame()).isTrue()
    }

    @Test
    fun addStrokesBeforeAttach_startsInvalidatingOnceAttached() {
        val detachedView = createView(attached = false)
        addStrokes(makeFinishedStroke(animated = true), targetView = detachedView)

        assertThat(wasInvalidatedOnNextFrame(detachedView)).isFalse()

        container.addView(detachedView)
        assertThat(wasInvalidatedOnNextFrame(detachedView)).isTrue()
    }

    @Test
    fun removeStrokes_calledFromAnotherAnimationListener_doesNotThrowAndStopsInvalidating() {
        val stroke = makeFinishedStroke(animated = true)
        var removedDuringCallback = false
        animator.addAnimationListener {
            if (!removedDuringCallback) {
                removedDuringCallback = true
                view.removeStrokes(setOf(stroke.strokeId))
            }
        }
        view.addStrokes(listOf(stroke))

        advanceFrame(millis = 50L)
        assertThat(removedDuringCallback).isTrue()
        assertThat(wasInvalidatedOnNextFrame()).isFalse()
    }

    private fun makeRunningAnimator(): StrokePaintAnimator =
        StrokePaintAnimator().apply {
            resetClockState()
            resume()
            // Run the initial frame so the animator captures its baseline frame timestamp.
            advanceFrame(millis = 16L)
            assertThat(getClockStateMillis()).isEqualTo(0L)
        }

    private fun createView(
        clock: StrokePaintAnimationClock = this.animator,
        attached: Boolean = true,
    ): FinishedShapesView<Stroke> {
        val workflow =
            InkShapeWorkflow.createWithCustomRendererFactory(clock) { canvasStrokeRenderer }
        return FinishedShapesView(activity, workflow, clock).also {
            if (attached) container.addView(it)
        }
    }

    private fun addStrokes(
        vararg strokes: FinishedStroke<Stroke>,
        targetView: FinishedShapesView<Stroke> = view,
    ) {
        targetView.addStrokes(strokes.asList())
        // Ignore the initial invalidation triggered by addStrokes itself.
        shadowOf(targetView).clearWasInvalidated()
    }

    private fun wasInvalidatedOnNextFrame(
        targetView: FinishedShapesView<Stroke> = view,
        millis: Long = 50L,
    ): Boolean {
        shadowOf(targetView).clearWasInvalidated()
        advanceFrame(millis)
        return shadowOf(targetView).wasInvalidated()
    }

    private fun verifyDrewStroke(stroke: FinishedStroke<Stroke>, animatorClockStateMillis: Long) {
        verify(canvasStrokeRenderer)
            .draw(
                canvas = canvas,
                stroke = stroke.stroke,
                strokeToScreenTransform = stroke.strokeToViewTransform,
                animatorClockStateMillis = animatorClockStateMillis,
            )
    }

    private fun advanceFrame(millis: Long) {
        ShadowSystemClock.advanceBy(millis, TimeUnit.MILLISECONDS)
        ShadowLooper.idleMainLooper()
    }

    private fun makeFinishedStroke(animated: Boolean): FinishedStroke<Stroke> {
        val family =
            if (animated) {
                BrushFamily(
                    paint =
                        BrushPaint(
                            textureLayers =
                                listOf(
                                    BrushPaint.StampingTexture(
                                        clientTextureId = "animated",
                                        animationFrames = 2,
                                        animationRows = 1,
                                        animationColumns = 2,
                                        animationDurationMillis = 240L,
                                    )
                                )
                        )
                )
            } else {
                BrushFamily()
            }
        val stroke =
            Stroke(
                brush =
                    Brush.createWithColorIntArgb(
                        family = family,
                        colorIntArgb = Color.BLUE,
                        size = 10f,
                        epsilon = 0.1f,
                    ),
                inputs = ImmutableStrokeInputBatch.EMPTY,
            )
        return FinishedStroke(InProgressStrokeId(), stroke, Matrix())
    }
}
