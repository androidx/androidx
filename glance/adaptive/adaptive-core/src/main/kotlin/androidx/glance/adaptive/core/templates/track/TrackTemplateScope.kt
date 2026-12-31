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

package androidx.glance.adaptive.core.templates.track

import androidx.annotation.RestrictTo
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.templates.AdaptiveBlock
import androidx.glance.adaptive.core.templates.AdaptiveChart
import androidx.glance.adaptive.core.templates.AdaptiveText
import androidx.glance.adaptive.core.templates.AdaptiveVisual
import androidx.glance.adaptive.core.templates.GlanceAdaptiveDsl
import androidx.glance.adaptive.core.templates.SupportingScope

/** Configures the semantic slots of a [TrackTemplate]. */
@GlanceAdaptiveDsl
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class TrackTemplateScope internal constructor() {
    internal var isClosed: Boolean = false

    private var primary: AdaptiveText? = null
    private var secondary: AdaptiveText? = null
    private var smallVisual: AdaptiveVisual? = null
    private var heroVisual: AdaptiveChart? = null
    private var supporting: List<AdaptiveBlock>? = null
    private var action: GlanceAdaptiveAction? = null
    private var isConfiguringSupporting: Boolean = false

    /**
     * Sets the required headline, such as `"11,056"`.
     *
     * @throws IllegalStateException if [primary] was already set or this scope has completed
     */
    public fun primary(text: AdaptiveText) {
        check(!isClosed) { "TrackTemplateScope cannot be modified after trackTemplate completes." }
        check(primary == null) { "The primary slot was already configured." }
        primary = text
    }

    /**
     * Sets the optional unit label or subtitle shown with [primary], such as `"Steps"`.
     *
     * @throws IllegalStateException if [secondary] was already set or this scope has completed
     */
    public fun secondary(text: AdaptiveText) {
        check(!isClosed) { "TrackTemplateScope cannot be modified after trackTemplate completes." }
        check(secondary == null) { "The secondary slot was already configured." }
        secondary = text
    }

    /**
     * Sets the required compact visual, such as a progress ring or an icon.
     *
     * @throws IllegalStateException if [smallVisual] was already set or this scope has completed
     */
    public fun smallVisual(visual: AdaptiveVisual) {
        check(!isClosed) { "TrackTemplateScope cannot be modified after trackTemplate completes." }
        check(smallVisual == null) { "The smallVisual slot was already configured." }
        smallVisual = visual
    }

    /**
     * Sets the optional chart. Not every surface or size shows it.
     *
     * @throws IllegalStateException if [heroVisual] was already set or this scope has completed
     */
    public fun heroVisual(chart: AdaptiveChart) {
        check(!isClosed) { "TrackTemplateScope cannot be modified after trackTemplate completes." }
        check(heroVisual == null) { "The heroVisual slot was already configured." }
        heroVisual = chart
    }

    /**
     * Sets the optional supporting row of up to 3 items. [block] may add none.
     *
     * Narrow surfaces drop items from the end, so add the most important first.
     *
     * @throws IllegalStateException if [supporting] was already called or this scope has completed
     */
    public fun supporting(block: SupportingScope.() -> Unit) {
        // TODO(b/584617288): Confirm supporting-slot ordering, combinations, and compaction with
        // UX.
        check(!isClosed) { "TrackTemplateScope cannot be modified after trackTemplate completes." }
        check(supporting == null && !isConfiguringSupporting) {
            "The supporting slot was already configured."
        }
        isConfiguringSupporting = true
        try {
            supporting = SupportingScope.build(block)
        } finally {
            isConfiguringSupporting = false
        }
    }

    /**
     * Sets the optional [GlanceAdaptiveAction] run when tapping the widget.
     *
     * @param action tap action for the widget
     * @throws IllegalStateException if [action] was already set or this scope has completed
     */
    public fun action(action: GlanceAdaptiveAction) {
        check(!isClosed) { "TrackTemplateScope cannot be modified after trackTemplate completes." }
        check(this.action == null) { "The action slot was already configured." }
        this.action = action
    }

    internal fun build(): TrackTemplate {
        val resolvedPrimary = primary
        val resolvedSmallVisual = smallVisual
        require(resolvedPrimary != null && resolvedSmallVisual != null) {
            when {
                resolvedPrimary == null && resolvedSmallVisual == null ->
                    "TrackTemplate requires primary and smallVisual slots."
                resolvedPrimary == null -> "TrackTemplate requires a primary slot."
                else -> "TrackTemplate requires a smallVisual slot."
            }
        }
        return TrackTemplate(
            primary = resolvedPrimary,
            smallVisual = resolvedSmallVisual,
            secondary = secondary,
            heroVisual = heroVisual,
            supporting = supporting.orEmpty(),
            action = action,
        )
    }
}
