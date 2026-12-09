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

package androidx.compose.material3

import android.os.Build
import android.os.Build.VERSION.SDK_INT
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.tokens.NavigationRailBaselineItemTokens
import androidx.compose.material3.tokens.NavigationRailCollapsedTokens
import androidx.compose.material3.tokens.NavigationRailColorTokens
import androidx.compose.material3.tokens.NavigationRailExpandedTokens
import androidx.compose.material3.tokens.NavigationRailHorizontalItemTokens
import androidx.compose.material3.tokens.NavigationRailVerticalItemTokens
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsEqualTo
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertLeftPositionInRootIsEqualTo
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import com.google.common.truth.Truth
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class WideNavigationRailTest {
    @get:Rule val rule = createComposeRule()
    private val restorationTester = StateRestorationTester(rule)

    private val collapsedWidth = NavigationRailCollapsedTokens.ContainerWidth
    private val expandedMinWidth = NavigationRailExpandedTokens.ContainerWidthMinimum
    private val expandedMaxWidth = NavigationRailExpandedTokens.ContainerWidthMaximum
    private val verticalPadding = NavigationRailCollapsedTokens.TopSpace

    @Test
    fun railState_savesAndRestores() {
        lateinit var railState: WideNavigationRailState

        restorationTester.setContent { railState = rememberWideNavigationRailState() }

        assertThat(railState.targetValue.isExpanded).isFalse()
        restorationTester.emulateSavedInstanceStateRestore()
        assertThat(railState.targetValue.isExpanded).isFalse()
    }

    @Test
    fun rail_defaultSemantics() {
        rule.setMaterialContent(lightColorScheme()) {
            WideNavigationRail {
                WideNavigationRailItem(
                    railExpanded = false,
                    modifier = Modifier.testTag("item"),
                    icon = { Icon(Icons.Filled.Favorite, null) },
                    label = { Text("ItemText") },
                    selected = true,
                    onClick = {},
                )
            }
        }

        rule
            .onNodeWithTag("item")
            .onParent()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.IsTraversalGroup))
    }

    @Test
    fun rail_collapsed_size() {
        rule
            .setMaterialContentForSizeAssertions {
                WideNavigationRail {
                    repeat(3) { index ->
                        WideNavigationRailItem(
                            railExpanded = false,
                            icon = { Icon(Icons.Filled.Favorite, null) },
                            label = { Text("Item $index") },
                            selected = index == 0,
                            onClick = {},
                        )
                    }
                }
            }
            .assertHeightIsEqualTo(rule.rootHeight())
            .assertWidthIsEqualTo(collapsedWidth)
    }

    @Test
    fun rail_expanded_size() {
        rule
            .setMaterialContentForSizeAssertions {
                WideNavigationRail(
                    state = rememberWideNavigationRailState(WideNavigationRailValue.Expanded)
                ) {
                    repeat(3) { index ->
                        WideNavigationRailItem(
                            railExpanded = true,
                            icon = { Icon(Icons.Filled.Favorite, null) },
                            label = { Text("Item $index") },
                            selected = index == 0,
                            onClick = {},
                        )
                    }
                }
            }
            .assertHeightIsEqualTo(rule.rootHeight())
            .assertWidthIsEqualTo(expandedMinWidth)
    }

    @Test
    fun rail_expanded_maxSize() {
        rule
            .setMaterialContentForSizeAssertions {
                WideNavigationRail(
                    state = rememberWideNavigationRailState(WideNavigationRailValue.Expanded),
                    header = { Spacer(Modifier.width(400.dp)) },
                ) {
                    repeat(3) { index ->
                        WideNavigationRailItem(
                            railExpanded = true,
                            icon = { Icon(Icons.Filled.Favorite, null) },
                            label = { Text("Item $index") },
                            selected = index == 0,
                            onClick = {},
                        )
                    }
                }
            }
            .assertHeightIsEqualTo(rule.rootHeight())
            .assertWidthIsEqualTo(expandedMaxWidth)
    }

    @Test
    fun rail_collapsed_expands() {
        rule.setMaterialContent(lightColorScheme()) {
            val state = rememberWideNavigationRailState()
            val scope = rememberCoroutineScope()
            WideNavigationRail(
                modifier = Modifier.testTag("rail"),
                state = state,
                header = {
                    Button(
                        modifier = Modifier.testTag("header"),
                        onClick = { scope.launch { state.toggle() } },
                    ) {}
                },
            ) {}
        }

        // Assert width is collapsed width.
        rule.onNodeWithTag("rail").assertWidthIsEqualTo(collapsedWidth)
        // Click on header to expand.
        rule.onNodeWithTag("header").performClick()
        // Assert width changed to expanded width.
        rule.onNodeWithTag("rail").assertWidthIsEqualTo(expandedMinWidth)
    }

    @Test
    fun rail_expanded_collapses() {
        rule.setMaterialContent(lightColorScheme()) {
            val state = rememberWideNavigationRailState(WideNavigationRailValue.Expanded)
            val scope = rememberCoroutineScope()
            WideNavigationRail(
                modifier = Modifier.testTag("rail"),
                state = state,
                header = {
                    Button(
                        modifier = Modifier.testTag("header"),
                        onClick = { scope.launch { state.toggle() } },
                    ) {}
                },
            ) {}
        }

        // Assert width is expanded width.
        rule.onNodeWithTag("rail").assertWidthIsEqualTo(expandedMinWidth)
        // Click on header to collapse.
        rule.onNodeWithTag("header").performClick()
        // Assert width changed to collapse width.
        rule.onNodeWithTag("rail").assertWidthIsEqualTo(collapsedWidth)
    }

    @Test
    fun rail_respectsWindowInsets() {
        rule.setMaterialContentForSizeAssertions {
            WideNavigationRail(windowInsets = WindowInsets(13.dp, 13.dp, 13.dp, 13.dp)) {
                Box(Modifier.fillMaxSize().testTag("content"))
            }
        }
        rule
            .onNodeWithTag("content")
            .assertTopPositionInRootIsEqualTo(13.dp + verticalPadding)
            .assertLeftPositionInRootIsEqualTo(13.dp)
    }

    @Test
    fun rail_respectsContentPadding() {
        rule.setMaterialContentForSizeAssertions {
            WideNavigationRail(
                contentPadding = PaddingValues(10.dp, 10.dp),
                // Zero out windows insets to check only for the content padding.
                windowInsets = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp),
            ) {
                Box(Modifier.fillMaxSize().testTag("content"))
            }
        }
        rule
            .onNodeWithTag("content")
            .assertTopPositionInRootIsEqualTo(10.dp)
            .assertLeftPositionInRootIsEqualTo(10.dp)
    }

    @Test
    fun rail_itemsWithCustomColors() {
        rule.setMaterialContent(lightColorScheme()) {
            val customItemColors =
                WideNavigationRailItemDefaults.colors()
                    .copy(
                        selectedIconColor = Color.Red,
                        selectedTextColorTopIconPosition = Color.Blue,
                        selectedTextColorStartIconPosition = Color.Blue,
                        unselectedIconColor = Color.Green,
                        unselectedTextColor = Color.White,
                        disabledIconColor = Color.Gray,
                        disabledTextColor = Color.Black,
                    )

            WideNavigationRail {
                WideNavigationRailItem(
                    railExpanded = false,
                    selected = true,
                    colors = customItemColors,
                    icon = { Truth.assertThat(LocalContentColor.current).isEqualTo(Color.Red) },
                    label = { Truth.assertThat(LocalContentColor.current).isEqualTo(Color.Blue) },
                    onClick = {},
                )
                WideNavigationRailItem(
                    railExpanded = false,
                    selected = false,
                    colors = customItemColors,
                    icon = { Truth.assertThat(LocalContentColor.current).isEqualTo(Color.Green) },
                    label = { Truth.assertThat(LocalContentColor.current).isEqualTo(Color.White) },
                    onClick = {},
                )
                WideNavigationRailItem(
                    railExpanded = false,
                    enabled = false,
                    selected = false,
                    colors = customItemColors,
                    icon = { Truth.assertThat(LocalContentColor.current).isEqualTo(Color.Gray) },
                    label = { Truth.assertThat(LocalContentColor.current).isEqualTo(Color.Black) },
                    onClick = {},
                )
            }
        }
    }

    @Test
    fun rail_selectNewItem() {
        rule.setMaterialContent(lightColorScheme()) {
            var selectedItem by remember { mutableStateOf(0) }
            WideNavigationRail {
                repeat(3) { index ->
                    WideNavigationRailItem(
                        railExpanded = false,
                        icon = { Icon(Icons.Filled.Favorite, null) },
                        label = { Text("Item $index") },
                        selected = selectedItem == index,
                        onClick = { selectedItem = index },
                    )
                }
            }
        }

        // Find all items and ensure there are 3
        rule
            .onAllNodes(isSelectable())
            .assertCountEquals(3)
            // Ensure semantics match for selected state of the items.
            .apply {
                get(0).assertIsSelected()
                get(1).assertIsNotSelected()
                get(2).assertIsNotSelected()
            }
            // Click the last item.
            .apply { get(2).performClick() }
            .apply {
                get(0).assertIsNotSelected()
                get(1).assertIsNotSelected()
                get(2).assertIsSelected()
            }
    }

    @Test
    fun item_defaultSemantics() {
        rule.setMaterialContent(lightColorScheme()) {
            WideNavigationRailItem(
                modifier = Modifier.testTag("item"),
                railExpanded = false,
                icon = { Icon(Icons.Filled.Favorite, null) },
                label = { Text("ItemText") },
                selected = true,
                onClick = {},
            )
        }

        rule
            .onNodeWithTag("item")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .assertIsSelected()
            .assertIsEnabled()
            .assertHasClickAction()
    }

    @Test
    fun item_disabledSemantics() {
        rule.setMaterialContent(lightColorScheme()) {
            WideNavigationRailItem(
                enabled = false,
                modifier = Modifier.testTag("item"),
                railExpanded = false,
                icon = { Icon(Icons.Filled.Favorite, null) },
                label = { Text("ItemText") },
                selected = true,
                onClick = {},
            )
        }

        rule
            .onNodeWithTag("item")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .assertIsSelected()
            .assertIsNotEnabled()
            .assertHasClickAction()
    }

    @Test
    fun item_unselectedItem_hasIconSemantics_whenLabelNotPresent() {
        rule.setMaterialContent(lightColorScheme()) {
            WideNavigationRailItem(
                modifier = Modifier.testTag("item"),
                railExpanded = false,
                icon = { Icon(Icons.Filled.Favorite, "Favorite") },
                label = null,
                selected = false,
                onClick = {},
            )
        }

        val node = rule.onNodeWithTag("item").fetchSemanticsNode()

        Truth.assertThat(node.config.getOrNull(SemanticsProperties.ContentDescription))
            .isEqualTo(listOf("Favorite"))
    }

    @Test
    fun item_disabled_noClicks() {
        var clicks = 0
        rule.setMaterialContent(lightColorScheme()) {
            WideNavigationRailItem(
                enabled = false,
                modifier = Modifier.testTag("item"),
                railExpanded = false,
                icon = { Icon(Icons.Filled.Favorite, null) },
                label = { Text("ItemText") },
                selected = true,
                onClick = { clicks++ },
            )
        }

        rule.onNodeWithTag("item").performClick()

        rule.runOnIdle { Truth.assertThat(clicks).isEqualTo(0) }
    }

    @Test
    fun item_topIconPosition_withLongLabel_automaticallyResizesHeight() {
        val defaultHeight = NavigationRailBaselineItemTokens.ContainerHeight

        rule.setMaterialContent(lightColorScheme()) {
            WideNavigationRailItem(
                railExpanded = false,
                icon = { Icon(Icons.Filled.Favorite, null) },
                label = { Text("Long\nLabel\nMultiple\nLines") },
                selected = true,
                onClick = {},
                modifier = Modifier.testTag("TAG"),
            )
        }

        Truth.assertThat(
                rule.onNodeWithTag("TAG", useUnmergedTree = true).getUnclippedBoundsInRoot().height
            )
            .isGreaterThan(defaultHeight)
    }

    @Test
    fun item_startIconPosition_withLongLabel_automaticallyResizesHeight() {
        var defaultHeight: Dp? = null

        rule.setMaterialContent(lightColorScheme()) {
            defaultHeight = LocalMinimumInteractiveComponentSize.current
            WideNavigationRailItem(
                iconPosition = NavigationItemIconPosition.Start,
                railExpanded = false,
                icon = { Icon(Icons.Filled.Favorite, null) },
                label = { Text("Long\nLabel\nMultiple\nLines") },
                selected = true,
                onClick = {},
                modifier = Modifier.testTag("TAG"),
            )
        }

        Truth.assertThat(
                rule.onNodeWithTag("TAG", useUnmergedTree = true).getUnclippedBoundsInRoot().height
            )
            .isGreaterThan(defaultHeight)
    }

    @Test
    fun itemContent_withoutLabel_sizeAndPosition() {
        rule.setMaterialContent(lightColorScheme()) {
            WideNavigationRailItem(
                modifier = Modifier.testTag("item"),
                railExpanded = false,
                icon = { Icon(Icons.Filled.Favorite, null, Modifier.testTag("icon")) },
                label = null,
                selected = true,
                onClick = {},
            )
        }

        val itemBounds = rule.onNodeWithTag("item").getUnclippedBoundsInRoot()
        val iconBounds =
            rule.onNodeWithTag("icon", useUnmergedTree = true).getUnclippedBoundsInRoot()

        val itemWidth =
            WNRItemNoLabelIndicatorPadding +
                iconBounds.width +
                WNRItemNoLabelIndicatorPadding +
                (WNRItemHorizontalPadding * 2)
        val itemHeight =
            WNRItemNoLabelIndicatorPadding + iconBounds.height + WNRItemNoLabelIndicatorPadding

        // Assert the item has its minimal width and height values.
        itemBounds.width.assertIsEqualTo(itemWidth, "width")
        itemBounds.height.assertIsEqualTo(itemHeight, "height")

        // The icon should be centered in the item, as there is no text placeable provided
        rule
            .onNodeWithTag("icon", useUnmergedTree = true)
            .assertLeftPositionInRootIsEqualTo((itemBounds.width - iconBounds.width) / 2)
            .assertTopPositionInRootIsEqualTo((itemBounds.height - iconBounds.height) / 2)
    }

    @Test
    fun item_topIconPosition_sizeAndPosition() {
        rule.setMaterialContent(lightColorScheme()) {
            WideNavigationRailItem(
                modifier = Modifier.testTag("item"),
                railExpanded = false,
                icon = { Icon(Icons.Filled.Favorite, null, Modifier.testTag("icon")) },
                label = { Text("Label", modifier = Modifier.testTag("label")) },
                selected = true,
                onClick = {},
            )
        }

        val itemBounds = rule.onNodeWithTag("item").getUnclippedBoundsInRoot()
        val iconBounds =
            rule.onNodeWithTag("icon", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val labelBounds =
            rule.onNodeWithTag("label", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val indicatorHorizontalPadding =
            WNRItemHorizontalPadding +
                (NavigationRailVerticalItemTokens.ActiveIndicatorWidth -
                    NavigationRailBaselineItemTokens.IconSize) / 2
        val indicatorVerticalPadding =
            (NavigationRailVerticalItemTokens.ActiveIndicatorHeight -
                NavigationRailBaselineItemTokens.IconSize) / 2
        val iconToLabelPadding =
            NavigationRailVerticalItemTokens.IconLabelSpace + indicatorVerticalPadding

        (iconBounds.left - itemBounds.left).assertIsEqualTo(
            indicatorHorizontalPadding,
            "indicator start paadding",
        )
        (iconBounds.top - itemBounds.top).assertIsEqualTo(
            indicatorVerticalPadding,
            "indicator top padding",
        )
        (itemBounds.right - iconBounds.right).assertIsEqualTo(
            indicatorHorizontalPadding,
            "indicator end padding",
        )
        (labelBounds.top - iconBounds.bottom).assertIsEqualTo(
            iconToLabelPadding,
            "indicator to label padding",
        )
    }

    @Test
    fun item_startIconPosition_sizeAndPosition() {
        rule.setMaterialContent(lightColorScheme()) {
            WideNavigationRailItem(
                modifier = Modifier.testTag("item"),
                railExpanded = true,
                icon = { Icon(Icons.Filled.Favorite, null, Modifier.testTag("icon")) },
                label = { Text("Label", modifier = Modifier.testTag("label")) },
                selected = true,
                onClick = {},
            )
        }

        val itemBounds = rule.onNodeWithTag("item").getUnclippedBoundsInRoot()
        val iconBounds =
            rule.onNodeWithTag("icon", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val labelBounds =
            rule.onNodeWithTag("label", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val verticalPadding =
            (NavigationRailHorizontalItemTokens.ActiveIndicatorHeight -
                NavigationRailBaselineItemTokens.IconSize) / 2
        val horizontalPadding = NavigationRailHorizontalItemTokens.FullWidthLeadingSpace

        (iconBounds.left - itemBounds.left).assertIsEqualTo(
            WNRItemHorizontalPadding + horizontalPadding,
            "start padding",
        )
        (iconBounds.top - itemBounds.top).assertIsEqualTo(verticalPadding, "top padding")
        (itemBounds.right - labelBounds.right).assertIsEqualTo(horizontalPadding, "end padding")
        (itemBounds.bottom - iconBounds.bottom).assertIsEqualTo(verticalPadding, "bottom padding")
        (labelBounds.left - iconBounds.right).assertIsEqualTo(
            NavigationRailHorizontalItemTokens.IconLabelSpace,
            "icon to label space",
        )
    }

    @Test
    fun item_topIconPosition_customIndicatorPadding() {
        rule.setMaterialContent(lightColorScheme()) {
            WideNavigationRailItem(
                modifier = Modifier.testTag("item").background(Color.Red),
                railExpanded = false,
                icon = { Icon(Icons.Filled.Favorite, null, Modifier.testTag("icon")) },
                label = { Text("Label", modifier = Modifier.testTag("label")) },
                selected = true,
                onClick = {},
                indicatorPadding =
                    WideNavigationRailItemDefaults.indicatorPadding(
                        collapsedPadding = PaddingValues(horizontal = 5.dp, vertical = 3.dp),
                        railExpanded = false,
                    ),
            )
        }

        val itemBounds = rule.onNodeWithTag("item").getUnclippedBoundsInRoot()
        val iconBounds =
            rule.onNodeWithTag("icon", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val labelBounds =
            rule.onNodeWithTag("label", useUnmergedTree = true).getUnclippedBoundsInRoot()

        val horizontalPadding = WNRItemHorizontalPadding + 5.dp
        val bottomPadding = NavigationRailVerticalItemTokens.IconLabelSpace + 3.dp

        (iconBounds.left - itemBounds.left).assertIsEqualTo(horizontalPadding, "start padding")
        (iconBounds.top - itemBounds.top).assertIsEqualTo(3.dp, "top padding")
        (itemBounds.right - iconBounds.right).assertIsEqualTo(horizontalPadding, "end padding")
        (labelBounds.top - iconBounds.bottom).assertIsEqualTo(bottomPadding, "bottom padding")
    }

    @Test
    fun item_startIconPosition_customIndicatorPadding() {
        rule.setMaterialContent(lightColorScheme()) {
            WideNavigationRailItem(
                modifier = Modifier.testTag("item"),
                railExpanded = true,
                icon = { Icon(Icons.Filled.Favorite, null, Modifier.testTag("icon")) },
                label = { Text("Label", modifier = Modifier.testTag("label")) },
                selected = true,
                onClick = {},
                indicatorPadding =
                    WideNavigationRailItemDefaults.indicatorPadding(
                        expandedPadding = PaddingValues(horizontal = 3.dp, vertical = 13.dp),
                        railExpanded = true,
                    ),
            )
        }

        val itemBounds = rule.onNodeWithTag("item").getUnclippedBoundsInRoot()
        val iconBounds =
            rule.onNodeWithTag("icon", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val labelBounds =
            rule.onNodeWithTag("label", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val horizontalPadding = WNRItemHorizontalPadding + 3.dp

        (iconBounds.left - itemBounds.left).assertIsEqualTo(horizontalPadding, "start padding")
        (iconBounds.top - itemBounds.top).assertIsEqualTo(13.dp, "top padding")
        (itemBounds.right - labelBounds.right).assertIsEqualTo(3.dp, "end padding")
        (itemBounds.bottom - iconBounds.bottom).assertIsEqualTo(13.dp, "bottom padding")
    }

    @Test
    fun item_customColors() {
        rule.setMaterialContent(lightColorScheme()) {
            val customColors =
                WideNavigationRailItemDefaults.colors(
                    selectedIconColor = Color.Red,
                    unselectedTextColor = Color.Green,
                )

            WideNavigationRail {
                WideNavigationRailItem(
                    railExpanded = false,
                    colors = customColors,
                    icon = { Truth.assertThat(LocalContentColor.current).isEqualTo(Color.Red) },
                    label = {
                        Truth.assertThat(LocalContentColor.current)
                            .isEqualTo(NavigationRailColorTokens.ItemActiveLabelText.value)
                    },
                    selected = true,
                    onClick = {},
                )
                WideNavigationRailItem(
                    railExpanded = false,
                    colors = customColors,
                    icon = {
                        Truth.assertThat(LocalContentColor.current)
                            .isEqualTo(NavigationRailColorTokens.ItemInactiveLabelText.value)
                    },
                    label = { Truth.assertThat(LocalContentColor.current).isEqualTo(Color.Green) },
                    selected = false,
                    onClick = {},
                )
            }
        }
    }

    @Test
    fun header_position() {
        rule.setMaterialContent(lightColorScheme()) {
            WideNavigationRail(header = { Box(Modifier.testTag("header").size(10.dp)) }) {
                WideNavigationRailItem(
                    modifier = Modifier.testTag("item"),
                    railExpanded = false,
                    icon = { Icon(Icons.Filled.Favorite, null) },
                    label = { Text("ItemText") },
                    selected = true,
                    onClick = {},
                )
            }
        }

        val headerBounds = rule.onNodeWithTag("header").getUnclippedBoundsInRoot()

        // Header should always be at the top.
        rule
            .onNodeWithTag("header", useUnmergedTree = true)
            .assertTopPositionInRootIsEqualTo(verticalPadding)
            .assertLeftPositionInRootIsEqualTo(0.dp)

        // Item should be `HeaderPadding` below the header in top arrangement.
        rule
            .onNodeWithTag("item", useUnmergedTree = true)
            .assertTopPositionInRootIsEqualTo(
                verticalPadding +
                    headerBounds.height +
                    NavigationRailBaselineItemTokens.HeaderSpaceMinimum
            )
    }

    @Test
    fun header_position_centeredArrangement() {
        rule.setMaterialContent(lightColorScheme()) {
            val windowInsets =
                if (SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                    WindowInsets()
                } else {
                    WideNavigationRailDefaults.windowInsets
                }
            WideNavigationRail(
                modifier = Modifier.testTag("rail"),
                arrangement = Arrangement.Center,
                header = { Box(Modifier.testTag("header").size(10.dp)) },
                windowInsets = windowInsets,
            ) {
                WideNavigationRailItem(
                    modifier = Modifier.testTag("item"),
                    railExpanded = false,
                    icon = { Icon(Icons.Filled.Favorite, null) },
                    label = { Text("ItemText") },
                    selected = true,
                    onClick = {},
                )
            }
        }

        val railBounds = rule.onNodeWithTag("rail").getUnclippedBoundsInRoot()
        val itemBounds = rule.onNodeWithTag("item").getUnclippedBoundsInRoot()

        // Header should always be at the top.
        rule
            .onNodeWithTag("header", useUnmergedTree = true)
            .assertTopPositionInRootIsEqualTo(verticalPadding)
            .assertLeftPositionInRootIsEqualTo(0.dp)
        // Assert item is centered.
        rule
            .onNodeWithTag("item", useUnmergedTree = true)
            .assertTopPositionInRootIsEqualTo((railBounds.height - itemBounds.height) / 2)
    }

    @Test
    fun header_position_bottomArrangement() {
        rule.setMaterialContent(lightColorScheme()) {
            val windowInsets =
                if (SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                    WindowInsets()
                } else {
                    WideNavigationRailDefaults.windowInsets
                }
            WideNavigationRail(
                modifier = Modifier.testTag("rail"),
                arrangement = Arrangement.Bottom,
                header = { Box(Modifier.testTag("header").size(10.dp)) },
                windowInsets = windowInsets,
            ) {
                WideNavigationRailItem(
                    modifier = Modifier.testTag("item"),
                    railExpanded = false,
                    icon = { Icon(Icons.Filled.Favorite, null) },
                    label = { Text("ItemText") },
                    selected = true,
                    onClick = {},
                )
            }
        }

        val railBounds = rule.onNodeWithTag("rail").getUnclippedBoundsInRoot()
        val itemBounds = rule.onNodeWithTag("item").getUnclippedBoundsInRoot()

        // Header should always be at the top.
        rule
            .onNodeWithTag("header", useUnmergedTree = true)
            .assertTopPositionInRootIsEqualTo(verticalPadding)
            .assertLeftPositionInRootIsEqualTo(0.dp)
        // Assert item is at the bottom.
        rule
            .onNodeWithTag("item", useUnmergedTree = true)
            .assertTopPositionInRootIsEqualTo((railBounds.height - itemBounds.height))
    }

    @Test
    fun railItem_startsExpanded_collapsesToTop_updatesLabelTextStyle() {
        var railExpanded by mutableStateOf(true)
        var capturedStyle: TextStyle? = null
        lateinit var expectedTopStyle: TextStyle
        lateinit var expectedStartStyle: TextStyle

        rule.setMaterialContent(lightColorScheme()) {
            val baseStyle = LocalTextStyle.current
            expectedTopStyle = baseStyle.merge(NavigationRailVerticalItemTokens.LabelTextFont.value)
            expectedStartStyle =
                baseStyle.merge(NavigationRailHorizontalItemTokens.LabelTextFont.value)

            WideNavigationRailItem(
                railExpanded = railExpanded,
                icon = { Icon(Icons.Filled.Favorite, null) },
                label = {
                    capturedStyle = LocalTextStyle.current
                    Text("ItemText")
                },
                selected = true,
                onClick = {},
            )
        }

        rule.runOnIdle { assertThat(capturedStyle).isEqualTo(expectedStartStyle) }

        rule.mainClock.autoAdvance = false
        railExpanded = false
        // Frame 1 launches animateTo(0f); +48ms reaches playTime = 32ms (progress ~= 0.78f > 0.5f).
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(48L)

        rule.runOnUiThread { assertThat(capturedStyle).isEqualTo(expectedStartStyle) }

        // +64ms reaches playTime = 96ms (progress ~= 0.23f < 0.5f), crossing midpoint
        // mid-animation.
        rule.mainClock.advanceTimeBy(64L)

        rule.runOnUiThread { assertThat(capturedStyle).isEqualTo(expectedTopStyle) }

        rule.mainClock.autoAdvance = true
        rule.runOnIdle { assertThat(capturedStyle).isEqualTo(expectedTopStyle) }
    }

    @Test
    fun railItem_expandsFromTopToStart_switchesLabelTextStyleAtMidpoint() {
        var railExpanded by mutableStateOf(false)
        var capturedStyle: TextStyle? = null
        lateinit var expectedTopStyle: TextStyle
        lateinit var expectedStartStyle: TextStyle

        rule.setMaterialContent(lightColorScheme()) {
            val baseStyle = LocalTextStyle.current
            expectedTopStyle = baseStyle.merge(NavigationRailVerticalItemTokens.LabelTextFont.value)
            expectedStartStyle =
                baseStyle.merge(NavigationRailHorizontalItemTokens.LabelTextFont.value)

            WideNavigationRailItem(
                railExpanded = railExpanded,
                icon = { Icon(Icons.Filled.Favorite, null) },
                label = {
                    capturedStyle = LocalTextStyle.current
                    Text("ItemText")
                },
                selected = true,
                onClick = {},
            )
        }

        rule.runOnIdle { assertThat(capturedStyle).isEqualTo(expectedTopStyle) }

        rule.mainClock.autoAdvance = false
        railExpanded = true
        // Frame 1 launches animateTo(1f); +48ms reaches playTime = 32ms (progress ~= 0.22f < 0.5f).
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(48L)

        rule.runOnUiThread { assertThat(capturedStyle).isEqualTo(expectedTopStyle) }

        // +64ms reaches playTime = 96ms (progress ~= 0.77f > 0.5f), crossing midpoint
        // mid-animation.
        rule.mainClock.advanceTimeBy(64L)

        rule.runOnUiThread { assertThat(capturedStyle).isEqualTo(expectedStartStyle) }

        rule.mainClock.autoAdvance = true
        rule.runOnIdle { assertThat(capturedStyle).isEqualTo(expectedStartStyle) }
    }

    @Test
    fun railItem_typographyUpdates_updatesLabelTextStyle() {
        var railExpanded by mutableStateOf(false)
        var typography by
            mutableStateOf(
                Typography(
                    labelMedium = TextStyle(fontSize = 11.sp),
                    labelLarge = TextStyle(fontSize = 15.sp),
                )
            )
        var capturedStyle: TextStyle? = null

        rule.setContent {
            MaterialTheme(colorScheme = lightColorScheme(), typography = typography) {
                WideNavigationRailItem(
                    railExpanded = railExpanded,
                    icon = { Icon(Icons.Filled.Favorite, null) },
                    label = {
                        capturedStyle = LocalTextStyle.current
                        Text("ItemText")
                    },
                    selected = true,
                    onClick = {},
                )
            }
        }

        rule.runOnIdle { assertThat(capturedStyle?.fontSize).isEqualTo(11.sp) }

        // Update only labelMedium while collapsed, leaving labelLarge unchanged.
        typography =
            Typography(
                labelMedium = TextStyle(fontSize = 13.sp),
                labelLarge = TextStyle(fontSize = 15.sp),
            )
        rule.runOnIdle { assertThat(capturedStyle?.fontSize).isEqualTo(13.sp) }

        railExpanded = true
        rule.runOnIdle { assertThat(capturedStyle?.fontSize).isEqualTo(15.sp) }

        // Update only labelLarge while already expanded.
        typography =
            Typography(
                labelMedium = TextStyle(fontSize = 13.sp),
                labelLarge = TextStyle(fontSize = 17.sp),
            )
        rule.runOnIdle { assertThat(capturedStyle?.fontSize).isEqualTo(17.sp) }
    }
}
