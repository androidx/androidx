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

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.ColorRes
import androidx.annotation.IdRes
import androidx.annotation.RequiresApi
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteViewsActions
import androidx.glance.adaptive.appwidget.components.addChild
import androidx.glance.adaptive.appwidget.components.checkboxItemDescription
import androidx.glance.adaptive.appwidget.components.density
import androidx.glance.adaptive.appwidget.components.icon.buildRemoteViews
import androidx.glance.adaptive.appwidget.components.setCheckboxAccessibility
import androidx.glance.adaptive.appwidget.components.setDynamicTextColor
import androidx.glance.adaptive.appwidget.components.setImageTint
import androidx.glance.adaptive.appwidget.components.setOptionalText
import androidx.glance.adaptive.appwidget.components.setSlot
import androidx.glance.adaptive.appwidget.components.setText
import androidx.glance.adaptive.appwidget.components.styledText
import androidx.glance.adaptive.appwidget.components.tappableStableId
import androidx.glance.adaptive.appwidget.components.toPx
import androidx.glance.adaptive.appwidget.components.visibility
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.selection.HeightTier
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.selection.WidthTier
import androidx.glance.adaptive.core.slots.Badge
import androidx.glance.adaptive.core.slots.ItemList
import androidx.glance.adaptive.core.slots.ItemListLayoutMode
import androidx.glance.adaptive.core.slots.ListItem
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.list.ListItemStyle

private val INLINE_CHECK_ROW_IDS =
    intArrayOf(
        R.id.glance_adaptive_appwidget_remoteviews_list_check_row_0,
        R.id.glance_adaptive_appwidget_remoteviews_list_check_row_1,
        R.id.glance_adaptive_appwidget_remoteviews_list_check_row_2,
        R.id.glance_adaptive_appwidget_remoteviews_list_check_row_3,
    )

private val INLINE_CHECK_ICON_IDS =
    intArrayOf(
        R.id.glance_adaptive_appwidget_remoteviews_list_check_icon_0,
        R.id.glance_adaptive_appwidget_remoteviews_list_check_icon_1,
        R.id.glance_adaptive_appwidget_remoteviews_list_check_icon_2,
        R.id.glance_adaptive_appwidget_remoteviews_list_check_icon_3,
    )

private val INLINE_CHECK_TITLE_IDS =
    intArrayOf(
        R.id.glance_adaptive_appwidget_remoteviews_list_check_title_0,
        R.id.glance_adaptive_appwidget_remoteviews_list_check_title_1,
        R.id.glance_adaptive_appwidget_remoteviews_list_check_title_2,
        R.id.glance_adaptive_appwidget_remoteviews_list_check_title_3,
    )

/**
 * Binds a scrollable [ItemList] onto `ListView` [listId].
 *
 * Uses [RemoteViews.RemoteCollectionItems] on API 32+ (`S_V2`) and [AdaptiveListRemoteViewsService]
 * on API 24–31. Android's `RemoteViews` forbids direct `fromPendingIntent` click bindings on
 * collection adapter items across all API levels, so both paths attach per-item fill-in intents and
 * route `setPendingIntentTemplate` through [AdaptiveListClickActivity] when any item starts an
 * activity (`LaunchAction` / `DeeplinkAction`) or [AdaptiveListClickReceiver] for callback-only
 * lists.
 */
internal fun RemoteViews.bindScrollableList(
    @IdRes listId: Int,
    itemList: ItemList,
    taps: RemoteViewsActions,
    tiers: SizeTiers,
) {
    val context = taps.context
    val firstContentIdx = firstContentIndex(itemList.items)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) {
        RemoteViewsListApi32Impl.setRemoteAdapter(
            container = this,
            listId = listId,
            itemList = itemList,
            firstContentIdx = firstContentIdx,
            taps = taps,
            tiers = tiers,
        )
    } else {
        val key = preApi32CacheKey(context, taps.widgetName, itemList, tiers)
        val itemViews =
            List(itemList.items.size) { i ->
                itemList.items[i].toRemoteViews(
                    taps = taps,
                    tiers = tiers,
                    isFirstContent = i == firstContentIdx,
                    showTertiaryText = itemList.showTertiaryText,
                    useFillInIntent = true,
                )
            }
        AdaptiveListRemoteViewsService.putItems(key, itemViews)
        @Suppress("DEPRECATION")
        setRemoteAdapter(listId, AdaptiveListRemoteViewsService.serviceIntent(context, key))
    }
    setPendingIntentTemplate(listId, clickTemplateFor(context, itemList))
}

internal fun clickTemplateFor(context: Context, itemList: ItemList): PendingIntent {
    val items = itemList.items
    for (i in items.indices) {
        val action = items[i].action
        if (
            action is GlanceAdaptiveAction.LaunchAction ||
                action is GlanceAdaptiveAction.DeeplinkAction
        ) {
            return AdaptiveListClickActivity.pendingIntentTemplate(context)
        }
    }
    return AdaptiveListClickReceiver.pendingIntentTemplate(context)
}

/** Draws a non-scrollable [ItemList] as a vertical `LinearLayout` of item cards. */
internal fun ItemList.buildRemoteViews(taps: RemoteViewsActions, tiers: SizeTiers): RemoteViews {
    val context = taps.context
    val listId = R.id.glance_adaptive_appwidget_remoteviews_list
    val container =
        RemoteViews(context.packageName, R.layout.glance_adaptive_appwidget_remoteviews_list)
    container.removeAllViews(listId)
    val firstContentIdx = firstContentIndex(items)
    val expandSingle = layoutMode == ItemListLayoutMode.ExpandSingle

    for (i in items.indices) {
        if (i > 0) {
            container.addChild(
                listId,
                RemoteViews(
                    context.packageName,
                    R.layout.glance_adaptive_appwidget_remoteviews_list_spacer,
                ),
                stableId = 2 * i - 1,
            )
        }
        val item = items[i]
        val isFirstContent = i == firstContentIdx
        val itemViews =
            item.toRemoteViews(
                taps = taps,
                tiers = tiers,
                isFirstContent = isFirstContent,
                showTertiaryText = showTertiaryText,
                expand = expandSingle,
            )
        container.addChild(
            listId,
            itemViews,
            tappableStableId(2 * i, item !is ListItem.Divider && taps.isTappable(item.action)),
        )
    }
    return container
}

internal fun ListItem.toRemoteViews(
    taps: RemoteViewsActions,
    tiers: SizeTiers,
    isFirstContent: Boolean,
    showTertiaryText: Boolean,
    useFillInIntent: Boolean = false,
    expand: Boolean = false,
): RemoteViews =
    when (this) {
        is ListItem.Divider -> buildDividerRemoteViews(taps)
        is ListItem.Compact ->
            buildCompactRemoteViews(
                taps = taps,
                tiers = tiers,
                isFirstContent = isFirstContent,
                showTertiaryText = showTertiaryText,
                useFillInIntent = useFillInIntent,
                expand = expand,
            )
        is ListItem.Checkbox ->
            buildCheckboxRemoteViews(
                taps = taps,
                tiers = tiers,
                useFillInIntent = useFillInIntent,
                expand = expand,
            )
        is ListItem.DetailCard ->
            buildDetailCardRemoteViews(
                taps = taps,
                tiers = tiers,
                useFillInIntent = useFillInIntent,
                expand = expand,
            )
        // ListItem is not sealed, so new item types can be added without breaking callers; this
        // is only reachable if one is added without being handled here.
        else -> error("Unsupported ListItem type: ${this::class.java.name}")
    }

private fun ListItem.Divider.buildDividerRemoteViews(taps: RemoteViewsActions): RemoteViews {
    val views =
        RemoteViews(
            taps.context.packageName,
            R.layout.glance_adaptive_appwidget_remoteviews_list_divider,
        )
    views.setText(
        R.id.glance_adaptive_appwidget_remoteviews_list_item_title,
        title.styledText(),
        ListDefaults.DividerTextSize.value,
    )
    return views
}

private fun ListItem.Compact.buildCompactRemoteViews(
    taps: RemoteViewsActions,
    tiers: SizeTiers,
    isFirstContent: Boolean,
    showTertiaryText: Boolean,
    useFillInIntent: Boolean,
    expand: Boolean,
): RemoteViews {
    val context = taps.context
    val density = context.density
    val pendingIntent = taps.pendingIntentFor(action)
    val tappableFillIn = useFillInIntent && pendingIntent != null
    val narrow = tiers.width == WidthTier.W1
    val isFocused = style == ListItemStyle.Focused
    val isUncontained = style == ListItemStyle.Uncontained
    val hasContainedTrailing = !narrow && trailingIcon?.contained == true
    val stackedText = isFocused || isUncontained || hasContainedTrailing
    val stretchHeight = expand && !useFillInIntent
    val layoutRes =
        when {
            stackedText && stretchHeight ->
                R.layout.glance_adaptive_appwidget_remoteviews_list_item_focused_expanded
            stackedText && tappableFillIn ->
                R.layout.glance_adaptive_appwidget_remoteviews_list_item_focused_tappable
            stackedText -> R.layout.glance_adaptive_appwidget_remoteviews_list_item_focused
            stretchHeight -> R.layout.glance_adaptive_appwidget_remoteviews_list_item_expanded
            tappableFillIn -> R.layout.glance_adaptive_appwidget_remoteviews_list_item_tappable
            else -> R.layout.glance_adaptive_appwidget_remoteviews_list_item
        }
    // Recycled ListView items (useFillInIntent) reuse convertViews via reapply() on API 24-30, so
    // they must always overwrite text/tint colors (defaultColorRes = 0) to prevent color leaks.
    val defaultTextColorRes =
        when {
            useFillInIntent -> 0
            stackedText -> R.color.glance_adaptive_appwidget_remoteviews_on_primary_container
            else -> R.color.glance_adaptive_appwidget_remoteviews_on_secondary_container
        }
    val views = RemoteViews(context.packageName, layoutRes)
    val (bgRes, textColorRes) = itemBackgroundAndTextColor(style)
    views.setInt(
        R.id.glance_adaptive_appwidget_remoteviews_list_item,
        "setBackgroundResource",
        bgRes,
    )
    views.setDynamicTextColor(
        context,
        R.id.glance_adaptive_appwidget_remoteviews_list_item_title,
        textColorRes,
        defaultTextColorRes,
    )
    views.setDynamicTextColor(
        context,
        R.id.glance_adaptive_appwidget_remoteviews_list_item_subtitle,
        textColorRes,
        defaultTextColorRes,
    )
    views.setDynamicTextColor(
        context,
        R.id.glance_adaptive_appwidget_remoteviews_list_item_tertiary,
        textColorRes,
        defaultTextColorRes,
    )

    val startPadPx: Int
    val endPadPx: Int
    val vertPadPx: Int
    when {
        isUncontained -> {
            val padPx = ListDefaults.UncontainedPadding.toPx(density)
            startPadPx = padPx
            endPadPx = padPx
            vertPadPx = padPx
        }
        hasContainedTrailing -> {
            startPadPx = ListDefaults.ItemHorizontalPadding.toPx(density)
            endPadPx = 10.dp.toPx(density)
            vertPadPx = 6.dp.toPx(density)
        }
        narrow && stackedText -> {
            val horizPx = ListDefaults.NarrowFeaturedHorizontalPadding.toPx(density)
            startPadPx = horizPx
            endPadPx = horizPx
            vertPadPx = 6.dp.toPx(density)
        }
        narrow -> {
            val horizPx = ListDefaults.NarrowCompactHorizontalPadding.toPx(density)
            startPadPx = horizPx
            endPadPx = horizPx
            vertPadPx = 4.dp.toPx(density)
        }
        isFocused -> {
            val horizPx = ListDefaults.FeaturedHorizontalPadding.toPx(density)
            startPadPx = horizPx
            endPadPx = horizPx
            vertPadPx = 8.dp.toPx(density)
        }
        else -> {
            val horizPx = ListDefaults.ItemHorizontalPadding.toPx(density)
            startPadPx = horizPx
            endPadPx = horizPx
            vertPadPx = 5.dp.toPx(density)
        }
    }
    val isRtl = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
    val leftPadPx = if (isRtl) endPadPx else startPadPx
    val rightPadPx = if (isRtl) startPadPx else endPadPx
    views.setViewPadding(
        R.id.glance_adaptive_appwidget_remoteviews_list_item,
        leftPadPx,
        vertPadPx,
        rightPadPx,
        vertPadPx,
    )
    // Always set minimumHeight so ListView recycling and API 31+ reapply reset stale floors.
    val minHeightPx =
        when {
            stretchHeight -> 0
            pendingIntent != null -> ListDefaults.MinTappableRowHeight.toPx(density)
            !isUncontained -> ListDefaults.MinCompactRowHeight.toPx(density)
            else -> 0
        }
    views.setInt(
        R.id.glance_adaptive_appwidget_remoteviews_list_item,
        "setMinimumHeight",
        minHeightPx,
    )

    val titleSizeSp =
        ListDefaults.compactTitleTextSize(
                widthTier = tiers.width,
                stacked = stackedText,
                hasContainedTrailing = hasContainedTrailing,
                uncontained = isUncontained,
            )
            .value
    val subtitleSizeSp = ListDefaults.compactSubtitleTextSize().value
    val inlineMetaChip = if (stackedText && subtitle != null && !narrow) trailingChip else null
    views.setText(
        R.id.glance_adaptive_appwidget_remoteviews_list_item_title,
        title.styledText(),
        titleSizeSp,
    )
    views.setOptionalText(
        R.id.glance_adaptive_appwidget_remoteviews_list_item_subtitle,
        subtitle?.styledText(),
        subtitleSizeSp,
    )
    if (stackedText) {
        views.setViewVisibility(
            R.id.glance_adaptive_appwidget_remoteviews_list_item_meta_row,
            visibility(subtitle != null),
        )
        views.setViewVisibility(
            R.id.glance_adaptive_appwidget_remoteviews_list_item_meta_chip,
            visibility(inlineMetaChip != null),
        )
        if (inlineMetaChip != null) {
            views.setText(
                R.id.glance_adaptive_appwidget_remoteviews_list_item_meta_chip,
                inlineMetaChip.label,
                ListDefaults.ChipTextSize.value,
            )
        }
    } else if (subtitle != null) {
        views.setInt(
            R.id.glance_adaptive_appwidget_remoteviews_list_item_subtitle,
            "setMaxWidth",
            ListDefaults.compactSubtitleMaxWidth(tiers.width).toPx(density),
        )
    }

    val tertiary = if (isFirstContent && showTertiaryText) tertiaryText else null
    views.setViewVisibility(
        R.id.glance_adaptive_appwidget_remoteviews_list_item_tertiary_row,
        visibility(tertiary != null),
    )
    if (tertiary != null) {
        views.setText(
            R.id.glance_adaptive_appwidget_remoteviews_list_item_tertiary,
            tertiary.styledText(),
            ListDefaults.TertiaryTextSize.value,
        )
        views.setInt(
            R.id.glance_adaptive_appwidget_remoteviews_list_item_tertiary,
            "setMaxLines",
            if (narrow) 3 else 1,
        )
        val icon = if (narrow) null else tertiaryIcon
        views.setViewVisibility(
            R.id.glance_adaptive_appwidget_remoteviews_list_item_tertiary_icon,
            visibility(icon != null),
        )
        if (icon != null) {
            views.setImageViewResource(
                R.id.glance_adaptive_appwidget_remoteviews_list_item_tertiary_icon,
                icon.icon,
            )
            views.setImageTint(
                context,
                R.id.glance_adaptive_appwidget_remoteviews_list_item_tertiary_icon,
                textColorRes,
                defaultTextColorRes,
            )
        }
    }

    views.setInt(
        R.id.glance_adaptive_appwidget_remoteviews_list_item_title,
        "setMaxLines",
        when {
            expand && subtitle != null -> 1
            isFocused && narrow -> 3
            isUncontained || expand || (isFocused && tiers.width == WidthTier.W2) -> 2
            else -> 1
        },
    )

    val leadingView =
        if (narrow) {
            null
        } else {
            leadingIcon?.buildRemoteViews(
                context,
                ListDefaults.ItemIconSize,
                uncontainedTintRes = textColorRes,
            )
        }
    views.setSlot(R.id.glance_adaptive_appwidget_remoteviews_list_item_leading, leadingView)

    val trailingView =
        if (narrow) {
            null
        } else {
            trailingChip
                ?.takeUnless { inlineMetaChip != null }
                ?.let { buildListChipRemoteViews(context, it) }
                ?: trailingIcon?.let { icon ->
                    icon.buildRemoteViews(
                        context,
                        size =
                            if (icon.contained) {
                                ListDefaults.ContainedItemIconSize
                            } else {
                                ListDefaults.ItemIconSize
                            },
                        uncontainedTintRes = textColorRes,
                        containerBackgroundRes =
                            if (icon.contained) {
                                R.drawable
                                    .glance_adaptive_appwidget_remoteviews_list_item_icon_circle
                            } else {
                                0
                            },
                        glyphSize = ListDefaults.ContainedItemGlyphSize,
                    )
                }
        }
    views.setSlot(R.id.glance_adaptive_appwidget_remoteviews_list_item_trailing, trailingView)
    views.bindRowClick(pendingIntent, useFillInIntent)
    return views
}

private fun buildListChipRemoteViews(context: Context, chip: Badge): RemoteViews {
    val views =
        RemoteViews(context.packageName, R.layout.glance_adaptive_appwidget_remoteviews_list_chip)
    views.setText(
        R.id.glance_adaptive_appwidget_remoteviews_list_chip,
        chip.label,
        ListDefaults.ChipTextSize.value,
    )
    return views
}

private fun ListItem.Checkbox.buildCheckboxRemoteViews(
    taps: RemoteViewsActions,
    tiers: SizeTiers,
    useFillInIntent: Boolean,
    expand: Boolean,
): RemoteViews {
    val context = taps.context
    val pendingIntent = taps.pendingIntentFor(action)
    val narrow = tiers.width == WidthTier.W1
    val tappableFillIn = useFillInIntent && pendingIntent != null
    val stretchHeight = expand && !useFillInIntent
    val layoutRes =
        when {
            stretchHeight -> R.layout.glance_adaptive_appwidget_remoteviews_list_checkbox_expanded
            narrow && tappableFillIn ->
                R.layout.glance_adaptive_appwidget_remoteviews_list_checkbox_narrow_tappable
            narrow -> R.layout.glance_adaptive_appwidget_remoteviews_list_checkbox_narrow
            tappableFillIn -> R.layout.glance_adaptive_appwidget_remoteviews_list_checkbox_tappable
            else -> R.layout.glance_adaptive_appwidget_remoteviews_list_checkbox
        }
    val views = RemoteViews(context.packageName, layoutRes)
    val minHeightPx =
        if (pendingIntent != null && !stretchHeight) {
            ListDefaults.MinTappableRowHeight.toPx(context.density)
        } else {
            0
        }
    views.setInt(
        R.id.glance_adaptive_appwidget_remoteviews_list_item,
        "setMinimumHeight",
        minHeightPx,
    )
    views.bindCheckboxRow(
        context = context,
        iconId = R.id.glance_adaptive_appwidget_remoteviews_list_checkbox_icon,
        titleId = R.id.glance_adaptive_appwidget_remoteviews_list_item_title,
        text = title,
        isChecked = isChecked,
        textSizeSp = ListDefaults.CheckboxTextSize.value,
        uncheckedColorRes = R.color.glance_adaptive_appwidget_remoteviews_on_secondary_container,
        defaultColorRes =
            if (useFillInIntent) {
                0
            } else {
                R.color.glance_adaptive_appwidget_remoteviews_on_secondary_container
            },
    )
    views.setCheckboxAccessibility(
        context,
        R.id.glance_adaptive_appwidget_remoteviews_list_item,
        title.value,
        isChecked,
    )
    views.bindRowClick(pendingIntent, useFillInIntent)
    return views
}

private fun ListItem.DetailCard.buildDetailCardRemoteViews(
    taps: RemoteViewsActions,
    tiers: SizeTiers,
    useFillInIntent: Boolean,
    expand: Boolean,
): RemoteViews {
    val context = taps.context
    val pendingIntent = taps.pendingIntentFor(action)
    val tappableFillIn = useFillInIntent && pendingIntent != null
    val stretchHeight = expand && !useFillInIntent
    val layoutRes =
        when {
            stretchHeight ->
                R.layout.glance_adaptive_appwidget_remoteviews_list_detail_card_expanded
            tappableFillIn ->
                R.layout.glance_adaptive_appwidget_remoteviews_list_detail_card_tappable
            else -> R.layout.glance_adaptive_appwidget_remoteviews_list_detail_card
        }
    val views = RemoteViews(context.packageName, layoutRes)
    val (bgRes, textColorRes) = itemBackgroundAndTextColor(style)
    val defaultTextColorRes =
        if (useFillInIntent) {
            0
        } else {
            R.color.glance_adaptive_appwidget_remoteviews_on_secondary_container
        }
    views.setInt(
        R.id.glance_adaptive_appwidget_remoteviews_list_item,
        "setBackgroundResource",
        bgRes,
    )
    val density = context.density
    val horizPadPx =
        if (style == ListItemStyle.Uncontained) {
            ListDefaults.UncontainedPadding.toPx(density)
        } else {
            ListDefaults.ItemHorizontalPadding.toPx(density)
        }
    val vertPadPx =
        if (style == ListItemStyle.Uncontained) {
            ListDefaults.UncontainedPadding.toPx(density)
        } else {
            6.dp.toPx(density)
        }
    views.setViewPadding(
        R.id.glance_adaptive_appwidget_remoteviews_list_item,
        horizPadPx,
        vertPadPx,
        horizPadPx,
        vertPadPx,
    )
    val minHeightPx =
        if (pendingIntent != null && !stretchHeight) {
            ListDefaults.MinTappableRowHeight.toPx(density)
        } else {
            0
        }
    views.setInt(
        R.id.glance_adaptive_appwidget_remoteviews_list_item,
        "setMinimumHeight",
        minHeightPx,
    )
    views.setDynamicTextColor(
        context,
        R.id.glance_adaptive_appwidget_remoteviews_list_item_title,
        textColorRes,
        defaultTextColorRes,
    )
    views.setDynamicTextColor(
        context,
        R.id.glance_adaptive_appwidget_remoteviews_list_detail_card_body,
        textColorRes,
        defaultTextColorRes,
    )
    views.setText(
        R.id.glance_adaptive_appwidget_remoteviews_list_item_title,
        title.styledText(),
        ListDefaults.DetailCardTitleTextSize.value,
    )
    views.setInt(
        R.id.glance_adaptive_appwidget_remoteviews_list_item_title,
        "setMaxLines",
        if (expand) 2 else 1,
    )

    views.setOptionalText(
        R.id.glance_adaptive_appwidget_remoteviews_list_detail_card_body,
        body?.styledText(),
        ListDefaults.DetailCardBodyTextSize.value,
    )
    if (body != null) {
        views.setInt(
            R.id.glance_adaptive_appwidget_remoteviews_list_detail_card_body,
            "setMaxLines",
            if (expand || tiers.height <= HeightTier.H2) 2 else 3,
        )
    }

    val hasChecklist = checklistItems.isNotEmpty()
    views.setViewVisibility(
        R.id.glance_adaptive_appwidget_remoteviews_list_detail_card_checklist,
        visibility(hasChecklist),
    )
    val count = checklistItems.size.coerceAtMost(ListDefaults.MAX_INLINE_CHECKLIST_ENTRIES)
    val checkTextSizeSp = ListDefaults.DetailCardBodyTextSize.value
    for (i in INLINE_CHECK_ROW_IDS.indices) {
        val visible = i < count
        views.setViewVisibility(INLINE_CHECK_ROW_IDS[i], visibility(visible))
        if (visible) {
            val entry = checklistItems[i]
            views.bindCheckboxRow(
                context = context,
                iconId = INLINE_CHECK_ICON_IDS[i],
                titleId = INLINE_CHECK_TITLE_IDS[i],
                text = entry.text,
                isChecked = entry.isChecked,
                textSizeSp = checkTextSizeSp,
                uncheckedColorRes =
                    R.color.glance_adaptive_appwidget_remoteviews_on_secondary_container,
                defaultColorRes = defaultTextColorRes,
            )
            // Inline checklist entries are read-only previews inside a DetailCard that is often
            // clickable as a single TalkBack node. Setting contentDescription on the entry
            // TextView preserves per-entry checked state during clickable-parent aggregation and
            // avoids claiming an interactive Checkbox role across all API levels.
            views.setContentDescription(
                INLINE_CHECK_TITLE_IDS[i],
                checkboxItemDescription(context, entry.text.value, entry.isChecked),
            )
        }
    }

    views.bindRowClick(pendingIntent, useFillInIntent)
    return views
}

private fun RemoteViews.bindCheckboxRow(
    context: Context,
    @IdRes iconId: Int,
    @IdRes titleId: Int,
    text: TemplateText,
    isChecked: Boolean,
    textSizeSp: Float,
    @ColorRes uncheckedColorRes: Int,
    @ColorRes defaultColorRes: Int,
) {
    val iconRes =
        if (isChecked) {
            R.drawable.glance_adaptive_appwidget_ic_checkbox_checked
        } else {
            R.drawable.glance_adaptive_appwidget_ic_checkbox_unchecked
        }
    val iconTintRes =
        if (isChecked) {
            R.color.glance_adaptive_appwidget_remoteviews_primary
        } else {
            uncheckedColorRes
        }
    val textColorRes =
        if (isChecked) {
            R.color.glance_adaptive_appwidget_remoteviews_on_surface_variant
        } else {
            uncheckedColorRes
        }
    setImageViewResource(iconId, iconRes)
    setImageTint(context, iconId, iconTintRes, defaultColorRes)
    setDynamicTextColor(context, titleId, textColorRes, defaultColorRes)
    setText(titleId, text.styledText(), textSizeSp)
}

private fun RemoteViews.bindRowClick(
    pendingIntent: PendingIntent?,
    useFillInIntent: Boolean,
) {
    if (pendingIntent == null) return
    if (useFillInIntent) {
        val fillIn = Intent().putExtra(EXTRA_LIST_PENDING_INTENT, pendingIntent)
        setOnClickFillInIntent(R.id.glance_adaptive_appwidget_remoteviews_list_item, fillIn)
    } else {
        setOnClickPendingIntent(
            R.id.glance_adaptive_appwidget_remoteviews_list_item,
            pendingIntent,
        )
    }
}

private fun firstContentIndex(items: List<ListItem>): Int {
    for (i in items.indices) {
        if (items[i] !is ListItem.Divider) return i
    }
    return 0
}

// TODO(b/580007927): Once renderers receive appWidgetId, replace this URI-keyed in-memory cache
//  with disk-backed storage + AppWidgetManager.notifyAppWidgetViewDataChanged so pre-API 32
//  scrollable lists survive process death, preserve scroll position across data updates, and avoid
//  32-bit hashCode() collisions.
internal fun preApi32CacheKey(
    context: Context,
    widgetName: String?,
    itemList: ItemList,
    tiers: SizeTiers,
): String {
    val config = context.resources.configuration
    val nightMask = config.uiMode and Configuration.UI_MODE_NIGHT_MASK
    val locales = config.locales.toLanguageTags()
    return "${widgetName.orEmpty()}_${itemList.hashCode()}_${tiers.width}_" +
        "${tiers.height}_${nightMask}_${config.densityDpi}_${config.fontScale}_${locales}"
}

private fun itemBackgroundAndTextColor(style: ListItemStyle): Pair<Int, Int> =
    when (style) {
        ListItemStyle.Uncontained ->
            0 to R.color.glance_adaptive_appwidget_remoteviews_on_primary_container
        ListItemStyle.Focused ->
            R.drawable.glance_adaptive_appwidget_remoteviews_list_item_focused_background to
                R.color.glance_adaptive_appwidget_remoteviews_on_primary_container
        ListItemStyle.Neutral ->
            R.drawable.glance_adaptive_appwidget_remoteviews_list_item_muted_background to
                R.color.glance_adaptive_appwidget_remoteviews_on_surface_variant
        ListItemStyle.Outlined ->
            R.drawable.glance_adaptive_appwidget_remoteviews_list_item_outlined_background to
                R.color.glance_adaptive_appwidget_remoteviews_on_secondary_container
        else ->
            R.drawable.glance_adaptive_appwidget_remoteviews_list_item_background to
                R.color.glance_adaptive_appwidget_remoteviews_on_secondary_container
    }

@RequiresApi(Build.VERSION_CODES.S_V2)
internal object RemoteViewsListApi32Impl {
    fun buildCollectionItems(
        itemList: ItemList,
        firstContentIdx: Int,
        taps: RemoteViewsActions,
        tiers: SizeTiers,
    ): RemoteViews.RemoteCollectionItems {
        val builder = RemoteViews.RemoteCollectionItems.Builder()
        for (i in itemList.items.indices) {
            val item = itemList.items[i]
            val itemViews =
                item.toRemoteViews(
                    taps = taps,
                    tiers = tiers,
                    isFirstContent = i == firstContentIdx,
                    showTertiaryText = itemList.showTertiaryText,
                    useFillInIntent = true,
                )
            builder.addItem(i.toLong(), itemViews)
        }
        // Positional indices are not stable across insertions or removals above existing rows.
        return builder.setHasStableIds(false).setViewTypeCount(LIST_VIEW_TYPE_COUNT).build()
    }

    fun setRemoteAdapter(
        container: RemoteViews,
        @IdRes listId: Int,
        itemList: ItemList,
        firstContentIdx: Int,
        taps: RemoteViewsActions,
        tiers: SizeTiers,
    ) {
        container.setRemoteAdapter(
            listId,
            buildCollectionItems(itemList, firstContentIdx, taps, tiers),
        )
    }
}
