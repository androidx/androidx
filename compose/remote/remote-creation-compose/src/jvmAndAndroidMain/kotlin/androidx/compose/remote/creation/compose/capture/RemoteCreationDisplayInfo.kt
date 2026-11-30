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

@file:JvmName("RemoteCreationDisplayInfoKt")
@file:JvmMultifileClass

package androidx.compose.remote.creation.compose.capture

import androidx.annotation.FloatRange
import androidx.annotation.IntRange
import androidx.annotation.RestrictTo
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.creation.CreationDisplayInfo
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import kotlin.jvm.JvmInline

private const val baseDensity = 160f

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Immutable
@JvmInline
public value class RemoteDensityBehavior internal constructor(internal val value: Int) {
    override fun toString(): String =
        when (this) {
            Legacy -> "RemoteDensityBehavior.Legacy"
            Pixels -> "RemoteDensityBehavior.Pixels"
            Dp -> "RemoteDensityBehavior.Dp"
            else -> "RemoteDensityBehavior($value)"
        }

    public companion object {
        @Stable
        public val Legacy: RemoteDensityBehavior =
            RemoteDensityBehavior(CoreDocument.DENSITY_BEHAVIOR_LEGACY)

        @Stable
        public val Pixels: RemoteDensityBehavior =
            RemoteDensityBehavior(CoreDocument.DENSITY_BEHAVIOR_PIXELS)

        @Stable
        public val Dp: RemoteDensityBehavior =
            RemoteDensityBehavior(CoreDocument.DENSITY_BEHAVIOR_DP)
    }
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Immutable
public class RemoteCreationDisplayInfo
internal constructor(
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val width: Int,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val height: Int,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val density: Float,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val fontScale: Float = 1.0f,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val isInspectionMode: Boolean = false,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val densityBehavior: RemoteDensityBehavior = RemoteDensityBehavior.Legacy,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteCreationDisplayInfo) return false
        if (width != other.width) return false
        if (height != other.height) return false
        if (density != other.density) return false
        if (fontScale != other.fontScale) return false
        if (isInspectionMode != other.isInspectionMode) return false
        if (densityBehavior != other.densityBehavior) return false
        return true
    }

    override fun hashCode(): Int {
        var result = width
        result = 31 * result + height
        result = 31 * result + density.hashCode()
        result = 31 * result + fontScale.hashCode()
        result = 31 * result + isInspectionMode.hashCode()
        result = 31 * result + densityBehavior.hashCode()
        return result
    }

    override fun toString(): String {
        return "RemoteCreationDisplayInfo(" +
            "width=$width, " +
            "height=$height, " +
            "density=$density, " +
            "fontScale=$fontScale, " +
            "isInspectionMode=$isInspectionMode, " +
            "densityBehavior=$densityBehavior" +
            ")"
    }
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun RemoteCreationDisplayInfo(
    @IntRange(from = 1) width: Int,
    @IntRange(from = 1) height: Int,
    @IntRange(from = 1) densityDpi: Int,
    @FloatRange(from = 0.0, fromInclusive = false) fontScale: Float = 1.0f,
    isInspectionMode: Boolean = false,
    densityBehavior: RemoteDensityBehavior = RemoteDensityBehavior.Legacy,
): RemoteCreationDisplayInfo {
    return RemoteCreationDisplayInfo(
        width = width,
        height = height,
        density = densityDpi / baseDensity,
        fontScale = fontScale,
        isInspectionMode = isInspectionMode,
        densityBehavior = densityBehavior,
    )
}

internal fun RemoteCreationDisplayInfo.toCreationDisplayInfo() =
    CreationDisplayInfo(
        /* width = */ this.width,
        /* height = */ this.height,
        /* mDensityDpi = */ (this.density * baseDensity).toInt(),
        /* densityBehavior = */ this.densityBehavior.value,
    )

internal fun RemoteDensity.Companion.from(
    creationDisplayInfo: RemoteCreationDisplayInfo
): RemoteDensity = RemoteDensity(creationDisplayInfo.density.rf, creationDisplayInfo.fontScale.rf)
