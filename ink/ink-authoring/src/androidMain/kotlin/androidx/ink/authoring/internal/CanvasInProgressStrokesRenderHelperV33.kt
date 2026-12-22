/*
 * Copyright (C) 2024 The Android Open Source Project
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

import android.content.pm.ActivityInfo
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderNode
import android.hardware.HardwareBuffer
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Display
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.annotation.AnyThread
import androidx.annotation.GuardedBy
import androidx.annotation.Px
import androidx.annotation.RequiresApi
import androidx.annotation.UiThread
import androidx.annotation.VisibleForTesting
import androidx.annotation.WorkerThread
import androidx.collection.FloatList
import androidx.collection.mutableFloatListOf
import androidx.core.graphics.withMatrix
import androidx.graphics.CanvasBufferedRenderer
import androidx.graphics.surface.SurfaceControlCompat
import androidx.hardware.SyncFenceCompat
import androidx.ink.authoring.ExperimentalInkLatencyDataApi
import androidx.ink.authoring.InProgressShape
import androidx.ink.authoring.InProgressShapeRenderer
import androidx.ink.authoring.latency.LatencyData
import androidx.ink.geometry.MutableBox
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.ceil
import kotlin.math.floor

/**
 * An implementation of [InProgressStrokesRenderHelper] based on [CanvasBufferedRenderer] and
 * [SurfaceControlCompat], which allow for low-latency rendering in Android versions starting at
 * [android.os.Build.VERSION_CODES.TIRAMISU]. Compared to [CanvasInProgressStrokesRenderHelperV29],
 * this implementation has stronger guarantees about avoiding flickers, and implements handoff of
 * strokes to a HWUI-based client in a more efficient way that minimizes the time when input
 * handling and rendering are frozen.
 *
 * @param mainView The [View] within which the front buffer should be constructed.
 * @param callback How to render the desired content within the front buffer.
 * @param renderer Draws individual stroke objects using [Canvas].
 * @param uiThreadExecutor Replace the default for testing only.
 * @param renderThreadExecutorFactory Replace the default for testing only.
 * @param getSystemElapsedTimeNanos Replace the default for testing only.
 */
@Suppress("ObsoleteSdkInt") // TODO(b/262911421): Should not need to suppress.
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@OptIn(ExperimentalInkLatencyDataApi::class)
internal class CanvasInProgressStrokesRenderHelperV33<
    ShapeSpecT : Any,
    InProgressShapeT : InProgressShape<ShapeSpecT, CompletedShapeT>,
    CompletedShapeT : Any,
>(
    private val mainView: ViewGroup,
    private val renderer: InProgressShapeRenderer<InProgressShapeT>,
    private val uiThreadExecutor: ScheduledExecutor =
        Looper.getMainLooper().let { looper ->
            ScheduledExecutorImpl(looper.thread, Handler(looper))
        },
    private val renderThreadExecutorFactory: () -> ScheduledExecutor = {
        HandlerThread("CanvasInProgressStrokesRenderHelperV33_Render").let {
            it.start()
            ScheduledExecutorImpl(it, Handler(it.looper))
        }
    },
    private val getSystemElapsedTimeNanos: () -> Long = System::nanoTime,
) : InProgressStrokesRenderHelper<ShapeSpecT, InProgressShapeT, CompletedShapeT>() {

    override val contentsPreservedBetweenDraws = true

    override val supportsDebounce = true

    override val canSynchronouslyWaitForFlush = true

    @VisibleForTesting internal var countDownAfterHandoffsResumedTestLatch: CountDownLatch? = null

    private val surfaceView =
        SurfaceView(mainView.context).apply {
            @Suppress("DEPRECATION") setZOrderOnTop(true)
            holder.setFormat(PixelFormat.TRANSLUCENT)
        }

    private var currentViewport: Viewport? = null

    private var colorSpaceOverride: ColorSpace? = null

    /**
     * Serializes updates to [handoffsPausedByViewport] with
     * [InProgressStrokesRenderHelper.Callback.pauseStrokeCohortHandoffs] and
     * [InProgressStrokesRenderHelper.Callback.resumeStrokeCohortHandoffs] so a delayed
     * render-thread resume from an older [Viewport] cannot run after a newer [Viewport] has paused
     * handoffs.
     */
    private val handoffPauseLock = Any()

    /**
     * The [Viewport] that currently holds a handoff pause via
     * [InProgressStrokesRenderHelper.Callback.pauseStrokeCohortHandoffs], or `null` if handoffs are
     * not paused by this render helper.
     */
    @GuardedBy("handoffPauseLock") private var handoffsPausedByViewport: Viewport? = null

    private val renderThreadExecutorProvider =
        RenderThreadExecutorProvider(renderThreadExecutorFactory)

    /** Counts deferred calls to [requestDraw]. */
    private val deferredDrawCalls = AtomicInteger(0)

    private fun AtomicInteger.getAndDecrementIfPositive() = getAndUpdate {
        if (it > 0) it - 1 else 0
    }

    private val viewListener =
        object : View.OnAttachStateChangeListener {
            @UiThread
            override fun onViewAttachedToWindow(v: View) {
                renderThreadExecutorProvider.acquire()
                // On some wide-color-gamut displays, Hardware Composer shifts translucent sRGB
                // front-buffer overlays relative to HWUI (b/566162789, b/595282463, b/298028031).
                // Request Display P3 on both the host window and the front-buffer renderer/layers
                // so they stay in the same color space.
                //
                // Note: Mutating `window.colorMode` is a hack because the host Window is owned by
                // the client rather than this library, and switching modes when authoring first
                // initializes can visibly shift existing screen colors on some devices. We do this
                // anyway for a better default experience (matching public KDoc guidance to
                // initialize eagerly or configure the Activity window upfront), while preserving
                // COLOR_MODE_HDR and leaving the front buffer unchanged if the host window cannot
                // be matched or does not enter wide-color-gamut mode.
                colorSpaceOverride = null
                if (
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                        mainView.display?.isWideColorGamut == true
                ) {
                    WindowFinder.findWindow(mainView)?.let { window ->
                        if (
                            window.colorMode != ActivityInfo.COLOR_MODE_HDR &&
                                window.context.resources.configuration.isScreenWideColorGamut
                        ) {
                            window.colorMode = ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT
                        }
                        if (window.isWideColorGamut) {
                            colorSpaceOverride = ColorSpace.get(ColorSpace.Named.DISPLAY_P3)
                        }
                    }
                }
                mainView.addView(
                    surfaceView,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
                surfaceView.holder.addCallback(surfaceListener)
            }

            @UiThread
            override fun onViewDetachedFromWindow(v: View) {
                onViewHiddenOrNoBounds()
                colorSpaceOverride = null
                surfaceView.holder.removeCallback(surfaceListener)
                mainView.removeView(surfaceView)
                renderThreadExecutorProvider.release()
            }
        }

    private val surfaceListener =
        object : SurfaceHolder.Callback2 {
            override fun surfaceCreated(holder: SurfaceHolder) = Unit

            override fun surfaceChanged(
                holder: SurfaceHolder,
                format: Int,
                width: Int,
                height: Int,
            ) {
                if (width == 0 || height == 0) {
                    onViewHiddenOrNoBounds()
                } else {
                    onViewVisibleWithBounds(width, height)
                }
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                onViewHiddenOrNoBounds()
            }

            override fun surfaceRedrawNeeded(holder: SurfaceHolder) = Unit
        }

    /**
     * Defined as a lambda instead of a member function or companion object function to ensure that
     * no extra allocation takes place when passing this function object into the higher-level
     * callback.
     */
    private val finishesDrawCallsSetter = { data: LatencyData, timeNanos: Long ->
        data.canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = timeNanos
    }

    private val maskPaint =
        Paint().apply {
            color = Color.TRANSPARENT
            blendMode = BlendMode.CLEAR
        }

    /**
     * Used with [Canvas.saveLayer] to overwrite the modified region of the front buffer with the
     * offscreen layer contents.
     */
    private val offScreenFrameBufferPaint = createPaintForUnscaledBlit()

    init {
        check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            "CanvasInProgressStrokesRenderHelperV33 requires Android T+."
        }
        if (mainView.isAttachedToWindow) {
            viewListener.onViewAttachedToWindow(mainView)
        }
        mainView.addOnAttachStateChangeListener(viewListener)
    }

    @WorkerThread
    override fun assertOnRenderThread() {
        currentViewport?.assertOnRenderThread()
    }

    @VisibleForTesting
    @UiThread
    override fun executeOnRenderThread(runnable: Runnable) {
        assertOnUiThread()
        // Since this function is test-only, hard crash when there's not a currentViewport rather
        // than implement some sort of queueing mechanism.
        checkNotNull(currentViewport).executeOnRenderThread(runnable)
    }

    @UiThread
    override fun requestDraw() {
        currentViewport?.requestDraw() ?: deferredDrawCalls.getAndIncrement()
    }

    @WorkerThread
    override fun prepareToDrawInModifiedRegion(modifiedRegionInMainView: MutableBox?) {
        currentViewport?.prepareToDrawInModifiedRegion(modifiedRegionInMainView)
    }

    @WorkerThread
    override fun drawInModifiedRegion(
        inProgressShape: InProgressShapeT,
        strokeToMainViewTransform: Matrix,
    ) {
        currentViewport?.drawInModifiedRegion(inProgressShape, strokeToMainViewTransform)
    }

    @WorkerThread
    override fun afterDrawInModifiedRegion() {
        currentViewport?.afterDrawInModifiedRegion()
    }

    @UiThread
    override fun requestStrokeCohortHandoffToHwui(cohort: List<FinishedStroke<CompletedShapeT>>) {
        assertOnUiThread()
        currentViewport?.requestHandoff(cohort) ?: handOffImmediately(cohort)
    }

    @UiThread
    private fun handOffImmediately(cohort: List<FinishedStroke<CompletedShapeT>>) {
        assertOnUiThread()
        callback.onStrokeCohortHandoffToHwui(cohort)
        callback.onStrokeCohortHandoffToHwuiComplete()
    }

    @UiThread
    private fun pauseHandoffsForViewport(viewport: Viewport) {
        assertOnUiThread()
        synchronized(handoffPauseLock) {
            handoffsPausedByViewport = viewport
            callback.pauseStrokeCohortHandoffs()
        }
    }

    @AnyThread
    private fun resumeHandoffsIfPausedBy(viewport: Viewport) {
        synchronized(handoffPauseLock) {
            if (handoffsPausedByViewport === viewport) {
                handoffsPausedByViewport = null
                callback.resumeStrokeCohortHandoffs()
                countDownAfterHandoffsResumedTestLatch?.countDown()
            }
        }
    }

    @WorkerThread
    override fun startCohort() {
        // Nothing to be done here, we've swapped in the already-cleared inactive buffer already.
    }

    @UiThread
    private fun onViewVisibleWithBounds(width: Int, height: Int) {
        assertOnUiThread()
        val oldViewport = currentViewport
        val newBounds = getNewBoundsIfChanged(oldViewport?.bounds, width, height) ?: return
        oldViewport?.discard()
        val newViewport = Viewport(newBounds, colorSpaceOverride)
        currentViewport = newViewport
        // If any calls to requestDraw came in before there was a viewport, process them now.
        if (deferredDrawCalls.getAndDecrementIfPositive() > 0) {
            // Just kick off one, it will chain another if there is more than one.
            newViewport.requestDraw()
        }
    }

    @UiThread
    private fun onViewHiddenOrNoBounds() {
        assertOnUiThread()
        val oldViewport = currentViewport ?: return
        currentViewport = null
        oldViewport.discard()
        resumeHandoffsIfPausedBy(oldViewport)
    }

    private fun getNewBoundsIfChanged(oldBounds: Bounds?, newWidth: Int, newHeight: Int): Bounds? {
        assertOnUiThread()
        val transformHint = checkNotNull(mainView.rootSurfaceControl).bufferTransformHint
        val requestedFrameRate = getMaxRequestedFrameRate(mainView.display)
        if (
            oldBounds != null &&
                oldBounds.mainViewWidth == newWidth &&
                oldBounds.mainViewHeight == newHeight &&
                oldBounds.mainViewTransformHint == transformHint &&
                oldBounds.requestedFrameRate == requestedFrameRate
        ) {
            return null
        }
        return Bounds(newWidth, newHeight, transformHint, requestedFrameRate)
    }

    private inner class Viewport(val bounds: Bounds, private val colorSpaceOverride: ColorSpace?) {

        private val renderThreadExecutor = renderThreadExecutorProvider.acquire()

        /**
         * When a [Viewport] is no longer valid (e.g. when the [Bounds] change), this will be set to
         * `true`, so that any in-flight callbacks don't execute on this now-invalid object.
         */
        private val discarded = AtomicBoolean(false)

        private val buffersState = AtomicReference<BuffersState?>()

        /**
         * The next value to pass to [SurfaceControlCompat.Transaction.setLayer]. This increases
         * with each handoff to ensure that the clear inactive buffer, ready to be activated and
         * drawn on, is always showing above the active layer with content, so that later strokes
         * are always drawn over earlier strokes. A positive number means drawing above the parent
         * layer ([SurfaceView]), which is why we start with a value of 1.
         *
         * While this could theoretically overflow, it is incremented once per handoff. A handoff
         * must contain at least one stroke, so it would take at least 2^31 strokes to cause this to
         * overflow - well above our target number for an entire document of 10k. Because handoffs
         * must have at least 500 milliseconds between them, 2^31 handoffs spaced 500 milliseconds
         * apart would take about 34 years. And if an overflow did occur, the outcome is that for
         * the brief moment when both front buffer layers are on screen simultaneously with content,
         * the more recent layer (with more recent strokes) will appear below the older layer (with
         * older strokes).
         */
        private val nextBufferLayer = AtomicInteger(1)

        private val renderThreadState =
            object {
                var drawingTo: BufferData? = null
                var frontBufferCanvas: Canvas? = null
                val scratchRect = Rect()
                val scratchRectF = RectF()
            }

        private val frontBufferIncrementalRenderCallback =
            { renderResult: CanvasBufferedRenderer.RenderResult ->
                assertOnRenderThread()
                if (!discarded.get()) {
                    onFrontBufferIncrementalRenderResult(renderResult.hardwareBuffer)
                }
            }

        init {
            assertOnUiThread()
            pauseHandoffsForViewport(this)
            renderThreadExecutor.execute {
                assertOnRenderThread()
                if (discarded.get()) {
                    // null because BuffersState has not been initialized yet.
                    cleanupRendererState(null)
                    return@execute
                }
                val initialState =
                    BuffersState(
                        active = createBufferData(bufferNumber = 1),
                        inactive = createBufferData(bufferNumber = 2),
                        inactiveIsReady = false,
                    )
                if (discarded.get()) {
                    cleanupRendererState(initialState)
                    return@execute
                }
                val active = initialState.active
                active.renderer
                    .obtainRenderRequest()
                    .preserveContents(true)
                    .setTransformFromBounds(bounds)
                    .applyColorSpaceOverride()
                    .drawAsyncAndCloseFenceWrapper(renderThreadExecutor) { renderResult ->
                        // This must be done before the check for discarded. That ensures that if
                        // the check below returns false, a subequent call to discard() will be able
                        // to clean up the state. (If the check below returns true, we ensure it's
                        // cleaned up here.)
                        check(buffersState.getAndSet(initialState) == null) {
                            "BuffersState was not null when initializing the first viewport."
                        }
                        if (discarded.get()) {
                            // If we're in this block, discard() has definitely started and maybe
                            // (probably) finished. But we still have to consider the interleaving
                            // where discard() is just beyond setting discarded to true but has not
                            // yet kicked off the cleanup by setting buffersState to null. So
                            // whichever place gets to that first does the cleanup.
                            buffersState.getAndSet(null)?.let { cleanupRendererState(it) }
                            return@drawAsyncAndCloseFenceWrapper
                        }
                        commitTransaction {
                            setAndShow(active, renderResult.hardwareBuffer, renderResult.fence)
                                .addTransactionCommittedListener(
                                    renderThreadExecutor,
                                    object : SurfaceControlCompat.TransactionCommittedListener {
                                        override fun onTransactionCommitted() {
                                            if (discarded.get()) return
                                            // Some draws might have been interrupted by
                                            // buffersState not being set yet, so give a chance to
                                            // kick off if pending. That state is managed by the
                                            // render thread.
                                            if (deferredDrawCalls.getAndDecrementIfPositive() > 0) {
                                                // Just kick off one, it will chain another if
                                                // needed.
                                                handleDraw()
                                            }
                                            // This clears the inactive buffer to transparent and
                                            // moves it on screen on top of the active buffer, ready
                                            // for a seamless handoff. The same logic is used here
                                            // for initial setup as is used when a handoff happens
                                            // and the new inactive buffer (the previous active
                                            // buffer) is made ready for use again.
                                            onInactiveBufferHidden()
                                        }
                                    },
                                )
                                .addTransactionCommittedListener(
                                    uiThreadExecutor,
                                    object : SurfaceControlCompat.TransactionCommittedListener {
                                        override fun onTransactionCommitted() {
                                            if (discarded.get()) return
                                            mainView.invalidate()
                                        }
                                    },
                                )
                        }
                    }
            }
        }

        // This runnable is used per-frame (not just per-handoff), so caching to avoid allocation of
        // a method reference each time.
        private val handleDrawRunnable = Runnable { handleDraw() }

        fun createBufferData(bufferNumber: Int): BufferData {
            val renderer = createRenderer()
            val debugName = createDebugName(bufferNumber)
            val frontBufferRenderNode = createRenderNode("$debugName-Front")
            renderer.setContentRoot(frontBufferRenderNode)
            return BufferData(
                SurfaceControlCompat.Builder().setName(debugName).setParent(surfaceView).build(),
                renderer,
                frontBufferRenderNode,
            )
        }

        private fun createDebugName(bufferNumber: Int) =
            "$bufferNumber-CanvasInProgressStrokesRenderHelperV33"

        private fun createRenderNode(name: String): RenderNode =
            RenderNode(name).apply {
                // Make RenderNode coordinates the same as the View coordinates.
                setPosition(0, 0, bounds.mainViewWidth, bounds.mainViewHeight)
            }

        private fun createRenderer(): CanvasBufferedRenderer =
            CanvasBufferedRenderer.Builder(bounds.bufferWidth, bounds.bufferHeight)
                .setMaxBuffers(1)
                .setBufferFormat(HardwareBuffer.RGBA_8888)
                .setUsageFlags(USAGE_FLAGS)
                .build()

        private fun SurfaceControlCompat.Transaction.setAndShow(
            bufferData: BufferData,
            hardwareBuffer: HardwareBuffer,
            initialRenderFence: SyncFenceCompat?,
        ): SurfaceControlCompat.Transaction {
            val sc = bufferData.surfaceControl
            setVisibility(sc, true)
            // Pass the initial render SyncFence here to ensure that the buffer doesn't appear on
            // screen until it has been cleared, just in case it contains garbage data (apparently
            // may happen on certain devices).
            setBuffer(sc, hardwareBuffer, initialRenderFence)
            setLayer(sc, nextBufferLayer.getAndIncrement())
            bounds.requestedFrameRate?.let {
                setFrameRate(
                    sc,
                    it,
                    SurfaceControlCompat.FRAME_RATE_COMPATIBILITY_DEFAULT,
                    SurfaceControlCompat.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS,
                )
            }
            setPosition(sc, 0F, 0F)

            setTransformFromBounds(sc, bounds)
            colorSpaceOverride?.let { setDataSpace(sc, it.dataSpace) }

            return this
        }

        @Suppress("ScopeReceiverThis") // Extending Transaction which uses builder pattern
        private fun SurfaceControlCompat.Transaction.setTransformFromBounds(
            sc: SurfaceControlCompat,
            bounds: Bounds,
        ) = apply { bounds.surfaceTransform?.let { setBufferTransform(sc, it) } }

        @Suppress("ScopeReceiverThis") // Extending RenderRequest which uses builder pattern
        private fun CanvasBufferedRenderer.RenderRequest.setTransformFromBounds(bounds: Bounds) =
            apply {
                bounds.rendererTransform?.let { setBufferTransform(it) }
            }

        private fun CanvasBufferedRenderer.RenderRequest.applyColorSpaceOverride() =
            colorSpaceOverride?.let { setColorSpace(it) } ?: this

        fun assertOnRenderThread() {
            check(renderThreadExecutor.onThread()) {
                "Should be running on render thread, but actually running on ${Thread.currentThread()}."
            }
        }

        @UiThread
        fun executeOnRenderThread(runnable: Runnable) {
            assertOnUiThread()
            renderThreadExecutor.execute(runnable)
        }

        /* Dispatches a draw request to the render thread. */
        @UiThread
        fun requestDraw() {
            assertOnUiThread()
            // This instead of ::handleDraw because this instance is cached and method refs
            // allocate.
            renderThreadExecutor.execute(handleDrawRunnable)
        }

        /** Handles a draw request on the render thread. */
        @WorkerThread
        fun handleDraw() {
            assertOnRenderThread()
            val state = buffersState.get()
            if (discarded.get() || state == null || renderThreadState.drawingTo != null) {
                deferredDrawCalls.getAndIncrement()
                return
            }
            val activeBuffer = state.active
            renderThreadState.drawingTo = activeBuffer
            val frontBufferRenderNode = activeBuffer.frontBufferRenderNode
            val frontBufferCanvas = frontBufferRenderNode.beginRecording()

            // Just in case save/restores get imbalanced among callbacks
            val originalSaveCount = frontBufferCanvas.saveCount

            renderThreadState.frontBufferCanvas = frontBufferCanvas
            // Front-buffered renders run asynchronously between VSyncs, so use the current system
            // time. Any future frame-time or presentation-time heuristic for front-buffered draws
            // can be computed here on the render thread.
            callback.onDraw(getSystemElapsedTimeNanos())
            renderThreadState.frontBufferCanvas = null

            callback.onDrawComplete()
            // Check that the save/restore count is balanced, if we haven't bailed out of the draw
            // early due to the view being discarded.
            check(discarded.get() || frontBufferCanvas.saveCount == originalSaveCount) {
                "Unbalanced saves and restores. Expected save count of $originalSaveCount, " +
                    "got ${frontBufferCanvas.saveCount}."
            }

            frontBufferRenderNode.endRecording()

            activeBuffer.renderer
                .obtainRenderRequest()
                .preserveContents(true)
                .setTransformFromBounds(bounds)
                .applyColorSpaceOverride()
                .drawAsyncAndCloseFenceWrapper(
                    renderThreadExecutor,
                    frontBufferIncrementalRenderCallback,
                )
        }

        @WorkerThread
        private fun onFrontBufferIncrementalRenderResult(hardwareBuffer: HardwareBuffer) {
            assertOnRenderThread()
            val state = buffersState.get() ?: return
            val activeBuffer = state.active
            // A handoff may have occurred while this front buffer render was still in progress.
            // Only apply the new buffer to the active layer if it was the layer that this draw was
            // actually initiated for. Applying the inactive layer's buffer to the active layer will
            // cause visual inconsistencies. And we're better off not applying this transaction to
            // the inactive layer, as there may be a transaction in progress to hide the inactive
            // buffer in sync with HWUI rendering, and this transaction might interfere with that
            // one which would cause a flicker. It's more likely that the inactive layer is already
            // off screen anyway, but don't risk the flicker.
            if (renderThreadState.drawingTo == activeBuffer) {
                val sc = activeBuffer.surfaceControl
                commitTransaction {
                    // For an incremental render like this, don't wait on a fence to show the buffer
                    // - get it in place for the display to read from it as soon as possible, so the
                    // render races the scanline.
                    setBuffer(sc, hardwareBuffer, fence = null).setTransformFromBounds(sc, bounds)
                }
            }
            callback.setCustomLatencyDataField(finishesDrawCallsSetter)
            callback.handOffAllLatencyData()
            renderThreadState.drawingTo = null
            if (deferredDrawCalls.getAndDecrementIfPositive() > 0) {
                handleDraw()
            }
        }

        @WorkerThread
        fun prepareToDrawInModifiedRegion(modifiedRegionInMainView: MutableBox?) {
            // Can only prepare to render during Callback.onDraw.
            val frontBufferCanvas = checkNotNull(renderThreadState.frontBufferCanvas)
            // Save the previous clip state. Restored in `afterDrawInModifiedRegion`.
            frontBufferCanvas.save()

            val layerBounds =
                if (modifiedRegionInMainView != null) {
                    // Set the clip and layer bounds to only apply changes to the modified region.
                    // Clip uses integers, so round floats in a way that makes sure the entire
                    // updated region is captured. For the starting point (smallest values) round
                    // down, and for the ending point (largest values) round up. Pad the region a
                    // bit to avoid potential rounding errors leading to stray artifacts.
                    renderThreadState.scratchRect.set(
                        /* left = */ floor(modifiedRegionInMainView.xMin)
                            .toInt()
                            .coerceAtLeast(Int.MIN_VALUE + CLIP_REGION_OUTSET_PX) -
                            CLIP_REGION_OUTSET_PX,
                        /* top = */ floor(modifiedRegionInMainView.yMin)
                            .toInt()
                            .coerceAtLeast(Int.MIN_VALUE + CLIP_REGION_OUTSET_PX) -
                            CLIP_REGION_OUTSET_PX,
                        /* right = */ ceil(modifiedRegionInMainView.xMax)
                            .toInt()
                            .coerceAtMost(Int.MAX_VALUE - CLIP_REGION_OUTSET_PX) +
                            CLIP_REGION_OUTSET_PX,
                        /* bottom = */ ceil(modifiedRegionInMainView.yMax)
                            .toInt()
                            .coerceAtMost(Int.MAX_VALUE - CLIP_REGION_OUTSET_PX) +
                            CLIP_REGION_OUTSET_PX,
                    )
                    renderThreadState.scratchRectF.set(renderThreadState.scratchRect)
                    // Clip directly on the recorded canvas rather than via RenderNode.setClipRect
                    // (which updates a node property instead of emitting a display-list op). An
                    // active canvas clip is required because offScreenFrameBufferPaint uses
                    // BlendMode.SRC, which affects transparent black and therefore causes Skia to
                    // ignore the saveLayer bounds hint and fill the current clip.
                    frontBufferCanvas.clipRect(renderThreadState.scratchRect)
                    renderThreadState.scratchRectF
                } else {
                    // Leave frontBufferCanvas unclipped (bounded by the full RenderNode) and pass
                    // null layer bounds to redraw the entire view (e.g. when viewToWorldTransform
                    // changes).
                    null
                }

            // Draw into a transparent offscreen layer bounded to layerBounds (or the full view when
            // null) and overwrite the front buffer with BlendMode.SRC on restore() so clear and
            // draw land together during scanline racing rather than letting the background briefly
            // show through.
            //
            // Use Canvas.saveLayer rather than a child RenderNode with setUseCompositingLayer:
            // HWUI's HardwareBufferRenderer leaves SkiaPipeline's surface color space at sRGB even
            // when the RenderRequest uses Display P3, clamping out-of-sRGB colors on RenderNode
            // compositing layers (b/595281656, b/434726792). SkCanvas.saveLayer inherits the target
            // buffer's color space.
            frontBufferCanvas.saveLayer(layerBounds, offScreenFrameBufferPaint)
        }

        @WorkerThread
        fun drawInModifiedRegion(
            inProgressShape: InProgressShapeT,
            strokeToMainViewTransform: Matrix,
        ) {
            val canvas = checkNotNull(renderThreadState.frontBufferCanvas)
            canvas.withMatrix(strokeToMainViewTransform) {
                renderer.draw(canvas, inProgressShape, strokeToMainViewTransform)
            }
        }

        @WorkerThread
        fun afterDrawInModifiedRegion() {
            // Can only finalize rendering during Callback.onDraw.
            val frontBufferCanvas = checkNotNull(renderThreadState.frontBufferCanvas)

            // Clear the masked area in the offscreen layer rather than the front buffer to avoid
            // scanline racing artifacts where content "behind" the mask is temporarily visible. If
            // the masked area was cleared in the front buffer, then these artifacts can happen if
            // the front buffer was read out to the display after the stroke content was drawn but
            // before the masked area was cleared.
            maskPath?.let { frontBufferCanvas.drawPath(it, maskPaint) }

            // Composite the layer created in `prepareToDrawInModifiedRegion` onto the front buffer
            // with BlendMode.SRC within the active clip rect.
            frontBufferCanvas.restore()

            // Restore the pre-clip save state from `prepareToDrawInModifiedRegion`.
            frontBufferCanvas.restore()
        }

        @UiThread
        fun requestHandoff(cohort: List<FinishedStroke<CompletedShapeT>>) {
            assertOnUiThread()
            val state = buffersState.get()
            val rootSurfaceControl = mainView.rootSurfaceControl
            if (state == null || rootSurfaceControl == null) {
                handOffImmediately(cohort)
                return
            }
            check(state.inactiveIsReady) {
                "Handoffs should be paused until the inactive buffer is ready again."
            }

            // Pause handoffs until the current buffer is fully off screen and cleared, because if
            // the contents of the next buffer also need to be handed off then there will be no
            // buffer to draw new inputs.
            pauseHandoffsForViewport(this)

            // The inactive buffer can't be cleared immediately in addTransactionCommittedListener
            // because that's called when the transaction is committed, not when the result is
            // actually displayed.
            //
            // TODO: b/474652729 - Use
            //   SurfaceControlCompat.Transaction.addTransactionCompletedListener instead once that
            //   is implemented.
            //
            // The delay time is practically guaranteed to be long enough for the previously active
            // buffer to be hidden, so that it can be safely cleared and moved back on screen. This
            // should only take about 1-5 vsync periods to get through the HWUI pipeline, which with
            // a 60Hz display refresh rate is about 16-80ms. But with the approach of this
            // RenderHelper using two front buffers, there is limited benefit to making this time as
            // tight as possible, since it doesn't delay the next inputs from being drawn, it just
            // prevents another handoff from occurring until this timer fires to consider the
            // current handoff to be completed. If Android offered a callback/fence to indicate when
            // a particular transaction has been presented to the display, then this delay could be
            // based on that for tighter timing.
            val sc = state.active.surfaceControl
            // Do not close this transaction immediately after commitTransactionOnDraw: on Android
            // 13 (API 33), ViewRootImpl.applyTransactionOnDraw captures the Transaction for an
            // async render-thread callback, so closing it early causes a native null-pointer crash.
            SurfaceControlCompat.Transaction()
                .setVisibility(sc, false)
                .setBuffer(sc, null)
                .addTransactionCommittedListener(
                    renderThreadExecutor,
                    object : SurfaceControlCompat.TransactionCommittedListener {
                        override fun onTransactionCommitted() {
                            if (discarded.get()) return
                            renderThreadExecutor.executeDelayed(
                                { onInactiveBufferHidden() },
                                500,
                                TimeUnit.MILLISECONDS,
                            )
                        }
                    },
                )
                .commitTransactionOnDraw(rootSurfaceControl)
            // Since the inactive buffer is ready for drawing right away, we can start drawing on it
            // immediately. So swap the active and inactive buffers in the state, hand off the
            // cohort, and allow drawing to resume right away.
            val newState =
                BuffersState(
                    active = state.inactive,
                    inactive = state.active,
                    inactiveIsReady = false,
                )
            // The buffers state should not change between where it is retrieved above and here.
            // Exactly one handoff gets triggered here and further handoffs are blocked until the
            // inactive buffer is ready again, so this can't be interrupted by the callback posted
            // by onInactiveBufferHidden. And it can't be interrupted by a discard() call, as that's
            // also on the UI thread.
            check(buffersState.getAndSet(newState) == state) {
                "Buffers state should not change during a handoff on the UI thread."
            }
            mainView.invalidate()
            callback.onStrokeCohortHandoffToHwui(cohort)
            callback.onStrokeCohortHandoffToHwuiComplete()
        }

        @WorkerThread
        fun onInactiveBufferHidden() {
            // This must be done on the render thread to allow a handoff to be completed and a new
            // handoff to be done synchronously during flush.
            assertOnRenderThread()
            val state = buffersState.get() ?: return
            check(!state.inactiveIsReady) {
                "This should only be called once, after the inactive buffer has been hidden."
            }
            // Clear the inactive layer now that it's safely off screen. Do this manually rather
            // than with a simple render request with preserveContents(false), as the lack of a
            // recorded drawing operation prevents the clear from completing fully.
            state.inactive.frontBufferRenderNode.apply {
                beginRecording().drawColor(Color.TRANSPARENT, BlendMode.CLEAR)
                endRecording()
            }
            state.inactive.renderer
                .obtainRenderRequest()
                .preserveContents(true) // Clearing manually above.
                .setTransformFromBounds(bounds)
                .applyColorSpaceOverride()
                .drawAsyncAndCloseFenceWrapper(renderThreadExecutor) { renderResult ->
                    if (discarded.get()) return@drawAsyncAndCloseFenceWrapper
                    // Passing renderResult.fence to setBuffer in this transaction makes sure the
                    // inactive buffer can't show again until the clear operation has fully
                    // completed. If it shows too soon when it still has content, there would be a
                    // partial or complete double-draw flicker.
                    commitTransaction {
                        setAndShow(state.inactive, renderResult.hardwareBuffer, renderResult.fence)
                            .addTransactionCommittedListener(
                                renderThreadExecutor,
                                object : SurfaceControlCompat.TransactionCommittedListener {
                                    override fun onTransactionCommitted() {
                                        if (discarded.get()) return
                                        val newState =
                                            BuffersState(
                                                active = state.active,
                                                inactive = state.inactive,
                                                inactiveIsReady = true,
                                            )
                                        // There's a very narrow window where there could be an
                                        // interleaving of:
                                        // * discarded.get() above
                                        // * discarded.getAndSet(true) in discard()
                                        // * buffersState.getAndSet(null) in discard()
                                        // * buffersState.compareAndSet below
                                        //
                                        // So if the state is not as expected, double-check
                                        // discarded.get(), return early if discarded, and only
                                        // throw if that's not the case.
                                        if (!buffersState.compareAndSet(state, newState)) {
                                            check(discarded.get()) {
                                                "Buffers state should not change during a handoff on the render thread " +
                                                    "unless the view is discarded."
                                            }
                                            return
                                        }
                                        resumeHandoffsIfPausedBy(this@Viewport)
                                    }
                                },
                            )
                    }
                }
        }

        @UiThread
        fun discard() {
            assertOnUiThread()
            if (discarded.getAndSet(true)) return
            val state = buffersState.getAndSet(null) ?: return
            // Don't call state.cleanup() right away, as its layers should be hidden first. And
            // don't shut down renderThreadExecutor until the state is cleaned up, otherwise the
            // callback that cleans up the state won't be able to run.
            commitTransaction {
                unsetAndHide(state.active)
                    .unsetAndHide(state.inactive)
                    .addTransactionCommittedListener(
                        renderThreadExecutor,
                        object : SurfaceControlCompat.TransactionCommittedListener {
                            override fun onTransactionCommitted() {
                                cleanupRendererState(state)
                                mainView.postInvalidate()
                            }
                        },
                    )
            }
        }

        @WorkerThread
        private fun cleanupRendererState(buffersState: BuffersState?) {
            buffersState?.cleanup()
            renderThreadExecutorProvider.release()
        }

        /**
         * Calls [CanvasBufferedRenderer.RenderRequest.drawAsync] and closes
         * [CanvasBufferedRenderer.RenderResult.fence] once [callback] finishes (including on early
         * return or exception).
         *
         * Closing the Java [SyncFenceCompat] wrapper after passing it to
         * [SurfaceControlCompat.Transaction.setBuffer] is safe because the framework's native
         * `setBuffer` implementation acquires its own strong reference to the underlying `Fence`.
         */
        private fun CanvasBufferedRenderer.RenderRequest.drawAsyncAndCloseFenceWrapper(
            executor: Executor,
            callback: (CanvasBufferedRenderer.RenderResult) -> Unit,
        ) {
            drawAsync(executor) { renderResult ->
                try {
                    callback(renderResult)
                } finally {
                    renderResult.fence?.close()
                }
            }
        }

        private inline fun commitTransaction(
            block: SurfaceControlCompat.Transaction.() -> SurfaceControlCompat.Transaction
        ) {
            val transaction = SurfaceControlCompat.Transaction()
            try {
                transaction.block().commit()
            } finally {
                transaction.close()
            }
        }

        private fun SurfaceControlCompat.Transaction.unsetAndHide(
            bufferData: BufferData
        ): SurfaceControlCompat.Transaction {
            val sc = bufferData.surfaceControl
            setVisibility(sc, false)
            setBuffer(sc, null)
            setLayer(sc, 0)
            clearFrameRate(sc)
            setPosition(sc, 0F, 0F)
            if (bounds.surfaceTransform != null) {
                setBufferTransform(sc, SurfaceControlCompat.BUFFER_TRANSFORM_IDENTITY)
            }
            return this
        }
    }

    /**
     * The dimensions of the rendering surface, the requested display frame rate, and a transform
     * that must be used to render in the display's native coordinates for maximum performance. This
     * serves as a sort of cache key for most of the state of the render helper, so the state can be
     * preserved when the [Bounds] continue to be the same, and discarded when the [Bounds] change.
     */
    @VisibleForTesting
    internal class Bounds(
        /** The width of [mainView]. */
        val mainViewWidth: Int,
        /** The height of [mainView]. */
        val mainViewHeight: Int,
        /**
         * The system-provided suggestion on how to pre-transform rendered content into native
         * display coordinates so that the system doesn't need to perform the transformation later
         * in a way that could hinder performance. Not all values are supported - if the hint is not
         * supported, then both [rendererTransform] and [surfaceTransform] will be null, and the
         * system will use the hardware compositor for transformation later, which is not as
         * performant but still functions.
         */
        val mainViewTransformHint: Int,
        /**
         * The highest exact refresh rate exposed by the display for the active physical resolution,
         * or null if unavailable.
         */
        val requestedFrameRate: Float?,
    ) {
        /**
         * The width of the buffer used for rendering. This may be either [mainViewWidth] or
         * [mainViewHeight] depending on whether [mainViewTransformHint] suggests rotating the
         * buffer relative to the view or not.
         */
        val bufferWidth: Int
        /**
         * The height of the buffer used for rendering. This may be either [mainViewHeight] or
         * [mainViewHeight] depending on whether [mainViewTransformHint] suggests rotating the
         * buffer relative to the view or not.
         */
        val bufferHeight: Int
        /**
         * Derived from [android.view.AttachedSurfaceControl.getBufferTransformHint]. Same as this
         * if it is a type of transform that is handled by this class, or null otherwise. This is
         * how the producer of the buffer - in our case, [CanvasBufferedRenderer] - should be
         * transformed to align with the native hardware orientation. This is important to reduce
         * latency and power usage on certain devices, as not all devices can handle rotations
         * cheaply in their hardware composer (HWC).
         */
        val rendererTransform: Int?
        /**
         * The inverse of [rendererTransform], or null if and only if [rendererTransform] is also
         * null. This is applied to counteract [rendererTransform] so the content appears the right
         * direction visually to the user.
         */
        val surfaceTransform: Int?

        init {
            // transformInverse will be null if the transform hint is not one that we know how to
            // optimize, and therefore no transforms should be applied to the buffer and surface.
            when (mainViewTransformHint) {
                SurfaceControlCompat.BUFFER_TRANSFORM_ROTATE_90,
                SurfaceControlCompat.BUFFER_TRANSFORM_ROTATE_270 -> {
                    rendererTransform = mainViewTransformHint
                    surfaceTransform =
                        if (
                            mainViewTransformHint == SurfaceControlCompat.BUFFER_TRANSFORM_ROTATE_90
                        ) {
                            SurfaceControlCompat.BUFFER_TRANSFORM_ROTATE_270
                        } else {
                            SurfaceControlCompat.BUFFER_TRANSFORM_ROTATE_90
                        }
                    // Flip the width and height of the buffer compared to the view.
                    bufferWidth = mainViewHeight
                    bufferHeight = mainViewWidth
                }
                else -> {
                    when (mainViewTransformHint) {
                        SurfaceControlCompat.BUFFER_TRANSFORM_IDENTITY,
                        SurfaceControlCompat.BUFFER_TRANSFORM_ROTATE_180 -> {
                            rendererTransform = mainViewTransformHint
                            surfaceTransform = mainViewTransformHint
                        }
                        else -> {
                            rendererTransform = null
                            surfaceTransform = null
                        }
                    }
                    bufferWidth = mainViewWidth
                    bufferHeight = mainViewHeight
                }
            }
            require((rendererTransform == null) == (surfaceTransform == null))
        }
    }

    private class BufferData(
        val surfaceControl: SurfaceControlCompat,
        val renderer: CanvasBufferedRenderer,
        val frontBufferRenderNode: RenderNode,
    ) {
        fun cleanup() {
            renderer.close()
            frontBufferRenderNode.discardDisplayList()
            surfaceControl.release()
        }
    }

    /** Current state of buffers for a [Viewport]. Replaced atomically during handoff. */
    private class BuffersState(
        /** The buffer that draw calls will go to. */
        val active: BufferData,
        /** The buffer that will take over as [active] when a handoff is requested. */
        val inactive: BufferData,
        /**
         * Whether [inactive] is ready to become [active]. If this is `false`, then handoff should
         * not currently be allowed, and must wait until [inactive] is cleared and is on its way to
         * being shown again. In the meantime, draws must continue going to [active].
         */
        val inactiveIsReady: Boolean,
    ) {
        init {
            check(active != inactive)
        }

        fun cleanup() {
            active.cleanup()
            inactive.cleanup()
        }
    }

    private class RenderThreadExecutorProvider(
        private val renderThreadExecutorFactory: () -> ScheduledExecutor
    ) {
        private var renderThreadExecutor: ScheduledExecutor? = null
        /**
         * The number of holders of the render thread: The [mainView] while it is attached to the
         * window, plus any [Viewport] that is not yet cleaned up.
         */
        private var renderThreadHolders = 0

        @AnyThread
        fun acquire(): ScheduledExecutor =
            synchronized(this) {
                renderThreadHolders++
                renderThreadExecutor
                    ?: renderThreadExecutorFactory().also { renderThreadExecutor = it }
            }

        @AnyThread
        fun release() {
            synchronized(this) {
                    check(renderThreadHolders > 0)
                    renderThreadHolders--
                    renderThreadExecutor
                        .takeIf { renderThreadHolders == 0 }
                        ?.also { renderThreadExecutor = null }
                }
                ?.shutdown()
        }
    }

    /**
     * Like [java.util.concurrent.ScheduledExecutorService], but a reduced interface that is easier
     * to implement and fake.
     */
    interface ScheduledExecutor : Executor {
        val isShutdown: Boolean

        fun shutdown()

        fun onThread(): Boolean

        fun executeDelayed(command: Runnable, delayTime: Long, delayTimeUnit: TimeUnit)
    }

    private class ScheduledExecutorImpl(private val thread: Thread, private val handler: Handler) :
        ScheduledExecutor {

        private var stopped = AtomicBoolean(false)

        override val isShutdown
            get() = stopped.get()

        override fun shutdown() {
            // This should only be called for the render thread executor, which needs to be cleaned
            // up with the view.
            check(thread != Looper.getMainLooper().thread)
            stopped.getAndSet(true)
            // Quitting the looper will also cause the thread to exit.
            handler.looper.quitSafely()
        }

        override fun onThread() = Thread.currentThread() == thread

        override fun execute(command: Runnable) {
            // If the thread is already shut down, we drop the command.
            handler.post(command)
        }

        override fun executeDelayed(command: Runnable, delayTime: Long, delayTimeUnit: TimeUnit) {
            // If the thread is already shut down, we drop the command.
            handler.postDelayed(command, delayTimeUnit.toMillis(delayTime))
        }
    }

    internal companion object {

        private const val BASE_USAGE_FLAGS =
            HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or
                HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or
                HardwareBuffer.USAGE_COMPOSER_OVERLAY

        /**
         * The preferred flags to pass to [HardwareBuffer.create] for best performance. If not
         * supported, use [ALTERNATE_USAGE_FLAGS] instead.
         */
        private const val DESIRED_USAGE_FLAGS =
            HardwareBuffer.USAGE_FRONT_BUFFER or BASE_USAGE_FLAGS

        /**
         * The flags passed to [HardwareBuffer.create] if [DESIRED_USAGE_FLAGS] are not supported.
         *
         * This fallback prevents ARM frame buffer compression from causing visual artifacts on
         * certain devices like Samsung Galaxy Tab S6 Lite. See b/365131024 for more information.
         */
        private const val ALTERNATE_USAGE_FLAGS =
            HardwareBuffer.USAGE_CPU_WRITE_OFTEN or BASE_USAGE_FLAGS

        /**
         * Evaluates whether [DESIRED_USAGE_FLAGS] are supported by the device hardware once on
         * first use (on the render thread) rather than on every [CanvasBufferedRenderer] creation
         * or during class initialization on the UI thread. Uses [LazyThreadSafetyMode.PUBLICATION]
         * because [HardwareBuffer.isSupported] with constant arguments is idempotent and can be
         * safely evaluated without synchronization locking if accessed from multiple render
         * threads.
         */
        private val USAGE_FLAGS by
            lazy(LazyThreadSafetyMode.PUBLICATION) {
                if (
                    HardwareBuffer.isSupported(
                        1,
                        1,
                        HardwareBuffer.RGBA_8888,
                        1,
                        DESIRED_USAGE_FLAGS,
                    )
                ) {
                    DESIRED_USAGE_FLAGS
                } else {
                    ALTERNATE_USAGE_FLAGS
                }
            }

        /**
         * Number of pixels to widen the transformed region by, in order to better guarantee that no
         * pixels are cut off during incremental draws that modify the smallest possible rectangle.
         */
        @Px private const val CLIP_REGION_OUTSET_PX = 3

        /**
         * Returns the highest exact refresh rate exposed by [display] for the active physical
         * resolution, or `null` if [display] is unavailable or exposes no valid positive rate.
         *
         * Requesting a real display-reported rate instead of a hardcoded high constant avoids
         * vendor `libgui` / compositor upper-bound clamping (e.g., `>= 1000 Hz` on some Samsung
         * devices) and lets SurfaceFlinger's `RefreshRateSelector` award an exact-divisor match
         * rather than falling into the low-margin non-exact scoring path.
         */
        @VisibleForTesting
        internal fun getMaxRequestedFrameRate(display: Display?): Float? {
            val currentMode = display?.mode ?: return null
            val alternativeRates =
                mutableFloatListOf().apply {
                    for (rate in currentMode.alternativeRefreshRates) {
                        if (rate.isValidRefreshRate()) {
                            add(rate)
                        }
                    }
                }
            val sameResolutionRates =
                mutableFloatListOf().apply {
                    if (alternativeRates.isEmpty()) {
                        for (mode in display.supportedModes.orEmpty()) {
                            if (
                                mode.physicalWidth == currentMode.physicalWidth &&
                                    mode.physicalHeight == currentMode.physicalHeight &&
                                    mode.refreshRate.isValidRefreshRate()
                            ) {
                                add(mode.refreshRate)
                            }
                        }
                    }
                }
            return selectMaxRefreshRate(
                currentMode.refreshRate.takeIf { it.isValidRefreshRate() },
                alternativeRates,
                sameResolutionRates,
            )
        }

        /**
         * Selects the highest refresh rate across [currentRefreshRate] and
         * [alternativeRefreshRates] (same resolution and seamless mode group). Falls back to
         * [sameResolutionRefreshRates] when [alternativeRefreshRates] is empty (for example,
         * synthetic 60 Hz ARR modes or OEMs that omit alternative refresh rates). All supplied
         * rates are assumed to be finite and positive.
         */
        @VisibleForTesting
        internal fun selectMaxRefreshRate(
            currentRefreshRate: Float?,
            alternativeRefreshRates: FloatList,
            sameResolutionRefreshRates: FloatList,
        ): Float? {
            val candidateRates =
                if (alternativeRefreshRates.isNotEmpty()) {
                    alternativeRefreshRates
                } else {
                    sameResolutionRefreshRates
                }
            var maxRate = currentRefreshRate
            candidateRates.forEach { rate -> maxRate = maxOf(maxRate ?: rate, rate) }
            return maxRate
        }

        private fun Float.isValidRefreshRate(): Boolean = isFinite() && this > 0F
    }
}
