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

import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RenderNode
import android.os.Build
import android.view.SurfaceView
import android.widget.FrameLayout
import androidx.ink.authoring.InProgressShapeRenderer
import androidx.ink.authoring.internal.CanvasInProgressStrokesRenderHelperV29.CanvasFrontBufferedRendererAdapter
import androidx.ink.geometry.ImmutableVec
import androidx.ink.geometry.MutableBox
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.test.annotation.UiThreadTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.Executors
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.stub
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@UiThreadTest
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
@Config(sdk = [Build.VERSION_CODES.Q])
class CanvasInProgressStrokesRenderHelperV29Test {

    private val mainView = FrameLayout(RuntimeEnvironment.getApplication())
    private val renderer = mock<InProgressShapeRenderer<FakeInProgressShape>> {}
    private val renderCallback =
        mock<InProgressStrokesRenderHelper.Callback<ImmutableStrokeInputBatch>> {}
    private val canvasFrontBufferedRendererAdapter = FakeCanvasFrontBufferedRendererAdapter()
    private val frontBufferToHwuiHandoff =
        mock<FrontBufferToHwuiHandoff<ImmutableStrokeInputBatch>> {}
    private val canvas = mock<Canvas> {}

    private var systemElapsedTimeNanos = 123_456_789L

    private val underTest =
        CanvasInProgressStrokesRenderHelperV29(
                mainView,
                renderer,
                canvasFrontBufferedRendererAdapter,
                { _ -> frontBufferToHwuiHandoff },
                { systemElapsedTimeNanos },
            )
            .apply { callback = renderCallback }

    // Various callback methods assert that they're not on the UI thread. In real use, they'd be
    // called on a HandlerThread initialized by CanvasFrontBufferedRenderer, but we can't read that
    // from there.
    private val fakeRenderExecutor = Executors.newSingleThreadExecutor()

    fun executeSynchronouslyOnRenderThread(block: () -> Unit) {
        fakeRenderExecutor.submit(block).get()
    }

    @Before
    fun setup() {
        shadowOf(mainView).onAttachStateChangeListeners.forEach {
            it.onViewAttachedToWindow(mainView)
        }
    }

    @Test
    fun init_surfaceViewAddedToParentView() {
        assertThat(canvasFrontBufferedRendererAdapter.surfaceView).isNotNull()
        assertThat(mainView.getChildAt(0)).isEqualTo(canvasFrontBufferedRendererAdapter.surfaceView)
    }

    @Test
    fun onViewDetachedFromWindow_shouldRemoveSurfaceViewAndReleaseFrontBufferedRenderer() {
        val surfaceView = canvasFrontBufferedRendererAdapter.surfaceView
        assertThat(surfaceView).isNotNull()
        shadowOf(mainView).onAttachStateChangeListeners.forEach {
            it.onViewDetachedFromWindow(mainView)
        }
        assertThat(surfaceView?.parent).isNull()
        assertThat(mainView.childCount).isEqualTo(0)
        // release() was called on the CanvasFrontBufferedRendererAdapter.
        assertThat(canvasFrontBufferedRendererAdapter.surfaceView).isNull()
    }

    @Test
    fun requestDraw_shouldCallRenderFrontBufferedLayer() {
        underTest.requestDraw()
        verify(renderCallback).onDraw(systemElapsedTimeNanos)
        verify(renderCallback).onDrawComplete()
    }

    @Test
    fun prepareToDrawInModifiedRegion_shouldScissorAndBindOffScreenFrameBufferAndClear() {
        // Call this within onDraw since that is the only time when onDrawState is valid.
        whenever(renderCallback.onDraw(any())).then {
            underTest.prepareToDrawInModifiedRegion(
                MutableBox().populateFromTwoPoints(ImmutableVec(10F, 20F), ImmutableVec(30F, 50F))
            )
        }
        underTest.requestDraw()
        verify(canvas).save()
        verify(canvas).clipRect(Rect(7, 17, 33, 53))
    }

    @Test
    fun prepareToDrawInModifiedRegion_withNullBounds_skipsFrontBufferClipAndDraws() {
        renderCallback.stub {
            on { onDraw(any()) } doAnswer
                {
                    underTest.prepareToDrawInModifiedRegion(null)
                    underTest.afterDrawInModifiedRegion()
                }
        }
        underTest.requestDraw()
        verify(canvas).save()
        verify(canvas, never()).clipRect(any<Rect>())
        verify(canvas).drawRenderNode(any())
        verify(canvas).restore()
    }

    @Test
    fun prepareToDrawInModifiedRegion_withHugeFiniteBounds_clampsWithoutOverflow() {
        renderCallback.stub {
            on { onDraw(any()) } doAnswer
                {
                    underTest.prepareToDrawInModifiedRegion(
                        MutableBox().setXBounds(-1e12f, 1e12f).setYBounds(-1e12f, 1e12f)
                    )
                }
        }
        underTest.requestDraw()
        verify(canvas).save()
        verify(canvas).clipRect(Rect(Int.MIN_VALUE, Int.MIN_VALUE, Int.MAX_VALUE, Int.MAX_VALUE))
    }

    @Test
    fun drawInModifiedRegion_withInProgressStroke_shouldCallCanvasRenderer() {
        val inProgressStroke =
            FakeInProgressShape().apply { start(FakeShapeSpec(), systemElapsedTimeMillis = 12345L) }

        // Call this within onDraw since that is the only time when onDrawState is valid.
        whenever(renderCallback.onDraw(any())).then {
            underTest.prepareToDrawInModifiedRegion(
                MutableBox().populateFromTwoPoints(ImmutableVec(10F, 20F), ImmutableVec(30F, 50F))
            )
            underTest.drawInModifiedRegion(inProgressStroke, Matrix())
        }
        underTest.requestDraw()
        verify(renderer).draw(any(), eq(inProgressStroke), eq(Matrix()))
    }

    @Test
    fun afterDrawInModifiedRegion_shouldRestoreCanvas() {
        // Call this within onDraw since that is the only time when onDrawState is valid.
        whenever(renderCallback.onDraw(any())).then {
            underTest.prepareToDrawInModifiedRegion(
                MutableBox().populateFromTwoPoints(ImmutableVec(10F, 20F), ImmutableVec(30F, 50F))
            )
            underTest.afterDrawInModifiedRegion()
        }
        underTest.requestDraw()
        verify(canvas).drawRenderNode(any())
        verify(canvas).restore()
    }

    @Test
    fun requestCohortHandoff_shouldDelegateToHandoffHelper() {
        underTest.requestStrokeCohortHandoffToHwui(emptyList())

        verify(frontBufferToHwuiHandoff).requestCohortHandoff(emptyList())
    }

    @Test
    fun executeOnRenderThread_shouldRequestDrawAndExecuteOnNextDraw() {
        var executedCount = 0
        val callback = Runnable { executedCount++ }
        underTest.executeOnRenderThread(callback)
        assertThat(executedCount).isEqualTo(1)

        // The callback doesn't happen again on subsequent draws.
        underTest.requestDraw()
        assertThat(executedCount).isEqualTo(1)
    }

    @Test
    fun executeOnRenderThread_shouldExecuteDelayedIfDrawWasNotPossible() {
        var executedCount = 0
        val callback = Runnable { executedCount++ }
        shadowOf(mainView).onAttachStateChangeListeners.forEach {
            it.onViewDetachedFromWindow(mainView)
        }

        // The callback doesn't happen until draw, which can't happen until the view is shown again.
        // This requires queuing a draw, since there is no direct access to the
        // render thread for CanvasFrontBufferedRenderer.
        underTest.executeOnRenderThread(callback)
        shadowOf(mainView).onAttachStateChangeListeners.forEach {
            it.onViewAttachedToWindow(mainView)
        }
        assertThat(executedCount).isEqualTo(1)
        verify(renderCallback).onDraw(systemElapsedTimeNanos)
        verify(renderCallback).onDrawComplete()
    }

    @Test
    fun onViewDetachedFromWindow_duringActiveHandoff_releasesBeforeCompletingHandoff() {
        val detachMainView = FrameLayout(RuntimeEnvironment.getApplication())
        val adapter = FakeCanvasFrontBufferedRendererAdapter()
        val callback = mock<InProgressStrokesRenderHelper.Callback<ImmutableStrokeInputBatch>> {}
        val postedAnimations = mutableListOf<Runnable>()
        val helper =
            CanvasInProgressStrokesRenderHelperV29<
                    FakeShapeSpec,
                    FakeInProgressShape,
                    ImmutableStrokeInputBatch,
                >(
                    detachMainView,
                    renderer,
                    adapter,
                    { sv ->
                        FrontBufferToHwuiHandoffV29<ImmutableStrokeInputBatch>(
                            detachMainView,
                            sv,
                            { callback.onStrokeCohortHandoffToHwui(it) },
                            { callback.onStrokeCohortHandoffToHwuiComplete() },
                            { postedAnimations.add(it) },
                        )
                    },
                    { systemElapsedTimeNanos },
                )
                .apply { this.callback = callback }

        // Mirror InProgressStrokesManager.onStrokeCohortHandoffToHwuiComplete calling
        // requestDraw().
        whenever(callback.onStrokeCohortHandoffToHwuiComplete()).then { helper.requestDraw() }

        shadowOf(detachMainView).onAttachStateChangeListeners.forEach {
            it.onViewAttachedToWindow(detachMainView)
        }
        val surfaceView = checkNotNull(adapter.surfaceView)

        helper.requestStrokeCohortHandoffToHwui(emptyList())
        assertThat(surfaceView.translationX).isGreaterThan(0f)
        assertThat(surfaceView.translationY).isGreaterThan(0f)

        shadowOf(detachMainView).onAttachStateChangeListeners.forEach {
            it.onViewDetachedFromWindow(detachMainView)
        }

        assertThat(surfaceView.translationX).isEqualTo(0f)
        assertThat(surfaceView.translationY).isEqualTo(0f)
        verify(callback).onStrokeCohortHandoffToHwuiComplete()
        // release() ran before cleanup(), so requestDraw() inside
        // onStrokeCohortHandoffToHwuiComplete() did not trigger a draw on the detaching renderer.
        verify(callback, never()).onDraw(any())
    }

    @Test
    // Robolectric's ShadowNativeRenderNode makes nSetDisplayList a no-op on Q/R and delegates
    // RenderNode.discardDisplayList() to native code starting on S (API 31).
    @Config(sdk = [Build.VERSION_CODES.S])
    fun onDraw_whenBufferSizeChanges_discardsPreviousOffScreenFrameBufferDisplayList() {
        val surfaceView = checkNotNull(canvasFrontBufferedRendererAdapter.surfaceView)
        whenever(renderCallback.onDraw(any())).then {
            underTest.prepareToDrawInModifiedRegion(
                MutableBox().populateFromTwoPoints(ImmutableVec(10F, 20F), ImmutableVec(30F, 50F))
            )
            underTest.afterDrawInModifiedRegion()
        }

        surfaceView.layout(0, 0, 100, 100)
        underTest.requestDraw()
        surfaceView.layout(0, 0, 200, 200)
        underTest.requestDraw()

        val renderNodeCaptor = argumentCaptor<RenderNode>()
        verify(canvas, times(2)).drawRenderNode(renderNodeCaptor.capture())
        val firstBuffer = renderNodeCaptor.firstValue
        val secondBuffer = renderNodeCaptor.secondValue
        assertThat(firstBuffer).isNotSameInstanceAs(secondBuffer)
        assertThat(firstBuffer.hasDisplayList()).isFalse()
        assertThat(secondBuffer.hasDisplayList()).isTrue()
    }

    private inner class FakeCanvasFrontBufferedRendererAdapter :
        CanvasFrontBufferedRendererAdapter {
        private var callbackAdapter: CanvasFrontBufferedRendererAdapter.CallbackAdapter? = null
        var surfaceView: SurfaceView? = null
            private set

        override fun init(
            surfaceView: SurfaceView,
            callbackAdapter: CanvasFrontBufferedRendererAdapter.CallbackAdapter,
        ) {
            this.surfaceView = surfaceView
            this.callbackAdapter = callbackAdapter
        }

        override fun renderFrontBufferedLayer() {
            if (surfaceView == null) return
            executeSynchronouslyOnRenderThread {
                callbackAdapter!!.onDrawFrontBufferedLayer(
                    canvas,
                    surfaceView!!.width,
                    surfaceView!!.height,
                )
            }
            executeSynchronouslyOnRenderThread {
                callbackAdapter!!.onFrontBufferedLayerRenderComplete()
            }
        }

        override fun release() {
            callbackAdapter = null
            surfaceView = null
        }
    }
}
