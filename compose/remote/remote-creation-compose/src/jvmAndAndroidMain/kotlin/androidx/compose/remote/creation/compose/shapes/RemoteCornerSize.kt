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

package androidx.compose.remote.creation.compose.shapes

import androidx.annotation.IntRange
import androidx.compose.remote.creation.compose.capture.RemoteDensity
import androidx.compose.remote.creation.compose.capture.RemoteDensityBehavior
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.remote.creation.compose.state.RemoteDp
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable

/**
 * Defines the size of a corner, which can be specified in [RemoteDp], pixels, or percentage and
 * resolved to pixels via [toPx]. For example, for a rounded shape it can be a corner radius.
 */
@Immutable
public interface RemoteCornerSize {

    /**
     * Converts the [RemoteCornerSize] to pixels in [RemoteFloat].
     *
     * @param shapeSize The [RemoteSize] of the shape in pixels.
     * @param density The current [RemoteDensity].
     * @return the corner size in pixels as a [RemoteFloat]
     */
    public fun toPx(shapeSize: RemoteSize, density: RemoteDensity): RemoteFloat
}

/**
 * Creates [RemoteCornerSize] with provided size.
 *
 * @param size the non-negative corner size defined in [RemoteDp] (`>= 0`).
 * @return a [RemoteCornerSize] with the given [size]
 */
@Stable public fun RemoteCornerSize(size: RemoteDp): RemoteCornerSize = RemoteDpCornerSize(size)

internal data class RemoteDpCornerSize(val size: RemoteDp) : RemoteCornerSize {
    override fun toString(): String = "CornerSize(size = ${size.value}.dp)"

    override fun toPx(shapeSize: RemoteSize, density: RemoteDensity): RemoteFloat {
        return size.toPx(density)
    }
}

/**
 * Creates [RemoteCornerSize] with provided size.
 *
 * @param size the non-negative corner size defined in pixels (`>= 0`).
 * @return a [RemoteCornerSize] with the given [size] in pixels
 */
@Stable public fun RemoteCornerSize(size: RemoteFloat): RemoteCornerSize = PxCornerSize(size)

internal data class PxCornerSize(val size: RemoteFloat) : RemoteCornerSize {
    override fun toString(): String = "CornerSize(size = $size.px)"

    override fun toPx(shapeSize: RemoteSize, density: RemoteDensity): RemoteFloat {
        return size
    }
}

/**
 * Creates [RemoteCornerSize] with provided size.
 *
 * @param percent the corner size defined in percents of the shape's smaller side. Can't be negative
 *   or larger than 100 percent.
 * @return a [RemoteCornerSize] with the given [percent] of the shape's smaller side
 * @throws IllegalArgumentException if [percent] is not in `0..100`.
 */
@Stable
public fun RemoteCornerSize(@IntRange(from = 0, to = 100) percent: Int): RemoteCornerSize {
    require(percent in 0..100) { "The percent should be in the range of [0, 100]" }
    return RemotePercentCornerSize(percent)
}

/** A [RemoteCornerSize] representing a sharp corner with a radius of zero. */
@Stable public val RemoteZeroCornerSize: RemoteCornerSize = RemoteCornerSize(0f.rf)

internal data class RemotePercentCornerSize(val percent: Int) : RemoteCornerSize {
    override fun toString(): String = "CornerSize(size = $percent%)"

    override fun toPx(shapeSize: RemoteSize, density: RemoteDensity): RemoteFloat {
        return shapeSize.minDimension * (percent / 100f).rf
    }
}

internal fun RemoteCornerSize.toDimension(
    shapeSize: RemoteSize,
    density: RemoteDensity,
    densityBehavior: RemoteDensityBehavior,
): RemoteFloat {
    return if (densityBehavior == RemoteDensityBehavior.Dp) {
        if (this is RemoteDpCornerSize) {
            size.value
        } else {
            toPx(shapeSize, density) / density.density
        }
    } else {
        toPx(shapeSize, density)
    }
}
