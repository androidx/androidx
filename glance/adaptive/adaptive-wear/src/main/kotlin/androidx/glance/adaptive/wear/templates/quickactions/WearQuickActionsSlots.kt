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

package androidx.glance.adaptive.wear.templates.quickactions

import androidx.annotation.RestrictTo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.selection.HeightTier
import androidx.glance.adaptive.core.selection.SelectedLayoutPlan
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.templates.quickactions.QuickActionsTemplate
import androidx.glance.wear.core.ContainerInfo

/**
 * Resolved layout plan for
 * [androidx.glance.adaptive.core.templates.quickactions.QuickActionsTemplate] on Wear OS surfaces.
 *
 * [WearQuickActionsSizeSelector] resolves this plan from the surface's [SizeTiers], container type,
 * physical dimensions, and template structure, and [WearQuickActionsTemplateRenderer] emits the
 * corresponding RemoteCompose hierarchy.
 */
// TODO(b/583630439): Confirm remaining Wear slot definitions once all Wear surfaces are finalized.
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class WearQuickActionsSlots
internal constructor(
    /**
     * Whether the compact header row (`leading`, `primary`, and optional `trailing`) is rendered
     * above the action grid.
     *
     * Hidden on Small containers (`W2 x H1`) so users always get tappable action tiles, and hidden
     * on Large containers (`W2 x H2`) when 3 or more actions trigger the 2-row grid override.
     */
    public val showHeader: Boolean,
    /** Number of tile columns in each row of the action grid (1 to 3). */
    public val columns: Int,
    /** Number of tile rows in the action grid (1 or 2). */
    public val rows: Int,
    /**
     * Whether each tile draws its text label beneath the icon.
     *
     * Disabled on Small containers and on 2-row Large grids to keep touch targets comfortable and
     * prevent clipping below the 225 dp round watch breakpoint.
     */
    public val showLabels: Boolean,
    /** Corner radius of each rounded action tile container. */
    public val tileCornerRadius: Dp,
    /** Horizontal and vertical gap between adjacent action tiles. */
    public val tileSpacing: Dp,
    /** Size of the glyph drawn inside each action tile. */
    public val iconSize: Dp,
    /** Vertical spacing between the header row and the action grid when [showHeader] is `true`. */
    public val headerSpacing: Dp,
) : SelectedLayoutPlan<QuickActionsTemplate> {
    /** Maximum number of actions displayed by this layout plan. */
    public val maxActions: Int
        get() = columns * rows

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is WearQuickActionsSlots) return false
        return showHeader == other.showHeader &&
            columns == other.columns &&
            rows == other.rows &&
            showLabels == other.showLabels &&
            tileCornerRadius == other.tileCornerRadius &&
            tileSpacing == other.tileSpacing &&
            iconSize == other.iconSize &&
            headerSpacing == other.headerSpacing
    }

    override fun hashCode(): Int {
        var result = showHeader.hashCode()
        result = 31 * result + columns
        result = 31 * result + rows
        result = 31 * result + showLabels.hashCode()
        result = 31 * result + tileCornerRadius.hashCode()
        result = 31 * result + tileSpacing.hashCode()
        result = 31 * result + iconSize.hashCode()
        result = 31 * result + headerSpacing.hashCode()
        return result
    }

    override fun toString(): String =
        "WearQuickActionsSlots(showHeader=$showHeader, columns=$columns, rows=$rows, " +
            "showLabels=$showLabels, tileCornerRadius=$tileCornerRadius, " +
            "tileSpacing=$tileSpacing, iconSize=$iconSize, headerSpacing=$headerSpacing)"

    public companion object {
        // TODO(b/595287309): Adopt edgeToEdge with 4.dp outer padding and concentric 28.dp inner
        //  corner radius once edgeToEdge support is wired through WearWidgetRenderResult.
        private val SmallTileCornerRadius: Dp = 22.dp
        private val SingleRowLargeTileCornerRadius: Dp = 20.dp
        private val TwoRowLargeTileCornerRadius: Dp = 16.dp
        private val TileSpacing: Dp = 4.dp
        private val CompactIconSize: Dp = 22.dp
        private val SingleRowLargeIconSize: Dp = 24.dp
        private val HeaderSpacing: Dp = 6.dp
        private const val CompactLargeHeightThresholdDp: Int = 100
        private const val MaxSmallColumns: Int = 3
        private const val SingleRowLargeMaxActions: Int = 2
        private const val TwoByTwoMaxActions: Int = 4

        /**
         * Resolves a [WearQuickActionsSlots] plan for a container of [containerType] at [tiers] and
         * [dimensions] displaying a template with [actionCount] actions and optional header.
         *
         * @param tiers Resolved container breakpoints.
         * @param hasHeader Whether the template declares a header (`leading` and `primary`).
         * @param actionCount Total number of actions declared on the template (must be >= 1).
         * @param containerType The host container type (e.g. [ContainerInfo.CONTAINER_TYPE_SMALL]
         *   or [ContainerInfo.CONTAINER_TYPE_LARGE]).
         * @param dimensions Active container dimensions in dp, or `GlanceSurfaceSize(0, 0)` when
         *   unspecified.
         * @return The layout plan for that container.
         * @throws IllegalArgumentException if [actionCount] is not positive.
         */
        public fun from(
            tiers: SizeTiers,
            hasHeader: Boolean,
            actionCount: Int,
            containerType: Int = ContainerInfo.CONTAINER_TYPE_SMALL,
            dimensions: GlanceSurfaceSize = GlanceSurfaceSize(0, 0),
        ): WearQuickActionsSlots {
            require(actionCount > 0) {
                "WearQuickActionsSlots requires at least one action, had $actionCount."
            }
            val isLarge =
                tiers.height >= HeightTier.H2 || containerType != ContainerInfo.CONTAINER_TYPE_SMALL
            val isCompactLarge = isLarge && dimensions.heightDp in 1..CompactLargeHeightThresholdDp

            if (!isLarge) {
                return WearQuickActionsSlots(
                    showHeader = false,
                    columns = actionCount.coerceAtMost(MaxSmallColumns),
                    rows = 1,
                    showLabels = false,
                    tileCornerRadius = SmallTileCornerRadius,
                    tileSpacing = TileSpacing,
                    iconSize = CompactIconSize,
                    headerSpacing = 0.dp,
                )
            }

            if (actionCount <= SingleRowLargeMaxActions) {
                return WearQuickActionsSlots(
                    showHeader = hasHeader,
                    columns = actionCount,
                    rows = 1,
                    showLabels = !hasHeader || !isCompactLarge,
                    tileCornerRadius = SingleRowLargeTileCornerRadius,
                    tileSpacing = TileSpacing,
                    iconSize = SingleRowLargeIconSize,
                    headerSpacing = if (hasHeader) HeaderSpacing else 0.dp,
                )
            }

            // Watch 3-6 button override on W2 x H2: hide the header and show two icon-only rows so
            // 3 to 6 actions fit comfortably with >= 48 dp tap targets.
            return WearQuickActionsSlots(
                showHeader = false,
                columns = if (actionCount <= TwoByTwoMaxActions) 2 else 3,
                rows = 2,
                showLabels = false,
                tileCornerRadius = TwoRowLargeTileCornerRadius,
                tileSpacing = TileSpacing,
                iconSize = CompactIconSize,
                headerSpacing = 0.dp,
            )
        }
    }
}
