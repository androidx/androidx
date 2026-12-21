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

package androidx.glance.adaptive.wear.renderer

import androidx.annotation.VisibleForTesting
import androidx.glance.adaptive.core.renderer.DefaultRendererRegistration
import androidx.glance.adaptive.core.renderer.TemplateRegistry
import androidx.glance.adaptive.core.renderer.defaultRenderer
import androidx.glance.adaptive.core.renderer.templateRenderer
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.glance.adaptive.wear.selection.WearWidgetSurface
import androidx.glance.adaptive.wear.templates.list.WearListSizeSelector
import androidx.glance.adaptive.wear.templates.list.WearListTemplateRenderer
import androidx.glance.adaptive.wear.templates.quickactions.WearQuickActionsSizeSelector
import androidx.glance.adaptive.wear.templates.quickactions.WearQuickActionsTemplateRenderer
import androidx.glance.adaptive.wear.templates.track.WearTrackSizeSelector
import androidx.glance.adaptive.wear.templates.track.WearTrackTemplateRenderer

/** The [TemplateRegistry] of Wear OS widget surfaces, holding the library's built-in templates. */
internal object WearTemplateRegistry {
    private val defaultTrackRenderer =
        templateRenderer(WearTrackSizeSelector, WearTrackTemplateRenderer)
    private val defaultQuickActionsRenderer =
        templateRenderer(WearQuickActionsSizeSelector, WearQuickActionsTemplateRenderer)
    private val defaultListRenderer =
        templateRenderer(WearListSizeSelector, WearListTemplateRenderer)

    @VisibleForTesting
    internal val builtInTemplates:
        List<DefaultRendererRegistration<*, WearWidgetSurface, WearWidgetRenderResult>> =
        listOf(
            defaultRenderer(defaultTrackRenderer),
            defaultRenderer(defaultQuickActionsRenderer),
            defaultRenderer(defaultListRenderer),
        )

    private val registry =
        TemplateRegistry(surfaces = WearWidgetSurface.ALL, defaultRenderers = builtInTemplates)

    @VisibleForTesting
    fun resetForTesting() {
        registry.resetForTesting()
    }

    /**
     * Registers a default [renderer] for [templateClass] on [surface], or on every
     * [WearWidgetSurface] when [surface] is `null`.
     */
    @VisibleForTesting
    fun <T : GlanceAdaptiveTemplate> registerDefault(
        templateClass: Class<T>,
        renderer: (T, WearWidgetSurface) -> WearWidgetRenderResult,
        surface: WearWidgetSurface? = null,
    ) {
        registry.registerDefault(templateClass, renderer, surface)
    }

    /**
     * Registers a [renderer] override for [widgetName], taking precedence over the built-in default
     * for [templateClass] on [surface], or on every [WearWidgetSurface] when [surface] is `null`.
     * Apps reach it through
     * [androidx.glance.adaptive.core.GlanceAdaptiveWidgetManager.registerRenderer].
     *
     * @param widgetName Developer widget identifier matching `GlanceAdaptiveWearWidget.widgetName`.
     */
    fun <T : GlanceAdaptiveTemplate> register(
        widgetName: String,
        templateClass: Class<T>,
        renderer: (T, WearWidgetSurface) -> WearWidgetRenderResult,
        surface: WearWidgetSurface? = null,
    ) {
        registry.registerOverride(widgetName, templateClass, renderer, surface)
    }

    /**
     * Removes the override for [widgetName] and [templateClass] on [surface], or on every
     * [WearWidgetSurface] when [surface] is `null`.
     */
    fun <T : GlanceAdaptiveTemplate> unregister(
        widgetName: String,
        templateClass: Class<T>,
        surface: WearWidgetSurface? = null,
    ) {
        registry.removeOverride(widgetName, templateClass, surface)
    }

    /**
     * Renders [data] on [surface] with the override for [widgetName] (if any) or the default.
     *
     * @see TemplateRegistry.render
     */
    fun render(
        data: GlanceAdaptiveTemplate,
        surface: WearWidgetSurface,
        widgetName: String? = null,
    ): WearWidgetRenderResult = registry.render(data, surface, widgetName)

    /**
     * Returns `true` if a custom renderer override is registered for [widgetName], [templateClass],
     * and [surface].
     */
    fun hasOverride(
        widgetName: String,
        templateClass: Class<out GlanceAdaptiveTemplate>,
        surface: WearWidgetSurface,
    ): Boolean = registry.hasOverride(widgetName, templateClass, surface)
}
