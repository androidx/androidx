/*
 * Copyright 2024 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package androidx.navigation3.ui

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.kruth.assertThat
import androidx.navigation3.defaultContentKey
import androidx.navigation3.first
import androidx.navigation3.fourth
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.DialogSceneStrategy
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.second
import androidx.navigation3.third
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import androidx.navigationevent.testing.TestNavigationEventDispatcherOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.compose.LocalSavedStateRegistryOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import com.google.common.truth.Truth.assertWithMessage
import kotlin.collections.toList
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlinx.serialization.Serializable
import org.junit.Rule
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class NavDisplayTest {
    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun navDisplayDisposedBeforeRecomposingPop_invokesOnPop_backStack() {
        /** Longer than NavDisplay's 700ms default transitions. */
        val backStack = mutableStateListOf(first, second)
        val poppedContentKeys = mutableListOf<Any>()
        val decorators =
            listOf(
                NavEntryDecorator(onPop = { contentKey: Any -> poppedContentKeys += contentKey }) {
                    entry: NavEntry<String> ->
                    entry.Content()
                }
            )
        var showNavDisplay by mutableStateOf(true)

        composeTestRule.setContent {
            if (showNavDisplay) {
                NavDisplay(
                    backStack = backStack,
                    entryDecorators = decorators,
                    entryProvider = { key: String ->
                        NavEntry(key, contentKey = key) { Text(key) }
                    },
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(first).assertDoesNotExist()
        composeTestRule.onNodeWithText(second).assertIsDisplayed()

        composeTestRule.runOnUiThread {
            backStack.removeAt(backStack.lastIndex)
            showNavDisplay = false
        }

        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(second).assertDoesNotExist()
        assertThat(poppedContentKeys).containsExactly(second)
    }

    @Test
    fun navDisplayDisposedBeforeRecomposingPop_invokesOnPop_entries() {
        /** Longer than NavDisplay's 700ms default transitions. */
        val backStack = mutableStateListOf(first, second)
        val poppedContentKeys = mutableListOf<Any>()
        val decorators =
            listOf(
                NavEntryDecorator(onPop = { contentKey: Any -> poppedContentKeys += contentKey }) {
                    entry: NavEntry<String> ->
                    entry.Content()
                }
            )
        lateinit var decoratedEntries: List<NavEntry<String>>
        var showNavDisplay by mutableStateOf(true)

        composeTestRule.setContent {
            val keys = backStack.toList()
            val entryProvider =
                entryProvider<String> {
                    entry(first, contentKey = first) { Text(first) }
                    entry(second, contentKey = second) { Text(second) }
                }
            val entries: List<NavEntry<String>> by
                remember(keys) {
                    derivedStateOf { keys.map { key -> entryProvider.invoke(key) } }
                }
            decoratedEntries =
                rememberDecoratedNavEntries(
                    entries = entries,
                    entryDecorators = decorators,
                )
            if (showNavDisplay) {
                NavDisplay(
                    entries = decoratedEntries,
                    onBack = { backStack.removeLastOrNull() },
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(first).assertDoesNotExist()
        composeTestRule.onNodeWithText(second).assertIsDisplayed()

        composeTestRule.runOnUiThread {
            backStack.removeAt(backStack.lastIndex)
            showNavDisplay = false
        }
        composeTestRule.waitForIdle()

        assertThat(decoratedEntries.map { it.contentKey }).containsExactly(first)
        composeTestRule.onNodeWithText(second).assertDoesNotExist()
        assertThat(poppedContentKeys).containsExactly(second)
    }

    @Test
    fun testContentShown() {
        composeTestRule.setContent {
            val backStack = remember { mutableStateListOf(first) }
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeAt(backStack.lastIndex) },
            ) {
                NavEntry(first) { Text(first) }
            }
        }

        assertThat(composeTestRule.onNodeWithText(first).isDisplayed()).isTrue()
    }

    @Test
    fun testContentChanged() {
        lateinit var backStack: MutableList<Any>
        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first) }
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeAt(backStack.lastIndex) },
            ) {
                when (it) {
                    first -> NavEntry(first) { Text(first) }
                    second -> NavEntry(second) { Text(second) }
                    else -> error("Invalid key passed")
                }
            }
        }

        assertThat(composeTestRule.onNodeWithText(first).isDisplayed()).isTrue()

        composeTestRule.runOnIdle { backStack.add(second) }

        assertThat(composeTestRule.onNodeWithText(first).isDisplayed()).isFalse()
        assertThat(composeTestRule.onNodeWithText(second).isDisplayed()).isTrue()
    }

    @Test
    fun testDialog() {
        lateinit var backStack: MutableList<Any>
        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first) }
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeAt(backStack.lastIndex) },
                sceneStrategies = listOf(DialogSceneStrategy()),
            ) {
                when (it) {
                    first ->
                        NavEntry(first) {
                            Button(onClick = { backStack += second }) { Text(first) }
                        }
                    second ->
                        NavEntry(second, metadata = DialogSceneStrategy.dialog()) { Text(second) }
                    else -> error("Invalid key passed")
                }
            }
        }

        assertThat(composeTestRule.onNodeWithText(first).isDisplayed()).isTrue()

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(first).performClick()

        composeTestRule.waitForIdle()
        // Both first and second should be showing if we are on a dialog.
        assertThat(composeTestRule.onNodeWithText(first).isDisplayed()).isTrue()
        assertThat(composeTestRule.onNodeWithText(second).isDisplayed()).isTrue()
    }

    @Test
    fun testOnBack() {
        lateinit var onBackDispatcher: OnBackPressedDispatcher
        lateinit var backStack: MutableList<Any>
        composeTestRule.setContent {
            onBackDispatcher = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            backStack = remember { mutableStateListOf(first) }
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeAt(backStack.lastIndex) },
            ) {
                when (it) {
                    first -> NavEntry(first) { Text(first) }
                    second -> NavEntry(second) { Text(second) }
                    else -> error("Invalid key passed")
                }
            }
        }

        assertThat(composeTestRule.onNodeWithText(first).isDisplayed()).isTrue()

        composeTestRule.runOnIdle { backStack.add(second) }

        assertThat(composeTestRule.onNodeWithText(second).isDisplayed()).isTrue()

        composeTestRule.runOnIdle { onBackDispatcher.onBackPressed() }

        assertThat(composeTestRule.onNodeWithText(first).isDisplayed()).isTrue()
    }

    @Test
    fun testStateOfInactiveContentIsRestoredWhenWeGoBackToIt() {
        lateinit var numberOnScreen1: MutableState<Int>
        lateinit var backStack: NavBackStack<NavKey>
        composeTestRule.setContent {
            backStack = rememberNavBackStack(First)
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeAt(backStack.lastIndex) },
            ) {
                when (it) {
                    First ->
                        NavEntry(First, First.toString()) {
                            numberOnScreen1 = rememberSaveable { mutableStateOf(0) }
                        }
                    Second -> NavEntry(Second, Second.toString()) {}
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.runOnIdle {
            assertWithMessage("Initial number should be 0").that(numberOnScreen1.value).isEqualTo(0)
            numberOnScreen1.value++
            assertWithMessage("The number should be 1").that(numberOnScreen1.value).isEqualTo(1)
            backStack.add(Second)
        }

        composeTestRule.runOnIdle { backStack.removeAt(backStack.size - 1) }

        composeTestRule.runOnIdle {
            assertWithMessage("The number should be restored")
                .that(numberOnScreen1.value)
                .isEqualTo(1)
        }
    }

    @Test
    fun testStateIsRemovedOnPop() {
        lateinit var numberOnScreen1: MutableState<Int>
        lateinit var numberOnScreen2: MutableState<Int>
        lateinit var backStack: NavBackStack<NavKey>
        composeTestRule.setContent {
            backStack = rememberNavBackStack(First)
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeAt(backStack.lastIndex) },
            ) {
                when (it) {
                    First ->
                        NavEntry(First, First.toString()) {
                            numberOnScreen1 = rememberSaveable { mutableStateOf(0) }
                            Text("numberOnScreen1: ${numberOnScreen1.value}")
                        }
                    Second ->
                        NavEntry(Second, Second.toString()) {
                            numberOnScreen2 = rememberSaveable { mutableStateOf(0) }
                            Text("numberOnScreen2: ${numberOnScreen2.value}")
                        }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.runOnIdle {
            assertWithMessage("Initial number should be 0").that(numberOnScreen1.value).isEqualTo(0)
            numberOnScreen1.value++
            numberOnScreen1.value++
        }

        composeTestRule.runOnIdle {
            assertWithMessage("The number should be 2").that(numberOnScreen1.value).isEqualTo(2)
        }

        assertThat(composeTestRule.onNodeWithText("numberOnScreen1: 2").isDisplayed()).isTrue()

        composeTestRule.runOnIdle { backStack.add(Second) }

        composeTestRule.runOnIdle {
            assertWithMessage("Initial number should be 0").that(numberOnScreen2.value).isEqualTo(0)
            numberOnScreen2.value++
            numberOnScreen2.value++
            numberOnScreen2.value++
            numberOnScreen2.value++
        }

        composeTestRule.runOnIdle {
            assertWithMessage("The number should be 4").that(numberOnScreen2.value).isEqualTo(4)
        }

        assertThat(composeTestRule.onNodeWithText("numberOnScreen2: 4").isDisplayed()).isTrue()

        composeTestRule.runOnIdle { backStack.removeAt(backStack.size - 1) }

        composeTestRule.runOnIdle {
            assertWithMessage("The number should be restored")
                .that(numberOnScreen1.value)
                .isEqualTo(2)
        }

        assertThat(composeTestRule.onNodeWithText("numberOnScreen1: 2").isDisplayed()).isTrue()

        composeTestRule.runOnIdle { backStack.add(Second) }

        composeTestRule.runOnIdle {
            assertWithMessage("Initial number should be 0").that(numberOnScreen2.value).isEqualTo(0)
        }

        assertThat(composeTestRule.onNodeWithText("numberOnScreen2: 0").isDisplayed()).isTrue()
    }

    @Test
    fun testIndividualSavedStateRegistries() {
        lateinit var mainRegistry: SavedStateRegistry
        lateinit var registry1: SavedStateRegistry
        lateinit var registry2: SavedStateRegistry
        lateinit var backStack: MutableList<Any>
        composeTestRule.setContent {
            mainRegistry = LocalSavedStateRegistryOwner.current.savedStateRegistry
            backStack = remember { mutableStateListOf(first) }
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeAt(backStack.lastIndex) },
                entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
            ) {
                when (it) {
                    first ->
                        NavEntry(first) {
                            registry1 = LocalSavedStateRegistryOwner.current.savedStateRegistry
                        }
                    second ->
                        NavEntry(second) {
                            registry2 = LocalSavedStateRegistryOwner.current.savedStateRegistry
                        }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.runOnIdle {
            assertWithMessage("Registries should be unique")
                .that(mainRegistry)
                .isNotEqualTo(registry1)
            backStack.add(second)
        }

        composeTestRule.runOnIdle {
            assertWithMessage("Registries should be unique").that(registry2).isNotEqualTo(registry1)
        }
    }

    @Test
    fun swappingOutMultipleBackStacks() {
        lateinit var backStack1: MutableList<String>
        lateinit var backStack2: MutableList<String>
        lateinit var backStack3: MutableList<String>
        lateinit var state: MutableState<Int>

        composeTestRule.setContent {
            backStack1 = remember { mutableStateListOf(first) }
            backStack2 = remember { mutableStateListOf(second) }
            backStack3 = remember { mutableStateListOf(third) }
            state = remember { mutableStateOf(1) }
            val backStack =
                when (state.value) {
                    1 -> backStack1
                    2 -> backStack2
                    else -> backStack3
                }

            NavDisplay(
                backStack =
                    when (state.value) {
                        1 -> backStack1
                        2 -> backStack2
                        else -> backStack3
                    },
                onBack = { backStack.removeAt(backStack.lastIndex) },
                entryProvider =
                    entryProvider {
                        entry(first) { Text(first) }
                        entry(second) { Text(second) }
                        entry(third) { Text(third) }
                        entry(fourth) { Text(fourth) }
                    },
            )
        }

        composeTestRule.waitForIdle()
        assertThat(composeTestRule.onNodeWithText(first).isDisplayed()).isTrue()

        composeTestRule.runOnIdle { state.value = 2 }
        composeTestRule.waitForIdle()
        assertThat(composeTestRule.onNodeWithText(second).isDisplayed()).isTrue()

        composeTestRule.runOnIdle { state.value = 3 }
        composeTestRule.waitForIdle()
        assertThat(composeTestRule.onNodeWithText(third).isDisplayed()).isTrue()

        composeTestRule.runOnIdle { backStack3.add(fourth) }

        assertThat(backStack3).containsExactly(third, fourth)
        assertThat(composeTestRule.onNodeWithText(fourth).isDisplayed()).isTrue()
    }

    @Test
    fun testInitEmptyBackstackThrows() {
        lateinit var backStack: MutableList<Any>
        val fail =
            assertFailsWith<IllegalArgumentException> {
                composeTestRule.setContent {
                    backStack = remember { mutableStateListOf() }
                    NavDisplay(
                        backStack = backStack,
                        onBack = { backStack.removeAt(backStack.lastIndex) },
                    ) {
                        NavEntry(first) {}
                    }
                }
            }
        assertThat(fail.message).isEqualTo("NavDisplay backstack cannot be empty")
    }

    @Test
    fun testPopToEmptyBackstackThrows() {
        lateinit var backStack: MutableList<Any>
        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first) }
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeAt(backStack.lastIndex) },
            ) {
                when (it) {
                    first -> NavEntry(first) { Text(first) }
                    second -> NavEntry(second) { Text(second) }
                    else -> error("Invalid key passed")
                }
            }
        }

        assertThat(composeTestRule.onNodeWithText(first).isDisplayed()).isTrue()

        val fail =
            assertFailsWith<IllegalArgumentException> {
                composeTestRule.runOnIdle { backStack.clear() }
                composeTestRule.waitForIdle()
            }
        assertThat(fail.message).isEqualTo("NavDisplay backstack cannot be empty")
    }

    @Test
    fun testPopAddInSameFrame() {
        lateinit var backStack: MutableList<Any>
        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first) }
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeAt(backStack.lastIndex) },
            ) {
                when (it) {
                    first -> NavEntry(first) { Text(first) }
                    second -> NavEntry(second) { Text(second) }
                    else -> error("Invalid key passed")
                }
            }
        }

        assertThat(composeTestRule.onNodeWithText(first).isDisplayed()).isTrue()
        assertThat(backStack).containsExactly(first)

        composeTestRule.runOnIdle { backStack.add(second) }
        assertThat(backStack).containsExactly(first, second)

        assertThat(composeTestRule.onNodeWithText(second).isDisplayed()).isTrue()

        composeTestRule.runOnIdle {
            backStack.removeAt(backStack.size - 1)
            backStack.add(second)
        }
        assertThat(backStack).containsExactly(first, second)

        assertThat(composeTestRule.onNodeWithText(second).isDisplayed()).isTrue()
    }

    @Test
    fun testPopAddInCenterInSameFrame() {
        lateinit var backStack: MutableList<Any>
        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first, third, fourth) }
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeAt(backStack.lastIndex) },
            ) {
                when (it) {
                    first -> NavEntry(first) { Text(first) }
                    second -> NavEntry(second) { Text(second) }
                    third -> NavEntry(third) { Text(third) }
                    fourth -> NavEntry(fourth) { Text(fourth) }
                    else -> error("Invalid key passed")
                }
            }
        }
        assertThat(backStack).containsExactly(first, third, fourth)

        assertThat(composeTestRule.onNodeWithText(fourth).isDisplayed()).isTrue()

        composeTestRule.runOnIdle {
            backStack.add(1, second)
            backStack.removeAt(backStack.size - 1)
        }
        assertThat(backStack).containsExactly(first, second, third)

        assertThat(composeTestRule.onNodeWithText(third).isDisplayed()).isTrue()
    }

    @Test
    fun testDuplicateKeyStateIsShared() {
        lateinit var numberOnScreen1: MutableState<Int>
        lateinit var backStack: NavBackStack<NavKey>
        composeTestRule.setContent {
            backStack = rememberNavBackStack(First)
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeAt(backStack.lastIndex) },
            ) {
                when (it) {
                    First ->
                        NavEntry(First, First.toString()) {
                            numberOnScreen1 = rememberSaveable { mutableStateOf(0) }
                            Text("numberOnScreen1: ${numberOnScreen1.value}")
                        }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.waitForIdle()

        assertWithMessage("Initial number should be 0").that(numberOnScreen1.value).isEqualTo(0)
        numberOnScreen1.value++
        numberOnScreen1.value++

        composeTestRule.onNodeWithText("numberOnScreen1: 2").assertIsDisplayed()

        backStack.add(First)
        composeTestRule.waitForIdle()

        assertWithMessage("Initial number should be 0").that(numberOnScreen1.value).isEqualTo(2)
        composeTestRule.onNodeWithText("numberOnScreen1: 2").assertIsDisplayed()

        backStack.removeLastOrNull()
        composeTestRule.waitForIdle()

        assertWithMessage("The number should be restored").that(numberOnScreen1.value).isEqualTo(2)
        composeTestRule.onNodeWithText("numberOnScreen1: 2").assertIsDisplayed()
    }

    @Test
    fun testDuplicateKeyStateNestedStateIsCorrect() {
        lateinit var numberOnScreen1: MutableState<Int>
        lateinit var nestedNumberOnScreen1: MutableState<Int>
        lateinit var backStack: NavBackStack<NavKey>
        lateinit var nestedBackStack: NavBackStack<NavKey>
        composeTestRule.setContent {
            backStack = rememberNavBackStack(First)
            nestedBackStack = rememberNavBackStack(First)
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeAt(backStack.lastIndex) },
            ) { outerKey ->
                when (outerKey) {
                    First ->
                        NavEntry(First, First.toString()) {
                            numberOnScreen1 = rememberSaveable { mutableStateOf(0) }
                            Column {
                                Text("numberOnScreen1: ${numberOnScreen1.value}")
                                NavDisplay(
                                    backStack = nestedBackStack,
                                    onBack = { nestedBackStack.removeLastOrNull() },
                                ) { innerKey ->
                                    when (innerKey) {
                                        First ->
                                            NavEntry(First, First.toString()) {
                                                nestedNumberOnScreen1 = rememberSaveable {
                                                    mutableStateOf(0)
                                                }
                                                Text(
                                                    "nestedNumberOnScreen1: ${nestedNumberOnScreen1.value}"
                                                )
                                            }
                                        else -> error("Invalid key passed")
                                    }
                                }
                            }
                        }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.runOnIdle {
            assertWithMessage("Initial number should be 0").that(numberOnScreen1.value).isEqualTo(0)
            numberOnScreen1.value++
            numberOnScreen1.value++
        }

        assertThat(composeTestRule.onNodeWithText("numberOnScreen1: 2").isDisplayed()).isTrue()

        composeTestRule.runOnIdle {
            assertWithMessage("Initial number should be 0")
                .that(nestedNumberOnScreen1.value)
                .isEqualTo(0)
            nestedNumberOnScreen1.value++
        }

        assertThat(composeTestRule.onNodeWithText("nestedNumberOnScreen1: 1").isDisplayed())
            .isTrue()
    }

    @Test
    fun testMultiPaneDisplay() {
        val leftText = "left screen"
        val rightText = "right screen"
        val singleText = "single screen"

        val backStack = mutableStateListOf("left", "right")
        composeTestRule.setContent {
            NavDisplay(
                sceneStrategies = listOf(TestTwoPaneSceneStrategy()),
                backStack = backStack,
            ) { key ->
                when (key) {
                    "left" -> NavEntry("left") { Text(leftText) }
                    "right" -> NavEntry("right") { Text(rightText) }
                    "single" -> NavEntry("single") { Text(singleText) }
                    else -> error("invalid key")
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(leftText).assertIsDisplayed()
        composeTestRule.onNodeWithText(rightText).assertIsDisplayed()

        backStack.clear()
        backStack.add("single")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(leftText).assertIsNotDisplayed()
        composeTestRule.onNodeWithText(rightText).assertIsNotDisplayed()
        composeTestRule.onNodeWithText(singleText).assertIsDisplayed()
    }

    @Test
    fun testNestedNavDisplayPredictiveBackStartWithSingleEntryDoesNotCrash() {
        val outerBackStack = mutableStateListOf(first, second) // outer: Home -> Detail
        val innerBackStack = mutableStateListOf(third) // inner has exactly 1 entry

        val owner = TestNavigationEventDispatcherOwner()
        val dispatcher = owner.navigationEventDispatcher
        val input = DirectNavigationEventInput()
        dispatcher.addInput(input)

        composeTestRule.setContent {
            val childOwner = rememberNavigationEventDispatcherOwner(parent = owner)
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides childOwner) {
                NavDisplay(
                    backStack = outerBackStack,
                    onBack = {
                        // Back handlers are no-ops here: we only care about crash behavior.
                    },
                ) { key ->
                    when (key) {
                        first ->
                            NavEntry(first) { // Home
                                Text("parent='$first',child='null'")
                            }
                        second ->
                            NavEntry(second) { // Detail
                                NavDisplay(
                                    backStack = innerBackStack,
                                    onBack = {
                                        // Same rationale as above.
                                    },
                                ) {
                                    NavEntry(third) { Text("parent='$second',child='$third'") }
                                }
                            }
                        else -> error("Cannot find NavEntry for $key")
                    }
                }
            }
        }

        // Visible state: Detail with a single child entry.
        composeTestRule.onNodeWithText("parent='$second',child='$third'").assertIsDisplayed()
        composeTestRule.onNodeWithText("parent='$first',child='null'").assertDoesNotExist()

        // b/441933162 — Regression: starting predictive back (backStarted) used to crash with
        // NoSuchElementException from SinglePaneSceneStrategy.calculateScene(...) when the inner
        // NavDisplay tried to build a peek scene despite empty previousEntries (child stack had 1
        // item).
        input.backStarted(NavigationEvent(progress = 0.1F))
        composeTestRule.waitForIdle()
        input.backProgressed(NavigationEvent(progress = 0.5F))
        composeTestRule.waitForIdle()
        input.backCompleted()
        composeTestRule.waitForIdle()

        // State remains unchanged, 'onBack' is no-op.
        composeTestRule.onNodeWithText("parent='$second',child='$third'").assertIsDisplayed()
        composeTestRule.onNodeWithText("parent='$first',child='null'").assertDoesNotExist()
    }

    @Test
    fun testSceneStrategiesThenFirstStrategy() {
        composeTestRule.setContent {
            NavDisplay(
                backStack = listOf(first, second),
                sceneStrategies =
                    listOf(TestTwoPaneSceneStrategy<String>(), SinglePaneSceneStrategy()),
            ) {
                when (it) {
                    first -> NavEntry(first) { Text(first) }
                    second -> NavEntry(second) { Text(second) }
                    else -> error("Invalid key passed")
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("first").assertIsDisplayed()
        composeTestRule.onNodeWithText("second").assertIsDisplayed()
    }

    @Test
    fun testSceneStrategiesThenChainedStrategy() {
        composeTestRule.setContent {
            NavDisplay(
                backStack = listOf(first),
                sceneStrategies =
                    listOf(TestTwoPaneSceneStrategy<String>(), SinglePaneSceneStrategy()),
            ) {
                when (it) {
                    first -> NavEntry(first) { Text(first) }
                    else -> error("Invalid key passed")
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("first").assertIsDisplayed()
    }

    @Test
    fun testOnPopCalledWhenSwappingBackStacksWithSharedDecorator() {
        // We use onPop to verify that entries are correctly removed when their back stack
        // is no longer being used. This also implicitly verifies that NavDisplay correctly
        // waits for any exit animations to complete before triggering onPop, as onPop is
        // only called once an entry has been entirely removed from the composition.
        val poppedKeys = mutableListOf<Any>()
        val decorator =
            NavEntryDecorator<String>(onPop = { key -> poppedKeys.add(key) }) { entry ->
                entry.Content()
            }

        var backStackState by mutableStateOf(1)
        val backStack1 = mutableStateListOf(first)
        val backStack2 = mutableStateListOf(second)
        composeTestRule.setContent {
            NavDisplay(
                backStack = if (backStackState == 1) backStack1 else backStack2,
                entryDecorators = listOf(decorator),
                onBack = {},
            ) { key ->
                when (key) {
                    first -> NavEntry(first) { Text(first) }
                    second -> NavEntry(second) { Text(second) }
                    third -> NavEntry(third) { Text(third) }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.waitForIdle()
        assertWithMessage("poppedKeys should be empty initially").that(poppedKeys).isEmpty()

        // Moving forward in the backstack should not trigger any pops.
        composeTestRule.runOnIdle { backStack1.add(third) }
        composeTestRule.waitForIdle()

        assertWithMessage("poppedKeys should be empty after forward navigation")
            .that(poppedKeys)
            .isEmpty()

        // When we swap backstacks, all entries in the old backstack are removed from composition.
        // NavDisplay should only trigger onPop once the exit animations for these entries
        // have completed. waitForIdle() ensures we wait for those animations.
        composeTestRule.runOnIdle { backStackState = 2 }
        composeTestRule.waitForIdle()

        assertWithMessage(
                "Swapping the active backstack should trigger onPop for all entries " +
                    "in the previously active backstack"
            )
            .that(poppedKeys)
            .containsExactly(first.defaultContentKey(), third.defaultContentKey())
    }

    @Test
    fun testOnPopCalledWhenSwappingBackStacksWithMultipleDecorator() {
        val poppedKeys1 = mutableListOf<Any>()
        val decorator1 =
            NavEntryDecorator<String>(onPop = { key -> poppedKeys1.add(key) }) { entry ->
                entry.Content()
            }

        val poppedKeys2 = mutableListOf<Any>()
        val decorator2 =
            NavEntryDecorator<String>(onPop = { key -> poppedKeys2.add(key) }) { entry ->
                entry.Content()
            }

        var backStackState by mutableStateOf(1)
        val backStack1 = mutableStateListOf(first)
        val backStack2 = mutableStateListOf(second)

        composeTestRule.setContent {
            // We simulate the Multiple Back Stack pattern where each backstack is decorated
            // independently and the resulting entries are hoisted above NavDisplay.
            val entries1 =
                rememberDecoratedNavEntries(
                    backStack = backStack1,
                    entryDecorators = listOf(decorator1),
                    entryProvider = { NavEntry(it) { Text(it) } },
                )
            val entries2 =
                rememberDecoratedNavEntries(
                    backStack = backStack2,
                    entryDecorators = listOf(decorator2),
                    entryProvider = { NavEntry(it) { Text(it) } },
                )

            val entries = if (backStackState == 1) entries1 else entries2

            NavDisplay(entries = entries, onBack = {})
        }

        composeTestRule.waitForIdle()
        assertThat(poppedKeys1).isEmpty()
        assertThat(poppedKeys2).isEmpty()

        // Switch to backstack 2.
        composeTestRule.runOnIdle { backStackState = 2 }
        composeTestRule.waitForIdle()

        // Even though backstack 1 is no longer displayed, its entries are still held by the
        // hoisted rememberDecoratedNavEntries(backStack1), so onPop should NOT be called.
        assertWithMessage("onPop should NOT be called for hoisted backstack when it's just hidden")
            .that(poppedKeys1)
            .isEmpty()

        assertThat(composeTestRule.onNodeWithText(second).isDisplayed()).isTrue()

        // Now if we pop from the hidden backstack...
        composeTestRule.runOnIdle { backStack1.removeLastOrNull() }
        composeTestRule.waitForIdle()

        // It should be popped even if it's hidden!
        assertWithMessage("onPop SHOULD be called when an entry is removed from a hidden backstack")
            .that(poppedKeys1)
            .containsExactly(first.defaultContentKey())
    }

    @Test
    fun testInterruptPopWithPop() {
        val backStack = mutableStateListOf(first, second, third)

        composeTestRule.setContent {
            NavDisplay(
                backStack = backStack,
                sceneStrategies = listOf(TestTwoPaneSceneStrategy()),
                onBack = { backStack.removeLastOrNull() },
            ) { key ->
                NavEntry(key) { Text(key) }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.mainClock.autoAdvance = false

        // Pop 'third' in frame 1 and advance clock slightly so pop 1 transition is actively running
        // mid-flight
        backStack.removeLastOrNull()
        composeTestRule.mainClock.advanceTimeBy(50)

        // Pop 'second' while pop 1 exit transition is still actively animating
        backStack.removeLastOrNull()
        composeTestRule.mainClock.advanceTimeBy(50)

        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()

        // Verify 'first' is displayed
        composeTestRule.onNodeWithText(first).assertIsDisplayed()
    }
}

@Serializable object First : NavKey

@Serializable object Second : NavKey
