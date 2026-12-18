/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.xr.arcore.projected.testapp

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDropUp
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.xr.arcore.projected.testapp.tracking.TrackingHostActivity
import androidx.xr.arcore.projected.testapp.tracking.TrackingProjectedActivity
import androidx.xr.projected.ProjectedContext
import androidx.xr.projected.experimental.ExperimentalProjectedApi
import androidx.xr.runtime.ExperimentalXrFlagsApi
import androidx.xr.runtime.XrFlags
import kotlin.system.exitProcess

/**
 * Main entry point for launching projected and geospatial test activities.
 *
 * This activity accepts optional intent extras:
 * - Handled directly by `MainActivity`:
 *     - "vitreous" (boolean): Toggles the Vitreous OpenXR feature flags via [XrFlags].
 * - Forwarded to target test activities:
 *     - "debug.jxr.geo.bg_thread" (boolean): Controls whether session creation and updates run on a
 *       background thread.
 *     - "debug.jxr.geo.delay_ms" (int): Delay in milliseconds before attempting to create the
 *       session.
 */
@OptIn(ExperimentalProjectedApi::class)
class MainActivity : ComponentActivity() {
    private val activeProjectedActivities = mutableListOf<Activity>()
    private var useVitreous by mutableStateOf(false)

    private val lifecycleCallbacks =
        object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (
                    activity != this@MainActivity &&
                        activity !is TrackingProjectedActivity &&
                        activity !is TrackingHostActivity
                ) {
                    activeProjectedActivities.add(activity)
                }
            }

            override fun onActivityDestroyed(activity: Activity) {
                if (activity != this@MainActivity) {
                    activeProjectedActivities.remove(activity)
                }
            }

            override fun onActivityStarted(activity: Activity) {}

            override fun onActivityResumed(activity: Activity) {}

            override fun onActivityPaused(activity: Activity) {}

            override fun onActivityStopped(activity: Activity) {}

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        }

    @OptIn(ExperimentalXrFlagsApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!initVitreousFlags(savedInstanceState)) return
        useVitreous = XrFlags.isForceOpenXrEnabled

        application.registerActivityLifecycleCallbacks(lifecycleCallbacks)

        setContent {
            MaterialTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Column(
                            modifier =
                                Modifier.fillMaxWidth(0.8f).verticalScroll(rememberScrollState())
                        ) {
                            VitreousToggleRow(
                                checked = useVitreous,
                                onCheckedChange = ::onVitreousToggled,
                            )
                            HorizontalDivider(color = Color.Gray)
                            TestActivityRow(
                                "(New!) Tracking Test",
                                TrackingHostActivity::class.java,
                                isProjected = false,
                                this@MainActivity,
                            )
                            TestActivityRow(
                                "(Deprecated) Inertial Tracking test",
                                InertialTrackingActivity::class.java,
                                isProjected = true,
                                this@MainActivity,
                            )
                            TestActivityRow(
                                "(Deprecated) Geospatial/Tracking Test",
                                GeospatialProjectedActivity::class.java,
                                isProjected = true,
                                this@MainActivity,
                            )
                            TestActivityRow(
                                "(Deprecated) Geospatial/Tracking Remote",
                                GeospatialRemoteSensorActivity::class.java,
                                isProjected = false,
                                this@MainActivity,
                            )
                            TestActivityRow(
                                "(Deprecated) Low Power Geospatial Test",
                                LowPowerGeospatialActivity::class.java,
                                isProjected = true,
                                this@MainActivity,
                            )
                            TestActivityRow(
                                "(Deprecated) Low Power Geospatial Remote",
                                LowPowerRemoteSensorGeospatialActivity::class.java,
                                isProjected = false,
                                this@MainActivity,
                            )
                            OtherTestsSection(this@MainActivity)
                        }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        activeProjectedActivities.forEach { activity ->
            if (ProjectedContext.isProjectedDeviceContext(activity)) {
                activity.moveTaskToBack(true)
            }
        }
    }

    @OptIn(ExperimentalXrFlagsApi::class)
    override fun onResume() {
        super.onResume()
        useVitreous = XrFlags.isForceOpenXrEnabled
    }

    override fun onDestroy() {
        super.onDestroy()
        application.unregisterActivityLifecycleCallbacks(lifecycleCallbacks)
        activeProjectedActivities.forEach { it.finish() }
        activeProjectedActivities.clear()
    }

    @Composable
    private fun TestActivityRow(
        name: String,
        activityClass: Class<*>,
        isProjected: Boolean,
        context: Context,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                name,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                fontSize = 18.sp,
            )
            Button(
                onClick = {
                    activeProjectedActivities.toList().forEach { it.finish() }
                    val intent = createIntentWithExtras(context, activityClass)
                    if (isProjected) {
                        launchProjectedActivity(intent, context)
                    } else {
                        hasLaunchedTestActivity = true
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        startActivity(intent)
                    }
                }
            ) {
                Text("Run", fontSize = 18.sp)
            }
        }
        HorizontalDivider(color = Color.Gray)
    }

    private fun createIntentWithExtras(context: Context, targetClass: Class<*>): Intent {
        return Intent(context, targetClass).apply {
            this@MainActivity.intent.extras?.let { putExtras(it) }
        }
    }

    private fun launchProjectedActivity(intent: Intent, context: Context) {
        val projectedContext =
            try {
                ProjectedContext.createProjectedDeviceContext(context)
            } catch (e: IllegalStateException) {
                Log.w("JetpackXR", "Error creating projected device", e)
                return
            }
        hasLaunchedTestActivity = true
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        startActivity(
            intent,
            ProjectedContext.createProjectedActivityOptions(projectedContext).toBundle(),
        )
    }

    @Composable
    private fun GeospatialActivityRow(name: String, mode: String, context: Context) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                name,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                fontSize = 18.sp,
            )
            Button(
                onClick = {
                    activeProjectedActivities.toList().forEach { it.finish() }
                    val targetClass = ConfigProjectedGeospatialActivity::class.java
                    val intent = createIntentWithExtras(context, targetClass)
                    intent.putExtra("GEOSPATIAL_MODE", mode)
                    intent.addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                    )

                    val projectedContext =
                        try {
                            ProjectedContext.createProjectedDeviceContext(context)
                        } catch (e: IllegalStateException) {
                            return@Button
                        }

                    hasLaunchedTestActivity = true
                    startActivity(
                        intent,
                        ProjectedContext.createProjectedActivityOptions(projectedContext)
                            .toBundle(),
                    )
                }
            ) {
                Text("Run", fontSize = 18.sp)
            }
        }
        HorizontalDivider(color = Color.Gray)
    }

    @Composable
    private fun OtherTestsSection(context: Context) {
        var isExpanded by remember { mutableStateOf(false) }

        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .clickable { isExpanded = !isExpanded }
                    .padding(vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Other Tests",
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                fontSize = 18.sp,
            )
            Icon(
                imageVector =
                    if (isExpanded) Icons.Default.ArrowDropUp else Icons.Default.ArrowDropDown,
                contentDescription =
                    if (isExpanded) "Collapse Other Tests" else "Expand Other Tests",
            )
        }
        HorizontalDivider(color = Color.Gray)

        if (isExpanded) {
            TestActivityRow(
                "Threading Stress Test",
                ThreadingStressTestActivity::class.java,
                isProjected = true,
                context,
            )
            TestActivityRow(
                "Threading Stress Remote",
                ThreadingRemoteSensorStressTestActivity::class.java,
                isProjected = false,
                context,
            )
            GeospatialActivityRow(
                "Config Projected: INERTIAL",
                "INERTIAL",
                context,
            )
            GeospatialActivityRow(
                "Config Projected: SPATIAL",
                "SPATIAL",
                context,
            )
        }
    }

    @Composable
    private fun VitreousToggleRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .toggleable(
                        value = checked,
                        onValueChange = onCheckedChange,
                        role = Role.Checkbox,
                    )
                    .padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Vitreous (no Activity Binding)",
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                fontSize = 18.sp,
            )
            Checkbox(checked = checked, onCheckedChange = null)
        }
    }

    @OptIn(ExperimentalXrFlagsApi::class)
    private fun initVitreousFlags(savedInstanceState: Bundle?): Boolean {
        if (savedInstanceState != null && flagsInitialized) return true

        val hasVitreousExtra = intent?.hasExtra(EXTRA_VITREOUS) == true
        val requestedVitreous = intent?.getBooleanExtra(EXTRA_VITREOUS, false) ?: false

        if (!hasLaunchedTestActivity) {
            try {
                applyVitreousFlags(requestedVitreous)
                return true
            } catch (_: IllegalStateException) {
                // Flags were already frozen by an externally launched test activity.
            }
        }

        if (hasVitreousExtra && requestedVitreous != XrFlags.isForceOpenXrEnabled) {
            restartWithVitreous(requestedVitreous)
            return false
        }
        return true
    }

    @OptIn(ExperimentalXrFlagsApi::class)
    private fun onVitreousToggled(enabled: Boolean) {
        if (hasLaunchedTestActivity) {
            restartWithVitreous(enabled)
            return
        }
        try {
            applyVitreousFlags(enabled)
        } catch (_: IllegalStateException) {
            restartWithVitreous(enabled)
            return
        }
        useVitreous = XrFlags.isForceOpenXrEnabled
    }

    private fun restartWithVitreous(enabled: Boolean) {
        // Process-singleton flags (such as isLegacyOpenXrEnabled) are read once per OpenXR
        // instance, so restart into a fresh process after a test has run.
        activeProjectedActivities.toList().forEach { it.finish() }
        getSystemService(ActivityManager::class.java)?.appTasks?.forEach { appTask ->
            try {
                val appTaskId = appTask.taskInfo?.taskId
                if (appTaskId != null && appTaskId != taskId) {
                    appTask.finishAndRemoveTask()
                }
            } catch (_: IllegalArgumentException) {
                // Task was already removed concurrently.
            }
        }
        val restartIntent =
            Intent.makeRestartActivityTask(componentName).apply {
                this@MainActivity.intent?.extras?.let { putExtras(it) }
                putExtra(EXTRA_VITREOUS, enabled)
            }
        startActivity(restartIntent)
        finishAffinity()
        exitProcess(0)
    }

    @OptIn(ExperimentalXrFlagsApi::class)
    private fun applyVitreousFlags(enabled: Boolean) {
        // Intentionally does not set the full set of Vitreous flags: isActivityBindingEnabled is
        // left false so the remote/non-projected test rows (which pass a non-Activity
        // ProjectedContext to Session.create) can still launch first in Vitreous mode.
        // See b/571521407 for removing the isActivityBindingEnabled workaround.
        XrFlags.isForceOpenXrEnabled = enabled
        XrFlags.isLegacyOpenXrEnabled = !enabled
        XrFlags.isSpatialEntitiesEnabled = enabled
        flagsInitialized = true
        Log.i(
            TAG,
            "Applied Vitreous flags enabled=$enabled " +
                "(forceOpenXr=${XrFlags.isForceOpenXrEnabled}, " +
                "legacyOpenXr=${XrFlags.isLegacyOpenXrEnabled}, " +
                "spatialEntities=${XrFlags.isSpatialEntitiesEnabled}).",
        )
    }

    companion object {
        private var flagsInitialized = false
        private var hasLaunchedTestActivity = false
        private const val TAG = "ProjectedTestApp"
        private const val EXTRA_VITREOUS = "vitreous"
    }
}
