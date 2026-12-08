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

@file:Suppress("DEPRECATION")

package androidx.xr.scenecore.testing

import android.net.Uri
import androidx.annotation.RestrictTo
import androidx.xr.runtime.Config
import androidx.xr.runtime.math.BoundingBox
import androidx.xr.runtime.math.Matrix3
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.runtime.math.Vector4
import androidx.xr.scenecore.runtime.CustomMeshResource
import androidx.xr.scenecore.runtime.Entity
import androidx.xr.scenecore.runtime.ExrImageResource
import androidx.xr.scenecore.runtime.GltfEntity
import androidx.xr.scenecore.runtime.GltfModelResource
import androidx.xr.scenecore.runtime.KhronosPbrMaterialSpec
import androidx.xr.scenecore.runtime.MaterialResource
import androidx.xr.scenecore.runtime.MeshBufferResource
import androidx.xr.scenecore.runtime.MeshEntity
import androidx.xr.scenecore.runtime.NodeHolder
import androidx.xr.scenecore.runtime.RenderingEntityFactory
import androidx.xr.scenecore.runtime.RenderingRuntime
import androidx.xr.scenecore.runtime.SceneRuntime
import androidx.xr.scenecore.runtime.SpatialEnvironmentExt
import androidx.xr.scenecore.runtime.SurfaceEntity
import androidx.xr.scenecore.runtime.TextureResource
import androidx.xr.scenecore.runtime.TextureSampler
import androidx.xr.scenecore.testing.internal.FakeExrImageResource as InternalFakeExrImageResource
import androidx.xr.scenecore.testing.internal.FakeGltfFeature as InternalFakeGltfFeature
import androidx.xr.scenecore.testing.internal.FakeRenderingRuntime as InternalFakeRenderingRuntime
import androidx.xr.scenecore.testing.internal.FakeSurfaceFeature as InternalFakeSurfaceFeature
import androidx.xr.scenecore.testing.internal.FakeTexture as InternalFakeTexture
import java.nio.ByteBuffer

/**
 * Test-only implementation of [androidx.xr.scenecore.runtime.RenderingRuntime].
 *
 * @param entityFactory The factory used to create rendering-related entities. This is typically the
 *   [androidx.xr.scenecore.runtime.SceneRuntime] instance, which must also implement
 *   [androidx.xr.scenecore.runtime.RenderingEntityFactory].
 */
@Deprecated("Use SceneCoreTestRule instead.")
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class FakeRenderingRuntime(
    private val sceneRuntime: SceneRuntime,
    private val entityFactory: RenderingEntityFactory = sceneRuntime as RenderingEntityFactory,
) : RenderingRuntime {

    override val config: Config
        get() = internalRuntime.config

    internal var internalRuntime: InternalFakeRenderingRuntime =
        InternalFakeRenderingRuntime(sceneRuntime)

    private var spatialEnvironmentFeature: FakeSpatialEnvironmentFeature =
        FakeSpatialEnvironmentFeature(internalRuntime.spatialEnvironmentFeature)

    init {
        (sceneRuntime.spatialEnvironment as SpatialEnvironmentExt).onRenderingFeatureReady(
            spatialEnvironmentFeature
        )
    }

    override fun configure(config: Config) {
        internalRuntime.configure(config)
    }

    override suspend fun loadGltfByAssetName(assetName: String): FakeGltfModelResource {
        return FakeGltfModelResource(0, internalRuntime.loadGltfByAssetName(assetName))
    }

    @Deprecated(
        message =
            "Use loadGltfByByteArray(assetData) instead, which always loads a new resource " +
                "without caching by assetKey.",
        replaceWith = ReplaceWith("loadGltfByByteArray(assetData)"),
    )
    override suspend fun loadGltfByByteArray(
        assetData: ByteArray,
        assetKey: String,
    ): FakeGltfModelResource {
        return FakeGltfModelResource(0, internalRuntime.loadGltfByByteArray(assetData, assetKey))
    }

    override suspend fun loadGltfByByteArray(assetData: ByteArray): FakeGltfModelResource {
        return FakeGltfModelResource(0, internalRuntime.loadGltfByByteArray(assetData))
    }

    override fun destroyGltfModel(gltfModel: GltfModelResource) {}

    override suspend fun loadExrImageByAssetName(assetName: String): ExrImageResource {
        return FakeExrImageResource(
            0,
            internalRuntime.loadExrImageByAssetName(assetName) as InternalFakeExrImageResource,
        )
    }

    @Deprecated(
        message =
            "Use loadExrImageByByteArray(assetData) instead, which always loads a new resource " +
                "without caching by assetKey.",
        replaceWith = ReplaceWith("loadExrImageByByteArray(assetData)"),
    )
    override suspend fun loadExrImageByByteArray(
        assetData: ByteArray,
        assetKey: String,
    ): ExrImageResource {
        return FakeExrImageResource(
            1,
            internalRuntime.loadExrImageByByteArray(assetData, assetKey)
                as InternalFakeExrImageResource,
        )
    }

    override suspend fun loadExrImageByByteArray(assetData: ByteArray): ExrImageResource {
        return FakeExrImageResource(
            1,
            internalRuntime.loadExrImageByByteArray(assetData) as InternalFakeExrImageResource,
        )
    }

    override fun destroyExrImage(exrImage: ExrImageResource) {}

    override suspend fun loadTexture(assetName: String): TextureResource =
        FakeTexture(internalRuntime.loadTexture(assetName) as InternalFakeTexture).apply {
            this.assetName = assetName
        }

    override suspend fun loadTextureByUri(uri: Uri): TextureResource =
        FakeTexture(internalRuntime.loadTextureByUri(uri) as InternalFakeTexture)

    override suspend fun loadTextureByByteArray(assetData: ByteArray): TextureResource =
        FakeTexture(internalRuntime.loadTextureByByteArray(assetData) as InternalFakeTexture)

    /**
     * For test purposes only.
     *
     * Controls the `TextureResource` instance returned by [borrowReflectionTexture] and
     * [getReflectionTextureFromIbl].
     *
     * <p>Tests can set this property to a [FakeTexture] instance to simulate the availability of a
     * reflection texture. This allows verification that the code under test correctly handles the
     * borrowed or retrieved texture.
     */
    internal var reflectionTexture: FakeTexture?
        get() =
            internalRuntime.reflectionTexture?.let {
                FakeTexture.wrap(it as TextureResource) as FakeTexture
            }
        set(value) {
            internalRuntime.reflectionTexture = value?.let {
                FakeTexture.unwrap(it as TextureResource) as InternalFakeTexture
            }
        }

    override fun borrowReflectionTexture(): TextureResource? {
        return reflectionTexture
    }

    override fun destroyTexture(texture: TextureResource) {
        internalRuntime.destroyTexture(FakeTexture.unwrap(texture))
    }

    override fun getReflectionTextureFromIbl(iblToken: ExrImageResource): TextureResource? {
        return reflectionTexture
    }

    /**
     * For test purposes only.
     *
     * A fake implementation of [androidx.xr.scenecore.runtime.MaterialResource] used to simulate a
     * water material within the test environment.
     *
     * <p>Instances of this class are created by [createWaterMaterial] and can be accessed for
     * verification via the [createdWaterMaterials] list. Tests can inspect the public properties of
     * this class (e.g., [reflectionMap], [normalTiling]) to confirm that the code under test
     * correctly configures the material's attributes.
     *
     * @param isAlphaMapVersion The value provided during creation, indicating which version of the
     *   water material was requested.
     */
    @Deprecated("Use SceneCoreTestRule instead.")
    public class FakeWaterMaterial(public val isAlphaMapVersion: Boolean) : MaterialResource {
        internal var fakeInternal =
            InternalFakeRenderingRuntime.FakeWaterMaterial(isAlphaMapVersion)
        public var reflectionMap: TextureResource? = null
        public var reflectionMapSampler: TextureSampler? = null
        public var normalMap: TextureResource? = null
        public var normalMapSampler: TextureSampler? = null
        public var normalTiling: Float = 0.0f
        public var normalSpeed: Float = 0.0f
        public var alphaStepMultiplier: Float = 0.0f
        public var alphaMap: TextureResource? = null
        public var alphaMapSampler: TextureSampler? = null
        public var normalZ: Float = 0.0f
        public var normalBoundary: Float = 0.0f
    }

    /**
     * For test purposes only.
     *
     * A list of all [FakeWaterMaterial] instances created via [createWaterMaterial]. Tests can
     * inspect this list to verify the number of materials created and to access their properties
     * for further assertions.
     */
    public val createdWaterMaterials: MutableList<FakeWaterMaterial> =
        mutableListOf<FakeWaterMaterial>()

    /**
     * For test purposes only.
     *
     * A fake implementation of [androidx.xr.scenecore.runtime.MaterialResource] used to simulate a
     * Khronos PBR material within the test environment.
     *
     * <p>Instances of this class are created by [createKhronosPbrMaterial]. Tests can inspect the
     * public properties of this class (e.g., [baseColorTexture], [metallicFactor]) to confirm that
     * the code under test correctly configures the material's attributes according to the provided
     * specification.
     *
     * @param spec The [androidx.xr.scenecore.runtime.KhronosPbrMaterialSpec] provided during
     *   creation, which defines the initial configuration of the material.
     */
    @Deprecated("Use SceneCoreTestRule instead.")
    public class FakeKhronosPbrMaterial(public val spec: KhronosPbrMaterialSpec) :
        MaterialResource {
        internal var fakeInternal = InternalFakeRenderingRuntime.FakeKhronosPbrMaterial(spec)
        public var baseColorTexture: TextureResource? = null
        public var baseColorTextureSampler: TextureSampler? = null
        public var baseColorUvTransform: Matrix3? = null
        public var baseColorFactors: Vector4? = null
        public var metallicRoughnessTexture: TextureResource? = null
        public var metallicRoughnessTextureSampler: TextureSampler? = null
        public var metallicRoughnessUvTransform: Matrix3? = null
        public var metallicFactor: Float? = null
        public var roughnessFactor: Float? = null
        public var normalTexture: TextureResource? = null
        public var normalTextureSampler: TextureSampler? = null
        public var normalUvTransform: Matrix3? = null
        public var normalFactor: Float? = null
        public var ambientOcclusionTexture: TextureResource? = null
        public var ambientOcclusionTextureSampler: TextureSampler? = null
        public var ambientOcclusionUvTransform: Matrix3? = null
        public var ambientOcclusionFactor: Float? = null
        public var emissiveTexture: TextureResource? = null
        public var emissiveTextureSampler: TextureSampler? = null
        public var emissiveUvTransform: Matrix3? = null
        public var emissiveFactors: Vector3? = null
        public var clearcoatTexture: TextureResource? = null
        public var clearcoatTextureSampler: TextureSampler? = null
        public var clearcoatNormalTexture: TextureResource? = null
        public var clearcoatNormalTextureSampler: TextureSampler? = null
        public var clearcoatRoughnessTexture: TextureResource? = null
        public var clearcoatRoughnessTextureSampler: TextureSampler? = null
        public var clearcoatIntensity: Float? = null
        public var clearcoatRoughness: Float? = null
        public var clearcoatNormalFactor: Float? = null
        public var sheenColorTexture: TextureResource? = null
        public var sheenColorTextureSampler: TextureSampler? = null
        public var sheenColorFactors: Vector3? = null
        public var sheenRoughnessTexture: TextureResource? = null
        public var sheenRoughnessTextureSampler: TextureSampler? = null
        public var sheenRoughnessFactor: Float? = null
        public var transmissionTexture: TextureResource? = null
        public var transmissionTextureSampler: TextureSampler? = null
        public var transmissionUvTransform: Matrix3? = null
        public var transmissionFactor: Float? = null
        public var indexOfRefraction: Float? = null
        public var alphaCutoff: Float? = null
    }

    public val createdKhronosPbrMaterials: MutableList<FakeKhronosPbrMaterial> =
        mutableListOf<FakeKhronosPbrMaterial>()

    override suspend fun createWaterMaterial(isAlphaMapVersion: Boolean): MaterialResource {
        val newMaterial = FakeWaterMaterial(isAlphaMapVersion)
        createdWaterMaterials.add(newMaterial)
        return newMaterial
    }

    override fun destroyWaterMaterial(material: MaterialResource) {
        createdWaterMaterials.remove(material)
    }

    override fun setReflectionMapOnWaterMaterial(
        material: MaterialResource,
        reflectionMap: TextureResource,
        sampler: TextureSampler,
    ) {
        (material as? FakeWaterMaterial)?.reflectionMap = reflectionMap
        (material as? FakeWaterMaterial)?.reflectionMapSampler = sampler
    }

    override fun setNormalMapOnWaterMaterial(
        material: MaterialResource,
        normalMap: TextureResource,
        sampler: TextureSampler,
    ) {
        (material as? FakeWaterMaterial)?.normalMap = normalMap
        (material as? FakeWaterMaterial)?.normalMapSampler = sampler
    }

    override fun setNormalTilingOnWaterMaterial(material: MaterialResource, normalTiling: Float) {
        (material as? FakeWaterMaterial)?.normalTiling = normalTiling
    }

    override fun setNormalSpeedOnWaterMaterial(material: MaterialResource, normalSpeed: Float) {
        (material as? FakeWaterMaterial)?.normalSpeed = normalSpeed
    }

    override fun setAlphaStepMultiplierOnWaterMaterial(
        material: MaterialResource,
        alphaStepMultiplier: Float,
    ) {
        (material as? FakeWaterMaterial)?.alphaStepMultiplier = alphaStepMultiplier
    }

    override fun setAlphaMapOnWaterMaterial(
        material: MaterialResource,
        alphaMap: TextureResource,
        sampler: TextureSampler,
    ) {
        (material as? FakeWaterMaterial)?.alphaMap = alphaMap
        (material as? FakeWaterMaterial)?.alphaMapSampler = sampler
    }

    override fun setNormalZOnWaterMaterial(material: MaterialResource, normalZ: Float) {
        (material as? FakeWaterMaterial)?.normalZ = normalZ
    }

    override fun setNormalBoundaryOnWaterMaterial(
        material: MaterialResource,
        normalBoundary: Float,
    ) {
        (material as? FakeWaterMaterial)?.normalBoundary = normalBoundary
    }

    override suspend fun createKhronosPbrMaterial(spec: KhronosPbrMaterialSpec): MaterialResource {
        val newMaterial = FakeKhronosPbrMaterial(spec)
        createdKhronosPbrMaterials.add(newMaterial)
        return newMaterial
    }

    override fun destroyKhronosPbrMaterial(material: MaterialResource) {
        createdKhronosPbrMaterials.remove(material)
    }

    override fun setBaseColorTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        baseColor: TextureResource,
        sampler: TextureSampler,
    ) {
        (material as? FakeKhronosPbrMaterial)?.baseColorTexture = baseColor
        (material as? FakeKhronosPbrMaterial)?.baseColorTextureSampler = sampler
    }

    override fun setBaseColorUvTransformOnKhronosPbrMaterial(
        material: MaterialResource,
        uvTransform: Matrix3,
    ) {
        (material as? FakeKhronosPbrMaterial)?.baseColorUvTransform = uvTransform
    }

    override fun setBaseColorFactorsOnKhronosPbrMaterial(
        material: MaterialResource,
        factors: Vector4,
    ) {
        (material as? FakeKhronosPbrMaterial)?.baseColorFactors = factors
    }

    override fun setMetallicRoughnessTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        metallicRoughness: TextureResource,
        sampler: TextureSampler,
    ) {
        (material as? FakeKhronosPbrMaterial)?.metallicRoughnessTexture = metallicRoughness
        (material as? FakeKhronosPbrMaterial)?.metallicRoughnessTextureSampler = sampler
    }

    override fun setMetallicRoughnessUvTransformOnKhronosPbrMaterial(
        material: MaterialResource,
        uvTransform: Matrix3,
    ) {
        (material as? FakeKhronosPbrMaterial)?.metallicRoughnessUvTransform = uvTransform
    }

    override fun setMetallicFactorOnKhronosPbrMaterial(material: MaterialResource, factor: Float) {
        (material as? FakeKhronosPbrMaterial)?.metallicFactor = factor
    }

    override fun setRoughnessFactorOnKhronosPbrMaterial(material: MaterialResource, factor: Float) {
        (material as? FakeKhronosPbrMaterial)?.roughnessFactor = factor
    }

    override fun setNormalTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        normal: TextureResource,
        sampler: TextureSampler,
    ) {
        (material as? FakeKhronosPbrMaterial)?.normalTexture = normal
        (material as? FakeKhronosPbrMaterial)?.normalTextureSampler = sampler
    }

    override fun setNormalUvTransformOnKhronosPbrMaterial(
        material: MaterialResource,
        uvTransform: Matrix3,
    ) {
        (material as? FakeKhronosPbrMaterial)?.normalUvTransform = uvTransform
    }

    override fun setNormalFactorOnKhronosPbrMaterial(material: MaterialResource, factor: Float) {
        (material as? FakeKhronosPbrMaterial)?.normalFactor = factor
    }

    override fun setAmbientOcclusionTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        ambientOcclusion: TextureResource,
        sampler: TextureSampler,
    ) {
        (material as? FakeKhronosPbrMaterial)?.ambientOcclusionTexture = ambientOcclusion
        (material as? FakeKhronosPbrMaterial)?.ambientOcclusionTextureSampler = sampler
    }

    override fun setAmbientOcclusionUvTransformOnKhronosPbrMaterial(
        material: MaterialResource,
        uvTransform: Matrix3,
    ) {
        (material as? FakeKhronosPbrMaterial)?.ambientOcclusionUvTransform = uvTransform
    }

    override fun setAmbientOcclusionFactorOnKhronosPbrMaterial(
        material: MaterialResource,
        factor: Float,
    ) {
        (material as? FakeKhronosPbrMaterial)?.ambientOcclusionFactor = factor
    }

    override fun setEmissiveTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        emissive: TextureResource,
        sampler: TextureSampler,
    ) {
        (material as? FakeKhronosPbrMaterial)?.emissiveTexture = emissive
        (material as? FakeKhronosPbrMaterial)?.emissiveTextureSampler = sampler
    }

    override fun setEmissiveUvTransformOnKhronosPbrMaterial(
        material: MaterialResource,
        uvTransform: Matrix3,
    ) {
        (material as? FakeKhronosPbrMaterial)?.emissiveUvTransform = uvTransform
    }

    override fun setEmissiveFactorsOnKhronosPbrMaterial(
        material: MaterialResource,
        factors: Vector3,
    ) {
        (material as? FakeKhronosPbrMaterial)?.emissiveFactors = factors
    }

    override fun setClearcoatTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        clearcoat: TextureResource,
        sampler: TextureSampler,
    ) {
        (material as? FakeKhronosPbrMaterial)?.clearcoatTexture = clearcoat
        (material as? FakeKhronosPbrMaterial)?.clearcoatTextureSampler = sampler
    }

    override fun setClearcoatNormalTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        clearcoatNormal: TextureResource,
        sampler: TextureSampler,
    ) {
        (material as? FakeKhronosPbrMaterial)?.clearcoatNormalTexture = clearcoatNormal
        (material as? FakeKhronosPbrMaterial)?.clearcoatNormalTextureSampler = sampler
    }

    override fun setClearcoatRoughnessTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        clearcoatRoughness: TextureResource,
        sampler: TextureSampler,
    ) {
        (material as? FakeKhronosPbrMaterial)?.clearcoatRoughnessTexture = clearcoatRoughness
        (material as? FakeKhronosPbrMaterial)?.clearcoatRoughnessTextureSampler = sampler
    }

    override fun setClearcoatFactorsOnKhronosPbrMaterial(
        material: MaterialResource,
        intensity: Float,
        roughness: Float,
        normal: Float,
    ) {
        (material as? FakeKhronosPbrMaterial)?.clearcoatIntensity = intensity
        (material as? FakeKhronosPbrMaterial)?.clearcoatRoughness = roughness
        (material as? FakeKhronosPbrMaterial)?.clearcoatNormalFactor = normal
    }

    override fun setSheenColorTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        sheenColor: TextureResource,
        sampler: TextureSampler,
    ) {
        (material as? FakeKhronosPbrMaterial)?.sheenColorTexture = sheenColor
        (material as? FakeKhronosPbrMaterial)?.sheenColorTextureSampler = sampler
    }

    override fun setSheenColorFactorsOnKhronosPbrMaterial(
        material: MaterialResource,
        factors: Vector3,
    ) {
        (material as? FakeKhronosPbrMaterial)?.sheenColorFactors = factors
    }

    override fun setSheenRoughnessTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        sheenRoughness: TextureResource,
        sampler: TextureSampler,
    ) {
        (material as? FakeKhronosPbrMaterial)?.sheenRoughnessTexture = sheenRoughness
        (material as? FakeKhronosPbrMaterial)?.sheenRoughnessTextureSampler = sampler
    }

    override fun setSheenRoughnessFactorOnKhronosPbrMaterial(
        material: MaterialResource,
        factor: Float,
    ) {
        (material as? FakeKhronosPbrMaterial)?.sheenRoughnessFactor = factor
    }

    override fun setTransmissionTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        transmission: TextureResource,
        sampler: TextureSampler,
    ) {
        (material as? FakeKhronosPbrMaterial)?.transmissionTexture = transmission
        (material as? FakeKhronosPbrMaterial)?.transmissionTextureSampler = sampler
    }

    override fun setTransmissionUvTransformOnKhronosPbrMaterial(
        material: MaterialResource,
        uvTransform: Matrix3,
    ) {
        (material as? FakeKhronosPbrMaterial)?.transmissionUvTransform = uvTransform
    }

    override fun setTransmissionFactorOnKhronosPbrMaterial(
        material: MaterialResource,
        factor: Float,
    ) {
        (material as? FakeKhronosPbrMaterial)?.transmissionFactor = factor
    }

    override fun setIndexOfRefractionOnKhronosPbrMaterial(
        material: MaterialResource,
        indexOfRefraction: Float,
    ) {
        (material as? FakeKhronosPbrMaterial)?.indexOfRefraction = indexOfRefraction
    }

    override fun setAlphaCutoffOnKhronosPbrMaterial(
        material: MaterialResource,
        alphaCutoff: Float,
    ) {
        (material as? FakeKhronosPbrMaterial)?.alphaCutoff = alphaCutoff
    }

    private fun createNode(): NodeHolder<*> {
        return NodeHolder<FakeNode>(object : FakeNode {}, FakeNode::class.java)
    }

    override fun createGltfEntity(
        pose: Pose,
        loadedGltf: GltfModelResource,
        parentEntity: Entity?,
    ): GltfEntity {
        val nodeHolder = createNode()
        val fakeInternal =
            InternalFakeGltfFeature(nodeHolder).apply { this.loadedGltf = loadedGltf }
        val gltfFeature = FakeGltfFeature(nodeHolder, fakeInternal)
        return entityFactory.createGltfEntity(gltfFeature, pose, parentEntity)
    }

    override fun createSurfaceEntity(
        stereoMode: Int,
        mediaBlendingMode: Int,
        pose: Pose,
        shape: SurfaceEntity.Shape,
        surfaceProtection: Int,
        superSampling: Int,
        parentEntity: Entity?,
    ): SurfaceEntity {
        val nodeHolder = createNode()

        val surfaceFeature = FakeSurfaceFeature(nodeHolder, InternalFakeSurfaceFeature(nodeHolder))
        surfaceFeature.stereoMode = stereoMode
        surfaceFeature.mediaBlendingMode = mediaBlendingMode
        surfaceFeature.shape = shape

        // TODO: FakeSurfaceEntity didn't wrap FakeSurfaceFeature
        val surfaceEntity = entityFactory.createSurfaceEntity(surfaceFeature, pose, parentEntity)
        surfaceEntity.stereoMode = stereoMode
        surfaceEntity.mediaBlendingMode = mediaBlendingMode
        surfaceEntity.shape = shape
        return surfaceEntity
    }

    override fun createMeshBuffer(
        attributeIds: IntArray,
        attributeTypes: IntArray,
        bufferIndices: ByteArray,
        byteOffsets: IntArray,
        byteStrides: IntArray,
        maxVertices: Int,
        maxIndices: Int,
        vertexData: Array<ByteBuffer>?,
        vertexDataOffsets: IntArray?,
        vertexDataSizes: IntArray?,
        indexData: ByteBuffer?,
        indexDataOffset: Int,
        indexDataSize: Int,
    ): MeshBufferResource = object : MeshBufferResource {}

    override fun destroyMeshBuffer(meshBuffer: MeshBufferResource) {}

    override fun updateMeshBufferVertexData(
        meshBuffer: MeshBufferResource,
        bufferIndex: Int,
        vertexData: ByteBuffer,
        vertexDataOffset: Int,
        vertexDataSize: Int,
        destOffsetInBytes: Int,
    ) {}

    override fun updateMeshBufferIndexData(
        meshBuffer: MeshBufferResource,
        indexData: ByteBuffer,
        indexDataOffset: Int,
        indexDataSize: Int,
        destOffsetInBytes: Int,
    ) {}

    override fun createCustomMesh(
        meshBuffer: MeshBufferResource,
        subsetOffsets: IntArray,
        subsetCounts: IntArray,
        subsetTopologies: IntArray,
        centerX: Float,
        centerY: Float,
        centerZ: Float,
        halfExtentX: Float,
        halfExtentY: Float,
        halfExtentZ: Float,
    ): CustomMeshResource = object : CustomMeshResource {}

    override fun getCustomMeshBoundingBox(customMesh: CustomMeshResource): BoundingBox =
        BoundingBox.fromMinMax(Vector3(0f, 0f, 0f), Vector3(0f, 0f, 0f))

    override fun setCustomMeshBoundingBox(customMesh: CustomMeshResource, bounds: BoundingBox) {}

    override fun destroyCustomMesh(customMesh: CustomMeshResource) {}

    override fun createMeshEntity(
        customMesh: CustomMeshResource,
        materials: List<MaterialResource>,
        boneCount: Int,
        pose: Pose,
        parent: Entity?,
    ): MeshEntity {
        val nodeHolder = createNode()

        val meshFeature =
            FakeMeshFeature(nodeHolder = nodeHolder, initialMaterials = materials).apply {
                this.boneCount = boneCount
            }

        return entityFactory.createMeshEntity(meshFeature, pose, parent)
    }

    /* Tracks the current state of the adapter according to where it is in its lifecycle. */
    public enum class State {
        CREATED,
        STARTED,
        PAUSED,
        DESTROYED,
    }

    private var _state: Enum<State> = State.CREATED

    /**
     * The current state of the adapter will transition based on the lifecycle of the adapter. It
     * starts off as [State.CREATED] and transitions to [State.STARTED] when [resume] is called.
     * When [pause] is called, it transitions to [State.PAUSED]. When [destroy] is called, it
     * transitions to [State.DESTROYED].
     */
    public val state: Enum<State>
        get() = _state

    override fun resume() {
        _state = State.STARTED
    }

    override fun pause() {
        _state = State.PAUSED
    }

    override fun destroy() {
        _state = State.DESTROYED

        internalRuntime.destroy()
    }
}
