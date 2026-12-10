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

package androidx.glance.adaptive.wear.templates.track

import androidx.annotation.RestrictTo
import androidx.glance.adaptive.core.selection.ArchetypeSelector
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.templates.track.TrackTemplate
import androidx.glance.adaptive.wear.selection.WearWidgetSurface
import androidx.glance.adaptive.wear.selection.from

/** Resolves the [WearTrackSlots] layout plan for a [TrackTemplate] on Wear OS widget surfaces. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public object WearTrackSizeSelector :
    ArchetypeSelector<TrackTemplate, WearWidgetSurface, WearTrackSlots> {

    /**
     * Selects the slot plan for [template] on [surface].
     *
     * @param template The template data payload.
     * @param surface The target Wear widget surface carrying container dimensions and container
     *   type.
     * @return Resolved [WearTrackSlots].
     */
    // TODO(b/583630439): Revisit Wear container type and size tier mapping once all Wear
    //  surfaces (e.g. complications) are finalized.
    // TODO(b/595287862): Remove ArchetypeSelector inheritance once layout selection is owned
    //  directly by each host template renderer.
    override fun select(template: TrackTemplate, surface: WearWidgetSurface): WearTrackSlots =
        WearTrackSlots.from(
            tiers = SizeTiers.from(surface.dimensions, surface),
            containerType = surface.containerType,
            dimensions = surface.dimensions,
        )
}
