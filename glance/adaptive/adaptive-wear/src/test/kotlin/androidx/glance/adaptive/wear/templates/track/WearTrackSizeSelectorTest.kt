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

package androidx.glance.adaptive.wear.templates.track

import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.templates.AdaptiveText
import androidx.glance.adaptive.core.templates.ProgressRing
import androidx.glance.adaptive.core.templates.track.trackTemplate
import androidx.glance.adaptive.wear.selection.WearWidgetSurface
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
@Suppress("RestrictedApi")
class WearTrackSizeSelectorTest {

    private val template = trackTemplate {
        smallVisual(ProgressRing(progress = 0.78f))
        primary(AdaptiveText("11,056"))
        secondary(AdaptiveText("Steps"))
        supporting {
            add(AdaptiveText("55%"))
            add(AdaptiveText("10K goal"))
        }
    }

    @Test
    fun select_smallContainer_showsCaptionAndUsesCompactRing() {
        val slots = select(widthDp = 212, heightDp = 64, surface = WearWidgetSurface.SMALL)

        assertThat(slots.showCaption).isTrue()
        assertThat(slots.showSupporting).isFalse()
        assertThat(slots.maxSupportingItems).isEqualTo(0)
        assertThat(slots.ringSize).isEqualTo(44.dp)
        assertThat(slots.iconSize).isEqualTo(22.dp)
        assertThat(slots.leadingSpacing).isEqualTo(6.dp)
        assertThat(slots.verticalSpacing).isEqualTo(0.dp)
    }

    @Test
    fun select_largeContainerAbove100Dp_showsSupportingAndUsesFullRing() {
        val slots = select(widthDp = 212, heightDp = 124, surface = WearWidgetSurface.LARGE)

        assertThat(slots.showCaption).isFalse()
        assertThat(slots.showSupporting).isTrue()
        assertThat(slots.maxSupportingItems).isEqualTo(2)
        assertThat(slots.ringSize).isEqualTo(56.dp)
        assertThat(slots.iconSize).isEqualTo(28.dp)
        assertThat(slots.leadingSpacing).isEqualTo(6.dp)
        assertThat(slots.verticalSpacing).isEqualTo(8.dp)
    }

    @Test
    fun select_largeContainerAtOrBelow100Dp_scalesDownRingToAvoidClipping() {
        val slots = select(widthDp = 166, heightDp = 96, surface = WearWidgetSurface.LARGE)

        assertThat(slots.showCaption).isFalse()
        assertThat(slots.showSupporting).isTrue()
        assertThat(slots.maxSupportingItems).isEqualTo(2)
        assertThat(slots.ringSize).isEqualTo(48.dp)
        assertThat(slots.iconSize).isEqualTo(24.dp)
    }

    @Test
    fun select_largeContainerWithUnspecifiedDimensions_usesFullRing() {
        val slots = WearTrackSizeSelector.select(template, WearWidgetSurface.LARGE)

        assertThat(slots.showSupporting).isTrue()
        assertThat(slots.ringSize).isEqualTo(56.dp)
        assertThat(slots.iconSize).isEqualTo(28.dp)
    }

    @Test
    fun select_tileCompatContainer_usesLargeSlotPlan() {
        val slots = select(widthDp = 215, heightDp = 215, surface = WearWidgetSurface.TILE_COMPAT)

        assertThat(slots.showCaption).isFalse()
        assertThat(slots.showSupporting).isTrue()
        assertThat(slots.maxSupportingItems).isEqualTo(2)
        assertThat(slots.ringSize).isEqualTo(56.dp)
        assertThat(slots.iconSize).isEqualTo(28.dp)
    }

    @Test
    fun select_isIndependentOfOptionalData() {
        val sparseTemplate = trackTemplate {
            smallVisual(ProgressRing(progress = 0.5f))
            primary(AdaptiveText("11,056"))
        }
        val surface = WearWidgetSurface.LARGE.withDimensions(GlanceSurfaceSize(212, 124))

        assertThat(WearTrackSizeSelector.select(sparseTemplate, surface))
            .isEqualTo(WearTrackSizeSelector.select(template, surface))
    }

    private fun select(
        widthDp: Int,
        heightDp: Int,
        surface: WearWidgetSurface = WearWidgetSurface.SMALL,
    ): WearTrackSlots =
        WearTrackSizeSelector.select(
            template,
            surface.withDimensions(GlanceSurfaceSize(widthDp, heightDp)),
        )
}
