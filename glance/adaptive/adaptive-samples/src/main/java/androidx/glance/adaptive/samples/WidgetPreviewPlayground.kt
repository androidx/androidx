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

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.core.selection.GlanceSurface
import androidx.glance.adaptive.core.templates.AdaptiveIcon
import androidx.glance.adaptive.core.templates.AdaptiveStatusTag
import androidx.glance.adaptive.core.templates.AdaptiveText
import androidx.glance.adaptive.core.templates.BarChart
import androidx.glance.adaptive.core.templates.ChartBar
import androidx.glance.adaptive.core.templates.ChartLabel
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.glance.adaptive.core.templates.ProgressRing
import androidx.glance.adaptive.core.templates.track.trackTemplate
import androidx.glance.adaptive.tooling.preview.AdaptiveCrossSurfacePreview
import androidx.glance.adaptive.tooling.preview.AdaptiveHomeScreenPreviews
import androidx.glance.adaptive.tooling.preview.AdaptiveLockScreenPreviews
import androidx.glance.adaptive.tooling.preview.AdaptivePreviewDefaults
import androidx.glance.adaptive.tooling.preview.AdaptiveTemplatePreview
import androidx.glance.adaptive.tooling.preview.PREVIEW_BACKGROUND_COLOR

// TODO(b/587826258): Add dark/fontScale previews, backend toggle, compact overview mode, and
//  neutral backdrop for dark theme contrast.
private object PlaygroundSettings {
    val surfaces: Set<GlanceSurface> = AdaptivePreviewDefaults.AllSurfaces
}

private fun playgroundPayload(): GlanceAdaptiveTemplate = trackTemplate {
    smallVisual(
        ProgressRing(
            progress = 0.78f,
            icon = AdaptiveIcon.fromResource(R.drawable.ic_steps),
        )
    )
    primary(AdaptiveText("11,056", redactedText = "--"))
    secondary(AdaptiveText("Steps"))
    heroVisual(
        BarChart(
            bars =
                listOf(
                    ChartBar(0.65f, "M"),
                    ChartBar(1.0f, "T", isEmphasized = true),
                    ChartBar(0.80f, "W"),
                    ChartBar(1.0f, "T", isEmphasized = true),
                    ChartBar(0.45f, "F"),
                    ChartBar(1.0f, "S", isEmphasized = true),
                    ChartBar(0.55f, "S"),
                ),
            startLabel = ChartLabel(AdaptiveText("7 Day Avg")),
            endLabel =
                ChartLabel(
                    AdaptiveText("13,843", redactedText = "--"),
                    icon = AdaptiveIcon.fromResource(R.drawable.ic_arrow_up),
                ),
        )
    )
    supporting {
        add(AdaptiveText("78%", redactedText = "--"))
        add(AdaptiveText("3,118 to go", redactedText = "--"))
        add(AdaptiveStatusTag("Z2"))
    }
}

@Preview(
    name = "Cross-Surface Overview",
    group = "Overview",
    widthDp = 980,
    heightDp = 1100,
    showBackground = true,
    backgroundColor = PREVIEW_BACKGROUND_COLOR,
)
@Composable
private fun PlaygroundOverviewPreview() {
    AdaptiveCrossSurfacePreview(surfaces = PlaygroundSettings.surfaces) { playgroundPayload() }
}

@AdaptiveHomeScreenPreviews
@Composable
private fun PlaygroundHomeScreenPreview() {
    AdaptiveTemplatePreview { playgroundPayload() }
}

@AdaptiveLockScreenPreviews
@Composable
private fun PlaygroundLockScreenPreview() {
    AdaptiveTemplatePreview(surface = AppWidgetSurface.MOBILE_LOCK_SCREEN) { playgroundPayload() }
}
