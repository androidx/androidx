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
import androidx.glance.adaptive.core.templates.list.listTemplate

/**
 * Shared Morning Brief [listTemplate] data pushed by [MorningBriefListWidgetReceiver] and
 * [MorningBriefListRemoteViewsWidgetReceiver] so RemoteCompose and RemoteViews can be compared side
 * by side.
 */
internal object MorningBriefListSample {

    private data class BriefItem(
        val title: String,
        val subtitle: String,
        val sensitiveTitle: String,
        val sensitiveSubtitle: String,
        @DrawableRes val trailingIcon: Int,
        val iconDescription: String,
    )

    private fun morningBriefItems(): List<BriefItem> =
        listOf(
            BriefItem(
                title = "12 days",
                subtitle = "Yosemite trip",
                sensitiveTitle = "Upcoming",
                sensitiveSubtitle = "Trip",
                trailingIcon = R.drawable.ic_landscape,
                iconDescription = "Trip",
            ),
            BriefItem(
                title = "9 max",
                subtitle = "UV index",
                sensitiveTitle = "Index",
                sensitiveSubtitle = "UV",
                trailingIcon = R.drawable.ic_sunny,
                iconDescription = "UV index",
            ),
            BriefItem(
                title = "8:22 PM",
                subtitle = "Paris",
                sensitiveTitle = "World time",
                sensitiveSubtitle = "Clock",
                trailingIcon = R.drawable.ic_flag,
                iconDescription = "World clock",
            ),
            BriefItem(
                title = "On time",
                subtitle = "Flight UA 418",
                sensitiveTitle = "Status",
                sensitiveSubtitle = "Flight",
                trailingIcon = R.drawable.ic_flight,
                iconDescription = "Flight",
            ),
        )

    fun morningBriefPayload(isScrollable: Boolean = true): ListTemplate = listTemplate {
        scrollable(isScrollable)
        leading { icon(TemplateIcon.fromResource(R.drawable.ic_sparkles)) }
        title { text("Morning Brief") }
        trailing {
            iconButton(
                TemplateIcon.fromResource(R.drawable.ic_refresh),
                "Refresh",
                contained = true,
            ) {
                onClick(ListSample.action("Refresh Morning Brief"))
            }
        }
        items {
            morningBriefItems().forEachIndexed { index, entry ->
                item(entry.title) {
                    sensitive(entry.sensitiveTitle)
                    subtitle(entry.subtitle) { sensitive(entry.sensitiveSubtitle) }
                    style(if (index == 0) ListItemStyle.Focused else ListItemStyle.Default)
                    trailingIcon(
                        TemplateIcon.fromResource(entry.trailingIcon),
                        contentDescription = entry.iconDescription,
                        contained = true,
                    )
                    onClick(ListSample.action("${entry.subtitle}: ${entry.title}"))
                }
            }
        }
    }
}
