/*
 * Copyright 2024 The Android Open Source Project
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

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.internal.MappedInteractionSource
import androidx.compose.material3.internal.ProvideContentColorTextStyle
import androidx.compose.material3.internal.layoutId
import androidx.compose.material3.tokens.MotionSchemeKeyTokens
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.util.fastFirst
import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.util.lerp
import kotlin.jvm.JvmInline
import kotlin.math.max
import kotlin.math.roundToInt

/** Class that describes the different supported icon positions of the navigation item. */
@JvmInline
public value class NavigationItemIconPosition private constructor(private val value: Int) {
    public companion object {
        /** The icon is positioned on top of the label. */
        public val Top: NavigationItemIconPosition
            get() = NavigationItemIconPosition(0)

        /** The icon is positioned at the start of the label. */
        public val Start: NavigationItemIconPosition
            get() = NavigationItemIconPosition(1)
    }

    public override fun toString(): String =
        when (this) {
            Top -> "Top"
            Start -> "Start"
            else -> "Unknown"
        }
}

/**
 * Represents the colors of the various elements of a navigation item.
 *
 * @param selectedIconColor the color to use for the icon when the item is selected.
 * @param selectedTextColorTopIconPosition the color to use for the text label when the item is
 *   selected and is in the Top icon position configuration.
 * @param selectedTextColorStartIconPosition the color to use for the text label when the item is
 *   selected and is in the Start icon position configuration.
 * @param selectedIndicatorColor the color to use for the indicator when the item is selected.
 * @param unselectedIconColor the color to use for the icon when the item is unselected.
 * @param unselectedTextColor the color to use for the text label when the item is unselected.
 * @param disabledIconColor the color to use for the icon when the item is disabled.
 * @param disabledTextColor the color to use for the text label when the item is disabled.
 * @constructor create an instance with arbitrary colors.
 */
@Immutable
public class NavigationItemColors
public constructor(
    public val selectedIconColor: Color,
    public val selectedTextColorTopIconPosition: Color,
    public val selectedTextColorStartIconPosition: Color,
    public val selectedIndicatorColor: Color,
    public val unselectedIconColor: Color,
    public val unselectedTextColor: Color,
    public val disabledIconColor: Color,
    public val disabledTextColor: Color,
) {

    @Deprecated(
        message =
            "Use the NavigationItemColors constructor that takes selectedTextColorTopIconPosition " +
                "and selectedTextColorStartIconPosition",
        replaceWith =
            ReplaceWith(
                "NavigationItemColors(selectedIconColor, selectedTextColorTopIconPosition, " +
                    "selectedTextColorStartIconPosition, selectedIndicatorColor, " +
                    "unselectedIconColor, unselectedTextColor, disabledIconColor, " +
                    "disabledTextColor)"
            ),
        level = DeprecationLevel.WARNING,
    )
    public constructor(
        selectedIconColor: Color,
        selectedTextColor: Color,
        selectedIndicatorColor: Color,
        unselectedIconColor: Color,
        unselectedTextColor: Color,
        disabledIconColor: Color,
        disabledTextColor: Color,
    ) : this(
        selectedIconColor = selectedIconColor,
        selectedTextColorTopIconPosition = selectedTextColor,
        selectedTextColorStartIconPosition = selectedTextColor,
        selectedIndicatorColor = selectedIndicatorColor,
        unselectedIconColor = unselectedIconColor,
        unselectedTextColor = unselectedTextColor,
        disabledIconColor = disabledIconColor,
        disabledTextColor = disabledTextColor,
    )

    @Deprecated(message = "Maintained for binary compatibility", level = DeprecationLevel.HIDDEN)
    public fun copy(
        selectedIconColor: Color = this.selectedIconColor,
        selectedTextColor: Color = Color.Unspecified,
        selectedIndicatorColor: Color = this.selectedIndicatorColor,
        unselectedIconColor: Color = this.unselectedIconColor,
        unselectedTextColor: Color = this.unselectedTextColor,
        disabledIconColor: Color = this.disabledIconColor,
        disabledTextColor: Color = this.disabledTextColor,
    ): NavigationItemColors =
        NavigationItemColors(
            selectedIconColor = selectedIconColor.takeOrElse { this.selectedIconColor },
            selectedTextColorTopIconPosition =
                selectedTextColor.takeOrElse { this.selectedTextColorTopIconPosition },
            selectedTextColorStartIconPosition =
                selectedTextColor.takeOrElse { this.selectedTextColorStartIconPosition },
            selectedIndicatorColor =
                selectedIndicatorColor.takeOrElse { this.selectedIndicatorColor },
            unselectedIconColor = unselectedIconColor.takeOrElse { this.unselectedIconColor },
            unselectedTextColor = unselectedTextColor.takeOrElse { this.unselectedTextColor },
            disabledIconColor = disabledIconColor.takeOrElse { this.disabledIconColor },
            disabledTextColor = disabledTextColor.takeOrElse { this.disabledTextColor },
        )

    /**
     * Returns a copy of this [NavigationItemColors], optionally overriding some of the values. This
     * uses the [Color.Unspecified] to mean “use the value from the source”.
     */
    public fun copy(
        selectedIconColor: Color = this.selectedIconColor,
        selectedTextColorTopIconPosition: Color = this.selectedTextColorTopIconPosition,
        selectedTextColorStartIconPosition: Color = this.selectedTextColorStartIconPosition,
        selectedIndicatorColor: Color = this.selectedIndicatorColor,
        unselectedIconColor: Color = this.unselectedIconColor,
        unselectedTextColor: Color = this.unselectedTextColor,
        disabledIconColor: Color = this.disabledIconColor,
        disabledTextColor: Color = this.disabledTextColor,
    ): NavigationItemColors =
        NavigationItemColors(
            selectedIconColor = selectedIconColor.takeOrElse { this.selectedIconColor },
            selectedTextColorTopIconPosition =
                selectedTextColorTopIconPosition.takeOrElse {
                    this.selectedTextColorTopIconPosition
                },
            selectedTextColorStartIconPosition =
                selectedTextColorStartIconPosition.takeOrElse {
                    this.selectedTextColorStartIconPosition
                },
            selectedIndicatorColor =
                selectedIndicatorColor.takeOrElse { this.selectedIndicatorColor },
            unselectedIconColor = unselectedIconColor.takeOrElse { this.unselectedIconColor },
            unselectedTextColor = unselectedTextColor.takeOrElse { this.unselectedTextColor },
            disabledIconColor = disabledIconColor.takeOrElse { this.disabledIconColor },
            disabledTextColor = disabledTextColor.takeOrElse { this.disabledTextColor },
        )

    @Deprecated(
        message = "Use selectedTextColorTopIconPosition instead",
        replaceWith = ReplaceWith("selectedTextColorTopIconPosition"),
        level = DeprecationLevel.WARNING,
    )
    public val selectedTextColor: Color
        get() = selectedTextColorTopIconPosition

    /**
     * Represents the icon color for this item, depending on whether it is [selected].
     *
     * @param selected whether the item is selected
     * @param enabled whether the item is enabled
     */
    @Stable
    public fun iconColor(selected: Boolean, enabled: Boolean): Color {
        return when {
            !enabled -> disabledIconColor
            selected -> selectedIconColor
            else -> unselectedIconColor
        }
    }

    @Deprecated(
        message = "Use the overload that takes isIconPositionTop instead",
        replaceWith = ReplaceWith("textColor(selected, enabled, true)"),
        level = DeprecationLevel.HIDDEN,
    )
    @Stable
    public fun textColor(selected: Boolean, enabled: Boolean): Color {
        return textColor(selected = selected, enabled = enabled, isIconPositionTop = true)
    }

    /**
     * Represents the text color for this item, depending on whether it is [selected].
     *
     * @param selected whether the item is selected
     * @param enabled whether the item is enabled
     * @param isIconPositionTop whether the icon is at the top position
     */
    @Stable
    public fun textColor(
        selected: Boolean,
        enabled: Boolean,
        isIconPositionTop: Boolean = true,
    ): Color {
        return when {
            !enabled -> disabledTextColor
            selected && !isIconPositionTop -> selectedTextColorStartIconPosition
            selected && isIconPositionTop -> selectedTextColorTopIconPosition
            else -> unselectedTextColor
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || other !is NavigationItemColors) return false

        if (selectedIconColor != other.selectedIconColor) return false
        if (unselectedIconColor != other.unselectedIconColor) return false
        if (selectedTextColorTopIconPosition != other.selectedTextColorTopIconPosition) return false
        if (selectedTextColorStartIconPosition != other.selectedTextColorStartIconPosition)
            return false
        if (unselectedTextColor != other.unselectedTextColor) return false
        if (selectedIndicatorColor != other.selectedIndicatorColor) return false
        if (disabledIconColor != other.disabledIconColor) return false
        if (disabledTextColor != other.disabledTextColor) return false

        return true
    }

    override fun hashCode(): Int {
        var result = selectedIconColor.hashCode()
        result = 31 * result + unselectedIconColor.hashCode()
        result = 31 * result + selectedTextColorTopIconPosition.hashCode()
        result = 31 * result + selectedTextColorStartIconPosition.hashCode()
        result = 31 * result + unselectedTextColor.hashCode()
        result = 31 * result + selectedIndicatorColor.hashCode()
        result = 31 * result + disabledIconColor.hashCode()
        result = 31 * result + disabledTextColor.hashCode()

        return result
    }
}

/**
 * Internal function to make a navigation suite component, such as the [ShortNavigationBarItem].
 *
 * @param selected whether this item is selected
 * @param onClick called when this item is clicked
 * @param icon icon for this item, typically an [Icon]
 * @param labelTextStyle the text style of the label of this item
 * @param indicatorShape the shape of the indicator when the item is selected
 * @param indicatorWidth the width of the indicator when the item is selected
 * @param indicatorPadding the padding values of the indicator
 * @param indicatorToLabelVerticalPadding the padding between the indicator and the label when there
 *   is a top icon for this item (the iconPosition is Top)
 * @param startIconToLabelHorizontalPadding the padding between the start icon and the label of the
 *   item (the iconPosition is Start)
 * @param topIconItemPadding the padding of the item when the iconPosition is Top
 * @param startIconItemPadding the padding of the item when the iconPosition is Start
 * @param textColor the color of this item's label
 * @param iconColor the color of this item's icon
 * @param indicatorColor the color of this item's selected indicator
 * @param modifier the [Modifier] to be applied to this item
 * @param enabled controls the enabled state of this item. When `false`, this component will not
 *   respond to user input, and it will appear visually disabled and disabled to accessibility
 *   services
 * @param label the text label for this item
 * @param iconPosition the [NavigationItemIconPosition] for this icon
 * @param interactionSource the [MutableInteractionSource] representing the stream of [Interaction]s
 *   for this item. You can create and pass in your own `remember`ed instance to observe
 *   [Interaction]s and customize the appearance / behavior of this item in different states
 */
@Composable
internal fun NavigationItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    labelTextStyle: TextStyle,
    indicatorShape: Shape,
    indicatorWidth: Dp,
    indicatorPadding: PaddingValues,
    indicatorToLabelVerticalPadding: Dp,
    startIconToLabelHorizontalPadding: Dp,
    topIconItemPadding: PaddingValues,
    startIconItemPadding: PaddingValues,
    textColor: Color,
    iconColor: Color,
    indicatorColor: Color,
    modifier: Modifier,
    enabled: Boolean,
    label: @Composable (() -> Unit)?,
    iconPosition: NavigationItemIconPosition,
    interactionSource: MutableInteractionSource,
) {
    val styledIcon: @Composable () -> Unit = {
        CompositionLocalProvider(LocalContentColor provides iconColor, content = icon)
    }
    val styledLabel: @Composable (() -> Unit)? =
        if (label == null) {
            null
        } else {
            {
                StyledLabel(
                    selected = selected,
                    labelTextStyle = labelTextStyle,
                    color = textColor,
                    enabled = enabled,
                    animateColor = false,
                    content = label,
                )
            }
        }

    var itemWidth by remember { mutableIntStateOf(0) }

    Box(
        modifier
            .selectable(
                selected = selected,
                onClick = onClick,
                enabled = enabled,
                role = Role.Tab,
                interactionSource = interactionSource,
                indication = null,
            )
            .defaultMinSize(
                minWidth = LocalMinimumInteractiveComponentSize.current,
                minHeight = LocalMinimumInteractiveComponentSize.current,
            )
            .onSizeChanged { itemWidth = it.width },
        contentAlignment = Alignment.Center,
        propagateMinConstraints = true,
    ) {
        val indicatorAnimationProgress = animateIndicatorProgressAsState(selected)
        var offsetInteractionSource: MappedInteractionSource? = null
        if (iconPosition == NavigationItemIconPosition.Top) {
            // The entire item is selectable, but only the indicator pill shows the ripple. To
            // achieve this, we re-map the coordinates of the item's InteractionSource into the
            // coordinates of the indicator.
            val density = LocalDensity.current
            val calculateDeltaOffset = {
                with(density) {
                    Offset(
                        (itemWidth - indicatorWidth.roundToPx()).toFloat() / 2,
                        IndicatorVerticalOffset.toPx(),
                    )
                }
            }
            offsetInteractionSource =
                remember(interactionSource, calculateDeltaOffset) {
                    MappedInteractionSource(interactionSource, calculateDeltaOffset)
                }
        }

        NavigationItemLayout(
            interactionSource = offsetInteractionSource ?: interactionSource,
            indicatorColor = indicatorColor,
            indicatorShape = indicatorShape,
            icon = styledIcon,
            iconPosition = iconPosition,
            label = styledLabel,
            indicatorAnimationProgress = { indicatorAnimationProgress.value.coerceAtLeast(0f) },
            indicatorPadding = indicatorPadding,
            indicatorToLabelVerticalPadding = indicatorToLabelVerticalPadding,
            startIconToLabelHorizontalPadding = startIconToLabelHorizontalPadding,
            topIconItemPadding = topIconItemPadding,
            startIconItemPadding = startIconItemPadding,
        )
    }
}

/**
 * Internal function to make a full-indicator navigation item whose active indicator encloses its
 * content and expands to fill the item's minimum size constraints minus item padding.
 *
 * @param selected whether this item is selected
 * @param onClick called when this item is clicked
 * @param icon optional icon for this item, typically an [Icon]
 * @param labelTextStyle the text style of the label of this item
 * @param indicatorShape the shape of the indicator when the item is selected
 * @param indicatorPadding the padding values inside the indicator around its content
 * @param topIconToLabelVerticalPadding the padding between the icon and the label when the
 *   [iconPosition] is [NavigationItemIconPosition.Top]
 * @param startIconToLabelHorizontalPadding the padding between the icon and the label when the
 *   [iconPosition] is [NavigationItemIconPosition.Start]
 * @param topIconItemPadding the padding of the item when the [iconPosition] is
 *   [NavigationItemIconPosition.Top]
 * @param startIconItemPadding the padding of the item when the [iconPosition] is
 *   [NavigationItemIconPosition.Start]
 * @param textColor the color of this item's label
 * @param iconColor the color of this item's icon
 * @param indicatorColor the color of this item's selected indicator
 * @param modifier the [Modifier] to be applied to this item
 * @param enabled controls the enabled state of this item. When `false`, this component will not
 *   respond to user input, and it will appear visually disabled and disabled to accessibility
 *   services
 * @param label optional text label for this item
 * @param iconPosition the [NavigationItemIconPosition] for this item's icon
 * @param interactionSource the [MutableInteractionSource] representing the stream of [Interaction]s
 *   for this item. You can create and pass in your own `remember`ed instance to observe
 *   [Interaction]s and customize the appearance / behavior of this item in different states
 * @param minWidth optional default minimum width for this item. Resolved against
 *   [LocalMinimumInteractiveComponentSize] so the larger specified dimension wins.
 * @param minHeight optional default minimum height for this item. Resolved against
 *   [LocalMinimumInteractiveComponentSize] so the larger specified dimension wins.
 */
@Composable
internal fun FullIndicatorNavigationItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: @Composable (() -> Unit)?,
    labelTextStyle: TextStyle,
    indicatorShape: Shape,
    indicatorPadding: PaddingValues,
    topIconToLabelVerticalPadding: Dp,
    startIconToLabelHorizontalPadding: Dp,
    topIconItemPadding: PaddingValues,
    startIconItemPadding: PaddingValues,
    textColor: Color,
    iconColor: Color,
    indicatorColor: Color,
    modifier: Modifier,
    enabled: Boolean,
    label: @Composable (() -> Unit)?,
    iconPosition: NavigationItemIconPosition,
    interactionSource: MutableInteractionSource,
    minWidth: Dp = Dp.Unspecified,
    minHeight: Dp = Dp.Unspecified,
) {
    val styledIcon: @Composable (() -> Unit)? =
        if (icon == null) {
            null
        } else {
            { CompositionLocalProvider(LocalContentColor provides iconColor, content = icon) }
        }
    val styledLabel: @Composable (() -> Unit)? =
        if (label == null) {
            null
        } else {
            {
                StyledLabel(
                    selected = selected,
                    labelTextStyle = labelTextStyle,
                    color = textColor,
                    enabled = enabled,
                    animateColor = false,
                    content = label,
                )
            }
        }

    val minInteractiveSize = LocalMinimumInteractiveComponentSize.current
    val resolvedMinWidth = maxOfSpecified(minWidth, minInteractiveSize)
    val resolvedMinHeight = maxOfSpecified(minHeight, minInteractiveSize)

    Box(
        modifier
            .selectable(
                selected = selected,
                onClick = onClick,
                enabled = enabled,
                role = Role.Tab,
                interactionSource = interactionSource,
                indication = null,
            )
            .defaultMinSize(minWidth = resolvedMinWidth, minHeight = resolvedMinHeight),
        contentAlignment = Alignment.Center,
        propagateMinConstraints = true,
    ) {
        val indicatorAnimationProgress = animateIndicatorProgressAsState(selected)
        val indicatorProgress = { indicatorAnimationProgress.value.coerceAtLeast(0f) }
        val isTopIcon = iconPosition == NavigationItemIconPosition.Top

        Layout(
            modifier = Modifier.badgeBounds(),
            content = {
                // Create the indicator ripple.
                IndicatorRipple(interactionSource, indicatorShape)
                // Create the indicator. The indicator has a width-expansion animation which
                // interferes with the timing of the ripple, which is why they are separate
                // composables.
                Indicator(indicatorColor, indicatorShape, indicatorProgress)

                if (styledIcon != null) {
                    Box(Modifier.layoutId(IconLayoutIdTag)) { styledIcon() }
                }

                if (styledLabel != null) {
                    Box(Modifier.layoutId(LabelLayoutIdTag)) { styledLabel() }
                }
            },
            measurePolicy =
                FullIndicatorNavigationItemMeasurePolicy(
                    iconPosition = iconPosition,
                    indicatorAnimationProgress = indicatorProgress,
                    indicatorPadding = indicatorPadding,
                    iconToLabelSpacing =
                        if (isTopIcon) topIconToLabelVerticalPadding
                        else startIconToLabelHorizontalPadding,
                    itemPadding = if (isTopIcon) topIconItemPadding else startIconItemPadding,
                ),
        )
    }
}

/**
 * Internal function to make an animated navigation item to be used with a navigation suite
 * component, such as the [WideNavigationRailItem].
 *
 * This item will animate its elements when the value of [iconPosition] changes.
 */
@Composable
internal fun AnimatedNavigationItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    indicatorShape: Shape,
    topIconIndicatorWidth: Dp,
    topIconLabelTextStyle: TextStyle,
    startIconLabelTextStyle: TextStyle,
    indicatorPadding: PaddingValues,
    topIconIndicatorToLabelVerticalPadding: Dp,
    noLabelIndicatorPadding: PaddingValues,
    startIconToLabelHorizontalPadding: Dp,
    contentPadding: PaddingValues,
    textColor: Color,
    iconColor: Color,
    indicatorColor: Color,
    modifier: Modifier,
    enabled: Boolean,
    label: @Composable (() -> Unit)?,
    iconPosition: NavigationItemIconPosition,
    interactionSource: MutableInteractionSource,
) {
    val styledIcon: @Composable () -> Unit = {
        CompositionLocalProvider(LocalContentColor provides iconColor, content = icon)
    }

    var itemWidth by remember { mutableIntStateOf(0) }

    Box(
        modifier
            .selectable(
                selected = selected,
                onClick = onClick,
                enabled = enabled,
                role = Role.Tab,
                interactionSource = interactionSource,
                indication = null,
            )
            .defaultMinSize(
                minWidth = LocalMinimumInteractiveComponentSize.current,
                minHeight = LocalMinimumInteractiveComponentSize.current,
            )
            .onSizeChanged { itemWidth = it.width },
        contentAlignment = Alignment.Center,
        propagateMinConstraints = true,
    ) {
        val isIconPositionTop = iconPosition == NavigationItemIconPosition.Top
        val indicatorAnimationProgress = animateIndicatorProgressAsState(selected)
        val iconPositionProgress by
            animateFloatAsState(
                targetValue = if (isIconPositionTop) 0f else 1f,
                // TODO Load the motionScheme tokens from the component tokens file
                animationSpec = MotionSchemeKeyTokens.DefaultSpatial.value(),
            )

        val styledLabel: @Composable (() -> Unit)? =
            if (label != null) {
                {
                    val useTopIconLabelTextStyle by remember {
                        derivedStateOf { iconPositionProgress < 0.5f }
                    }
                    StyledLabel(
                        selected = selected,
                        labelTextStyle =
                            if (useTopIconLabelTextStyle) topIconLabelTextStyle
                            else startIconLabelTextStyle,
                        color = textColor,
                        enabled = enabled,
                        animateColor = true,
                        content = label,
                    )
                }
            } else {
                null
            }

        var offsetInteractionSource: MappedInteractionSource? = null
        if (isIconPositionTop) {
            // The entire item is selectable, but only the indicator pill shows the ripple. To
            // achieve this, we re-map the coordinates of the item's InteractionSource into the
            // coordinates of the indicator.
            val density = LocalDensity.current
            val calculateDeltaOffset = {
                with(density) {
                    Offset(
                        (itemWidth - topIconIndicatorWidth.roundToPx()).toFloat() / 2,
                        IndicatorVerticalOffset.toPx(),
                    )
                }
            }
            offsetInteractionSource =
                remember(interactionSource, calculateDeltaOffset) {
                    MappedInteractionSource(interactionSource, calculateDeltaOffset)
                }
        }

        AnimatedNavigationItemLayout(
            interactionSource = offsetInteractionSource ?: interactionSource,
            indicatorColor = indicatorColor,
            indicatorShape = indicatorShape,
            indicatorAnimationProgress = { indicatorAnimationProgress.value.coerceAtLeast(0f) },
            icon = styledIcon,
            iconPosition = iconPosition,
            iconPositionProgress = { iconPositionProgress.coerceAtLeast(0f) },
            label = styledLabel,
            indicatorPadding = indicatorPadding,
            topIconIndicatorToLabelVerticalPadding = topIconIndicatorToLabelVerticalPadding,
            noLabelIndicatorPadding = noLabelIndicatorPadding,
            startIconToLabelHorizontalPadding = startIconToLabelHorizontalPadding,
            contentPadding = contentPadding,
        )
    }
}

@Composable
private fun NavigationItemLayout(
    interactionSource: InteractionSource,
    indicatorColor: Color,
    indicatorShape: Shape,
    icon: @Composable () -> Unit,
    iconPosition: NavigationItemIconPosition,
    label: @Composable (() -> Unit)?,
    indicatorAnimationProgress: () -> Float,
    indicatorPadding: PaddingValues,
    indicatorToLabelVerticalPadding: Dp,
    startIconToLabelHorizontalPadding: Dp,
    topIconItemPadding: PaddingValues,
    startIconItemPadding: PaddingValues,
) {
    Layout(
        modifier = Modifier.badgeBounds(),
        content = {
            // Create the indicator ripple.
            IndicatorRipple(interactionSource, indicatorShape)
            // Create the indicator. The indicator has a width-expansion animation which interferes
            // with the timing of the ripple, which is why they are separate composables.
            Indicator(indicatorColor, indicatorShape, indicatorAnimationProgress)

            Box(Modifier.layoutId(IconLayoutIdTag)) { icon() }

            if (label != null) {
                Box(Modifier.layoutId(LabelLayoutIdTag)) { label() }
            }
        },
        measurePolicy =
            if (label == null || iconPosition == NavigationItemIconPosition.Top) {
                TopIconOrIconOnlyMeasurePolicy(
                    label != null,
                    indicatorAnimationProgress,
                    indicatorPadding,
                    indicatorToLabelVerticalPadding,
                    topIconItemPadding,
                    noLabelCentered = true,
                )
            } else {
                StartIconMeasurePolicy(
                    indicatorAnimationProgress,
                    indicatorPadding,
                    startIconToLabelHorizontalPadding,
                    startIconItemPadding,
                )
            },
    )
}

@Composable
private fun AnimatedNavigationItemLayout(
    interactionSource: InteractionSource,
    indicatorColor: Color,
    indicatorShape: Shape,
    indicatorAnimationProgress: () -> Float,
    icon: @Composable () -> Unit,
    iconPosition: NavigationItemIconPosition,
    iconPositionProgress: () -> Float,
    label: @Composable (() -> Unit)?,
    indicatorPadding: PaddingValues,
    topIconIndicatorToLabelVerticalPadding: Dp,
    noLabelIndicatorPadding: PaddingValues,
    startIconToLabelHorizontalPadding: Dp,
    contentPadding: PaddingValues,
) {
    Layout(
        modifier = Modifier.badgeBounds(),
        content = {
            // Create the indicator ripple.
            IndicatorRipple(interactionSource, indicatorShape)
            // Create the indicator. The indicator has a width-expansion animation which interferes
            // with the timing of the ripple, which is why they are separate composables.
            Indicator(indicatorColor, indicatorShape, indicatorAnimationProgress)

            Box(Modifier.layoutId(IconLayoutIdTag)) { icon() }

            if (label != null) {
                Box(Modifier.layoutId(LabelLayoutIdTag)) { label() }
            }
        },
        measurePolicy =
            if (label != null) {
                AnimatedMeasurePolicy(
                    iconPosition = iconPosition,
                    iconPositionProgress = iconPositionProgress,
                    indicatorAnimationProgress = indicatorAnimationProgress,
                    indicatorPadding = indicatorPadding,
                    topIconIndicatorToLabelVerticalPadding = topIconIndicatorToLabelVerticalPadding,
                    startIconToLabelHorizontalPadding = startIconToLabelHorizontalPadding,
                    contentPadding = contentPadding,
                )
            } else {
                // If no label, default to circular indicator for the item.
                TopIconOrIconOnlyMeasurePolicy(
                    hasLabel = false,
                    indicatorAnimationProgress = indicatorAnimationProgress,
                    indicatorPadding = noLabelIndicatorPadding,
                    indicatorToLabelVerticalPadding = 0.dp,
                    topIconItemPadding = contentPadding,
                    noLabelCentered = false,
                )
            },
    )
}

private class TopIconOrIconOnlyMeasurePolicy(
    val hasLabel: Boolean,
    val indicatorAnimationProgress: () -> Float,
    val indicatorPadding: PaddingValues,
    val indicatorToLabelVerticalPadding: Dp,
    val topIconItemPadding: PaddingValues,
    val noLabelCentered: Boolean,
) : MeasurePolicy {
    override fun MeasureScope.measure(
        measurables: List<Measurable>,
        constraints: Constraints,
    ): MeasureResult {
        @Suppress("NAME_SHADOWING") val indicatorAnimationProgress = indicatorAnimationProgress()
        val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val indicatorHorizontalPadding =
            indicatorPadding.calculateStartPadding(layoutDirection) +
                indicatorPadding.calculateEndPadding(layoutDirection)
        val indicatorVerticalPadding =
            indicatorPadding.calculateTopPadding() + indicatorPadding.calculateBottomPadding()
        // When measuring icon, account for the indicator in its constraints.
        val iconPlaceable =
            measurables
                .fastFirst { it.layoutId == IconLayoutIdTag }
                .measure(
                    looseConstraints.offset(
                        horizontal = -indicatorHorizontalPadding.roundToPx(),
                        vertical = -indicatorVerticalPadding.roundToPx(),
                    )
                )
        // Next, when measuring the indicator and ripple, still need to obey looseConstraints.
        val totalIndicatorWidth = iconPlaceable.width + indicatorHorizontalPadding.roundToPx()
        val indicatorHeight = iconPlaceable.height + indicatorVerticalPadding.roundToPx()
        val animatedIndicatorWidth = (totalIndicatorWidth * indicatorAnimationProgress).roundToInt()
        val indicatorRipplePlaceable =
            measurables
                .fastFirst { it.layoutId == IndicatorRippleLayoutIdTag }
                .measure(
                    looseConstraints.constrain(
                        Constraints.fixed(width = totalIndicatorWidth, height = indicatorHeight)
                    )
                )
        val indicatorPlaceable =
            measurables
                .fastFirst { it.layoutId == IndicatorLayoutIdTag }
                .measure(
                    looseConstraints.constrain(
                        Constraints.fixed(width = animatedIndicatorWidth, height = indicatorHeight)
                    )
                )

        return if (hasLabel) {
            // When measuring label, account for the indicator and the padding between indicator and
            // label.
            val labelPlaceable =
                measurables
                    .fastFirst { it.layoutId == LabelLayoutIdTag }
                    .measure(
                        looseConstraints.offset(
                            vertical =
                                -(indicatorPlaceable.height +
                                    indicatorToLabelVerticalPadding.roundToPx())
                        )
                    )

            placeLabelAndTopIcon(
                labelPlaceable,
                iconPlaceable,
                indicatorRipplePlaceable,
                indicatorPlaceable,
                constraints,
                indicatorToLabelVerticalPadding,
                indicatorPadding.calculateTopPadding(),
                indicatorPadding.calculateBottomPadding(),
                topIconItemPadding.calculateTopPadding(),
                topIconItemPadding.calculateBottomPadding(),
                topIconItemPadding.calculateStartPadding(layoutDirection),
                topIconItemPadding.calculateEndPadding(layoutDirection),
            )
        } else {
            placeIcon(
                noLabelCentered,
                iconPlaceable,
                indicatorRipplePlaceable,
                indicatorPlaceable,
                topIconItemPadding,
                constraints,
            )
        }
    }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(
        measurables: List<IntrinsicMeasurable>,
        height: Int,
    ): Int {
        val iconWidth =
            measurables.fastFirst { it.layoutId == IconLayoutIdTag }.maxIntrinsicWidth(height)
        val labelWidth =
            measurables
                .fastFirstOrNull { it.layoutId == LabelLayoutIdTag }
                ?.maxIntrinsicWidth(height) ?: 0
        val indicatorHorizontalPadding =
            (indicatorPadding.calculateStartPadding(layoutDirection) +
                    indicatorPadding.calculateEndPadding(layoutDirection))
                .roundToPx()
        val itemHorizontalPadding =
            (topIconItemPadding.calculateStartPadding(layoutDirection) +
                    topIconItemPadding.calculateEndPadding(layoutDirection))
                .roundToPx()

        return maxOf(labelWidth, iconWidth + indicatorHorizontalPadding) + itemHorizontalPadding
    }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
    ): Int {
        val iconHeight =
            measurables.fastFirst { it.layoutId == IconLayoutIdTag }.maxIntrinsicHeight(width)
        val labelHeight =
            measurables
                .fastFirstOrNull { it.layoutId == LabelLayoutIdTag }
                ?.maxIntrinsicHeight(width) ?: 0
        val paddings =
            (topIconItemPadding.calculateTopPadding() +
                    topIconItemPadding.calculateBottomPadding() +
                    indicatorPadding.calculateTopPadding() +
                    indicatorPadding.calculateBottomPadding() +
                    indicatorToLabelVerticalPadding)
                .roundToPx()

        return iconHeight + labelHeight + paddings
    }
}

private class StartIconMeasurePolicy(
    val indicatorAnimationProgress: () -> Float,
    val indicatorPadding: PaddingValues,
    val startIconToLabelHorizontalPadding: Dp,
    val startIconItemPadding: PaddingValues,
) : MeasurePolicy {
    override fun MeasureScope.measure(
        measurables: List<Measurable>,
        constraints: Constraints,
    ): MeasureResult {
        @Suppress("NAME_SHADOWING") val indicatorAnimationProgress = indicatorAnimationProgress()
        val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        // When measuring icon, account for the indicator in its constraints.
        val iconPlaceable =
            measurables.fastFirst { it.layoutId == IconLayoutIdTag }.measure(looseConstraints)
        // When measuring the label, account for the indicator, the icon, and the padding between
        // icon and label.
        val labelPlaceable =
            measurables
                .fastFirst { it.layoutId == LabelLayoutIdTag }
                .measure(
                    looseConstraints.offset(
                        horizontal =
                            -(iconPlaceable.width + startIconToLabelHorizontalPadding.roundToPx())
                    )
                )

        val indicatorHorizontalPadding =
            indicatorPadding.calculateStartPadding(layoutDirection) +
                indicatorPadding.calculateEndPadding(layoutDirection)
        val indicatorVerticalPadding =
            indicatorPadding.calculateTopPadding() + indicatorPadding.calculateBottomPadding()
        val totalIndicatorWidth =
            iconPlaceable.width +
                labelPlaceable.width +
                (startIconToLabelHorizontalPadding + indicatorHorizontalPadding).roundToPx()
        val indicatorHeight =
            max(iconPlaceable.height, labelPlaceable.height) + indicatorVerticalPadding.roundToPx()
        val animatedIndicatorWidth = (totalIndicatorWidth * indicatorAnimationProgress).roundToInt()
        // When measuring the indicator and ripple, still need to obey looseConstraints.
        val indicatorRipplePlaceable =
            measurables
                .fastFirst { it.layoutId == IndicatorRippleLayoutIdTag }
                .measure(
                    looseConstraints.constrain(
                        Constraints.fixed(width = totalIndicatorWidth, height = indicatorHeight)
                    )
                )
        val indicatorPlaceable =
            measurables
                .fastFirst { it.layoutId == IndicatorLayoutIdTag }
                .measure(
                    looseConstraints.constrain(
                        Constraints.fixed(width = animatedIndicatorWidth, height = indicatorHeight)
                    )
                )

        return placeLabelAndStartIcon(
            labelPlaceable,
            iconPlaceable,
            indicatorRipplePlaceable,
            indicatorPlaceable,
            constraints,
            startIconToLabelHorizontalPadding,
            startIconItemPadding,
        )
    }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(
        measurables: List<IntrinsicMeasurable>,
        height: Int,
    ): Int {
        val iconWidth =
            measurables.fastFirst { it.layoutId == IconLayoutIdTag }.maxIntrinsicWidth(height)
        val labelWidth =
            measurables.fastFirst { it.layoutId == LabelLayoutIdTag }.maxIntrinsicWidth(height)
        val paddings =
            (indicatorPadding.calculateStartPadding(layoutDirection) +
                    indicatorPadding.calculateEndPadding(layoutDirection) +
                    startIconToLabelHorizontalPadding +
                    startIconItemPadding.calculateStartPadding(layoutDirection) +
                    startIconItemPadding.calculateEndPadding(layoutDirection))
                .roundToPx()

        return iconWidth + labelWidth + paddings
    }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
    ): Int {
        val iconHeight =
            measurables.fastFirst { it.layoutId == IconLayoutIdTag }.maxIntrinsicHeight(width)
        val labelHeight =
            measurables.fastFirst { it.layoutId == LabelLayoutIdTag }.maxIntrinsicHeight(width)
        val paddings =
            (indicatorPadding.calculateTopPadding() +
                    indicatorPadding.calculateBottomPadding() +
                    startIconItemPadding.calculateStartPadding(layoutDirection) +
                    startIconItemPadding.calculateEndPadding(layoutDirection))
                .roundToPx()

        return max(iconHeight, labelHeight) + paddings
    }
}

private class FullIndicatorNavigationItemMeasurePolicy(
    val iconPosition: NavigationItemIconPosition,
    val indicatorAnimationProgress: () -> Float,
    val indicatorPadding: PaddingValues,
    val iconToLabelSpacing: Dp,
    val itemPadding: PaddingValues,
) : MeasurePolicy {
    override fun MeasureScope.measure(
        measurables: List<Measurable>,
        constraints: Constraints,
    ): MeasureResult {
        @Suppress("NAME_SHADOWING") val indicatorAnimationProgress = indicatorAnimationProgress()
        val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val isTopIcon = iconPosition == NavigationItemIconPosition.Top

        val indicatorHorizontalPaddingPx =
            (indicatorPadding.calculateStartPadding(layoutDirection) +
                    indicatorPadding.calculateEndPadding(layoutDirection))
                .roundToPx()
        val indicatorVerticalPaddingPx =
            (indicatorPadding.calculateTopPadding() + indicatorPadding.calculateBottomPadding())
                .roundToPx()
        val itemHorizontalPaddingPx =
            itemPadding.calculateStartPadding(layoutDirection).roundToPx() +
                itemPadding.calculateEndPadding(layoutDirection).roundToPx()
        val itemVerticalPaddingPx =
            itemPadding.calculateTopPadding().roundToPx() +
                itemPadding.calculateBottomPadding().roundToPx()

        val iconPlaceable =
            measurables
                .fastFirstOrNull { it.layoutId == IconLayoutIdTag }
                ?.measure(
                    looseConstraints.offset(
                        horizontal = -itemHorizontalPaddingPx,
                        vertical = -itemVerticalPaddingPx,
                    )
                )
        val iconWidth = iconPlaceable?.width ?: 0
        val iconHeight = iconPlaceable?.height ?: 0
        val iconToLabelSpacingPx =
            if (if (isTopIcon) iconHeight > 0 else iconWidth > 0) {
                iconToLabelSpacing.roundToPx()
            } else {
                0
            }
        val labelPlaceable =
            measurables
                .fastFirstOrNull { it.layoutId == LabelLayoutIdTag }
                ?.measure(
                    if (isTopIcon) {
                        looseConstraints.offset(
                            horizontal = -(itemHorizontalPaddingPx + indicatorHorizontalPaddingPx),
                            vertical =
                                -(itemVerticalPaddingPx +
                                    indicatorVerticalPaddingPx +
                                    iconHeight +
                                    iconToLabelSpacingPx),
                        )
                    } else {
                        looseConstraints.offset(
                            horizontal =
                                -(itemHorizontalPaddingPx +
                                    indicatorHorizontalPaddingPx +
                                    iconWidth +
                                    iconToLabelSpacingPx),
                            vertical = -(itemVerticalPaddingPx + indicatorVerticalPaddingPx),
                        )
                    }
                )

        val labelWidth = labelPlaceable?.width ?: 0
        val labelHeight = labelPlaceable?.height ?: 0
        val appliedSpacingPx =
            if (
                if (isTopIcon) iconHeight > 0 && labelHeight > 0
                else iconWidth > 0 && labelWidth > 0
            ) {
                iconToLabelSpacingPx
            } else {
                0
            }

        val contentBlockWidth =
            if (isTopIcon) {
                max(iconWidth, labelWidth)
            } else {
                iconWidth + appliedSpacingPx + labelWidth
            }
        val contentBlockHeight =
            if (isTopIcon) {
                iconHeight + appliedSpacingPx + labelHeight
            } else {
                max(iconHeight, labelHeight)
            }

        val baseIndicatorWidth = contentBlockWidth + indicatorHorizontalPaddingPx
        val baseIndicatorHeight = contentBlockHeight + indicatorVerticalPaddingPx
        val totalIndicatorWidth =
            max(baseIndicatorWidth, constraints.minWidth - itemHorizontalPaddingPx)
        val indicatorHeight =
            max(baseIndicatorHeight, constraints.minHeight - itemVerticalPaddingPx)
        val animatedIndicatorWidth = (totalIndicatorWidth * indicatorAnimationProgress).roundToInt()

        val indicatorConstraints =
            looseConstraints.offset(
                horizontal = -itemHorizontalPaddingPx,
                vertical = -itemVerticalPaddingPx,
            )
        val indicatorRipplePlaceable =
            measurables
                .fastFirst { it.layoutId == IndicatorRippleLayoutIdTag }
                .measure(
                    indicatorConstraints.constrain(
                        Constraints.fixed(width = totalIndicatorWidth, height = indicatorHeight)
                    )
                )
        val indicatorPlaceable =
            measurables
                .fastFirst { it.layoutId == IndicatorLayoutIdTag }
                .measure(
                    indicatorConstraints.constrain(
                        Constraints.fixed(width = animatedIndicatorWidth, height = indicatorHeight)
                    )
                )

        return placeFullIndicatorNavigationItem(
            isTopIcon = isTopIcon,
            iconPlaceable = iconPlaceable,
            labelPlaceable = labelPlaceable,
            indicatorRipplePlaceable = indicatorRipplePlaceable,
            indicatorPlaceable = indicatorPlaceable,
            constraints = constraints,
            appliedSpacingPx = appliedSpacingPx,
            contentBlockWidth = contentBlockWidth,
            contentBlockHeight = contentBlockHeight,
            indicatorPadding = indicatorPadding,
            itemPadding = itemPadding,
        )
    }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(
        measurables: List<IntrinsicMeasurable>,
        height: Int,
    ): Int {
        val iconMeasurable = measurables.fastFirstOrNull { it.layoutId == IconLayoutIdTag }
        val labelMeasurable = measurables.fastFirstOrNull { it.layoutId == LabelLayoutIdTag }
        val iconWidth = iconMeasurable?.maxIntrinsicWidth(height) ?: 0
        val labelWidth = labelMeasurable?.maxIntrinsicWidth(height) ?: 0
        val isTopIcon = iconPosition == NavigationItemIconPosition.Top
        val spacing =
            if (!isTopIcon && iconWidth > 0 && labelWidth > 0) {
                iconToLabelSpacing.roundToPx()
            } else {
                0
            }
        val contentWidth =
            if (isTopIcon) {
                maxOf(iconWidth, labelWidth)
            } else {
                iconWidth + spacing + labelWidth
            }
        val indicatorHorizontalPadding =
            (indicatorPadding.calculateStartPadding(layoutDirection) +
                    indicatorPadding.calculateEndPadding(layoutDirection))
                .roundToPx()
        val itemHorizontalPadding =
            (itemPadding.calculateStartPadding(layoutDirection) +
                    itemPadding.calculateEndPadding(layoutDirection))
                .roundToPx()

        return contentWidth + indicatorHorizontalPadding + itemHorizontalPadding
    }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
    ): Int {
        val iconMeasurable = measurables.fastFirstOrNull { it.layoutId == IconLayoutIdTag }
        val labelMeasurable = measurables.fastFirstOrNull { it.layoutId == LabelLayoutIdTag }
        val iconHeight = iconMeasurable?.maxIntrinsicHeight(width) ?: 0
        val labelHeight = labelMeasurable?.maxIntrinsicHeight(width) ?: 0
        val isTopIcon = iconPosition == NavigationItemIconPosition.Top
        val spacing =
            if (isTopIcon && iconHeight > 0 && labelHeight > 0) {
                iconToLabelSpacing.roundToPx()
            } else {
                0
            }
        val contentHeight =
            if (isTopIcon) {
                iconHeight + spacing + labelHeight
            } else {
                maxOf(iconHeight, labelHeight)
            }
        val indicatorVerticalPadding =
            (indicatorPadding.calculateTopPadding() + indicatorPadding.calculateBottomPadding())
                .roundToPx()
        val itemVerticalPadding =
            (itemPadding.calculateTopPadding() + itemPadding.calculateBottomPadding()).roundToPx()

        return contentHeight + indicatorVerticalPadding + itemVerticalPadding
    }
}

private class AnimatedMeasurePolicy(
    val iconPosition: NavigationItemIconPosition,
    val iconPositionProgress: () -> Float,
    val indicatorAnimationProgress: () -> Float,
    val indicatorPadding: PaddingValues,
    val topIconIndicatorToLabelVerticalPadding: Dp,
    val startIconToLabelHorizontalPadding: Dp,
    val contentPadding: PaddingValues,
) : MeasurePolicy {
    override fun MeasureScope.measure(
        measurables: List<Measurable>,
        constraints: Constraints,
    ): MeasureResult {
        @Suppress("NAME_SHADOWING") val indicatorAnimationProgress = indicatorAnimationProgress()
        val iconPositionProgressValue = iconPositionProgress()
        val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)

        val iconPlaceable =
            measurables.fastFirst { it.layoutId == IconLayoutIdTag }.measure(looseConstraints)

        val labelPlaceable =
            measurables.fastFirst { it.layoutId == LabelLayoutIdTag }.measure(looseConstraints)

        if (indicatorPadding is DynamicPaddingValues) {
            indicatorPadding.progress = iconPositionProgressValue
        }

        val indicatorHorizontalPadding =
            indicatorPadding.calculateStartPadding(layoutDirection) +
                indicatorPadding.calculateEndPadding(layoutDirection)
        val indicatorVerticalPadding =
            indicatorPadding.calculateTopPadding() + indicatorPadding.calculateBottomPadding()
        val topIconIndicatorWidth = iconPlaceable.width
        val topIconIndicatorHeight = iconPlaceable.height

        val startIconIndicatorWidth =
            iconPlaceable.width +
                labelPlaceable.width +
                (startIconToLabelHorizontalPadding).roundToPx()

        val startIconIndicatorHeight = max(iconPlaceable.height, labelPlaceable.height)

        val indicatorWidthProgress =
            lerp(topIconIndicatorWidth, startIconIndicatorWidth, iconPositionProgressValue) +
                indicatorHorizontalPadding.roundToPx()
        val animatedIndicatorWidth =
            (indicatorWidthProgress * indicatorAnimationProgress).roundToInt()
        val indicatorHeightProgress =
            lerp(topIconIndicatorHeight, startIconIndicatorHeight, iconPositionProgressValue) +
                indicatorVerticalPadding.roundToPx()

        val indicatorRipplePlaceable =
            measurables
                .fastFirst { it.layoutId == IndicatorRippleLayoutIdTag }
                .measure(
                    looseConstraints.constrain(
                        Constraints.fixed(
                            width = indicatorWidthProgress,
                            height = indicatorHeightProgress,
                        )
                    )
                )
        val indicatorPlaceable =
            measurables
                .fastFirst { it.layoutId == IndicatorLayoutIdTag }
                .measure(
                    looseConstraints.constrain(
                        Constraints.fixed(
                            width = animatedIndicatorWidth,
                            height = indicatorHeightProgress,
                        )
                    )
                )

        return placeAnimatedLabelAndIcon(
            iconPosition = iconPosition,
            iconPositionProgress = iconPositionProgress,
            labelPlaceable = labelPlaceable,
            iconPlaceable = iconPlaceable,
            indicatorRipplePlaceable = indicatorRipplePlaceable,
            indicatorPlaceable = indicatorPlaceable,
            indicatorPadding = indicatorPadding,
            topIconIndicatorWidth = topIconIndicatorWidth,
            constraints = looseConstraints,
            topIconIndicatorToLabelVerticalPadding = topIconIndicatorToLabelVerticalPadding,
            startIconToLabelHorizontalPadding = startIconToLabelHorizontalPadding,
            contentPadding = contentPadding,
        )
    }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(
        measurables: List<IntrinsicMeasurable>,
        height: Int,
    ): Int {
        val iconWidth =
            measurables.fastFirst { it.layoutId == IconLayoutIdTag }.maxIntrinsicWidth(height)
        val labelWidth =
            measurables.fastFirst { it.layoutId == LabelLayoutIdTag }.maxIntrinsicWidth(height)

        val indicatorHorizontalPadding =
            (indicatorPadding.calculateStartPadding(layoutDirection) +
                    indicatorPadding.calculateEndPadding(layoutDirection))
                .roundToPx()
        val itemHorizontalPadding =
            (contentPadding.calculateStartPadding(layoutDirection) +
                    contentPadding.calculateEndPadding(layoutDirection))
                .roundToPx()

        return if (iconPosition == NavigationItemIconPosition.Top) {
            val paddings = indicatorHorizontalPadding + itemHorizontalPadding
            maxOf(labelWidth, (iconWidth + paddings))
        } else {
            val paddings =
                indicatorHorizontalPadding +
                    startIconToLabelHorizontalPadding.roundToPx() +
                    itemHorizontalPadding
            iconWidth + labelWidth + paddings
        }
    }
}

/** Places the provided [Placeable]s in the correct position. */
private fun MeasureScope.placeIcon(
    centered: Boolean,
    iconPlaceable: Placeable,
    indicatorRipplePlaceable: Placeable,
    indicatorPlaceable: Placeable,
    contentPadding: PaddingValues,
    constraints: Constraints,
): MeasureResult {
    val startPadding = contentPadding.calculateStartPadding(layoutDirection).roundToPx()
    val endPadding = contentPadding.calculateEndPadding(layoutDirection).roundToPx()
    val topPadding = contentPadding.calculateTopPadding().roundToPx()
    val bottomPadding = contentPadding.calculateBottomPadding().roundToPx()
    val noPaddingsWidth = indicatorRipplePlaceable.width
    val width = constraints.constrainWidth(noPaddingsWidth + startPadding + endPadding)
    val noPaddingsHeight = indicatorRipplePlaceable.height
    val height = constraints.constrainHeight(noPaddingsHeight + topPadding + bottomPadding)

    val centeringHorizontalOffset =
        if (centered) (width - indicatorRipplePlaceable.width) / 2 else 0
    val centeringVerticalOffset =
        if (centered) (height - indicatorRipplePlaceable.height) / 2 else 0
    val horizontalOffset = centeringHorizontalOffset + startPadding
    val verticalOffset = centeringVerticalOffset + topPadding

    val indicatorX = (noPaddingsWidth - indicatorPlaceable.width) / 2
    val indicatorY = (noPaddingsHeight - indicatorPlaceable.height) / 2
    val iconX = (noPaddingsWidth - iconPlaceable.width) / 2
    val iconY = (noPaddingsHeight - iconPlaceable.height) / 2
    val rippleX = (noPaddingsWidth - indicatorRipplePlaceable.width) / 2
    val rippleY = (noPaddingsHeight - indicatorRipplePlaceable.height) / 2

    return layout(width, height) {
        indicatorPlaceable.placeRelative(horizontalOffset + indicatorX, verticalOffset + indicatorY)
        iconPlaceable.placeRelative(horizontalOffset + iconX, verticalOffset + iconY)
        indicatorRipplePlaceable.placeRelative(horizontalOffset + rippleX, verticalOffset + rippleY)
    }
}

/**
 * Places the provided [Placeable]s in the correct position.
 *
 * @param labelPlaceable text label placeable inside this item
 * @param iconPlaceable icon placeable inside this item
 * @param indicatorRipplePlaceable indicator ripple placeable inside this item
 * @param indicatorPlaceable indicator placeable inside this item, if it exists
 * @param constraints constraints of the item
 * @param indicatorToLabelVerticalPadding the padding between the bottom of the indicator and the
 *   top of the label
 * @param indicatorPaddingTop top vertical padding of the indicator
 * @param indicatorPaddingBottom bottom vertical padding of the indicator
 * @param topIconItemTopPadding top padding of the item
 * @param topIconItemBottomPadding bottom padding of the item
 * @param topIconItemStartPadding start padding of the item
 * @param topIconItemEndPadding end padding of the item
 */
private fun MeasureScope.placeLabelAndTopIcon(
    labelPlaceable: Placeable,
    iconPlaceable: Placeable,
    indicatorRipplePlaceable: Placeable,
    indicatorPlaceable: Placeable,
    constraints: Constraints,
    indicatorToLabelVerticalPadding: Dp,
    indicatorPaddingTop: Dp,
    indicatorPaddingBottom: Dp,
    topIconItemTopPadding: Dp,
    topIconItemBottomPadding: Dp,
    topIconItemStartPadding: Dp,
    topIconItemEndPadding: Dp,
): MeasureResult {
    val width =
        constraints.constrainWidth(maxOf(labelPlaceable.width, indicatorRipplePlaceable.width))
    val contentHeight =
        indicatorRipplePlaceable.height +
            indicatorToLabelVerticalPadding.toPx() +
            labelPlaceable.height
    val height =
        constraints.constrainHeight(
            (contentHeight + topIconItemTopPadding.toPx() + topIconItemBottomPadding.toPx())
                .roundToInt()
        )

    val iconY = (topIconItemTopPadding + indicatorPaddingTop).roundToPx()
    val iconX = (width - iconPlaceable.width) / 2
    val indicatorX = (width - indicatorPlaceable.width) / 2
    val indicatorY = iconY - indicatorPaddingTop.roundToPx()
    val labelX = (width - labelPlaceable.width) / 2
    // Label should be fixed padding below icon.
    val labelY =
        iconY +
            iconPlaceable.height +
            (indicatorPaddingBottom + indicatorToLabelVerticalPadding).roundToPx()
    val rippleX = (width - indicatorRipplePlaceable.width) / 2
    val rippleY = indicatorY

    val startPaddingX = topIconItemStartPadding.roundToPx()
    val contentWidth = width + startPaddingX + topIconItemEndPadding.roundToPx()
    return layout(contentWidth, height) {
        indicatorPlaceable.placeRelative(startPaddingX + indicatorX, indicatorY)
        labelPlaceable.placeRelative(startPaddingX + labelX, labelY)
        iconPlaceable.placeRelative(startPaddingX + iconX, iconY)
        indicatorRipplePlaceable.placeRelative(startPaddingX + rippleX, rippleY)
    }
}

/**
 * Places the provided [Placeable]s in the correct position.
 *
 * @param labelPlaceable text label placeable inside this item
 * @param iconPlaceable icon placeable inside this item
 * @param indicatorRipplePlaceable indicator ripple placeable inside this item
 * @param indicatorPlaceable indicator placeable inside this item
 * @param constraints constraints of the item
 * @param startIconToLabelHorizontalPadding the padding between end of the icon and the start of the
 *   label of this item
 */
private fun MeasureScope.placeLabelAndStartIcon(
    labelPlaceable: Placeable,
    iconPlaceable: Placeable,
    indicatorRipplePlaceable: Placeable,
    indicatorPlaceable: Placeable,
    constraints: Constraints,
    startIconToLabelHorizontalPadding: Dp,
    startIconItemPadding: PaddingValues,
): MeasureResult {
    val contentWidth = constraints.constrainWidth(indicatorRipplePlaceable.width)
    val contentHeight = constraints.constrainHeight(indicatorRipplePlaceable.height)

    val indicatorX = (contentWidth - indicatorPlaceable.width) / 2
    val indicatorY = (contentHeight - indicatorPlaceable.height) / 2
    val iconY = (contentHeight - iconPlaceable.height) / 2
    val labelY = (contentHeight - labelPlaceable.height) / 2
    val itemContentWidth =
        iconPlaceable.width + startIconToLabelHorizontalPadding.roundToPx() + labelPlaceable.width
    val iconX = (contentWidth - itemContentWidth) / 2
    val labelX = iconX + iconPlaceable.width + startIconToLabelHorizontalPadding.roundToPx()
    val rippleX = (contentWidth - indicatorRipplePlaceable.width) / 2
    val rippleY = (contentHeight - indicatorRipplePlaceable.height) / 2

    val startPadding = startIconItemPadding.calculateStartPadding(layoutDirection).roundToPx()
    val endPadding = startIconItemPadding.calculateEndPadding(layoutDirection).roundToPx()
    val topPadding = startIconItemPadding.calculateTopPadding().roundToPx()
    val bottomPadding = startIconItemPadding.calculateBottomPadding().roundToPx()

    val width = contentWidth + startPadding + endPadding
    val height = contentHeight + topPadding + bottomPadding
    return layout(width, height) {
        indicatorPlaceable.placeRelative(startPadding + indicatorX, topPadding + indicatorY)
        labelPlaceable.placeRelative(startPadding + labelX, topPadding + labelY)
        iconPlaceable.placeRelative(startPadding + iconX, topPadding + iconY)
        indicatorRipplePlaceable.placeRelative(startPadding + rippleX, topPadding + rippleY)
    }
}

private fun MeasureScope.placeAnimatedLabelAndIcon(
    iconPosition: NavigationItemIconPosition,
    iconPositionProgress: () -> Float,
    labelPlaceable: Placeable,
    iconPlaceable: Placeable,
    indicatorRipplePlaceable: Placeable,
    indicatorPlaceable: Placeable,
    topIconIndicatorWidth: Int,
    constraints: Constraints,
    topIconIndicatorToLabelVerticalPadding: Dp,
    indicatorPadding: PaddingValues,
    startIconToLabelHorizontalPadding: Dp,
    contentPadding: PaddingValues,
): MeasureResult {
    @Suppress("NAME_SHADOWING") val iconPositionProgress = iconPositionProgress()
    val isIconPositionTop = iconPosition == NavigationItemIconPosition.Top
    val startPadding = contentPadding.calculateStartPadding(layoutDirection).roundToPx()
    val endPadding = contentPadding.calculateEndPadding(layoutDirection).roundToPx()
    val topPadding = contentPadding.calculateTopPadding().roundToPx()
    val bottomPadding = contentPadding.calculateBottomPadding().roundToPx()
    val widthTopIcon =
        constraints.constrainWidth(
            maxOf(
                labelPlaceable.width + startPadding + endPadding,
                (topIconIndicatorWidth + startPadding + endPadding) +
                    (indicatorPadding.calculateEndPadding(layoutDirection) +
                            indicatorPadding.calculateStartPadding(layoutDirection))
                        .roundToPx(),
            )
        )
    val widthStartIcon =
        constraints.constrainWidth(indicatorRipplePlaceable.width + startPadding + endPadding)

    val width = widthTopIcon + (widthStartIcon - widthTopIcon) * iconPositionProgress
    val heightTopIcon =
        constraints.constrainHeight(
            (indicatorRipplePlaceable.height +
                    topIconIndicatorToLabelVerticalPadding.toPx() +
                    labelPlaceable.height +
                    topPadding +
                    bottomPadding)
                .roundToInt()
        )
    val heightStartIcon =
        constraints.constrainHeight(indicatorRipplePlaceable.height + topPadding + bottomPadding)
    val height = lerp(heightTopIcon, heightStartIcon, iconPositionProgress)

    val iconX = indicatorPadding.calculateStartPadding(layoutDirection).roundToPx()

    val iconYTopIcon = indicatorPadding.calculateTopPadding().roundToPx()
    val iconYStartIcon = (height - iconPlaceable.height) / 2 - iconYTopIcon

    val iconY = lerp(0, iconYStartIcon, iconPositionProgress) + iconYTopIcon
    val indicatorHorizontalPadding =
        indicatorPadding.calculateStartPadding(layoutDirection) +
            indicatorPadding.calculateEndPadding(layoutDirection)

    val labelXTopIcon =
        (iconPlaceable.width + indicatorHorizontalPadding.roundToPx() - labelPlaceable.width) / 2

    val labelYTopIcon =
        iconY +
            iconPlaceable.height +
            (indicatorPadding.calculateBottomPadding() + topIconIndicatorToLabelVerticalPadding)
                .roundToPx()

    val labelXStartIconHorizontalOffset =
        if (isIconPositionTop && iconPositionProgress > 0f) {
            0f
        } else {
            startPadding * (1f - iconPositionProgress)
        }
    val labelXStartIcon =
        iconX + iconPlaceable.width + startIconToLabelHorizontalPadding.roundToPx() -
            labelXStartIconHorizontalOffset
    val labelYStartIcon = (height - labelPlaceable.height) / 2
    val labelX =
        if (iconPositionProgress < 0.5f) labelXTopIcon else labelXStartIcon * iconPositionProgress
    val labelY = if (iconPositionProgress < 0.5f) labelYTopIcon else labelYStartIcon
    return layout(width.roundToInt(), height) {
        indicatorPlaceable.placeRelativeWithLayer(startPadding, topPadding)
        iconPlaceable.placeRelativeWithLayer(startPadding + iconX, topPadding + iconY)
        labelPlaceable.placeRelativeWithLayer(
            x = startPadding + labelX.toInt(),
            y = topPadding + labelY,
            layerBlock = {
                alpha = 4 * (iconPositionProgress - 0.5f) * (iconPositionProgress - 0.5f)
            },
        )
        indicatorRipplePlaceable.placeRelativeWithLayer(startPadding, topPadding)
    }
}

/** Places the provided [Placeable]s for a [FullIndicatorNavigationItem]. */
private fun MeasureScope.placeFullIndicatorNavigationItem(
    isTopIcon: Boolean,
    iconPlaceable: Placeable?,
    labelPlaceable: Placeable?,
    indicatorRipplePlaceable: Placeable,
    indicatorPlaceable: Placeable,
    constraints: Constraints,
    appliedSpacingPx: Int,
    contentBlockWidth: Int,
    contentBlockHeight: Int,
    indicatorPadding: PaddingValues,
    itemPadding: PaddingValues,
): MeasureResult {
    val startPadding = itemPadding.calculateStartPadding(layoutDirection).roundToPx()
    val endPadding = itemPadding.calculateEndPadding(layoutDirection).roundToPx()
    val topPadding = itemPadding.calculateTopPadding().roundToPx()
    val bottomPadding = itemPadding.calculateBottomPadding().roundToPx()

    val width =
        constraints.constrainWidth(indicatorRipplePlaceable.width + startPadding + endPadding)
    val height =
        constraints.constrainHeight(indicatorRipplePlaceable.height + topPadding + bottomPadding)
    val contentWidth = (width - startPadding - endPadding).coerceAtLeast(0)
    val contentHeight = (height - topPadding - bottomPadding).coerceAtLeast(0)

    val indicatorX = (contentWidth - indicatorPlaceable.width) / 2
    val indicatorY = (contentHeight - indicatorPlaceable.height) / 2
    val rippleX = (contentWidth - indicatorRipplePlaceable.width) / 2
    val rippleY = (contentHeight - indicatorRipplePlaceable.height) / 2

    val indicatorStartPadding = indicatorPadding.calculateStartPadding(layoutDirection).roundToPx()
    val indicatorEndPadding = indicatorPadding.calculateEndPadding(layoutDirection).roundToPx()
    val indicatorTopPadding = indicatorPadding.calculateTopPadding().roundToPx()
    val indicatorBottomPadding = indicatorPadding.calculateBottomPadding().roundToPx()
    val innerContentWidth = contentWidth - indicatorStartPadding - indicatorEndPadding
    val innerContentHeight = contentHeight - indicatorTopPadding - indicatorBottomPadding
    val innerStart = startPadding + indicatorStartPadding
    val innerTop = topPadding + indicatorTopPadding

    return layout(width, height) {
        indicatorPlaceable.placeRelative(startPadding + indicatorX, topPadding + indicatorY)
        if (isTopIcon) {
            val blockTop = (innerContentHeight - contentBlockHeight) / 2
            iconPlaceable?.placeRelative(
                innerStart + (innerContentWidth - iconPlaceable.width) / 2,
                innerTop + blockTop,
            )
            labelPlaceable?.placeRelative(
                innerStart + (innerContentWidth - labelPlaceable.width) / 2,
                innerTop + blockTop + (iconPlaceable?.height ?: 0) + appliedSpacingPx,
            )
        } else {
            val blockStart = (innerContentWidth - contentBlockWidth) / 2
            iconPlaceable?.placeRelative(
                innerStart + blockStart,
                innerTop + (innerContentHeight - iconPlaceable.height) / 2,
            )
            labelPlaceable?.placeRelative(
                innerStart + blockStart + (iconPlaceable?.width ?: 0) + appliedSpacingPx,
                innerTop + (innerContentHeight - labelPlaceable.height) / 2,
            )
        }
        indicatorRipplePlaceable.placeRelative(startPadding + rippleX, topPadding + rippleY)
    }
}

@Composable
private fun StyledLabel(
    selected: Boolean,
    labelTextStyle: TextStyle,
    color: Color,
    enabled: Boolean,
    animateColor: Boolean,
    content: @Composable () -> Unit,
) {
    val textColor =
        if (animateColor) {
            val colorAnimationSpec = MotionSchemeKeyTokens.DefaultEffects.value<Color>()
            animateColorAsState(targetValue = color, animationSpec = colorAnimationSpec).value
        } else {
            color
        }
    ProvideContentColorTextStyle(
        contentColor = textColor,
        textStyle = labelTextStyle,
        content = content,
    )
}

@Composable
private fun animateIndicatorProgressAsState(selected: Boolean) =
    animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        // TODO Load the motionScheme tokens from the component tokens file
        animationSpec = MotionSchemeKeyTokens.DefaultSpatial.value(),
    )

@Composable
private fun IndicatorRipple(interactionSource: InteractionSource, indicatorShape: Shape) {
    Box(
        Modifier.layoutId(IndicatorRippleLayoutIdTag)
            .clip(indicatorShape)
            .indication(interactionSource, ripple(focusRingShape = indicatorShape))
    )
}

@Composable
private fun Indicator(
    indicatorColor: Color,
    indicatorShape: Shape,
    indicatorAnimationProgress: () -> Float,
) {
    Box(
        Modifier.layoutId(IndicatorLayoutIdTag)
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = indicatorAnimationProgress()
            }
            .background(color = indicatorColor, shape = indicatorShape)
    )
}

internal class DynamicPaddingValues(
    val collapsedPaddingValues: PaddingValues,
    val expandedPaddingValues: PaddingValues,
    isExpanded: Boolean,
) : PaddingValues {

    var progress: Float = if (isExpanded) 1f else 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
        }

    override fun calculateBottomPadding(): Dp {
        return lerp(
            collapsedPaddingValues.calculateBottomPadding(),
            expandedPaddingValues.calculateBottomPadding(),
            progress,
        )
    }

    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp {
        return lerp(
            collapsedPaddingValues.calculateLeftPadding(layoutDirection),
            expandedPaddingValues.calculateLeftPadding(layoutDirection),
            progress,
        )
    }

    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp {
        return lerp(
            collapsedPaddingValues.calculateRightPadding(layoutDirection),
            expandedPaddingValues.calculateRightPadding(layoutDirection),
            progress,
        )
    }

    override fun calculateTopPadding(): Dp {
        return lerp(
            collapsedPaddingValues.calculateTopPadding(),
            expandedPaddingValues.calculateTopPadding(),
            progress,
        )
    }
}

private fun maxOfSpecified(a: Dp, b: Dp): Dp =
    when {
        a.isSpecified && b.isSpecified -> maxOf(a, b)
        a.isSpecified -> a
        else -> b
    }

private const val IndicatorRippleLayoutIdTag: String = "indicatorRipple"
private const val IndicatorLayoutIdTag: String = "indicator"
private const val IconLayoutIdTag: String = "icon"
private const val LabelLayoutIdTag: String = "label"

private val IndicatorVerticalOffset: Dp
    get() = 12.dp
