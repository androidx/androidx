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
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Ray
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.EntityMoveListener
import androidx.xr.scenecore.GltfModel
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.MovableComponent
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.Space
import androidx.xr.scenecore.scene
import androidx.xr.testutils.SnapshotXrSpace
import androidx.xr.testutils.XrDeviceTest
import androidx.xr.testutils.createXrSessionRule
import androidx.xr.testutils.performSpatialInteraction
import androidx.xr.testutils.waitForSpatialScene
import androidx.xr.testutils.waitUntil
import com.google.common.truth.Truth.assertThat
import java.nio.file.Paths
import java.util.concurrent.CountDownLatch
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith

/**
 * Tests the Positional CUJ (`StandaloneActivity` in the SceneCore testapp): content parented to the
 * main panel keeps its placement relative to the main panel when the system moves the main panel.
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
@XrDeviceTest
class MainPanelChildPlacementTest {

    @get:Rule(order = 0) val sessionRule = createXrSessionRule()

    @get:Rule(order = 1) val timeout: Timeout = Timeout.seconds(60)

    @Before
    fun setUp() {
        sessionRule.requestFullSpace()
    }

    @Test
    fun mainPanelChildren_whenSystemMovesMainPanel_keepPlacementRelativeToMainPanel() {
        val mainPanel = sessionRule.session.scene.mainPanelEntity
        val (dragonsPanel, sun, planet) =
            sessionRule.onMainThread {
                val dragonsPanel =
                    PanelEntity.create(
                        session = session,
                        view = View(activity),
                        pixelDimensions = IntSize2d(720, 480),
                        name = "dragonsPanel",
                        pose = DRAGONS_PANEL_POSE,
                        parent = mainPanel,
                    )
                val model = GltfModel.create(session, Paths.get("models", "Dragon_Evolved.gltf"))
                val sun = GltfModelEntity.create(session, model, SUN_POSE, parent = mainPanel)
                val planet = GltfModelEntity.create(session, model, PLANET_POSE, parent = sun)
                sun.loadNodesBeforeTeardown()
                planet.loadNodesBeforeTeardown()
                Triple(dragonsPanel, sun, planet)
            }

        fun assertPlacement() {
            assertPlacedRelativeTo(mainPanel, dragonsPanel, DRAGONS_PANEL_POSE)
            assertPlacedRelativeTo(mainPanel, sun, SUN_POSE)
            assertPlacedRelativeTo(sun, planet, PLANET_POSE)
        }

        assertPlacement()
        moveWithSystemAffordance(mainPanel)
        assertPlacement()
    }

    /** Asserts that [child] is at [localPose] relative to [parent], also in ActivitySpace. */
    private fun assertPlacedRelativeTo(parent: Entity, child: Entity, localPose: Pose) {
        assertPose(child.getPose(), localPose)
        val parentScale = parent.getScale(Space.ACTIVITY)
        assertPose(
            child.getPose(Space.ACTIVITY),
            parent
                .getPose(Space.ACTIVITY)
                .compose(Pose(localPose.translation * parentScale, localPose.rotation)),
            translationEpsilon = COMPOSED_TRANSFORM_EPSILON,
            rotationEpsilon = COMPOSED_TRANSFORM_EPSILON,
        )
    }

    /** Drags [mainPanel] by its system move affordance and waits for its pose to settle. */
    private fun moveWithSystemAffordance(mainPanel: PanelEntity) {
        val moveEnded = CountDownLatch(1)
        val movableComponent =
            MovableComponent.createSystemMovable(sessionRule.session, scaleInZ = false)
        movableComponent.addMoveListener(
            object : EntityMoveListener {
                override fun onMoveEnd(
                    entity: Entity,
                    finalInputRay: Ray,
                    finalPose: Pose,
                    finalScale: Float,
                    updatedParent: Entity?,
                ) {
                    moveEnded.countDown()
                }
            }
        )
        assertThat(mainPanel.addComponent(movableComponent)).isTrue()
        val mainPanelNode = awaitMovableMainPanelNode()
        val poseBeforeMove = mainPanel.getPose(Space.ACTIVITY)

        mainPanelNode.performSpatialInteraction { moveNodeBy(Vector3(0.25f, 0.16f, 0f)) }

        waitUntil("main panel move to end") { moveEnded.count == 0L }
        // The system can keep updating the main panel's pose briefly after the move ends.
        var lastPose = poseBeforeMove
        waitUntil("main panel to move and settle") {
            val pose = mainPanel.getPose(Space.ACTIVITY)
            val isSettled = Pose.distance(pose, lastPose) < SETTLED_POSE_DISTANCE_METERS
            lastPose = pose
            isSettled && Pose.distance(pose, poseBeforeMove) > MIN_MOVE_DISTANCE_METERS
        }
    }

    private fun awaitMovableMainPanelNode(): SnapshotXrSpace =
        checkNotNull(
            waitForSpatialScene(
                description = "movable main panel",
                select = { scene ->
                    scene.findTaskByActivity(sessionRule.activity)?.let { task ->
                        task.findNode { it.name == MAIN_PANEL_NODE_NAME } ?: task.taskWindowLeash
                    }
                },
                until = { it != null && it.isMovable && it.worldExtents != null },
            )
        )

    private companion object {
        // From the testapp, except that the "Dragons!" panel is moved right so that it does not
        // cover the main panel's move affordance.
        val DRAGONS_PANEL_POSE = Pose(Vector3(0.4f, -0.25f, 0.1f))
        val SUN_POSE = Pose(Vector3(-0.5f, 0.5f, -1f))
        val PLANET_POSE = Pose(Vector3(-1f, 2f, -0.5f))

        const val MIN_MOVE_DISTANCE_METERS = 0.1f
        const val SETTLED_POSE_DISTANCE_METERS = 1e-4f
    }
}
