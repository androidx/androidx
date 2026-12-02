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

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.net.Uri
import android.os.Build
import android.os.LocaleList
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteViewsActions
import androidx.glance.adaptive.appwidget.components.density
import androidx.glance.adaptive.appwidget.components.icon.buildRemoteViews
import androidx.glance.adaptive.appwidget.components.toPx
import androidx.glance.adaptive.appwidget.matrix.MatrixCardContent
import androidx.glance.adaptive.appwidget.matrix.remoteviews.RemoteViewsMatrixRenderer
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.action.GlanceAdaptiveActionCallback
import androidx.glance.adaptive.core.selection.Dimensions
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
import androidx.glance.adaptive.core.templates.list.ListTemplate
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import java.util.Locale
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
class RemoteViewsListTest {

    private lateinit var context: Context
    private lateinit var taps: RemoteViewsActions

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        taps = RemoteViewsActions(context, widgetName = "test_list_widget")
        AdaptiveListRemoteViewsService.clearForTesting()
    }

    @After
    fun tearDown() {
        AdaptiveListRemoteViewsService.clearForTesting()
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
    @Test
    fun staticList_rendersAllFourSubtypesAndAppliesStrikethrough() {
        val list =
            ItemList(
                items =
                    listOf(
                        ListItem.Compact(
                            title = TemplateText("Widget Weekly Sync"),
                            subtitle = TemplateText("10:30 - 11:30"),
                            tertiaryText = TemplateText("204-Phone-Room"),
                            tertiaryIcon =
                                Icon(R.drawable.glance_adaptive_appwidget_ic_checkbox_checked),
                            action = LAUNCH_ACTION,
                            style = ListItemStyle.Focused,
                        ),
                        ListItem.Divider(TemplateText("TOMORROW")),
                        ListItem.Compact(
                            title = TemplateText("Weekly Budget Review", isStruckThrough = true),
                            subtitle = TemplateText("14:00"),
                            trailingChip = Badge("Declined"),
                            style = ListItemStyle.Outlined,
                        ),
                        ListItem.Checkbox(
                            title = TemplateText("Fine sea salt", isStruckThrough = true),
                            isChecked = true,
                            action = CALLBACK_ACTION,
                        ),
                        ListItem.DetailCard(
                            title = TemplateText("Low-Knead Bread"),
                            checklistItems =
                                listOf(
                                    ListItem.DetailCard.ChecklistEntry(TemplateText("Flour")),
                                    ListItem.DetailCard.ChecklistEntry(
                                        TemplateText("Salt", isStruckThrough = true),
                                        isChecked = true,
                                    ),
                                    ListItem.DetailCard.ChecklistEntry(TemplateText("Water")),
                                    ListItem.DetailCard.ChecklistEntry(TemplateText("Yeast")),
                                ),
                            action = LAUNCH_ACTION,
                        ),
                    ),
                showTertiaryText = true,
            )

        val root = inflate(list.buildRemoteViews(taps, SizeTiers(WidthTier.W3, HeightTier.H4)))
        val rows = collectListRows(root)
        assertThat(rows).hasSize(5)

        // Row 0: Focused Compact with tertiary text + tertiary icon.
        val row0 = rows[0]
        assertThat(
                row0
                    .findViewById<TextView>(
                        R.id.glance_adaptive_appwidget_remoteviews_list_item_title
                    )
                    .text
                    .toString()
            )
            .isEqualTo("Widget Weekly Sync")
        assertThat(
                row0
                    .findViewById<View>(
                        R.id.glance_adaptive_appwidget_remoteviews_list_item_tertiary_row
                    )
                    .visibility
            )
            .isEqualTo(View.VISIBLE)
        assertThat(
                row0
                    .findViewById<View>(
                        R.id.glance_adaptive_appwidget_remoteviews_list_item_tertiary_icon
                    )
                    .visibility
            )
            .isEqualTo(View.VISIBLE)
        assertThat(row0.hasOnClickListeners()).isTrue()

        // Row 1: Non-clickable Divider.
        assertThat(
                rows[1]
                    .findViewById<TextView>(
                        R.id.glance_adaptive_appwidget_remoteviews_list_item_title
                    )
                    .text
                    .toString()
            )
            .isEqualTo("TOMORROW")
        assertThat(rows[1].hasOnClickListeners()).isFalse()

        // Row 2: Struck-through Compact item with trailing badge.
        val row2Title =
            rows[2]
                .findViewById<TextView>(R.id.glance_adaptive_appwidget_remoteviews_list_item_title)
                .text
        assertThat(
                (row2Title as Spanned).getSpans(0, row2Title.length, StrikethroughSpan::class.java)
            )
            .isNotEmpty()

        // Row 3: Checked Checkbox with TalkBack state description.
        assertThat(rows[3].stateDescription?.toString())
            .isEqualTo(context.getString(R.string.glance_adaptive_appwidget_checkbox_checked))
        assertThat(rows[3].hasOnClickListeners()).isTrue()

        // Row 4: DetailCard renders up to 4 static inline check rows (no nested RemoteViews)
        // with per-entry TalkBack checked/unchecked descriptions.
        val row4 = rows[4]
        assertThat(
                row4
                    .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_list_check_row_0)
                    .visibility
            )
            .isEqualTo(View.VISIBLE)
        assertThat(
                row4
                    .findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_list_check_row_3)
                    .visibility
            )
            .isEqualTo(View.VISIBLE)
        val inlineTitle0 =
            row4.findViewById<TextView>(
                R.id.glance_adaptive_appwidget_remoteviews_list_check_title_0
            )
        val inlineTitle1 =
            row4.findViewById<TextView>(
                R.id.glance_adaptive_appwidget_remoteviews_list_check_title_1
            )
        val inlineTitle3 =
            row4.findViewById<TextView>(
                R.id.glance_adaptive_appwidget_remoteviews_list_check_title_3
            )
        assertThat(row4.hasOnClickListeners()).isTrue()
        assertThat(inlineTitle0.text.toString()).isEqualTo("Flour")
        assertThat(inlineTitle0.contentDescription?.toString()).isEqualTo("Flour, Not checked")
        assertThat(inlineTitle1.text.toString()).isEqualTo("Salt")
        assertThat(inlineTitle1.contentDescription?.toString()).isEqualTo("Salt, Checked")
        assertThat(inlineTitle3.text.toString()).isEqualTo("Yeast")
        assertThat(inlineTitle3.contentDescription?.toString()).isEqualTo("Yeast, Not checked")
    }

    @Test
    fun dividerFirstList_showsTertiaryIconOnFirstNonFocusedContentItem() {
        val list =
            ItemList(
                items =
                    listOf(
                        ListItem.Divider(TemplateText("TODAY")),
                        ListItem.Compact(
                            title = TemplateText("Standup"),
                            tertiaryText = TemplateText("Room 204"),
                            tertiaryIcon =
                                Icon(R.drawable.glance_adaptive_appwidget_ic_checkbox_checked),
                            style = ListItemStyle.Default,
                        ),
                    ),
                showTertiaryText = true,
            )

        val rows =
            collectListRows(
                inflate(list.buildRemoteViews(taps, SizeTiers(WidthTier.W3, HeightTier.H3)))
            )
        assertThat(rows).hasSize(2)
        val firstEvent = rows[1]
        assertThat(
                firstEvent
                    .findViewById<View>(
                        R.id.glance_adaptive_appwidget_remoteviews_list_item_tertiary_row
                    )
                    .visibility
            )
            .isEqualTo(View.VISIBLE)
        assertThat(
                firstEvent
                    .findViewById<ImageView>(
                        R.id.glance_adaptive_appwidget_remoteviews_list_item_tertiary_icon
                    )
                    .visibility
            )
            .isEqualTo(View.VISIBLE)
        assertThat(
                firstEvent
                    .findViewById<TextView>(
                        R.id.glance_adaptive_appwidget_remoteviews_list_item_tertiary
                    )
                    .text
                    .toString()
            )
            .isEqualTo("Room 204")
    }

    @Test
    fun layoutModes_expandSingleAndExpandFeaturedApplyLayoutWeightAndTwoLineTitles() {
        val expandSingleCompact =
            ItemList(
                items =
                    listOf(
                        ListItem.Compact(
                            title = TemplateText("Only Event"),
                            style = ListItemStyle.Default,
                        )
                    ),
                layoutMode = ItemListLayoutMode.ExpandSingle,
            )
        val singleRow =
            collectListRows(
                    inflate(
                        expandSingleCompact.buildRemoteViews(
                            taps,
                            SizeTiers(WidthTier.W2, HeightTier.H1),
                        )
                    )
                )
                .single()
        val singleParams = singleRow.layoutParams as LinearLayout.LayoutParams
        assertThat(singleParams.height).isEqualTo(0)
        assertThat(singleParams.weight).isEqualTo(1f)
        assertThat(
                singleRow
                    .findViewById<TextView>(
                        R.id.glance_adaptive_appwidget_remoteviews_list_item_title
                    )
                    .maxLines
            )
            .isEqualTo(2)

        val expandSingleDetail =
            ItemList(
                items =
                    listOf(
                        ListItem.DetailCard(
                            title = TemplateText("Material Next"),
                            body = TemplateText("Details"),
                        )
                    ),
                layoutMode = ItemListLayoutMode.ExpandSingle,
            )
        val detailRow =
            collectListRows(
                    inflate(
                        expandSingleDetail.buildRemoteViews(
                            taps,
                            SizeTiers(WidthTier.W3, HeightTier.H1),
                        )
                    )
                )
                .single()
        val detailParams = detailRow.layoutParams as LinearLayout.LayoutParams
        assertThat(detailParams.height).isEqualTo(0)
        assertThat(detailParams.weight).isEqualTo(1f)
        assertThat(
                detailRow
                    .findViewById<TextView>(
                        R.id.glance_adaptive_appwidget_remoteviews_list_detail_card_body
                    )
                    .maxLines
            )
            .isEqualTo(4)

        val expandFeatured =
            ItemList(
                items =
                    listOf(
                        ListItem.Compact(
                            title = TemplateText("Hero"),
                            style = ListItemStyle.Focused,
                        ),
                        ListItem.Compact(title = TemplateText("Secondary")),
                    ),
                layoutMode = ItemListLayoutMode.ExpandFeatured,
            )
        val featuredRows =
            collectListRows(
                inflate(
                    expandFeatured.buildRemoteViews(taps, SizeTiers(WidthTier.W2, HeightTier.H3))
                )
            )
        assertThat((featuredRows[0].layoutParams as LinearLayout.LayoutParams).weight).isEqualTo(1f)
        assertThat(
                featuredRows[0]
                    .findViewById<TextView>(
                        R.id.glance_adaptive_appwidget_remoteviews_list_item_title
                    )
                    .maxLines
            )
            .isEqualTo(2)
        assertThat((featuredRows[1].layoutParams as LinearLayout.LayoutParams).weight).isEqualTo(0f)
    }

    @Test
    fun narrowW1CompactItem_hidesLeadingAndTrailingIcons() {
        val list =
            ItemList(
                items =
                    listOf(
                        ListItem.Compact(
                            title = TemplateText("Out of Office"),
                            subtitle = TemplateText("16:00 - 18:00"),
                            leadingIcon =
                                Icon(R.drawable.glance_adaptive_appwidget_ic_checkbox_checked),
                            trailingIcon =
                                Icon(R.drawable.glance_adaptive_appwidget_ic_checkbox_unchecked),
                        )
                    )
            )
        val row =
            collectListRows(
                    inflate(list.buildRemoteViews(taps, SizeTiers(WidthTier.W1, HeightTier.H2)))
                )
                .single()
        assertThat(
                row.findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_list_item_leading)
                    .visibility
            )
            .isEqualTo(View.GONE)
        assertThat(
                row.findViewById<View>(
                        R.id.glance_adaptive_appwidget_remoteviews_list_item_trailing
                    )
                    .visibility
            )
            .isEqualTo(View.GONE)
    }

    @Test
    fun scrollableCard_routesToDedicatedListCardWithoutClipToPaddingFalse() {
        val list =
            ItemList(
                items =
                    listOf(
                        ListItem.Compact(TemplateText("Event 1"), action = LAUNCH_ACTION),
                        ListItem.Compact(TemplateText("Event 2")),
                    ),
                isScrollable = true,
            )
        val rv =
            RemoteViewsMatrixRenderer.renderRemoteViews(
                context = context,
                template = ListTemplate(items = list.items),
                archetype = MatrixCardContent(primary = TemplateText("Today"), hero = list),
                surface = AppWidgetSurface.MOBILE_HOME_SCREEN.withDimensions(Dimensions(264, 264)),
            )
        val root = inflate(rv)
        val listView =
            root.findViewById<ListView>(R.id.glance_adaptive_appwidget_remoteviews_slot_hero_list)
        assertThat(listView).isNotNull()
        assertThat(listView.clipToPadding).isTrue()
        assertThat(root.findViewById<View>(R.id.glance_adaptive_appwidget_remoteviews_slot_hero))
            .isNull()
    }

    @Test
    @Config(sdk = [30])
    fun preApi32ScrollableList_isolatesCacheAcrossWidgetNamesAndNightMode() {
        val list =
            ItemList(
                items = listOf(ListItem.Checkbox(TemplateText("Salt"), action = CALLBACK_ACTION)),
                isScrollable = true,
            )
        val tiers = SizeTiers(WidthTier.W3, HeightTier.H3)

        val cardA =
            android.widget.RemoteViews(
                context.packageName,
                R.layout.glance_adaptive_appwidget_remoteviews_matrix_card_list,
            )
        cardA.bindScrollableList(
            R.id.glance_adaptive_appwidget_remoteviews_slot_hero_list,
            list,
            RemoteViewsActions(context, widgetName = "widget_a"),
            tiers,
        )
        val cardB =
            android.widget.RemoteViews(
                context.packageName,
                R.layout.glance_adaptive_appwidget_remoteviews_matrix_card_list,
            )
        cardB.bindScrollableList(
            R.id.glance_adaptive_appwidget_remoteviews_slot_hero_list,
            list,
            RemoteViewsActions(context, widgetName = "widget_b"),
            tiers,
        )

        val darkConfig =
            Configuration(context.resources.configuration).apply {
                uiMode =
                    (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                        Configuration.UI_MODE_NIGHT_YES
            }
        val darkContext = context.createConfigurationContext(darkConfig)
        val cardDark =
            android.widget.RemoteViews(
                context.packageName,
                R.layout.glance_adaptive_appwidget_remoteviews_matrix_card_list,
            )
        cardDark.bindScrollableList(
            R.id.glance_adaptive_appwidget_remoteviews_slot_hero_list,
            list,
            RemoteViewsActions(darkContext, widgetName = "widget_a"),
            tiers,
        )

        // All three invocations plus a locale change must produce distinct cache keys.
        val frenchConfig =
            Configuration(context.resources.configuration).apply {
                setLocales(LocaleList(Locale.FRENCH))
            }
        val frenchContext = context.createConfigurationContext(frenchConfig)
        val keyA = preApi32CacheKey(context, "widget_a", list, tiers)
        val keyB = preApi32CacheKey(context, "widget_b", list, tiers)
        val keyDark = preApi32CacheKey(darkContext, "widget_a", list, tiers)
        val keyFrench = preApi32CacheKey(frenchContext, "widget_a", list, tiers)
        assertThat(setOf(keyA, keyB, keyDark, keyFrench)).hasSize(4)
        assertThat(AdaptiveListRemoteViewsService.getItems(keyA)).hasSize(1)
        assertThat(AdaptiveListRemoteViewsService.getItems(keyB)).hasSize(1)
        assertThat(AdaptiveListRemoteViewsService.getItems(keyDark)).hasSize(1)
    }

    @Test
    fun scrollableFeaturedMinHeight_appliesAtH3PlusAndResetsOnListViewRecycle() {
        val h3Tiers = SizeTiers(WidthTier.W3, HeightTier.H3)
        val h2Tiers = SizeTiers(WidthTier.W3, HeightTier.H2)
        val expectedMinHeightPx = ListDefaults.ScrollableFeaturedMinHeight.toPx(context.density)

        val heroFocused =
            ListItem.Compact(
                title = TemplateText("Hero"),
                subtitle = TemplateText("Sub"),
                style = ListItemStyle.Focused,
            )
        val recycledRow =
            ListItem.Compact(
                title = TemplateText("Later item"),
                subtitle = TemplateText("Sub"),
                trailingIcon =
                    Icon(
                        R.drawable.glance_adaptive_appwidget_ic_checkbox_checked,
                        contained = true,
                    ),
                style = ListItemStyle.Default,
            )

        // At H3+, first scrollable Focused item gets 84dp minimumHeight.
        val heroRv =
            heroFocused.toRemoteViews(
                taps = taps,
                tiers = h3Tiers,
                isFirstContent = true,
                showTertiaryText = false,
                useFillInIntent = true,
                scrollable = true,
            )
        val recycledView = inflate(heroRv)
        assertThat(recycledView.minimumHeight).isEqualTo(expectedMinHeightPx)

        // Reapplying a later row sharing the stacked layout resets minimumHeight back to 0.
        recycledRow
            .toRemoteViews(
                taps = taps,
                tiers = h3Tiers,
                isFirstContent = false,
                showTertiaryText = false,
                useFillInIntent = true,
                scrollable = true,
            )
            .reapply(context, recycledView)
        assertThat(recycledView.minimumHeight).isEqualTo(0)

        // At H2, first scrollable Focused item does not apply 84dp minimumHeight.
        val h2Hero =
            inflate(
                heroFocused.toRemoteViews(
                    taps = taps,
                    tiers = h2Tiers,
                    isFirstContent = true,
                    showTertiaryText = false,
                    useFillInIntent = true,
                    scrollable = true,
                )
            )
        assertThat(h2Hero.minimumHeight).isEqualTo(0)
    }

    @Test
    @Config(sdk = [30])
    fun preApi31_listViewRecycle_resetsColorsAndTintsAcrossSubtypes() {
        val tiers = SizeTiers(WidthTier.W3, HeightTier.H4)
        val expectedDefaultColor =
            context.getColor(R.color.glance_adaptive_appwidget_remoteviews_on_secondary_container)
        val expectedDefaultFilter =
            PorterDuffColorFilter(expectedDefaultColor, PorterDuff.Mode.SRC_ATOP)

        // Checkbox: checked (primary/on_surface_variant) -> recycled unchecked
        // (on_secondary_container).
        val checkboxView =
            inflate(
                ListItem.Checkbox(TemplateText("Salt"), isChecked = true, action = CALLBACK_ACTION)
                    .toRemoteViews(
                        taps = taps,
                        tiers = tiers,
                        isFirstContent = true,
                        showTertiaryText = false,
                        useFillInIntent = true,
                        scrollable = true,
                    )
            )
        ListItem.Checkbox(TemplateText("Flour"), isChecked = false, action = CALLBACK_ACTION)
            .toRemoteViews(
                taps = taps,
                tiers = tiers,
                isFirstContent = false,
                showTertiaryText = false,
                useFillInIntent = true,
                scrollable = true,
            )
            .reapply(context, checkboxView)
        assertThat(
                checkboxView
                    .findViewById<TextView>(
                        R.id.glance_adaptive_appwidget_remoteviews_list_item_title
                    )
                    .currentTextColor
            )
            .isEqualTo(expectedDefaultColor)
        assertThat(
                checkboxView
                    .findViewById<ImageView>(
                        R.id.glance_adaptive_appwidget_remoteviews_list_checkbox_icon
                    )
                    .colorFilter
            )
            .isEqualTo(expectedDefaultFilter)

        // Compact: Neutral (on_surface_variant) -> recycled Default (on_secondary_container).
        val compactView =
            inflate(
                ListItem.Compact(
                        title = TemplateText("OOO"),
                        tertiaryText = TemplateText("Home"),
                        tertiaryIcon =
                            Icon(R.drawable.glance_adaptive_appwidget_ic_checkbox_checked),
                        style = ListItemStyle.Neutral,
                    )
                    .toRemoteViews(
                        taps = taps,
                        tiers = tiers,
                        isFirstContent = true,
                        showTertiaryText = true,
                        useFillInIntent = true,
                        scrollable = true,
                    )
            )
        ListItem.Compact(
                title = TemplateText("Standup"),
                tertiaryText = TemplateText("Room 204"),
                tertiaryIcon = Icon(R.drawable.glance_adaptive_appwidget_ic_checkbox_checked),
                style = ListItemStyle.Default,
            )
            .toRemoteViews(
                taps = taps,
                tiers = tiers,
                isFirstContent = true,
                showTertiaryText = true,
                useFillInIntent = true,
                scrollable = true,
            )
            .reapply(context, compactView)
        assertThat(
                compactView
                    .findViewById<TextView>(
                        R.id.glance_adaptive_appwidget_remoteviews_list_item_title
                    )
                    .currentTextColor
            )
            .isEqualTo(expectedDefaultColor)
        assertThat(
                compactView
                    .findViewById<ImageView>(
                        R.id.glance_adaptive_appwidget_remoteviews_list_item_tertiary_icon
                    )
                    .colorFilter
            )
            .isEqualTo(expectedDefaultFilter)

        // DetailCard: checked inline entry -> recycled unchecked inline entry.
        val detailView =
            inflate(
                ListItem.DetailCard(
                        title = TemplateText("Bread"),
                        checklistItems =
                            listOf(
                                ListItem.DetailCard.ChecklistEntry(
                                    TemplateText("Salt"),
                                    isChecked = true,
                                )
                            ),
                        style = ListItemStyle.Neutral,
                    )
                    .toRemoteViews(
                        taps = taps,
                        tiers = tiers,
                        isFirstContent = true,
                        showTertiaryText = false,
                        useFillInIntent = true,
                        scrollable = true,
                    )
            )
        val recycledInlineTitle =
            detailView.findViewById<TextView>(
                R.id.glance_adaptive_appwidget_remoteviews_list_check_title_0
            )
        assertThat(recycledInlineTitle.contentDescription?.toString()).isEqualTo("Salt, Checked")
        ListItem.DetailCard(
                title = TemplateText("Groceries"),
                checklistItems =
                    listOf(
                        ListItem.DetailCard.ChecklistEntry(TemplateText("Milk"), isChecked = false)
                    ),
                style = ListItemStyle.Default,
            )
            .toRemoteViews(
                taps = taps,
                tiers = tiers,
                isFirstContent = false,
                showTertiaryText = false,
                useFillInIntent = true,
                scrollable = true,
            )
            .reapply(context, detailView)
        assertThat(recycledInlineTitle.currentTextColor).isEqualTo(expectedDefaultColor)
        assertThat(recycledInlineTitle.contentDescription?.toString())
            .isEqualTo("Milk, Not checked")
        assertThat(
                detailView
                    .findViewById<ImageView>(
                        R.id.glance_adaptive_appwidget_remoteviews_list_check_icon_0
                    )
                    .colorFilter
            )
            .isEqualTo(expectedDefaultFilter)
    }

    @Test
    fun layoutModes_uncontainedSingleAndContainedTrailingIconAndIconReapply() {
        val uncontainedList =
            ItemList(
                items =
                    listOf(
                        ListItem.Compact(
                            title = TemplateText("Only Event"),
                            subtitle = TemplateText("10:00"),
                            style = ListItemStyle.Focused,
                        )
                    ),
                layoutMode = ItemListLayoutMode.UncontainedSingle,
            )
        val uncontainedRow =
            collectListRows(
                    inflate(
                        uncontainedList.buildRemoteViews(
                            taps,
                            SizeTiers(WidthTier.W1, HeightTier.H1),
                        )
                    )
                )
                .single()
        assertThat(uncontainedRow.background).isNull()
        assertThat(uncontainedRow.paddingLeft).isEqualTo(0)
        assertThat(uncontainedRow.paddingTop).isEqualTo(0)
        assertThat((uncontainedRow.layoutParams as LinearLayout.LayoutParams).weight).isEqualTo(1f)
        assertThat(
                uncontainedRow
                    .findViewById<TextView>(
                        R.id.glance_adaptive_appwidget_remoteviews_list_item_title
                    )
                    .maxLines
            )
            .isEqualTo(2)

        // Contained trailing icon uses bright widget-background circle drawable.
        val containedTrailing =
            ItemList(
                items =
                    listOf(
                        ListItem.Compact(
                            title = TemplateText("Morning Brief"),
                            subtitle = TemplateText("Summary"),
                            trailingIcon =
                                Icon(
                                    R.drawable.glance_adaptive_appwidget_ic_checkbox_checked,
                                    contained = true,
                                ),
                        )
                    )
            )
        val trailingRow =
            collectListRows(
                    inflate(
                        containedTrailing.buildRemoteViews(
                            taps,
                            SizeTiers(WidthTier.W3, HeightTier.H3),
                        )
                    )
                )
                .single()
        val trailingContainer =
            trailingRow.findViewById<View>(
                R.id.glance_adaptive_appwidget_remoteviews_icon_container
            )
        assertThat(shadowOf(trailingContainer.background).createdFromResId)
            .isEqualTo(R.drawable.glance_adaptive_appwidget_remoteviews_list_item_icon_circle)

        // Reapplying a default contained Icon onto a recycled custom-background icon resets it.
        val iconView =
            Icon(R.drawable.glance_adaptive_appwidget_ic_checkbox_checked, contained = true)
                .buildRemoteViews(
                    context,
                    size = 28.dp,
                    containerBackgroundRes =
                        R.drawable.glance_adaptive_appwidget_remoteviews_list_item_icon_circle,
                )
                .apply(context, FrameLayout(context))
        Icon(R.drawable.glance_adaptive_appwidget_ic_checkbox_checked, contained = true)
            .buildRemoteViews(context, size = 28.dp)
            .reapply(context, iconView)
        assertThat(shadowOf(iconView.background).createdFromResId)
            .isEqualTo(R.drawable.glance_adaptive_appwidget_remoteviews_icon_circle)
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S_V2)
    @Config(sdk = [Build.VERSION_CODES.S_V2])
    fun api32CollectionItems_setsViewTypeCountUnstableIdsAndDistinctTappableLayouts() {
        val list =
            ItemList(
                items =
                    listOf(
                        ListItem.Compact(TemplateText("Tappable"), action = LAUNCH_ACTION),
                        ListItem.Compact(TemplateText("Inert")),
                        ListItem.Divider(TemplateText("SECTION")),
                    ),
                isScrollable = true,
            )
        val collection =
            RemoteViewsListApi32Impl.buildCollectionItems(
                itemList = list,
                firstContentIdx = 0,
                taps = taps,
                tiers = SizeTiers(WidthTier.W3, HeightTier.H3),
            )
        assertThat(collection.itemCount).isEqualTo(3)
        assertThat(collection.viewTypeCount).isEqualTo(LIST_VIEW_TYPE_COUNT)
        assertThat(collection.hasStableIds()).isFalse()
        assertThat(collection.getItemId(2)).isEqualTo(2L)
        assertThat(collection.getItemView(0).layoutId)
            .isNotEqualTo(collection.getItemView(1).layoutId)
        assertThat(collection.getItemView(2).layoutId)
            .isEqualTo(R.layout.glance_adaptive_appwidget_remoteviews_list_divider)
    }

    @Test
    @Config(sdk = [29])
    fun preApi30Checkbox_fallsBackToContentDescription() {
        val list =
            ItemList(
                items =
                    listOf(
                        ListItem.Checkbox(
                            title = TemplateText("Fine sea salt"),
                            isChecked = true,
                            action = CALLBACK_ACTION,
                        )
                    )
            )
        val row =
            collectListRows(
                    inflate(list.buildRemoteViews(taps, SizeTiers(WidthTier.W3, HeightTier.H3)))
                )
                .single()
        val expectedState = context.getString(R.string.glance_adaptive_appwidget_checkbox_checked)
        assertThat(row.contentDescription?.toString()).isEqualTo("Fine sea salt, $expectedState")
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    @Test
    fun clickTemplateFor_routesActivityListsToActivityAndCallbackOnlyListsToReceiver() {
        val launchList =
            ItemList(
                items = listOf(ListItem.Compact(TemplateText("Event"), action = LAUNCH_ACTION)),
                isScrollable = true,
            )
        val launchTemplate = clickTemplateFor(context, launchList)
        assertThat(launchTemplate.isActivity).isTrue()
        assertThat(shadowOf(launchTemplate).savedIntent.component?.className)
            .isEqualTo(AdaptiveListClickActivity::class.java.name)

        val deeplinkList =
            ItemList(
                items =
                    listOf(ListItem.DetailCard(TemplateText("Article"), action = DEEPLINK_ACTION)),
                isScrollable = true,
            )
        val deeplinkTemplate = clickTemplateFor(context, deeplinkList)
        assertThat(deeplinkTemplate.isActivity).isTrue()
        assertThat(shadowOf(deeplinkTemplate).savedIntent.component?.className)
            .isEqualTo(AdaptiveListClickActivity::class.java.name)

        val mixedList =
            ItemList(
                items =
                    listOf(
                        ListItem.Checkbox(TemplateText("Salt"), action = CALLBACK_ACTION),
                        ListItem.Compact(TemplateText("Open note"), action = LAUNCH_ACTION),
                    ),
                isScrollable = true,
            )
        val mixedTemplate = clickTemplateFor(context, mixedList)
        assertThat(mixedTemplate.isActivity).isTrue()
        assertThat(shadowOf(mixedTemplate).savedIntent.component?.className)
            .isEqualTo(AdaptiveListClickActivity::class.java.name)

        val callbackOnlyList =
            ItemList(
                items =
                    listOf(
                        ListItem.Checkbox(TemplateText("Flour"), action = CALLBACK_ACTION),
                        ListItem.Checkbox(TemplateText("Salt"), action = CALLBACK_ACTION),
                    ),
                isScrollable = true,
            )
        val callbackTemplate = clickTemplateFor(context, callbackOnlyList)
        assertThat(callbackTemplate.isBroadcast).isTrue()
        assertThat(shadowOf(callbackTemplate).savedIntent.component?.className)
            .isEqualTo(AdaptiveListClickReceiver::class.java.name)

        val inertList =
            ItemList(
                items = listOf(ListItem.Compact(TemplateText("Read-only"))),
                isScrollable = true,
            )
        val inertTemplate = clickTemplateFor(context, inertList)
        assertThat(inertTemplate.isBroadcast).isTrue()
        assertThat(shadowOf(inertTemplate).savedIntent.component?.className)
            .isEqualTo(AdaptiveListClickReceiver::class.java.name)
    }

    private fun inflate(rv: android.widget.RemoteViews): View =
        rv.apply(context, FrameLayout(context))

    private fun collectListRows(root: View): List<View> {
        val listContainer =
            root.findViewById<ViewGroup>(R.id.glance_adaptive_appwidget_remoteviews_list)
        val rows = mutableListOf<View>()
        for (i in 0 until listContainer.childCount) {
            val child = listContainer.getChildAt(i)
            if (child.id == R.id.glance_adaptive_appwidget_remoteviews_list_item) {
                rows.add(child)
            }
        }
        return rows
    }

    private companion object {
        val LAUNCH_ACTION = GlanceAdaptiveAction.LaunchAction<Activity>()
        val DEEPLINK_ACTION =
            GlanceAdaptiveAction.DeeplinkAction(Uri.parse("https://example.com/item"))
        val CALLBACK_ACTION = GlanceAdaptiveAction.CallbackAction<GlanceAdaptiveActionCallback>()
    }
}
