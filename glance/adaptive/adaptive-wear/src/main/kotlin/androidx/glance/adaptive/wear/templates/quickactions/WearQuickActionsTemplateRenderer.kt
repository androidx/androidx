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

package androidx.glance.adaptive.wear.templates.quickactions

import androidx.annotation.VisibleForTesting
import androidx.compose.remote.creation.compose.capture.RemoteImageVector
import androidx.compose.remote.creation.compose.capture.vectorResource
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteArrangement
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.RemoteRole
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.contentDescription
import androidx.compose.remote.creation.compose.modifier.fillMaxHeight
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.height
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.role
import androidx.compose.remote.creation.compose.modifier.semantics
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.modifier.width
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.text.RemoteTextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.IconButton
import androidx.glance.adaptive.core.slots.IconTile
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.quickactions.QuickActionsTemplate
import androidx.glance.adaptive.wear.action.isWearActionTappable
import androidx.glance.adaptive.wear.action.wearClickable
import androidx.glance.adaptive.wear.renderer.WearRemoteComposeTemplateRenderer
import androidx.glance.adaptive.wear.selection.WearWidgetSurface
import androidx.glance.adaptive.wear.templates.WearHeaderIconButton
import androidx.glance.adaptive.wear.templates.WearHeaderLeadingIcon
import androidx.glance.adaptive.wear.templates.withStrikethrough
import androidx.wear.compose.remote.material3.RemoteIcon
import androidx.wear.compose.remote.material3.RemoteMaterialTheme
import androidx.wear.compose.remote.material3.RemoteText

private val HeaderLeadingContainerSize = 22.dp
private val HeaderLeadingGlyphSize = 16.dp
private val HeaderElementSpacing = 6.dp
private val HeaderTrailingButtonSize = 24.dp
private val HeaderTrailingGlyphSize = 14.dp
private val LabelledTileHorizontalPadding = 6.dp
private val LabelledTileVerticalPadding = 4.dp
private val LabelledTileIconLabelGap = 2.dp

/**
 * RemoteCompose renderer for [QuickActionsTemplate] on Wear OS widget surfaces.
 *
 * Implements [WearRemoteComposeTemplateRenderer]: [renderRemoteCompose] returns the RemoteCompose
 * composable lambda for the [WearQuickActionsSlots] plan resolved by
 * [WearQuickActionsSizeSelector].
 */
internal object WearQuickActionsTemplateRenderer :
    WearRemoteComposeTemplateRenderer<QuickActionsTemplate, WearQuickActionsSlots> {

    override fun renderRemoteCompose(
        template: QuickActionsTemplate,
        archetype: WearQuickActionsSlots,
        surface: WearWidgetSurface,
    ): @RemoteComposable @Composable () -> Unit = { WearQuickActionsLayout(template, archetype) }
}

/**
 * Emits the Wear Material 3 RemoteCompose hierarchy for [template] according to [slots].
 *
 * Outer container background, corner clipping, and safe padding are owned by `WearWidgetContainer`.
 */
// TODO(b/595287309): Adopt edgeToEdge with 4.dp outer padding and concentric corner radii once
//  edgeToEdge support is wired through WearWidgetRenderOutput.
@RemoteComposable
@Composable
@VisibleForTesting
internal fun WearQuickActionsLayout(template: QuickActionsTemplate, slots: WearQuickActionsSlots) {
    RemoteMaterialTheme {
        RemoteColumn(
            modifier = RemoteModifier.fillMaxSize(),
            verticalArrangement = RemoteArrangement.Center,
            horizontalAlignment = RemoteAlignment.Start,
        ) {
            if (slots.showHeader && template.hasHeader) {
                WearQuickActionsHeader(template = template)
                RemoteBox(modifier = RemoteModifier.height(slots.headerSpacing.rdp))
            }

            RemoteColumn(
                modifier = RemoteModifier.fillMaxWidth().weight(1f.rf),
                verticalArrangement = RemoteArrangement.Center,
            ) {
                for (row in 0 until slots.rows) {
                    if (row > 0) {
                        RemoteBox(modifier = RemoteModifier.height(slots.tileSpacing.rdp))
                    }
                    RemoteRow(
                        modifier = RemoteModifier.fillMaxWidth().weight(1f.rf),
                        verticalAlignment = RemoteAlignment.CenterVertically,
                    ) {
                        for (col in 0 until slots.columns) {
                            if (col > 0) {
                                RemoteBox(modifier = RemoteModifier.width(slots.tileSpacing.rdp))
                            }
                            val tile = template.actions.getOrNull(row * slots.columns + col)
                            if (tile != null) {
                                WearQuickActionTile(
                                    tile = tile,
                                    slots = slots,
                                    modifier = RemoteModifier.weight(1f.rf).fillMaxHeight(),
                                )
                            } else {
                                RemoteBox(modifier = RemoteModifier.weight(1f.rf).fillMaxHeight())
                            }
                        }
                    }
                }
            }
        }
    }
}

@RemoteComposable
@Composable
private fun WearQuickActionsHeader(template: QuickActionsTemplate) {
    val colorScheme = RemoteMaterialTheme.colorScheme
    val typography = RemoteMaterialTheme.typography

    RemoteRow(
        modifier = RemoteModifier.fillMaxWidth(),
        verticalAlignment = RemoteAlignment.CenterVertically,
    ) {
        val leading = template.leading as? Icon
        if (leading != null) {
            WearHeaderLeadingIcon(
                icon = leading,
                containerSize = HeaderLeadingContainerSize,
                glyphSize = HeaderLeadingGlyphSize,
            )
            RemoteBox(modifier = RemoteModifier.width(HeaderElementSpacing.rdp))
        }

        val primary = template.primary as? TemplateText
        if (primary != null) {
            RemoteText(
                text = primary.value.rs,
                modifier = RemoteModifier.weight(1f.rf),
                color = colorScheme.onSurface,
                style = typography.titleSmall.withStrikethrough(primary.isStruckThrough),
                maxLines = 1,
                overflow = RemoteTextOverflow.Ellipsis,
            )
        }

        val trailing = template.trailing as? IconButton
        if (trailing != null) {
            RemoteBox(modifier = RemoteModifier.width(HeaderElementSpacing.rdp))
            WearHeaderIconButton(
                button = trailing,
                size = HeaderTrailingButtonSize,
                glyphSize = HeaderTrailingGlyphSize,
            )
        }
    }
}

@RemoteComposable
@Composable
private fun WearQuickActionTile(
    tile: IconTile,
    slots: WearQuickActionsSlots,
    modifier: RemoteModifier = RemoteModifier,
) {
    val colorScheme = RemoteMaterialTheme.colorScheme
    val typography = RemoteMaterialTheme.typography
    val shape = RemoteRoundedCornerShape(slots.tileCornerRadius.rdp)
    val tappable = isWearActionTappable(tile.action)
    val accessibilityLabel = tile.subtitle?.let { "${tile.label}, ${it.value}" } ?: tile.label

    RemoteBox(
        modifier =
            modifier
                .clip(shape)
                .background(colorScheme.surfaceContainerHigh)
                .wearClickable(tile.action)
                .semantics(mergeDescendants = true) {
                    contentDescription = accessibilityLabel.rs
                    if (tappable) {
                        role = RemoteRole.Button
                    }
                },
        contentAlignment = RemoteAlignment.Center,
    ) {
        if (slots.showLabels) {
            RemoteColumn(
                modifier =
                    RemoteModifier.padding(
                        horizontal = LabelledTileHorizontalPadding.rdp,
                        vertical = LabelledTileVerticalPadding.rdp,
                    ),
                horizontalAlignment = RemoteAlignment.CenterHorizontally,
                verticalArrangement = RemoteArrangement.Center,
            ) {
                RemoteIcon(
                    imageVector = RemoteImageVector.vectorResource(tile.icon),
                    contentDescription = null,
                    modifier = RemoteModifier.size(slots.iconSize.rdp),
                    tint = colorScheme.primary,
                )
                RemoteBox(modifier = RemoteModifier.height(LabelledTileIconLabelGap.rdp))
                RemoteText(
                    text = tile.label.rs,
                    color = colorScheme.onSurface,
                    style = typography.labelSmall,
                    maxLines = 1,
                    overflow = RemoteTextOverflow.Ellipsis,
                )
            }
        } else {
            RemoteIcon(
                imageVector = RemoteImageVector.vectorResource(tile.icon),
                contentDescription = null,
                modifier = RemoteModifier.size(slots.iconSize.rdp),
                tint = colorScheme.primary,
            )
        }
    }
}
