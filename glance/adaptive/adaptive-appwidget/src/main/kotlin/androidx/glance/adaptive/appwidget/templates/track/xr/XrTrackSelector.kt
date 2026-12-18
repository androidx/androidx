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

package androidx.glance.adaptive.appwidget.templates.track.xr

import androidx.annotation.RestrictTo
import androidx.glance.adaptive.appwidget.selection.AppWidgetSelectionResult
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.core.selection.ArchetypeSelector
import androidx.glance.adaptive.core.selection.SelectedLayoutPlan
import androidx.glance.adaptive.core.slots.ActionComponent
import androidx.glance.adaptive.core.slots.Badge
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.LeadingComponent
import androidx.glance.adaptive.core.slots.Ring
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.track.TrackTemplate

/**
 * Layout variants of the XR Glasses Tracker widget.
 *
 * Unlike mobile surfaces that span the full `W1..W4` x `H0..H4` density grid matrix, XR glasses
 * only use a small subset of that matrix and support two layouts: a single-row pill (`H1W4`) and a
 * two-row container (`H2W4`).
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public enum class XrTrackLayout {
    /** Single-row pill container (`420dp x 96dp` canonical). */
    Compact,

    /**
     * Two-row container with a supporting row beneath the main row (`420dp x 136dp`+ canonical).
     */
    Expanded,
}

/**
 * Resolved XR Tracker content selected from a [TrackTemplate] for a placement on
 * [AppWidgetSurface.XR].
 *
 * @property layout Selected compact or expanded layout variant.
 * @property leading Optional leading visual ([Ring] or [Icon]).
 * @property primary Headline metric text, when present as a [TemplateText].
 * @property secondary Optional trailing unit or label paired with [primary].
 * @property supporting Up to 3 supporting [TemplateText] or [Badge] items shown in
 *   [XrTrackLayout.Expanded].
 * @property hasDroppedSlots `true` when any populated slot on the input [TrackTemplate] was
 *   omitted.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class XrTrackContent(
    public val layout: XrTrackLayout,
    public val leading: LeadingComponent?,
    public val primary: TemplateText?,
    public val secondary: TemplateText?,
    supporting: List<ActionComponent>,
    override val hasDroppedSlots: Boolean,
) : AppWidgetSelectionResult, SelectedLayoutPlan<TrackTemplate> {
    /** Up to 3 supporting [TemplateText] or [Badge] items shown in [XrTrackLayout.Expanded]. */
    public val supporting: List<ActionComponent> = List(supporting.size) { i -> supporting[i] }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is XrTrackContent) return false
        return layout == other.layout &&
            leading == other.leading &&
            primary == other.primary &&
            secondary == other.secondary &&
            supporting == other.supporting &&
            hasDroppedSlots == other.hasDroppedSlots
    }

    override fun hashCode(): Int {
        var result = layout.hashCode()
        result = 31 * result + (leading?.hashCode() ?: 0)
        result = 31 * result + (primary?.hashCode() ?: 0)
        result = 31 * result + (secondary?.hashCode() ?: 0)
        result = 31 * result + supporting.hashCode()
        result = 31 * result + hasDroppedSlots.hashCode()
        return result
    }

    override fun toString(): String =
        "XrTrackContent(layout=$layout, leading=$leading, primary=$primary, " +
            "secondary=$secondary, supporting=$supporting, hasDroppedSlots=$hasDroppedSlots)"
}

/**
 * Selects the XR Glasses layout variant and displayable slots for a [TrackTemplate].
 *
 * Containers shorter than `136dp` (including the `96dp` canonical compact height and unspecified
 * `(0, 0)` dimensions) render [XrTrackLayout.Compact] and omit supporting items, because the
 * expanded layout requires `136dp` vertically (`20dp * 2` padding + `52dp` main row + `8dp` gap +
 * `36dp` supporting row). Containers `>= 136dp` render [XrTrackLayout.Expanded] when at least one
 * displayable supporting item ([TemplateText] or [Badge]) is present, and fall back to
 * [XrTrackLayout.Compact] otherwise.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public object XrTrackSelector : ArchetypeSelector<TrackTemplate, AppWidgetSurface, XrTrackContent> {

    /**
     * Minimum container height in dp required to fit the two-row [XrTrackLayout.Expanded] layout.
     */
    private const val MIN_EXPANDED_HEIGHT_DP = 136

    /** Maximum number of supporting items rendered in the XR Tracker's second row. */
    private const val MAX_SUPPORTING_ITEMS = 3

    override fun select(template: TrackTemplate, surface: AppWidgetSurface): XrTrackContent {
        val leading = template.leading.takeIf { it is Ring || it is Icon }
        val primary = template.primary as? TemplateText
        val secondary = template.secondary as? TemplateText

        val displayableSupporting = ArrayList<ActionComponent>(template.supporting.size)
        for (i in template.supporting.indices) {
            val item = template.supporting[i]
            if (item is TemplateText || item is Badge) {
                displayableSupporting.add(item)
            }
        }

        val canShowSupporting =
            surface.dimensions.heightDp >= MIN_EXPANDED_HEIGHT_DP &&
                displayableSupporting.isNotEmpty()
        val layout = if (canShowSupporting) XrTrackLayout.Expanded else XrTrackLayout.Compact
        val shownSupporting =
            if (canShowSupporting) {
                displayableSupporting.subList(
                    0,
                    minOf(MAX_SUPPORTING_ITEMS, displayableSupporting.size),
                )
            } else {
                emptyList()
            }

        val hasDroppedSlots =
            (template.leading != null && leading == null) ||
                (template.primary != null && primary == null) ||
                (template.secondary != null && secondary == null) ||
                template.hero != null ||
                shownSupporting.size < template.supporting.size

        return XrTrackContent(
            layout = layout,
            leading = leading,
            primary = primary,
            secondary = secondary,
            supporting = shownSupporting,
            hasDroppedSlots = hasDroppedSlots,
        )
    }
}
