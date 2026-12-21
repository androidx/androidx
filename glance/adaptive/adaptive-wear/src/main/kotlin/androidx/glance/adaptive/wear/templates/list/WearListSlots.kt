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

package androidx.glance.adaptive.wear.templates.list

import androidx.annotation.RestrictTo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.selection.HeightTier
import androidx.glance.adaptive.core.selection.SelectedLayoutPlan
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.templates.list.ListTemplate
import androidx.glance.wear.core.ContainerInfo

/**
 * Resolved layout plan for [androidx.glance.adaptive.core.templates.list.ListTemplate] on Wear OS
 * surfaces.
 *
 * [WearListSizeSelector] resolves this plan from the surface's [SizeTiers], container type,
 * physical dimensions, and template structure, and [WearListTemplateRenderer] emits the
 * corresponding RemoteCompose hierarchy.
 */
// TODO(b/583630439): Confirm remaining Wear slot definitions once all Wear surfaces are finalized.
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class WearListSlots
internal constructor(
    /**
     * Whether the compact header row (`leading`, `title`, and optional `trailing` or primary quick
     * action) is rendered above the item list.
     */
    public val showHeader: Boolean,
    /** Maximum number of non-divider items rendered in the non-scrollable Wear slice (1 or 2). */
    public val maxItems: Int,
    /**
     * Whether secondary item content (`Compact.subtitle`, `DetailCard.body`, or inline checklist
     * entries) is shown beneath each item's title.
     */
    public val showSubtitle: Boolean,
    /** Whether trailing icons or status badges on compact list items are shown. */
    public val showTrailingAccessory: Boolean,
    /**
     * Maximum lines for `DetailCard.body`, and maximum count of inline checklist entries per card.
     */
    public val maxDetailLines: Int,
    /** Vertical spacing between adjacent list item cards. */
    public val itemSpacing: Dp,
    /** Vertical spacing between the header row and the item list when [showHeader] is `true`. */
    public val headerSpacing: Dp,
    /** Corner radius applied to contained list item cards. */
    public val itemCornerRadius: Dp,
) : SelectedLayoutPlan<ListTemplate> {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is WearListSlots) return false
        return showHeader == other.showHeader &&
            maxItems == other.maxItems &&
            showSubtitle == other.showSubtitle &&
            showTrailingAccessory == other.showTrailingAccessory &&
            maxDetailLines == other.maxDetailLines &&
            itemSpacing == other.itemSpacing &&
            headerSpacing == other.headerSpacing &&
            itemCornerRadius == other.itemCornerRadius
    }

    override fun hashCode(): Int {
        var result = showHeader.hashCode()
        result = 31 * result + maxItems
        result = 31 * result + showSubtitle.hashCode()
        result = 31 * result + showTrailingAccessory.hashCode()
        result = 31 * result + maxDetailLines
        result = 31 * result + itemSpacing.hashCode()
        result = 31 * result + headerSpacing.hashCode()
        result = 31 * result + itemCornerRadius.hashCode()
        return result
    }

    override fun toString(): String =
        "WearListSlots(showHeader=$showHeader, maxItems=$maxItems, showSubtitle=$showSubtitle, " +
            "showTrailingAccessory=$showTrailingAccessory, maxDetailLines=$maxDetailLines, " +
            "itemSpacing=$itemSpacing, headerSpacing=$headerSpacing, " +
            "itemCornerRadius=$itemCornerRadius)"

    public companion object {
        // TODO(b/595287309): Revisit card padding and corner radius once Wear template rendering
        //  adopts edgeToEdge with 4.dp outer padding and concentric 28.dp inner radii.
        private val ItemSpacing: Dp = 4.dp
        private val CompactHeaderSpacing: Dp = 4.dp
        private val LargeHeaderSpacing: Dp = 6.dp
        private val ItemCornerRadius: Dp = 16.dp
        private const val CompactLargeHeightThresholdDp: Int = 100
        private const val MaxHeaderlessLargeItems: Int = 2

        /**
         * Resolves a [WearListSlots] plan for a container of [containerType] at [tiers] and
         * [dimensions] displaying a list with [contentItemCount] non-divider items.
         *
         * @param tiers Resolved container breakpoints.
         * @param hasHeader Whether the template declares any header slot or primary quick action.
         * @param contentItemCount Count of non-divider items declared on the template (must be >=
         *   1).
         * @param containerType The host container type (e.g. [ContainerInfo.CONTAINER_TYPE_SMALL]
         *   or [ContainerInfo.CONTAINER_TYPE_LARGE]).
         * @param dimensions Active container dimensions in dp, or `GlanceSurfaceSize(0, 0)` when
         *   unspecified.
         * @return The layout plan for that container.
         * @throws IllegalArgumentException if [contentItemCount] is not positive.
         */
        public fun from(
            tiers: SizeTiers,
            hasHeader: Boolean,
            contentItemCount: Int,
            containerType: Int = ContainerInfo.CONTAINER_TYPE_SMALL,
            dimensions: GlanceSurfaceSize = GlanceSurfaceSize(0, 0),
        ): WearListSlots {
            require(contentItemCount > 0) {
                "WearListSlots requires at least one content item, had $contentItemCount."
            }
            val isLarge =
                tiers.height >= HeightTier.H2 || containerType != ContainerInfo.CONTAINER_TYPE_SMALL
            val isCompactLarge = isLarge && dimensions.heightDp in 1..CompactLargeHeightThresholdDp

            if (!isLarge) {
                return WearListSlots(
                    showHeader = false,
                    maxItems = 1,
                    showSubtitle = true,
                    showTrailingAccessory = true,
                    maxDetailLines = 1,
                    itemSpacing = ItemSpacing,
                    headerSpacing = 0.dp,
                    itemCornerRadius = ItemCornerRadius,
                )
            }

            if (hasHeader) {
                return WearListSlots(
                    showHeader = true,
                    maxItems = 1,
                    showSubtitle = true,
                    showTrailingAccessory = true,
                    maxDetailLines = if (isCompactLarge) 1 else 2,
                    itemSpacing = ItemSpacing,
                    headerSpacing =
                        if (isCompactLarge) CompactHeaderSpacing else LargeHeaderSpacing,
                    itemCornerRadius = ItemCornerRadius,
                )
            }

            val visibleItems = contentItemCount.coerceAtMost(MaxHeaderlessLargeItems)
            return WearListSlots(
                showHeader = false,
                maxItems = visibleItems,
                showSubtitle = !isCompactLarge || visibleItems == 1,
                showTrailingAccessory = true,
                maxDetailLines = if (visibleItems == 1 && !isCompactLarge) 2 else 1,
                itemSpacing = ItemSpacing,
                headerSpacing = 0.dp,
                itemCornerRadius = ItemCornerRadius,
            )
        }
    }
}
