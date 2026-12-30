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
import androidx.glance.adaptive.appwidget.components.minibulb.MiniBulbDefaults
import androidx.glance.adaptive.appwidget.components.minibulb.buildMiniBulbRemoteViews
import androidx.glance.adaptive.appwidget.components.setSlot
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
 * Component screenshots of [buildMiniBulbRemoteViews] covering active and inactive 56 dp mini
 * bulbs, a 90 dp large bulb, and dark theme.
 */
@LargeTest
// Goldens are drawn on the API 35 emulator, as the screenshot rule requires.
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(Parameterized::class)
class MiniBulbScreenshotTest(private val case: Case) {

    @get:Rule val screenshotRule = templateScreenshotRule()

    @Test
    fun matchesGolden() {
        val diameter = case.containerSize.value.toInt()
        screenshotRule.assertRemoteViewsAgainstGolden(
            dimensions = GlanceSurfaceSize(diameter, diameter),
            golden = case.golden,
            nightMode = case.nightMode,
        ) { context ->
            buildBulbHost(
                context = context,
                tile = case.tile,
                containerSize = case.containerSize,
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

        private fun buildBulbHost(
            context: Context,
            tile: IconTile,
            containerSize: Dp,
        ): RemoteViews {
            val taps = RemoteViewsActions(context, widgetName = null)
            val host =
                RemoteViews(
                    context.packageName,
                    R.layout.glance_adaptive_appwidget_remoteviews_matrix_bulb,
                )
            host.setSlot(
                android.R.id.background,
                buildMiniBulbRemoteViews(taps, tile, containerSize),
                tappable = taps.isTappable(tile.action),
            )
            return host
        }

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> =
            listOf(
                Case(
                    golden = "mini_bulb_remoteviews_active_56",
                    tile = ActiveBulb,
                    containerSize = 56.dp,
                ),
                Case(
                    golden = "mini_bulb_remoteviews_inactive_56",
                    tile = InactiveBulb,
                    containerSize = 56.dp,
                ),
                Case(
                    golden = "mini_bulb_remoteviews_active_90",
                    tile = ActiveBulb,
                    containerSize = 90.dp,
                ),
                Case(
                    golden = "mini_bulb_remoteviews_dark_56",
                    tile = ActiveBulb,
                    containerSize = 56.dp,
                    nightMode = true,
                ),
                Case(
                    golden = "mini_bulb_remoteviews_inactive_dark_56",
                    tile = InactiveBulb,
                    containerSize = 56.dp,
                    nightMode = true,
                ),
            )
    }
}
