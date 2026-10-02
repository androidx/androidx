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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.setMaterialContent
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalMaterial3Api::class)
@MediumTest
@RunWith(AndroidJUnit4::class)
class CarouselParallaxScrollEffectLayoutInfoProviderTest {

    @get:Rule val rule = createComposeRule()

    @Test
    fun lazyRow_default_reportsViewportAndItemOffsets() {
        val layoutInfoProvider = setLazyRowContent()

        rule.runOnIdle {
            with(rule.density) {
                assertThat(layoutInfoProvider.viewportSize)
                    .isEqualTo(
                        Size(
                            ViewportMainAxisSize.roundToPx().toFloat(),
                            ViewportCrossAxisSize.roundToPx().toFloat(),
                        )
                    )
                val item0OffsetX = StartPadding.roundToPx().toFloat()
                val item1OffsetX =
                    item0OffsetX + ItemMainAxisSizes[0].roundToPx() + ItemSpacing.roundToPx()
                assertThat(layoutInfoProvider.getItemOffset(0)).isEqualTo(Offset(item0OffsetX, 0f))
                assertThat(layoutInfoProvider.getItemOffset(1)).isEqualTo(Offset(item1OffsetX, 0f))
            }
        }
    }

    @Test
    fun lazyRow_reverseLayout_reportsFlippedItemOffsets() {
        val layoutInfoProvider = setLazyRowContent(reverseLayout = true)

        rule.runOnIdle {
            with(rule.density) {
                assertThat(layoutInfoProvider.viewportSize)
                    .isEqualTo(
                        Size(
                            ViewportMainAxisSize.roundToPx().toFloat(),
                            ViewportCrossAxisSize.roundToPx().toFloat(),
                        )
                    )
                val item0OffsetX =
                    (ViewportMainAxisSize.roundToPx() -
                            EndPadding.roundToPx() -
                            ItemMainAxisSizes[0].roundToPx())
                        .toFloat()
                val item1OffsetX =
                    item0OffsetX - ItemSpacing.roundToPx() - ItemMainAxisSizes[1].roundToPx()
                assertThat(layoutInfoProvider.getItemOffset(0)).isEqualTo(Offset(item0OffsetX, 0f))
                assertThat(layoutInfoProvider.getItemOffset(1)).isEqualTo(Offset(item1OffsetX, 0f))
            }
        }
    }

    @Test
    fun lazyRow_offscreenItem_returnsUnspecified() {
        val layoutInfoProvider = setLazyRowContent()

        rule.runOnIdle {
            assertThat(layoutInfoProvider.getItemOffset(ItemMainAxisSizes.lastIndex))
                .isEqualTo(Offset.Unspecified)
        }
    }

    @Test
    fun lazyRow_afterScroll_updatesItemOffsets() {
        val listState = LazyListState()
        val layoutInfoProvider = setLazyRowContent(state = listState)
        val scrollPx = with(rule.density) { ScrollDistance.roundToPx() }

        rule.runOnIdle { listState.requestScrollToItem(index = 0, scrollOffset = scrollPx) }

        rule.runOnIdle {
            with(rule.density) {
                assertThat(layoutInfoProvider.getItemOffset(0))
                    .isEqualTo(Offset((StartPadding.roundToPx() - scrollPx).toFloat(), 0f))
            }
        }
    }

    @Test
    fun lazyColumn_default_reportsViewportAndItemOffsets() {
        val layoutInfoProvider = setLazyColumnContent()

        rule.runOnIdle {
            with(rule.density) {
                assertThat(layoutInfoProvider.viewportSize)
                    .isEqualTo(
                        Size(
                            ViewportCrossAxisSize.roundToPx().toFloat(),
                            ViewportMainAxisSize.roundToPx().toFloat(),
                        )
                    )
                val item0OffsetY = StartPadding.roundToPx().toFloat()
                val item1OffsetY =
                    item0OffsetY + ItemMainAxisSizes[0].roundToPx() + ItemSpacing.roundToPx()
                assertThat(layoutInfoProvider.getItemOffset(0)).isEqualTo(Offset(0f, item0OffsetY))
                assertThat(layoutInfoProvider.getItemOffset(1)).isEqualTo(Offset(0f, item1OffsetY))
            }
        }
    }

    @Test
    fun lazyColumn_reverseLayout_reportsFlippedItemOffsets() {
        val layoutInfoProvider = setLazyColumnContent(reverseLayout = true)

        rule.runOnIdle {
            with(rule.density) {
                assertThat(layoutInfoProvider.viewportSize)
                    .isEqualTo(
                        Size(
                            ViewportCrossAxisSize.roundToPx().toFloat(),
                            ViewportMainAxisSize.roundToPx().toFloat(),
                        )
                    )
                val item0OffsetY =
                    (ViewportMainAxisSize.roundToPx() -
                            EndPadding.roundToPx() -
                            ItemMainAxisSizes[0].roundToPx())
                        .toFloat()
                val item1OffsetY =
                    item0OffsetY - ItemSpacing.roundToPx() - ItemMainAxisSizes[1].roundToPx()
                assertThat(layoutInfoProvider.getItemOffset(0)).isEqualTo(Offset(0f, item0OffsetY))
                assertThat(layoutInfoProvider.getItemOffset(1)).isEqualTo(Offset(0f, item1OffsetY))
            }
        }
    }

    @Test
    fun horizontalGrid_default_reportsViewportAndItemOffsets() {
        val layoutInfoProvider = setHorizontalGridContent()

        rule.runOnIdle {
            with(rule.density) {
                assertThat(layoutInfoProvider.viewportSize)
                    .isEqualTo(
                        Size(
                            ViewportMainAxisSize.roundToPx().toFloat(),
                            ViewportCrossAxisSize.roundToPx().toFloat(),
                        )
                    )
                val item0OffsetX = StartPadding.roundToPx().toFloat()
                val item1OffsetX =
                    item0OffsetX + ItemMainAxisSizes[0].roundToPx() + ItemSpacing.roundToPx()
                assertThat(layoutInfoProvider.getItemOffset(0)).isEqualTo(Offset(item0OffsetX, 0f))
                assertThat(layoutInfoProvider.getItemOffset(1)).isEqualTo(Offset(item1OffsetX, 0f))
            }
        }
    }

    @Test
    fun horizontalGrid_reverseLayout_reportsFlippedItemOffsets() {
        val layoutInfoProvider = setHorizontalGridContent(reverseLayout = true)

        rule.runOnIdle {
            with(rule.density) {
                assertThat(layoutInfoProvider.viewportSize)
                    .isEqualTo(
                        Size(
                            ViewportMainAxisSize.roundToPx().toFloat(),
                            ViewportCrossAxisSize.roundToPx().toFloat(),
                        )
                    )
                val item0OffsetX =
                    (ViewportMainAxisSize.roundToPx() -
                            EndPadding.roundToPx() -
                            ItemMainAxisSizes[0].roundToPx())
                        .toFloat()
                val item1OffsetX =
                    item0OffsetX - ItemSpacing.roundToPx() - ItemMainAxisSizes[1].roundToPx()
                assertThat(layoutInfoProvider.getItemOffset(0)).isEqualTo(Offset(item0OffsetX, 0f))
                assertThat(layoutInfoProvider.getItemOffset(1)).isEqualTo(Offset(item1OffsetX, 0f))
            }
        }
    }

    @Test
    fun horizontalGrid_offscreenItem_returnsUnspecified() {
        val layoutInfoProvider = setHorizontalGridContent()

        rule.runOnIdle {
            assertThat(layoutInfoProvider.getItemOffset(ItemMainAxisSizes.lastIndex))
                .isEqualTo(Offset.Unspecified)
        }
    }

    @Test
    fun horizontalGrid_afterScroll_updatesItemOffsets() {
        val gridState = LazyGridState()
        val layoutInfoProvider = setHorizontalGridContent(state = gridState)
        val scrollPx = with(rule.density) { ScrollDistance.roundToPx() }

        rule.runOnIdle { gridState.requestScrollToItem(index = 0, scrollOffset = scrollPx) }

        rule.runOnIdle {
            with(rule.density) {
                assertThat(layoutInfoProvider.getItemOffset(0))
                    .isEqualTo(Offset((StartPadding.roundToPx() - scrollPx).toFloat(), 0f))
            }
        }
    }

    @Test
    fun verticalGrid_default_reportsViewportAndItemOffsets() {
        val layoutInfoProvider = setVerticalGridContent()

        rule.runOnIdle {
            with(rule.density) {
                assertThat(layoutInfoProvider.viewportSize)
                    .isEqualTo(
                        Size(
                            ViewportCrossAxisSize.roundToPx().toFloat(),
                            ViewportMainAxisSize.roundToPx().toFloat(),
                        )
                    )
                val item0OffsetY = StartPadding.roundToPx().toFloat()
                val item1OffsetY =
                    item0OffsetY + ItemMainAxisSizes[0].roundToPx() + ItemSpacing.roundToPx()
                assertThat(layoutInfoProvider.getItemOffset(0)).isEqualTo(Offset(0f, item0OffsetY))
                assertThat(layoutInfoProvider.getItemOffset(1)).isEqualTo(Offset(0f, item1OffsetY))
            }
        }
    }

    @Test
    fun verticalGrid_reverseLayout_reportsFlippedItemOffsets() {
        val layoutInfoProvider = setVerticalGridContent(reverseLayout = true)

        rule.runOnIdle {
            with(rule.density) {
                assertThat(layoutInfoProvider.viewportSize)
                    .isEqualTo(
                        Size(
                            ViewportCrossAxisSize.roundToPx().toFloat(),
                            ViewportMainAxisSize.roundToPx().toFloat(),
                        )
                    )
                val item0OffsetY =
                    (ViewportMainAxisSize.roundToPx() -
                            EndPadding.roundToPx() -
                            ItemMainAxisSizes[0].roundToPx())
                        .toFloat()
                val item1OffsetY =
                    item0OffsetY - ItemSpacing.roundToPx() - ItemMainAxisSizes[1].roundToPx()
                assertThat(layoutInfoProvider.getItemOffset(0)).isEqualTo(Offset(0f, item0OffsetY))
                assertThat(layoutInfoProvider.getItemOffset(1)).isEqualTo(Offset(0f, item1OffsetY))
            }
        }
    }

    private fun setLazyRowContent(
        state: LazyListState = LazyListState(),
        reverseLayout: Boolean = false,
    ): CarouselParallaxScrollEffectLayoutInfoProvider {
        val layoutInfoProvider = CarouselParallaxScrollEffectLayoutInfoProvider(state)
        rule.setMaterialContent(lightColorScheme()) {
            LazyRow(
                state = state,
                reverseLayout = reverseLayout,
                modifier = Modifier.width(ViewportMainAxisSize).height(ViewportCrossAxisSize),
                contentPadding = PaddingValues(start = StartPadding, end = EndPadding),
                horizontalArrangement = Arrangement.spacedBy(ItemSpacing),
            ) {
                items(ItemMainAxisSizes) { mainAxisSize ->
                    Box(modifier = Modifier.width(mainAxisSize).height(ItemCrossAxisSize))
                }
            }
        }
        return layoutInfoProvider
    }

    private fun setLazyColumnContent(
        state: LazyListState = LazyListState(),
        reverseLayout: Boolean = false,
    ): CarouselParallaxScrollEffectLayoutInfoProvider {
        val layoutInfoProvider = CarouselParallaxScrollEffectLayoutInfoProvider(state)
        rule.setMaterialContent(lightColorScheme()) {
            LazyColumn(
                state = state,
                reverseLayout = reverseLayout,
                modifier = Modifier.width(ViewportCrossAxisSize).height(ViewportMainAxisSize),
                contentPadding = PaddingValues(top = StartPadding, bottom = EndPadding),
                verticalArrangement = Arrangement.spacedBy(ItemSpacing),
            ) {
                items(ItemMainAxisSizes) { mainAxisSize ->
                    Box(modifier = Modifier.width(ItemCrossAxisSize).height(mainAxisSize))
                }
            }
        }
        return layoutInfoProvider
    }

    private fun setHorizontalGridContent(
        state: LazyGridState = LazyGridState(),
        reverseLayout: Boolean = false,
    ): CarouselParallaxScrollEffectLayoutInfoProvider {
        val layoutInfoProvider = CarouselParallaxScrollEffectLayoutInfoProvider(state)
        rule.setMaterialContent(lightColorScheme()) {
            LazyHorizontalGrid(
                rows = GridCells.Fixed(1),
                reverseLayout = reverseLayout,
                modifier =
                    Modifier.width(ViewportMainAxisSize).requiredHeight(ViewportCrossAxisSize),
                state = state,
                contentPadding = PaddingValues(start = StartPadding, end = EndPadding),
                horizontalArrangement = Arrangement.spacedBy(ItemSpacing),
                verticalArrangement = Arrangement.spacedBy(ItemSpacing),
            ) {
                items(ItemMainAxisSizes) { mainAxisSize ->
                    Box(modifier = Modifier.width(mainAxisSize).height(ItemCrossAxisSize))
                }
            }
        }
        return layoutInfoProvider
    }

    private fun setVerticalGridContent(
        state: LazyGridState = LazyGridState(),
        reverseLayout: Boolean = false,
    ): CarouselParallaxScrollEffectLayoutInfoProvider {
        val layoutInfoProvider = CarouselParallaxScrollEffectLayoutInfoProvider(state)
        rule.setMaterialContent(lightColorScheme()) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(1),
                reverseLayout = reverseLayout,
                modifier = Modifier.width(ViewportCrossAxisSize).height(ViewportMainAxisSize),
                state = state,
                contentPadding = PaddingValues(top = StartPadding, bottom = EndPadding),
                horizontalArrangement = Arrangement.spacedBy(ItemSpacing),
                verticalArrangement = Arrangement.spacedBy(ItemSpacing),
            ) {
                items(ItemMainAxisSizes) { mainAxisSize ->
                    Box(modifier = Modifier.width(ItemCrossAxisSize).height(mainAxisSize))
                }
            }
        }
        return layoutInfoProvider
    }

    private companion object {
        val ViewportMainAxisSize = 300.dp
        val ViewportCrossAxisSize = 221.dp
        val ItemCrossAxisSize = 205.dp
        val StartPadding = 16.dp
        val EndPadding = 24.dp
        val ItemSpacing = 8.dp
        val ScrollDistance = 100.dp
        val ItemMainAxisSizes = listOf(200.dp, 150.dp, 180.dp, 220.dp, 100.dp)
    }
}
