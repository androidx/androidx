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

import androidx.collection.floatListOf
import androidx.collection.intListOf
import androidx.glance.adaptive.appwidget.matrix.remotecompose.RemoteComposeMatrixRenderer
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.appwidget.templates.track.TrackMatrixSelector
import androidx.glance.adaptive.appwidget.test.R as TestR
import androidx.glance.adaptive.core.renderer.TemplateRenderer
import androidx.glance.adaptive.core.slots.Badge
import androidx.glance.adaptive.core.slots.ChartLabel
import androidx.glance.adaptive.core.slots.Graph
import androidx.glance.adaptive.core.slots.Ring
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.track.TrackTemplate
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Screenshots of [TrackTemplate] rendered through [TrackMatrixSelector] and
 * [RemoteComposeMatrixRenderer] across all supported [TierSize] containers, large font scale, dark
 * theme, and lock-screen redaction.
 */
@LargeTest
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(Parameterized::class)
class TrackRemoteComposeScreenshotTest(private val case: Case) {

    @get:Rule val screenshotRule = templateScreenshotRule()

    @Test
    fun matchesGolden() {
        screenshotRule.assertTemplateAgainstGolden(
            case.template,
            TrackRenderer,
            case.size,
            golden = case.golden,
            surface = case.surface ?: case.size.surface,
            nightMode = case.nightMode,
            fontScale = case.fontScale,
        )
    }

    /** One screenshot case, named by [golden]. */
    class Case
    internal constructor(
        internal val golden: String,
        internal val template: TrackTemplate,
        internal val size: TierSize,
        internal val surface: AppWidgetSurface? = null,
        internal val nightMode: Boolean = false,
        internal val fontScale: Float = 1f,
    ) {
        override fun toString(): String = golden
    }

    companion object {
        private val TrackRenderer =
            TemplateRenderer(TrackMatrixSelector, RemoteComposeMatrixRenderer)

        private val ActiveMinutes = activeMinutes()

        private val RedactedActiveMinutes = activeMinutes(sensitiveReplacement = "--")

        private fun activeMinutes(sensitiveReplacement: String? = null): TrackTemplate =
            TrackTemplate(
                leading =
                    Ring(
                        progress = 0.80f,
                        icon = TestR.drawable.glance_adaptive_appwidget_test_glyph_run,
                    ),
                primary = TemplateText("48", sensitiveReplacement = sensitiveReplacement),
                secondary = TemplateText("Active min"),
                hero =
                    Graph(
                        values = floatListOf(0f, 38f, 65f, 45f, 72f, 54f, 60f),
                        labels = listOf("M", "T", "W", "T", "F", "S", "S"),
                        goal = 60f,
                        startLabel = ChartLabel("Weekly avg"),
                        endLabel =
                            ChartLabel(
                                "48 min",
                                icon = TestR.drawable.glance_adaptive_appwidget_test_glyph_timer,
                            ),
                    ),
                supporting =
                    listOf(
                        TemplateText("80%", sensitiveReplacement = sensitiveReplacement),
                        TemplateText("12 min left", sensitiveReplacement = sensitiveReplacement),
                        Badge(
                            label = "Z4",
                            outlineColor = 0xFF47A6FF.toInt(),
                            dotColors = intListOf(0xFF47A6FF.toInt(), 0xFFFFE347.toInt()),
                        ),
                    ),
            )

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> = buildList {
            for (size in TierSize.entries) {
                // TrackMatrixSelector has no MINI_STRIP (176x24 dp) layout yet.
                if (size == TierSize.MINI_STRIP) continue
                add(
                    Case(
                        "track_remotecompose_active_minutes_${size.name.lowercase()}",
                        ActiveMinutes,
                        size,
                    )
                )
            }
            add(
                Case(
                    "track_remotecompose_active_minutes_w4h4_fontscale2",
                    ActiveMinutes,
                    TierSize.W4H4,
                    fontScale = 2f,
                )
            )
            add(
                Case(
                    "track_remotecompose_active_minutes_w4h4_dark",
                    ActiveMinutes,
                    TierSize.W4H4,
                    nightMode = true,
                )
            )
            add(
                Case(
                    "track_remotecompose_active_minutes_mini_bulb_redacted",
                    RedactedActiveMinutes,
                    TierSize.MINI_BULB,
                )
            )
            add(
                Case(
                    "track_remotecompose_active_minutes_w2h1_redacted",
                    RedactedActiveMinutes,
                    TierSize.W2H1,
                    surface = AppWidgetSurface.MOBILE_LOCK_SCREEN,
                )
            )
        }
    }
}
