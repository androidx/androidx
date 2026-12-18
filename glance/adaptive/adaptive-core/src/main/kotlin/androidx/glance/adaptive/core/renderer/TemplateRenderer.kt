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

package androidx.glance.adaptive.core.renderer

import androidx.annotation.AnyThread
import androidx.annotation.RestrictTo
import androidx.glance.adaptive.core.selection.GlanceSurface
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate

/**
 * Renders a [GlanceAdaptiveTemplate] of type [T] for a [GlanceSurface].
 *
 * Register an implementation through
 * [androidx.glance.adaptive.core.GlanceAdaptiveWidgetManager.registerRenderer] to override the
 * default renderer for a widget, template type, and surface.
 *
 * [render] receives the template instance passed to the update API (for example,
 * [androidx.glance.adaptive.core.GlanceAdaptiveWidgetManager.pushUpdate]). Read widget data through
 * the public API of the concrete template [T].
 *
 * [render] is not guaranteed to run on the main thread: it may run on a background thread (as on
 * AppWidget) or on the main thread (as on Wear OS). It may also run concurrently and multiple times
 * per update for different placement sizes. Do not assume a specific thread; keep [render]
 * non-blocking, thread-safe, and free of side effects.
 *
 * @param T template type implementing [GlanceAdaptiveTemplate]
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun interface TemplateRenderer<in T : GlanceAdaptiveTemplate> {

    /**
     * Returns the rendered widget layout for [template] on [surface].
     *
     * Return a [TemplateRenderResult] created by the surface module that owns [surface] (for
     * example, `AppWidgetRenderResult` for AppWidget surfaces). Returning a result not created for
     * [surface] fails that render with [IllegalArgumentException]; batch operations such as
     * [androidx.glance.adaptive.core.GlanceAdaptiveWidgetManager.pushUpdate] or `setPreview` may
     * wrap it or attach it as a suppressed exception.
     *
     * @param template template data payload passed to the update; read its data through [T]
     * @param surface target host [GlanceSurface]; compare with `==` or `when`, not `===`, because
     *   instances may carry per-placement size
     * @return rendered widget layout for [surface]
     */
    @AnyThread public fun render(template: T, surface: GlanceSurface): TemplateRenderResult
}
