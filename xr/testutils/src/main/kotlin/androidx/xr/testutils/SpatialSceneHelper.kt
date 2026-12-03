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

@file:Suppress("PrimitiveInCollection")
@file:JvmName("SpatialSceneHelper")

package androidx.xr.testutils

import android.app.Activity
import android.app.UiAutomation
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Looper
import androidx.annotation.VisibleForTesting
import androidx.test.platform.app.InstrumentationRegistry
import androidx.xr.testutils.runtime.cpm.captureDefaultSceneWithPolling
import kotlin.math.max
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private val DEFAULT_SCENE_POLL_INTERVAL = 100.milliseconds

/**
 * Captures a point-in-time snapshot of the spatial scene graph from `dumpsys spf_cpm`.
 *
 * When instrumentation argument `xrSceneUseProto` is `"true"`, captures from binary protobuf dumps
 * (`dumpsys spf_cpm --proto` + `--proto --renderer`), retrying transient empty or unparseable reads
 * during polling and throwing [IllegalStateException] if binary output still remains empty or fails
 * to parse. Otherwise uses the text parser over `dumpsys spf_cpm`.
 *
 * For the complete structural and keyword specification of `dumpsys spf_cpm`, see
 * `CPM_DUMPSYS_ARCHITECTURE.md` located in the `xr:testutils` root directory.
 *
 * @param uiAutomation The [UiAutomation] instance used to execute the shell command.
 */
@JvmOverloads
public fun captureSpatialScene(
    uiAutomation: UiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation
): SnapshotXrScene = captureDefaultSceneWithPolling(uiAutomation = uiAutomation)

/**
 * Polls [captureSpatialScene] serially on the instrumentation thread until [select] returns a
 * non-null value of type [T] or [timeout] elapses.
 *
 * For boolean task predicates, use [waitUntilSpatialTask] instead. Note that each iteration calls
 * [captureSpatialScene], which may itself poll internally for up to 3 seconds while waiting for
 * window transition snapshots to clear.
 *
 * @param description Human-readable description of the value being awaited, used in the timeout
 *   error message.
 * @param timeout Maximum duration to poll before throwing an [AssertionError].
 * @param pollInterval Delay between successive scene captures.
 * @param uiAutomation The [UiAutomation] instance used to execute the shell command.
 * @param select Selector that extracts a value from each captured [SnapshotXrScene], returning
 *   `null` while the target state is not yet present.
 * @return The first non-null value returned by [select].
 * @throws IllegalArgumentException if [timeout] or [pollInterval] is negative.
 * @throws IllegalStateException if called from the main thread, or if [select] returns a [Boolean].
 * @throws AssertionError if [select] returns `null` for the entire [timeout].
 */
@JvmOverloads
public fun <T : Any> waitForSpatialScene(
    description: String,
    timeout: Duration = DEFAULT_WAIT_TIMEOUT,
    pollInterval: Duration = DEFAULT_SCENE_POLL_INTERVAL,
    uiAutomation: UiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation,
    select: (SnapshotXrScene) -> T?,
): T =
    waitForSpatialScene(
        description = description,
        timeout = timeout,
        pollInterval = pollInterval,
        sceneProvider = { captureSpatialScene(uiAutomation = uiAutomation) },
        select = select,
    )

@VisibleForTesting
internal fun <T : Any> waitForSpatialScene(
    description: String,
    timeout: Duration = DEFAULT_WAIT_TIMEOUT,
    pollInterval: Duration = DEFAULT_SCENE_POLL_INTERVAL,
    sceneProvider: () -> SnapshotXrScene,
    select: (SnapshotXrScene) -> T?,
): T {
    var lastScene: SnapshotXrScene? = null
    return waitUntilOrNull(timeout = timeout, pollInterval = pollInterval) {
        val scene = sceneProvider()
        lastScene = scene
        val selected = select(scene)
        check(selected !is Boolean) {
            "waitForSpatialScene expects a non-null value selector, not a Boolean; return a matched node or use waitUntilSpatialTask for task conditions."
        }
        selected
    }
        ?: throw AssertionError(
            "Timed out after $timeout waiting for $description, last scene: $lastScene"
        )
}

/**
 * Polls [captureSpatialScene] serially on the instrumentation thread until the target task
 * [SnapshotXrSpace] (for [activity] if provided, or [SnapshotXrScene.activeTask] otherwise) is
 * present and [select] returns a non-null value of type [T], or [timeout] elapses.
 *
 * For boolean predicates, use [waitUntilSpatialTask] instead.
 *
 * @param description Human-readable description of the value being awaited, used in the timeout
 *   error message.
 * @param activity Optional [Activity] whose spatial task should be awaited. When `null`, awaits the
 *   foreground [SnapshotXrScene.activeTask].
 * @param timeout Maximum duration to poll before throwing an [AssertionError].
 * @param pollInterval Delay between successive scene captures.
 * @param uiAutomation The [UiAutomation] instance used to execute the shell command.
 * @param select Selector invoked on the resolved task [SnapshotXrSpace], returning `null` until the
 *   target value is present.
 * @return The first non-null value returned by [select].
 * @throws IllegalArgumentException if [timeout] or [pollInterval] is negative.
 * @throws IllegalStateException if called from the main thread, or if [select] returns a [Boolean].
 * @throws AssertionError if the task is never found or [select] returns `null` for the entire
 *   [timeout].
 */
@JvmOverloads
public fun <T : Any> waitForSpatialTask(
    description: String,
    activity: Activity? = null,
    timeout: Duration = DEFAULT_WAIT_TIMEOUT,
    pollInterval: Duration = DEFAULT_SCENE_POLL_INTERVAL,
    uiAutomation: UiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation,
    select: (SnapshotXrSpace) -> T?,
): T =
    waitForSpatialTask(
        description = description,
        activity = activity,
        timeout = timeout,
        pollInterval = pollInterval,
        sceneProvider = { captureSpatialScene(uiAutomation = uiAutomation) },
        select = select,
    )

@VisibleForTesting
internal fun <T : Any> waitForSpatialTask(
    description: String,
    activity: Activity? = null,
    timeout: Duration = DEFAULT_WAIT_TIMEOUT,
    pollInterval: Duration = DEFAULT_SCENE_POLL_INTERVAL,
    sceneProvider: () -> SnapshotXrScene,
    select: (SnapshotXrSpace) -> T?,
): T {
    var lastScene: SnapshotXrScene? = null
    var lastTask: SnapshotXrSpace? = null
    return waitUntilOrNull(timeout = timeout, pollInterval = pollInterval) {
        val scene = sceneProvider()
        lastScene = scene
        val task = if (activity != null) scene.findTaskByActivity(activity) else scene.activeTask
        lastTask = task
        val selected = task?.let(select)
        check(selected !is Boolean) {
            "waitForSpatialTask expects a non-null value selector; use waitUntilSpatialTask for boolean conditions."
        }
        selected
    }
        ?: throw AssertionError(
            "Timed out after $timeout waiting for $description, " +
                formatTaskTimeoutDiagnostics(activity, lastTask, lastScene)
        )
}

/**
 * Polls [captureSpatialScene] serially on the instrumentation thread until the target task
 * [SnapshotXrSpace] (for [activity] if provided, or [SnapshotXrScene.activeTask] otherwise) is
 * present and [condition] returns `true` for it, or [timeout] elapses.
 *
 * Unlike checking a nullable `findTaskByActivity` expression inside [waitUntil], [condition] is
 * never evaluated while the target task is `null`, preventing absence assertions (`findNode(...) ==
 * null`) from passing vacuously before the task appears.
 *
 * @param description Human-readable description of the condition being awaited, used in the timeout
 *   error message.
 * @param activity Optional [Activity] whose spatial task should be awaited. When `null`, awaits the
 *   foreground [SnapshotXrScene.activeTask].
 * @param timeout Maximum duration to poll before throwing an [AssertionError].
 * @param pollInterval Delay between successive scene captures.
 * @param uiAutomation The [UiAutomation] instance used to execute the shell command.
 * @param condition Predicate evaluated on the resolved task [SnapshotXrSpace].
 * @throws IllegalArgumentException if [timeout] or [pollInterval] is negative.
 * @throws IllegalStateException if called from the main thread.
 * @throws AssertionError if the task is not found or [condition] never returns `true` within
 *   [timeout].
 */
@JvmOverloads
public fun waitUntilSpatialTask(
    description: String,
    activity: Activity? = null,
    timeout: Duration = DEFAULT_WAIT_TIMEOUT,
    pollInterval: Duration = DEFAULT_SCENE_POLL_INTERVAL,
    uiAutomation: UiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation,
    condition: (SnapshotXrSpace) -> Boolean,
) {
    waitUntilSpatialTask(
        description = description,
        activity = activity,
        timeout = timeout,
        pollInterval = pollInterval,
        sceneProvider = { captureSpatialScene(uiAutomation = uiAutomation) },
        condition = condition,
    )
}

@VisibleForTesting
internal fun waitUntilSpatialTask(
    description: String,
    activity: Activity? = null,
    timeout: Duration = DEFAULT_WAIT_TIMEOUT,
    pollInterval: Duration = DEFAULT_SCENE_POLL_INTERVAL,
    sceneProvider: () -> SnapshotXrScene,
    condition: (SnapshotXrSpace) -> Boolean,
) {
    waitForSpatialTask(
        description = description,
        activity = activity,
        timeout = timeout,
        pollInterval = pollInterval,
        sceneProvider = sceneProvider,
    ) { task ->
        if (condition(task)) Unit else null
    }
}

private fun formatTaskTimeoutDiagnostics(
    activity: Activity?,
    lastTask: SnapshotXrSpace?,
    lastScene: SnapshotXrScene?,
): String =
    if (lastTask != null) {
        "last task: $lastTask (isFullSpace=${lastTask.isFullSpace}, nodes=${lastTask.allNodes})"
    } else {
        val target = activity?.let { "task for $it (taskId=${it.taskId})" } ?: "activeTask"
        "$target not found, last scene: $lastScene"
    }

/**
 * Repeatedly captures the spatial scene graph until the target task [SnapshotXrSpace] (for
 * [activity] if provided, or [SnapshotXrScene.activeTask] otherwise) satisfies
 * [SnapshotXrSpace.isSettled].
 *
 * @param activity Optional [Activity] whose spatial task should be awaited. When `null`, awaits the
 *   foreground [SnapshotXrScene.activeTask].
 * @param expectedEmbeddedPanelCount Expected number of visible
 *   [SnapshotXrSpace.embeddedWindowLeashes] with valid surface bounds, or `null` to not constrain
 *   the embedded panel count.
 * @param expectedMainPanelVisible Expected visibility of [SnapshotXrSpace.taskWindowLeash], or
 *   `null` to not constrain the main panel visibility.
 * @param requireFullSpace Whether the task must have an active Full Space transform
 *   ([SnapshotXrSpace.isFullSpace]).
 * @param timeout Maximum duration to poll before throwing an [AssertionError].
 * @param pollInterval Delay between successive scene captures.
 * @param uiAutomation The [UiAutomation] instance used to execute the shell command.
 * @return The settled task root [SnapshotXrSpace].
 * @throws AssertionError if the task does not settle within [timeout].
 */
@JvmOverloads
public fun waitForSettledSpatialTask(
    activity: Activity? = null,
    expectedEmbeddedPanelCount: Int? = null,
    expectedMainPanelVisible: Boolean? = null,
    requireFullSpace: Boolean = true,
    timeout: Duration = DEFAULT_WAIT_TIMEOUT,
    pollInterval: Duration = DEFAULT_SCENE_POLL_INTERVAL,
    uiAutomation: UiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation,
): SnapshotXrSpace {
    val targetDesc = activity?.let { "task for $it" } ?: "active spatial task"
    val panelDesc =
        if (expectedEmbeddedPanelCount != null) {
            " with $expectedEmbeddedPanelCount visible embedded window leashes"
        } else {
            ""
        }
    return waitForSpatialTask(
        description = "settled $targetDesc$panelDesc",
        activity = activity,
        timeout = timeout,
        pollInterval = pollInterval,
        uiAutomation = uiAutomation,
    ) { task ->
        task.takeIf {
            it.isSettled(
                expectedEmbeddedPanelCount = expectedEmbeddedPanelCount,
                expectedMainPanelVisible = expectedMainPanelVisible,
                requireFullSpace = requireFullSpace,
            )
        }
    }
}

/**
 * Captures the 3D XR compositor output via [UiAutomation.takeScreenshot], waits for consecutive
 * compositor frames to stabilize, converts hardware-backed bitmaps to [Bitmap.Config.ARGB_8888],
 * optionally crops to [cropBounds] (or automatically crops out the empty background when [autoCrop]
 * is true and [cropBounds] is null), and returns the resulting [Bitmap] for assertion with
 * `androidx.test.screenshot.assertAgainstGolden`.
 *
 * The caller owns the returned [Bitmap] and is responsible for calling [Bitmap.recycle] when
 * finished (or letting higher-level test scopes manage its lifecycle).
 *
 * Standard Android 2D `View.drawToBitmap()` or `SemanticsNodeInteraction.captureToImage()` only
 * captures flat 2D window surfaces and does not include 3D `GltfModelEntity`, `SurfaceEntity`,
 * `SpatialEnvironment` skyboxes, or 3D spatial relationships rendered by SpaceFlinger/Impress. Use
 * this helper after [waitForSettledSpatialTask] or [waitForSpatialTask] for the scene graph to
 * settle.
 *
 * @param cropBounds Optional [Rect] in screen pixel coordinates to crop the compositor screenshot.
 *   If null and [autoCrop] is true, the screenshot is automatically cropped to the rendered
 *   foreground content via [cropForeground].
 * @param padding Extra padding in pixels to preserve around the cropped foreground bounds when
 *   [cropBounds] is null and [autoCrop] is true.
 * @param autoCrop When true and [cropBounds] is null, automatically crops out the background. Set
 *   to false to retrieve the full uncropped compositor frame.
 * @param timeout Maximum duration to wait for consecutive frames to stabilize. If frames have not
 *   stabilized by then, the latest frame is returned and a warning is logged.
 * @param pollInterval Delay between successive compositor captures.
 * @param uiAutomation The [UiAutomation] instance used to capture the compositor frame.
 * @return A software-backed [Bitmap.Config.ARGB_8888] [Bitmap] owned by the caller.
 * @throws IllegalArgumentException if [cropBounds] does not overlap the screenshot.
 * @throws AssertionError if no screenshot could be captured within [timeout].
 */
@JvmOverloads
public fun captureSceneToBitmap(
    cropBounds: Rect? = null,
    padding: Int = 0,
    autoCrop: Boolean = true,
    timeout: Duration = 5.seconds,
    pollInterval: Duration = 100.milliseconds,
    uiAutomation: UiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation,
): Bitmap {
    if (Looper.myLooper() != Looper.getMainLooper()) {
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }
    captureDefaultSceneWithPolling(
        uiAutomation = uiAutomation,
        maxWaitMs = max(MIN_SCREENSHOT_SCENE_SETTLE_WAIT_MS, timeout.inWholeMilliseconds),
    )
    val settledBitmap = waitForSettledSoftwareScreenshot(uiAutomation, timeout, pollInterval)
    if (cropBounds != null) {
        val cropped =
            try {
                crop(settledBitmap, cropBounds)
            } catch (t: Throwable) {
                settledBitmap.recycle()
                throw t
            }
        // createBitmap returns the source itself when the crop covers the whole bitmap.
        if (cropped !== settledBitmap) {
            settledBitmap.recycle()
        }
        return cropped
    }
    if (autoCrop) {
        val cropped =
            try {
                cropForeground(settledBitmap, padding = padding)
            } catch (t: Throwable) {
                settledBitmap.recycle()
                throw t
            }
        if (cropped !== settledBitmap) {
            settledBitmap.recycle()
        }
        return cropped
    }
    return settledBitmap
}

/**
 * Captures the 3D XR compositor output and automatically crops the screenshot to the rendered
 * content of [node], accounting for its position relative to the user's head pose.
 *
 * Delegates to [SnapshotXrSpace.captureToBitmap].
 *
 * @param node Target [SnapshotXrSpace] (such as [SnapshotXrSpace.spatialTransform],
 *   [SnapshotXrSpace.activitySpaceRoot], or an individual window leash/panel node) whose rendered
 *   content should be cropped.
 * @param padding Extra padding in pixels to preserve around the cropped content bounds.
 * @param timeout Maximum duration to wait for consecutive frames to stabilize. If frames have not
 *   stabilized by then, the latest frame is returned and a warning is logged.
 * @param pollInterval Delay between successive compositor captures.
 * @param uiAutomation The [UiAutomation] instance used to capture the compositor frame.
 * @return A cropped software-backed [Bitmap.Config.ARGB_8888] [Bitmap] owned by the caller.
 * @throws AssertionError if no screenshot could be captured within [timeout].
 */
@JvmOverloads
public fun captureSceneToBitmap(
    node: SnapshotXrSpace,
    padding: Int = 0,
    timeout: Duration = 5.seconds,
    pollInterval: Duration = 100.milliseconds,
    uiAutomation: UiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation,
): Bitmap =
    node.captureToBitmap(
        padding = padding,
        timeout = timeout,
        pollInterval = pollInterval,
        uiAutomation = uiAutomation,
    )

/**
 * Captures the spatial scene and 3D XR compositor output, resolves the target [SnapshotXrSpace] via
 * [nodeSelector], and automatically crops the screenshot to the rendered content of the selected
 * node.
 *
 * @param nodeSelector Selector invoked on the settled [SnapshotXrScene] to identify the target
 *   [SnapshotXrSpace] to crop.
 * @param padding Extra padding in pixels to preserve around the cropped content bounds.
 * @param timeout Maximum duration to wait for consecutive frames to stabilize.
 * @param pollInterval Delay between successive compositor captures.
 * @param uiAutomation The [UiAutomation] instance used to capture the compositor frame.
 * @return A cropped software-backed [Bitmap.Config.ARGB_8888] [Bitmap] owned by the caller.
 * @throws IllegalArgumentException if [nodeSelector] returns `null` for the captured scene.
 * @throws AssertionError if no screenshot could be captured within [timeout].
 */
@JvmOverloads
public fun captureSceneToBitmap(
    nodeSelector: (SnapshotXrScene) -> SnapshotXrSpace?,
    padding: Int = 0,
    timeout: Duration = 5.seconds,
    pollInterval: Duration = 100.milliseconds,
    uiAutomation: UiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation,
): Bitmap {
    if (Looper.myLooper() != Looper.getMainLooper()) {
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }
    val scene =
        captureDefaultSceneWithPolling(
            uiAutomation = uiAutomation,
            maxWaitMs = max(MIN_SCREENSHOT_SCENE_SETTLE_WAIT_MS, timeout.inWholeMilliseconds),
        )
    val targetNode =
        requireNotNull(nodeSelector(scene)) {
            "nodeSelector returned null for captured SnapshotXrScene (tasks=${scene.tasks})"
        }
    return targetNode.captureToBitmapInternal(
        padding = padding,
        timeout = timeout,
        pollInterval = pollInterval,
        uiAutomation = uiAutomation,
        pollScene = false,
    )
}
