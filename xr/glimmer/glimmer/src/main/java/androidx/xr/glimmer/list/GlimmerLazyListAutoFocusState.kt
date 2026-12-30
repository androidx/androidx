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

package androidx.xr.glimmer.list

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.focus.requestFocusForChildInLocalBounds
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt

/**
 * Contains the latest information about auto focus state. Auto focus controls how children receive
 * focus as the list position changes. Conceptually, it's a virtual line that moves along the list —
 * from the topmost item to the bottommost — as the user scrolls. The item located under this line
 * is gained focus.
 *
 * In long lists, the focus line stays centered within the visible area, and only begins to shift
 * when the user scrolls close to the start or end of the list.
 *
 * We need to request focus after the layout pass, but the required focus area can only be
 * determined during the measure pass. This class calculates and stores that value during measuring,
 * and later, once all children are placed, it is invoked by [GlimmerLazyListAutoFocusNode] to
 * perform the focus request.
 */
internal class GlimmerLazyListAutoFocusState {

    private var pendingRequestFocus = false

    var properties: GlimmerLazyListAutoFocusProperties? = null
        private set

    internal var isAutoFocusEnabled: Boolean = true

    private var beforeContentPadding: Int = 0
    private var afterContentPadding: Int = 0

    internal fun applyAutoFocusProperties(
        newProperties: GlimmerLazyListAutoFocusProperties?,
        newBeforeContentPadding: Int,
        newAfterContentPadding: Int,
    ) {
        beforeContentPadding = newBeforeContentPadding
        afterContentPadding = newAfterContentPadding
        properties = newProperties
        pendingRequestFocus = newProperties != null
    }

    internal fun onAfterLayout(node: DelegatableNode) {
        if (pendingRequestFocus) {
            requestFocusAtFocusLine(node)
        }
    }

    internal fun requestFocusAtFocusLine(node: DelegatableNode) {
        val properties = properties
        if (isAutoFocusEnabled && properties != null) {
            val focusLinePosition =
                getFocusLinePosition(
                    state = properties,
                    beforeContentPadding = beforeContentPadding,
                    afterContentPadding = afterContentPadding,
                    layoutDirection = node.requireLayoutDirection(),
                )
            val size = node.requireLayoutCoordinates().size

            if (properties.orientation == Orientation.Vertical) {
                node.requestFocusForChildInLocalBounds(
                    // Focus line along the main-axis (height)
                    top = focusLinePosition,
                    bottom = focusLinePosition,
                    // Focus spans the cross-axis (width)
                    left = 0,
                    right = size.width,
                )
            } else {
                node.requestFocusForChildInLocalBounds(
                    // Focus line along the main-axis (width)
                    left = focusLinePosition,
                    right = focusLinePosition,
                    // Focus spans the cross-axis (height)
                    top = 0,
                    bottom = size.height,
                )
            }

            pendingRequestFocus = false
        }
    }
}

/** Returns the focus line position along the main axis */
private fun getFocusLinePosition(
    state: GlimmerLazyListAutoFocusProperties,
    beforeContentPadding: Int,
    afterContentPadding: Int,
    layoutDirection: LayoutDirection,
): Int {
    val isHorizontalRtl =
        state.orientation == Orientation.Horizontal && layoutDirection == LayoutDirection.Rtl
    val isReversed = state.reverseLayout xor isHorizontalRtl
    val start = if (isReversed) afterContentPadding else beforeContentPadding
    val end = start + state.viewportSize
    val focusLinePosition =
        if (isReversed) {
            end - state.focusScroll.fastRoundToInt()
        } else {
            start + state.focusScroll.fastRoundToInt()
        }
    // If the focus line lies exactly on the edge of an item, they are considered non-overlapping.
    // This breaks the behavior at the very beginning and end of the list. To avoid this, we shrink
    // the area where the focus line can exist by one pixel on both sides.
    return focusLinePosition.fastCoerceIn(start + 1, end - 1)
}
