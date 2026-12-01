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

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.GOLDEN_MATERIAL3
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.samples.R
import androidx.compose.material3.setMaterialContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.testutils.assertAgainstGolden
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.test.screenshot.AndroidXScreenshotTestRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalMaterial3Api::class)
@MediumTest
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
class CarouselParallaxScrollEffectScreenshotTest {

    @get:Rule val rule = createComposeRule()

    @get:Rule val screenshotRule = AndroidXScreenshotTestRule(GOLDEN_MATERIAL3)

    @Test
    fun lazyRow_default() {
        setLazyRowContent()
        assertAgainstGolden("lazyRow_default")
    }

    @Test
    fun lazyRow_rtl() {
        setLazyRowContent(layoutDirection = LayoutDirection.Rtl)
        assertAgainstGolden("lazyRow_rtl")
    }

    @Test
    fun lazyRow_reverseLayout() {
        setLazyRowContent(reverseLayout = true)
        assertAgainstGolden("lazyRow_reverseLayout")
    }

    @Test
    fun lazyRow_rtl_reverseLayout() {
        setLazyRowContent(reverseLayout = true, layoutDirection = LayoutDirection.Rtl)
        assertAgainstGolden("lazyRow_rtl_reverseLayout")
    }

    @Test
    fun lazyRow_border() {
        setLazyRowContent(border = BorderStroke(4.dp, Color.Red))
        assertAgainstGolden("lazyRow_border")
    }

    @Test
    fun lazyRow_wrapContent() {
        setLazyRowContent(items = wrapContentItems, wrapContent = true)
        assertAgainstGolden("lazyRow_wrapContent")
    }

    @Test
    fun lazyRow_wrapContent_reverseLayout() {
        setLazyRowContent(reverseLayout = true, items = wrapContentItems, wrapContent = true)
        assertAgainstGolden("lazyRow_wrapContent_reverseLayout")
    }

    private fun setLazyRowContent(
        reverseLayout: Boolean = false,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        border: BorderStroke? = null,
        items: List<CarouselItem> = this.items,
        wrapContent: Boolean = false,
    ) {
        rule.setMaterialContent(lightColorScheme()) {
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                val state = rememberLazyListState()
                val layoutInfoProvider =
                    remember(state) { CarouselParallaxScrollEffectLayoutInfoProvider(state) }
                Box(
                    modifier =
                        Modifier.width(412.dp)
                            .height(221.dp)
                            .testTag(CarouselParallaxScrollEffectTestTag)
                ) {
                    LazyRow(
                        state = state,
                        reverseLayout = reverseLayout,
                        modifier =
                            if (wrapContent) {
                                Modifier.height(221.dp)
                            } else {
                                Modifier.width(412.dp).height(221.dp)
                            },
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(items) { i, item ->
                            Image(
                                painter = painterResource(id = item.imageResId),
                                contentDescription = stringResource(item.contentDescriptionResId),
                                modifier =
                                    Modifier.width(item.mainAxisSize)
                                        .height(205.dp)
                                        .carouselParallaxScrollEffect(
                                            i,
                                            layoutInfoProvider,
                                            MaterialTheme.shapes.extraLarge,
                                            border,
                                        ),
                                contentScale = ContentScale.Crop,
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun horizontalGrid_singleRow() {
        rule.setMaterialContent(lightColorScheme()) {
            val state = rememberLazyGridState()
            val layoutInfoProvider =
                remember(state) { CarouselParallaxScrollEffectLayoutInfoProvider(state) }
            LazyHorizontalGrid(
                rows = GridCells.Fixed(1),
                modifier =
                    Modifier.requiredHeight(221.dp).testTag(CarouselParallaxScrollEffectTestTag),
                state = state,
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(items) { i, item ->
                    Image(
                        painter = painterResource(id = item.imageResId),
                        contentDescription = stringResource(item.contentDescriptionResId),
                        modifier =
                            Modifier.width(item.mainAxisSize)
                                .height(205.dp)
                                .carouselParallaxScrollEffect(
                                    i,
                                    layoutInfoProvider,
                                    MaterialTheme.shapes.extraLarge,
                                ),
                        contentScale = ContentScale.Crop,
                    )
                }
            }
        }

        assertAgainstGolden("horizontalGrid_singleRow")
    }

    @Test
    fun verticalGrid_twoColumns() {
        rule.setMaterialContent(lightColorScheme()) {
            val state = rememberLazyGridState()
            val layoutInfoProvider =
                remember(state) { CarouselParallaxScrollEffectLayoutInfoProvider(state) }
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.testTag(CarouselParallaxScrollEffectTestTag),
                state = state,
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(items) { i, item ->
                    Image(
                        painter = painterResource(id = item.imageResId),
                        contentDescription = stringResource(item.contentDescriptionResId),
                        modifier =
                            Modifier.width(item.mainAxisSize)
                                .height(300.dp)
                                .carouselParallaxScrollEffect(
                                    i,
                                    layoutInfoProvider,
                                    MaterialTheme.shapes.extraLarge,
                                ),
                        contentScale = ContentScale.Crop,
                    )
                }
            }
        }

        assertAgainstGolden("verticalGrid_twoColumns")
    }

    private fun assertAgainstGolden(goldenIdentifier: String) {
        rule
            .onNodeWithTag(CarouselParallaxScrollEffectTestTag)
            .captureToImage()
            .assertAgainstGolden(
                screenshotRule,
                "carousel_parallax_scroll_effect_$goldenIdentifier",
            )
    }

    private val wrapContentItems =
        listOf(
            CarouselItem(
                0,
                R.drawable.carousel_image_1,
                R.string.carousel_image_1_description,
                100.dp,
            ),
            CarouselItem(
                1,
                R.drawable.carousel_image_2,
                R.string.carousel_image_2_description,
                100.dp,
            ),
        )

    private val items =
        listOf(
            CarouselItem(
                0,
                R.drawable.carousel_image_1,
                R.string.carousel_image_1_description,
                305.dp,
            ),
            CarouselItem(
                1,
                R.drawable.carousel_image_2,
                R.string.carousel_image_2_description,
                205.dp,
            ),
            CarouselItem(
                2,
                R.drawable.carousel_image_3,
                R.string.carousel_image_3_description,
                275.dp,
            ),
            CarouselItem(
                3,
                R.drawable.carousel_image_4,
                R.string.carousel_image_4_description,
                350.dp,
            ),
            CarouselItem(
                4,
                R.drawable.carousel_image_5,
                R.string.carousel_image_5_description,
                100.dp,
            ),
        )

    data class CarouselItem(
        val id: Int,
        @DrawableRes val imageResId: Int,
        @StringRes val contentDescriptionResId: Int,
        val mainAxisSize: Dp,
    )
}

internal const val CarouselParallaxScrollEffectTestTag = "carousel_parallax_scroll_effect_tag"
