/*
 * Copyright 2025 The Android Open Source Project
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

@file:Suppress("NOTHING_TO_INLINE")

package androidx.compose.foundation.style

import androidx.compose.animation.core.AnimationSpec

/**
 * An interface that introduces the [state] property to a [CustomStyleScope] receiver scope.
 *
 * @see CommonStyleScope
 */
@ExperimentalFoundationStyleApi
public interface StyleStateScope {
    /**
     * The state of the component applying this style. For example, if a component is pressed the
     * [StyleState.isPressed] will be `true`.
     *
     * Custom states can be read from the state using the [StyleStateKey] for the state.
     */
    public val state: StyleState

    /**
     * A helper function to implement state reading extension functions such as
     * [StyleStateScope.pressed].
     *
     * Custom style states can use this function to implement state reading functions to be
     * consistent with the predefined state reading functions.
     *
     * @param key the [StyleStateKey] for the custom state.
     * @param block the block to execute when [active] returns `true`.
     * @param active an expression that should return `true` when the state is active and [block]
     *   should be called.
     * @sample androidx.compose.foundation.samples.StyleStateKeySample
     */
    public fun <T> state(
        key: StyleStateKey<T>,
        block: () -> Unit,
        active: (key: StyleStateKey<T>, state: StyleState) -> Boolean,
    )
}

/**
 * A helper function to implement state reading extension functions such as
 * [StyleStateScope.pressed] for use with `Boolean` states.
 *
 * Custom style states can use this function to implement state reading functions to be consistent
 * with the predefined state reading functions.
 *
 * @param key the [StyleStateKey] for the custom state.
 * @param block the block to execute when the style state is `true`.
 * @sample androidx.compose.foundation.samples.StyleStateKeySample
 */
@ExperimentalFoundationStyleApi
public fun StyleStateScope.state(key: StyleStateKey<Boolean>, block: () -> Unit): Unit =
    state(key, block) { key, state -> state[key] }

/**
 * An interface that introduces [animate] functions to a [CustomStyleScope] receiver scope.
 *
 * @see CommonStyleScope
 */
@ExperimentalFoundationStyleApi
public interface AnimateStyleScope {

    /**
     * Specifies a block whose properties will be animated to when they change, using the provided
     * [AnimationSpec]. This allows for smooth transitions between style states with custom
     * animation curves.
     *
     * @param toSpec The [AnimationSpec] to use for the animation to the values set in [block]. This
     *   animation is used when the [animate] call is added to the style.
     * @param fromSpec The [AnimationSpec] to use for the animation from the values set in [block].
     *   This animation is used when the [animate] call is removed from the style.
     * @param block The block containing the property values to animate.
     * @see CommonStyle
     * @see androidx.compose.animation.core.AnimationSpec
     */
    public fun animate(
        toSpec: AnimationSpec<Float>,
        fromSpec: AnimationSpec<Float>,
        block: () -> Unit,
    )
}

/**
 * Specifies a block whose properties will be animated to when they change. This uses a default
 * animation specification. This allows for smooth transitions between style states without manual
 * animation setup. A [androidx.compose.animation.core.spring] will be used for the animation for
 * both animating to and from the style.
 *
 * @param block The target block whose properties should be animated.
 * @see CommonStyle
 */
@ExperimentalFoundationStyleApi
public fun AnimateStyleScope.animate(block: () -> Unit) {
    animate(DefaultSpringSpec, block)
}

/**
 * Specifies a block whose properties will be animated to when they change, using the provided
 * [AnimationSpec]. This allows for smooth transitions between style states with custom animation
 * curves. The same animation [spec] will be used for animating both to and from the style.
 *
 * @param spec The [AnimationSpec] to use for the animation.
 * @param block The target block whose properties should be animated.
 * @see CommonStyle
 * @see androidx.compose.animation.core.AnimationSpec
 */
@ExperimentalFoundationStyleApi
public fun AnimateStyleScope.animate(spec: AnimationSpec<Float>, block: () -> Unit) {
    animate(spec, spec, block)
}

/**
 * Apply [style] to the current [CustomStyleScope]. Applying the scope applies any properties set in
 * the scope directly.
 *
 * @param style the style to apply.
 */
@ExperimentalFoundationStyleApi
public inline fun <ScopeT : CustomStyleScope, StyleT : CustomStyle<ScopeT>> ScopeT.apply(
    style: StyleT
) {
    with(style) { this@apply.applyStyle() }
}
