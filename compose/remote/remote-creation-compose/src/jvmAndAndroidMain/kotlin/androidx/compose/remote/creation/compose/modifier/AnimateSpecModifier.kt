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

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Immutable
public class RemoteEnterTransition
internal constructor(internal val animation: ANIMATION, internal val functionId: Int = -1) {
    public companion object {
        public val FadeIn: RemoteEnterTransition = RemoteEnterTransition(ANIMATION.FADE_IN)

        public val SlideInLeft: RemoteEnterTransition = RemoteEnterTransition(ANIMATION.SLIDE_LEFT)

        public val SlideInRight: RemoteEnterTransition =
            RemoteEnterTransition(ANIMATION.SLIDE_RIGHT)

        public val SlideInTop: RemoteEnterTransition = RemoteEnterTransition(ANIMATION.SLIDE_TOP)

        public val SlideInBottom: RemoteEnterTransition =
            RemoteEnterTransition(ANIMATION.SLIDE_BOTTOM)

        public val Rotate: RemoteEnterTransition = RemoteEnterTransition(ANIMATION.ROTATE)

        public val Particle: RemoteEnterTransition = RemoteEnterTransition(ANIMATION.PARTICLE)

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

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Immutable
public class RemoteExitTransition
internal constructor(internal val animation: ANIMATION, internal val functionId: Int = -1) {
    public companion object {
        public val FadeOut: RemoteExitTransition = RemoteExitTransition(ANIMATION.FADE_OUT)

        public val SlideOutLeft: RemoteExitTransition = RemoteExitTransition(ANIMATION.SLIDE_LEFT)

        public val SlideOutRight: RemoteExitTransition = RemoteExitTransition(ANIMATION.SLIDE_RIGHT)

        public val SlideOutTop: RemoteExitTransition = RemoteExitTransition(ANIMATION.SLIDE_TOP)

        public val SlideOutBottom: RemoteExitTransition =
            RemoteExitTransition(ANIMATION.SLIDE_BOTTOM)

        public val Rotate: RemoteExitTransition = RemoteExitTransition(ANIMATION.ROTATE)

        public val Particle: RemoteExitTransition = RemoteExitTransition(ANIMATION.PARTICLE)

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

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteModifier.sharedElement(
    key: Int,
    spec: RemoteTweenSpec = remoteTween(),
    enter: RemoteEnterTransition = RemoteEnterTransition.FadeIn,
    exit: RemoteExitTransition = RemoteExitTransition.FadeOut,
): RemoteModifier {
    require(key != 0) { "Shared element key cannot be 0 (reserved for disabled animations)" }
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

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteModifier.sharedBounds(
    key: Int,
    spec: RemoteTweenSpec = remoteTween(),
    enter: RemoteEnterTransition = RemoteEnterTransition.FadeIn,
    exit: RemoteExitTransition = RemoteExitTransition.FadeOut,
): RemoteModifier = sharedElement(key = key, spec = spec, enter = enter, exit = exit)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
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

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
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
