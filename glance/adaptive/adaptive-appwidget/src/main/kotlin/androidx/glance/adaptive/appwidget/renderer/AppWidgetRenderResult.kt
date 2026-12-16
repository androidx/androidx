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

package androidx.glance.adaptive.appwidget.renderer

import android.content.Context
import android.widget.RemoteViews
import androidx.annotation.RestrictTo
import androidx.glance.adaptive.core.renderer.TemplateRenderResult
import androidx.glance.adaptive.core.renderer.TemplateRenderer
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize

/**
 * Rendered widget layout returned by a [TemplateRenderer] for AppWidget surfaces.
 *
 * Create instances with [fromRemoteViews].
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public abstract class AppWidgetRenderResult internal constructor() : TemplateRenderResult() {

    /**
     * Builds [RemoteViews] for [context] and [size].
     *
     * Runs lazily on a background thread, and may run concurrently and multiple times per update
     * for different placement sizes. Keep implementations thread-safe, and handle
     * `GlanceSurfaceSize(0, 0)` when no positive size is available.
     *
     * @param context application [Context] used to build the [RemoteViews]
     * @param size target container [GlanceSurfaceSize] in dp
     * @return [RemoteViews] to deliver to the host
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public abstract suspend fun toRemoteViews(
        context: Context,
        size: GlanceSurfaceSize,
    ): RemoteViews

    public companion object {
        /**
         * Creates an [AppWidgetRenderResult] backed by a [RemoteViews] [provider].
         *
         * [RemoteViews] is the AppWidget host transport, so [provider] may return either a
         * view-based [RemoteViews] or one wrapping `RemoteViews.DrawInstructions` (for example,
         * RemoteCompose output).
         *
         * [provider] runs lazily on a background thread, and may run concurrently and multiple
         * times per update for different placement sizes. Keep it thread-safe, and handle
         * `GlanceSurfaceSize(0, 0)` when no positive size is available.
         *
         * @param provider suspend function receiving the application [Context] and target container
         *   [GlanceSurfaceSize] in dp and returning the [RemoteViews] to display
         * @return [AppWidgetRenderResult] delegating to [provider]
         */
        public fun fromRemoteViews(
            provider: suspend (context: Context, size: GlanceSurfaceSize) -> RemoteViews
        ): AppWidgetRenderResult = RemoteViewsRenderResult(provider)
    }
}
