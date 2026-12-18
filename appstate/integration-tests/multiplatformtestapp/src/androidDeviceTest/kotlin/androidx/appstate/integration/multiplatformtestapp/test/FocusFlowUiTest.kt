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

package androidx.appstate.integration.multiplatformtestapp.test

import androidx.appstate.integration.multiplatformtestapp.ui.FocusFlowApp
import androidx.appstate.integration.multiplatformtestapp.ui.FocusFlowTheme
import androidx.appstate.transform.testing.transformTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The transforms as the UI sees them. Both ViewModels are created *during* a composition
 * (`viewModel { }`), i.e. their transforms start while the UI is composing, and the mini timer's
 * transform reads the app-scoped one.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class FocusFlowUiTest {

    @get:Rule val composeRule = createComposeRule()

    @Test
    fun focusScreen_pauseResumeStopRoundTripThroughStateStore() = transformTest {
        val graph = testGraph()
        composeRule.setContent { FocusFlowTheme { FocusFlowApp(graph) } }
        composeRule.waitForIdle()
        advance()

        composeRule.onAllNodesWithText("Start").onFirst().performClick()
        advance()
        advance()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Focusing").assertIsDisplayed()

        composeRule.onNodeWithText("Pause").performClick()
        advance()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Focusing · paused").assertIsDisplayed()

        composeRule.onNodeWithText("Resume").performClick()
        advance()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Focusing").assertIsDisplayed()

        // Stop -> the StateStore session goes back to Idle -> the transform's early return
        composeRule.onNodeWithText("Stop").performClick()
        advance()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No active session").assertIsDisplayed()
        composeRule.onNode(hasText("Choose a task")).assertIsDisplayed()
    }

    @Test
    fun miniTimerBar_showsTheSharedSummaryAndItsOwnExpandedState() = transformTest {
        val graph = testGraph()
        composeRule.setContent { FocusFlowTheme { FocusFlowApp(graph) } }
        composeRule.waitForIdle()
        advance()

        composeRule.onAllNodesWithText("Start").onFirst().performClick()
        advance()
        advance()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Focusing").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Back").performClick()
        advance()
        advance()
        composeRule.waitForIdle()

        // Back on the task list: the bar is driven by the transform-of-transform
        composeRule.onNodeWithText("More").assertIsDisplayed()
        composeRule.onNodeWithText("Focusing").assertIsDisplayed()
        composeRule.onNodeWithText("Open").assertIsDisplayed()

        composeRule.onNodeWithText("More").performClick()
        advance()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Less").assertIsDisplayed()

        composeRule.onNodeWithText("Pause").performClick()
        advance()
        advance()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Focusing · paused").assertIsDisplayed()
        composeRule.onNodeWithText("Resume").assertIsDisplayed()

        // The full screen reads the same StateStore state
        composeRule.onNodeWithText("Open").performClick()
        advance()
        advance()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Back").assertIsDisplayed()
        composeRule.onNodeWithText("Focusing · paused").assertIsDisplayed()
        composeRule.onNodeWithText("Resume").assertIsDisplayed()
    }
}
