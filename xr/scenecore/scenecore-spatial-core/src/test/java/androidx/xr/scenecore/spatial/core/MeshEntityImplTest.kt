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

package androidx.xr.scenecore.spatial.core

import android.app.Activity
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.runtime.GeometryAffordanceState
import androidx.xr.scenecore.runtime.InputEventListener
import androidx.xr.scenecore.runtime.MaterialResource
import androidx.xr.scenecore.runtime.MeshFeature
import androidx.xr.scenecore.runtime.NodeHolder
import androidx.xr.scenecore.runtime.impl.PerceptionSpaceScenePoseImpl
import androidx.xr.scenecore.testing.FakeScheduledExecutorService
import com.android.extensions.xr.ShadowXrExtensions
import com.android.extensions.xr.node.Node
import com.android.extensions.xr.node.ShadowInputEvent
import com.android.extensions.xr.node.Vec3
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class MeshEntityImplTest : AndroidXrEntityImplTest() {
    override val xrExtensions = SpatialCoreXrExtensionsHolderProvider.extensionsLegacy
    override val sceneNodeRegistry = SceneNodeRegistry()
    override val fakeExecutor = FakeScheduledExecutorService()
    private lateinit var activitySpace: ActivitySpaceImpl
    private lateinit var meshEntityImpl: MeshEntityImpl
    private val mockMeshFeature: MeshFeature = mock<MeshFeature>()

    override lateinit var activity: Activity

    override fun createEntity(node: Node): AndroidXrEntity {
        return MeshEntityImpl(
            activity,
            mockMeshFeature,
            null,
            xrExtensions,
            sceneNodeRegistry,
            fakeExecutor,
        )
    }

    @Before
    fun setUp() {
        val activityController = Robolectric.buildActivity(Activity::class.java)
        activity = activityController.create().start().get()

        assertThat(xrExtensions).isNotNull()

        ShadowXrExtensions.extract(xrExtensions)
            .setOpenXrWorldSpaceType(OPEN_XR_REFERENCE_SPACE_TYPE)

        val taskNode = xrExtensions.createNode()
        activitySpace =
            ActivitySpaceImpl(
                taskNode,
                activity,
                xrExtensions,
                sceneNodeRegistry,
                { xrExtensions.getSpatialState(activity) },
                fakeExecutor,
            )
        sceneNodeRegistry.addSystemSpaceScenePose(PerceptionSpaceScenePoseImpl(activitySpace))

        meshEntityImpl = createMeshEntity(activity)
    }

    @After
    fun tearDown() {
        if (::meshEntityImpl.isInitialized) {
            meshEntityImpl.dispose()
        }
    }

    private fun createMeshEntity(activity: Activity): MeshEntityImpl {
        val nodeHolder = NodeHolder<Node>(xrExtensions.createNode(), Node::class.java)
        whenever(mockMeshFeature.getNodeHolder()).thenReturn(nodeHolder)

        return MeshEntityImpl(
            activity,
            mockMeshFeature,
            activitySpace,
            xrExtensions,
            sceneNodeRegistry,
            fakeExecutor,
        )
    }

    @Test
    fun dispose_featureDisposed() {
        meshEntityImpl.dispose()

        verify(mockMeshFeature).dispose()
    }

    @Test
    fun setMaterial_delegatesToMeshFeature() {
        val material: MaterialResource = mock()
        val subsetIndex = 0

        meshEntityImpl.setMaterial(material, subsetIndex)

        verify(mockMeshFeature).setMaterial(material, subsetIndex)
    }

    @Test
    fun recommendedAffordanceScale_defaultsToEntityScale() {
        assertThat(meshEntityImpl.recommendedAffordanceScale).isEqualTo(meshEntityImpl.getScale())
    }

    @Test
    fun setRecommendedAffordanceScale_updatesValueWithoutChangingEntityScale() {
        val entityScale = meshEntityImpl.getScale()
        val recommendedScale = Vector3(2f, 3f, 4f)

        meshEntityImpl.recommendedAffordanceScale = recommendedScale

        assertThat(meshEntityImpl.recommendedAffordanceScale).isEqualTo(recommendedScale)
        assertThat(meshEntityImpl.getScale()).isEqualTo(entityScale)
    }

    @Test
    fun recommendedAffordanceRotation_defaultsToIdentity() {
        assertThat(meshEntityImpl.recommendedAffordanceRotation).isEqualTo(Quaternion.Identity)
    }

    @Test
    fun handleGeometryInputEvent_queuedEvents_eachListenerCallSeesItsOwnSnapshot() {
        val firstScale = Vector3(2f, 2f, 2f)
        val secondScale = Vector3(3f, 3f, 3f)
        val firstRotation = Quaternion.fromAxisAngle(Vector3.Up, 45f)
        val secondRotation = Quaternion.fromAxisAngle(Vector3.Up, 90f)
        val observed = mutableListOf<Triple<GeometryAffordanceState, Vector3, Quaternion>>()
        meshEntityImpl.addInputEventListener(
            fakeExecutor,
            InputEventListener {
                observed.add(
                    Triple(
                        meshEntityImpl.affordanceState,
                        meshEntityImpl.recommendedAffordanceScale,
                        meshEntityImpl.recommendedAffordanceRotation,
                    )
                )
            },
        )
        val inputEvent = ShadowInputEvent.create(Vec3(0f, 0f, 0f), Vec3(0f, 0f, -1f))

        // Both events are queued before the executor runs, as with rapid dual-hand input.
        meshEntityImpl.handleGeometryInputEvent(
            inputEvent,
            GeometryAffordanceState.ROTATION,
            firstScale,
            firstRotation,
        )
        meshEntityImpl.handleGeometryInputEvent(
            inputEvent,
            GeometryAffordanceState.TWO_HANDED_SCALE,
            secondScale,
            secondRotation,
        )
        fakeExecutor.runAll()

        assertThat(observed)
            .containsExactly(
                Triple(GeometryAffordanceState.ROTATION, firstScale, firstRotation),
                Triple(GeometryAffordanceState.TWO_HANDED_SCALE, secondScale, secondRotation),
            )
            .inOrder()
        assertThat(meshEntityImpl.getPose()).isEqualTo(Pose.Identity)
    }

    @Test
    fun handleGeometryInputEvent_withoutInputListener_doesNotQueueSnapshot() {
        fakeExecutor.runAll()

        meshEntityImpl.handleGeometryInputEvent(
            ShadowInputEvent.create(Vec3(0f, 0f, 0f), Vec3(0f, 0f, -1f)),
            GeometryAffordanceState.TRANSLATION,
            Vector3(2f, 2f, 2f),
            Quaternion.Identity,
        )

        assertThat(fakeExecutor.hasNext()).isFalse()
        assertThat(meshEntityImpl.affordanceState).isEqualTo(GeometryAffordanceState.NONE)
    }

    companion object {
        private const val OPEN_XR_REFERENCE_SPACE_TYPE = 1
    }
}
