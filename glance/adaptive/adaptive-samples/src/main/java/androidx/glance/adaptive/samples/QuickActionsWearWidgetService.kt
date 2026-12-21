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
import androidx.glance.adaptive.core.templates.quickactions.QuickActionsTemplate
import androidx.glance.adaptive.wear.GlanceAdaptiveWearWidget
import androidx.glance.wear.AssociateWithGlanceWearWidget
import androidx.glance.wear.GlanceWearWidget
import androidx.glance.wear.GlanceWearWidgetService
import androidx.glance.wear.core.WearWidgetParams

/**
 * Wear OS widget service for the Workouts Quick Actions adaptive demo widget.
 *
 * Associates [WorkoutsQuickActionsWearWidget] with this service so [GlanceAdaptiveWidgetManager]
 * can discover and push template updates to active Wear widget placements.
 */
@AssociateWithGlanceWearWidget(WorkoutsQuickActionsWearWidget::class)
class WorkoutsQuickActionsWearWidgetService : GlanceWearWidgetService() {
    override val widget: GlanceWearWidget = WorkoutsQuickActionsWearWidget()
}

/**
 * Wear OS implementation of the Workouts Quick Actions adaptive demo widget, sharing
 * [WorkoutsQuickActionsWidgetReceiver.SampleData] and
 * [WorkoutsQuickActionsWidgetReceiver.WIDGET_NAME] with the AppWidget sample.
 */
internal class WorkoutsQuickActionsWearWidget : GlanceAdaptiveWearWidget() {
    override val widgetName: String = WorkoutsQuickActionsWidgetReceiver.WIDGET_NAME

    override suspend fun provideTemplate(
        context: Context,
        params: WearWidgetParams,
    ): QuickActionsTemplate = WorkoutsQuickActionsWidgetReceiver.SampleData
}
