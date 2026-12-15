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
 * - **Header and actions**: Hides the header in compact heights, promotes the first action into the
 *   header's trailing slot on medium cards, and moves actions to a trailing rail on larger cards.
 * - **Items**: Scrolls on home screens when [ListTemplate.isScrollable] is `true`; otherwise slices
 *   items to fit the container height, showing tertiary detail on the first compact item when space
 *   allows.
 * - **Mini**: Uses a round button bulb in narrow slots and a summary strip in wider ones.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public object ListMatrixSelector :
    ArchetypeSelector<ListTemplate, AppWidgetSurface, MatrixContent> {

    override fun select(template: ListTemplate, surface: AppWidgetSurface): MatrixContent {
        val tiers = SizeTiers.from(surface.dimensions, surface)
        return when {
            tiers.height == HeightTier.H0 && tiers.width == WidthTier.W1 -> bulb(template)
            tiers.height == HeightTier.H0 -> strip(template)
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
        val isCompactH1 = tiers.height == HeightTier.H1
        val scrollable = isScrollable(template, surface, tiers)
        val heightDp = surface.dimensions.heightDp.toFloat()
        val headerSpec = cardHeaderSpec(template, tiers.width, tiers.height, heightDp)
        val useActionRail =
            template.actions.isNotEmpty() &&
                tiers.width >= WidthTier.W3 &&
                tiers.height >= HeightTier.H3
        val headerRendered = headerSpec.hasVisibleHeader && !useActionRail
        val resizableHomeCard =
            surface == AppWidgetSurface.MOBILE_HOME_SCREEN && tiers.height >= HeightTier.H2
        // Keep header slots on resizable home-screen cards so RemoteCompose can reveal them on
        // shrink.
        val emitHeader = headerSpec.hasVisibleHeader && (!useActionRail || resizableHomeCard)
        val showTertiaryText =
            (isW1 && tiers.height >= HeightTier.H3) ||
                (tiers.width >= WidthTier.W3 && tiers.height >= HeightTier.H4)
        val innerHeightDp = (heightDp - headerSpec.padding * 2f).coerceAtLeast(0f)
        val headerHeightDp = if (headerRendered) headerSpec.headerHeight else 0f
        val availableHeightDp = (innerHeightDp - headerHeightDp).coerceAtLeast(0f)

        val sourceItems =
            applyCompactTitleIfNeeded(
                items = template.items,
                compactTitle = if (isCompactH1) template.compactTitle else null,
            )
        val visibleItems =
            when {
                scrollable -> sourceItems
                isCompactH1 && sourceItems.firstNonDividerOrNull() !is ListItem.Checkbox ->
                    listOf(sourceItems.firstNonDividerOrNull() ?: sourceItems[0])
                else ->
                    takeFittingItems(
                        items = sourceItems,
                        availableHeightDp = availableHeightDp,
                        showTertiaryText = showTertiaryText,
                        isW1 = isW1,
                    )
            }
        val firstVisibleContent = visibleItems.firstNonDividerOrNull()
        val layoutMode =
            if (isCompactH1 && visibleItems.size == 1) {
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
                CardQuickActions.AdaptiveRail(template.actions, hideHeader = true)
            } else {
                null
            }
        val droppedActions =
            when {
                template.actions.isEmpty() -> false
                useActionRail ->
                    template.actions.size >
                        ActionRailDefaults.maxFittingActions(innerHeightDp, tiers.height)
                !isCompactH1 && !isW1 -> template.actions.size > 1
                else -> true
            }

        val liveResize =
            if (resizableHomeCard) {
                LiveResizeSpec(
                    collapseHeaderInCompactHeight = emitHeader,
                    collapseHeaderTrailingBelowWidthDp =
                        RemoteComposeTierBreakpoints.W2_MIN_WIDTH_DP.dp.takeIf {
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
            slotSpacing = headerSpec.slotSpacing.dp,
            cornerRadius = CARD_CORNER_RADIUS_DP.dp,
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
    ): CardHeaderSpec {
        val isW1 = widthTier == WidthTier.W1
        val isCompactH1 = heightTier == HeightTier.H1
        val effectiveTrailing: TrailingComponent? =
            when {
                isCompactH1 || isW1 -> null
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
        val showHeader = !isCompactH1 && (template.hasHeader || effectiveTrailing != null)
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
        val padding = if (isW1) W1_CARD_PADDING_DP else CARD_PADDING_DP
        val slotSpacing =
            when {
                !isW1 && heightTier == HeightTier.H4 && heightDp >= H5_MIN_HEIGHT_DP ->
                    TALL_SLOT_SPACING_DP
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
        val firstContentIdx = firstContentIndex(items)
        val item = items.getOrNull(firstContentIdx) as? ListItem.Compact ?: return items
        val existing = item.subtitle
        val updatedSubtitle =
            if (existing != null) combineSensitiveText(compactTitle, existing) else compactTitle
        return List(items.size) { index ->
            if (index == firstContentIdx) {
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
        isW1: Boolean,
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
                    isW1 = isW1,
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
        return result
    }

    private fun estimateItemHeightDp(
        item: ListItem,
        isFirstContent: Boolean,
        showTertiaryText: Boolean,
        isW1: Boolean,
    ): Float {
        val tappableFloor =
            if (item !is ListItem.Divider && item.action != null) {
                ListDefaults.MinTappableRowHeight.value
            } else {
                0f
            }
        val contentHeight =
            when (item) {
                is ListItem.Divider -> DIVIDER_ESTIMATED_HEIGHT_DP
                is ListItem.Checkbox -> CHECKBOX_ESTIMATED_HEIGHT_DP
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
                            item.style == ListItemStyle.Uncontained -> UNCONTAINED_ITEM_HEIGHT_DP
                            hasContainedTrailing -> CONTAINED_TRAILING_ITEM_HEIGHT_DP
                            item.style == ListItemStyle.Focused ->
                                FOCUSED_ITEM_BASE_HEIGHT_DP +
                                    if (item.subtitle != null) ITEM_SECONDARY_LINE_HEIGHT_DP else 0f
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
private const val W1_CARD_PADDING_DP = 8f
private const val CARD_CORNER_RADIUS_DP = 24f
private const val CARD_SLOT_SPACING_DP = 4f
private const val W1_EXPANDED_SLOT_SPACING_DP = 5f
private const val TALL_SLOT_SPACING_DP = 8f
private const val H5_MIN_HEIGHT_DP = 280f
private const val HEADER_ICON_SIZE_DP = 24f
private const val W1_HEADER_ICON_SIZE_DP = 16f
private const val HEADER_TEXT_SIZE_SP = 16f
private const val W1_HEADER_TEXT_SIZE_SP = 11f
private const val CARD_HEADER_HEIGHT_DP = 24f
private const val W1_HEADER_HEIGHT_DP = 16f
private const val STRIP_HORIZONTAL_PADDING_DP = 6f
private const val STRIP_ICON_SIZE_DP = 20f
private const val STRIP_TEXT_SIZE_SP = 14f
private const val COMPACT_ITEM_BASE_HEIGHT_DP = 24f
private const val FOCUSED_ITEM_BASE_HEIGHT_DP = 38f
private const val CONTAINED_TRAILING_ITEM_HEIGHT_DP = 52f
private const val UNCONTAINED_ITEM_HEIGHT_DP = 40f
private const val ITEM_SECONDARY_LINE_HEIGHT_DP = 14f
private const val DIVIDER_ESTIMATED_HEIGHT_DP = 20f
private const val CHECKBOX_ESTIMATED_HEIGHT_DP = 24f
private const val DETAIL_CARD_BASE_HEIGHT_DP = 34f
private const val DETAIL_CARD_BODY_HEIGHT_DP = 36f
private const val DETAIL_CARD_CHECK_ROW_HEIGHT_DP = 16f
