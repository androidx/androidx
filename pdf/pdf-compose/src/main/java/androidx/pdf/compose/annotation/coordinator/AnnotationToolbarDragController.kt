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

package androidx.pdf.compose.annotation.coordinator

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toOffset
import androidx.pdf.ExperimentalPdfApi
import androidx.pdf.annotation.toolbar.AnnotationToolbarDockState
import androidx.pdf.annotation.toolbar.AnnotationToolbarDockState.DOCK_STATE_BOTTOM
import androidx.pdf.annotation.toolbar.AnnotationToolbarDockState.DOCK_STATE_END
import androidx.pdf.annotation.toolbar.AnnotationToolbarDockState.DOCK_STATE_START
import androidx.pdf.compose.annotation.toolbar.AnnotationToolbarState
import androidx.pdf.view.annotation.AnnotationToolbarAnimationDefaults.SNAP_DURATION_MS
import androidx.pdf.view.annotation.AnnotationToolbarAnimationDefaults.SNAP_OVERSHOOT_TENSION
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Tracks the toolbar position during a platform drag session started by `AnnotationToolbarView`,
 * selects the closest dock edge, and animates the snap back into the docked position.
 *
 * All sizes are in pixels. [containerSize], [containerPositionInRoot], [layoutDirection], and
 * [toolbarSize] must be kept up to date by the hosting layout.
 */
@OptIn(ExperimentalPdfApi::class)
internal class AnnotationToolbarDragController(
    private val state: AnnotationToolbarState,
    private val scope: CoroutineScope,
    var dockMargin: Float,
    var anchorCenterInset: Float,
    var collapsedToolWidth: Float,
    var collapsedToolHeight: Float,
    private val onDragStarted: () -> Unit = {},
) : DragAndDropTarget {
    var containerSize = IntSize.Zero
    var containerPositionInRoot = Offset.Zero
    var layoutDirection = LayoutDirection.Ltr

    var toolbarSize by mutableStateOf(IntSize.Zero)
        private set

    var isDragging by mutableStateOf(false)
        private set

    var hasMovedSinceDragStart by mutableStateOf(false)
        private set

    @get:AnnotationToolbarDockState.DockState
    var closestDockState by mutableIntStateOf(state.dockState)
        private set

    /** Top-left position of the toolbar while dragging; `null` once it is docked or snapping. */
    private var dragPosition by mutableStateOf<Offset?>(null)
    private val snapOffset = Animatable(Offset.Zero, Offset.VectorConverter)
    private var snapJob: Job? = null

    /** Translation of the toolbar relative to its docked position. */
    val translation: Offset
        get() = dragPosition?.let { it - dockedPosition(state.dockState) } ?: snapOffset.value

    /**
     * Updates [toolbarSize] and, during the initial pre-move collapse of a drag, shifts
     * [dragPosition] so the toolbar stays centered on the same point.
     */
    fun onToolbarSizeChanged(size: IntSize) {
        val previousSize = toolbarSize
        toolbarSize = size
        val currentDragPosition = dragPosition
        if (
            currentDragPosition != null &&
                !hasMovedSinceDragStart &&
                previousSize != IntSize.Zero &&
                previousSize != size
        ) {
            dragPosition =
                currentDragPosition +
                    Offset(
                        (previousSize.width - size.width) / 2f,
                        (previousSize.height - size.height) / 2f,
                    )
        }
    }

    fun shouldStartDragAndDrop(event: DragAndDropEvent): Boolean {
        val toolbarView = state.toolbarView
        return toolbarView != null && event.toAndroidDragEvent().localState === toolbarView
    }

    override fun onStarted(event: DragAndDropEvent) {
        snapJob?.cancel()
        onDragStarted()
        isDragging = true
        hasMovedSinceDragStart = false
        closestDockState = state.dockState
        dragPosition = dockedPosition(state.dockState)
        state.isExpanded = false
    }

    override fun onMoved(event: DragAndDropEvent) {
        val dragEvent = event.toAndroidDragEvent()
        val isVertical = state.dockState != DOCK_STATE_BOTTOM
        val collapsedToolSize = if (isVertical) collapsedToolHeight else collapsedToolWidth
        val position =
            Offset(dragEvent.x - collapsedToolSize, dragEvent.y - collapsedToolSize) -
                containerPositionInRoot
        hasMovedSinceDragStart = true
        dragPosition = position
        closestDockState = closestDockStateTo(position)
    }

    override fun onDrop(event: DragAndDropEvent): Boolean = true

    override fun onEnded(event: DragAndDropEvent) {
        if (!isDragging) return
        isDragging = false
        val dropPosition = dragPosition ?: return
        val targetDockState = closestDockState

        snapJob?.cancel()
        snapJob = scope.launch {
            state.dockState = targetDockState
            snapOffset.snapTo(dropPosition - dockedPosition(targetDockState))
            dragPosition = null
            snapOffset.animateTo(
                targetValue = Offset.Zero,
                animationSpec = tween(SNAP_DURATION_MS, easing = OvershootEasing),
            )
            state.isExpanded = true
        }
    }

    /**
     * Computes the toolbar's top-left in container coordinates for [dockState].
     *
     * Needed because `Modifier.offset` is relative to the toolbar's aligned position whereas drag
     * events are in container coordinates, and `onEnded` needs the target edge's position before
     * Compose has laid out the toolbar there.
     */
    internal fun dockedPosition(@AnnotationToolbarDockState.DockState dockState: Int): Offset {
        val flush =
            dockState.alignment.align(toolbarSize, containerSize, layoutDirection).toOffset()
        val marginOffset =
            when (dockState) {
                DOCK_STATE_START,
                DOCK_STATE_END -> Offset(if (isLeftEdge(dockState)) dockMargin else -dockMargin, 0f)
                else -> Offset(0f, -dockMargin)
            }
        return flush + marginOffset
    }

    /** Returns the dock state whose anchor center is closest to the toolbar center. */
    @AnnotationToolbarDockState.DockState
    internal fun closestDockStateTo(toolbarPosition: Offset): Int {
        val width = containerSize.width.toFloat()
        val height = containerSize.height.toFloat()
        val centerX = toolbarPosition.x + toolbarSize.width / 2f
        val centerY = toolbarPosition.y + toolbarSize.height / 2f
        val midY = height / 2f

        val startX =
            if (isLeftEdge(DOCK_STATE_START)) anchorCenterInset else width - anchorCenterInset
        val endX = if (isLeftEdge(DOCK_STATE_END)) anchorCenterInset else width - anchorCenterInset

        val startDistSq = distSq(centerX, centerY, startX, midY)
        val endDistSq = distSq(centerX, centerY, endX, midY)
        val bottomDistSq = distSq(centerX, centerY, width / 2f, height - anchorCenterInset)

        return when {
            startDistSq <= endDistSq && startDistSq <= bottomDistSq -> DOCK_STATE_START
            endDistSq <= bottomDistSq -> DOCK_STATE_END
            else -> DOCK_STATE_BOTTOM
        }
    }

    private fun isLeftEdge(@AnnotationToolbarDockState.DockState dockState: Int): Boolean =
        (dockState == DOCK_STATE_START) != (layoutDirection == LayoutDirection.Rtl)

    private companion object {
        fun distSq(x1: Float, y1: Float, x2: Float, y2: Float): Float {
            val dx = x1 - x2
            val dy = y1 - y2
            return dx * dx + dy * dy
        }

        /** Mirrors `android.view.animation.OvershootInterpolator`. */
        val OvershootEasing = Easing { fraction ->
            val t = fraction - 1f
            t * t * ((SNAP_OVERSHOOT_TENSION + 1f) * t + SNAP_OVERSHOOT_TENSION) + 1f
        }
    }
}
