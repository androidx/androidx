/*
 * Copyright 2022 The Android Open Source Project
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
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollIndicatorState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.onConsumedWindowInsetsChanged
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.tokens.SearchBarTokens
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.testutils.assertContainsColor
import androidx.compose.testutils.assertDoesNotContainColor
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.Ref
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.LayoutDirection
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEqualTo
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalMaterial3Api::class)
@MediumTest
@RunWith(AndroidJUnit4::class)
class SearchBarTest {
    @get:Rule val rule = createComposeRule()

    private val originalFlagValue =
        ComposeMaterial3Flags.isDockedSearchBarMatchCollapsedWidthEnabled

    @After
    fun resetFlag() {
        ComposeMaterial3Flags.isDockedSearchBarMatchCollapsedWidthEnabled = originalFlagValue
    }

    private val SearchBarTestTag = "SearchBar"
    private val ScrollableContentTestTag = "Scrollable"
    private val CollapsedInputFieldTestTag = "CollapsedInputField"
    private val ExpandedInputFieldTestTag = "ExpandedInputField"
    private val IconTestTag = "Icon"
    private val BackTestTag = "Back"
    private val ContentTestTag = "Content"
    private val BoxTestTag = "BoxTestTag"

    @Suppress("DEPRECATION")
    @Test
    fun searchBar_becomesExpandedAndFocusedOnClick_andNotExpandedAndUnfocusedOnBack() {
        rule.setMaterialContent(lightColorScheme()) {
            Box(Modifier.fillMaxSize()) {
                val dispatcher = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
                var expanded by remember { mutableStateOf(false) }

                // Extra item for initial focus.
                Box(Modifier.size(10.dp).focusable())

                SearchBar(
                    modifier = Modifier.testTag(SearchBarTestTag),
                    inputField = {
                        SearchBarDefaults.InputField(
                            state = rememberTextFieldState("Query"),
                            onSearch = {},
                            expanded = expanded,
                            onExpandedChange = { expanded = it },
                        )
                    },
                    expanded = expanded,
                    onExpandedChange = { expanded = it },
                ) {
                    Button(
                        onClick = { dispatcher.onBackPressed() },
                        modifier = Modifier.testTag(BackTestTag),
                        content = { Text("Content") },
                    )
                }
            }
        }

        // For the purposes of this test, the content is the back button
        rule.onNodeWithTag(BackTestTag).assertDoesNotExist()

        rule.onNodeWithTag(SearchBarTestTag).performClick()
        rule.onNodeWithTag(BackTestTag).assertIsDisplayed()
        // onNodeWithText instead of onNodeWithTag to access the underlying text field
        rule.onNodeWithText("Query").assertIsFocused()

        rule.onNodeWithTag(BackTestTag).performClick()
        rule.onNodeWithTag(BackTestTag).assertDoesNotExist()
        rule.onNodeWithText("Query").assertIsNotFocused()
    }

    @Suppress("DEPRECATION")
    @Test
    fun searchBar_doesNotOverwriteFocusOfOtherComponents() {
        val focusRequester = FocusRequester()
        rule.setMaterialContent(lightColorScheme()) {
            Column(Modifier.fillMaxSize()) {
                SearchBar(
                    modifier = Modifier.testTag(SearchBarTestTag),
                    inputField = {
                        SearchBarDefaults.InputField(
                            state = rememberTextFieldState("Query"),
                            onSearch = {},
                            expanded = false,
                            onExpandedChange = {},
                        )
                    },
                    expanded = false,
                    onExpandedChange = {},
                    content = {},
                )
                TextField(
                    value = "",
                    onValueChange = {},
                    modifier = Modifier.testTag("SIBLING").focusRequester(focusRequester),
                )
            }
        }

        rule.runOnIdle { focusRequester.requestFocus() }

        rule.onNodeWithTag("SIBLING").assertIsFocused()

        rule.onNodeWithTag(SearchBarTestTag).performClick()
        rule.onNodeWithText("Query").assertIsFocused()
    }

    @Suppress("DEPRECATION")
    @Test
    fun searchBar_onImeAction_executesSearchCallback() {
        var capturedSearchQuery = ""

        rule.setMaterialContent(lightColorScheme()) {
            Box(Modifier.fillMaxSize()) {
                var expanded by remember { mutableStateOf(true) }

                SearchBar(
                    inputField = {
                        SearchBarDefaults.InputField(
                            state = rememberTextFieldState("Query"),
                            onSearch = { capturedSearchQuery = it },
                            expanded = expanded,
                            onExpandedChange = { expanded = it },
                        )
                    },
                    expanded = expanded,
                    onExpandedChange = { expanded = it },
                    content = { Text("Content") },
                )
            }
        }
        // onNodeWithText instead of onNodeWithTag to access the underlying text field
        rule.onNodeWithText("Query").performImeAction()
        assertThat(capturedSearchQuery).isEqualTo("Query")
    }

    @Suppress("DEPRECATION")
    @Test
    fun searchBar_notExpandedSize() {
        rule
            .setMaterialContentForSizeAssertions {
                SearchBar(
                    inputField = {
                        SearchBarDefaults.InputField(
                            state = rememberTextFieldState(),
                            onSearch = {},
                            expanded = false,
                            onExpandedChange = {},
                            placeholder = { Text("Hint") },
                        )
                    },
                    expanded = false,
                    onExpandedChange = {},
                    content = {},
                )
            }
            .assertWidthIsEqualTo(SearchBarMinWidth)
            .assertHeightIsEqualTo(SearchBarDefaults.InputFieldHeight + SearchBarVerticalPadding)
    }

    @Suppress("DEPRECATION")
    @Test
    fun searchBar_expandedSize() {
        val totalHeight = 500.dp
        val totalWidth = 325.dp
        val searchBarSize = Ref<IntSize>()

        rule.setMaterialContent(lightColorScheme()) {
            Box(Modifier.size(width = totalWidth, height = totalHeight)) {
                SearchBar(
                    modifier = Modifier.onGloballyPositioned { searchBarSize.value = it.size },
                    inputField = {
                        SearchBarDefaults.InputField(
                            state = rememberTextFieldState(),
                            onSearch = {},
                            expanded = true,
                            onExpandedChange = {},
                            placeholder = { Text("Hint") },
                        )
                    },
                    expanded = true,
                    onExpandedChange = {},
                    content = { Text("Content") },
                )
            }
        }

        rule.runOnIdleWithDensity {
            assertThat(searchBarSize.value?.width).isEqualTo(totalWidth.roundToPx())
            assertThat(searchBarSize.value?.height).isEqualTo(totalHeight.roundToPx())
        }
    }

    @Suppress("DEPRECATION")
    @Test
    fun searchBar_usesAndConsumesWindowInsets() {
        val parentTopInset = 10
        val searchBarTopInset = 25

        val position = Ref<Offset>()
        lateinit var density: Density
        lateinit var childConsumedInsets: WindowInsets

        rule.setMaterialContent(lightColorScheme()) {
            density = LocalDensity.current
            Box(Modifier.windowInsetsPadding(WindowInsets(top = parentTopInset))) {
                SearchBar(
                    modifier =
                        Modifier.onGloballyPositioned { position.value = it.positionInRoot() },
                    windowInsets = WindowInsets(top = searchBarTopInset),
                    inputField = {
                        SearchBarDefaults.InputField(
                            state = rememberTextFieldState(),
                            onSearch = {},
                            expanded = true,
                            onExpandedChange = {},
                            placeholder = { Text("Hint") },
                        )
                    },
                    expanded = true,
                    onExpandedChange = {},
                ) {
                    Box(Modifier.onConsumedWindowInsetsChanged { childConsumedInsets = it })
                }
            }
        }

        assertThat(position.value!!.y.roundToInt()).isEqualTo(parentTopInset)
        assertThat(childConsumedInsets.getTop(density)).isEqualTo(searchBarTopInset)
    }

    @Suppress("DEPRECATION")
    @Test
    fun searchBar_clickingIconButton_doesNotExpandSearchBarItself() {
        var iconClicked = false

        rule.setMaterialContent(lightColorScheme()) {
            Box(Modifier.fillMaxSize()) {
                var expanded by remember { mutableStateOf(false) }

                SearchBar(
                    modifier = Modifier.testTag(SearchBarTestTag),
                    inputField = {
                        SearchBarDefaults.InputField(
                            state = rememberTextFieldState("Query"),
                            onSearch = {},
                            expanded = expanded,
                            onExpandedChange = { expanded = it },
                            trailingIcon = {
                                IconButton(
                                    onClick = { iconClicked = true },
                                    modifier = Modifier.testTag(IconTestTag),
                                ) {
                                    Icon(Icons.Default.MoreVert, null)
                                }
                            },
                        )
                    },
                    expanded = expanded,
                    onExpandedChange = { expanded = it },
                ) {
                    Text("Content")
                }
            }
        }

        rule.onNodeWithText("Content").assertDoesNotExist()

        // Click icon, not search bar
        rule.onNodeWithTag(IconTestTag).performClick()
        assertThat(iconClicked).isTrue()
        rule.onNodeWithText("Content").assertDoesNotExist()

        // Click search bar
        rule.onNodeWithTag(SearchBarTestTag).performClick()
        rule.onNodeWithText("Content").assertIsDisplayed()
    }

    @Suppress("DEPRECATION")
    @Test
    fun dockedSearchBar_becomesExpandedAndFocusedOnClick_andNotExpandedAndUnfocusedOnBack() {
        rule.setMaterialContent(lightColorScheme()) {
            Column(Modifier.fillMaxSize()) {
                val dispatcher = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
                var expanded by remember { mutableStateOf(false) }

                // Extra item for initial focus.
                Box(Modifier.size(10.dp).focusable())

                DockedSearchBar(
                    modifier = Modifier.testTag(SearchBarTestTag),
                    inputField = {
                        SearchBarDefaults.InputField(
                            state = rememberTextFieldState("Query"),
                            onSearch = {},
                            expanded = expanded,
                            onExpandedChange = { expanded = it },
                        )
                    },
                    expanded = expanded,
                    onExpandedChange = { expanded = it },
                ) {
                    Button(
                        onClick = { dispatcher.onBackPressed() },
                        modifier = Modifier.testTag(BackTestTag),
                        content = { Text("Content") },
                    )
                }
            }
        }

        // For the purposes of this test, the content is the back button
        rule.onNodeWithTag(BackTestTag).assertDoesNotExist()

        rule.onNodeWithTag(SearchBarTestTag).performClick()
        rule.onNodeWithTag(BackTestTag).assertIsDisplayed()
        // onNodeWithText instead of onNodeWithTag to access the underlying text field
        rule.onNodeWithText("Query").assertIsFocused()

        rule.onNodeWithTag(BackTestTag).performClick()
        rule.onNodeWithTag(BackTestTag).assertDoesNotExist()
        rule.onNodeWithText("Query").assertIsNotFocused()
    }

    @Suppress("DEPRECATION")
    @Test
    fun dockedSearchBar_doesNotOverwriteFocusOfOtherComponents() {
        val focusRequester = FocusRequester()
        rule.setMaterialContent(lightColorScheme()) {
            Column(Modifier.fillMaxSize()) {
                DockedSearchBar(
                    modifier = Modifier.testTag(SearchBarTestTag),
                    inputField = {
                        SearchBarDefaults.InputField(
                            state = rememberTextFieldState("Query"),
                            onSearch = {},
                            expanded = false,
                            onExpandedChange = {},
                        )
                    },
                    expanded = false,
                    onExpandedChange = {},
                    content = {},
                )
                TextField(
                    value = "",
                    onValueChange = {},
                    modifier = Modifier.testTag("SIBLING").focusRequester(focusRequester),
                )
            }
        }

        rule.runOnIdle { focusRequester.requestFocus() }

        rule.onNodeWithTag("SIBLING").assertIsFocused()

        rule.onNodeWithTag(SearchBarTestTag).performClick()
        rule.onNodeWithText("Query").assertIsFocused()
    }

    @Suppress("DEPRECATION")
    @Test
    fun dockedSearchBar_onImeAction_executesSearchCallback() {
        var capturedSearchQuery = ""

        rule.setMaterialContent(lightColorScheme()) {
            Box(Modifier.fillMaxSize()) {
                var expanded by remember { mutableStateOf(true) }

                DockedSearchBar(
                    inputField = {
                        SearchBarDefaults.InputField(
                            state = rememberTextFieldState("Query"),
                            onSearch = { capturedSearchQuery = it },
                            expanded = expanded,
                            onExpandedChange = { expanded = it },
                        )
                    },
                    expanded = expanded,
                    onExpandedChange = { expanded = it },
                    content = { Text("Content") },
                )
            }
        }
        // onNodeWithText instead of onNodeWithTag to access the underlying text field
        rule.onNodeWithText("Query").performImeAction()
        assertThat(capturedSearchQuery).isEqualTo("Query")
    }

    @Suppress("DEPRECATION")
    @Test
    fun dockedSearchBar_notExpandedSize() {
        rule
            .setMaterialContentForSizeAssertions {
                DockedSearchBar(
                    inputField = {
                        SearchBarDefaults.InputField(
                            state = rememberTextFieldState(),
                            onSearch = {},
                            expanded = false,
                            onExpandedChange = {},
                            placeholder = { Text("Hint") },
                        )
                    },
                    expanded = false,
                    onExpandedChange = {},
                    content = {},
                )
            }
            .assertWidthIsEqualTo(SearchBarMinWidth)
            .assertHeightIsEqualTo(SearchBarDefaults.InputFieldHeight)
    }

    @Suppress("DEPRECATION")
    @Test
    fun dockedSearchBar_expandedSize() {
        rule
            .setMaterialContentForSizeAssertions {
                DockedSearchBar(
                    inputField = {
                        SearchBarDefaults.InputField(
                            state = rememberTextFieldState(),
                            onSearch = {},
                            expanded = true,
                            onExpandedChange = {},
                            placeholder = { Text("Hint") },
                        )
                    },
                    expanded = true,
                    onExpandedChange = {},
                    content = { Text("Content") },
                )
            }
            .assertWidthIsEqualTo(SearchBarMinWidth)
            .assertHeightIsEqualTo(
                SearchBarDefaults.InputFieldHeight + DockedExpandedTableMinHeight
            )
    }

    @Suppress("DEPRECATION")
    @Test
    fun dockedSearchBar_expandedMaxHeight_usesWindowContainerSize() {
        val windowHeight = 450.dp
        val expectedTableMaxHeight = windowHeight * (2f / 3f)
        rule.setMaterialContent(lightColorScheme()) {
            val density = LocalDensity.current
            val windowInfo = LocalWindowInfo.current
            val constrainedWindowInfo =
                remember(density, windowInfo) {
                    object : WindowInfo by windowInfo {
                        override val containerSize =
                            with(density) { IntSize(400.dp.roundToPx(), windowHeight.roundToPx()) }
                    }
                }
            CompositionLocalProvider(LocalWindowInfo provides constrainedWindowInfo) {
                DockedSearchBar(
                    modifier = Modifier.testTag(SearchBarTestTag),
                    inputField = {
                        SearchBarDefaults.InputField(
                            state = rememberTextFieldState(),
                            onSearch = {},
                            expanded = true,
                            onExpandedChange = {},
                        )
                    },
                    expanded = true,
                    onExpandedChange = {},
                    content = { Box(Modifier.height(1000.dp)) },
                )
            }
        }

        rule
            .onNodeWithTag(SearchBarTestTag)
            .getUnclippedBoundsInRoot()
            .height
            .assertIsEqualTo(
                SearchBarDefaults.InputFieldHeight + expectedTableMaxHeight,
                "docked search bar expanded height",
                tolerance = 1.dp,
            )
    }

    @Suppress("DEPRECATION")
    @Test
    fun dockedSearchBar_expandedMaxHeight_usesLocalDensityOverContainerDpSize() {
        val overriddenDensity = Density(2f)
        val containerHeightPx = 900
        val expectedTableMaxHeight =
            with(overriddenDensity) { containerHeightPx.toDp() } * (2f / 3f)
        val expectedHeightPx =
            with(overriddenDensity) {
                (SearchBarDefaults.InputFieldHeight + expectedTableMaxHeight).roundToPx()
            }
        var actualHeightPx = 0

        rule.setMaterialContent(lightColorScheme()) {
            val windowInfo = LocalWindowInfo.current
            val constrainedWindowInfo =
                remember(windowInfo) {
                    object : WindowInfo by windowInfo {
                        override val containerSize = IntSize(800, containerHeightPx)
                        override val containerDpSize = DpSize(800.dp, 900.dp)
                    }
                }
            CompositionLocalProvider(
                LocalDensity provides overriddenDensity,
                LocalWindowInfo provides constrainedWindowInfo,
            ) {
                DockedSearchBar(
                    modifier = Modifier.onGloballyPositioned { actualHeightPx = it.size.height },
                    inputField = {
                        SearchBarDefaults.InputField(
                            state = rememberTextFieldState(),
                            onSearch = {},
                            expanded = true,
                            onExpandedChange = {},
                        )
                    },
                    expanded = true,
                    onExpandedChange = {},
                    content = { Box(Modifier.height(1000.dp)) },
                )
            }
        }

        rule.runOnIdle {
            assertThat(actualHeightPx.toFloat()).isWithin(1f).of(expectedHeightPx.toFloat())
        }
    }

    @Test
    fun expandedDockedSearchBar_expandedMaxHeight_usesWindowContainerSize() {
        var windowHeight = 0.dp
        rule.setMaterialContent(lightColorScheme()) {
            val density = LocalDensity.current
            windowHeight = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
            val state = rememberSearchBarState(initialValue = SearchBarValue.Expanded)
            ExpandedDockedSearchBar(
                modifier = Modifier.testTag(SearchBarTestTag),
                state = state,
                inputField = {
                    InputField(searchBarState = state, textFieldState = rememberTextFieldState())
                },
                content = { Box(Modifier.height(2000.dp)) },
            )
        }

        rule
            .onNodeWithTag(SearchBarTestTag)
            .getUnclippedBoundsInRoot()
            .height
            .assertIsEqualTo(
                windowHeight * (2f / 3f),
                "expanded docked search bar height",
                tolerance = 1.dp,
            )
    }

    @Suppress("DEPRECATION")
    @Test
    fun dockedSearchBar_expandedMaxHeight_clampsNegativeWindowContainerHeight() {
        rule.setMaterialContent(lightColorScheme()) {
            val windowInfo = LocalWindowInfo.current
            val negativeWindowInfo =
                remember(windowInfo) {
                    object : WindowInfo by windowInfo {
                        override val containerSize = IntSize(Int.MIN_VALUE, Int.MIN_VALUE)
                    }
                }
            CompositionLocalProvider(LocalWindowInfo provides negativeWindowInfo) {
                DockedSearchBar(
                    modifier = Modifier.testTag(SearchBarTestTag),
                    inputField = {
                        SearchBarDefaults.InputField(
                            state = rememberTextFieldState(),
                            onSearch = {},
                            expanded = true,
                            onExpandedChange = {},
                        )
                    },
                    expanded = true,
                    onExpandedChange = {},
                    content = { Box(Modifier.height(1000.dp)) },
                )
            }
        }

        rule
            .onNodeWithTag(SearchBarTestTag)
            .getUnclippedBoundsInRoot()
            .height
            .assertIsEqualTo(
                SearchBarDefaults.InputFieldHeight,
                "docked search bar expanded height",
                tolerance = 1.dp,
            )
    }

    @Suppress("DEPRECATION")
    @Test
    fun dockedSearchBar_clickingIconButton_doesNotExpandSearchBarItself() {
        var iconClicked = false

        rule.setMaterialContent(lightColorScheme()) {
            Box(Modifier.fillMaxSize()) {
                var expanded by remember { mutableStateOf(false) }

                DockedSearchBar(
                    modifier = Modifier.testTag(SearchBarTestTag),
                    inputField = {
                        SearchBarDefaults.InputField(
                            state = rememberTextFieldState("Query"),
                            onSearch = {},
                            expanded = expanded,
                            onExpandedChange = { expanded = it },
                            trailingIcon = {
                                IconButton(
                                    onClick = { iconClicked = true },
                                    modifier = Modifier.testTag(IconTestTag),
                                ) {
                                    Icon(Icons.Default.MoreVert, null)
                                }
                            },
                        )
                    },
                    expanded = expanded,
                    onExpandedChange = { expanded = it },
                ) {
                    Text("Content")
                }
            }
        }

        rule.onNodeWithText("Content").assertDoesNotExist()

        // Click icon, not search bar
        rule.onNodeWithTag(IconTestTag).performClick()
        assertThat(iconClicked).isTrue()
        rule.onNodeWithText("Content").assertDoesNotExist()

        // Click search bar
        rule.onNodeWithTag(SearchBarTestTag).performClick()
        rule.onNodeWithText("Content").assertIsDisplayed()
    }

    // Tests for new search bar APIs below this section

    @SdkSuppress(maxSdkVersion = 35) // b/441508123
    @Ignore("b/548075414")
    @Suppress("DEPRECATION")
    @Test
    fun newSearchBar_becomesExpandedAndFocusedOnClick_andCollapsedAndUnfocusedOnBack() {
        var softwareKeyboardController: SoftwareKeyboardController? = null
        var isInTouchMode = false
        rule.setMaterialContent(lightColorScheme()) {
            val inputModeManager = LocalInputModeManager.current

            SideEffect { isInTouchMode = inputModeManager.requestInputMode(InputMode.Touch) }

            Box(Modifier.fillMaxSize()) {
                val searchBarState = rememberSearchBarState()
                val textFieldState = rememberTextFieldState("Query")

                // Extra item for initial focus.
                Box(Modifier.size(10.dp).focusable())

                SearchBar(
                    modifier = Modifier.testTag(SearchBarTestTag),
                    state = searchBarState,
                    inputField = {
                        InputField(
                            searchBarState = searchBarState,
                            textFieldState = textFieldState,
                            modifier = Modifier.testTag(CollapsedInputFieldTestTag),
                        )
                    },
                )
                ExpandedFullScreenSearchBar(
                    state = searchBarState,
                    inputField = {
                        softwareKeyboardController = LocalSoftwareKeyboardController.current
                        InputField(
                            searchBarState = searchBarState,
                            textFieldState = textFieldState,
                            modifier = Modifier.testTag(ExpandedInputFieldTestTag),
                        )
                    },
                ) {
                    Text("Content", modifier = Modifier.testTag(ContentTestTag))
                }
            }
        }
        assumeTrue(isInTouchMode)

        rule.onNodeWithTag(ContentTestTag).assertDoesNotExist()

        rule.onNodeWithTag(SearchBarTestTag).performClick()
        rule.waitForIdle()

        rule.onNodeWithTag(ContentTestTag).assertIsDisplayed()
        rule.onNodeWithTag(ExpandedInputFieldTestTag).assertIsFocused()

        softwareKeyboardController?.hide()
        rule.waitForIdle()

        // Dismiss search bar
        Espresso.pressBack()
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(200L)

        rule.onNodeWithTag(ContentTestTag).assertDoesNotExist()
        rule.onNodeWithTag(ExpandedInputFieldTestTag).assertDoesNotExist()
        rule.onNodeWithTag(CollapsedInputFieldTestTag).assertIsNotFocused()
    }

    @OptIn(ExperimentalTestApi::class)
    @Suppress("DEPRECATION")
    @Test
    fun newSearchBar_expansionBehavior_inNonTouchMode() {
        val focusRequester = FocusRequester()
        var softwareKeyboardController: SoftwareKeyboardController? = null
        lateinit var searchBarState: SearchBarState
        var isInKeyboardMode = false
        rule.setMaterialContent(lightColorScheme()) {
            val textFieldState = rememberTextFieldState()
            searchBarState = rememberSearchBarState()
            val inputModeManager = LocalInputModeManager.current

            SideEffect { isInKeyboardMode = inputModeManager.requestInputMode(InputMode.Keyboard) }

            Box(Modifier.fillMaxSize()) {
                // Extra item for initial focus.
                Box(Modifier.size(10.dp).focusable())

                SearchBar(
                    modifier = Modifier.testTag(SearchBarTestTag),
                    state = searchBarState,
                    inputField = {
                        InputField(
                            searchBarState = searchBarState,
                            textFieldState = textFieldState,
                            modifier =
                                Modifier.testTag(CollapsedInputFieldTestTag)
                                    .focusRequester(focusRequester),
                        )
                    },
                )
                ExpandedFullScreenSearchBar(
                    state = searchBarState,
                    inputField = {
                        softwareKeyboardController = LocalSoftwareKeyboardController.current
                        InputField(
                            searchBarState = searchBarState,
                            textFieldState = textFieldState,
                            modifier = Modifier.testTag(ExpandedInputFieldTestTag),
                        )
                    },
                ) {
                    Text("Content", modifier = Modifier.testTag(ContentTestTag))
                }
            }
        }
        assumeTrue(isInKeyboardMode)
        rule.runOnIdle { focusRequester.requestFocus() }

        // Focused and collapsed
        rule.onNodeWithTag(CollapsedInputFieldTestTag).assertIsFocused()
        rule.onNodeWithTag(ContentTestTag).assertDoesNotExist()

        // start typing
        rule.onNodeWithTag(CollapsedInputFieldTestTag).performKeyInput { pressKey(Key.A) }
        rule.waitForIdle()

        // Focused and expanded
        rule.onNodeWithTag(ContentTestTag).assertIsDisplayed()
        rule.onNodeWithTag(ExpandedInputFieldTestTag).assertIsFocused()

        softwareKeyboardController?.hide()
        rule.waitForIdle()

        // Dismiss search bar
        Espresso.pressBack()
        rule.waitUntil { searchBarState.currentValue == SearchBarValue.Collapsed }

        // Focused and collapsed
        rule.onNodeWithTag(CollapsedInputFieldTestTag).assertIsFocused()
        rule.onNodeWithTag(ContentTestTag).assertDoesNotExist()

        // press down
        rule.onNodeWithTag(CollapsedInputFieldTestTag).performKeyInput {
            pressKey(Key.DirectionDown)
        }
        rule.waitForIdle()

        // Focused and expanded
        rule.onNodeWithTag(ContentTestTag).assertIsDisplayed()
        rule.onNodeWithTag(ExpandedInputFieldTestTag).assertIsFocused()
    }

    @OptIn(ExperimentalTestApi::class)
    @Suppress("DEPRECATION")
    @Test
    fun newSearchBar_expanded_isReachableViaDownKey() {
        val focusRequester = FocusRequester()
        var focused by mutableStateOf(false)
        rule.setMaterialContent(lightColorScheme()) {
            Box(Modifier.fillMaxSize()) {
                val state = rememberSearchBarState(initialValue = SearchBarValue.Expanded)
                ExpandedFullScreenSearchBar(
                    state = state,
                    inputField = {
                        InputField(
                            searchBarState = state,
                            textFieldState = rememberTextFieldState(),
                            modifier =
                                Modifier.testTag(ExpandedInputFieldTestTag)
                                    .focusRequester(focusRequester),
                        )
                    },
                ) {
                    Text(
                        "Content",
                        modifier =
                            Modifier.onFocusChanged {
                                    if (it.isFocused) {
                                        focused = true
                                    }
                                }
                                .focusTarget(),
                    )
                }
            }
        }

        rule.onNodeWithTag(ExpandedInputFieldTestTag).performKeyInput {
            pressKey(Key.DirectionDown)
        }

        rule.runOnIdle { assertThat(focused).isTrue() }
    }

    @Suppress("DEPRECATION")
    @Test
    fun newSearchBar_doesNotOverwriteFocusOfOtherComponents() {
        val focusRequester = FocusRequester()
        rule.setMaterialContent(lightColorScheme()) {
            Column(Modifier.fillMaxSize()) {
                val searchBarState = rememberSearchBarState()
                val textFieldState = rememberTextFieldState("Query")
                SearchBar(
                    modifier = Modifier.testTag(SearchBarTestTag),
                    state = searchBarState,
                    inputField = {
                        InputField(
                            searchBarState = searchBarState,
                            textFieldState = textFieldState,
                            modifier = Modifier.testTag(CollapsedInputFieldTestTag),
                        )
                    },
                )
                ExpandedFullScreenSearchBar(
                    state = searchBarState,
                    inputField = {
                        InputField(
                            searchBarState = searchBarState,
                            textFieldState = textFieldState,
                            modifier = Modifier.testTag(ExpandedInputFieldTestTag),
                        )
                    },
                    content = {},
                )

                TextField(
                    value = "",
                    onValueChange = {},
                    modifier = Modifier.testTag("SIBLING").focusRequester(focusRequester),
                )
            }
        }

        rule.runOnIdle { focusRequester.requestFocus() }

        rule.onNodeWithTag("SIBLING").assertIsFocused()

        rule.onNodeWithTag(SearchBarTestTag).performClick()
        rule.onNodeWithTag(ExpandedInputFieldTestTag).assertIsFocused()
    }

    @Suppress("DEPRECATION")
    @Test
    fun newSearchBar_onImeAction_executesSearchCallback() {
        var capturedSearchQuery = ""

        rule.setMaterialContent(lightColorScheme()) {
            Box(Modifier.fillMaxSize()) {
                val searchBarState = rememberSearchBarState()
                val textFieldState = rememberTextFieldState("Query")
                SearchBar(
                    modifier = Modifier.testTag(SearchBarTestTag),
                    state = searchBarState,
                    inputField = {
                        InputField(
                            searchBarState = searchBarState,
                            textFieldState = textFieldState,
                            onSearch = { capturedSearchQuery = it },
                            modifier = Modifier.testTag(CollapsedInputFieldTestTag),
                        )
                    },
                )
                ExpandedFullScreenSearchBar(
                    state = searchBarState,
                    inputField = {
                        InputField(
                            searchBarState = searchBarState,
                            textFieldState = textFieldState,
                            onSearch = { capturedSearchQuery = it },
                            modifier = Modifier.testTag(ExpandedInputFieldTestTag),
                        )
                    },
                    content = { Text("Content") },
                )
            }
        }
        rule.onNodeWithTag(CollapsedInputFieldTestTag).performImeAction()
        assertThat(capturedSearchQuery).isEqualTo("Query")

        capturedSearchQuery = ""

        rule.onNodeWithTag(SearchBarTestTag).performClick()
        rule.onNodeWithTag(ExpandedInputFieldTestTag).performImeAction()
        assertThat(capturedSearchQuery).isEqualTo("Query")
    }

    @Suppress("DEPRECATION")
    @Test
    fun newSearchBar_collapsedSize() {
        rule
            .setMaterialContentForSizeAssertions {
                val searchBarState = rememberSearchBarState()
                val textFieldState = rememberTextFieldState("Query")
                SearchBar(
                    modifier = Modifier.testTag(SearchBarTestTag),
                    state = searchBarState,
                    inputField = {
                        InputField(
                            searchBarState = searchBarState,
                            textFieldState = textFieldState,
                            modifier = Modifier.testTag(CollapsedInputFieldTestTag),
                        )
                    },
                )
            }
            .assertWidthIsEqualTo(SearchBarMinWidth)
            .assertHeightIsEqualTo(SearchBarDefaults.InputFieldHeight)
    }

    @Suppress("DEPRECATION")
    @Test
    fun newSearchBar_clickingIconButton_doesNotExpandSearchBarItself() {
        var iconClicked = false

        rule.setMaterialContent(lightColorScheme()) {
            Box(Modifier.fillMaxSize()) {
                val searchBarState = rememberSearchBarState()
                val textFieldState = rememberTextFieldState("Query")
                SearchBar(
                    modifier = Modifier.testTag(SearchBarTestTag),
                    state = searchBarState,
                    inputField = {
                        InputField(
                            searchBarState = searchBarState,
                            textFieldState = textFieldState,
                            modifier = Modifier.testTag(CollapsedInputFieldTestTag),
                            trailingIcon = {
                                IconButton(
                                    onClick = { iconClicked = true },
                                    modifier = Modifier.testTag(IconTestTag),
                                ) {
                                    Icon(Icons.Default.MoreVert, null)
                                }
                            },
                        )
                    },
                )
                ExpandedFullScreenSearchBar(
                    state = searchBarState,
                    inputField = {
                        InputField(
                            searchBarState = searchBarState,
                            textFieldState = textFieldState,
                            modifier = Modifier.testTag(ExpandedInputFieldTestTag),
                            // don't need a trailing icon since the search bar should never expand
                        )
                    },
                    content = { Text("Content", modifier = Modifier.testTag(ContentTestTag)) },
                )
            }
        }

        rule.onNodeWithTag(ContentTestTag).assertDoesNotExist()

        // Click icon, not search bar
        rule.onNodeWithTag(IconTestTag).performClick()
        assertThat(iconClicked).isTrue()
        rule.onNodeWithTag(ContentTestTag).assertDoesNotExist()
    }

    @Suppress("DEPRECATION")
    @Test
    fun searchTopAppBar_usesAndConsumesWindowInsets() {
        val parentTopInset = 10
        val searchBarTopInset = 25

        val searchBarPosition = Ref<Offset>()
        val inputFieldPosition = Ref<Offset>()
        lateinit var density: Density
        lateinit var childConsumedInsets: WindowInsets

        rule.setMaterialContent(lightColorScheme()) {
            density = LocalDensity.current
            val searchBarState = rememberSearchBarState()
            Box(Modifier.windowInsetsPadding(WindowInsets(top = parentTopInset))) {
                SearchTopAppBar(
                    state = searchBarState,
                    modifier =
                        Modifier.onGloballyPositioned {
                            searchBarPosition.value = it.positionInRoot()
                        },
                    windowInsets = WindowInsets(top = searchBarTopInset),
                    inputField = {
                        InputField(
                            searchBarState = searchBarState,
                            textFieldState = rememberTextFieldState(),
                            modifier =
                                Modifier.onGloballyPositioned {
                                    inputFieldPosition.value = it.positionInRoot()
                                },
                        )

                        Box(Modifier.onConsumedWindowInsetsChanged { childConsumedInsets = it })
                    },
                )
            }
        }

        assertThat(searchBarPosition.value!!.y.roundToInt()).isEqualTo(parentTopInset)
        assertThat(inputFieldPosition.value!!.y.roundToInt())
            .isEqualTo(
                searchBarTopInset + with(density) { SearchTopAppBarVerticalPadding.roundToPx() }
            )
        assertThat(childConsumedInsets.getTop(density)).isEqualTo(searchBarTopInset)
    }

    @Suppress("DEPRECATION")
    @Test
    fun searchTopAppBar_scrollBehavior_showsAndHidesWithVerticalScroll() {
        rule.setMaterialContent(lightColorScheme()) { SearchBarWithScrollableContent() }

        rule.onNodeWithTag(SearchBarTestTag).assertIsDisplayed()

        // swipe up/scroll down -> search bar hides
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput { swipeUp() }
        rule.waitForIdle()
        rule.onNodeWithTag(SearchBarTestTag).assertIsNotDisplayed()

        // swipe down/scroll up -> search bar reappears
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput { swipeDown() }
        rule.waitForIdle()
        rule.onNodeWithTag(SearchBarTestTag).assertIsDisplayed()
    }

    @Suppress("DEPRECATION")
    @Test
    fun searchTopAppBar_scrollBehavior_showsAndHidesWithVerticalScroll_reverseLayout() {
        rule.setMaterialContent(lightColorScheme()) {
            val reverseLayout = true
            val scrollBehavior =
                SearchBarDefaults.enterAlwaysSearchBarScrollBehavior(reverseLayout = reverseLayout)
            SearchBarWithScrollableContent(
                searchBarScrollBehavior = scrollBehavior,
                reverseLayout = reverseLayout,
            )
        }

        rule.onNodeWithTag(SearchBarTestTag).assertIsDisplayed()

        // swipe down/scroll up -> search bar stays on screen
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput { swipeDown() }
        rule.waitForIdle()
        rule.onNodeWithTag(SearchBarTestTag).assertIsDisplayed()

        // swipe up/scroll down -> search bar hides
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput { swipeUp() }
        rule.waitForIdle()
        rule.onNodeWithTag(SearchBarTestTag).assertIsNotDisplayed()

        // swipe down/scroll up -> search bar reappears
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput { swipeDown() }
        rule.waitForIdle()
        rule.onNodeWithTag(SearchBarTestTag).assertIsDisplayed()
    }

    @Suppress("DEPRECATION")
    @Test
    fun searchTopAppBar_scrollBehavior_scrollDisabled() {
        var canScroll by mutableStateOf(true)
        rule.setMaterialContent(lightColorScheme()) {
            val scrollBehavior =
                SearchBarDefaults.enterAlwaysSearchBarScrollBehavior(canScroll = { canScroll })
            SearchBarWithScrollableContent(searchBarScrollBehavior = scrollBehavior)
        }

        // search bar is initially displayed
        rule.onNodeWithTag(SearchBarTestTag).assertIsDisplayed()

        rule.runOnIdle { canScroll = false }

        // swipe up/scroll down -> search bar does NOT hide
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput { swipeUp() }
        rule.waitForIdle()
        rule.onNodeWithTag(SearchBarTestTag).assertIsDisplayed()

        rule.runOnIdle { canScroll = true }

        // swipe up/scroll down -> search bar hides
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput { swipeUp() }
        rule.waitForIdle()
        rule.onNodeWithTag(SearchBarTestTag).assertIsNotDisplayed()

        rule.runOnIdle { canScroll = false }

        // swipe down/scroll up -> search bar does NOT reappear
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput { swipeDown() }
        rule.waitForIdle()
        rule.onNodeWithTag(SearchBarTestTag).assertIsNotDisplayed()

        rule.runOnIdle { canScroll = true }

        // swipe down/scroll up -> search bar reappears
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput { swipeDown() }
        rule.waitForIdle()
        rule.onNodeWithTag(SearchBarTestTag).assertIsDisplayed()
    }

    @Suppress("DEPRECATION")
    @Test
    fun searchTopAppBar_scrollBehavior_restoresOffsetState() {
        val restorationTester = StateRestorationTester(rule)
        var scrollBehavior: SearchBarScrollBehavior? = null
        restorationTester.setContent {
            scrollBehavior = SearchBarDefaults.enterAlwaysSearchBarScrollBehavior()
        }

        rule.runOnIdle {
            scrollBehavior!!.scrollState.scrollOffsetLimit = -350f
            scrollBehavior!!.scrollState.scrollOffset = -300f
        }

        scrollBehavior = null

        restorationTester.emulateSavedInstanceStateRestore()

        rule.runOnIdle {
            assertThat(scrollBehavior!!.scrollState.scrollOffsetLimit).isEqualTo(-350f)
            assertThat(scrollBehavior!!.scrollState.scrollOffset).isEqualTo(-300f)
        }
    }

    @Test
    fun searchBarScrollState_overlappedFraction() {
        val scrollState =
            SearchBarScrollState(
                initialScrollOffsetLimit = -200f,
                initialScrollOffset = 0f,
                initialContentOffset = 0f,
            )
        assertThat(scrollState.overlappedFraction).isEqualTo(0f)

        // content is partially scrolled under the search bar
        scrollState.contentOffset = -50f
        assertThat(scrollState.overlappedFraction).isEqualTo(0.25f)

        // content is scrolled further than the height of the search bar
        scrollState.contentOffset = -300f
        assertThat(scrollState.overlappedFraction).isEqualTo(1f)

        // a positive content offset also counts as scrolled content
        scrollState.contentOffset = 50f
        assertThat(scrollState.overlappedFraction).isEqualTo(0.25f)

        // zero scrollOffsetLimit returns 0f
        scrollState.scrollOffsetLimit = 0f
        assertThat(scrollState.overlappedFraction).isEqualTo(0f)

        // positive scrollOffsetLimit returns 0f without crashing
        scrollState.scrollOffsetLimit = 200f
        assertThat(scrollState.overlappedFraction).isEqualTo(0f)
    }

    @Test
    fun searchTopAppBar_scrollBehavior_scrollableState_preScrolledContent() {
        lateinit var scrollBehavior: SearchBarScrollBehavior
        lateinit var lazyListState: LazyListState
        lateinit var scope: CoroutineScope
        rule.setMaterialContent(lightColorScheme()) {
            scope = rememberCoroutineScope()
            lazyListState = rememberLazyListState(initialFirstVisibleItemIndex = 10)
            scrollBehavior =
                SearchBarDefaults.enterAlwaysSearchBarScrollBehavior(
                    scrollableState = lazyListState
                )
            SearchBarWithScrollableContent(
                searchBarScrollBehavior = scrollBehavior,
                lazyListState = lazyListState,
            )
        }

        // content starts scrolled under the search bar
        rule.runOnIdle { assertThat(scrollBehavior.scrollState.overlappedFraction).isEqualTo(1f) }

        // content moves to its start without dispatching nested scroll events
        rule.runOnIdle { scope.launch { lazyListState.scrollToItem(0) } }
        rule.waitForIdle()
        rule.runOnIdle { assertThat(scrollBehavior.scrollState.overlappedFraction).isEqualTo(0f) }
    }

    @Test
    fun searchTopAppBar_scrollBehavior_scrollableState_preScrolledContent_swipeToStart() {
        lateinit var scrollBehavior: SearchBarScrollBehavior
        rule.setMaterialContent(lightColorScheme()) {
            val lazyListState = rememberLazyListState(initialFirstVisibleItemIndex = 10)
            scrollBehavior =
                SearchBarDefaults.enterAlwaysSearchBarScrollBehavior(
                    scrollableState = lazyListState
                )
            SearchBarWithScrollableContent(
                searchBarScrollBehavior = scrollBehavior,
                lazyListState = lazyListState,
            )
        }

        rule.runOnIdle { assertThat(scrollBehavior.scrollState.overlappedFraction).isEqualTo(1f) }

        // swipe down/scroll up a little -> content is still fully scrolled under the search bar
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput {
            swipeDown(startY = centerY, endY = centerY + 100f)
        }
        rule.runOnIdle {
            assertThat(scrollBehavior.scrollState.contentOffset).isGreaterThan(0f)
            assertThat(scrollBehavior.scrollState.overlappedFraction).isEqualTo(1f)
        }

        // swipe down/scroll up all the way -> content is at its start
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput {
            swipeDown(startY = centerY, endY = height * 2f)
        }
        rule.runOnIdle { assertThat(scrollBehavior.scrollState.overlappedFraction).isEqualTo(0f) }
    }

    @Test
    fun searchTopAppBar_scrollBehavior_scrollableState_scrollToTopAfterTouchScroll() {
        lateinit var scrollBehavior: SearchBarScrollBehavior
        lateinit var lazyListState: LazyListState
        lateinit var scope: CoroutineScope
        rule.setMaterialContent(lightColorScheme()) {
            scope = rememberCoroutineScope()
            lazyListState = rememberLazyListState()
            scrollBehavior =
                SearchBarDefaults.enterAlwaysSearchBarScrollBehavior(
                    scrollableState = lazyListState
                )
            SearchBarWithScrollableContent(
                searchBarScrollBehavior = scrollBehavior,
                lazyListState = lazyListState,
            )
        }

        rule.runOnIdle { assertThat(scrollBehavior.scrollState.overlappedFraction).isEqualTo(0f) }

        // touch scroll down so contentOffset becomes non-zero
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput { swipeUp() }
        rule.waitForIdle()
        rule.runOnIdle {
            assertThat(scrollBehavior.scrollState.contentOffset).isLessThan(0f)
            assertThat(scrollBehavior.scrollState.overlappedFraction).isEqualTo(1f)
        }

        // programmatically jump back to item 0 without dispatching nested scroll events
        rule.runOnIdle { scope.launch { lazyListState.scrollToItem(0) } }
        rule.waitForIdle()
        rule.runOnIdle {
            assertThat(scrollBehavior.scrollState.contentOffset).isLessThan(0f)
            assertThat(scrollBehavior.scrollState.overlappedFraction).isEqualTo(0f)
        }
    }

    @Test
    fun searchTopAppBar_scrollBehavior_scrollableState_slowDragToTopWithoutFling() {
        lateinit var scrollBehavior: SearchBarScrollBehavior
        lateinit var lazyListState: LazyListState
        rule.setMaterialContent(lightColorScheme()) {
            lazyListState = rememberLazyListState(initialFirstVisibleItemIndex = 2)
            scrollBehavior =
                SearchBarDefaults.enterAlwaysSearchBarScrollBehavior(
                    scrollableState = lazyListState
                )
            SearchBarWithScrollableContent(
                searchBarScrollBehavior = scrollBehavior,
                lazyListState = lazyListState,
            )
        }

        rule.runOnIdle { assertThat(scrollBehavior.scrollState.overlappedFraction).isEqualTo(1f) }

        // slowly drag back to the top and pause before releasing so no fling resets contentOffset
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, 100f), delayMillis = 100L) }
            advanceEventTime(200L)
            up()
        }
        rule.waitForIdle()

        rule.runOnIdle {
            assertThat(lazyListState.firstVisibleItemIndex).isEqualTo(0)
            assertThat(lazyListState.firstVisibleItemScrollOffset).isEqualTo(0)
            assertThat(scrollBehavior.scrollState.contentOffset).isGreaterThan(0f)
            assertThat(scrollBehavior.scrollState.overlappedFraction).isEqualTo(0f)
        }
    }

    @Test
    fun searchTopAppBar_scrollBehavior_scrollableState_reverseLayout() {
        lateinit var scrollBehavior: SearchBarScrollBehavior
        lateinit var lazyListState: LazyListState
        lateinit var scope: CoroutineScope
        rule.setMaterialContent(lightColorScheme()) {
            scope = rememberCoroutineScope()
            lazyListState = rememberLazyListState()
            scrollBehavior =
                SearchBarDefaults.enterAlwaysSearchBarScrollBehavior(
                    scrollableState = lazyListState
                )
            SearchBarWithScrollableContent(
                searchBarScrollBehavior = scrollBehavior,
                reverseLayout = true,
                lazyListState = lazyListState,
            )
        }

        // content is laid out from the bottom, so it extends under the search bar
        rule.onNodeWithTag(SearchBarTestTag).assertIsDisplayed()
        rule.runOnIdle { assertThat(scrollBehavior.scrollState.overlappedFraction).isEqualTo(1f) }

        // content moves to its last item, which is the top edge of a reversed layout
        rule.runOnIdle { scope.launch { lazyListState.scrollToItem(99) } }
        rule.waitForIdle()
        rule.runOnIdle { assertThat(scrollBehavior.scrollState.overlappedFraction).isEqualTo(0f) }
    }

    @Test
    fun searchTopAppBar_scrollBehavior_scrollableState_reverseLayout_touchScroll() {
        lateinit var scrollBehavior: SearchBarScrollBehavior
        lateinit var lazyListState: LazyListState
        lateinit var scope: CoroutineScope
        rule.setMaterialContent(lightColorScheme()) {
            scope = rememberCoroutineScope()
            lazyListState = rememberLazyListState()
            scrollBehavior =
                SearchBarDefaults.enterAlwaysSearchBarScrollBehavior(
                    scrollableState = lazyListState
                )
            SearchBarWithScrollableContent(
                searchBarScrollBehavior = scrollBehavior,
                reverseLayout = true,
                lazyListState = lazyListState,
            )
        }

        rule.onNodeWithTag(SearchBarTestTag).assertIsDisplayed()
        rule.runOnIdle { assertThat(scrollBehavior.scrollState.overlappedFraction).isEqualTo(1f) }

        // swipe down toward top of reversed list -> search bar stays visible and fully overlapped
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput {
            swipeDown(startY = centerY, endY = centerY + 300f)
        }
        rule.waitForIdle()
        rule.onNodeWithTag(SearchBarTestTag).assertIsDisplayed()
        rule.runOnIdle { assertThat(scrollBehavior.scrollState.overlappedFraction).isEqualTo(1f) }

        // swipe up -> search bar hides
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput { swipeUp() }
        rule.waitForIdle()
        rule.onNodeWithTag(SearchBarTestTag).assertIsNotDisplayed()

        // swipe down -> search bar reappears
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput {
            swipeDown(startY = centerY)
        }
        rule.waitForIdle()
        rule.onNodeWithTag(SearchBarTestTag).assertIsDisplayed()

        // scroll near the visual top and swipe all the way to the top edge
        rule.runOnIdle { scope.launch { lazyListState.scrollToItem(95) } }
        rule.waitForIdle()
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput {
            swipeDown(startY = centerY, endY = height * 2f)
        }
        rule.runOnIdle { assertThat(scrollBehavior.scrollState.overlappedFraction).isEqualTo(0f) }
    }

    @Test
    fun searchTopAppBar_scrollBehavior_scrollableState_unknownScrollOffsetFallsBackToContentOffset() {
        lateinit var scrollBehavior: SearchBarScrollBehavior
        val unmeasuredState =
            object : ScrollableState by ScrollableState({ 0f }) {
                override val scrollIndicatorState: ScrollIndicatorState =
                    object : ScrollIndicatorState {
                        override val scrollOffset: Int = Int.MAX_VALUE
                        override val contentSize: Int = Int.MAX_VALUE
                        override val viewportSize: Int = Int.MAX_VALUE
                    }
            }
        rule.setMaterialContent(lightColorScheme()) {
            scrollBehavior =
                SearchBarDefaults.enterAlwaysSearchBarScrollBehavior(
                    scrollableState = unmeasuredState
                )
            SearchBarWithScrollableContent(searchBarScrollBehavior = scrollBehavior)
        }

        // Unknown scrollOffset (Int.MAX_VALUE) should not be treated as scrolled.
        rule.runOnIdle {
            assertThat(scrollBehavior.scrollState.scrollOffsetLimit).isLessThan(0f)
            assertThat(scrollBehavior.scrollState.overlappedFraction).isEqualTo(0f)
            scrollBehavior.scrollState.contentOffset =
                scrollBehavior.scrollState.scrollOffsetLimit / 2f
            assertThat(scrollBehavior.scrollState.overlappedFraction).isWithin(0.01f).of(0.5f)
        }
    }

    @Test
    fun searchTopAppBar_scrollBehavior_scrollableState_recompositionAndCleanup() {
        var mode by mutableIntStateOf(0)
        var observedOverlappedFraction = -1f
        val onObserved: (Float) -> Unit = { observedOverlappedFraction = it }

        rule.setMaterialContent(lightColorScheme()) {
            val scrollState = rememberSearchBarScrollState()
            val atTopListState = rememberLazyListState(initialFirstVisibleItemIndex = 0)
            val preScrolledListState = rememberLazyListState(initialFirstVisibleItemIndex = 10)
            val scrollBehavior =
                when (mode) {
                    0 ->
                        SearchBarDefaults.enterAlwaysSearchBarScrollBehavior(
                            scrollableState = atTopListState,
                            scrollState = scrollState,
                        )
                    1 ->
                        SearchBarDefaults.enterAlwaysSearchBarScrollBehavior(
                            scrollableState = preScrolledListState,
                            scrollState = scrollState,
                        )
                    else ->
                        SearchBarDefaults.enterAlwaysSearchBarScrollBehavior(
                            scrollState = scrollState
                        )
                }
            ObserveOverlappedFraction(scrollState = scrollState, onObserved = onObserved)
            Scaffold(
                modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
                topBar = {
                    val searchBarState = rememberSearchBarState()
                    SearchTopAppBar(
                        modifier = Modifier.testTag(SearchBarTestTag),
                        scrollBehavior = scrollBehavior,
                        windowInsets = WindowInsets(0),
                        state = searchBarState,
                        inputField = {
                            InputField(
                                searchBarState = searchBarState,
                                textFieldState = rememberTextFieldState(),
                            )
                        },
                    )
                },
            ) { innerPadding ->
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(state = atTopListState, contentPadding = innerPadding) {
                        items(50) { Box(modifier = Modifier.fillMaxWidth().height(60.dp)) }
                    }
                    LazyColumn(state = preScrolledListState, contentPadding = innerPadding) {
                        items(50) { Box(modifier = Modifier.fillMaxWidth().height(60.dp)) }
                    }
                }
            }
        }

        rule.runOnIdle { assertThat(observedOverlappedFraction).isEqualTo(0f) }

        // Swap to the pre-scrolled list -> observer recomposes without reading `mode`.
        rule.runOnIdle { mode = 1 }
        rule.runOnIdle { assertThat(observedOverlappedFraction).isEqualTo(1f) }

        // Reuse hoisted scrollState without a ScrollableState -> stale provider is cleared.
        rule.runOnIdle { mode = 2 }
        rule.runOnIdle { assertThat(observedOverlappedFraction).isEqualTo(0f) }
    }

    @Test
    fun searchTopAppBar_scrollBehavior_nullAnimationSpecs() {
        lateinit var scrollBehavior: SearchBarScrollBehavior
        lateinit var scope: CoroutineScope
        rule.setMaterialContent(lightColorScheme()) {
            scope = rememberCoroutineScope()
            scrollBehavior =
                SearchBarDefaults.enterAlwaysSearchBarScrollBehavior(
                    snapAnimationSpec = null,
                    flingAnimationSpec = null,
                )
            SearchBarWithScrollableContent(searchBarScrollBehavior = scrollBehavior)
        }

        val halfHeight = rule.runOnIdle { -scrollBehavior.scrollState.scrollOffsetLimit / 2f }
        assertThat(halfHeight).isGreaterThan(0f)

        // Drag up by half the search bar height; with null snap spec it remains partially
        // collapsed instead of snapping.
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput {
            down(center)
            moveBy(Offset(0f, -viewConfiguration.touchSlop - 1f))
            moveBy(Offset(0f, -halfHeight))
            advanceEventTime(200L)
            up()
        }
        rule.waitForIdle()

        val offsetAfterDrag = rule.runOnIdle { scrollBehavior.scrollState.scrollOffset }
        assertThat(offsetAfterDrag).isLessThan(0f)
        assertThat(offsetAfterDrag).isGreaterThan(scrollBehavior.scrollState.scrollOffsetLimit)

        // With null fling spec, a non-zero fling velocity leaves scrollOffset unchanged and
        // reports zero consumed velocity.
        var consumedVelocity: Velocity? = null
        rule.runOnIdle {
            scope.launch {
                consumedVelocity =
                    scrollBehavior.nestedScrollConnection.onPostFling(
                        consumed = Velocity.Zero,
                        available = Velocity(0f, -1000f),
                    )
            }
        }
        rule.waitForIdle()

        rule.runOnIdle {
            assertThat(scrollBehavior.scrollState.scrollOffset).isEqualTo(offsetAfterDrag)
            assertThat(consumedVelocity).isEqualTo(Velocity.Zero)
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Suppress("DEPRECATION")
    @Test
    fun appBarWithSearch_deprecatedWrapper_forwardsColors() {
        var navigationIconColor = Color.Unspecified
        var actionIconColor = Color.Unspecified
        lateinit var scrollState: SearchBarScrollState
        lateinit var fourArgColors: AppBarWithSearchColors

        rule.setMaterialContent(lightColorScheme()) {
            val searchBarState = rememberSearchBarState()
            scrollState = rememberSearchBarScrollState()
            val scrollBehavior =
                SearchBarDefaults.enterAlwaysSearchBarScrollBehavior(scrollState = scrollState)
            val baseSearchBarColors = SearchBarDefaults.colors(containerColor = Color.Green)
            fourArgColors =
                AppBarWithSearchColors(
                    searchBarColors = baseSearchBarColors,
                    appBarContainerColor = Color.Red,
                    appBarNavigationIconColor = Color.Cyan,
                    appBarActionIconColor = Color.Magenta,
                )
            AppBarWithSearch(
                modifier = Modifier.testTag(SearchBarTestTag),
                state = searchBarState,
                windowInsets = WindowInsets(0),
                scrollBehavior = scrollBehavior,
                colors =
                    SearchBarDefaults.appBarWithSearchColors(
                        searchBarColors = baseSearchBarColors,
                        scrolledSearchBarContainerColor = Color.Yellow,
                        appBarContainerColor = Color.Red,
                        scrolledAppBarContainerColor = Color.Blue,
                        appBarNavigationIconColor = Color.Cyan,
                        appBarActionIconColor = Color.Magenta,
                    ),
                inputField = { Box(Modifier.size(48.dp)) },
                navigationIcon = {
                    navigationIconColor = LocalContentColor.current
                    Box(Modifier.size(24.dp))
                },
                actions = {
                    actionIconColor = LocalContentColor.current
                    Box(Modifier.size(24.dp))
                },
            )
        }

        rule.onNodeWithTag(SearchBarTestTag).assertIsDisplayed()
        rule.runOnIdle {
            assertThat(navigationIconColor).isEqualTo(Color.Cyan)
            assertThat(actionIconColor).isEqualTo(Color.Magenta)
            assertThat(fourArgColors.scrolledSearchBarContainerColor).isEqualTo(Color.Unspecified)
            assertThat(fourArgColors.scrolledAppBarContainerColor).isEqualTo(Color.Unspecified)
        }
        rule.onNodeWithTag(SearchBarTestTag).captureToImage().apply {
            assertContainsColor(Color.Red)
            assertContainsColor(Color.Green)
        }

        rule.runOnIdle { scrollState.contentOffset = scrollState.scrollOffsetLimit }
        rule.waitForIdle()
        rule.onNodeWithTag(SearchBarTestTag).captureToImage().apply {
            assertContainsColor(Color.Blue)
            assertContainsColor(Color.Yellow)
        }
    }

    @Test
    fun searchTopAppBarColors_copy() {
        lateinit var searchBarColors1: SearchBarColors
        lateinit var searchBarColors2: SearchBarColors
        rule.setMaterialContent(lightColorScheme()) {
            searchBarColors1 = SearchBarDefaults.colors(containerColor = Color.White)
            searchBarColors2 = SearchBarDefaults.colors(containerColor = Color.Black)
        }

        val original =
            SearchTopAppBarColors(
                searchBarColors = searchBarColors1,
                scrolledSearchBarContainerColor = Color.Red,
                appBarContainerColor = Color.Green,
                scrolledAppBarContainerColor = Color.Blue,
                appBarNavigationIconColor = Color.Cyan,
                appBarActionIconColor = Color.Magenta,
            )

        assertThat(original.copy()).isEqualTo(original)
        assertThat(original.copy().hashCode()).isEqualTo(original.hashCode())

        val overridden =
            original.copy(
                searchBarColors = searchBarColors2,
                scrolledSearchBarContainerColor = Color.Yellow,
                appBarContainerColor = Color.Gray,
                scrolledAppBarContainerColor = Color.DarkGray,
                appBarNavigationIconColor = Color.LightGray,
                appBarActionIconColor = Color.Black,
            )
        assertThat(overridden.searchBarColors).isEqualTo(searchBarColors2)
        assertThat(overridden.scrolledSearchBarContainerColor).isEqualTo(Color.Yellow)
        assertThat(overridden.appBarContainerColor).isEqualTo(Color.Gray)
        assertThat(overridden.scrolledAppBarContainerColor).isEqualTo(Color.DarkGray)
        assertThat(overridden.appBarNavigationIconColor).isEqualTo(Color.LightGray)
        assertThat(overridden.appBarActionIconColor).isEqualTo(Color.Black)

        // Passing Color.Unspecified clears scrolled container colors rather than keeping originals.
        val clearedScrolledColors =
            original.copy(
                scrolledSearchBarContainerColor = Color.Unspecified,
                scrolledAppBarContainerColor = Color.Unspecified,
            )
        assertThat(clearedScrolledColors.scrolledSearchBarContainerColor)
            .isEqualTo(Color.Unspecified)
        assertThat(clearedScrolledColors.scrolledAppBarContainerColor).isEqualTo(Color.Unspecified)
        assertThat(clearedScrolledColors.searchBarColors).isEqualTo(original.searchBarColors)
        assertThat(clearedScrolledColors.appBarContainerColor)
            .isEqualTo(original.appBarContainerColor)
    }

    @Suppress("DEPRECATION")
    @Test
    fun searchTopAppBar_correctlyPadsWhenParentHandlesInsetsAndContentPaddingIsUsed() {
        val appBarHeightDp = SearchBarTokens.ContainerHeight + SearchTopAppBarVerticalPadding * 2
        val siblingBoxHeightDp = 40.dp
        val appBarContentPaddingTopDp = 20.dp
        val statusBarHeightDp = 10.dp

        // The test illustrates "sibling problem": inset consumption isn't shared between sibling
        // components. If one uses an inset, its siblings aren't aware. In the example the parent
        // consumes insets.
        rule.setMaterialContent(lightColorScheme()) {
            val statusBarInsets =
                Insets.of(0, with(LocalDensity.current) { statusBarHeightDp.roundToPx() }, 0, 0)
            val windowInsets =
                WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.statusBars(), statusBarInsets)
                    .build()
            val searchBarState = rememberSearchBarState()
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(windowInsets)) {
                Column(
                    modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)
                ) {
                    SearchTopAppBar(
                        modifier = Modifier.testTag(SearchBarTestTag),
                        state = searchBarState,
                        inputField = {
                            InputField(
                                searchBarState = searchBarState,
                                textFieldState = rememberTextFieldState(),
                            )
                        },
                        contentPadding = PaddingValues(top = appBarContentPaddingTopDp),
                    )
                    Box(
                        modifier =
                            Modifier.testTag(BoxTestTag)
                                .fillMaxWidth()
                                .height(siblingBoxHeightDp)
                                .windowInsetsPadding(WindowInsets.statusBars),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Sibling Box")
                    }
                }
            }
        }

        rule.waitForIdle()

        rule
            .onNodeWithTag(SearchBarTestTag)
            .assertTopPositionInRootIsEqualTo(statusBarHeightDp)
            .assertHeightIsAtLeast(appBarHeightDp + appBarContentPaddingTopDp)
        rule
            .onNodeWithTag(BoxTestTag)
            .assertHeightIsEqualTo(siblingBoxHeightDp)
            .assertTopPositionInRootIsEqualTo(
                appBarContentPaddingTopDp + appBarHeightDp + statusBarHeightDp
            )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun searchTopAppBar_drawsContainerColorBehindWindowInsets() {
        val topInsetDp = 40.dp
        val horizontalInsetDp = 20.dp
        var topInsetPx = 0
        var horizontalInsetPx = 0

        rule.setMaterialContent(lightColorScheme()) {
            topInsetPx = with(LocalDensity.current) { topInsetDp.roundToPx() }
            horizontalInsetPx = with(LocalDensity.current) { horizontalInsetDp.roundToPx() }
            val searchBarState = rememberSearchBarState()
            Box(Modifier.testTag(BoxTestTag).fillMaxWidth().background(Color.Blue)) {
                SearchTopAppBar(
                    state = searchBarState,
                    windowInsets =
                        WindowInsets(
                            left = horizontalInsetDp,
                            top = topInsetDp,
                            right = horizontalInsetDp,
                        ),
                    colors =
                        SearchBarDefaults.searchTopAppBarColors(appBarContainerColor = Color.Red),
                    inputField = {
                        InputField(
                            searchBarState = searchBarState,
                            textFieldState = rememberTextFieldState(),
                        )
                    },
                )
            }
        }

        val pixelMap = rule.onNodeWithTag(BoxTestTag).captureToImage().toPixelMap()
        // Top status bar inset area is painted with appBarContainerColor, not background Color.Blue
        assertThat(pixelMap[pixelMap.width / 2, topInsetPx / 2]).isEqualTo(Color.Red)
        // Left and right inset areas are also painted with appBarContainerColor
        assertThat(pixelMap[horizontalInsetPx / 2, topInsetPx + 10]).isEqualTo(Color.Red)
        assertThat(pixelMap[pixelMap.width - horizontalInsetPx / 2, topInsetPx + 10])
            .isEqualTo(Color.Red)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun searchTopAppBar_transparentContainer_doesNotPaintBehindWindowInsets() {
        val topInsetDp = 40.dp
        var topInsetPx = 0

        rule.setMaterialContent(lightColorScheme()) {
            topInsetPx = with(LocalDensity.current) { topInsetDp.roundToPx() }
            val searchBarState = rememberSearchBarState()
            Box(Modifier.testTag(BoxTestTag).fillMaxWidth().background(Color.Blue)) {
                SearchTopAppBar(
                    state = searchBarState,
                    windowInsets = WindowInsets(top = topInsetDp),
                    colors =
                        SearchBarDefaults.searchTopAppBarColors(
                            appBarContainerColor = Color.Transparent
                        ),
                    inputField = {
                        InputField(
                            searchBarState = searchBarState,
                            textFieldState = rememberTextFieldState(),
                        )
                    },
                )
            }
        }

        val pixelMap = rule.onNodeWithTag(BoxTestTag).captureToImage().toPixelMap()
        assertThat(pixelMap[pixelMap.width / 2, topInsetPx / 2]).isEqualTo(Color.Blue)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun searchTopAppBar_scrollBehavior_keepsWindowInsetsBackgroundWhenCollapsed() {
        val topInsetDp = 40.dp
        var topInsetPx = 0
        lateinit var scrollBehavior: SearchBarScrollBehavior

        rule.setMaterialContent(lightColorScheme()) {
            topInsetPx = with(LocalDensity.current) { topInsetDp.roundToPx() }
            val searchBarState = rememberSearchBarState()
            scrollBehavior = SearchBarDefaults.enterAlwaysSearchBarScrollBehavior()
            Scaffold(
                modifier =
                    Modifier.testTag(BoxTestTag)
                        .fillMaxSize()
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                contentWindowInsets = WindowInsets(0),
                topBar = {
                    SearchTopAppBar(
                        modifier = Modifier.testTag(SearchBarTestTag),
                        state = searchBarState,
                        scrollBehavior = scrollBehavior,
                        windowInsets = WindowInsets(top = topInsetDp),
                        colors =
                            SearchBarDefaults.searchTopAppBarColors(
                                searchBarColors =
                                    SearchBarDefaults.colors(containerColor = Color.Yellow),
                                appBarContainerColor = Color.Green,
                                scrolledAppBarContainerColor = Color.Red,
                            ),
                        inputField = {
                            InputField(
                                modifier = Modifier.testTag(CollapsedInputFieldTestTag),
                                searchBarState = searchBarState,
                                textFieldState = rememberTextFieldState(),
                            )
                        },
                    )
                },
            ) { innerPadding ->
                LazyColumn(
                    modifier = Modifier.testTag(ScrollableContentTestTag).fillMaxSize(),
                    contentPadding = innerPadding,
                ) {
                    items(100) {
                        Box(
                            modifier = Modifier.fillMaxWidth().height(60.dp).background(Color.Blue)
                        ) {
                            Text(text = it.toString())
                        }
                    }
                }
            }
        }

        val expandedHeightDp =
            rule.onNodeWithTag(SearchBarTestTag).getUnclippedBoundsInRoot().height
        val expandedHeightPx = with(rule.density) { expandedHeightDp.toPx() }
        rule.onNodeWithTag(CollapsedInputFieldTestTag).assertIsDisplayed()
        // scrollOffsetLimit excludes the status bar inset height
        assertThat(scrollBehavior.scrollState.scrollOffsetLimit)
            .isWithin(1f)
            .of(-(expandedHeightPx - topInsetPx))
        val expandedPixels = rule.onNodeWithTag(BoxTestTag).captureToImage().toPixelMap()
        assertThat(expandedPixels[expandedPixels.width / 2, topInsetPx / 2]).isEqualTo(Color.Green)

        // partial scroll -> search bar pill is clipped below the top inset and does not paint
        // over the status bar area
        rule.runOnIdle {
            scrollBehavior.scrollState.scrollOffset = -(expandedHeightPx - topInsetPx) / 2f
        }
        rule.waitForIdle()
        val partiallyCollapsedPixels = rule.onNodeWithTag(BoxTestTag).captureToImage().toPixelMap()
        assertThat(partiallyCollapsedPixels[partiallyCollapsedPixels.width / 2, topInsetPx / 2])
            .isEqualTo(Color.Green)
        assertThat(partiallyCollapsedPixels[partiallyCollapsedPixels.width / 2, topInsetPx + 10])
            .isEqualTo(Color.Yellow)

        // swipe up -> search bar collapses, status bar strip stays painted with scrolled color
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput { swipeUp() }
        rule.waitForIdle()
        rule.onNodeWithTag(CollapsedInputFieldTestTag).assertIsNotDisplayed()
        rule.onNodeWithTag(SearchBarTestTag).assertHeightIsEqualTo(topInsetDp)
        val collapsedPixels = rule.onNodeWithTag(BoxTestTag).captureToImage().toPixelMap()
        assertThat(collapsedPixels[collapsedPixels.width / 2, topInsetPx / 2]).isEqualTo(Color.Red)

        // swipe down from visible list content -> search bar re-expands via nested scroll
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput {
            swipeDown(startY = centerY)
        }
        rule.waitForIdle()
        rule.onNodeWithTag(CollapsedInputFieldTestTag).assertIsDisplayed()
        rule.onNodeWithTag(SearchBarTestTag).assertHeightIsEqualTo(expandedHeightDp)
    }

    @Test
    fun searchTopAppBar_paintedWindowInsets_blocksTapsToContentBehind() {
        val topInsetDp = 40.dp
        val horizontalInsetDp = 20.dp
        var topInsetPx = 0
        var horizontalInsetPx = 0
        var backgroundClicked = false

        rule.setMaterialContent(lightColorScheme()) {
            topInsetPx = with(LocalDensity.current) { topInsetDp.roundToPx() }
            horizontalInsetPx = with(LocalDensity.current) { horizontalInsetDp.roundToPx() }
            val searchBarState = rememberSearchBarState()
            Box(Modifier.testTag(BoxTestTag).fillMaxSize()) {
                Box(Modifier.fillMaxSize().clickable { backgroundClicked = true })
                SearchTopAppBar(
                    state = searchBarState,
                    windowInsets =
                        WindowInsets(
                            left = horizontalInsetDp,
                            top = topInsetDp,
                            right = horizontalInsetDp,
                        ),
                    colors =
                        SearchBarDefaults.searchTopAppBarColors(appBarContainerColor = Color.Red),
                    inputField = {
                        InputField(
                            searchBarState = searchBarState,
                            textFieldState = rememberTextFieldState(),
                        )
                    },
                )
            }
        }

        // Taps on painted top and side inset areas must not pass through to content behind
        rule.onNodeWithTag(BoxTestTag).performTouchInput {
            click(Offset(centerX, topInsetPx / 2f))
            click(Offset(horizontalInsetPx / 2f, topInsetPx + 10f))
        }
        rule.runOnIdle { assertThat(backgroundClicked).isFalse() }
    }

    @Test
    fun searchTopAppBar_transparentContainer_allowsTapsThroughWindowInsets() {
        val topInsetDp = 40.dp
        var topInsetPx = 0
        var backgroundClicks = 0
        lateinit var scrollBehavior: SearchBarScrollBehavior

        rule.setMaterialContent(lightColorScheme()) {
            topInsetPx = with(LocalDensity.current) { topInsetDp.roundToPx() }
            val searchBarState = rememberSearchBarState()
            scrollBehavior = SearchBarDefaults.enterAlwaysSearchBarScrollBehavior()
            Box(Modifier.testTag(BoxTestTag).fillMaxSize()) {
                Box(Modifier.fillMaxSize().clickable { backgroundClicks++ })
                SearchTopAppBar(
                    modifier = Modifier.testTag(SearchBarTestTag),
                    state = searchBarState,
                    scrollBehavior = scrollBehavior,
                    windowInsets = WindowInsets(top = topInsetDp),
                    colors =
                        SearchBarDefaults.searchTopAppBarColors(
                            appBarContainerColor = Color.Transparent,
                            scrolledAppBarContainerColor = Color.Unspecified,
                        ),
                    inputField = {
                        InputField(
                            modifier = Modifier.testTag(CollapsedInputFieldTestTag),
                            searchBarState = searchBarState,
                            textFieldState = rememberTextFieldState(),
                        )
                    },
                )
            }
        }

        // Transparent top inset lets taps pass through even when scrollBehavior is attached
        rule.onNodeWithTag(BoxTestTag).performTouchInput {
            click(Offset(centerX, topInsetPx / 2f))
        }
        rule.runOnIdle { assertThat(backgroundClicks).isEqualTo(1) }

        // Collapsed transparent strip also lets taps pass through
        rule.runOnIdle {
            scrollBehavior.scrollState.scrollOffset = scrollBehavior.scrollState.scrollOffsetLimit
        }
        rule.waitForIdle()
        rule.onNodeWithTag(CollapsedInputFieldTestTag).assertIsNotDisplayed()
        rule.onNodeWithTag(BoxTestTag).performTouchInput {
            click(Offset(centerX, topInsetPx / 2f))
        }
        rule.runOnIdle { assertThat(backgroundClicks).isEqualTo(2) }
    }

    @Test
    fun searchTopAppBar_scrollBehavior_dragsCollapsedWindowInsetsStripAndBlocksTaps() {
        val topInsetDp = 40.dp
        var topInsetPx = 0
        var canScroll by mutableStateOf(true)
        var itemClicked = false
        var navigationIconClicked = false
        lateinit var searchBarState: SearchBarState

        rule.setMaterialContent(lightColorScheme()) {
            topInsetPx = with(LocalDensity.current) { topInsetDp.roundToPx() }
            searchBarState = rememberSearchBarState()
            val scrollBehavior =
                SearchBarDefaults.enterAlwaysSearchBarScrollBehavior(canScroll = { canScroll })
            Scaffold(
                modifier =
                    Modifier.testTag(BoxTestTag)
                        .fillMaxSize()
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                contentWindowInsets = WindowInsets(0),
                topBar = {
                    SearchTopAppBar(
                        modifier = Modifier.testTag(SearchBarTestTag),
                        state = searchBarState,
                        scrollBehavior = scrollBehavior,
                        windowInsets = WindowInsets(top = topInsetDp),
                        colors =
                            SearchBarDefaults.searchTopAppBarColors(
                                appBarContainerColor = Color.Green,
                                scrolledAppBarContainerColor = Color.Red,
                            ),
                        navigationIcon = {
                            IconButton(onClick = { navigationIconClicked = true }) {
                                Icon(Icons.Default.Menu, contentDescription = "Menu")
                            }
                        },
                        inputField = {
                            InputField(
                                modifier = Modifier.testTag(CollapsedInputFieldTestTag),
                                searchBarState = searchBarState,
                                textFieldState = rememberTextFieldState(),
                            )
                        },
                    )
                },
            ) { innerPadding ->
                LazyColumn(
                    modifier = Modifier.testTag(ScrollableContentTestTag).fillMaxSize(),
                    contentPadding = innerPadding,
                ) {
                    items(100) {
                        Box(
                            modifier =
                                Modifier.fillMaxWidth().height(60.dp).clickable {
                                    itemClicked = true
                                }
                        ) {
                            Text(text = it.toString())
                        }
                    }
                }
            }
        }

        val expandedHeightDp =
            rule.onNodeWithTag(SearchBarTestTag).getUnclippedBoundsInRoot().height
        val expandedHeightPx = with(rule.density) { expandedHeightDp.toPx() }

        // Collapse via list scroll
        rule.onNodeWithTag(ScrollableContentTestTag).performTouchInput { swipeUp() }
        rule.waitForIdle()
        rule.onNodeWithTag(CollapsedInputFieldTestTag).assertIsNotDisplayed()
        rule.onNodeWithTag(SearchBarTestTag).assertHeightIsEqualTo(topInsetDp)

        // Taps on the collapsed status bar strip (including near the collapsed edge) must not
        // click through to list items behind it or trigger hidden bar controls
        rule.onNodeWithTag(BoxTestTag).performTouchInput {
            click(Offset(centerX, topInsetPx / 2f))
            click(Offset(centerX, topInsetPx - 1f))
            click(Offset(24f, topInsetPx - 1f))
        }
        rule.runOnIdle {
            assertThat(itemClicked).isFalse()
            assertThat(navigationIconClicked).isFalse()
            assertThat(searchBarState.targetValue).isEqualTo(SearchBarValue.Collapsed)
        }

        // Direct drag on the collapsed strip does not expand while canScroll is false
        rule.runOnIdle { canScroll = false }
        rule.onNodeWithTag(BoxTestTag).performTouchInput {
            swipeDown(startY = topInsetPx / 2f, endY = topInsetPx + expandedHeightPx)
        }
        rule.waitForIdle()
        rule.onNodeWithTag(CollapsedInputFieldTestTag).assertIsNotDisplayed()

        // Direct drag on the collapsed strip re-expands when canScroll is true
        rule.runOnIdle { canScroll = true }
        rule.onNodeWithTag(BoxTestTag).performTouchInput {
            swipeDown(startY = topInsetPx / 2f, endY = topInsetPx + expandedHeightPx)
        }
        rule.waitForIdle()
        rule.onNodeWithTag(CollapsedInputFieldTestTag).assertIsDisplayed()
        rule.onNodeWithTag(SearchBarTestTag).assertHeightIsEqualTo(expandedHeightDp)
    }

    @Test
    fun searchTopAppBar_scrollBehavior_cachesModifierWhenCanScrollResultUnchanged() {
        var scrollStep by mutableIntStateOf(1)
        var modifierReads = 0
        lateinit var scrollBehavior: SearchBarScrollBehavior
        var observedModifier: Modifier? = null

        rule.setMaterialContent(lightColorScheme()) {
            scrollBehavior =
                SearchBarDefaults.enterAlwaysSearchBarScrollBehavior(canScroll = { scrollStep > 0 })
            Box(
                Modifier.also {
                    modifierReads++
                    observedModifier = scrollBehavior.searchBarScrollBehaviorModifier
                }
            )
        }

        rule.waitForIdle()
        val initialReads = modifierReads
        val enabledModifier = observedModifier

        rule.runOnIdle { scrollStep = 2 }
        rule.waitForIdle()
        assertThat(modifierReads).isEqualTo(initialReads)
        assertThat(observedModifier).isSameInstanceAs(enabledModifier)

        rule.runOnIdle { scrollStep = 0 }
        rule.waitForIdle()
        assertThat(modifierReads).isEqualTo(initialReads + 1)
        val disabledModifier = observedModifier
        assertThat(disabledModifier).isNotSameInstanceAs(enabledModifier)

        rule.runOnIdle { scrollStep = 3 }
        rule.waitForIdle()
        assertThat(modifierReads).isEqualTo(initialReads + 2)
        assertThat(observedModifier).isSameInstanceAs(enabledModifier)
    }

    @Suppress("DEPRECATION")
    @Test
    fun searchTopAppBar_minWidth() {
        rule.setMaterialContent(lightColorScheme()) {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(800.dp, 1800.dp))
            ) {
                val searchBarState = rememberSearchBarState()
                SearchTopAppBar(
                    state = searchBarState,
                    inputField = {
                        InputField(
                            modifier =
                                Modifier.testTag(CollapsedInputFieldTestTag)
                                    .width(SearchBarMinWidth - 100.dp),
                            searchBarState = searchBarState,
                            textFieldState = rememberTextFieldState(),
                        )
                    },
                )
            }
        }

        rule.onNodeWithTag(CollapsedInputFieldTestTag).assertWidthIsAtLeast(SearchBarMinWidth)
    }

    @Suppress("DEPRECATION")
    @Test
    fun searchTopAppBar_maxWidth() {
        rule.setMaterialContent(lightColorScheme()) {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(800.dp, 1800.dp))
            ) {
                val searchBarState = rememberSearchBarState()
                SearchTopAppBar(
                    state = searchBarState,
                    inputField = {
                        InputField(
                            modifier = Modifier.testTag(CollapsedInputFieldTestTag).fillMaxWidth(),
                            searchBarState = searchBarState,
                            textFieldState = rememberTextFieldState(),
                        )
                    },
                )
            }
        }

        val width = rule.onNodeWithTag(CollapsedInputFieldTestTag).getUnclippedBoundsInRoot().width
        width.assertIsEqualTo(SearchBarMaxWidth, "search bar max width", tolerance = 1.dp)
    }

    @Test
    fun searchTopAppBar_adaptiveWidth_belowBreakpoint_fillsAvailableWidth() {
        val containerWidth = 300.dp
        val expectedWidth = containerWidth - SearchBarAsTopBarPadding * 2
        setSearchTopAppBarContent(
            containerWidth = containerWidth,
            searchBarWidth = SearchBarWidth.adaptive(),
        )

        val width = rule.onNodeWithTag(CollapsedInputFieldTestTag).getUnclippedBoundsInRoot().width
        width.assertIsEqualTo(expectedWidth, "adaptive width below breakpoint", tolerance = 1.dp)
    }

    @Test
    fun searchTopAppBar_adaptiveWidth_aboveBreakpoint_clampsToBreakpoint() {
        setSearchTopAppBarContent(
            containerWidth = 500.dp,
            searchBarWidth = SearchBarWidth.adaptive(),
        )

        val width = rule.onNodeWithTag(CollapsedInputFieldTestTag).getUnclippedBoundsInRoot().width
        width.assertIsEqualTo(
            SearchBarAdaptiveWidthBreakpoint,
            "adaptive width clamped to breakpoint",
            tolerance = 1.dp,
        )
    }

    @Test
    fun searchTopAppBar_adaptiveWidth_wideContainer_fillsHalfAvailableWidth() {
        val containerWidth = 800.dp
        val availableWidth = containerWidth - SearchBarAsTopBarPadding * 2
        val expectedWidth = availableWidth * SearchBarAdaptiveWidthFraction
        setSearchTopAppBarContent(
            containerWidth = containerWidth,
            searchBarWidth = SearchBarWidth.adaptive(),
        )

        val width = rule.onNodeWithTag(CollapsedInputFieldTestTag).getUnclippedBoundsInRoot().width
        width.assertIsEqualTo(expectedWidth, "adaptive width 50% of available", tolerance = 1.dp)
    }

    @Test
    fun searchTopAppBar_adaptiveWidth_ultraWide_uncappedByDefault() {
        val containerWidth = 1600.dp
        val availableWidth = containerWidth - SearchBarAsTopBarPadding * 2
        val expectedWidth = availableWidth * SearchBarAdaptiveWidthFraction
        setSearchTopAppBarContent(
            containerWidth = containerWidth,
            searchBarWidth = SearchBarWidth.adaptive(),
        )

        val width = rule.onNodeWithTag(CollapsedInputFieldTestTag).getUnclippedBoundsInRoot().width
        width.assertIsEqualTo(expectedWidth, "adaptive width uncapped > 720dp", tolerance = 1.dp)
    }

    @Test
    fun searchTopAppBar_adaptiveWidth_withMaxWidthCap() {
        val maxCap = 500.dp
        setSearchTopAppBarContent(
            containerWidth = 1600.dp,
            searchBarWidth = SearchBarWidth.adaptive(maxWidth = maxCap),
        )

        val width = rule.onNodeWithTag(CollapsedInputFieldTestTag).getUnclippedBoundsInRoot().width
        width.assertIsEqualTo(maxCap, "adaptive width capped at maxWidth", tolerance = 1.dp)
    }

    @Test
    fun searchTopAppBar_horizontalAlignment_start() {
        setSearchTopAppBarContent(
            containerWidth = 800.dp,
            searchBarWidth = SearchBarWidth.adaptive(),
            searchBarHorizontalAlignment = Alignment.Start,
        )

        val bounds = rule.onNodeWithTag(CollapsedInputFieldTestTag).getUnclippedBoundsInRoot()
        bounds.left.assertIsEqualTo(
            SearchBarAsTopBarPadding,
            "start-aligned search bar left",
            tolerance = 1.dp,
        )
    }

    @Test
    fun searchTopAppBar_horizontalAlignment_end() {
        val containerWidth = 800.dp
        setSearchTopAppBarContent(
            containerWidth = containerWidth,
            searchBarWidth = SearchBarWidth.adaptive(),
            searchBarHorizontalAlignment = Alignment.End,
        )

        val bounds = rule.onNodeWithTag(CollapsedInputFieldTestTag).getUnclippedBoundsInRoot()
        bounds.right.assertIsEqualTo(
            containerWidth - SearchBarAsTopBarPadding,
            "end-aligned search bar right",
            tolerance = 1.dp,
        )
    }

    @Test
    fun searchTopAppBar_horizontalAlignment_start_rtl() {
        val containerWidth = 800.dp
        setSearchTopAppBarContent(
            containerWidth = containerWidth,
            searchBarWidth = SearchBarWidth.adaptive(),
            searchBarHorizontalAlignment = Alignment.Start,
            layoutDirection = LayoutDirection.Rtl,
        )

        val bounds = rule.onNodeWithTag(CollapsedInputFieldTestTag).getUnclippedBoundsInRoot()
        bounds.right.assertIsEqualTo(
            containerWidth - SearchBarAsTopBarPadding,
            "RTL start-aligned search bar right",
            tolerance = 1.dp,
        )
    }

    @Test
    fun searchTopAppBar_horizontalAlignment_end_rtl() {
        setSearchTopAppBarContent(
            containerWidth = 800.dp,
            searchBarWidth = SearchBarWidth.adaptive(),
            searchBarHorizontalAlignment = Alignment.End,
            layoutDirection = LayoutDirection.Rtl,
        )

        val bounds = rule.onNodeWithTag(CollapsedInputFieldTestTag).getUnclippedBoundsInRoot()
        bounds.left.assertIsEqualTo(
            SearchBarAsTopBarPadding,
            "RTL end-aligned search bar left",
            tolerance = 1.dp,
        )
    }

    @Test
    fun searchTopAppBar_boundedWidth_horizontalAlignment_start() {
        setSearchTopAppBarContent(
            containerWidth = 800.dp,
            searchBarWidth = SearchBarWidth.Bounded,
            searchBarHorizontalAlignment = Alignment.Start,
        )

        val bounds = rule.onNodeWithTag(CollapsedInputFieldTestTag).getUnclippedBoundsInRoot()
        bounds.width.assertIsEqualTo(
            SearchBarMinWidth,
            "bounded search bar width",
            tolerance = 1.dp,
        )
        bounds.left.assertIsEqualTo(
            SearchBarAsTopBarPadding,
            "bounded start-aligned search bar left",
            tolerance = 1.dp,
        )
    }

    @Test
    fun searchTopAppBar_boundedWidth_horizontalAlignment_start_rtl() {
        val containerWidth = 800.dp
        setSearchTopAppBarContent(
            containerWidth = containerWidth,
            searchBarWidth = SearchBarWidth.Bounded,
            searchBarHorizontalAlignment = Alignment.Start,
            layoutDirection = LayoutDirection.Rtl,
        )

        val bounds = rule.onNodeWithTag(CollapsedInputFieldTestTag).getUnclippedBoundsInRoot()
        bounds.width.assertIsEqualTo(
            SearchBarMinWidth,
            "bounded search bar width",
            tolerance = 1.dp,
        )
        bounds.right.assertIsEqualTo(
            containerWidth - SearchBarAsTopBarPadding,
            "bounded RTL start-aligned search bar right",
            tolerance = 1.dp,
        )
    }

    @Test
    fun searchTopAppBar_adaptiveWidth_ignoresInputFieldWidthModifier() {
        val containerWidth = 800.dp
        val adaptiveWidth =
            (containerWidth - SearchBarAsTopBarPadding * 2) * SearchBarAdaptiveWidthFraction
        setSearchTopAppBarContent(
            containerWidth = containerWidth,
            searchBarWidth = SearchBarWidth.adaptive(),
            inputFieldModifier = Modifier.width(200.dp),
        )

        val width = rule.onNodeWithTag(CollapsedInputFieldTestTag).getUnclippedBoundsInRoot().width
        width.assertIsEqualTo(
            adaptiveWidth,
            "adaptive width with input field width modifier",
            tolerance = 1.dp,
        )
    }

    @Test
    fun searchTopAppBar_horizontalAlignment_start_withNavigationIconAndActions() {
        val containerWidth = 800.dp
        val navIconTag = "NavIcon"
        val actionIconTag = "ActionIcon"
        rule.setMaterialContent(lightColorScheme()) {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(containerWidth, 800.dp))
            ) {
                val searchBarState = rememberSearchBarState()
                SearchTopAppBar(
                    state = searchBarState,
                    searchBarHorizontalAlignment = Alignment.Start,
                    searchBarWidth = SearchBarWidth.adaptive(),
                    navigationIcon = {
                        Box(Modifier.testTag(navIconTag)) {
                            IconButton(onClick = {}) {
                                Icon(imageVector = Icons.Default.Menu, contentDescription = "Menu")
                            }
                        }
                    },
                    actions = {
                        Box(Modifier.testTag(actionIconTag)) {
                            IconButton(onClick = {}) {
                                Icon(
                                    imageVector = Icons.Default.AccountCircle,
                                    contentDescription = "Account",
                                )
                            }
                        }
                    },
                    inputField = {
                        InputField(
                            modifier = Modifier.testTag(CollapsedInputFieldTestTag),
                            searchBarState = searchBarState,
                            textFieldState = rememberTextFieldState(),
                        )
                    },
                )
            }
        }

        val navBounds = rule.onNodeWithTag(navIconTag).getUnclippedBoundsInRoot()
        val actionBounds = rule.onNodeWithTag(actionIconTag).getUnclippedBoundsInRoot()
        val searchBounds = rule.onNodeWithTag(CollapsedInputFieldTestTag).getUnclippedBoundsInRoot()

        searchBounds.left.assertIsEqualTo(
            navBounds.right + SearchBarAsTopBarPadding,
            "start-aligned search bar left after navigationIcon",
            tolerance = 1.dp,
        )
        val availableWidth = actionBounds.left - navBounds.right - SearchBarAsTopBarPadding * 2
        searchBounds.width.assertIsEqualTo(
            availableWidth * SearchBarAdaptiveWidthFraction,
            "adaptive width between navigationIcon and actions",
            tolerance = 1.dp,
        )
    }

    @Test
    fun searchTopAppBar_startAlignedAdaptive_fullScreenContainedExpansion_widthGrowsDuringExpansion() {
        val containerWidth = 800.dp
        val expandedInputFieldTag = "ExpandedInputField"
        lateinit var searchBarState: SearchBarState
        lateinit var scope: CoroutineScope
        rule.setMaterialContent(lightColorScheme()) {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(containerWidth, 800.dp))
            ) {
                searchBarState =
                    rememberContainedSearchBarState(
                        animationSpecForExpand = tween(durationMillis = 400)
                    )
                scope = rememberCoroutineScope()
                val textFieldState = rememberTextFieldState()
                SearchTopAppBar(
                    state = searchBarState,
                    searchBarHorizontalAlignment = Alignment.Start,
                    searchBarWidth = SearchBarWidth.adaptive(),
                    inputField = {
                        InputField(
                            modifier = Modifier.testTag(CollapsedInputFieldTestTag),
                            searchBarState = searchBarState,
                            textFieldState = textFieldState,
                        )
                    },
                )
                ExpandedFullScreenContainedSearchBar(
                    state = searchBarState,
                    inputField = {
                        InputField(
                            modifier = Modifier.testTag(expandedInputFieldTag),
                            searchBarState = searchBarState,
                            textFieldState = textFieldState,
                        )
                    },
                ) {
                    Text("Result")
                }
            }
        }

        val collapsedWidthPx =
            rule.onNodeWithTag(CollapsedInputFieldTestTag).fetchSemanticsNode().size.width

        rule.mainClock.autoAdvance = false
        rule.runOnIdle { scope.launch { searchBarState.animateToExpanded() } }

        // Advance halfway through the expansion animation: width in pixels should be between the
        // adaptive collapsed width and the full-screen dialog width.
        // Compare pixel widths because BasicEdgeToEdgeDialog creates a separate window that does
        // not inherit DeviceConfigurationOverride.ForcedSize's scaled LocalDensity.
        rule.mainClock.advanceTimeBy(200)
        val midWidthPx = rule.onNodeWithTag(expandedInputFieldTag).fetchSemanticsNode().size.width

        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        val finalWidthPx = rule.onNodeWithTag(expandedInputFieldTag).fetchSemanticsNode().size.width
        assertThat(midWidthPx).isGreaterThan(collapsedWidthPx)
        assertThat(midWidthPx).isLessThan(finalWidthPx)
    }

    @Test
    fun searchTopAppBar_iconRemovedDuringFullScreenExpansion_contained_doesNotJumpOrigin() {
        assertFullScreenExpansionDoesNotJumpOrigin(
            isContained = true,
            removeIconSynchronously = false,
        )
    }

    @Test
    fun searchTopAppBar_iconRemovedDuringFullScreenExpansion_doesNotJumpOrigin() {
        assertFullScreenExpansionDoesNotJumpOrigin(
            isContained = false,
            removeIconSynchronously = false,
        )
    }

    @Test
    fun searchTopAppBar_iconShownOnlyWhenCollapsed_fullScreenExpansion_contained_doesNotJumpOrigin() {
        assertFullScreenExpansionDoesNotJumpOrigin(
            isContained = true,
            removeIconSynchronously = true,
        )
    }

    @Test
    fun searchTopAppBar_iconShownOnlyWhenCollapsed_fullScreenExpansion_doesNotJumpOrigin() {
        assertFullScreenExpansionDoesNotJumpOrigin(
            isContained = false,
            removeIconSynchronously = true,
        )
    }

    private fun assertFullScreenExpansionDoesNotJumpOrigin(
        isContained: Boolean,
        removeIconSynchronously: Boolean,
    ) {
        val expandedInputFieldTag = "ExpandedInputField"
        var showNavigationIcon by mutableStateOf(true)
        lateinit var searchBarState: SearchBarState
        lateinit var scope: CoroutineScope
        rule.setMaterialContent(lightColorScheme()) {
            searchBarState =
                if (isContained) {
                    rememberContainedSearchBarState(
                        animationSpecForExpand = tween(durationMillis = 400)
                    )
                } else {
                    rememberSearchBarState(animationSpecForExpand = tween(durationMillis = 400))
                }
            scope = rememberCoroutineScope()
            val textFieldState = rememberTextFieldState()
            SearchTopAppBar(
                state = searchBarState,
                searchBarHorizontalAlignment = Alignment.Start,
                searchBarWidth = SearchBarWidth.adaptive(),
                navigationIcon = {
                    val visible =
                        if (removeIconSynchronously) {
                            searchBarState.targetValue == SearchBarValue.Collapsed
                        } else {
                            showNavigationIcon
                        }
                    if (visible) {
                        IconButton(onClick = {}) {
                            Icon(imageVector = Icons.Default.Menu, contentDescription = "Menu")
                        }
                    }
                },
                inputField = {
                    InputField(
                        modifier = Modifier.testTag(CollapsedInputFieldTestTag),
                        searchBarState = searchBarState,
                        textFieldState = textFieldState,
                    )
                },
            )
            val expandedInputField: @Composable () -> Unit = {
                InputField(
                    modifier = Modifier.testTag(expandedInputFieldTag),
                    searchBarState = searchBarState,
                    textFieldState = textFieldState,
                )
            }
            if (isContained) {
                ExpandedFullScreenContainedSearchBar(
                    state = searchBarState,
                    inputField = expandedInputField,
                ) {
                    Text("Result")
                }
            } else {
                ExpandedFullScreenSearchBar(
                    state = searchBarState,
                    inputField = expandedInputField,
                ) {
                    Text("Result")
                }
            }
        }

        val collapsedLeftPx =
            rule.onNodeWithTag(CollapsedInputFieldTestTag).fetchSemanticsNode().boundsInWindow.left

        rule.mainClock.autoAdvance = false
        rule.runOnIdle { scope.launch { searchBarState.animateToExpanded() } }
        rule.mainClock.advanceTimeBy(120)

        if (!removeIconSynchronously) {
            // Remove the navigation icon mid-expansion, which shifts the collapsed search bar in
            // the app bar towards the start edge.
            rule.runOnIdle { showNavigationIcon = false }
        }
        rule.mainClock.advanceTimeBy(48)

        val shiftedCollapsedLeftPx =
            rule.onNodeWithTag(CollapsedInputFieldTestTag).fetchSemanticsNode().boundsInWindow.left
        val expandingLeftPx =
            rule.onNodeWithTag(expandedInputFieldTag).fetchSemanticsNode().boundsInWindow.left

        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        val expandedLeftPx =
            rule.onNodeWithTag(expandedInputFieldTag).fetchSemanticsNode().boundsInWindow.left

        assertThat(shiftedCollapsedLeftPx).isLessThan(collapsedLeftPx)
        // The assertions below can only detect the expanding search bar following the shifted
        // collapsed search bar if the expanded search bar ends up no further from the start edge
        // than the shifted collapsed search bar.
        assertThat(expandedLeftPx).isAtMost(shiftedCollapsedLeftPx)
        // The expanding search bar keeps animating from where the collapsed search bar was before
        // it shifted, so it has not yet reached the shifted collapsed position. If it followed
        // the collapsed search bar, it would be at or past the shifted position.
        assertThat(expandingLeftPx).isGreaterThan(shiftedCollapsedLeftPx)
        assertThat(expandingLeftPx).isLessThan(collapsedLeftPx)
    }

    @Test
    fun searchTopAppBar_iconShownOnlyWhenCollapsed_fullScreenCollapse_returnsToCollapsedBounds() {
        val expandedInputFieldTag = "ExpandedInputField"
        lateinit var searchBarState: SearchBarState
        lateinit var scope: CoroutineScope
        rule.setMaterialContent(lightColorScheme()) {
            searchBarState =
                rememberSearchBarState(animationSpecForCollapse = tween(durationMillis = 400))
            scope = rememberCoroutineScope()
            val textFieldState = rememberTextFieldState()
            SearchTopAppBar(
                state = searchBarState,
                searchBarHorizontalAlignment = Alignment.Start,
                navigationIcon = {
                    if (searchBarState.targetValue == SearchBarValue.Collapsed) {
                        IconButton(onClick = {}) {
                            Icon(imageVector = Icons.Default.Menu, contentDescription = "Menu")
                        }
                    }
                },
                inputField = {
                    InputField(
                        modifier = Modifier.testTag(CollapsedInputFieldTestTag),
                        searchBarState = searchBarState,
                        textFieldState = textFieldState,
                    )
                },
            )
            ExpandedFullScreenSearchBar(
                state = searchBarState,
                inputField = {
                    InputField(
                        modifier = Modifier.testTag(expandedInputFieldTag),
                        searchBarState = searchBarState,
                        textFieldState = textFieldState,
                    )
                },
            ) {
                Text("Result")
            }
        }

        val collapsedLeftPx =
            rule.onNodeWithTag(CollapsedInputFieldTestTag).fetchSemanticsNode().boundsInWindow.left

        rule.runOnIdle { scope.launch { searchBarState.animateToExpanded() } }
        rule.waitForIdle()

        // While expanded, the navigation icon is hidden, so the collapsed search bar in the app
        // bar sits closer to the start edge.
        val collapsedLeftWithoutIconPx =
            rule.onNodeWithTag(CollapsedInputFieldTestTag).fetchSemanticsNode().boundsInWindow.left
        assertThat(collapsedLeftWithoutIconPx).isLessThan(collapsedLeftPx)

        rule.mainClock.autoAdvance = false
        rule.runOnIdle { scope.launch { searchBarState.animateToCollapsed() } }
        rule.mainClock.advanceTimeBy(200)

        val collapsingLeftPx =
            rule.onNodeWithTag(expandedInputFieldTag).fetchSemanticsNode().boundsInWindow.left

        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        // The navigation icon is shown again as soon as the collapse starts, so partway through
        // the collapse the search bar is heading for where the collapsed search bar is now, not
        // where it was while the icon was hidden.
        assertThat(collapsingLeftPx)
            .isGreaterThan((collapsedLeftWithoutIconPx + collapsedLeftPx) / 2)
        assertThat(collapsingLeftPx).isAtMost(collapsedLeftPx)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun searchTopAppBar_fullScreenExpansion_hidesCollapsedBarAfterDialogDraws() {
        lateinit var searchBarState: SearchBarState
        lateinit var scope: CoroutineScope
        rule.setMaterialContent(lightColorScheme()) {
            searchBarState =
                rememberSearchBarState(animationSpecForExpand = tween(durationMillis = 400))
            scope = rememberCoroutineScope()
            val textFieldState = rememberTextFieldState()
            SearchTopAppBar(
                state = searchBarState,
                colors =
                    SearchBarDefaults.searchTopAppBarColors(
                        appBarContainerColor = Color.White,
                        searchBarColors = SearchBarDefaults.colors(containerColor = Color.Red),
                    ),
                inputField = {
                    Box(
                        modifier =
                            Modifier.testTag(CollapsedInputFieldTestTag)
                                .size(100.dp, 56.dp)
                                .background(Color.Red)
                    )
                },
            )
            ExpandedFullScreenSearchBar(
                state = searchBarState,
                inputField = {
                    InputField(
                        searchBarState = searchBarState,
                        textFieldState = textFieldState,
                    )
                },
            ) {
                Text("Result")
            }
        }

        assertThat(searchBarState.isFullScreenDialogDrawn).isFalse()
        rule
            .onNodeWithTag(CollapsedInputFieldTestTag)
            .captureToImage()
            .assertContainsColor(Color.Red)

        rule.mainClock.autoAdvance = false
        rule.runOnIdle { scope.launch { searchBarState.animateToExpanded() } }
        rule.mainClock.advanceTimeBy(120)
        rule.waitForIdle()

        // Once the full-screen dialog has drawn during expansion, SearchTopAppBar hides the
        // collapsed bar underneath.
        assertThat(searchBarState.isFullScreenDialogDrawn).isTrue()
        rule
            .onNodeWithTag(CollapsedInputFieldTestTag)
            .captureToImage()
            .assertDoesNotContainColor(Color.Red)

        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertThat(searchBarState.isFullScreenDialogDrawn).isTrue()

        rule.runOnIdle { scope.launch { searchBarState.animateToCollapsed() } }
        rule.waitForIdle()

        // After collapse disposes the dialog, the flag resets and the collapsed bar is visible
        // again.
        assertThat(searchBarState.isFullScreenDialogDrawn).isFalse()
        rule
            .onNodeWithTag(CollapsedInputFieldTestTag)
            .captureToImage()
            .assertContainsColor(Color.Red)
    }

    @Test
    fun searchTopAppBar_adaptiveWidth_dockedExpanded_matchesCollapsedWidth() {
        val containerWidth = 800.dp
        val expandedInputFieldTag = "ExpandedInputField"
        // The input fields have a small size of their own, so the expanded input field only
        // matches the collapsed width if the adaptive width is passed on to it.
        rule.setMaterialContent(lightColorScheme()) {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(containerWidth, 800.dp))
            ) {
                val searchBarState = rememberSearchBarState(initialValue = SearchBarValue.Expanded)
                SearchTopAppBar(
                    state = searchBarState,
                    searchBarHorizontalAlignment = Alignment.Start,
                    searchBarWidth = SearchBarWidth.adaptive(),
                    inputField = {
                        Box(
                            modifier =
                                Modifier.testTag(CollapsedInputFieldTestTag).size(100.dp, 56.dp)
                        )
                    },
                )
                ExpandedDockedSearchBar(
                    state = searchBarState,
                    inputField = {
                        Box(modifier = Modifier.testTag(expandedInputFieldTag).size(100.dp, 56.dp))
                    },
                ) {
                    Text("Result")
                }
            }
        }

        // Compare pixel widths because Popup creates a separate window that does not inherit
        // DeviceConfigurationOverride.ForcedSize's scaled LocalDensity.
        val collapsedWidthPx =
            rule.onNodeWithTag(CollapsedInputFieldTestTag).fetchSemanticsNode().size.width
        val expandedWidthPx =
            rule.onNodeWithTag(expandedInputFieldTag).fetchSemanticsNode().size.width
        assertThat(expandedWidthPx).isEqualTo(collapsedWidthPx)
    }

    @Test
    fun searchTopAppBar_adaptiveWidth_minIntrinsicWidth_usesAdaptiveBreakpoint() {
        assertAdaptiveIntrinsicWidthUsesBreakpoint(IntrinsicSize.Min)
    }

    @Test
    fun searchTopAppBar_adaptiveWidth_maxIntrinsicWidth_usesAdaptiveBreakpoint() {
        assertAdaptiveIntrinsicWidthUsesBreakpoint(IntrinsicSize.Max)
    }

    private fun assertAdaptiveIntrinsicWidthUsesBreakpoint(intrinsicSize: IntrinsicSize) {
        rule.setMaterialContent(lightColorScheme()) {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(800.dp, 200.dp))
            ) {
                // ForcedSize passes fixed constraints, so loosen them for the intrinsic width to
                // take effect.
                Box(modifier = Modifier.wrapContentWidth(Alignment.Start).width(intrinsicSize)) {
                    val searchBarState = rememberSearchBarState()
                    val textFieldState = rememberTextFieldState()
                    SearchTopAppBar(
                        state = searchBarState,
                        searchBarWidth = SearchBarWidth.adaptive(),
                        inputField = {
                            InputField(
                                modifier = Modifier.testTag(CollapsedInputFieldTestTag),
                                searchBarState = searchBarState,
                                textFieldState = textFieldState,
                            )
                        },
                    )
                }
            }
        }

        rule
            .onNodeWithTag(CollapsedInputFieldTestTag)
            .assertWidthIsEqualTo(SearchBarAdaptiveWidthBreakpoint, tolerance = 1.dp)
    }

    @Test
    fun searchTopAppBar_adaptiveWidth_maxWidthBelowBreakpoint() {
        val maxWidthCap = 200.dp
        rule.setMaterialContent(lightColorScheme()) {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(800.dp, 200.dp))
            ) {
                val searchBarState = rememberSearchBarState()
                val textFieldState = rememberTextFieldState()
                SearchTopAppBar(
                    state = searchBarState,
                    searchBarWidth = SearchBarWidth.adaptive(maxWidth = maxWidthCap),
                    inputField = {
                        InputField(
                            modifier = Modifier.testTag(CollapsedInputFieldTestTag),
                            searchBarState = searchBarState,
                            textFieldState = textFieldState,
                        )
                    },
                )
            }
        }

        rule
            .onNodeWithTag(CollapsedInputFieldTestTag)
            .assertWidthIsEqualTo(maxWidthCap, tolerance = 1.dp)
    }

    @Test
    fun searchTopAppBar_adaptiveWidth_dynamicMaxWidthUpdate_remeasures() {
        var maxWidthCap by mutableStateOf(450.dp)
        rule.setMaterialContent(lightColorScheme()) {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(1200.dp, 200.dp))
            ) {
                val searchBarState = rememberSearchBarState()
                val textFieldState = rememberTextFieldState()
                SearchTopAppBar(
                    state = searchBarState,
                    searchBarWidth = SearchBarWidth.adaptive(maxWidth = maxWidthCap),
                    inputField = {
                        InputField(
                            modifier = Modifier.testTag(CollapsedInputFieldTestTag),
                            searchBarState = searchBarState,
                            textFieldState = textFieldState,
                        )
                    },
                )
            }
        }

        rule
            .onNodeWithTag(CollapsedInputFieldTestTag)
            .assertWidthIsEqualTo(450.dp, tolerance = 1.dp)

        rule.runOnIdle { maxWidthCap = 320.dp }
        rule
            .onNodeWithTag(CollapsedInputFieldTestTag)
            .assertWidthIsEqualTo(320.dp, tolerance = 1.dp)

        rule.runOnIdle { maxWidthCap = Dp.Unspecified }
        val expectedUncapped = (1200.dp - SearchBarAsTopBarPadding * 2) * 0.5f
        rule
            .onNodeWithTag(CollapsedInputFieldTestTag)
            .assertWidthIsEqualTo(expectedUncapped, tolerance = 1.dp)
    }

    @Test
    fun searchTopAppBar_adaptiveWidth_dockedWithGapExpanded_matchesCollapsedWidth() {
        val containerWidth = 800.dp
        val expandedInputFieldTag = "ExpandedInputField"
        // The input fields have a small size of their own, so the expanded input field only
        // matches the collapsed width if the adaptive width is passed on to it.
        rule.setMaterialContent(lightColorScheme()) {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(containerWidth, 800.dp))
            ) {
                val searchBarState =
                    rememberSearchBarWithGapState(initialValue = SearchBarValue.Expanded)
                SearchTopAppBar(
                    state = searchBarState,
                    searchBarHorizontalAlignment = Alignment.Start,
                    searchBarWidth = SearchBarWidth.adaptive(),
                    inputField = {
                        Box(
                            modifier =
                                Modifier.testTag(CollapsedInputFieldTestTag).size(100.dp, 56.dp)
                        )
                    },
                )
                ExpandedDockedSearchBarWithGap(
                    state = searchBarState,
                    inputField = {
                        Box(modifier = Modifier.testTag(expandedInputFieldTag).size(100.dp, 56.dp))
                    },
                ) {
                    Text("Result")
                }
            }
        }

        // Compare pixel widths because Popup creates a separate window that does not inherit
        // DeviceConfigurationOverride.ForcedSize's scaled LocalDensity.
        val collapsedWidthPx =
            rule.onNodeWithTag(CollapsedInputFieldTestTag).fetchSemanticsNode().size.width
        // The expanded input field is inside the clickable scrim, which merges its semantics.
        val expandedWidthPx =
            rule
                .onNodeWithTag(expandedInputFieldTag, useUnmergedTree = true)
                .fetchSemanticsNode()
                .size
                .width
        assertThat(expandedWidthPx).isEqualTo(collapsedWidthPx)
    }

    @Test
    fun searchBar_dockedExpanded_matchesCollapsedWidth() {
        rule.setMaterialContent(lightColorScheme()) {
            val searchBarState = rememberSearchBarState(initialValue = SearchBarValue.Expanded)
            SearchBar(
                modifier = Modifier.width(320.dp),
                state = searchBarState,
                inputField = {
                    Box(modifier = Modifier.testTag(CollapsedInputFieldTestTag).size(240.dp, 56.dp))
                },
            )
            ExpandedDockedSearchBar(
                state = searchBarState,
                inputField = {
                    Box(modifier = Modifier.testTag(ExpandedInputFieldTestTag).size(240.dp, 56.dp))
                },
            ) {
                Text("Result")
            }
        }

        rule.onNodeWithTag(ExpandedInputFieldTestTag).assertWidthIsEqualTo(320.dp)
    }

    @Test
    fun searchBar_dockedExpanded_collapsedWidthChanges_updatesExpandedWidth() {
        var collapsedWidth by mutableStateOf(240.dp)
        rule.setMaterialContent(lightColorScheme()) {
            val searchBarState = rememberSearchBarState(initialValue = SearchBarValue.Expanded)
            SearchBar(
                modifier = Modifier.width(collapsedWidth),
                state = searchBarState,
                inputField = {
                    Box(modifier = Modifier.testTag(CollapsedInputFieldTestTag).size(200.dp, 56.dp))
                },
            )
            ExpandedDockedSearchBar(
                state = searchBarState,
                inputField = {
                    Box(modifier = Modifier.testTag(ExpandedInputFieldTestTag).size(200.dp, 56.dp))
                },
            ) {
                Text("Result")
            }
        }

        rule.onNodeWithTag(ExpandedInputFieldTestTag).assertWidthIsEqualTo(240.dp)

        rule.runOnIdle { collapsedWidth = 320.dp }

        rule.onNodeWithTag(ExpandedInputFieldTestTag).assertWidthIsEqualTo(320.dp)
    }

    @Test
    fun searchBar_dockedWithGapExpanded_matchesCollapsedWidth() {
        rule.setMaterialContent(lightColorScheme()) {
            val searchBarState =
                rememberSearchBarWithGapState(initialValue = SearchBarValue.Expanded)
            SearchBar(
                modifier = Modifier.width(320.dp),
                state = searchBarState,
                inputField = {
                    Box(modifier = Modifier.testTag(CollapsedInputFieldTestTag).size(240.dp, 56.dp))
                },
            )
            ExpandedDockedSearchBarWithGap(
                state = searchBarState,
                inputField = {
                    Box(modifier = Modifier.testTag(ExpandedInputFieldTestTag).size(240.dp, 56.dp))
                },
            ) {
                Text("Result")
            }
        }

        rule
            .onNodeWithTag(ExpandedInputFieldTestTag, useUnmergedTree = true)
            .assertWidthIsEqualTo(320.dp)
    }

    @Test
    fun searchBar_dockedExpanded_explicitWidthModifierOverridesCollapsedWidth() {
        rule.setMaterialContent(lightColorScheme()) {
            val searchBarState = rememberSearchBarState(initialValue = SearchBarValue.Expanded)
            SearchBar(
                modifier = Modifier.width(320.dp),
                state = searchBarState,
                inputField = {
                    Box(modifier = Modifier.testTag(CollapsedInputFieldTestTag).size(240.dp, 56.dp))
                },
            )
            ExpandedDockedSearchBar(
                modifier = Modifier.width(260.dp),
                state = searchBarState,
                inputField = {
                    Box(modifier = Modifier.testTag(ExpandedInputFieldTestTag).size(240.dp, 56.dp))
                },
            ) {
                Text("Result")
            }
        }

        rule.onNodeWithTag(ExpandedInputFieldTestTag).assertWidthIsEqualTo(260.dp)
    }

    @Test
    fun searchBar_nonAdaptive_dockedWithGapExpanded_flagDisabled_preservesLooseInputFieldConstraints() {
        ComposeMaterial3Flags.isDockedSearchBarMatchCollapsedWidthEnabled = false
        rule.setMaterialContent(lightColorScheme()) {
            val searchBarState =
                rememberSearchBarWithGapState(initialValue = SearchBarValue.Expanded)
            SearchBar(
                modifier = Modifier.width(320.dp),
                state = searchBarState,
                inputField = {
                    Box(modifier = Modifier.testTag(CollapsedInputFieldTestTag).size(240.dp, 56.dp))
                },
            )
            ExpandedDockedSearchBarWithGap(
                state = searchBarState,
                inputField = {
                    Box(modifier = Modifier.testTag(ExpandedInputFieldTestTag).size(240.dp, 56.dp))
                },
            ) {
                Text("Result")
            }
        }

        rule
            .onNodeWithTag(ExpandedInputFieldTestTag, useUnmergedTree = true)
            .assertWidthIsEqualTo(240.dp)
    }

    @Test
    fun searchTopAppBar_adaptiveWidth_flagDisabled_dockedExpanded_matchesCollapsedWidth() {
        ComposeMaterial3Flags.isDockedSearchBarMatchCollapsedWidthEnabled = false
        val containerWidth = 800.dp
        rule.setMaterialContent(lightColorScheme()) {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(containerWidth, 800.dp))
            ) {
                val searchBarState = rememberSearchBarState(initialValue = SearchBarValue.Expanded)
                SearchTopAppBar(
                    state = searchBarState,
                    searchBarHorizontalAlignment = Alignment.Start,
                    searchBarWidth = SearchBarWidth.adaptive(),
                    inputField = {
                        Box(
                            modifier =
                                Modifier.testTag(CollapsedInputFieldTestTag).size(100.dp, 56.dp)
                        )
                    },
                )
                ExpandedDockedSearchBar(
                    state = searchBarState,
                    inputField = {
                        Box(
                            modifier =
                                Modifier.testTag(ExpandedInputFieldTestTag).size(100.dp, 56.dp)
                        )
                    },
                ) {
                    Text("Result")
                }
            }
        }

        val collapsedWidthPx =
            rule.onNodeWithTag(CollapsedInputFieldTestTag).fetchSemanticsNode().size.width
        val expandedWidthPx =
            rule.onNodeWithTag(ExpandedInputFieldTestTag).fetchSemanticsNode().size.width
        assertThat(expandedWidthPx).isEqualTo(collapsedWidthPx)
    }

    @Test
    fun searchBar_nonAdaptive_dockedExpanded_flagDisabled_preservesLooseInputFieldConstraints() {
        ComposeMaterial3Flags.isDockedSearchBarMatchCollapsedWidthEnabled = false
        rule.setMaterialContent(lightColorScheme()) {
            val searchBarState = rememberSearchBarState(initialValue = SearchBarValue.Expanded)
            SearchBar(
                modifier = Modifier.width(380.dp),
                state = searchBarState,
                inputField = {
                    Box(modifier = Modifier.testTag(CollapsedInputFieldTestTag).size(240.dp, 56.dp))
                },
            )
            ExpandedDockedSearchBar(
                state = searchBarState,
                inputField = {
                    Box(modifier = Modifier.testTag(ExpandedInputFieldTestTag).size(240.dp, 56.dp))
                },
            ) {
                Text("Result")
            }
        }

        rule.onNodeWithTag(ExpandedInputFieldTestTag).assertWidthIsEqualTo(240.dp)
    }

    @Test
    fun searchBar_stateUsedByAdaptiveSearchTopAppBarBefore_dockedExpanded_flagDisabled_isNotAdaptive() {
        ComposeMaterial3Flags.isDockedSearchBarMatchCollapsedWidthEnabled = false
        var useSearchTopAppBar by mutableStateOf(true)
        rule.setMaterialContent(lightColorScheme()) {
            val searchBarState = rememberSearchBarState(initialValue = SearchBarValue.Expanded)
            if (useSearchTopAppBar) {
                SearchTopAppBar(
                    state = searchBarState,
                    searchBarWidth = SearchBarWidth.adaptive(),
                    inputField = { Box(modifier = Modifier.size(240.dp, 56.dp)) },
                )
            } else {
                SearchBar(
                    modifier = Modifier.width(380.dp),
                    state = searchBarState,
                    inputField = { Box(modifier = Modifier.size(240.dp, 56.dp)) },
                )
            }
            ExpandedDockedSearchBar(
                state = searchBarState,
                inputField = {
                    Box(modifier = Modifier.testTag(ExpandedInputFieldTestTag).size(240.dp, 56.dp))
                },
            ) {
                Text("Result")
            }
        }

        rule.runOnIdle { useSearchTopAppBar = false }

        rule.onNodeWithTag(ExpandedInputFieldTestTag).assertWidthIsEqualTo(240.dp)
    }

    @Test
    fun searchBar_nonAdaptive_dockedExpanded_minWidthExceedingCollapsedWidth_doesNotCrash() {
        val expandedSearchBarTag = "ExpandedDockedSearchBar"
        rule.setMaterialContent(lightColorScheme()) {
            val searchBarState = rememberSearchBarState(initialValue = SearchBarValue.Expanded)
            SearchBar(
                modifier = Modifier.width(240.dp),
                state = searchBarState,
                inputField = {
                    Box(modifier = Modifier.testTag(CollapsedInputFieldTestTag).size(240.dp, 56.dp))
                },
            )
            ExpandedDockedSearchBar(
                modifier = Modifier.testTag(expandedSearchBarTag).width(320.dp),
                state = searchBarState,
                inputField = { Box(modifier = Modifier.size(240.dp, 56.dp)) },
            ) {
                Text("Result")
            }
        }

        rule.onNodeWithTag(expandedSearchBarTag).assertWidthIsEqualTo(320.dp)
    }

    @Test
    fun searchTopAppBar_adaptiveWidth_startAligned_rtl_dockedWithGapExpanded_alignsWithCollapsedBar() {
        rule.setMaterialContent(lightColorScheme()) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                val searchBarState =
                    rememberSearchBarWithGapState(initialValue = SearchBarValue.Expanded)
                SearchTopAppBar(
                    state = searchBarState,
                    searchBarHorizontalAlignment = Alignment.Start,
                    searchBarWidth = SearchBarWidth.adaptive(maxWidth = 200.dp),
                    inputField = {
                        Box(
                            modifier =
                                Modifier.testTag(CollapsedInputFieldTestTag).size(100.dp, 56.dp)
                        )
                    },
                )
                ExpandedDockedSearchBarWithGap(
                    state = searchBarState,
                    inputField = {
                        Box(
                            modifier =
                                Modifier.testTag(ExpandedInputFieldTestTag).size(100.dp, 56.dp)
                        )
                    },
                ) {
                    Text("Result")
                }
            }
        }

        val collapsedPosition =
            rule.onNodeWithTag(CollapsedInputFieldTestTag).fetchSemanticsNode().positionOnScreen
        val expandedPosition =
            rule
                .onNodeWithTag(ExpandedInputFieldTestTag, useUnmergedTree = true)
                .fetchSemanticsNode()
                .positionOnScreen
        assertThat(expandedPosition.x).isWithin(1f).of(collapsedPosition.x)
        assertThat(expandedPosition.y).isWithin(1f).of(collapsedPosition.y)
    }

    @Test
    fun searchTopAppBar_dockedWithGapExpanded_collapsedPositionChanges_updatesExpandedPosition() {
        assertDockedExpandedFollowsCollapsedPositionChange(withGap = true)
    }

    @Test
    fun searchTopAppBar_dockedExpanded_collapsedPositionChanges_updatesExpandedPosition() {
        assertDockedExpandedFollowsCollapsedPositionChange(withGap = false)
    }

    private fun assertDockedExpandedFollowsCollapsedPositionChange(withGap: Boolean) {
        var showNavigationIcon by mutableStateOf(true)
        rule.setMaterialContent(lightColorScheme()) {
            val searchBarState =
                if (withGap) {
                    rememberSearchBarWithGapState(initialValue = SearchBarValue.Expanded)
                } else {
                    rememberSearchBarState(initialValue = SearchBarValue.Expanded)
                }
            SearchTopAppBar(
                state = searchBarState,
                searchBarHorizontalAlignment = Alignment.Start,
                searchBarWidth = SearchBarWidth.adaptive(maxWidth = 200.dp),
                navigationIcon = {
                    if (showNavigationIcon) {
                        IconButton(onClick = {}) {
                            Icon(imageVector = Icons.Default.Menu, contentDescription = "Menu")
                        }
                    }
                },
                inputField = {
                    Box(modifier = Modifier.testTag(CollapsedInputFieldTestTag).size(100.dp, 56.dp))
                },
            )
            val expandedInputField: @Composable () -> Unit = {
                Box(modifier = Modifier.testTag(ExpandedInputFieldTestTag).size(100.dp, 56.dp))
            }
            if (withGap) {
                ExpandedDockedSearchBarWithGap(
                    state = searchBarState,
                    inputField = expandedInputField,
                ) {
                    Text("Result")
                }
            } else {
                ExpandedDockedSearchBar(state = searchBarState, inputField = expandedInputField) {
                    Text("Result")
                }
            }
        }

        val initialCollapsedNode =
            rule.onNodeWithTag(CollapsedInputFieldTestTag).fetchSemanticsNode()
        val initialCollapsedX = initialCollapsedNode.positionOnScreen.x
        val initialExpandedX =
            rule
                .onNodeWithTag(ExpandedInputFieldTestTag, useUnmergedTree = withGap)
                .fetchSemanticsNode()
                .positionOnScreen
                .x
        assertThat(initialExpandedX).isWithin(1f).of(initialCollapsedX)

        rule.runOnIdle { showNavigationIcon = false }
        rule.waitForIdle()

        val updatedCollapsedNode =
            rule.onNodeWithTag(CollapsedInputFieldTestTag).fetchSemanticsNode()
        val updatedCollapsedX = updatedCollapsedNode.positionOnScreen.x
        val updatedExpandedX =
            rule
                .onNodeWithTag(ExpandedInputFieldTestTag, useUnmergedTree = withGap)
                .fetchSemanticsNode()
                .positionOnScreen
                .x
        assertThat(updatedCollapsedNode.size.width).isEqualTo(initialCollapsedNode.size.width)
        assertThat(updatedCollapsedX).isLessThan(initialCollapsedX)
        assertThat(updatedExpandedX).isWithin(1f).of(updatedCollapsedX)
    }

    @Test
    fun searchBarWidth_nonPositiveMaxWidth_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            SearchBarWidth.adaptive(maxWidth = (-1).dp)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SearchBarWidth.adaptive(maxWidth = 0.dp)
        }
    }

    @Test
    fun searchBarWidth_infinityMaxWidth_equalsUnspecified() {
        assertThat(SearchBarWidth.adaptive(maxWidth = Dp.Infinity))
            .isEqualTo(SearchBarWidth.adaptive())
    }

    private fun setSearchTopAppBarContent(
        containerWidth: Dp,
        searchBarWidth: SearchBarWidth,
        searchBarHorizontalAlignment: Alignment.Horizontal = Alignment.CenterHorizontally,
        layoutDirection: LayoutDirection? = null,
        inputFieldModifier: Modifier = Modifier,
    ) {
        val forcedSize = DeviceConfigurationOverride.ForcedSize(DpSize(containerWidth, 800.dp))
        val override =
            if (layoutDirection != null) {
                forcedSize then DeviceConfigurationOverride.LayoutDirection(layoutDirection)
            } else {
                forcedSize
            }
        rule.setMaterialContent(lightColorScheme()) {
            DeviceConfigurationOverride(override) {
                val searchBarState = rememberSearchBarState()
                SearchTopAppBar(
                    state = searchBarState,
                    searchBarHorizontalAlignment = searchBarHorizontalAlignment,
                    searchBarWidth = searchBarWidth,
                    inputField = {
                        InputField(
                            modifier =
                                Modifier.testTag(CollapsedInputFieldTestTag)
                                    .then(inputFieldModifier),
                            searchBarState = searchBarState,
                            textFieldState = rememberTextFieldState(),
                        )
                    },
                )
            }
        }
    }

    @Composable
    private fun InputField(
        searchBarState: SearchBarState,
        textFieldState: TextFieldState,
        modifier: Modifier = Modifier,
        onSearch: (String) -> Unit = {},
        trailingIcon: (@Composable () -> Unit)? = null,
    ) {
        SearchBarDefaults.InputField(
            searchBarState = searchBarState,
            textFieldState = textFieldState,
            onSearch = onSearch,
            modifier = modifier,
            placeholder = { Text("Search") },
            trailingIcon = trailingIcon,
        )
    }

    @Composable
    private fun ObserveOverlappedFraction(
        scrollState: SearchBarScrollState,
        onObserved: (Float) -> Unit,
    ) {
        val overlappedFraction by
            remember(scrollState) { derivedStateOf { scrollState.overlappedFraction } }
        onObserved(overlappedFraction)
    }

    @Composable
    private fun SearchBarWithScrollableContent(
        searchBarScrollBehavior: SearchBarScrollBehavior =
            SearchBarDefaults.enterAlwaysSearchBarScrollBehavior(),
        reverseLayout: Boolean = false,
        lazyListState: LazyListState = rememberLazyListState(),
    ) {
        val textFieldState = rememberTextFieldState()
        val searchBarState = rememberSearchBarState()
        val scope = rememberCoroutineScope()
        Scaffold(
            modifier = Modifier.nestedScroll(searchBarScrollBehavior.nestedScrollConnection),
            topBar = {
                SearchTopAppBar(
                    modifier = Modifier.testTag(SearchBarTestTag),
                    scrollBehavior = searchBarScrollBehavior,
                    // No window insets, so the collapsed app bar has zero height in any window.
                    windowInsets = WindowInsets(0),
                    state = searchBarState,
                    inputField = {
                        InputField(
                            searchBarState = searchBarState,
                            textFieldState = textFieldState,
                            onSearch = { scope.launch { searchBarState.animateToCollapsed() } },
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { /* doSomething() */ }) {
                            Icon(imageVector = Icons.Default.Menu, contentDescription = "Menu")
                        }
                    },
                    actions = {
                        IconButton(onClick = { /* doSomething() */ }) {
                            Icon(
                                imageVector = Icons.Default.AccountCircle,
                                contentDescription = "Account",
                            )
                        }
                    },
                )
            },
        ) { innerPadding ->
            LazyColumn(
                modifier = Modifier.testTag(ScrollableContentTestTag),
                state = lazyListState,
                contentPadding = innerPadding,
                reverseLayout = reverseLayout,
            ) {
                items(100) {
                    Box(modifier = Modifier.fillMaxWidth().height(60.dp)) {
                        Text(text = it.toString())
                    }
                }
            }
        }
    }
}
