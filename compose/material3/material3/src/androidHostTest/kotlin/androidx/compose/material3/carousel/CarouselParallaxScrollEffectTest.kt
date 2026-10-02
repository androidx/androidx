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

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.unit.LayoutDirection
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class CarouselParallaxScrollEffectTest {

    @Test
    fun unspecifiedItemOffset_returnsUnclippedRectAndZeroTranslation() {
        assertThat(maskRect(itemOffset = Offset.Unspecified)).isEqualTo(DefaultItemSize.toRect())
        assertThat(translation(itemOffset = Offset.Unspecified)).isEqualTo(Offset.Zero)
    }

    @Test
    fun emptyItemSize_returnsEmptyRectAndZeroTranslation() {
        val offset = Offset(10f, 10f)

        assertThat(maskRect(itemOffset = offset, itemSize = Size.Zero)).isEqualTo(Rect.Zero)
        assertThat(translation(itemOffset = offset, itemSize = Size.Zero)).isEqualTo(Offset.Zero)
    }

    @Test
    fun unspecifiedViewportSize_returnsUnclippedRectAndZeroTranslation() {
        val offset = Offset(-50f, 0f)

        assertThat(maskRect(itemOffset = offset, viewportSize = Size.Unspecified))
            .isEqualTo(DefaultItemSize.toRect())
        assertThat(translation(itemOffset = offset, viewportSize = Size.Unspecified))
            .isEqualTo(Offset.Zero)
    }

    @Test
    fun emptyViewportSize_returnsUnclippedRectAndZeroTranslation() {
        val offset = Offset(-50f, 0f)

        assertThat(maskRect(itemOffset = offset, viewportSize = Size.Zero))
            .isEqualTo(DefaultItemSize.toRect())
        assertThat(translation(itemOffset = offset, viewportSize = Size.Zero))
            .isEqualTo(Offset.Zero)
    }

    @Test
    fun itemFullyInsideViewport_returnsUnclippedRectAndZeroTranslation() {
        val offset = Offset(50f, 0f)

        assertThat(maskRect(itemOffset = offset)).isEqualTo(DefaultItemSize.toRect())
        assertThat(translation(itemOffset = offset)).isEqualTo(Offset.Zero)
    }

    @Test
    fun horizontalOverflowStart_ltr_clipsLeftAndTranslatesRight() {
        val offset = Offset(-50f, 0f)
        val maskRect = maskRect(itemOffset = offset)
        val translation = translation(itemOffset = offset)

        assertThat(maskRect.left).isGreaterThan(0f)
        assertThat(maskRect.right).isEqualTo(DefaultItemSize.width)
        assertThat(translation.x).isGreaterThan(0f)
        assertThat(translation.y).isEqualTo(0f)
    }

    @Test
    fun horizontalOverflowEnd_ltr_clipsRightAndTranslatesLeft() {
        val offset = Offset(250f, 0f)
        val maskRect = maskRect(itemOffset = offset)
        val translation = translation(itemOffset = offset)

        assertThat(maskRect.left).isEqualTo(0f)
        assertThat(maskRect.right).isLessThan(DefaultItemSize.width)
        assertThat(translation.x).isLessThan(0f)
        assertThat(translation.y).isEqualTo(0f)
    }

    @Test
    fun horizontalOverflowEnd_rtl_mirrorsMaskAndTranslation() {
        val offset = Offset(250f, 0f)
        val ltrMaskRect = maskRect(itemOffset = offset, layoutDirection = LayoutDirection.Ltr)
        val ltrTranslation = translation(itemOffset = offset, layoutDirection = LayoutDirection.Ltr)
        val rtlMaskRect = maskRect(itemOffset = offset, layoutDirection = LayoutDirection.Rtl)
        val rtlTranslation = translation(itemOffset = offset, layoutDirection = LayoutDirection.Rtl)

        val ltrMaskInsetRight = DefaultItemSize.width - ltrMaskRect.right
        val rtlMaskInsetRight = DefaultItemSize.width - rtlMaskRect.right

        assertThat(rtlMaskRect.left).isWithin(1e-3f).of(ltrMaskInsetRight)
        assertThat(rtlMaskInsetRight).isEqualTo(0f)
        assertThat(rtlTranslation.x).isEqualTo(-ltrTranslation.x)
    }

    @Test
    fun horizontalOverflowStart_rtl_mirrorsMaskAndTranslation() {
        val offset = Offset(-50f, 0f)
        val ltrMaskRect = maskRect(itemOffset = offset, layoutDirection = LayoutDirection.Ltr)
        val ltrTranslation = translation(itemOffset = offset, layoutDirection = LayoutDirection.Ltr)
        val rtlMaskRect = maskRect(itemOffset = offset, layoutDirection = LayoutDirection.Rtl)
        val rtlTranslation = translation(itemOffset = offset, layoutDirection = LayoutDirection.Rtl)

        val rtlMaskInsetRight = DefaultItemSize.width - rtlMaskRect.right

        assertThat(rtlMaskRect.left).isEqualTo(0f)
        assertThat(rtlMaskInsetRight).isWithin(1e-3f).of(ltrMaskRect.left)
        assertThat(rtlTranslation.x).isEqualTo(-ltrTranslation.x)
    }

    @Test
    fun verticalOverflowTop_clipsTopAndTranslatesDown() {
        val offset = Offset(0f, -50f)
        val maskRect = maskRect(itemOffset = offset, viewportSize = DefaultVerticalViewportSize)
        val translation =
            translation(itemOffset = offset, viewportSize = DefaultVerticalViewportSize)

        assertThat(maskRect.top).isGreaterThan(0f)
        assertThat(maskRect.bottom).isEqualTo(DefaultItemSize.height)
        assertThat(translation.y).isGreaterThan(0f)
        assertThat(translation.x).isEqualTo(0f)
    }

    @Test
    fun verticalOverflowBottom_clipsBottomAndTranslatesUp() {
        val offset = Offset(0f, 250f)
        val maskRect = maskRect(itemOffset = offset, viewportSize = DefaultVerticalViewportSize)
        val translation =
            translation(itemOffset = offset, viewportSize = DefaultVerticalViewportSize)

        assertThat(maskRect.top).isEqualTo(0f)
        assertThat(maskRect.bottom).isLessThan(DefaultItemSize.height)
        assertThat(translation.y).isLessThan(0f)
        assertThat(translation.x).isEqualTo(0f)
    }

    @Test
    fun itemLargerThanViewport_horizontal_unclippedWhileCoveringViewportAndContinuousAtEdges() {
        val itemSize = Size(600f, 200f)

        // Covering the entire viewport (overflowing both start and end): [-200f, 0f]
        for (offsetX in listOf(0f, -100f, -200f)) {
            val offset = Offset(offsetX, 0f)
            assertThat(maskRect(itemOffset = offset, itemSize = itemSize))
                .isEqualTo(itemSize.toRect())
            assertThat(translation(itemOffset = offset, itemSize = itemSize)).isEqualTo(Offset.Zero)
        }

        // Entering from end (offsetX > 0f) vs exiting from start (offsetX < -200f)
        val enteringOffset = Offset(100f, 0f)
        val exitingOffset = Offset(-300f, 0f)
        val enteringRect = maskRect(itemOffset = enteringOffset, itemSize = itemSize)
        val enteringTranslation = translation(itemOffset = enteringOffset, itemSize = itemSize)
        val exitingRect = maskRect(itemOffset = exitingOffset, itemSize = itemSize)
        val exitingTranslation = translation(itemOffset = exitingOffset, itemSize = itemSize)

        assertThat(enteringRect.left).isEqualTo(0f)
        assertThat(enteringRect.right).isLessThan(itemSize.width)
        assertThat(enteringTranslation.x).isLessThan(0f)

        assertThat(exitingRect.left).isGreaterThan(0f)
        assertThat(exitingRect.right).isEqualTo(itemSize.width)
        assertThat(exitingTranslation.x).isGreaterThan(0f)

        // Symmetric magnitude when equally far past the start vs end threshold (100px each)
        assertThat(exitingRect.left).isWithin(1e-3f).of(itemSize.width - enteringRect.right)
        assertThat(exitingTranslation.x).isWithin(1e-3f).of(-enteringTranslation.x)
    }

    @Test
    fun itemLargerThanViewport_vertical_unclippedWhileCoveringViewportAndContinuousAtEdges() {
        val itemSize = Size(200f, 600f)

        // Covering the entire viewport (overflowing both top and bottom): [-200f, 0f]
        for (offsetY in listOf(0f, -100f, -200f)) {
            val offset = Offset(0f, offsetY)
            assertThat(
                    maskRect(
                        itemOffset = offset,
                        itemSize = itemSize,
                        viewportSize = DefaultVerticalViewportSize,
                    )
                )
                .isEqualTo(itemSize.toRect())
            assertThat(
                    translation(
                        itemOffset = offset,
                        itemSize = itemSize,
                        viewportSize = DefaultVerticalViewportSize,
                    )
                )
                .isEqualTo(Offset.Zero)
        }

        // Entering from bottom (offsetY > 0f) vs exiting from top (offsetY < -200f)
        val enteringOffset = Offset(0f, 100f)
        val exitingOffset = Offset(0f, -300f)
        val enteringRect =
            maskRect(
                itemOffset = enteringOffset,
                itemSize = itemSize,
                viewportSize = DefaultVerticalViewportSize,
            )
        val enteringTranslation =
            translation(
                itemOffset = enteringOffset,
                itemSize = itemSize,
                viewportSize = DefaultVerticalViewportSize,
            )
        val exitingRect =
            maskRect(
                itemOffset = exitingOffset,
                itemSize = itemSize,
                viewportSize = DefaultVerticalViewportSize,
            )
        val exitingTranslation =
            translation(
                itemOffset = exitingOffset,
                itemSize = itemSize,
                viewportSize = DefaultVerticalViewportSize,
            )

        assertThat(enteringRect.top).isEqualTo(0f)
        assertThat(enteringRect.bottom).isLessThan(itemSize.height)
        assertThat(enteringTranslation.y).isLessThan(0f)

        assertThat(exitingRect.top).isGreaterThan(0f)
        assertThat(exitingRect.bottom).isEqualTo(itemSize.height)
        assertThat(exitingTranslation.y).isGreaterThan(0f)

        // Symmetric magnitude when equally far past the top vs bottom threshold (100px each)
        assertThat(exitingRect.top).isWithin(1e-3f).of(itemSize.height - enteringRect.bottom)
        assertThat(exitingTranslation.y).isWithin(1e-3f).of(-enteringTranslation.y)
    }

    @Test
    fun mainAxisOffset_default_addsBeforeContentPadding() {
        val offset =
            calculateMainAxisOffset(
                itemOffset = 0,
                itemSize = 200,
                viewportSize = 300,
                beforeContentPadding = 16,
                reverseLayout = false,
            )

        assertThat(offset).isEqualTo(16f)
    }

    @Test
    fun mainAxisOffset_reverseLayout_flipsFromViewportEndWithPadding() {
        val offset =
            calculateMainAxisOffset(
                itemOffset = 0,
                itemSize = 200,
                viewportSize = 300,
                beforeContentPadding = 24,
                reverseLayout = true,
            )

        assertThat(offset).isEqualTo(76f)
    }

    @Test
    fun mainAxisOffset_reverseLayout_wrapContent_staysWithinViewport() {
        // Two 100px items with 8px spacing and 16px start / 24px end padding -> 248px viewport
        val viewportSize = 248
        val item0Offset =
            calculateMainAxisOffset(
                itemOffset = 0,
                itemSize = 100,
                viewportSize = viewportSize,
                beforeContentPadding = 24,
                reverseLayout = true,
            )
        val item1Offset =
            calculateMainAxisOffset(
                itemOffset = 108,
                itemSize = 100,
                viewportSize = viewportSize,
                beforeContentPadding = 24,
                reverseLayout = true,
            )

        assertThat(item0Offset).isEqualTo(124f)
        assertThat(item1Offset).isEqualTo(16f)
    }

    private fun maskRect(
        itemOffset: Offset,
        itemSize: Size = DefaultItemSize,
        viewportSize: Size = DefaultHorizontalViewportSize,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ): Rect =
        calculateMaskRect(
            itemOffset = itemOffset,
            itemSize = itemSize,
            viewportSize = viewportSize,
            layoutDirection = layoutDirection,
        )

    private fun translation(
        itemOffset: Offset,
        itemSize: Size = DefaultItemSize,
        viewportSize: Size = DefaultHorizontalViewportSize,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ): Offset =
        calculateTranslation(
            itemOffset = itemOffset,
            itemSize = itemSize,
            viewportSize = viewportSize,
            layoutDirection = layoutDirection,
        )

    private companion object {
        val DefaultItemSize = Size(200f, 200f)
        val DefaultHorizontalViewportSize = Size(400f, 200f)
        val DefaultVerticalViewportSize = Size(200f, 400f)
    }
}
