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

package androidx.glance.adaptive.wear.templates.list

import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.selection.HeightTier
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.selection.WidthTier
import androidx.glance.adaptive.core.templates.TemplateIcon
import androidx.glance.adaptive.core.templates.list.ListTemplate
import androidx.glance.adaptive.core.templates.list.listTemplate
import androidx.glance.adaptive.wear.selection.WearWidgetSurface
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
@Suppress("RestrictedApi")
class WearListSizeSelectorTest {

    @Test
    fun select_smallContainer_hidesHeaderAndShowsSingleItem() {
        val slots =
            select(
                template = buildTemplate(itemCount = 4, withHeader = true),
                widthDp = 212,
                heightDp = 64,
                surface = WearWidgetSurface.SMALL,
            )

        assertThat(slots.showHeader).isFalse()
        assertThat(slots.maxItems).isEqualTo(1)
        assertThat(slots.showSubtitle).isTrue()
        assertThat(slots.showTrailingAccessory).isTrue()
        assertThat(slots.maxDetailLines).isEqualTo(1)
        assertThat(slots.headerSpacing).isEqualTo(0.dp)
        assertThat(slots.itemSpacing).isEqualTo(4.dp)
    }

    @Test
    fun select_largeContainerWithHeader_showsHeaderAndOneRicherItem() {
        val slots =
            select(
                template = buildTemplate(itemCount = 4, withHeader = true),
                widthDp = 212,
                heightDp = 124,
                surface = WearWidgetSurface.LARGE,
            )

        assertThat(slots.showHeader).isTrue()
        assertThat(slots.maxItems).isEqualTo(1)
        assertThat(slots.showSubtitle).isTrue()
        assertThat(slots.showTrailingAccessory).isTrue()
        assertThat(slots.maxDetailLines).isEqualTo(2)
        assertThat(slots.headerSpacing).isEqualTo(6.dp)
    }

    @Test
    fun select_largeContainerWithActionsOnly_enablesHeaderForPrimaryAction() {
        val template = listTemplate {
            actions { action(TemplateIcon.fromResource(TEST_GLYPH), "Add") }
            items {
                item("First item")
                item("Second item")
            }
        }
        val slots =
            select(
                template = template,
                widthDp = 212,
                heightDp = 124,
                surface = WearWidgetSurface.LARGE,
            )

        assertThat(slots.showHeader).isTrue()
        assertThat(slots.maxItems).isEqualTo(1)
    }

    @Test
    fun select_largeContainerWithoutHeader_showsUpToTwoItemsWithSubtitles() {
        val slots =
            select(
                template = buildTemplate(itemCount = 4, withHeader = false),
                widthDp = 212,
                heightDp = 124,
                surface = WearWidgetSurface.LARGE,
            )

        assertThat(slots.showHeader).isFalse()
        assertThat(slots.maxItems).isEqualTo(2)
        assertThat(slots.showSubtitle).isTrue()
        assertThat(slots.maxDetailLines).isEqualTo(1)
        assertThat(slots.headerSpacing).isEqualTo(0.dp)
    }

    @Test
    fun select_largeContainerWithoutHeaderAndSingleNonDividerItem_usesOneItemWithTwoDetailLines() {
        val template = listTemplate {
            items {
                divider("Today")
                item("Only meeting")
                divider("Tomorrow")
            }
        }
        val slots =
            select(
                template = template,
                widthDp = 212,
                heightDp = 124,
                surface = WearWidgetSurface.LARGE,
            )

        assertThat(slots.showHeader).isFalse()
        assertThat(slots.maxItems).isEqualTo(1)
        assertThat(slots.showSubtitle).isTrue()
        assertThat(slots.maxDetailLines).isEqualTo(2)
    }

    @Test
    fun select_compactLargeContainer_scalesDownDensityToAvoidClipping() {
        val withHeader =
            select(
                template = buildTemplate(itemCount = 3, withHeader = true),
                widthDp = 166,
                heightDp = 96,
                surface = WearWidgetSurface.LARGE,
            )
        assertThat(withHeader.showHeader).isTrue()
        assertThat(withHeader.maxItems).isEqualTo(1)
        assertThat(withHeader.maxDetailLines).isEqualTo(1)
        assertThat(withHeader.headerSpacing).isEqualTo(4.dp)

        val withoutHeader =
            select(
                template = buildTemplate(itemCount = 3, withHeader = false),
                widthDp = 166,
                heightDp = 96,
                surface = WearWidgetSurface.LARGE,
            )
        assertThat(withoutHeader.showHeader).isFalse()
        assertThat(withoutHeader.maxItems).isEqualTo(2)
        assertThat(withoutHeader.showSubtitle).isFalse()
    }

    @Test
    fun select_tileCompatContainer_usesLargeSlotPlan() {
        val slots =
            select(
                template = buildTemplate(itemCount = 3, withHeader = true),
                widthDp = 215,
                heightDp = 215,
                surface = WearWidgetSurface.TILE_COMPAT,
            )

        assertThat(slots.showHeader).isTrue()
        assertThat(slots.maxItems).isEqualTo(1)
        assertThat(slots.maxDetailLines).isEqualTo(2)
    }

    @Test
    fun from_nonPositiveContentItemCount_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            WearListSlots.from(
                tiers = SizeTiers(WidthTier.W2, HeightTier.H1),
                hasHeader = false,
                contentItemCount = 0,
            )
        }
    }

    private fun select(
        template: ListTemplate,
        widthDp: Int,
        heightDp: Int,
        surface: WearWidgetSurface,
    ): WearListSlots =
        WearListSizeSelector.select(
            template,
            surface.withDimensions(GlanceSurfaceSize(widthDp, heightDp)),
        )

    private fun buildTemplate(itemCount: Int, withHeader: Boolean): ListTemplate = listTemplate {
        if (withHeader) {
            leading { icon(TemplateIcon.fromResource(TEST_GLYPH)) }
            title { text("Oct 6, TUE") }
        }
        items {
            for (i in 1..itemCount) {
                item("Event $i") { subtitle("${9 + i}:00 - ${10 + i}:00") }
            }
        }
    }

    private companion object {
        const val TEST_GLYPH: Int = android.R.drawable.ic_lock_power_off
    }
}
