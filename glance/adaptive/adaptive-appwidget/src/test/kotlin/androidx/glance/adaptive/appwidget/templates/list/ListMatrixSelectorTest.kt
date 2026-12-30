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

import android.net.Uri
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteComposeTierBreakpoints
import androidx.glance.adaptive.appwidget.matrix.CardQuickActions
import androidx.glance.adaptive.appwidget.matrix.LiveResizeSpec
import androidx.glance.adaptive.appwidget.matrix.MatrixBulbContent
import androidx.glance.adaptive.appwidget.matrix.MatrixCardContent
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.slots.Badge
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.IconButton
import androidx.glance.adaptive.core.slots.ItemList
import androidx.glance.adaptive.core.slots.ItemListLayoutMode
import androidx.glance.adaptive.core.slots.ListItem
import androidx.glance.adaptive.core.slots.Ring
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.list.ListItemStyle
import androidx.glance.adaptive.core.templates.list.ListTemplate
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
@Suppress("RestrictedApiAndroidX")
class ListMatrixSelectorTest {

    private val itemAction = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://item"))
    private val trailingAction = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://trailing"))
    private val primaryQuickAction = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://action0"))

    @Test
    fun miniH0_bulbPrioritizesMetadataAndFallsBackOnIcons() {
        val trailing =
            IconButton(
                icon = 102,
                contentDescription = "Refresh agenda",
                action = trailingAction,
                sensitiveReplacement = "Refresh",
            )
        val firstItem =
            ListItem.Compact(
                title = TemplateText("Widget Weekly Sync", sensitiveReplacement = "Busy"),
                subtitle = TemplateText("10:30"),
                leadingIcon = Icon(icon = 104),
                trailingIcon = Icon(icon = 105),
                action = itemAction,
            )

        // Trailing button metadata wins; leading icon supplies the glyph.
        val withTrailing =
            ListTemplate(
                leading = Icon(icon = 101),
                title = TemplateText("Oct 6, TUE", sensitiveReplacement = "Today"),
                trailing = trailing,
                items = listOf(firstItem, ListItem.Compact(title = TemplateText("Planning"))),
            )
        val trailingBulb =
            ListMatrixSelector.select(
                withTrailing,
                AppWidgetSurface.MOBILE_LOCK_SCREEN.withDimensions(GlanceSurfaceSize(56, 56)),
            ) as MatrixBulbContent
        val trailingButton = trailingBulb.component as IconButton
        assertThat(trailingButton.icon).isEqualTo(101)
        assertThat(trailingButton.contentDescription).isEqualTo("Refresh agenda")
        assertThat(trailingButton.sensitiveReplacement).isEqualTo("Refresh")
        assertThat(trailingButton.action).isEqualTo(trailingAction)
        assertThat(trailingBulb.hasDroppedSlots).isTrue()

        // First action fallback when trailing and leading are absent.
        val withActions =
            ListTemplate(
                title = TemplateText("Keep"),
                actions =
                    listOf(
                        IconButton(
                            icon = 103,
                            contentDescription = "New note",
                            action = primaryQuickAction,
                            sensitiveReplacement = "Add",
                        )
                    ),
                items = listOf(firstItem),
            )
        val actionBulb =
            ListMatrixSelector.select(
                withActions,
                AppWidgetSurface.MOBILE_LOCK_SCREEN.withDimensions(GlanceSurfaceSize(56, 56)),
            ) as MatrixBulbContent
        val actionButton = actionBulb.component as IconButton
        assertThat(actionButton.icon).isEqualTo(103)
        assertThat(actionButton.contentDescription).isEqualTo("New note")
        assertThat(actionButton.sensitiveReplacement).isEqualTo("Add")
        assertThat(actionButton.action).isEqualTo(primaryQuickAction)

        // Title fallback; GlanceSurfaceSize(0, 0) also routes to bulb.
        val withTitle =
            ListTemplate(
                title = TemplateText("Oct 6, TUE", sensitiveReplacement = "Today"),
                items = listOf(firstItem),
            )
        val titleBulb =
            ListMatrixSelector.select(
                withTitle,
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(0, 0)),
            ) as MatrixBulbContent
        val titleButton = titleBulb.component as IconButton
        assertThat(titleButton.icon).isEqualTo(104)
        assertThat(titleButton.contentDescription).isEqualTo("Oct 6, TUE")
        assertThat(titleButton.sensitiveReplacement).isEqualTo("Today")
        assertThat(titleButton.action).isEqualTo(itemAction)

        // First item title and trailingIcon fallback.
        val trailingIconOnly =
            ListTemplate(
                items =
                    listOf(
                        ListItem.Compact(
                            title = TemplateText("Standup", sensitiveReplacement = "Event"),
                            trailingIcon = Icon(icon = 105),
                            action = itemAction,
                        )
                    )
            )
        val itemIconButton =
            (ListMatrixSelector.select(
                    trailingIconOnly,
                    AppWidgetSurface.MOBILE_LOCK_SCREEN.withDimensions(GlanceSurfaceSize(56, 56)),
                ) as MatrixBulbContent)
                .component as IconButton
        assertThat(itemIconButton.icon).isEqualTo(105)
        assertThat(itemIconButton.contentDescription).isEqualTo("Standup")
        assertThat(itemIconButton.sensitiveReplacement).isEqualTo("Event")
        assertThat(itemIconButton.action).isEqualTo(itemAction)

        // Built-in fallback glyph when no icon is provided.
        val iconless =
            ListTemplate(items = listOf(ListItem.Compact(title = TemplateText("Standup"))))
        val fallbackBulb =
            ListMatrixSelector.select(
                iconless,
                AppWidgetSurface.MOBILE_LOCK_SCREEN.withDimensions(GlanceSurfaceSize(56, 56)),
            ) as MatrixBulbContent
        assertThat((fallbackBulb.component as IconButton).icon)
            .isEqualTo(R.drawable.glance_adaptive_appwidget_ic_list_fallback)
        assertThat(fallbackBulb.hasDroppedSlots).isFalse()
    }

    @Test
    fun miniH0_stripSummarizesItemTypesAndMarksNonIconLeadingDropped() {
        val compactTemplate =
            ListTemplate(
                leading = Icon(icon = 101, contentDescription = "Calendar"),
                title = TemplateText("Oct 6, TUE"),
                items =
                    listOf(
                        ListItem.Compact(
                            title =
                                TemplateText("Widget Weekly Sync", sensitiveReplacement = "Busy"),
                            subtitle = TemplateText("10:30", sensitiveReplacement = "Soon"),
                            style = ListItemStyle.Focused,
                        ),
                        ListItem.Compact(title = TemplateText("Roadmap Planning")),
                    ),
            )
        val compactStrip =
            ListMatrixSelector.select(
                compactTemplate,
                AppWidgetSurface.MOBILE_LOCK_SCREEN.withDimensions(GlanceSurfaceSize(176, 48)),
            ) as MatrixCardContent
        val stripLeading = compactStrip.leading as Icon
        assertThat(stripLeading.icon).isEqualTo(101)
        assertThat(stripLeading.contentDescription).isEqualTo("Calendar")
        val stripPrimary = compactStrip.primary as TemplateText
        assertThat(stripPrimary.value).isEqualTo("10:30 · Widget Weekly Sync")
        assertThat(stripPrimary.sensitiveReplacement).isEqualTo("Soon · Busy")
        assertThat(compactStrip.hasDroppedSlots).isTrue()

        // Borrowed action glyph is decorative; summary text carries description and redaction.
        val detailActionTemplate =
            ListTemplate(
                items =
                    listOf(
                        ListItem.DetailCard(
                            title = TemplateText("Bread Recipe", sensitiveReplacement = "Note")
                        )
                    ),
                actions =
                    listOf(
                        IconButton(
                            icon = 202,
                            contentDescription = "New note",
                            sensitiveReplacement = "Add",
                            action = primaryQuickAction,
                        )
                    ),
            )
        val detailStrip =
            ListMatrixSelector.select(
                detailActionTemplate,
                AppWidgetSurface.MOBILE_LOCK_SCREEN.withDimensions(GlanceSurfaceSize(176, 48)),
            ) as MatrixCardContent
        assertThat((detailStrip.leading as Icon).icon).isEqualTo(202)
        assertThat((detailStrip.leading as Icon).contentDescription).isNull()
        assertThat((detailStrip.primary as TemplateText).value).isEqualTo("Bread Recipe")
        assertThat((detailStrip.primary as TemplateText).sensitiveReplacement).isEqualTo("Note")
        assertThat(detailStrip.hasDroppedSlots).isTrue()

        // Checkbox prefers header title, falling back to first item.
        val checkboxWithHeader =
            ListTemplate(
                title = TemplateText("Groceries"),
                items = listOf(ListItem.Checkbox(title = TemplateText("Milk"), isChecked = false)),
            )
        val checkboxHeaderStrip =
            ListMatrixSelector.select(
                checkboxWithHeader,
                AppWidgetSurface.MOBILE_LOCK_SCREEN.withDimensions(GlanceSurfaceSize(176, 48)),
            ) as MatrixCardContent
        assertThat((checkboxHeaderStrip.primary as TemplateText).value).isEqualTo("Groceries")

        val checkboxNoHeader =
            ListTemplate(
                items = listOf(ListItem.Checkbox(title = TemplateText("Milk"), isChecked = false))
            )
        val checkboxItemStrip =
            ListMatrixSelector.select(
                checkboxNoHeader,
                AppWidgetSurface.MOBILE_LOCK_SCREEN.withDimensions(GlanceSurfaceSize(176, 48)),
            ) as MatrixCardContent
        assertThat((checkboxItemStrip.primary as TemplateText).value).isEqualTo("Milk")
        assertThat(checkboxItemStrip.hasDroppedSlots).isFalse()

        // Non-Icon leading is dropped in a strip.
        val ringLeading =
            ListTemplate(
                leading = Ring(progress = 0.5f),
                items = listOf(ListItem.Compact(title = TemplateText("Standup"))),
            )
        val ringStrip =
            ListMatrixSelector.select(
                ringLeading,
                AppWidgetSurface.MOBILE_LOCK_SCREEN.withDimensions(GlanceSurfaceSize(176, 48)),
            ) as MatrixCardContent
        assertThat(ringStrip.leading).isNull()
        assertThat(ringStrip.hasDroppedSlots).isTrue()
    }

    @Test
    fun compactH1_hidesHeaderAppliesCompactTitleAndPreservesAccessories() {
        val template =
            ListTemplate(
                leading = Icon(icon = 101, contentDescription = "Calendar"),
                title = TemplateText("Oct 6, TUE"),
                compactTitle = TemplateText("10/6", sensitiveReplacement = "Today"),
                trailing = IconButton(icon = 102, contentDescription = "Refresh", contained = true),
                items =
                    listOf(
                        ListItem.Compact(
                            title = TemplateText("Widget Weekly Sync"),
                            subtitle = TemplateText("10:30 - 11:30", sensitiveReplacement = "Soon"),
                            trailingIcon = Icon(icon = 103, contained = true),
                            style = ListItemStyle.Focused,
                        ),
                        ListItem.Compact(title = TemplateText("Roadmap Planning")),
                    ),
            )

        // W1 x H1 (1x1 home screen) routes to a compact icon-only bulb (b/595944939).
        val oneByOneBulb =
            ListMatrixSelector.select(
                template,
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(88, 88)),
            ) as MatrixBulbContent
        assertThat((oneByOneBulb.component as IconButton).icon).isEqualTo(101)
        assertThat(oneByOneBulb.hasDroppedSlots).isTrue()

        // W2–W4 x H1 and tall lock-screen H0 (>= 72dp) expand a single item with compactTitle.
        val compactSurfaces =
            listOf(
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(176, 88)),
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(264, 88)),
                AppWidgetSurface.MOBILE_LOCK_SCREEN.withDimensions(GlanceSurfaceSize(176, 88)),
            )
        for (surface in compactSurfaces) {
            val card = ListMatrixSelector.select(template, surface) as MatrixCardContent
            assertThat(card.leading).isNull()
            assertThat(card.primary).isNull()
            assertThat(card.trailing).isNull()
            assertThat(card.compactTrailingPill).isFalse()
            assertThat(card.quickActions).isNull()
            assertThat(card.liveResize).isNull()
            assertThat(card.hasDroppedSlots).isTrue()

            val list = card.hero as ItemList
            assertThat(list.isScrollable).isFalse()
            assertThat(list.showTertiaryText).isFalse()
            assertThat(list.layoutMode).isEqualTo(ItemListLayoutMode.ExpandSingle)
            assertThat(list.items).hasSize(1)
            val first = list.items.single() as ListItem.Compact
            assertThat(first.subtitle?.value).isEqualTo("10/6 · 10:30 - 11:30")
            assertThat(first.subtitle?.sensitiveReplacement).isEqualTo("Today · Soon")
            // Keep accessories so RemoteCompose can restore them on live grow.
            assertThat(first.trailingIcon).isNotNull()
        }

        // H1 checkbox lists also collapse to a single expanded checkbox (b/595944939), skipping
        // an uncontained heading when an interactive checklist row follows.
        val checklistTemplate =
            ListTemplate(
                items =
                    listOf(
                        ListItem.Compact(
                            title = TemplateText("Bread Recipe"),
                            style = ListItemStyle.Uncontained,
                        ),
                        ListItem.Checkbox(title = TemplateText("Milk"), isChecked = false),
                        ListItem.Checkbox(title = TemplateText("Eggs"), isChecked = true),
                    )
            )
        val h1Checklist =
            ListMatrixSelector.select(
                checklistTemplate,
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(176, 88)),
            ) as MatrixCardContent
        val h1ChecklistItems = h1Checklist.hero as ItemList
        assertThat(h1ChecklistItems.items).hasSize(1)
        assertThat((h1ChecklistItems.items.single() as ListItem.Checkbox).title.value)
            .isEqualTo("Milk")
        assertThat(h1ChecklistItems.layoutMode).isEqualTo(ItemListLayoutMode.ExpandSingle)

        // When H1 skips an Uncontained heading to pick a following Compact row, compactTitle still
        // prefixes that selected row's subtitle rather than being lost on the dropped heading.
        val headingThenCompact =
            ListTemplate(
                compactTitle = TemplateText("10/6", sensitiveReplacement = "Today"),
                items =
                    listOf(
                        ListItem.Compact(
                            title = TemplateText("Schedule"),
                            style = ListItemStyle.Uncontained,
                        ),
                        ListItem.Compact(
                            title = TemplateText("Widget Weekly Sync"),
                            subtitle = TemplateText("10:30", sensitiveReplacement = "Soon"),
                        ),
                    ),
            )
        val h1HeadingThenCompact =
            ListMatrixSelector.select(
                headingThenCompact,
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(176, 88)),
            ) as MatrixCardContent
        val selectedCompact =
            (h1HeadingThenCompact.hero as ItemList).items.single() as ListItem.Compact
        assertThat(selectedCompact.title.value).isEqualTo("Widget Weekly Sync")
        assertThat(selectedCompact.subtitle?.value).isEqualTo("10/6 · 10:30")
        assertThat(selectedCompact.subtitle?.sensitiveReplacement).isEqualTo("Today · Soon")

        // Headerless templates keep item subtitles unchanged outside H1.
        val headerlessWithCompactTitle =
            ListTemplate(
                compactTitle = TemplateText("10/6"),
                items =
                    listOf(
                        ListItem.Compact(
                            title = TemplateText("Widget Weekly Sync"),
                            subtitle = TemplateText("10:30"),
                        )
                    ),
            )
        val h4Headerless =
            ListMatrixSelector.select(
                headerlessWithCompactTitle,
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(264, 220)),
            ) as MatrixCardContent
        val h4Item = (h4Headerless.hero as ItemList).items.single() as ListItem.Compact
        assertThat(h4Item.subtitle?.value).isEqualTo("10:30")
    }

    @Test
    fun headerAndTrailing_adaptAcrossWidthsAndRespectContainedState() {
        val refresh =
            IconButton(
                icon = 201,
                contentDescription = "Refresh",
                action = trailingAction,
                contained = true,
            )
        val template =
            ListTemplate(
                leading = Icon(icon = 101, contentDescription = "Calendar", contained = true),
                title = TemplateText("Morning Brief"),
                compactTitle = TemplateText("Brief"),
                trailing = refresh,
                items =
                    listOf(
                        ListItem.Compact(
                            title = TemplateText("12 days"),
                            trailingChip = Badge("Now"),
                        )
                    ),
            )

        // W1: uniform 12dp padding, compactTitle, no trailing button, item accessories preserved.
        val w1h3 =
            ListMatrixSelector.select(
                template,
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(110, 176)),
            ) as MatrixCardContent
        assertThat(w1h3.padding).isEqualTo(12.dp)
        assertThat(w1h3.topPadding).isNull()
        assertThat((w1h3.leading as Icon).icon).isEqualTo(101)
        assertThat((w1h3.primary as TemplateText).value).isEqualTo("Brief")
        assertThat(w1h3.trailing).isNull()
        assertThat(w1h3.compactTrailingPill).isFalse()
        assertThat(((w1h3.hero as ItemList).items.single() as ListItem.Compact).trailingChip)
            .isNotNull()
        assertThat(w1h3.liveResize)
            .isEqualTo(
                LiveResizeSpec(
                    collapseHeaderInCompactHeight = true,
                    collapseHeaderTrailingBelowWidthDp = null,
                )
            )
        assertThat(w1h3.hasDroppedSlots).isTrue()

        // W2: full title, no header trailing button (trailing starts at W3).
        val w2h2 =
            ListMatrixSelector.select(
                template,
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(176, 132)),
            ) as MatrixCardContent
        assertThat((w2h2.primary as TemplateText).value).isEqualTo("Morning Brief")
        assertThat(w2h2.trailing).isNull()
        assertThat(w2h2.compactTrailingPill).isFalse()
        assertThat(w2h2.topPadding).isNull()
        assertThat(w2h2.slotSpacing).isEqualTo(4.dp)
        assertThat(w2h2.hasDroppedSlots).isTrue()

        // The tallest cards space their slots further apart, on both sides of the H5 tier's start.
        for (heightDp in listOf(280, 307, 308, 352)) {
            val tall =
                ListMatrixSelector.select(
                    template,
                    AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(
                        GlanceSurfaceSize(176, heightDp)
                    ),
                ) as MatrixCardContent
            assertThat(tall.slotSpacing).isEqualTo(8.dp)
        }

        // W3 and W4: full title, compact trailing pill, 4dp top padding compensation, and 0dp
        // slotSpacing (the 48dp pill's 8dp bottom touch inset provides the header-to-body gap).
        for (widthDp in listOf(264, 348)) {
            val wide =
                ListMatrixSelector.select(
                    template,
                    AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(
                        GlanceSurfaceSize(widthDp, 132)
                    ),
                ) as MatrixCardContent
            assertThat((wide.primary as TemplateText).value).isEqualTo("Morning Brief")
            assertThat(wide.trailing).isEqualTo(refresh)
            assertThat(wide.compactTrailingPill).isTrue()
            assertThat(wide.padding).isEqualTo(12.dp)
            assertThat(wide.topPadding).isEqualTo(4.dp)
            assertThat(wide.slotSpacing).isEqualTo(0.dp)
            assertThat(wide.liveResize)
                .isEqualTo(
                    LiveResizeSpec(
                        collapseHeaderInCompactHeight = true,
                        collapseHeaderTrailingBelowWidthDp =
                            RemoteComposeTierBreakpoints.W3_MIN_WIDTH_DP.dp,
                    )
                )
            assertThat(wide.hasDroppedSlots).isFalse()
        }

        // Uncontained trailing stays uncontained at W3+ and keeps standard top padding.
        val uncontainedTemplate =
            ListTemplate(
                title = TemplateText("Morning Brief"),
                trailing =
                    IconButton(
                        icon = 201,
                        contentDescription = "Refresh",
                        action = trailingAction,
                        contained = false,
                    ),
                items = listOf(ListItem.Compact(title = TemplateText("12 days"))),
            )
        val w3h2Uncontained =
            ListMatrixSelector.select(
                uncontainedTemplate,
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(264, 132)),
            ) as MatrixCardContent
        assertThat((w3h2Uncontained.trailing as IconButton).contained).isFalse()
        assertThat(w3h2Uncontained.compactTrailingPill).isFalse()
        assertThat(w3h2Uncontained.topPadding).isNull()
    }

    @Test
    fun actionsPromotion_movesPrimaryToHeaderPillOrRailByTier() {
        val actions =
            List(5) { i ->
                IconButton(
                    icon = 300 + i,
                    contentDescription = "Action $i",
                    action = primaryQuickAction,
                    contained = i == 0,
                )
            }
        val template =
            ListTemplate(
                title = TemplateText("Keep"),
                actions = actions,
                items = listOf(ListItem.DetailCard(title = TemplateText("Material Next"))),
            )

        // Resizable home screen W3 x H4: full-width header above rail; actions stay on the rail
        // without duplicating actions[0] in the header trailing slot.
        val w3h4Home =
            ListMatrixSelector.select(
                template,
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(264, 264)),
            ) as MatrixCardContent
        val rail = w3h4Home.quickActions as CardQuickActions.AdaptiveRail
        assertThat(rail.actions).isEqualTo(actions)
        assertThat(rail.hideHeader).isFalse()
        assertThat((w3h4Home.primary as TemplateText).value).isEqualTo("Keep")
        assertThat(w3h4Home.trailing).isNull()
        assertThat(w3h4Home.compactTrailingPill).isFalse()
        assertThat(w3h4Home.liveResize)
            .isEqualTo(
                LiveResizeSpec(
                    collapseHeaderInCompactHeight = true,
                    collapseHeaderTrailingBelowWidthDp = null,
                )
            )

        // Non-resizable XR W3 x H4: header stays visible above the rail without liveResize.
        val w3h4Xr =
            ListMatrixSelector.select(
                template,
                AppWidgetSurface.XR.withDimensions(GlanceSurfaceSize(264, 264)),
            ) as MatrixCardContent
        assertThat(w3h4Xr.quickActions)
            .isEqualTo(CardQuickActions.AdaptiveRail(actions, hideHeader = false))
        assertThat((w3h4Xr.primary as TemplateText).value).isEqualTo("Keep")
        assertThat(w3h4Xr.trailing).isNull()
        assertThat(w3h4Xr.compactTrailingPill).isFalse()
        assertThat(w3h4Xr.liveResize).isNull()

        // H3 fits fewer actions than 5; tall titleless H4 fits all 5.
        val titleless =
            ListTemplate(
                actions = actions,
                items = listOf(ListItem.DetailCard(title = TemplateText("Note"))),
            )
        val w3h3 =
            ListMatrixSelector.select(
                titleless,
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(264, 176)),
            ) as MatrixCardContent
        assertThat(w3h3.hasDroppedSlots).isTrue()
        val w3h4AllFit =
            ListMatrixSelector.select(
                titleless,
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(264, 264)),
            ) as MatrixCardContent
        assertThat(w3h4AllFit.hasDroppedSlots).isFalse()

        // W3–W4 x H2 (no rail): promote actions[0] to the header compact trailing pill.
        for (widthDp in listOf(264, 348)) {
            val promoted =
                ListMatrixSelector.select(
                    template,
                    AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(
                        GlanceSurfaceSize(widthDp, 132)
                    ),
                ) as MatrixCardContent
            assertThat(promoted.quickActions).isNull()
            assertThat((promoted.primary as TemplateText).value).isEqualTo("Keep")
            assertThat(promoted.trailing).isEqualTo(actions[0])
            assertThat(promoted.compactTrailingPill).isTrue()
            assertThat(promoted.hasDroppedSlots).isTrue()
        }

        // W1 and W2: header title only, no trailing button or rail.
        for (widthDp in listOf(110, 176)) {
            val narrow =
                ListMatrixSelector.select(
                    template,
                    AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(
                        GlanceSurfaceSize(widthDp, 220)
                    ),
                ) as MatrixCardContent
            assertThat(narrow.quickActions).isNull()
            assertThat((narrow.primary as TemplateText).value).isEqualTo("Keep")
            assertThat(narrow.trailing).isNull()
            assertThat(narrow.compactTrailingPill).isFalse()
            assertThat(narrow.hasDroppedSlots).isTrue()
        }

        // Compact height: no header or actions.
        val w3h1 =
            ListMatrixSelector.select(
                template,
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(264, 88)),
            ) as MatrixCardContent
        assertThat(w3h1.quickActions).isNull()
        assertThat(w3h1.primary).isNull()
        assertThat(w3h1.trailing).isNull()
        assertThat(w3h1.hasDroppedSlots).isTrue()

        // Uncontained actions[0] is promoted as contained for pill styling at W3 x H2.
        val uncontainedPrimaryTemplate =
            ListTemplate(
                title = TemplateText("Keep"),
                actions =
                    listOf(
                        IconButton(
                            icon = 310,
                            contentDescription = "New note",
                            action = primaryQuickAction,
                            contained = false,
                        )
                    ),
                items = listOf(ListItem.DetailCard(title = TemplateText("Material Next"))),
            )
        val promotedUncontained =
            ListMatrixSelector.select(
                uncontainedPrimaryTemplate,
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(264, 132)),
            ) as MatrixCardContent
        val promotedButton = promotedUncontained.trailing as IconButton
        assertThat(promotedButton.icon).isEqualTo(310)
        assertThat(promotedButton.contained).isTrue()
        assertThat(promotedUncontained.compactTrailingPill).isTrue()
    }

    @Test
    fun showTertiaryText_enabledAtW2PlusAndH3Plus() {
        val template =
            ListTemplate(
                items =
                    listOf(
                        ListItem.Compact(
                            title = TemplateText("Widget Weekly Sync"),
                            subtitle = TemplateText("10:30 - 11:30"),
                            tertiaryText = TemplateText("204-Phone-Room"),
                            tertiaryIcon = Icon(icon = 401),
                            style = ListItemStyle.Focused,
                        )
                    )
            )
        fun cardAt(widthDp: Int, heightDp: Int): MatrixCardContent =
            ListMatrixSelector.select(
                template,
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(
                    GlanceSurfaceSize(widthDp, heightDp)
                ),
            ) as MatrixCardContent

        assertThat(
                ListMatrixSelector.select(
                    template,
                    AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(110, 88)),
                )
            )
            .isInstanceOf(MatrixBulbContent::class.java) // W1 x H1
        assertThat((cardAt(110, 132).hero as ItemList).showTertiaryText).isFalse() // W1 x H2
        assertThat((cardAt(110, 176).hero as ItemList).showTertiaryText).isFalse() // W1 x H3
        assertThat((cardAt(110, 220).hero as ItemList).showTertiaryText).isFalse() // W1 x H4
        assertThat((cardAt(176, 88).hero as ItemList).showTertiaryText).isFalse() // W2 x H1
        assertThat((cardAt(176, 132).hero as ItemList).showTertiaryText).isFalse() // W2 x H2
        assertThat((cardAt(176, 176).hero as ItemList).showTertiaryText).isTrue() // W2 x H3
        assertThat((cardAt(176, 220).hero as ItemList).showTertiaryText).isTrue() // W2 x H4
        assertThat((cardAt(264, 88).hero as ItemList).showTertiaryText).isFalse() // W3 x H1
        assertThat((cardAt(264, 132).hero as ItemList).showTertiaryText).isFalse() // W3 x H2
        assertThat((cardAt(264, 176).hero as ItemList).showTertiaryText).isTrue() // W3 x H3
        assertThat((cardAt(264, 220).hero as ItemList).showTertiaryText).isTrue() // W3 x H4
        assertThat((cardAt(348, 176).hero as ItemList).showTertiaryText).isTrue() // W4 x H3
        assertThat((cardAt(348, 220).hero as ItemList).showTertiaryText).isTrue() // W4 x H4

        // Hidden tertiary text at W1 or below H3 sets hasDroppedSlots; W2+ at H3+ keeps it.
        assertThat(cardAt(110, 176).hasDroppedSlots).isTrue()
        assertThat(cardAt(176, 132).hasDroppedSlots).isTrue()
        assertThat(cardAt(264, 132).hasDroppedSlots).isTrue()
        assertThat(cardAt(176, 176).hasDroppedSlots).isFalse()
        assertThat(cardAt(264, 176).hasDroppedSlots).isFalse()
        assertThat(cardAt(264, 220).hasDroppedSlots).isFalse()
    }

    @Test
    fun scrollabilityAndSlicing_scrollsOnHomeScreenAndSlicesElsewhere() {
        val inertItems =
            listOf(
                ListItem.Compact(
                    title = TemplateText("Featured"),
                    subtitle = TemplateText("10:30"),
                    action = itemAction,
                    style = ListItemStyle.Focused,
                ),
                ListItem.Compact(title = TemplateText("Inert 1"), subtitle = TemplateText("13:00")),
                ListItem.Compact(title = TemplateText("Inert 2"), subtitle = TemplateText("15:30")),
                ListItem.Divider(TemplateText("TOMORROW")),
                ListItem.Compact(title = TemplateText("Inert 3"), subtitle = TemplateText("11:00")),
                ListItem.Compact(title = TemplateText("Inert 4"), subtitle = TemplateText("14:00")),
            )
        val tappableItems = inertItems.map { item ->
            if (item is ListItem.Compact) {
                ListItem.Compact(
                    title = item.title,
                    subtitle = item.subtitle,
                    action = itemAction,
                    style = item.style,
                )
            } else {
                item
            }
        }

        // Home screen scrolls; XR slices.
        val scrollableTemplate =
            ListTemplate(
                title = TemplateText("Oct 6, TUE"),
                items = tappableItems,
                isScrollable = true,
            )
        val homeScrollable =
            (ListMatrixSelector.select(
                    scrollableTemplate,
                    AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(176, 132)),
                ) as MatrixCardContent)
                .hero as ItemList
        assertThat(homeScrollable.isScrollable).isTrue()
        assertThat(homeScrollable.items).hasSize(tappableItems.size)

        val xrSliced =
            (ListMatrixSelector.select(
                    scrollableTemplate,
                    AppWidgetSurface.XR.withDimensions(GlanceSurfaceSize(176, 132)),
                ) as MatrixCardContent)
                .hero as ItemList
        assertThat(xrSliced.isScrollable).isFalse()
        assertThat(xrSliced.items.size).isLessThan(tappableItems.size)

        // Inert rows fit more items than tappable rows; trailing dividers trim.
        val inertCard =
            ListMatrixSelector.select(
                ListTemplate(
                    title = TemplateText("Oct 6, TUE"),
                    items = inertItems,
                    isScrollable = false,
                ),
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(176, 264)),
            ) as MatrixCardContent
        val tappableCard =
            ListMatrixSelector.select(
                ListTemplate(
                    title = TemplateText("Oct 6, TUE"),
                    items = tappableItems,
                    isScrollable = false,
                ),
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(176, 264)),
            ) as MatrixCardContent

        val inertCount = (inertCard.hero as ItemList).items.size
        val tappableCount = (tappableCard.hero as ItemList).items.size
        assertThat(inertCount).isGreaterThan(tappableCount)
        assertThat((inertCard.hero as ItemList).items.last())
            .isNotInstanceOf(ListItem.Divider::class.java)
        assertThat((tappableCard.hero as ItemList).items.last())
            .isNotInstanceOf(ListItem.Divider::class.java)

        val tallCard =
            ListMatrixSelector.select(
                ListTemplate(
                    title = TemplateText("Oct 6, TUE"),
                    items = tappableItems,
                    isScrollable = false,
                ),
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(264, 352)),
            ) as MatrixCardContent
        assertThat((tallCard.hero as ItemList).items.size).isGreaterThan(tappableCount)

        // Divider-first list falls back to first content item under tight height.
        val dividerFirst =
            ListTemplate(
                title = TemplateText("Oct 6, TUE"),
                isScrollable = false,
                items =
                    listOf(
                        ListItem.Divider(TemplateText("TODAY")),
                        ListItem.DetailCard(
                            title = TemplateText("Long Note"),
                            body = TemplateText("Body content"),
                        ),
                    ),
            )
        val tightCard =
            ListMatrixSelector.select(
                dividerFirst,
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(176, 110)),
            ) as MatrixCardContent
        val tightItems = (tightCard.hero as ItemList).items
        assertThat(tightItems).hasSize(1)
        assertThat(tightItems.single()).isInstanceOf(ListItem.DetailCard::class.java)

        // Compact-pill W4 x H3 static Morning Brief fits both contained-trailing items, and
        // W3 x H4 static Calendar fits all 5 items (including TOMORROW + Out of Office).
        val morningBrief =
            ListTemplate(
                title = TemplateText("Morning Brief"),
                trailing = IconButton(icon = 201, contentDescription = "Refresh", contained = true),
                isScrollable = false,
                items =
                    listOf(
                        ListItem.Compact(
                            title = TemplateText("12 days"),
                            subtitle = TemplateText("Yosemite"),
                            trailingIcon = Icon(icon = 301, contained = true),
                            action = itemAction,
                            style = ListItemStyle.Focused,
                        ),
                        ListItem.Compact(
                            title = TemplateText("9 max"),
                            subtitle = TemplateText("UV index"),
                            trailingIcon = Icon(icon = 302, contained = true),
                            action = itemAction,
                        ),
                    ),
            )
        val briefW4H3 =
            ListMatrixSelector.select(
                morningBrief,
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(344, 176)),
            ) as MatrixCardContent
        assertThat((briefW4H3.hero as ItemList).items).hasSize(2)

        val calendarWithPill =
            ListTemplate(
                title = TemplateText("Oct 6, TUE"),
                trailing = IconButton(icon = 202, contentDescription = "Add", contained = true),
                isScrollable = false,
                items =
                    listOf(
                        ListItem.Compact(
                            title = TemplateText("Widget Weekly Sync"),
                            subtitle = TemplateText("10:30 - 11:30"),
                            tertiaryText = TemplateText("204-Phone-Room"),
                            action = itemAction,
                            style = ListItemStyle.Focused,
                        ),
                        ListItem.Compact(
                            title = TemplateText("Roadmap"),
                            subtitle = TemplateText("13:00"),
                        ),
                        ListItem.Compact(
                            title = TemplateText("Alignment"),
                            subtitle = TemplateText("15:30"),
                        ),
                        ListItem.Divider(TemplateText("TOMORROW")),
                        ListItem.Compact(
                            title = TemplateText("Out of Office"),
                            subtitle = TemplateText("16:30"),
                            style = ListItemStyle.Neutral,
                        ),
                    ),
            )
        val calW3H4 =
            ListMatrixSelector.select(
                calendarWithPill,
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(264, 264)),
            ) as MatrixCardContent
        assertThat((calW3H4.hero as ItemList).items).hasSize(5)

        val calW2H4 =
            ListMatrixSelector.select(
                calendarWithPill,
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(177, 264)),
            ) as MatrixCardContent
        assertThat((calW2H4.hero as ItemList).items).hasSize(5)

        // W1 x H4 static checklist reserves realistic wrapped heights for heading + stacked
        // checkboxes so the 3rd checkbox does not clip vertically.
        val checklist =
            ListTemplate(
                title = TemplateText("Keep"),
                isScrollable = false,
                items =
                    listOf(
                        ListItem.Compact(
                            title = TemplateText("Low-Knead Bread Recipe"),
                            style = ListItemStyle.Uncontained,
                        ),
                        ListItem.Checkbox(TemplateText("400g bread flour"), action = itemAction),
                        ListItem.Checkbox(TemplateText("8g salt"), action = itemAction),
                        ListItem.Checkbox(TemplateText("300g warm water"), action = itemAction),
                    ),
            )
        val chkW1H4 =
            ListMatrixSelector.select(
                checklist,
                AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(88, 264)),
            ) as MatrixCardContent
        assertThat((chkW1H4.hero as ItemList).items).hasSize(3)
    }

    @Test
    fun liveResizeSpec_staysInLockstepWithStaticSelectionAcrossCompactTiers() {
        val trailing = IconButton(icon = 501, contentDescription = "Refresh", contained = true)
        val actions = listOf(IconButton(icon = 502, contentDescription = "Add", contained = true))
        val templates =
            listOf(
                ListTemplate(
                    leading = Icon(icon = 101),
                    title = TemplateText("Oct 6, TUE"),
                    items = listOf(ListItem.Compact(title = TemplateText("Sync"))),
                ),
                ListTemplate(
                    title = TemplateText("Morning Brief"),
                    trailing = trailing,
                    items =
                        listOf(
                            ListItem.Compact(
                                title = TemplateText("12 days"),
                                trailingChip = Badge("Now"),
                            )
                        ),
                ),
                ListTemplate(
                    title = TemplateText("Keep"),
                    actions = actions,
                    items = listOf(ListItem.DetailCard(title = TemplateText("Material Next"))),
                ),
            )

        for (template in templates) {
            val h4 =
                ListMatrixSelector.select(
                    template,
                    AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(264, 220)),
                ) as MatrixCardContent
            val h1 =
                ListMatrixSelector.select(
                    template,
                    AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(264, 88)),
                ) as MatrixCardContent
            val w2 =
                ListMatrixSelector.select(
                    template,
                    AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(GlanceSurfaceSize(176, 220)),
                ) as MatrixCardContent
            val spec = checkNotNull(h4.liveResize)

            val h4EmitsHeader = h4.leading != null || h4.primary != null || h4.trailing != null
            val h1HasHeader = h1.leading != null || h1.primary != null || h1.trailing != null
            assertThat(spec.collapseHeaderInCompactHeight).isEqualTo(h4EmitsHeader && !h1HasHeader)

            if (h4.trailing != null && w2.trailing == null) {
                assertThat(spec.collapseHeaderTrailingBelowWidthDp)
                    .isEqualTo(RemoteComposeTierBreakpoints.W3_MIN_WIDTH_DP.dp)
            } else {
                assertThat(spec.collapseHeaderTrailingBelowWidthDp).isNull()
            }
        }
    }
}
