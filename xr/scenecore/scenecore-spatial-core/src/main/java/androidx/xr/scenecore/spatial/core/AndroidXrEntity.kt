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

import android.content.Context
import androidx.annotation.GuardedBy
import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.runtime.ActivitySpace
import androidx.xr.scenecore.runtime.CleanupAction
import androidx.xr.scenecore.runtime.Entity
import androidx.xr.scenecore.runtime.GeometryAffordanceState
import androidx.xr.scenecore.runtime.GltfEntity
import androidx.xr.scenecore.runtime.HitTestResult
import androidx.xr.scenecore.runtime.InputEventListener
import androidx.xr.scenecore.runtime.MeshEntity
import androidx.xr.scenecore.runtime.PerceptionSpaceScenePose
import androidx.xr.scenecore.runtime.PointerCaptureComponent
import androidx.xr.scenecore.runtime.ScenePose
import androidx.xr.scenecore.runtime.Space
import androidx.xr.scenecore.runtime.SpaceValue
import androidx.xr.scenecore.runtime.impl.BaseEntity
import com.android.extensions.xr.XrExtensions
import com.android.extensions.xr.function.Consumer
import com.android.extensions.xr.node.InputEvent
import com.android.extensions.xr.node.Node
import com.android.extensions.xr.node.ReformEvent
import com.android.extensions.xr.node.ReformOptions
import java.lang.ref.WeakReference
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.ScheduledExecutorService

/**
 * Implementation of a JXR SceneCore Entity that wraps an android XR extension Node.
 *
 * This should not be created on its own but should be inherited by objects that need to wrap an
 * Android extension node.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
// TODO(b/452961674): Review RestrictTo annotations in SceneCore.
public abstract class AndroidXrEntity(
    context: Context?,
    // Returns the underlying extension Node for the Entity.
    @JvmField internal val node: Node,
    @JvmField protected val extensions: XrExtensions,
    @JvmField protected val sceneNodeRegistry: SceneNodeRegistry,
    @JvmField protected val scheduledExecutor: ScheduledExecutorService,
) : BaseEntity(context), Entity {

    // Visible for testing
    @VisibleForTesting
    internal val inputEventListenerMap: MutableMap<InputEventListener, Executor> =
        ConcurrentHashMap()
    internal var pointerCaptureInputEventListener: Optional<InputEventListener> = Optional.empty()
    internal var pointerCaptureExecutor: Optional<Executor> = Optional.empty()
    public val reformEventConsumerMap: MutableMap<Consumer<ReformEvent>, Executor> =
        ConcurrentHashMap()
    private val reformLock = Any()
    @GuardedBy("reformLock") private var reformOptions: ReformOptions? = null

    private val androidXrCleanupAction: AndroidXrEntityCleanupAction

    init {
        sceneNodeRegistry.setEntityForNode(node, this)
        androidXrCleanupAction = AndroidXrEntityCleanupAction(node, extensions, sceneNodeRegistry)
        registerCleanup(scheduledExecutor, androidXrCleanupAction)
    }

    private class AndroidXrEntityCleanupAction(
        node: Node,
        extensions: XrExtensions,
        sceneNodeRegistry: SceneNodeRegistry,
    ) :
        CleanupAction({
            node.stopListeningForInput()
            extensions.createNodeTransaction().use { transaction ->
                transaction.disableReform(node).apply()
            }
            sceneNodeRegistry.removeEntityForNode(node)
        })

    override var parent: Entity?
        get() = super.parent
        set(newParent) {
            if (newParent != null && newParent !is AndroidXrEntity) {
                return
            }
            super.parent = newParent

            extensions.createNodeTransaction().use { transaction ->
                if (newParent == null) {
                    @Suppress("UNUSED_VARIABLE") val unused = transaction.setParent(node, null)
                } else {
                    @Suppress("UNUSED_VARIABLE")
                    val unused = transaction.setParent(node, newParent.node)
                }
                transaction.apply()
            }
            sceneNodeRegistry.onNodeHierarchyChanged?.invoke()
        }

    override fun getPose(@SpaceValue relativeTo: Int): Pose {
        return when (relativeTo) {
            Space.PARENT -> super<BaseEntity>.getPose(relativeTo)
            Space.ACTIVITY -> activitySpacePose
            Space.REAL_WORLD -> poseInPerceptionSpace
            else -> throw IllegalArgumentException("Unsupported relativeTo value: $relativeTo")
        }
    }

    override fun setPose(pose: Pose, @SpaceValue relativeTo: Int) {
        val localPose: Pose =
            when (relativeTo) {
                Space.PARENT -> pose
                Space.ACTIVITY -> getLocalPoseForActivitySpacePose(pose)
                Space.REAL_WORLD -> getLocalPoseForPerceptionSpacePose(pose)
                else -> throw IllegalArgumentException("Unsupported relativeTo value: $relativeTo")
            }
        super<BaseEntity>.setPose(localPose, Space.PARENT)

        extensions.createNodeTransaction().use { transaction ->
            transaction
                .setPosition(
                    node,
                    localPose.translation.x,
                    localPose.translation.y,
                    localPose.translation.z,
                )
                .setOrientation(
                    node,
                    localPose.rotation.x,
                    localPose.rotation.y,
                    localPose.rotation.z,
                    localPose.rotation.w,
                )
                .apply()
        }
    }

    override fun setScale(scale: Vector3, @SpaceValue relativeTo: Int) {
        super<BaseEntity>.setScale(scale, relativeTo)
        val localScale = super<BaseEntity>.getScale(Space.PARENT)
        extensions.createNodeTransaction().use { transaction ->
            transaction.setScale(node, localScale.x, localScale.y, localScale.z).apply()
        }
    }

    private val poseInPerceptionSpace: Pose
        get() {
            val perceptionSpaceScenePose =
                sceneNodeRegistry
                    .getSystemSpaceScenePoseOfType(PerceptionSpaceScenePose::class.java)[0]
            return transformPoseTo(Pose(), perceptionSpaceScenePose)
        }

    private fun getLocalPoseForActivitySpacePose(pose: Pose): Pose {
        if (parent !is AndroidXrEntity) {
            throw IllegalStateException(
                "Cannot get pose in Activity Space with a non-AndroidXrEntity parent"
            )
        }
        val xrParent = parent as AndroidXrEntity
        val activitySpace =
            sceneNodeRegistry.getSystemSpaceScenePoseOfType(ActivitySpace::class.java)[0]
        return activitySpace.transformPoseTo(pose, xrParent)
    }

    private fun getLocalPoseForPerceptionSpacePose(pose: Pose): Pose {
        if (parent !is AndroidXrEntity) {
            throw IllegalStateException(
                "Cannot get pose in Activity Space with a non-AndroidXrEntity parent"
            )
        }
        val xrParent = parent as AndroidXrEntity
        val perceptionSpaceScenePose =
            sceneNodeRegistry.getSystemSpaceScenePoseOfType(PerceptionSpaceScenePose::class.java)[0]
        return perceptionSpaceScenePose.transformPoseTo(pose, xrParent)
    }

    override fun setAlpha(alpha: Float) {
        super<BaseEntity>.setAlpha(alpha)

        extensions.createNodeTransaction().use { transaction ->
            transaction.setAlpha(node, super<BaseEntity>.getAlpha()).apply()
        }
    }

    override fun setHidden(hidden: Boolean) {
        synchronized(reformLock) {
            super.setHidden(hidden)

            extensions.createNodeTransaction().use { transaction ->
                val currentReformOptions = reformOptions
                if (currentReformOptions != null) {
                    if (hidden || currentReformOptions.enabledReform == 0) {
                        // Since this entity is being hidden or has no enabled reform options,
                        // disable reform and the highlights around the node.
                        @Suppress("UNUSED_VARIABLE") val unused = transaction.disableReform(node)
                    } else {
                        // Enables reform and the highlights around the node.
                        @Suppress("UNUSED_VARIABLE")
                        val unused = transaction.enableReform(node, currentReformOptions)
                    }
                }
                transaction.setVisibility(node, !hidden).apply()
            }
        }
    }

    override fun addInputEventListener(executor: Executor?, listener: InputEventListener) {
        maybeSetupInputListeners()
        inputEventListenerMap[listener] = executor ?: scheduledExecutor
    }

    /**
     * Request pointer capture for this Entity, using the given interfaces to propagate state and
     * captured input.
     *
     * <p>Returns true if a new pointer capture session was requested. Returns false if there is
     * already a previously existing pointer capture session as only one can be supported at a given
     * time.
     */
    public fun requestPointerCapture(
        executor: Executor,
        eventListener: InputEventListener,
        stateListener: PointerCaptureComponent.StateListener,
    ): Boolean {
        if (pointerCaptureInputEventListener.isPresent) {
            return false
        }
        node.requestPointerCapture(executor) { pcState ->
            when (pcState) {
                Node.POINTER_CAPTURE_STATE_PAUSED ->
                    stateListener.onStateChanged(
                        PointerCaptureComponent.PointerCaptureState.POINTER_CAPTURE_STATE_PAUSED
                    )
                Node.POINTER_CAPTURE_STATE_ACTIVE ->
                    stateListener.onStateChanged(
                        PointerCaptureComponent.PointerCaptureState.POINTER_CAPTURE_STATE_ACTIVE
                    )
                Node.POINTER_CAPTURE_STATE_STOPPED ->
                    stateListener.onStateChanged(
                        PointerCaptureComponent.PointerCaptureState.POINTER_CAPTURE_STATE_STOPPED
                    )
                else -> throw IllegalStateException("Invalid state received for pointer capture")
            }
        }

        addPointerCaptureInputListener(executor, eventListener)
        return true
    }

    private fun addPointerCaptureInputListener(
        executor: Executor,
        eventListener: InputEventListener,
    ) {
        maybeSetupInputListeners()
        pointerCaptureInputEventListener = Optional.of(eventListener)
        pointerCaptureExecutor = Optional.ofNullable(executor)
    }

    private fun maybeSetupInputListeners() {
        // Only set up the listener if it doesn't already exist.
        if (inputEventListenerMap.isEmpty() && pointerCaptureInputEventListener.isEmpty) {
            val weakThis = WeakReference(this)
            node.listenForInput(scheduledExecutor) { inputEvent ->
                weakThis.get()?.handleInputEvent(inputEvent)
            }
        }
    }

    /** Handles an incoming input event from the underlying node and dispatches it appropriately. */
    public fun handleInputEvent(xrInputEvent: InputEvent) {
        if (xrInputEvent.dispatchFlags == InputEvent.DISPATCH_FLAG_CAPTURED_POINTER) {
            dispatchCapturedPointerEvent(xrInputEvent)
        } else {
            dispatchStandardEvent(xrInputEvent)
        }
    }

    /**
     * Dispatches an input event for a [GltfEntity] or [MeshEntity] together with the geometry
     * affordance snapshot read synchronously from the renderer when the event was forwarded.
     *
     * The snapshot is applied on [scheduledExecutor], which runs tasks one at a time in the order
     * they were posted, so listeners on that executor see this event's snapshot even when later
     * input events (e.g., dual-hand streams) arrive before they run. Like the event itself, the
     * snapshot is dropped while no input listener is registered, since nothing would observe it.
     */
    public fun handleGeometryInputEvent(
        xrInputEvent: InputEvent,
        affordanceState: GeometryAffordanceState,
        recommendedScale: Vector3,
        recommendedRotation: Quaternion,
    ) {
        if (inputEventListenerMap.isNotEmpty()) {
            scheduledExecutor.execute {
                applyGeometryAffordanceSnapshot(
                    affordanceState,
                    recommendedScale,
                    recommendedRotation,
                )
            }
        }
        handleInputEvent(xrInputEvent)
    }

    /**
     * Resets the geometry affordance snapshot to its initial values once the input events already
     * queued on [scheduledExecutor] have been handled.
     */
    public fun resetGeometryAffordanceState() {
        scheduledExecutor.execute {
            applyGeometryAffordanceSnapshot(
                GeometryAffordanceState.NONE,
                getScale(),
                Quaternion.Identity,
            )
        }
    }

    /**
     * Stores the geometry affordance snapshot of an input event. Overridden by the [GltfEntity] and
     * [MeshEntity] implementations.
     */
    internal open fun applyGeometryAffordanceSnapshot(
        affordanceState: GeometryAffordanceState,
        recommendedScale: Vector3,
        recommendedRotation: Quaternion,
    ) {}

    /** Dispatches an event to the active pointer capture listener. */
    private fun dispatchCapturedPointerEvent(xrInputEvent: InputEvent) {
        pointerCaptureInputEventListener.ifPresent { listener ->
            val runtimeEvent = RuntimeUtils.getInputEvent(xrInputEvent, sceneNodeRegistry)
            val executor = pointerCaptureExecutor.orElse(scheduledExecutor)
            executor.execute { listener.onInputEvent(runtimeEvent) }
        }
    }

    /** Dispatches an event to all standard input listeners. */
    private fun dispatchStandardEvent(xrInputEvent: InputEvent) {
        if (inputEventListenerMap.isEmpty()) return
        val runtimeEvent = RuntimeUtils.getInputEvent(xrInputEvent, sceneNodeRegistry)
        inputEventListenerMap.forEach { (listener, executor) ->
            executor.execute { listener.onInputEvent(runtimeEvent) }
        }
    }

    override fun removeInputEventListener(listener: InputEventListener) {
        inputEventListenerMap.remove(listener)
        maybeStopListeningForInput()
    }

    /** Stop any pointer capture requests on this Entity. */
    public fun stopPointerCapture() {
        node.stopPointerCapture()
        pointerCaptureInputEventListener = Optional.empty()
        pointerCaptureExecutor = Optional.empty()
        maybeStopListeningForInput()
    }

    private fun maybeStopListeningForInput() {
        if (inputEventListenerMap.isEmpty() && pointerCaptureInputEventListener.isEmpty) {
            node.stopListeningForInput()
        }
    }

    override fun dispose() {
        inputEventListenerMap.clear()
        reformEventConsumerMap.clear()
        super.dispose()
    }

    /**
     * Handles the logic for a reform event. This is in a separate method to be called from a weak
     * reference to avoid memory leaks.
     */
    private fun handleReformEvent(reformEvent: ReformEvent) {
        val shouldApplySystemMovement =
            synchronized(reformLock) {
                val currentReformOptions = reformOptions
                currentReformOptions != null &&
                    (currentReformOptions.enabledReform and ReformOptions.ALLOW_MOVE) != 0 &&
                    (currentReformOptions.flags and ReformOptions.FLAG_ALLOW_SYSTEM_MOVEMENT) != 0
            }
        if (shouldApplySystemMovement) {
            // Update the cached pose of the entity.
            super<BaseEntity>.setPose(
                Pose(
                    Vector3(
                        reformEvent.proposedPosition.x,
                        reformEvent.proposedPosition.y,
                        reformEvent.proposedPosition.z,
                    ),
                    Quaternion(
                        reformEvent.proposedOrientation.x,
                        reformEvent.proposedOrientation.y,
                        reformEvent.proposedOrientation.z,
                        reformEvent.proposedOrientation.w,
                    ),
                ),
                Space.PARENT,
            )
            // Update the cached scale of the entity.
            super.setScaleInternal(
                Vector3(
                    reformEvent.proposedScale.x,
                    reformEvent.proposedScale.y,
                    reformEvent.proposedScale.z,
                )
            )
        }
        reformEventConsumerMap.forEach { (eventConsumer, consumerExecutor) ->
            consumerExecutor.execute { eventConsumer.accept(reformEvent) }
        }
    }

    /**
     * Gets the reform options for this entity.
     *
     * @return The reform options for this entity.
     */
    @VisibleForTesting
    internal fun getReformOptions(): ReformOptions {
        synchronized(reformLock) {
            var currentReformOptions = reformOptions
            if (currentReformOptions == null) {
                val weakThis = WeakReference(this)
                val reformEventConsumer = Consumer { reformEvent: ReformEvent ->
                    val entity = weakThis.get()
                    entity?.handleReformEvent(reformEvent)
                }
                currentReformOptions =
                    extensions.createReformOptions(scheduledExecutor, reformEventConsumer)
                reformOptions = currentReformOptions
            }
            return currentReformOptions
        }
    }

    /**
     * Applies the entity's current [ReformOptions] to its underlying node. Does nothing if reform
     * options have not been initialized yet, and disables reform when no reform options are enabled
     * or while the entity is hidden.
     */
    public fun updateReformOptions() {
        synchronized(reformLock) {
            val currentReformOptions = reformOptions ?: return
            extensions.createNodeTransaction().use { transaction ->
                if (currentReformOptions.enabledReform == 0 || isHidden(includeParents = false)) {
                    // Disables reform and the highlights around the node.
                    @Suppress("UNUSED_VARIABLE") val unused = transaction.disableReform(node)
                } else {
                    // Enables reform and the highlights around the node.
                    @Suppress("UNUSED_VARIABLE")
                    val unused = transaction.enableReform(node, currentReformOptions)
                }
                transaction.apply()
            }
        }
    }

    /**
     * Mutates the entity's [ReformOptions] and applies the updated options atomically under
     * [reformLock].
     */
    internal fun updateReformOptions(mutate: (ReformOptions) -> Unit) {
        synchronized(reformLock) {
            mutate(getReformOptions())
            updateReformOptions()
        }
    }

    public fun addReformEventConsumer(
        reformEventConsumer: Consumer<ReformEvent>,
        executor: Executor?,
    ) {
        val finalExecutor = executor ?: this.scheduledExecutor
        reformEventConsumerMap[reformEventConsumer] = finalExecutor
    }

    public fun removeReformEventConsumer(reformEventConsumer: Consumer<ReformEvent>) {
        reformEventConsumerMap.remove(reformEventConsumer)
    }

    override suspend fun hitTest(
        origin: Vector3,
        direction: Vector3,
        @ScenePose.HitTestFilterValue hitTestFilter: Int,
    ): HitTestResult {
        // Hit tests need to be issued in the activity space then converted to the entity's space.
        val activitySpace =
            sceneNodeRegistry.getSystemSpaceScenePoseOfType(ActivitySpace::class.java).firstOrNull()
                ?: throw IllegalStateException("ActivitySpace is null")
        return activitySpace.hitTestRelativeToActivityPose(origin, direction, hitTestFilter, this)
    }

    public open fun getNode(): Node = node
}
