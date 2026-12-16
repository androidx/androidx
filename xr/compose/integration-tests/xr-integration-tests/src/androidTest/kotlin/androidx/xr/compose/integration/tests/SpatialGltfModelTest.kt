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

@file:kotlin.OptIn(androidx.xr.compose.subspace.ExperimentalSpatialGltfModelApi::class)

package androidx.xr.compose.integration.tests

import android.net.Uri
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEqualTo
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.xr.compose.platform.LocalSpatialConfiguration
import androidx.xr.compose.spatial.Subspace
import androidx.xr.compose.subspace.SpatialGltfModel
import androidx.xr.compose.subspace.SpatialGltfModelSource
import androidx.xr.compose.subspace.SpatialGltfModelState
import androidx.xr.compose.subspace.SpatialGltfModelStatus
import androidx.xr.compose.subspace.SpatialPanel
import androidx.xr.compose.subspace.SubspaceComposable
import androidx.xr.compose.subspace.layout.SubspaceModifier
import androidx.xr.compose.subspace.layout.height
import androidx.xr.compose.subspace.layout.offset
import androidx.xr.compose.subspace.layout.width
import androidx.xr.compose.subspace.rememberSpatialGltfModelState
import androidx.xr.compose.subspace.semantics.testTag
import androidx.xr.compose.testing.assertHeightIsEqualTo
import androidx.xr.compose.testing.assertWidthIsEqualTo
import androidx.xr.compose.testing.onSubspaceNodeWithTag
import androidx.xr.runtime.RequiresSpatialApi
import androidx.xr.runtime.SpatialApiVersions
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.AlphaMode
import androidx.xr.scenecore.KhronosPbrMaterial
import androidx.xr.scenecore.SpatialCapability
import androidx.xr.scenecore.scene
import androidx.xr.testutils.XrDeviceTest
import com.google.common.truth.Truth.assertThat
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Integration tests for [SpatialGltfModel] covering the SpatialGltfModel Introspection CUJ:
 * - 3D glTF asset loading into a Subspace via [SpatialGltfModelSource.fromPath],
 *   [SpatialGltfModelSource.fromUri], and [SpatialGltfModelSource.fromResource]
 * - Graceful failure handling for invalid / non-existent URIs and resources
 * - Node hierarchy introspection
 * - Programmatic node transform (localPose and localScale) manipulation
 * - PBR material override application and clearing
 * - Nested child spatial content rendering
 *
 * Future CUJ roadmap / pending items:
 * - TODO(b/527562998): Add glTF animation playback and dynamic node attachment tracking tests once
 *   animation APIs are re-introduced post-Beta 1.0.
 * - TODO: Add test for non-mesh node material override error propagation once the native layer
 *   gracefully translates invalid operations to catchable Java exceptions rather than hard aborts.
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
@XrDeviceTest
@RequiresSpatialApi(SpatialApiVersions.SPATIAL_API_V4)
class SpatialGltfModelTest {
    @get:Rule val composeTestRule = createXrComposeRule()

    @Before
    fun setUp() {
        composeTestRule.requestFullSpace()
    }

    /**
     * Helper function that sets up a [Subspace] composable with a [SpatialGltfModel] and waits
     * until the model transitions to a terminal state ([SpatialGltfModelStatus.Loaded] or
     * [SpatialGltfModelStatus.Failed]).
     */
    private fun setGltfModelContentAndWait(
        source: SpatialGltfModelSource = SpatialGltfModelSource.fromPath(DEFAULT_MODEL_PATH),
        childContent: (@Composable @SubspaceComposable () -> Unit)? = null,
    ): SpatialGltfModelState {
        var state: SpatialGltfModelState? = null

        composeTestRule.setContent {
            assertThat(LocalSpatialConfiguration.current.hasXrSpatialFeature).isTrue()
            Subspace {
                val rememberedState = rememberSpatialGltfModelState(source = source)
                state = rememberedState
                if (childContent != null) {
                    SpatialGltfModel(
                        state = rememberedState,
                        modifier = SubspaceModifier.testTag(TAG_GLTF_MODEL),
                    ) {
                        childContent()
                    }
                } else {
                    SpatialGltfModel(
                        state = rememberedState,
                        modifier = SubspaceModifier.testTag(TAG_GLTF_MODEL),
                    )
                }
            }
        }

        composeTestRule.waitUntil(timeoutMillis = TIMEOUT_MILLIS) {
            val currentState = state
            currentState != null &&
                (currentState.status is SpatialGltfModelStatus.Loaded ||
                    currentState.status is SpatialGltfModelStatus.Failed)
        }

        assertThat(composeTestRule.sessionRule.session.scene.spatialCapabilities)
            .containsAtLeast(
                SpatialCapability.SPATIAL_UI,
                SpatialCapability.SPATIAL_3D_CONTENT,
            )

        return checkNotNull(state)
    }

    /**
     * Verifies that a glTF asset loads and renders successfully in the Subspace from an asset path.
     */
    @Test
    fun spatialGltfModel_fromPath_loadsSuccessfully() {
        val state = setGltfModelContentAndWait()
        assertThat(state.status).isEqualTo(SpatialGltfModelStatus.Loaded)
        composeTestRule.onSubspaceNodeWithTag(TAG_GLTF_MODEL).assertExists()
    }

    /** Verifies that a binary glTF (.glb) model loads successfully from a [Uri]. */
    @Test
    fun spatialGltfModel_fromUri_loadsSuccessfully() {
        val state =
            setGltfModelContentAndWait(
                source = SpatialGltfModelSource.fromUri(Uri.parse("models/xyzArrows.glb"))
            )
        assertThat(state.status).isEqualTo(SpatialGltfModelStatus.Loaded)
        composeTestRule.onSubspaceNodeWithTag(TAG_GLTF_MODEL).assertExists()
    }

    /** Verifies that loading from a non-existent [Uri] transitions gracefully to Failed. */
    @Test
    fun spatialGltfModel_fromNonExistentUri_failsGracefully() {
        val state =
            setGltfModelContentAndWait(
                source = SpatialGltfModelSource.fromUri(Uri.parse("models/non_existent_model.glb"))
            )
        assertThat(state.status).isInstanceOf(SpatialGltfModelStatus.Failed::class.java)
    }

    /**
     * Verifies that loading via [SpatialGltfModelSource.fromResource] transitions gracefully to
     * [SpatialGltfModelStatus.Failed].
     */
    @Test
    fun spatialGltfModel_fromResource_failsGracefully() {
        val state =
            setGltfModelContentAndWait(
                source =
                    SpatialGltfModelSource.fromResource(
                        composeTestRule.activity,
                        android.R.drawable.ic_menu_camera,
                    )
            )
        assertThat(state.status).isInstanceOf(SpatialGltfModelStatus.Failed::class.java)
    }

    /** Verifies that glTF nodes can be inspected once the asset is loaded. */
    @Test
    fun spatialGltfModel_nodesAreAccessible() {
        val state = setGltfModelContentAndWait()
        assertThat(state.status).isEqualTo(SpatialGltfModelStatus.Loaded)

        val nodes = checkNotNull(state.nodes)
        assertThat(nodes).isNotEmpty()

        val nodeNames = nodes.mapNotNull { it.name }
        assertThat(nodeNames).contains("Dragon")
    }

    /** Verifies that a node's local transform and scale can be updated programmatically. */
    @Test
    fun spatialGltfModel_nodeTransformCanBeModified() {
        val state = setGltfModelContentAndWait()
        assertThat(state.status).isEqualTo(SpatialGltfModelStatus.Loaded)

        val dragonNode = state.nodes?.firstOrNull { it.name == "Dragon" }
        assertThat(dragonNode).isNotNull()

        val targetPose = Pose(translation = Vector3(1.0f, 2.0f, 3.0f))
        val targetScale = Vector3(2.0f, 2.0f, 2.0f)

        var readPose: Pose? = null
        var readScale: Vector3? = null

        composeTestRule.runOnUiThread {
            dragonNode!!.localPose = targetPose
            dragonNode!!.localScale = targetScale
            readPose = dragonNode!!.localPose
            readScale = dragonNode!!.localScale
        }
        composeTestRule.waitForIdle()

        val translation = checkNotNull(readPose?.translation)
        val scale = checkNotNull(readScale)

        assertThat(translation.x).isWithin(0.01f).of(1.0f)
        assertThat(translation.y).isWithin(0.01f).of(2.0f)
        assertThat(translation.z).isWithin(0.01f).of(3.0f)

        assertThat(scale.x).isWithin(0.01f).of(2.0f)
        assertThat(scale.y).isWithin(0.01f).of(2.0f)
        assertThat(scale.z).isWithin(0.01f).of(2.0f)
    }

    /** Verifies applying and clearing material overrides on a mesh node. */
    @Test
    fun spatialGltfModel_materialOverrideCanBeAppliedAndCleared() {
        val state = setGltfModelContentAndWait()
        assertThat(state.status).isEqualTo(SpatialGltfModelStatus.Loaded)
        composeTestRule.onSubspaceNodeWithTag(TAG_GLTF_MODEL).assertExists()
        val dragonNode = checkNotNull(state.nodes?.firstOrNull { it.name == "Dragon" })

        composeTestRule.sessionRule.onMainThread {
            KhronosPbrMaterial.create(session, AlphaMode.OPAQUE).use { material ->
                material.setMetallicFactor(1.0f)
                material.setRoughnessFactor(0.0f)

                // Apply override
                dragonNode.setMaterialOverride(material, 0)

                // Clear override
                dragonNode.clearMaterialOverride(0)
            }
        }
        composeTestRule.waitForIdle()
    }

    /** Verifies that child spatial content placed inside SpatialGltfModel is mounted. */
    @Test
    fun spatialGltfModel_rendersChildSpatialContent() {
        val state =
            setGltfModelContentAndWait(
                childContent = {
                    SpatialPanel(
                        modifier =
                            SubspaceModifier.width(200.dp)
                                .height(120.dp)
                                .offset(x = 50.dp, y = (-40).dp, z = 30.dp)
                                .testTag(TAG_CHILD_PANEL)
                    ) {
                        Text("Child Spatial Panel")
                    }
                }
            )

        assertThat(state.status).isEqualTo(SpatialGltfModelStatus.Loaded)
        composeTestRule.onNodeWithText("Child Spatial Panel").assertIsDisplayed()
        val modelNode =
            composeTestRule
                .onSubspaceNodeWithTag(TAG_GLTF_MODEL)
                .assertExists()
                .fetchSemanticsNode()
        val childNode =
            composeTestRule
                .onSubspaceNodeWithTag(TAG_CHILD_PANEL)
                .assertExists()
                .assertWidthIsEqualTo(200.dp, tolerance = 1.dp)
                .assertHeightIsEqualTo(120.dp, tolerance = 1.dp)
                .fetchSemanticsNode()
        with(childNode.density) {
            val relativeOffset = childNode.poseInRoot.translation - modelNode.poseInRoot.translation
            relativeOffset.x.toDp().assertIsEqualTo(50.dp, "child x offset", 1.dp)
            relativeOffset.y.toDp().assertIsEqualTo((-40).dp, "child y offset", 1.dp)
            relativeOffset.z.toDp().assertIsEqualTo(30.dp, "child z offset", 1.dp)
        }
    }

    private companion object {
        val DEFAULT_MODEL_PATH: Path = Paths.get("models", "Dragon_Evolved.gltf")
        const val TIMEOUT_MILLIS: Long = 5_000L
        const val TAG_GLTF_MODEL = "spatialGltfModel"
        const val TAG_CHILD_PANEL = "childSpatialPanel"
    }
}
