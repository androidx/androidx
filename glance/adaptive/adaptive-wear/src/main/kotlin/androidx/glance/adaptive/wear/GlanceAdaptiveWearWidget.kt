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

package androidx.glance.adaptive.wear

import android.content.Context
import androidx.annotation.CallSuper
import androidx.annotation.MainThread
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.glance.adaptive.wear.renderer.WearTemplateRegistry
import androidx.glance.adaptive.wear.selection.WearWidgetSurface.Companion.toWearWidgetSurface
import androidx.glance.wear.GlanceWearWidget
import androidx.glance.wear.WearWidgetData
import androidx.glance.wear.core.ActiveWearWidgetHandle
import androidx.glance.wear.core.WearWidgetParams

/**
 * Provides Glance Adaptive templated contents for a Wear Widget.
 *
 * Subclasses declare a [widgetName] identifier and override [provideTemplate] to supply the
 * widget's latest template data when the host requests an update. Apps can also push updated
 * templates through [androidx.glance.adaptive.core.GlanceAdaptiveWidgetManager.pushUpdate].
 *
 * Subclasses must provide a no-argument constructor whose constructor, initializers, and
 * [widgetName] do not throw, so the library can instantiate the widget to read [widgetName] and
 * dispatch updates when the associated [androidx.glance.wear.GlanceWearWidgetService] uses
 * late-initialized injection (for example, Hilt `@AndroidEntryPoint`). For dependency injection
 * inside [provideTemplate], resolve dependencies using the provided `context` (for example, Hilt
 * `EntryPointAccessors.fromApplication`) rather than constructor parameters.
 *
 * An implementation of this class can be associated with a
 * [androidx.glance.wear.GlanceWearWidgetService] for receiving content requests and events from the
 * Host.
 */
public abstract class GlanceAdaptiveWearWidget : GlanceWearWidget() {

    /**
     * Unique developer-defined identifier associating this widget with push updates and template
     * registrations (for example, `"workout_tracker"`).
     *
     * It may be read from an instance created with the subclass's no-argument constructor, so it
     * must return a constant non-blank value and be unique per app. Manifest-resolving
     * [androidx.glance.adaptive.core.GlanceAdaptiveWidgetManager] operations (such as
     * [androidx.glance.adaptive.core.GlanceAdaptiveWidgetManager.pushUpdate] and
     * [androidx.glance.adaptive.core.GlanceAdaptiveWidgetManager.getActiveInstances]) throw
     * [IllegalArgumentException] if no [GlanceAdaptiveWearWidget], or more than one
     * [GlanceAdaptiveWearWidget], declares it, and [IllegalStateException] if a widget cannot be
     * instantiated or its [widgetName] cannot be read.
     * [androidx.glance.adaptive.core.GlanceAdaptiveWidgetManager.registerRenderer] and
     * [androidx.glance.adaptive.core.GlanceAdaptiveWidgetManager.unregisterRenderer] only reject
     * blank names and do not inspect the manifest.
     */
    public abstract val widgetName: String

    /**
     * Returns the latest [GlanceAdaptiveTemplate] to render for this widget.
     *
     * Override this method to return up-to-date widget data even if your app also pushes updates
     * via [androidx.glance.adaptive.core.GlanceAdaptiveWidgetManager.pushUpdate]. Pushed templates
     * are cached in memory and can be lost (for example, after process death or before the first
     * push), in which case the library falls back to this method.
     *
     * @param context The application [Context].
     * @param params Host-supplied [WearWidgetParams] for this render request.
     * @return The latest [GlanceAdaptiveTemplate] to render.
     */
    @MainThread
    public abstract suspend fun provideTemplate(
        context: Context,
        params: WearWidgetParams,
    ): GlanceAdaptiveTemplate

    @MainThread
    final override suspend fun provideWidgetData(
        context: Context,
        params: WearWidgetParams,
    ): WearWidgetData {
        val template =
            WearAdaptiveStore.getInstanceTemplate(widgetName, params.instanceId)
                ?: WearAdaptiveStore.getWidgetNameTemplate(widgetName)
                ?: provideTemplate(context.applicationContext ?: context, params)
        val surface = params.toWearWidgetSurface()
        return WearTemplateRegistry.render(template, surface, widgetName)
            .toWearWidgetDocument(
                widgetName = widgetName,
                widgetId = params.instanceId.flattenToString(),
            )
    }

    /**
     * Cleans up cached template data when a widget instance is removed.
     *
     * Called on the main thread when a placement is removed from the host. Subclasses overriding
     * this method must call `super.onRemoved`.
     *
     * @param context context from which this method is called
     * @param widgetHandle handle of the removed widget instance
     */
    @CallSuper
    @MainThread
    override suspend fun onRemoved(context: Context, widgetHandle: ActiveWearWidgetHandle) {
        super.onRemoved(context, widgetHandle)
        WearAdaptiveStore.removeInstance(widgetName, widgetHandle.instanceId)
    }
}
