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

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.glance.adaptive.core.templates.list.ListTemplate
import androidx.glance.adaptive.wear.GlanceAdaptiveWearWidget
import androidx.glance.wear.core.WearWidgetParams
import androidx.glance.wear.tooling.preview.GlanceWearWidgetPreview
import androidx.glance.wear.tooling.preview.SquircleAllWidgetPreviewParams
import androidx.glance.wear.tooling.preview.SquircleLargeWidgetPreviewParams

@Preview
@Composable
private fun WearListPreview(
    @PreviewParameter(SquircleAllWidgetPreviewParams::class) params: WearWidgetParams
) {
    GlanceWearWidgetPreview(widget = ListWearWidget(), params = params)
}

@Preview
@Composable
private fun WearListChecklistLargePreview(
    @PreviewParameter(SquircleLargeWidgetPreviewParams::class) params: WearWidgetParams
) {
    GlanceWearWidgetPreview(widget = ChecklistPreviewWearWidget(), params = params)
}

private class ChecklistPreviewWearWidget : GlanceAdaptiveWearWidget() {
    override val widgetName: String = "list_checklist_preview"

    override suspend fun provideTemplate(
        context: Context,
        params: WearWidgetParams,
    ): ListTemplate = ListSample.ChecklistSampleData
}
