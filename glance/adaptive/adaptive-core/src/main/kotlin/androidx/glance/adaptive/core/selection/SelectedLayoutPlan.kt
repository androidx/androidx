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
 * Marker interface linking a resolved layout plan to the [GlanceAdaptiveTemplate] type [T] it
 * describes.
 *
 * Shared layout models implement `SelectedLayoutPlan<GlanceAdaptiveTemplate>`; contravariance (`in
 * T`) lets them satisfy narrower template bounds such as `SelectedLayoutPlan<TrackTemplate>`.
 * Template-specific layout models bind directly to their template type so [ArchetypeSelector] and
 * [androidx.glance.adaptive.core.renderer.ArchetypeRenderer] reject mismatched templates and
 * unrelated placeholder types at compile time.
 *
 * @param T The [GlanceAdaptiveTemplate] type this layout plan applies to.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface SelectedLayoutPlan<in T : GlanceAdaptiveTemplate>
