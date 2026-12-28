/*
 * Copyright 2022 The Android Open Source Project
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

import androidx.collection.IntList
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.internal.MenuPosition
import androidx.compose.material3.internal.MenuPosition.bottomToAnchorBottom
import androidx.compose.material3.internal.MenuPosition.bottomToAnchorTop
import androidx.compose.material3.internal.MenuPosition.bottomToWindowBottom
import androidx.compose.material3.internal.MenuPosition.centerToAnchorTop
import androidx.compose.material3.internal.MenuPosition.endToAnchorEnd
import androidx.compose.material3.internal.MenuPosition.endToAnchorStart
import androidx.compose.material3.internal.MenuPosition.leftToWindowLeft
import androidx.compose.material3.internal.MenuPosition.rightToWindowRight
import androidx.compose.material3.internal.MenuPosition.startToAnchorEnd
import androidx.compose.material3.internal.MenuPosition.startToAnchorStart
import androidx.compose.material3.internal.MenuPosition.topToAnchorBottom
import androidx.compose.material3.internal.MenuPosition.topToAnchorTop
import androidx.compose.material3.internal.MenuPosition.topToWindowTop
import androidx.compose.material3.internal.rememberAnimatedShape
import androidx.compose.material3.tokens.ListTokens
import androidx.compose.material3.tokens.MotionSchemeKeyTokens
import androidx.compose.material3.tokens.SegmentedMenuTokens
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.jvm.JvmName
import kotlin.math.max
import kotlin.math.min

/**
 * [Material Design dropdown menu](https://m3.material.io/components/menus/overview)
 *
 * Menus display a list of choices on a temporary surface. They appear when users interact with a
 * button, action, or other control.
 *
 * ![Dropdown menu
 * image](https://developer.android.com/images/reference/androidx/compose/material3/menu.png)
 *
 * A [DropdownMenu] behaves similarly to a [Popup], and will use the position of the parent layout
 * to position itself on screen. Commonly a [DropdownMenu] will be placed in a [Box] with a sibling
 * that will be used as the 'anchor'. Note that a [DropdownMenu] by itself will not take up any
 * space in a layout, as the menu is displayed in a separate window, on top of other content.
 *
 * The [content] of a [DropdownMenu] will typically be [DropdownMenuItem]s, as well as custom
 * content. Using [DropdownMenuItem]s will result in a menu that matches the Material specification
 * for menus. Also note that the [content] is placed inside a scrollable [Column], so using a
 * [androidx.compose.foundation.lazy.LazyColumn] as the root layout inside [content] is unsupported.
 *
 * [onDismissRequest] will be called when the menu should close - for example when there is a tap
 * outside the menu, or when the back key is pressed.
 *
 * [DropdownMenu] changes its positioning depending on the available space, always trying to be
 * fully visible. Depending on layout direction, first it will try to align its start to the start
 * of its parent, then its end to the end of its parent, and then to the edge of the window.
 * Vertically, it will try to align its top to the bottom of its parent, then its bottom to top of
 * its parent, and then to the edge of the window.
 *
 * An [offset] can be provided to adjust the positioning of the menu for cases when the layout
 * bounds of its parent do not coincide with its visual bounds.
 *
 * Example usage:
 *
 * @sample androidx.compose.material3.samples.MenuSample
 *
 * Example usage with a [ScrollState] to control the menu items scroll position:
 *
 * @sample androidx.compose.material3.samples.MenuWithScrollStateSample
 * @param expanded whether the menu is expanded or not
 * @param onDismissRequest called when the user requests to dismiss the menu, such as by tapping
 *   outside the menu's bounds
 * @param modifier [Modifier] to be applied to the menu's content
 * @param offset [DpOffset] from the original position of the menu. The offset respects the
 *   [androidx.compose.ui.unit.LayoutDirection], so the offset's x position will be added in LTR and
 *   subtracted in RTL.
 * @param scrollState a [ScrollState] to used by the menu's content for items vertical scrolling
 * @param properties [PopupProperties] for further customization of this popup's behavior
 * @param shape the shape of the menu
 * @param containerColor the container color of the menu
 * @param tonalElevation when [containerColor] is [ColorScheme.surface], a translucent primary color
 *   overlay is applied on top of the container. A higher tonal elevation value will result in a
 *   darker color in light theme and lighter color in dark theme. See also: [Surface].
 * @param shadowElevation the elevation for the shadow below the menu
 * @param border the border to draw around the container of the menu. Pass `null` for no border.
 * @param content the content of this dropdown menu, typically a [DropdownMenuItem]
 */
@Composable
public expect fun DropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    scrollState: ScrollState = rememberScrollState(),
    properties: PopupProperties = MenuDefaults.DefaultMenuProperties,
    shape: Shape = MenuDefaults.shape,
    containerColor: Color = MenuDefaults.containerColor,
    tonalElevation: Dp = MenuDefaults.TonalElevation,
    shadowElevation: Dp = MenuDefaults.ShadowElevation,
    border: BorderStroke? = null,
    content: @Composable ColumnScope.() -> Unit,
)

/**
 * [Material Design dropdown menu](https://m3.material.io/components/menus/overview)
 *
 * A [Popup] that provides the foundation for building a custom menu.
 *
 * ![Dropdown menu
 * image](https://developer.android.com/images/reference/androidx/compose/material3/exposed-dropdown-menu-selectable-items.png)
 *
 * This composable provides the [Popup] and layout behavior for a menu. This is useful for building
 * custom menus that require different content arrangements or styling than the default
 * [DropdownMenu].
 *
 * Example usage:
 *
 * @sample androidx.compose.material3.samples.GroupedMenuSample
 *
 * Example usage of cascading menus:
 *
 * @sample androidx.compose.material3.samples.MenuWithCascadingMenusSample
 * @param expanded whether the menu is expanded or not.
 * @param onDismissRequest called when the user requests to dismiss the menu, such as by tapping
 *   outside the menu's bounds.
 * @param modifier [Modifier] to be applied to the menu's content.
 * @param popupPositionProvider [DropdownMenuPopupPositionProvider] to be used to position the menu.
 * @param properties [PopupProperties] for further customization of this popup's behavior.
 * @param content the content of this dropdown menu.
 *
 * @material3expressive
 */
@Composable
public fun DropdownMenuPopup(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    popupPositionProvider: DropdownMenuPopupPositionProvider =
        MenuDefaults.rememberDropdownMenuPopupPositionProvider(MenuAnchorPosition.Below),
    properties: PopupProperties = MenuDefaults.DefaultMenuProperties,
    content: @Composable ColumnScope.() -> Unit,
) {
    val expandedState = remember { MutableTransitionState(false) }
    expandedState.targetState = expanded
    if (expandedState.currentState || expandedState.targetState) {
        DropdownMenuPopupImpl(
            onDismissRequest = onDismissRequest,
            popupPositionProvider = popupPositionProvider,
            properties = properties,
            content = {
                DropdownMenuPopupContent(
                    modifier = modifier,
                    expandedState = expandedState,
                    transformOrigin = { popupPositionProvider.transformOrigin },
                    content = content,
                )
            },
        )
    }
}

/**
 * [Material Design dropdown menu](https://m3.material.io/components/menus/overview)
 *
 * A composable for creating a visually distinct group within a [DropdownMenuPopup].
 *
 * This component adds additional styling to [content]. It's used to group related menu items.
 *
 * ![Dropdown menu
 * image](https://developer.android.com/images/reference/androidx/compose/material3/exposed-dropdown-menu-selectable-items.png)
 *
 * Example usage:
 *
 * @sample androidx.compose.material3.samples.GroupedMenuSample
 *
 * Example usage of cascading menus:
 *
 * @sample androidx.compose.material3.samples.MenuWithCascadingMenusSample
 * @param shapes the [MenuGroupShapes] of the menu group. The shapes provided should be determined
 *   by the number of groups in the menu as well as the group's position in the menu. There is a
 *   convenience function that can be used to easily determine the shape to be used at
 *   [MenuDefaults.groupShape]
 * @param modifier [Modifier] to be applied to this menu group.
 * @param containerColor the container color of the menu group. There are two predefined container
 *   colors at [MenuDefaults.groupStandardContainerColor] and
 *   [MenuDefaults.groupVibrantContainerColor] which you can use.
 * @param tonalElevation when [containerColor] is [ColorScheme.surface], a translucent primary color
 *   overlay is applied on top of the container. A higher tonal elevation value will result in a
 *   darker color in light theme and lighter color in dark theme. See also: [Surface].
 * @param shadowElevation the elevation for the shadow below the menu group.
 * @param border the border to draw around the container of the menu group.
 * @param contentPadding the padding applied to the content of this menu group.
 * @param interactionSource an optional hoisted [MutableInteractionSource] for observing and
 *   emitting [Interaction]s for this menu group. This is currently only used for hover
 *   interactions.
 * @param content the content of this menu group, typically [DropdownMenuItem]s.
 *
 * @material3expressive
 */
@Composable
public fun DropdownMenuGroup(
    shapes: MenuGroupShapes,
    modifier: Modifier = Modifier,
    containerColor: Color = MenuDefaults.groupStandardContainerColor,
    tonalElevation: Dp = MenuDefaults.TonalElevation,
    shadowElevation: Dp = MenuDefaults.ShadowElevation,
    border: BorderStroke? = null,
    contentPadding: PaddingValues = MenuDefaults.DropdownMenuGroupContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    @Suppress("NAME_SHADOWING")
    val interactionSource = interactionSource ?: remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    var hasBeenHovered by remember { mutableStateOf(false) }
    if (hovered) {
        hasBeenHovered = true
    }

    val morphSpec = MotionSchemeKeyTokens.FastSpatial.value<Float>()
    val groupShape = shapeByInteraction(shapes, hasBeenHovered, hovered, morphSpec)

    Surface(
        modifier = Modifier.hoverable(interactionSource = interactionSource),
        shape = groupShape,
        color = containerColor,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        border = border,
    ) {
        Column(modifier = modifier.padding(contentPadding), content = content)
    }
}

/**
 * [Material Design dropdown menu](https://m3.material.io/components/menus/overview)
 *
 * Menus display a list of choices on a temporary surface. They appear when users interact with a
 * button, action, or other control.
 *
 * ![Dropdown menu
 * image](https://developer.android.com/images/reference/androidx/compose/material3/menu.png)
 *
 * Example usage:
 *
 * @sample androidx.compose.material3.samples.MenuSample
 * @param text text of the menu item
 * @param onClick called when this menu item is clicked
 * @param modifier the [Modifier] to be applied to this menu item
 * @param leadingIcon optional leading icon to be displayed at the beginning of the item's text
 * @param trailingIcon optional trailing icon to be displayed at the end of the item's text. This
 *   trailing icon slot can also accept [Text] to indicate a keyboard shortcut.
 * @param enabled controls the enabled state of this menu item. When `false`, this component will
 *   not respond to user input, and it will appear visually disabled and disabled to accessibility
 *   services.
 * @param colors [MenuItemColors] that will be used to resolve the colors used for this menu item in
 *   different states. See [MenuDefaults.itemColors].
 * @param contentPadding the padding applied to the content of this menu item
 * @param interactionSource an optional hoisted [MutableInteractionSource] for observing and
 *   emitting [Interaction]s for this menu item. You can use this to change the menu item's
 *   appearance or preview the menu item in different states. Note that if `null` is provided,
 *   interactions will still happen internally.
 */
@Composable
public expect fun DropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
    colors: MenuItemColors = MenuDefaults.itemColors(),
    contentPadding: PaddingValues = MenuDefaults.DropdownMenuItemContentPadding,
    interactionSource: MutableInteractionSource? = null,
)

/**
 * [Material Design dropdown menu](https://m3.material.io/components/menus/overview)
 *
 * Menus display a list of choices on a temporary surface. They appear when users interact with a
 * button, action, or other control.
 *
 * ![Dropdown menu
 * image](https://developer.android.com/images/reference/androidx/compose/material3/exposed-dropdown-menu-selectable-items.png)
 *
 * Example usage:
 *
 * @sample androidx.compose.material3.samples.GroupedMenuSample
 * @param onClick called when this menu item is clicked
 * @param text text of the menu item.
 * @param shape [Shape] of this menu item. The shapes provided should be determined by the number of
 *   items in the group or menu as well as the item's position in the menu. Please use
 *   [MenuDefaults.leadingItemShape] for the first item in a list, [MenuDefaults.middleItemShape]
 *   for the middle items in a list, and [MenuDefaults.trailingItemShape] for the last item in a
 *   list.
 * @param modifier the [Modifier] to be applied to this menu item.
 * @param leadingIcon optional leading icon to be displayed when the item is unchecked.
 * @param trailingContent optional trailing content to be displayed at the end of the item's text.
 * @param supportingText optional supporting text of the menu item.
 * @param enabled controls the enabled state of this menu item. When `false`, this component will
 *   not respond to user input.
 * @param colors [MenuItemColors] that will be used to resolve the colors for this menu item. Please
 *   see [MenuDefaults.itemColors].
 * @param horizontalArrangement the horizontal arrangement of the menu item's children.
 * @param contentPadding the padding applied to the content of this menu item.
 * @param interactionSource an optional hoisted [MutableInteractionSource] for observing and
 *   emitting [Interaction]s for this menu item.
 *
 * @material3expressive
 */
@Composable
public fun DropdownMenuItem(
    onClick: () -> Unit,
    text: @Composable () -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingContent: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
    colors: MenuItemColors = MenuDefaults.itemColors(),
    horizontalArrangement: Arrangement.Horizontal =
        MenuDefaults.DropdownMenuItemHorizontalArrangement,
    contentPadding: PaddingValues = MenuDefaults.DropdownMenuSelectableItemContentPadding,
    interactionSource: MutableInteractionSource? = null,
) {
    DropdownMenuItemContent(
        text = text,
        selected = null,
        onClick = onClick,
        modifier = modifier.semantics { role = Role.Button },
        supportingText = supportingText,
        leadingIcon = leadingIcon,
        trailingContent = trailingContent,
        selectedLeadingIcon = null,
        enabled = enabled,
        colors = colors,
        shapes = MenuDefaults.itemShapes(shape = shape),
        horizontalArrangement = horizontalArrangement,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
    )
}

/**
 * [Material Design dropdown menu](https://m3.material.io/components/menus/overview)
 *
 * Menus display a list of choices on a temporary surface. They appear when users interact with a
 * button, action, or other control.
 *
 * A menu item that changes its styling depending on the [checked] state.
 *
 * This composable is suitable for menu items that represent an on/off setting, behaving like a
 * checkbox or switch within the menu.
 *
 * ![Dropdown menu
 * image](https://developer.android.com/images/reference/androidx/compose/material3/exposed-dropdown-menu-selectable-items.png)
 *
 * Example usage:
 *
 * @sample androidx.compose.material3.samples.GroupedMenuSample
 * @param checked whether this menu item is currently checked.
 * @param onCheckedChange called when this menu item is clicked, with the new checked state.
 * @param text text of the menu item.
 * @param shapes [MenuItemShapes] that will be used to resolve the shapes for this menu item. The
 *   shape of this item is determined by the value of [checked]. The shapes provided should be
 *   determined by the number of items in the group or menu as well as the item's position in the
 *   menu. There is a convenience function that can be used to easily determine the shape to be used
 *   at [MenuDefaults.itemShape]
 * @param modifier the [Modifier] to be applied to this menu item.
 * @param leadingIcon optional leading icon to be displayed when the item is unchecked.
 * @param checkedLeadingIcon optional leading icon to be displayed when the item is checked.
 * @param trailingContent optional trailing content to be displayed at the end of the item's text.
 * @param supportingText optional supporting text of the menu item.
 * @param enabled controls the enabled state of this menu item. When `false`, this component will
 *   not respond to user input.
 * @param colors [SelectableMenuItemColors] that will be used to resolve the colors for this menu
 *   item. There are two predefined [SelectableMenuItemColors] at
 *   [MenuDefaults.selectableItemColors] and [MenuDefaults.selectableItemVibrantColors] which you
 *   can use or modify.
 * @param horizontalArrangement the horizontal arrangement of the menu item's children.
 * @param contentPadding the padding applied to the content of this menu item.
 * @param interactionSource an optional hoisted [MutableInteractionSource] for observing and
 *   emitting [Interaction]s for this menu item.
 *
 * @material3expressive
 */
@Composable
public fun CheckableDropdownMenuItem(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    text: @Composable () -> Unit,
    shapes: MenuItemShapes,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null,
    checkedLeadingIcon: @Composable (() -> Unit)? = null,
    trailingContent: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
    colors: SelectableMenuItemColors = MenuDefaults.selectableItemColors(),
    horizontalArrangement: Arrangement.Horizontal =
        MenuDefaults.DropdownMenuItemHorizontalArrangement,
    contentPadding: PaddingValues = MenuDefaults.DropdownMenuSelectableItemContentPadding,
    interactionSource: MutableInteractionSource? = null,
) {
    DropdownMenuItemContent(
        text = text,
        selected = checked,
        onClick = { onCheckedChange(!checked) },
        modifier = modifier.semantics { role = Role.Checkbox },
        supportingText = supportingText,
        leadingIcon = leadingIcon,
        trailingContent = trailingContent,
        selectedLeadingIcon = checkedLeadingIcon,
        enabled = enabled,
        colors = colors,
        shapes = shapes,
        horizontalArrangement = horizontalArrangement,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
    )
}

/**
 * [Material Design dropdown menu](https://m3.material.io/components/menus/overview)
 *
 * Menus display a list of choices on a temporary surface. They appear when users interact with a
 * button, action, or other control.
 *
 * A menu item that changes its styling depending on the [checked] state.
 *
 * This composable is suitable for menu items that represent an on/off setting, behaving like a
 * checkbox or switch within the menu.
 *
 * ![Dropdown menu
 * image](https://developer.android.com/images/reference/androidx/compose/material3/exposed-dropdown-menu-selectable-items.png)
 *
 * Example usage:
 *
 * @sample androidx.compose.material3.samples.GroupedMenuSample
 * @param checked whether this menu item is currently checked.
 * @param onCheckedChange called when this menu item is clicked, with the new checked state.
 * @param text text of the menu item.
 * @param shapes [MenuItemShapes] that will be used to resolve the shapes for this menu item. The
 *   shape of this item is determined by the value of [checked]. The shapes provided should be
 *   determined by the number of items in the group or menu as well as the item's position in the
 *   menu. Please use [MenuDefaults.leadingItemShape] for the first item in a list,
 *   [MenuDefaults.middleItemShape] for the middle items in a list, and
 *   [MenuDefaults.trailingItemShape] for the last item in a list.
 * @param modifier the [Modifier] to be applied to this menu item.
 * @param leadingIcon optional leading icon to be displayed when the item is unchecked.
 * @param checkedLeadingIcon optional leading icon to be displayed when the item is checked.
 * @param trailingContent optional trailing content to be displayed at the end of the item's text.
 * @param supportingText optional supporting text of the menu item.
 * @param enabled controls the enabled state of this menu item. When `false`, this component will
 *   not respond to user input.
 * @param colors [SelectableMenuItemColors] that will be used to resolve the colors for this menu
 *   item. There are two predefined [SelectableMenuItemColors] at
 *   [MenuDefaults.selectableItemColors] and [MenuDefaults.selectableItemVibrantColors] which you
 *   can use or modify.
 * @param horizontalArrangement the horizontal arrangement of the menu item's children.
 * @param contentPadding the padding applied to the content of this menu item.
 * @param interactionSource an optional hoisted [MutableInteractionSource] for observing and
 *   emitting [Interaction]s for this menu item.
 *
 * @material3expressive
 */
@Deprecated(
    message = "Use CheckableDropdownMenuItem instead.",
    replaceWith =
        ReplaceWith(
            "CheckableDropdownMenuItem(checked = checked, onCheckedChange = onCheckedChange, text = text, shapes = shapes, modifier = modifier, leadingIcon = leadingIcon, checkedLeadingIcon = checkedLeadingIcon, trailingContent = trailingContent, supportingText = supportingText, enabled = enabled, colors = colors, horizontalArrangement = horizontalArrangement, contentPadding = contentPadding, interactionSource = interactionSource)"
        ),
    level = DeprecationLevel.HIDDEN,
)
@ExperimentalMaterial3ExpressiveApi
@JvmName("DropdownMenuItemChecked")
@Composable
public fun DropdownMenuItem(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    text: @Composable () -> Unit,
    shapes: MenuItemShapes,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null,
    checkedLeadingIcon: @Composable (() -> Unit)? = null,
    trailingContent: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
    colors: SelectableMenuItemColors = MenuDefaults.selectableItemColors(),
    horizontalArrangement: Arrangement.Horizontal =
        MenuDefaults.DropdownMenuItemHorizontalArrangement,
    contentPadding: PaddingValues = MenuDefaults.DropdownMenuSelectableItemContentPadding,
    interactionSource: MutableInteractionSource? = null,
) {
    DropdownMenuItemContent(
        text = text,
        selected = checked,
        onClick = { onCheckedChange(!checked) },
        modifier = modifier.semantics { role = Role.Checkbox },
        supportingText = supportingText,
        leadingIcon = leadingIcon,
        trailingContent = trailingContent,
        selectedLeadingIcon = checkedLeadingIcon,
        enabled = enabled,
        colors = colors,
        shapes = shapes,
        horizontalArrangement = horizontalArrangement,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
    )
}

/**
 * [Material Design dropdown menu](https://m3.material.io/components/menus/overview)
 *
 * Menus display a list of choices on a temporary surface. They appear when users interact with a
 * button, action, or other control.
 *
 * A menu item that changes its styling depending on the [checked] state.
 *
 * This composable is suitable for menu items that represent an on/off setting, behaving like a
 * checkbox or switch within the menu.
 *
 * ![Dropdown menu
 * image](https://developer.android.com/images/reference/androidx/compose/material3/exposed-dropdown-menu-selectable-items.png)
 *
 * Example usage:
 *
 * @sample androidx.compose.material3.samples.GroupedMenuSample
 * @param checked whether this menu item is currently checked
 * @param onCheckedChange called when this menu item is clicked, with the new checked state
 * @param text text of the menu item
 * @param shapes [MenuItemShapes] that will be used to resolve the shapes for this menu item
 * @param modifier the [Modifier] to be applied to this menu item
 * @param leadingIcon optional leading icon to be displayed when the item is unchecked
 * @param checkedLeadingIcon optional leading icon to be displayed when the item is checked
 * @param trailingIcon optional trailing icon to be displayed at the end of the item's text
 * @param supportingText optional supporting text of the menu item
 * @param enabled controls the enabled state of this menu item
 * @param colors [MenuItemColors] that will be used to resolve the colors for this menu item
 * @param horizontalArrangement the horizontal arrangement of the menu item's children
 * @param contentPadding the padding applied to the content of this menu item
 * @param interactionSource an optional hoisted [MutableInteractionSource] for observing and
 *   emitting [Interaction]s for this menu item
 *
 * @material3expressive
 */
@Deprecated("Maintained for binary compatibility.", level = DeprecationLevel.HIDDEN)
@JvmName("DropdownMenuItem")
@Composable
public fun DropdownMenuItemLegacy(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    text: @Composable () -> Unit,
    shapes: MenuItemShapes,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null,
    checkedLeadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
    colors: MenuItemColors = MenuDefaults.selectableItemColorsLegacy(),
    horizontalArrangement: Arrangement.Horizontal =
        MenuDefaults.DropdownMenuItemHorizontalArrangement,
    contentPadding: PaddingValues = MenuDefaults.DropdownMenuSelectableItemContentPadding,
    interactionSource: MutableInteractionSource? = null,
) {
    DropdownMenuItemContent(
        text = text,
        selected = checked,
        onClick = { onCheckedChange(!checked) },
        modifier = modifier.semantics { role = Role.Checkbox },
        supportingText = supportingText,
        leadingIcon = leadingIcon,
        trailingContent = trailingIcon,
        selectedLeadingIcon = checkedLeadingIcon,
        enabled = enabled,
        colors = colors,
        shapes = shapes,
        horizontalArrangement = horizontalArrangement,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
    )
}

/**
 * [Material Design dropdown menu](https://m3.material.io/components/menus/overview)
 *
 * Menus display a list of choices on a temporary surface. They appear when users interact with a
 * button, action, or other control.
 *
 * A menu item that changes its styling depending on the [selected] state.
 *
 * This composable is suitable for menu items that represent an on/off setting, behaving like a
 * radio button within the menu.
 *
 * ![Dropdown menu
 * image](https://developer.android.com/images/reference/androidx/compose/material3/exposed-dropdown-menu-selectable-items.png)
 *
 * Example usage:
 *
 * @sample androidx.compose.material3.samples.ExposedDropdownMenuSample
 * @param selected whether this menu item is currently selected.
 * @param onClick called when this menu item is clicked.
 * @param text text of the menu item.
 * @param shapes [MenuItemShapes] that will be used to resolve the shapes for this menu item. The
 *   shape of this item is determined by the value of [selected]. The shapes provided should be
 *   determined by the number of items in the group or menu as well as the item's position in the
 *   menu. There is a convenience function that can be used to easily determine the shape to be used
 *   at [MenuDefaults.itemShape]
 * @param modifier the [Modifier] to be applied to this menu item.
 * @param leadingIcon optional leading icon to be displayed when the item is unchecked.
 * @param selectedLeadingIcon optional leading icon to be displayed when the item is selected.
 * @param trailingContent optional trailing content to be displayed at the end of the item's text.
 * @param supportingText optional supporting text of the menu item.
 * @param enabled controls the enabled state of this menu item. When `false`, this component will
 *   not respond to user input.
 * @param colors [SelectableMenuItemColors] that will be used to resolve the colors for this menu
 *   item. There are two predefined [SelectableMenuItemColors] at
 *   [MenuDefaults.selectableItemColors] and [MenuDefaults.selectableItemVibrantColors] which you
 *   can use or modify.
 * @param horizontalArrangement the horizontal arrangement of the menu item's children.
 * @param contentPadding the padding applied to the content of this menu item.
 * @param interactionSource an optional hoisted [MutableInteractionSource] for observing and
 *   emitting [Interaction]s for this menu item.
 *
 * @material3expressive
 */
@Composable
public fun SelectableDropdownMenuItem(
    selected: Boolean,
    onClick: () -> Unit,
    text: @Composable () -> Unit,
    shapes: MenuItemShapes,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null,
    selectedLeadingIcon: @Composable (() -> Unit)? = null,
    trailingContent: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
    colors: SelectableMenuItemColors = MenuDefaults.selectableItemColors(),
    horizontalArrangement: Arrangement.Horizontal =
        MenuDefaults.DropdownMenuItemHorizontalArrangement,
    contentPadding: PaddingValues = MenuDefaults.DropdownMenuSelectableItemContentPadding,
    interactionSource: MutableInteractionSource? = null,
) {
    DropdownMenuItemContent(
        text = text,
        selected = selected,
        onClick = onClick,
        modifier = modifier.semantics { role = Role.RadioButton },
        supportingText = supportingText,
        leadingIcon = leadingIcon,
        trailingContent = trailingContent,
        selectedLeadingIcon = selectedLeadingIcon,
        enabled = enabled,
        colors = colors,
        shapes = shapes,
        horizontalArrangement = horizontalArrangement,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
    )
}

/**
 * [Material Design dropdown menu](https://m3.material.io/components/menus/overview)
 *
 * Menus display a list of choices on a temporary surface. They appear when users interact with a
 * button, action, or other control.
 *
 * A menu item that changes its styling depending on the [selected] state.
 *
 * This composable is suitable for menu items that represent an on/off setting, behaving like a
 * radio button within the menu.
 *
 * ![Dropdown menu
 * image](https://developer.android.com/images/reference/androidx/compose/material3/exposed-dropdown-menu-selectable-items.png)
 *
 * Example usage:
 *
 * @sample androidx.compose.material3.samples.ExposedDropdownMenuSample
 * @param selected whether this menu item is currently selected.
 * @param onClick called when this menu item is clicked.
 * @param text text of the menu item.
 * @param shapes [MenuItemShapes] that will be used to resolve the shapes for this menu item. The
 *   shape of this item is determined by the value of [selected]. The shapes provided should be
 *   determined by the number of items in the group or menu as well as the item's position in the
 *   menu. Please use [MenuDefaults.leadingItemShape] for the first item in a list,
 *   [MenuDefaults.middleItemShape] for the middle items in a list, and
 *   [MenuDefaults.trailingItemShape] for the last item in a list.
 * @param modifier the [Modifier] to be applied to this menu item.
 * @param leadingIcon optional leading icon to be displayed when the item is unselected.
 * @param selectedLeadingIcon optional leading icon to be displayed when the item is selected.
 * @param trailingContent optional trailing content to be displayed at the end of the item's text.
 * @param supportingText optional supporting text of the menu item.
 * @param enabled controls the enabled state of this menu item. When `false`, this component will
 *   not respond to user input.
 * @param colors [SelectableMenuItemColors] that will be used to resolve the colors for this menu
 *   item. There are two predefined [SelectableMenuItemColors] at
 *   [MenuDefaults.selectableItemColors] and [MenuDefaults.selectableItemVibrantColors] which you
 *   can use or modify.
 * @param horizontalArrangement the horizontal arrangement of the menu item's children.
 * @param contentPadding the padding applied to the content of this menu item.
 * @param interactionSource an optional hoisted [MutableInteractionSource] for observing and
 *   emitting [Interaction]s for this menu item.
 *
 * @material3expressive
 */
@Deprecated(
    message = "Use SelectableDropdownMenuItem instead.",
    replaceWith =
        ReplaceWith(
            "SelectableDropdownMenuItem(selected = selected, onClick = onClick, text = text, shapes = shapes, modifier = modifier, leadingIcon = leadingIcon, selectedLeadingIcon = selectedLeadingIcon, trailingContent = trailingContent, supportingText = supportingText, enabled = enabled, colors = colors, horizontalArrangement = horizontalArrangement, contentPadding = contentPadding, interactionSource = interactionSource)"
        ),
    level = DeprecationLevel.HIDDEN,
)
@ExperimentalMaterial3ExpressiveApi
@JvmName("DropdownMenuItemSelected")
@Composable
public fun DropdownMenuItem(
    selected: Boolean,
    onClick: () -> Unit,
    text: @Composable () -> Unit,
    shapes: MenuItemShapes,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null,
    selectedLeadingIcon: @Composable (() -> Unit)? = null,
    trailingContent: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
    colors: SelectableMenuItemColors = MenuDefaults.selectableItemColors(),
    horizontalArrangement: Arrangement.Horizontal =
        MenuDefaults.DropdownMenuItemHorizontalArrangement,
    contentPadding: PaddingValues = MenuDefaults.DropdownMenuSelectableItemContentPadding,
    interactionSource: MutableInteractionSource? = null,
) {
    DropdownMenuItemContent(
        text = text,
        selected = selected,
        onClick = onClick,
        modifier = modifier.semantics { role = Role.RadioButton },
        supportingText = supportingText,
        leadingIcon = leadingIcon,
        trailingContent = trailingContent,
        selectedLeadingIcon = selectedLeadingIcon,
        enabled = enabled,
        colors = colors,
        shapes = shapes,
        horizontalArrangement = horizontalArrangement,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
    )
}

/**
 * [Material Design dropdown menu](https://m3.material.io/components/menus/overview)
 *
 * Menus display a list of choices on a temporary surface. They appear when users interact with a
 * button, action, or other control.
 *
 * A menu item that changes its styling depending on the [selected] state.
 *
 * This composable is suitable for menu items that represent an on/off setting, behaving like a
 * radio button within the menu.
 *
 * ![Dropdown menu
 * image](https://developer.android.com/images/reference/androidx/compose/material3/exposed-dropdown-menu-selectable-items.png)
 *
 * Example usage:
 *
 * @sample androidx.compose.material3.samples.ExposedDropdownMenuSample
 * @param selected whether this menu item is currently selected
 * @param onClick called when this menu item is clicked
 * @param text text of the menu item
 * @param shapes [MenuItemShapes] that will be used to resolve the shapes for this menu item
 * @param modifier the [Modifier] to be applied to this menu item
 * @param leadingIcon optional leading icon to be displayed when the item is unchecked
 * @param selectedLeadingIcon optional leading icon to be displayed when the item is selected
 * @param trailingIcon optional trailing icon to be displayed at the end of the item's text
 * @param supportingText optional supporting text of the menu item
 * @param enabled controls the enabled state of this menu item
 * @param colors [MenuItemColors] that will be used to resolve the colors for this menu item
 * @param horizontalArrangement the horizontal arrangement of the menu item's children
 * @param contentPadding the padding applied to the content of this menu item
 * @param interactionSource an optional hoisted [MutableInteractionSource] for observing and
 *   emitting [Interaction]s for this menu item
 *
 * @material3expressive
 */
@Deprecated("Maintained for binary compatibility.", level = DeprecationLevel.HIDDEN)
@JvmName("DropdownMenuItem")
@Composable
public fun DropdownMenuItemLegacy(
    selected: Boolean,
    onClick: () -> Unit,
    text: @Composable () -> Unit,
    shapes: MenuItemShapes,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null,
    selectedLeadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
    colors: MenuItemColors = MenuDefaults.selectableItemColorsLegacy(),
    horizontalArrangement: Arrangement.Horizontal =
        MenuDefaults.DropdownMenuItemHorizontalArrangement,
    contentPadding: PaddingValues = MenuDefaults.DropdownMenuSelectableItemContentPadding,
    interactionSource: MutableInteractionSource? = null,
) {
    DropdownMenuItemContent(
        text = text,
        selected = selected,
        onClick = onClick,
        modifier = modifier.semantics { role = Role.RadioButton },
        supportingText = supportingText,
        leadingIcon = leadingIcon,
        trailingContent = trailingIcon,
        selectedLeadingIcon = selectedLeadingIcon,
        enabled = enabled,
        colors = colors,
        shapes = shapes,
        horizontalArrangement = horizontalArrangement,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
    )
}

/**
 * Represents the text and icon colors used in a menu item at different states.
 *
 * @param textColor the text color of this [DropdownMenuItem] when enabled and unselected /
 *   unchecked.
 * @param leadingIconColor the leading icon color of this [DropdownMenuItem] when enabled and
 *   unselected / unchecked.
 * @param trailingIconColor the trailing icon color of this [DropdownMenuItem] when enabled and
 *   unselected / unchecked.
 * @param disabledTextColor the text color of this [DropdownMenuItem] when not enabled
 * @param disabledLeadingIconColor the leading icon color of this [DropdownMenuItem] when not
 *   enabled
 * @param disabledTrailingIconColor the trailing icon color of this [DropdownMenuItem] when not
 *   enabled
 * @constructor create an instance with arbitrary colors. See [MenuDefaults.itemColors] for the
 *   default colors used in a [DropdownMenuItem].
 */
@Immutable
public class MenuItemColors(
    public val textColor: Color,
    public val leadingIconColor: Color,
    public val trailingIconColor: Color,
    public val disabledTextColor: Color,
    public val disabledLeadingIconColor: Color,
    public val disabledTrailingIconColor: Color,
) {

    /** The container color of this menu item when enabled. */
    public var containerColor: Color = Color.Transparent
        internal set

    /** The container color of this menu item when not enabled. */
    public var disabledContainerColor: Color = Color.Transparent
        internal set

    /** The container color of this menu item when enabled and selected. */
    @Deprecated("Use SelectableMenuItemColors instead.")
    public val selectedContainerColor: Color
        get() = containerColor

    /** The text color of this menu item when enabled and selected. */
    @Deprecated("Use SelectableMenuItemColors instead.")
    public val selectedTextColor: Color
        get() = textColor

    /** The leading icon color of this menu item when enabled and selected. */
    @Deprecated("Use SelectableMenuItemColors instead.")
    public val selectedLeadingIconColor: Color
        get() = leadingIconColor

    /** The trailing icon color of this menu item when enabled and selected. */
    @Deprecated("Use SelectableMenuItemColors instead.")
    public val selectedTrailingIconColor: Color
        get() = trailingIconColor

    /** The trailing content color of this menu item when enabled and selected. */
    @Deprecated("Use SelectableMenuItemColors instead.")
    public val selectedTrailingContentColor: Color
        get() = trailingIconColor

    // Secondary constructor to initialize all 8 properties
    public constructor(
        textColor: Color,
        leadingIconColor: Color,
        trailingIconColor: Color,
        disabledTextColor: Color,
        disabledLeadingIconColor: Color,
        disabledTrailingIconColor: Color,
        containerColor: Color,
        disabledContainerColor: Color,
    ) : this(
        textColor = textColor,
        leadingIconColor = leadingIconColor,
        trailingIconColor = trailingIconColor,
        disabledTextColor = disabledTextColor,
        disabledLeadingIconColor = disabledLeadingIconColor,
        disabledTrailingIconColor = disabledTrailingIconColor,
    ) {
        this.containerColor = containerColor
        this.disabledContainerColor = disabledContainerColor
    }

    @Deprecated(
        "MenuItemColors no longer supports selected colors. Use SelectableMenuItemColors instead."
    )
    public constructor(
        textColor: Color = Color.Unspecified,
        leadingIconColor: Color = Color.Unspecified,
        trailingIconColor: Color = Color.Unspecified,
        disabledTextColor: Color = Color.Unspecified,
        disabledLeadingIconColor: Color = Color.Unspecified,
        disabledTrailingIconColor: Color = Color.Unspecified,
        selectedTextColor: Color = Color.Unspecified,
        selectedContainerColor: Color = Color.Unspecified,
        selectedLeadingIconColor: Color = Color.Unspecified,
        selectedTrailingIconColor: Color = Color.Unspecified,
    ) : this(
        textColor = textColor,
        leadingIconColor = leadingIconColor,
        trailingIconColor = trailingIconColor,
        disabledTextColor = disabledTextColor,
        disabledLeadingIconColor = disabledLeadingIconColor,
        disabledTrailingIconColor = disabledTrailingIconColor,
    )

    @Deprecated(
        "MenuItemColors no longer supports selected colors. Use SelectableMenuItemColors instead."
    )
    public constructor(
        textColor: Color,
        leadingIconColor: Color,
        trailingIconColor: Color,
        disabledTextColor: Color,
        disabledLeadingIconColor: Color,
        disabledTrailingIconColor: Color,
        containerColor: Color,
        disabledContainerColor: Color,
        selectedTextColor: Color,
        selectedContainerColor: Color,
        selectedLeadingIconColor: Color,
        selectedTrailingIconColor: Color,
    ) : this(
        textColor = textColor,
        leadingIconColor = leadingIconColor,
        trailingIconColor = trailingIconColor,
        disabledTextColor = disabledTextColor,
        disabledLeadingIconColor = disabledLeadingIconColor,
        disabledTrailingIconColor = disabledTrailingIconColor,
        containerColor = containerColor,
        disabledContainerColor = disabledContainerColor,
    )

    /**
     * Returns a copy of this MenuItemColors, optionally overriding some of the values. This uses
     * the [Color.Unspecified] to mean “use the value from the source”
     */
    @JvmName("copy-tNS2XkQ")
    @Deprecated("Maintained for binary compatibility.", level = DeprecationLevel.HIDDEN)
    public fun copy(
        textColor: Color = this.textColor,
        leadingIconColor: Color = this.leadingIconColor,
        trailingIconColor: Color = this.trailingIconColor,
        disabledTextColor: Color = this.disabledTextColor,
        disabledLeadingIconColor: Color = this.disabledLeadingIconColor,
        disabledTrailingIconColor: Color = this.disabledTrailingIconColor,
    ): MenuItemColors =
        copy(
            textColor = textColor,
            leadingIconColor = leadingIconColor,
            trailingIconColor = trailingIconColor,
            disabledTextColor = disabledTextColor,
            disabledLeadingIconColor = disabledLeadingIconColor,
            disabledTrailingIconColor = disabledTrailingIconColor,
        )

    /**
     * Returns a copy of this [MenuItemColors], optionally overriding some of the values. This uses
     * the [Color.Unspecified] to mean “use the value from the source”
     */
    @JvmName("copyNew")
    public fun copy(
        textColor: Color = this.textColor,
        containerColor: Color = this.containerColor,
        leadingIconColor: Color = this.leadingIconColor,
        trailingIconColor: Color = this.trailingIconColor,
        disabledTextColor: Color = this.disabledTextColor,
        disabledContainerColor: Color = this.disabledContainerColor,
        disabledLeadingIconColor: Color = this.disabledLeadingIconColor,
        disabledTrailingIconColor: Color = this.disabledTrailingIconColor,
    ): MenuItemColors =
        MenuItemColors(
            textColor = textColor.takeOrElse { this.textColor },
            leadingIconColor = leadingIconColor.takeOrElse { this.leadingIconColor },
            trailingIconColor = trailingIconColor.takeOrElse { this.trailingIconColor },
            disabledTextColor = disabledTextColor.takeOrElse { this.disabledTextColor },
            disabledLeadingIconColor =
                disabledLeadingIconColor.takeOrElse { this.disabledLeadingIconColor },
            disabledTrailingIconColor =
                disabledTrailingIconColor.takeOrElse { this.disabledTrailingIconColor },
            containerColor = containerColor.takeOrElse { this.containerColor },
            disabledContainerColor =
                disabledContainerColor.takeOrElse { this.disabledContainerColor },
        )

    /**
     * Returns a copy of this MenuItemColors, optionally overriding some of the values. This uses
     * the [Color.Unspecified] to mean “use the value from the source”
     */
    @JvmName("copySelectable")
    @Deprecated(
        "MenuItemColors no longer supports selected colors. Use SelectableMenuItemColors instead."
    )
    public fun copy(
        textColor: Color = this.textColor,
        containerColor: Color = this.containerColor,
        leadingIconColor: Color = this.leadingIconColor,
        trailingIconColor: Color = this.trailingIconColor,
        disabledTextColor: Color = this.disabledTextColor,
        disabledContainerColor: Color = this.disabledContainerColor,
        disabledLeadingIconColor: Color = this.disabledLeadingIconColor,
        disabledTrailingIconColor: Color = this.disabledTrailingIconColor,
        selectedTextColor: Color = Color.Unspecified,
        selectedContainerColor: Color = Color.Unspecified,
        selectedLeadingIconColor: Color = Color.Unspecified,
        selectedTrailingIconColor: Color = Color.Unspecified,
    ): MenuItemColors =
        copy(
            textColor = textColor,
            containerColor = containerColor,
            leadingIconColor = leadingIconColor,
            trailingIconColor = trailingIconColor,
            disabledTextColor = disabledTextColor,
            disabledContainerColor = disabledContainerColor,
            disabledLeadingIconColor = disabledLeadingIconColor,
            disabledTrailingIconColor = disabledTrailingIconColor,
        )

    /**
     * Represents the text color for a menu item, depending on its [enabled] state.
     *
     * @param enabled whether the menu item is enabled
     */
    @Stable
    internal fun textColor(enabled: Boolean): Color {
        return if (enabled) textColor else disabledTextColor
    }

    /**
     * Represents the leading icon color for a menu item, depending on its [enabled] state.
     *
     * @param enabled whether the menu item is enabled
     */
    @Stable
    internal fun leadingIconColor(enabled: Boolean): Color {
        return if (enabled) leadingIconColor else disabledLeadingIconColor
    }

    /**
     * Represents the trailing icon color for a menu item, depending on its [enabled] state.
     *
     * @param enabled whether the menu item is enabled
     */
    @Stable
    internal fun trailingIconColor(enabled: Boolean): Color {
        return if (enabled) trailingIconColor else disabledTrailingIconColor
    }

    /**
     * Represents the container color for a menu item, depending on its [enabled] state.
     *
     * @param enabled whether the menu item is enabled.
     */
    @Stable
    internal fun containerColor(enabled: Boolean): Color {
        return if (enabled) containerColor else disabledContainerColor
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || other !is MenuItemColors) return false

        if (textColor != other.textColor) return false
        if (containerColor != other.containerColor) return false
        if (leadingIconColor != other.leadingIconColor) return false
        if (trailingIconColor != other.trailingIconColor) return false
        if (disabledTextColor != other.disabledTextColor) return false
        if (disabledLeadingIconColor != other.disabledLeadingIconColor) return false
        if (disabledTrailingIconColor != other.disabledTrailingIconColor) return false
        if (disabledContainerColor != other.disabledContainerColor) return false

        return true
    }

    override fun hashCode(): Int {
        var result = textColor.hashCode()
        result = 31 * result + containerColor.hashCode()
        result = 31 * result + leadingIconColor.hashCode()
        result = 31 * result + trailingIconColor.hashCode()
        result = 31 * result + disabledTextColor.hashCode()
        result = 31 * result + disabledLeadingIconColor.hashCode()
        result = 31 * result + disabledTrailingIconColor.hashCode()
        result = 31 * result + disabledContainerColor.hashCode()
        return result
    }
}

/**
 * Represents the text, icon, and container colors used in a selectable [DropdownMenuItem] at
 * different states.
 *
 * When the item is disabled, disabled colors take priority over selected colors.
 *
 * @param textColor the text color of this menu item when enabled and unselected
 * @param containerColor the container color of this menu item when enabled and unselected
 * @param leadingIconColor the leading icon color of this menu item when enabled and unselected
 * @param trailingContentColor the trailing content color of this menu item when enabled and
 *   unselected
 * @param disabledTextColor the text color of this menu item when not enabled; takes priority if the
 *   item is both selected and disabled
 * @param disabledContainerColor the container color of this menu item when not enabled; takes
 *   priority if the item is both selected and disabled
 * @param disabledLeadingIconColor the leading icon color of this menu item when not enabled; takes
 *   priority if the item is both selected and disabled
 * @param disabledTrailingContentColor the trailing content color of this menu item when not
 *   enabled; takes priority if the item is both selected and disabled
 * @param selectedTextColor the text color of this menu item when enabled and selected
 * @param selectedContainerColor the container color of this menu item when enabled and selected
 * @param selectedLeadingIconColor the leading icon color of this menu item when enabled and
 *   selected
 * @param selectedTrailingContentColor the trailing content color of this menu item when enabled and
 *   selected
 */
@Immutable
public class SelectableMenuItemColors(
    public val textColor: Color,
    public val containerColor: Color,
    public val leadingIconColor: Color,
    public val trailingContentColor: Color,
    public val disabledTextColor: Color,
    public val disabledContainerColor: Color,
    public val disabledLeadingIconColor: Color,
    public val disabledTrailingContentColor: Color,
    public val selectedTextColor: Color,
    public val selectedContainerColor: Color,
    public val selectedLeadingIconColor: Color,
    public val selectedTrailingContentColor: Color,
) {
    /**
     * Returns a copy of this [SelectableMenuItemColors], optionally overriding some of the values.
     * This uses [Color.Unspecified] to mean “use the value from the source”.
     *
     * When the item is disabled, disabled colors take priority over selected colors.
     *
     * @param textColor the text color of this menu item when enabled and unselected
     * @param containerColor the container color of this menu item when enabled and unselected
     * @param leadingIconColor the leading icon color of this menu item when enabled and unselected
     * @param trailingContentColor the trailing content color of this menu item when enabled and
     *   unselected
     * @param disabledTextColor the text color of this menu item when not enabled; takes priority if
     *   the item is both selected and disabled
     * @param disabledContainerColor the container color of this menu item when not enabled; takes
     *   priority if the item is both selected and disabled
     * @param disabledLeadingIconColor the leading icon color of this menu item when not enabled;
     *   takes priority if the item is both selected and disabled
     * @param disabledTrailingContentColor the trailing content color of this menu item when not
     *   enabled; takes priority if the item is both selected and disabled
     * @param selectedTextColor the text color of this menu item when enabled and selected
     * @param selectedContainerColor the container color of this menu item when enabled and selected
     * @param selectedLeadingIconColor the leading icon color of this menu item when enabled and
     *   selected
     * @param selectedTrailingContentColor the trailing content color of this menu item when enabled
     *   and selected
     */
    public fun copy(
        textColor: Color = this.textColor,
        containerColor: Color = this.containerColor,
        leadingIconColor: Color = this.leadingIconColor,
        trailingContentColor: Color = this.trailingContentColor,
        disabledTextColor: Color = this.disabledTextColor,
        disabledContainerColor: Color = this.disabledContainerColor,
        disabledLeadingIconColor: Color = this.disabledLeadingIconColor,
        disabledTrailingContentColor: Color = this.disabledTrailingContentColor,
        selectedTextColor: Color = this.selectedTextColor,
        selectedContainerColor: Color = this.selectedContainerColor,
        selectedLeadingIconColor: Color = this.selectedLeadingIconColor,
        selectedTrailingContentColor: Color = this.selectedTrailingContentColor,
    ): SelectableMenuItemColors =
        SelectableMenuItemColors(
            textColor = textColor.takeOrElse { this.textColor },
            containerColor = containerColor.takeOrElse { this.containerColor },
            leadingIconColor = leadingIconColor.takeOrElse { this.leadingIconColor },
            trailingContentColor = trailingContentColor.takeOrElse { this.trailingContentColor },
            disabledTextColor = disabledTextColor.takeOrElse { this.disabledTextColor },
            disabledContainerColor =
                disabledContainerColor.takeOrElse { this.disabledContainerColor },
            disabledLeadingIconColor =
                disabledLeadingIconColor.takeOrElse { this.disabledLeadingIconColor },
            disabledTrailingContentColor =
                disabledTrailingContentColor.takeOrElse { this.disabledTrailingContentColor },
            selectedTextColor = selectedTextColor.takeOrElse { this.selectedTextColor },
            selectedContainerColor =
                selectedContainerColor.takeOrElse { this.selectedContainerColor },
            selectedLeadingIconColor =
                selectedLeadingIconColor.takeOrElse { this.selectedLeadingIconColor },
            selectedTrailingContentColor =
                selectedTrailingContentColor.takeOrElse { this.selectedTrailingContentColor },
        )

    /**
     * Represents the text color for a selectable menu item, depending on its [enabled] and
     * [selected] state.
     *
     * @param enabled whether the menu item is enabled
     * @param selected whether the menu item is selected
     */
    @Stable
    internal fun textColor(enabled: Boolean, selected: Boolean): Color {
        return if (enabled) {
            if (selected) {
                selectedTextColor
            } else {
                textColor
            }
        } else {
            disabledTextColor
        }
    }

    /**
     * Represents the leading icon color for a selectable menu item, depending on its [enabled] and
     * [selected] state.
     *
     * @param enabled whether the menu item is enabled
     * @param selected whether the menu item is selected
     */
    @Stable
    internal fun leadingIconColor(enabled: Boolean, selected: Boolean): Color {
        return if (enabled) {
            if (selected) {
                selectedLeadingIconColor
            } else {
                leadingIconColor
            }
        } else {
            disabledLeadingIconColor
        }
    }

    /**
     * Represents the trailing content color for a selectable menu item, depending on its [enabled]
     * and [selected] state.
     *
     * @param enabled whether the menu item is enabled
     * @param selected whether the menu item is selected
     */
    @Stable
    internal fun trailingContentColor(enabled: Boolean, selected: Boolean): Color {
        return if (enabled) {
            if (selected) {
                selectedTrailingContentColor
            } else {
                trailingContentColor
            }
        } else {
            disabledTrailingContentColor
        }
    }

    /**
     * Represents the container color for a selectable menu item, depending on its [enabled] and
     * [selected] state.
     *
     * @param enabled whether the menu item is enabled
     * @param selected whether the menu item is selected
     */
    @Stable
    internal fun containerColor(enabled: Boolean, selected: Boolean): Color {
        return if (enabled) {
            if (selected) {
                selectedContainerColor
            } else {
                containerColor
            }
        } else {
            disabledContainerColor
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || other !is SelectableMenuItemColors) return false

        if (textColor != other.textColor) return false
        if (containerColor != other.containerColor) return false
        if (leadingIconColor != other.leadingIconColor) return false
        if (trailingContentColor != other.trailingContentColor) return false
        if (disabledTextColor != other.disabledTextColor) return false
        if (disabledContainerColor != other.disabledContainerColor) return false
        if (disabledLeadingIconColor != other.disabledLeadingIconColor) return false
        if (disabledTrailingContentColor != other.disabledTrailingContentColor) return false
        if (selectedTextColor != other.selectedTextColor) return false
        if (selectedContainerColor != other.selectedContainerColor) return false
        if (selectedLeadingIconColor != other.selectedLeadingIconColor) return false
        if (selectedTrailingContentColor != other.selectedTrailingContentColor) return false

        return true
    }

    override fun hashCode(): Int {
        var result = textColor.hashCode()
        result = 31 * result + containerColor.hashCode()
        result = 31 * result + leadingIconColor.hashCode()
        result = 31 * result + trailingContentColor.hashCode()
        result = 31 * result + disabledTextColor.hashCode()
        result = 31 * result + disabledContainerColor.hashCode()
        result = 31 * result + disabledLeadingIconColor.hashCode()
        result = 31 * result + disabledTrailingContentColor.hashCode()
        result = 31 * result + selectedTextColor.hashCode()
        result = 31 * result + selectedContainerColor.hashCode()
        result = 31 * result + selectedLeadingIconColor.hashCode()
        result = 31 * result + selectedTrailingContentColor.hashCode()
        return result
    }
}

/**
 * Represents the shapes used for a [DropdownMenuItem] in its various states.
 *
 * @param shape the [Shape] to use when the item is unselected.
 * @param selectedShape the [Shape] to use when the item is selected.
 */
@Immutable
public class MenuItemShapes(public val shape: Shape, public val selectedShape: Shape) {
    /** Returns a copy of this [MenuItemShapes], optionally overriding some of the values. */
    public fun copy(
        shape: Shape? = this.shape,
        selectedShape: Shape? = this.selectedShape,
    ): MenuItemShapes =
        MenuItemShapes(
            shape = shape.takeOrElse { this.shape },
            selectedShape = selectedShape.takeOrElse { this.selectedShape },
        )

    internal fun Shape?.takeOrElse(block: () -> Shape): Shape = this ?: block()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || other !is MenuItemShapes) return false

        return shape == other.shape && selectedShape == other.selectedShape
    }

    override fun hashCode(): Int {
        var result = shape.hashCode()
        result = 31 * result + selectedShape.hashCode()

        return result
    }
}

/**
 * Represents the shapes used for a [DropdownMenuGroup].
 *
 * @param shape the default [Shape] to use for the group.
 * @param inactiveShape the [Shape] to use when the group has stop being hovered.
 */
@Immutable
public class MenuGroupShapes(public val shape: Shape, public val inactiveShape: Shape) {
    /** Returns a copy of this [MenuGroupShapes], optionally overriding some of the values. */
    public fun copy(
        shape: Shape? = this.shape,
        inactiveShape: Shape? = this.inactiveShape,
    ): MenuGroupShapes =
        MenuGroupShapes(
            shape = shape.takeOrElse { this.shape },
            inactiveShape = inactiveShape.takeOrElse { this.inactiveShape },
        )

    internal fun Shape?.takeOrElse(block: () -> Shape): Shape = this ?: block()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || other !is MenuGroupShapes) return false

        return shape == other.shape && inactiveShape == other.inactiveShape
    }

    override fun hashCode(): Int {
        var result = shape.hashCode()
        result = 31 * result + inactiveShape.hashCode()

        return result
    }
}

/**
 * Provides context for calculating candidate menu positioning coordinates relative to window
 * bounds.
 */
public interface MenuPositionScope {
    /** The bounds of the anchor relative to window layout bounds. */
    public val anchorBounds: IntRect
    /** The overall size of the hosting window. */
    public val windowSize: IntSize
    /** The calculated dimensions of the menu popup. */
    public val menuSize: IntSize
    /** The current active layout direction (LTR or RTL). */
    public val layoutDirection: LayoutDirection
}

internal class MenuPositionScopeImpl(
    override val anchorBounds: IntRect,
    override val windowSize: IntSize,
    override val menuSize: IntSize,
    override val layoutDirection: LayoutDirection,
) : MenuPositionScope

/**
 * Class that determines the position of a menu relative to its anchor.
 *
 * This allows selecting between standard positioning strategies (such as [Above], [Below], [Start],
 * [End], [Left], [Right]) or providing a [Custom] implementation for complex positioning logic.
 */
@Immutable
public class MenuAnchorPosition
private constructor(
    internal val xCandidates: MenuPositionScope.() -> IntList,
    internal val yCandidates: MenuPositionScope.() -> IntList,
) {
    public companion object {
        /**
         * Position the menu above its anchor.
         *
         * The menu's bottom edge is aligned with the anchor's top edge by default. If there is
         * insufficient space, alternative positions (such as below the anchor) will be attempted.
         */
        public val Above: MenuAnchorPosition =
            MenuAnchorPosition(
                xCandidates = {
                    MenuPosition.xValuesFromCandidates(
                        listOf(
                            startToAnchorStart,
                            endToAnchorEnd,
                            if (anchorBounds.center.x < windowSize.width / 2) {
                                leftToWindowLeft
                            } else {
                                rightToWindowRight
                            },
                        ),
                        anchorBounds,
                        windowSize,
                        menuSize.width,
                        layoutDirection,
                    )
                },
                yCandidates = {
                    MenuPosition.yValuesFromCandidates(
                        listOf(
                            bottomToAnchorTop,
                            topToAnchorBottom,
                            centerToAnchorTop,
                            if (anchorBounds.center.y < windowSize.height / 2) {
                                topToWindowTop
                            } else {
                                bottomToWindowBottom
                            },
                        ),
                        anchorBounds,
                        windowSize,
                        menuSize.height,
                    )
                },
            )

        /**
         * Position the menu below its anchor.
         *
         * The menu's top edge is aligned with the anchor's bottom edge by default. If there is
         * insufficient space, alternative positions (such as above the anchor) will be attempted.
         */
        public val Below: MenuAnchorPosition =
            MenuAnchorPosition(
                xCandidates = {
                    MenuPosition.xValuesFromCandidates(
                        listOf(
                            startToAnchorStart,
                            endToAnchorEnd,
                            if (anchorBounds.center.x < windowSize.width / 2) {
                                leftToWindowLeft
                            } else {
                                rightToWindowRight
                            },
                        ),
                        anchorBounds,
                        windowSize,
                        menuSize.width,
                        layoutDirection,
                    )
                },
                yCandidates = {
                    MenuPosition.yValuesFromCandidates(
                        listOf(
                            topToAnchorBottom,
                            bottomToAnchorTop,
                            centerToAnchorTop,
                            if (anchorBounds.center.y < windowSize.height / 2) {
                                topToWindowTop
                            } else {
                                bottomToWindowBottom
                            },
                        ),
                        anchorBounds,
                        windowSize,
                        menuSize.height,
                    )
                },
            )

        /**
         * Position the menu to the left of its anchor.
         *
         * This strategy positions the menu on the left side regardless of the layout direction.
         */
        public val Left: MenuAnchorPosition =
            MenuAnchorPosition(
                xCandidates = {
                    MenuPosition.xValuesFromCandidates(
                        listOf(
                            endToAnchorStart,
                            startToAnchorEnd,
                            if (anchorBounds.center.x < windowSize.width / 2) {
                                leftToWindowLeft
                            } else {
                                rightToWindowRight
                            },
                        ),
                        anchorBounds,
                        windowSize,
                        menuSize.width,
                        layoutDirection,
                    )
                },
                yCandidates = {
                    MenuPosition.yValuesFromCandidates(
                        listOf(
                            topToAnchorTop,
                            bottomToAnchorBottom,
                            if (anchorBounds.center.y < windowSize.height / 2) {
                                topToWindowTop
                            } else {
                                bottomToWindowBottom
                            },
                        ),
                        anchorBounds,
                        windowSize,
                        menuSize.height,
                    )
                },
            )

        /**
         * Position the menu to the right of its anchor.
         *
         * This strategy positions the menu on the right side regardless of the layout direction.
         */
        public val Right: MenuAnchorPosition =
            MenuAnchorPosition(
                xCandidates = {
                    MenuPosition.xValuesFromCandidates(
                        listOf(
                            startToAnchorEnd,
                            endToAnchorStart,
                            if (anchorBounds.center.x < windowSize.width / 2) {
                                leftToWindowLeft
                            } else {
                                rightToWindowRight
                            },
                        ),
                        anchorBounds,
                        windowSize,
                        menuSize.width,
                        layoutDirection,
                    )
                },
                yCandidates = {
                    MenuPosition.yValuesFromCandidates(
                        listOf(
                            topToAnchorTop,
                            bottomToAnchorBottom,
                            if (anchorBounds.center.y < windowSize.height / 2) {
                                topToWindowTop
                            } else {
                                bottomToWindowBottom
                            },
                        ),
                        anchorBounds,
                        windowSize,
                        menuSize.height,
                    )
                },
            )

        /**
         * Position the menu to the start of its anchor.
         *
         * In LTR layouts, this positions the menu on the left side of the anchor. In RTL layouts,
         * this positions the menu on the right side of the anchor.
         */
        public val Start: MenuAnchorPosition =
            MenuAnchorPosition(
                xCandidates = {
                    MenuPosition.xValuesFromCandidates(
                        listOf(
                            endToAnchorStart,
                            startToAnchorEnd,
                            if (anchorBounds.center.x < windowSize.width / 2) {
                                leftToWindowLeft
                            } else {
                                rightToWindowRight
                            },
                        ),
                        anchorBounds,
                        windowSize,
                        menuSize.width,
                        layoutDirection,
                    )
                },
                yCandidates = {
                    MenuPosition.yValuesFromCandidates(
                        listOf(
                            topToAnchorTop,
                            bottomToAnchorBottom,
                            if (anchorBounds.center.y < windowSize.height / 2) {
                                topToWindowTop
                            } else {
                                bottomToWindowBottom
                            },
                        ),
                        anchorBounds,
                        windowSize,
                        menuSize.height,
                    )
                },
            )

        /**
         * Position the menu to the end of its anchor.
         *
         * In LTR layouts, this positions the menu on the right side of the anchor. In RTL layouts,
         * this positions the menu on the left side of the anchor.
         */
        public val End: MenuAnchorPosition =
            MenuAnchorPosition(
                xCandidates = {
                    MenuPosition.xValuesFromCandidates(
                        listOf(
                            startToAnchorEnd,
                            endToAnchorStart,
                            if (anchorBounds.center.x < windowSize.width / 2) {
                                leftToWindowLeft
                            } else {
                                rightToWindowRight
                            },
                        ),
                        anchorBounds,
                        windowSize,
                        menuSize.width,
                        layoutDirection,
                    )
                },
                yCandidates = {
                    MenuPosition.yValuesFromCandidates(
                        listOf(
                            topToAnchorTop,
                            bottomToAnchorBottom,
                            if (anchorBounds.center.y < windowSize.height / 2) {
                                topToWindowTop
                            } else {
                                bottomToWindowBottom
                            },
                        ),
                        anchorBounds,
                        windowSize,
                        menuSize.height,
                    )
                },
            )

        /**
         * Create a custom positioning strategy by providing lambda functions for calculating
         * candidate positions for the x and y axes. Note that candidate positioning coordinates are
         * calculated relative to the window bounds.
         *
         * @param xCandidates Lambda that determines the list of candidate x coordinates for the
         *   menu relative to the window bounds.
         * @param yCandidates Lambda that determines the list of candidate y coordinates for the
         *   menu relative to the window bounds.
         */
        public fun Custom(
            xCandidates: MenuPositionScope.() -> IntList,
            yCandidates: MenuPositionScope.() -> IntList,
        ): MenuAnchorPosition = MenuAnchorPosition(xCandidates, yCandidates)
    }
}

/**
 * [PopupPositionProvider] that communicates the [TransformOrigin] to dropdown menu's
 * implementation.
 */
public interface DropdownMenuPopupPositionProvider : PopupPositionProvider {
    /**
     * The calculated [TransformOrigin] of the dropdown menu popup relative to its anchor.
     *
     * This origin is used to animate (e.g. scale) the menu from the correct point relative to where
     * the menu is positioned.
     */
    public val transformOrigin: TransformOrigin
}

/**
 * The implementation of the popup. This allows desktop versions to listen to key events and
 * communicate it to their popup.
 */
@Composable
internal expect fun DropdownMenuPopupImpl(
    onDismissRequest: () -> Unit,
    popupPositionProvider: DropdownMenuPopupPositionProvider,
    properties: PopupProperties,
    content: @Composable () -> Unit,
)

@Composable
internal fun DropdownMenuContent(
    modifier: Modifier,
    expandedState: MutableTransitionState<Boolean>,
    transformOrigin: () -> TransformOrigin,
    scrollState: ScrollState,
    shape: Shape,
    containerColor: Color,
    tonalElevation: Dp,
    shadowElevation: Dp,
    border: BorderStroke?,
    content: @Composable ColumnScope.() -> Unit,
) {
    // Menu open/close animation.
    @Suppress("DEPRECATION") val transition = updateTransition(expandedState, "DropDownMenu")
    // TODO Load the motionScheme tokens from the component tokens file
    val scaleAnimationSpec = MotionSchemeKeyTokens.FastSpatial.value<Float>()
    val alphaAnimationSpec = MotionSchemeKeyTokens.FastEffects.value<Float>()
    val scale by
        transition.animateFloat(transitionSpec = { scaleAnimationSpec }) { expanded ->
            if (expanded) ExpandedScaleTarget else ClosedScaleTarget
        }

    val alpha by
        transition.animateFloat(transitionSpec = { alphaAnimationSpec }) { expanded ->
            if (expanded) ExpandedAlphaTarget else ClosedAlphaTarget
        }

    val isInspecting = LocalInspectionMode.current
    Surface(
        modifier =
            Modifier.graphicsLayer {
                scaleX =
                    if (!isInspecting) scale
                    else if (expandedState.targetState) ExpandedScaleTarget else ClosedScaleTarget
                scaleY =
                    if (!isInspecting) scale
                    else if (expandedState.targetState) ExpandedScaleTarget else ClosedScaleTarget
                this.alpha =
                    if (!isInspecting) alpha
                    else if (expandedState.targetState) ExpandedAlphaTarget else ClosedAlphaTarget
                this.transformOrigin = transformOrigin()
            },
        shape = shape,
        color = containerColor,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        border = border,
    ) {
        Column(
            modifier =
                modifier
                    .padding(vertical = DropdownMenuVerticalPadding)
                    .width(IntrinsicSize.Max)
                    .verticalScroll(scrollState),
            content = content,
        )
    }
}

@Composable
internal fun DropdownMenuPopupContent(
    modifier: Modifier,
    expandedState: MutableTransitionState<Boolean>,
    transformOrigin: () -> TransformOrigin,
    content: @Composable ColumnScope.() -> Unit,
) {
    // Menu open/close animation.
    @Suppress("DEPRECATION") val transition = updateTransition(expandedState, "DropDownMenu")
    // TODO Load the motionScheme tokens from the component tokens file
    val scaleAnimationSpec = MotionSchemeKeyTokens.FastSpatial.value<Float>()
    val alphaAnimationSpec = MotionSchemeKeyTokens.FastEffects.value<Float>()
    val scale by
        transition.animateFloat(transitionSpec = { scaleAnimationSpec }) { expanded ->
            if (expanded) ExpandedScaleTarget else ClosedScaleTarget
        }
    val alpha by
        transition.animateFloat(transitionSpec = { alphaAnimationSpec }) { expanded ->
            if (expanded) ExpandedAlphaTarget else ClosedAlphaTarget
        }
    val isInspecting = LocalInspectionMode.current
    Column(
        modifier =
            modifier.width(IntrinsicSize.Max).graphicsLayer {
                scaleX =
                    if (!isInspecting) scale
                    else if (expandedState.targetState) ExpandedScaleTarget else ClosedScaleTarget
                scaleY =
                    if (!isInspecting) scale
                    else if (expandedState.targetState) ExpandedScaleTarget else ClosedScaleTarget
                this.alpha =
                    if (!isInspecting) alpha
                    else if (expandedState.targetState) ExpandedAlphaTarget else ClosedAlphaTarget
                this.transformOrigin = transformOrigin()
            },
        content = content,
    )
}

@Composable
internal fun DropdownMenuItemContent(
    selected: Boolean?,
    onClick: () -> Unit,
    text: @Composable () -> Unit,
    modifier: Modifier,
    supportingText: @Composable (() -> Unit)?,
    leadingIcon: @Composable (() -> Unit)?,
    selectedLeadingIcon: @Composable (() -> Unit)?,
    trailingContent: @Composable (() -> Unit)?,
    enabled: Boolean,
    colors: MenuItemColors,
    shapes: MenuItemShapes,
    horizontalArrangement: Arrangement.Horizontal,
    contentPadding: PaddingValues,
    interactionSource: MutableInteractionSource?,
) {
    DropdownMenuItemContent(
        selected = selected,
        onClick = onClick,
        text = text,
        modifier = modifier,
        supportingText = supportingText,
        leadingIcon = leadingIcon,
        selectedLeadingIcon = selectedLeadingIcon,
        trailingContent = trailingContent,
        enabled = enabled,
        containerColor = colors.containerColor(enabled),
        leadingIconColor = colors.leadingIconColor(enabled),
        textColor = colors.textColor(enabled),
        trailingContentColor = colors.trailingIconColor(enabled),
        shapes = shapes,
        horizontalArrangement = horizontalArrangement,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
    )
}

@Composable
internal fun DropdownMenuItemContent(
    selected: Boolean,
    onClick: () -> Unit,
    text: @Composable () -> Unit,
    modifier: Modifier,
    supportingText: @Composable (() -> Unit)?,
    leadingIcon: @Composable (() -> Unit)?,
    selectedLeadingIcon: @Composable (() -> Unit)?,
    trailingContent: @Composable (() -> Unit)?,
    enabled: Boolean,
    colors: SelectableMenuItemColors,
    shapes: MenuItemShapes,
    horizontalArrangement: Arrangement.Horizontal,
    contentPadding: PaddingValues,
    interactionSource: MutableInteractionSource?,
) {
    DropdownMenuItemContent(
        selected = selected,
        onClick = onClick,
        text = text,
        modifier = modifier,
        supportingText = supportingText,
        leadingIcon = leadingIcon,
        selectedLeadingIcon = selectedLeadingIcon,
        trailingContent = trailingContent,
        enabled = enabled,
        containerColor = colors.containerColor(enabled, selected),
        leadingIconColor = colors.leadingIconColor(enabled, selected),
        textColor = colors.textColor(enabled, selected),
        trailingContentColor = colors.trailingContentColor(enabled, selected),
        shapes = shapes,
        horizontalArrangement = horizontalArrangement,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
    )
}

@Composable
private fun DropdownMenuItemContent(
    selected: Boolean?,
    onClick: () -> Unit,
    text: @Composable () -> Unit,
    modifier: Modifier,
    supportingText: @Composable (() -> Unit)?,
    leadingIcon: @Composable (() -> Unit)?,
    selectedLeadingIcon: @Composable (() -> Unit)?,
    trailingContent: @Composable (() -> Unit)?,
    enabled: Boolean,
    containerColor: Color,
    leadingIconColor: Color,
    textColor: Color,
    trailingContentColor: Color,
    shapes: MenuItemShapes,
    horizontalArrangement: Arrangement.Horizontal,
    contentPadding: PaddingValues,
    interactionSource: MutableInteractionSource?,
) {
    @Suppress("NAME_SHADOWING")
    val interactionSource = interactionSource ?: remember { MutableInteractionSource() }
    val isSelected = selected == true

    // TODO Load the motionScheme tokens from the component tokens file
    val expandAndShrinkSpec = MotionSchemeKeyTokens.FastSpatial.value<IntSize>()
    val fadeInAndOutSpec = MotionSchemeKeyTokens.FastEffects.value<Float>()
    val morphSpec = MotionSchemeKeyTokens.FastSpatial.value<Float>()
    val colorAnimationSpec = MotionSchemeKeyTokens.FastEffects.value<Color>()

    val animatedContainerColorState =
        animateColorAsState(targetValue = containerColor, animationSpec = colorAnimationSpec)
    val itemShape = shapeByInteraction(shapes, isSelected, morphSpec)

    val hasLeadingIcon = leadingIcon != null || selectedLeadingIcon != null
    val hasTrailingContent = trailingContent != null

    val horizontalArrangement =
        if (horizontalArrangement is MenuArrangement) {
            MenuDefaults.itemHorizontalArrangement(
                hasLeadingIcon = hasLeadingIcon,
                hasTrailingIcon = hasTrailingContent,
            )
        } else {
            horizontalArrangement
        }

    val absoluteElevation = LocalAbsoluteTonalElevation.current
    val tonalElevationEnabled = LocalTonalElevationEnabled.current
    val colorScheme = MaterialTheme.colorScheme

    val surfaceModifier =
        modifier
            .fillMaxWidth()
            .padding(
                if (supportingText != null) {
                    DropdownMenuSelectableItemWithSupportTexPadding
                } else {
                    DropdownMenuSelectableItemPadding
                }
            )
    val content: @Composable () -> Unit = {
        // TODO replace with token
        ProvideTextStyle(MaterialTheme.typography.labelLarge) {
            Row(
                modifier =
                    Modifier
                        // Read in the draw phase, so the selection color transition doesn't
                        // recompose this item. Surface clips the rect to itemShape.
                        .drawBehind {
                            val rawColor = animatedContainerColorState.value
                            if (rawColor != Color.Unspecified) {
                                val color =
                                    if (rawColor == colorScheme.surface && tonalElevationEnabled) {
                                        colorScheme.surfaceColorAtElevation(absoluteElevation)
                                    } else {
                                        rawColor
                                    }
                                drawRect(color = color)
                            }
                        }
                        .sizeIn(
                            minWidth = DropdownMenuItemDefaultMinWidth,
                            maxWidth = DropdownMenuItemDefaultMaxWidth,
                            minHeight = SegmentedMenuTokens.Item,
                        )
                        .padding(contentPadding),
                horizontalArrangement = horizontalArrangement,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasLeadingIcon) {
                    CompositionLocalProvider(LocalContentColor provides leadingIconColor) {
                        Box(contentAlignment = Alignment.Center) {
                            if (selectedLeadingIcon != null) {
                                if (leadingIcon == null) {
                                    androidx.compose.animation.AnimatedVisibility(
                                        visible = isSelected,
                                        enter =
                                            expandHorizontally(
                                                animationSpec = expandAndShrinkSpec
                                            ) + fadeIn(animationSpec = fadeInAndOutSpec),
                                        exit =
                                            shrinkHorizontally(
                                                animationSpec = expandAndShrinkSpec
                                            ) + fadeOut(animationSpec = fadeInAndOutSpec),
                                    ) {
                                        WrappedLeadingIcon { selectedLeadingIcon() }
                                    }
                                } else if (isSelected) {
                                    WrappedLeadingIcon { selectedLeadingIcon() }
                                } else {
                                    WrappedLeadingIcon { leadingIcon() }
                                }
                            } else {
                                WrappedLeadingIcon { leadingIcon!!.invoke() }
                            }
                        }
                    }
                }

                CompositionLocalProvider(LocalContentColor provides textColor) {
                    // Weighted so that the text is measured after the leading icon and trailing
                    // content, and is constrained to the space they leave. `fill = false` keeps the
                    // text at its natural width when it fits, so custom [horizontalArrangement]s
                    // still have free space to distribute.
                    Box(
                        modifier = Modifier.weight(1f, fill = false),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (supportingText != null) {
                            LabelWithSupportingText(
                                supportingText = supportingText,
                                modifier = Modifier,
                                content = text,
                            )
                        } else {
                            text()
                        }
                    }
                }

                if (hasTrailingContent) {
                    CompositionLocalProvider(LocalContentColor provides trailingContentColor) {
                        Box(
                            modifier =
                                Modifier.defaultMinSize(
                                    minWidth = SegmentedMenuTokens.ItemTrailingIconSize
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            trailingContent()
                        }
                    }
                }
            }
        }
    }

    if (selected != null) {
        Surface(
            selected = selected,
            onClick = onClick,
            modifier = surfaceModifier,
            enabled = enabled,
            shape = itemShape,
            color = Color.Transparent,
            contentColor = contentColorFor(containerColor),
            interactionSource = interactionSource,
            content = content,
        )
    } else {
        Surface(
            onClick = onClick,
            modifier = surfaceModifier,
            enabled = enabled,
            shape = itemShape,
            color = Color.Transparent,
            contentColor = contentColorFor(containerColor),
            interactionSource = interactionSource,
            content = content,
        )
    }
}

internal val MenuItemShapes.hasRoundedCornerShapes: Boolean
    get() = shape is RoundedCornerShape && selectedShape is RoundedCornerShape

internal val MenuGroupShapes.hasRoundedCornerShapes: Boolean
    get() = shape is RoundedCornerShape && inactiveShape is RoundedCornerShape

internal val MenuItemShapes.hasCornerBasedShapes: Boolean
    get() = shape is CornerBasedShape && selectedShape is CornerBasedShape

internal val MenuGroupShapes.hasCornerBasedShapes: Boolean
    get() = shape is CornerBasedShape && inactiveShape is CornerBasedShape

@Composable
internal fun DropdownMenuItemContent(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier,
    leadingIcon: @Composable (() -> Unit)?,
    trailingIcon: @Composable (() -> Unit)?,
    enabled: Boolean,
    colors: MenuItemColors,
    contentPadding: PaddingValues,
    interactionSource: MutableInteractionSource?,
) {
    Row(
        modifier =
            modifier
                .clickable(
                    enabled = enabled,
                    onClick = onClick,
                    interactionSource = interactionSource,
                    indication = ripple(true),
                )
                .fillMaxWidth()
                // Preferred min and max width used during the intrinsic measurement.
                .sizeIn(
                    minWidth = DropdownMenuItemDefaultMinWidth,
                    maxWidth = DropdownMenuItemDefaultMaxWidth,
                    minHeight = MenuListItemContainerHeight,
                )
                .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // TODO(b/271818892): Align menu list item style with general list item style.
        ProvideTextStyle(MaterialTheme.typography.labelLarge) {
            if (leadingIcon != null) {
                CompositionLocalProvider(
                    LocalContentColor provides colors.leadingIconColor(enabled)
                ) {
                    Box(Modifier.defaultMinSize(minWidth = ListTokens.ItemLeadingIconSize)) {
                        leadingIcon()
                    }
                }
            }
            CompositionLocalProvider(LocalContentColor provides colors.textColor(enabled)) {
                Box(
                    Modifier.weight(1f)
                        .padding(
                            start =
                                if (leadingIcon != null) {
                                    DropdownMenuItemHorizontalPadding
                                } else {
                                    0.dp
                                },
                            end =
                                if (trailingIcon != null) {
                                    DropdownMenuItemHorizontalPadding
                                } else {
                                    0.dp
                                },
                        )
                ) {
                    text()
                }
            }
            if (trailingIcon != null) {
                CompositionLocalProvider(
                    LocalContentColor provides colors.trailingIconColor(enabled)
                ) {
                    Box(Modifier.defaultMinSize(minWidth = ListTokens.ItemTrailingIconSize)) {
                        trailingIcon()
                    }
                }
            }
        }
    }
}

internal fun calculateTransformOrigin(anchorBounds: IntRect, menuBounds: IntRect): TransformOrigin {
    val pivotX =
        when {
            menuBounds.left >= anchorBounds.right -> 0f
            menuBounds.right <= anchorBounds.left -> 1f
            menuBounds.width == 0 -> 0f
            else -> {
                val intersectionCenter =
                    (max(anchorBounds.left, menuBounds.left) +
                        min(anchorBounds.right, menuBounds.right)) / 2
                (intersectionCenter - menuBounds.left).toFloat() / menuBounds.width
            }
        }
    val pivotY =
        when {
            menuBounds.top >= anchorBounds.bottom -> 0f
            menuBounds.bottom <= anchorBounds.top -> 1f
            menuBounds.height == 0 -> 0f
            else -> {
                val intersectionCenter =
                    (max(anchorBounds.top, menuBounds.top) +
                        min(anchorBounds.bottom, menuBounds.bottom)) / 2
                (intersectionCenter - menuBounds.top).toFloat() / menuBounds.height
            }
        }
    return TransformOrigin(pivotX, pivotY)
}

/**
 * [Column] of a label and its supporting text. Used in a [DropdownMenuItem]'s text parameter when a
 * supporting text is desired.
 *
 * @param supportingText the supporting text of the label.
 * @param content the content of the label.
 */
@Composable
private fun LabelWithSupportingText(
    supportingText: @Composable () -> Unit,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    // TODO replace the typography with token when available
    Column(modifier = modifier) {
        ProvideTextStyle(MaterialTheme.typography.labelLarge, content = content)
        ProvideTextStyle(MaterialTheme.typography.bodyMedium, content = supportingText)
    }
}

@Composable
private fun shapeByInteraction(
    shapes: MenuItemShapes,
    selected: Boolean,
    animationSpec: FiniteAnimationSpec<Float>,
): Shape {
    val shape =
        if (selected) {
            shapes.selectedShape
        } else {
            shapes.shape
        }

    if (shapes.hasRoundedCornerShapes)
        return key(shapes.shape, shapes.selectedShape) {
            rememberAnimatedShape(shape as RoundedCornerShape, animationSpec)
        }
    else if (shapes.hasCornerBasedShapes)
        return key(shapes.shape, shapes.selectedShape) {
            rememberAnimatedShape(shape as CornerBasedShape, animationSpec)
        }

    return shape
}

@Composable
private fun shapeByInteraction(
    shapes: MenuGroupShapes,
    hasBeenHovered: Boolean,
    hovered: Boolean,
    animationSpec: FiniteAnimationSpec<Float>,
): Shape {
    val shape =
        if (hasBeenHovered && !hovered) {
            shapes.inactiveShape
        } else {
            shapes.shape
        }

    if (shapes.hasRoundedCornerShapes)
        return key(shapes.shape, shapes.inactiveShape) {
            rememberAnimatedShape(shape as RoundedCornerShape, animationSpec)
        }
    else if (shapes.hasCornerBasedShapes)
        return key(shapes.shape, shapes.inactiveShape) {
            rememberAnimatedShape(shape as CornerBasedShape, animationSpec)
        }

    return shape
}

@Composable
private fun WrappedLeadingIcon(content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = Modifier.defaultMinSize(minWidth = SegmentedMenuTokens.ItemLeadingIconSize),
        content = content,
    )
}

// Size defaults.
internal val MenuVerticalMargin
    get() = 48.dp

internal class MenuArrangement(
    val leadingSpacing: Dp,
    val trailingSpacing: Dp,
    val hasLeadingIcon: Boolean = true,
    val hasTrailingIcon: Boolean = true,
) : Arrangement.Horizontal {
    override val spacing = (leadingSpacing + trailingSpacing) / 2

    constructor(spacing: Dp) : this(spacing, spacing)

    constructor(
        spacing: Dp,
        hasLeadingIcon: Boolean,
        hasTrailingIcon: Boolean,
    ) : this(spacing, spacing, hasLeadingIcon, hasTrailingIcon)

    override fun Density.arrange(
        totalSize: Int,
        sizes: IntArray,
        layoutDirection: LayoutDirection,
        outPositions: IntArray,
    ) {
        if (sizes.isEmpty()) return
        val spacing1Px = leadingSpacing.roundToPx()

        sizes.forEachIndexed { index, size ->
            val currentX =
                when {
                    index == 0 -> 0
                    index == 1 && hasLeadingIcon -> sizes[0] + spacing1Px
                    index == 1 && !hasLeadingIcon && hasTrailingIcon -> totalSize - size
                    index == 2 -> totalSize - size
                    else -> 0
                }

            outPositions[index] =
                if (layoutDirection == LayoutDirection.Ltr) {
                    currentX
                } else {
                    totalSize - currentX - size
                }
        }
    }
}

internal val MenuHorizontalMargin
    get() = 8.dp
private val MenuListItemContainerHeight
    get() = 48.dp
internal val DropdownMenuItemHorizontalPadding
    get() = 12.dp
internal val DropdownMenuGroupVerticalPadding
    get() = 2.dp

private val DropdownMenuSelectableItemPadding = PaddingValues(horizontal = 4.dp)
private val DropdownMenuSelectableItemWithSupportTexPadding =
    PaddingValues(horizontal = 4.dp, vertical = 2.dp)
private val DropdownMenuIconTextPadding =
    if (shouldUsePrecisionPointerComponentSizing.value) 12.dp else 8.dp
internal val DropdownMenuVerticalPadding
    get() = 8.dp
internal val DropdownMenuItemDefaultMinWidth
    get() = 112.dp
internal val DropdownMenuItemDefaultMaxWidth
    get() = 280.dp

internal val DropdownMenuGroupDefaultMinHeight
    get() = 32.dp

private const val LeadingIconLayoutId = "leadingIcon"
private const val TextLayoutId = "text"
private const val TrailingIconLayoutId = "trailingIcon"
private const val GhostLeadingIconLayoutId = "ghostLeadingIcon"

// Menu open/close animation.
internal const val ExpandedScaleTarget = 1f
internal const val ClosedScaleTarget = 0.8f
internal const val ExpandedAlphaTarget = 1f
internal const val ClosedAlphaTarget = 0f
