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

package androidx.glance.adaptive.samples

import androidx.annotation.DrawableRes
import androidx.glance.adaptive.core.templates.TemplateIcon
import androidx.glance.adaptive.core.templates.list.ListItemStyle
import androidx.glance.adaptive.core.templates.list.ListTemplate
import androidx.glance.adaptive.core.templates.list.ListTemplateScope
import androidx.glance.adaptive.core.templates.list.listTemplate

/**
 * Shared Calendar agenda [listTemplate] data pushed by [CalendarListWidgetReceiver] and
 * [CalendarListRemoteViewsWidgetReceiver] so RemoteCompose and RemoteViews can be compared side by
 * side.
 */
internal object CalendarListSample {

    private data class AgendaEvent(
        val title: String,
        val timeRange: String? = null,
        val location: String? = null,
        @DrawableRes val leadingIconRes: Int? = null,
        val hasVideoCall: Boolean = false,
        val trailingChipLabel: String? = null,
        val style: ListItemStyle = ListItemStyle.Default,
        val isStruckThrough: Boolean = false,
        val isTappable: Boolean = false,
    )

    private fun todayEvents(): List<AgendaEvent> =
        listOf(
            AgendaEvent(
                title = "Widget Weekly Sync",
                timeRange = "10:30 - 11:30",
                location = "204-Phone-Room",
                trailingChipLabel = "Now",
                style = ListItemStyle.Focused,
                isTappable = true,
            ),
            AgendaEvent(title = "Roadmap Planning", timeRange = "13:00"),
            AgendaEvent(title = "PM/UX/ENG Alignment", timeRange = "15:30"),
        )

    private fun tomorrowEvents(): List<AgendaEvent> =
        listOf(
            AgendaEvent(title = "[Live stream] Release", timeRange = "11:00"),
            AgendaEvent(title = "Design Critique", timeRange = "14:00"),
            AgendaEvent(title = "1:1 Sync", timeRange = "16:00"),
            AgendaEvent(
                title = "Out of Office",
                timeRange = "16:30 - 18:00",
                leadingIconRes = R.drawable.ic_event_busy,
                style = ListItemStyle.Neutral,
            ),
            AgendaEvent(
                title = "Weekly Budget Review",
                timeRange = "18:00",
                style = ListItemStyle.Outlined,
                isStruckThrough = true,
            ),
            AgendaEvent(
                title = "Design Review: Adaptive List",
                timeRange = "19:00",
                hasVideoCall = true,
            ),
        )

    fun calendarAgendaPayload(isScrollable: Boolean = true): ListTemplate = listTemplate {
        scrollable(isScrollable)
        compactTitle("10/6")
        leading { icon(TemplateIcon.fromResource(R.drawable.ic_calendar)) }
        title { text("Oct 6, TUE") { sensitive("Today") } }
        trailing {
            iconButton(
                TemplateIcon.fromResource(R.drawable.quick_actions_glyph_add),
                "Create event",
                contained = true,
            ) {
                onClick(ListSample.action("Create event"))
            }
        }
        items {
            todayEvents().forEach { addAgendaItem(it) }
            divider("TOMORROW") { sensitive("UPCOMING") }
            tomorrowEvents().forEach { addAgendaItem(it) }
        }
    }

    private fun ListTemplateScope.ItemsScope.addAgendaItem(event: AgendaEvent) {
        item(event.title) {
            sensitive("Busy")
            event.timeRange?.let { subtitle(it) }
            event.location?.let {
                tertiaryText(value = it, icon = TemplateIcon.fromResource(R.drawable.ic_location)) {
                    sensitive("Location")
                }
            }
            event.leadingIconRes?.let { leadingIcon(TemplateIcon.fromResource(it)) }
            style(event.style)
            if (event.isStruckThrough) {
                strikethrough()
            }
            if (event.hasVideoCall) {
                trailingIcon(
                    TemplateIcon.fromResource(R.drawable.ic_videocam),
                    contentDescription = "Video call",
                )
            }
            event.trailingChipLabel?.let { trailingChip(it) }
            // Only the featured row carries an individual tap target (>= 48dp); compact secondary
            // agenda rows remain dense read-only previews matching the UX spec.
            if (event.isTappable) {
                onClick(ListSample.action(event.title))
            }
        }
    }
}
