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

package androidx.appstate.integration.multiplatformtestapp.widget

import android.content.Context
import androidx.appstate.integration.multiplatformtestapp.FocusSessionManager
import androidx.appstate.transform.listener
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * A Glance widget session only stays composed for a short while after an update. This keeps the
 * widget fresh for the whole focus session by nudging it whenever the *derived* summary changes
 * (once per tick while running, never while idle), with no WorkManager or AlarmManager involved:
 * `listener {}` is a transform that produces a side effect instead of a value.
 */
class FocusWidgetUpdater(
    private val context: Context,
    private val focusManager: FocusSessionManager,
    private val scope: CoroutineScope,
) {
    private var job: Job? = null

    fun start() {
        if (job != null) return
        job = scope.launch {
            listener {
                val summary by focusManager.summary
                LaunchedEffect(summary) { FocusWidget().updateAll(context) }
            }
        }
    }
}
