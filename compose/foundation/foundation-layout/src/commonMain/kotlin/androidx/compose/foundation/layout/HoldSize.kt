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

package androidx.compose.foundation.layout

import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateMeasurement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.constrain

/**
 * Holds the last measured size of a layout while [enabled] is `true`.
 *
 * When [enabled] is `false`, measures and lays out content normally while recording its size.
 * Inside a [LookaheadScope][androidx.compose.ui.layout.LookaheadScope], it records the target
 * (lookahead) size rather than intermediate animated sizes so interrupting a layout animation does
 * not freeze the slot at an in-flight size. When [enabled] becomes `true`, clamps the recorded size
 * to incoming constraints, measures child content with fixed constraints matching that size
 * (freezing live child size changes until [enabled] returns to `false`), and reports the recorded
 * size for intrinsic queries.
 *
 * Use this modifier to prevent a wrap-content slot from collapsing and reflowing sibling layouts
 * when its content moves elsewhere (for example, with
 * [movableContentOf][androidx.compose.runtime.movableContentOf]).
 *
 * - Keep `holdSize` in the modifier chain with `enabled = false` while measuring rather than adding
 *   it conditionally. If [enabled] is `true` before any size has been recorded (or after node reuse
 *   via [ReusableContent][androidx.compose.runtime.ReusableContent]), the layout measures normally.
 * - The recorded size belongs to the modifier node, so the slot needs a stable identity (such as
 *   [key][androidx.compose.runtime.key] or explicit lazy item keys). The recorded size does not
 *   survive disposal or node reuse (for example, when a lazy list item scrolls off-screen).
 * - When combined with layout-animating modifiers such as
 *   [sharedElement][androidx.compose.animation.SharedTransitionScope.sharedElement] or
 *   [sharedBounds][androidx.compose.animation.SharedTransitionScope.sharedBounds], apply `holdSize`
 *   after them so animated bounds are not clamped.
 *
 * @sample androidx.compose.foundation.layout.samples.HoldSizeModifierSample
 * @param enabled whether to hold the last recorded size instead of sizing to live content
 * @return a [Modifier] that holds the layout's last measured size while [enabled] is `true`
 */
@Stable
public fun Modifier.holdSize(enabled: Boolean): Modifier =
    this.then(if (enabled) HoldSizeEnabledElement else HoldSizeDisabledElement)

private val HoldSizeEnabledElement = HoldSizeElement(enabled = true)
private val HoldSizeDisabledElement = HoldSizeElement(enabled = false)

private val InvalidIntSize = IntSize(Int.MIN_VALUE, Int.MIN_VALUE)

private val IntSize.isValid: Boolean
    get() = this != InvalidIntSize

private class HoldSizeElement(private val enabled: Boolean) : ModifierNodeElement<HoldSizeNode>() {
    override fun create(): HoldSizeNode = HoldSizeNode(enabled)

    override fun update(node: HoldSizeNode) {
        node.enabled = enabled
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "holdSize"
        properties["enabled"] = enabled
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HoldSizeElement) return false
        return enabled == other.enabled
    }

    override fun hashCode(): Int = enabled.hashCode()
}

// TODO(b/597698836): Support a caller-owned state so the recorded size can outlive the node.
private class HoldSizeNode(var enabled: Boolean) : LayoutModifierNode, Modifier.Node() {
    private var heldSize: IntSize = InvalidIntSize
    private var hasLookaheadSize: Boolean = false

    private val isHolding: Boolean
        get() = enabled && heldSize.isValid

    override fun onAttach() {
        super.onAttach()
        // A re-attached node may now live outside a LookaheadScope, so allow main-pass
        // measurements to update heldSize until a lookahead pass runs again.
        hasLookaheadSize = false
    }

    override fun onReset() {
        super.onReset()
        val hadHeldSize = heldSize.isValid
        heldSize = InvalidIntSize
        hasLookaheadSize = false
        // Invalidate measurement so a reused node with unchanged constraints cannot keep a stale
        // held size or skip re-recording its live size after reuse.
        if (hadHeldSize) {
            invalidateMeasurement()
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        if (isHolding) {
            val size = constraints.constrain(heldSize)
            val placeable = measurable.measure(Constraints.fixed(size.width, size.height))
            return layout(size.width, size.height) { placeable.placeRelative(0, 0) }
        }

        val placeable = measurable.measure(constraints)
        if (!enabled) {
            if (isLookingAhead) {
                heldSize = IntSize(placeable.width, placeable.height)
                hasLookaheadSize = true
            } else if (!hasLookaheadSize) {
                heldSize = IntSize(placeable.width, placeable.height)
            }
        }
        return layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int,
    ): Int =
        if (isHolding) {
            heldSize.width
        } else {
            measurable.minIntrinsicWidth(height)
        }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int,
    ): Int =
        if (isHolding) {
            heldSize.width
        } else {
            measurable.maxIntrinsicWidth(height)
        }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(
        measurable: IntrinsicMeasurable,
        width: Int,
    ): Int =
        if (isHolding) {
            heldSize.height
        } else {
            measurable.minIntrinsicHeight(width)
        }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(
        measurable: IntrinsicMeasurable,
        width: Int,
    ): Int =
        if (isHolding) {
            heldSize.height
        } else {
            measurable.maxIntrinsicHeight(width)
        }
}
