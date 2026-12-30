/*
 * Copyright 2021 The Android Open Source Project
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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.internal.ProvideContentColorTextStyle
import androidx.compose.material3.internal.Strings
import androidx.compose.material3.internal.getString
import androidx.compose.material3.tokens.DialogTokens
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.takeOrElse
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastForEachIndexed
import androidx.compose.ui.util.fastMaxOfOrNull
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.max
import kotlin.math.min

/**
 * [Material Design basic dialog](https://m3.material.io/components/dialogs/overview)
 *
 * Dialogs provide important prompts in a user flow. They can require an action, communicate
 * information, or help users accomplish a task.
 *
 * ![Basic dialog
 * image](https://developer.android.com/images/reference/androidx/compose/material3/basic-dialog.png)
 *
 * The dialog will position its buttons, typically [TextButton]s, based on the available space. By
 * default it will try to place them horizontally next to each other and fallback to horizontal
 * placement if not enough space is available.
 *
 * Simple usage:
 *
 * @sample androidx.compose.material3.samples.AlertDialogSample
 *
 * Usage with a "Hero" icon:
 *
 * @sample androidx.compose.material3.samples.AlertDialogWithIconSample
 * @param onDismissRequest called when the user tries to dismiss the Dialog by clicking outside or
 *   pressing the back button. This is not called when the dismiss button is clicked.
 * @param confirmButton button which is meant to confirm a proposed action, thus resolving what
 *   triggered the dialog. The dialog does not set up any events for this button so they need to be
 *   set up by the caller.
 * @param modifier the [Modifier] to be applied to this dialog
 * @param dismissButton button which is meant to dismiss the dialog. The dialog does not set up any
 *   events for this button so they need to be set up by the caller.
 * @param icon optional icon that will appear above the [title] or above the [text], in case a title
 *   was not provided.
 * @param title title which should specify the purpose of the dialog. The title is not mandatory,
 *   because there may be sufficient information inside the [text].
 * @param text text which presents the details regarding the dialog's purpose.
 * @param shape defines the shape of this dialog's container
 * @param containerColor the color used for the background of this dialog. Use [Color.Transparent]
 *   to have no color.
 * @param iconContentColor the content color used for the icon.
 * @param titleContentColor the content color used for the title.
 * @param textContentColor the content color used for the text.
 * @param tonalElevation when [containerColor] is [ColorScheme.surface], a translucent primary color
 *   overlay is applied on top of the container. A higher tonal elevation value will result in a
 *   darker color in light theme and lighter color in dark theme. See also: [Surface].
 * @param properties typically platform specific properties to further configure the dialog.
 * @see BasicAlertDialog
 */
@Composable
public expect fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    shape: Shape = AlertDialogDefaults.shape,
    containerColor: Color = AlertDialogDefaults.containerColor,
    iconContentColor: Color = AlertDialogDefaults.iconContentColor,
    titleContentColor: Color = AlertDialogDefaults.titleContentColor,
    textContentColor: Color = AlertDialogDefaults.textContentColor,
    tonalElevation: Dp = AlertDialogDefaults.TonalElevation,
    properties: DialogProperties = DialogProperties(),
)

/**
 * [Basic alert dialog dialog](https://m3.material.io/components/dialogs/overview)
 *
 * Dialogs provide important prompts in a user flow. They can require an action, communicate
 * information, or help users accomplish a task.
 *
 * ![Basic dialog
 * image](https://developer.android.com/images/reference/androidx/compose/material3/basic-dialog.png)
 *
 * This basic alert dialog expects an arbitrary content that is defined by the caller. Note that
 * your content will need to define its own styling.
 *
 * By default, the displayed dialog has the minimum height and width that the Material Design spec
 * defines. If required, these constraints can be overwritten by providing a `width` or `height`
 * [Modifier]s.
 *
 * Basic alert dialog usage with custom content:
 *
 * @sample androidx.compose.material3.samples.BasicAlertDialogSample
 * @param onDismissRequest called when the user tries to dismiss the Dialog by clicking outside or
 *   pressing the back button. This is not called when the dismiss button is clicked.
 * @param modifier the [Modifier] to be applied to this dialog's content.
 * @param properties typically platform specific properties to further configure the dialog.
 * @param content the content of the dialog
 */
@Composable
public fun BasicAlertDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        val dialogPaneDescription = getString(Strings.Dialog)
        Box(
            modifier =
                modifier
                    .sizeIn(minWidth = DialogMinWidth, maxWidth = DialogMaxWidth)
                    .then(Modifier.semantics { paneTitle = dialogPaneDescription }),
            propagateMinConstraints = true,
        ) {
            content()
        }
    }
}

/**
 * [Basic alert dialog dialog](https://m3.material.io/components/dialogs/overview)
 *
 * Dialogs provide important prompts in a user flow. They can require an action, communicate
 * information, or help users accomplish a task.
 *
 * ![Basic dialog
 * image](https://developer.android.com/images/reference/androidx/compose/material3/basic-dialog.png)
 *
 * This basic alert dialog expects an arbitrary content that is defined by the caller. Note that
 * your content will need to define its own styling.
 *
 * By default, the displayed dialog has the minimum height and width that the Material Design spec
 * defines. If required, these constraints can be overwritten by providing a `width` or `height`
 * [Modifier]s.
 *
 * Basic alert dialog usage with custom content:
 *
 * @sample androidx.compose.material3.samples.BasicAlertDialogSample
 * @param onDismissRequest called when the user tries to dismiss the Dialog by clicking outside or
 *   pressing the back button. This is not called when the dismiss button is clicked.
 * @param modifier the [Modifier] to be applied to this dialog's content.
 * @param properties typically platform specific properties to further configure the dialog.
 * @param content the content of the dialog
 */
@Deprecated(
    "Use BasicAlertDialog instead",
    replaceWith = ReplaceWith("BasicAlertDialog(onDismissRequest, modifier, properties, content)"),
)
@Composable
public fun AlertDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit,
): Unit = BasicAlertDialog(onDismissRequest, modifier, properties, content)

/** Contains default values used for [AlertDialog] and [BasicAlertDialog]. */
public object AlertDialogDefaults {
    /** The default shape for alert dialogs */
    public val shape: Shape
        @Composable get() = DialogTokens.ContainerShape.value

    /** The default icon size for alert dialogs. */
    public val IconSize: Dp = DialogTokens.IconSize

    /** The default container color for alert dialogs */
    public val containerColor: Color
        @Composable get() = DialogTokens.ContainerColor.value

    /** The default icon color for alert dialogs */
    public val iconContentColor: Color
        @Composable get() = DialogTokens.IconColor.value

    /** The default title color for alert dialogs */
    public val titleContentColor: Color
        @Composable get() = DialogTokens.HeadlineColor.value

    /** The default text color for alert dialogs */
    public val textContentColor: Color
        @Composable get() = DialogTokens.SupportingTextColor.value

    /** The default tonal elevation for alert dialogs */
    public val TonalElevation: Dp = 0.dp

    // Container padding.
    internal val dialogPadding
        get() = PaddingValues(all = dialogPaddingValue)

    // Text padding.
    internal val textPadding
        get() = PaddingValues(bottom = textPaddingValue)

    private val dialogPaddingValue
        get() = if (shouldUsePrecisionPointerComponentSizing.value) 20.dp else 24.dp

    private val textPaddingValue
        get() = if (shouldUsePrecisionPointerComponentSizing.value) 16.dp else 24.dp
}

@Composable
internal fun AlertDialogImpl(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier,
    dismissButton: @Composable (() -> Unit)?,
    icon: @Composable (() -> Unit)?,
    title: @Composable (() -> Unit)?,
    text: @Composable (() -> Unit)?,
    shape: Shape,
    containerColor: Color,
    iconContentColor: Color,
    titleContentColor: Color,
    textContentColor: Color,
    tonalElevation: Dp,
    properties: DialogProperties,
) {
    BasicAlertDialog(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        properties = properties,
    ) {
        AlertDialogContent(
            buttons = {
                AlertDialogFlowRow(
                    mainAxisSpacing = ButtonsMainAxisSpacing,
                    crossAxisSpacing = ButtonsCrossAxisSpacing,
                    // Apply the dialog paddings to the visual bounds of the buttons.
                    excludeOuterMinimumInteractiveSpace = true,
                ) {
                    confirmButton()
                    dismissButton?.invoke()
                }
            },
            icon = icon,
            title = title,
            text = text,
            shape = shape,
            containerColor = containerColor,
            tonalElevation = tonalElevation,
            // Note that a button content color is provided here from the dialog's token, but in
            // most cases, TextButtons should be used for dismiss and confirm buttons. TextButtons
            // will not consume this provided content color value, and will used their own defined
            // or default colors.
            buttonContentColor = DialogTokens.ActionLabelTextColor.value,
            iconContentColor = iconContentColor,
            titleContentColor = titleContentColor,
            textContentColor = textContentColor,
        )
    }
}

@Composable
internal fun AlertDialogContent(
    buttons: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)?,
    title: (@Composable () -> Unit)?,
    text: @Composable (() -> Unit)?,
    shape: Shape,
    containerColor: Color,
    tonalElevation: Dp,
    buttonContentColor: Color,
    iconContentColor: Color,
    titleContentColor: Color,
    textContentColor: Color,
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = containerColor,
        tonalElevation = tonalElevation,
    ) {
        Column(modifier = Modifier.padding(AlertDialogDefaults.dialogPadding)) {
            icon?.let {
                CompositionLocalProvider(LocalContentColor provides iconContentColor) {
                    Box(Modifier.padding(IconPadding).align(Alignment.CenterHorizontally)) {
                        icon()
                    }
                }
            }
            title?.let {
                val textStyle =
                    if (shouldUsePrecisionPointerComponentSizing.value) {
                        MaterialTheme.typography.headlineSmall.copy(
                            fontSize = 20.sp,
                            lineHeight = 26.sp,
                        )
                    } else {
                        DialogTokens.HeadlineFont.value
                    }
                ProvideContentColorTextStyle(
                    contentColor = titleContentColor,
                    textStyle = textStyle,
                ) {
                    Box(
                        // Align the title to the center when an icon is present.
                        Modifier.padding(TitlePadding)
                            .align(
                                if (icon == null) {
                                    Alignment.Start
                                } else {
                                    Alignment.CenterHorizontally
                                }
                            )
                    ) {
                        title()
                    }
                }
            }
            text?.let {
                val textStyle = DialogTokens.SupportingTextFont.value
                ProvideContentColorTextStyle(
                    contentColor = textContentColor,
                    textStyle = textStyle,
                ) {
                    Box(
                        Modifier.weight(weight = 1f, fill = false)
                            .padding(AlertDialogDefaults.textPadding)
                            .align(Alignment.Start)
                    ) {
                        text()
                    }
                }
            }
            Box(modifier = Modifier.align(Alignment.End)) {
                val textStyle = DialogTokens.ActionLabelTextFont.value
                ProvideContentColorTextStyle(
                    contentColor = buttonContentColor,
                    textStyle = textStyle,
                    content = buttons,
                )
            }
        }
    }
}

/**
 * Flow layout for dialog buttons. The confirm button is expected to be the first child of
 * [content]. It comes before the dismiss button when the buttons are stacked vertically, but after
 * the dismiss button when they are placed on the same row.
 *
 * With [ComposeMaterial3Flags.isAlertDialogStylingFixEnabled], [crossAxisSpacing] applies between
 * the visual bounds of the rows, excluding the space added by [minimumInteractiveComponentSize].
 * The spacing can be larger for short buttons, because their touch targets never overlap.
 *
 * @param excludeOuterMinimumInteractiveSpace whether to also exclude that space above the first row
 *   and below the last row from the bounds of this layout, so that the paddings around it are
 *   applied to the visual bounds of the buttons. The touch targets of the buttons are not affected.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AlertDialogFlowRow(
    mainAxisSpacing: Dp,
    crossAxisSpacing: Dp,
    excludeOuterMinimumInteractiveSpace: Boolean = false,
    content: @Composable () -> Unit,
) {
    val minimumInteractiveComponentSize = LocalMinimumInteractiveComponentSize.current
    if (!ComposeMaterial3Flags.isAlertDialogStylingFixEnabled) {
        val buttonPaddingFromMICS =
            minimumInteractiveComponentSize.takeOrElse { 0.dp } - ButtonDefaults.MinHeight
        val spacing = (crossAxisSpacing - buttonPaddingFromMICS).coerceIn(0.dp, crossAxisSpacing)
        val direction = LocalLayoutDirection.current
        // Reverse the row order, but keep the original layout direction inside each button.
        val reversed =
            if (direction == LayoutDirection.Ltr) LayoutDirection.Rtl else LayoutDirection.Ltr
        CompositionLocalProvider(LocalLayoutDirection provides reversed) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(mainAxisSpacing),
                verticalArrangement = Arrangement.spacedBy(spacing),
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides direction, content = content)
            }
        }
        return
    }
    val measurePolicy =
        remember(
            mainAxisSpacing,
            crossAxisSpacing,
            excludeOuterMinimumInteractiveSpace,
            minimumInteractiveComponentSize,
        ) {
            AlertDialogFlowRowMeasurePolicy(
                mainAxisSpacing,
                crossAxisSpacing,
                excludeOuterMinimumInteractiveSpace,
                minimumInteractiveComponentSize,
            )
        }
    Layout(content = content, measurePolicy = measurePolicy)
}

private class AlertDialogFlowRowMeasurePolicy(
    private val mainAxisSpacing: Dp,
    private val crossAxisSpacing: Dp,
    private val excludeOuterMinimumInteractiveSpace: Boolean,
    private val minimumInteractiveComponentSize: Dp,
) : MeasurePolicy {

    override fun MeasureScope.measure(
        measurables: List<Measurable>,
        constraints: Constraints,
    ): MeasureResult {
        val mainAxisSpacingPx = mainAxisSpacing.roundToPx()
        val crossAxisSpacingPx = crossAxisSpacing.roundToPx()
        val minInteractiveSizePx =
            if (
                minimumInteractiveComponentSize.isSpecified &&
                    minimumInteractiveComponentSize > 0.dp
            ) {
                minimumInteractiveComponentSize.roundToPx()
            } else {
                0
            }
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)

        // Break the buttons into rows that fit the available width.
        val rows = mutableListOf<MutableList<Placeable>>()
        var rowWidth = 0
        var width = constraints.minWidth
        measurables.fastForEach {
            val placeable = it.measure(childConstraints)
            if (placeable.width == 0 && placeable.height == 0) return@fastForEach
            val nextWidth = combinedWidth(rowWidth, mainAxisSpacingPx, placeable.width)
            if (rows.isNotEmpty() && nextWidth <= constraints.maxWidth) {
                rows.last().add(placeable)
                rowWidth = nextWidth
            } else {
                rows.add(mutableListOf(placeable))
                rowWidth = placeable.width
            }
            width = max(width, rowWidth)
        }

        // Stack the rows so that the spacing between their visual bounds is crossAxisSpacing.
        val rowsY = IntArray(rows.size)
        var height = 0
        var topSpace = 0
        var bottomSpace = 0
        rows.fastForEachIndexed { index, row ->
            val rowHeight = row.fastMaxOfOrNull { it.height } ?: 0
            var rowTopSpace = rowHeight
            var rowVisualBottom = 0
            row.fastForEach {
                if (it.height > 0) {
                    val childTopSpace = it.minimumInteractiveTopSpace(minInteractiveSizePx)
                    rowTopSpace = min(rowTopSpace, childTopSpace)
                    rowVisualBottom =
                        max(
                            rowVisualBottom,
                            it.minimumInteractiveVisualBottom(minInteractiveSizePx, childTopSpace),
                        )
                }
            }
            if (index == 0) {
                topSpace = rowTopSpace
            } else {
                height += (crossAxisSpacingPx - bottomSpace - rowTopSpace).coerceAtLeast(0)
            }
            rowsY[index] = height
            height += rowHeight
            bottomSpace = rowHeight - rowVisualBottom
        }
        if (!excludeOuterMinimumInteractiveSpace) {
            topSpace = 0
            bottomSpace = 0
        }

        return layout(width, constraints.constrainHeight(height - topSpace - bottomSpace)) {
            rows.fastForEachIndexed { index, row ->
                // The confirm button is placed at the end of the row, and the dismiss button
                // before it.
                var x = width
                row.fastForEach {
                    x -= it.width
                    it.placeRelative(x, rowsY[index] - topSpace)
                    x -= mainAxisSpacingPx
                }
            }
        }
    }

    // A child can report Constraints.Infinity during intrinsic measurement. Saturate the sum
    // so that it fits an unbounded row but never wraps around to fit a bounded one.
    private fun combinedWidth(rowWidth: Int, spacing: Int, childWidth: Int): Int =
        (rowWidth.toLong() + spacing + childWidth)
            .coerceAtMost(Constraints.Infinity.toLong())
            .toInt()

    override fun IntrinsicMeasureScope.minIntrinsicWidth(
        measurables: List<IntrinsicMeasurable>,
        height: Int,
    ): Int = measurables.fastMaxOfOrNull { it.minIntrinsicWidth(height) } ?: 0

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(
        measurables: List<IntrinsicMeasurable>,
        height: Int,
    ): Int {
        val spacing = mainAxisSpacing.roundToPx()
        var width = 0
        var hasChild = false
        measurables.fastForEach {
            val childWidth = it.maxIntrinsicWidth(height)
            if (childWidth == 0 && it.maxIntrinsicHeight(0) == 0) return@fastForEach
            width = if (hasChild) combinedWidth(width, spacing, childWidth) else childWidth
            hasChild = true
        }
        return width
    }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
    ): Int =
        intrinsicHeight(measurables, width) { measurable, w -> measurable.minIntrinsicHeight(w) }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
    ): Int =
        intrinsicHeight(measurables, width) { measurable, w -> measurable.maxIntrinsicHeight(w) }

    /**
     * Returns the total height of the rows that the buttons are broken into for the given [width].
     * Alignment lines are not available during intrinsic measurements, so the space added by
     * [Modifier.minimumInteractiveComponentSize] is not excluded here.
     */
    private inline fun IntrinsicMeasureScope.intrinsicHeight(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
        childHeight: (IntrinsicMeasurable, Int) -> Int,
    ): Int {
        val mainAxisSpacingPx = mainAxisSpacing.roundToPx()
        val crossAxisSpacingPx = crossAxisSpacing.roundToPx()
        var height = 0
        var rowWidth = 0
        var rowHeight = 0
        var hasChild = false
        measurables.fastForEach { measurable ->
            val w = min(measurable.maxIntrinsicWidth(Constraints.Infinity), width)
            val h = childHeight(measurable, w)
            if (w == 0 && h == 0) return@fastForEach
            val nextWidth = combinedWidth(rowWidth, mainAxisSpacingPx, w)
            if (hasChild && nextWidth <= width) {
                rowWidth = nextWidth
                rowHeight = max(rowHeight, h)
            } else {
                if (hasChild) height += rowHeight + crossAxisSpacingPx
                rowWidth = w
                rowHeight = h
            }
            hasChild = true
        }
        return height + rowHeight
    }
}

/**
 * Returns the space added above this placeable by [Modifier.minimumInteractiveComponentSize], or 0
 * if there is none.
 *
 * When a child has outer vertical padding or composite content around an interactive element, its
 * height differs from [minInteractiveSizePx] and [MinimumInteractiveTopAlignmentLine] includes the
 * offset of that outer content rather than only touch-target padding. In that case, return 0 to
 * avoid over-subtracting outer spacing or shrinking the layout past the child.
 */
private fun Placeable.minimumInteractiveTopSpace(minInteractiveSizePx: Int): Int {
    if (minInteractiveSizePx <= 0 || height != minInteractiveSizePx) return 0
    return this[MinimumInteractiveTopAlignmentLine].let {
        if (it == AlignmentLine.Unspecified) 0 else it.coerceIn(0, (height + 1) / 2)
    }
}

/**
 * Returns the Y coordinate of this placeable's visual bottom edge, excluding any space added below
 * it by [Modifier.minimumInteractiveComponentSize].
 *
 * Uses [MinimumInteractiveBottomAlignmentLine] so odd pixel differences between
 * [minInteractiveSizePx] and the child's visual height (where the extra pixel goes to the top) do
 * not over-subtract 1 px from the bottom. Falls back to symmetric spacing if a custom child only
 * provides the public [MinimumInteractiveTopAlignmentLine].
 */
private fun Placeable.minimumInteractiveVisualBottom(
    minInteractiveSizePx: Int,
    topSpace: Int,
): Int {
    if (minInteractiveSizePx <= 0 || height != minInteractiveSizePx) return height
    val bottom = this[MinimumInteractiveBottomAlignmentLine]
    if (bottom != AlignmentLine.Unspecified) {
        return bottom.coerceIn(topSpace, height)
    }
    return (height - topSpace).coerceAtLeast(topSpace)
}

internal val DialogMinWidth
    get() = 280.dp
internal val DialogMaxWidth
    get() = 560.dp

private val ButtonsMainAxisSpacing
    get() = 8.dp
private val ButtonsCrossAxisSpacing
    get() = 8.dp

private val IconPadding = PaddingValues(bottom = 16.dp)
private val TitlePadding = PaddingValues(bottom = 16.dp)
