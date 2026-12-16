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

package androidx.glance.adaptive.wear.selection

import androidx.annotation.RestrictTo
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.selection.HeightTier
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.selection.WidthTier
import androidx.glance.wear.core.ContainerInfo

/**
 * Breakpoint resolution utility mapping physical container dimensions to standardized [SizeTiers]
 * on Wear OS glanceable surfaces.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public object WearSizeTiers {

    /** Resolves the [WidthTier] for a given [widthDp] dimension and [surface]. */
    public fun resolveWidthTier(widthDp: Float, surface: WearWidgetSurface): WidthTier {
        // TODO(b/583630439): Revisit width breakpoints when narrower Wear surfaces (e.g.
        //  complications) are added.
        return when (surface.containerType) {
            ContainerInfo.CONTAINER_TYPE_SMALL,
            ContainerInfo.CONTAINER_TYPE_LARGE,
            ContainerInfo.CONTAINER_TYPE_TILE_COMPAT -> WidthTier.W2
            else -> if (widthDp < 140f) WidthTier.W1 else WidthTier.W2
        }
    }

    /** Resolves the [WidthTier] for a given [widthDp] integer dimension and [surface]. */
    public fun resolveWidthTier(widthDp: Int, surface: WearWidgetSurface): WidthTier =
        resolveWidthTier(widthDp.toFloat(), surface)

    /** Resolves the [HeightTier] for a given [heightDp] dimension and [surface]. */
    public fun resolveHeightTier(heightDp: Float, surface: WearWidgetSurface): HeightTier {
        // TODO(b/583630439): Sort out full size tier mapping once all Wear surfaces are finalized.
        return when (surface.containerType) {
            ContainerInfo.CONTAINER_TYPE_SMALL -> HeightTier.H1
            ContainerInfo.CONTAINER_TYPE_LARGE,
            ContainerInfo.CONTAINER_TYPE_TILE_COMPAT -> HeightTier.H2
            else -> if (heightDp < 100f) HeightTier.H1 else HeightTier.H2
        }
    }

    /** Resolves the [HeightTier] for a given [heightDp] integer dimension and [surface]. */
    public fun resolveHeightTier(heightDp: Int, surface: WearWidgetSurface): HeightTier =
        resolveHeightTier(heightDp.toFloat(), surface)

    /** Resolves standardized [SizeTiers] given width/height in DP and target [surface]. */
    public fun from(widthDp: Float, heightDp: Float, surface: WearWidgetSurface): SizeTiers {
        val w = resolveWidthTier(widthDp, surface)
        val h = resolveHeightTier(heightDp, surface)
        return SizeTiers(w, h)
    }

    /** Resolves standardized [SizeTiers] given integer width/height in DP and target [surface]. */
    public fun from(widthDp: Int, heightDp: Int, surface: WearWidgetSurface): SizeTiers =
        from(widthDp.toFloat(), heightDp.toFloat(), surface)

    /** Resolves standardized [SizeTiers] given [dimensions] and target [surface]. */
    public fun from(dimensions: GlanceSurfaceSize, surface: WearWidgetSurface): SizeTiers =
        from(dimensions.widthDp.toFloat(), dimensions.heightDp.toFloat(), surface)
}

/** Resolves standardized [SizeTiers] for given [dimensions] on a [WearWidgetSurface]. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun SizeTiers.Companion.from(
    dimensions: GlanceSurfaceSize,
    surface: WearWidgetSurface,
): SizeTiers = WearSizeTiers.from(dimensions, surface)
