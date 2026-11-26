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

package androidx.compose.foundation.lazy.layout

import androidx.collection.mutableScatterMapOf
import androidx.collection.mutableScatterSetOf
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastForEach
import kotlinx.coroutines.CoroutineScope

/**
 * Handles the item animations when it is set via "animateItem" modifiers.
 *
 * This class is responsible for:
 * - animating item appearance for the new items.
 * - detecting when item position changed, figuring our start/end offsets and starting the
 *   animations for placement animations.
 * - animating item disappearance for the removed items.
 */
internal class LazyLayoutItemAnimator<T : LazyLayoutMeasuredItem> {
    // state containing relevant info for active items.
    private val keyToItemInfoMap = mutableScatterMapOf<Any, ItemInfo>()

    // snapshot of the key to index map used for the last measuring.
    private var keyIndexMap: LazyLayoutKeyIndexMap? = null

    // keeps the index of the first visible item index.
    private var firstVisibleIndex = 0

    // Keeps track of the previous size of the main axis of the layout recorded
    // at the point where placement animations were started.
    private var previousMainAxisLayoutSize = 0

    private val ghostManager = AnimationGhostManager<T>()

    // stored to not allocate it every pass.
    private val movingAwayKeys = mutableScatterSetOf<Any>()
    private val movingInFromStartBound = mutableListOf<T>()
    private val movingInFromEndBound = mutableListOf<T>()
    private val movingAwayToStartBound = mutableListOf<T>()
    private val movingAwayToEndBound = mutableListOf<T>()
    private val disappearingItems = mutableListOf<LazyLayoutItemAnimation>()
    var displayingNode: DrawModifierNode? = null

    // Main-axis space reserved for trailing ghosts (deleted end-of-list items still shrinking
    // with no following item to anchor to).
    val trailingGhostSpace
        get() = ghostManager.trailingGhostSpace

    val hasTrailingGhosts
        get() = ghostManager.hasTrailingGhosts

    /**
     * Should be called after the measuring so we can detect position changes and start animations.
     *
     * Note that this method can compose new item and add it into the [positionedItems] list.
     */
    fun onMeasured(
        consumedScroll: Int,
        layoutWidth: Int,
        layoutHeight: Int,
        positionedItems: MutableList<T>,
        keyIndexMap: LazyLayoutKeyIndexMap,
        itemProvider: LazyLayoutMeasuredItemProvider<T>,
        isVertical: Boolean,
        isLookingAhead: Boolean,
        laneCount: Int,
        hasLookaheadOccurred: Boolean,
        layoutMinOffset: Int,
        layoutMaxOffset: Int,
        coroutineScope: CoroutineScope,
        graphicsContext: GraphicsContext,
        shouldRunItemAnimation: Boolean,
        layoutDirection: LayoutDirection,
        reverseLayout: Boolean,
    ) {
        val previousKeyToIndexMap = this.keyIndexMap
        this.keyIndexMap = keyIndexMap

        // Only setup animations when we have access to target value in the current pass, which
        // means lookahead pass, or regular pass when not in a lookahead scope.
        val shouldSetupAnimation = isLookingAhead || !hasLookaheadOccurred

        val mainAxisLayoutSize = if (isVertical) layoutHeight else layoutWidth

        // In reverse layouts offsets are relative to the end of the layout
        // (visual = layoutSize - offset - itemSize), so resizing the layout shifts every offset
        // by the size delta even though the items may not have moved visually.
        // We need to remove this delta component when assessing if we need to
        // re-setup placement animations.
        val layoutSizeOffset =
            if (shouldSetupAnimation && reverseLayout) {
                    mainAxisLayoutSize - previousMainAxisLayoutSize
                } else {
                    0
                }
                .apply {
                    if (shouldSetupAnimation) previousMainAxisLayoutSize = mainAxisLayoutSize
                }
                .let {
                    if (isVertical) IntOffset(0, it) else IntOffset(it, 0)
                }

        val hasAnimations = positionedItems.fastAny { it.hasAnimations }
        if (!hasAnimations && keyToItemInfoMap.isEmpty()) {
            // no animations specified - no work needed - clear animation info
            releaseAnimations()
            return
        }

        val previousFirstVisibleIndex = firstVisibleIndex
        firstVisibleIndex = positionedItems.firstOrNull()?.index ?: 0

        // first add all items we had in the previous run
        keyToItemInfoMap.forEachKey { movingAwayKeys.add(it) }
        // iterate through the items which are visible (without animated offsets)
        positionedItems.fastForEach { item ->
            // remove items we have in the current one as they are still visible.
            movingAwayKeys.remove(item.key)
            if (item.hasAnimations) {
                val itemInfo = keyToItemInfoMap[item.key]
                val previousIndex = previousKeyToIndexMap?.getIndex(item.key) ?: -1
                val shouldAnimateAppearance =
                    previousIndex == -1 && previousKeyToIndexMap != null && shouldRunItemAnimation
                // there is no state associated with this item yet
                if (itemInfo == null) {
                    val newItemInfo = ItemInfo()
                    newItemInfo.updateAnimation(
                        positionedItem = item,
                        coroutineScope = coroutineScope,
                        graphicsContext = graphicsContext,
                        layoutMinOffset = layoutMinOffset,
                        layoutMaxOffset = layoutMaxOffset,
                        isVertical = isVertical,
                        reverseLayout = reverseLayout,
                        layoutDirection = layoutDirection,
                    )
                    keyToItemInfoMap[item.key] = newItemInfo
                    if (item.index != previousIndex && previousIndex != -1) {
                        if (previousIndex < previousFirstVisibleIndex) {
                            // the larger index will be in the start of the list
                            movingInFromStartBound.add(item)
                        } else {
                            movingInFromEndBound.add(item)
                        }
                    } else {
                        initializeAnimation(
                            item,
                            item.getOffset(0).let { if (isVertical) it.y else it.x },
                            newItemInfo,
                            isVertical,
                        )
                        if (shouldAnimateAppearance) {
                            val expands = item.hasAnimatedSize
                            newItemInfo.animations.forEach {
                                it?.animateEnterTransition(expands)
                                if (expands && it is StateBasedLazyLayoutItemAnimation) {
                                    it.observeAnimatedSize()
                                }
                            }
                        }
                    }
                } else {
                    if (shouldSetupAnimation) {
                        itemInfo.updateAnimation(
                            positionedItem = item,
                            coroutineScope = coroutineScope,
                            graphicsContext = graphicsContext,
                            layoutMinOffset = layoutMinOffset,
                            layoutMaxOffset = layoutMaxOffset,
                            isVertical = isVertical,
                            reverseLayout = reverseLayout,
                            layoutDirection = layoutDirection,
                        )
                        itemInfo.animations.forEach { animation ->
                            if (
                                animation != null &&
                                    animation.targetOffset != LazyLayoutItemAnimation.NotInitialized
                            ) {
                                animation.applyScrollOffset(consumedScroll)
                            }
                        }
                        if (shouldAnimateAppearance) {
                            itemInfo.animations.forEach {
                                if (it != null) {
                                    if (
                                        it.isDisappearanceAnimationInProgress ||
                                            it.isDisappearanceAnimationFinished
                                    ) {
                                        disappearingItems.remove(it)
                                        displayingNode?.invalidateDraw()
                                    }
                                    it.animateEnterTransition(item.hasAnimatedSize)
                                }
                            }
                        }
                        startPlacementAnimationsIfNeeded(
                            item,
                            layoutSizeOffset = layoutSizeOffset,
                        )
                    }
                }
            } else {
                // no animation, clean up if needed
                removeInfoForKey(item.key)
            }
        }

        val accumulatedOffsetPerLane = IntArray(laneCount)
        if (shouldSetupAnimation && previousKeyToIndexMap != null && shouldRunItemAnimation) {
            if (movingInFromStartBound.isNotEmpty()) {
                movingInFromStartBound.sortByDescending { previousKeyToIndexMap.getIndex(it.key) }
                movingInFromStartBound.fastForEach { item ->
                    val accumulatedOffset =
                        accumulatedOffsetPerLane.updateAndReturnOffsetFor(item, isVertical)
                    val mainAxisOffset = layoutMinOffset - accumulatedOffset
                    initializeAnimation(item, mainAxisOffset, isVertical = isVertical)
                    startPlacementAnimationsIfNeeded(item)
                }
                accumulatedOffsetPerLane.fill(0)
            }
            if (movingInFromEndBound.isNotEmpty()) {
                movingInFromEndBound.sortBy { previousKeyToIndexMap.getIndex(it.key) }
                movingInFromEndBound.fastForEach { item ->
                    val accumulatedOffset =
                        accumulatedOffsetPerLane.updateAndReturnOffsetFor(item, isVertical)
                    val mainAxisOffset =
                        layoutMaxOffset + accumulatedOffset -
                            item.mainAxisSizeWithSpacings(isVertical)
                    initializeAnimation(item, mainAxisOffset, isVertical = isVertical)
                    startPlacementAnimationsIfNeeded(item)
                }
                accumulatedOffsetPerLane.fill(0)
            }
        }

        movingAwayKeys.forEach { key ->
            // found an item which was in our map previously but is not a part of the
            // positionedItems now
            // TODO(jossiwolf): In some cases, keyToItemInfoMap and movingAwayKeys can get out of
            //  sync. If that's the case, we can not play an animation in any case as the item is
            //  already gone (b/352482051). Follow-up: b/354695943
            val info = keyToItemInfoMap[key] ?: return@forEach
            val newIndex = keyIndexMap.getIndex(key)

            // it is possible that we are being remeasured with smaller laneCount. make sure
            // `lane` and `span` we remembered are not larger than the new max values.
            info.span = minOf(laneCount, info.span)
            info.lane = minOf(laneCount - info.span, info.lane)

            if (newIndex == -1) {
                var isProgress = false
                info.animations.forEachIndexed { index, animation ->
                    if (animation != null) {
                        if (animation.isDisappearanceAnimationInProgress) {
                            isProgress = true
                        } else if (animation.isDisappearanceAnimationFinished) {
                            animation.release()
                            info.animations[index] = null
                            disappearingItems.remove(animation)
                            displayingNode?.invalidateDraw()
                        } else {
                            if (animation.layer != null) {
                                animation.animateExitTransition()
                            }
                            if (animation.isDisappearanceAnimationInProgress) {
                                disappearingItems.add(animation)
                                displayingNode?.invalidateDraw()
                                isProgress = true
                            } else {
                                animation.release()
                                info.animations[index] = null
                            }
                        }
                    }
                }
                if (!isProgress) {
                    removeInfoForKey(key)
                }
            } else {
                val item =
                    itemProvider.getAndMeasure(
                        index = newIndex,
                        constraints = info.constraints!!,
                        lane = info.lane,
                        span = info.span,
                    )

                item.makeNonScrollable()
                // check if we have any active placement animation on the item
                val inProgress = info.animations.any { it?.isPlacementAnimationInProgress == true }
                if ((!inProgress && newIndex == previousKeyToIndexMap?.getIndex(key))) {
                    removeInfoForKey(key)
                } else {
                    // anytime we compose a new item, and we use it,
                    // we need to update our item info mapping
                    if (shouldSetupAnimation) {
                        info.updateAnimation(
                            positionedItem = item,
                            coroutineScope = coroutineScope,
                            graphicsContext = graphicsContext,
                            layoutMinOffset = layoutMinOffset,
                            layoutMaxOffset = layoutMaxOffset,
                            isVertical = isVertical,
                            reverseLayout = reverseLayout,
                            layoutDirection = layoutDirection,
                            crossAxisOffset = info.crossAxisOffset,
                        )
                    }
                    if (newIndex < firstVisibleIndex) {
                        movingAwayToStartBound.add(item)
                    } else {
                        movingAwayToEndBound.add(item)
                    }
                }
            }
        }

        applyScrollToDisappearingItems(consumedScroll)

        if (movingAwayToStartBound.isNotEmpty()) {
            movingAwayToStartBound.sortByDescending { keyIndexMap.getIndex(it.key) }
            movingAwayToStartBound.fastForEach { item ->
                val itemInfo = keyToItemInfoMap[item.key]!!
                val accumulatedOffset =
                    accumulatedOffsetPerLane.updateAndReturnOffsetFor(item, isVertical)
                val mainAxisOffset =
                    if (isLookingAhead) {
                        positionedItems.first().mainAxisOffset(isVertical)
                    } else {
                        itemInfo.layoutMinOffset
                    } - accumulatedOffset

                item.position(
                    horizontalAxisOffset = mainAxisOffset,
                    verticalAxisOffset = itemInfo.crossAxisOffset,
                    layoutWidth = layoutWidth,
                    layoutHeight = layoutHeight,
                )
                if (shouldSetupAnimation) {
                    startPlacementAnimationsIfNeeded(
                        item,
                        isMovingAway = true,
                        layoutSizeOffset = layoutSizeOffset,
                    )
                }
            }
            accumulatedOffsetPerLane.fill(0)
        }

        if (movingAwayToEndBound.isNotEmpty()) {
            movingAwayToEndBound.sortBy { keyIndexMap.getIndex(it.key) }
            movingAwayToEndBound.fastForEach { item ->
                val itemInfo = keyToItemInfoMap[item.key]!!
                val accumulatedOffset =
                    accumulatedOffsetPerLane.updateAndReturnOffsetFor(item, isVertical)
                val mainAxisOffset =
                    itemInfo.layoutMaxOffset - item.mainAxisSizeWithSpacings(isVertical) +
                        accumulatedOffset

                item.position(
                    horizontalAxisOffset = mainAxisOffset,
                    verticalAxisOffset = itemInfo.crossAxisOffset,
                    layoutWidth = layoutWidth,
                    layoutHeight = layoutHeight,
                )

                if (shouldSetupAnimation) {
                    startPlacementAnimationsIfNeeded(
                        item,
                        isMovingAway = true,
                        layoutSizeOffset = layoutSizeOffset,
                    )
                }
            }
        }

        // This adds the new items to the list of positioned items while keeping the index of
        // the positioned items sorted in ascending order.
        positionedItems.addAll(0, movingAwayToStartBound.apply { reverse() })
        positionedItems.addAll(movingAwayToEndBound)

        movingInFromStartBound.clear()
        movingInFromEndBound.clear()
        movingAwayToStartBound.clear()
        movingAwayToEndBound.clear()
        movingAwayKeys.clear()
    }

    @OptIn(ExperimentalFoundationApi::class)
    fun onBeforeMeasure(
        keyIndexMap: LazyLayoutKeyIndexMap,
        isVertical: Boolean,
        spaceBetweenItems: Int,
        beforeContentPadding: Int,
    ) {
        if (!ComposeFoundationFlags.isLazyLayoutItemAnimationEnterExitTransitionsEnabled) return
        ghostManager.onBeforeMeasure(
            previousKeyIndexMap = this.keyIndexMap,
            keyIndexMap = keyIndexMap,
            keyToItemInfoMap = keyToItemInfoMap,
            isVertical = isVertical,
            spaceBetweenItems = spaceBetweenItems,
            beforeContentPadding = beforeContentPadding,
        )
    }

    fun leadingGhostSpaceBefore(key: Any): Int = ghostManager.ghostSpaceForAnchor(key)

    inline fun consumeGhostAnimationsAtAnchor(
        anchorKey: Any,
        onGhostSpacing: (Int) -> Unit,
        crossinline onGhostAnimation: (StateBasedLazyLayoutItemAnimation) -> Unit,
    ) {
        ghostManager.consumeGhostAnimationsAtAnchor(
            keyToItemInfoMap = keyToItemInfoMap,
            anchorKey = anchorKey,
            onGhostSpacing = onGhostSpacing,
            onGhostAnimation = onGhostAnimation,
        )
    }

    @OptIn(ExperimentalFoundationApi::class)
    fun animatedBoundsSize(
        key: Any,
        placeableIndex: Int,
        placeable: Placeable,
        constraints: Constraints,
        canExpandWhenAppearing: Boolean,
    ): IntSize {
        if (!ComposeFoundationFlags.isLazyLayoutItemAnimationEnterExitTransitionsEnabled) {
            return UnspecifiedSize
        }
        val itemInfo = keyToItemInfoMap[key]
        val animatedSize =
            if (itemInfo != null) {
                val animation =
                    itemInfo.animations.getOrNull(placeableIndex)
                        as? StateBasedLazyLayoutItemAnimation
                animation?.animatedSize ?: UnspecifiedSize
            } else if (canExpandWhenAppearing && keyIndexMap?.getIndex(key) == -1) {
                val measuredSize = IntSize(placeable.width, placeable.height)
                placeable.parentData.specs
                    ?.enterTransition
                    ?.config
                    ?.changeSize
                    ?.size
                    ?.invoke(measuredSize) ?: UnspecifiedSize
            } else {
                UnspecifiedSize
            }
        return if (animatedSize == UnspecifiedSize) {
            UnspecifiedSize
        } else {
            constraints.constrain(animatedSize)
        }
    }

    private fun removeInfoForKey(key: Any) {
        keyToItemInfoMap.remove(key)?.animations?.forEach { it?.release() }
        ghostManager.removeGhost(key)
    }

    /**
     * Should be called when the animations are not needed for the next positions change, for
     * example when we snap to a new position.
     */
    fun reset() {
        releaseAnimations()
        ghostManager.clear()
        keyIndexMap = null
        firstVisibleIndex = -1
    }

    private fun releaseAnimations() {
        if (keyToItemInfoMap.isNotEmpty()) {
            keyToItemInfoMap.forEachValue {
                it.animations.forEach { animation -> animation?.release() }
            }
            keyToItemInfoMap.clear()
        }
        disappearingItems.fastForEach { it.release() }
        disappearingItems.clear()
    }

    private fun initializeAnimation(
        item: T,
        mainAxisOffset: Int,
        itemInfo: ItemInfo = keyToItemInfoMap[item.key]!!,
        isVertical: Boolean,
    ) {
        val firstPlaceableOffset = item.getOffset(0)

        val targetFirstPlaceableOffset =
            if (isVertical) {
                firstPlaceableOffset.copy(y = mainAxisOffset)
            } else {
                firstPlaceableOffset.copy(x = mainAxisOffset)
            }

        // initialize offsets
        itemInfo.animations.forEachIndexed { placeableIndex, animation ->
            if (animation != null) {
                val diffToFirstPlaceableOffset =
                    item.getOffset(placeableIndex) - firstPlaceableOffset
                animation.targetOffset = targetFirstPlaceableOffset + diffToFirstPlaceableOffset
            }
        }
    }

    /**
     * Starts placement animations for the placeables of [item] whose offset changed since the
     * previous pass. [layoutSizeOffset] is the part of the offset change caused purely by the
     * layout being resized (non-zero only in reverse layouts); it is not a visual movement and is
     * therefore excluded from the animated delta.
     */
    private fun startPlacementAnimationsIfNeeded(
        item: T,
        isMovingAway: Boolean = false,
        layoutSizeOffset: IntOffset = IntOffset.Zero,
    ) {
        val itemInfo = keyToItemInfoMap[item.key]!!
        itemInfo.animations.forEachIndexed { placeableIndex, animation ->
            if (animation != null) {
                val newTarget = item.getOffset(placeableIndex)
                val currentTarget = animation.targetOffset
                if (
                    currentTarget != LazyLayoutItemAnimation.NotInitialized &&
                        currentTarget != newTarget
                ) {
                    val delta = newTarget - currentTarget - layoutSizeOffset
                    if (delta != IntOffset.Zero) {
                        animation.animatePlacementDelta(delta, isMovingAway)
                    }
                }
                animation.targetOffset = newTarget
            }
        }
    }

    fun getAnimation(key: Any, placeableIndex: Int): LazyLayoutItemAnimation? =
        keyToItemInfoMap[key]?.animations?.getOrNull(placeableIndex)

    private fun IntArray.updateAndReturnOffsetFor(item: T, isVertical: Boolean): Int {
        val lane = item.lane
        val span = item.span
        var maxOffset = 0
        for (i in lane until lane + span) {
            this[i] += item.mainAxisSizeWithSpacings(isVertical)
            maxOffset = maxOf(maxOffset, this[i])
        }
        return maxOffset
    }

    val minSizeToFitDisappearingItems: IntSize
        get() {
            var size = IntSize.Zero
            disappearingItems.fastForEach {
                val layer = it.layer
                if (layer != null) {
                    val isGhost =
                        it is StateBasedLazyLayoutItemAnimation &&
                            (it.isPlacedAsGhost ||
                                ghostManager.containsAnimationAsUnplacedGhostAnimation(it))

                    val (width, height) =
                        if (isGhost) {
                            val ghostSize = it.animatedSize.takeOrElse { it.itemSize }
                            if (it.isVertical) {
                                IntSize(ghostSize.width, 0)
                            } else {
                                IntSize(0, ghostSize.height)
                            }
                        } else {
                            with(it.targetOffset) {
                                IntSize(x + layer.size.width, y + layer.size.height)
                            }
                        }
                    size = IntSize(maxOf(size.width, width), maxOf(size.height, height))
                }
            }
            return size
        }

    fun Density.calculateArrangedGhostBlockOffset(
        blockSize: Int,
        mainAxisLayoutSize: Int,
        verticalArrangement: Arrangement.Vertical,
    ) =
        with(ghostManager) {
            calculateArrangedGhostBlockOffset(
                blockSize = blockSize,
                mainAxisLayoutSize = mainAxisLayoutSize,
                verticalArrangement = verticalArrangement,
            )
        }

    fun Density.calculateArrangedGhostBlockOffset(
        blockSize: Int,
        mainAxisLayoutSize: Int,
        horizontalArrangement: Arrangement.Horizontal,
    ) =
        with(ghostManager) {
            calculateArrangedGhostBlockOffset(
                blockSize = blockSize,
                mainAxisLayoutSize = mainAxisLayoutSize,
                horizontalArrangement = horizontalArrangement,
            )
        }

    fun previousFirstTrailingGhostOffset(isVertical: Boolean) =
        ghostManager.previousFirstTrailingGhostOffset(
            keyToItemInfoMap,
            isVertical,
        )

    private val T.hasAnimations: Boolean
        get() {
            repeat(placeablesCount) { index ->
                getParentData(index).specs?.let {
                    // found at least one
                    return true
                }
            }
            return false
        }

    private fun LazyLayoutMeasuredItem.mainAxisOffset(isVertical: Boolean) =
        getOffset(0).let { if (isVertical) it.y else it.x }

    private fun LazyLayoutMeasuredItem.crossAxisOffset(isVertical: Boolean) =
        getOffset(0).let { if (!isVertical) it.y else it.x }

    internal inner class ItemInfo {
        /**
         * This array will have the same amount of elements as there are placeables on the item. If
         * the element is not null this means there are specs associated with the given placeable.
         */
        var animations = EmptyArray
            private set

        inline fun forEachAnimation(crossinline block: (LazyLayoutItemAnimation) -> Unit) {
            animations.forEach { if (it != null) block(it) }
        }

        inline fun forEachStateBasedItemAnimation(
            crossinline block: (StateBasedLazyLayoutItemAnimation) -> Unit
        ) = forEachAnimation {
            if (it is StateBasedLazyLayoutItemAnimation) block(it)
        }

        fun canBecomeGhost(
            isVertical: Boolean,
            spaceBetweenItems: Int,
            viewportStartOffset: Int,
        ): Boolean = animations.any { animation ->
            animation is StateBasedLazyLayoutItemAnimation &&
                animation.layer != null &&
                animation.targetOffset != LazyLayoutItemAnimation.NotInitialized &&
                animation.doesExitChangeMainAxisSize &&
                animation.targetOffset.run {
                    if (isVertical) y else x
                } +
                    animation.animatedSize
                        .takeOrElse { animation.itemSize }
                        .run {
                            if (isVertical) height else width
                        } +
                    spaceBetweenItems > viewportStartOffset
        }

        var constraints: Constraints? = null
        var crossAxisOffset: Int = 0
        var lane: Int = 0
        var span: Int = 1

        private val isRunningPlacement
            get() = animations.any { it?.isRunningMovingAwayAnimation == true }

        var layoutMinOffset = 0
            private set

        var layoutMaxOffset = 0
            private set

        fun updateAnimation(
            positionedItem: T,
            coroutineScope: CoroutineScope,
            graphicsContext: GraphicsContext,
            layoutMinOffset: Int,
            layoutMaxOffset: Int,
            isVertical: Boolean,
            reverseLayout: Boolean,
            layoutDirection: LayoutDirection,
            crossAxisOffset: Int = positionedItem.crossAxisOffset(isVertical),
        ) {
            if (!isRunningPlacement) {
                this.layoutMinOffset = layoutMinOffset
                this.layoutMaxOffset = layoutMaxOffset
            }
            for (i in positionedItem.placeablesCount until animations.size) {
                animations[i]?.release()
            }
            if (animations.size != positionedItem.placeablesCount) {
                animations = animations.copyOf(positionedItem.placeablesCount)
            }
            constraints = positionedItem.constraints
            this.crossAxisOffset = crossAxisOffset
            lane = positionedItem.lane
            span = positionedItem.span
            repeat(positionedItem.placeablesCount) { index ->
                val specs = positionedItem.getParentData(index).specs
                if (specs == null) {
                    animations[index]?.release()
                    animations[index] = null
                } else {
                    val animation =
                        animations[index]
                            ?: LazyLayoutItemAnimation(
                                    coroutineScope = coroutineScope,
                                    graphicsContext = graphicsContext,
                                    // until b/329417380 is fixed we have to trigger any
                                    // invalidation in
                                    // order for the layer properties change to be applied:
                                    onLayerPropertyChanged = { displayingNode?.invalidateDraw() },
                                )
                                .also { animations[index] = it }
                    animation.enterTransition = specs.enterTransition
                    animation.exitTransition = specs.exitTransition
                    animation.placementSpec = specs.placementSpec
                    when (animation) {
                        is BooleanBasedLazyLayoutItemAnimation -> Unit
                        is StateBasedLazyLayoutItemAnimation -> {
                            val placeable = positionedItem.placeables[index]
                            animation.itemSize = IntSize(placeable.width, placeable.height)
                            animation.crossAxisHorizontalAlignment =
                                positionedItem.crossAxisHorizontalAlignment
                            animation.crossAxisVerticalAlignment =
                                positionedItem.crossAxisVerticalAlignment
                        }
                    }
                    animation.layoutDirection = layoutDirection
                    animation.reverseLayout = reverseLayout
                    animation.isVertical = isVertical
                }
            }
        }
    }

    fun applyScrollToDisappearingItems(delta: Int) {
        if (delta == 0 || disappearingItems.isEmpty()) return
        disappearingItems.fastForEach { it.applyScrollOffset(delta) }
        displayingNode?.invalidateDraw()
    }

    fun DrawScope.onDrawDisappearingItems() {
        disappearingItems.fastForEach {
            val layer = it.layer ?: return@fastForEach
            if (ghostManager.containsAnimationAsUnplacedGhostAnimation(it)) return@fastForEach
            if (it.isDisappearanceAnimationFinished) return@fastForEach
            val x = it.placementOffset.x.toFloat()
            val y = it.placementOffset.y.toFloat()
            translate(x - layer.topLeft.x.toFloat(), y - layer.topLeft.y.toFloat()) {
                drawLayer(layer)
            }
        }
    }
}

private val Any?.specs
    get() = this as? LazyLayoutAnimationSpecsNode

private val EmptyArray = emptyArray<LazyLayoutItemAnimation?>()
