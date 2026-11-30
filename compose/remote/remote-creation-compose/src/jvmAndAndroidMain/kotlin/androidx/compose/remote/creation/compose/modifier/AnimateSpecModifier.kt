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

package androidx.compose.remote.creation.compose.modifier

import androidx.annotation.IntRange
import androidx.annotation.RestrictTo
import androidx.compose.remote.core.operations.layout.animation.AnimationSpec.ANIMATION
import androidx.compose.remote.core.operations.layout.animation.AnimationSpec.SEQUENCE
import androidx.compose.remote.core.operations.utilities.easing.GeneralEasing
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.remote.creation.compose.state.RemoteTweenSpec
import androidx.compose.remote.creation.compose.state.remoteTween
import androidx.compose.remote.creation.modifiers.AnimateSpecModifier as CreationAnimateSpecModifier
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable

/** Transition effect applied when a component enters a state layout. */
@Immutable
public class RemoteEnterTransition
internal constructor(internal val animation: ANIMATION, internal val functionId: Int = -1) {
    public companion object {
        /** Fades the component in from transparent to opaque. */
        public val FadeIn: RemoteEnterTransition = RemoteEnterTransition(ANIMATION.FADE_IN)

        /** Slides the component in towards the left. */
        public val SlideInLeft: RemoteEnterTransition = RemoteEnterTransition(ANIMATION.SLIDE_LEFT)

        /** Slides the component in towards the right. */
        public val SlideInRight: RemoteEnterTransition =
            RemoteEnterTransition(ANIMATION.SLIDE_RIGHT)

        /** Slides the component in towards the top. */
        public val SlideInTop: RemoteEnterTransition = RemoteEnterTransition(ANIMATION.SLIDE_TOP)

        /** Slides the component in towards the bottom. */
        public val SlideInBottom: RemoteEnterTransition =
            RemoteEnterTransition(ANIMATION.SLIDE_BOTTOM)

        /** Rotates the component during entry. */
        public val Rotate: RemoteEnterTransition = RemoteEnterTransition(ANIMATION.ROTATE)

        /** Applies a particle effect during entry. */
        public val Particle: RemoteEnterTransition = RemoteEnterTransition(ANIMATION.PARTICLE)

        /**
         * Applies a custom float function animation during entry.
         *
         * @param functionId The identifier of the custom float animation function.
         * @return a [RemoteEnterTransition] for [functionId]
         */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun Custom(functionId: Int): RemoteEnterTransition =
            RemoteEnterTransition(ANIMATION.CUSTOM, functionId)
    }

    override fun equals(other: Any?): Boolean =
        other is RemoteEnterTransition &&
            animation == other.animation &&
            functionId == other.functionId

    override fun hashCode(): Int = 31 * animation.hashCode() + functionId

    override fun toString(): String =
        if (functionId != -1) "RemoteEnterTransition.${animation.name}($functionId)"
        else "RemoteEnterTransition.${animation.name}"
}

/** Transition effect applied when a component exits a state layout. */
@Immutable
public class RemoteExitTransition
internal constructor(internal val animation: ANIMATION, internal val functionId: Int = -1) {
    public companion object {
        /** Fades the component out from opaque to transparent. */
        public val FadeOut: RemoteExitTransition = RemoteExitTransition(ANIMATION.FADE_OUT)

        /** Slides the component out towards the left. */
        public val SlideOutLeft: RemoteExitTransition = RemoteExitTransition(ANIMATION.SLIDE_LEFT)

        /** Slides the component out towards the right. */
        public val SlideOutRight: RemoteExitTransition = RemoteExitTransition(ANIMATION.SLIDE_RIGHT)

        /** Slides the component out towards the top. */
        public val SlideOutTop: RemoteExitTransition = RemoteExitTransition(ANIMATION.SLIDE_TOP)

        /** Slides the component out towards the bottom. */
        public val SlideOutBottom: RemoteExitTransition =
            RemoteExitTransition(ANIMATION.SLIDE_BOTTOM)

        /** Rotates the component during exit. */
        public val Rotate: RemoteExitTransition = RemoteExitTransition(ANIMATION.ROTATE)

        /** Applies a particle effect during exit. */
        public val Particle: RemoteExitTransition = RemoteExitTransition(ANIMATION.PARTICLE)

        /**
         * Applies a custom float function animation during exit.
         *
         * @param functionId The identifier of the custom float animation function.
         * @return a [RemoteExitTransition] for [functionId]
         */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun Custom(functionId: Int): RemoteExitTransition =
            RemoteExitTransition(ANIMATION.CUSTOM, functionId)
    }

    override fun equals(other: Any?): Boolean =
        other is RemoteExitTransition &&
            animation == other.animation &&
            functionId == other.functionId

    override fun hashCode(): Int = 31 * animation.hashCode() + functionId

    override fun toString(): String =
        if (functionId != -1) "RemoteExitTransition.${animation.name}($functionId)"
        else "RemoteExitTransition.${animation.name}"
}

internal data class AnimateSpecModifier(
    val animationId: Int,
    val motionDuration: Float,
    val motionEasingType: Int,
    val visibilityDuration: Float,
    val visibilityEasingType: Int,
    val enterAnimation: ANIMATION,
    val exitAnimation: ANIMATION,
    val enterFunctionId: Int = -1,
    val exitFunctionId: Int = -1,
    val enterSequence: SEQUENCE = SEQUENCE.CONCURRENT,
    val exitSequence: SEQUENCE = SEQUENCE.CONCURRENT,
) : RemoteModifier.Element {
    override fun RemoteStateScope.toRecordingModifierElement(): RecordingModifier.Element {
        return CreationAnimateSpecModifier(
            animationId,
            motionDuration,
            motionEasingType,
            visibilityDuration,
            visibilityEasingType,
            enterAnimation,
            exitAnimation,
            enterFunctionId,
            exitFunctionId,
            enterSequence,
            exitSequence,
        )
    }
}

/**
 * Marks this component as a shared element that smoothly interpolates its layout bounds and
 * position between states in a
 * [androidx.compose.remote.creation.compose.layout.RemoteAllStatesLayout].
 *
 * @sample androidx.compose.remote.creation.compose.samples.SharedElementSample
 * @param key Unique positive integer identifier matching this element across states.
 * @param spec Animation specification for bounds and position (e.g. [remoteTween]). Defaults to
 *   `remoteTween()`.
 * @param enter The [RemoteEnterTransition] effect when the component enters the layout. Defaults to
 *   [RemoteEnterTransition.FadeIn].
 * @param exit The [RemoteExitTransition] effect when the component exits the layout. Defaults to
 *   [RemoteExitTransition.FadeOut].
 * @return A [RemoteModifier] that marks this component as a shared element.
 * @throws IllegalArgumentException if [key] is not positive (`<= 0`).
 */
@Stable
public fun RemoteModifier.sharedElement(
    @IntRange(from = 1) key: Int,
    spec: RemoteTweenSpec = remoteTween(),
    enter: RemoteEnterTransition = RemoteEnterTransition.FadeIn,
    exit: RemoteExitTransition = RemoteExitTransition.FadeOut,
): RemoteModifier {
    require(key > 0) { "Shared element key must be positive (0 and -1 are reserved)" }
    val duration = spec.durationMillis.toFloat()
    val easing = spec.easing.type
    return then(
        AnimateSpecModifier(
            animationId = key,
            motionDuration = duration,
            motionEasingType = easing,
            visibilityDuration = duration,
            visibilityEasingType = easing,
            enterAnimation = enter.animation,
            exitAnimation = exit.animation,
            enterFunctionId = enter.functionId,
            exitFunctionId = exit.functionId,
        )
    )
}

/**
 * Marks this component as a shared bounds container that smoothly transitions its bounds, position,
 * and styling between states in a state layout.
 *
 * @param key unique positive integer identifier matching this container across states
 * @param spec animation specification for bounds and transforms (e.g. [remoteTween]). Defaults to
 *   `remoteTween()`.
 * @param enter The [RemoteEnterTransition] effect when the component enters the layout. Defaults to
 *   [RemoteEnterTransition.FadeIn].
 * @param exit The [RemoteExitTransition] effect when the component exits the layout. Defaults to
 *   [RemoteExitTransition.FadeOut].
 * @return a [RemoteModifier] that marks this component as a shared bounds container
 * @throws IllegalArgumentException if [key] is not positive (`<= 0`).
 */
@Stable
public fun RemoteModifier.sharedBounds(
    @IntRange(from = 1) key: Int,
    spec: RemoteTweenSpec = remoteTween(),
    enter: RemoteEnterTransition = RemoteEnterTransition.FadeIn,
    exit: RemoteExitTransition = RemoteExitTransition.FadeOut,
): RemoteModifier = sharedElement(key = key, spec = spec, enter = enter, exit = exit)

/**
 * Applies enter and exit visibility transitions to a component in a state layout.
 *
 * @param enter The [RemoteEnterTransition] effect when the component enters the layout. Defaults to
 *   [RemoteEnterTransition.FadeIn].
 * @param exit The [RemoteExitTransition] effect when the component exits the layout. Defaults to
 *   [RemoteExitTransition.FadeOut].
 * @param spec animation specification for visibility transitions (e.g. [remoteTween]). Defaults to
 *   `remoteTween()`.
 * @param animationId non-zero identifier for the animation (-1 for default non-shared transition)
 * @return a [RemoteModifier] that applies [enter] and [exit] transitions
 */
@Stable
public fun RemoteModifier.animateEnterExit(
    enter: RemoteEnterTransition = RemoteEnterTransition.FadeIn,
    exit: RemoteExitTransition = RemoteExitTransition.FadeOut,
    spec: RemoteTweenSpec = remoteTween(),
    animationId: Int = -1,
): RemoteModifier {
    require(animationId != 0) { "Animation ID cannot be 0 (reserved for disabled animations)" }
    val duration = spec.durationMillis.toFloat()
    val easing = spec.easing.type
    return then(
        AnimateSpecModifier(
            animationId = animationId,
            motionDuration = duration,
            motionEasingType = easing,
            visibilityDuration = duration,
            visibilityEasingType = easing,
            enterAnimation = enter.animation,
            exitAnimation = exit.animation,
            enterFunctionId = enter.functionId,
            exitFunctionId = exit.functionId,
        )
    )
}

/**
 * Applies an animation specification for shared bounds and visibility transitions to a component.
 *
 * @param animationId identifier used to match elements for shared transitions (-1 for auto).
 *   Defaults to `-1`.
 * @param motionSpec animation specification for motion/bounds transitions (e.g. [remoteTween]).
 *   Defaults to `remoteTween()`.
 * @param visibilitySpec animation specification for enter/exit visibility transitions. Defaults to
 *   `motionSpec`.
 * @param enter The [RemoteEnterTransition] effect when the component enters the layout. Defaults to
 *   [RemoteEnterTransition.FadeIn].
 * @param exit The [RemoteExitTransition] effect when the component exits the layout. Defaults to
 *   [RemoteExitTransition.FadeOut].
 * @param enabled whether animation transitions are enabled for this component. Defaults to `true`.
 * @return a [RemoteModifier] that applies the animation specification
 */
@Stable
public fun RemoteModifier.animationSpec(
    animationId: Int = -1,
    motionSpec: RemoteTweenSpec = remoteTween(),
    visibilitySpec: RemoteTweenSpec = motionSpec,
    enter: RemoteEnterTransition = RemoteEnterTransition.FadeIn,
    exit: RemoteExitTransition = RemoteExitTransition.FadeOut,
    enabled: Boolean = true,
): RemoteModifier {
    return then(
        AnimateSpecModifier(
            animationId = if (enabled) animationId else 0,
            motionDuration = motionSpec.durationMillis.toFloat(),
            motionEasingType = motionSpec.easing.type,
            visibilityDuration = visibilitySpec.durationMillis.toFloat(),
            visibilityEasingType = visibilitySpec.easing.type,
            enterAnimation = enter.animation,
            exitAnimation = exit.animation,
            enterFunctionId = enter.functionId,
            exitFunctionId = exit.functionId,
        )
    )
}

/**
 * Applies an animation specification to match elements for shared transitions across states.
 *
 * @return a [RemoteModifier] that applies the animation specification
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteModifier.animationSpec(
    animationId: Int = -1,
    motionDuration: Float = 300f,
    motionEasingType: Int = GeneralEasing.CUBIC_STANDARD,
    visibilityDuration: Float = motionDuration,
    visibilityEasingType: Int = motionEasingType,
    enterAnimation: ANIMATION = ANIMATION.FADE_IN,
    exitAnimation: ANIMATION = ANIMATION.FADE_OUT,
    enterFunctionId: Int = -1,
    exitFunctionId: Int = -1,
    enterSequence: SEQUENCE = SEQUENCE.CONCURRENT,
    exitSequence: SEQUENCE = SEQUENCE.CONCURRENT,
    enabled: Boolean = true,
): RemoteModifier {
    val id = if (enabled) animationId else 0
    return then(
        AnimateSpecModifier(
            animationId = id,
            motionDuration = motionDuration,
            motionEasingType = motionEasingType,
            visibilityDuration = visibilityDuration,
            visibilityEasingType = visibilityEasingType,
            enterAnimation = enterAnimation,
            exitAnimation = exitAnimation,
            enterFunctionId = enterFunctionId,
            exitFunctionId = exitFunctionId,
            enterSequence = enterSequence,
            exitSequence = exitSequence,
        )
    )
}
