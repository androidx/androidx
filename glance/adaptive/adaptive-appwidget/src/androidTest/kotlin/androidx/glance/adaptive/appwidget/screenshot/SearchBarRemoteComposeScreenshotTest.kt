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

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Build
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.components.RemoteComposeActions
import androidx.glance.adaptive.appwidget.components.RemoteComposePalette
import androidx.glance.adaptive.appwidget.components.searchbar.SearchBarContent
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Component screenshots of [SearchBarContent] in RemoteCompose mirroring [SearchBarScreenshotTest]:
 * W4 full pill, W2 narrow truncation, W1 icon-only pill, dark theme, and large font scale.
 */
@LargeTest
// Goldens are drawn on the API 35 emulator, as the screenshot rule requires.
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(Parameterized::class)
class SearchBarRemoteComposeScreenshotTest(private val case: Case) {

    @get:Rule val screenshotRule = templateScreenshotRule()

    @Test
    fun matchesGolden() {
        screenshotRule.assertRemoteComposeAgainstGolden(
            dimensions = case.dimensions,
            golden = case.golden,
            nightMode = case.nightMode,
            fontScale = case.fontScale,
        ) {
            SearchBarCard(
                hint = case.hint,
                cardPadding = case.cardPadding,
                showHint = case.showHint,
            )
        }
    }

    /**
     * One RemoteCompose component screenshot case.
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
        private const val DEFAULT_CARD_CORNER_RADIUS_DP = 28f
        private val ACTION = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://search"))

        @RemoteComposable
        @Composable
        private fun SearchBarCard(
            hint: String,
            cardPadding: Dp,
            showHint: Boolean,
        ) {
            val taps = RemoteComposeActions(widgetName = null)
            val cornerRadius = resolveCardCornerRadius()

            // Wrap so widgetBackground's ColorTheme is emitted inside a LayoutComponent.
            RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
                RemoteBox(
                    modifier =
                        RemoteModifier.fillMaxSize()
                            .clip(RemoteRoundedCornerShape(cornerRadius.rdp))
                            .background(RemoteComposePalette.widgetBackground)
                            .padding(cardPadding.rdp),
                    contentAlignment = RemoteAlignment.Center,
                ) {
                    SearchBarContent(
                        hint = hint,
                        action = ACTION,
                        taps = taps,
                        showHint = showHint,
                    )
                }
            }
        }

        @SuppressLint("InlinedApi")
        @Composable
        private fun resolveCardCornerRadius(): Dp {
            val resources = LocalResources.current
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val px = resources.getDimension(android.R.dimen.system_app_widget_background_radius)
                if (px > 0f) (px / resources.displayMetrics.density).dp
                else DEFAULT_CARD_CORNER_RADIUS_DP.dp
            } else {
                DEFAULT_CARD_CORNER_RADIUS_DP.dp
            }
        }

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> =
            listOf(
                Case(
                    golden = "search_bar_remotecompose_w4",
                    hint = "Search",
                    dimensions = GlanceSurfaceSize(344, 72),
                ),
                Case(
                    golden = "search_bar_remotecompose_w2_long_hint",
                    hint = "Search devices and routines",
                    dimensions = GlanceSurfaceSize(177, 72),
                ),
                Case(
                    golden = "search_bar_remotecompose_w1_icon_only",
                    hint = "Search",
                    dimensions = GlanceSurfaceSize(88, 64),
                    cardPadding = 8.dp,
                    showHint = false,
                ),
                Case(
                    golden = "search_bar_remotecompose_dark",
                    hint = "Search",
                    dimensions = GlanceSurfaceSize(344, 72),
                    nightMode = true,
                ),
                Case(
                    golden = "search_bar_remotecompose_fontscale2",
                    hint = "Search",
                    dimensions = GlanceSurfaceSize(344, 72),
                    fontScale = 2f,
                ),
            )
    }
}
