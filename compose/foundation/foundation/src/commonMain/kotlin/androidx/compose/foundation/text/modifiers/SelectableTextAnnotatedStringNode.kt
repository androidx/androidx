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

package androidx.compose.foundation.text.modifiers

import androidx.compose.foundation.internal.requirePreconditionNotNull
import androidx.compose.foundation.text.DefaultMinLines
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.PinnableContainer
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.UnplacedAwareModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateMeasurement
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextStyleScope
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints

/**
 * Node for any text that is in a selection container.
 *
 * This adds [GlobalPositionAwareModifierNode].
 */
internal class SelectableTextAnnotatedStringNode
private constructor(
    text: AnnotatedString,
    style: TextStyle?,
    styleProvider: (TextStyleScope.() -> Unit)?,
    fontFamilyResolver: FontFamily.Resolver,
    defaultLocaleList: LocaleList,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = DefaultMinLines,
    placeholders: List<AnnotatedString.Range<Placeholder>>? = null,
    onPlaceholderLayout: ((List<Rect?>) -> Unit)? = null,
    private var selectionController: SelectionController? = null,
    overrideColor: ColorProducer? = null,
    autoSize: TextAutoSize? = null,
    private var onShowTranslation: ((TextAnnotatedStringNode.TextSubstitutionValue) -> Unit)? =
        null,
) :
    DelegatingNode(),
    LayoutModifierNode,
    DrawModifierNode,
    GlobalPositionAwareModifierNode,
    CompositionLocalConsumerModifierNode,
    ObserverModifierNode,
    LayoutAwareModifierNode,
    UnplacedAwareModifierNode {

    constructor(
        text: AnnotatedString,
        style: TextStyle,
        fontFamilyResolver: FontFamily.Resolver,
        defaultLocaleList: LocaleList,
        onTextLayout: ((TextLayoutResult) -> Unit)? = null,
        overflow: TextOverflow = TextOverflow.Clip,
        softWrap: Boolean = true,
        maxLines: Int = Int.MAX_VALUE,
        minLines: Int = DefaultMinLines,
        placeholders: List<AnnotatedString.Range<Placeholder>>? = null,
        onPlaceholderLayout: ((List<Rect?>) -> Unit)? = null,
        selectionController: SelectionController? = null,
        overrideColor: ColorProducer? = null,
        autoSize: TextAutoSize? = null,
        onShowTranslation: ((TextAnnotatedStringNode.TextSubstitutionValue) -> Unit)? = null,
    ) : this(
        text = text,
        style = style,
        styleProvider = null,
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
        overrideColor = overrideColor,
        autoSize = autoSize,
        onShowTranslation = onShowTranslation,
    )

    constructor(
        text: AnnotatedString,
        styleProvider: (TextStyleScope.() -> Unit)?,
        fontFamilyResolver: FontFamily.Resolver,
        defaultLocaleList: LocaleList,
        onTextLayout: ((TextLayoutResult) -> Unit)? = null,
        overflow: TextOverflow = TextOverflow.Clip,
        softWrap: Boolean = true,
        maxLines: Int = Int.MAX_VALUE,
        minLines: Int = DefaultMinLines,
        placeholders: List<AnnotatedString.Range<Placeholder>>? = null,
        onPlaceholderLayout: ((List<Rect?>) -> Unit)? = null,
        selectionController: SelectionController? = null,
        autoSize: TextAutoSize? = null,
        onShowTranslation: ((TextAnnotatedStringNode.TextSubstitutionValue) -> Unit)? = null,
    ) : this(
        text = text,
        style = null,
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
        overrideColor = null,
        autoSize = autoSize,
        onShowTranslation = onShowTranslation,
    )

    override val shouldAutoInvalidate: Boolean
        get() = false

    private val textAnnotatedStringNode =
        delegate(
            if (style != null) {
                TextAnnotatedStringNode(
                    text = text,
                    style = style,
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
                    overrideColor = overrideColor,
                    autoSize = autoSize,
                    onShowTranslation = onShowTranslation,
                )
            } else {
                TextAnnotatedStringNode(
                    text = text,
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
                    autoSize = autoSize,
                    onShowTranslation = onShowTranslation,
                )
            }
        )

    init {
        requirePreconditionNotNull(selectionController) {
            "Do not use SelectionCapableStaticTextModifier unless selectionController != null"
        }
    }

    private var isPlaced = false

    override fun onPlaced(coordinates: LayoutCoordinates) {
        if (isPlaced) return
        isPlaced = true
        selectionController?.onPlaced()
    }

    override fun onUnplaced() {
        if (!isPlaced) return
        isPlaced = false
        selectionController?.onUnplaced()
    }

    override fun onAttach() {
        selectionController?.updatePinnableContainer(retrievePinnableContainer())
    }

    override fun onDetach() {
        selectionController?.updatePinnableContainer(null)
    }

    override fun onObservedReadsChanged() {
        selectionController?.updatePinnableContainer(retrievePinnableContainer())
    }

    private fun retrievePinnableContainer(): PinnableContainer? {
        var container: PinnableContainer? = null
        observeReads { container = currentValueOf(LocalPinnableContainer) }
        return container
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        selectionController?.updateLayoutCoordinates(coordinates)
    }

    override fun ContentDrawScope.draw() = textAnnotatedStringNode.drawNonExtension(this)

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult = textAnnotatedStringNode.measureNonExtension(this, measurable, constraints)

    override fun IntrinsicMeasureScope.minIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int,
    ): Int = textAnnotatedStringNode.minIntrinsicWidthNonExtension(this, measurable, height)

    override fun IntrinsicMeasureScope.minIntrinsicHeight(
        measurable: IntrinsicMeasurable,
        width: Int,
    ): Int = textAnnotatedStringNode.minIntrinsicHeightNonExtension(this, measurable, width)

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int,
    ): Int = textAnnotatedStringNode.maxIntrinsicWidthNonExtension(this, measurable, height)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(
        measurable: IntrinsicMeasurable,
        width: Int,
    ): Int = textAnnotatedStringNode.maxIntrinsicHeightNonExtension(this, measurable, width)

    fun update(
        text: AnnotatedString,
        style: TextStyle,
        placeholders: List<AnnotatedString.Range<Placeholder>>?,
        minLines: Int,
        maxLines: Int,
        softWrap: Boolean,
        fontFamilyResolver: FontFamily.Resolver,
        defaultLocaleList: LocaleList,
        overflow: TextOverflow,
        onTextLayout: ((TextLayoutResult) -> Unit)?,
        onPlaceholderLayout: ((List<Rect?>) -> Unit)?,
        selectionController: SelectionController?,
        color: ColorProducer?,
        autoSize: TextAutoSize?,
    ) {
        textAnnotatedStringNode.doInvalidations(
            drawChanged = textAnnotatedStringNode.updateDraw(color, style, text),
            textChanged = textAnnotatedStringNode.updateText(text = text),
            layoutChanged =
                textAnnotatedStringNode.updateLayoutRelatedArgs(
                    style = style,
                    placeholders = placeholders,
                    minLines = minLines,
                    maxLines = maxLines,
                    softWrap = softWrap,
                    fontFamilyResolver = fontFamilyResolver,
                    defaultLocaleList = defaultLocaleList,
                    overflow = overflow,
                    autoSize = autoSize,
                ),
            callbacksChanged =
                textAnnotatedStringNode.updateCallbacks(
                    onTextLayout = onTextLayout,
                    onPlaceholderLayout = onPlaceholderLayout,
                    selectionController = selectionController,
                    onShowTranslation = onShowTranslation,
                ),
            styleChanged = false,
        )
        if (isPlaced && (selectionController != this.selectionController)) {
            this.selectionController?.onUnplaced()
            selectionController?.onPlaced()
        }
        if (isAttached) {
            selectionController?.updatePinnableContainer(retrievePinnableContainer())
        }

        this.selectionController = selectionController

        // we always relayout when we're selectable
        invalidateMeasurement()
    }

    fun update(
        text: AnnotatedString,
        styleProvider: (TextStyleScope.() -> Unit)?,
        placeholders: List<AnnotatedString.Range<Placeholder>>?,
        minLines: Int,
        maxLines: Int,
        softWrap: Boolean,
        fontFamilyResolver: FontFamily.Resolver,
        defaultLocaleList: LocaleList,
        overflow: TextOverflow,
        onTextLayout: ((TextLayoutResult) -> Unit)?,
        onPlaceholderLayout: ((List<Rect?>) -> Unit)?,
        selectionController: SelectionController?,
        color: ColorProducer?,
        autoSize: TextAutoSize?,
    ) {
        val styleChanged = textAnnotatedStringNode.updateStyle(styleProvider)
        val drawChanged = textAnnotatedStringNode.updateDraw(color, text)
        val layoutChanged =
            textAnnotatedStringNode.updateLayoutRelatedArgs(
                placeholders = placeholders,
                minLines = minLines,
                maxLines = maxLines,
                softWrap = softWrap,
                fontFamilyResolver = fontFamilyResolver,
                defaultLocaleList = defaultLocaleList,
                overflow = overflow,
                autoSize = autoSize,
            )
        textAnnotatedStringNode.doInvalidations(
            drawChanged = drawChanged,
            textChanged = textAnnotatedStringNode.updateText(text = text),
            layoutChanged = layoutChanged,
            callbacksChanged =
                textAnnotatedStringNode.updateCallbacks(
                    onTextLayout = onTextLayout,
                    onPlaceholderLayout = onPlaceholderLayout,
                    selectionController = selectionController,
                    onShowTranslation = onShowTranslation,
                ),
            styleChanged = styleChanged,
        )
        if (isPlaced && (selectionController != this.selectionController)) {
            this.selectionController?.onUnplaced()
            selectionController?.onPlaced()
        }
        if (isAttached) {
            selectionController?.updatePinnableContainer(retrievePinnableContainer())
        }

        this.selectionController = selectionController

        // we always relayout when we're selectable
        invalidateMeasurement()
    }
}
