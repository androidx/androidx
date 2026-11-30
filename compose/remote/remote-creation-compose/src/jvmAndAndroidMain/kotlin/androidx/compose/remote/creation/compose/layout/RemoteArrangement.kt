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

package androidx.compose.remote.creation.compose.layout

import androidx.annotation.RestrictTo
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.creation.compose.capture.RemoteDensityBehavior
import androidx.compose.remote.creation.compose.state.InternalRemoteStateScope
import androidx.compose.remote.creation.compose.state.RemoteDp
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.remote.document.MaybeVariableFloat
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable

private const val LEFT = 101
private const val CENTER = 102
private const val RIGHT = 103

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Immutable
public object RemoteArrangement {

    @Stable public sealed interface Horizontal

    @Stable public sealed interface Vertical

    @Stable public sealed interface HorizontalOrVertical : Horizontal, Vertical

    public val Start: RemoteArrangement.Horizontal = HorizontalArrangement(ColumnLayout.START)
    public val End: RemoteArrangement.Horizontal = HorizontalArrangement(ColumnLayout.END)
    public val Top: RemoteArrangement.Vertical = VerticalArrangement(ColumnLayout.TOP)
    public val Bottom: RemoteArrangement.Vertical = VerticalArrangement(ColumnLayout.BOTTOM)
    public val Center: RemoteArrangement.HorizontalOrVertical =
        HorizontalOrVerticalArrangement(ColumnLayout.CENTER)

    public val SpaceEvenly: RemoteArrangement.HorizontalOrVertical =
        HorizontalOrVerticalArrangement(ColumnLayout.SPACE_EVENLY)
    public val SpaceBetween: RemoteArrangement.HorizontalOrVertical =
        HorizontalOrVerticalArrangement(ColumnLayout.SPACE_BETWEEN)
    public val SpaceAround: RemoteArrangement.HorizontalOrVertical =
        HorizontalOrVerticalArrangement(ColumnLayout.SPACE_AROUND)

    @Stable
    public fun spacedBy(space: RemoteDp): RemoteArrangement.HorizontalOrVertical =
        RemoteSpacedArrangement(space)

    @Stable
    public fun spacedBy(space: RemoteFloat): RemoteArrangement.HorizontalOrVertical =
        RemoteFloatSpacedArrangement(space)

    @Stable
    public fun spacedBy(
        space: RemoteDp,
        alignment: RemoteAlignment.Horizontal,
    ): RemoteArrangement.Horizontal = RemoteSpacedHorizontalArrangement(space, alignment)

    @Stable
    public fun spacedBy(
        space: RemoteFloat,
        alignment: RemoteAlignment.Horizontal,
    ): RemoteArrangement.Horizontal = RemoteFloatSpacedHorizontalArrangement(space, alignment)

    @Stable
    public fun spacedBy(
        space: RemoteDp,
        alignment: RemoteAlignment.Vertical,
    ): RemoteArrangement.Vertical = RemoteSpacedVerticalArrangement(space, alignment)

    @Stable
    public fun spacedBy(
        space: RemoteFloat,
        alignment: RemoteAlignment.Vertical,
    ): RemoteArrangement.Vertical = RemoteFloatSpacedVerticalArrangement(space, alignment)

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public object Absolute {
        public val Left: RemoteArrangement.Horizontal = HorizontalArrangement(LEFT)

        public val Center: RemoteArrangement.Horizontal = HorizontalArrangement(CENTER)

        public val Right: RemoteArrangement.Horizontal = HorizontalArrangement(RIGHT)

        public val SpaceBetween: RemoteArrangement.Horizontal =
            HorizontalArrangement(ColumnLayout.SPACE_BETWEEN)

        public val SpaceEvenly: RemoteArrangement.Horizontal =
            HorizontalArrangement(ColumnLayout.SPACE_EVENLY)

        public val SpaceAround: RemoteArrangement.Horizontal =
            HorizontalArrangement(ColumnLayout.SPACE_AROUND)

        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun spacedBy(space: RemoteDp): RemoteArrangement.HorizontalOrVertical =
            RemoteSpacedArrangement(space)

        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun spacedBy(space: RemoteFloat): RemoteArrangement.HorizontalOrVertical =
            RemoteFloatSpacedArrangement(space)

        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun spacedBy(
            space: RemoteDp,
            alignment: RemoteAlignment.Horizontal,
        ): RemoteArrangement.Horizontal =
            RemoteSpacedAbsoluteHorizontalArrangement(space, alignment)

        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun spacedBy(
            space: RemoteFloat,
            alignment: RemoteAlignment.Horizontal,
        ): RemoteArrangement.Horizontal =
            RemoteFloatSpacedAbsoluteHorizontalArrangement(space, alignment)

        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun spacedBy(
            space: RemoteDp,
            alignment: RemoteAlignment.Vertical,
        ): RemoteArrangement.Vertical = RemoteSpacedVerticalArrangement(space, alignment)

        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun spacedBy(
            space: RemoteFloat,
            alignment: RemoteAlignment.Vertical,
        ): RemoteArrangement.Vertical = RemoteFloatSpacedVerticalArrangement(space, alignment)
    }
}

internal fun RemoteArrangement.Horizontal.toRemote(layoutDirection: RemoteLayoutDirection): Int =
    when (this) {
        is HorizontalArrangement -> toRemote(layoutDirection)
        is HorizontalOrVerticalArrangement -> toRemote(layoutDirection)
        is RemoteSpacedArrangement -> toRemoteHorizontal()
        is RemoteFloatSpacedArrangement -> toRemoteHorizontal()
        is RemoteSpacedHorizontalArrangement -> toRemote(layoutDirection)
        is RemoteFloatSpacedHorizontalArrangement -> toRemote(layoutDirection)
        is RemoteSpacedAbsoluteHorizontalArrangement -> toRemote(layoutDirection)
        is RemoteFloatSpacedAbsoluteHorizontalArrangement -> toRemote(layoutDirection)
    }

internal fun RemoteArrangement.Vertical.toRemote(): Int =
    when (this) {
        is VerticalArrangement -> toRemote()
        is HorizontalOrVerticalArrangement -> toRemote()
        is RemoteSpacedArrangement -> toRemoteVertical()
        is RemoteFloatSpacedArrangement -> toRemoteVertical()
        is RemoteSpacedVerticalArrangement -> toRemote()
        is RemoteFloatSpacedVerticalArrangement -> toRemote()
    }

internal data class HorizontalArrangement(val type: Int) : RemoteArrangement.Horizontal {

    fun toRemote(layoutDirection: RemoteLayoutDirection): Int =
        when (type) {
            ColumnLayout.START ->
                if (layoutDirection == RemoteLayoutDirection.Ltr) ColumnLayout.START
                else ColumnLayout.END
            ColumnLayout.CENTER -> ColumnLayout.CENTER
            ColumnLayout.END ->
                if (layoutDirection == RemoteLayoutDirection.Ltr) ColumnLayout.END
                else ColumnLayout.START
            ColumnLayout.SPACE_BETWEEN -> ColumnLayout.SPACE_BETWEEN
            ColumnLayout.SPACE_EVENLY -> ColumnLayout.SPACE_EVENLY
            ColumnLayout.SPACE_AROUND -> ColumnLayout.SPACE_AROUND
            LEFT -> ColumnLayout.START
            CENTER -> ColumnLayout.CENTER
            RIGHT -> ColumnLayout.END
            else ->
                if (layoutDirection == RemoteLayoutDirection.Ltr) ColumnLayout.START
                else ColumnLayout.END
        }

    internal fun isAbsolute() = type == LEFT || type == CENTER || type == RIGHT
}

internal data class VerticalArrangement(val type: Int) : RemoteArrangement.Vertical {

    fun toRemote(): Int = type
}

internal data class HorizontalOrVerticalArrangement(val type: Int) :
    RemoteArrangement.HorizontalOrVertical {

    fun toRemote(layoutDirection: RemoteLayoutDirection): Int =
        when (type) {
            ColumnLayout.CENTER,
            ColumnLayout.SPACE_BETWEEN,
            ColumnLayout.SPACE_EVENLY,
            ColumnLayout.SPACE_AROUND -> type
            else ->
                if (layoutDirection == RemoteLayoutDirection.Ltr) ColumnLayout.START
                else ColumnLayout.END
        }

    fun toRemote(): Int =
        when (type) {
            ColumnLayout.CENTER,
            ColumnLayout.SPACE_BETWEEN,
            ColumnLayout.SPACE_EVENLY,
            ColumnLayout.SPACE_AROUND -> type
            else -> ColumnLayout.START
        }
}

internal interface RemoteSpaced {
    fun getSpacing(scope: RemoteStateScope): MaybeVariableFloat
}

internal data class RemoteSpacedArrangement(val space: RemoteDp) :
    RemoteArrangement.HorizontalOrVertical, RemoteSpaced {

    fun toRemoteHorizontal(): Int = ColumnLayout.START

    fun toRemoteVertical(): Int = ColumnLayout.TOP

    override fun getSpacing(scope: RemoteStateScope): MaybeVariableFloat =
        with(scope as InternalRemoteStateScope) {
            if (densityBehavior == RemoteDensityBehavior.Dp) {
                space.value.maybeVariableFloat
            } else {
                space.toPx().maybeVariableFloat
            }
        }
}

internal data class RemoteFloatSpacedArrangement(val space: RemoteFloat) :
    RemoteArrangement.HorizontalOrVertical, RemoteSpaced {

    fun toRemoteHorizontal(): Int = ColumnLayout.START

    fun toRemoteVertical(): Int = ColumnLayout.TOP

    override fun getSpacing(scope: RemoteStateScope): MaybeVariableFloat =
        with(scope as InternalRemoteStateScope) {
            if (densityBehavior == RemoteDensityBehavior.Dp) {
                (space / density.density).maybeVariableFloat
            } else {
                space.maybeVariableFloat
            }
        }
}

internal data class RemoteSpacedHorizontalArrangement(
    val space: RemoteDp,
    val alignment: RemoteAlignment.Horizontal,
) : RemoteArrangement.Horizontal, RemoteSpaced {

    fun toRemote(layoutDirection: RemoteLayoutDirection): Int = alignment.toRemote(layoutDirection)

    override fun getSpacing(scope: RemoteStateScope): MaybeVariableFloat =
        with(scope as InternalRemoteStateScope) {
            if (densityBehavior == RemoteDensityBehavior.Dp) {
                space.value.maybeVariableFloat
            } else {
                space.toPx().maybeVariableFloat
            }
        }
}

internal data class RemoteFloatSpacedHorizontalArrangement(
    val space: RemoteFloat,
    val alignment: RemoteAlignment.Horizontal,
) : RemoteArrangement.Horizontal, RemoteSpaced {

    fun toRemote(layoutDirection: RemoteLayoutDirection): Int = alignment.toRemote(layoutDirection)

    override fun getSpacing(scope: RemoteStateScope): MaybeVariableFloat =
        with(scope as InternalRemoteStateScope) {
            if (densityBehavior == RemoteDensityBehavior.Dp) {
                (space / density.density).maybeVariableFloat
            } else {
                space.maybeVariableFloat
            }
        }
}

internal data class RemoteSpacedAbsoluteHorizontalArrangement(
    val space: RemoteDp,
    val alignment: RemoteAlignment.Horizontal,
) : RemoteArrangement.Horizontal, RemoteSpaced {

    fun toRemote(layoutDirection: RemoteLayoutDirection): Int = alignment.toRemote(layoutDirection)

    override fun getSpacing(scope: RemoteStateScope): MaybeVariableFloat =
        with(scope as InternalRemoteStateScope) {
            if (densityBehavior == RemoteDensityBehavior.Dp) {
                space.value.maybeVariableFloat
            } else {
                space.toPx().maybeVariableFloat
            }
        }
}

internal data class RemoteFloatSpacedAbsoluteHorizontalArrangement(
    val space: RemoteFloat,
    val alignment: RemoteAlignment.Horizontal,
) : RemoteArrangement.Horizontal, RemoteSpaced {

    fun toRemote(layoutDirection: RemoteLayoutDirection): Int = alignment.toRemote(layoutDirection)

    override fun getSpacing(scope: RemoteStateScope): MaybeVariableFloat =
        with(scope as InternalRemoteStateScope) {
            if (densityBehavior == RemoteDensityBehavior.Dp) {
                (space / density.density).maybeVariableFloat
            } else {
                space.maybeVariableFloat
            }
        }
}

internal data class RemoteSpacedVerticalArrangement(
    val space: RemoteDp,
    val alignment: RemoteAlignment.Vertical,
) : RemoteArrangement.Vertical, RemoteSpaced {

    fun toRemote(): Int = alignment.toRemote()

    override fun getSpacing(scope: RemoteStateScope): MaybeVariableFloat =
        with(scope as InternalRemoteStateScope) {
            if (densityBehavior == RemoteDensityBehavior.Dp) {
                space.value.maybeVariableFloat
            } else {
                space.toPx().maybeVariableFloat
            }
        }
}

internal data class RemoteFloatSpacedVerticalArrangement(
    val space: RemoteFloat,
    val alignment: RemoteAlignment.Vertical,
) : RemoteArrangement.Vertical, RemoteSpaced {

    fun toRemote(): Int = alignment.toRemote()

    override fun getSpacing(scope: RemoteStateScope): MaybeVariableFloat =
        with(scope as InternalRemoteStateScope) {
            if (densityBehavior == RemoteDensityBehavior.Dp) {
                (space / density.density).maybeVariableFloat
            } else {
                space.maybeVariableFloat
            }
        }
}
