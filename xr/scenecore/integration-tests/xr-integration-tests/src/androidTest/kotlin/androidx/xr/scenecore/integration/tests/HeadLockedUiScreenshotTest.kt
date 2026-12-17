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

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.view.Gravity
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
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
import androidx.xr.testutils.XrSsimMatcher
import androidx.xr.testutils.createXrSessionRule
import androidx.xr.testutils.filterSupportedPermissions
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Screenshot test for the Headlocked UI CUJ (`HeadLockedUiActivity` in the SceneCore testapp): a
 * panel placed in front of the head, or of either eye, on every frame renders in the same place in
 * view after each head movement.
 *
 * Each capture is compared against the test's first capture instead of a golden, because devices
 * frame the view differently.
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
        )

    private val fakeHeadTrackingRule: FakeHeadTrackingRule
        get() = checkNotNull(sessionRule.fakeHeadTrackingRule)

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

    @Test
    fun headLockedPanel_onHead_rendersInSamePlaceAfterHeadMoves() {
        val arDevice = ArDevice.getInstance(sessionRule.session)
        assertRendersInSamePlace("head_locked_panel_head", isReady = { true }) {
            arDevice.state.value.devicePose
        }
    }

    @Test
    fun headLockedPanel_onLeftEye_rendersInSamePlaceAfterHeadMoves() {
        val leftEye = RenderViewpoint.left(sessionRule.session)
        assertRendersInSamePlace("head_locked_panel_left_eye", isReady = ::hasEyeOffset) {
            leftEye.state.value.pose
        }
    }

    @Test
    fun headLockedPanel_onRightEye_rendersInSamePlaceAfterHeadMoves() {
        val rightEye = RenderViewpoint.right(sessionRule.session)
        assertRendersInSamePlace("head_locked_panel_right_eye", isReady = ::hasEyeOffset) {
            rightEye.state.value.pose
        }
    }

    private fun assertRendersInSamePlace(
        name: String,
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
            sessionRule.awaitHeadLockedPanel(panel, sourceAtStart, CUJ_HEAD_POSES.first())
            // Uncropped, so that a panel elsewhere in view doesn't match.
            val firstFrame = sessionRule.captureToBitmap()
            assertShowsPanel(firstFrame)
            // CUJ: Turn the head 45° right, 45° left, and around. The panel stays in place in view,
            // also when the head then moves, turns, tilts, and rolls at once.
            for (headPose in CUJ_HEAD_POSES.drop(1) + COMBINED_HEAD_POSE) {
                fakeHeadTrackingRule.performHeadMovement { poseHeadTo(headPose) }
                sessionRule.awaitHeadLockedPanel(panel, sourceAtStart, headPose)
                assertMatchesFirstFrame(name, firstFrame, sessionRule.captureToBitmap(), headPose)
            }
        }
    }

    /** Asserts that [frame] shows the blue panel, so that two empty frames can't match. */
    private fun assertShowsPanel(frame: Bitmap) {
        val panelPixels =
            frame.pixels().count { AndroidColor.blue(it) > 128 && AndroidColor.red(it) < 128 }
        assertWithMessage("Panel pixels in the first frame")
            .that(panelPixels)
            .isAtLeast(frame.width * frame.height / 200)
    }

    /** Asserts that [frame] matches [firstFrame], and saves both and their diff if not. */
    private fun assertMatchesFirstFrame(
        name: String,
        firstFrame: Bitmap,
        frame: Bitmap,
        headPose: Pose,
    ) {
        val result =
            XrSsimMatcher()
                .compareBitmaps(firstFrame.pixels(), frame.pixels(), frame.width, frame.height)
        if (result.matches) return
        // CI pulls androidx_screenshots, as for golden mismatches.
        val dir =
            File(
                    InstrumentationRegistry.getInstrumentation().targetContext.externalCacheDir,
                    "androidx_screenshots",
                )
                .apply { mkdirs() }
        for ((suffix, bitmap) in
            listOf("first" to firstFrame, "moved" to frame, "diff" to result.diff)) {
            File(dir, "${name}_$suffix.png").outputStream().use {
                bitmap?.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        throw AssertionError(
            "$name: the frame after the head moved to $headPose doesn't match the first frame. " +
                "${result.comparisonStatistics} Frames saved in $dir."
        )
    }

    private fun Bitmap.pixels(): IntArray =
        IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
}
