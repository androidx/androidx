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

package androidx.glance.adaptive.appwidget.screenshot

import android.content.Context
import android.net.Uri
import android.widget.RemoteViews
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.R
import androidx.glance.adaptive.appwidget.components.RemoteViewsActions
import androidx.glance.adaptive.appwidget.components.appheader.buildAppHeaderRemoteViews
import androidx.glance.adaptive.appwidget.components.density
import androidx.glance.adaptive.appwidget.components.setSlot
import androidx.glance.adaptive.appwidget.components.toPx
import androidx.glance.adaptive.appwidget.test.R as TestR
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.slots.IconButton
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Component screenshots of [buildAppHeaderRemoteViews] covering W4 with action, W4 title-only, W2
 * long-title truncation, W1 logo-only, dark theme, and large font scale.
 */
@LargeTest
// Goldens are drawn on the API 35 emulator, as the screenshot rule requires.
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(Parameterized::class)
class AppHeaderScreenshotTest(private val case: Case) {

    @get:Rule val screenshotRule = templateScreenshotRule()

    @Test
    fun matchesGolden() {
        screenshotRule.assertRemoteViewsAgainstGolden(
            dimensions = case.dimensions,
            golden = case.golden,
            nightMode = case.nightMode,
            fontScale = case.fontScale,
        ) { context ->
            buildAppHeaderCard(
                context = context,
                title = case.title,
                action = case.action,
                cardPadding = case.cardPadding,
                showTitle = case.showTitle,
                showAction = case.showAction,
            )
        }
    }

    /**
     * One component screenshot case.
     *
     * @property golden Name of the golden, which also names the test parameter.
     */
    class Case
    internal constructor(
        internal val golden: String,
        internal val title: String,
        internal val dimensions: GlanceSurfaceSize,
        internal val action: IconButton? = RefreshAction,
        internal val cardPadding: Dp = 12.dp,
        internal val showTitle: Boolean = true,
        internal val showAction: Boolean = true,
        internal val nightMode: Boolean = false,
        internal val fontScale: Float = 1f,
    ) {
        override fun toString(): String = golden
    }

    companion object {
        private val ACTION = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://refresh"))

        private val RefreshAction =
            IconButton(
                icon = TestR.drawable.glance_adaptive_appwidget_test_glyph_refresh,
                contentDescription = "Refresh",
                action = ACTION,
            )

        private fun buildAppHeaderCard(
            context: Context,
            title: String,
            action: IconButton?,
            cardPadding: Dp,
            showTitle: Boolean,
            showAction: Boolean,
        ): RemoteViews {
            val taps = RemoteViewsActions(context, widgetName = null)
            val padPx = cardPadding.toPx(context.density)
            val appIcon =
                requireNotNull(
                    context.getDrawable(TestR.drawable.glance_adaptive_appwidget_test_app_icon)
                )
            val card =
                RemoteViews(
                    context.packageName,
                    R.layout.glance_adaptive_appwidget_remoteviews_matrix_card,
                )
            card.setViewPadding(android.R.id.background, padPx, padPx, padPx, padPx)
            card.setSlot(
                R.id.glance_adaptive_appwidget_remoteviews_slot_header,
                buildAppHeaderRemoteViews(
                    taps = taps,
                    title = title,
                    action = action,
                    showTitle = showTitle,
                    showAction = showAction,
                    appIconOverride = appIcon,
                ),
            )
            return card
        }

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> =
            listOf(
                Case(
                    golden = "app_header_remoteviews_w4_with_action",
                    title = "Smart Home",
                    dimensions = GlanceSurfaceSize(344, 72),
                ),
                Case(
                    golden = "app_header_remoteviews_w4_title_only",
                    title = "Smart Home",
                    action = null,
                    dimensions = GlanceSurfaceSize(344, 56),
                ),
                Case(
                    golden = "app_header_remoteviews_w2_long_title",
                    title = "Smart Home Automation Hub",
                    showAction = false,
                    dimensions = GlanceSurfaceSize(177, 56),
                ),
                Case(
                    golden = "app_header_remoteviews_w1_icon_only",
                    title = "Smart Home",
                    cardPadding = 8.dp,
                    showTitle = false,
                    showAction = false,
                    dimensions = GlanceSurfaceSize(88, 40),
                ),
                Case(
                    golden = "app_header_remoteviews_dark",
                    title = "Smart Home",
                    dimensions = GlanceSurfaceSize(344, 72),
                    nightMode = true,
                ),
                Case(
                    golden = "app_header_remoteviews_fontscale2",
                    title = "Smart Home",
                    dimensions = GlanceSurfaceSize(344, 72),
                    fontScale = 2f,
                ),
            )
    }
}
