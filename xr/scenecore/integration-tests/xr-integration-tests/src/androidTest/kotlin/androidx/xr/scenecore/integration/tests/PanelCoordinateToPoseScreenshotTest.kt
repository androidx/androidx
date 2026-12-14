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
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector2
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.GltfModel
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.ImageBasedLightingAsset
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.SpatialEnvironment.SpatialEnvironmentPreference
import androidx.xr.scenecore.scene
import androidx.xr.testutils.FakeHeadTrackingRule
import androidx.xr.testutils.SnapshotXrSpace
import androidx.xr.testutils.SpatialAlignment
import androidx.xr.testutils.XrDeviceTest
import androidx.xr.testutils.XrScreenshotTestRule
import androidx.xr.testutils.assertAgainstGolden
import androidx.xr.testutils.createXrSessionRule
import androidx.xr.testutils.waitForSpatialScene
import java.nio.file.Paths
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device 6DoF head-gaze golden screenshot tests for
 * [PanelEntity.transformPixelCoordinatesToLocalPosition] and
 * [PanelEntity.transformNormalizedCoordinatesToLocalPosition] (b/573232780).
 *
 * Places an off-center spatial panel (`30°` right of the identity `-Z` gaze axis) with a child
 * `models/xyzArrows.glb` [GltfModelEntity] positioned via 2D-to-3D panel coordinate transforms,
 * rotates simulated 6DoF head gaze via [FakeHeadTrackingRule] to look directly at the panel, and
 * asserts the auto-cropped panel + 3D widget rendering against golden images.
 */
@RunWith(AndroidJUnit4::class)
@XrDeviceTest
@LargeTest
class PanelCoordinateToPoseScreenshotTest {

    @get:Rule
    val sessionRule =
        createXrSessionRule(
            fakeHeadTrackingRule = FakeHeadTrackingRule(),
            screenshotRule = XrScreenshotTestRule(GOLDEN_PATH),
        )

    private val fakeHeadTrackingRule: FakeHeadTrackingRule
        get() = checkNotNull(sessionRule.fakeHeadTrackingRule)

    private val screenshotRule: XrScreenshotTestRule
        get() = checkNotNull(sessionRule.screenshotRule)

    @Before
    fun setUp() {
        sessionRule.requestFullSpace()
        val scene = sessionRule.session.scene
        scene.mainPanelEntity.setEnabled(false)

        sessionRule.onMainThread {
            val studioLightingIbl =
                ImageBasedLightingAsset.createFromZip(session, STUDIO_LIGHTING_IBL_PATH)
            scene.spatialEnvironment.preferredPassthroughOpacity = 0.0f
            scene.spatialEnvironment.preferredSpatialEnvironment =
                SpatialEnvironmentPreference(studioLightingIbl, null)
        }

        sessionRule.waitForSpatialEnvironmentSettled()
    }

    @Test
    fun panelCoordinate_pixelTopLeft_matchesGolden() {
        renderXyzWidgetAtPanelCoordinateAndAssertGolden(
            goldenIdentifier = "panel_coordinate_xyz_pixel_top_left"
        ) { panel ->
            panel.transformPixelCoordinatesToLocalPosition(Vector2(0f, 0f))
        }
    }

    @Test
    fun panelCoordinate_pixelBottomRight_matchesGolden() {
        renderXyzWidgetAtPanelCoordinateAndAssertGolden(
            goldenIdentifier = "panel_coordinate_xyz_pixel_bottom_right"
        ) { panel ->
            panel.transformPixelCoordinatesToLocalPosition(
                Vector2(INITIAL_PANEL_PIXELS.width.toFloat(), INITIAL_PANEL_PIXELS.height.toFloat())
            )
        }
    }

    @Test
    fun panelCoordinate_normalizedCenter_matchesGolden() {
        renderXyzWidgetAtPanelCoordinateAndAssertGolden(
            goldenIdentifier = "panel_coordinate_xyz_normalized_center"
        ) { panel ->
            panel.transformNormalizedCoordinatesToLocalPosition(Vector2(0f, 0f))
        }
    }

    @Test
    fun panelCoordinate_normalizedBottomLeft_matchesGolden() {
        renderXyzWidgetAtPanelCoordinateAndAssertGolden(
            goldenIdentifier = "panel_coordinate_xyz_normalized_bottom_left"
        ) { panel ->
            panel.transformNormalizedCoordinatesToLocalPosition(Vector2(-1f, -1f))
        }
    }

    @Test
    fun panelCoordinate_pixelBottomRightAfterWidening_matchesGolden() {
        // CUJ: After the panel widens to 2000x1000, pixel (1000, 1000) is the middle of the
        // bottom edge.
        renderXyzWidgetAtPanelCoordinateAndAssertGolden(
            goldenIdentifier = "panel_coordinate_xyz_pixel_bottom_center_after_widening",
            resizeTo = WIDENED_PANEL_PIXELS,
        ) { panel ->
            panel.transformPixelCoordinatesToLocalPosition(
                Vector2(INITIAL_PANEL_PIXELS.width.toFloat(), INITIAL_PANEL_PIXELS.height.toFloat())
            )
        }
    }

    private fun renderXyzWidgetAtPanelCoordinateAndAssertGolden(
        goldenIdentifier: String,
        resizeTo: IntSize2d? = null,
        computeLocalPosition: (PanelEntity) -> Vector3,
    ) {
        sessionRule.onMainThread {
            val xyzModel = GltfModel.create(session, XYZ_ARROWS_MODEL_PATH)
            val contentView = View(activity).apply { setBackgroundColor(AndroidColor.DKGRAY) }
            val panel =
                PanelEntity.create(
                    session = session,
                    view = contentView,
                    pixelDimensions = INITIAL_PANEL_PIXELS,
                    name = PANEL_NAME,
                    pose = OFF_CENTER_PANEL_POSE,
                    parent = session.scene.activitySpace,
                )
            val widget =
                GltfModelEntity.create(
                        session = session,
                        model = xyzModel,
                        pose = Pose(computeLocalPosition(panel)),
                        parent = panel,
                    )
                    .apply {
                        loadNodesBeforeTeardown()
                        setScale(XYZ_WIDGET_SCALE)
                    }
            if (resizeTo != null) {
                // Like the testapp, recompute the widget's position after the resize.
                panel.sizeInPixels = resizeTo
                widget.setPose(Pose(computeLocalPosition(panel)))
            }
        }

        val panelNode =
            awaitVisiblePanelAndGltfSubspace(
                expectedAspectRatio = resizeTo?.let { it.width.toFloat() / it.height }
            )

        fakeHeadTrackingRule.performHeadMovement {
            lookAt(panelNode, alignment = SpatialAlignment.Center)
        }

        sessionRule
            .captureToBitmap(padding = CROP_PADDING_PX, autoCrop = true)
            .assertAgainstGolden(screenshotRule, goldenIdentifier)
    }

    /**
     * Waits for the panel and the glTF subspace to become visible and, if [expectedAspectRatio] is
     * set, for the rendered panel to reach that width-to-height ratio.
     */
    private fun awaitVisiblePanelAndGltfSubspace(
        expectedAspectRatio: Float? = null
    ): SnapshotXrSpace =
        checkNotNull(
            waitForSpatialScene(
                description = "off-center panel '$PANEL_NAME' and glTF subspace to become visible",
                timeout = SCENE_TIMEOUT,
                pollInterval = POLL_INTERVAL,
                select = { spatialScene ->
                    val task = spatialScene.findTaskByActivity(sessionRule.activity)
                    val leash = task?.embeddedWindowLeashes?.firstOrNull { it.name == PANEL_NAME }
                    val extents = leash?.worldExtents
                    if (
                        task != null &&
                            task.isFullSpace &&
                            task.taskWindowLeash?.isVisible != true &&
                            task.subspaceNodes.count { it.isVisible } == 1 &&
                            leash != null &&
                            leash.isVisible &&
                            extents != null &&
                            (expectedAspectRatio == null ||
                                abs(extents.x / extents.y - expectedAspectRatio) <=
                                    ASPECT_RATIO_TOLERANCE)
                    ) {
                        leash
                    } else {
                        null
                    }
                },
                until = { it != null },
            )
        )

    private companion object {
        const val PANEL_NAME = "screenshotCoordPanel"
        const val XYZ_WIDGET_SCALE = 0.18f
        const val CROP_PADDING_PX = 16
        const val ASPECT_RATIO_TOLERANCE = 0.05f
        val INITIAL_PANEL_PIXELS = IntSize2d(1000, 1000)
        val WIDENED_PANEL_PIXELS =
            IntSize2d(INITIAL_PANEL_PIXELS.width * 2, INITIAL_PANEL_PIXELS.height)
        // Placed 1.6m away, 30 degrees right of the identity (-Z) gaze axis, rotated -30 degrees
        // around +Y so its front (+Z) normal faces the origin squarely once head gaze turns to it.
        val OFF_CENTER_PANEL_POSE =
            Pose(
                translation = Vector3(0.8f, 0f, -1.3856f),
                rotation = Quaternion.fromAxisAngle(Vector3.Up, -30f),
            )
        val STUDIO_LIGHTING_IBL_PATH = Paths.get("skyboxes", "studio_lighting_ibl.zip")
        val XYZ_ARROWS_MODEL_PATH = Paths.get("models", "xyzArrows.glb")
        val SCENE_TIMEOUT = 5.seconds
        val POLL_INTERVAL = 100.milliseconds
    }
}
