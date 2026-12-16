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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.tokens.NavigationBarTokens
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.testutils.assertIsEqualTo
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.google.common.truth.Truth
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
class FloatingNavigationBarTest {
    @get:Rule val rule = createComposeRule()

    private val iconSize = 24.dp
    private val labelWidth = 40.dp
    private val labelHeight = 16.dp

    @Test
    fun floatingNavigationBarItem_defaultMinSize_enforcesMinDimensionsForShortLabel() {
        rule.setMaterialContent(lightColorScheme()) {
            FloatingNavigationBarItem(
                modifier = Modifier.testTag("item"),
                label = { Text("A") },
                selected = true,
                onClick = {},
            )
        }

        rule
            .onNodeWithTag("item")
            .assertWidthIsEqualTo(FloatingNavigationBarItemTokens.ActiveIndicatorMinWidth)
            .assertHeightIsEqualTo(FloatingNavigationBarItemTokens.ActiveIndicatorHeight)
    }

    @Test
    fun floatingNavigationBarItem_defaultTopIconPosition_placesIconAboveLabelWithZeroSpacing() {
        rule.setMaterialContent(lightColorScheme()) {
            FloatingNavigationBarItem(
                modifier = Modifier.testTag("item"),
                icon = { Box(Modifier.size(iconSize).testTag("icon")) },
                label = { Box(Modifier.size(labelWidth, labelHeight).testTag("label")) },
                selected = true,
                onClick = {},
            )
        }

        val itemBounds = rule.onNodeWithTag("item").getUnclippedBoundsInRoot()
        val iconBounds =
            rule.onNodeWithTag("icon", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val labelBounds =
            rule.onNodeWithTag("label", useUnmergedTree = true).getUnclippedBoundsInRoot()

        itemBounds.width.assertIsEqualTo(FloatingNavigationBarItemTokens.ActiveIndicatorMinWidth)
        itemBounds.height.assertIsEqualTo(FloatingNavigationBarItemTokens.ActiveIndicatorHeight)
        (labelBounds.top - iconBounds.bottom).assertIsEqualTo(
            FloatingNavigationBarItemTokens.TopIconToLabelSpacing
        )
    }

    @Test
    fun floatingNavigationBarItem_startIconPosition_placesIconAtStartWithSpacing() {
        rule.setMaterialContent(lightColorScheme()) {
            FloatingNavigationBarItem(
                modifier = Modifier.testTag("item"),
                icon = { Box(Modifier.size(iconSize).testTag("icon")) },
                label = { Box(Modifier.size(labelWidth, labelHeight).testTag("label")) },
                iconPosition = NavigationItemIconPosition.Start,
                selected = true,
                onClick = {},
            )
        }

        val itemBounds = rule.onNodeWithTag("item").getUnclippedBoundsInRoot()
        val iconBounds =
            rule.onNodeWithTag("icon", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val labelBounds =
            rule.onNodeWithTag("label", useUnmergedTree = true).getUnclippedBoundsInRoot()

        itemBounds.height.assertIsEqualTo(FloatingNavigationBarItemTokens.ActiveIndicatorHeight)
        (labelBounds.left - iconBounds.right).assertIsEqualTo(
            FloatingNavigationBarItemTokens.StartIconToLabelSpacing
        )
    }

    @Test
    fun floatingNavigationBarItem_startIconPosition_twoLineLabelFitsWithinMinHeight() {
        rule.setMaterialContent(lightColorScheme()) {
            FloatingNavigationBarItem(
                modifier = Modifier.testTag("item").width(120.dp),
                icon = { Icon(Icons.Filled.Favorite, contentDescription = null) },
                label = { Text("Two line label", maxLines = 2) },
                iconPosition = NavigationItemIconPosition.Start,
                selected = true,
                onClick = {},
            )
        }

        rule
            .onNodeWithTag("item")
            .assertHeightIsEqualTo(FloatingNavigationBarItemTokens.ActiveIndicatorHeight)
    }

    @Test
    fun floatingNavigationBarItem_respectsLocalMinimumInteractiveComponentSize() {
        var minInteractiveSize by mutableStateOf(64.dp)

        rule.setMaterialContent(lightColorScheme()) {
            CompositionLocalProvider(
                LocalMinimumInteractiveComponentSize provides minInteractiveSize
            ) {
                FloatingNavigationBarItem(
                    modifier = Modifier.testTag("item"),
                    label = { Text("A") },
                    selected = true,
                    onClick = {},
                )
            }
        }

        // 64.dp exceeds ActiveIndicatorHeight (56.dp) but is smaller than ActiveIndicatorMinWidth
        // (72.dp).
        rule
            .onNodeWithTag("item")
            .assertWidthIsEqualTo(FloatingNavigationBarItemTokens.ActiveIndicatorMinWidth)
            .assertHeightIsEqualTo(64.dp)

        // 80.dp exceeds both ActiveIndicatorMinWidth (72.dp) and ActiveIndicatorHeight (56.dp).
        minInteractiveSize = 80.dp
        rule.waitForIdle()
        rule.onNodeWithTag("item").assertWidthIsEqualTo(80.dp).assertHeightIsEqualTo(80.dp)
    }

    @Test
    fun floatingNavigationBarItem_customColors() {
        rule.setMaterialContent(lightColorScheme()) {
            val customColors =
                FloatingNavigationBarItemDefaults.colors(
                    selectedIconColor = Color.Red,
                    selectedTextColor = Color.Blue,
                    unselectedTextColor = Color.Green,
                    disabledIconColor = Color.Gray,
                    disabledTextColor = Color.Magenta,
                )

            Row {
                FloatingNavigationBarItem(
                    colors = customColors,
                    icon = { Truth.assertThat(LocalContentColor.current).isEqualTo(Color.Red) },
                    label = { Truth.assertThat(LocalContentColor.current).isEqualTo(Color.Blue) },
                    selected = true,
                    onClick = {},
                )
                FloatingNavigationBarItem(
                    colors = customColors,
                    iconPosition = NavigationItemIconPosition.Start,
                    icon = { Truth.assertThat(LocalContentColor.current).isEqualTo(Color.Red) },
                    label = { Truth.assertThat(LocalContentColor.current).isEqualTo(Color.Blue) },
                    selected = true,
                    onClick = {},
                )
                FloatingNavigationBarItem(
                    colors = customColors,
                    icon = {
                        Truth.assertThat(LocalContentColor.current)
                            .isEqualTo(NavigationBarTokens.ItemInactiveIconColor.value)
                    },
                    label = { Truth.assertThat(LocalContentColor.current).isEqualTo(Color.Green) },
                    selected = false,
                    onClick = {},
                )
                FloatingNavigationBarItem(
                    enabled = false,
                    colors = customColors,
                    icon = { Truth.assertThat(LocalContentColor.current).isEqualTo(Color.Gray) },
                    label = {
                        Truth.assertThat(LocalContentColor.current).isEqualTo(Color.Magenta)
                    },
                    selected = false,
                    onClick = {},
                )
            }
        }
    }

    @Test
    fun floatingNavigationBarItemDefaults_colors_defaultAndUnspecifiedEquality() {
        var defaultColors: NavigationItemColors? = null
        var specifiedDefaultColors: NavigationItemColors? = null
        var unspecifiedColors: NavigationItemColors? = null

        rule.setMaterialContent(lightColorScheme()) {
            defaultColors = FloatingNavigationBarItemDefaults.colors()
            specifiedDefaultColors =
                FloatingNavigationBarItemDefaults.colors(
                    selectedIconColor = NavigationBarTokens.ItemActiveIconColor.value
                )
            unspecifiedColors =
                FloatingNavigationBarItemDefaults.colors(
                    unselectedIconColor = Color.Unspecified,
                    unselectedTextColor = Color.Unspecified,
                )
        }

        rule.runOnIdle {
            Truth.assertThat(specifiedDefaultColors).isEqualTo(defaultColors)
            Truth.assertThat(unspecifiedColors).isEqualTo(defaultColors)
        }
    }

    @Test
    fun floatingNavigationBarItem_defaultSemantics_andClick() {
        var selectedItem by mutableStateOf(0)

        rule.setMaterialContent(lightColorScheme()) {
            Row {
                FloatingNavigationBarItem(
                    modifier = Modifier.testTag("item0"),
                    icon = { Icon(Icons.Filled.Favorite, null) },
                    label = { Text("First") },
                    selected = selectedItem == 0,
                    onClick = { selectedItem = 0 },
                )
                FloatingNavigationBarItem(
                    modifier = Modifier.testTag("item1"),
                    icon = { Icon(Icons.Filled.Favorite, null) },
                    label = { Text("Second") },
                    selected = selectedItem == 1,
                    onClick = { selectedItem = 1 },
                )
            }
        }

        rule
            .onNodeWithTag("item0")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .assertIsSelected()
            .assertIsEnabled()
            .assertHasClickAction()

        rule
            .onNodeWithTag("item1")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .assertIsNotSelected()
            .assertIsEnabled()
            .assertHasClickAction()
            .performClick()

        rule.onNodeWithTag("item0").assertIsNotSelected()
        rule.onNodeWithTag("item1").assertIsSelected()
    }

    @Test
    fun floatingNavigationBarItem_disabledSemantics_andNoClicks() {
        var clicks = 0

        rule.setMaterialContent(lightColorScheme()) {
            FloatingNavigationBarItem(
                enabled = false,
                modifier = Modifier.testTag("item"),
                icon = { Icon(Icons.Filled.Favorite, null) },
                label = { Text("ItemText") },
                selected = false,
                onClick = { clicks++ },
            )
        }

        rule
            .onNodeWithTag("item")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .assertIsNotSelected()
            .assertIsNotEnabled()
            .assertHasClickAction()
            .performClick()

        rule.runOnIdle { Truth.assertThat(clicks).isEqualTo(0) }
    }
}
