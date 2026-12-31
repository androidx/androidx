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
import android.content.pm.PackageManager
import android.os.Build
import androidx.glance.adaptive.appwidget.GlanceAdaptiveWidgetManager
import androidx.glance.adaptive.appwidget.matrix.remotecompose.RemoteComposeMatrixRenderer
import androidx.glance.adaptive.appwidget.matrix.remoteviews.RemoteViewsMatrixRenderer
import androidx.glance.adaptive.appwidget.renderer.AppWidgetRenderResult
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.appwidget.templates.list.ListMatrixSelector
import androidx.glance.adaptive.appwidget.templates.quickactions.QuickActionsMatrixSelector
import androidx.glance.adaptive.appwidget.templates.track.TrackMatrixSelector
import androidx.glance.adaptive.core.renderer.ArchetypeRenderer
import androidx.glance.adaptive.core.renderer.TemplateRenderer
import androidx.glance.adaptive.core.renderer.templateRenderer
import androidx.glance.adaptive.core.selection.ArchetypeSelector
import androidx.glance.adaptive.core.selection.SelectedLayoutPlan
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate

/**
 * Configures per-widget renderer registrations for the demo app:
 * - Registers [ChecklistListWidgetReceiver] with `.forWidget(...)` on all API levels so live
 *   checkbox `CallbackAction` taps deliver to [ToggleChecklistItemCallback].
 * - On API 37+ (`CINNAMON_BUN`) mobile surfaces, pins side-by-side comparison renderers regardless
 *   of the library's default backend selection: [TrackRemoteViewsWidgetReceiver] and the four
 *   `*ListRemoteViewsWidgetReceiver` widgets to [RemoteViewsMatrixRenderer], and
 *   [TrackRemoteComposeWidgetReceiver] to [RemoteComposeMatrixRenderer].
 *
 * Uses library-group APIs not available to external apps.
 */
// TODO(b/581392406): Replace with a public way to choose a renderer per widget.
class SamplesApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_APP_WIDGETS)) return
        val manager = GlanceAdaptiveWidgetManager(this)
        val surfaces =
            listOf(AppWidgetSurface.MOBILE_HOME_SCREEN, AppWidgetSurface.MOBILE_LOCK_SCREEN)
        val isApi37Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN

        // TODO(b/580007927): Drop ChecklistListWidgetReceiver.forWidget registration once the
        //  default renderer receives widgetName and widgetId automatically.
        val checklistRenderer =
            pairRenderer(
                ListMatrixSelector,
                if (isApi37Plus) {
                    RemoteComposeMatrixRenderer.forWidget(ChecklistListWidgetReceiver.WIDGET_NAME)
                } else {
                    RemoteViewsMatrixRenderer.forWidget(ChecklistListWidgetReceiver.WIDGET_NAME)
                },
            )
        for (surface in surfaces) {
            manager.registerRenderer(
                widgetName = ChecklistListWidgetReceiver.WIDGET_NAME,
                surface = surface,
                renderer = checklistRenderer,
            )
        }

        if (!isApi37Plus) return

        val trackRemoteViewsRenderer = pairRenderer(TrackMatrixSelector, RemoteViewsMatrixRenderer)
        val trackRemoteComposeRenderers =
            listOf(
                    TrackRemoteComposeWidgetReceiver.WIDGET_NAME,
                    MinimalTrackRemoteComposeWidgetReceiver.WIDGET_NAME,
                )
                .map { widgetName ->
                    widgetName to
                        pairRenderer(
                            TrackMatrixSelector,
                            RemoteComposeMatrixRenderer.forWidget(widgetName),
                        )
                }
        val minimalQuickActionsRemoteComposeRenderer =
            pairRenderer(
                QuickActionsMatrixSelector,
                RemoteComposeMatrixRenderer.forWidget(
                    MinimalQuickActionsWidgetReceiver.WIDGET_NAME
                ),
            )
        val listRemoteViewsRenderers =
            listOf(
                    CalendarListRemoteViewsWidgetReceiver.WIDGET_NAME,
                    MorningBriefListRemoteViewsWidgetReceiver.WIDGET_NAME,
                    NotesListRemoteViewsWidgetReceiver.WIDGET_NAME,
                    ChecklistListRemoteViewsWidgetReceiver.WIDGET_NAME,
                )
                .map { widgetName ->
                    widgetName to
                        pairRenderer(
                            ListMatrixSelector,
                            RemoteViewsMatrixRenderer.forWidget(widgetName),
                        )
                }
        for (surface in surfaces) {
            manager.registerRenderer(
                widgetName = TrackRemoteViewsWidgetReceiver.WIDGET_NAME,
                surface = surface,
                renderer = trackRemoteViewsRenderer,
            )
            for ((widgetName, renderer) in trackRemoteComposeRenderers) {
                manager.registerRenderer(
                    widgetName = widgetName,
                    surface = surface,
                    renderer = renderer,
                )
            }
            manager.registerRenderer(
                widgetName = MinimalQuickActionsWidgetReceiver.WIDGET_NAME,
                surface = surface,
                renderer = minimalQuickActionsRemoteComposeRenderer,
            )
            for ((widgetName, renderer) in listRemoteViewsRenderers) {
                manager.registerRenderer(
                    widgetName = widgetName,
                    surface = surface,
                    renderer = renderer,
                )
            }
        }
    }
}

private fun <T : GlanceAdaptiveTemplate, A : SelectedLayoutPlan<T>> pairRenderer(
    selector: ArchetypeSelector<T, AppWidgetSurface, A>,
    renderer: ArchetypeRenderer<T, AppWidgetSurface, A, AppWidgetRenderResult>,
): TemplateRenderer<T> {
    val render = templateRenderer(selector, renderer)
    return TemplateRenderer { template, surface -> render(template, surface as AppWidgetSurface) }
}
