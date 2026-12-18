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
import androidx.glance.adaptive.core.renderer.ArchetypeRenderer
import androidx.glance.adaptive.core.renderer.TemplateRenderer
import androidx.glance.adaptive.core.selection.GlanceSurface
import androidx.glance.adaptive.core.selection.GlanceSurfaceSize
import androidx.glance.adaptive.core.selection.SelectedLayoutPlan
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate

/**
 * Render output backed directly by a [RemoteViews] instance or provider.
 *
 * Building a [RemoteViews] needs a [Context] (for its package name and resources), but a renderer
 * doesn't receive one. The output therefore carries a [provider] that the composer invokes with the
 * application [Context] and target [GlanceSurfaceSize] once it is ready to deliver the widget. Use
 * the secondary constructor when the [RemoteViews] has already been built.
 *
 * @param provider Factory invoked with the application [Context] and target [GlanceSurfaceSize] to
 *   construct the [RemoteViews] for the target widget placement.
 */
internal class RemoteViewsRenderOutput(
    private val provider: suspend (Context, GlanceSurfaceSize) -> RemoteViews
) : AppWidgetRenderResult() {

    /**
     * Creates a [RemoteViewsRenderOutput] that always returns the pre-built [remoteViews].
     *
     * @param remoteViews The [RemoteViews] to deliver to the host.
     */
    constructor(remoteViews: RemoteViews) : this({ _, _ -> remoteViews })

    override suspend fun toRemoteViews(context: Context, size: GlanceSurfaceSize): RemoteViews =
        provider(context, size)
}

/**
 * An [ArchetypeRenderer] that produces [RemoteViews] directly for a template [T], layout plan [A],
 * and surface [S].
 *
 * Used by the library's built-in templates; developers implement [TemplateRenderer] instead.
 *
 * @param T The type of [GlanceAdaptiveTemplate] data payload this renderer consumes.
 * @param S The type of [GlanceSurface] this renderer targets.
 * @param A The [SelectedLayoutPlan] resolved for [T] for this render pass.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun interface RemoteViewsTemplateRenderer<
    in T : GlanceAdaptiveTemplate,
    in S : GlanceSurface,
    in A : SelectedLayoutPlan<T>,
> : ArchetypeRenderer<T, S, A, AppWidgetRenderResult> {

    /**
     * Builds the [RemoteViews] representation of [template] for [archetype] on [surface] using
     * [context].
     *
     * @param context The application [Context] used to construct the [RemoteViews].
     * @param template The declarative data payload describing the widget's content.
     * @param archetype The [SelectedLayoutPlan] resolved for [template] on [surface].
     * @param surface The target surface, carrying the container size of the placement as
     *   [GlanceSurface.dimensions].
     * @return The [RemoteViews] to deliver to the host.
     */
    public fun renderRemoteViews(
        context: Context,
        template: T,
        archetype: A,
        surface: S,
    ): RemoteViews

    override fun render(template: T, archetype: A, surface: S): AppWidgetRenderResult =
        RemoteViewsRenderOutput { context, _ ->
            renderRemoteViews(context, template, archetype, surface)
        }
}
