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

package androidx.xr.testutils

import android.app.Activity
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.microseconds
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
class SpatialScenePollingTest {

    @Test
    fun waitForSpatialScene_returnsSelectedValueAcrossMultiplePolls() {
        val attempts = AtomicInteger(0)
        val result =
            waitForSpatialScene(
                description = "named node",
                timeout = 1.seconds,
                pollInterval = 200.microseconds,
                sceneProvider = {
                    val attempt = attempts.incrementAndGet()
                    val node =
                        if (attempt >= 3) {
                            SnapshotXrSpace(name = "TargetPanel", id = attempt, depth = 0)
                        } else {
                            SnapshotXrSpace(name = "Loading", id = attempt, depth = 0)
                        }
                    SnapshotXrScene(listOf(node))
                },
            ) { scene ->
                scene.rootNodes.firstOrNull()?.takeIf { it.name == "TargetPanel" }
            }

        assertEquals(3, attempts.get())
        assertEquals("TargetPanel", result.name)
    }

    @Test
    fun waitForSpatialScene_whenSelectReturnsBoolean_throwsIllegalStateException() {
        val error =
            assertFailsWith<IllegalStateException> {
                waitForSpatialScene<Any>(
                    description = "accidental boolean",
                    timeout = 50.milliseconds,
                    pollInterval = 1.milliseconds,
                    sceneProvider = { SnapshotXrScene(emptyList()) },
                ) { scene ->
                    scene.rootNodes.isEmpty()
                }
            }

        assertTrue(error.message.orEmpty().contains("not a Boolean"))
    }

    @Test
    fun waitUntilSpatialTask_doesNotVacuouslyPassWhileActiveTaskMissing() {
        val attempts = AtomicInteger(0)
        val evaluatedAttempts = mutableListOf<Int>()

        waitUntilSpatialTask(
            description = "transient child removed after task appears",
            timeout = 1.seconds,
            pollInterval = 200.microseconds,
            sceneProvider = {
                val n = attempts.incrementAndGet()
                when {
                    // Attempt 1: task doesn't exist yet — must NOT call condition() and pass!
                    n == 1 -> SnapshotXrScene(emptyList())
                    // Attempt 2: task exists (with active window leash) and still has transient
                    // node.
                    n == 2 -> {
                        val task = activeTaskRoot(taskId = 1, id = 1)
                        task.addChild(SnapshotXrSpace(name = "TransientNode", id = 2, depth = 1))
                        SnapshotXrScene(listOf(task))
                    }
                    // Attempt 3: task exists and transient node is gone.
                    else -> SnapshotXrScene(listOf(activeTaskRoot(taskId = 1, id = 1)))
                }
            },
        ) { task ->
            evaluatedAttempts += attempts.get()
            task.findNodeByName("TransientNode") == null
        }

        assertEquals(listOf(2, 3), evaluatedAttempts)
        assertEquals(3, attempts.get())
    }

    @Test
    fun waitForSpatialTask_withDefaultActivity_returnsSelectedValueFromActiveTask() {
        val attempts = AtomicInteger(0)

        val selected =
            waitForSpatialTask(
                description = "ready panel in active task",
                timeout = 1.seconds,
                pollInterval = 200.microseconds,
                sceneProvider = {
                    val n = attempts.incrementAndGet()
                    if (n == 1) {
                        SnapshotXrScene(emptyList())
                    } else {
                        val task = activeTaskRoot(taskId = 5, id = 1)
                        if (n >= 3) {
                            task.addChild(SnapshotXrSpace(name = "ReadyPanel", id = 4, depth = 1))
                        }
                        SnapshotXrScene(listOf(task))
                    }
                },
            ) { task ->
                task.findNodeByName("ReadyPanel")
            }

        assertEquals(3, attempts.get())
        assertEquals("ReadyPanel", selected.name)
    }

    @Test
    fun waitForSpatialTask_withSpecificActivity_selectsMatchingActivityTask() {
        var createdActivity: Activity? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            createdActivity = Robolectric.buildActivity(Activity::class.java).create().get()
        }
        val activity = requireNotNull(createdActivity)
        val otherTask =
            activeTaskRoot(taskId = activity.taskId + 100, id = 10).apply {
                addChild(SnapshotXrSpace(name = "OtherPanel", id = 11, depth = 1))
            }
        val targetTask =
            activeTaskRoot(taskId = activity.taskId, id = 20).apply {
                addChild(SnapshotXrSpace(name = "TargetActivityPanel", id = 21, depth = 1))
            }

        val selected =
            waitForSpatialTask(
                description = "activity-specific panel",
                activity = activity,
                timeout = 1.seconds,
                pollInterval = 200.microseconds,
                sceneProvider = { SnapshotXrScene(listOf(otherTask, targetTask)) },
            ) { task ->
                task.findNodeByName("TargetActivityPanel")
            }

        assertEquals("TargetActivityPanel", selected.name)
        assertEquals(21, selected.id)
    }

    @Test
    fun waitForSpatialTask_whenSelectReturnsBoolean_throwsIllegalStateException() {
        val task = activeTaskRoot(taskId = 1, id = 1)

        val error =
            assertFailsWith<IllegalStateException> {
                waitForSpatialTask<Any>(
                    description = "accidental boolean",
                    timeout = 50.milliseconds,
                    pollInterval = 1.milliseconds,
                    sceneProvider = { SnapshotXrScene(listOf(task)) },
                ) { space ->
                    space.children.isNotEmpty()
                }
            }

        assertTrue(error.message.orEmpty().contains("use waitUntilSpatialTask"))
    }

    @Test
    fun waitForSpatialTask_timeoutWhenTaskMissing_includesLastScene() {
        val error =
            assertFailsWith<AssertionError> {
                waitForSpatialTask<SnapshotXrSpace>(
                    description = "missing panel",
                    timeout = 5.milliseconds,
                    pollInterval = 500.microseconds,
                    sceneProvider = { SnapshotXrScene(emptyList()) },
                ) { task ->
                    task.findNodeByName("Missing")
                }
            }

        assertTrue(error.message.orEmpty().contains("missing panel"))
        assertTrue(error.message.orEmpty().contains("activeTask not found"))
        assertTrue(error.message.orEmpty().contains("last scene:"))
    }

    @Test
    fun waitForSpatialTask_withSpecificActivity_timeoutWhenTaskMissing_includesActivityAndTaskId() {
        var createdActivity: Activity? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            createdActivity = Robolectric.buildActivity(Activity::class.java).create().get()
        }
        val activity = requireNotNull(createdActivity)

        val error =
            assertFailsWith<AssertionError> {
                waitForSpatialTask<SnapshotXrSpace>(
                    description = "missing activity panel",
                    activity = activity,
                    timeout = 5.milliseconds,
                    pollInterval = 500.microseconds,
                    sceneProvider = { SnapshotXrScene(emptyList()) },
                ) { task ->
                    task.findNodeByName("Missing")
                }
            }

        assertTrue(error.message.orEmpty().contains("missing activity panel"))
        assertTrue(
            error.message
                .orEmpty()
                .contains("task for $activity (taskId=${activity.taskId}) not found")
        )
        assertTrue(error.message.orEmpty().contains("last scene:"))
    }

    @Test
    fun waitForSpatialTask_timeoutWhenTaskPresent_includesTaskDiagnostics() {
        val task =
            activeTaskRoot(taskId = 7, id = 1).apply {
                addChild(SnapshotXrSpace(name = "PresentChild", id = 4, depth = 1))
            }

        val error =
            assertFailsWith<AssertionError> {
                waitForSpatialTask<SnapshotXrSpace>(
                    description = "missing child node",
                    timeout = 5.milliseconds,
                    pollInterval = 500.microseconds,
                    sceneProvider = { SnapshotXrScene(listOf(task)) },
                ) { currentTask ->
                    currentTask.findNodeByName("Missing")
                }
            }

        assertTrue(error.message.orEmpty().contains("missing child node"))
        assertTrue(error.message.orEmpty().contains("last task:"))
        assertTrue(error.message.orEmpty().contains("isFullSpace="))
        assertTrue(error.message.orEmpty().contains("PresentChild"))
    }

    private fun activeTaskRoot(taskId: Int, id: Int): SnapshotXrSpace =
        SnapshotXrSpace(name = "space-root-task-$taskId", id = id, isVisible = true).apply {
            addChild(
                SnapshotXrSpace(
                    name = "main-panel",
                    id = id * 100 + 3,
                    depth = 1,
                    isEmbeddedWindowLeash = true,
                    isVisible = true,
                )
            )
        }
}
