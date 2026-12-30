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

package androidx.glance.adaptive.samples

import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.templates.AdaptiveIcon
import androidx.glance.adaptive.core.templates.AdaptiveText
import androidx.glance.adaptive.core.templates.BarChart
import androidx.glance.adaptive.core.templates.ChartBar
import androidx.glance.adaptive.core.templates.ChartLabel
import androidx.glance.adaptive.core.templates.ProgressRing
import androidx.glance.adaptive.core.templates.track.trackTemplate

/**
 * Shared [trackTemplate] payload used by [TrackRemoteViewsWidgetReceiver],
 * [TrackRemoteComposeWidgetReceiver], and [TrackWearWidget] so the renderers can be compared side
 * by side across Phone, XR, and Wear OS.
 */
internal object TrackSample {
    private val WeeklySteps =
        listOf(
            ChartBar(0.23f, "T"),
            ChartBar(0.45f, "F"),
            ChartBar(0.65f, "S"),
            ChartBar(0.95f, "S", isEmphasized = true),
            ChartBar(0.30f, "M"),
            ChartBar(0.80f, "T"),
            ChartBar(0.94f, "W", isEmphasized = true),
        )

    val SampleData = trackTemplate {
        smallVisual(
            ProgressRing(progress = 0.78f, icon = AdaptiveIcon.fromResource(R.drawable.ic_steps))
        )
        primary(AdaptiveText("11,056", redactedText = "--"))
        secondary(AdaptiveText("Steps"))
        heroVisual(
            BarChart(
                bars = WeeklySteps,
                startLabel = ChartLabel(AdaptiveText("7 Day Avg")),
                endLabel =
                    ChartLabel(
                        AdaptiveText("13,843", redactedText = "--"),
                        icon = AdaptiveIcon.fromResource(R.drawable.ic_arrow_up),
                    ),
            )
        )
        supporting {
            add(AdaptiveText("Goal 78%", redactedText = "--"))
            add(AdaptiveText("3,118 to go", redactedText = "--"))
            add(AdaptiveText("Avg 13.8K", redactedText = "--"))
        }
        action(GlanceAdaptiveAction.OpenAppAction)
    }
}
