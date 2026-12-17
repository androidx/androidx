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

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.adaptive.core.selection.WidthTier
import androidx.glance.adaptive.core.slots.ItemList

/** Design values of the [ItemList] component shared across backends. */
internal object ListDefaults {

    /** Maximum number of inline checklist entries rendered inside a detail card preview. */
    const val MAX_INLINE_CHECKLIST_ENTRIES: Int = 4

    /** Vertical gap between list item cards. */
    val Spacing: Dp = 5.dp

    /** Minimum height enforced on any individually tappable list item row (`48 dp`). */
    val MinTappableRowHeight: Dp = 48.dp

    /** Minimum height enforced on non-tappable compact item cards (`28 dp`). */
    val MinCompactRowHeight: Dp = 28.dp

    /**
     * Fallback corner radius of list item cards (`Featured`, `Compact`, `DetailCard`, `Outlined`)
     * below API 31. On API 31+, list item card backgrounds use
     * `@android:dimen/system_app_widget_inner_radius`.
     */
    val ItemCornerRadius: Dp = 16.dp

    /** Corner radius of outlined section divider pills. */
    val DividerCornerRadius: Dp = 11.dp

    /** Horizontal padding of compact rows and detail cards at `W2+`. */
    val ItemHorizontalPadding: Dp = 12.dp

    /** Horizontal padding of featured (`Focused`) stacked rows at `W2+`. */
    val FeaturedHorizontalPadding: Dp = 14.dp

    /** Horizontal padding of featured (`Focused`) stacked rows in narrow `W1` columns. */
    val NarrowFeaturedHorizontalPadding: Dp = 7.dp

    /** Horizontal padding of compact rows in narrow `W1` columns. */
    val NarrowCompactHorizontalPadding: Dp = 6.dp

    /** Padding around uncontained list headings (`ListItemStyle.Uncontained`) and checkbox rows. */
    val UncontainedPadding: Dp = 4.dp

    /** Horizontal gap between an inline compact subtitle and its title. */
    val InlineSubtitleGap: Dp = 8.dp

    /** Base type size of compact row titles and subtitles. */
    val SecondaryTextSize: TextUnit = 12.sp

    /** Type size of a featured/stacked compact item's title at `W2+`. */
    private val FocusedTitleTextSize: TextUnit = 14.sp

    /** Type size of prominent titles (uncontained headings and contained-badge rows at `W2+`). */
    val ProminentTitleTextSize: TextUnit = 16.sp

    /** Type size of a compact row's tertiary detail line (e.g. location). */
    val TertiaryTextSize: TextUnit = 12.sp

    /** Type size of a section divider row. */
    val DividerTextSize: TextUnit = 12.sp

    /** Edge length of an optional uncontained leading or trailing icon inside a list item. */
    val ItemIconSize: Dp = 16.dp

    /** Diameter of an optional contained circular trailing icon inside a list item. */
    val ContainedItemIconSize: Dp = 40.dp

    /** Glyph size drawn inside a contained circular trailing icon (`20 dp` in `40 dp`). */
    val ContainedItemGlyphSize: Dp = 20.dp

    /** Edge length of an optional small icon paired with tertiary text (e.g. location pin). */
    val TertiaryIconSize: Dp = 16.dp

    /** Edge length of a standalone checkbox glyph in a checkbox row. */
    val CheckboxSize: Dp = 16.dp

    /** Edge length of an inline checkbox glyph inside a detail card preview. */
    val InlineCheckboxSize: Dp = 16.dp

    /** Type size of a standalone checkbox row's label. */
    val CheckboxTextSize: TextUnit = 12.sp

    /** Minimum visual height of a horizontal standalone checkbox pill (`36 dp`). */
    val CheckboxPillMinHeight: Dp = 36.dp

    /** Corner radius of a stacked `W1` checkbox card and inline detail-card checklist pills. */
    val SubItemCornerRadius: Dp = 8.dp

    /** Type size of an inline list status chip (e.g. `"Now"`). */
    val ChipTextSize: TextUnit = 12.sp

    /** Corner radius of an inline list status chip pill. */
    val ChipCornerRadius: Dp = 10.dp

    /** Horizontal padding inside an inline list status chip pill. */
    val ChipHorizontalPadding: Dp = 8.dp

    /** Vertical padding inside an inline list status chip pill. */
    val ChipVerticalPadding: Dp = 2.dp

    /** Gap between a stacked item's subtitle and its inline status chip. */
    val MetaChipGap: Dp = 6.dp

    /** Type size of a detail card's headline. */
    val DetailCardTitleTextSize: TextUnit = 14.sp

    /** Type size of a detail card's body text and inline checklist entries. */
    val DetailCardBodyTextSize: TextUnit = 12.sp

    /**
     * Type size of a compact item's title for [widthTier], [stacked] layout, [hasContainedTrailing]
     * badge, and [uncontained] style.
     */
    fun compactTitleTextSize(
        widthTier: WidthTier,
        stacked: Boolean,
        hasContainedTrailing: Boolean = false,
        uncontained: Boolean = false,
    ): TextUnit =
        when {
            uncontained -> ProminentTitleTextSize
            widthTier == WidthTier.W1 -> SecondaryTextSize
            hasContainedTrailing -> ProminentTitleTextSize
            stacked -> FocusedTitleTextSize
            else -> SecondaryTextSize
        }

    /** Type size of a compact item's subtitle (`12 sp` uniformly across tiers). */
    fun compactSubtitleTextSize(): TextUnit = SecondaryTextSize

    /** Maximum width of an inline compact subtitle at [widthTier] so the title stays readable. */
    fun compactSubtitleMaxWidth(widthTier: WidthTier): Dp =
        when (widthTier) {
            WidthTier.W1 -> 34.dp
            WidthTier.W2 -> 44.dp
            WidthTier.W3 -> 76.dp
            WidthTier.W4 -> 112.dp
        }
}
