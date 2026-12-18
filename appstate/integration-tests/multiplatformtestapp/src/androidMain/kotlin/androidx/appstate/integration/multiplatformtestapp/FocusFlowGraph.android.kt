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

import android.content.Context
import androidx.appstate.datastore.StateStoreSerializer
import androidx.appstate.integration.multiplatformtestapp.widget.FocusWidgetUpdater
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okio.FileSystem
import okio.Path.Companion.toOkioPath

private val lock = Any()
private var processGraph: FocusFlowGraph? = null

/**
 * The process-wide [FocusFlowGraph], created on first use from the application context. Both the
 * Activity and the Glance widget (which runs with no Activity around) resolve the same instance.
 */
val Context.focusFlowGraph: FocusFlowGraph
    get() =
        synchronized(lock) {
            processGraph ?: createGraph(applicationContext).also { processGraph = it }
        }

private fun createGraph(context: Context): FocusFlowGraph {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val file = File(context.filesDir, "datastore/focus_flow.json").apply { parentFile?.mkdirs() }
    val dataStore =
        DataStoreFactory.create(
            storage = OkioStorage(FileSystem.SYSTEM, StateStoreSerializer) { file.toOkioPath() },
            scope = scope,
        )
    val graph = FocusFlowGraph(scope = scope, dataStore = dataStore)
    FocusWidgetUpdater(context, graph.focusManager, scope).start()
    return graph
}
