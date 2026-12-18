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

package androidx.glance.adaptive.core.selection

import androidx.annotation.RestrictTo
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate

/**
 * Resolves which [SelectedLayoutPlan] of type [A] a template of type [T] should use on a surface of
 * type [S], at the [GlanceSurface.dimensions] of the placement.
 *
 * Selection is data in, data out: it maps a payload plus a size and surface to a semantic layout
 * choice, and never touches a rendering API. That is why this contract lives in core alongside
 * [SizeTiers] while rendering does not — and it is what makes layout plan resolution assertable in
 * a plain unit test, with no composition and no host runtime.
 *
 * Implementations must be pure and free of side effects.
 *
 * @param T The template type implementing [GlanceAdaptiveTemplate].
 * @param S The surface type implementing [GlanceSurface].
 * @param A The [SelectedLayoutPlan] produced by [select] for [T].
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun interface ArchetypeSelector<
    in T : GlanceAdaptiveTemplate,
    in S : GlanceSurface,
    out A : SelectedLayoutPlan<T>,
> {

    /**
     * Selects the optimal [SelectedLayoutPlan] for [template] on [surface].
     *
     * @param template Declarative template data payload.
     * @param surface Target placement: the host surface, carrying its container size as
     *   [GlanceSurface.dimensions].
     * @return The resolved [SelectedLayoutPlan].
     */
    public fun select(template: T, surface: S): A
}
