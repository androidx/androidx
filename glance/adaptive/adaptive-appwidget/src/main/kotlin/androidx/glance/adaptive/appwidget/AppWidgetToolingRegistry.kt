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

package androidx.glance.adaptive.appwidget

import androidx.annotation.RestrictTo
import androidx.glance.adaptive.appwidget.renderer.AppWidgetRenderResult
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.core.renderer.TemplateRegistry
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate

/** RemoteCompose preview rendering for built-in AppWidget templates. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public object AppWidgetToolingRegistry {
    private val previewRenderers = buildList {
        val templates = AppWidgetTemplateRegistry.builtInTemplates
        for (i in templates.indices) {
            templates[i].previewRenderer?.let(::add)
        }
    }

    private val builtInTemplateClasses: Set<Class<out GlanceAdaptiveTemplate>> =
        HashSet<Class<out GlanceAdaptiveTemplate>>(previewRenderers.size).apply {
            for (i in previewRenderers.indices) {
                add(previewRenderers[i].templateClass)
            }
        }

    private val previewRegistry =
        TemplateRegistry(
            surfaces = AppWidgetSurface.ALL,
            defaultRenderers = previewRenderers,
        )

    /** Returns `true` if [data] has a built-in RemoteCompose preview renderer. */
    public fun hasBuiltInPreview(data: GlanceAdaptiveTemplate): Boolean =
        data::class.java in builtInTemplateClasses

    /**
     * Renders [data] on [surface] for Compose previews, or returns `null` if unregistered.
     *
     * Uses RemoteCompose regardless of [android.os.Build.VERSION.SDK_INT].
     */
    public fun render(
        data: GlanceAdaptiveTemplate,
        surface: AppWidgetSurface,
    ): AppWidgetRenderResult? {
        if (!hasBuiltInPreview(data)) return null
        return previewRegistry.render(data, surface)
    }
}
