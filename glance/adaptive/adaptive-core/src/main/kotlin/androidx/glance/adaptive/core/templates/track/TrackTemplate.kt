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

import androidx.annotation.CheckResult
import androidx.annotation.RestrictTo
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.templates.AdaptiveBlock
import androidx.glance.adaptive.core.templates.AdaptiveChart
import androidx.glance.adaptive.core.templates.AdaptiveText
import androidx.glance.adaptive.core.templates.AdaptiveVisual
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate

private const val MAX_SUPPORTING_ITEMS = 3

/**
 * Builds a [TrackTemplate] using [TrackTemplateScope]:
 * ```kotlin
 * val weeklySteps = listOf(
 *     ChartBar(0.65f, "M"), ChartBar(1.0f, "T"), ChartBar(0.80f, "W"),
 *     ChartBar(1.0f, "T"), ChartBar(0.45f, "F"), ChartBar(1.0f, "S"), ChartBar(0.55f, "S"),
 * )
 *
 * val template = trackTemplate {
 *     smallVisual(ProgressRing(0.55f, AdaptiveIcon.fromResource(R.drawable.ic_steps)))
 *     primary(AdaptiveText("11,056", redactedText = "--"))
 *     secondary(AdaptiveText("Steps"))
 *     heroVisual(
 *         BarChart(
 *             bars = weeklySteps,
 *             startLabel = ChartLabel(AdaptiveText("7 Day Avg")),
 *             endLabel =
 *                 ChartLabel(
 *                     AdaptiveText("13,843"),
 *                     icon = AdaptiveIcon.fromResource(R.drawable.ic_arrow_up),
 *                 ),
 *         )
 *     )
 *     supporting {
 *         add(AdaptiveText("55%"))
 *         add(AdaptiveText("3,118 to go"))
 *         add(AdaptiveStatusTag("Z2"))
 *     }
 * }
 * ```
 *
 * @param block DSL block configuring the slots of the [TrackTemplate]
 * @return validated [TrackTemplate] instance
 * @throws IllegalArgumentException if [TrackTemplateScope.primary] or
 *   [TrackTemplateScope.smallVisual] is missing, or if there are more than 3 supporting items
 * @throws IllegalStateException if a slot is set more than once, or a scope is used after its block
 *   completes
 */
@CheckResult
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun trackTemplate(block: TrackTemplateScope.() -> Unit): TrackTemplate {
    val scope = TrackTemplateScope()
    try {
        scope.apply(block)
    } finally {
        scope.isClosed = true
    }
    return scope.build()
}

/**
 * Holds typed blocks for tracking progress, metrics, and historical charts.
 *
 * Build an instance with [trackTemplate]. Host renderers adapt the populated slots across
 * [androidx.glance.adaptive.core.selection.GlanceSurface] breakpoints.
 *
 * @property primary required headline metric [AdaptiveText]
 * @property smallVisual required compact [AdaptiveVisual] such as a
 *   [androidx.glance.adaptive.core.templates.ProgressRing] or
 *   [androidx.glance.adaptive.core.templates.AdaptiveIcon]
 * @property secondary optional unit label or subtitle [AdaptiveText] paired with [primary]
 * @property heroVisual optional [AdaptiveChart] such as a
 *   [androidx.glance.adaptive.core.templates.BarChart]
 * @property action optional [GlanceAdaptiveAction] run when tapping the widget, or `null` for an
 *   inert widget
 * @throws IllegalArgumentException if `supporting` contains more than 3 items
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class TrackTemplate
internal constructor(
    public val primary: AdaptiveText,
    public val smallVisual: AdaptiveVisual,
    public val secondary: AdaptiveText? = null,
    public val heroVisual: AdaptiveChart? = null,
    supporting: List<AdaptiveBlock> = emptyList(),
    public val action: GlanceAdaptiveAction? = null,
) : GlanceAdaptiveTemplate(templateId = TEMPLATE_ID) {

    /** Optional supporting blocks (at most 3), ordered by priority and defensively copied. */
    public val supporting: List<AdaptiveBlock> = supporting.toList()

    init {
        require(this.supporting.size <= MAX_SUPPORTING_ITEMS) {
            "TrackTemplate needs at most $MAX_SUPPORTING_ITEMS supporting items, " +
                "had ${this.supporting.size}."
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TrackTemplate) return false
        return primary == other.primary &&
            secondary == other.secondary &&
            smallVisual == other.smallVisual &&
            heroVisual == other.heroVisual &&
            supporting == other.supporting &&
            action == other.action
    }

    override fun hashCode(): Int {
        var result = primary.hashCode()
        result = 31 * result + (secondary?.hashCode() ?: 0)
        result = 31 * result + smallVisual.hashCode()
        result = 31 * result + (heroVisual?.hashCode() ?: 0)
        result = 31 * result + supporting.hashCode()
        result = 31 * result + (action?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "TrackTemplate(primary=$primary, secondary=$secondary, smallVisual=$smallVisual, " +
            "heroVisual=$heroVisual, supporting=$supporting, action=$action)"

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public companion object {
        /** Stable integer telemetry identifier for TrackTemplate. */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public const val TEMPLATE_ID: Int = 1
    }
}
