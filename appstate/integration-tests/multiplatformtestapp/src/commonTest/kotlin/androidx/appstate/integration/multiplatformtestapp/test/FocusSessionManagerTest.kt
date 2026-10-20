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

import androidx.appstate.integration.multiplatformtestapp.FocusConfig
import androidx.appstate.integration.multiplatformtestapp.FocusConfigKey
import androidx.appstate.integration.multiplatformtestapp.FocusPhase
import androidx.appstate.integration.multiplatformtestapp.FocusSummary
import androidx.appstate.integration.multiplatformtestapp.RemainingSecondsKey
import androidx.appstate.transform.testing.transformTest
import androidx.kruth.assertThat
import kotlin.test.Test
import kotlin.time.Duration.Companion.seconds

/** The app-scoped `transform` ([FocusSessionManager.summary]) derived from StateStore writes. */
class FocusSessionManagerTest {

    @Test
    fun summaryFollowsStartTickPauseResumeStop() = transformTest {
        val graph = testGraph()
        val focusManager = graph.focusManager
        advance()
        assertThat(focusManager.summary.value).isEqualTo(FocusSummary.Idle)

        focusManager.startFocus(taskId = "1")
        advance()
        val initial = focusManager.summary.value as FocusSummary.Active
        assertThat(initial.phase).isEqualTo(FocusPhase.Focusing)
        assertThat(initial.isPaused).isFalse()
        assertThat(initial.label).isEqualTo("25:00")
        assertThat(initial.progress).isEqualTo(0f)

        // Every StateStore tick is a new derived value with a re-formatted label
        advanceTimeBy(1.seconds)
        advance()
        val ticked = focusManager.summary.value as FocusSummary.Active
        assertThat(ticked.label).isEqualTo("24:59")
        assertThat(ticked.progress).isGreaterThan(0f)

        // Pausing cancels the ticker: the derived label freezes
        focusManager.pauseFocus()
        advance()
        val paused = focusManager.summary.value as FocusSummary.Active
        assertThat(paused.isPaused).isTrue()
        advanceTimeBy(5.seconds)
        advance()
        assertThat((focusManager.summary.value as FocusSummary.Active).label)
            .isEqualTo(paused.label)

        focusManager.resumeFocus()
        advanceTimeBy(1.seconds)
        advance()
        val resumed = focusManager.summary.value as FocusSummary.Active
        assertThat(resumed.isPaused).isFalse()
        assertThat(resumed.label).isEqualTo("24:58")

        focusManager.stopFocus()
        advance()
        assertThat(focusManager.summary.value).isEqualTo(FocusSummary.Idle)
    }

    @Test
    fun finishingFocusStartsABreakAndCountsThePomodoro() = transformTest {
        val graph = testGraph()
        val focusManager = graph.focusManager
        graph.stateStore[FocusConfigKey] = FocusConfig(focusMinutes = 1, breakMinutes = 1)
        focusManager.startFocus(taskId = "2")
        advance()
        assertThat((focusManager.summary.value as FocusSummary.Active).label).isEqualTo("1:00")

        // StateStore is the source of truth, so the test can fast-forward the countdown
        graph.stateStore[RemainingSecondsKey] = 1
        advanceTimeBy(1.seconds)
        advance()
        val onBreak = focusManager.summary.value as FocusSummary.Active
        assertThat(onBreak.phase).isEqualTo(FocusPhase.Break)
        assertThat(onBreak.completedPomodoros).isEqualTo(1)
        assertThat(focusManager.session.value.activeTaskId).isEqualTo("2")

        graph.stateStore[RemainingSecondsKey] = 1
        advanceTimeBy(1.seconds)
        advance()
        assertThat(focusManager.summary.value).isEqualTo(FocusSummary.Idle)
        assertThat(focusManager.session.value.phase).isEqualTo(FocusPhase.Idle)
        assertThat(focusManager.session.value.completedPomodoros).isEqualTo(1)
    }

    @Test
    fun idleSummaryDoesNotReactToConfigOrCountdownWrites() = transformTest {
        val graph = testGraph()
        val focusManager = graph.focusManager
        advance()

        graph.stateStore[RemainingSecondsKey] = 42
        graph.stateStore[FocusConfigKey] = FocusConfig(focusMinutes = 50)
        advance()
        assertThat(focusManager.summary.value).isEqualTo(FocusSummary.Idle)

        // ...but the next session picks the new config up
        focusManager.startFocus(taskId = "3")
        advance()
        assertThat((focusManager.summary.value as FocusSummary.Active).label).isEqualTo("50:00")
    }
}
