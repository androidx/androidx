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

@file:OptIn(ExperimentalFoundationStyleApi::class)

package androidx.compose.material3.style

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.style.CustomStyleScope
import androidx.compose.foundation.style.ExperimentalFoundationStyleApi
import androidx.compose.foundation.style.lerp as dpLerp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isFinite
import androidx.compose.ui.unit.isSpecified

/**
 * Layout capabilities (sizing, min/max constraints, and external padding) for Material 3 component
 * styles.
 *
 * Sizing and padding properties declared on this scope are applied to the component's root layout
 * node after any caller-supplied [androidx.compose.ui.Modifier]:
 * - External padding behaves identically to [androidx.compose.foundation.layout.padding] applied
 *   outside the component's visual bounds (background and border); interactive touch targets may
 *   still expand into external padding to satisfy minimum touch target size requirements.
 * - Size and min/max bounds apply inside any external padding and behave identically to
 *   [androidx.compose.foundation.layout.width], [androidx.compose.foundation.layout.height],
 *   [androidx.compose.foundation.layout.size], [androidx.compose.foundation.layout.widthIn],
 *   [androidx.compose.foundation.layout.heightIn], and [androidx.compose.foundation.layout.sizeIn]
 *   within the incoming layout constraints, including clamping min bounds to max bounds if a max
 *   bound is smaller than a min bound.
 */
internal interface ComponentLayoutStyleScope : CustomStyleScope {
    /**
     * Constrains the minimum width of the component to [width].
     *
     * This is identical to `Modifier.widthIn(min = width)` applied to the component's root layout
     * node within the incoming layout constraints. If [maxWidth] is set to a smaller value than
     * [width], [maxWidth] takes precedence.
     *
     * @param width the minimum width of the component, or [Dp.Unspecified] for no minimum bound.
     */
    fun minWidth(width: Dp) {
        MinWidthProperty.provide(width)
    }

    /**
     * Constrains the maximum width of the component to [width].
     *
     * This is identical to `Modifier.widthIn(max = width)` applied to the component's root layout
     * node within the incoming layout constraints. If [width] is smaller than [minWidth], [width]
     * takes precedence.
     *
     * @param width the maximum width of the component, or [Dp.Unspecified] for no maximum bound.
     */
    fun maxWidth(width: Dp) {
        MaxWidthProperty.provide(width)
    }

    /**
     * Constrains the minimum height of the component to [height].
     *
     * This is identical to `Modifier.heightIn(min = height)` applied to the component's root layout
     * node within the incoming layout constraints. If [maxHeight] is set to a smaller value than
     * [height], [maxHeight] takes precedence.
     *
     * @param height the minimum height of the component, or [Dp.Unspecified] for no minimum bound.
     */
    fun minHeight(height: Dp) {
        MinHeightProperty.provide(height)
    }

    /**
     * Constrains the maximum height of the component to [height].
     *
     * This is identical to `Modifier.heightIn(max = height)` applied to the component's root layout
     * node within the incoming layout constraints. If [height] is smaller than [minHeight],
     * [height] takes precedence.
     *
     * @param height the maximum height of the component, or [Dp.Unspecified] for no maximum bound.
     */
    fun maxHeight(height: Dp) {
        MaxHeightProperty.provide(height)
    }

    /**
     * Sets the external padding for the start edge of the component.
     *
     * This is identical to `Modifier.padding(start = padding)` applied to the component's root
     * layout node outside the component's bounds.
     *
     * @param padding the external padding to apply to the start edge.
     */
    fun externalPaddingStart(padding: Dp) {
        ExternalPaddingStartProperty.provide(padding)
    }

    /**
     * Sets the external padding for the end edge of the component.
     *
     * This is identical to `Modifier.padding(end = padding)` applied to the component's root layout
     * node outside the component's bounds.
     *
     * @param padding the external padding to apply to the end edge.
     */
    fun externalPaddingEnd(padding: Dp) {
        ExternalPaddingEndProperty.provide(padding)
    }

    /**
     * Sets the external padding for the top edge of the component.
     *
     * This is identical to `Modifier.padding(top = padding)` applied to the component's root layout
     * node outside the component's bounds.
     *
     * @param padding the external padding to apply to the top edge.
     */
    fun externalPaddingTop(padding: Dp) {
        ExternalPaddingTopProperty.provide(padding)
    }

    /**
     * Sets the external padding for the bottom edge of the component.
     *
     * This is identical to `Modifier.padding(bottom = padding)` applied to the component's root
     * layout node outside the component's bounds.
     *
     * @param padding the external padding to apply to the bottom edge.
     */
    fun externalPaddingBottom(padding: Dp) {
        ExternalPaddingBottomProperty.provide(padding)
    }
}

/**
 * Constrains the component width to [width] by setting both [ComponentLayoutStyleScope.minWidth]
 * and [ComponentLayoutStyleScope.maxWidth].
 *
 * This is identical to `Modifier.width(width)` applied to the component's root layout node within
 * the incoming layout constraints.
 *
 * @param width the width of the component, or [Dp.Unspecified] to clear both width bounds.
 */
internal fun ComponentLayoutStyleScope.width(width: Dp) {
    minWidth(width)
    maxWidth(width)
}

/**
 * Constrains the component height to [height] by setting both [ComponentLayoutStyleScope.minHeight]
 * and [ComponentLayoutStyleScope.maxHeight].
 *
 * This is identical to `Modifier.height(height)` applied to the component's root layout node within
 * the incoming layout constraints.
 *
 * @param height the height of the component, or [Dp.Unspecified] to clear both height bounds.
 */
internal fun ComponentLayoutStyleScope.height(height: Dp) {
    minHeight(height)
    maxHeight(height)
}

/**
 * Constrains both component width and height to [size].
 *
 * This is identical to `Modifier.size(size)` applied to the component's root layout node within the
 * incoming layout constraints.
 *
 * @param size the width and height of the component, or [Dp.Unspecified] to clear size bounds.
 */
internal fun ComponentLayoutStyleScope.size(size: Dp) {
    width(size)
    height(size)
}

/**
 * Constrains the component width to [width] and height to [height].
 *
 * This is identical to `Modifier.size(width, height)` applied to the component's root layout node
 * within the incoming layout constraints.
 *
 * @param width the width of the component, or [Dp.Unspecified] to clear width bounds.
 * @param height the height of the component, or [Dp.Unspecified] to clear height bounds.
 */
internal fun ComponentLayoutStyleScope.size(width: Dp, height: Dp) {
    width(width)
    height(height)
}

/**
 * Constrains the component width and height to [size].
 *
 * This is identical to `Modifier.size(size)` applied to the component's root layout node within the
 * incoming layout constraints.
 *
 * @param size the width and height of the component.
 */
internal fun ComponentLayoutStyleScope.size(size: DpSize) {
    width(size.width)
    height(size.height)
}

/**
 * Constrains both minimum width and minimum height of the component to [size].
 *
 * This is identical to `Modifier.sizeIn(minWidth = size, minHeight = size)` applied to the
 * component's root layout node within the incoming layout constraints.
 *
 * @param size the minimum width and minimum height of the component.
 */
internal fun ComponentLayoutStyleScope.minSize(size: Dp) {
    minWidth(size)
    minHeight(size)
}

/**
 * Constrains the minimum width to [width] and minimum height to [height].
 *
 * This is identical to `Modifier.sizeIn(minWidth = width, minHeight = height)` applied to the
 * component's root layout node within the incoming layout constraints.
 *
 * @param width the minimum width of the component, or [Dp.Unspecified] for no minimum width bound.
 * @param height the minimum height of the component, or [Dp.Unspecified] for no minimum height
 *   bound.
 */
internal fun ComponentLayoutStyleScope.minSize(width: Dp, height: Dp) {
    minWidth(width)
    minHeight(height)
}

/**
 * Constrains the minimum width and minimum height of the component to [size].
 *
 * This is identical to `Modifier.sizeIn(minWidth = size.width, minHeight = size.height)` applied to
 * the component's root layout node within the incoming layout constraints.
 *
 * @param size the minimum width and minimum height of the component.
 */
internal fun ComponentLayoutStyleScope.minSize(size: DpSize) {
    minWidth(size.width)
    minHeight(size.height)
}

/**
 * Constrains both maximum width and maximum height of the component to [size].
 *
 * This is identical to `Modifier.sizeIn(maxWidth = size, maxHeight = size)` applied to the
 * component's root layout node within the incoming layout constraints.
 *
 * @param size the maximum width and maximum height of the component.
 */
internal fun ComponentLayoutStyleScope.maxSize(size: Dp) {
    maxWidth(size)
    maxHeight(size)
}

/**
 * Constrains the maximum width to [width] and maximum height to [height].
 *
 * This is identical to `Modifier.sizeIn(maxWidth = width, maxHeight = height)` applied to the
 * component's root layout node within the incoming layout constraints.
 *
 * @param width the maximum width of the component, or [Dp.Unspecified] for no maximum width bound.
 * @param height the maximum height of the component, or [Dp.Unspecified] for no maximum height
 *   bound.
 */
internal fun ComponentLayoutStyleScope.maxSize(width: Dp, height: Dp) {
    maxWidth(width)
    maxHeight(height)
}

/**
 * Constrains the maximum width and maximum height of the component to [size].
 *
 * This is identical to `Modifier.sizeIn(maxWidth = size.width, maxHeight = size.height)` applied to
 * the component's root layout node within the incoming layout constraints.
 *
 * @param size the maximum width and maximum height of the component.
 */
internal fun ComponentLayoutStyleScope.maxSize(size: DpSize) {
    maxWidth(size.width)
    maxHeight(size.height)
}

/**
 * Sets uniform external padding on all four edges of the component.
 *
 * This is identical to `Modifier.padding(all = all)` applied to the component's root layout node
 * outside the component's bounds.
 *
 * @param all the external padding to apply to all four edges.
 */
internal fun ComponentLayoutStyleScope.externalPadding(all: Dp) {
    externalPaddingStart(all)
    externalPaddingEnd(all)
    externalPaddingTop(all)
    externalPaddingBottom(all)
}

/**
 * Sets horizontal and vertical external padding of the component.
 *
 * Edges whose parameter is [Dp.Unspecified] are not modified. When specified, this is identical to
 * `Modifier.padding(horizontal = horizontal, vertical = vertical)` applied to the component's root
 * layout node outside the component's bounds.
 *
 * @param horizontal the external padding to apply to the start and end edges, or [Dp.Unspecified]
 *   to leave horizontal padding unchanged.
 * @param vertical the external padding to apply to the top and bottom edges, or [Dp.Unspecified] to
 *   leave vertical padding unchanged.
 */
internal fun ComponentLayoutStyleScope.externalPadding(
    horizontal: Dp = Dp.Unspecified,
    vertical: Dp = Dp.Unspecified,
) {
    if (horizontal.isSpecified) {
        externalPaddingStart(horizontal)
        externalPaddingEnd(horizontal)
    }
    if (vertical.isSpecified) {
        externalPaddingTop(vertical)
        externalPaddingBottom(vertical)
    }
}

/**
 * Sets external padding for each edge of the component individually.
 *
 * Edges whose parameter is [Dp.Unspecified] are not modified. When specified, this is identical to
 * `Modifier.padding(start, top, end, bottom)` applied to the component's root layout node outside
 * the component's bounds.
 *
 * @param start the external padding to apply to the start edge, or [Dp.Unspecified] to leave it
 *   unchanged.
 * @param top the external padding to apply to the top edge, or [Dp.Unspecified] to leave it
 *   unchanged.
 * @param end the external padding to apply to the end edge, or [Dp.Unspecified] to leave it
 *   unchanged.
 * @param bottom the external padding to apply to the bottom edge, or [Dp.Unspecified] to leave it
 *   unchanged.
 */
internal fun ComponentLayoutStyleScope.externalPadding(
    start: Dp = Dp.Unspecified,
    top: Dp = Dp.Unspecified,
    end: Dp = Dp.Unspecified,
    bottom: Dp = Dp.Unspecified,
) {
    if (start.isSpecified) externalPaddingStart(start)
    if (top.isSpecified) externalPaddingTop(top)
    if (end.isSpecified) externalPaddingEnd(end)
    if (bottom.isSpecified) externalPaddingBottom(bottom)
}

/**
 * Sets external padding of the component from [paddingValues].
 *
 * This is identical to `Modifier.padding(paddingValues)` applied to the component's root layout
 * node outside the component's bounds.
 *
 * @param paddingValues the [PaddingValues] specifying external padding for each edge.
 */
internal fun ComponentLayoutStyleScope.externalPadding(paddingValues: PaddingValues) {
    val direction = LocalLayoutDirection.currentValue
    externalPaddingStart(paddingValues.calculateStartPadding(direction))
    externalPaddingTop(paddingValues.calculateTopPadding())
    externalPaddingEnd(paddingValues.calculateEndPadding(direction))
    externalPaddingBottom(paddingValues.calculateBottomPadding())
}

/**
 * Interpolates layout size bounds ([MinWidthProperty], [MaxWidthProperty], [MinHeightProperty],
 * [MaxHeightProperty]).
 *
 * For both minimum and maximum bounds, [Dp.Unspecified] means no restriction (not `0.dp`), and
 * [Dp.Infinity] is non-finite. Because style property interpolation has no access to the
 * component's measured size, this falls back to a discrete step at `t = 0.5f` when either endpoint
 * is non-finite ([Dp.Unspecified] or [Dp.Infinity]), and interpolates linearly when both endpoints
 * are finite.
 */
// TODO: b/587565518 - Support interpolating layout size properties from Dp.Unspecified using the
//  component's realized measured size.
private fun lerpSizeBoundDp(a: Dp, b: Dp, t: Float): Dp =
    if (!a.isFinite || !b.isFinite) {
        if (t < 0.5f) a else b
    } else {
        dpLerp(a, b, t)
    }

internal val MinWidthProperty = dpStylePropertyOf("MinWidth", interpolate = ::lerpSizeBoundDp)

internal val MaxWidthProperty = dpStylePropertyOf("MaxWidth", interpolate = ::lerpSizeBoundDp)

internal val MinHeightProperty = dpStylePropertyOf("MinHeight", interpolate = ::lerpSizeBoundDp)

internal val MaxHeightProperty = dpStylePropertyOf("MaxHeight", interpolate = ::lerpSizeBoundDp)

internal val ExternalPaddingStartProperty = dpStylePropertyOf("ExternalPaddingStart") { 0.dp }

internal val ExternalPaddingEndProperty = dpStylePropertyOf("ExternalPaddingEnd") { 0.dp }

internal val ExternalPaddingTopProperty = dpStylePropertyOf("ExternalPaddingTop") { 0.dp }

internal val ExternalPaddingBottomProperty = dpStylePropertyOf("ExternalPaddingBottom") { 0.dp }
