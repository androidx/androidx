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

import androidx.annotation.RestrictTo
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.toOffset
import androidx.pdf.ExperimentalPdfApi
import androidx.pdf.R
import androidx.pdf.annotation.toolbar.AnnotationToolbarDockState
import androidx.pdf.annotation.toolbar.AnnotationToolbarDockState.DOCK_STATE_BOTTOM
import androidx.pdf.annotation.toolbar.AnnotationToolbarDockState.DOCK_STATE_END
import androidx.pdf.annotation.toolbar.AnnotationToolbarDockState.DOCK_STATE_START
import androidx.pdf.compose.annotation.toolbar.AnnotationToolbar
import androidx.pdf.compose.annotation.toolbar.AnnotationToolbarState
import androidx.pdf.view.annotation.AnnotationToolbarAnimationDefaults.TRANSITION_DURATION_MS
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * A [Composable] layout container that coordinates screen-edge dragging, animated snapping, and
 * docking for an [AnnotationToolbar].
 *
 * The coordinator positions the content of the [toolbar] slot along the edge described by
 * [AnnotationToolbarState.dockState] ([DOCK_STATE_START], [DOCK_STATE_BOTTOM], or
 * [DOCK_STATE_END]), handles drag gestures to move it between edges, visualizes the available
 * docking target zones during a drag, and updates [AnnotationToolbarState.dockState] once the
 * toolbar snaps to a new edge.
 *
 * By default, the [toolbar] slot renders an [AnnotationToolbar] bound to [state]. Provide a custom
 * [toolbar] lambda to pass callbacks (e.g. `onToolChanged`, `onUndo`) or custom tools to the
 * [AnnotationToolbar]. The lambda receives [state] so that the same instance can be forwarded to
 * the toolbar without declaring it twice.
 *
 * Simple usage:
 * ```
 * val toolbarState = rememberAnnotationToolbarState()
 * AnnotationToolbarCoordinator(state = toolbarState)
 * ```
 *
 * Usage with callbacks and custom tools:
 * ```
 * AnnotationToolbarCoordinator(state = toolbarState) { state ->
 *     AnnotationToolbar(
 *         state = state,
 *         onToolChanged = { viewModel.onToolSelected(it) },
 *         onUndo = { viewModel.undo() },
 *     ) {
 *         tool(key = "signature") { SignatureToolButton() }
 *     }
 * }
 * ```
 *
 * @param state The state object used to observe and control docking. The same instance must be
 *   passed to the [AnnotationToolbar] composed in the [toolbar] slot for docking state to stay in
 *   sync.
 * @param modifier The [Modifier] to be applied to this coordinator layout. The coordinator is
 *   expected to fill the area within which the toolbar can be dragged and docked (typically the
 *   bounds of the PDF viewer).
 * @param toolbar The composable slot that the coordinator drags, snaps, and docks. The lambda
 *   receives [state]; it is intended to host an [AnnotationToolbar] bound to that state and
 *   defaults to `AnnotationToolbar(state = it)`.
 */
@OptIn(ExperimentalPdfApi::class)
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Composable
public fun AnnotationToolbarCoordinator(
    state: AnnotationToolbarState,
    modifier: Modifier = Modifier,
    toolbar: @Composable (AnnotationToolbarState) -> Unit = { AnnotationToolbar(state = it) },
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val dockMargin = dimensionResource(R.dimen.margin_16dp)
    val anchorWidth = dimensionResource(R.dimen.toolbar_anchor_width)
    val anchorLength = dimensionResource(R.dimen.toolbar_anchor_length)
    val collapsedToolWidth = dimensionResource(R.dimen.annotation_tool_width)
    val collapsedToolHeight = dimensionResource(R.dimen.annotation_tool_height)
    val layoutDirection = LocalLayoutDirection.current

    val resizeAnimator = remember(scope) { ToolbarResizeAnimator(scope) }
    val dragController =
        remember(state, scope) {
            with(density) {
                AnnotationToolbarDragController(
                    state = state,
                    scope = scope,
                    dockMargin = dockMargin.toPx(),
                    anchorCenterInset = (dockMargin + anchorWidth / 2).toPx(),
                    collapsedToolWidth = collapsedToolWidth.toPx(),
                    collapsedToolHeight = collapsedToolHeight.toPx(),
                    onDragStarted = resizeAnimator::reset,
                )
            }
        }
    SideEffect {
        dragController.layoutDirection = layoutDirection
        with(density) {
            dragController.dockMargin = dockMargin.toPx()
            dragController.anchorCenterInset = (dockMargin + anchorWidth / 2).toPx()
            dragController.collapsedToolWidth = collapsedToolWidth.toPx()
            dragController.collapsedToolHeight = collapsedToolHeight.toPx()
        }
    }

    // Outer container: fills the available coordinator space, tracks root-relative bounds to map
    // platform drag coordinates, registers the drag-and-drop target, and layers the drop zone
    // anchors underneath the toolbar.
    Box(
        modifier
            .fillMaxSize()
            .onGloballyPositioned {
                dragController.containerSize = it.size
                dragController.containerPositionInRoot = it.positionInRoot()
            }
            .dragAndDropTarget(
                shouldStartDragAndDrop = dragController::shouldStartDragAndDrop,
                target = dragController,
            )
    ) {
        if (dragController.isDragging) {
            val anchorColorContext = state.toolbarView?.context ?: LocalContext.current
            for (dockState in DOCK_STATES) {
                val isVertical = dockState != DOCK_STATE_BOTTOM
                AnnotationToolbarDockAnchor(
                    isActive = { dragController.closestDockState == dockState },
                    colorContext = anchorColorContext,
                    modifier =
                        Modifier.align(dockState.alignment)
                            .dockPadding(dockState, dockMargin)
                            .size(
                                width = if (isVertical) anchorWidth else anchorLength,
                                height = if (isVertical) anchorLength else anchorWidth,
                            ),
                )
            }
        }

        val dockState = state.dockState
        val dockAlignment = dockState.alignment

        // Inner container: wraps the arbitrary `toolbar` slot to isolate coordinator positioning,
        // margins, and drag/snap translation offsets without interfering with modifiers passed
        // directly to the toolbar composable.
        Box(
            Modifier.align(dockAlignment)
                .dockPadding(dockState, dockMargin)
                .absoluteOffset { (dragController.translation + resizeAnimator.offset).round() }
                .onSizeChanged { newSize ->
                    dragController.onToolbarSizeChanged(newSize)
                    resizeAnimator.onSizeChanged(
                        size = newSize,
                        containerSize = dragController.containerSize,
                        dockState = dockState,
                        alignment = dockAlignment,
                        layoutDirection = layoutDirection,
                        isDragging = dragController.isDragging,
                        hasMovedSinceDragStart = dragController.hasMovedSinceDragStart,
                    )
                }
        ) {
            toolbar(state)
        }
    }
}

/**
 * Compensates for Compose's instant re-alignment when `AnnotationToolbarView` expands or collapses,
 * easing the toolbar from its previous aligned position into its new one in step with the view's
 * internal `ChangeBounds` transition so the pill grows/shrinks symmetrically from its anchor.
 */
@OptIn(ExperimentalPdfApi::class)
private class ToolbarResizeAnimator(private val scope: CoroutineScope) {
    private var pendingOffset by mutableStateOf(Offset.Zero)
    private val animatedOffset = Animatable(Offset.Zero, Offset.VectorConverter)
    private var animationJob: Job? = null
    private var lastSize = IntSize.Zero
    private var lastDockState: Int? = null

    val offset: Offset
        get() = pendingOffset + animatedOffset.value

    fun reset() {
        animationJob?.cancel()
        pendingOffset = Offset.Zero
        if (animatedOffset.value != Offset.Zero) {
            animationJob = scope.launch { animatedOffset.snapTo(Offset.Zero) }
        }
    }

    fun onSizeChanged(
        size: IntSize,
        containerSize: IntSize,
        @AnnotationToolbarDockState.DockState dockState: Int,
        alignment: Alignment,
        layoutDirection: LayoutDirection,
        isDragging: Boolean,
        hasMovedSinceDragStart: Boolean,
    ) {
        val previousSize = lastSize
        val previousDockState = lastDockState
        lastSize = size
        lastDockState = dockState
        if (previousSize == IntSize.Zero || previousSize == size) return
        if (!isDragging && previousDockState != null && previousDockState != dockState) return
        if (isDragging && hasMovedSinceDragStart) return

        val delta =
            if (isDragging) {
                Offset(
                    (size.width - previousSize.width) / 2f,
                    (size.height - previousSize.height) / 2f,
                )
            } else {
                alignment.align(previousSize, containerSize, layoutDirection).toOffset() -
                    alignment.align(size, containerSize, layoutDirection).toOffset()
            }

        pendingOffset = delta
        animationJob?.cancel()
        animationJob = scope.launch {
            animatedOffset.snapTo(delta + animatedOffset.value)
            pendingOffset = Offset.Zero
            animatedOffset.animateTo(
                targetValue = Offset.Zero,
                animationSpec = tween(TRANSITION_DURATION_MS, easing = DecelerateEasing),
            )
        }
    }

    private companion object {
        /** Mirrors `android.view.animation.DecelerateInterpolator` with factor `1f`. */
        val DecelerateEasing = Easing { fraction -> 1f - (1f - fraction) * (1f - fraction) }
    }
}

@OptIn(ExperimentalPdfApi::class)
private fun Modifier.dockPadding(
    @AnnotationToolbarDockState.DockState dockState: Int,
    margin: Dp,
): Modifier =
    when (dockState) {
        DOCK_STATE_START -> padding(start = margin)
        DOCK_STATE_END -> padding(end = margin)
        else -> padding(bottom = margin)
    }

@OptIn(ExperimentalPdfApi::class)
internal val @receiver:AnnotationToolbarDockState.DockState Int.alignment: Alignment
    get() =
        when (this) {
            DOCK_STATE_START -> Alignment.CenterStart
            DOCK_STATE_END -> Alignment.CenterEnd
            else -> Alignment.BottomCenter
        }

@OptIn(ExperimentalPdfApi::class)
private val DOCK_STATES = intArrayOf(DOCK_STATE_START, DOCK_STATE_END, DOCK_STATE_BOTTOM)
