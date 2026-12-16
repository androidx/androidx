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
import androidx.glance.adaptive.core.renderer.TemplateRenderer
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize

/** Output produced by a [TemplateRenderer] for AppWidget surfaces. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun interface AppWidgetRenderOutput {
    /**
     * Builds [RemoteViews] for [context] and [dimensions].
     *
     * May run concurrently on background threads and multiple times per update for different
     * placement sizes. Must handle `GlanceSurfaceSize(0, 0)` when no positive size is available.
     *
     * @param context application [Context] used to build the [RemoteViews]
     * @param dimensions target container [GlanceSurfaceSize] in dp
     * @return [RemoteViews] to deliver to the host
     */
    public suspend fun toRemoteViews(
        context: Context,
        dimensions: GlanceSurfaceSize,
    ): RemoteViews
}
