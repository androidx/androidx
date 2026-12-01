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

import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.DefaultMinLines
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.toTextStyle
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidateLayer
import androidx.compose.ui.node.invalidateMeasurement
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearTextSubstitution
import androidx.compose.ui.semantics.getTextLayoutResult
import androidx.compose.ui.semantics.isShowingTextSubstitution
import androidx.compose.ui.semantics.setTextSubstitution
import androidx.compose.ui.semantics.showTextSubstitution
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.textSubstitution
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.DrawAnnotationScope
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.ReusableTextStyleScope
import androidx.compose.ui.text.TextLayoutInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextStyleScope
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Constraints.Companion.fitPrioritizingWidth
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.trace
import kotlin.jvm.JvmName

/** Node that implements Text for [AnnotatedString] or [onTextLayout] parameters. */
@OptIn(ExperimentalFoundationApi::class)
internal class TextAnnotatedStringNode
private constructor(
    private var text: AnnotatedString,
    private var style: TextStyle?,
    private var styleProvider: (TextStyleScope.() -> Unit)?,
    private var fontFamilyResolver: FontFamily.Resolver,
    private var defaultLocaleList: LocaleList,
    private var onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    private var overflow: TextOverflow = TextOverflow.Clip,
    private var softWrap: Boolean = true,
    private var maxLines: Int = Int.MAX_VALUE,
    private var minLines: Int = DefaultMinLines,
    private var placeholders: List<AnnotatedString.Range<Placeholder>>? = null,
    private var onPlaceholderLayout: ((List<Rect?>) -> Unit)? = null,
    private var selectionController: SelectionController? = null,
    private var overrideColor: ColorProducer? = null,
    private var autoSize: TextAutoSize? = null,
    private var onShowTranslation: ((TextSubstitutionValue) -> Unit)? = null,
) : Modifier.Node(), LayoutModifierNode, DrawModifierNode, SemanticsModifierNode {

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
        onShowTranslation: ((TextSubstitutionValue) -> Unit)? = null,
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
        onShowTranslation: ((TextSubstitutionValue) -> Unit)? = null,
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

    private var cachesInitialized = false

    private var lookaheadConstraints: Constraints = Constraints()
    private var lookaheadState: Byte = LookaheadStateNone

    private inline val subpixelOffsetX: Float
        get() = lookaheadSubpixelOffsetX(lookaheadState)

    override fun onAttach() {
        if (lookaheadState == LookaheadStateDetached) {
            lookaheadState = LookaheadStateNone
            invalidateMeasurement()
        }
    }

    override fun onDetach() {
        if (isLookaheadActive(lookaheadState)) {
            lookaheadState = LookaheadStateDetached
        }
    }

    private var reusableStyleScope: ReusableTextStyleScope? = null
    private var evaluationStyleScope: ReusableTextStyleScope? = null
    private var lastResolvedStyle: TextStyle = TextStyle.Default

    private fun evaluateStyleProvider(): PhaseInvalidations {
        val currentStyleProvider = styleProvider ?: return PhaseInvalidations.None
        val prevScope = reusableStyleScope
        if (prevScope == null) {
            val newScope = ReusableTextStyleScope()
            reusableStyleScope = newScope
            currentStyleProvider(newScope)
            lastResolvedStyle = newScope.toTextStyle()
            return PhaseInvalidations.Layout or PhaseInvalidations.Draw
        }
        val evalScope =
            evaluationStyleScope?.also { it.reset() }
                ?: ReusableTextStyleScope().also { evaluationStyleScope = it }
        currentStyleProvider(evalScope)
        var result = PhaseInvalidations.None
        if (!evalScope.hasSameLayoutAffectingAttributes(prevScope)) {
            result = result or PhaseInvalidations.Layout
        }
        if (!evalScope.hasSameDrawAffectingAttributes(prevScope)) {
            result = result or PhaseInvalidations.Draw
        }
        if (result != PhaseInvalidations.None) {
            prevScope.copyFrom(evalScope)
            lastResolvedStyle = prevScope.toTextStyle()
        }
        return result
    }

    private fun applyLayoutStyleChange() {
        if (!cachesInitialized) return
        val newStyle = lastResolvedStyle
        layoutCache.update(
            text = text,
            style = newStyle,
            fontFamilyResolver = fontFamilyResolver,
            defaultLocaleList = defaultLocaleList,
            overflow = overflow,
            softWrap = softWrap,
            maxLines = maxLines,
            minLines = minLines,
            placeholders = placeholders,
            autoSize = autoSize,
        )
        textSubstitution?.let {
            it.layoutCache?.update(
                text = it.substitution,
                style = newStyle,
                fontFamilyResolver = fontFamilyResolver,
                defaultLocaleList = defaultLocaleList,
                overflow = overflow,
                softWrap = softWrap,
                maxLines = maxLines,
                minLines = minLines,
                placeholders = emptyList(),
                autoSize = autoSize,
            )
        }
    }

    private fun updateDynamicStyle() {
        if (style != null || styleProvider == null) return
        val hadPreviousStyle = reusableStyleScope != null || cachesInitialized
        val invalidations = evaluateStyleProvider()
        if (invalidations.layoutChanged) {
            applyLayoutStyleChange()
        }
        if (hadPreviousStyle) {
            if (invalidations.drawChanged && semanticsTextLayoutResult != null) {
                invalidateSemantics()
            }
            if (invalidations.drawChanged || invalidations.layoutChanged) {
                invalidateDraw()
            }
        }
    }

    private fun initializeCachesIfNeeded() {
        if (!isAttached) return
        if (!cachesInitialized) {
            val initialStyle = style ?: lastResolvedStyle
            val cache = _layoutCache
            if (cache != null) {
                cache.update(
                    text = text,
                    style = initialStyle,
                    fontFamilyResolver = fontFamilyResolver,
                    defaultLocaleList = defaultLocaleList,
                    overflow = overflow,
                    softWrap = softWrap,
                    maxLines = maxLines,
                    minLines = minLines,
                    placeholders = placeholders,
                    autoSize = autoSize,
                )
            } else {
                _layoutCache =
                    MultiParagraphLayoutCache(
                        text = text,
                        style = initialStyle,
                        fontFamilyResolver = fontFamilyResolver,
                        defaultLocaleList = defaultLocaleList,
                        overflow = overflow,
                        softWrap = softWrap,
                        maxLines = maxLines,
                        minLines = minLines,
                        placeholders = placeholders,
                        autoSize = autoSize,
                    )
            }
            cachesInitialized = true
        }
    }

    override val shouldAutoInvalidate: Boolean
        get() = false

    @Suppress("PrimitiveInCollection")
    private var baselineCache: MutableMap<AlignmentLine, Int>? = null

    /**
     * Reusable [DrawAnnotationScopeImpl] instance cached across draw frames to avoid allocating a
     * new scope wrapper on each draw pass when `DrawAnnotation`s are present.
     */
    private var drawAnnotationScope: DrawAnnotationScopeImpl? = null

    private var _layoutCache: MultiParagraphLayoutCache? = null
    private val layoutCache: MultiParagraphLayoutCache
        get() {
            initializeCachesIfNeeded()
            return _layoutCache!!
        }

    private fun getLayoutCache(density: Density): MultiParagraphLayoutCache {
        return getLayoutCache().also { it.density = density }
    }

    /**
     * Get the layout cache for the current state of the node without updating the density.
     *
     * If text substitution is active, this will return the layout cache for the substitution.
     * Otherwise, it will return the layout cache for the original text.
     */
    @JvmName("getLayoutCacheOrSubstitute")
    private fun getLayoutCache(): MultiParagraphLayoutCache {
        initializeCachesIfNeeded()
        textSubstitution?.let { textSubstitutionValue ->
            if (textSubstitutionValue.isShowingSubstitution) {
                textSubstitutionValue.layoutCache?.let { cache ->
                    return cache
                }
            }
        }
        return _layoutCache!!
    }

    private fun getLayoutCacheForMeasure(density: Density): MultiParagraphLayoutCache {
        updateDynamicStyle()
        return getLayoutCache(density)
    }

    fun updateStyle(styleProvider: (TextStyleScope.() -> Unit)?): Boolean {
        var changed = false
        if (this.style != null) {
            this.style = null
            changed = true
        }
        if (this.styleProvider !== styleProvider) {
            this.styleProvider = styleProvider
            changed = true
        }
        return changed
    }

    /** Element has draw parameters to update */
    fun updateDraw(
        color: ColorProducer?,
        style: TextStyle,
        text: AnnotatedString = this.text,
    ): Boolean {
        var changed = false
        if (color != this.overrideColor) {
            changed = true
        }
        overrideColor = color
        val currStyle = this.style
        changed =
            changed ||
                currStyle == null ||
                !style.hasSameDrawAffectingAttributes(currStyle) ||
                !text.hasSameDrawAffectingAnnotations(this.text)
        return changed
    }

    /** Element has draw parameters to update */
    fun updateDraw(
        color: ColorProducer?,
        text: AnnotatedString = this.text,
    ): Boolean {
        var changed = false
        if (color != this.overrideColor) {
            changed = true
        }
        overrideColor = color
        changed = changed || !text.hasSameDrawAffectingAnnotations(this.text)
        return changed
    }

    /** Element has text parameters to update */
    internal fun updateText(text: AnnotatedString): Boolean {
        val charDiff = this.text.text != text.text
        val layoutTextDiff = charDiff || !this.text.hasSameLayoutAffectingAnnotations(text)
        if (layoutTextDiff || !this.text.hasSameDrawAffectingAnnotations(text)) {
            this.text = text
        }
        if (charDiff) {
            clearSubstitution()
        }
        return layoutTextDiff
    }

    /** Element has layout parameters to update */
    fun updateLayoutRelatedArgs(
        style: TextStyle,
        placeholders: List<AnnotatedString.Range<Placeholder>>?,
        minLines: Int,
        maxLines: Int,
        softWrap: Boolean,
        fontFamilyResolver: FontFamily.Resolver,
        defaultLocaleList: LocaleList,
        overflow: TextOverflow,
        autoSize: TextAutoSize?,
    ): Boolean {
        val currStyle = this.style
        val changed =
            currStyle == null ||
                !currStyle.hasSameLayoutAffectingAttributes(style) ||
                this.styleProvider != null
        this.style = style
        this.styleProvider = null
        this.reusableStyleScope = null

        return updateLayoutRelatedArgs(
            placeholders = placeholders,
            minLines = minLines,
            maxLines = maxLines,
            softWrap = softWrap,
            fontFamilyResolver = fontFamilyResolver,
            defaultLocaleList = defaultLocaleList,
            overflow = overflow,
            autoSize = autoSize,
        ) || changed
    }

    /** Element has layout parameters to update */
    fun updateLayoutRelatedArgs(
        placeholders: List<AnnotatedString.Range<Placeholder>>?,
        minLines: Int,
        maxLines: Int,
        softWrap: Boolean,
        fontFamilyResolver: FontFamily.Resolver,
        defaultLocaleList: LocaleList,
        overflow: TextOverflow,
        autoSize: TextAutoSize?,
    ): Boolean {
        var changed = false

        if (this.placeholders != placeholders) {
            this.placeholders = placeholders
            changed = true
        }

        if (this.minLines != minLines) {
            this.minLines = minLines
            changed = true
        }

        if (this.maxLines != maxLines) {
            this.maxLines = maxLines
            changed = true
        }

        if (this.softWrap != softWrap) {
            this.softWrap = softWrap
            changed = true
        }

        if (this.fontFamilyResolver != fontFamilyResolver) {
            this.fontFamilyResolver = fontFamilyResolver
            changed = true
        }

        if (this.defaultLocaleList != defaultLocaleList) {
            this.defaultLocaleList = defaultLocaleList
            changed = true
        }

        if (this.overflow != overflow) {
            this.overflow = overflow
            changed = true
        }

        if (this.autoSize != autoSize) {
            this.autoSize = autoSize
            changed = true
        }

        return changed
    }

    /** Element has callback parameters to update */
    fun updateCallbacks(
        onTextLayout: ((TextLayoutResult) -> Unit)?,
        onPlaceholderLayout: ((List<Rect?>) -> Unit)?,
        selectionController: SelectionController?,
        onShowTranslation: ((TextSubstitutionValue) -> Unit)?,
    ): Boolean {
        var changed = false

        if (this.onTextLayout !== onTextLayout) {
            this.onTextLayout = onTextLayout
            changed = true
        }

        if (this.onPlaceholderLayout !== onPlaceholderLayout) {
            this.onPlaceholderLayout = onPlaceholderLayout
            changed = true
        }

        if (this.selectionController != selectionController) {
            this.selectionController = selectionController
            changed = true
        }

        if (this.onShowTranslation !== onShowTranslation) {
            this.onShowTranslation = onShowTranslation
            changed = true
        }
        return changed
    }

    /** Do appropriate invalidate calls based on the results of update above. */
    fun doInvalidations(
        drawChanged: Boolean,
        textChanged: Boolean,
        layoutChanged: Boolean,
        callbacksChanged: Boolean,
        styleChanged: Boolean,
    ) {
        // bring caches up to date even if the node is detached in case it is used again later
        if (cachesInitialized && (textChanged || layoutChanged || callbacksChanged)) {
            val currentStyle = style ?: lastResolvedStyle
            layoutCache.update(
                text = text,
                style = currentStyle,
                fontFamilyResolver = fontFamilyResolver,
                defaultLocaleList = defaultLocaleList,
                overflow = overflow,
                softWrap = softWrap,
                maxLines = maxLines,
                minLines = minLines,
                placeholders = placeholders,
                autoSize = autoSize,
            )
            textSubstitution?.let {
                it.layoutCache?.update(
                    text = it.substitution,
                    style = currentStyle,
                    fontFamilyResolver = fontFamilyResolver,
                    defaultLocaleList = defaultLocaleList,
                    overflow = overflow,
                    softWrap = softWrap,
                    maxLines = maxLines,
                    minLines = minLines,
                    placeholders = emptyList(),
                    autoSize = autoSize,
                )
            }
        }

        if (!isAttached) {
            // no-up for !isAttached. The node will invalidate when attaching again.
            return
        }
        if (textChanged || (drawChanged && semanticsTextLayoutResult != null)) {
            invalidateSemantics()
        }

        if (textChanged || layoutChanged || callbacksChanged || styleChanged) {
            invalidateMeasurement()
            if (textChanged || layoutChanged || callbacksChanged) {
                invalidateDraw()
            }
        }
        if (drawChanged) {
            invalidateDraw()
        }
    }

    private var semanticsTextLayoutResult: ((MutableList<TextLayoutResult>) -> Boolean)? = null

    data class TextSubstitutionValue(
        val original: AnnotatedString,
        var substitution: AnnotatedString,
        var isShowingSubstitution: Boolean = false,
        var layoutCache: MultiParagraphLayoutCache? = null,
        // TODO(b/283944749): add animation
    )

    internal var textSubstitution: TextSubstitutionValue? = null

    private fun setSubstitution(updatedText: AnnotatedString): Boolean {
        val currentTextSubstitution = textSubstitution
        val currentStyle = style ?: lastResolvedStyle
        // updatedText is currently always returned as a plain text so we ignore inline content
        // which is represented by placeholders. If translation ever supports annotations, we
        // would need to recalculate the placeholders
        if (currentTextSubstitution != null) {
            if (updatedText == currentTextSubstitution.substitution) {
                return false
            }
            currentTextSubstitution.substitution = updatedText
            currentTextSubstitution.layoutCache?.update(
                updatedText,
                currentStyle,
                fontFamilyResolver,
                defaultLocaleList,
                overflow,
                softWrap,
                maxLines,
                minLines,
                placeholders = emptyList(),
                autoSize,
            ) ?: return false
        } else {
            val newTextSubstitution = TextSubstitutionValue(text, updatedText)
            val substitutionLayoutCache =
                MultiParagraphLayoutCache(
                    updatedText,
                    currentStyle,
                    fontFamilyResolver,
                    defaultLocaleList,
                    overflow,
                    softWrap,
                    maxLines,
                    minLines,
                    placeholders = emptyList(),
                    autoSize,
                )
            substitutionLayoutCache.density = layoutCache.density
            newTextSubstitution.layoutCache = substitutionLayoutCache
            textSubstitution = newTextSubstitution
        }
        return true
    }

    /** Call whenever text substitution changes state */
    private fun invalidateForTranslate() {
        invalidateSemantics()
        invalidateMeasurement()
        invalidateDraw()
    }

    internal fun clearSubstitution() {
        textSubstitution = null
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        var localSemanticsTextLayoutResult = semanticsTextLayoutResult
        if (localSemanticsTextLayoutResult == null) {
            localSemanticsTextLayoutResult = { textLayoutResult ->
                val inputLayout = getLayoutCache().layoutOrNull
                val staticStyle = style
                val layout =
                    if (staticStyle != null) {
                            inputLayout?.copy(
                                layoutInput =
                                    TextLayoutInput(
                                        text = inputLayout.layoutInput.text,
                                        style =
                                            staticStyle.merge(
                                                color = overrideColor?.invoke() ?: Color.Unspecified
                                            ),
                                        placeholders = inputLayout.layoutInput.placeholders,
                                        maxLines = inputLayout.layoutInput.maxLines,
                                        softWrap = inputLayout.layoutInput.softWrap,
                                        overflow = inputLayout.layoutInput.overflow,
                                        density = inputLayout.layoutInput.density,
                                        layoutDirection = inputLayout.layoutInput.layoutDirection,
                                        fontFamilyResolver =
                                            inputLayout.layoutInput.fontFamilyResolver,
                                        defaultLocaleList =
                                            inputLayout.layoutInput.defaultLocaleList,
                                        constraints = inputLayout.layoutInput.constraints,
                                    )
                            )
                        } else {
                            // When using styleProvider, inputLayout is the TextLayoutResult
                            // from the last layout pass whose layoutInput.style contains the
                            // layout-affecting attributes from styleProvider (matching
                            // onTextLayout).
                            inputLayout
                        }
                        ?.also { textLayoutResult.add(it) }
                layout != null
            }
            semanticsTextLayoutResult = localSemanticsTextLayoutResult
        }

        text = this@TextAnnotatedStringNode.text
        val currentTextSubstitution = this@TextAnnotatedStringNode.textSubstitution
        if (currentTextSubstitution != null) {
            textSubstitution = currentTextSubstitution.substitution
            isShowingTextSubstitution = currentTextSubstitution.isShowingSubstitution
        }

        setTextSubstitution { updatedText ->
            setSubstitution(updatedText)

            invalidateForTranslate()

            true
        }
        showTextSubstitution {
            if (this@TextAnnotatedStringNode.textSubstitution == null) {
                return@showTextSubstitution false
            }
            onShowTranslation?.invoke(this@TextAnnotatedStringNode.textSubstitution!!)

            this@TextAnnotatedStringNode.textSubstitution?.isShowingSubstitution = it

            invalidateForTranslate()

            true
        }
        clearTextSubstitution {
            clearSubstitution()

            invalidateForTranslate()

            true
        }
        getTextLayoutResult(action = localSemanticsTextLayoutResult)
    }

    fun measureNonExtension(
        measureScope: MeasureScope,
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        return measureScope.measure(measurable, constraints)
    }

    /** Text layout is performed here. */
    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val hasLookahead =
            if (ComposeFoundationFlags.isTextLookaheadOptimizationEnabled) {
                if (isLookingAhead) {
                    lookaheadConstraints = constraints
                    lookaheadState = LookaheadStateActive
                }
                isLookaheadActive(lookaheadState)
            } else {
                false
            }
        trace("TextAnnotatedStringNode:measure") {
            val layoutCache = getLayoutCacheForMeasure(this)

            val width: Int
            val height: Int
            val layoutConstraints = if (hasLookahead) lookaheadConstraints else constraints
            val didChangeLayout =
                layoutCache.layoutWithConstraints(layoutConstraints, layoutDirection)
            val textLayoutResult = layoutCache.textLayoutResult

            // ensure measure restarts when hasStaleResolvedFonts by reading in measure
            textLayoutResult.multiParagraph.intrinsics.hasStaleResolvedFonts

            if (didChangeLayout) {
                invalidateLayer()
                onTextLayout?.invoke(textLayoutResult)
                selectionController?.updateTextLayout(textLayoutResult)

                @Suppress("PrimitiveInCollection") val cache = baselineCache ?: LinkedHashMap(2)
                cache[FirstBaseline] = textLayoutResult.firstBaseline.fastRoundToInt()
                cache[LastBaseline] = textLayoutResult.lastBaseline.fastRoundToInt()
                baselineCache = cache
            }

            val isApproachConstraintsDifferent = hasLookahead && lookaheadConstraints != constraints
            val localOffsetX =
                if (isApproachConstraintsDifferent) {
                    val constrainedSize = constraints.constrain(textLayoutResult.size)
                    width = constrainedSize.width
                    height = constrainedSize.height
                    calculateAlignmentOffset(
                        textAlign = (style ?: lastResolvedStyle).textAlign,
                        layoutDirection = layoutDirection,
                        nodeWidth = width,
                        paragraphWidth = textLayoutResult.size.width,
                    )
                } else {
                    width = textLayoutResult.size.width
                    height = textLayoutResult.size.height
                    0f
                }
            // Because this node implements both LayoutModifierNode and DrawModifierNode, Compose
            // draws it inside InnerNodeCoordinator (NodeCoordinator.headNode). Placing placeable
            // at offsetInt shifts text, selection, DrawAnnotations, links, and inline slots
            // together by integer pixels with zero Rect copies; keep only the +/-0.5f remainder
            // for draw() so odd centered widths stay locked to float-animated parents.
            val offsetInt = localOffsetX.fastRoundToInt()
            if (hasLookahead) {
                lookaheadState =
                    if (localOffsetX != offsetInt.toFloat()) {
                        LookaheadStateActiveWithSubpixel
                    } else {
                        LookaheadStateActive
                    }
            }
            if (!isLookingAhead) {
                selectionController?.updateInLookaheadTransition(isApproachConstraintsDifferent)
            }

            // first share the placeholders
            onPlaceholderLayout?.invoke(textLayoutResult.placeholderRects)

            // then allow children to measure _inside_ our final box, with the above placeholders
            val placeable =
                measurable.measure(
                    fitPrioritizingWidth(
                        minWidth = width,
                        maxWidth = width,
                        minHeight = height,
                        maxHeight = height,
                    )
                )

            return layout(width, height, baselineCache!!) { placeable.place(offsetInt, 0) }
        }
    }

    fun minIntrinsicWidthNonExtension(
        intrinsicMeasureScope: IntrinsicMeasureScope,
        measurable: IntrinsicMeasurable,
        height: Int,
    ): Int {
        return intrinsicMeasureScope.minIntrinsicWidth(measurable, height)
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int,
    ): Int {
        return getLayoutCacheForMeasure(this).minIntrinsicWidth(layoutDirection)
    }

    fun minIntrinsicHeightNonExtension(
        intrinsicMeasureScope: IntrinsicMeasureScope,
        measurable: IntrinsicMeasurable,
        width: Int,
    ): Int {
        return intrinsicMeasureScope.minIntrinsicHeight(measurable, width)
    }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(
        measurable: IntrinsicMeasurable,
        width: Int,
    ): Int {
        return getLayoutCacheForMeasure(this).intrinsicHeight(width, layoutDirection)
    }

    fun maxIntrinsicWidthNonExtension(
        intrinsicMeasureScope: IntrinsicMeasureScope,
        measurable: IntrinsicMeasurable,
        height: Int,
    ): Int = intrinsicMeasureScope.maxIntrinsicWidth(measurable, height)

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int,
    ): Int {
        return getLayoutCacheForMeasure(this).maxIntrinsicWidth(layoutDirection)
    }

    fun maxIntrinsicHeightNonExtension(
        intrinsicMeasureScope: IntrinsicMeasureScope,
        measurable: IntrinsicMeasurable,
        width: Int,
    ): Int = intrinsicMeasureScope.maxIntrinsicHeight(measurable, width)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(
        measurable: IntrinsicMeasurable,
        width: Int,
    ): Int {
        return getLayoutCacheForMeasure(this).intrinsicHeight(width, layoutDirection)
    }

    fun drawNonExtension(contentDrawScope: ContentDrawScope) {
        return contentDrawScope.draw()
    }

    /**
     * Returns a reusable [DrawAnnotationScopeImpl] bound to this [DrawScope] and updated with
     * [textLayoutResult] when [activeText] contains at least one `DrawAnnotation`, or `null` when
     * no draw annotations are present.
     */
    private fun DrawScope.getDrawAnnotationScope(
        activeText: AnnotatedString,
        textLayoutResult: TextLayoutResult,
    ): DrawAnnotationScopeImpl? {
        if (!activeText.hasDrawAnnotations(0, activeText.length)) {
            drawAnnotationScope = null
            return null
        }
        val existing = drawAnnotationScope
        return if (existing != null && existing.drawScope === this) {
            existing.textLayoutResult = textLayoutResult
            existing
        } else {
            DrawAnnotationScopeImpl(this, textLayoutResult).also { drawAnnotationScope = it }
        }
    }

    override fun ContentDrawScope.draw() {
        if (!isAttached) {
            // no-up for !isAttached. The node will invalidate when attaching again.
            return
        }

        // Animation pixels: measure() already shifted InnerNodeCoordinator by offsetInt, so
        // odd-width centered text inside a float-moving parent (e.g. SharedElement) still sits
        // +/-0.5px off its target. Translating by the exact +/-0.5f remainder locks glyphs,
        // selection, links, and inline badges to 0.0px drift without a GraphicsLayer or save().
        // Register pressure: keep selectionController.draw above try/finally (2 live values vs 9)
        // and re-read subpixelOffsetX at the bottom instead of holding a float across paint()
        // (avoids spilling into DEX v16+; verify via `d8 --release` + `dexdump -d` on `draw`).
        val startSubpixel = subpixelOffsetX
        if (startSubpixel != 0f) {
            drawContext.canvas.translate(startSubpixel, 0f)
        }
        selectionController?.draw(this)
        val layoutCache = getLayoutCache(this)
        val textLayoutResult = layoutCache.textLayoutResult
        val localParagraph = textLayoutResult.multiParagraph
        val willClip = textLayoutResult.hasVisualOverflow && overflow != TextOverflow.Visible
        val activeText =
            if (textSubstitution?.isShowingSubstitution == true) {
                textLayoutResult.layoutInput.text
            } else {
                text
            }
        val drawAnnotationScope = getDrawAnnotationScope(activeText, textLayoutResult)
        drawIntoCanvas { canvas ->
            if (willClip) {
                val width = textLayoutResult.size.width.toFloat()
                val height = textLayoutResult.size.height.toFloat()
                canvas.save()
                // Pass ClipOp.Intersect explicitly so Kotlin calls the 6-arg interface method
                // directly instead of the 8-arg $default bridge (which spills into DEX v16..v23).
                // Verify register count with `d8 --release` + `dexdump -d` on `draw`.
                canvas.clipRect(
                    left = 0f,
                    top = 0f,
                    right = width,
                    bottom = height,
                    clipOp = ClipOp.Intersect,
                )
            }
            try {
                if (drawAnnotationScope != null) {
                    drawDrawAnnotations(
                        activeText,
                        textLayoutResult,
                        drawAnnotationScope,
                        isBehind = true,
                    )
                }
                val staticStyle = style
                val scope = reusableStyleScope
                val textDecoration =
                    scope?.textDecoration ?: staticStyle?.textDecoration ?: TextDecoration.None
                val shadow = scope?.shadow ?: staticStyle?.shadow ?: Shadow.None
                val drawStyle = scope?.drawStyle ?: staticStyle?.drawStyle ?: Fill
                val brush = scope?.brush ?: staticStyle?.brush
                if (brush != null) {
                    val alpha =
                        if (scope != null && !scope.alpha.isNaN()) scope.alpha
                        else staticStyle?.alpha ?: Float.NaN
                    localParagraph.paint(
                        canvas = canvas,
                        brush = brush,
                        alpha = alpha,
                        shadow = shadow,
                        drawStyle = drawStyle,
                        decoration = textDecoration,
                    )
                } else {
                    val overrideColorVal = overrideColor?.invoke() ?: Color.Unspecified
                    val color =
                        if (overrideColorVal.isSpecified) {
                            overrideColorVal
                        } else if (scope != null && scope.color.isSpecified) {
                            scope.color
                        } else if (staticStyle != null && staticStyle.color.isSpecified) {
                            staticStyle.color
                        } else {
                            Color.Black
                        }
                    localParagraph.paint(
                        canvas = canvas,
                        color = color,
                        shadow = shadow,
                        drawStyle = drawStyle,
                        decoration = textDecoration,
                    )
                }
                if (drawAnnotationScope != null) {
                    drawDrawAnnotations(
                        activeText,
                        textLayoutResult,
                        drawAnnotationScope,
                        isBehind = false,
                    )
                }
            } finally {
                if (willClip) {
                    canvas.restore()
                }
            }

            // draw inline content and links indication
            val hasLinks =
                if (textSubstitution?.isShowingSubstitution == true) {
                    false
                } else {
                    text.hasLinks()
                }
            if (hasLinks || !placeholders.isNullOrEmpty()) {
                drawContent()
            }
            // Re-read subpixelOffsetX rather than keeping startSubpixel live across try/finally
            // so D8/ART does not spill a float register across paint() (check via `dexdump -d`).
            // +/-0.5f is an exact power of two, so bare +/- translate cancels with zero drift.
            val endSubpixel = subpixelOffsetX
            if (endSubpixel != 0f) {
                canvas.translate(-endSubpixel, 0f)
            }
        }
    }
}

@Suppress("RestrictedApiAndroidX") // b/329052205
private class DrawAnnotationScopeImpl(
    val drawScope: DrawScope,
    override var textLayoutResult: TextLayoutResult,
    override var start: Int = 0,
    override var end: Int = 0,
) : DrawAnnotationScope, DrawScope by drawScope

private fun DrawScope.drawDrawAnnotations(
    text: AnnotatedString,
    textLayoutResult: TextLayoutResult,
    scope: DrawAnnotationScopeImpl,
    isBehind: Boolean,
) {
    val ranges = text.getDrawAnnotations(0, text.length)
    if (ranges.isEmpty()) return

    val totalLength = textLayoutResult.layoutInput.text.length
    scope.textLayoutResult = textLayoutResult
    ranges.fastForEach { range ->
        val startOffset = range.start.coerceIn(0, totalLength)
        val endOffset = range.end.coerceIn(startOffset, totalLength)
        if (startOffset < endOffset) {
            scope.start = startOffset
            scope.end = endOffset
            if (isBehind) {
                with(range.item) { scope.drawBehind() }
            } else {
                with(range.item) { scope.drawOver() }
            }
        }
    }
}

internal fun AnnotatedString.hasLinks() = hasLinkAnnotations(0, length)
