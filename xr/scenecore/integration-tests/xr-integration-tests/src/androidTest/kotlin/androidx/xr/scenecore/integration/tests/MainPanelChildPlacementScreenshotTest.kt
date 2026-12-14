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
import android.view.View
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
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
import androidx.xr.testutils.waitForSettledSpatialTask
import androidx.xr.testutils.waitForSpatialScene
import androidx.xr.testutils.waitUntil
import java.nio.file.Paths
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Golden screenshot test for the Positional CUJ (`StandaloneActivity` in the SceneCore testapp): a
 * "Dragons!" panel and a glTF model parented to the main panel, before and after the model moves
 * one orbit step.
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
@XrDeviceTest
class MainPanelChildPlacementScreenshotTest {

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
        sessionRule.onMainThread {
            val studioLightingIbl =
                ImageBasedLightingAsset.createFromZip(session, STUDIO_LIGHTING_IBL_PATH)
            scene.spatialEnvironment.preferredPassthroughOpacity = 0.0f
            scene.spatialEnvironment.preferredSpatialEnvironment =
                SpatialEnvironmentPreference(studioLightingIbl, null)
            // The main panel is in the goldens, so give it fixed content and size.
            activity.setContentView(
                View(activity).apply { setBackgroundColor(AndroidColor.DKGRAY) }
            )
            scene.mainPanelEntity.sizeInPixels = MAIN_PANEL_PIXELS
        }
        sessionRule.waitForSpatialEnvironmentSettled()
        waitUntil("main panel to resize to $MAIN_PANEL_PIXELS") {
            scene.mainPanelEntity.sizeInPixels == MAIN_PANEL_PIXELS &&
                sessionRule.onMainThread {
                    activity.window.decorView.run {
                        width == MAIN_PANEL_PIXELS.width && height == MAIN_PANEL_PIXELS.height
                    }
                }
        }
    }

    @Test
    fun mainPanelChildren_dragonsPanelAndOrbitingModel_matchGoldensBeforeAndAfterOrbitStep() {
        val model = sessionRule.onMainThread {
            val mainPanel = session.scene.mainPanelEntity
            PanelEntity.create(
                session = session,
                view =
                    TextView(activity).apply {
                        text = "Dragons!"
                        textSize = 64f
                        gravity = Gravity.CENTER
                        setBackgroundColor(AndroidColor.rgb(26, 115, 232))
                        setTextColor(AndroidColor.WHITE)
                    },
                pixelDimensions = IntSize2d(720, 480),
                name = "dragonsPanel",
                pose = Pose(Vector3(0f, -0.25f, 0.1f)),
                parent = mainPanel,
            )
            GltfModelEntity.create(
                    session = session,
                    model = GltfModel.create(session, Paths.get("models", "xyzArrows.glb")),
                    pose = ORBIT_START_POSE,
                    parent = mainPanel,
                )
                .apply {
                    loadNodesBeforeTeardown()
                    setScale(0.15f)
                }
        }

        val modelNode = awaitModelNode("glTF model to be visible")
        val task =
            waitForSettledSpatialTask(
                activity = sessionRule.activity,
                expectedEmbeddedPanelCount = 1,
                expectedMainPanelVisible = true,
            )
        val mainPanelNode =
            checkNotNull(task.findNode { it.name == MAIN_PANEL_NODE_NAME } ?: task.taskWindowLeash)
        // Step back to fit the layout in the field of view.
        fakeHeadTrackingRule.performHeadMovement {
            moveHeadBy(Vector3(0f, 0f, 0.7f))
            lookAt(mainPanelNode, alignment = SpatialAlignment.Center)
        }
        assertMatchesGolden("main_panel_children_orbit_start")

        model.setPose(ORBIT_STEP_POSE)
        awaitModelNode("glTF model to move") {
            (it.position - modelNode.position).length > MIN_ORBIT_STEP_MOVE_METERS
        }
        assertMatchesGolden("main_panel_children_orbit_step")
    }

    /** Waits until the visible node that hosts the glTF model's subspace satisfies [until]. */
    private fun awaitModelNode(
        description: String,
        until: (SnapshotXrSpace) -> Boolean = { true },
    ): SnapshotXrSpace =
        checkNotNull(
            waitForSpatialScene(
                description = description,
                select = { scene ->
                    scene.findTaskByActivity(sessionRule.activity)?.findNode { node ->
                        node.isVisible &&
                            node.children.any {
                                it.isVisible &&
                                    it.hasSubspace &&
                                    it.name.startsWith(GLTF_SUBSPACE_PREFIX)
                            }
                    }
                },
                until = { it != null && until(it) },
            )
        )

    private fun assertMatchesGolden(goldenIdentifier: String) {
        sessionRule
            .captureToBitmap(padding = 16, autoCrop = true)
            .assertAgainstGolden(screenshotRule, goldenIdentifier)
    }

    private companion object {
        val MAIN_PANEL_PIXELS = IntSize2d(1280, 1024)
        val ORBIT_START_POSE = Pose(Vector3(0.45f, 0.1f, 0f))
        val ORBIT_STEP_POSE = Pose(Vector3(-0.45f, 0.1f, 0f))
        const val MIN_ORBIT_STEP_MOVE_METERS = 0.2f
        const val GLTF_SUBSPACE_PREFIX = "gltf_entity_subspace_"
        val STUDIO_LIGHTING_IBL_PATH = Paths.get("skyboxes", "studio_lighting_ibl.zip")
    }
}
