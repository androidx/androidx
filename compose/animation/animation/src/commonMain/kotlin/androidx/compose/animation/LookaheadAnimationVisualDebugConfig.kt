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

package androidx.compose.animation

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color

private val DefaultOverlayColor = Color(0x8034A853)
private val DefaultMultipleMatchesColor = Color(0xFFEA4335)
private val DefaultUnmatchedElementColor = Color(0xFF9AA0A6)
private val DefaultInactiveElementColor = Color(0xFF000000)

/**
 * Configuration for lookahead animation visual debugging.
 *
 * Provide a non-null instance via [LocalLookaheadAnimationVisualDebugConfig] to enable visual
 * debugging for [SharedTransitionScope] shared elements and [animateBounds] animations in a
 * subtree.
 *
 * @property showKeyLabels whether to draw key labels for animated elements
 * @property activeElementColor custom [Color] for the bounds outline, target bounds, animation
 *   path, and key label of actively animating elements. When [Color.Unspecified], a default color
 *   is chosen per element. This does not affect inactive, unmatched, or multiple-match elements,
 *   nor the background overlay.
 */
@Immutable
public class LookaheadAnimationVisualDebugConfig
private constructor(
    @get:Suppress("GetterSetterNames") public val showKeyLabels: Boolean,
    public val activeElementColor: Color,
    internal val overlayColor: Color,
    internal val multipleMatchesColor: Color,
    internal val unmatchedElementColor: Color,
    internal val inactiveElementColor: Color,
    internal val showActiveElementVisualizations: Boolean,
) {
    /**
     * Creates a [LookaheadAnimationVisualDebugConfig].
     *
     * @param showKeyLabels whether to draw key labels for animated elements
     * @param activeElementColor custom [Color] for the bounds outline, target bounds, animation
     *   path, and key label of actively animating elements. When [Color.Unspecified], a default
     *   color is chosen per element.
     */
    public constructor(
        showKeyLabels: Boolean = false,
        activeElementColor: Color = Color.Unspecified,
    ) : this(
        showKeyLabels = showKeyLabels,
        activeElementColor = activeElementColor,
        overlayColor = DefaultOverlayColor,
        multipleMatchesColor = DefaultMultipleMatchesColor,
        unmatchedElementColor = DefaultUnmatchedElementColor,
        inactiveElementColor = DefaultInactiveElementColor,
        showActiveElementVisualizations = true,
    )

    /**
     * Returns a copy of this [LookaheadAnimationVisualDebugConfig], optionally overriding
     * [showKeyLabels] or [activeElementColor].
     *
     * @param showKeyLabels whether to draw key labels for animated elements
     * @param activeElementColor custom [Color] for actively animating elements, or
     *   [Color.Unspecified] to choose a default color per element
     * @return a new [LookaheadAnimationVisualDebugConfig] with the given overrides applied
     */
    public fun copy(
        showKeyLabels: Boolean = this.showKeyLabels,
        activeElementColor: Color = this.activeElementColor,
    ): LookaheadAnimationVisualDebugConfig =
        LookaheadAnimationVisualDebugConfig(
            showKeyLabels = showKeyLabels,
            activeElementColor = activeElementColor,
            overlayColor = this.overlayColor,
            multipleMatchesColor = this.multipleMatchesColor,
            unmatchedElementColor = this.unmatchedElementColor,
            inactiveElementColor = this.inactiveElementColor,
            showActiveElementVisualizations = this.showActiveElementVisualizations,
        )

    internal fun withInternalConfig(
        overlayColor: Color,
        multipleMatchesColor: Color,
        unmatchedElementColor: Color,
        inactiveElementColor: Color,
        showActiveElementVisualizations: Boolean,
    ): LookaheadAnimationVisualDebugConfig =
        LookaheadAnimationVisualDebugConfig(
            showKeyLabels = this.showKeyLabels,
            activeElementColor = this.activeElementColor,
            overlayColor = overlayColor,
            multipleMatchesColor = multipleMatchesColor,
            unmatchedElementColor = unmatchedElementColor,
            inactiveElementColor = inactiveElementColor,
            showActiveElementVisualizations = showActiveElementVisualizations,
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LookaheadAnimationVisualDebugConfig) return false

        if (showKeyLabels != other.showKeyLabels) return false
        if (activeElementColor != other.activeElementColor) return false
        if (overlayColor != other.overlayColor) return false
        if (multipleMatchesColor != other.multipleMatchesColor) return false
        if (unmatchedElementColor != other.unmatchedElementColor) return false
        if (inactiveElementColor != other.inactiveElementColor) return false
        if (showActiveElementVisualizations != other.showActiveElementVisualizations) return false

        return true
    }

    override fun hashCode(): Int {
        var result = showKeyLabels.hashCode()
        result = 31 * result + activeElementColor.hashCode()
        result = 31 * result + overlayColor.hashCode()
        result = 31 * result + multipleMatchesColor.hashCode()
        result = 31 * result + unmatchedElementColor.hashCode()
        result = 31 * result + inactiveElementColor.hashCode()
        result = 31 * result + showActiveElementVisualizations.hashCode()
        return result
    }

    override fun toString(): String {
        return "LookaheadAnimationVisualDebugConfig(showKeyLabels=$showKeyLabels, " +
            "activeElementColor=$activeElementColor)"
    }
}

/**
 * Enables and configures visual debugging for shared element and [animateBounds] animations.
 *
 * Provide a non-null [LookaheadAnimationVisualDebugConfig] to enable debugging for all descendants
 * in the subtree, or `null` (the default) to disable debugging. To customize options such as
 * [LookaheadAnimationVisualDebugConfig.activeElementColor] for a nested subtree without changing
 * other settings or re-enabling debugging when disabled above, update the current config with
 * [LookaheadAnimationVisualDebugConfig.copy]:
 * ```kotlin
 * CompositionLocalProvider(
 *     LocalLookaheadAnimationVisualDebugConfig provides
 *         LocalLookaheadAnimationVisualDebugConfig.current?.copy(activeElementColor = Color.Blue)
 * ) {
 *     // subtree content
 * }
 * ```
 *
 * This API is intended for debugging only and should not be used in production builds, as it can
 * introduce performance overhead. Usages are flagged by the `DisallowLookaheadAnimationVisualDebug`
 * lint check; suppress with `@Suppress("DisallowLookaheadAnimationVisualDebug")` if needed during
 * debugging.
 *
 * In R8-minified builds, R8 will not strip the [androidx.compose.runtime.CompositionLocalProvider]
 * wrapper or [LocalLookaheadAnimationVisualDebugConfig] itself, but it will still strip out all
 * internal visual debugging code and visualizations by default.
 *
 * @sample androidx.compose.animation.samples.LookaheadAnimationVisualDebuggingSample
 * @sample androidx.compose.animation.samples.LookaheadAnimationVisualDebugColorSample
 */
public val LocalLookaheadAnimationVisualDebugConfig:
    ProvidableCompositionLocal<LookaheadAnimationVisualDebugConfig?> =
    compositionLocalOf {
        null
    }

internal fun createLookaheadAnimationVisualDebugConfig(
    showKeyLabels: Boolean = false,
    activeElementColor: Color = Color.Unspecified,
    overlayColor: Color = DefaultOverlayColor,
    multipleMatchesColor: Color = DefaultMultipleMatchesColor,
    unmatchedElementColor: Color = DefaultUnmatchedElementColor,
    inactiveElementColor: Color = DefaultInactiveElementColor,
    showActiveElementVisualizations: Boolean = true,
): LookaheadAnimationVisualDebugConfig =
    LookaheadAnimationVisualDebugConfig(
            showKeyLabels = showKeyLabels,
            activeElementColor = activeElementColor,
        )
        .withInternalConfig(
            overlayColor = overlayColor,
            multipleMatchesColor = multipleMatchesColor,
            unmatchedElementColor = unmatchedElementColor,
            inactiveElementColor = inactiveElementColor,
            showActiveElementVisualizations = showActiveElementVisualizations,
        )
