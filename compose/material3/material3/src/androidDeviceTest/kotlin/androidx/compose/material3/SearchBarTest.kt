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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ForcedSize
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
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
import kotlinx.coroutines.launch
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
    fun appBarWithSearch_usesAndConsumesWindowInsets() {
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
                AppBarWithSearch(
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
                searchBarTopInset + with(density) { AppBarWithSearchVerticalPadding.roundToPx() }
            )
        assertThat(childConsumedInsets.getTop(density)).isEqualTo(searchBarTopInset)
    }

    @Suppress("DEPRECATION")
    @Test
    fun appBarWithSearch_scrollBehavior_showsAndHidesWithVerticalScroll() {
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
    fun appBarWithSearch_scrollBehavior_showsAndHidesWithVerticalScroll_reverseLayout() {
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
    fun appBarWithSearch_scrollBehavior_scrollDisabled() {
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
    fun appBarWithSearch_scrollBehavior_restoresOffsetState() {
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

    @Suppress("DEPRECATION")
    @Test
    fun appBarWithSearch_correctlyPadsWhenParentHandlesInsetsAndContentPaddingIsUsed() {
        val appBarHeightDp = SearchBarTokens.ContainerHeight + AppBarWithSearchVerticalPadding * 2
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
                    AppBarWithSearch(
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
    fun appBarWithSearch_drawsContainerColorBehindWindowInsets() {
        val topInsetDp = 40.dp
        val horizontalInsetDp = 20.dp
        var topInsetPx = 0
        var horizontalInsetPx = 0

        rule.setMaterialContent(lightColorScheme()) {
            topInsetPx = with(LocalDensity.current) { topInsetDp.roundToPx() }
            horizontalInsetPx = with(LocalDensity.current) { horizontalInsetDp.roundToPx() }
            val searchBarState = rememberSearchBarState()
            Box(Modifier.testTag(BoxTestTag).fillMaxWidth().background(Color.Blue)) {
                AppBarWithSearch(
                    state = searchBarState,
                    windowInsets =
                        WindowInsets(
                            left = horizontalInsetDp,
                            top = topInsetDp,
                            right = horizontalInsetDp,
                        ),
                    colors =
                        SearchBarDefaults.appBarWithSearchColors(appBarContainerColor = Color.Red),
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
    fun appBarWithSearch_transparentContainer_doesNotPaintBehindWindowInsets() {
        val topInsetDp = 40.dp
        var topInsetPx = 0

        rule.setMaterialContent(lightColorScheme()) {
            topInsetPx = with(LocalDensity.current) { topInsetDp.roundToPx() }
            val searchBarState = rememberSearchBarState()
            Box(Modifier.testTag(BoxTestTag).fillMaxWidth().background(Color.Blue)) {
                AppBarWithSearch(
                    state = searchBarState,
                    windowInsets = WindowInsets(top = topInsetDp),
                    colors =
                        SearchBarDefaults.appBarWithSearchColors(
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
    fun appBarWithSearch_scrollBehavior_keepsWindowInsetsBackgroundWhenCollapsed() {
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
                    AppBarWithSearch(
                        modifier = Modifier.testTag(SearchBarTestTag),
                        state = searchBarState,
                        scrollBehavior = scrollBehavior,
                        windowInsets = WindowInsets(top = topInsetDp),
                        colors =
                            SearchBarDefaults.appBarWithSearchColors(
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
    fun appBarWithSearch_paintedWindowInsets_blocksTapsToContentBehind() {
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
                AppBarWithSearch(
                    state = searchBarState,
                    windowInsets =
                        WindowInsets(
                            left = horizontalInsetDp,
                            top = topInsetDp,
                            right = horizontalInsetDp,
                        ),
                    colors =
                        SearchBarDefaults.appBarWithSearchColors(appBarContainerColor = Color.Red),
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
    fun appBarWithSearch_transparentContainer_allowsTapsThroughWindowInsets() {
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
                AppBarWithSearch(
                    modifier = Modifier.testTag(SearchBarTestTag),
                    state = searchBarState,
                    scrollBehavior = scrollBehavior,
                    windowInsets = WindowInsets(top = topInsetDp),
                    colors =
                        SearchBarDefaults.appBarWithSearchColors(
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
    fun appBarWithSearch_scrollBehavior_dragsCollapsedWindowInsetsStripAndBlocksTaps() {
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
                    AppBarWithSearch(
                        modifier = Modifier.testTag(SearchBarTestTag),
                        state = searchBarState,
                        scrollBehavior = scrollBehavior,
                        windowInsets = WindowInsets(top = topInsetDp),
                        colors =
                            SearchBarDefaults.appBarWithSearchColors(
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
    fun appBarWithSearch_scrollBehavior_cachesModifierWhenCanScrollResultUnchanged() {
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
    fun appBarWithSearch_minWidth() {
        rule.setMaterialContent(lightColorScheme()) {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(800.dp, 1800.dp))
            ) {
                val searchBarState = rememberSearchBarState()
                AppBarWithSearch(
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
    fun appBarWithSearch_maxWidth() {
        rule.setMaterialContent(lightColorScheme()) {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(800.dp, 1800.dp))
            ) {
                val searchBarState = rememberSearchBarState()
                AppBarWithSearch(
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
    private fun SearchBarWithScrollableContent(
        searchBarScrollBehavior: SearchBarScrollBehavior =
            SearchBarDefaults.enterAlwaysSearchBarScrollBehavior(),
        reverseLayout: Boolean = false,
    ) {
        val textFieldState = rememberTextFieldState()
        val searchBarState = rememberSearchBarState()
        val scope = rememberCoroutineScope()
        Scaffold(
            modifier = Modifier.nestedScroll(searchBarScrollBehavior.nestedScrollConnection),
            topBar = {
                AppBarWithSearch(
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
