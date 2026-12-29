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

package androidx.glance.adaptive.appwidget.templates.track

import androidx.annotation.RestrictTo
import androidx.glance.adaptive.appwidget.matrix.MatrixBulbContent
import androidx.glance.adaptive.appwidget.matrix.MatrixCardContent
import androidx.glance.adaptive.appwidget.matrix.MatrixContent
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.appwidget.selection.from
import androidx.glance.adaptive.core.selection.ArchetypeSelector
import androidx.glance.adaptive.core.selection.HeightTier
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.selection.WidthTier
import androidx.glance.adaptive.core.slots.ActionComponent
import androidx.glance.adaptive.core.slots.ContainedRing
import androidx.glance.adaptive.core.slots.Graph
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.Ring
import androidx.glance.adaptive.core.templates.toSlotHero
import androidx.glance.adaptive.core.templates.toSlotLeading
import androidx.glance.adaptive.core.templates.toSlotSupporting
import androidx.glance.adaptive.core.templates.toSlotText
import androidx.glance.adaptive.core.templates.track.TrackTemplate

/**
 * Maps a [TrackTemplate] onto the Information Matrix, for any backend's matrix renderer, such as
 * [androidx.glance.adaptive.appwidget.matrix.remoteviews.RemoteViewsMatrixRenderer] or
 * [androidx.glance.adaptive.appwidget.matrix.remotecompose.RemoteComposeMatrixRenderer].
 *
 * This is the whole of the Track template: which component goes in which slot at each width and
 * height tier. Everything about the container (padding, spacing, the header's width budget, the
 * slots a short container cannot fit, the hero's height) belongs to the matrix.
 *
 * - **Width** decides horizontal richness: W1 stacks the header, W2 places the unit label under the
 *   headline, and wider tiers place it beside the headline while progressively admitting more
 *   action values.
 * - **Height** decides which rows appear: the actions, then the hero (with its description at H4).
 * - The narrowest, shortest containers have no room for a card, so the design draws the widget as a
 *   single ring with the metric inside: the bulb.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public object TrackMatrixSelector :
    ArchetypeSelector<TrackTemplate, AppWidgetSurface, MatrixContent> {

    override fun select(template: TrackTemplate, surface: AppWidgetSurface): MatrixContent {
        val tiers = SizeTiers.from(surface.dimensions, surface)
        val isNarrow = tiers.width == WidthTier.W1
        val leading = template.smallVisual.toSlotLeading()
        val ring = leading as? Ring
        val bulbIcon =
            when (leading) {
                is Ring -> leading.icon
                is Icon -> leading.icon
                null -> null
            }
        val primaryText = template.primary.toSlotText()

        // The bulb draws the headline inside the ring on narrow, short placements.
        // TODO(b/584617288): Double-check bulb vs. card fallback when ring == null.
        if (isNarrow && tiers.height <= HeightTier.H1) {
            return MatrixBulbContent(
                component =
                    ContainedRing(
                        progress = ring?.progress,
                        value = primaryText.value,
                        icon = bulbIcon,
                        sensitiveReplacement = primaryText.sensitiveReplacement,
                    ),
                hasDroppedSlots =
                    leading == null ||
                        template.secondary != null ||
                        template.heroVisual != null ||
                        template.supporting.isNotEmpty(),
            )
        }

        // W1 has a single column, so height alone decides whether the unit label fits. Wider tiers
        // place the unit label under (W2) or beside (W3-W4) the primary value.
        val showSecondary = !isNarrow || tiers.height >= HeightTier.H3
        val actionCount =
            when {
                isNarrow -> if (tiers.height >= HeightTier.H4) 1 else 0
                tiers.height < HeightTier.H2 -> 0
                tiers.width == WidthTier.W2 -> 1
                tiers.width == WidthTier.W3 -> 2
                else -> 3
            }
        val hero =
            when {
                isNarrow || tiers.height < HeightTier.H3 -> null
                tiers.height == HeightTier.H4 -> template.heroVisual?.toSlotHero()
                else ->
                    template.heroVisual?.toSlotHero()?.let {
                        (it as? Graph)?.withoutDescription() ?: it
                    }
            }
        val maxActions = minOf(actionCount, template.supporting.size)
        val actions = ArrayList<ActionComponent>(maxActions)
        for (i in template.supporting.indices) {
            if (actions.size == maxActions) break
            template.supporting[i].toSlotSupporting()?.let { actions.add(it) }
        }
        // TODO(b/584617288): Confirm with UX whether a card icon should be contained or bare.
        val cardLeading =
            (leading as? Icon)?.let { Icon(it.icon, it.contentDescription, contained = true) }
                ?: leading

        return MatrixCardContent(
            leading = cardLeading,
            primary = primaryText,
            wideHeadline = true,
            secondary = template.secondary?.takeIf { showSecondary }?.toSlotText(),
            hero = hero,
            actions = actions,
            compactHeader = tiers.width == WidthTier.W2,
            hasDroppedSlots =
                leading == null ||
                    (template.secondary != null && !showSecondary) ||
                    (template.heroVisual != null && hero == null) ||
                    actions.size < template.supporting.size,
        )
    }
}
