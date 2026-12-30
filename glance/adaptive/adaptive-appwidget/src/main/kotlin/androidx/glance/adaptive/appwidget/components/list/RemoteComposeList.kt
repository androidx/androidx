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

package androidx.glance.adaptive.appwidget.components.list

import android.content.res.Resources
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteCollapsibleColumn
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteCornerRadius
import androidx.compose.remote.creation.compose.layout.RemoteOffset
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.layout.RemoteRowScope
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.RemoteRole
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clearAndSetSemantics
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.drawWithContent
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.heightIn
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.rememberRemoteScrollState
import androidx.compose.remote.creation.compose.modifier.role
import androidx.compose.remote.creation.compose.modifier.semantics
import androidx.compose.remote.creation.compose.modifier.stateDescription
import androidx.compose.remote.creation.compose.modifier.text
import androidx.compose.remote.creation.compose.modifier.verticalScroll
import androidx.compose.remote.creation.compose.modifier.width
import androidx.compose.remote.creation.compose.modifier.widthIn
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.state.RemoteBoolean
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteConfiguration
import androidx.compose.remote.creation.compose.state.RemotePaint
import androidx.compose.remote.creation.compose.state.lerp
import androidx.compose.remote.creation.compose.state.max
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.text.RemoteFontWeight
import androidx.compose.remote.creation.compose.text.RemoteTextAlign
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteComposeActions
import androidx.glance.adaptive.appwidget.components.RemoteComposeFonts
import androidx.glance.adaptive.appwidget.components.RemoteComposePalette
import androidx.glance.adaptive.appwidget.components.RemoteComposeTierBreakpoints
import androidx.glance.adaptive.appwidget.components.RemoteVectorGlyph
import androidx.glance.adaptive.appwidget.components.SlotText
import androidx.glance.adaptive.appwidget.components.buttonSemantics
import androidx.glance.adaptive.appwidget.components.collapseHeightWhenNot
import androidx.glance.adaptive.appwidget.components.collapseWhenNot
import androidx.glance.adaptive.appwidget.components.icon.Content
import androidx.glance.adaptive.appwidget.components.registerBoolean
import androidx.glance.adaptive.appwidget.components.registerDynamicColor
import androidx.glance.adaptive.appwidget.components.remoteTextDecoration
import androidx.glance.adaptive.core.selection.HeightTier
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.selection.WidthTier
import androidx.glance.adaptive.core.slots.Badge
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.ItemList
import androidx.glance.adaptive.core.slots.ItemListLayoutMode
import androidx.glance.adaptive.core.slots.ListItem
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.list.ListItemStyle

// Internal RemoteCompose layout metrics mirroring the RemoteViews list row XMLs.
// Cross-backend design tokens live in ListDefaults; OEM-customizable values use platform
// @android:color/system_* and @android:dimen/system_app_widget_* resources.
private const val ITEM_OUTLINE_STROKE_WIDTH_DP = 1f
private const val FOCUSED_VERTICAL_PADDING_DP = 8f
private const val FOCUSED_NARROW_VERTICAL_PADDING_DP = 6f
private const val CONTAINED_TRAILING_VERTICAL_PADDING_DP = 6f
private const val CONTAINED_TRAILING_END_PADDING_DP = 10f
private const val COMPACT_VERTICAL_PADDING_DP = 5f
private const val COMPACT_NARROW_VERTICAL_PADDING_DP = 4f
private const val TERTIARY_ICON_GAP_DP = 4f
private const val ITEM_TEXT_SPACING_DP = 2f
private const val ITEM_TRAILING_GAP_DP = 8f
private const val DIVIDER_STROKE_WIDTH_DP = 1f
private const val DIVIDER_HORIZONTAL_PADDING_DP = 12f
private const val DIVIDER_VERTICAL_PADDING_DP = 2f
private const val CHECKBOX_TEXT_GAP_DP = 8f
private const val CHECKBOX_PILL_START_PADDING_DP = 10f
private const val CHECKBOX_PILL_END_PADDING_DP = 12f
private const val CHECKBOX_PILL_VERTICAL_PADDING_DP = 6f
private const val CHECKBOX_NARROW_INNER_PADDING_DP = 4f
private const val CHECKBOX_NARROW_ICON_GAP_DP = 4f
private const val DETAIL_CARD_VERTICAL_PADDING_DP = 6f
private const val DETAIL_CARD_INNER_GAP_DP = 2f
private const val DETAIL_CARD_CHECKLIST_TOP_GAP_DP = 6f
private const val INLINE_CHECK_START_PADDING_DP = 6f
private const val INLINE_CHECK_END_PADDING_DP = 8f
private const val INLINE_CHECK_VERTICAL_PADDING_DP = 4f
private const val INLINE_CHECK_GAP_DP = 8f
private const val INLINE_CHECK_ROW_GAP_DP = 4f
private const val SECONDARY_TEXT_ALPHA = 0.7f
private const val BODY_TEXT_ALPHA = 0.8f

/** Shared rendering context threaded across list layouts and item composables. */
private class ListRenderContext(
    val taps: RemoteComposeActions,
    val tiers: SizeTiers,
    val showTertiaryText: Boolean,
    val showAccessoriesInWidth: RemoteBoolean,
)

/** Resolved visual style and container geometry for a [ListItem.Compact] row. */
private class CompactRowStyle(
    val isFocused: Boolean,
    val isUncontained: Boolean,
    val hasContainedTrailing: Boolean,
    val stackedText: Boolean,
    val containerColor: RemoteColor,
    val contentColor: RemoteColor,
    val secondaryColor: RemoteColor,
)

/**
 * Draws an [ItemList] for the hero slot — the RemoteCompose counterpart of
 * [ItemList.buildRemoteViews] and [bindScrollableList].
 *
 * The component clips and top-aligns itself so the enclosing matrix renderer needs no list-specific
 * branching:
 * - [ScrollableListContent] wraps scrollable lists in a clipped, vertically scrollable
 *   [RemoteColumn] that collapses rows outside the compact-focus item at compact height.
 * - [SingleItemListContent] handles [ItemListLayoutMode.ExpandSingle].
 * - [CollapsibleListContent] anchors items through the first content row and places trailing items
 *   in a weighted [RemoteCollapsibleColumn] for clean bottom-up truncation.
 */
@RemoteComposable
@Composable
internal fun ItemList.Content(taps: RemoteComposeActions, tiers: SizeTiers) {
    val firstContentIdx = firstContentIndex(items)
    val showAccessoriesInWidth =
        RemoteConfiguration.windowWidth.isGreaterThanOrEqualTo(
            RemoteComposeTierBreakpoints.W2_MIN_WIDTH_DP.rdp
        )
    val renderContext =
        ListRenderContext(
            taps = taps,
            tiers = tiers,
            showTertiaryText = showTertiaryText,
            showAccessoriesInWidth = showAccessoriesInWidth,
        )
    val firstCompactIdx = firstCompactIndex(items)
    val hoistAccessoriesCondition = firstCompactIdx >= 0

    when {
        isScrollable ->
            ScrollableListContent(
                items = items,
                firstContentIdx = firstContentIdx,
                renderContext = renderContext,
                hoistAccessoriesCondition = hoistAccessoriesCondition,
            )
        layoutMode == ItemListLayoutMode.ExpandSingle ->
            SingleItemListContent(
                items = items,
                anchorIdx = firstCompactHeightIndex(items),
                renderContext = renderContext,
            )
        else ->
            CollapsibleListContent(
                items = items,
                firstContentIdx = firstContentIdx,
                firstCompactIdx = firstCompactIdx,
                renderContext = renderContext,
                hoistAccessoriesCondition = hoistAccessoriesCondition,
            )
    }
}

@RemoteComposable
@Composable
private fun ScrollableListContent(
    items: List<ListItem>,
    firstContentIdx: Int,
    renderContext: ListRenderContext,
    hoistAccessoriesCondition: Boolean,
) {
    val compactFocusIdx = firstCompactHeightIndex(items)
    val showMultiItemInHeight =
        RemoteConfiguration.windowHeight.isGreaterThanOrEqualTo(
            RemoteComposeTierBreakpoints.H2_MIN_HEIGHT_DP.rdp
        )
    val listModifier =
        RemoteModifier.fillMaxSize()
            .registerBoolean(
                renderContext.showAccessoriesInWidth.takeIf { hoistAccessoriesCondition }
            )
            .verticalScroll(rememberRemoteScrollState())
    RemoteBox(
        modifier = RemoteModifier.fillMaxSize().clip(),
        contentAlignment = RemoteAlignment.TopStart,
    ) {
        RemoteColumn(
            modifier = listModifier,
            horizontalAlignment = RemoteAlignment.Start,
        ) {
            for (i in items.indices) {
                ScrollableListRow(
                    item = items[i],
                    index = i,
                    isFirstContent = i == firstContentIdx,
                    isCompactFocus = i == compactFocusIdx,
                    showMultiItemInHeight = showMultiItemInHeight,
                    renderContext = renderContext,
                )
            }
        }
    }
}

@RemoteComposable
@Composable
private fun ScrollableListRow(
    item: ListItem,
    index: Int,
    isFirstContent: Boolean,
    isCompactFocus: Boolean,
    showMultiItemInHeight: RemoteBoolean,
    renderContext: ListRenderContext,
) {
    if (isCompactFocus && index == 0) {
        item.Content(renderContext, isFirstContent = isFirstContent)
        return
    }
    val topPad =
        when {
            isCompactFocus -> showMultiItemInHeight.select(ListDefaults.Spacing.rdp, 0.rdp)
            index > 0 -> ListDefaults.Spacing.rdp
            else -> 0.rdp
        }
    val rowModifier =
        RemoteModifier.fillMaxWidth().padding(top = topPad).let { mod ->
            if (!isCompactFocus) {
                mod.collapseHeightWhenNot(showMultiItemInHeight)
            } else {
                mod
            }
        }
    RemoteBox(modifier = rowModifier) { item.Content(renderContext, isFirstContent) }
}

@RemoteComposable
@Composable
private fun SingleItemListContent(
    items: List<ListItem>,
    anchorIdx: Int,
    renderContext: ListRenderContext,
) {
    RemoteColumn(
        modifier = RemoteModifier.fillMaxSize().clip(),
        horizontalAlignment = RemoteAlignment.Start,
    ) {
        items
            .getOrNull(anchorIdx)
            ?.Content(
                renderContext = renderContext,
                isFirstContent = true,
                expand = true,
                hoistAccessoriesInRow = true,
            )
    }
}

@RemoteComposable
@Composable
private fun CollapsibleListContent(
    items: List<ListItem>,
    firstContentIdx: Int,
    firstCompactIdx: Int,
    renderContext: ListRenderContext,
    hoistAccessoriesCondition: Boolean,
) {
    val compactAnchorIdx = firstCompactHeightIndex(items)
    val collapseLeadingItemsInH1 = compactAnchorIdx > 0
    val showMultiItemInHeight =
        if (collapseLeadingItemsInH1) {
            RemoteConfiguration.windowHeight.isGreaterThanOrEqualTo(
                RemoteComposeTierBreakpoints.H2_MIN_HEIGHT_DP.rdp
            )
        } else {
            null
        }
    // When no leading collapsible wrapper exists to emit showAccessoriesInWidth into RemoteColumn,
    // hoist it inside the first Compact row's outer RemoteBox (never directly under
    // RootLayoutComponent, which skips top-level float re-evaluation on live resize).
    val hoistCompactRowIdx =
        if (hoistAccessoriesCondition && !collapseLeadingItemsInH1) firstCompactIdx else -1
    // Keep the compact-focus row anchored (skipping leading dividers and an uncontained heading
    // followed by a content row) so compact heights keep an actionable item visible, collapse items
    // ahead of it on live shrink to H1, and place trailing items in a weighted
    // RemoteCollapsibleColumn so non-fitting rows hide cleanly from the bottom up.
    RemoteColumn(
        modifier = RemoteModifier.fillMaxSize().clip(),
        horizontalAlignment = RemoteAlignment.Start,
    ) {
        for (i in 0 until compactAnchorIdx.coerceAtMost(items.size)) {
            LeadingCollapsibleItem(
                item = items[i],
                isFirstContent = i == firstContentIdx,
                renderContext = renderContext,
                showInCompactHeight = showMultiItemInHeight,
                hoistAccessoriesCondition = hoistAccessoriesCondition && i == 0,
            )
        }
        if (compactAnchorIdx < items.size) {
            items[compactAnchorIdx].Content(
                renderContext = renderContext,
                isFirstContent = compactAnchorIdx == firstContentIdx,
                hoistAccessoriesInRow = compactAnchorIdx == hoistCompactRowIdx,
            )
        }
        if (compactAnchorIdx + 1 < items.size) {
            // Host RemoteCollapsibleColumn inside a weighted RemoteBox so an OVERRIDE_GONE pass at
            // compact height cannot cause the parent ColumnLayout to skip its weight when the
            // widget grows back.
            RemoteBox(modifier = RemoteModifier.weight(1f.rf).fillMaxWidth()) {
                RemoteCollapsibleColumn(
                    modifier = RemoteModifier.fillMaxSize(),
                    horizontalAlignment = RemoteAlignment.Start,
                ) {
                    for (i in (compactAnchorIdx + 1) until items.size) {
                        RemoteBox(
                            modifier =
                                RemoteModifier.fillMaxWidth()
                                    .padding(top = ListDefaults.Spacing.rdp)
                        ) {
                            items[i].Content(
                                renderContext = renderContext,
                                isFirstContent = false,
                                hoistAccessoriesInRow = i == hoistCompactRowIdx,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Renders an item before `compactAnchorIdx` (such as a leading divider or uncontained heading),
 * owning the trailing [ListDefaults.Spacing] gap so both item and gap collapse cleanly together on
 * live shrink into `H1`.
 */
@RemoteComposable
@Composable
private fun LeadingCollapsibleItem(
    item: ListItem,
    isFirstContent: Boolean,
    renderContext: ListRenderContext,
    showInCompactHeight: RemoteBoolean?,
    hoistAccessoriesCondition: Boolean,
) {
    val baseModifier =
        RemoteModifier.fillMaxWidth()
            .padding(bottom = ListDefaults.Spacing.rdp)
            .registerBoolean(
                renderContext.showAccessoriesInWidth.takeIf { hoistAccessoriesCondition }
            )
    val modifier =
        if (showInCompactHeight != null) {
            baseModifier.collapseHeightWhenNot(showInCompactHeight)
        } else {
            baseModifier
        }
    RemoteBox(modifier = modifier) { item.Content(renderContext, isFirstContent = isFirstContent) }
}

@RemoteComposable
@Composable
private fun ListItem.Content(
    renderContext: ListRenderContext,
    isFirstContent: Boolean,
    expand: Boolean = false,
    hoistAccessoriesInRow: Boolean = false,
) {
    when (this) {
        is ListItem.Divider -> DividerContent()
        is ListItem.Compact ->
            CompactContent(
                renderContext = renderContext,
                isFirstContent = isFirstContent,
                expand = expand,
                hoistAccessoriesInRow = hoistAccessoriesInRow,
            )
        is ListItem.Checkbox ->
            CheckboxContent(
                taps = renderContext.taps,
                tiers = renderContext.tiers,
                expand = expand,
            )
        is ListItem.DetailCard ->
            DetailCardContent(
                taps = renderContext.taps,
                tiers = renderContext.tiers,
                expand = expand,
            )
        // ListItem is not sealed, so new item types can be added without breaking callers; this
        // is only reachable if one is added without being handled here.
        else -> error("Unsupported ListItem type: ${this::class.java.name}")
    }
}

@RemoteComposable
@Composable
private fun ListItem.Divider.DividerContent() {
    val dividerTextColor =
        lerp(
            RemoteComposePalette.widgetBackground,
            RemoteComposePalette.onSecondaryContainer,
            SECONDARY_TEXT_ALPHA.rf,
        )
    RemoteBox(
        modifier =
            RemoteModifier.fillMaxWidth()
                .outlinedRoundedBackground(
                    cornerRadiusDp = ListDefaults.DividerCornerRadius.value,
                    strokeWidthDp = DIVIDER_STROKE_WIDTH_DP,
                    strokeColor = RemoteComposePalette.secondaryContainer,
                )
                .padding(
                    horizontal = DIVIDER_HORIZONTAL_PADDING_DP.rdp,
                    vertical = DIVIDER_VERTICAL_PADDING_DP.rdp,
                ),
        contentAlignment = RemoteAlignment.CenterStart,
    ) {
        SlotText(
            text = title.value,
            fontSize = ListDefaults.DividerTextSize,
            fontWeight = RemoteComposeFonts.SemiBold,
            color = dividerTextColor,
            textDecoration = title.remoteTextDecoration(),
        )
    }
}

@RemoteComposable
@Composable
private fun ListItem.Compact.CompactContent(
    renderContext: ListRenderContext,
    isFirstContent: Boolean,
    expand: Boolean,
    hoistAccessoriesInRow: Boolean,
) {
    val narrow = renderContext.tiers.width == WidthTier.W1
    val rowStyle =
        resolveCompactRowStyle(
            style = style,
            hasContainedTrailing = !narrow && trailingIcon?.contained == true,
        )
    val isRowTappable = renderContext.taps.isTappable(action)
    val sizeModifier =
        when {
            expand -> RemoteModifier.fillMaxSize()
            isRowTappable ->
                RemoteModifier.fillMaxWidth().heightIn(min = ListDefaults.MinTappableRowHeight.rdp)
            !rowStyle.isUncontained ->
                RemoteModifier.fillMaxWidth().heightIn(min = ListDefaults.MinCompactRowHeight.rdp)
            else -> RemoteModifier.fillMaxWidth()
        }
    val backgroundModifier =
        itemBackgroundModifier(
            sizeModifier = sizeModifier,
            style = style,
            containerColor = rowStyle.containerColor,
        )
    val showAccessoriesInWidth = renderContext.showAccessoriesInWidth
    val isNarrowWidth = !showAccessoriesInWidth
    val surfaceModifier =
        with(renderContext.taps) {
            backgroundModifier.buttonSemantics(tappable = isRowTappable).widgetClickable(action)
        }
    val titleMaxLines =
        when {
            expand && subtitle != null -> 1
            rowStyle.isFocused && narrow -> 3
            rowStyle.isUncontained ||
                expand ||
                (rowStyle.isFocused && renderContext.tiers.width == WidthTier.W2) -> 2
            else -> 1
        }

    val inlineMetaChip = rowStyle.stackedText && subtitle != null && trailingChip != null

    CompactRowContainer(
        surfaceModifier = surfaceModifier,
        isNarrowWidth = isNarrowWidth,
        showAccessoriesInWidth = showAccessoriesInWidth.takeIf { hoistAccessoriesInRow },
        rowStyle = rowStyle,
        expand = expand,
    ) {
        leadingIcon?.let { icon ->
            CompactLeadingIcon(
                icon = icon,
                contentColor = rowStyle.contentColor,
                visible = showAccessoriesInWidth,
                mergeIntoRowText = isRowTappable,
            )
        }
        CompactTextColumn(
            modifier = RemoteModifier.weight(1f.rf),
            tiers = renderContext.tiers,
            rowStyle = rowStyle,
            titleMaxLines = titleMaxLines,
            showTertiary = isFirstContent && renderContext.showTertiaryText,
            isNarrowWidth = isNarrowWidth,
            showAccessoriesInWidth = showAccessoriesInWidth,
            metaChip = trailingChip.takeIf { inlineMetaChip },
        )
        val trailingSlotChip = trailingChip.takeUnless { inlineMetaChip }
        val renderedTrailingIcon = trailingIcon?.takeIf {
            !it.contained || rowStyle.hasContainedTrailing
        }
        if (trailingSlotChip != null || renderedTrailingIcon != null) {
            CompactTrailingSlot(
                chip = trailingSlotChip,
                icon = renderedTrailingIcon,
                contentColor = rowStyle.contentColor,
                visible = showAccessoriesInWidth,
                mergeIconIntoRowText = isRowTappable,
            )
        }
    }
}

@Composable
private fun resolveCompactRowStyle(
    style: ListItemStyle,
    hasContainedTrailing: Boolean,
): CompactRowStyle {
    val isFocused = style == ListItemStyle.Focused
    val isUncontained = style == ListItemStyle.Uncontained
    val stackedText = isFocused || isUncontained || hasContainedTrailing
    val (containerColor, contentColor) = itemColors(style)
    val secondaryColor = lerp(containerColor, contentColor, SECONDARY_TEXT_ALPHA.rf)
    return CompactRowStyle(
        isFocused = isFocused,
        isUncontained = isUncontained,
        hasContainedTrailing = hasContainedTrailing,
        stackedText = stackedText,
        containerColor = containerColor,
        contentColor = contentColor,
        secondaryColor = secondaryColor,
    )
}

@RemoteComposable
@Composable
private fun CompactRowContainer(
    surfaceModifier: RemoteModifier,
    isNarrowWidth: RemoteBoolean,
    showAccessoriesInWidth: RemoteBoolean?,
    rowStyle: CompactRowStyle,
    expand: Boolean,
    content: @RemoteComposable @Composable RemoteRowScope.() -> Unit,
) {
    // Host dynamic horizontal/vertical padding BEFORE fillMaxSize()/fillMaxWidth() on an inner
    // RemoteRow so remote-core's LayoutComponent.computeModifierDefinedWidth/Height always visits
    // PaddingModifierOperation before breaking at Width/HeightModifierOperation, while the outer
    // RemoteBox keeps the full-bleed surface fill, 48dp touch floor, clip, semantics, and clicks.
    val innerPaddingModifier =
        if (rowStyle.isUncontained) {
            RemoteModifier.padding(ListDefaults.UncontainedPadding.rdp)
        } else {
            val narrowHorizontal =
                if (rowStyle.isFocused) {
                    ListDefaults.NarrowFeaturedHorizontalPadding.rdp
                } else {
                    ListDefaults.NarrowCompactHorizontalPadding.rdp
                }
            val wideStart =
                if (!rowStyle.hasContainedTrailing && rowStyle.isFocused) {
                    ListDefaults.FeaturedHorizontalPadding.rdp
                } else {
                    ListDefaults.ItemHorizontalPadding.rdp
                }
            val startPadding = isNarrowWidth.select(narrowHorizontal, wideStart)
            val endPadding =
                if (rowStyle.hasContainedTrailing) {
                    isNarrowWidth.select(
                        narrowHorizontal,
                        CONTAINED_TRAILING_END_PADDING_DP.rdp,
                    )
                } else {
                    startPadding
                }
            val narrowVertical =
                if (rowStyle.isFocused) {
                    FOCUSED_NARROW_VERTICAL_PADDING_DP
                } else {
                    COMPACT_NARROW_VERTICAL_PADDING_DP
                }
            val wideVertical =
                when {
                    rowStyle.hasContainedTrailing -> CONTAINED_TRAILING_VERTICAL_PADDING_DP
                    rowStyle.isFocused -> FOCUSED_VERTICAL_PADDING_DP
                    else -> COMPACT_VERTICAL_PADDING_DP
                }
            val verticalPadding =
                if (narrowVertical == wideVertical) {
                    wideVertical.rdp
                } else {
                    isNarrowWidth.select(narrowVertical.rdp, wideVertical.rdp)
                }
            RemoteModifier.padding(
                start = startPadding,
                top = verticalPadding,
                end = endPadding,
                bottom = verticalPadding,
            )
        }
    val innerModifier =
        (if (expand) innerPaddingModifier.fillMaxSize() else innerPaddingModifier.fillMaxWidth())
            .registerBoolean(showAccessoriesInWidth)
    RemoteBox(
        modifier = surfaceModifier,
        contentAlignment = RemoteAlignment.CenterStart,
    ) {
        RemoteRow(
            modifier = innerModifier,
            verticalAlignment = RemoteAlignment.CenterVertically,
            content = content,
        )
    }
}

@RemoteComposable
@Composable
private fun CompactLeadingIcon(
    icon: Icon,
    contentColor: RemoteColor,
    visible: RemoteBoolean,
    mergeIntoRowText: Boolean,
) {
    // ListItem.Compact enforces leadingIcon.contained == false.
    RemoteBox(
        modifier = RemoteModifier.padding(end = ITEM_TRAILING_GAP_DP.rdp).collapseWhenNot(visible)
    ) {
        RemoteVectorGlyph(
            icon = icon.icon,
            size = ListDefaults.ItemIconSize,
            tint = contentColor,
            modifier = mergedIconSemantics(icon.contentDescription, mergeIntoRowText),
            contentDescription = if (mergeIntoRowText) null else icon.contentDescription,
        )
    }
}

@RemoteComposable
@Composable
private fun ListItem.Compact.CompactTextColumn(
    modifier: RemoteModifier,
    tiers: SizeTiers,
    rowStyle: CompactRowStyle,
    titleMaxLines: Int,
    showTertiary: Boolean,
    isNarrowWidth: RemoteBoolean,
    showAccessoriesInWidth: RemoteBoolean,
    metaChip: Badge?,
) {
    val titleSize =
        ListDefaults.compactTitleTextSize(
            widthTier = tiers.width,
            stacked = rowStyle.stackedText,
            hasContainedTrailing = rowStyle.hasContainedTrailing,
            uncontained = rowStyle.isUncontained,
        )
    val subtitleSize = ListDefaults.compactSubtitleTextSize()
    RemoteColumn(modifier = modifier) {
        if (rowStyle.stackedText) {
            StackedCompactText(
                title = title,
                subtitle = subtitle,
                metaChip = metaChip,
                showAccessoriesInWidth = showAccessoriesInWidth,
                titleSize = titleSize,
                subtitleSize = subtitleSize,
                titleMaxLines = titleMaxLines,
                contentColor = rowStyle.contentColor,
                secondaryColor = rowStyle.secondaryColor,
            )
        } else {
            InlineCompactText(
                title = title,
                subtitle = subtitle,
                isNarrowWidth = isNarrowWidth,
                titleSize = titleSize,
                subtitleSize = subtitleSize,
                titleMaxLines = titleMaxLines,
                contentColor = rowStyle.contentColor,
                secondaryColor = rowStyle.secondaryColor,
            )
        }
        if (showTertiary) {
            tertiaryText?.let { text ->
                CompactTertiaryLine(
                    text = text,
                    icon = tertiaryIcon,
                    secondaryColor = rowStyle.secondaryColor,
                    showAccessoriesInWidth = showAccessoriesInWidth,
                )
            }
        }
    }
}

@RemoteComposable
@Composable
private fun StackedCompactText(
    title: TemplateText,
    subtitle: TemplateText?,
    metaChip: Badge?,
    showAccessoriesInWidth: RemoteBoolean,
    titleSize: TextUnit,
    subtitleSize: TextUnit,
    titleMaxLines: Int,
    contentColor: RemoteColor,
    secondaryColor: RemoteColor,
) {
    subtitle?.let {
        if (metaChip != null) {
            RemoteRow(
                modifier = RemoteModifier.fillMaxWidth().padding(bottom = ITEM_TEXT_SPACING_DP.rdp),
                verticalAlignment = RemoteAlignment.CenterVertically,
            ) {
                SlotText(
                    text = it.value,
                    fontSize = subtitleSize,
                    fontWeight = RemoteComposeFonts.Medium,
                    color = secondaryColor,
                    modifier = RemoteModifier.weight(1f.rf),
                    textDecoration = it.remoteTextDecoration(),
                )
                RemoteBox(
                    modifier =
                        RemoteModifier.padding(start = ListDefaults.MetaChipGap.rdp)
                            .collapseWhenNot(showAccessoriesInWidth)
                ) {
                    ListStatusChip(metaChip)
                }
            }
        } else {
            SlotText(
                text = it.value,
                fontSize = subtitleSize,
                fontWeight = RemoteComposeFonts.Medium,
                color = secondaryColor,
                modifier = RemoteModifier.padding(bottom = ITEM_TEXT_SPACING_DP.rdp),
                textDecoration = it.remoteTextDecoration(),
            )
        }
    }
    SlotText(
        text = title.value,
        fontSize = titleSize,
        fontWeight = RemoteComposeFonts.SemiBold,
        color = contentColor,
        maxLines = titleMaxLines,
        textDecoration = title.remoteTextDecoration(),
    )
}

@RemoteComposable
@Composable
private fun InlineCompactText(
    title: TemplateText,
    subtitle: TemplateText?,
    isNarrowWidth: RemoteBoolean,
    titleSize: TextUnit,
    subtitleSize: TextUnit,
    titleMaxLines: Int,
    contentColor: RemoteColor,
    secondaryColor: RemoteColor,
) {
    RemoteRow(
        modifier = RemoteModifier.fillMaxWidth(),
        verticalAlignment = RemoteAlignment.CenterVertically,
    ) {
        subtitle?.let {
            val windowWidth = RemoteConfiguration.windowWidth
            val isAtLeastW3 =
                windowWidth.isGreaterThanOrEqualTo(RemoteComposeTierBreakpoints.W3_MIN_WIDTH_DP.rdp)
            val isAtLeastW4 =
                windowWidth.isGreaterThanOrEqualTo(RemoteComposeTierBreakpoints.W4_MIN_WIDTH_DP.rdp)
            val maxSubtitleWidth =
                isNarrowWidth.select(
                    ListDefaults.compactSubtitleMaxWidth(WidthTier.W1).rdp,
                    isAtLeastW4.select(
                        ListDefaults.compactSubtitleMaxWidth(WidthTier.W4).rdp,
                        isAtLeastW3.select(
                            ListDefaults.compactSubtitleMaxWidth(WidthTier.W3).rdp,
                            ListDefaults.compactSubtitleMaxWidth(WidthTier.W2).rdp,
                        ),
                    ),
                )
            SlotText(
                text = it.value,
                fontSize = subtitleSize,
                fontWeight = RemoteComposeFonts.Medium,
                color = secondaryColor,
                modifier = RemoteModifier.widthIn(max = maxSubtitleWidth),
                textDecoration = it.remoteTextDecoration(),
            )
            RemoteBox(modifier = RemoteModifier.width(ListDefaults.InlineSubtitleGap.rdp))
        }
        SlotText(
            text = title.value,
            fontSize = titleSize,
            fontWeight = RemoteComposeFonts.SemiBold,
            color = contentColor,
            modifier = RemoteModifier.weight(1f.rf),
            maxLines = titleMaxLines,
            textDecoration = title.remoteTextDecoration(),
        )
    }
}

@RemoteComposable
@Composable
private fun CompactTertiaryLine(
    text: TemplateText,
    icon: Icon?,
    secondaryColor: RemoteColor,
    showAccessoriesInWidth: RemoteBoolean,
) {
    // Show tertiary text at W2+ and H3+ and collapse cleanly on shrink.
    val visible =
        showAccessoriesInWidth and
            RemoteConfiguration.windowHeight.isGreaterThanOrEqualTo(
                RemoteComposeTierBreakpoints.H3_MIN_HEIGHT_DP.rdp
            )
    RemoteBox(modifier = RemoteModifier.fillMaxWidth().collapseHeightWhenNot(visible)) {
        RemoteRow(
            modifier = RemoteModifier.fillMaxWidth().padding(top = ITEM_TEXT_SPACING_DP.rdp),
            verticalAlignment = RemoteAlignment.CenterVertically,
        ) {
            icon?.let {
                RemoteBox(modifier = RemoteModifier.padding(end = TERTIARY_ICON_GAP_DP.rdp)) {
                    RemoteVectorGlyph(
                        icon = it.icon,
                        size = ListDefaults.TertiaryIconSize,
                        tint = secondaryColor,
                    )
                }
            }
            SlotText(
                text = text.value,
                fontSize = ListDefaults.TertiaryTextSize,
                fontWeight = RemoteComposeFonts.Medium,
                color = secondaryColor,
                modifier = RemoteModifier.weight(1f.rf),
                maxLines = 1,
                textDecoration = text.remoteTextDecoration(),
            )
        }
    }
}

@RemoteComposable
@Composable
private fun CompactTrailingSlot(
    chip: Badge?,
    icon: Icon?,
    contentColor: RemoteColor,
    visible: RemoteBoolean,
    mergeIconIntoRowText: Boolean,
) {
    RemoteBox(
        modifier = RemoteModifier.padding(start = ITEM_TRAILING_GAP_DP.rdp).collapseWhenNot(visible)
    ) {
        if (chip != null) {
            ListStatusChip(chip)
        } else if (icon != null) {
            val iconTextSemantics =
                mergedIconSemantics(icon.contentDescription, mergeIconIntoRowText)
            if (icon.contained) {
                val renderedIcon =
                    if (mergeIconIntoRowText && icon.contentDescription != null) {
                        Icon(icon.icon, contentDescription = null, contained = true)
                    } else {
                        icon
                    }
                RemoteBox(modifier = iconTextSemantics) {
                    renderedIcon.Content(
                        size = ListDefaults.ContainedItemIconSize,
                        containerColor = RemoteComposePalette.widgetBackground,
                        glyphSize = ListDefaults.ContainedItemGlyphSize,
                    )
                }
            } else {
                RemoteVectorGlyph(
                    icon = icon.icon,
                    size = ListDefaults.ItemIconSize,
                    tint = contentColor,
                    modifier = iconTextSemantics,
                    contentDescription =
                        if (mergeIconIntoRowText) null else icon.contentDescription,
                )
            }
        }
    }
}

@RemoteComposable
@Composable
private fun ListStatusChip(chip: Badge) {
    RemoteBox(
        modifier =
            RemoteModifier.clip(RemoteRoundedCornerShape(ListDefaults.ChipCornerRadius.rdp))
                .background(RemoteComposePalette.tertiaryContainer)
                .padding(
                    horizontal = ListDefaults.ChipHorizontalPadding.rdp,
                    vertical = ListDefaults.ChipVerticalPadding.rdp,
                ),
        contentAlignment = RemoteAlignment.Center,
    ) {
        SlotText(
            text = chip.label,
            fontSize = ListDefaults.ChipTextSize,
            fontWeight = RemoteComposeFonts.SemiBold,
            color = RemoteComposePalette.onTertiaryContainer,
        )
    }
}

@RemoteComposable
@Composable
private fun ListItem.Checkbox.CheckboxContent(
    taps: RemoteComposeActions,
    tiers: SizeTiers,
    expand: Boolean,
) {
    val stateLabel = checkboxStateLabel(LocalResources.current, isChecked)
    val isRowTappable = taps.isTappable(action)
    val isNarrow = !expand && tiers.width == WidthTier.W1
    // Apply checkbox semantics AFTER widgetClickable so CoreSemantics overwrites
    // ClickModifierOperation's default Button role, and merge descendants so inert checkboxes
    // still expose a single Checkbox node containing their label and state.
    val outerModifier =
        when {
                expand -> RemoteModifier.fillMaxSize()
                isRowTappable ->
                    RemoteModifier.fillMaxWidth()
                        .heightIn(min = ListDefaults.MinTappableRowHeight.rdp)
                else -> RemoteModifier.fillMaxWidth()
            }
            .run { with(taps) { widgetClickable(action) } }
            .semantics(mergeDescendants = true) {
                role = RemoteRole.Checkbox
                stateDescription = stateLabel.rs
            }

    if (isNarrow) {
        val iconRes =
            if (isChecked) {
                R.drawable.glance_adaptive_appwidget_ic_checkbox_checked
            } else {
                R.drawable.glance_adaptive_appwidget_ic_checkbox_unchecked
            }
        val iconTint =
            if (isChecked) RemoteComposePalette.primary
            else RemoteComposePalette.onSecondaryContainer
        val textColor =
            if (isChecked) RemoteComposePalette.onSurfaceVariant
            else RemoteComposePalette.onSecondaryContainer
        val fontWeight = if (isChecked) RemoteComposeFonts.Regular else RemoteComposeFonts.SemiBold
        RemoteBox(modifier = outerModifier, contentAlignment = RemoteAlignment.Center) {
            RemoteColumn(
                modifier =
                    RemoteModifier.fillMaxWidth()
                        .clip(RemoteRoundedCornerShape(ListDefaults.SubItemCornerRadius.rdp))
                        .background(RemoteComposePalette.secondaryContainer)
                        .padding(CHECKBOX_NARROW_INNER_PADDING_DP.rdp),
                horizontalAlignment = RemoteAlignment.CenterHorizontally,
            ) {
                RemoteVectorGlyph(
                    icon = iconRes,
                    size = ListDefaults.CheckboxSize,
                    tint = iconTint,
                    modifier = RemoteModifier.padding(bottom = CHECKBOX_NARROW_ICON_GAP_DP.rdp),
                )
                SlotText(
                    text = title.value,
                    fontSize = ListDefaults.CheckboxTextSize,
                    fontWeight = fontWeight,
                    color = textColor,
                    modifier = RemoteModifier.fillMaxWidth(),
                    maxLines = 2,
                    textAlign = RemoteTextAlign.Center,
                    textDecoration = title.remoteTextDecoration(),
                )
            }
        }
        return
    }

    val pillCornerRadiusDp = resolveItemCornerRadiusDp()
    val pillModifier =
        (if (expand) {
                RemoteModifier.fillMaxSize()
            } else {
                RemoteModifier.fillMaxWidth().heightIn(min = ListDefaults.CheckboxPillMinHeight.rdp)
            })
            .clip(RemoteRoundedCornerShape(pillCornerRadiusDp.rdp))
            .background(RemoteComposePalette.secondaryContainer)
            .padding(
                start = CHECKBOX_PILL_START_PADDING_DP.rdp,
                top = CHECKBOX_PILL_VERTICAL_PADDING_DP.rdp,
                end = CHECKBOX_PILL_END_PADDING_DP.rdp,
                bottom = CHECKBOX_PILL_VERTICAL_PADDING_DP.rdp,
            )
    RemoteBox(modifier = outerModifier, contentAlignment = RemoteAlignment.CenterStart) {
        CheckboxRowContent(
            text = title,
            isChecked = isChecked,
            checkboxSize = ListDefaults.CheckboxSize,
            iconGap = CHECKBOX_TEXT_GAP_DP,
            textSize = ListDefaults.CheckboxTextSize,
            uncheckedIconTint = RemoteComposePalette.onSecondaryContainer,
            uncheckedTextColor = RemoteComposePalette.onSecondaryContainer,
            uncheckedFontWeight = RemoteComposeFonts.Medium,
            maxLines = if (expand) 2 else 1,
            modifier = pillModifier,
        )
    }
}

@RemoteComposable
@Composable
private fun ListItem.DetailCard.DetailCardContent(
    taps: RemoteComposeActions,
    tiers: SizeTiers,
    expand: Boolean,
) {
    val (containerColor, contentColor) = itemColors(style)
    val bodyColor = lerp(containerColor, contentColor, BODY_TEXT_ALPHA.rf)
    val isRowTappable = taps.isTappable(action)
    val sizeModifier =
        when {
            expand -> RemoteModifier.fillMaxSize()
            isRowTappable ->
                RemoteModifier.fillMaxWidth().heightIn(min = ListDefaults.MinTappableRowHeight.rdp)
            else -> RemoteModifier.fillMaxWidth()
        }
    val backgroundModifier =
        itemBackgroundModifier(
            sizeModifier = sizeModifier,
            style = style,
            containerColor = containerColor,
        )
    val horizontalPadding =
        if (style == ListItemStyle.Uncontained) {
            ListDefaults.UncontainedPadding.rdp
        } else {
            ListDefaults.ItemHorizontalPadding.rdp
        }
    val verticalPadding =
        if (style == ListItemStyle.Uncontained) {
            ListDefaults.UncontainedPadding.rdp
        } else {
            DETAIL_CARD_VERTICAL_PADDING_DP.rdp
        }
    RemoteColumn(
        modifier =
            backgroundModifier
                .buttonSemantics(tappable = isRowTappable)
                .run { with(taps) { widgetClickable(action) } }
                .padding(
                    horizontal = horizontalPadding,
                    vertical = verticalPadding,
                ),
        horizontalAlignment = RemoteAlignment.Start,
    ) {
        SlotText(
            text = title.value,
            fontSize = ListDefaults.DetailCardTitleTextSize,
            fontWeight = RemoteComposeFonts.SemiBold,
            color = contentColor,
            maxLines = if (expand) 2 else 1,
            textDecoration = title.remoteTextDecoration(),
        )
        body?.let { bodyText ->
            SlotText(
                text = bodyText.value,
                fontSize = ListDefaults.DetailCardBodyTextSize,
                fontWeight = RemoteComposeFonts.Regular,
                color = bodyColor,
                modifier = RemoteModifier.padding(top = DETAIL_CARD_INNER_GAP_DP.rdp),
                maxLines = if (expand || tiers.height <= HeightTier.H2) 2 else 3,
                textDecoration = bodyText.remoteTextDecoration(),
            )
        }
        if (checklistItems.isNotEmpty()) {
            InlineChecklistPreview(entries = checklistItems)
        }
    }
}

@RemoteComposable
@Composable
private fun InlineChecklistPreview(entries: List<ListItem.DetailCard.ChecklistEntry>) {
    val resources = LocalResources.current
    val count = entries.size.coerceAtMost(ListDefaults.MAX_INLINE_CHECKLIST_ENTRIES)
    RemoteColumn(
        modifier =
            RemoteModifier.fillMaxWidth().padding(top = DETAIL_CARD_CHECKLIST_TOP_GAP_DP.rdp),
        horizontalAlignment = RemoteAlignment.Start,
    ) {
        for (i in 0 until count) {
            val entry = entries[i]
            val entryDescription =
                resources.getString(
                    R.string.glance_adaptive_appwidget_checkbox_item_description,
                    entry.text.value,
                    checkboxStateLabel(resources, entry.isChecked),
                )
            // Inline checklist entries are read-only previews inside a DetailCard.
            // clearAndSetSemantics with semantic text (rather than contentDescription or
            // stateDescription) keeps each entry paired with its state in document order when a
            // clickable card merges descendants, without shadowing card title text or claiming an
            // interactive Checkbox role.
            RemoteBox(
                modifier =
                    RemoteModifier.fillMaxWidth()
                        .padding(top = if (i > 0) INLINE_CHECK_ROW_GAP_DP.rdp else 0.rdp)
            ) {
                CheckboxRowContent(
                    text = entry.text,
                    isChecked = entry.isChecked,
                    checkboxSize = ListDefaults.InlineCheckboxSize,
                    iconGap = INLINE_CHECK_GAP_DP,
                    textSize = ListDefaults.DetailCardBodyTextSize,
                    uncheckedIconTint = RemoteComposePalette.onSecondaryContainer,
                    uncheckedTextColor = RemoteComposePalette.onSecondaryContainer,
                    uncheckedFontWeight = RemoteComposeFonts.Medium,
                    modifier =
                        RemoteModifier.fillMaxWidth()
                            .clip(RemoteRoundedCornerShape(ListDefaults.SubItemCornerRadius.rdp))
                            .background(RemoteComposePalette.widgetBackground)
                            .clearAndSetSemantics { text = entryDescription.rs }
                            .padding(
                                start = INLINE_CHECK_START_PADDING_DP.rdp,
                                top = INLINE_CHECK_VERTICAL_PADDING_DP.rdp,
                                end = INLINE_CHECK_END_PADDING_DP.rdp,
                                bottom = INLINE_CHECK_VERTICAL_PADDING_DP.rdp,
                            ),
                )
            }
        }
    }
}

@RemoteComposable
@Composable
private fun CheckboxRowContent(
    text: TemplateText,
    isChecked: Boolean,
    checkboxSize: Dp,
    iconGap: Float,
    textSize: TextUnit,
    uncheckedIconTint: RemoteColor,
    uncheckedTextColor: RemoteColor,
    uncheckedFontWeight: RemoteFontWeight,
    modifier: RemoteModifier,
    maxLines: Int = 1,
) {
    val iconRes =
        if (isChecked) {
            R.drawable.glance_adaptive_appwidget_ic_checkbox_checked
        } else {
            R.drawable.glance_adaptive_appwidget_ic_checkbox_unchecked
        }
    val iconTint = if (isChecked) RemoteComposePalette.primary else uncheckedIconTint
    val textColor = if (isChecked) RemoteComposePalette.onSurfaceVariant else uncheckedTextColor
    val fontWeight = if (isChecked) RemoteComposeFonts.Regular else uncheckedFontWeight
    RemoteRow(modifier = modifier, verticalAlignment = RemoteAlignment.CenterVertically) {
        RemoteVectorGlyph(
            icon = iconRes,
            size = checkboxSize,
            tint = iconTint,
            modifier = RemoteModifier.padding(end = iconGap.rdp),
        )
        SlotText(
            text = text.value,
            fontSize = textSize,
            fontWeight = fontWeight,
            color = textColor,
            modifier = RemoteModifier.weight(1f.rf),
            maxLines = maxLines,
            textDecoration = text.remoteTextDecoration(),
        )
    }
}

/**
 * Inside a clickable (`Mode.MERGE`) row, emitting `contentDescription` on a child icon sets
 * `AccessibilityNodeInfo.contentDescription` on the merged row and shadows all row text in
 * TalkBack. Merge the icon's label as semantic text instead when [mergeIntoRowText] is `true`.
 */
private fun mergedIconSemantics(
    description: String?,
    mergeIntoRowText: Boolean,
): RemoteModifier =
    description
        ?.takeIf { mergeIntoRowText }
        ?.let { label -> RemoteModifier.semantics { text = label.rs } } ?: RemoteModifier

private fun checkboxStateLabel(resources: Resources, isChecked: Boolean): String =
    resources.getString(
        if (isChecked) {
            R.string.glance_adaptive_appwidget_checkbox_checked
        } else {
            R.string.glance_adaptive_appwidget_checkbox_unchecked
        }
    )

private fun firstCompactIndex(items: List<ListItem>): Int {
    for (i in items.indices) {
        if (items[i] is ListItem.Compact) return i
    }
    return -1
}

private fun firstContentIndex(items: List<ListItem>): Int {
    for (i in items.indices) {
        if (items[i] !is ListItem.Divider) return i
    }
    return 0
}

private fun firstCompactHeightIndex(items: List<ListItem>): Int {
    val firstIdx = firstContentIndex(items)
    val first = items.getOrNull(firstIdx)
    if (first is ListItem.Compact && first.style == ListItemStyle.Uncontained) {
        for (i in (firstIdx + 1) until items.size) {
            if (items[i] !is ListItem.Divider) return i
        }
    }
    return firstIdx
}

@Composable
private fun itemColors(style: ListItemStyle): Pair<RemoteColor, RemoteColor> =
    when (style) {
        ListItemStyle.Uncontained ->
            RemoteComposePalette.widgetBackground to RemoteComposePalette.onPrimaryContainer
        ListItemStyle.Focused ->
            RemoteComposePalette.primaryContainer to RemoteComposePalette.onPrimaryContainer
        ListItemStyle.Neutral ->
            RemoteComposePalette.surfaceContainerHighest to RemoteComposePalette.onSurfaceVariant
        ListItemStyle.Outlined ->
            RemoteComposePalette.widgetBackground to RemoteComposePalette.onSecondaryContainer
        else -> RemoteComposePalette.secondaryContainer to RemoteComposePalette.onSecondaryContainer
    }

/**
 * Resolves the list item card corner radius from
 * `R.dimen.glance_adaptive_appwidget_remoteviews_inner_corner_radius`
 * (`@android:dimen/system_app_widget_inner_radius` on API 31+, `16.dp` fallback below API 31).
 */
@Composable
private fun resolveItemCornerRadiusDp(): Float {
    val resources = LocalResources.current
    val px =
        resources.getDimension(R.dimen.glance_adaptive_appwidget_remoteviews_inner_corner_radius)
    return if (px > 0f) px / resources.displayMetrics.density
    else ListDefaults.ItemCornerRadius.value
}

@Composable
private fun itemBackgroundModifier(
    sizeModifier: RemoteModifier,
    style: ListItemStyle,
    containerColor: RemoteColor,
): RemoteModifier {
    if (style == ListItemStyle.Uncontained) return sizeModifier
    val cornerRadiusDp = resolveItemCornerRadiusDp()
    return when (style) {
        ListItemStyle.Outlined ->
            sizeModifier
                .clip(RemoteRoundedCornerShape(cornerRadiusDp.rdp))
                .outlinedRoundedBackground(
                    cornerRadiusDp = cornerRadiusDp,
                    strokeWidthDp = ITEM_OUTLINE_STROKE_WIDTH_DP,
                    strokeColor = RemoteComposePalette.secondaryContainer,
                )
        else ->
            sizeModifier
                .clip(RemoteRoundedCornerShape(cornerRadiusDp.rdp))
                .background(containerColor)
    }
}

// Draw an inset rounded border via drawWithContent (matching RemoteComposeBadge) instead of
// RemoteModifier.border, because WIDGETS_V7's BorderModifierOperation uses centered legacyDrawing
// so clip() slices half of a 1dp stroke.
@Composable
private fun RemoteModifier.outlinedRoundedBackground(
    cornerRadiusDp: Float,
    strokeWidthDp: Float,
    strokeColor: RemoteColor,
): RemoteModifier {
    val widgetBackground = RemoteComposePalette.widgetBackground
    return registerDynamicColor(strokeColor)
        .registerDynamicColor(widgetBackground)
        .drawWithContent {
            val inset = strokeWidthDp.rdp.toPx()
            val outerRadius = cornerRadiusDp.rdp.toPx()
            drawRoundRect(
                paint = RemotePaint { color = strokeColor },
                topLeft = RemoteOffset.Zero,
                size = size,
                cornerRadius = RemoteCornerRadius(outerRadius),
            )
            val innerWidth = max(width - inset * 2f.rf, 0f.rf)
            val innerHeight = max(height - inset * 2f.rf, 0f.rf)
            val innerRadius = max(outerRadius - inset, 0f.rf)
            drawRoundRect(
                paint = RemotePaint { color = widgetBackground },
                topLeft = RemoteOffset(inset, inset),
                size = RemoteSize(innerWidth, innerHeight),
                cornerRadius = RemoteCornerRadius(innerRadius),
            )
            drawContent()
        }
}
