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

import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.rule.GrantPermissionRule
import androidx.xr.arcore.ArDevice
import androidx.xr.arcore.RenderViewpoint
import androidx.xr.runtime.manifest.HEAD_TRACKING
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.scene
import androidx.xr.testutils.FakeHeadTrackingRule
import androidx.xr.testutils.XrDeviceTest
import androidx.xr.testutils.createXrSessionRule
import androidx.xr.testutils.filterSupportedPermissions
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tests the Headlocked UI CUJ (`HeadLockedUiActivity` in the SceneCore testapp): a panel placed in
 * front of the head, or of either eye, on every frame stays there when the head moves.
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
@XrDeviceTest
class HeadLockedUiTest {

    @get:Rule
    val sessionRule =
        createXrSessionRule(
            fakeHeadTrackingRule = FakeHeadTrackingRule(),
            permissionRule = GrantPermissionRule.grant(*filterSupportedPermissions(HEAD_TRACKING)),
        )

    private val fakeHeadTrackingRule: FakeHeadTrackingRule
        get() = checkNotNull(sessionRule.fakeHeadTrackingRule)

    @Before
    fun setUp() {
        sessionRule.setUpHeadTracking()
    }

    @Test
    fun headLockedPanel_onHead_staysInFrontOfHeadWhenHeadMoves() {
        val arDevice = ArDevice.getInstance(sessionRule.session)
        assertPanelStaysLocked(isReady = { true }) { arDevice.state.value.devicePose }
    }

    @Test
    fun headLockedPanel_onLeftEye_staysInFrontOfLeftEyeWhenHeadMoves() {
        val leftEye = RenderViewpoint.left(sessionRule.session)
        assertPanelStaysLocked(isReady = ::hasEyeOffset) { leftEye.state.value.pose }
    }

    @Test
    fun headLockedPanel_onRightEye_staysInFrontOfRightEyeWhenHeadMoves() {
        val rightEye = RenderViewpoint.right(sessionRule.session)
        assertPanelStaysLocked(isReady = ::hasEyeOffset) { rightEye.state.value.pose }
    }

    private fun assertPanelStaysLocked(isReady: (Pose) -> Boolean, sourcePose: () -> Pose) {
        val panel = sessionRule.onMainThread {
            PanelEntity.create(
                session = session,
                view = View(activity),
                pixelDimensions = IntSize2d(320, 240),
                name = "headLockedPanel",
                parent = session.scene.activitySpace,
            )
        }
        val sourceAtStart = awaitSourcePose(isReady, sourcePose)
        // CUJ: Turn the head 45° right, 45° left, and around. Beyond the CUJ, also tilt and move
        // the head, and use an offset like the testapp's sliders set.
        for (offset in listOf(HEAD_LOCKED_OFFSET, OFF_CENTER_OFFSET)) {
            sessionRule.withHeadLockedUpdates(panel, sourcePose, offset) {
                for (headPose in CUJ_HEAD_POSES + TILTED_HEAD_POSES + COMBINED_HEAD_POSE) {
                    fakeHeadTrackingRule.performHeadMovement { poseHeadTo(headPose) }
                    sessionRule.awaitHeadLockedPanel(panel, sourceAtStart, headPose, offset)
                }
            }
        }
    }

    private companion object {
        /** The head looking 45° up and down, and rolled 45° each way. */
        val TILTED_HEAD_POSES =
            listOf(
                    Quaternion.fromAxisAngle(Vector3.Right, 45f),
                    Quaternion.fromAxisAngle(Vector3.Right, -45f),
                    Quaternion.fromAxisAngle(Vector3.Forward, 45f),
                    Quaternion.fromAxisAngle(Vector3.Forward, -45f),
                )
                .map { Pose(rotation = it) }

        /** An offset off the source's forward axis, like one set with the testapp's sliders. */
        val OFF_CENTER_OFFSET = Pose(Vector3(0.3f, 0.2f, -1.5f))
    }
}
