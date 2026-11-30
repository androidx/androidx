/*
 * Copyright 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package androidx.compose.remote.creation.compose.layout

import androidx.compose.remote.creation.compose.state.RemoteDp
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable

/**
 * Describes padding to be applied along the edges inside a box. Use the various
 * `RemotePaddingValues` factory functions or [Zero] for convenient ways to build instances.
 *
 * @sample androidx.compose.remote.creation.compose.samples.RemotePaddingValuesSample
 * @property start Padding at the start edge.
 * @property top Padding at the top edge.
 * @property end Padding at the end edge.
 * @property bottom Padding at the bottom edge.
 */
@Immutable
public sealed interface RemotePaddingValues {
    /** Padding at the start edge. */
    public val start: RemoteDp

    /** Padding at the top edge. */
    public val top: RemoteDp

    /** Padding at the end edge. */
    public val end: RemoteDp

    /** Padding at the bottom edge. */
    public val bottom: RemoteDp

    public companion object {
        /** A [RemotePaddingValues] with zero padding on all four edges. */
        @Stable public val Zero: RemotePaddingValues = RemotePaddingValues(0.rdp)
    }
}

@Immutable
private class RemotePaddingValuesImpl(
    override val start: RemoteDp,
    override val top: RemoteDp,
    override val end: RemoteDp,
    override val bottom: RemoteDp,
) : RemotePaddingValues {
    init {
        start.constantValueOrNull?.let {
            require(it >= 0f) { "Start padding must be non negative" }
        }
        top.constantValueOrNull?.let { require(it >= 0f) { "Top padding must be non negative" } }
        end.constantValueOrNull?.let { require(it >= 0f) { "End padding must be non negative" } }
        bottom.constantValueOrNull?.let {
            require(it >= 0f) { "Bottom padding must be non negative" }
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemotePaddingValues) return false
        return start == other.start &&
            top == other.top &&
            end == other.end &&
            bottom == other.bottom
    }

    override fun hashCode(): Int =
        ((start.hashCode() * 31 + top.hashCode()) * 31 + end.hashCode()) * 31 + bottom.hashCode()

    override fun toString(): String =
        "RemotePaddingValues(start=$start, top=$top, end=$end, bottom=$bottom)"
}

/**
 * Creates a [RemotePaddingValues] with [all] [RemoteDp] padding along all 4 edges.
 *
 * @param all Padding applied to all four edges.
 * @return A [RemotePaddingValues] with [all] applied to each edge.
 * @throws IllegalArgumentException if [all] is a negative constant.
 */
@Stable
public fun RemotePaddingValues(all: RemoteDp): RemotePaddingValues =
    RemotePaddingValuesImpl(start = all, top = all, end = all, bottom = all)

/**
 * Creates a [RemotePaddingValues] with [horizontal] [RemoteDp] along the start and end edges, and
 * [vertical] [RemoteDp] along the top and bottom edges.
 *
 * @param horizontal Padding along the start and end edges. Defaults to `0.rdp`.
 * @param vertical Padding along the top and bottom edges. Defaults to `0.rdp`.
 * @return A [RemotePaddingValues] with the specified horizontal and vertical padding.
 * @throws IllegalArgumentException if [horizontal] or [vertical] is a negative constant.
 */
@Stable
public fun RemotePaddingValues(
    horizontal: RemoteDp = 0.rdp,
    vertical: RemoteDp = 0.rdp,
): RemotePaddingValues =
    RemotePaddingValuesImpl(start = horizontal, top = vertical, end = horizontal, bottom = vertical)

/**
 * Creates a [RemotePaddingValues] with explicit padding for each edge.
 *
 * @param start Padding at the start edge. Defaults to `0.rdp`.
 * @param top Padding at the top edge. Defaults to `0.rdp`.
 * @param end Padding at the end edge. Defaults to `0.rdp`.
 * @param bottom Padding at the bottom edge. Defaults to `0.rdp`.
 * @return A [RemotePaddingValues] with the specified edge paddings.
 * @throws IllegalArgumentException if any constant padding value is negative.
 */
@Stable
public fun RemotePaddingValues(
    start: RemoteDp = 0.rdp,
    top: RemoteDp = 0.rdp,
    end: RemoteDp = 0.rdp,
    bottom: RemoteDp = 0.rdp,
): RemotePaddingValues = RemotePaddingValuesImpl(start, top, end, bottom)
