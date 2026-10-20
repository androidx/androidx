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

import androidx.appstate.integration.multiplatformtestapp.FocusFlowGraph
import androidx.appstate.integration.multiplatformtestapp.FocusPhase
import androidx.appstate.integration.multiplatformtestapp.FocusSummary
import androidx.appstate.integration.multiplatformtestapp.widget.FocusWidgetContent
import androidx.compose.runtime.getValue
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestResult
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Glance widget composes against the app-scoped transform's `State` in Glance's headless test
 * host, another non-UI Compose composition, reading `focusManager.summary` like the real widget.
 */
@MediumTest
@RunWith(AndroidJUnit4::class)
class FocusWidgetTest {

    private val graph =
        FocusFlowGraph(scope = CoroutineScope(SupervisorJob() + Dispatchers.Default))
    private val focusManager
        get() = graph.focusManager

    @After
    fun tearDown() {
        graph.scope.cancel()
    }

    @Test
    fun idleSummaryRendersPlaceholder() = runGlanceAppWidgetUnitTest {
        setContext(ApplicationProvider.getApplicationContext())
        provideComposable {
            val summary by focusManager.summary
            FocusWidgetContent(summary)
        }
        onNode(hasText("No active session")).assertExists()
    }

    @Test
    fun activeSummaryFromTransformRendersCountdown(): TestResult {
        runBlocking {
            focusManager.startFocus(taskId = "1")
            focusManager.pauseFocus() // freeze the label so the assertion is deterministic
            focusManager.summary.awaitValue { (it as? FocusSummary.Active)?.isPaused == true }
        }
        val summary = focusManager.summary.value as FocusSummary.Active
        check(summary.phase == FocusPhase.Focusing)

        return runGlanceAppWidgetUnitTest {
            setContext(ApplicationProvider.getApplicationContext())
            provideComposable {
                val current by focusManager.summary
                FocusWidgetContent(current)
            }
            onNode(hasText("Focusing · paused")).assertExists()
            onNode(hasText(summary.label)).assertExists()
            onNode(hasText("Resume")).assertExists()
        }
    }
}
