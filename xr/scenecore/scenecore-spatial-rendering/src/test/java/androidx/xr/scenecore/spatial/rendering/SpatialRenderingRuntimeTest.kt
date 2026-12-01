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

@file:Suppress("DEPRECATION")

package androidx.xr.scenecore.spatial.rendering

import android.app.Activity
import android.net.Uri
import android.widget.FrameLayout
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.scenecore.runtime.GltfEntity
import androidx.xr.scenecore.runtime.MaterialResource
import androidx.xr.scenecore.runtime.RenderingEntityFactory
import androidx.xr.scenecore.runtime.RenderingRuntime
import androidx.xr.scenecore.runtime.SceneRuntime
import androidx.xr.scenecore.runtime.SurfaceEntity
import androidx.xr.scenecore.runtime.TextureResource
import androidx.xr.scenecore.runtime.XrExtensionsHolder
import androidx.xr.scenecore.spatial.core.SceneNodeRegistry
import androidx.xr.scenecore.spatial.core.SpatialSceneRuntime
import androidx.xr.scenecore.spatial.rendering.impress.ExrImage
import androidx.xr.scenecore.spatial.rendering.impress.FakeImpressApiImpl
import androidx.xr.scenecore.spatial.rendering.impress.GltfModel
import androidx.xr.scenecore.spatial.rendering.impress.ImpressApi
import androidx.xr.scenecore.spatial.rendering.impress.ImpressNode
import androidx.xr.scenecore.spatial.rendering.impress.Material
import androidx.xr.scenecore.spatial.rendering.impress.Texture
import androidx.xr.scenecore.testing.FakeScheduledExecutorService
import androidx.xr.scenecore.testing.FakeXrExtensionsHolderProvider
import com.android.extensions.xr.ShadowXrExtensions
import com.android.extensions.xr.XrExtensions
import com.google.androidxr.splitengine.SplitEngineSubspaceManager
import com.google.ar.imp.view.splitengine.ImpSplitEngineRenderer
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.MockitoJUnit
import org.mockito.junit.MockitoRule
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Tests for [SpatialRenderingRuntime]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
// TODO: b/441552980 - add unit tests for gltf animations
class SpatialRenderingRuntimeTest {

    // Use @JvmField for rules to avoid needing a getter
    @Rule @JvmField val mockitoRule: MockitoRule = MockitoJUnit.rule()

    private lateinit var sceneRuntime: SceneRuntime
    private lateinit var renderingRuntime: RenderingRuntime
    private lateinit var spatialRenderingRuntime: SpatialRenderingRuntime
    private lateinit var renderingEntityFactory: RenderingEntityFactory
    private lateinit var activity: Activity

    private val fakeExecutor = FakeScheduledExecutorService()
    private val fakeImpressApi = FakeImpressApiImpl()
    private val recordingImpressApi = RecordingImpressApi(fakeImpressApi)

    @Mock private lateinit var splitEngineSubspaceManager: SplitEngineSubspaceManager
    @Mock private lateinit var splitEngineRenderer: ImpSplitEngineRenderer

    private var xrExtensions = initXrExtensions()

    private var modelImpressNode: ImpressNode? = null

    companion object {
        private const val OPEN_XR_REFERENCE_SPACE_TYPE = 1
    }

    fun initXrExtensions(): XrExtensions {
        val ext = XrExtensions()
        FakeXrExtensionsHolderProvider.fakeHolderLegacy =
            XrExtensionsHolder(ext, XrExtensions::class.java)
        return ext
    }

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).create().start().get()
        activity.setContentView(FrameLayout(activity))
        ShadowXrExtensions.extract(xrExtensions)
            .setOpenXrWorldSpaceType(OPEN_XR_REFERENCE_SPACE_TYPE)
        sceneRuntime =
            SpatialSceneRuntime.create(activity, fakeExecutor, xrExtensions, SceneNodeRegistry())

        assertThat(sceneRuntime).isNotNull()

        spatialRenderingRuntime =
            SpatialRenderingRuntime.create(
                sceneRuntime,
                activity,
                recordingImpressApi,
                splitEngineSubspaceManager,
                splitEngineRenderer,
            )
        renderingRuntime = spatialRenderingRuntime
        renderingEntityFactory = sceneRuntime as RenderingEntityFactory
    }

    @After
    fun tearDown() {
        // Dispose the runtime between test cases to clean up lingering references.
        try {
            renderingRuntime.destroy()
            sceneRuntime.destroy()
        } catch (e: Exception) {
            // Tests which already call dispose will cause a NPE here due to Activity being null
            // when detaching from the scene.
        }
    }

    private fun createGltfEntity(
        pose: Pose = Pose(),
        impressApi: ImpressApi = fakeImpressApi,
    ): GltfEntity {
        var feature: GltfFeatureImpl? = null

        runBlocking {
            val gltfModel = renderingRuntime.loadGltfByAssetName("FakeAsset.glb")

            assertThat(gltfModel).isNotNull()

            if (impressApi == fakeImpressApi) {
                val modelToken = (gltfModel as GltfModel).nativeHandle
                modelImpressNode = fakeImpressApi.instanceGltfModel(modelToken)
            } else {
                val modelToken = (gltfModel as GltfModel).nativeHandle
                modelImpressNode = fakeImpressApi.instanceGltfModel(modelToken)
                `when`(impressApi.createImpressNode())
                    .thenReturn(fakeImpressApi.createImpressNode())
                `when`(impressApi.instanceGltfModel(modelToken)).thenReturn(modelImpressNode)
                `when`(impressApi.getGltfModelBoundingBox(modelImpressNode!!))
                    .thenReturn(fakeImpressApi.getGltfModelBoundingBox(modelImpressNode!!))
            }

            feature =
                GltfFeatureImpl(
                    gltfModel,
                    impressApi,
                    splitEngineSubspaceManager,
                    xrExtensions,
                    splitEngineRenderer,
                )
        }

        return renderingEntityFactory.createGltfEntity(feature!!, pose, sceneRuntime.activitySpace)
    }

    private fun loadTexture(): TextureResource {
        var texture: TextureResource? = null
        runBlocking {
            texture = renderingRuntime.loadTexture("FakeTexture.png")

            assertThat(texture).isNotNull()
        }
        return texture!!
    }

    private fun createWaterMaterial(): MaterialResource {
        var material: MaterialResource? = null
        runBlocking {
            material = renderingRuntime.createWaterMaterial(/* isAlphaMapVersion= */ false)

            assertThat(material).isNotNull()
        }
        return material!!
    }

    @Test
    fun loadExrImageByAssetName_returnsModel() {
        runBlocking {
            val image = renderingRuntime.loadExrImageByAssetName("FakeAsset.zip")
            val imageImpl = image as ExrImage

            assertThat(image).isNotNull()
            assertThat(imageImpl).isNotNull()

            val token = imageImpl.nativeHandle

            assertThat(token).isEqualTo(1)
        }
    }

    @Test
    @Suppress("DEPRECATION")
    fun loadExrImageByByteArray_returnsModel() {
        runBlocking {
            val image =
                renderingRuntime.loadExrImageByByteArray(byteArrayOf(1, 2, 3), "FakeAsset.zip")
            val imageImpl = image as ExrImage

            assertThat(image).isNotNull()
            assertThat(imageImpl).isNotNull()

            val token = imageImpl.nativeHandle

            assertThat(token).isEqualTo(1)
        }
    }

    @Test
    @Suppress("DEPRECATION")
    fun loadGltfByByteArray_returnsModel() {
        val model = runBlocking {
            renderingRuntime.loadGltfByByteArray(byteArrayOf(1, 2, 3), "FakeAsset.glb")
        }
        assertThat(model).isNotNull()

        val modelImpl = model as GltfModel
        assertThat(modelImpl).isNotNull()
        val token = modelImpl.nativeHandle
        assertThat(token).isEqualTo(1)
    }

    @Test
    fun loadExrImageByByteArray_withoutKeyOffMainThread_throwsIllegalStateException() {
        val assetData = byteArrayOf(1, 2, 3)

        val exception =
            assertFailsWith<IllegalStateException> {
                runBlocking(Dispatchers.Default) {
                    renderingRuntime.loadExrImageByByteArray(assetData)
                }
            }

        assertThat(exception).hasMessageThat().contains("main thread")
        assertThat(recordingImpressApi.imageBasedLightingByteArrayLoads).isEmpty()
    }

    @Test
    fun loadExrImageByByteArray_withoutKey_passesDataAndGeneratedKeyToImpress() {
        val assetData = byteArrayOf(1, 2, 3)

        runBlocking { renderingRuntime.loadExrImageByByteArray(assetData) }

        val (data, key) = recordingImpressApi.imageBasedLightingByteArrayLoads.single()
        assertThat(data).isSameInstanceAs(assetData)
        assertThat(key).startsWith("jxr-bytes:")
        assertThat(key).doesNotContain("/")
        assertThat(key).doesNotContain(".")
    }

    @Test
    fun loadExrImageByByteArray_withSameData_passesNewKeyEachCall() {
        val assetData = byteArrayOf(1, 2, 3)

        runBlocking { renderingRuntime.loadExrImageByByteArray(assetData) }
        runBlocking { renderingRuntime.loadExrImageByByteArray(assetData) }

        val loads = recordingImpressApi.imageBasedLightingByteArrayLoads
        assertThat(loads).hasSize(2)
        assertThat(loads[1].second).isNotEqualTo(loads[0].second)
    }

    @Test
    @Suppress("DEPRECATION")
    fun loadExrImageByByteArray_withReservedKeyPrefix_throwsIllegalArgumentException() {
        val assetData = byteArrayOf(1, 2, 3)

        assertFailsWith<IllegalArgumentException> {
            runBlocking { renderingRuntime.loadExrImageByByteArray(assetData, "jxr-bytes:1") }
        }
        assertThat(recordingImpressApi.imageBasedLightingByteArrayLoads).isEmpty()
    }

    @Test
    fun loadGltfByByteArray_withoutKeyOffMainThread_throwsIllegalStateException() {
        val assetData = byteArrayOf(1, 2, 3)

        val exception =
            assertFailsWith<IllegalStateException> {
                runBlocking(Dispatchers.Default) { renderingRuntime.loadGltfByByteArray(assetData) }
            }

        assertThat(exception).hasMessageThat().contains("main thread")
        assertThat(recordingImpressApi.gltfByteArrayLoads).isEmpty()
    }

    @Test
    fun loadGltfByByteArray_withoutKey_passesDataAndGeneratedKeyToImpress() {
        val assetData = byteArrayOf(1, 2, 3)

        runBlocking { renderingRuntime.loadGltfByByteArray(assetData) }

        val (data, key) = recordingImpressApi.gltfByteArrayLoads.single()
        assertThat(data).isSameInstanceAs(assetData)
        assertThat(key).startsWith("jxr-bytes:")
        assertThat(key).doesNotContain("/")
        assertThat(key).doesNotContain(".")
    }

    @Test
    fun loadGltfByByteArray_withSameData_passesNewKeyEachCall() {
        val assetData = byteArrayOf(1, 2, 3)

        runBlocking { renderingRuntime.loadGltfByByteArray(assetData) }
        runBlocking { renderingRuntime.loadGltfByByteArray(assetData) }

        val loads = recordingImpressApi.gltfByteArrayLoads
        assertThat(loads).hasSize(2)
        assertThat(loads[1].second).isNotEqualTo(loads[0].second)
    }

    @Test
    @Suppress("DEPRECATION")
    fun loadGltfByByteArray_withReservedKeyPrefix_throwsIllegalArgumentException() {
        val assetData = byteArrayOf(1, 2, 3)

        assertFailsWith<IllegalArgumentException> {
            runBlocking { renderingRuntime.loadGltfByByteArray(assetData, "jxr-bytes:1") }
        }
        assertThat(recordingImpressApi.gltfByteArrayLoads).isEmpty()
    }

    @Test
    fun createGltfEntity_returnsEntity() {
        assertThat(createGltfEntity(impressApi = mock(ImpressApi::class.java))).isNotNull()
    }

    @Test
    fun createSurfaceEntity_returnsStereoSurface() {
        val kTestWidth = 14.0f
        val kTestHeight = 28.0f
        val kTestSphereRadius = 7.0f
        val kTestHemisphereRadius = 11.0f

        val surfaceEntityQuad =
            renderingRuntime.createSurfaceEntity(
                SurfaceEntity.StereoMode.SIDE_BY_SIDE,
                SurfaceEntity.MediaBlendingMode.TRANSPARENT,
                Pose(),
                SurfaceEntity.Shape.Quad(FloatSize2d(kTestWidth, kTestHeight)),
                SurfaceEntity.SurfaceProtection.NONE,
                SurfaceEntity.SuperSampling.DEFAULT,
                sceneRuntime.activitySpace,
            )

        assertThat(surfaceEntityQuad).isNotNull()

        val surfaceEntitySphere =
            renderingRuntime.createSurfaceEntity(
                SurfaceEntity.StereoMode.TOP_BOTTOM,
                SurfaceEntity.MediaBlendingMode.TRANSPARENT,
                Pose(),
                SurfaceEntity.Shape.Sphere(kTestSphereRadius),
                SurfaceEntity.SurfaceProtection.NONE,
                SurfaceEntity.SuperSampling.DEFAULT,
                sceneRuntime.activitySpace,
            )

        assertThat(surfaceEntitySphere).isNotNull()

        val surfaceEntityHemisphere =
            renderingRuntime.createSurfaceEntity(
                SurfaceEntity.StereoMode.MONO,
                SurfaceEntity.MediaBlendingMode.TRANSPARENT,
                Pose(),
                SurfaceEntity.Shape.Hemisphere(kTestHemisphereRadius),
                SurfaceEntity.SurfaceProtection.NONE,
                SurfaceEntity.SuperSampling.DEFAULT,
                sceneRuntime.activitySpace,
            )

        assertThat(surfaceEntityHemisphere).isNotNull()
        assertThat(fakeImpressApi.getStereoSurfaceEntities()).hasSize(3)
    }

    @Test
    fun createSurfaceEntity_withOpaqueMediaBlendingMode_appliesMode() {
        val surfaceEntity =
            renderingRuntime.createSurfaceEntity(
                SurfaceEntity.StereoMode.MONO,
                SurfaceEntity.MediaBlendingMode.OPAQUE,
                Pose(),
                SurfaceEntity.Shape.Quad(FloatSize2d(1.0f, 1.0f)),
                SurfaceEntity.SurfaceProtection.NONE,
                SurfaceEntity.SuperSampling.DEFAULT,
                sceneRuntime.activitySpace,
            )

        assertThat(surfaceEntity.mediaBlendingMode)
            .isEqualTo(SurfaceEntity.MediaBlendingMode.OPAQUE)
        assertThat(fakeImpressApi.getStereoSurfaceEntities().values.single().mediaBlendingMode)
            .isEqualTo(ImpressApi.MediaBlendingMode.OPAQUE)
    }

    @Test
    fun surfaceEntity_setMediaBlendingMode_forwardsToImpress() {
        val surfaceEntity =
            renderingRuntime.createSurfaceEntity(
                SurfaceEntity.StereoMode.MONO,
                SurfaceEntity.MediaBlendingMode.OPAQUE,
                Pose(),
                SurfaceEntity.Shape.Quad(FloatSize2d(1.0f, 1.0f)),
                SurfaceEntity.SurfaceProtection.NONE,
                SurfaceEntity.SuperSampling.DEFAULT,
                sceneRuntime.activitySpace,
            )

        surfaceEntity.mediaBlendingMode = SurfaceEntity.MediaBlendingMode.TRANSPARENT

        assertThat(surfaceEntity.mediaBlendingMode)
            .isEqualTo(SurfaceEntity.MediaBlendingMode.TRANSPARENT)
        assertThat(fakeImpressApi.getStereoSurfaceEntities().values.single().mediaBlendingMode)
            .isEqualTo(ImpressApi.MediaBlendingMode.TRANSPARENT)
    }

    @Test
    fun loadTexture_returnsTexture() {
        assertThat(loadTexture()).isNotNull()
    }

    @Test
    fun loadTextureByUri_offMainThread_throwsIllegalStateException() {
        val uri = Uri.parse("https://example.com/texture.png")

        val exception =
            assertFailsWith<IllegalStateException> {
                runBlocking(Dispatchers.Default) { renderingRuntime.loadTextureByUri(uri) }
            }

        assertThat(exception).hasMessageThat().contains("main thread")
        assertThat(recordingImpressApi.texturePathLoads).isEmpty()
    }

    @Test
    fun loadTextureByUri_onMainThread_passesUriStringToImpress() {
        val uri = Uri.parse("https://example.com/texture.png")

        val texture = runBlocking { renderingRuntime.loadTextureByUri(uri) }

        assertThat(recordingImpressApi.texturePathLoads)
            .containsExactly("https://example.com/texture.png")
        assertThat(fakeImpressApi.getTextureImages().values).containsExactly(texture)
    }

    @Test
    fun loadTextureByUri_withUppercaseScheme_passesLowercaseSchemeToImpress() {
        val uri = Uri.parse("HTTPS://example.com/Texture.png")

        runBlocking { renderingRuntime.loadTextureByUri(uri) }

        assertThat(recordingImpressApi.texturePathLoads)
            .containsExactly("https://example.com/Texture.png")
    }

    @Test
    fun loadTextureByByteArray_offMainThread_throwsIllegalStateException() {
        val assetData = byteArrayOf(1, 2, 3)

        val exception =
            assertFailsWith<IllegalStateException> {
                runBlocking(Dispatchers.Default) {
                    renderingRuntime.loadTextureByByteArray(assetData)
                }
            }

        assertThat(exception).hasMessageThat().contains("main thread")
        assertThat(recordingImpressApi.textureByteArrayLoads).isEmpty()
    }

    @Test
    fun loadTextureByByteArray_onMainThread_passesDataAndGeneratedKeyToImpress() {
        val assetData = byteArrayOf(1, 2, 3)

        val texture = runBlocking { renderingRuntime.loadTextureByByteArray(assetData) }

        val (data, key) = recordingImpressApi.textureByteArrayLoads.single()
        assertThat(data).isSameInstanceAs(assetData)
        assertThat(key).startsWith("jxr-bytes:")
        assertThat(key).doesNotContain("/")
        assertThat(key).doesNotContain(".")
        assertThat(fakeImpressApi.getTextureImages().values).containsExactly(texture)
    }

    @Test
    fun loadTextureByByteArray_withSameData_passesNewKeyEachCall() {
        val assetData = byteArrayOf(1, 2, 3)

        runBlocking { renderingRuntime.loadTextureByByteArray(assetData) }
        runBlocking { renderingRuntime.loadTextureByByteArray(assetData) }

        val loads = recordingImpressApi.textureByteArrayLoads
        assertThat(loads).hasSize(2)
        assertThat(loads[1].second).isNotEqualTo(loads[0].second)
    }

    @Test
    fun destroyTexture_removesTexture() {
        val texture = loadTexture() as Texture
        val initialTextureCount = fakeImpressApi.getTextureImages().size

        fakeImpressApi.destroyNativeObject(texture.nativeHandle)

        val finalTextureCount = fakeImpressApi.getTextureImages().size
        assertThat(finalTextureCount).isEqualTo(initialTextureCount - 1)
    }

    @Test
    fun createWaterMaterial_returnsWaterMaterial() {
        assertThat(createWaterMaterial()).isNotNull()
    }

    @Test
    fun createMeshBuffer_returnsMeshBuffer() {
        val meshBuffer =
            renderingRuntime.createMeshBuffer(
                intArrayOf(1),
                intArrayOf(1),
                byteArrayOf(0),
                intArrayOf(0),
                intArrayOf(0),
                10,
                10,
                null,
                null,
                null,
                null,
                0,
                0,
            )
        assertThat(meshBuffer).isNotNull()
        assertThat(meshBuffer)
            .isInstanceOf(androidx.xr.scenecore.spatial.rendering.impress.MeshBuffer::class.java)
    }

    @Test
    fun destroyMeshBuffer_removesMeshBuffer() {
        val meshBuffer =
            renderingRuntime.createMeshBuffer(
                intArrayOf(1),
                intArrayOf(1),
                byteArrayOf(0),
                intArrayOf(0),
                intArrayOf(0),
                10,
                10,
                null,
                null,
                null,
                null,
                0,
                0,
            )
        renderingRuntime.destroyMeshBuffer(meshBuffer)
        // No exception means success, as destroy() is final and calls impressApi.destroyMeshBuffer
    }

    @Test
    fun createCustomMesh_returnsCustomMesh() {
        val meshBuffer =
            renderingRuntime.createMeshBuffer(
                intArrayOf(1),
                intArrayOf(1),
                byteArrayOf(0),
                intArrayOf(0),
                intArrayOf(0),
                10,
                10,
                null,
                null,
                null,
                null,
                0,
                0,
            )
        val customMesh =
            renderingRuntime.createCustomMesh(
                meshBuffer,
                intArrayOf(0),
                intArrayOf(10),
                intArrayOf(1),
                0f,
                0f,
                0f,
                1f,
                1f,
                1f,
            )
        assertThat(customMesh).isNotNull()
        assertThat(customMesh)
            .isInstanceOf(androidx.xr.scenecore.spatial.rendering.impress.CustomMesh::class.java)
    }

    @Test
    fun destroyCustomMesh_removesCustomMesh() {
        val meshBuffer =
            renderingRuntime.createMeshBuffer(
                intArrayOf(1),
                intArrayOf(1),
                byteArrayOf(0),
                intArrayOf(0),
                intArrayOf(0),
                10,
                10,
                null,
                null,
                null,
                null,
                0,
                0,
            )
        val customMesh =
            renderingRuntime.createCustomMesh(
                meshBuffer,
                intArrayOf(0),
                intArrayOf(10),
                intArrayOf(1),
                0f,
                0f,
                0f,
                1f,
                1f,
                1f,
            )
        renderingRuntime.destroyCustomMesh(customMesh)
        // No exception means success
    }

    @Test
    fun destroyWaterMaterial_removesWaterMaterial() {
        val material = createWaterMaterial() as Material
        val initialMaterialCount = fakeImpressApi.getMaterials().size

        fakeImpressApi.destroyNativeObject(material.nativeHandle)

        val finalMaterialCount = fakeImpressApi.getMaterials().size
        assertThat(finalMaterialCount).isEqualTo(initialMaterialCount - 1)
    }

    @Test
    fun setMaterialOverrideGltfEntity_materialOverridesNode() {
        val gltfEntity = createGltfEntity()
        val material = createWaterMaterial()
        val primitiveIndex = 0
        val modelToken = fakeImpressApi.getGltfModels().keys.first()
        val instanceId = fakeImpressApi.getGltfModels()[modelToken]!!.last()
        val rootNode = ImpressNode(instanceId)
        val childNode = fakeImpressApi.createImpressNode()
        fakeImpressApi.setImpressNodeParent(childNode, rootNode)

        gltfEntity.nodes.first().setMaterialOverride(material, primitiveIndex)

        val overriddenNodes =
            fakeImpressApi.getImpressNodes().keys.filter { node ->
                node.nodeMaterialOverrides.containsKey(primitiveIndex) &&
                    node.nodeMaterialOverrides[primitiveIndex]?.type ==
                        FakeImpressApiImpl.MaterialData.Type.WATER
            }
        assertThat(overriddenNodes).hasSize(1)
    }

    @Test
    fun clearMaterialOverrideGltfEntity_clearsMaterialOverride() {
        val gltfEntity = createGltfEntity()
        val material = createWaterMaterial()
        val primitiveIndex = 0
        val modelToken = fakeImpressApi.getGltfModels().keys.first()
        val instanceId = fakeImpressApi.getGltfModels()[modelToken]!!.last()
        val rootNode = ImpressNode(instanceId)
        val childNode = fakeImpressApi.createImpressNode()
        fakeImpressApi.setImpressNodeParent(childNode, rootNode)

        val nodeFeature = gltfEntity.nodes.first()
        nodeFeature.setMaterialOverride(material, primitiveIndex)
        nodeFeature.clearMaterialOverride(primitiveIndex)

        val overriddenNodes =
            fakeImpressApi.getImpressNodes().keys.filter {
                it.nodeMaterialOverrides.containsKey(primitiveIndex)
            }
        assertThat(overriddenNodes).isEmpty()
    }

    @Test
    fun dispose_clearsAllApiResources() = runBlocking {
        renderingRuntime.loadExrImageByAssetName("FakeAsset.zip")
        renderingRuntime.loadGltfByAssetName("FakeAsset.glb")
        createWaterMaterial()
        createGltfEntity()

        fakeExecutor.runAll()

        assertThat(fakeImpressApi.getImageBasedLightingAssets()).isNotEmpty()
        assertThat(fakeImpressApi.getGltfModels()).isNotEmpty()
        assertThat(fakeImpressApi.getMaterials()).isNotEmpty()
        assertThat(fakeImpressApi.getImpressNodes()).isNotEmpty()

        renderingRuntime.destroy()

        assertThat(fakeImpressApi.getImageBasedLightingAssets()).isEmpty()
        assertThat(fakeImpressApi.getGltfModels()).isEmpty()
        assertThat(fakeImpressApi.getMaterials()).isEmpty()
        assertThat(fakeImpressApi.getImpressNodes()).isEmpty()
    }

    @Test
    fun resumeAndPauseRuntime_renderingStatusUpdated() {
        assertThat(spatialRenderingRuntime.isFrameLoopStarted()).isFalse()

        renderingRuntime.resume()

        assertThat(spatialRenderingRuntime.isFrameLoopStarted()).isTrue()

        renderingRuntime.pause()

        assertThat(spatialRenderingRuntime.isFrameLoopStarted()).isFalse()

        renderingRuntime.resume()

        assertThat(spatialRenderingRuntime.isFrameLoopStarted()).isTrue()
    }

    @Test
    fun destroy_disposeInvoked() {
        renderingRuntime.destroy()

        assertThat(spatialRenderingRuntime.isFrameLoopStarted()).isFalse()
        verify(splitEngineSubspaceManager).destroy()
    }
}

// Records byte-array and texture load arguments while delegating every call to the underlying
// ImpressApi.
private class RecordingImpressApi(private val delegate: ImpressApi) : ImpressApi by delegate {
    val gltfByteArrayLoads = mutableListOf<Pair<ByteArray, String>>()
    val imageBasedLightingByteArrayLoads = mutableListOf<Pair<ByteArray, String>>()
    val texturePathLoads = mutableListOf<String>()
    val textureByteArrayLoads = mutableListOf<Pair<ByteArray, String>>()

    override suspend fun loadGltfAsset(data: ByteArray, key: String): GltfModel {
        gltfByteArrayLoads += data to key
        return delegate.loadGltfAsset(data, key)
    }

    override suspend fun loadImageBasedLightingAsset(data: ByteArray, key: String): ExrImage {
        imageBasedLightingByteArrayLoads += data to key
        return delegate.loadImageBasedLightingAsset(data, key)
    }

    override suspend fun loadTexture(path: String): Texture {
        texturePathLoads += path
        return delegate.loadTexture(path)
    }

    override suspend fun loadTexture(data: ByteArray, key: String): Texture {
        textureByteArrayLoads += data to key
        return delegate.loadTexture(data, key)
    }
}
