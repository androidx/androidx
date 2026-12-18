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

package androidx.ink.authoring

import android.content.Context
import android.graphics.Matrix
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.annotation.AttrRes
import androidx.annotation.RestrictTo
import androidx.annotation.UiThread
import androidx.annotation.VisibleForTesting
import androidx.ink.authoring.latency.LatencyDataCallback
import androidx.ink.brush.Brush
import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.ink.brush.TextureBitmapStore
import androidx.ink.nativeloader.InkInternalOnlyApi
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import androidx.ink.strokes.StrokeInputBatch
import androidx.ink.strokes.StrokePaintAnimationClock
import androidx.test.espresso.idling.CountingIdlingResource
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Displays in-progress ink strokes as [MotionEvent] user inputs are provided to it.
 *
 * For a Jetpack Compose equivalent which also provides a default input handler, see
 * [androidx.ink.authoring.compose.InProgressStrokes] instead.
 *
 * The visual styles of strokes are highly customizable by passing the appropriate [Brush] to
 * [startStroke], but if that declarative style specification is not rich enough and instead some
 * more detailed programmatic logic is necessary, consider using [InProgressShapesView] instead.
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
 */
@OptIn(
    InkInternalOnlyApi::class,
    ExperimentalInkAnimationApi::class,
    ExperimentalInkLatencyDataApi::class,
)
@UiThread
public class InProgressStrokesView
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null, @AttrRes defStyleAttr: Int = 0) :
    FrameLayout(context, attrs, defStyleAttr) {

    private val inProgressShapesView =
        InProgressShapesView<Brush, InkInProgressShape, Stroke>(context)

    private val shapesCompletedListener =
        object : InProgressShapesCompletedListener<Stroke> {
            override fun onShapesCompleted(shapes: Map<InProgressStrokeId, Stroke>) {
                for (listener in finishedStrokesListeners) {
                    listener.onStrokesFinished(shapes)
                }
            }
        }

    init {
        inProgressShapesView.customShapeWorkflowFactory = {
            InkShapeWorkflow(
                strokePaintAnimationClock = inProgressShapesView.getStrokePaintAnimationClock(),
                textureBitmapStore = textureBitmapStore,
            )
        }
        inProgressShapesView.addCompletedShapesListener(shapesCompletedListener)
    }

    /**
     * Set a minimum delay from when the user finishes a stroke until rendering is handed off to the
     * client's dry layer via [InProgressStrokesFinishedListener.onStrokesFinished]. This value
     * would ideally be long enough that quick subsequent strokes - such as for fast handwriting -
     * are processed and later handed off as one group, but short enough that the handoff can take
     * place during short, natural pauses in handwriting.
     *
     * If handoff is ever needed as soon as safely possible, call [requestHandoff].
     */
    internal var handoffDebounceTimeMs: Long by inProgressShapesView::handoffDebounceTimeMs

    /**
     * [TextureBitmapStore] used to create the
     * [androidx.ink.rendering.android.canvas.CanvasStrokeRenderer].
     *
     * By default, this is a no-op implementation that does not load any brush textures. The factory
     * functions are called when the renderer is initialized, so if this will be changed to
     * something that does load and store texture images, it must be set before the first call to
     * [startStroke] or [eagerInit].
     */
    public var textureBitmapStore: TextureBitmapStore = TextureBitmapStore { null }
        set(value) {
            check(inProgressShapesView.customShapeWorkflow == null) {
                "Cannot set textureBitmapStore after initialization."
            }
            field = value
        }

    /**
     * Denote an area of this [InProgressStrokesView] where no ink should be visible. A value of
     * `null` indicates that strokes will be visible anywhere they are drawn. This is useful for UI
     * elements that float on top of (in Z order) the drawing surface - without this, a user would
     * be able to draw in-progress ("wet") strokes on top of those UI elements, but then when the
     * stroke is finished, it will appear as a dry stroke underneath of the UI element. If this mask
     * is set to the shape and position of the floating UI element, then the ink will never be
     * rendered in that area, making it appear as if it's being drawn underneath the UI element.
     *
     * This technique is most convincing when the UI element is opaque. Often there are parts of the
     * UI element that are translucent, such as drop shadows, or anti-aliasing along the edges. The
     * result will look a little different between wet and dry strokes for those cases, but it can
     * be a worthwhile tradeoff compared to the alternative of drawing wet strokes on top of that UI
     * element.
     *
     * Note that this property does not affect the contents of the strokes at all, nor how they
     * appear when drawn in a separate [android.view.View] after
     * [InProgressStrokesFinishedListener.onStrokesFinished] is called - just how the strokes appear
     * when they are still in progress in this view.
     */
    public var maskPath: Path? by inProgressShapesView::maskPath

    /**
     * The invertible transform matrix to convert [MotionEvent] coordinates, as passed to
     * [startStroke], [addToStroke], and [finishStroke], into coordinates of this
     * [InProgressStrokesView] for rendering. Defaults to the identity matrix, for the recommended
     * case where [InProgressStrokesView] exactly overlays the [android.view.View] that has the
     * touch listener from which [MotionEvent] instances are being forwarded.
     *
     * The getter returns a defensive copy of the current matrix.
     *
     * @throws IllegalArgumentException if set to a non-invertible [Matrix].
     */
    public var motionEventToViewTransform: Matrix by
        inProgressShapesView::motionEventToViewTransform

    /**
     * Returns a defensive copy of the invertible transform matrix that converts coordinates in this
     * [InProgressStrokesView] into the client app's "world" coordinate space.
     *
     * Defaults to the identity matrix.
     *
     * See [setViewToWorldTransform].
     */
    @ExperimentalInkViewTransformApi
    public fun getViewToWorldTransform(): Matrix = inProgressShapesView.getViewToWorldTransform()

    /**
     * Sets an invertible transform matrix that converts coordinates in this [InProgressStrokesView]
     * into the client app's "world" coordinate space, transforming the rendered contents of this
     * view — both in-progress ("wet") strokes and finished strokes still awaiting removal via
     * [removeFinishedStrokes] — as it changes.
     *
     * Keep this synchronized with the inverse of the app's current world-to-view camera transform
     * so panning, zooming, or rotating the canvas moves wet and pending finished strokes in
     * lockstep with the dry layer. When calling [startStroke], pass the matching
     * `motionEventToWorldTransform` (typically `getViewToWorldTransform()` composed after
     * [motionEventToViewTransform]).
     *
     * Note that per-stroke properties derived when a stroke starts, such as `strokeUnitLengthCm`,
     * are not updated if this transform changes while a stroke is still being built, which may
     * affect certain brush effects (for example, during large zoom changes). Because of this, this
     * API may be best used after [finishStroke] has been called for every active stroke, even if
     * [InProgressStrokesFinishedListener.onStrokesFinished] has not been called yet.
     *
     * Defaults to the identity matrix. See [getViewToWorldTransform].
     *
     * @param value The invertible transform matrix converting coordinates in this
     *   [InProgressStrokesView] into the client app's "world" coordinate space.
     * @throws IllegalArgumentException if [value] is not invertible.
     */
    @ExperimentalInkViewTransformApi
    public fun setViewToWorldTransform(value: Matrix) {
        inProgressShapesView.setViewToWorldTransform(value)
    }

    /**
     * Allows a test to easily wait until all in-progress strokes are completed and handed off.
     * There is no reason to set this in non-test code.
     */
    @VisibleForTesting
    public var inProgressStrokeCounter: CountingIdlingResource? by
        inProgressShapesView::inProgressShapeCounter

    @VisibleForTesting
    internal var countDownWhenFlushInProgressTestLatch: CountDownLatch? by
        inProgressShapesView::countDownWhenFlushInProgressTestLatch

    @VisibleForTesting
    internal var awaitAfterStartOfHandoffTestLatch: CountDownLatch? by
        inProgressShapesView::awaitAfterStartOfHandoffTestLatch

    // TODO(b/512471476): Simplify these functions to a `public var` when it's no longer
    //   experimental.
    /**
     * Returns the [StrokePaintAnimationClock] that drives paint animations for strokes in this
     * view.
     *
     * Defaults to [StrokePaintAnimationClock.STOPPED_CLOCK].
     *
     * See [setStrokePaintAnimationClock].
     */
    @ExperimentalInkAnimationApi
    public fun getStrokePaintAnimationClock(): StrokePaintAnimationClock =
        inProgressShapesView.getStrokePaintAnimationClock()

    /**
     * Sets the [StrokePaintAnimationClock] that drives paint animations for strokes in this view.
     *
     * By default, this view uses [StrokePaintAnimationClock.STOPPED_CLOCK], so animated paint
     * textures do not advance while this view renders strokes. To keep animations synchronized
     * across handoff, pass the same [StrokePaintAnimationClock] (for example, a
     * [androidx.ink.rendering.android.view.StrokePaintAnimator]) to your dry-stroke renderer (for
     * example, [androidx.ink.rendering.android.view.ViewStrokeRenderer]), or pass its
     * [StrokePaintAnimationClock.getClockStateMillis] value to
     * [androidx.ink.rendering.android.canvas.CanvasStrokeRenderer.draw].
     *
     * Call this before the first call to [startStroke] or [eagerInit].
     *
     * @param strokePaintAnimationClock clock providing the animation state for animated brush
     *   paints
     * @throws IllegalStateException if this view has already initialized via [startStroke] or
     *   [eagerInit]
     */
    @ExperimentalInkAnimationApi
    public fun setStrokePaintAnimationClock(strokePaintAnimationClock: StrokePaintAnimationClock) {
        inProgressShapesView.setStrokePaintAnimationClock(strokePaintAnimationClock)
    }

    /**
     * An optional callback for reporting latency of the processing of input events for in-progress
     * strokes. Clients may implement the [LatencyDataCallback] interface and set this field to
     * receive latency measurements.
     *
     * Notes for clients: Do not hold references to the [androidx.ink.authoring.latency.LatencyData]
     * passed into this callback. After this callback returns, the instance will immediately become
     * invalid: it will be deleted or recycled. Also, to avoid stalling the UI thread, implementers
     * should minimize the amount of computation in this callback, and should also avoid allocations
     * (since allocation may trigger the garbage collector).
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // FutureJetpackApi
    @ExperimentalInkLatencyDataApi
    public fun getLatencyDataCallback(): LatencyDataCallback? =
        inProgressShapesView.getLatencyDataCallback()

    /**
     * Sets the callback for reporting latency of the processing of input events for in-progress
     * strokes.
     *
     * See [getLatencyDataCallback]
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // FutureJetpackApi
    @ExperimentalInkLatencyDataApi
    public fun setLatencyDataCallback(value: LatencyDataCallback?) {
        inProgressShapesView.setLatencyDataCallback(value)
    }

    private val finishedStrokesListeners = mutableSetOf<InProgressStrokesFinishedListener>()

    /**
     * Add a listener to be notified when strokes are finished. These strokes will continue to be
     * rendered within this view until [removeFinishedStrokes] is called. All of the strokes that
     * have been delivered to listeners but have not yet been removed with [removeFinishedStrokes]
     * are available through [getFinishedStrokes].
     */
    public fun addFinishedStrokesListener(listener: InProgressStrokesFinishedListener) {
        finishedStrokesListeners.add(listener)
    }

    /** Removes a listener that had previously been added with [addFinishedStrokesListener]. */
    public fun removeFinishedStrokesListener(listener: InProgressStrokesFinishedListener) {
        finishedStrokesListeners.remove(listener)
    }

    /** Removes all listeners that had previously been added with [addFinishedStrokesListener]. */
    public fun clearFinishedStrokesListeners() {
        finishedStrokesListeners.clear()
    }

    /**
     * Eagerly initialize rather than waiting for the first stroke to be drawn. Since initialization
     * can be somewhat heavyweight, doing this as soon as it's likely for the user to start drawing
     * can prevent initialization from introducing latency to the first stroke.
     */
    public fun eagerInit() {
        inProgressShapesView.eagerInit()
    }

    /**
     * Start building a stroke using a particular pointer within a [MotionEvent]. This would
     * typically be followed by many calls to [addToStroke], and the sequence would end with a call
     * to either [finishStroke] or [cancelStroke].
     *
     * In most circumstances, prefer to use this function over [startStroke] that accepts a
     * [StrokeInput]. Using this function to start a stroke must only be followed by the
     * [MotionEvent] variants of [addToStroke] and [finishStroke] for the same stroke.
     *
     * For optimum performance, it is strongly recommended to call
     * [android.view.View.requestUnbufferedDispatch] using [event] and the [android.view.View] that
     * generated [event] alongside calling this function. When requested this way, unbuffered
     * dispatch mode will automatically end when the gesture is complete.
     *
     * @param event The first [MotionEvent] as part of a Stroke's input data, typically one with a
     *   [MotionEvent.getActionMasked] value of [MotionEvent.ACTION_DOWN] or
     *   [MotionEvent.ACTION_POINTER_DOWN], but not restricted to those action types.
     * @param pointerId The identifier of the pointer within [event] to be used for inking, as
     *   determined by [MotionEvent.getPointerId] and used as an input to
     *   [MotionEvent.findPointerIndex]. Note that this is the ID of the pointer, not its index.
     * @param brush Brush specification for the stroke being started. Note that the overall scaling
     *   factor of [motionEventToWorldTransform] and [strokeToWorldTransform] combined should be
     *   related to the value of [Brush.epsilon] - in general, the larger the combined
     *   `motionEventToStrokeTransform` scaling factor is, the smaller on screen the stroke units
     *   are, so [Brush.epsilon] should be a larger quantity of stroke units to maintain a similar
     *   screen size.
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
     *   val motionEventToWorldTransform = Matrix(inProgressStrokesView.motionEventToViewTransform).apply {
     *     postConcat(inProgressStrokesView.getViewToWorldTransform())
     *   }
     *   ```
     *
     * @param strokeToWorldTransform Allows an object-specific (stroke-specific) coordinate space to
     *   be defined in relation to the caller's "world" coordinate space. This defaults to the
     *   identity matrix, which is typical for many use cases at the time of stroke construction. In
     *   typical use cases, stroke coordinates and world coordinates may start to differ from one
     *   another after stroke creation as a particular stroke is manipulated within the world, e.g.
     *   it may be moved, scaled, or rotated relative to other content within an app's document.
     *   This matrix must be invertible.
     * @return The [InProgressStrokeId] of the stroke being built, later used to identify which
     *   stroke is being updated with [addToStroke] or ended with [finishStroke] or [cancelStroke].
     *   Callers that assume strokes map one-to-one with pointers in a gesture (as is typical) can
     *   skip storing this return value and use the overrides of [addToStroke], [finishStroke], and
     *   [cancelStroke] that just take a [MotionEvent] and a [pointerId].
     * @throws IllegalArgumentException if [motionEventToWorldTransform] or [strokeToWorldTransform]
     *   is not invertible.
     */
    @JvmOverloads
    public fun startStroke(
        event: MotionEvent,
        pointerId: Int,
        brush: Brush,
        motionEventToWorldTransform: Matrix = IDENTITY_MATRIX,
        strokeToWorldTransform: Matrix = IDENTITY_MATRIX,
    ): InProgressStrokeId =
        inProgressShapesView.startShape(
            event,
            pointerId,
            brush,
            motionEventToWorldTransform,
            strokeToWorldTransform,
        )

    /**
     * Start building a stroke with the provided [input]. This would typically be followed by many
     * calls to [addToStroke], and the sequence would end with a call to either [finishStroke] or
     * [cancelStroke].
     *
     * In most circumstances, the [startStroke] overload that accepts a [MotionEvent] is more
     * convenient. However, this overload using a [StrokeInput] is available for cases where the
     * input data may not come directly from a [MotionEvent], such as receiving events over a
     * network connection. Using this function to start a stroke can only be followed by the
     * [StrokeInput] variants of [addToStroke] and [finishStroke] for the same stroke.
     *
     * If there is a way to request unbuffered dispatch from the source of the input data used here,
     * equivalent to [android.view.View.requestUnbufferedDispatch] for unbuffered [MotionEvent]
     * data, then be sure to request it for optimal performance.
     *
     * @param input The first [StrokeInput] in a stroke. Its [StrokeInput.elapsedTimeMillis] is
     *   usually `0`, though a non-zero value is allowed when the stroke's elapsed-time zero point
     *   lies earlier than this input.
     * @param brush Brush specification for the stroke being started. Note that if stroke coordinate
     *   units (the [StrokeInput.x] and [StrokeInput.y] fields of [input]) are scaled to be very
     *   different in size than screen pixels, then it is recommended to update the value of
     *   [Brush.epsilon] to reflect that.
     * @param strokeToViewTransform The [Matrix] that converts stroke coordinates as provided in
     *   [input] into the coordinate space of this [InProgressStrokesView] for rendering.
     * @return The [InProgressStrokeId] of the stroke being built, later used to identify which
     *   stroke is being updated with [addToStroke] or ended with [finishStroke] or [cancelStroke].
     */
    @JvmOverloads
    public fun startStroke(
        input: StrokeInput,
        brush: Brush,
        strokeToViewTransform: Matrix = IDENTITY_MATRIX,
    ): InProgressStrokeId = inProgressShapesView.startShape(input, brush, strokeToViewTransform)

    /**
     * Add input data, from a particular pointer within a [MotionEvent], to an existing stroke. The
     * stroke must have been started with an overload of [startStroke] that accepts a [MotionEvent].
     *
     * @param event The next [MotionEvent] as part of a stroke's input data, typically one with
     *   [MotionEvent.getActionMasked] of [MotionEvent.ACTION_MOVE].
     * @param pointerId The identifier of the pointer within [event] to be used for inking, as
     *   determined by [MotionEvent.getPointerId] and used as an input to
     *   [MotionEvent.findPointerIndex]. Note that this is the ID of the pointer, not its index.
     * @param strokeId The [InProgressStrokeId] of the stroke to be built upon.
     * @param prediction Predicted [MotionEvent] containing predicted inputs between [event] and the
     *   time of the next frame. This value typically comes from
     *   [androidx.input.motionprediction.MotionEventPredictor.predict]. It is technically optional,
     *   but it is strongly recommended to achieve the best performance.
     */
    @JvmOverloads
    public fun addToStroke(
        event: MotionEvent,
        pointerId: Int,
        strokeId: InProgressStrokeId,
        prediction: MotionEvent? = null,
    ) {
        inProgressShapesView.addToShape(event, pointerId, strokeId, prediction)
    }

    /**
     * Add [event] data for [pointerId] to the corresponding in-progress stroke, if present. The
     * stroke must have been started with an overload of [startStroke] that accepts a [MotionEvent].
     *
     * @param event the next [MotionEvent] as part of a Stroke's input data, typically an
     *   ACTION_MOVE.
     * @param pointerId The identifier of the relevant pointer within [event], as determined by
     *   [MotionEvent.getPointerId] and used as an input to [MotionEvent.findPointerIndex]. Note
     *   that this is the ID of the pointer, not its index. If [pointerId] does not correspond to an
     *   in-progress stroke, this call is ignored and `false` is returned.
     * @param prediction optional predicted [MotionEvent] containing predicted inputs between event
     *   and the time of the next frame, as generated by
     *   [androidx.input.motionprediction.MotionEventPredictor.predict].
     * @return Whether the pointer corresponds to an in-progress stroke.
     */
    @JvmOverloads
    public fun addToStroke(
        event: MotionEvent,
        pointerId: Int,
        prediction: MotionEvent? = null,
    ): Boolean = inProgressShapesView.addToShape(event, pointerId, prediction)

    /**
     * Add input data from a [StrokeInputBatch] to an existing stroke. The stroke must have been
     * started with an overload of [startStroke] that accepts a [StrokeInput].
     *
     * @param inputs The next [StrokeInputBatch] to be added to the stroke.
     * @param strokeId The [InProgressStrokeId] of the stroke to be built upon.
     * @param prediction Predicted [StrokeInputBatch] containing predicted inputs between [inputs]
     *   and the time of the next frame. This can technically be empty, but it is strongly
     *   recommended for it to be non-empty to achieve the best performance.
     */
    @JvmOverloads
    public fun addToStroke(
        inputs: StrokeInputBatch,
        strokeId: InProgressStrokeId,
        prediction: StrokeInputBatch = ImmutableStrokeInputBatch.EMPTY,
    ) {
        inProgressShapesView.addToShape(inputs, strokeId, prediction)
    }

    /**
     * Complete the building of a stroke, with the last input data coming from a particular pointer
     * of a [MotionEvent]. The stroke must have been started with an overload of [startStroke] that
     * accepts a [MotionEvent].
     *
     * When the stroke no longer needs to be rendered by this [InProgressStrokesView] and can
     * instead be rendered anywhere in the [android.view.View] hierarchy using
     * [androidx.ink.rendering.android.canvas.CanvasStrokeRenderer], the resulting [Stroke] object
     * will be passed to the [InProgressStrokesFinishedListener] instances registered with this
     * [InProgressStrokesView] using [addFinishedStrokesListener].
     *
     * Does nothing if a stroke with the given [strokeId] is not in progress.
     *
     * @param event The last [MotionEvent] as part of a stroke's input data, typically one with
     *   [MotionEvent.getActionMasked] of [MotionEvent.ACTION_UP] or
     *   [MotionEvent.ACTION_POINTER_UP], but can also be other actions.
     * @param pointerId The identifier of the pointer within [event] to be used for inking, as
     *   determined by [MotionEvent.getPointerId] and used as an input to
     *   [MotionEvent.findPointerIndex]. Note that this is the ID of the pointer, not its index.
     * @param strokeId The [InProgressStrokeId] of the stroke to be finished.
     */
    public fun finishStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) {
        inProgressShapesView.finishShape(event, pointerId, strokeId)
    }

    /**
     * Finish the corresponding in-progress stroke with [event] data for [pointerId], if present.
     * The stroke must have been started with an overload of [startStroke] that accepts a
     * [MotionEvent].
     *
     * @param event the last [MotionEvent] as part of a stroke, typically an ACTION_UP.
     * @param pointerId the id of the relevant pointer in the [event]. If [pointerId] does not
     *   correspond to an in-progress stroke, this call is ignored.
     * @return Whether the pointer corresponded to an in-progress stroke.
     */
    public fun finishStroke(event: MotionEvent, pointerId: Int): Boolean =
        inProgressShapesView.finishShape(event, pointerId)

    /**
     * Complete the building of a stroke, with the last input data coming from a [StrokeInput]. The
     * stroke must have been started with an overload of [startStroke] that accepts a [StrokeInput].
     *
     * @param input The last [StrokeInput] in the stroke.
     * @param strokeId The [InProgressStrokeId] of the stroke to be finished.
     */
    public fun finishStroke(input: StrokeInput, strokeId: InProgressStrokeId) {
        inProgressShapesView.finishShape(input, strokeId)
    }

    /**
     * Cancel the building of a stroke. It will no longer be visible within this
     * [InProgressStrokesView], and no completed [Stroke] object will come through
     * [InProgressStrokesFinishedListener].
     *
     * This is typically done for one of three reasons:
     * 1. A [MotionEvent] with [MotionEvent.getActionMasked] of [MotionEvent.ACTION_CANCEL]. This
     *    tends to be when an entire gesture has been canceled, for example when a parent
     *    [android.view.View] uses [android.view.ViewGroup.onInterceptTouchEvent] to intercept and
     *    handle the gesture itself.
     * 2. A [MotionEvent] with [MotionEvent.getFlags] containing [MotionEvent.FLAG_CANCELED]. This
     *    tends to be when the system has detected an unintentional touch, such as from the user
     *    resting their palm on the screen while writing or drawing, after some events from that
     *    unintentional pointer have already been delivered.
     * 3. An app's business logic reinterprets a gesture previously used for inking as something
     *    else, and the earlier inking may be seen as unintentional. For example, an app that uses
     *    single-pointer gestures for inking and dual-pointer gestures for pan/zoom/rotate will
     *    start inking when the first pointer goes down, but when the second pointer goes down it
     *    may want to cancel the stroke from the first pointer rather than leave the small ink marks
     *    on the screen.
     *
     * Does nothing if a stroke with the given [strokeId] is not in progress.
     *
     * @param strokeId The [InProgressStrokeId] of the stroke to be canceled.
     * @param event The [MotionEvent] that led to this cancellation, if applicable.
     */
    @JvmOverloads
    public fun cancelStroke(strokeId: InProgressStrokeId, event: MotionEvent? = null) {
        inProgressShapesView.cancelShape(strokeId, event)
    }

    /**
     * Cancel the corresponding in-progress stroke with [event] data for [pointerId], if present.
     * The stroke must have been started with an overload of [startStroke] that accepts a
     * [MotionEvent].
     *
     * @param event The [MotionEvent] that led to this cancellation, typically an ACTION_CANCEL.
     * @param pointerId the id of the relevant pointer in the [event].
     * @return Whether the pointer corresponded to an in-progress stroke.
     */
    public fun cancelStroke(event: MotionEvent, pointerId: Int): Boolean =
        inProgressShapesView.cancelShape(event, pointerId)

    /** Cancel all in-progress strokes. */
    public fun cancelUnfinishedStrokes() {
        inProgressShapesView.cancelUnfinishedShapes()
    }

    /** Cancel all in-progress strokes for the specified device ID. */
    public fun cancelUnfinishedStrokes(deviceId: Int) {
        inProgressShapesView.cancelUnfinishedShapes(deviceId)
    }

    /** Returns true if there are any in-progress strokes. */
    public fun hasUnfinishedStrokes(): Boolean = inProgressShapesView.hasUnfinishedShapes()

    /** Returns true if there are any in-progress strokes for the specified device ID. */
    public fun hasUnfinishedStrokes(deviceId: Int): Boolean =
        inProgressShapesView.hasUnfinishedShapes(deviceId)

    /**
     * Request that handoff debouncing be temporarily ignored to hand off rendering to the client's
     * dry layer via [InProgressStrokesFinishedListener.onStrokesFinished]. This will be done as
     * soon as safely possible, still at a time when a rendering flicker can be avoided. Afterwards,
     * handoff debouncing will resume as normal.
     *
     * This API is experimental for now, as one approach to address start-of-stroke latency for fast
     * subsequent strokes.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // FutureJetpackApi
    @ExperimentalInkHandoffApi
    public fun requestHandoff() {
        inProgressShapesView.requestHandoff()
    }

    internal fun canSynchronouslyWaitForFlush(): Boolean =
        inProgressShapesView.canSynchronouslyWaitForFlush()

    @VisibleForTesting
    @UiThread
    internal fun executeOnRenderThread(runnable: Runnable) {
        inProgressShapesView.executeOnRenderThread(runnable)
    }

    /**
     * Make a best effort to end all currently in progress strokes, which will include a callback to
     * [InProgressStrokesFinishedListener.onStrokesFinished] during this function's execution if
     * there are any strokes to hand off and it is possible for the implementation to complete that
     * within the provided timeout while waiting on the UI thread. In normal operation, prefer to
     * call [finishStroke] or [cancelStroke] for each of your in progress strokes and wait for the
     * callback to [InProgressStrokesFinishedListener.onStrokesFinished]. This function is for
     * situations where an immediate shutdown is necessary, such as [android.app.Activity.onPause].
     * This must be called on the UI thread, and will block it for up to [timeout] [timeoutUnit]s.
     * Note that if this is called when the app is still visible on screen, then the visual behavior
     * is undefined - the stroke content may flicker.
     *
     * @param cancelAllInProgress If `true`, treat any unfinished strokes as if you called
     *   [cancelStroke] with their [InProgressStrokeId], so they will not be visible and not
     *   included in the return value of [getFinishedStrokes]. If `false`, treat unfinished strokes
     *   as if you called [finishStroke] with their [InProgressStrokeId], which will keep them
     *   visible and included in the return value of [getFinishedStrokes].
     * @param timeout The maximum time that will be spent waiting before returning. If this is not
     *   positive, then this will not wait at all.
     * @param timeoutUnit The [TimeUnit] for [timeout].
     * @return Whether the flush completed. Flushing is best effort, and finishing in-progress
     *   shapes synchronously is not supported for all Android versions, so this is not guaranteed
     *   to return `true`. Note that all strokes will be canceled or finished regardless of the
     *   return value.
     */
    @ExperimentalInkHandoffApi
    @JvmOverloads
    public fun flush(
        timeout: Long,
        timeoutUnit: TimeUnit,
        cancelAllInProgress: Boolean = false,
    ): Boolean = inProgressShapesView.flush(timeout, timeoutUnit, cancelAllInProgress)

    /**
     * For testing only. Wait up to [timeout] ([timeoutUnit]) until the queued actions have all been
     * processed. This must be called on the UI thread, and blocks it to run synchronously. This is
     * useful for tests to know that certain events have been processed, to be able to assert that a
     * screenshot will look a certain way, or that certain callbacks should be scheduled/delivered.
     * Do not call this from production code.
     *
     * In some ways this is similar to [flush], which is intended for production use in certain
     * circumstances.
     *
     * @param timeout The maximum time that will be spent waiting before returning. If this is not
     *   positive, then this will not wait at all.
     * @param timeoutUnit The [TimeUnit] for [timeout].
     */
    @ExperimentalInkHandoffApi
    @VisibleForTesting
    public fun sync(timeout: Long, timeoutUnit: TimeUnit) {
        inProgressShapesView.sync(timeout, timeoutUnit)
    }

    /**
     * Returns all the finished strokes that are still being rendered by this view, with map
     * iteration order in the z-order that the strokes are being rendered, from back to front. This
     * is the same order that strokes were started with [startStroke]. The IDs of these strokes
     * should be passed to [removeFinishedStrokes] when they are handed off to another view.
     */
    public fun getFinishedStrokes(): Map<InProgressStrokeId, Stroke> =
        inProgressShapesView.getCompletedShapes()

    /**
     * Stop this view from rendering the strokes with the given IDs.
     *
     * This should be called in the same UI thread run loop (HWUI frame) as when the strokes start
     * being rendered elsewhere in the view hierarchy. This means they are saved in a location where
     * they will be picked up in a view's next call to [onDraw], and that view's [invalidate] method
     * has been called. If these two operations are not done within the same UI thread run loop
     * (usually side by side - see example below), then there will be brief rendering errors -
     * either a visual gap where the stroke is not drawn during a frame, or a double draw where the
     * stroke is drawn twice and translucent strokes appear more opaque than they should.
     */
    public fun removeFinishedStrokes(strokeIds: Set<InProgressStrokeId>) {
        inProgressShapesView.removeCompletedShapes(strokeIds)
    }

    protected override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        addView(inProgressShapesView)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeView(inProgressShapesView)
    }

    private companion object {
        val IDENTITY_MATRIX = Matrix()
    }
}
