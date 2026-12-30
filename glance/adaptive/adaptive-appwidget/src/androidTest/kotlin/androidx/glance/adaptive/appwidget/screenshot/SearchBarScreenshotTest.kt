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
import androidx.glance.adaptive.appwidget.components.density
import androidx.glance.adaptive.appwidget.components.searchbar.buildSearchBarRemoteViews
import androidx.glance.adaptive.appwidget.components.setSlot
import androidx.glance.adaptive.appwidget.components.toPx
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Component screenshots of [buildSearchBarRemoteViews] covering W4 full pill, W2 narrow truncation,
 * W1 icon-only pill, dark theme, and large font scale.
 */
@LargeTest
// Goldens are drawn on the API 35 emulator, as the screenshot rule requires.
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(Parameterized::class)
class SearchBarScreenshotTest(private val case: Case) {

    @get:Rule val screenshotRule = templateScreenshotRule()

    @Test
    fun matchesGolden() {
        screenshotRule.assertRemoteViewsAgainstGolden(
            dimensions = case.dimensions,
            golden = case.golden,
            nightMode = case.nightMode,
            fontScale = case.fontScale,
        ) { context ->
            buildSearchBarCard(
                context = context,
                hint = case.hint,
                cardPadding = case.cardPadding,
                showHint = case.showHint,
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
        internal val hint: String,
        internal val dimensions: GlanceSurfaceSize,
        internal val cardPadding: Dp = 12.dp,
        internal val showHint: Boolean = true,
        internal val nightMode: Boolean = false,
        internal val fontScale: Float = 1f,
    ) {
        override fun toString(): String = golden
    }

    companion object {
        private val ACTION = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://search"))

        private fun buildSearchBarCard(
            context: Context,
            hint: String,
            cardPadding: Dp,
            showHint: Boolean,
        ): RemoteViews {
            val taps = RemoteViewsActions(context, widgetName = null)
            val padPx = cardPadding.toPx(context.density)
            val card =
                RemoteViews(
                    context.packageName,
                    R.layout.glance_adaptive_appwidget_remoteviews_matrix_card,
                )
            card.setViewPadding(android.R.id.background, padPx, padPx, padPx, padPx)
            card.setSlot(
                R.id.glance_adaptive_appwidget_remoteviews_slot_header,
                buildSearchBarRemoteViews(
                    taps = taps,
                    hint = hint,
                    action = ACTION,
                    showHint = showHint,
                ),
                tappable = true,
            )
            return card
        }

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> =
            listOf(
                Case(
                    golden = "search_bar_remoteviews_w4",
                    hint = "Search",
                    dimensions = GlanceSurfaceSize(344, 72),
                ),
                Case(
                    golden = "search_bar_remoteviews_w2_long_hint",
                    hint = "Search devices and routines",
                    dimensions = GlanceSurfaceSize(177, 72),
                ),
                Case(
                    golden = "search_bar_remoteviews_w1_icon_only",
                    hint = "Search",
                    dimensions = GlanceSurfaceSize(88, 64),
                    cardPadding = 8.dp,
                    showHint = false,
                ),
                Case(
                    golden = "search_bar_remoteviews_dark",
                    hint = "Search",
                    dimensions = GlanceSurfaceSize(344, 72),
                    nightMode = true,
                ),
                Case(
                    golden = "search_bar_remoteviews_fontscale2",
                    hint = "Search",
                    dimensions = GlanceSurfaceSize(344, 72),
                    fontScale = 2f,
                ),
            )
    }
}
