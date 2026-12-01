/*
 * Copyright 2024 The Android Open Source Project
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

import androidx.annotation.RestrictTo
import androidx.xr.scenecore.runtime.Entity
import androidx.xr.scenecore.runtime.SpatialPointerComponent
import androidx.xr.scenecore.runtime.SpatialPointerIcon
import androidx.xr.scenecore.runtime.SpatialPointerIconType

/** Test-only implementation of [FakeSpatialPointerComponent] */
@Deprecated("Use SceneCoreTestRule instead.")
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class FakeSpatialPointerComponent : FakeComponent(), SpatialPointerComponent {
    private var attachedEntity: Entity? = null

    @SpatialPointerIconType override var spatialPointerIcon: Int = SpatialPointerIcon.TYPE_DEFAULT

    override fun onAttach(entity: Entity): Boolean {
        if (attachedEntity != null || entity !is FakePanelEntity) {
            return false
        }
        attachedEntity = entity
        return true
    }

    override fun onDetach(entity: Entity) {
        if (attachedEntity == entity) {
            spatialPointerIcon = SpatialPointerIcon.TYPE_DEFAULT
            attachedEntity = null
            super.onDetach(entity)
        }
    }
}
