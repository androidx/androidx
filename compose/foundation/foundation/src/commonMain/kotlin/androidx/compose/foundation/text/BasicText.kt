/*
 * Copyright 2020 The Android Open Source Project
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

package androidx.compose.foundation.text

import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.modifiers.SelectableTextAnnotatedStringElement
import androidx.compose.foundation.text.modifiers.SelectionController
import androidx.compose.foundation.text.modifiers.TextAnnotatedStringElement
import androidx.compose.foundation.text.modifiers.TextAnnotatedStringNode
import androidx.compose.foundation.text.modifiers.TextStringSimpleElement
import androidx.compose.foundation.text.modifiers.hasLinks
import androidx.compose.foundation.text.selection.LocalSelectionRegistrar
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.SelectionRegistrar
import androidx.compose.foundation.text.selection.hasSelection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.node.Ref
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLocaleList
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextStyleScope
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Constraints.Companion.fitPrioritizingWidth
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.util.fastFilter
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastMapIndexed
import androidx.compose.ui.util.fastMapIndexedNotNull
import androidx.compose.ui.util.fastRoundToInt
import kotlin.math.floor

/**
 * Displays text with semantics and accessibility information.
 *
 * For theme integration, use Material [androidx.compose.material3.Text].
 *
 * @param text text to display
 * @param modifier for this layout
 * @param style configuration
 * @param onTextLayout callback run when a new text layout is calculated. The [TextLayoutResult]
 *   parameter contains paragraph information, size, baselines, and other details. Use this callback
 *   to add decoration or functionality, such as drawing selection
 * @param overflow handling visual overflow
 * @param softWrap whether to wrap text at soft line breaks. When true, wraps text to the next line
 *   when it exceeds layout bounds. When false, positions text as if there was unlimited horizontal
 *   space, which may cause it to clip or overflow according to [overflow]
 * @param maxLines maximum number of visible lines. If the text exceeds this value, it is truncated
 *   according to [overflow] and [softWrap]. Requires 1 <= [minLines] <= [maxLines]
 * @param minLines minimum number of visible lines. Requires 1 <= [minLines] <= [maxLines]
 * @param color to override style color
 * @param autoSize configuration for automatic font size adjustment to fit available space. Warning:
 *   Auto-sizing runs multiple layout passes and may affect performance. Takes precedence over sizes
 *   defined in [style]
 * @sample androidx.compose.foundation.samples.TextAutoSizeBasicTextSample
 */
@Composable
public fun BasicText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = TextStyle.Default,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    color: ColorProducer? = null,
    autoSize: TextAutoSize? = null,
) {
    validateMinMaxLines(minLines = minLines, maxLines = maxLines)
    val selectionRegistrar = LocalSelectionRegistrar.current
    val selectionController =
        if (selectionRegistrar != null) {
            val backgroundSelectionColor = LocalTextSelectionColors.current.backgroundColor
            val selectableId =
                rememberSaveable(selectionRegistrar, saver = selectionIdSaver(selectionRegistrar)) {
                    selectionRegistrar.nextSelectableId()
                }
            remember(selectableId, selectionRegistrar, backgroundSelectionColor) {
                SelectionController(
                    selectableId = selectableId,
                    selectionRegistrar = selectionRegistrar,
                    backgroundSelectionColor = backgroundSelectionColor,
                )
            }
        } else {
            null
        }

    val fontFamilyResolver = LocalFontFamilyResolver.current
    val localeList = LocalLocaleList.current

    BackgroundTextMeasurement(
        text = text,
        style = style,
        fontFamilyResolver = fontFamilyResolver,
        defaultLocaleList = localeList,
        softWrap = softWrap,
    )

    val finalModifier =
        if (selectionController != null || onTextLayout != null || autoSize != null) {
            modifier.textModifier(
                AnnotatedString(text = text),
                style = style,
                onTextLayout = onTextLayout,
                overflow = overflow,
                softWrap = softWrap,
                maxLines = maxLines,
                minLines = minLines,
                fontFamilyResolver = fontFamilyResolver,
                defaultLocaleList = localeList,
                placeholders = null,
                onPlaceholderLayout = null,
                selectionController = selectionController,
                color = color,
                onShowTranslation = null,
                autoSize = autoSize,
            )
        } else {
            modifier then
                TextStringSimpleElement(
                    text = text,
                    style = style,
                    fontFamilyResolver = fontFamilyResolver,
                    defaultLocaleList = localeList,
                    overflow = overflow,
                    softWrap = softWrap,
                    maxLines = maxLines,
                    minLines = minLines,
                    color = color,
                )
        }
    Layout(finalModifier, EmptyMeasurePolicy)
}

/**
 * Displays text with semantics and accessibility information.
 *
 * For theme integration, use Material [androidx.compose.material3.Text].
 *
 * @param text text to display
 * @param modifier for this layout
 * @param style configuration
 * @param onTextLayout callback run when a new text layout is calculated. The [TextLayoutResult]
 *   parameter contains paragraph information, size, baselines, and other details. Use this callback
 *   to add decoration or functionality, such as drawing selection
 * @param overflow handling visual overflow
 * @param softWrap whether to wrap text at soft line breaks. When true, wraps text to the next line
 *   when it exceeds layout bounds. When false, positions text as if there was unlimited horizontal
 *   space, which may cause it to clip or overflow according to [overflow]
 * @param maxLines maximum number of visible lines. If the text exceeds this value, it is truncated
 *   according to [overflow] and [softWrap]. Requires 1 <= [minLines] <= [maxLines]
 * @param minLines minimum number of visible lines. Requires 1 <= [minLines] <= [maxLines]
 * @param inlineContent map storing [InlineTextContent] composables that replace specified ranges of
 *   text, embedding them in the layout
 * @param color to override style color
 * @param autoSize configuration for automatic font size adjustment to fit available space. Warning:
 *   Auto-sizing runs multiple layout passes and may affect performance. Takes precedence over sizes
 *   defined in [style]
 * @sample androidx.compose.foundation.samples.TextAutoSizeBasicTextSample
 */
@Composable
public fun BasicText(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    style: TextStyle = TextStyle.Default,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
    color: ColorProducer? = null,
    autoSize: TextAutoSize? = null,
) {
    validateMinMaxLines(minLines = minLines, maxLines = maxLines)
    val selectionRegistrar = LocalSelectionRegistrar.current
    val selectionController =
        if (selectionRegistrar != null) {
            val backgroundSelectionColor = LocalTextSelectionColors.current.backgroundColor
            val selectableId =
                rememberSaveable(selectionRegistrar, saver = selectionIdSaver(selectionRegistrar)) {
                    selectionRegistrar.nextSelectableId()
                }
            remember(selectableId, selectionRegistrar, backgroundSelectionColor) {
                SelectionController(
                    selectableId = selectableId,
                    selectionRegistrar = selectionRegistrar,
                    backgroundSelectionColor = backgroundSelectionColor,
                )
            }
        } else {
            null
        }
    val hasInlineContent = text.hasInlineContent(inlineContent)
    val hasLinks = text.hasLinks()

    val fontFamilyResolver = LocalFontFamilyResolver.current
    val localeList = LocalLocaleList.current

    if (!hasInlineContent && !hasLinks) {
        BackgroundTextMeasurement(
            text = text,
            style = style,
            fontFamilyResolver = fontFamilyResolver,
            defaultLocaleList = localeList,
            placeholders = null,
            softWrap = softWrap,
        )

        // this is the same as text: String, use all the early exits
        Layout(
            modifier =
                modifier.textModifier(
                    text = text,
                    style = style,
                    onTextLayout = onTextLayout,
                    overflow = overflow,
                    softWrap = softWrap,
                    maxLines = maxLines,
                    minLines = minLines,
                    fontFamilyResolver = fontFamilyResolver,
                    defaultLocaleList = localeList,
                    placeholders = null,
                    onPlaceholderLayout = null,
                    selectionController = selectionController,
                    color = color,
                    onShowTranslation = null,
                    autoSize = autoSize,
                ),
            EmptyMeasurePolicy,
        )
    } else {
        // takes into account text substitution (for translation) that is happening inside the
        // TextAnnotatedStringNode
        var displayedText by remember(text) { mutableStateOf(text) }

        LayoutWithLinksAndInlineContent(
            modifier = modifier,
            text = displayedText,
            onTextLayout = onTextLayout,
            hasInlineContent = hasInlineContent,
            inlineContent = inlineContent,
            style = style,
            overflow = overflow,
            softWrap = softWrap,
            maxLines = maxLines,
            minLines = minLines,
            fontFamilyResolver = fontFamilyResolver,
            defaultLocaleList = localeList,
            selectionController = selectionController,
            color = color,
            onShowTranslation = { substitutionValue ->
                displayedText =
                    if (substitutionValue.isShowingSubstitution) {
                        substitutionValue.substitution
                    } else {
                        substitutionValue.original
                    }
            },
            autoSize = autoSize,
        )
    }
}

/**
 * Displays text with style resolved dynamically from a lambda.
 *
 * For theme integration, use Material [androidx.compose.material3.Text].
 *
 * Use this overload when style depends on state and changes frequently. Using a lambda prevents
 * full recomposition when the style changes, deferring evaluation to the layout phase:
 * - State reads within [styleProvider] are observed during measurement and trigger a measure pass
 *   when invalidated, skipping recomposition.
 * - Changes to layout-affecting attributes recalculate text layout and invalidate drawing, whereas
 *   changes to draw-only attributes reuse the cached text layout and invalidate drawing.
 *
 * @param text text to display
 * @param styleProvider lambda with [TextStyleScope] receiver configuring text attributes
 * @param modifier for this layout
 * @param onTextLayout callback run when a new text layout is calculated. The [TextLayoutResult]
 *   parameter contains paragraph information, size, baselines, and other details. Use this callback
 *   to add decoration or functionality, such as drawing selection. Note that when using this
 *   overload, [TextLayoutResult.layoutInput]'s [TextStyle] is not guaranteed to contain the real
 *   draw attributes configured in [styleProvider]
 * @param overflow handling visual overflow
 * @param softWrap whether to wrap text at soft line breaks. When true, wraps text to the next line
 *   when it exceeds layout bounds. When false, positions text as if there was unlimited horizontal
 *   space, which may cause it to clip or overflow according to [overflow]
 * @param maxLines maximum number of visible lines. If the text exceeds this value, it is truncated
 *   according to [overflow] and [softWrap]. Requires 1 <= [minLines] <= [maxLines]
 * @param minLines minimum number of visible lines. Requires 1 <= [minLines] <= [maxLines]
 * @param autoSize configuration for automatic font size adjustment to fit available space. Warning:
 *   Auto-sizing runs multiple layout passes and may affect performance. Takes precedence over sizes
 *   defined in [styleProvider]
 */
@Composable
internal fun BasicText(
    text: String,
    styleProvider: TextStyleScope.() -> Unit,
    modifier: Modifier = Modifier,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    autoSize: TextAutoSize? = null,
) {
    validateMinMaxLines(minLines = minLines, maxLines = maxLines)
    val selectionRegistrar = LocalSelectionRegistrar.current
    val selectionController =
        if (selectionRegistrar != null) {
            val backgroundSelectionColor = LocalTextSelectionColors.current.backgroundColor
            val selectableId =
                rememberSaveable(selectionRegistrar, saver = selectionIdSaver(selectionRegistrar)) {
                    selectionRegistrar.nextSelectableId()
                }
            remember(selectableId, selectionRegistrar, backgroundSelectionColor) {
                SelectionController(
                    selectableId = selectableId,
                    selectionRegistrar = selectionRegistrar,
                    backgroundSelectionColor = backgroundSelectionColor,
                )
            }
        } else {
            null
        }

    val fontFamilyResolver = LocalFontFamilyResolver.current
    val localeList = LocalLocaleList.current

    val finalModifier =
        if (selectionController != null || onTextLayout != null || autoSize != null) {
            modifier.textModifier(
                AnnotatedString(text = text),
                styleProvider = styleProvider,
                onTextLayout = onTextLayout,
                overflow = overflow,
                softWrap = softWrap,
                maxLines = maxLines,
                minLines = minLines,
                fontFamilyResolver = fontFamilyResolver,
                defaultLocaleList = localeList,
                placeholders = null,
                onPlaceholderLayout = null,
                selectionController = selectionController,
                onShowTranslation = null,
                autoSize = autoSize,
            )
        } else {
            modifier then
                TextStringSimpleElement(
                    text = text,
                    styleProvider = styleProvider,
                    fontFamilyResolver = fontFamilyResolver,
                    defaultLocaleList = localeList,
                    overflow = overflow,
                    softWrap = softWrap,
                    maxLines = maxLines,
                    minLines = minLines,
                )
        }
    Layout(finalModifier, EmptyMeasurePolicy)
}

/**
 * Displays text with style resolved dynamically from a lambda.
 *
 * For theme integration, use Material [androidx.compose.material3.Text].
 *
 * Use this overload when style depends on state and changes frequently. Using a lambda prevents
 * full recomposition when the style changes, deferring evaluation to the layout phase:
 * - State reads within [styleProvider] are observed during measurement and trigger a measure pass
 *   when invalidated, skipping recomposition.
 * - Changes to layout-affecting attributes recalculate text layout and invalidate drawing, whereas
 *   changes to draw-only attributes reuse the cached text layout and invalidate drawing.
 *
 * @param text text to display
 * @param styleProvider lambda with [TextStyleScope] receiver configuring text attributes
 * @param modifier for this layout
 * @param onTextLayout callback run when a new text layout is calculated. The [TextLayoutResult]
 *   parameter contains paragraph information, size, baselines, and other details. Use this callback
 *   to add decoration or functionality, such as drawing selection. Note that when using this
 *   overload, [TextLayoutResult.layoutInput]'s [TextStyle] is not guaranteed to contain the real
 *   draw attributes configured in [styleProvider]
 * @param overflow handling visual overflow
 * @param softWrap whether to wrap text at soft line breaks. When true, wraps text to the next line
 *   when it exceeds layout bounds. When false, positions text as if there was unlimited horizontal
 *   space, which may cause it to clip or overflow according to [overflow]
 * @param maxLines maximum number of visible lines. If the text exceeds this value, it is truncated
 *   according to [overflow] and [softWrap]. Requires 1 <= [minLines] <= [maxLines]
 * @param minLines minimum number of visible lines. Requires 1 <= [minLines] <= [maxLines]
 * @param inlineContent map storing [InlineTextContent] composables that replace specified ranges of
 *   text, embedding them in the layout
 * @param autoSize configuration for automatic font size adjustment to fit available space. Warning:
 *   Auto-sizing runs multiple layout passes and may affect performance. Takes precedence over sizes
 *   defined in [styleProvider]
 */
@Composable
internal fun BasicText(
    text: AnnotatedString,
    styleProvider: TextStyleScope.() -> Unit,
    modifier: Modifier = Modifier,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
    autoSize: TextAutoSize? = null,
) {
    validateMinMaxLines(minLines = minLines, maxLines = maxLines)
    val selectionRegistrar = LocalSelectionRegistrar.current
    val selectionController =
        if (selectionRegistrar != null) {
            val backgroundSelectionColor = LocalTextSelectionColors.current.backgroundColor
            val selectableId =
                rememberSaveable(selectionRegistrar, saver = selectionIdSaver(selectionRegistrar)) {
                    selectionRegistrar.nextSelectableId()
                }
            remember(selectableId, selectionRegistrar, backgroundSelectionColor) {
                SelectionController(
                    selectableId = selectableId,
                    selectionRegistrar = selectionRegistrar,
                    backgroundSelectionColor = backgroundSelectionColor,
                )
            }
        } else {
            null
        }
    val hasInlineContent = text.hasInlineContent(inlineContent)
    val hasLinks = text.hasLinks()

    val fontFamilyResolver = LocalFontFamilyResolver.current
    val localeList = LocalLocaleList.current

    if (!hasInlineContent && !hasLinks) {
        // this is the same as text: String, use all the early exits
        Layout(
            modifier =
                modifier.textModifier(
                    text = text,
                    styleProvider = styleProvider,
                    onTextLayout = onTextLayout,
                    overflow = overflow,
                    softWrap = softWrap,
                    maxLines = maxLines,
                    minLines = minLines,
                    fontFamilyResolver = fontFamilyResolver,
                    defaultLocaleList = localeList,
                    placeholders = null,
                    onPlaceholderLayout = null,
                    selectionController = selectionController,
                    onShowTranslation = null,
                    autoSize = autoSize,
                ),
            EmptyMeasurePolicy,
        )
    } else {
        // takes into account text substitution (for translation) that is happening inside the
        // TextAnnotatedStringNode
        var displayedText by remember(text) { mutableStateOf(text) }

        LayoutWithLinksAndInlineContent(
            modifier = modifier,
            text = displayedText,
            onTextLayout = onTextLayout,
            hasInlineContent = hasInlineContent,
            inlineContent = inlineContent,
            styleProvider = styleProvider,
            overflow = overflow,
            softWrap = softWrap,
            maxLines = maxLines,
            minLines = minLines,
            fontFamilyResolver = fontFamilyResolver,
            defaultLocaleList = localeList,
            selectionController = selectionController,
            onShowTranslation = { substitutionValue ->
                displayedText =
                    if (substitutionValue.isShowingSubstitution) {
                        substitutionValue.substitution
                    } else {
                        substitutionValue.original
                    }
            },
            autoSize = autoSize,
        )
    }
}

/**
 * Basic element that displays text and provides semantics / accessibility information. Typically
 * you will instead want to use [androidx.compose.material.Text], which is a higher level Text
 * element that contains semantics and consumes style information from a theme.
 *
 * @param text The text to be displayed.
 * @param modifier [Modifier] to apply to this layout node.
 * @param style Style configuration for the text such as color, font, line height etc.
 * @param onTextLayout Callback that is executed when a new text layout is calculated. A
 *   [TextLayoutResult] object that callback provides contains paragraph information, size of the
 *   text, baselines and other details. The callback can be used to add additional decoration or
 *   functionality to the text. For example, to draw selection around the text.
 * @param overflow How visual overflow should be handled.
 * @param softWrap Whether to wrap text at soft line breaks. When true, wraps text to the next line
 *   when it exceeds layout bounds. When false, positions text as if there was unlimited horizontal
 *   space, which may cause it to clip or overflow according to [overflow].
 * @param maxLines An optional maximum number of lines for the text to span, wrapping if necessary.
 *   If the text exceeds the given number of lines, it will be truncated according to [overflow] and
 *   [softWrap]. It is required that 1 <= [minLines] <= [maxLines].
 * @param minLines The minimum height in terms of minimum number of visible lines. It is required
 *   that 1 <= [minLines] <= [maxLines].
 * @param color Overrides the text color provided in [style]
 */
@Deprecated("Maintained for binary compatibility", level = DeprecationLevel.HIDDEN)
@Composable
public fun BasicText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = TextStyle.Default,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    color: ColorProducer? = null,
) {
    BasicText(text, modifier, style, onTextLayout, overflow, softWrap, maxLines, minLines, color)
}

/**
 * Basic element that displays text and provides semantics / accessibility information. Typically
 * you will instead want to use [androidx.compose.material.Text], which is a higher level Text
 * element that contains semantics and consumes style information from a theme.
 *
 * @param text The text to be displayed.
 * @param modifier [Modifier] to apply to this layout node.
 * @param style Style configuration for the text such as color, font, line height etc.
 * @param onTextLayout Callback that is executed when a new text layout is calculated. A
 *   [TextLayoutResult] object that callback provides contains paragraph information, size of the
 *   text, baselines and other details. The callback can be used to add additional decoration or
 *   functionality to the text. For example, to draw selection around the text.
 * @param overflow How visual overflow should be handled.
 * @param softWrap Whether to wrap text at soft line breaks. When true, wraps text to the next line
 *   when it exceeds layout bounds. When false, positions text as if there was unlimited horizontal
 *   space, which may cause it to clip or overflow according to [overflow].
 * @param maxLines An optional maximum number of lines for the text to span, wrapping if necessary.
 *   If the text exceeds the given number of lines, it will be truncated according to [overflow] and
 *   [softWrap]. It is required that 1 <= [minLines] <= [maxLines].
 * @param minLines The minimum height in terms of minimum number of visible lines. It is required
 *   that 1 <= [minLines] <= [maxLines].
 * @param inlineContent A map store composables that replaces certain ranges of the text. It's used
 *   to insert composables into text layout. Check [InlineTextContent] for more information.
 * @param color Overrides the text color provided in [style]
 */
@Deprecated("Maintained for binary compatibility", level = DeprecationLevel.HIDDEN)
@Composable
public fun BasicText(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    style: TextStyle = TextStyle.Default,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
    color: ColorProducer? = null,
) {
    BasicText(
        text,
        modifier,
        style,
        onTextLayout,
        overflow,
        softWrap,
        maxLines,
        minLines,
        inlineContent,
        color,
    )
}

@Deprecated("Maintained for binary compatibility", level = DeprecationLevel.HIDDEN)
@Composable
public fun BasicText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = TextStyle.Default,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = style,
        onTextLayout = onTextLayout,
        overflow = overflow,
        softWrap = softWrap,
        minLines = 1,
        maxLines = maxLines,
    )
}

@Deprecated("Maintained for binary compatibility", level = DeprecationLevel.HIDDEN)
@Composable
public fun BasicText(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    style: TextStyle = TextStyle.Default,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = style,
        onTextLayout = onTextLayout,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = 1,
        inlineContent = inlineContent,
    )
}

@Deprecated("Maintained for binary compat", level = DeprecationLevel.HIDDEN)
@Composable
public fun BasicText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = TextStyle.Default,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
): Unit = BasicText(text, modifier, style, onTextLayout, overflow, softWrap, maxLines, minLines)

@Deprecated("Maintained for binary compat", level = DeprecationLevel.HIDDEN)
@Composable
public fun BasicText(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    style: TextStyle = TextStyle.Default,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
): Unit =
    BasicText(
        text = text,
        modifier = modifier,
        style = style,
        onTextLayout = onTextLayout,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
        inlineContent = inlineContent,
    )

/** A custom saver that won't save if no selection is active. */
private fun selectionIdSaver(selectionRegistrar: SelectionRegistrar?) =
    Saver<Long, Long>(
        save = { if (selectionRegistrar.hasSelection(it)) it else null },
        restore = { it },
    )

private object EmptyMeasurePolicy : MeasurePolicy {
    private val placementBlock: Placeable.PlacementScope.() -> Unit = {}

    override fun MeasureScope.measure(
        measurables: List<Measurable>,
        constraints: Constraints,
    ): MeasureResult {
        return layout(constraints.maxWidth, constraints.maxHeight, placementBlock = placementBlock)
    }
}

/** Measure policy for inline content and links */
@OptIn(ExperimentalFoundationApi::class)
internal class TextMeasurePolicy(
    private val shouldMeasureLinks: () -> Boolean,
    private val placements: () -> List<Rect?>?,
    private val hasLinks: Boolean,
) : MeasurePolicy {
    override fun MeasureScope.measure(
        measurables: List<Measurable>,
        constraints: Constraints,
    ): MeasureResult {
        val useOptimizedInlineContent =
            ComposeFoundationFlags.isTextLookaheadOptimizationEnabled ||
                ComposeFoundationFlags.isBasicTextInlineContentOptimizationEnabled
        // inline content
        val inlineContentMeasurables =
            if (!useOptimizedInlineContent || hasLinks) {
                measurables.fastFilter { it.parentData !is TextRangeLayoutParentData }
            } else {
                measurables
            }
        val currentPlacements = placements()
        val inlineContentToPlace =
            if (useOptimizedInlineContent) {
                currentPlacements?.fastMapIndexed { index, rect ->
                    // PlaceholderRect will be null if it's ellipsized. In that case, the
                    // corresponding inline children won't be placed, but in lookahead we still
                    // measure with empty constraints so LookaheadDelegate has a measureResult if
                    // approach places it.
                    if (rect != null) {
                        inlineContentMeasurables[index].measure(
                            Constraints(
                                maxWidth = floor(rect.width).toInt(),
                                maxHeight = floor(rect.height).toInt(),
                            )
                        )
                    } else {
                        if (isLookingAhead) {
                            inlineContentMeasurables[index].measure(Constraints(0, 0, 0, 0))
                        }
                        null
                    }
                }
            } else {
                null
            }
        val legacyInlineContentToPlace =
            if (!useOptimizedInlineContent) {
                currentPlacements?.fastMapIndexedNotNull { index, rect ->
                    // PlaceholderRect will be null if it's ellipsized. In that case, the
                    // corresponding inline children won't be measured or placed.
                    rect?.let {
                        Pair(
                            inlineContentMeasurables[index].measure(
                                Constraints(
                                    maxWidth = floor(it.width).toInt(),
                                    maxHeight = floor(it.height).toInt(),
                                )
                            ),
                            IntOffset(it.left.fastRoundToInt(), it.top.fastRoundToInt()),
                        )
                    }
                }
            } else {
                null
            }

        // links
        val linksToPlace =
            if (!useOptimizedInlineContent || hasLinks) {
                val linksMeasurables = measurables.fastFilter {
                    it.parentData is TextRangeLayoutParentData
                }
                measureWithTextRangeMeasureConstraints(
                    measurables = linksMeasurables,
                    shouldMeasureLinks = shouldMeasureLinks,
                )
            } else {
                null
            }

        return layout(constraints.maxWidth, constraints.maxHeight) {
            // inline content
            if (inlineContentToPlace != null) {
                val latestPlacements = placements() ?: currentPlacements
                for (index in inlineContentToPlace.indices) {
                    val placeable = inlineContentToPlace[index] ?: continue
                    val targetRect = latestPlacements?.getOrNull(index) ?: continue
                    placeable.place(
                        targetRect.left.fastRoundToInt(),
                        targetRect.top.fastRoundToInt(),
                    )
                }
            } else {
                legacyInlineContentToPlace?.fastForEach { (placeable, position) ->
                    placeable.place(position)
                }
            }
            // links
            linksToPlace?.fastForEach { (placeable, measureResult) ->
                placeable.place(measureResult?.invoke() ?: IntOffset.Zero)
            }
        }
    }
}

/** Measure policy for links only */
private class LinksTextMeasurePolicy(private val shouldMeasureLinks: () -> Boolean) :
    MeasurePolicy {
    override fun MeasureScope.measure(
        measurables: List<Measurable>,
        constraints: Constraints,
    ): MeasureResult {
        return layout(constraints.maxWidth, constraints.maxHeight) {
            val linksToPlace =
                measureWithTextRangeMeasureConstraints(
                    measurables = measurables,
                    shouldMeasureLinks = shouldMeasureLinks,
                )
            linksToPlace?.fastForEach { (placeable, measureResult) ->
                placeable.place(measureResult?.invoke() ?: IntOffset.Zero)
            }
        }
    }
}

private fun measureWithTextRangeMeasureConstraints(
    measurables: List<Measurable>,
    shouldMeasureLinks: () -> Boolean,
): List<Pair<Placeable, (() -> IntOffset)?>>? {
    return if (shouldMeasureLinks()) {
        val textRangeLayoutMeasureScope = TextRangeLayoutMeasureScope()
        measurables.fastMapIndexedNotNull { _, measurable ->
            val rangeMeasurePolicy =
                (measurable.parentData as TextRangeLayoutParentData).measurePolicy
            val rangeMeasureResult =
                with(rangeMeasurePolicy) { textRangeLayoutMeasureScope.measure() }
            val placeable =
                measurable.measure(
                    fitPrioritizingWidth(
                        minWidth = rangeMeasureResult.width,
                        maxWidth = rangeMeasureResult.width,
                        minHeight = rangeMeasureResult.height,
                        maxHeight = rangeMeasureResult.height,
                    )
                )
            Pair(placeable, rangeMeasureResult.place)
        }
    } else {
        null
    }
}

private fun Modifier.textModifier(
    text: AnnotatedString,
    style: TextStyle? = null,
    styleProvider: (TextStyleScope.() -> Unit)? = null,
    onTextLayout: ((TextLayoutResult) -> Unit)?,
    overflow: TextOverflow,
    softWrap: Boolean,
    maxLines: Int,
    minLines: Int,
    fontFamilyResolver: FontFamily.Resolver,
    defaultLocaleList: LocaleList,
    placeholders: List<AnnotatedString.Range<Placeholder>>?,
    onPlaceholderLayout: ((List<Rect?>) -> Unit)?,
    selectionController: SelectionController?,
    color: ColorProducer? = null,
    onShowTranslation: ((TextAnnotatedStringNode.TextSubstitutionValue) -> Unit)?,
    autoSize: TextAutoSize?,
): Modifier {
    if (selectionController == null) {
        val staticTextModifier =
            TextAnnotatedStringElement(
                text = text,
                style = style,
                styleProvider = styleProvider,
                fontFamilyResolver = fontFamilyResolver,
                defaultLocaleList = defaultLocaleList,
                onTextLayout = onTextLayout,
                overflow = overflow,
                softWrap = softWrap,
                maxLines = maxLines,
                minLines = minLines,
                placeholders = placeholders,
                onPlaceholderLayout = onPlaceholderLayout,
                selectionController = null,
                color = color,
                autoSize = autoSize,
                onShowTranslation = onShowTranslation,
            )
        return this then Modifier /* selection position */ then staticTextModifier
    } else {
        val selectableTextModifier =
            SelectableTextAnnotatedStringElement(
                text = text,
                style = style,
                styleProvider = styleProvider,
                fontFamilyResolver = fontFamilyResolver,
                defaultLocaleList = defaultLocaleList,
                onTextLayout = onTextLayout,
                overflow = overflow,
                softWrap = softWrap,
                maxLines = maxLines,
                minLines = minLines,
                placeholders = placeholders,
                onPlaceholderLayout = onPlaceholderLayout,
                selectionController = selectionController,
                color = color,
                autoSize = autoSize,
            )
        return this then selectionController.modifier then selectableTextModifier
    }
}

@Composable
private fun LayoutWithLinksAndInlineContent(
    modifier: Modifier,
    text: AnnotatedString,
    onTextLayout: ((TextLayoutResult) -> Unit)?,
    hasInlineContent: Boolean,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
    style: TextStyle? = null,
    styleProvider: (TextStyleScope.() -> Unit)? = null,
    overflow: TextOverflow,
    softWrap: Boolean,
    maxLines: Int,
    minLines: Int,
    fontFamilyResolver: FontFamily.Resolver,
    defaultLocaleList: LocaleList,
    selectionController: SelectionController?,
    color: ColorProducer? = null,
    onShowTranslation: ((TextAnnotatedStringNode.TextSubstitutionValue) -> Unit)?,
    autoSize: TextAutoSize?,
) {
    val textScope =
        if (text.hasLinks()) {
            remember(text) { TextLinkScope(text) }
        } else null

    // only adds additional span styles to the existing link annotations, doesn't semantically
    // change the text
    val styledText: () -> AnnotatedString =
        if (text.hasLinks()) {
            remember(text, textScope) { { textScope?.applyAnnotators() ?: text } }
        } else {
            { text }
        }

    // do the inline content allocs
    val (placeholders, inlineComposables) =
        if (hasInlineContent) {
            text.resolveInlineContent(inlineContent = inlineContent)
        } else Pair(null, null)

    @OptIn(ExperimentalFoundationApi::class)
    val useOptimizedInlineContent =
        ComposeFoundationFlags.isTextLookaheadOptimizationEnabled ||
            ComposeFoundationFlags.isBasicTextInlineContentOptimizationEnabled

    val measuredPlaceholderPositions =
        if (hasInlineContent && !useOptimizedInlineContent) {
            remember<MutableState<List<Rect?>?>> { mutableStateOf(null) }
        } else null

    val measuredPlaceholderPositionsRef =
        if (hasInlineContent && useOptimizedInlineContent) {
            remember { Ref<List<Rect?>>() }
        } else null

    val onPlaceholderLayout: ((List<Rect?>) -> Unit)? =
        if (hasInlineContent) {
            if (useOptimizedInlineContent) {
                { measuredPlaceholderPositionsRef?.value = it }
            } else {
                { measuredPlaceholderPositions?.value = it }
            }
        } else null

    if (style != null) {
        BackgroundTextMeasurement(
            text = text,
            style = style,
            fontFamilyResolver = fontFamilyResolver,
            defaultLocaleList = defaultLocaleList,
            placeholders = placeholders,
            softWrap = softWrap,
        )
    }

    Layout(
        content = {
            textScope?.LinksComposables()
            inlineComposables?.let { InlineChildren(text = text, inlineContents = it) }
        },
        modifier =
            modifier.textModifier(
                text = styledText(),
                style = style,
                styleProvider = styleProvider,
                onTextLayout = {
                    textScope?.textLayoutResult = it
                    onTextLayout?.invoke(it)
                },
                overflow = overflow,
                softWrap = softWrap,
                maxLines = maxLines,
                minLines = minLines,
                fontFamilyResolver = fontFamilyResolver,
                defaultLocaleList = defaultLocaleList,
                placeholders = placeholders,
                onPlaceholderLayout = onPlaceholderLayout,
                selectionController = selectionController,
                color = color,
                onShowTranslation = onShowTranslation,
                autoSize = autoSize,
            ),
        measurePolicy =
            if (!hasInlineContent) {
                LinksTextMeasurePolicy(
                    shouldMeasureLinks = { textScope?.let { it.shouldMeasureLinks() } ?: false }
                )
            } else {
                TextMeasurePolicy(
                    shouldMeasureLinks = { textScope?.let { it.shouldMeasureLinks() } ?: false },
                    placements =
                        if (useOptimizedInlineContent) {
                            { measuredPlaceholderPositionsRef?.value }
                        } else {
                            { measuredPlaceholderPositions?.value }
                        },
                    hasLinks = textScope != null,
                )
            },
    )
}

/**
 * This function pre-measures the text on Android platform to warm the platform text layout cache in
 * a background thread before the actual text layout begins.
 */
@Composable
@NonRestartableComposable
internal expect fun BackgroundTextMeasurement(
    text: String,
    style: TextStyle,
    fontFamilyResolver: FontFamily.Resolver,
    defaultLocaleList: LocaleList,
    softWrap: Boolean,
)

/**
 * This function pre-measures the text on Android platform to warm the platform text layout cache in
 * a background thread before the actual text layout begins.
 */
@Composable
@NonRestartableComposable
internal expect fun BackgroundTextMeasurement(
    text: AnnotatedString,
    style: TextStyle,
    fontFamilyResolver: FontFamily.Resolver,
    defaultLocaleList: LocaleList,
    placeholders: List<AnnotatedString.Range<Placeholder>>?,
    softWrap: Boolean,
)
