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

package androidx.compose.foundation.lazy.layout

import androidx.collection.MutableScatterMap
import androidx.collection.mutableScatterMapOf
import androidx.collection.mutableScatterSetOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastForEachIndexed
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.contract

/** Tracks deleted items still shrinking ("ghosts") so layout reserves their collapsing space. */
internal class AnimationGhostManager<T : LazyLayoutMeasuredItem> {
    internal object TrailingGhostAnchor

    internal class Ghost(val key: Any, var anchorKey: Any, var order: Int) {
        var mainAxisSize = 0
        var spacing = 0
    }

    private val ghosts = mutableListOf<Ghost>()

    val hasGhosts
        get() = ghosts.isNotEmpty()

    private val anchorKeyToGhostSpace = mutableScatterMapOf<Any, Int>()

    private val unplacedGhostAnimations = mutableScatterSetOf<StateBasedLazyLayoutItemAnimation>()

    private var firstTrailingGhostKey: Any? = null

    val hasTrailingGhosts
        get() = firstTrailingGhostKey != null

    val trailingGhostSpace
        get() = ghostSpaceForAnchor(TrailingGhostAnchor)

    // Lazily allocated reusable scratch arrays for single-block Arrangement.arrange calls.
    private var _sizeToArrange: IntArray? = null
    private val sizeToArrange: IntArray
        get() = _sizeToArrange ?: IntArray(1).also { _sizeToArrange = it }

    private var _arrangedOffset: IntArray? = null
    private val arrangedOffset: IntArray
        get() = _arrangedOffset ?: IntArray(1).also { _arrangedOffset = it }

    fun onBeforeMeasure(
        previousKeyIndexMap: LazyLayoutKeyIndexMap?,
        keyIndexMap: LazyLayoutKeyIndexMap,
        keyToItemInfoMap: MutableScatterMap<Any, LazyLayoutItemAnimator<T>.ItemInfo>,
        isVertical: Boolean,
        spaceBetweenItems: Int,
        beforeContentPadding: Int,
    ) {
        anchorKeyToGhostSpace.clear()
        unplacedGhostAnimations.clear()
        firstTrailingGhostKey = null

        if (previousKeyIndexMap != null && previousKeyIndexMap !== keyIndexMap) {
            ghosts.fastForEachIndexed { index, ghost ->
                ghost.order =
                    if (ghost.anchorKey === TrailingGhostAnchor) {
                        Int.MAX_VALUE - ghosts.size + index
                    } else {
                        previousKeyIndexMap.getIndex(ghost.anchorKey) * 2 - 1
                    }
            }
            ghosts.fastForEachReversedIndexed { index, ghost ->
                if (
                    !ghost.tryUpdateAnchor(
                        previousKeyIndexMap = previousKeyIndexMap,
                        keyIndexMap = keyIndexMap,
                    )
                ) {
                    ghost.notifyAnimationsOfFinalPlacement(keyToItemInfoMap)
                    ghosts.removeAt(index)
                }
            }
            ghosts.addNewlyRemovedItems(
                previousKeyIndexMap = previousKeyIndexMap,
                keyIndexMap = keyIndexMap,
                keyToItemInfoMap = keyToItemInfoMap,
                isVertical = isVertical,
                spaceBetweenItems = spaceBetweenItems,
                beforeContentPadding = beforeContentPadding,
            )
            ghosts.sortBy { it.order }
        }

        if (ghosts.isEmpty()) return

        ghosts.fastForEach {
            it.mainAxisSize = 0
            it.spacing = 0
        }

        keyToItemInfoMap.forEachGhostItemInfo { itemInfo ->
            mainAxisSize = itemInfo.deriveMainAxisSizeFromAnimations(isVertical)
            spacing = spaceBetweenItems
        }

        ghosts.fastForEachReversedIndexed { index, ghost ->
            val ghostWasAddedBackToDataSet = keyIndexMap.getIndex(ghost.key) != -1
            val ghostHasFullyShrunk = ghost.mainAxisSize == 0
            if (ghostWasAddedBackToDataSet || ghostHasFullyShrunk) {
                ghost.notifyAnimationsOfFinalPlacement(keyToItemInfoMap)
                ghosts.removeAt(index)
            }
        }

        recalculateAnchorGhostSpace()

        keyToItemInfoMap.forEachGhostItemInfo { itemInfo ->
            itemInfo.forEachStateBasedItemAnimation { unplacedGhostAnimations.add(it) }
        }
    }

    fun removeGhost(key: Any) {
        if (ghosts.isEmpty()) return
        if (ghosts.removeAll { it.key == key }) {
            recalculateAnchorGhostSpace()
        }
    }

    private fun recalculateAnchorGhostSpace() {
        anchorKeyToGhostSpace.clear()
        firstTrailingGhostKey = null
        ghosts.fastForEach { ghost ->
            val isFirstTrailingGhost =
                ghost.anchorKey === TrailingGhostAnchor && firstTrailingGhostKey == null
            if (isFirstTrailingGhost) {
                firstTrailingGhostKey = ghost.key
            }
            val spacing = if (isFirstTrailingGhost) 0 else ghost.spacing
            anchorKeyToGhostSpace[ghost.anchorKey] =
                ghostSpaceForAnchor(ghost.anchorKey) +
                    (ghost.mainAxisSize + spacing).coerceAtLeast(0)
        }
    }

    /**
     * The main axis space to reserve for the ghosts anchored to [anchorKey], including their
     * spacing. It is 0 when no ghosts are anchored to [anchorKey].
     */
    fun ghostSpaceForAnchor(anchorKey: Any): Int =
        if (anchorKeyToGhostSpace.isEmpty()) 0 else anchorKeyToGhostSpace.getOrDefault(anchorKey, 0)

    private inline fun MutableScatterMap<Any, LazyLayoutItemAnimator<T>.ItemInfo>
        .forEachGhostItemInfo(block: Ghost.(LazyLayoutItemAnimator<T>.ItemInfo) -> Unit) {
        ghosts.fastForEach { ghost ->
            val ghostItemInfo = this[ghost.key]
            if (ghostItemInfo != null) {
                ghost.block(ghostItemInfo)
            }
        }
    }

    fun clear() {
        ghosts.clear()
        anchorKeyToGhostSpace.clear()
        unplacedGhostAnimations.clear()
        firstTrailingGhostKey = null
    }

    inline fun consumeGhostAnimationsAtAnchor(
        keyToItemInfoMap: MutableScatterMap<Any, LazyLayoutItemAnimator<T>.ItemInfo>,
        anchorKey: Any,
        onGhostSpacing: (Int) -> Unit,
        crossinline onGhostAnimation: (StateBasedLazyLayoutItemAnimation) -> Unit,
    ) {
        val isTrailing = anchorKey === TrailingGhostAnchor
        var isFirst = true
        keyToItemInfoMap.forEachGhostItemInfo { itemInfo ->
            if (this.anchorKey == anchorKey) {
                if (isTrailing && !isFirst) {
                    onGhostSpacing(spacing)
                }
                itemInfo.forEachStateBasedItemAnimation {
                    unplacedGhostAnimations.remove(it)
                    onGhostAnimation(it)
                }
                if (!isTrailing) {
                    onGhostSpacing(spacing)
                }
                isFirst = false
            }
        }
    }

    fun containsAnimationAsUnplacedGhostAnimation(animation: LazyLayoutItemAnimation) =
        animation is StateBasedLazyLayoutItemAnimation && animation in unplacedGhostAnimations

    internal fun previousFirstTrailingGhostOffset(
        keyToItemInfoMap: MutableScatterMap<Any, LazyLayoutItemAnimator<T>.ItemInfo>,
        isVertical: Boolean,
    ): Int {
        val key = firstTrailingGhostKey ?: return 0
        var offset = 0
        var isFound = false
        keyToItemInfoMap[key]?.forEachStateBasedItemAnimation {
            if (!isFound && it.targetOffset != LazyLayoutItemAnimation.NotInitialized) {
                offset = if (isVertical) it.targetOffset.y else it.targetOffset.x
                isFound = true
            }
        }
        return offset
    }

    internal fun Density.calculateArrangedGhostBlockOffset(
        blockSize: Int,
        mainAxisLayoutSize: Int,
        verticalArrangement: Arrangement.Vertical,
    ): Int {
        val sizes = sizeToArrange
        val positions = arrangedOffset
        sizes[0] = blockSize
        with(verticalArrangement) {
            arrange(
                totalSize = mainAxisLayoutSize,
                sizes = sizes,
                outPositions = positions,
            )
        }
        return positions[0]
    }

    internal fun Density.calculateArrangedGhostBlockOffset(
        blockSize: Int,
        mainAxisLayoutSize: Int,
        horizontalArrangement: Arrangement.Horizontal,
    ): Int {
        val sizes = sizeToArrange
        val positions = arrangedOffset
        sizes[0] = blockSize
        with(horizontalArrangement) {
            arrange(
                totalSize = mainAxisLayoutSize,
                sizes = sizes,
                layoutDirection = LayoutDirection.Ltr,
                outPositions = positions,
            )
        }
        return positions[0]
    }

    private companion object {
        fun LazyLayoutKeyIndexMap.keyExists(key: Any) = getIndex(key) != -1

        fun <T : LazyLayoutMeasuredItem> MutableList<Ghost>.addNewlyRemovedItems(
            previousKeyIndexMap: LazyLayoutKeyIndexMap,
            keyIndexMap: LazyLayoutKeyIndexMap,
            keyToItemInfoMap: MutableScatterMap<Any, LazyLayoutItemAnimator<T>.ItemInfo>,
            isVertical: Boolean,
            spaceBetweenItems: Int,
            beforeContentPadding: Int,
        ) {
            keyToItemInfoMap.forEach { key, itemInfo ->
                val previousIndex = previousKeyIndexMap.getIndex(key)
                if (previousIndex != -1 && keyIndexMap.getIndex(key) == -1) {
                    val anchorKey =
                        findAnchor(
                            index = previousIndex + 1,
                            previousKeyIndexMap = previousKeyIndexMap,
                            keyIndexMap = keyIndexMap,
                        )
                    val viewportStartOffset =
                        if (anchorKey === TrailingGhostAnchor) -beforeContentPadding else 0
                    if (
                        itemInfo.canBecomeGhost(
                            isVertical = isVertical,
                            spaceBetweenItems = spaceBetweenItems,
                            viewportStartOffset = viewportStartOffset,
                        )
                    ) {
                        add(Ghost(key = key, anchorKey = anchorKey, order = previousIndex * 2))
                    }
                }
            }
        }

        fun <T : LazyLayoutMeasuredItem> LazyLayoutItemAnimator<T>.ItemInfo
            .deriveMainAxisSizeFromAnimations(isVertical: Boolean): Int {
            var size = 0
            forEachStateBasedItemAnimation {
                if (!it.isDisappearanceAnimationFinished) {
                    val itemSize = it.animatedSize.takeOrElse { it.itemSize }
                    size += if (isVertical) itemSize.height else itemSize.width
                }
            }
            return size
        }

        fun <T : LazyLayoutMeasuredItem> Ghost.notifyAnimationsOfFinalPlacement(
            keyToItemInfoMap: MutableScatterMap<Any, LazyLayoutItemAnimator<T>.ItemInfo>
        ) {
            keyToItemInfoMap[key]?.forEachStateBasedItemAnimation {
                it.stopPlacingAsGhostAndUpdateLayer()
            }
        }

        fun Ghost.tryUpdateAnchor(
            previousKeyIndexMap: LazyLayoutKeyIndexMap,
            keyIndexMap: LazyLayoutKeyIndexMap,
        ): Boolean {
            if (anchorKey === TrailingGhostAnchor) return true
            val previousAnchorIndex = previousKeyIndexMap.getIndex(anchorKey)
            val newAnchorKey =
                when {
                    previousAnchorIndex == -1 -> null
                    keyIndexMap.keyExists(anchorKey) -> anchorKey
                    else ->
                        findAnchor(
                            index = previousAnchorIndex + 1,
                            previousKeyIndexMap = previousKeyIndexMap,
                            keyIndexMap = keyIndexMap,
                        )
                }
            return if (newAnchorKey == null) {
                false
            } else {
                anchorKey = newAnchorKey
                true
            }
        }

        fun findAnchor(
            index: Int,
            previousKeyIndexMap: LazyLayoutKeyIndexMap,
            keyIndexMap: LazyLayoutKeyIndexMap,
        ): Any {
            var i = index
            while (true) {
                val anchorKeyInPreviousMeasure = previousKeyIndexMap.getKey(i) ?: break
                val anchorExistsInCurrentMeasure = keyIndexMap.keyExists(anchorKeyInPreviousMeasure)
                if (anchorExistsInCurrentMeasure) return anchorKeyInPreviousMeasure
                i++
            }
            return TrailingGhostAnchor
        }
    }
}

@Suppress("BanInlineOptIn")
@OptIn(ExperimentalContracts::class)
private inline fun <T> List<T>.fastForEachReversedIndexed(action: (Int, T) -> Unit) {
    contract { callsInPlace(action) }
    for (index in indices.reversed()) {
        val item = get(index)
        action(index, item)
    }
}
