/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.xr.scenecore.spatial.rendering

import android.app.Activity
import androidx.concurrent.futures.ResolvableFuture
import androidx.xr.runtime.math.BoundingBox
import androidx.xr.runtime.math.Matrix4
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.runtime.testing.math.assertRotation
import androidx.xr.scenecore.runtime.GeometryAffordanceState
import androidx.xr.scenecore.runtime.GltfFeature
import androidx.xr.scenecore.runtime.InputEventListener
import androidx.xr.scenecore.runtime.MaterialResource
import androidx.xr.scenecore.runtime.ReformAffordanceFlag
import androidx.xr.scenecore.spatial.core.AndroidXrEntity
import androidx.xr.scenecore.spatial.core.SpatialSceneRuntime
import androidx.xr.scenecore.spatial.rendering.impress.FakeImpressApiImpl
import androidx.xr.scenecore.spatial.rendering.impress.GltfModel
import androidx.xr.scenecore.spatial.rendering.impress.ImpressApi
import androidx.xr.scenecore.spatial.rendering.impress.ImpressNode
import androidx.xr.scenecore.spatial.rendering.impress.WaterMaterial
import androidx.xr.scenecore.testing.FakeScheduledExecutorService
import com.android.extensions.xr.ShadowXrExtensions
import com.android.extensions.xr.XrExtensions
import com.android.extensions.xr.node.Node
import com.android.extensions.xr.node.ShadowInputEvent
import com.android.extensions.xr.node.ShadowNode
import com.android.extensions.xr.node.Vec3
import com.google.androidxr.splitengine.SplitEngineSubspaceManager
import com.google.androidxr.splitengine.SubspaceNode
import com.google.ar.imp.view.splitengine.ImpSplitEngineRenderer
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.ExecutionException
import java.util.function.Consumer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class GltfFeatureImplTest {
    private val xrExtensions = XrExtensions()
    private val executor = FakeScheduledExecutorService()
    private val mockImpressApi = mock(ImpressApi::class.java)
    private val fakeImpressApi = FakeImpressApiImpl()
    private val splitEngineSubspaceManager = mock(SplitEngineSubspaceManager::class.java)
    private val mockRenderer = mock(ImpSplitEngineRenderer::class.java)
    private lateinit var modelImpressNode: ImpressNode

    private val subspaceNode: Node = xrExtensions.createNode()
    private val expectedSubspace = SubspaceNode(SUBSPACE_ID, subspaceNode)

    private lateinit var gltfFeature: GltfFeature
    private lateinit var testDispatcher: TestDispatcher
    private lateinit var testScope: TestScope

    @OptIn(ExperimentalCoroutinesApi::class)
    @Before
    @Throws(ExecutionException::class, InterruptedException::class)
    fun setUp() {
        `when`(splitEngineSubspaceManager.createSubspace(anyString(), anyInt()))
            .thenReturn(expectedSubspace)

        assertThat(xrExtensions).isNotNull()
        ShadowXrExtensions.extract(xrExtensions)
            .setOpenXrWorldSpaceType(OPEN_XR_REFERENCE_SPACE_TYPE)
        gltfFeature = createGltfFeature()
        testDispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(testDispatcher)
        testScope = TestScope(testDispatcher)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @After
    fun tearDown() {
        gltfFeature.dispose()
        Dispatchers.resetMain()
    }

    @Throws(ExecutionException::class, InterruptedException::class)
    private fun createGltfFeature(): GltfFeature {
        val model: GltfModel = runBlocking { fakeImpressApi.loadGltfAsset("FakeGltfAsset.glb") }
        val modelToken = model.nativeHandle
        modelImpressNode = fakeImpressApi.instanceGltfModel(modelToken)
        `when`(mockImpressApi.createImpressNode()).thenReturn(fakeImpressApi.createImpressNode())
        `when`(mockImpressApi.instanceGltfModel(modelToken)).thenReturn(modelImpressNode)
        `when`(mockImpressApi.getGltfModelBoundingBox(modelImpressNode))
            .thenReturn(fakeImpressApi.getGltfModelBoundingBox(modelImpressNode))
        `when`(mockImpressApi.getImpressNodeChildCount(anyNotNull())).thenAnswer {
            fakeImpressApi.getImpressNodeChildCount(it.getArgument(0))
        }
        `when`(mockImpressApi.getImpressNodeChildAt(anyNotNull(), anyInt())).thenAnswer {
            fakeImpressApi.getImpressNodeChildAt(it.getArgument(0), it.getArgument(1))
        }
        `when`(mockImpressApi.getImpressNodeName(anyNotNull())).thenAnswer {
            fakeImpressApi.getImpressNodeName(it.getArgument(0))
        }

        return GltfFeatureImpl(
            model,
            mockImpressApi,
            splitEngineSubspaceManager,
            xrExtensions,
            mockRenderer,
        )
    }

    @Throws(ExecutionException::class, InterruptedException::class)
    private fun createWaterMaterial(isAlphaMapVersion: Boolean): MaterialResource {
        val materialResourceFuture = ResolvableFuture.create<MaterialResource>()
        val material: WaterMaterial = runBlocking {
            fakeImpressApi.createWaterMaterial(isAlphaMapVersion)
        }

        materialResourceFuture.set(material)

        return materialResourceFuture.get()
    }

    @Test
    fun addOnBoundsUpdateListener_setsFrameListener() {
        val listener = Consumer<BoundingBox> {}
        gltfFeature.addOnBoundsUpdateListener(listener)
        verify(mockRenderer).frameListener = Mockito.any()
    }

    @Test
    fun removeOnBoundsUpdateListener_clearsFrameListener() {
        val listener = Consumer<BoundingBox> {}
        gltfFeature.addOnBoundsUpdateListener(listener)
        gltfFeature.removeOnBoundsUpdateListener(listener)
        verify(mockRenderer).frameListener = null
    }

    @Test
    @Throws(Exception::class)
    fun dispose_clearsOverridesAndDeletesSubspace() {
        val childNode = fakeImpressApi.createImpressNode()
        fakeImpressApi.setImpressNodeParent(childNode, modelImpressNode)
        val nodeFeature = gltfFeature.nodes.first()
        val material = createWaterMaterial(false)
        nodeFeature.setMaterialOverride(material, 0)

        gltfFeature.dispose()

        verify(mockImpressApi, atLeastOnce())
            .clearGltfModelNodeMaterialOverride(eq(childNode) ?: childNode, anyInt())
        verify(splitEngineSubspaceManager).deleteSubspace(SUBSPACE_ID)
        verify(mockRenderer).frameListener = null
    }

    @Test
    fun nodes_returnsFlattenedListOfNodesFromImpress() {
        val node1 = fakeImpressApi.createImpressNode()
        val node2 = fakeImpressApi.createImpressNode()
        fakeImpressApi.setImpressNodeParent(node1, modelImpressNode)
        fakeImpressApi.setImpressNodeParent(node2, modelImpressNode)

        val resultNodes = gltfFeature.nodes

        assertThat(resultNodes).hasSize(2)
    }

    @Test
    fun setReformAffordanceEnabled_disablingLastFlagStopsListeningAndResetsAffordanceState() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().start().get()
        val spatialRuntime = SpatialSceneRuntime.create(activity, executor)
        val entity =
            spatialRuntime.createGltfEntity(
                gltfFeature,
                Pose.Identity,
                spatialRuntime.activitySpace,
            )

        gltfFeature.setReformAffordanceEnabled(entity, true, ReformAffordanceFlag.MOVABLE)
        gltfFeature.setReformAffordanceEnabled(entity, true, ReformAffordanceFlag.RESIZABLE)
        assertThat(ShadowNode.extract(subspaceNode).inputListener).isNotNull()

        entity.affordanceState = GeometryAffordanceState.TRANSLATION

        // Disabling one flag while another remains enabled keeps listening and preserves state.
        gltfFeature.setReformAffordanceEnabled(entity, false, ReformAffordanceFlag.MOVABLE)
        assertThat(ShadowNode.extract(subspaceNode).inputListener).isNotNull()
        assertThat(entity.affordanceState).isEqualTo(GeometryAffordanceState.TRANSLATION)

        // A snapshot still queued when the last flag is disabled doesn't override the reset.
        // Snapshots are only queued while the entity has an input listener.
        entity.addInputEventListener(executor, InputEventListener {})
        (entity as AndroidXrEntity).handleGeometryInputEvent(
            ShadowInputEvent.create(Vec3(0f, 0f, 0f), Vec3(0f, 0f, -1f)),
            GeometryAffordanceState.TRANSLATION,
            Vector3.One,
            Quaternion.Identity,
        )

        // Disabling the last enabled flag stops listening for input and resets state to NONE.
        gltfFeature.setReformAffordanceEnabled(entity, false, ReformAffordanceFlag.RESIZABLE)
        executor.runAll()
        assertThat(ShadowNode.extract(subspaceNode).inputListener).isNull()
        assertThat(entity.affordanceState).isEqualTo(GeometryAffordanceState.NONE)
    }

    @Test
    fun setReformAffordanceEnabled_forwardsRecommendedAffordanceRotationOnInputEvent() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().start().get()
        val spatialRuntime = SpatialSceneRuntime.create(activity, executor)
        val entity =
            spatialRuntime.createGltfEntity(
                gltfFeature,
                Pose.Identity,
                spatialRuntime.activitySpace,
            )
        val expectedRotation = Quaternion.fromAxisAngle(Vector3.Up, 60f)
        val expectedScale = Vector3(1.5f, 1.5f, 1.5f)
        `when`(mockImpressApi.getReformAffordanceState(modelImpressNode)).thenReturn(3) // ROTATION
        `when`(mockImpressApi.getRecommendedAffordanceTransform(modelImpressNode))
            .thenReturn(Matrix4.fromTrs(Vector3.Zero, expectedRotation, expectedScale))

        var listenerObservedRotation: Quaternion? = null
        entity.addInputEventListener(
            executor,
            InputEventListener { listenerObservedRotation = entity.recommendedAffordanceRotation },
        )

        gltfFeature.setReformAffordanceEnabled(entity, true, ReformAffordanceFlag.ROTATABLE)
        val shadowSubspaceNode = ShadowNode.extract(subspaceNode)
        val xrInputEvent = ShadowInputEvent.create(Vec3(0f, 0f, 0f), Vec3(0f, 0f, -1f))
        shadowSubspaceNode.inputExecutor.execute {
            shadowSubspaceNode.inputListener.accept(xrInputEvent)
        }
        executor.runAll()

        verify(splitEngineSubspaceManager).forwardInputEvent(anyNotNull(), eq(SUBSPACE_ID))
        assertThat(entity.affordanceState).isEqualTo(GeometryAffordanceState.ROTATION)
        assertRotation(entity.recommendedAffordanceRotation, expectedRotation)
        assertRotation(checkNotNull(listenerObservedRotation), expectedRotation)
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyNotNull(): T {
        val mockitoAny = any<T>()
        return mockitoAny ?: (null as T)
    }

    companion object {
        private const val OPEN_XR_REFERENCE_SPACE_TYPE = 1
        private const val SUBSPACE_ID = 5
    }
}
