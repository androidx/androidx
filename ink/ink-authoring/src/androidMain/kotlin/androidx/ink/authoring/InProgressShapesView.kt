/*
 * Copyright (C) 2025 The Android Open Source Project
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

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Path
import android.os.Build
import android.util.AttributeSet
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.annotation.AttrRes
import androidx.annotation.RestrictTo
import androidx.annotation.UiThread
import androidx.annotation.VisibleForTesting
import androidx.collection.MutableLongObjectMap
import androidx.core.graphics.withMatrix
import androidx.core.view.ViewCompat
import androidx.ink.authoring.internal.CanvasInProgressStrokesRenderHelperV21
import androidx.ink.authoring.internal.CanvasInProgressStrokesRenderHelperV29
import androidx.ink.authoring.internal.CanvasInProgressStrokesRenderHelperV33
import androidx.ink.authoring.internal.FinishedStroke
import androidx.ink.authoring.internal.InProgressStrokesManager
import androidx.ink.authoring.internal.InProgressStrokesRenderHelper
import androidx.ink.authoring.latency.LatencyDataCallback
import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.ink.nativeloader.InkInternalOnlyApi
import androidx.ink.rendering.android.view.StrokePaintAnimator
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.ink.strokes.StrokeInput
import androidx.ink.strokes.StrokeInputBatch
import androidx.ink.strokes.StrokePaintAnimationClock
import androidx.test.espresso.idling.CountingIdlingResource
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.hypot

// See https://www.nist.gov/pml/owm/si-units-length
private const val CM_PER_INCH = 2.54f

/**
 * Displays in-progress shapes, as defined by a [ShapeWorkflow], as [MotionEvent] user inputs are
 * provided incrementally. This is a more generalized version of [InProgressStrokesView] for
 * specialized developer needs for custom shapes. For normal Ink stroke authoring,
 * [InProgressStrokesView] is recommended. For a Jetpack Compose equivalent which also provides a
 * default input handler, see [androidx.ink.authoring.compose.InProgressShapes] instead.
 *
 * To use this view:
 * 1. Set [customShapeWorkflow] before the first call to [startShape] or [eagerInit].
 * 2. Register an [InProgressShapesCompletedListener] via [addCompletedShapesListener] to receive
 *    completed shapes, render them in your app's dry-layer [View], and call [removeCompletedShapes]
 *    in the same UI thread run loop to avoid visual flicker.
 * 3. Forward pointer input to [startShape], [addToShape], [finishShape], and [cancelShape] (or
 *    [cancelUnfinishedShapes]), calling [View.requestUnbufferedDispatch] on down events for low
 *    latency.
 *
 * On Android 14 (API level 34) and higher, starting to use this view on certain wide-color-gamut
 * devices may cause screen colors to change, because initializing low-latency rendering sets the
 * hosting [android.view.Window]'s `colorMode` to
 * [android.content.pm.ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT] (unless it is already
 * [android.content.pm.ActivityInfo.COLOR_MODE_HDR]) so in-progress and finished content render in
 * the same color space. To avoid a color shift when the user begins drawing, either include this
 * view when the screen loads and call [eagerInit], or configure the window color mode upfront
 * without eagerly initializing authoring resources (for example, in `onCreate` or another place
 * with access to the hosting [android.app.Activity]'s `window`):
 * ```
 * if (
 *   Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
 *     display?.isWideColorGamut == true &&
 *     window.colorMode != ActivityInfo.COLOR_MODE_HDR &&
 *     resources.configuration.isScreenWideColorGamut
 * ) {
 *   window.colorMode = ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT
 * }
 * ```
 *
 * @sample androidx.ink.authoring.samples.configureInProgressShapesViewSample
 */
@OptIn(
    ExperimentalInkAnimationApi::class,
    ExperimentalInkLatencyDataApi::class,
    InkInternalOnlyApi::class,
)
@UiThread
public class InProgressShapesView<
    ShapeSpecT : Any,
    InProgressShapeT : InProgressShape<ShapeSpecT, CompletedShapeT>,
    CompletedShapeT : Any,
>
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null, @AttrRes defStyleAttr: Int = 0) :
    FrameLayout(context, attrs, defStyleAttr) {

    /**
     * Set a minimum delay from when the user finishes a shape until rendering is handed off to the
     * client's dry layer via [InProgressShapesCompletedListener.onShapesCompleted]. This value
     * would ideally be long enough that quick subsequent shapes - such as for fast handwriting -
     * are processed and later handed off as one group, but short enough that the handoff can take
     * place during short, natural pauses in handwriting.
     *
     * If handoff is ever needed as soon as safely possible, call [requestHandoff].
     */
    internal var handoffDebounceTimeMs: Long = 0L
        set(value) {
            require(value >= 0L) { "Debounce time must not be negative, received $value" }
            field = value
            // Don't force initialization to set this value, otherwise the properties that must be
            // set
            // before initialization would be harder to set. Hold onto it and pass it down to the
            // InProgressStrokesManager when it gets initialized.
            initializedState?.inProgressStrokesManager?.setHandoffDebounceDurationMs(value)
        }

    /**
     * A [ShapeWorkflow] to be used as an alternative to the standard Ink behavior provided by
     * [InProgressStrokesView]. It must be set before the first call to [startShape] or [eagerInit].
     */
    public var customShapeWorkflow: ShapeWorkflow<ShapeSpecT, InProgressShapeT, CompletedShapeT>? =
        null
        set(value) {
            check(initializedState == null) {
                "Cannot set customShapeAdapter after initialization."
            }
            field = value
        }

    /**
     * Used by [InProgressStrokesView] to defer initialization until the last moment, to allow
     * pre-initialization properties to be set on it.
     */
    internal var customShapeWorkflowFactory:
        (() -> ShapeWorkflow<ShapeSpecT, InProgressShapeT, CompletedShapeT>)? =
        null

    /**
     * Denote an area of this [InProgressShapesView] where no ink should be visible. A value of
     * `null` indicates that shapes will be visible anywhere they are drawn. This is useful for UI
     * elements that float on top of (in Z order) the drawing surface - without this, a user would
     * be able to draw in-progress ("wet") shapes on top of those UI elements, but then when the
     * shape is finished, it will appear as a dry shape underneath of the UI element. If this mask
     * is set to the shape and position of the floating UI element, then the ink will never be
     * rendered in that area, making it appear as if it's being drawn underneath the UI element.
     *
     * This technique is most convincing when the UI element is opaque. Often there are parts of the
     * UI element that are translucent, such as drop shadows, or anti-aliasing along the edges. The
     * result will look a little different between wet and dry shapes for those cases, but it can be
     * a worthwhile tradeoff compared to the alternative of drawing wet shapes on top of that UI
     * element.
     *
     * Note that this property does not affect the contents of the shapes at all, nor how they
     * appear when drawn in a separate [View] after
     * [InProgressShapesCompletedListener.onShapesCompleted] is called - just how the shapes appear
     * when they are still in progress in this view.
     */
    public var maskPath: Path? = null
        set(value) {
            field = value
            initializedState?.let { it.renderHelper.maskPath = value }
        }

    private val viewToMotionEventTransform = Matrix()

    /**
     * The invertible transform matrix to convert [MotionEvent] coordinates, as passed to
     * [startShape], [addToShape], and [finishShape], into coordinates of this
     * [InProgressShapesView] for rendering. Defaults to the identity matrix, for the recommended
     * case where [InProgressShapesView] exactly overlays the [android.view.View] that has the touch
     * listener from which [MotionEvent] instances are being forwarded.
     *
     * The getter returns a defensive copy of the current matrix.
     *
     * @throws IllegalArgumentException if set to a non-invertible [Matrix].
     */
    public var motionEventToViewTransform: Matrix = Matrix()
        get() = Matrix(field)
        set(value) {
            require(value.invert(viewToMotionEventTransform)) {
                "motionEventToViewTransform must be invertible, but was $value"
            }
            field.set(value)
            // Don't force initialization to set this value, otherwise the properties that must be
            // set
            // before initialization would be harder to set. Hold onto it and pass it down to the
            // InProgressStrokesManager when it gets initialized.
            initializedState?.let { it.inProgressStrokesManager.motionEventToViewTransform = value }
        }

    private val viewToWorldTransform = Matrix()

    private val worldToViewTransform = Matrix()

    private var isViewToWorldTransformSet = false

    /**
     * Returns a defensive copy of the invertible transform matrix that converts coordinates in this
     * [InProgressShapesView] into the client app's "world" coordinate space.
     *
     * Defaults to the identity matrix.
     *
     * See [setViewToWorldTransform].
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // FutureJetpackApi
    @ExperimentalInkViewTransformApi
    public fun getViewToWorldTransform(): Matrix = Matrix(viewToWorldTransform)

    /**
     * Sets an invertible transform matrix that converts coordinates in this [InProgressShapesView]
     * into the client app's "world" coordinate space, transforming the rendered contents of this
     * view — both in-progress ("wet") shapes and completed shapes still awaiting removal via
     * [removeCompletedShapes] — as it changes.
     *
     * Keep this synchronized with the inverse of the app's current world-to-view camera transform
     * so panning, zooming, or rotating the canvas moves wet and pending completed shapes in
     * lockstep with the dry layer. When calling [startShape], pass the matching
     * `motionEventToWorldTransform` (typically `getViewToWorldTransform()` composed after
     * [motionEventToViewTransform]).
     *
     * Note that per-shape properties derived when a shape starts, such as `strokeUnitLengthCm`, are
     * not updated if this transform changes while a shape is still being built, which may affect
     * certain rendering effects (for example, during large zoom changes). Because of this, this API
     * may be best used after [finishShape] has been called for every active shape, even if
     * [InProgressShapesCompletedListener.onShapesCompleted] has not been called yet.
     *
     * Defaults to the identity matrix. See [getViewToWorldTransform].
     *
     * @throws IllegalArgumentException if [value] is not invertible.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // FutureJetpackApi
    @ExperimentalInkViewTransformApi
    public fun setViewToWorldTransform(value: Matrix) {
        val firstSet = !isViewToWorldTransformSet
        val changed = viewToWorldTransform != value
        if (!firstSet && !changed) return
        if (changed) {
            require(value.invert(worldToViewTransform)) {
                "viewToWorldTransform must be invertible, but was $value"
            }
            viewToWorldTransform.set(value)
        }
        isViewToWorldTransformSet = true
        // Don't force initialization to set this value, otherwise the properties that must be set
        // before initialization would be harder to set. Hold onto it and pass it down when
        // initialized.
        initializedState?.let {
            if (changed) {
                it.finishedStrokesView.setWorldToViewTransform(worldToViewTransform)
            }
            it.inProgressStrokesManager.viewToWorldTransform = value
        }
    }

    /**
     * Allows a test to easily wait until all in-progress shapes are completed and handed off. There
     * is no reason to set this in non-test code.
     */
    @VisibleForTesting
    public var inProgressShapeCounter: CountingIdlingResource? = null
        set(value) {
            field = value
            // Don't force initialization to set this value, otherwise the properties that must be
            // set
            // before initialization would be harder to set. Hold onto it and pass it down to the
            // InProgressStrokesManager when it gets initialized.
            initializedState?.let { it.inProgressStrokesManager.inProgressStrokeCounter = value }
        }

    // Note: public experimental properties are not allowed because the accessors will not appear
    // experimental to Java clients. There are public accessors for these properties below.
    private var strokePaintAnimationClock: StrokePaintAnimationClock =
        StrokePaintAnimationClock.STOPPED_CLOCK
    @ExperimentalInkLatencyDataApi private var latencyDataCallback: LatencyDataCallback? = null

    @get:VisibleForTesting
    @set:VisibleForTesting
    internal var countDownWhenFlushInProgressTestLatch: CountDownLatch?
        get() = ensureInit().inProgressStrokesManager.countDownWhenFlushInProgressTestLatch
        set(value) {
            ensureInit().inProgressStrokesManager.countDownWhenFlushInProgressTestLatch = value
        }

    @get:VisibleForTesting
    @set:VisibleForTesting
    internal var awaitAfterStartOfHandoffTestLatch: CountDownLatch?
        get() = ensureInit().inProgressStrokesManager.awaitAfterStartOfHandoffTestLatch
        set(value) {
            ensureInit().inProgressStrokesManager.awaitAfterStartOfHandoffTestLatch = value
        }

    // TODO(b/512471476): Simplify these functions to a `public var` when it's no longer
    // experimental.
    /**
     * Returns the [StrokePaintAnimationClock] that drives animations for completed shapes in this
     * view.
     *
     * Defaults to [StrokePaintAnimationClock.STOPPED_CLOCK].
     *
     * See [setStrokePaintAnimationClock].
     */
    @ExperimentalInkAnimationApi
    public fun getStrokePaintAnimationClock(): StrokePaintAnimationClock = strokePaintAnimationClock

    /**
     * Sets the [StrokePaintAnimationClock] that drives animations for completed shapes in this
     * view.
     *
     * Passes [StrokePaintAnimationClock.getClockStateMillis] as `animatorClockStateMillis` to
     * [CompletedShapeRenderer.draw] while this view renders completed shapes before
     * [removeCompletedShapes]. Defaults to [StrokePaintAnimationClock.STOPPED_CLOCK]. To keep
     * animations synchronized across handoff, pass the same [StrokePaintAnimationClock] (for
     * example, a `StrokePaintAnimator`) to your [ShapeWorkflow] and dry-layer renderer.
     *
     * Call this before the first call to [startShape] or [eagerInit].
     *
     * @param strokePaintAnimationClock clock providing the animation state for
     *   [CompletedShapeRenderer.draw]
     * @throws IllegalStateException if this view has already initialized via [startShape] or
     *   [eagerInit]
     */
    @ExperimentalInkAnimationApi
    public fun setStrokePaintAnimationClock(strokePaintAnimationClock: StrokePaintAnimationClock) {
        check(initializedState == null) {
            "Cannot set strokePaintAnimationClock after initialization."
        }
        this.strokePaintAnimationClock = strokePaintAnimationClock
    }

    internal fun canSynchronouslyWaitForFlush(): Boolean =
        ensureInit().inProgressStrokesManager.canSynchronouslyWaitForFlush()

    @VisibleForTesting
    @UiThread
    internal fun executeOnRenderThread(runnable: Runnable) {
        ensureInit().inProgressStrokesManager.executeOnRenderThread(runnable)
    }

    /**
     * An optional callback for reporting latency of the processing of input events for in-progress
     * shapes. Clients may implement the [LatencyDataCallback] interface and set this field to
     * receive latency measurements.
     *
     * Notes for clients: Do not hold references to the [androidx.ink.authoring.latency.LatencyData]
     * passed into this callback. After this callback returns, the `LatencyData` instance will
     * immediately become invalid: it will be deleted or recycled. Also, to avoid stalling the UI
     * thread, implementers should minimize the amount of computation in this callback, and should
     * also avoid allocations (since allocation may trigger the garbage collector).
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // FutureJetpackApi
    @ExperimentalInkLatencyDataApi
    public fun getLatencyDataCallback(): LatencyDataCallback? {
        return latencyDataCallback
    }

    /**
     * Sets the callback for reporting latency of the processing of input events for in-progress
     * shapes.
     *
     * See [getLatencyDataCallback]
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // FutureJetpackApi
    @ExperimentalInkLatencyDataApi
    public fun setLatencyDataCallback(value: LatencyDataCallback?) {
        latencyDataCallback = value
    }

    /**
     * State that is only available after [startShape] or [eagerInit] have been called. Manage
     * initialization of this explicitly rather than using [Lazy] to avoid accidentally breaking the
     * documented contract of when initialization takes place.
     */
    private var initializedState: InitializedState? = null

    /**
     * Force initialization to happen and get the resulting initialized value. Initialization is
     * publicly documented to only occur on [startShape] and [eagerInit], so don't add it anywhere
     * else in the non-test API.
     */
    private fun ensureInit(): InitializedState {
        return initializedState
            ?: InitializedState(
                    customShapeWorkflow
                        ?: checkNotNull(customShapeWorkflowFactory) {
                                "Must set `InProgressShapesView.customShapeWorkflowFactory` before calling " +
                                    "`startShape` or `eagerInit`. Consider using `InProgressStrokesView` instead " +
                                    "for easier initialization and recommended behavior."
                            }
                            .invoke()
                            .also { customShapeWorkflow = it }
                )
                .also {
                    initializedState = it
                    if (isAttachedToWindow) {
                        it.addFinishedShapesView()
                    }
                }
    }

    /** Contains everything that is initialized with [startShape] or [eagerInit]. */
    @UiThread
    private inner class InitializedState(
        shapeWorkflow: ShapeWorkflow<ShapeSpecT, InProgressShapeT, CompletedShapeT>
    ) {

        val finishedStrokesView =
            FinishedShapesView(context, shapeWorkflow, strokePaintAnimationClock).apply {
                setWorldToViewTransform(worldToViewTransform)
            }

        private val inProgressStrokesManagerListener =
            object : InProgressStrokesManager.Listener<CompletedShapeT> {
                override fun onAllStrokesFinished(strokes: List<FinishedStroke<CompletedShapeT>>) {
                    finishedStrokesView.addStrokes(strokes)
                    val newlyFinishedStrokes = mutableMapOf<InProgressStrokeId, CompletedShapeT>()
                    for (finishedStroke in strokes) {
                        newlyFinishedStrokes[finishedStroke.strokeId] = finishedStroke.stroke
                    }
                    finishedStrokes.putAll(newlyFinishedStrokes)
                    for (listener in finishedStrokesListeners) {
                        listener.onShapesCompleted(newlyFinishedStrokes)
                    }
                }
            }
        val renderHelper:
            InProgressStrokesRenderHelper<ShapeSpecT, InProgressShapeT, CompletedShapeT> =
            shapeWorkflow.inProgressShapeRenderer
                .let { renderer ->
                    @Suppress(
                        "ObsoleteSdkInt",
                        "DEPRECATION",
                    ) // TODO(b/262911421): Should not need to suppress.
                    when {
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                            CanvasInProgressStrokesRenderHelperV33(
                                this@InProgressShapesView,
                                renderer,
                            )
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                            CanvasInProgressStrokesRenderHelperV29(
                                this@InProgressShapesView,
                                renderer,
                            )
                        else ->
                            CanvasInProgressStrokesRenderHelperV21(
                                this@InProgressShapesView,
                                renderer,
                            )
                    }
                }
                .also { it.maskPath = maskPath }

        val inProgressStrokesManager =
            InProgressStrokesManager(
                    renderHelper,
                    shapeWorkflow,
                    ::postOnAnimation,
                    ::post,
                    // When InProgressStrokesManager calls back to report a LatencyData, report it
                    // in turn to
                    // the client using the callback that they provided.
                    latencyDataCallback = { latencyDataCallback?.onLatencyData(it) },
                )
                .also {
                    it.addListener(inProgressStrokesManagerListener)
                    // While initializing the InProgressStrokesManager, pass along any properties
                    // that had
                    // been set pre-initialization.
                    it.inProgressStrokeCounter = inProgressShapeCounter
                    it.setHandoffDebounceDurationMs(handoffDebounceTimeMs)
                    // Assign callback before setting transforms, which can enqueue render-thread
                    // draws.
                    renderHelper.callback = it
                    it.motionEventToViewTransform = motionEventToViewTransform
                    if (isViewToWorldTransformSet) {
                        it.viewToWorldTransform = viewToWorldTransform
                    }
                }

        fun addFinishedShapesView() {
            addView(finishedStrokesView, 0)
        }

        fun removeFinishedShapesView() {
            removeView(finishedStrokesView)
        }
    }

    private val finishedStrokesListeners =
        mutableSetOf<InProgressShapesCompletedListener<CompletedShapeT>>()

    /*
     * The finished strokes still being rendered by this view, with map iteration order in stroke
     * z-order from back to front. This mirrors the contents of [finishedStrokesView.finishedStrokes],
     * except that it maps to [CompletedShape] objects instead of to the wrapper [FinishedStroke]
     * objects.
     */
    private val finishedStrokes = mutableMapOf<InProgressStrokeId, CompletedShapeT>()

    // The simplified version of the API assumes that there is only one stroke in progress with a
    // given (device ID, pointer ID) pair at a time (i.e. that each stroke in a gesture on a given
    // device is finished or cancelled before strokes in the next gesture on that device are
    // started,
    // and input for strokes from different gestures on the same device are not interleaved).
    private val deviceAndPointerIdToInProgressStrokeId = MutableLongObjectMap<InProgressStrokeId>()

    /**
     * Add a listener to be notified when shapes are finished. These shapes will continue to be
     * rendered within this view until [removeCompletedShapes] is called. All of the shapes that
     * have been delivered to listeners but have not yet been removed with [removeCompletedShapes]
     * are available through [getCompletedShapes].
     */
    public fun addCompletedShapesListener(
        listener: InProgressShapesCompletedListener<CompletedShapeT>
    ) {
        finishedStrokesListeners.add(listener)
    }

    /** Removes a listener that had previously been added with [addCompletedShapesListener]. */
    public fun removeCompletedShapesListener(
        listener: InProgressShapesCompletedListener<CompletedShapeT>
    ) {
        finishedStrokesListeners.remove(listener)
    }

    /** Removes all listeners that had previously been added with [addCompletedShapesListener]. */
    public fun clearCompletedShapesListeners() {
        finishedStrokesListeners.clear()
    }

    /**
     * Eagerly initialize rather than waiting for the first shape to be drawn. Since initialization
     * can be somewhat heavyweight, doing this as soon as it's likely for the user to start drawing
     * can prevent initialization from introducing latency to the first shape.
     */
    public fun eagerInit() {
        @Suppress("UNUSED_VARIABLE") val unused = ensureInit()
    }

    /**
     * Start building a shape using a particular pointer within a [MotionEvent]. This would
     * typically be followed by many calls to [addToShape], and the sequence would end with a call
     * to either [finishShape] or [cancelShape].
     *
     * In most circumstances, prefer to use this function over [startShape] that accepts a
     * [StrokeInput]. Using this function to start a shape must only be followed by the
     * [MotionEvent] variants of [addToShape] and [finishShape] for the same shape.
     *
     * For optimum performance, it is strongly recommended to call [View.requestUnbufferedDispatch]
     * using [event] and the [View] that generated [event] alongside calling this function. When
     * requested this way, unbuffered dispatch mode will automatically end when the gesture is
     * complete.
     *
     * @param event The first [MotionEvent] as part of a shape's input data, typically one with a
     *   [MotionEvent.getActionMasked] value of [MotionEvent.ACTION_DOWN] or
     *   [MotionEvent.ACTION_POINTER_DOWN], but not restricted to those action types.
     * @param pointerId The identifier of the pointer within [event] to be used for inking, as
     *   determined by [MotionEvent.getPointerId] and used as an input to
     *   [MotionEvent.findPointerIndex]. Note that this is the ID of the pointer, not its index.
     * @param shapeSpec Specification for the shape being started.
     * @param motionEventToWorldTransform The matrix that transforms [event] coordinates into the
     *   client app's "world" coordinates, which typically is defined by how a client app's document
     *   is panned/zoomed/rotated. This defaults to the identity matrix, in which case the world
     *   coordinate space is the same as the [MotionEvent] coordinates, but the caller should pass
     *   in their own value reflecting a coordinate system that is independent of the device's pixel
     *   density (e.g. scaled by 1 / [android.util.DisplayMetrics.density]) and any pan/zoom/rotate
     *   gestures that have been applied to the "camera" which portrays the "world" on the device
     *   screen. This matrix must be invertible. When [motionEventToViewTransform] or
     *   `setViewToWorldTransform` has been set to a non-identity matrix, this should usually match
     *   `viewToWorldTransform * motionEventToViewTransform` (converting from [MotionEvent]
     *   coordinates to view coordinates first, then from view coordinates to world coordinates):
     *   ```kotlin
     *   val motionEventToWorldTransform = Matrix(inProgressShapesView.motionEventToViewTransform).apply {
     *     postConcat(inProgressShapesView.getViewToWorldTransform())
     *   }
     *   ```
     *
     * @param shapeToWorldTransform Allows an object-specific (shape-specific) coordinate space to
     *   be defined in relation to the caller's "world" coordinate space. This defaults to the
     *   identity matrix, which is typical for many use cases at the time of shape construction. In
     *   typical use cases, shape coordinates and world coordinates may start to differ from one
     *   another after shape creation as a particular shape is manipulated within the world, e.g. it
     *   may be moved, scaled, or rotated relative to other content within an app's document. This
     *   matrix must be invertible.
     * @return The [InProgressStrokeId] of the shape being built, later used to identify which shape
     *   is being updated with [addToShape] or ended with [finishShape] or [cancelShape]. Callers
     *   that assume shapes map one-to-one with pointers in a gesture (as is typical) can skip
     *   storing this return value and use the overrides of [addToShape], [finishShape], and
     *   [cancelShape] that just take a [MotionEvent] and a [pointerId].
     * @throws IllegalArgumentException if [motionEventToWorldTransform] or [shapeToWorldTransform]
     *   is not invertible.
     */
    @JvmOverloads
    public fun startShape(
        event: MotionEvent,
        pointerId: Int,
        shapeSpec: ShapeSpecT,
        motionEventToWorldTransform: Matrix = IDENTITY_MATRIX,
        shapeToWorldTransform: Matrix = IDENTITY_MATRIX,
    ): InProgressStrokeId =
        ensureInit()
            .inProgressStrokesManager
            .startStroke(
                event,
                pointerId,
                motionEventToWorldTransform,
                shapeToWorldTransform,
                shapeSpec,
                strokeUnitLengthCm =
                    strokeUnitLengthCm(motionEventToWorldTransform, shapeToWorldTransform),
            )
            .also { strokeId ->
                deviceAndPointerIdToInProgressStrokeId.put(
                    deviceAndPointerId(event, pointerId),
                    strokeId,
                )
            }

    private fun strokeUnitLengthCm(
        motionEventToWorldTransform: Matrix,
        strokeToWorldTransform: Matrix,
    ): Float {
        val strokeToCmTransform =
            Matrix().also {
                // Compute (world -> MotionEvent) = (MotionEvent -> world)^-1
                require(motionEventToWorldTransform.invert(it)) {
                    "motionEventToWorldTransform must be invertible, but was $motionEventToWorldTransform"
                }
                // Compute (stroke -> MotionEvent) = (world -> MotionEvent) * (stroke -> world)
                it.preConcat(strokeToWorldTransform)
                // Compute (stroke -> screen) = (MotionEvent -> screen) * (stroke -> MotionEvent)
                ViewCompat.transformMatrixToGlobal(this, it)
                // Compute (stroke -> cm) = (screen -> cm) * (stroke -> screen)
                val metrics = context.resources.displayMetrics
                it.postScale(CM_PER_INCH / metrics.xdpi, CM_PER_INCH / metrics.ydpi)
            }
        // Compute the scaling factor that is being applied by the (stroke -> cm) transform. If the
        // transform is isotropic (which it should be, unless the client app is doing something
        // weird),
        // then the vertical and horizontal scaling factors will be the same, but just in case
        // they're
        // not, average them together.
        val values = FloatArray(9)
        strokeToCmTransform.getValues(values)
        return 0.5f * (hypot(values[0], values[1]) + hypot(values[3], values[4]))
    }

    /**
     * Start building a shape with the provided [input]. This would typically be followed by many
     * calls to [addToShape], and the sequence would end with a call to either [finishShape] or
     * [cancelShape].
     *
     * In most circumstances, the [startShape] overload that accepts a [MotionEvent] is more
     * convenient. However, this overload using a [StrokeInput] is available for cases where the
     * input data may not come directly from a [MotionEvent], such as receiving events over a
     * network connection. Using this function to start a shape can only be followed by the
     * [StrokeInput] variants of [addToShape] and [finishShape] for the same shape.
     *
     * If there is a way to request unbuffered dispatch from the source of the input data used here,
     * equivalent to [View.requestUnbufferedDispatch] for unbuffered [MotionEvent] data, then be
     * sure to request it for optimal performance.
     *
     * @param input The first [StrokeInput] in a shape. Its [StrokeInput.elapsedTimeMillis] is
     *   usually `0`, though a non-zero value is allowed when the shape's elapsed-time zero point
     *   lies earlier than this input.
     * @param shapeSpec Specification for the shape being started.
     * @param shapeToViewTransform The [Matrix] that converts shape coordinates as provided in
     *   [input] into the coordinate space of this [InProgressShapesView] for rendering.
     * @return The [InProgressStrokeId] of the shape being built, later used to identify which shape
     *   is being updated with [addToShape] or ended with [finishShape] or [cancelShape].
     */
    @JvmOverloads
    public fun startShape(
        input: StrokeInput,
        shapeSpec: ShapeSpecT,
        shapeToViewTransform: Matrix = IDENTITY_MATRIX,
    ): InProgressStrokeId =
        ensureInit().inProgressStrokesManager.startStroke(input, shapeSpec, shapeToViewTransform)

    /**
     * Add input data, from a particular pointer within a [MotionEvent], to an existing shape. The
     * shape must have been started with an overload of [startShape] that accepts a [MotionEvent].
     *
     * @param event The next [MotionEvent] as part of a shape's input data, typically one with
     *   [MotionEvent.getActionMasked] of [MotionEvent.ACTION_MOVE].
     * @param pointerId The identifier of the pointer within [event] to be used for inking, as
     *   determined by [MotionEvent.getPointerId] and used as an input to
     *   [MotionEvent.findPointerIndex]. Note that this is the ID of the pointer, not its index.
     * @param shapeId The [InProgressStrokeId] of the shape to be built upon.
     * @param prediction Predicted [MotionEvent] containing predicted inputs between [event] and the
     *   time of the next frame. This value typically comes from
     *   [androidx.input.motionprediction.MotionEventPredictor.predict]. It is technically optional,
     *   but it is strongly recommended to achieve the best performance.
     */
    @JvmOverloads
    public fun addToShape(
        event: MotionEvent,
        pointerId: Int,
        shapeId: InProgressStrokeId,
        prediction: MotionEvent? = null,
    ) {
        initializedState
            ?.inProgressStrokesManager
            ?.addToStroke(event, pointerId, shapeId, makeCorrectPrediction(prediction))
    }

    /**
     * Add [event] data for [pointerId] to the corresponding in-progress shape, if present. The
     * shape must have been started with an overload of [startShape] that accepts a [MotionEvent].
     *
     * @param event The next [MotionEvent] as part of a shape's input data, typically a
     *   [MotionEvent.ACTION_MOVE].
     * @param pointerId The identifier of the relevant pointer within [event], as determined by
     *   [MotionEvent.getPointerId] and used as an input to [MotionEvent.findPointerIndex]. Note
     *   that this is the ID of the pointer, not its index. If [pointerId] does not correspond to an
     *   in-progress shape, this call is ignored and `false` is returned.
     * @param prediction An optional predicted [MotionEvent] containing predicted inputs between
     *   event and the time of the next frame, as generated by
     *   [androidx.input.motionprediction.MotionEventPredictor.predict].
     * @return Whether the pointer corresponds to an in-progress shape.
     */
    @JvmOverloads
    public fun addToShape(
        event: MotionEvent,
        pointerId: Int,
        prediction: MotionEvent? = null,
    ): Boolean {
        addToShape(
            event,
            pointerId,
            deviceAndPointerIdToInProgressStrokeId[deviceAndPointerId(event, pointerId)]
                ?: return false,
            prediction,
        )
        return true
    }

    /**
     * Add input data from a [StrokeInputBatch] to an existing shape. The shape must have been
     * started with an overload of [startShape] that accepts a [StrokeInput].
     *
     * @param inputs The next [StrokeInputBatch] to be added to the shape.
     * @param shapeId The [InProgressStrokeId] of the shape to be built upon.
     * @param prediction Predicted [StrokeInputBatch] containing predicted inputs between [inputs]
     *   and the time of the next frame. This can technically be empty, but it is strongly
     *   recommended for it to be non-empty to achieve the best performance.
     */
    @JvmOverloads
    public fun addToShape(
        inputs: StrokeInputBatch,
        shapeId: InProgressStrokeId,
        prediction: StrokeInputBatch = ImmutableStrokeInputBatch.EMPTY,
    ) {
        initializedState?.inProgressStrokesManager?.addToStroke(inputs, shapeId, prediction)
    }

    /**
     * Temporary helper to clean prediction input to avoid crashing on multi-pointer draw. Remove
     * once prediction motionevents are cleaned up.
     *
     * TODO b/306361370 - Remove this function when prediction motionevents contain clean eventtime
     * data.
     */
    private fun makeCorrectPrediction(event: MotionEvent?): MotionEvent? {
        if (event == null) return null
        if (event.eventTime == 0L) {
            Log.e(
                "InProgressStrokesView",
                "prediction motionevent has eventTime = 0L and is being ignored.",
            )
            return null
        }
        for (index in 0 until event.historySize) {
            if (event.getHistoricalEventTime(index) == 0L) {
                Log.e(
                    "InProgressStrokesView",
                    "Prediction motionevent has historicalEventTime[$index] = 0L and is being ignored.",
                )
                return null
            }
        }
        return event
    }

    /**
     * Complete the building of a shape, with the last input data coming from a particular pointer
     * of a [MotionEvent]. The shape must have been started with an overload of [startShape] that
     * accepts a [MotionEvent].
     *
     * The resulting [CompletedShapeT] will be passed to [InProgressShapesCompletedListener]
     * (registered with [addCompletedShapesListener]) shortly after all currently in-progress shapes
     * are finished.
     *
     * Does nothing if a shape with the given [shapeId] is not in progress.
     *
     * @param event The last [MotionEvent] as part of a shape's input data, typically one with
     *   [MotionEvent.getActionMasked] of [MotionEvent.ACTION_UP] or
     *   [MotionEvent.ACTION_POINTER_UP], but can also be other actions.
     * @param pointerId The identifier of the pointer within [event] to be used for inking, as
     *   determined by [MotionEvent.getPointerId] and used as an input to
     *   [MotionEvent.findPointerIndex]. Note that this is the ID of the pointer, not its index.
     * @param shapeId The [InProgressStrokeId] of the shape to be finished.
     */
    public fun finishShape(event: MotionEvent, pointerId: Int, shapeId: InProgressStrokeId) {
        // Remove the strokeId from the map. If it corresponded to this (device ID, pointer ID) pair
        // (the usual case), we can do that in the fast way.
        if (
            !deviceAndPointerIdToInProgressStrokeId.remove(
                deviceAndPointerId(event, pointerId),
                shapeId,
            )
        ) {
            deviceAndPointerIdToInProgressStrokeId.removeIf { _, v -> v == shapeId }
        }
        initializedState?.inProgressStrokesManager?.finishStroke(event, pointerId, shapeId)
    }

    /**
     * Finish the corresponding in-progress shape with [event] data for [pointerId], if present. The
     * shape must have been started with an overload of [startShape] that accepts a [MotionEvent].
     * The resulting [CompletedShapeT] will be passed to [InProgressShapesCompletedListener]
     * (registered with [addCompletedShapesListener]) shortly after all currently in-progress shapes
     * are finished.
     *
     * @param event the last [MotionEvent] as part of a shape, typically a [MotionEvent.ACTION_UP].
     * @param pointerId the id of the relevant pointer in the [event]. If [pointerId] does not
     *   correspond to an in-progress shape, this call is ignored and `false` is returned.
     * @return Whether the pointer corresponded to an in-progress shape.
     */
    public fun finishShape(event: MotionEvent, pointerId: Int): Boolean {
        val strokeId =
            deviceAndPointerIdToInProgressStrokeId.remove(deviceAndPointerId(event, pointerId))
                ?: return false
        val state = initializedState ?: return false
        state.inProgressStrokesManager.finishStroke(event, pointerId, strokeId)
        return true
    }

    /**
     * Finish providing inputs for the shape represented by the given [shapeId], with the last input
     * data coming from a [StrokeInput]. The shape must have been started with an overload of
     * [startShape] that accepts a [StrokeInput]. The resulting [CompletedShapeT] will be passed to
     * [InProgressShapesCompletedListener] (registered with [addCompletedShapesListener]) shortly
     * after all currently in-progress shapes are finished.
     *
     * @param input The last [StrokeInput] in the shape.
     * @param shapeId The [InProgressStrokeId] of the shape to be finished.
     */
    public fun finishShape(input: StrokeInput, shapeId: InProgressStrokeId) {
        // In general, use of the StrokeInput[Batch] API won't be mixed with the MotionEvent API
        // (especially the version that isn't keeping track of StrokeId explicitly), so this map
        // will be empty. Even if not, we would expect it to be short.
        deviceAndPointerIdToInProgressStrokeId.removeIf { _, v -> v == shapeId }
        initializedState?.inProgressStrokesManager?.finishStroke(input, shapeId)
    }

    /**
     * Cancel the building of a shape. It will no longer be visible within this
     * [InProgressShapesView], and no [CompletedShapeT] object will come through
     * [InProgressShapesCompletedListener] for the given [shapeId].
     *
     * This is typically done for one of three reasons:
     * 1. A [MotionEvent] with [MotionEvent.getActionMasked] of [MotionEvent.ACTION_CANCEL]. This
     *    tends to be when an entire gesture has been canceled, for example when a parent [View]
     *    uses [android.view.ViewGroup.onInterceptTouchEvent] to intercept and handle the gesture
     *    itself.
     * 2. A [MotionEvent] with [MotionEvent.getFlags] containing [MotionEvent.FLAG_CANCELED]. This
     *    tends to be when the system has detected an unintentional touch, such as from the user
     *    resting their palm on the screen while writing or drawing, after some events from that
     *    unintentional pointer have already been delivered.
     * 3. An app's business logic reinterprets a gesture previously used for inking as something
     *    else, and the earlier inking may be seen as unintentional. For example, an app that uses
     *    single-pointer gestures for inking and dual-pointer gestures for pan/zoom/rotate will
     *    start inking when the first pointer goes down, but when the second pointer goes down it
     *    may want to cancel the shape from the first pointer rather than leave the small ink marks
     *    on the screen.
     *
     * Does nothing if a shape with the given [shapeId] is not in progress.
     *
     * @param shapeId The [InProgressStrokeId] of the shape to be canceled.
     * @param event The [MotionEvent] that led to this cancellation, if applicable.
     */
    @JvmOverloads
    public fun cancelShape(shapeId: InProgressStrokeId, event: MotionEvent? = null) {
        // Linear scan, but we expect the number of in-progress strokes to be small.
        deviceAndPointerIdToInProgressStrokeId.removeIf { _, v -> v == shapeId }
        initializedState?.inProgressStrokesManager?.cancelStroke(shapeId, event)
    }

    /**
     * Cancel the corresponding in-progress shape with [event] data for [pointerId], if present. The
     * shape must have been started with an overload of [startShape] that accepts a [MotionEvent].
     *
     * @param event The [MotionEvent] that led to this cancellation, typically an ACTION_CANCEL.
     * @param pointerId the id of the relevant pointer in the [event].
     * @return Whether the pointer corresponded to an in-progress shape.
     */
    public fun cancelShape(event: MotionEvent, pointerId: Int): Boolean {
        val strokeId =
            deviceAndPointerIdToInProgressStrokeId.remove(deviceAndPointerId(event, pointerId))
                ?: return false
        val state = initializedState ?: return false
        state.inProgressStrokesManager.cancelStroke(strokeId, event)
        return true
    }

    /** Cancel all in-progress shapes. */
    public fun cancelUnfinishedShapes() {
        deviceAndPointerIdToInProgressStrokeId.clear()
        initializedState?.inProgressStrokesManager?.cancelUnfinishedStrokes()
    }

    /** Cancel all in-progress shapes for the specified device ID. */
    public fun cancelUnfinishedShapes(deviceId: Int) {
        val state = initializedState ?: return
        deviceAndPointerIdToInProgressStrokeId.removeIf { deviceAndPointerId, strokeId ->
            (unpackDeviceId(deviceAndPointerId) == deviceId).also { willRemove ->
                if (willRemove) {
                    state.inProgressStrokesManager.cancelStroke(strokeId, event = null)
                }
            }
        }
    }

    /** Returns true if there are any in-progress shapes. */
    public fun hasUnfinishedShapes(): Boolean {
        val state = initializedState ?: return false
        return state.inProgressStrokesManager.hasUnfinishedStrokes()
    }

    /** Returns true if there are any in-progress shapes for the specified device ID. */
    public fun hasUnfinishedShapes(deviceId: Int): Boolean {
        if (initializedState == null) return false
        deviceAndPointerIdToInProgressStrokeId.forEachKey { deviceAndPointerId ->
            if (unpackDeviceId(deviceAndPointerId) == deviceId) return true
        }
        return false
    }

    /**
     * Request that handoff debouncing be temporarily ignored to hand off rendering to the client's
     * dry layer via [InProgressShapesCompletedListener.onShapesCompleted]. This will be done as
     * soon as safely possible, still at a time when a rendering flicker can be avoided. Afterwards,
     * handoff debouncing will resume as normal.
     *
     * This API is experimental for now, as one approach to address start-of-shape latency for fast
     * subsequent shapes.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // FutureJetpackApi
    @ExperimentalInkHandoffApi
    public fun requestHandoff() {
        initializedState?.inProgressStrokesManager?.requestImmediateHandoff()
    }

    /**
     * Make a best effort to end all currently in progress shapes, which will include a callback to
     * [InProgressShapesCompletedListener.onShapesCompleted] during this function's execution if
     * there are any shapes to hand off and it is possible for the implementation to complete that
     * within the provided timeout while waiting on the UI thread. In normal operation, prefer to
     * call [finishShape] or [cancelShape] for each of your in progress shapes and wait for the
     * callback to [InProgressShapesCompletedListener.onShapesCompleted], possibly accelerated by
     * [requestHandoff] if handoff debouncing is enabled. This function is for situations where an
     * immediate shutdown is necessary, such as [android.app.Activity.onPause]. This must be called
     * on the UI thread, and may block it for up to the specified timeout. Note that if this is
     * called when the app is still visible on screen, then the visual behavior is undefined - the
     * shape content may flicker.
     *
     * @param cancelAllInProgress If `true`, treat any unfinished shapes as if you called
     *   [cancelShape] with their [InProgressStrokeId], so they will not be visible and not included
     *   in the return value of [getCompletedShapes]. If `false`, treat unfinished shapes as if you
     *   called [finishShape] with their [InProgressStrokeId], which will keep them visible and
     *   included in the return value of [getCompletedShapes].
     * @param timeout The maximum time that will be spent waiting before returning. If this is not
     *   positive, then this will not wait at all.
     * @param timeoutUnit The [TimeUnit] for [timeout].
     * @return Whether the flush completed. Flushing is best effort, and finishing in-progress
     *   shapes synchronously is not supported for all Android versions, so this is not guaranteed
     *   to return `true`. Note that all shapes will be canceled or finished regardless of the
     *   return value.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // FutureJetpackApi
    @JvmOverloads
    @ExperimentalInkHandoffApi
    public fun flush(
        timeout: Long,
        timeoutUnit: TimeUnit,
        cancelAllInProgress: Boolean = false,
    ): Boolean {
        val state = initializedState ?: return true // Nothing to flush if it's not initialized.
        deviceAndPointerIdToInProgressStrokeId.clear()
        return state.inProgressStrokesManager.flush(timeout, timeoutUnit, cancelAllInProgress)
    }

    /**
     * For testing only. Wait up to [timeout] ([timeoutUnit]) until the queued actions have all been
     * processed. This must be called on the UI thread, and blocks it to run synchronously. This is
     * useful for tests to know that certain events have been processed, to be able to assert that a
     * screenshot will look a certain way, or that certain callbacks should be scheduled/delivered.
     * Do not call this from production code.
     *
     * In some ways this is similar to [flush], which is intended for production use in certain
     * circumstances.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // FutureJetpackApi
    @ExperimentalInkHandoffApi
    @VisibleForTesting
    public fun sync(timeout: Long, timeoutUnit: TimeUnit) {
        // Nothing to sync if it's not initialized.
        initializedState?.inProgressStrokesManager?.sync(timeout, timeoutUnit)
    }

    /**
     * Returns all the finished shapes that are still being rendered by this view, with map
     * iteration order in the z-order that the shapes are being rendered, from back to front. This
     * is the same order that shapes were started with [startShape]. The IDs of these shapes should
     * be passed to [removeCompletedShapes] when they are handed off to another view.
     */
    public fun getCompletedShapes(): Map<InProgressStrokeId, CompletedShapeT> {
        return finishedStrokes
    }

    /**
     * Stop this view from rendering the shapes with the given IDs.
     *
     * This should be called in the same UI thread run loop (HWUI frame) as when the shapes start
     * being rendered elsewhere in the view hierarchy. This means they are saved in a location where
     * they will be picked up in a view's next call to [onDraw], and that view's [invalidate] method
     * has been called. If these two operations are not done within the same UI thread run loop
     * (usually side by side), then there will be brief rendering errors - either a visual gap where
     * the shape is not drawn during a frame, or a double draw where the shape is drawn twice and
     * translucent shapes appear more opaque than they should.
     *
     * @sample androidx.ink.authoring.samples.onShapesCompletedHandoffSample
     */
    public fun removeCompletedShapes(strokeIds: Set<InProgressStrokeId>) {
        for (id in strokeIds) finishedStrokes.remove(id)
        initializedState?.finishedStrokesView?.removeStrokes(strokeIds)
    }

    protected override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        initializedState?.addFinishedShapesView()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        initializedState?.removeFinishedShapesView()
    }

    internal companion object {
        val IDENTITY_MATRIX = Matrix()

        internal fun deviceAndPointerId(event: MotionEvent, pointerId: Int): Long =
            (event.deviceId.toLong() shl 32) or (pointerId.toLong() and 0xFFFF_FFFFL)

        internal fun unpackDeviceId(deviceAndPointerId: Long): Int =
            (deviceAndPointerId ushr 32).toInt()
    }
}

/**
 * Renders finished shapes until the client says they are ready to render the shapes themselves with
 * [InProgressShapesView.removeCompletedShapes].
 */
@OptIn(ExperimentalInkAnimationApi::class)
@SuppressLint("ViewConstructor") // Not inflated through XML
@UiThread
@VisibleForTesting
internal class FinishedShapesView<CompletedShapeT : Any>(
    context: Context,
    private val shapeWorkflow: ShapeWorkflow<*, *, CompletedShapeT>,
    private val strokePaintAnimationClock: StrokePaintAnimationClock,
) : View(context) {

    /*
     * The finished shapes still being rendered by this view, with map iteration order in shape
     * z-order from back to front.
     */
    private val finishedStrokes =
        mutableMapOf<InProgressStrokeId, FinishedStroke<CompletedShapeT>>()

    // Track attachment explicitly rather than relying on [isAttachedToWindow], which is still
    // `true`
    // during [onDetachedFromWindow].
    private var isAttached = false

    private var isListeningToAnimator = false

    private val animationListener = StrokePaintAnimator.AnimationListener { invalidate() }

    private val worldToViewTransform = Matrix()

    private val scratchStrokeToViewTransform = Matrix()

    fun setWorldToViewTransform(transform: Matrix) {
        if (worldToViewTransform == transform) return
        worldToViewTransform.set(transform)
        if (finishedStrokes.isNotEmpty()) {
            invalidate()
        }
    }

    /**
     * Adds strokes to be rendered by this view. The newly-added strokes will be rendered in front
     * of all other strokes that are already rendered by the view.
     *
     * @param strokes The strokes to add, with map iteration order in stroke z-order from back to
     *   front.
     */
    fun addStrokes(strokes: List<FinishedStroke<CompletedShapeT>>) {
        strokes.associateByTo(finishedStrokes) { it.strokeId }
        updateAnimationListenerRegistration()
        invalidate()
    }

    fun removeStrokes(strokeIds: Set<InProgressStrokeId>) {
        for (strokeId in strokeIds) finishedStrokes.remove(strokeId)
        updateAnimationListenerRegistration()
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isAttached = true
        updateAnimationListenerRegistration()
    }

    override fun onDetachedFromWindow() {
        isAttached = false
        updateAnimationListenerRegistration()
        super.onDetachedFromWindow()
    }

    private fun updateAnimationListenerRegistration() {
        val animator = strokePaintAnimationClock as? StrokePaintAnimator ?: return
        val renderer = shapeWorkflow.completedShapeRenderer
        val shouldListen =
            isAttached && finishedStrokes.values.any { renderer.changesWithTime(it.stroke) }
        if (shouldListen == isListeningToAnimator) return
        if (shouldListen) {
            animator.addAnimationListener(animationListener)
        } else {
            animator.removeAnimationListener(animationListener)
        }
        isListeningToAnimator = shouldListen
    }

    override fun onDraw(canvas: Canvas) {
        val animatorClockStateMillis = strokePaintAnimationClock.getClockStateMillis()
        val renderer = shapeWorkflow.completedShapeRenderer
        val shouldPollClock =
            strokePaintAnimationClock !is StrokePaintAnimator &&
                strokePaintAnimationClock !== StrokePaintAnimationClock.STOPPED_CLOCK
        var hasTimeVaryingStroke = false
        for ((_, finishedStroke) in finishedStrokes) {
            if (
                shouldPollClock &&
                    !hasTimeVaryingStroke &&
                    renderer.changesWithTime(finishedStroke.stroke)
            ) {
                hasTimeVaryingStroke = true
            }
            // Copies finishedStroke.strokeToViewTransform and applies any world-to-view transform
            // change
            // since the shape started.
            finishedStroke.fillStrokeToViewTransform(
                worldToViewTransform,
                scratchStrokeToViewTransform,
            )
            canvas.withMatrix(scratchStrokeToViewTransform) {
                renderer.draw(
                    canvas = canvas,
                    shape = finishedStroke.stroke,
                    strokeToScreenTransform = scratchStrokeToViewTransform,
                    animatorClockStateMillis = animatorClockStateMillis,
                )
            }
        }
        // `StrokePaintAnimator` invalidates on advancing frames via `animationListener`, and
        // `STOPPED_CLOCK` never advances. For other `StrokePaintAnimationClock` implementations
        // (such
        // as Compose's delegating clock), schedule the next animation frame while holding
        // time-varying
        // shapes.
        if (hasTimeVaryingStroke) {
            postInvalidateOnAnimation()
        }
    }
}
