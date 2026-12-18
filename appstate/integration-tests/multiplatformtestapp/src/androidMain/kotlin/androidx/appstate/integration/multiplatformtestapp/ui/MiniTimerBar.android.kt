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
import androidx.appstate.integration.multiplatformtestapp.FocusSummary
import androidx.appstate.integration.multiplatformtestapp.MiniTimerViewModel
import androidx.appstate.integration.multiplatformtestapp.focusFlowGraph
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

/**
 * Persistent bottom bar showing the running session; hidden while idle. Tap to open the full timer,
 * "More" toggles inline controls.
 */
@Composable
fun MiniTimerBar(
    onClick: () -> Unit,
    graph: FocusFlowGraph = LocalContext.current.focusFlowGraph,
) {
    val viewModel: MiniTimerViewModel = viewModel { graph.miniTimerViewModel() }
    val uiState by viewModel.uiState
    val summary = uiState.summary as? FocusSummary.Active ?: return

    Surface(
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            LinearProgressIndicator(
                progress = { summary.progress },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = summary.phase.label + if (summary.isPaused) " · paused" else "",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = summary.label,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (uiState.showControls) {
                    if (summary.isPaused) {
                        TextButton(onClick = viewModel::resume) { Text("Resume") }
                    } else {
                        TextButton(onClick = viewModel::pause) { Text("Pause") }
                    }
                    Spacer(Modifier.width(4.dp))
                }
                TextButton(onClick = viewModel::toggleExpanded) {
                    Text(if (viewModel.isExpanded) "Less" else "More")
                }
            }
        }
    }
}
