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

package androidx.glance.adaptive.wear.templates.quickactions

import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.selection.HeightTier
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.selection.WidthTier
import androidx.glance.adaptive.core.templates.TemplateIcon
import androidx.glance.adaptive.core.templates.quickactions.QuickActionsTemplate
import androidx.glance.adaptive.core.templates.quickactions.quickActionsTemplate
import androidx.glance.adaptive.wear.selection.WearWidgetSurface
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
@Suppress("RestrictedApi")
class WearQuickActionsSizeSelectorTest {

    @Test
    fun select_smallContainerWithHeader_hidesHeaderAndCapsAtThreeActions() {
        val slots =
            select(
                template = buildTemplate(actionCount = 6, withHeader = true),
                widthDp = 212,
                heightDp = 64,
                surface = WearWidgetSurface.SMALL,
            )

        assertThat(slots.showHeader).isFalse()
        assertThat(slots.rows).isEqualTo(1)
        assertThat(slots.columns).isEqualTo(3)
        assertThat(slots.maxActions).isEqualTo(3)
        assertThat(slots.showLabels).isFalse()
        assertThat(slots.headerSpacing).isEqualTo(0.dp)
        assertThat(slots.tileSpacing).isEqualTo(4.dp)
    }

    @Test
    fun select_smallContainerWithTwoActions_matchesActionCount() {
        val slots =
            select(
                template = buildTemplate(actionCount = 2, withHeader = false),
                widthDp = 212,
                heightDp = 64,
                surface = WearWidgetSurface.SMALL,
            )

        assertThat(slots.showHeader).isFalse()
        assertThat(slots.rows).isEqualTo(1)
        assertThat(slots.columns).isEqualTo(2)
        assertThat(slots.maxActions).isEqualTo(2)
        assertThat(slots.showLabels).isFalse()
    }

    @Test
    fun select_largeContainerWithHeaderAndTwoActions_showsHeaderAndLabelledSingleRow() {
        val slots =
            select(
                template = buildTemplate(actionCount = 2, withHeader = true),
                widthDp = 212,
                heightDp = 124,
                surface = WearWidgetSurface.LARGE,
            )

        assertThat(slots.showHeader).isTrue()
        assertThat(slots.rows).isEqualTo(1)
        assertThat(slots.columns).isEqualTo(2)
        assertThat(slots.maxActions).isEqualTo(2)
        assertThat(slots.showLabels).isTrue()
        assertThat(slots.headerSpacing).isEqualTo(6.dp)
    }

    @Test
    fun select_largeContainerWithoutHeaderAndTwoActions_showsLabelledSingleRow() {
        val slots =
            select(
                template = buildTemplate(actionCount = 2, withHeader = false),
                widthDp = 212,
                heightDp = 124,
                surface = WearWidgetSurface.LARGE,
            )

        assertThat(slots.showHeader).isFalse()
        assertThat(slots.rows).isEqualTo(1)
        assertThat(slots.columns).isEqualTo(2)
        assertThat(slots.showLabels).isTrue()
        assertThat(slots.headerSpacing).isEqualTo(0.dp)
    }

    @Test
    fun select_compactLargeContainerWithHeaderAndTwoActions_hidesLabelsToPreventClipping() {
        val slots =
            select(
                template = buildTemplate(actionCount = 2, withHeader = true),
                widthDp = 166,
                heightDp = 96,
                surface = WearWidgetSurface.LARGE,
            )

        assertThat(slots.showHeader).isTrue()
        assertThat(slots.rows).isEqualTo(1)
        assertThat(slots.columns).isEqualTo(2)
        assertThat(slots.showLabels).isFalse()
    }

    @Test
    fun select_largeContainerWithThreeToFourActions_appliesTwoByTwoOverrideWithoutHeader() {
        for (count in 3..4) {
            val slots =
                select(
                    template = buildTemplate(actionCount = count, withHeader = true),
                    widthDp = 212,
                    heightDp = 124,
                    surface = WearWidgetSurface.LARGE,
                )

            assertThat(slots.showHeader).isFalse()
            assertThat(slots.rows).isEqualTo(2)
            assertThat(slots.columns).isEqualTo(2)
            assertThat(slots.maxActions).isEqualTo(4)
            assertThat(slots.showLabels).isFalse()
            assertThat(slots.headerSpacing).isEqualTo(0.dp)
        }
    }

    @Test
    fun select_largeContainerWithFiveToEightActions_appliesThreeByTwoOverrideWithoutHeader() {
        for (count in 5..8) {
            val slots =
                select(
                    template = buildTemplate(actionCount = count, withHeader = true),
                    widthDp = 212,
                    heightDp = 124,
                    surface = WearWidgetSurface.LARGE,
                )

            assertThat(slots.showHeader).isFalse()
            assertThat(slots.rows).isEqualTo(2)
            assertThat(slots.columns).isEqualTo(3)
            assertThat(slots.maxActions).isEqualTo(6)
            assertThat(slots.showLabels).isFalse()
        }
    }

    @Test
    fun select_tileCompatContainer_usesLargeSlotPlan() {
        val slots =
            select(
                template = buildTemplate(actionCount = 6, withHeader = true),
                widthDp = 215,
                heightDp = 215,
                surface = WearWidgetSurface.TILE_COMPAT,
            )

        assertThat(slots.showHeader).isFalse()
        assertThat(slots.rows).isEqualTo(2)
        assertThat(slots.columns).isEqualTo(3)
        assertThat(slots.showLabels).isFalse()
    }

    @Test
    fun from_nonPositiveActionCount_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            WearQuickActionsSlots.from(
                tiers = SizeTiers(WidthTier.W2, HeightTier.H1),
                hasHeader = false,
                actionCount = 0,
            )
        }
    }

    private fun select(
        template: QuickActionsTemplate,
        widthDp: Int,
        heightDp: Int,
        surface: WearWidgetSurface,
    ): WearQuickActionsSlots =
        WearQuickActionsSizeSelector.select(
            template,
            surface.withDimensions(GlanceSurfaceSize(widthDp, heightDp)),
        )

    private fun buildTemplate(actionCount: Int, withHeader: Boolean): QuickActionsTemplate =
        quickActionsTemplate {
            if (withHeader) {
                leading { icon(TemplateIcon.fromResource(TEST_GLYPH)) }
                primary { text("Start a workout") }
            }
            actions {
                for (i in 1..actionCount) {
                    action(TemplateIcon.fromResource(TEST_GLYPH), "Action $i")
                }
            }
        }

    private companion object {
        const val TEST_GLYPH: Int = android.R.drawable.ic_lock_power_off
    }
}
