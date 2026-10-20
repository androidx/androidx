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

import androidx.activity.compose.BackHandler
import androidx.appstate.integration.multiplatformtestapp.FocusFlowGraph
import androidx.appstate.integration.multiplatformtestapp.focusFlowGraph
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

private enum class Screen {
    Tasks,
    Focus,
}

/** Two screens, no navigation library: the task list (with the mini timer) and the full timer. */
@Composable
fun FocusFlowApp(graph: FocusFlowGraph = LocalContext.current.focusFlowGraph) {
    var screen by rememberSaveable { mutableStateOf(Screen.Tasks) }

    BackHandler(enabled = screen == Screen.Focus) { screen = Screen.Tasks }

    AnimatedContent(
        targetState = screen,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "screen",
    ) { target ->
        when (target) {
            Screen.Tasks -> TasksScreen(onOpenFocus = { screen = Screen.Focus }, graph = graph)
            Screen.Focus -> FocusScreen(onBack = { screen = Screen.Tasks }, graph = graph)
        }
    }
}
