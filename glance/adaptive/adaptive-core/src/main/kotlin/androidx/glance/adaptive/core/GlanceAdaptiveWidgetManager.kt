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
import androidx.glance.adaptive.core.renderer.TemplateRenderResult
import androidx.glance.adaptive.core.renderer.TemplateRenderer
import androidx.glance.adaptive.core.selection.GlanceSurface
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate

/**
 * Entry point for managing Glance Adaptive widgets.
 *
 * Only operations supported by every surface are members of this class. Surface-specific
 * operations, such as setting dynamic widget picker previews on phones, are provided as extension
 * functions by the corresponding surface artifact (for example `adaptive-appwidget`).
 */
public class GlanceAdaptiveWidgetManager
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
constructor(
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val delegate: GlanceAdaptiveWidgetDelegate
) {

    /**
     * Pushes the current data updates to all placed instances matching [widgetName].
     *
     * @param widgetName Developer widget definition String identifier matching
     *   `GlanceAdaptiveWidgetReceiver.widgetName` or `GlanceAdaptiveWearWidget.widgetName`.
     * @param currentData The declarative template data payload implementing
     *   [GlanceAdaptiveTemplate].
     * @throws IllegalArgumentException if [widgetName] does not identify exactly one widget of the
     *   app.
     * @throws IllegalStateException if a widget of the app cannot be read to resolve [widgetName].
     * @throws GlanceAdaptiveUpdateException if some placements could not be updated, once every
     *   placement has been attempted. It lists the widget instances to retry.
     */
    public suspend fun pushUpdate(widgetName: String, currentData: GlanceAdaptiveTemplate) {
        delegate.pushUpdate(widgetName = widgetName, currentData = currentData, widgetIds = null)
    }

    /**
     * Pushes the current data updates to the specified widget instances.
     *
     * @param widgetName Developer widget definition String identifier matching
     *   `GlanceAdaptiveWidgetReceiver.widgetName` or `GlanceAdaptiveWearWidget.widgetName`.
     * @param widgetIds Target widget instance String identifiers to update. Passing an explicit
     *   empty collection restricts updates strictly to zero instances. Blank identifiers are not
     *   allowed.
     * @param currentData The declarative template data payload implementing
     *   [GlanceAdaptiveTemplate].
     * @throws IllegalArgumentException if [widgetIds] contains a blank identifier, or if
     *   [widgetName] does not identify exactly one widget of the app.
     * @throws IllegalStateException if a widget of the app cannot be read to resolve [widgetName].
     * @throws GlanceAdaptiveUpdateException if some placements could not be updated, once every
     *   placement has been attempted. It lists the widget instances to retry.
     */
    public suspend fun pushUpdate(
        widgetName: String,
        widgetIds: Set<String>,
        currentData: GlanceAdaptiveTemplate,
    ) {
        delegate.pushUpdate(
            widgetName = widgetName,
            currentData = currentData,
            widgetIds = widgetIds,
        )
    }

    /**
     * Returns the active Glance Adaptive widget instances matching [widgetName] currently placed on
     * host surfaces of this device.
     *
     * Instances are keyed by their widget instance String identifier. A single identifier can be
     * placed more than once, so each returned [WidgetInstanceInfo] reports how many placements it
     * has on each host surface through [WidgetInstanceInfo.placementsPerSurface].
     *
     * Only Glance Adaptive widget instances (`GlanceAdaptiveWidgetReceiver` on AppWidget or
     * `GlanceAdaptiveWearWidget` on Wear OS) with a widget instance String identifier are included.
     * Other widgets and AppWidget placements that have not yet been assigned a `widgetId` are
     * omitted, as they cannot be targeted by [pushUpdate]. Unassigned AppWidget placements are
     * still updated by [pushUpdate] calls that do not target identifiers, and are returned as soon
     * as `GlanceAdaptiveWidgetReceiver` assigns them one.
     *
     * @param widgetName Developer widget definition String identifier matching
     *   `GlanceAdaptiveWidgetReceiver.widgetName` or `GlanceAdaptiveWearWidget.widgetName`.
     * @return Active Glance Adaptive instances for [widgetName], or an empty list if none are
     *   placed or have an assigned identifier yet.
     * @throws IllegalArgumentException if [widgetName] does not identify exactly one widget of the
     *   app.
     * @throws IllegalStateException if a widget of the app cannot be read to resolve [widgetName].
     * @throws RuntimeException if the placements or their options cannot be read, rather than
     *   returning a partial result.
     */
    public suspend fun getActiveInstances(widgetName: String): List<WidgetInstanceInfo> =
        delegate.getActiveInstances(widgetName)

    /**
     * Registers [renderer] for [T] templates of [widgetName] on [surface], overriding the default
     * renderer.
     *
     * Registration is thread-safe and process-wide. Call this from
     * [android.app.Application.onCreate] so it is in place before any widget renders. Calling this
     * again for the same [widgetName], [T], and [surface] replaces the previous renderer, and
     * placed widgets use it on their next update. Does not check whether [widgetName] matches a
     * declared widget in the manifest.
     *
     * [TemplateRenderer.render] is not guaranteed to run on the main thread: it may run on a
     * background thread (as on AppWidget) or on the main thread (as on Wear OS). It may also run
     * concurrently and multiple times per update for different placement sizes. Do not assume a
     * specific thread; keep [renderer] non-blocking, thread-safe, and free of side effects.
     *
     * @param T concrete [GlanceAdaptiveTemplate] type matched by exact runtime class
     * @param widgetName non-blank widget identifier matching the declared widget name
     * @param surface target [GlanceSurface] supported by this manager
     * @param renderer renders [T] into a [TemplateRenderResult] supported by [surface]; the result
     *   type is checked when the renderer runs, not at registration time
     * @throws IllegalArgumentException if [widgetName] is blank, [T] is [GlanceAdaptiveTemplate],
     *   or [surface] is not supported by this manager
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @AnyThread
    public inline fun <reified T : GlanceAdaptiveTemplate> registerRenderer(
        widgetName: String,
        surface: GlanceSurface,
        renderer: TemplateRenderer<T>,
    ): Unit = registerRendererForClass(widgetName, surface, T::class.java, renderer)

    /**
     * Registers [renderer] for [templateClass] of [widgetName] on [surface].
     *
     * Non-inline backing method called by [registerRenderer].
     *
     * @param T concrete [GlanceAdaptiveTemplate] type matched by exact runtime class
     * @param widgetName non-blank widget identifier matching the declared widget name
     * @param surface target [GlanceSurface] supported by this manager
     * @param templateClass runtime [Class] of [T]
     * @param renderer renders [T] into a [TemplateRenderResult] supported by [surface]
     * @throws IllegalArgumentException if [widgetName] is blank, [templateClass] is
     *   [GlanceAdaptiveTemplate], or [surface] is not supported by this manager
     * @see GlanceAdaptiveWidgetManager.registerRenderer
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @AnyThread
    @PublishedApi
    internal fun <T : GlanceAdaptiveTemplate> registerRendererForClass(
        widgetName: String,
        surface: GlanceSurface,
        templateClass: Class<T>,
        renderer: TemplateRenderer<T>,
    ) {
        delegate.registerRenderer(
            widgetName = widgetName,
            surface = surface,
            templateClass = templateClass,
            renderer = renderer,
        )
    }

    /**
     * Removes the custom renderer for [widgetName], [T], and [surface].
     *
     * Restores the default renderer on subsequent updates. Thread-safe and process-wide. Does
     * nothing if no custom renderer is registered for [widgetName], [T], and [surface]. Does not
     * check whether [widgetName] matches a declared widget in the manifest.
     *
     * Intended mainly for test cleanup or disabling a custom renderer at runtime; apps that
     * register a renderer in [android.app.Application.onCreate] do not need to unregister it.
     *
     * @param T concrete [GlanceAdaptiveTemplate] type matched by exact runtime class
     * @param widgetName non-blank widget identifier matching the declared widget name
     * @param surface target [GlanceSurface] supported by this manager
     * @throws IllegalArgumentException if [widgetName] is blank, [T] is [GlanceAdaptiveTemplate],
     *   or [surface] is not supported by this manager
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @AnyThread
    public inline fun <reified T : GlanceAdaptiveTemplate> unregisterRenderer(
        widgetName: String,
        surface: GlanceSurface,
    ): Unit = unregisterRendererForClass(widgetName, surface, T::class.java)

    /**
     * Removes the custom renderer for [templateClass] of [widgetName] on [surface].
     *
     * Non-inline backing method called by [unregisterRenderer].
     *
     * @param T concrete [GlanceAdaptiveTemplate] type matched by exact runtime class
     * @param widgetName non-blank widget identifier matching the declared widget name
     * @param surface target [GlanceSurface] supported by this manager
     * @param templateClass runtime [Class] of [T]
     * @throws IllegalArgumentException if [widgetName] is blank, [templateClass] is
     *   [GlanceAdaptiveTemplate], or [surface] is not supported by this manager
     * @see GlanceAdaptiveWidgetManager.unregisterRenderer
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @AnyThread
    @PublishedApi
    internal fun <T : GlanceAdaptiveTemplate> unregisterRendererForClass(
        widgetName: String,
        surface: GlanceSurface,
        templateClass: Class<T>,
    ) {
        delegate.unregisterRenderer(
            widgetName = widgetName,
            surface = surface,
            templateClass = templateClass,
        )
    }
}
