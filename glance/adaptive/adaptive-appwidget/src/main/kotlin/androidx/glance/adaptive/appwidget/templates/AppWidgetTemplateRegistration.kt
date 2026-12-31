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

package androidx.glance.adaptive.appwidget.templates

import android.os.Build
import androidx.glance.adaptive.appwidget.matrix.MatrixContent
import androidx.glance.adaptive.appwidget.renderer.AppWidgetRenderResult
import androidx.glance.adaptive.appwidget.renderer.RemoteComposeTemplateRenderer
import androidx.glance.adaptive.appwidget.renderer.RemoteViewsTemplateRenderer
import androidx.glance.adaptive.appwidget.selection.AppWidgetSelectionResult
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.core.renderer.ArchetypeRenderer
import androidx.glance.adaptive.core.renderer.DefaultRendererRegistration
import androidx.glance.adaptive.core.renderer.defaultRenderer
import androidx.glance.adaptive.core.renderer.templateRenderer
import androidx.glance.adaptive.core.selection.ArchetypeSelector
import androidx.glance.adaptive.core.selection.SelectedLayoutPlan
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate

/**
 * Minimum SDK level supporting RemoteCompose AppWidget rendering: API 37
 * ([Build.VERSION_CODES.CINNAMON_BUN]).
 */
private const val REMOTE_COMPOSE_MIN_SDK = Build.VERSION_CODES.CINNAMON_BUN

/**
 * Built-in runtime renderer, selector, and optional RemoteCompose preview renderer for a
 * [GlanceAdaptiveTemplate] of type [T].
 *
 * [previewRenderer] is nullable only while built-in templates can be registered without a
 * RemoteCompose renderer (currently `QuickActionsTemplate`, tracked in b/599604417), since Compose
 * previews are RemoteCompose-only.
 */
internal class AppWidgetTemplateRegistration<T : GlanceAdaptiveTemplate>(
    val renderer: DefaultRendererRegistration<T, AppWidgetSurface, AppWidgetRenderResult>,
    val selector: DefaultRendererRegistration<T, AppWidgetSurface, AppWidgetSelectionResult>,
    val previewRenderer: DefaultRendererRegistration<T, AppWidgetSurface, AppWidgetRenderResult>?,
)

/**
 * Selects the built-in [ArchetypeRenderer] for the current device's [Build.VERSION.SDK_INT].
 *
 * Returns [remoteCompose] on API 37+ ([Build.VERSION_CODES.CINNAMON_BUN]) when provided, falling
 * back to [remoteViews] when [remoteCompose] is `null`. Below API 37, returns [remoteViews] when
 * provided, or [remoteCompose] when only [remoteCompose] is passed (which throws in
 * [androidx.glance.adaptive.appwidget.renderer.RemoteComposeRenderResult.toRemoteViews] if rendered
 * below API 37).
 *
 * @throws IllegalArgumentException if both [remoteViews] and [remoteCompose] are `null`.
 */
internal fun <T : GlanceAdaptiveTemplate, A : SelectedLayoutPlan<T>> selectBackendRenderer(
    remoteViews: RemoteViewsTemplateRenderer<T, AppWidgetSurface, A>? = null,
    remoteCompose: RemoteComposeTemplateRenderer<T, AppWidgetSurface, A>? = null,
): ArchetypeRenderer<T, AppWidgetSurface, A, AppWidgetRenderResult> {
    val selected =
        if (Build.VERSION.SDK_INT >= REMOTE_COMPOSE_MIN_SDK) {
            remoteCompose ?: remoteViews
        } else {
            remoteViews ?: remoteCompose
        }
    return requireNotNull(selected) {
        "selectBackendRenderer requires at least one of remoteViews or remoteCompose."
    }
}

/**
 * Creates a matrix-based [AppWidgetTemplateRegistration] for [T] using [selector].
 *
 * @throws IllegalArgumentException if both [remoteViews] and [remoteCompose] are `null`.
 */
internal inline fun <reified T : GlanceAdaptiveTemplate> matrixTemplateRegistration(
    selector: ArchetypeSelector<T, AppWidgetSurface, MatrixContent>,
    remoteViews: RemoteViewsTemplateRenderer<T, AppWidgetSurface, MatrixContent>? = null,
    remoteCompose: RemoteComposeTemplateRenderer<T, AppWidgetSurface, MatrixContent>? = null,
): AppWidgetTemplateRegistration<T> {
    val archetypeRenderer =
        selectBackendRenderer(remoteViews = remoteViews, remoteCompose = remoteCompose)
    return AppWidgetTemplateRegistration(
        renderer = defaultRenderer(templateRenderer(selector, archetypeRenderer)),
        selector = defaultRenderer(selector::select),
        previewRenderer = remoteCompose?.let { defaultRenderer(templateRenderer(selector, it)) },
    )
}
