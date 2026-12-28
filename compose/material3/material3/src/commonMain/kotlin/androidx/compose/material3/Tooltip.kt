/*
 * Copyright 2023 The Android Open Source Project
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

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.paddingFromBaseline
import androidx.compose.foundation.layout.requiredHeightIn
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.internal.BasicTooltipBox
import androidx.compose.material3.internal.BasicTooltipDefaults
import androidx.compose.material3.tokens.ElevationTokens
import androidx.compose.material3.tokens.MotionSchemeKeyTokens
import androidx.compose.material3.tokens.PlainTooltipTokens
import androidx.compose.material3.tokens.RichTooltipTokens
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.annotation.FrequentlyChangingValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.PopupPositionProvider
import kotlin.jvm.JvmInline
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout

/**
 * Material [TooltipBox] that wraps a composable with a tooltip.
 *
 * Tooltips provide a descriptive message for an anchor. It can be used to call the users attention
 * to the anchor.
 *
 * Tooltip that is invoked when the anchor is long pressed:
 *
 * @sample androidx.compose.material3.samples.PlainTooltipSample
 *
 * If control of when the tooltip is shown is desired please see
 *
 * @sample androidx.compose.material3.samples.PlainTooltipWithManualInvocationSample
 *
 * Plain tooltip with caret shown on long press:
 *
 * @sample androidx.compose.material3.samples.PlainTooltipWithCaret
 *
 * Plain tooltip with caret shown on long press which is placed below the anchor:
 *
 * @sample androidx.compose.material3.samples.PlainTooltipWithCaretBelowAnchor
 *
 * Plain tooltip with caret shown on long press which is placed left of the anchor:
 *
 * @sample androidx.compose.material3.samples.PlainTooltipWithCaretLeftOfAnchor
 *
 * Plain tooltip with caret shown on long press which is placed right of the anchor:
 *
 * @sample androidx.compose.material3.samples.PlainTooltipWithCaretRightOfAnchor
 *
 * Plain tooltip with caret shown on long press which is placed start of the anchor:
 *
 * @sample androidx.compose.material3.samples.PlainTooltipWithCaretStartOfAnchor
 *
 * Plain tooltip with caret shown on long press which is placed end of the anchor:
 *
 * @sample androidx.compose.material3.samples.PlainTooltipWithCaretEndOfAnchor
 *
 * Plain tooltip shown on long press with a custom caret:
 *
 * @sample androidx.compose.material3.samples.PlainTooltipWithCustomCaret
 *
 * Tooltip that is invoked when the anchor is long pressed:
 *
 * @sample androidx.compose.material3.samples.RichTooltipSample
 *
 * If control of when the tooltip is shown is desired please see
 *
 * @sample androidx.compose.material3.samples.RichTooltipWithManualInvocationSample
 *
 * Rich tooltip with caret shown on long press:
 *
 * @sample androidx.compose.material3.samples.RichTooltipWithCaretSample
 *
 * Rich tooltip shown on long press with a custom caret
 *
 * @sample androidx.compose.material3.samples.RichTooltipWithCustomCaretSample
 * @param positionProvider [PopupPositionProvider] that will be used to place the tooltip relative
 *   to the anchor content.
 * @param tooltip the composable that will be used to populate the tooltip's content.
 * @param state handles the state of the tooltip's visibility.
 * @param modifier the [Modifier] to be applied to the [TooltipBox].
 * @param onDismissRequest executes when the user clicks outside of the tooltip. By default, the
 *   tooltip will dismiss when it's being shown when a user clicks outside of the tooltip.
 * @param focusable [Boolean] that determines if the tooltip is focusable. When true, the tooltip
 *   will consume touch events while it's shown and will have accessibility focus move to the first
 *   element of the component. When false, the tooltip won't consume touch events while it's shown
 *   but assistive-tech users will need to swipe or drag to get to the first element of the
 *   component. For certain a11y cases, such as when the tooltip has an action and Talkback is on,
 *   focusable will be forced to true to allow for the correct a11y behavior.
 * @param enableUserInput [Boolean] which determines if this [TooltipBox] will handle long press
 *   and, mouse hover, and keyboard focus to trigger the tooltip through the state provided.
 * @param hasAction whether the associated tooltip contains an action.
 * @param content the composable that the tooltip will anchor to.
 */
@Composable
@ExperimentalMaterial3Api
public fun TooltipBox(
    positionProvider: PopupPositionProvider,
    tooltip: @Composable TooltipScope.() -> Unit,
    state: TooltipState,
    modifier: Modifier = Modifier,
    onDismissRequest: (() -> Unit)? = null,
    focusable: Boolean = false,
    enableUserInput: Boolean = true,
    hasAction: Boolean = false,
    content: @Composable () -> Unit,
) {
    @Suppress("DEPRECATION")
    val transition = updateTransition(state.transition, label = "tooltip transition")
    val anchorBounds: MutableState<LayoutCoordinates?> = remember { mutableStateOf(null) }
    val scope = remember { TooltipScopeImpl({ anchorBounds.value }, positionProvider) }

    val wrappedContent: @Composable () -> Unit = {
        Box(modifier = Modifier.onGloballyPositioned { anchorBounds.value = it }) { content() }
    }

    val tooltipPosition = remember { mutableStateOf<Offset?>(null) }
    val tooltipSide by
        remember(tooltipPosition, anchorBounds) {
            derivedStateOf {
                if (anchorBounds.value != null && tooltipPosition.value != null) {
                    val anchorPosition = anchorBounds.value!!.positionOnScreen()
                    val popupPosition = tooltipPosition.value!!
                    if (popupPosition.x <= anchorPosition.x) {
                        if (popupPosition.y < anchorPosition.y) {
                            1 // Top Left
                        } else {
                            3 // Bottom Left
                        }
                    } else {
                        if (popupPosition.y < anchorPosition.y) {
                            2 // Top Right
                        } else {
                            4 // Bottom Right
                        }
                    }
                } else {
                    0 // Default
                }
            }
        }

    // Define the animation specifications from the motion tokens.
    val scaleSpec = MotionSchemeKeyTokens.FastSpatial.value<Float>()
    val alphaSpec = MotionSchemeKeyTokens.FastEffects.value<Float>()

    // Animate scale based on the target visibility state.
    val scale by
        transition.animateFloat(
            transitionSpec = { scaleSpec },
            label = "tooltip transition: scaling",
        ) {
            if (it) 1f else 0.8f
        }

    // Animate alpha (transparency) based on the target visibility state.
    val alpha by
        transition.animateFloat(
            transitionSpec = { alphaSpec },
            label = "tooltip transition: alpha",
        ) {
            if (it) 1f else 0f
        }

    BasicTooltipBox(
        positionProvider = positionProvider,
        tooltip = {
            Box(Modifier.onGloballyPositioned { tooltipPosition.value = it.positionOnScreen() }) {
                key(tooltipSide) {
                    Box(
                        Modifier.graphicsLayer {
                            this.scaleX = scale
                            this.scaleY = scale
                            this.alpha = alpha
                        }
                    ) {
                        scope.tooltip()
                    }
                }
            }
        },
        focusable = focusable,
        enableUserInput = enableUserInput,
        onDismissRequest = onDismissRequest,
        state = state,
        modifier = modifier,
        hasAction = hasAction,
        content = wrappedContent,
    )
}

/**
 * Tooltip scope for [TooltipBox] to be used to obtain the [LayoutCoordinates] of the anchor
 * content, and to draw a caret for the tooltip.
 */
@ExperimentalMaterial3Api
public sealed interface TooltipScope {
    /**
     * [Modifier] that is used to draw the caret for the tooltip. A [LayoutCoordinates] will be
     * provided that can be used to obtain the bounds of the anchor content, which can be used to
     * draw the caret more precisely. [PlainTooltip] and [RichTooltip] have default implementations
     * for their caret.
     */
    @Deprecated("Maintained for binary compatibility", level = DeprecationLevel.HIDDEN)
    public fun Modifier.drawCaret(draw: CacheDrawScope.(LayoutCoordinates?) -> DrawResult): Modifier

    /**
     * Used to obtain the [LayoutCoordinates] of the anchor content. This can be used to help draw
     * the caret pointing to the anchor content.
     */
    @FrequentlyChangingValue public fun obtainAnchorBounds(): LayoutCoordinates?

    /**
     * Used to obtain the [LayoutCoordinates] of the anchor content. This can be used to help draw
     * the caret pointing to the anchor content.
     */
    @Deprecated(
        "Maintained for binary compatibility. Use the version without the MeasureScope receiver.",
        ReplaceWith("obtainAnchorBounds()"),
        level = DeprecationLevel.HIDDEN,
    )
    public fun MeasureScope.obtainAnchorBounds(): LayoutCoordinates?

    /**
     * Used to obtain the [PopupPositionProvider] used. This can be used to help draw the caret
     * pointing to the anchor content.
     */
    public fun obtainPositionProvider(): PopupPositionProvider
}

@OptIn(ExperimentalMaterial3Api::class)
internal class TooltipScopeImpl(
    val getAnchorBounds: () -> LayoutCoordinates?,
    val positionProvider: PopupPositionProvider,
) : TooltipScope {
    @Deprecated("Maintained for binary compatibility", level = DeprecationLevel.HIDDEN)
    override fun Modifier.drawCaret(
        draw: CacheDrawScope.(LayoutCoordinates?) -> DrawResult
    ): Modifier = this.drawWithCache { draw(getAnchorBounds()) }

    override fun obtainAnchorBounds(): LayoutCoordinates? = getAnchorBounds()

    @Deprecated(
        "Maintained for binary compatibility. Use the version without the MeasureScope receiver.",
        ReplaceWith("obtainAnchorBounds()"),
        level = DeprecationLevel.HIDDEN,
    )
    @Suppress("DEPRECATION")
    override fun MeasureScope.obtainAnchorBounds(): LayoutCoordinates? = obtainAnchorBounds()

    override fun obtainPositionProvider(): PopupPositionProvider = positionProvider
}

/**
 * Plain tooltip that provides a descriptive message.
 *
 * Usually used with [TooltipBox].
 *
 * @param modifier the [Modifier] to be applied to the tooltip.
 * @param caretShape [shape] for the caret of the tooltip. If a default caret is desired with a
 *   specific dimension please use [TooltipDefaults.caretShape]. To see the default dimensions
 *   please see [TooltipDefaults.caretSize]. If no caret is desired, please pass in null.
 * @param maxWidth the maximum width for the plain tooltip
 * @param shape the [Shape] that should be applied to the tooltip container.
 * @param contentColor [Color] that will be applied to the tooltip's content.
 * @param containerColor [Color] that will be applied to the tooltip's container.
 * @param tonalElevation the tonal elevation of the tooltip.
 * @param shadowElevation the shadow elevation of the tooltip.
 * @param content the composable that will be used to populate the tooltip's content.
 */
@Composable
@ExperimentalMaterial3Api
public fun TooltipScope.PlainTooltip(
    modifier: Modifier = Modifier,
    caretShape: (Shape)? = null,
    maxWidth: Dp = TooltipDefaults.plainTooltipMaxWidth,
    shape: Shape = TooltipDefaults.plainTooltipContainerShape,
    contentColor: Color = TooltipDefaults.plainTooltipContentColor,
    containerColor: Color = TooltipDefaults.plainTooltipContainerColor,
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    val tooltipShape: Shape
    val tooltipModifier: Modifier
    if (caretShape != null) {
        val transformationMatrix = remember { mutableStateOf(Matrix()) }
        val layoutDirection = LocalLayoutDirection.current
        tooltipModifier =
            Modifier.layoutCaret(
                    transformationMatrix,
                    { obtainAnchorBounds() },
                    obtainPositionProvider(),
                    layoutDirection,
                )
                .then(modifier)
        tooltipShape =
            remember(shape, caretShape) {
                TooltipCaretShape(transformationMatrix, shape, caretShape)
            }
    } else {
        tooltipShape = shape
        tooltipModifier = modifier
    }

    Surface(
        modifier = tooltipModifier,
        shape = tooltipShape,
        color = containerColor,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
    ) {
        Box(
            modifier =
                Modifier.sizeIn(
                        minWidth = TooltipMinWidth,
                        maxWidth = maxWidth,
                        minHeight = TooltipMinHeight,
                    )
                    .padding(PlainTooltipContentPadding)
        ) {
            val textStyle = PlainTooltipTokens.SupportingTextType.value

            CompositionLocalProvider(
                LocalContentColor provides contentColor,
                LocalTextStyle provides textStyle,
                content = content,
            )
        }
    }
}

/**
 * Rich text tooltip that allows the user to pass in a title, text, and action. Tooltips are used to
 * provide a descriptive message.
 *
 * Usually used with [TooltipBox]
 *
 * @param modifier the [Modifier] to be applied to the tooltip.
 * @param title An optional title for the tooltip.
 * @param action An optional action for the tooltip.
 * @param caretShape [shape] for the caret of the tooltip. If a default caret is desired with a
 *   specific dimension please use [TooltipDefaults.caretShape]. To see the default dimensions
 *   please see [TooltipDefaults.caretSize]. If no caret is desired, please pass in null.
 * @param maxWidth the maximum width for the plain tooltip
 * @param shape the [Shape] that should be applied to the tooltip container.
 * @param colors [RichTooltipColors] that will be applied to the tooltip's container and content.
 * @param tonalElevation the tonal elevation of the tooltip.
 * @param shadowElevation the shadow elevation of the tooltip.
 * @param text the composable that will be used to populate the rich tooltip's text.
 */
@Composable
@ExperimentalMaterial3Api
public fun TooltipScope.RichTooltip(
    modifier: Modifier = Modifier,
    title: (@Composable () -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
    caretShape: (Shape)? = null,
    maxWidth: Dp = TooltipDefaults.richTooltipMaxWidth,
    shape: Shape = TooltipDefaults.richTooltipContainerShape,
    colors: RichTooltipColors = TooltipDefaults.richTooltipColors(),
    tonalElevation: Dp = ElevationTokens.Level0,
    shadowElevation: Dp = RichTooltipTokens.ContainerElevation,
    text: @Composable () -> Unit,
) {
    val tooltipShape: Shape
    val tooltipModifier: Modifier
    if (caretShape != null) {
        val transformationMatrix = remember { mutableStateOf(Matrix()) }
        val layoutDirection = LocalLayoutDirection.current
        tooltipModifier =
            Modifier.layoutCaret(
                    transformationMatrix,
                    { obtainAnchorBounds() },
                    obtainPositionProvider(),
                    layoutDirection,
                )
                .then(modifier)
        tooltipShape =
            remember(shape, caretShape) {
                TooltipCaretShape(transformationMatrix, shape, caretShape)
            }
    } else {
        tooltipShape = shape
        tooltipModifier = modifier
    }

    Surface(
        modifier =
            tooltipModifier.sizeIn(
                minWidth = TooltipMinWidth,
                maxWidth = maxWidth,
                minHeight = TooltipMinHeight,
            ),
        shape = tooltipShape,
        color = colors.containerColor,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
    ) {
        val actionLabelTextStyle = RichTooltipTokens.ActionLabelTextFont.value
        val subheadTextStyle = RichTooltipTokens.SubheadFont.value
        val supportingTextStyle = RichTooltipTokens.SupportingTextFont.value

        Column(modifier = Modifier.padding(horizontal = RichTooltipHorizontalPadding)) {
            title?.let {
                Box(modifier = Modifier.paddingFromBaseline(top = HeightToSubheadFirstLine)) {
                    CompositionLocalProvider(
                        LocalContentColor provides colors.titleContentColor,
                        LocalTextStyle provides subheadTextStyle,
                        content = it,
                    )
                }
            }
            Box(modifier = Modifier.textVerticalPadding(title != null, action != null)) {
                CompositionLocalProvider(
                    LocalContentColor provides colors.contentColor,
                    LocalTextStyle provides supportingTextStyle,
                    content = text,
                )
            }
            action?.let {
                Box(
                    modifier =
                        Modifier.requiredHeightIn(min = ActionLabelMinHeight)
                            .padding(bottom = ActionLabelBottomPadding)
                ) {
                    CompositionLocalProvider(
                        LocalContentColor provides colors.actionContentColor,
                        LocalTextStyle provides actionLabelTextStyle,
                        content = it,
                    )
                }
            }
        }
    }
}

/** Tooltip defaults that contain default values for both [PlainTooltip] and [RichTooltip] */
@ExperimentalMaterial3Api
public object TooltipDefaults {
    /** The default [Shape] for a [PlainTooltip]'s container. */
    public val plainTooltipContainerShape: Shape
        @Composable get() = PlainTooltipTokens.ContainerShape.value

    /** The default [Color] for a [PlainTooltip]'s container. */
    public val plainTooltipContainerColor: Color
        @Composable get() = PlainTooltipTokens.ContainerColor.value

    /** The default [Color] for the content within the [PlainTooltip]. */
    public val plainTooltipContentColor: Color
        @Composable get() = PlainTooltipTokens.SupportingTextColor.value

    /** The default [Shape] for a [RichTooltip]'s container. */
    public val richTooltipContainerShape: Shape
        @Composable get() = RichTooltipTokens.ContainerShape.value

    /** The default [DpSize] for tooltip carets. */
    public val caretSize: DpSize = DpSize(16.dp, 8.dp)

    /** The default maximum width for plain tooltips. */
    public val plainTooltipMaxWidth: Dp = 200.dp

    /** The default maximum width for rich tooltips. */
    public val richTooltipMaxWidth: Dp = 320.dp

    /** The default caret shape used for tooltips and is [caretSize] dimensions. */
    public fun caretShape(): DefaultTooltipCaretShape = DefaultCaretShape

    /**
     * The caret shape used for tooltips.
     *
     * @param caretSize [DpSize] used to draw the caret shape
     */
    public fun caretShape(caretSize: DpSize = TooltipDefaults.caretSize): Shape =
        DefaultTooltipCaretShape(caretSize)

    /**
     * Method to create a [RichTooltipColors] for [RichTooltip] using [RichTooltipTokens] to obtain
     * the default colors.
     */
    @Composable
    public fun richTooltipColors(): RichTooltipColors =
        MaterialTheme.colorScheme.defaultRichTooltipColors

    /**
     * Method to create a [RichTooltipColors] for [RichTooltip] using [RichTooltipTokens] to obtain
     * the default colors.
     */
    @Composable
    public fun richTooltipColors(
        containerColor: Color = Color.Unspecified,
        contentColor: Color = Color.Unspecified,
        titleContentColor: Color = Color.Unspecified,
        actionContentColor: Color = Color.Unspecified,
    ): RichTooltipColors =
        MaterialTheme.colorScheme.defaultRichTooltipColors.copy(
            containerColor = containerColor,
            contentColor = contentColor,
            titleContentColor = titleContentColor,
            actionContentColor = actionContentColor,
        )

    internal val ColorScheme.defaultRichTooltipColors: RichTooltipColors
        get() {
            return defaultRichTooltipColorsCached
                ?: RichTooltipColors(
                        containerColor = fromToken(RichTooltipTokens.ContainerColor),
                        contentColor = fromToken(RichTooltipTokens.SupportingTextColor),
                        titleContentColor = fromToken(RichTooltipTokens.SubheadColor),
                        actionContentColor = fromToken(RichTooltipTokens.ActionLabelTextColor),
                    )
                    .also { defaultRichTooltipColorsCached = it }
        }

    /**
     * [PopupPositionProvider] that should be used with [PlainTooltip]. It correctly positions the
     * tooltip in respect to the anchor content.
     *
     * @param spacingBetweenTooltipAndAnchor the spacing between the tooltip and the anchor content.
     */
    @Deprecated(
        "Deprecated in favor of rememberTooltipPositionProvider API.",
        replaceWith =
            ReplaceWith("rememberTooltipPositionProvider(spacingBetweenTooltipAndAnchor)"),
        level = DeprecationLevel.WARNING,
    )
    @Composable
    public fun rememberPlainTooltipPositionProvider(
        spacingBetweenTooltipAndAnchor: Dp = SpacingBetweenTooltipAndAnchor
    ): PopupPositionProvider {
        val tooltipAnchorSpacing =
            with(LocalDensity.current) { spacingBetweenTooltipAndAnchor.roundToPx() }
        return remember(tooltipAnchorSpacing) {
            object : PopupPositionProvider {
                override fun calculatePosition(
                    anchorBounds: IntRect,
                    windowSize: IntSize,
                    layoutDirection: LayoutDirection,
                    popupContentSize: IntSize,
                ): IntOffset {
                    val x = anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2

                    // Tooltip prefers to be above the anchor,
                    // but if this causes the tooltip to overlap with the anchor
                    // then we place it below the anchor
                    var y = anchorBounds.top - popupContentSize.height - tooltipAnchorSpacing
                    if (y < 0) y = anchorBounds.bottom + tooltipAnchorSpacing
                    return IntOffset(x, y)
                }
            }
        }
    }

    /**
     * [PopupPositionProvider] that should be used with [RichTooltip]. It correctly positions the
     * tooltip in respect to the anchor content.
     *
     * @param spacingBetweenTooltipAndAnchor the spacing between the tooltip and the anchor content.
     */
    @Deprecated(
        "Deprecated in favor of rememberTooltipPositionProvider API.",
        replaceWith =
            ReplaceWith("rememberTooltipPositionProvider(spacingBetweenTooltipAndAnchor)"),
        level = DeprecationLevel.WARNING,
    )
    @Composable
    public fun rememberRichTooltipPositionProvider(
        spacingBetweenTooltipAndAnchor: Dp = SpacingBetweenTooltipAndAnchor
    ): PopupPositionProvider {
        val tooltipAnchorSpacing =
            with(LocalDensity.current) { spacingBetweenTooltipAndAnchor.roundToPx() }
        return remember(tooltipAnchorSpacing) {
            object : PopupPositionProvider {
                override fun calculatePosition(
                    anchorBounds: IntRect,
                    windowSize: IntSize,
                    layoutDirection: LayoutDirection,
                    popupContentSize: IntSize,
                ): IntOffset {
                    var x = anchorBounds.left
                    // Try to shift it to the left of the anchor
                    // if the tooltip would collide with the right side of the screen
                    if (x + popupContentSize.width > windowSize.width) {
                        x = anchorBounds.right - popupContentSize.width
                        // Center if it'll also collide with the left side of the screen
                        if (x < 0)
                            x =
                                anchorBounds.left +
                                    (anchorBounds.width - popupContentSize.width) / 2
                    }

                    // Tooltip prefers to be above the anchor,
                    // but if this causes the tooltip to overlap with the anchor
                    // then we place it below the anchor
                    var y = anchorBounds.top - popupContentSize.height - tooltipAnchorSpacing
                    if (y < 0) y = anchorBounds.bottom + tooltipAnchorSpacing
                    return IntOffset(x, y)
                }
            }
        }
    }

    /**
     * [PopupPositionProvider] that should be used with either [RichTooltip] or [PlainTooltip]. It
     * correctly positions the tooltip in respect to the anchor content.
     *
     * @param spacingBetweenTooltipAndAnchor the spacing between the tooltip and the anchor content.
     */
    @Deprecated(
        "Deprecated in favor of rememberTooltipPositionProvider API that " +
            "takes a preferred positioning. Please use rememberTooltipPositionProvider with " +
            "TooltipAnchorPosition.Above if this same behavior is desired.",
        replaceWith =
            ReplaceWith(
                "rememberTooltipPositionProvider(TooltipAnchorPosition.ABOVE, spacingBetweenTooltipAndAnchor)"
            ),
        level = DeprecationLevel.WARNING,
    )
    @Composable
    public fun rememberTooltipPositionProvider(
        spacingBetweenTooltipAndAnchor: Dp = SpacingBetweenTooltipAndAnchor
    ): PopupPositionProvider {
        val tooltipAnchorSpacing =
            with(LocalDensity.current) { spacingBetweenTooltipAndAnchor.roundToPx() }
        return remember(tooltipAnchorSpacing) {
            object : PopupPositionProvider {
                override fun calculatePosition(
                    anchorBounds: IntRect,
                    windowSize: IntSize,
                    layoutDirection: LayoutDirection,
                    popupContentSize: IntSize,
                ): IntOffset {
                    // Horizontal alignment preference: middle -> start -> end
                    // Vertical preference: above -> below

                    // Tooltip prefers to be center aligned horizontally.
                    var x = anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2

                    if (x < 0) {
                        // Make tooltip start aligned if colliding with the
                        // left side of the screen
                        x = anchorBounds.left
                    } else if (x + popupContentSize.width > windowSize.width) {
                        // Make tooltip end aligned if colliding with the
                        // right side of the screen
                        x = anchorBounds.right - popupContentSize.width
                    }

                    // Tooltip prefers to be above the anchor,
                    // but if this causes the tooltip to overlap with the anchor
                    // then we place it below the anchor
                    var y = anchorBounds.top - popupContentSize.height - tooltipAnchorSpacing
                    if (y < 0) y = anchorBounds.bottom + tooltipAnchorSpacing
                    return IntOffset(x, y)
                }
            }
        }
    }

    /**
     * [PopupPositionProvider] that should be used with either [RichTooltip] or [PlainTooltip]. It
     * correctly positions the tooltip in respect to the anchor content.
     *
     * @param positioning [TooltipAnchorPosition] that determines where the tooltip is placed
     *   relative to the anchor.
     * @param spacingBetweenTooltipAndAnchor the spacing between the tooltip and the anchor content.
     */
    @Composable
    public fun rememberTooltipPositionProvider(
        positioning: TooltipAnchorPosition,
        spacingBetweenTooltipAndAnchor: Dp = SpacingBetweenTooltipAndAnchor,
    ): PopupPositionProvider {
        val tooltipAnchorSpacing =
            with(LocalDensity.current) { spacingBetweenTooltipAndAnchor.roundToPx() }
        val windowContainerSize = LocalWindowInfo.current.containerSize
        return remember(tooltipAnchorSpacing, positioning, windowContainerSize) {
            TooltipPositionProviderImpl(positioning, tooltipAnchorSpacing, windowContainerSize)
        }
    }

    internal val DefaultCaretShape = DefaultTooltipCaretShape(caretSize)
}

@Stable
@Immutable
@ExperimentalMaterial3Api
public class RichTooltipColors(
    public val containerColor: Color,
    public val contentColor: Color,
    public val titleContentColor: Color,
    public val actionContentColor: Color,
) {
    /**
     * Returns a copy of this [RichTooltipColors], optionally overriding some of the values. This
     * uses the [Color.Unspecified] to mean “use the value from the source”
     */
    public fun copy(
        containerColor: Color = this.containerColor,
        contentColor: Color = this.contentColor,
        titleContentColor: Color = this.titleContentColor,
        actionContentColor: Color = this.actionContentColor,
    ): RichTooltipColors =
        RichTooltipColors(
            containerColor.takeOrElse { this.containerColor },
            contentColor.takeOrElse { this.contentColor },
            titleContentColor.takeOrElse { this.titleContentColor },
            actionContentColor.takeOrElse { this.actionContentColor },
        )

    public override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RichTooltipColors) return false

        if (containerColor != other.containerColor) return false
        if (contentColor != other.contentColor) return false
        if (titleContentColor != other.titleContentColor) return false
        if (actionContentColor != other.actionContentColor) return false

        return true
    }

    public override fun hashCode(): Int {
        var result = containerColor.hashCode()
        result = 31 * result + contentColor.hashCode()
        result = 31 * result + titleContentColor.hashCode()
        result = 31 * result + actionContentColor.hashCode()
        return result
    }
}

@JvmInline
@ExperimentalMaterial3Api
public value class TooltipAnchorPosition private constructor(private val value: Int) {
    public override fun toString(): String {
        return when (this) {
            Above -> "Above"
            Below -> "Below"
            Left -> "Left"
            Right -> "Right"
            Start -> "Start"
            End -> "End"
            else -> "Invalid"
        }
    }

    public companion object {
        /** Places the tooltip above the anchor */
        public val Above: TooltipAnchorPosition
            get() = TooltipAnchorPosition(1)

        /** Places the tooltip below the anchor */
        public val Below: TooltipAnchorPosition
            get() = TooltipAnchorPosition(2)

        /** Places the tooltip on the left of the anchor */
        public val Left: TooltipAnchorPosition
            get() = TooltipAnchorPosition(3)

        /** Places the tooltip on the right of the anchor */
        public val Right: TooltipAnchorPosition
            get() = TooltipAnchorPosition(4)

        /** Places the tooltip at the start of the anchor */
        public val Start: TooltipAnchorPosition
            get() = TooltipAnchorPosition(5)

        /** Places the tooltip at the end of the anchor */
        public val End: TooltipAnchorPosition
            get() = TooltipAnchorPosition(6)
    }
}

/**
 * Create and remember the default [TooltipState] for [TooltipBox].
 *
 * @param initialIsVisible the initial value for the tooltip's visibility when drawn.
 * @param isPersistent [Boolean] that determines if the tooltip associated with this will be
 *   persistent or not. If isPersistent is true, then the tooltip will only be dismissed when the
 *   user clicks outside the bounds of the tooltip or if [TooltipState.dismiss] is called. When
 *   isPersistent is false, the tooltip will dismiss after a short duration. Ideally, this should be
 *   set to true when there is actionable content being displayed within a tooltip.
 * @param mutatorMutex [MutatorMutex] used to ensure that for all of the tooltips associated with
 *   the mutator mutex, only one will be shown on the screen at any time.
 */
@Composable
@ExperimentalMaterial3Api
public fun rememberTooltipState(
    initialIsVisible: Boolean = false,
    isPersistent: Boolean = false,
    mutatorMutex: MutatorMutex = BasicTooltipDefaults.GlobalMutatorMutex,
): TooltipState =
    if (isPersistent) {
        rememberSaveable(
            mutatorMutex,
            saver = TooltipStateImpl.Saver(mutatorMutex = mutatorMutex),
        ) {
            TooltipStateImpl(
                initialIsVisible = initialIsVisible,
                isPersistent = true,
                mutatorMutex = mutatorMutex,
            )
        }
    } else {
        remember(mutatorMutex) {
            TooltipStateImpl(
                initialIsVisible = initialIsVisible,
                isPersistent = false,
                mutatorMutex = mutatorMutex,
            )
        }
    }

/**
 * Constructor extension function for [TooltipState]
 *
 * @param initialIsVisible the initial value for the tooltip's visibility when drawn.
 * @param isPersistent [Boolean] that determines if the tooltip associated with this will be
 *   persistent or not. If isPersistent is true, then the tooltip will only be dismissed when the
 *   user clicks outside the bounds of the tooltip or if [TooltipState.dismiss] is called. When
 *   isPersistent is false, the tooltip will dismiss after a short duration. Ideally, this should be
 *   set to true when there is actionable content being displayed within a tooltip.
 * @param mutatorMutex [MutatorMutex] used to ensure that for all of the tooltips associated with
 *   the mutator mutex, only one will be shown on the screen at any time.
 */
@ExperimentalMaterial3Api
public fun TooltipState(
    initialIsVisible: Boolean = false,
    isPersistent: Boolean = true,
    mutatorMutex: MutatorMutex = BasicTooltipDefaults.GlobalMutatorMutex,
): TooltipState =
    TooltipStateImpl(
        initialIsVisible = initialIsVisible,
        isPersistent = isPersistent,
        mutatorMutex = mutatorMutex,
    )

@OptIn(ExperimentalMaterial3Api::class)
private class TooltipPositionProviderImpl(
    val type: TooltipAnchorPosition,
    val tooltipAnchorSpacing: Int,
    val windowContainerSize: IntSize,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        return when (type) {
            TooltipAnchorPosition.Left ->
                leftPositioning(anchorBounds, popupContentSize, windowContainerSize)
            TooltipAnchorPosition.Right ->
                rightPositioning(anchorBounds, popupContentSize, windowContainerSize)
            TooltipAnchorPosition.Above ->
                abovePositioning(anchorBounds, popupContentSize, windowContainerSize)
            TooltipAnchorPosition.Below ->
                belowPositioning(anchorBounds, popupContentSize, windowContainerSize)
            TooltipAnchorPosition.Start ->
                startPositioning(
                    layoutDirection,
                    anchorBounds,
                    popupContentSize,
                    windowContainerSize,
                )
            TooltipAnchorPosition.End ->
                endPositioning(layoutDirection, anchorBounds, popupContentSize, windowContainerSize)
            else -> abovePositioning(anchorBounds, popupContentSize, windowContainerSize)
        }
    }

    fun leftPositioning(
        anchorBounds: IntRect,
        popupContentSize: IntSize,
        windowSize: IntSize,
    ): IntOffset {
        // Horizontal alignment preference: left -> right
        // Vertical preference: center

        // Tooltip prefers to be to the left of the anchor
        var x = anchorBounds.left - (popupContentSize.width + tooltipAnchorSpacing)

        if (x < 0) {
            // Flip the tooltip to be on the right if
            // it collides with the left side of the screen
            x = anchorBounds.right + tooltipAnchorSpacing
        }
        x = x.coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))

        // We vertically center the tooltip with the anchor
        var y = (anchorBounds.top + anchorBounds.bottom - popupContentSize.height) / 2
        y = y.coerceIn(0, maxOf(0, windowSize.height - popupContentSize.height))
        return IntOffset(x, y)
    }

    fun rightPositioning(
        anchorBounds: IntRect,
        popupContentSize: IntSize,
        windowSize: IntSize,
    ): IntOffset {
        // Horizontal alignment preference: right -> left
        // Vertical preference: center

        // Tooltip prefers to be to the right of the anchor
        var x = anchorBounds.right + tooltipAnchorSpacing

        if (x + popupContentSize.width > windowSize.width) {
            // Flip the tooltip to be on the left if
            // it collides with the right side of the screen
            x = anchorBounds.left - (popupContentSize.width + tooltipAnchorSpacing)
        }
        x = x.coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))

        // We vertically center the tooltip with the anchor
        var y = (anchorBounds.top + anchorBounds.bottom - popupContentSize.height) / 2
        y = y.coerceIn(0, maxOf(0, windowSize.height - popupContentSize.height))
        return IntOffset(x, y)
    }

    fun abovePositioning(
        anchorBounds: IntRect,
        popupContentSize: IntSize,
        windowSize: IntSize,
    ): IntOffset {
        // Horizontal alignment preference: middle -> start -> end
        // Vertical preference: above -> below

        // Tooltip prefers to be center aligned horizontally.
        var x = anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2

        x = x.coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))

        // Tooltip prefers to be above the anchor,
        // but if this causes the tooltip to overlap with the anchor
        // then we place it below the anchor
        var y = anchorBounds.top - popupContentSize.height - tooltipAnchorSpacing
        if (y < 0) y = anchorBounds.bottom + tooltipAnchorSpacing
        y = y.coerceIn(0, maxOf(0, windowSize.height - popupContentSize.height))
        return IntOffset(x, y)
    }

    fun belowPositioning(
        anchorBounds: IntRect,
        popupContentSize: IntSize,
        windowSize: IntSize,
    ): IntOffset {
        // Horizontal alignment preference: middle -> start -> end
        // Vertical preference: below -> above

        // Tooltip prefers to be center aligned horizontally.
        var x = anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2

        x = x.coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))

        // Tooltip prefers to be below the anchor,
        // but if this causes the tooltip to overlap with the anchor
        // then we place it above the anchor
        var y = anchorBounds.bottom + tooltipAnchorSpacing
        if (y + popupContentSize.height > windowSize.height) {
            y = anchorBounds.top - popupContentSize.height - tooltipAnchorSpacing
        }
        y = y.coerceIn(0, maxOf(0, windowSize.height - popupContentSize.height))
        return IntOffset(x, y)
    }

    fun startPositioning(
        layoutDirection: LayoutDirection,
        anchorBounds: IntRect,
        popupContentSize: IntSize,
        windowSize: IntSize,
    ): IntOffset {
        return if (layoutDirection == LayoutDirection.Ltr) {
            leftPositioning(anchorBounds, popupContentSize, windowSize)
        } else {
            rightPositioning(anchorBounds, popupContentSize, windowSize)
        }
    }

    fun endPositioning(
        layoutDirection: LayoutDirection,
        anchorBounds: IntRect,
        popupContentSize: IntSize,
        windowSize: IntSize,
    ): IntOffset {
        return if (layoutDirection == LayoutDirection.Ltr) {
            rightPositioning(anchorBounds, popupContentSize, windowSize)
        } else {
            leftPositioning(anchorBounds, popupContentSize, windowSize)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Stable
internal class TooltipStateImpl(
    initialIsVisible: Boolean,
    override val isPersistent: Boolean,
    private val mutatorMutex: MutatorMutex,
) : TooltipState {
    override val transition: MutableTransitionState<Boolean> =
        MutableTransitionState(initialIsVisible)

    override val isVisible: Boolean
        get() = transition.currentState || transition.targetState

    /** continuation used to clean up */
    private var job: (CancellableContinuation<Unit>)? = null

    private var pendingShowOnRestore: Boolean = false

    internal val hasPendingRestore: Boolean
        get() = pendingShowOnRestore

    internal fun consumePendingRestore(): Boolean {
        val pending = pendingShowOnRestore
        pendingShowOnRestore = false
        return pending
    }

    /**
     * Show the tooltip associated with the current [TooltipState]. When this method is called, all
     * of the other tooltips associated with [mutatorMutex] will be dismissed.
     *
     * @param mutatePriority [MutatePriority] to be used with [mutatorMutex].
     */
    override suspend fun show(mutatePriority: MutatePriority) {
        pendingShowOnRestore = false
        val cancellableShow: suspend () -> Unit = {
            suspendCancellableCoroutine { continuation ->
                transition.targetState = true
                job = continuation
            }
        }

        // Show associated tooltip for [TooltipDuration] amount of time
        // or until tooltip is explicitly dismissed depending on [isPersistent].
        mutatorMutex.mutate(mutatePriority) {
            try {
                if (isPersistent || mutatePriority == MutatePriority.UserInput) {
                    cancellableShow()
                } else {
                    withTimeout(BasicTooltipDefaults.TooltipDuration) { cancellableShow() }
                }
            } finally {
                if (mutatePriority != MutatePriority.PreventUserInput) {
                    // timeout or cancellation has occurred and we close out the current tooltip.
                    dismiss()
                }
            }
        }
    }

    /** Dismiss the tooltip associated with this [TooltipState] if it's currently being shown. */
    override fun dismiss() {
        pendingShowOnRestore = false
        transition.targetState = false
        if (isPersistent) {
            job?.cancel()
        }
    }

    /** Cleans up [mutatorMutex] when the tooltip associated with this state leaves Composition. */
    override fun onDispose() {
        job?.cancel()
    }

    companion object {
        private val DefaultPersistentSaver: Saver<TooltipStateImpl, Boolean> =
            createPersistentSaver(BasicTooltipDefaults.GlobalMutatorMutex)

        private fun createPersistentSaver(
            mutatorMutex: MutatorMutex
        ): Saver<TooltipStateImpl, Boolean> =
            Saver(
                save = { it.transition.targetState },
                restore = {
                    TooltipStateImpl(
                            initialIsVisible = false,
                            isPersistent = true,
                            mutatorMutex = mutatorMutex,
                        )
                        .apply { pendingShowOnRestore = it }
                },
            )

        /** The default [Saver] implementation for persistent [TooltipStateImpl]. */
        fun Saver(mutatorMutex: MutatorMutex): Saver<TooltipStateImpl, Boolean> =
            if (mutatorMutex === BasicTooltipDefaults.GlobalMutatorMutex) {
                DefaultPersistentSaver
            } else {
                createPersistentSaver(mutatorMutex)
            }
    }
}

/**
 * The state that is associated with a [TooltipBox]. Each instance of [TooltipBox] should have its
 * own [TooltipState].
 */
@ExperimentalMaterial3Api
public interface TooltipState {
    /**
     * The current transition state of the tooltip. Used to start the transition of the tooltip when
     * fading in and out.
     */
    public val transition: MutableTransitionState<Boolean>

    /** [Boolean] that indicates if the tooltip is currently being shown or not. */
    public val isVisible: Boolean

    /**
     * [Boolean] that determines if the tooltip associated with this will be persistent or not. If
     * [isPersistent] is true, then the tooltip will only be dismissed when the user clicks outside
     * the bounds of the tooltip or if [dismiss] is called. When [isPersistent] is false, the
     * tooltip will dismiss after a short duration. Ideally, this should be set to true when there
     * is actionable content being displayed within a tooltip.
     */
    public val isPersistent: Boolean

    /**
     * Show the tooltip associated with the current [TooltipState]. When this method is called all
     * of the other tooltips currently being shown will dismiss.
     *
     * @param mutatePriority [MutatePriority] to be used.
     */
    public suspend fun show(mutatePriority: MutatePriority = MutatePriority.Default)

    /** Dismiss the tooltip associated with this [TooltipState] if it's currently being shown. */
    public fun dismiss()

    /** Clean up when the this state leaves Composition. */
    public fun onDispose()
}

@Stable
internal fun Modifier.textVerticalPadding(subheadExists: Boolean, actionExists: Boolean): Modifier {
    return if (!subheadExists && !actionExists) {
        this.padding(vertical = PlainTooltipVerticalPadding)
    } else {
        this.paddingFromBaseline(top = HeightFromSubheadToTextFirstLine)
            .padding(bottom = TextBottomPadding)
    }
}

internal fun caretX(tooltipWidth: Float, anchorBounds: Rect, tooltipLeft: Float): Float {
    val anchorMid = (anchorBounds.left + anchorBounds.right) / 2
    return (anchorMid - tooltipLeft).coerceIn(0f, tooltipWidth)
}

@OptIn(ExperimentalMaterial3Api::class)
private fun Modifier.layoutCaret(
    transformationMatrix: MutableState<Matrix>,
    getAnchorLayoutCoordinates: () -> LayoutCoordinates?,
    positionProvider: PopupPositionProvider,
    layoutDirection: LayoutDirection,
): Modifier =
    this.onLayoutRectChanged(throttleMillis = 0, debounceMillis = 0) { bounds ->
        val anchorCoordinates = getAnchorLayoutCoordinates()
        if (anchorCoordinates != null && anchorCoordinates.isAttached) {
            val tooltipScreenPos = bounds.boundsInScreen
            val anchorScreenPos = anchorCoordinates.positionOnScreen()
            val tooltipWidth = bounds.width.toFloat()
            val tooltipHeight = bounds.height.toFloat()
            val anchorSize = anchorCoordinates.size
            val anchorBounds = Rect(anchorScreenPos, anchorSize.toSize())

            val isBelow = tooltipScreenPos.top > anchorScreenPos.y
            val isToTheRight = tooltipScreenPos.left > anchorScreenPos.x

            val caretY =
                if (positionProvider is TooltipPositionProviderImpl) {
                    when (positionProvider.type) {
                        TooltipAnchorPosition.Left,
                        TooltipAnchorPosition.Right,
                        TooltipAnchorPosition.Start,
                        TooltipAnchorPosition.End -> {
                            tooltipHeight / 2
                        }
                        else -> {
                            if (isBelow) 0f else tooltipHeight
                        }
                    }
                } else {
                    if (isBelow) 0f else tooltipHeight
                }

            val position =
                if (positionProvider is TooltipPositionProviderImpl) {
                    when (positionProvider.type) {
                        TooltipAnchorPosition.Left -> {
                            val caretX = if (isToTheRight) 0f else tooltipWidth
                            Offset(x = caretX, y = caretY)
                        }
                        TooltipAnchorPosition.Right -> {
                            val caretX = if (!isToTheRight) tooltipWidth else 0f
                            Offset(x = caretX, y = caretY)
                        }
                        TooltipAnchorPosition.Start -> {
                            val caretX =
                                if (layoutDirection == LayoutDirection.Ltr) {
                                    if (isToTheRight) 0f else tooltipWidth
                                } else {
                                    if (!isToTheRight) tooltipWidth else 0f
                                }
                            Offset(x = caretX, y = caretY)
                        }
                        TooltipAnchorPosition.End -> {
                            val caretX =
                                if (layoutDirection == LayoutDirection.Ltr) {
                                    if (!isToTheRight) tooltipWidth else 0f
                                } else {
                                    if (isToTheRight) 0f else tooltipWidth
                                }
                            Offset(x = caretX, y = caretY)
                        }
                        else -> {
                            Offset(
                                x =
                                    caretX(
                                        tooltipWidth = tooltipWidth,
                                        anchorBounds = anchorBounds,
                                        tooltipLeft = tooltipScreenPos.left.toFloat(),
                                    ),
                                y = caretY,
                            )
                        }
                    }
                } else {
                    Offset(
                        x =
                            caretX(
                                tooltipWidth = tooltipWidth,
                                anchorBounds = anchorBounds,
                                tooltipLeft = tooltipScreenPos.left.toFloat(),
                            ),
                        y = caretY,
                    )
                }

            val matrix = Matrix()
            matrix.translate(x = position.x, y = position.y)

            if (positionProvider is TooltipPositionProviderImpl) {
                when (positionProvider.type) {
                    TooltipAnchorPosition.Left -> {
                        if (isToTheRight) {
                            matrix.rotateZ(90f)
                        } else {
                            matrix.rotateZ(-90f)
                        }
                    }
                    TooltipAnchorPosition.Right -> {
                        if (!isToTheRight) {
                            matrix.rotateZ(-90f)
                        } else {
                            matrix.rotateZ(90f)
                        }
                    }
                    TooltipAnchorPosition.Start -> {
                        if (layoutDirection == LayoutDirection.Ltr) {
                            if (isToTheRight) {
                                matrix.rotateZ(90f)
                            } else {
                                matrix.rotateZ(-90f)
                            }
                        } else {
                            if (!isToTheRight) {
                                matrix.rotateZ(-90f)
                            } else {
                                matrix.rotateZ(90f)
                            }
                        }
                    }
                    TooltipAnchorPosition.End -> {
                        if (layoutDirection == LayoutDirection.Ltr) {
                            if (!isToTheRight) {
                                matrix.rotateZ(-90f)
                            } else {
                                matrix.rotateZ(90f)
                            }
                        } else {
                            if (isToTheRight) {
                                matrix.rotateZ(90f)
                            } else {
                                matrix.rotateZ(-90f)
                            }
                        }
                    }
                    else -> {
                        if (isBelow) {
                            matrix.rotateX(180f)
                        }
                    }
                }
            } else {
                if (isBelow) {
                    matrix.rotateX(180f)
                }
            }
            transformationMatrix.value = matrix
        }
    }

/**
 * Default [Shape] of the caret used by tooltips.
 *
 * @param caretSize the size of the caret used
 */
@ExperimentalMaterial3Api
public class DefaultTooltipCaretShape(public val caretSize: DpSize = TooltipDefaults.caretSize) :
    Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val caretPath = Path()
        val caretWidthPx: Float
        val caretHeightPx: Float
        with(density) {
            caretWidthPx = caretSize.width.toPx()
            caretHeightPx = caretSize.height.toPx()
        }

        caretPath.apply {
            moveTo(x = 0f, 0f)
            lineTo(x = caretWidthPx / 2, y = 0f)
            lineTo(x = 0f, y = caretHeightPx)
            lineTo(x = -caretWidthPx / 2, y = 0f)
            close()
        }

        return Outline.Generic(caretPath)
    }
}

private class TooltipCaretShape(
    private val transformationMatrix: MutableState<Matrix>,
    private val tooltipShape: Shape,
    private val caretShape: Shape,
) : Shape {
    val tooltipPath = Path()
    val combinedPath = Path()
    val caretPath = Path()

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        tooltipPath.reset()
        combinedPath.reset()
        caretPath.reset()

        val tooltipOutline = tooltipShape.createOutline(size, layoutDirection, density)
        val caretOutline = caretShape.createOutline(size, layoutDirection, density)

        when (tooltipOutline) {
            is Outline.Generic -> tooltipPath.addPath(tooltipOutline.path)
            is Outline.Rounded -> tooltipPath.addRoundRect(tooltipOutline.roundRect)
            is Outline.Rectangle -> tooltipPath.addRect(tooltipOutline.rect)
        }

        // Applies the given caret shape to the caret path that will be manipulated
        when (caretOutline) {
            is Outline.Generic -> caretPath.addPath(caretOutline.path)
            is Outline.Rounded -> caretPath.addRoundRect(caretOutline.roundRect)
            is Outline.Rectangle -> caretPath.addRect(caretOutline.rect)
        }

        caretPath.transform(transformationMatrix.value)

        if (tooltipOutline is Outline.Rounded) {
            val roundRect = tooltipOutline.roundRect
            val caretBounds = caretPath.getBounds()
            var dx = 0f
            var dy = 0f
            if (caretBounds.width < size.width) {
                if (caretBounds.top >= size.height - 1f) {
                    // Caret is on the bottom edge
                    val minX = roundRect.bottomLeftCornerRadius.x
                    val maxX = size.width - roundRect.bottomRightCornerRadius.x
                    if (maxX - minX >= caretBounds.width) {
                        if (caretBounds.left < minX) {
                            dx = minX - caretBounds.left
                        } else if (caretBounds.right > maxX) {
                            dx = maxX - caretBounds.right
                        }
                    }
                } else if (caretBounds.bottom <= 1f) {
                    // Caret is on the top edge
                    val minX = roundRect.topLeftCornerRadius.x
                    val maxX = size.width - roundRect.topRightCornerRadius.x
                    if (maxX - minX >= caretBounds.width) {
                        if (caretBounds.left < minX) {
                            dx = minX - caretBounds.left
                        } else if (caretBounds.right > maxX) {
                            dx = maxX - caretBounds.right
                        }
                    }
                }
            }
            if (caretBounds.height < size.height) {
                if (caretBounds.left >= size.width - 1f) {
                    // Caret is on the right edge
                    val minY = roundRect.topRightCornerRadius.y
                    val maxY = size.height - roundRect.bottomRightCornerRadius.y
                    if (maxY - minY >= caretBounds.height) {
                        if (caretBounds.top < minY) {
                            dy = minY - caretBounds.top
                        } else if (caretBounds.bottom > maxY) {
                            dy = maxY - caretBounds.bottom
                        }
                    }
                } else if (caretBounds.right <= 1f) {
                    // Caret is on the left edge
                    val minY = roundRect.topLeftCornerRadius.y
                    val maxY = size.height - roundRect.bottomLeftCornerRadius.y
                    if (maxY - minY >= caretBounds.height) {
                        if (caretBounds.top < minY) {
                            dy = minY - caretBounds.top
                        } else if (caretBounds.bottom > maxY) {
                            dy = maxY - caretBounds.bottom
                        }
                    }
                }
            }
            if (dx != 0f || dy != 0f) {
                caretPath.translate(Offset(dx, dy))
            }
        }

        combinedPath.op(path1 = tooltipPath, path2 = caretPath, operation = PathOperation.Union)

        return Outline.Generic(combinedPath)
    }
}

/**
 * TODO(b/496338253): Remove this function once bug where tooltip text is not announced by a11y
 *   screen readers is resolved.
 */
@Composable
@ExperimentalMaterial3Api
internal fun TooltipScope.PlainTooltipInternal(
    tooltipText: String,
    modifier: Modifier = Modifier,
    caretShape: (Shape)? = null,
    maxWidth: Dp = TooltipDefaults.plainTooltipMaxWidth,
    shape: Shape = TooltipDefaults.plainTooltipContainerShape,
    contentColor: Color = TooltipDefaults.plainTooltipContentColor,
    containerColor: Color = TooltipDefaults.plainTooltipContainerColor,
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    PlainTooltip(
        modifier =
            Modifier.semantics {
                    liveRegion = LiveRegionMode.Assertive
                    paneTitle = tooltipText
                }
                .then(modifier),
        caretShape = caretShape,
        maxWidth = maxWidth,
        shape = shape,
        contentColor = contentColor,
        containerColor = containerColor,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        content = content,
    )
}

internal val SpacingBetweenTooltipAndAnchor
    get() = 4.dp
internal val TooltipMinHeight
    get() = 24.dp
internal val TooltipMinWidth
    get() = 40.dp
private val PlainTooltipVerticalPadding
    get() = 4.dp
private val PlainTooltipHorizontalPadding
    get() = 8.dp
internal val PlainTooltipContentPadding =
    PaddingValues(PlainTooltipHorizontalPadding, PlainTooltipVerticalPadding)
internal val RichTooltipHorizontalPadding
    get() = 16.dp
internal val HeightToSubheadFirstLine
    get() = 28.dp
private val HeightFromSubheadToTextFirstLine
    get() = 24.dp
private val TextBottomPadding
    get() = 16.dp
internal val ActionLabelMinHeight
    get() = 36.dp
internal val ActionLabelBottomPadding
    get() = 8.dp
