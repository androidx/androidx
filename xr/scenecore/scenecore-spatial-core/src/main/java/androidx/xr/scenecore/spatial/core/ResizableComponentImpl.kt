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

import android.os.Handler
import android.os.Looper
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.runtime.Dimensions
import androidx.xr.scenecore.runtime.Entity
import androidx.xr.scenecore.runtime.GeometryAffordanceState
import androidx.xr.scenecore.runtime.GltfEntity
import androidx.xr.scenecore.runtime.InputEventListener
import androidx.xr.scenecore.runtime.MeshEntity
import androidx.xr.scenecore.runtime.PanelEntity
import androidx.xr.scenecore.runtime.ReformAffordanceFlag
import androidx.xr.scenecore.runtime.ResizableComponent
import androidx.xr.scenecore.runtime.ResizeEvent
import androidx.xr.scenecore.runtime.ResizeEventListener
import androidx.xr.scenecore.runtime.Space
import androidx.xr.scenecore.runtime.SurfaceEntity
import com.android.extensions.xr.XrExtensions
import com.android.extensions.xr.function.Consumer
import com.android.extensions.xr.node.ReformEvent
import com.android.extensions.xr.node.ReformOptions
import com.android.extensions.xr.node.Vec3
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.BiConsumer
import kotlin.math.max
import kotlin.math.min

/** Whether [ResizableComponent.geometryGestureType] is a known, enabled gesture type. */
internal val ResizableComponent.isGeometryGestureEnabled: Boolean
    get() =
        geometryGestureType == ResizableComponent.GeometryGestureType.ONE_HANDED ||
            geometryGestureType == ResizableComponent.GeometryGestureType.TWO_HANDED ||
            geometryGestureType == ResizableComponent.GeometryGestureType.ALL

/** Implementation of ResizableComponent. */
internal class ResizableComponentImpl(
    private val executor: ExecutorService,
    private val xrExtensions: XrExtensions,
    minSize: Dimensions,
    maxSize: Dimensions,
) : ResizableComponent {
    private val resizeEventListenerMap = ConcurrentHashMap<ResizeEventListener, Executor>()
    private val isContentHidden = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())
    // Visible for testing.
    var reformEventConsumer: Consumer<ReformEvent>? = null
    private var entity: Entity? = null
    internal val isAttached: Boolean
        get() = entity != null

    private val Entity?.usesSystemReformOptions: Boolean
        get() = this != null && this !is GltfEntity && this !is MeshEntity

    private var isGeometryInputListenerRegistered = false

    /**
     * The geometry affordance state observed on the previous input event. Only accessed on
     * [executor]: by [inputEventListener], and by [resetAffordanceStateAfterQueuedEvents] when the
     * geometry gesture type is disabled or the component is detached.
     */
    private var previousAffordanceState = GeometryAffordanceState.NONE

    // Scales at the start of the current geometry scale gesture, and the last reported size.
    private var startScale = Vector3.One
    private var startRecommendedScale = 1f
    private var lastSize = Vector3.One

    /**
     * Translates the geometry affordance state of the attached [GltfEntity] or [MeshEntity] into
     * [ResizeEvent]s.
     *
     * The resize state is derived exactly once per input event, before fanning out to the listener
     * executors, so that every registered listener observes the same START/ONGOING/END transition
     * and the transition is tracked even while no listener is registered.
     */
    private val inputEventListener = InputEventListener {
        val currentEntity = entity
        val (currentState, scale) =
            when (currentEntity) {
                is GltfEntity ->
                    currentEntity.affordanceState to currentEntity.recommendedAffordanceScale
                is MeshEntity ->
                    currentEntity.affordanceState to currentEntity.recommendedAffordanceScale
                // The component was detached while this event was queued, or the entity does not
                // support geometry affordances; there is nothing to report.
                else -> return@InputEventListener
            }
        val isResizing = isAllowedResizeState(currentState)
        val wasResizing = isAllowedResizeState(previousAffordanceState)
        // The recommended scale isn't in the entity's parent space, so only apply its change since
        // the gesture (or one-/two-handed segment) started to the entity's scale.
        if (isResizing && currentState != previousAffordanceState) {
            startScale = if (wasResizing) lastSize else currentEntity.getScale(Space.PARENT)
            startRecommendedScale = scale.x
        }
        previousAffordanceState = currentState

        val resizeState =
            when {
                isResizing && wasResizing -> ResizeEvent.ResizeState.RESIZE_STATE_ONGOING
                isResizing -> ResizeEvent.ResizeState.RESIZE_STATE_START
                wasResizing -> ResizeEvent.ResizeState.RESIZE_STATE_END
                else -> return@InputEventListener
            }
        lastSize = startScale * (scale.x / max(startRecommendedScale, 1e-6f))
        val resizeEvent = ResizeEvent(resizeState, Dimensions(lastSize.x, lastSize.y, lastSize.z))
        resizeEventListenerMap.forEach { (listener: ResizeEventListener, listenerExecutor: Executor)
            ->
            listenerExecutor.execute { listener.onResizeEvent(resizeEvent) }
        }
    }

    /**
     * Returns whether [state] is a scaling gesture that is permitted by the current
     * [geometryGestureType].
     */
    private fun isAllowedResizeState(state: GeometryAffordanceState): Boolean =
        when (state) {
            GeometryAffordanceState.ONE_HANDED_SCALE ->
                interactionMode == ResizableComponent.GeometryGestureType.ONE_HANDED ||
                    interactionMode == ResizableComponent.GeometryGestureType.ALL
            GeometryAffordanceState.TWO_HANDED_SCALE ->
                interactionMode == ResizableComponent.GeometryGestureType.TWO_HANDED ||
                    interactionMode == ResizableComponent.GeometryGestureType.ALL
            else -> false
        }

    private var currentMinSize = dimsClampPositive(minSize, DIMS_ZERO)
    override var minimumSize: Dimensions
        get() = currentMinSize
        set(value) {
            val minSize = dimsClampPositive(value, currentMinSize)
            var updateMin = false
            if (currentMinSize != minSize) {
                currentMinSize = minSize
                updateMin = true
            }

            var updateMax = false
            if (updateMin && dimsAnyLessThen(currentMaxSize, currentMinSize)) {
                currentMaxSize = dimsMax(currentMaxSize, currentMinSize)
                updateMax = true
            }

            if (!entity.usesSystemReformOptions) {
                return
            }

            if (updateMin) {
                (entity as AndroidXrEntity).updateReformOptions { reformOptions ->
                    reformOptions.minimumSize = dimsToVec3(currentMinSize)
                    if (updateMax) {
                        reformOptions.maximumSize = dimsToVec3(currentMaxSize)
                    }
                }
            }
        }

    var currentMaxSize = dimsClampPositive(maxSize, DIMS_INF)
    override var maximumSize: Dimensions
        get() = currentMaxSize
        set(value) {
            val maxSize = dimsClampPositive(value, currentMaxSize)
            var updateMax = false
            if (currentMaxSize != maxSize) {
                currentMaxSize = maxSize
                updateMax = true
            }

            var updateMin = false
            if (updateMax && dimsAnyLessThen(currentMaxSize, currentMinSize)) {
                currentMinSize = dimsMin(currentMaxSize, currentMinSize)
                updateMin = true
            }

            if (!entity.usesSystemReformOptions) {
                return
            }

            if (updateMax) {
                (entity as AndroidXrEntity).updateReformOptions { reformOptions ->
                    reformOptions.maximumSize = dimsToVec3(currentMaxSize)
                    if (updateMin) {
                        reformOptions.minimumSize = dimsToVec3(currentMinSize)
                    }
                }
            }
        }

    var interactionMode: Int = ResizableComponent.GeometryGestureType.ALL
    override var geometryGestureType: Int
        get() = interactionMode
        set(value) {
            interactionMode = value
            val currentEntity = entity
            if (currentEntity is GltfEntity || currentEntity is MeshEntity) {
                if (isGeometryGestureEnabled) {
                    enableGeometryCollider(currentEntity)
                    setGeometryReformAffordanceEnabled(currentEntity, enabled = true)
                    if (!isGeometryInputListenerRegistered) {
                        currentEntity.addInputEventListener(executor, inputEventListener)
                        isGeometryInputListenerRegistered = true
                    }
                } else {
                    setGeometryReformAffordanceEnabled(currentEntity, enabled = false)
                    if (isGeometryInputListenerRegistered) {
                        currentEntity.removeInputEventListener(inputEventListener)
                        isGeometryInputListenerRegistered = false
                    }
                    resetAffordanceStateAfterQueuedEvents()
                    disableGeometryColliderIfUnused(currentEntity, excludingComponent = this)
                }
            }
        }

    /**
     * Resets [previousAffordanceState] on [executor], after any input event already queued for the
     * removed [inputEventListener], so that such an event can't overwrite the reset.
     */
    private fun resetAffordanceStateAfterQueuedEvents() {
        executor.execute { previousAffordanceState = GeometryAffordanceState.NONE }
    }

    /**
     * The initializer sanitizes the provided minimum and maximum sizes to ensure they are valid.
     * Any negative values in `minSize` and `maxSize` are clamped to 0. Any `Float.NaN` values are
     * replaced with 0 for `minSize` and [Float.POSITIVE_INFINITY] for `maxSize`.
     *
     * Furthermore, it ensures that the maximum size is always greater than or equal to the minimum
     * size for each dimension. If any dimension of the provided `maxSize` is smaller than the
     * corresponding dimension of `minSize` after sanitization, that dimension of the maximum size
     * will be adjusted to be equal to the minimum size's dimension.
     */
    init {
        if (dimsAnyLessThen(currentMinSize, currentMaxSize)) {
            currentMaxSize = dimsMax(currentMinSize, currentMaxSize)
        }
    }

    private var currentSize = DIMS_ONE

    override var size: Dimensions
        get() = currentSize
        set(value) {
            // TODO: b/350821054 - Implement synchronization policy around Entity/Component updates.
            val outOfDate = updateAndSanitizeCurrentSize(value)
            if (!outOfDate || !entity.usesSystemReformOptions) {
                return
            }

            (entity as AndroidXrEntity).updateReformOptions { reformOptions ->
                reformOptions.currentSize = dimsToVec3(size)
                if (fixedAspectRatio != 0f) {
                    reformOptions.fixedAspectRatio = fixedAspectRatio
                }
            }
        }

    private var fixedAspectRatio = 0.0f

    override var isFixedAspectRatioEnabled: Boolean
        get() = fixedAspectRatio != 0f
        set(value) {
            val initialFixedAspectRatio = fixedAspectRatio
            updateFixedAspectRatio(value)
            // Return early if there was no update.
            if (fixedAspectRatio == initialFixedAspectRatio) {
                return
            }
            if (!entity.usesSystemReformOptions) {
                return
            }
            (entity as AndroidXrEntity).updateReformOptions { reformOptions ->
                reformOptions.fixedAspectRatio = fixedAspectRatio
            }
        }

    override var autoHideContent = true
    override var autoUpdateSize = true
    override var forceShowResizeOverlay = false
        set(value) {
            if (entity == null || field == value) {
                return
            }
            if (entity.usesSystemReformOptions) {
                (entity as AndroidXrEntity).updateReformOptions { reformOptions ->
                    reformOptions.forceShowResizeOverlay = value
                }
            }
            field = value
        }

    /**
     * Sanitizes and sets the internal current size.
     *
     * Any `NaN` dimension in the input is replaced with the corresponding value from the existing
     * component size. Also updates the fixed aspect ratio if enabled.
     *
     * @param newSize The new dimensions to set.
     */
    private fun updateAndSanitizeCurrentSize(newSize: Dimensions): Boolean {
        val updatedSize = dimsClampPositive(newSize, currentSize)

        if (updatedSize == currentSize) {
            return false
        }

        currentSize = updatedSize
        // Update the fixed aspect ratio if it is enabled.
        if (fixedAspectRatio != 0f) {
            updateFixedAspectRatio(true)
        }
        return true
    }

    private fun updateFixedAspectRatio(fixedAspectRatioEnabled: Boolean) {
        var updatedFixedAspectRatio = 0f
        // Update the fixed aspect ratio based on the current size, or the default size if no
        // current size was set.
        if (fixedAspectRatioEnabled) {
            updatedFixedAspectRatio = currentSize.width / currentSize.height
        }
        fixedAspectRatio = updatedFixedAspectRatio
    }

    private val onSetSizeCompleteListener = Runnable {
        if (autoHideContent) {
            restoreEntityContent()
        }
    }

    override fun onAttach(entity: Entity): Boolean {
        if (this.entity != null) {
            return false
        }

        // Gltf and Mesh entities are resized through the geometry affordance drawn by the rendering
        // layer rather than through the system reform overlay, so their reform options are left
        // untouched.
        if (entity is GltfEntity || entity is MeshEntity) {
            this.entity = entity
            if (isGeometryGestureEnabled) {
                enableGeometryCollider(entity)
                setGeometryReformAffordanceEnabled(entity, enabled = true)
                entity.addInputEventListener(executor, inputEventListener)
                isGeometryInputListenerRegistered = true
            }
            return true
        }

        var entitySize: Dimensions? = null
        if (entity is PanelEntity) {
            entitySize = entity.size
        } else if (entity is SurfaceEntity) {
            when (val shape = entity.shape) {
                is SurfaceEntity.Shape.Quad -> {
                    entitySize = shape.dimensions
                }
                is SurfaceEntity.Shape.CurvedRect -> {
                    // Use the unbent 2D canvas extents rather than the curved 3D bounding box
                    // (shape.dimensions) for the planar resize affordance.
                    entitySize = Dimensions(shape.extents.width, shape.extents.height, 0f)
                }
            }
        }

        if (entity is BasePanelEntity) {
            entity.addOnSetSizeCompleteListener(executor, onSetSizeCompleteListener)
        }

        if (entitySize != null) {
            updateAndSanitizeCurrentSize(entitySize)
        }

        (entity as AndroidXrEntity).updateReformOptions { reformOptions ->
            reformOptions.enabledReform = reformOptions.enabledReform or ReformOptions.ALLOW_RESIZE
            // The compositor rejects reform on a descendant of a head-following node unless the
            // reform reports parent-relative poses, since task-space poses there would reveal the
            // user's head pose. Resize start events carry a pose too, so always request
            // parent-relative poses, as MovableComponentImpl does. The flag is not cleared on
            // detach: nothing this component reads depends on it, and a co-attached
            // MovableComponent relies on it being set.
            reformOptions.flags = reformOptions.flags or ReformOptions.FLAG_POSE_RELATIVE_TO_PARENT

            if (entitySize != null) {
                reformOptions.currentSize = dimsToVec3(size)
            }

            reformOptions
                .setMinimumSize(dimsToVec3(minimumSize))
                .setMaximumSize(dimsToVec3(maximumSize))
                .setFixedAspectRatio(fixedAspectRatio)
                .forceShowResizeOverlay = forceShowResizeOverlay
        }
        reformEventConsumer?.let { entity.addReformEventConsumer(it, executor) }

        this.entity = entity
        return true
    }

    override fun onDetach(entity: Entity) {
        if (entity is GltfEntity || entity is MeshEntity) {
            this.entity = null
            setGeometryReformAffordanceEnabled(entity, enabled = false)
            if (isGeometryInputListenerRegistered) {
                entity.removeInputEventListener(inputEventListener)
                isGeometryInputListenerRegistered = false
            }
            resetAffordanceStateAfterQueuedEvents()
            disableGeometryColliderIfUnused(entity, excludingComponent = this)
            return
        }

        // Restore the entity's alpha synchronously here rather than calling restoreEntityContent().
        // Since restoreEntityContent() posts to the main thread, the asynchronous task might
        // execute after 'this.entity' has already been set to null below, resulting in a failure to
        // restore the UI.
        if (isContentHidden.compareAndSet(true, false)) {
            val androidXrEntity = entity as AndroidXrEntity
            xrExtensions.createNodeTransaction().use { transaction ->
                transaction.setAlpha(androidXrEntity.getNode(), androidXrEntity.getAlpha()).apply()
            }
        }

        (entity as AndroidXrEntity).updateReformOptions { reformOptions ->
            reformOptions.enabledReform =
                reformOptions.enabledReform and ReformOptions.ALLOW_RESIZE.inv()
        }
        if (entity is BasePanelEntity) {
            entity.removeOnSetSizeCompleteListener(onSetSizeCompleteListener)
        }
        reformEventConsumer?.let { entity.removeReformEventConsumer(it) }
        this.entity = null
        mainHandler.removeCallbacksAndMessages(null)
    }

    /** Toggles the resizable geometry affordance of a [GltfEntity] or [MeshEntity]. */
    private fun setGeometryReformAffordanceEnabled(entity: Entity, enabled: Boolean) {
        when (entity) {
            is GltfEntity ->
                entity.setReformAffordanceEnabled(enabled, ReformAffordanceFlag.RESIZABLE)
            is MeshEntity ->
                entity.setReformAffordanceEnabled(enabled, ReformAffordanceFlag.RESIZABLE)
        }
    }

    private fun hideEntityContent() {
        if (isContentHidden.compareAndSet(false, true)) {
            mainHandler.post {
                // Double-check the state to ensure we don't hide the content if it was already
                // restored (e.g., by onDetach) while this task was in the queue.
                if (!isContentHidden.get()) return@post

                val currentEntity = entity as? AndroidXrEntity ?: return@post
                xrExtensions.createNodeTransaction().use { transaction ->
                    transaction.setAlpha(currentEntity.getNode(), 0f).apply()
                }
            }
        }
    }

    private fun restoreEntityContent() {
        if (isContentHidden.compareAndSet(true, false)) {
            mainHandler.post {
                // Double-check the state to ensure we don't restore the content if it was
                // hidden again (e.g., by another rapid resize event) while this task was in the
                // queue.
                if (isContentHidden.get()) return@post

                val currentEntity = entity as? AndroidXrEntity ?: return@post
                xrExtensions.createNodeTransaction().use { transaction ->
                    transaction.setAlpha(currentEntity.getNode(), currentEntity.getAlpha()).apply()
                }
            }
        }
    }

    private val localReformEventConsumer: Consumer<ReformEvent> = Consumer { reformEvent ->
        if (reformEvent.type != ReformEvent.REFORM_TYPE_RESIZE) {
            if (isContentHidden.get()) {
                restoreEntityContent()
            }
            return@Consumer
        }
        val proposedSize: Dimensions =
            dimsClamp(vec3ToDims(reformEvent.proposedSize), minimumSize, maximumSize, size)
        if (autoUpdateSize) {
            // Update the resize affordance size.
            size = proposedSize
        }

        val reformState = reformEvent.state

        if (autoHideContent && reformState != ReformEvent.REFORM_STATE_END) {
            // Set the alpha to 0 when the resize is active before any
            // app callbacks, and restore when the resize ends after any
            // app callbacks, to hide the entity content while it's
            // being resized.
            hideEntityContent()
        }

        if (resizeEventListenerMap.isEmpty()) {
            restoreContentIfNotWaitingForSize(reformState, entity)
        } else {
            val resizeEventListenerAction =
                BiConsumer { listener: ResizeEventListener, listenerExecutor: Executor ->
                    listenerExecutor.execute {
                        listener.onResizeEvent(
                            ResizeEvent(
                                RuntimeUtils.getResizeEventState(reformEvent.state),
                                proposedSize,
                            )
                        )
                        restoreContentIfNotWaitingForSize(reformState, entity)
                    }
                }
            resizeEventListenerMap.forEach(resizeEventListenerAction)
        }
    }

    /**
     * Handles the content restoration logic at the end of a resize operation.
     *
     * This checks the state of the resize event and, if applicable (e.g. for BasePanelEntity),
     * defers the restoration if an asynchronous size update is currently in-flight.
     */
    private fun restoreContentIfNotWaitingForSize(reformState: Int, currentEntity: Entity?) {
        if (reformState != ReformEvent.REFORM_STATE_END) return
        // For some entities, setting the size is an asynchronous operation.
        // We must wait for it to complete before restoring the content's visibility
        // to prevent visual artifacts. If an IPC call is in-flight (regardless of
        // what triggered it), return early and defer restoration to the completion listener.
        //
        // TODO(b/502252493): Fix potential race condition with async size updates.
        // This mechanism assumes that the `size` property is set
        // synchronously within the onResizeEvent callback above, which allows
        // `isWaitingForSetSize` to return true immediately.
        // If an app developer defers setting the property (e.g., using `post`),
        // this check will fail, and content may be restored prematurely.
        if (currentEntity is BasePanelEntity && currentEntity.isWaitingForSetSize) {
            return
        }
        if (autoHideContent) {
            restoreEntityContent()
        }
    }

    override fun addResizeEventListener(
        executor: Executor,
        resizeEventListener: ResizeEventListener,
    ) {
        resizeEventListenerMap[resizeEventListener] = executor
        if (reformEventConsumer != null) {
            return
        }
        reformEventConsumer = localReformEventConsumer
        if (!entity.usesSystemReformOptions) {
            return
        }
        (entity as AndroidXrEntity).addReformEventConsumer(reformEventConsumer!!, this.executor)
    }

    override fun removeResizeEventListener(resizeEventListener: ResizeEventListener) {
        resizeEventListenerMap.remove(resizeEventListener)
        if (resizeEventListenerMap.isEmpty()) {
            // When the last listener is removed, unregister the consumer from the entity
            // and reset the consumer variable to null to clean up the state.
            reformEventConsumer?.let {
                if (entity.usesSystemReformOptions) {
                    (entity as AndroidXrEntity).removeReformEventConsumer(it)
                }
                reformEventConsumer = null
            }
        }
    }

    companion object {
        private val DIMS_ZERO = Dimensions(0f, 0f, 0f)
        private val DIMS_ONE = Dimensions(1f, 1f, 1f)
        private val DIMS_INF =
            Dimensions(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)

        private fun dimsClampPositive(dimValue: Dimensions, nanFallback: Dimensions): Dimensions {
            return Dimensions(
                clampPositive(dimValue.width, nanFallback.width),
                clampPositive(dimValue.height, nanFallback.height),
                clampPositive(dimValue.depth, nanFallback.depth),
            )
        }

        private fun dimsClamp(
            dimValue: Dimensions,
            min: Dimensions,
            max: Dimensions,
            nanFallback: Dimensions,
        ): Dimensions {
            return Dimensions(
                clamp(dimValue.width, min.width, max.width, nanFallback.width),
                clamp(dimValue.height, min.height, max.height, nanFallback.height),
                clamp(dimValue.depth, min.depth, max.depth, nanFallback.depth),
            )
        }

        private fun dimsMin(a: Dimensions, b: Dimensions): Dimensions {
            return Dimensions(min(a.width, b.width), min(a.height, b.height), min(a.depth, b.depth))
        }

        private fun dimsMax(a: Dimensions, b: Dimensions): Dimensions {
            return Dimensions(max(a.width, b.width), max(a.height, b.height), max(a.depth, b.depth))
        }

        private fun dimsAnyLessThen(a: Dimensions, b: Dimensions): Boolean {
            return a.width < b.width || a.height < b.height || a.depth < b.depth
        }

        private fun dimsToVec3(value: Dimensions): Vec3 {
            return Vec3(value.width, value.height, value.depth)
        }

        private fun vec3ToDims(value: Vec3?): Dimensions {
            if (value == null) {
                return Dimensions(Float.NaN, Float.NaN, Float.NaN)
            }
            return Dimensions(value.x, value.y, value.z)
        }

        private fun clampPositive(value: Float, nanReplace: Float): Float {
            return clamp(value, 0f, Float.POSITIVE_INFINITY, nanReplace)
        }

        private fun clamp(value: Float, min: Float, max: Float, nanFallback: Float): Float {
            var value = value
            if (value.isNaN()) value = nanFallback
            if (value < min) return min
            return min(value, max)
        }
    }
}
