/*
 * Copyright 2020 The Android Open Source Project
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

@file:OptIn(InternalAnimationApi::class)

package androidx.compose.animation.core

import androidx.annotation.FloatRange
import androidx.annotation.RestrictTo
import androidx.collection.MutableObjectList
import androidx.compose.animation.core.internal.JvmDefaultWithCompatibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastFold
import androidx.compose.ui.util.fastForEach
import kotlin.concurrent.Volatile
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.jvm.JvmName
import kotlin.math.max
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * This sets up a [Transition], and updates it with the target provided by [targetState]. When
 * [targetState] changes, [Transition] will run all of its child animations towards their target
 * values specified for the new [targetState]. Child animations can be dynamically added using
 * [Transition.animateFloat], [animateColor][ androidx.compose.animation.animateColor],
 * [Transition.animateValue], etc.
 *
 * [label] is used to differentiate different transitions in Android Studio.
 *
 * __Note__: There is another [rememberTransition] overload that accepts a [MutableTransitionState].
 * The difference between the two is that the [MutableTransitionState] variant: 1) supports a
 * different initial state than target state (This would allow a transition to start as soon as it
 * enters composition.) 2) can be recreated to intentionally trigger a re-start of the transition.
 *
 * @sample androidx.compose.animation.core.samples.GestureAnimationSample
 * @return a [Transition] object, to which animations can be added.
 * @see Transition
 * @see Transition.animateFloat
 * @see Transition.animateValue
 */
@Composable
public fun <T> updateTransition(targetState: T, label: String? = null): Transition<T> {
    val transition = remember { TransitionInstance(targetState, label = label) }
    transition.animateTo(targetState)
    DisposableEffect(transition) {
        onDispose {
            // Clean up on the way out, to ensure the observers are not stuck in an in-between
            // state.
            transition.onDisposed()
        }
    }
    return transition
}

/**
 * A [TransitionState] that supports a deferred phase before the automatic transition begins.
 *
 * This state is designed for scenarios where a transition should be held in an intermediate,
 * manually-controlled state (e.g., during a predictive back gesture) before proceeding to its final
 * target.
 *
 * While in the deferred phase (initiated by [defer]), the transition holds the new target as a
 * [pendingTargetState]. The actual [targetState] remains unchanged, keeping the transition in its
 * current visual state. Once [animateTo] is called, the [pendingTargetState] is cleared and the
 * transition proceeds to the new [targetState], triggering its automatic animations.
 *
 * @param initialState The initial state of the transition.
 * @sample androidx.compose.animation.core.samples.DeferredTransitionSample
 */
public class DeferredTransitionState<S>(initialState: S) : TransitionState<S>() {
    override var currentState: S by mutableStateOf(initialState)

    override var targetState: S by mutableStateOf(initialState)

    /**
     * The target state that the transition will eventually animate to once the deferred phase ends.
     *
     * This value is set when [defer] is called and cleared when [animateTo] is called, at which
     * point [targetState] will be updated to the new state.
     */
    public var pendingTargetState: S? by mutableStateOf(null)
        internal set

    /**
     * Updates the [pendingTargetState] and initiates the deferred phase.
     *
     * During this phase, the transition's [targetState] remains unchanged, keeping the transition
     * in its current visual state. However, the new target is exposed via [pendingTargetState],
     * signaling to transition-aware components that a state change is pending. They can then use
     * this information to perform early setup or apply custom logic for the pending state before
     * the automatic transition is eventually started via [animateTo].
     *
     * If [defer] is called while an animation is already in progress (i.e., [currentState] !=
     * [targetState]), the animation will continue toward its current [targetState] while
     * [pendingTargetState] is set. This allows components to respond to the pending state early,
     * potentially concurrently with the ongoing animation.
     *
     * @param targetState The state the transition should eventually animate to.
     */
    public fun defer(targetState: S) {
        if (this.targetState == targetState) {
            pendingTargetState = null
        } else {
            pendingTargetState = targetState
        }
    }

    /**
     * Clears the [pendingTargetState] and updates the [targetState] to the provided [targetState],
     * ending the deferred phase and starting the automatic transition animation.
     *
     * Note: The [targetState] provided here does not need to match the previous
     * [pendingTargetState]. If a different state is provided, the transition will animate directly
     * to this new state, bypassing the previously deferred target.
     *
     * @param targetState The final target state for the transition.
     */
    public fun animateTo(targetState: S) {
        pendingTargetState = null
        this.targetState = targetState
    }

    override fun transitionConfigured(transition: Transition<S>) {}

    override fun transitionRemoved() {}
}

/**
 * A [Transition] that supports a deferred phase, created via [rememberDeferredTransition].
 *
 * [DeferredTransition] extends the standard [Transition] to allow manual manipulation of
 * transformation properties before the automatic transition begins. This is particularly useful for
 * coordinating multi-stage animations like predictive back gestures.
 */
@Stable
public class DeferredTransition<S>
internal constructor(transitionState: DeferredTransitionState<S>, label: String? = null) :
    Transition<S>(transitionState, null, label)

/**
 * Creates and remembers a [DeferredTransition] for a given [DeferredTransitionState].
 *
 * A [DeferredTransition] allows for a two-stage state update:
 * 1. **Deferred Phase:** Initiated by [DeferredTransitionState.defer]. The transition's
 *    `targetState` remains unchanged, while the new target is exposed via `pendingTargetState`.
 *    This allows higher-level components to implement custom behavior (e.g., manual gesture
 *    tracking) while the automatic transition is "held".
 * 2. **Automatic Phase:** Initiated by [DeferredTransitionState.animateTo]. The
 *    `pendingTargetState` is cleared and `targetState` is updated, starting the automatic
 *    transition animations.
 *
 * @param transitionState The [DeferredTransitionState] that manages the current and target states.
 * @param label An optional label for the transition to be displayed in Android Studio's Animation
 *   Preview.
 * @return A [DeferredTransition] that will update whenever [transitionState] changes.
 * @sample androidx.compose.animation.core.samples.DeferredTransitionSample
 */
@Composable
public fun <T> rememberDeferredTransition(
    transitionState: DeferredTransitionState<T>,
    label: String? = null,
): DeferredTransition<T> {
    return rememberTransition(transitionState as TransitionState<T>, label) as DeferredTransition<T>
}

internal const val AnimationDebugDurationScale = 1

/**
 * Use with [rememberTransition] to create a [Transition] that can be dynamically targeted with
 * [MutableTransitionState] or seekable with [SeekableTransitionState].
 */
public sealed class TransitionState<S> {
    /**
     * Current state of the transition. If there is an active transition, [currentState] and
     * [targetState] are different.
     */
    public abstract var currentState: S
        internal set

    /**
     * Target state of the transition. If this is the same as [currentState], no transition is
     * active.
     */
    public abstract var targetState: S
        internal set

    // Updated from Transition
    internal var isRunning: Boolean by mutableStateOf(false)

    internal abstract fun transitionConfigured(transition: Transition<S>)

    internal abstract fun transitionRemoved()
}

/**
 * This is used to prevent exhaustive `when` from limiting the use of [TransitionState] to only
 * [MutableState] and [SeekableTransitionState]. The developer must always have an `else`. It is
 * unlikely to be a concern, but this will alleviate any worries about expanding the subclasses of
 * [TransitionState].
 */
private class PreventExhaustiveWhenTransitionState : TransitionState<Any?>() {
    override var currentState: Any?
        get() = null
        set(_) {}

    override var targetState: Any?
        get() = null
        set(_) {}

    override fun transitionConfigured(transition: Transition<Any?>) {}

    override fun transitionRemoved() {}
}

/**
 * [MutableTransitionState] contains two fields: [currentState] and [targetState]. [currentState] is
 * initialized to the provided [initialState], and can only be mutated by a [Transition].
 * [targetState] is also initialized to [initialState]. It can be mutated to alter the course of a
 * transition animation that is created with the [MutableTransitionState] using
 * [rememberTransition]. Both [currentState] and [targetState] are backed by a [State] object.
 *
 * @sample androidx.compose.animation.core.samples.InitialStateSample
 * @see rememberTransition
 */
public class MutableTransitionState<S>(initialState: S) : TransitionState<S>() {
    /**
     * Current state of the transition. [currentState] is initialized to the initialState that the
     * [MutableTransitionState] is constructed with.
     *
     * It will be updated by the Transition that is created with this [MutableTransitionState] when
     * the transition arrives at a new state.
     */
    override var currentState: S by mutableStateOf(initialState)
        internal set

    /**
     * Target state of the transition. [targetState] is initialized to the initialState that the
     * [MutableTransitionState] is constructed with.
     *
     * It can be updated to a new state at any time. When that happens, the [Transition] that is
     * created with this [MutableTransitionState] will update its [Transition.targetState] to the
     * same and subsequently starts a transition animation to animate from the current values to the
     * new target.
     */
    override var targetState: S by mutableStateOf(initialState)
        public set

    /**
     * [isIdle] returns whether the transition has finished running. This will return false once the
     * [targetState] has been set to a different value than [currentState].
     *
     * @sample androidx.compose.animation.core.samples.TransitionStateIsIdleSample
     */
    public val isIdle: Boolean
        get() = (currentState == targetState) && !isRunning

    override fun transitionConfigured(transition: Transition<S>) {}

    override fun transitionRemoved() {}
}

/**
 * Lambda to call [SeekableTransitionState.onTotalDurationChanged] when the
 * [Transition.totalDurationNanos] has changed.
 */
private val SeekableTransitionStateTotalDurationChanged: (SeekableTransitionState<*>) -> Unit = {
    it.onTotalDurationChanged()
}

/**
 * A [TransitionState] that can manipulate the progress of the [Transition] by seeking with [seekTo]
 * or animating with [animateTo].
 *
 * A [SeekableTransitionState] can only be used with one [Transition] instance. Once assigned, it
 * cannot be reassigned to a different [Transition] instance.
 *
 * @sample androidx.compose.animation.core.samples.SeekingAnimationSample
 */
public class SeekableTransitionState<S>(initialState: S) : TransitionState<S>() {
    override var targetState: S by mutableStateOf(initialState)
        internal set

    override var currentState: S by mutableStateOf(initialState)
        internal set

    /**
     * The value of [targetState] that the composition knows about. Seeking cannot progress until
     * the composition's target state matches [targetState].
     */
    internal var composedTargetState = initialState

    /**
     * The Transition that this is associated with. SeekableTransitionState can only be used with
     * one Transition.
     */
    private var transition: Transition<S>? = null

    // Used for seekToFraction calculations to avoid allocation
    internal var totalDurationNanos = 0L

    private val recalculateTotalDurationNanos: () -> Unit = {
        totalDurationNanos = transition?.totalDurationNanos ?: 0L
    }

    internal var snapshotStateObserver: SnapshotStateObserver? = null
        set(value) {
            if (field != value) {
                field?.clear(this)
                field?.stop()
                field = value
                value?.start()
                observeTotalDuration()
            }
        }

    /**
     * The progress of the transition from [currentState] to [targetState] as a fraction of the
     * entire duration.
     *
     * If [targetState] and [currentState] are the same, [fraction] will be 0.
     */
    @get:FloatRange(from = 0.0, to = 1.0)
    public var fraction: Float by mutableFloatStateOf(0f)
        private set

    /** The continuation used when waiting for a composition. */
    internal var compositionContinuation: CancellableContinuation<S>? = null

    /**
     * Used to lock the [compositionContinuation] while modifying or checking its value. Also used
     * for locking the [composedTargetState].
     */
    internal val compositionContinuationMutex = Mutex()

    /** Used to prevent [snapTo], [seekTo], and [animateTo] from running simultaneously. */
    private val mutatorMutex = MutatorMutex()

    /**
     * When the animation is running, this contains the most recent frame time. When the animation
     * has stopped, this is [AnimationConstants.UnspecifiedTime].
     */
    private var lastFrameTimeNanos: Long = AnimationConstants.UnspecifiedTime

    /**
     * List of animation of initial values. The list should be empty when [seekTo], [snapTo], or
     * [animateTo] completes successfully.
     */
    private val initialValueAnimations = MutableObjectList<SeekingAnimationState>()

    /**
     * When [animateTo] is executing, this is non-null, providing the information being used to
     * animate its value. This will be null while seeking or after [snapTo].
     */
    private var currentAnimation: SeekingAnimationState? = null

    /** Lambda instance used for capturing the first frame of an animation. */
    private val firstFrameLambda: (Long) -> Unit = { frameTimeNanos ->
        lastFrameTimeNanos = frameTimeNanos
    }

    /**
     * Used in [animateOneFrameLambda], the duration scale must be set immediately prior to invoking
     * [withFrameNanos] with [animateOneFrameLambda].
     */
    private var durationScale: Float = 0f

    /**
     * True when the next animation frame is the first frame following
     * [waitForCompositionAfterTargetStateChange], so that main-thread time spent composing and
     * laying out the new target state does not advance the animation by multiple frames at once.
     */
    private var isFirstFrameAfterTargetStateComposition: Boolean = false

    /** Lambda instance used for animating a single frame within [withFrameNanos]. */
    private val animateOneFrameLambda: (Long) -> Unit = { frameTimeNanos ->
        val rawDelta =
            if (lastFrameTimeNanos == AnimationConstants.UnspecifiedTime) {
                0L
            } else {
                frameTimeNanos - lastFrameTimeNanos
            }
        val delta =
            if (isFirstFrameAfterTargetStateComposition) {
                isFirstFrameAfterTargetStateComposition = false
                rawDelta.coerceAtMost(MaxFirstFrameDeltaNanos)
            } else {
                rawDelta
            }
        lastFrameTimeNanos = frameTimeNanos
        val deltaPlayTimeNanos =
            if (durationScale <= 0f || durationScale.isNaN()) {
                0L
            } else {
                (delta / durationScale.toDouble()).roundToLong()
            }
        if (initialValueAnimations.isNotEmpty()) {
            initialValueAnimations.forEach { animation ->
                // updateInitialValues will set to false if the animation isn't
                // complete
                recalculateAnimationValue(animation, deltaPlayTimeNanos)
                animation.isComplete = true
            }
            transition?.updateInitialValues()
            initialValueAnimations.removeIf { it.isComplete }
        }
        val currentAnimation = currentAnimation
        if (currentAnimation != null) {
            currentAnimation.durationNanos = totalDurationNanos
            recalculateAnimationValue(currentAnimation, deltaPlayTimeNanos)
            fraction = currentAnimation.value
            if (currentAnimation.value == 1f) {
                this@SeekableTransitionState.currentAnimation = null // all done!
            }
            seekToFraction()
        }
    }

    /**
     * Stops all animations, including the initial value animations and sets the [fraction] to `1`.
     */
    private fun endAllAnimations() {
        transition?.clearInitialAnimations()
        initialValueAnimations.clear()
        val current = currentAnimation
        if (current != null) {
            currentAnimation = null
            fraction = 1f
            seekToFraction()
        }
    }

    /**
     * Starts the animation. It will advance both the currently-running animation and initial value
     * animations. If the previous animation was stopped ([seekTo] or [snapTo] or no previous
     * animation was running), then it will require one frame to capture the frame time before the
     * animation starts.
     */
    private suspend fun runAnimations() {
        if (initialValueAnimations.isEmpty() && currentAnimation == null) {
            // nothing to animate
            return
        }
        val durationScale = coroutineContext.durationScale
        if (durationScale <= 0f || durationScale.isNaN()) {
            endAllAnimations()
            lastFrameTimeNanos = AnimationConstants.UnspecifiedTime
            isFirstFrameAfterTargetStateComposition = false
            return
        }
        if (lastFrameTimeNanos == AnimationConstants.UnspecifiedTime) {
            // have to capture one frame to get the start time
            withFrameNanos(firstFrameLambda)
        }
        while (initialValueAnimations.isNotEmpty() || currentAnimation != null) {
            animateOneFrame()
        }
        lastFrameTimeNanos = AnimationConstants.UnspecifiedTime
        isFirstFrameAfterTargetStateComposition = false
    }

    /**
     * Does one frame of work. If there is no previous animation, then it will capture the
     * [lastFrameTimeNanos]. If there was a previous animation, it will advance by one frame.
     */
    private suspend fun doOneFrame() {
        if (lastFrameTimeNanos == AnimationConstants.UnspecifiedTime) {
            // have to capture one frame to get the start time
            withFrameNanos(firstFrameLambda)
        } else {
            animateOneFrame()
        }
    }

    /** Advances all animations by one frame. */
    private suspend fun animateOneFrame() {
        val durationScale = coroutineContext.durationScale
        if (durationScale <= 0f || durationScale.isNaN()) {
            endAllAnimations()
        } else {
            this@SeekableTransitionState.durationScale = durationScale
            if (lastFrameTimeNanos == AnimationConstants.UnspecifiedTime) {
                withFrameNanos(firstFrameLambda)
            } else {
                withFrameNanos(animateOneFrameLambda)
            }
        }
    }

    /**
     * Calculates the [SeekingAnimationState.value] based on the [deltaPlayTimeNanos]. It uses the
     * animation spec if one is provided, or the progress of the total duration if not. This method
     * does not account for duration scale.
     */
    private fun recalculateAnimationValue(
        animation: SeekingAnimationState,
        deltaPlayTimeNanos: Long,
    ) {
        val playTimeNanos = animation.progressNanos + deltaPlayTimeNanos
        animation.progressNanos = playTimeNanos
        val durationNanos = animation.animationSpecDuration
        if (durationNanos <= 0L || playTimeNanos >= durationNanos) {
            animation.value = 1f
        } else {
            val animationSpec = animation.animationSpec
            val newValue =
                if (animationSpec != null) {
                    animationSpec
                        .getValueFromNanos(
                            playTimeNanos,
                            animation.start,
                            Target1,
                            animation.initialVelocity ?: ZeroVelocity,
                        )[0]
                } else {
                    lerp(animation.start[0], 1f, playTimeNanos.toFloat() / durationNanos)
                }
            animation.value = if (newValue.isNaN()) 1f else newValue.coerceIn(0f, 1f)
        }
    }

    /**
     * Sets [currentState] and [targetState] to `targetState` and snaps all values to those at that
     * state. The transition will not have any animations running after running [snapTo].
     *
     * This can have a similar effect as [seekTo]. However, [seekTo] moves the [currentState] to the
     * former [targetState] and animates the initial values of the animations from the current
     * values to those at [currentState]. [seekTo] also allows the developer to move the state
     * between any fraction between [currentState] and [targetState], while [snapTo] moves all state
     * to [targetState] without any further seeking allowed.
     *
     * @sample androidx.compose.animation.core.samples.SnapToSample
     * @see animateTo
     */
    public suspend fun snapTo(targetState: S) {
        val transition = transition ?: return
        if (
            currentState == targetState && this@SeekableTransitionState.targetState == targetState
        ) {
            return // nothing to change
        }
        mutatorMutex.mutate {
            endAllAnimations()
            lastFrameTimeNanos = AnimationConstants.UnspecifiedTime
            isFirstFrameAfterTargetStateComposition = false
            fraction = 0f
            val fraction =
                when (targetState) {
                    currentState -> ResetAnimationSnapCurrent
                    this@SeekableTransitionState.targetState -> ResetAnimationSnapTarget
                    else -> ResetAnimationSnap
                }
            transition.updateTarget(targetState)
            transition.playTimeNanos = 0L
            this@SeekableTransitionState.targetState = targetState
            this@SeekableTransitionState.fraction = 0f
            currentState = targetState
            transition.resetAnimationFraction(fraction)
            if (fraction == ResetAnimationSnap) {
                // completely changed the value, so we have to wait for a composition to have
                // the correct animation values
                waitForCompositionAfterTargetStateChange()
            }
            transition.onTransitionEnd()
        }
    }

    /**
     * Starts seeking the transition to [targetState] with [fraction] used to indicate the progress
     * towards [targetState]. If the previous `targetState` was already [targetState] then [seekTo]
     * only stops any current animation towards that state and snaps the fraction to the new value.
     * Otherwise, the [currentState] is changed to the former `targetState` and `targetState` is
     * changed to [targetState] and an animation is started, moving the start values towards the
     * former `targetState`. This will return when the initial values have reached `currentState`
     * and the [fraction] has been reached.
     *
     * [snapTo] also allows the developer to change the state, but does not animate any values.
     * Instead, it instantly moves all values to those at the new [targetState].
     *
     * @sample androidx.compose.animation.core.samples.SeekToSample
     * @see animateTo
     */
    public suspend fun seekTo(
        @FloatRange(from = 0.0, to = 1.0) fraction: Float,
        targetState: S = this.targetState,
    ) {
        requirePrecondition(fraction in 0f..1f) {
            "Expecting fraction between 0 and 1. Got $fraction"
        }
        val transition = transition ?: return
        val oldTargetState = this@SeekableTransitionState.targetState
        mutatorMutex.mutate {
            coroutineScope {
                if (targetState != oldTargetState) {
                    moveAnimationToInitialState()
                } else {
                    currentAnimation = null
                    if (currentState == targetState) {
                        return@coroutineScope // Can't seek when current state is target state
                    }
                }
                if (targetState != oldTargetState) {
                    // Change the target _and_ the fraction
                    transition.updateTarget(targetState)
                    transition.playTimeNanos = 0L
                    this@SeekableTransitionState.targetState = targetState
                    transition.resetAnimationFraction(fraction)
                }
                this@SeekableTransitionState.fraction = fraction
                if (initialValueAnimations.isNotEmpty()) {
                    launch { runAnimations() }
                } else {
                    lastFrameTimeNanos = AnimationConstants.UnspecifiedTime
                    isFirstFrameAfterTargetStateComposition = false
                }
                waitForCompositionAfterTargetStateChange()
                seekToFraction()
            }
        }
    }

    /** Wait for composition to set up the target values */
    private suspend fun waitForCompositionAfterTargetStateChange() {
        val expectedState = targetState
        compositionContinuationMutex.lock()
        if (expectedState == composedTargetState) {
            compositionContinuationMutex.unlock()
        } else {
            val state = suspendCancellableCoroutine { continuation ->
                compositionContinuation = continuation
                compositionContinuationMutex.unlock()
            }
            if (state != expectedState) {
                lastFrameTimeNanos = AnimationConstants.UnspecifiedTime
                throw CancellationException(
                    "snapTo() was canceled because state was changed to " +
                        "$state instead of $expectedState"
                )
            }
        }
    }

    /**
     * Waits for composition, irrespective of whether the target state has changed or not. This is
     * important for when we're waiting for the currentState to change.
     */
    private suspend fun waitForComposition() {
        val expectedState = targetState
        compositionContinuationMutex.lock()
        val state = suspendCancellableCoroutine { continuation ->
            compositionContinuation = continuation
            compositionContinuationMutex.unlock()
        }
        if (state != expectedState) {
            lastFrameTimeNanos = AnimationConstants.UnspecifiedTime
            throw CancellationException("targetState while waiting for composition")
        }
    }

    /** Change the animatedInitialFraction to use the animatedFraction, if it needs to be used. */
    private fun moveAnimationToInitialState() {
        val transition = transition ?: return
        val animation =
            currentAnimation
                ?: if (totalDurationNanos <= 0 || fraction == 1f || currentState == targetState) {
                    null
                } else {
                    SeekingAnimationState().also {
                        it.value = fraction
                        val totalDurationNanos = totalDurationNanos
                        it.durationNanos = totalDurationNanos
                        it.animationSpecDuration =
                            (totalDurationNanos * (1.0 - fraction)).roundToLong()
                        it.start[0] = fraction
                    }
                }
        if (animation != null) {
            animation.durationNanos = totalDurationNanos
            initialValueAnimations += animation
            transition.setInitialAnimations(animation)
        }
        currentAnimation = null
    }

    /**
     * Updates the current `targetState` to [targetState] and begins an animation to the new state.
     * If the current `targetState` is the same as [targetState] then the current transition
     * animation is continued. If a previous transition was interrupted, [currentState] is changed
     * to the former `targetState` and the start values are animated toward the former
     * `targetState`.
     *
     * Upon completion of the animation, [currentState] will be changed to [targetState].
     *
     * @param targetState The state to animate towards.
     * @param animationSpec If provided, is used to animate the animation fraction. If `null`, the
     *   transition is linearly traversed based on the duration of the transition.
     */
    @Suppress("DocumentExceptions")
    public suspend fun animateTo(
        targetState: S = this.targetState,
        animationSpec: FiniteAnimationSpec<Float>? = null,
    ) {
        val transition = transition ?: return
        mutatorMutex.mutate {
            coroutineScope {
                val oldTargetState = this@SeekableTransitionState.targetState
                if (targetState != oldTargetState) {
                    moveAnimationToInitialState()
                    fraction = 0f
                    transition.updateTarget(targetState)
                    transition.playTimeNanos = 0L
                    currentState = oldTargetState
                    this@SeekableTransitionState.targetState = targetState
                }
                val composedTargetState = compositionContinuationMutex.withLock {
                    composedTargetState
                }
                if (targetState != composedTargetState) {
                    val wasRunning = lastFrameTimeNanos != AnimationConstants.UnspecifiedTime
                    doOneFrame() // We have to wait a frame for the composition, so continue
                    // Now we shouldn't skip a frame while waiting for composition
                    waitForCompositionAfterTargetStateChange()
                    if (!wasRunning) {
                        isFirstFrameAfterTargetStateComposition = true
                    }
                }
                if (currentState != targetState) {
                    if (fraction < 1f) {
                        val runningAnimation = currentAnimation
                        val newSpec = animationSpec?.vectorize(Float.VectorConverter)
                        if (runningAnimation == null || newSpec != runningAnimation.animationSpec) {
                            // If there is a running animation, it has changed
                            val oldSpec = runningAnimation?.animationSpec
                            val oldVelocity: AnimationVector1D
                            if (oldSpec != null) {
                                oldVelocity =
                                    oldSpec.getVelocityFromNanos(
                                        playTimeNanos = runningAnimation.progressNanos,
                                        initialValue = runningAnimation.start,
                                        targetValue = Target1,
                                        initialVelocity =
                                            runningAnimation.initialVelocity ?: ZeroVelocity,
                                    )
                            } else if (
                                runningAnimation == null || runningAnimation.progressNanos == 0L
                            ) {
                                oldVelocity = ZeroVelocity
                            } else {
                                val oldDurationNanos = runningAnimation.durationNanos
                                val oldDuration =
                                    if (oldDurationNanos == AnimationConstants.UnspecifiedTime) {
                                        totalDurationNanos
                                    } else {
                                        oldDurationNanos
                                    } / (1000f * MillisToNanos)
                                if (oldDuration <= 0L) {
                                    oldVelocity = ZeroVelocity
                                } else {
                                    oldVelocity = AnimationVector1D(1f / oldDuration)
                                }
                            }
                            val newAnimation = runningAnimation ?: SeekingAnimationState()
                            newAnimation.animationSpec = newSpec
                            newAnimation.isComplete = false
                            newAnimation.value = fraction
                            newAnimation.start[0] = fraction
                            newAnimation.durationNanos = totalDurationNanos
                            newAnimation.progressNanos = 0L
                            newAnimation.initialVelocity = oldVelocity
                            newAnimation.animationSpecDuration =
                                newSpec?.getDurationNanos(
                                    initialValue = newAnimation.start,
                                    targetValue = Target1,
                                    initialVelocity = oldVelocity,
                                ) ?: (totalDurationNanos * (1.0 - fraction)).roundToLong()
                            currentAnimation = newAnimation
                        }
                    }
                    runAnimations()
                    currentState = targetState
                    fraction = 0f
                    transition.onTransitionEnd()
                    waitForComposition()
                }
            }
        }
    }

    override fun transitionConfigured(transition: Transition<S>) {
        checkPrecondition(this.transition == null || transition == this.transition) {
            "An instance of SeekableTransitionState has been used in different Transitions. " +
                "Previous instance: ${this.transition}, new instance: $transition"
        }
        this.transition = transition
    }

    override fun transitionRemoved() {
        this.transition = null
        snapshotStateObserver?.clear(this)
    }

    internal fun observeTotalDuration() {
        snapshotStateObserver?.observeReads(
            scope = this,
            onValueChangedForScope = SeekableTransitionStateTotalDurationChanged,
            block = recalculateTotalDurationNanos,
        )
    }

    internal fun onTotalDurationChanged() {
        val previousTotalDurationNanos = totalDurationNanos
        observeTotalDuration()
        if (previousTotalDurationNanos != totalDurationNanos) {
            val animation = currentAnimation
            if (animation != null) {
                if (animation.progressNanos > totalDurationNanos) {
                    endAllAnimations()
                } else {
                    animation.durationNanos = totalDurationNanos
                    if (animation.animationSpec == null) {
                        animation.animationSpecDuration =
                            ((1.0 - animation.start[0]) * totalDurationNanos).roundToLong()
                    }
                }
            } else if (totalDurationNanos != 0L) {
                // seekTo() called with a fraction. If an animation is running, we can just wait
                // for the animation to change the value. The fraction may not be the best way
                // to advance a regular animation.
                seekToFraction()
            }
        }
    }

    private fun seekToFraction() {
        val transition = transition ?: return
        val playTimeNanos = (fraction.toDouble() * transition.totalDurationNanos).roundToLong()
        transition.seekAnimations(playTimeNanos)
    }

    /**
     * Contains the state for a running animation. This can be the current animation from
     * [animateTo] or an initial value animation.
     */
    internal class SeekingAnimationState {
        // The current progress with respect to the animationSpec if it exists or
        // durationNanos if animationSpec is null
        var progressNanos: Long = 0L

        // The AnimationSpec used in this animation, or null if it is a linear animation with
        // duration of durationNanos
        var animationSpec: VectorizedAnimationSpec<AnimationVector1D>? = null

        // Used by initial value animations to mark when the animation should continue
        var isComplete = false

        // The current fraction of the animation
        var value: Float = 0f

        // The start value of the animation
        var start: AnimationVector1D = AnimationVector1D(0f)

        // The initial velocity of the animation
        var initialVelocity: AnimationVector1D? = null

        // The total duration of the transition's animations. This is the totalDurationNanos
        // at the time that this was created for initial value animations. Note that this can
        // be different from the animationSpec's duration.
        var durationNanos: Long = 0L

        // The total duration of the animationSpec. This is kept cached because Spring
        // animations can take time to calculate their durations
        var animationSpecDuration: Long = 0L

        override fun toString(): String {
            return "progress nanos: $progressNanos, animationSpec: $animationSpec," +
                " isComplete: $isComplete, value: $value, start: $start," +
                " initialVelocity: $initialVelocity, durationNanos: $durationNanos," +
                " animationSpecDuration: $animationSpecDuration"
        }
    }

    private companion object {
        // AnimationVector1D with 0 value, kept so that we don't have to allocate unnecessarily
        val ZeroVelocity = AnimationVector1D(0f)

        // AnimationVector1D with 1 value, used as the target value of 1f
        val Target1 = AnimationVector1D(1f)

        // Maximum frame delta (1/60s in nanoseconds, ~16.67ms) allowed on the first frame after
        // composing and laying out a new target state when starting from idle, preventing expensive
        // first-frame composition/layout from skipping initial animation frames.
        private const val MaxFirstFrameDeltaNanos = 16_666_667L
    }
}

/**
 * Creates a [Transition] and puts it in the [currentState][TransitionState.currentState] of the
 * provided [transitionState]. If the [TransitionState.targetState] changes, the [Transition] will
 * change where it will animate to.
 *
 * __Remember__: The provided [transitionState] needs to be [remember]ed.
 *
 * Compared to [updateTransition] that takes a `targetState`, this function supports a different
 * initial state than the first `targetState`. Here is an example:
 *
 * @sample androidx.compose.animation.core.samples.InitialStateSample
 *
 * In most cases, it is recommended to reuse the same [transitionState] that is [remember]ed, such
 * that [Transition] preserves continuity when [targetState][MutableTransitionState.targetState] is
 * changed. However, in some rare cases it is more critical to immediately *snap* to a state change
 * (e.g. in response to a user interaction). This can be achieved by creating a new
 * [transitionState]:
 *
 * @sample androidx.compose.animation.core.samples.DoubleTapToLikeSample
 */
@Composable
public fun <T> rememberTransition(
    transitionState: TransitionState<T>,
    label: String? = null,
): Transition<T> {
    val transition =
        remember(transitionState) {
            // Remember currently observes state reads in its calculation lambda, which leads to
            // recomposition on some state changes even though the lambda will not be invoked again.
            // Tracked at b/392921611. Until this is fixed, we need to explicitly disable state
            // observation in remember.
            Snapshot.withoutReadObservation {
                if (transitionState is DeferredTransitionState) {
                    DeferredTransition(transitionState, label)
                } else {
                    TransitionInstance(transitionState, label)
                }
            }
        }
    if (transitionState is SeekableTransitionState) {
        val coroutineScope = rememberCoroutineScope()
        DisposableEffect(coroutineScope) {
            val thread = getCurrentThread()
            val snapshotStateObserver = SnapshotStateObserver {
                if (thread === getCurrentThread()) {
                    it()
                } else {
                    coroutineScope.launch { it() }
                }
            }
            transitionState.snapshotStateObserver = snapshotStateObserver
            onDispose { transitionState.snapshotStateObserver = null }
        }
        val targetState = transitionState.targetState
        LaunchedEffect(transitionState.currentState, targetState) {
            transitionState.observeTotalDuration()
            transitionState.compositionContinuationMutex.withLock {
                if (targetState == transitionState.targetState) {
                    transitionState.composedTargetState = transitionState.targetState
                    transitionState.compositionContinuation?.resume(transitionState.targetState)
                    transitionState.compositionContinuation = null
                }
            }
        }
    } else {
        transition.animateTo(transitionState.targetState)
        if (transitionState is DeferredTransitionState) {
            transition.updatePendingTarget(transitionState.pendingTargetState)
        }
    }
    DisposableEffect(transition) {
        onDispose {
            // Clean up on the way out, to ensure the observers are not stuck in an in-between
            // state.
            transition.onDisposed()
        }
    }
    return transition
}

/**
 * Creates a [Transition] and puts it in the [currentState][MutableTransitionState.currentState] of
 * the provided [transitionState]. Whenever the [targetState][MutableTransitionState.targetState] of
 * the [transitionState] changes, the [Transition] will animate to the new target state.
 *
 * __Remember__: The provided [transitionState] needs to be [remember]ed.
 *
 * Compared to the [rememberTransition] variant that takes a targetState, this function supports a
 * different initial state than the first targetState. Here is an example:
 *
 * @sample androidx.compose.animation.core.samples.InitialStateSample
 *
 * In most cases, it is recommended to reuse the same [transitionState] that is [remember]ed, such
 * that [Transition] preserves continuity when [targetState][MutableTransitionState.targetState] is
 * changed. However, in some rare cases it is more critical to immediately *snap* to a state change
 * (e.g. in response to a user interaction). This can be achieved by creating a new
 * [transitionState]:
 *
 * @sample androidx.compose.animation.core.samples.DoubleTapToLikeSample
 */
@Deprecated(
    "Use rememberTransition() instead",
    replaceWith = ReplaceWith("rememberTransition(transitionState, label)"),
)
@Composable
public fun <T> updateTransition(
    transitionState: MutableTransitionState<T>,
    label: String? = null,
): Transition<T> {
    val state: TransitionState<T> = transitionState
    return rememberTransition(state, label)
}

/**
 * [Transition] manages all the child animations on a state level. Child animations can be created
 * in a declarative way using [Transition.animateFloat], [Transition.animateValue],
 * [animateColor][androidx.compose.animation.animateColor] etc. When the [targetState] changes,
 * [Transition] will automatically start or adjust course for all its child animations to animate to
 * the new target values defined for each animation.
 *
 * After arriving at [targetState], [Transition] will be triggered to run if any child animation
 * changes its target value (due to their dynamic target calculation logic, such as theme-dependent
 * values).
 *
 * @sample androidx.compose.animation.core.samples.GestureAnimationSample
 * @see rememberTransition
 * @see Transition.animateFloat
 * @see Transition.animateValue
 * @see androidx.compose.animation.animateColor
 */
// TODO: Support creating Transition outside of composition and support imperative use of Transition
@Stable
public sealed class Transition<S>
private constructor(
    private val transitionState: TransitionState<S>?,
    private val _currentState: MutableState<S>?,
    @Suppress("BanRestrictTo")
    @get:RestrictTo(RestrictTo.Scope.LIBRARY)
    public val parentTransition: Transition<*>?,
    label: String? = null,
) {
    /**
     * Creates a [Transition] that delegates its current state to a caller-provided
     * [TransitionState].
     *
     * @param transitionState The [TransitionState] that holds the [currentState] and [targetState]
     *   of this [Transition].
     * @param parentTransition The parent [Transition] if this is a child transition created via
     *   [createChildTransition], or `null` if this is a root [Transition].
     * @param label An optional label for differentiating different transitions in Android Studio.
     */
    protected constructor(
        transitionState: TransitionState<S>,
        parentTransition: Transition<*>?,
        label: String? = null,
    ) : this(transitionState, null, parentTransition, label)

    /**
     * Creates a [Transition] that owns its current state directly instead of delegating to a
     * [TransitionState].
     *
     * Used when no caller-provided [TransitionState] is passed (e.g. [updateTransition] and
     * [createChildTransition]). Wrapping [initialState] in a [MutableTransitionState] instead would
     * initialize two [MutableState]s from [initialState] ([MutableTransitionState.currentState] and
     * [MutableTransitionState.targetState]); because [Transition] tracks its own [targetState],
     * nothing would ever update [MutableTransitionState.targetState], keeping [initialState]
     * reachable for as long as the [Transition] is alive (b/573722095).
     *
     * @param initialState The initial [currentState] of this [Transition].
     * @param parentTransition The parent [Transition] if this is a child transition created via
     *   [createChildTransition], or `null` if this is a root [Transition].
     * @param label An optional label for differentiating different transitions in Android Studio.
     */
    protected constructor(
        initialState: S,
        parentTransition: Transition<*>?,
        label: String? = null,
    ) : this(null, mutableStateOf(initialState), parentTransition, label)

    private val _rawLabel: String? = label

    /** An optional label for differentiating different transitions in Android Studio. */
    public val label: String?
        get() {
            val parent = parentTransition
            val parentLabel = parent?.label
            return when {
                parentLabel != null && _rawLabel != null -> "$parentLabel > $_rawLabel"
                parentLabel != null -> parentLabel
                else -> _rawLabel
            }
        }

    /**
     * Current state of the transition. This will always be the `initialState` of the transition
     * until the transition is finished. Once the transition is finished, [currentState] will be set
     * to [targetState]. [currentState] is backed by a [MutableState].
     */
    public val currentState: S
        get() = if (transitionState != null) transitionState.currentState else _currentState!!.value

    private fun setCurrentState(value: S) {
        if (transitionState != null) {
            transitionState.currentState = value
        } else {
            _currentState!!.value = value
        }
    }

    /**
     * Target state of the transition. This will be read by all child animations to determine their
     * most up-to-date target values.
     */
    public var targetState: S by mutableStateOf(currentState)
        internal set

    /**
     * Pending target state of the transition. This is the state that the transition is waiting to
     * animate to. It is non-null only when a deferred update is in progress.
     */
    public var pendingTargetState: S? by mutableStateOf(null)
        private set

    @PublishedApi
    internal fun updatePendingTarget(value: S?) {
        val previousPending = pendingTargetState
        val wasPendingCleared =
            previousPending != null && value == null && this.targetState == currentState
        pendingTargetState = value
        if (wasPendingCleared) {
            segment = SegmentImpl(previousPending, targetState)
            // This handles the case where a deferred phase is interrupted by an
            // animateTo(original state) call. By setting the currentState to the
            // pendingTargetState, the transition system picks up any manual transformations
            // from the deferred phase and seamlessly animates them back to the original state.
            // If no transformations were made during the deferred phase, it will immediately
            // settle.
            setCurrentState(previousPending)
            if (!isRunning) {
                updateChildrenNeeded = true
            }
            _animations.toList().fastForEach { it.resetAnimation() }
        }
    }

    /**
     * `segment` contains the initial state and the target state of the currently on-going
     * transition.
     *
     * Once the transition has finished, [Segment.initialState] of the current `segment` is updated
     * in place to its [Segment.targetState], so that the previous state is no longer retained. As a
     * result, the [Segment] instance returned by `segment` may change its [Segment.initialState]
     * (and therefore its `equals` and `hashCode`) after the transition finishes. This update:
     * - is not a snapshot state change. It does not cause recomposition, and is not observed by
     *   snapshot-based observers (e.g. [derivedStateOf] or
     *   [snapshotFlow][androidx.compose.runtime.snapshotFlow]). Code that reads `segment` in
     *   composition will be recomposed when a new transition starts, but not when a transition
     *   finishes, so it may only observe the update when it recomposes for another reason. Code
     *   that reads `segment` outside of composition (e.g. during layout) observes the update
     *   immediately.
     * - affects animation specs evaluated after the transition has finished. If the target value of
     *   an animation (e.g. one created with [Transition.animateFloat]) changes after the transition
     *   has finished, e.g. because `targetValueByState` reads other state, the `transitionSpec` is
     *   evaluated against the updated segment, where [Segment.initialState] equals
     *   [Segment.targetState], rather than against the segment of the finished transition. As a
     *   result, specs that check [Segment.isTransitioningTo] or [Segment.initialState] fall through
     *   to their default branch for such target value changes. This matches the segment of a
     *   [Transition] that hasn't run any transition yet.
     *
     * For example, once a transition from `false` to `true` has finished, both the initial and
     * target states of the segment are `true`: `false isTransitioningTo true` returns `false`, and
     * checks such as `initialState == false` no longer match. If the target value of the following
     * animation changes after the transition has finished, it uses [spring] rather than [tween]:
     * ```
     * transitionSpec = { if (false isTransitioningTo true) tween(500) else spring() }
     * ```
     */
    public var segment: Segment<S> by mutableStateOf(SegmentImpl(currentState, currentState))
        private set

    /** Indicates whether there is any animation running in the transition. */
    public val isRunning: Boolean
        get() = startTimeNanos != AnimationConstants.UnspecifiedTime

    private var _playTimeNanos by mutableLongStateOf(0L)

    /**
     * Play time in nano-seconds. [playTimeNanos] is always non-negative. It starts from 0L at the
     * beginning of the transition and increment until all child animations have finished.
     */
    @Suppress("BanRestrictTo")
    @get:RestrictTo(RestrictTo.Scope.LIBRARY)
    @set:RestrictTo(RestrictTo.Scope.LIBRARY)
    public var playTimeNanos: Long
        get() {
            return parentTransition?.playTimeNanos ?: _playTimeNanos
        }
        set(value) {
            if (parentTransition == null) {
                _playTimeNanos = value
            }
        }

    // startTimeNanos is in real frame time nanos for the root transition and
    // scaled frame time for child transitions (as offset from the root start)
    internal var startTimeNanos by mutableLongStateOf(AnimationConstants.UnspecifiedTime)

    // This gets calculated every time child is updated/added
    private var updateChildrenNeeded: Boolean by mutableStateOf(false)

    private val _animations = mutableStateListOf<TransitionAnimationState<*, *>>()
    private val _transitions = mutableStateListOf<Transition<*>>()

    /** List of child transitions in a [Transition]. */
    public val transitions: List<Transition<*>>
        get() = _transitions

    /** List of [TransitionAnimationState]s that are in a [Transition]. */
    public val animations: List<TransitionAnimationState<*, *>>
        get() = _animations

    // Seeking related
    @Suppress("BanRestrictTo")
    @get:RestrictTo(RestrictTo.Scope.LIBRARY)
    @set:RestrictTo(RestrictTo.Scope.LIBRARY)
    public var isSeeking: Boolean by mutableStateOf(false)
        internal set

    internal var lastSeekedTimeNanos = 0L

    /**
     * Used internally to know when a [SeekableTransitionState] is animating initial values after
     * [SeekableTransitionState.animateTo] or [SeekableTransitionState.seekTo] has redirected a
     * transition prior to it completing. This is important for knowing when child transitions must
     * be maintained after a parent target state has changed, but the child target state hasn't
     * changed.
     */
    @get:Suppress("GetterSetterNames") // Don't care about Java name for this property
    @InternalAnimationApi
    public val hasInitialValueAnimations: Boolean
        get() =
            _animations.toList().fastAny { it.initialValueState != null } ||
                _transitions.toList().fastAny { it.hasInitialValueAnimations }

    /**
     * Total duration of the [Transition], accounting for all the animations and child transitions
     * defined on the [Transition].
     *
     * Note: The total duration is subject to change as more animations/child transitions get added
     * to [Transition]. It's strongly recommended to query this *after* all the animations in the
     * [Transition] are set up.
     */
    public val totalDurationNanos: Long by derivedStateOf { calculateTotalDurationNanos() }

    private fun calculateTotalDurationNanos(): Long {
        var maxDurationNanos = 0L
        _animations.toList().fastForEach {
            maxDurationNanos = max(maxDurationNanos, it.durationNanos)
        }
        _transitions.toList().fastForEach {
            maxDurationNanos = max(maxDurationNanos, it.calculateTotalDurationNanos())
        }
        return maxDurationNanos
    }

    @OptIn(InternalAnimationApi::class)
    internal fun onFrame(frameTimeNanos: Long, durationScale: Float) {
        if (startTimeNanos == AnimationConstants.UnspecifiedTime) {
            onTransitionStart(frameTimeNanos)
        }

        val deltaT = frameTimeNanos - startTimeNanos
        val scaledPlayTimeNanos =
            if (durationScale <= 0f || durationScale.isNaN()) {
                deltaT
            } else {
                (deltaT / durationScale.toDouble()).roundToLong()
            }
        playTimeNanos = scaledPlayTimeNanos
        onFrame(scaledPlayTimeNanos, durationScale <= 0f || durationScale.isNaN())
    }

    internal fun onFrame(scaledPlayTimeNanos: Long, scaleToEnd: Boolean) {
        if (startTimeNanos == AnimationConstants.UnspecifiedTime) {
            onTransitionStart(scaledPlayTimeNanos)
        } else if (transitionState?.isRunning == false) {
            transitionState.isRunning = true
        }
        updateChildrenNeeded = false

        var allFinished = true
        // Pulse new playtime
        _animations.toList().fastForEach {
            if (!it.isFinished) {
                it.onPlayTimeChanged(scaledPlayTimeNanos, scaleToEnd)
            }
            // Check isFinished flag again after the animation pulse
            if (!it.isFinished) {
                allFinished = false
            }
        }
        _transitions.toList().fastForEach {
            if (it.targetState != it.currentState) {
                it.onFrame(scaledPlayTimeNanos, scaleToEnd)
            }
            if (it.targetState != it.currentState) {
                allFinished = false
            }
        }
        if (allFinished) {
            onTransitionEnd()
        }
    }

    init {
        transitionState?.transitionConfigured(this)
    }

    // onTransitionStart and onTransitionEnd are symmetric. Both are called from onFrame
    internal fun onTransitionStart(frameTimeNanos: Long) {
        startTimeNanos = frameTimeNanos
        transitionState?.isRunning = true
    }

    // Called when the Transition is being disposed to clean up any state
    internal fun onDisposed() {
        onTransitionEnd()
        transitionState?.transitionRemoved()
    }

    // onTransitionStart and onTransitionEnd are symmetric. Both are called from onFrame
    @OptIn(InternalAnimationApi::class)
    internal fun onTransitionEnd() {
        startTimeNanos = AnimationConstants.UnspecifiedTime
        if (
            transitionState == null ||
                transitionState is MutableTransitionState ||
                transitionState is DeferredTransitionState
        ) {
            setCurrentState(targetState)
        }
        playTimeNanos = 0
        transitionState?.isRunning = false
        // Once the transition has settled, the segment no longer needs to reference the initial
        // state. Keeping the previous state in the segment would retain it (and anything it
        // references) for as long as this Transition is alive (b/573722095). The existing segment
        // is updated in place rather than replaced, so that readers of `segment` (e.g.
        // animateValue's transitionSpec) are not invalidated by a transition that has already
        // finished.
        (segment as? SegmentImpl)?.let { if (currentState == it.targetState) it.settle() }
        _transitions.toList().fastForEach { it.onTransitionEnd() }
    }

    /**
     * This allows tools to set the transition (between initial and target state) to a specific
     * [playTimeNanos].
     *
     * Note: This function is intended for tooling use only.
     *
     * __Caveat:__ Once [initialState] or [targetState] changes, it needs to take a whole
     * composition pass for all the animations and child transitions to recompose with the new
     * [initialState] and [targetState]. Subsequently all the animations will be updated to the
     * given play time.
     *
     * __Caveat:__ This function puts [Transition] in a manual playtime setting mode. From then on
     * the [Transition] will not resume normal animation runs.
     */
    @Suppress("BanRestrictTo")
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
    @OptIn(InternalAnimationApi::class)
    @JvmName("seek")
    public fun setPlaytimeAfterInitialAndTargetStateEstablished(
        initialState: S,
        targetState: S,
        playTimeNanos: Long,
    ) {
        // Reset running state
        startTimeNanos = AnimationConstants.UnspecifiedTime
        transitionState?.isRunning = false
        if (!isSeeking || this.currentState != initialState || this.targetState != targetState) {
            // Reset all child animations
            if (
                currentState != initialState &&
                    (transitionState == null ||
                        transitionState is MutableTransitionState ||
                        transitionState is DeferredTransitionState)
            ) {
                setCurrentState(initialState)
            }
            this.targetState = targetState
            isSeeking = true
            segment = SegmentImpl(initialState, targetState)
        }

        _transitions.toList().fastForEach {
            @Suppress("UNCHECKED_CAST")
            (it as Transition<Any>).let {
                if (it.isSeeking) {
                    it.setPlaytimeAfterInitialAndTargetStateEstablished(
                        it.currentState,
                        it.targetState,
                        playTimeNanos,
                    )
                }
            }
        }

        _animations.toList().fastForEach { it.seekTo(playTimeNanos) }
        lastSeekedTimeNanos = playTimeNanos
    }

    internal fun addTransition(transition: Transition<*>) = _transitions.add(transition)

    internal fun removeTransition(transition: Transition<*>) = _transitions.remove(transition)

    internal fun addAnimation(animation: TransitionAnimationState<*, *>) =
        _animations.add(animation)

    internal fun removeAnimation(animation: TransitionAnimationState<*, *>) {
        _animations.remove(animation)
    }

    // This target state should only be used to modify "mutableState"s, as it could potentially
    // roll back. The
    internal fun updateTarget(targetState: S) {
        // This is needed because child animations rely on this target state and the state pair to
        // update their animation specs
        val currentTargetState = this.targetState
        if (currentTargetState != targetState) {
            // Starting state should be the "next" state when waypoints are impl'ed
            segment = SegmentImpl(currentTargetState, targetState)
            setCurrentState(currentTargetState)
            this.targetState = targetState
            if (!isRunning) {
                updateChildrenNeeded = true
            }

            // If target state is changed, reset all the animations to be re-created in the
            // next frame w/ their new target value. Child animations target values are updated in
            // the side effect that may not have happened when this function in invoked.
            // Copying to a list to avoid ConcurrentModificationException since resetAnimation()
            // can modify the animations list. This operation is trivial with SnapshotStateList.
            _animations.toList().fastForEach { it.resetAnimation() }
        }
    }

    // This should only be called if PlayTime comes from clock directly, instead of from a parent
    // Transition.
    @Suppress("ComposableNaming")
    @Composable
    internal fun animateTo(targetState: S) {
        if (!isSeeking) {
            updateTarget(targetState)
            // target != currentState adds the effect into the tree in the same frame as
            // target change.
            val runFrameLoop by
                remember(this) {
                    derivedStateOf {
                        this.targetState != currentState || isRunning || updateChildrenNeeded
                    }
                }
            if (runFrameLoop) {
                // We're using a composition-obtained scope + DisposableEffect here to give us
                // control over coroutine dispatching
                val coroutineScope = rememberCoroutineScope()
                DisposableEffect(coroutineScope, this) {
                    // Launch the coroutine undispatched so the block is executed in the current
                    // frame. This is important as this initializes the state.
                    coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                        val durationScale = coroutineContext.durationScale
                        while (isActive) {
                            withFrameNanos {
                                // This check is very important, as isSeeking may be changed
                                // off-band between the last check in composition and this callback
                                // which happens in the animation callback the next frame.
                                if (!isSeeking) {
                                    onFrame(it / AnimationDebugDurationScale, durationScale)
                                }
                            }
                        }
                    }
                    onDispose {}
                }
            }
        }
    }

    /**
     * Used by [SeekableTransitionState] to seek the current transition animation to
     * [playTimeNanos].
     */
    internal fun seekAnimations(playTimeNanos: Long) {
        if (startTimeNanos == AnimationConstants.UnspecifiedTime) {
            startTimeNanos = playTimeNanos
        }
        this.playTimeNanos = playTimeNanos
        updateChildrenNeeded = false

        // Pulse new playtime
        _animations.toList().fastForEach { it.seekTo(playTimeNanos) }
        _transitions.toList().fastForEach {
            if (it.targetState != it.currentState) {
                it.seekAnimations(playTimeNanos)
            }
        }
    }

    /**
     * Changes the existing animations to be initial value animations. An existing animation was
     * interrupted, so the current animation is used only for the initial values. The current
     * animation is then changed to an unchanging animation that is only moved by the initial value.
     */
    internal fun setInitialAnimations(
        animationState: SeekableTransitionState.SeekingAnimationState
    ) {
        _animations.toList().fastForEach { it.setInitialValueAnimation(animationState) }
        _transitions.toList().fastForEach { it.setInitialAnimations(animationState) }
    }

    /**
     * Clears all animations. The state has been forced directly to a new value and the animations
     * are no longer valid.
     */
    internal fun resetAnimationFraction(fraction: Float) {
        _animations.toList().fastForEach { it.resetAnimationValue(fraction) }
        _transitions.toList().fastForEach { it.resetAnimationFraction(fraction) }
    }

    /** Clears all initial value animations. */
    internal fun clearInitialAnimations() {
        _animations.toList().fastForEach { it.clearInitialAnimation() }
        _transitions.toList().fastForEach { it.clearInitialAnimations() }
    }

    /**
     * Changes the progress of the initial value.
     *
     * @return true if the animationState is animating anything or false if it isn't animating
     *   anything.
     */
    internal fun updateInitialValues() {
        _animations.toList().fastForEach { it.updateInitialValue() }
        _transitions.toList().fastForEach { it.updateInitialValues() }
    }

    override fun toString(): String {
        return animations.fastFold("Transition animation values: ") { acc, anim -> "$acc$anim, " }
    }

    @OptIn(InternalAnimationApi::class)
    private fun onChildAnimationUpdated() {
        updateChildrenNeeded = true
        if (isSeeking) {
            // Update total duration
            var maxDurationNanos = 0L
            _animations.toList().fastForEach {
                maxDurationNanos = max(maxDurationNanos, it.durationNanos)
                it.seekTo(lastSeekedTimeNanos)
            }
            // TODO: Is update duration the only thing that needs to be done during seeking to
            //  accommodate update children?
            updateChildrenNeeded = false
        }
    }

    /**
     * Each animation created using [animateFloat], [animateDp], etc is represented as a
     * [TransitionAnimationState] in [Transition].
     */
    @Stable
    public inner class TransitionAnimationState<T, V : AnimationVector>
    internal constructor(
        initialValue: T,
        initialVelocityVector: V,
        public val typeConverter: TwoWayConverter<T, V>,
        public val label: String,
    ) : State<T> {

        // Changed during composition, may rollback
        private var targetValue: T by mutableStateOf(initialValue)

        private val defaultSpring = spring<T>()

        /**
         * [AnimationSpec] that is used for current animation run. This can change when
         * [targetState] changes.
         */
        public var animationSpec: FiniteAnimationSpec<T> by mutableStateOf(defaultSpring)
            private set

        /**
         * All the animation configurations including initial value/velocity & target value for
         * animating from [currentState] to [targetState] are captured in [animation].
         */
        public var animation: TargetBasedAnimation<T, V> by
            mutableStateOf(
                TargetBasedAnimation(
                    animationSpec,
                    typeConverter,
                    initialValue,
                    targetValue,
                    initialVelocityVector,
                )
            )
            private set

        internal var initialValueState: SeekableTransitionState.SeekingAnimationState? = null
        private var initialValueAnimation: TargetBasedAnimation<T, V>? = null

        internal var isFinished: Boolean by mutableStateOf(true)
        internal var resetSnapValue by mutableFloatStateOf(NoReset)

        /**
         * When the target state has changed, but the target value remains the same, the initial
         * value animation completely controls the animated value. When this flag is `true`, the
         * [animation] can be ignored and only the [initialValueState] is needed to determine the
         * value. When this is `false`, if there is an [initialValueState], it is used only for
         * adjusting the initial value of [animation].
         */
        private var useOnlyInitialValue = false

        // Changed during animation, no concerns of rolling back
        override var value: T by mutableStateOf(initialValue)
            internal set

        private var velocityVector: V = initialVelocityVector
        internal var durationNanos by mutableLongStateOf(animation.durationNanos)

        private var isSeeking = false

        internal fun onPlayTimeChanged(playTimeNanos: Long, scaleToEnd: Boolean) {
            val playTime = if (scaleToEnd) animation.durationNanos else playTimeNanos
            value = animation.getValueFromNanos(playTime)
            velocityVector = animation.getVelocityVectorFromNanos(playTime)
            if (animation.isFinishedFromNanos(playTime)) {
                isFinished = true
            }
        }

        internal fun seekTo(playTimeNanos: Long) {
            if (resetSnapValue != NoReset) {
                return
            }
            isSeeking = true // SeekableTransitionState won't use interrupted animation spec
            if (animation.targetValue == animation.initialValue) {
                // This is likely an interrupted animation and the initial value is changing, but
                // the target value remained the same. The initial value animation has the target
                // value, so only the initial value animation is changing the value.
                value = animation.targetValue
            } else {
                // TODO: unlikely but need to double check that animation returns the correct values
                // when play time is way past their durations.
                value = animation.getValueFromNanos(playTimeNanos)
                velocityVector = animation.getVelocityVectorFromNanos(playTimeNanos)
            }
        }

        /**
         * Updates the initial value animation. When a SeekableTransitionState transition is
         * interrupted, the ongoing animation is moved to changing the initial value. The starting
         * point of the animation is then animated toward the value that would be set at the target
         * state, while the current value is controlled by seeking or animation.
         */
        internal fun updateInitialValue() {
            val animState = initialValueState ?: return
            val animation = initialValueAnimation ?: return

            val initialPlayTimeNanos =
                (
                    // Single-precision floating point is not sufficient here as it only has about 7
                    // decimal digits of precision. We are dealing with nanos which has at least 9
                    // decimal digits in most cases.
                    animState.durationNanos * animState.value.toDouble())
                    .roundToLong()
            val initialValue = animation.getValueFromNanos(initialPlayTimeNanos)
            if (useOnlyInitialValue) {
                this.animation.mutableTargetValue = initialValue
            }
            this.animation.mutableInitialValue = initialValue
            durationNanos = this.animation.durationNanos
            if (resetSnapValue == ResetNoSnap || useOnlyInitialValue) {
                value = initialValue
            } else {
                seekTo(playTimeNanos)
            }
            if (initialPlayTimeNanos >= animState.durationNanos) {
                initialValueState = null
                initialValueAnimation = null
            } else {
                animState.isComplete = false
            }
        }

        private val interruptionSpec: FiniteAnimationSpec<T>

        init {
            val visibilityThreshold: T? =
                defaultVisibilityThresholdFor(typeConverter)?.let {
                    val vector = typeConverter.convertToVector(initialValue)
                    for (id in 0 until vector.size) {
                        vector[id] = it
                    }
                    typeConverter.convertFromVector(vector)
                }
            interruptionSpec = spring(visibilityThreshold = visibilityThreshold)
        }

        private fun updateAnimation(initialValue: T = value, isInterrupted: Boolean = false) {
            if (initialValueAnimation?.targetValue == targetValue) {
                // This animation didn't change the target value, so let the initial value animation
                // take care of it.
                animation =
                    TargetBasedAnimation(
                        interruptionSpec,
                        typeConverter,
                        initialValue,
                        initialValue,
                        velocityVector.newInstance(), // 0 velocity
                    )
                useOnlyInitialValue = true
                durationNanos = animation.durationNanos
                return
            }
            val currentSpec = animationSpec
            val specWithoutDelay =
                if (isInterrupted && !isSeeking) {
                    // When interrupted, use the default spring, unless the spec is also a spring
                    // or specifies its own interruption spec.
                    when (currentSpec) {
                        is SpringSpec<*> -> currentSpec
                        is InterruptionAwareAnimationSpec<T> -> currentSpec.interruptionSpec
                        else -> interruptionSpec
                    }
                } else {
                    currentSpec
                }
            val spec =
                if (playTimeNanos <= 0L) {
                    specWithoutDelay
                } else {
                    delayed(specWithoutDelay, playTimeNanos)
                }
            animation =
                TargetBasedAnimation(spec, typeConverter, initialValue, targetValue, velocityVector)
            durationNanos = animation.durationNanos
            useOnlyInitialValue = false
            onChildAnimationUpdated()
        }

        internal fun resetAnimation() {
            resetSnapValue = ResetNoSnap
        }

        /**
         * Forces the value to the given fraction or reset value. If [fraction] is
         * [ResetAnimationSnapCurrent] or [ResetAnimationSnapTarget], the animated values are
         * directly moved to the start or end of the animation.
         */
        internal fun resetAnimationValue(fraction: Float) {
            if (fraction == ResetAnimationSnapCurrent || fraction == ResetAnimationSnapTarget) {
                val initAnim = initialValueAnimation
                if (initAnim != null) {
                    animation.mutableInitialValue = initAnim.targetValue
                    initialValueState = null
                    initialValueAnimation = null
                }

                val animationValue =
                    if (fraction == ResetAnimationSnapCurrent) {
                        animation.initialValue
                    } else {
                        animation.targetValue
                    }
                animation.mutableInitialValue = animationValue
                animation.mutableTargetValue = animationValue
                value = animationValue
                durationNanos = animation.durationNanos
            } else {
                resetSnapValue = fraction
            }
        }

        internal fun setInitialValueAnimation(
            animationState: SeekableTransitionState.SeekingAnimationState
        ) {
            if (animation.targetValue != animation.initialValue) {
                // Continue the animation from the current position to the target
                initialValueAnimation = animation
                initialValueState = animationState
            }
            animation =
                TargetBasedAnimation(
                    interruptionSpec,
                    typeConverter,
                    value,
                    value,
                    velocityVector.newInstance(), // 0 velocity
                )
            durationNanos = animation.durationNanos
            useOnlyInitialValue = true
        }

        internal fun clearInitialAnimation() {
            initialValueAnimation = null
            initialValueState = null
            useOnlyInitialValue = false
        }

        override fun toString(): String {
            return "current value: $value, target: $targetValue, spec: $animationSpec"
        }

        // This gets called *during* composition
        @OptIn(InternalAnimationApi::class)
        internal fun updateTargetValue(
            targetValue: T,
            animationSpec: FiniteAnimationSpec<T>,
            forcedInitialValue: T? = null,
            forcedInitialVelocity: V? = null,
        ) {
            if (useOnlyInitialValue && targetValue == initialValueAnimation?.targetValue) {
                return // we're already animating to the target value through the initial value
            }
            if (
                this.targetValue == targetValue &&
                    resetSnapValue == NoReset &&
                    (forcedInitialValue == null || forcedInitialValue == animation.initialValue)
            ) {
                return // nothing to change. Just continue the existing animation.
            }
            this.targetValue = targetValue
            this.animationSpec = animationSpec
            val initialValue =
                forcedInitialValue
                    ?: if (resetSnapValue == ResetAnimationSnap) targetValue else value
            if (forcedInitialValue != null) {
                value = initialValue
                if (forcedInitialVelocity != null) {
                    velocityVector = forcedInitialVelocity
                }
            }
            updateAnimation(initialValue, isInterrupted = !isFinished && forcedInitialValue == null)
            isFinished = resetSnapValue == ResetAnimationSnap
            // This is needed because the target change could happen during a transition
            if (resetSnapValue >= 0f) {
                val duration = animation.durationNanos
                value = animation.getValueFromNanos((duration * resetSnapValue).toLong())
            } else if (resetSnapValue == ResetAnimationSnap) {
                value = targetValue
            }
            useOnlyInitialValue = false
            resetSnapValue = NoReset
        }

        // This gets called *during* composition
        internal fun updateInitialAndTargetValue(
            initialValue: T,
            targetValue: T,
            animationSpec: FiniteAnimationSpec<T>,
        ) {
            this.targetValue = targetValue
            this.animationSpec = animationSpec
            if (animation.initialValue == initialValue && animation.targetValue == targetValue) {
                return
            }
            updateAnimation(initialValue)
        }
    }

    private class SegmentImpl<S>(initialState: S, override val targetState: S) : Segment<S> {
        // settle() updates this in place, outside of the snapshot system, so it is volatile to make
        // the update visible to readers on other threads. A reader that hasn't observed the update
        // yet sees the previous initial state, i.e. the segment before it was settled.
        @Volatile
        override var initialState: S = initialState
            private set

        /**
         * Drops the reference to the initial state once the transition has reached [targetState],
         * so that the previous state can be garbage collected (b/573722095).
         */
        fun settle() {
            initialState = targetState
        }

        override fun equals(other: Any?): Boolean {
            return other is Segment<*> &&
                initialState == other.initialState &&
                targetState == other.targetState
        }

        override fun hashCode(): Int {
            return initialState.hashCode() * 31 + targetState.hashCode()
        }
    }

    /**
     * [Segment] holds [initialState] and [targetState], which are the beginning and end of a
     * transition. These states will be used to obtain the animation spec that will be used for this
     * transition from the child animations.
     */
    @JvmDefaultWithCompatibility
    public interface Segment<S> {
        /** Initial state of a Transition Segment. This is the state that transition starts from. */
        public val initialState: S

        /** Target state of a Transition Segment. This is the state that transition will end on. */
        public val targetState: S

        /**
         * Returns whether the provided state matches the [initialState] && the provided
         * [targetState] matches [Segment.targetState].
         *
         * Note that once a [Transition] has finished, the [initialState] of its
         * [Transition.segment] is updated to its [Segment.targetState]. As a result, for animation
         * specs evaluated after the transition has finished, this returns `false` unless both
         * states are the segment's [Segment.targetState]. See [Transition.segment].
         */
        public infix fun S.isTransitioningTo(targetState: S): Boolean {
            return this == initialState && targetState == this@Segment.targetState
        }
    }

    /**
     * [DeferredAnimation] can be constructed using [Transition.createDeferredAnimation] during
     * composition and initialized later. It is useful for animations, the target values for which
     * are unknown at composition time (e.g. layout size/position, etc).
     *
     * Once a [DeferredAnimation] is created, it can be configured and updated as needed using
     * [DeferredAnimation.animate] method.
     */
    @Suppress("BanRestrictTo")
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    public inner class DeferredAnimation<T, V : AnimationVector>
    internal constructor(
        public val typeConverter: TwoWayConverter<T, V>,
        public val label: String,
    ) {
        internal var data: DeferredAnimationData<T, V>? by mutableStateOf(null)

        internal inner class DeferredAnimationData<T, V : AnimationVector>(
            val animation: Transition<S>.TransitionAnimationState<T, V>,
            var transitionSpec: Segment<S>.() -> FiniteAnimationSpec<T>,
            var targetValueByState: (state: S) -> T,
        ) : State<T> {
            fun updateAnimationStates(
                segment: Segment<S>,
                forcedInitialValue: T? = null,
                forcedInitialVelocity: V? = null,
            ) {
                val targetValue = targetValueByState(segment.targetState)
                if (isSeeking) {
                    val initialValue = targetValueByState(segment.initialState)
                    // In the case of seeking, we also need to update initial value as needed
                    animation.updateInitialAndTargetValue(
                        initialValue,
                        targetValue,
                        segment.transitionSpec(),
                    )
                } else {
                    animation.updateTargetValue(
                        targetValue,
                        segment.transitionSpec(),
                        forcedInitialValue,
                        forcedInitialVelocity,
                    )
                }
            }

            override val value: T
                get() {
                    updateAnimationStates(segment)
                    return animation.value
                }
        }

        /**
         * [DeferredAnimation] allows the animation setup to be deferred until a later time after
         * composition. [animate] can be used to set up a [DeferredAnimation]. Like other Transition
         * animations such as [Transition.animateFloat], [DeferredAnimation] also expects
         * [transitionSpec] and [targetValueByState] for the mapping from target state to animation
         * spec and target value, respectively.
         */
        public fun animate(
            transitionSpec: Segment<S>.() -> FiniteAnimationSpec<T>,
            targetValueByState: (state: S) -> T,
        ): State<T> = animate(transitionSpec, null, null, targetValueByState)

        /**
         * [DeferredAnimation] allows the animation setup to be deferred until a later time after
         * composition. [animate] can be used to set up a [DeferredAnimation]. Like other Transition
         * animations such as [Transition.animateFloat], [DeferredAnimation] also expects
         * [transitionSpec] and [targetValueByState] for the mapping from target state to animation
         * spec and target value, respectively.
         *
         * This overload of [animate] also allows forcing an initial value and/or velocity for the
         * animation, which is useful for handoff from a manual deferred phase to the automatic
         * transition phase.
         *
         * @param transitionSpec mapping from segment to animation spec
         * @param forcedInitialValue optional initial value to use for the animation, instead of the
         *   current value
         * @param forcedInitialVelocity optional initial velocity to use for the animation
         * @param targetValueByState mapping from target state to target value
         */
        public fun animate(
            transitionSpec: Segment<S>.() -> FiniteAnimationSpec<T>,
            forcedInitialValue: T? = null,
            forcedInitialVelocity: V? = null,
            targetValueByState: (state: S) -> T,
        ): State<T> {
            val animData: DeferredAnimationData<T, V> =
                data
                    ?: DeferredAnimationData(
                            TransitionAnimationState(
                                targetValueByState(currentState),
                                typeConverter.createZeroVectorFrom(
                                    targetValueByState(currentState)
                                ),
                                typeConverter,
                                label,
                            ),
                            transitionSpec,
                            targetValueByState,
                        )
                        .apply {
                            data = this
                            addAnimation(this.animation)
                        }
            return animData.apply {
                // Update animtion data with the latest mapping
                this.targetValueByState = targetValueByState
                this.transitionSpec = transitionSpec

                updateAnimationStates(segment, forcedInitialValue, forcedInitialVelocity)
            }
        }

        internal fun setupSeeking() {
            data?.apply {
                animation.updateInitialAndTargetValue(
                    targetValueByState(segment.initialState),
                    targetValueByState(segment.targetState),
                    segment.transitionSpec(),
                )
            }
        }
    }

    internal fun removeAnimation(deferredAnimation: DeferredAnimation<*, *>) {
        deferredAnimation.data?.animation?.let { removeAnimation(it) }
    }
}

@PublishedApi
internal class TransitionInstance<S> : Transition<S> {
    constructor(
        transitionState: TransitionState<S>,
        parentTransition: Transition<*>?,
        label: String? = null,
    ) : super(transitionState, parentTransition, label)

    @PublishedApi
    internal constructor(
        transitionState: TransitionState<S>,
        label: String? = null,
    ) : super(transitionState, null, label)

    internal constructor(
        initialState: S,
        parentTransition: Transition<*>? = null,
        label: String? = null,
    ) : super(initialState, parentTransition, label)

    @PublishedApi
    internal constructor(
        transitionState: MutableTransitionState<S>,
        label: String? = null,
    ) : super(transitionState as TransitionState<S>, null, label)
}

// When a TransitionAnimation doesn't need to be reset
private const val NoReset = -1f

// When the animation needs to be changed because of a target update
private const val ResetNoSnap = -2f

// When the animation should be reset to have the same start and end value
private const val ResetAnimationSnap = -3f

// Snap to the current state and set the initial and target values to the same thing
private const val ResetAnimationSnapCurrent = -4f

// Snap to the target state and set the initial and target values to the same thing
private const val ResetAnimationSnapTarget = -5f

/**
 * This creates a [Transition.DeferredAnimation], which will not animate until it is set up using
 * [Transition.DeferredAnimation.animate]. Once the animation is set up, it will animate from the
 * [currentState][Transition.currentState] to [targetState][Transition.targetState]. If the
 * [Transition] has already arrived at its target state at the time when the animation added, there
 * will be no animation.
 *
 * @param typeConverter A converter to convert any value of type [T] from/to an [AnimationVector]
 * @param label A label for differentiating this animation from others in android studio.
 */
@Suppress("BanRestrictTo")
@RestrictTo(RestrictTo.Scope.LIBRARY)
@Composable
public fun <S, T, V : AnimationVector> Transition<S>.createDeferredAnimation(
    typeConverter: TwoWayConverter<T, V>,
    label: String = "DeferredAnimation",
): Transition<S>.DeferredAnimation<T, V> {
    val lazyAnim = remember(this) { DeferredAnimation(typeConverter, label) }
    DisposableEffect(lazyAnim) { onDispose { removeAnimation(lazyAnim) } }
    if (isSeeking) {
        lazyAnim.setupSeeking()
    }
    return lazyAnim
}

/**
 * [createChildTransition] creates a child Transition based on the mapping between parent state to
 * child state provided in [transformToChildState]. This serves the following purposes:
 * 1) Hoist the child transition state into parent transition. Therefore the parent Transition will
 *    be aware of whether there's any on-going animation due to the same target state change. This
 *    will further allow sequential animation to be set up when all animations have finished.
 * 2) Separation of concerns. The child transition can respresent a much more simplified state
 *    transition when, for example, mapping from an enum parent state to a Boolean visible state for
 *    passing further down the compose tree. The child composables hence can be designed around
 *    handling a more simple and a more relevant state change.
 *
 * [label] is used to differentiate from other animations in the same transition in Android Studio.
 *
 * @sample androidx.compose.animation.core.samples.CreateChildTransitionSample
 */
@Composable
public inline fun <S, T> Transition<S>.createChildTransition(
    label: String = "ChildTransition",
    transformToChildState: @Composable (parentState: S) -> T,
): Transition<T> {
    // The initial state is only used to create the child transition (and while seeking), so read
    // the parent's current state directly instead of remembering it. Remembering it would keep the
    // parent state from the time the child was created reachable for as long as the child is in the
    // composition, e.g. AnimatedContent retaining its previous target state (b/573722095). Outside
    // of seeking, the read is not observed, so that the parent's current state changing doesn't
    // recompose the caller.
    val initialState =
        transformToChildState(
            if (isSeeking) currentState else Snapshot.withoutReadObservation { currentState }
        )
    val targetState = transformToChildState(this.targetState)
    val childTransition = createChildTransitionInternal(initialState, targetState, label)
    if (!isSeeking) {
        val pendingTargetState = pendingTargetState?.let { transformToChildState(it) }
        childTransition.updatePendingTarget(pendingTargetState)
    }
    return childTransition
}

@PublishedApi
@Composable
internal fun <S, T> Transition<S>.createChildTransitionInternal(
    initialState: T,
    targetState: T,
    childLabel: String,
): Transition<T> {
    val transition = remember(this) { TransitionInstance(initialState, this, childLabel) }

    DisposableEffect(transition) {
        addTransition(transition)
        onDispose { removeTransition(transition) }
    }

    if (isSeeking) {
        transition.setPlaytimeAfterInitialAndTargetStateEstablished(
            initialState,
            targetState,
            this.lastSeekedTimeNanos,
        )
    } else {
        transition.updateTarget(targetState)
        transition.isSeeking = false
    }
    return transition
}

/**
 * Creates an animation of type [T] as a part of the given [Transition]. This means the states of
 * this animation will be managed by the [Transition]. [typeConverter] will be used to convert
 * between type [T] and [AnimationVector] so that the animation system knows how to animate it.
 *
 * [targetValueByState] is used as a mapping from a target state to the target value of this
 * animation. [Transition] will be using this mapping to determine what value to target this
 * animation towards. __Note__ that [targetValueByState] is a composable function. This means the
 * mapping function could access states, [androidx.compose.runtime.CompositionLocal]s, themes, etc.
 * If the target value changes outside of a [Transition] run (i.e. when the [Transition] already
 * reached its [targetState]), the [Transition] will start running again to ensure this animation
 * reaches its new target smoothly.
 *
 * An optional [transitionSpec] can be provided to specify (potentially different) animation for
 * each pair of [Transition.Segment.initialState] and [Transition.Segment.targetState].
 * [FiniteAnimationSpec] includes any non-infinite animation, such as [tween], [spring], [keyframes]
 * and even [repeatable], but not [infiniteRepeatable]. By default, [transitionSpec] uses a [spring]
 * animation for all transition destinations.
 *
 * [label] is used to differentiate from other animations in the same transition in Android Studio.
 *
 * @return A [State] object, the value of which is updated by animation
 * @see updateTransition
 * @see rememberTransition
 * @see Transition.animateFloat
 * @see androidx.compose.animation.animateColor
 */
@Composable
public inline fun <S, T, V : AnimationVector> Transition<S>.animateValue(
    typeConverter: TwoWayConverter<T, V>,
    noinline transitionSpec: @Composable Transition.Segment<S>.() -> FiniteAnimationSpec<T> = {
        spring()
    },
    label: String = "ValueAnimation",
    targetValueByState: @Composable (state: S) -> T,
): State<T> {

    // The initial state is only used to initialize the animation (and while seeking), so read the
    // current state directly instead of remembering it. Remembering it would keep the state from
    // the time the animation was created reachable for as long as the animation is in the
    // composition, e.g. Crossfade retaining its previous target state (b/573722095). Outside of
    // seeking, the read is not observed, so that currentState changing doesn't recompose the
    // caller.
    val initialState =
        if (isSeeking) currentState else Snapshot.withoutReadObservation { currentState }
    val initialValue = targetValueByState(initialState)

    // `targetState` is changed in composition in rememberTransition before consumed here. Due to
    // b/393642162, this consumption will cause a 2nd recomposition, meaning this read will cause
    // recomposition for both the first and second frame of the animation. As a temporary
    // workaround, `derivedStateOf` is added here to avoid recomposing when the state value is the
    // same.
    val targetValue = targetValueByState(remember(this) { derivedStateOf { targetState } }.value)
    val animationSpec = transitionSpec(remember(this) { derivedStateOf { segment } }.value)

    return createTransitionAnimation(initialValue, targetValue, animationSpec, typeConverter, label)
}

@PublishedApi
@Composable
internal fun <S, T, V : AnimationVector> Transition<S>.createTransitionAnimation(
    initialValue: T,
    targetValue: T,
    animationSpec: FiniteAnimationSpec<T>,
    typeConverter: TwoWayConverter<T, V>,
    label: String,
): State<T> {
    val transitionAnimation =
        remember(this) {
            // Remember currently observes state reads in its calculation lambda, which leads to
            // recomposition on some state changes even though the lambda will not be invoked again.
            // Tracked at b/392921611. Until this is fixed, we need to explicitly disable state
            // observation in remember.
            Snapshot.withoutReadObservation {
                // Initialize the animation state to initialState value, so if it's added during a
                // transition run, it'll participate in the animation.
                // This is preferred because it's easy to opt out - Simply adding new animation once
                // currentState == targetState would opt out.
                TransitionAnimationState(
                    initialValue,
                    typeConverter.createZeroVectorFrom(targetValue),
                    typeConverter,
                    label,
                )
            }
        }
    UpdateInitialAndTargetValues(transitionAnimation, initialValue, targetValue, animationSpec)

    DisposableEffect(transitionAnimation) {
        addAnimation(transitionAnimation)
        onDispose { removeAnimation(transitionAnimation) }
    }
    return transitionAnimation
}

// This composable function is needed to contain recompositions caused by reads of the internal
// animation states to an internal recomposition scope. Without this function, the caller of
// animateValue gets recomposed when an animation starts.
@Composable
private fun <S, T, V : AnimationVector> Transition<S>.UpdateInitialAndTargetValues(
    transitionAnimation: Transition<S>.TransitionAnimationState<T, V>,
    initialValue: T,
    targetValue: T,
    animationSpec: FiniteAnimationSpec<T>,
) {
    if (isSeeking) {
        // In the case of seeking, we also need to update initial value as needed
        transitionAnimation.updateInitialAndTargetValue(initialValue, targetValue, animationSpec)
    } else {
        transitionAnimation.updateTargetValue(targetValue, animationSpec)
    }
}

// TODO: Remove noinline when b/174814083 is fixed.
/**
 * Creates a Float animation as a part of the given [Transition]. This means the states of this
 * animation will be managed by the [Transition].
 *
 * [targetValueByState] is used as a mapping from a target state to the target value of this
 * animation. [Transition] will be using this mapping to determine what value to target this
 * animation towards. __Note__ that [targetValueByState] is a composable function. This means the
 * mapping function could access states, [androidx.compose.runtime.CompositionLocal]s, themes, etc.
 * If the target value changes outside of a [Transition] run (i.e. when the [Transition] already
 * reached its [targetState]), the [Transition] will start running again to ensure this animation
 * reaches its new target smoothly.
 *
 * An optional [transitionSpec] can be provided to specify (potentially different) animation for
 * each pair of [Transition.Segment.initialState] and [Transition.Segment.targetState].
 * [FiniteAnimationSpec] includes any non-infinite animation, such as [tween], [spring], [keyframes]
 * and even [repeatable], but not [infiniteRepeatable]. By default, [transitionSpec] uses a [spring]
 * animation for all transition destinations.
 *
 * @sample androidx.compose.animation.core.samples.AnimateFloatSample
 *
 * [label] is used to differentiate from other animations in the same transition in Android Studio.
 *
 * @return A [State] object, the value of which is updated by animation
 * @see rememberTransition
 * @see updateTransition
 * @see Transition.animateValue
 * @see androidx.compose.animation.animateColor
 */
@Composable
public inline fun <S> Transition<S>.animateFloat(
    noinline transitionSpec: @Composable Transition.Segment<S>.() -> FiniteAnimationSpec<Float> = {
        spring()
    },
    label: String = "FloatAnimation",
    targetValueByState: @Composable (state: S) -> Float,
): State<Float> = animateValue(Float.VectorConverter, transitionSpec, label, targetValueByState)

/**
 * Creates a [Dp] animation as a part of the given [Transition]. This means the states of this
 * animation will be managed by the [Transition].
 *
 * [targetValueByState] is used as a mapping from a target state to the target value of this
 * animation. [Transition] will be using this mapping to determine what value to target this
 * animation towards. __Note__ that [targetValueByState] is a composable function. This means the
 * mapping function could access states, [androidx.compose.runtime.CompositionLocal]s, themes, etc.
 * If the target value changes outside of a [Transition] run (i.e. when the [Transition] already
 * reached its [targetState]), the [Transition] will start running again to ensure this animation
 * reaches its new target smoothly.
 *
 * An optional [transitionSpec] can be provided to specify (potentially different) animation for
 * each pair of [Transition.Segment.initialState] and [Transition.Segment.targetState].
 * [FiniteAnimationSpec] includes any non-infinite animation, such as [tween], [spring], [keyframes]
 * and even [repeatable], but not [infiniteRepeatable]. By default, [transitionSpec] uses a [spring]
 * animation for all transition destinations.
 *
 * [label] is used to differentiate from other animations in the same transition in Android Studio.
 *
 * @return A [State] object, the value of which is updated by animation
 */
@Composable
public inline fun <S> Transition<S>.animateDp(
    noinline transitionSpec: @Composable Transition.Segment<S>.() -> FiniteAnimationSpec<Dp> = {
        spring(visibilityThreshold = Dp.VisibilityThreshold)
    },
    label: String = "DpAnimation",
    targetValueByState: @Composable (state: S) -> Dp,
): State<Dp> = animateValue(Dp.VectorConverter, transitionSpec, label, targetValueByState)

/**
 * Creates an [Offset] animation as a part of the given [Transition]. This means the states of this
 * animation will be managed by the [Transition].
 *
 * [targetValueByState] is used as a mapping from a target state to the target value of this
 * animation. [Transition] will be using this mapping to determine what value to target this
 * animation towards. __Note__ that [targetValueByState] is a composable function. This means the
 * mapping function could access states, [androidx.compose.runtime.CompositionLocal]s, themes, etc.
 * If the target value changes outside of a [Transition] run (i.e. when the [Transition] already
 * reached its [targetState]), the [Transition] will start running again to ensure this animation
 * reaches its new target smoothly.
 *
 * An optional [transitionSpec] can be provided to specify (potentially different) animation for
 * each pair of [Transition.Segment.initialState] and [Transition.Segment.targetState].
 * [FiniteAnimationSpec] includes any non-infinite animation, such as [tween], [spring], [keyframes]
 * and even [repeatable], but not [infiniteRepeatable]. By default, [transitionSpec] uses a [spring]
 * animation for all transition destinations.
 *
 * [label] is used to differentiate from other animations in the same transition in Android Studio.
 *
 * @return A [State] object, the value of which is updated by animation
 */
@Composable
public inline fun <S> Transition<S>.animateOffset(
    noinline transitionSpec: @Composable Transition.Segment<S>.() -> FiniteAnimationSpec<Offset> = {
        spring(visibilityThreshold = Offset.VisibilityThreshold)
    },
    label: String = "OffsetAnimation",
    targetValueByState: @Composable (state: S) -> Offset,
): State<Offset> = animateValue(Offset.VectorConverter, transitionSpec, label, targetValueByState)

/**
 * Creates a [Size] animation as a part of the given [Transition]. This means the states of this
 * animation will be managed by the [Transition].
 *
 * [targetValueByState] is used as a mapping from a target state to the target value of this
 * animation. [Transition] will be using this mapping to determine what value to target this
 * animation towards. __Note__ that [targetValueByState] is a composable function. This means the
 * mapping function could access states, [androidx.compose.runtime.CompositionLocal]s, themes, etc.
 * If the target value changes outside of a [Transition] run (i.e. when the [Transition] already
 * reached its [targetState]), the [Transition] will start running again to ensure this animation
 * reaches its new target smoothly.
 *
 * An optional [transitionSpec] can be provided to specify (potentially different) animation for
 * each pair of [Transition.Segment.initialState] and [Transition.Segment.targetState].
 * [FiniteAnimationSpec] includes any non-infinite animation, such as [tween], [spring], [keyframes]
 * and even [repeatable], but not [infiniteRepeatable]. By default, [transitionSpec] uses a [spring]
 * animation for all transition destinations.
 *
 * [label] is used to differentiate from other animations in the same transition in Android Studio.
 *
 * @return A [State] object, the value of which is updated by animation
 */
@Composable
public inline fun <S> Transition<S>.animateSize(
    noinline transitionSpec: @Composable Transition.Segment<S>.() -> FiniteAnimationSpec<Size> = {
        spring(visibilityThreshold = Size.VisibilityThreshold)
    },
    label: String = "SizeAnimation",
    targetValueByState: @Composable (state: S) -> Size,
): State<Size> = animateValue(Size.VectorConverter, transitionSpec, label, targetValueByState)

/**
 * Creates a [IntOffset] animation as a part of the given [Transition]. This means the states of
 * this animation will be managed by the [Transition].
 *
 * [targetValueByState] is used as a mapping from a target state to the target value of this
 * animation. [Transition] will be using this mapping to determine what value to target this
 * animation towards. __Note__ that [targetValueByState] is a composable function. This means the
 * mapping function could access states, [androidx.compose.runtime.CompositionLocal]s, themes, etc.
 * If the target value changes outside of a [Transition] run (i.e. when the [Transition] already
 * reached its [targetState]), the [Transition] will start running again to ensure this animation
 * reaches its new target smoothly.
 *
 * An optional [transitionSpec] can be provided to specify (potentially different) animation for
 * each pair of [Transition.Segment.initialState] and [Transition.Segment.targetState].
 * [FiniteAnimationSpec] includes any non-infinite animation, such as [tween], [spring], [keyframes]
 * and even [repeatable], but not [infiniteRepeatable]. By default, [transitionSpec] uses a [spring]
 * animation for all transition destinations.
 *
 * [label] is used to differentiate from other animations in the same transition in Android Studio.
 *
 * @return A [State] object, the value of which is updated by animation
 */
@Composable
public inline fun <S> Transition<S>.animateIntOffset(
    noinline transitionSpec:
        @Composable
        Transition.Segment<S>.() -> FiniteAnimationSpec<IntOffset> =
        {
            spring(visibilityThreshold = IntOffset(1, 1))
        },
    label: String = "IntOffsetAnimation",
    targetValueByState: @Composable (state: S) -> IntOffset,
): State<IntOffset> =
    animateValue(IntOffset.VectorConverter, transitionSpec, label, targetValueByState)

/**
 * Creates a [Int] animation as a part of the given [Transition]. This means the states of this
 * animation will be managed by the [Transition].
 *
 * [targetValueByState] is used as a mapping from a target state to the target value of this
 * animation. [Transition] will be using this mapping to determine what value to target this
 * animation towards. __Note__ that [targetValueByState] is a composable function. This means the
 * mapping function could access states, [androidx.compose.runtime.CompositionLocal]s, themes, etc.
 * If the target value changes outside of a [Transition] run (i.e. when the [Transition] already
 * reached its [targetState]), the [Transition] will start running again to ensure this animation
 * reaches its new target smoothly.
 *
 * An optional [transitionSpec] can be provided to specify (potentially different) animation for
 * each pair of [Transition.Segment.initialState] and [Transition.Segment.targetState].
 * [FiniteAnimationSpec] includes any non-infinite animation, such as [tween], [spring], [keyframes]
 * and even [repeatable], but not [infiniteRepeatable]. By default, [transitionSpec] uses a [spring]
 * animation for all transition destinations.
 *
 * [label] is used to differentiate from other animations in the same transition in Android Studio.
 *
 * @return A [State] object, the value of which is updated by animation
 */
@Composable
public inline fun <S> Transition<S>.animateInt(
    noinline transitionSpec: @Composable Transition.Segment<S>.() -> FiniteAnimationSpec<Int> = {
        spring(visibilityThreshold = 1)
    },
    label: String = "IntAnimation",
    targetValueByState: @Composable (state: S) -> Int,
): State<Int> = animateValue(Int.VectorConverter, transitionSpec, label, targetValueByState)

/**
 * Creates a [IntSize] animation as a part of the given [Transition]. This means the states of this
 * animation will be managed by the [Transition].
 *
 * [targetValueByState] is used as a mapping from a target state to the target value of this
 * animation. [Transition] will be using this mapping to determine what value to target this
 * animation towards. __Note__ that [targetValueByState] is a composable function. This means the
 * mapping function could access states, [androidx.compose.runtime.CompositionLocal]s, themes, etc.
 * If the target value changes outside of a [Transition] run (i.e. when the [Transition] already
 * reached its [targetState]), the [Transition] will start running again to ensure this animation
 * reaches its new target smoothly.
 *
 * An optional [transitionSpec] can be provided to specify (potentially different) animation for
 * each pair of [Transition.Segment.initialState] and [Transition.Segment.targetState].
 * [FiniteAnimationSpec] includes any non-infinite animation, such as [tween], [spring], [keyframes]
 * and even [repeatable], but not [infiniteRepeatable]. By default, [transitionSpec] uses a [spring]
 * animation for all transition destinations.
 *
 * [label] is used to differentiate from other animations in the same transition in Android Studio.
 *
 * @return A [State] object, the value of which is updated by animation
 */
@Composable
public inline fun <S> Transition<S>.animateIntSize(
    noinline transitionSpec: @Composable Transition.Segment<S>.() -> FiniteAnimationSpec<IntSize> =
        {
            spring(visibilityThreshold = IntSize(1, 1))
        },
    label: String = "IntSizeAnimation",
    targetValueByState: @Composable (state: S) -> IntSize,
): State<IntSize> = animateValue(IntSize.VectorConverter, transitionSpec, label, targetValueByState)

/**
 * Creates a [Rect] animation as a part of the given [Transition]. This means the states of this
 * animation will be managed by the [Transition].
 *
 * [targetValueByState] is used as a mapping from a target state to the target value of this
 * animation. [Transition] will be using this mapping to determine what value to target this
 * animation towards. __Note__ that [targetValueByState] is a composable function. This means the
 * mapping function could access states, [androidx.compose.runtime.CompositionLocal]s, themes, etc.
 * If the target value changes outside of a [Transition] run (i.e. when the [Transition] already
 * reached its [targetState]), the [Transition] will start running again to ensure this animation
 * reaches its new target smoothly.
 *
 * An optional [transitionSpec] can be provided to specify (potentially different) animation for
 * each pair of [Transition.Segment.initialState] and [Transition.Segment.targetState].
 * [FiniteAnimationSpec] includes any non-infinite animation, such as [tween], [spring], [keyframes]
 * and even [repeatable], but not [infiniteRepeatable]. By default, [transitionSpec] uses a [spring]
 * animation for all transition destinations.
 *
 * [label] is used to differentiate from other animations in the same transition in Android Studio.
 *
 * @return A [State] object, the value of which is updated by animation
 */
@Composable
public inline fun <S> Transition<S>.animateRect(
    noinline transitionSpec: @Composable Transition.Segment<S>.() -> FiniteAnimationSpec<Rect> = {
        spring(visibilityThreshold = Rect.VisibilityThreshold)
    },
    label: String = "RectAnimation",
    targetValueByState: @Composable (state: S) -> Rect,
): State<Rect> = animateValue(Rect.VectorConverter, transitionSpec, label, targetValueByState)
