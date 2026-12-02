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

package androidx.compose.remote.creation.compose.state

import androidx.annotation.FloatRange
import androidx.annotation.IntRange
import androidx.annotation.RestrictTo
import androidx.compose.remote.core.operations.utilities.easing.FloatAnimation
import androidx.compose.runtime.Immutable
import kotlin.math.sqrt

/** Specification for animations in Remote Compose. */
public sealed interface RemoteAnimationSpec {
    /**
     * Creates an animated [RemoteFloat] based on the provided [targetValue] and animation
     * parameters.
     *
     * @param targetValue The target value to animate towards.
     * @param initialValue Optional initial value if animating from a start value, or [Float.NaN] to
     *   start from the current value without an explicit initial value.
     * @param wrap Optional wrap modulo bound (e.g. 360f for angles), or [Float.NaN] for no
     *   wrapping.
     * @return An animated [RemoteFloat].
     */
    public fun animate(
        targetValue: RemoteFloat,
        initialValue: Float = Float.NaN,
        wrap: Float = Float.NaN,
    ): RemoteFloat
}

/** Defines the easing curve used for Remote Compose animations. */
@Immutable
public class RemoteEasing
internal constructor(
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public val type: Int,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public val spec: FloatArray? = null,
) {
    public companion object {
        /** Standard cubic bezier easing curve. */
        public val Standard: RemoteEasing = RemoteEasing(CUBIC_STANDARD)

        /** Linear easing curve with a constant rate of change. */
        public val Linear: RemoteEasing = RemoteEasing(CUBIC_LINEAR)

        /** Easing curve that starts slowly and accelerates toward the end. */
        public val Accelerate: RemoteEasing = RemoteEasing(CUBIC_ACCELERATE)

        /** Easing curve that starts quickly and decelerates toward the end. */
        public val Decelerate: RemoteEasing = RemoteEasing(CUBIC_DECELERATE)

        /** Easing curve that pulls back slightly before moving forward. */
        public val Anticipate: RemoteEasing = RemoteEasing(CUBIC_ANTICIPATE)

        /** Easing curve that overshoots the target before settling. */
        public val Overshoot: RemoteEasing = RemoteEasing(CUBIC_OVERSHOOT)

        /** Easing curve that bounces at the end of the transition. */
        public val Bounce: RemoteEasing = RemoteEasing(EASE_OUT_BOUNCE)

        /** Easing curve that oscillates elastically at the end of the transition. */
        public val Elastic: RemoteEasing = RemoteEasing(EASE_OUT_ELASTIC)

        /**
         * Creates a custom cubic bezier [RemoteEasing] curve from the control points `(x1, y1)` and
         * `(x2, y2)`.
         *
         * @param x1 The x-coordinate of the first control point.
         * @param y1 The y-coordinate of the first control point.
         * @param x2 The x-coordinate of the second control point.
         * @param y2 The y-coordinate of the second control point.
         * @return A custom cubic bezier [RemoteEasing].
         */
        public fun cubic(x1: Float, y1: Float, x2: Float, y2: Float): RemoteEasing =
            RemoteEasing(CUBIC_CUSTOM, floatArrayOf(x1, y1, x2, y2))

        /**
         * Creates a custom spline [RemoteEasing] curve that interpolates through [points].
         *
         * @param points The control points defining the spline curve.
         * @return A custom spline [RemoteEasing].
         */
        public fun spline(points: FloatArray): RemoteEasing =
            RemoteEasing(SPLINE_CUSTOM, points.copyOf())
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteEasing) return false
        if (type != other.type) return false
        if (spec != null) {
            if (other.spec == null) return false
            if (!spec.contentEquals(other.spec)) return false
        } else if (other.spec != null) return false
        return true
    }

    override fun hashCode(): Int {
        var result = type
        result = 31 * result + (spec?.contentHashCode() ?: 0)
        return result
    }

    override fun toString(): String = "RemoteEasing(type=$type, spec=${spec?.contentToString()})"
}

/**
 * Easing-based animation specification with a fixed duration.
 *
 * @property durationMillis The duration of the animation in milliseconds.
 * @property easing The easing curve to apply.
 */
@Immutable
public class RemoteTweenSpec(
    @IntRange(from = 0) public val durationMillis: Int = 300,
    public val easing: RemoteEasing = RemoteEasing.Standard,
) : RemoteAnimationSpec {
    init {
        require(durationMillis >= 0) { "durationMillis must be non-negative: $durationMillis" }
    }

    override fun animate(targetValue: RemoteFloat, initialValue: Float, wrap: Float): RemoteFloat {
        val durationSec = durationMillis / 1000f
        val anim =
            FloatAnimation.packToFloatArray(
                durationSec,
                easing.type,
                easing.spec,
                initialValue,
                wrap,
            )
        return animatedRemoteFloat(input = targetValue, anim = anim)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteTweenSpec) return false
        if (durationMillis != other.durationMillis) return false
        if (easing != other.easing) return false
        return true
    }

    override fun hashCode(): Int {
        var result = durationMillis
        result = 31 * result + easing.hashCode()
        return result
    }

    override fun toString(): String =
        "RemoteTweenSpec(durationMillis=$durationMillis, easing=$easing)"
}

/**
 * Physics-based spring animation specification.
 *
 * @property stiffness The stiffness/tension of the spring.
 * @property dampingRatio The damping ratio (1.0 = critically damped, < 1.0 = bouncy).
 * @property stopThreshold The threshold at which the spring is considered at rest.
 * @property boundaryMode Engine boundary mode (0 = standard/no bounds).
 */
internal class RemoteSpringSpec(
    val stiffness: Float = 50f,
    val dampingRatio: Float = 1f,
    val stopThreshold: Float = 0.001f,
    val boundaryMode: Int = 0,
) : RemoteAnimationSpec {
    init {
        require(stiffness > 0) { "stiffness must be greater than 0: $stiffness" }
        require(dampingRatio >= 0) { "dampingRatio must be non-negative: $dampingRatio" }
        require(stopThreshold > 0) { "stopThreshold must be greater than 0: $stopThreshold" }
    }

    override fun animate(targetValue: RemoteFloat, initialValue: Float, wrap: Float): RemoteFloat {
        require(initialValue.isNaN()) { "initialValue is not supported for RemoteSpringSpec" }
        require(wrap.isNaN()) { "wrap is not supported for RemoteSpringSpec" }
        val dampingCoefficient = 2f * dampingRatio * sqrt(stiffness)
        val encodedBoundaryMode = Float.fromBits(boundaryMode)
        val anim =
            floatArrayOf(
                0f, // duration = 0f explicitly signals SpringStopEngine
                stiffness,
                dampingCoefficient,
                stopThreshold,
                encodedBoundaryMode,
            )
        return animatedRemoteFloat(input = targetValue, anim = anim)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteSpringSpec) return false
        if (stiffness != other.stiffness) return false
        if (dampingRatio != other.dampingRatio) return false
        if (stopThreshold != other.stopThreshold) return false
        if (boundaryMode != other.boundaryMode) return false
        return true
    }

    override fun hashCode(): Int {
        var result = stiffness.hashCode()
        result = 31 * result + dampingRatio.hashCode()
        result = 31 * result + stopThreshold.hashCode()
        result = 31 * result + boundaryMode
        return result
    }

    override fun toString(): String =
        "RemoteSpringSpec(stiffness=$stiffness, dampingRatio=$dampingRatio, stopThreshold=$stopThreshold, boundaryMode=$boundaryMode)"
}

/**
 * Creates a [RemoteAnimationSpec] with the given duration in milliseconds and easing curve.
 *
 * Example of animating alpha with a fixed-duration tween specification:
 *
 * @sample androidx.compose.remote.creation.compose.samples.AnimateRemoteFloatSample
 * @param durationMillis Duration of the animation in milliseconds.
 * @param easing Easing curve to apply.
 * @return A [RemoteTweenSpec] configured with [durationMillis] and [easing].
 */
public fun remoteTween(
    @IntRange(from = 0) durationMillis: Int = 300,
    easing: RemoteEasing = RemoteEasing.Standard,
): RemoteTweenSpec = RemoteTweenSpec(durationMillis = durationMillis, easing = easing)

/**
 * Creates a [RemoteAnimationSpec] for physics-based spring animations.
 *
 * Example of animating size with a spring specification:
 *
 * @sample androidx.compose.remote.creation.compose.samples.AnimateRemoteDpSample
 * @param dampingRatio Damping ratio (1.0 = no bounce, < 1.0 = bouncy).
 * @param stiffness Spring stiffness.
 * @param stopThreshold Threshold for stopping velocity/displacement.
 * @param boundaryMode Boundary mode for the spring.
 * @return A spring [RemoteAnimationSpec].
 */
public fun remoteSpring(
    @FloatRange(from = 0.0, to = 1.0) dampingRatio: Float = 1f,
    @FloatRange(from = 0.0, fromInclusive = false) stiffness: Float = 50f,
    @FloatRange(from = 0.0, fromInclusive = false) stopThreshold: Float = 0.001f,
    boundaryMode: Int = 0,
): RemoteAnimationSpec =
    RemoteSpringSpec(
        stiffness = stiffness,
        dampingRatio = dampingRatio,
        stopThreshold = stopThreshold,
        boundaryMode = boundaryMode,
    )

/**
 * Returns a [RemoteFloat] that animates towards [targetValue] whenever it changes.
 *
 * Example of animating a [RemoteFloat] alpha value when state changes:
 *
 * @sample androidx.compose.remote.creation.compose.samples.AnimateRemoteFloatSample
 * @param targetValue The target value to animate towards.
 * @param animationSpec The specification for the animation (e.g. [remoteTween] or [remoteSpring]).
 * @param initialValue Optional initial value if animating from a start value, or [Float.NaN] to
 *   start from the current value without an explicit initial value.
 * @param wrap Optional wrap modulo bound (e.g. 360f for angles), or [Float.NaN] for no wrapping.
 * @return An animated [RemoteFloat] tracking [targetValue].
 */
public fun animateRemoteFloatAsState(
    targetValue: RemoteFloat,
    animationSpec: RemoteAnimationSpec = remoteTween(),
    initialValue: Float = Float.NaN,
    wrap: Float = Float.NaN,
): RemoteFloat {
    val constTarget = targetValue.constantValueOrNull
    val specSafe =
        when (animationSpec) {
            is RemoteTweenSpec ->
                animationSpec.durationMillis > 0 &&
                    animationSpec.easing.type != CUBIC_CUSTOM &&
                    animationSpec.easing.type != SPLINE_CUSTOM
            is RemoteSpringSpec ->
                initialValue.isNaN() &&
                    animationSpec.boundaryMode == 0 &&
                    animationSpec.stiffness.isFinite() &&
                    animationSpec.dampingRatio.isFinite() &&
                    animationSpec.stopThreshold.isFinite() &&
                    (2f * animationSpec.dampingRatio * sqrt(animationSpec.stiffness)).isFinite()
        }
    if (
        constTarget != null &&
            constTarget.isFinite() &&
            specSafe &&
            wrap.isNaN() &&
            (initialValue.isNaN() || initialValue.toRawBits() == constTarget.toRawBits())
    ) {
        return targetValue
    }
    return animationSpec.animate(
        targetValue = targetValue,
        initialValue = initialValue,
        wrap = wrap,
    )
}

/**
 * Returns a [RemoteDp] that animates towards [targetValue] whenever it changes.
 *
 * Example of animating a [RemoteDp] dimension when state changes:
 *
 * @sample androidx.compose.remote.creation.compose.samples.AnimateRemoteDpSample
 * @param targetValue The target value to animate towards.
 * @param animationSpec The specification for the animation (e.g. [remoteTween] or [remoteSpring]).
 * @param initialValue Optional initial value if animating from a start value, or [Float.NaN] to
 *   start from the current value without an explicit initial value.
 * @return An animated [RemoteDp] tracking [targetValue].
 */
public fun animateRemoteDpAsState(
    targetValue: RemoteDp,
    animationSpec: RemoteAnimationSpec = remoteTween(),
    initialValue: Float = Float.NaN,
): RemoteDp =
    RemoteDp(
        value =
            animateRemoteFloatAsState(
                targetValue = targetValue.value,
                animationSpec = animationSpec,
                initialValue = initialValue,
            )
    )
