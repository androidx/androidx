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

import android.app.Application
import android.os.Build
import androidx.glance.adaptive.appwidget.GlanceAdaptiveWidgetManager
import androidx.glance.adaptive.appwidget.matrix.remotecompose.RemoteComposeMatrixRenderer
import androidx.glance.adaptive.appwidget.matrix.remoteviews.RemoteViewsMatrixRenderer
import androidx.glance.adaptive.appwidget.registerRenderer
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.appwidget.templates.track.TrackMatrixSelector
import androidx.glance.adaptive.core.renderer.TemplateRenderer

/**
 * Pins [TrackRemoteViewsWidgetReceiver] to [RemoteViewsMatrixRenderer] and
 * [TrackRemoteComposeWidgetReceiver] to [RemoteComposeMatrixRenderer] on API 37+ (`CINNAMON_BUN`)
 * mobile surfaces so both Track sample widgets stay locked to their named backend regardless of the
 * library's default backend selection.
 *
 * Uses library-group APIs not available to external apps.
 */
// TODO(b/581392406): Replace with a public way to choose a renderer per widget.
class SamplesApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN) return
        val manager = GlanceAdaptiveWidgetManager(this)
        val remoteViewsRenderer = TemplateRenderer(TrackMatrixSelector, RemoteViewsMatrixRenderer)
        val remoteComposeRenderer =
            TemplateRenderer(
                TrackMatrixSelector,
                RemoteComposeMatrixRenderer.forWidget(TrackRemoteComposeWidgetReceiver.WIDGET_NAME),
            )
        for (surface in
            listOf(AppWidgetSurface.MOBILE_HOME_SCREEN, AppWidgetSurface.MOBILE_LOCK_SCREEN)) {
            manager.registerRenderer(
                widgetName = TrackRemoteViewsWidgetReceiver.WIDGET_NAME,
                surface = surface,
                renderer = remoteViewsRenderer,
            )
            manager.registerRenderer(
                widgetName = TrackRemoteComposeWidgetReceiver.WIDGET_NAME,
                surface = surface,
                renderer = remoteComposeRenderer,
            )
        }
    }
}
