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

import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.action.RemoteAction
import androidx.compose.remote.creation.compose.capture.RemoteDensity
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteArrangement
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteLayoutDirection
import androidx.compose.remote.creation.compose.layout.RemotePaddingValues
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.layout.RemoteRowScope
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.remote.creation.compose.layout.remoteComponent
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.RemoteRole
import androidx.compose.remote.creation.compose.modifier.clickable
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.drawWithContent
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.height
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.role
import androidx.compose.remote.creation.compose.modifier.semantics
import androidx.compose.remote.creation.compose.modifier.widthIn
import androidx.compose.remote.creation.compose.shapes.RemoteOutline
import androidx.compose.remote.creation.compose.shapes.RemoteShape
import androidx.compose.remote.creation.compose.state.RemoteBoolean
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteDp
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.clamp
import androidx.compose.remote.creation.compose.state.max
import androidx.compose.remote.creation.compose.state.min
import androidx.compose.remote.creation.compose.state.rb
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.sqrt
import androidx.compose.remote.creation.compose.state.toRemoteDp
import androidx.compose.remote.creation.compose.text.RemoteTextAlign
import androidx.compose.remote.creation.compose.text.RemoteTextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable

/**
 * Wear Material 3 [RemoteEdgeButton] that offers a single slot to take any content.
 *
 * The [RemoteEdgeButton] has a special shape designed for the bottom of the screen, as it almost
 * follows the screen's curvature, so it should be allowed to take the full width and touch the
 * bottom of the screen.
 *
 * This button represents the most important action on the screen, and must take the whole width of
 * the screen as well as being anchored to the screen bottom. This assumes that the Remote Compose
 * Player is taking the full width of the screen.
 *
 * [RemoteEdgeButton] has 4 standard sizes, taking 1 line of text for extra small, 2 for small and
 * medium, and 3 for large. Specify it using the [buttonSize] parameter. Optionally, a single icon
 * can be used instead of text.
 *
 * [RemoteEdgeButton] takes the [RemoteEdgeButtonDefaults.buttonColors] color scheme by default,
 * with colored background, contrasting content color and no border. This is a high-emphasis button
 * for the primary, most important or most common action on a screen. Other possible colors for
 * different levels of emphasis are: filled tonal button which defaults to
 * [RemoteEdgeButtonDefaults.filledTonalButtonColors] and outlined button which defaults to
 * [RemoteEdgeButtonDefaults.outlinedButtonColors].
 *
 * [RemoteEdgeButton] can be enabled or disabled. A disabled button will not respond to click
 * events.
 *
 * Example of a [RemoteEdgeButton]:
 *
 * @sample androidx.wear.compose.remote.material3.samples.RemoteEdgeButtonSample
 *
 * Example of a [RemoteEdgeButton] with an icon:
 *
 * @sample androidx.wear.compose.remote.material3.samples.RemoteEdgeButtonIconSample
 *
 * Example of a [RemoteEdgeButton] with filled tonal colors:
 *
 * @sample androidx.wear.compose.remote.material3.samples.RemoteEdgeButtonFilledTonalSample
 *
 * Example of a [RemoteEdgeButton] with multi-line text:
 *
 * @sample androidx.wear.compose.remote.material3.samples.RemoteEdgeButtonMultiLineSample
 * @param onClick Will be called when the user clicks the button.
 * @param modifier Modifier to be applied to the button. Size-related modifiers should not be used
 *   directly on [RemoteEdgeButton] to alter content sizing; the button is designed to take the full
 *   width of the screen and its height is determined by [buttonSize], plus
 *   [RemoteEdgeButtonDefaults.VerticalPadding] above and below. When animating the button to
 *   appear/disappear, a height modifier can change the height of the component, padding included;
 *   the content width is still computed from [buttonSize].
 * @param buttonSize The size of the button, defaults to [RemoteEdgeButtonSize.Small].
 * @param enabled Controls the enabled state of the button. When false, this component will not
 *   respond to user input.
 * @param colors [RemoteButtonColors] that will be used to resolve the colors used for this button.
 *   See [RemoteEdgeButtonDefaults.buttonColors].
 * @param border Optional [RemoteBorderStroke] that will be used to resolve the border for this
 *   button, or `null` for no border.
 * @param shape Defines the button's shape. Defaults to [RemoteEdgeButtonDefaults.shape].
 * @param contentPadding The spacing values to apply internally between the container and the
 *   content.
 * @param content The content displayed inside the button.
 */
@Composable
@RemoteComposable
public fun RemoteEdgeButton(
    onClick: RemoteAction,
    modifier: RemoteModifier = RemoteModifier,
    buttonSize: RemoteEdgeButtonSize = RemoteEdgeButtonSize.Small,
    enabled: RemoteBoolean = true.rb,
    colors: RemoteButtonColors = RemoteEdgeButtonDefaults.buttonColors(),
    border: RemoteBorderStroke? = null,
    shape: RemoteShape = RemoteEdgeButtonDefaults.shape(buttonSize),
    contentPadding: RemotePaddingValues = RemoteEdgeButtonDefaults.ContentPadding,
    content: @Composable @RemoteComposable RemoteRowScope.() -> Unit,
) {
    RemoteBox(
        modifier =
            modifier
                .padding(vertical = RemoteEdgeButtonDefaults.VerticalPadding)
                .fillMaxWidth()
                .height(buttonSize.maximumHeight)
                .semantics(mergeDescendants = true) { role = RemoteRole.Button }
                .clip(shape = shape)
                .clickable(onClick, enabled = enabled)
                .drawWithContent {
                    drawShapedBackground(
                        shape = shape,
                        color = colors.containerColor(enabled),
                        enabled = enabled,
                        containerPainter = null,
                        disabledContainerPainter = null,
                        border = border,
                    )
                    drawContent()
                },
        contentAlignment = RemoteAlignment.Center,
    ) {
        val buttonWidthDp = remoteComponent().width.toRemoteDp()
        val contentWidth =
            calculateEdgeButtonContentWidth(
                actualButtonWidth = buttonWidthDp,
                buttonHeight = buttonSize.maximumHeight,
            )

        RemoteRow(
            verticalAlignment = RemoteAlignment.CenterVertically,
            horizontalArrangement = RemoteArrangement.Center,
            modifier = RemoteModifier.widthIn(max = contentWidth).padding(contentPadding),
            content =
                provideScopeContent(
                    contentColor = colors.contentColor(enabled = enabled),
                    textStyle = RemoteMaterialTheme.typography.labelMedium,
                    textConfiguration =
                        RemoteTextConfiguration(
                            textAlign = RemoteTextAlign.Center,
                            overflow = RemoteTextOverflow.Ellipsis,
                            maxLines = buttonSize.maxLines(),
                        ),
                    content = content,
                ),
        )
    }
}

/**
 * Size of the [RemoteEdgeButton].
 *
 * @param maximumHeight The height of the button's container when the caller sets no height and the
 *   parent has room for it. The button adds [RemoteEdgeButtonDefaults.VerticalPadding] above and
 *   below it.
 */
@Immutable
public class RemoteEdgeButtonSize internal constructor(public val maximumHeight: RemoteDp) {
    internal fun maxLines(): Int =
        when (this) {
            ExtraSmall -> 1
            Small -> 2
            Medium -> 2
            else -> 3
        }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteEdgeButtonSize) return false
        return maximumHeight == other.maximumHeight
    }

    override fun hashCode(): Int = maximumHeight.hashCode()

    public companion object {
        /** The Size to be applied for an extra small [RemoteEdgeButton]. */
        public val ExtraSmall: RemoteEdgeButtonSize = RemoteEdgeButtonSize(46.rdp)

        /** The Size to be applied for a small [RemoteEdgeButton]. */
        public val Small: RemoteEdgeButtonSize = RemoteEdgeButtonSize(56.rdp)

        /** The Size to be applied for a medium [RemoteEdgeButton]. */
        public val Medium: RemoteEdgeButtonSize = RemoteEdgeButtonSize(70.rdp)

        /** The Size to be applied for a large [RemoteEdgeButton]. */
        public val Large: RemoteEdgeButtonSize = RemoteEdgeButtonSize(96.rdp)
    }
}

/** Contains the default values used by [RemoteEdgeButton]. */
public object RemoteEdgeButtonDefaults {
    /** The recommended icon size when used with [RemoteEdgeButtonSize.ExtraSmall]. */
    public val ExtraSmallIconSize: RemoteDp = 24.rdp

    /** The recommended icon size when used with [RemoteEdgeButtonSize.Small]. */
    public val SmallIconSize: RemoteDp = 32.rdp

    /** The recommended icon size when used with [RemoteEdgeButtonSize.Medium]. */
    public val MediumIconSize: RemoteDp = 32.rdp

    /** The recommended icon size when used with [RemoteEdgeButtonSize.Large]. */
    public val LargeIconSize: RemoteDp = 36.rdp

    /**
     * Recommended icon size for a given edge button size.
     *
     * @param edgeButtonSize The size of the edge button
     * @return the recommended icon size in [RemoteDp] for [edgeButtonSize]
     */
    public fun iconSizeFor(edgeButtonSize: RemoteEdgeButtonSize): RemoteDp =
        when (edgeButtonSize) {
            RemoteEdgeButtonSize.ExtraSmall -> ExtraSmallIconSize
            RemoteEdgeButtonSize.Small -> SmallIconSize
            RemoteEdgeButtonSize.Medium -> MediumIconSize
            RemoteEdgeButtonSize.Large -> LargeIconSize
            else -> MediumIconSize
        }

    /**
     * The recommended shape for [RemoteEdgeButton] of a given [buttonSize].
     *
     * @param buttonSize The [RemoteEdgeButtonSize] of the edge button.
     * @return the recommended [RemoteShape] for [buttonSize]
     */
    public fun shape(buttonSize: RemoteEdgeButtonSize = RemoteEdgeButtonSize.Small): RemoteShape =
        RemoteEdgeButtonShape(buttonSize)

    /**
     * Creates a [RemoteButtonColors] that represents the default background and content colors used
     * in a [RemoteEdgeButton].
     *
     * @return a [RemoteButtonColors] with the default colors for a filled [RemoteEdgeButton]
     */
    @Composable
    @RemoteComposable
    public fun buttonColors(): RemoteButtonColors = RemoteButtonDefaults.buttonColors()

    /**
     * Creates a [RemoteButtonColors] that represents the default background and content colors used
     * in a [RemoteEdgeButton].
     *
     * @param containerColor The background color of this [RemoteEdgeButton] when enabled, or `null`
     *   to use the theme default.
     * @param contentColor The content color of this [RemoteEdgeButton] when enabled, or `null` to
     *   use the theme default.
     * @param secondaryContentColor The secondary content color of this [RemoteEdgeButton] when
     *   enabled, or `null` to use the theme default.
     * @param iconColor The icon color of this [RemoteEdgeButton] when enabled, or `null` to use the
     *   theme default.
     * @param disabledContainerColor The background color of this [RemoteEdgeButton] when not
     *   enabled, or `null` to use the theme default.
     * @param disabledContentColor The content color of this [RemoteEdgeButton] when not enabled, or
     *   `null` to use the theme default.
     * @param disabledSecondaryContentColor The secondary content color of this [RemoteEdgeButton]
     *   when not enabled, or `null` to use the theme default.
     * @param disabledIconColor The icon color of this [RemoteEdgeButton] when not enabled, or
     *   `null` to use the theme default.
     * @return a [RemoteButtonColors] with the configured colors for a filled [RemoteEdgeButton]
     */
    @Composable
    @RemoteComposable
    public fun buttonColors(
        containerColor: RemoteColor? = null,
        contentColor: RemoteColor? = null,
        secondaryContentColor: RemoteColor? = null,
        iconColor: RemoteColor? = null,
        disabledContainerColor: RemoteColor? = null,
        disabledContentColor: RemoteColor? = null,
        disabledSecondaryContentColor: RemoteColor? = null,
        disabledIconColor: RemoteColor? = null,
    ): RemoteButtonColors =
        RemoteButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            secondaryContentColor = secondaryContentColor,
            iconColor = iconColor,
            disabledContainerColor = disabledContainerColor,
            disabledContentColor = disabledContentColor,
            disabledSecondaryContentColor = disabledSecondaryContentColor,
            disabledIconColor = disabledIconColor,
        )

    /**
     * Creates a [RemoteButtonColors] with filled tonal colors for [RemoteEdgeButton].
     *
     * @return a [RemoteButtonColors] with the default colors for a filled tonal [RemoteEdgeButton]
     */
    @Composable
    @RemoteComposable
    public fun filledTonalButtonColors(): RemoteButtonColors =
        RemoteButtonDefaults.filledTonalButtonColors()

    /**
     * Creates a [RemoteButtonColors] with filled tonal colors for [RemoteEdgeButton].
     *
     * @param containerColor The background color of this [RemoteEdgeButton] when enabled, or `null`
     *   to use the theme default.
     * @param contentColor The content color of this [RemoteEdgeButton] when enabled, or `null` to
     *   use the theme default.
     * @param secondaryContentColor The secondary content color of this [RemoteEdgeButton] when
     *   enabled, or `null` to use the theme default.
     * @param iconColor The icon color of this [RemoteEdgeButton] when enabled, or `null` to use the
     *   theme default.
     * @param disabledContainerColor The background color of this [RemoteEdgeButton] when not
     *   enabled, or `null` to use the theme default.
     * @param disabledContentColor The content color of this [RemoteEdgeButton] when not enabled, or
     *   `null` to use the theme default.
     * @param disabledSecondaryContentColor The secondary content color of this [RemoteEdgeButton]
     *   when not enabled, or `null` to use the theme default.
     * @param disabledIconColor The icon color of this [RemoteEdgeButton] when not enabled, or
     *   `null` to use the theme default.
     * @return a [RemoteButtonColors] with the configured colors for a filled tonal
     *   [RemoteEdgeButton]
     */
    @Composable
    @RemoteComposable
    public fun filledTonalButtonColors(
        containerColor: RemoteColor? = null,
        contentColor: RemoteColor? = null,
        secondaryContentColor: RemoteColor? = null,
        iconColor: RemoteColor? = null,
        disabledContainerColor: RemoteColor? = null,
        disabledContentColor: RemoteColor? = null,
        disabledSecondaryContentColor: RemoteColor? = null,
        disabledIconColor: RemoteColor? = null,
    ): RemoteButtonColors =
        RemoteButtonDefaults.filledTonalButtonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            secondaryContentColor = secondaryContentColor,
            iconColor = iconColor,
            disabledContainerColor = disabledContainerColor,
            disabledContentColor = disabledContentColor,
            disabledSecondaryContentColor = disabledSecondaryContentColor,
            disabledIconColor = disabledIconColor,
        )

    /**
     * Creates a [RemoteButtonColors] with higher chroma container colors for [RemoteEdgeButton].
     *
     * @return a [RemoteButtonColors] with the default colors for a filled variant
     *   [RemoteEdgeButton]
     */
    @Composable
    @RemoteComposable
    public fun filledVariantButtonColors(): RemoteButtonColors =
        RemoteButtonDefaults.filledVariantButtonColors()

    /**
     * Creates a [RemoteButtonColors] with higher chroma container colors for [RemoteEdgeButton].
     *
     * @param containerColor The background color of this [RemoteEdgeButton] when enabled, or `null`
     *   to use the theme default.
     * @param contentColor The content color of this [RemoteEdgeButton] when enabled, or `null` to
     *   use the theme default.
     * @param secondaryContentColor The secondary content color of this [RemoteEdgeButton] when
     *   enabled, or `null` to use the theme default.
     * @param iconColor The icon color of this [RemoteEdgeButton] when enabled, or `null` to use the
     *   theme default.
     * @param disabledContainerColor The background color of this [RemoteEdgeButton] when not
     *   enabled, or `null` to use the theme default.
     * @param disabledContentColor The content color of this [RemoteEdgeButton] when not enabled, or
     *   `null` to use the theme default.
     * @param disabledSecondaryContentColor The secondary content color of this [RemoteEdgeButton]
     *   when not enabled, or `null` to use the theme default.
     * @param disabledIconColor The icon color of this [RemoteEdgeButton] when not enabled, or
     *   `null` to use the theme default.
     * @return a [RemoteButtonColors] with the configured colors for a filled variant
     *   [RemoteEdgeButton]
     */
    @Composable
    @RemoteComposable
    public fun filledVariantButtonColors(
        containerColor: RemoteColor? = null,
        contentColor: RemoteColor? = null,
        secondaryContentColor: RemoteColor? = null,
        iconColor: RemoteColor? = null,
        disabledContainerColor: RemoteColor? = null,
        disabledContentColor: RemoteColor? = null,
        disabledSecondaryContentColor: RemoteColor? = null,
        disabledIconColor: RemoteColor? = null,
    ): RemoteButtonColors =
        RemoteButtonDefaults.filledVariantButtonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            secondaryContentColor = secondaryContentColor,
            iconColor = iconColor,
            disabledContainerColor = disabledContainerColor,
            disabledContentColor = disabledContentColor,
            disabledSecondaryContentColor = disabledSecondaryContentColor,
            disabledIconColor = disabledIconColor,
        )

    /**
     * Creates a [RemoteButtonColors] with outlined colors for [RemoteEdgeButton].
     *
     * @return a [RemoteButtonColors] with the default colors for an outlined [RemoteEdgeButton]
     */
    @Composable
    @RemoteComposable
    public fun outlinedButtonColors(): RemoteButtonColors =
        RemoteButtonDefaults.outlinedButtonColors()

    /**
     * Creates a [RemoteButtonColors] with outlined colors for [RemoteEdgeButton].
     *
     * @param contentColor The content color of this [RemoteEdgeButton] when enabled, or `null` to
     *   use the theme default.
     * @param secondaryContentColor The secondary content color of this [RemoteEdgeButton] when
     *   enabled, or `null` to use the theme default.
     * @param iconColor The icon color of this [RemoteEdgeButton] when enabled, or `null` to use the
     *   theme default.
     * @param disabledContentColor The content color of this [RemoteEdgeButton] when not enabled, or
     *   `null` to use the theme default.
     * @param disabledSecondaryContentColor The secondary content color of this [RemoteEdgeButton]
     *   when not enabled, or `null` to use the theme default.
     * @param disabledIconColor The icon color of this [RemoteEdgeButton] when not enabled, or
     *   `null` to use the theme default.
     * @return a [RemoteButtonColors] with the configured colors for an outlined [RemoteEdgeButton]
     */
    @Composable
    @RemoteComposable
    public fun outlinedButtonColors(
        contentColor: RemoteColor? = null,
        secondaryContentColor: RemoteColor? = null,
        iconColor: RemoteColor? = null,
        disabledContentColor: RemoteColor? = null,
        disabledSecondaryContentColor: RemoteColor? = null,
        disabledIconColor: RemoteColor? = null,
    ): RemoteButtonColors =
        RemoteButtonDefaults.outlinedButtonColors(
            contentColor = contentColor,
            secondaryContentColor = secondaryContentColor,
            iconColor = iconColor,
            disabledContentColor = disabledContentColor,
            disabledSecondaryContentColor = disabledSecondaryContentColor,
            disabledIconColor = disabledIconColor,
        )

    /** Padding around the Edge Button on its top and bottom. */
    public val VerticalPadding: RemoteDp = 3.rdp

    /** The recommended top content padding for [RemoteEdgeButton]. */
    public val TopContentPadding: RemoteDp = 6.rdp

    /** The recommended bottom content padding for [RemoteEdgeButton]. */
    public val BottomContentPadding: RemoteDp = 8.rdp

    /** The recommended horizontal content padding for [RemoteEdgeButton]. */
    public val HorizontalContentPadding: RemoteDp = 0.rdp

    /** The default content padding used by [RemoteEdgeButton]. */
    public val ContentPadding: RemotePaddingValues =
        RemotePaddingValues(
            start = HorizontalContentPadding,
            top = TopContentPadding,
            end = HorizontalContentPadding,
            bottom = BottomContentPadding,
        )
}

// How tall the ellipse is for the extra small button.
private val ExtraSmallEllipseHeight: RemoteDp = 58.rdp

// How much the ellipse grows as the button height grows.
private val ButtonToEllipseRatio: RemoteFloat = 1.42f.rf

// Distance from the leftmost/rightmost point in the button to the edge of the screen.
private val TargetSidePadding: RemoteDp = 20.rdp

/**
 * Shape for [RemoteEdgeButton] that fits the bottom edge of a round screen.
 *
 * @param buttonSize The size of the button to determine its shape contour.
 */
@Immutable
public class RemoteEdgeButtonShape(
    public val buttonSize: RemoteEdgeButtonSize = RemoteEdgeButtonSize.Small
) : RemoteShape {
    override fun createOutline(
        size: RemoteSize,
        layoutDirection: RemoteLayoutDirection,
        density: RemoteDensity,
    ): RemoteOutline {
        return createOutline(
            size = size,
            layoutDirection = layoutDirection,
            density = density,
            strokeWidth = 0f.rf,
        )
    }

    /**
     * Creates a [RemoteOutline] for this shape, optionally configured for drawing a stroked border.
     *
     * @param size the outer size of the component boundary
     * @param layoutDirection the current layout direction
     * @param density the remote density to apply to the shape
     * @param strokeWidth the stroke width of the border (0 if drawing a solid background fill).
     *   When positive, the outline is inset by `strokeWidth / 2` to keep the centered stroke within
     *   component bounds.
     * @return a [RemoteOutline] for this shape
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun createOutline(
        size: RemoteSize,
        layoutDirection: RemoteLayoutDirection,
        density: RemoteDensity,
        strokeWidth: RemoteFloat,
    ): RemoteOutline {
        val w = size.width
        val h = size.height

        val bottomPaddingPx = RemoteEdgeButtonDefaults.VerticalPadding.toPx(density)
        val extraSmallHeightPx = RemoteEdgeButtonSize.ExtraSmall.maximumHeight.toPx(density)
        val extraSmallEllipseHeightPx = ExtraSmallEllipseHeight.toPx(density)
        val buttonToEllipseRatio = ButtonToEllipseRatio

        val finalFadeProgress = clamp(1f.rf - h / extraSmallHeightPx, 0f.rf, 1f.rf)
        val ellipseHeight =
            (extraSmallEllipseHeightPx + (h - extraSmallHeightPx) * buttonToEllipseRatio) *
                (1f.rf - finalFadeProgress) + h * finalFadeProgress
        val screenRadius = max(w / 2f.rf - bottomPaddingPx, 1f.rf)
        val ellipseRadiusY = max(ellipseHeight / 2f.rf, 0f.rf)
        val ellipseRadiusX = min(sqrt(max(ellipseRadiusY * screenRadius, 0f.rf)), screenRadius)
        val circleRadius = max(h - ellipseRadiusY, 0f.rf)

        val halfStroke = strokeWidth / 2f.rf
        val topY = halfStroke
        val bottomY = h - halfStroke
        val insetEllipseRadiusX = max(ellipseRadiusX - halfStroke, 0f.rf)
        val insetCircleRadius = max(circleRadius - halfStroke, 0f.rf)

        val circleCenterRightX = w / 2f.rf + insetEllipseRadiusX - insetCircleRadius
        val circleCenterLeftX = w / 2f.rf - insetEllipseRadiusX + insetCircleRadius
        val circularArcWeight = 0.70710678f.rf

        return RemoteOutline.Generic {
            moveTo(circleCenterRightX, topY)

            // Top-right corner
            conicTo(
                x1 = w / 2f.rf + insetEllipseRadiusX,
                y1 = topY,
                x2 = w / 2f.rf + insetEllipseRadiusX,
                y2 = topY + insetCircleRadius,
                weight = circularArcWeight,
            )

            // Bottom-right quadrant of ellipse
            conicTo(
                x1 = w / 2f.rf + insetEllipseRadiusX,
                y1 = bottomY,
                x2 = w / 2f.rf,
                y2 = bottomY,
                weight = circularArcWeight,
            )

            // Bottom-left quadrant of ellipse
            conicTo(
                x1 = w / 2f.rf - insetEllipseRadiusX,
                y1 = bottomY,
                x2 = w / 2f.rf - insetEllipseRadiusX,
                y2 = topY + insetCircleRadius,
                weight = circularArcWeight,
            )

            // Top-left corner
            conicTo(
                x1 = w / 2f.rf - insetEllipseRadiusX,
                y1 = topY,
                x2 = circleCenterLeftX,
                y2 = topY,
                weight = circularArcWeight,
            )

            close()
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteEdgeButtonShape) return false
        return buttonSize == other.buttonSize
    }

    override fun hashCode(): Int = buttonSize.hashCode()
}

/**
 * Calculates the available content width for [RemoteEdgeButton] matching EdgeButton's ShapeHelper.
 *
 * @return the available content width in [RemoteDp]
 */
internal fun calculateEdgeButtonContentWidth(
    actualButtonWidth: RemoteDp,
    buttonHeight: RemoteDp,
): RemoteDp {
    // Calculation operates in DP space using public RemoteDp arithmetic so constant heights fold
    // at creation time.
    val extraSmallHeight = RemoteEdgeButtonSize.ExtraSmall.maximumHeight
    val bottomPadding = RemoteEdgeButtonDefaults.VerticalPadding
    val extraSmallEllipseHeight = ExtraSmallEllipseHeight
    val buttonToEllipseRatio = ButtonToEllipseRatio
    val targetSidePadding = TargetSidePadding

    val finalFadeProgress = clamp(1f.rf - buttonHeight / extraSmallHeight, 0f.rf, 1f.rf)
    val ellipseHeight =
        (extraSmallEllipseHeight + (buttonHeight - extraSmallHeight) * buttonToEllipseRatio) *
            (1f.rf - finalFadeProgress) + buttonHeight * finalFadeProgress

    val screenRadius = actualButtonWidth / 2f.rf
    val diff = max(screenRadius - bottomPadding - ellipseHeight / 2f.rf, 0.rdp)
    val screenRadiusScalar = screenRadius / 1.rdp
    val diffScalar = diff / 1.rdp
    val localHalfWidth =
        RemoteDp(
            sqrt(max(screenRadiusScalar * screenRadiusScalar - diffScalar * diffScalar, 0f.rf))
        )
    val r = buttonHeight - ellipseHeight / 2f.rf

    return max(localHalfWidth - targetSidePadding - r, 0.rdp) * 2f.rf
}
