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

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

data class Task(val id: String, val title: String, val estimatePomodoros: Int)

/**
 * Stand-in for a Room DAO: tasks are exposed as cold [Flow]s so the transforms have a genuine
 * Flow-based source to bridge with `collectAsState`.
 */
class TaskRepository {

    private val tasks =
        MutableStateFlow(
            listOf(
                Task(id = "1", title = "Write the design doc", estimatePomodoros = 4),
                Task(id = "2", title = "Review incoming changes", estimatePomodoros = 2),
                Task(id = "3", title = "Reply to design doc comments", estimatePomodoros = 1),
                Task(id = "4", title = "Plan next quarter", estimatePomodoros = 3),
            )
        )

    fun observeTasks(): Flow<List<Task>> = tasks

    fun observeTask(id: String?): Flow<Task?> = tasks.map { list ->
        for (index in list.indices) {
            val task = list[index]
            if (task.id == id) return@map task
        }
        null
    }
}
