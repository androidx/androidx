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

package androidx.glance.adaptive.appwidget.matrix

import androidx.annotation.RestrictTo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.adaptive.appwidget.components.WideEmphasizedFont
import androidx.glance.adaptive.appwidget.components.badge.BadgeDefaults
import androidx.glance.adaptive.appwidget.components.estimateTextWidthDp
import androidx.glance.adaptive.appwidget.components.fitMetric
import androidx.glance.adaptive.appwidget.components.graph.GraphDefaults
import androidx.glance.adaptive.appwidget.components.graph.GraphLayout
import androidx.glance.adaptive.appwidget.components.graph.GraphOverlay
import androidx.glance.adaptive.appwidget.components.text.TemplateTextDefaults
import androidx.glance.adaptive.appwidget.selection.AppWidgetSelectionResult
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.appwidget.selection.from
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.selection.HeightTier
import androidx.glance.adaptive.core.selection.SelectedLayoutPlan
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.selection.WidthTier
import androidx.glance.adaptive.core.slots.ActionComponent
import androidx.glance.adaptive.core.slots.Badge
import androidx.glance.adaptive.core.slots.BulbComponent
import androidx.glance.adaptive.core.slots.ChartLabel
import androidx.glance.adaptive.core.slots.ContainedRing
import androidx.glance.adaptive.core.slots.Graph
import androidx.glance.adaptive.core.slots.HeroComponent
import androidx.glance.adaptive.core.slots.IconButton
import androidx.glance.adaptive.core.slots.IconGrid
import androidx.glance.adaptive.core.slots.IconTile
import androidx.glance.adaptive.core.slots.ItemList
import androidx.glance.adaptive.core.slots.LeadingComponent
import androidx.glance.adaptive.core.slots.ListItem
import androidx.glance.adaptive.core.slots.PrimaryComponent
import androidx.glance.adaptive.core.slots.SecondaryComponent
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.slots.TrailingComponent
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate

/*
 * The Information Matrix, independent of any rendering backend.
 *
 * A template's selector only declares which components belong in which slots at a size (a
 * [MatrixContent]); the matrix owns everything about the container: padding, spacing, corner
 * radius, and the header's width budget. Each backend's matrix renderer then draws the resolved
 * matrix, so a new template writes one mapping that works on every backend.
 */

/**
 * Largest share of a row header's content width the secondary text may take, so a long secondary
 * text is ellipsized before it squeezes out the primary text.
 */
private const val MATRIX_SECONDARY_MAX_WIDTH_FRACTION = 0.4f

/** Line height of the matrix's text as a multiple of its type size, for height estimates. */
private const val LINE_HEIGHT_RATIO = 1.25f

/** As [LINE_HEIGHT_RATIO], with the font padding that RemoteViews adds. */
private const val PADDED_LINE_HEIGHT_RATIO = 1.33f

/** Width of a supporting value, which mixes words and digits, compared to a run of bold digits. */
private const val SUPPORTING_WIDTH_RATIO = 0.97f

/** Least gap between two actions of the bottom row. */
private const val MIN_ACTION_SPACING_DP = 8f

/** Least padding a card gives up to keep its header slots at their full size. */
private const val MIN_HEADER_PADDING_DP = 8f

/**
 * Smallest diameter of the bulb's circle, so a newly pinned widget the host has not sized yet still
 * draws a valid bulb rather than collapsing.
 */
private const val MIN_BULB_CONTAINER_DP = 48f

/** Defaults every Information Matrix shares, which a card may override. */
internal object MatrixDefaults {

    /** Type size of the header's secondary text. */
    val SecondaryTextSize: TextUnit = 12.sp

    /**
     * Gap between the header's leading, primary and secondary slots.
     *
     * The backends draw it as fixed padding and margins, because a margin cannot be set at runtime
     * before API 31, so a card cannot override it. It is mirrored here for the header's width
     * budget.
     */
    val HeaderSpacing: Dp = 8.dp

    /**
     * Edge length of the leading component beside the header's texts, from the design's 56 dp
     * progress ring, and of a contained trailing one.
     */
    val LeadingSize: Dp = 56.dp

    /** Edge length of the leading component above the header's texts, unless its column is less. */
    val StackedLeadingSize: Dp = 48.dp

    /**
     * Padding between the widget bounds and the slots of a card that sets none of its own: 8 dp for
     * W1 cards and 12 dp for wider ones, at any height.
     */
    fun padding(tiers: SizeTiers): Dp = if (tiers.width == WidthTier.W1) 8.dp else 12.dp

    /** Vertical gap between the header, hero and action slots. */
    fun slotSpacing(tiers: SizeTiers): Dp =
        when {
            tiers.width == WidthTier.W1 -> 16.dp
            tiers.height == HeightTier.H2 -> 12.dp
            else -> 14.dp
        }

    /** Type size of the primary text, which grows with the width tier. */
    fun primaryTextSize(tiers: SizeTiers): TextUnit =
        when (tiers.width) {
            WidthTier.W1,
            WidthTier.W2 -> 20.sp
            WidthTier.W3 -> 30.sp
            WidthTier.W4 -> 40.sp
        }

    /**
     * How much wider than tall the header's trailing component is drawn: the design's trailing
     * button is a 64 dp wide pill as tall as the 56 dp leading icon.
     */
    val TrailingExtraWidth: Dp = 8.dp

    /** Width of a compact header trailing pill button (`52 × 32 dp` visual in `52 × 48 dp`). */
    val CompactTrailingPillWidth: Dp = 52.dp

    /** Visual height of a compact header trailing pill button (`52 × 32 dp`). */
    val CompactTrailingPillVisualHeight: Dp = 32.dp

    /** Touch-target height of a compact header trailing pill button (`52 × 48 dp`). */
    val CompactTrailingPillTouchHeight: Dp = 48.dp

    /** Glyph size drawn inside a compact header trailing pill button (`20 dp`). */
    val CompactTrailingPillGlyphSize: Dp = 20.dp

    /** Glyph size of an uncontained trailing icon button (e.g. a bare `refresh` icon) at `W2+`. */
    val UncontainedTrailingGlyphSize: Dp = 24.dp

    /** Glyph size of an uncontained trailing icon button inside a narrow `W1` row header. */
    val UncontainedTrailingCompactGlyphSize: Dp = 16.dp

    /**
     * Glyph size of an uncontained trailing icon button: [UncontainedTrailingCompactGlyphSize] in
     * narrow `W1` horizontal headers, [UncontainedTrailingGlyphSize] from `W2` upward.
     */
    fun uncontainedTrailingGlyphSize(tiers: SizeTiers): Dp =
        if (tiers.width == WidthTier.W1) UncontainedTrailingCompactGlyphSize
        else UncontainedTrailingGlyphSize

    /**
     * Touch-target width of an uncontained trailing icon button, centering the 24 dp glyph with 8
     * dp horizontal padding on each side.
     */
    val UncontainedTrailingWidth: Dp = 40.dp

    /**
     * Width of an uncontained trailing icon button: [UncontainedTrailingWidth] at `W2+`, shrinking
     * to [UncontainedTrailingGlyphSize] in narrow `W1` horizontal headers.
     */
    fun uncontainedTrailingWidth(tiers: SizeTiers): Dp =
        if (tiers.width == WidthTier.W1) UncontainedTrailingGlyphSize else UncontainedTrailingWidth

    /**
     * Touch-target height of an uncontained trailing icon button: 40 dp for standard row headers
     * (which already enforce [HeaderRowMinHeight]) and compact headers at `H2+`, shrinking to the
     * 24 dp glyph height only in compact `H0`/`H1` headers.
     */
    fun uncontainedTrailingHeight(tiers: SizeTiers, compactHeader: Boolean = false): Dp =
        if (compactHeader && tiers.height <= HeightTier.H1) UncontainedTrailingGlyphSize
        else UncontainedTrailingWidth

    /** Gap between a headline and the secondary text under it, mirrored from the backends. */
    val HeadlineSpacing: Dp = 2.dp

    /** Least height of a header in a row, which the backends declare in its layout. */
    val HeaderRowMinHeight: Dp = 56.dp

    /** Height of the bottom action row with an icon button, whose touch target it holds. */
    val ActionRowHeight: Dp = 48.dp

    /** Least height of the bottom action row, which the backends declare in its layout. */
    val ActionRowMinHeight: Dp = 24.dp

    /** Type size of the footer. */
    val FooterTextSize: TextUnit = 12.sp

    /** Most lines the footer takes before it is ellipsized. */
    const val FooterMaxLines: Int = 2

    /** Gap between the footer and the slot above it, mirrored from the backends. */
    val FooterSpacing: Dp = 4.dp

    /** Whether the header stacks: W1 is too narrow for the leading component beside the primary. */
    fun isStacked(tiers: SizeTiers): Boolean = tiers.width == WidthTier.W1
}

/**
 * What a template's selector puts in the matrix at a size: a card or a bulb.
 *
 * The [SelectedLayoutPlan] a matrix selector hands to a matrix renderer.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public sealed interface MatrixContent :
    AppWidgetSelectionResult, SelectedLayoutPlan<GlanceAdaptiveTemplate> {
    /**
     * Whether any non-blank optional template slot was omitted from this matrix content due to
     * responsive container size compaction.
     */
    override val hasDroppedSlots: Boolean
}

/**
 * Quick actions attached to a [MatrixCardContent] outside the header and bottom action row.
 *
 * Mutually exclusive with [MatrixCardContent.actions] (the bottom supporting row).
 */
internal sealed interface CardQuickActions {
    /**
     * Vertical action rail placed at the card's trailing edge beside the body on expanded sizes
     * (`W3–W4 × H3+`). When [hideHeader] is `false`, the header spans full width above the
     * body-and-rail split. When [hideHeader] is `true`, static renderers omit the card header while
     * the rail is active, and dynamic renderers (such as RemoteCompose) hide the header while the
     * rail is visible and reveal it when shrunk below `W3 × H3`.
     */
    class AdaptiveRail(actions: List<IconButton>, val hideHeader: Boolean = true) :
        CardQuickActions {
        val actions: List<IconButton> = List(actions.size) { i -> actions[i] }

        init {
            require(this.actions.isNotEmpty()) {
                "An adaptive action rail requires at least one action."
            }
        }

        override fun equals(other: Any?): Boolean =
            this === other ||
                (other is AdaptiveRail &&
                    actions == other.actions &&
                    hideHeader == other.hideHeader)

        override fun hashCode(): Int = 31 * actions.hashCode() + hideHeader.hashCode()

        override fun toString(): String =
            "CardQuickActions.AdaptiveRail(actions=$actions, hideHeader=$hideHeader)"
    }
}

/**
 * Compact-breakpoint adjustments a dynamic renderer (such as RemoteCompose) applies live while the
 * user drags a widget across size tiers, without waiting for a host re-render.
 *
 * Populated by template selectors from their own geometry tokens so the matrix renderer remains
 * template-agnostic.
 *
 * @throws IllegalArgumentException if [collapseHeaderTrailingBelowWidthDp] is not positive.
 */
internal class LiveResizeSpec(
    val collapseHeaderInCompactHeight: Boolean = false,
    val collapseHeaderTrailingBelowWidthDp: Dp? = null,
) {
    init {
        require(
            collapseHeaderTrailingBelowWidthDp == null ||
                collapseHeaderTrailingBelowWidthDp.value > 0f
        ) {
            "Collapse header trailing threshold must be positive, was " +
                "$collapseHeaderTrailingBelowWidthDp."
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LiveResizeSpec) return false
        return collapseHeaderInCompactHeight == other.collapseHeaderInCompactHeight &&
            collapseHeaderTrailingBelowWidthDp == other.collapseHeaderTrailingBelowWidthDp
    }

    override fun hashCode(): Int {
        var result = collapseHeaderInCompactHeight.hashCode()
        result = 31 * result + (collapseHeaderTrailingBelowWidthDp?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "LiveResizeSpec(collapseHeaderInCompactHeight=$collapseHeaderInCompactHeight, " +
            "collapseHeaderTrailingBelowWidthDp=$collapseHeaderTrailingBelowWidthDp)"
}

/**
 * The main card: header, hero and action slots, top to bottom.
 *
 * Every slot is optional; which ones a template needs is the template's rule, not the matrix's. An
 * absent primary component leaves its position empty, so the secondary one does not move. A
 * selector fills a slot only when the size has room for it and the template has data for it.
 *
 * A card with every slot empty is valid and draws only its background, so a template with no data
 * at a size still renders as an empty card rather than failing.
 *
 * The [actions] list forms the bottom row, leading to trailing, with trailing `null` entries
 * trimmed. An absent action before a present one leaves its position empty and keeps its place, so
 * the actions after it do not move. With no action at all, the row is hidden.
 *
 * A compact card, such as the design's `Linear` strip on the lock screen, is a header-only card
 * with no padding and a smaller [leadingSize] and [primaryTextSize]. A card that sets
 * [compactHeader] (or [leadingSize]) lays its header out as a label, with the secondary text under
 * the primary one (see [ResolvedMatrixCard.compactHeader]).
 *
 * @property leading Component for the leading slot, or `null` to hide it with the gap after it.
 * @property primary Component for the primary slot, or `null` to leave it empty.
 * @property secondary Component for the secondary slot, or `null` to hide it. In a row header, its
 *   width is deducted from [primary]'s width budget.
 * @property trailing Component for the header's trailing slot, or `null` to hide it. A stacked
 *   header has no room for it and hides it.
 * @property hero Component for the hero slot, or `null` to hide it.
 * @property actions Components for the bottom action row, leading to trailing (mutually exclusive
 *   with [quickActions]).
 * @property graphOverlay What to draw over the bars of a [Graph] in the [hero] slot, or `null`.
 * @property footer Text at the bottom of the card, or `null` for none. It is hidden where it would
 *   leave the hero too short, and on a card with a scrollable list or an action rail.
 * @property padding Padding between the widget bounds and the slots, or `null` for
 *   [MatrixDefaults.padding].
 * @property topPadding Optional top padding overriding [padding] on the top edge (for example, to
 *   compensate for a compact trailing pill's vertical touch-target inset), or `null` for the same
 *   as the bottom edge.
 * @property slotSpacing Vertical gap between the slots, or `null` for [MatrixDefaults.slotSpacing].
 * @property leadingSize Edge length of the leading component, or `null` for
 *   [MatrixDefaults.LeadingSize], or [MatrixDefaults.StackedLeadingSize] in a stacked header, which
 *   still shrinks it to fit its column.
 * @property primaryTextSize Type size of the primary text, or `null` for
 *   [MatrixDefaults.primaryTextSize].
 * @property wideHeadline Whether the primary text is the card's headline metric, drawn in the
 *   design's heavy, wide type (see [WideEmphasizedFont]).
 * @property compactHeader Whether to lay out the header as a compact label (no minimum height of
 *   its own; secondary text stacked under primary in a row). Defaults to `leadingSize != null`.
 * @property headerHorizontalPadding Extra horizontal inset applied to a row header (for example, to
 *   align a text-only header with inset list items beneath it).
 * @property stackHeaderInNarrowWidth Whether a narrow [WidthTier.W1] card stacks its header slots
 *   vertically instead of keeping a compact horizontal header row (defaults to `true`).
 * @property compactTrailingPill Whether a contained trailing [IconButton] renders as a compact
 *   primary pill (`52 × 32 dp` visual inside a `52 × 48 dp` touch target) instead of the classic
 *   `64 × 56 dp` secondary-container pill.
 * @property quickActions Optional trailing action rail (mutually exclusive with bottom [actions]).
 * @property liveResize Optional dynamic-renderer live-resize adjustments, or `null` when static.
 * @property action Optional tap action for the card surface itself, or `null` when only its
 *   interactive child components handle taps.
 * @throws IllegalArgumentException if [topPadding], [leadingSize], or [headerHorizontalPadding] is
 *   negative, [primaryTextSize] is not positive, [compactHeader] is `false` while [leadingSize] is
 *   non-null, or both [actions] and [quickActions] are populated.
 */
internal class MatrixCardContent(
    val leading: LeadingComponent? = null,
    val primary: PrimaryComponent? = null,
    val secondary: SecondaryComponent? = null,
    val trailing: TrailingComponent? = null,
    val hero: HeroComponent? = null,
    actions: List<ActionComponent?> = emptyList(),
    val graphOverlay: GraphOverlay? = null,
    val footer: TemplateText? = null,
    val padding: Dp? = null,
    val topPadding: Dp? = null,
    val slotSpacing: Dp? = null,
    val leadingSize: Dp? = null,
    val primaryTextSize: TextUnit? = null,
    val wideHeadline: Boolean = false,
    val compactHeader: Boolean = leadingSize != null,
    val headerHorizontalPadding: Dp = 0.dp,
    val stackHeaderInNarrowWidth: Boolean = true,
    val compactTrailingPill: Boolean = false,
    val quickActions: CardQuickActions? = null,
    val liveResize: LiveResizeSpec? = null,
    val action: GlanceAdaptiveAction? = null,
    override val hasDroppedSlots: Boolean = false,
) : MatrixContent {
    /** The action positions of the bottom row, leading to trailing, up to the last non-null one. */
    val actions: List<ActionComponent?> = actions.dropLastWhile { it == null }

    init {
        require(topPadding == null || topPadding.value >= 0f) {
            "Top padding must not be negative, was $topPadding."
        }
        require(leadingSize == null || leadingSize.value >= 0f) {
            "Leading size must not be negative, was $leadingSize."
        }
        require(primaryTextSize == null || primaryTextSize.value > 0f) {
            "Primary text size must be positive, was $primaryTextSize."
        }
        require(headerHorizontalPadding.value >= 0f) {
            "Header horizontal padding must not be negative, was $headerHorizontalPadding."
        }
        require(compactHeader || leadingSize == null) {
            "A card with an explicit leadingSize must use compactHeader."
        }
        require(quickActions == null || this.actions.isEmpty()) {
            "A card cannot combine bottom actions with quickActions."
        }
    }
}

/**
 * The bulb: a single component that is the whole widget, centered in a circle, with no card.
 *
 * @property component Component for the bulb slot.
 * @property hasDroppedSlots Whether optional template slots were omitted to fit the bulb.
 */
internal class MatrixBulbContent(
    val component: BulbComponent,
    override val hasDroppedSlots: Boolean = false,
) : MatrixContent

/**
 * A [MatrixCardContent] laid out for its container: every size and text a backend needs to draw it.
 *
 * Text is already what the surface shows: a sensitive text is replaced on the lock screen.
 *
 * @property tiers Size tiers the card was laid out at, for the components that adapt to them, such
 *   as a graph's bar spacing.
 * @property padding Padding between the widget bounds and the start and end edges.
 * @property topPadding Padding between the top widget edge and the top slot (equals [bottomPadding]
 *   when [MatrixCardContent.topPadding] is `null`).
 * @property bottomPadding Padding between the bottom slot and the bottom widget edge: [padding],
 *   unless a container too short for its header gave some of it up.
 * @property slotSpacing Vertical gap between the slots.
 * @property stacked Whether the header slots run down rather than across.
 * @property leading Component in the leading slot, or `null`.
 * @property leadingSize Edge length the leading component is drawn at.
 * @property compactHeader Whether the header is laid out as a label rather than a headline (see
 *   [MatrixCardContent.compactHeader]): the header has no minimum height of its own, so it is as
 *   tall as its tallest slot, and in a row the secondary text runs under the primary one rather
 *   than beside it.
 * @property primary Component in the primary slot, already fitted to its width budget, or `null`
 *   when empty.
 * @property primaryTextSize Type size of [primary].
 * @property headlineFont Font [primary] is drawn with, or `null` for the default bold one.
 * @property secondary Component in the secondary slot, or `null` when hidden.
 * @property secondaryMaxWidth Widest [secondary] may be drawn before it is ellipsized, or `null`
 *   when it has the whole content width to itself.
 * @property trailing Component in the header's trailing slot, or `null` when hidden.
 * @property trailingSize Edge length [trailing] is drawn at:
 *   [MatrixDefaults.CompactTrailingPillTouchHeight] (clamped to the content height) when
 *   [compactTrailingPill] is `true`, [MatrixDefaults.LeadingSize] (clamped to the content height)
 *   for standard contained buttons, or [MatrixDefaults.uncontainedTrailingHeight] when uncontained.
 * @property hero Component in the hero slot, or `null` when hidden.
 * @property heroHeight Height the hero is drawn in, estimated from the container and the slots
 *   around it, for a hero that lays itself out by it, such as an icon grid capping its rows; `null`
 *   when there is no hero or the container has no size.
 * @property graphLayout Layout of a [Graph] in the hero slot.
 * @property actions The action positions of the bottom row; empty when hidden.
 * @property footer Text at the bottom of the card, or `null` when hidden.
 * @property headerHorizontalPadding Extra horizontal inset applied to a row header.
 * @property headerRowMinHeight Minimum height of a standard row header, clamped to the card's
 *   content height so short containers do not overflow.
 * @property contentHeight Inner content height of the card (`containerHeight - topPadding -
 *   bottomPadding`), or `null` when the container has no size, used by full-height side slots such
 *   as the action rail when no header is shown above it.
 * @property compactTrailingPill Whether a contained trailing [IconButton] renders as the compact
 *   primary pill (`52 × 32 dp` visual in `52 × 48 dp` target).
 * @property quickActions Trailing action rail with sensitive descriptions already replaced on the
 *   lock screen, or `null` when hidden.
 * @property liveResize Dynamic-renderer live-resize adjustments, or `null` when static.
 * @property action Optional tap action for the card surface itself, or `null` when only its
 *   interactive child components handle taps.
 */
internal class ResolvedMatrixCard(
    val tiers: SizeTiers,
    val padding: Dp,
    val slotSpacing: Dp,
    val stacked: Boolean,
    val leading: LeadingComponent?,
    val leadingSize: Dp,
    val compactHeader: Boolean,
    val primary: PrimaryComponent?,
    val primaryTextSize: TextUnit,
    val headlineFont: WideEmphasizedFont?,
    val secondary: SecondaryComponent?,
    val secondaryMaxWidth: Dp?,
    val trailing: TrailingComponent?,
    val trailingSize: Dp,
    val hero: HeroComponent?,
    val heroHeight: Dp?,
    val graphLayout: GraphLayout,
    val actions: List<ActionComponent?>,
    val footer: TemplateText?,
    val headerHorizontalPadding: Dp = 0.dp,
    val headerRowMinHeight: Dp = MatrixDefaults.HeaderRowMinHeight,
    val contentHeight: Dp? = null,
    val compactTrailingPill: Boolean = false,
    val quickActions: CardQuickActions? = null,
    val liveResize: LiveResizeSpec? = null,
    val bottomPadding: Dp = padding,
    val topPadding: Dp = bottomPadding,
    val action: GlanceAdaptiveAction? = null,
) {
    /**
     * Whether the bottom action row centers its only action. It starts at the card's edge under a
     * hero, whose captions do too; more than one action always spreads to the edges.
     */
    val centersActions: Boolean
        get() = actions.size == 1 && (stacked || hero == null)
}

/**
 * A [MatrixBulbContent] laid out for its container.
 *
 * @property component Component in the bulb slot.
 * @property containerSize Diameter of the circle the component sits in.
 */
internal class ResolvedMatrixBulb(val component: BulbComponent, val containerSize: Dp)

/**
 * Lays [content] out for its placement on [surface].
 *
 * The tiers decide the defaults; the container's size decides the header's budget: a stacked header
 * (when [MatrixCardContent.stackHeaderInNarrowWidth] is `true` at [WidthTier.W1]) places its
 * leading component alone across the content width, and a row header spans the content height. A
 * container too short for its header gives up default padding above and below it first (down to 8
 * dp), and keeps the padding at its sides; one still too small shrinks the leading, contained
 * trailing, and row min-height slots. A [CardQuickActions.AdaptiveRail] sits beside the body below
 * the header when `hideHeader = false`, so the header keeps the full card width while the rail
 * shares the remaining height with the body. Under a leading component, the primary text is
 * shortened to that component's width. In a row, it gets what the leading component, the secondary
 * text and the gaps leave, and is shortened to fit it; the secondary text takes at most 40% of the
 * row, and is ellipsized past it. A contained trailing component takes
 * [MatrixDefaults.CompactTrailingPillWidth] when [MatrixCardContent.compactTrailingPill] is `true`
 * or its resolved size plus [MatrixDefaults.TrailingExtraWidth] otherwise, while an uncontained
 * trailing button takes [MatrixDefaults.uncontainedTrailingWidth]; a stacked header drops it. On
 * the lock screen, sensitive text and action descriptions are replaced first.
 *
 * @param content The components to lay out.
 * @param surface The target surface, carrying the container size as
 *   [androidx.glance.adaptive.core.selection.GlanceSurface.dimensions].
 * @param fontScale The user's font scale, used when [spToDp] is omitted and for scaled graph
 *   widths.
 * @param spToDp Converts a text size from SP to DP, for width and height estimates. The platform
 *   does not scale every size alike from API 34, so the renderers pass its own conversion.
 * @param headlineFontFor Font the backend draws a [MatrixCardContent.wideHeadline] with at a width.
 * @param headlineWidthDp Optional override returning the width of a headline in a font at a type
 *   size, both in DP. When `null`, each font reuses one [android.graphics.Paint] across calls.
 * @return The laid out card.
 */
internal fun resolve(
    content: MatrixCardContent,
    surface: AppWidgetSurface,
    fontScale: Float = 1f,
    spToDp: (Float) -> Float = { it * fontScale },
    headlineFontFor: (WidthTier) -> WideEmphasizedFont = { WideEmphasizedFont.Default },
    headlineWidthDp: ((WideEmphasizedFont, String, Float) -> Float)? = null,
): ResolvedMatrixCard {
    val dimensions = surface.dimensions
    val tiers = SizeTiers.from(dimensions, surface)
    val widthDp = dimensions.widthDp.toFloat()
    val heightDp = dimensions.heightDp.toFloat()
    val stacked = content.stackHeaderInNarrowWidth && MatrixDefaults.isStacked(tiers)
    val spacingDp = (content.slotSpacing ?: MatrixDefaults.slotSpacing(tiers)).value
    val leading = content.leading
    // TODO(b/578041570): Keep both the value and its sensitive replacement and let the renderer
    //  pick, so a RemoteCompose renderer can redact at runtime. fitTo must then keep the
    //  replacement too, and fit it separately.
    val locked = surface == AppWidgetSurface.MOBILE_LOCK_SCREEN
    val leadingDefaultDp =
        (content.leadingSize
                ?: if (stacked) MatrixDefaults.StackedLeadingSize else MatrixDefaults.LeadingSize)
            .value
    val availableSecondary = content.secondary?.shownOn(locked)
    // A compact header runs the secondary text under the primary one rather than beside it.
    val compactHeader = content.compactHeader
    // A stacked header has no room beside its slots for a trailing component.
    val trailing = content.trailing?.takeUnless { stacked }?.shownOn(locked)
    val compactTrailingPill =
        content.compactTrailingPill && (trailing as? IconButton)?.contained == true
    val uncontainedTrailing = (trailing as? IconButton)?.contained == false
    val hasHeader =
        leading != null || content.primary != null || availableSecondary != null || trailing != null
    val railHidesHeader =
        content.quickActions is CardQuickActions.AdaptiveRail && content.quickActions.hideHeader

    val paddingDp = (content.padding ?: MatrixDefaults.padding(tiers)).value
    var verticalPaddingDp = paddingDp
    if (content.padding == null) {
        val headerTargetHeightDp =
            maxOf(
                if (leading != null) leadingDefaultDp else 0f,
                when {
                    trailing == null -> 0f
                    compactTrailingPill -> MatrixDefaults.CompactTrailingPillTouchHeight.value
                    !uncontainedTrailing -> MatrixDefaults.LeadingSize.value
                    else -> 0f
                },
                if (!stacked && !compactHeader && hasHeader) MatrixDefaults.HeaderRowMinHeight.value
                else 0f,
            )
        if (headerTargetHeightDp > 0f && heightDp > 0f) {
            verticalPaddingDp =
                verticalPaddingDp.coerceAtMost(
                    ((heightDp - headerTargetHeightDp) / 2f).coerceAtLeast(MIN_HEADER_PADDING_DP)
                )
        }
    }
    val topPaddingDp = content.topPadding?.value ?: verticalPaddingDp
    val contentWidthDp = (widthDp - 2 * paddingDp).coerceAtLeast(0f)
    val contentHeightDp = (heightDp - topPaddingDp - verticalPaddingDp).coerceAtLeast(0f)
    val leadingSizeDp =
        if (leading == null) {
            0f
        } else {
            var capped = leadingDefaultDp
            if (stacked && widthDp > 0f) capped = capped.coerceAtMost(contentWidthDp)
            if (heightDp > 0f) capped = capped.coerceAtMost(contentHeightDp)
            capped.coerceAtLeast(0f)
        }
    val headerRowMinHeightDp =
        if (heightDp > 0f) {
            MatrixDefaults.HeaderRowMinHeight.value.coerceAtMost(contentHeightDp)
        } else {
            MatrixDefaults.HeaderRowMinHeight.value
        }

    val headerHorizontalPadding = if (stacked) 0.dp else content.headerHorizontalPadding
    val rowHeaderWidthDp = (contentWidthDp - 2 * headerHorizontalPadding.value).coerceAtLeast(0f)
    val primaryTextSize = content.primaryTextSize ?: MatrixDefaults.primaryTextSize(tiers)
    val isHeadline = content.wideHeadline
    val actionsWidthDp = if (widthDp > 0f) contentWidthDp else Float.MAX_VALUE
    val supportingTextSizeDp =
        spToDp(TemplateTextDefaults.supportingTextSize(narrow = stacked).value)
    val badgeTextSizeDp = spToDp(BadgeDefaults.LabelTextSize.value)
    val shownActions =
        List(content.actions.size) { i -> content.actions[i]?.shownOn(locked) }
            .fitToWidth(actionsWidthDp, supportingTextSizeDp, badgeTextSizeDp)
    val actionRowHeightDp =
        estimatedActionRowHeightDp(
            actions = shownActions,
            widthDp = actionsWidthDp,
            textSizeDp = supportingTextSizeDp,
            badgeTextSizeDp = badgeTextSizeDp,
            maxLines = TemplateTextDefaults.supportingMaxLines(narrow = stacked),
        )
    // Under a headline in a row, the secondary text gives way where both lines have no room.
    val secondary = availableSecondary?.takeIf {
        !isHeadline ||
            !compactHeader ||
            stacked ||
            heightDp <= 0f ||
            lineHeightDp(primaryTextSize.value, spToDp) +
                MatrixDefaults.HeadlineSpacing.value +
                lineHeightDp(MatrixDefaults.SecondaryTextSize.value, spToDp) +
                actionRowHeightDp <= contentHeightDp
    }
    val secondaryBeside = !stacked && !compactHeader
    // A stacked secondary text has a line to itself, and an unsized container has no width to
    // share.
    val secondaryBesideMaxWidthDp =
        if (secondaryBeside && secondary != null && widthDp > 0f) {
            (rowHeaderWidthDp * MATRIX_SECONDARY_MAX_WIDTH_FRACTION).coerceAtLeast(0f)
        } else {
            null
        }
    val resolvedTrailingSizeDp =
        when {
            trailing == null -> 0f
            compactTrailingPill ->
                if (heightDp > 0f) {
                    MatrixDefaults.CompactTrailingPillTouchHeight.value.coerceAtMost(
                        contentHeightDp
                    )
                } else {
                    MatrixDefaults.CompactTrailingPillTouchHeight.value
                }
            uncontainedTrailing ->
                MatrixDefaults.uncontainedTrailingHeight(tiers, compactHeader).value
            heightDp > 0f -> MatrixDefaults.LeadingSize.value.coerceAtMost(contentHeightDp)
            else -> MatrixDefaults.LeadingSize.value
        }
    var primaryMaxWidthDp =
        when {
            !stacked -> rowHeaderWidthDp
            // The design shortens the metric under a leading component to its width, such as "10K"
            // under the ring.
            leading != null -> contentWidthDp.coerceAtMost(leadingSizeDp)
            else -> contentWidthDp
        }
    if (!stacked) {
        if (leading != null) primaryMaxWidthDp -= leadingSizeDp + MatrixDefaults.HeaderSpacing.value
        if (trailing != null) {
            primaryMaxWidthDp -=
                when {
                    compactTrailingPill ->
                        MatrixDefaults.CompactTrailingPillWidth.value +
                            MatrixDefaults.HeaderSpacing.value
                    uncontainedTrailing ->
                        MatrixDefaults.uncontainedTrailingWidth(tiers).value +
                            MatrixDefaults.HeaderSpacing.value
                    else ->
                        resolvedTrailingSizeDp +
                            MatrixDefaults.TrailingExtraWidth.value +
                            MatrixDefaults.HeaderSpacing.value
                }
        }
        secondary
            ?.takeIf { secondaryBeside }
            ?.let {
                val secondaryWidthDp = it.estimatedWidthDp(spToDp)
                primaryMaxWidthDp -=
                    MatrixDefaults.HeaderSpacing.value +
                        secondaryWidthDp.coerceAtMost(secondaryBesideMaxWidthDp ?: secondaryWidthDp)
            }
    }
    primaryMaxWidthDp = primaryMaxWidthDp.coerceAtLeast(0f)
    // Under the primary text, the secondary text has the primary text's width.
    val secondaryMaxWidthDp =
        if (compactHeader && !stacked && secondary != null && widthDp > 0f) {
            primaryMaxWidthDp
        } else {
            secondaryBesideMaxWidthDp
        }

    val hasShownHeader =
        leading != null || content.primary != null || secondary != null || trailing != null
    val headerHeightDp =
        if (hasShownHeader && !railHidesHeader) {
            estimatedHeaderHeightDp(
                stacked = stacked,
                compact = compactHeader,
                headerRowMinHeightDp = headerRowMinHeightDp,
                leadingSizeDp = if (leading != null) leadingSizeDp else 0f,
                trailingSizeDp = resolvedTrailingSizeDp,
                primaryTextSizeSp = primaryTextSize.value,
                hasPrimary = content.primary != null,
                hasSecondary = secondary != null,
                isHeadline = isHeadline,
                spToDp = spToDp,
            )
        } else {
            null
        }
    // A column too short for its header and its action keeps the header, rather than clip either.
    val hasHero = content.hero != null
    val actionsFit =
        !stacked ||
            hasHero ||
            heightDp <= 0f ||
            (headerHeightDp ?: 0f) + actionRowHeightDp <= contentHeightDp
    val initialActions = if (actionsFit) shownActions else emptyList()
    val quickActions = content.quickActions?.redactedIf(locked)
    val resolvedContentHeightDp = if (heightDp > 0f) contentHeightDp else null
    // What the header and the actions leave of the card's height.
    val slackDp = resolvedContentHeightDp?.let {
        var slack = it
        if (headerHeightDp != null) {
            slack -= headerHeightDp
            if (hasHero) slack -= spacingDp
        }
        if (initialActions.isNotEmpty() && actionRowHeightDp > 0f) {
            slack -= actionRowHeightDp
            if (hasHero) slack -= spacingDp
        }
        slack
    }
    val graphLineHeight = (spToDp(GraphDefaults.LabelTextSize.value) * PADDED_LINE_HEIGHT_RATIO).dp
    // Only the plain card has a footer slot.
    val hasFooterSlot =
        content.quickActions == null && (content.hero as? ItemList)?.isScrollable != true
    val availableFooter = content.footer?.takeIf { hasFooterSlot }?.redactedIf(locked)
    val footerHeightDp =
        if (availableFooter != null) {
            estimatedFooterHeightDp(availableFooter, contentWidthDp, spToDp)
        } else {
            0f
        }
    val footerFits =
        slackDp == null ||
            when (val hero = content.hero) {
                is Graph ->
                    GraphDefaults.plotHeight(
                        hero,
                        (slackDp - footerHeightDp).dp,
                        tiers,
                        graphLineHeight,
                    ) >= GraphDefaults.ComfortablePlotHeight
                else -> slackDp >= footerHeightDp
            }
    val footer = availableFooter?.takeIf { footerFits }
    val heroHeightDp =
        if (hasHero && slackDp != null) {
            (if (footer != null) slackDp - footerHeightDp else slackDp).coerceAtLeast(0f)
        } else {
            null
        }
    val hero = content.hero?.shownOn(locked)?.fitTo(heroHeightDp, tiers, graphLineHeight)
    val actions =
        if (
            stacked &&
                hero == null &&
                heightDp > 0f &&
                (headerHeightDp ?: 0f) + actionRowHeightDp > contentHeightDp
        ) {
            emptyList()
        } else {
            initialActions
        }
    val graphLayout =
        if (hero is Graph) {
            GraphDefaults.layout(
                graph = hero,
                overlay = content.graphOverlay?.takeUnless { locked },
                width = contentWidthDp.dp,
                height = heroHeightDp?.dp ?: Dp.Unspecified,
                tiers = tiers,
                lineHeight = graphLineHeight,
                fontScale = fontScale,
                spToDp = spToDp,
            )
        } else {
            GraphLayout(tiers)
        }

    val primary = content.primary?.shownOn(locked)
    val primaryTextSizeDp = spToDp(primaryTextSize.value)
    fun primaryWidthDp(font: WideEmphasizedFont?): (String) -> Float =
        when {
            font == null -> { text ->
                estimateTextWidthDp(text, primaryTextSizeDp)
            }
            headlineWidthDp != null -> { text ->
                headlineWidthDp(font, text, primaryTextSizeDp)
            }
            else -> font.widthMeasurer(primaryTextSizeDp)
        }
    var headlineFont = if (isHeadline) headlineFontFor(tiers.width) else null
    var fittedPrimary = primary
    if (primary != null) {
        var measurePrimary = primaryWidthDp(headlineFont)
        // On the narrower W4 cards, the type of W3 keeps digits that the wider one has no room for.
        if (tiers.width == WidthTier.W4 && headlineFont != null && primary is TemplateText) {
            val w3Font = headlineFontFor(WidthTier.W3)
            if (w3Font != headlineFont && measurePrimary(primary.value) > primaryMaxWidthDp) {
                headlineFont = w3Font
                measurePrimary = primaryWidthDp(w3Font)
            }
        }
        fittedPrimary = primary.fitTo(primaryMaxWidthDp, measurePrimary)
    }

    return ResolvedMatrixCard(
        tiers = tiers,
        padding = paddingDp.dp,
        slotSpacing = spacingDp.dp,
        stacked = stacked,
        leading = leading,
        leadingSize = leadingSizeDp.dp,
        compactHeader = compactHeader,
        primary = fittedPrimary,
        primaryTextSize = primaryTextSize,
        headlineFont = headlineFont,
        secondary = secondary,
        secondaryMaxWidth = secondaryMaxWidthDp?.dp,
        trailing = trailing,
        trailingSize = resolvedTrailingSizeDp.dp,
        hero = hero,
        heroHeight = heroHeightDp?.takeIf { hero != null }?.dp,
        graphLayout = graphLayout,
        actions = actions,
        footer = footer,
        headerHorizontalPadding = headerHorizontalPadding,
        headerRowMinHeight = headerRowMinHeightDp.dp,
        contentHeight = resolvedContentHeightDp?.dp,
        compactTrailingPill = compactTrailingPill,
        quickActions = quickActions,
        liveResize = content.liveResize,
        bottomPadding = verticalPaddingDp.dp,
        topPadding = topPaddingDp.dp,
        action = content.action,
    )
}

/** This component shortened to fit [maxWidthDp] in text whose width [widthDp] tells. */
private fun PrimaryComponent.fitTo(
    maxWidthDp: Float,
    widthDp: (text: String) -> Float,
): PrimaryComponent =
    when (this) {
        is TemplateText ->
            TemplateText(
                fitMetric(value, maxWidthDp, widthDp),
                isStruckThrough = isStruckThrough,
            )
    }

/**
 * This component without the parts a slot [heightDp] tall has no room for, if that is known, or
 * `null` when nothing of it fits.
 */
private fun HeroComponent.fitTo(
    heightDp: Float?,
    tiers: SizeTiers,
    graphLineHeight: Dp,
): HeroComponent? =
    if (this is Graph && heightDp != null) {
        GraphDefaults.fit(this, heightDp.dp, tiers, graphLineHeight)
    } else {
        this
    }

/** This component as the surface shows it: on the lock screen, sensitive text is replaced. */
private fun PrimaryComponent.shownOn(locked: Boolean): PrimaryComponent =
    when (this) {
        is TemplateText -> redactedIf(locked)
    }

/** This component as the surface shows it: on the lock screen, sensitive text is replaced. */
private fun SecondaryComponent.shownOn(locked: Boolean): SecondaryComponent =
    when (this) {
        is TemplateText -> redactedIf(locked)
    }

/** This component as the surface shows it: on the lock screen, sensitive text is replaced. */
private fun ActionComponent.shownOn(locked: Boolean): ActionComponent =
    when (this) {
        is TemplateText -> redactedIf(locked)
        is Badge -> this
        is IconButton -> redactedIf(locked)
    }

/** This component as the surface shows it: on the lock screen, sensitive text is replaced. */
private fun TrailingComponent.shownOn(locked: Boolean): TrailingComponent =
    when (this) {
        is IconButton -> redactedIf(locked)
    }

/** This component as the surface shows it: on the lock screen, sensitive text is replaced. */
private fun HeroComponent.shownOn(locked: Boolean): HeroComponent =
    when (this) {
        is Graph -> redactedIf(locked)
        is IconGrid -> redactedIf(locked)
        is ItemList -> redactedIf(locked)
    }

/** This label with its sensitive replacement and no icon, which could reveal the hidden text. */
private fun ChartLabel.redacted(): ChartLabel {
    val replacement = sensitiveReplacement ?: return this
    return ChartLabel(replacement)
}

/** This graph, with sensitive start and end captions replaced when [locked]. */
private fun Graph.redactedIf(locked: Boolean): Graph {
    if (!locked) return this
    val shownStart = startLabel?.redacted()
    val shownEnd = endLabel?.redacted()
    return if (shownStart === startLabel && shownEnd === endLabel) {
        this
    } else {
        Graph(
            values = values,
            labels = labels,
            goal = goal,
            emphasized = emphasized,
            dotted = dotted,
            startLabel = shownStart,
            endLabel = shownEnd,
        )
    }
}

/** This text, or its sensitive replacement (without strikethrough) when [locked]. */
private fun TemplateText.redactedIf(locked: Boolean): TemplateText {
    val replacement = sensitiveReplacement
    return if (locked && replacement != null) {
        TemplateText(replacement)
    } else {
        this
    }
}

/** This button, described by its sensitive replacement when [locked]. */
private fun IconButton.redactedIf(locked: Boolean): IconButton {
    val replacement = sensitiveReplacement
    return if (locked && replacement != null) {
        IconButton(icon, replacement, action, contained = contained)
    } else {
        this
    }
}

/** Quick actions, with sensitive button descriptions replaced when [locked]. */
private fun CardQuickActions.redactedIf(locked: Boolean): CardQuickActions {
    if (!locked) return this
    return when (this) {
        is CardQuickActions.AdaptiveRail -> {
            var redacted: MutableList<IconButton>? = null
            for (i in actions.indices) {
                val button = actions[i]
                val shown = button.redactedIf(locked = true)
                if (shown !== button) {
                    if (redacted == null) {
                        redacted = ArrayList(actions.size)
                        for (j in 0 until i) {
                            redacted.add(actions[j])
                        }
                    }
                    redacted.add(shown)
                } else {
                    redacted?.add(button)
                }
            }
            if (redacted != null) {
                CardQuickActions.AdaptiveRail(redacted, hideHeader = hideHeader)
            } else {
                this
            }
        }
    }
}

/** This grid, with every sensitive tile described by its replacement when [locked]. */
private fun IconGrid.redactedIf(locked: Boolean): IconGrid =
    if (
        locked &&
            tiles.indices.any { i ->
                tiles[i].sensitiveReplacement != null ||
                    tiles[i].subtitle?.sensitiveReplacement != null
            }
    ) {
        IconGrid(
            List(tiles.size) { i -> tiles[i].redacted() },
            columns,
            rows,
            showLabels,
            heroFirstTile,
        )
    } else {
        this
    }

/**
 * This tile, with its label and its subtitle replaced by their sensitive replacements,
 * [IconTile.isActive] reset to `false`, strikethrough stripped from [IconTile.subtitle], and only
 * Activity-launching actions ([GlanceAdaptiveAction.LaunchAction],
 * [GlanceAdaptiveAction.DeeplinkAction]) retained so sensitive device state is neither leaked nor
 * silently toggled in the background from the lock screen.
 */
private fun IconTile.redacted(): IconTile {
    val shownSubtitle = subtitle?.redactedIf(locked = true)
    if (sensitiveReplacement == null && shownSubtitle === subtitle) return this
    return IconTile(
        icon = icon,
        label = sensitiveReplacement ?: label,
        action =
            action.takeIf {
                it is GlanceAdaptiveAction.LaunchAction ||
                    it is GlanceAdaptiveAction.DeeplinkAction ||
                    it is GlanceAdaptiveAction.OpenAppAction
            },
        subtitle = shownSubtitle?.withoutStrikethrough(),
        isActive = false,
    )
}

/** This list, with every sensitive item field replaced when [locked]. */
private fun ItemList.redactedIf(locked: Boolean): ItemList {
    if (!locked) return this
    var redactedItems: MutableList<ListItem>? = null
    for (i in items.indices) {
        val item = items[i]
        val shown = item.redacted()
        if (shown !== item) {
            if (redactedItems == null) {
                redactedItems = ArrayList(items.size)
                for (j in 0 until i) {
                    redactedItems.add(items[j])
                }
            }
            redactedItems.add(shown)
        } else {
            redactedItems?.add(item)
        }
    }
    return if (redactedItems != null) {
        ItemList(
            items = redactedItems,
            isScrollable = isScrollable,
            showTertiaryText = showTertiaryText,
            layoutMode = layoutMode,
        )
    } else {
        this
    }
}

private fun TemplateText.withoutStrikethrough(): TemplateText =
    if (isStruckThrough) TemplateText(value, sensitiveReplacement = sensitiveReplacement) else this

private fun ListItem.redacted(): ListItem =
    when (this) {
        is ListItem.Compact -> {
            val shownTitle = title.redactedIf(locked = true)
            val shownSubtitle = subtitle?.redactedIf(locked = true)
            val shownTertiary = tertiaryText?.redactedIf(locked = true)
            if (
                shownTitle === title && shownSubtitle === subtitle && shownTertiary === tertiaryText
            ) {
                this
            } else {
                // Drop strikethrough across the redacted row so item-level strikethrough on an
                // unredacted sibling field (e.g. a non-sensitive time range) doesn't leak
                // declined/completed state.
                ListItem.Compact(
                    title = shownTitle.withoutStrikethrough(),
                    subtitle = shownSubtitle?.withoutStrikethrough(),
                    tertiaryText = shownTertiary?.withoutStrikethrough(),
                    tertiaryIcon = tertiaryIcon,
                    leadingIcon = leadingIcon,
                    trailingIcon = trailingIcon,
                    trailingChip = trailingChip,
                    action = action,
                    style = style,
                )
            }
        }
        is ListItem.Checkbox -> {
            val shownTitle = title.redactedIf(locked = true)
            // Reset isChecked and drop action when redacted so completion state isn't leaked and
            // tapping an obscured lock-screen checkbox cannot run its action (such as a broadcast
            // CallbackAction) while the box displays unchecked.
            if (shownTitle === title) {
                this
            } else {
                ListItem.Checkbox(shownTitle, isChecked = false, action = null)
            }
        }
        is ListItem.DetailCard -> {
            val shownTitle = title.redactedIf(locked = true)
            val shownBody = body?.redactedIf(locked = true)
            var redactedChecklist: MutableList<ListItem.DetailCard.ChecklistEntry>? = null
            for (i in checklistItems.indices) {
                val entry = checklistItems[i]
                val shownText = entry.text.redactedIf(locked = true)
                if (shownText !== entry.text) {
                    if (redactedChecklist == null) {
                        redactedChecklist = ArrayList(checklistItems.size)
                        for (j in 0 until i) {
                            redactedChecklist.add(checklistItems[j])
                        }
                    }
                    // Reset isChecked when redacted so completion state isn't leaked or left
                    // inconsistent with the non-struck replacement text.
                    redactedChecklist.add(
                        ListItem.DetailCard.ChecklistEntry(shownText, isChecked = false)
                    )
                } else {
                    redactedChecklist?.add(entry)
                }
            }
            if (shownTitle === title && shownBody === body && redactedChecklist == null) {
                this
            } else {
                ListItem.DetailCard(
                    title = shownTitle,
                    body = shownBody,
                    checklistItems = redactedChecklist ?: checklistItems,
                    action = action,
                    style = style,
                )
            }
        }
        is ListItem.Divider -> {
            val shownTitle = title.redactedIf(locked = true)
            if (shownTitle === title) this else ListItem.Divider(shownTitle)
        }
        // ListItem is not sealed, so new item types can be added without breaking callers; this
        // is only reachable if one is added without being handled here.
        else -> error("Unsupported ListItem type: ${this::class.java.name}")
    }

/** Conservative height of a line of text [sizeSp] large, in DP, scaled via [spToDp]. */
private fun lineHeightDp(sizeSp: Float, spToDp: (Float) -> Float): Float =
    spToDp(sizeSp) * LINE_HEIGHT_RATIO

/**
 * Height of a header, in DP, estimated from its slots: a stacked header runs them down, a compact
 * one is as tall as its tallest slot with the secondary text under the primary one, and a row is at
 * least [MatrixDefaults.HeaderRowMinHeight].
 */
private fun estimatedHeaderHeightDp(
    stacked: Boolean,
    compact: Boolean,
    headerRowMinHeightDp: Float,
    leadingSizeDp: Float,
    trailingSizeDp: Float,
    primaryTextSizeSp: Float,
    hasPrimary: Boolean,
    hasSecondary: Boolean,
    isHeadline: Boolean,
    spToDp: (Float) -> Float,
): Float {
    val primaryDp =
        when {
            hasPrimary -> lineHeightDp(primaryTextSizeSp, spToDp)
            // Stacked and compact renderers keep an unscaled primary-height placeholder when
            // primary is absent so secondary text does not jump into the headline slot.
            hasSecondary && (stacked || compact) -> primaryTextSizeSp
            else -> 0f
        }
    val secondaryDp =
        if (hasSecondary) lineHeightDp(MatrixDefaults.SecondaryTextSize.value, spToDp) else 0f
    return when {
        stacked -> {
            val leadingDp =
                if (leadingSizeDp > 0f) leadingSizeDp + MatrixDefaults.HeaderSpacing.value else 0f
            val spacingDp = if (hasSecondary) MatrixDefaults.HeaderSpacing.value else 0f
            if (isHeadline) {
                // What is under it fits itself to the height that is left, so this one has to count
                // everything.
                val primaryLineDp =
                    if (hasPrimary) primaryDp * PADDED_LINE_HEIGHT_RATIO / LINE_HEIGHT_RATIO
                    else primaryDp
                val secondaryLineDp = secondaryDp * PADDED_LINE_HEIGHT_RATIO / LINE_HEIGHT_RATIO
                leadingDp + primaryLineDp + secondaryLineDp + spacingDp
            } else {
                leadingDp + primaryDp + secondaryDp + spacingDp
            }
        }
        compact -> {
            val spacingDp =
                if (isHeadline && primaryDp > 0f && secondaryDp > 0f) {
                    MatrixDefaults.HeadlineSpacing.value
                } else {
                    0f
                }
            maxOf(leadingSizeDp, trailingSizeDp, primaryDp + spacingDp + secondaryDp)
        }
        else ->
            maxOf(
                headerRowMinHeightDp,
                leadingSizeDp,
                trailingSizeDp,
                primaryDp,
                secondaryDp,
            )
    }
}

/**
 * Height of the bottom row of [actions] on a card [widthDp] wide inside its padding, in DP, or `0`
 * when it has none. A text too long for the card takes up to [maxLines].
 */
private fun estimatedActionRowHeightDp(
    actions: List<ActionComponent?>,
    widthDp: Float,
    textSizeDp: Float,
    badgeTextSizeDp: Float,
    maxLines: Int,
): Float {
    var height = 0f
    for (i in actions.indices) {
        val action = actions[i] ?: continue
        height =
            maxOf(
                height,
                MatrixDefaults.ActionRowMinHeight.value,
                when (action) {
                    is IconButton -> MatrixDefaults.ActionRowHeight.value
                    is TemplateText -> {
                        val fitsOneLine = action.supportingWidthDp(textSizeDp) <= widthDp
                        val lines = if (fitsOneLine) 1 else maxLines
                        lines * textSizeDp * PADDED_LINE_HEIGHT_RATIO
                    }
                    is Badge -> badgeTextSizeDp * PADDED_LINE_HEIGHT_RATIO
                },
            )
    }
    return height
}

/** Width of this text as a supporting value, in DP. */
private fun TemplateText.supportingWidthDp(textSizeDp: Float): Float =
    estimateTextWidthDp(value, textSizeDp) * SUPPORTING_WIDTH_RATIO

/** These actions without the last ones that a row [widthDp] wide cannot hold beside the first. */
private fun List<ActionComponent?>.fitToWidth(
    widthDp: Float,
    textSizeDp: Float,
    badgeTextSizeDp: Float,
): List<ActionComponent?> {
    var usedDp = 0f
    var hasShown = false
    for (i in indices) {
        if (i > 0) usedDp += MIN_ACTION_SPACING_DP
        val action = this[i] ?: continue
        usedDp +=
            when (action) {
                is TemplateText -> action.supportingWidthDp(textSizeDp)
                is Badge -> action.widthDp(badgeTextSizeDp)
                is IconButton -> MatrixDefaults.ActionRowHeight.value
            }
        if (hasShown && usedDp > widthDp) return subList(0, i).dropLastWhile { it == null }
        hasShown = true
    }
    return this
}

/** Width of this badge: its label in the pill, and a dot for each color beside it. */
private fun Badge.widthDp(textSizeDp: Float): Float =
    estimateTextWidthDp(label, textSizeDp) * SUPPORTING_WIDTH_RATIO +
        2 * BadgeDefaults.HorizontalPadding.value +
        dotColors.size * BadgeDefaults.DotSlotWidth.value

/** Height of [footer] with the gap above it, in DP, on a card [widthDp] wide inside its padding. */
private fun estimatedFooterHeightDp(
    footer: TemplateText,
    widthDp: Float,
    spToDp: (Float) -> Float,
): Float {
    val textSizeDp = spToDp(MatrixDefaults.FooterTextSize.value)
    val fitsOneLine = estimateTextWidthDp(footer.value, textSizeDp) <= widthDp
    val lines = if (fitsOneLine) 1 else MatrixDefaults.FooterMaxLines
    return MatrixDefaults.FooterSpacing.value + lines * textSizeDp * PADDED_LINE_HEIGHT_RATIO
}

/** Width this component takes beside the primary slot, in DP. */
private fun SecondaryComponent.estimatedWidthDp(spToDp: (Float) -> Float): Float =
    when (this) {
        is TemplateText ->
            estimateTextWidthDp(value, spToDp(MatrixDefaults.SecondaryTextSize.value))
    }

/**
 * Lays [content] out for its placement on [surface]: the circle spans the container's shorter side.
 * On the lock screen, a sensitive value is replaced first.
 *
 * @param content The component to lay out.
 * @param surface The target surface, carrying the container size as
 *   [androidx.glance.adaptive.core.selection.GlanceSurface.dimensions].
 * @return The laid out bulb.
 */
internal fun resolve(
    content: MatrixBulbContent,
    surface: AppWidgetSurface,
): ResolvedMatrixBulb {
    // TODO(b/578041570): As for the card, keep both values for a runtime-redacting renderer.
    val locked = surface == AppWidgetSurface.MOBILE_LOCK_SCREEN
    val dimensions = surface.dimensions
    val containerDp =
        minOf(dimensions.widthDp, dimensions.heightDp)
            .toFloat()
            .coerceAtLeast(MIN_BULB_CONTAINER_DP)
    return ResolvedMatrixBulb(content.component.shownOn(locked), containerDp.dp)
}

/** This component as the surface shows it: on the lock screen, a sensitive value is replaced. */
private fun BulbComponent.shownOn(locked: Boolean): BulbComponent =
    when (this) {
        is ContainedRing -> {
            val replacement = sensitiveReplacement
            if (locked && replacement != null) {
                ContainedRing(progress, replacement, icon, action = action)
            } else {
                this
            }
        }
        is IconButton -> redactedIf(locked)
    }
