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

package androidx.glance.adaptive.appwidget.templates.list

import androidx.annotation.RestrictTo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteComposeTierBreakpoints
import androidx.glance.adaptive.appwidget.components.actionrail.ActionRailDefaults
import androidx.glance.adaptive.appwidget.components.list.ListDefaults
import androidx.glance.adaptive.appwidget.matrix.CardQuickActions
import androidx.glance.adaptive.appwidget.matrix.LiveResizeSpec
import androidx.glance.adaptive.appwidget.matrix.MatrixBulbContent
import androidx.glance.adaptive.appwidget.matrix.MatrixCardContent
import androidx.glance.adaptive.appwidget.matrix.MatrixContent
import androidx.glance.adaptive.appwidget.matrix.MatrixDefaults
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.appwidget.selection.from
import androidx.glance.adaptive.core.selection.ArchetypeSelector
import androidx.glance.adaptive.core.selection.HeightTier
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.selection.WidthTier
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.IconButton
import androidx.glance.adaptive.core.slots.ItemList
import androidx.glance.adaptive.core.slots.ItemListLayoutMode
import androidx.glance.adaptive.core.slots.ListItem
import androidx.glance.adaptive.core.slots.PrimaryComponent
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.slots.TrailingComponent
import androidx.glance.adaptive.core.templates.list.ListItemStyle
import androidx.glance.adaptive.core.templates.list.ListTemplate

/**
 * Maps a [ListTemplate] onto the Information Matrix for any backend's matrix renderer, such as
 * [androidx.glance.adaptive.appwidget.matrix.remoteviews.RemoteViewsMatrixRenderer] or
 * [androidx.glance.adaptive.appwidget.matrix.remotecompose.RemoteComposeMatrixRenderer].
 *
 * - **Header and actions**: Hides the header in compact heights (`H1` and lock-screen cards), shows
 *   an optional trailing header action at `W3–W4`, and moves `actions` to a trailing rail beside
 *   the list under the header at `W3–W4 × H3+`.
 * - **Items**: Scrolls on home screens when [ListTemplate.isScrollable] is `true` at `H2+`; in
 *   compact heights (`H1` and tall lock-screen slots) expands a single item; otherwise slices items
 *   to fit the container height, showing tertiary detail on the first compact item when space
 *   allows.
 * - **Compact & Mini**: Uses a round button bulb in narrow compact slots (`W1 × H0–H1`, including
 *   `1×1`), a summary strip in short `H0` slots, and a single-item card in taller `H0` lock-screen
 *   slots.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public object ListMatrixSelector :
    ArchetypeSelector<ListTemplate, AppWidgetSurface, MatrixContent> {

    override fun select(template: ListTemplate, surface: AppWidgetSurface): MatrixContent {
        val tiers = SizeTiers.from(surface.dimensions, surface)
        return when {
            tiers.width == WidthTier.W1 && tiers.height <= HeightTier.H1 -> bulb(template)
            tiers.height == HeightTier.H0 &&
                surface.dimensions.heightDp < LOCK_CARD_MIN_HEIGHT_DP -> strip(template)
            else -> card(template, tiers, surface)
        }
    }

    private fun bulb(template: ListTemplate): MatrixContent {
        val first = template.firstContentItem()
        val firstCompact = first as? ListItem.Compact
        val icon = template.leading as? Icon
        val trailing = template.trailing as? IconButton
        val primaryAction = template.actions.firstOrNull()
        val title = template.title as? TemplateText
        val (description, sensitive, action) =
            when {
                trailing != null ->
                    Triple(
                        trailing.contentDescription,
                        trailing.sensitiveReplacement,
                        trailing.action,
                    )
                primaryAction != null ->
                    Triple(
                        primaryAction.contentDescription,
                        primaryAction.sensitiveReplacement,
                        primaryAction.action,
                    )
                title != null -> Triple(title.value, title.sensitiveReplacement, first.action)
                else -> Triple(first.title.value, first.title.sensitiveReplacement, first.action)
            }
        return MatrixBulbContent(
            component =
                IconButton(
                    icon =
                        icon?.icon
                            ?: trailing?.icon
                            ?: primaryAction?.icon
                            ?: firstCompact?.leadingIcon?.icon
                            ?: firstCompact?.trailingIcon?.icon
                            ?: R.drawable.glance_adaptive_appwidget_ic_list_fallback,
                    contentDescription = description,
                    action = action,
                    sensitiveReplacement = sensitive,
                ),
            hasDroppedSlots =
                template.hasHeader ||
                    template.actions.isNotEmpty() ||
                    template.items.size > 1 ||
                    first.hasExtraContent(),
        )
    }

    private fun strip(template: ListTemplate): MatrixContent {
        val first = template.firstContentItem()
        val firstCompact = first as? ListItem.Compact
        val icon = template.leading as? Icon
        val primaryAction = template.actions.firstOrNull()
        val stripGlyph = icon?.icon ?: firstCompact?.leadingIcon?.icon ?: primaryAction?.icon
        val stripGlyphDescription =
            when {
                icon != null -> icon.contentDescription
                firstCompact?.leadingIcon != null -> firstCompact.leadingIcon?.contentDescription
                // Borrowed action glyphs are decorative on a strip; the summary text carries the
                // description.
                else -> null
            }
        val summary = buildStripSummary(template, first)
        return MatrixCardContent(
            leading = stripGlyph?.let { Icon(it, stripGlyphDescription, contained = false) },
            primary = summary,
            padding = 0.dp,
            headerHorizontalPadding = STRIP_HORIZONTAL_PADDING_DP.dp,
            leadingSize = STRIP_ICON_SIZE_DP.dp,
            primaryTextSize = STRIP_TEXT_SIZE_SP.sp,
            hasDroppedSlots =
                template.title != null ||
                    template.trailing != null ||
                    template.actions.isNotEmpty() ||
                    (template.leading != null &&
                        (icon == null || firstCompact?.leadingIcon != null)) ||
                    template.items.size > 1 ||
                    first.hasExtraContent(includeCompactSubtitle = false),
        )
    }

    private fun buildStripSummary(template: ListTemplate, first: ListItem): TemplateText {
        val headerTitle = template.title as? TemplateText
        return when (first) {
            is ListItem.Compact -> {
                val sub = first.subtitle
                if (sub != null) {
                    combineSensitiveText(sub, first.title)
                } else {
                    first.title
                }
            }
            is ListItem.Checkbox -> headerTitle ?: first.title
            is ListItem.DetailCard -> first.title
            is ListItem.Divider -> headerTitle ?: first.title
            // ListItem is not sealed; guard against unhandled subtypes.
            else -> error("Unsupported ListItem type: ${first::class.java.name}")
        }
    }

    private fun card(
        template: ListTemplate,
        tiers: SizeTiers,
        surface: AppWidgetSurface,
    ): MatrixContent {
        val isW1 = tiers.width == WidthTier.W1
        val isCompactHeight = tiers.height <= HeightTier.H1
        val scrollable = isScrollable(template, surface, tiers)
        val heightDp = surface.dimensions.heightDp.toFloat()
        val useActionRail =
            template.actions.isNotEmpty() &&
                tiers.width >= WidthTier.W3 &&
                tiers.height >= HeightTier.H3
        val headerSpec =
            cardHeaderSpec(template, tiers.width, tiers.height, heightDp, useActionRail)
        val headerRendered = headerSpec.hasVisibleHeader
        val resizableHomeCard =
            surface == AppWidgetSurface.MOBILE_HOME_SCREEN && tiers.height >= HeightTier.H2
        val emitHeader = headerSpec.hasVisibleHeader
        val showTertiaryText =
            (isW1 && tiers.height >= HeightTier.H3) ||
                (tiers.width >= WidthTier.W3 && tiers.height >= HeightTier.H4)
        val topPadding =
            if (emitHeader && headerSpec.compactTrailingPill) {
                COMPACT_PILL_CARD_TOP_PADDING_DP
            } else {
                headerSpec.padding
            }
        val innerHeightDp = (heightDp - topPadding - headerSpec.padding).coerceAtLeast(0f)
        val headerHeightDp = if (headerRendered) headerSpec.headerHeight else 0f
        val availableHeightDp = (innerHeightDp - headerHeightDp).coerceAtLeast(0f)

        val sourceItems =
            applyCompactTitleIfNeeded(
                items = template.items,
                compactTitle = if (isCompactHeight) template.compactTitle else null,
            )
        val visibleItems =
            when {
                scrollable -> sourceItems
                isCompactHeight -> listOf(firstCompactHeightItem(sourceItems))
                else ->
                    takeFittingItems(
                        items = sourceItems,
                        availableHeightDp = availableHeightDp,
                        showTertiaryText = showTertiaryText,
                        widthTier = tiers.width,
                    )
            }
        val firstVisibleContent = visibleItems.firstNonDividerOrNull()
        val layoutMode =
            if (isCompactHeight && visibleItems.size == 1) {
                ItemListLayoutMode.ExpandSingle
            } else {
                ItemListLayoutMode.Default
            }

        val leading =
            (template.leading as? Icon)?.let {
                Icon(it.icon, it.contentDescription, contained = false)
            } ?: template.leading

        val quickActions =
            if (useActionRail) {
                CardQuickActions.AdaptiveRail(template.actions, hideHeader = false)
            } else {
                null
            }
        val droppedActions =
            when {
                template.actions.isEmpty() -> false
                useActionRail ->
                    template.actions.size >
                        ActionRailDefaults.maxFittingActions(availableHeightDp, tiers.height)
                !isCompactHeight && tiers.width >= WidthTier.W3 -> template.actions.size > 1
                else -> true
            }

        val liveResize =
            if (resizableHomeCard) {
                LiveResizeSpec(
                    collapseHeaderInCompactHeight = emitHeader,
                    collapseHeaderTrailingBelowWidthDp =
                        RemoteComposeTierBreakpoints.W3_MIN_WIDTH_DP.dp.takeIf {
                            emitHeader && headerSpec.effectiveTrailing != null
                        },
                )
            } else {
                null
            }
        val firstVisibleCompact = firstVisibleContent as? ListItem.Compact

        return MatrixCardContent(
            leading = leading?.takeIf { emitHeader && headerSpec.hasVisibleLeading },
            primary = headerSpec.resolvedPrimary.takeIf { emitHeader },
            trailing = headerSpec.effectiveTrailing.takeIf { emitHeader },
            hero =
                ItemList(
                    items = visibleItems,
                    isScrollable = scrollable,
                    showTertiaryText = showTertiaryText,
                    layoutMode = layoutMode,
                ),
            padding = headerSpec.padding.dp,
            topPadding =
                COMPACT_PILL_CARD_TOP_PADDING_DP.dp.takeIf {
                    emitHeader && headerSpec.compactTrailingPill
                },
            slotSpacing = headerSpec.slotSpacing.dp,
            leadingSize =
                headerSpec.leadingSizeDp.dp.takeIf { emitHeader && headerSpec.hasVisibleLeading },
            primaryTextSize = headerSpec.headerTextSize.sp,
            compactHeader = true,
            compactTrailingPill = emitHeader && headerSpec.compactTrailingPill,
            headerHorizontalPadding = 0.dp,
            stackHeaderInNarrowWidth = false,
            quickActions = quickActions,
            liveResize = liveResize,
            hasDroppedSlots =
                (template.hasHeader && !headerRendered) ||
                    (template.title != null && headerSpec.resolvedPrimary == null) ||
                    (template.trailing != null && headerSpec.effectiveTrailing == null) ||
                    droppedActions ||
                    visibleItems.size < template.items.size ||
                    (!showTertiaryText && firstVisibleCompact?.tertiaryText != null) ||
                    (isW1 &&
                        showTertiaryText &&
                        firstVisibleCompact?.tertiaryText != null &&
                        firstVisibleCompact.tertiaryIcon != null) ||
                    (isW1 && hasAnyCompactAccessory(template.items)),
        )
    }

    private class CardHeaderSpec(
        val hasVisibleLeading: Boolean,
        val resolvedPrimary: PrimaryComponent?,
        val effectiveTrailing: TrailingComponent?,
        val compactTrailingPill: Boolean,
        val hasVisibleHeader: Boolean,
        val padding: Float,
        val slotSpacing: Float,
        val headerTextSize: Float,
        val leadingSizeDp: Float,
        val headerContentHeight: Float,
    ) {
        val headerHeight: Float
            get() = if (hasVisibleHeader) headerContentHeight + slotSpacing else 0f
    }

    private fun cardHeaderSpec(
        template: ListTemplate,
        widthTier: WidthTier,
        heightTier: HeightTier,
        heightDp: Float,
        useActionRail: Boolean,
    ): CardHeaderSpec {
        val isW1 = widthTier == WidthTier.W1
        val isCompactHeight = heightTier <= HeightTier.H1
        val effectiveTrailing: TrailingComponent? =
            when {
                isCompactHeight || widthTier < WidthTier.W3 -> null
                useActionRail -> template.trailing
                template.actions.isNotEmpty() -> {
                    val primary = template.actions[0]
                    if (primary.contained) {
                        primary
                    } else {
                        IconButton(
                            icon = primary.icon,
                            contentDescription = primary.contentDescription,
                            action = primary.action,
                            sensitiveReplacement = primary.sensitiveReplacement,
                            contained = true,
                        )
                    }
                }
                else -> template.trailing
            }
        val showHeader = !isCompactHeight && (template.hasHeader || effectiveTrailing != null)
        val hasVisibleLeading = showHeader && template.leading != null
        val resolvedPrimary =
            if (showHeader) {
                if (isW1) narrowHeaderTitle(template) else template.title
            } else {
                null
            }
        val hasVisibleHeader =
            hasVisibleLeading || resolvedPrimary != null || effectiveTrailing != null
        val compactTrailingPill = (effectiveTrailing as? IconButton)?.contained == true
        val padding = CARD_PADDING_DP
        val slotSpacing =
            when {
                compactTrailingPill -> 0f
                !isW1 &&
                    heightTier >= HeightTier.H4 &&
                    heightDp >= TALL_SLOT_SPACING_MIN_HEIGHT_DP -> TALL_SLOT_SPACING_DP
                isW1 && heightTier >= HeightTier.H3 -> W1_EXPANDED_SLOT_SPACING_DP
                else -> CARD_SLOT_SPACING_DP
            }
        val headerTextSize = if (isW1) W1_HEADER_TEXT_SIZE_SP else HEADER_TEXT_SIZE_SP
        val leadingSizeDp = if (isW1) W1_HEADER_ICON_SIZE_DP else HEADER_ICON_SIZE_DP
        val headerContentHeight =
            when {
                !hasVisibleHeader -> 0f
                compactTrailingPill -> MatrixDefaults.CompactTrailingPillTouchHeight.value
                effectiveTrailing is IconButton ->
                    MatrixDefaults.uncontainedTrailingHeight(
                            SizeTiers(widthTier, heightTier),
                            compactHeader = true,
                        )
                        .value
                isW1 -> W1_HEADER_HEIGHT_DP
                else -> CARD_HEADER_HEIGHT_DP
            }
        return CardHeaderSpec(
            hasVisibleLeading = hasVisibleLeading,
            resolvedPrimary = resolvedPrimary,
            effectiveTrailing = effectiveTrailing,
            compactTrailingPill = compactTrailingPill,
            hasVisibleHeader = hasVisibleHeader,
            padding = padding,
            slotSpacing = slotSpacing,
            headerTextSize = headerTextSize,
            leadingSizeDp = leadingSizeDp,
            headerContentHeight = headerContentHeight,
        )
    }

    private fun narrowHeaderTitle(template: ListTemplate): TemplateText? =
        if (template.title != null) {
            template.compactTitle ?: (template.title as? TemplateText)
        } else {
            null
        }

    private fun ListTemplate.firstContentItem(): ListItem =
        items.firstNonDividerOrNull() ?: items[0]

    private fun List<ListItem>.firstNonDividerOrNull(): ListItem? {
        for (i in indices) {
            val item = this[i]
            if (item !is ListItem.Divider) return item
        }
        return null
    }

    private fun firstContentIndex(items: List<ListItem>): Int {
        for (i in items.indices) {
            if (items[i] !is ListItem.Divider) return i
        }
        return 0
    }

    /**
     * Picks the index of the single item expanded in compact heights (`H1` and tall lock-screen
     * cards): skips leading dividers and, when a list begins with an [ListItemStyle.Uncontained]
     * heading followed by a content row (such as a checklist), advances to that content row so the
     * compact card stays actionable.
     */
    private fun firstCompactHeightIndex(items: List<ListItem>): Int {
        val firstIdx = firstContentIndex(items)
        val first = items[firstIdx]
        if (first is ListItem.Compact && first.style == ListItemStyle.Uncontained) {
            for (i in (firstIdx + 1) until items.size) {
                if (items[i] !is ListItem.Divider) return i
            }
        }
        return firstIdx
    }

    private fun firstCompactHeightItem(items: List<ListItem>): ListItem =
        items[firstCompactHeightIndex(items)]

    private fun hasAnyCompactAccessory(items: List<ListItem>): Boolean {
        for (i in items.indices) {
            val compact = items[i] as? ListItem.Compact
            if (
                compact != null &&
                    (compact.leadingIcon != null ||
                        compact.trailingIcon != null ||
                        compact.trailingChip != null)
            ) {
                return true
            }
        }
        return false
    }

    private fun ListItem.hasExtraContent(includeCompactSubtitle: Boolean = true): Boolean =
        when (this) {
            is ListItem.Compact ->
                (includeCompactSubtitle && subtitle != null) ||
                    tertiaryText != null ||
                    trailingIcon != null ||
                    trailingChip != null
            is ListItem.DetailCard -> body != null || checklistItems.isNotEmpty()
            is ListItem.Checkbox,
            is ListItem.Divider -> false
            // ListItem is not sealed; guard against unhandled subtypes.
            else -> error("Unsupported ListItem type: ${this::class.java.name}")
        }

    private fun combineSensitiveText(first: TemplateText, second: TemplateText): TemplateText {
        val combinedSensitive =
            if (first.sensitiveReplacement != null || second.sensitiveReplacement != null) {
                "${first.sensitiveReplacement ?: first.value} · " +
                    (second.sensitiveReplacement ?: second.value)
            } else {
                null
            }
        return TemplateText(
            value = "${first.value} · ${second.value}",
            sensitiveReplacement = combinedSensitive,
            isStruckThrough = second.isStruckThrough,
        )
    }

    private fun applyCompactTitleIfNeeded(
        items: List<ListItem>,
        compactTitle: TemplateText?,
    ): List<ListItem> {
        if (compactTitle == null) return items
        val targetIdx = firstCompactHeightIndex(items)
        val item = items.getOrNull(targetIdx) as? ListItem.Compact ?: return items
        val existing = item.subtitle
        val updatedSubtitle =
            if (existing != null) combineSensitiveText(compactTitle, existing) else compactTitle
        return List(items.size) { index ->
            if (index == targetIdx) {
                ListItem.Compact(
                    title = item.title,
                    subtitle = updatedSubtitle,
                    tertiaryText = item.tertiaryText,
                    tertiaryIcon = item.tertiaryIcon,
                    leadingIcon = item.leadingIcon,
                    trailingIcon = item.trailingIcon,
                    trailingChip = item.trailingChip,
                    action = item.action,
                    style = item.style,
                )
            } else {
                items[index]
            }
        }
    }

    private fun takeFittingItems(
        items: List<ListItem>,
        availableHeightDp: Float,
        showTertiaryText: Boolean,
        widthTier: WidthTier,
    ): List<ListItem> {
        if (items.isEmpty()) return emptyList()
        val firstContentIdx = firstContentIndex(items)
        val result = ArrayList<ListItem>(items.size)
        var usedDp = 0f
        val itemGapDp = ListDefaults.Spacing.value
        for (i in items.indices) {
            val item = items[i]
            val itemHeight =
                estimateItemHeightDp(
                    item = item,
                    isFirstContent = i == firstContentIdx,
                    showTertiaryText = showTertiaryText,
                    widthTier = widthTier,
                )
            val gap = if (i > 0) itemGapDp else 0f
            if (i > 0 && usedDp + gap + itemHeight > availableHeightDp) {
                break
            }
            usedDp += gap + itemHeight
            result.add(item)
        }
        while (result.size > 1 && result[result.lastIndex] is ListItem.Divider) {
            result.removeAt(result.lastIndex)
        }
        if (result.firstNonDividerOrNull() == null) {
            items.firstNonDividerOrNull()?.let {
                result.clear()
                result.add(it)
            }
        }
        // Avoid showing an orphaned Uncontained heading alone when an actionable item follows it
        // (for example, a checklist heading at tight H2 heights with a 48dp header pill).
        if (
            result.size == 1 && (result[0] as? ListItem.Compact)?.style == ListItemStyle.Uncontained
        ) {
            val fallback = firstCompactHeightItem(items)
            if (fallback !== result[0]) {
                result[0] = fallback
            }
        }
        return result
    }

    private fun estimateItemHeightDp(
        item: ListItem,
        isFirstContent: Boolean,
        showTertiaryText: Boolean,
        widthTier: WidthTier,
    ): Float {
        val isW1 = widthTier == WidthTier.W1
        val tappableFloor =
            if (item !is ListItem.Divider && item.action != null) {
                ListDefaults.MinTappableRowHeight.value
            } else {
                0f
            }
        val contentHeight =
            when (item) {
                is ListItem.Divider -> DIVIDER_ESTIMATED_HEIGHT_DP
                is ListItem.Checkbox ->
                    if (isW1) CHECKBOX_W1_ESTIMATED_HEIGHT_DP else CHECKBOX_ESTIMATED_HEIGHT_DP
                is ListItem.DetailCard -> {
                    var height = DETAIL_CARD_BASE_HEIGHT_DP
                    if (item.body != null) {
                        height += DETAIL_CARD_BODY_HEIGHT_DP
                    } else if (item.checklistItems.isNotEmpty()) {
                        val rows =
                            item.checklistItems.size.coerceAtMost(
                                ListDefaults.MAX_INLINE_CHECKLIST_ENTRIES
                            )
                        height += rows * DETAIL_CARD_CHECK_ROW_HEIGHT_DP
                    }
                    height
                }
                is ListItem.Compact -> {
                    val hasContainedTrailing = !isW1 && item.trailingIcon?.contained == true
                    var height =
                        when {
                            item.style == ListItemStyle.Uncontained ->
                                if (isW1) UNCONTAINED_W1_ITEM_HEIGHT_DP
                                else UNCONTAINED_ITEM_HEIGHT_DP
                            hasContainedTrailing -> CONTAINED_TRAILING_ITEM_HEIGHT_DP
                            item.style == ListItemStyle.Focused ->
                                FOCUSED_ITEM_BASE_HEIGHT_DP +
                                    (if (item.subtitle != null) ITEM_SECONDARY_LINE_HEIGHT_DP
                                    else 0f) +
                                    if (widthTier <= WidthTier.W2) FOCUSED_NARROW_WRAP_EXTRA_DP
                                    else 0f
                            else -> COMPACT_ITEM_BASE_HEIGHT_DP
                        }
                    if (isFirstContent && showTertiaryText && item.tertiaryText != null) {
                        height += ITEM_SECONDARY_LINE_HEIGHT_DP
                    }
                    height
                }
                // ListItem is not sealed; guard against unhandled subtypes.
                else -> error("Unsupported ListItem type: ${item::class.java.name}")
            }
        return contentHeight.coerceAtLeast(tappableFloor)
    }

    private fun isScrollable(
        template: ListTemplate,
        surface: AppWidgetSurface,
        tiers: SizeTiers,
    ): Boolean =
        template.isScrollable &&
            surface == AppWidgetSurface.MOBILE_HOME_SCREEN &&
            tiers.height >= HeightTier.H2
}

private const val CARD_PADDING_DP = 12f
private const val COMPACT_PILL_CARD_TOP_PADDING_DP = 4f
private const val LOCK_CARD_MIN_HEIGHT_DP = 72
private const val CARD_SLOT_SPACING_DP = 4f
private const val W1_EXPANDED_SLOT_SPACING_DP = 5f
private const val TALL_SLOT_SPACING_DP = 8f
private const val TALL_SLOT_SPACING_MIN_HEIGHT_DP = 280f
private const val HEADER_ICON_SIZE_DP = 24f
private const val W1_HEADER_ICON_SIZE_DP = 16f
private const val HEADER_TEXT_SIZE_SP = 16f
private const val W1_HEADER_TEXT_SIZE_SP = 12f
private const val CARD_HEADER_HEIGHT_DP = 24f
private const val W1_HEADER_HEIGHT_DP = 16f
private const val STRIP_HORIZONTAL_PADDING_DP = 6f
private const val STRIP_ICON_SIZE_DP = 20f
private const val STRIP_TEXT_SIZE_SP = 14f
private const val COMPACT_ITEM_BASE_HEIGHT_DP = 28f
private const val FOCUSED_ITEM_BASE_HEIGHT_DP = 40f
private const val FOCUSED_NARROW_WRAP_EXTRA_DP = 18f
private const val CONTAINED_TRAILING_ITEM_HEIGHT_DP = 52f
private const val UNCONTAINED_ITEM_HEIGHT_DP = 28f
private const val UNCONTAINED_W1_ITEM_HEIGHT_DP = 44f
private const val ITEM_SECONDARY_LINE_HEIGHT_DP = 16f
private const val DIVIDER_ESTIMATED_HEIGHT_DP = 22f
private const val CHECKBOX_ESTIMATED_HEIGHT_DP = 36f
private const val CHECKBOX_W1_ESTIMATED_HEIGHT_DP = 58f
private const val DETAIL_CARD_BASE_HEIGHT_DP = 34f
private const val DETAIL_CARD_BODY_HEIGHT_DP = 36f
private const val DETAIL_CARD_CHECK_ROW_HEIGHT_DP = 28f
