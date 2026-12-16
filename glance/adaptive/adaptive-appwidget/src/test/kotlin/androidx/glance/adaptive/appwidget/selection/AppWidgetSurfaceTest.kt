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

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.os.Bundle
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
class AppWidgetSurfaceTest {

    @Test
    fun surfaceDetector_fromHostCategory_resolvesCorrectly() {
        assertThat(
                AppWidgetSurfaceDetector.fromHostCategory(
                    AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
                )
            )
            .isEqualTo(AppWidgetSurface.MOBILE_HOME_SCREEN)
        assertThat(
                AppWidgetSurfaceDetector.fromHostCategory(
                    AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD
                )
            )
            .isEqualTo(AppWidgetSurface.MOBILE_LOCK_SCREEN)
        assertThat(
                AppWidgetSurfaceDetector.fromHostCategory(
                    AppWidgetProviderInfo.WIDGET_CATEGORY_NOT_KEYGUARD
                )
            )
            .isEqualTo(AppWidgetSurface.MOBILE_HOME_SCREEN)
        assertThat(
                AppWidgetSurfaceDetector.fromHostCategory(
                    AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD or
                        AppWidgetProviderInfo.WIDGET_CATEGORY_NOT_KEYGUARD
                )
            )
            .isEqualTo(AppWidgetSurface.MOBILE_HOME_SCREEN)
        assertThat(AppWidgetSurfaceDetector.fromHostCategory(0))
            .isEqualTo(AppWidgetSurface.MOBILE_HOME_SCREEN)
        assertThat(
                AppWidgetSurfaceDetector.fromHostCategory(
                    AppWidgetSurfaceDetector.WIDGET_CATEGORY_XR
                )
            )
            .isEqualTo(AppWidgetSurface.XR)
        assertThat(
                AppWidgetSurfaceDetector.fromHostCategory(
                    AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN or
                        AppWidgetSurfaceDetector.WIDGET_CATEGORY_XR
                )
            )
            .isEqualTo(AppWidgetSurface.XR)
        assertThat(
                AppWidgetSurfaceDetector.fromHostCategory(
                    AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD or
                        AppWidgetSurfaceDetector.WIDGET_CATEGORY_XR
                )
            )
            .isEqualTo(AppWidgetSurface.XR)
    }

    @Test
    fun surfaceDetector_fromAppWidgetOptions_resolvesCorrectly() {
        assertThat(AppWidgetSurfaceDetector.fromAppWidgetOptions(null))
            .isEqualTo(AppWidgetSurface.MOBILE_HOME_SCREEN)

        val homeOptions =
            Bundle().apply {
                putInt(
                    AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY,
                    AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
                )
            }
        assertThat(AppWidgetSurfaceDetector.fromAppWidgetOptions(homeOptions))
            .isEqualTo(AppWidgetSurface.MOBILE_HOME_SCREEN)

        val notKeyguardOptions =
            Bundle().apply {
                putInt(
                    AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY,
                    AppWidgetProviderInfo.WIDGET_CATEGORY_NOT_KEYGUARD,
                )
            }
        assertThat(AppWidgetSurfaceDetector.fromAppWidgetOptions(notKeyguardOptions))
            .isEqualTo(AppWidgetSurface.MOBILE_HOME_SCREEN)

        val lockOptions =
            Bundle().apply {
                putInt(
                    AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY,
                    AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD,
                )
            }
        assertThat(AppWidgetSurfaceDetector.fromAppWidgetOptions(lockOptions))
            .isEqualTo(AppWidgetSurface.MOBILE_LOCK_SCREEN)

        val xrOptions =
            Bundle().apply {
                putInt(
                    AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY,
                    AppWidgetSurfaceDetector.WIDGET_CATEGORY_XR,
                )
            }
        assertThat(AppWidgetSurfaceDetector.fromAppWidgetOptions(xrOptions))
            .isEqualTo(AppWidgetSurface.XR)
    }

    @Test
    fun resolvePreviewCategories_homeScreenOnly_includesKeyguardByDefault() {
        val targets =
            AppWidgetSurfaceDetector.resolvePreviewCategories(
                AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
            )

        assertThat(targets)
            .containsExactly(
                AppWidgetSurface.MOBILE_HOME_SCREEN to
                    AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
                AppWidgetSurface.MOBILE_LOCK_SCREEN to
                    AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD,
            )
    }

    @Test
    fun resolvePreviewCategories_homeScreenAndNotKeyguard_excludesKeyguard() {
        val targets =
            AppWidgetSurfaceDetector.resolvePreviewCategories(
                AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN or
                    AppWidgetProviderInfo.WIDGET_CATEGORY_NOT_KEYGUARD
            )

        assertThat(targets)
            .containsExactly(
                AppWidgetSurface.MOBILE_HOME_SCREEN to
                    AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
            )
    }

    @Test
    fun resolvePreviewCategories_keyguardOnly_returnsOnlyKeyguard() {
        val targets =
            AppWidgetSurfaceDetector.resolvePreviewCategories(
                AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD
            )

        assertThat(targets)
            .containsExactly(
                AppWidgetSurface.MOBILE_LOCK_SCREEN to
                    AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD
            )
    }

    @Test
    fun resolvePreviewCategories_notKeyguardOnly_defaultsToHomeScreen() {
        val targets =
            AppWidgetSurfaceDetector.resolvePreviewCategories(
                AppWidgetProviderInfo.WIDGET_CATEGORY_NOT_KEYGUARD
            )

        assertThat(targets)
            .containsExactly(
                AppWidgetSurface.MOBILE_HOME_SCREEN to
                    AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
            )
    }

    @Test
    fun resolvePreviewCategories_homeScreenAndKeyguard_returnsBoth() {
        val targets =
            AppWidgetSurfaceDetector.resolvePreviewCategories(
                AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN or
                    AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD
            )

        assertThat(targets)
            .containsExactly(
                AppWidgetSurface.MOBILE_HOME_SCREEN to
                    AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
                AppWidgetSurface.MOBILE_LOCK_SCREEN to
                    AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD,
            )
    }

    @Test
    fun resolvePreviewCategories_notKeyguardAndKeyguard_suppressesKeyguard() {
        val targets =
            AppWidgetSurfaceDetector.resolvePreviewCategories(
                AppWidgetProviderInfo.WIDGET_CATEGORY_NOT_KEYGUARD or
                    AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD
            )

        assertThat(targets)
            .containsExactly(
                AppWidgetSurface.MOBILE_HOME_SCREEN to
                    AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
            )
    }

    @Test
    fun resolvePreviewCategories_unspecified_defaultsToHomeScreenAndKeyguard() {
        val targets = AppWidgetSurfaceDetector.resolvePreviewCategories(0)

        assertThat(targets)
            .containsExactly(
                AppWidgetSurface.MOBILE_HOME_SCREEN to
                    AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
                AppWidgetSurface.MOBILE_LOCK_SCREEN to
                    AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD,
            )
    }

    @Test
    fun resolvePreviewCategories_searchbox_returnsHomeScreenWithSearchbox() {
        val targets =
            AppWidgetSurfaceDetector.resolvePreviewCategories(
                AppWidgetProviderInfo.WIDGET_CATEGORY_SEARCHBOX
            )

        assertThat(targets)
            .containsExactly(
                AppWidgetSurface.MOBILE_HOME_SCREEN to
                    AppWidgetProviderInfo.WIDGET_CATEGORY_SEARCHBOX
            )
    }

    @Test
    fun resolvePreviewCategories_xrOnly_returnsOnlyXr() {
        val targets =
            AppWidgetSurfaceDetector.resolvePreviewCategories(
                AppWidgetSurfaceDetector.WIDGET_CATEGORY_XR
            )

        assertThat(targets)
            .containsExactly(AppWidgetSurface.XR to AppWidgetSurfaceDetector.WIDGET_CATEGORY_XR)
    }

    @Test
    fun resolvePreviewCategories_homeScreenAndXr_returnsHomeKeyguardAndXr() {
        val targets =
            AppWidgetSurfaceDetector.resolvePreviewCategories(
                AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN or
                    AppWidgetSurfaceDetector.WIDGET_CATEGORY_XR
            )

        assertThat(targets)
            .containsExactly(
                AppWidgetSurface.MOBILE_HOME_SCREEN to
                    AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
                AppWidgetSurface.MOBILE_LOCK_SCREEN to
                    AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD,
                AppWidgetSurface.XR to AppWidgetSurfaceDetector.WIDGET_CATEGORY_XR,
            )
    }

    @Test
    fun resolvePreviewCategories_homeScreenNotKeyguardAndXr_excludesKeyguard() {
        val targets =
            AppWidgetSurfaceDetector.resolvePreviewCategories(
                AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN or
                    AppWidgetProviderInfo.WIDGET_CATEGORY_NOT_KEYGUARD or
                    AppWidgetSurfaceDetector.WIDGET_CATEGORY_XR
            )

        assertThat(targets)
            .containsExactly(
                AppWidgetSurface.MOBILE_HOME_SCREEN to
                    AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
                AppWidgetSurface.XR to AppWidgetSurfaceDetector.WIDGET_CATEGORY_XR,
            )
    }

    @Test
    fun resolvePreviewCategories_keyguardAndXr_returnsKeyguardAndXr() {
        val targets =
            AppWidgetSurfaceDetector.resolvePreviewCategories(
                AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD or
                    AppWidgetSurfaceDetector.WIDGET_CATEGORY_XR
            )

        assertThat(targets)
            .containsExactly(
                AppWidgetSurface.MOBILE_LOCK_SCREEN to
                    AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD,
                AppWidgetSurface.XR to AppWidgetSurfaceDetector.WIDGET_CATEGORY_XR,
            )
    }

    @Test
    fun resolvePreviewCategories_notKeyguardAndXr_returnsOnlyXr() {
        val targets =
            AppWidgetSurfaceDetector.resolvePreviewCategories(
                AppWidgetProviderInfo.WIDGET_CATEGORY_NOT_KEYGUARD or
                    AppWidgetSurfaceDetector.WIDGET_CATEGORY_XR
            )

        assertThat(targets)
            .containsExactly(AppWidgetSurface.XR to AppWidgetSurfaceDetector.WIDGET_CATEGORY_XR)
    }

    @Test
    fun appWidgetSurface_tags_resolveCorrectly() {
        assertThat(AppWidgetSurface.MOBILE_HOME_SCREEN.tag).isEqualTo("home_screen")
        assertThat(AppWidgetSurface.MOBILE_LOCK_SCREEN.tag).isEqualTo("keyguard")
        assertThat(AppWidgetSurface.XR.tag).isEqualTo("xr")
    }

    @Test
    fun appWidgetSurface_constants_haveUnspecifiedDimensions() {
        val surfaces = AppWidgetSurface.ALL
        for (i in surfaces.indices) {
            assertThat(surfaces[i].dimensions).isEqualTo(GlanceSurfaceSize(0, 0))
        }
    }

    @Test
    fun appWidgetSurface_withDimensions_carriesDimensionsAndKeepsIdentity() {
        val placed = AppWidgetSurface.MOBILE_LOCK_SCREEN.withDimensions(GlanceSurfaceSize(348, 88))

        assertThat(placed.dimensions).isEqualTo(GlanceSurfaceSize(348, 88))
        assertThat(placed.tag).isEqualTo(AppWidgetSurface.MOBILE_LOCK_SCREEN.tag)
        assertThat(placed).isEqualTo(AppWidgetSurface.MOBILE_LOCK_SCREEN)
        assertThat(placed.hashCode()).isEqualTo(AppWidgetSurface.MOBILE_LOCK_SCREEN.hashCode())
        assertThat(placed).isNotEqualTo(AppWidgetSurface.MOBILE_HOME_SCREEN)
        // The constant itself is left untouched.
        assertThat(AppWidgetSurface.MOBILE_LOCK_SCREEN.dimensions)
            .isEqualTo(GlanceSurfaceSize(0, 0))
    }
}
