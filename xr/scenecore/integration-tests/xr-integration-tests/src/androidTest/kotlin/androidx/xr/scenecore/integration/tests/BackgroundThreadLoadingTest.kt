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
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.GltfModel
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.ImageBasedLightingAsset
import androidx.xr.scenecore.SpatialEnvironment.SpatialEnvironmentPreference
import androidx.xr.scenecore.Texture
import androidx.xr.scenecore.scene
import androidx.xr.testutils.XrDeviceTest
import androidx.xr.testutils.XrScreenshotTestRule
import androidx.xr.testutils.assertAgainstGolden
import androidx.xr.testutils.captureSpatialScene
import androidx.xr.testutils.createXrSessionRule
import androidx.xr.testutils.trimUniformBackground
import androidx.xr.testutils.waitUntil
import java.nio.file.Paths
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies that the [GltfModel], [ImageBasedLightingAsset] and [Texture] `Path` factories work when
 * they're called off the main thread.
 *
 * The factories switch to the main thread internally, because the runtime has to start loads there.
 * The screenshot test loads the same assets as [GltfMaterialAndIblScreenshotTest] on a background
 * thread, uses them on the main thread, and compares the result against the same golden.
 */
@RunWith(AndroidJUnit4::class)
@XrDeviceTest
@LargeTest
class BackgroundThreadLoadingTest {

    @get:Rule val screenshotRule = XrScreenshotTestRule(GOLDEN_PATH)

    @get:Rule val sessionRule = createXrSessionRule()

    @Before
    fun setUp() {
        sessionRule.requestFullSpace()
        sessionRule.session.scene.mainPanelEntity.setEnabled(false)
    }

    @Test
    fun pathFactories_calledOffMainThread_renderSameAsOnMainThread() {
        val studioLightingIbl = sessionRule.offMainThread {
            ImageBasedLightingAsset.createFromZip(session, STUDIO_LIGHTING_IBL_PATH)
        }
        sessionRule.onMainThread {
            session.scene.spatialEnvironment.preferredPassthroughOpacity = 0.0f
            session.scene.spatialEnvironment.preferredSpatialEnvironment =
                SpatialEnvironmentPreference(studioLightingIbl, null)
        }
        sessionRule.waitForSpatialEnvironmentSettled()

        val dragonModel = sessionRule.offMainThread { GltfModel.create(session, DRAGON_GLTF_PATH) }
        sessionRule.onMainThread {
            GltfModelEntity.create(
                    session = session,
                    model = dragonModel,
                    pose = MODEL_POSE,
                    parent = session.scene.activitySpace,
                )
                .apply { setScale(MODEL_SCALE) }
        }

        waitUntil("glTF subspace visible") {
            val task = captureSpatialScene().findTaskByActivity(sessionRule.activity)
            task != null &&
                task.isFullSpace &&
                task.taskWindowLeash?.isVisible != true &&
                task.subspaceNodes.count { it.isVisible } == 1
        }
        // GltfMaterialAndIblScreenshotTest renders the same scene from main-thread loads.
        sessionRule
            .captureToBitmap()
            .trimUniformBackground()
            .assertAgainstGolden(screenshotRule, "gltf_dragon_studio_lighting_ibl")
    }

    @Test
    fun textureFactory_calledOffMainThread_loads() {
        val texture = sessionRule.offMainThread { Texture.create(session, PNG_TEXTURE_PATH) }

        sessionRule.onMainThread { texture.close() }
    }

    private companion object {
        const val MODEL_SCALE = 0.35f
        val DRAGON_GLTF_PATH = Paths.get("models", "Dragon_Evolved.gltf")
        val STUDIO_LIGHTING_IBL_PATH = Paths.get("skyboxes", "studio_lighting_ibl.zip")
        val PNG_TEXTURE_PATH = Paths.get("textures", "pawn_albedo.png")
        val MODEL_POSE = Pose(translation = Vector3(0f, -0.6f, -2.5f))
    }
}
