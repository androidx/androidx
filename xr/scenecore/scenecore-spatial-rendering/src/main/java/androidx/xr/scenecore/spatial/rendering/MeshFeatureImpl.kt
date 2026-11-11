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

import androidx.annotation.MainThread
import androidx.xr.runtime.math.BoundingBox
import androidx.xr.runtime.math.Matrix4
import androidx.xr.scenecore.runtime.GeometryAffordanceState
import androidx.xr.scenecore.runtime.MaterialResource
import androidx.xr.scenecore.runtime.MeshEntity
import androidx.xr.scenecore.runtime.MeshFeature
import androidx.xr.scenecore.runtime.ReformAffordanceFlag
import androidx.xr.scenecore.spatial.core.AndroidXrEntity
import androidx.xr.scenecore.spatial.rendering.impress.ImpressApi
import androidx.xr.scenecore.spatial.rendering.impress.ImpressNode
import androidx.xr.scenecore.spatial.rendering.impress.Material
import com.android.extensions.xr.XrExtensions
import com.google.androidxr.splitengine.SplitEngineSubspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

internal class MeshFeatureImpl(
    impressApi: ImpressApi,
    splitEngineSubspaceManager: SplitEngineSubspaceManager,
    extensions: XrExtensions,
    private val impressNode: ImpressNode,
    override val meshBoundingBox: BoundingBox,
) : BaseRenderingFeature(impressApi, splitEngineSubspaceManager, extensions), MeshFeature {
    private var reformAffordanceMask: Int = 0

    init {
        bindImpressNodeToSubspace("mesh_entity_subspace_", impressNode)
    }

    override fun setMaterial(material: MaterialResource, subsetIndex: Int) {
        impressApi.setCustomMeshNodeMaterial(
            impressNode,
            subsetIndex,
            (material as Material).nativeHandle,
        )
    }

    override fun setBoneTransforms(transforms: List<Matrix4>) {
        impressApi.setBoneTransforms(impressNode, transforms)
    }

    @MainThread
    override fun setReformAffordanceEnabled(
        entity: MeshEntity,
        enabled: Boolean,
        reformFlag: ReformAffordanceFlag,
    ) {
        val wasAnyEnabled = ReformAffordanceFlag.anySet(reformAffordanceMask)
        reformAffordanceMask = reformFlag.setEnabled(reformAffordanceMask, enabled)
        val isAnyEnabled = ReformAffordanceFlag.anySet(reformAffordanceMask)
        impressApi.setReformAffordanceEnabled(impressNode, reformAffordanceMask)
        if (isAnyEnabled && !wasAnyEnabled) {
            subspace?.let { splitEngineSubspace ->
                splitEngineSubspace.subspaceNode?.listenForInput(Dispatchers.Main.asExecutor()) {
                    inputEvent ->
                    splitEngineSubspaceManager.forwardInputEvent(
                        inputEvent,
                        splitEngineSubspace.subspaceId,
                    )
                    val affordanceState =
                        GeometryAffordanceState.fromInt(
                            impressApi.getReformAffordanceState(impressNode)
                        )
                    val transform = impressApi.getRecommendedAffordanceTransform(impressNode)
                    (entity as AndroidXrEntity).handleGeometryInputEvent(
                        inputEvent,
                        affordanceState,
                        transform.scale,
                        transform.rotation,
                    )
                }
            }
        } else if (!isAnyEnabled && wasAnyEnabled) {
            subspace?.subspaceNode?.stopListeningForInput()
            (entity as AndroidXrEntity).resetGeometryAffordanceState()
        }
    }

    override fun setColliderEnabled(enabled: Boolean) {
        impressApi.setCustomMeshNodeColliderEnabled(impressNode, enabled)
    }
}
