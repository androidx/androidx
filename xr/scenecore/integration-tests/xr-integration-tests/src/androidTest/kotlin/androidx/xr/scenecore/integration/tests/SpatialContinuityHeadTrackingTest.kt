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

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.rule.GrantPermissionRule
import androidx.xr.arcore.ArDevice
import androidx.xr.arcore.TrackingState
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Scene
import androidx.xr.scenecore.Space
import androidx.xr.scenecore.scene
import androidx.xr.testutils.FakeHeadTrackingRule
import androidx.xr.testutils.XrDeviceTest
import androidx.xr.testutils.createXrSessionRule
import androidx.xr.testutils.filterSupportedPermissions
import androidx.xr.testutils.waitForSettledSpatialTask
import androidx.xr.testutils.waitUntil
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlin.time.Duration.Companion.seconds
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith

/**
 * End-to-end integration tests verifying [Scene.keyEntity] spatial continuity, `null` fallback, and
 * out-of-frustum fallback under simulated 6DoF head rotation via [FakeHeadTrackingRule].
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
@XrDeviceTest
class SpatialContinuityHeadTrackingTest {

    @get:Rule(order = 0) val headTrackingRule = FakeHeadTrackingRule()

    @get:Rule(order = 1)
    val permissionRule: GrantPermissionRule =
        GrantPermissionRule.grant(*filterSupportedPermissions(HEAD_TRACKING_PERMISSION))

    @get:Rule(order = 2) val sessionRule = createXrSessionRule()

    @get:Rule(order = 3) val timeout: Timeout = Timeout.seconds(60)

    @Test
    fun defaultMainPanelKeyEntity_headYawWithinFrustum_preservesKeyEntityContinuityOverHeadGazeAndResetsFullSpace() {
        configureSpatialDeviceTracking(sessionRule.session)
        val arDevice = ArDevice.getInstance(sessionRule.session)
        awaitArDeviceTracking(arDevice)

        val baselineHsmNode = waitForHomeSpaceTaskNode(sessionRule.activity)
        sessionRule.requestFullSpace()
        waitForSettledSpatialTask(
            activity = sessionRule.activity,
            requireFullSpace = true,
            expectedMainPanelVisible = true,
            timeout = SCENE_TIMEOUT,
        )

        val scene = sessionRule.session.scene
        val mainPanel = scene.mainPanelEntity
        assertThat(scene.keyEntity).isSameInstanceAs(mainPanel)

        mainPanel.setPose(LEFT_CONTINUITY_POSE)
        val keyedWorldNode =
            waitForMainPanelShiftedFromActivityOrigin(
                hostActivity = sessionRule.activity,
                minDistanceMeters = 0.25f,
            )

        val yawRotation = Quaternion.fromAxisAngle(Vector3.Up, IN_FRUSTUM_LEFT_YAW_DEGREES)
        rotateHeadAndAwaitTracking(
            arDevice = arDevice,
            targetRotation = yawRotation,
            yawLabel = "+32.0 deg",
        )
        val gazeForwardPos = yawRotation * baselineHsmNode.position

        sessionRule.requestHomeSpace()
        val hsmNode = waitForHomeSpaceTaskNode(sessionRule.activity)
        assertWithMessage(
                "HSM window (${hsmNode.position}) with in-frustum keyEntity should align with " +
                    "keyedWorldNode (${keyedWorldNode.position})"
            )
            .that((hsmNode.position - keyedWorldNode.position).length)
            .isLessThan(0.20f)
        assertWithMessage(
                "HSM window (${hsmNode.position}) should shift away from baseline " +
                    "(${baselineHsmNode.position})"
            )
            .that((hsmNode.position - baselineHsmNode.position).length)
            .isGreaterThan(0.20f)
        assertWithMessage(
                "HSM window (${hsmNode.position}) should land closer to keyEntity " +
                    "(${keyedWorldNode.position}) than rotated head gaze ($gazeForwardPos)"
            )
            .that((hsmNode.position - keyedWorldNode.position).length)
            .isLessThan((hsmNode.position - gazeForwardPos).length)

        sessionRule.requestFullSpace()
        waitForSettledSpatialTask(
            activity = sessionRule.activity,
            requireFullSpace = true,
            expectedMainPanelVisible = true,
            timeout = SCENE_TIMEOUT,
        )
        waitUntil("Returning to Full Space resets default mainPanelEntity pose to origin") {
            mainPanel.getPose(Space.ACTIVITY).translation.length < TRANSFORM_EPSILON
        }
        assertPose(
            mainPanel.getPose(Space.ACTIVITY),
            Pose.Identity,
            translationEpsilon = TRANSFORM_EPSILON,
            rotationEpsilon = TRANSFORM_EPSILON,
        )
        val returnedWorldNode = waitForMainPanelAlignedNearActivityOrigin(sessionRule.activity)
        assertWithMessage(
                "Returned Full Space main panel (${returnedWorldNode.position}) should align " +
                    "with HSM continuity window (${hsmNode.position})"
            )
            .that((returnedWorldNode.position - hsmNode.position).length)
            .isLessThan(0.20f)
    }

    @Test
    fun clearingKeyEntity_atSameInFrustumHeadYaw_revertsHomeSpaceToHeadGazeAndRetainsFullSpacePose() {
        configureSpatialDeviceTracking(sessionRule.session)
        val arDevice = ArDevice.getInstance(sessionRule.session)
        awaitArDeviceTracking(arDevice)

        val baselineHsmNode = waitForHomeSpaceTaskNode(sessionRule.activity)
        sessionRule.requestFullSpace()
        waitForSettledSpatialTask(
            activity = sessionRule.activity,
            requireFullSpace = true,
            expectedMainPanelVisible = true,
            timeout = SCENE_TIMEOUT,
        )

        val scene = sessionRule.session.scene
        val mainPanel = scene.mainPanelEntity
        scene.keyEntity = null
        assertThat(scene.keyEntity).isNull()

        mainPanel.setPose(LEFT_CONTINUITY_POSE)
        val unkeyedWorldNode =
            waitForMainPanelShiftedFromActivityOrigin(
                hostActivity = sessionRule.activity,
                minDistanceMeters = 0.25f,
            )

        val yawRotation = Quaternion.fromAxisAngle(Vector3.Up, IN_FRUSTUM_LEFT_YAW_DEGREES)
        rotateHeadAndAwaitTracking(
            arDevice = arDevice,
            targetRotation = yawRotation,
            yawLabel = "+32.0 deg",
        )
        val gazeForwardPos = yawRotation * baselineHsmNode.position

        sessionRule.requestHomeSpace()
        val nullHsmNode = waitForHomeSpaceTaskNode(sessionRule.activity)
        assertWithMessage(
                "Unkeyed HSM window (${nullHsmNode.position}) should follow rotated head gaze " +
                    "($gazeForwardPos)"
            )
            .that((nullHsmNode.position - gazeForwardPos).length)
            .isLessThan(0.20f)
        assertWithMessage(
                "Unkeyed HSM window (${nullHsmNode.position}) should separate from unkeyed panel " +
                    "(${unkeyedWorldNode.position})"
            )
            .that((nullHsmNode.position - unkeyedWorldNode.position).length)
            .isGreaterThan(0.25f)
        assertWithMessage(
                "Unkeyed HSM window (${nullHsmNode.position}) should land closer to head gaze " +
                    "($gazeForwardPos) than unkeyed panel (${unkeyedWorldNode.position})"
            )
            .that((nullHsmNode.position - gazeForwardPos).length)
            .isLessThan((nullHsmNode.position - unkeyedWorldNode.position).length)

        sessionRule.requestFullSpace()
        waitForSettledSpatialTask(
            activity = sessionRule.activity,
            requireFullSpace = true,
            expectedMainPanelVisible = true,
            timeout = SCENE_TIMEOUT,
        )
        assertPose(
            mainPanel.getPose(Space.ACTIVITY),
            LEFT_CONTINUITY_POSE,
            translationEpsilon = TRANSFORM_EPSILON,
            rotationEpsilon = TRANSFORM_EPSILON,
        )
    }

    @Test
    fun keyEntityOutsideRotatedHeadFrustum_fallsBackToHeadGazeAndResetsFullSpacePose() {
        configureSpatialDeviceTracking(sessionRule.session)
        val arDevice = ArDevice.getInstance(sessionRule.session)
        awaitArDeviceTracking(arDevice)

        val baselineHsmNode = waitForHomeSpaceTaskNode(sessionRule.activity)
        sessionRule.requestFullSpace()
        waitForSettledSpatialTask(
            activity = sessionRule.activity,
            requireFullSpace = true,
            expectedMainPanelVisible = true,
            timeout = SCENE_TIMEOUT,
        )

        val scene = sessionRule.session.scene
        val mainPanel = scene.mainPanelEntity
        assertThat(scene.keyEntity).isSameInstanceAs(mainPanel)

        mainPanel.setPose(RIGHT_PANEL_POSE)
        val rightWorldNode =
            waitForMainPanelShiftedFromActivityOrigin(
                hostActivity = sessionRule.activity,
                minDistanceMeters = 0.25f,
            )

        val outOfFrustumYaw = Quaternion.fromAxisAngle(Vector3.Up, OUT_OF_FRUSTUM_LEFT_YAW_DEGREES)
        rotateHeadAndAwaitTracking(
            arDevice = arDevice,
            targetRotation = outOfFrustumYaw,
            yawLabel = "+90.0 deg",
        )
        val gazeForwardPos = outOfFrustumYaw * baselineHsmNode.position

        sessionRule.requestHomeSpace()
        val fallbackHsmNode = waitForHomeSpaceTaskNode(sessionRule.activity)
        assertWithMessage(
                "Out-of-frustum keyEntity HSM (${fallbackHsmNode.position}) should fall back to " +
                    "head gaze ($gazeForwardPos)"
            )
            .that((fallbackHsmNode.position - gazeForwardPos).length)
            .isLessThan(0.20f)
        assertWithMessage(
                "Out-of-frustum keyEntity HSM (${fallbackHsmNode.position}) should separate from " +
                    "right-anchored panel (${rightWorldNode.position})"
            )
            .that((fallbackHsmNode.position - rightWorldNode.position).length)
            .isGreaterThan(1.0f)

        sessionRule.requestFullSpace()
        waitForSettledSpatialTask(
            activity = sessionRule.activity,
            requireFullSpace = true,
            expectedMainPanelVisible = true,
            timeout = SCENE_TIMEOUT,
        )
        waitUntil(
            "Returning to Full Space resets out-of-frustum mainPanelEntity keyEntity pose to origin"
        ) {
            mainPanel.getPose(Space.ACTIVITY).translation.length < TRANSFORM_EPSILON
        }
        assertPose(
            mainPanel.getPose(Space.ACTIVITY),
            Pose.Identity,
            translationEpsilon = TRANSFORM_EPSILON,
            rotationEpsilon = TRANSFORM_EPSILON,
        )
        val returnedWorldNode = waitForMainPanelAlignedNearActivityOrigin(sessionRule.activity)
        assertWithMessage(
                "Returned Full Space main panel (${returnedWorldNode.position}) should align " +
                    "with head-gaze HSM fallback window (${fallbackHsmNode.position})"
            )
            .that((returnedWorldNode.position - fallbackHsmNode.position).length)
            .isLessThan(0.20f)
    }

    private fun awaitArDeviceTracking(arDevice: ArDevice) {
        waitUntil("ArDevice enters TRACKING state", timeout = TRACKING_TIMEOUT) {
            arDevice.state.value.trackingState == TrackingState.TRACKING
        }
    }

    private fun rotateHeadAndAwaitTracking(
        arDevice: ArDevice,
        targetRotation: Quaternion,
        yawLabel: String,
    ) {
        headTrackingRule.performHeadMovement { rotateHeadTo(targetRotation) }
        waitUntil("ArDevice reflects $yawLabel yaw", timeout = TRACKING_TIMEOUT) {
            Quaternion.angle(arDevice.state.value.devicePose.rotation, targetRotation) <=
                HEAD_ROTATION_TOLERANCE_DEGREES
        }
    }

    private companion object {
        const val HEAD_ROTATION_TOLERANCE_DEGREES = 3.0f
        const val IN_FRUSTUM_LEFT_YAW_DEGREES = 32f
        const val OUT_OF_FRUSTUM_LEFT_YAW_DEGREES = 90f
        const val TRANSFORM_EPSILON = 1e-3f
        val SCENE_TIMEOUT = 5.seconds
        val TRACKING_TIMEOUT = 10.seconds
        val LEFT_CONTINUITY_POSE = Pose(Vector3(-0.35f, 0.08f, 0f), Quaternion.Identity)
        val RIGHT_PANEL_POSE = Pose(Vector3(0.52f, 0.10f, 0f), Quaternion.Identity)
    }
}
