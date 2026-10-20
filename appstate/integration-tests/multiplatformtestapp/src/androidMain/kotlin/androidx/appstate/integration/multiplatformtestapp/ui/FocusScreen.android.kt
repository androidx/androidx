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
import androidx.appstate.integration.multiplatformtestapp.FocusScreenViewModel
import androidx.appstate.integration.multiplatformtestapp.FocusUiState
import androidx.appstate.integration.multiplatformtestapp.focusFlowGraph
import androidx.appstate.integration.multiplatformtestapp.toClockLabel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FocusScreen(
    onBack: () -> Unit,
    graph: FocusFlowGraph = LocalContext.current.focusFlowGraph,
) {
    // Created during this composition: the ViewModel's transform starts while the UI is composing
    val viewModel: FocusScreenViewModel = viewModel { graph.focusScreenViewModel() }
    // Plain Compose State from the ViewModel's transform, no collectAsState needed
    val uiState by viewModel.uiState

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Focus") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(innerPadding).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            when (val state = uiState) {
                FocusUiState.Idle -> IdleContent(onBack)
                is FocusUiState.Running ->
                    RunningContent(
                        state = state,
                        onPause = viewModel::pause,
                        onResume = viewModel::resume,
                        onStop = viewModel::stop,
                    )
            }
        }
    }
}

@Composable
private fun IdleContent(onBack: () -> Unit) {
    Text("No active session", style = MaterialTheme.typography.headlineSmall)
    Spacer(Modifier.height(8.dp))
    Text(
        "Pick a task to start focusing.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(24.dp))
    Button(onClick = onBack) { Text("Choose a task") }
}

@Composable
private fun RunningContent(
    state: FocusUiState.Running,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
) {
    Text(
        text = state.phase.label + if (state.isPaused) " · paused" else "",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = state.taskTitle,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.SemiBold,
    )
    Spacer(Modifier.height(32.dp))
    Text(
        text = state.remainingSeconds.toClockLabel(),
        fontSize = 72.sp,
        fontWeight = FontWeight.Light,
    )
    Spacer(Modifier.height(16.dp))
    LinearProgressIndicator(
        progress = {
            if (state.totalSeconds == 0) 0f
            else 1f - state.remainingSeconds / state.totalSeconds.toFloat()
        },
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(32.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.isPaused) {
            Button(onClick = onResume) { Text("Resume") }
        } else {
            Button(onClick = onPause) { Text("Pause") }
        }
        OutlinedButton(onClick = onStop) { Text("Stop") }
    }
}

internal val FocusPhase.label: String
    get() =
        when (this) {
            FocusPhase.Focusing -> "Focusing"
            FocusPhase.Break -> "Break"
            FocusPhase.Idle -> ""
        }
