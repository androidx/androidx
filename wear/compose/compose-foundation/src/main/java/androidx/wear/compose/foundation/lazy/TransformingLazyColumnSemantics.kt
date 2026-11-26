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

import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.getScrollViewportLength
import androidx.compose.ui.semantics.indexForKey
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.scrollToIndex
import androidx.compose.ui.semantics.verticalScrollAxisRange
import kotlinx.coroutines.launch

internal fun Modifier.lazyLayoutSemantics(
    itemProviderLambda: () -> LazyLayoutItemProvider,
    state: TransformingLazyColumnState,
    userScrollEnabled: Boolean,
    reverseScrolling: Boolean,
): Modifier =
    this then
        LazyLayoutSemanticsModifierElement(
            itemProviderLambda = itemProviderLambda,
            state = state,
            userScrollEnabled = userScrollEnabled,
            reverseScrolling = reverseScrolling,
        )

private class LazyLayoutSemanticsModifierElement(
    val itemProviderLambda: () -> LazyLayoutItemProvider,
    val state: TransformingLazyColumnState,
    val userScrollEnabled: Boolean,
    val reverseScrolling: Boolean,
) : ModifierNodeElement<LazyLayoutSemanticsModifierNode>() {
    override fun create(): LazyLayoutSemanticsModifierNode =
        LazyLayoutSemanticsModifierNode(
            itemProviderLambda = itemProviderLambda,
            state = state,
            userScrollEnabled = userScrollEnabled,
            reverseScrolling = reverseScrolling,
        )

    override fun update(node: LazyLayoutSemanticsModifierNode) {
        node.update(
            itemProviderLambda = itemProviderLambda,
            state = state,
            userScrollEnabled = userScrollEnabled,
            reverseScrolling = reverseScrolling,
        )
    }

    override fun InspectorInfo.inspectableProperties() {
        // Not a public modifier.
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LazyLayoutSemanticsModifierElement) return false

        if (itemProviderLambda !== other.itemProviderLambda) return false
        if (state != other.state) return false
        if (userScrollEnabled != other.userScrollEnabled) return false
        if (reverseScrolling != other.reverseScrolling) return false

        return true
    }

    override fun hashCode(): Int {
        var result = itemProviderLambda.hashCode()
        result = 31 * result + state.hashCode()
        result = 31 * result + userScrollEnabled.hashCode()
        result = 31 * result + reverseScrolling.hashCode()
        return result
    }
}

private class LazyLayoutSemanticsModifierNode(
    private var itemProviderLambda: () -> LazyLayoutItemProvider,
    private var state: TransformingLazyColumnState,
    private var userScrollEnabled: Boolean,
    private var reverseScrolling: Boolean,
) : Modifier.Node(), SemanticsModifierNode {

    override val shouldAutoInvalidate: Boolean
        get() = false

    private val scrollOffset: Float
        get() =
            with(state.layoutInfoState.value) {
                    if (!canScrollForward) {
                        return@with maxScrollOffset
                    }
                    if (!canScrollBackward) {
                        return@with 0f
                    }

                    (visibleItemsAverageHeight + itemSpacing) * anchorItemIndex +
                        anchorItemScrollOffset
                }
                .toFloat()
                .coerceAtLeast(0f)

    private val maxScrollOffset: Float
        get() =
            state.layoutInfoState.value
                .let {
                    if (it.visibleItems.isEmpty()) {
                        return@let 0
                    }
                    it.visibleItemsAverageHeight * it.totalItemsCount +
                        it.itemSpacing * (it.totalItemsCount - 1)
                }
                .toFloat()

    private val collectionInfo
        get() = CollectionInfo(rowCount = state.itemsCount, columnCount = 1)

    private lateinit var scrollAxisRange: ScrollAxisRange

    private val indexForKeyMapping: (Any) -> Int = { needle ->
        val itemProvider = itemProviderLambda()
        var result = -1
        for (index in 0 until itemProvider.itemCount) {
            if (itemProvider.getKey(index) == needle) {
                result = index
                break
            }
        }
        result
    }

    private var scrollToIndexAction: ((Int) -> Boolean)? = null

    init {
        updateCachedSemanticsValues()
    }

    fun update(
        itemProviderLambda: () -> LazyLayoutItemProvider,
        state: TransformingLazyColumnState,
        userScrollEnabled: Boolean,
        reverseScrolling: Boolean,
    ) {
        // itemProviderLambda is only read lazily, so we don't need to invalidate
        // semantics if it changes.
        this.itemProviderLambda = itemProviderLambda

        var shouldInvalidate = false
        // collectionInfo is read eagerly in applySemantics(), so changing state must invalidate
        // semantics to refresh collectionInfo and its snapshot observation.
        if (this.state != state) {
            this.state = state
            shouldInvalidate = true
        }

        // These values are used to build different cached values. If they change, we need to
        // rebuild the cache.
        if (
            this.userScrollEnabled != userScrollEnabled || this.reverseScrolling != reverseScrolling
        ) {
            this.userScrollEnabled = userScrollEnabled
            this.reverseScrolling = reverseScrolling
            updateCachedSemanticsValues()
            shouldInvalidate = true
        }

        if (shouldInvalidate) {
            invalidateSemantics()
        }
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        isTraversalGroup = true
        indexForKey(indexForKeyMapping)

        verticalScrollAxisRange = scrollAxisRange

        scrollToIndexAction?.let { scrollToIndex(action = it) }

        getScrollViewportLength {
            state.layoutInfoState.value.let {
                (it.viewportSize.height - it.beforeContentPadding - it.afterContentPadding)
                    .toFloat()
            }
        }

        collectionInfo = this@LazyLayoutSemanticsModifierNode.collectionInfo
    }

    private fun updateCachedSemanticsValues() {
        scrollAxisRange =
            ScrollAxisRange(
                value = { scrollOffset },
                maxValue = { maxScrollOffset },
                reverseScrolling = reverseScrolling,
            )

        scrollToIndexAction =
            if (userScrollEnabled) {
                { index ->
                    coroutineScope.launch { state.scrollToItem(index) }
                    true
                }
            } else {
                null
            }
    }
}
