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

package androidx.glance.adaptive.appwidget.selection

import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.selection.HeightTier
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.selection.WidthTier
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AppWidgetSizeTiersTest {

    @Test
    fun widthTier_fromDp_homeScreenBreakpoints() {
        val surface = AppWidgetSurface.MOBILE_HOME_SCREEN
        assertThat(AppWidgetSizeTiers.resolveWidthTier(50, surface)).isEqualTo(WidthTier.W1)
        assertThat(AppWidgetSizeTiers.resolveWidthTier(131, surface)).isEqualTo(WidthTier.W1)
        assertThat(AppWidgetSizeTiers.resolveWidthTier(132, surface)).isEqualTo(WidthTier.W2)
        assertThat(AppWidgetSizeTiers.resolveWidthTier(219, surface)).isEqualTo(WidthTier.W2)
        assertThat(AppWidgetSizeTiers.resolveWidthTier(220, surface)).isEqualTo(WidthTier.W3)
        assertThat(AppWidgetSizeTiers.resolveWidthTier(307, surface)).isEqualTo(WidthTier.W3)
        assertThat(AppWidgetSizeTiers.resolveWidthTier(308, surface)).isEqualTo(WidthTier.W4)
        assertThat(AppWidgetSizeTiers.resolveWidthTier(600, surface)).isEqualTo(WidthTier.W4)
    }

    @Test
    fun widthTier_fromDp_lockScreenBreakpoints() {
        assertThat(AppWidgetSizeTiers.resolveWidthTier(80, AppWidgetSurface.MOBILE_LOCK_SCREEN))
            .isEqualTo(WidthTier.W1)
        assertThat(AppWidgetSizeTiers.resolveWidthTier(150, AppWidgetSurface.MOBILE_LOCK_SCREEN))
            .isEqualTo(WidthTier.W2)
        assertThat(AppWidgetSizeTiers.resolveWidthTier(250, AppWidgetSurface.MOBILE_LOCK_SCREEN))
            .isEqualTo(WidthTier.W3)
        assertThat(AppWidgetSizeTiers.resolveWidthTier(350, AppWidgetSurface.MOBILE_LOCK_SCREEN))
            .isEqualTo(WidthTier.W4)
    }

    @Test
    fun heightTier_fromDp_homeScreenBreakpoints() {
        val surface = AppWidgetSurface.MOBILE_HOME_SCREEN
        assertThat(AppWidgetSizeTiers.resolveHeightTier(40, surface)).isEqualTo(HeightTier.H0)
        assertThat(AppWidgetSizeTiers.resolveHeightTier(71, surface)).isEqualTo(HeightTier.H0)
        assertThat(AppWidgetSizeTiers.resolveHeightTier(72, surface)).isEqualTo(HeightTier.H1)
        assertThat(AppWidgetSizeTiers.resolveHeightTier(109, surface)).isEqualTo(HeightTier.H1)
        assertThat(AppWidgetSizeTiers.resolveHeightTier(110, surface)).isEqualTo(HeightTier.H2)
        assertThat(AppWidgetSizeTiers.resolveHeightTier(153, surface)).isEqualTo(HeightTier.H2)
        assertThat(AppWidgetSizeTiers.resolveHeightTier(154, surface)).isEqualTo(HeightTier.H3)
        assertThat(AppWidgetSizeTiers.resolveHeightTier(219, surface)).isEqualTo(HeightTier.H3)
        assertThat(AppWidgetSizeTiers.resolveHeightTier(220, surface)).isEqualTo(HeightTier.H4)
        assertThat(AppWidgetSizeTiers.resolveHeightTier(307, surface)).isEqualTo(HeightTier.H4)
        assertThat(AppWidgetSizeTiers.resolveHeightTier(308, surface)).isEqualTo(HeightTier.H5)
        assertThat(AppWidgetSizeTiers.resolveHeightTier(500, surface)).isEqualTo(HeightTier.H5)
    }

    @Test
    fun heightTier_fromDp_lockScreenBreakpoints() {
        assertThat(AppWidgetSizeTiers.resolveHeightTier(50, AppWidgetSurface.MOBILE_LOCK_SCREEN))
            .isEqualTo(HeightTier.H0)
        assertThat(AppWidgetSizeTiers.resolveHeightTier(200, AppWidgetSurface.MOBILE_LOCK_SCREEN))
            .isEqualTo(HeightTier.H0)
    }

    @Test
    fun sizeTiers_from_matchesExpectedTiersAndDestructuring() {
        val (w, h) = AppWidgetSizeTiers.from(250, 150, AppWidgetSurface.MOBILE_HOME_SCREEN)
        assertThat(w).isEqualTo(WidthTier.W3)
        assertThat(h).isEqualTo(HeightTier.H2)

        val sizeTiers =
            AppWidgetSizeTiers.from(
                GlanceSurfaceSize(250, 150),
                AppWidgetSurface.MOBILE_HOME_SCREEN,
            )
        assertThat(sizeTiers.width).isEqualTo(WidthTier.W3)
        assertThat(sizeTiers.height).isEqualTo(HeightTier.H2)

        val sizeTiersExt =
            SizeTiers.from(GlanceSurfaceSize(250, 150), AppWidgetSurface.MOBILE_HOME_SCREEN)
        assertThat(sizeTiersExt).isEqualTo(sizeTiers)
    }
}
