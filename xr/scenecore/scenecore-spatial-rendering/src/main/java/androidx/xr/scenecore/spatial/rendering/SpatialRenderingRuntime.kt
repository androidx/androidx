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

package androidx.xr.scenecore.spatial.rendering

import android.app.Activity
import android.net.Uri
import android.os.Looper
import androidx.annotation.VisibleForTesting
import androidx.xr.runtime.Config
import androidx.xr.runtime.math.BoundingBox
import androidx.xr.runtime.math.FloatSize3d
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
import androidx.xr.scenecore.runtime.RenderingEntityFactory
import androidx.xr.scenecore.runtime.RenderingRuntime
import androidx.xr.scenecore.runtime.SceneRuntime
import androidx.xr.scenecore.runtime.SpatialEnvironmentExt
import androidx.xr.scenecore.runtime.SpatialEnvironmentFeature
import androidx.xr.scenecore.runtime.SurfaceEntity
import androidx.xr.scenecore.runtime.TextureResource
import androidx.xr.scenecore.runtime.TextureSampler
import androidx.xr.scenecore.runtime.TypeHolder
import androidx.xr.scenecore.runtime.extensions.XrExtensionsHolderAccessor
import androidx.xr.scenecore.spatial.rendering.impress.CustomMesh
import androidx.xr.scenecore.spatial.rendering.impress.ExrImage
import androidx.xr.scenecore.spatial.rendering.impress.GltfModel
import androidx.xr.scenecore.spatial.rendering.impress.ImpressApi
import androidx.xr.scenecore.spatial.rendering.impress.ImpressApiImpl
import androidx.xr.scenecore.spatial.rendering.impress.ImpressNode
import androidx.xr.scenecore.spatial.rendering.impress.KhronosPbrMaterial
import androidx.xr.scenecore.spatial.rendering.impress.Material
import androidx.xr.scenecore.spatial.rendering.impress.MeshBuffer
import androidx.xr.scenecore.spatial.rendering.impress.Texture
import com.android.extensions.xr.XrExtensions
import com.google.androidxr.splitengine.SplitEngineSubspaceManager
import com.google.ar.imp.view.splitengine.ImpSplitEngine
import com.google.ar.imp.view.splitengine.ImpSplitEngineRenderer
import java.nio.ByteBuffer
import java.util.UUID

/**
 * Implementation of [RenderingRuntime] for devices that support the
 * [androidx.xr.runtime.interfaces.Feature.SPATIAL] system feature.
 */
internal class SpatialRenderingRuntime
private constructor(
    sceneRuntime: SceneRuntime,
    private var activity: Activity?,
    private val extensions: XrExtensions,
    private val impressApi: ImpressApi,
    private val subspaceManager: SplitEngineSubspaceManager,
    private val renderer: ImpSplitEngineRenderer,
) : RenderingRuntime {

    override var config: Config = Config.Builder().build()
        private set

    private lateinit var renderingEntityFactory: RenderingEntityFactory
    private var spatialEnvironmentFeature: SpatialEnvironmentFeatureImpl?
    private var isDestroyed = false
    private var frameLoopStarted = false

    init {
        require(sceneRuntime is RenderingEntityFactory) {
            "Expected sceneRuntime to be a RenderingEntityFactory"
        }
        this.renderingEntityFactory = sceneRuntime
        // TODO(b/458776699): Handle activity nullability.
        // TODO(b/458779328): Fix incorrect use of !! on a nullable return value.
        this.spatialEnvironmentFeature =
            SpatialEnvironmentFeatureImpl(activity!!, impressApi, subspaceManager, extensions)

        (sceneRuntime.spatialEnvironment as SpatialEnvironmentExt).onRenderingFeatureReady(
            spatialEnvironmentFeature as SpatialEnvironmentFeature
        )
    }

    override fun configure(config: Config) {
        this.config = config
    }

    @SuppressWarnings("RestrictTo")
    override suspend fun loadGltfByAssetName(assetName: String): GltfModelResource {
        return impressApi.loadGltfAsset(assetName)
    }

    @Deprecated(
        message =
            "Use loadGltfByByteArray(assetData) instead, which always loads a new resource " +
                "without caching by assetKey.",
        replaceWith = ReplaceWith("loadGltfByByteArray(assetData)"),
    )
    @SuppressWarnings("RestrictTo")
    override suspend fun loadGltfByByteArray(
        assetData: ByteArray,
        assetKey: String,
    ): GltfModelResource {
        require(!assetKey.startsWith(BYTE_ARRAY_ASSET_KEY_PREFIX)) {
            "assetKey must not start with the reserved prefix '$BYTE_ARRAY_ASSET_KEY_PREFIX'."
        }
        // TODO(b/458779328): Fix incorrect use of !! on a nullable return value.
        return impressApi.loadGltfAsset(assetData, assetKey)
    }

    @SuppressWarnings("RestrictTo")
    override suspend fun loadGltfByByteArray(assetData: ByteArray): GltfModelResource {
        check(Looper.getMainLooper().isCurrentThread) {
            "This method must be called on the main thread."
        }
        return impressApi.loadGltfAsset(assetData, newByteArrayAssetKey())
    }

    @Override
    override fun destroyGltfModel(gltfModel: GltfModelResource) {
        (gltfModel as GltfModel).destroy()
    }

    @SuppressWarnings("RestrictTo")
    override suspend fun loadExrImageByAssetName(assetName: String): ExrImageResource {
        return impressApi.loadImageBasedLightingAsset(assetName)
    }

    @Deprecated(
        message =
            "Use loadExrImageByByteArray(assetData) instead, which always loads a new resource " +
                "without caching by assetKey.",
        replaceWith = ReplaceWith("loadExrImageByByteArray(assetData)"),
    )
    @SuppressWarnings("RestrictTo")
    override suspend fun loadExrImageByByteArray(
        assetData: ByteArray,
        assetKey: String,
    ): ExrImageResource {
        require(!assetKey.startsWith(BYTE_ARRAY_ASSET_KEY_PREFIX)) {
            "assetKey must not start with the reserved prefix '$BYTE_ARRAY_ASSET_KEY_PREFIX'."
        }
        return impressApi.loadImageBasedLightingAsset(assetData, assetKey)
    }

    @SuppressWarnings("RestrictTo")
    override suspend fun loadExrImageByByteArray(assetData: ByteArray): ExrImageResource {
        check(Looper.getMainLooper().isCurrentThread) {
            "This method must be called on the main thread."
        }
        return impressApi.loadImageBasedLightingAsset(assetData, newByteArrayAssetKey())
    }

    @Override
    override fun destroyExrImage(exrImage: ExrImageResource) {
        (exrImage as ExrImage).destroy()
    }

    @SuppressWarnings("RestrictTo")
    override suspend fun loadTexture(assetName: String): TextureResource {
        // TODO:b/374216912 - Consider calling setFuture() here to catch if the application calls
        // cancel() on the return value from this function, so we can propagate the cancelation
        // message to the Impress API.
        check(Looper.getMainLooper().isCurrentThread) {
            "This method must be called on the main thread."
        }
        // It's convenient for the main application for us to dispatch their listeners on
        // the main thread, because they are required to call back to Impress from there,
        // and it's likely that they will want to call back into the SDK to create entities
        // from within a listener. We defensively post to the main thread here, but in
        // practice this should not cause a thread hop because the Impress API already
        // dispatches its callbacks to the main thread.
        val texture: Texture = impressApi.loadTexture(assetName)
        return texture
    }

    @SuppressWarnings("RestrictTo")
    override suspend fun loadTextureByUri(uri: Uri): TextureResource {
        check(Looper.getMainLooper().isCurrentThread) {
            "This method must be called on the main thread."
        }
        // Impress only treats paths with a lowercase http or https scheme as URLs, and loads any
        // other path from assets/, so lowercase the scheme.
        return impressApi.loadTexture(uri.normalizeScheme().toString())
    }

    @SuppressWarnings("RestrictTo")
    override suspend fun loadTextureByByteArray(assetData: ByteArray): TextureResource {
        check(Looper.getMainLooper().isCurrentThread) {
            "This method must be called on the main thread."
        }
        return impressApi.loadTexture(assetData, newByteArrayAssetKey())
    }

    override fun borrowReflectionTexture(): TextureResource? {
        return impressApi.borrowReflectionTexture()
    }

    override fun destroyTexture(texture: TextureResource) {
        (texture as Texture).destroy()
    }

    override fun getReflectionTextureFromIbl(iblToken: ExrImageResource): TextureResource? {
        val texture: Texture? =
            impressApi.getReflectionTextureFromIbl((iblToken as ExrImage).nativeHandle)
        return texture
    }

    @SuppressWarnings("RestrictTo")
    override suspend fun createWaterMaterial(isAlphaMapVersion: Boolean): MaterialResource {
        // TODO:b/374216912 - Consider calling setFuture() here to catch if the application calls
        // cancel() on the return value from this function, so we can propagate the cancelation
        // message to the Impress API.
        check(Looper.getMainLooper().isCurrentThread) {
            "This method must be called on the main thread."
        }
        // It's convenient for the main application for us to dispatch their listeners on
        // the main thread, because they are required to call back to Impress from there,
        // and it's likely that they will want to call back into the SDK to create entities
        // from within a listener. We defensively post to the main thread here, but in
        // practice this should not cause a thread hop because the Impress API already
        // dispatches its callbacks to the main thread.
        val materialResource = impressApi.createWaterMaterial(isAlphaMapVersion)
        return materialResource
    }

    override fun destroyWaterMaterial(material: MaterialResource) {
        require(material is Material) { "MaterialResource is not a Material" }
        material.destroy()
    }

    override fun setReflectionMapOnWaterMaterial(
        material: MaterialResource,
        reflectionMap: TextureResource,
        sampler: TextureSampler,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        require(reflectionMap is Texture) { "TextureResource is not a Texture" }
        impressApi.setReflectionMapOnWaterMaterial(
            material.nativeHandle,
            reflectionMap.nativeHandle,
            sampler,
        )
    }

    override fun setNormalMapOnWaterMaterial(
        material: MaterialResource,
        normalMap: TextureResource,
        sampler: TextureSampler,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        require(normalMap is Texture) { "TextureResource is not a Texture" }
        impressApi.setNormalMapOnWaterMaterial(
            material.nativeHandle,
            normalMap.nativeHandle,
            sampler,
        )
    }

    override fun setNormalTilingOnWaterMaterial(material: MaterialResource, normalTiling: Float) {
        require(material is Material) { "MaterialResource is not a Material" }
        impressApi.setNormalTilingOnWaterMaterial(material.nativeHandle, normalTiling)
    }

    override fun setNormalSpeedOnWaterMaterial(material: MaterialResource, normalSpeed: Float) {
        require(material is Material) { "MaterialResource is not a Material" }
        impressApi.setNormalSpeedOnWaterMaterial(material.nativeHandle, normalSpeed)
    }

    override fun setAlphaStepMultiplierOnWaterMaterial(
        material: MaterialResource,
        alphaStepMultiplier: Float,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        impressApi.setAlphaStepMultiplierOnWaterMaterial(material.nativeHandle, alphaStepMultiplier)
    }

    override fun setAlphaMapOnWaterMaterial(
        material: MaterialResource,
        alphaMap: TextureResource,
        sampler: TextureSampler,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        require(alphaMap is Texture) { "TextureResource is not a Texture" }
        impressApi.setAlphaMapOnWaterMaterial(material.nativeHandle, alphaMap.nativeHandle, sampler)
    }

    override fun setNormalZOnWaterMaterial(material: MaterialResource, normalZ: Float) {
        require(material is Material) { "MaterialResource is not a Material" }
        impressApi.setNormalZOnWaterMaterial(material.nativeHandle, normalZ)
    }

    override fun setNormalBoundaryOnWaterMaterial(
        material: MaterialResource,
        normalBoundary: Float,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        impressApi.setNormalBoundaryOnWaterMaterial(material.nativeHandle, normalBoundary)
    }

    override suspend fun createKhronosPbrMaterial(spec: KhronosPbrMaterialSpec): MaterialResource {
        check(Looper.getMainLooper().isCurrentThread) {
            "This method must be called on the main thread."
        }
        val material: KhronosPbrMaterial = impressApi.createKhronosPbrMaterial(spec)
        return material
    }

    override fun destroyKhronosPbrMaterial(material: MaterialResource) {
        require(material is Material) { "MaterialResource is not a Material" }
        material.destroy()
    }

    override fun setBaseColorTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        baseColor: TextureResource,
        sampler: TextureSampler,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        require(baseColor is Texture) { "TextureResource is not a Texture" }
        impressApi.setBaseColorTextureOnKhronosPbrMaterial(
            material.nativeHandle,
            baseColor.nativeHandle,
            sampler,
        )
    }

    override fun setBaseColorUvTransformOnKhronosPbrMaterial(
        material: MaterialResource,
        uvTransform: Matrix3,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        val data = uvTransform.data
        impressApi.setBaseColorUvTransformOnKhronosPbrMaterial(
            material.nativeHandle,
            data[0],
            data[1],
            data[2],
            data[3],
            data[4],
            data[5],
            data[6],
            data[7],
            data[8],
        )
    }

    override fun setBaseColorFactorsOnKhronosPbrMaterial(
        material: MaterialResource,
        factors: Vector4,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        impressApi.setBaseColorFactorsOnKhronosPbrMaterial(
            material.nativeHandle,
            factors.x,
            factors.y,
            factors.z,
            factors.w,
        )
    }

    override fun setMetallicRoughnessTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        metallicRoughness: TextureResource,
        sampler: TextureSampler,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        require(metallicRoughness is Texture) { "TextureResource is not a Texture" }
        impressApi.setMetallicRoughnessTextureOnKhronosPbrMaterial(
            material.nativeHandle,
            metallicRoughness.nativeHandle,
            sampler,
        )
    }

    override fun setMetallicRoughnessUvTransformOnKhronosPbrMaterial(
        material: MaterialResource,
        uvTransform: Matrix3,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        val data = uvTransform.data
        impressApi.setMetallicRoughnessUvTransformOnKhronosPbrMaterial(
            material.nativeHandle,
            data[0],
            data[1],
            data[2],
            data[3],
            data[4],
            data[5],
            data[6],
            data[7],
            data[8],
        )
    }

    override fun setMetallicFactorOnKhronosPbrMaterial(material: MaterialResource, factor: Float) {
        require(material is Material) { "MaterialResource is not a Material" }
        impressApi.setMetallicFactorOnKhronosPbrMaterial(material.nativeHandle, factor)
    }

    override fun setRoughnessFactorOnKhronosPbrMaterial(material: MaterialResource, factor: Float) {
        require(material is Material) { "MaterialResource is not a Material" }
        impressApi.setRoughnessFactorOnKhronosPbrMaterial(material.nativeHandle, factor)
    }

    override fun setNormalTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        normal: TextureResource,
        sampler: TextureSampler,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        require(normal is Texture) { "TextureResource is not a Texture" }
        impressApi.setNormalTextureOnKhronosPbrMaterial(
            material.nativeHandle,
            normal.nativeHandle,
            sampler,
        )
    }

    override fun setNormalUvTransformOnKhronosPbrMaterial(
        material: MaterialResource,
        uvTransform: Matrix3,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        val data = uvTransform.data
        impressApi.setNormalUvTransformOnKhronosPbrMaterial(
            material.nativeHandle,
            data[0],
            data[1],
            data[2],
            data[3],
            data[4],
            data[5],
            data[6],
            data[7],
            data[8],
        )
    }

    override fun setNormalFactorOnKhronosPbrMaterial(material: MaterialResource, factor: Float) {
        require(material is Material) { "MaterialResource is not a Material" }
        impressApi.setNormalFactorOnKhronosPbrMaterial(material.nativeHandle, factor)
    }

    override fun setAmbientOcclusionTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        ambientOcclusion: TextureResource,
        sampler: TextureSampler,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        require(ambientOcclusion is Texture) { "TextureResource is not a Texture" }
        impressApi.setAmbientOcclusionTextureOnKhronosPbrMaterial(
            material.nativeHandle,
            ambientOcclusion.nativeHandle,
            sampler,
        )
    }

    override fun setAmbientOcclusionUvTransformOnKhronosPbrMaterial(
        material: MaterialResource,
        uvTransform: Matrix3,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        val data = uvTransform.data
        impressApi.setAmbientOcclusionUvTransformOnKhronosPbrMaterial(
            material.nativeHandle,
            data[0],
            data[1],
            data[2],
            data[3],
            data[4],
            data[5],
            data[6],
            data[7],
            data[8],
        )
    }

    override fun setAmbientOcclusionFactorOnKhronosPbrMaterial(
        material: MaterialResource,
        factor: Float,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        impressApi.setAmbientOcclusionFactorOnKhronosPbrMaterial(material.nativeHandle, factor)
    }

    override fun setEmissiveTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        emissive: TextureResource,
        sampler: TextureSampler,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        require(emissive is Texture) { "TextureResource is not a Texture" }
        impressApi.setEmissiveTextureOnKhronosPbrMaterial(
            material.nativeHandle,
            emissive.nativeHandle,
            sampler,
        )
    }

    override fun setEmissiveUvTransformOnKhronosPbrMaterial(
        material: MaterialResource,
        uvTransform: Matrix3,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        val data = uvTransform.data
        impressApi.setEmissiveUvTransformOnKhronosPbrMaterial(
            material.nativeHandle,
            data[0],
            data[1],
            data[2],
            data[3],
            data[4],
            data[5],
            data[6],
            data[7],
            data[8],
        )
    }

    override fun setEmissiveFactorsOnKhronosPbrMaterial(
        material: MaterialResource,
        factors: Vector3,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        impressApi.setEmissiveFactorsOnKhronosPbrMaterial(
            material.nativeHandle,
            factors.x,
            factors.y,
            factors.z,
        )
    }

    override fun setClearcoatTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        clearcoat: TextureResource,
        sampler: TextureSampler,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        require(clearcoat is Texture) { "TextureResource is not a Texture" }
        impressApi.setClearcoatTextureOnKhronosPbrMaterial(
            material.nativeHandle,
            clearcoat.nativeHandle,
            sampler,
        )
    }

    override fun setClearcoatNormalTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        clearcoatNormal: TextureResource,
        sampler: TextureSampler,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        require(clearcoatNormal is Texture) { "TextureResource is not a Texture" }
        impressApi.setClearcoatNormalTextureOnKhronosPbrMaterial(
            material.nativeHandle,
            clearcoatNormal.nativeHandle,
            sampler,
        )
    }

    override fun setClearcoatRoughnessTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        clearcoatRoughness: TextureResource,
        sampler: TextureSampler,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        require(clearcoatRoughness is Texture) { "TextureResource is not a Texture" }
        impressApi.setClearcoatRoughnessTextureOnKhronosPbrMaterial(
            material.nativeHandle,
            clearcoatRoughness.nativeHandle,
            sampler,
        )
    }

    override fun setClearcoatFactorsOnKhronosPbrMaterial(
        material: MaterialResource,
        intensity: Float,
        roughness: Float,
        normal: Float,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        impressApi.setClearcoatFactorsOnKhronosPbrMaterial(
            material.nativeHandle,
            intensity,
            roughness,
            normal,
        )
    }

    override fun setSheenColorTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        sheenColor: TextureResource,
        sampler: TextureSampler,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        require(sheenColor is Texture) { "TextureResource is not a Texture" }
        impressApi.setSheenColorTextureOnKhronosPbrMaterial(
            material.nativeHandle,
            sheenColor.nativeHandle,
            sampler,
        )
    }

    override fun setSheenColorFactorsOnKhronosPbrMaterial(
        material: MaterialResource,
        factors: Vector3,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        impressApi.setSheenColorFactorsOnKhronosPbrMaterial(
            material.nativeHandle,
            factors.x,
            factors.y,
            factors.z,
        )
    }

    override fun setSheenRoughnessTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        sheenRoughness: TextureResource,
        sampler: TextureSampler,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        require(sheenRoughness is Texture) { "TextureResource is not a Texture" }
        impressApi.setSheenRoughnessTextureOnKhronosPbrMaterial(
            material.nativeHandle,
            sheenRoughness.nativeHandle,
            sampler,
        )
    }

    override fun setSheenRoughnessFactorOnKhronosPbrMaterial(
        material: MaterialResource,
        factor: Float,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        impressApi.setSheenRoughnessFactorOnKhronosPbrMaterial(material.nativeHandle, factor)
    }

    override fun setTransmissionTextureOnKhronosPbrMaterial(
        material: MaterialResource,
        transmission: TextureResource,
        sampler: TextureSampler,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        require(transmission is Texture) { "TextureResource is not a Texture" }
        impressApi.setTransmissionTextureOnKhronosPbrMaterial(
            material.nativeHandle,
            transmission.nativeHandle,
            sampler,
        )
    }

    override fun setTransmissionUvTransformOnKhronosPbrMaterial(
        material: MaterialResource,
        uvTransform: Matrix3,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        val data = uvTransform.data
        impressApi.setTransmissionUvTransformOnKhronosPbrMaterial(
            material.nativeHandle,
            data[0],
            data[1],
            data[2],
            data[3],
            data[4],
            data[5],
            data[6],
            data[7],
            data[8],
        )
    }

    override fun setTransmissionFactorOnKhronosPbrMaterial(
        material: MaterialResource,
        factor: Float,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        impressApi.setTransmissionFactorOnKhronosPbrMaterial(material.nativeHandle, factor)
    }

    override fun setIndexOfRefractionOnKhronosPbrMaterial(
        material: MaterialResource,
        indexOfRefraction: Float,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        impressApi.setIndexOfRefractionOnKhronosPbrMaterial(
            material.nativeHandle,
            indexOfRefraction,
        )
    }

    override fun setAlphaCutoffOnKhronosPbrMaterial(
        material: MaterialResource,
        alphaCutoff: Float,
    ) {
        require(material is Material) { "MaterialResource is not a Material" }
        impressApi.setAlphaCutoffOnKhronosPbrMaterial(material.nativeHandle, alphaCutoff)
    }

    override fun createGltfEntity(
        pose: Pose,
        loadedGltf: GltfModelResource,
        parentEntity: Entity?,
    ): GltfEntity {
        // TODO(b/458779328): Fix incorrect use of !! on a nullable return value.
        val feature =
            GltfFeatureImpl(
                loadedGltf as GltfModel,
                impressApi,
                subspaceManager,
                extensions,
                renderer,
            )
        return renderingEntityFactory.createGltfEntity(feature, pose, parentEntity)
    }

    override fun createSurfaceEntity(
        @SurfaceEntity.StereoMode stereoMode: Int,
        @SurfaceEntity.MediaBlendingMode mediaBlendingMode: Int,
        pose: Pose,
        shape: SurfaceEntity.Shape,
        @SurfaceEntity.SurfaceProtection surfaceProtection: Int,
        @SurfaceEntity.SuperSampling superSampling: Int,
        parentEntity: Entity?,
    ): SurfaceEntity {
        check(Looper.getMainLooper().isCurrentThread) {
            "This method must be called on the main thread."
        }

        // TODO(b/458779328): Fix incorrect use of !! on a nullable return value.
        val feature =
            SurfaceFeatureImpl(
                impressApi,
                subspaceManager,
                extensions,
                stereoMode,
                mediaBlendingMode,
                shape,
                surfaceProtection,
                superSampling,
            )
        return renderingEntityFactory.createSurfaceEntity(feature, pose, parentEntity)
    }

    override fun createMeshBuffer(
        attributeIds: IntArray,
        attributeTypes: IntArray,
        bufferIndices: ByteArray,
        byteOffsets: IntArray,
        byteStrides: IntArray,
        maxVertices: Int,
        maxIndices: Int,
        vertexData: Array<java.nio.ByteBuffer>?,
        vertexDataOffsets: IntArray?,
        vertexDataSizes: IntArray?,
        indexData: java.nio.ByteBuffer?,
        indexDataOffset: Int,
        indexDataSize: Int,
    ): MeshBufferResource {
        return impressApi.createMeshBuffer(
            attributeIds,
            attributeTypes,
            bufferIndices,
            byteOffsets,
            byteStrides,
            maxVertices,
            maxIndices,
            vertexData,
            vertexDataOffsets,
            vertexDataSizes,
            indexData,
            indexDataOffset,
            indexDataSize,
        )
    }

    override fun destroyMeshBuffer(meshBuffer: MeshBufferResource) {
        (meshBuffer as MeshBuffer).destroy()
    }

    override fun updateMeshBufferVertexData(
        meshBuffer: MeshBufferResource,
        bufferIndex: Int,
        vertexData: ByteBuffer,
        vertexDataOffset: Int,
        vertexDataSize: Int,
        destOffsetInBytes: Int,
    ) {
        impressApi.updateMeshBufferVertexData(
            (meshBuffer as MeshBuffer).nativeHandle,
            bufferIndex,
            vertexData,
            vertexDataOffset,
            vertexDataSize,
            destOffsetInBytes,
        )
    }

    override fun updateMeshBufferIndexData(
        meshBuffer: MeshBufferResource,
        indexData: ByteBuffer,
        indexDataOffset: Int,
        indexDataSize: Int,
        destOffsetInBytes: Int,
    ) {
        impressApi.updateMeshBufferIndexData(
            (meshBuffer as MeshBuffer).nativeHandle,
            indexData,
            indexDataOffset,
            indexDataSize,
            destOffsetInBytes,
        )
    }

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
    ): CustomMeshResource {
        return impressApi.createCustomMesh(
            (meshBuffer as MeshBuffer).nativeHandle,
            subsetOffsets,
            subsetCounts,
            subsetTopologies,
            centerX,
            centerY,
            centerZ,
            halfExtentX,
            halfExtentY,
            halfExtentZ,
        )
    }

    override fun getCustomMeshBoundingBox(customMesh: CustomMeshResource): BoundingBox {
        val aabb = FloatArray(6)
        impressApi.getCustomMeshAabb((customMesh as CustomMesh).nativeHandle, aabb)
        val center = Vector3(aabb[0], aabb[1], aabb[2])
        val halfExtents = FloatSize3d(aabb[3], aabb[4], aabb[5])
        return BoundingBox.fromCenterAndHalfExtents(center, halfExtents)
    }

    override fun setCustomMeshBoundingBox(customMesh: CustomMeshResource, bounds: BoundingBox) {
        impressApi.setCustomMeshAabb(
            (customMesh as CustomMesh).nativeHandle,
            bounds.center.x,
            bounds.center.y,
            bounds.center.z,
            bounds.halfExtents.width,
            bounds.halfExtents.height,
            bounds.halfExtents.depth,
        )
    }

    override fun destroyCustomMesh(customMesh: CustomMeshResource) {
        (customMesh as CustomMesh).destroy()
    }

    override fun createMeshEntity(
        customMesh: CustomMeshResource,
        materials: List<MaterialResource>,
        boneCount: Int,
        pose: Pose,
        parent: Entity?,
    ): MeshEntity {
        val materialHandles = LongArray(materials.size)
        for (i in materials.indices) {
            val material = materials[i]
            require(material is Material) { "MaterialResource is not a Material" }
            materialHandles[i] = material.nativeHandle
        }

        val impressNodeId =
            impressApi.createCustomMeshNode(
                (customMesh as CustomMesh).nativeHandle,
                materialHandles,
                boneCount,
                /* enableCollider= */ false,
            )
        val impressNode = ImpressNode(impressNodeId)
        val meshBoundingBox = getCustomMeshBoundingBox(customMesh)

        val feature =
            MeshFeatureImpl(impressApi, subspaceManager, extensions, impressNode, meshBoundingBox)
        return renderingEntityFactory.createMeshEntity(feature, pose, parent)
    }

    // JxrRuntime lifecycle
    override fun resume() {
        // Start renderer
        if (frameLoopStarted) {
            return
        }
        frameLoopStarted = true
        renderer.startFrameLoop()
    }

    override fun pause() {
        // Stop renderer
        if (!frameLoopStarted) {
            return
        }
        frameLoopStarted = false
        renderer.stopFrameLoop()
    }

    override fun destroy() {
        if (isDestroyed) {
            return
        }
        activity = null

        if (frameLoopStarted) {
            frameLoopStarted = false
            renderer.stopFrameLoop()
        }

        // mSpatialEnvironmentFeature.dispose() will be invoked once in SceneRuntime.dispose()
        // to make the XrExtensions operations happen before the SceneRuntime detaching the
        // scene. Do the destroy here again to clean our own resource formally.
        spatialEnvironmentFeature?.dispose()
        spatialEnvironmentFeature = null
        impressApi.disposeAllResources()
        subspaceManager.destroy()
        renderer.destroy()
        isDestroyed = true
    }

    @VisibleForTesting public fun isFrameLoopStarted(): Boolean = frameLoopStarted

    public companion object {
        private const val SPLIT_ENGINE_LIBRARY_NAME = "impress_api_jni"

        // Impress caches Path and Uri loads under "file:" or "http(s):" URLs, and keyed byte-array
        // overloads reject this prefix, so keyless loads can't collide with other callers.
        private const val BYTE_ARRAY_ASSET_KEY_PREFIX = "jxr-bytes:"

        /**
         * Returns a new unguessable key for a byte-array load, so that Impress never returns a
         * cached asset. Impress's `AssetManager.ClearUnused()` evicts unreferenced cache entries
         * each frame after the resource is destroyed.
         *
         * The key contains no `/` or `.`, so that Impress doesn't treat any part of it as a
         * directory (which keeps `GltfAssetLoader` from resolving external references) or a file
         * extension.
         */
        private fun newByteArrayAssetKey(): String =
            "$BYTE_ARRAY_ASSET_KEY_PREFIX${UUID.randomUUID()}"

        @VisibleForTesting
        @JvmStatic
        internal fun create(
            sceneRuntime: SceneRuntime,
            activity: Activity,
            impressApi: ImpressApi?,
            splitEngineSubspaceManager: SplitEngineSubspaceManager?,
            splitEngineRenderer: ImpSplitEngineRenderer?,
        ): SpatialRenderingRuntime {
            val extensionsHolder =
                XrExtensionsHolderAccessor.holderLegacy
                    ?: throw IllegalStateException("XrExtensions is null")
            val extensions = TypeHolder.assertGetValue(extensionsHolder, XrExtensions::class.java)

            val finalImpressApi = impressApi ?: ImpressApiImpl()

            val finalSplitEngineRenderer =
                splitEngineRenderer
                    ?: run {
                        val impApiSetupParams =
                            ImpSplitEngine.SplitEngineSetupParams().apply {
                                jniLibraryName = SPLIT_ENGINE_LIBRARY_NAME
                            }
                        ImpSplitEngineRenderer.Builder(activity)
                            .setSetupParams(impApiSetupParams)
                            .setXrExtensions(extensions)
                            .create()
                    }

            val finalSubspaceManager =
                splitEngineSubspaceManager
                    ?: SplitEngineSubspaceManager(
                        finalSplitEngineRenderer,
                        extensions,
                        null,
                        null,
                        SPLIT_ENGINE_LIBRARY_NAME,
                    )

            if (finalSplitEngineRenderer != null) {
                finalImpressApi.setup(finalSplitEngineRenderer.view)
            }

            return SpatialRenderingRuntime(
                sceneRuntime,
                activity,
                extensions,
                finalImpressApi,
                finalSubspaceManager,
                finalSplitEngineRenderer,
            )
        }

        /**
         * Create a new @c SpatialRenderingRuntime.
         *
         * @param sceneRuntime The SceneRuntime provide basic function for creating entities.
         * @param activity The Activity to use.
         * @return A new SpatialRenderingRuntime.
         */
        @JvmStatic
        public fun create(sceneRuntime: SceneRuntime, activity: Activity): SpatialRenderingRuntime {
            return create(sceneRuntime, activity, null, null, null)
        }
    }
}
