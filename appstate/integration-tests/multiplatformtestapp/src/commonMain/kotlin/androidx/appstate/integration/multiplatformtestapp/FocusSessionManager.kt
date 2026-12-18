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

package androidx.appstate.integration.multiplatformtestapp

import androidx.appstate.statestore.StateStore
import androidx.appstate.transform.transform
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The app-wide, *derived* view of the focus session.
 *
 * Produced once by the `transform` in [FocusSessionManager.summary] and consumed by every surface
 * that needs it: the in-app mini timer, the home-screen widget and the tests.
 */
sealed interface FocusSummary {
    data object Idle : FocusSummary

    data class Active(
        val phase: FocusPhase,
        val isPaused: Boolean,
        /** Pre-formatted `m:ss` countdown. */
        val label: String,
        /** `0f` at the start of the phase, `1f` when the phase ends. */
        val progress: Float,
        val completedPomodoros: Int,
    ) : FocusSummary
}

/**
 * Owns the timer. Writes go to [StateStore], the single source of truth, and come back out as
 * Compose [State]: directly ([session], [remainingSeconds]) and derived ([summary]).
 *
 * @param scope application scope that owns the ticker and the [summary] transform
 * @param tickMillis how often [RemainingSecondsKey] is decremented; tests shorten it
 */
class FocusSessionManager(
    private val stateStore: StateStore,
    private val scope: CoroutineScope,
    private val tickMillis: Long = 1_000,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private var timerJob: Job? = null

    val session: State<FocusSession> = stateStore[FocusSessionKey]
    val remainingSeconds: State<Int> = stateStore[RemainingSecondsKey]

    /**
     * Derived once, in application scope. Reading [session] first and returning early keeps the
     * transform subscribed to nothing else while idle.
     */
    val summary: State<FocusSummary> =
        transform<FocusSummary>(
            initialValue = FocusSummary.Idle,
            scope = scope,
            dispatcher = dispatcher,
        ) {
            val current by session
            if (current.phase == FocusPhase.Idle) return@transform FocusSummary.Idle

            val remaining by remainingSeconds
            val config by stateStore[FocusConfigKey]
            val total = config.secondsFor(current.phase)

            FocusSummary.Active(
                phase = current.phase,
                isPaused = current.isPaused,
                label = remember(remaining) { remaining.toClockLabel() },
                progress = if (total == 0) 0f else 1f - remaining / total.toFloat(),
                completedPomodoros = current.completedPomodoros,
            )
        }

    fun startFocus(taskId: String) {
        val config = stateStore[FocusConfigKey].value
        stateStore[FocusSessionKey] =
            FocusSession(phase = FocusPhase.Focusing, activeTaskId = taskId)
        stateStore[RemainingSecondsKey] = config.secondsFor(FocusPhase.Focusing)
        startTicker()
    }

    fun pauseFocus() {
        timerJob?.cancel()
        stateStore.update(FocusSessionKey) { it.copy(isPaused = true) }
    }

    fun resumeFocus() {
        stateStore.update(FocusSessionKey) { it.copy(isPaused = false) }
        startTicker()
    }

    fun stopFocus() {
        timerJob?.cancel()
        stateStore.update(FocusSessionKey) {
            FocusSession(completedPomodoros = it.completedPomodoros)
        }
        stateStore[RemainingSecondsKey] = 0
    }

    private fun startTicker() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (isActive) {
                delay(tickMillis)
                stateStore.update(RemainingSecondsKey) { (it - 1).coerceAtLeast(0) }
                if (remainingSeconds.value == 0 && !advancePhase()) break
            }
        }
    }

    /**
     * Focusing → Break (counting the pomodoro), Break → Idle. Returns `true` while there is a phase
     * left to tick through.
     */
    private fun advancePhase(): Boolean {
        val current = session.value
        return when (current.phase) {
            FocusPhase.Focusing -> {
                val config = stateStore[FocusConfigKey].value
                stateStore[FocusSessionKey] =
                    current.copy(
                        phase = FocusPhase.Break,
                        completedPomodoros = current.completedPomodoros + 1,
                    )
                stateStore[RemainingSecondsKey] = config.secondsFor(FocusPhase.Break)
                true
            }
            FocusPhase.Break,
            FocusPhase.Idle -> {
                stateStore[FocusSessionKey] =
                    FocusSession(completedPomodoros = current.completedPomodoros)
                stateStore[RemainingSecondsKey] = 0
                false
            }
        }
    }
}
