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

package androidx.glance.adaptive.appwidget.screenshot

import android.net.Uri
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.appwidget.test.R as TestR
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.templates.TemplateIcon
import androidx.glance.adaptive.core.templates.list.ListItemStyle
import androidx.glance.adaptive.core.templates.list.ListTemplate
import androidx.glance.adaptive.core.templates.list.listTemplate

/** One screenshot test case, named by [golden]. */
class ListScreenshotCase
internal constructor(
    internal val golden: String,
    internal val template: ListTemplate,
    internal val size: TierSize,
    internal val surface: AppWidgetSurface? = null,
    internal val nightMode: Boolean = false,
    internal val fontScale: Float = 1f,
) {
    override fun toString(): String = golden
}

/**
 * Shared [ListTemplate] payloads and parameterized screenshot case list used by both
 * [ListRemoteViewsScreenshotTest] and [ListRemoteComposeScreenshotTest] so both backends stay
 * symmetric across all four canonical List use cases.
 */
internal object ListScreenshotFixtures {

    private val ACTION = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://list"))

    /**
     * Calendar agenda payload exercising Focused + Now chip, Compact, Divider, Neutral, Outlined.
     */
    fun calendar(isScrollable: Boolean): ListTemplate = listTemplate {
        scrollable(isScrollable)
        compactTitle("10/6")
        leading {
            icon(
                TemplateIcon.fromResource(
                    TestR.drawable.glance_adaptive_appwidget_test_glyph_calendar
                )
            )
        }
        title { text("Oct 6, TUE") { sensitive("Today") } }
        trailing {
            iconButton(
                TemplateIcon.fromResource(TestR.drawable.glance_adaptive_appwidget_test_glyph_add),
                "Create event",
                contained = true,
            ) {
                onClick(ACTION)
            }
        }
        items {
            item("Widget Weekly Sync") {
                sensitive("Busy")
                subtitle("10:30 - 11:30")
                tertiaryText(
                    value = "204-Phone-Room",
                    icon =
                        TemplateIcon.fromResource(
                            TestR.drawable.glance_adaptive_appwidget_test_glyph_location
                        ),
                ) {
                    sensitive("Location")
                }
                trailingChip("Now")
                style(ListItemStyle.Focused)
                onClick(ACTION)
            }
            item("Roadmap Planning") {
                sensitive("Busy")
                subtitle("13:00")
            }
            item("PM/UX/ENG Alignment") {
                sensitive("Busy")
                subtitle("15:30")
            }
            divider("TOMORROW") { sensitive("UPCOMING") }
            item("Out of Office") {
                sensitive("Busy")
                subtitle("16:30 - 18:00")
                leadingIcon(
                    TemplateIcon.fromResource(
                        TestR.drawable.glance_adaptive_appwidget_test_glyph_bedtime
                    )
                )
                style(ListItemStyle.Neutral)
            }
            item("Weekly Budget Review") {
                sensitive("Busy")
                subtitle("18:00")
                style(ListItemStyle.Outlined)
                strikethrough()
            }
            item("Design Review: Adaptive List") {
                sensitive("Busy")
                subtitle("19:00")
                trailingIcon(
                    TemplateIcon.fromResource(
                        TestR.drawable.glance_adaptive_appwidget_test_glyph_videocam
                    ),
                    contentDescription = "Video call",
                )
            }
        }
    }

    /** Morning Brief payload exercising contained circular trailing icons and refresh pill. */
    fun morningBrief(isScrollable: Boolean): ListTemplate = listTemplate {
        scrollable(isScrollable)
        leading {
            icon(
                TemplateIcon.fromResource(
                    TestR.drawable.glance_adaptive_appwidget_test_glyph_sparkles
                )
            )
        }
        title { text("Morning Brief") }
        trailing {
            iconButton(
                TemplateIcon.fromResource(
                    TestR.drawable.glance_adaptive_appwidget_test_glyph_refresh
                ),
                "Refresh",
                contained = true,
            ) {
                onClick(ACTION)
            }
        }
        items {
            item("12 days") {
                sensitive("Upcoming")
                subtitle("Yosemite trip") { sensitive("Trip") }
                style(ListItemStyle.Focused)
                trailingIcon(
                    TemplateIcon.fromResource(
                        TestR.drawable.glance_adaptive_appwidget_test_glyph_hike
                    ),
                    contentDescription = "Trip",
                    contained = true,
                )
                onClick(ACTION)
            }
            item("9 max") {
                sensitive("Index")
                subtitle("UV index") { sensitive("UV") }
                trailingIcon(
                    TemplateIcon.fromResource(
                        TestR.drawable.glance_adaptive_appwidget_test_glyph_bolt
                    ),
                    contentDescription = "UV index",
                    contained = true,
                )
                onClick(ACTION)
            }
            item("8:22 PM") {
                sensitive("World time")
                subtitle("Paris") { sensitive("Clock") }
                trailingIcon(
                    TemplateIcon.fromResource(
                        TestR.drawable.glance_adaptive_appwidget_test_glyph_timer
                    ),
                    contentDescription = "World clock",
                    contained = true,
                )
                onClick(ACTION)
            }
            item("On time") {
                sensitive("Status")
                subtitle("Flight UA 418") { sensitive("Flight") }
                trailingIcon(
                    TemplateIcon.fromResource(
                        TestR.drawable.glance_adaptive_appwidget_test_glyph_run
                    ),
                    contentDescription = "Flight",
                    contained = true,
                )
                onClick(ACTION)
            }
        }
    }

    /** Notes payload exercising DetailCard body, inline checklist pills, and ActionRail. */
    fun notes(isScrollable: Boolean): ListTemplate = listTemplate {
        scrollable(isScrollable)
        leading {
            icon(
                TemplateIcon.fromResource(TestR.drawable.glance_adaptive_appwidget_test_glyph_notes)
            )
        }
        title { text("Notes") }
        actions {
            action(
                TemplateIcon.fromResource(TestR.drawable.glance_adaptive_appwidget_test_glyph_add),
                "New note",
            ) {
                sensitive("Add")
                onClick(ACTION)
            }
            action(
                TemplateIcon.fromResource(
                    TestR.drawable.glance_adaptive_appwidget_test_glyph_checklist
                ),
                "New checklist",
            ) {
                sensitive("Checklist")
                onClick(ACTION)
            }
            action(
                TemplateIcon.fromResource(
                    TestR.drawable.glance_adaptive_appwidget_test_glyph_timer
                ),
                "Voice note",
            ) {
                sensitive("Voice")
                onClick(ACTION)
            }
            action(
                TemplateIcon.fromResource(TestR.drawable.glance_adaptive_appwidget_test_glyph_hike),
                "Drawing note",
            ) {
                sensitive("Draw")
                onClick(ACTION)
            }
        }
        items {
            detailCard("Design System") {
                sensitive("Note")
                body(
                    "Adaptive design tokens unify typography, spacing, and color roles across " +
                        "screen sizes."
                ) {
                    sensitive("Hidden note")
                }
                onClick(ACTION)
            }
            detailCard("Low-Knead Bread") {
                sensitive("Note")
                checklist {
                    item("400g bread flour") { sensitive("Item") }
                    item("8g kosher salt") { sensitive("Item") }
                }
                onClick(ACTION)
            }
            detailCard("Weekend Packing") {
                sensitive("Note")
                checklist {
                    item("Passport & boarding pass") { sensitive("Item") }
                    item("USB-C charger & rain shell") { sensitive("Item") }
                }
                onClick(ACTION)
            }
        }
    }

    /** Checklist payload exercising Uncontained heading, CheckboxPill, and CheckboxW1. */
    fun checklist(isScrollable: Boolean): ListTemplate = listTemplate {
        scrollable(isScrollable)
        leading {
            icon(
                TemplateIcon.fromResource(
                    TestR.drawable.glance_adaptive_appwidget_test_glyph_checklist
                )
            )
        }
        title { text("Checklist") }
        actions {
            action(
                TemplateIcon.fromResource(TestR.drawable.glance_adaptive_appwidget_test_glyph_add),
                "New note",
            ) {
                sensitive("Add")
                onClick(ACTION)
            }
            action(
                TemplateIcon.fromResource(
                    TestR.drawable.glance_adaptive_appwidget_test_glyph_checklist
                ),
                "New checklist",
            ) {
                sensitive("Checklist")
                onClick(ACTION)
            }
            action(
                TemplateIcon.fromResource(
                    TestR.drawable.glance_adaptive_appwidget_test_glyph_timer
                ),
                "Voice note",
            ) {
                sensitive("Voice")
                onClick(ACTION)
            }
            action(
                TemplateIcon.fromResource(TestR.drawable.glance_adaptive_appwidget_test_glyph_hike),
                "Drawing note",
            ) {
                sensitive("Draw")
                onClick(ACTION)
            }
        }
        items {
            item("Low-Knead Bread Recipe") {
                sensitive("Checklist")
                style(ListItemStyle.Uncontained)
            }
            checkboxItem("400g bread flour", isChecked = false) {
                sensitive("Checklist item")
                onClick(ACTION)
            }
            checkboxItem("8g salt", isChecked = true) {
                sensitive("Checklist item")
                onClick(ACTION)
            }
            checkboxItem("300g warm water", isChecked = false) {
                sensitive("Checklist item")
                onClick(ACTION)
            }
            checkboxItem("1/8 tsp lemon juice", isChecked = false) {
                sensitive("Checklist item")
                onClick(ACTION)
            }
        }
    }

    fun minimal(isScrollable: Boolean): ListTemplate = listTemplate {
        if (!isScrollable) {
            scrollable(false)
        }
        items { item("Widget Weekly Sync") }
    }

    /** Builds the canonical screenshot matrix for one rendering backend (`prefix`). */
    fun buildCases(
        prefix: String,
        isScrollable: Boolean,
        includeStaticCase: Boolean = false,
        includeMinimalCases: Boolean = false,
    ): List<ListScreenshotCase> = buildList {
        val calendarTemplate = calendar(isScrollable)
        val morningBriefTemplate = morningBrief(isScrollable)
        val notesTemplate = notes(isScrollable)
        val checklistTemplate = checklist(isScrollable)

        // Representative Calendar tiers covering every width/height transition and Mini lock-screen
        // mode (omitting redundant W3/W4 twins and intermediate heights covered by taller tiers).
        val calendarSizes =
            listOf(
                TierSize.W1H1,
                TierSize.W1H2,
                TierSize.W1H4,
                TierSize.W2H1,
                TierSize.W2H4,
                TierSize.W3H3,
                TierSize.W4H4,
                TierSize.MINI_BULB,
                TierSize.MINI_STRIP,
            )
        for (size in calendarSizes) {
            add(
                ListScreenshotCase(
                    "${prefix}_calendar_${size.name.lowercase()}",
                    calendarTemplate,
                    size,
                )
            )
        }
        add(
            ListScreenshotCase(
                "${prefix}_calendar_w4h4_dark",
                calendarTemplate,
                TierSize.W4H4,
                nightMode = true,
            )
        )
        add(
            ListScreenshotCase(
                "${prefix}_calendar_w4h4_fontscale2",
                calendarTemplate,
                TierSize.W4H4,
                fontScale = 2f,
            )
        )
        add(
            ListScreenshotCase(
                "${prefix}_calendar_lock_card_redacted",
                calendarTemplate,
                TierSize.W2H1,
                surface = AppWidgetSurface.MOBILE_LOCK_SCREEN,
            )
        )
        if (includeStaticCase) {
            add(
                ListScreenshotCase(
                    "${prefix}_calendar_w4h4_static",
                    calendar(isScrollable = false),
                    TierSize.W4H4,
                )
            )
        }

        // Morning Brief: ExpandSingle circular trailing icon (W2H1) and refresh pill + stacked
        // contained-trailing rows (W4H3).
        for (size in listOf(TierSize.W2H1, TierSize.W4H3)) {
            add(
                ListScreenshotCase(
                    "${prefix}_morning_brief_${size.name.lowercase()}",
                    morningBriefTemplate,
                    size,
                )
            )
        }

        // Notes: ExpandSingle DetailCard (W2H1), promoted header pill + 2-line H2 cap (W3H2), and
        // inline checklist pills + 4-action rail in light and dark mode (W4H4).
        for (size in listOf(TierSize.W2H1, TierSize.W3H2, TierSize.W4H4)) {
            add(
                ListScreenshotCase(
                    "${prefix}_notes_${size.name.lowercase()}",
                    notesTemplate,
                    size,
                )
            )
        }
        add(
            ListScreenshotCase(
                "${prefix}_notes_w4h4_dark",
                notesTemplate,
                TierSize.W4H4,
                nightMode = true,
            )
        )

        // Checklist: stacked CheckboxW1 (W1H4), 2x1 expanded checkbox skipping heading (W2H1), and
        // Uncontained heading + horizontal CheckboxPill + ActionRail (W4H3).
        for (size in listOf(TierSize.W1H4, TierSize.W2H1, TierSize.W4H3)) {
            add(
                ListScreenshotCase(
                    "${prefix}_checklist_${size.name.lowercase()}",
                    checklistTemplate,
                    size,
                )
            )
        }

        if (includeMinimalCases) {
            val minimalTemplate = minimal(isScrollable)
            val skippedMinimalSizes = setOf(TierSize.MINI_BULB, TierSize.MINI_STRIP, TierSize.W1H1)
            for (size in TierSize.entries) {
                if (size in skippedMinimalSizes) continue
                add(
                    ListScreenshotCase(
                        "list_minimal_${size.name.lowercase()}",
                        minimalTemplate,
                        size,
                    )
                )
            }
        }
    }
}
