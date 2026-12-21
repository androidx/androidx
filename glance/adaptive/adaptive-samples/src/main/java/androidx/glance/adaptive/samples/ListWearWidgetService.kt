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
import androidx.glance.adaptive.core.GlanceAdaptiveWidgetManager
import androidx.glance.adaptive.core.templates.list.ListTemplate
import androidx.glance.adaptive.wear.GlanceAdaptiveWearWidget
import androidx.glance.wear.AssociateWithGlanceWearWidget
import androidx.glance.wear.GlanceWearWidget
import androidx.glance.wear.GlanceWearWidgetService
import androidx.glance.wear.core.WearWidgetParams

/**
 * Wear OS widget service for the List adaptive demo widget.
 *
 * Associates [ListWearWidget] with this service so [GlanceAdaptiveWidgetManager] can discover and
 * push template updates to active Wear widget placements.
 */
@AssociateWithGlanceWearWidget(ListWearWidget::class)
class ListWearWidgetService : GlanceWearWidgetService() {
    override val widget: GlanceWearWidget = ListWearWidget()
}

/** Wear OS implementation of the Calendar agenda List adaptive demo widget. */
internal class ListWearWidget : GlanceAdaptiveWearWidget() {
    override val widgetName: String = WIDGET_NAME

    override val initialTemplate: ListTemplate = ListSample.SampleData

    override suspend fun provideTemplate(
        context: Context,
        params: WearWidgetParams,
    ): ListTemplate = ListSample.currentSampleData()

    internal companion object {
        const val WIDGET_NAME: String = "list_widget"
    }
}
