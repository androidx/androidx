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

package androidx.glance.adaptive.core.templates.quickactions

import androidx.annotation.RestrictTo
import androidx.annotation.Size
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.IconButton
import androidx.glance.adaptive.core.slots.IconTile
import androidx.glance.adaptive.core.slots.LeadingComponent
import androidx.glance.adaptive.core.slots.PrimaryComponent
import androidx.glance.adaptive.core.slots.Requirement
import androidx.glance.adaptive.core.slots.SecondaryComponent
import androidx.glance.adaptive.core.slots.TemplateRule
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.slots.TrailingComponent
import androidx.glance.adaptive.core.templates.AdaptiveTile
import androidx.glance.adaptive.core.templates.AppHeader
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.glance.adaptive.core.templates.SearchBar

/**
 * Adaptive template for a grid of tappable actions under an optional header and search bar, such as
 * smart home controls, a "Start a workout" quick launcher, or favorite contacts.
 *
 * Build an instance with [quickActionsTemplate]. Host renderers adapt the populated semantic slots
 * across [androidx.glance.adaptive.core.selection.GlanceSurface] breakpoints, and decide how many
 * items fit at a size:
 * - [QuickActionsTemplateScope.tiles] (required): 1 to 8 [AdaptiveTile] blocks, in priority order.
 * - [QuickActionsTemplateScope.header] (optional): universal [AppHeader] drawn above the widget
 *   where there is room. Omit to hide the header.
 * - [QuickActionsTemplateScope.search] (optional): [SearchBar] pill above the tile grid.
 * - [QuickActionsTemplateScope.heroTile] (optional): marks the first tile as a wider hero cell.
 *
 * Taps are described as [androidx.glance.adaptive.core.action.GlanceAdaptiveAction]s, never as
 * `Intent`s or `PendingIntent`s, so the template keeps value equality and can be sent to surfaces
 * without `PendingIntent` support.
 *
 * ```kotlin
 * val template = quickActionsTemplate {
 *     header(
 *         AppHeader(
 *             actions =
 *                 listOf(
 *                     AppHeaderButton(
 *                         AdaptiveIcon.fromResource(R.drawable.ic_refresh),
 *                         AdaptiveText("Refresh"),
 *                         refreshAction,
 *                     )
 *                 )
 *         )
 *     )
 *     search(SearchBar(hint = AdaptiveText("Search devices"), action = openSearch))
 *     heroTile()
 *     tiles {
 *         add(
 *             ActionTile(
 *                 icon = AdaptiveIcon.fromResource(R.drawable.ic_garage),
 *                 label = AdaptiveText("Garage Door"),
 *                 caption = AdaptiveText("Open"),
 *                 isActive = true,
 *                 action = toggleGarage,
 *             )
 *         )
 *         add(
 *             ActionTile(
 *                 icon = AdaptiveIcon.fromResource(R.drawable.ic_light),
 *                 label = AdaptiveText("Lights"),
 *                 caption = AdaptiveText("Off"),
 *                 action = toggleLights,
 *             )
 *         )
 *     }
 * }
 * ```
 *
 * @param actions slot-based actions, in display order, copied so later changes to the caller's list
 *   are not seen
 * @property leading optional header icon, such as an [Icon]
 * @property primary header title, such as a [TemplateText]
 * @property secondary optional header subtitle, shown beneath [primary]
 * @property trailing optional button at the header's end, such as an [IconButton]
 * @property header optional universal [AppHeader] drawn above the template, or `null` for none
 * @property search optional [SearchBar] drawn above the tile grid, or `null` for none
 * @property hasHeroTile whether the first tile in [tiles] fills the width left by its row
 * @param tiles adaptive tile blocks, in priority order (1 to 8), copied so later changes to the
 *   caller's list are not seen
 * @throws IllegalArgumentException if neither [tiles] nor [actions] has 1 to 8 entries, if block
 *   slots ([tiles], [header], [search], [hasHeroTile]) are combined with slot-based fields
 *   ([actions], [leading], [primary], [secondary], [trailing]), or if a slot-based header is set
 *   without [leading] and [primary]
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class QuickActionsTemplate
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public constructor(
    // TODO(b/601187597): Remove legacy slot-based parameters (actions, leading, primary, secondary,
    //  trailing) once renderers and samples migrate to adaptive blocks.
    actions: List<IconTile> = emptyList(),
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public val leading: LeadingComponent? = null,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public val primary: PrimaryComponent? = null,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val secondary: SecondaryComponent? = null,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public val trailing: TrailingComponent? = null,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public val header: AppHeader? = null,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public val search: SearchBar? = null,
    // TODO(b/601186761): Decide before public API whether to fold heroTile() into tiles, make it a
    //  heroTile(AdaptiveTile) slot, or group template-level options under a settings slot.
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public val hasHeroTile: Boolean = false,
    @Size(max = MAX_TILES.toLong()) tiles: List<AdaptiveTile> = emptyList(),
) : GlanceAdaptiveTemplate(templateId = TEMPLATE_ID) {

    /** The actions, in display order (1 to 8 when populated). */
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val actions: List<IconTile> = actions.toList()

    /** Adaptive tile blocks, in priority order (1 to 8 when populated), defensively copied. */
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @get:Size(max = MAX_TILES.toLong())
    public val tiles: List<AdaptiveTile> = tiles.toList()

    init {
        Rule.check(this)
    }

    /**
     * Whether the template has a legacy slot-based header ([leading], [primary], [secondary], or
     * [trailing]). Does not reflect the universal [header] slot.
     */
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val hasHeader: Boolean
        get() = leading != null || primary != null || secondary != null || trailing != null

    // TODO(b/601187597): Remove hasHeader, hasLegacySlots, and legacy slot validation once
    //  renderers and samples migrate to adaptive blocks.
    private val hasLegacySlots: Boolean
        get() = hasHeader || actions.isNotEmpty()

    private val hasBlockSlots: Boolean
        get() = header != null || search != null || hasHeroTile || tiles.isNotEmpty()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is QuickActionsTemplate) return false
        return leading == other.leading &&
            primary == other.primary &&
            secondary == other.secondary &&
            trailing == other.trailing &&
            actions == other.actions &&
            header == other.header &&
            search == other.search &&
            hasHeroTile == other.hasHeroTile &&
            tiles == other.tiles
    }

    override fun hashCode(): Int {
        var result = leading?.hashCode() ?: 0
        result = 31 * result + (primary?.hashCode() ?: 0)
        result = 31 * result + (secondary?.hashCode() ?: 0)
        result = 31 * result + (trailing?.hashCode() ?: 0)
        result = 31 * result + actions.hashCode()
        result = 31 * result + (header?.hashCode() ?: 0)
        result = 31 * result + (search?.hashCode() ?: 0)
        result = 31 * result + hasHeroTile.hashCode()
        result = 31 * result + tiles.hashCode()
        return result
    }

    override fun toString(): String =
        "QuickActionsTemplate(leading=$leading, primary=$primary, secondary=$secondary, " +
            "trailing=$trailing, actions=$actions, header=$header, search=$search, " +
            "hasHeroTile=$hasHeroTile, tiles=$tiles)"

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public companion object {
        /** Stable integer telemetry identifier for [QuickActionsTemplate]. */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public const val TEMPLATE_ID: Int = 2

        /** Most actions a [QuickActionsTemplate] holds: two rows of four. */
        internal const val MAX_ACTIONS: Int = 8

        /** Most [AdaptiveTile] blocks a [QuickActionsTemplate] holds: two rows of four. */
        internal const val MAX_TILES: Int = 8

        internal val Rule: TemplateRule<QuickActionsTemplate> =
            TemplateRule(
                templateName = "QuickActionsTemplate",
                Requirement(
                    "either tiles/header/search/heroTile or " +
                        "actions/leading/primary/secondary/trailing, not both"
                ) {
                    !(it.hasLegacySlots && it.hasBlockSlots)
                },
                Requirement("1 to $MAX_TILES tiles (call tiles { add(...) })") {
                    !it.hasBlockSlots || it.hasLegacySlots || it.tiles.size in 1..MAX_TILES
                },
                Requirement("1 to $MAX_ACTIONS actions (call actions { action(...) })") {
                    it.hasBlockSlots || it.actions.size in 1..MAX_ACTIONS
                },
                Requirement("a header icon with its header (call leading { icon(...) })") {
                    it.hasBlockSlots || !it.hasHeader || it.leading != null
                },
                Requirement("a header title with its header (call primary { text(...) })") {
                    it.hasBlockSlots || !it.hasHeader || it.primary != null
                },
            )
    }
}
