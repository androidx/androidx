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
import androidx.compose.ui.util.fastForEach
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.contract

internal class GhostManager<T : LazyLayoutMeasuredItem> {
    internal class Ghost(val key: Any, var anchorKey: Any, var order: Int) {
        var mainAxisSize = 0
        var spacing = 0
    }

    private val ghosts = mutableListOf<Ghost>()

    val hasGhosts
        get() = ghosts.isNotEmpty()

    private val anchorGapMap = mutableScatterMapOf<Any, Int>()

    private val unplacedGhostAnimations = mutableScatterSetOf<StateBasedLazyLayoutItemAnimation>()

    fun onBeforeMeasure(
        previousKeyIndexMap: LazyLayoutKeyIndexMap?,
        keyIndexMap: LazyLayoutKeyIndexMap,
        keyToItemInfoMap: MutableScatterMap<Any, LazyLayoutItemAnimator<T>.ItemInfo>,
        isVertical: Boolean,
        spaceBetweenItems: Int,
    ) {
        anchorGapMap.clear()
        unplacedGhostAnimations.clear()

        if (previousKeyIndexMap != null && previousKeyIndexMap !== keyIndexMap) {
            ghosts.fastForEach { ghost ->
                ghost.order = previousKeyIndexMap.getIndex(ghost.anchorKey) * 2 - 1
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

        ghosts.fastForEach { ghost ->
            anchorGapMap[ghost.anchorKey] =
                anchorGapForKey(ghost.anchorKey) + ghost.mainAxisSize + ghost.spacing
        }

        keyToItemInfoMap.forEachGhostItemInfo { itemInfo ->
            itemInfo.forEachStateBasedItemAnimation { unplacedGhostAnimations.add(it) }
        }
    }

    /**
     * The main axis space to reserve before the item with the given [key] for the ghosts anchored
     * to it, including their spacing. It is 0 when no ghosts are anchored to the item.
     */
    fun anchorGapForKey(key: Any): Int =
        if (anchorGapMap.isEmpty()) 0 else anchorGapMap.getOrDefault(key, 0)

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
        anchorGapMap.clear()
        unplacedGhostAnimations.clear()
    }

    inline fun removeUnplacedGhostAnimationsAtAnchor(
        keyToItemInfoMap: MutableScatterMap<Any, LazyLayoutItemAnimator<T>.ItemInfo>,
        anchorKey: Any,
        onGhostSpacing: (Int) -> Unit,
        crossinline onUnplaceAnimationRemoved: (StateBasedLazyLayoutItemAnimation) -> Unit,
    ) {
        keyToItemInfoMap.forEachGhostItemInfo { itemInfo ->
            if (this.anchorKey == anchorKey) {
                itemInfo.forEachStateBasedItemAnimation {
                    unplacedGhostAnimations.remove(it)
                    onUnplaceAnimationRemoved(it)
                }
                onGhostSpacing(spacing)
            }
        }
    }

    fun containsAnimationAsUnplacedGhostAnimation(animation: LazyLayoutItemAnimation) =
        animation is StateBasedLazyLayoutItemAnimation && animation in unplacedGhostAnimations

    private companion object {
        fun LazyLayoutKeyIndexMap.keyExists(key: Any) = getIndex(key) != -1

        fun <T : LazyLayoutMeasuredItem> MutableList<Ghost>.addNewlyRemovedItems(
            previousKeyIndexMap: LazyLayoutKeyIndexMap,
            keyIndexMap: LazyLayoutKeyIndexMap,
            keyToItemInfoMap: MutableScatterMap<Any, LazyLayoutItemAnimator<T>.ItemInfo>,
            isVertical: Boolean,
            spaceBetweenItems: Int,
        ) {
            keyToItemInfoMap.forEach { key, itemInfo ->
                val previousIndex = previousKeyIndexMap.getIndex(key)
                if (
                    previousIndex != -1 &&
                        keyIndexMap.getIndex(key) == -1 &&
                        itemInfo.canBecomeGhost(
                            isVertical = isVertical,
                            spaceBetweenItems = spaceBetweenItems,
                        )
                ) {
                    val anchorKey: Any? =
                        findAnchor(
                            index = previousIndex + 1,
                            previousKeyIndexMap = previousKeyIndexMap,
                            keyIndexMap = keyIndexMap,
                        )
                    if (anchorKey != null) add(Ghost(key, anchorKey, order = previousIndex * 2))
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
        ): Any? {
            var i = index
            while (true) {
                val anchorKeyInPreviousMeasure = previousKeyIndexMap.getKey(i) ?: break
                val anchorExistsInCurrentMeasure = keyIndexMap.keyExists(anchorKeyInPreviousMeasure)
                if (anchorExistsInCurrentMeasure) return anchorKeyInPreviousMeasure
                i++
            }
            return null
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
