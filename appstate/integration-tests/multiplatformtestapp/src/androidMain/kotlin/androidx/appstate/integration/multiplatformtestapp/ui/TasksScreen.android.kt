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

package androidx.appstate.integration.multiplatformtestapp.ui

import androidx.appstate.integration.multiplatformtestapp.FocusFlowGraph
import androidx.appstate.integration.multiplatformtestapp.FocusPhase
import androidx.appstate.integration.multiplatformtestapp.Task
import androidx.appstate.integration.multiplatformtestapp.TasksViewModel
import androidx.appstate.integration.multiplatformtestapp.focusFlowGraph
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksScreen(
    onOpenFocus: () -> Unit,
    graph: FocusFlowGraph = LocalContext.current.focusFlowGraph,
) {
    val viewModel: TasksViewModel = viewModel { graph.tasksViewModel() }
    val tasks by viewModel.tasks.collectAsStateWithLifecycle(initialValue = emptyList())
    val session by viewModel.session
    val config by viewModel.focusConfig

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("FocusFlow") },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
            )
        },
        bottomBar = { MiniTimerBar(onClick = onOpenFocus, graph = graph) },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    text =
                        "Today: ${session.completedPomodoros} / ${config.dailyGoalPomodoros} pomodoros",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            item {
                FocusLengthSetting(
                    focusMinutes = config.focusMinutes,
                    onChange = viewModel::updateFocusMinutes,
                )
            }
            items(tasks, key = { it.id }) { task ->
                val isActive = session.phase != FocusPhase.Idle && session.activeTaskId == task.id
                TaskRow(
                    task = task,
                    isActive = isActive,
                    canStart = session.phase == FocusPhase.Idle,
                    onClick = {
                        if (!isActive) viewModel.startFocus(task.id)
                        onOpenFocus()
                    },
                )
            }
        }
    }
}

@Composable
private fun FocusLengthSetting(focusMinutes: Int, onChange: (Int) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Focus length: $focusMinutes min", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Persisted with statestore-datastore; survives process death",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            @Suppress("DEPRECATION")
            Slider(
                value = focusMinutes.toFloat(),
                onValueChange = { onChange(it.toInt()) },
                valueRange = 1f..60f,
                steps = 58,
            )
        }
    }
}

@Composable
private fun TaskRow(task: Task, isActive: Boolean, canStart: Boolean, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(task.title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    "${task.estimatePomodoros} pomodoro${if (task.estimatePomodoros == 1) "" else "s"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Button(onClick = onClick, enabled = canStart || isActive) {
                Text(if (isActive) "Open" else "Start")
            }
        }
    }
}
