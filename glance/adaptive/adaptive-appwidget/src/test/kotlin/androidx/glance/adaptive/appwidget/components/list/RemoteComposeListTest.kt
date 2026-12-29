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

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.net.Uri
import androidx.compose.remote.core.operations.layout.modifiers.HostActionOperation
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteComposeActions
import androidx.glance.adaptive.appwidget.components.RenderedDocument
import androidx.glance.adaptive.appwidget.components.TEST_VECTOR_GLYPH
import androidx.glance.adaptive.appwidget.components.TestNoOpActionCallback
import androidx.glance.adaptive.appwidget.components.assertSemantics
import androidx.glance.adaptive.appwidget.components.captureAndRender
import androidx.glance.adaptive.appwidget.components.dpToPx
import androidx.glance.adaptive.appwidget.components.layoutChildren
import androidx.glance.adaptive.appwidget.components.resolvedHeight
import androidx.glance.adaptive.appwidget.components.resolvedWidth
import androidx.glance.adaptive.appwidget.components.toPx
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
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
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Tests for [ItemList.Content] in RemoteCompose. */
@Suppress("RestrictedApiAndroidX")
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK], qualifiers = "xhdpi")
class RemoteComposeListTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun allSubtypes_renderTextsActionsStrikethroughAndResolvedAccessibilitySemantics() = runTest {
        val openAction = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("keep://note/1"))
        val toggleAction = GlanceAdaptiveAction.CallbackAction<TestNoOpActionCallback>()
        val rendered =
            renderList(
                items = allSubtypeSampleListItems(openAction, toggleAction),
                widthDp = 264,
                heightDp = 640,
                isScrollable = true,
                showTertiaryText = true,
                widgetName = "list_test",
            )

        assertThat(rendered.texts())
            .containsAtLeast(
                "Team Sync",
                "10:30",
                "Conf Room 4B",
                "Now",
                "UV Index",
                "High",
                "TOMORROW",
                "Trip Notes",
                "Pack chargers and adapter",
                "Bread Recipe",
                "Bread flour",
                "Sea salt",
                "Water",
                "Yeast",
                "Buy milk",
                "Walk dog",
                "Read-only item",
            )
        assertThat(rendered.struckThroughTexts()).containsExactly("Sea salt", "Walk dog")

        // Verify the player's real accessibility applier resolves roles, states, and merged text
        // cleanly without ClickModifierOperation overwriting Checkbox or icon contentDescription
        // shadowing clickable row text.
        val teamSyncNode = rendered.accessibilityNodeContaining("Team Sync")
        teamSyncNode.assertSemantics(clickable = true, role = "Button", contentDescription = null)
        assertThat(teamSyncNode.text?.toString()).contains("Meeting")
        assertThat(teamSyncNode.text?.toString()).contains("10:30")
        assertThat(teamSyncNode.text?.toString()).contains("Conf Room 4B")
        assertThat(teamSyncNode.text?.toString()).contains("Now")

        val uvNode = rendered.accessibilityNodeContaining("UV Index")
        assertThat(uvNode.isClickable).isTrue()
        assertThat(uvNode.text?.toString()).contains("Sun")
        assertThat(uvNode.contentDescription).isNull()

        rendered
            .accessibilityNodeContaining("Buy milk")
            .assertSemantics(clickable = true, role = "Checkbox", state = "Not checked")
        rendered
            .accessibilityNodeContaining("Walk dog")
            .assertSemantics(clickable = true, role = "Checkbox", state = "Checked")
        rendered
            .accessibilityNodeContaining("Read-only item")
            .assertSemantics(clickable = false, role = "Checkbox", state = "Not checked")

        // Inert DetailCard inline checklist entries expose paired label + state per entry without
        // claiming an interactive Checkbox role.
        rendered
            .accessibilityNodeContaining("Bread flour")
            .assertSemantics(
                clickable = false,
                role = null,
                state = null,
                contentDescription = null,
                exactText = "Bread flour, Not checked",
            )
        rendered
            .accessibilityNodeContaining("Sea salt")
            .assertSemantics(
                clickable = false,
                role = null,
                state = null,
                contentDescription = null,
                exactText = "Sea salt, Checked",
            )

        // Clickable DetailCard merges inline entries in order into card text without shadowing
        // title via contentDescription, detaching stateDescription, or overwriting Button role.
        rendered
            .accessibilityNodeContaining("Packing List")
            .assertSemantics(
                clickable = true,
                role = "Button",
                state = null,
                contentDescription = null,
                exactText = "Packing List Passport, Checked Charger, Not checked",
            )
    }

    @Test
    fun defaultUncontainedInertAndInlineSubtitle_respectModesAndFullSubtitleCap() = runTest {
        // Default mode anchors the first item and collapses trailing items cleanly on shrink, while
        // inert Compact/DetailCard rows omit Button semantics and HostActionOperations.
        val defaultRendered =
            renderList(
                items =
                    listOf(
                        compactListItem("Anchored Row", subtitle = "09:00"),
                        detailCardListItem("Static Note", body = "Body line"),
                        compactListItem("Overflow Row", subtitle = "14:00"),
                    ),
                widgetName = "list_test",
            )
        assertThat(defaultRendered.texts())
            .containsAtLeast("Anchored Row", "Static Note", "Body line", "Overflow Row")
        assertThat(defaultRendered.hasButtonRole()).isFalse()
        assertThat(defaultRendered.operationsOfType<HostActionOperation>()).isEmpty()

        defaultRendered.resize(widthDp = 176, heightDp = 64)
        assertThat(defaultRendered.texts()).contains("Anchored Row")
        assertThat(defaultRendered.texts()).doesNotContain("Static Note")
        assertThat(defaultRendered.texts()).doesNotContain("Overflow Row")

        // Live grow back restores the previously collapsed trailing items cleanly after the
        // entire trailing RemoteCollapsibleColumn hit OVERRIDE_GONE.
        defaultRendered.resize(widthDp = 264, heightDp = 220)
        assertThat(defaultRendered.texts())
            .containsAtLeast("Anchored Row", "Static Note", "Overflow Row")

        // ListItemStyle.Uncontained renders stacked heading text cleanly with 4dp padding and no
        // container fill, suitable for a checklist heading above checkbox items.
        val uncontainedRendered =
            renderList(
                items =
                    listOf(
                        compactListItem(
                            "Low-Knead Bread Recipe",
                            style = ListItemStyle.Uncontained,
                        ),
                        checkboxListItem("400g bread flour"),
                    ),
                widthDp = 176,
                heightDp = 154,
                tiers = SizeTiers(WidthTier.W2, HeightTier.H3),
            )
        assertThat(uncontainedRendered.texts())
            .containsAtLeast("Low-Knead Bread Recipe", "400g bread flour")
        val uncontainedInner =
            uncontainedRendered
                .firstLayoutChild()
                .layoutChildren()
                .first()
                .layoutChildren()
                .single()
                .layoutChildren()
                .single()
        val expectedUncontainedPadPx = ListDefaults.UncontainedPadding.toPx(context)
        assertThat(uncontainedInner.paddingLeft).isWithin(1f).of(expectedUncontainedPadPx)
        assertThat(uncontainedInner.paddingTop).isWithin(1f).of(expectedUncontainedPadPx)

        // Live-shrinking a non-scrollable list with a leading Uncontained heading to H1 collapses
        // the heading and keeps the following checkbox anchored; growing back restores the heading.
        uncontainedRendered.resize(widthDp = 176, heightDp = 88)
        assertThat(uncontainedRendered.texts()).contains("400g bread flour")
        assertThat(uncontainedRendered.texts()).doesNotContain("Low-Knead Bread Recipe")

        uncontainedRendered.resize(widthDp = 176, heightDp = 154)
        assertThat(uncontainedRendered.texts())
            .containsAtLeast("Low-Knead Bread Recipe", "400g bread flour")

        // Inline Compact subtitle at W1 gets the full 34dp max width (the 8dp gap sits in a
        // sibling spacer rather than consuming width inside widthIn(max = 34dp)). Robolectric
        // measures ~1px per character, so use > 224 chars to exceed the W4 (112dp @ xhdpi) cap.
        val longSubtitle = "12:30 PM " + "A".repeat(260)
        val inlineRendered =
            renderList(
                items = listOf(compactListItem("Standup", subtitle = longSubtitle)),
                widthDp = 110,
                heightDp = 88,
                tiers = SizeTiers(WidthTier.W1, HeightTier.H1),
            )
        val subtitleText = inlineRendered.coreText(longSubtitle)
        val expectedCapPx = ListDefaults.compactSubtitleMaxWidth(WidthTier.W1).toPx(context)
        val pinchedCapPx =
            (ListDefaults.compactSubtitleMaxWidth(WidthTier.W1) - ListDefaults.InlineSubtitleGap)
                .toPx(context)
        assertThat(subtitleText.paddingRight).isEqualTo(0f)
        assertThat(subtitleText.width).isGreaterThan(pinchedCapPx + 1f)
        assertThat(subtitleText.width).isAtMost(expectedCapPx + 1f)

        // Inline Compact subtitle adapts live across all width tiers (W4 -> W3 -> W2 -> W1) on
        // shrink, and from W1 -> W2 -> W3 -> W4 on grow.
        val w1CapPx = ListDefaults.compactSubtitleMaxWidth(WidthTier.W1).toPx(context)
        val w2CapPx = ListDefaults.compactSubtitleMaxWidth(WidthTier.W2).toPx(context)
        val w3CapPx = ListDefaults.compactSubtitleMaxWidth(WidthTier.W3).toPx(context)
        val w4CapPx = ListDefaults.compactSubtitleMaxWidth(WidthTier.W4).toPx(context)

        val liveShrinkInline =
            renderList(
                items = listOf(compactListItem("Standup", subtitle = longSubtitle)),
                widthDp = 352,
                heightDp = 132,
                tiers = SizeTiers(WidthTier.W4, HeightTier.H2),
            )
        assertThat(liveShrinkInline.coreText(longSubtitle).width).isGreaterThan(w3CapPx + 1f)
        assertThat(liveShrinkInline.coreText(longSubtitle).width).isAtMost(w4CapPx + 1f)
        liveShrinkInline.resize(widthDp = 264, heightDp = 132)
        assertThat(liveShrinkInline.coreText(longSubtitle).resolvedWidth)
            .isGreaterThan(w2CapPx + 1f)
        assertThat(liveShrinkInline.coreText(longSubtitle).resolvedWidth).isAtMost(w3CapPx + 1f)
        liveShrinkInline.resize(widthDp = 176, heightDp = 132)
        assertThat(liveShrinkInline.coreText(longSubtitle).resolvedWidth)
            .isGreaterThan(w1CapPx + 1f)
        assertThat(liveShrinkInline.coreText(longSubtitle).resolvedWidth).isAtMost(w2CapPx + 1f)
        liveShrinkInline.resize(widthDp = 110, heightDp = 132)
        assertThat(liveShrinkInline.coreText(longSubtitle).resolvedWidth).isAtMost(w1CapPx + 1f)

        inlineRendered.resize(widthDp = 176, heightDp = 88)
        assertThat(inlineRendered.coreText(longSubtitle).resolvedWidth).isGreaterThan(w1CapPx + 1f)
        assertThat(inlineRendered.coreText(longSubtitle).resolvedWidth).isAtMost(w2CapPx + 1f)
        inlineRendered.resize(widthDp = 264, heightDp = 88)
        assertThat(inlineRendered.coreText(longSubtitle).resolvedWidth).isGreaterThan(w2CapPx + 1f)
        assertThat(inlineRendered.coreText(longSubtitle).resolvedWidth).isAtMost(w3CapPx + 1f)
        inlineRendered.resize(widthDp = 352, heightDp = 88)
        assertThat(inlineRendered.coreText(longSubtitle).resolvedWidth).isGreaterThan(w3CapPx + 1f)
        assertThat(inlineRendered.coreText(longSubtitle).resolvedWidth).isAtMost(w4CapPx + 1f)
    }

    @Test
    fun tappableRows_enforce48dpMinHeightWhileInertRowsStayCompact() = runTest {
        val openAction = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://item"))
        val toggleAction = GlanceAdaptiveAction.CallbackAction<TestNoOpActionCallback>()
        val minTappablePx = ListDefaults.MinTappableRowHeight.toPx(context)

        val tappableCompact =
            renderList(
                items =
                    listOf(
                        compactListItem("Tappable Event", subtitle = "13:00", action = openAction)
                    ),
                widgetName = "list_test",
            )
        assertThat(tappableCompact.firstLayoutChild().layoutChildren().single().resolvedHeight)
            .isAtLeast(minTappablePx - 1f)

        val inertCompact =
            renderList(
                items = listOf(compactListItem("Read-only Event", subtitle = "13:00")),
                widgetName = "list_test",
            )
        assertThat(inertCompact.firstLayoutChild().layoutChildren().single().resolvedHeight)
            .isLessThan(minTappablePx)

        val tappableCheckbox =
            renderList(
                items = listOf(checkboxListItem("400g bread flour", action = toggleAction)),
                widgetName = "list_test",
            )
        assertThat(tappableCheckbox.firstLayoutChild().layoutChildren().single().resolvedHeight)
            .isAtLeast(minTappablePx - 1f)

        val inertCheckbox =
            renderList(
                items = listOf(checkboxListItem("Read-only ingredient")),
                widgetName = "list_test",
            )
        assertThat(inertCheckbox.firstLayoutChild().layoutChildren().single().resolvedHeight)
            .isLessThan(minTappablePx)

        val tappableDetailCard =
            renderList(
                items = listOf(detailCardListItem("Short Note", action = openAction)),
                widgetName = "list_test",
            )
        assertThat(tappableDetailCard.firstLayoutChild().layoutChildren().single().resolvedHeight)
            .isAtLeast(minTappablePx - 1f)
    }

    @Test
    fun nonScrollableDividerFirst_collapsesLeadingDividerAtH1AndRestoresOnGrow() = runTest {
        val items =
            listOf(
                ListItem.Divider(TemplateText("TODAY")),
                compactListItem("First Event", subtitle = "09:00", style = ListItemStyle.Focused),
                compactListItem("Second Event", subtitle = "11:00"),
            )

        val rendered = renderList(items = items, layoutMode = ItemListLayoutMode.Default)
        assertThat(rendered.texts()).containsAtLeast("TODAY", "First Event", "Second Event")

        rendered.resize(widthDp = 176, heightDp = 88)
        assertThat(rendered.texts()).contains("First Event")
        assertThat(rendered.texts()).doesNotContain("TODAY")

        rendered.resize(widthDp = 264, heightDp = 220)
        assertThat(rendered.texts()).containsAtLeast("TODAY", "First Event", "Second Event")
    }

    @Test
    fun scrollableList_dividerFirstAnchorsFirstContentInH1AndShowsTertiaryText() = runTest {
        val rendered =
            renderList(
                items =
                    listOf(
                        ListItem.Divider(TemplateText("TODAY")),
                        compactListItem(
                            "First Meeting",
                            subtitle = "09:00",
                            tertiaryText = "Room 101",
                            style = ListItemStyle.Focused,
                        ),
                        compactListItem("Second Meeting", subtitle = "11:00"),
                    ),
                isScrollable = true,
                showTertiaryText = true,
            )
        assertThat(rendered.texts())
            .containsAtLeast("TODAY", "First Meeting", "Room 101", "Second Meeting")

        // Live shrink into H1 (< 110dp): divider, tertiary line, and second item collapse while
        // the first content item stays visible.
        rendered.resize(widthDp = 176, heightDp = 88)
        assertThat(rendered.texts()).contains("First Meeting")
        assertThat(rendered.texts()).doesNotContain("TODAY")
        assertThat(rendered.texts()).doesNotContain("Room 101")
        assertThat(rendered.texts()).doesNotContain("Second Meeting")
    }

    @Test
    fun scrollableCheckboxList_collapsesToSingleRowInH1AndRestoresOnGrow() = runTest {
        val rendered =
            renderList(
                items =
                    listOf(
                        checkboxListItem("Item A"),
                        checkboxListItem("Item B"),
                        checkboxListItem("Item C", isChecked = true),
                    ),
                isScrollable = true,
            )
        rendered.resize(widthDp = 176, heightDp = 88)
        assertThat(rendered.texts()).containsExactly("Item A")

        rendered.resize(widthDp = 176, heightDp = 176)
        assertThat(rendered.texts()).containsAtLeast("Item A", "Item B", "Item C")

        // Stacked Focused item places trailingChip inline in MetaRow and collapses it at W1.
        val focusedWithChip =
            renderList(
                items =
                    listOf(
                        compactListItem(
                            "Widget Weekly Sync",
                            subtitle = "10:30 - 11:30",
                            trailingChip = Badge("Now"),
                            style = ListItemStyle.Focused,
                        )
                    )
            )
        assertThat(focusedWithChip.texts())
            .containsAtLeast("10:30 - 11:30", "Now", "Widget Weekly Sync")
        focusedWithChip.resize(widthDp = 110, heightDp = 220)
        assertThat(focusedWithChip.texts()).doesNotContain("Now")
        focusedWithChip.resize(widthDp = 264, heightDp = 220)
        assertThat(focusedWithChip.texts()).contains("Now")

        // W1 checkbox renders stacked pill cleanly; ExpandSingle checkbox fills compact H1 card.
        val narrowCheckbox =
            renderList(
                items = listOf(checkboxListItem("400g bread flour")),
                tiers = SizeTiers(WidthTier.W1, HeightTier.H4),
                widthDp = 110,
                heightDp = 220,
            )
        assertThat(narrowCheckbox.texts()).containsExactly("400g bread flour")

        val expandedCheckbox =
            renderList(
                items = listOf(checkboxListItem("400g bread flour")),
                layoutMode = ItemListLayoutMode.ExpandSingle,
                tiers = SizeTiers(WidthTier.W2, HeightTier.H1),
                widthDp = 176,
                heightDp = 88,
            )
        assertThat(expandedCheckbox.texts()).containsExactly("400g bread flour")
    }

    @Test
    fun focusedWithMetaChip_rendersTertiaryLineOnFrame1AndAdaptsToLiveResize() = runTest {
        // Focused item with an inline MetaRow chip and no leading icon evaluates the chip's
        // showAccessoriesInWidth modifier deeper in the tree than CompactTertiaryLine; hoisting
        // showAccessoriesInWidth keeps the tertiary line visible on Frame 1 across scrollable and
        // static layouts while still collapsing live at W1 / below H3.
        val calendarLead =
            listOf(
                compactListItem(
                    "Widget Weekly Sync",
                    subtitle = "10:30 - 11:30",
                    tertiaryText = "204-Phone-Room",
                    tertiaryIcon = Icon(TEST_VECTOR_GLYPH),
                    trailingChip = Badge("Now"),
                    style = ListItemStyle.Focused,
                )
            )
        for ((widthDp, heightDp, tiers) in
            listOf(
                Triple(344, 264, SizeTiers(WidthTier.W4, HeightTier.H4)),
                Triple(264, 176, SizeTiers(WidthTier.W3, HeightTier.H3)),
                Triple(176, 264, SizeTiers(WidthTier.W2, HeightTier.H4)),
            )) {
            val scrollable =
                renderList(
                    items = calendarLead,
                    widthDp = widthDp,
                    heightDp = heightDp,
                    tiers = tiers,
                    isScrollable = true,
                    showTertiaryText = true,
                )
            assertThat(scrollable.texts()).contains("204-Phone-Room")
            val tertiary = scrollable.coreText("204-Phone-Room")
            assertThat(tertiary.isGone).isFalse()
            assertThat(tertiary.height).isGreaterThan(0f)
        }

        val staticCalendar =
            renderList(
                items = calendarLead,
                widthDp = 344,
                heightDp = 264,
                tiers = SizeTiers(WidthTier.W4, HeightTier.H4),
                isScrollable = false,
                showTertiaryText = true,
            )
        assertThat(staticCalendar.texts()).contains("204-Phone-Room")
        assertThat(staticCalendar.coreText("204-Phone-Room").height).isGreaterThan(0f)
        staticCalendar.resize(widthDp = 110, heightDp = 264)
        assertThat(staticCalendar.texts()).doesNotContain("204-Phone-Room")
        assertThat(staticCalendar.texts()).doesNotContain("Now")
        staticCalendar.resize(widthDp = 176, heightDp = 132)
        assertThat(staticCalendar.texts()).contains("Now")
        assertThat(staticCalendar.texts()).doesNotContain("204-Phone-Room")
        staticCalendar.resize(widthDp = 176, heightDp = 176)
        assertThat(staticCalendar.texts()).containsAtLeast("Now", "204-Phone-Room")

        // Non-scrollable list with a leading Uncontained heading that collapses to GONE in H1
        // still updates showAccessoriesInWidth for the anchored Compact row when resized to W1.
        val headingThenCompact =
            renderList(
                items =
                    listOf(
                        compactListItem(
                            "Upcoming",
                            style = ListItemStyle.Uncontained,
                        ),
                        compactListItem(
                            "Team Sync",
                            subtitle = "10:30",
                            trailingChip = Badge("Now"),
                            style = ListItemStyle.Focused,
                        ),
                    ),
                widthDp = 264,
                heightDp = 176,
                tiers = SizeTiers(WidthTier.W3, HeightTier.H3),
                isScrollable = false,
            )
        headingThenCompact.resize(widthDp = 264, heightDp = 88)
        assertThat(headingThenCompact.texts()).containsAtLeast("Team Sync", "Now")
        assertThat(headingThenCompact.texts()).doesNotContain("Upcoming")
        headingThenCompact.resize(widthDp = 110, heightDp = 88)
        assertThat(headingThenCompact.texts()).contains("Team Sync")
        assertThat(headingThenCompact.texts()).doesNotContain("Now")
        headingThenCompact.resize(widthDp = 264, heightDp = 176)
        assertThat(headingThenCompact.texts()).containsAtLeast("Upcoming", "Team Sync", "Now")
    }

    @Test
    fun narrowWidth_collapsesLeadingTrailingAndTertiaryIconWhileKeepingTertiaryTextAtH3() =
        runTest {
            val rendered =
                renderList(
                    items =
                        listOf(
                            compactListItem(
                                "Out of office",
                                subtitle = "All day",
                                tertiaryText = "Room 4B",
                                tertiaryIcon = Icon(TEST_VECTOR_GLYPH),
                                leadingIcon = Icon(TEST_VECTOR_GLYPH, "OOO Icon"),
                                trailingChip = Badge("Away"),
                                style = ListItemStyle.Neutral,
                            )
                        ),
                    layoutMode = ItemListLayoutMode.ExpandSingle,
                    showTertiaryText = true,
                )
            val standardPaddingPx = ListDefaults.ItemHorizontalPadding.toPx(context)
            val narrowCompactPaddingPx = ListDefaults.NarrowCompactHorizontalPadding.toPx(context)
            fun singleExpandedRow() =
                rendered.firstLayoutChild().layoutChildren().single().layoutChildren().single()

            assertThat(rendered.texts()).containsAtLeast("Out of office", "Away", "Room 4B")
            assertThat(rendered.hasAccessibilityDescription("OOO Icon")).isTrue()
            assertThat(singleExpandedRow().paddingLeft).isWithin(1f).of(standardPaddingPx)
            assertThat(singleExpandedRow().paddingRight).isWithin(1f).of(standardPaddingPx)

            // Shrinking horizontally into W1 (< 132dp) hides leading icon, trailing badge, and
            // tertiary line, and compacts horizontal padding to 6dp.
            rendered.resize(widthDp = 110, heightDp = 220)
            assertThat(rendered.texts()).contains("Out of office")
            assertThat(rendered.texts()).doesNotContain("Away")
            assertThat(rendered.texts()).doesNotContain("Room 4B")
            assertThat(rendered.hasAccessibilityDescription("OOO Icon")).isFalse()
            assertThat(singleExpandedRow().paddingLeft).isWithin(1f).of(narrowCompactPaddingPx)
            assertThat(singleExpandedRow().paddingRight).isWithin(1f).of(narrowCompactPaddingPx)

            // Shrinking below H3 (< 154dp) at W2+ restores accessories while keeping tertiary text
            // hidden.
            rendered.resize(widthDp = 176, heightDp = 132)
            assertThat(rendered.texts()).containsAtLeast("Out of office", "Away")
            assertThat(rendered.texts()).doesNotContain("Room 4B")
            assertThat(rendered.hasAccessibilityDescription("OOO Icon")).isTrue()

            // Growing to W2 x H3 restores tertiary text too.
            rendered.resize(widthDp = 176, heightDp = 176)
            assertThat(rendered.texts()).containsAtLeast("Out of office", "Away", "Room 4B")
            assertThat(rendered.hasAccessibilityDescription("OOO Icon")).isTrue()

            // Live grow back into W3/H4 restores accessories and 12dp horizontal padding.
            rendered.resize(widthDp = 264, heightDp = 220)
            assertThat(rendered.texts()).containsAtLeast("Out of office", "Away", "Room 4B")
            assertThat(rendered.hasAccessibilityDescription("OOO Icon")).isTrue()
            assertThat(singleExpandedRow().paddingLeft).isWithin(1f).of(standardPaddingPx)
            assertThat(singleExpandedRow().paddingRight).isWithin(1f).of(standardPaddingPx)

            // Default mode Featured row compacts horizontal (14dp -> 7dp) and vertical (8dp -> 6dp)
            // padding live across W3 <-> W1, and renders outlined rows cleanly.
            val featuredPaddingPx = ListDefaults.FeaturedHorizontalPadding.toPx(context)
            val narrowFeaturedPaddingPx = ListDefaults.NarrowFeaturedHorizontalPadding.toPx(context)
            val defaultMode =
                renderList(
                    items =
                        listOf(
                            compactListItem(
                                "Default Lead",
                                subtitle = "10:00",
                                leadingIcon = Icon(TEST_VECTOR_GLYPH, "Lead Icon"),
                                style = ListItemStyle.Focused,
                            ),
                            compactListItem(
                                "Outlined Row",
                                subtitle = "11:00",
                                style = ListItemStyle.Outlined,
                            ),
                        ),
                    layoutMode = ItemListLayoutMode.Default,
                )
            fun firstDefaultRowInner() =
                defaultMode.firstLayoutChild().layoutChildren().first().layoutChildren().single()

            assertThat(defaultMode.texts()).containsAtLeast("Default Lead", "Outlined Row")
            assertThat(defaultMode.hasAccessibilityDescription("Lead Icon")).isTrue()
            assertThat(firstDefaultRowInner().paddingLeft).isWithin(1f).of(featuredPaddingPx)
            assertThat(firstDefaultRowInner().paddingTop).isWithin(1f).of(8.dpToPx(context))

            defaultMode.resize(widthDp = 110, heightDp = 154)
            assertThat(defaultMode.hasAccessibilityDescription("Lead Icon")).isFalse()
            assertThat(firstDefaultRowInner().paddingLeft).isWithin(1f).of(narrowFeaturedPaddingPx)
            assertThat(firstDefaultRowInner().paddingTop).isWithin(1f).of(6.dpToPx(context))

            defaultMode.resize(widthDp = 264, heightDp = 220)
            assertThat(defaultMode.hasAccessibilityDescription("Lead Icon")).isTrue()
            assertThat(firstDefaultRowInner().paddingLeft).isWithin(1f).of(featuredPaddingPx)
            assertThat(firstDefaultRowInner().paddingTop).isWithin(1f).of(8.dpToPx(context))
        }

    @Test
    fun containedTrailing_matchesRemoteViewsPaddingAndStaysOmittedWhenCapturedAtW1() = runTest {
        // Focused row with contained trailing icon gives contained-trailing padding precedence at
        // W2+ (12dp start / 10dp end / 6dp vertical) and uses symmetric narrow focused padding
        // (7dp / 7dp / 6dp) on live shrink into W1.
        val wideContained =
            renderList(
                items =
                    listOf(
                        compactListItem(
                            "12 days",
                            subtitle = "Yosemite trip",
                            trailingIcon = Icon(TEST_VECTOR_GLYPH, "Trip", contained = true),
                            style = ListItemStyle.Focused,
                        )
                    ),
                widthDp = 264,
                heightDp = 220,
                tiers = SizeTiers(WidthTier.W3, HeightTier.H4),
            )
        fun wideRowInner() =
            wideContained.firstLayoutChild().layoutChildren().single().layoutChildren().single()

        assertThat(wideContained.hasAccessibilityDescription("Trip")).isTrue()
        assertThat(wideRowInner().paddingLeft)
            .isWithin(1f)
            .of(ListDefaults.ItemHorizontalPadding.toPx(context))
        assertThat(wideRowInner().paddingRight).isWithin(1f).of(10.dpToPx(context))
        assertThat(wideRowInner().paddingTop).isWithin(1f).of(6.dpToPx(context))
        assertThat(wideRowInner().paddingBottom).isWithin(1f).of(6.dpToPx(context))

        wideContained.resize(widthDp = 110, heightDp = 220)
        assertThat(wideContained.hasAccessibilityDescription("Trip")).isFalse()
        assertThat(wideRowInner().paddingLeft)
            .isWithin(1f)
            .of(ListDefaults.NarrowFeaturedHorizontalPadding.toPx(context))
        assertThat(wideRowInner().paddingRight)
            .isWithin(1f)
            .of(ListDefaults.NarrowFeaturedHorizontalPadding.toPx(context))
        assertThat(wideRowInner().paddingTop).isWithin(1f).of(6.dpToPx(context))
        assertThat(wideRowInner().paddingBottom).isWithin(1f).of(6.dpToPx(context))

        wideContained.resize(widthDp = 264, heightDp = 220)
        assertThat(wideContained.hasAccessibilityDescription("Trip")).isTrue()
        assertThat(wideRowInner().paddingLeft)
            .isWithin(1f)
            .of(ListDefaults.ItemHorizontalPadding.toPx(context))
        assertThat(wideRowInner().paddingRight).isWithin(1f).of(10.dpToPx(context))
        assertThat(wideRowInner().paddingTop).isWithin(1f).of(6.dpToPx(context))

        // Captured at W1, hasContainedTrailing is false so contained trailing circles stay omitted
        // on live-grow to W2+ (avoiding a 40dp circle beside an inline 11sp row), while uncontained
        // trailing icons still live-restore cleanly.
        val narrowCaptured =
            renderList(
                items =
                    listOf(
                        compactListItem(
                            "9 max",
                            subtitle = "UV index",
                            trailingIcon = Icon(TEST_VECTOR_GLYPH, "Sun", contained = true),
                            style = ListItemStyle.Default,
                        ),
                        compactListItem(
                            "Design Review",
                            subtitle = "19:00",
                            trailingIcon = Icon(TEST_VECTOR_GLYPH, "Video", contained = false),
                            style = ListItemStyle.Default,
                        ),
                    ),
                widthDp = 110,
                heightDp = 220,
                tiers = SizeTiers(WidthTier.W1, HeightTier.H4),
            )
        assertThat(narrowCaptured.hasAccessibilityDescription("Sun")).isFalse()
        assertThat(narrowCaptured.hasAccessibilityDescription("Video")).isFalse()

        narrowCaptured.resize(widthDp = 264, heightDp = 220)
        assertThat(narrowCaptured.hasAccessibilityDescription("Sun")).isFalse()
        assertThat(narrowCaptured.hasAccessibilityDescription("Video")).isTrue()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun itemCards_clipCornersUsingSystemInnerRadiusAndFallback() = runTest {
        assertThat(
                context.resources.getDimension(
                    R.dimen.glance_adaptive_appwidget_remoteviews_inner_corner_radius
                )
            )
            .isWithin(0.5f)
            .of(context.resources.getDimension(android.R.dimen.system_app_widget_inner_radius))

        val density = context.resources.displayMetrics.density
        val compactStyles =
            listOf(
                ListItemStyle.Default,
                ListItemStyle.Focused,
                ListItemStyle.Neutral,
                ListItemStyle.Outlined,
            )
        for (style in compactStyles) {
            val item = listOf(compactListItem("Item", style = style))
            val rounded =
                renderList(
                    items = item,
                    widthDp = 176,
                    heightDp = 88,
                    layoutMode = ItemListLayoutMode.ExpandSingle,
                    captureContext = contextWithInnerCornerRadius(20f * density),
                )
            val sharp =
                renderList(
                    items = item,
                    widthDp = 176,
                    heightDp = 88,
                    layoutMode = ItemListLayoutMode.ExpandSingle,
                    captureContext = contextWithInnerCornerRadius(1f * density),
                )
            // At xhdpi (2.0), pixel (4, 4) lies outside a 20 dp (40 px) corner arc but inside a
            // 1 dp (2 px) corner arc.
            assertThat(rounded.bitmap.getPixel(4, 4)).isEqualTo(0)
            assertThat(sharp.bitmap.getPixel(4, 4)).isNotEqualTo(0)
        }

        for (style in listOf(ListItemStyle.Default, ListItemStyle.Outlined)) {
            val detail =
                listOf(
                    ListItem.DetailCard(
                        title = TemplateText("Notes"),
                        body = TemplateText("Details"),
                        style = style,
                    )
                )
            val rounded =
                renderList(
                    items = detail,
                    widthDp = 176,
                    heightDp = 88,
                    layoutMode = ItemListLayoutMode.ExpandSingle,
                    captureContext = contextWithInnerCornerRadius(20f * density),
                )
            val sharp =
                renderList(
                    items = detail,
                    widthDp = 176,
                    heightDp = 88,
                    layoutMode = ItemListLayoutMode.ExpandSingle,
                    captureContext = contextWithInnerCornerRadius(1f * density),
                )
            assertThat(rounded.bitmap.getPixel(4, 4)).isEqualTo(0)
            assertThat(sharp.bitmap.getPixel(4, 4)).isNotEqualTo(0)
        }

        // When the resolved inner corner radius is unavailable (0), fall back to
        // ListDefaults.ItemCornerRadius (16 dp = 32 px at xhdpi): (8, 8) lies outside a 32 px
        // arc while (12, 12) lies inside it.
        val fallback =
            renderList(
                items = listOf(compactListItem("Fallback", style = ListItemStyle.Default)),
                widthDp = 176,
                heightDp = 88,
                layoutMode = ItemListLayoutMode.ExpandSingle,
                captureContext = contextWithInnerCornerRadius(0f),
            )
        assertThat(fallback.bitmap.getPixel(8, 8)).isEqualTo(0)
        assertThat(fallback.bitmap.getPixel(12, 12)).isNotEqualTo(0)
    }

    private suspend fun renderList(
        items: List<ListItem>,
        widthDp: Int = 264,
        heightDp: Int = 220,
        tiers: SizeTiers = SizeTiers(WidthTier.W3, HeightTier.H4),
        isScrollable: Boolean = false,
        layoutMode: ItemListLayoutMode = ItemListLayoutMode.Default,
        showTertiaryText: Boolean = false,
        widgetName: String? = null,
        captureContext: Context = context,
    ): RenderedDocument {
        val list =
            ItemList(
                items = items,
                isScrollable = isScrollable,
                showTertiaryText = showTertiaryText,
                layoutMode = layoutMode,
            )
        return captureAndRender(
            context = context,
            widthDp = widthDp,
            heightDp = heightDp,
            captureContext = captureContext,
        ) {
            list.Content(taps = RemoteComposeActions(widgetName = widgetName), tiers = tiers)
        }
    }

    private fun contextWithInnerCornerRadius(radiusPx: Float): Context =
        object : ContextWrapper(context) {
            @Suppress("DEPRECATION")
            private val wrappedResources =
                object :
                    Resources(
                        context.resources.assets,
                        context.resources.displayMetrics,
                        context.resources.configuration,
                    ) {
                    override fun getDimension(id: Int): Float =
                        if (
                            id == R.dimen.glance_adaptive_appwidget_remoteviews_inner_corner_radius
                        ) {
                            radiusPx
                        } else {
                            context.resources.getDimension(id)
                        }
                }

            override fun getResources(): Resources = wrappedResources
        }
}
