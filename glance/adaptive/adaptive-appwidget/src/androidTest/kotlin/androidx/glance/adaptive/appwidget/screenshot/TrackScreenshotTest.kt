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

import androidx.collection.intListOf
import androidx.glance.adaptive.appwidget.matrix.remoteviews.RemoteViewsMatrixRenderer
import androidx.glance.adaptive.appwidget.templates.track.TrackMatrixSelector
import androidx.glance.adaptive.appwidget.test.R as TestR
import androidx.glance.adaptive.core.renderer.templateRenderer
import androidx.glance.adaptive.core.templates.AdaptiveIcon
import androidx.glance.adaptive.core.templates.AdaptiveStatusTag
import androidx.glance.adaptive.core.templates.AdaptiveText
import androidx.glance.adaptive.core.templates.BarChart
import androidx.glance.adaptive.core.templates.ChartBar
import androidx.glance.adaptive.core.templates.ChartLabel
import androidx.glance.adaptive.core.templates.ProgressRing
import androidx.glance.adaptive.core.templates.track.TrackTemplate
import androidx.glance.adaptive.core.templates.track.trackTemplate
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Screenshots of the Track template for the design's Steps payload at every container of the
 * design's density matrix that Track draws, plus a large font scale and the dark theme.
 *
 * The lock screen's Mini strip is not covered: Track has no layout for it yet.
 *
 * Track draws through the library's default pipeline: [TrackMatrixSelector], then
 * [RemoteViewsMatrixRenderer].
 */
@LargeTest
// Goldens are drawn on the API 35 emulator, as the screenshot rule requires.
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@RunWith(Parameterized::class)
class TrackScreenshotTest(private val case: Case) {

    @get:Rule val screenshotRule = templateScreenshotRule()

    @Test
    fun matchesGolden() {
        screenshotRule.assertTemplateAgainstGolden(
            case.template,
            TrackRenderer,
            case.size,
            golden = case.golden,
            nightMode = case.nightMode,
            fontScale = case.fontScale,
        )
    }

    /**
     * One screenshot.
     *
     * @property golden Name of the golden, which also names the case.
     */
    class Case
    internal constructor(
        internal val golden: String,
        internal val template: TrackTemplate,
        internal val size: TierSize,
        internal val nightMode: Boolean = false,
        internal val fontScale: Float = 1f,
    ) {
        override fun toString(): String = golden
    }

    companion object {
        /** Draws Track as the library does by default for every AppWidget surface. */
        private val TrackRenderer = templateRenderer(TrackMatrixSelector, RemoteViewsMatrixRenderer)

        /** Daily steps: a ring, the step count, a week of steps and supporting values. */
        private val Steps =
            track(
                primary = "11,056",
                secondary = "Steps",
                progress = 0.55f,
                supporting = "Goal 55%",
            )

        /** Daily steps with a trailing status tag to keep RemoteViews badge golden coverage. */
        private val StepsWithStatusTag =
            track(
                primary = "11,056",
                secondary = "Steps",
                progress = 0.55f,
                supporting = "Goal 55%",
                includeStatusTag = true,
            )

        /**
         * Builds a Track Steps payload using semantic slot components matching the design's
         * goldens.
         *
         * @param primary The headline value.
         * @param secondary The label of the headline value.
         * @param progress The ring's progress.
         * @param supporting The first supporting value.
         * @param includeStatusTag Whether to place an [AdaptiveStatusTag] in the third slot.
         */
        private fun track(
            primary: String,
            secondary: String,
            progress: Float,
            supporting: String,
            includeStatusTag: Boolean = false,
        ): TrackTemplate = trackTemplate {
            smallVisual(
                ProgressRing(
                    progress = progress,
                    icon =
                        AdaptiveIcon.fromResource(
                            TestR.drawable.glance_adaptive_appwidget_track_screenshot_steps_glyph
                        ),
                )
            )
            primary(AdaptiveText(primary))
            secondary(AdaptiveText(secondary))
            heroVisual(
                BarChart(
                    bars =
                        listOf(
                            ChartBar(0.23f, "T"),
                            ChartBar(0.45f, "F"),
                            ChartBar(0.65f, "S"),
                            ChartBar(0.95f, "S", isEmphasized = true),
                            ChartBar(0.30f, "M"),
                            ChartBar(0.80f, "T"),
                            ChartBar(0.94f, "W", isEmphasized = true),
                        ),
                    startLabel = ChartLabel(AdaptiveText("7 Day Avg")),
                    endLabel = ChartLabel(AdaptiveText("13,843 steps")),
                )
            )
            supporting {
                add(AdaptiveText(supporting))
                add(AdaptiveText("3,118 to go"))
                if (includeStatusTag) {
                    add(
                        AdaptiveStatusTag(
                            label = "Z2",
                            outlineColor = 0xFFFFE347.toInt(),
                            dotColors =
                                intListOf(
                                    0xFFFFA4A4.toInt(),
                                    0xFFA0FF47.toInt(),
                                    0xFF47A6FF.toInt(),
                                ),
                        )
                    )
                } else {
                    add(AdaptiveText("Avg 13.8K"))
                }
            }
        }

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> = buildList {
            for (size in TierSize.entries) {
                if (size == TierSize.MINI_STRIP) continue
                add(Case("track_steps_${size.name.lowercase()}", Steps, size))
            }
            add(Case("track_steps_status_tag_w4h4", StepsWithStatusTag, TierSize.W4H4))
            add(Case("track_steps_w4h4_fontscale2", Steps, TierSize.W4H4, fontScale = 2f))
            add(Case("track_steps_w4h4_dark", Steps, TierSize.W4H4, nightMode = true))
            add(Case("track_steps_w4h5_dark", Steps, TierSize.W4H5, nightMode = true))
        }
    }
}
