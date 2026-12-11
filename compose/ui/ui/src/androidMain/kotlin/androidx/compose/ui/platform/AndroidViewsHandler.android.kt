/*
 * Copyright 2020 The Android Open Source Project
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
package androidx.compose.ui.platform

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec.EXACTLY
import android.view.View.MeasureSpec.getMode
import android.view.ViewGroup
import androidx.collection.MutableScatterMap
import androidx.collection.mutableScatterMapOf
import androidx.compose.ui.AndroidComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.internal.requirePrecondition
import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.viewinterop.AndroidViewHolder

/**
 * Used by [AndroidComposeView] to handle the Android [View]s attached to its hierarchy. The
 * [AndroidComposeView] has one direct [AndroidViewsHandler], which is responsible of intercepting
 * [requestLayout]s, [onMeasure]s, [invalidate]s, etc. sent from or towards children.
 */
internal class AndroidViewsHandler(context: Context) : ViewGroup(context) {
    init {
        clipChildren = false
    }

    private val holderToLayoutInfo: MutableScatterMap<View, LayoutInfo> = mutableScatterMapOf()

    /** Registers [view] as the holder for [layoutInfo]. */
    fun registerHolder(view: View, layoutInfo: LayoutInfo) {
        holderToLayoutInfo[view] = layoutInfo
    }

    /** Removes the mapping registered for [view] by [registerHolder]. */
    fun unregisterHolder(view: View) {
        holderToLayoutInfo.remove(view)
    }

    /** Returns the [LayoutInfo] of the layout node containing [view], or `null` if unregistered. */
    fun layoutInfoOf(view: View): LayoutInfo? = holderToLayoutInfo[view]

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Layout will be handled by component nodes. However, we act like proper measurement
        // here in case ViewRootImpl did forceLayout().
        requirePrecondition(getMode(widthMeasureSpec) == EXACTLY) {
            "widthMeasureSpec should be EXACTLY"
        }
        requirePrecondition(getMode(heightMeasureSpec) == EXACTLY) {
            "heightMeasureSpec should be EXACTLY"
        }
        setMeasuredDimension(
            MeasureSpec.getSize(widthMeasureSpec),
            MeasureSpec.getSize(heightMeasureSpec),
        )
        // Remeasure children that need layout, such that, if ViewRootImpl did forceLayout(), the
        // holders will be set PFLAG_LAYOUT_REQUIRED and they will be relaid out during the next
        // layout. This will ensure that the need relayout flags will be cleared correctly.
        holderToLayoutInfo.forEachKey { view ->
            if (view.isLayoutRequested) {
                if (view is AndroidViewHolder) {
                    view.remeasure()
                } else {
                    view.measure(
                        MeasureSpec.makeMeasureSpec(view.measuredWidth, EXACTLY),
                        MeasureSpec.makeMeasureSpec(view.measuredHeight, EXACTLY),
                    )
                }
            }
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        // Layout was already handled by component nodes, but replace here because
        // the View system has forced relayout on children. This method will only be called
        // when forceLayout is called on the Views hierarchy.
        holderToLayoutInfo.forEachKey { view -> layoutChild(view) }
    }

    /**
     * Lays out any child whose [isLayoutRequested] flag is still set after a Compose measure pass
     * without placement, so subsequent `requestLayout()` calls continue to reach Compose.
     */
    fun layoutChildViewsIfNeeded() {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.isLayoutRequested) {
                layoutChild(child)
            }
        }
    }

    private fun layoutChild(view: View) {
        if (view is AndroidViewHolder) {
            view.relayout()
        } else {
            view.layout(view.left, view.top, view.right, view.bottom)
        }
    }

    // No call to super to avoid invalidating the AndroidComposeView and the handler, and rely on
    // component nodes logic. The layer invalidation will have been already done by the holder.
    @SuppressLint("MissingSuperCall")
    override fun onDescendantInvalidated(child: View, target: View) {}

    @Deprecated("Super method is deprecated")
    override fun invalidateChildInParent(location: IntArray?, dirty: Rect?) = null

    fun drawView(view: View, canvas: Canvas) {
        view.draw(canvas)
    }

    // Touch events forwarding will be handled by component nodes.
    override fun dispatchTouchEvent(ev: MotionEvent?) = true

    // No call to super to avoid invalidating the AndroidComposeView and rely on component nodes
    // logic. The holder invalidates its LayoutNode directly in requestLayout(), and leaving this
    // empty avoids clearing PFLAG_FORCE_LAYOUT set by View.forceLayout() if a child is added before
    // onMeasure().
    @SuppressLint("MissingSuperCall") override fun requestLayout() {}

    override fun shouldDelayChildPressedState(): Boolean = false

    // We don't want the AndroidComposeView drawing the holder and its children. All draw
    // calls should come through AndroidViewHolder or ViewLayer.
    override fun dispatchDraw(canvas: Canvas) {}

    // Under Content Capture v2, AndroidViewsHandler is an internal container and must not self-
    // report as a wrapper node; ContentCaptureV2Reporter attaches each AndroidViewHolder directly
    // under its Compose parent.
    @OptIn(ExperimentalComposeUiApi::class)
    override fun isContentCaptureSelfReportingEnabled(): Boolean =
        !AndroidComposeUiFlags.isContentCaptureV2Enabled
}
