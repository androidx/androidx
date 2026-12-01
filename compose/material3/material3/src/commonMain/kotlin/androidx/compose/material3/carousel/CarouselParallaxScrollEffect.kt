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

package androidx.compose.material3.carousel

import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.BorderRenderer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Stable
import androidx.compose.runtime.annotation.FrequentlyChangingValue
import androidx.compose.runtime.annotation.RememberInComposition
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.geometry.translate
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.layer.setOutline
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.fastFirstOrNull

/**
 * [Material Design Uncontained multi-aspect ratio
 * carousel](https://m3.material.io/components/carousel/overview)
 *
 * Clips and translates an item for a parallax effect as it enters and exits a viewport.
 *
 * Use [carouselParallaxScrollEffect] to give items in a scrollable container the look and feel of a
 * Material uncontained multi-aspect carousel. Unlike dedicated Carousel composables (e.g.,
 * [HorizontalMultiBrowseCarousel], [HorizontalCenteredHeroCarousel]),
 * [carouselParallaxScrollEffect] can be used with [androidx.compose.foundation.lazy.LazyRow],
 * [androidx.compose.foundation.lazy.LazyColumn],
 * [androidx.compose.foundation.lazy.grid.LazyHorizontalGrid],
 * [androidx.compose.foundation.lazy.grid.LazyVerticalGrid], or any custom scrollable. Additionally,
 * [carouselParallaxScrollEffect] does not require all items to be the same size in the main
 * scrolling axis and is better suited to content where exact item width and height are important
 * characteristics (e.g. a list of books whose covers vary in size).
 *
 * @sample androidx.compose.material3.samples.CarouselParallaxScrollEffectRowSample
 * @param index the index of the item this modifier is applied to
 * @param layoutInfoProvider the [CarouselParallaxScrollEffectLayoutInfoProvider] providing viewport
 *   and item offset information
 * @param shape the [Shape] to clip the item and optional border to
 * @param border an optional [BorderStroke] to draw around the clipped [shape]
 */
@ExperimentalMaterial3Api
public fun Modifier.carouselParallaxScrollEffect(
    index: Int,
    layoutInfoProvider: CarouselParallaxScrollEffectLayoutInfoProvider,
    shape: Shape,
    border: BorderStroke? = null,
): Modifier = this then MaskParallaxNodeElement(index, layoutInfoProvider, shape, border)

@OptIn(ExperimentalMaterial3Api::class)
private class MaskParallaxNode(
    var index: Int,
    var layoutInfoProvider: CarouselParallaxScrollEffectLayoutInfoProvider,
    var shape: Shape,
    var border: BorderStroke?,
) : DrawModifierNode, Modifier.Node() {

    private var graphicsLayer: GraphicsLayer? = null
    private var borderGraphicsLayer: GraphicsLayer? = null
    private var path: Path? = null

    private val borderRenderer = BorderRenderer {
        borderGraphicsLayer
            ?: requireGraphicsContext().createGraphicsLayer().also { borderGraphicsLayer = it }
    }

    override fun onAttach() {
        val graphicsContext = requireGraphicsContext()
        graphicsLayer?.let { graphicsContext.releaseGraphicsLayer(it) }
        graphicsLayer = graphicsContext.createGraphicsLayer()
    }

    override fun onDetach() {
        graphicsLayer?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
        borderGraphicsLayer?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
        graphicsLayer = null
        borderGraphicsLayer = null
    }

    override fun ContentDrawScope.draw() {
        val layer = graphicsLayer
        if (layer == null || size.isEmpty()) {
            drawContent()
            return
        }

        val itemOffset = layoutInfoProvider.getItemOffset(index)
        val viewportSize = layoutInfoProvider.viewportSize
        val rect =
            calculateMaskRect(
                itemOffset = itemOffset,
                itemSize = size,
                viewportSize = viewportSize,
                layoutDirection = layoutDirection,
            )
        val outline = createMaskOutline(rect, size, layoutDirection, this)
        val translation =
            calculateTranslation(
                itemOffset = itemOffset,
                itemSize = size,
                viewportSize = viewportSize,
                layoutDirection = layoutDirection,
            )

        layer.clip = true
        layer.setOutline(outline)
        layer.record {
            translate(
                left = translation.x,
                top = translation.y,
            ) {
                this@draw.drawContent()
            }
        }
        drawLayer(layer)

        val currentBorder = border
        if (currentBorder != null) {
            borderRenderer.drawBorder(
                drawScope = this,
                width = currentBorder.width,
                brush = currentBorder.brush,
                outline = outline,
            )
        }
    }

    private fun createMaskOutline(
        rect: Rect,
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        if (rect.isEmpty) {
            return Outline.Rectangle(size.toRect())
        }
        val baseOutline = shape.createOutline(rect.size, layoutDirection, density)
        if (rect.left == 0f && rect.top == 0f) {
            // If the mask rect starts at 0,0, there is no need to translate the rect used and the
            // baseOutline can be returned directly.
            return baseOutline
        }
        return when (baseOutline) {
            is Outline.Rectangle -> Outline.Rectangle(baseOutline.rect.translate(rect.topLeft))
            is Outline.Rounded -> Outline.Rounded(baseOutline.roundRect.translate(rect.topLeft))
            is Outline.Generic -> {
                val targetPath =
                    (path ?: Path().also { path = it }).apply {
                        reset()
                        addPath(baseOutline.path, rect.topLeft)
                    }
                if (targetPath.isEmpty) {
                    Outline.Rectangle(size.toRect())
                } else {
                    Outline.Generic(targetPath)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
private class MaskParallaxNodeElement(
    val index: Int,
    val layoutInfoProvider: CarouselParallaxScrollEffectLayoutInfoProvider,
    val shape: Shape,
    val border: BorderStroke?,
) : ModifierNodeElement<MaskParallaxNode>() {

    override fun create(): MaskParallaxNode =
        MaskParallaxNode(index, layoutInfoProvider, shape, border)

    override fun update(node: MaskParallaxNode) {
        node.index = index
        node.layoutInfoProvider = layoutInfoProvider
        node.shape = shape
        node.border = border
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "maskParallaxNodeElement"
        properties["index"] = index
        properties["layoutInfoProvider"] = layoutInfoProvider
        properties["shape"] = shape
        properties["border"] = border
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MaskParallaxNodeElement) return false
        return index == other.index &&
            layoutInfoProvider == other.layoutInfoProvider &&
            shape == other.shape &&
            border == other.border
    }

    override fun hashCode(): Int {
        var result = index.hashCode()
        result = 31 * result + layoutInfoProvider.hashCode()
        result = 31 * result + shape.hashCode()
        result = 31 * result + (border?.hashCode() ?: 0)
        return result
    }
}

/**
 * Provides viewport bounds and item offsets for use by [carouselParallaxScrollEffect].
 *
 * Use one of the [CarouselParallaxScrollEffectLayoutInfoProvider] functions to create an instance
 * of this interface using [LazyListState] or [LazyGridState], or implement the interface directly
 * for a custom layout.
 */
@ExperimentalMaterial3Api
@Stable
public interface CarouselParallaxScrollEffectLayoutInfoProvider {

    /** The size of the container's visible viewport in pixels, including any content padding. */
    @get:FrequentlyChangingValue public val viewportSize: Size

    /**
     * Returns the [Offset] in pixels from the start/top of the viewport (including any content
     * padding) to the start/top of the item at [index], or [Offset.Unspecified] if the item is not
     * visible.
     *
     * In [LayoutDirection.Ltr], `x` is the distance from the viewport's left edge (`0f`) to the
     * item's left edge; in [LayoutDirection.Rtl], `x` is the distance from the viewport's right
     * edge (`viewportSize.width`) to the item's right edge. In both layout directions, `y` is the
     * distance from the viewport's top edge (`0f`) to the item's top edge.
     *
     * Note that this function should not be called during composition. Call [getItemOffset] from a
     * draw or layout scope (such as [androidx.compose.ui.graphics.graphicsLayer]) or a
     * [Modifier.Node] where changes to the offset will not cause unwanted recompositions.
     *
     * @param index the index of the item
     */
    @FrequentlyChangingValue public fun getItemOffset(index: Int): Offset
}

/**
 * Creates a [CarouselParallaxScrollEffectLayoutInfoProvider] for a
 * [androidx.compose.foundation.lazy.LazyRow] or [androidx.compose.foundation.lazy.LazyColumn].
 *
 * Remember a [CarouselParallaxScrollEffectLayoutInfoProvider] for the list and use
 * [carouselParallaxScrollEffect] on each item's container that should be clipped and translated to
 * create the effect.
 *
 * @sample androidx.compose.material3.samples.CarouselParallaxScrollEffectRowSample
 * @param state the [LazyListState] of the list
 */
@ExperimentalMaterial3Api
@RememberInComposition
public fun CarouselParallaxScrollEffectLayoutInfoProvider(
    state: LazyListState
): CarouselParallaxScrollEffectLayoutInfoProvider =
    object : CarouselParallaxScrollEffectLayoutInfoProvider {

        override val viewportSize: Size
            get() = state.layoutInfo.viewportSize.toSize()

        override fun getItemOffset(index: Int): Offset {
            val layoutInfo = state.layoutInfo
            val itemInfo =
                layoutInfo.visibleItemsInfo.fastFirstOrNull { it.index == index }
                    ?: return Offset.Unspecified
            val isHorizontal = layoutInfo.orientation == Orientation.Horizontal
            val viewportMainAxisSize =
                if (isHorizontal) layoutInfo.viewportSize.width else layoutInfo.viewportSize.height
            val mainAxisOffset =
                calculateMainAxisOffset(
                    itemOffset = itemInfo.offset,
                    itemSize = itemInfo.size,
                    viewportSize = viewportMainAxisSize,
                    beforeContentPadding = layoutInfo.beforeContentPadding,
                    reverseLayout = layoutInfo.reverseLayout,
                )
            return if (isHorizontal) {
                Offset(x = mainAxisOffset, y = 0f)
            } else {
                Offset(x = 0f, y = mainAxisOffset)
            }
        }
    }

/**
 * Creates a [CarouselParallaxScrollEffectLayoutInfoProvider] for a
 * [androidx.compose.foundation.lazy.grid.LazyHorizontalGrid] or
 * [androidx.compose.foundation.lazy.grid.LazyVerticalGrid].
 *
 * Remember a [CarouselParallaxScrollEffectLayoutInfoProvider] for the grid and use
 * [carouselParallaxScrollEffect] on each item's container that should be clipped and translated to
 * create the effect.
 *
 * @sample androidx.compose.material3.samples.CarouselParallaxScrollEffectHorizontalGridSample
 * @param state the [LazyGridState] for the grid
 */
@ExperimentalMaterial3Api
@RememberInComposition
public fun CarouselParallaxScrollEffectLayoutInfoProvider(
    state: LazyGridState
): CarouselParallaxScrollEffectLayoutInfoProvider =
    object : CarouselParallaxScrollEffectLayoutInfoProvider {

        override val viewportSize: Size
            get() = state.layoutInfo.viewportSize.toSize()

        override fun getItemOffset(index: Int): Offset {
            val layoutInfo = state.layoutInfo
            val itemInfo =
                layoutInfo.visibleItemsInfo.fastFirstOrNull { it.index == index }
                    ?: return Offset.Unspecified
            return if (layoutInfo.orientation == Orientation.Horizontal) {
                val x =
                    calculateMainAxisOffset(
                        itemOffset = itemInfo.offset.x,
                        itemSize = itemInfo.size.width,
                        viewportSize = layoutInfo.viewportSize.width,
                        beforeContentPadding = layoutInfo.beforeContentPadding,
                        reverseLayout = layoutInfo.reverseLayout,
                    )
                // Cross-axis offset is set to 0f because LazyHorizontalGrid only scrolls
                // horizontally and LazyGridLayoutInfo does not expose cross-axis content padding.
                Offset(x = x, y = 0f)
            } else {
                val y =
                    calculateMainAxisOffset(
                        itemOffset = itemInfo.offset.y,
                        itemSize = itemInfo.size.height,
                        viewportSize = layoutInfo.viewportSize.height,
                        beforeContentPadding = layoutInfo.beforeContentPadding,
                        reverseLayout = layoutInfo.reverseLayout,
                    )
                // Cross-axis offset is set to 0f because LazyVerticalGrid only scrolls vertically.
                // LazyGridMeasuredItem already mirrors itemInfo.offset.x into physical left-based
                // coordinates in RTL (and omits cross-axis content padding), and LazyGridLayoutInfo
                // does not expose LayoutDirection to convert it back to a start-relative offset.
                Offset(x = 0f, y = y)
            }
        }
    }

/**
 * Converts a lazy layout's main-axis [itemOffset] into the item's visual distance in pixels from
 * the viewport's start/top edge (including content padding) to the item's start/top edge.
 *
 * When [reverseLayout] is `false`, adding [beforeContentPadding] shifts the origin from the content
 * start to the viewport's start/top edge. When [reverseLayout] is `true`, items are laid out from
 * the opposite edge (with [beforeContentPadding] applied there), so the offset is mirrored across
 * [viewportSize] to remain relative to the viewport's visual start/top edge.
 *
 * @param itemOffset the item's main-axis offset reported by the lazy layout, relative to the
 *   content start
 * @param itemSize the item's size in pixels along the main axis
 * @param viewportSize the viewport's total size in pixels along the main axis, including content
 *   padding
 * @param beforeContentPadding the content padding in pixels before the first item
 * @param reverseLayout whether the lazy layout reverses the direction of scrolling and layout
 */
@VisibleForTesting
internal fun calculateMainAxisOffset(
    itemOffset: Int,
    itemSize: Int,
    viewportSize: Int,
    beforeContentPadding: Int,
    reverseLayout: Boolean,
): Float =
    if (reverseLayout) {
        (viewportSize - beforeContentPadding - itemOffset - itemSize).toFloat()
    } else {
        (itemOffset + beforeContentPadding).toFloat()
    }

internal fun calculateMaskRect(
    itemOffset: Offset,
    itemSize: Size,
    viewportSize: Size,
    layoutDirection: LayoutDirection,
): Rect {
    if (
        itemOffset.isUnspecified ||
            itemSize.isEmpty() ||
            viewportSize.isUnspecified ||
            viewportSize.isEmpty()
    ) {
        return itemSize.toRect()
    }

    val isLtr = layoutDirection == LayoutDirection.Ltr

    val horizontalEffectIntensity = getEffectIntensity(itemSize.width, itemSize.height)
    val horizontalProgress =
        calculateSignedMaskProgress(itemOffset.x, itemSize.width, viewportSize.width)
    val maxHorizontalInset =
        minOf(itemSize.width, viewportSize.width) * (1f - horizontalEffectIntensity)
    val maskInsetStart =
        if (horizontalProgress > 0f) maxHorizontalInset * horizontalProgress else 0f
    val maskInsetEnd = if (horizontalProgress < 0f) maxHorizontalInset * -horizontalProgress else 0f

    val verticalEffectIntensity = getEffectIntensity(itemSize.height, itemSize.width)
    val verticalProgress =
        calculateSignedMaskProgress(itemOffset.y, itemSize.height, viewportSize.height)
    val maxVerticalInset =
        minOf(itemSize.height, viewportSize.height) * (1f - verticalEffectIntensity)
    val maskInsetTop = if (verticalProgress > 0f) maxVerticalInset * verticalProgress else 0f
    val maskInsetBottom = if (verticalProgress < 0f) maxVerticalInset * -verticalProgress else 0f

    val maskInsetLeft = if (isLtr) maskInsetStart else maskInsetEnd
    val maskInsetRight = if (isLtr) maskInsetEnd else maskInsetStart

    return Rect(
        left = maskInsetLeft,
        top = maskInsetTop,
        right = (itemSize.width - maskInsetRight).coerceAtLeast(maskInsetLeft),
        bottom = (itemSize.height - maskInsetBottom).coerceAtLeast(maskInsetTop),
    )
}

internal fun calculateTranslation(
    itemOffset: Offset,
    itemSize: Size,
    viewportSize: Size,
    layoutDirection: LayoutDirection,
): Offset {
    if (
        itemOffset.isUnspecified ||
            itemSize.isEmpty() ||
            viewportSize.isUnspecified ||
            viewportSize.isEmpty()
    ) {
        return Offset.Zero
    }

    val isLtr = layoutDirection == LayoutDirection.Ltr

    val horizontalEffectIntensity = getEffectIntensity(itemSize.width, itemSize.height)
    val horizontalProgress =
        calculateSignedMaskProgress(itemOffset.x, itemSize.width, viewportSize.width)
    val horizontalParallaxDistance =
        minOf(itemSize.width, viewportSize.width) * horizontalEffectIntensity
    val translationStartEnd = horizontalParallaxDistance * horizontalProgress
    val translationX = if (isLtr) translationStartEnd else -translationStartEnd

    val verticalEffectIntensity = getEffectIntensity(itemSize.height, itemSize.width)
    val verticalProgress =
        calculateSignedMaskProgress(itemOffset.y, itemSize.height, viewportSize.height)
    val verticalParallaxDistance =
        minOf(itemSize.height, viewportSize.height) * verticalEffectIntensity
    val translationY = verticalParallaxDistance * verticalProgress

    return Offset(x = translationX, y = translationY)
}

/**
 * Returns the signed mask progress in `[-1f, 1f]` along a single axis: positive when overflowing
 * the start/top edge, negative when overflowing the end/bottom edge, and `0f` otherwise.
 */
private fun calculateSignedMaskProgress(
    itemOffset: Float,
    itemSize: Float,
    viewportSize: Float,
): Float {
    val startThreshold = minOf(0f, viewportSize - itemSize)
    val endThreshold = maxOf(0f, viewportSize - itemSize)
    val effectiveSize = minOf(itemSize, viewportSize)
    return when {
        itemOffset < startThreshold ->
            ((startThreshold - itemOffset) / effectiveSize).coerceIn(0f, 1f)
        itemOffset > endThreshold -> -((itemOffset - endThreshold) / effectiveSize).coerceIn(0f, 1f)
        else -> 0f
    }
}

/**
 * Returns a float between 0f and 1f used to scale the effect's intensity based on the aspect ratio
 * of the item.
 *
 * The intensity is used to scale the effect's maximum translation distance (`itemMainAxisSize *
 * intensity`) and the maximum mask inset (`itemMainAxisSize * (1f - intensity)`).
 */
private fun getEffectIntensity(itemMainAxisSize: Float, itemCrossAxisSize: Float): Float {
    val ar = itemMainAxisSize / itemCrossAxisSize
    return when {
        ar >= 16 / 9f -> 1 / 2f // >= 1.778
        ar >= 1f ->
            lerp(
                outputMin = 1 / 3f,
                outputMax = 1 / 2f,
                inputMin = 1f,
                inputMax = 16 / 9f,
                value = ar,
            )
        ar >= 9 / 16f -> // >= .5625
        lerp(
                outputMin = 1 / 4f,
                outputMax = 1 / 3f,
                inputMin = 9 / 16f,
                inputMax = 1f,
                value = ar,
            )
        else -> 1 / 4f
    }
}
