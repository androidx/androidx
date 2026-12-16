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

package androidx.glance.adaptive.wear.selection

import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.selection.HeightTier
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.selection.WidthTier
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class WearSizeTiersTest {

    @Test
    fun widthTier_widgetContainers_resolveToW2() {
        assertThat(WearSizeTiers.resolveWidthTier(100, WearWidgetSurface.SMALL))
            .isEqualTo(WidthTier.W2)
        assertThat(WearSizeTiers.resolveWidthTier(212, WearWidgetSurface.SMALL))
            .isEqualTo(WidthTier.W2)
        assertThat(WearSizeTiers.resolveWidthTier(168, WearWidgetSurface.LARGE))
            .isEqualTo(WidthTier.W2)
        assertThat(WearSizeTiers.resolveWidthTier(215, WearWidgetSurface.TILE_COMPAT))
            .isEqualTo(WidthTier.W2)
    }

    @Test
    fun heightTier_widgetContainers_resolveByContainerType() {
        assertThat(WearSizeTiers.resolveHeightTier(64, WearWidgetSurface.SMALL))
            .isEqualTo(HeightTier.H1)
        assertThat(WearSizeTiers.resolveHeightTier(80, WearWidgetSurface.SMALL))
            .isEqualTo(HeightTier.H1)
        assertThat(WearSizeTiers.resolveHeightTier(96, WearWidgetSurface.LARGE))
            .isEqualTo(HeightTier.H2)
        assertThat(WearSizeTiers.resolveHeightTier(124, WearWidgetSurface.LARGE))
            .isEqualTo(HeightTier.H2)
        assertThat(WearSizeTiers.resolveHeightTier(192, WearWidgetSurface.TILE_COMPAT))
            .isEqualTo(HeightTier.H2)
    }

    @Test
    fun sizeTiers_from_matchesExpectedTiersAndDestructuring() {
        val (smallW, smallH) = WearSizeTiers.from(212, 64, WearWidgetSurface.SMALL)
        assertThat(smallW).isEqualTo(WidthTier.W2)
        assertThat(smallH).isEqualTo(HeightTier.H1)

        val largeTiers = WearSizeTiers.from(GlanceSurfaceSize(195, 160), WearWidgetSurface.LARGE)
        assertThat(largeTiers.width).isEqualTo(WidthTier.W2)
        assertThat(largeTiers.height).isEqualTo(HeightTier.H2)

        val largeTiersExt = SizeTiers.from(GlanceSurfaceSize(195, 160), WearWidgetSurface.LARGE)
        assertThat(largeTiersExt).isEqualTo(largeTiers)

        // Wear maps container types directly to Wear tiers, diverging from the mobile baseline:
        // 212x64dp is H0 on mobile but W2 x H1 on Wear Small, and 195x160dp is H3 on mobile but
        // W2 x H2 on Wear Large.
        val smallBaseline = SizeTiers.from(GlanceSurfaceSize(212, 64))
        assertThat(smallBaseline.width).isEqualTo(WidthTier.W2)
        assertThat(smallBaseline.height).isEqualTo(HeightTier.H0)

        val largeBaseline = SizeTiers.from(GlanceSurfaceSize(195, 160))
        assertThat(largeBaseline.width).isEqualTo(WidthTier.W2)
        assertThat(largeBaseline.height).isEqualTo(HeightTier.H3)
    }
}
