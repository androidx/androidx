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

package androidx.wear.compose.remote.material3

import androidx.compose.remote.creation.compose.action.RemoteAction
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteArrangement
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemotePaddingValues
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.layout.RemoteRowScope
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.RemoteRole
import androidx.compose.remote.creation.compose.modifier.clickable
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.contentDescription
import androidx.compose.remote.creation.compose.modifier.drawWithContent
import androidx.compose.remote.creation.compose.modifier.heightIn
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.role
import androidx.compose.remote.creation.compose.modifier.semantics
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.modifier.widthIn
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.shapes.RemoteShape
import androidx.compose.remote.creation.compose.state.RemoteBoolean
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteDp
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteString
import androidx.compose.remote.creation.compose.state.lerp
import androidx.compose.remote.creation.compose.state.rb
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.text.RemoteTextAlign
import androidx.compose.remote.creation.compose.text.RemoteTextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable

/**
 * The Wear Material [RemoteSplitSwitchButton] offers two slots and shows the current toggle state
 * via a switch.
 *
 * The [RemoteSplitSwitchButton] is essentially a [RemoteRow] with two split areas. The first area
 * containing [label] and optional [secondaryLabel] is clickable and triggers [onContainerClick].
 * The second area contains a switch toggle control and triggers [onCheckedChange].
 *
 * For accessibility, provide a localized [toggleContentDescription] describing what the switch
 * toggle control represents when its meaning is not already clear from surrounding context, or pass
 * `null` if no extra description is needed beyond its role and checked state.
 *
 * Example of a [RemoteSplitSwitchButton] with separate container and switch toggle actions:
 *
 * @sample androidx.wear.compose.remote.material3.samples.RemoteSplitSwitchButtonSample
 * @param checked [RemoteBoolean] flag indicating whether this button is currently checked.
 * @param onCheckedChange [RemoteAction] to be invoked when the toggle control is clicked.
 * @param toggleContentDescription Text used by accessibility services to describe what this toggle
 *   control represents, or `null` if no separate accessibility description is needed.
 * @param onContainerClick [RemoteAction] to be invoked when the container area is clicked.
 * @param modifier [RemoteModifier] to be applied to the button.
 * @param enabled Controls the enabled state of the button. When `false`, this button will appear
 *   visually disabled and will not be clickable. Note that only constant values are currently
 *   supported for [enabled] for click handling.
 * @param shape Defines the button's shape. It is recommended to use the default shape.
 * @param colors [RemoteSplitSwitchButtonColors] that will be used to resolve the container and
 *   content colors for this button in different states.
 * @param contentPadding The spacing values to apply internally between the container and the
 *   content.
 * @param secondaryLabel A slot for a secondary label displayed below the [label], or `null` if
 *   there is no secondary label.
 * @param label A slot for the main label content.
 */
@RemoteComposable
@Composable
public fun RemoteSplitSwitchButton(
    checked: RemoteBoolean,
    onCheckedChange: RemoteAction,
    toggleContentDescription: RemoteString?,
    onContainerClick: RemoteAction,
    modifier: RemoteModifier = RemoteModifier,
    enabled: RemoteBoolean = true.rb,
    shape: RemoteShape = RemoteSplitSwitchButtonDefaults.shape,
    colors: RemoteSplitSwitchButtonColors =
        RemoteSplitSwitchButtonDefaults.splitSwitchButtonColors(),
    contentPadding: RemotePaddingValues = RemoteSplitSwitchButtonDefaults.ContentPadding,
    secondaryLabel: @Composable @RemoteComposable (RemoteRowScope.() -> Unit)? = null,
    label: @Composable @RemoteComposable RemoteRowScope.() -> Unit,
) {
    val progress = animateSelectionControlProgress(checked)
    val colorProgress = animateSelectionColorProgress(checked)
    val (startSectionShape, endSectionShape) =
        splitSectionShapes(shape, RemoteSplitSwitchButtonDefaults.splitSectionsShape)
    val containerColor =
        colors.containerColor(enabled = enabled, checked = checked, progress = colorProgress)
    val contentColor =
        colors.contentColor(enabled = enabled, checked = checked, progress = colorProgress)
    val secondaryContentColor =
        colors.secondaryContentColor(enabled = enabled, checked = checked, progress = colorProgress)
    val splitContainerColor =
        colors.splitContainerColor(enabled = enabled, checked = checked, progress = colorProgress)
    val thumbColor = colors.thumbColor(enabled = enabled, checked = checked, progress = progress)
    val thumbIconColor =
        colors.thumbIconColor(enabled = enabled, checked = checked, progress = progress)
    val trackColor = colors.trackColor(enabled = enabled, checked = checked, progress = progress)
    val trackBorderColor =
        colors.trackBorderColor(enabled = enabled, checked = checked, progress = progress)

    RemoteRow(
        verticalAlignment = RemoteAlignment.CenterVertically,
        modifier = modifier.heightIn(min = RemoteSplitSwitchButtonDefaults.Height).clip(shape),
    ) {
        // Container clickable slot (label + optional secondary label)
        RemoteRow(
            verticalAlignment = RemoteAlignment.CenterVertically,
            horizontalArrangement = RemoteArrangement.Start,
            modifier =
                RemoteModifier.weight(1f.rf)
                    .heightIn(min = RemoteSplitSwitchButtonDefaults.Height)
                    .clip(startSectionShape)
                    .clickable(
                        onClick = onContainerClick,
                        enabled = if (onContainerClick != RemoteAction.None) enabled else false.rb,
                    )
                    .drawWithContent {
                        drawSolidColorShape(startSectionShape, containerColor)
                        drawContent()
                    }
                    .padding(contentPadding)
                    .semantics(mergeDescendants = true) { role = RemoteRole.Button },
            content = {
                RemoteColumn {
                    RemoteRow(
                        content =
                            provideScopeContent(
                                contentColor = contentColor,
                                textStyle = RemoteMaterialTheme.typography.labelMedium,
                                textConfiguration =
                                    RemoteTextConfiguration(
                                        textAlign = RemoteTextAlign.Start,
                                        overflow = RemoteTextOverflow.Ellipsis,
                                        maxLines = 1,
                                    ),
                                content = label,
                            )
                    )
                    if (secondaryLabel != null) {
                        RemoteBox(RemoteModifier.size(1.rdp))
                        RemoteRow(
                            content =
                                provideScopeContent(
                                    contentColor = secondaryContentColor,
                                    textStyle = RemoteMaterialTheme.typography.labelSmall,
                                    textConfiguration =
                                        RemoteTextConfiguration(
                                            overflow = RemoteTextOverflow.Ellipsis,
                                            maxLines = 1,
                                            textAlign = RemoteTextAlign.Start,
                                        ),
                                    secondaryLabel,
                                )
                        )
                    }
                }
            },
        )

        RemoteBox(RemoteModifier.size(2.rdp))

        // Selection control clickable slot
        RemoteBox(
            contentAlignment = RemoteAlignment.Center,
            modifier =
                RemoteModifier.widthIn(min = 48.rdp)
                    .heightIn(min = RemoteSplitSwitchButtonDefaults.Height)
                    .clip(endSectionShape)
                    .clickable(
                        onClick = onCheckedChange,
                        enabled = if (onCheckedChange != RemoteAction.None) enabled else false.rb,
                    )
                    .drawWithContent {
                        drawSolidColorShape(
                            endSectionShape,
                            enabled.select(containerColor, RemoteColor.Black),
                        )
                        drawSolidColorShape(endSectionShape, splitContainerColor)
                        drawContent()
                    }
                    .padding(contentPadding)
                    .semantics(mergeDescendants = true) {
                        role = RemoteRole.Switch
                        if (toggleContentDescription != null) {
                            contentDescription = toggleContentDescription
                        }
                    },
        ) {
            RemoteSwitchControl(
                checked = checked,
                trackColor = trackColor,
                trackBorderColor = trackBorderColor,
                thumbColor = thumbColor,
                thumbIconColor = thumbIconColor,
                progress = progress,
            )
        }
    }
}

/** Contains the default values used by [RemoteSplitSwitchButton]. */
public object RemoteSplitSwitchButtonDefaults {
    /**
     * Recommended [RemoteRoundedCornerShape] for the outer container of [RemoteSplitSwitchButton].
     */
    public val shape: RemoteRoundedCornerShape = RemoteRoundedCornerShape(26.rdp)

    /** Recommended [RemoteRoundedCornerShape] for the split sections. */
    public val splitSectionsShape: RemoteRoundedCornerShape = RemoteRoundedCornerShape(4.rdp)

    /** The default minimum height applied for the [RemoteSplitSwitchButton]. */
    public val Height: RemoteDp = 52.rdp

    /** The default content padding used by [RemoteSplitSwitchButton]. */
    public val ContentPadding: RemotePaddingValues =
        RemotePaddingValues(horizontal = 14.rdp, vertical = 8.rdp)

    /**
     * Creates a [RemoteSplitSwitchButtonColors] that represents the default container and content
     * colors used in a [RemoteSplitSwitchButton].
     *
     * @return a [RemoteSplitSwitchButtonColors] with the default colors for
     *   [RemoteSplitSwitchButton]
     */
    @Composable
    @RemoteComposable
    public fun splitSwitchButtonColors(): RemoteSplitSwitchButtonColors =
        RemoteMaterialTheme.colorScheme.defaultSplitSwitchButtonColors

    /**
     * Creates a [RemoteSplitSwitchButtonColors] that represents the default container and content
     * colors used in a [RemoteSplitSwitchButton].
     *
     * @param checkedContainerColor The container color of the [RemoteSplitSwitchButton] when
     *   enabled and checked, or `null` to use the theme default.
     * @param checkedContentColor The content color of the [RemoteSplitSwitchButton] when enabled
     *   and checked, or `null` to use the theme default.
     * @param checkedSecondaryContentColor The secondary content color of the
     *   [RemoteSplitSwitchButton] when enabled and checked, used for secondaryLabel content, or
     *   `null` to use the theme default.
     * @param checkedSplitContainerColor The split container color of the [RemoteSplitSwitchButton]
     *   when enabled and checked, or `null` to use the theme default.
     * @param checkedThumbColor The thumb color of the [RemoteSplitSwitchButton] when enabled and
     *   checked, or `null` to use the theme default.
     * @param checkedThumbIconColor The thumb icon color of the [RemoteSplitSwitchButton] when
     *   enabled and checked, or `null` to use the theme default.
     * @param checkedTrackColor The track color of the [RemoteSplitSwitchButton] when enabled and
     *   checked, or `null` to use the theme default.
     * @param checkedTrackBorderColor The track border color of the [RemoteSplitSwitchButton] when
     *   enabled and checked, or `null` to use the theme default.
     * @param uncheckedContainerColor The container color of the [RemoteSplitSwitchButton] when
     *   enabled and unchecked, or `null` to use the theme default.
     * @param uncheckedContentColor The content color of the [RemoteSplitSwitchButton] when enabled
     *   and unchecked, or `null` to use the theme default.
     * @param uncheckedSecondaryContentColor The secondary content color of the
     *   [RemoteSplitSwitchButton] when enabled and unchecked, used for secondaryLabel content, or
     *   `null` to use the theme default.
     * @param uncheckedSplitContainerColor The split container color of the
     *   [RemoteSplitSwitchButton] when enabled and unchecked, or `null` to use the theme default.
     * @param uncheckedThumbColor The thumb color of the [RemoteSplitSwitchButton] when enabled and
     *   unchecked, or `null` to use the theme default.
     * @param uncheckedTrackColor The track color of the [RemoteSplitSwitchButton] when enabled and
     *   unchecked, or `null` to use the theme default.
     * @param uncheckedTrackBorderColor The track border color of the [RemoteSplitSwitchButton] when
     *   enabled and unchecked, or `null` to use the theme default.
     * @param disabledCheckedContainerColor The container color of the [RemoteSplitSwitchButton]
     *   when disabled and checked, or `null` to use the theme default.
     * @param disabledCheckedContentColor The content color of the [RemoteSplitSwitchButton] when
     *   disabled and checked, or `null` to use the theme default.
     * @param disabledCheckedSecondaryContentColor The secondary content color of the
     *   [RemoteSplitSwitchButton] when disabled and checked, used for secondaryLabel content, or
     *   `null` to use the theme default.
     * @param disabledCheckedSplitContainerColor The split container color of the
     *   [RemoteSplitSwitchButton] when disabled and checked, or `null` to use the theme default.
     * @param disabledCheckedThumbColor The thumb color of the [RemoteSplitSwitchButton] when
     *   disabled and checked, or `null` to use the theme default.
     * @param disabledCheckedThumbIconColor The thumb icon color of the [RemoteSplitSwitchButton]
     *   when disabled and checked, or `null` to use the theme default.
     * @param disabledCheckedTrackColor The track color of the [RemoteSplitSwitchButton] when
     *   disabled and checked, or `null` to use the theme default.
     * @param disabledCheckedTrackBorderColor The track border color of the
     *   [RemoteSplitSwitchButton] when disabled and checked, or `null` to use the theme default.
     * @param disabledUncheckedContainerColor The container color of the [RemoteSplitSwitchButton]
     *   when disabled and unchecked, or `null` to use the theme default.
     * @param disabledUncheckedContentColor The content color of the [RemoteSplitSwitchButton] when
     *   disabled and unchecked, or `null` to use the theme default.
     * @param disabledUncheckedSecondaryContentColor The secondary content color of the
     *   [RemoteSplitSwitchButton] when disabled and unchecked, used for secondaryLabel content, or
     *   `null` to use the theme default.
     * @param disabledUncheckedSplitContainerColor The split container color of the
     *   [RemoteSplitSwitchButton] when disabled and unchecked, or `null` to use the theme default.
     * @param disabledUncheckedThumbColor The thumb color of the [RemoteSplitSwitchButton] when
     *   disabled and unchecked, or `null` to use the theme default.
     * @param disabledUncheckedTrackBorderColor The track border color of the
     *   [RemoteSplitSwitchButton] when disabled and unchecked, or `null` to use the theme default.
     * @return a [RemoteSplitSwitchButtonColors] with the configured colors for
     *   [RemoteSplitSwitchButton]
     */
    @Composable
    @RemoteComposable
    public fun splitSwitchButtonColors(
        checkedContainerColor: RemoteColor? = null,
        checkedContentColor: RemoteColor? = null,
        checkedSecondaryContentColor: RemoteColor? = null,
        checkedSplitContainerColor: RemoteColor? = null,
        checkedThumbColor: RemoteColor? = null,
        checkedThumbIconColor: RemoteColor? = null,
        checkedTrackColor: RemoteColor? = null,
        checkedTrackBorderColor: RemoteColor? = null,
        uncheckedContainerColor: RemoteColor? = null,
        uncheckedContentColor: RemoteColor? = null,
        uncheckedSecondaryContentColor: RemoteColor? = null,
        uncheckedSplitContainerColor: RemoteColor? = null,
        uncheckedThumbColor: RemoteColor? = null,
        uncheckedTrackColor: RemoteColor? = null,
        uncheckedTrackBorderColor: RemoteColor? = null,
        disabledCheckedContainerColor: RemoteColor? = null,
        disabledCheckedContentColor: RemoteColor? = null,
        disabledCheckedSecondaryContentColor: RemoteColor? = null,
        disabledCheckedSplitContainerColor: RemoteColor? = null,
        disabledCheckedThumbColor: RemoteColor? = null,
        disabledCheckedThumbIconColor: RemoteColor? = null,
        disabledCheckedTrackColor: RemoteColor? = null,
        disabledCheckedTrackBorderColor: RemoteColor? = null,
        disabledUncheckedContainerColor: RemoteColor? = null,
        disabledUncheckedContentColor: RemoteColor? = null,
        disabledUncheckedSecondaryContentColor: RemoteColor? = null,
        disabledUncheckedSplitContainerColor: RemoteColor? = null,
        disabledUncheckedThumbColor: RemoteColor? = null,
        disabledUncheckedTrackBorderColor: RemoteColor? = null,
    ): RemoteSplitSwitchButtonColors {
        val default = RemoteMaterialTheme.colorScheme.defaultSplitSwitchButtonColors
        return default.copy(
            checkedContainerColor = checkedContainerColor ?: default.checkedContainerColor,
            checkedContentColor = checkedContentColor ?: default.checkedContentColor,
            checkedSecondaryContentColor =
                checkedSecondaryContentColor ?: default.checkedSecondaryContentColor,
            checkedSplitContainerColor =
                checkedSplitContainerColor ?: default.checkedSplitContainerColor,
            checkedThumbColor = checkedThumbColor ?: default.checkedThumbColor,
            checkedThumbIconColor = checkedThumbIconColor ?: default.checkedThumbIconColor,
            checkedTrackColor = checkedTrackColor ?: default.checkedTrackColor,
            checkedTrackBorderColor = checkedTrackBorderColor ?: default.checkedTrackBorderColor,
            uncheckedContainerColor = uncheckedContainerColor ?: default.uncheckedContainerColor,
            uncheckedContentColor = uncheckedContentColor ?: default.uncheckedContentColor,
            uncheckedSecondaryContentColor =
                uncheckedSecondaryContentColor ?: default.uncheckedSecondaryContentColor,
            uncheckedSplitContainerColor =
                uncheckedSplitContainerColor ?: default.uncheckedSplitContainerColor,
            uncheckedThumbColor = uncheckedThumbColor ?: default.uncheckedThumbColor,
            uncheckedTrackColor = uncheckedTrackColor ?: default.uncheckedTrackColor,
            uncheckedTrackBorderColor =
                uncheckedTrackBorderColor ?: default.uncheckedTrackBorderColor,
            disabledCheckedContainerColor =
                disabledCheckedContainerColor ?: default.disabledCheckedContainerColor,
            disabledCheckedContentColor =
                disabledCheckedContentColor ?: default.disabledCheckedContentColor,
            disabledCheckedSecondaryContentColor =
                disabledCheckedSecondaryContentColor
                    ?: default.disabledCheckedSecondaryContentColor,
            disabledCheckedSplitContainerColor =
                disabledCheckedSplitContainerColor ?: default.disabledCheckedSplitContainerColor,
            disabledCheckedThumbColor =
                disabledCheckedThumbColor ?: default.disabledCheckedThumbColor,
            disabledCheckedThumbIconColor =
                disabledCheckedThumbIconColor ?: default.disabledCheckedThumbIconColor,
            disabledCheckedTrackColor =
                disabledCheckedTrackColor ?: default.disabledCheckedTrackColor,
            disabledCheckedTrackBorderColor =
                disabledCheckedTrackBorderColor ?: default.disabledCheckedTrackBorderColor,
            disabledUncheckedContainerColor =
                disabledUncheckedContainerColor ?: default.disabledUncheckedContainerColor,
            disabledUncheckedContentColor =
                disabledUncheckedContentColor ?: default.disabledUncheckedContentColor,
            disabledUncheckedSecondaryContentColor =
                disabledUncheckedSecondaryContentColor
                    ?: default.disabledUncheckedSecondaryContentColor,
            disabledUncheckedSplitContainerColor =
                disabledUncheckedSplitContainerColor
                    ?: default.disabledUncheckedSplitContainerColor,
            disabledUncheckedThumbColor =
                disabledUncheckedThumbColor ?: default.disabledUncheckedThumbColor,
            disabledUncheckedTrackBorderColor =
                disabledUncheckedTrackBorderColor ?: default.disabledUncheckedTrackBorderColor,
        )
    }

    private val RemoteColorScheme.defaultSplitSwitchButtonColors: RemoteSplitSwitchButtonColors
        @Composable
        @RemoteComposable
        get() {
            return RemoteSplitSwitchButtonColors(
                checkedContainerColor = primaryContainer,
                checkedContentColor = onPrimaryContainer,
                checkedSecondaryContentColor = onPrimaryContainer.copy(alpha = 0.9f.rf),
                checkedSplitContainerColor = onPrimaryContainer.copy(alpha = 0.12f.rf),
                checkedThumbColor = primaryContainer,
                checkedThumbIconColor = primary,
                checkedTrackColor = primary,
                checkedTrackBorderColor = primary,
                uncheckedContainerColor = surfaceContainer,
                uncheckedContentColor = onSurface,
                uncheckedSecondaryContentColor = onSurfaceVariant,
                uncheckedSplitContainerColor = surfaceContainerHigh,
                uncheckedThumbColor = outline,
                uncheckedTrackColor = surfaceContainerHigh,
                uncheckedTrackBorderColor = outline,
                disabledCheckedContainerColor = onSurface.copy(alpha = 0.12f.rf),
                disabledCheckedContentColor =
                    onSurface.toDisabledColor(disabledAlpha = DisabledContentAlpha.rf),
                disabledCheckedSecondaryContentColor =
                    onSurface.toDisabledColor(disabledAlpha = DisabledContentAlpha.rf),
                disabledCheckedSplitContainerColor = onSurface.copy(alpha = 0.16f.rf),
                disabledCheckedThumbColor =
                    background.toDisabledColor(disabledAlpha = DisabledContentAlpha.rf),
                disabledCheckedThumbIconColor = onSurface.toDisabledColor(disabledAlpha = 0.12f.rf),
                disabledCheckedTrackColor = onSurface.toDisabledColor(disabledAlpha = 0.12f.rf),
                disabledCheckedTrackBorderColor =
                    onSurface.toDisabledColor(disabledAlpha = 0.12f.rf),
                disabledUncheckedContainerColor = onSurface.copy(alpha = 0.12f.rf),
                disabledUncheckedContentColor =
                    onSurface.toDisabledColor(disabledAlpha = DisabledContentAlpha.rf),
                disabledUncheckedSecondaryContentColor =
                    onSurface.toDisabledColor(disabledAlpha = DisabledContentAlpha.rf),
                disabledUncheckedSplitContainerColor = onSurface.copy(alpha = 0.16f.rf),
                disabledUncheckedThumbColor = onSurface.toDisabledColor(disabledAlpha = 0.12f.rf),
                disabledUncheckedTrackBorderColor =
                    onSurface.toDisabledColor(disabledAlpha = 0.12f.rf),
            )
        }
}

/**
 * Represents the container, content, and switch control colors used in [RemoteSplitSwitchButton] in
 * different states.
 *
 * @param checkedContainerColor The container color of the [RemoteSplitSwitchButton] when enabled
 *   and checked.
 * @param checkedContentColor The content color of the [RemoteSplitSwitchButton] when enabled and
 *   checked.
 * @param checkedSecondaryContentColor The secondary content color of the [RemoteSplitSwitchButton]
 *   when enabled and checked, used for secondaryLabel content.
 * @param checkedSplitContainerColor The split container color of the [RemoteSplitSwitchButton] when
 *   enabled and checked.
 * @param checkedThumbColor The thumb color of the [RemoteSplitSwitchButton] when enabled and
 *   checked.
 * @param checkedThumbIconColor The thumb icon color of the [RemoteSplitSwitchButton] when enabled
 *   and checked.
 * @param checkedTrackColor The track color of the [RemoteSplitSwitchButton] when enabled and
 *   checked.
 * @param checkedTrackBorderColor The track border color of the [RemoteSplitSwitchButton] when
 *   enabled and checked.
 * @param uncheckedContainerColor The container color of the [RemoteSplitSwitchButton] when enabled
 *   and unchecked.
 * @param uncheckedContentColor The content color of the [RemoteSplitSwitchButton] when enabled and
 *   unchecked.
 * @param uncheckedSecondaryContentColor The secondary content color of the
 *   [RemoteSplitSwitchButton] when enabled and unchecked, used for secondaryLabel content.
 * @param uncheckedSplitContainerColor The split container color of the [RemoteSplitSwitchButton]
 *   when enabled and unchecked.
 * @param uncheckedThumbColor The thumb color of the [RemoteSplitSwitchButton] when enabled and
 *   unchecked.
 * @param uncheckedTrackColor The track color of the [RemoteSplitSwitchButton] when enabled and
 *   unchecked.
 * @param uncheckedTrackBorderColor The track border color of the [RemoteSplitSwitchButton] when
 *   enabled and unchecked.
 * @param disabledCheckedContainerColor The container color of the [RemoteSplitSwitchButton] when
 *   disabled and checked.
 * @param disabledCheckedContentColor The content color of the [RemoteSplitSwitchButton] when
 *   disabled and checked.
 * @param disabledCheckedSecondaryContentColor The secondary content color of the
 *   [RemoteSplitSwitchButton] when disabled and checked, used for secondaryLabel content.
 * @param disabledCheckedSplitContainerColor The split container color of the
 *   [RemoteSplitSwitchButton] when disabled and checked.
 * @param disabledCheckedThumbColor The thumb color of the [RemoteSplitSwitchButton] when disabled
 *   and checked.
 * @param disabledCheckedThumbIconColor The thumb icon color of the [RemoteSplitSwitchButton] when
 *   disabled and checked.
 * @param disabledCheckedTrackColor The track color of the [RemoteSplitSwitchButton] when disabled
 *   and checked.
 * @param disabledCheckedTrackBorderColor The track border color of the [RemoteSplitSwitchButton]
 *   when disabled and checked.
 * @param disabledUncheckedContainerColor The container color of the [RemoteSplitSwitchButton] when
 *   disabled and unchecked.
 * @param disabledUncheckedContentColor The content color of the [RemoteSplitSwitchButton] when
 *   disabled and unchecked.
 * @param disabledUncheckedSecondaryContentColor The secondary content color of the
 *   [RemoteSplitSwitchButton] when disabled and unchecked, used for secondaryLabel content.
 * @param disabledUncheckedSplitContainerColor The split container color of the
 *   [RemoteSplitSwitchButton] when disabled and unchecked.
 * @param disabledUncheckedThumbColor The thumb color of the [RemoteSplitSwitchButton] when disabled
 *   and unchecked.
 * @param disabledUncheckedTrackBorderColor The track border color of the [RemoteSplitSwitchButton]
 *   when disabled and unchecked.
 */
@Immutable
public class RemoteSplitSwitchButtonColors(
    public val checkedContainerColor: RemoteColor,
    public val checkedContentColor: RemoteColor,
    public val checkedSecondaryContentColor: RemoteColor,
    public val checkedSplitContainerColor: RemoteColor,
    public val checkedThumbColor: RemoteColor,
    public val checkedThumbIconColor: RemoteColor,
    public val checkedTrackColor: RemoteColor,
    public val checkedTrackBorderColor: RemoteColor,
    public val uncheckedContainerColor: RemoteColor,
    public val uncheckedContentColor: RemoteColor,
    public val uncheckedSecondaryContentColor: RemoteColor,
    public val uncheckedSplitContainerColor: RemoteColor,
    public val uncheckedThumbColor: RemoteColor,
    public val uncheckedTrackColor: RemoteColor,
    public val uncheckedTrackBorderColor: RemoteColor,
    public val disabledCheckedContainerColor: RemoteColor,
    public val disabledCheckedContentColor: RemoteColor,
    public val disabledCheckedSecondaryContentColor: RemoteColor,
    public val disabledCheckedSplitContainerColor: RemoteColor,
    public val disabledCheckedThumbColor: RemoteColor,
    public val disabledCheckedThumbIconColor: RemoteColor,
    public val disabledCheckedTrackColor: RemoteColor,
    public val disabledCheckedTrackBorderColor: RemoteColor,
    public val disabledUncheckedContainerColor: RemoteColor,
    public val disabledUncheckedContentColor: RemoteColor,
    public val disabledUncheckedSecondaryContentColor: RemoteColor,
    public val disabledUncheckedSplitContainerColor: RemoteColor,
    public val disabledUncheckedThumbColor: RemoteColor,
    public val disabledUncheckedTrackBorderColor: RemoteColor,
) {
    /**
     * Returns a copy of this [RemoteSplitSwitchButtonColors] optionally overriding some values.
     *
     * @param checkedContainerColor The container color of the [RemoteSplitSwitchButton] when
     *   enabled and checked.
     * @param checkedContentColor The content color of the [RemoteSplitSwitchButton] when enabled
     *   and checked.
     * @param checkedSecondaryContentColor The secondary content color of the
     *   [RemoteSplitSwitchButton] when enabled and checked, used for secondaryLabel content.
     * @param checkedSplitContainerColor The split container color of the [RemoteSplitSwitchButton]
     *   when enabled and checked.
     * @param checkedThumbColor The thumb color of the [RemoteSplitSwitchButton] when enabled and
     *   checked.
     * @param checkedThumbIconColor The thumb icon color of the [RemoteSplitSwitchButton] when
     *   enabled and checked.
     * @param checkedTrackColor The track color of the [RemoteSplitSwitchButton] when enabled and
     *   checked.
     * @param checkedTrackBorderColor The track border color of the [RemoteSplitSwitchButton] when
     *   enabled and checked.
     * @param uncheckedContainerColor The container color of the [RemoteSplitSwitchButton] when
     *   enabled and unchecked.
     * @param uncheckedContentColor The content color of the [RemoteSplitSwitchButton] when enabled
     *   and unchecked.
     * @param uncheckedSecondaryContentColor The secondary content color of the
     *   [RemoteSplitSwitchButton] when enabled and unchecked, used for secondaryLabel content.
     * @param uncheckedSplitContainerColor The split container color of the
     *   [RemoteSplitSwitchButton] when enabled and unchecked.
     * @param uncheckedThumbColor The thumb color of the [RemoteSplitSwitchButton] when enabled and
     *   unchecked.
     * @param uncheckedTrackColor The track color of the [RemoteSplitSwitchButton] when enabled and
     *   unchecked.
     * @param uncheckedTrackBorderColor The track border color of the [RemoteSplitSwitchButton] when
     *   enabled and unchecked.
     * @param disabledCheckedContainerColor The container color of the [RemoteSplitSwitchButton]
     *   when disabled and checked.
     * @param disabledCheckedContentColor The content color of the [RemoteSplitSwitchButton] when
     *   disabled and checked.
     * @param disabledCheckedSecondaryContentColor The secondary content color of the
     *   [RemoteSplitSwitchButton] when disabled and checked, used for secondaryLabel content.
     * @param disabledCheckedSplitContainerColor The split container color of the
     *   [RemoteSplitSwitchButton] when disabled and checked.
     * @param disabledCheckedThumbColor The thumb color of the [RemoteSplitSwitchButton] when
     *   disabled and checked.
     * @param disabledCheckedThumbIconColor The thumb icon color of the [RemoteSplitSwitchButton]
     *   when disabled and checked.
     * @param disabledCheckedTrackColor The track color of the [RemoteSplitSwitchButton] when
     *   disabled and checked.
     * @param disabledCheckedTrackBorderColor The track border color of the
     *   [RemoteSplitSwitchButton] when disabled and checked.
     * @param disabledUncheckedContainerColor The container color of the [RemoteSplitSwitchButton]
     *   when disabled and unchecked.
     * @param disabledUncheckedContentColor The content color of the [RemoteSplitSwitchButton] when
     *   disabled and unchecked.
     * @param disabledUncheckedSecondaryContentColor The secondary content color of the
     *   [RemoteSplitSwitchButton] when disabled and unchecked, used for secondaryLabel content.
     * @param disabledUncheckedSplitContainerColor The split container color of the
     *   [RemoteSplitSwitchButton] when disabled and unchecked.
     * @param disabledUncheckedThumbColor The thumb color of the [RemoteSplitSwitchButton] when
     *   disabled and unchecked.
     * @param disabledUncheckedTrackBorderColor The track border color of the
     *   [RemoteSplitSwitchButton] when disabled and unchecked.
     * @return a copy of this [RemoteSplitSwitchButtonColors] with the specified values overridden
     */
    public fun copy(
        checkedContainerColor: RemoteColor = this.checkedContainerColor,
        checkedContentColor: RemoteColor = this.checkedContentColor,
        checkedSecondaryContentColor: RemoteColor = this.checkedSecondaryContentColor,
        checkedSplitContainerColor: RemoteColor = this.checkedSplitContainerColor,
        checkedThumbColor: RemoteColor = this.checkedThumbColor,
        checkedThumbIconColor: RemoteColor = this.checkedThumbIconColor,
        checkedTrackColor: RemoteColor = this.checkedTrackColor,
        checkedTrackBorderColor: RemoteColor = this.checkedTrackBorderColor,
        uncheckedContainerColor: RemoteColor = this.uncheckedContainerColor,
        uncheckedContentColor: RemoteColor = this.uncheckedContentColor,
        uncheckedSecondaryContentColor: RemoteColor = this.uncheckedSecondaryContentColor,
        uncheckedSplitContainerColor: RemoteColor = this.uncheckedSplitContainerColor,
        uncheckedThumbColor: RemoteColor = this.uncheckedThumbColor,
        uncheckedTrackColor: RemoteColor = this.uncheckedTrackColor,
        uncheckedTrackBorderColor: RemoteColor = this.uncheckedTrackBorderColor,
        disabledCheckedContainerColor: RemoteColor = this.disabledCheckedContainerColor,
        disabledCheckedContentColor: RemoteColor = this.disabledCheckedContentColor,
        disabledCheckedSecondaryContentColor: RemoteColor =
            this.disabledCheckedSecondaryContentColor,
        disabledCheckedSplitContainerColor: RemoteColor = this.disabledCheckedSplitContainerColor,
        disabledCheckedThumbColor: RemoteColor = this.disabledCheckedThumbColor,
        disabledCheckedThumbIconColor: RemoteColor = this.disabledCheckedThumbIconColor,
        disabledCheckedTrackColor: RemoteColor = this.disabledCheckedTrackColor,
        disabledCheckedTrackBorderColor: RemoteColor = this.disabledCheckedTrackBorderColor,
        disabledUncheckedContainerColor: RemoteColor = this.disabledUncheckedContainerColor,
        disabledUncheckedContentColor: RemoteColor = this.disabledUncheckedContentColor,
        disabledUncheckedSecondaryContentColor: RemoteColor =
            this.disabledUncheckedSecondaryContentColor,
        disabledUncheckedSplitContainerColor: RemoteColor =
            this.disabledUncheckedSplitContainerColor,
        disabledUncheckedThumbColor: RemoteColor = this.disabledUncheckedThumbColor,
        disabledUncheckedTrackBorderColor: RemoteColor = this.disabledUncheckedTrackBorderColor,
    ): RemoteSplitSwitchButtonColors =
        RemoteSplitSwitchButtonColors(
            checkedContainerColor = checkedContainerColor,
            checkedContentColor = checkedContentColor,
            checkedSecondaryContentColor = checkedSecondaryContentColor,
            checkedSplitContainerColor = checkedSplitContainerColor,
            checkedThumbColor = checkedThumbColor,
            checkedThumbIconColor = checkedThumbIconColor,
            checkedTrackColor = checkedTrackColor,
            checkedTrackBorderColor = checkedTrackBorderColor,
            uncheckedContainerColor = uncheckedContainerColor,
            uncheckedContentColor = uncheckedContentColor,
            uncheckedSecondaryContentColor = uncheckedSecondaryContentColor,
            uncheckedSplitContainerColor = uncheckedSplitContainerColor,
            uncheckedThumbColor = uncheckedThumbColor,
            uncheckedTrackColor = uncheckedTrackColor,
            uncheckedTrackBorderColor = uncheckedTrackBorderColor,
            disabledCheckedContainerColor = disabledCheckedContainerColor,
            disabledCheckedContentColor = disabledCheckedContentColor,
            disabledCheckedSecondaryContentColor = disabledCheckedSecondaryContentColor,
            disabledCheckedSplitContainerColor = disabledCheckedSplitContainerColor,
            disabledCheckedThumbColor = disabledCheckedThumbColor,
            disabledCheckedThumbIconColor = disabledCheckedThumbIconColor,
            disabledCheckedTrackColor = disabledCheckedTrackColor,
            disabledCheckedTrackBorderColor = disabledCheckedTrackBorderColor,
            disabledUncheckedContainerColor = disabledUncheckedContainerColor,
            disabledUncheckedContentColor = disabledUncheckedContentColor,
            disabledUncheckedSecondaryContentColor = disabledUncheckedSecondaryContentColor,
            disabledUncheckedSplitContainerColor = disabledUncheckedSplitContainerColor,
            disabledUncheckedThumbColor = disabledUncheckedThumbColor,
            disabledUncheckedTrackBorderColor = disabledUncheckedTrackBorderColor,
        )

    @Stable
    internal fun containerColor(
        enabled: RemoteBoolean = true.rb,
        checked: RemoteBoolean = true.rb,
        progress: RemoteFloat? = null,
    ): RemoteColor =
        enabled.select(
            ifTrue =
                progress?.let { lerp(uncheckedContainerColor, checkedContainerColor, it) }
                    ?: checked.select(checkedContainerColor, uncheckedContainerColor),
            ifFalse =
                checked.select(disabledCheckedContainerColor, disabledUncheckedContainerColor),
        )

    @Stable
    internal fun contentColor(
        enabled: RemoteBoolean = true.rb,
        checked: RemoteBoolean = true.rb,
        progress: RemoteFloat? = null,
    ): RemoteColor =
        enabled.select(
            ifTrue =
                progress?.let { lerp(uncheckedContentColor, checkedContentColor, it) }
                    ?: checked.select(checkedContentColor, uncheckedContentColor),
            ifFalse = checked.select(disabledCheckedContentColor, disabledUncheckedContentColor),
        )

    @Stable
    internal fun secondaryContentColor(
        enabled: RemoteBoolean = true.rb,
        checked: RemoteBoolean = true.rb,
        progress: RemoteFloat? = null,
    ): RemoteColor =
        enabled.select(
            ifTrue =
                progress?.let {
                    lerp(uncheckedSecondaryContentColor, checkedSecondaryContentColor, it)
                } ?: checked.select(checkedSecondaryContentColor, uncheckedSecondaryContentColor),
            ifFalse =
                checked.select(
                    disabledCheckedSecondaryContentColor,
                    disabledUncheckedSecondaryContentColor,
                ),
        )

    @Stable
    internal fun splitContainerColor(
        enabled: RemoteBoolean = true.rb,
        checked: RemoteBoolean = true.rb,
        progress: RemoteFloat? = null,
    ): RemoteColor =
        enabled.select(
            ifTrue =
                progress?.let {
                    lerp(uncheckedSplitContainerColor, checkedSplitContainerColor, it)
                } ?: checked.select(checkedSplitContainerColor, uncheckedSplitContainerColor),
            ifFalse =
                checked.select(
                    disabledCheckedSplitContainerColor,
                    disabledUncheckedSplitContainerColor,
                ),
        )

    @Stable
    internal fun thumbColor(
        enabled: RemoteBoolean = true.rb,
        checked: RemoteBoolean = true.rb,
        progress: RemoteFloat? = null,
    ): RemoteColor =
        enabled.select(
            ifTrue =
                progress?.let { lerp(uncheckedThumbColor, checkedThumbColor, it) }
                    ?: checked.select(checkedThumbColor, uncheckedThumbColor),
            ifFalse = checked.select(disabledCheckedThumbColor, disabledUncheckedThumbColor),
        )

    @Stable
    internal fun thumbIconColor(
        enabled: RemoteBoolean = true.rb,
        checked: RemoteBoolean = true.rb,
        progress: RemoteFloat? = null,
    ): RemoteColor =
        enabled.select(
            ifTrue =
                progress?.let { lerp(RemoteColor.Transparent, checkedThumbIconColor, it) }
                    ?: checked.select(checkedThumbIconColor, RemoteColor.Transparent),
            ifFalse =
                progress?.let { lerp(RemoteColor.Transparent, disabledCheckedThumbIconColor, it) }
                    ?: checked.select(disabledCheckedThumbIconColor, RemoteColor.Transparent),
        )

    @Stable
    internal fun trackColor(
        enabled: RemoteBoolean = true.rb,
        checked: RemoteBoolean = true.rb,
        progress: RemoteFloat? = null,
    ): RemoteColor =
        enabled.select(
            ifTrue =
                progress?.let { lerp(uncheckedTrackColor, checkedTrackColor, it) }
                    ?: checked.select(checkedTrackColor, uncheckedTrackColor),
            ifFalse =
                progress?.let { lerp(RemoteColor.Transparent, disabledCheckedTrackColor, it) }
                    ?: checked.select(disabledCheckedTrackColor, RemoteColor.Transparent),
        )

    @Stable
    internal fun trackBorderColor(
        enabled: RemoteBoolean = true.rb,
        checked: RemoteBoolean = true.rb,
        progress: RemoteFloat? = null,
    ): RemoteColor =
        enabled.select(
            ifTrue =
                progress?.let { lerp(uncheckedTrackBorderColor, checkedTrackBorderColor, it) }
                    ?: checked.select(checkedTrackBorderColor, uncheckedTrackBorderColor),
            ifFalse =
                checked.select(disabledCheckedTrackBorderColor, disabledUncheckedTrackBorderColor),
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || other !is RemoteSplitSwitchButtonColors) return false

        if (checkedContainerColor != other.checkedContainerColor) return false
        if (checkedContentColor != other.checkedContentColor) return false
        if (checkedSecondaryContentColor != other.checkedSecondaryContentColor) return false
        if (checkedSplitContainerColor != other.checkedSplitContainerColor) return false
        if (checkedThumbColor != other.checkedThumbColor) return false
        if (checkedThumbIconColor != other.checkedThumbIconColor) return false
        if (checkedTrackColor != other.checkedTrackColor) return false
        if (checkedTrackBorderColor != other.checkedTrackBorderColor) return false
        if (uncheckedContainerColor != other.uncheckedContainerColor) return false
        if (uncheckedContentColor != other.uncheckedContentColor) return false
        if (uncheckedSecondaryContentColor != other.uncheckedSecondaryContentColor) return false
        if (uncheckedSplitContainerColor != other.uncheckedSplitContainerColor) return false
        if (uncheckedThumbColor != other.uncheckedThumbColor) return false
        if (uncheckedTrackColor != other.uncheckedTrackColor) return false
        if (uncheckedTrackBorderColor != other.uncheckedTrackBorderColor) return false
        if (disabledCheckedContainerColor != other.disabledCheckedContainerColor) return false
        if (disabledCheckedContentColor != other.disabledCheckedContentColor) return false
        if (disabledCheckedSecondaryContentColor != other.disabledCheckedSecondaryContentColor)
            return false
        if (disabledCheckedSplitContainerColor != other.disabledCheckedSplitContainerColor)
            return false
        if (disabledCheckedThumbColor != other.disabledCheckedThumbColor) return false
        if (disabledCheckedThumbIconColor != other.disabledCheckedThumbIconColor) return false
        if (disabledCheckedTrackColor != other.disabledCheckedTrackColor) return false
        if (disabledCheckedTrackBorderColor != other.disabledCheckedTrackBorderColor) return false
        if (disabledUncheckedContainerColor != other.disabledUncheckedContainerColor) return false
        if (disabledUncheckedContentColor != other.disabledUncheckedContentColor) return false
        if (disabledUncheckedSecondaryContentColor != other.disabledUncheckedSecondaryContentColor)
            return false
        if (disabledUncheckedSplitContainerColor != other.disabledUncheckedSplitContainerColor)
            return false
        if (disabledUncheckedThumbColor != other.disabledUncheckedThumbColor) return false
        if (disabledUncheckedTrackBorderColor != other.disabledUncheckedTrackBorderColor)
            return false

        return true
    }

    override fun hashCode(): Int {
        var result = checkedContainerColor.hashCode()
        result = 31 * result + checkedContentColor.hashCode()
        result = 31 * result + checkedSecondaryContentColor.hashCode()
        result = 31 * result + checkedSplitContainerColor.hashCode()
        result = 31 * result + checkedThumbColor.hashCode()
        result = 31 * result + checkedThumbIconColor.hashCode()
        result = 31 * result + checkedTrackColor.hashCode()
        result = 31 * result + checkedTrackBorderColor.hashCode()
        result = 31 * result + uncheckedContainerColor.hashCode()
        result = 31 * result + uncheckedContentColor.hashCode()
        result = 31 * result + uncheckedSecondaryContentColor.hashCode()
        result = 31 * result + uncheckedSplitContainerColor.hashCode()
        result = 31 * result + uncheckedThumbColor.hashCode()
        result = 31 * result + uncheckedTrackColor.hashCode()
        result = 31 * result + uncheckedTrackBorderColor.hashCode()
        result = 31 * result + disabledCheckedContainerColor.hashCode()
        result = 31 * result + disabledCheckedContentColor.hashCode()
        result = 31 * result + disabledCheckedSecondaryContentColor.hashCode()
        result = 31 * result + disabledCheckedSplitContainerColor.hashCode()
        result = 31 * result + disabledCheckedThumbColor.hashCode()
        result = 31 * result + disabledCheckedThumbIconColor.hashCode()
        result = 31 * result + disabledCheckedTrackColor.hashCode()
        result = 31 * result + disabledCheckedTrackBorderColor.hashCode()
        result = 31 * result + disabledUncheckedContainerColor.hashCode()
        result = 31 * result + disabledUncheckedContentColor.hashCode()
        result = 31 * result + disabledUncheckedSecondaryContentColor.hashCode()
        result = 31 * result + disabledUncheckedSplitContainerColor.hashCode()
        result = 31 * result + disabledUncheckedThumbColor.hashCode()
        result = 31 * result + disabledUncheckedTrackBorderColor.hashCode()
        return result
    }
}
