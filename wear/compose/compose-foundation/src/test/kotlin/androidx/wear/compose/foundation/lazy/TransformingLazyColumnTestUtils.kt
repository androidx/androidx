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

package androidx.wear.compose.foundation.lazy

import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineScope

internal class EmptyPlaceable(
    width: Int,
    height: Int,
    val transformedHeight: ((Int, TransformingLazyColumnItemScrollProgress) -> Int)? = null,
    val minimumTopContentPadding: Dp? = null,
    val minimumBottomContentPadding: Dp? = null,
) : Placeable() {
    init {
        measuredSize = IntSize(width = width, height = height)
    }

    override fun get(alignmentLine: AlignmentLine): Int = AlignmentLine.Unspecified

    override fun placeAt(
        position: IntOffset,
        zIndex: Float,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) {}

    override val parentData: Any?
        get() =
            if (
                transformedHeight != null ||
                    minimumTopContentPadding != null ||
                    minimumBottomContentPadding != null
            ) {
                TransformingLazyColumnParentData(
                    heightProvider = transformedHeight,
                    minimumTopContentPadding = minimumTopContentPadding,
                    minimumBottomContentPadding = minimumBottomContentPadding,
                )
            } else {
                null
            }
}

internal fun createTestMeasureResult(
    visibleItems: List<TransformingLazyColumnVisibleItemInfo> = emptyList(),
    width: Int = 100,
    height: Int = 100,
    totalItemsCount: Int = visibleItems.size,
    itemSpacing: Int = 0,
    beforeContentPadding: Int = 0,
    afterContentPadding: Int = 0,
    canScrollForward: Boolean = false,
    canScrollBackward: Boolean = false,
    reverseLayout: Boolean = false,
    alignmentLines: Map<AlignmentLine, Int> = emptyMap(),
    anchorItemIndex: Int = 0,
    anchorItemScrollOffset: Int = 0,
    lastMeasuredItemHeight: Int = 0,
    onPlaceChildren: () -> Unit = {},
): TransformingLazyColumnMeasureResult =
    TransformingLazyColumnMeasureResult(
        measureResult =
            object : MeasureResult {
                override val width: Int = width
                override val height: Int = height
                override val alignmentLines: Map<AlignmentLine, Int> = alignmentLines

                override fun placeChildren() {
                    onPlaceChildren()
                }
            },
        anchorItemKey = anchorItemIndex,
        anchorItemIndex = anchorItemIndex,
        anchorItemScrollOffset = anchorItemScrollOffset,
        lastMeasuredItemHeight = lastMeasuredItemHeight,
        coroutineScope = CoroutineScope(context = EmptyCoroutineContext),
        visibleItems = visibleItems,
        positionedItems = visibleItems,
        totalItemsCount = totalItemsCount,
        itemSpacing = itemSpacing,
        childConstraints = Constraints(),
        density = Density(density = 1f),
        beforeContentPadding = beforeContentPadding,
        afterContentPadding = afterContentPadding,
        canScrollForward = canScrollForward,
        canScrollBackward = canScrollBackward,
        reverseLayout = reverseLayout,
        consumedScroll = 0f,
    )
