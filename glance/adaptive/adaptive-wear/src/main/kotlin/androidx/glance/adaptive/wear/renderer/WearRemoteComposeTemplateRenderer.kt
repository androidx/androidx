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

import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.runtime.Composable
import androidx.glance.adaptive.core.renderer.ArchetypeRenderer
import androidx.glance.adaptive.core.renderer.TemplateRenderer
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.glance.adaptive.wear.selection.WearWidgetSurface

/**
 * An [ArchetypeRenderer] that produces [@RemoteComposable][RemoteComposable] `@Composable` content
 * and an optional composable background for a template [T] and archetype [A] on a
 * [WearWidgetSurface].
 *
 * Used by the library's built-in templates; developers implement [TemplateRenderer] instead.
 *
 * @param T The type of [GlanceAdaptiveTemplate] data payload this renderer consumes.
 * @param A The layout archetype resolved for this render pass.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun interface WearRemoteComposeTemplateRenderer<
    in T : GlanceAdaptiveTemplate,
    in A : Any,
> : ArchetypeRenderer<T, WearWidgetSurface, A, WearWidgetRenderOutput> {

    /**
     * Produces the [@RemoteComposable][RemoteComposable] `@Composable` content representation of
     * [template] for [archetype] on [surface].
     *
     * @param template The declarative data payload describing the widget's content.
     * @param archetype The layout archetype resolved for [template] on [surface].
     * @param surface The target Wear OS surface, carrying the container size of the placement as
     *   [WearWidgetSurface.dimensions].
     * @return The `@RemoteComposable @Composable` content lambda to capture into a
     *   [androidx.glance.wear.WearWidgetDocument].
     */
    // TODO(b/595287862): Remove ArchetypeRenderer and the unbounded archetype parameter so layout
    //  selection is tied directly to each template.
    public fun renderRemoteCompose(
        template: T,
        archetype: A,
        surface: WearWidgetSurface,
    ): @RemoteComposable @Composable () -> Unit

    /**
     * Produces the optional [@RemoteComposable][RemoteComposable] `@Composable` background for
     * [template] and [archetype] on [surface].
     *
     * Defaults to `null`, which applies the default Wear widget surface color.
     */
    public fun renderBackground(
        template: T,
        archetype: A,
        surface: WearWidgetSurface,
    ): (@RemoteComposable @Composable () -> Unit)? = null

    override fun render(
        template: T,
        archetype: A,
        surface: WearWidgetSurface,
    ): WearWidgetRenderOutput =
        WearWidgetRenderOutput(
            background = renderBackground(template, archetype, surface),
            content = renderRemoteCompose(template, archetype, surface),
        )
}
