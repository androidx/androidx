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
package androidx.xr.scenecore.spatial.core

import androidx.xr.scenecore.runtime.Entity
import androidx.xr.scenecore.runtime.SpatialPointerComponent
import androidx.xr.scenecore.runtime.SpatialPointerIcon
import androidx.xr.scenecore.runtime.SpatialPointerIconType
import androidx.xr.scenecore.spatial.core.RuntimeUtils.convertSpatialPointerIconType
import com.android.extensions.xr.XrExtensions

internal class SpatialPointerComponentImpl(private val xrExtensions: XrExtensions) :
    SpatialPointerComponent {
    private var xrEntity: AndroidXrEntity? = null

    override fun onAttach(entity: Entity): Boolean {
        if (xrEntity != null) {
            return false
        }
        if (entity !is AndroidXrEntity) {
            return false
        }
        applySpatialPointerIcon(entity, spatialPointerIcon)
        xrEntity = entity
        return true
    }

    override fun onDetach(entity: Entity) {
        if (xrEntity == entity) {
            try {
                spatialPointerIcon = SpatialPointerIcon.TYPE_DEFAULT
            } finally {
                xrEntity = null
            }
        }
    }

    @SpatialPointerIconType
    override var spatialPointerIcon: Int = SpatialPointerIcon.TYPE_DEFAULT
        set(value) {
            field = value
            xrEntity?.let { applySpatialPointerIcon(it, value) }
        }

    private fun applySpatialPointerIcon(
        entity: AndroidXrEntity,
        @SpatialPointerIconType icon: Int,
    ) {
        xrExtensions.createNodeTransaction().use { transaction ->
            transaction
                .setPointerIcon(entity.getNode(), convertSpatialPointerIconType(icon))
                .apply()
        }
    }
}
