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

package androidx.glance.adaptive.core

import androidx.annotation.AnyThread
import androidx.annotation.RestrictTo
import androidx.glance.adaptive.core.renderer.TemplateRenderer
import androidx.glance.adaptive.core.selection.GlanceSurface
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate

/**
 * Internal interface abstracting the surface-specific implementations of widget operations.
 *
 * Only operations supported by every surface belong here. Operations specific to one surface, such
 * as setting dynamic widget picker previews on phones, are implemented by that surface's delegate
 * and exposed by the surface artifact as extension functions on [GlanceAdaptiveWidgetManager].
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface GlanceAdaptiveWidgetDelegate {
    /**
     * Pushes template data updates to target widget placements.
     *
     * @param widgetName The developer-defined identifier of the widget definition.
     * @param currentData The declarative template data payload to render.
     * @param widgetIds Optional collection of developer target widget instance String identifiers.
     *   If omitted (`null`), updates all instances matching [widgetName]. If an empty collection is
     *   passed, no widgets will be updated. Blank identifiers are not allowed.
     * @throws IllegalArgumentException if [widgetIds] contains a blank identifier, or if
     *   [widgetName] does not identify exactly one widget of the app.
     * @throws IllegalStateException if a widget of the app cannot be read to resolve [widgetName].
     * @throws GlanceAdaptiveUpdateException if some placements could not be updated, once every
     *   placement has been attempted.
     */
    public suspend fun pushUpdate(
        widgetName: String,
        currentData: GlanceAdaptiveTemplate,
        widgetIds: Set<String>? = null,
    )

    /**
     * Returns the active Glance Adaptive widget instances matching [widgetName] currently placed on
     * host surfaces of this device.
     *
     * Only Glance Adaptive widget instances (`GlanceAdaptiveWidgetReceiver` on AppWidget or
     * `GlanceAdaptiveWearWidget` on Wear OS) with a widget instance String identifier are returned;
     * other widgets and AppWidget placements without an associated `widgetId` are omitted.
     *
     * @param widgetName The developer-defined identifier of the widget definition.
     * @return The active instances for [widgetName], or an empty list if none are placed or have an
     *   assigned identifier yet.
     * @throws IllegalArgumentException if [widgetName] does not identify exactly one widget of the
     *   app.
     * @throws IllegalStateException if a widget of the app cannot be read to resolve [widgetName].
     * @throws RuntimeException if the placements or their options cannot be read, rather than
     *   returning a partial result.
     */
    public suspend fun getActiveInstances(widgetName: String): List<WidgetInstanceInfo>

    /**
     * Registers [renderer] for [templateClass] of [widgetName] on [surface], overriding the default
     * renderer process-wide.
     *
     * Calling this again for the same [widgetName], [templateClass], and [surface] replaces the
     * previous renderer. Returning a [androidx.glance.adaptive.core.renderer.TemplateRenderResult]
     * subclass not supported by [surface] must fail the render with [IllegalArgumentException]
     * rather than [ClassCastException].
     *
     * @param T concrete template type implementing [GlanceAdaptiveTemplate]
     * @param widgetName non-blank widget identifier matching the declared widget name
     * @param surface target [GlanceSurface] supported by this delegate
     * @param templateClass runtime [Class] of [T]
     * @param renderer renders [T] into a
     *   [androidx.glance.adaptive.core.renderer.TemplateRenderResult] supported by [surface]
     * @throws IllegalArgumentException if [widgetName] is blank, [templateClass] is
     *   [GlanceAdaptiveTemplate], or [surface] is not supported by this delegate
     */
    @AnyThread
    public fun <T : GlanceAdaptiveTemplate> registerRenderer(
        widgetName: String,
        surface: GlanceSurface,
        templateClass: Class<T>,
        renderer: TemplateRenderer<T>,
    )

    /**
     * Removes the custom renderer registered for [widgetName], [templateClass], and [surface].
     *
     * Restores the default renderer on subsequent updates. Does nothing if no custom renderer is
     * registered for [widgetName], [templateClass], and [surface].
     *
     * @param T concrete template type implementing [GlanceAdaptiveTemplate]
     * @param widgetName non-blank widget identifier matching the declared widget name
     * @param surface target [GlanceSurface] supported by this delegate
     * @param templateClass runtime [Class] of [T]
     * @throws IllegalArgumentException if [widgetName] is blank, [templateClass] is
     *   [GlanceAdaptiveTemplate], or [surface] is not supported by this delegate
     */
    @AnyThread
    public fun <T : GlanceAdaptiveTemplate> unregisterRenderer(
        widgetName: String,
        surface: GlanceSurface,
        templateClass: Class<T>,
    )
}
