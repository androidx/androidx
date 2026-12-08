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

@file:Suppress("BanConcurrentHashMap")

package androidx.xr.scenecore.spatial.core

import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Ray
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.runtime.Dimensions
import androidx.xr.scenecore.runtime.Entity
import androidx.xr.scenecore.runtime.GeometryAffordanceState
import androidx.xr.scenecore.runtime.GltfEntity
import androidx.xr.scenecore.runtime.InputEvent
import androidx.xr.scenecore.runtime.InputEventListener
import androidx.xr.scenecore.runtime.MeshEntity
import androidx.xr.scenecore.runtime.MovableComponent
import androidx.xr.scenecore.runtime.MoveEvent
import androidx.xr.scenecore.runtime.MoveEventListener
import androidx.xr.scenecore.runtime.PanelEntity
import androidx.xr.scenecore.runtime.ReformAffordanceFlag
import androidx.xr.scenecore.runtime.Space
import androidx.xr.scenecore.runtime.SurfaceEntity
import androidx.xr.scenecore.spatial.core.RuntimeUtils.getPose
import androidx.xr.scenecore.spatial.core.RuntimeUtils.getVector3
import com.android.extensions.xr.function.Consumer
import com.android.extensions.xr.node.ReformEvent
import com.android.extensions.xr.node.ReformOptions
import com.android.extensions.xr.node.Vec3
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.ScheduledExecutorService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/** Implementation of MovableComponent. */
internal class MovableComponentImpl(
    private val systemMovable: Boolean,
    private val scaleInZ: Boolean,
    private val userAnchorable: Boolean,
    private val activitySpaceImpl: ActivitySpaceImpl,
    private val entityShadowRenderer: EntityShadowRenderer?,
    private val runtimeExecutor: ScheduledExecutorService,
) : MovableComponent {
    private val moveEventListenersMap = ConcurrentHashMap<MoveEventListener, Executor>()
    private var entity: Entity? = null
    private var initialParent: Entity? = null
    private var lastPose = Pose()
    private var lastScale = Vector3(1f, 1f, 1f)
    private var initialRay: Ray? = null
    private var isMoving = false
    private var isSizeExplicit = false // True if size is explicitly set by the user.
    override var size: Dimensions = Dimensions(1f, 1f, 1f)
        set(value) {
            isSizeExplicit = true
            if (value == field) {
                return
            }
            field = value
            if ((entity == null) or (entity is GltfEntity) or (entity is MeshEntity)) {
                return
            }
            (entity as AndroidXrEntity).updateReformOptions { reformOptions ->
                reformOptions.currentSize = Vec3(value.width, value.height, value.depth)
            }
        }

    @MovableComponent.ScaleWithDistanceMode
    override var scaleWithDistanceMode = MovableComponent.ScaleWithDistanceMode.DEFAULT
        set(value) {
            field = value
            if (entity == null || entity is GltfEntity || entity is MeshEntity) {
                return
            }
            (entity as AndroidXrEntity).updateReformOptions { reformOptions ->
                reformOptions.scaleWithDistanceMode = translateScaleWithDistanceMode(value)
            }
        }

    private var hitPointToOriginDistance = 0f
    private var grabPointToCenterOffset = Vector3.Zero
    private var activePointerType: Int? = null

    /**
     * Whether the move on a [GltfEntity] or [MeshEntity] is paused because the geometry affordance
     * left [GeometryAffordanceState.TRANSLATION] while a hand was still down, e.g. because a second
     * hand pinched to scale the entity. The move isn't ended then, since the public
     * MovableComponent handles [MoveEvent.MOVE_STATE_END] as a release, which can e.g. anchor the
     * entity. Instead, it emits no move events and hides the shadow until a hand translates the
     * entity again, or until the final release ends it.
     */
    private var isMovePaused = false

    /**
     * The geometry affordance state observed on the previous input event. Only accessed from
     * [inputEventListener], which is dispatched on [runtimeExecutor], and reset in [onDetach].
     */
    private var previousAffordanceState = GeometryAffordanceState.NONE

    /**
     * Forwards input events on a [GltfEntity] or [MeshEntity] as [MoveEvent]s while the entity's
     * geometry affordance reports a translation gesture, so that scale gestures handled by the
     * resizable component are not reported as moves.
     *
     * The affordance state is read once per input event so that every listener observes the same
     * value. On release the state has already left [GeometryAffordanceState.TRANSLATION], so the
     * terminal UP event is let through whenever the previous event was a translation; otherwise
     * [MoveEvent.MOVE_STATE_END] would never be delivered. If the state leaves TRANSLATION while
     * the active hand is still down, the move is paused instead, see [isMovePaused].
     */
    private val inputEventListener = InputEventListener { inputEvent: InputEvent ->
        val currentEntity = entity
        val currentState =
            when (currentEntity) {
                is GltfEntity -> currentEntity.affordanceState
                is MeshEntity -> currentEntity.affordanceState
                else -> return@InputEventListener
            }
        val wasTranslating = previousAffordanceState == GeometryAffordanceState.TRANSLATION
        val isTranslating = currentState == GeometryAffordanceState.TRANSLATION
        previousAffordanceState = currentState

        val moveEvent =
            when {
                isMovePaused -> getPausedMoveEvent(currentEntity, inputEvent, currentState)
                isTranslating -> getTranslationMoveEvent(inputEvent)
                wasTranslating && isMoving ->
                    when {
                        isFromActivePointer(inputEvent) &&
                            inputEvent.action == InputEvent.Action.UP ->
                            getTranslationMoveEvent(inputEvent)
                        isFromActivePointer(inputEvent) &&
                            inputEvent.action == InputEvent.Action.CANCEL ->
                            getEndMoveEventAtPose(currentEntity, inputEvent, lastPose)
                        else -> {
                            // Left TRANSLATION while the active hand is still down, e.g. because a
                            // second hand pinched to enter TWO_HANDED_SCALE.
                            pauseMove()
                            null
                        }
                    }
                else -> null
            } ?: return@InputEventListener

        moveEventListenersMap.forEach { (listener: MoveEventListener, executor: Executor) ->
            executor.execute { listener.onMoveEvent(moveEvent) }
        }
    }

    // Visible for testing.
    internal var reformEventConsumer = Consumer { reformEvent: ReformEvent ->
        if (reformEvent.type != ReformEvent.REFORM_TYPE_MOVE) {
            return@Consumer
        }
        if (reformEvent.state == ReformEvent.REFORM_STATE_START) {
            val entity = entity
            initialParent =
                if (entity != null && entity.parent != null) entity.parent else activitySpaceImpl
            isMoving = true
        } else if (reformEvent.state == ReformEvent.REFORM_STATE_END) {
            isMoving = false
            entityShadowRenderer?.hideShadow()
        }

        val newPose = getPose(reformEvent.proposedPosition, reformEvent.proposedOrientation)
        val newScale = if (scaleInZ) getVector3(reformEvent.proposedScale) else lastScale

        moveEventListenersMap.forEach { (listener: MoveEventListener, listenerExecutor: Executor) ->
            listenerExecutor.execute {
                listener.onMoveEvent(getMoveEventFromReformEvent(reformEvent, newPose, newScale))
            }
        }
        lastPose = newPose
        lastScale = newScale
    }

    private fun getMoveEventFromReformEvent(
        reformEvent: ReformEvent,
        newPose: Pose,
        newScale: Vector3,
    ): MoveEvent {
        return MoveEvent(
            reformEvent.state,
            Ray(
                getVector3(reformEvent.initialRayOrigin),
                getVector3(reformEvent.initialRayDirection),
            ),
            Ray(
                getVector3(reformEvent.currentRayOrigin),
                getVector3(reformEvent.currentRayDirection),
            ),
            lastPose,
            newPose,
            lastScale,
            newScale,
            initialParent!!,
            null,
            null,
        )
    }

    private fun resetMoveGestureState(currentEntity: Entity? = entity) {
        // A paused move has already hidden the shadow.
        if (
            isMoving &&
                !isMovePaused &&
                (currentEntity is GltfEntity || currentEntity is MeshEntity)
        ) {
            entityShadowRenderer?.hideShadow()
        }
        isMoving = false
        isMovePaused = false
        activePointerType = null
        initialRay = null
    }

    private fun isFromActivePointer(inputEvent: InputEvent): Boolean =
        activePointerType == null || inputEvent.pointerType == activePointerType

    /** Pauses the move on a [GltfEntity] or [MeshEntity], see [isMovePaused]. */
    private fun pauseMove() {
        entityShadowRenderer?.hideShadow()
        isMovePaused = true
    }

    /**
     * Returns the move event for [inputEvent] while the move is paused, see [isMovePaused]. The
     * next translation event of any hand resumes the move, and the final release, after which the
     * affordance reports no gesture, ends it at the entity's current pose.
     */
    private fun getPausedMoveEvent(
        targetEntity: Entity,
        inputEvent: InputEvent,
        currentState: GeometryAffordanceState,
    ): MoveEvent? =
        when {
            currentState == GeometryAffordanceState.TRANSLATION ->
                when (inputEvent.action) {
                    InputEvent.Action.DOWN,
                    InputEvent.Action.MOVE -> getResumedMoveEvent(targetEntity, inputEvent)
                    // A hand left the gesture while another one keeps translating.
                    else -> null
                }
            // Another gesture, e.g. TWO_HANDED_SCALE, is still in progress.
            currentState.isGesture -> null
            inputEvent.action == InputEvent.Action.UP ||
                inputEvent.action == InputEvent.Action.CANCEL ->
                getEndMoveEventAtPose(targetEntity, inputEvent, targetEntity.getPose())
            else -> null
        }

    /**
     * Resumes the paused move with [inputEvent]'s hand, which may differ from the hand that started
     * it, at the entity's current pose so that the entity doesn't jump to that hand's ray.
     */
    private fun getResumedMoveEvent(targetEntity: Entity, inputEvent: InputEvent): MoveEvent {
        val parent: Entity = targetEntity.parent ?: activitySpaceImpl
        val currentRayInParentSpace =
            Ray(
                activitySpaceImpl.transformPositionTo(inputEvent.origin, parent),
                activitySpaceImpl.transformDirectionTo(inputEvent.direction, parent),
            )
        val currentEntityPoseInParentSpace: Pose = targetEntity.getPose()
        val currentEntityScaleInParentSpace: Vector3 = targetEntity.getScale()
        seedGrabPoint(inputEvent, parent, currentRayInParentSpace, currentEntityPoseInParentSpace)
        activePointerType = inputEvent.pointerType
        isMovePaused = false
        lastPose = currentEntityPoseInParentSpace
        lastScale = currentEntityScaleInParentSpace
        return MoveEvent(
            MoveEvent.MOVE_STATE_ONGOING,
            initialRay ?: currentRayInParentSpace,
            currentRayInParentSpace,
            currentEntityPoseInParentSpace,
            currentEntityPoseInParentSpace,
            currentEntityScaleInParentSpace,
            currentEntityScaleInParentSpace,
            initialParent ?: parent,
            null,
            null,
        )
    }

    /**
     * Seeds the grab point on [currentRayInParentSpace] so that the entity keeps its current pose
     * relative to the ray: at the distance of the input event's hit position, or of the entity if
     * the event has none (e.g., a captured MOVE event).
     */
    private fun seedGrabPoint(
        inputEvent: InputEvent,
        parent: Entity,
        currentRayInParentSpace: Ray,
        entityPoseInParentSpace: Pose,
    ) {
        val hitPosition = inputEvent.hitInfoList.firstOrNull()?.hitPosition
        hitPointToOriginDistance =
            if (hitPosition != null) {
                activitySpaceImpl
                    .transformPositionTo(hitPosition, parent)
                    .minus(currentRayInParentSpace.origin)
                    .length
            } else {
                entityPoseInParentSpace.translation.minus(currentRayInParentSpace.origin).length
            }
        val grabPoint =
            currentRayInParentSpace.origin.plus(
                currentRayInParentSpace.direction.toNormalized().times(hitPointToOriginDistance)
            )
        grabPointToCenterOffset = entityPoseInParentSpace.translation.minus(grabPoint)
    }

    /** Whether the geometry affordance reports a gesture in progress. */
    private val GeometryAffordanceState.isGesture: Boolean
        get() =
            this == GeometryAffordanceState.TRANSLATION ||
                this == GeometryAffordanceState.ROTATION ||
                this == GeometryAffordanceState.ONE_HANDED_SCALE ||
                this == GeometryAffordanceState.TWO_HANDED_SCALE

    /**
     * Resets the gesture state on [runtimeExecutor], after any input event already queued for the
     * removed [inputEventListener].
     */
    private fun resetGestureStateAfterQueuedEvents(entity: Entity) {
        runtimeExecutor.execute {
            resetMoveGestureState(entity)
            previousAffordanceState = GeometryAffordanceState.NONE
        }
    }

    /** Ends the move at [pose] rather than at the input event's ray, e.g. when it's cancelled. */
    private fun getEndMoveEventAtPose(
        targetEntity: Entity,
        inputEvent: InputEvent,
        pose: Pose,
    ): MoveEvent {
        val parent: Entity = targetEntity.parent ?: activitySpaceImpl
        val inputOriginInParentSpace: Vector3 =
            activitySpaceImpl.transformPositionTo(inputEvent.origin, parent)
        val inputDirectionInParentSpace: Vector3 =
            activitySpaceImpl.transformDirectionTo(inputEvent.direction, parent)
        val currentRayInParentSpace = Ray(inputOriginInParentSpace, inputDirectionInParentSpace)
        val currentEntityScaleInParentSpace: Vector3 = targetEntity.getScale()
        val endInitialRay = initialRay ?: currentRayInParentSpace
        val endInitialParent = initialParent ?: parent
        resetMoveGestureState(targetEntity)
        val moveEvent =
            MoveEvent(
                MoveEvent.MOVE_STATE_END,
                endInitialRay,
                currentRayInParentSpace,
                pose,
                pose,
                lastScale,
                currentEntityScaleInParentSpace,
                endInitialParent,
                null,
                null,
            )
        lastPose = pose
        lastScale = currentEntityScaleInParentSpace
        return moveEvent
    }

    private fun getTranslationMoveEvent(inputEvent: InputEvent): MoveEvent? {
        val targetEntity: Entity = entity ?: return null
        val parent: Entity = targetEntity.parent ?: activitySpaceImpl
        val inputOriginInParentSpace: Vector3 =
            activitySpaceImpl.transformPositionTo(inputEvent.origin, parent)
        val inputDirectionInParentSpace: Vector3 =
            activitySpaceImpl.transformDirectionTo(inputEvent.direction, parent)
        val normalizedDirection = inputDirectionInParentSpace.toNormalized()
        val currentRayInParentSpace = Ray(inputOriginInParentSpace, inputDirectionInParentSpace)
        val currentEntityPoseInParentSpace: Pose = targetEntity.getPose()
        val currentEntityScaleInParentSpace: Vector3 = targetEntity.getScale()
        val moveState: Int

        when (inputEvent.action) {
            InputEvent.Action.DOWN -> {
                if (
                    isMoving &&
                        activePointerType != null &&
                        inputEvent.pointerType != activePointerType
                ) {
                    return null
                }
                val hitPosition = inputEvent.hitInfoList.firstOrNull()?.hitPosition ?: return null

                moveState = MoveEvent.MOVE_STATE_START
                activePointerType = inputEvent.pointerType
                initialRay = currentRayInParentSpace
                initialParent = parent
                isMoving = true
                val hitPositionInParentSpace =
                    activitySpaceImpl.transformPositionTo(hitPosition, parent)
                hitPointToOriginDistance =
                    hitPositionInParentSpace.minus(currentRayInParentSpace.origin).length
                val initialGrabPoint =
                    inputOriginInParentSpace.plus(
                        normalizedDirection.times(hitPointToOriginDistance)
                    )
                grabPointToCenterOffset =
                    currentEntityPoseInParentSpace.translation.minus(initialGrabPoint)
            }
            InputEvent.Action.MOVE -> {
                if (!isMoving) {
                    // Translation can start without a DOWN event, e.g. when one hand releases a
                    // two-handed scale that both hands started, and hitPosition may be absent on
                    // such captured MOVE events, so seed the grab point without requiring it.
                    moveState = MoveEvent.MOVE_STATE_START
                    activePointerType = inputEvent.pointerType
                    initialRay = currentRayInParentSpace
                    initialParent = parent
                    isMoving = true
                    seedGrabPoint(
                        inputEvent,
                        parent,
                        currentRayInParentSpace,
                        currentEntityPoseInParentSpace,
                    )
                } else {
                    if (activePointerType != null && inputEvent.pointerType != activePointerType) {
                        return null
                    }
                    moveState = MoveEvent.MOVE_STATE_ONGOING
                }
            }
            InputEvent.Action.UP -> {
                if (!isMoving) return null
                if (activePointerType != null && inputEvent.pointerType != activePointerType) {
                    return null
                }
                moveState = MoveEvent.MOVE_STATE_END
            }
            InputEvent.Action.CANCEL -> {
                if (!isMoving) return null
                if (activePointerType != null && inputEvent.pointerType != activePointerType) {
                    return null
                }
                return getEndMoveEventAtPose(targetEntity, inputEvent, lastPose)
            }
            else -> return null
        }

        val grabPoint: Vector3 =
            inputOriginInParentSpace.plus(normalizedDirection.times(hitPointToOriginDistance))

        val proposedTranslationInParentSpace: Vector3 = grabPoint.plus(grabPointToCenterOffset)
        val proposedPoseInParentSpace: Pose =
            Pose(proposedTranslationInParentSpace, currentEntityPoseInParentSpace.rotation)

        val endInitialRay = initialRay ?: currentRayInParentSpace
        val endInitialParent = initialParent ?: parent
        if (moveState == MoveEvent.MOVE_STATE_END) {
            resetMoveGestureState(targetEntity)
        }

        val moveEvent =
            MoveEvent(
                moveState,
                endInitialRay,
                currentRayInParentSpace,
                if (moveState == MoveEvent.MOVE_STATE_START) proposedPoseInParentSpace
                else lastPose,
                proposedPoseInParentSpace,
                if (moveState == MoveEvent.MOVE_STATE_START) currentEntityScaleInParentSpace
                else lastScale,
                currentEntityScaleInParentSpace,
                endInitialParent,
                null,
                null,
            )

        lastPose = proposedPoseInParentSpace
        lastScale = currentEntityScaleInParentSpace
        return moveEvent
    }

    private fun updateEntityReformOptionsForMove() {
        (entity as AndroidXrEntity).updateReformOptions { reformOptions ->
            var reformFlags = ReformOptions.FLAG_POSE_RELATIVE_TO_PARENT
            reformFlags =
                if (systemMovable && !userAnchorable)
                    reformFlags or ReformOptions.FLAG_ALLOW_SYSTEM_MOVEMENT
                else reformFlags
            reformFlags =
                if (scaleInZ) reformFlags or ReformOptions.FLAG_SCALE_WITH_DISTANCE else reformFlags
            reformOptions.flags = reformFlags
            reformOptions
                .setEnabledReform(reformOptions.enabledReform or ReformOptions.ALLOW_MOVE)
                .scaleWithDistanceMode = translateScaleWithDistanceMode(scaleWithDistanceMode)
            reformOptions.currentSize = Vec3(size.width, size.height, size.depth)
        }
    }

    private fun updateReformsForPanelEntity(): Boolean {
        updateEntityReformOptionsForMove()
        // Update the size to match panel entity's current size if user hasn't explicitly set it.
        if (!isSizeExplicit) size = (entity as PanelEntity).size
        return true
    }

    private fun updateReformsForGltfEntity(): Boolean {
        (entity as GltfEntity).setReformAffordanceEnabled(
            enabled = true,
            // Ensure system movable is not handled in api-bindings.
            ReformAffordanceFlag.MOVABLE,
        )
        (entity as AndroidXrEntity).addInputEventListener(runtimeExecutor, inputEventListener)
        return true
    }

    private fun updateReformsForMeshEntity(): Boolean {
        (entity as MeshEntity).setReformAffordanceEnabled(
            enabled = true,
            reformAffordanceFlag = ReformAffordanceFlag.MOVABLE,
        )
        (entity as AndroidXrEntity).addInputEventListener(runtimeExecutor, inputEventListener)
        return true
    }

    private fun updateReformsForSurfaceEntity(): Boolean {
        updateEntityReformOptionsForMove()
        // Update the size to match surface entity's current size if user hasn't explicitly set it.
        if (!isSizeExplicit) size = (entity as SurfaceEntity).shape.dimensions
        return true
    }

    override fun onAttach(entity: Entity): Boolean {
        if (this.entity != null) {
            return false
        }
        this.entity = entity
        lastPose = entity.getPose(Space.PARENT)
        lastScale = entity.getScale(Space.PARENT)

        val success =
            when (entity) {
                is PanelEntity -> updateReformsForPanelEntity()
                is GltfEntity -> updateReformsForGltfEntity()
                is MeshEntity -> updateReformsForMeshEntity()
                is SurfaceEntity -> updateReformsForSurfaceEntity()
                else -> {
                    updateEntityReformOptionsForMove()
                    true
                }
            }

        if (success && entity !is GltfEntity && entity !is MeshEntity) {
            (entity as AndroidXrEntity).addReformEventConsumer(reformEventConsumer, runtimeExecutor)
        }
        if (userAnchorable) entityShadowRenderer?.enableShadow()
        return success
    }

    private fun cleanReformOptions(entity: AndroidXrEntity) {
        entity.updateReformOptions { reformOptions ->
            reformOptions.enabledReform =
                reformOptions.enabledReform and ReformOptions.ALLOW_MOVE.inv()
            // Clear any flags that were set by this component.
            var reformFlags = reformOptions.flags
            reformFlags =
                if (systemMovable) reformFlags and ReformOptions.FLAG_ALLOW_SYSTEM_MOVEMENT.inv()
                else reformFlags
            reformFlags =
                if (scaleInZ) reformFlags and ReformOptions.FLAG_SCALE_WITH_DISTANCE.inv()
                else reformFlags
            reformOptions.flags = reformFlags
        }
        entity.removeReformEventConsumer(reformEventConsumer)
    }

    override fun onDetach(entity: Entity) {
        when (entity) {
            is GltfEntity -> {
                entity.setReformAffordanceEnabled(enabled = false, ReformAffordanceFlag.MOVABLE)
                entity.removeInputEventListener(inputEventListener)
                resetGestureStateAfterQueuedEvents(entity)
            }
            is MeshEntity -> {
                entity.setReformAffordanceEnabled(
                    enabled = false,
                    reformAffordanceFlag = ReformAffordanceFlag.MOVABLE,
                )
                entity.removeInputEventListener(inputEventListener)
                resetGestureStateAfterQueuedEvents(entity)
            }
            is AndroidXrEntity -> cleanReformOptions(entity)
            else -> {}
        }
        previousAffordanceState = GeometryAffordanceState.NONE
        this.entity = null
        if (userAnchorable) entityShadowRenderer?.disableShadow()
    }

    override fun addMoveEventListener(moveEventListener: MoveEventListener) {
        moveEventListenersMap[moveEventListener] = runtimeExecutor
    }

    override fun addMoveEventListener(executor: Executor, moveEventListener: MoveEventListener) {
        moveEventListenersMap[moveEventListener] = executor
    }

    override fun removeMoveEventListener(moveEventListener: MoveEventListener) {
        moveEventListenersMap.remove(moveEventListener)
    }

    private fun tryRenderPlaneShadow(proposedPose: Pose, planePose: Pose) {
        if (!shouldRenderPlaneShadow()) {
            return
        }
        var shadowDim: FloatSize2d = FloatSize2d(0f, 0f)
        when (entity) {
            is BasePanelEntity -> {
                shadowDim = calculateSizesForBasePanelEntity(entity as BasePanelEntity)
            }
            is GltfEntity -> {
                shadowDim = calculateSizesForGltfEntity(entity as GltfEntity)
            }
            is MeshEntity -> {
                shadowDim = calculateSizesForMeshEntity(entity as MeshEntity)
            }
        }

        entityShadowRenderer?.updateShadow(proposedPose, planePose, shadowDim = shadowDim)
    }

    private fun shouldRenderPlaneShadow(): Boolean {
        return (entity is BasePanelEntity || entity is GltfEntity || entity is MeshEntity) &&
            userAnchorable &&
            isMoving &&
            !isMovePaused
    }

    override fun setPlanePoseForMoveUpdatePose(planePose: Pose?, moveUpdatePose: Pose) {
        if (planePose == null) {
            entityShadowRenderer?.hideShadow()
        } else {
            tryRenderPlaneShadow(moveUpdatePose, planePose)
        }
    }

    private fun calculateSizesForBasePanelEntity(panelEntity: BasePanelEntity): FloatSize2d {
        // Scale the panel shadow to the size of the PanelEntity in the activity space.
        val entityScale: Vector3 = panelEntity.worldSpaceScale
        val sizeX: Float =
            (panelEntity.size.width * entityScale.x / activitySpaceImpl.worldSpaceScale.x)
        val sizeZ: Float =
            (panelEntity.size.height * entityScale.z / activitySpaceImpl.worldSpaceScale.x)
        return FloatSize2d(sizeX, sizeZ)
    }

    private fun calculateSizesForMeshEntity(meshEntity: MeshEntity): FloatSize2d {
        val (entityScale, meshBounds) =
            runBlocking(Dispatchers.Main.immediate) {
                meshEntity.worldSpaceScale to meshEntity.meshBoundingBox
            }

        val width: Float =
            meshBounds.halfExtents.width.times(HALF_EXTENTS_MULTIPLIER) * entityScale.x /
                activitySpaceImpl.worldSpaceScale.x
        val depth: Float =
            meshBounds.halfExtents.depth.times(HALF_EXTENTS_MULTIPLIER) * entityScale.z /
                activitySpaceImpl.worldSpaceScale.x

        return FloatSize2d(width, depth)
    }

    private fun calculateSizesForGltfEntity(gltfEntity: GltfEntity): FloatSize2d {
        val (entityScale, gltfBounds) =
        // TODO(b/486738199) Check if this can be replaced with suspend
        runBlocking(Dispatchers.Main.immediate) {
                gltfEntity.worldSpaceScale to gltfEntity.gltfModelBoundingBox
            }

        // Determine the rendered width and depth of the glTF entity in the activity space
        // to scale the gLTF shadow accordingly
        val width: Float =
            gltfBounds.halfExtents.width.times(HALF_EXTENTS_MULTIPLIER) * entityScale.x /
                activitySpaceImpl.worldSpaceScale.x
        val depth: Float =
            gltfBounds.halfExtents.depth.times(HALF_EXTENTS_MULTIPLIER) * entityScale.z /
                activitySpaceImpl.worldSpaceScale.x

        return FloatSize2d(width, depth)
    }

    companion object {
        // Multiplier to convert half extents to full width/depth.
        private const val HALF_EXTENTS_MULTIPLIER: Float = 2.0f

        private fun translateScaleWithDistanceMode(
            @MovableComponent.ScaleWithDistanceMode scale: Int
        ): Int {
            if (scale == MovableComponent.ScaleWithDistanceMode.DMM) {
                return ReformOptions.SCALE_WITH_DISTANCE_MODE_DMM
            }
            return ReformOptions.SCALE_WITH_DISTANCE_MODE_DEFAULT
        }
    }
}
