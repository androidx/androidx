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

package androidx.xr.scenecore

import androidx.annotation.MainThread
import androidx.annotation.RestrictTo
import androidx.xr.runtime.Session
import androidx.xr.scenecore.runtime.RotatableComponent as RtRotatableComponent
import androidx.xr.scenecore.runtime.SceneRuntime

/**
 * Lets the user rotate a [GltfModelEntity] or a [MeshEntity] by grabbing it and dragging.
 *
 * A horizontal drag rotates the geometry around the vertical axis and a vertical drag tilts it
 * towards or away from the user. The rotation pivots around the center of the geometry's bounding
 * box, as measured when the component is attached, so if the entity's origin is not at that center,
 * rotating also changes the position of the entity's pose relative to its parent. The geometry
 * keeps the orientation it had when the user released it.
 *
 * Removing the component stops the rotation and leaves the entity's pose as it is. Attaching it
 * again captures a new attach-time orientation and bounding-box center.
 *
 * This component can be combined with a [MovableComponent], a [ResizableComponent] and an
 * [InteractableComponent] on the same entity. Translation is initiated by grabbing the footprint
 * shown under the geometry, and scaling is initiated from the footprint's scale handles, so the
 * gestures do not conflict.
 *
 * Calling [Entity.addComponent] returns `false` and the component won't be attached if the entity
 * is not a [GltfModelEntity] or a [MeshEntity], if the entity already has a `RotatableComponent`
 * attached, or if this component is already attached to an entity.
 */
@ExperimentalRotatableComponentApi
public class RotatableComponent private constructor(private val sceneRuntime: SceneRuntime) :
    Component() {

    internal val rtRotatableComponent: RtRotatableComponent by lazy {
        sceneRuntime.createRotatableComponent()
    }

    private var entity: Entity? = null

    override fun onAttach(entity: Entity): Boolean {
        // TODO(b/592696668): Move the entity type and duplicate checks to the runtime layer.
        if (entity !is GltfModelEntity && entity !is MeshEntity) {
            return false
        }
        if (this.entity != null) {
            return false
        }
        if (entity.getComponentsOfType(RotatableComponent::class.java).isNotEmpty()) {
            return false
        }
        val attached = entity.rtEntity.addComponent(rtRotatableComponent)
        if (attached) {
            this.entity = entity
        }
        return attached
    }

    override fun onDetach(entity: Entity) {
        entity.rtEntity.removeComponent(rtRotatableComponent)
        this.entity = null
    }

    // TODO(b/593047215): Decide how apps reset the rotation before making reset() public.
    /**
     * Restores the orientation the entity had when this component was attached.
     *
     * Orientation changes made after attaching, including ones made by the application, are
     * discarded. The entity's position is adjusted so that the center of the geometry stays where
     * it currently is. If the entity still has the parent it had when this component was attached,
     * the orientation is restored relative to that parent. If the entity was moved to another
     * parent, it gets back the orientation it had relative to the [ActivitySpace], unless it had no
     * parent when this component was attached, in which case the orientation is restored relative
     * to its current parent.
     *
     * The pose is updated asynchronously: [Entity.getPose] can still return the previous pose right
     * after this call, and the reset can overwrite a pose set via [Entity.setPose] right after this
     * call. This method has no effect if the component is not attached to an entity.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @MainThread
    public fun reset() {
        if (entity == null) {
            return
        }
        rtRotatableComponent.reset()
    }

    public companion object {
        /**
         * Creates a new [RotatableComponent].
         *
         * This [Component] can be attached to a single instance of a [GltfModelEntity] or
         * [MeshEntity]. When attached, the user can rotate the geometry by grabbing it and dragging
         * it. The resulting rotation is applied to the entity by the component.
         *
         * @param session the [Session] to create the [RotatableComponent] in
         * @return a new [RotatableComponent] instance
         */
        @JvmStatic
        public fun create(session: Session): RotatableComponent =
            RotatableComponent(session.sceneRuntime)
    }
}
