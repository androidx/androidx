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

package androidx.compose.material3

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.testutils.assertIsEqualTo
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertLeftPositionInRootIsEqualTo
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
class NavigationItemTest {
    @get:Rule val rule = createComposeRule()

    private val iconSize = 24.dp
    private val labelWidth = 40.dp
    private val labelHeight = 16.dp
    private val indicatorHorizontalPadding = 12.dp
    private val indicatorVerticalPadding = 6.dp
    private val startIconToLabelSpacing = 8.dp

    @Test
    fun navigationItem_startIcon_wrapsContent() {
        val minWidth = 220.dp
        val minHeight = 80.dp
        var indicatorSize = DpSize.Zero

        rule.setMaterialContent(lightColorScheme()) {
            TestNavigationItem(
                fullIndicator = false,
                iconPosition = NavigationItemIconPosition.Start,
                hasLabel = true,
                modifier =
                    Modifier.testTag("item")
                        .defaultMinSize(minWidth = minWidth, minHeight = minHeight),
                onIndicatorMeasured = { indicatorSize = it },
            )
        }

        rule.onNodeWithTag("item").assertWidthIsEqualTo(minWidth).assertHeightIsEqualTo(minHeight)
        rule.runOnIdle {
            indicatorSize.width.assertIsEqualTo(
                iconSize + startIconToLabelSpacing + labelWidth + indicatorHorizontalPadding * 2
            )
            indicatorSize.height.assertIsEqualTo(iconSize + indicatorVerticalPadding * 2)
        }
    }

    @Test
    fun fullIndicatorNavigationItem_startIcon_expandsToConstraintsMinusItemPadding() {
        val itemWidth = 220.dp
        val itemHeight = 80.dp
        val itemHorizontalPadding = 10.dp
        val itemVerticalPadding = 4.dp
        var indicatorSize = DpSize.Zero

        rule.setMaterialContent(lightColorScheme()) {
            TestNavigationItem(
                fullIndicator = true,
                iconPosition = NavigationItemIconPosition.Start,
                hasLabel = true,
                startIconItemPadding =
                    PaddingValues(
                        horizontal = itemHorizontalPadding,
                        vertical = itemVerticalPadding,
                    ),
                modifier = Modifier.testTag("item").size(width = itemWidth, height = itemHeight),
                onIndicatorMeasured = { indicatorSize = it },
            )
        }

        val itemBounds = rule.onNodeWithTag("item").getUnclippedBoundsInRoot()
        val contentPairWidth = iconSize + startIconToLabelSpacing + labelWidth

        rule.onNodeWithTag("item").assertWidthIsEqualTo(itemWidth).assertHeightIsEqualTo(itemHeight)
        rule.runOnIdle {
            indicatorSize.width.assertIsEqualTo(
                itemWidth - itemHorizontalPadding * 2,
                tolerance = 1.dp,
            )
            indicatorSize.height.assertIsEqualTo(
                itemHeight - itemVerticalPadding * 2,
                tolerance = 1.dp,
            )
        }
        rule
            .onNodeWithTag("icon", useUnmergedTree = true)
            .assertLeftPositionInRootIsEqualTo(
                itemBounds.left + (itemBounds.width - contentPairWidth) / 2
            )
            .assertTopPositionInRootIsEqualTo(itemBounds.top + (itemBounds.height - iconSize) / 2)
    }

    @Test
    fun navigationItem_iconOnly_wrapsIcon() {
        val minWidth = 140.dp
        val minHeight = 76.dp
        var indicatorSize = DpSize.Zero

        rule.setMaterialContent(lightColorScheme()) {
            TestNavigationItem(
                fullIndicator = false,
                iconPosition = NavigationItemIconPosition.Start,
                hasLabel = false,
                modifier =
                    Modifier.testTag("item")
                        .defaultMinSize(minWidth = minWidth, minHeight = minHeight),
                onIndicatorMeasured = { indicatorSize = it },
            )
        }

        val itemBounds = rule.onNodeWithTag("item").getUnclippedBoundsInRoot()

        rule.onNodeWithTag("item").assertWidthIsEqualTo(minWidth).assertHeightIsEqualTo(minHeight)
        rule.runOnIdle {
            indicatorSize.width.assertIsEqualTo(iconSize + indicatorHorizontalPadding * 2)
            indicatorSize.height.assertIsEqualTo(iconSize + indicatorVerticalPadding * 2)
        }
        rule
            .onNodeWithTag("icon", useUnmergedTree = true)
            .assertLeftPositionInRootIsEqualTo(itemBounds.left + (itemBounds.width - iconSize) / 2)
            .assertTopPositionInRootIsEqualTo(itemBounds.top + (itemBounds.height - iconSize) / 2)
    }

    @Test
    fun fullIndicatorNavigationItem_iconOnly_expandsWidthAndHeight() {
        val itemWidth = 140.dp
        val itemHeight = 76.dp
        val itemHorizontalPadding = 8.dp
        val itemVerticalPadding = 4.dp
        var indicatorSize = DpSize.Zero

        rule.setMaterialContent(lightColorScheme()) {
            TestNavigationItem(
                fullIndicator = true,
                iconPosition = NavigationItemIconPosition.Start,
                hasLabel = false,
                startIconItemPadding =
                    PaddingValues(
                        horizontal = itemHorizontalPadding,
                        vertical = itemVerticalPadding,
                    ),
                modifier = Modifier.testTag("item").size(width = itemWidth, height = itemHeight),
                onIndicatorMeasured = { indicatorSize = it },
            )
        }

        val itemBounds = rule.onNodeWithTag("item").getUnclippedBoundsInRoot()

        rule.onNodeWithTag("item").assertWidthIsEqualTo(itemWidth).assertHeightIsEqualTo(itemHeight)
        rule.runOnIdle {
            indicatorSize.width.assertIsEqualTo(itemWidth - itemHorizontalPadding * 2)
            indicatorSize.height.assertIsEqualTo(itemHeight - itemVerticalPadding * 2)
        }
        rule
            .onNodeWithTag("icon", useUnmergedTree = true)
            .assertLeftPositionInRootIsEqualTo(itemBounds.left + (itemBounds.width - iconSize) / 2)
            .assertTopPositionInRootIsEqualTo(itemBounds.top + (itemBounds.height - iconSize) / 2)
    }

    @Test
    fun fullIndicatorNavigationItem_labelOnly_expandsWidthAndHeight() {
        val itemWidth = 140.dp
        val itemHeight = 76.dp
        val itemHorizontalPadding = 8.dp
        val itemVerticalPadding = 4.dp
        var indicatorSize = DpSize.Zero

        rule.setMaterialContent(lightColorScheme()) {
            TestNavigationItem(
                fullIndicator = true,
                iconPosition = NavigationItemIconPosition.Start,
                hasIcon = false,
                hasLabel = true,
                startIconItemPadding =
                    PaddingValues(
                        horizontal = itemHorizontalPadding,
                        vertical = itemVerticalPadding,
                    ),
                modifier = Modifier.testTag("item").size(width = itemWidth, height = itemHeight),
                onIndicatorMeasured = { indicatorSize = it },
            )
        }

        val itemBounds = rule.onNodeWithTag("item").getUnclippedBoundsInRoot()

        rule.onNodeWithTag("item").assertWidthIsEqualTo(itemWidth).assertHeightIsEqualTo(itemHeight)
        rule.runOnIdle {
            indicatorSize.width.assertIsEqualTo(itemWidth - itemHorizontalPadding * 2)
            indicatorSize.height.assertIsEqualTo(itemHeight - itemVerticalPadding * 2)
        }
        rule
            .onNodeWithTag("label", useUnmergedTree = true)
            .assertLeftPositionInRootIsEqualTo(
                itemBounds.left + (itemBounds.width - labelWidth) / 2
            )
            .assertTopPositionInRootIsEqualTo(
                itemBounds.top + (itemBounds.height - labelHeight) / 2
            )
    }

    @Test
    fun navigationItem_topIconWithLabel_wrapsIcon() {
        val minWidth = 160.dp
        val minHeight = 96.dp
        var indicatorSize = DpSize.Zero

        rule.setMaterialContent(lightColorScheme()) {
            TestNavigationItem(
                fullIndicator = false,
                iconPosition = NavigationItemIconPosition.Top,
                hasLabel = true,
                modifier =
                    Modifier.testTag("item")
                        .defaultMinSize(minWidth = minWidth, minHeight = minHeight),
                onIndicatorMeasured = { indicatorSize = it },
            )
        }

        rule.onNodeWithTag("item").assertWidthIsEqualTo(minWidth).assertHeightIsEqualTo(minHeight)
        rule.runOnIdle {
            indicatorSize.width.assertIsEqualTo(iconSize + indicatorHorizontalPadding * 2)
            indicatorSize.height.assertIsEqualTo(iconSize + indicatorVerticalPadding * 2)
        }
    }

    @Test
    fun fullIndicatorNavigationItem_topIconWithLabel_expandsWidthAndHeightToSurroundIconAndLabel() {
        val itemWidth = 160.dp
        val itemHeight = 96.dp
        val itemHorizontalPadding = 8.dp
        val itemVerticalPadding = 4.dp
        val topIconToLabelVerticalPadding = 4.dp
        var indicatorSize = DpSize.Zero

        rule.setMaterialContent(lightColorScheme()) {
            TestNavigationItem(
                fullIndicator = true,
                iconPosition = NavigationItemIconPosition.Top,
                hasLabel = true,
                topIconItemPadding =
                    PaddingValues(
                        horizontal = itemHorizontalPadding,
                        vertical = itemVerticalPadding,
                    ),
                indicatorToLabelVerticalPadding = topIconToLabelVerticalPadding,
                modifier = Modifier.testTag("item").size(width = itemWidth, height = itemHeight),
                onIndicatorMeasured = { indicatorSize = it },
            )
        }

        val itemBounds = rule.onNodeWithTag("item").getUnclippedBoundsInRoot()
        val stackHeight = iconSize + topIconToLabelVerticalPadding + labelHeight

        rule.onNodeWithTag("item").assertWidthIsEqualTo(itemWidth).assertHeightIsEqualTo(itemHeight)
        rule.runOnIdle {
            indicatorSize.width.assertIsEqualTo(itemWidth - itemHorizontalPadding * 2)
            indicatorSize.height.assertIsEqualTo(itemHeight - itemVerticalPadding * 2)
        }
        rule
            .onNodeWithTag("icon", useUnmergedTree = true)
            .assertLeftPositionInRootIsEqualTo(itemBounds.left + (itemBounds.width - iconSize) / 2)
            .assertTopPositionInRootIsEqualTo(
                itemBounds.top + (itemBounds.height - stackHeight) / 2
            )
    }

    @Test
    fun fullIndicatorNavigationItem_startIcon_respectsMaxIntrinsicHeightWithVerticalItemPadding() {
        val itemHorizontalPadding = 24.dp
        val itemVerticalPadding = 10.dp

        rule.setMaterialContent(lightColorScheme()) {
            Row(Modifier.testTag("row").height(IntrinsicSize.Max)) {
                TestNavigationItem(
                    fullIndicator = true,
                    iconPosition = NavigationItemIconPosition.Start,
                    hasLabel = true,
                    startIconItemPadding =
                        PaddingValues(
                            horizontal = itemHorizontalPadding,
                            vertical = itemVerticalPadding,
                        ),
                    onIndicatorMeasured = {},
                )
            }
        }

        val expectedHeight = iconSize + indicatorVerticalPadding * 2 + itemVerticalPadding * 2
        rule.onNodeWithTag("row").assertHeightIsEqualTo(expectedHeight)
    }

    @Test
    fun fullIndicatorNavigationItem_asymmetricItemAndIndicatorPadding_offsetsContent() {
        val itemWidth = 220.dp
        val itemHeight = 80.dp
        val itemStart = 16.dp
        val itemEnd = 4.dp
        val itemTop = 12.dp
        val itemBottom = 4.dp
        val indStart = 24.dp
        val indEnd = 8.dp
        val indTop = 10.dp
        val indBottom = 2.dp
        var indicatorSize = DpSize.Zero

        rule.setMaterialContent(lightColorScheme()) {
            TestNavigationItem(
                fullIndicator = true,
                iconPosition = NavigationItemIconPosition.Start,
                hasLabel = true,
                indicatorPadding =
                    PaddingValues(
                        start = indStart,
                        top = indTop,
                        end = indEnd,
                        bottom = indBottom,
                    ),
                startIconItemPadding =
                    PaddingValues(
                        start = itemStart,
                        top = itemTop,
                        end = itemEnd,
                        bottom = itemBottom,
                    ),
                modifier = Modifier.testTag("item").size(width = itemWidth, height = itemHeight),
                onIndicatorMeasured = { indicatorSize = it },
            )
        }

        val itemBounds = rule.onNodeWithTag("item").getUnclippedBoundsInRoot()
        val contentPairWidth = iconSize + startIconToLabelSpacing + labelWidth
        val innerWidth = itemWidth - itemStart - itemEnd - indStart - indEnd
        val innerHeight = itemHeight - itemTop - itemBottom - indTop - indBottom

        rule.runOnIdle {
            indicatorSize.width.assertIsEqualTo(itemWidth - itemStart - itemEnd)
            indicatorSize.height.assertIsEqualTo(itemHeight - itemTop - itemBottom)
        }
        rule
            .onNodeWithTag("icon", useUnmergedTree = true)
            .assertLeftPositionInRootIsEqualTo(
                itemBounds.left + itemStart + indStart + (innerWidth - contentPairWidth) / 2
            )
            .assertTopPositionInRootIsEqualTo(
                itemBounds.top + itemTop + indTop + (innerHeight - iconSize) / 2
            )
    }

    @Test
    fun fullIndicatorNavigationItem_minWidthAndMinHeight_enforced() {
        var indicatorSize = DpSize.Zero

        rule.setMaterialContent(lightColorScheme()) {
            FullIndicatorNavigationItem(
                selected = true,
                onClick = {},
                icon = { Box(Modifier.size(iconSize).testTag("icon")) },
                labelTextStyle = TextStyle.Default,
                indicatorShape =
                    object : Shape {
                        override fun createOutline(
                            size: Size,
                            layoutDirection: LayoutDirection,
                            density: Density,
                        ): Outline {
                            with(density) {
                                indicatorSize = DpSize(size.width.toDp(), size.height.toDp())
                            }
                            return RectangleShape.createOutline(size, layoutDirection, density)
                        }
                    },
                indicatorPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                topIconToLabelVerticalPadding = 0.dp,
                startIconToLabelHorizontalPadding = 4.dp,
                topIconItemPadding = PaddingValues(0.dp),
                startIconItemPadding = PaddingValues(0.dp),
                textColor = Color.Black,
                iconColor = Color.Black,
                indicatorColor = Color.Blue,
                modifier = Modifier.testTag("item"),
                enabled = true,
                label = null,
                iconPosition = NavigationItemIconPosition.Top,
                interactionSource = remember { MutableInteractionSource() },
                minWidth = 72.dp,
                minHeight = 56.dp,
            )
        }

        rule.onNodeWithTag("item").assertWidthIsEqualTo(72.dp).assertHeightIsEqualTo(56.dp)
        rule.runOnIdle {
            indicatorSize.width.assertIsEqualTo(72.dp)
            indicatorSize.height.assertIsEqualTo(56.dp)
        }
    }

    @Composable
    private fun TestNavigationItem(
        fullIndicator: Boolean,
        iconPosition: NavigationItemIconPosition,
        hasLabel: Boolean,
        modifier: Modifier = Modifier,
        hasIcon: Boolean = true,
        indicatorPadding: PaddingValues =
            PaddingValues(
                horizontal = indicatorHorizontalPadding,
                vertical = indicatorVerticalPadding,
            ),
        topIconItemPadding: PaddingValues = PaddingValues(0.dp),
        startIconItemPadding: PaddingValues = PaddingValues(0.dp),
        indicatorToLabelVerticalPadding: Dp = 4.dp,
        onIndicatorMeasured: (DpSize) -> Unit,
    ) {
        val capturingShape = remember {
            object : Shape {
                override fun createOutline(
                    size: Size,
                    layoutDirection: LayoutDirection,
                    density: Density,
                ): Outline {
                    with(density) {
                        onIndicatorMeasured(DpSize(size.width.toDp(), size.height.toDp()))
                    }
                    return RectangleShape.createOutline(size, layoutDirection, density)
                }
            }
        }
        val icon: (@Composable () -> Unit)? =
            if (hasIcon) ({ Box(Modifier.size(iconSize).testTag("icon")) }) else null
        val label: (@Composable () -> Unit)? =
            if (hasLabel) ({ Box(Modifier.size(labelWidth, labelHeight).testTag("label")) })
            else null
        val interactionSource = remember { MutableInteractionSource() }

        if (fullIndicator) {
            FullIndicatorNavigationItem(
                selected = true,
                onClick = {},
                icon = icon,
                labelTextStyle = TextStyle.Default,
                indicatorShape = capturingShape,
                indicatorPadding = indicatorPadding,
                topIconToLabelVerticalPadding = indicatorToLabelVerticalPadding,
                startIconToLabelHorizontalPadding = startIconToLabelSpacing,
                topIconItemPadding = topIconItemPadding,
                startIconItemPadding = startIconItemPadding,
                textColor = Color.Black,
                iconColor = Color.Black,
                indicatorColor = Color.Blue,
                modifier = modifier,
                enabled = true,
                label = label,
                iconPosition = iconPosition,
                interactionSource = interactionSource,
            )
        } else {
            NavigationItem(
                selected = true,
                onClick = {},
                icon = icon ?: {},
                labelTextStyle = TextStyle.Default,
                indicatorShape = capturingShape,
                indicatorWidth = 56.dp,
                indicatorPadding = indicatorPadding,
                indicatorToLabelVerticalPadding = indicatorToLabelVerticalPadding,
                startIconToLabelHorizontalPadding = startIconToLabelSpacing,
                topIconItemPadding = topIconItemPadding,
                startIconItemPadding = startIconItemPadding,
                textColor = Color.Black,
                iconColor = Color.Black,
                indicatorColor = Color.Blue,
                modifier = modifier,
                enabled = true,
                label = label,
                iconPosition = iconPosition,
                interactionSource = interactionSource,
            )
        }
    }
}
