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

package androidx.compose.material3

import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.tokens.NavigationBarHorizontalItemTokens
import androidx.compose.material3.tokens.NavigationBarTokens
import androidx.compose.material3.tokens.NavigationBarVerticalItemTokens
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Material Design floating navigation bar item.
 *
 * A selectable navigation destination whose active indicator encloses its entire content (icon and
 * label) and expands to fill minimum size constraints. At least one of [icon] or [label] should be
 * provided.
 *
 * The [FloatingNavigationBarItem] supports two icon positions controlled by [iconPosition].
 * [NavigationItemIconPosition.Top] displays the icon above the label, and
 * [NavigationItemIconPosition.Start] displays the icon to the start of the label.
 *
 * @param selected whether this item is selected
 * @param onClick called when this item is clicked
 * @param modifier the [Modifier] to be applied to this item
 * @param enabled controls the enabled state of this item. When `false`, this component does not
 *   respond to user input and appears visually disabled and disabled to accessibility services
 * @param icon optional icon for this item, typically an [Icon]. When [label] is `null`, provide a
 *   non-null `contentDescription` on the icon for accessibility. When [label] is provided, use
 *   `contentDescription = null` on decorative icons to avoid redundant announcements
 * @param label optional text label for this item
 * @param iconPosition the [NavigationItemIconPosition] for this item's icon
 * @param colors [NavigationItemColors] used to resolve the colors for this item in different
 *   states. See [FloatingNavigationBarItemDefaults.colors]
 * @param interactionSource optional hoisted [MutableInteractionSource] for observing and emitting
 *   [Interaction]s for this item. If `null`, interactions still happen internally
 *
 * @material3expressive
 */
@Composable
public fun FloatingNavigationBarItem(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: @Composable (() -> Unit)? = null,
    label: @Composable (() -> Unit)? = null,
    iconPosition: NavigationItemIconPosition = NavigationItemIconPosition.Top,
    colors: NavigationItemColors = FloatingNavigationBarItemDefaults.colors(),
    interactionSource: MutableInteractionSource? = null,
) {
    @Suppress("NAME_SHADOWING")
    val interactionSource = interactionSource ?: remember { MutableInteractionSource() }
    val isIconPositionTop = iconPosition == NavigationItemIconPosition.Top

    FullIndicatorNavigationItem(
        selected = selected,
        onClick = onClick,
        icon = icon,
        labelTextStyle =
            if (isIconPositionTop) {
                NavigationBarVerticalItemTokens.LabelTextFont.value
            } else {
                NavigationBarHorizontalItemTokens.LabelTextFont.value
            },
        indicatorShape = NavigationBarTokens.ItemActiveIndicatorShape.value,
        indicatorPadding =
            if (isIconPositionTop) {
                FloatingNavigationBarItemTopIconIndicatorPadding
            } else {
                FloatingNavigationBarItemStartIconIndicatorPadding
            },
        topIconToLabelVerticalPadding = FloatingNavigationBarItemTokens.TopIconToLabelSpacing,
        startIconToLabelHorizontalPadding = FloatingNavigationBarItemTokens.StartIconToLabelSpacing,
        topIconItemPadding = PaddingValues.Zero,
        startIconItemPadding = PaddingValues.Zero,
        textColor = colors.textColor(selected, enabled, isIconPositionTop),
        iconColor = colors.iconColor(selected, enabled),
        indicatorColor = colors.selectedIndicatorColor,
        modifier = modifier,
        enabled = enabled,
        label = label,
        iconPosition = iconPosition,
        interactionSource = interactionSource,
        minWidth = FloatingNavigationBarItemTokens.ActiveIndicatorMinWidth,
        minHeight = FloatingNavigationBarItemTokens.ActiveIndicatorHeight,
    )
}

/** Holds default values for [FloatingNavigationBarItem]. */
public object FloatingNavigationBarItemDefaults {

    /** Creates a [NavigationItemColors] with the default colors for [FloatingNavigationBarItem]. */
    @Composable
    public fun colors(): NavigationItemColors =
        MaterialTheme.colorScheme.defaultFloatingNavigationBarItemColors

    /**
     * Creates a [NavigationItemColors] with the provided colors for [FloatingNavigationBarItem].
     *
     * @param selectedIconColor color to use for the icon when the item is selected
     * @param selectedTextColor color to use for the text label when the item is selected
     * @param selectedIndicatorColor color to use for the indicator when the item is selected
     * @param unselectedIconColor color to use for the icon when the item is unselected
     * @param unselectedTextColor color to use for the text label when the item is unselected
     * @param disabledIconColor color to use for the icon when the item is disabled
     * @param disabledTextColor color to use for the text label when the item is disabled
     * @return the resulting [NavigationItemColors] used for [FloatingNavigationBarItem]
     */
    @Composable
    public fun colors(
        selectedIconColor: Color = Color.Unspecified,
        selectedTextColor: Color = Color.Unspecified,
        selectedIndicatorColor: Color = Color.Unspecified,
        unselectedIconColor: Color = Color.Unspecified,
        unselectedTextColor: Color = Color.Unspecified,
        disabledIconColor: Color = Color.Unspecified,
        disabledTextColor: Color = Color.Unspecified,
    ): NavigationItemColors =
        MaterialTheme.colorScheme.defaultFloatingNavigationBarItemColors.copy(
            selectedIconColor = selectedIconColor,
            selectedTextColorTopIconPosition = selectedTextColor,
            selectedTextColorStartIconPosition = selectedTextColor,
            selectedIndicatorColor = selectedIndicatorColor,
            unselectedIconColor = unselectedIconColor,
            unselectedTextColor = unselectedTextColor,
            disabledIconColor = disabledIconColor,
            disabledTextColor = disabledTextColor,
        )

    internal val ColorScheme.defaultFloatingNavigationBarItemColors: NavigationItemColors
        get() {
            return defaultFloatingNavigationBarItemColorsCached
                ?: NavigationItemColors(
                        selectedIconColor = fromToken(NavigationBarTokens.ItemActiveIconColor),
                        // TODO: Replace with the correct token once it is available in
                        // NavigationBarTokens
                        selectedTextColorTopIconPosition =
                            fromToken(NavigationBarTokens.ItemActiveIconColor),
                        selectedTextColorStartIconPosition =
                            fromToken(NavigationBarTokens.ItemActiveIconColor),
                        selectedIndicatorColor =
                            fromToken(NavigationBarTokens.ItemActiveIndicatorColor),
                        unselectedIconColor = fromToken(NavigationBarTokens.ItemInactiveIconColor),
                        unselectedTextColor =
                            fromToken(NavigationBarTokens.ItemInactiveLabelTextColor),
                        disabledIconColor =
                            fromToken(NavigationBarTokens.ItemInactiveIconColor)
                                .copy(alpha = DisabledAlpha),
                        disabledTextColor =
                            fromToken(NavigationBarTokens.ItemInactiveLabelTextColor)
                                .copy(alpha = DisabledAlpha),
                    )
                    .also { defaultFloatingNavigationBarItemColorsCached = it }
        }
}

private val FloatingNavigationBarItemTopIconIndicatorPadding: PaddingValues =
    PaddingValues(
        horizontal = FloatingNavigationBarItemTokens.TopIconActiveIndicatorHorizontalPadding,
        vertical = FloatingNavigationBarItemTokens.ActiveIndicatorVerticalPadding,
    )

private val FloatingNavigationBarItemStartIconIndicatorPadding: PaddingValues =
    PaddingValues(
        horizontal = FloatingNavigationBarItemTokens.StartIconActiveIndicatorHorizontalPadding,
        vertical = FloatingNavigationBarItemTokens.ActiveIndicatorVerticalPadding,
    )

internal object FloatingNavigationBarItemTokens {
    inline val ActiveIndicatorHeight: Dp
        get() = 56.0.dp

    inline val ActiveIndicatorMinWidth: Dp
        get() = 72.0.dp

    inline val ActiveIndicatorVerticalPadding: Dp
        get() = 4.0.dp

    inline val TopIconActiveIndicatorHorizontalPadding: Dp
        get() = 16.0.dp

    inline val StartIconActiveIndicatorHorizontalPadding: Dp
        get() = 20.0.dp

    inline val TopIconToLabelSpacing: Dp
        get() = 0.0.dp

    inline val StartIconToLabelSpacing: Dp
        get() = 4.0.dp
}
