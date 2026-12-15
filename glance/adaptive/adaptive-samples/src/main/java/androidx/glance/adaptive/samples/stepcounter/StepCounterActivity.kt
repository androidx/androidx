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

package androidx.glance.adaptive.samples.stepcounter

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.glance.adaptive.appwidget.GlanceAdaptiveWidgetManager
import androidx.glance.adaptive.appwidget.requestPin
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.glance.adaptive.samples.AdaptiveSamplesTheme
import androidx.glance.adaptive.samples.ContentMaxWidth
import androidx.glance.adaptive.samples.R
import androidx.glance.adaptive.samples.ScreenHeader
import androidx.health.connect.client.PermissionController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val TAG = "StepCounterActivity"

/** Minimal screen to grant Health Connect permissions, refresh step data, and pin the widget. */
class StepCounterActivity : ComponentActivity() {
    private var requestTrigger by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.enableEdgeToEdge(window)
        if (
            savedInstanceState == null &&
                intent.getBooleanExtra(EXTRA_AUTO_REQUEST_PERMISSION, false)
        ) {
            requestTrigger = 1
        }
        setContent {
            AdaptiveSamplesTheme {
                StepCounterScreen(requestTrigger = requestTrigger, onBack = { finish() })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_AUTO_REQUEST_PERMISSION, false)) {
            requestTrigger++
        }
    }

    internal companion object {
        const val EXTRA_AUTO_REQUEST_PERMISSION =
            "androidx.glance.adaptive.samples.stepcounter.AUTO_REQUEST_PERMISSION"
    }
}

@Composable
private fun StepCounterScreen(requestTrigger: Int, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var missingPermissions by remember { mutableStateOf<Set<String>>(emptySet()) }
    var template by remember { mutableStateOf<GlanceAdaptiveTemplate?>(null) }

    suspend fun refresh(): Set<String> {
        val missing = StepCounterData.missingPermissions(context)
        val loadedTemplate = StepCounterData.loadTemplate(context)
        missingPermissions = missing
        template = loadedTemplate
        try {
            GlanceAdaptiveWidgetManager(context)
                .pushUpdate(
                    widgetName = StepCounterWidgetReceiver.WIDGET_NAME,
                    currentData = loadedTemplate,
                )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to update Step Counter widget", e)
        }
        return missing
    }

    val requestPermissions =
        rememberLauncherForActivityResult(
            PermissionController.createRequestPermissionResultContract()
        ) {
            scope.launch { refresh() }
        }

    LaunchedEffect(requestTrigger) {
        val missing = refresh()
        if (requestTrigger > 0 && missing.isNotEmpty()) {
            requestPermissions.launch(missing)
        }
    }

    Box(
        modifier =
            Modifier.fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier.widthIn(max = ContentMaxWidth).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ScreenHeader(
                title = stringResource(R.string.track_health_connect_use_case_title),
                onBack = onBack,
            )

            Text(
                text = stringResource(R.string.track_health_connect_use_case_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (missingPermissions.isNotEmpty()) {
                Button(
                    onClick = { requestPermissions.launch(missingPermissions) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Grant Health Connect Access")
                }
            }

            OutlinedButton(
                onClick = { scope.launch { refresh() } },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Refresh Widget")
            }

            Button(
                onClick = {
                    scope.launch {
                        val pinned =
                            try {
                                GlanceAdaptiveWidgetManager(context)
                                    .requestPin(
                                        widgetName = StepCounterWidgetReceiver.WIDGET_NAME,
                                        initialData = template,
                                    )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w(TAG, "Failed to pin Step Counter widget", e)
                                false
                            }
                        if (!pinned) {
                            Toast.makeText(context, "Couldn't pin widget", Toast.LENGTH_SHORT)
                                .show()
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Pin Step Counter Widget")
            }
        }
    }
}
