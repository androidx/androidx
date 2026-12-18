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

package androidx.glance.adaptive.wear.templates.track

import androidx.annotation.RestrictTo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.selection.HeightTier
import androidx.glance.adaptive.core.selection.SelectedLayoutPlan
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.templates.track.TrackTemplate
import androidx.glance.wear.core.ContainerInfo

/**
 * Resolved layout plan for [androidx.glance.adaptive.core.templates.track.TrackTemplate] on Wear OS
 * surfaces.
 *
 * [WearTrackSizeSelector] resolves this plan from the surface's [SizeTiers], container type, and
 * physical dimensions, and [WearTrackTemplateRenderer] emits the corresponding RemoteCompose
 * hierarchy.
 */
// TODO(b/583630439): Confirm remaining Wear slot definitions once all Wear surfaces are finalized.
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class WearTrackSlots
internal constructor(
    /**
     * Whether the secondary caption line is shown beneath the primary headline in the header.
     *
     * On expanded Wear containers (`W2 x H2`), the bottom supporting row replaces the caption
     * unless no supporting items are provided.
     */
    public val showCaption: Boolean,
    /** Whether the bottom supporting text line is emitted when supporting items are present. */
    public val showSupporting: Boolean,
    /** Maximum number of supporting items joined into the bottom supporting line. */
    public val maxSupportingItems: Int,
    /** Outer diameter of the leading progress ring (or leading icon container). */
    public val ringSize: Dp,
    /** Size of the glyph drawn inside the leading ring or icon slot. */
    public val iconSize: Dp,
    /** Horizontal spacing between the leading visual and the headline text column. */
    public val leadingSpacing: Dp,
    /** Vertical spacing between the primary header row and the bottom supporting line. */
    public val verticalSpacing: Dp,
) : SelectedLayoutPlan<TrackTemplate> {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is WearTrackSlots) return false
        return showCaption == other.showCaption &&
            showSupporting == other.showSupporting &&
            maxSupportingItems == other.maxSupportingItems &&
            ringSize == other.ringSize &&
            iconSize == other.iconSize &&
            leadingSpacing == other.leadingSpacing &&
            verticalSpacing == other.verticalSpacing
    }

    override fun hashCode(): Int {
        var result = showCaption.hashCode()
        result = 31 * result + showSupporting.hashCode()
        result = 31 * result + maxSupportingItems
        result = 31 * result + ringSize.hashCode()
        result = 31 * result + iconSize.hashCode()
        result = 31 * result + leadingSpacing.hashCode()
        result = 31 * result + verticalSpacing.hashCode()
        return result
    }

    override fun toString(): String =
        "WearTrackSlots(showCaption=$showCaption, showSupporting=$showSupporting, " +
            "maxSupportingItems=$maxSupportingItems, ringSize=$ringSize, iconSize=$iconSize, " +
            "leadingSpacing=$leadingSpacing, verticalSpacing=$verticalSpacing)"

    public companion object {
        // TODO(b/595287309): Bump Small ringSize/iconSize to 56.dp / 28.dp once Wear template
        //  rendering adopts edgeToEdge with 4.dp outer padding.
        private val SmallRingSize: Dp = 44.dp
        private val SmallIconSize: Dp = 22.dp
        private val CompactLargeRingSize: Dp = 48.dp
        private val CompactLargeIconSize: Dp = 24.dp
        private val LargeRingSize: Dp = 56.dp
        private val LargeIconSize: Dp = 28.dp
        private val LeadingSpacing: Dp = 6.dp
        private val LargeVerticalSpacing: Dp = 8.dp
        private const val CompactLargeHeightThresholdDp: Int = 100
        private const val LargeMaxSupportingItems: Int = 2

        /**
         * Resolves a [WearTrackSlots] plan for a container of [containerType] at [tiers] and
         * [dimensions].
         *
         * @param tiers Resolved container breakpoints.
         * @param containerType The host container type (e.g. [ContainerInfo.CONTAINER_TYPE_SMALL]
         *   or [ContainerInfo.CONTAINER_TYPE_LARGE]).
         * @param dimensions Active container dimensions in dp, or `GlanceSurfaceSize(0, 0)` when
         *   unspecified.
         * @return The layout plan for that container.
         */
        public fun from(
            tiers: SizeTiers,
            containerType: Int = ContainerInfo.CONTAINER_TYPE_SMALL,
            dimensions: GlanceSurfaceSize = GlanceSurfaceSize(0, 0),
        ): WearTrackSlots {
            val isLarge =
                tiers.height >= HeightTier.H2 || containerType != ContainerInfo.CONTAINER_TYPE_SMALL
            val useFullLargeRing =
                isLarge &&
                    (dimensions.heightDp == 0 ||
                        dimensions.heightDp > CompactLargeHeightThresholdDp)
            val ringSize =
                when {
                    useFullLargeRing -> LargeRingSize
                    isLarge -> CompactLargeRingSize
                    else -> SmallRingSize
                }
            val iconSize =
                when {
                    useFullLargeRing -> LargeIconSize
                    isLarge -> CompactLargeIconSize
                    else -> SmallIconSize
                }

            return WearTrackSlots(
                showCaption = !isLarge,
                showSupporting = isLarge,
                maxSupportingItems = if (isLarge) LargeMaxSupportingItems else 0,
                ringSize = ringSize,
                iconSize = iconSize,
                leadingSpacing = LeadingSpacing,
                verticalSpacing = if (isLarge) LargeVerticalSpacing else 0.dp,
            )
        }
    }
}
