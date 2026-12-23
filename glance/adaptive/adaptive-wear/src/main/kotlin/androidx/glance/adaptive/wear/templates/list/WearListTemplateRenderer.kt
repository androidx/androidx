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

package androidx.glance.adaptive.wear.templates.list

import android.annotation.SuppressLint
import androidx.annotation.VisibleForTesting
import androidx.compose.remote.creation.compose.capture.RemoteImageVector
import androidx.compose.remote.creation.compose.capture.vectorResource
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteArrangement
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteCanvas
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteCornerRadius
import androidx.compose.remote.creation.compose.layout.RemoteOffset
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.RemoteRole
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.border
import androidx.compose.remote.creation.compose.modifier.clearAndSetSemantics
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.height
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.role
import androidx.compose.remote.creation.compose.modifier.semantics
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.modifier.stateDescription
import androidx.compose.remote.creation.compose.modifier.text
import androidx.compose.remote.creation.compose.modifier.width
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemotePaint
import androidx.compose.remote.creation.compose.state.RemotePaintingStyle
import androidx.compose.remote.creation.compose.state.RemoteStrokeCap
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.text.RemoteTextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.adaptive.core.slots.Badge
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.IconButton
import androidx.glance.adaptive.core.slots.ListItem
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.list.ListItemStyle
import androidx.glance.adaptive.core.templates.list.ListTemplate
import androidx.glance.adaptive.wear.R
import androidx.glance.adaptive.wear.action.isWearActionTappable
import androidx.glance.adaptive.wear.action.wearClickable
import androidx.glance.adaptive.wear.renderer.WearRemoteComposeTemplateRenderer
import androidx.glance.adaptive.wear.selection.WearWidgetSurface
import androidx.glance.adaptive.wear.templates.WearHeaderIconButton
import androidx.glance.adaptive.wear.templates.WearHeaderLeadingIcon
import androidx.glance.adaptive.wear.templates.mergedIconSemantics
import androidx.glance.adaptive.wear.templates.withStrikethrough
import androidx.wear.compose.remote.material3.RemoteIcon
import androidx.wear.compose.remote.material3.RemoteMaterialTheme
import androidx.wear.compose.remote.material3.RemoteText

private const val CompactTitleSeparator = " \u00B7 "
private val HeaderLeadingContainerSize = 20.dp
private val HeaderLeadingGlyphSize = 16.dp
private val HeaderElementSpacing = 6.dp
private val HeaderTrailingButtonSize = 24.dp
private val HeaderTrailingGlyphSize = 14.dp
private val ContainedHorizontalPadding = 10.dp
private val ContainedVerticalPadding = 4.dp
private val UncontainedHorizontalPadding = 4.dp
private val UncontainedVerticalPadding = 2.dp
private val OutlineBorderWidth = 1.dp
private val ItemLeadingIconSize = 18.dp
private val ItemTrailingContainerSize = 26.dp
private val ItemTrailingGlyphSize = 16.dp
private val ItemInnerGap = 6.dp
private val CheckboxSize = 18.dp
private val InlineCheckboxSize = 12.dp
private val CheckboxRowGap = 8.dp
private val InlineChecklistGap = 4.dp
private val InlineChecklistRowSpacing = 2.dp
private val BadgeCornerRadius = 10.dp
private val BadgeHorizontalPadding = 6.dp
private val BadgeVerticalPadding = 2.dp
private val BadgeDotSize = 4.dp
private val BadgeDotGap = 3.dp

/**
 * RemoteCompose renderer for [ListTemplate] on Wear OS widget surfaces.
 *
 * Implements [WearRemoteComposeTemplateRenderer]: [renderRemoteCompose] returns the RemoteCompose
 * composable lambda for the [WearListSlots] plan resolved by [WearListSizeSelector].
 */
internal object WearListTemplateRenderer :
    WearRemoteComposeTemplateRenderer<ListTemplate, WearListSlots> {

    override fun renderRemoteCompose(
        template: ListTemplate,
        archetype: WearListSlots,
        surface: WearWidgetSurface,
    ): @RemoteComposable @Composable () -> Unit = { WearListLayout(template, archetype) }
}

/**
 * Emits the Wear Material 3 RemoteCompose hierarchy for [template] according to [slots].
 *
 * Wear OS widgets are non-scrollable, so this layout renders a fixed slice of up to
 * [WearListSlots.maxItems] non-divider items. Outer container background, corner clipping, and safe
 * padding are owned by `WearWidgetContainer`.
 */
// TODO(b/595287309): Adopt edgeToEdge with 4.dp outer padding and concentric corner radii once
//  edgeToEdge support is wired through WearWidgetRenderResult.
@RemoteComposable
@Composable
@VisibleForTesting
internal fun WearListLayout(template: ListTemplate, slots: WearListSlots) {
    RemoteMaterialTheme {
        val visibleItems =
            remember(template.items, slots.maxItems) {
                visibleListItems(template.items, slots.maxItems)
            }
        val useContainedCards = slots.showHeader || visibleItems.size > 1

        RemoteColumn(
            modifier = RemoteModifier.fillMaxSize(),
            verticalArrangement = RemoteArrangement.Center,
            horizontalAlignment = RemoteAlignment.Start,
        ) {
            if (slots.showHeader) {
                WearListHeader(template = template)
                RemoteBox(modifier = RemoteModifier.height(slots.headerSpacing.rdp))
            }

            RemoteColumn(
                modifier = RemoteModifier.fillMaxWidth().weight(1f.rf),
                verticalArrangement = RemoteArrangement.Center,
            ) {
                for (i in visibleItems.indices) {
                    if (i > 0) {
                        RemoteBox(modifier = RemoteModifier.height(slots.itemSpacing.rdp))
                    }
                    val compactTitlePrefix =
                        if (!slots.showHeader && i == 0) template.compactTitle else null
                    WearListItemRow(
                        item = visibleItems[i],
                        slots = slots,
                        useContainedCard = useContainedCards,
                        compactTitlePrefix = compactTitlePrefix,
                        modifier = RemoteModifier.fillMaxWidth().weight(1f.rf),
                    )
                }
            }
        }
    }
}

@RemoteComposable
@Composable
private fun WearListHeader(template: ListTemplate) {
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

        val title = template.title as? TemplateText
        if (title != null) {
            RemoteText(
                text = title.value.rs,
                modifier = RemoteModifier.weight(1f.rf),
                color = colorScheme.onSurface,
                style = typography.titleSmall.withStrikethrough(title.isStruckThrough),
                maxLines = 1,
                overflow = RemoteTextOverflow.Ellipsis,
            )
        } else {
            RemoteBox(modifier = RemoteModifier.weight(1f.rf))
        }

        val headerAction = (template.trailing as? IconButton) ?: template.actions.firstOrNull()
        if (headerAction != null) {
            RemoteBox(modifier = RemoteModifier.width(HeaderElementSpacing.rdp))
            WearHeaderIconButton(
                button = headerAction,
                size = HeaderTrailingButtonSize,
                glyphSize = HeaderTrailingGlyphSize,
            )
        }
    }
}

@RemoteComposable
@Composable
private fun WearListItemRow(
    item: ListItem,
    slots: WearListSlots,
    useContainedCard: Boolean,
    compactTitlePrefix: TemplateText?,
    modifier: RemoteModifier = RemoteModifier,
) {
    when (item) {
        is ListItem.Compact ->
            WearCompactListItem(
                item = item,
                slots = slots,
                useContainedCard = useContainedCard,
                compactTitlePrefix = compactTitlePrefix,
                modifier = modifier,
            )
        is ListItem.Checkbox ->
            WearCheckboxListItem(
                item = item,
                slots = slots,
                useContainedCard = useContainedCard,
                modifier = modifier,
            )
        is ListItem.DetailCard ->
            WearDetailCardListItem(
                item = item,
                slots = slots,
                useContainedCard = useContainedCard,
                modifier = modifier,
            )
        is ListItem.Divider -> Unit
        else -> error("Unsupported ListItem type: ${item::class.java.name}")
    }
}

@RemoteComposable
@Composable
private fun WearCompactListItem(
    item: ListItem.Compact,
    slots: WearListSlots,
    useContainedCard: Boolean,
    compactTitlePrefix: TemplateText?,
    modifier: RemoteModifier,
) {
    val typography = RemoteMaterialTheme.typography
    val palette = resolveItemPalette(style = item.style, useContainedCard = useContainedCard)
    val tappable = isWearActionTappable(item.action)
    val titleText =
        if (compactTitlePrefix != null) {
            "${compactTitlePrefix.value}$CompactTitleSeparator${item.title.value}"
        } else {
            item.title.value
        }

    RemoteRow(
        modifier =
            modifier
                .applyCardChrome(palette = palette, cornerRadius = slots.itemCornerRadius)
                .wearClickable(item.action)
                .semantics(mergeDescendants = true) {
                    if (tappable) {
                        role = RemoteRole.Button
                    }
                }
                .applyCardContentPadding(palette = palette),
        verticalAlignment = RemoteAlignment.CenterVertically,
    ) {
        val leadingIcon = item.leadingIcon
        if (leadingIcon != null) {
            RemoteIcon(
                imageVector = RemoteImageVector.vectorResource(leadingIcon.icon),
                contentDescription = null,
                modifier =
                    RemoteModifier.size(ItemLeadingIconSize.rdp)
                        .mergedIconSemantics(leadingIcon.contentDescription),
                tint = palette.accentColor,
            )
            RemoteBox(modifier = RemoteModifier.width(ItemInnerGap.rdp))
        }

        RemoteColumn(
            modifier = RemoteModifier.weight(1f.rf),
            verticalArrangement = RemoteArrangement.Center,
            horizontalAlignment = RemoteAlignment.Start,
        ) {
            RemoteText(
                text = titleText.rs,
                modifier = RemoteModifier.fillMaxWidth(),
                color = palette.primaryColor,
                style = typography.titleSmall.withStrikethrough(item.title.isStruckThrough),
                maxLines = 1,
                overflow = RemoteTextOverflow.Ellipsis,
            )
            val subtitle = item.subtitle
            if (slots.showSubtitle && subtitle != null) {
                RemoteText(
                    text = subtitle.value.rs,
                    modifier = RemoteModifier.fillMaxWidth(),
                    color = palette.secondaryColor,
                    style = typography.bodySmall.withStrikethrough(subtitle.isStruckThrough),
                    maxLines = 1,
                    overflow = RemoteTextOverflow.Ellipsis,
                )
            }
        }

        if (slots.showTrailingAccessory) {
            val trailingChip = item.trailingChip
            val trailingIcon = item.trailingIcon
            if (trailingChip != null) {
                RemoteBox(modifier = RemoteModifier.width(ItemInnerGap.rdp))
                WearStatusBadge(badge = trailingChip, defaultAccentColor = palette.accentColor)
            } else if (trailingIcon != null) {
                RemoteBox(modifier = RemoteModifier.width(ItemInnerGap.rdp))
                WearHeaderLeadingIcon(
                    icon = trailingIcon,
                    containerSize = ItemTrailingContainerSize,
                    glyphSize = ItemTrailingGlyphSize,
                    mergeIntoRowText = true,
                )
            }
        }
    }
}

@RemoteComposable
@Composable
private fun WearCheckboxListItem(
    item: ListItem.Checkbox,
    slots: WearListSlots,
    useContainedCard: Boolean,
    modifier: RemoteModifier,
) {
    val colorScheme = RemoteMaterialTheme.colorScheme
    val typography = RemoteMaterialTheme.typography
    val palette =
        resolveItemPalette(style = ListItemStyle.Default, useContainedCard = useContainedCard)
    val textColor = if (item.isChecked) colorScheme.onSurfaceVariant else palette.primaryColor
    val tappable = isWearActionTappable(item.action)
    val checkedState = checkboxStateDescription(item.isChecked)

    RemoteRow(
        modifier =
            modifier
                .applyCardChrome(palette = palette, cornerRadius = slots.itemCornerRadius)
                .wearClickable(item.action)
                .semantics(mergeDescendants = true) {
                    if (tappable) {
                        role = RemoteRole.Checkbox
                    }
                    stateDescription = checkedState.rs
                }
                .applyCardContentPadding(palette = palette),
        verticalAlignment = RemoteAlignment.CenterVertically,
    ) {
        WearCheckboxIndicator(isChecked = item.isChecked, size = CheckboxSize)
        RemoteBox(modifier = RemoteModifier.width(CheckboxRowGap.rdp))
        RemoteText(
            text = item.title.value.rs,
            modifier = RemoteModifier.weight(1f.rf),
            color = textColor,
            style = typography.titleSmall.withStrikethrough(item.title.isStruckThrough),
            maxLines = 1,
            overflow = RemoteTextOverflow.Ellipsis,
        )
    }
}

@RemoteComposable
@Composable
private fun WearDetailCardListItem(
    item: ListItem.DetailCard,
    slots: WearListSlots,
    useContainedCard: Boolean,
    modifier: RemoteModifier,
) {
    val colorScheme = RemoteMaterialTheme.colorScheme
    val typography = RemoteMaterialTheme.typography
    val palette = resolveItemPalette(style = item.style, useContainedCard = useContainedCard)
    val tappable = isWearActionTappable(item.action)

    RemoteColumn(
        modifier =
            modifier
                .applyCardChrome(palette = palette, cornerRadius = slots.itemCornerRadius)
                .wearClickable(item.action)
                .semantics(mergeDescendants = true) {
                    if (tappable) {
                        role = RemoteRole.Button
                    }
                }
                .applyCardContentPadding(palette = palette),
        verticalArrangement = RemoteArrangement.Center,
        horizontalAlignment = RemoteAlignment.Start,
    ) {
        RemoteText(
            text = item.title.value.rs,
            modifier = RemoteModifier.fillMaxWidth(),
            color = palette.primaryColor,
            style = typography.titleSmall.withStrikethrough(item.title.isStruckThrough),
            maxLines = 1,
            overflow = RemoteTextOverflow.Ellipsis,
        )

        if (slots.showSubtitle) {
            val body = item.body
            if (body != null) {
                RemoteText(
                    text = body.value.rs,
                    modifier = RemoteModifier.fillMaxWidth(),
                    color = palette.secondaryColor,
                    style = typography.bodySmall.withStrikethrough(body.isStruckThrough),
                    maxLines = slots.maxDetailLines,
                    overflow = RemoteTextOverflow.Ellipsis,
                )
            } else if (item.checklistItems.isNotEmpty()) {
                val visibleChecklistCount =
                    item.checklistItems.size.coerceAtMost(slots.maxDetailLines)
                for (i in 0 until visibleChecklistCount) {
                    val entry = item.checklistItems[i]
                    val entryDescription =
                        stringResource(
                            R.string.glance_adaptive_wear_checkbox_item_description,
                            entry.text.value,
                            checkboxStateDescription(entry.isChecked),
                        )
                    RemoteBox(modifier = RemoteModifier.height(InlineChecklistRowSpacing.rdp))
                    RemoteRow(
                        modifier =
                            RemoteModifier.fillMaxWidth().clearAndSetSemantics {
                                text = entryDescription.rs
                            },
                        verticalAlignment = RemoteAlignment.CenterVertically,
                    ) {
                        WearCheckboxIndicator(
                            isChecked = entry.isChecked,
                            size = InlineCheckboxSize,
                        )
                        RemoteBox(modifier = RemoteModifier.width(InlineChecklistGap.rdp))
                        RemoteText(
                            text = entry.text.value.rs,
                            modifier = RemoteModifier.weight(1f.rf),
                            color =
                                if (entry.isChecked) colorScheme.onSurfaceVariant
                                else palette.secondaryColor,
                            style =
                                typography.bodySmall.withStrikethrough(entry.text.isStruckThrough),
                            maxLines = 1,
                            overflow = RemoteTextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
@ReadOnlyComposable
private fun checkboxStateDescription(isChecked: Boolean): String =
    stringResource(
        if (isChecked) {
            R.string.glance_adaptive_wear_checkbox_checked
        } else {
            R.string.glance_adaptive_wear_checkbox_unchecked
        }
    )

@RemoteComposable
@Composable
private fun WearStatusBadge(badge: Badge, defaultAccentColor: RemoteColor) {
    val typography = RemoteMaterialTheme.typography
    val borderColor = badge.outlineColor?.let { Color(it).rc } ?: defaultAccentColor
    val pillShape = RemoteRoundedCornerShape(BadgeCornerRadius.rdp)

    RemoteRow(
        verticalAlignment = RemoteAlignment.CenterVertically,
        horizontalArrangement = RemoteArrangement.Center,
    ) {
        if (badge.dotColors.isNotEmpty()) {
            WearBadgeDot(colorArgb = badge.dotColors[0])
            RemoteBox(modifier = RemoteModifier.width(BadgeDotGap.rdp))
        }

        RemoteBox(
            modifier =
                RemoteModifier.border(
                        width = OutlineBorderWidth.rdp,
                        color = borderColor,
                        shape = pillShape,
                    )
                    .padding(
                        horizontal = BadgeHorizontalPadding.rdp,
                        vertical = BadgeVerticalPadding.rdp,
                    ),
            contentAlignment = RemoteAlignment.Center,
        ) {
            RemoteText(
                text = badge.label.rs,
                color = defaultAccentColor,
                style = typography.labelSmall,
                maxLines = 1,
                overflow = RemoteTextOverflow.Ellipsis,
            )
        }

        for (i in 1 until badge.dotColors.size) {
            RemoteBox(modifier = RemoteModifier.width(BadgeDotGap.rdp))
            WearBadgeDot(colorArgb = badge.dotColors[i])
        }
    }
}

@RemoteComposable
@Composable
private fun WearBadgeDot(colorArgb: Int) {
    val dotColor = Color(colorArgb).rc
    RemoteCanvas(modifier = RemoteModifier.size(BadgeDotSize.rdp)) {
        drawCircle(paint = RemotePaint { color = dotColor }, radius = width / 2f.rf)
    }
}

@RemoteComposable
@Composable
private fun WearCheckboxIndicator(isChecked: Boolean, size: Dp) {
    val colorScheme = RemoteMaterialTheme.colorScheme
    val checkedBoxColor = colorScheme.primary
    val checkmarkColor = colorScheme.onPrimary
    val uncheckedBorderColor = colorScheme.onSurfaceVariant

    RemoteCanvas(modifier = RemoteModifier.size(size.rdp)) {
        val boxPx = size.rdp.toPx()
        val strokePx = (size.value * 0.11f).coerceAtLeast(1.25f).rdp.toPx()
        val radiusPx = (size.value * 0.22f).rdp.toPx()
        if (isChecked) {
            val fillPaint = RemotePaint {
                style = RemotePaintingStyle.Fill
                color = checkedBoxColor
            }
            drawRoundRect(
                paint = fillPaint,
                topLeft = RemoteOffset(0f.rf, 0f.rf),
                size = RemoteSize(boxPx, boxPx),
                cornerRadius = RemoteCornerRadius(radiusPx),
            )
            val tickPaint = RemotePaint {
                style = RemotePaintingStyle.Stroke
                strokeWidth = strokePx
                strokeCap = RemoteStrokeCap.Round
                color = checkmarkColor
            }
            val start = RemoteOffset(boxPx * 0.24f.rf, boxPx * 0.52f.rf)
            val mid = RemoteOffset(boxPx * 0.43f.rf, boxPx * 0.72f.rf)
            val end = RemoteOffset(boxPx * 0.76f.rf, boxPx * 0.30f.rf)
            drawLine(paint = tickPaint, start = start, end = mid)
            drawLine(paint = tickPaint, start = mid, end = end)
        } else {
            val halfStroke = strokePx / 2f.rf
            val strokePaint = RemotePaint {
                style = RemotePaintingStyle.Stroke
                strokeWidth = strokePx
                color = uncheckedBorderColor
            }
            drawRoundRect(
                paint = strokePaint,
                topLeft = RemoteOffset(halfStroke, halfStroke),
                size = RemoteSize(boxPx - strokePx, boxPx - strokePx),
                cornerRadius = RemoteCornerRadius(radiusPx),
            )
        }
    }
}

private class WearListItemPalette(
    val containerColor: RemoteColor?,
    val borderColor: RemoteColor?,
    val primaryColor: RemoteColor,
    val secondaryColor: RemoteColor,
    val accentColor: RemoteColor,
) {
    val hasChrome: Boolean
        get() = containerColor != null || borderColor != null
}

@RemoteComposable
@Composable
private fun resolveItemPalette(
    style: ListItemStyle,
    useContainedCard: Boolean,
): WearListItemPalette {
    val colorScheme = RemoteMaterialTheme.colorScheme
    return when (style) {
        ListItemStyle.Focused ->
            WearListItemPalette(
                containerColor = colorScheme.primaryContainer,
                borderColor = null,
                primaryColor = colorScheme.onPrimaryContainer,
                secondaryColor = colorScheme.onPrimaryContainer,
                accentColor = colorScheme.onPrimaryContainer,
            )
        ListItemStyle.Neutral ->
            WearListItemPalette(
                containerColor = if (useContainedCard) colorScheme.surfaceContainer else null,
                borderColor = null,
                primaryColor = colorScheme.onSurface,
                secondaryColor = colorScheme.onSurfaceVariant,
                accentColor = colorScheme.primary,
            )
        ListItemStyle.Outlined ->
            WearListItemPalette(
                containerColor = null,
                borderColor = colorScheme.outline,
                primaryColor = colorScheme.onSurface,
                secondaryColor = colorScheme.onSurfaceVariant,
                accentColor = colorScheme.primary,
            )
        ListItemStyle.Uncontained ->
            WearListItemPalette(
                containerColor = null,
                borderColor = null,
                primaryColor = colorScheme.onSurface,
                secondaryColor = colorScheme.onSurfaceVariant,
                accentColor = colorScheme.primary,
            )
        else ->
            WearListItemPalette(
                containerColor = if (useContainedCard) colorScheme.surfaceContainerHigh else null,
                borderColor = null,
                primaryColor = colorScheme.onSurface,
                secondaryColor = colorScheme.onSurfaceVariant,
                accentColor = colorScheme.primary,
            )
    }
}

private fun RemoteModifier.applyCardChrome(
    palette: WearListItemPalette,
    cornerRadius: Dp,
): RemoteModifier {
    val shape = RemoteRoundedCornerShape(cornerRadius.rdp)
    var result = this
    if (palette.containerColor != null) {
        result = result.background(palette.containerColor, shape)
    }
    if (palette.borderColor != null) {
        result =
            result.border(
                width = OutlineBorderWidth.rdp,
                color = palette.borderColor,
                shape = shape,
            )
    }
    return result
}

private fun RemoteModifier.applyCardContentPadding(palette: WearListItemPalette): RemoteModifier {
    val horizontalPad =
        if (palette.hasChrome) ContainedHorizontalPadding else UncontainedHorizontalPadding
    val verticalPad =
        if (palette.hasChrome) ContainedVerticalPadding else UncontainedVerticalPadding
    return padding(horizontal = horizontalPad.rdp, vertical = verticalPad.rdp)
}

/**
 * Returns up to [maxItems] non-divider items from [items] in display order.
 *
 * Dividers are skipped at Wear widget heights so compact slots prioritize content rows.
 */
@SuppressLint("ListIterator") // Called via remember during single-shot document capture.
@VisibleForTesting
internal fun visibleListItems(items: List<ListItem>, maxItems: Int): List<ListItem> {
    if (maxItems <= 0) return emptyList()
    return items.filter { it !is ListItem.Divider }.take(maxItems)
}
