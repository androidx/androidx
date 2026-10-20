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

import androidx.appstate.datastore.PersistToDataStore
import androidx.appstate.statestore.StateStoreKey
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable

/** Where the timer is in the focus / break cycle. */
enum class FocusPhase {
    Idle,
    Focusing,
    Break,
}

/** The running session, shared process-wide through [androidx.appstate.statestore.StateStore]. */
@Serializable
data class FocusSession(
    val phase: FocusPhase = FocusPhase.Idle,
    val isPaused: Boolean = false,
    val activeTaskId: String? = null,
    val completedPomodoros: Int = 0,
)

@Serializable object FocusSessionKey : StateStoreKey<FocusSession>(defaultValue = FocusSession())

/** Seconds left in the current phase; written once per tick while a session is running. */
@Serializable object RemainingSecondsKey : StateStoreKey<Int>(defaultValue = 0)

/** User settings. Persisted across process death on Android, see [FocusConfigKey]. */
@Serializable
data class FocusConfig(
    val focusMinutes: Int = 25,
    val breakMinutes: Int = 5,
    val dailyGoalPomodoros: Int = 8,
)

/**
 * Key for [FocusConfig]. [PersistToDataStore] is what makes `syncToDataStore` save it to the
 * DataStore the graph is created with, see [FocusFlowGraph].
 */
@Serializable
object FocusConfigKey :
    StateStoreKey<FocusConfig>(defaultValue = FocusConfig()), PersistToDataStore<FocusConfig> {
    override val name: String = "focus_config"
    override val serializer: KSerializer<FocusConfig> = FocusConfig.serializer()
}

/** Total length of [phase] in seconds for this configuration. */
fun FocusConfig.secondsFor(phase: FocusPhase): Int =
    when (phase) {
        FocusPhase.Idle -> 0
        FocusPhase.Focusing -> focusMinutes * 60
        FocusPhase.Break -> breakMinutes * 60
    }

/** `1500` → `"25:00"` */
fun Int.toClockLabel(): String = "${this / 60}:${(this % 60).toString().padStart(2, '0')}"
