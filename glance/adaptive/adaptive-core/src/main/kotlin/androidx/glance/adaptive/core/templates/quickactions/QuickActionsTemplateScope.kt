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

import androidx.annotation.CheckResult
import androidx.annotation.RestrictTo
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.IconButton
import androidx.glance.adaptive.core.slots.IconTile
import androidx.glance.adaptive.core.slots.LeadingComponent
import androidx.glance.adaptive.core.slots.PrimaryComponent
import androidx.glance.adaptive.core.slots.SecondaryComponent
import androidx.glance.adaptive.core.slots.TrailingComponent
import androidx.glance.adaptive.core.templates.ActionScope
import androidx.glance.adaptive.core.templates.AdaptiveTile
import androidx.glance.adaptive.core.templates.AppHeader
import androidx.glance.adaptive.core.templates.ClickableScope
import androidx.glance.adaptive.core.templates.GlanceAdaptiveDsl
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplateDsl
import androidx.glance.adaptive.core.templates.SearchBar
import androidx.glance.adaptive.core.templates.TemplateIcon
import androidx.glance.adaptive.core.templates.TextScope
import androidx.glance.adaptive.core.templates.buildTemplateText

/**
 * Builds a [QuickActionsTemplate] using [QuickActionsTemplateScope]:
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
 * @param content DSL block configuring the slots of the [QuickActionsTemplate]
 * @return validated [QuickActionsTemplate] instance
 * @throws IllegalArgumentException if a component argument is invalid,
 *   [QuickActionsTemplateScope.tiles] or [QuickActionsTemplateScope.actions] is missing, empty, or
 *   has more than 8 entries, block slots are combined with slot-based fields, or a slot-based
 *   header is set without [QuickActionsTemplateScope.leading] and
 *   [QuickActionsTemplateScope.primary]
 * @throws IllegalStateException if a slot is configured more than once, a header slot block is
 *   empty, both [QuickActionsTemplateScope.actions] and [QuickActionsTemplateScope.tiles] are
 *   called, or a scope is modified after its block completes
 */
@CheckResult
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun quickActionsTemplate(
    content: QuickActionsTemplateScope.() -> Unit
): QuickActionsTemplate {
    val scope = QuickActionsTemplateScope()
    try {
        scope.apply(content)
    } finally {
        scope.isClosed = true
    }
    return scope.build()
}

/** Configures the semantic slots of a [QuickActionsTemplate]. */
@GlanceAdaptiveDsl
@GlanceAdaptiveTemplateDsl
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class QuickActionsTemplateScope internal constructor() {
    internal var isClosed: Boolean = false

    private var leading: LeadingComponent? = null
    private var primary: PrimaryComponent? = null
    private var secondary: SecondaryComponent? = null
    private var trailing: TrailingComponent? = null
    private var actions: List<IconTile>? = null
    private var header: AppHeader? = null
    private var search: SearchBar? = null
    private var hasHeroTile: Boolean = false
    private var tiles: List<AdaptiveTile>? = null
    private var isConfiguringTiles: Boolean = false

    /**
     * Sets the optional universal [AppHeader] shown above the template where there is room. Omit to
     * hide the header.
     *
     * @throws IllegalStateException if [header] was already set or this scope has completed
     */
    public fun header(header: AppHeader) {
        check(!isClosed) {
            "QuickActionsTemplateScope cannot be modified after quickActionsTemplate completes."
        }
        check(this.header == null) { "The header slot was already configured." }
        this.header = header
    }

    /**
     * Sets the optional [SearchBar] shown above the tile grid where there is room.
     *
     * @throws IllegalStateException if [search] was already set or this scope has completed
     */
    public fun search(search: SearchBar) {
        check(!isClosed) {
            "QuickActionsTemplateScope cannot be modified after quickActionsTemplate completes."
        }
        check(this.search == null) { "The search slot was already configured." }
        this.search = search
    }

    /**
     * Marks the first tile in [tiles] as a hero cell that fills the width left by the rest of its
     * row on wider layouts.
     *
     * @throws IllegalStateException if [heroTile] was already called or this scope has completed
     */
    // TODO(b/601186761): Decide before public API whether to fold heroTile() into tiles, make it a
    //  heroTile(AdaptiveTile) slot, or group template-level options under a settings slot.
    public fun heroTile() {
        check(!isClosed) {
            "QuickActionsTemplateScope cannot be modified after quickActionsTemplate completes."
        }
        check(!hasHeroTile) { "The heroTile slot was already configured." }
        hasHeroTile = true
    }

    /**
     * Configures the required tiles, 1 to 8, ordered by priority.
     *
     * Smaller surfaces keep earlier tiles first and drop trailing ones.
     *
     * @param block block adding 1 to 8 [AdaptiveTile] blocks in [TilesScope]
     * @throws IllegalStateException if [tiles] or [actions] was already called, or this scope has
     *   completed
     */
    public fun tiles(block: TilesScope.() -> Unit) {
        check(!isClosed) {
            "QuickActionsTemplateScope cannot be modified after quickActionsTemplate completes."
        }
        check(tiles == null && !isConfiguringTiles) { "The tiles slot was already configured." }
        check(actions == null) { "Cannot configure both actions and tiles." }
        isConfiguringTiles = true
        try {
            tiles = TilesScope.build(block)
        } finally {
            isConfiguringTiles = false
        }
    }

    // TODO(b/601187597): Remove legacy slot-based functions (leading, primary, secondary, trailing,
    //  actions) and their inner scopes once renderers and samples migrate to adaptive blocks.

    /**
     * Configures the header's leading icon slot. Required when the template has a header.
     *
     * @param content block adding a single component in [LeadingScope]
     * @throws IllegalStateException if [leading] was already called, [content] adds no component,
     *   or this scope has completed
     */
    public fun leading(content: LeadingScope.() -> Unit) {
        check(!isClosed) {
            "QuickActionsTemplateScope cannot be modified after quickActionsTemplate completes."
        }
        check(leading == null) { "The leading slot was already configured." }
        val scope = LeadingScope().apply(content)
        leading =
            checkNotNull(scope.component) {
                "The leading block must contain a component (for example, icon(...))."
            }
    }

    /**
     * Configures the header's title slot. Required when the template has a header.
     *
     * @param content block adding a single component in [PrimaryScope]
     * @throws IllegalStateException if [primary] was already called, [content] adds no component,
     *   or this scope has completed
     */
    public fun primary(content: PrimaryScope.() -> Unit) {
        check(!isClosed) {
            "QuickActionsTemplateScope cannot be modified after quickActionsTemplate completes."
        }
        check(primary == null) { "The primary slot was already configured." }
        val scope = PrimaryScope().apply(content)
        primary =
            checkNotNull(scope.component) {
                "The primary block must contain a component (for example, text(...))."
            }
    }

    /**
     * Configures the header's optional subtitle slot, shown beneath [primary] where there is room.
     *
     * @param content block adding a single component in [SecondaryScope]
     * @throws IllegalStateException if [secondary] was already called, [content] adds no component,
     *   or this scope has completed
     */
    public fun secondary(content: SecondaryScope.() -> Unit) {
        check(!isClosed) {
            "QuickActionsTemplateScope cannot be modified after quickActionsTemplate completes."
        }
        check(secondary == null) { "The secondary slot was already configured." }
        val scope = SecondaryScope().apply(content)
        secondary =
            checkNotNull(scope.component) {
                "The secondary block must contain a component (for example, text(...))."
            }
    }

    /**
     * Configures the header's optional trailing button, shown where the widget is wide enough.
     *
     * @param content block adding a single component in [TrailingScope]
     * @throws IllegalStateException if [trailing] was already called, [content] adds no component,
     *   or this scope has completed
     */
    public fun trailing(content: TrailingScope.() -> Unit) {
        check(!isClosed) {
            "QuickActionsTemplateScope cannot be modified after quickActionsTemplate completes."
        }
        check(trailing == null) { "The trailing slot was already configured." }
        val scope = TrailingScope().apply(content)
        trailing =
            checkNotNull(scope.component) {
                "The trailing block must contain a component (for example, iconButton(...))."
            }
    }

    /**
     * Configures the required actions, 1 to 8, ordered by priority.
     *
     * Smaller surfaces keep the earlier actions and drop the trailing ones.
     *
     * @param content block adding 1 to 8 actions in [ActionsScope]
     * @throws IllegalArgumentException if [content] adds no actions
     * @throws IllegalStateException if [actions] or [tiles] was already called, or this scope has
     *   completed
     */
    public fun actions(content: ActionsScope.() -> Unit) {
        check(!isClosed) {
            "QuickActionsTemplateScope cannot be modified after quickActionsTemplate completes."
        }
        check(actions == null) { "The actions slot was already configured." }
        check(tiles == null && !isConfiguringTiles) { "Cannot configure both actions and tiles." }
        actions = ActionsScope().apply(content).build()
    }

    internal fun build(): QuickActionsTemplate {
        val configuredTiles = tiles
        if (configuredTiles != null) {
            require(configuredTiles.isNotEmpty()) {
                "The tiles block must contain at least one tile (for example, add(ActionTile(...)))."
            }
        }
        return QuickActionsTemplate(
            actions = actions.orEmpty(),
            leading = leading,
            primary = primary,
            secondary = secondary,
            trailing = trailing,
            header = header,
            search = search,
            hasHeroTile = hasHeroTile,
            tiles = configuredTiles.orEmpty(),
        )
    }

    /** Populates the [QuickActionsTemplateScope.leading] slot of a [QuickActionsTemplate]. */
    @GlanceAdaptiveTemplateDsl
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public class LeadingScope internal constructor() {
        internal var component: LeadingComponent? = null

        /**
         * Places the header's icon, such as the app's badge, in the leading slot.
         *
         * @param icon [TemplateIcon] of the header's glyph
         * @throws IllegalStateException if a component was already added to this slot
         */
        public fun icon(icon: TemplateIcon) {
            check(component == null) { "The leading slot accepts only one component." }
            component = Icon(icon = icon.resId)
        }
    }

    /** Populates the [QuickActionsTemplateScope.primary] title slot of a [QuickActionsTemplate]. */
    @GlanceAdaptiveTemplateDsl
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public class PrimaryScope internal constructor() {
        internal var component: PrimaryComponent? = null

        /**
         * Places the header's title in the primary slot.
         *
         * @param value non-blank title (for example, `"Start a workout"`)
         * @param options optional block configuring [TextScope] settings such as
         *   [TextScope.sensitive]
         * @throws IllegalArgumentException if [value] is blank
         * @throws IllegalStateException if a component was already added to this slot
         */
        public fun text(value: String, options: TextScope.() -> Unit = {}) {
            check(component == null) { "The primary slot accepts only one component." }
            component = buildTemplateText(value, options)
        }
    }

    /**
     * Populates the [QuickActionsTemplateScope.secondary] subtitle slot of a
     * [QuickActionsTemplate].
     */
    @GlanceAdaptiveTemplateDsl
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public class SecondaryScope internal constructor() {
        internal var component: SecondaryComponent? = null

        /**
         * Places the header's subtitle in the secondary slot.
         *
         * @param value non-blank subtitle (for example, `"Last: Run, 5.2 km"`)
         * @param options optional block configuring [TextScope] settings such as
         *   [TextScope.sensitive]
         * @throws IllegalArgumentException if [value] is blank
         * @throws IllegalStateException if a component was already added to this slot
         */
        public fun text(value: String, options: TextScope.() -> Unit = {}) {
            check(component == null) { "The secondary slot accepts only one component." }
            component = buildTemplateText(value, options)
        }
    }

    /**
     * Populates the [QuickActionsTemplateScope.trailing] button slot of a [QuickActionsTemplate].
     */
    @GlanceAdaptiveTemplateDsl
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public class TrailingScope internal constructor() {
        internal var component: TrailingComponent? = null

        /**
         * Places an icon button at the header's end.
         *
         * @param icon [TemplateIcon] of the button's glyph
         * @param label non-blank name of what the button does, announced by accessibility services
         * @param options optional block configuring [ClickableScope.onClick] and
         *   [ClickableScope.sensitive]
         * @throws IllegalArgumentException if [label] is blank
         * @throws IllegalStateException if a component was already added to this slot
         */
        public fun iconButton(
            icon: TemplateIcon,
            label: String,
            options: ClickableScope.() -> Unit = {},
        ) {
            check(component == null) { "The trailing slot accepts only one component." }
            require(label.isNotBlank()) { "An icon button label must not be blank." }
            val scope = ClickableScope().apply(options)
            component =
                IconButton(
                    icon = icon.resId,
                    contentDescription = label,
                    action = scope.action,
                    sensitiveReplacement = scope.sensitiveReplacement,
                )
        }
    }

    /** Populates the [QuickActionsTemplateScope.actions] grid of a [QuickActionsTemplate]. */
    @GlanceAdaptiveTemplateDsl
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public class ActionsScope internal constructor() {
        private val tiles: MutableList<IconTile> = mutableListOf()

        /**
         * Appends an action: a glyph with its label, which runs [ActionScope.onClick] when tapped.
         *
         * The label is always the action's accessible name. Whether it is also drawn beneath the
         * glyph is up to the layout at each size.
         *
         * ```kotlin
         * action(TemplateIcon.fromResource(R.drawable.ic_garage), "Garage Door") {
         *     subtitle("Open")
         *     onClick(toggleGarage)
         * }
         * ```
         *
         * @param icon [TemplateIcon] of the action's glyph
         * @param label non-blank name of the action (for example, `"Run"`)
         * @param options optional block configuring [ActionScope.onClick], [ActionScope.sensitive]
         *   and [ActionScope.subtitle]; an action without [ActionScope.onClick] is shown but cannot
         *   be tapped
         * @throws IllegalArgumentException if [label] is blank
         */
        public fun action(icon: TemplateIcon, label: String, options: ActionScope.() -> Unit = {}) {
            require(label.isNotBlank()) { "An action label must not be blank." }
            val scope = ActionScope().apply(options)
            tiles.add(
                IconTile(
                    icon = icon.resId,
                    label = label,
                    action = scope.clickable.action,
                    sensitiveReplacement = scope.clickable.sensitiveReplacement,
                    subtitle = scope.subtitle,
                )
            )
        }

        internal fun build(): List<IconTile> {
            require(tiles.isNotEmpty()) {
                "The actions block must contain at least one action (for example, action(...))."
            }
            return tiles.toList()
        }
    }
}

/**
 * Collects ordered [AdaptiveTile] blocks for [QuickActionsTemplateScope.tiles].
 *
 * Narrower surfaces keep earlier tiles first and drop trailing tiles when space is limited.
 */
@GlanceAdaptiveDsl
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class TilesScope private constructor() {
    private var isClosed: Boolean = false

    private val items: MutableList<AdaptiveTile> = mutableListOf()

    /**
     * Appends [tile] to the tile grid.
     *
     * @param tile [AdaptiveTile] block (for example, an
     *   [androidx.glance.adaptive.core.templates.ActionTile])
     * @throws IllegalStateException if this scope has already completed
     */
    public fun add(tile: AdaptiveTile) {
        check(!isClosed) { "TilesScope cannot be modified after its block completes." }
        items.add(tile)
    }

    internal companion object {
        internal fun build(block: TilesScope.() -> Unit): List<AdaptiveTile> {
            val scope = TilesScope()
            try {
                scope.block()
            } finally {
                scope.isClosed = true
            }
            return scope.items.toList()
        }
    }
}
