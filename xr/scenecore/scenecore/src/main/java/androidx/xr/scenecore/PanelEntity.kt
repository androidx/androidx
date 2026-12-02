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

package androidx.xr.scenecore

import android.app.Activity
import android.content.Context
import android.view.View
import androidx.xr.arcore.RenderViewpoint
import androidx.xr.runtime.RequiresSpatialApi
import androidx.xr.runtime.Session
import androidx.xr.runtime.SpatialApiVersions
import androidx.xr.runtime.math.FieldOfView
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector2
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.runtime.PanelEntity as RtPanelEntity
import androidx.xr.scenecore.runtime.SceneRuntime

/**
 * PanelEntity contains an arbitrary 2D Android [View], within a spatialized XR scene.
 *
 * @param isMainPanelEntity True if this panel is the
 *   [MainPanelEntity](https://developer.android.com/develop/xr/jetpack-xr-sdk/work-with-entities),
 *   false otherwise.
 */
// TODO(ricknels): move isMainPanelEntity check to SceneRuntime and provide better kdocs
// for mainPanelEntity
public open class PanelEntity
internal constructor(
    private val perceptionSpace: PerceptionSpace,
    rtPanelEntity: RtPanelEntity,
    entityRegistry: EntityRegistry,
    @get:JvmName("isMainPanelEntity") public val isMainPanelEntity: Boolean = false,
) : Entity(rtPanelEntity, entityRegistry) {

    /**
     * Specifies the blending behavior of the [PanelEntity], determining how it interacts with the
     * depth buffer and other objects in the scene.
     */
    public class BlendingMode private constructor(private val name: String) {
        public companion object {
            /**
             * The [PanelEntity] content is alpha-blended with the background. The entity is
             * rendered in the transparent pass and does not write to the depth buffer.
             *
             * This is the default mode.
             */
            @JvmField public val TRANSPARENT: BlendingMode = BlendingMode("TRANSPARENT")

            /**
             * The [PanelEntity] is treated as fully opaque. The alpha channel of the panel or
             * [View] content is ignored for blending purposes.
             *
             * For panels with transparent content, using this setting is not recommended as it will
             * cause artifacts on the transparent pixels.
             *
             * The entity is rendered in the opaque pass, writes to the depth buffer, and is
             * depth-tested against other objects. This allows transparent objects rendered after it
             * to be correctly sorted against this entity.
             */
            @JvmField public val OPAQUE: BlendingMode = BlendingMode("OPAQUE")
        }

        override fun toString(): String = name
    }

    private val rtPanelEntity: RtPanelEntity
        get() = rtEntity as RtPanelEntity

    /**
     * The current [BlendingMode] for this [PanelEntity]. Defaults to [BlendingMode.TRANSPARENT].
     *
     * Changing this property affects how this entity is sorted and rendered within the scene. This
     * setting applies only to this [PanelEntity] and is not inherited by child entities in the
     * scene graph.
     *
     * @throws UnsupportedOperationException if set to a value other than [BlendingMode.TRANSPARENT]
     *   on a device with [androidx.xr.runtime.SpatialApiVersionHelper.spatialApiVersion] less than
     *   [SpatialApiVersions.SPATIAL_API_V4].
     */
    public var blendingMode: BlendingMode
        get() = rtPanelEntity.blendingMode.toPanelEntityBlendingMode()
        @RequiresSpatialApi(SpatialApiVersions.SPATIAL_API_V4)
        set(value) {
            rtPanelEntity.blendingMode = value.toRtBlendingMode()
        }

    /** The corner radius of the PanelEntity, in meters. */
    public var cornerRadius: Float
        get() = rtPanelEntity.cornerRadius
        set(value) {
            rtPanelEntity.cornerRadius = value
        }

    /**
     * The dimensions of this PanelEntity in local space, in units relative to the scale of this
     * Entity's parent.
     */
    public var size: FloatSize2d
        get() = rtPanelEntity.size.toFloatSize2d()
        set(value) {
            rtPanelEntity.size = value.toRtDimensions()
        }

    /**
     * The dimensions of this PanelEntity, in pixels, which is the resolution of the underlying
     * surface.
     *
     * This API doesn't do any scale compensation to the pixel dimensions.
     */
    public var sizeInPixels: IntSize2d
        get() = rtPanelEntity.sizeInPixels.toIntSize2d()
        set(value) {
            rtPanelEntity.sizeInPixels = value.toRtPixelDimensions()
        }

    /**
     * Gets the perceived resolution of this Entity in the provided [RenderViewpoint].
     *
     * This API is only intended for use in Full Space and will return
     * [PerceivedResolutionResult.InvalidRenderViewpoint] in Home Space. For applications requiring
     * perceived resolution in Home Space, see [MainPanelEntity.getPerceivedResolution].
     *
     * This value represents the dimensions of the Entity on the camera view if its largest surface
     * was facing the camera without changing the distance of the Entity to the camera. This can be
     * used by clients to dynamically optimize the resolution of assets within the PanelEntity, for
     * example by using lower-resolution assets within panels that are further from the viewer. The
     * Entity's own rotation and the camera's viewing direction are disregarded.
     *
     * @param renderViewpoint that provides the pose and field-of-view of the camera.
     * @return A [PerceivedResolutionResult] which encapsulates the outcome:
     *     - [PerceivedResolutionResult.Success] containing the
     *       [androidx.xr.scenecore.runtime.PixelDimensions] if the calculation is successful.
     *     - [PerceivedResolutionResult.EntityTooClose] if the Entity is too close to the camera.
     *     - [PerceivedResolutionResult.InvalidRenderViewpoint] if the camera information required
     *       for the calculation is invalid or unavailable.
     *
     * @see PerceivedResolutionResult
     */
    public fun getPerceivedResolution(renderViewpoint: RenderViewpoint): PerceivedResolutionResult {
        val renderViewpointState = renderViewpoint.state.value
        return rtPanelEntity
            .getPerceivedResolution(
                (perceptionSpace.getScenePoseFromPerceptionPose(renderViewpointState.pose)
                        as PerceptionScenePose)
                    .rtScenePose,
                FieldOfView(
                    renderViewpointState.fieldOfView.angleLeft,
                    renderViewpointState.fieldOfView.angleRight,
                    renderViewpointState.fieldOfView.angleUp,
                    renderViewpointState.fieldOfView.angleDown,
                ),
            )
            .toPerceivedResolutionResult()
    }

    /**
     * Gets the 3D position of a 2D pixel coordinate within the entity's local space.
     *
     * This method's inputs use a 2D pixel coordinate system where:
     * - The origin (0, 0) is at the **top-left** corner of the panel.
     * - The +X axis points towards the **right** edge of the panel content.
     * - The +Y axis points towards the **bottom** edge of the panel content.
     *
     * Input values are floats to allow for sub-pixel accuracy. Values outside the panel's pixel
     * dimensions (e.g., `x < 0` or `y > panelHeight`) are permitted and will result in a position
     * outside the panel's surface.
     *
     * Note that calling this method on [MainPanelEntity] during [android.app.Activity.onCreate] can
     * result in incorrect values.
     *
     * @param coordinates The pixel coordinate, relative to the top-left origin.
     * @return The 3D position in the Entity's local space corresponding to the 2D pixel coordinate.
     * @see ScenePose.transformPositionTo to transform the position to a different coordinate space.
     */
    public fun transformPixelCoordinatesToLocalPosition(coordinates: Vector2): Vector3 {
        return rtPanelEntity.transformPixelCoordinatesToLocalPosition(coordinates)
    }

    /**
     * Gets the 3D position of a 2D normalized extent coordinate within the entity's local space.
     *
     * This method's inputs use a 2D normalized coordinate system where:
     * - The origin (0.0, 0.0) is at the **center** of the panel.
     * - The +X axis points towards the **right** edge (mapped to 1.0) of the panel content.
     * - The +Y axis points towards the **top** edge (mapped to 1.0) of the panel content.
     *
     * Values outside the [-1.0, 1.0] range are permitted and will result in a position outside the
     * panel's surface.
     *
     * Note that calling this method on [MainPanelEntity] during [android.app.Activity.onCreate] can
     * result in incorrect values.
     *
     * @param coordinates The normalized coordinates, relative to the origin at the center of the
     *   panel.
     * @return The 3D position in the Entity's local space corresponding to the 2D normalized
     *   coordinate.
     * @see ScenePose.transformPositionTo to transform the position to a different coordinate space.
     */
    public fun transformNormalizedCoordinatesToLocalPosition(coordinates: Vector2): Vector3 {
        return rtPanelEntity.transformNormalizedCoordinatesToLocalPosition(coordinates)
    }

    public companion object {
        @Suppress("RestrictedApiAndroidX")
        internal fun create(
            context: Context,
            sceneRuntime: SceneRuntime,
            perceptionSpace: PerceptionSpace,
            entityRegistry: EntityRegistry,
            view: View,
            dimensions: FloatSize2d,
            name: String,
            pose: Pose = Pose.Identity,
            parent: Entity? = entityRegistry.getEntityForRtEntity(sceneRuntime.activitySpace),
        ): PanelEntity =
            PanelEntity(
                    perceptionSpace,
                    sceneRuntime.createPanelEntity(
                        context,
                        pose,
                        view,
                        dimensions.toRtDimensions(),
                        name,
                        parent?.rtEntity,
                    ),
                    entityRegistry,
                )
                .also { it.parent = parent }

        @Suppress("RestrictedApiAndroidX")
        internal fun create(
            context: Context,
            sceneRuntime: SceneRuntime,
            perceptionSpace: PerceptionSpace,
            entityRegistry: EntityRegistry,
            view: View,
            pixelDimensions: IntSize2d,
            name: String,
            pose: Pose = Pose.Identity,
            parent: Entity? = entityRegistry.getEntityForRtEntity(sceneRuntime.activitySpace),
        ): PanelEntity =
            PanelEntity(
                    perceptionSpace,
                    sceneRuntime.createPanelEntity(
                        context,
                        pose,
                        view,
                        pixelDimensions.toRtPixelDimensions(),
                        name,
                        parent?.rtEntity,
                    ),
                    entityRegistry,
                )
                .also { it.parent = parent }

        /**
         * Factory method for a spatialized PanelEntity.
         *
         * @param session XR [Session] in which to create the PanelEntity.
         * @param view [View] to embed in this panel entity.
         * @param dimensions Spatialized dimensions for the underlying surface for the given view,
         *   in meters.
         * @param name Name of this PanelEntity.
         * @param pose [Pose] of this entity relative to its parent, default value is Identity.
         * @param parent Parent entity. Defaults to `null`. If `null`, the entity is created but not
         *   attached to the scene graph, meaning it will be invisible. If a parent entity (e.g.,
         *   [ActivitySpace] or any other [Entity] already present in the scene) is assigned later,
         *   the entity will become visible (provided it is enabled). This allows for [Entity]
         *   pre-configuration before making it visible.
         * @return a PanelEntity instance.
         */
        @JvmOverloads
        @JvmStatic
        public fun create(
            session: Session,
            view: View,
            dimensions: FloatSize2d,
            name: String,
            pose: Pose = Pose.Identity,
            parent: Entity? = null,
        ): PanelEntity =
            PanelEntity.create(
                session.context as Activity,
                session.sceneRuntime,
                session.scene.perceptionSpace,
                session.scene.entityRegistry,
                view,
                dimensions,
                name,
                pose,
                parent,
            )

        /**
         * Factory method for a spatialized PanelEntity.
         *
         * @param session XR [Session] in which to create the PanelEntity.
         * @param view [View] to embed in this panel entity.
         * @param pixelDimensions Dimensions for the underlying surface for the given view, in
         *   pixels.
         * @param name Name of the panel.
         * @param pose [Pose] of this PanelEntity relative to its parent, default value is Identity.
         * @param parent Parent entity. Defaults to `null`. If `null`, the entity is created but not
         *   attached to the scene graph, meaning it will be invisible. If a parent entity (e.g.,
         *   [ActivitySpace] or any other [Entity] already present in the scene) is assigned later,
         *   the entity will become visible (provided it is enabled). This allows for [Entity]
         *   pre-configuration before making it visible.
         * @return a PanelEntity instance.
         */
        @JvmOverloads
        @JvmStatic
        public fun create(
            session: Session,
            view: View,
            pixelDimensions: IntSize2d,
            name: String,
            pose: Pose = Pose.Identity,
            parent: Entity? = null,
        ): PanelEntity =
            PanelEntity.create(
                session.context as Activity,
                session.sceneRuntime,
                session.scene.perceptionSpace,
                session.scene.entityRegistry,
                view,
                pixelDimensions,
                name,
                pose,
                parent,
            )
    }
}
