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

package androidx.ink.authoring.internal

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Matrix
import android.os.Build
import android.os.Looper
import android.view.Choreographer
import android.view.View
import android.widget.FrameLayout
import androidx.ink.authoring.InProgressShapeRenderer
import androidx.ink.geometry.ImmutableVec
import androidx.ink.geometry.MutableBox
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.test.annotation.UiThreadTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.TimeUnit
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowView

@RunWith(AndroidJUnit4::class)
@UiThreadTest
class CanvasInProgressStrokesRenderHelperV21Test {

    private val mainView = FrameLayout(RuntimeEnvironment.getApplication())
    private val renderCallback =
        mock<InProgressStrokesRenderHelper.Callback<ImmutableStrokeInputBatch>> {}
    private val renderer = mock<InProgressShapeRenderer<FakeInProgressShape>> {}
    private val canvas = Canvas()
    private var systemElapsedTimeNanos = 123_456_789L
    private val underTest =
        CanvasInProgressStrokesRenderHelperV21(mainView, renderer) { systemElapsedTimeNanos }
            .apply { callback = renderCallback }
    private lateinit var innerView: View

    @Before
    fun setup() {
        shadowOf(mainView).onAttachStateChangeListeners.forEach {
            it.onViewAttachedToWindow(mainView)
        }
        assertThat(mainView.childCount).isEqualTo(1)
        innerView = mainView.getChildAt(0)
        // Later tests check invalidation status.
        shadowOf(innerView).clearWasInvalidated()
    }

    @Test
    fun onViewDetachedFromWindow_shouldRemoveInnerView() {
        shadowOf(mainView).onAttachStateChangeListeners.forEach {
            it.onViewDetachedFromWindow(mainView)
        }

        assertThat(innerView.parent).isNull()
        assertThat(mainView.childCount).isEqualTo(0)
    }

    @Test
    fun requestDraw_shouldInvalidateInnerView() {
        underTest.requestDraw()

        assertThat(shadowOf(innerView).wasInvalidated()).isTrue()
    }

    @Test
    fun innerViewOnDraw_shouldRunCallbackOnDrawAndOnDrawComplete() {
        innerView.draw(canvas)

        verify(renderCallback).onDraw(systemElapsedTimeNanos)
        verify(renderCallback).onDrawComplete()
    }

    @Test
    fun innerViewOnDraw_whenDrawnInAttachedViewHierarchy_passesDrawingTimeInNanos() {
        // Real draw traversals are enabled by default in Robolectric starting on API 37.
        val enabledRealDrawTraversals = Build.VERSION.SDK_INT < 37
        if (enabledRealDrawTraversals) {
            ShadowView.setUseRealDrawTraversals(true)
        }
        try {
            val controller = Robolectric.buildActivity(Activity::class.java).create()
            val activity = controller.get()
            val attachedMainView = FrameLayout(activity)
            val attachedRenderCallback =
                mock<InProgressStrokesRenderHelper.Callback<ImmutableStrokeInputBatch>> {}
            val fallbackClockTimeNanos = 999_000_000_000L
            val helper =
                CanvasInProgressStrokesRenderHelperV21(attachedMainView, renderer) {
                        fallbackClockTimeNanos
                    }
                    .apply { callback = attachedRenderCallback }
            activity.setContentView(attachedMainView)
            controller.start().resume().visible()
            shadowOf(Looper.getMainLooper()).idle()
            clearInvocations(attachedRenderCallback)

            shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS)
            var choreographerFrameTimeMillis = 0L
            Choreographer.getInstance().postFrameCallback { frameTimeNanos ->
                choreographerFrameTimeMillis = frameTimeNanos / 1_000_000L
            }
            helper.requestDraw()
            shadowOf(Looper.getMainLooper()).idle()

            assertThat(choreographerFrameTimeMillis).isGreaterThan(0L)
            verify(attachedRenderCallback).onDraw(choreographerFrameTimeMillis * 1_000_000L)
            verify(attachedRenderCallback).onDrawComplete()
        } finally {
            if (enabledRealDrawTraversals) {
                ShadowView.setUseRealDrawTraversals(false)
            }
        }
    }

    @Test
    fun prepareToDrawInModifiedRegion_shouldNotCrash() {
        // This will get called by the caller of the parent interface, so exercise it here.
        underTest.prepareToDrawInModifiedRegion(
            MutableBox().populateFromTwoPoints(ImmutableVec(0F, 0F), ImmutableVec(0F, 0F))
        )
    }

    @Test
    fun drawInModifiedRegion_withInProgressStroke_shouldCallRenderer() {
        val inProgressStroke =
            FakeInProgressShape().apply { start(FakeShapeSpec(), systemElapsedTimeMillis = 12345L) }
        val strokeToMainViewTransform = Matrix().apply { setScale(5F, 7F) }
        whenever(renderCallback.onDraw(any())).then {
            underTest.drawInModifiedRegion(inProgressStroke, strokeToMainViewTransform)
        }

        // Triggers drawInModifiedRegion, providing the Canvas as render context.
        innerView.draw(canvas)

        verify(renderer).draw(canvas, inProgressStroke, strokeToMainViewTransform)
    }

    @Test
    fun afterDrawInModifiedRegion_shouldNotCrash() {
        // This will get called by the caller of the parent interface, so exercise it here.
        underTest.afterDrawInModifiedRegion()
    }

    @Test
    fun requestHandoffToHwui_shouldInvalidateAndRunCallbackOnHandoffToHwui() {
        underTest.requestStrokeCohortHandoffToHwui(emptyList())

        verify(renderCallback).onStrokeCohortHandoffToHwui(emptyList())
        assertThat(shadowOf(innerView).wasInvalidated()).isTrue()
        verify(renderCallback).onStrokeCohortHandoffToHwuiComplete()
    }

    @Test
    fun executeOnRenderThread_shouldPostToUi() {
        val runnable = Runnable {}
        underTest.executeOnRenderThread(runnable)
        // removeCallbacks returns whether the removed callback was in the queue, so it can be used
        // to verify the callback was posted.
        assertThat(mainView.removeCallbacks(runnable)).isTrue()
    }
}
