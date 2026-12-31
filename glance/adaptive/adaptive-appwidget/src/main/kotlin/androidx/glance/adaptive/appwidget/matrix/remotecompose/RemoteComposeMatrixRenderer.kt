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

package androidx.glance.adaptive.appwidget.matrix.remotecompose

import android.annotation.SuppressLint
import android.os.Build
import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteArrangement
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.fillMaxHeight
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.height
import androidx.compose.remote.creation.compose.modifier.heightIn
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.width
import androidx.compose.remote.creation.compose.modifier.widthIn
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.state.RemoteBoolean
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteConfiguration
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.text.RemoteFontWeight
import androidx.compose.remote.creation.compose.text.RemoteTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.appwidget.components.RemoteComposeActions
import androidx.glance.adaptive.appwidget.components.RemoteComposeFonts
import androidx.glance.adaptive.appwidget.components.RemoteComposePalette
import androidx.glance.adaptive.appwidget.components.RemoteComposeTierBreakpoints
import androidx.glance.adaptive.appwidget.components.SlotText
import androidx.glance.adaptive.appwidget.components.WideEmphasizedFont
import androidx.glance.adaptive.appwidget.components.actionrail.ActionRailDefaults
import androidx.glance.adaptive.appwidget.components.actionrail.TrailingActionRail
import androidx.glance.adaptive.appwidget.components.badge.Content
import androidx.glance.adaptive.appwidget.components.collapseHeightWhenNot
import androidx.glance.adaptive.appwidget.components.collapseWhenNot
import androidx.glance.adaptive.appwidget.components.graph.Content
import androidx.glance.adaptive.appwidget.components.icon.Content
import androidx.glance.adaptive.appwidget.components.iconbutton.CompactHeaderPillContent
import androidx.glance.adaptive.appwidget.components.iconbutton.Content
import androidx.glance.adaptive.appwidget.components.iconbutton.IconButtonDefaults
import androidx.glance.adaptive.appwidget.components.icongrid.Content
import androidx.glance.adaptive.appwidget.components.list.Content
import androidx.glance.adaptive.appwidget.components.remoteTextDecoration
import androidx.glance.adaptive.appwidget.components.ring.Content
import androidx.glance.adaptive.appwidget.components.spToDp
import androidx.glance.adaptive.appwidget.components.text.SupportingContent
import androidx.glance.adaptive.appwidget.matrix.CardQuickActions
import androidx.glance.adaptive.appwidget.matrix.MatrixBulbContent
import androidx.glance.adaptive.appwidget.matrix.MatrixCardContent
import androidx.glance.adaptive.appwidget.matrix.MatrixContent
import androidx.glance.adaptive.appwidget.matrix.MatrixDefaults
import androidx.glance.adaptive.appwidget.matrix.ResolvedMatrixBulb
import androidx.glance.adaptive.appwidget.matrix.ResolvedMatrixCard
import androidx.glance.adaptive.appwidget.matrix.resolve
import androidx.glance.adaptive.appwidget.renderer.AppWidgetRenderResult
import androidx.glance.adaptive.appwidget.renderer.RemoteComposeTemplateRenderer
import androidx.glance.adaptive.appwidget.selection.AppWidgetSurface
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.renderer.ArchetypeRenderer
import androidx.glance.adaptive.core.selection.SizeTiers
import androidx.glance.adaptive.core.slots.ActionComponent
import androidx.glance.adaptive.core.slots.Badge
import androidx.glance.adaptive.core.slots.BulbComponent
import androidx.glance.adaptive.core.slots.ContainedRing
import androidx.glance.adaptive.core.slots.Graph
import androidx.glance.adaptive.core.slots.HeroComponent
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.IconButton
import androidx.glance.adaptive.core.slots.IconGrid
import androidx.glance.adaptive.core.slots.ItemList
import androidx.glance.adaptive.core.slots.LeadingComponent
import androidx.glance.adaptive.core.slots.PrimaryComponent
import androidx.glance.adaptive.core.slots.Ring
import androidx.glance.adaptive.core.slots.SecondaryComponent
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.slots.TrailingComponent
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate

/** Header-to-body gap restored when live resize collapses a 48dp compact trailing pill. */
private const val COLLAPSED_PILL_HEADER_GAP_DP = 4f

/**
 * Fallback widget corner radius in DP when `android.R.dimen.system_app_widget_background_radius` is
 * unavailable (below API 31) or not positive.
 */
private const val DEFAULT_WIDGET_CORNER_RADIUS_DP = 24f

/**
 * Direct RemoteCompose renderer for the Information Matrix, shared by every template.
 *
 * A template's selector maps its data onto a [MatrixContent]; this renderer lays it out for the
 * container (see [resolve]) and emits `@RemoteComposable` content using the public
 * `remote-creation-compose` API for Android 17+ (`API 37`), so a new template needs no
 * RemoteCompose layout code of its own. The template payload itself is not read: everything to draw
 * is in the matrix.
 *
 * Taps run the [GlanceAdaptiveAction]s the matrix carries. A [GlanceAdaptiveAction.CallbackAction]
 * hands its callback the name and instance ID of the widget it was tapped on, which a renderer is
 * not given, so this renderer draws a callback as inert; register the renderer of [forWidget] to
 * deliver them with the widget's name (`widgetId` remains `null` until the renderer is given the
 * target instance).
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public object RemoteComposeMatrixRenderer :
    RemoteComposeTemplateRenderer<GlanceAdaptiveTemplate, AppWidgetSurface, MatrixContent> {

    override fun renderRemoteCompose(
        template: GlanceAdaptiveTemplate,
        archetype: MatrixContent,
        surface: AppWidgetSurface,
    ): @RemoteComposable @Composable () -> Unit =
        renderMatrix(archetype, surface, RemoteComposeActions(widgetName = null))

    /**
     * A renderer that draws as this one does, and delivers [GlanceAdaptiveAction.CallbackAction]
     * taps to [widgetName].
     *
     * @param widgetName Developer widget identifier matching
     *   [androidx.glance.adaptive.appwidget.GlanceAdaptiveWidgetReceiver.widgetName], which the
     *   renderer is registered for.
     * @return The renderer to register for [widgetName].
     */
    // TODO(b/580007927): Drop once a renderer is given the widget name and widgetId it renders
    //  for, so the default registration can deliver callbacks with their instance ID too.
    public fun forWidget(
        widgetName: String
    ): ArchetypeRenderer<
        GlanceAdaptiveTemplate,
        AppWidgetSurface,
        MatrixContent,
        AppWidgetRenderResult,
    > = RemoteComposeTemplateRenderer { _, archetype, surface ->
        renderMatrix(archetype, surface, RemoteComposeActions(widgetName))
    }
}

/** Lays [content] out for [surface] and draws it, running taps through [taps]. */
private fun renderMatrix(
    content: MatrixContent,
    surface: AppWidgetSurface,
    taps: RemoteComposeActions,
): @RemoteComposable @Composable () -> Unit {
    when (content) {
        is MatrixCardContent -> {
            return {
                val resources = LocalResources.current
                val fontScale = resources.configuration.fontScale
                val card =
                    resolve(
                        content,
                        surface,
                        fontScale,
                        resources.displayMetrics::spToDp,
                        headlineFontFor = { WideEmphasizedFont.forRemoteCompose() },
                    )
                MatrixCard(taps, card)
            }
        }
        is MatrixBulbContent -> {
            val bulb = resolve(content, surface)
            return { MatrixBulb(taps, bulb) }
        }
    }
}

/**
 * The main card: header, hero, action and footer slots, top to bottom.
 *
 * The slots are distributed vertically by what is present:
 * - **Hero present**: it takes the layout weight and absorbs all the slack, so it grows with the
 *   container while the header and the action row keep their intrinsic heights.
 * - **Hero absent, actions present**: a weighted spacer takes the slack instead, pinning the action
 *   row to the bottom edge and the header to the top.
 * - **Header only**: the card centers it.
 *
 * A header with every slot empty is hidden, so a hero below it takes its room, as a card that is a
 * single button needs.
 */
@RemoteComposable
@Composable
private fun MatrixCard(taps: RemoteComposeActions, card: ResolvedMatrixCard) {
    val cornerRadius = resolveCardCornerRadius()
    val hasHeader =
        card.leading != null ||
            card.primary != null ||
            card.secondary != null ||
            card.trailing != null
    val rail = card.quickActions as? CardQuickActions.AdaptiveRail
    val showActionRail =
        if (rail != null) {
            RemoteConfiguration.windowWidth.isGreaterThanOrEqualTo(
                RemoteComposeTierBreakpoints.W3_MIN_WIDTH_DP.rdp
            ) and
                RemoteConfiguration.windowHeight.isGreaterThanOrEqualTo(
                    RemoteComposeTierBreakpoints.H3_MIN_HEIGHT_DP.rdp
                )
        } else {
            null
        }
    val collapseHeaderInH1 = card.liveResize?.collapseHeaderInCompactHeight == true
    val hideHeaderWhenRailVisible = rail?.hideHeader == true
    val collapseTrailingThreshold = card.liveResize?.collapseHeaderTrailingBelowWidthDp
    val headerIsTrailingOnly =
        card.leading == null &&
            card.primary == null &&
            card.secondary == null &&
            card.trailing != null
    var showHeader: RemoteBoolean? = null
    if (hasHeader) {
        if (collapseHeaderInH1) {
            val notH1 =
                RemoteConfiguration.windowHeight.isGreaterThanOrEqualTo(
                    RemoteComposeTierBreakpoints.H2_MIN_HEIGHT_DP.rdp
                )
            showHeader = showHeader?.let { it and notH1 } ?: notH1
        }
        if (hideHeaderWhenRailVisible) {
            val noRail = !showActionRail!!
            showHeader = showHeader?.let { it and noRail } ?: noRail
        }
        if (headerIsTrailingOnly && collapseTrailingThreshold != null) {
            val wideEnough =
                RemoteConfiguration.windowWidth.isGreaterThanOrEqualTo(
                    collapseTrailingThreshold.rdp
                )
            showHeader = showHeader?.let { it and wideEnough } ?: wideEnough
        }
    }
    val showTrailingForPadding =
        if (card.topPadding != card.bottomPadding && collapseTrailingThreshold != null) {
            RemoteConfiguration.windowWidth.isGreaterThanOrEqualTo(collapseTrailingThreshold.rdp)
        } else {
            null
        }
    val topPaddingDeltaDp = (card.bottomPadding.value - card.topPadding.value).coerceAtLeast(0f)
    val restoreFullTopPadding: RemoteBoolean? =
        if (topPaddingDeltaDp > 0f && (showHeader != null || showTrailingForPadding != null)) {
            val pillVisible =
                when {
                    showHeader != null && showTrailingForPadding != null ->
                        showHeader and showTrailingForPadding
                    showHeader != null -> showHeader
                    else -> showTrailingForPadding!!
                }
            !pillVisible
        } else {
            null
        }
    val cardSurfaceModifier =
        RemoteModifier.fillMaxSize()
            .clip(RemoteRoundedCornerShape(cornerRadius.rdp))
            .background(RemoteComposePalette.widgetBackground)
            .run { with(taps) { widgetClickable(card.action) } }
            .padding(
                start = card.padding.rdp,
                top = card.topPadding.rdp,
                end = card.padding.rdp,
                bottom = card.bottomPadding.rdp,
            )

    // Wrap in a container so widgetBackground's ColorTheme is emitted inside a LayoutComponent
    // rather than directly under RootLayoutComponent, where RemoteCompose players skip dirty
    // ColorThemes on light-mode cold start.
    RemoteBox(modifier = RemoteModifier.fillMaxSize()) {
        RemoteColumn(
            modifier = cardSurfaceModifier,
            verticalArrangement = RemoteArrangement.Center,
            horizontalAlignment = RemoteAlignment.CenterHorizontally,
        ) {
            if (restoreFullTopPadding != null) {
                // Restore full card top padding when live resize collapses the header or compact
                // trailing pill that compensated for the reduced top inset.
                RemoteBox(
                    modifier =
                        RemoteModifier.fillMaxWidth().collapseHeightWhenNot(restoreFullTopPadding)
                ) {
                    RemoteBox(modifier = RemoteModifier.height(topPaddingDeltaDp.rdp))
                }
            }
            if (hasHeader) {
                val restoreCollapsedPillGap =
                    card.compactTrailingPill &&
                        card.slotSpacing.value <= 0f &&
                        showTrailingForPadding != null &&
                        (card.hero != null || rail != null)
                if (showHeader != null) {
                    RemoteColumn(
                        modifier = RemoteModifier.fillMaxWidth().collapseHeightWhenNot(showHeader),
                        horizontalAlignment = RemoteAlignment.CenterHorizontally,
                    ) {
                        Header(taps, card)
                        if (card.hero != null || rail != null) {
                            if (card.slotSpacing.value > 0f) {
                                RemoteBox(modifier = RemoteModifier.height(card.slotSpacing.rdp))
                            } else if (restoreCollapsedPillGap) {
                                // Restore header-to-body gap when horizontal live resize collapses
                                // the 48dp compact pill and removes its 8dp bottom touch inset.
                                RemoteBox(
                                    modifier =
                                        RemoteModifier.fillMaxWidth()
                                            .collapseHeightWhenNot(!showTrailingForPadding!!)
                                ) {
                                    RemoteBox(
                                        modifier =
                                            RemoteModifier.height(COLLAPSED_PILL_HEADER_GAP_DP.rdp)
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Header(taps, card)
                    if (restoreCollapsedPillGap) {
                        RemoteBox(
                            modifier =
                                RemoteModifier.fillMaxWidth()
                                    .collapseHeightWhenNot(!showTrailingForPadding!!)
                        ) {
                            RemoteBox(
                                modifier = RemoteModifier.height(COLLAPSED_PILL_HEADER_GAP_DP.rdp)
                            )
                        }
                    }
                }
            }

            val hero = card.hero
            val hasActions = card.actions.isNotEmpty()
            val topSlotGap = if (hasHeader && showHeader == null) card.slotSpacing.rdp else 0.rdp
            if (rail == null) {
                if (hero != null) {
                    // The gaps either side of the hero are its padding, so it still absorbs all the
                    // slack. When showHeader != null, the header wrapper owns its own bottom gap so
                    // both collapse cleanly together.
                    RemoteBox(
                        modifier =
                            RemoteModifier.weight(1f.rf)
                                .fillMaxWidth()
                                .padding(
                                    top = topSlotGap,
                                    bottom = if (hasActions) card.slotSpacing.rdp else 0.rdp,
                                ),
                        contentAlignment = RemoteAlignment.Center,
                    ) {
                        hero.Content(taps, card)
                    }
                } else if (hasActions) {
                    RemoteBox(modifier = RemoteModifier.weight(1f.rf).fillMaxWidth())
                }

                if (hasActions) {
                    ActionRow(taps, card)
                }
                card.footer?.let { Footer(it) }
            } else {
                // Place the action rail beside the body under the full-width header so header slots
                // keep the full card width while the rail and body stay aligned at the top edge.
                RemoteRow(
                    modifier =
                        RemoteModifier.weight(1f.rf).fillMaxWidth().padding(top = topSlotGap),
                    verticalAlignment = RemoteAlignment.Top,
                ) {
                    RemoteColumn(
                        modifier = RemoteModifier.weight(1f.rf).fillMaxHeight(),
                        verticalArrangement = RemoteArrangement.Center,
                        horizontalAlignment = RemoteAlignment.CenterHorizontally,
                    ) {
                        if (hero != null) {
                            RemoteBox(
                                modifier =
                                    RemoteModifier.weight(1f.rf)
                                        .fillMaxWidth()
                                        .padding(
                                            bottom = if (hasActions) card.slotSpacing.rdp else 0.rdp
                                        ),
                                contentAlignment = RemoteAlignment.Center,
                            ) {
                                hero.Content(taps, card)
                            }
                        } else if (hasActions) {
                            RemoteBox(modifier = RemoteModifier.weight(1f.rf).fillMaxWidth())
                        }
                        if (hasActions) {
                            ActionRow(taps, card)
                        }
                    }
                    // Wrap the collapsing rail row in a sibling box so its showActionRail
                    // expressions emit after the body column instead of hoisting into the parent
                    // RemoteRow before it.
                    RemoteBox(modifier = RemoteModifier.fillMaxHeight()) {
                        RemoteRow(
                            modifier =
                                RemoteModifier.fillMaxHeight().collapseWhenNot(showActionRail!!),
                            verticalAlignment = RemoteAlignment.Top,
                        ) {
                            RemoteBox(
                                modifier = RemoteModifier.width(ActionRailDefaults.Spacing.rdp)
                            )
                            TrailingActionRail(rail.actions, taps)
                        }
                    }
                }
            }
        }
    }
}

/**
 * The header slots: stacked vertically at W1, laid out as a compact label when [card] sizes its own
 * leading component, or arranged in a headline row.
 */
@RemoteComposable
@Composable
private fun Header(taps: RemoteComposeActions, card: ResolvedMatrixCard) {
    when {
        card.stacked -> StackedHeader(card)
        card.compactHeader -> CompactRowHeader(taps, card)
        else -> RowHeader(taps, card)
    }
}

@RemoteComposable
@Composable
private fun StackedHeader(card: ResolvedMatrixCard) {
    RemoteColumn(
        modifier = RemoteModifier.fillMaxWidth(),
        horizontalAlignment = RemoteAlignment.CenterHorizontally,
    ) {
        card.leading?.let { leading ->
            leading.Content(card.leadingSize)
            if (card.primary != null || card.secondary != null) {
                RemoteBox(modifier = RemoteModifier.height(MatrixDefaults.HeaderSpacing.rdp))
            }
        }
        val primary = card.primary
        if (primary != null) {
            primary.PrimaryContent(
                fontSize = card.primaryTextSize,
                fontWeight = RemoteComposeFonts.Bold,
                color = RemoteComposePalette.primary,
                font = card.headlineFont,
            )
        } else if (card.secondary != null) {
            // Keep the primary slot's vertical place when absent so the secondary does not jump
            // into the headline position.
            RemoteBox(modifier = RemoteModifier.height(card.primaryTextSize.value.rdp))
        }
        card.secondary?.let { secondary ->
            RemoteBox(modifier = RemoteModifier.height(MatrixDefaults.HeaderSpacing.rdp))
            secondary.SecondaryContent(
                maxWidth = null,
                color = card.unitLabelColor(),
            )
        }
    }
}

/** Color of the secondary text beside or under the primary one: neutral next to a headline. */
@Composable
@ReadOnlyComposable
private fun ResolvedMatrixCard.unitLabelColor(): RemoteColor =
    if (headlineFont != null) RemoteComposePalette.onSurfaceVariant
    else RemoteComposePalette.primary

@RemoteComposable
@Composable
private fun CompactRowHeader(taps: RemoteComposeActions, card: ResolvedMatrixCard) {
    val rowModifier =
        if (card.headerHorizontalPadding.value > 0f) {
            RemoteModifier.fillMaxWidth().padding(horizontal = card.headerHorizontalPadding.rdp)
        } else {
            RemoteModifier.fillMaxWidth()
        }
    val isHeadline = card.headlineFont != null
    RemoteRow(
        modifier = rowModifier,
        verticalAlignment = RemoteAlignment.CenterVertically,
    ) {
        card.leading?.let { leading ->
            leading.Content(card.leadingSize)
            RemoteBox(modifier = RemoteModifier.width(MatrixDefaults.HeaderSpacing.rdp))
        }
        RemoteColumn(
            modifier = RemoteModifier.weight(1f.rf),
            horizontalAlignment = RemoteAlignment.Start,
        ) {
            val primary = card.primary
            if (primary != null) {
                primary.PrimaryContent(
                    fontSize = card.primaryTextSize,
                    fontWeight =
                        if (isHeadline) RemoteComposeFonts.Bold else RemoteComposeFonts.SemiBold,
                    color =
                        if (isHeadline) {
                            RemoteComposePalette.primary
                        } else {
                            RemoteComposePalette.onPrimaryContainer
                        },
                    font = card.headlineFont,
                )
            } else if (card.secondary != null) {
                RemoteBox(modifier = RemoteModifier.height(card.primaryTextSize.value.rdp))
            }
            card.secondary?.let { secondary ->
                if (isHeadline) {
                    RemoteBox(modifier = RemoteModifier.height(MatrixDefaults.HeadlineSpacing.rdp))
                }
                secondary.SecondaryContent(
                    maxWidth = card.secondaryMaxWidth,
                    color =
                        if (isHeadline) {
                            card.unitLabelColor()
                        } else {
                            RemoteComposePalette.onSecondaryContainer
                        },
                )
            }
        }
        card.trailing?.let { trailing -> HeaderTrailingSlot(taps, card, trailing) }
    }
}

@RemoteComposable
@Composable
private fun RowHeader(taps: RemoteComposeActions, card: ResolvedMatrixCard) {
    val rowModifier =
        if (card.headerHorizontalPadding.value > 0f) {
            RemoteModifier.fillMaxWidth()
                .heightIn(min = card.headerRowMinHeight.rdp)
                .padding(horizontal = card.headerHorizontalPadding.rdp)
        } else {
            RemoteModifier.fillMaxWidth().heightIn(min = card.headerRowMinHeight.rdp)
        }
    RemoteRow(
        modifier = rowModifier,
        verticalAlignment = RemoteAlignment.CenterVertically,
    ) {
        card.leading?.let { leading ->
            leading.Content(card.leadingSize)
            RemoteBox(modifier = RemoteModifier.width(MatrixDefaults.HeaderSpacing.rdp))
        }
        RemoteBox(
            modifier = RemoteModifier.weight(1f.rf),
            contentAlignment = RemoteAlignment.CenterStart,
        ) {
            card.primary?.PrimaryContent(
                fontSize = card.primaryTextSize,
                fontWeight = RemoteComposeFonts.Bold,
                color = RemoteComposePalette.primary,
                font = card.headlineFont,
            )
        }
        card.secondary?.let { secondary ->
            RemoteBox(modifier = RemoteModifier.width(MatrixDefaults.HeaderSpacing.rdp))
            secondary.SecondaryContent(
                maxWidth = card.secondaryMaxWidth,
                color = card.unitLabelColor(),
            )
        }
        card.trailing?.let { trailing -> HeaderTrailingSlot(taps, card, trailing) }
    }
}

@RemoteComposable
@Composable
private fun HeaderTrailingSlot(
    taps: RemoteComposeActions,
    card: ResolvedMatrixCard,
    trailing: TrailingComponent,
) {
    val minWidthDp = card.liveResize?.collapseHeaderTrailingBelowWidthDp
    if (minWidthDp != null) {
        val showTrailing = RemoteConfiguration.windowWidth.isGreaterThanOrEqualTo(minWidthDp.rdp)
        RemoteRow(
            modifier = RemoteModifier.collapseWhenNot(showTrailing),
            verticalAlignment = RemoteAlignment.CenterVertically,
        ) {
            RemoteBox(modifier = RemoteModifier.width(MatrixDefaults.HeaderSpacing.rdp))
            trailing.Content(taps, card.trailingSize, card.tiers, card.compactTrailingPill)
        }
    } else {
        RemoteBox(modifier = RemoteModifier.width(MatrixDefaults.HeaderSpacing.rdp))
        trailing.Content(taps, card.trailingSize, card.tiers, card.compactTrailingPill)
    }
}

/**
 * Supporting positions along the bottom of the card: a single position centers or starts (see
 * [ResolvedMatrixCard.centersActions]), while two or more spread to the edges separated by weighted
 * spacers so absent positions keep their place. At least as tall as the design's row, and free to
 * grow with the font scale.
 */
@RemoteComposable
@Composable
private fun ActionRow(taps: RemoteComposeActions, card: ResolvedMatrixCard) {
    val actions = card.actions
    RemoteRow(
        modifier =
            RemoteModifier.fillMaxWidth().heightIn(min = MatrixDefaults.ActionRowMinHeight.rdp),
        horizontalArrangement =
            if (card.centersActions) RemoteArrangement.Center else RemoteArrangement.Start,
        verticalAlignment = RemoteAlignment.CenterVertically,
    ) {
        for (index in actions.indices) {
            if (index > 0) {
                RemoteBox(modifier = RemoteModifier.weight(1f.rf))
            }
            actions[index]?.Content(
                taps,
                narrow = card.stacked,
                fillsRow = card.stacked && card.centersActions,
            )
        }
    }
}

/** The footer: a sentence about the content above, on two lines at most. */
@RemoteComposable
@Composable
private fun Footer(footer: TemplateText) {
    RemoteBox(modifier = RemoteModifier.height(MatrixDefaults.FooterSpacing.rdp))
    SlotText(
        text = footer.value,
        fontSize = MatrixDefaults.FooterTextSize,
        fontWeight = RemoteComposeFonts.Medium,
        color = RemoteComposePalette.onSurfaceVariant,
        modifier = RemoteModifier.fillMaxWidth(),
        maxLines = MatrixDefaults.FooterMaxLines,
        textDecoration = footer.remoteTextDecoration(),
    )
}

/** The bulb: its component, centered, with no card. */
@RemoteComposable
@Composable
private fun MatrixBulb(taps: RemoteComposeActions, bulb: ResolvedMatrixBulb) {
    RemoteBox(
        modifier = RemoteModifier.fillMaxSize(),
        contentAlignment = RemoteAlignment.Center,
    ) {
        bulb.component.Content(taps, bulb.containerSize)
    }
}

/**
 * Resolves the card's corner radius from the platform's
 * `@android:dimen/system_app_widget_background_radius` (or `24.dp` fallback).
 */
@SuppressLint("InlinedApi")
@Composable
private fun resolveCardCornerRadius(): Dp {
    val resources = LocalResources.current
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val px = resources.getDimension(android.R.dimen.system_app_widget_background_radius)
        if (px > 0f) (px / resources.displayMetrics.density).dp
        else DEFAULT_WIDGET_CORNER_RADIUS_DP.dp
    } else {
        DEFAULT_WIDGET_CORNER_RADIUS_DP.dp
    }
}

/*
 * One dispatch per slot contract. The contracts are sealed, so adding a component to one fails to
 * compile here until the component can be drawn with RemoteCompose.
 */

@RemoteComposable
@Composable
private fun LeadingComponent.Content(size: Dp) {
    when (this) {
        is Ring -> Content(size)
        is Icon -> Content(size)
    }
}

@RemoteComposable
@Composable
private fun PrimaryComponent.PrimaryContent(
    fontSize: TextUnit,
    fontWeight: RemoteFontWeight,
    color: RemoteColor,
    font: WideEmphasizedFont? = null,
) {
    when (this) {
        is TemplateText ->
            SlotText(
                text = value,
                fontSize = fontSize,
                fontWeight = if (font != null) RemoteComposeFonts.Black else fontWeight,
                color = color,
                textDecoration = remoteTextDecoration(),
                style = font?.remoteTextStyle() ?: RemoteTextStyle.Default,
            )
    }
}

@RemoteComposable
@Composable
private fun SecondaryComponent.SecondaryContent(
    maxWidth: Dp?,
    color: RemoteColor,
) {
    when (this) {
        is TemplateText -> {
            val modifier =
                if (maxWidth != null) {
                    RemoteModifier.widthIn(max = maxWidth.rdp)
                } else {
                    RemoteModifier
                }
            SlotText(
                text = value,
                fontSize = MatrixDefaults.SecondaryTextSize,
                fontWeight = RemoteComposeFonts.Medium,
                color = color,
                modifier = modifier,
                textDecoration = remoteTextDecoration(),
            )
        }
    }
}

@RemoteComposable
@Composable
private fun TrailingComponent.Content(
    taps: RemoteComposeActions,
    size: Dp,
    tiers: SizeTiers,
    compactTrailingPill: Boolean = false,
) {
    when (this) {
        is IconButton ->
            when {
                compactTrailingPill && contained ->
                    CompactHeaderPillContent(
                        taps = taps,
                        width = MatrixDefaults.CompactTrailingPillWidth,
                        visualHeight = MatrixDefaults.CompactTrailingPillVisualHeight,
                        touchHeight = MatrixDefaults.CompactTrailingPillTouchHeight,
                        glyphSize = MatrixDefaults.CompactTrailingPillGlyphSize,
                    )
                contained ->
                    Content(
                        taps = taps,
                        diameter = size,
                        glyphSize = size * IconButtonDefaults.TrailingGlyphRatio,
                        width = size + MatrixDefaults.TrailingExtraWidth,
                    )
                else ->
                    Content(
                        taps = taps,
                        diameter = size,
                        glyphSize = MatrixDefaults.uncontainedTrailingGlyphSize(tiers),
                        width = MatrixDefaults.uncontainedTrailingWidth(tiers),
                    )
            }
    }
}

@RemoteComposable
@Composable
private fun HeroComponent.Content(taps: RemoteComposeActions, card: ResolvedMatrixCard) {
    when (this) {
        is Graph -> Content(card.graphLayout)
        is IconGrid -> Content(taps, card.heroHeight)
        is ItemList -> Content(taps, card.tiers)
    }
}

@RemoteComposable
@Composable
private fun ActionComponent.Content(
    taps: RemoteComposeActions,
    narrow: Boolean,
    fillsRow: Boolean,
) {
    when (this) {
        is TemplateText -> SupportingContent(narrow, fillsRow)
        is Badge -> Content()
        is IconButton ->
            Content(
                taps = taps,
                diameter = IconButtonDefaults.ActionSize,
                glyphSize = IconButtonDefaults.ActionGlyphSize,
            )
    }
}

@RemoteComposable
@Composable
private fun BulbComponent.Content(taps: RemoteComposeActions, containerSize: Dp) {
    when (this) {
        is ContainedRing -> Content(containerSize, taps)
        is IconButton ->
            Content(
                taps = taps,
                diameter = containerSize,
                glyphSize = IconButtonDefaults.bulbGlyphSize(containerSize),
            )
    }
}
