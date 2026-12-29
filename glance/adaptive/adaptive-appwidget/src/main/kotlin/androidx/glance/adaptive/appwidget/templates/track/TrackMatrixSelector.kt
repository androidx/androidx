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
import androidx.collection.MutableFloatList
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.components.graph.GraphOverlay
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
import androidx.glance.adaptive.core.slots.ChartLabel
import androidx.glance.adaptive.core.slots.ContainedRing
import androidx.glance.adaptive.core.slots.Graph
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.Ring
import androidx.glance.adaptive.core.slots.TemplateText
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
 *   headline, and wider tiers place it beside the headline while progressively admitting more bars
 *   and action values.
 * - **Height** decides which rows appear: the actions, then the hero (with its captions where they
 *   fit), then the footer at H5.
 * - The narrowest, shortest containers have no room for a card, so the design draws the widget as a
 *   single ring with the metric inside: the bulb.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public object TrackMatrixSelector :
    ArchetypeSelector<TrackTemplate, AppWidgetSurface, MatrixContent> {

    /** Vertical gap between the slots from W2, closer than the default to leave the bars room. */
    private val SlotSpacing: Dp = 8.dp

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
                isNarrow -> if (tiers.height >= HeightTier.H2) 1 else 0
                tiers.height < HeightTier.H2 -> 0
                tiers.width == WidthTier.W2 -> 1
                tiers.width == WidthTier.W3 -> 2
                else -> 3
            }
        val showHero = !isNarrow && tiers.height >= HeightTier.H3
        val hero =
            template.heroVisual
                ?.takeIf { showHero }
                ?.toSlotHero()
                ?.let { (it as? Graph)?.lastBars(maxBars(tiers.width)) ?: it }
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
            graphOverlay = (hero as? Graph)?.let { overlay(it, tiers) },
            footer =
                if (!isNarrow && tiers.height >= HeightTier.H5) {
                    TemplateText(TrackHardcodedContent.Footer)
                } else {
                    null
                },
            slotSpacing = if (isNarrow) null else SlotSpacing,
            hasDroppedSlots =
                leading == null ||
                    (template.secondary != null && !showSecondary) ||
                    (template.heroVisual != null && hero == null) ||
                    actions.size < template.supporting.size,
        )
    }

    /** What only the widest cards have room for over their bars: the goal, and the values at H5. */
    private fun overlay(graph: Graph, tiers: SizeTiers): GraphOverlay? =
        if (tiers.width < WidthTier.W4 || tiers.height < HeightTier.H4) {
            null
        } else {
            GraphOverlay(
                barValues =
                    if (tiers.height >= HeightTier.H5) {
                        TrackHardcodedContent.barValues(graph.values.size)
                    } else {
                        emptyList()
                    },
                goalLabel = TrackHardcodedContent.GoalLabel,
                goalFraction = TrackHardcodedContent.GoalFraction,
            )
        }

    /** Most bars that a card at [width] draws wide enough to read. */
    private fun maxBars(width: WidthTier): Int =
        when (width) {
            WidthTier.W1,
            WidthTier.W2 -> 4
            WidthTier.W3 -> 5
            WidthTier.W4 -> 7
        }

    /**
     * This graph with only its last [count] bars, the most recent ones, and a start caption that
     * counts them. A graph with no more bars than that keeps the app's own caption.
     */
    private fun Graph.lastBars(count: Int): Graph {
        val first = values.size - count
        if (first <= 0) return this
        return Graph(
            values =
                MutableFloatList(count).apply {
                    for (i in first until this@lastBars.values.size) add(this@lastBars.values[i])
                },
            labels = if (labels.isEmpty()) labels else List(count) { labels[first + it] },
            goal = goal,
            emphasized = emphasized?.copyOfRange(first, values.size),
            dotted = dotted,
            startLabel =
                startLabel?.let {
                    ChartLabel(
                        TrackHardcodedContent.averageLabel(count),
                        it.icon,
                        it.sensitiveReplacement,
                    )
                },
            endLabel = endLabel,
        )
    }
}
