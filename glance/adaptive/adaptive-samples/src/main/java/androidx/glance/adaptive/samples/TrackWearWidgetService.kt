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
import androidx.glance.adaptive.core.templates.track.TrackTemplate
import androidx.glance.adaptive.wear.GlanceAdaptiveWearWidget
import androidx.glance.wear.AssociateWithGlanceWearWidget
import androidx.glance.wear.GlanceWearWidget
import androidx.glance.wear.GlanceWearWidgetService
import androidx.glance.wear.core.WearWidgetParams

/**
 * Wear OS widget service for the Track adaptive demo widget.
 *
 * Associates [TrackWearWidget] with this service so [GlanceAdaptiveWidgetManager] can discover and
 * push template updates to active Wear widget placements.
 */
@AssociateWithGlanceWearWidget(TrackWearWidget::class)
class TrackWearWidgetService : GlanceWearWidgetService() {
    override val widget: GlanceWearWidget = TrackWearWidget()
}

/**
 * Wear OS implementation of the Track adaptive demo widget, sharing [TrackSample.SampleData] with
 * [TrackRemoteViewsWidgetReceiver] and [TrackRemoteComposeWidgetReceiver].
 */
internal class TrackWearWidget : GlanceAdaptiveWearWidget() {
    override val widgetName: String = WIDGET_NAME

    override suspend fun provideTemplate(
        context: Context,
        params: WearWidgetParams,
    ): TrackTemplate = TrackSample.SampleData

    internal companion object {
        const val WIDGET_NAME: String = "track_widget"
    }
}
