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

import androidx.glance.adaptive.appwidget.components.TEST_VECTOR_GLYPH
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.slots.Badge
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.ListItem
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.list.ListItemStyle

/** Shared [ListItem] test fixtures reusable across RemoteCompose, RemoteViews, and matrix tests. */
internal fun compactListItem(
    title: String,
    subtitle: String? = null,
    tertiaryText: String? = null,
    tertiaryIcon: Icon? = null,
    leadingIcon: Icon? = null,
    trailingIcon: Icon? = null,
    trailingChip: Badge? = null,
    action: GlanceAdaptiveAction? = null,
    style: ListItemStyle = ListItemStyle.Default,
): ListItem.Compact =
    ListItem.Compact(
        title = TemplateText(title),
        subtitle = subtitle?.let(::TemplateText),
        tertiaryText = tertiaryText?.let(::TemplateText),
        tertiaryIcon = tertiaryIcon,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        trailingChip = trailingChip,
        action = action,
        style = style,
    )

internal fun detailCardListItem(
    title: String,
    body: String? = null,
    checklistItems: List<ListItem.DetailCard.ChecklistEntry> = emptyList(),
    action: GlanceAdaptiveAction? = null,
    style: ListItemStyle = ListItemStyle.Default,
): ListItem.DetailCard =
    ListItem.DetailCard(
        title = TemplateText(title),
        body = body?.let(::TemplateText),
        checklistItems = checklistItems,
        action = action,
        style = style,
    )

internal fun checkboxListItem(
    title: String,
    isChecked: Boolean = false,
    isStruckThrough: Boolean = false,
    action: GlanceAdaptiveAction? = null,
): ListItem.Checkbox =
    ListItem.Checkbox(
        title = TemplateText(title, isStruckThrough = isStruckThrough),
        isChecked = isChecked,
        action = action,
    )

internal fun checklistEntry(
    text: String,
    isChecked: Boolean = false,
    isStruckThrough: Boolean = false,
): ListItem.DetailCard.ChecklistEntry =
    ListItem.DetailCard.ChecklistEntry(
        text = TemplateText(text, isStruckThrough = isStruckThrough),
        isChecked = isChecked,
    )

internal fun allSubtypeSampleListItems(
    openAction: GlanceAdaptiveAction,
    toggleAction: GlanceAdaptiveAction,
): List<ListItem> =
    listOf(
        compactListItem(
            "Team Sync",
            subtitle = "10:30",
            tertiaryText = "Conf Room 4B",
            tertiaryIcon = Icon(TEST_VECTOR_GLYPH),
            leadingIcon = Icon(TEST_VECTOR_GLYPH, "Meeting"),
            trailingChip = Badge("Now"),
            action = openAction,
            style = ListItemStyle.Focused,
        ),
        compactListItem(
            "UV Index",
            subtitle = "High",
            trailingIcon = Icon(TEST_VECTOR_GLYPH, "Sun", contained = true),
            action = openAction,
        ),
        ListItem.Divider(TemplateText("TOMORROW")),
        detailCardListItem("Trip Notes", body = "Pack chargers and adapter", action = openAction),
        detailCardListItem(
            "Bread Recipe",
            checklistItems =
                listOf(
                    checklistEntry("Bread flour"),
                    checklistEntry("Sea salt", isChecked = true, isStruckThrough = true),
                    checklistEntry("Water"),
                    checklistEntry("Yeast"),
                ),
            style = ListItemStyle.Outlined,
        ),
        detailCardListItem(
            "Packing List",
            checklistItems =
                listOf(
                    checklistEntry("Passport", isChecked = true),
                    checklistEntry("Charger"),
                ),
            action = openAction,
        ),
        checkboxListItem("Buy milk", action = toggleAction),
        checkboxListItem(
            "Walk dog",
            isChecked = true,
            isStruckThrough = true,
            action = toggleAction,
        ),
        checkboxListItem("Read-only item"),
    )
