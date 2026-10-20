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
import androidx.appstate.integration.multiplatformtestapp.FocusPhase
import androidx.appstate.integration.multiplatformtestapp.FocusSummary
import androidx.appstate.integration.multiplatformtestapp.MainActivity
import androidx.appstate.integration.multiplatformtestapp.R
import androidx.appstate.integration.multiplatformtestapp.focusFlowGraph
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.Button
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.components.Scaffold
import androidx.glance.appwidget.components.TitleBar
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle

/**
 * A consumer of derived state that lives outside any Activity: Glance is Compose, so reading the
 * app-scoped `summary` subscribes the widget to the same transform the in-app mini timer uses.
 */
class FocusWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val focusManager = context.focusFlowGraph.focusManager
        provideContent {
            val summary by focusManager.summary
            GlanceTheme { FocusWidgetContent(summary) }
        }
    }
}

class FocusWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = FocusWidget()
}

/** Pause / resume straight from the home screen. */
class TogglePauseAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val focusManager = context.focusFlowGraph.focusManager
        if (focusManager.session.value.isPaused) {
            focusManager.resumeFocus()
        } else {
            focusManager.pauseFocus()
        }
    }
}

@Composable
internal fun FocusWidgetContent(summary: FocusSummary) {
    Scaffold(
        titleBar = {
            TitleBar(startIcon = ImageProvider(R.drawable.ic_widget_timer), title = "FocusFlow")
        },
        modifier = GlanceModifier.fillMaxSize().clickable(actionStartActivity<MainActivity>()),
    ) {
        when (summary) {
            FocusSummary.Idle ->
                Column(
                    modifier = GlanceModifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "No active session",
                        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant),
                    )
                }
            is FocusSummary.Active ->
                Column(
                    modifier = GlanceModifier.fillMaxSize().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val phase =
                        when (summary.phase) {
                            FocusPhase.Focusing -> "Focusing"
                            FocusPhase.Break -> "Break"
                            FocusPhase.Idle -> ""
                        }
                    Text(
                        text = phase + if (summary.isPaused) " · paused" else "",
                        style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 12.sp),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = summary.label,
                            style =
                                TextStyle(
                                    fontSize = 32.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = GlanceTheme.colors.onSurface,
                                ),
                            modifier = GlanceModifier.defaultWeight(),
                        )
                        Button(
                            text = if (summary.isPaused) "Resume" else "Pause",
                            onClick = actionRunCallback<TogglePauseAction>(),
                        )
                    }
                    Spacer(GlanceModifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = summary.progress,
                        modifier = GlanceModifier.fillMaxWidth(),
                        color = GlanceTheme.colors.primary,
                        backgroundColor = GlanceTheme.colors.surfaceVariant,
                    )
                    Spacer(GlanceModifier.height(2.dp))
                    Text(
                        text = "${summary.completedPomodoros} done today",
                        style =
                            TextStyle(
                                color = GlanceTheme.colors.onSurfaceVariant,
                                fontSize = 11.sp,
                            ),
                    )
                }
        }
    }
}
