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

package androidx.xr.scenecore.integration.tests

import android.view.Choreographer
import androidx.xr.arcore.ArDevice
import androidx.xr.arcore.TrackingState
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.Space
import androidx.xr.scenecore.scene
import androidx.xr.testutils.XrSessionRule
import androidx.xr.testutils.waitUntil
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds

/** Pose of a head-locked panel relative to its source, as in the testapp by default. */
internal val HEAD_LOCKED_OFFSET = Pose(Vector3(0f, 0f, -1f))

/** Head poses of the Headlocked UI CUJ: start, turned 45° right, 45° left, and around. */
internal val CUJ_HEAD_POSES =
    listOf(0f, -45f, 45f, 180f).map { Pose(rotation = Quaternion.fromAxisAngle(Vector3.Up, it)) }

/**
 * The head moved, turned, tilted, and rolled at once, beyond the CUJ. Unlike turns about one axis,
 * this also catches rotations composed in the wrong order.
 */
internal val COMBINED_HEAD_POSE =
    Pose(Vector3(0.2f, 0.1f, -0.3f), Quaternion.fromEulerAngles(pitch = 20f, yaw = 30f, roll = 10f))

private const val POSITION_TOLERANCE_METERS = 0.01f
private const val ROTATION_TOLERANCE_DEGREES = 1f
private const val MIN_EYE_OFFSET_METERS = 0.01f
private val TRACKING_TIMEOUT = 10.seconds

/** Requests Full Space Mode with spatial device tracking, and waits until the head is tracked. */
internal fun XrSessionRule<*, *>.setUpHeadTracking() {
    onMainThread { configureSpatialDeviceTracking(session) }
    requestFullSpace()
    val arDevice = ArDevice.getInstance(session)
    waitUntil("ArDevice to track the head", TRACKING_TIMEOUT) {
        arDevice.state.value.trackingState == TrackingState.TRACKING
    }
}

/** Whether an eye pose is offset from the head, which it is once the eye is tracked. */
internal fun hasEyeOffset(eyePose: Pose): Boolean =
    abs(eyePose.translation.x) > MIN_EYE_OFFSET_METERS

/** Returns the pose from [sourcePose] once it [isReady] and two consecutive reads agree. */
internal fun awaitSourcePose(isReady: (Pose) -> Boolean, sourcePose: () -> Pose): Pose {
    var previous: Pose? = null
    var settled: Pose? = null
    waitUntil("head-locking source pose to settle") {
        val pose = sourcePose()
        val isSettled = previous?.let { isNear(pose, it) } == true && isReady(pose)
        previous = pose
        if (isSettled) settled = pose
        isSettled
    }
    return checkNotNull(settled)
}

/**
 * Like the testapp, places [panel] at [offset] from the perception space pose that [sourcePose]
 * returns, on every frame while [block] runs.
 */
internal fun XrSessionRule<*, *>.withHeadLockedUpdates(
    panel: PanelEntity,
    sourcePose: () -> Pose,
    offset: Pose = HEAD_LOCKED_OFFSET,
    block: () -> Unit,
) {
    val scene = session.scene
    val frameCallback =
        object : Choreographer.FrameCallback {
            @Volatile var isActive = true

            override fun doFrame(frameTimeNanos: Long) {
                if (isActive) {
                    panel.setPose(
                        scene.perceptionSpace
                            .getScenePoseFromPerceptionPose(sourcePose())
                            .transformPoseTo(offset, scene.activitySpace)
                    )
                    Choreographer.getInstance().postFrameCallback(this)
                }
            }
        }
    onMainThread { Choreographer.getInstance().postFrameCallback(frameCallback) }
    try {
        block()
    } finally {
        // Stops the updates even if removing the callback is interrupted, as on a test timeout.
        frameCallback.isActive = false
        onMainThread { Choreographer.getInstance().removeFrameCallback(frameCallback) }
    }
}

/**
 * Waits until [panel] is at [offset] from its source after the head moved to [headPose]. The source
 * moves with the head from [sourceAtStart], its pose before the head moved.
 */
internal fun XrSessionRule<*, *>.awaitHeadLockedPanel(
    panel: PanelEntity,
    sourceAtStart: Pose,
    headPose: Pose,
    offset: Pose = HEAD_LOCKED_OFFSET,
) {
    val scene = session.scene
    val expected = headPose.compose(sourceAtStart).compose(offset)
    var actual: Pose? = null
    try {
        waitUntil("head-locked panel to follow the head") {
            val pose =
                scene.activitySpace.transformPoseTo(
                    panel.getPose(Space.ACTIVITY),
                    scene.perceptionSpace,
                )
            actual = pose
            isNear(pose, expected)
        }
    } catch (e: AssertionError) {
        throw AssertionError("${e.message} Expected $expected, was $actual.", e)
    }
}

private fun isNear(actual: Pose, expected: Pose): Boolean =
    Vector3.distance(actual.translation, expected.translation) <= POSITION_TOLERANCE_METERS &&
        Quaternion.angle(actual.rotation, expected.rotation) <= ROTATION_TOLERANCE_DEGREES
