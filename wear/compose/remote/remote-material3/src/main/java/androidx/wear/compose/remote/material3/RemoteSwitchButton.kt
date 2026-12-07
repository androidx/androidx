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
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemotePaddingValues
import androidx.compose.remote.creation.compose.layout.RemoteRowScope
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.RemoteRole
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.shapes.RemoteShape
import androidx.compose.remote.creation.compose.state.RemoteBoolean
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteDp
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.lerp
import androidx.compose.remote.creation.compose.state.rb
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable

/**
 * The Wear Material [RemoteSwitchButton] offers four slots and a specific layout for an icon, a
 * label, a secondaryLabel and a switch toggle control. The icon and secondaryLabel are optional.
 * The items are laid out in a row with the optional icon at the start, a column containing the two
 * label slots and a Switch at the end.
 *
 * Example of a [RemoteSwitchButton] toggling its checked state on click:
 *
 * @sample androidx.wear.compose.remote.material3.samples.RemoteSwitchButtonSample
 * @param checked Boolean flag indicating whether this button is currently checked.
 * @param onCheckedChange Callback to be invoked when this button is clicked.
 * @param modifier Modifier to be applied to the button.
 * @param enabled Controls the enabled state of the button. When `false`, this button will not be
 *   clickable. Note that only constant values are currently supported for [enabled] for click
 *   handling.
 * @param shape Defines the button's shape.
 * @param colors [RemoteSwitchButtonColors] that will be used to resolve the colors used for this
 *   button in different states.
 * @param contentPadding The spacing values to apply internally between the container and the
 *   content.
 * @param border Optional [RemoteBorderStroke] for the button, or `null` for no border.
 * @param icon An optional slot for providing an icon to indicate the purpose of the button, or
 *   `null` if there is no icon.
 * @param secondaryLabel A slot for providing the button's secondary label, or `null` if there is no
 *   secondary label.
 * @param label A slot for providing the button's main label.
 */
@Composable
@RemoteComposable
public fun RemoteSwitchButton(
    checked: RemoteBoolean,
    onCheckedChange: RemoteAction,
    modifier: RemoteModifier = RemoteModifier,
    enabled: RemoteBoolean = true.rb,
    shape: RemoteShape = RemoteSwitchButtonDefaults.switchButtonShape,
    colors: RemoteSwitchButtonColors = RemoteSwitchButtonDefaults.switchButtonColors(),
    contentPadding: RemotePaddingValues = RemoteSwitchButtonDefaults.ContentPadding,
    border: RemoteBorderStroke? = null,
    icon: (@Composable @RemoteComposable () -> Unit)? = null,
    secondaryLabel: (@Composable @RemoteComposable RemoteRowScope.() -> Unit)? = null,
    label: @Composable @RemoteComposable RemoteRowScope.() -> Unit,
) {
    val progress = animateSelectionControlProgress(checked)
    val colorProgress = animateSelectionColorProgress(checked)

    RemoteSelectionButtonImpl(
        onClick = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        shape = shape,
        containerColor =
            colors.containerColor(enabled = enabled, checked = checked, progress = colorProgress),
        contentColor =
            colors.contentColor(enabled = enabled, checked = checked, progress = colorProgress),
        secondaryContentColor =
            colors.secondaryContentColor(
                enabled = enabled,
                checked = checked,
                progress = colorProgress,
            ),
        iconColor =
            colors.iconColor(enabled = enabled, checked = checked, progress = colorProgress),
        contentPadding = contentPadding,
        border = border,
        role = RemoteRole.Switch,
        icon = icon,
        secondaryLabel = secondaryLabel,
        label = label,
        selectionControl = {
            RemoteSwitchControl(
                checked = checked,
                trackColor =
                    colors.trackColor(enabled = enabled, checked = checked, progress = progress),
                trackBorderColor =
                    colors.trackBorderColor(
                        enabled = enabled,
                        checked = checked,
                        progress = progress,
                    ),
                thumbColor =
                    colors.thumbColor(enabled = enabled, checked = checked, progress = progress),
                thumbIconColor =
                    colors.thumbIconColor(
                        enabled = enabled,
                        checked = checked,
                        progress = progress,
                    ),
                progress = progress,
            )
        },
    )
}

/** Contains the default values used by [RemoteSwitchButton]. */
public object RemoteSwitchButtonDefaults {
    /** The default height of [RemoteSwitchButton]. */
    public val Height: RemoteDp = 52.rdp

    /** The default spacing between an icon and label in [RemoteSwitchButton]. */
    public val IconSpacing: RemoteDp = 6.rdp

    /** The recommended default size for icons when used inside [RemoteSwitchButton]. */
    public val IconSize: RemoteDp = 24.rdp

    /** The default spacing between label and secondary label in [RemoteSwitchButton]. */
    public val LabelSpacerSize: RemoteDp = 1.rdp

    /** The default content padding used by [RemoteSwitchButton]. */
    public val ContentPadding: RemotePaddingValues =
        RemotePaddingValues(horizontal = 14.rdp, vertical = 8.rdp)

    /** The default shape for [RemoteSwitchButton]. */
    public val switchButtonShape: RemoteRoundedCornerShape = RemoteShapeDefaults.Large

    /** The width of the switch control track. */
    public val SwitchWidth: RemoteDp = 32.rdp

    /** The total height of the switch control area. */
    public val SwitchHeight: RemoteDp = 24.rdp

    /** The height of the inner switch control track. */
    public val SwitchInnerHeight: RemoteDp = 22.rdp

    /** The width of the switch track stroke/border. */
    public val SwitchTrackWidth: RemoteDp = 2.rdp

    /** The radius of the thumb when unchecked. */
    public val ThumbRadiusUnchecked: RemoteDp = 6.rdp

    /** The radius of the thumb when checked. */
    public val ThumbRadiusChecked: RemoteDp = 9.rdp

    /**
     * Creates a [RemoteSwitchButtonColors] with default values for [RemoteSwitchButton].
     *
     * @return a [RemoteSwitchButtonColors] with the default colors for [RemoteSwitchButton]
     */
    @Composable
    @RemoteComposable
    public fun switchButtonColors(): RemoteSwitchButtonColors =
        RemoteMaterialTheme.colorScheme.defaultSwitchButtonColors

    /**
     * Creates a [RemoteSwitchButtonColors] with customized colors for [RemoteSwitchButton].
     *
     * @param checkedContainerColor Container color when checked and enabled, or `null` to use the
     *   theme default.
     * @param checkedContentColor Content color when checked and enabled, or `null` to use the theme
     *   default.
     * @param checkedSecondaryContentColor Secondary content color when checked and enabled, or
     *   `null` to use the theme default.
     * @param checkedIconColor Icon color when checked and enabled, or `null` to use the theme
     *   default.
     * @param checkedThumbColor Thumb color when checked and enabled, or `null` to use the theme
     *   default.
     * @param checkedThumbIconColor Thumb icon color when checked and enabled, or `null` to use the
     *   theme default.
     * @param checkedTrackColor Track color when checked and enabled, or `null` to use the theme
     *   default.
     * @param checkedTrackBorderColor Track border color when checked and enabled, or `null` to use
     *   the theme default.
     * @param uncheckedContainerColor Container color when unchecked and enabled, or `null` to use
     *   the theme default.
     * @param uncheckedContentColor Content color when unchecked and enabled, or `null` to use the
     *   theme default.
     * @param uncheckedSecondaryContentColor Secondary content color when unchecked and enabled, or
     *   `null` to use the theme default.
     * @param uncheckedIconColor Icon color when unchecked and enabled, or `null` to use the theme
     *   default.
     * @param uncheckedThumbColor Thumb color when unchecked and enabled, or `null` to use the theme
     *   default.
     * @param uncheckedTrackColor Track color when unchecked and enabled, or `null` to use the theme
     *   default.
     * @param uncheckedTrackBorderColor Track border color when unchecked and enabled, or `null` to
     *   use the theme default.
     * @param disabledCheckedContainerColor Container color when checked and disabled, or `null` to
     *   use the theme default.
     * @param disabledCheckedContentColor Content color when checked and disabled, or `null` to use
     *   the theme default.
     * @param disabledCheckedSecondaryContentColor Secondary content color when checked and
     *   disabled, or `null` to use the theme default.
     * @param disabledCheckedIconColor Icon color when checked and disabled, or `null` to use the
     *   theme default.
     * @param disabledCheckedThumbColor Thumb color when checked and disabled, or `null` to use the
     *   theme default.
     * @param disabledCheckedThumbIconColor Thumb icon color when checked and disabled, or `null` to
     *   use the theme default.
     * @param disabledCheckedTrackColor Track color when checked and disabled, or `null` to use the
     *   theme default.
     * @param disabledCheckedTrackBorderColor Track border color when checked and disabled, or
     *   `null` to use the theme default.
     * @param disabledUncheckedContainerColor Container color when unchecked and disabled, or `null`
     *   to use the theme default.
     * @param disabledUncheckedContentColor Content color when unchecked and disabled, or `null` to
     *   use the theme default.
     * @param disabledUncheckedSecondaryContentColor Secondary content color when unchecked and
     *   disabled, or `null` to use the theme default.
     * @param disabledUncheckedIconColor Icon color when unchecked and disabled, or `null` to use
     *   the theme default.
     * @param disabledUncheckedThumbColor Thumb color when unchecked and disabled, or `null` to use
     *   the theme default.
     * @param disabledUncheckedTrackBorderColor Track border color when unchecked and disabled, or
     *   `null` to use the theme default.
     * @return a [RemoteSwitchButtonColors] with the configured colors for [RemoteSwitchButton]
     */
    @Composable
    @RemoteComposable
    public fun switchButtonColors(
        checkedContainerColor: RemoteColor? = null,
        checkedContentColor: RemoteColor? = null,
        checkedSecondaryContentColor: RemoteColor? = null,
        checkedIconColor: RemoteColor? = null,
        checkedThumbColor: RemoteColor? = null,
        checkedThumbIconColor: RemoteColor? = null,
        checkedTrackColor: RemoteColor? = null,
        checkedTrackBorderColor: RemoteColor? = null,
        uncheckedContainerColor: RemoteColor? = null,
        uncheckedContentColor: RemoteColor? = null,
        uncheckedSecondaryContentColor: RemoteColor? = null,
        uncheckedIconColor: RemoteColor? = null,
        uncheckedThumbColor: RemoteColor? = null,
        uncheckedTrackColor: RemoteColor? = null,
        uncheckedTrackBorderColor: RemoteColor? = null,
        disabledCheckedContainerColor: RemoteColor? = null,
        disabledCheckedContentColor: RemoteColor? = null,
        disabledCheckedSecondaryContentColor: RemoteColor? = null,
        disabledCheckedIconColor: RemoteColor? = null,
        disabledCheckedThumbColor: RemoteColor? = null,
        disabledCheckedThumbIconColor: RemoteColor? = null,
        disabledCheckedTrackColor: RemoteColor? = null,
        disabledCheckedTrackBorderColor: RemoteColor? = null,
        disabledUncheckedContainerColor: RemoteColor? = null,
        disabledUncheckedContentColor: RemoteColor? = null,
        disabledUncheckedSecondaryContentColor: RemoteColor? = null,
        disabledUncheckedIconColor: RemoteColor? = null,
        disabledUncheckedThumbColor: RemoteColor? = null,
        disabledUncheckedTrackBorderColor: RemoteColor? = null,
    ): RemoteSwitchButtonColors {
        val default = RemoteMaterialTheme.colorScheme.defaultSwitchButtonColors
        return default.copy(
            checkedContainerColor = checkedContainerColor ?: default.checkedContainerColor,
            checkedContentColor = checkedContentColor ?: default.checkedContentColor,
            checkedSecondaryContentColor =
                checkedSecondaryContentColor ?: default.checkedSecondaryContentColor,
            checkedIconColor = checkedIconColor ?: default.checkedIconColor,
            checkedThumbColor = checkedThumbColor ?: default.checkedThumbColor,
            checkedThumbIconColor = checkedThumbIconColor ?: default.checkedThumbIconColor,
            checkedTrackColor = checkedTrackColor ?: default.checkedTrackColor,
            checkedTrackBorderColor = checkedTrackBorderColor ?: default.checkedTrackBorderColor,
            uncheckedContainerColor = uncheckedContainerColor ?: default.uncheckedContainerColor,
            uncheckedContentColor = uncheckedContentColor ?: default.uncheckedContentColor,
            uncheckedSecondaryContentColor =
                uncheckedSecondaryContentColor ?: default.uncheckedSecondaryContentColor,
            uncheckedIconColor = uncheckedIconColor ?: default.uncheckedIconColor,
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
            disabledCheckedIconColor = disabledCheckedIconColor ?: default.disabledCheckedIconColor,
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
            disabledUncheckedIconColor =
                disabledUncheckedIconColor ?: default.disabledUncheckedIconColor,
            disabledUncheckedThumbColor =
                disabledUncheckedThumbColor ?: default.disabledUncheckedThumbColor,
            disabledUncheckedTrackBorderColor =
                disabledUncheckedTrackBorderColor ?: default.disabledUncheckedTrackBorderColor,
        )
    }

    private val RemoteColorScheme.defaultSwitchButtonColors: RemoteSwitchButtonColors
        @Composable
        @RemoteComposable
        get() {
            return RemoteSwitchButtonColors(
                checkedContainerColor = primaryContainer,
                checkedContentColor = onPrimaryContainer,
                checkedSecondaryContentColor = onPrimaryContainer.copy(alpha = 0.9f.rf),
                checkedIconColor = primary,
                checkedThumbColor = primaryContainer,
                checkedThumbIconColor = primary,
                checkedTrackColor = primary,
                checkedTrackBorderColor = primary,
                uncheckedContainerColor = surfaceContainer,
                uncheckedContentColor = onSurface,
                uncheckedSecondaryContentColor = onSurfaceVariant,
                uncheckedIconColor = primary,
                uncheckedThumbColor = outline,
                uncheckedTrackColor = surfaceContainer,
                uncheckedTrackBorderColor = outline,
                disabledCheckedContainerColor = onSurface.toDisabledColor(disabledAlpha = 0.12f.rf),
                disabledCheckedContentColor = onSurface.toDisabledColor(disabledAlpha = 0.38f.rf),
                disabledCheckedSecondaryContentColor =
                    onSurface.toDisabledColor(disabledAlpha = 0.38f.rf),
                disabledCheckedIconColor = onSurface.toDisabledColor(disabledAlpha = 0.38f.rf),
                disabledCheckedThumbColor = background.copy(alpha = 0.38f.rf),
                disabledCheckedThumbIconColor = onSurface.toDisabledColor(disabledAlpha = 0.12f.rf),
                disabledCheckedTrackColor = onSurface.toDisabledColor(disabledAlpha = 0.12f.rf),
                disabledCheckedTrackBorderColor =
                    onSurface.toDisabledColor(disabledAlpha = 0.12f.rf),
                disabledUncheckedContainerColor =
                    onSurface.toDisabledColor(disabledAlpha = 0.12f.rf),
                disabledUncheckedContentColor = onSurface.toDisabledColor(disabledAlpha = 0.38f.rf),
                disabledUncheckedSecondaryContentColor =
                    onSurface.toDisabledColor(disabledAlpha = 0.38f.rf),
                disabledUncheckedIconColor = onSurface.toDisabledColor(disabledAlpha = 0.38f.rf),
                disabledUncheckedThumbColor = onSurface.toDisabledColor(disabledAlpha = 0.12f.rf),
                disabledUncheckedTrackBorderColor =
                    onSurface.toDisabledColor(disabledAlpha = 0.12f.rf),
            )
        }
}

/**
 * Represents the container, content, and control colors used in [RemoteSwitchButton] in various
 * states.
 *
 * @param checkedContainerColor Container color when checked and enabled.
 * @param checkedContentColor Content color when checked and enabled.
 * @param checkedSecondaryContentColor Secondary content color when checked and enabled.
 * @param checkedIconColor Icon color when checked and enabled.
 * @param checkedThumbColor Thumb color when checked and enabled.
 * @param checkedThumbIconColor Thumb icon color when checked and enabled.
 * @param checkedTrackColor Track color when checked and enabled.
 * @param checkedTrackBorderColor Track border color when checked and enabled.
 * @param uncheckedContainerColor Container color when unchecked and enabled.
 * @param uncheckedContentColor Content color when unchecked and enabled.
 * @param uncheckedSecondaryContentColor Secondary content color when unchecked and enabled.
 * @param uncheckedIconColor Icon color when unchecked and enabled.
 * @param uncheckedThumbColor Thumb color when unchecked and enabled.
 * @param uncheckedTrackColor Track color when unchecked and enabled.
 * @param uncheckedTrackBorderColor Track border color when unchecked and enabled.
 * @param disabledCheckedContainerColor Container color when checked and disabled.
 * @param disabledCheckedContentColor Content color when checked and disabled.
 * @param disabledCheckedSecondaryContentColor Secondary content color when checked and disabled.
 * @param disabledCheckedIconColor Icon color when checked and disabled.
 * @param disabledCheckedThumbColor Thumb color when checked and disabled.
 * @param disabledCheckedThumbIconColor Thumb icon color when checked and disabled.
 * @param disabledCheckedTrackColor Track color when checked and disabled.
 * @param disabledCheckedTrackBorderColor Track border color when checked and disabled.
 * @param disabledUncheckedContainerColor Container color when unchecked and disabled.
 * @param disabledUncheckedContentColor Content color when unchecked and disabled.
 * @param disabledUncheckedSecondaryContentColor Secondary content color when unchecked and
 *   disabled.
 * @param disabledUncheckedIconColor Icon color when unchecked and disabled.
 * @param disabledUncheckedThumbColor Thumb color when unchecked and disabled.
 * @param disabledUncheckedTrackBorderColor Track border color when unchecked and disabled.
 */
@Immutable
public class RemoteSwitchButtonColors(
    public val checkedContainerColor: RemoteColor,
    public val checkedContentColor: RemoteColor,
    public val checkedSecondaryContentColor: RemoteColor,
    public val checkedIconColor: RemoteColor,
    public val checkedThumbColor: RemoteColor,
    public val checkedThumbIconColor: RemoteColor,
    public val checkedTrackColor: RemoteColor,
    public val checkedTrackBorderColor: RemoteColor,
    public val uncheckedContainerColor: RemoteColor,
    public val uncheckedContentColor: RemoteColor,
    public val uncheckedSecondaryContentColor: RemoteColor,
    public val uncheckedIconColor: RemoteColor,
    public val uncheckedThumbColor: RemoteColor,
    public val uncheckedTrackColor: RemoteColor,
    public val uncheckedTrackBorderColor: RemoteColor,
    public val disabledCheckedContainerColor: RemoteColor,
    public val disabledCheckedContentColor: RemoteColor,
    public val disabledCheckedSecondaryContentColor: RemoteColor,
    public val disabledCheckedIconColor: RemoteColor,
    public val disabledCheckedThumbColor: RemoteColor,
    public val disabledCheckedThumbIconColor: RemoteColor,
    public val disabledCheckedTrackColor: RemoteColor,
    public val disabledCheckedTrackBorderColor: RemoteColor,
    public val disabledUncheckedContainerColor: RemoteColor,
    public val disabledUncheckedContentColor: RemoteColor,
    public val disabledUncheckedSecondaryContentColor: RemoteColor,
    public val disabledUncheckedIconColor: RemoteColor,
    public val disabledUncheckedThumbColor: RemoteColor,
    public val disabledUncheckedTrackBorderColor: RemoteColor,
) {
    @Stable
    internal fun containerColor(
        enabled: RemoteBoolean,
        checked: RemoteBoolean,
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
        enabled: RemoteBoolean,
        checked: RemoteBoolean,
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
        enabled: RemoteBoolean,
        checked: RemoteBoolean,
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
    internal fun iconColor(
        enabled: RemoteBoolean,
        checked: RemoteBoolean,
        progress: RemoteFloat? = null,
    ): RemoteColor =
        enabled.select(
            ifTrue =
                progress?.let { lerp(uncheckedIconColor, checkedIconColor, it) }
                    ?: checked.select(checkedIconColor, uncheckedIconColor),
            ifFalse = checked.select(disabledCheckedIconColor, disabledUncheckedIconColor),
        )

    @Stable
    internal fun thumbColor(
        enabled: RemoteBoolean,
        checked: RemoteBoolean,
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
        enabled: RemoteBoolean,
        checked: RemoteBoolean,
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
        enabled: RemoteBoolean,
        checked: RemoteBoolean,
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
        enabled: RemoteBoolean,
        checked: RemoteBoolean,
        progress: RemoteFloat? = null,
    ): RemoteColor =
        enabled.select(
            ifTrue =
                progress?.let { lerp(uncheckedTrackBorderColor, checkedTrackBorderColor, it) }
                    ?: checked.select(checkedTrackBorderColor, uncheckedTrackBorderColor),
            ifFalse =
                checked.select(disabledCheckedTrackBorderColor, disabledUncheckedTrackBorderColor),
        )

    /**
     * Returns a copy of this [RemoteSwitchButtonColors] optionally overriding some values.
     *
     * @param checkedContainerColor Container color when checked and enabled.
     * @param checkedContentColor Content color when checked and enabled.
     * @param checkedSecondaryContentColor Secondary content color when checked and enabled.
     * @param checkedIconColor Icon color when checked and enabled.
     * @param checkedThumbColor Thumb color when checked and enabled.
     * @param checkedThumbIconColor Thumb icon color when checked and enabled.
     * @param checkedTrackColor Track color when checked and enabled.
     * @param checkedTrackBorderColor Track border color when checked and enabled.
     * @param uncheckedContainerColor Container color when unchecked and enabled.
     * @param uncheckedContentColor Content color when unchecked and enabled.
     * @param uncheckedSecondaryContentColor Secondary content color when unchecked and enabled.
     * @param uncheckedIconColor Icon color when unchecked and enabled.
     * @param uncheckedThumbColor Thumb color when unchecked and enabled.
     * @param uncheckedTrackColor Track color when unchecked and enabled.
     * @param uncheckedTrackBorderColor Track border color when unchecked and enabled.
     * @param disabledCheckedContainerColor Container color when checked and disabled.
     * @param disabledCheckedContentColor Content color when checked and disabled.
     * @param disabledCheckedSecondaryContentColor Secondary content color when checked and
     *   disabled.
     * @param disabledCheckedIconColor Icon color when checked and disabled.
     * @param disabledCheckedThumbColor Thumb color when checked and disabled.
     * @param disabledCheckedThumbIconColor Thumb icon color when checked and disabled.
     * @param disabledCheckedTrackColor Track color when checked and disabled.
     * @param disabledCheckedTrackBorderColor Track border color when checked and disabled.
     * @param disabledUncheckedContainerColor Container color when unchecked and disabled.
     * @param disabledUncheckedContentColor Content color when unchecked and disabled.
     * @param disabledUncheckedSecondaryContentColor Secondary content color when unchecked and
     *   disabled.
     * @param disabledUncheckedIconColor Icon color when unchecked and disabled.
     * @param disabledUncheckedThumbColor Thumb color when unchecked and disabled.
     * @param disabledUncheckedTrackBorderColor Track border color when unchecked and disabled.
     * @return a copy of this [RemoteSwitchButtonColors] with the specified values overridden
     */
    public fun copy(
        checkedContainerColor: RemoteColor = this.checkedContainerColor,
        checkedContentColor: RemoteColor = this.checkedContentColor,
        checkedSecondaryContentColor: RemoteColor = this.checkedSecondaryContentColor,
        checkedIconColor: RemoteColor = this.checkedIconColor,
        checkedThumbColor: RemoteColor = this.checkedThumbColor,
        checkedThumbIconColor: RemoteColor = this.checkedThumbIconColor,
        checkedTrackColor: RemoteColor = this.checkedTrackColor,
        checkedTrackBorderColor: RemoteColor = this.checkedTrackBorderColor,
        uncheckedContainerColor: RemoteColor = this.uncheckedContainerColor,
        uncheckedContentColor: RemoteColor = this.uncheckedContentColor,
        uncheckedSecondaryContentColor: RemoteColor = this.uncheckedSecondaryContentColor,
        uncheckedIconColor: RemoteColor = this.uncheckedIconColor,
        uncheckedThumbColor: RemoteColor = this.uncheckedThumbColor,
        uncheckedTrackColor: RemoteColor = this.uncheckedTrackColor,
        uncheckedTrackBorderColor: RemoteColor = this.uncheckedTrackBorderColor,
        disabledCheckedContainerColor: RemoteColor = this.disabledCheckedContainerColor,
        disabledCheckedContentColor: RemoteColor = this.disabledCheckedContentColor,
        disabledCheckedSecondaryContentColor: RemoteColor =
            this.disabledCheckedSecondaryContentColor,
        disabledCheckedIconColor: RemoteColor = this.disabledCheckedIconColor,
        disabledCheckedThumbColor: RemoteColor = this.disabledCheckedThumbColor,
        disabledCheckedThumbIconColor: RemoteColor = this.disabledCheckedThumbIconColor,
        disabledCheckedTrackColor: RemoteColor = this.disabledCheckedTrackColor,
        disabledCheckedTrackBorderColor: RemoteColor = this.disabledCheckedTrackBorderColor,
        disabledUncheckedContainerColor: RemoteColor = this.disabledUncheckedContainerColor,
        disabledUncheckedContentColor: RemoteColor = this.disabledUncheckedContentColor,
        disabledUncheckedSecondaryContentColor: RemoteColor =
            this.disabledUncheckedSecondaryContentColor,
        disabledUncheckedIconColor: RemoteColor = this.disabledUncheckedIconColor,
        disabledUncheckedThumbColor: RemoteColor = this.disabledUncheckedThumbColor,
        disabledUncheckedTrackBorderColor: RemoteColor = this.disabledUncheckedTrackBorderColor,
    ): RemoteSwitchButtonColors =
        RemoteSwitchButtonColors(
            checkedContainerColor = checkedContainerColor,
            checkedContentColor = checkedContentColor,
            checkedSecondaryContentColor = checkedSecondaryContentColor,
            checkedIconColor = checkedIconColor,
            checkedThumbColor = checkedThumbColor,
            checkedThumbIconColor = checkedThumbIconColor,
            checkedTrackColor = checkedTrackColor,
            checkedTrackBorderColor = checkedTrackBorderColor,
            uncheckedContainerColor = uncheckedContainerColor,
            uncheckedContentColor = uncheckedContentColor,
            uncheckedSecondaryContentColor = uncheckedSecondaryContentColor,
            uncheckedIconColor = uncheckedIconColor,
            uncheckedThumbColor = uncheckedThumbColor,
            uncheckedTrackColor = uncheckedTrackColor,
            uncheckedTrackBorderColor = uncheckedTrackBorderColor,
            disabledCheckedContainerColor = disabledCheckedContainerColor,
            disabledCheckedContentColor = disabledCheckedContentColor,
            disabledCheckedSecondaryContentColor = disabledCheckedSecondaryContentColor,
            disabledCheckedIconColor = disabledCheckedIconColor,
            disabledCheckedThumbColor = disabledCheckedThumbColor,
            disabledCheckedThumbIconColor = disabledCheckedThumbIconColor,
            disabledCheckedTrackColor = disabledCheckedTrackColor,
            disabledCheckedTrackBorderColor = disabledCheckedTrackBorderColor,
            disabledUncheckedContainerColor = disabledUncheckedContainerColor,
            disabledUncheckedContentColor = disabledUncheckedContentColor,
            disabledUncheckedSecondaryContentColor = disabledUncheckedSecondaryContentColor,
            disabledUncheckedIconColor = disabledUncheckedIconColor,
            disabledUncheckedThumbColor = disabledUncheckedThumbColor,
            disabledUncheckedTrackBorderColor = disabledUncheckedTrackBorderColor,
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || other !is RemoteSwitchButtonColors) return false

        if (checkedContainerColor != other.checkedContainerColor) return false
        if (checkedContentColor != other.checkedContentColor) return false
        if (checkedSecondaryContentColor != other.checkedSecondaryContentColor) return false
        if (checkedIconColor != other.checkedIconColor) return false
        if (checkedThumbColor != other.checkedThumbColor) return false
        if (checkedThumbIconColor != other.checkedThumbIconColor) return false
        if (checkedTrackColor != other.checkedTrackColor) return false
        if (checkedTrackBorderColor != other.checkedTrackBorderColor) return false
        if (uncheckedContainerColor != other.uncheckedContainerColor) return false
        if (uncheckedContentColor != other.uncheckedContentColor) return false
        if (uncheckedSecondaryContentColor != other.uncheckedSecondaryContentColor) return false
        if (uncheckedIconColor != other.uncheckedIconColor) return false
        if (uncheckedThumbColor != other.uncheckedThumbColor) return false
        if (uncheckedTrackColor != other.uncheckedTrackColor) return false
        if (uncheckedTrackBorderColor != other.uncheckedTrackBorderColor) return false
        if (disabledCheckedContainerColor != other.disabledCheckedContainerColor) return false
        if (disabledCheckedContentColor != other.disabledCheckedContentColor) return false
        if (disabledCheckedSecondaryContentColor != other.disabledCheckedSecondaryContentColor) {
            return false
        }
        if (disabledCheckedIconColor != other.disabledCheckedIconColor) return false
        if (disabledCheckedThumbColor != other.disabledCheckedThumbColor) return false
        if (disabledCheckedThumbIconColor != other.disabledCheckedThumbIconColor) return false
        if (disabledCheckedTrackColor != other.disabledCheckedTrackColor) return false
        if (disabledCheckedTrackBorderColor != other.disabledCheckedTrackBorderColor) return false
        if (disabledUncheckedContainerColor != other.disabledUncheckedContainerColor) return false
        if (disabledUncheckedContentColor != other.disabledUncheckedContentColor) return false
        if (
            disabledUncheckedSecondaryContentColor != other.disabledUncheckedSecondaryContentColor
        ) {
            return false
        }
        if (disabledUncheckedIconColor != other.disabledUncheckedIconColor) return false
        if (disabledUncheckedThumbColor != other.disabledUncheckedThumbColor) return false
        if (disabledUncheckedTrackBorderColor != other.disabledUncheckedTrackBorderColor) {
            return false
        }

        return true
    }

    override fun hashCode(): Int {
        var result = checkedContainerColor.hashCode()
        result = 31 * result + checkedContentColor.hashCode()
        result = 31 * result + checkedSecondaryContentColor.hashCode()
        result = 31 * result + checkedIconColor.hashCode()
        result = 31 * result + checkedThumbColor.hashCode()
        result = 31 * result + checkedThumbIconColor.hashCode()
        result = 31 * result + checkedTrackColor.hashCode()
        result = 31 * result + checkedTrackBorderColor.hashCode()
        result = 31 * result + uncheckedContainerColor.hashCode()
        result = 31 * result + uncheckedContentColor.hashCode()
        result = 31 * result + uncheckedSecondaryContentColor.hashCode()
        result = 31 * result + uncheckedIconColor.hashCode()
        result = 31 * result + uncheckedThumbColor.hashCode()
        result = 31 * result + uncheckedTrackColor.hashCode()
        result = 31 * result + uncheckedTrackBorderColor.hashCode()
        result = 31 * result + disabledCheckedContainerColor.hashCode()
        result = 31 * result + disabledCheckedContentColor.hashCode()
        result = 31 * result + disabledCheckedSecondaryContentColor.hashCode()
        result = 31 * result + disabledCheckedIconColor.hashCode()
        result = 31 * result + disabledCheckedThumbColor.hashCode()
        result = 31 * result + disabledCheckedThumbIconColor.hashCode()
        result = 31 * result + disabledCheckedTrackColor.hashCode()
        result = 31 * result + disabledCheckedTrackBorderColor.hashCode()
        result = 31 * result + disabledUncheckedContainerColor.hashCode()
        result = 31 * result + disabledUncheckedContentColor.hashCode()
        result = 31 * result + disabledUncheckedSecondaryContentColor.hashCode()
        result = 31 * result + disabledUncheckedIconColor.hashCode()
        result = 31 * result + disabledUncheckedThumbColor.hashCode()
        result = 31 * result + disabledUncheckedTrackBorderColor.hashCode()
        return result
    }
}
