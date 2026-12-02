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

import android.view.View
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.pdf.ExperimentalPdfApi
import androidx.pdf.R
import androidx.pdf.annotation.toolbar.AnnotationToolbarDockState.DOCK_STATE_BOTTOM
import androidx.pdf.annotation.toolbar.AnnotationToolbarDockState.DOCK_STATE_END
import androidx.pdf.annotation.toolbar.AnnotationToolbarDockState.DOCK_STATE_START
import androidx.pdf.compose.annotation.toolbar.AnnotationToolbar
import androidx.pdf.compose.annotation.toolbar.AnnotationToolbarState
import androidx.pdf.compose.annotation.toolbar.rememberAnnotationToolbarState
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalPdfApi::class)
@RunWith(AndroidJUnit4::class)
@MediumTest
class AnnotationToolbarCoordinatorTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun annotationToolbarCoordinator_defaultToolbar_attachesToolbar() {
        lateinit var state: AnnotationToolbarState
        rule.setContent {
            state = rememberAnnotationToolbarState()
            AnnotationToolbarCoordinator(state = state)
        }

        rule.runOnIdle {
            assertThat(state.toolbarView).isNotNull()
            assertThat(state.toolbarView?.parent).isNotNull()
            assertThat(state.toolbarView?.isAttachedToWindow).isTrue()
        }
    }

    @Test
    fun annotationToolbarCoordinator_customToolbarSlot_attachesToolbarAndInvokesCallbacks() {
        lateinit var state: AnnotationToolbarState
        var undoClicked = false

        rule.setContent {
            state = rememberAnnotationToolbarState().apply { canUndo = true }
            AnnotationToolbarCoordinator(state = state) { toolbarState ->
                AnnotationToolbar(state = toolbarState, onUndo = { undoClicked = true }) {
                    tool(key = "custom_tool") { BasicText("CoordinatorCustomTool") }
                }
            }
        }

        rule.onNodeWithText("CoordinatorCustomTool").assertExists()

        rule.runOnIdle {
            val toolbarView = checkNotNull(state.toolbarView)
            assertThat(toolbarView.parent).isNotNull()
            assertThat(toolbarView.isAttachedToWindow).isTrue()
            toolbarView.findViewById<View>(R.id.undo_button).performClick()
        }
        rule.runOnIdle { assertThat(undoClicked).isTrue() }
    }

    @Test
    fun annotationToolbarCoordinator_syncsDockStateWithCoordinatorLayout() {
        lateinit var state: AnnotationToolbarState
        rule.setContent {
            state = rememberAnnotationToolbarState()
            AnnotationToolbarCoordinator(state = state) {
                AnnotationToolbar(state = it, modifier = Modifier.testTag(TOOLBAR_TAG))
            }
        }

        fun toolbarBounds() = rule.onNodeWithTag(TOOLBAR_TAG).getBoundsInRoot()
        val rootBounds = rule.onRoot().getBoundsInRoot()

        rule.runOnIdle { state.dockState = DOCK_STATE_START }
        rule.runOnIdle {
            assertThat(checkNotNull(state.toolbarView).dockState).isEqualTo(DOCK_STATE_START)
            val bounds = toolbarBounds()
            // Start dock: toolbar is positioned closer to the start (left) edge than the end
            // (right) edge.
            assertThat(bounds.left).isLessThan(rootBounds.right - bounds.right)
        }

        rule.runOnIdle { state.dockState = DOCK_STATE_END }
        rule.runOnIdle {
            assertThat(checkNotNull(state.toolbarView).dockState).isEqualTo(DOCK_STATE_END)
            val bounds = toolbarBounds()
            // End dock: toolbar is positioned closer to the end (right) edge than the start (left)
            // edge.
            assertThat(bounds.left).isGreaterThan(rootBounds.right - bounds.right)
        }

        rule.runOnIdle { state.dockState = DOCK_STATE_BOTTOM }
        rule.runOnIdle {
            assertThat(checkNotNull(state.toolbarView).dockState).isEqualTo(DOCK_STATE_BOTTOM)
            // Bottom dock: toolbar is positioned in the lower half of the coordinator container.
            assertThat(toolbarBounds().bottom)
                .isGreaterThan((rootBounds.top + rootBounds.bottom) / 2)
        }
    }

    @Test
    fun annotationToolbarCoordinator_rtl_syncsDockStateWithCoordinatorLayout() {
        lateinit var state: AnnotationToolbarState
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                state = rememberAnnotationToolbarState()
                AnnotationToolbarCoordinator(state = state) {
                    AnnotationToolbar(state = it, modifier = Modifier.testTag(TOOLBAR_TAG))
                }
            }
        }

        fun toolbarBounds() = rule.onNodeWithTag(TOOLBAR_TAG).getBoundsInRoot()
        val rootBounds = rule.onRoot().getBoundsInRoot()

        rule.runOnIdle { state.dockState = DOCK_STATE_START }
        rule.runOnIdle {
            val bounds = toolbarBounds()
            // In RTL, Start dock is on the right edge.
            assertThat(bounds.left).isGreaterThan(rootBounds.right - bounds.right)
        }

        rule.runOnIdle { state.dockState = DOCK_STATE_END }
        rule.runOnIdle {
            val bounds = toolbarBounds()
            // In RTL, End dock is on the left edge.
            assertThat(bounds.left).isLessThan(rootBounds.right - bounds.right)
        }
    }

    @Test
    fun dragController_closestDockStateAndDockedPosition_respectsLayoutDirection() {
        val controller =
            AnnotationToolbarDragController(
                    state = AnnotationToolbarState(),
                    scope = CoroutineScope(Dispatchers.Unconfined),
                    dockMargin = 16f,
                    anchorCenterInset = 52f,
                    collapsedToolWidth = 48f,
                    collapsedToolHeight = 48f,
                )
                .apply {
                    containerSize = IntSize(width = 1000, height = 1000)
                    onToolbarSizeChanged(IntSize(width = 100, height = 50))
                }

        // LTR: left edge is Start, right edge is End.
        controller.layoutDirection = LayoutDirection.Ltr
        assertThat(controller.closestDockStateTo(Offset(0f, 475f))).isEqualTo(DOCK_STATE_START)
        assertThat(controller.closestDockStateTo(Offset(900f, 475f))).isEqualTo(DOCK_STATE_END)
        assertThat(controller.closestDockStateTo(Offset(450f, 925f))).isEqualTo(DOCK_STATE_BOTTOM)
        assertThat(controller.dockedPosition(DOCK_STATE_START)).isEqualTo(Offset(16f, 475f))
        assertThat(controller.dockedPosition(DOCK_STATE_END))
            .isEqualTo(Offset(1000f - 100f - 16f, 475f))
        assertThat(controller.dockedPosition(DOCK_STATE_BOTTOM))
            .isEqualTo(Offset(450f, 1000f - 50f - 16f))

        // RTL: right edge is Start, left edge is End.
        controller.layoutDirection = LayoutDirection.Rtl
        assertThat(controller.closestDockStateTo(Offset(0f, 475f))).isEqualTo(DOCK_STATE_END)
        assertThat(controller.closestDockStateTo(Offset(900f, 475f))).isEqualTo(DOCK_STATE_START)
        assertThat(controller.closestDockStateTo(Offset(450f, 925f))).isEqualTo(DOCK_STATE_BOTTOM)
        assertThat(controller.dockedPosition(DOCK_STATE_START))
            .isEqualTo(Offset(1000f - 100f - 16f, 475f))
        assertThat(controller.dockedPosition(DOCK_STATE_END)).isEqualTo(Offset(16f, 475f))
    }

    @Test
    fun annotationToolbarCoordinator_appliesToolbarModifierInsideSlot() {
        rule.setContent {
            AnnotationToolbarCoordinator(state = rememberAnnotationToolbarState()) {
                AnnotationToolbar(state = it, modifier = Modifier.testTag(TOOLBAR_TAG))
            }
        }

        rule.onNodeWithTag(TOOLBAR_TAG).assertExists()
    }

    @Test
    fun annotationToolbarCoordinator_emptyToolbarSlot_doesNotCrash() {
        lateinit var state: AnnotationToolbarState
        rule.setContent {
            state = rememberAnnotationToolbarState()
            AnnotationToolbarCoordinator(state = state) {
                // Empty slot without AnnotationToolbar
            }
        }

        rule.runOnIdle { assertThat(state.toolbarView).isNull() }
    }

    @Test
    fun annotationToolbarCoordinator_conditionalToolbarInSlot_attachesAndDetaches() {
        lateinit var state: AnnotationToolbarState
        var showToolbar by mutableStateOf(false)

        rule.setContent {
            state = rememberAnnotationToolbarState()
            AnnotationToolbarCoordinator(state = state) { toolbarState ->
                if (showToolbar) {
                    AnnotationToolbar(state = toolbarState)
                }
            }
        }

        rule.runOnIdle { assertThat(state.toolbarView).isNull() }

        showToolbar = true

        lateinit var attachedToolbarView: View
        rule.runOnIdle {
            attachedToolbarView = checkNotNull(state.toolbarView)
            assertThat(attachedToolbarView.parent).isNotNull()
        }

        showToolbar = false

        rule.runOnIdle {
            // When conditionally removed from composition, the state clears its view reference
            // and the toolbar view is detached from its parent container.
            assertThat(state.toolbarView).isNull()
            assertThat(attachedToolbarView.parent).isNull()
        }
    }

    @Test
    fun annotationToolbarCoordinator_onDispose_detachesToolbar() {
        lateinit var state: AnnotationToolbarState
        var showCoordinator by mutableStateOf(true)

        rule.setContent {
            state = rememberAnnotationToolbarState()
            if (showCoordinator) {
                AnnotationToolbarCoordinator(state = state)
            }
        }

        rule.runOnIdle { assertThat(state.toolbarView).isNotNull() }

        showCoordinator = false

        rule.runOnIdle {
            // Disposing the coordinator detaches the toolbar and clears the state's view reference.
            assertThat(state.toolbarView).isNull()
        }
    }
}

private const val TOOLBAR_TAG = "annotation_toolbar"
