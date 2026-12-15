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

import android.graphics.Color as AndroidColor
import android.view.Gravity
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.rule.GrantPermissionRule
import androidx.xr.arcore.ArDevice
import androidx.xr.arcore.RenderViewpoint
import androidx.xr.runtime.manifest.HEAD_TRACKING
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.SpatialEnvironment.SpatialEnvironmentPreference
import androidx.xr.scenecore.scene
import androidx.xr.testutils.FakeHeadTrackingRule
import androidx.xr.testutils.XrDeviceTest
import androidx.xr.testutils.XrScreenshotTestRule
import androidx.xr.testutils.assertAgainstGolden
import androidx.xr.testutils.createXrSessionRule
import androidx.xr.testutils.filterSupportedPermissions
import org.junit.Before
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Golden screenshot test for the Headlocked UI CUJ (`HeadLockedUiActivity` in the SceneCore
 * testapp): a panel placed in front of the head, or of either eye, on every frame renders in the
 * same place in view after each head movement.
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
@XrDeviceTest
class HeadLockedUiScreenshotTest {

    @get:Rule
    val sessionRule =
        createXrSessionRule(
            fakeHeadTrackingRule = FakeHeadTrackingRule(),
            permissionRule = GrantPermissionRule.grant(*filterSupportedPermissions(HEAD_TRACKING)),
            screenshotRule = XrScreenshotTestRule(GOLDEN_PATH),
        )

    private val fakeHeadTrackingRule: FakeHeadTrackingRule
        get() = checkNotNull(sessionRule.fakeHeadTrackingRule)

    private val screenshotRule: XrScreenshotTestRule
        get() = checkNotNull(sessionRule.screenshotRule)

    @Before
    fun setUp() {
        sessionRule.setUpHeadTracking()
        // Show only the head-locked panel, on a black void, so that every capture looks the same.
        val scene = sessionRule.session.scene
        scene.mainPanelEntity.setEnabled(false)
        sessionRule.onMainThread {
            scene.spatialEnvironment.preferredPassthroughOpacity = 0f
            scene.spatialEnvironment.preferredSpatialEnvironment =
                SpatialEnvironmentPreference(null, null)
        }
        sessionRule.waitForSpatialEnvironmentSettled()
    }

    // TODO(b/597399960): Remove @Ignore once fixed.
    @Ignore("b/597399960: Full-frame goldens differ between Aura devices")
    @Test
    fun headLockedPanel_onHead_rendersInSamePlaceAfterHeadMoves() {
        val arDevice = ArDevice.getInstance(sessionRule.session)
        assertRendersInSamePlace("head_locked_panel_head", isReady = { true }) {
            arDevice.state.value.devicePose
        }
    }

    // TODO(b/597399960): Remove @Ignore once fixed.
    @Ignore("b/597399960: Full-frame goldens differ between Aura devices")
    @Test
    fun headLockedPanel_onLeftEye_rendersInSamePlaceAfterHeadMoves() {
        val leftEye = RenderViewpoint.left(sessionRule.session)
        assertRendersInSamePlace("head_locked_panel_left_eye", isReady = ::hasEyeOffset) {
            leftEye.state.value.pose
        }
    }

    // TODO(b/597399960): Remove @Ignore once fixed.
    @Ignore("b/597399960: Full-frame goldens differ between Aura devices")
    @Test
    fun headLockedPanel_onRightEye_rendersInSamePlaceAfterHeadMoves() {
        val rightEye = RenderViewpoint.right(sessionRule.session)
        assertRendersInSamePlace("head_locked_panel_right_eye", isReady = ::hasEyeOffset) {
            rightEye.state.value.pose
        }
    }

    private fun assertRendersInSamePlace(
        goldenIdentifier: String,
        isReady: (Pose) -> Boolean,
        sourcePose: () -> Pose,
    ) {
        val panel = sessionRule.onMainThread {
            PanelEntity.create(
                session = session,
                view =
                    TextView(activity).apply {
                        text = "Head-locked"
                        textSize = 32f
                        gravity = Gravity.CENTER
                        setBackgroundColor(AndroidColor.rgb(26, 115, 232))
                        setTextColor(AndroidColor.WHITE)
                    },
                pixelDimensions = IntSize2d(320, 240),
                name = "headLockedPanel",
                parent = session.scene.activitySpace,
            )
        }
        val sourceAtStart = awaitSourcePose(isReady, sourcePose)
        sessionRule.withHeadLockedUpdates(panel, sourcePose) {
            // CUJ: Turn the head 45° right, 45° left, and around. The panel stays in place in view,
            // also when the head then moves, turns, tilts, and rolls at once.
            for (headPose in CUJ_HEAD_POSES + COMBINED_HEAD_POSE) {
                fakeHeadTrackingRule.performHeadMovement { poseHeadTo(headPose) }
                sessionRule.awaitHeadLockedPanel(panel, sourceAtStart, headPose)
                // Uncropped, so that a panel elsewhere in view doesn't match.
                sessionRule.captureToBitmap().assertAgainstGolden(screenshotRule, goldenIdentifier)
            }
        }
    }
}
