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

package androidx.xr.compose.subspace

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionContext
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.viewtree.setViewTreeDisjointParent
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.navigationevent.findViewTreeNavigationEventDispatcherOwner
import androidx.navigationevent.setViewTreeNavigationEventDispatcherOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.xr.compose.R
import androidx.xr.compose.subspace.layout.CorePanelEntity

internal class SpatialComposeView(context: Context) : AbstractComposeView(context) {
    private val content = mutableStateOf<(@Composable () -> Unit)?>(null)
    private var isDisposed: Boolean = false

    @Suppress("RedundantVisibilityModifier")
    protected override var shouldCreateCompositionOnAttachedToWindow: Boolean = false
        private set

    @Composable
    override fun Content() {
        content.value?.invoke()
    }

    public fun setContent(content: @Composable () -> Unit) {
        check(!isDisposed) {
            "Cannot call setContent() after clearContentAndDispose() on SpatialComposeView."
        }
        shouldCreateCompositionOnAttachedToWindow = true
        this.content.value = content
        if (isAttachedToWindow) {
            createComposition()
        }
    }

    /**
     * Clears content, detaches the view entity tag, disposes the composition, and hides this view.
     *
     * Because [androidx.xr.scenecore.PanelEntity] releases its underlying `SurfaceControlViewHost`
     * asynchronously during garbage collection, calling [disposeComposition] alone calls
     * [requestLayout] while the view is still attached to a window, causing `onMeasure` to recreate
     * the composition on the next frame.
     * - Clearing [content], disabling attach-time composition, and setting [View.GONE] prevent the
     *   disposed content from re-composing before the host view detaches.
     * - Clearing `R.id.compose_xr_local_view_entity` drops the strong reference to the disposed
     *   [CorePanelEntity] and prevents [requestLayout] from requesting measurement on it.
     * - Once called, this view cannot be reused; subsequent calls to [setContent] throw
     *   [IllegalStateException].
     */
    internal fun clearContentAndDispose() {
        isDisposed = true
        shouldCreateCompositionOnAttachedToWindow = false
        content.value = null
        setTag(R.id.compose_xr_local_view_entity, null)
        disposeComposition()
        visibility = View.GONE
    }

    override fun requestLayout() {
        super.requestLayout()
        val coreEntity = getTag(R.id.compose_xr_local_view_entity) as? CorePanelEntity
        coreEntity?.layout?.requestMeasure()
    }
}

/**
 * Creates and initializes a new [SpatialComposeView] configured for use within a spatial context.
 *
 * This function sets up the necessary ViewTree owners (Lifecycle, ViewModelStore,
 * SavedStateRegistry) by inheriting them from the [LocalView]. It also links the parent composition
 * context to ensure that CompositionLocal values are correctly propagated to the new view's
 * content.
 *
 * @param parentView The view from which to retrieve the ViewTree owners (Lifecycle, ViewModelStore,
 *   SavedStateRegistry). This is typically the view hosting the composition (e.g.,
 *   LocalView.current).
 * @param context The context used to create the [SpatialComposeView].
 * @param compositionContext The parent [CompositionContext] to link the new view's composition to.
 *   This ensures that the new composition can access CompositionLocals from the parent.
 * @param localId A unique identifier for this view.
 * @return A new, detached [SpatialComposeView] ready to be embedded in a PanelEntity.
 */
internal fun spatialComposeView(
    parentView: View,
    context: Context,
    compositionContext: CompositionContext,
    localId: Long,
): SpatialComposeView =
    SpatialComposeView(context).apply {
        id = View.generateViewId()
        // Set WRAP_CONTENT LayoutParams so that when the view is reparented or hosted in a
        // ViewGroup (such as SceneCore's FrameLayout wrapper), it does not default to MATCH_PARENT
        // and is allowed to size itself to its intrinsic Compose content.
        layoutParams =
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )

        setViewTreeLifecycleOwner(parentView.findViewTreeLifecycleOwner())
        setViewTreeViewModelStoreOwner(parentView.findViewTreeViewModelStoreOwner())
        setViewTreeSavedStateRegistryOwner(parentView.findViewTreeSavedStateRegistryOwner())

        setViewTreeNavigationEventDispatcherOwner(
            parentView.findViewTreeNavigationEventDispatcherOwner()
        )

        setViewTreeDisjointParent(parentView as? ViewParent ?: parentView.parent)

        // Set the strategy to automatically dispose the composition
        // when the ComposeView is detached from the window.
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        // Dispose of the Composition when the view's LifecycleOwner is destroyed
        setParentCompositionContext(compositionContext)

        // Set unique id for AbstractComposeView. This allows state restoration
        // for the state defined inside the SpatialElevation via rememberSaveable().
        setTag(androidx.compose.ui.R.id.compose_view_saveable_id_tag, "ComposeView:$localId")

        // Enable children to draw their shadow by not clipping them
        clipChildren = false
    }
