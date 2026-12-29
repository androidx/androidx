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

import android.net.Uri
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.components.RemoteComposeActions
import androidx.glance.adaptive.appwidget.components.minibulb.MiniBulbContent
import androidx.glance.adaptive.appwidget.components.minibulb.MiniBulbDefaults
import androidx.glance.adaptive.appwidget.test.R as TestR
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.slots.IconTile
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Component screenshots of [MiniBulbContent] in RemoteCompose mirroring [MiniBulbScreenshotTest]:
 * active and inactive 56 dp mini bulbs, a 90 dp large bulb, and dark theme.
 */
@LargeTest
// Goldens are drawn on the API 35 emulator, as the screenshot rule requires.
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(Parameterized::class)
class MiniBulbRemoteComposeScreenshotTest(private val case: Case) {

    @get:Rule val screenshotRule = templateScreenshotRule()

    @Test
    fun matchesGolden() {
        val diameter = case.containerSize.value.toInt()
        screenshotRule.assertRemoteComposeAgainstGolden(
            dimensions = GlanceSurfaceSize(diameter, diameter),
            golden = case.golden,
            nightMode = case.nightMode,
        ) {
            BulbHost(tile = case.tile, containerSize = case.containerSize)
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
        internal val tile: IconTile,
        internal val containerSize: Dp = MiniBulbDefaults.DesignSize,
        internal val nightMode: Boolean = false,
    ) {
        override fun toString(): String = golden
    }

    companion object {
        private val ACTION = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://mini-bulb"))

        private val ActiveBulb =
            IconTile(
                icon = TestR.drawable.glance_adaptive_appwidget_test_glyph_lightbulb,
                label = "Living Room",
                action = ACTION,
                subtitle = TemplateText("On"),
                isActive = true,
            )

        private val InactiveBulb =
            IconTile(
                icon = TestR.drawable.glance_adaptive_appwidget_test_glyph_lightbulb,
                label = "Living Room",
                action = ACTION,
                subtitle = TemplateText("Off"),
                isActive = false,
            )

        @RemoteComposable
        @Composable
        private fun BulbHost(tile: IconTile, containerSize: Dp) {
            val taps = RemoteComposeActions(widgetName = null)
            // Wrap so bulb ColorTheme ops are emitted inside a LayoutComponent.
            RemoteBox(
                modifier = RemoteModifier.fillMaxSize(),
                contentAlignment = RemoteAlignment.Center,
            ) {
                MiniBulbContent(tile = tile, taps = taps, containerSize = containerSize)
            }
        }

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> =
            listOf(
                Case(
                    golden = "mini_bulb_remotecompose_active_56",
                    tile = ActiveBulb,
                    containerSize = 56.dp,
                ),
                Case(
                    golden = "mini_bulb_remotecompose_inactive_56",
                    tile = InactiveBulb,
                    containerSize = 56.dp,
                ),
                Case(
                    golden = "mini_bulb_remotecompose_active_90",
                    tile = ActiveBulb,
                    containerSize = 90.dp,
                ),
                Case(
                    golden = "mini_bulb_remotecompose_dark_56",
                    tile = ActiveBulb,
                    containerSize = 56.dp,
                    nightMode = true,
                ),
                Case(
                    golden = "mini_bulb_remotecompose_inactive_dark_56",
                    tile = InactiveBulb,
                    containerSize = 56.dp,
                    nightMode = true,
                ),
            )
    }
}
