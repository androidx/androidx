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

package androidx.wear.compose.foundation.lazy

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.foundation.lazy.layout.LazyLayoutIntervalContent
import androidx.compose.foundation.lazy.layout.MutableIntervalList
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.util.trace
import androidx.wear.compose.foundation.lazy.layout.LazyLayoutAnimateItemElement
import androidx.wear.compose.foundation.lazy.layout.LazyLayoutAnimationSpecsNode

/** Receiver scope being used by the item content parameter of [TransformingLazyColumn]. */
@TransformingLazyColumnScopeMarker
public sealed interface TransformingLazyColumnItemScope {
    /**
     * Scroll progress of the item before height transformation is applied using
     * [Modifier.transformedHeight]. Is [TransformingLazyColumnItemScrollProgress.Unspecified] for
     * the item that is off screen.
     */
    public val DrawScope.scrollProgress: TransformingLazyColumnItemScrollProgress

    /**
     * Scroll progress of the item before height transformation is applied using
     * [Modifier.transformedHeight]. Is [TransformingLazyColumnItemScrollProgress.Unspecified] for
     * the item that is off screen.
     */
    public val GraphicsLayerScope.scrollProgress: TransformingLazyColumnItemScrollProgress

    /**
     * Applies the new height of the item depending on its scroll progress and measured height.
     *
     * @param heightProvider The transformation to be applied. The first parameter is the height of
     *   the item returned during measurement. The second parameter is the scroll progress of the
     *   item. This lambda should not read from any state values.
     */
    public fun Modifier.transformedHeight(
        heightProvider:
            (measuredHeight: Int, scrollProgress: TransformingLazyColumnItemScrollProgress) -> Int
    ): Modifier

    /**
     * This modifier animates item appearance (fade in), disappearance (fade out) and placement
     * changes (such as an item reordering).
     *
     * You should also provide a unique key via [TransformingLazyColumnScope.item]/
     * [TransformingLazyColumnScope.items] for this modifier to enable animations.
     *
     * @sample androidx.wear.compose.foundation.samples.TransformingLazyColumnAnimateItemSample
     * @param fadeInSpec an animation spec to use for animating the item appearance. When null is
     *   provided the item will appear without animations.
     * @param placementSpec an animation spec that will be used to animate the item placement. Aside
     *   from item reordering all other position changes caused by events like arrangement or
     *   alignment changes will also be animated. When null is provided no animations will happen.
     * @param fadeOutSpec an animation spec to use for animating the item disappearance. When null
     *   is provided the item will disappear without animations.
     */
    public fun Modifier.animateItem(
        fadeInSpec: FiniteAnimationSpec<Float>? = spring(stiffness = Spring.StiffnessMediumLow),
        placementSpec: FiniteAnimationSpec<IntOffset>? =
            spring(
                stiffness = Spring.StiffnessMediumLow,
                visibilityThreshold = IntOffset.VisibilityThreshold,
            ),
        fadeOutSpec: FiniteAnimationSpec<Float>? = spring(stiffness = Spring.StiffnessMediumLow),
    ): Modifier

    /**
     * This modifier allows items to choose a preferred content padding for the list, if they are
     * placed at the top or bottom edge. When this item is at the top or bottom of the layout, the
     * [TransformingLazyColumn] takes its contentPadding as the maximum of these vertical padding
     * values and its own contentPadding parameter.
     *
     * The vertical padding values are expected to be provided by design systems, such as the
     * recommended values in Material3 `ButtonDefaults`, `CardDefaults`, `ListHeaderDefaults` and so
     * on.
     *
     * This modifier can be used to ensure that, when a list item is at the top or bottom of the
     * list, the distance from the item to the screen edge is sufficient (such as to avoid the item
     * being clipped by edges of a round screen).
     *
     * @sample androidx.wear.compose.foundation.samples.TransformingLazyColumnMinimumVerticalContentPaddingSample
     * @param top The preferred top content padding for the list, when this item is placed at the
     *   top edge. Used when either this is the first item for a layout that is not reversed, or
     *   this is the last item for a reversed layout.
     * @param bottom The preferred bottom content padding for the list, when this item is placed at
     *   the bottom edge. Used when either this is the last item for a layout that is not reversed,
     *   or this is the first item for a reversed layout.
     */
    public fun Modifier.minimumVerticalContentPadding(top: Dp, bottom: Dp): Modifier

    /**
     * This modifier allows items to choose a preferred content padding for the list, if they are
     * placed at the top or bottom edge. When this item is at the top or bottom of the layout, the
     * [TransformingLazyColumn] takes its contentPadding as the maximum of this vertical padding
     * value and its own contentPadding parameter.
     *
     * The vertical padding values are expected to be provided by design systems, such as the
     * recommended values in Material3 `ButtonDefaults`, `CardDefaults`, `ListHeaderDefaults` and so
     * on.
     *
     * This modifier can be used to ensure that, when a list item is at the top or bottom of the
     * list, the distance from the item to the screen edge is sufficient (such as to avoid the item
     * being clipped by edges of a round screen).
     *
     * @sample androidx.wear.compose.foundation.samples.TransformingLazyColumnMinimumVerticalContentPaddingSample
     * @param padding The preferred content padding for the list, when this item is placed at either
     *   the top or bottom edges.
     */
    public fun Modifier.minimumVerticalContentPadding(padding: Dp): Modifier

    /**
     * Sets the threshold height above which this item is split into snap segments when the
     * [TransformingLazyColumn] snaps (see [TransformingLazyColumnDefaults.snapFlingBehavior] and
     * [androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults.snapBehavior]).
     *
     * An item taller than its snap segment threshold is split into `ceil(measuredHeight /
     * threshold)` equal segments, each with a snap point at its center, so that rotary input and
     * flings step through the item instead of skipping over it.
     *
     * By default, the snap segment threshold is estimated as the maximum height at which the
     * measured width of the item is still fully visible on a round screen, assuming the
     * [TransformingLazyColumn] fills the screen and the item has rounded corners. Use this modifier
     * when an item's content is inset from its bounds (so that the threshold depends on where the
     * content is fully visible rather than the item bounds), when the list does not fill the
     * screen, or to keep the item whole regardless of height by returning at least
     * `measuredHeight`. With a snap segment threshold above the height at which the item is fully
     * visible, including when keeping a tall item whole, parts of the item are never fully visible
     * when snapped.
     *
     * The requested threshold is available as
     * [TransformingLazyColumnVisibleItemInfo.snapSegmentThreshold] for custom snapping behaviors,
     * such as a custom [androidx.compose.foundation.gestures.FlingBehavior] or
     * [androidx.wear.compose.foundation.rotary.RotaryScrollableBehavior].
     *
     * @sample androidx.wear.compose.foundation.samples.TransformingLazyColumnSnapSegmentThresholdSample
     * @param threshold callback that returns the threshold height in pixels, given the measured
     *   (untransformed) width and height of the item in pixels. A value at least `measuredHeight`
     *   requests keeping the item whole with a single snap point at its center; a non-positive
     *   value uses the default threshold (normalized to `0` on
     *   [TransformingLazyColumnVisibleItemInfo.snapSegmentThreshold]), the same as not applying
     *   this modifier. Snapping behaviors may apply their own bounds when interpreting positive
     *   values; see [TransformingLazyColumnDefaults.snapFlingBehavior] and
     *   [androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults.snapBehavior]. Evaluated
     *   when [TransformingLazyColumnVisibleItemInfo.snapSegmentThreshold] is read (for example by
     *   snapping behaviors) rather than during measurement, so reading snapshot state inside this
     *   lambda does not invalidate measure or cancel an in-progress fling.
     */
    public fun Modifier.snapSegmentThreshold(
        threshold: (measuredWidth: Int, measuredHeight: Int) -> Int
    ): Modifier
}

/** Receiver scope which is used by [TransformingLazyColumn]. */
@TransformingLazyColumnScopeMarker
public sealed interface TransformingLazyColumnScope {
    /**
     * Adds [count] items.
     *
     * @param count The number of items to add to the [TransformingLazyColumn].
     * @param key A factory of stable and unique keys representing the item. Using the same key for
     *   multiple items in the [TransformingLazyColumn] is not allowed.
     * @param contentType A factory of the content types for the item. The item compositions of the
     *   same type could be reused more efficiently. Note that null is a valid type and items of
     *   such type will be considered compatible.
     * @param content The content displayed by a single item.
     */
    public fun items(
        count: Int,
        key: ((index: Int) -> Any)? = null,
        contentType: (index: Int) -> Any? = { null },
        content: @Composable TransformingLazyColumnItemScope.(index: Int) -> Unit,
    )

    /**
     * Adds a single item.
     *
     * @param key A stable and unique key representing the item. Using the same key for multiple
     *   items in the [TransformingLazyColumn] is not allowed. Type of the key should be saveable
     *   via Bundle on Android. If null is passed the position in the [TransformingLazyColumn] will
     *   represent the key. When you specify the key the scroll position will be maintained based on
     *   the key, which means if you add/remove items before the current visible item the item with
     *   the given key will be kept as the first visible one.
     * @param contentType The type of the content of this item. The item compositions of the same
     *   type could be reused more efficiently. Note that null is a valid type and items of such
     *   type will be considered compatible.
     * @param content The content of the item.
     */
    public fun item(
        key: Any? = null,
        contentType: Any? = null,
        content: @Composable TransformingLazyColumnItemScope.() -> Unit,
    )
}

/**
 * Adds a list of items.
 *
 * @param items the data list
 * @param key a factory of stable and unique keys representing the item. Using the same key for
 *   multiple items in the [TransformingLazyColumn] is not allowed. Type of the key should be
 *   saveable via Bundle on Android. If null is passed the position in the [TransformingLazyColumn]
 *   will represent the key. When you specify the key the scroll position will be maintained based
 *   on the key, which means if you add/remove items before the current visible item the item with
 *   the given key will be kept as the first visible one.
 * @param contentType a factory of the content types for the item. The item compositions of the same
 *   type could be reused more efficiently. Note that null is a valid type and items of such type
 *   will be considered compatible.
 * @param itemContent the content displayed by a single item.
 */
public inline fun <T> TransformingLazyColumnScope.items(
    items: List<T>,
    noinline key: ((item: T) -> Any)? = null,
    noinline contentType: (item: T) -> Any? = { null },
    crossinline itemContent: @Composable TransformingLazyColumnItemScope.(item: T) -> Unit,
): Unit =
    items(
        count = items.size,
        key = if (key != null) { index: Int -> key(items[index]) } else null,
        contentType = { index: Int -> contentType(items[index]) },
    ) {
        itemContent(items[it])
    }

/**
 * Adds a list of items where the content of an item is aware of its index.
 *
 * @param items the data list
 * @param key a factory of stable and unique keys representing the item. Using the same key for
 *   multiple items in the [TransformingLazyColumn] is not allowed. Type of the key should be
 *   saveable via Bundle on Android. If null is passed the position in the list will represent the
 *   key. When you specify the key the scroll position will be maintained based on the key, which
 *   means if you add/remove items before the current visible item the item with the given key will
 *   be kept as the first visible one.
 * @param contentType a factory of the content types for the item. The item compositions of the same
 *   type could be reused more efficiently. Note that null is a valid type and items of such type
 *   will be considered compatible.
 * @param itemContent the content displayed by a single item
 */
public inline fun <T> TransformingLazyColumnScope.itemsIndexed(
    items: List<T>,
    noinline key: ((index: Int, item: T) -> Any)? = null,
    crossinline contentType: (index: Int, item: T) -> Any? = { _, _ -> null },
    crossinline itemContent:
        @Composable
        TransformingLazyColumnItemScope.(index: Int, item: T) -> Unit,
): Unit =
    items(
        count = items.size,
        key = if (key != null) { index: Int -> key(index, items[index]) } else null,
        contentType = { index -> contentType(index, items[index]) },
    ) {
        itemContent(it, items[it])
    }

internal class TransformingLazyColumnItemScopeImpl(
    val key: Any,
    val index: Int,
    val state: TransformingLazyColumnState,
    val reduceMotionEnabled: Boolean,
) : TransformingLazyColumnItemScope {

    private val _scrollProgress: TransformingLazyColumnItemScrollProgress
        get() =
            trace("wear-compose:tlc:scrollProgress") {
                val layoutInfo = state.layoutInfoState.value
                val visibleItems = layoutInfo.visibleItems
                val fastResolvedItemByIndex =
                    visibleItems.getOrNull(index - (visibleItems.firstOrNull()?.index ?: 0))
                val resolvedItem =
                    if (fastResolvedItemByIndex?.key == key) {
                        fastResolvedItemByIndex
                    } else {
                        // Search all positioned items including pinned off-screen items
                        layoutInfo.positionedItems.fastFirstOrNull { it.key == key }
                    }
                if (resolvedItem != null) {
                    return@trace resolvedItem.scrollProgress
                }

                val animatedProgress = state.animator.getAnimation(key)?.animatedScrollProgress
                if (
                    animatedProgress != null &&
                        animatedProgress != TransformingLazyColumnItemScrollProgress.Unspecified
                ) {
                    return@trace animatedProgress
                }

                TransformingLazyColumnItemScrollProgress.Unspecified
            }

    override val DrawScope.scrollProgress: TransformingLazyColumnItemScrollProgress
        get() = _scrollProgress

    override val GraphicsLayerScope.scrollProgress: TransformingLazyColumnItemScrollProgress
        get() = _scrollProgress

    override fun Modifier.transformedHeight(
        heightProvider: (Int, TransformingLazyColumnItemScrollProgress) -> Int
    ): Modifier =
        if (reduceMotionEnabled) this else this then TransformedHeightElement(heightProvider)

    override fun Modifier.animateItem(
        fadeInSpec: FiniteAnimationSpec<Float>?,
        placementSpec: FiniteAnimationSpec<IntOffset>?,
        fadeOutSpec: FiniteAnimationSpec<Float>?,
    ): Modifier =
        if (reduceMotionEnabled) {
            this
        } else if (fadeInSpec == null && placementSpec == null && fadeOutSpec == null) {
            this
        } else {
            this then LazyLayoutAnimateItemElement(fadeInSpec, placementSpec, fadeOutSpec)
        }

    override fun Modifier.minimumVerticalContentPadding(top: Dp, bottom: Dp): Modifier =
        this then MinimumVerticalContentPaddingElement(top = top, bottom = bottom)

    override fun Modifier.minimumVerticalContentPadding(padding: Dp): Modifier =
        this then Modifier.minimumVerticalContentPadding(top = padding, bottom = padding)

    override fun Modifier.snapSegmentThreshold(threshold: (Int, Int) -> Int): Modifier =
        this then SnapSegmentThresholdElement(threshold)
}

internal data class TransformingLazyColumnParentData(
    val heightProvider: ((Int, TransformingLazyColumnItemScrollProgress) -> Int)? = null,
    val animationSpecs: LazyLayoutAnimationSpecsNode? = null,
    val minimumTopContentPadding: Dp? = null,
    val minimumBottomContentPadding: Dp? = null,
    val snapSegmentThreshold: ((measuredWidth: Int, measuredHeight: Int) -> Int)? = null,
)

internal class TransformingLazyColumnScopeImpl(
    val content: TransformingLazyColumnScope.() -> Unit
) : LazyLayoutIntervalContent<TransformingLazyColumnInterval>(), TransformingLazyColumnScope {
    override val intervals: MutableIntervalList<TransformingLazyColumnInterval> =
        MutableIntervalList()

    init {
        apply(content)
    }

    override fun items(
        count: Int,
        key: ((index: Int) -> Any)?,
        contentType: (index: Int) -> Any?,
        content: @Composable TransformingLazyColumnItemScope.(Int) -> Unit,
    ) {
        intervals.addInterval(
            count,
            TransformingLazyColumnInterval(key, type = contentType, item = content),
        )
    }

    override fun item(
        key: Any?,
        contentType: Any?,
        content: @Composable TransformingLazyColumnItemScope.() -> Unit,
    ) {
        intervals.addInterval(
            1,
            TransformingLazyColumnInterval(
                key = if (key != null) { _: Int -> key } else null,
                type = { contentType },
                item = { content() },
            ),
        )
    }
}

internal class TransformingLazyColumnInterval(
    override val key: ((index: Int) -> Any)?,
    override val type: ((index: Int) -> Any?),
    val item: @Composable TransformingLazyColumnItemScope.(index: Int) -> Unit,
) : LazyLayoutIntervalContent.Interval

private data class MinimumVerticalContentPaddingElement(val top: Dp, val bottom: Dp) :
    ModifierNodeElement<MinimumVerticalContentPaddingNode>() {
    override fun create() = MinimumVerticalContentPaddingNode(top, bottom)

    override fun update(node: MinimumVerticalContentPaddingNode) {
        node.top = top
        node.bottom = bottom
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "MinimumVerticalContentPadding"
        properties["top"] = top
        properties["bottom"] = bottom
    }
}

private class MinimumVerticalContentPaddingNode(var top: Dp, var bottom: Dp) :
    Modifier.Node(), ParentDataModifierNode {
    override fun Density.modifyParentData(parentData: Any?): Any {
        return if (parentData is TransformingLazyColumnParentData) {
            parentData.copy(minimumTopContentPadding = top, minimumBottomContentPadding = bottom)
        } else {
            TransformingLazyColumnParentData(
                minimumTopContentPadding = top,
                minimumBottomContentPadding = bottom,
            )
        }
    }
}

private class SnapSegmentThresholdElement(val threshold: (Int, Int) -> Int) :
    ModifierNodeElement<SnapSegmentThresholdNode>() {
    override fun create() = SnapSegmentThresholdNode(threshold)

    override fun update(node: SnapSegmentThresholdNode) {
        node.threshold = threshold
    }

    override fun equals(other: Any?): Boolean =
        other is SnapSegmentThresholdElement && other.threshold === threshold

    override fun hashCode(): Int = threshold.hashCode()

    override fun InspectorInfo.inspectableProperties() {
        name = "snapSegmentThreshold"
        properties["threshold"] = threshold
    }
}

private class SnapSegmentThresholdNode(var threshold: (Int, Int) -> Int) :
    Modifier.Node(), ParentDataModifierNode {
    // As the other item modifiers, which all store their parent data in
    // TransformingLazyColumnParentData, other parent data is replaced.
    override fun Density.modifyParentData(parentData: Any?): Any =
        (parentData as? TransformingLazyColumnParentData)?.copy(snapSegmentThreshold = threshold)
            ?: TransformingLazyColumnParentData(snapSegmentThreshold = threshold)
}

private class TransformedHeightElement(
    val heightProvider: (Int, TransformingLazyColumnItemScrollProgress) -> Int
) : ModifierNodeElement<TransformedHeightNode>() {
    override fun create() = TransformedHeightNode(heightProvider)

    override fun update(node: TransformedHeightNode) {
        node.heightProvider = heightProvider
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TransformedHeightElement) return false
        return heightProvider === other.heightProvider
    }

    override fun hashCode(): Int = heightProvider.hashCode()

    override fun InspectorInfo.inspectableProperties() {
        name = "transformedHeight"
        properties["heightProvider"] = heightProvider
    }
}

private class TransformedHeightNode(
    var heightProvider: (Int, TransformingLazyColumnItemScrollProgress) -> Int
) : Modifier.Node(), ParentDataModifierNode {
    override fun Density.modifyParentData(parentData: Any?): Any =
        (parentData as? TransformingLazyColumnParentData)?.copy(heightProvider = heightProvider)
            ?: TransformingLazyColumnParentData(heightProvider = heightProvider)
}
